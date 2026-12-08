/*
 * KlicLink ESP32-C3 Firmware (Nativno za Arduino-ESP32 Core 4.0.0 / ESP-IDF 6.x)
 * -----------------------------------------------------------------------------
 * - Vgrajen BLE GATT streznik (<BLE.h> iz jedra 4.0.0, brez zunanjih knjiznic)
 * - Vgrajen 5x7 I2C SSD1306 gonilnik (podpora za 0.42" 72x40 in 0.96" 128x64 OLED)
 * - Dnevna CSV baza na SPIFFS + Real-Time dvopanelni spletni vmesnik + Excel izvoz
 * - mDNS (http://kliclink.local) + Samodejni zimski/letni cas (POSIX TZ) + Captive Portal
 * - SMS posredovanje (dvosmerno Telefon <-> ESP32) + Click-to-Call + Reset gumb ob zagonu
 *
 * Nastavitve v Arduino IDE (Tools):
 * - Board: ESP32C3 Dev Module
 * - USB CDC On Boot: Enabled
 * - Flash Mode: DIO | Flash Size: 4MB (32Mb)
 * - Partition Scheme: Default 4MB with spiffs
 */

#include <WiFi.h>
#include <WebServer.h>
#include <DNSServer.h>
#include <ESPmDNS.h>
#include <Wire.h>
#include <SPIFFS.h>
#include <BLE.h>
#include <time.h>
#include <sys/time.h>
#include <stdlib.h>
#include <vector>

// ---------------- BLE GATT UUID (enako kot Android KlicLink) ----------------
#define SERVICE_UUID        "4fafc201-1fb5-459e-8fcc-c5c9c331914b"
#define CHAR_CALL_UUID      "beb5483e-36e1-4688-b7f5-ea07361b26a8"
#define CHAR_STATUS_UUID    "beb5483f-36e1-4688-b7f5-ea07361b26a8"
#define CHAR_TIME_UUID      "beb54840-36e1-4688-b7f5-ea07361b26a8"
#define CHAR_CONFIG_UUID    "beb54841-36e1-4688-b7f5-ea07361b26a8"

// ---------------- Nastavitve naprave ----------------
String cfgWifiSsid     = "";
String cfgWifiPass     = "";
String cfgDeviceName   = "KlicLink-ESP32C3";
String cfgHostname     = "kliclink";                  // http://kliclink.local
String cfgTzPosix      = "CET-1CEST,M3.5.0,M10.5.0/3"; // Slovenija (zimski/letni cas)
String cfgTheme        = "dark";
String cfgAccent       = "#22d3ee";
String cfgFontSize     = "normal";
int    cfgFontScale    = 100;                         // Globalna velikost pisave v % (75 - 160)
String cfgCsvDelim     = ";";
int    cfgRefreshMs    = 2000;
String cfgOledMode     = "72x40";                     // "72x40" | "128x64" | "off"
int    cfgOledSda      = 5;                           // C3 0.42" OLED (pogosto 5/6 ali 8/9)
int    cfgOledScl      = 6;
int    cfgOledAddr     = 0x3C;
int    cfgResetPin     = 9;                           // BOOT gumb na ESP32-C3 (GPIO 9, aktivno LOW)
int    cfgResetPromptSec = 3;                         // Cakanje na pritisk ob zagonu (s)
int    cfgResetHoldSec   = 5;                         // Cas drzanja gumba za reset (s)
bool   cfgAutoDoneEnabled  = true;                    // Samodejno oznaci kot opravljeno po trajanju
int    cfgAutoDoneSec      = 120;                     // Prag trajanja v sekundah (1 - 300s, privzeto 2 min)
bool   cfgSmsFwdEnabled    = false;                   // Posredovanje SMS na drugo stevilko
String cfgSmsFwdNum        = "";                      // Ciljna stevilka za SMS
bool   cfgSmsIncludeSender = true;                    // Vkljuci stevilko/ime posiljatelja
String cfgSmsFilter        = "";                      // Neobvezni filter besed ali stevilk

struct CallRecord {
  String id;
  long long timestamp;
  String datetime;
  String number;
  String name;
  String type;
  int duration;
  bool calledBack;
  String calledBackAt;
};

struct SmsLogItem {
  String datetime;
  String sender;
  String target;
  String preview;
  bool ok;
};

std::vector<CallRecord> g_calls;
std::vector<SmsLogItem> g_smsLogs;
WebServer server(80);
DNSServer dnsServer;
bool apMode = false;
bool bleClientConnected = false;
bool hasClientConnected = false;
bool oledReady = false;
bool wireStarted = false;
String lastCallerBanner = "";
String statusHeadline = "Pripravljen";
String statusDetail = "Cakam povezavo";
unsigned long statusEventMs = 0;
unsigned long lastWebActivityMs = 0;
unsigned long lastOledRefreshMs = 0;
uint8_t oledPageIdx = 0;
bool pendingRestart = false;
unsigned long restartAtMs = 0;

// Predpomnjeni stevci za danasnji dan (brez nenehnega branja SPIFFS)
int cachedPending = 0;
int cachedDone = 0;
String cachedStatsDate = "";

// BLE objekti (Core 4.0.0 vrednostni handle-i)
BLECharacteristic callChar;
BLECharacteristic statusChar;
BLECharacteristic timeChar;
BLECharacteristic configChar;

SemaphoreHandle_t bleMutex = nullptr;
std::vector<String> rxRawChunks;
std::vector<String> rxCfgChunks;
String bleStreamBuffer = "";
String bleCfgBuffer = "";
volatile long long pendingTimeSync = 0;
unsigned long lastStatusNotifyMs = 0;

// ---------------- Vgrajen lahek 5x7 SSD1306 I2C gonilnik ----------------
static uint8_t oledBuf[128 * 8];

static const uint8_t FONT5X7[][5] PROGMEM = {
  {0x00,0x00,0x00,0x00,0x00},{0x00,0x00,0x5F,0x00,0x00},{0x00,0x07,0x00,0x07,0x00},{0x14,0x7F,0x14,0x7F,0x14},
  {0x24,0x2A,0x7F,0x2A,0x12},{0x23,0x13,0x08,0x64,0x62},{0x36,0x49,0x55,0x22,0x50},{0x00,0x05,0x03,0x00,0x00},
  {0x00,0x1C,0x22,0x41,0x00},{0x00,0x41,0x22,0x1C,0x00},{0x08,0x2A,0x1C,0x2A,0x08},{0x08,0x08,0x3E,0x08,0x08},
  {0x00,0x50,0x30,0x00,0x00},{0x08,0x08,0x08,0x08,0x08},{0x00,0x60,0x60,0x00,0x00},{0x20,0x10,0x08,0x04,0x02},
  {0x3E,0x51,0x49,0x45,0x3E},{0x00,0x42,0x7F,0x40,0x00},{0x42,0x61,0x51,0x49,0x46},{0x21,0x41,0x45,0x4B,0x31},
  {0x18,0x14,0x12,0x7F,0x10},{0x27,0x45,0x45,0x45,0x39},{0x3C,0x4A,0x49,0x49,0x30},{0x01,0x71,0x09,0x05,0x03},
  {0x36,0x49,0x49,0x49,0x36},{0x06,0x49,0x49,0x29,0x1E},{0x00,0x36,0x36,0x00,0x00},{0x00,0x56,0x36,0x00,0x00},
  {0x08,0x14,0x22,0x41,0x00},{0x14,0x14,0x14,0x14,0x14},{0x00,0x41,0x22,0x14,0x08},{0x02,0x01,0x51,0x09,0x06},
  {0x32,0x49,0x79,0x41,0x3E},{0x7E,0x11,0x11,0x11,0x7E},{0x7F,0x49,0x49,0x49,0x36},{0x3E,0x41,0x41,0x41,0x22},
  {0x7F,0x41,0x41,0x22,0x1C},{0x7F,0x49,0x49,0x49,0x41},{0x7F,0x09,0x09,0x09,0x01},{0x3E,0x41,0x49,0x49,0x7A},
  {0x7F,0x08,0x08,0x08,0x7F},{0x00,0x41,0x7F,0x41,0x00},{0x20,0x40,0x41,0x3F,0x01},{0x7F,0x08,0x14,0x22,0x41},
  {0x7F,0x40,0x40,0x40,0x40},{0x7F,0x02,0x0C,0x02,0x7F},{0x7F,0x04,0x08,0x10,0x7F},{0x3E,0x41,0x41,0x41,0x3E},
  {0x7F,0x09,0x09,0x09,0x06},{0x3E,0x41,0x51,0x21,0x5E},{0x7F,0x09,0x19,0x29,0x46},{0x46,0x49,0x49,0x49,0x31},
  {0x01,0x01,0x7F,0x01,0x01},{0x3F,0x40,0x40,0x40,0x3F},{0x1F,0x20,0x40,0x20,0x1F},{0x3F,0x40,0x38,0x40,0x3F},
  {0x63,0x14,0x08,0x14,0x63},{0x07,0x08,0x70,0x08,0x07},{0x61,0x51,0x49,0x45,0x43},{0x00,0x7F,0x41,0x41,0x00},
  {0x02,0x04,0x08,0x10,0x20},{0x00,0x41,0x41,0x7F,0x00},{0x04,0x02,0x01,0x02,0x04},{0x40,0x40,0x40,0x40,0x40},
  {0x00,0x01,0x02,0x04,0x00},{0x20,0x54,0x54,0x54,0x78},{0x7F,0x48,0x44,0x44,0x38},{0x38,0x44,0x44,0x44,0x20},
  {0x38,0x44,0x44,0x48,0x7F},{0x38,0x54,0x54,0x54,0x18},{0x08,0x7E,0x09,0x01,0x02},{0x0C,0x52,0x52,0x52,0x3E},
  {0x7F,0x08,0x04,0x04,0x78},{0x00,0x44,0x7D,0x40,0x00},{0x20,0x40,0x44,0x3D,0x00},{0x7F,0x10,0x28,0x44,0x00},
  {0x00,0x41,0x7F,0x40,0x00},{0x7C,0x04,0x18,0x04,0x78},{0x7C,0x08,0x04,0x04,0x78},{0x38,0x44,0x44,0x44,0x38},
  {0x7C,0x14,0x14,0x14,0x08},{0x08,0x14,0x14,0x18,0x7C},{0x7C,0x08,0x04,0x04,0x08},{0x48,0x54,0x54,0x54,0x20},
  {0x04,0x3F,0x44,0x40,0x20},{0x3C,0x40,0x40,0x20,0x7C},{0x1C,0x20,0x40,0x20,0x1C},{0x3C,0x40,0x30,0x40,0x3C},
  {0x44,0x28,0x10,0x28,0x44},{0x0C,0x50,0x50,0x50,0x3C},{0x44,0x64,0x54,0x4C,0x44}
};

void oledCmd(uint8_t c) {
  Wire.beginTransmission(cfgOledAddr);
  Wire.write(0x00);
  Wire.write(c);
  Wire.endTransmission();
}

void oledClear() {
  memset(oledBuf, 0, sizeof(oledBuf));
}

String toOledAscii(const String& s) {
  String out;
  out.reserve(s.length());
  for (size_t i = 0; i < s.length(); i++) {
    uint8_t b = (uint8_t)s[i];
    if (b >= 32 && b <= 122) {
      out += (char)b;
    } else if (b == 0xC4 && i + 1 < s.length()) {
      uint8_t b2 = (uint8_t)s[++i];
      if (b2 == 0x8C) out += 'C';
      else if (b2 == 0x8D) out += 'c';
      else if (b2 == 0x86) out += 'C';
      else if (b2 == 0x87) out += 'c';
      else if (b2 == 0x90) out += 'D';
      else if (b2 == 0x91) out += 'd';
    } else if (b == 0xC5 && i + 1 < s.length()) {
      uint8_t b2 = (uint8_t)s[++i];
      if (b2 == 0xA0) out += 'S';
      else if (b2 == 0xA1) out += 's';
      else if (b2 == 0xBD) out += 'Z';
      else if (b2 == 0xBE) out += 'z';
    } else if (b == 0xE2 && i + 2 < s.length()) {
      i += 2;
      out += '-';
    } else if (b < 0x80) {
      out += ' ';
    }
  }
  return out;
}

void oledDrawTextLine(int page, int xStart, const String& rawText) {
  if (page < 0 || page > 7) return;
  String text = toOledAscii(rawText);
  int x = xStart;
  for (size_t i = 0; i < text.length() && x < 123; i++) {
    char c = text[i];
    if (c < 32 || c > 122) c = '?';
    int idx = c - 32;
    for (int col = 0; col < 5 && x < 128; col++) {
      oledBuf[page * 128 + x++] = pgm_read_byte(&FONT5X7[idx][col]);
    }
    if (x < 128) oledBuf[page * 128 + x++] = 0x00;
  }
}

void oledFlush() {
  if (!oledReady || cfgOledMode == "off") return;
  if (cfgOledMode == "72x40") {
    for (uint8_t p = 0; p < 5; p++) {
      oledCmd(0xB0 + p + 3);
      oledCmd(0x00 + (28 & 0x0F));
      oledCmd(0x10 + ((28 >> 4) & 0x0F));
      for (int off = 0; off < 72; off += 16) {
        Wire.beginTransmission(cfgOledAddr);
        Wire.write(0x40);
        int chunk = min(16, 72 - off);
        for (int k = 0; k < chunk; k++) Wire.write(oledBuf[p * 128 + off + k]);
        Wire.endTransmission();
      }
    }
  } else {
    for (uint8_t p = 0; p < 8; p++) {
      oledCmd(0xB0 + p);
      oledCmd(0x00);
      oledCmd(0x10);
      for (int off = 0; off < 128; off += 16) {
        Wire.beginTransmission(cfgOledAddr);
        Wire.write(0x40);
        for (int k = 0; k < 16; k++) Wire.write(oledBuf[p * 128 + off + k]);
        Wire.endTransmission();
      }
    }
  }
}

bool probeOledPins(int sda, int scl) {
  if (wireStarted) {
    Wire.end();
    wireStarted = false;
  }
  Wire.begin(sda, scl);
  wireStarted = true;
  Wire.setClock(400000);
  Wire.beginTransmission(cfgOledAddr);
  return Wire.endTransmission() == 0;
}

void initOled() {
  if (cfgOledMode == "off") { oledReady = false; return; }
  if (!probeOledPins(cfgOledSda, cfgOledScl)) {
    if (cfgOledSda != 8 && probeOledPins(8, 9)) {
      cfgOledSda = 8;
      cfgOledScl = 9;
    } else {
      oledReady = false;
      Serial.println("[OLED] Zaslon ni najden na I2C");
      return;
    }
  }
  const uint8_t initSeq[] = {
    0xAE,0xD5,0x80,0xA8,0x3F,0xD3,0x00,0x40,
    0x8D,0x14,0x20,0x02,0xA1,0xC8,0xDA,0x12,
    0x81,0xCF,0xD9,0xF1,0xDB,0x40,0xA4,0xA6,0xAF
  };
  for (size_t i = 0; i < sizeof(initSeq); i++) oledCmd(initSeq[i]);
  oledReady = true;
  oledClear();
  oledDrawTextLine(0, 0, "KlicLink C3");
  oledDrawTextLine(1, 0, "WiFi zagon...");
  oledFlush();
}

