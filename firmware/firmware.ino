
#include <Arduino.h>
#include "Adafruit_TinyUSB.h"

#include "USB.h"

#include "esp_mac.h"

#include <WiFi.h>
#include <Preferences.h>

#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLEUtils.h>
#include <BLE2902.h>

static const char* FIRMWARE_VERSION = "0.0.1";

static const uint8_t TOUCH_REPORT_ID = 1;
static const uint8_t TOUCH_FEATURE_MAX_REPORT_ID = 2;
static const uint8_t TOUCH_FEATURE_THQA_REPORT_ID = 3;
static const uint16_t HID_LOGICAL_MAX = 32767;
static const uint8_t TOUCH_MAX_FINGERS = 2;

static const uint8_t KEYBOARD_REPORT_ID = 1;
static const uint8_t CONSUMER_REPORT_ID = 2;

static const uint8_t CONSUMER_BIT_VOL_DOWN = 0x01;
static const uint8_t CONSUMER_BIT_VOL_UP   = 0x02;
static const uint8_t CONSUMER_BIT_POWER    = 0x04;
static const uint8_t CONSUMER_BIT_PLAY     = 0x08;
static const uint8_t CONSUMER_BIT_AC_HOME  = 0x10;
static const uint8_t CONSUMER_BIT_AC_BACK  = 0x20;
static const uint8_t CONSUMER_BITS_SCREENSHOT = CONSUMER_BIT_VOL_DOWN | CONSUMER_BIT_POWER;

static const uint16_t TCP_PORT = 8765;
static const int SWIPE_STEP_MS = 16;
static const int MAX_SWIPE_MS = 5000;
static const int MAX_DELAY_MS = 10000;

static const char* NUS_SERVICE_UUID = "6E400001-B5A3-F393-E0A9-E50E24DCCA9E";
static const char* NUS_RX_CHAR_UUID = "6E400002-B5A3-F393-E0A9-E50E24DCCA9E";
static const char* NUS_TX_CHAR_UUID = "6E400003-B5A3-F393-E0A9-E50E24DCCA9E";

static const uint8_t TOUCH_REPORT_DESCRIPTOR[] = {
    0x05, 0x0D,
    0x09, 0x04,
    0xA1, 0x01,
    0x85, TOUCH_REPORT_ID,

    0x09, 0x22,
    0xA1, 0x02,
    0x09, 0x42,
    0x09, 0x32,
    0x15, 0x00, 0x25, 0x01,
    0x75, 0x01, 0x95, 0x02, 0x81, 0x02,
    0x75, 0x06, 0x95, 0x01, 0x81, 0x03,
    0x09, 0x51,
    0x75, 0x08, 0x95, 0x01,
    0x15, 0x00, 0x25, 0x7F, 0x81, 0x02,
    0x05, 0x01,
    0x09, 0x30,
    0x15, 0x00, 0x26, 0xFF, 0x7F,
    0x35, 0x00, 0x46, 0x00, 0x0A,
    0x55, 0x0E, 0x65, 0x11,
    0x75, 0x10, 0x95, 0x01, 0x81, 0x02,
    0x09, 0x31,
    0x46, 0x00, 0x0A,
    0x81, 0x02,
    0xC0,

    0x05, 0x0D,
    0x09, 0x22,
    0xA1, 0x02,
    0x09, 0x42,
    0x09, 0x32,
    0x15, 0x00, 0x25, 0x01,
    0x75, 0x01, 0x95, 0x02, 0x81, 0x02,
    0x75, 0x06, 0x95, 0x01, 0x81, 0x03,
    0x09, 0x51,
    0x75, 0x08, 0x95, 0x01,
    0x15, 0x00, 0x25, 0x7F, 0x81, 0x02,
    0x05, 0x01,
    0x09, 0x30,
    0x15, 0x00, 0x26, 0xFF, 0x7F,
    0x35, 0x00, 0x46, 0x00, 0x0A,
    0x55, 0x0E, 0x65, 0x11,
    0x75, 0x10, 0x95, 0x01, 0x81, 0x02,
    0x09, 0x31,
    0x46, 0x00, 0x0A,
    0x81, 0x02,
    0xC0,

    0x05, 0x0D,
    0x55, 0x0C,
    0x66, 0x01, 0x10,
    0x47, 0xFF, 0xFF, 0x00, 0x00,
    0x27, 0xFF, 0xFF, 0x00, 0x00,
    0x75, 0x10, 0x95, 0x01, 0x09, 0x56,
    0x81, 0x02,

    0x09, 0x54,
    0x25, 0x7F,
    0x75, 0x08, 0x95, 0x01, 0x81, 0x02,

    0x85, TOUCH_FEATURE_MAX_REPORT_ID,
    0x09, 0x55,
    0x25, 0x02,
    0xB1, 0x02,

    0x06, 0x00, 0xFF,
    0x85, TOUCH_FEATURE_THQA_REPORT_ID,
    0x09, 0xC5,
    0x15, 0x00, 0x26, 0xFF, 0x00,
    0x75, 0x08, 0x96, 0x00, 0x01,
    0xB1, 0x02,
    0xC0,
};

