/*
 * KlicLink ESP32-C3 Firmware
 * --------------------------
 * BLE GATT Server + LittleFS Daily CSV Database + Real-Time Two-Pane Web UI
 * + First-Boot WiFi Auto-Scan Captive Portal + Settings Backup/Restore
 *
 * Board: ESP32C3 Dev Module (Arduino ESP32 Core 2.0.x / 3.x)
 * Partition Scheme: Default 4MB with spiffs (LittleFS)
 * USB CDC On Boot: Enabled (for Serial Monitor on native USB)
 */

#include <WiFi.h>
#include <WebServer.h>
#include <DNSServer.h>
#include <ESPmDNS.h>
#include <LittleFS.h>
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLEUtils.h>
#include <BLE2902.h>
#include <time.h>
#include <sys/time.h>
#include <vector>

// ---------------- BLE GATT UUIDs (must match KlicLink Android App) ----------------
#define SERVICE_UUID        "4fafc201-1fb5-459e-8fcc-c5c9c331914b"
#define CHAR_CALL_UUID      "beb5483e-36e1-4688-b7f5-ea07361b26a8"
#define CHAR_STATUS_UUID    "beb5483f-36e1-4688-b7f5-ea07361b26a8"
#define CHAR_TIME_UUID      "beb54840-36e1-4688-b7f5-ea07361b26a8"

// ---------------- Global Config & State ----------------
struct AppConfig {
  String wifiSsid = "";
  String wifiPass = "";
  String deviceName = "KlicLink-ESP32C3";
  String theme = "dark";          // "dark" | "light"
  String accent = "#22d3ee";      // hex color
  String fontSize = "normal";     // "compact" | "normal" | "large"
  String csvDelim = ";";          // ";" | ","
  int refreshMs = 2000;
  int tzOffsetHours = 1;          // CET default (+1; DST +2 adjustable)
};

struct CallRecord {
  String id;
  long long timestamp;
  String datetime;
  String number;
  String name;
  String type;        // "incoming" | "missed" | "outgoing"
  int duration;
  bool calledBack;
  String calledBackAt;
};

AppConfig cfg;
WebServer server(80);
DNSServer dnsServer;
bool apMode = false;
bool bleClientConnected = false;

BLECharacteristic* pCallChar = nullptr;
BLECharacteristic* pStatusChar = nullptr;
BLECharacteristic* pTimeChar = nullptr;

// Thread-safe BLE RX buffer processed in loop()
portMUX_TYPE bleMux = portMUX_INITIALIZER_UNLOCKED;
String bleStreamBuffer = "";
std::vector<String> pendingPackets;
volatile long long pendingTimeSync = 0;
unsigned long lastStatusNotifyMs = 0;

// ---------------- Utility Helpers ----------------
String jsonEscape(const String& s) {
  String out = "";
  out.reserve(s.length() + 8);
  for (size_t i = 0; i < s.length(); i++) {
    char c = s[i];
    if (c == '"') out += "\\\"";
    else if (c == '\\') out += "\\\\";
    else if (c == '\n') out += "\\n";
    else if (c == '\r') {}
    else if (c == '\t') out += " ";
    else out += c;
  }
  return out;
}

String sanitizeCsvField(String s) {
  s.replace("\r", " ");
  s.replace("\n", " ");
  s.replace(";", ",");
  s.replace("\"", "'");
  s.trim();
  return s;
}

String extractJsonStr(const String& json, const String& key) {
  String pat = "\"" + key + "\"";
  int idx = json.indexOf(pat);
  if (idx < 0) return "";
  int colon = json.indexOf(':', idx + pat.length());
  if (colon < 0) return "";
  int p = colon + 1;
  while (p < (int)json.length() && (json[p] == ' ' || json[p] == '\t')) p++;
  if (p >= (int)json.length()) return "";
  if (json[p] == '"') {
    p++;
    String val = "";
    while (p < (int)json.length()) {
      char c = json[p];
      if (c == '\\' && p + 1 < (int)json.length()) {
        p++;
        val += json[p];
      } else if (c == '"') {
        break;
      } else {
        val += c;
      }
      p++;
    }
    return val;
  } else {
    int end = p;
    while (end < (int)json.length() && json[end] != ',' && json[end] != '}') end++;
    String val = json.substring(p, end);
    val.trim();
    return val;
  }
}

long long extractJsonLong(const String& json, const String& key, long long defVal = 0) {
  String s = extractJsonStr(json, key);
  if (s.length() == 0) return defVal;
  return atoll(s.c_str());
}

String formatEpochDate(long long ts) {
  time_t t = (time_t)(ts + cfg.tzOffsetHours * 3600LL);
  struct tm tmInfo;
  gmtime_r(&t, &tmInfo);
  char buf[16];
  snprintf(buf, sizeof(buf), "%04d-%02d-%02d", tmInfo.tm_year + 1900, tmInfo.tm_mon + 1, tmInfo.tm_mday);
  return String(buf);
}

String formatEpochDateTime(long long ts) {
  time_t t = (time_t)(ts + cfg.tzOffsetHours * 3600LL);
  struct tm tmInfo;
  gmtime_r(&t, &tmInfo);
  char buf[24];
  snprintf(buf, sizeof(buf), "%04d-%02d-%02d %02d:%02d:%02d",
           tmInfo.tm_year + 1900, tmInfo.tm_mon + 1, tmInfo.tm_mday,
           tmInfo.tm_hour, tmInfo.tm_min, tmInfo.tm_sec);
  return String(buf);
}

String currentDateStr() {
  time_t now = time(nullptr);
  if (now < 1700000000) return "1970-01-01";
  return formatEpochDate((long long)now);
}

String currentDateTimeStr() {
  time_t now = time(nullptr);
  if (now < 1700000000) return "neznan cas";
  return formatEpochDateTime((long long)now);
}

