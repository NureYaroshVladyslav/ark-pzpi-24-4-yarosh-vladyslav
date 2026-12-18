// SmartNutrition v5.0: integrated ESP32-C3 QA firmware (simulation only).
#include <Arduino.h>
#include <Wire.h>
#include <HX711.h>
#include <Adafruit_GFX.h>
#include <Adafruit_SSD1306.h>
#include <math.h>
#include <stdlib.h>
#include <string.h>
#include <BLE.h>
#include <stdint.h>
#include <WiFi.h>
#include <WiFiClientSecure.h>
#include <HTTPClient.h>
#include <esp_random.h>
#include <time.h>
#include "local_ca.h"

constexpr int HX711_DT = 4;
constexpr int HX711_SCK = 5;
constexpr int TARE_PIN = 6;
constexpr int OLED_SDA = 7;
constexpr int OLED_SCL = 10;
constexpr float DEFAULT_CALIBRATION_FACTOR = 0.42f;
constexpr int SAMPLE_COUNT = 5;
constexpr float STABILITY_TOLERANCE_G = 5.0f;
constexpr unsigned long STABILITY_TIME_MS = 1000;
constexpr unsigned long SENSOR_TIMEOUT_MS = 1000;

HX711 scale;
Adafruit_SSD1306 display(128, 64, &Wire, -1);
bool displayReady = false;
bool initialized = false;
bool tareRequested = false;
float calibrationFactor = DEFAULT_CALIBRATION_FACTOR;
long tareOffset = 0;
long calibrationZero = 0;
bool calibrationPending = false;

long samples[SAMPLE_COUNT] = {};
int sampleIndex = 0;
int sampleCount = 0;
bool stable = false;
bool stabilityTracking = false;
unsigned long stableSince = 0;
unsigned long lastSampleAt = 0;
float grams = 0;

bool lastReading = HIGH;
bool buttonState = HIGH;
unsigned long lastDebounceTime = 0;
unsigned long lastUpdate = 0;
char command[2048] = {};
size_t commandLength = 0;
bool commandOverflow = false;

void resetFilter() {
  sampleIndex = 0;
  sampleCount = 0;
  stabilityTracking = false;
  stable = false;
}

double averageRaw() {
  if (sampleCount == 0) return 0;
  double sum = 0;
  for (int i = 0; i < sampleCount; ++i) sum += samples[i];
  return sum / sampleCount;
}

void addSample(long raw, unsigned long now) {
  samples[sampleIndex] = raw;
  sampleIndex = (sampleIndex + 1) % SAMPLE_COUNT;
  if (sampleCount < SAMPLE_COUNT) ++sampleCount;
  lastSampleAt = now;

  grams = (averageRaw() - tareOffset) / calibrationFactor;
  if (fabsf(grams) < 3.0f) grams = 0;

  long minRaw = samples[0];
  long maxRaw = samples[0];
  for (int i = 1; i < sampleCount; ++i) {
    if (samples[i] < minRaw) minRaw = samples[i];
    if (samples[i] > maxRaw) maxRaw = samples[i];
  }
  float rangeG = (maxRaw - minRaw) / fabsf(calibrationFactor);
  if (sampleCount == SAMPLE_COUNT && rangeG <= STABILITY_TOLERANCE_G) {
    if (!stabilityTracking) {
      stableSince = now;
      stabilityTracking = true;
    }
    stable = now - stableSince >= STABILITY_TIME_MS;
  } else {
    stabilityTracking = false;
    stable = false;
  }
}

bool hasStableSample() {
  return initialized && stable && sampleCount == SAMPLE_COUNT &&
         millis() - lastSampleAt < SENSOR_TIMEOUT_MS;
}

void showWeight(float value) {
  if (!displayReady) return;
  display.clearDisplay();
  display.setTextColor(SSD1306_WHITE);
  display.setTextSize(1);
  display.setCursor(19, 4);
  display.println("SmartNutrition");
  display.drawLine(0, 17, 127, 17, SSD1306_WHITE);
  display.setTextSize(2);
  display.setCursor(4, 28);
  display.print(value, 0);
  display.print(" g");
  display.setTextSize(1);
  display.setCursor(4, 54);
  display.print("MAX: 5000 g");
  display.display();
}

void checkButton() {
  bool reading = digitalRead(TARE_PIN);
  if (reading != lastReading) lastDebounceTime = millis();
  if (millis() - lastDebounceTime > 40 && reading != buttonState) {
    buttonState = reading;
    if (buttonState == LOW) tareRequested = true;
  }
  lastReading = reading;
}