// ---------------- Casovni pas in zimski/letni cas (DST) ----------------
void applyTimezone() {
  setenv("TZ", cfgTzPosix.c_str(), 1);
  tzset();
}

String formatEpochDate(long long ts) {
  applyTimezone();
  time_t t = (time_t)ts;
  struct tm tmInfo;
  localtime_r(&t, &tmInfo);
  char buf[16];
  snprintf(buf, sizeof(buf), "%04d-%02d-%02d", tmInfo.tm_year + 1900, tmInfo.tm_mon + 1, tmInfo.tm_mday);
  return String(buf);
}

String formatEpochDateTime(long long ts) {
  applyTimezone();
  time_t t = (time_t)ts;
  struct tm tmInfo;
  localtime_r(&t, &tmInfo);
  char buf[24];
  snprintf(buf, sizeof(buf), "%04d-%02d-%02d %02d:%02d:%02d",
           tmInfo.tm_year + 1900, tmInfo.tm_mon + 1, tmInfo.tm_mday,
           tmInfo.tm_hour, tmInfo.tm_min, tmInfo.tm_sec);
  return String(buf);
}

String currentTimeShort() {
  time_t now = time(nullptr);
  if (now < 1700000000) return "--:--";
  applyTimezone();
  struct tm tmInfo;
  localtime_r(&now, &tmInfo);
  char buf[8];
  snprintf(buf, sizeof(buf), "%02d:%02d", tmInfo.tm_hour, tmInfo.tm_min);
  return String(buf);
}

