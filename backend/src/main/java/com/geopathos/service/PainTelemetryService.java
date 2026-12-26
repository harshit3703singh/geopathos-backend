package com.geopathos.service;

import com.geopathos.config.GeoPathosProperties;
import com.geopathos.model.AlertEvent;
import com.geopathos.model.DashboardSnapshot;
import com.geopathos.model.PainPredictionRequest;
import com.geopathos.model.PainPredictionResponse;
import com.geopathos.model.SensorReading;
import com.geopathos.persistence.ReadingRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Core hospital-safe orchestration service:
 *   validate each sensor -> reject fake/disconnected values as null ->
 *   predict only if critical sensors valid -> store -> raise accurate alerts -> SSE broadcast.
 */
@Service
public class PainTelemetryService {

    private final PainEstimatorService estimatorService;
    private final ReadingRepository repository;
    private final TelemetryStreamService streamService;
    private final Esp32PollerService esp32Poller;
    private final GeoPathosProperties props;
    private final Instant bootTime = Instant.now();

    private final AtomicBoolean simulatorRunning = new AtomicBoolean(false);
    private final AtomicReference<String> simulatorMode = new AtomicReference<>("wave");
    private final AtomicLong simTick = new AtomicLong(0);

    public PainTelemetryService(PainEstimatorService estimatorService,
                                ReadingRepository repository,
                                TelemetryStreamService streamService,
                                Esp32PollerService esp32Poller,
                                GeoPathosProperties props) {
        this.estimatorService = estimatorService;
        this.repository = repository;
        this.streamService = streamService;
        this.esp32Poller = esp32Poller;
        this.props = props;
    }

    public PainPredictionResponse ingestAndPredict(PainPredictionRequest req) {
        if ("ESP32".equalsIgnoreCase(req.getSource())) {
            esp32Poller.markContactFromPush();
        }

        SensorValidator.ValidatedReading v = SensorValidator.validate(req);
        PainEstimatorService.EstimationResult est = estimatorService.estimate(req, v);
        Instant now = Instant.now();

        SensorReading reading = repository.saveReading(new SensorReading(
                0L,
                req.getDeviceId() == null || req.getDeviceId().isBlank() ? "geopathos-esp32-01" : req.getDeviceId(),
                now,
                v.hr(),
                v.hrv(),
                v.gsr(),
                v.temperature(),
                est.painLevel(),
                est.painScale(),
                est.severity(),
                est.confidence(),
                est.predictionValid(),
                est.predictionStatus(),
                est.predictionSource(),
                est.modelNote(),
                v.sensorStatus(),
                v.missingSensors(),
                est.contributingFactors(),
                req.getFinger(),
                req.getIrRaw(),
                req.getPpgAc(),
                req.getSource() == null ? "ESP32" : req.getSource()
        ));

        evaluateAlerts(reading);
        streamService.broadcast("reading", reading);

        return new PainPredictionResponse(
                reading.painLevel(),
                reading.painScale(),
                reading.severity(),
                reading.confidence(),
                reading.predictionValid(),
                reading.predictionStatus(),
                reading.predictionSource(),
                reading.modelNote(),
                reading.sensorStatus(),
                reading.missingSensors(),
                reading.contributingFactors(),
                reading.id(),
                reading.recordedAt()
        );
    }

    public PainPredictionResponse previewPrediction(PainPredictionRequest req) {
        SensorValidator.ValidatedReading v = SensorValidator.validate(req);
        PainEstimatorService.EstimationResult est = estimatorService.estimate(req, v);
        return new PainPredictionResponse(
                est.painLevel(),
                est.painScale(),
                est.severity(),
                est.confidence(),
                est.predictionValid(),
                est.predictionStatus(),
                est.predictionSource(),
                est.modelNote(),
                v.sensorStatus(),
                v.missingSensors(),
                est.contributingFactors(),
                0L,
                Instant.now()
        );
    }

    public List<PainPredictionResponse> ingestBatch(List<PainPredictionRequest> requests) {
        List<PainPredictionResponse> out = new ArrayList<>(requests.size());
        for (PainPredictionRequest req : requests) {
            out.add(ingestAndPredict(req));
        }
        return out;
    }

