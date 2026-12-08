/*
 * KlicLink ESP32-C3 - Nativna ESP-IDF v4.x (C) koda (main.c)
 * ===========================================================
 * Namenjeno neposredni uporabi v ESP-IDF 4.x (VS Code / idf.py).
 * Vključuje:
 * - NimBLE / Bluedroid BLE GATT strežnik (UUID-ji enaki kot v Android KlicLink)
 * - I2C SSD1306 mali OLED zaslon (BLE, WiFi, IP, DNS kliclink.local, število klicev)
 * - mDNS (http://kliclink.local) + DHCP hostname
 * - POSIX TZ z samodejnim zimskim/letnim časom (CET-1CEST,M3.5.0,M10.5.0/3)
 * - SPIFFS/LittleFS shranjevanje dnevnih CSV datotek + HTTP strežnik (esp_http_server)
 *
 * CMakeLists.txt komponente (idf_component_register):
 *   REQUIRES nvs_flash esp_wifi esp_netif esp_event esp_http_server spiffs mdns driver bt lwip
 * menuconfig (sdkconfig):
 *   - Enable Bluetooth -> NimBLE (CONFIG_BT_ENABLED=y, CONFIG_BT_NIMBLE_ENABLED=y)
 *   - Partition Table -> Single factory app, large SPIFFS ali custom CSV s SPIFFS/LittleFS
 */

#include <stdio.h>
#include <string.h>
#include <stdlib.h>
#include <time.h>
#include <sys/time.h>
#include <sys/stat.h>
#include <dirent.h>

#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "freertos/event_groups.h"
#include "esp_system.h"
#include "esp_log.h"
#include "nvs_flash.h"
#include "nvs.h"
#include "esp_netif.h"
#include "esp_event.h"
#include "esp_wifi.h"
#include "esp_spiffs.h"
#include "esp_http_server.h"
#include "esp_sntp.h"
#include "mdns.h"
#include "driver/i2c.h"
#include "driver/gpio.h"

#include "esp_nimble_hci.h"
#include "nimble/nimble_port.h"
#include "nimble/nimble_port_freertos.h"
#include "host/ble_hs.h"
#include "services/gap/ble_svc_gap.h"
#include "services/gatt/ble_svc_gatt.h"

static const char *TAG = "KlicLinkIDF4";

// I2C pini za mali OLED zaslon na ESP32-C3 (prilagodite po potrebi: 5/6 ali 8/9)
#define OLED_I2C_PORT   I2C_NUM_0
#define OLED_SDA_PIN    5
#define OLED_SCL_PIN    6
#define OLED_ADDR       0x3C
#define OLED_IS_72X40   1   // 1 = 0.42" 72x40 mini OLED, 0 = 0.96" 128x64 OLED

// Privzeti časovni pas: Slovenija (samodejni zimski/letni čas)
#define DEFAULT_TZ_POSIX "CET-1CEST,M3.5.0,M10.5.0/3"
#define DEFAULT_HOSTNAME "kliclink"

static bool g_ble_connected = false;
static bool g_wifi_connected = false;
static bool g_ap_mode = false;
static char g_ip_str[32] = "0.0.0.0";
static char g_ssid[33] = "";
static char g_pass[65] = "";
static char g_hostname[32] = DEFAULT_HOSTNAME;
static char g_tz[64] = DEFAULT_TZ_POSIX;
static int g_reset_pin = 9;
static int g_reset_prompt_sec = 3;
static int g_reset_hold_sec = 5;
static int g_sms_enabled = 0;
static char g_sms_num[32] = "";
static int g_sms_inc_sender = 1;
static char g_sms_filter[64] = "";
static uint8_t g_oled_buf[128 * 8];
static uint16_t g_status_val_handle = 0;

// ---------------- Časovni pas (DST) ----------------
static void apply_tz(void) {
    setenv("TZ", g_tz, 1);
    tzset();
}

