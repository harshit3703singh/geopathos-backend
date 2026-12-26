package com.geopathos.service;

import com.geopathos.config.GeoPathosProperties;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Optionally polls the ESP32 AP dashboard endpoint (http://192.168.4.1/data)
 * so the Spring Boot dashboard also shows live PPG AC waveform, IR signal,
 * finger status, sensor health, sampling Hz, uptime, and free heap.
 */
@Service
public class Esp32PollerService {

    private final GeoPathosProperties props;
    private final ObjectMapper objectMapper;
    private final TelemetryStreamService streamService;
    private final HttpClient httpClient;

    private final AtomicBoolean pollEnabled = new AtomicBoolean(true);
    private final AtomicBoolean connected = new AtomicBoolean(false);
    private final AtomicReference<String> baseUrl = new AtomicReference<>();
    private final AtomicReference<Instant> lastContact = new AtomicReference<>(null);
    private final AtomicReference<Map<String, Object>> liveStatus = new AtomicReference<>(Map.of());

    public Esp32PollerService(GeoPathosProperties props,
                              ObjectMapper objectMapper,
                              TelemetryStreamService streamService) {
        this.props = props;
        this.objectMapper = objectMapper;
        this.streamService = streamService;
        this.pollEnabled.set(props.getEsp32().isPollEnabled());
        this.baseUrl.set(props.getEsp32().getBaseUrl());
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(250, props.getEsp32().getTimeoutMs())))
                .build();
    }

    @Scheduled(fixedDelayString = "${geopathos.esp32.poll-interval-ms:1000}")
    public void pollDevice() {
        if (!pollEnabled.get()) {
            return;
        }
        try {
            Map<String, Object> map = fetchRawFromDevice();
            if (map != null) {
                connected.set(true);
                lastContact.set(Instant.now());
                liveStatus.set(map);
                streamService.broadcast("device", map);
            } else {
                connected.set(false);
            }
        } catch (Exception ignored) {
            connected.set(false);
        }
    }

    public Map<String, Object> fetchRawFromDevice() throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl.get() + "/data"))
                .timeout(Duration.ofMillis(props.getEsp32().getTimeoutMs()))
                .GET()
                .build();

        HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() != 200) {
            return null;
        }
        JsonNode node = objectMapper.readTree(res.body());
        Map<String, Object> map = new LinkedHashMap<>();
        node.properties().forEach(entry -> {
            JsonNode v = entry.getValue();
            if (v.isBoolean()) map.put(entry.getKey(), v.asBoolean());
            else if (v.isIntegralNumber()) map.put(entry.getKey(), v.asLong());
            else if (v.isFloatingPointNumber()) map.put(entry.getKey(), v.asDouble());
            else if (!v.isNull()) map.put(entry.getKey(), v.asString());
        });
        return map;
    }

    public Map<String, Object> triggerCalibration() {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl.get() + "/calibrate"))
                    .timeout(Duration.ofMillis(1500))
                    .GET()
                    .build();
            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            return Map.of(
                    "ok", res.statusCode() == 200,
                    "status", res.statusCode(),
                    "body", res.body()
            );
        } catch (Exception ex) {
            return Map.of(
                    "ok", false,
                    "error", "ESP32 unreachable at " + baseUrl.get() + ": " + ex.getMessage()
            );
        }
    }

    public void markContactFromPush() {
        connected.set(true);
        lastContact.set(Instant.now());
    }

    public boolean isConnected() {
        Instant last = lastContact.get();
        if (last == null) return false;
        return Duration.between(last, Instant.now()).toSeconds() <= 10;
    }

    public boolean isPollEnabled() {
        return pollEnabled.get();
    }

    public void setPollEnabled(boolean enabled) {
        this.pollEnabled.set(enabled);
    }

    public String getBaseUrl() {
        return baseUrl.get();
    }

    public void setBaseUrl(String url) {
        if (url != null && !url.isBlank()) {
            String trimmed = url.trim();
            while (trimmed.endsWith("/")) {
                trimmed = trimmed.substring(0, trimmed.length() - 1);
            }
            this.baseUrl.set(trimmed);
            props.getEsp32().setBaseUrl(trimmed);
        }
    }

    public Instant getLastContact() {
        return lastContact.get();
    }

    public Map<String, Object> getLiveStatus() {
        return liveStatus.get();
    }
}
