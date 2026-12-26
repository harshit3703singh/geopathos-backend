"""
GeoPathos AI/ML Pain Prediction Bridge Service (FastAPI, port 8001)

Hospital-safe sensor validation mirrors Java SensorValidator.java:
  - Rejects disconnected flags (ppg_ok/gsr_ok/temp_ok=false, finger=false)
  - Rejects DS18B20 error sentinels (-127 C and 85 C)
  - Rejects floating/open/shorted tinyGSR ADC values (<= 50 or >= 4000)
  - Rejects zero HRV, NaN/Inf, and out-of-range vitals
  - Returns pain_level: None (JSON null) whenever critical sensors are missing
"""

import math
from pathlib import Path
from typing import Dict, List, Optional
from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, Field

MODEL_PATH = (
    Path(__file__).resolve().parent.parent
    / "ai-ml"
    / "geo_dataset_demo"
    / "demo_processed"
    / "pain_scale_model.joblib"
)

model = None
model_features = ["bvp", "eda", "x", "y", "z", "temperature"]
model_load_error: Optional[str] = None

try:
    import joblib
    import pandas as pd

    if MODEL_PATH.exists():
        bundle = joblib.load(MODEL_PATH)
        model = bundle["model"]
        model_features = list(bundle["features"])
    else:
        model_load_error = f"Model file not found at {MODEL_PATH}"
except Exception as exc:
    model_load_error = f"{type(exc).__name__}: {exc}"

app = FastAPI(title="GeoPathos AI/ML Pain Bridge", version="1.1.0")


class RawModelInput(BaseModel):
    bvp: float = Field(..., allow_inf_nan=False)
    eda: float = Field(..., allow_inf_nan=False)
    x: float = Field(..., allow_inf_nan=False)
    y: float = Field(..., allow_inf_nan=False)
    z: float = Field(..., allow_inf_nan=False)
    temperature: float = Field(..., allow_inf_nan=False)


class Esp32PredictInput(BaseModel):
    hr: Optional[float] = None
    hrv: Optional[float] = None
    gsr: Optional[float] = None
    temp: Optional[float] = None
    ppg_ok: Optional[bool] = None
    gsr_ok: Optional[bool] = None
    temp_ok: Optional[bool] = None
    finger: Optional[bool] = None
    bvp: Optional[float] = None
    eda: Optional[float] = None
    x: Optional[float] = None
    y: Optional[float] = None
    z: Optional[float] = None


def is_finite(val: Optional[float]) -> bool:
    return val is not None and math.isfinite(val)


def clamp(v: float, lo: float, hi: float) -> float:
    return max(lo, min(hi, v))


def classify_severity(pain_level: float) -> str:
    if pain_level < 2.0:
        return "No / Minimal Pain"
    if pain_level < 4.5:
        return "Mild Pain"
    if pain_level < 7.0:
        return "Moderate Pain"
    return "Severe Pain"


def to_scale(pain_level: float) -> int:
    if pain_level < 2.0:
        return 1
    if pain_level < 4.5:
        return 2
    if pain_level < 7.0:
        return 3
    return 5


def validate_esp32(values: Esp32PredictInput):
    status: Dict[str, str] = {}
    missing: List[str] = []

    hr = None
    if values.ppg_ok is False:
        status["hr"] = "DISCONNECTED"
    elif values.finger is False:
        status["hr"] = "NO_FINGER"
    elif not is_finite(values.hr):
        status["hr"] = "MISSING"
    elif values.hr < 30.0 or values.hr > 240.0:
        status["hr"] = "DISCONNECTED" if values.hr <= 0 else "OUT_OF_RANGE"
    else:
        hr = round(values.hr, 2)
        status["hr"] = "OK"
    if hr is None:
        missing.append("hr")

    hrv = None
    if values.ppg_ok is False:
        status["hrv"] = "DISCONNECTED"
    elif values.finger is False:
        status["hrv"] = "NO_FINGER"
    elif not is_finite(values.hrv):
        status["hrv"] = "MISSING"
    elif values.hrv <= 0.0:
        status["hrv"] = "WAITING_BEATS"
    elif values.hrv < 1.0 or values.hrv > 250.0:
        status["hrv"] = "OUT_OF_RANGE"
    else:
        hrv = round(values.hrv, 2)
        status["hrv"] = "OK"
    if hrv is None:
        missing.append("hrv")

    gsr = None
    if values.gsr_ok is False:
        status["gsr"] = "DISCONNECTED"
    elif not is_finite(values.gsr):
        status["gsr"] = "MISSING"
    elif values.gsr <= 50.0 or values.gsr >= 4000.0:
        status["gsr"] = "DISCONNECTED"
    else:
        gsr = round(values.gsr, 2)
        status["gsr"] = "OK"
    if gsr is None:
        missing.append("gsr")

    temp = None
    if values.temp_ok is False:
        status["temperature"] = "DISCONNECTED"
    elif not is_finite(values.temp):
        status["temperature"] = "MISSING"
    elif abs(values.temp - (-127.0)) < 0.1 or abs(values.temp - 85.0) < 0.05:
        status["temperature"] = "DISCONNECTED"
    elif values.temp < 25.0 or values.temp > 45.0:
        status["temperature"] = "OUT_OF_RANGE"
    else:
        temp = round(values.temp, 2)
        status["temperature"] = "OK"
    if temp is None:
        missing.append("temperature")

    return hr, hrv, gsr, temp, status, missing


