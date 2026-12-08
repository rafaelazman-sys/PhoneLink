/*
 * KlicLink ESP32-C3 Firmware (Arduino-ESP32 Core 4.0.0 <BLE.h> + 2.x/3.x podpora)
 * -------------------------------------------------------------------------------
 * - Samodejno zazna <BLE.h> (Core 4.0.0 / IDF 6.x), <NimBLEDevice.h> ali <BLEDevice.h>
 * - Vgrajen 5x7 I2C SSD1306 gonilnik (podpora za 0.42" 72x40 in 0.96" 128x64 OLED)
 * - Dnevna CSV baza na SPIFFS + Real-Time dvopanelni spletni vmesnik + Excel izvoz
 * - mDNS (http://kliclink.local) + Samodejni zimski/letni cas (POSIX TZ) + Captive Portal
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

#if __has_include(<BLE.h>)
  #define BLE_MODE_CORE4 1
  #define BLE_MODE_NIMBLE 0
  #include <BLE.h>
#elif __has_include(<NimBLEDevice.h>)
  #define BLE_MODE_CORE4 0
  #define BLE_MODE_NIMBLE 1
  #include <NimBLEDevice.h>
  #if __has_include(<NimBLEConnInfo.h>)
    #define NIMBLE_V2 1
  #endif
#elif __has_include(<BLEDevice.h>)
  #define BLE_MODE_CORE4 0
  #define BLE_MODE_NIMBLE 0
  #include <BLEDevice.h>
  #include <BLEServer.h>
  #include <BLEUtils.h>
  #include <BLE2902.h>
#else
  #error "Manjka BLE knjiznica (<BLE.h>, <NimBLEDevice.h> ali <BLEDevice.h>)."
#endif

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
String cfgCsvDelim     = ";";
int    cfgRefreshMs    = 2000;
String cfgOledMode     = "72x40";                     // "72x40" | "128x64" | "off"
int    cfgOledSda      = 5;                           // C3 0.42" OLED (pogosto 5/6 ali 8/9)
int    cfgOledScl      = 6;
int    cfgOledAddr     = 0x3C;
int    cfgResetPin     = 9;                           // BOOT gumb na ESP32-C3 (GPIO 9, aktivno LOW)
int    cfgResetPromptSec = 3;                         // Cakanje na pritisk ob zagonu (s)
int    cfgResetHoldSec   = 5;                         // Cas drzanja gumba za reset (s)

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

std::vector<CallRecord> g_calls;
WebServer server(80);
DNSServer dnsServer;
bool apMode = false;
bool bleClientConnected = false;
bool oledReady = false;
bool wireStarted = false;
String lastCallerBanner = "";
unsigned long lastOledRefreshMs = 0;

// Predpomnjeni stevci za danasnji dan (brez nenehnega branja SPIFFS)
int cachedPending = 0;
int cachedDone = 0;
String cachedStatsDate = "";

#if BLE_MODE_CORE4
BLECharacteristic callChar;
BLECharacteristic statusChar;
BLECharacteristic timeChar;
BLECharacteristic configChar;
#elif BLE_MODE_NIMBLE
NimBLECharacteristic* pCallChar = nullptr;
NimBLECharacteristic* pStatusChar = nullptr;
NimBLECharacteristic* pTimeChar = nullptr;
NimBLECharacteristic* pConfigChar = nullptr;
#else
BLECharacteristic* pCallChar = nullptr;
BLECharacteristic* pStatusChar = nullptr;
BLECharacteristic* pTimeChar = nullptr;
BLECharacteristic* pConfigChar = nullptr;
#endif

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

void oledDrawTextLine(int page, int xStart, const String& text) {
  if (page < 0 || page > 7) return;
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
  j += "\"csvDelim\":\"" + jsonEscape(cfgCsvDelim) + "\",";
  j += "\"refreshMs\":" + String(cfgRefreshMs) + ",";
  j += "\"oledMode\":\"" + jsonEscape(cfgOledMode) + "\",";
  j += "\"oledSda\":" + String(cfgOledSda) + ",";
  j += "\"oledScl\":" + String(cfgOledScl) + ",";
  j += "\"resetPin\":" + String(cfgResetPin) + ",";
  j += "\"resetPromptSec\":" + String(cfgResetPromptSec) + ",";
  j += "\"resetHoldSec\":" + String(cfgResetHoldSec);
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
  rec.calledBack = false;
  rec.calledBackAt = "";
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

// ---------------- Osvezitev OLED zaslona ----------------
void updateOledDisplay() {
  if (!oledReady || cfgOledMode == "off") return;
  refreshTodayStatsCache(false);

  String ip = apMode ? WiFi.softAPIP().toString() : WiFi.localIP().toString();
  String dns = cfgHostname + ".local";
  String bleTxt = bleClientConnected ? "BLE:OK " : "BLE:-- ";

  oledClear();
  if (cfgOledMode == "72x40") {
    oledDrawTextLine(0, 0, bleTxt + currentTimeShort());
    oledDrawTextLine(1, 0, apMode ? "AP:Setup" : ("W:" + WiFi.SSID().substring(0, 10)));
    oledDrawTextLine(2, 0, ip.substring(0, 12));
    oledDrawTextLine(3, 0, dns.substring(0, 12));
    oledDrawTextLine(4, 0, "C:" + String(cachedPending) + " OK:" + String(cachedDone));
  } else {
    oledDrawTextLine(0, 0, "KlicLink   " + currentTimeShort());
    oledDrawTextLine(1, 0, bleClientConnected ? "BLE: Povezano" : "BLE: Caka telefon");
    oledDrawTextLine(2, 0, apMode ? "WiFi: AP KlicLink-Setup" : ("WiFi: " + WiFi.SSID()));
    oledDrawTextLine(3, 0, "IP:  " + ip);
    oledDrawTextLine(4, 0, "DNS: " + dns);
    oledDrawTextLine(5, 0, "Cas: " + currentDstLabel());
    oledDrawTextLine(6, 0, "Za klic: " + String(cachedPending) + " | OK: " + String(cachedDone));
    if (lastCallerBanner.length()) oledDrawTextLine(7, 0, "Zadnji: " + lastCallerBanner);
  }
  oledFlush();
}

String buildBleStatusJson() {
  refreshTodayStatsCache(false);
  String ip = apMode ? WiFi.softAPIP().toString() : WiFi.localIP().toString();
  String dns = cfgHostname + ".local";
  return "{\"ip\":\"" + ip + "\",\"dns\":\"" + jsonEscape(dns) +
         "\",\"ap\":" + (apMode ? "true" : "false") +
         ",\"ssid\":\"" + jsonEscape(apMode ? "KlicLink-Setup" : WiFi.SSID()) +
         "\",\"pending\":" + String(cachedPending) + ",\"done\":" + String(cachedDone) +
         ",\"rstPin\":" + String(cfgResetPin) +
         ",\"rstPrompt\":" + String(cfgResetPromptSec) +
         ",\"rstHold\":" + String(cfgResetHoldSec) + "}";
}

String buildBleConfigJson() {
  return "{\"ev\":\"cfg\",\"ssid\":\"" + jsonEscape(cfgWifiSsid) +
         "\",\"rstPin\":" + String(cfgResetPin) +
         ",\"rstPrompt\":" + String(cfgResetPromptSec) +
         ",\"rstHold\":" + String(cfgResetHoldSec) + "}";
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

#if BLE_MODE_CORE4
// ---------------- BLE Core 4.0.0 (<BLE.h>) ----------------
void notifyBleStatus() {
  if (!statusChar) return;
  statusChar.setValue(buildBleStatusJson());
  if (bleClientConnected) statusChar.notify();
}

void notifyBleConfigJson(const String& payload) {
  if (!configChar) return;
  String msg = payload;
  if (!msg.endsWith("\n")) msg += "\n";
  for (size_t off = 0; off < msg.length(); off += 180) {
    String part = msg.substring(off, min(msg.length(), off + 180));
    configChar.setValue(part);
    if (bleClientConnected) configChar.notify();
    delay(20);
  }
}

template <typename T>
size_t bleCharLen(const T& c) {
  if constexpr (requires { c.getLength(); }) return c.getLength();
  else if constexpr (requires { c.length(); }) return c.length();
  else return 0;
}

void setupBle() {
  bleMutex = xSemaphoreCreateMutex();
  BLE.begin(cfgDeviceName);
  BLE.setMTU(512);

  BLEServer server = BLE.createServer();
  server.onConnect([](BLEServer& s, const BLEConnInfo& conn) {
    bleClientConnected = true;
    Serial.println("[BLE] Android povezan");
  });
  server.onDisconnect([](BLEServer& s, const BLEConnInfo& conn, uint8_t reason) {
    bleClientConnected = false;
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
    const uint8_t* data = chr.getValue();
    size_t len = bleCharLen(chr);
    if (!data || len == 0) return;
    String chunk;
    chunk.reserve(len + 1);
    for (size_t i = 0; i < len; i++) chunk += (char)data[i];
    pushBleChunkSafe(chunk);
  });

  statusChar = service.createCharacteristic(statusUuid, BLEProperty::Read | BLEProperty::Notify, BLEPermission::ReadOpen);

  timeChar = service.createCharacteristic(timeUuid, BLEProperty::Write | BLEProperty::WriteNR, BLEPermission::WriteOpen);
  timeChar.onWrite([](BLECharacteristic& chr, const BLEConnInfo& conn) {
    const uint8_t* data = chr.getValue();
    size_t len = bleCharLen(chr);
    if (!data || len == 0) return;
    char buf[24];
    size_t copyLen = (len < sizeof(buf) - 1) ? len : (sizeof(buf) - 1);
    memcpy(buf, data, copyLen);
    buf[copyLen] = '\0';
    long long epoch = atoll(buf);
    if (epoch > 1700000000) pendingTimeSync = epoch;
  });

  configChar = service.createCharacteristic(
    cfgUuid,
    BLEProperty::Read | BLEProperty::Notify | BLEProperty::Write | BLEProperty::WriteNR,
    BLEPermission::ReadOpen | BLEPermission::WriteOpen
  );
  configChar.onWrite([](BLECharacteristic& chr, const BLEConnInfo& conn) {
    const uint8_t* data = chr.getValue();
    size_t len = bleCharLen(chr);
    if (!data || len == 0) return;
    String chunk;
    chunk.reserve(len + 1);
    for (size_t i = 0; i < len; i++) chunk += (char)data[i];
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

#elif BLE_MODE_NIMBLE
// ---------------- BLE NimBLE-Arduino (1.4.x / 2.x) ----------------
void notifyBleStatus() {
  if (!pStatusChar) return;
  pStatusChar->setValue(buildBleStatusJson().c_str());
  if (bleClientConnected) pStatusChar->notify();
}

void notifyBleConfigJson(const String& payload) {
  if (!pConfigChar) return;
  String msg = payload;
  if (!msg.endsWith("\n")) msg += "\n";
  for (size_t off = 0; off < msg.length(); off += 180) {
    String part = msg.substring(off, min(msg.length(), off + 180));
    pConfigChar->setValue(part.c_str());
    if (bleClientConnected) pConfigChar->notify();
    delay(20);
  }
}

class ServerCallbacks : public NimBLEServerCallbacks {
#ifdef NIMBLE_V2
  void onConnect(NimBLEServer* s, NimBLEConnInfo& info) override { bleClientConnected = true; }
  void onDisconnect(NimBLEServer* s, NimBLEConnInfo& info, int reason) override {
    bleClientConnected = false; NimBLEDevice::startAdvertising();
  }
#else
  void onConnect(NimBLEServer* s) override { bleClientConnected = true; }
  void onDisconnect(NimBLEServer* s) override {
    bleClientConnected = false; NimBLEDevice::startAdvertising();
  }
#endif
};

class CallWriteCallbacks : public NimBLECharacteristicCallbacks {
#ifdef NIMBLE_V2
  void onWrite(NimBLECharacteristic* pChar, NimBLEConnInfo& info) override {
#else
  void onWrite(NimBLECharacteristic* pChar) override {
#endif
    pushBleChunkSafe(String(pChar->getValue().c_str()));
  }
};

class TimeWriteCallbacks : public NimBLECharacteristicCallbacks {
#ifdef NIMBLE_V2
  void onWrite(NimBLECharacteristic* pChar, NimBLEConnInfo& info) override {
#else
  void onWrite(NimBLECharacteristic* pChar) override {
#endif
    long long epoch = atoll(String(pChar->getValue().c_str()).c_str());
    if (epoch > 1700000000) pendingTimeSync = epoch;
  }
};

class ConfigWriteCallbacks : public NimBLECharacteristicCallbacks {
#ifdef NIMBLE_V2
  void onWrite(NimBLECharacteristic* pChar, NimBLEConnInfo& info) override {
#else
  void onWrite(NimBLECharacteristic* pChar) override {
#endif
    pushBleCfgChunkSafe(String(pChar->getValue().c_str()));
  }
};

void setupBle() {
  bleMutex = xSemaphoreCreateMutex();
  NimBLEDevice::init(cfgDeviceName.c_str());
  NimBLEServer* pServer = NimBLEDevice::createServer();
  pServer->setCallbacks(new ServerCallbacks());
  NimBLEService* pService = pServer->createService(SERVICE_UUID);
  pCallChar = pService->createCharacteristic(CHAR_CALL_UUID, NIMBLE_PROPERTY::WRITE | NIMBLE_PROPERTY::WRITE_NR);
  pCallChar->setCallbacks(new CallWriteCallbacks());
  pStatusChar = pService->createCharacteristic(CHAR_STATUS_UUID, NIMBLE_PROPERTY::READ | NIMBLE_PROPERTY::NOTIFY);
  pTimeChar = pService->createCharacteristic(CHAR_TIME_UUID, NIMBLE_PROPERTY::WRITE | NIMBLE_PROPERTY::WRITE_NR);
  pTimeChar->setCallbacks(new TimeWriteCallbacks());
  pConfigChar = pService->createCharacteristic(CHAR_CONFIG_UUID, NIMBLE_PROPERTY::READ | NIMBLE_PROPERTY::NOTIFY | NIMBLE_PROPERTY::WRITE | NIMBLE_PROPERTY::WRITE_NR);
  pConfigChar->setCallbacks(new ConfigWriteCallbacks());
  pService->start();
  NimBLEAdvertising* pAdv = NimBLEDevice::getAdvertising();
  pAdv->addServiceUUID(SERVICE_UUID);
#ifdef NIMBLE_V2
  pAdv->enableScanResponse(true);
#else
  pAdv->setScanResponse(true);
#endif
  NimBLEDevice::startAdvertising();
  notifyBleStatus();
  pConfigChar->setValue(buildBleConfigJson().c_str());
}

#else
// ---------------- BLE klasicni Bluedroid (<BLEDevice.h>) ----------------
void notifyBleStatus() {
  if (!pStatusChar) return;
  pStatusChar->setValue(buildBleStatusJson().c_str());
  if (bleClientConnected) pStatusChar->notify();
}

void notifyBleConfigJson(const String& payload) {
  if (!pConfigChar) return;
  String msg = payload;
  if (!msg.endsWith("\n")) msg += "\n";
  for (size_t off = 0; off < msg.length(); off += 180) {
    String part = msg.substring(off, min(msg.length(), off + 180));
    pConfigChar->setValue(part.c_str());
    if (bleClientConnected) pConfigChar->notify();
    delay(20);
  }
}

class ServerCallbacks : public BLEServerCallbacks {
  void onConnect(BLEServer*) { bleClientConnected = true; }
  void onDisconnect(BLEServer* s) { bleClientConnected = false; s->getAdvertising()->start(); }
};

class CallWriteCallbacks : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic* pChar) { pushBleChunkSafe(String(pChar->getValue().c_str())); }
};

class TimeWriteCallbacks : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic* pChar) {
    long long epoch = atoll(String(pChar->getValue().c_str()).c_str());
    if (epoch > 1700000000) pendingTimeSync = epoch;
  }
};

class ConfigWriteCallbacks : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic* pChar) { pushBleCfgChunkSafe(String(pChar->getValue().c_str())); }
};

void setupBle() {
  bleMutex = xSemaphoreCreateMutex();
  BLEDevice::init(cfgDeviceName.c_str());
  BLEServer* pServer = BLEDevice::createServer();
  pServer->setCallbacks(new ServerCallbacks());
  BLEService* pService = pServer->createService(SERVICE_UUID);
  pCallChar = pService->createCharacteristic(CHAR_CALL_UUID, BLECharacteristic::PROPERTY_WRITE | BLECharacteristic::PROPERTY_WRITE_NR);
  pCallChar->setCallbacks(new CallWriteCallbacks());
  pStatusChar = pService->createCharacteristic(CHAR_STATUS_UUID, BLECharacteristic::PROPERTY_READ | BLECharacteristic::PROPERTY_NOTIFY);
  pStatusChar->addDescriptor(new BLE2902());
  pTimeChar = pService->createCharacteristic(CHAR_TIME_UUID, BLECharacteristic::PROPERTY_WRITE | BLECharacteristic::PROPERTY_WRITE_NR);
  pTimeChar->setCallbacks(new TimeWriteCallbacks());
  pConfigChar = pService->createCharacteristic(CHAR_CONFIG_UUID, BLECharacteristic::PROPERTY_READ | BLECharacteristic::PROPERTY_NOTIFY | BLECharacteristic::PROPERTY_WRITE | BLECharacteristic::PROPERTY_WRITE_NR);
  pConfigChar->addDescriptor(new BLE2902());
  pConfigChar->setCallbacks(new ConfigWriteCallbacks());
  pService->start();
  BLEAdvertising* pAdv = BLEDevice::getAdvertising();
  pAdv->addServiceUUID(SERVICE_UUID);
  pAdv->setScanResponse(true);
  BLEDevice::startAdvertising();
  notifyBleStatus();
  pConfigChar->setValue(buildBleConfigJson().c_str());
}
#endif

// ---------------- WiFi, mDNS & Hostname ----------------
void startApMode() {
  apMode = true;
  WiFi.mode(WIFI_AP_STA);
  WiFi.softAP("KlicLink-Setup");
  delay(200);
  dnsServer.start(53, "*", WiFi.softAPIP());
  Serial.print("[WiFi] Setup AP zagnan na ");
  Serial.println(WiFi.softAPIP());
}

bool connectToSavedWifi() {
  if (!cfgWifiSsid.length()) return false;
  apMode = false;
  dnsServer.stop();
  WiFi.mode(WIFI_STA);
  WiFi.setHostname(cfgHostname.c_str());
  WiFi.begin(cfgWifiSsid.c_str(), cfgWifiPass.c_str());
  unsigned long start = millis();
  while (WiFi.status() != WL_CONNECTED && millis() - start < 12000) {
    delay(250);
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
    return true;
  }
  Serial.println("[WiFi] Povezava ni uspela, preklop na Setup AP");
  return false;
}

// ---------------- Spletni vmesnik HTML ----------------
const char INDEX_HTML[] PROGMEM = R"rawliteral(<!DOCTYPE html>
<html lang="sl">
<head>
<meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>KlicLink ESP32-C3</title>
<style>
:root{--bg:#0b1220;--card:#111b2e;--card2:#16233b;--text:#e6edf7;--muted:#8aa0bd;--border:#223250;--accent:#22d3ee;--ok:#10b981;--warn:#f59e0b;--err:#f43f5e;--done-row:#232833;--done-text:#7e8796}
body.light{--bg:#f2f6fb;--card:#fff;--card2:#f8fafc;--text:#0f172a;--muted:#64748b;--border:#dbe3ef;--accent:#0284c7;--ok:#059669;--warn:#d97706;--err:#e11d48;--done-row:#e5e7eb;--done-text:#6b7280}
*{box-sizing:border-box}body{margin:0;font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;background:var(--bg);color:var(--text);font-size:14px}
body.compact{font-size:12px}body.large{font-size:16px}
header{display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:12px;padding:14px 20px;background:var(--card);border-bottom:1px solid var(--border);position:sticky;top:0;z-index:10}
.brand{display:flex;align-items:center;gap:10px;font-weight:700;font-size:18px}.sub{font-size:12px;color:var(--muted);font-weight:500}
.dot{width:10px;height:10px;border-radius:50%;background:var(--ok);box-shadow:0 0 8px var(--ok)}
.nav{display:flex;gap:8px;flex-wrap:wrap}
.btn{background:var(--card2);color:var(--text);border:1px solid var(--border);padding:8px 13px;border-radius:10px;cursor:pointer;font-weight:600;font-size:13px}
.btn.primary{background:var(--accent);color:#04121d;border-color:var(--accent)}.btn.danger{border-color:var(--err);color:var(--err)}
.toolbar{display:flex;flex-wrap:wrap;gap:10px;align-items:center;padding:12px 20px;background:var(--card2);border-bottom:1px solid var(--border)}
input,select{background:var(--bg);color:var(--text);border:1px solid var(--border);padding:8px 10px;border-radius:8px;font-size:13px}
.split{display:grid;grid-template-columns:1fr 1fr;gap:16px;padding:16px 20px}@media(max-width:960px){.split{grid-template-columns:1fr}}
.pane{background:var(--card);border:1px solid var(--border);border-radius:14px;overflow:hidden;display:flex;flex-direction:column;min-height:420px}
.pane-head{display:flex;justify-content:space-between;align-items:center;padding:12px 16px;border-bottom:1px solid var(--border);background:var(--card2)}
.pane-title{font-weight:700;font-size:15px;display:flex;align-items:center;gap:8px}
.badge{padding:2px 9px;border-radius:999px;font-size:12px;font-weight:700}.badge.todo{background:rgba(245,158,11,.2);color:var(--warn)}.badge.done{background:rgba(16,185,129,.2);color:var(--ok)}
.table-wrap{overflow:auto;flex:1}table{width:100%;border-collapse:collapse}
th,td{padding:10px 12px;text-align:left;border-bottom:1px solid var(--border);white-space:nowrap}
th{font-size:11px;text-transform:uppercase;color:var(--muted);background:var(--card2);position:sticky;top:0}
tr.done-row{background:var(--done-row)!important;color:var(--done-text)!important}tr.done-row a{color:var(--done-text)!important}
.type-tag{padding:2px 7px;border-radius:6px;font-size:11px;font-weight:700}
.t-missed{background:rgba(244,63,94,.18);color:var(--err)}.t-incoming{background:rgba(34,211,238,.18);color:var(--accent)}.t-outgoing{background:rgba(16,185,129,.18);color:var(--ok)}
.mono{font-family:ui-monospace,SFMono-Regular,Menlo,monospace}.cb{width:18px;height:18px;accent-color:var(--accent);cursor:pointer}
.section{display:none;padding:20px;max-width:980px;margin:0 auto}.section.active{display:block}
.card{background:var(--card);border:1px solid var(--border);border-radius:14px;padding:18px;margin-bottom:16px}
.grid2{display:grid;grid-template-columns:1fr 1fr;gap:12px}@media(max-width:700px){.grid2{grid-template-columns:1fr}}
.wifi-item{display:flex;justify-content:space-between;align-items:center;padding:10px 12px;border:1px solid var(--border);border-radius:10px;margin-bottom:8px;cursor:pointer}
.empty{padding:36px;text-align:center;color:var(--muted)}a.tel{color:var(--accent);text-decoration:none;font-weight:600;cursor:pointer}a.tel:hover{text-decoration:underline}
.dial-btn{background:rgba(16,185,129,.16);color:var(--ok);border:1px solid rgba(16,185,129,.35);border-radius:7px;padding:3px 8px;font-size:12px;font-weight:600;cursor:pointer;margin-left:8px}
</style></head><body>
<header>
  <div><div class="brand"><span class="dot"></span><span id="devTitle">KlicLink ESP32-C3</span></div><div class="sub" id="netBanner">DNS: kliclink.local</div></div>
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
    <input type="text" id="searchBox" placeholder="Išči številko ali ime..." oninput="renderTables()" style="min-width:200px">
    <button class="btn primary" onclick="exportCsv()">Izvozi CSV (Excel)</button>
    <button class="btn" onclick="loadCalls()">Osveži</button>
    <span id="statusInfo" style="margin-left:auto;color:var(--muted);font-size:12px">Realni čas</span>
  </div>
  <div class="split">
    <div class="pane"><div class="pane-head"><div class="pane-title">Še potrebno poklicati <span id="todoCount" class="badge todo">0</span></div></div>
      <div class="table-wrap"><table><thead><tr><th></th><th>Številka</th><th>Klicatelj</th><th>Vrsta</th><th>Čas</th><th>Trajanje</th></tr></thead><tbody id="todoBody"></tbody></table></div></div>
    <div class="pane"><div class="pane-head"><div class="pane-title">Opravljeno (sivo) <span id="doneCount" class="badge done">0</span></div></div>
      <div class="table-wrap"><table><thead><tr><th></th><th>Številka</th><th>Klicatelj</th><th>Vrsta</th><th>Čas</th><th>Poklicano ob</th></tr></thead><tbody id="doneBody"></tbody></table></div></div>
  </div>
</div>
<div id="tab-logs" class="section"><div class="card"><h3>Dnevne CSV datoteke na ESP32-C3</h3><div id="logsList"></div></div></div>
<div id="tab-wifi" class="section"><div class="card">
  <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:12px"><h3 style="margin:0">Samodejno skeniranje WiFi</h3><button class="btn primary" onclick="scanWifi()">Skeniraj</button></div>
  <div id="wifiList"></div>
  <div class="grid2" style="margin-top:12px"><div><label>SSID<br><input id="wifiSsid" style="width:100%"></label></div><div><label>Geslo<br><input id="wifiPass" type="password" style="width:100%"></label></div></div>
  <div style="margin-top:12px"><button class="btn primary" onclick="saveWifi()">Shrani in poveži</button><span id="wifiMsg" style="margin-left:10px;color:var(--accent)"></span></div>
</div></div>
<div id="tab-settings" class="section">
  <div class="card"><h3>Naprava, DNS, Časovni pas (DST) in OLED zaslon</h3>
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
      <div><label>Pisava tabele<br><select id="cfgFont" style="width:100%"><option value="compact">Kompaktna</option><option value="normal">Normalna</option><option value="large">Velika</option></select></label></div>
      <div><label>CSV ločilo<br><select id="cfgDelim" style="width:100%"><option value=";">Podpičje (;)</option><option value=",">Vejica (,)</option></select></label></div>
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
let allCalls=[],timer=null;
function todayISO(){const d=new Date();return new Date(d.getTime()-d.getTimezoneOffset()*60000).toISOString().slice(0,10);}
document.getElementById('datePick').value=todayISO();
function showTab(id,btn){
  document.querySelectorAll('.section').forEach(s=>s.classList.remove('active'));
  document.getElementById('tab-'+id).classList.add('active');
  document.querySelectorAll('header .btn').forEach(b=>b.classList.remove('primary'));
  if(btn)btn.classList.add('primary');
  if(id==='logs')loadLogs();if(id==='wifi')scanWifi();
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
  const rowNum=(c)=>`<a class="tel" href="tel:${escHtml(c.number)}" data-num="${escHtml(c.number)}" data-name="${escHtml(c.name)}" onclick="return dialFromElem(this,event)">${escHtml(c.number)}</a><button type="button" class="dial-btn" data-num="${escHtml(c.number)}" data-name="${escHtml(c.name)}" onclick="dialFromElem(this,event)" title="Pokliči na telefonu">📞 Pokliči</button>`;
  document.getElementById('todoBody').innerHTML=todo.length?todo.slice().reverse().map(c=>`<tr><td><input type="checkbox" class="cb" onchange="toggleCall('${escHtml(c.id)}',true)"></td><td class="mono">${rowNum(c)}</td><td>${escHtml(c.name)}</td><td>${typeBadge(c.type)}</td><td class="mono">${escHtml(c.datetime.slice(11))}</td><td class="mono">${fmtDur(c.duration)}</td></tr>`).join(''):'<tr><td colspan="6" class="empty">Ni čakajočih klicev.</td></tr>';
  document.getElementById('doneBody').innerHTML=done.length?done.slice().reverse().map(c=>`<tr class="done-row"><td><input type="checkbox" class="cb" checked onchange="toggleCall('${escHtml(c.id)}',false)"></td><td class="mono">${rowNum(c)}</td><td>${escHtml(c.name)}</td><td>${typeBadge(c.type)}</td><td class="mono">${escHtml(c.datetime.slice(11))}</td><td class="mono">${escHtml(c.calledBackAt||'')}</td></tr>`).join(''):'<tr><td colspan="6" class="empty">Ni označenih klicev.</td></tr>';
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
  setTimeout(()=>{st.style.color='var(--muted)';st.textContent='Realni čas';},5000);
  return false;
}
async function toggleCall(id,done){const d=document.getElementById('datePick').value||todayISO();await fetch('/api/toggle?date='+encodeURIComponent(d)+'&id='+encodeURIComponent(id)+'&done='+(done?1:0),{method:'POST'});loadCalls();}
function exportCsv(){window.location='/api/export?date='+encodeURIComponent(document.getElementById('datePick').value||todayISO());}
async function loadLogs(){const r=await fetch('/api/logs');const files=await r.json();document.getElementById('logsList').innerHTML=files.length?files.map(f=>`<div class="wifi-item"><div><strong>${f.name}</strong> (${f.size} B)</div><div style="display:flex;gap:8px"><a class="btn primary" href="/api/export?date=${f.date}" style="text-decoration:none">CSV</a><button class="btn danger" onclick="delLog('${f.date}')">Izbriši</button></div></div>`).join(''):'<div class="empty">Ni logov.</div>';}
async function delLog(d){if(!confirm('Izbrišem '+d+'?'))return;await fetch('/api/logs/delete?date='+encodeURIComponent(d),{method:'POST'});loadLogs();}
async function scanWifi(){document.getElementById('wifiList').innerHTML='Skeniram...';const r=await fetch('/api/wifi/scan');const nets=await r.json();document.getElementById('wifiList').innerHTML=nets.map(n=>`<div class="wifi-item" onclick="document.getElementById('wifiSsid').value='${n.ssid.replace(/'/g,"\\'")}'"><div><strong>${n.ssid}</strong> ${n.enc?'🔒':'🔓'}</div><div class="mono">${n.rssi} dBm</div></div>`).join('');}
async function saveWifi(){const ssid=document.getElementById('wifiSsid').value,pass=document.getElementById('wifiPass').value;const r=await fetch('/api/wifi/save',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({ssid,pass})});const res=await r.json();document.getElementById('wifiMsg').textContent=res.msg||'Shranjeno!';}
async function loadSettings(){
  const r=await fetch('/api/settings');const s=await r.json();
  document.getElementById('cfgName').value=s.deviceName;document.getElementById('cfgHost').value=s.hostname||'kliclink';
  document.getElementById('cfgTz').value=s.tzPosix||'CET-1CEST,M3.5.0,M10.5.0/3';
  document.getElementById('cfgOled').value=s.oledMode||'72x40';document.getElementById('cfgSda').value=s.oledSda??5;document.getElementById('cfgScl').value=s.oledScl??6;
  document.getElementById('cfgTheme').value=s.theme;document.getElementById('cfgAccent').value=s.accent;
  document.getElementById('cfgFont').value=s.fontSize;document.getElementById('cfgDelim').value=s.csvDelim;
  document.getElementById('cfgRstPrompt').value=s.resetPromptSec??3;document.getElementById('cfgRstHold').value=s.resetHoldSec??5;document.getElementById('cfgRstPin').value=s.resetPin??9;
  document.getElementById('wifiSsid').value=s.wifiSsid||'';
  document.getElementById('netBanner').textContent='DNS: http://'+(s.hostname||'kliclink')+'.local | IP: '+(s.ip||'')+' | '+(s.dstLabel||'');
  document.body.classList.toggle('light',s.theme==='light');document.body.classList.remove('compact','large');
  if(s.fontSize==='compact')document.body.classList.add('compact');if(s.fontSize==='large')document.body.classList.add('large');
  if(s.accent)document.documentElement.style.setProperty('--accent',s.accent);
  document.getElementById('devTitle').textContent=s.deviceName||'KlicLink ESP32-C3';
  if(timer)clearInterval(timer);timer=setInterval(loadCalls,Math.max(500,s.refreshMs||2000));
}
async function saveSettings(){
  const rp=parseInt(cfgRstPrompt.value);const rh=parseInt(cfgRstHold.value);const rpin=parseInt(cfgRstPin.value);
  const body={deviceName:cfgName.value,hostname:cfgHost.value,tzPosix:cfgTz.value,oledMode:cfgOled.value,oledSda:parseInt(cfgSda.value)||5,oledScl:parseInt(cfgScl.value)||6,theme:cfgTheme.value,accent:cfgAccent.value,fontSize:cfgFont.value,csvDelim:cfgDelim.value,resetPromptSec:isNaN(rp)?3:rp,resetHoldSec:isNaN(rh)?5:rh,resetPin:isNaN(rpin)?9:rpin};
  await fetch('/api/settings',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)});
  loadSettings();cfgMsg.textContent='Shranjeno!';setTimeout(()=>cfgMsg.textContent='',2500);
}
async function restoreBackup(){const f=restoreFile.files[0];if(!f)return;await fetch('/api/restore',{method:'POST',headers:{'Content-Type':'application/json'},body:await f.text()});loadSettings();}
async function factoryReset(){if(!confirm('Res želite izbrisati vse nastavitve, WiFi podatke in CSV dnevnike na ESP32-C3?'))return;await fetch('/api/factory_reset',{method:'POST'});alert('ESP32-C3 se ponastavlja in bo ponovno zagnan v AP KlicLink-Setup.');}
loadSettings().then(loadCalls);
</script></body></html>)rawliteral";

// ---------------- HTTP Handlers ----------------
void handleRoot() {
  server.send_P(200, "text/html; charset=utf-8", INDEX_HTML);
}

void handleCaptiveRedirect() {
  if (apMode) {
    server.sendHeader("Location", "http://" + WiFi.softAPIP().toString() + "/", true);
    server.send(302, "text/plain", "");
  } else {
    handleRoot();
  }
}

void handleApiCalls() {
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
  int n = WiFi.scanNetworks();
  String out = "[";
  for (int i = 0; i < n; i++) {
    if (i > 0) out += ",";
    out += "{\"ssid\":\"" + jsonEscape(WiFi.SSID(i)) + "\",\"rssi\":" + String(WiFi.RSSI(i)) +
           ",\"enc\":" + (WiFi.encryptionType(i) == WIFI_AUTH_OPEN ? "false" : "true") + "}";
  }
  out += "]";
  WiFi.scanDelete();
  server.send(200, "application/json; charset=utf-8", out);
}

void handleWifiSave() {
  String body = server.arg("plain");
  String ssid = extractJsonStr(body, "ssid");
  if (!ssid.length()) { server.send(400, "application/json", "{\"ok\":false}"); return; }
  cfgWifiSsid = ssid;
  cfgWifiPass = extractJsonStr(body, "pass");
  saveConfig();
  server.send(200, "application/json", "{\"ok\":true,\"msg\":\"Shranjeno, povezujem...\"}");
  delay(600);
  ESP.restart();
}

void handleGetSettings() {
  String ip = apMode ? WiFi.softAPIP().toString() : WiFi.localIP().toString();
  String j = "{";
  j += "\"wifiSsid\":\"" + jsonEscape(cfgWifiSsid) + "\",";
  j += "\"deviceName\":\"" + jsonEscape(cfgDeviceName) + "\",";
  j += "\"hostname\":\"" + jsonEscape(cfgHostname) + "\",";
  j += "\"ip\":\"" + ip + "\",";
  j += "\"tzPosix\":\"" + jsonEscape(cfgTzPosix) + "\",";
  j += "\"dstLabel\":\"" + jsonEscape(currentDstLabel()) + "\",";
  j += "\"oledMode\":\"" + jsonEscape(cfgOledMode) + "\",";
  j += "\"oledSda\":" + String(cfgOledSda) + ",";
  j += "\"oledScl\":" + String(cfgOledScl) + ",";
  j += "\"theme\":\"" + jsonEscape(cfgTheme) + "\",";
  j += "\"accent\":\"" + jsonEscape(cfgAccent) + "\",";
  j += "\"fontSize\":\"" + jsonEscape(cfgFontSize) + "\",";
  j += "\"csvDelim\":\"" + jsonEscape(cfgCsvDelim) + "\",";
  j += "\"refreshMs\":" + String(cfgRefreshMs) + ",";
  j += "\"resetPin\":" + String(cfgResetPin) + ",";
  j += "\"resetPromptSec\":" + String(cfgResetPromptSec) + ",";
  j += "\"resetHoldSec\":" + String(cfgResetHoldSec);
  j += "}";
  server.send(200, "application/json; charset=utf-8", j);
}

void handlePostSettings() {
  String body = server.arg("plain");
  String s;
  s = extractJsonStr(body, "deviceName"); if (s.length()) cfgDeviceName = s;
  s = extractJsonStr(body, "hostname"); if (s.length()) cfgHostname = s;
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
  s = extractJsonStr(body, "theme"); if (s.length()) cfgTheme = s;
  s = extractJsonStr(body, "accent"); if (s.length()) cfgAccent = s;
  s = extractJsonStr(body, "fontSize"); if (s.length()) cfgFontSize = s;
  s = extractJsonStr(body, "csvDelim"); if (s == ";" || s == ",") cfgCsvDelim = s;
  saveConfig();
  applyTimezone();
  initOled();
  updateOledDisplay();
  notifyBleStatus();
  notifyBleConfigJson(buildBleConfigJson());
  server.send(200, "application/json", "{\"ok\":true}");
}

void handleBackup() {
  File f = SPIFFS.open("/config.json", "r");
  String data = f ? f.readString() : "{}";
  if (f) f.close();
  server.sendHeader("Content-Disposition", "attachment; filename=\"kliclink_backup.json\"");
  server.send(200, "application/json; charset=utf-8", data);
}

void handleRestore() {
  String body = server.arg("plain");
  File f = SPIFFS.open("/config.json", "w");
  if (f) { f.print(body); f.close(); }
  loadConfig();
  initOled();
  updateOledDisplay();
  notifyBleStatus();
  server.send(200, "application/json", "{\"ok\":true}");
}

void handleFactoryReset() {
  server.send(200, "application/json", "{\"ok\":true}");
  delay(350);
  performFactoryResetAndRestart();
}

void handleApiDial() {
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
  updateOledDisplay();
  server.send(200, "application/json; charset=utf-8", "{\"ok\":true,\"msg\":\"Klic poslan na telefon: " + jsonEscape(num) + "\"}");
}

void processBleConfigCommand(const String& json) {
  String cmd = extractJsonStr(json, "cmd");
  if (cmd == "wifi_scan") {
    int n = WiFi.scanNetworks();
    String out = "{\"ev\":\"wifi\",\"nets\":[";
    int added = 0;
    for (int i = 0; i < n && added < 10; i++) {
      String ssid = WiFi.SSID(i);
      if (!ssid.length()) continue;
      if (out.length() > 420) break;
      if (added > 0) out += ",";
      out += "{\"s\":\"" + jsonEscape(ssid) + "\",\"r\":" + String(WiFi.RSSI(i)) +
             ",\"e\":" + (WiFi.encryptionType(i) == WIFI_AUTH_OPEN ? "false" : "true") + "}";
      added++;
    }
    out += "]}";
    WiFi.scanDelete();
    notifyBleConfigJson(out);
  } else if (cmd == "wifi_set") {
    String ssid = extractJsonStr(json, "ssid");
    if (!ssid.length()) {
      notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":false,\"msg\":\"SSID ne sme biti prazen.\"}");
      return;
    }
    cfgWifiSsid = ssid;
    cfgWifiPass = extractJsonStr(json, "pass");
    saveConfig();
    notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":true,\"msg\":\"WiFi shranjen, ponovni zagon ESP32...\"}");
    delay(600);
    ESP.restart();
  } else if (cmd == "set_reset") {
    int rp = (int)extractJsonLong(json, "pin", cfgResetPin);
    int rpr = (int)extractJsonLong(json, "promptSec", cfgResetPromptSec);
    int rhl = (int)extractJsonLong(json, "holdSec", cfgResetHoldSec);
    if (rp >= 0 && rp <= 21) cfgResetPin = rp;
    if (rpr >= 0 && rpr <= 30) cfgResetPromptSec = rpr;
    if (rhl >= 1 && rhl <= 30) cfgResetHoldSec = rhl;
    saveConfig();
    notifyBleStatus();
    notifyBleConfigJson(buildBleConfigJson());
    notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":true,\"msg\":\"Casovniki ponastavitve shranjeni na ESP32.\"}");
  } else if (cmd == "get_cfg") {
    notifyBleConfigJson(buildBleConfigJson());
  } else if (cmd == "factory_reset") {
    notifyBleConfigJson("{\"ev\":\"ack\",\"ok\":true,\"msg\":\"Ponastavljam ESP32 in cistim spomin...\"}");
    delay(400);
    performFactoryResetAndRestart();
  }
}

// ---------------- Arduino Setup & Loop ----------------
void setup() {
  Serial.begin(115200);
  delay(250);
  Serial.println("\n=== KlicLink ESP32-C3 ===");

  if (SPIFFS.begin(true)) {
    loadConfig();
    refreshTodayStatsCache(true);
  }
  initOled();
  checkBootFactoryReset();
  if (!connectToSavedWifi()) startApMode();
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
  server.on("/api/backup", HTTP_GET, handleBackup);
  server.on("/api/restore", HTTP_POST, handleRestore);
  server.on("/api/factory_reset", HTTP_POST, handleFactoryReset);
  server.on("/api/dial", HTTP_POST, handleApiDial);
  server.onNotFound(handleCaptiveRedirect);
  server.begin();
}

void loop() {
  if (apMode) dnsServer.processNextRequest();
  server.handleClient();

  if (pendingTimeSync > 0) {
    struct timeval tv = { (time_t)pendingTimeSync, 0 };
    settimeofday(&tv, nullptr);
    applyTimezone();
    pendingTimeSync = 0;
    refreshTodayStatsCache(true);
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
      if (pkt.length() > 0) upsertCallFromJson(pkt);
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

  if (millis() - lastStatusNotifyMs > 10000) {
    lastStatusNotifyMs = millis();
    notifyBleStatus();
  }
  if (millis() - lastOledRefreshMs > 3000) {
    lastOledRefreshMs = millis();
    updateOledDisplay();
  }
}
