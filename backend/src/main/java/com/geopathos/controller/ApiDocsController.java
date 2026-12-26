package com.geopathos.controller;

import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Offline JSON catalog of every REST API endpoint in GeoPathos Backend.
 */
@RestController
@RequestMapping("/api")
public class ApiDocsController {

    private static Map<String, Object> ep(String group, String method, String path, String description, String sampleBody) {
        return Map.of(
                "group", group,
                "method", method,
                "path", path,
                "description", description,
                "sample_body", sampleBody == null ? "" : sampleBody
        );
    }

    @GetMapping("/docs")
    public Map<String, Object> catalog() {
        List<Map<String, Object>> endpoints = List.of(
                // Prediction
                ep("Prediction", "POST", "/predict", "ESP32 main endpoint — calculates pain_level (0–10), saves reading, raises alerts, broadcasts SSE", "{\"hr\":88.5,\"hrv\":31.2,\"gsr\":2420,\"temp\":36.9}"),
                ep("Prediction", "POST", "/api/predict", "Alias of POST /predict", "{\"hr\":88.5,\"hrv\":31.2,\"gsr\":2420,\"temp\":36.9}"),
                ep("Prediction", "POST", "/api/predict/preview", "Dry-run pain calculation WITHOUT saving or triggering alerts", "{\"hr\":105,\"hrv\":22,\"gsr\":2650,\"temp\":37.3}"),
                ep("Prediction", "POST", "/api/predict/batch", "Batch predict and save multiple readings in one request", "[{\"hr\":70,\"hrv\":50,\"gsr\":2050,\"temp\":36.6},{\"hr\":118,\"hrv\":18,\"gsr\":2800,\"temp\":37.9}]"),
                ep("Prediction", "POST", "/api/predict/raw", "Direct 6-feature proxy to pain_scale_model.joblib via Python ML bridge", "{\"bvp\":12.5,\"eda\":1.8,\"x\":-0.1,\"y\":0.2,\"z\":9.8,\"temperature\":34.5}"),

                // Sensors
                ep("Sensors", "GET", "/api/sensors/latest", "Combined latest values from all sensors + pain score", null),
                ep("Sensors", "GET", "/api/sensors/hr?limit=60", "Heart Rate (MAX30102) latest, stats & time-series", null),
                ep("Sensors", "GET", "/api/sensors/hrv?limit=60", "HRV / RMSSD (MAX30102) latest, stats & time-series", null),
                ep("Sensors", "GET", "/api/sensors/gsr?limit=60", "GSR conductance (tinyGSR) latest, baseline delta, stats & series", null),
                ep("Sensors", "GET", "/api/sensors/temperature?limit=60", "Temperature (DS18B20) latest, stats & time-series", null),
                ep("Sensors", "GET", "/api/sensors/pain?limit=60", "Pain intensity latest, severity, factors & time-series", null),
                ep("Sensors", "GET", "/api/sensors/ppg", "Live PPG IR/AC, finger status, signal quality & sampling Hz", null),

                // Readings CRUD
                ep("Readings", "GET", "/api/latest", "Most recent stored reading", null),
                ep("Readings", "GET", "/api/readings?limit=100", "Filter readings (deviceId, source, severity, minPain, maxPain, from, to)", null),
                ep("Readings", "GET", "/api/readings/1", "Fetch single reading by ID", null),
                ep("Readings", "DELETE", "/api/readings/1", "Delete single reading by ID", null),
                ep("Readings", "GET", "/api/history?limit=100", "Recent readings history", null),
                ep("Readings", "DELETE", "/api/history", "Clear all readings and alerts", null),

                // Analytics & Dashboard
                ep("Analytics", "GET", "/api/dashboard", "Complete dashboard snapshot (latest, averages, alerts, ESP32 & ML status)", null),
                ep("Analytics", "GET", "/api/stats", "Full min/max/avg stats, severity distribution, counts by source/device", null),
                ep("Analytics", "GET", "/api/stats/summary", "Compact summary metrics", null),

                // Alerts
                ep("Alerts", "GET", "/api/alerts?limit=20", "List alerts (optional filters: level, metric)", null),
                ep("Alerts", "GET", "/api/alerts/stats", "Alert counts grouped by level and metric", null),
                ep("Alerts", "DELETE", "/api/alerts/1", "Dismiss/delete single alert by ID", null),
                ep("Alerts", "DELETE", "/api/alerts", "Clear all alerts", null),

                // ESP32 Device
                ep("ESP32 Device", "GET", "/api/device/status", "ESP32 connection status, last contact & live sensor flags", null),
                ep("ESP32 Device", "GET", "/api/device/raw", "Proxy GET http://192.168.4.1/data from ESP32 directly", null),
                ep("ESP32 Device", "POST", "/api/device/calibrate", "Trigger remote 5s GSR calibration on ESP32", "{}"),
                ep("ESP32 Device", "GET", "/api/device/polling", "Get ESP32 polling state", null),
                ep("ESP32 Device", "POST", "/api/device/polling", "Enable/disable ESP32 /data polling", "{\"enabled\":true}"),
                ep("ESP32 Device", "PUT", "/api/device/config", "Update ESP32 base URL dynamically (no restart)", "{\"baseUrl\":\"http://192.168.4.1\",\"pollEnabled\":true}"),

                // Thresholds
                ep("Thresholds", "GET", "/api/thresholds", "Read resting baselines & alert thresholds", null),
                ep("Thresholds", "PUT", "/api/thresholds", "Update baselines or alert thresholds", "{\"gsrBaseline\":2048,\"restingHr\":72,\"restingHrv\":45,\"moderatePainAlert\":4.5,\"severePainAlert\":7.0,\"highTempAlert\":37.8,\"highHrAlert\":115}"),
                ep("Thresholds", "POST", "/api/thresholds", "Update baselines or alert thresholds (POST alias)", "{\"restingHr\":74}"),
                ep("Thresholds", "POST", "/api/thresholds/reset", "Reset thresholds to defaults", "{}"),

                // Simulator
                ep("Simulator", "GET", "/api/simulator", "Check simulator status & available modes", null),
                ep("Simulator", "POST", "/api/simulator", "Set simulator running state & mode", "{\"running\":true,\"mode\":\"wave\"}"),
                ep("Simulator", "POST", "/api/simulator/start?mode=moderate", "Start simulator (wave/calm/mild/moderate/severe)", "{}"),
                ep("Simulator", "POST", "/api/simulator/stop", "Stop simulator", "{}"),
                ep("Simulator", "POST", "/api/simulator/step", "Generate exactly 1 simulated reading now", "{}"),

                // ML Engine
                ep("ML Engine", "GET", "/api/ml/status", "Probe Python ML bridge status & model note", null),
                ep("ML Engine", "POST", "/api/ml/toggle", "Enable/disable Python ML bridge calls at runtime", "{\"enabled\":true}"),
                ep("ML Engine", "GET", "/api/ml/features", "Show ESP32 vs pain_scale_model.joblib feature mapping", null),

                // Streaming & Export
                ep("Export & Stream", "GET", "/api/stream", "Server-Sent Events (SSE) live stream", null),
                ep("Export & Stream", "GET", "/api/stream/status", "Active SSE dashboard clients count", null),
                ep("Export & Stream", "GET", "/api/export.csv", "Download all readings as CSV", null),
                ep("Export & Stream", "GET", "/api/export.json", "Download readings, alerts, stats & thresholds as JSON", null),

                // System
                ep("System", "GET", "/api/health", "Backend health check & uptime", null),
                ep("System", "GET", "/api/info", "App version, Java version, storage & docs links", null),
                ep("System", "GET", "/api/docs", "This JSON API catalog", null)
        );
        return Map.of(
                "title", "GeoPathos AI Health Monitor REST API",
                "version", "1.0.0",
                "total_endpoints", endpoints.size(),
                "endpoints", endpoints
        );
    }
}
