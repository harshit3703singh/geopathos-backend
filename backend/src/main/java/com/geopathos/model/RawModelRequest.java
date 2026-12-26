package com.geopathos.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;

/**
 * Exact 6-feature contract required by ai-ml/geo_dataset_demo/demo_processed/pain_scale_model.joblib.
 */
public record RawModelRequest(
        @NotNull Double bvp,
        @NotNull Double eda,
        @NotNull Double x,
        @NotNull Double y,
        @NotNull Double z,
        @NotNull @JsonProperty("temperature") Double temperature
) {
}
