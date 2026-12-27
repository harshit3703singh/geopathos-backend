package com.geopathos.persistence.jpa;

import com.geopathos.model.AlertEvent;
import com.geopathos.model.SensorReading;
import com.geopathos.persistence.ReadingRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Profile("postgres")
public class PostgresReadingRepository implements ReadingRepository {

    private final PainReadingJpaRepository jpaRepository;
    private final PainAlertJpaRepository alertJpaRepository;

    public PostgresReadingRepository(PainReadingJpaRepository jpaRepository,
                                     PainAlertJpaRepository alertJpaRepository) {
        this.jpaRepository = jpaRepository;
        this.alertJpaRepository = alertJpaRepository;
    }

    @Override
    public String storageMode() {
        return "POSTGRESQL";
    }

    @Override
    public SensorReading saveReading(SensorReading r) {
        PainReadingEntity e = new PainReadingEntity();
        e.setDeviceId(truncate(defaultIfBlank(r.deviceId(), "geopathos-esp32-01"), 64));
        e.setRecordedAt(r.recordedAt() == null ? Instant.now() : r.recordedAt());
        e.setHr(r.hr());
        e.setHrv(r.hrv());
        e.setGsr(r.gsr());
        e.setTemperature(r.temperature());
        e.setPainLevel(r.painLevel());
        e.setPainScale(r.painScale());
        e.setSeverity(truncate(defaultIfBlank(r.severity(), "Unknown"), 48));
        e.setConfidence(r.confidence());
        e.setPredictionValid(r.predictionValid());
        e.setPredictionStatus(truncate(defaultIfBlank(r.predictionStatus(), "UNKNOWN"), 24));
        e.setPredictionSource(truncate(defaultIfBlank(r.predictionSource(), "UNKNOWN"), 48));
        e.setFingerDetected(r.fingerDetected());
        e.setIrRaw(r.irRaw());
        e.setPpgAc(r.ppgAc());
        e.setNotes(truncate(r.modelNote(), 255));
        PainReadingEntity saved = jpaRepository.save(e);
        return toModel(saved, r.sensorStatus(), r.missingSensors(), r.contributingFactors(), r.source());
    }

    @Override
    public Optional<SensorReading> findLatest() {
        List<PainReadingEntity> list = jpaRepository.findAllByOrderByRecordedAtDesc(PageRequest.of(0, 1));
        return list.isEmpty() ? Optional.empty() : Optional.of(toModel(list.get(0), Map.of(), List.of(), Map.of(), "POSTGRES"));
    }

    @Override
    public Optional<SensorReading> findById(long id) {
        return jpaRepository.findById(id).map(e -> toModel(e, Map.of(), List.of(), Map.of(), "POSTGRES"));
    }

    @Override
    public boolean deleteById(long id) {
        if (!jpaRepository.existsById(id)) return false;
        jpaRepository.deleteById(id);
        return true;
    }

    @Override
    public List<SensorReading> findRecent(int limit) {
        List<PainReadingEntity> list = new ArrayList<>(
                jpaRepository.findAllByOrderByRecordedAtDesc(PageRequest.of(0, Math.max(1, limit))));
        Collections.reverse(list);
        return list.stream().map(e -> toModel(e, Map.of(), List.of(), Map.of(), "POSTGRES")).toList();
    }

    @Override
    public int count() {
        return (int) Math.min(Integer.MAX_VALUE, jpaRepository.count());
    }

    @Override
    @Transactional
    public void clear() {
        alertJpaRepository.deleteAllInBatch();
        jpaRepository.deleteAllInBatch();
    }

    @Override
    public AlertEvent saveAlert(AlertEvent a) {
        PainAlertEntity e = new PainAlertEntity();
        e.setReadingId(a.readingId() != null && a.readingId() > 0 ? a.readingId() : null);
        e.setCreatedAt(a.createdAt() == null ? Instant.now() : a.createdAt());
        e.setLevel(truncate(defaultIfBlank(a.level(), "INFO"), 16));
        e.setMetric(truncate(defaultIfBlank(a.metric(), "UNKNOWN"), 32));
        e.setValue(a.value());
        e.setMessage(truncate(defaultIfBlank(a.message(), ""), 255));
        PainAlertEntity saved = alertJpaRepository.save(e);
        return toAlertModel(saved);
    }

    @Override
    public List<AlertEvent> findRecentAlerts(int limit) {
        return alertJpaRepository
                .findAllByOrderByCreatedAtDescIdDesc(PageRequest.of(0, Math.max(1, limit)))
                .stream()
                .map(this::toAlertModel)
                .toList();
    }

    @Override
    public boolean deleteAlertById(long id) {
        if (!alertJpaRepository.existsById(id)) return false;
        alertJpaRepository.deleteById(id);
        return true;
    }

    @Override
    @Transactional
    public void clearAlerts() {
        alertJpaRepository.deleteAllInBatch();
    }

    private AlertEvent toAlertModel(PainAlertEntity e) {
        return new AlertEvent(
                e.getId(),
                e.getReadingId(),
                e.getCreatedAt(),
                e.getLevel(),
                e.getMetric(),
                e.getValue(),
                e.getMessage()
        );
    }

    private SensorReading toModel(PainReadingEntity e,
                                  Map<String, String> sensorStatus,
                                  List<String> missingSensors,
                                  Map<String, Double> factors,
                                  String source) {
        return new SensorReading(
                e.getId(), e.getDeviceId(), e.getRecordedAt(),
                e.getHr(), e.getHrv(), e.getGsr(), e.getTemperature(),
                e.getPainLevel(), e.getPainScale(), e.getSeverity(),
                e.getConfidence() == null ? 0.0 : e.getConfidence(),
                Boolean.TRUE.equals(e.getPredictionValid()),
                e.getPredictionStatus() == null ? "UNKNOWN" : e.getPredictionStatus(),
                e.getPredictionSource(), e.getNotes(),
                sensorStatus, missingSensors, factors,
                e.getFingerDetected(), e.getIrRaw(), e.getPpgAc(), source
        );
    }

    private static String defaultIfBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static String truncate(String value, int maxLen) {
        if (value == null) return null;
        return value.length() <= maxLen ? value : value.substring(0, maxLen);
    }
}