static const uint8_t KEYBOARD_REPORT_DESCRIPTOR[] = {
    0x05, 0x01,
    0x09, 0x06,
    0xA1, 0x01,
    0x85, KEYBOARD_REPORT_ID,
    0x05, 0x07,
    0x19, 0xE0,
    0x29, 0xE7,
    0x15, 0x00,
    0x25, 0x01,
    0x75, 0x01,
    0x95, 0x08,
    0x81, 0x02,
    0x75, 0x08,
    0x95, 0x01,
    0x81, 0x03,
    0x05, 0x08,
    0x19, 0x01,
    0x29, 0x05,
    0x75, 0x01,
    0x95, 0x05,
    0x91, 0x02,
    0x75, 0x03,
    0x95, 0x01,
    0x91, 0x03,
    0x05, 0x07,
    0x19, 0x00,
    0x29, 0xFF,
    0x15, 0x00,
    0x25, 0xFF,
    0x75, 0x08,
    0x95, 0x06,
    0x81, 0x00,
    0xC0,

    0x05, 0x0C,
    0x09, 0x01,
    0xA1, 0x01,
    0x85, CONSUMER_REPORT_ID,
    0x15, 0x00,
    0x25, 0x01,
    0x75, 0x01,
    0x95, 0x06,
    0x09, 0xEA,
    0x09, 0xE9,
    0x09, 0x30,
    0x09, 0xCD,
    0x0A, 0x23, 0x02,
    0x0A, 0x24, 0x02,
    0x81, 0x02,
    0x75, 0x02,
    0x95, 0x01,
    0x81, 0x03,
    0xC0,
};

Adafruit_USBD_HID usb_touch;
Adafruit_USBD_HID usb_keyboard;

Adafruit_USBD_HID usb_uuid;

static const uint8_t UUID_FEATURE_REPORT_ID = 0x20;
static const uint8_t UUID_FEATURE_SIZE = 40;
static const uint8_t UUID_REPORT_DESCRIPTOR[] = {
  0x06, 0x00, 0xFF,
  0x09, 0x01,
  0xA1, 0x01,
  0x85, UUID_FEATURE_REPORT_ID,
  0x15, 0x00,
  0x26, 0xFF, 0x00,
  0x75, 0x08,
  0x09, 0x01,
  0x95, 0x01,
  0x81, 0x02,
  0x09, 0x02,
  0x95, UUID_FEATURE_SIZE,
  0xB1, 0x02,
  0xC0
};

static char g_uuid[40] = "";

static int g_screen_w = 1080;
static int g_screen_h = 2424;
static uint32_t g_session_start_us = 0;

static char g_sn[13] = "";

static void compute_sn() {
  uint8_t mac[6] = {0};
  esp_efuse_mac_get_default(mac);
  snprintf(g_sn, sizeof(g_sn),
           "%02X%02X%02X%02X%02X%02X",
           mac[0], mac[1], mac[2], mac[3], mac[4], mac[5]);
}

struct FingerState {
  bool active;
  bool releasing;
  uint8_t contact_id;
  uint16_t hx;
  uint16_t hy;
};
static FingerState g_fingers[TOUCH_MAX_FINGERS] = {{false, false, 0, 0, 0}, {false, false, 0, 0, 0}};

static Preferences g_prefs;
static WiFiServer g_tcp_server(TCP_PORT);
static WiFiClient g_tcp_client;
static String g_tcp_buf;
static bool g_wifi_connecting = false;
static bool g_tcp_server_started = false;
static bool g_tcp_client_greeted = false;

static BLEServer* g_ble_server = nullptr;
static BLECharacteristic* g_ble_tx_char = nullptr;
static bool g_ble_advertising = false;
static volatile bool g_ble_connected = false;
static String g_ble_buf;

class BlePrint : public Print {
public:
  size_t write(uint8_t b) override { return write(&b, 1); }
  size_t write(const uint8_t* buf, size_t n) override {
    if (g_ble_tx_char == nullptr || !g_ble_connected) return 0;
    const size_t kChunk = 180;
    size_t sent = 0;
    while (sent < n) {
      size_t chunk = (n - sent) < kChunk ? (n - sent) : kChunk;
      g_ble_tx_char->setValue((uint8_t*)buf + sent, chunk);
      g_ble_tx_char->notify();
      sent += chunk;
      delay(8);
    }
    return n;
  }
};
static BlePrint g_ble_print;

static uint16_t to_logical(int px, int screen_px) {
  if (screen_px <= 0) return 0;
  if (px < 0) px = 0;
  if (px >= screen_px) px = screen_px - 1;
  uint32_t scaled = (uint32_t)px * HID_LOGICAL_MAX / (uint32_t)screen_px;
  if (scaled > HID_LOGICAL_MAX) scaled = HID_LOGICAL_MAX;
  return (uint16_t)scaled;
}

static uint16_t scan_time_100us() {
  uint32_t now = micros() - g_session_start_us;
  return (uint16_t)((now / 100) & 0xFFFF);
}

static volatile bool s_ever_mounted = false;

static inline bool usb_ready() {
  bool m = TinyUSBDevice.mounted();
  if (m) s_ever_mounted = true;
  return m;
}

static inline bool usb_safe_to_send() {
  if (TinyUSBDevice.mounted()) { s_ever_mounted = true; return true; }
  return s_ever_mounted;
}

static int send_attempts(bool force_release) {
  return force_release ? 100 : 5;
}

