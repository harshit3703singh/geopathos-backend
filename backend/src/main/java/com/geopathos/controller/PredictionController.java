package com.geopathos.controller;

import com.geopathos.model.PainPredictionRequest;
import com.geopathos.model.PainPredictionResponse;
import com.geopathos.model.RawModelRequest;
import com.geopathos.service.PainEstimatorService;
import com.geopathos.service.PainTelemetryService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PredictionController {

    private final PainTelemetryService telemetryService;
    private final PainEstimatorService estimatorService;

    public PredictionController(PainTelemetryService telemetryService,
                                PainEstimatorService estimatorService) {
        this.telemetryService = telemetryService;
        this.estimatorService = estimatorService;
    }

    /**
     * Exact endpoint expected by GeoPathos ESP32 V3.2 firmware:
     *   POST http://192.168.4.2:8000/predict
     *   Body: { "hr": 78.5, "gsr": 740, "temp": 36.4, "hrv": 42.1 }
     *   Returns: { "pain_level": 3.25, "pain_scale": 2, "severity": "...", ... }
     */
    @PostMapping({"/predict", "/api/predict"})
    public PainPredictionResponse predict(@Valid @RequestBody PainPredictionRequest request) {
        return telemetryService.ingestAndPredict(request);
    }

    /**
     * Dry-run prediction: computes pain score WITHOUT storing to history or raising alerts.
     */
    @PostMapping("/api/predict/preview")
    public PainPredictionResponse preview(@Valid @RequestBody PainPredictionRequest request) {
        return telemetryService.previewPrediction(request);
    }

    /**
     * Batch prediction: ingests and predicts multiple sensor readings in one request.
     */
    @PostMapping("/api/predict/batch")
    public Map<String, Object> predictBatch(@Valid @NotEmpty @RequestBody List<@Valid PainPredictionRequest> requests) {
        List<PainPredictionResponse> results = telemetryService.ingestBatch(requests);
        return Map.of("count", results.size(), "results", results);
    }

    /**
     * Direct 6-feature proxy to ai-ml/geo_dataset_demo/demo_processed/pain_scale_model.joblib:
     *   Body: { "bvp": ..., "eda": ..., "x": ..., "y": ..., "z": ..., "temperature": ... }
     */
    @PostMapping("/api/predict/raw")
    public Map<String, Object> predictRawModel(@Valid @RequestBody RawModelRequest request) {
        return estimatorService.predictRawModel(request);
    }
}
