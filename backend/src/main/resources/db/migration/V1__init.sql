-- GeoPathos AI Health Monitor — Hospital-Safe PostgreSQL Schema
-- Disconnected/invalid sensors are strictly stored as NULL (never fake 0.0).

CREATE TABLE IF NOT EXISTS pain_readings (
    id                 BIGSERIAL PRIMARY KEY,
    device_id          VARCHAR(64) NOT NULL DEFAULT 'geopathos-esp32-01',
    recorded_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    hr                 DOUBLE PRECISION,
    hrv                DOUBLE PRECISION,
    gsr                DOUBLE PRECISION,
    temperature        DOUBLE PRECISION,
    pain_level         DOUBLE PRECISION,
    pain_scale         INTEGER NOT NULL DEFAULT 0,
    severity           VARCHAR(48) NOT NULL,
    confidence         DOUBLE PRECISION,
    prediction_valid   BOOLEAN NOT NULL DEFAULT FALSE,
    prediction_status  VARCHAR(24) NOT NULL DEFAULT 'BLOCKED',
    prediction_source  VARCHAR(48) NOT NULL,
    finger_detected    BOOLEAN,
    ir_raw             BIGINT,
    ppg_ac             BIGINT,
    notes              VARCHAR(255)
);

CREATE INDEX IF NOT EXISTS idx_pain_readings_recorded_at
    ON pain_readings (recorded_at DESC);

CREATE INDEX IF NOT EXISTS idx_pain_readings_device_time
    ON pain_readings (device_id, recorded_at DESC);

CREATE TABLE IF NOT EXISTS pain_alerts (
    id           BIGSERIAL PRIMARY KEY,
    reading_id   BIGINT REFERENCES pain_readings(id) ON DELETE SET NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    level        VARCHAR(16) NOT NULL,
    metric       VARCHAR(32) NOT NULL,
    value        DOUBLE PRECISION NOT NULL,
    message      VARCHAR(255) NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_pain_alerts_created_at
    ON pain_alerts (created_at DESC);
