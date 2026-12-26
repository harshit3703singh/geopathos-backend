package com.geopathos.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record DashboardSnapshot(
        Instant serverTime,
        String storageMode,
        boolean esp32Connected,
        boolean esp32PollEnabled,
        String esp32BaseUrl,
        Instant lastEsp32Contact,
        Map<String, Object> esp32LiveStatus,
        boolean mlServiceReachable,
        String mlServiceStatus,
        String mlModelNote,
        SensorReading latestReading,
        int totalReadings,
        int validPainReadings,
        Double avgPainLevel,
        Double maxPainLevel,
        Double avgHr,
        Double avgHrv,
        double gsrBaseline,
        List<AlertEvent> recentAlerts,
        boolean simulatorRunning,
        String simulatorMode
) {
}