// ---------------- Config Persistence (/config.json) ----------------
void saveConfig() {
  File f = LittleFS.open("/config.json", "w");
  if (!f) return;
  String j = "{";
  j += "\"wifiSsid\":\"" + jsonEscape(cfg.wifiSsid) + "\",";
  j += "\"wifiPass\":\"" + jsonEscape(cfg.wifiPass) + "\",";
  j += "\"deviceName\":\"" + jsonEscape(cfg.deviceName) + "\",";
  j += "\"theme\":\"" + jsonEscape(cfg.theme) + "\",";
  j += "\"accent\":\"" + jsonEscape(cfg.accent) + "\",";
  j += "\"fontSize\":\"" + jsonEscape(cfg.fontSize) + "\",";
  j += "\"csvDelim\":\"" + jsonEscape(cfg.csvDelim) + "\",";
  j += "\"refreshMs\":" + String(cfg.refreshMs) + ",";
  j += "\"tzOffsetHours\":" + String(cfg.tzOffsetHours);
  j += "}";
  f.print(j);
  f.close();
}

void loadConfig() {
  if (!LittleFS.exists("/config.json")) {
    saveConfig();
    return;
  }
  File f = LittleFS.open("/config.json", "r");
  if (!f) return;
  String raw = f.readString();
  f.close();

  String s;
  s = extractJsonStr(raw, "wifiSsid"); if (s.length() > 0 || raw.indexOf("\"wifiSsid\"") >= 0) cfg.wifiSsid = s;
  s = extractJsonStr(raw, "wifiPass"); if (s.length() > 0 || raw.indexOf("\"wifiPass\"") >= 0) cfg.wifiPass = s;
  s = extractJsonStr(raw, "deviceName"); if (s.length() > 0) cfg.deviceName = s;
  s = extractJsonStr(raw, "theme"); if (s.length() > 0) cfg.theme = s;
  s = extractJsonStr(raw, "accent"); if (s.length() > 0) cfg.accent = s;
  s = extractJsonStr(raw, "fontSize"); if (s.length() > 0) cfg.fontSize = s;
  s = extractJsonStr(raw, "csvDelim"); if (s == ";" || s == ",") cfg.csvDelim = s;
  int r = (int)extractJsonLong(raw, "refreshMs", 2000);
  if (r >= 500 && r <= 30000) cfg.refreshMs = r;
  cfg.tzOffsetHours = (int)extractJsonLong(raw, "tzOffsetHours", 1);
}

// ---------------- Daily CSV Storage (/logs/YYYY-MM-DD.csv) ----------------
String logPathForDate(const String& dateStr) {
  return "/logs/" + dateStr + ".csv";
}

void ensureLogsDir() {
  if (!LittleFS.exists("/logs")) {
    LittleFS.mkdir("/logs");
  }
}

std::vector<CallRecord> readCallsForDate(const String& dateStr) {
  std::vector<CallRecord> list;
  String path = logPathForDate(dateStr);
  if (!LittleFS.exists(path)) return list;

  File f = LittleFS.open(path, "r");
  if (!f) return list;

  bool firstLine = true;
  while (f.available()) {
    String line = f.readStringUntil('\n');
    line.trim();
    if (line.length() == 0) continue;
    if (firstLine && line.startsWith("id;")) {
      firstLine = false;
      continue;
    }
    firstLine = false;

    // Parse 9 semicolon-separated columns
    String cols[9];
    int colIdx = 0;
    int start = 0;
    for (int i = 0; i <= (int)line.length() && colIdx < 9; i++) {
      if (i == (int)line.length() || line[i] == ';') {
        cols[colIdx++] = line.substring(start, i);
        start = i + 1;
      }
    }
    if (colIdx >= 7) {
      CallRecord rec;
      rec.id = cols[0];
      rec.timestamp = atoll(cols[1].c_str());
      rec.datetime = cols[2];
      rec.number = cols[3];
      rec.name = cols[4];
      rec.type = cols[5];
      rec.duration = cols[6].toInt();
      rec.calledBack = (colIdx > 7 && cols[7] == "1");
      rec.calledBackAt = (colIdx > 8) ? cols[8] : "";
      list.push_back(rec);
    }
  }
  f.close();
  return list;
}

bool writeCallsForDate(const String& dateStr, const std::vector<CallRecord>& list) {
  ensureLogsDir();
  String path = logPathForDate(dateStr);
  File f = LittleFS.open(path, "w");
  if (!f) return false;
  f.println("id;timestamp;datetime;number;name;type;duration;called_back;called_back_at");
  for (const auto& r : list) {
    String row = sanitizeCsvField(r.id) + ";" +
                 String((long long)r.timestamp) + ";" +
                 sanitizeCsvField(r.datetime) + ";" +
                 sanitizeCsvField(r.number) + ";" +
                 sanitizeCsvField(r.name) + ";" +
                 sanitizeCsvField(r.type) + ";" +
                 String(r.duration) + ";" +
                 (r.calledBack ? "1" : "0") + ";" +
                 sanitizeCsvField(r.calledBackAt);
    f.println(row);
  }
  f.close();
  return true;
}

void upsertCallFromJson(const String& json) {
  String id = extractJsonStr(json, "id");
  String num = extractJsonStr(json, "num");
  String name = extractJsonStr(json, "name");
  String type = extractJsonStr(json, "type");
  long long ts = extractJsonLong(json, "ts", 0);
  int dur = (int)extractJsonLong(json, "dur", 0);

  if (num.length() == 0) return;
  if (ts <= 0) ts = (long long)time(nullptr);
  if (id.length() == 0) id = String(ts) + "_" + num;
  if (name.length() == 0) name = "Neznan";
  if (type.length() == 0) type = "incoming";

  String dateStr = (ts > 1700000000) ? formatEpochDate(ts) : currentDateStr();
  String dtStr = (ts > 1700000000) ? formatEpochDateTime(ts) : currentDateTimeStr();

  auto list = readCallsForDate(dateStr);
  for (const auto& existing : list) {
    if (existing.id == id) return; // Already stored
  }

  CallRecord rec;
  rec.id = id;
  rec.timestamp = ts;
  rec.datetime = dtStr;
  rec.number = num;
  rec.name = name;
  rec.type = type;
  rec.duration = dur;
  rec.calledBack = false;
  rec.calledBackAt = "";
  list.push_back(rec);

  writeCallsForDate(dateStr, list);
  Serial.printf("[DB] Saved call %s (%s) to %s\n", num.c_str(), type.c_str(), dateStr.c_str());
}

