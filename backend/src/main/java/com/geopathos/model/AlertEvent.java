package com.geopathos.model;

import java.time.Instant;

public record AlertEvent(
        long id,
        Long readingId,
        Instant createdAt,
        String level,
        String metric,
        double value,
        String message
) {
}