// SmartNutrition GATT v1: six-byte QA packet, little endian.
// Byte 0: version 1. Byte 1 flags: valid=1, stable=2, simulation=4,
// synthetic=8. Bytes 2..5: signed int32 mass in tenths of a gram.
// All readings in this prototype are explicitly simulation; no user data.
static const BLEUUID SCALE_SERVICE("3c3c4000-7a2a-4e90-a9d8-9e59a924a021");
static const BLEUUID MASS_CHARACTERISTIC("3c3c4001-7a2a-4e90-a9d8-9e59a924a021");
BLEServer bleServer;
BLECharacteristic bleMass;
BLEAdvertising bleAdvertising;
bool bleReady = false;
bool syntheticMode = false;
float syntheticGrams = 0;
unsigned long lastBleUpdate = 0;

void encodeMass(uint8_t* out, float mass, bool valid, bool steady, bool synthetic) {
  if (!isfinite(mass) || mass < -5000.0f || mass > 5000.0f) valid = false;
  int32_t tenths = valid ? static_cast<int32_t>(lroundf(mass * 10.0f)) : 0;
  uint32_t bits = static_cast<uint32_t>(tenths);
  out[0] = 1;
  out[1] = 4 | (synthetic ? 8 : 0) | (valid ? 1 : 0) | (valid && steady ? 2 : 0);
  for (int i = 0; i < 4; ++i) out[i + 2] = static_cast<uint8_t>(bits >> (i * 8));
}

void currentPacket(uint8_t* out) {
  bool valid = initialized && sampleCount == SAMPLE_COUNT && !tareRequested &&
               !calibrationPending && millis() - lastSampleAt < SENSOR_TIMEOUT_MS;
  encodeMass(out, syntheticMode ? syntheticGrams : grams, syntheticMode || valid,
             syntheticMode || (valid && hasStableSample()), syntheticMode);
}

void publishMass() {
  if (!bleReady) return;
  uint8_t packet[6];
  currentPacket(packet);
  bleMass.setValue(packet, sizeof(packet));
  if (bleMass.getSubscribedCount() > 0) {
    BTStatus status = bleMass.notify();
    if (!status) Serial.printf("BLE NOTIFY ERROR: %s\n", status.toString());
  }
}

void printBleStatus() {
  uint8_t packet[6];
  currentPacket(packet);
  Serial.printf("BLE READY: %s | SOURCE: %s | SUBSCRIBERS: %u\n",
                bleReady ? "YES" : "NO", syntheticMode ? "synthetic QA" : "sensor simulation",
                bleReady ? static_cast<unsigned>(bleMass.getSubscribedCount()) : 0u);
  Serial.print("BLE PACKET:");
  for (uint8_t value : packet) Serial.printf(" %02X", static_cast<unsigned>(value));
  Serial.println();
}

void startBle() {
  BTStatus status = BLE.begin("SmartNutrition");
  if (!status) { Serial.printf("BLE INIT ERROR: %s\n", status.toString()); return; }
  bleServer = BLE.createServer();
  if (!bleServer) { Serial.println("BLE SERVER ERROR"); return; }
  bleServer.onConnect([](BLEServer server, const BLEConnInfo &conn) {
    Serial.println("BLE CLIENT CONNECTED");
  });
  bleServer.onDisconnect([](BLEServer server, const BLEConnInfo &conn, uint8_t reason) {
    Serial.println("BLE CLIENT DISCONNECTED");
  });
  bleServer.advertiseOnDisconnect(true);
  BLEService service = bleServer.createService(SCALE_SERVICE);
  if (!service) { Serial.println("BLE SERVICE ERROR"); return; }
  bleMass = service.createCharacteristic(MASS_CHARACTERISTIC,
                 BLEProperty::Read | BLEProperty::Notify, BLEPermission::ReadOpen);
  if (!bleMass) { Serial.println("BLE CHARACTERISTIC ERROR"); return; }
  uint8_t packet[6];
  currentPacket(packet);
  bleMass.setValue(packet, sizeof(packet));
  status = bleServer.start();
  if (!status) { Serial.printf("BLE START ERROR: %s\n", status.toString()); return; }
  bleAdvertising = BLE.getAdvertising();
  if (!bleAdvertising) { Serial.println("BLE ADVERTISING HANDLE ERROR"); return; }
  bleAdvertising.setName("SmartNutrition");
  bleAdvertising.setScanResponse(true);
  bleAdvertising.addServiceUUID(SCALE_SERVICE);
  status = bleAdvertising.start();
  if (!status) { Serial.printf("BLE ADV ERROR: %s\n", status.toString()); return; }
  bleReady = true;
  Serial.println("BLE READY: SmartNutrition (simulation only)");
}