bool toggleCallBackStatus(const String& dateStr, const String& id, bool done) {
  auto list = readCallsForDate(dateStr);
  bool found = false;
  for (auto& r : list) {
    if (r.id == id) {
      r.calledBack = done;
      r.calledBackAt = done ? currentDateTimeStr() : "";
      found = true;
      break;
    }
  }
  if (!found) return false;
  return writeCallsForDate(dateStr, list);
}

// ---------------- BLE Status Notify ----------------
void notifyBleStatus() {
  if (!pStatusChar) return;
  auto todayCalls = readCallsForDate(currentDateStr());
  int pending = 0, done = 0;
  for (const auto& c : todayCalls) {
    if (c.calledBack) done++;
    else pending++;
  }
  String ip = apMode ? WiFi.softAPIP().toString() : WiFi.localIP().toString();
  String payload = "{\"ip\":\"" + ip + "\",\"ap\":" + (apMode ? "true" : "false") +
                   ",\"ssid\":\"" + jsonEscape(apMode ? "KlicLink-Setup" : WiFi.SSID()) +
                   "\",\"pending\":" + String(pending) + ",\"done\":" + String(done) + "}";
  pStatusChar->setValue(payload.c_str());
  if (bleClientConnected) {
    pStatusChar->notify();
  }
}

// ---------------- BLE Callbacks ----------------
class ServerCallbacks : public BLEServerCallbacks {
  void onConnect(BLEServer* pServer) override {
    bleClientConnected = true;
    Serial.println("[BLE] Android connected");
  }
  void onDisconnect(BLEServer* pServer) override {
    bleClientConnected = false;
    Serial.println("[BLE] Android disconnected, restarting advertising");
    pServer->getAdvertising()->start();
  }
};

class CallWriteCallbacks : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic* pChar) override {
    String chunk = String(pChar->getValue().c_str());
    if (chunk.length() == 0) return;

    portENTER_CRITICAL(&bleMux);
    bleStreamBuffer += chunk;
    // Support both newline-delimited JSON and single complete JSON object
    int nlIdx = bleStreamBuffer.indexOf('\n');
    while (nlIdx >= 0) {
      String pkt = bleStreamBuffer.substring(0, nlIdx);
      pkt.trim();
      if (pkt.length() > 0) pendingPackets.push_back(pkt);
      bleStreamBuffer = bleStreamBuffer.substring(nlIdx + 1);
      nlIdx = bleStreamBuffer.indexOf('\n');
    }
    if (bleStreamBuffer.startsWith("{") && bleStreamBuffer.endsWith("}")) {
      pendingPackets.push_back(bleStreamBuffer);
      bleStreamBuffer = "";
    }
    portEXIT_CRITICAL(&bleMux);
  }
};

class TimeWriteCallbacks : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic* pChar) override {
    String val = String(pChar->getValue().c_str());
    long long epoch = atoll(val.c_str());
    if (epoch > 1700000000) {
      pendingTimeSync = epoch;
    }
  }
};

void setupBle() {
  BLEDevice::init(cfg.deviceName.c_str());
  BLEDevice::setMTU(512);
  BLEServer* pServer = BLEDevice::createServer();
  pServer->setCallbacks(new ServerCallbacks());

  BLEService* pService = pServer->createService(SERVICE_UUID);

  pCallChar = pService->createCharacteristic(
    CHAR_CALL_UUID,
    BLECharacteristic::PROPERTY_WRITE | BLECharacteristic::PROPERTY_WRITE_NR
  );
  pCallChar->setCallbacks(new CallWriteCallbacks());

  pStatusChar = pService->createCharacteristic(
    CHAR_STATUS_UUID,
    BLECharacteristic::PROPERTY_READ | BLECharacteristic::PROPERTY_NOTIFY
  );
  pStatusChar->addDescriptor(new BLE2902());

  pTimeChar = pService->createCharacteristic(
    CHAR_TIME_UUID,
    BLECharacteristic::PROPERTY_WRITE | BLECharacteristic::PROPERTY_WRITE_NR
  );
  pTimeChar->setCallbacks(new TimeWriteCallbacks());

  pService->start();
  BLEAdvertising* pAdv = BLEDevice::getAdvertising();
  pAdv->addServiceUUID(SERVICE_UUID);
  pAdv->setScanResponse(true);
  pAdv->setMinPreferred(0x06);
  BLEDevice::startAdvertising();
  notifyBleStatus();
  Serial.println("[BLE] Advertising started");
}

// ---------------- WiFi & Captive Portal ----------------
void startApMode() {
  apMode = true;
  WiFi.mode(WIFI_AP_STA);
  WiFi.softAP("KlicLink-Setup");
  delay(200);
  dnsServer.start(53, "*", WiFi.softAPIP());
  Serial.print("[WiFi] Setup AP started at ");
  Serial.println(WiFi.softAPIP());
}

bool connectToSavedWifi() {
  if (cfg.wifiSsid.length() == 0) return false;
  apMode = false;
  dnsServer.stop();
  WiFi.mode(WIFI_STA);
  WiFi.begin(cfg.wifiSsid.c_str(), cfg.wifiPass.c_str());
  Serial.printf("[WiFi] Connecting to %s", cfg.wifiSsid.c_str());
  unsigned long start = millis();
  while (WiFi.status() != WL_CONNECTED && millis() - start < 12000) {
    delay(250);
    Serial.print(".");
  }
  Serial.println();
  if (WiFi.status() == WL_CONNECTED) {
    Serial.print("[WiFi] Connected! IP: ");
    Serial.println(WiFi.localIP());
    configTime(0, 0, "pool.ntp.org", "time.nist.gov");
    MDNS.begin("kliclink");
    return true;
  }
  Serial.println("[WiFi] Connection failed, falling back to Setup AP");
  return false;
}

