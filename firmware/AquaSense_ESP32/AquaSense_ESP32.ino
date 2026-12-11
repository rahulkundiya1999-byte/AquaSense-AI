/*
 * =====================================================================
 *  AquaSense AI  –  ESP32 firmware (Phase II hardware + Blynk IoT Cloud)
 *  pH (PH-4502C) + Turbidity sensor -> OLED, LEDs, Buzzer, Blynk V0..V3
 * =====================================================================
 *  Libraries (Arduino IDE > Library Manager):
 *    - Blynk               (by Volodymyr Shymanskyy)
 *    - Adafruit SSD1306    + Adafruit GFX
 *  Board: "ESP32 Dev Module"  (Boards Manager: esp32 by Espressif)
 *
 *  Blynk datastreams (Virtual pins):
 *    V0 Turbidity  Double 0–100 NTU   | V1 pH  Double 0–14
 *    V2 Status     Integer 0/1/2       | V3 Timestamp String
 *  Blynk event:  code "water_alert"  (enable push notification)
 * =====================================================================
 */

// ---- 1. Blynk + Wi-Fi credentials live in secrets.h (NOT uploaded to GitHub) ----
//      Copy secrets_example.h -> secrets.h and fill in your values.
#include "secrets.h"

#define BLYNK_PRINT Serial
#include <WiFi.h>
#include <BlynkSimpleEsp32.h>
#include <Wire.h>
#include <Adafruit_GFX.h>
#include <Adafruit_SSD1306.h>
#include <time.h>

// ---- 2. Wi-Fi (values come from secrets.h) ----
char ssid[] = WIFI_SSID;
char pass[] = WIFI_PASS;

// ---- 3. Pins (ADC1 pins only – ADC2 does not work while Wi-Fi is on) ----
const int PIN_TURB   = 34;   // turbidity analog out (through divider if sensor gives 0–4.5 V)
const int PIN_PH     = 35;   // PH-4502C "Po" analog out (through divider if > 3.3 V)
const int LED_GREEN  = 25;
const int LED_YELLOW = 26;
const int LED_RED    = 27;
const int BUZZER     = 14;
// OLED SSD1306 128x64 on I2C: SDA = 21, SCL = 22

// ---- 4. Calibration (fill in from your own calibration, see the guide) ----
const float DIVIDER   = 1.0;   // e.g. 1.5 for a 10k/20k divider (Vsensor = Vpin * DIVIDER)
// pH two-point calibration with buffer solutions
const float PH_V7     = 2.50;  // voltage measured in pH 7.00 buffer
const float PH_V4     = 3.05;  // voltage measured in pH 4.01 buffer
// Turbidity two-point calibration (voltage falls as turbidity rises)
const float TURB_V_CLEAR = 2.90; // voltage in distilled water (0 NTU)
const float TURB_V_STD   = 2.20; // voltage in a known standard
const float TURB_STD_NTU = 100.0;// NTU of that standard (or a sample measured on the lab turbidity meter)

// ---- 5. Thresholds (IS 10500:2012) – same as the Android app ----
const float NTU_OK = 5.0, NTU_WARN = 10.0;
const float PH_LO = 6.5, PH_HI = 8.5, PH_LO_W = 6.0, PH_HI_W = 9.0;

Adafruit_SSD1306 oled(128, 64, &Wire, -1);
BlynkTimer timer;
float ntuF = NAN, phF = NAN;            // smoothed values (EWMA)
unsigned long lastEvent = 0;

// Median of N ADC reads -> volts (removes spikes)
float readVolts(int pin) {
  const int N = 15; int v[N];
  for (int i = 0; i < N; i++) { v[i] = analogReadMilliVolts(pin); delay(4); }
  for (int i = 0; i < N - 1; i++) for (int j = i + 1; j < N; j++) if (v[j] < v[i]) { int t = v[i]; v[i] = v[j]; v[j] = t; }
  return v[N / 2] / 1000.0 * DIVIDER;
}

