package com.geopathos.controller;

import com.geopathos.config.GeoPathosProperties;
import com.geopathos.model.AlertEvent;
import com.geopathos.model.DashboardSnapshot;
import com.geopathos.model.SensorReading;
import com.geopathos.service.Esp32PollerService;
import com.geopathos.service.PainEstimatorService;
import com.geopathos.service.PainTelemetryService;
import com.geopathos.service.TelemetryStreamService;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api")
public class TelemetryController {

    private final PainTelemetryService telemetryService;
    private final TelemetryStreamService streamService;
    private final Esp32PollerService esp32Poller;
    private final PainEstimatorService estimatorService;
    private final GeoPathosProperties props;

    public TelemetryController(PainTelemetryService telemetryService,
                               TelemetryStreamService streamService,
                               Esp32PollerService esp32Poller,
                               PainEstimatorService estimatorService,
                               GeoPathosProperties props) {
        this.telemetryService = telemetryService;
        this.streamService = streamService;
        this.esp32Poller = esp32Poller;
        this.estimatorService = estimatorService;
        this.props = props;
    }

    // ── System & Meta ───────────────────────────────────────────────

    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of(
                "status", "ok",
                "service", "geopathos-backend",
                "time", Instant.now(),
                "uptime_seconds", Duration.between(telemetryService.getBootTime(), Instant.now()).toSeconds(),
                "esp32_connected", esp32Poller.isConnected(),
                "ml_reachable", estimatorService.isMlReachable(),
                "sse_clients", streamService.clientCount()
        );
    }

    @GetMapping("/info")
    public Map<String, Object> info() {
        return Map.of(
                "app", "GeoPathos AI Health Monitor Backend",
                "version", "1.0.0",
                "java_version", System.getProperty("java.version"),
                "boot_time", telemetryService.getBootTime(),
                "esp32_url", esp32Poller.getBaseUrl(),
                "ml_url", props.getMl().getBaseUrl(),
                "storage", telemetryService.buildSnapshot().storageMode(),
                "docs_url", "/api/docs",
                "docs_ui_url", "/api-docs.html"
        );
    }

    @GetMapping("/dashboard")
    public DashboardSnapshot dashboard() {
        return telemetryService.buildSnapshot();
    }

    // ── Readings CRUD & Filtering ───────────────────────────────────

    @GetMapping("/latest")
    public ResponseEntity<SensorReading> latest() {
        SensorReading latest = telemetryService.getLatest();
        return latest == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(latest);
    }

    @GetMapping("/readings")
    public List<SensorReading> readings(
            @RequestParam(defaultValue = "100") int limit,
            @RequestParam(required = false) String deviceId,
            @RequestParam(required = false) String source,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) Double minPain,
            @RequestParam(required = false) Double maxPain,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to
    ) {
        return telemetryService.filterReadings(limit, deviceId, source, severity, minPain, maxPain, from, to);
    }

    @GetMapping("/readings/{id}")
    public ResponseEntity<SensorReading> getReading(@PathVariable long id) {
        return telemetryService.getReadingById(id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @DeleteMapping("/readings/{id}")
    public ResponseEntity<Map<String, Object>> deleteReading(@PathVariable long id) {
        boolean deleted = telemetryService.deleteReadingById(id);
        return deleted
                ? ResponseEntity.ok(Map.of("ok", true, "deleted_id", id))
                : ResponseEntity.notFound().build();
    }

    @GetMapping("/history")
    public List<SensorReading> history(@RequestParam(defaultValue = "100") int limit) {
        return telemetryService.getHistory(limit);
    }

    @DeleteMapping("/history")
    public Map<String, Object> clearHistory() {
        telemetryService.clearHistory();
        return Map.of("ok", true);
    }

    // ── Analytics / Stats ───────────────────────────────────────────

    @GetMapping("/stats")
    public Map<String, Object> stats() {
        return telemetryService.buildFullStats();
    }

    @GetMapping("/stats/summary")
    public Map<String, Object> statsSummary() {
        DashboardSnapshot s = telemetryService.buildSnapshot();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total_readings", s.totalReadings());
        out.put("valid_pain_readings", s.validPainReadings());
        out.put("avg_pain_level", s.avgPainLevel());
        out.put("max_pain_level", s.maxPainLevel());
        out.put("avg_hr", s.avgHr());
        out.put("avg_hrv", s.avgHrv());
        out.put("recent_alerts_count", s.recentAlerts().size());
        return out;
    }

    // ── Alerts ──────────────────────────────────────────────────────

    @GetMapping("/alerts")
    public List<AlertEvent> alerts(
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) String level,
            @RequestParam(required = false) String metric
    ) {
        return telemetryService.filterAlerts(limit, level, metric);
    }

    @GetMapping("/alerts/stats")
    public Map<String, Object> alertStats() {
        return telemetryService.getAlertStats();
    }

    @DeleteMapping("/alerts/{id}")
    public ResponseEntity<Map<String, Object>> deleteAlert(@PathVariable long id) {
        boolean deleted = telemetryService.deleteAlertById(id);
        return deleted
                ? ResponseEntity.ok(Map.of("ok", true, "deleted_id", id))
                : ResponseEntity.notFound().build();
    }

    @DeleteMapping("/alerts")
    public Map<String, Object> clearAlerts() {
        telemetryService.clearAlerts();
        return Map.of("ok", true);
    }

    // ── Streaming & Export ──────────────────────────────────────────

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream() {
        return streamService.subscribe();
    }

    @GetMapping("/stream/status")
    public Map<String, Object> streamStatus() {
        return Map.of("active_clients", streamService.clientCount());
    }

    @GetMapping(value = "/export.csv", produces = "text/csv")
    public ResponseEntity<String> exportCsv() {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"geopathos-readings.csv\"")
                .body(telemetryService.exportCsv());
    }

    @GetMapping(value = "/export.json", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> exportJson() {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"geopathos-export.json\"")
                .body(telemetryService.exportJson());
    }

    // ── ESP32 Device Control ────────────────────────────────────────

    @GetMapping("/device/status")
    public Map<String, Object> deviceStatus() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("connected", esp32Poller.isConnected());
        out.put("poll_enabled", esp32Poller.isPollEnabled());
        out.put("base_url", esp32Poller.getBaseUrl());
        out.put("last_contact", esp32Poller.getLastContact());
        out.put("live_status", esp32Poller.getLiveStatus());
        return out;
    }

    @GetMapping("/device/raw")
    public ResponseEntity<Map<String, Object>> deviceRaw() {
        try {
            Map<String, Object> data = esp32Poller.fetchRawFromDevice();
            if (data == null) {
                return ResponseEntity.status(502).body(Map.of("ok", false, "error", "ESP32 returned non-200 status"));
            }
            return ResponseEntity.ok(data);
        } catch (Exception ex) {
            return ResponseEntity.status(503).body(Map.of(
                    "ok", false,
                    "error", "ESP32 unreachable at " + esp32Poller.getBaseUrl() + ": " + ex.getMessage()
            ));
        }
    }

    @PostMapping("/device/calibrate")
    public Map<String, Object> calibrateGsr() {
        return esp32Poller.triggerCalibration();
    }

    @GetMapping("/device/polling")
    public Map<String, Object> getPolling() {
        return Map.of("poll_enabled", esp32Poller.isPollEnabled(), "base_url", esp32Poller.getBaseUrl());
    }

    @PostMapping("/device/polling")
    public Map<String, Object> togglePolling(@RequestBody Map<String, Object> body) {
        boolean enabled = Boolean.TRUE.equals(body.get("enabled"));
        esp32Poller.setPollEnabled(enabled);
        return Map.of("poll_enabled", esp32Poller.isPollEnabled(), "base_url", esp32Poller.getBaseUrl());
    }

    @PutMapping("/device/config")
    public Map<String, Object> updateDeviceConfig(@RequestBody Map<String, Object> body) {
        if (body.get("baseUrl") instanceof String url) {
            esp32Poller.setBaseUrl(url);
        }
        if (body.containsKey("pollEnabled")) {
            esp32Poller.setPollEnabled(Boolean.TRUE.equals(body.get("pollEnabled")));
        }
        return Map.of("base_url", esp32Poller.getBaseUrl(), "poll_enabled", esp32Poller.isPollEnabled());
    }

    // ── Simulator Control ───────────────────────────────────────────

    @GetMapping("/simulator")
    public Map<String, Object> getSimulator() {
        return Map.of(
                "running", telemetryService.isSimulatorRunning(),
                "mode", telemetryService.getSimulatorMode(),
                "available_modes", List.of("wave", "calm", "mild", "moderate", "severe")
        );
    }

    @PostMapping("/simulator")
    public Map<String, Object> controlSimulator(@RequestBody Map<String, Object> body) {
        boolean running = Boolean.TRUE.equals(body.get("running"));
        String mode = body.get("mode") instanceof String s ? s : null;
        telemetryService.setSimulator(running, mode);
        return getSimulator();
    }

    @PostMapping("/simulator/start")
    public Map<String, Object> startSimulator(@RequestParam(required = false) String mode) {
        telemetryService.setSimulator(true, mode);
        return getSimulator();
    }

    @PostMapping("/simulator/stop")
    public Map<String, Object> stopSimulator() {
        telemetryService.setSimulator(false, null);
        return getSimulator();
    }

    @PostMapping("/simulator/step")
    public SensorReading stepSimulator() {
        return telemetryService.stepSimulator();
    }

    // ── Thresholds & Calibration ────────────────────────────────────

    @GetMapping("/thresholds")
    public GeoPathosProperties.Thresholds getThresholds() {
        return props.getThresholds();
    }

    @PostMapping("/thresholds")
    public GeoPathosProperties.Thresholds updateThresholdsPost(@RequestBody Map<String, Double> body) {
        return applyThresholds(body);
    }

    @PutMapping("/thresholds")
    public GeoPathosProperties.Thresholds updateThresholdsPut(@RequestBody Map<String, Double> body) {
        return applyThresholds(body);
    }

    @PostMapping("/thresholds/reset")
    public GeoPathosProperties.Thresholds resetThresholds() {
        return telemetryService.resetThresholds();
    }

    private GeoPathosProperties.Thresholds applyThresholds(Map<String, Double> body) {
        GeoPathosProperties.Thresholds t = props.getThresholds();
        if (body.containsKey("gsrBaseline")) t.setGsrBaseline(body.get("gsrBaseline"));
        if (body.containsKey("restingHr")) t.setRestingHr(body.get("restingHr"));
        if (body.containsKey("restingHrv")) t.setRestingHrv(body.get("restingHrv"));
        if (body.containsKey("normalTemp")) t.setNormalTemp(body.get("normalTemp"));
        if (body.containsKey("moderatePainAlert")) t.setModeratePainAlert(body.get("moderatePainAlert"));
        if (body.containsKey("severePainAlert")) t.setSeverePainAlert(body.get("severePainAlert"));
        if (body.containsKey("highTempAlert")) t.setHighTempAlert(body.get("highTempAlert"));
        if (body.containsKey("highHrAlert")) t.setHighHrAlert(body.get("highHrAlert"));
        return t;
    }

    // ── ML Service Control ──────────────────────────────────────────

    @GetMapping("/ml/status")
    public Map<String, Object> mlStatus() {
        estimatorService.probeMlHealth();
        return Map.of(
                "enabled", estimatorService.isMlEnabled(),
                "reachable", estimatorService.isMlReachable(),
                "status", estimatorService.getMlStatus(),
                "base_url", props.getMl().getBaseUrl(),
                "note", estimatorService.getMlModelNote()
        );
    }

    @PostMapping("/ml/toggle")
    public Map<String, Object> toggleMl(@RequestBody Map<String, Object> body) {
        boolean enabled = Boolean.TRUE.equals(body.get("enabled"));
        estimatorService.setMlEnabled(enabled);
        return mlStatus();
    }

    @GetMapping("/ml/features")
    public Map<String, Object> mlFeatures() {
        return Map.of(
                "esp32_features", List.of("hr", "hrv", "gsr", "temp"),
                "joblib_model_features", List.of("bvp", "eda", "x", "y", "z", "temperature"),
                "joblib_target_classes", List.of(1, 2, 3, 5),
                "pain_level_output_range", List.of(0.0, 10.0),
                "direct_raw_endpoint", "/api/predict/raw",
                "esp32_endpoint", "/predict"
        );
    }
}