    private void evaluateAlerts(SensorReading r) {
        GeoPathosProperties.Thresholds t = props.getThresholds();

        // Raise SENSOR_FAULT alert if any sensor is disconnected / faulty / out of range
        if (r.missingSensors() != null && !r.missingSensors().isEmpty()) {
            boolean noFingerOnly = r.missingSensors().stream()
                    .allMatch(s -> "NO_FINGER".equals(r.sensorStatus().get(s)));
            if (!noFingerOnly) {
                String details = r.missingSensors().stream()
                        .map(s -> s.toUpperCase() + ":" + r.sensorStatus().getOrDefault(s, "MISSING"))
                        .reduce((a, b) -> a + ", " + b).orElse("");
                pushAlert(r.id(), "SENSOR_FAULT", "SENSOR", r.missingSensors().size(),
                        "Sensor unavailable — no reading accepted (" + details + ").");
            }
        }

        // Clinical pain alerts ONLY when prediction is actually valid
        if (r.predictionValid() && r.painLevel() != null) {
            if (r.painLevel() >= t.getSeverePainAlert()) {
                pushAlert(r.id(), "CRITICAL", "PAIN", r.painLevel(),
                        String.format("Severe pain detected (%.2f / 10) — check patient immediately.", r.painLevel()));
            } else if (r.painLevel() >= t.getModeratePainAlert()) {
                pushAlert(r.id(), "WARNING", "PAIN", r.painLevel(),
                        String.format("Moderate pain elevation (%.2f / 10).", r.painLevel()));
            }
        }

        // Vital-sign alerts ONLY on validated non-null readings
        if (r.temperature() != null && r.temperature() >= t.getHighTempAlert()) {
            pushAlert(r.id(), "WARNING", "TEMP", r.temperature(),
                    String.format("Elevated temperature: %.1f °C.", r.temperature()));
        }
        if (r.hr() != null && r.hr() >= t.getHighHrAlert()) {
            pushAlert(r.id(), "WARNING", "HR", r.hr(),
                    String.format("Elevated heart rate: %.1f BPM.", r.hr()));
        }
    }

    private void pushAlert(long readingId, String level, String metric, double value, String message) {
        AlertEvent saved = repository.saveAlert(new AlertEvent(0L, readingId, Instant.now(), level, metric, round2(value), message));
        streamService.broadcast("alert", saved);
    }

    public DashboardSnapshot buildSnapshot() {
        List<SensorReading> recent = repository.findRecent(200);
        double[] validPain = recent.stream().filter(r -> r.predictionValid() && r.painLevel() != null).mapToDouble(SensorReading::painLevel).toArray();
        double[] validHr = recent.stream().map(SensorReading::hr).filter(Objects::nonNull).mapToDouble(Double::doubleValue).toArray();
        double[] validHrv = recent.stream().map(SensorReading::hrv).filter(Objects::nonNull).mapToDouble(Double::doubleValue).toArray();

        return new DashboardSnapshot(
                Instant.now(),
                repository.storageMode(),
                esp32Poller.isConnected(),
                esp32Poller.isPollEnabled(),
                esp32Poller.getBaseUrl(),
                esp32Poller.getLastContact(),
                esp32Poller.getLiveStatus(),
                estimatorService.isMlReachable(),
                estimatorService.getMlStatus(),
                estimatorService.getMlModelNote(),
                repository.findLatest().orElse(null),
                repository.count(),
                validPain.length,
                avgOrNull(validPain),
                maxOrNull(validPain),
                avgOrNull(validHr),
                avgOrNull(validHrv),
                props.getThresholds().getGsrBaseline(),
                repository.findRecentAlerts(20),
                simulatorRunning.get(),
                simulatorMode.get()
        );
    }

    public Optional<SensorReading> getReadingById(long id) {
        return repository.findById(id);
    }

    public boolean deleteReadingById(long id) {
        return repository.deleteById(id);
    }

    public List<SensorReading> filterReadings(int limit, String deviceId, String source,
                                              String severity, Double minPain, Double maxPain,
                                              Instant from, Instant to) {
        List<SensorReading> all = repository.findRecent(props.getStorage().getMaxHistory());
        List<SensorReading> filtered = all.stream()
                .filter(r -> deviceId == null || deviceId.isBlank() || deviceId.equalsIgnoreCase(r.deviceId()))
                .filter(r -> source == null || source.isBlank() || source.equalsIgnoreCase(r.source()))
                .filter(r -> severity == null || severity.isBlank() || r.severity().toLowerCase().contains(severity.toLowerCase()))
                .filter(r -> minPain == null || (r.painLevel() != null && r.painLevel() >= minPain))
                .filter(r -> maxPain == null || (r.painLevel() != null && r.painLevel() <= maxPain))
                .filter(r -> from == null || !r.recordedAt().isBefore(from))
                .filter(r -> to == null || !r.recordedAt().isAfter(to))
                .toList();
        int n = Math.max(1, Math.min(limit, props.getStorage().getMaxHistory()));
        if (filtered.size() <= n) {
            return filtered;
        }
        return filtered.subList(filtered.size() - n, filtered.size());
    }

