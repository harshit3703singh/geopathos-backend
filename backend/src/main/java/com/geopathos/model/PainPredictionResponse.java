package com.geopathos.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Hospital-safe response returned by POST /predict.
 * When sensors are missing/disconnected, pain_level is JSON null (never a fake 0.0!)
 * so ESP32 firmware checks res["pain_level"].is<float>() and displays "--".
 */
public record PainPredictionResponse(
        @JsonProperty("pain_level") Double painLevel,
        @JsonProperty("pain_scale") int painScale,
        String severity,
        double confidence,
        @JsonProperty("prediction_valid") boolean predictionValid,
        @JsonProperty("prediction_status") String predictionStatus,
        @JsonProperty("prediction_source") String predictionSource,
        @JsonProperty("model_note") String modelNote,
        @JsonProperty("sensor_status") Map<String, String> sensorStatus,
        @JsonProperty("missing_sensors") List<String> missingSensors,
        @JsonProperty("contributing_factors") Map<String, Double> contributingFactors,
        @JsonProperty("reading_id") long readingId,
        Instant timestamp
) {
}