void serviceBle() {
  if (!bleReady) return;
  if (millis() - lastBleUpdate >= 500) {
    lastBleUpdate = millis();
    publishMass();
  }
}

// Local QA backend only. Use a public CA certificate in local_ca.h.
// Never embed access tokens, passwords, or private keys in this sketch.
constexpr char WIFI_SSID[] = "Wokwi-GUEST";
bool wifiWasConnected = false;
unsigned long lastWifiAttempt = 0;
constexpr unsigned long WIFI_RETRY_MS = 15000;

void startWifi() {
  WiFi.mode(WIFI_STA);
  WiFi.begin(WIFI_SSID, "", 6);
  lastWifiAttempt = millis();
  Serial.println("WIFI CONNECTING");
}

bool clockReady() {
  return time(nullptr) >= 1704067200;
}

void serviceWifi() {
  bool connected = WiFi.status() == WL_CONNECTED;
  if (connected && !wifiWasConnected) {
    Serial.print("WIFI CONNECTED: ");
    Serial.println(WiFi.localIP());
    configTime(0, 0, "pool.ntp.org", "time.google.com");
  } else if (!connected && wifiWasConnected) {
    Serial.println("WIFI DISCONNECTED");
  }
  wifiWasConnected = connected;
  if (!connected && millis() - lastWifiAttempt >= WIFI_RETRY_MS) {
    lastWifiAttempt = millis();
    WiFi.reconnect();
    Serial.println("WIFI RETRY");
  }
}

void printWifiStatus() {
  if (WiFi.status() != WL_CONNECTED) {
    Serial.println("WIFI NOT CONNECTED");
    return;
  }
  Serial.print("WIFI CONNECTED: ");
  Serial.println(WiFi.localIP());
  Serial.println(clockReady() ? "CLOCK READY" : "CLOCK WAITING FOR NTP");
  time_t now = time(nullptr);
  struct tm utc = {};
  char stamp[32] = {};
  if (gmtime_r(&now, &utc) && strftime(stamp, sizeof(stamp), "%Y-%m-%d %H:%M:%S UTC", &utc)) {
    Serial.printf("CLOCK UTC: %s\n", stamp);
  }
}

void makeMeasurementId(char (&id)[37]) {
  uint8_t b[16];
  for (int i = 0; i < 16; ++i) b[i] = static_cast<uint8_t>(esp_random());
  b[6] = (b[6] & 0x0F) | 0x40;
  b[8] = (b[8] & 0x3F) | 0x80;
  const char hex[] = "0123456789abcdef";
  int j = 0;
  for (int i = 0; i < 16; ++i) {
    if (i == 4 || i == 6 || i == 8 || i == 10) id[j++] = '-';
    id[j++] = hex[b[i] >> 4];
    id[j++] = hex[b[i] & 15];
  }
  id[j] = '\0';
}

void printTlsHint(int tlsCode) {
  if (tlsCode == -9984) Serial.println("HINT: -9984 = certificate verification failed; inspect trust chain, time and hostname");
  else if (tlsCode == -29312) Serial.println("HINT: -29312 = server/gateway closed the connection during the handshake");
  else if (tlsCode == -80) Serial.println("HINT: -80 = TLS/network error; inspect connection diagnostics");
}