String currentDstLabel() {
  time_t now = time(nullptr);
  if (now < 1700000000) return "Cakam cas";
  applyTimezone();
  struct tm tmInfo;
  localtime_r(&now, &tmInfo);
  return (tmInfo.tm_isdst > 0) ? "Letni cas (DST)" : "Zimski cas";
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

// ---------------- JSON & CSV pomocniki ----------------
String jsonEscape(const String& s) {
  String out = "";
  out.reserve(s.length() + 8);
  for (size_t i = 0; i < s.length(); i++) {
    char c = s[i];
    if (c == '"') out += "\\\"";
    else if (c == '\\') out += "\\\\";
    else if (c == '\n') out += "\\n";
    else if (c == '\r' || c == '\t') {}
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
      if (c == '\\' && p + 1 < (int)json.length()) { p++; val += json[p]; }
      else if (c == '"') break;
      else val += c;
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

long long extractJsonLong(const String& json, const String& key, long long defVal) {
  String s = extractJsonStr(json, key);
  return s.length() ? atoll(s.c_str()) : defVal;
}

bool extractJsonBool(const String& json, const String& key, bool defVal) {
  String s = extractJsonStr(json, key);
  if (!s.length()) return defVal;
  s.toLowerCase();
  if (s == "true" || s == "1") return true;
  if (s == "false" || s == "0") return false;
  return defVal;
}

// ---------------- Konfiguracija (/config.json) ----------------
void saveConfig() {
  File f = SPIFFS.open("/config.json", "w");
  if (!f) return;
  String j = "{";
  j += "\"wifiSsid\":\"" + jsonEscape(cfgWifiSsid) + "\",";
  j += "\"wifiPass\":\"" + jsonEscape(cfgWifiPass) + "\",";
  j += "\"deviceName\":\"" + jsonEscape(cfgDeviceName) + "\",";
  j += "\"hostname\":\"" + jsonEscape(cfgHostname) + "\",";
  j += "\"tzPosix\":\"" + jsonEscape(cfgTzPosix) + "\",";
  j += "\"theme\":\"" + jsonEscape(cfgTheme) + "\",";
  j += "\"accent\":\"" + jsonEscape(cfgAccent) + "\",";
  j += "\"fontSize\":\"" + jsonEscape(cfgFontSize) + "\",";
  j += "\"fontScale\":" + String(cfgFontScale) + ",";
  j += "\"csvDelim\":\"" + jsonEscape(cfgCsvDelim) + "\",";
  j += "\"refreshMs\":" + String(cfgRefreshMs) + ",";
  j += "\"oledMode\":\"" + jsonEscape(cfgOledMode) + "\",";
  j += "\"oledSda\":" + String(cfgOledSda) + ",";
  j += "\"oledScl\":" + String(cfgOledScl) + ",";
  j += "\"resetPin\":" + String(cfgResetPin) + ",";
  j += "\"resetPromptSec\":" + String(cfgResetPromptSec) + ",";
  j += "\"resetHoldSec\":" + String(cfgResetHoldSec) + ",";
  j += "\"autoDoneEnabled\":" + String(cfgAutoDoneEnabled ? "true" : "false") + ",";
  j += "\"autoDoneSec\":" + String(cfgAutoDoneSec) + ",";
  j += "\"smsFwdEnabled\":" + String(cfgSmsFwdEnabled ? "true" : "false") + ",";
  j += "\"smsFwdNum\":\"" + jsonEscape(cfgSmsFwdNum) + "\",";
  j += "\"smsIncludeSender\":" + String(cfgSmsIncludeSender ? "true" : "false") + ",";
  j += "\"smsFilter\":\"" + jsonEscape(cfgSmsFilter) + "\"";
  j += "}";
  f.print(j);
  f.close();
}

void loadConfig() {
  if (!SPIFFS.exists("/config.json")) { saveConfig(); return; }
  File f = SPIFFS.open("/config.json", "r");
  if (!f) return;
  String raw = f.readString();
  f.close();

  String s;
  s = extractJsonStr(raw, "wifiSsid"); if (raw.indexOf("\"wifiSsid\"") >= 0) cfgWifiSsid = s;
  s = extractJsonStr(raw, "wifiPass"); if (raw.indexOf("\"wifiPass\"") >= 0) cfgWifiPass = s;
  s = extractJsonStr(raw, "deviceName"); if (s.length()) cfgDeviceName = s;
  s = extractJsonStr(raw, "hostname"); if (s.length()) cfgHostname = s;
  s = extractJsonStr(raw, "tzPosix"); if (s.length()) cfgTzPosix = s;
  s = extractJsonStr(raw, "theme"); if (s.length()) cfgTheme = s;
  s = extractJsonStr(raw, "accent"); if (s.length()) cfgAccent = s;
  s = extractJsonStr(raw, "fontSize"); if (s.length()) cfgFontSize = s;
  int fs = (int)extractJsonLong(raw, "fontScale", (cfgFontSize == "compact") ? 85 : ((cfgFontSize == "large") ? 115 : 100));
  if (fs >= 75 && fs <= 160) cfgFontScale = fs;
  s = extractJsonStr(raw, "csvDelim"); if (s == ";" || s == ",") cfgCsvDelim = s;
  int r = (int)extractJsonLong(raw, "refreshMs", 2000);
  if (r >= 500 && r <= 30000) cfgRefreshMs = r;
  s = extractJsonStr(raw, "oledMode"); if (s.length()) cfgOledMode = s;
  cfgOledSda = (int)extractJsonLong(raw, "oledSda", 5);
  cfgOledScl = (int)extractJsonLong(raw, "oledScl", 6);
  int rp = (int)extractJsonLong(raw, "resetPin", 9);
  if (rp >= 0 && rp <= 21) cfgResetPin = rp;
  int rpr = (int)extractJsonLong(raw, "resetPromptSec", 3);
  if (rpr >= 0 && rpr <= 30) cfgResetPromptSec = rpr;
  int rhl = (int)extractJsonLong(raw, "resetHoldSec", 5);
  if (rhl >= 1 && rhl <= 30) cfgResetHoldSec = rhl;
  if (raw.indexOf("\"autoDoneEnabled\"") >= 0) cfgAutoDoneEnabled = extractJsonBool(raw, "autoDoneEnabled", true);
  int ads = (int)extractJsonLong(raw, "autoDoneSec", 120);
  if (ads >= 1 && ads <= 300) cfgAutoDoneSec = ads;
  if (raw.indexOf("\"smsFwdEnabled\"") >= 0) cfgSmsFwdEnabled = extractJsonBool(raw, "smsFwdEnabled", false);
  if (raw.indexOf("\"smsFwdNum\"") >= 0) cfgSmsFwdNum = extractJsonStr(raw, "smsFwdNum");
  if (raw.indexOf("\"smsIncludeSender\"") >= 0) cfgSmsIncludeSender = extractJsonBool(raw, "smsIncludeSender", true);
  if (raw.indexOf("\"smsFilter\"") >= 0) cfgSmsFilter = extractJsonStr(raw, "smsFilter");
  applyTimezone();
}

// ---------------- Ponastavitev nastavitev in ciscenje pomnilnika ob zagonu ----------------
void showResetOledLines(const String& l0, const String& l1, const String& l2, const String& l3, const String& l4) {
  if (!oledReady || cfgOledMode == "off") return;
  oledClear();
  oledDrawTextLine(0, 0, l0);
  oledDrawTextLine(1, 0, l1);
  oledDrawTextLine(2, 0, l2);
  oledDrawTextLine(3, 0, l3);
  oledDrawTextLine(4, 0, l4);
  oledFlush();
}

String buildBar(int pct, int width) {
  int fill = (pct * width) / 100;
  if (fill < 0) fill = 0;
  if (fill > width) fill = width;
  String b = "[";
  for (int i = 0; i < width; i++) b += (i < fill) ? "#" : "-";
  b += "]";
  return b;
}

void performFactoryResetAndRestart() {
  Serial.println("[RESET] Ponastavljam nastavitve in cistim SPIFFS pomnilnik...");
  if (cfgOledMode == "72x40") {
    showResetOledLines("BRISEM...", "Cistim", "SPIFFS in", "WiFi", "nastavitve");
  } else {
    showResetOledLines("PONASTAVITEV", "Cistim nastavitve", "in ves pomnilnik", "SPIFFS / WiFi NVS", "Prosim pocakajte...");
  }
  delay(200);
  WiFi.mode(WIFI_STA);
  WiFi.disconnect(true, true);
  SPIFFS.format();
  delay(250);
  if (cfgOledMode == "72x40") {
    showResetOledLines("KONCANO!", "Ponovni", "zagon...", "", "");
  } else {
    showResetOledLines("PONASTAVLJENO!", "Pomnilnik ociscen.", "Ponovni zagon...", "", "");
  }
  delay(1500);
  ESP.restart();
}

void checkBootFactoryReset() {
  if (cfgResetPromptSec <= 0 || cfgResetHoldSec <= 0) return;
  pinMode(cfgResetPin, INPUT_PULLUP);
  Serial.printf("[RESET] Cakam %ds na gumb GPIO%d...\n", cfgResetPromptSec, cfgResetPin);

  unsigned long waitMs = (unsigned long)cfgResetPromptSec * 1000UL;
  unsigned long waitStart = millis();
  int lastRem = -1;
  bool pressed = false;

  while (millis() - waitStart < waitMs) {
    unsigned long elapsed = millis() - waitStart;
    int rem = (int)((waitMs - elapsed + 999UL) / 1000UL);
    if (rem != lastRem) {
      lastRem = rem;
      if (cfgOledMode == "72x40") {
        showResetOledLines("RESET?", "Pritisni", "GPIO" + String(cfgResetPin), "Cakam: " + String(rem) + "s", "(drzi gumb)");
      } else {
        showResetOledLines("KlicLink - Zagon", "Za reset nastavitev:", "PRITISNI GUMB GPIO" + String(cfgResetPin), "Cakam: " + String(rem) + " s", "Ob pritisku drzi " + String(cfgResetHoldSec) + "s");
      }
    }
    if (digitalRead(cfgResetPin) == LOW) {
      delay(40);
      if (digitalRead(cfgResetPin) == LOW) {
        pressed = true;
        break;
      }
    }
    delay(25);
  }

  if (!pressed) return;

  unsigned long holdMs = (unsigned long)cfgResetHoldSec * 1000UL;
  unsigned long holdStart = millis();
  int lastHoldRem = -1;
  bool countdownDone = false;

  while (digitalRead(cfgResetPin) == LOW) {
    unsigned long elapsed = millis() - holdStart;
    if (elapsed >= holdMs) {
      countdownDone = true;
      break;
    }
    int rem = (int)((holdMs - elapsed + 999UL) / 1000UL);
    int pct = (int)((elapsed * 100UL) / holdMs);
    if (rem != lastHoldRem || (elapsed % 200 < 35)) {
      lastHoldRem = rem;
      if (cfgOledMode == "72x40") {
        showResetOledLines("DRZI GUMB!", "Reset cez:", "   " + String(rem) + " s", buildBar(pct, 10), "Ne spusti!");
      } else {
        showResetOledLines("PONASTAVITEV ESP32", "Drzi gumb pritisnjen", "Odstevanje: " + String(rem) + " s", buildBar(pct, 18), "Ne spusti do 0s!");
      }
    }
    delay(30);
  }

  if (!countdownDone) {
    Serial.println("[RESET] Gumb prehitro spuscen - preklicano.");
    showResetOledLines("Preklicano", "Nadaljujem", "zagon...", "", "");
    delay(700);
    return;
  }

  Serial.println("[RESET] Odstevanje koncano - cakam na spust gumba.");
  if (cfgOledMode == "72x40") {
    showResetOledLines("SPUSTI GUMB", "ZDAJ!", "Za reset in", "ciscenje", "pomnilnika");
  } else {
    showResetOledLines("ODSTEVANJE KONCANO!", ">>> SPUSTI GUMB <<<", "Ob spustu sledi:", "Ponastavitev in", "ciscenje pomnilnika");
  }

  while (digitalRead(cfgResetPin) == LOW) {
    delay(30);
  }
  delay(60);
  performFactoryResetAndRestart();
}

// ---------------- Dnevna CSV baza (/log_YYYY-MM-DD.csv na SPIFFS) ----------------
String logPathForDate(const String& dateStr) {
  return "/log_" + dateStr + ".csv";
}

void loadCallsForDate(const String& dateStr) {
  g_calls.clear();
  String path = logPathForDate(dateStr);
  if (!SPIFFS.exists(path)) return;
  File f = SPIFFS.open(path, "r");
  if (!f) return;

  bool firstLine = true;
  while (f.available()) {
    String line = f.readStringUntil('\n');
    line.trim();
    if (!line.length()) continue;
    if (firstLine && line.startsWith("id;")) { firstLine = false; continue; }
    firstLine = false;

    String cols[9];
    int colIdx = 0, start = 0;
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
      g_calls.push_back(rec);
    }
  }
  f.close();
}

void refreshTodayStatsCache(bool forceReload = false) {
  String today = currentDateStr();
  if (forceReload || cachedStatsDate != today) {
    loadCallsForDate(today);
    int p = 0, d = 0;
    for (size_t i = 0; i < g_calls.size(); i++) {
      if (g_calls[i].calledBack) d++; else p++;
    }
    cachedPending = p;
    cachedDone = d;
    cachedStatsDate = today;
  }
}

bool saveCallsForDate(const String& dateStr) {
  File f = SPIFFS.open(logPathForDate(dateStr), "w");
  if (!f) return false;
  f.println("id;timestamp;datetime;number;name;type;duration;called_back;called_back_at");
  for (size_t i = 0; i < g_calls.size(); i++) {
    const CallRecord& r = g_calls[i];
    f.println(sanitizeCsvField(r.id) + ";" + String((long long)r.timestamp) + ";" +
              sanitizeCsvField(r.datetime) + ";" + sanitizeCsvField(r.number) + ";" +
              sanitizeCsvField(r.name) + ";" + sanitizeCsvField(r.type) + ";" +
              String(r.duration) + ";" + (r.calledBack ? "1" : "0") + ";" +
              sanitizeCsvField(r.calledBackAt));
  }
  f.close();
  if (dateStr == currentDateStr()) {
    int p = 0, d = 0;
    for (size_t i = 0; i < g_calls.size(); i++) {
      if (g_calls[i].calledBack) d++; else p++;
    }
    cachedPending = p;
    cachedDone = d;
    cachedStatsDate = dateStr;
  }
  return true;
}

void upsertCallFromJson(const String& json) {
  String id = extractJsonStr(json, "id");
  String num = extractJsonStr(json, "num");
  String name = extractJsonStr(json, "name");
  String type = extractJsonStr(json, "type");
  long long ts = extractJsonLong(json, "ts", 0);
  int dur = (int)extractJsonLong(json, "dur", 0);
  if (!num.length()) return;
  if (ts <= 0) ts = (long long)time(nullptr);
  if (!id.length()) id = String(ts) + "_" + num;
  if (!name.length()) name = "Neznan";
  if (!type.length()) type = "incoming";

  String dateStr = (ts > 1700000000) ? formatEpochDate(ts) : currentDateStr();
  String dtStr = (ts > 1700000000) ? formatEpochDateTime(ts) : currentDateTimeStr();

  loadCallsForDate(dateStr);
  for (size_t i = 0; i < g_calls.size(); i++) {
    if (g_calls[i].id == id) return;
  }

  CallRecord rec;
  rec.id = id;
  rec.timestamp = ts;
  rec.datetime = dtStr;
  rec.number = num;
  rec.name = name;
  rec.type = type;
  rec.duration = dur;
  if (cfgAutoDoneEnabled && dur > cfgAutoDoneSec) {
    rec.calledBack = true;
    rec.calledBackAt = "Samod. (>" + String(cfgAutoDoneSec) + "s)";
  } else {
    rec.calledBack = false;
    rec.calledBackAt = "";
  }
  g_calls.push_back(rec);
  saveCallsForDate(dateStr);
  lastCallerBanner = num;
  Serial.printf("[DB] Shranjen klic %s (%s) v %s\n", num.c_str(), type.c_str(), dateStr.c_str());
}

bool toggleCallBackStatus(const String& dateStr, const String& id, bool done) {
  loadCallsForDate(dateStr);
  bool found = false;
  for (size_t i = 0; i < g_calls.size(); i++) {
    if (g_calls[i].id == id) {
      g_calls[i].calledBack = done;
      g_calls[i].calledBackAt = done ? currentDateTimeStr() : "";
      found = true;
      break;
    }
  }
  return found && saveCallsForDate(dateStr);
}

// ---------------- Dnevnik posredovanih SMS (/sms_log.csv) ----------------
void loadSmsLogs() {
  g_smsLogs.clear();
  if (!SPIFFS.exists("/sms_log.csv")) return;
  File f = SPIFFS.open("/sms_log.csv", "r");
  if (!f) return;
  while (f.available()) {
    String line = f.readStringUntil('\n');
    line.trim();
    if (!line.length() || line.startsWith("datetime;")) continue;
    String cols[5];
    int colIdx = 0, start = 0;
    for (int i = 0; i <= (int)line.length() && colIdx < 5; i++) {
      if (i == (int)line.length() || line[i] == ';') {
        cols[colIdx++] = line.substring(start, i);
        start = i + 1;
      }
    }
    if (colIdx >= 4) {
      SmsLogItem item;
      item.datetime = cols[0];
      item.sender = cols[1];
      item.target = cols[2];
      item.ok = (cols[3] == "1");
      item.preview = (colIdx > 4) ? cols[4] : "";
      g_smsLogs.push_back(item);
      if (g_smsLogs.size() > 30) g_smsLogs.erase(g_smsLogs.begin());
    }
  }
  f.close();
}

void appendSmsLog(const String& sender, const String& target, const String& preview, long long ts, bool ok) {
  SmsLogItem item;
  item.datetime = (ts > 1700000000) ? formatEpochDateTime(ts) : currentDateTimeStr();
  item.sender = sender;
  item.target = target;
  item.preview = preview;
  item.ok = ok;
  g_smsLogs.push_back(item);
  if (g_smsLogs.size() > 30) g_smsLogs.erase(g_smsLogs.begin());

  File f = SPIFFS.open("/sms_log.csv", "w");
  if (!f) return;
  f.println("datetime;sender;target;ok;preview");
  for (size_t i = 0; i < g_smsLogs.size(); i++) {
    const SmsLogItem& r = g_smsLogs[i];
    f.println(sanitizeCsvField(r.datetime) + ";" + sanitizeCsvField(r.sender) + ";" +
              sanitizeCsvField(r.target) + ";" + (r.ok ? "1" : "0") + ";" +
              sanitizeCsvField(r.preview));
  }
  f.close();
}

// ---------------- Osvezitev OLED zaslona (2 fazi: Prvi zaslon vs. Status) ----------------
void updateOledDisplay();
void notifyBleStatus();
void notifyBleConfigJson(const String& payload);

void setEspStatusBanner(const String& headline, const String& detail, bool markConnected) {
  statusHeadline = toOledAscii(headline);
  statusDetail = toOledAscii(detail);
  statusEventMs = millis();
  if (markConnected) hasClientConnected = true;
}

void scheduleRestart(const String& bannerHeadline, const String& bannerDetail, unsigned long delayMs = 950) {
  setEspStatusBanner(bannerHeadline, bannerDetail, true);
  updateOledDisplay();
  pendingRestart = true;
  restartAtMs = millis() + delayMs;
}

int currentSpiffsUsedPct() {
  size_t total = SPIFFS.totalBytes();
  if (total == 0) return 0;
  return (int)((SPIFFS.usedBytes() * 100UL) / total);
}

bool isWebClientRecent() {
  return lastWebActivityMs > 0 && (millis() - lastWebActivityMs < 45000UL);
}

void markWebClientActivity() {
  bool firstWeb = (lastWebActivityMs == 0);
  lastWebActivityMs = millis();
  if (!hasClientConnected || firstWeb) {
    setEspStatusBanner("WWW povezan", server.client().remoteIP().toString(), true);
  }
}

void updateOledDisplay() {
  if (!oledReady || cfgOledMode == "off") return;
  refreshTodayStatsCache(false);

  bool wifiOk = (!apMode && WiFi.status() == WL_CONNECTED);
  String ip = apMode ? WiFi.softAPIP().toString() : (wifiOk ? WiFi.localIP().toString() : "0.0.0.0");
  String dns = cfgHostname + ".local";
  String wifiName = apMode ? "AP:Setup" : (wifiOk ? WiFi.SSID() : (cfgWifiSsid.length() ? ("!" + cfgWifiSsid) : "WiFi:ni nast"));
  String linksCompact = String(bleClientConnected ? "B+" : "B-") +
                        (wifiOk ? " W+" : (apMode ? " AP" : " W-")) +
                        (isWebClientRecent() ? " H+" : "") +
                        (cfgSmsFwdEnabled ? " S+" : "");

  oledClear();
  if (cfgOledMode == "72x40") {
    if (!hasClientConnected) {
      // PRVI ZASLON: aktualne informacije o povezovanju, dokler se ne povezes
      if (oledPageIdx % 2 == 0) {
        oledDrawTextLine(0, 0, "KlicLink " + currentTimeShort());
        oledDrawTextLine(1, 0, "BLE: Cakam");
        oledDrawTextLine(2, 0, apMode ? "AP:Setup" : wifiName.substring(0, 12));
        oledDrawTextLine(3, 0, ip.substring(0, 12));
        oledDrawTextLine(4, 0, dns.substring(0, 12));
      } else {
        oledDrawTextLine(0, 0, "POVEZI SE:");
        oledDrawTextLine(1, 0, "B:" + cfgDeviceName.substring(0, 10));
        oledDrawTextLine(2, 0, apMode ? "WiFi:KlicLnk" : (wifiOk ? ("RSSI:" + String(WiFi.RSSI())) : "Nastavi v app"));
        oledDrawTextLine(3, 0, dns.substring(0, 12));
        oledDrawTextLine(4, 0, "C:" + String(cachedPending) + " OK:" + String(cachedDone));
      }
    } else {
      // STATUS ZASLON po povezavi: vse aktivne povezave + obvestila o statusu
      bool showAlert = (statusEventMs > 0 && (millis() - statusEventMs < 6000UL)) || (oledPageIdx % 2 == 1);
      if (!showAlert) {
        oledDrawTextLine(0, 0, (bleClientConnected ? "BLE:OK " : "BLE:-- ") + currentTimeShort());
        oledDrawTextLine(1, 0, wifiName.substring(0, 12));
        oledDrawTextLine(2, 0, ip.substring(0, 12));
        oledDrawTextLine(3, 0, dns.substring(0, 12));
        oledDrawTextLine(4, 0, linksCompact);
      } else {
        oledDrawTextLine(0, 0, "ST " + linksCompact);
        oledDrawTextLine(1, 0, statusHeadline.substring(0, 12));
        oledDrawTextLine(2, 0, statusDetail.length() ? statusDetail.substring(0, 12) : ip.substring(0, 12));
        oledDrawTextLine(3, 0, "C:" + String(cachedPending) + " OK:" + String(cachedDone));
        oledDrawTextLine(4, 0, wifiName.substring(0, 12));
      }
    }
  } else {
    if (!hasClientConnected) {
      oledDrawTextLine(0, 0, "KlicLink   " + currentTimeShort());
      oledDrawTextLine(1, 0, "Prvi zaslon - cakam");
      oledDrawTextLine(2, 0, "BLE: " + cfgDeviceName.substring(0, 16));
      oledDrawTextLine(3, 0, apMode ? "WiFi: AP KlicLink-Setup" : ("WiFi: " + wifiName.substring(0, 15)));
      oledDrawTextLine(4, 0, "IP:  " + ip);
      oledDrawTextLine(5, 0, "DNS: " + dns);
      oledDrawTextLine(6, 0, "Ura: " + currentDstLabel());
      oledDrawTextLine(7, 0, "Klici C:" + String(cachedPending) + " OK:" + String(cachedDone));
    } else {
      String activeHdr = String(bleClientConnected ? "BLE:OK " : "BLE:-- ") +
                         (wifiOk ? "WiFi:OK " : (apMode ? "AP:OK " : "WiFi:-- ")) +
                         currentTimeShort();
      oledDrawTextLine(0, 0, activeHdr);
      oledDrawTextLine(1, 0, apMode ? "WiFi: AP KlicLink-Setup" : (wifiOk ? ("W:" + wifiName.substring(0, 12) + " " + String(WiFi.RSSI()) + "dBm") : ("WiFi: " + wifiName.substring(0, 15))));
      oledDrawTextLine(2, 0, "IP:" + ip + (isWebClientRecent() ? " [WWW]" : ""));
      oledDrawTextLine(3, 0, "DNS: " + dns);
      oledDrawTextLine(4, 0, "C:" + String(cachedPending) + " OK:" + String(cachedDone) + (cfgSmsFwdEnabled ? " | SMS:ON" : " | SMS:--"));
      oledDrawTextLine(5, 0, "Ura: " + currentDstLabel());
      oledDrawTextLine(6, 0, "STATUS: " + statusHeadline.substring(0, 13));
      oledDrawTextLine(7, 0, statusDetail.length() ? statusDetail.substring(0, 21) : (lastCallerBanner.length() ? ("Zadnji: " + lastCallerBanner) : ""));
    }
  }
  oledFlush();
}

String buildBleStatusJson() {
  refreshTodayStatsCache(false);
  bool wifiOk = (!apMode && WiFi.status() == WL_CONNECTED);
  String ip = apMode ? WiFi.softAPIP().toString() : (wifiOk ? WiFi.localIP().toString() : "0.0.0.0");
  String dns = cfgHostname + ".local";
  int rssi = wifiOk ? WiFi.RSSI() : 0;
  String stNote = statusHeadline + (statusDetail.length() ? (": " + statusDetail) : "");
  return "{\"ip\":\"" + ip + "\",\"dns\":\"" + jsonEscape(dns) +
         "\",\"ap\":" + (apMode ? "true" : "false") +
         ",\"wifiOk\":" + (wifiOk ? "true" : "false") +
         ",\"bleOk\":" + (bleClientConnected ? "true" : "false") +
         ",\"rssi\":" + String(rssi) +
         ",\"ssid\":\"" + jsonEscape(apMode ? "KlicLink-Setup" : (wifiOk ? WiFi.SSID() : cfgWifiSsid)) +
         "\",\"up\":" + String(millis() / 1000UL) +
         ",\"t\":\"" + jsonEscape(currentTimeShort()) +
         "\",\"dst\":\"" + jsonEscape(currentDstLabel()) +
         "\",\"spiffs\":" + String(currentSpiffsUsedPct()) +
         ",\"smsEn\":" + (cfgSmsFwdEnabled ? "true" : "false") +
         ",\"smsNum\":\"" + jsonEscape(cfgSmsFwdNum) +
         "\",\"pending\":" + String(cachedPending) + ",\"done\":" + String(cachedDone) +
         ",\"rstPin\":" + String(cfgResetPin) +
         ",\"rstPrompt\":" + String(cfgResetPromptSec) +
         ",\"rstHold\":" + String(cfgResetHoldSec) +
         ",\"msg\":\"" + jsonEscape(stNote) + "\"}";
}

String buildBleConfigJson() {
  bool wifiOk = (!apMode && WiFi.status() == WL_CONNECTED);
  String ip = apMode ? WiFi.softAPIP().toString() : (wifiOk ? WiFi.localIP().toString() : "0.0.0.0");
  String dns = cfgHostname + ".local";
  int rssi = wifiOk ? WiFi.RSSI() : 0;
  String stNote = statusHeadline + (statusDetail.length() ? (": " + statusDetail) : "");
  return "{\"ev\":\"cfg\",\"ssid\":\"" + jsonEscape(cfgWifiSsid) +
         "\",\"ip\":\"" + ip +
         "\",\"dns\":\"" + jsonEscape(dns) +
         "\",\"ap\":" + (apMode ? "true" : "false") +
         ",\"wifiOk\":" + (wifiOk ? "true" : "false") +
         ",\"bleOk\":" + (bleClientConnected ? "true" : "false") +
         ",\"rssi\":" + String(rssi) +
         ",\"up\":" + String(millis() / 1000UL) +
         ",\"t\":\"" + jsonEscape(currentTimeShort()) +
         "\",\"dst\":\"" + jsonEscape(currentDstLabel()) +
         "\",\"spiffs\":" + String(currentSpiffsUsedPct()) +
         ",\"dev\":\"" + jsonEscape(cfgDeviceName) +
         "\",\"host\":\"" + jsonEscape(cfgHostname) +
         "\",\"tz\":\"" + jsonEscape(cfgTzPosix) +
         "\",\"oled\":\"" + jsonEscape(cfgOledMode) +
         "\",\"pending\":" + String(cachedPending) +
         ",\"done\":" + String(cachedDone) +
         ",\"rstPin\":" + String(cfgResetPin) +
         ",\"rstPrompt\":" + String(cfgResetPromptSec) +
         ",\"rstHold\":" + String(cfgResetHoldSec) +
         ",\"smsEn\":" + (cfgSmsFwdEnabled ? "true" : "false") +
         ",\"smsNum\":\"" + jsonEscape(cfgSmsFwdNum) +
         "\",\"smsInc\":" + (cfgSmsIncludeSender ? "true" : "false") +
         ",\"smsFlt\":\"" + jsonEscape(cfgSmsFilter) +
         "\",\"autoDoneEn\":" + (cfgAutoDoneEnabled ? "true" : "false") +
         ",\"autoDoneSec\":" + String(cfgAutoDoneSec) +
         ",\"msg\":\"" + jsonEscape(stNote) + "\"}";
}

String buildBleSmsConfigJson() {
  return "{\"ev\":\"sms_cfg\",\"en\":" + String(cfgSmsFwdEnabled ? "true" : "false") +
         ",\"num\":\"" + jsonEscape(cfgSmsFwdNum) +
         "\",\"inc\":" + (cfgSmsIncludeSender ? "true" : "false") +
         ",\"flt\":\"" + jsonEscape(cfgSmsFilter) + "\"}";
}

String buildBleAutoDoneJson() {
  return "{\"ev\":\"auto_done_cfg\",\"en\":" + String(cfgAutoDoneEnabled ? "true" : "false") +
         ",\"sec\":" + String(cfgAutoDoneSec) + "}";
}

void pushBleChunkSafe(const String& chunk) {
  if (!chunk.length() || !bleMutex) return;
  if (xSemaphoreTake(bleMutex, pdMS_TO_TICKS(50)) == pdTRUE) {
    rxRawChunks.push_back(chunk);
    xSemaphoreGive(bleMutex);
  }
}

void pushBleCfgChunkSafe(const String& chunk) {
  if (!chunk.length() || !bleMutex) return;
  if (xSemaphoreTake(bleMutex, pdMS_TO_TICKS(50)) == pdTRUE) {
    rxCfgChunks.push_back(chunk);
    xSemaphoreGive(bleMutex);
  }
}

// ---------------- BLE GATT streznik (Core 4.0.0 <BLE.h> API) ----------------
void notifyBleStatus() {
  if (!statusChar) return;
  statusChar.setValue(buildBleStatusJson());
  if (bleClientConnected) statusChar.notify();
}

void notifyBleConfigJson(const String& payload) {
  if (!configChar) return;
  String msg = payload;
  if (!msg.endsWith("\n")) msg += "\n";
  // 20B deli zagotavljajo zanesljiv prenos ne glede na ATT MTU na telefonu
  for (size_t off = 0; off < msg.length(); off += 20) {
    String part = msg.substring(off, min(msg.length(), off + 20));
    configChar.setValue(part);
    if (bleClientConnected) configChar.notify();
    delay(25);
  }
}

template <typename T>
String readBleCharChunk(T& c) {
  if constexpr (requires(size_t l) { c.getValue(&l); }) {
    size_t len = 0;
    const uint8_t* data = c.getValue(&len);
    if (!data || len == 0) return "";
    String chunk;
    chunk.reserve(len + 1);
    for (size_t i = 0; i < len; i++) chunk += (char)data[i];
    return chunk;
  } else if constexpr (requires { c.getStringValue(); }) {
    return c.getStringValue();
  } else if constexpr (requires { c.getLength(); }) {
    size_t len = c.getLength();
    const uint8_t* data = c.getValue();
    if (!data || len == 0) return "";
    String chunk;
    chunk.reserve(len + 1);
    for (size_t i = 0; i < len; i++) chunk += (char)data[i];
    return chunk;
  } else if constexpr (requires { c.length(); }) {
    size_t len = c.length();
    const uint8_t* data = c.getValue();
    if (!data || len == 0) return "";
    String chunk;
    chunk.reserve(len + 1);
    for (size_t i = 0; i < len; i++) chunk += (char)data[i];
    return chunk;
  } else {
    return "";
  }
}

void setupBle() {
  bleMutex = xSemaphoreCreateMutex();
  BLE.begin(cfgDeviceName);
  BLE.setMTU(512);

  BLEServer server = BLE.createServer();
  server.onConnect([](BLEServer& s, const BLEConnInfo& conn) {
    bleClientConnected = true;
    setEspStatusBanner("BLE povezan", cfgDeviceName, true);
    Serial.println("[BLE] Android povezan");
  });
  server.onDisconnect([](BLEServer& s, const BLEConnInfo& conn, uint8_t reason) {
    bleClientConnected = false;
    setEspStatusBanner("BLE odklopljen", "Cakam telefon", false);
    Serial.printf("[BLE] Android odklopljen (0x%02X)\n", reason);
    BLE.getAdvertising().start();
  });

  static const BLEUUID svcUuid(SERVICE_UUID);
  static const BLEUUID callUuid(CHAR_CALL_UUID);
  static const BLEUUID statusUuid(CHAR_STATUS_UUID);
  static const BLEUUID timeUuid(CHAR_TIME_UUID);
  static const BLEUUID cfgUuid(CHAR_CONFIG_UUID);

  BLEService service = server.createService(svcUuid);
  callChar = service.createCharacteristic(callUuid, BLEProperty::Write | BLEProperty::WriteNR, BLEPermission::WriteOpen);
  callChar.onWrite([](BLECharacteristic& chr, const BLEConnInfo& conn) {
    String chunk = readBleCharChunk(chr);
    if (!chunk.length()) return;
    pushBleChunkSafe(chunk);
  });

  statusChar = service.createCharacteristic(statusUuid, BLEProperty::Read | BLEProperty::Notify, BLEPermission::ReadOpen);

  timeChar = service.createCharacteristic(timeUuid, BLEProperty::Write | BLEProperty::WriteNR, BLEPermission::WriteOpen);
  timeChar.onWrite([](BLECharacteristic& chr, const BLEConnInfo& conn) {
    String val = readBleCharChunk(chr);
    val.trim();
    if (!val.length()) return;
    long long epoch = atoll(val.c_str());
    if (epoch > 1700000000) pendingTimeSync = epoch;
  });

  configChar = service.createCharacteristic(
    cfgUuid,
    BLEProperty::Read | BLEProperty::Notify | BLEProperty::Write | BLEProperty::WriteNR,
    BLEPermission::ReadOpen | BLEPermission::WriteOpen
  );
  configChar.onWrite([](BLECharacteristic& chr, const BLEConnInfo& conn) {
    String chunk = readBleCharChunk(chr);
    if (!chunk.length()) return;
    pushBleCfgChunkSafe(chunk);
  });

  server.start();
  BLEAdvertising adv = BLE.getAdvertising();
  adv.addServiceUUID(svcUuid);
  adv.setScanResponse(true);
  adv.start();
  notifyBleStatus();
  configChar.setValue(buildBleConfigJson());
  Serial.println("[BLE] GATT streznik zagnan (Core 4.0.0)");
}

// ---------------- WiFi, mDNS & Hostname ----------------
void initWifiStaIdle() {
  apMode = false;
  dnsServer.stop();
  WiFi.persistent(false);
  WiFi.softAPdisconnect(true);
  WiFi.mode(WIFI_STA);
  delay(100);
  WiFi.setAutoReconnect(false);
  WiFi.disconnect(false);
  WiFi.setSleep(false);
  if (!hasClientConnected) {
    statusHeadline = cfgWifiSsid.length() ? "WiFi ni povezan" : "WiFi ni nast.";
    statusDetail = cfgWifiSsid.length() ? cfgWifiSsid : "Nastavi v app";
  }
  Serial.println("[WiFi] Zagon v cistem STA nacinu (brez WiFi AP)");
}

void startApMode() {
  apMode = true;
  WiFi.persistent(false);
  WiFi.disconnect(false);
  delay(120);
  WiFi.mode(WIFI_AP_STA);
  WiFi.setSleep(false);
  WiFi.softAP("KlicLink-Setup");
  delay(200);
  dnsServer.start(53, "*", WiFi.softAPIP());
  if (!hasClientConnected) {
    statusHeadline = "AP Setup pripravljen";
    statusDetail = WiFi.softAPIP().toString();
  }
  Serial.print("[WiFi] Setup AP zagnan na ");
  Serial.println(WiFi.softAPIP());
}

bool connectToSavedWifi() {
  cfgWifiSsid.trim();
  if (!cfgWifiSsid.length()) return false;
  apMode = false;
  dnsServer.stop();
  WiFi.persistent(false);
  WiFi.softAPdisconnect(true);
  WiFi.mode(WIFI_STA);
  delay(100);
  WiFi.disconnect(false, true);
  delay(120);
  WiFi.setSleep(false);
  WiFi.setAutoReconnect(true);
  WiFi.setHostname(cfgHostname.c_str());
  if (cfgWifiPass.length() > 0) {
    WiFi.begin(cfgWifiSsid.c_str(), cfgWifiPass.c_str());
  } else {
    WiFi.begin(cfgWifiSsid.c_str());
  }
  Serial.printf("[WiFi] Povezujem na '%s'...\n", cfgWifiSsid.c_str());
  unsigned long start = millis();
  while (WiFi.status() != WL_CONNECTED && millis() - start < 15000) {
    delay(250);
    yield();
  }
  if (WiFi.status() == WL_CONNECTED) {
    Serial.print("[WiFi] Povezan! IP: ");
    Serial.println(WiFi.localIP());
    applyTimezone();
    configTime(0, 0, "pool.ntp.org", "time.nist.gov", "ntp1.arnes.si");
    applyTimezone();
    if (MDNS.begin(cfgHostname.c_str())) {
      MDNS.addService("http", "tcp", 80);
    }
    if (!hasClientConnected) {
      statusHeadline = "WiFi OK";
      statusDetail = WiFi.localIP().toString();
    }
    return true;
  }
  Serial.printf("[WiFi] Povezava na '%s' ni uspela (status=%d)\n",
                cfgWifiSsid.c_str(), (int)WiFi.status());
  WiFi.disconnect(false);
  delay(120);
  return false;
}

int scanWifiSafe() {
  WiFi.scanDelete();
  bool staConnected = (!apMode && WiFi.status() == WL_CONNECTED);
  if (!staConnected) {
    // Za skeniranje preklopi v cisti WIFI_STA brez AP in brez aktivnega STA povezovanja
    WiFi.softAPdisconnect(true);
    WiFi.setAutoReconnect(false);
    WiFi.disconnect(false);
    delay(120);
    if (WiFi.getMode() != WIFI_STA) {
      WiFi.mode(WIFI_STA);
      delay(120);
    }
  }
  WiFi.setSleep(false);
  int n = WiFi.scanNetworks(false, false);
  if (n < 0) {
    Serial.printf("[WiFi] Prvo skeniranje vrnilo %d, ponavljam...\n", n);
    WiFi.disconnect(false);
    delay(180);
    n = WiFi.scanNetworks(false, false);
  }
  Serial.printf("[WiFi] Skeniranje najdelo %d omrezij\n", n);
  return n;
}

// ---------------- Spletni vmesnik HTML ----------------
const char INDEX_HTML[] PROGMEM = R"rawliteral(<!DOCTYPE html>
<html lang="sl">
<head>
<meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>KlicLink ESP32-C3</title>
<style>
:root{--fs:14px;--bg:#0b1220;--card:#111b2e;--card2:#16233b;--text:#e6edf7;--muted:#8aa0bd;--border:#223250;--accent:#22d3ee;--ok:#10b981;--warn:#f59e0b;--err:#f43f5e;--done-row:#232833;--done-text:#7e8796}
html{font-size:var(--fs)}
body.light{--bg:#f2f6fb;--card:#fff;--card2:#f8fafc;--text:#0f172a;--muted:#64748b;--border:#dbe3ef;--accent:#0284c7;--ok:#059669;--warn:#d97706;--err:#e11d48;--done-row:#e5e7eb;--done-text:#6b7280}
*{box-sizing:border-box}body{margin:0;font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;background:var(--bg);color:var(--text);font-size:1rem}
header{display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:.85rem;padding:1rem 1.4rem;background:var(--card);border-bottom:1px solid var(--border);position:sticky;top:0;z-index:10}
.brand{display:flex;align-items:center;gap:.7rem;font-weight:700;font-size:1.3rem}.sub{font-size:.86rem;color:var(--muted);font-weight:500}
.dot{width:.7rem;height:.7rem;border-radius:50%;background:var(--ok);box-shadow:0 0 8px var(--ok)}
.nav{display:flex;gap:.55rem;flex-wrap:wrap}
.btn{background:var(--card2);color:var(--text);border:1px solid var(--border);padding:.55rem .9rem;border-radius:.7rem;cursor:pointer;font-weight:600;font-size:.93rem}
.btn.primary{background:var(--accent);color:#04121d;border-color:var(--accent)}.btn.danger{border-color:var(--err);color:var(--err)}
.toolbar{display:flex;flex-wrap:wrap;gap:.7rem;align-items:center;padding:.85rem 1.4rem;background:var(--card2);border-bottom:1px solid var(--border)}
input,select{background:var(--bg);color:var(--text);border:1px solid var(--border);padding:.55rem .7rem;border-radius:.55rem;font-size:.93rem}
.split{display:grid;grid-template-columns:1fr 1fr;gap:1.1rem;padding:1.1rem 1.4rem}@media(max-width:960px){.split{grid-template-columns:1fr}}
.pane{background:var(--card);border:1px solid var(--border);border-radius:1rem;overflow:hidden;display:flex;flex-direction:column;min-height:420px}
.pane-head{display:flex;justify-content:space-between;align-items:center;padding:.85rem 1.1rem;border-bottom:1px solid var(--border);background:var(--card2)}
.pane-title{font-weight:700;font-size:1.08rem;display:flex;align-items:center;gap:.55rem}
.badge{padding:.15rem .65rem;border-radius:999px;font-size:.86rem;font-weight:700}.badge.todo{background:rgba(245,158,11,.2);color:var(--warn)}.badge.done{background:rgba(16,185,129,.2);color:var(--ok)}
.table-wrap{overflow:auto;flex:1}table{width:100%;border-collapse:collapse}
th,td{padding:.7rem .85rem;text-align:left;border-bottom:1px solid var(--border);white-space:nowrap;font-size:1rem}
th{font-size:.8rem;text-transform:uppercase;color:var(--muted);background:var(--card2);position:sticky;top:0}
tr.done-row{background:var(--done-row)!important;color:var(--done-text)!important}tr.done-row a{color:var(--done-text)!important}
.type-tag{padding:.15rem .5rem;border-radius:.4rem;font-size:.8rem;font-weight:700}
.t-missed{background:rgba(244,63,94,.18);color:var(--err)}.t-incoming{background:rgba(34,211,238,.18);color:var(--accent)}.t-outgoing{background:rgba(16,185,129,.18);color:var(--ok)}
.mono{font-family:ui-monospace,SFMono-Regular,Menlo,monospace}.cb{width:1.25rem;height:1.25rem;accent-color:var(--accent);cursor:pointer}
.section{display:none;padding:1.4rem;max-width:1020px;margin:0 auto}.section.active{display:block}
.card{background:var(--card);border:1px solid var(--border);border-radius:1rem;padding:1.25rem;margin-bottom:1.1rem}
h3{margin-top:0;font-size:1.15rem}
.grid2{display:grid;grid-template-columns:1fr 1fr;gap:.85rem}@media(max-width:700px){.grid2{grid-template-columns:1fr}}
.wifi-item{display:flex;justify-content:space-between;align-items:center;padding:.7rem .85rem;border:1px solid var(--border);border-radius:.7rem;margin-bottom:.55rem;cursor:pointer;gap:.7rem;flex-wrap:wrap}
.empty{padding:2.5rem;text-align:center;color:var(--muted)}
a.tel{color:var(--accent);text-decoration:none;font-weight:700;font-size:1.12rem;cursor:pointer;letter-spacing:.01em}a.tel:hover{text-decoration:underline}
td.caller{font-size:1.08rem;font-weight:600}
.dial-btn{background:rgba(16,185,129,.16);color:var(--ok);border:1px solid rgba(16,185,129,.35);border-radius:.5rem;padding:.24rem .55rem;font-size:.85rem;font-weight:600;cursor:pointer;margin-left:.5rem}
.hang-btn{background:rgba(244,63,94,.16);color:var(--err);border:1px solid rgba(244,63,94,.4);border-radius:.5rem;padding:.24rem .55rem;font-size:.85rem;font-weight:600;cursor:pointer;margin-left:.35rem}
.clock-big{font-size:1.3rem;font-weight:700;color:var(--text)}
</style></head><body>
<header>
  <div><div class="brand"><span class="dot"></span><span id="devTitle">KlicLink ESP32-C3</span></div><div class="sub" id="netBanner">DNS: kliclink.local</div></div>
  <div class="nav">
    <button class="btn primary" onclick="showTab('board',this)">Pregled klicev</button>
    <button class="btn" onclick="showTab('sms',this)">SMS Posredovanje</button>
    <button class="btn" onclick="showTab('logs',this)">CSV Logi</button>
    <button class="btn" onclick="showTab('wifi',this)">WiFi povezava</button>
    <button class="btn" onclick="showTab('settings',this)">Nastavitve &amp; Backup</button>
  </div>
</header>
<div id="tab-board" class="section active" style="max-width:none;padding:0">
  <div class="toolbar">
    <label>Datum: <input type="date" id="datePick" onchange="loadCalls()"></label>
    <input type="text" id="searchBox" placeholder="Išči številko ali ime..." oninput="renderTables()" style="min-width:200px">
    <button class="btn primary" onclick="exportCsv()">Izvozi CSV (Excel)</button>
    <button class="btn" onclick="loadCalls()">Osveži</button>
    <button type="button" class="btn danger" id="hangBarBtn" onclick="hangupCall()" title="Prekini trenutni klic na telefonu">✕ Prekini klic</button>
    <div style="margin-left:auto;display:flex;align-items:center;gap:1rem;flex-wrap:wrap">
      <span id="statusInfo" style="color:var(--muted);font-size:.9rem"></span>
      <span id="liveClock" class="mono clock-big">--:--:--</span>
    </div>
  </div>
  <div class="split">
    <div class="pane"><div class="pane-head"><div class="pane-title">Še potrebno poklicati <span id="todoCount" class="badge todo">0</span></div></div>
      <div class="table-wrap"><table><thead><tr><th></th><th>Številka</th><th>Klicatelj</th><th>Vrsta</th><th>Čas</th><th>Trajanje</th></tr></thead><tbody id="todoBody"></tbody></table></div></div>
    <div class="pane"><div class="pane-head"><div class="pane-title">Opravljeno (sivo) <span id="doneCount" class="badge done">0</span></div></div>
      <div class="table-wrap"><table><thead><tr><th></th><th>Številka</th><th>Klicatelj</th><th>Vrsta</th><th>Čas</th><th>Poklicano ob</th></tr></thead><tbody id="doneBody"></tbody></table></div></div>
  </div>
</div>
<div id="tab-sms" class="section">
  <div class="card"><h3>Samodejno posredovanje SMS sporočil (Telefon ↔ ESP32-C3)</h3>
    <p class="sub" style="margin-top:0">Ko je funkcija vklopljena in telefon prejme SMS, ga aplikacija KlicLink samodejno posreduje na nastavljeno telefonsko številko. Spremembe tukaj se ob shranjevanju takoj pošljejo na telefon preko BLE.</p>
    <div class="grid2">
      <div><label style="display:flex;align-items:center;gap:8px;cursor:pointer"><input type="checkbox" id="smsEnabled" class="cb"> <strong>Vklopi posredovanje SMS sporočil</strong></label></div>
      <div><label style="display:flex;align-items:center;gap:8px;cursor:pointer"><input type="checkbox" id="smsIncludeSender" class="cb" checked> Vključi pošiljatelja v vsebino SMS</label></div>
      <div><label>Ciljna telefonska številka<br><input id="smsTargetNum" placeholder="+38641123456" style="width:100%" class="mono"></label></div>
      <div><label>Filter besed ali številk (neobvezno, ločeno z vejico)<br><input id="smsFilter" placeholder="npr. koda, račun, +38640" style="width:100%"></label></div>
    </div>
    <div style="margin-top:1rem;display:flex;align-items:center;gap:.7rem;flex-wrap:wrap">
      <button class="btn primary" onclick="saveSmsSettings()">Shrani in pošlji na telefon</button>
      <button class="btn" onclick="sendTestSms()">Pošlji testni SMS</button>
      <span id="smsMsg" style="color:var(--ok)"></span>
    </div>
  </div>
  <div class="card">
    <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:.7rem">
      <h3 style="margin:0">Zadnja posredovana SMS sporočila</h3>
      <button class="btn" onclick="loadSmsLogs()">Osveži</button>
    </div>
    <div class="table-wrap"><table><thead><tr><th>Čas</th><th>Pošiljatelj</th><th>Ciljna št.</th><th>Sporočilo</th><th>Status</th></tr></thead><tbody id="smsLogBody"></tbody></table></div>
  </div>
</div>
<div id="tab-logs" class="section">
  <div class="card"><h3>Dnevne CSV datoteke na ESP32-C3</h3><div id="logsList"></div></div>
  <div id="logPreviewCard" class="card" style="display:none">
    <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:.75rem;flex-wrap:wrap;gap:.5rem">
      <h3 style="margin:0" id="logPreviewTitle">Predogled loga</h3>
      <button class="btn" onclick="document.getElementById('logPreviewCard').style.display='none'">Zapri predogled</button>
    </div>
    <div class="table-wrap"><table><thead><tr><th>Čas</th><th>Številka</th><th>Klicatelj</th><th>Vrsta</th><th>Trajanje</th><th>Status</th></tr></thead><tbody id="logPreviewBody"></tbody></table></div>
  </div>
</div>
<div id="tab-wifi" class="section"><div class="card">
  <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:.85rem"><h3 style="margin:0">Samodejno skeniranje WiFi</h3><button class="btn primary" onclick="scanWifi()">Skeniraj</button></div>
  <div id="wifiList"></div>
  <div class="grid2" style="margin-top:.85rem"><div><label>SSID<br><input id="wifiSsid" style="width:100%"></label></div><div><label>Geslo<br><input id="wifiPass" type="password" style="width:100%"></label></div></div>
  <div style="margin-top:.85rem"><button class="btn primary" onclick="saveWifi()">Shrani in poveži</button><span id="wifiMsg" style="margin-left:.7rem;color:var(--accent)"></span></div>
</div></div>
<div id="tab-settings" class="section">
  <div class="card"><h3>Naprava, Vmesnik, Časovni pas (DST) in Samodejno opravljeno</h3>
    <div class="grid2">
      <div><label>BLE Ime naprave<br><input id="cfgName" style="width:100%"></label></div>
      <div><label>DNS Hostname (.local)<br><input id="cfgHost" style="width:100%"></label></div>
      <div><label>Časovni pas (samodejni zimski/letni čas)<br><select id="cfgTzPreset" onchange="if(this.value)document.getElementById('cfgTz').value=this.value" style="width:100%">
        <option value="CET-1CEST,M3.5.0,M10.5.0/3">Slovenija / Srednja Evropa (CET/CEST DST)</option>
        <option value="GMT0BST,M3.5.0/1,M10.5.0">Velika Britanija (GMT/BST DST)</option>
        <option value="EET-2EEST,M3.5.0/3,M10.5.0/4">Vzhodna Evropa (EET/EEST DST)</option>
        <option value="UTC0">UTC (brez premika ure)</option>
        <option value="">Po meri (spodaj)</option>
      </select></label></div>
      <div><label>POSIX TZ pravilo<br><input id="cfgTz" style="width:100%" class="mono"></label></div>
      <div><label>Mali OLED zaslon na C3<br><select id="cfgOled" style="width:100%"><option value="72x40">0.42" OLED (72x40 C3 mini)</option><option value="128x64">0.96" OLED (128x64)</option><option value="off">Izklopljen</option></select></label></div>
      <div><label>OLED I2C Pini (SDA / SCL)<br><div style="display:flex;gap:8px"><input id="cfgSda" type="number" style="width:50%"><input id="cfgScl" type="number" style="width:50%"></div></label></div>
      <div><label>Tema vmesnika<br><select id="cfgTheme" style="width:100%"><option value="dark">Temna</option><option value="light">Svetla</option></select></label></div>
      <div><label>Barva poudarka<br><select id="cfgAccent" style="width:100%"><option value="#22d3ee">Cyan</option><option value="#10b981">Emerald</option><option value="#f59e0b">Amber</option><option value="#6366f1">Indigo</option></select></label></div>
      <div><label>Velikost pisave za celoten vmesnik: <strong id="cfgFontLbl">100%</strong><br>
        <div style="display:flex;gap:6px;align-items:center;margin-top:4px">
          <button type="button" class="btn" onclick="stepFontScale(-10)">A-</button>
          <input id="cfgFontScale" type="range" min="75" max="150" step="5" value="100" oninput="previewFontScale(this.value)" style="flex:1">
          <button type="button" class="btn" onclick="stepFontScale(10)">A+</button>
        </div>
      </label></div>
      <div><label>CSV ločilo<br><select id="cfgDelim" style="width:100%"><option value=";">Podpičje (;)</option><option value=",">Vejica (,)</option></select></label></div>
      <div><label style="display:flex;align-items:center;gap:8px;cursor:pointer;margin-top:6px"><input type="checkbox" id="cfgAutoDoneEn" class="cb" checked> <strong>Samodejno označi kot opravljeno pri trajanju nad:</strong></label>
        <div style="display:flex;gap:8px;align-items:center;margin-top:6px">
          <input id="cfgAutoDoneRange" type="range" min="1" max="300" value="120" oninput="syncAutoDoneInput(this.value)" style="flex:1">
          <input id="cfgAutoDoneSec" type="number" min="1" max="300" value="120" oninput="syncAutoDoneInput(this.value)" style="width:82px" class="mono">
          <span id="cfgAutoDoneLbl" class="sub">2m 00s</span>
        </div>
      </div>
      <div><label>Reset ob zagonu: čakanje na gumb (s)<br><input id="cfgRstPrompt" type="number" min="0" max="30" style="width:100%"></label></div>
      <div><label>Reset ob zagonu: držanje gumba (s)<br><input id="cfgRstHold" type="number" min="1" max="30" style="width:100%"></label></div>
      <div><label>GPIO pin gumba za reset (privzeto 9 = BOOT)<br><input id="cfgRstPin" type="number" min="0" max="21" style="width:100%"></label></div>
    </div>
    <p class="sub" style="margin-top:10px">Ob restartu ESP32 na zaslonu najprej prikaže poziv za pritisk in čaka nastavljeno število sekund (privzeto 3 s). Ko gumb pritisnete, odšteva čas držanja (privzeto 5 s), nato ob spustu pobriše nastavitve in pomnilnik.</p>
    <div style="margin-top:14px"><button class="btn primary" onclick="saveSettings()">Shrani nastavitve</button><span id="cfgMsg" style="margin-left:10px;color:var(--ok)"></span></div>
  </div>
  <div class="card"><h3>Backup, Restore &amp; Tovarniška ponastavitev</h3>
    <div style="display:flex;gap:10px;flex-wrap:wrap;align-items:center">
      <a class="btn primary" href="/api/backup" download="kliclink_backup.json" style="text-decoration:none">Prenesi Backup (.json)</a>
      <input type="file" id="restoreFile" accept=".json"><button class="btn" onclick="restoreBackup()">Obnovi</button>
      <button class="btn danger" onclick="factoryReset()">Ponastavi vse in počisti pomnilnik</button>
    </div>
  </div>
</div>
<script>
let allCalls=[],timer=null,clockOffsetMs=0;
function todayISO(){const d=new Date();return new Date(d.getTime()-d.getTimezoneOffset()*60000).toISOString().slice(0,10);}
document.getElementById('datePick').value=todayISO();
function tickClock(){
  const d=new Date(Date.now()+clockOffsetMs);
  const hh=String(d.getHours()).padStart(2,'0'),mm=String(d.getMinutes()).padStart(2,'0'),ss=String(d.getSeconds()).padStart(2,'0');
  const el=document.getElementById('liveClock');if(el)el.textContent=hh+':'+mm+':'+ss;
}
setInterval(tickClock,1000);tickClock();
function applyFontScale(pct){
  const sc=Math.min(160,Math.max(75,parseInt(pct)||100));
  document.documentElement.style.setProperty('--fs',Math.round(14*sc/100)+'px');
  const rng=document.getElementById('cfgFontScale');if(rng)rng.value=sc;
  const lbl=document.getElementById('cfgFontLbl');if(lbl)lbl.textContent=sc+'%';
}
function previewFontScale(v){applyFontScale(v);}
function stepFontScale(delta){const cur=parseInt(document.getElementById('cfgFontScale').value)||100;applyFontScale(cur+delta);}
function syncAutoDoneInput(v){
  const sec=Math.min(300,Math.max(1,parseInt(v)||120));
  document.getElementById('cfgAutoDoneRange').value=sec;
  document.getElementById('cfgAutoDoneSec').value=sec;
  const m=Math.floor(sec/60),s=sec%60;
  document.getElementById('cfgAutoDoneLbl').textContent=m>0?(m+'m '+String(s).padStart(2,'0')+'s'):(sec+'s');
}
function showTab(id,btn){
  document.querySelectorAll('.section').forEach(s=>s.classList.remove('active'));
  document.getElementById('tab-'+id).classList.add('active');
  document.querySelectorAll('header .btn').forEach(b=>b.classList.remove('primary'));
  if(btn)btn.classList.add('primary');
  if(id==='logs')loadLogs();if(id==='wifi')scanWifi();if(id==='sms')loadSmsLogs();
}
function fmtDur(s){return String(Math.floor(s/60)).padStart(2,'0')+':'+String(s%60).padStart(2,'0');}
function typeBadge(t){if(t==='missed')return '<span class="type-tag t-missed">Zgrešen</span>';if(t==='outgoing')return '<span class="type-tag t-outgoing">Narejen</span>';return '<span class="type-tag t-incoming">Prejet</span>';}
async function loadCalls(){
  const d=document.getElementById('datePick').value||todayISO();
  try{const r=await fetch('/api/calls?date='+encodeURIComponent(d));allCalls=await r.json();renderTables();}catch(e){}
}
function escHtml(s){return String(s??'').replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/"/g,'&quot;');}
function renderTables(){
  const q=(document.getElementById('searchBox').value||'').toLowerCase();
  const todo=allCalls.filter(c=>!c.calledBack&&(c.number.toLowerCase().includes(q)||c.name.toLowerCase().includes(q)));
  const done=allCalls.filter(c=>c.calledBack&&(c.number.toLowerCase().includes(q)||c.name.toLowerCase().includes(q)));
  document.getElementById('todoCount').textContent=todo.length;document.getElementById('doneCount').textContent=done.length;
  const rowNum=(c)=>`<a class="tel" href="tel:${escHtml(c.number)}" data-num="${escHtml(c.number)}" data-name="${escHtml(c.name)}" onclick="return dialFromElem(this,event)">${escHtml(c.number)}</a><button type="button" class="dial-btn" data-num="${escHtml(c.number)}" data-name="${escHtml(c.name)}" onclick="dialFromElem(this,event)" title="Pokliči na telefonu">📞 Pokliči</button><button type="button" class="hang-btn" onclick="hangupCall(event)" title="Prekini klic na telefonu">✕ Prekini</button>`;
  document.getElementById('todoBody').innerHTML=todo.length?todo.slice().reverse().map(c=>`<tr><td><input type="checkbox" class="cb" onchange="toggleCall('${escHtml(c.id)}',true)"></td><td class="mono">${rowNum(c)}</td><td class="caller">${escHtml(c.name)}</td><td>${typeBadge(c.type)}</td><td class="mono">${escHtml(c.datetime.slice(11))}</td><td class="mono">${fmtDur(c.duration)}</td></tr>`).join(''):'<tr><td colspan="6" class="empty">Ni čakajočih klicev.</td></tr>';
  document.getElementById('doneBody').innerHTML=done.length?done.slice().reverse().map(c=>`<tr class="done-row"><td><input type="checkbox" class="cb" checked onchange="toggleCall('${escHtml(c.id)}',false)"></td><td class="mono">${rowNum(c)}</td><td class="caller">${escHtml(c.name)}</td><td>${typeBadge(c.type)}</td><td class="mono">${escHtml(c.datetime.slice(11))}</td><td class="mono">${escHtml(c.calledBackAt||'')}</td></tr>`).join(''):'<tr><td colspan="6" class="empty">Ni označenih klicev.</td></tr>';
}
async function dialFromElem(el,ev){
  if(ev)ev.preventDefault();
  const num=el.dataset.num||'';const name=el.dataset.name||'';
  if(!num)return false;
  const st=document.getElementById('statusInfo');
  st.style.color='var(--accent)';st.textContent='Pošiljam klic na telefon: '+num+'...';
  try{
    const r=await fetch('/api/dial',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({num,name})});
    const res=await r.json();
    if(res.ok){st.style.color='var(--ok)';st.textContent=res.msg||('Kličem '+num+' na telefonu');}
    else{st.style.color='var(--err)';st.textContent=res.msg||'Telefon ni povezan preko BLE';if(confirm((res.msg||'Telefon ni povezan preko BLE.')+'\nŽelite poskusiti lokalno klicanje (tel:)?'))window.location.href='tel:'+num;}
  }catch(e){st.style.color='var(--err)';st.textContent='Napaka povezave z ESP32';}
  setTimeout(()=>{st.textContent='';},6000);
  return false;
}
async function hangupCall(ev){
  if(ev)ev.preventDefault();
  const st=document.getElementById('statusInfo');
  st.style.color='var(--warn)';st.textContent='Prekinjam klic na telefonu...';
  try{
    const r=await fetch('/api/hangup',{method:'POST'});
    const res=await r.json();
    st.style.color=res.ok?'var(--ok)':'var(--err)';
    st.textContent=res.msg||(res.ok?'Klic prekinjen.':'Napaka prekinitve');
  }catch(e){st.style.color='var(--err)';st.textContent='Napaka povezave z ESP32';}
  setTimeout(()=>{st.textContent='';},5000);
}
async function toggleCall(id,done){const d=document.getElementById('datePick').value||todayISO();await fetch('/api/toggle?date='+encodeURIComponent(d)+'&id='+encodeURIComponent(id)+'&done='+(done?1:0),{method:'POST'});loadCalls();}
function exportCsv(){window.location='/api/export?date='+encodeURIComponent(document.getElementById('datePick').value||todayISO());}
async function loadLogs(){const r=await fetch('/api/logs');const files=await r.json();document.getElementById('logsList').innerHTML=files.length?files.map(f=>`<div class="wifi-item"><div><strong>${escHtml(f.name)}</strong> (${f.size} B)</div><div style="display:flex;gap:8px;flex-wrap:wrap"><button class="btn" onclick="previewLog('${escHtml(f.date)}')">Predogled</button><a class="btn primary" href="/api/export?date=${escHtml(f.date)}" style="text-decoration:none">CSV</a><button class="btn danger" onclick="delLog('${escHtml(f.date)}')">Izbriši</button></div></div>`).join(''):'<div class="empty">Ni logov.</div>';}
async function previewLog(d){
  try{
    const r=await fetch('/api/calls?date='+encodeURIComponent(d));const rows=await r.json();
    document.getElementById('logPreviewTitle').textContent='Predogled loga: '+d+' ('+rows.length+' klicev)';
    document.getElementById('logPreviewBody').innerHTML=rows.length?rows.slice().reverse().map(c=>`<tr><td class="mono">${escHtml(c.datetime)}</td><td class="mono"><a class="tel" href="tel:${escHtml(c.number)}" data-num="${escHtml(c.number)}" data-name="${escHtml(c.name)}" onclick="return dialFromElem(this,event)">${escHtml(c.number)}</a></td><td class="caller">${escHtml(c.name)}</td><td>${typeBadge(c.type)}</td><td class="mono">${fmtDur(c.duration)}</td><td>${c.calledBack?('<span class="type-tag t-outgoing">Opravljeno</span> '+(c.calledBackAt?escHtml(c.calledBackAt):'')):'<span class="type-tag t-missed">Čaka</span>'}</td></tr>`).join(''):'<tr><td colspan="6" class="empty">Datoteka za ta dan je prazna.</td></tr>';
    document.getElementById('logPreviewCard').style.display='block';
  }catch(e){}
}
async function delLog(d){if(!confirm('Izbrišem '+d+'?'))return;await fetch('/api/logs/delete?date='+encodeURIComponent(d),{method:'POST'});loadLogs();}
async function scanWifi(){document.getElementById('wifiList').innerHTML='Skeniram...';const r=await fetch('/api/wifi/scan');const nets=await r.json();document.getElementById('wifiList').innerHTML=nets.map(n=>`<div class="wifi-item" onclick="document.getElementById('wifiSsid').value='${n.ssid.replace(/'/g,"\\'")}'"><div><strong>${n.ssid}</strong> ${n.enc?'🔒':'🔓'}</div><div class="mono">${n.rssi} dBm</div></div>`).join('');}
async function saveWifi(){const ssid=document.getElementById('wifiSsid').value,pass=document.getElementById('wifiPass').value;const r=await fetch('/api/wifi/save',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({ssid,pass})});const res=await r.json();document.getElementById('wifiMsg').textContent=res.msg||'Shranjeno!';}
async function loadSettings(){
  const r=await fetch('/api/settings');const s=await r.json();
  if(s.serverEpoch&&s.serverEpoch>1700000000){clockOffsetMs=(s.serverEpoch*1000)-Date.now();tickClock();}
  document.getElementById('cfgName').value=s.deviceName;document.getElementById('cfgHost').value=s.hostname||'kliclink';
  document.getElementById('cfgTz').value=s.tzPosix||'CET-1CEST,M3.5.0,M10.5.0/3';
  document.getElementById('cfgOled').value=s.oledMode||'72x40';document.getElementById('cfgSda').value=s.oledSda??5;document.getElementById('cfgScl').value=s.oledScl??6;
  document.getElementById('cfgTheme').value=s.theme;document.getElementById('cfgAccent').value=s.accent;
  applyFontScale(s.fontScale||(s.fontSize==='compact'?85:(s.fontSize==='large'?115:100)));
  document.getElementById('cfgDelim').value=s.csvDelim;
  document.getElementById('cfgAutoDoneEn').checked=(s.autoDoneEnabled!==false);
  syncAutoDoneInput(s.autoDoneSec??120);
  document.getElementById('cfgRstPrompt').value=s.resetPromptSec??3;document.getElementById('cfgRstHold').value=s.resetHoldSec??5;document.getElementById('cfgRstPin').value=s.resetPin??9;
  document.getElementById('smsEnabled').checked=!!s.smsFwdEnabled;
  document.getElementById('smsTargetNum').value=s.smsFwdNum||'';
  document.getElementById('smsIncludeSender').checked=s.smsIncludeSender!==false;
  document.getElementById('smsFilter').value=s.smsFilter||'';
  document.getElementById('wifiSsid').value=s.wifiSsid||'';
  document.getElementById('netBanner').textContent='DNS: http://'+(s.hostname||'kliclink')+'.local | IP: '+(s.ip||'')+' | '+(s.dstLabel||'');
  document.body.classList.toggle('light',s.theme==='light');
  if(s.accent)document.documentElement.style.setProperty('--accent',s.accent);
  document.getElementById('devTitle').textContent=s.deviceName||'KlicLink ESP32-C3';
  if(timer)clearInterval(timer);timer=setInterval(loadCalls,Math.max(500,s.refreshMs||2000));
}
async function saveSmsSettings(){
  const body={smsFwdEnabled:document.getElementById('smsEnabled').checked,smsFwdNum:document.getElementById('smsTargetNum').value.trim(),smsIncludeSender:document.getElementById('smsIncludeSender').checked,smsFilter:document.getElementById('smsFilter').value.trim()};
  if(body.smsFwdEnabled&&!body.smsFwdNum){document.getElementById('smsMsg').style.color='var(--err)';document.getElementById('smsMsg').textContent='Vnesite ciljno številko!';return;}
  await fetch('/api/settings',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)});
  document.getElementById('smsMsg').style.color='var(--ok)';
  document.getElementById('smsMsg').textContent='Shranjeno in poslano na telefon!';
  setTimeout(()=>{document.getElementById('smsMsg').textContent='';},3500);
}
async function sendTestSms(){
  const num=document.getElementById('smsTargetNum').value.trim();
  const inc=document.getElementById('smsIncludeSender').checked;
  const flt=document.getElementById('smsFilter').value.trim();
  const msgEl=document.getElementById('smsMsg');
  if(!num){msgEl.style.color='var(--err)';msgEl.textContent='Najprej vnesite ciljno številko za testni SMS!';return;}
  msgEl.style.color='var(--accent)';msgEl.textContent='Pošiljam testni SMS prek telefona...';
  try{
    const r=await fetch('/api/sms_test',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({num,inc,flt})});
    const res=await r.json();
    msgEl.style.color=res.ok?'var(--ok)':'var(--err)';
    msgEl.textContent=res.msg||'Testni SMS poslan na telefon.';
    if(res.ok)setTimeout(loadSmsLogs,2500);
  }catch(e){msgEl.style.color='var(--err)';msgEl.textContent='Napaka povezave z ESP32.';}
}
async function loadSmsLogs(){
  try{
    const r=await fetch('/api/sms_logs');const items=await r.json();
    document.getElementById('smsLogBody').innerHTML=items.length?items.map(x=>`<tr><td class="mono">${escHtml(x.datetime)}</td><td>${escHtml(x.sender)}</td><td class="mono">${escHtml(x.target)}</td><td>${escHtml(x.preview)}</td><td>${x.ok?'<span class="type-tag t-outgoing">Poslano</span>':'<span class="type-tag t-missed">Napaka</span>'}</td></tr>`).join(''):'<tr><td colspan="5" class="empty">Še ni posredovanih SMS sporočil.</td></tr>';
  }catch(e){}
}
async function saveSettings(){
  const rp=parseInt(cfgRstPrompt.value);const rh=parseInt(cfgRstHold.value);const rpin=parseInt(cfgRstPin.value);
  const fsc=parseInt(cfgFontScale.value)||100;const ads=parseInt(cfgAutoDoneSec.value)||120;
  const body={deviceName:cfgName.value,hostname:cfgHost.value,tzPosix:cfgTz.value,oledMode:cfgOled.value,oledSda:parseInt(cfgSda.value)||5,oledScl:parseInt(cfgScl.value)||6,theme:cfgTheme.value,accent:cfgAccent.value,fontScale:fsc,csvDelim:cfgDelim.value,autoDoneEnabled:cfgAutoDoneEn.checked,autoDoneSec:Math.min(300,Math.max(1,ads)),resetPromptSec:isNaN(rp)?3:rp,resetHoldSec:isNaN(rh)?5:rh,resetPin:isNaN(rpin)?9:rpin};
  await fetch('/api/settings',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)});
  loadSettings();cfgMsg.textContent='Shranjeno!';setTimeout(()=>cfgMsg.textContent='',2500);
}
async function restoreBackup(){const f=restoreFile.files[0];if(!f)return;await fetch('/api/restore',{method:'POST',headers:{'Content-Type':'application/json'},body:await f.text()});loadSettings();}
async function factoryReset(){
  if(!confirm('Potrditev 1/2: Res želite izbrisati vse nastavitve, WiFi podatke in CSV dnevnike na ESP32-C3?'))return;
  if(!confirm('Zadnje opozorilo 2/2: Vsi podatki v pomnilniku ESP32 bodo NEPOVRATNO izbrisani. Nadaljujem?'))return;
  await fetch('/api/factory_reset',{method:'POST'});
  alert('ESP32-C3 se ponastavlja in bo ponovno zagnan.');
}
loadSettings().then(loadCalls);
</script></body></html>)rawliteral";

