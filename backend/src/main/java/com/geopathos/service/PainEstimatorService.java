package com.geopathos.service;

import com.geopathos.config.GeoPathosProperties;
import com.geopathos.model.PainPredictionRequest;
import com.geopathos.model.RawModelRequest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Computes pain intensity (0.0 - 10.0) ONLY from validated, connected sensors.
 * If critical sensors (HR / MAX30102) or >=2 sensors are missing/disconnected,
 * refuses to fabricate a pain score (returns painLevel = null, predictionValid = false).
 */
@Service
public class PainEstimatorService {

    private final GeoPathosProperties props;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    private final AtomicBoolean mlReachable = new AtomicBoolean(false);
    private final AtomicReference<String> mlStatus = new AtomicReference<>("Not checked yet");
    private final AtomicReference<String> mlModelNote = new AtomicReference<>(
            "Shipped joblib model expects [bvp, eda, x, y, z, temperature]; ESP32 sends [hr, hrv, gsr, temp] (no accelerometer)."
    );

    public record EstimationResult(
            Double painLevel,
            int painScale,
            String severity,
            double confidence,
            boolean predictionValid,
            String predictionStatus,
            String predictionSource,
            String modelNote,
            Map<String, Double> contributingFactors
    ) {
    }

    public PainEstimatorService(GeoPathosProperties props, ObjectMapper objectMapper) {
        this.props = props;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(300, props.getMl().getTimeoutMs())))
                .build();
    }

    public EstimationResult estimate(PainPredictionRequest rawReq, SensorValidator.ValidatedReading v) {
        // Strict hospital safety gate: NEVER predict pain from missing/disconnected critical sensors
        if (!v.canPredictPain()) {
            String reason = buildBlockedReason(v);
            return new EstimationResult(
                    null,
                    0,
                    "Unavailable — Sensor Fault",
                    0.0,
                    false,
                    "BLOCKED",
                    "BLOCKED_MISSING_SENSORS",
                    reason,
                    Map.of()
            );
        }

        // Only call external ML bridge when all 4 sensors are valid (so Python never sees null/bad values)
        if (props.getMl().isEnabled() && v.isComplete()) {
            EstimationResult fromMl = tryPythonMlService(rawReq, v);
            if (fromMl != null) {
                return fromMl;
            }
        }

        return estimatePhysiologicalFallback(v);
    }

    private String buildBlockedReason(SensorValidator.ValidatedReading v) {
        String hrState = v.sensorStatus().getOrDefault("hr", "MISSING");
        if ("NO_FINGER".equals(hrState)) {
            return "Prediction blocked: no finger detected on MAX30102. Place finger firmly on sensor.";
        }
        return "Prediction blocked: insufficient valid sensors (" + v.validCount() + "/4). Missing/faulty: "
                + String.join(", ", v.missingSensors()) + ". Reconnect sensors for valid pain reading.";
    }

    public Map<String, Object> predictRawModel(RawModelRequest raw) {
        if (!props.getMl().isEnabled()) {
            throw new IllegalStateException("Python ML service integration is disabled in configuration.");
        }
        try {
            String payload = objectMapper.writeValueAsString(raw);
            HttpRequest httpRequest = HttpRequest.newBuilder()
                    .uri(URI.create(props.getMl().getBaseUrl() + "/predict/raw"))
                    .timeout(Duration.ofMillis(props.getMl().getTimeoutMs()))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload))
                    .build();
            HttpResponse<String> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200) {
                mlReachable.set(true);
                JsonNode node = objectMapper.readTree(response.body());
                Map<String, Object> result = new LinkedHashMap<>();
                node.properties().forEach(entry -> {
                    JsonNode val = entry.getValue();
                    if (val.isIntegralNumber()) result.put(entry.getKey(), val.asLong());
                    else if (val.isFloatingPointNumber()) result.put(entry.getKey(), val.asDouble());
                    else if (val.isBoolean()) result.put(entry.getKey(), val.asBoolean());
                    else if (!val.isNull()) result.put(entry.getKey(), val.asString());
                    else result.put(entry.getKey(), null);
                });
                return result;
            }
            throw new IllegalStateException("ML service returned HTTP " + response.statusCode() + ": " + response.body());
        } catch (Exception ex) {
            mlReachable.set(false);
            mlStatus.set("Offline (" + ex.getClass().getSimpleName() + ")");
            throw new IllegalStateException("Could not reach Python ML service at " + props.getMl().getBaseUrl() + ": " + ex.getMessage(), ex);
        }
    }

    public void probeMlHealth() {
        if (!props.getMl().isEnabled()) {
            mlReachable.set(false);
            mlStatus.set("Disabled");
            return;
        }
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(props.getMl().getBaseUrl() + "/health"))
                    .timeout(Duration.ofMillis(700))
                    .GET()
                    .build();
            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() == 200) {
                JsonNode json = objectMapper.readTree(res.body());
                boolean loaded = json.has("model_loaded") && json.get("model_loaded").asBoolean();
                mlReachable.set(true);
                mlStatus.set(loaded ? "Connected (joblib model loaded)" : "Connected (bridge / heuristic mode)");
                if (json.has("note")) {
                    mlModelNote.set(json.get("note").asString());
                }
            } else {
                mlReachable.set(false);
                mlStatus.set("Unhealthy (HTTP " + res.statusCode() + ")");
            }
        } catch (Exception ex) {
            mlReachable.set(false);
            mlStatus.set("Offline — using Java physiological estimator");
        }
    }

    private EstimationResult tryPythonMlService(PainPredictionRequest rawReq, SensorValidator.ValidatedReading v) {
        try {
            Map<String, Object> clean = new LinkedHashMap<>();
            clean.put("hr", v.hr());
            clean.put("hrv", v.hrv());
            clean.put("gsr", v.gsr());
            clean.put("temp", v.temperature());
            clean.put("ppg_ok", true);
            clean.put("gsr_ok", true);
            clean.put("temp_ok", true);
            clean.put("finger", true);
            if (rawReq.hasFullMlFeatures()) {
                clean.put("bvp", rawReq.getBvp());
                clean.put("eda", rawReq.getEda());
                clean.put("x", rawReq.getX());
                clean.put("y", rawReq.getY());
                clean.put("z", rawReq.getZ());
            }

            String json = objectMapper.writeValueAsString(clean);
            HttpRequest httpRequest = HttpRequest.newBuilder()
                    .uri(URI.create(props.getMl().getBaseUrl() + "/predict"))
                    .timeout(Duration.ofMillis(props.getMl().getTimeoutMs()))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();

            HttpResponse<String> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                mlReachable.set(false);
                mlStatus.set("HTTP " + response.statusCode() + " — fallback active");
                return null;
            }

            JsonNode root = objectMapper.readTree(response.body());
            mlReachable.set(true);

            if (!root.has("pain_level") || root.get("pain_level").isNull()) {
                return new EstimationResult(
                        null, 0, "Unavailable — Sensor Fault", 0.0, false, "BLOCKED",
                        "ML_BLOCKED_MISSING_SENSORS",
                        root.path("model_note").asString("Blocked by ML validator"),
                        Map.of()
                );
            }

            double painLevel = clamp(root.get("pain_level").asDouble(), 0.0, 10.0);
            int painScale = root.has("pain_scale") ? root.get("pain_scale").asInt() : toPainScale(painLevel);
            String severity = root.has("severity") ? root.get("severity").asString() : classifySeverity(painLevel);
            double confidence = root.has("confidence") ? root.get("confidence").asDouble() : 0.72;
            String source = root.has("prediction_source") ? root.get("prediction_source").asString() : "PYTHON_ML_SERVICE";
            String note = root.has("model_note") ? root.get("model_note").asString() : mlModelNote.get();

            mlStatus.set("Connected (" + source + ")");
            mlModelNote.set(note);

            Map<String, Double> factors = new LinkedHashMap<>();
            if (root.has("contributing_factors") && root.get("contributing_factors").isObject()) {
                root.get("contributing_factors").properties().forEach(e ->
                        factors.put(e.getKey(), round2(e.getValue().asDouble())));
            }

            return new EstimationResult(round2(painLevel), painScale, severity, round2(confidence), true, "COMPLETE", source, note, factors);
        } catch (Exception ex) {
            mlReachable.set(false);
            mlStatus.set("Offline — using Java physiological estimator");
            return null;
        }
    }

    /**
     * Multi-modal physiological estimator that weights ONLY the valid connected sensors
     * and renormalizes weights when running in PARTIAL (3/4 sensors) mode.
     */
    public EstimationResult estimatePhysiologicalFallback(SensorValidator.ValidatedReading v) {
        if (!v.canPredictPain()) {
            return new EstimationResult(
                    null, 0, "Unavailable — Sensor Fault", 0.0, false, "BLOCKED",
                    "BLOCKED_MISSING_SENSORS", buildBlockedReason(v), Map.of()
            );
        }

        GeoPathosProperties.Thresholds t = props.getThresholds();
        Map<String, Double> factors = new LinkedHashMap<>();

        double totalWeight = 0.0;
        double weightedScore = 0.0;
        int highSignals = 0;

        if (v.hr() != null) {
            double s = clamp((v.hr() - t.getRestingHr()) / 55.0, 0.0, 1.0);
            weightedScore += s * 3.4;
            totalWeight += 3.4;
            if (s > 0.55) highSignals++;
            factors.put("hr_contribution", round2(s * 3.4));
        }
        if (v.hrv() != null) {
            double s = clamp((t.getRestingHrv() - v.hrv()) / 35.0, 0.0, 1.0);
            weightedScore += s * 3.1;
            totalWeight += 3.1;
            if (s > 0.55) highSignals++;
            factors.put("hrv_contribution", round2(s * 3.1));
        }
        if (v.gsr() != null) {
            double s = (v.gsr() < 1200.0 && t.getGsrBaseline() > 1600.0)
                    ? clamp((v.gsr() - 650.0) / 550.0, 0.0, 1.0)
                    : clamp(Math.abs(v.gsr() - t.getGsrBaseline()) / 900.0, 0.0, 1.0);
            weightedScore += s * 2.5;
            totalWeight += 2.5;
            if (s > 0.55) highSignals++;
            factors.put("gsr_contribution", round2(s * 2.5));
        }
        if (v.temperature() != null) {
            double s = clamp(Math.abs(v.temperature() - t.getNormalTemp()) / 2.2, 0.0, 1.0);
            weightedScore += s * 1.0;
            totalWeight += 1.0;
            factors.put("temp_contribution", round2(s * 1.0));
        }

        double rawPain = (weightedScore / totalWeight) * 10.0;
        if (highSignals >= 2) rawPain += 0.6;
        if (highSignals >= 3) rawPain += 0.5;

        double painLevel = round2(clamp(rawPain, 0.0, 10.0));
        int painScale = toPainScale(painLevel);
        String severity = classifySeverity(painLevel);

        boolean partial = !v.isComplete();
        double confidence = partial ? 0.62 : 0.78;
        String status = partial ? "PARTIAL" : "COMPLETE";
        String source = partial ? "JAVA_HEURISTIC_PARTIAL" : "JAVA_HEURISTIC_FALLBACK";
        String note = partial
                ? "Partial prediction using " + v.validCount() + "/4 sensors (missing: "
                    + String.join(", ", v.missingSensors()) + "). Reconnect missing sensor for full accuracy."
                : "Physiological estimator using all 4 real sensors (HR/HRV/GSR/Temp). Start ml-service or retrain joblib model for direct ML inference.";

        return new EstimationResult(painLevel, painScale, severity, round2(confidence), true, status, source, note, factors);
    }

    public static String classifySeverity(double painLevel) {
        if (painLevel < 2.0) return "No / Minimal Pain";
        if (painLevel < 4.5) return "Mild Pain";
        if (painLevel < 7.0) return "Moderate Pain";
        return "Severe Pain";
    }

    public static int toPainScale(double painLevel) {
        if (painLevel < 2.0) return 1;
        if (painLevel < 4.5) return 2;
        if (painLevel < 7.0) return 3;
        return 5;
    }

    public boolean isMlEnabled() {
        return props.getMl().isEnabled();
    }

    public void setMlEnabled(boolean enabled) {
        props.getMl().setEnabled(enabled);
        if (!enabled) {
            mlReachable.set(false);
            mlStatus.set("Disabled — using Java physiological estimator");
        } else {
            probeMlHealth();
        }
    }

    public boolean isMlReachable() { return mlReachable.get(); }
    public String getMlStatus() { return mlStatus.get(); }
    public String getMlModelNote() { return mlModelNote.get(); }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