// ---------------- Web UI HTML (Two-Pane Real-Time Dashboard + Settings + Logs) ----------------
const char INDEX_HTML[] PROGMEM = R"rawliteral(<!DOCTYPE html>
<html lang="sl">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>KlicLink ESP32-C3</title>
<style>
:root{
  --bg:#0b1220;--card:#111b2e;--card2:#16233b;--text:#e6edf7;--muted:#8aa0bd;
  --border:#223250;--accent:#22d3ee;--ok:#10b981;--warn:#f59e0b;--err:#f43f5e;
  --done-row:#232833;--done-text:#7e8796;
}
body.light{
  --bg:#f2f6fb;--card:#ffffff;--card2:#f8fafc;--text:#0f172a;--muted:#64748b;
  --border:#dbe3ef;--accent:#0284c7;--ok:#059669;--warn:#d97706;--err:#e11d48;
  --done-row:#e5e7eb;--done-text:#6b7280;
}
*{box-sizing:border-box}
body{margin:0;font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;background:var(--bg);color:var(--text);font-size:14px}
body.compact{font-size:12px}body.large{font-size:16px}
header{display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:12px;padding:14px 20px;background:var(--card);border-bottom:1px solid var(--border);position:sticky;top:0;z-index:10}
.brand{display:flex;align-items:center;gap:10px;font-weight:700;font-size:18px}
.dot{width:10px;height:10px;border-radius:50%;background:var(--ok);box-shadow:0 0 8px var(--ok)}
.nav{display:flex;gap:8px;flex-wrap:wrap}
.btn{background:var(--card2);color:var(--text);border:1px solid var(--border);padding:8px 13px;border-radius:10px;cursor:pointer;font-weight:600;font-size:13px;transition:.15s}
.btn:hover{border-color:var(--accent)}
.btn.primary{background:var(--accent);color:#04121d;border-color:var(--accent)}
.btn.danger{border-color:var(--err);color:var(--err)}
.toolbar{display:flex;flex-wrap:wrap;gap:10px;align-items:center;padding:12px 20px;background:var(--card2);border-bottom:1px solid var(--border)}
input,select{background:var(--bg);color:var(--text);border:1px solid var(--border);padding:8px 10px;border-radius:8px;font-size:13px}
.split{display:grid;grid-template-columns:1fr 1fr;gap:16px;padding:16px 20px}
@media(max-width:960px){.split{grid-template-columns:1fr}}
.pane{background:var(--card);border:1px solid var(--border);border-radius:14px;overflow:hidden;display:flex;flex-direction:column;min-height:420px}
.pane-head{display:flex;justify-content:space-between;align-items:center;padding:12px 16px;border-bottom:1px solid var(--border);background:var(--card2)}
.pane-title{font-weight:700;font-size:15px;display:flex;align-items:center;gap:8px}
.badge{padding:2px 9px;border-radius:999px;font-size:12px;font-weight:700;background:var(--border)}
.badge.todo{background:rgba(245,158,11,.2);color:var(--warn)}
.badge.done{background:rgba(16,185,129,.2);color:var(--ok)}
.table-wrap{overflow:auto;flex:1}
table{width:100%;border-collapse:collapse}
th,td{padding:10px 12px;text-align:left;border-bottom:1px solid var(--border);white-space:nowrap}
th{font-size:11px;text-transform:uppercase;letter-spacing:.05em;color:var(--muted);background:var(--card2);position:sticky;top:0}
tr.done-row{background:var(--done-row)!important;color:var(--done-text)!important}
tr.done-row a{color:var(--done-text)!important}
.type-tag{padding:2px 7px;border-radius:6px;font-size:11px;font-weight:700}
.t-missed{background:rgba(244,63,94,.18);color:var(--err)}
.t-incoming{background:rgba(34,211,238,.18);color:var(--accent)}
.t-outgoing{background:rgba(16,185,129,.18);color:var(--ok)}
.mono{font-family:ui-monospace,SFMono-Regular,Menlo,monospace}
.cb{width:18px;height:18px;accent-color:var(--accent);cursor:pointer}
.section{display:none;padding:20px;max-width:980px;margin:0 auto}
.section.active{display:block}
.card{background:var(--card);border:1px solid var(--border);border-radius:14px;padding:18px;margin-bottom:16px}
.grid2{display:grid;grid-template-columns:1fr 1fr;gap:12px}
@media(max-width:700px){.grid2{grid-template-columns:1fr}}
.wifi-item{display:flex;justify-content:space-between;align-items:center;padding:10px 12px;border:1px solid var(--border);border-radius:10px;margin-bottom:8px;cursor:pointer}
.wifi-item:hover{border-color:var(--accent)}
.empty{padding:36px;text-align:center;color:var(--muted)}
a.tel{color:var(--accent);text-decoration:none;font-weight:600}
</style>
</head>
<body>
<header>
  <div class="brand"><span class="dot"></span><span id="devTitle">KlicLink ESP32-C3</span></div>
  <div class="nav">
    <button class="btn primary" onclick="showTab('board',this)">Pregled klicev</button>
    <button class="btn" onclick="showTab('logs',this)">CSV Logi</button>
    <button class="btn" onclick="showTab('wifi',this)">WiFi povezava</button>
    <button class="btn" onclick="showTab('settings',this)">Nastavitve &amp; Backup</button>
  </div>
</header>

<div id="tab-board" class="section active" style="max-width:none;padding:0">
  <div class="toolbar">
    <label>Datum: <input type="date" id="datePick" onchange="loadCalls()"></label>
    <input type="text" id="searchBox" placeholder="Išči številko ali ime..." oninput="renderTables()" style="min-width:220px">
    <button class="btn primary" onclick="exportCsv()">Izvozi CSV (Excel)</button>
    <button class="btn" onclick="loadCalls()">Osveži</button>
    <span id="statusInfo" style="margin-left:auto;color:var(--muted);font-size:12px">Povezano v realnem času</span>
  </div>
  <div class="split">
    <div class="pane">
      <div class="pane-head">
        <div class="pane-title">Še potrebno poklicati <span id="todoCount" class="badge todo">0</span></div>
        <span style="font-size:12px;color:var(--muted)">Označi kljukico po povratnem klicu</span>
      </div>
      <div class="table-wrap">
        <table>
          <thead><tr><th></th><th>Številka</th><th>Klicatelj</th><th>Vrsta</th><th>Čas</th><th>Trajanje</th></tr></thead>
          <tbody id="todoBody"></tbody>
        </table>
      </div>
    </div>
    <div class="pane">
      <div class="pane-head">
        <div class="pane-title">Opravljeno (Poklicano nazaj) <span id="doneCount" class="badge done">0</span></div>
        <span style="font-size:12px;color:var(--muted)">Obarvano sivo za preglednost</span>
      </div>
      <div class="table-wrap">
        <table>
          <thead><tr><th></th><th>Številka</th><th>Klicatelj</th><th>Vrsta</th><th>Čas</th><th>Poklicano ob</th></tr></thead>
          <tbody id="doneBody"></tbody>
        </table>
      </div>
    </div>
  </div>
</div>

<div id="tab-logs" class="section">
  <div class="card">
    <h3>Dnevne CSV datoteke na ESP32-C3 (LittleFS)</h3>
    <p style="color:var(--muted)">Vsak dan se samodejno shrani v svojo CSV datoteko za analizo v Excelu.</p>
    <div id="logsList"></div>
  </div>
</div>

<div id="tab-wifi" class="section">
  <div class="card">
    <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:12px">
      <h3 style="margin:0">Samodejna zaznava WiFi omrežij</h3>
      <button class="btn primary" onclick="scanWifi()">Skeniraj omrežja</button>
    </div>
    <div id="wifiList"><div class="empty">Kliknite "Skeniraj omrežja" za iskanje...</div></div>
    <div class="grid2" style="margin-top:14px">
      <div><label>Izbrano omrežje (SSID)<br><input id="wifiSsid" style="width:100%"></label></div>
      <div><label>Geslo omrežja<br><input id="wifiPass" type="password" style="width:100%"></label></div>
    </div>
    <div style="margin-top:12px">
      <button class="btn primary" onclick="saveWifi()">Shrani in poveži WiFi</button>
      <span id="wifiMsg" style="margin-left:10px;color:var(--accent)"></span>
    </div>
  </div>
</div>

<div id="tab-settings" class="section">
  <div class="card">
    <h3>Nastavitve naprave in izgleda vmesnika</h3>
    <div class="grid2">
      <div><label>Ime naprave (BLE &amp; mDNS)<br><input id="cfgName" style="width:100%"></label></div>
      <div><label>Tema vmesnika<br><select id="cfgTheme" style="width:100%"><option value="dark">Temna (Dark)</option><option value="light">Svetla (Light)</option></select></label></div>
      <div><label>Poudarjena barva<br><select id="cfgAccent" style="width:100%"><option value="#22d3ee">Cyan (#22d3ee)</option><option value="#10b981">Emerald (#10b981)</option><option value="#f59e0b">Amber (#f59e0b)</option><option value="#6366f1">Indigo (#6366f1)</option></select></label></div>
      <div><label>Velikost pisave tabele<br><select id="cfgFont" style="width:100%"><option value="compact">Kompaktna</option><option value="normal">Normalna</option><option value="large">Velika</option></select></label></div>
      <div><label>CSV ločilo za Excel<br><select id="cfgDelim" style="width:100%"><option value=";">Podpičje (;) - EU Excel</option><option value=",">Vejica (,)</option></select></label></div>
      <div><label>Osveževanje (ms)<br><input id="cfgRefresh" type="number" min="500" max="30000" style="width:100%"></label></div>
      <div><label>Časovni pas (UTC + ure)<br><input id="cfgTz" type="number" min="-12" max="14" style="width:100%"></label></div>
    </div>
    <div style="margin-top:14px">
      <button class="btn primary" onclick="saveSettings()">Shrani nastavitve</button>
      <span id="cfgMsg" style="margin-left:10px;color:var(--ok)"></span>
    </div>
  </div>
  <div class="card">
    <h3>Varnostna kopija (Backup &amp; Restore)</h3>
    <p style="color:var(--muted)">Izvozite ali obnovite vse nastavitve ESP32 naprave v JSON formatu.</p>
    <div style="display:flex;gap:10px;flex-wrap:wrap;align-items:center">
      <a class="btn primary" href="/api/backup" download="kliclink_backup.json" style="text-decoration:none">Prenesi Backup (.json)</a>
      <input type="file" id="restoreFile" accept=".json">
      <button class="btn" onclick="restoreBackup()">Obnovi iz datoteke</button>
    </div>
  </div>
</div>

<script>
let allCalls=[];
let timer=null;
function todayISO(){const d=new Date();return d.toISOString().slice(0,10);}
document.getElementById('datePick').value=todayISO();

function showTab(id,btn){
  document.querySelectorAll('.section').forEach(s=>s.classList.remove('active'));
  document.getElementById('tab-'+id).classList.add('active');
  document.querySelectorAll('header .btn').forEach(b=>b.classList.remove('primary'));
  if(btn)btn.classList.add('primary');
  if(id==='logs')loadLogs();
  if(id==='wifi')scanWifi();
}

function fmtDur(s){
  const m=Math.floor(s/60),sec=s%60;
  return String(m).padStart(2,'0')+':'+String(sec).padStart(2,'0');
}

function typeBadge(t){
  if(t==='missed')return '<span class="type-tag t-missed">Zgrešen</span>';
  if(t==='outgoing')return '<span class="type-tag t-outgoing">Narejen</span>';
  return '<span class="type-tag t-incoming">Prejet</span>';
}

async function loadCalls(){
  const d=document.getElementById('datePick').value||todayISO();
  try{
    const r=await fetch('/api/calls?date='+encodeURIComponent(d));
    allCalls=await r.json();
    renderTables();
    document.getElementById('statusInfo').textContent='Zadnja osvežitev: '+new Date().toLocaleTimeString();
  }catch(e){}
}

function renderTables(){
  const q=(document.getElementById('searchBox').value||'').toLowerCase();
  const todo=allCalls.filter(c=>!c.calledBack&&(c.number.toLowerCase().includes(q)||c.name.toLowerCase().includes(q)));
  const done=allCalls.filter(c=>c.calledBack&&(c.number.toLowerCase().includes(q)||c.name.toLowerCase().includes(q)));
  document.getElementById('todoCount').textContent=todo.length;
  document.getElementById('doneCount').textContent=done.length;

  const tb1=document.getElementById('todoBody');
  tb1.innerHTML=todo.length?todo.slice().reverse().map(c=>`
    <tr>
      <td><input type="checkbox" class="cb" onchange="toggleCall('${c.id}',true)"></td>
      <td class="mono"><a class="tel" href="tel:${c.number}">${c.number}</a></td>
      <td>${c.name}</td>
      <td>${typeBadge(c.type)}</td>
      <td class="mono">${c.datetime.slice(11)}</td>
      <td class="mono">${fmtDur(c.duration)}</td>
    </tr>`).join(''):'<tr><td colspan="6" class="empty">Vsi klici so že obdelani!</td></tr>';

  const tb2=document.getElementById('doneBody');
  tb2.innerHTML=done.length?done.slice().reverse().map(c=>`
    <tr class="done-row">
      <td><input type="checkbox" class="cb" checked onchange="toggleCall('${c.id}',false)"></td>
      <td class="mono"><a class="tel" href="tel:${c.number}">${c.number}</a></td>
      <td>${c.name}</td>
      <td>${typeBadge(c.type)}</td>
      <td class="mono">${c.datetime.slice(11)}</td>
      <td class="mono">${c.calledBackAt||''}</td>
    </tr>`).join(''):'<tr><td colspan="6" class="empty">Še ni označenih povratnih klicev.</td></tr>';
}

async function toggleCall(id,done){
  const d=document.getElementById('datePick').value||todayISO();
  await fetch('/api/toggle?date='+encodeURIComponent(d)+'&id='+encodeURIComponent(id)+'&done='+(done?1:0),{method:'POST'});
  await loadCalls();
}

function exportCsv(){
  const d=document.getElementById('datePick').value||todayISO();
  window.location='/api/export?date='+encodeURIComponent(d);
}

async function loadLogs(){
  const r=await fetch('/api/logs');
  const files=await r.json();
  const el=document.getElementById('logsList');
  if(!files.length){el.innerHTML='<div class="empty">Ni shranjenih CSV logov.</div>';return;}
  el.innerHTML=files.map(f=>`
    <div class="wifi-item">
      <div><strong>${f.name}</strong> <span style="color:var(--muted)">(${f.size} B)</span></div>
      <div style="display:flex;gap:8px">
        <a class="btn primary" href="/api/export?date=${f.date}" style="text-decoration:none">CSV (Excel)</a>
        <button class="btn danger" onclick="delLog('${f.date}')">Izbriši</button>
      </div>
    </div>`).join('');
}

async function delLog(d){
  if(!confirm('Res izbrišem log za '+d+'?'))return;
  await fetch('/api/logs/delete?date='+encodeURIComponent(d),{method:'POST'});
  loadLogs();
}

async function scanWifi(){
  document.getElementById('wifiList').innerHTML='<div class="empty">Skeniranje WiFi omrežij...</div>';
  const r=await fetch('/api/wifi/scan');
  const nets=await r.json();
  if(!nets.length){document.getElementById('wifiList').innerHTML='<div class="empty">Ni najdenih omrežij.</div>';return;}
  document.getElementById('wifiList').innerHTML=nets.map(n=>`
    <div class="wifi-item" onclick="document.getElementById('wifiSsid').value='${n.ssid.replace(/'/g,"\\'")}'">
      <div><strong>${n.ssid}</strong> ${n.enc?'🔒':'🔓'}</div>
      <div class="mono" style="color:var(--muted)">${n.rssi} dBm</div>
    </div>`).join('');
}

async function saveWifi(){
  const ssid=document.getElementById('wifiSsid').value;
  const pass=document.getElementById('wifiPass').value;
  document.getElementById('wifiMsg').textContent='Shranjujem in povezujem...';
  const r=await fetch('/api/wifi/save',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({ssid,pass})});
  const res=await r.json();
  document.getElementById('wifiMsg').textContent=res.msg||'Shranjeno! Ponovno se povezujem...';
}

async function loadSettings(){
  const r=await fetch('/api/settings');
  const s=await r.json();
  document.getElementById('cfgName').value=s.deviceName;
  document.getElementById('cfgTheme').value=s.theme;
  document.getElementById('cfgAccent').value=s.accent;
  document.getElementById('cfgFont').value=s.fontSize;
  document.getElementById('cfgDelim').value=s.csvDelim;
  document.getElementById('cfgRefresh').value=s.refreshMs;
  document.getElementById('cfgTz').value=s.tzOffsetHours;
  document.getElementById('wifiSsid').value=s.wifiSsid||'';
  applyAppearance(s);
}

function applyAppearance(s){
  document.getElementById('devTitle').textContent=s.deviceName||'KlicLink ESP32-C3';
  document.body.classList.toggle('light',s.theme==='light');
  document.body.classList.remove('compact','large');
  if(s.fontSize==='compact')document.body.classList.add('compact');
  if(s.fontSize==='large')document.body.classList.add('large');
  if(s.accent)document.documentElement.style.setProperty('--accent',s.accent);
  if(timer)clearInterval(timer);
  timer=setInterval(loadCalls,Math.max(500,s.refreshMs||2000));
}

async function saveSettings(){
  const body={
    deviceName:document.getElementById('cfgName').value,
    theme:document.getElementById('cfgTheme').value,
    accent:document.getElementById('cfgAccent').value,
    fontSize:document.getElementById('cfgFont').value,
    csvDelim:document.getElementById('cfgDelim').value,
    refreshMs:parseInt(document.getElementById('cfgRefresh').value)||2000,
    tzOffsetHours:parseInt(document.getElementById('cfgTz').value)||1
  };
  await fetch('/api/settings',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)});
  applyAppearance(body);
  document.getElementById('cfgMsg').textContent='Nastavitve shranjene!';
  setTimeout(()=>document.getElementById('cfgMsg').textContent='',2500);
}

