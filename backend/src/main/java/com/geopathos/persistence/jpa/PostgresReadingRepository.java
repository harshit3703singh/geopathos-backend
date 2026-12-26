package com.geopathos.persistence.jpa;

import com.geopathos.model.AlertEvent;
import com.geopathos.model.SensorReading;
import com.geopathos.persistence.ReadingRepository;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;

@Repository
@Profile("postgres")
public class PostgresReadingRepository implements ReadingRepository {

    private final PainReadingJpaRepository jpaRepository;
    private final Deque<AlertEvent> alerts = new ArrayDeque<>();
    private final AtomicLong alertSeq = new AtomicLong(1);

    public PostgresReadingRepository(PainReadingJpaRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public String storageMode() {
        return "POSTGRESQL";
    }

    @Override
    public SensorReading saveReading(SensorReading r) {
        PainReadingEntity e = new PainReadingEntity();
        e.setDeviceId(r.deviceId());
        e.setRecordedAt(r.recordedAt());
        e.setHr(r.hr());
        e.setHrv(r.hrv());
        e.setGsr(r.gsr());
        e.setTemperature(r.temperature());
        e.setPainLevel(r.painLevel());
        e.setPainScale(r.painScale());
        e.setSeverity(r.severity());
        e.setConfidence(r.confidence());
        e.setPredictionValid(r.predictionValid());
        e.setPredictionStatus(r.predictionStatus());
        e.setPredictionSource(r.predictionSource());
        e.setFingerDetected(r.fingerDetected());
        e.setIrRaw(r.irRaw());
        e.setPpgAc(r.ppgAc());
        e.setNotes(r.modelNote());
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
    public void clear() {
        jpaRepository.deleteAll();
        synchronized (alerts) {
            alerts.clear();
        }
    }

    @Override
    public synchronized AlertEvent saveAlert(AlertEvent a) {
        AlertEvent stored = new AlertEvent(
                alertSeq.getAndIncrement(), a.readingId(), a.createdAt(),
                a.level(), a.metric(), a.value(), a.message()
        );
        alerts.addFirst(stored);
        while (alerts.size() > 100) alerts.removeLast();
        return stored;
    }

    @Override
    public synchronized List<AlertEvent> findRecentAlerts(int limit) {
        return alerts.stream().limit(Math.max(1, limit)).toList();
    }

    @Override
    public synchronized boolean deleteAlertById(long id) {
        return alerts.removeIf(a -> a.id() == id);
    }

    @Override
    public synchronized void clearAlerts() {
        alerts.clear();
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
}
