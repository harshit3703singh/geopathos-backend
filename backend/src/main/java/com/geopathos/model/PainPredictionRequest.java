package com.geopathos.model;

import com.fasterxml.jackson.annotation.JsonAlias;

/**
 * Matches the JSON posted by GeoPathos ESP32 to POST /predict:
 * {
 *   "hr": 78.5, "gsr": 2150, "temp": 36.6, "hrv": 42.1,
 *   "ppg_ok": true, "gsr_ok": true, "temp_ok": true, "finger": true
 * }
 * Fields are intentionally nullable so a disconnected sensor can report null
 * without failing the entire request or fabricating fake zero values.
 */
public class PainPredictionRequest {

    private Double hr;

    private Double gsr;

    @JsonAlias({"temperature"})
    private Double temp;

    private Double hrv;

    @JsonAlias({"ppg_ok"})
    private Boolean ppgOk;

    @JsonAlias({"gsr_ok"})
    private Boolean gsrOk;

    @JsonAlias({"temp_ok"})
    private Boolean tempOk;

    private Boolean finger;

    @JsonAlias({"device_id"})
    private String deviceId = "geopathos-esp32-01";

    @JsonAlias({"ir_raw"})
    private Long irRaw;

    @JsonAlias({"ppg_ac"})
    private Long ppgAc;

    // Optional raw 6-feature fields for direct pain_scale_model.joblib inference
    private Double bvp;
    private Double eda;
    private Double x;
    private Double y;
    private Double z;

    private String source = "ESP32";

    public boolean hasFullMlFeatures() {
        return bvp != null && eda != null && x != null && y != null && z != null && temp != null;
    }

    public Double getHr() { return hr; }
    public void setHr(Double hr) { this.hr = hr; }

    public Double getGsr() { return gsr; }
    public void setGsr(Double gsr) { this.gsr = gsr; }

    public Double getTemp() { return temp; }
    public void setTemp(Double temp) { this.temp = temp; }

    public Double getHrv() { return hrv; }
    public void setHrv(Double hrv) { this.hrv = hrv; }

    public Boolean getPpgOk() { return ppgOk; }
    public void setPpgOk(Boolean ppgOk) { this.ppgOk = ppgOk; }

    public Boolean getGsrOk() { return gsrOk; }
    public void setGsrOk(Boolean gsrOk) { this.gsrOk = gsrOk; }

    public Boolean getTempOk() { return tempOk; }
    public void setTempOk(Boolean tempOk) { this.tempOk = tempOk; }

    public Boolean getFinger() { return finger; }
    public void setFinger(Boolean finger) { this.finger = finger; }

    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }

    public Long getIrRaw() { return irRaw; }
    public void setIrRaw(Long irRaw) { this.irRaw = irRaw; }

    public Long getPpgAc() { return ppgAc; }
    public void setPpgAc(Long ppgAc) { this.ppgAc = ppgAc; }

    public Double getBvp() { return bvp; }
    public void setBvp(Double bvp) { this.bvp = bvp; }

    public Double getEda() { return eda; }
    public void setEda(Double eda) { this.eda = eda; }

    public Double getX() { return x; }
    public void setX(Double x) { this.x = x; }

    public Double getY() { return y; }
    public void setY(Double y) { this.y = y; }

    public Double getZ() { return z; }
    public void setZ(Double z) { this.z = z; }

    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
}