async function restoreBackup(){
  const f=document.getElementById('restoreFile').files[0];
  if(!f)return alert('Izberite backup .json datoteko.');
  const txt=await f.text();
  await fetch('/api/restore',{method:'POST',headers:{'Content-Type':'application/json'},body:txt});
  alert('Nastavitve obnovljene!');
  loadSettings();
}

loadSettings().then(loadCalls);
</script>
</body>
</html>)rawliteral";

// ---------------- HTTP Handlers ----------------
void handleRoot() {
  if (apMode && cfg.wifiSsid.length() == 0) {
    // Serve same Web UI; user can open WiFi tab or auto-redirect
  }
  server.send_P(200, "text/html; charset=utf-8", INDEX_HTML);
}

void handleApiCalls() {
  String dateStr = server.hasArg("date") ? server.arg("date") : currentDateStr();
  auto list = readCallsForDate(dateStr);
  String out = "[";
  for (size_t i = 0; i < list.size(); i++) {
    const auto& r = list[i];
    if (i > 0) out += ",";
    out += "{\"id\":\"" + jsonEscape(r.id) + "\"," +
           "\"timestamp\":" + String((long long)r.timestamp) + "," +
           "\"datetime\":\"" + jsonEscape(r.datetime) + "\"," +
           "\"number\":\"" + jsonEscape(r.number) + "\"," +
           "\"name\":\"" + jsonEscape(r.name) + "\"," +
           "\"type\":\"" + jsonEscape(r.type) + "\"," +
           "\"duration\":" + String(r.duration) + "," +
           "\"calledBack\":" + (r.calledBack ? "true" : "false") + "," +
           "\"calledBackAt\":\"" + jsonEscape(r.calledBackAt) + "\"}";
  }
  out += "]";
  server.send(200, "application/json; charset=utf-8", out);
}