void backendRequest(const char* token) {
  const bool post = token != nullptr;
  if (WiFi.status() != WL_CONNECTED || !clockReady()) {
    Serial.println("BACKEND ERROR: WiFi or clock not ready");
    return;
  }
  if (post) {
    size_t len = strlen(token);
    if (!len || len > 1900 || strspn(token, "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_.") != len) {
      Serial.println("BACKEND ERROR: invalid token format");
      return;
    }
  }
  char payload[256] = {};
  if (post) {
    // Freeze the currently published BLE mass before the blocking HTTPS call.
    // Use the same encoded tenths-of-a-gram value as the GATT characteristic.
    uint8_t packet[6];
    currentPacket(packet);
    if ((packet[1] & 0x03) != 0x03) {
      Serial.println("BACKEND ERROR: wait for valid stable mass");
      return;
    }
    uint32_t raw = static_cast<uint32_t>(packet[2]) |
      (static_cast<uint32_t>(packet[3]) << 8) |
      (static_cast<uint32_t>(packet[4]) << 16) |
      (static_cast<uint32_t>(packet[5]) << 24);
    // Reject negative, zero and out-of-range values before conversion.
    if (raw == 0 || raw > 50000u) {
      Serial.println("BACKEND ERROR: mass must be > 0 and <= 5000 g");
      return;
    }
    const float confirmedMass = raw / 10.0f;
    char id[37];
    makeMeasurementId(id);
    int n = snprintf(payload, sizeof(payload),
      "{\"measurement_id\":\"%s\",\"device_id\":\"%s\","
      "\"mass_grams\":%.1f,\"unit\":\"g\",\"source\":\"simulation\"}",
      id, syntheticMode ? "smartnutrition-c3-v5-qa" : "smartnutrition-c3-v5-sensor-sim",
      confirmedMass);
    if (n < 0 || static_cast<size_t>(n) >= sizeof(payload)) return;
    Serial.printf("BACKEND POST: %.1f g | %s | source=simulation\n", confirmedMass,
                  syntheticMode ? "synthetic QA, NOT a sensor measurement" : "sensor simulation");
    Serial.println(payload);
  }
  WiFiClientSecure tls;
  tls.setCACert(LOCAL_CA);
  tls.setHandshakeTimeout(30);
  HTTPClient http;
  http.setConnectTimeout(15000);
  http.setTimeout(15000);
  http.setFollowRedirects(HTTPC_DISABLE_FOLLOW_REDIRECTS);
  const char* url = post ? "https://192.168.4.1:8443/api/measurements" : "https://192.168.4.1:8443/health";
  Serial.println("BACKEND TLS VERIFY: ON | SmartNutrition Local CA");
  if (!http.begin(tls, url)) {
    Serial.println("BACKEND ERROR: cannot initialize client");
    return;
  }
  int code;
  if (post) {
    http.addHeader("Content-Type", "application/json");
    http.addHeader("Authorization", String("Bearer ") + token);
    code = http.POST(reinterpret_cast<uint8_t*>(payload), strlen(payload));
  } else {
    code = http.GET();
  }
  Serial.printf("BACKEND %s STATUS: %d\n", post ? "POST" : "GET", code);
  if (code > 0) {
    // Do not print error response bodies for authenticated requests.
    if ((!post && code == 200) || (post && (code == 201 || code == 200))) {
      Serial.println(http.getString());
      Serial.println(post ? "BACKEND POST ACCEPTED" : "BACKEND HEALTH OK");
    } else {
      Serial.println("BACKEND REQUEST NOT ACCEPTED");
    }
  } else {
    Serial.println(HTTPClient::errorToString(code));
    char tlsError[256] = {};
    int tlsCode = tls.lastError(tlsError, sizeof(tlsError));
    Serial.printf("TLS LAST ERROR: %d | %s\n", tlsCode, tlsError);
    printTlsHint(tlsCode);
  }
  http.end();
  resetFilter();
}


