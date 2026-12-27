"""
Comprehensive Hospital-Safety Automated Test Suite for GeoPathos Backend + ML Bridge.
Runs 22 strict assertions covering disconnected sensors, sentinel errors, out-of-range
values, partial predictions, alert gating, statistics exclusion, CSV/JSON null export,
API explorer, and Python ML bridge parity.
"""

import json
import subprocess
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
JAR = ROOT / "backend" / "target" / "geopathos-backend-1.0.0.jar"
PORT = 8098
BASE = f"http://127.0.0.1:{PORT}"


def req(method, path, body=None):
    url = BASE + path
    data = None
    headers = {}
    if body is not None:
        data = json.dumps(body).encode("utf-8")
        headers["Content-Type"] = "application/json"
    r = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(r, timeout=5) as resp:
            raw = resp.read().decode("utf-8")
            try:
                return resp.status, json.loads(raw)
            except Exception:
                return resp.status, raw
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8")
        try:
            return e.code, json.loads(raw)
        except Exception:
            return e.code, raw


def wait_ready():
    for _ in range(40):
        try:
            code, data = req("GET", "/api/health")
            if code == 200 and data.get("status") == "ok":
                return
        except Exception:
            pass
        time.sleep(0.4)
    raise RuntimeError("Backend did not become ready in time")


