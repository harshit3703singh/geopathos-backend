package com.geopathos.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "geopathos")
public class GeoPathosProperties {

    private Storage storage = new Storage();
    private Ml ml = new Ml();
    private Esp32 esp32 = new Esp32();
    private Thresholds thresholds = new Thresholds();

    public Storage getStorage() {
        return storage;
    }

    public void setStorage(Storage storage) {
        this.storage = storage;
    }

    public Ml getMl() {
        return ml;
    }

    public void setMl(Ml ml) {
        this.ml = ml;
    }

    public Esp32 getEsp32() {
        return esp32;
    }

    public void setEsp32(Esp32 esp32) {
        this.esp32 = esp32;
    }

    public Thresholds getThresholds() {
        return thresholds;
    }

    public void setThresholds(Thresholds thresholds) {
        this.thresholds = thresholds;
    }

    public static class Storage {
        private int maxHistory = 500;
        private int maxAlerts = 100;

        public int getMaxHistory() {
            return maxHistory;
        }

        public void setMaxHistory(int maxHistory) {
            this.maxHistory = maxHistory;
        }

        public int getMaxAlerts() {
            return maxAlerts;
        }

        public void setMaxAlerts(int maxAlerts) {
            this.maxAlerts = maxAlerts;
        }
    }

    public static class Ml {
        private boolean enabled = true;
        private String baseUrl = "http://127.0.0.1:8001";
        private int timeoutMs = 1500;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public int getTimeoutMs() {
            return timeoutMs;
        }

        public void setTimeoutMs(int timeoutMs) {
            this.timeoutMs = timeoutMs;
        }
    }

    public static class Esp32 {
        private String baseUrl = "http://192.168.4.1";
        private boolean pollEnabled = true;
        private long pollIntervalMs = 1000;
        private int timeoutMs = 900;

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public boolean isPollEnabled() {
            return pollEnabled;
        }

        public void setPollEnabled(boolean pollEnabled) {
            this.pollEnabled = pollEnabled;
        }

        public long getPollIntervalMs() {
            return pollIntervalMs;
        }

        public void setPollIntervalMs(long pollIntervalMs) {
            this.pollIntervalMs = pollIntervalMs;
        }

        public int getTimeoutMs() {
            return timeoutMs;
        }

        public void setTimeoutMs(int timeoutMs) {
            this.timeoutMs = timeoutMs;
        }
    }

    public static class Thresholds {
        private double gsrBaseline = 2048.0;
        private double restingHr = 72.0;
        private double restingHrv = 45.0;
        private double normalTemp = 36.6;
        private double moderatePainAlert = 4.5;
        private double severePainAlert = 7.0;
        private double highTempAlert = 37.8;
        private double highHrAlert = 115.0;

        public double getGsrBaseline() {
            return gsrBaseline;
        }

        public void setGsrBaseline(double gsrBaseline) {
            this.gsrBaseline = gsrBaseline;
        }

        public double getRestingHr() {
            return restingHr;
        }

        public void setRestingHr(double restingHr) {
            this.restingHr = restingHr;
        }

        public double getRestingHrv() {
            return restingHrv;
        }

        public void setRestingHrv(double restingHrv) {
            this.restingHrv = restingHrv;
        }

        public double getNormalTemp() {
            return normalTemp;
        }

        public void setNormalTemp(double normalTemp) {
            this.normalTemp = normalTemp;
        }

        public double getModeratePainAlert() {
            return moderatePainAlert;
        }

        public void setModeratePainAlert(double moderatePainAlert) {
            this.moderatePainAlert = moderatePainAlert;
        }

        public double getSeverePainAlert() {
            return severePainAlert;
        }

        public void setSeverePainAlert(double severePainAlert) {
            this.severePainAlert = severePainAlert;
        }

        public double getHighTempAlert() {
            return highTempAlert;
        }

        public void setHighTempAlert(double highTempAlert) {
            this.highTempAlert = highTempAlert;
        }

        public double getHighHrAlert() {
            return highHrAlert;
        }

        public void setHighHrAlert(double highHrAlert) {
            this.highHrAlert = highHrAlert;
        }
    }
}