void processCommand(const char* cmd) {
  if (strcmp(cmd, "WIFI STATUS") == 0) { printWifiStatus(); return; }
  if (strcmp(cmd, "BACKEND HEALTH") == 0) { backendRequest(nullptr); return; }
  if (strncmp(cmd, "BACKEND POST ", 13) == 0) { backendRequest(cmd + 13); return; }
  if (strcmp(cmd, "BACKEND POST") == 0) { Serial.println("BACKEND POST ERROR: supply QA access token locally"); return; }
  if (strcmp(cmd, "BLE STATUS") == 0) { printBleStatus(); return; }
  if (strcmp(cmd, "BLE SENSOR") == 0) {
    syntheticMode = false;
    publishMass();
    printBleStatus();
    return;
  }
  if (strncmp(cmd, "BLE TEST ", 9) == 0) {
    char* end = nullptr;
    float mass = strtof(cmd + 9, &end);
    if (end == cmd + 9 || *end != '\0' || !isfinite(mass) || mass <= 0 || mass > 5000) {
      Serial.println("BLE TEST ERROR: use 0 < grams <= 5000"); return;
    }
    syntheticMode = true;
    syntheticGrams = mass;
    publishMass();
    Serial.println("BLE TEST: synthetic QA data, NOT a sensor measurement");
    printBleStatus();
    return;
  }
  if (strcmp(cmd, "CAL ZERO") == 0) {
    if (!hasStableSample() || tareRequested) {
      Serial.println("CAL ERROR: wait for stable empty scale");
      return;
    }
    calibrationZero = lround(averageRaw());
    calibrationPending = true;
    tareOffset = calibrationZero;
    scale.set_offset(tareOffset);
    resetFilter();
    Serial.println("CAL ZERO OK: add known mass, then CAL <grams>");
    return;
  }
  if (strcmp(cmd, "CAL CANCEL") == 0) {
    calibrationPending = false;
    Serial.println("CAL CANCELLED");
    return;
  }
  if (strncmp(cmd, "CAL ", 4) == 0) {
    char* end = nullptr;
    float reference = strtof(cmd + 4, &end);
    if (end == cmd + 4 || *end != '\0' || !isfinite(reference) ||
        reference < 100 || reference > 5000) {
      Serial.println("CAL ERROR: use reference mass 100..5000 g");
      return;
    }
    if (!calibrationPending || tareRequested || !hasStableSample()) {
      Serial.println("CAL ERROR: CAL ZERO first, then wait for stable reference");
      return;
    }
    float newFactor = (averageRaw() - calibrationZero) / reference;
    if (!isfinite(newFactor) || fabsf(newFactor) < 0.001f) {
      Serial.println("CAL ERROR: no valid reference load");
      return;
    }
    calibrationFactor = newFactor;
    tareOffset = calibrationZero;
    scale.set_scale(calibrationFactor);
    scale.set_offset(tareOffset);
    calibrationPending = false;
    resetFilter();
    Serial.print("CAL OK: factor=");
    Serial.println(calibrationFactor, 6);
    return;
  }
  Serial.println("Commands: BLE STATUS | BLE TEST <grams> | BLE SENSOR | CAL ZERO | CAL <grams> | CAL CANCEL | WIFI STATUS | BACKEND HEALTH | BACKEND POST <token>");
}

void readCommands() {
  while (Serial.available()) {
    char c = static_cast<char>(Serial.read());
    if (c == '\r' || c == '\n') {
      if (commandOverflow) Serial.println("ERROR: command too long");
      else if (commandLength > 0) {
        command[commandLength] = '\0';
        processCommand(command);
      }
      memset(command, 0, sizeof(command));
      commandLength = 0;
      commandOverflow = false;
    } else if (!commandOverflow) {
      if (commandLength < sizeof(command) - 1) command[commandLength++] = c;
      else commandOverflow = true;
    }
  }
}

void setup() {
  Serial.begin(115200);
  pinMode(TARE_PIN, INPUT_PULLUP);
  Wire.begin(OLED_SDA, OLED_SCL);
  displayReady = display.begin(SSD1306_SWITCHCAPVCC, 0x3C);
  if (!displayReady) Serial.println("OLED initialization failed");
  scale.begin(HX711_DT, HX711_SCK);
  scale.set_scale(calibrationFactor);
  Serial.println("SmartNutrition IoT Scale v5.0 - ESP32-C3 BLE + verified HTTPS QA");
  startBle();
  startWifi();
  Serial.println("Commands: BLE STATUS | BLE TEST <grams> | BLE SENSOR | CAL ZERO | CAL <grams> | CAL CANCEL | WIFI STATUS | BACKEND HEALTH | BACKEND POST <token>");
}

void loop() {
  serviceWifi();
  checkButton();
  unsigned long now = millis();
  if (sampleCount > 0 && now - lastSampleAt >= SENSOR_TIMEOUT_MS) resetFilter();

  if (scale.is_ready()) {
    long raw = scale.read();
    now = millis();
    if (!initialized || tareRequested) {
      tareOffset = raw;
      scale.set_offset(tareOffset);
      resetFilter();
      initialized = true;
      tareRequested = false;
      calibrationPending = false;
      grams = 0;
      Serial.println("TARE OK");
      showWeight(0);
    } else {
      addSample(raw, now);
    }
  }
  readCommands();

  if (sampleCount > 0 && millis() - lastUpdate >= 200) {
    lastUpdate = millis();
    showWeight(grams);
    Serial.print("Weight: ");
    Serial.print(grams, 1);
    Serial.print(" g | ");
    Serial.println(hasStableSample() ? "STABLE" : "UNSTABLE");
  }
  serviceBle();
  delay(5);
}
