(() => {
    const state = {
        history: [],
        ppgWave: new Array(120).fill(0),
        activeSeries: 'pain',
        simRunning: false,
        pollEnabled: true,
        alerts: []
    };

    const $ = (id) => document.getElementById(id);

    const seriesMeta = {
        pain: { label: 'Pain Level (0–10)', color: '#ff5c6c', min: 0, max: 10, field: 'painLevel' },
        hr:   { label: 'Heart Rate (BPM)', color: '#22e6f0', min: 40, max: 160, field: 'hr' },
        hrv:  { label: 'HRV / RMSSD (ms)', color: '#2ee68d', min: 0, max: 80, field: 'hrv' },
        gsr:  { label: 'GSR (ADC)', color: '#f9b938', min: null, max: null, field: 'gsr' },
        temp: { label: 'Temperature (°C)', color: '#ff8a5b', min: 34, max: 40, field: 'temperature' }
    };

    function fmtTime(iso) {
        if (!iso) return '--';
        return new Date(iso).toLocaleTimeString([], { hour12: false });
    }

    function fmtClock(sec) {
        if (sec == null || isNaN(sec)) return '--';
        const h = String(Math.floor(sec / 3600)).padStart(2, '0');
        const m = String(Math.floor((sec % 3600) / 60)).padStart(2, '0');
        const s = String(Math.floor(sec % 60)).padStart(2, '0');
        return `${h}:${m}:${s}`;
    }

    function setPill(id, cls, text) {
        const el = $(id);
        el.className = `pill ${cls}`;
        el.querySelector('span').textContent = text;
    }

    function painColor(p) {
        if (p == null) return '#7f95a6';
        if (p < 2) return '#2ee68d';
        if (p < 4.5) return '#22e6f0';
        if (p < 7) return '#f9b938';
        return '#ff5c6c';
    }

    function severityClass(p, valid) {
        if (!valid || p == null) return 'severe';
        if (p < 2) return 'low';
        if (p < 4.5) return 'mild';
        if (p < 7) return 'moderate';
        return 'severe';
    }

    function applyVitalCard(cardId, tagId, valueId, value, status, sensorLabel, decimals) {
        const card = $(cardId);
        const tag = $(tagId);
        const valEl = $(valueId);
        const ok = value != null && status === 'OK';
        const waiting = status === 'NO_FINGER' || status === 'WAITING_BEATS';

        valEl.textContent = value == null ? '--' : (decimals === 0 ? Math.round(Number(value)) : Number(value).toFixed(decimals));
        card.className = 'card vital-card' + (ok ? '' : (waiting ? ' waiting' : ' fault'));

        if (!status) {
            tag.className = 'sensor-tag';
            tag.textContent = sensorLabel;
        } else if (ok) {
            tag.className = 'sensor-tag ok';
            tag.textContent = `${sensorLabel} · LIVE`;
        } else if (waiting) {
            tag.className = 'sensor-tag warn';
            tag.textContent = status.replace('_', ' ');
        } else {
            tag.className = 'sensor-tag bad';
            tag.textContent = status.replace('_', ' ');
        }
    }

    function renderReading(r) {
        if (!r) return;
        const valid = r.predictionValid === true && r.painLevel != null;
        const arc = $('gaugeArc');
        const arcLen = 302;

        if (valid) {
            const p = Number(r.painLevel);
            const col = painColor(p);
            $('painValue').textContent = p.toFixed(2);
            $('painValue').style.color = col;
            arc.style.strokeDashoffset = String(arcLen - (Math.max(0, Math.min(10, p)) / 10) * arcLen);
            arc.style.stroke = col;
        } else {
            $('painValue').textContent = '--';
            $('painValue').style.color = '#7f95a6';
            arc.style.strokeDashoffset = String(arcLen);
            arc.style.stroke = '#ff5c6c';
        }

        const sev = $('severityBadge');
        sev.textContent = r.severity || (valid ? '--' : 'Unavailable — Sensor Fault');
        sev.className = `severity-pill ${severityClass(r.painLevel, valid)}`;

        $('scaleClass').textContent = valid ? `Scale: ${r.painScale}` : 'Scale: --';
        $('confidenceVal').textContent = valid ? `Conf: ${Math.round((r.confidence ?? 0) * 100)}%` : 'Blocked';
        $('predictionSource').textContent = r.predictionStatus === 'PARTIAL'
            ? `PARTIAL · ${r.predictionSource}`
            : (r.predictionSource || '--');

        const ss = r.sensorStatus || {};
        applyVitalCard('cardHr', 'tagHr', 'hrValue', r.hr, ss.hr, 'MAX30102', 1);
        applyVitalCard('cardHrv', 'tagHrv', 'hrvValue', r.hrv, ss.hrv, 'MAX30102', 1);
        applyVitalCard('cardGsr', 'tagGsr', 'gsrValue', r.gsr, ss.gsr, 'tinyGSR', 0);
        applyVitalCard('cardTemp', 'tagTemp', 'tempValue', r.temperature, ss.temperature, 'DS18B20', 1);

        $('lastSource').textContent = r.source || '--';
        $('fingerStatus').textContent = r.fingerDetected === true ? 'Detected' : (r.fingerDetected === false ? 'No Finger' : '--');

        const f = r.contributingFactors || {};
        updateFactor('Hr', f.hr_contribution ?? 0, 3.4);
        updateFactor('Hrv', f.hrv_contribution ?? 0, 3.1);
        updateFactor('Gsr', f.gsr_contribution ?? 0, 2.5);
        updateFactor('Temp', f.temp_contribution ?? 0, 1.0);

        if (r.ppgAc != null && r.fingerDetected !== false) {
            state.ppgWave.push(Number(r.ppgAc));
            if (state.ppgWave.length > 120) state.ppgWave.shift();
            drawPpg();
        }
        if (r.irRaw != null) {
            $('irMeta').textContent = `IR: ${r.irRaw}`;
        }
    }

    function updateFactor(key, val, maxVal) {
        const pct = Math.max(0, Math.min(100, (Number(val) / maxVal) * 100));
        $(`f${key}`).style.width = `${pct}%`;
        $(`f${key}Val`).textContent = Number(val).toFixed(1);
    }

    function avgValid(arr) {
        const nums = arr.filter(v => v != null && !isNaN(v)).map(Number);
        if (!nums.length) return null;
        return nums.reduce((a, b) => a + b, 0) / nums.length;
    }

    function renderStats() {
        const h = state.history;
        $('totalReadings').textContent = h.length;
        const pAvg = avgValid(h.filter(r => r.predictionValid).map(r => r.painLevel));
        const pValid = h.filter(r => r.predictionValid && r.painLevel != null).map(r => Number(r.painLevel));
        const hrAvg = avgValid(h.map(r => r.hr));
        const hrvAvg = avgValid(h.map(r => r.hrv));

        $('avgPain').textContent = pAvg == null ? '--' : pAvg.toFixed(2);
        $('maxPain').textContent = pValid.length ? Math.max(...pValid).toFixed(2) : '--';
        $('avgHr').textContent = hrAvg == null ? '--' : hrAvg.toFixed(1);
        $('avgHrv').textContent = hrvAvg == null ? '--' : hrvAvg.toFixed(1);
    }

    function fmtCell(val, decimals) {
        if (val == null || isNaN(val)) return '<span style="color:#ff5c6c">--</span>';
        return decimals === 0 ? Math.round(Number(val)) : Number(val).toFixed(decimals);
    }

    function renderTable() {
        const body = $('readingsBody');
        const rows = [...state.history].reverse().slice(0, 20);
        if (!rows.length) {
            body.innerHTML = `<tr><td colspan="10" class="empty-state">No readings yet — connect ESP32 to GeoPathos_AI or click Start Simulator.</td></tr>`;
            return;
        }
        body.innerHTML = rows.map(r => {
            const valid = r.predictionValid && r.painLevel != null;
            const c = valid ? painColor(Number(r.painLevel)) : '#ff5c6c';
            return `<tr>
                <td>${r.id}</td>
                <td>${fmtTime(r.recordedAt)}</td>
                <td>${r.source || '--'}</td>
                <td>${fmtCell(r.hr, 1)}</td>
                <td>${fmtCell(r.hrv, 1)}</td>
                <td>${fmtCell(r.gsr, 0)}</td>
                <td>${fmtCell(r.temperature, 1)}</td>
                <td style="color:${c};font-weight:800">${valid ? Number(r.painLevel).toFixed(2) : '--'}</td>
                <td>${r.severity || '--'}</td>
                <td style="color:#7f95a6">${r.predictionStatus || ''} · ${r.predictionSource || '--'}</td>
            </tr>`;
        }).join('');
    }

    function renderAlerts() {
        const list = $('alertsList');
        $('alertCount').textContent = `${state.alerts.length} recent`;
        if (!state.alerts.length) {
            list.innerHTML = `<div class="empty-state">No alerts triggered yet. Moderate ≥ 4.5, Severe ≥ 7.0.</div>`;
            return;
        }
        list.innerHTML = state.alerts.slice(0, 15).map(a => `
            <div class="alert-item ${a.level}">
                <div class="alert-head">
                    <strong>${a.level} · ${a.metric}</strong>
                    <span>${fmtTime(a.createdAt)}</span>
                </div>
                <div>${a.message}</div>
            </div>
        `).join('');
    }

    function renderDeviceStatus(d) {
        if (!d || Object.keys(d).length === 0) return;
        $('shPpg').outerHTML = `<strong id="shPpg" class="${d.ppg_ok ? 'ok' : 'bad'}">${d.ppg_ok ? 'Connected' : 'Disconnected'}</strong>`;
        $('shGsr').outerHTML = `<strong id="shGsr" class="${d.gsr_ok ? 'ok' : 'bad'}">${d.gsr_ok ? 'Connected' : 'Disconnected'}</strong>`;
        $('shTemp').outerHTML = `<strong id="shTemp" class="${d.temp_ok ? 'ok' : 'bad'}">${d.temp_ok ? 'Connected' : 'Disconnected'}</strong>`;
        $('shUptime').textContent = fmtClock(d.uptime_s);
        $('shHeap').textContent = d.free_heap != null ? `${Math.round(d.free_heap / 1024)} KB` : '--';
        $('shVer').textContent = d.version || '--';
        $('ppgMeta').textContent = d.sampling_hz != null ? `${Number(d.sampling_hz).toFixed(1)} Hz` : '-- Hz';
        $('irMeta').textContent = d.ir_raw != null ? `IR: ${d.ir_raw}` : 'IR: --';
        if (d.finger != null) {
            $('fingerStatus').textContent = d.finger ? 'Detected' : 'No Finger';
        }
        if (d.ppg_ok && d.finger && d.ppg_ac != null) {
            state.ppgWave.push(Number(d.ppg_ac));
            if (state.ppgWave.length > 120) state.ppgWave.shift();
            drawPpg();
        }
    }

    function setupCanvas(canvas) {
        const dpr = window.devicePixelRatio || 1;
        const rect = canvas.getBoundingClientRect();
        canvas.width = Math.max(300, Math.floor(rect.width * dpr));
        canvas.height = Math.floor(rect.height * dpr);
        const ctx = canvas.getContext('2d');
        ctx.scale(dpr, dpr);
        return { ctx, w: rect.width, h: rect.height };
    }

    function drawTrend() {
        const canvas = $('trendCanvas');
        const { ctx, w, h } = setupCanvas(canvas);
        const meta = seriesMeta[state.activeSeries];
        const pts = state.history.slice(-80);
        const padL = 42, padR = 14, padT = 16, padB = 22;
        const pw = w - padL - padR, ph = h - padT - padB;

        ctx.clearRect(0, 0, w, h);

        const validPts = pts.filter(p => {
            const val = state.activeSeries === 'pain' ? (p.predictionValid ? p.painLevel : null) : p[meta.field];
            return val != null && !isNaN(val);
        });

        if (validPts.length < 2) {
            ctx.fillStyle = '#5e7486';
            ctx.font = '12px sans-serif';
            ctx.textAlign = 'center';
            ctx.fillText('Waiting for at least 2 valid readings (disconnected sensors excluded)...', w / 2, h / 2);
            $('trendMeta').textContent = meta.label;
            return;
        }

        const vals = validPts.map(p => Number(p[meta.field]));
        let minV = meta.min != null ? meta.min : Math.min(...vals);
        let maxV = meta.max != null ? meta.max : Math.max(...vals);
        if (maxV - minV < 1) { maxV += 1; minV -= 1; }

        ctx.strokeStyle = '#182530';
        ctx.lineWidth = 1;
        ctx.fillStyle = '#6c8294';
        ctx.font = '10px sans-serif';
        ctx.textAlign = 'right';
        for (let i = 0; i <= 4; i++) {
            const y = padT + (ph * i) / 4;
            const v = maxV - ((maxV - minV) * i) / 4;
            ctx.beginPath();
            ctx.moveTo(padL, y);
            ctx.lineTo(w - padR, y);
            ctx.stroke();
            ctx.fillText(v.toFixed(meta.field === 'gsr' ? 0 : 1), padL - 6, y + 3);
        }

        // Lift pen cleanly on null / disconnected points so gaps are honest
        ctx.strokeStyle = meta.color;
        ctx.lineWidth = 2.2;
        ctx.beginPath();
        let penDown = false;
        pts.forEach((p, i) => {
            const raw = state.activeSeries === 'pain' ? (p.predictionValid ? p.painLevel : null) : p[meta.field];
            if (raw == null || isNaN(raw)) {
                penDown = false;
                return;
            }
            const x = padL + (i / Math.max(1, pts.length - 1)) * pw;
            const norm = Math.max(0, Math.min(1, (Number(raw) - minV) / (maxV - minV)));
            const y = padT + (1 - norm) * ph;
            if (!penDown) {
                ctx.moveTo(x, y);
                penDown = true;
            } else {
                ctx.lineTo(x, y);
            }
        });
        ctx.stroke();

        const last = vals[vals.length - 1];
        $('trendMeta').textContent = `${meta.label} · Latest valid: ${last.toFixed(meta.field === 'gsr' ? 0 : 2)} (${validPts.length}/${pts.length} valid)`;
    }

    function drawPpg() {
        const canvas = $('ppgCanvas');
        const { ctx, w, h } = setupCanvas(canvas);
        const data = state.ppgWave;
        ctx.clearRect(0, 0, w, h);

        const mid = h / 2;
        ctx.strokeStyle = '#182530';
        ctx.lineWidth = 1;
        ctx.beginPath();
        ctx.moveTo(0, mid);
        ctx.lineTo(w, mid);
        ctx.stroke();

        const min = Math.min(...data);
        const max = Math.max(...data);
        const center = (min + max) / 2;
        const span = Math.max(40, max - min);

        ctx.strokeStyle = '#22e6f0';
        ctx.lineWidth = 2;
        ctx.beginPath();
        data.forEach((v, i) => {
            const x = (i / (data.length - 1)) * w;
            const y = mid - ((v - center) / span) * (h * 0.72);
            i === 0 ? ctx.moveTo(x, y) : ctx.lineTo(x, y);
        });
        ctx.stroke();
    }

    async function loadSnapshot() {
        try {
            const [snapRes, histRes] = await Promise.all([
                fetch('/api/dashboard'),
                fetch('/api/history?limit=150')
            ]);
            const snap = await snapRes.json();
            const hist = await histRes.json();

            state.history = Array.isArray(hist) ? hist : [];
            state.alerts = snap.recentAlerts || [];
            state.simRunning = !!snap.simulatorRunning;
            state.pollEnabled = !!snap.esp32PollEnabled;

            $('simToggleBtn').textContent = state.simRunning ? 'Stop Simulator' : 'Start Simulator';
            $('pollToggleBtn').textContent = state.pollEnabled ? 'Pause ESP32 Poll' : 'Resume ESP32 Poll';
            $('simMode').value = snap.simulatorMode || 'wave';
            $('espUrlLabel').textContent = snap.esp32BaseUrl || 'http://192.168.4.1';
            $('gsrBaseVal').textContent = Math.round(snap.gsrBaseline ?? 2048);

            setPill('pillEsp', snap.esp32Connected ? 'ok' : 'warn', snap.esp32Connected ? 'ESP32 Online' : 'ESP32 Waiting');
            setPill('pillMl', snap.mlServiceReachable ? 'ok' : 'warn', snap.mlServiceReachable ? 'ML Connected' : 'ML Fallback');
            setPill('pillDb', 'neutral', snap.storageMode?.startsWith('POSTGRES') ? 'PostgreSQL' : 'In-Memory');

            const banner = $('modelNotice');
            banner.className = `notice-banner ${snap.mlServiceReachable ? 'ok' : ''}`;
            $('modelNoticeText').textContent = `${snap.mlServiceStatus || ''} — ${snap.mlModelNote || ''}`;

            if (snap.esp32LiveStatus) renderDeviceStatus(snap.esp32LiveStatus);
            if (snap.latestReading) renderReading(snap.latestReading);
            renderStats();
            renderTable();
            renderAlerts();
            drawTrend();
            drawPpg();
        } catch (err) {
            setPill('pillSse', 'err', 'Backend Offline');
        }
    }

    function connectSse() {
        const es = new EventSource('/api/stream');
        es.addEventListener('connected', () => setPill('pillSse', 'ok', 'Live SSE'));
        es.addEventListener('reading', (e) => {
            const r = JSON.parse(e.data);
            state.history.push(r);
            if (state.history.length > 250) state.history.shift();
            if (r.source === 'ESP32') setPill('pillEsp', 'ok', 'ESP32 Online');
            renderReading(r);
            renderStats();
            renderTable();
            drawTrend();
        });
        es.addEventListener('device', (e) => {
            setPill('pillEsp', 'ok', 'ESP32 Online');
            renderDeviceStatus(JSON.parse(e.data));
        });
        es.addEventListener('alert', (e) => {
            state.alerts.unshift(JSON.parse(e.data));
            if (state.alerts.length > 20) state.alerts.pop();
            renderAlerts();
        });
        es.addEventListener('cleared', () => {
            state.history = [];
            state.alerts = [];
            renderStats();
            renderTable();
            renderAlerts();
            drawTrend();
        });
        es.onerror = () => setPill('pillSse', 'warn', 'Reconnecting...');
    }

    $('trendTabs').addEventListener('click', (e) => {
        const btn = e.target.closest('button[data-series]');
        if (!btn) return;
        document.querySelectorAll('#trendTabs .tab').forEach(b => b.classList.remove('active'));
        btn.classList.add('active');
        state.activeSeries = btn.dataset.series;
        drawTrend();
    });

    $('simToggleBtn').addEventListener('click', async () => {
        const next = !state.simRunning;
        await fetch('/api/simulator', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ running: next, mode: $('simMode').value })
        });
        state.simRunning = next;
        $('simToggleBtn').textContent = next ? 'Stop Simulator' : 'Start Simulator';
    });

    $('simMode').addEventListener('change', async () => {
        if (!state.simRunning) return;
        await fetch('/api/simulator', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ running: true, mode: $('simMode').value })
        });
    });

    $('sendTestBtn').addEventListener('click', async () => {
        const payload = {
            hr: Number($('inHr').value),
            hrv: Number($('inHrv').value),
            gsr: Number($('inGsr').value),
            temp: Number($('inTemp').value),
            ppg_ok: true,
            gsr_ok: true,
            temp_ok: true,
            finger: true,
            source: 'MANUAL_TEST',
            deviceId: 'dashboard-tester'
        };
        await fetch('/predict', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(payload)
        });
    });

    $('calibrateBtn').addEventListener('click', async () => {
        const btn = $('calibrateBtn');
        btn.textContent = 'Calibrating...';
        try {
            const res = await fetch('/api/device/calibrate', { method: 'POST' });
            const data = await res.json();
            alert(data.ok ? 'ESP32 GSR calibration started (5 seconds)!' : (data.error || 'Could not reach ESP32.'));
        } finally {
            btn.textContent = 'Calibrate GSR';
        }
    });

    $('pollToggleBtn').addEventListener('click', async () => {
        const next = !state.pollEnabled;
        const res = await fetch('/api/device/polling', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ enabled: next })
        });
        const data = await res.json();
        state.pollEnabled = !!data.poll_enabled;
        $('pollToggleBtn').textContent = state.pollEnabled ? 'Pause ESP32 Poll' : 'Resume ESP32 Poll';
    });

    $('clearBtn').addEventListener('click', async () => {
        if (!confirm('Clear all in-memory readings and alerts?')) return;
        await fetch('/api/history', { method: 'DELETE' });
    });

    window.addEventListener('resize', () => { drawTrend(); drawPpg(); });

    loadSnapshot();
    connectSse();
    setInterval(loadSnapshot, 6000);
})();
