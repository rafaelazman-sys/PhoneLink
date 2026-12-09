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
#include <esp_wifi.h>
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
String cfgLang         = "en";                        // "en" | "sl" | "de" | "hr"
String cfgPhoneLang    = "en";                        // "en" | "sl" | "de" | "hr"
String cfgLayout       = "portrait";                  // "portrait" | "landscape" | "auto"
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
int    cfgLedPin           = 8;                       // Modra statusna LED (ESP32-C3 SuperMini = GPIO 8, -1 = izklop)
bool   cfgLedActiveLow     = true;                    // SuperMini modra LED je aktivna LOW
int    cfgLedHeartbeatSec  = 15;                      // Interval utripa ob zdravi povezavi (1 - 120s)
bool   cfgNoSleep          = true;                    // Prepreci spanje WiFi/modema (Always-Awake)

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
  bool isRinging;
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
bool g_callActive = false;
bool g_ringing = false;
String g_ringNum = "";
String g_ringName = "";
long long g_ringTs = 0;
String g_ringId = "";
bool wifiConnectingNow = false;
bool wifiScanningNow = false;
bool oledReady = false;
bool wireStarted = false;
String lastCallerBanner = "";
String statusHeadline = "Ready";
String statusDetail = "Waiting conn";
unsigned long statusEventMs = 0;
unsigned long lastWebActivityMs = 0;
unsigned long lastUsbSerialActivityMs = 0;
unsigned long lastOledRefreshMs = 0;
uint8_t oledPageIdx = 0;
bool pendingRestart = false;
unsigned long restartAtMs = 0;
String usbRxBuffer = "";
int configuredLedHardwarePin = -1;
bool ledHardwareIsOn = false;
unsigned long lastLedFastToggleMs = 0;
bool ledFastPhase = false;
unsigned long lastLedHeartbeatMs = 0;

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
  oledDrawTextLine(1, 0, "WiFi...");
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

String getOledText(const String& key);

String currentDstLabel() {
  time_t now = time(nullptr);
  if (now < 1700000000) return getOledText("wait_time");
  applyTimezone();
  struct tm tmInfo;
  localtime_r(&now, &tmInfo);
  return (tmInfo.tm_isdst > 0) ? getOledText("dst") : getOledText("std");
}

String currentDateStr() {
  time_t now = time(nullptr);
  if (now < 1700000000) return "1970-01-01";
  return formatEpochDate((long long)now);
}

String currentDateTimeStr() {
  time_t now = time(nullptr);
  if (now < 1700000000) return getOledText("unknown_time");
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
  j += "\"lang\":\"" + jsonEscape(cfgLang) + "\",";
  j += "\"phoneLang\":\"" + jsonEscape(cfgPhoneLang) + "\",";
  j += "\"layout\":\"" + jsonEscape(cfgLayout) + "\",";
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
  j += "\"smsFilter\":\"" + jsonEscape(cfgSmsFilter) + "\",";
  j += "\"ledPin\":" + String(cfgLedPin) + ",";
  j += "\"ledActiveLow\":" + String(cfgLedActiveLow ? "true" : "false") + ",";
  j += "\"ledHeartbeatSec\":" + String(cfgLedHeartbeatSec) + ",";
  j += "\"noSleep\":" + String(cfgNoSleep ? "true" : "false");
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
  s = extractJsonStr(raw, "lang"); if (s == "en" || s == "sl" || s == "de" || s == "hr") cfgLang = s;
  s = extractJsonStr(raw, "phoneLang"); if (s == "en" || s == "sl" || s == "de" || s == "hr") cfgPhoneLang = s;
  s = extractJsonStr(raw, "layout"); if (s == "portrait" || s == "landscape" || s == "auto") cfgLayout = s;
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
  int lp = (int)extractJsonLong(raw, "ledPin", 8);
  if (lp >= -1 && lp <= 21) cfgLedPin = lp;
  if (raw.indexOf("\"ledActiveLow\"") >= 0) cfgLedActiveLow = extractJsonBool(raw, "ledActiveLow", true);
  int lhb = (int)extractJsonLong(raw, "ledHeartbeatSec", 15);
  if (lhb >= 1 && lhb <= 120) cfgLedHeartbeatSec = lhb;
  if (raw.indexOf("\"noSleep\"") >= 0) cfgNoSleep = extractJsonBool(raw, "noSleep", true);
  applyTimezone();
}

String getOledText(const String& key) {
  if (cfgLang == "sl") {
    if (key == "ready") return "Pripravljen";
    if (key == "waiting_conn") return "Cakam povezavo";
    if (key == "ble_wait") return "BLE: Cakam";
    if (key == "ble_conn") return "BLE povezan";
    if (key == "ble_disc") return "BLE prekinjen";
    if (key == "wait_phone") return "Cakam telefon";
    if (key == "connect_hdr") return "POVEZI SE:";
    if (key == "first_wait") return "Prvi zaslon - cakam";
    if (key == "set_in_app") return "Nastavi v app";
    if (key == "wait_time") return "Cakam cas";
    if (key == "unknown_time") return "neznan cas";
    if (key == "time_ok") return "Ura OK";
    if (key == "new_call") return "NOV KLIC";
    if (key == "dst") return "Letni cas (DST)";
    if (key == "std") return "Zimski cas";
    if (key == "calls") return "Klici";
    if (key == "last") return "Zadnji: ";
    if (key == "setup_ap") return "AP:Setup";
    if (key == "ap_ready") return "AP Setup pripr.";
    if (key == "wifi_not_set") return "WiFi:ni nast";
    if (key == "wifi_no_conn") return "WiFi ni pov.";
    if (key == "wifi_scan") return "WiFi SKEN";
    if (key == "wifi_scanning") return "Iscem omr...";
    if (key == "wifi_saved") return "WIFI SHRANJEN";
    if (key == "time_lbl") return "Ura: ";
    if (key == "call_active") return "KLIC AKTIVEN";
    if (key == "hangup") return "PREKINI";
    if (key == "call_ended") return "Klic koncan";
    if (key == "www_conn") return "WWW povezan";
    if (key == "settings_ok") return "NAST. OK";
    if (key == "backup_ok") return "BACKUP OK";
    if (key == "reset_cfg") return "RESET NAST.";
    if (key == "sms_cfg") return "SMS NAST.";
    if (key == "dev_cfg") return "NAPRAVA NAST.";
    if (key == "rebooting") return "PONOVNI ZAGON";
    if (key == "updated") return "Posodobljeno";
    if (key == "enabled") return "Vklopljeno";
    if (key == "disabled") return "Izklopljeno";
    if (key == "sms_sent") return "SMS poslan";
    if (key == "sms_err") return "SMS napaka";
    if (key == "ringing") return "ZVONI!";
    if (key == "usb_conn") return "USB povezan";
    if (key == "nets_suffix") return " omrezij";
  } else if (cfgLang == "de") {
    if (key == "ready") return "Bereit";
    if (key == "waiting_conn") return "Warte auf Verb.";
    if (key == "ble_wait") return "BLE: Warte";
    if (key == "ble_conn") return "BLE verbund.";
    if (key == "ble_disc") return "BLE getrennt";
    if (key == "wait_phone") return "Warte Handy";
    if (key == "connect_hdr") return "VERBINDEN:";
    if (key == "first_wait") return "Warte auf App";
    if (key == "set_in_app") return "In App einst.";
    if (key == "wait_time") return "Warte Zeit";
    if (key == "unknown_time") return "unbek. Zeit";
    if (key == "time_ok") return "Uhr OK";
    if (key == "new_call") return "NEUER ANRUF";
    if (key == "dst") return "Sommerzeit";
    if (key == "std") return "Winterzeit";
    if (key == "calls") return "Anrufe";
    if (key == "last") return "Letzt: ";
    if (key == "setup_ap") return "AP:Setup";
    if (key == "ap_ready") return "AP Setup bereit";
    if (key == "wifi_not_set") return "WLAN:n.konf.";
    if (key == "wifi_no_conn") return "WLAN n.verb.";
    if (key == "wifi_scan") return "WLAN SCAN";
    if (key == "wifi_scanning") return "Suche Netze...";
    if (key == "wifi_saved") return "WLAN GESPEICH.";
    if (key == "time_lbl") return "Zeit: ";
    if (key == "call_active") return "ANRUF AKTIV";
    if (key == "hangup") return "AUFLEGEN";
    if (key == "call_ended") return "Anruf beendet";
    if (key == "www_conn") return "WWW verb.";
    if (key == "settings_ok") return "EINST. OK";
    if (key == "backup_ok") return "BACKUP OK";
    if (key == "reset_cfg") return "RESET TIMER";
    if (key == "sms_cfg") return "SMS EINST.";
    if (key == "dev_cfg") return "GERAET EINST.";
    if (key == "rebooting") return "NEUSTART";
    if (key == "updated") return "Aktualisiert";
    if (key == "enabled") return "Aktiviert";
    if (key == "disabled") return "Deaktiviert";
    if (key == "sms_sent") return "SMS gesend.";
    if (key == "sms_err") return "SMS Fehler";
    if (key == "ringing") return "KLINGELT!";
    if (key == "usb_conn") return "USB verb.";
    if (key == "nets_suffix") return " Netze";
  } else if (cfgLang == "hr") {
    if (key == "ready") return "Spremno";
    if (key == "waiting_conn") return "Cekam vezu";
    if (key == "ble_wait") return "BLE: Cekam";
    if (key == "ble_conn") return "BLE spojen";
    if (key == "ble_disc") return "BLE prekinut";
    if (key == "wait_phone") return "Cekam mobitel";
    if (key == "connect_hdr") return "POVEZI SE:";
    if (key == "first_wait") return "Cekam povez.";
    if (key == "set_in_app") return "Postavi u app";
    if (key == "wait_time") return "Cekam sat";
    if (key == "unknown_time") return "nepoznato vr.";
    if (key == "time_ok") return "Sat OK";
    if (key == "new_call") return "NOVI POZIV";
    if (key == "dst") return "Ljetno vr.";
    if (key == "std") return "Zimsko vr.";
    if (key == "calls") return "Pozivi";
    if (key == "last") return "Zadnji: ";
    if (key == "setup_ap") return "AP:Setup";
    if (key == "ap_ready") return "AP Setup spr.";
    if (key == "wifi_not_set") return "WiFi:nije p.";
    if (key == "wifi_no_conn") return "WiFi nije sp.";
    if (key == "wifi_scan") return "WiFi SKEN";
    if (key == "wifi_scanning") return "Trazim mreze...";
    if (key == "wifi_saved") return "WIFI SPREMLJEN";
    if (key == "time_lbl") return "Sat: ";
    if (key == "call_active") return "POZIV AKTIVAN";
    if (key == "hangup") return "PREKINI";
    if (key == "call_ended") return "Poziv zavrsen";
    if (key == "www_conn") return "WWW spojen";
    if (key == "settings_ok") return "POST. OK";
    if (key == "backup_ok") return "BACKUP OK";
    if (key == "reset_cfg") return "RESET TAJM.";
    if (key == "sms_cfg") return "SMS POST.";
    if (key == "dev_cfg") return "UREDJAJ POST.";
    if (key == "rebooting") return "RESTART";
    if (key == "updated") return "Azurirano";
    if (key == "enabled") return "Ukljuceno";
    if (key == "disabled") return "Iskljuceno";
    if (key == "sms_sent") return "SMS poslan";
    if (key == "sms_err") return "SMS greska";
    if (key == "ringing") return "ZVONI!";
    if (key == "usb_conn") return "USB spojen";
    if (key == "nets_suffix") return " mreza";
  } else { // EN
    if (key == "ready") return "Ready";
    if (key == "waiting_conn") return "Waiting conn";
    if (key == "ble_wait") return "BLE: Wait";
    if (key == "ble_conn") return "BLE linked";
    if (key == "ble_disc") return "BLE closed";
    if (key == "wait_phone") return "Wait phone";
    if (key == "connect_hdr") return "CONNECT:";
    if (key == "first_wait") return "Waiting for app";
    if (key == "set_in_app") return "Set in app";
    if (key == "wait_time") return "Waiting time";
    if (key == "unknown_time") return "unknown time";
    if (key == "time_ok") return "Clock OK";
    if (key == "new_call") return "NEW CALL";
    if (key == "dst") return "Summer time";
    if (key == "std") return "Winter time";
    if (key == "calls") return "Calls";
    if (key == "last") return "Last: ";
    if (key == "setup_ap") return "AP:Setup";
    if (key == "ap_ready") return "AP Setup ready";
    if (key == "wifi_not_set") return "WiFi:not set";
    if (key == "wifi_no_conn") return "WiFi offline";
    if (key == "wifi_scan") return "WiFi SCAN";
    if (key == "wifi_scanning") return "Scanning...";
    if (key == "wifi_saved") return "WIFI SAVED";
    if (key == "time_lbl") return "Time: ";
    if (key == "call_active") return "CALL ACTIVE";
    if (key == "hangup") return "HANG UP";
    if (key == "call_ended") return "Call ended";
    if (key == "www_conn") return "WWW linked";
    if (key == "settings_ok") return "SETTINGS OK";
    if (key == "backup_ok") return "BACKUP OK";
    if (key == "reset_cfg") return "RESET TIMERS";
    if (key == "sms_cfg") return "SMS CONFIG";
    if (key == "dev_cfg") return "DEVICE CFG";
    if (key == "rebooting") return "REBOOTING";
    if (key == "updated") return "Updated";
    if (key == "enabled") return "Enabled";
    if (key == "disabled") return "Disabled";
    if (key == "sms_sent") return "SMS sent";
    if (key == "sms_err") return "SMS failed";
    if (key == "ringing") return "RINGING!";
    if (key == "usb_conn") return "USB linked";
    if (key == "nets_suffix") return " nets";
  }
  return key;
}