    public List<AlertEvent> filterAlerts(int limit, String level, String metric) {
        return repository.findRecentAlerts(props.getStorage().getMaxAlerts()).stream()
                .filter(a -> level == null || level.isBlank() || level.equalsIgnoreCase(a.level()))
                .filter(a -> metric == null || metric.isBlank() || metric.equalsIgnoreCase(a.metric()))
                .limit(Math.max(1, limit))
                .toList();
    }

    public boolean deleteAlertById(long id) {
        return repository.deleteAlertById(id);
    }

    public void clearAlerts() {
        repository.clearAlerts();
        streamService.broadcast("alerts_cleared", "{\"ok\":true}");
    }

    public Map<String, Object> getAlertStats() {
        List<AlertEvent> all = repository.findRecentAlerts(props.getStorage().getMaxAlerts());
        Map<String, Long> byLevel = new LinkedHashMap<>();
        Map<String, Long> byMetric = new LinkedHashMap<>();
        for (AlertEvent a : all) {
            byLevel.merge(a.level(), 1L, Long::sum);
            byMetric.merge(a.metric(), 1L, Long::sum);
        }
        return Map.of("total", all.size(), "by_level", byLevel, "by_metric", byMetric);
    }

    public Map<String, Object> buildFullStats() {
        List<SensorReading> all = repository.findRecent(props.getStorage().getMaxHistory());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total_readings", all.size());
        out.put("storage_mode", repository.storageMode());
        out.put("boot_time", bootTime);

        double[] hr = all.stream().map(SensorReading::hr).filter(Objects::nonNull).mapToDouble(Double::doubleValue).toArray();
        double[] hrv = all.stream().map(SensorReading::hrv).filter(Objects::nonNull).mapToDouble(Double::doubleValue).toArray();
        double[] gsr = all.stream().map(SensorReading::gsr).filter(Objects::nonNull).mapToDouble(Double::doubleValue).toArray();
        double[] temp = all.stream().map(SensorReading::temperature).filter(Objects::nonNull).mapToDouble(Double::doubleValue).toArray();
        double[] pain = all.stream().filter(r -> r.predictionValid() && r.painLevel() != null).mapToDouble(SensorReading::painLevel).toArray();

        out.put("hr", metricStats(hr, all.size() - hr.length));
        out.put("hrv", metricStats(hrv, all.size() - hrv.length));
        out.put("gsr", metricStats(gsr, all.size() - gsr.length));
        out.put("temperature", metricStats(temp, all.size() - temp.length));
        out.put("pain_level", metricStats(pain, all.size() - pain.length));

        Map<String, Long> sevDist = new LinkedHashMap<>();
        Map<String, Long> bySource = new LinkedHashMap<>();
        Map<String, Long> byDevice = new LinkedHashMap<>();
        for (SensorReading r : all) {
            sevDist.merge(r.severity(), 1L, Long::sum);
            bySource.merge(r.source() == null ? "UNKNOWN" : r.source(), 1L, Long::sum);
            byDevice.merge(r.deviceId() == null ? "UNKNOWN" : r.deviceId(), 1L, Long::sum);
        }
        out.put("severity_distribution", sevDist);
        out.put("by_source", bySource);
        out.put("by_device", byDevice);
        if (!all.isEmpty()) {
            out.put("first_reading_at", all.get(0).recordedAt());
            out.put("last_reading_at", all.get(all.size() - 1).recordedAt());
        }
        return out;
    }

