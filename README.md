# AquaSense AI – IoT + AI Water Quality Monitoring (pH & Turbidity)

B.E. Civil Engineering project, VPM's Maharshi Parshuram College of Engineering, Velneshwar.
Phase I: coagulation–flocculation optimisation (jar tests) · Phase II: ESP32 pH/turbidity monitor · **Phase III: AI + Android app (this repo)**

```
Water sample → pH + Turbidity sensors → ESP32 (OLED, LEDs, buzzer)
            → Wi-Fi → Blynk IoT Cloud (V0 NTU, V1 pH, V2 status, V3 time)
            → AquaSense AI Android app (on-device AI: WQI, forecast, anomaly, dose advisor)
```

![App screens](docs/app_screens.png)

## Folders
| Path | What it is |
|---|---|
| `firmware/AquaSense_ESP32/` | Arduino sketch for the ESP32 (sensors → OLED/LEDs/buzzer → Blynk) |
| `app/` | Android app source (Java, no external libraries) |
| `ai/` | Phase-I jar-test data and the script that trains the dose-advisor model |
| `.github/workflows/build-apk.yml` | GitHub Actions workflow that builds the APK in the cloud |

## Get the APK (no Android Studio needed)
1. Push this folder to a GitHub repository (branch `main`).
2. Open **Actions → Build AquaSense AI APK** and wait for the green tick (~4–6 min).
3. Open the run → **Artifacts → AquaSense-AI-APK** → download the zip → install the `.apk` on the phone.
4. For a permanent download link: `git tag v1.0.0 && git push origin v1.0.0` → the APK appears under **Releases**.

## First run of the app
The app starts in **Demo mode** (simulated sensor) so it can be shown without hardware.
Tap ⚙ → enter the Blynk server (e.g. `blynk.cloud` / `blr1.blynk.cloud`) and the Device Auth Token → untick Demo → Save.

## AI features (all on the phone, offline)
1. IS 10500:2012 classifier – Normal / Warning / Alert
2. Water Quality Index (weighted arithmetic, pH + turbidity)
3. 15-minute turbidity forecast (linear regression on last 30 readings)
4. Anomaly & sensor-fault detection (rolling z-score, flat-line)
5. Coagulant dose advisor – regression fitted to our Phase-I jar tests

> pH and turbidity alone do not prove that water is safe to drink.

## No ESP32 board? Two ways to test with Blynk Cloud
1. **Virtual ESP32 page:** open `tools/blynk_simulator.html` in Chrome on your laptop, paste your device token, then press **Start sending**. It sends simulated pH and turbidity to V0–V3 every 5 s, with scenarios such as raw water → coagulation → clear, monsoon runoff and pH drop.
2. **Wokwi online simulator:** this runs the real firmware on a simulated ESP32 with knobs for the sensors, plus OLED, LEDs and buzzer. Open https://wokwi.com/projects/new/esp32 and paste `wokwi/sketch.ino`, `wokwi/diagram.json` and `wokwi/libraries.txt`. Put your token in the sketch, then press ▶.
