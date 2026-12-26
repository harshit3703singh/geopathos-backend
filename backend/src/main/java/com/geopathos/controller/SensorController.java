package com.geopathos.controller;

import com.geopathos.model.SensorReading;
import com.geopathos.service.Esp32PollerService;
import com.geopathos.service.PainTelemetryService;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Dedicated per-sensor APIs for MAX30102 (HR, HRV, PPG), tinyGSR (GSR),
 * DS18B20 (Temperature), and computed Pain Intensity.
 */
@RestController
@RequestMapping("/api/sensors")
public class SensorController {

    private final PainTelemetryService telemetryService;
    private final Esp32PollerService esp32Poller;

    public SensorController(PainTelemetryService telemetryService, Esp32PollerService esp32Poller) {
        this.telemetryService = telemetryService;
        this.esp32Poller = esp32Poller;
    }

    @GetMapping("/latest")
    public Map<String, Object> latestAll() {
        SensorReading latest = telemetryService.getLatest();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("available", latest != null);
        if (latest != null) {
            out.put("reading_id", latest.id());
            out.put("recorded_at", latest.recordedAt());
            out.put("source", latest.source());
            out.put("hr_bpm", latest.hr());
            out.put("hrv_rmssd_ms", latest.hrv());
            out.put("gsr_adc", latest.gsr());
            out.put("temperature_c", latest.temperature());
            out.put("pain_level", latest.painLevel());
            out.put("pain_scale", latest.painScale());
            out.put("prediction_valid", latest.predictionValid());
            out.put("prediction_status", latest.predictionStatus());
            out.put("sensor_status", latest.sensorStatus());
            out.put("missing_sensors", latest.missingSensors());
            out.put("severity", latest.severity());
            out.put("finger_detected", latest.fingerDetected());
            out.put("ir_raw", latest.irRaw());
            out.put("ppg_ac", latest.ppgAc());
        }
        return out;
    }

    @GetMapping("/hr")
    public Map<String, Object> heartRate(@RequestParam(defaultValue = "60") int limit) {
        return telemetryService.buildSensorDetail("hr", limit);
    }

    @GetMapping("/hrv")
    public Map<String, Object> hrv(@RequestParam(defaultValue = "60") int limit) {
        return telemetryService.buildSensorDetail("hrv", limit);
    }

    @GetMapping("/gsr")
    public Map<String, Object> gsr(@RequestParam(defaultValue = "60") int limit) {
        return telemetryService.buildSensorDetail("gsr", limit);
    }

    @GetMapping("/temperature")
    public Map<String, Object> temperature(@RequestParam(defaultValue = "60") int limit) {
        return telemetryService.buildSensorDetail("temperature", limit);
    }

    @GetMapping("/pain")
    public Map<String, Object> pain(@RequestParam(defaultValue = "60") int limit) {
        return telemetryService.buildSensorDetail("pain", limit);
    }

    @GetMapping("/ppg")
    public Map<String, Object> ppgLive() {
        Map<String, Object> dev = esp32Poller.getLiveStatus();
        SensorReading latest = telemetryService.getLatest();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("esp32_connected", esp32Poller.isConnected());
        out.put("ir_raw", dev.getOrDefault("ir_raw", latest == null ? null : latest.irRaw()));
        out.put("ir_filtered", dev.get("ir_filtered"));
        out.put("ppg_ac", dev.getOrDefault("ppg_ac", latest == null ? null : latest.ppgAc()));
        out.put("finger", dev.getOrDefault("finger", latest == null ? null : latest.fingerDetected()));
        out.put("signal_quality", dev.get("signal_quality"));
        out.put("signal_quality_label", dev.get("signal_quality_label"));
        out.put("sampling_hz", dev.get("sampling_hz"));
        out.put("ibi_ms", dev.get("ibi_ms"));
        return out;
    }
}