static bool touch_send_state(bool force_release = false) {
  if (force_release ? !usb_safe_to_send() : !usb_ready()) return false;
  uint8_t report[15];

  uint8_t count = 0;
  for (int i = 0; i < TOUCH_MAX_FINGERS; i++) {
    if (g_fingers[i].active || g_fingers[i].releasing) count++;
  }
  for (int i = 0; i < TOUCH_MAX_FINGERS; i++) {
    uint8_t base = i * 6;
    if (g_fingers[i].active) {
      report[base + 0] = 0x03;
    } else {
      report[base + 0] = 0x00;
    }
    report[base + 1] = g_fingers[i].contact_id;
    report[base + 2] = g_fingers[i].hx & 0xFF;
    report[base + 3] = (g_fingers[i].hx >> 8) & 0xFF;
    report[base + 4] = g_fingers[i].hy & 0xFF;
    report[base + 5] = (g_fingers[i].hy >> 8) & 0xFF;
  }
  uint16_t st = scan_time_100us();
  report[12] = st & 0xFF;
  report[13] = (st >> 8) & 0xFF;
  report[14] = count;
  int attempts = send_attempts(force_release);
  for (int attempt = 0; attempt < attempts; attempt++) {
    if (usb_touch.sendReport(TOUCH_REPORT_ID, report, sizeof(report))) {
      for (int i = 0; i < TOUCH_MAX_FINGERS; i++) g_fingers[i].releasing = false;
      return true;
    }
    delay(2);
  }
  return false;
}

static bool touch_set_finger(uint8_t slot, bool active, uint8_t contact_id,
                              uint16_t hx, uint16_t hy, bool force_release = false) {
  if (slot >= TOUCH_MAX_FINGERS) return false;
  if (!active && g_fingers[slot].active) g_fingers[slot].releasing = true;
  else g_fingers[slot].releasing = false;
  g_fingers[slot].active = active;
  g_fingers[slot].contact_id = contact_id;
  g_fingers[slot].hx = hx;
  g_fingers[slot].hy = hy;
  return touch_send_state(force_release);
}

static bool keyboard_send(uint8_t modifier, const uint8_t keys[6],
                          bool force_release = false) {
  if (force_release ? !usb_safe_to_send() : !usb_ready()) return false;
  uint8_t report[8];
  report[0] = modifier;
  report[1] = 0;
  for (int i = 0; i < 6; i++) report[2 + i] = keys[i];
  int attempts = send_attempts(force_release);
  for (int attempt = 0; attempt < attempts; attempt++) {
    if (usb_keyboard.sendReport(KEYBOARD_REPORT_ID, report, sizeof(report))) return true;
    delay(2);
  }
  return false;
}

static bool keyboard_release_all(bool force_release = true) {
  uint8_t keys[6] = {0, 0, 0, 0, 0, 0};
  return keyboard_send(0, keys, force_release);
}

static bool consumer_send(uint8_t bits, bool force_release = false) {
  if (force_release ? !usb_safe_to_send() : !usb_ready()) return false;

  uint8_t report[1] = { (uint8_t)(bits & 0x3F) };
  int attempts = send_attempts(force_release);
  for (int attempt = 0; attempt < attempts; attempt++) {
    if (usb_keyboard.sendReport(CONSUMER_REPORT_ID, report, sizeof(report))) return true;
    delay(2);
  }
  return false;
}

static uint8_t ascii_to_usage(char c, bool* shift) {
  *shift = false;
  if (c >= 'a' && c <= 'z') return 0x04 + (c - 'a');
  if (c >= 'A' && c <= 'Z') { *shift = true; return 0x04 + (c - 'A'); }
  if (c >= '1' && c <= '9') return 0x1E + (c - '1');
  if (c == '0') return 0x27;
  if (c == ' ') return 0x2C;
  if (c == '\n' || c == '\r') return 0x28;
  if (c == '\t') return 0x2B;
  if (c == '\b') return 0x2A;
  if (c == '-') return 0x2D;
  if (c == '_') { *shift = true; return 0x2D; }
  if (c == '=') return 0x2E;
  if (c == '+') { *shift = true; return 0x2E; }
  if (c == '[') return 0x2F;
  if (c == '{') { *shift = true; return 0x2F; }
  if (c == ']') return 0x30;
  if (c == '}') { *shift = true; return 0x30; }
  if (c == '\\') return 0x31;
  if (c == '|') { *shift = true; return 0x31; }
  if (c == ';') return 0x33;
  if (c == ':') { *shift = true; return 0x33; }
  if (c == '\'') return 0x34;
  if (c == '"') { *shift = true; return 0x34; }
  if (c == '`') return 0x35;
  if (c == '~') { *shift = true; return 0x35; }
  if (c == ',') return 0x36;
  if (c == '<') { *shift = true; return 0x36; }
  if (c == '.') return 0x37;
  if (c == '>') { *shift = true; return 0x37; }
  if (c == '/') return 0x38;
  if (c == '?') { *shift = true; return 0x38; }
  if (c == '!') { *shift = true; return 0x1E; }
  if (c == '@') { *shift = true; return 0x1F; }
  if (c == '#') { *shift = true; return 0x20; }
  if (c == '$') { *shift = true; return 0x21; }
  if (c == '%') { *shift = true; return 0x22; }
  if (c == '^') { *shift = true; return 0x23; }
  if (c == '&') { *shift = true; return 0x24; }
  if (c == '*') { *shift = true; return 0x25; }
  if (c == '(') { *shift = true; return 0x26; }
  if (c == ')') { *shift = true; return 0x27; }
  return 0;
}