// ---------------- HTTP Handlers ----------------
void handleRoot() {
  markWebClientActivity();
  server.send_P(200, "text/html; charset=utf-8", INDEX_HTML);
}

void handleCaptiveRedirect() {
  markWebClientActivity();
  if (apMode) {
    server.sendHeader("Location", "http://" + WiFi.softAPIP().toString() + "/", true);
    server.send(302, "text/plain", "");
  } else {
    handleRoot();
  }
}

void handleApiCalls() {
  markWebClientActivity();
  String dateStr = server.hasArg("date") ? server.arg("date") : currentDateStr();
  loadCallsForDate(dateStr);
  String out = "[";
  for (size_t i = 0; i < g_calls.size(); i++) {
    const CallRecord& r = g_calls[i];
    if (i > 0) out += ",";
    out += "{\"id\":\"" + jsonEscape(r.id) + "\",\"timestamp\":" + String((long long)r.timestamp) +
           ",\"datetime\":\"" + jsonEscape(r.datetime) + "\",\"number\":\"" + jsonEscape(r.number) +
           "\",\"name\":\"" + jsonEscape(r.name) + "\",\"type\":\"" + jsonEscape(r.type) +
           "\",\"duration\":" + String(r.duration) + ",\"calledBack\":" + (r.calledBack ? "true" : "false") +
           ",\"calledBackAt\":\"" + jsonEscape(r.calledBackAt) + "\"}";
  }
  out += "]";
  server.send(200, "application/json; charset=utf-8", out);
}