String getEspText(const String& key) {
  if (cfgLang == "sl") {
    if (key == "unknown_caller") return "Neznan";
    if (key == "auto_prefix") return "Samod.";
    if (key == "csv_header") return "ID;Cas;Stevilka;Ime;Vrsta;Trajanje(s);Poklicano;Cas povratnega";
    if (key == "type_missed") return "Zgresen";
    if (key == "type_outgoing") return "Narejen";
    if (key == "type_incoming") return "Prejet";
    if (key == "yes") return "DA";
    if (key == "no") return "NE";
    if (key == "missing_ssid") return "Manjka SSID.";
    if (key == "ssid_empty") return "SSID ne sme biti prazen.";
    if (key == "wifi_saved_reboot") return "WiFi shranjen! Ponovni zagon ESP32...";
    if (key == "missing_num") return "Manjka telefonska številka.";
    if (key == "no_ble") return "Telefon ni povezan preko BLE z ESP32-C3!";
    if (key == "dial_sent_prefix") return "Klic poslan na telefon: ";
    if (key == "hangup_sent") return "Ukaz za prekinitev klica poslan na telefon.";
    if (key == "sms_test_missing_num") return "Vnesite ciljno številko za testni SMS!";
    if (key == "sms_test_sent_prefix") return "Testni SMS poslan telefonu za ";
    if (key == "timers_saved_reboot") return "Časovniki shranjeni! Ponovni zagon ESP32...";
    if (key == "sms_saved_reboot") return "SMS nastavitve shranjene! Ponovni zagon ESP32...";
    if (key == "sms_synced") return "SMS nastavitve usklajene na ESP32.";
    if (key == "autodone_saved_prefix") return "Samod. opravljeno nad ";
    if (key == "autodone_saved_suffix") return "s shranjeno.";
    if (key == "device_saved_reboot") return "Nastavitve naprave shranjene! Ponovni zagon ESP32...";
    if (key == "reboot_ack") return "Ponovni zagon ESP32-C3...";
    if (key == "factory_reset_ack") return "Ponastavljam ESP32 in čistim spomin...";
  } else if (cfgLang == "de") {
    if (key == "unknown_caller") return "Unbekannt";
    if (key == "auto_prefix") return "Auto";
    if (key == "csv_header") return "ID;Zeit;Nummer;Name;Typ;Dauer(s);Erledigt;Erledigt am";
    if (key == "type_missed") return "Verpasst";
    if (key == "type_outgoing") return "Ausgehend";
    if (key == "type_incoming") return "Eingehend";
    if (key == "yes") return "JA";
    if (key == "no") return "NEIN";
    if (key == "missing_ssid") return "SSID fehlt.";
    if (key == "ssid_empty") return "SSID darf nicht leer sein.";
    if (key == "wifi_saved_reboot") return "WLAN gespeichert! ESP32 startet neu...";
    if (key == "missing_num") return "Telefonnummer fehlt.";
    if (key == "no_ble") return "Telefon nicht per BLE mit ESP32-C3 verbunden!";
    if (key == "dial_sent_prefix") return "Anruf ans Telefon gesendet: ";
    if (key == "hangup_sent") return "Auflege-Befehl ans Telefon gesendet.";
    if (key == "sms_test_missing_num") return "Zielnummer für Test-SMS eingeben!";
    if (key == "sms_test_sent_prefix") return "Test-SMS ans Telefon gesendet für ";
    if (key == "timers_saved_reboot") return "Timer gespeichert! ESP32 startet neu...";
    if (key == "sms_saved_reboot") return "SMS-Einstellungen gespeichert! ESP32 startet neu...";
    if (key == "sms_synced") return "SMS-Einstellungen auf ESP32 synchronisiert.";
    if (key == "autodone_saved_prefix") return "Auto-Erledigt über ";
    if (key == "autodone_saved_suffix") return "s gespeichert.";
    if (key == "device_saved_reboot") return "Geräteeinstellungen gespeichert! ESP32 startet neu...";
    if (key == "reboot_ack") return "ESP32-C3 startet neu...";
    if (key == "factory_reset_ack") return "ESP32 wird zurückgesetzt und Speicher gelöscht...";
  } else if (cfgLang == "hr") {
    if (key == "unknown_caller") return "Nepoznat";
    if (key == "auto_prefix") return "Autom.";
    if (key == "csv_header") return "ID;Vrijeme;Broj;Ime;Vrsta;Trajanje(s);Nazvano;Nazvano u";
    if (key == "type_missed") return "Propusten";
    if (key == "type_outgoing") return "Odlazni";
    if (key == "type_incoming") return "Dolazni";
    if (key == "yes") return "DA";
    if (key == "no") return "NE";
    if (key == "missing_ssid") return "Nedostaje SSID.";
    if (key == "ssid_empty") return "SSID ne smije biti prazan.";
    if (key == "wifi_saved_reboot") return "WiFi spremljen! Ponovno pokretanje ESP32...";
    if (key == "missing_num") return "Nedostaje telefonski broj.";
    if (key == "no_ble") return "Telefon nije povezan putem BLE-a s ESP32-C3!";
    if (key == "dial_sent_prefix") return "Poziv poslan na telefon: ";
    if (key == "hangup_sent") return "Naredba za prekid poziva poslana na telefon.";
    if (key == "sms_test_missing_num") return "Unesite ciljni broj za testni SMS!";
    if (key == "sms_test_sent_prefix") return "Testni SMS poslan telefonu za ";
    if (key == "timers_saved_reboot") return "Tajmeri spremljeni! Ponovno pokretanje ESP32...";
    if (key == "sms_saved_reboot") return "SMS postavke spremljene! Ponovno pokretanje ESP32...";
    if (key == "sms_synced") return "SMS postavke sinkronizirane na ESP32.";
    if (key == "autodone_saved_prefix") return "Auto-završeno iznad ";
    if (key == "autodone_saved_suffix") return "s spremljeno.";
    if (key == "device_saved_reboot") return "Postavke uređaja spremljene! Ponovno pokretanje ESP32...";
    if (key == "reboot_ack") return "Ponovno pokretanje ESP32-C3...";
    if (key == "factory_reset_ack") return "Resetiram ESP32 i čistim memoriju...";
  } else { // EN
    if (key == "unknown_caller") return "Unknown";
    if (key == "auto_prefix") return "Auto";
    if (key == "csv_header") return "ID;Time;Number;Name;Type;Duration(s);Done;Done At";
    if (key == "type_missed") return "Missed";
    if (key == "type_outgoing") return "Outgoing";
    if (key == "type_incoming") return "Incoming";
    if (key == "yes") return "YES";
    if (key == "no") return "NO";
    if (key == "missing_ssid") return "Missing SSID.";
    if (key == "ssid_empty") return "SSID must not be empty.";
    if (key == "wifi_saved_reboot") return "WiFi saved! Rebooting ESP32...";
    if (key == "missing_num") return "Phone number is missing.";
    if (key == "no_ble") return "Phone is not connected to ESP32-C3 via BLE!";
    if (key == "dial_sent_prefix") return "Dial request sent to phone: ";
    if (key == "hangup_sent") return "Hang-up command sent to phone.";
    if (key == "sms_test_missing_num") return "Enter target phone number for test SMS!";
    if (key == "sms_test_sent_prefix") return "Test SMS sent to phone for ";
    if (key == "timers_saved_reboot") return "Timers saved! Rebooting ESP32...";
    if (key == "sms_saved_reboot") return "SMS settings saved! Rebooting ESP32...";
    if (key == "sms_synced") return "SMS settings synced on ESP32.";
    if (key == "autodone_saved_prefix") return "Auto-done threshold ";
    if (key == "autodone_saved_suffix") return "s saved.";
    if (key == "device_saved_reboot") return "Device settings saved! Rebooting ESP32...";
    if (key == "reboot_ack") return "Rebooting ESP32-C3...";
    if (key == "factory_reset_ack") return "Resetting ESP32 and wiping memory...";
  }
  return key;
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
  Serial.println("[RESET] Factory reset & wiping SPIFFS...");
  if (cfgOledMode == "72x40") {
    if (cfgLang == "sl") showResetOledLines("BRISEM...", "Cistim", "SPIFFS in", "WiFi", "nastavitve");
    else if (cfgLang == "de") showResetOledLines("LOESCHE...", "Leere", "SPIFFS &", "WLAN", "Daten");
    else if (cfgLang == "hr") showResetOledLines("BRISEM...", "Cistim", "SPIFFS i", "WiFi", "postavke");
    else showResetOledLines("WIPING...", "Clearing", "SPIFFS &", "WiFi", "settings");
  } else {
    if (cfgLang == "sl") showResetOledLines("PONASTAVITEV", "Cistim nastavitve", "in ves pomnilnik", "SPIFFS / WiFi NVS", "Prosim pocakajte...");
    else if (cfgLang == "de") showResetOledLines("ZURUECKSETZEN", "Loesche Daten", "und Speicher", "SPIFFS / WLAN NVS", "Bitte warten...");
    else if (cfgLang == "hr") showResetOledLines("RESETIRANJE", "Brisem postavke", "i memoriju", "SPIFFS / WiFi NVS", "Molim cekajte...");
    else showResetOledLines("FACTORY RESET", "Clearing settings", "and all memory", "SPIFFS / WiFi NVS", "Please wait...");
  }
  delay(200);
  WiFi.mode(WIFI_STA);
  WiFi.disconnect(true, true);
  SPIFFS.format();
  delay(250);
  if (cfgOledMode == "72x40") {
    if (cfgLang == "sl") showResetOledLines("KONCANO!", "Ponovni", "zagon...", "", "");
    else if (cfgLang == "de") showResetOledLines("FERTIG!", "Neustart", "...", "", "");
    else if (cfgLang == "hr") showResetOledLines("GOTOVO!", "Ponovno", "pokr...", "", "");
    else showResetOledLines("DONE!", "Rebooting", "...", "", "");
  } else {
    if (cfgLang == "sl") showResetOledLines("PONASTAVLJENO!", "Pomnilnik ociscen.", "Ponovni zagon...", "", "");
    else if (cfgLang == "de") showResetOledLines("ZURUECKGESETZT!", "Speicher geleert.", "Neustart...", "", "");
    else if (cfgLang == "hr") showResetOledLines("RESETIRANO!", "Memorija ociscena.", "Ponovno pokr...", "", "");
    else showResetOledLines("RESET COMPLETE!", "Memory wiped.", "Rebooting...", "", "");
  }
  delay(1500);
  ESP.restart();
}

void checkBootFactoryReset() {
  if (cfgResetPromptSec <= 0 || cfgResetHoldSec <= 0) return;
  pinMode(cfgResetPin, INPUT_PULLUP);
  Serial.printf("[RESET] Waiting %ds for GPIO%d...\n", cfgResetPromptSec, cfgResetPin);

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
        if (cfgLang == "sl") showResetOledLines("RESET?", "Pritisni", "GPIO" + String(cfgResetPin), "Cakam: " + String(rem) + "s", "(drzi gumb)");
        else if (cfgLang == "de") showResetOledLines("RESET?", "Druecke", "GPIO" + String(cfgResetPin), "Warte: " + String(rem) + "s", "(halten)");
        else if (cfgLang == "hr") showResetOledLines("RESET?", "Pritisni", "GPIO" + String(cfgResetPin), "Cekam: " + String(rem) + "s", "(drzi tipku)");
        else showResetOledLines("RESET?", "Press", "GPIO" + String(cfgResetPin), "Wait: " + String(rem) + "s", "(hold btn)");
      } else {
        if (cfgLang == "sl") showResetOledLines("KlicLink - Zagon", "Za reset nastavitev:", "PRITISNI GUMB GPIO" + String(cfgResetPin), "Cakam: " + String(rem) + " s", "Ob pritisku drzi " + String(cfgResetHoldSec) + "s");
        else if (cfgLang == "de") showResetOledLines("KlicLink - Start", "Fuer Werksreset:", "DRUECKE GPIO" + String(cfgResetPin), "Warte: " + String(rem) + " s", "Halten fuer " + String(cfgResetHoldSec) + "s");
        else if (cfgLang == "hr") showResetOledLines("KlicLink - Start", "Za reset postavki:", "PRITISNI GPIO" + String(cfgResetPin), "Cekam: " + String(rem) + " s", "Drzi " + String(cfgResetHoldSec) + "s");
        else showResetOledLines("KlicLink - Boot", "For factory reset:", "PRESS BUTTON GPIO" + String(cfgResetPin), "Wait: " + String(rem) + " s", "Hold for " + String(cfgResetHoldSec) + "s");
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
        if (cfgLang == "sl") showResetOledLines("DRZI GUMB!", "Reset cez:", "   " + String(rem) + " s", buildBar(pct, 10), "Ne spusti!");
        else if (cfgLang == "de") showResetOledLines("HALTEN!", "Reset in:", "   " + String(rem) + " s", buildBar(pct, 10), "Halten!");
        else if (cfgLang == "hr") showResetOledLines("DRZI TIPKU!", "Reset za:", "   " + String(rem) + " s", buildBar(pct, 10), "Ne pustaj!");
        else showResetOledLines("HOLD BTN!", "Reset in:", "   " + String(rem) + " s", buildBar(pct, 10), "Keep hold!");
      } else {
        if (cfgLang == "sl") showResetOledLines("PONASTAVITEV ESP32", "Drzi gumb pritisnjen", "Odstevanje: " + String(rem) + " s", buildBar(pct, 18), "Ne spusti do 0s!");
        else if (cfgLang == "de") showResetOledLines("ESP32 ZURUECKSETZEN", "Taste gedrueckt halten", "Countdown: " + String(rem) + " s", buildBar(pct, 18), "Bis 0s halten!");
        else if (cfgLang == "hr") showResetOledLines("RESETIRANJE ESP32", "Drzi tipku pritisnutu", "Odbrojavanje: " + String(rem) + " s", buildBar(pct, 18), "Ne pustaj do 0s!");
        else showResetOledLines("FACTORY RESET", "Keep button held", "Countdown: " + String(rem) + " s", buildBar(pct, 18), "Hold until 0s!");
      }
    }
    delay(30);
  }

  if (!countdownDone) {
    Serial.println("[RESET] Button released early - cancelled.");
    if (cfgLang == "sl") showResetOledLines("Preklicano", "Nadaljujem", "zagon...", "", "");
    else if (cfgLang == "de") showResetOledLines("Abgebrochen", "Starte", "weiter...", "", "");
    else if (cfgLang == "hr") showResetOledLines("Otkazano", "Nastavljam", "pokretanje...", "", "");
    else showResetOledLines("Cancelled", "Resuming", "boot...", "", "");
    delay(700);
    return;
  }

  Serial.println("[RESET] Countdown finished - waiting for button release.");
  if (cfgOledMode == "72x40") {
    if (cfgLang == "sl") showResetOledLines("SPUSTI GUMB", "ZDAJ!", "Za reset in", "ciscenje", "pomnilnika");
    else if (cfgLang == "de") showResetOledLines("LOSLASSEN", "JETZT!", "Fuer Reset", "& Speicher", "loeschen");
    else if (cfgLang == "hr") showResetOledLines("PUSTI TIPKU", "SADA!", "Za reset i", "brisanje", "memorije");
    else showResetOledLines("RELEASE BTN", "NOW!", "To reset", "& wipe", "memory");
  } else {
    if (cfgLang == "sl") showResetOledLines("ODSTEVANJE KONCANO!", ">>> SPUSTI GUMB <<<", "Ob spustu sledi:", "Ponastavitev in", "ciscenje pomnilnika");
    else if (cfgLang == "de") showResetOledLines("COUNTDOWN FERTIG!", ">>> LOSLASSEN <<<", "Danach folgt:", "Werksreset und", "Speicher loeschen");
    else if (cfgLang == "hr") showResetOledLines("ODBROJAVANJE GOTOVO!", ">>> PUSTI TIPKU <<<", "Pri pustanju:", "Resetiranje i", "brisanje memorije");
    else showResetOledLines("COUNTDOWN DONE!", ">>> RELEASE BTN <<<", "On release:", "Factory reset &", "memory wipe");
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
      rec.isRinging = false;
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

void sendSerialStateEvent();
void sendSerialCallsChanged(const String& dateStr);

String digitsOnly(const String& s) {
  String d = "";
  for (size_t i = 0; i < s.length(); i++) {
    char c = s[i];
    if (c >= '0' && c <= '9') d += c;
  }
  return d;
}

bool phoneNumbersMatch(const String& a, const String& b) {
  String da = digitsOnly(a);
  String db = digitsOnly(b);
  if (!da.length() || !db.length()) return a == b;
  if (da == db) return true;
  if (da.length() >= 7 && db.length() >= 7) {
    return da.endsWith(db) || db.endsWith(da);
  }
  return false;
}

void upsertCallFromJson(const String& json) {
  String id = extractJsonStr(json, "id");
  String num = extractJsonStr(json, "num");
  String name = extractJsonStr(json, "name");
  String type = extractJsonStr(json, "type");
  String state = extractJsonStr(json, "state");
  state.trim(); state.toLowerCase();
  bool isRingPkt = extractJsonBool(json, "ringing", false) || (state == "ringing");
  long long ts = extractJsonLong(json, "ts", 0);
  int dur = (int)extractJsonLong(json, "dur", 0);
  if (!num.length()) return;
  if (ts <= 0) ts = (long long)time(nullptr);
  if (!name.length()) name = getEspText("unknown_caller");

  if (isRingPkt) {
    g_ringing = true;
    g_callActive = false;
    g_ringNum = num;
    g_ringName = name;
    g_ringTs = ts;
    g_ringId = id.length() ? id : ("ring_" + num);
    lastCallerBanner = num;
    sendSerialStateEvent();
    sendSerialCallsChanged(currentDateStr());
    return;
  }

  if (!id.length()) id = String(ts) + "_" + num;
  if (!type.length()) type = "incoming";

  if (g_ringing && (!g_ringNum.length() || phoneNumbersMatch(g_ringNum, num))) {
    g_ringing = false;
    g_ringNum = "";
    g_ringName = "";
    g_ringTs = 0;
    g_ringId = "";
  }

  String dateStr = (ts > 1700000000) ? formatEpochDate(ts) : currentDateStr();
  String dtStr = (ts > 1700000000) ? formatEpochDateTime(ts) : currentDateTimeStr();

  loadCallsForDate(dateStr);
  int replaceIdx = -1;
  for (size_t i = 0; i < g_calls.size(); i++) {
    if (g_calls[i].id == id) return;
    if (g_calls[i].id.startsWith("ring_") && phoneNumbersMatch(g_calls[i].number, num)) {
      replaceIdx = (int)i;
    }
  }

  CallRecord rec;
  rec.id = id;
  rec.timestamp = ts;
  rec.datetime = dtStr;
  rec.number = num;
  rec.name = name;
  rec.type = type;
  rec.duration = dur;
  rec.isRinging = false;
  if (cfgAutoDoneEnabled && dur > cfgAutoDoneSec) {
    rec.calledBack = true;
    rec.calledBackAt = getEspText("auto_prefix") + " (>" + String(cfgAutoDoneSec) + "s)";
  } else {
    rec.calledBack = false;
    rec.calledBackAt = "";
  }
  if (replaceIdx >= 0) {
    g_calls[replaceIdx] = rec;
  } else {
    g_calls.push_back(rec);
  }
  saveCallsForDate(dateStr);
  lastCallerBanner = num;
  sendSerialStateEvent();
  sendSerialCallsChanged(dateStr);
  Serial.printf("[DB] Shranjen klic %s (%s) v %s\n", num.c_str(), type.c_str(), dateStr.c_str());
}

bool toggleCallBackStatus(const String& dateStr, const String& id, bool done) {
  if (g_ringing && id == g_ringId) {
    g_ringing = false;
    g_ringNum = "";
    g_ringName = "";
    g_ringTs = 0;
    g_ringId = "";
    sendSerialStateEvent();
    sendSerialCallsChanged(dateStr);
    return true;
  }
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
  bool saved = found && saveCallsForDate(dateStr);
  if (saved) sendSerialCallsChanged(dateStr);
  return saved;
}

String buildCallsJsonForDate(const String& dateStr) {
  loadCallsForDate(dateStr);
  String out = "[";
  bool first = true;
  bool ringMatchedExisting = false;
  for (size_t i = 0; i < g_calls.size(); i++) {
    const CallRecord& r = g_calls[i];
    bool rowRinging = r.isRinging || (g_ringing && phoneNumbersMatch(g_ringNum, r.number) && dateStr == currentDateStr() && !r.calledBack && (long long)llabs(r.timestamp - g_ringTs) < 90);
    if (rowRinging) ringMatchedExisting = true;
    if (!first) out += ",";
    first = false;
    out += "{\"id\":\"" + jsonEscape(r.id) + "\",\"timestamp\":" + String((long long)r.timestamp) +
           ",\"datetime\":\"" + jsonEscape(r.datetime) + "\",\"number\":\"" + jsonEscape(r.number) +
           "\",\"name\":\"" + jsonEscape(r.name) + "\",\"type\":\"" + jsonEscape(r.type) +
           "\",\"duration\":" + String(r.duration) + ",\"calledBack\":" + (r.calledBack ? "true" : "false") +
           ",\"calledBackAt\":\"" + jsonEscape(r.calledBackAt) +
           "\",\"isRinging\":" + (rowRinging ? "true" : "false") + "}";
  }
  if (!ringMatchedExisting && g_ringing && g_ringNum.length() && dateStr == currentDateStr()) {
    long long rts = (g_ringTs > 1700000000) ? g_ringTs : (long long)time(nullptr);
    String rdt = (rts > 1700000000) ? formatEpochDateTime(rts) : currentDateTimeStr();
    String rid = g_ringId.length() ? g_ringId : ("ring_" + g_ringNum);
    String rname = g_ringName.length() ? g_ringName : getEspText("unknown_caller");
    if (!first) out += ",";
    out += "{\"id\":\"" + jsonEscape(rid) + "\",\"timestamp\":" + String(rts) +
           ",\"datetime\":\"" + jsonEscape(rdt) + "\",\"number\":\"" + jsonEscape(g_ringNum) +
           "\",\"name\":\"" + jsonEscape(rname) + "\",\"type\":\"incoming\",\"duration\":0" +
           ",\"calledBack\":false,\"calledBackAt\":\"\",\"isRinging\":true}";
  }
  out += "]";
  return out;
}

String buildCsvForDate(const String& dateStr) {
  loadCallsForDate(dateStr);
  String d = cfgCsvDelim;
  String csv = "\xEF\xBB\xBF";
  csv += getEspText("csv_header");
  if (d != ";") csv.replace(";", d);
  csv += "\r\n";
  for (size_t i = 0; i < g_calls.size(); i++) {
    const CallRecord& r = g_calls[i];
    String v = (r.type == "missed") ? getEspText("type_missed") : (r.type == "outgoing" ? getEspText("type_outgoing") : getEspText("type_incoming"));
    csv += r.id + d + r.datetime + d + r.number + d + r.name + d + v + d + String(r.duration) + d + (r.calledBack ? getEspText("yes") : getEspText("no")) + d + r.calledBackAt + "\r\n";
  }
  return csv;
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
void handleUsbSerial();

bool isUsbSerialHealthy() {
  return lastUsbSerialActivityMs > 0 && (millis() - lastUsbSerialActivityMs < 35000UL);
}

void applyWifiPowerPolicy() {
  WiFi.setSleep(!cfgNoSleep);
  if (WiFi.getMode() != WIFI_MODE_NULL) {
    esp_wifi_set_ps(cfgNoSleep ? WIFI_PS_NONE : WIFI_PS_MIN_MODEM);
  }
}

void writeLedHardware(bool on) {
  if (cfgLedPin < 0 || cfgLedPin > 21) {
    if (configuredLedHardwarePin >= 0) {
      digitalWrite(configuredLedHardwarePin, cfgLedActiveLow ? HIGH : LOW);
      configuredLedHardwarePin = -1;
      ledHardwareIsOn = false;
    }
    return;
  }
  if (oledReady && cfgOledMode != "off" && (cfgLedPin == cfgOledSda || cfgLedPin == cfgOledScl)) {
    return;
  }
  if (configuredLedHardwarePin != cfgLedPin) {
    if (configuredLedHardwarePin >= 0) {
      digitalWrite(configuredLedHardwarePin, cfgLedActiveLow ? HIGH : LOW);
    }
    pinMode(cfgLedPin, OUTPUT);
    configuredLedHardwarePin = cfgLedPin;
  }
  int lvl = on ? (cfgLedActiveLow ? LOW : HIGH) : (cfgLedActiveLow ? HIGH : LOW);
  digitalWrite(cfgLedPin, lvl);
  ledHardwareIsOn = on;
}

void updateStatusLed() {
  if (cfgLedPin < 0 || cfgLedPin > 21) {
    writeLedHardware(false);
    return;
  }
  unsigned long now = millis();
  if (wifiConnectingNow || wifiScanningNow) {
    if (now - lastLedFastToggleMs >= 120UL) {
      lastLedFastToggleMs = now;
      ledFastPhase = !ledFastPhase;
      writeLedHardware(ledFastPhase);
    }
    return;
  }
  bool usbOk = isUsbSerialHealthy();
  bool wifiHealthy = (!cfgWifiSsid.length()) || (!apMode && WiFi.status() == WL_CONNECTED) || usbOk;
  bool allHealthy = bleClientConnected && wifiHealthy;
  if (!allHealthy) {
    writeLedHardware(true);
    return;
  }
  unsigned long periodMs = (unsigned long)constrain(cfgLedHeartbeatSec, 1, 120) * 1000UL;
  if (lastLedHeartbeatMs == 0 || (now - lastLedHeartbeatMs >= periodMs)) {
    lastLedHeartbeatMs = now;
  }
  bool pulseOn = (now - lastLedHeartbeatMs) < 80UL;
  writeLedHardware(pulseOn);
}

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
    setEspStatusBanner(getOledText("www_conn"), server.client().remoteIP().toString(), true);
  }
}

