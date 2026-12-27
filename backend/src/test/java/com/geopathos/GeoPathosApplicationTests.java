package com.geopathos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.geopathos.model.PainPredictionRequest;
import com.geopathos.model.PainPredictionResponse;
import com.geopathos.service.PainTelemetryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = {
        "geopathos.ml.enabled=false",
        "geopathos.esp32.poll-enabled=false"
})
@ActiveProfiles("memory")
class GeoPathosApplicationTests {

    @Autowired
    private PainTelemetryService telemetryService;

    @Test
    void predictsLowAndHighWhenAllSensorsValid() {
        PainPredictionRequest low = validReq(68.0, 52.0, 2040.0, 36.6);
        PainPredictionRequest high = validReq(126.0, 14.0, 2950.0, 38.1);

        PainPredictionResponse lowRes = telemetryService.ingestAndPredict(low);
        PainPredictionResponse highRes = telemetryService.ingestAndPredict(high);

        assertTrue(lowRes.predictionValid());
        assertEquals("COMPLETE", lowRes.predictionStatus());
        assertNotNull(lowRes.painLevel());
        assertTrue(lowRes.painLevel() < 2.0);
        assertTrue(highRes.painLevel() >= 7.0);
        assertEquals("Severe Pain", highRes.severity());
    }

    @Test
    void blocksPredictionWhenMax30102DisconnectedOrNoFinger() {
        PainPredictionRequest noFinger = validReq(76.0, 40.0, 2100.0, 36.6);
        noFinger.setFinger(false);
        PainPredictionResponse r1 = telemetryService.ingestAndPredict(noFinger);
        assertFalse(r1.predictionValid());
        assertNull(r1.painLevel());
        assertEquals("BLOCKED", r1.predictionStatus());
        assertEquals("NO_FINGER", r1.sensorStatus().get("hr"));

        PainPredictionRequest ppgOff = validReq(76.0, 40.0, 2100.0, 36.6);
        ppgOff.setPpgOk(false);
        PainPredictionResponse r2 = telemetryService.ingestAndPredict(ppgOff);
        assertFalse(r2.predictionValid());
        assertNull(r2.painLevel());
        assertEquals("DISCONNECTED", r2.sensorStatus().get("hr"));
    }

    @Test
    void rejectsDs18b20SentinelsAndFloatingGsr() {
        PainPredictionRequest req = validReq(82.0, 35.0, 20.0, -127.0);
        PainPredictionResponse r = telemetryService.ingestAndPredict(req);
        assertFalse(r.predictionValid());
        assertNull(r.painLevel());
        assertEquals("DISCONNECTED", r.sensorStatus().get("gsr"));
        assertEquals("DISCONNECTED", r.sensorStatus().get("temperature"));
    }

    private PainPredictionRequest validReq(double hr, double hrv, double gsr, double temp) {
        PainPredictionRequest r = new PainPredictionRequest();
        r.setHr(hr);
        r.setHrv(hrv);
        r.setGsr(gsr);
        r.setTemp(temp);
        r.setPpgOk(true);
        r.setGsrOk(true);
        r.setTempOk(true);
        r.setFinger(true);
        r.setSource("ESP32");
        return r;
    }
}
