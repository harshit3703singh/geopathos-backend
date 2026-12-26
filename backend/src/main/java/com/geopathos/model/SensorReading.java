package com.geopathos.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Hospital-safe sensor reading record.
 * Disconnected, no-finger, or out-of-range sensors are strictly stored as null — never 0.0.
 */
public record SensorReading(
        long id,
        String deviceId,
        Instant recordedAt,
        Double hr,
        Double hrv,
        Double gsr,
        Double temperature,
        Double painLevel,
        int painScale,
        String severity,
        double confidence,
        boolean predictionValid,
        String predictionStatus,
        String predictionSource,
        String modelNote,
        Map<String, String> sensorStatus,
        List<String> missingSensors,
        Map<String, Double> contributingFactors,
        Boolean fingerDetected,
        Long irRaw,
        Long ppgAc,
        String source
) {
}