void handleApiToggle() {
  String dateStr = server.hasArg("date") ? server.arg("date") : currentDateStr();
  bool ok = toggleCallBackStatus(dateStr, server.arg("id"), server.arg("done") == "1");
  notifyBleStatus();
  updateOledDisplay();
  server.send(ok ? 200 : 404, "application/json", ok ? "{\"ok\":true}" : "{\"ok\":false}");
}

void handleApiExport() {
  String dateStr = server.hasArg("date") ? server.arg("date") : currentDateStr();
  loadCallsForDate(dateStr);
  String d = cfgCsvDelim;
  String csv = "\xEF\xBB\xBF";
  csv += "ID" + d + "Cas" + d + "Stevilka" + d + "Ime" + d + "Vrsta" + d + "Trajanje(s)" + d + "Poklicano" + d + "Cas povratnega\r\n";
  for (size_t i = 0; i < g_calls.size(); i++) {
    const CallRecord& r = g_calls[i];
    String v = (r.type == "missed") ? "Zgresen" : (r.type == "outgoing" ? "Narejen" : "Prejet");
    csv += r.id + d + r.datetime + d + r.number + d + r.name + d + v + d + String(r.duration) + d + (r.calledBack ? "DA" : "NE") + d + r.calledBackAt + "\r\n";
  }
  server.sendHeader("Content-Disposition", "attachment; filename=\"kliclink_" + dateStr + ".csv\"");
  server.send(200, "text/csv; charset=utf-8", csv);
}