void updateOledDisplay() {
  if (!oledReady || cfgOledMode == "off") return;
  refreshTodayStatsCache(false);

  bool wifiOk = (!apMode && WiFi.status() == WL_CONNECTED);
  bool usbOk = isUsbSerialHealthy();
  String ip = apMode ? WiFi.softAPIP().toString() : (wifiOk ? WiFi.localIP().toString() : "0.0.0.0");
  String dns = cfgHostname + ".local";
  String wifiName = apMode ? getOledText("setup_ap") : (wifiOk ? WiFi.SSID() : (cfgWifiSsid.length() ? ("!" + cfgWifiSsid) : getOledText("wifi_not_set")));
  String linksCompact = String(bleClientConnected ? "B+" : "B-") +
                        (wifiOk ? " W+" : (apMode ? " AP" : " W-")) +
                        (usbOk ? " U+" : (isWebClientRecent() ? " H+" : "")) +
                        (cfgSmsFwdEnabled ? " S+" : "");

  oledClear();
  if (cfgOledMode == "72x40") {
    if (!hasClientConnected) {
      if (oledPageIdx % 2 == 0) {
        oledDrawTextLine(0, 0, "KlicLink " + currentTimeShort());
        oledDrawTextLine(1, 0, getOledText("ble_wait"));
        oledDrawTextLine(2, 0, apMode ? getOledText("setup_ap") : wifiName.substring(0, 12));
        oledDrawTextLine(3, 0, ip.substring(0, 12));
        oledDrawTextLine(4, 0, dns.substring(0, 12));
      } else {
        oledDrawTextLine(0, 0, getOledText("connect_hdr"));
        oledDrawTextLine(1, 0, "B:" + cfgDeviceName.substring(0, 10));
        oledDrawTextLine(2, 0, apMode ? "WiFi:KlicLnk" : (wifiOk ? ("RSSI:" + String(WiFi.RSSI())) : getOledText("set_in_app")));
        oledDrawTextLine(3, 0, dns.substring(0, 12));
        oledDrawTextLine(4, 0, "C:" + String(cachedPending) + " OK:" + String(cachedDone));
      }
    } else {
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
      oledDrawTextLine(1, 0, getOledText("first_wait"));
      oledDrawTextLine(2, 0, "BLE: " + cfgDeviceName.substring(0, 16));
      oledDrawTextLine(3, 0, apMode ? "WiFi: AP KlicLink-Setup" : ("WiFi: " + wifiName.substring(0, 15)));
      oledDrawTextLine(4, 0, "IP:  " + ip);
      oledDrawTextLine(5, 0, "DNS: " + dns);
      oledDrawTextLine(6, 0, getOledText("time_lbl") + currentDstLabel());
      oledDrawTextLine(7, 0, getOledText("calls") + " C:" + String(cachedPending) + " OK:" + String(cachedDone));
    } else {
      String activeHdr = String(bleClientConnected ? "BLE:OK " : "BLE:-- ") +
                         (wifiOk ? "WiFi:OK " : (apMode ? "AP:OK " : "WiFi:-- ")) +
                         currentTimeShort();
      oledDrawTextLine(0, 0, activeHdr);
      oledDrawTextLine(1, 0, apMode ? "WiFi: AP KlicLink-Setup" : (wifiOk ? ("W:" + wifiName.substring(0, 12) + " " + String(WiFi.RSSI()) + "dBm") : ("WiFi: " + wifiName.substring(0, 15))));
      oledDrawTextLine(2, 0, "IP:" + ip + (isWebClientRecent() ? " [WWW]" : ""));
      oledDrawTextLine(3, 0, "DNS: " + dns);
      oledDrawTextLine(4, 0, "C:" + String(cachedPending) + " OK:" + String(cachedDone) + (cfgSmsFwdEnabled ? " | SMS:ON" : " | SMS:--"));
      oledDrawTextLine(5, 0, getOledText("time_lbl") + currentDstLabel());
      oledDrawTextLine(6, 0, "STATUS: " + statusHeadline.substring(0, 13));
      oledDrawTextLine(7, 0, statusDetail.length() ? statusDetail.substring(0, 21) : (lastCallerBanner.length() ? (getOledText("last") + lastCallerBanner) : ""));
    }
  }
  oledFlush();
}

String buildBleStatusJson() {
  refreshTodayStatsCache(false);
  bool wifiOk = (!apMode && WiFi.status() == WL_CONNECTED);
  bool usbOk = isUsbSerialHealthy();
  String ip = apMode ? WiFi.softAPIP().toString() : (wifiOk ? WiFi.localIP().toString() : "0.0.0.0");
  String dns = cfgHostname + ".local";
  int rssi = wifiOk ? WiFi.RSSI() : 0;
  String stNote = statusHeadline + (statusDetail.length() ? (": " + statusDetail) : "");
  return "{\"ip\":\"" + ip + "\",\"dns\":\"" + jsonEscape(dns) +
         "\",\"ap\":" + (apMode ? "true" : "false") +
         ",\"wifiOk\":" + (wifiOk ? "true" : "false") +
         ",\"bleOk\":" + (bleClientConnected ? "true" : "false") +
         ",\"usbOk\":" + (usbOk ? "true" : "false") +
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
         ",\"lang\":\"" + jsonEscape(cfgLang) +
         "\",\"layout\":\"" + jsonEscape(cfgLayout) +
         "\",\"callActive\":" + (g_callActive ? "true" : "false") +
         ",\"ringing\":" + (g_ringing ? "true" : "false") +
         ",\"ringNum\":\"" + jsonEscape(g_ringNum) +
         "\",\"ringName\":\"" + jsonEscape(g_ringName) +
         "\",\"ledPin\":" + String(cfgLedPin) +
         ",\"ledActiveLow\":" + (cfgLedActiveLow ? "true" : "false") +
         ",\"ledHeartbeatSec\":" + String(cfgLedHeartbeatSec) +
         ",\"noSleep\":" + (cfgNoSleep ? "true" : "false") +
         ",\"msg\":\"" + jsonEscape(stNote) + "\"}";
}

String buildBleConfigJson() {
  bool wifiOk = (!apMode && WiFi.status() == WL_CONNECTED);
  bool usbOk = isUsbSerialHealthy();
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
         ",\"usbOk\":" + (usbOk ? "true" : "false") +
         ",\"rssi\":" + String(rssi) +
         ",\"up\":" + String(millis() / 1000UL) +
         ",\"t\":\"" + jsonEscape(currentTimeShort()) +
         "\",\"dst\":\"" + jsonEscape(currentDstLabel()) +
         "\",\"spiffs\":" + String(currentSpiffsUsedPct()) +
         ",\"dev\":\"" + jsonEscape(cfgDeviceName) +
         "\",\"host\":\"" + jsonEscape(cfgHostname) +
         "\",\"tz\":\"" + jsonEscape(cfgTzPosix) +
         "\",\"oled\":\"" + jsonEscape(cfgOledMode) +
         "\",\"lang\":\"" + jsonEscape(cfgLang) +
         "\",\"phoneLang\":\"" + jsonEscape(cfgPhoneLang) +
         "\",\"layout\":\"" + jsonEscape(cfgLayout) +
         "\",\"callActive\":" + (g_callActive ? "true" : "false") +
         ",\"ringing\":" + (g_ringing ? "true" : "false") +
         ",\"ringNum\":\"" + jsonEscape(g_ringNum) +
         "\",\"ringName\":\"" + jsonEscape(g_ringName) +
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
         ",\"ledPin\":" + String(cfgLedPin) +
         ",\"ledActiveLow\":" + (cfgLedActiveLow ? "true" : "false") +
         ",\"ledHeartbeatSec\":" + String(cfgLedHeartbeatSec) +
         ",\"noSleep\":" + (cfgNoSleep ? "true" : "false") +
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

String buildBleUiConfigJson(bool includePhoneLang = false) {
  String j = "{\"ev\":\"ui_cfg\",\"lang\":\"" + jsonEscape(cfgLang) +
             "\",\"layout\":\"" + jsonEscape(cfgLayout) + "\"";
  if (includePhoneLang) {
    j += ",\"phoneLang\":\"" + jsonEscape(cfgPhoneLang) + "\"";
  }
  j += "}";
  return j;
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
    setEspStatusBanner(getOledText("ble_conn"), cfgDeviceName, true);
    Serial.println("[BLE] Android connected");
  });
  server.onDisconnect([](BLEServer& s, const BLEConnInfo& conn, uint8_t reason) {
    bleClientConnected = false;
    setEspStatusBanner(getOledText("ble_disc"), getOledText("wait_phone"), false);
    Serial.printf("[BLE] Android disconnected (0x%02X)\n", reason);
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
  wifiConnectingNow = false;
  dnsServer.stop();
  WiFi.persistent(false);
  WiFi.softAPdisconnect(true);
  WiFi.mode(WIFI_STA);
  delay(100);
  WiFi.setAutoReconnect(false);
  WiFi.disconnect(false);
  applyWifiPowerPolicy();
  if (!hasClientConnected) {
    statusHeadline = cfgWifiSsid.length() ? getOledText("wifi_no_conn") : getOledText("wifi_not_set");
    statusDetail = cfgWifiSsid.length() ? cfgWifiSsid : getOledText("set_in_app");
  }
  Serial.println("[WiFi] Started in STA idle mode");
}

void startApMode() {
  apMode = true;
  wifiConnectingNow = false;
  WiFi.persistent(false);
  WiFi.disconnect(false);
  delay(120);
  WiFi.mode(WIFI_AP_STA);
  applyWifiPowerPolicy();
  WiFi.softAP("KlicLink-Setup");
  delay(200);
  dnsServer.start(53, "*", WiFi.softAPIP());
  if (!hasClientConnected) {
    statusHeadline = getOledText("ap_ready");
    statusDetail = WiFi.softAPIP().toString();
  }
  Serial.print("[WiFi] Setup AP zagnan na ");
  Serial.println(WiFi.softAPIP());
}

bool connectToSavedWifi() {
  cfgWifiSsid.trim();
  if (!cfgWifiSsid.length()) return false;
  apMode = false;
  wifiConnectingNow = true;
  updateStatusLed();
  dnsServer.stop();
  WiFi.persistent(false);
  WiFi.softAPdisconnect(true);
  WiFi.mode(WIFI_STA);
  delay(80);
  WiFi.disconnect(false, true);
  delay(100);
  applyWifiPowerPolicy();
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
    updateStatusLed();
    handleUsbSerial();
    delay(60);
    yield();
  }
  wifiConnectingNow = false;
  if (WiFi.status() == WL_CONNECTED) {
    Serial.print("[WiFi] Povezan! IP: ");
    Serial.println(WiFi.localIP());
    applyWifiPowerPolicy();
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
    updateStatusLed();
    return true;
  }
  Serial.printf("[WiFi] Povezava na '%s' ni uspela (status=%d)\n",
                cfgWifiSsid.c_str(), (int)WiFi.status());
  WiFi.disconnect(false);
  delay(120);
  updateStatusLed();
  return false;
}

int scanWifiSafe() {
  WiFi.scanDelete();
  wifiScanningNow = true;
  updateStatusLed();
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
  wifiScanningNow = false;
  applyWifiPowerPolicy();
  updateStatusLed();
  Serial.printf("[WiFi] Skeniranje najdelo %d omrezij\n", n);
  return n;
}