static void get_today_str(char *buf, size_t len) {
    apply_tz();
    time_t now = time(NULL);
    struct tm tm_info;
    localtime_r(&now, &tm_info);
    snprintf(buf, len, "%04d-%02d-%02d", tm_info.tm_year + 1900, tm_info.tm_mon + 1, tm_info.tm_mday);
}

static void format_dt(time_t ts, char *buf, size_t len) {
    apply_tz();
    struct tm tm_info;
    localtime_r(&ts, &tm_info);
    snprintf(buf, len, "%04d-%02d-%02d %02d:%02d:%02d",
             tm_info.tm_year + 1900, tm_info.tm_mon + 1, tm_info.tm_mday,
             tm_info.tm_hour, tm_info.tm_min, tm_info.tm_sec);
}

// ---------------- I2C OLED SSD1306 ----------------
static const uint8_t FONT5X7[][5] = {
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

static void oled_cmd(uint8_t c) {
    uint8_t pkt[2] = {0x00, c};
    i2c_master_write_to_device(OLED_I2C_PORT, OLED_ADDR, pkt, 2, pdMS_TO_TICKS(50));
}

static void oled_init(void) {
    i2c_config_t conf = {
        .mode = I2C_MODE_MASTER,
        .sda_io_num = OLED_SDA_PIN,
        .scl_io_num = OLED_SCL_PIN,
        .sda_pullup_en = GPIO_PULLUP_ENABLE,
        .scl_pullup_en = GPIO_PULLUP_ENABLE,
        .master.clk_speed = 400000
    };
    i2c_param_config(OLED_I2C_PORT, &conf);
    i2c_driver_install(OLED_I2C_PORT, conf.mode, 0, 0, 0);
    const uint8_t seq[] = {0xAE,0xD5,0x80,0xA8,0x3F,0xD3,0x00,0x40,0x8D,0x14,0x20,0x02,0xA1,0xC8,0xDA,0x12,0x81,0xCF,0xD9,0xF1,0xDB,0x40,0xA4,0xA6,0xAF};
    for (size_t i = 0; i < sizeof(seq); i++) oled_cmd(seq[i]);
}

static void oled_draw_line(int page, const char *txt) {
    int x = 0;
    for (int i = 0; txt[i] && x < 122; i++) {
        char c = txt[i];
        if (c < 32 || c > 122) c = '?';
        for (int col = 0; col < 5; col++) g_oled_buf[page * 128 + x++] = FONT5X7[c - 32][col];
        g_oled_buf[page * 128 + x++] = 0x00;
    }
}

static void oled_refresh(void) {
    memset(g_oled_buf, 0, sizeof(g_oled_buf));
    apply_tz();
    time_t now = time(NULL);
    struct tm tm_info;
    localtime_r(&now, &tm_info);
    char l0[24], l1[24], l2[24], l3[24], l4[24];
    snprintf(l0, sizeof(l0), "%s %02d:%02d", g_ble_connected ? "BLE:OK" : "BLE:--", tm_info.tm_hour, tm_info.tm_min);
    snprintf(l1, sizeof(l1), "%s", g_ap_mode ? "AP:Setup" : (g_wifi_connected ? g_ssid : "WiFi:..."));
    snprintf(l2, sizeof(l2), "%s", g_ip_str);
    snprintf(l3, sizeof(l3), "%s.local", g_hostname);
    snprintf(l4, sizeof(l4), "%s", (tm_info.tm_isdst > 0) ? "DST:Letni" : "DST:Zimski");

    oled_draw_line(0, l0);
    oled_draw_line(1, l1);
    oled_draw_line(2, l2);
    oled_draw_line(3, l3);
    oled_draw_line(4, l4);

    int pages = OLED_IS_72X40 ? 5 : 8;
    int col_off = OLED_IS_72X40 ? 28 : 0;
    int width = OLED_IS_72X40 ? 72 : 128;
    int page_off = OLED_IS_72X40 ? 3 : 0;
    for (int p = 0; p < pages; p++) {
        oled_cmd(0xB0 + p + page_off);
        oled_cmd(0x00 + (col_off & 0x0F));
        oled_cmd(0x10 + ((col_off >> 4) & 0x0F));
        uint8_t pkt[1 + 128];
        pkt[0] = 0x40;
        memcpy(&pkt[1], &g_oled_buf[p * 128], width);
        i2c_master_write_to_device(OLED_I2C_PORT, OLED_ADDR, pkt, 1 + width, pdMS_TO_TICKS(50));
    }
}

static void oled_show_msg(const char *l0, const char *l1, const char *l2, const char *l3, const char *l4) {
    memset(g_oled_buf, 0, sizeof(g_oled_buf));
    oled_draw_line(0, l0); oled_draw_line(1, l1); oled_draw_line(2, l2); oled_draw_line(3, l3); oled_draw_line(4, l4);
    int pages = OLED_IS_72X40 ? 5 : 8;
    int col_off = OLED_IS_72X40 ? 28 : 0;
    int width = OLED_IS_72X40 ? 72 : 128;
    int page_off = OLED_IS_72X40 ? 3 : 0;
    for (int p = 0; p < pages; p++) {
        oled_cmd(0xB0 + p + page_off);
        oled_cmd(0x00 + (col_off & 0x0F));
        oled_cmd(0x10 + ((col_off >> 4) & 0x0F));
        uint8_t pkt[1 + 128];
        pkt[0] = 0x40;
        memcpy(&pkt[1], &g_oled_buf[p * 128], width);
        i2c_master_write_to_device(OLED_I2C_PORT, OLED_ADDR, pkt, 1 + width, pdMS_TO_TICKS(50));
    }
}

static void load_nvs_cfg(void) {
    nvs_handle_t h;
    if (nvs_open("kliclink", NVS_READONLY, &h) == ESP_OK) {
        size_t l = sizeof(g_ssid); nvs_get_str(h, "ssid", g_ssid, &l);
        l = sizeof(g_pass); nvs_get_str(h, "pass", g_pass, &l);
        int32_t v = 0;
        if (nvs_get_i32(h, "rst_pin", &v) == ESP_OK && v >= 0 && v <= 21) g_reset_pin = v;
        if (nvs_get_i32(h, "rst_prompt", &v) == ESP_OK && v >= 0 && v <= 30) g_reset_prompt_sec = v;
        if (nvs_get_i32(h, "rst_hold", &v) == ESP_OK && v >= 1 && v <= 30) g_reset_hold_sec = v;
        if (nvs_get_i32(h, "sms_en", &v) == ESP_OK) g_sms_enabled = (v != 0);
        if (nvs_get_i32(h, "sms_inc", &v) == ESP_OK) g_sms_inc_sender = (v != 0);
        l = sizeof(g_sms_num); nvs_get_str(h, "sms_num", g_sms_num, &l);
        l = sizeof(g_sms_filter); nvs_get_str(h, "sms_flt", g_sms_filter, &l);
        nvs_close(h);
    }
}

static void save_nvs_cfg(void) {
    nvs_handle_t h;
    if (nvs_open("kliclink", NVS_READWRITE, &h) == ESP_OK) {
        nvs_set_str(h, "ssid", g_ssid);
        nvs_set_str(h, "pass", g_pass);
        nvs_set_i32(h, "rst_pin", g_reset_pin);
        nvs_set_i32(h, "rst_prompt", g_reset_prompt_sec);
        nvs_set_i32(h, "rst_hold", g_reset_hold_sec);
        nvs_set_i32(h, "sms_en", g_sms_enabled);
        nvs_set_i32(h, "sms_inc", g_sms_inc_sender);
        nvs_set_str(h, "sms_num", g_sms_num);
        nvs_set_str(h, "sms_flt", g_sms_filter);
        nvs_commit(h);
        nvs_close(h);
    }
}

static void factory_reset_and_restart(void) {
    oled_show_msg("BRISEM...", "Cistim NVS", "in SPIFFS", "spomin", "");
    nvs_flash_erase();
    esp_spiffs_format(NULL);
    oled_show_msg("PONASTAV.", "Ponovni", "zagon...", "", "");
    vTaskDelay(pdMS_TO_TICKS(1500));
    esp_restart();
}

static void check_boot_reset(void) {
    if (g_reset_prompt_sec <= 0 || g_reset_hold_sec <= 0) return;
    gpio_reset_pin((gpio_num_t)g_reset_pin);
    gpio_set_direction((gpio_num_t)g_reset_pin, GPIO_MODE_INPUT);
    gpio_set_pull_mode((gpio_num_t)g_reset_pin, GPIO_PULLUP_ONLY);

    bool pressed = false;
    for (int s = g_reset_prompt_sec; s > 0 && !pressed; s--) {
        char l2[20], l3[20];
        snprintf(l2, sizeof(l2), "GPIO%d", g_reset_pin);
        snprintf(l3, sizeof(l3), "Cakam: %ds", s);
        oled_show_msg("RESET?", "Pritisni", l2, l3, "drzi gumb");
        for (int t = 0; t < 20; t++) {
            if (gpio_get_level((gpio_num_t)g_reset_pin) == 0) {
                vTaskDelay(pdMS_TO_TICKS(40));
                if (gpio_get_level((gpio_num_t)g_reset_pin) == 0) { pressed = true; break; }
            }
            vTaskDelay(pdMS_TO_TICKS(50));
        }
    }
    if (!pressed) return;

    int elapsed_ms = 0;
    int target_ms = g_reset_hold_sec * 1000;
    while (gpio_get_level((gpio_num_t)g_reset_pin) == 0 && elapsed_ms < target_ms) {
        int rem = (target_ms - elapsed_ms + 999) / 1000;
        char l2[20];
        snprintf(l2, sizeof(l2), "  %d s", rem);
        oled_show_msg("DRZI GUMB!", "Reset cez:", l2, "Ne spusti", "");
        vTaskDelay(pdMS_TO_TICKS(100));
        elapsed_ms += 100;
    }
    if (elapsed_ms < target_ms) {
        oled_show_msg("Preklicano", "Zagon...", "", "", "");
        vTaskDelay(pdMS_TO_TICKS(700));
        return;
    }
    oled_show_msg("SPUSTI GUMB", "ZDAJ!", "Za reset", "spomina", "");
    while (gpio_get_level((gpio_num_t)g_reset_pin) == 0) vTaskDelay(pdMS_TO_TICKS(30));
    factory_reset_and_restart();
}

// ---------------- Dnevna CSV baza (SPIFFS) ----------------
static void save_call_json(const char *json) {
    // Enostavno izluščanje polj in shranjevanje v /spiffs/YYYY-MM-DD.csv
    char date_str[16];
    get_today_str(date_str, sizeof(date_str));
    char path[48];
    snprintf(path, sizeof(path), "/spiffs/%s.csv", date_str);
    FILE *f = fopen(path, "a");
    if (!f) return;
    char dt[24];
    format_dt(time(NULL), dt, sizeof(dt));
    fprintf(f, "%s;%s\n", dt, json);
    fclose(f);
    ESP_LOGI(TAG, "Shranjen klic v %s", path);
}

// ---------------- NimBLE GATT Strežnik ----------------
// UUID: 4fafc201-1fb5-459e-8fcc-c5c9c331914b (v obratnem vrstnem redu za NimBLE)
static const ble_uuid128_t UUID_SVC = BLE_UUID128_INIT(0x4b,0x91,0x31,0xc3,0xc9,0xc5,0xcc,0x8f,0x9e,0x45,0xb5,0x1f,0x01,0xc2,0xfc,0x4f);
static const ble_uuid128_t UUID_CHR_CALL = BLE_UUID128_INIT(0xa8,0x26,0x1b,0x36,0x07,0xea,0xf5,0xb7,0x88,0x46,0xe1,0x36,0x3e,0x48,0xb5,0xbe);
static const ble_uuid128_t UUID_CHR_STAT = BLE_UUID128_INIT(0xa8,0x26,0x1b,0x36,0x07,0xea,0xf5,0xb7,0x88,0x46,0xe1,0x36,0x3f,0x48,0xb5,0xbe);
static const ble_uuid128_t UUID_CHR_TIME = BLE_UUID128_INIT(0xa8,0x26,0x1b,0x36,0x07,0xea,0xf5,0xb7,0x88,0x46,0xe1,0x36,0x40,0x48,0xb5,0xbe);

static char g_rx_buf[512];
static int g_rx_len = 0;

static int gatt_cb(uint16_t conn_handle, uint16_t attr_handle, struct ble_gatt_access_ctxt *ctxt, void *arg) {
    int op = (int)(intptr_t)arg;
    if (op == 1 && ctxt->op == BLE_GATT_ACCESS_OP_WRITE_CHR) {
        int len = OS_MBUF_PKTLEN(ctxt->om);
        if (g_rx_len + len < (int)sizeof(g_rx_buf) - 1) {
            os_mbuf_copydata(ctxt->om, 0, len, g_rx_buf + g_rx_len);
            g_rx_len += len;
            g_rx_buf[g_rx_len] = '\0';
            if (strchr(g_rx_buf, '\n') || (g_rx_buf[0] == '{' && g_rx_buf[g_rx_len - 1] == '}')) {
                save_call_json(g_rx_buf);
                g_rx_len = 0;
            }
        } else { g_rx_len = 0; }
        return 0;
    } else if (op == 2 && ctxt->op == BLE_GATT_ACCESS_OP_READ_CHR) {
        char st[200];
        snprintf(st, sizeof(st),
                 "{\"ip\":\"%s\",\"dns\":\"%s.local\",\"ap\":%s,\"ssid\":\"%s\",\"pending\":0,\"done\":0,\"rstPin\":%d,\"rstPrompt\":%d,\"rstHold\":%d}",
                 g_ip_str, g_hostname, g_ap_mode ? "true" : "false", g_ssid, g_reset_pin, g_reset_prompt_sec, g_reset_hold_sec);
        os_mbuf_append(ctxt->om, st, strlen(st));
        return 0;
    } else if (op == 3 && ctxt->op == BLE_GATT_ACCESS_OP_WRITE_CHR) {
        char tb[24] = {0};
        int len = OS_MBUF_PKTLEN(ctxt->om);
        if (len > 0 && len < 23) {
            os_mbuf_copydata(ctxt->om, 0, len, tb);
            struct timeval tv = { (time_t)atoll(tb), 0 };
            settimeofday(&tv, NULL);
            apply_tz();
        }
        return 0;
    }
    return BLE_ATT_ERR_UNLIKELY;
}

static const struct ble_gatt_svc_def gatt_svcs[] = {
    {
        .type = BLE_GATT_SVC_TYPE_PRIMARY,
        .uuid = &UUID_SVC.u,
        .characteristics = (struct ble_gatt_chr_def[]) {
            { .uuid = &UUID_CHR_CALL.u, .access_cb = gatt_cb, .arg = (void*)1, .flags = BLE_GATT_CHR_F_WRITE | BLE_GATT_CHR_F_WRITE_NO_RSP },
            { .uuid = &UUID_CHR_STAT.u, .access_cb = gatt_cb, .arg = (void*)2, .val_handle = &g_status_val_handle, .flags = BLE_GATT_CHR_F_READ | BLE_GATT_CHR_F_NOTIFY },
            { .uuid = &UUID_CHR_TIME.u, .access_cb = gatt_cb, .arg = (void*)3, .flags = BLE_GATT_CHR_F_WRITE | BLE_GATT_CHR_F_WRITE_NO_RSP },
            { 0 }
        }
    },
    { 0 }
};

static int ble_gap_cb(struct ble_gap_event *ev, void *arg);
static void ble_adv_start(void) {
    struct ble_gap_adv_params adv = { .conn_mode = BLE_GAP_CONN_MODE_UND, .disc_mode = BLE_GAP_DISC_MODE_GEN };
    struct ble_hs_adv_fields fields = {0};
    fields.flags = BLE_HS_ADV_F_DISC_GEN | BLE_HS_ADV_F_BREDR_UNSUP;
    fields.name = (uint8_t *)"KlicLink-ESP32C3";
    fields.name_len = strlen("KlicLink-ESP32C3");
    fields.name_is_complete = 1;
    ble_gap_adv_set_fields(&fields);
    ble_gap_adv_start(BLE_OWN_ADDR_PUBLIC, NULL, BLE_HS_FOREVER, &adv, ble_gap_cb, NULL);
}

static int ble_gap_cb(struct ble_gap_event *ev, void *arg) {
    if (ev->type == BLE_GAP_EVENT_CONNECT) g_ble_connected = (ev->connect.status == 0);
    else if (ev->type == BLE_GAP_EVENT_DISCONNECT) { g_ble_connected = false; ble_adv_start(); }
    oled_refresh();
    return 0;
}

static void on_ble_sync(void) { ble_adv_start(); }
static void nimble_task(void *p) { nimble_port_run(); nimble_port_freertos_deinit(); }

// ---------------- HTTP Strežnik (IDF 4.x esp_http_server) ----------------
static esp_err_t http_root(httpd_req_t *req) {
    char html[768];
    snprintf(html, sizeof(html),
             "<!DOCTYPE html><html><meta charset='utf-8'><body>"
             "<h2>KlicLink ESP32-C3 (IDF 4.x)</h2>"
             "<p>IP: %s | DNS: http://%s.local</p>"
             "<p>SMS posredovanje: %s -> %s</p>"
             "<p><a href='/export'>Prenesi danasnji CSV</a> | <a href='/api/settings'>Nastavitve JSON</a></p>"
             "</body></html>",
             g_ip_str, g_hostname, g_sms_enabled ? "VKLOPLJENO" : "IZKLOPLJENO", g_sms_num);
    return httpd_resp_send(req, html, HTTPD_RESP_USE_STRLEN);
}

static esp_err_t http_settings_get(httpd_req_t *req) {
    char json[384];
    snprintf(json, sizeof(json),
             "{\"wifiSsid\":\"%s\",\"ip\":\"%s\",\"resetPin\":%d,\"resetPromptSec\":%d,\"resetHoldSec\":%d,"
             "\"smsFwdEnabled\":%s,\"smsFwdNum\":\"%s\",\"smsIncludeSender\":%s,\"smsFilter\":\"%s\"}",
             g_ssid, g_ip_str, g_reset_pin, g_reset_prompt_sec, g_reset_hold_sec,
             g_sms_enabled ? "true" : "false", g_sms_num, g_sms_inc_sender ? "true" : "false", g_sms_filter);
    httpd_resp_set_type(req, "application/json; charset=utf-8");
    return httpd_resp_send(req, json, HTTPD_RESP_USE_STRLEN);
}

static esp_err_t http_export(httpd_req_t *req) {
    char d[16], path[48];
    get_today_str(d, sizeof(d));
    snprintf(path, sizeof(path), "/spiffs/%s.csv", d);
    FILE *f = fopen(path, "r");
    httpd_resp_set_type(req, "text/csv; charset=utf-8");
    if (!f) return httpd_resp_sendstr(req, "\xEF\xBB\xBFPrazno\n");
    char buf[256];
    httpd_resp_send_chunk(req, "\xEF\xBB\xBF", 3);
    while (fgets(buf, sizeof(buf), f)) httpd_resp_send_chunk(req, buf, strlen(buf));
    fclose(f);
    return httpd_resp_send_chunk(req, NULL, 0);
}

static void start_http_server(void) {
    httpd_config_t cfg = HTTPD_DEFAULT_CONFIG();
    httpd_handle_t srv = NULL;
    if (httpd_start(&srv, &cfg) == ESP_OK) {
        httpd_uri_t u1 = { .uri = "/", .method = HTTP_GET, .handler = http_root };
        httpd_uri_t u2 = { .uri = "/export", .method = HTTP_GET, .handler = http_export };
        httpd_uri_t u3 = { .uri = "/api/settings", .method = HTTP_GET, .handler = http_settings_get };
        httpd_register_uri_handler(srv, &u1);
        httpd_register_uri_handler(srv, &u2);
        httpd_register_uri_handler(srv, &u3);
    }
}

// ---------------- WiFi + mDNS + SNTP ----------------
static void wifi_evt(void *arg, esp_event_base_t base, int32_t id, void *data) {
    if (base == WIFI_EVENT && id == WIFI_EVENT_STA_START) esp_wifi_connect();
    else if (base == WIFI_EVENT && id == WIFI_EVENT_STA_DISCONNECTED) { g_wifi_connected = false; esp_wifi_connect(); }
    else if (base == IP_EVENT && id == IP_EVENT_STA_GOT_IP) {
        ip_event_got_ip_t *e = (ip_event_got_ip_t *)data;
        snprintf(g_ip_str, sizeof(g_ip_str), IPSTR, IP2STR(&e->ip_info.ip));
        g_wifi_connected = true;
        g_ap_mode = false;
        mdns_init();
        mdns_hostname_set(g_hostname);
        mdns_service_add(NULL, "_http", "_tcp", 80, NULL, 0);
        sntp_setoperatingmode(SNTP_OPMODE_POLL);
        sntp_setservername(0, "pool.ntp.org");
        sntp_init();
        oled_refresh();
    }
}

void app_main(void) {
    nvs_flash_init();
    load_nvs_cfg();
    apply_tz();
    esp_vfs_spiffs_conf_t sc = { .base_path = "/spiffs", .partition_label = NULL, .max_files = 5, .format_if_mount_failed = true };
    esp_vfs_spiffs_register(&sc);
    oled_init();
    check_boot_reset();

    esp_netif_init();
    esp_event_loop_create_default();
    esp_netif_t *sta = esp_netif_create_default_wifi_sta();
    esp_netif_set_hostname(sta, g_hostname);
    wifi_init_config_t wcfg = WIFI_INIT_CONFIG_DEFAULT();
    esp_wifi_init(&wcfg);
    esp_event_handler_register(WIFI_EVENT, ESP_EVENT_ANY_ID, &wifi_evt, NULL);
    esp_event_handler_register(IP_EVENT, IP_EVENT_STA_GOT_IP, &wifi_evt, NULL);

    wifi_config_t wc = {0};
    if (strlen(g_ssid) > 0) {
        strncpy((char *)wc.sta.ssid, g_ssid, sizeof(wc.sta.ssid));
        strncpy((char *)wc.sta.password, g_pass, sizeof(wc.sta.password));
        esp_wifi_set_mode(WIFI_MODE_STA);
        esp_wifi_set_config(WIFI_IF_STA, &wc);
    } else {
        g_ap_mode = true;
        strncpy((char *)wc.ap.ssid, "KlicLink-Setup", sizeof(wc.ap.ssid));
        wc.ap.max_connection = 4;
        wc.ap.authmode = WIFI_AUTH_OPEN;
        snprintf(g_ip_str, sizeof(g_ip_str), "192.168.4.1");
        esp_wifi_set_mode(WIFI_MODE_AP);
        esp_wifi_set_config(WIFI_IF_AP, &wc);
    }
    esp_wifi_start();
    start_http_server();

    esp_nimble_hci_and_controller_init();
    nimble_port_init();
    ble_hs_cfg.sync_cb = on_ble_sync;
    ble_svc_gap_init();
    ble_svc_gatt_init();
    ble_gatts_count_cfg(gatt_svcs);
    ble_gatts_add_svcs(gatt_svcs);
    ble_svc_gap_device_name_set("KlicLink-ESP32C3");
    nimble_port_freertos_init(nimble_task);

    while (1) {
        oled_refresh();
        vTaskDelay(pdMS_TO_TICKS(3000));
    }
}