void handleApiLogs() {
  File root = SPIFFS.open("/");
  String out = "[";
  bool first = true;
  File f = root.openNextFile();
  while (f) {
    String n = String(f.name());
    if (n.endsWith(".csv") && n.indexOf("log_") >= 0) {
      if (!first) out += ",";
      first = false;
      int idx = n.indexOf("log_");
      String base = n.substring(idx);
      String dateOnly = base.substring(4, base.length() - 4);
      out += "{\"name\":\"" + jsonEscape(base) + "\",\"date\":\"" + jsonEscape(dateOnly) + "\",\"size\":" + String(f.size()) + "}";
    }
    f = root.openNextFile();
  }
  out += "]";
  server.send(200, "application/json; charset=utf-8", out);
}

void handleApiLogsDelete() {
  String dateStr = server.arg("date");
  String path = logPathForDate(dateStr);
  bool ok = SPIFFS.exists(path) && SPIFFS.remove(path);
  if (ok && dateStr == currentDateStr()) {
    refreshTodayStatsCache(true);
    updateOledDisplay();
    notifyBleStatus();
  }
  server.send(200, "application/json", ok ? "{\"ok\":true}" : "{\"ok\":false}");
}

void handleWifiScan() {
  markWebClientActivity();
  int n = scanWifiSafe();
  String out = "[";
  int added = 0;
  for (int i = 0; i < n; i++) {
    String s = WiFi.SSID(i);
    if (!s.length()) continue;
    if (added > 0) out += ",";
    out += "{\"ssid\":\"" + jsonEscape(s) + "\",\"rssi\":" + String(WiFi.RSSI(i)) +
           ",\"enc\":" + (WiFi.encryptionType(i) == WIFI_AUTH_OPEN ? "false" : "true") + "}";
    added++;
  }
  out += "]";
  WiFi.scanDelete();
  server.send(200, "application/json; charset=utf-8", out);
}