def run_java_tests():
    passed = 0
    failed = 0

    def check(name, cond, detail=""):
        nonlocal passed, failed
        if cond:
            print(f"  [PASS] {name}")
            passed += 1
        else:
            print(f"  [FAIL] {name} -> {detail}")
            failed += 1

    print("\n=== SPRING BOOT HOSPITAL-SAFETY TESTS ===")

    # 1. All sensors disconnected (all null + flags false)
    req("DELETE", "/api/history")
    c, d = req("POST", "/predict", {"hr": None, "hrv": None, "gsr": None, "temp": None, "ppg_ok": False, "gsr_ok": False, "temp_ok": False, "finger": False})
    check("1. All disconnected -> HTTP 200, BLOCKED, pain_level=null", c == 200 and d["prediction_valid"] is False and d["pain_level"] is None and d["prediction_status"] == "BLOCKED", d)
    _, rec = req("GET", "/api/latest")
    check("2. All disconnected -> stored vitals strictly NULL (no fake 0.0)", rec["hr"] is None and rec["hrv"] is None and rec["gsr"] is None and rec["temperature"] is None and rec["painLevel"] is None, rec)
    _, al = req("GET", "/api/alerts")
    check("3. All disconnected -> SENSOR_FAULT raised, NO fake PAIN alert", all(a["metric"] != "PAIN" for a in al) and any(a["level"] == "SENSOR_FAULT" for a in al), al)

    # 2. MAX30102 disconnected while GSR + Temp connected
    c, d = req("POST", "/predict", {"hr": 82, "hrv": 35, "gsr": 2150, "temp": 36.7, "ppg_ok": False, "gsr_ok": True, "temp_ok": True, "finger": True})
    _, rec = req("GET", "/api/latest")
    check("4. MAX30102 off -> HR/HRV null, GSR/Temp real, pain BLOCKED", d["prediction_valid"] is False and d["pain_level"] is None and rec["hr"] is None and rec["hrv"] is None and rec["gsr"] == 2150.0 and rec["temperature"] == 36.7, (d, rec))

    # 3. No finger on MAX30102 (even if stale hr/hrv numbers sent!)
    c, d = req("POST", "/predict", {"hr": 79, "hrv": 38, "gsr": 2200, "temp": 36.6, "ppg_ok": True, "gsr_ok": True, "temp_ok": True, "finger": False})
    _, rec = req("GET", "/api/latest")
    check("5. No finger -> stale HR/HRV rejected, pain BLOCKED", d["prediction_valid"] is False and d["pain_level"] is None and d["sensor_status"]["hr"] == "NO_FINGER" and rec["hr"] is None, (d, rec))

    # 4. DS18B20 disconnected sentinel -127.0 C -> Temp null, PARTIAL prediction still valid (3/4 with HR)
    c, d = req("POST", "/predict", {"hr": 85, "hrv": 30, "gsr": 2300, "temp": -127.0, "ppg_ok": True, "gsr_ok": True, "temp_ok": True, "finger": True})
    _, rec = req("GET", "/api/latest")
    check("6. DS18B20 -127C sentinel -> Temp null, PARTIAL pain computed", d["prediction_valid"] is True and d["prediction_status"] == "PARTIAL" and rec["temperature"] is None and d["sensor_status"]["temperature"] == "DISCONNECTED", (d, rec))

    # 5. DS18B20 power-on reset sentinel 85.0 C -> Temp null, NO false fever alert!
    req("DELETE", "/api/alerts")
    c, d = req("POST", "/predict", {"hr": 74, "hrv": 44, "gsr": 2050, "temp": 85.0, "ppg_ok": True, "gsr_ok": True, "temp_ok": True, "finger": True})
    _, rec = req("GET", "/api/latest")
    _, al = req("GET", "/api/alerts")
    check("7. DS18B20 85C reset sentinel -> Temp null, NO fever alert", rec["temperature"] is None and d["sensor_status"]["temperature"] == "DISCONNECTED" and all(a["metric"] != "TEMP" for a in al), (rec, al))

    # 6. Floating/open tinyGSR pin (ADC <= 50 or >= 4000)
    c, d = req("POST", "/predict", {"hr": 78, "hrv": 40, "gsr": 12, "temp": 36.6, "ppg_ok": True, "gsr_ok": True, "temp_ok": True, "finger": True})
    _, rec = req("GET", "/api/latest")
    check("8. Floating GSR=12 -> GSR null, status DISCONNECTED, PARTIAL", rec["gsr"] is None and d["sensor_status"]["gsr"] == "DISCONNECTED" and d["prediction_status"] == "PARTIAL", (d, rec))

    c, d = req("POST", "/predict", {"hr": 78, "hrv": 40, "gsr": 4095, "temp": 36.6, "ppg_ok": True, "gsr_ok": True, "temp_ok": True, "finger": True})
    _, rec = req("GET", "/api/latest")
    check("9. Saturated GSR=4095 -> GSR null, status DISCONNECTED", rec["gsr"] is None and d["sensor_status"]["gsr"] == "DISCONNECTED", (d, rec))

    # 7. HRV zero (waiting for beats) -> HRV null, NOT max stress/pain!
    c, d = req("POST", "/predict", {"hr": 70, "hrv": 0, "gsr": 2050, "temp": 36.6, "ppg_ok": True, "gsr_ok": True, "temp_ok": True, "finger": True})
    _, rec = req("GET", "/api/latest")
    check("10. HRV=0 -> HRV null (WAITING_BEATS), low pain not falsely spiked", rec["hrv"] is None and d["sensor_status"]["hrv"] == "WAITING_BEATS" and d["pain_level"] < 2.0, (d, rec))

    # 8. Two sensors missing (HRV=0 + Temp=-127) -> BLOCKED (only 2/4 valid)
    c, d = req("POST", "/predict", {"hr": 90, "hrv": 0, "gsr": 2400, "temp": -127.0, "ppg_ok": True, "gsr_ok": True, "temp_ok": True, "finger": True})
    check("11. Only 2/4 sensors valid -> pain BLOCKED (null)", d["prediction_valid"] is False and d["pain_level"] is None and d["prediction_status"] == "BLOCKED", d)

    # 9. Garbage out-of-range values
    c, d = req("POST", "/predict", {"hr": 999, "hrv": 500, "gsr": -50, "temp": 120.0})
    check("12. Out-of-range garbage -> ALL rejected, BLOCKED", d["prediction_valid"] is False and d["pain_level"] is None and set(d["missing_sensors"]) == {"hr", "hrv", "gsr", "temperature"}, d)

    # 10. Clean monotonic check on 4 valid sensors: Calm < Mild < Moderate < Severe
    req("DELETE", "/api/history")
    _, calm = req("POST", "/predict", {"hr": 68, "hrv": 52, "gsr": 2040, "temp": 36.6, "ppg_ok": True, "gsr_ok": True, "temp_ok": True, "finger": True})
    _, mild = req("POST", "/predict", {"hr": 84, "hrv": 36, "gsr": 2250, "temp": 36.8, "ppg_ok": True, "gsr_ok": True, "temp_ok": True, "finger": True})
    _, mod  = req("POST", "/predict", {"hr": 102, "hrv": 24, "gsr": 2580, "temp": 37.3, "ppg_ok": True, "gsr_ok": True, "temp_ok": True, "finger": True})
    _, sev  = req("POST", "/predict", {"hr": 128, "hrv": 12, "gsr": 2980, "temp": 38.2, "ppg_ok": True, "gsr_ok": True, "temp_ok": True, "finger": True})
    check("13. Complete valid readings -> Calm < Mild < Moderate < Severe",
          calm["prediction_status"] == "COMPLETE" and sev["prediction_status"] == "COMPLETE"
          and calm["pain_level"] < mild["pain_level"] < mod["pain_level"] < sev["pain_level"]
          and calm["pain_level"] < 2.0 and sev["pain_level"] >= 7.0,
          (calm["pain_level"], mild["pain_level"], mod["pain_level"], sev["pain_level"]))

    # 11. Statistics MUST exclude disconnected NULL readings
    req("POST", "/predict", {"hr": None, "hrv": None, "gsr": None, "temp": -127, "ppg_ok": False, "gsr_ok": False, "temp_ok": False, "finger": False})
    _, st = req("GET", "/api/stats")
    expected_avg_hr = round((68 + 84 + 102 + 128) / 4.0, 2)
    check("14. Stats exclude disconnected NULL readings accurately",
          st["total_readings"] == 5 and st["hr"]["count"] == 4 and st["hr"]["excluded_unavailable"] == 1 and st["hr"]["avg"] == expected_avg_hr,
          st["hr"])

    # 12. Per-sensor API accurately reports latest disconnected state & excludes nulls from series
    _, hr_api = req("GET", "/api/sensors/hr")
    check("15. /api/sensors/hr -> connected=false, unavailable_count=1, valid_count=4",
          hr_api["connected"] is False and hr_api["valid_count"] == 4 and hr_api["unavailable_count"] == 1 and len(hr_api["series"]) == 4,
          hr_api)

    # 13. CSV export leaves disconnected values BLANK (never 0.0!)
    _, csv_txt = req("GET", "/api/export.csv")
    last_line = [ln for ln in csv_txt.strip().splitlines() if ln][-1]
    check("16. CSV export leaves disconnected fields empty (not 0.0)",
          ",ESP32,,,,,,0,false,BLOCKED," in last_line, last_line)

    # 14. Static UI & API Docs reachable
    c1, _ = req("GET", "/")
    c2, _ = req("GET", "/api-docs.html")
    c3, docs = req("GET", "/api/docs")
    check("17. Dashboard, API Explorer, /api/docs all HTTP 200", c1 == 200 and c2 == 200 and c3 == 200 and docs["total_endpoints"] == 50)

    return passed, failed