@app.get("/health")
def health():
    note = (
        f"Loaded joblib model with features {model_features}."
        if model is not None
        else f"Joblib model not loaded ({model_load_error}). Using hospital-safe physiological bridge."
    )
    return {
        "status": "ok",
        "model_loaded": model is not None,
        "model_path": str(MODEL_PATH),
        "expected_features": model_features,
        "load_error": model_load_error,
        "note": note,
    }


@app.post("/predict/raw")
def predict_raw(values: RawModelInput):
    if model is None:
        raise HTTPException(
            status_code=503,
            detail=f"Trained joblib model is not loaded: {model_load_error}",
        )
    row = pd.DataFrame(
        [[getattr(values, name) for name in model_features]],
        columns=model_features,
    )
    pred = int(model.predict(row)[0])
    confidence = 0.75
    if hasattr(model, "predict_proba"):
        probs = model.predict_proba(row)[0]
        confidence = round(float(max(probs)), 3)

    scale_to_level = {1: 1.5, 2: 3.5, 3: 6.0, 5: 8.8}
    pain_level = float(scale_to_level.get(pred, clamp(pred * 2.0, 0.0, 10.0)))
    return {
        "pain_scale": pred,
        "pain_level": round(pain_level, 2),
        "prediction_valid": True,
        "prediction_status": "COMPLETE",
        "severity": classify_severity(pain_level),
        "confidence": confidence,
        "prediction_source": "JOBLIB_RANDOM_FOREST",
        "model_note": f"Direct inference on pain_scale_model.joblib using {model_features}.",
    }


@app.post("/predict")
def predict_esp32(values: Esp32PredictInput):
    hr, hrv, gsr, temp, status, missing = validate_esp32(values)
    valid_count = 4 - len(missing)

    if hr is None or valid_count < 3:
        reason = (
            "Prediction blocked: no finger detected on MAX30102."
            if status.get("hr") == "NO_FINGER"
            else f"Prediction blocked: insufficient valid sensors ({valid_count}/4). Missing/faulty: {', '.join(missing)}."
        )
        return {
            "pain_level": None,
            "pain_scale": 0,
            "prediction_valid": False,
            "prediction_status": "BLOCKED",
            "severity": "Unavailable — Sensor Fault",
            "confidence": 0.0,
            "prediction_source": "BLOCKED_MISSING_SENSORS",
            "sensor_status": status,
            "missing_sensors": missing,
            "model_note": reason,
            "contributing_factors": {},
        }

    # If all 6 features for the shipped joblib model are valid & present, run it directly
    if (
        model is not None
        and temp is not None
        and is_finite(values.bvp)
        and is_finite(values.eda)
        and is_finite(values.x)
        and is_finite(values.y)
        and is_finite(values.z)
    ):
        return predict_raw(
            RawModelInput(
                bvp=values.bvp,
                eda=values.eda,
                x=values.x,
                y=values.y,
                z=values.z,
                temperature=temp,
            )
        )

    factors: Dict[str, float] = {}
    weighted = 0.0
    total_w = 0.0
    high_signals = 0

    if hr is not None:
        s = clamp((hr - 72.0) / 55.0, 0.0, 1.0)
        weighted += s * 3.4
        total_w += 3.4
        if s > 0.55:
            high_signals += 1
        factors["hr_contribution"] = round(s * 3.4, 2)
    if hrv is not None:
        s = clamp((45.0 - hrv) / 35.0, 0.0, 1.0)
        weighted += s * 3.1
        total_w += 3.1
        if s > 0.55:
            high_signals += 1
        factors["hrv_contribution"] = round(s * 3.1, 2)
    if gsr is not None:
        s = clamp((gsr - 650.0) / 550.0, 0.0, 1.0) if gsr < 1200 else clamp(abs(gsr - 2048.0) / 900.0, 0.0, 1.0)
        weighted += s * 2.5
        total_w += 2.5
        if s > 0.55:
            high_signals += 1
        factors["gsr_contribution"] = round(s * 2.5, 2)
    if temp is not None:
        s = clamp(abs(temp - 36.6) / 2.2, 0.0, 1.0)
        weighted += s * 1.0
        total_w += 1.0
        factors["temp_contribution"] = round(s * 1.0, 2)

    raw_pain = (weighted / total_w) * 10.0
    if high_signals >= 2:
        raw_pain += 0.6
    if high_signals >= 3:
        raw_pain += 0.5
    pain_level = round(clamp(raw_pain, 0.0, 10.0), 2)
    partial = valid_count < 4

    return {
        "pain_level": float(pain_level),
        "pain_scale": to_scale(pain_level),
        "prediction_valid": True,
        "prediction_status": "PARTIAL" if partial else "COMPLETE",
        "severity": classify_severity(pain_level),
        "confidence": 0.62 if partial else 0.78,
        "prediction_source": "PYTHON_PHYSIOLOGICAL_BRIDGE",
        "sensor_status": status,
        "missing_sensors": missing,
        "model_note": (
            f"Partial prediction using {valid_count}/4 sensors (missing: {', '.join(missing)})."
            if partial
            else "Physiological bridge using all 4 valid ESP32 sensors (no accelerometer present for joblib model)."
        ),
        "contributing_factors": factors,
    }
