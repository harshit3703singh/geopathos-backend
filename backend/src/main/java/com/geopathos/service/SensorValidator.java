package com.geopathos.service;

import com.geopathos.model.PainPredictionRequest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Hospital-grade per-sensor validator.
 * Rejects disconnected flags, no-finger readings, DS18B20 error sentinels (-127 C, 85 C),
 * floating/shorted GSR ADC readings (<= 50 or >= 4000), zero HRV, NaN/Inf, and out-of-range values.
 * Never fabricates default values for missing sensors.
 */
public final class SensorValidator {

    private SensorValidator() {}

    public record ValidatedReading(
            Double hr,
            Double hrv,
            Double gsr,
            Double temperature,
            Map<String, String> sensorStatus,
            List<String> missingSensors,
            int validCount
    ) {
        public boolean canPredictPain() {
            return hr != null && validCount >= 3;
        }

        public boolean isComplete() {
            return validCount == 4;
        }
    }

    public static ValidatedReading validate(PainPredictionRequest req) {
        Map<String, String> status = new LinkedHashMap<>();
        List<String> missing = new ArrayList<>();

        // ── Heart Rate (MAX30102) ─────────────────────────────────
        Double hr = null;
        if (Boolean.FALSE.equals(req.getPpgOk())) {
            status.put("hr", "DISCONNECTED");
        } else if (Boolean.FALSE.equals(req.getFinger())) {
            status.put("hr", "NO_FINGER");
        } else if (req.getHr() == null || !Double.isFinite(req.getHr())) {
            status.put("hr", "MISSING");
        } else if (req.getHr() < 30.0 || req.getHr() > 240.0) {
            status.put("hr", req.getHr() <= 0.0 ? "DISCONNECTED" : "OUT_OF_RANGE");
        } else {
            hr = round2(req.getHr());
            status.put("hr", "OK");
        }
        if (hr == null) missing.add("hr");

        // ── HRV / RMSSD (MAX30102) ────────────────────────────────
        Double hrv = null;
        if (Boolean.FALSE.equals(req.getPpgOk())) {
            status.put("hrv", "DISCONNECTED");
        } else if (Boolean.FALSE.equals(req.getFinger())) {
            status.put("hrv", "NO_FINGER");
        } else if (req.getHrv() == null || !Double.isFinite(req.getHrv())) {
            status.put("hrv", "MISSING");
        } else if (req.getHrv() <= 0.0) {
            status.put("hrv", "WAITING_BEATS");
        } else if (req.getHrv() < 1.0 || req.getHrv() > 250.0) {
            status.put("hrv", "OUT_OF_RANGE");
        } else {
            hrv = round2(req.getHrv());
            status.put("hrv", "OK");
        }
        if (hrv == null) missing.add("hrv");

        // ── GSR (ProtoCentral tinyGSR, 12-bit ESP32 ADC 0..4095) ──
        Double gsr = null;
        if (Boolean.FALSE.equals(req.getGsrOk())) {
            status.put("gsr", "DISCONNECTED");
        } else if (req.getGsr() == null || !Double.isFinite(req.getGsr())) {
            status.put("gsr", "MISSING");
        } else if (req.getGsr() <= 50.0 || req.getGsr() >= 4000.0) {
            status.put("gsr", "DISCONNECTED");
        } else {
            gsr = round2(req.getGsr());
            status.put("gsr", "OK");
        }
        if (gsr == null) missing.add("gsr");

        // ── Temperature (DS18B20) ─────────────────────────────────
        Double temp = null;
        if (Boolean.FALSE.equals(req.getTempOk())) {
            status.put("temperature", "DISCONNECTED");
        } else if (req.getTemp() == null || !Double.isFinite(req.getTemp())) {
            status.put("temperature", "MISSING");
        } else if (Math.abs(req.getTemp() - (-127.0)) < 0.1 || Math.abs(req.getTemp() - 85.0) < 0.05) {
            // DS18B20 error sentinels: -127 C = disconnected, 85 C = power-on reset
            status.put("temperature", "DISCONNECTED");
        } else if (req.getTemp() < 25.0 || req.getTemp() > 45.0) {
            status.put("temperature", "OUT_OF_RANGE");
        } else {
            temp = round2(req.getTemp());
            status.put("temperature", "OK");
        }
        if (temp == null) missing.add("temperature");

        int validCount = 4 - missing.size();
        return new ValidatedReading(hr, hrv, gsr, temp, status, missing, validCount);
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