void handleApiToggle() {
  String dateStr = server.arg("date");
  String id = server.arg("id");
  bool done = server.arg("done") == "1";
  if (dateStr.length() == 0) dateStr = currentDateStr();
  bool ok = toggleCallBackStatus(dateStr, id, done);
  notifyBleStatus();
  server.send(ok ? 200 : 404, "application/json", ok ? "{\"ok\":true}" : "{\"ok\":false}");
}

void handleApiExport() {
  String dateStr = server.hasArg("date") ? server.arg("date") : currentDateStr();
  auto list = readCallsForDate(dateStr);
  String d = cfg.csvDelim;
  String csv = "\xEF\xBB\xBF"; // UTF-8 BOM for Excel
  csv += "ID" + d + "Cas" + d + "Stevilka" + d + "Ime" + d + "Vrsta" + d + "Trajanje(s)" + d + "Poklicano nazaj" + d + "Cas povratnega klica\r\n";
  for (const auto& r : list) {
    String vrsta = (r.type == "missed") ? "Zgresen" : (r.type == "outgoing" ? "Narejen" : "Prejet");
    csv += r.id + d + r.datetime + d + r.number + d + r.name + d + vrsta + d +
           String(r.duration) + d + (r.calledBack ? "DA" : "NE") + d + r.calledBackAt + "\r\n";
  }
  server.sendHeader("Content-Disposition", "attachment; filename=\"kliclink_" + dateStr + ".csv\"");
  server.send(200, "text/csv; charset=utf-8", csv);
}