void handleWifiSave() {
  markWebClientActivity();
  String body = server.arg("plain");
  String ssid = extractJsonStr(body, "ssid");
  ssid.trim();
  if (!ssid.length()) { server.send(400, "application/json", "{\"ok\":false,\"msg\":\"Manjka SSID\"}"); return; }
  cfgWifiSsid = ssid;
  cfgWifiPass = extractJsonStr(body, "pass");
  saveConfig();
  server.send(200, "application/json", "{\"ok\":true,\"msg\":\"WiFi shranjen! Ponovni zagon ESP32...\"}");
  scheduleRestart("WIFI SHRANJEN", ssid, 800);
}

void handleGetSettings() {
  markWebClientActivity();
  bool wifiOk = (!apMode && WiFi.status() == WL_CONNECTED);
  String ip = apMode ? WiFi.softAPIP().toString() : (wifiOk ? WiFi.localIP().toString() : "0.0.0.0");
  String dns = cfgHostname + ".local";
  int rssi = wifiOk ? WiFi.RSSI() : 0;
  String stNote = statusHeadline + (statusDetail.length() ? (": " + statusDetail) : "");
  String j = "{";
  j += "\"wifiSsid\":\"" + jsonEscape(cfgWifiSsid) + "\",";
  j += "\"deviceName\":\"" + jsonEscape(cfgDeviceName) + "\",";
  j += "\"hostname\":\"" + jsonEscape(cfgHostname) + "\",";
  j += "\"dns\":\"" + jsonEscape(dns) + "\",";
  j += "\"ip\":\"" + ip + "\",";
  j += "\"ap\":" + String(apMode ? "true" : "false") + ",";
  j += "\"wifiOk\":" + String(wifiOk ? "true" : "false") + ",";
  j += "\"bleOk\":" + String(bleClientConnected ? "true" : "false") + ",";
  j += "\"rssi\":" + String(rssi) + ",";
  j += "\"up\":" + String(millis() / 1000UL) + ",";
  j += "\"espTime\":\"" + jsonEscape(currentTimeShort()) + "\",";
  j += "\"serverEpoch\":" + String((long long)time(nullptr)) + ",";
  j += "\"spiffsPct\":" + String(currentSpiffsUsedPct()) + ",";
  j += "\"pending\":" + String(cachedPending) + ",";
  j += "\"done\":" + String(cachedDone) + ",";
  j += "\"statusNote\":\"" + jsonEscape(stNote) + "\",";
  j += "\"tzPosix\":\"" + jsonEscape(cfgTzPosix) + "\",";
  j += "\"dstLabel\":\"" + jsonEscape(currentDstLabel()) + "\",";
  j += "\"oledMode\":\"" + jsonEscape(cfgOledMode) + "\",";
  j += "\"oledSda\":" + String(cfgOledSda) + ",";
  j += "\"oledScl\":" + String(cfgOledScl) + ",";
  j += "\"theme\":\"" + jsonEscape(cfgTheme) + "\",";
  j += "\"accent\":\"" + jsonEscape(cfgAccent) + "\",";
  j += "\"fontSize\":\"" + jsonEscape(cfgFontSize) + "\",";
  j += "\"fontScale\":" + String(cfgFontScale) + ",";
  j += "\"csvDelim\":\"" + jsonEscape(cfgCsvDelim) + "\",";
  j += "\"refreshMs\":" + String(cfgRefreshMs) + ",";
  j += "\"resetPin\":" + String(cfgResetPin) + ",";
  j += "\"resetPromptSec\":" + String(cfgResetPromptSec) + ",";
  j += "\"resetHoldSec\":" + String(cfgResetHoldSec) + ",";
  j += "\"autoDoneEnabled\":" + String(cfgAutoDoneEnabled ? "true" : "false") + ",";
  j += "\"autoDoneSec\":" + String(cfgAutoDoneSec) + ",";
  j += "\"smsFwdEnabled\":" + String(cfgSmsFwdEnabled ? "true" : "false") + ",";
  j += "\"smsFwdNum\":\"" + jsonEscape(cfgSmsFwdNum) + "\",";
  j += "\"smsIncludeSender\":" + String(cfgSmsIncludeSender ? "true" : "false") + ",";
  j += "\"smsFilter\":\"" + jsonEscape(cfgSmsFilter) + "\"";
  j += "}";
  server.send(200, "application/json; charset=utf-8", j);
}

void handlePostSettings() {
  markWebClientActivity();
  String body = server.arg("plain");
  String s;
  bool smsChanged = false;
  bool autoDoneChanged = false;
  bool rebootNeeded = false;
  s = extractJsonStr(body, "deviceName"); if (s.length() && s != cfgDeviceName) { cfgDeviceName = s; rebootNeeded = true; }
  s = extractJsonStr(body, "hostname"); if (s.length() && s != cfgHostname) { cfgHostname = s; rebootNeeded = true; }
  s = extractJsonStr(body, "tzPosix"); if (s.length()) cfgTzPosix = s;
  s = extractJsonStr(body, "oledMode"); if (s.length()) cfgOledMode = s;
  cfgOledSda = (int)extractJsonLong(body, "oledSda", cfgOledSda);
  cfgOledScl = (int)extractJsonLong(body, "oledScl", cfgOledScl);
  int rp = (int)extractJsonLong(body, "resetPin", cfgResetPin);
  if (rp >= 0 && rp <= 21) cfgResetPin = rp;
  int rpr = (int)extractJsonLong(body, "resetPromptSec", cfgResetPromptSec);
  if (rpr >= 0 && rpr <= 30) cfgResetPromptSec = rpr;
  int rhl = (int)extractJsonLong(body, "resetHoldSec", cfgResetHoldSec);
  if (rhl >= 1 && rhl <= 30) cfgResetHoldSec = rhl;
  if (body.indexOf("\"autoDoneEnabled\"") >= 0) {
    cfgAutoDoneEnabled = extractJsonBool(body, "autoDoneEnabled", cfgAutoDoneEnabled);
    autoDoneChanged = true;
  }
  if (body.indexOf("\"autoDoneSec\"") >= 0) {
    int ads = (int)extractJsonLong(body, "autoDoneSec", cfgAutoDoneSec);
    if (ads >= 1 && ads <= 300) { cfgAutoDoneSec = ads; autoDoneChanged = true; }
  }
  if (body.indexOf("\"smsFwdEnabled\"") >= 0) {
    cfgSmsFwdEnabled = extractJsonBool(body, "smsFwdEnabled", cfgSmsFwdEnabled);
    smsChanged = true;
  }
  if (body.indexOf("\"smsFwdNum\"") >= 0) {
    cfgSmsFwdNum = extractJsonStr(body, "smsFwdNum");
    smsChanged = true;
  }
  if (body.indexOf("\"smsIncludeSender\"") >= 0) {
    cfgSmsIncludeSender = extractJsonBool(body, "smsIncludeSender", cfgSmsIncludeSender);
    smsChanged = true;
  }
  if (body.indexOf("\"smsFilter\"") >= 0) {
    cfgSmsFilter = extractJsonStr(body, "smsFilter");
    smsChanged = true;
  }
  s = extractJsonStr(body, "theme"); if (s.length()) cfgTheme = s;
  s = extractJsonStr(body, "accent"); if (s.length()) cfgAccent = s;
  s = extractJsonStr(body, "fontSize"); if (s.length()) cfgFontSize = s;
  int fsc = (int)extractJsonLong(body, "fontScale", cfgFontScale);
  if (fsc >= 75 && fsc <= 160) cfgFontScale = fsc;
  s = extractJsonStr(body, "csvDelim"); if (s == ";" || s == ",") cfgCsvDelim = s;
  saveConfig();
  applyTimezone();
  initOled();
  setEspStatusBanner("Nastavitve OK", smsChanged ? "SMS posodob." : "Posodobljeno", true);
  updateOledDisplay();
  notifyBleStatus();
  notifyBleConfigJson(buildBleConfigJson());
  if (smsChanged) {
    notifyBleConfigJson(buildBleSmsConfigJson());
  }
  if (autoDoneChanged) {
    notifyBleConfigJson(buildBleAutoDoneJson());
  }
  server.send(200, "application/json", rebootNeeded ? "{\"ok\":true,\"reboot\":true}" : "{\"ok\":true}");
  if (rebootNeeded) {
    scheduleRestart("NASTAVITVE OK", "Restart...", 750);
  }
}

void handleApiSmsLogs() {
  markWebClientActivity();
  String out = "[";
  int idx = 0;
  for (int i = (int)g_smsLogs.size() - 1; i >= 0; i--) {
    const SmsLogItem& r = g_smsLogs[i];
    if (idx++ > 0) out += ",";
    out += "{\"datetime\":\"" + jsonEscape(r.datetime) +
           "\",\"sender\":\"" + jsonEscape(r.sender) +
           "\",\"target\":\"" + jsonEscape(r.target) +
           "\",\"preview\":\"" + jsonEscape(r.preview) +
           "\",\"ok\":" + (r.ok ? "true" : "false") + "}";
  }
  out += "]";
  server.send(200, "application/json; charset=utf-8", out);
}

void handleBackup() {
  markWebClientActivity();
  File f = SPIFFS.open("/config.json", "r");
  String data = f ? f.readString() : "{}";
  if (f) f.close();
  server.sendHeader("Content-Disposition", "attachment; filename=\"kliclink_backup.json\"");
  server.send(200, "application/json; charset=utf-8", data);
}

void handleRestore() {
  markWebClientActivity();
  String body = server.arg("plain");
  File f = SPIFFS.open("/config.json", "w");
  if (f) { f.print(body); f.close(); }
  loadConfig();
  initOled();
  setEspStatusBanner("Backup OK", "Restart...", true);
  updateOledDisplay();
  notifyBleStatus();
  server.send(200, "application/json", "{\"ok\":true}");
  scheduleRestart("BACKUP OK", "Restart...", 750);
}