def run_ml_tests():
    print("\n=== PYTHON ML BRIDGE HOSPITAL-SAFETY TESTS ===")
    sys.path.insert(0, str(ROOT / "ml-service"))
    import main as ml  # noqa

    passed = 0
    failed = 0

    def check(name, cond, detail=""):
        nonlocal passed, failed
        if cond:
            print(f"  [PASS] {name}")
            passed += 1
        else:
            print(f"  [FAIL] {name} -> {detail}")
            failed += 1

    r1 = ml.predict_esp32(ml.Esp32PredictInput(hr=80, hrv=35, gsr=2100, temp=36.6, finger=False))
    check("18. ML bridge blocks when finger=False", r1["prediction_valid"] is False and r1["pain_level"] is None, r1)

    r2 = ml.predict_esp32(ml.Esp32PredictInput(hr=80, hrv=35, gsr=20, temp=-127.0))
    check("19. ML bridge rejects GSR=20 & DS18B20=-127C", r2["prediction_valid"] is False and r2["sensor_status"]["gsr"] == "DISCONNECTED" and r2["sensor_status"]["temperature"] == "DISCONNECTED", r2)

    r3 = ml.predict_esp32(ml.Esp32PredictInput(hr=75, hrv=0, gsr=2050, temp=36.6))
    check("20. ML bridge marks HRV=0 WAITING_BEATS, PARTIAL", r3["prediction_valid"] is True and r3["prediction_status"] == "PARTIAL" and r3["sensor_status"]["hrv"] == "WAITING_BEATS", r3)

    r4 = ml.predict_esp32(ml.Esp32PredictInput(hr=68, hrv=52, gsr=2040, temp=36.6, ppg_ok=True, gsr_ok=True, temp_ok=True, finger=True))
    check("21. ML bridge valid calm -> COMPLETE low pain", r4["prediction_valid"] is True and r4["prediction_status"] == "COMPLETE" and r4["pain_level"] < 2.0, r4)

    r5 = ml.predict_esp32(ml.Esp32PredictInput(hr=128, hrv=12, gsr=2980, temp=38.2, ppg_ok=True, gsr_ok=True, temp_ok=True, finger=True))
    check("22. ML bridge valid severe -> COMPLETE high pain", r5["prediction_valid"] is True and r5["pain_level"] >= 7.0, r5)

    return passed, failed


if __name__ == "__main__":
    proc = subprocess.Popen(
        [
            "java", "-jar", str(JAR),
            "--server.address=127.0.0.1",
            f"--server.port={PORT}",
            "--spring.profiles.active=memory",
            "--geopathos.esp32.poll-enabled=false",
            "--geopathos.ml.enabled=false",
        ],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    try:
        wait_ready()
        p1, f1 = run_java_tests()
        p2, f2 = run_ml_tests()
        total_p = p1 + p2
        total_f = f1 + f2
        print(f"\nSUMMARY: {total_p} passed, {total_f} failed")
        sys.exit(1 if total_f else 0)
    finally:
        proc.terminate()
        try:
            proc.wait(timeout=5)
        except Exception:
            proc.kill()