void handleApiLogs() {
  ensureLogsDir();
  File root = LittleFS.open("/logs");
  String out = "[";
  bool first = true;
  File f = root.openNextFile();
  while (f) {
    String n = String(f.name());
    if (n.endsWith(".csv")) {
      if (!first) out += ",";
      first = false;
      int slash = n.lastIndexOf('/');
      String base = (slash >= 0) ? n.substring(slash + 1) : n;
      String dateOnly = base.substring(0, base.length() - 4);
      out += "{\"name\":\"" + jsonEscape(base) + "\",\"date\":\"" + jsonEscape(dateOnly) + "\",\"size\":" + String(f.size()) + "}";
    }
    f = root.openNextFile();
  }
  out += "]";
  server.send(200, "application/json; charset=utf-8", out);
}

void handleApiLogsDelete() {
  String d = server.arg("date");
  String path = logPathForDate(d);
  bool ok = LittleFS.exists(path) && LittleFS.remove(path);
  server.send(200, "application/json", ok ? "{\"ok\":true}" : "{\"ok\":false}");
}

void handleWifiScan() {
  int n = WiFi.scanNetworks();
  String out = "[";
  for (int i = 0; i < n; i++) {
    if (i > 0) out += ",";
    out += "{\"ssid\":\"" + jsonEscape(WiFi.SSID(i)) + "\"," +
           "\"rssi\":" + String(WiFi.RSSI(i)) + "," +
           "\"enc\":" + (WiFi.encryptionType(i) == WIFI_AUTH_OPEN ? "false" : "true") + "}";
  }
  out += "]";
  WiFi.scanDelete();
  server.send(200, "application/json; charset=utf-8", out);
}