class Tokens {
public:
  explicit Tokens(char* buf) : cursor_(buf) {}
  char* next() {
    while (*cursor_ == ' ' || *cursor_ == '\t') cursor_++;
    if (*cursor_ == '\0') return nullptr;
    char* start = cursor_;
    while (*cursor_ != '\0' && *cursor_ != ' ' && *cursor_ != '\t') cursor_++;
    if (*cursor_ != '\0') *cursor_++ = '\0';
    return start;
  }
  char* take_rest() {
    while (*cursor_ == ' ' || *cursor_ == '\t') cursor_++;
    return cursor_;
  }
private:
  char* cursor_;
};

static int parse_int(const char* s, int fallback = 0) {
  if (s == nullptr || *s == '\0') return fallback;
  return atoi(s);
}

static int parse_hex_or_int(const char* s, int fallback = 0) {
  if (s == nullptr || *s == '\0') return fallback;
  if (s[0] == '0' && (s[1] == 'x' || s[1] == 'X')) return (int)strtol(s, nullptr, 16);
  return atoi(s);
}

static void ok(Print& out, const char* cmd) {
  out.printf("ok %s\n", cmd);
}

static void ok_kv(Print& out, const char* cmd, const char* fmt, ...) {
  out.printf("ok %s ", cmd);
  char buf[160];
  va_list args;
  va_start(args, fmt);
  vsnprintf(buf, sizeof(buf), fmt, args);
  va_end(args);
  out.println(buf);
}

static void err(Print& out, const char* cmd, const char* reason) {
  out.printf("err %s %s\n", cmd, reason);
}

static uint16_t touch_get_report(uint8_t report_id, hid_report_type_t report_type,
                                  uint8_t* buffer, uint16_t reqlen) {
  if (report_type != HID_REPORT_TYPE_FEATURE) return 0;
  if (report_id == TOUCH_FEATURE_MAX_REPORT_ID) {
    if (reqlen < 1) return 0;
    buffer[0] = 2;
    return 1;
  }
  if (report_id == TOUCH_FEATURE_THQA_REPORT_ID) {
    uint16_t n = reqlen < 256 ? reqlen : 256;
    memset(buffer, 0, n);
    return n;
  }
  return 0;
}

static uint16_t uuid_get_report(uint8_t report_id, hid_report_type_t report_type,
                                uint8_t* buffer, uint16_t reqlen) {
  if (report_type != HID_REPORT_TYPE_FEATURE) return 0;
  if (report_id != UUID_FEATURE_REPORT_ID) return 0;
  uint16_t n = reqlen < UUID_FEATURE_SIZE ? reqlen : UUID_FEATURE_SIZE;
  memset(buffer, 0, n);
  size_t ulen = strnlen(g_uuid, sizeof(g_uuid));
  if (ulen > n) ulen = n;
  memcpy(buffer, g_uuid, ulen);
  return n;
}

static void handle_cmd(char* line, Print& out);

class BleServerCallbacks : public BLEServerCallbacks {
  void onConnect(BLEServer*) override {
    g_ble_connected = true;
    g_ble_buf = "";
    delay(50);
    g_ble_print.printf("ready %s\n", FIRMWARE_VERSION);
  }
  void onDisconnect(BLEServer*) override {
    g_ble_connected = false;
    BLEDevice::startAdvertising();
  }
};

class BleRxCallbacks : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic* chr) override {
    std::string raw = chr->getValue();
    for (size_t i = 0; i < raw.size(); i++) {
      char c = raw[i];
      if (c == '\n') {
        if (g_ble_buf.length() > 0) {
          char line[256];
          size_t copy = g_ble_buf.length();
          if (copy >= sizeof(line)) copy = sizeof(line) - 1;
          memcpy(line, g_ble_buf.c_str(), copy);
          line[copy] = '\0';
          handle_cmd(line, g_ble_print);
        }
        g_ble_buf = "";
      } else if (c != '\r') {
        if (g_ble_buf.length() < 255) {
          g_ble_buf += c;
        } else {
          g_ble_buf = "";
          g_ble_print.printf("err _ overflow size=%u\n", 255);
        }
      }
    }
  }
};

static void start_ble() {
  if (g_ble_server == nullptr) {
    BLEDevice::init("android-control");
    g_ble_server = BLEDevice::createServer();
    g_ble_server->setCallbacks(new BleServerCallbacks());

    BLEService* svc = g_ble_server->createService(NUS_SERVICE_UUID);

    g_ble_tx_char = svc->createCharacteristic(
        NUS_TX_CHAR_UUID,
        BLECharacteristic::PROPERTY_NOTIFY);
    g_ble_tx_char->addDescriptor(new BLE2902());

    BLECharacteristic* rx = svc->createCharacteristic(
        NUS_RX_CHAR_UUID,
        BLECharacteristic::PROPERTY_WRITE | BLECharacteristic::PROPERTY_WRITE_NR);
    rx->setCallbacks(new BleRxCallbacks());

    svc->start();

    BLEAdvertising* adv = BLEDevice::getAdvertising();
    adv->addServiceUUID(NUS_SERVICE_UUID);
    adv->setScanResponse(true);
  }
  BLEDevice::startAdvertising();
  g_ble_advertising = true;
}