// ---------------- Spletni vmesnik HTML ----------------
const char INDEX_HTML[] PROGMEM = R"rawliteral(<!DOCTYPE html>
<html lang="en">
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
.nav{display:flex;gap:.55rem;flex-wrap:wrap;align-items:center}
.btn{background:var(--card2);color:var(--text);border:1px solid var(--border);padding:.55rem .9rem;border-radius:.7rem;cursor:pointer;font-weight:600;font-size:.93rem}
.btn.primary{background:var(--accent);color:#04121d;border-color:var(--accent)}.btn.danger{border-color:var(--err);color:var(--err)}
.toolbar{display:flex;flex-wrap:wrap;gap:.7rem;align-items:center;padding:.85rem 1.4rem;background:var(--card2);border-bottom:1px solid var(--border)}
input,select{background:var(--bg);color:var(--text);border:1px solid var(--border);padding:.55rem .7rem;border-radius:.55rem;font-size:.93rem}
.split{display:grid;grid-template-columns:1fr;gap:1.1rem;padding:1.1rem 1.4rem}
.split.layout-portrait{grid-template-columns:1fr}
.split.layout-landscape{grid-template-columns:1fr 1fr}
.split.layout-auto{grid-template-columns:1fr 1fr}
@media(max-width:960px){.split.layout-auto{grid-template-columns:1fr}}
.pane{background:var(--card);border:1px solid var(--border);border-radius:1rem;overflow:hidden;display:flex;flex-direction:column;min-height:360px}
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
.hang-btn{background:rgba(244,63,94,.22);color:var(--err);border:1px solid rgba(244,63,94,.55);border-radius:.5rem;padding:.24rem .55rem;font-size:.85rem;font-weight:700;cursor:pointer;margin-left:.5rem}
@keyframes ringPulse{0%,100%{transform:scale(1) rotate(0deg);box-shadow:0 0 0 0 rgba(244,63,94,.45)}25%{transform:scale(1.06) rotate(-8deg)}50%{transform:scale(1.08) rotate(8deg);box-shadow:0 0 0 6px rgba(244,63,94,0)}75%{transform:scale(1.06) rotate(-5deg)}}
.ring-badge{display:inline-flex;align-items:center;gap:4px;padding:.15rem .5rem;border-radius:999px;background:rgba(244,63,94,.22);color:var(--err);border:1px solid rgba(244,63,94,.45);font-size:.78rem;font-weight:700;margin-left:.45rem;animation:ringPulse 1s infinite}
tr.ring-row{background:rgba(244,63,94,.08)}
.clock-big{font-size:1.3rem;font-weight:700;color:var(--text)}
</style></head><body>
<header>
  <div><div class="brand"><span class="dot"></span><span id="devTitle">KlicLink ESP32-C3</span></div><div class="sub" id="netBanner">DNS: kliclink.local</div></div>
  <div class="nav">
    <button class="btn primary" data-i18n="nav_board" onclick="showTab('board',this)">Call Log</button>
    <button class="btn" data-i18n="nav_sms" onclick="showTab('sms',this)">SMS Forwarding</button>
    <button class="btn" data-i18n="nav_logs" onclick="showTab('logs',this)">CSV Logs</button>
    <button class="btn" data-i18n="nav_wifi" onclick="showTab('wifi',this)">WiFi</button>
    <button class="btn" data-i18n="nav_settings" onclick="showTab('settings',this)">Settings &amp; Backup</button>
    <select id="hdrLang" onchange="changeEspLang(this.value)" title="ESP32 Language" style="padding:.48rem .6rem">
      <option value="en">EN</option><option value="sl">SL</option><option value="de">DE</option><option value="hr">HR</option>
    </select>
  </div>
</header>
<div id="tab-board" class="section active" style="max-width:none;padding:0">
  <div class="toolbar">
    <label><span data-i18n="lbl_date">Date:</span> <input type="date" id="datePick" onchange="loadCalls()"></label>
    <input type="text" id="searchBox" data-i18n-ph="ph_search" placeholder="Search number or name..." oninput="renderTables()" style="min-width:190px">
    <select id="barLayout" onchange="changeLayout(this.value)" title="Layout">
      <option value="portrait" data-i18n="opt_portrait">Top / Bottom</option>
      <option value="landscape" data-i18n="opt_landscape">Side by side</option>
      <option value="auto" data-i18n="opt_auto">Auto</option>
    </select>
    <button class="btn primary" data-i18n="btn_export" onclick="exportCsv()">Export CSV (Excel)</button>
    <button class="btn" data-i18n="btn_refresh" onclick="loadCalls()">Refresh</button>
    <button type="button" class="btn danger" id="hangBarBtn" data-i18n="btn_hangup_bar" onclick="hangupCall(event)" style="display:none">✕ Hang up</button>
    <div style="margin-left:auto;display:flex;align-items:center;gap:1rem;flex-wrap:wrap">
      <span id="statusInfo" style="color:var(--muted);font-size:.9rem"></span>
      <span id="liveClock" class="mono clock-big">--:--:--</span>
    </div>
  </div>
  <div id="callsSplit" class="split layout-portrait">
    <div class="pane"><div class="pane-head"><div class="pane-title"><span data-i18n="pane_todo">To call</span> <span id="todoCount" class="badge todo">0</span></div></div>
      <div class="table-wrap"><table><thead><tr><th></th><th data-i18n="th_number">Number</th><th data-i18n="th_caller">Caller</th><th data-i18n="th_type">Type</th><th data-i18n="th_time">Time</th><th data-i18n="th_dur">Duration</th></tr></thead><tbody id="todoBody"></tbody></table></div></div>
    <div class="pane"><div class="pane-head"><div class="pane-title"><span data-i18n="pane_done">Done (gray)</span> <span id="doneCount" class="badge done">0</span></div></div>
      <div class="table-wrap"><table><thead><tr><th></th><th data-i18n="th_number">Number</th><th data-i18n="th_caller">Caller</th><th data-i18n="th_type">Type</th><th data-i18n="th_time">Time</th><th data-i18n="th_called_at">Called back at</th></tr></thead><tbody id="doneBody"></tbody></table></div></div>
  </div>
</div>
<div id="tab-sms" class="section">
  <div class="card"><h3 data-i18n="sms_title">Automatic SMS Forwarding (Phone ↔ ESP32-C3)</h3>
    <p class="sub" style="margin-top:0" data-i18n="sms_desc">When enabled and the phone receives an SMS, KlicLink automatically forwards it to the target number. Changes saved here are immediately pushed to the phone via BLE.</p>
    <div class="grid2">
      <div><label style="display:flex;align-items:center;gap:8px;cursor:pointer"><input type="checkbox" id="smsEnabled" class="cb"> <strong data-i18n="sms_enable">Enable SMS forwarding</strong></label></div>
      <div><label style="display:flex;align-items:center;gap:8px;cursor:pointer"><input type="checkbox" id="smsIncludeSender" class="cb" checked> <span data-i18n="sms_inc_sender">Include sender in SMS text</span></label></div>
      <div><label><span data-i18n="sms_target">Target phone number</span><br><input id="smsTargetNum" placeholder="+38641123456" style="width:100%" class="mono"></label></div>
      <div><label><span data-i18n="sms_filter">Keyword or number filter (optional, comma-separated)</span><br><input id="smsFilter" data-i18n-ph="ph_sms_filter" placeholder="e.g. code, invoice, +38640" style="width:100%"></label></div>
    </div>
    <div style="margin-top:1rem;display:flex;align-items:center;gap:.7rem;flex-wrap:wrap">
      <button class="btn primary" data-i18n="sms_save" onclick="saveSmsSettings()">Save &amp; push to phone</button>
      <button class="btn" data-i18n="sms_test" onclick="sendTestSms()">Send test SMS</button>
      <span id="smsMsg" style="color:var(--ok)"></span>
    </div>
  </div>
  <div class="card">
    <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:.7rem">
      <h3 style="margin:0" data-i18n="sms_logs_title">Recent forwarded SMS</h3>
      <button class="btn" data-i18n="btn_refresh" onclick="loadSmsLogs()">Refresh</button>
    </div>
    <div class="table-wrap"><table><thead><tr><th data-i18n="th_time">Time</th><th data-i18n="th_sender">Sender</th><th data-i18n="th_target">Target</th><th data-i18n="th_msg">Message</th><th data-i18n="th_status">Status</th></tr></thead><tbody id="smsLogBody"></tbody></table></div>
  </div>
</div>
<div id="tab-logs" class="section">
  <div class="card"><h3 data-i18n="logs_title">Daily CSV files on ESP32-C3</h3><div id="logsList"></div></div>
  <div id="logPreviewCard" class="card" style="display:none">
    <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:.75rem;flex-wrap:wrap;gap:.5rem">
      <h3 style="margin:0" id="logPreviewTitle" data-i18n="log_preview">Log preview</h3>
      <button class="btn" data-i18n="btn_close_preview" onclick="document.getElementById('logPreviewCard').style.display='none'">Close preview</button>
    </div>
    <div class="table-wrap"><table><thead><tr><th data-i18n="th_time">Time</th><th data-i18n="th_number">Number</th><th data-i18n="th_caller">Caller</th><th data-i18n="th_type">Type</th><th data-i18n="th_dur">Duration</th><th data-i18n="th_status">Status</th></tr></thead><tbody id="logPreviewBody"></tbody></table></div>
  </div>
</div>
<div id="tab-wifi" class="section"><div class="card">
  <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:.85rem"><h3 style="margin:0" data-i18n="wifi_title">Automatic WiFi Scan</h3><button class="btn primary" data-i18n="btn_scan" onclick="scanWifi()">Scan</button></div>
  <div id="wifiList"></div>
  <div class="grid2" style="margin-top:.85rem"><div><label>SSID<br><input id="wifiSsid" style="width:100%"></label></div><div><label><span data-i18n="wifi_pass">Password</span><br><input id="wifiPass" type="password" style="width:100%"></label></div></div>
  <div style="margin-top:.85rem"><button class="btn primary" data-i18n="btn_save_connect" onclick="saveWifi()">Save &amp; connect</button><span id="wifiMsg" style="margin-left:.7rem;color:var(--accent)"></span></div>
</div></div>
<div id="tab-settings" class="section">
  <div class="card"><h3 data-i18n="cfg_lang_card">Language &amp; Data View</h3>
    <div class="grid2">
      <div><label><span data-i18n="cfg_esp_lang">ESP32 Web UI &amp; OLED language</span><br>
        <select id="cfgLang" onchange="changeEspLang(this.value)" style="width:100%">
          <option value="en">English</option><option value="sl">Slovenščina</option><option value="de">Deutsch</option><option value="hr">Hrvatski</option>
        </select></label></div>
      <div><label><span data-i18n="cfg_phone_lang">Phone App language (BLE sync)</span><br>
        <select id="cfgPhoneLang" onchange="changePhoneLang(this.value)" style="width:100%">
          <option value="en">English</option><option value="sl">Slovenščina</option><option value="de">Deutsch</option><option value="hr">Hrvatski</option>
        </select></label></div>
      <div><label><span data-i18n="cfg_layout">Call list layout (ESP32 &amp; Phone)</span><br>
        <select id="cfgLayout" onchange="changeLayout(this.value)" style="width:100%">
          <option value="portrait" data-i18n="opt_portrait_full">Portrait (Active top / Done bottom)</option>
          <option value="landscape" data-i18n="opt_landscape_full">Landscape (Side by side)</option>
          <option value="auto" data-i18n="opt_auto_full">Auto (by screen width)</option>
        </select></label></div>
      <div style="display:flex;align-items:flex-end;gap:8px;flex-wrap:wrap">
        <button type="button" class="btn primary" data-i18n="btn_apply_both" onclick="applyBothLang()">Apply ESP32 language to both</button>
        <span id="uiSyncMsg" style="color:var(--ok);font-size:.9rem"></span>
      </div>
    </div>
  </div>
  <div class="card"><h3 data-i18n="cfg_title">Device, Interface, Timezone (DST) &amp; Auto-Done</h3>
    <div class="grid2">
      <div><label><span data-i18n="cfg_ble_name">BLE Device Name</span><br><input id="cfgName" style="width:100%"></label></div>
      <div><label><span data-i18n="cfg_dns_host">DNS Hostname (.local)</span><br><input id="cfgHost" style="width:100%"></label></div>
      <div><label><span data-i18n="cfg_tz">Timezone (auto DST)</span><br><select id="cfgTzPreset" onchange="if(this.value)document.getElementById('cfgTz').value=this.value" style="width:100%">
        <option value="CET-1CEST,M3.5.0,M10.5.0/3" data-i18n="tz_cet">Central Europe (CET/CEST DST)</option>
        <option value="GMT0BST,M3.5.0/1,M10.5.0" data-i18n="tz_uk">United Kingdom (GMT/BST DST)</option>
        <option value="EET-2EEST,M3.5.0/3,M10.5.0/4" data-i18n="tz_eet">Eastern Europe (EET/EEST DST)</option>
        <option value="UTC0" data-i18n="tz_utc">UTC (no DST)</option>
        <option value="" data-i18n="tz_custom">Custom (below)</option>
      </select></label></div>
      <div><label><span data-i18n="cfg_tz_rule">POSIX TZ rule</span><br><input id="cfgTz" style="width:100%" class="mono"></label></div>
      <div><label><span data-i18n="cfg_oled">Small OLED display on C3</span><br><select id="cfgOled" style="width:100%"><option value="72x40">0.42" OLED (72x40 C3 mini)</option><option value="128x64">0.96" OLED (128x64)</option><option value="off" data-i18n="opt_off">Disabled</option></select></label></div>
      <div><label><span data-i18n="cfg_pins">OLED I2C Pins (SDA / SCL)</span><br><div style="display:flex;gap:8px"><input id="cfgSda" type="number" style="width:50%"><input id="cfgScl" type="number" style="width:50%"></div></label></div>
      <div><label><span data-i18n="cfg_theme">UI Theme</span><br><select id="cfgTheme" style="width:100%"><option value="dark" data-i18n="opt_dark">Dark</option><option value="light" data-i18n="opt_light">Light</option></select></label></div>
      <div><label><span data-i18n="cfg_accent">Accent Color</span><br><select id="cfgAccent" style="width:100%"><option value="#22d3ee">Cyan</option><option value="#10b981">Emerald</option><option value="#f59e0b">Amber</option><option value="#6366f1">Indigo</option></select></label></div>
      <div><label><span data-i18n="cfg_font">Global UI Font Size:</span> <strong id="cfgFontLbl">100%</strong><br>
        <div style="display:flex;gap:6px;align-items:center;margin-top:4px">
          <button type="button" class="btn" onclick="stepFontScale(-10)">A-</button>
          <input id="cfgFontScale" type="range" min="75" max="150" step="5" value="100" oninput="previewFontScale(this.value)" style="flex:1">
          <button type="button" class="btn" onclick="stepFontScale(10)">A+</button>
        </div>
      </label></div>
      <div><label><span data-i18n="cfg_delim">CSV Delimiter</span><br><select id="cfgDelim" style="width:100%"><option value=";" data-i18n="opt_semi">Semicolon (;)</option><option value="," data-i18n="opt_comma">Comma (,)</option></select></label></div>
      <div><label style="display:flex;align-items:center;gap:8px;cursor:pointer;margin-top:6px"><input type="checkbox" id="cfgAutoDoneEn" class="cb" checked> <strong data-i18n="cfg_autodone">Auto-mark done when duration exceeds:</strong></label>
        <div style="display:flex;gap:8px;align-items:center;margin-top:6px">
          <input id="cfgAutoDoneRange" type="range" min="1" max="300" value="120" oninput="syncAutoDoneInput(this.value)" style="flex:1">
          <input id="cfgAutoDoneSec" type="number" min="1" max="300" value="120" oninput="syncAutoDoneInput(this.value)" style="width:82px" class="mono">
          <span id="cfgAutoDoneLbl" class="sub">2m 00s</span>
        </div>
      </div>
      <div><label><span data-i18n="cfg_rst_prompt">Boot reset: wait for button (s)</span><br><input id="cfgRstPrompt" type="number" min="0" max="30" style="width:100%"></label></div>
      <div><label><span data-i18n="cfg_rst_hold">Boot reset: hold button (s)</span><br><input id="cfgRstHold" type="number" min="1" max="30" style="width:100%"></label></div>
      <div><label><span data-i18n="cfg_rst_pin">Reset button GPIO pin (default 9 = BOOT)</span><br><input id="cfgRstPin" type="number" min="0" max="21" style="width:100%"></label></div>
      <div><label style="display:flex;align-items:center;gap:8px;cursor:pointer;margin-top:18px"><input type="checkbox" id="cfgNoSleep" class="cb" checked> <strong data-i18n="cfg_no_sleep">Keep Wi-Fi &amp; ESP32 always awake (No sleep)</strong></label></div>
      <div><label><span data-i18n="cfg_led_pin">Blue LED GPIO pin (8 = SuperMini, -1 = Off)</span><br><input id="cfgLedPin" type="number" min="-1" max="21" value="8" style="width:100%"></label></div>
      <div><label><span data-i18n="cfg_led_hb">Status LED heartbeat interval (1–120 s)</span><br><input id="cfgLedHeartbeat" type="number" min="1" max="120" value="15" style="width:100%"></label></div>
      <div><label style="display:flex;align-items:center;gap:8px;cursor:pointer;margin-top:18px"><input type="checkbox" id="cfgLedActiveLow" class="cb" checked> <span data-i18n="cfg_led_active_low">LED Active-LOW (SuperMini onboard blue LED)</span></label></div>
    </div>
    <p class="sub" style="margin-top:10px" data-i18n="cfg_rst_desc">On ESP32 reboot, the screen shows a press prompt for the configured seconds (default 3s). Holding the button counts down (default 5s), then clears settings and storage on release.</p>
    <div style="margin-top:14px"><button class="btn primary" data-i18n="btn_save_cfg" onclick="saveSettings()">Save settings</button><span id="cfgMsg" style="margin-left:10px;color:var(--ok)"></span></div>
  </div>
  <div class="card"><h3 data-i18n="bk_title">Backup, Restore &amp; Factory Reset</h3>
    <div style="display:flex;gap:10px;flex-wrap:wrap;align-items:center">
      <a class="btn primary" data-i18n="bk_download" href="/api/backup" download="kliclink_backup.json" style="text-decoration:none">Download Backup (.json)</a>
      <input type="file" id="restoreFile" accept=".json"><button class="btn" data-i18n="bk_restore" onclick="restoreBackup()">Restore</button>
      <button class="btn danger" data-i18n="bk_reset" onclick="factoryReset()">Reset everything &amp; wipe memory</button>
    </div>
  </div>
</div>
<script>
const I18N={
en:{
  nav_board:'Call Log',nav_sms:'SMS Forwarding',nav_logs:'CSV Logs',nav_wifi:'WiFi',nav_settings:'Settings & Backup',
  lbl_date:'Date:',ph_search:'Search number or name...',btn_export:'Export CSV (Excel)',btn_refresh:'Refresh',btn_hangup_bar:'✕ Hang up',
  opt_portrait:'Top / Bottom',opt_landscape:'Side by side',opt_auto:'Auto',
  opt_portrait_full:'Portrait (Active top / Done bottom)',opt_landscape_full:'Landscape (Side by side)',opt_auto_full:'Auto (by screen width)',
  pane_todo:'To call',pane_done:'Done (gray)',th_number:'Number',th_caller:'Caller',th_type:'Type',th_time:'Time',th_dur:'Duration',th_called_at:'Called back at',
  th_sender:'Sender',th_target:'Target',th_msg:'Message',th_status:'Status',
  type_missed:'Missed',type_outgoing:'Outgoing',type_incoming:'Incoming',type_ringing:'Ringing',
  btn_call:'📞 Call',btn_hangup:'✕ Hang up',
  empty_todo:'No pending calls.',empty_done:'No completed calls.',empty_logs:'No logs.',empty_log_day:'No records for this day.',empty_sms:'No forwarded SMS yet.',
  sms_title:'Automatic SMS Forwarding (Phone ↔ ESP32-C3)',sms_desc:'When enabled and the phone receives an SMS, KlicLink automatically forwards it to the target number. Changes saved here are pushed to the phone via BLE.',
  sms_enable:'Enable SMS forwarding',sms_inc_sender:'Include sender in SMS text',sms_target:'Target phone number',sms_filter:'Keyword or number filter (optional, comma-separated)',ph_sms_filter:'e.g. code, invoice, +38640',
  sms_save:'Save & push to phone',sms_test:'Send test SMS',sms_logs_title:'Recent forwarded SMS',
  sms_err_num:'Enter target phone number!',sms_saved:'Saved & pushed to phone!',sms_err_test:'Enter target number for test SMS first!',sms_sending_test:'Sending test SMS via phone...',sms_sent_test:'Test SMS sent to phone.',
  sms_ok:'Sent',sms_fail:'Failed',
  logs_title:'Daily CSV files on ESP32-C3',log_preview:'Log preview',btn_close_preview:'Close preview',btn_preview:'Preview',btn_delete:'Delete',
  status_done:'Done',status_wait:'Pending',confirm_del_log:'Delete log ',
  wifi_title:'Automatic WiFi Scan',btn_scan:'Scan',wifi_pass:'Password',btn_save_connect:'Save & connect',scanning:'Scanning...',saved:'Saved!',
  cfg_lang_card:'Language & Data View',cfg_esp_lang:'ESP32 Web UI & OLED language',cfg_phone_lang:'Phone App language (BLE sync)',cfg_layout:'Call list layout (ESP32 & Phone)',btn_apply_both:'Apply ESP32 language to both',
  cfg_title:'Device, Interface, Timezone (DST) & Auto-Done',cfg_ble_name:'BLE Device Name',cfg_dns_host:'DNS Hostname (.local)',cfg_tz:'Timezone (auto DST)',cfg_tz_rule:'POSIX TZ rule',
  tz_cet:'Central Europe (CET/CEST DST)',tz_uk:'United Kingdom (GMT/BST DST)',tz_eet:'Eastern Europe (EET/EEST DST)',tz_utc:'UTC (no DST)',tz_custom:'Custom (below)',
  cfg_oled:'Small OLED display on C3',opt_off:'Disabled',cfg_pins:'OLED I2C Pins (SDA / SCL)',cfg_theme:'UI Theme',opt_dark:'Dark',opt_light:'Light',cfg_accent:'Accent Color',
  cfg_font:'Global UI Font Size:',cfg_delim:'CSV Delimiter',opt_semi:'Semicolon (;)',opt_comma:'Comma (,)',cfg_autodone:'Auto-mark done when duration exceeds:',
  cfg_rst_prompt:'Boot reset: wait for button (s)',cfg_rst_hold:'Boot reset: hold button (s)',cfg_rst_pin:'Reset button GPIO pin (default 9 = BOOT)',
  cfg_no_sleep:'Keep Wi-Fi & ESP32 always awake (No sleep)',cfg_led_pin:'Blue LED GPIO pin (8 = SuperMini, -1 = Off)',cfg_led_hb:'Status LED heartbeat interval (1–120 s)',cfg_led_active_low:'LED Active-LOW (SuperMini onboard blue LED)',
  cfg_rst_desc:'On ESP32 reboot, the screen prompts to press for the configured seconds (default 3s). Holding counts down (default 5s), then clears settings and memory on release.',
  btn_save_cfg:'Save settings',bk_title:'Backup, Restore & Factory Reset',bk_download:'Download Backup (.json)',bk_restore:'Restore',bk_reset:'Reset everything & wipe memory',
  dial_sending:'Sending call to phone: ',dial_sent:'Calling on phone: ',dial_no_ble:'Phone is not connected via BLE',dial_try_tel:'Try local calling (tel:)?',
  hang_sending:'Hanging up call on phone...',hang_sent:'Call ended.',err_conn:'ESP32 connection error',
  reset_c1:'Confirm 1/2: Really erase all settings, WiFi credentials and CSV logs on ESP32-C3?',
  reset_c2:'Final warning 2/2: All data in ESP32 memory will be PERMANENTLY erased. Continue?',
  reset_done:'ESP32-C3 is resetting and will reboot.',calls_word:'calls',ui_synced:'Updated!'
},
sl:{
  nav_board:'Pregled klicev',nav_sms:'SMS Posredovanje',nav_logs:'CSV Logi',nav_wifi:'WiFi povezava',nav_settings:'Nastavitve & Backup',
  lbl_date:'Datum:',ph_search:'Išči številko ali ime...',btn_export:'Izvozi CSV (Excel)',btn_refresh:'Osveži',btn_hangup_bar:'✕ Prekini klic',
  opt_portrait:'Zgoraj / Spodaj',opt_landscape:'Vzporedno (2 stolpca)',opt_auto:'Samodejno',
  opt_portrait_full:'Pokončno (Aktivni zgoraj / Opravljeno spodaj)',opt_landscape_full:'Ležeče (Vzporedno 2 stolpca)',opt_auto_full:'Samodejno (glede na širino)',
  pane_todo:'Še potrebno poklicati',pane_done:'Opravljeno (sivo)',th_number:'Številka',th_caller:'Klicatelj',th_type:'Vrsta',th_time:'Čas',th_dur:'Trajanje',th_called_at:'Poklicano ob',
  th_sender:'Pošiljatelj',th_target:'Ciljna št.',th_msg:'Sporočilo',th_status:'Status',
  type_missed:'Zgrešen',type_outgoing:'Narejen',type_incoming:'Prejet',type_ringing:'Zvoni',
  btn_call:'📞 Pokliči',btn_hangup:'✕ Prekini',
  empty_todo:'Ni čakajočih klicev.',empty_done:'Ni označenih klicev.',empty_logs:'Ni logov.',empty_log_day:'Datoteka za ta dan je prazna.',empty_sms:'Še ni posredovanih SMS sporočil.',
  sms_title:'Samodejno posredovanje SMS sporočil (Telefon ↔ ESP32-C3)',sms_desc:'Ko je funkcija vklopljena in telefon prejme SMS, ga KlicLink samodejno posreduje na nastavljeno številko. Spremembe se takoj pošljejo na telefon preko BLE.',
  sms_enable:'Vklopi posredovanje SMS sporočil',sms_inc_sender:'Vključi pošiljatelja v vsebino SMS',sms_target:'Ciljna telefonska številka',sms_filter:'Filter besed ali številk (neobvezno, z vejico)',ph_sms_filter:'npr. koda, račun, +38640',
  sms_save:'Shrani in pošlji na telefon',sms_test:'Pošlji testni SMS',sms_logs_title:'Zadnja posredovana SMS sporočila',
  sms_err_num:'Vnesite ciljno številko!',sms_saved:'Shranjeno in poslano na telefon!',sms_err_test:'Najprej vnesite ciljno številko za testni SMS!',sms_sending_test:'Pošiljam testni SMS prek telefona...',sms_sent_test:'Testni SMS poslan na telefon.',
  sms_ok:'Poslano',sms_fail:'Napaka',
  logs_title:'Dnevne CSV datoteke na ESP32-C3',log_preview:'Predogled loga',btn_close_preview:'Zapri predogled',btn_preview:'Predogled',btn_delete:'Izbriši',
  status_done:'Opravljeno',status_wait:'Čaka',confirm_del_log:'Izbrišem ',
  wifi_title:'Samodejno skeniranje WiFi',btn_scan:'Skeniraj',wifi_pass:'Geslo',btn_save_connect:'Shrani in poveži',scanning:'Skeniram...',saved:'Shranjeno!',
  cfg_lang_card:'Jezik in Prikaz podatkov',cfg_esp_lang:'Jezik ESP32 vmesnika in OLED',cfg_phone_lang:'Jezik telefonske aplikacije (BLE)',cfg_layout:'Postavitev seznama klicev (ESP32 in Telefon)',btn_apply_both:'Uporabi jezik ESP32 za oboje',
  cfg_title:'Naprava, Vmesnik, Časovni pas (DST) in Samodejno opravljeno',cfg_ble_name:'BLE Ime naprave',cfg_dns_host:'DNS Hostname (.local)',cfg_tz:'Časovni pas (samodejni DST)',cfg_tz_rule:'POSIX TZ pravilo',
  tz_cet:'Slovenija / Srednja Evropa (CET/CEST DST)',tz_uk:'Velika Britanija (GMT/BST DST)',tz_eet:'Vzhodna Evropa (EET/EEST DST)',tz_utc:'UTC (brez premika ure)',tz_custom:'Po meri (spodaj)',
  cfg_oled:'Mali OLED zaslon na C3',opt_off:'Izklopljen',cfg_pins:'OLED I2C Pini (SDA / SCL)',cfg_theme:'Tema vmesnika',opt_dark:'Temna',opt_light:'Svetla',cfg_accent:'Barva poudarka',
  cfg_font:'Velikost pisave za celoten vmesnik:',cfg_delim:'CSV ločilo',opt_semi:'Podpičje (;)',opt_comma:'Vejica (,)',cfg_autodone:'Samodejno označi kot opravljeno pri trajanju nad:',
  cfg_rst_prompt:'Reset ob zagonu: čakanje na gumb (s)',cfg_rst_hold:'Reset ob zagonu: držanje gumba (s)',cfg_rst_pin:'GPIO pin gumba za reset (privzeto 9 = BOOT)',
  cfg_no_sleep:'Ohrani Wi-Fi in ESP32 vedno budna (Brez spanja)',cfg_led_pin:'GPIO pin modre LED (8 = SuperMini, -1 = Izklop)',cfg_led_hb:'Interval srčnega utripa statusne LED (1–120 s)',cfg_led_active_low:'LED aktivna LOW (vgrajena modra LED na SuperMini)',
  cfg_rst_desc:'Ob restartu ESP32 najprej prikaže poziv in čaka nastavljeno število sekund (privzeto 3 s). Ko gumb pritisnete, odšteva čas držanja (privzeto 5 s), nato pobriše pomnilnik.',
  btn_save_cfg:'Shrani nastavitve',bk_title:'Backup, Restore & Tovarniška ponastavitev',bk_download:'Prenesi Backup (.json)',bk_restore:'Obnovi',bk_reset:'Ponastavi vse in počisti pomnilnik',
  dial_sending:'Pošiljam klic na telefon: ',dial_sent:'Kličem na telefonu: ',dial_no_ble:'Telefon ni povezan preko BLE',dial_try_tel:'Želite poskusiti lokalno klicanje (tel:)?',
  hang_sending:'Prekinjam klic na telefonu...',hang_sent:'Klic prekinjen.',err_conn:'Napaka povezave z ESP32',
  reset_c1:'Potrditev 1/2: Res želite izbrisati vse nastavitve, WiFi podatke in CSV dnevnike na ESP32-C3?',
  reset_c2:'Zadnje opozorilo 2/2: Vsi podatki v pomnilniku ESP32 bodo NEPOVRATNO izbrisani. Nadaljujem?',
  reset_done:'ESP32-C3 se ponastavlja in bo ponovno zagnan.',calls_word:'klicev',ui_synced:'Posodobljeno!'
},
de:{
  nav_board:'Anrufliste',nav_sms:'SMS-Weiterleitung',nav_logs:'CSV-Logs',nav_wifi:'WLAN',nav_settings:'Einstellungen & Backup',
  lbl_date:'Datum:',ph_search:'Nummer oder Name suchen...',btn_export:'CSV exportieren',btn_refresh:'Aktualisieren',btn_hangup_bar:'✕ Auflegen',
  opt_portrait:'Oben / Unten',opt_landscape:'Nebeneinander',opt_auto:'Auto',
  opt_portrait_full:'Hochformat (Aktiv oben / Erledigt unten)',opt_landscape_full:'Querformat (2 Spalten)',opt_auto_full:'Auto (nach Bildschirmbreite)',
  pane_todo:'Anzurufen',pane_done:'Erledigt (grau)',th_number:'Nummer',th_caller:'Anrufer',th_type:'Typ',th_time:'Zeit',th_dur:'Dauer',th_called_at:'Zurückgerufen am',
  th_sender:'Absender',th_target:'Ziel',th_msg:'Nachricht',th_status:'Status',
  type_missed:'Verpasst',type_outgoing:'Ausgehend',type_incoming:'Eingehend',type_ringing:'Klingelt',
  btn_call:'📞 Anrufen',btn_hangup:'✕ Auflegen',
  empty_todo:'Keine offenen Anrufe.',empty_done:'Keine erledigten Anrufe.',empty_logs:'Keine Logs.',empty_log_day:'Keine Einträge für diesen Tag.',empty_sms:'Noch keine weitergeleiteten SMS.',
  sms_title:'Automatische SMS-Weiterleitung (Telefon ↔ ESP32-C3)',sms_desc:'Wenn aktiv, leitet KlicLink eingehende SMS automatisch an die Zielnummer weiter. Änderungen werden per BLE ans Telefon gesendet.',
  sms_enable:'SMS-Weiterleitung aktivieren',sms_inc_sender:'Absender in SMS einfügen',sms_target:'Zielrufnummer',sms_filter:'Stichwort- oder Nummernfilter (optional, Komma)',ph_sms_filter:'z.B. Code, Rechnung, +49170',
  sms_save:'Speichern & senden',sms_test:'Test-SMS senden',sms_logs_title:'Letzte weitergeleitete SMS',
  sms_err_num:'Zielnummer eingeben!',sms_saved:'Gespeichert & ans Telefon gesendet!',sms_err_test:'Zuerst Zielnummer für Test-SMS eingeben!',sms_sending_test:'Sende Test-SMS über Telefon...',sms_sent_test:'Test-SMS gesendet.',
  sms_ok:'Gesendet',sms_fail:'Fehler',
  logs_title:'Tägliche CSV-Dateien auf ESP32-C3',log_preview:'Log-Vorschau',btn_close_preview:'Vorschau schließen',btn_preview:'Vorschau',btn_delete:'Löschen',
  status_done:'Erledigt',status_wait:'Offen',confirm_del_log:'Log löschen: ',
  wifi_title:'Automatischer WLAN-Scan',btn_scan:'Scannen',wifi_pass:'Passwort',btn_save_connect:'Speichern & verbinden',scanning:'Scanne...',saved:'Gespeichert!',
  cfg_lang_card:'Sprache & Datenansicht',cfg_esp_lang:'ESP32 Web-UI & OLED Sprache',cfg_phone_lang:'Telefon-App Sprache (BLE-Sync)',cfg_layout:'Anruflisten-Layout (ESP32 & Telefon)',btn_apply_both:'ESP32-Sprache für beide übernehmen',
  cfg_title:'Gerät, Oberfläche, Zeitzone (DST) & Auto-Erledigt',cfg_ble_name:'BLE-Gerätename',cfg_dns_host:'DNS-Hostname (.local)',cfg_tz:'Zeitzone (Auto-Sommerzeit)',cfg_tz_rule:'POSIX TZ-Regel',
  tz_cet:'Mitteleuropa (CET/CEST DST)',tz_uk:'Großbritannien (GMT/BST DST)',tz_eet:'Osteuropa (EET/EEST DST)',tz_utc:'UTC (keine Sommerzeit)',tz_custom:'Benutzerdefiniert',
  cfg_oled:'Kleines OLED-Display am C3',opt_off:'Deaktiviert',cfg_pins:'OLED I2C-Pins (SDA / SCL)',cfg_theme:'Design',opt_dark:'Dunkel',opt_light:'Hell',cfg_accent:'Akzentfarbe',
  cfg_font:'Globale Schriftgröße:',cfg_delim:'CSV-Trennzeichen',opt_semi:'Semikolon (;)',opt_comma:'Komma (,)',cfg_autodone:'Auto-Erledigt wenn Dauer über:',
  cfg_rst_prompt:'Boot-Reset: Wartezeit Taste (s)',cfg_rst_hold:'Boot-Reset: Haltezeit Taste (s)',cfg_rst_pin:'Reset-Taster GPIO-Pin (Standard 9 = BOOT)',
  cfg_no_sleep:'WLAN & ESP32 immer wach halten (Kein Schlaf)',cfg_led_pin:'Blaue LED GPIO-Pin (8 = SuperMini, -1 = Aus)',cfg_led_hb:'Status-LED Heartbeat-Intervall (1–120 s)',cfg_led_active_low:'LED Active-LOW (SuperMini blaue LED)',
  cfg_rst_desc:'Beim Neustart zeigt der Bildschirm die Aufforderung (Standard 3s). Gedrückt halten zählt herunter (Standard 5s) und löscht beim Loslassen Speicher und Einstellungen.',
  btn_save_cfg:'Einstellungen speichern',bk_title:'Backup, Wiederherstellung & Werkseinstellungen',bk_download:'Backup herunterladen (.json)',bk_restore:'Wiederherstellen',bk_reset:'Alles zurücksetzen & Speicher löschen',
  dial_sending:'Sende Anruf ans Telefon: ',dial_sent:'Rufe am Telefon an: ',dial_no_ble:'Telefon nicht per BLE verbunden',dial_try_tel:'Lokalen Anruf (tel:) versuchen?',
  hang_sending:'Beende Anruf am Telefon...',hang_sent:'Anruf beendet.',err_conn:'ESP32-Verbindungsfehler',
  reset_c1:'Bestätigung 1/2: Alle Einstellungen, WLAN-Daten und CSV-Logs auf dem ESP32-C3 löschen?',
  reset_c2:'Letzte Warnung 2/2: Alle Daten im ESP32-Speicher werden UNWIDERRUFLICH gelöscht. Fortfahren?',
  reset_done:'ESP32-C3 wird zurückgesetzt und startet neu.',calls_word:'Anrufe',ui_synced:'Aktualisiert!'
},
hr:{
  nav_board:'Pregled poziva',nav_sms:'SMS Prosljeđivanje',nav_logs:'CSV Zapisi',nav_wifi:'WiFi veza',nav_settings:'Postavke & Backup',
  lbl_date:'Datum:',ph_search:'Traži broj ili ime...',btn_export:'Izvezi CSV (Excel)',btn_refresh:'Osvježi',btn_hangup_bar:'✕ Prekini poziv',
  opt_portrait:'Gore / Dolje',opt_landscape:'Usporedno (2 stupca)',opt_auto:'Automatski',
  opt_portrait_full:'Okomito (Aktivni gore / Završeno dolje)',opt_landscape_full:'Vodoravno (Usporedno 2 stupca)',opt_auto_full:'Automatski (po širini ekrana)',
  pane_todo:'Potrebno nazvati',pane_done:'Završeno (sivo)',th_number:'Broj',th_caller:'Pozivatelj',th_type:'Vrsta',th_time:'Vrijeme',th_dur:'Trajanje',th_called_at:'Nazvano u',
  th_sender:'Pošiljatelj',th_target:'Ciljni br.',th_msg:'Poruka',th_status:'Status',
  type_missed:'Propušten',type_outgoing:'Odlazni',type_incoming:'Dolazni',type_ringing:'Zvoni',
  btn_call:'📞 Nazovi',btn_hangup:'✕ Prekini',
  empty_todo:'Nema poziva na čekanju.',empty_done:'Nema označenih poziva.',empty_logs:'Nema zapisa.',empty_log_day:'Nema zapisa za taj dan.',empty_sms:'Još nema proslijeđenih SMS poruka.',
  sms_title:'Automatsko prosljeđivanje SMS-a (Telefon ↔ ESP32-C3)',sms_desc:'Kada je uključeno i telefon primi SMS, KlicLink ga automatski prosljeđuje na ciljni broj. Promjene se odmah šalju na telefon putem BLE-a.',
  sms_enable:'Uključi SMS prosljeđivanje',sms_inc_sender:'Uključi pošiljatelja u tekst SMS-a',sms_target:'Ciljni telefonski broj',sms_filter:'Filter riječi ili brojeva (neobavezno, zarezom)',ph_sms_filter:'npr. kod, račun, +38591',
  sms_save:'Spremi i pošalji na telefon',sms_test:'Pošalji testni SMS',sms_logs_title:'Zadnje proslijeđene SMS poruke',
  sms_err_num:'Unesite ciljni broj!',sms_saved:'Spremljeno i poslano na telefon!',sms_err_test:'Prvo unesite ciljni broj za testni SMS!',sms_sending_test:'Šaljem testni SMS putem telefona...',sms_sent_test:'Testni SMS poslan na telefon.',
  sms_ok:'Poslano',sms_fail:'Greška',
  logs_title:'Dnevne CSV datoteke na ESP32-C3',log_preview:'Pregled zapisa',btn_close_preview:'Zatvori pregled',btn_preview:'Pregled',btn_delete:'Obriši',
  status_done:'Završeno',status_wait:'Čeka',confirm_del_log:'Obrisati zapis ',
  wifi_title:'Automatsko WiFi skeniranje',btn_scan:'Skeniraj',wifi_pass:'Lozinka',btn_save_connect:'Spremi i poveži',scanning:'Skeniram...',saved:'Spremljeno!',
  cfg_lang_card:'Jezik i Prikaz podataka',cfg_esp_lang:'Jezik ESP32 sučelja i OLED-a',cfg_phone_lang:'Jezik telefonske aplikacije (BLE)',cfg_layout:'Raspored liste poziva (ESP32 i Telefon)',btn_apply_both:'Primijeni ESP32 jezik na oboje',
  cfg_title:'Uređaj, Sučelje, Vremenska zona (DST) i Auto-završeno',cfg_ble_name:'BLE Ime uređaja',cfg_dns_host:'DNS Hostname (.local)',cfg_tz:'Vremenska zona (auto DST)',cfg_tz_rule:'POSIX TZ pravilo',
  tz_cet:'Srednja Europa (CET/CEST DST)',tz_uk:'Ujedinjeno Kraljevstvo (GMT/BST DST)',tz_eet:'Istočna Europa (EET/EEST DST)',tz_utc:'UTC (bez pomicanja sata)',tz_custom:'Prilagođeno (ispod)',
  cfg_oled:'Mali OLED zaslon na C3',opt_off:'Isključen',cfg_pins:'OLED I2C Pinovi (SDA / SCL)',cfg_theme:'Tema sučelja',opt_dark:'Tamna',opt_light:'Svijetla',cfg_accent:'Boja naglaska',
  cfg_font:'Veličina fonta za cijelo sučelje:',cfg_delim:'CSV razdjelnik',opt_semi:'Točka-zarez (;)',opt_comma:'Zarez (,)',cfg_autodone:'Automatski označi završeno ako traje više od:',
  cfg_rst_prompt:'Reset pri pokretanju: čekanje tipke (s)',cfg_rst_hold:'Reset pri pokretanju: držanje tipke (s)',cfg_rst_pin:'GPIO pin tipke za reset (zadano 9 = BOOT)',
  cfg_no_sleep:'Drži Wi-Fi i ESP32 uvijek budnima (Bez spavanja)',cfg_led_pin:'GPIO pin plave LED (8 = SuperMini, -1 = Isključeno)',cfg_led_hb:'Interval otkucaja statusne LED (1–120 s)',cfg_led_active_low:'LED aktivna LOW (ugrađena plava LED na SuperMini)',
  cfg_rst_desc:'Pri restartu ESP32 prikazuje upit i čeka zadani broj sekundi (zadano 3s). Držanjem tipke odbrojava (zadano 5s), zatim briše postavke i memoriju.',
  btn_save_cfg:'Spremi postavke',bk_title:'Backup, Obnova & Tvornički reset',bk_download:'Preuzmi Backup (.json)',bk_restore:'Obnovi',bk_reset:'Resetiraj sve i očisti memoriju',
  dial_sending:'Šaljem poziv na telefon: ',dial_sent:'Zovem na telefonu: ',dial_no_ble:'Telefon nije povezan preko BLE-a',dial_try_tel:'Želite li pokušati lokalni poziv (tel:)?',
  hang_sending:'Prekidam poziv na telefonu...',hang_sent:'Poziv prekinut.',err_conn:'Greška veze s ESP32',
  reset_c1:'Potvrda 1/2: Stvarno obrisati sve postavke, WiFi podatke i CSV zapise na ESP32-C3?',
  reset_c2:'Zadnje upozorenje 2/2: Svi podaci u ESP32 memoriji bit će TRAJNO obrisani. Nastaviti?',
  reset_done:'ESP32-C3 se resetira i ponovo pokreće.',calls_word:'poziva',ui_synced:'Ažurirano!'
}};
let allCalls=[],timer=null,clockOffsetMs=0,curLang='en',curPhoneLang='en',curLayout='portrait',gCallActive=false,gRinging=false,gRingNum='',gRingName='';
function T(k){return (I18N[curLang]||I18N.en)[k]||I18N.en[k]||k;}
function applyLang(l){
  curLang=I18N[l]?l:'en';
  document.documentElement.lang=curLang;
  const h=document.getElementById('hdrLang');if(h)h.value=curLang;
  const cl=document.getElementById('cfgLang');if(cl)cl.value=curLang;
  document.querySelectorAll('[data-i18n]').forEach(el=>{
    const v=T(el.getAttribute('data-i18n'));
    if(v)el.textContent=v;
  });
  document.querySelectorAll('[data-i18n-ph]').forEach(el=>{
    const v=T(el.getAttribute('data-i18n-ph'));
    if(v)el.placeholder=v;
  });
  updateCallActiveUi();
  renderTables();
}
function applyLayout(lay){
  curLayout=(lay==='landscape'||lay==='auto')?lay:'portrait';
  const sp=document.getElementById('callsSplit');
  if(sp){sp.className='split layout-'+curLayout;}
  const bl=document.getElementById('barLayout');if(bl)bl.value=curLayout;
  const cl=document.getElementById('cfgLayout');if(cl)cl.value=curLayout;
}
function updateCallActiveUi(){
  const hb=document.getElementById('hangBarBtn');
  if(hb){hb.style.display=(gCallActive||gRinging)?'inline-block':'none';hb.textContent=T('btn_hangup_bar');}
}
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
  document.querySelectorAll('header .nav .btn').forEach(b=>b.classList.remove('primary'));
  if(btn)btn.classList.add('primary');
  if(id==='logs')loadLogs();if(id==='wifi')scanWifi();if(id==='sms')loadSmsLogs();
}
function fmtDur(s){return String(Math.floor(s/60)).padStart(2,'0')+':'+String(s%60).padStart(2,'0');}
function typeBadge(t){if(t==='missed')return '<span class="type-tag t-missed">'+T('type_missed')+'</span>';if(t==='outgoing')return '<span class="type-tag t-outgoing">'+T('type_outgoing')+'</span>';return '<span class="type-tag t-incoming">'+T('type_incoming')+'</span>';}
async function pollState(){
  try{
    const r=await fetch('/api/state');const st=await r.json();
    let needRender=false;
    const prevRing=gRinging,prevRingNum=gRingNum;
    if(typeof st.callActive==='boolean'&&st.callActive!==gCallActive){gCallActive=st.callActive;needRender=true;}
    if(typeof st.ringing==='boolean'){gRinging=st.ringing;gRingNum=st.ringNum||'';gRingName=st.ringName||'';}
    if(gRinging!==prevRing||gRingNum!==prevRingNum){needRender=true;}
    updateCallActiveUi();
    if(st.lang&&st.lang!==curLang){applyLang(st.lang);needRender=false;}
    if(st.phoneLang&&st.phoneLang!==curPhoneLang){curPhoneLang=st.phoneLang;const cp=document.getElementById('cfgPhoneLang');if(cp)cp.value=curPhoneLang;}
    if(st.layout&&st.layout!==curLayout){applyLayout(st.layout);}
    if(needRender)renderTables();
  }catch(e){}
}
async function loadCalls(){
  const d=document.getElementById('datePick').value||todayISO();
  try{const r=await fetch('/api/calls?date='+encodeURIComponent(d));allCalls=await r.json();renderTables();}catch(e){}
  pollState();
}
function escHtml(s){return String(s??'').replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/"/g,'&quot;');}
function renderTables(){
  const q=(document.getElementById('searchBox').value||'').toLowerCase();
  const todo=allCalls.filter(c=>!c.calledBack&&(c.number.toLowerCase().includes(q)||c.name.toLowerCase().includes(q)));
  const done=allCalls.filter(c=>c.calledBack&&(c.number.toLowerCase().includes(q)||c.name.toLowerCase().includes(q)));
  document.getElementById('todoCount').textContent=todo.length;document.getElementById('doneCount').textContent=done.length;
  const anyCallLive=(gCallActive||gRinging);
  const rowNum=(c)=>{
    const btnCls=anyCallLive?'hang-btn':'dial-btn';
    const btnTxt=anyCallLive?T('btn_hangup'):T('btn_call');
    const ringHtml=c.isRinging?`<span class="ring-badge">🔔 ${escHtml(T('type_ringing'))}</span>`:'';
    return `<a class="tel" href="tel:${escHtml(c.number)}" data-num="${escHtml(c.number)}" data-name="${escHtml(c.name)}" onclick="return dialFromElem(this,event)">${escHtml(c.number)}</a><button type="button" class="${btnCls}" data-num="${escHtml(c.number)}" data-name="${escHtml(c.name)}" onclick="toggleCallHangup(this,event)">${btnTxt}</button>${ringHtml}`;
  };
  document.getElementById('todoBody').innerHTML=todo.length?todo.slice().reverse().map(c=>`<tr class="${c.isRinging?'ring-row':''}"><td><input type="checkbox" class="cb" onchange="toggleCall('${escHtml(c.id)}',true)"></td><td class="mono">${rowNum(c)}</td><td class="caller">${escHtml(c.name)}</td><td>${typeBadge(c.type)}</td><td class="mono">${escHtml(c.datetime.slice(11))}</td><td class="mono">${fmtDur(c.duration)}</td></tr>`).join(''):`<tr><td colspan="6" class="empty">${T('empty_todo')}</td></tr>`;
  document.getElementById('doneBody').innerHTML=done.length?done.slice().reverse().map(c=>`<tr class="done-row"><td><input type="checkbox" class="cb" checked onchange="toggleCall('${escHtml(c.id)}',false)"></td><td class="mono">${rowNum(c)}</td><td class="caller">${escHtml(c.name)}</td><td>${typeBadge(c.type)}</td><td class="mono">${escHtml(c.datetime.slice(11))}</td><td class="mono">${escHtml(c.calledBackAt||'')}</td></tr>`).join(''):`<tr><td colspan="6" class="empty">${T('empty_done')}</td></tr>`;
}
function toggleCallHangup(el,ev){
  if(gCallActive||gRinging)return hangupCall(ev);
  return dialFromElem(el,ev);
}
async function dialFromElem(el,ev){
  if(ev)ev.preventDefault();
  const num=el.dataset.num||'';const name=el.dataset.name||'';
  if(!num)return false;
  const st=document.getElementById('statusInfo');
  st.style.color='var(--accent)';st.textContent=T('dial_sending')+num+'...';
  try{
    const r=await fetch('/api/dial',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({num,name})});
    const res=await r.json();
    if(res.ok){gCallActive=true;gRinging=false;updateCallActiveUi();renderTables();st.style.color='var(--ok)';st.textContent=T('dial_sent')+num;}
    else{st.style.color='var(--err)';st.textContent=T('dial_no_ble');if(confirm(T('dial_no_ble')+'\n'+T('dial_try_tel')))window.location.href='tel:'+num;}
  }catch(e){st.style.color='var(--err)';st.textContent=T('err_conn');}
  setTimeout(()=>{st.textContent='';},6000);
  return false;
}
async function hangupCall(ev){
  if(ev)ev.preventDefault();
  const st=document.getElementById('statusInfo');
  st.style.color='var(--warn)';st.textContent=T('hang_sending');
  try{
    const r=await fetch('/api/hangup',{method:'POST'});
    const res=await r.json();
    if(res.ok){gCallActive=false;gRinging=false;updateCallActiveUi();renderTables();}
    st.style.color=res.ok?'var(--ok)':'var(--err)';
    st.textContent=res.ok?T('hang_sent'):T('dial_no_ble');
  }catch(e){st.style.color='var(--err)';st.textContent=T('err_conn');}
  setTimeout(()=>{st.textContent='';},5000);
}
async function pushUiSettings(payload){
  try{
    await fetch('/api/settings',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(payload)});
    const m=document.getElementById('uiSyncMsg');
    if(m){m.textContent=T('ui_synced');setTimeout(()=>{m.textContent='';},2200);}
  }catch(e){}
}
function changeEspLang(val){applyLang(val);pushUiSettings({lang:val});}
function changePhoneLang(val){curPhoneLang=val;const cp=document.getElementById('cfgPhoneLang');if(cp)cp.value=val;pushUiSettings({phoneLang:val});}
function changeLayout(val){applyLayout(val);pushUiSettings({layout:val});}
function applyBothLang(){
  const val=document.getElementById('cfgLang').value||curLang;
  applyLang(val);curPhoneLang=val;
  const cp=document.getElementById('cfgPhoneLang');if(cp)cp.value=val;
  pushUiSettings({lang:val,phoneLang:val});
}
async function toggleCall(id,done){const d=document.getElementById('datePick').value||todayISO();await fetch('/api/toggle?date='+encodeURIComponent(d)+'&id='+encodeURIComponent(id)+'&done='+(done?1:0),{method:'POST'});loadCalls();}
function exportCsv(){window.location='/api/export?date='+encodeURIComponent(document.getElementById('datePick').value||todayISO());}
async function loadLogs(){const r=await fetch('/api/logs');const files=await r.json();document.getElementById('logsList').innerHTML=files.length?files.map(f=>`<div class="wifi-item"><div><strong>${escHtml(f.name)}</strong> (${f.size} B)</div><div style="display:flex;gap:8px;flex-wrap:wrap"><button class="btn" onclick="previewLog('${escHtml(f.date)}')">${T('btn_preview')}</button><a class="btn primary" href="/api/export?date=${escHtml(f.date)}" style="text-decoration:none">CSV</a><button class="btn danger" onclick="delLog('${escHtml(f.date)}')">${T('btn_delete')}</button></div></div>`).join(''):`<div class="empty">${T('empty_logs')}</div>`;}
async function previewLog(d){
  try{
    const r=await fetch('/api/calls?date='+encodeURIComponent(d));const rows=await r.json();
    document.getElementById('logPreviewTitle').textContent=T('log_preview')+': '+d+' ('+rows.length+' '+T('calls_word')+')';
    document.getElementById('logPreviewBody').innerHTML=rows.length?rows.slice().reverse().map(c=>`<tr><td class="mono">${escHtml(c.datetime)}</td><td class="mono"><a class="tel" href="tel:${escHtml(c.number)}" data-num="${escHtml(c.number)}" data-name="${escHtml(c.name)}" onclick="return dialFromElem(this,event)">${escHtml(c.number)}</a></td><td class="caller">${escHtml(c.name)}</td><td>${typeBadge(c.type)}</td><td class="mono">${fmtDur(c.duration)}</td><td>${c.calledBack?('<span class="type-tag t-outgoing">'+T('status_done')+'</span> '+(c.calledBackAt?escHtml(c.calledBackAt):'')):'<span class="type-tag t-missed">'+T('status_wait')+'</span>'}</td></tr>`).join(''):`<tr><td colspan="6" class="empty">${T('empty_log_day')}</td></tr>`;
    document.getElementById('logPreviewCard').style.display='block';
  }catch(e){}
}
async function delLog(d){if(!confirm(T('confirm_del_log')+d+'?'))return;await fetch('/api/logs/delete?date='+encodeURIComponent(d),{method:'POST'});loadLogs();}
async function scanWifi(){document.getElementById('wifiList').innerHTML=T('scanning');const r=await fetch('/api/wifi/scan');const nets=await r.json();document.getElementById('wifiList').innerHTML=nets.map(n=>`<div class="wifi-item" onclick="document.getElementById('wifiSsid').value='${n.ssid.replace(/'/g,"\\'")}'"><div><strong>${escHtml(n.ssid)}</strong> ${n.enc?'🔒':'🔓'}</div><div class="mono">${n.rssi} dBm</div></div>`).join('');}
async function saveWifi(){const ssid=document.getElementById('wifiSsid').value,pass=document.getElementById('wifiPass').value;const r=await fetch('/api/wifi/save',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({ssid,pass})});const res=await r.json();document.getElementById('wifiMsg').textContent=res.msg||T('saved');}
async function loadSettings(){
  const r=await fetch('/api/settings');const s=await r.json();
  if(s.serverEpoch&&s.serverEpoch>1700000000){clockOffsetMs=(s.serverEpoch*1000)-Date.now();tickClock();}
  if(typeof s.callActive==='boolean'){gCallActive=s.callActive;}
  if(typeof s.ringing==='boolean'){gRinging=s.ringing;gRingNum=s.ringNum||'';gRingName=s.ringName||'';}
  updateCallActiveUi();
  curPhoneLang=s.phoneLang||'en';
  const cp=document.getElementById('cfgPhoneLang');if(cp)cp.value=curPhoneLang;
  applyLayout(s.layout||'portrait');
  applyLang(s.lang||'en');
  document.getElementById('cfgName').value=s.deviceName;document.getElementById('cfgHost').value=s.hostname||'kliclink';
  document.getElementById('cfgTz').value=s.tzPosix||'CET-1CEST,M3.5.0,M10.5.0/3';
  document.getElementById('cfgOled').value=s.oledMode||'72x40';document.getElementById('cfgSda').value=s.oledSda??5;document.getElementById('cfgScl').value=s.oledScl??6;
  document.getElementById('cfgTheme').value=s.theme;document.getElementById('cfgAccent').value=s.accent;
  applyFontScale(s.fontScale||(s.fontSize==='compact'?85:(s.fontSize==='large'?115:100)));
  document.getElementById('cfgDelim').value=s.csvDelim;
  document.getElementById('cfgAutoDoneEn').checked=(s.autoDoneEnabled!==false);
  syncAutoDoneInput(s.autoDoneSec??120);
  document.getElementById('cfgRstPrompt').value=s.resetPromptSec??3;document.getElementById('cfgRstHold').value=s.resetHoldSec??5;document.getElementById('cfgRstPin').value=s.resetPin??9;
  document.getElementById('cfgNoSleep').checked=(s.noSleep!==false);
  document.getElementById('cfgLedPin').value=(s.ledPin!==undefined)?s.ledPin:8;
  document.getElementById('cfgLedHeartbeat').value=s.ledHeartbeatSec??15;
  document.getElementById('cfgLedActiveLow').checked=(s.ledActiveLow!==false);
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
  if(body.smsFwdEnabled&&!body.smsFwdNum){document.getElementById('smsMsg').style.color='var(--err)';document.getElementById('smsMsg').textContent=T('sms_err_num');return;}
  await fetch('/api/settings',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)});
  document.getElementById('smsMsg').style.color='var(--ok)';
  document.getElementById('smsMsg').textContent=T('sms_saved');
  setTimeout(()=>{document.getElementById('smsMsg').textContent='';},3500);
}
async function sendTestSms(){
  const num=document.getElementById('smsTargetNum').value.trim();
  const inc=document.getElementById('smsIncludeSender').checked;
  const flt=document.getElementById('smsFilter').value.trim();
  const msgEl=document.getElementById('smsMsg');
  if(!num){msgEl.style.color='var(--err)';msgEl.textContent=T('sms_err_test');return;}
  msgEl.style.color='var(--accent)';msgEl.textContent=T('sms_sending_test');
  try{
    const r=await fetch('/api/sms_test',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({num,inc,flt})});
    const res=await r.json();
    msgEl.style.color=res.ok?'var(--ok)':'var(--err)';
    msgEl.textContent=res.ok?T('sms_sent_test'):(res.msg||T('dial_no_ble'));
    if(res.ok)setTimeout(loadSmsLogs,2500);
  }catch(e){msgEl.style.color='var(--err)';msgEl.textContent=T('err_conn');}
}
async function loadSmsLogs(){
  try{
    const r=await fetch('/api/sms_logs');const items=await r.json();
    document.getElementById('smsLogBody').innerHTML=items.length?items.map(x=>`<tr><td class="mono">${escHtml(x.datetime)}</td><td>${escHtml(x.sender)}</td><td class="mono">${escHtml(x.target)}</td><td>${escHtml(x.preview)}</td><td>${x.ok?'<span class="type-tag t-outgoing">'+T('sms_ok')+'</span>':'<span class="type-tag t-missed">'+T('sms_fail')+'</span>'}</td></tr>`).join(''):`<tr><td colspan="5" class="empty">${T('empty_sms')}</td></tr>`;
  }catch(e){}
}
async function saveSettings(){
  const rp=parseInt(cfgRstPrompt.value);const rh=parseInt(cfgRstHold.value);const rpin=parseInt(cfgRstPin.value);
  const lpin=parseInt(cfgLedPin.value);const lhb=parseInt(cfgLedHeartbeat.value);
  const fsc=parseInt(cfgFontScale.value)||100;const ads=parseInt(cfgAutoDoneSec.value)||120;
  const body={deviceName:cfgName.value,hostname:cfgHost.value,tzPosix:cfgTz.value,oledMode:cfgOled.value,oledSda:parseInt(cfgSda.value)||5,oledScl:parseInt(cfgScl.value)||6,theme:cfgTheme.value,accent:cfgAccent.value,fontScale:fsc,csvDelim:cfgDelim.value,lang:cfgLang.value,phoneLang:cfgPhoneLang.value,layout:cfgLayout.value,autoDoneEnabled:cfgAutoDoneEn.checked,autoDoneSec:Math.min(300,Math.max(1,ads)),resetPromptSec:isNaN(rp)?3:rp,resetHoldSec:isNaN(rh)?5:rh,resetPin:isNaN(rpin)?9:rpin,noSleep:cfgNoSleep.checked,ledPin:isNaN(lpin)?8:lpin,ledActiveLow:cfgLedActiveLow.checked,ledHeartbeatSec:isNaN(lhb)?15:Math.min(120,Math.max(1,lhb))};
  await fetch('/api/settings',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)});
  loadSettings();cfgMsg.textContent=T('saved');setTimeout(()=>cfgMsg.textContent='',2500);
}
async function restoreBackup(){const f=restoreFile.files[0];if(!f)return;await fetch('/api/restore',{method:'POST',headers:{'Content-Type':'application/json'},body:await f.text()});loadSettings();}
async function factoryReset(){
  if(!confirm(T('reset_c1')))return;
  if(!confirm(T('reset_c2')))return;
  await fetch('/api/factory_reset',{method:'POST'});
  alert(T('reset_done'));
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
  server.send(200, "application/json; charset=utf-8", buildCallsJsonForDate(dateStr));
}