void handleFactoryReset() {
  server.send(200, "application/json", "{\"ok\":true}");
  delay(350);
  performFactoryResetAndRestart();
}

void handleApiDial() {
  markWebClientActivity();
  String body = server.arg("plain");
  String num = server.hasArg("num") ? server.arg("num") : extractJsonStr(body, "num");
  String name = server.hasArg("name") ? server.arg("name") : extractJsonStr(body, "name");
  num.trim();
  if (!num.length()) {
    server.send(400, "application/json; charset=utf-8", "{\"ok\":false,\"msg\":\"Manjka telefonska stevilka.\"}");
    return;
  }
  if (!bleClientConnected) {
    server.send(200, "application/json; charset=utf-8", "{\"ok\":false,\"msg\":\"Telefon ni povezan preko BLE z ESP32-C3!\"}");
    return;
  }
  String payload = "{\"ev\":\"dial\",\"num\":\"" + jsonEscape(num) + "\",\"name\":\"" + jsonEscape(name) + "\"}";
  notifyBleConfigJson(payload);
  lastCallerBanner = "Klic:" + num;
  setEspStatusBanner("KLICAM", num, true);
  updateOledDisplay();
  server.send(200, "application/json; charset=utf-8", "{\"ok\":true,\"msg\":\"Klic poslan na telefon: " + jsonEscape(num) + "\"}");
}

void handleApiHangup() {
  markWebClientActivity();
  if (!bleClientConnected) {
    server.send(200, "application/json; charset=utf-8", "{\"ok\":false,\"msg\":\"Telefon ni povezan preko BLE z ESP32-C3!\"}");
    return;
  }
  notifyBleConfigJson("{\"ev\":\"hangup\"}");
  setEspStatusBanner("PREKINJAM", "Klic prekinjen", true);
  updateOledDisplay();
  server.send(200, "application/json; charset=utf-8", "{\"ok\":true,\"msg\":\"Ukaz za prekinitev klica poslan na telefon.\"}");
}

void handleApiSmsTest() {
  markWebClientActivity();
  String body = server.arg("plain");
  String num = extractJsonStr(body, "num");
  num.trim();
  if (!num.length()) num = cfgSmsFwdNum;
  bool inc = extractJsonBool(body, "inc", cfgSmsIncludeSender);
  String flt = extractJsonStr(body, "flt");
  if (!num.length()) {
    server.send(400, "application/json; charset=utf-8", "{\"ok\":false,\"msg\":\"Vnesite ciljno številko za testni SMS!\"}");
    return;
  }
  if (!bleClientConnected) {
    server.send(200, "application/json; charset=utf-8", "{\"ok\":false,\"msg\":\"Telefon ni povezan preko BLE z ESP32-C3!\"}");
    return;
  }
  String payload = "{\"ev\":\"test_sms\",\"num\":\"" + jsonEscape(num) +
                   "\",\"inc\":" + (inc ? "true" : "false") +
                   ",\"flt\":\"" + jsonEscape(flt) + "\"}";
  notifyBleConfigJson(payload);
  setEspStatusBanner("TEST SMS", num, true);
  updateOledDisplay();
  server.send(200, "application/json; charset=utf-8", "{\"ok\":true,\"msg\":\"Testni SMS poslan telefonu za " + jsonEscape(num) + "\"}");
}

void processBleConfigCommand(const String& json) {
  String cmd = extractJsonStr(json, "cmd");
  Serial.printf("[BLE-CFG] Ukaz: %s\n", cmd.c_str());

  if (cmd == "wifi_scan") {
    setEspStatusBanner("WiFi SKEN", "Iscem omrezja...", true);
    updateOledDisplay();
    int n = scanWifiSafe();
    String out = "{\"ev\":\"wifi\",\"nets\":[";
    int added = 0;
    for (int i = 0; i < n && added < 12; i++) {
      String ssid = WiFi.SSID(i);
      ssid.trim();
      if (!ssid.length()) continue;
      if (out.length() > 540) break;
      if (added > 0) out += ",";
      out += "{\"s\":\"" + jsonEscape(ssid) + "\",\"r\":" + String(WiFi.RSSI(i)) +
             ",\"e\":" + (WiFi.encryptionType(i) == WIFI_AUTH_OPEN ? "false" : "true") + "}";
      added++;
    }
    out += "]";
    if (n < 0) out += ",\"err\":" + String(n);
    out += "}";
    WiFi.scanDelete();
    setEspStatusBanner("WiFi SKEN", String(added) + " omrezij", true);
    updateOledDisplay();
    Serial.printf("[WiFi-BLE] Posiljam %d omrezij (%d B)\n", added, (int)out.length());
    notifyBleConfigJson(out);
  } else if (cmd == "wifi_set") {
    String ssid = extractJsonStr(json, "ssid");
    ssid.trim();
    if (!ssid.length()) {
      notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":false,\"reboot\":false,\"msg\":\"SSID ne sme biti prazen.\"}");
      return;
    }
    cfgWifiSsid = ssid;
    cfgWifiPass = extractJsonStr(json, "pass");
    saveConfig();
    notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":true,\"reboot\":true,\"msg\":\"WiFi shranjen! Ponovni zagon ESP32...\"}");
    scheduleRestart("WIFI SHRANJEN", ssid, 950);
  } else if (cmd == "set_reset") {
    int rp = (int)extractJsonLong(json, "pin", cfgResetPin);
    int rpr = (int)extractJsonLong(json, "promptSec", cfgResetPromptSec);
    int rhl = (int)extractJsonLong(json, "holdSec", cfgResetHoldSec);
    if (rp >= 0 && rp <= 21) cfgResetPin = rp;
    if (rpr >= 0 && rpr <= 30) cfgResetPromptSec = rpr;
    if (rhl >= 1 && rhl <= 30) cfgResetHoldSec = rhl;
    saveConfig();
    notifyBleConfigJson(buildBleConfigJson());
    notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":true,\"reboot\":true,\"msg\":\"Casovniki shranjeni! Ponovni zagon ESP32...\"}");
    scheduleRestart("RESET NAST.", "Restart...", 950);
  } else if (cmd == "set_sms") {
    bool doReboot = extractJsonBool(json, "reboot", true);
    cfgSmsFwdEnabled = extractJsonBool(json, "en", cfgSmsFwdEnabled);
    if (json.indexOf("\"num\"") >= 0) cfgSmsFwdNum = extractJsonStr(json, "num");
    cfgSmsIncludeSender = extractJsonBool(json, "inc", cfgSmsIncludeSender);
    if (json.indexOf("\"flt\"") >= 0) cfgSmsFilter = extractJsonStr(json, "flt");
    saveConfig();
    notifyBleConfigJson(buildBleConfigJson());
    if (doReboot) {
      notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":true,\"reboot\":true,\"msg\":\"SMS nastavitve shranjene! Ponovni zagon ESP32...\"}");
      scheduleRestart("SMS NAST.", "Restart...", 950);
    } else {
      notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":true,\"reboot\":false,\"msg\":\"SMS nastavitve usklajene na ESP32.\"}");
      setEspStatusBanner("SMS OK", cfgSmsFwdEnabled ? "Vklopljeno" : "Izklopljeno", true);
      updateOledDisplay();
    }
  } else if (cmd == "set_auto_done") {
    cfgAutoDoneEnabled = extractJsonBool(json, "en", cfgAutoDoneEnabled);
    int ads = (int)extractJsonLong(json, "sec", cfgAutoDoneSec);
    if (ads >= 1 && ads <= 300) cfgAutoDoneSec = ads;
    saveConfig();
    notifyBleConfigJson(buildBleConfigJson());
    notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":true,\"reboot\":false,\"msg\":\"Samod. opravljeno nad " + String(cfgAutoDoneSec) + "s shranjeno.\"}");
    setEspStatusBanner("AUTO OK", cfgAutoDoneEnabled ? (">" + String(cfgAutoDoneSec) + "s") : "Izklopljeno", true);
    updateOledDisplay();
  } else if (cmd == "set_device") {
    String dev = extractJsonStr(json, "dev"); dev.trim();
    String host = extractJsonStr(json, "host"); host.trim();
    String tz = extractJsonStr(json, "tz"); tz.trim();
    String oled = extractJsonStr(json, "oled"); oled.trim();
    if (dev.length()) cfgDeviceName = dev;
    if (host.length()) {
      host.toLowerCase();
      host.replace(" ", "-");
      cfgHostname = host;
    }
    if (tz.length()) cfgTzPosix = tz;
    if (oled == "72x40" || oled == "128x64" || oled == "off") cfgOledMode = oled;
    saveConfig();
    applyTimezone();
    notifyBleConfigJson(buildBleConfigJson());
    notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":true,\"reboot\":true,\"msg\":\"Nastavitve naprave shranjene! Ponovni zagon ESP32...\"}");
    scheduleRestart("NAPRAVA NAST.", "Restart...", 950);
  } else if (cmd == "reboot") {
    notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":true,\"reboot\":true,\"msg\":\"Ponovni zagon ESP32-C3...\"}");
    scheduleRestart("PONOVNI ZAGON", "ESP32-C3...", 750);
  } else if (cmd == "sms_log") {
    String sender = extractJsonStr(json, "sender");
    String target = extractJsonStr(json, "target");
    String preview = extractJsonStr(json, "preview");
    long long ts = extractJsonLong(json, "ts", 0);
    bool ok = extractJsonBool(json, "ok", true);
    appendSmsLog(sender, target, preview, ts, ok);
    setEspStatusBanner(ok ? "SMS poslan" : "SMS napaka", target, true);
    updateOledDisplay();
  } else if (cmd == "get_cfg") {
    hasClientConnected = true;
    notifyBleStatus();
    notifyBleConfigJson(buildBleConfigJson());
    updateOledDisplay();
  } else if (cmd == "factory_reset") {
    notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":true,\"reboot\":true,\"msg\":\"Ponastavljam ESP32 in cistim spomin...\"}");
    delay(450);
    performFactoryResetAndRestart();
  }
}

// ---------------- Arduino Setup & Loop ----------------
void setup() {
  Serial.begin(115200);
  delay(250);
  Serial.println("\n=== KlicLink ESP32-C3 ===");
  WiFi.persistent(false);

  if (SPIFFS.begin(true)) {
    loadConfig();
    loadSmsLogs();
    refreshTodayStatsCache(true);
  }
  initOled();
  checkBootFactoryReset();
  if (!connectToSavedWifi()) initWifiStaIdle();
  setupBle();
  updateOledDisplay();

  server.on("/", HTTP_GET, handleRoot);
  server.on("/generate_204", HTTP_GET, handleCaptiveRedirect);
  server.on("/hotspot-detect.html", HTTP_GET, handleCaptiveRedirect);
  server.on("/connecttest.txt", HTTP_GET, handleCaptiveRedirect);
  server.on("/api/calls", HTTP_GET, handleApiCalls);
  server.on("/api/toggle", HTTP_POST, handleApiToggle);
  server.on("/api/export", HTTP_GET, handleApiExport);
  server.on("/api/logs", HTTP_GET, handleApiLogs);
  server.on("/api/logs/delete", HTTP_POST, handleApiLogsDelete);
  server.on("/api/wifi/scan", HTTP_GET, handleWifiScan);
  server.on("/api/wifi/save", HTTP_POST, handleWifiSave);
  server.on("/api/settings", HTTP_GET, handleGetSettings);
  server.on("/api/settings", HTTP_POST, handlePostSettings);
  server.on("/api/sms_logs", HTTP_GET, handleApiSmsLogs);
  server.on("/api/backup", HTTP_GET, handleBackup);
  server.on("/api/restore", HTTP_POST, handleRestore);
  server.on("/api/factory_reset", HTTP_POST, handleFactoryReset);
  server.on("/api/dial", HTTP_POST, handleApiDial);
  server.on("/api/hangup", HTTP_POST, handleApiHangup);
  server.on("/api/sms_test", HTTP_POST, handleApiSmsTest);
  server.onNotFound(handleCaptiveRedirect);
  server.begin();
}

void loop() {
  if (apMode) dnsServer.processNextRequest();
  server.handleClient();

  if (pendingRestart && (long)(millis() - restartAtMs) >= 0) {
    Serial.println("[SYS] Ponovni zagon ESP32-C3 z novimi nastavitvami...");
    delay(80);
    ESP.restart();
  }

  if (pendingTimeSync > 0) {
    struct timeval tv = { (time_t)pendingTimeSync, 0 };
    settimeofday(&tv, nullptr);
    applyTimezone();
    pendingTimeSync = 0;
    refreshTodayStatsCache(true);
    setEspStatusBanner("Ura OK", currentTimeShort(), true);
    notifyBleStatus();
    updateOledDisplay();
  }

  std::vector<String> chunks;
  std::vector<String> cfgChunks;
  if (bleMutex && xSemaphoreTake(bleMutex, 0) == pdTRUE) {
    if (!rxRawChunks.empty()) chunks.swap(rxRawChunks);
    if (!rxCfgChunks.empty()) cfgChunks.swap(rxCfgChunks);
    xSemaphoreGive(bleMutex);
  }

  if (!chunks.empty()) {
    for (size_t i = 0; i < chunks.size(); i++) bleStreamBuffer += chunks[i];
    if (bleStreamBuffer.length() > 4096) bleStreamBuffer = "";
    int nlIdx = bleStreamBuffer.indexOf('\n');
    while (nlIdx >= 0) {
      String pkt = bleStreamBuffer.substring(0, nlIdx);
      pkt.trim();
      if (pkt.length() > 0) {
        upsertCallFromJson(pkt);
        setEspStatusBanner("NOV KLIC", lastCallerBanner, true);
      }
      bleStreamBuffer = bleStreamBuffer.substring(nlIdx + 1);
      nlIdx = bleStreamBuffer.indexOf('\n');
    }
    notifyBleStatus();
    updateOledDisplay();
  }

  if (!cfgChunks.empty()) {
    for (size_t i = 0; i < cfgChunks.size(); i++) bleCfgBuffer += cfgChunks[i];
    if (bleCfgBuffer.length() > 2048) bleCfgBuffer = "";
    int nlIdx = bleCfgBuffer.indexOf('\n');
    while (nlIdx >= 0) {
      String pkt = bleCfgBuffer.substring(0, nlIdx);
      pkt.trim();
      if (pkt.length() > 0) processBleConfigCommand(pkt);
      bleCfgBuffer = bleCfgBuffer.substring(nlIdx + 1);
      nlIdx = bleCfgBuffer.indexOf('\n');
    }
  }

  if (millis() - lastStatusNotifyMs > 8000) {
    lastStatusNotifyMs = millis();
    notifyBleStatus();
  }
  if (millis() - lastOledRefreshMs > 3000) {
    lastOledRefreshMs = millis();
    oledPageIdx++;
    updateOledDisplay();
  }
}
