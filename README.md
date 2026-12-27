# GeoPathos AI Health Monitor — Backend & Live Dashboard

Complete **Spring Boot 4.2 (Java 21)** backend + **offline-ready live web dashboard** + **Python FastAPI AI/ML bridge** built for your GeoPathos ESP32 V3.2 device (`MAX30102` + `ProtoCentral tinyGSR` + `DS18B20`).

## Folder Structure

```text
geopathos backend/
├── backend/         Spring Boot 4.2.0 app (port 8000, binds 0.0.0.0)
├── ml-service/      FastAPI bridge for pain_scale_model.joblib (port 8001)
├── ai-ml/           Your original trained model & notebooks (untouched)
├── esp32/           Firmware fixes checklist (ESP32_FIXES.md)
├── start-backend.bat
└── start-ml.bat
```

## Quick Start (Windows)

### 1. Start the Spring Boot Backend + Dashboard
Double-click **`start-backend.bat`** (or run Maven from `backend/`):
- Dashboard: **http://localhost:8000**
- ESP32 endpoint: **http://192.168.4.2:8000/predict**
- Storage: **PostgreSQL** (default profile; loads `.env` from the repo root or `backend/` — pass `--spring.profiles.active=memory` for in-memory mode)

Even before connecting the ESP32, open http://localhost:8000 and click **Start Simulator** to see the live pain gauge, HR/HRV/GSR/Temp cards, PPG waveform, alerts, and CSV export!

### 2. Connect the ESP32 over Wi-Fi (`GeoPathos_AI`)
1. Power on the ESP32. It starts Wi-Fi **`GeoPathos_AI`** (password **`12345678`**) at **`192.168.4.1`**.
2. Connect your **laptop** to `GeoPathos_AI` (connect laptop first so it gets IP **`192.168.4.2`**).
3. Verify with `ipconfig` that your Wi-Fi IPv4 is `192.168.4.2`.
4. The backend automatically:
   - Accepts `POST http://192.168.4.2:8000/predict` from the ESP32 and returns `{ "pain_level": <float 0..10>, ... }`.
   - Polls `http://192.168.4.1/data` every second for live PPG AC waveform, IR signal, finger detection, and sensor health.
   - Turns the ESP32 green LED **solid ON** when connected!
5. See [`esp32/ESP32_FIXES.md`](esp32/ESP32_FIXES.md) for a small syntax bug (`backendConnected = false;` on line 48) in your pasted sketch.

### 3. Optional: Start the Python AI/ML Bridge (`port 8001`)
Double-click **`start-ml.bat`** after installing `ml-service/requirements.txt` in Python 3.11:
```bash
py -3.11 -m pip install -r ml-service/requirements.txt
```

## Important Note About the Trained Model (`pain_scale_model.joblib`)

Your model in `ai-ml/geo_dataset_demo/demo_processed/pain_scale_model.joblib` was trained on **6 features**:
```
['bvp', 'eda', 'x', 'y', 'z', 'temperature']  -->  classes {1, 2, 3, 5}
```
Your current ESP32 hardware (`MAX30102`, `tinyGSR`, `DS18B20`) sends **4 features** and has **no accelerometer (`x, y, z`)**:
```json
{ "hr": 78.5, "hrv": 42.1, "gsr": 740, "temp": 36.4 }
```
Because of this feature mismatch:
- Direct joblib inference is available at **`POST /api/predict/raw`** (with all 6 features).
- For ESP32 **`POST /predict`** payloads, the backend transparently uses a **physiological fusion estimator** (`HR + HRV/RMSSD + GSR + Temp` → `0.0–10.0`) so your device and dashboard work immediately.
- The dashboard clearly displays which engine generated every reading (`JOBLIB_RANDOM_FOREST`, `PYTHON_PHYSIOLOGICAL_BRIDGE`, or `JAVA_HEURISTIC_FALLBACK`).
- Whenever you retrain a model on `[hr, hrv, gsr, temp]`, drop it into `ml-service/main.py` and the Spring Boot backend will automatically switch to it with zero Java code changes!

## PostgreSQL Configuration

PostgreSQL is the **default profile** (`postgres`), persisting both `pain_readings` and `pain_alerts`.

1. Copy `.env.example` to `.env` (gitignored) and set your connection values:
   ```properties
   DB_HOST=localhost
   DB_PORT=5432
   DB_NAME=geopathos
   DB_USER=postgres
   DB_PASSWORD=your-password-here
   DB_SSLMODE=prefer
   ```
   Spring Boot automatically imports `.env` from either the repo root or `backend/`, and environment variables override `.env` values. Set `DB_SSLMODE=disable` if your PostgreSQL server does not have SSL enabled.
2. Apply `backend/src/main/resources/db/migration/V1__init.sql` to your database (or let Hibernate `ddl-auto: update` create the tables on startup).
3. Start Spring Boot normally (uses PostgreSQL by default):
   ```bash
   mvn spring-boot:run
   ```
4. To run temporarily without PostgreSQL (in-memory storage):
   ```bash
   mvn spring-boot:run -Dspring-boot.run.profiles=memory
   ```

## REST API Summary (50 Endpoints + Offline Explorer)

Open **`http://localhost:8000/api-docs.html`** (or `GET /api/docs`) to browse and interactively test all **50 REST endpoints** offline!

| Group | Endpoints |
|---|---|
| **Prediction** | `POST /predict` (ESP32), `POST /api/predict`, `POST /api/predict/preview`, `POST /api/predict/batch`, `POST /api/predict/raw` |
| **Sensors** | `GET /api/sensors/latest`, `/hr`, `/hrv`, `/gsr`, `/temperature`, `/pain`, `/ppg` |
| **Readings CRUD** | `GET /api/latest`, `GET /api/readings` (filters), `GET /api/readings/{id}`, `DELETE /api/readings/{id}`, `GET/DELETE /api/history` |
| **Analytics** | `GET /api/dashboard`, `GET /api/stats`, `GET /api/stats/summary` |
| **Alerts** | `GET /api/alerts` (filters: `level`, `metric`), `GET /api/alerts/stats`, `DELETE /api/alerts/{id}`, `DELETE /api/alerts` |
| **ESP32 Device** | `GET /api/device/status`, `GET /api/device/raw`, `POST /api/device/calibrate`, `GET/POST /api/device/polling`, `PUT /api/device/config` |
| **Thresholds** | `GET /api/thresholds`, `POST/PUT /api/thresholds`, `POST /api/thresholds/reset` |
| **Simulator** | `GET/POST /api/simulator`, `POST /api/simulator/start`, `/stop`, `/step` |
| **ML Engine** | `GET /api/ml/status`, `POST /api/ml/toggle`, `GET /api/ml/features` |
| **Export & Stream** | `GET /api/stream` (SSE), `GET /api/stream/status`, `GET /api/export.csv`, `GET /api/export.json` |
| **System** | `GET /api/health`, `GET /api/info`, `GET /api/docs` |