void handleApiToggle() {
  String dateStr = server.hasArg("date") ? server.arg("date") : currentDateStr();
  bool ok = toggleCallBackStatus(dateStr, server.arg("id"), server.arg("done") == "1");
  notifyBleStatus();
  updateOledDisplay();
  sendSerialStateEvent();
  server.send(ok ? 200 : 404, "application/json", ok ? "{\"ok\":true}" : "{\"ok\":false}");
}

void handleApiExport() {
  String dateStr = server.hasArg("date") ? server.arg("date") : currentDateStr();
  String csv = buildCsvForDate(dateStr);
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
  if (!ssid.length()) { server.send(400, "application/json; charset=utf-8", "{\"ok\":false,\"msg\":\"" + jsonEscape(getEspText("missing_ssid")) + "\"}"); return; }
  cfgWifiSsid = ssid;
  cfgWifiPass = extractJsonStr(body, "pass");
  saveConfig();
  server.send(200, "application/json; charset=utf-8", "{\"ok\":true,\"msg\":\"" + jsonEscape(getEspText("wifi_saved_reboot")) + "\"}");
  scheduleRestart(getOledText("wifi_saved"), ssid, 800);
}

String buildStateJsonString() {
  refreshTodayStatsCache(false);
  bool wifiOk = (!apMode && WiFi.status() == WL_CONNECTED);
  bool usbOk = isUsbSerialHealthy();
  String j = "{";
  j += "\"ev\":\"state\",";
  j += "\"callActive\":" + String(g_callActive ? "true" : "false") + ",";
  j += "\"ringing\":" + String(g_ringing ? "true" : "false") + ",";
  j += "\"ringNum\":\"" + jsonEscape(g_ringNum) + "\",";
  j += "\"ringName\":\"" + jsonEscape(g_ringName) + "\",";
  j += "\"lang\":\"" + jsonEscape(cfgLang) + "\",";
  j += "\"phoneLang\":\"" + jsonEscape(cfgPhoneLang) + "\",";
  j += "\"layout\":\"" + jsonEscape(cfgLayout) + "\",";
  j += "\"theme\":\"" + jsonEscape(cfgTheme) + "\",";
  j += "\"accent\":\"" + jsonEscape(cfgAccent) + "\",";
  j += "\"fontScale\":" + String(cfgFontScale) + ",";
  j += "\"pending\":" + String(cachedPending) + ",";
  j += "\"done\":" + String(cachedDone) + ",";
  j += "\"bleOk\":" + String(bleClientConnected ? "true" : "false") + ",";
  j += "\"wifiOk\":" + String(wifiOk ? "true" : "false") + ",";
  j += "\"usbOk\":" + String(usbOk ? "true" : "false") + ",";
  j += "\"ledPin\":" + String(cfgLedPin) + ",";
  j += "\"ledActiveLow\":" + String(cfgLedActiveLow ? "true" : "false") + ",";
  j += "\"ledHeartbeatSec\":" + String(cfgLedHeartbeatSec) + ",";
  j += "\"noSleep\":" + String(cfgNoSleep ? "true" : "false") + ",";
  j += "\"serverEpoch\":" + String((long long)time(nullptr)) + ",";
  j += "\"t\":\"" + jsonEscape(currentTimeShort()) + "\"";
  j += "}";
  return j;
}