static void stop_ble() {
  if (!g_ble_advertising) return;
  BLEDevice::stopAdvertising();
  g_ble_advertising = false;
}

static void try_connect_wifi(const char* ssid, const char* password) {
  WiFi.disconnect(true, true);
  WiFi.mode(WIFI_STA);
  WiFi.setSleep(false);
  WiFi.begin(ssid, password);
  g_wifi_connecting = true;
  g_tcp_server_started = false;
}

static void start_wifi_from_prefs() {
  String ssid = g_prefs.getString("wifi_ssid", "");
  String pw = g_prefs.getString("wifi_pw", "");
  if (ssid.length() == 0) return;
  Serial.printf("wifi auto-connect ssid=%s\n", ssid.c_str());
  try_connect_wifi(ssid.c_str(), pw.c_str());
}

static void poll_wifi_state() {
  if (g_wifi_connecting) {
    wl_status_t st = WiFi.status();
    if (st == WL_CONNECTED) {
      g_wifi_connecting = false;
      if (!g_tcp_server_started) {
        g_tcp_server.begin();
        g_tcp_server.setNoDelay(true);
        g_tcp_server_started = true;
      }
      Serial.printf("wifi connected ssid=%s ip=%s tcp=%u\n",
                    WiFi.SSID().c_str(),
                    WiFi.localIP().toString().c_str(),
                    TCP_PORT);
    } else if (st == WL_CONNECT_FAILED || st == WL_NO_SSID_AVAIL) {
      g_wifi_connecting = false;
      Serial.printf("wifi connect failed state=%d\n", (int)st);
    }
  }
}

static void poll_tcp() {
  if (!g_tcp_server_started) return;
  if (!g_tcp_client || !g_tcp_client.connected()) {
    g_tcp_client = g_tcp_server.accept();
    if (g_tcp_client) {
      g_tcp_client.setNoDelay(true);
      g_tcp_client_greeted = false;
      g_tcp_buf = "";
    }
  }
  if (g_tcp_client) {
    if (!g_tcp_client_greeted) {
      g_tcp_client.printf("ready %s\n", FIRMWARE_VERSION);
      g_tcp_client_greeted = true;
    }
    while (g_tcp_client.available()) {
      char c = g_tcp_client.read();
      if (c == '\n') {
        if (g_tcp_buf.length() > 0) {
          char line[256];
          size_t copy = g_tcp_buf.length();
          if (copy >= sizeof(line)) copy = sizeof(line) - 1;
          memcpy(line, g_tcp_buf.c_str(), copy);
          line[copy] = '\0';
          handle_cmd(line, g_tcp_client);
        }
        g_tcp_buf = "";
      } else if (c != '\r') {
        if (g_tcp_buf.length() < 255) {
          g_tcp_buf += c;
        } else {
          g_tcp_buf = "";
          g_tcp_client.printf("err _ overflow size=%u\n", 255);
        }
      }
    }
  }
}

static void poll_usb_health() {
  static uint32_t s_last_reattach_ms = 0;
  static uint32_t s_suspended_since_ms = 0;

  bool mounted = TinyUSBDevice.mounted();
  bool suspended = TinyUSBDevice.suspended();
  uint32_t now = millis();

  if (mounted && suspended) {
    if (s_suspended_since_ms == 0) s_suspended_since_ms = now;
  } else {
    s_suspended_since_ms = 0;
  }
  bool wedged_mount = s_suspended_since_ms != 0 &&
                      (now - s_suspended_since_ms) > 500;

  if (mounted && !wedged_mount) return;
  if (now - s_last_reattach_ms < 3000) return;
  s_last_reattach_ms = now;
  TinyUSBDevice.detach();
  delay(50);
  TinyUSBDevice.attach();
  s_suspended_since_ms = 0;
}

