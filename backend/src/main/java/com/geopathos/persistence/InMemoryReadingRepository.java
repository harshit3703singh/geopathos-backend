package com.geopathos.persistence;

import com.geopathos.config.GeoPathosProperties;
import com.geopathos.model.AlertEvent;
import com.geopathos.model.SensorReading;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

@Repository
@Profile("!postgres")
public class InMemoryReadingRepository implements ReadingRepository {

    private final int maxHistory;
    private final int maxAlerts;
    private final AtomicLong readingSeq = new AtomicLong(1);
    private final AtomicLong alertSeq = new AtomicLong(1);
    private final Deque<SensorReading> readings = new ArrayDeque<>();
    private final Deque<AlertEvent> alerts = new ArrayDeque<>();

    public InMemoryReadingRepository(GeoPathosProperties properties) {
        this.maxHistory = Math.max(50, properties.getStorage().getMaxHistory());
        this.maxAlerts = Math.max(20, properties.getStorage().getMaxAlerts());
    }

    @Override
    public String storageMode() {
        return "IN_MEMORY (PostgreSQL ready — disabled for now)";
    }

    @Override
    public synchronized SensorReading saveReading(SensorReading r) {
        long id = readingSeq.getAndIncrement();
        SensorReading stored = new SensorReading(
                id, r.deviceId(), r.recordedAt(),
                r.hr(), r.hrv(), r.gsr(), r.temperature(),
                r.painLevel(), r.painScale(), r.severity(), r.confidence(),
                r.predictionValid(), r.predictionStatus(), r.predictionSource(), r.modelNote(),
                r.sensorStatus(), r.missingSensors(), r.contributingFactors(),
                r.fingerDetected(), r.irRaw(), r.ppgAc(), r.source()
        );
        readings.addLast(stored);
        while (readings.size() > maxHistory) {
            readings.removeFirst();
        }
        return stored;
    }

    @Override
    public synchronized Optional<SensorReading> findLatest() {
        return Optional.ofNullable(readings.peekLast());
    }

    @Override
    public synchronized Optional<SensorReading> findById(long id) {
        return readings.stream().filter(r -> r.id() == id).findFirst();
    }

    @Override
    public synchronized boolean deleteById(long id) {
        return readings.removeIf(r -> r.id() == id);
    }

    @Override
    public synchronized List<SensorReading> findRecent(int limit) {
        int n = Math.max(1, Math.min(limit, maxHistory));
        List<SensorReading> list = new ArrayList<>(readings);
        if (list.size() <= n) {
            return list;
        }
        return new ArrayList<>(list.subList(list.size() - n, list.size()));
    }

    @Override
    public synchronized int count() {
        return readings.size();
    }

    @Override
    public synchronized void clear() {
        readings.clear();
        alerts.clear();
    }

    @Override
    public synchronized AlertEvent saveAlert(AlertEvent a) {
        long id = alertSeq.getAndIncrement();
        AlertEvent stored = new AlertEvent(
                id, a.readingId(), a.createdAt(),
                a.level(), a.metric(), a.value(), a.message()
        );
        alerts.addFirst(stored);
        while (alerts.size() > maxAlerts) {
            alerts.removeLast();
        }
        return stored;
    }

    @Override
    public synchronized List<AlertEvent> findRecentAlerts(int limit) {
        int n = Math.max(1, Math.min(limit, maxAlerts));
        List<AlertEvent> out = new ArrayList<>(Math.min(n, alerts.size()));
        int i = 0;
        for (AlertEvent alert : alerts) {
            if (i++ >= n) break;
            out.add(alert);
        }
        return out;
    }

    @Override
    public synchronized boolean deleteAlertById(long id) {
        return alerts.removeIf(a -> a.id() == id);
    }

    @Override
    public synchronized void clearAlerts() {
        alerts.clear();
    }
}
