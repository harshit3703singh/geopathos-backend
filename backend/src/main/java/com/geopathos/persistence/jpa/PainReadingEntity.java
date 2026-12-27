package com.geopathos.persistence.jpa;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "pain_readings")
public class PainReadingEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "device_id", nullable = false, length = 64)
    private String deviceId;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;

    private Double hr;

    private Double hrv;

    private Double gsr;

    private Double temperature;

    @Column(name = "pain_level")
    private Double painLevel;

    @Column(name = "pain_scale", nullable = false)
    private int painScale;

    @Column(nullable = false, length = 48)
    private String severity;

    private Double confidence;

    @Column(name = "prediction_valid", nullable = false)
    private Boolean predictionValid;

    @Column(name = "prediction_status", nullable = false, length = 24)
    private String predictionStatus;

    @Column(name = "prediction_source", nullable = false, length = 48)
    private String predictionSource;

    @Column(name = "finger_detected")
    private Boolean fingerDetected;

    @Column(name = "ir_raw")
    private Long irRaw;

    @Column(name = "ppg_ac")
    private Long ppgAc;

    @Column(length = 255)
    private String notes;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }
    public Instant getRecordedAt() { return recordedAt; }
    public void setRecordedAt(Instant recordedAt) { this.recordedAt = recordedAt; }
    public Double getHr() { return hr; }
    public void setHr(Double hr) { this.hr = hr; }
    public Double getHrv() { return hrv; }
    public void setHrv(Double hrv) { this.hrv = hrv; }
    public Double getGsr() { return gsr; }
    public void setGsr(Double gsr) { this.gsr = gsr; }
    public Double getTemperature() { return temperature; }
    public void setTemperature(Double temperature) { this.temperature = temperature; }
    public Double getPainLevel() { return painLevel; }
    public void setPainLevel(Double painLevel) { this.painLevel = painLevel; }
    public int getPainScale() { return painScale; }
    public void setPainScale(int painScale) { this.painScale = painScale; }
    public String getSeverity() { return severity; }
    public void setSeverity(String severity) { this.severity = severity; }
    public Double getConfidence() { return confidence; }
    public void setConfidence(Double confidence) { this.confidence = confidence; }
    public Boolean getPredictionValid() { return predictionValid; }
    public void setPredictionValid(Boolean predictionValid) { this.predictionValid = predictionValid; }
    public String getPredictionStatus() { return predictionStatus; }
    public void setPredictionStatus(String predictionStatus) { this.predictionStatus = predictionStatus; }
    public String getPredictionSource() { return predictionSource; }
    public void setPredictionSource(String predictionSource) { this.predictionSource = predictionSource; }
    public Boolean getFingerDetected() { return fingerDetected; }
    public void setFingerDetected(Boolean fingerDetected) { this.fingerDetected = fingerDetected; }
    public Long getIrRaw() { return irRaw; }
    public void setIrRaw(Long irRaw) { this.irRaw = irRaw; }
    public Long getPpgAc() { return ppgAc; }
    public void setPpgAc(Long ppgAc) { this.ppgAc = ppgAc; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
}