String buildSettingsJsonString(const String& evName = "") {
  bool wifiOk = (!apMode && WiFi.status() == WL_CONNECTED);
  bool usbOk = isUsbSerialHealthy();
  String ip = apMode ? WiFi.softAPIP().toString() : (wifiOk ? WiFi.localIP().toString() : "0.0.0.0");
  String dns = cfgHostname + ".local";
  int rssi = wifiOk ? WiFi.RSSI() : 0;
  String stNote = statusHeadline + (statusDetail.length() ? (": " + statusDetail) : "");
  String j = "{";
  if (evName.length()) {
    j += "\"ev\":\"" + jsonEscape(evName) + "\",";
  }
  j += "\"wifiSsid\":\"" + jsonEscape(cfgWifiSsid) + "\",";
  j += "\"deviceName\":\"" + jsonEscape(cfgDeviceName) + "\",";
  j += "\"hostname\":\"" + jsonEscape(cfgHostname) + "\",";
  j += "\"dns\":\"" + jsonEscape(dns) + "\",";
  j += "\"ip\":\"" + ip + "\",";
  j += "\"ap\":" + String(apMode ? "true" : "false") + ",";
  j += "\"wifiOk\":" + String(wifiOk ? "true" : "false") + ",";
  j += "\"bleOk\":" + String(bleClientConnected ? "true" : "false") + ",";
  j += "\"usbOk\":" + String(usbOk ? "true" : "false") + ",";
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
  j += "\"lang\":\"" + jsonEscape(cfgLang) + "\",";
  j += "\"phoneLang\":\"" + jsonEscape(cfgPhoneLang) + "\",";
  j += "\"layout\":\"" + jsonEscape(cfgLayout) + "\",";
  j += "\"callActive\":" + String(g_callActive ? "true" : "false") + ",";
  j += "\"ringing\":" + String(g_ringing ? "true" : "false") + ",";
  j += "\"ringNum\":\"" + jsonEscape(g_ringNum) + "\",";
  j += "\"ringName\":\"" + jsonEscape(g_ringName) + "\",";
  j += "\"refreshMs\":" + String(cfgRefreshMs) + ",";
  j += "\"resetPin\":" + String(cfgResetPin) + ",";
  j += "\"resetPromptSec\":" + String(cfgResetPromptSec) + ",";
  j += "\"resetHoldSec\":" + String(cfgResetHoldSec) + ",";
  j += "\"autoDoneEnabled\":" + String(cfgAutoDoneEnabled ? "true" : "false") + ",";
  j += "\"autoDoneSec\":" + String(cfgAutoDoneSec) + ",";
  j += "\"smsFwdEnabled\":" + String(cfgSmsFwdEnabled ? "true" : "false") + ",";
  j += "\"smsFwdNum\":\"" + jsonEscape(cfgSmsFwdNum) + "\",";
  j += "\"smsIncludeSender\":" + String(cfgSmsIncludeSender ? "true" : "false") + ",";
  j += "\"smsFilter\":\"" + jsonEscape(cfgSmsFilter) + "\",";
  j += "\"ledPin\":" + String(cfgLedPin) + ",";
  j += "\"ledActiveLow\":" + String(cfgLedActiveLow ? "true" : "false") + ",";
  j += "\"ledHeartbeatSec\":" + String(cfgLedHeartbeatSec) + ",";
  j += "\"noSleep\":" + String(cfgNoSleep ? "true" : "false");
  j += "}";
  return j;
}