    public Map<String, Object> buildSensorDetail(String sensor, int limit) {
        List<SensorReading> recent = repository.findRecent(Math.max(1, limit));
        String key = sensor.toLowerCase();
        String statusKey = "temp".equals(key) ? "temperature" : key;

        List<Map<String, Object>> series = new ArrayList<>();
        List<Double> validValues = new ArrayList<>();
        int invalidCount = 0;

        String unit = switch (key) {
            case "hr" -> "BPM";
            case "hrv" -> "ms";
            case "gsr" -> "ADC";
            case "temperature", "temp" -> "°C";
            case "pain" -> "/10";
            default -> "";
        };

        for (SensorReading r : recent) {
            Double v = switch (key) {
                case "hr" -> r.hr();
                case "hrv" -> r.hrv();
                case "gsr" -> r.gsr();
                case "temperature", "temp" -> r.temperature();
                default -> r.predictionValid() ? r.painLevel() : null;
            };
            if (v == null) {
                invalidCount++;
            } else {
                validValues.add(v);
                series.add(Map.of("id", r.id(), "timestamp", r.recordedAt(), "value", round2(v)));
            }
        }

        double[] arr = validValues.stream().mapToDouble(Double::doubleValue).toArray();
        SensorReading latestRec = recent.isEmpty() ? null : recent.get(recent.size() - 1);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("sensor", statusKey);
        res.put("unit", unit);
        res.put("valid_count", arr.length);
        res.put("unavailable_count", invalidCount);
        res.put("latest", arr.length == 0 ? null : round2(arr[arr.length - 1]));
        if (latestRec != null) {
            String latestStatus = "pain".equals(key)
                    ? latestRec.predictionStatus()
                    : (latestRec.sensorStatus() == null ? "UNKNOWN" : latestRec.sensorStatus().getOrDefault(statusKey, "UNKNOWN"));
            res.put("latest_status", latestStatus);
            res.put("connected", "pain".equals(key) ? latestRec.predictionValid() : "OK".equals(latestStatus));
        } else {
            res.put("latest_status", "NO_DATA");
            res.put("connected", false);
        }
        res.put("stats", metricStats(arr, invalidCount));
        if ("gsr".equals(key)) {
            res.put("baseline", props.getThresholds().getGsrBaseline());
            if (arr.length > 0) {
                res.put("delta_from_baseline", round2(arr[arr.length - 1] - props.getThresholds().getGsrBaseline()));
            }
        }
        if ("pain".equals(key) && latestRec != null) {
            res.put("latest_severity", latestRec.severity());
            res.put("latest_pain_scale", latestRec.painScale());
            res.put("contributing_factors", latestRec.contributingFactors());
        }
        res.put("series", series);
        return res;
    }

    public Map<String, Object> exportJson() {
        Map<String, Object> export = new LinkedHashMap<>();
        export.put("exported_at", Instant.now());
        export.put("stats", buildFullStats());
        export.put("thresholds", props.getThresholds());
        export.put("alerts", repository.findRecentAlerts(props.getStorage().getMaxAlerts()));
        export.put("readings", repository.findRecent(props.getStorage().getMaxHistory()));
        return export;
    }

    public GeoPathosProperties.Thresholds resetThresholds() {
        GeoPathosProperties.Thresholds defaults = new GeoPathosProperties.Thresholds();
        GeoPathosProperties.Thresholds t = props.getThresholds();
        t.setGsrBaseline(defaults.getGsrBaseline());
        t.setRestingHr(defaults.getRestingHr());
        t.setRestingHrv(defaults.getRestingHrv());
        t.setNormalTemp(defaults.getNormalTemp());
        t.setModeratePainAlert(defaults.getModeratePainAlert());
        t.setSeverePainAlert(defaults.getSeverePainAlert());
        t.setHighTempAlert(defaults.getHighTempAlert());
        t.setHighHrAlert(defaults.getHighHrAlert());
        return t;
    }

    public SensorReading stepSimulator() {
        generateSimulatedReading();
        return getLatest();
    }

    public Instant getBootTime() {
        return bootTime;
    }

    private Map<String, Object> metricStats(double[] values, int excludedCount) {
        if (values.length == 0) {
            return Map.of("count", 0, "excluded_unavailable", excludedCount);
        }
        double sum = 0, min = values[0], max = values[0];
        for (double v : values) {
            sum += v;
            if (v < min) min = v;
            if (v > max) max = v;
        }
        return Map.of(
                "count", values.length,
                "excluded_unavailable", excludedCount,
                "min", round2(min),
                "max", round2(max),
                "avg", round2(sum / values.length)
        );
    }

    private static Double avgOrNull(double[] values) {
        if (values.length == 0) return null;
        double sum = 0;
        for (double v : values) sum += v;
        return round2(sum / values.length);
    }