static void handle_cmd(char* line, Print& out) {
  Tokens tok(line);
  char* cmd = tok.next();
  if (cmd == nullptr) return;

  if (strcmp(cmd, "ping") == 0) { ok(out, "ping"); return; }

  if (strcmp(cmd, "status") == 0) {
    ok_kv(out, cmd,
          "mounted=%d ready=%d suspended=%d touch_inst=%d kbd_inst=%d "
          "sn=%s version=%s",
          (int)TinyUSBDevice.mounted(),
          (int)TinyUSBDevice.ready(),
          (int)TinyUSBDevice.suspended(),
          (int)usb_touch.isValid(),
          (int)usb_keyboard.isValid(),
          g_sn,
          FIRMWARE_VERSION);
    return;
  }

  if (strcmp(cmd, "sn") == 0) {
    ok_kv(out, cmd, "sn=%s", g_sn);
    return;
  }

  if (strcmp(cmd, "setuuid") == 0) {
    const char* u = tok.next();
    if (u == nullptr || *u == '\0') { err(out, cmd, "missing_uuid"); return; }
    strncpy(g_uuid, u, sizeof(g_uuid) - 1);
    g_uuid[sizeof(g_uuid) - 1] = '\0';
    ok_kv(out, cmd, "uuid=%s", g_uuid);
    return;
  }

  if (strcmp(cmd, "getuuid") == 0) {
    ok_kv(out, cmd, "uuid=%s", g_uuid);
    return;
  }

  if (strcmp(cmd, "config") == 0) {
    int w = parse_int(tok.next(), 0);
    int h = parse_int(tok.next(), 0);
    if (w <= 0 || h <= 0) { err(out, cmd, "bad_size"); return; }
    g_screen_w = w;
    g_screen_h = h;
    ok_kv(out, cmd, "w=%d h=%d", w, h);
    return;
  }

  if (strcmp(cmd, "down") == 0 || strcmp(cmd, "move") == 0) {
    int x = parse_int(tok.next(), 0);
    int y = parse_int(tok.next(), 0);
    int id = parse_int(tok.next(), 1);
    if (id < 1 || id > 127) { err(out, cmd, "bad_id"); return; }
    uint16_t hx = to_logical(x, g_screen_w);
    uint16_t hy = to_logical(y, g_screen_h);
    if (!touch_set_finger(0, true, (uint8_t)id, hx, hy)) {
      err(out, cmd, usb_ready() ? "send_failed" : "usb_not_mounted");
      return;
    }
    ok_kv(out, cmd, "hx=%u hy=%u", hx, hy);
    return;
  }

  if (strcmp(cmd, "up") == 0) {
    int x = parse_int(tok.next(), 0);
    int y = parse_int(tok.next(), 0);
    int id = parse_int(tok.next(), 1);
    if (id < 1 || id > 127) { err(out, cmd, "bad_id"); return; }
    uint16_t hx = to_logical(x, g_screen_w);
    uint16_t hy = to_logical(y, g_screen_h);
    if (!touch_set_finger(0, false, (uint8_t)id, hx, hy)) {
      err(out, cmd, usb_ready() ? "send_failed" : "usb_not_mounted");
      return;
    }
    ok(out, cmd);
    return;
  }

  if (strcmp(cmd, "mt_down") == 0 || strcmp(cmd, "mt_move") == 0) {
    int slot = parse_int(tok.next(), -1);
    int x = parse_int(tok.next(), 0);
    int y = parse_int(tok.next(), 0);
    int id = parse_int(tok.next(), 1);
    if (slot < 0 || slot >= TOUCH_MAX_FINGERS) { err(out, cmd, "bad_slot"); return; }
    if (id < 1 || id > 127) { err(out, cmd, "bad_id"); return; }
    uint16_t hx = to_logical(x, g_screen_w);
    uint16_t hy = to_logical(y, g_screen_h);
    if (!touch_set_finger((uint8_t)slot, true, (uint8_t)id, hx, hy)) {
      err(out, cmd, usb_ready() ? "send_failed" : "usb_not_mounted");
      return;
    }
    ok_kv(out, cmd, "slot=%d hx=%u hy=%u", slot, hx, hy);
    return;
  }

  if (strcmp(cmd, "mt_up") == 0) {
    int slot = parse_int(tok.next(), -1);
    if (slot < 0 || slot >= TOUCH_MAX_FINGERS) { err(out, cmd, "bad_slot"); return; }
    if (!touch_set_finger((uint8_t)slot, false,
                          g_fingers[slot].contact_id,
                          g_fingers[slot].hx, g_fingers[slot].hy,
                          true)) {
      err(out, cmd, usb_ready() ? "send_failed" : "usb_not_mounted");
      return;
    }
    ok_kv(out, cmd, "slot=%d", slot);
    return;
  }

  if (strcmp(cmd, "mt_release") == 0) {
    for (int i = 0; i < TOUCH_MAX_FINGERS; i++) g_fingers[i].active = false;
    touch_send_state(true);
    ok(out, cmd);
    return;
  }

  if (strcmp(cmd, "tap") == 0) {
    int x = parse_int(tok.next(), 0);
    int y = parse_int(tok.next(), 0);
    int id = parse_int(tok.next(), 1);
    int hold = parse_int(tok.next(), 60);
    if (id < 1 || id > 127) { err(out, cmd, "bad_id"); return; }

    if (hold < 0) hold = 0;
    if (hold > 5000) hold = 5000;
    uint16_t hx = to_logical(x, g_screen_w);
    uint16_t hy = to_logical(y, g_screen_h);
    if (!touch_set_finger(0, true, (uint8_t)id, hx, hy)) {
      err(out, cmd, usb_ready() ? "send_failed" : "usb_not_mounted");
      return;
    }
    delay(hold);

    if (!touch_set_finger(0, false, (uint8_t)id, hx, hy, true)) {
      err(out, cmd, "release_failed");
      return;
    }
    ok_kv(out, cmd, "hx=%u hy=%u hold=%d", hx, hy, hold);
    return;
  }

  if (strcmp(cmd, "swipe") == 0) {
    int from_x = parse_int(tok.next(), -1);
    int from_y = parse_int(tok.next(), -1);
    int to_x = parse_int(tok.next(), -1);
    int to_y = parse_int(tok.next(), -1);
    int duration = parse_int(tok.next(), 250);
    if (from_x < 0 || from_y < 0 || to_x < 0 || to_y < 0) { err(out, cmd, "bad_point"); return; }
    if (duration < 0) duration = 0;
    if (duration > MAX_SWIPE_MS) duration = MAX_SWIPE_MS;
    int steps = (duration + SWIPE_STEP_MS - 1) / SWIPE_STEP_MS;
    if (steps < 1) steps = 1;
    if (!touch_set_finger(0, true, 1, to_logical(from_x, g_screen_w), to_logical(from_y, g_screen_h))) {
      err(out, cmd, usb_ready() ? "send_failed" : "usb_not_mounted");
      return;
    }
    uint16_t hx = 0;
    uint16_t hy = 0;
    bool moved = true;
    for (int i = 1; i <= steps && moved; i++) {
      delay(duration / steps);
      hx = to_logical(from_x + (to_x - from_x) * i / steps, g_screen_w);
      hy = to_logical(from_y + (to_y - from_y) * i / steps, g_screen_h);
      moved = touch_set_finger(0, true, 1, hx, hy);
    }
    if (!touch_set_finger(0, false, 1, hx, hy, true)) { err(out, cmd, "release_failed"); return; }
    if (!moved) { err(out, cmd, usb_ready() ? "send_failed" : "usb_not_mounted"); return; }
    ok_kv(out, cmd, "steps=%d duration=%d", steps, duration);
    return;
  }

  if (strcmp(cmd, "delay") == 0) {
    int ms = parse_int(tok.next(), -1);
    if (ms < 0 || ms > MAX_DELAY_MS) { err(out, cmd, "bad_ms"); return; }
    delay(ms);
    ok_kv(out, cmd, "ms=%d", ms);
    return;
  }

  if (strcmp(cmd, "kdown") == 0) {
    int mod = parse_int(tok.next(), 0);
    uint8_t keys[6] = {0, 0, 0, 0, 0, 0};
    for (int i = 0; i < 6; i++) {
      char* k = tok.next();
      if (k == nullptr) break;
      keys[i] = (uint8_t)parse_int(k, 0);
    }
    if (!keyboard_send((uint8_t)mod, keys)) { err(out, cmd, usb_ready() ? "send_failed" : "usb_not_mounted"); return; }
    ok(out, cmd);
    return;
  }

  if (strcmp(cmd, "kup") == 0) {
    if (!keyboard_release_all()) { err(out, cmd, usb_ready() ? "send_failed" : "usb_not_mounted"); return; }
    ok(out, cmd);
    return;
  }

  if (strcmp(cmd, "type") == 0) {
    const char* text = tok.take_rest();
    size_t n = strlen(text);
    if (n == 0) { err(out, cmd, "empty"); return; }
    unsigned typed = 0;
    unsigned skipped = 0;
    for (size_t i = 0; i < n; i++) {
      char c = text[i];

      if (c == '\r') { skipped++; continue; }
      bool shift = false;
      uint8_t usage = ascii_to_usage(c, &shift);
      if (usage == 0) { skipped++; continue; }
      uint8_t keys[6] = {usage, 0, 0, 0, 0, 0};
      if (!keyboard_send(shift ? 0x02 : 0x00, keys)) {
        keyboard_release_all();
        err(out, cmd, usb_ready() ? "send_failed" : "usb_not_mounted");
        return;
      }
      delay(8);
      keyboard_release_all();
      delay(8);
      typed++;
    }
    ok_kv(out, cmd, "n=%u typed=%u skipped=%u",
          (unsigned)n, typed, skipped);
    return;
  }

  if (strcmp(cmd, "chord") == 0) {
    int bits = parse_hex_or_int(tok.next(), -1);

    if (bits < 0 || bits > 0x3F) { err(out, cmd, "bad_bits"); return; }
    if (!consumer_send((uint8_t)bits)) { err(out, cmd, usb_ready() ? "send_failed" : "usb_not_mounted"); return; }
    ok_kv(out, cmd, "bits=0x%02x", bits);
    return;
  }

  if (strcmp(cmd, "back") == 0) {
    if (!consumer_send(CONSUMER_BIT_AC_BACK)) {
      err(out, cmd, usb_ready() ? "send_failed" : "usb_not_mounted");
      return;
    }
    delay(50);
    if (!consumer_send(0, true)) {
      err(out, cmd, "release_failed");
      return;
    }
    ok(out, cmd);
    return;
  }

  if (strcmp(cmd, "home") == 0) {
    if (!consumer_send(CONSUMER_BIT_AC_HOME)) {
      err(out, cmd, usb_ready() ? "send_failed" : "usb_not_mounted");
      return;
    }
    delay(50);
    if (!consumer_send(0, true)) {
      err(out, cmd, "release_failed");
      return;
    }
    ok(out, cmd);
    return;
  }

  if (strcmp(cmd, "recents") == 0) {
    uint8_t keys[6] = { 0x2B, 0, 0, 0, 0, 0 };
    if (!keyboard_send(0x08, keys)) {
      err(out, cmd, usb_ready() ? "send_failed" : "usb_not_mounted");
      return;
    }
    delay(50);
    if (!keyboard_release_all()) {
      err(out, cmd, "release_failed");
      return;
    }
    ok(out, cmd);
    return;
  }

  if (strcmp(cmd, "screenshot") == 0) {
    if (!consumer_send(CONSUMER_BITS_SCREENSHOT)) {
      err(out, cmd, usb_ready() ? "send_failed" : "usb_not_mounted");
      return;
    }
    delay(350);

    if (!consumer_send(0, true)) {
      err(out, cmd, "release_failed");
      return;
    }
    ok(out, cmd);
    return;
  }

  if (strcmp(cmd, "wifi_connect") == 0) {
    char* ssid = tok.next();
    if (ssid == nullptr) { err(out, cmd, "missing_ssid"); return; }
    const char* pw = tok.take_rest();
    g_prefs.putString("wifi_ssid", ssid);
    g_prefs.putString("wifi_pw", pw);
    try_connect_wifi(ssid, pw);
    ok_kv(out, cmd, "ssid=%s connecting=1", ssid);
    return;
  }

  if (strcmp(cmd, "wifi_disconnect") == 0) {
    if (g_tcp_server_started) {
      g_tcp_server.end();
      g_tcp_server_started = false;
    }
    WiFi.disconnect(true, false);
    g_wifi_connecting = false;
    ok(out, cmd);
    return;
  }

  if (strcmp(cmd, "wifi_forget") == 0) {
    g_prefs.remove("wifi_ssid");
    g_prefs.remove("wifi_pw");
    ok(out, cmd);
    return;
  }

  if (strcmp(cmd, "wifi_status") == 0) {
    wl_status_t st = WiFi.status();
    if (st == WL_CONNECTED) {
      ok_kv(out, cmd, "state=connected ssid=%s ip=%s rssi=%d tcp=%u",
            WiFi.SSID().c_str(),
            WiFi.localIP().toString().c_str(),
            (int)WiFi.RSSI(),
            TCP_PORT);
    } else {
      ok_kv(out, cmd, "state=%d connecting=%d",
            (int)st, (int)g_wifi_connecting);
    }
    return;
  }

  if (strcmp(cmd, "ble_start") == 0) {
    start_ble();
    ok_kv(out, cmd, "advertising=1 connected=%d name=android-control",
          (int)g_ble_connected);
    return;
  }

  if (strcmp(cmd, "ble_stop") == 0) {
    stop_ble();
    ok(out, cmd);
    return;
  }

  if (strcmp(cmd, "ble_status") == 0) {
    ok_kv(out, cmd, "advertising=%d connected=%d",
          (int)g_ble_advertising,
          (int)g_ble_connected);
    return;
  }

  err(out, cmd, "unknown");
}

