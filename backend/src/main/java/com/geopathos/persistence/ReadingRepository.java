package com.geopathos.persistence;

import com.geopathos.model.AlertEvent;
import com.geopathos.model.SensorReading;
import java.util.List;
import java.util.Optional;

public interface ReadingRepository {

    String storageMode();

    SensorReading saveReading(SensorReading reading);

    Optional<SensorReading> findLatest();

    Optional<SensorReading> findById(long id);

    boolean deleteById(long id);

    List<SensorReading> findRecent(int limit);

    int count();

    void clear();

    AlertEvent saveAlert(AlertEvent alert);

    List<AlertEvent> findRecentAlerts(int limit);

    boolean deleteAlertById(long id);

    void clearAlerts();
}