void sendSerialStateEvent() {
  Serial.println(buildStateJsonString());
}

void sendSerialCallsChanged(const String& dateStr) {
  Serial.println("{\"ev\":\"calls_changed\",\"date\":\"" + jsonEscape(dateStr) + "\"}");
}

void handleApiState() {
  markWebClientActivity();
  server.send(200, "application/json; charset=utf-8", buildStateJsonString());
}

void handleGetSettings() {
  markWebClientActivity();
  server.send(200, "application/json; charset=utf-8", buildSettingsJsonString());
}

void handlePostSettings() {
  markWebClientActivity();
  String body = server.arg("plain");
  String s;
  bool smsChanged = false;
  bool autoDoneChanged = false;
  bool uiChanged = false;
  bool hwChanged = false;
  bool hasPhoneLang = false;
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
  if (body.indexOf("\"ledPin\"") >= 0) {
    int lp = (int)extractJsonLong(body, "ledPin", cfgLedPin);
    if (lp >= -1 && lp <= 21) { cfgLedPin = lp; hwChanged = true; }
  }
  if (body.indexOf("\"ledActiveLow\"") >= 0) {
    cfgLedActiveLow = extractJsonBool(body, "ledActiveLow", cfgLedActiveLow);
    hwChanged = true;
  }
  if (body.indexOf("\"ledHeartbeatSec\"") >= 0) {
    int lhb = (int)extractJsonLong(body, "ledHeartbeatSec", cfgLedHeartbeatSec);
    if (lhb >= 1 && lhb <= 120) { cfgLedHeartbeatSec = lhb; hwChanged = true; }
  }
  if (body.indexOf("\"noSleep\"") >= 0) {
    cfgNoSleep = extractJsonBool(body, "noSleep", cfgNoSleep);
    hwChanged = true;
  }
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
  s = extractJsonStr(body, "lang"); s.trim(); s.toLowerCase();
  if (s == "en" || s == "sl" || s == "de" || s == "hr") {
    cfgLang = s;
    uiChanged = true;
  }
  if (body.indexOf("\"phoneLang\"") >= 0) {
    s = extractJsonStr(body, "phoneLang"); s.trim(); s.toLowerCase();
    if (s == "en" || s == "sl" || s == "de" || s == "hr") {
      cfgPhoneLang = s;
      hasPhoneLang = true;
      uiChanged = true;
    }
  }
  s = extractJsonStr(body, "layout"); s.trim(); s.toLowerCase();
  if (s == "portrait" || s == "landscape" || s == "auto") {
    cfgLayout = s;
    uiChanged = true;
  }
  s = extractJsonStr(body, "theme"); if (s.length()) cfgTheme = s;
  s = extractJsonStr(body, "accent"); if (s.length()) cfgAccent = s;
  s = extractJsonStr(body, "fontSize"); if (s.length()) cfgFontSize = s;
  int fsc = (int)extractJsonLong(body, "fontScale", cfgFontScale);
  if (fsc >= 75 && fsc <= 160) cfgFontScale = fsc;
  s = extractJsonStr(body, "csvDelim"); if (s == ";" || s == ",") cfgCsvDelim = s;
  saveConfig();
  applyTimezone();
  applyWifiPowerPolicy();
  updateStatusLed();
  initOled();
  setEspStatusBanner(getOledText("settings_ok"), smsChanged ? "SMS OK" : (uiChanged ? (cfgLang + "/" + cfgLayout) : getOledText("updated")), true);
  updateOledDisplay();
  notifyBleStatus();
  notifyBleConfigJson(buildBleConfigJson());
  if (uiChanged) {
    notifyBleConfigJson(buildBleUiConfigJson(hasPhoneLang));
  }
  if (smsChanged) {
    notifyBleConfigJson(buildBleSmsConfigJson());
  }
  if (autoDoneChanged) {
    notifyBleConfigJson(buildBleAutoDoneJson());
  }
  if (uiChanged || hwChanged || autoDoneChanged) {
    sendSerialStateEvent();
  }
  server.send(200, "application/json", rebootNeeded ? "{\"ok\":true,\"reboot\":true}" : "{\"ok\":true}");
  if (rebootNeeded) {
    scheduleRestart(getOledText("settings_ok"), getOledText("rebooting"), 750);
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
  setEspStatusBanner(getOledText("backup_ok"), getOledText("rebooting"), true);
  updateOledDisplay();
  notifyBleStatus();
  server.send(200, "application/json", "{\"ok\":true}");
  scheduleRestart(getOledText("backup_ok"), getOledText("rebooting"), 750);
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
    server.send(400, "application/json; charset=utf-8", "{\"ok\":false,\"msg\":\"" + jsonEscape(getEspText("missing_num")) + "\"}");
    return;
  }
  if (!bleClientConnected) {
    server.send(200, "application/json; charset=utf-8", "{\"ok\":false,\"msg\":\"" + jsonEscape(getEspText("no_ble")) + "\"}");
    return;
  }
  String payload = "{\"ev\":\"dial\",\"num\":\"" + jsonEscape(num) + "\",\"name\":\"" + jsonEscape(name) + "\"}";
  g_ringing = false;
  g_callActive = true;
  notifyBleConfigJson(payload);
  notifyBleStatus();
  lastCallerBanner = num;
  setEspStatusBanner(getOledText("call_active"), num, true);
  updateOledDisplay();
  sendSerialStateEvent();
  server.send(200, "application/json; charset=utf-8", "{\"ok\":true,\"msg\":\"" + jsonEscape(getEspText("dial_sent_prefix") + num) + "\"}");
}

void handleApiHangup() {
  markWebClientActivity();
  if (!bleClientConnected) {
    server.send(200, "application/json; charset=utf-8", "{\"ok\":false,\"msg\":\"" + jsonEscape(getEspText("no_ble")) + "\"}");
    return;
  }
  g_callActive = false;
  g_ringing = false;
  notifyBleConfigJson("{\"ev\":\"hangup\"}");
  notifyBleStatus();
  setEspStatusBanner(getOledText("hangup"), getOledText("call_ended"), true);
  updateOledDisplay();
  sendSerialStateEvent();
  server.send(200, "application/json; charset=utf-8", "{\"ok\":true,\"msg\":\"" + jsonEscape(getEspText("hangup_sent")) + "\"}");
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
    server.send(400, "application/json; charset=utf-8", "{\"ok\":false,\"msg\":\"" + jsonEscape(getEspText("sms_test_missing_num")) + "\"}");
    return;
  }
  if (!bleClientConnected) {
    server.send(200, "application/json; charset=utf-8", "{\"ok\":false,\"msg\":\"" + jsonEscape(getEspText("no_ble")) + "\"}");
    return;
  }
  String payload = "{\"ev\":\"test_sms\",\"num\":\"" + jsonEscape(num) +
                   "\",\"inc\":" + (inc ? "true" : "false") +
                   ",\"flt\":\"" + jsonEscape(flt) + "\"}";
  notifyBleConfigJson(payload);
  setEspStatusBanner("TEST SMS", num, true);
  updateOledDisplay();
  server.send(200, "application/json; charset=utf-8", "{\"ok\":true,\"msg\":\"" + jsonEscape(getEspText("sms_test_sent_prefix") + num) + "\"}");
}

