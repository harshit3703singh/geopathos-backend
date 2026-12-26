# ESP32 Firmware Fixes — Hospital-Safe Checklist (GeoPathos V3.2)

For hospital-grade safety, **NEVER send fake/random readings or clamp missing pain scores to `0.0`!**
Apply these 5 exact fixes to your ESP32 sketch before flashing:

## 1. Remove stray compile error (Line 48)
```cpp
String apiStatus = "Waiting for valid BPM/HRV";
// DELETE this stray line outside any function:
// backendConnected = false;
```

## 2. Reset BPM/HRV cleanly when finger is removed
In `calculateHeartRate()`, inside `if (delta >= MIN_IBI_MS && delta <= MAX_IBI_MS)`:
```cpp
lastValidBeatMs = millis();
lastBeatDetected = millis();   // <-- ADD so BPM/HRV resets to 0 after 5s timeout
```
And in `loop()`, also reset `demoBeatsPerMinute = 0; demoBeatAvg = 0; demoRateCount = 0; demoRateSpot = 0; demoLastBeat = 0;` on timeout.

## 3. Switch DS18B20 from `random()` to real sensor with error-sentinel checks
```cpp
void readTemperature() {
    float t = tempSensor.getTempCByIndex(0);
    // Reject disconnected (-127 C), power-on reset (85 C), and out-of-range values
    if (t != DEVICE_DISCONNECTED_C && fabs(t - 85.0f) > 0.05f && t >= 25.0f && t <= 45.0f) {
        sensor.temperature = t;
        sensor.tempSensorOK = true;
    } else {
        sensor.temperature = -127.0f;
        sensor.tempSensorOK = false;
    }
    tempSensor.requestTemperatures();  // Non-blocking request for next cycle
}
```
And update the `index_html` labels so they no longer say `"Dummy 33–36 C"` / `"Dummy 700–800"`.

## 4. Send `ppg_ok`, `gsr_ok`, `temp_ok`, `finger` to backend — and send `null` for disconnected sensors!
In `requestPainPrediction()`, replace the request building block with:
```cpp
JsonDocument req;
req["ppg_ok"]  = sensor.ppgSensorOK;
req["gsr_ok"]  = sensor.gsrSensorOK;
req["temp_ok"] = sensor.tempSensorOK;
req["finger"]  = sensor.fingerDetected;
req["ir_raw"]  = sensor.irRaw;
req["ppg_ac"]  = acSignal;

if (sensor.ppgSensorOK && sensor.fingerDetected && hr > 0.0f) req["hr"] = hr;
else req["hr"] = nullptr;

if (sensor.ppgSensorOK && sensor.fingerDetected && hrv > 0.0f) req["hrv"] = hrv;
else req["hrv"] = nullptr;

if (sensor.gsrSensorOK) req["gsr"] = sensor.gsrFiltered;
else req["gsr"] = nullptr;

if (sensor.tempSensorOK) req["temp"] = sensor.temperature;
else req["temp"] = nullptr;
```
Also **remove the early `return`** when `hr <= 0 || hrv <= 0` — always POST the real status so the backend dashboard immediately knows a sensor is disconnected or no finger is placed!

## 5. CRITICAL: Do NOT clamp missing `pain_level` to `0.0`!
Replace the response parsing block in `requestPainPrediction()`:
```cpp
if (!err && res["prediction_valid"].as<bool>() && !res["pain_level"].isNull() && res["pain_level"].is<float>()) {
    painLevel = res["pain_level"].as<float>();
    if (painLevel < 0.0f) painLevel = 0.0f;
    if (painLevel > 10.0f) painLevel = 10.0f;
    apiStatus = res["prediction_status"].as<String>();  // COMPLETE or PARTIAL
    backendConnected = true;
} else if (!err && res["prediction_valid"].is<bool>() && !res["prediction_valid"].as<bool>()) {
    // Backend is connected, but refused to fabricate a fake pain score due to missing sensors!
    painLevel = -1.0f;   // Dashboard displays "--" instead of fake 0.00!
    apiStatus = res["model_note"].as<String>();
    backendConnected = true;
} else {
    painLevel = -1.0f;
    apiStatus = "Invalid API Response";
    backendConnected = false;
}
```

## 6. Windows Firewall & IP Check
- Connect laptop **first** to `GeoPathos_AI` (`12345678`) so DHCP assigns `192.168.4.2`.
- Verify with `ipconfig`.
- Allow TCP port `8000` inbound in Windows Firewall (once).