float voltsToPH(float v)  { float slope = (7.00 - 4.01) / (PH_V7 - PH_V4); return 7.00 + slope * (v - PH_V7); }
float voltsToNTU(float v) { float n = (TURB_V_CLEAR - v) * TURB_STD_NTU / (TURB_V_CLEAR - TURB_V_STD); return n < 0 ? 0 : n; }

int turbStatus(float n) { return n <= NTU_OK ? 0 : (n <= NTU_WARN ? 1 : 2); }
int phStatus(float p)   { if (p >= PH_LO && p <= PH_HI) return 0; if (p >= PH_LO_W && p <= PH_HI_W) return 1; return 2; }

void setOutputs(int s) {
  digitalWrite(LED_GREEN,  s == 0);
  digitalWrite(LED_YELLOW, s == 1);
  digitalWrite(LED_RED,    s == 2);
  digitalWrite(BUZZER,     s == 2);
}

void showOLED(float n, float p, int s) {
  oled.clearDisplay();
  oled.setTextColor(SSD1306_WHITE);
  oled.setTextSize(1); oled.setCursor(0, 0);  oled.print("AquaSense AI  ");
  oled.print(WiFi.status() == WL_CONNECTED ? "WiFi" : "----");
  oled.setTextSize(2); oled.setCursor(0, 16); oled.printf("pH %.2f", p);
  oled.setCursor(0, 36); oled.printf("%.1fNTU", n);
  oled.setTextSize(1); oled.setCursor(0, 56);
  oled.print(s == 0 ? "Status: NORMAL" : s == 1 ? "Status: WARNING" : "Status: ALERT!");
  oled.display();
}

void sample() {
  float n = voltsToNTU(readVolts(PIN_TURB));
  float p = voltsToPH(readVolts(PIN_PH));
  const float a = 0.3;                                   // EWMA smoothing factor
  ntuF = isnan(ntuF) ? n : a * n + (1 - a) * ntuF;
  phF  = isnan(phF)  ? p : a * p + (1 - a) * phF;

  int s = max(turbStatus(ntuF), phStatus(phF));          // more severe wins
  setOutputs(s);
  showOLED(ntuF, phF, s);
  Serial.printf("NTU=%.2f  pH=%.2f  status=%d\n", ntuF, phF, s);

  if (Blynk.connected()) {
    char ts[24] = "no-time";
    struct tm t; if (getLocalTime(&t, 10)) strftime(ts, sizeof ts, "%d-%m-%Y %H:%M:%S", &t);
    Blynk.virtualWrite(V0, ntuF);
    Blynk.virtualWrite(V1, phF);
    Blynk.virtualWrite(V2, s);
    Blynk.virtualWrite(V3, ts);
    if (s == 2 && millis() - lastEvent > 10UL * 60UL * 1000UL) {   // max one alert per 10 min
      Blynk.logEvent("water_alert", String("Turbidity ") + String(ntuF, 1) + " NTU, pH " + String(phF, 2));
      lastEvent = millis();
    }
  }
}

void setup() {
  Serial.begin(115200);
  pinMode(LED_GREEN, OUTPUT); pinMode(LED_YELLOW, OUTPUT); pinMode(LED_RED, OUTPUT); pinMode(BUZZER, OUTPUT);
  analogSetAttenuation(ADC_11db);                         // 0–3.3 V input range
  if (!oled.begin(SSD1306_SWITCHCAPVCC, 0x3C)) Serial.println("OLED not found");
  oled.clearDisplay(); oled.display();

  WiFi.begin(ssid, pass);
  Blynk.config(BLYNK_AUTH_TOKEN);                         // non-blocking: local monitoring works offline
  configTime(19800, 0, "pool.ntp.org");                   // IST = UTC+5:30
  timer.setInterval(2000L, sample);                       // read every 2 s
}

void loop() {
  if (WiFi.status() == WL_CONNECTED) Blynk.run();       // Blynk reconnects by itself
  timer.run();
}