void processBleConfigCommand(const String& json) {
  String cmd = extractJsonStr(json, "cmd");
  Serial.printf("[BLE-CFG] Cmd: %s\n", cmd.c_str());

  if (cmd == "wifi_scan") {
    setEspStatusBanner(getOledText("wifi_scan"), getOledText("wifi_scanning"), true);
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
    setEspStatusBanner(getOledText("wifi_scan"), String(added) + getOledText("nets_suffix"), true);
    updateOledDisplay();
    Serial.printf("[WiFi-BLE] Sending %d nets (%d B)\n", added, (int)out.length());
    notifyBleConfigJson(out);
  } else if (cmd == "wifi_set") {
    String ssid = extractJsonStr(json, "ssid");
    ssid.trim();
    if (!ssid.length()) {
      notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":false,\"reboot\":false,\"msg\":\"" + jsonEscape(getEspText("ssid_empty")) + "\"}");
      return;
    }
    cfgWifiSsid = ssid;
    cfgWifiPass = extractJsonStr(json, "pass");
    saveConfig();
    notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":true,\"reboot\":true,\"msg\":\"" + jsonEscape(getEspText("wifi_saved_reboot")) + "\"}");
    scheduleRestart(getOledText("wifi_saved"), ssid, 950);
  } else if (cmd == "set_reset") {
    int rp = (int)extractJsonLong(json, "pin", cfgResetPin);
    int rpr = (int)extractJsonLong(json, "promptSec", cfgResetPromptSec);
    int rhl = (int)extractJsonLong(json, "holdSec", cfgResetHoldSec);
    if (rp >= 0 && rp <= 21) cfgResetPin = rp;
    if (rpr >= 0 && rpr <= 30) cfgResetPromptSec = rpr;
    if (rhl >= 1 && rhl <= 30) cfgResetHoldSec = rhl;
    saveConfig();
    notifyBleConfigJson(buildBleConfigJson());
    notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":true,\"reboot\":true,\"msg\":\"" + jsonEscape(getEspText("timers_saved_reboot")) + "\"}");
    scheduleRestart(getOledText("reset_cfg"), getOledText("rebooting"), 950);
  } else if (cmd == "set_sms") {
    bool doReboot = extractJsonBool(json, "reboot", true);
    cfgSmsFwdEnabled = extractJsonBool(json, "en", cfgSmsFwdEnabled);
    if (json.indexOf("\"num\"") >= 0) cfgSmsFwdNum = extractJsonStr(json, "num");
    cfgSmsIncludeSender = extractJsonBool(json, "inc", cfgSmsIncludeSender);
    if (json.indexOf("\"flt\"") >= 0) cfgSmsFilter = extractJsonStr(json, "flt");
    saveConfig();
    notifyBleConfigJson(buildBleConfigJson());
    if (doReboot) {
      notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":true,\"reboot\":true,\"msg\":\"" + jsonEscape(getEspText("sms_saved_reboot")) + "\"}");
      scheduleRestart(getOledText("sms_cfg"), getOledText("rebooting"), 950);
    } else {
      notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":true,\"reboot\":false,\"msg\":\"" + jsonEscape(getEspText("sms_synced")) + "\"}");
      setEspStatusBanner("SMS OK", cfgSmsFwdEnabled ? getOledText("enabled") : getOledText("disabled"), true);
      updateOledDisplay();
    }
  } else if (cmd == "set_auto_done") {
    cfgAutoDoneEnabled = extractJsonBool(json, "en", cfgAutoDoneEnabled);
    int ads = (int)extractJsonLong(json, "sec", cfgAutoDoneSec);
    if (ads >= 1 && ads <= 300) cfgAutoDoneSec = ads;
    saveConfig();
    notifyBleConfigJson(buildBleConfigJson());
    String ackMsg = getEspText("autodone_saved_prefix") + String(cfgAutoDoneSec) + getEspText("autodone_saved_suffix");
    notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":true,\"reboot\":false,\"msg\":\"" + jsonEscape(ackMsg) + "\"}");
    setEspStatusBanner("AUTO OK", cfgAutoDoneEnabled ? (">" + String(cfgAutoDoneSec) + "s") : getOledText("disabled"), true);
    updateOledDisplay();
  } else if (cmd == "set_device") {
    String dev = extractJsonStr(json, "dev"); dev.trim();
    String host = extractJsonStr(json, "host"); host.trim();
    String tz = extractJsonStr(json, "tz"); tz.trim();
    String oled = extractJsonStr(json, "oled"); oled.trim();
    bool doReboot = extractJsonBool(json, "reboot", true);
    bool hwOnly = false;
    if (dev.length() && dev != cfgDeviceName) cfgDeviceName = dev;
    if (host.length()) {
      host.toLowerCase();
      host.replace(" ", "-");
      if (host != cfgHostname) cfgHostname = host;
    }
    if (tz.length()) cfgTzPosix = tz;
    if (oled == "72x40" || oled == "128x64" || oled == "off") cfgOledMode = oled;
    if (json.indexOf("\"ledPin\"") >= 0) {
      int lp = (int)extractJsonLong(json, "ledPin", cfgLedPin);
      if (lp >= -1 && lp <= 21) { cfgLedPin = lp; hwOnly = true; }
    }
    if (json.indexOf("\"ledActiveLow\"") >= 0) {
      cfgLedActiveLow = extractJsonBool(json, "ledActiveLow", cfgLedActiveLow);
      hwOnly = true;
    }
    if (json.indexOf("\"ledHeartbeatSec\"") >= 0) {
      int lhb = (int)extractJsonLong(json, "ledHeartbeatSec", cfgLedHeartbeatSec);
      if (lhb >= 1 && lhb <= 120) { cfgLedHeartbeatSec = lhb; hwOnly = true; }
    }
    if (json.indexOf("\"noSleep\"") >= 0) {
      cfgNoSleep = extractJsonBool(json, "noSleep", cfgNoSleep);
      hwOnly = true;
    }
    saveConfig();
    applyTimezone();
    applyWifiPowerPolicy();
    updateStatusLed();
    notifyBleStatus();
    notifyBleConfigJson(buildBleConfigJson());
    sendSerialStateEvent();
    if (doReboot) {
      notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":true,\"reboot\":true,\"msg\":\"" + jsonEscape(getEspText("device_saved_reboot")) + "\"}");
      scheduleRestart(getOledText("dev_cfg"), getOledText("rebooting"), 950);
    } else {
      setEspStatusBanner(getOledText("settings_ok"), hwOnly ? "HW OK" : getOledText("updated"), true);
      updateOledDisplay();
      notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":true,\"reboot\":false,\"msg\":\"" + jsonEscape(getOledText("settings_ok")) + "\"}");
    }
  } else if (cmd == "set_ui") {
    String l = extractJsonStr(json, "lang"); l.trim(); l.toLowerCase();
    String pl = extractJsonStr(json, "phoneLang"); pl.trim(); pl.toLowerCase();
    String lay = extractJsonStr(json, "layout"); lay.trim(); lay.toLowerCase();
    String th = extractJsonStr(json, "theme"); th.trim(); th.toLowerCase();
    bool changed = false;
    if (l == "en" || l == "sl" || l == "de" || l == "hr") { cfgLang = l; changed = true; }
    if (pl == "en" || pl == "sl" || pl == "de" || pl == "hr") { cfgPhoneLang = pl; changed = true; }
    if (lay == "portrait" || lay == "landscape" || lay == "auto") { cfgLayout = lay; changed = true; }
    if (th == "dark" || th == "light") { cfgTheme = th; changed = true; }
    if (json.indexOf("\"ledPin\"") >= 0) {
      int lp = (int)extractJsonLong(json, "ledPin", cfgLedPin);
      if (lp >= -1 && lp <= 21) { cfgLedPin = lp; changed = true; }
    }
    if (json.indexOf("\"ledActiveLow\"") >= 0) {
      cfgLedActiveLow = extractJsonBool(json, "ledActiveLow", cfgLedActiveLow);
      changed = true;
    }
    if (json.indexOf("\"ledHeartbeatSec\"") >= 0) {
      int lhb = (int)extractJsonLong(json, "ledHeartbeatSec", cfgLedHeartbeatSec);
      if (lhb >= 1 && lhb <= 120) { cfgLedHeartbeatSec = lhb; changed = true; }
    }
    if (json.indexOf("\"noSleep\"") >= 0) {
      cfgNoSleep = extractJsonBool(json, "noSleep", cfgNoSleep);
      changed = true;
    }
    if (changed) {
      saveConfig();
      applyWifiPowerPolicy();
      updateStatusLed();
      setEspStatusBanner("UI OK", cfgLang + "/" + cfgLayout, true);
      updateOledDisplay();
      notifyBleStatus();
      notifyBleConfigJson(buildBleConfigJson());
      sendSerialStateEvent();
    }
    notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":true,\"reboot\":false,\"msg\":\"UI OK (" + cfgLang + ")\"}");
  } else if (cmd == "call_state") {
    String st = extractJsonStr(json, "state");
    st.trim(); st.toLowerCase();
    bool hasRingingField = (json.indexOf("\"ringing\"") >= 0);
    bool reqRinging = hasRingingField ? extractJsonBool(json, "ringing", false) : (st == "ringing");
    bool reqActive = extractJsonBool(json, "active", st == "active");
    String num = extractJsonStr(json, "num"); num.trim();
    String name = extractJsonStr(json, "name"); name.trim();
    long long ts = extractJsonLong(json, "ts", 0);
    if (ts <= 0) ts = (long long)time(nullptr);

    if (st == "ringing" || reqRinging) {
      g_ringing = true;
      g_callActive = false;
      if (num.length()) {
        g_ringNum = num;
        g_ringName = name.length() ? name : getEspText("unknown_caller");
        g_ringTs = ts;
        g_ringId = "ring_" + num;
        lastCallerBanner = num;
      }
      setEspStatusBanner(getOledText("ringing"), g_ringNum.length() ? g_ringNum : lastCallerBanner, true);
    } else if (st == "active" || reqActive) {
      g_ringing = false;
      g_callActive = true;
      if (num.length()) lastCallerBanner = num;
      setEspStatusBanner(getOledText("call_active"), num.length() ? num : lastCallerBanner, true);
    } else {
      g_ringing = false;
      g_callActive = false;
      g_ringNum = "";
      g_ringName = "";
      g_ringTs = 0;
      g_ringId = "";
      setEspStatusBanner(getOledText("call_ended"), lastCallerBanner, true);
    }
    notifyBleStatus();
    updateOledDisplay();
    sendSerialStateEvent();
    sendSerialCallsChanged(currentDateStr());
  } else if (cmd == "reboot") {
    notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":true,\"reboot\":true,\"msg\":\"" + jsonEscape(getEspText("reboot_ack")) + "\"}");
    scheduleRestart(getOledText("rebooting"), "ESP32-C3...", 750);
  } else if (cmd == "sms_log") {
    String sender = extractJsonStr(json, "sender");
    String target = extractJsonStr(json, "target");
    String preview = extractJsonStr(json, "preview");
    long long ts = extractJsonLong(json, "ts", 0);
    bool ok = extractJsonBool(json, "ok", true);
    appendSmsLog(sender, target, preview, ts, ok);
    setEspStatusBanner(ok ? getOledText("sms_sent") : getOledText("sms_err"), target, true);
    updateOledDisplay();
  } else if (cmd == "get_cfg") {
    hasClientConnected = true;
    notifyBleStatus();
    notifyBleConfigJson(buildBleConfigJson());
    updateOledDisplay();
  } else if (cmd == "factory_reset") {
    notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":true,\"reboot\":true,\"msg\":\"" + jsonEscape(getEspText("factory_reset_ack")) + "\"}");
    delay(450);
    performFactoryResetAndRestart();
  }
}

// ---------------- USB Web Serial JSON Protocol (115200 baud) ----------------
void processUsbSerialCommand(const String& json) {
  bool firstUsb = !isUsbSerialHealthy();
  lastUsbSerialActivityMs = millis();
  if (firstUsb) {
    setEspStatusBanner(getOledText("usb_conn"), "Web Serial", true);
    updateOledDisplay();
    notifyBleStatus();
  }
  updateStatusLed();

  String cmd = extractJsonStr(json, "cmd");
  cmd.trim(); cmd.toLowerCase();
  String reqId = extractJsonStr(json, "reqId");

  if (cmd == "get_status" || cmd == "get_cfg") {
    Serial.println(buildSettingsJsonString("status"));
  } else if (cmd == "ping") {
    sendSerialStateEvent();
  } else if (cmd == "get_calls") {
    String dateStr = extractJsonStr(json, "date");
    dateStr.trim();
    if (!dateStr.length()) dateStr = currentDateStr();
    Serial.println("{\"ev\":\"calls\",\"date\":\"" + jsonEscape(dateStr) + "\",\"calls\":" + buildCallsJsonForDate(dateStr) + "}");
  } else if (cmd == "toggle") {
    String dateStr = extractJsonStr(json, "date");
    dateStr.trim();
    if (!dateStr.length()) dateStr = currentDateStr();
    String id = extractJsonStr(json, "id");
    bool done = extractJsonBool(json, "done", true);
    bool ok = toggleCallBackStatus(dateStr, id, done);
    notifyBleStatus();
    updateOledDisplay();
    Serial.println("{\"ev\":\"toggle_ack\",\"ok\":" + String(ok ? "true" : "false") +
                   ",\"id\":\"" + jsonEscape(id) +
                   "\",\"date\":\"" + jsonEscape(dateStr) + "\"}");
  } else if (cmd == "dial") {
    String num = extractJsonStr(json, "num"); num.trim();
    String name = extractJsonStr(json, "name"); name.trim();
    if (!num.length()) {
      Serial.println("{\"ev\":\"dial_ack\",\"ok\":false,\"msg\":\"" + jsonEscape(getEspText("missing_num")) + "\"}");
      return;
    }
    if (!bleClientConnected) {
      Serial.println("{\"ev\":\"dial_ack\",\"ok\":false,\"msg\":\"" + jsonEscape(getEspText("no_ble")) + "\"}");
      return;
    }
    g_ringing = false;
    g_callActive = true;
    String payload = "{\"ev\":\"dial\",\"num\":\"" + jsonEscape(num) + "\",\"name\":\"" + jsonEscape(name) + "\"}";
    notifyBleConfigJson(payload);
    notifyBleStatus();
    lastCallerBanner = num;
    setEspStatusBanner(getOledText("call_active"), num, true);
    updateOledDisplay();
    sendSerialStateEvent();
    Serial.println("{\"ev\":\"dial_ack\",\"ok\":true,\"msg\":\"" + jsonEscape(getEspText("dial_sent_prefix") + num) + "\"}");
  } else if (cmd == "hangup") {
    if (!bleClientConnected) {
      Serial.println("{\"ev\":\"hangup_ack\",\"ok\":false,\"msg\":\"" + jsonEscape(getEspText("no_ble")) + "\"}");
      return;
    }
    g_callActive = false;
    g_ringing = false;
    notifyBleConfigJson("{\"ev\":\"hangup\"}");
    notifyBleStatus();
    setEspStatusBanner(getOledText("hangup"), getOledText("call_ended"), true);
    updateOledDisplay();
    sendSerialStateEvent();
    Serial.println("{\"ev\":\"hangup_ack\",\"ok\":true,\"msg\":\"" + jsonEscape(getEspText("hangup_sent")) + "\"}");
  } else if (cmd == "export") {
    String dateStr = extractJsonStr(json, "date");
    dateStr.trim();
    if (!dateStr.length()) dateStr = currentDateStr();
    String csv = buildCsvForDate(dateStr);
    Serial.println("{\"ev\":\"export\",\"date\":\"" + jsonEscape(dateStr) +
                   "\",\"filename\":\"kliclink_" + jsonEscape(dateStr) + ".csv\",\"csv\":\"" + jsonEscape(csv) + "\"}");
  } else if (cmd == "set_ui" || cmd == "set_settings") {
    bool uiChanged = false;
    bool hasPhoneLang = false;
    bool autoDoneChanged = false;
    String s;
    s = extractJsonStr(json, "lang"); s.trim(); s.toLowerCase();
    if (s == "en" || s == "sl" || s == "de" || s == "hr") { cfgLang = s; uiChanged = true; }
    if (json.indexOf("\"phoneLang\"") >= 0) {
      s = extractJsonStr(json, "phoneLang"); s.trim(); s.toLowerCase();
      if (s == "en" || s == "sl" || s == "de" || s == "hr") { cfgPhoneLang = s; hasPhoneLang = true; uiChanged = true; }
    }
    s = extractJsonStr(json, "layout"); s.trim(); s.toLowerCase();
    if (s == "portrait" || s == "landscape" || s == "auto") { cfgLayout = s; uiChanged = true; }
    s = extractJsonStr(json, "theme"); s.trim(); s.toLowerCase();
    if (s == "dark" || s == "light") { cfgTheme = s; }
    s = extractJsonStr(json, "accent"); s.trim();
    if (s.length()) { cfgAccent = s; }
    if (json.indexOf("\"fontScale\"") >= 0) {
      int fsc = (int)extractJsonLong(json, "fontScale", cfgFontScale);
      if (fsc >= 75 && fsc <= 160) cfgFontScale = fsc;
    }
    s = extractJsonStr(json, "csvDelim");
    if (s == ";" || s == ",") cfgCsvDelim = s;
    if (json.indexOf("\"ledPin\"") >= 0) {
      int lp = (int)extractJsonLong(json, "ledPin", cfgLedPin);
      if (lp >= -1 && lp <= 21) cfgLedPin = lp;
    }
    if (json.indexOf("\"ledActiveLow\"") >= 0) {
      cfgLedActiveLow = extractJsonBool(json, "ledActiveLow", cfgLedActiveLow);
    }
    if (json.indexOf("\"ledHeartbeatSec\"") >= 0) {
      int lhb = (int)extractJsonLong(json, "ledHeartbeatSec", cfgLedHeartbeatSec);
      if (lhb >= 1 && lhb <= 120) cfgLedHeartbeatSec = lhb;
    }
    if (json.indexOf("\"noSleep\"") >= 0) {
      cfgNoSleep = extractJsonBool(json, "noSleep", cfgNoSleep);
    }
    if (json.indexOf("\"autoDoneEnabled\"") >= 0) {
      cfgAutoDoneEnabled = extractJsonBool(json, "autoDoneEnabled", cfgAutoDoneEnabled);
      autoDoneChanged = true;
    }
    if (json.indexOf("\"autoDoneSec\"") >= 0) {
      int ads = (int)extractJsonLong(json, "autoDoneSec", cfgAutoDoneSec);
      if (ads >= 1 && ads <= 300) { cfgAutoDoneSec = ads; autoDoneChanged = true; }
    }
    saveConfig();
    applyWifiPowerPolicy();
    updateStatusLed();
    setEspStatusBanner(getOledText("settings_ok"), cfgLang + "/" + cfgLayout, true);
    updateOledDisplay();
    notifyBleStatus();
    notifyBleConfigJson(buildBleConfigJson());
    if (uiChanged) notifyBleConfigJson(buildBleUiConfigJson(hasPhoneLang));
    if (autoDoneChanged) notifyBleConfigJson(buildBleAutoDoneJson());
    Serial.println(buildSettingsJsonString("status"));
    Serial.println("{\"ev\":\"set_ui_ack\",\"ok\":true,\"reqId\":\"" + jsonEscape(reqId) + "\"}");
  }
}

void handleUsbSerial() {
  while (Serial.available() > 0) {
    char c = (char)Serial.read();
    if (c == '\r' || c == '\n') {
      usbRxBuffer.trim();
      if (usbRxBuffer.length() > 0 && usbRxBuffer.startsWith("{")) {
        processUsbSerialCommand(usbRxBuffer);
      }
      usbRxBuffer = "";
    } else {
      if (usbRxBuffer.length() < 2048) {
        usbRxBuffer += c;
      } else {
        usbRxBuffer = "";
      }
    }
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
  writeLedHardware(false);
  initOled();
  checkBootFactoryReset();
  if (!connectToSavedWifi()) initWifiStaIdle();
  applyWifiPowerPolicy();
  setupBle();
  updateOledDisplay();
  updateStatusLed();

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
  server.on("/api/state", HTTP_GET, handleApiState);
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
  handleUsbSerial();
  updateStatusLed();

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
    setEspStatusBanner(getOledText("time_ok"), currentTimeShort(), true);
    notifyBleStatus();
    updateOledDisplay();
    sendSerialStateEvent();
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
        setEspStatusBanner(getOledText("new_call"), lastCallerBanner, true);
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
    applyWifiPowerPolicy();
    notifyBleStatus();
  }
  if (millis() - lastOledRefreshMs > 3000) {
    lastOledRefreshMs = millis();
    oledPageIdx++;
    updateOledDisplay();
  }
}