void setup() {
  compute_sn();

  TinyUSBDevice.begin(0);
  TinyUSBDevice.setManufacturerDescriptor("android-control");
  TinyUSBDevice.setProductDescriptor("android-control HID");
  TinyUSBDevice.setSerialDescriptor(g_sn);

  usb_touch.setPollInterval(2);
  usb_touch.setBootProtocol(HID_ITF_PROTOCOL_NONE);
  usb_touch.setReportDescriptor(TOUCH_REPORT_DESCRIPTOR, sizeof(TOUCH_REPORT_DESCRIPTOR));
  usb_touch.setStringDescriptor("android-control touchscreen");
  usb_touch.setReportCallback(touch_get_report, nullptr);
  usb_touch.begin();

  usb_keyboard.setPollInterval(2);
  usb_keyboard.setBootProtocol(HID_ITF_PROTOCOL_KEYBOARD);
  usb_keyboard.setReportDescriptor(KEYBOARD_REPORT_DESCRIPTOR, sizeof(KEYBOARD_REPORT_DESCRIPTOR));
  usb_keyboard.setStringDescriptor("android-control keyboard");
  usb_keyboard.begin();

  usb_uuid.setPollInterval(255);
  usb_uuid.setBootProtocol(HID_ITF_PROTOCOL_NONE);
  usb_uuid.setReportDescriptor(UUID_REPORT_DESCRIPTOR, sizeof(UUID_REPORT_DESCRIPTOR));
  usb_uuid.setStringDescriptor("android-control uuid");
  usb_uuid.setReportCallback(uuid_get_report, nullptr);
  usb_uuid.begin();

  USB.productName("android-control HID");
  USB.manufacturerName("android-control");
  USB.begin();

  if (TinyUSBDevice.mounted()) {
    TinyUSBDevice.detach();
    delay(10);
    TinyUSBDevice.attach();
  }

  Serial.begin(115200);
  g_session_start_us = micros();

  uint32_t boot_deadline = millis() + 1500;
  while (!TinyUSBDevice.mounted() && millis() < boot_deadline) delay(10);

  Serial.printf("ready %s\n", FIRMWARE_VERSION);

  g_prefs.begin("androidctl", false);
  start_wifi_from_prefs();
}

void loop() {
  static char buf[256];
  static size_t len = 0;
  while (Serial.available()) {
    int c = Serial.read();
    if (c < 0) break;
    if (c == '\n') {
      buf[len] = '\0';
      if (len > 0) handle_cmd(buf, Serial);
      len = 0;
      continue;
    }
    if (c == '\r') continue;
    if (len < sizeof(buf) - 1) {
      buf[len++] = (char)c;
    } else {
      Serial.printf("err _ overflow size=%u\n", (unsigned)(sizeof(buf) - 1));
      len = 0;
    }
  }

  poll_wifi_state();
  poll_tcp();
  poll_usb_health();
}