void handleWifiSave() {
  String body = server.arg("plain");
  String ssid = extractJsonStr(body, "ssid");
  String pass = extractJsonStr(body, "pass");
  if (ssid.length() == 0) {
    server.send(400, "application/json", "{\"ok\":false,\"msg\":\"Manjka SSID\"}");
    return;
  }
  cfg.wifiSsid = ssid;
  cfg.wifiPass = pass;
  saveConfig();
  server.send(200, "application/json", "{\"ok\":true,\"msg\":\"Shranjeno! ESP32 se povezuje na WiFi...\"}");
  delay(600);
  ESP.restart();
}

void handleGetSettings() {
  String j = "{";
  j += "\"wifiSsid\":\"" + jsonEscape(cfg.wifiSsid) + "\",";
  j += "\"deviceName\":\"" + jsonEscape(cfg.deviceName) + "\",";
  j += "\"theme\":\"" + jsonEscape(cfg.theme) + "\",";
  j += "\"accent\":\"" + jsonEscape(cfg.accent) + "\",";
  j += "\"fontSize\":\"" + jsonEscape(cfg.fontSize) + "\",";
  j += "\"csvDelim\":\"" + jsonEscape(cfg.csvDelim) + "\",";
  j += "\"refreshMs\":" + String(cfg.refreshMs) + ",";
  j += "\"tzOffsetHours\":" + String(cfg.tzOffsetHours);
  j += "}";
  server.send(200, "application/json; charset=utf-8", j);
}

void handlePostSettings() {
  String body = server.arg("plain");
  String s;
  s = extractJsonStr(body, "deviceName"); if (s.length() > 0) cfg.deviceName = s;
  s = extractJsonStr(body, "theme"); if (s.length() > 0) cfg.theme = s;
  s = extractJsonStr(body, "accent"); if (s.length() > 0) cfg.accent = s;
  s = extractJsonStr(body, "fontSize"); if (s.length() > 0) cfg.fontSize = s;
  s = extractJsonStr(body, "csvDelim"); if (s == ";" || s == ",") cfg.csvDelim = s;
  int r = (int)extractJsonLong(body, "refreshMs", cfg.refreshMs);
  if (r >= 500 && r <= 30000) cfg.refreshMs = r;
  cfg.tzOffsetHours = (int)extractJsonLong(body, "tzOffsetHours", cfg.tzOffsetHours);
  saveConfig();
  server.send(200, "application/json", "{\"ok\":true}");
}

void handleBackup() {
  File f = LittleFS.open("/config.json", "r");
  String data = f ? f.readString() : "{}";
  if (f) f.close();
  server.sendHeader("Content-Disposition", "attachment; filename=\"kliclink_backup.json\"");
  server.send(200, "application/json; charset=utf-8", data);
}

void handleRestore() {
  String body = server.arg("plain");
  if (body.length() < 2) {
    server.send(400, "application/json", "{\"ok\":false}");
    return;
  }
  File f = LittleFS.open("/config.json", "w");
  if (f) {
    f.print(body);
    f.close();
  }
  loadConfig();
  server.send(200, "application/json", "{\"ok\":true}");
}

// ---------------- Arduino Setup & Loop ----------------
void setup() {
  Serial.begin(115200);
  delay(300);
  Serial.println("\n=== KlicLink ESP32-C3 Boot ===");

  if (!LittleFS.begin(true)) {
    Serial.println("[FS] LittleFS mount failed!");
  } else {
    ensureLogsDir();
    loadConfig();
  }

  if (!connectToSavedWifi()) {
    startApMode();
  }

  setupBle();

  server.on("/", HTTP_GET, handleRoot);
  server.on("/api/calls", HTTP_GET, handleApiCalls);
  server.on("/api/toggle", HTTP_POST, handleApiToggle);
  server.on("/api/export", HTTP_GET, handleApiExport);
  server.on("/api/logs", HTTP_GET, handleApiLogs);
  server.on("/api/logs/delete", HTTP_POST, handleApiLogsDelete);
  server.on("/api/wifi/scan", HTTP_GET, handleWifiScan);
  server.on("/api/wifi/save", HTTP_POST, handleWifiSave);
  server.on("/api/settings", HTTP_GET, handleGetSettings);
  server.on("/api/settings", HTTP_POST, handlePostSettings);
  server.on("/api/backup", HTTP_GET, handleBackup);
  server.on("/api/restore", HTTP_POST, handleRestore);
  server.onNotFound(handleRoot); // Captive portal catch-all
  server.begin();
  Serial.println("[HTTP] WebServer ready on port 80");
}

void loop() {
  if (apMode) dnsServer.processNextRequest();
  server.handleClient();

  // Apply BLE time sync
  if (pendingTimeSync > 0) {
    struct timeval tv;
    tv.tv_sec = (time_t)pendingTimeSync;
    tv.tv_usec = 0;
    settimeofday(&tv, nullptr);
    pendingTimeSync = 0;
    Serial.println("[TIME] Synced clock from Android via BLE");
    notifyBleStatus();
  }

  // Process queued BLE call packets safely in main loop
  std::vector<String> batch;
  portENTER_CRITICAL(&bleMux);
  if (!pendingPackets.empty()) {
    batch.swap(pendingPackets);
  }
  portEXIT_CRITICAL(&bleMux);

  if (!batch.empty()) {
    for (const auto& pkt : batch) {
      upsertCallFromJson(pkt);
    }
    notifyBleStatus();
  }

  if (millis() - lastStatusNotifyMs > 10000) {
    lastStatusNotifyMs = millis();
    notifyBleStatus();
  }
}