    private static Double maxOrNull(double[] values) {
        if (values.length == 0) return null;
        double max = values[0];
        for (double v : values) if (v > max) max = v;
        return round2(max);
    }

    public List<SensorReading> getHistory(int limit) {
        return repository.findRecent(limit);
    }

    public SensorReading getLatest() {
        return repository.findLatest().orElse(null);
    }

    public List<AlertEvent> getAlerts(int limit) {
        return repository.findRecentAlerts(limit);
    }

    public void clearHistory() {
        repository.clear();
        streamService.broadcast("cleared", "{\"ok\":true}");
    }

    public String exportCsv() {
        StringBuilder sb = new StringBuilder();
        sb.append("id,timestamp,device_id,source,hr,hrv,gsr,temperature,pain_level,pain_scale,prediction_valid,prediction_status,severity,confidence,prediction_source,missing_sensors\n");
        for (SensorReading r : repository.findRecent(props.getStorage().getMaxHistory())) {
            sb.append(r.id()).append(',')
                    .append(r.recordedAt()).append(',')
                    .append(escapeCsv(r.deviceId())).append(',')
                    .append(escapeCsv(r.source())).append(',')
                    .append(nullableCsv(r.hr())).append(',')
                    .append(nullableCsv(r.hrv())).append(',')
                    .append(nullableCsv(r.gsr())).append(',')
                    .append(nullableCsv(r.temperature())).append(',')
                    .append(nullableCsv(r.painLevel())).append(',')
                    .append(r.painScale()).append(',')
                    .append(r.predictionValid()).append(',')
                    .append(escapeCsv(r.predictionStatus())).append(',')
                    .append(escapeCsv(r.severity())).append(',')
                    .append(r.confidence()).append(',')
                    .append(escapeCsv(r.predictionSource())).append(',')
                    .append(escapeCsv(r.missingSensors() == null ? "" : String.join(";", r.missingSensors()))).append('\n');
        }
        return sb.toString();
    }

    public void setSimulator(boolean running, String mode) {
        if (mode != null && !mode.isBlank()) {
            simulatorMode.set(mode.toLowerCase());
        }
        simulatorRunning.set(running);
        if (running) {
            generateSimulatedReading();
        }
    }

    public boolean isSimulatorRunning() { return simulatorRunning.get(); }
    public String getSimulatorMode() { return simulatorMode.get(); }

    @Scheduled(fixedDelay = 2000)
    public void simulatorLoop() {
        if (simulatorRunning.get()) {
            generateSimulatedReading();
        }
    }

    @Scheduled(fixedDelay = 8000, initialDelay = 500)
    public void mlHealthCheckLoop() {
        estimatorService.probeMlHealth();
    }

    private void generateSimulatedReading() {
        long t = simTick.incrementAndGet();
        double wave = (Math.sin(t / 4.0) + 1.0) / 2.0;
        double noise = (Math.random() - 0.5) * 0.14;
        double intensity = switch (simulatorMode.get()) {
            case "calm", "low" -> 0.12 + wave * 0.15;
            case "mild" -> 0.30 + wave * 0.15;
            case "moderate" -> 0.55 + wave * 0.18;
            case "severe", "high" -> 0.80 + wave * 0.18;
            default -> wave;
        };
        intensity = Math.max(0.0, Math.min(1.0, intensity + noise));

        PainPredictionRequest req = new PainPredictionRequest();
        req.setDeviceId("geopathos-sim-01");
        req.setSource("SIMULATOR");
        req.setPpgOk(true);
        req.setGsrOk(true);
        req.setTempOk(true);
        req.setFinger(true);
        req.setHr(round2(66 + intensity * 62));
        req.setHrv(round2(56 - intensity * 38));
        req.setGsr(round2(1980 + intensity * 1050));
        req.setTemp(round2(36.4 + intensity * 1.9));
        req.setIrRaw(Math.round(52000 + Math.sin(t * 0.9) * 3500));
        req.setPpgAc(Math.round(Math.sin(t * 1.2) * (180 + intensity * 240)));
        ingestAndPredict(req);
    }

    private static String nullableCsv(Double v) {
        return v == null ? "" : String.valueOf(v);
    }

    private static String escapeCsv(String v) {
        if (v == null) return "";
        if (v.contains(",") || v.contains("\"") || v.contains("\n")) {
            return "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
