/* S1 Dash UI. Runs inside the app's WebView (window.S1 is the Kotlin bridge) or
   in a plain browser, where a built-in demo bridge stands in.
   Kept to ES2017 for old Android 9 WebViews: no ?. or ??. */
(function () {
  "use strict";

  // ---------- bridge ----------
  var B = window.S1 || strictBridge(demoBridge());
  /** Like Android's WebView: a bridge method called without B as "this" throws, so the browser demo catches that mistake too. */
  function strictBridge(o) {
    Object.keys(o).forEach(function (k) {
      var f = o[k];
      if (typeof f === "function") o[k] = function () { if (this !== o) throw new TypeError("Java bridge method can't be invoked on a non-injected object: " + k); return f.apply(o, arguments); };
    });
    return o;
  }

  // ---------- replay a real log (#1301): the same reader as LogReplay.kt, for the browser demo ----------
  // Keep in step with LogReplay.kt: the S1 Dash keys (DataHub.LOG_COLUMNS), the SimosTools names and units
  // (from s1-logs' columns.py), the step keys and the derived values.
  var RP_DASH_KEYS = ["rpm", "boost", "map", "mapSp", "ambient", "iat", "coolant", "oil", "knockAvg",
    "knock1", "knock2", "knock3", "knock4", "timing", "wastegate", "put", "lambda", "afr", "stft", "ltft",
    "fpDi", "fpMpi", "pedal", "throttle", "speed", "ecuSpeed", "gear", "torque",
    "clutchSlip", "clutchLoad", "clutchWarn", "battery",
    "putSp", "lambdaSp", "torqueReq", "fpDiSp", "fpMpiSp", "lpfpDuty", "cruise", "boostDev", "lambdaDev", "fpDiDev", "fpMpiDev",
    "hxMode", "hxLock", "hxLockTarget", "hxClutchTemp", "hxModuleTemp", "hxVolts", "hxTempProt",
    "gLat", "gLon", "bmVolts", "bmTemp", "bmSoc",
    "ambientTemp", "injDi", "injMpi", "airflow", "airmass", "wgFinal", "exhFlow", "intFlow", "combMode", "fuelFlowSp", "wgBase", "wgI", "wgPd",
    "putIInhibit", "dvPos", "valveLift", "wgSp",
    "ambientBar", "misfires", "turbo", "dtcEcu", "dtcHaldex", "bmCharging", "hxFinTemp",
    "hxLimp", "hxFaultStored", "hxAwdLamp", "hxTemp", "hxHaldexCan", "hxBusFps", "ohWakeThr", "mapSlotNo"];   // #1508; mapSlotNo: the running map slot, 1-6
  var RP_STEP = ["gear", "cruise", "hxMode", "hxTempProt", "clutchWarn", "misfires", "dtcEcu", "dtcHaldex", "combMode", "putIInhibit", "valveLift",
    "hxBrake", "hxHazard", "hxHandbrake", "hxTcOff", "hxExtBtn", "bmCharging", "mapSlotRaw", "mapMenuRaw",
    "hxLimp", "hxFaultStored", "hxAwdLamp", "hxHaldexCan", "mapSlotNo"];
  var RP_SIMOS = (function () {
    function same(v) { return v; }
    function hpa(v) { return v / 10; }
    var pct = { "%": same }, deg = { "°": same, deg: same }, degC = { "°c": same, c: same }, bar = { bar: same },
      kpa = { kpa: same, hpa: hpa }, nm = { nm: same }, none = { "": same }, m = {};
    function add(key, names, units) { names.forEach(function (n) { m[n.toLowerCase()] = [key, units]; }); }
    add("rpm", ["Engine Speed", "RPM"], { rpm: same });
    add("pedal", ["Pedal Pos", "Accelerator Pedal"], pct);
    add("throttle", ["TPS", "Throttle"], pct);
    add("boost", ["Boost"], { bar: same, psi: function (v) { return v * 0.0689475729; }, kpa: function (v) { return v / 100; }, hpa: function (v) { return v / 1000; } });
    add("map", ["MAP"], kpa); add("mapSp", ["MAP SP"], kpa); add("put", ["PUT"], kpa); add("putSp", ["PUT SP"], kpa);
    add("ambient", ["Ambient Press"], kpa);
    for (var c = 1; c <= 4; c++) add("knock" + c, ["Knock Cyl " + c], deg);
    add("timing", ["Ign Avg", "Ignition Timing"], deg);
    add("lambda", ["Lambda"], { l: same, "": same }); add("lambdaSp", ["Lambda SP"], { l: same, "": same });
    add("iat", ["IAT"], degC); add("coolant", ["Coolant Temp"], degC); add("oil", ["Oil Temp"], degC);
    add("fpMpi", ["FP MPI"], bar); add("fpMpiSp", ["FP MPI SP"], bar); add("fpDi", ["FP DI"], bar); add("fpDiSp", ["FP DI SP"], bar);
    add("lpfpDuty", ["LPFP Duty"], pct);
    add("torque", ["Torque"], nm); add("torqueReq", ["Torque Req"], nm);
    add("wastegate", ["Wastegate"], pct);
    add("gear", ["Gear"], none);
    add("ecuSpeed", ["Vehicle Speed"], { "km/hr": same, "km/h": same, kph: same });
    add("stft", ["STFT"], pct); add("ltft", ["LTFT"], pct);
    add("battery", ["Battery Voltage"], { v: same });
    add("cruise", ["Cruise"], none); add("misfires", ["Misfires"], none);
    add("turbo", ["Turbo Speed"], { rpm: same, krpm: same });   // the PID is already krpm
    // HSL only (HslChannels.kt)
    add("airflow", ["Airflow"], { "kg/hr": same, "kg/h": same });
    add("airmass", ["Airmass"], { "mg/stk": same });
    add("ambientTemp", ["Ambient Temp"], degC);
    add("injDi", ["Inj PW DI"], { "ms": same });
    add("injMpi", ["Inj PW MPI"], { "ms": same });
    add("fuelFlowSp", ["Fuel Flow SP"], { "mg/stk": same });
    add("wgFinal", ["WG Pos Final"], pct);
    add("wgBase", ["WG Pos Base"], pct);
    add("wgI", ["WG I Value"], pct);
    add("wgPd", ["WG P-D Value"], pct);
    add("wgSp", ["Wastegate SP"], pct);
    add("exhFlow", ["Exh Flow Fac"], none);
    add("intFlow", ["Int Flow Fac"], none);
    add("combMode", ["Comb Mode"], none);
    add("putIInhibit", ["PUT I Inhibit"], none);
    add("dvPos", ["DV Position"], pct);
    add("valveLift", ["Valve Lift Pos"], none);
    return m;
  })();
  function rpSplitHeader(cell) {
    var m = /^(.*?)\s*\(([^()]*)\)\s*$/.exec(cell.trim());
    return m ? [m[1].trim(), m[2].trim()] : [cell.trim(), ""];
  }
  function rpNum(s) { if (s === undefined) return NaN; s = s.trim(); return s === "" || !/^[-+0-9.eE]+$/.test(s) ? NaN : Number(s); }
  /** An S1 Dash or SimosTools CSV -> {name, format, keys, t: [ms], cols: [[value or NaN]]}. Throws Error(why). */
  function replayParse(text, name) {
    if (!text || !text.trim()) throw new Error("The file is empty");
    var lines = text.replace(/^﻿/, "").split("\n");
    var header = lines[0].replace(/\r$/, "").split(","), first = header[0].trim().toLowerCase(), dash = first === "time_ms";
    if (!dash && first !== "time") {
      if (first === "time stamp") throw new Error("This is a SimosTools CAN dump, not a log");
      throw new Error("Not a log S1 Dash can replay: it starts with '" + header[0].slice(0, 30) + "'");
    }
    var keys = [], plan = [];
    for (var i = 1; i < header.length; i++) {
      var key = null, conv = null;
      if (dash) { var k = header[i].trim(); if (RP_DASH_KEYS.indexOf(k) >= 0) { key = k; conv = function (v) { return v; }; } }
      else {
        var nu = rpSplitHeader(header[i]), mp = RP_SIMOS[nu[0].toLowerCase()], cv = mp && mp[1][nu[1].toLowerCase()];
        if (mp && cv) { key = mp[0]; conv = cv; }
      }
      if (!key || keys.indexOf(key) >= 0) continue;
      keys.push(key); plan.push([i, keys.length - 1, conv]);
    }
    if (!keys.length) throw new Error("No readings S1 Dash knows in this log");
    var scale = dash ? 1 : 1000, t = [], cols = keys.map(function () { return []; }), t0 = NaN, last = -Infinity;
    for (var r = 1; r < lines.length && t.length < 400000; r++) {
      var line = lines[r].replace(/\r$/, "");
      if (!line.trim()) continue;
      var f = line.split(","), tv = rpNum(f[0]);
      if (!isFinite(tv)) continue;
      if (isNaN(t0)) t0 = tv;
      var ms = Math.round((tv - t0) * scale);
      if (ms <= last) ms = last + 1;   // SimosTools time can step back after a reconnect
      last = ms; t.push(ms);
      for (var c = 0; c < cols.length; c++) cols[c].push(NaN);
      for (var p = 0; p < plan.length; p++) { var v = rpNum(f[plan[p][0]]); if (isFinite(v)) cols[plan[p][1]][t.length - 1] = plan[p][2](v); }
    }
    if (!t.length) throw new Error("No rows in this log");
    return { name: name || "", format: dash ? "S1 Dash" : "SimosTools", keys: keys, t: t, cols: cols, dur: t[t.length - 1] };
  }
  function replayRow(log, ms) {
    var t = log.t, lo = 0, hi = t.length - 1;
    if (ms <= t[0]) return 0;
    if (ms >= t[hi]) return hi;
    while (lo < hi) { var mid = (lo + hi + 1) >> 1; if (t[mid] <= ms) lo = mid; else hi = mid - 1; }
    return lo;
  }
  /** The readings at ms: smooth values interpolated, steps held, blanks left blank, then the derived ones. */
  function replayAt(log, ms) {
    var out = {}, i = replayRow(log, ms), j = i + 1 < log.t.length && ms > log.t[i] ? i + 1 : i;
    var f = j === i || log.t[j] === log.t[i] ? 0 : (ms - log.t[i]) / (log.t[j] - log.t[i]);
    for (var k = 0; k < log.keys.length; k++) {
      var a = log.cols[k][i], b = log.cols[k][j];
      if (isNaN(a)) continue;
      out[log.keys[k]] = f <= 0 || isNaN(b) || RP_STEP.indexOf(log.keys[k]) >= 0 ? a : a + (b - a) * f;
    }
    replayDerive(out);
    return out;
  }
  function replayDerive(v) {
    var map = v.map, amb = v.ambient;
    if (v.boost === undefined && map !== undefined && amb !== undefined) v.boost = (map - amb) / 100;
    if (v.ambientBar === undefined && amb !== undefined) v.ambientBar = amb / 100;
    if (v.knockAvg === undefined && [1, 2, 3, 4].every(function (c) { return v["knock" + c] !== undefined; })) v.knockAvg = (v.knock1 + v.knock2 + v.knock3 + v.knock4) / 4;
    if (v.lambda === undefined && v.afr !== undefined) v.lambda = v.afr / 14.7;
    if (v.afr === undefined && v.lambda !== undefined) v.afr = v.lambda * 14.7;
    if (v.boostDev === undefined && map !== undefined && v.mapSp !== undefined) v.boostDev = (map - v.mapSp) / 100;
    [["lambda", "lambdaSp", "lambdaDev"], ["fpDi", "fpDiSp", "fpDiDev"], ["fpMpi", "fpMpiSp", "fpMpiDev"]].forEach(function (d) {
      if (v[d[2]] === undefined && v[d[0]] !== undefined && v[d[1]] !== undefined) v[d[2]] = v[d[0]] - v[d[1]];
    });
  }

  /** The made-up sample log (sample-replay.js), loaded on first use: a script works from file:// where a CSV can't be read. */
  function replaySample(done) {
    if (window.S1_SAMPLE_REPLAY) { done(window.S1_SAMPLE_REPLAY); return; }
    var sc = document.createElement("script");
    sc.src = "sample-replay.js";
    sc.onload = function () { done(window.S1_SAMPLE_REPLAY || ""); };
    sc.onerror = function () { done(""); };
    document.head.appendChild(sc);
  }

  function demoBridge() {
    // Alerts (#1508) for the screenshots: ?alert shows the 19 Dec limp mode (+ the CAN sleep risk with ?alert=2), and a short history.
    var aNow = Date.now(), aq = (location.search.match(/[?&]alert=?(\w*)/) || [])[1];
    var demoAlerts = aq === undefined ? [] : [
      { n: 1, rule: "coolantHot", level: "crit", title: "Coolant hot", detail: "112 °C. Ease off; stop if it keeps rising.", at: aNow - 3 * 86400000, resolvedAt: aNow - 3 * 86400000 + 95000, dismissedAt: 0, values: { coolant: 112 } },
      { n: 2, rule: "knock", level: "warn", title: "Knock", detail: "Average -3.4° timing pulled. Ease off.", at: aNow - 86400000, resolvedAt: aNow - 86400000 + 4000, dismissedAt: aNow - 86400000 + 2000, values: { knockAvg: -3.4 } },
      { n: 3, rule: "hxStored", level: "warn", title: "Fault stored in the Haldex", detail: "Not necessarily active now. Read it on the Faults page.", at: aNow - 600000, resolvedAt: 0, dismissedAt: aNow - 590000, values: {} },
      { n: 4, rule: "hxLimp", level: "crit", title: "Haldex in limp mode", detail: "4WD may be off. Drive gently, then scan the Haldex (OpenHaldex Faults, or VCDS 22).", at: aNow - 60000, resolvedAt: 0, dismissedAt: 0, values: { hxTemp: 14, hxLock: 6, hxMode: 5 } }
    ].concat(aq === "2" ? [{ n: 5, rule: "ohSleepRisk", level: "crit", title: "OpenHaldex could sleep while driving", detail: "The car's bus is at 1310 frames/s and OpenHaldex sleeps below 1350. Turn its CAN sleep off, or set the wake threshold well below the running rate.", at: aNow - 30000, resolvedAt: 0, dismissedAt: 0, values: { hxBusFps: 1310, ohWakeThr: 1350 } }] : []);
    function demoAlertsJson() {
      var act = demoAlerts.filter(function (x) { return !x.resolvedAt; }).sort(function (a, b) { return (b.level === "crit") - (a.level === "crit") || b.at - a.at; });
      return JSON.stringify({ active: act, total: demoAlerts.length });
    }
    var settings = { theme: "s1", ohEnabled: "1", ohHost: "auto", ecuAdapter: "bridge", ecuMac: "",
      bridgeName: "BLE_TO_ISOTP20", bridgePassword: "", autoLog: "pedal", carplayPkg: "", carplayName: "", returnBubble: "1", openAtBoot: "1", tailscaleAtBoot: "1", alertChime: "1", alertOverlay: "1", alertExpertMin: "0", stayConnected: "1", permPrompted: "", mediaKeysFlip: "0", needleFeel: "smooth", chronoGps: "1", gSource: "auto", gpsSource: "auto", linkRole: "dash", carPaint: "sepang", carRoof: "body", carPicture: "photo", carPhotoLights: "[]", carPhotoLamp: "", startupAnim: "1", openScreen: "perf", needleSweep: "1", bm6Enabled: "1", bm6Mac: "", bm6Type: "", trackCar: "0", smsEnabled: "0", faultMods: "", smsNumbers: "", parkWebhook: "", updateCheck: "1", updateAuto: "1", engPages: "", mapSlot: "1", hslLog: "1", mapSlotBase: "0", mapSlotNames: "", logServer: "", logTune: "", menuStyle: /[?&]ring/.test(location.search) ? "ring" : "tiles", driveSide: /[?&]lhd/.test(location.search) ? "lhd" : "rhd", backupServer: "", disNav: "1", disMedia: "1", disMediaPop: "1", dialL: "boost", dialLs: "coolant", dialR: "oil", dialRs: "hxClutchTemp", cen1: "peak", cen2: "atm", cen3: "hxVolts", cen4: "clutchLoad", perfTyres: "1", unitPressure: "bar", unitTyre: "psi", unitTemp: "C", unitSpeed: "kmh", unitTorque: "Nm", unitPower: "PS", dtcIndicator: "1", boostTarget: "1.8", tpmsSource: "sim", tpmsRelay: "0", tpmsBaud: "19200", tpmsFront: "230", tpmsRear: "220", tpmsSwap: "none", adbHome: "0", adbHomeWifi: "", demo: "1", uiScale: "100" };
    try { var saved = JSON.parse(localStorage.getItem("s1demo") || "{}"); for (var k in saved) settings[k] = saved[k]; } catch (e) {}
    var q = location.search.replace("?", "").split("&");
    q.forEach(function (p) { var kv = p.split("="); if (kv[0] && kv[0] in settings) settings[kv[0]] = decodeURIComponent(kv[1] || ""); });
    var cal = { state: (location.search.match(/[?&]flash=(\w+)/) || [])[1] || "", slot: 0, slots: [
      { slot: 0, name: "95 RON", box: "8X0906259 B", sha: "4be81c07", last: "2026-11-05 16:40" }, { slot: 1, name: "99 RON", box: "8X0906259 B", sha: "a17d33f0" },
      { slot: 2, name: "95 RON with start-stop", box: "8X0906259 B", sha: "c20e94aa" }, { slot: 3 }, { slot: 4 }] };
    // ?ohreset pretends OpenHaldex has been reset to factory settings since the last backup.
    var demoCfg = /[?&]ohreset/.test(location.search) ? JSON.stringify({ at: "2026-11-27T08:12:40Z", changes: "haldexGeneration 1 (was 51), lockArray changed, tcForceMode false (was true), liveDiagEnabled false (was true), and 9 more", count: 13, factory: true }) : "";
    var demoMsg = "", demoRestore = "";
    var demoBackups = [{ name: "openhaldex-2026-11-27T08-12-40Z.json", at: "2026-11-27T08:12:40Z", fw: "11.10.0", gen: 51, where: "both" },
      { name: "openhaldex-2026-11-24T17-02-11Z.json", at: "2026-11-24T17:02:11Z", fw: "11.10.0", gen: 51, where: "both" },
      { name: "openhaldex-2026-11-13T09-30-00Z-3fa9c2d1e077.json", at: "2026-11-13T09:30:00Z", fw: "11.8.2", gen: 51, where: "server" }];
    var demoPaused = false, DEMO_ART = "data:image/svg+xml;utf8," + encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" width="96" height="96"><defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#6a2c91"/><stop offset="1" stop-color="#e0475b"/></linearGradient></defs><rect width="96" height="96" fill="url(#g)"/><circle cx="48" cy="48" r="24" fill="none" stroke="#fff" stroke-opacity=".5" stroke-width="5"/></svg>');
    // Tyres (#982), like the app's simulator: warming up, the rear right with a slow puncture (low after
    // about 3 minutes), then the rear left's sensor battery low. With ?still all four are fine, unless
    // ?tyreleak: the front left leaking, the rear right low, the rear left's battery low. Alerts as Tpms.Watch.
    function demoTyres(v, s, t) {
      if (settings.demo !== "1" && (settings.tpmsSource || "off") === "off") return;
      var still = /[?&]still/.test(location.search), leak = /[?&]tyreleak/.test(location.search);
      var tf = parseFloat(settings.tpmsFront) || 230, tr = parseFloat(settings.tpmsRear) || 220, min = (still ? t : (Date.now() - t0) / 1000) / 60, warm = 1 - Math.exp(-min / 8);
      var raw = [0, 1, 2, 3].map(function (w) {
        var p = (w < 2 ? tf : tr) * (1 + 0.1 * warm) + (w % 2) * 2;
        if (w === 3 && (leak || !still)) p = leak ? 190 + 20 * warm : 214 + 20 * warm - 3 * min;
        if (w === 0 && leak) p = Math.max(100, 236 - min * 40);
        var f = w === 2 && (leak || (!still && min > 2)) ? 1 : w === 0 && leak ? 2 : 0;
        return { p: Math.round(Math.max(0, p) / 3.44) * 3.44, t: Math.round(14 + warm * (w < 2 ? 22 : 18) + w), f: f, age: (Math.floor(t) + w * 2) % 7, id: "1A2B3C0" + w };
      });
      var swap = { fr: [2, 3, 0, 1], lr: [1, 0, 3, 2], x: [3, 2, 1, 0] }[settings.tpmsSwap] || [0, 1, 2, 3];
      var codes = ["FL", "FR", "RL", "RR"], names = ["front left", "front right", "rear left", "rear right"], alerts = [], ids = [];
      var pu = settings.unitTyre || "psi";
      function P(k) { return pu === "psi" ? (k * 0.145038).toFixed(1) + " psi" : pu === "kPa" ? k.toFixed(0) + " kPa" : (k / 100).toFixed(2) + " bar"; }
      swap.forEach(function (ri, i) {
        var w = raw[ri], c = codes[i], tgt = i < 2 ? tf : tr, n = "Tyre " + names[i];
        v["tpms" + c] = w.p; v["tpmsT" + c] = w.t; v["tpmsA" + c] = w.age; v["tpmsB" + c] = w.f; ids.push(w.id);
        if (w.f & 2) alerts.push({ code: "leak", wheel: i, level: 2, text: n + " leaking: " + P(w.p) + ", stop safely" });
        if (w.p < tgt * 0.8) alerts.push({ code: "vlow", wheel: i, level: 2, text: n + " very low: " + P(w.p) + ", set " + P(tgt) });
        else if (w.p < tgt * 0.9) alerts.push({ code: "low", wheel: i, level: 1, text: n + " low: " + P(w.p) + ", set " + P(tgt) });
        else if (w.p > tgt * 1.3) alerts.push({ code: "high", wheel: i, level: 1, text: n + " high: " + P(w.p) + ", set " + P(tgt) });
        if (w.f & 1) alerts.push({ code: "battery", wheel: i, level: 1, text: n + ": sensor battery low" });
      });
      var ORD = ["leak", "vlow", "hot", "low", "high", "lost", "battery"];
      alerts.sort(function (a, b) { return b.level - a.level || ORD.indexOf(a.code) - ORD.indexOf(b.code) || a.wheel - b.wheel; });
      codes.forEach(function (c, i) { v["tpmsS" + c] = alerts.reduce(function (m, a) { return a.wheel === i ? Math.max(m, a.level) : m; }, 0); });
      s.tpms = "simulated"; s.tpmsIds = JSON.stringify(ids); s.tpmsAlerts = JSON.stringify(alerts);
      s.tpmsAlert = alerts.length ? JSON.stringify(alerts[0]) : "";
    }
    var t0 = Date.now(), peak = 0, logging = false, autoRec = /[?&]autorec/.test(location.search), logAt = 0, demoSlip = /[?&]slip/.test(location.search), demoGears = [1, 2, 3, 4, 5, 6];
    // Replay (#1301): ?replay=sample (the made-up log), ?replay=<url of a CSV>, or a file picked here. ?rpos=<s> starts
    // there (with ?still it stays there), ?rpstop pretends real data came in and stopped it.
    var rp = { log: null, raw: 0, playing: false, running: false, speed: 1, loop: true, last: Date.now(), why: "", from: "", peak: 0 };
    var STILL = /[?&]still/.test(location.search);
    function rpPos() { return Math.min(rp.raw, rp.log.dur); }
    function rpTick() {
      var now = Date.now(), dt = now - rp.last;
      rp.last = now;
      if (!rp.log || !rp.running || !rp.playing || STILL) return;
      rp.raw += dt * rp.speed;
      if (rp.raw <= rp.log.dur) return;
      if (rp.loop && rp.log.dur > 0) { if (rp.raw >= rp.log.dur + 1000) rp.raw = 0; }
      else { rp.raw = rp.log.dur; rp.playing = false; }
    }
    function rpLoad(text, name, from) {
      var log;
      try { log = replayParse(text, name); } catch (e) { return e.message; }
      rp.log = log; rp.from = from; rp.raw = 0; rp.playing = true; rp.running = true; rp.why = ""; rp.last = Date.now(); rp.peak = 0;
      var m = /[?&]rpos=([\d.]+)/.exec(location.search);
      if (m) rp.raw = Math.min(log.dur, parseFloat(m[1]) * 1000); else if (STILL) rp.raw = Math.round(log.dur * 0.3);
      if (/[?&]rpstop/.test(location.search)) { rp.running = false; rp.playing = false; rp.why = "Stopped: live data is coming in from the ECU or OpenHaldex"; }
      if (settings.demo !== "2") { settings.demo = "2"; try { localStorage.setItem("s1demo", JSON.stringify(settings)); } catch (e) {} }
      return "";
    }
    function rpClose() { rp.log = null; rp.running = false; rp.playing = false; rp.why = ""; }
    function rpBrief() {
      if (!rp.log) return settings.demo === "2" || rp.why ? { state: "none", why: rp.why } : null;
      return { state: !rp.running ? "stopped" : rp.playing ? "playing" : "paused", name: rp.log.name, format: rp.log.format, from: rp.from,
        pos: Math.round(rpPos()), dur: rp.log.dur, speed: rp.speed, loop: rp.loop, why: rp.why };
    }
    function rpChanged(err) { setTimeout(function () { if (window.replayChanged) window.replayChanged(err); }, 0); }
    (function () {
      var m = /[?&]replay=([^&]+)/.exec(location.search);
      if (!m) return;
      var u = decodeURIComponent(m[1]);
      if (u === "sample") { replaySample(function (txt) { rpChanged(txt ? rpLoad(txt, "sample-replay.csv", "sample") : "The sample log didn't load"); }); return; }
      var x = new XMLHttpRequest();
      x.open("GET", u);
      x.onload = function () { rpChanged(x.status < 300 ? rpLoad(x.responseText, u.split("/").pop(), "url") : "That address said " + x.status); };
      x.onerror = function () { rpChanged("Can't load " + u + ". A page opened from a file can't read other files: use Open a file…"); };
      x.send();
    })();
    var demoLk = { ask: {} };
    var DEMO_LOGS = [{ id: 412, filename: "s1dash_auto_2026-12-09_17-31-08.csv", started_at: "2026-12-09T17:31:08+00:00", duration_s: 46.2, n_pulls: 1, tune: "stage 1", device: "tbox", source: "api" },
      { id: 408, filename: "simostools-2026_12_06-11_02_45.csv", started_at: "2026-12-06T11:02:45+00:00", duration_s: 1284.5, n_pulls: 3, tune: "stage 1", device: null, source: "upload" },
      { id: 397, filename: "s1dash_2026-11-30_09-12-00.csv", started_at: "2026-11-30T09:12:00+00:00", duration_s: 612.0, n_pulls: 0, tune: null, device: "tbox", source: "api" }];
    return {
      snapshot: function () {
        var t = (Date.now() - t0) / 1000, pull = Math.max(0, Math.sin(t * 0.5));
        if (/[?&]still/.test(location.search)) pull = 0.78, t = 40;
        var boost = pull * 1.78 - 0.55 * (1 - pull);
        peak = Math.max(peak, boost);
        var v = { rpm: 1500 + pull * 4800, ambient: 101.3, ambientBar: 1.013, map: 101.3 + boost * 100, mapSp: 101.3 + pull * 182,
          boost: boost, coolant: Math.min(90, 70 + t * 0.4), oil: Math.min(104, 62 + t * 0.25), iat: 18 + pull * 9,
          knock1: 0, knock2: 0, knock3: pull > 0.9 ? -1.5 : 0, knock4: 0, knockAvg: pull > 0.9 ? -0.38 : 0, timing: 8 + (1 - pull) * 14,
          wastegate: 20 + pull * 70, put: 101 + pull * 185, afr: 14.7 - pull * 2.9, lambda: 1 - pull * 0.2, stft: 0.8, ltft: 1.6,
          fpDi: 150 + pull * 200, fpMpi: 4.8, putSp: 101 + pull * 190, lambdaSp: 1 - pull * 0.19, torqueReq: 60 + pull * 320,
          fpDiSp: 150 + pull * 205, fpMpiSp: 5, lpfpDuty: 30 + pull * 45, boostDev: -pull * 0.04, lambdaDev: -pull * 0.01, fpDiDev: -pull * 5, fpMpiDev: -0.2, pedal: pull * 100, battery: 14.2, ecuSpeed: 60 + pull * 40, gear: 3, misfires: 0, turbo: 40 + pull * 120,
          torque: 60 + pull * 310, clutchSlip: demoSlip ? 8 : 0, clutchLoad: demoSlip ? 94 : 22, clutchWarn: demoSlip ? 1 : 0,
          hxMode: 2, hxLock: 30 + pull * 60, hxLockTarget: 30 + pull * 65, hxClutchTemp: Math.min(70, 30 + t * 0.15 + pull * 6),
          hxModuleTemp: 24, hxFinTemp: 22, hxLimp: /[?&]alert/.test(location.search) ? 1 : 0, hxFaultStored: /[?&]alert/.test(location.search) ? 1 : 0, hxTemp: 14, hxBusFps: /[?&]alert=2/.test(location.search) ? 1310 : 1420, ohWakeThr: /[?&]alert=2/.test(location.search) ? 1350 : 500, hxVolts: 13.9, hxBrake: /[?&]brake/.test(location.search) ? 1 : 0, hxHazard: /[?&]haz/.test(location.search) ? 1 : 0, hxHandbrake: 0, bmVolts: /[?&]bathigh/.test(location.search) ? 15.32 : 14.28 - pull * 0.12, bmTemp: 21, bmSoc: 100, bmCharging: 1, hxTempProt: 0, dtcEcu: 2, dtcHaldex: 0,
          gLat: Math.sin(t * 0.31) * 0.95, gLon: -pull * 0.45 + Math.max(0, -Math.sin(t * 0.5 + 0.6)) * 0.8 };
        // Map slot: slot 1, the stalk menu choosing slot 3 for a few seconds, then slot 3, and back.
        var mph = t % 40, mcur = Math.floor(t / 40) % 2 ? 2 : 0;
        v.mapSlotRaw = mcur; v.mapMenuRaw = mph > 34 ? (mcur ? 0 : 2) : mcur;
        // A replay shows the log alone, as the app does when no car is connected.
        rpTick();
        var replaying = !!(rp.log && rp.running);
        if (replaying) { v = replayAt(rp.log, rpPos()); if (v.boost !== undefined) rp.peak = Math.max(rp.peak, v.boost); }
        var out = { v: v, s: { alerts: demoAlertsJson(), ohSleep: "aggressive", mapSlot: "reading (HSL)", mapSlotReply: "reply 7E 02 02", hsl: "ready: 49 channels", oh: /[?&]ohdown/.test(location.search) ? "reconnecting" : "demo", simos: /[?&]simos/.test(location.search) ? "connected" : undefined, ecu: /[?&]ecudown/.test(location.search) ? "adapter not found" : /[?&]simos/.test(location.search) ? "in use by SimosTools" : /[?&]elm/.test(location.search) ? "connected (ELM327)" : "demo", ecuData: /[?&]elm/.test(location.search) ? "core" : undefined, ecuRate: /[?&]elm/.test(location.search) ? "3.2" : undefined, ohCfg: demoCfg, ohBackupMsg: demoMsg, ohRestore: demoRestore, bm6: "demo",
          bmAlert: /[?&]bathigh/.test(location.search) ? JSON.stringify({ code: "high", level: 2, text: "Battery 15.3 V: charging too high, voltage regulator? Switch off what you can" }) : "" },  peak: replaying ? rp.peak : /[?&]still/.test(location.search) ? 1.78 : peak, logging: logging || autoRec, logMode: logging ? "manual" : autoRec ? "auto" : "", logWhy: !logging && autoRec ? "WOT" : "", logSince: logging ? logAt : autoRec ? t0 : 0, replay: rpBrief() || undefined, t: Date.now() };
        demoTyres(v, out.s, t);
        return JSON.stringify(out);
      },
      settings: function () { return JSON.stringify(settings); },
      setSetting: function (k, v) { settings[k] = v; if (k === "demo" && v !== "2") rpClose(); try { localStorage.setItem("s1demo", JSON.stringify(settings)); } catch (e) {} },
      replayState: function () { return JSON.stringify(rpBrief() || { state: "none" }); },
      replayLogs: function () { setTimeout(function () { window.replayLogsResult(JSON.stringify({ logs: DEMO_LOGS })); }, 400); },
      // The demo has no s1-logs: every log in its list plays the sample.
      replayOpenLog: function (id, name) { replaySample(function (txt) { rpChanged(txt ? rpLoad(txt, name, "s1-logs") : "The sample log didn't load"); }); },
      replayOpenText: function (text, name) { return rpLoad(text, name, "sample"); },
      replayOpenFile: function () {
        var inp = document.createElement("input");
        inp.type = "file"; inp.accept = ".csv,text/csv,text/plain";
        inp.onchange = function () {
          var f = inp.files[0], fr = new FileReader();
          if (!f) return;
          fr.onload = function () { rpChanged(rpLoad(String(fr.result), f.name, "file")); };
          fr.readAsText(f);
        };
        inp.click();
      },
      replayPlay: function () {
        if (!rp.log) return "Pick a log first";
        if (!rp.loop && rp.raw >= rp.log.dur) rp.raw = 0;
        rp.playing = true; rp.running = true; rp.why = ""; rp.last = Date.now();
        return "";
      },
      replayPause: function () { rp.playing = false; },
      replayStop: function () { rp.running = false; rp.playing = false; },
      replayClose: function () { rpClose(); },
      replaySpeed: function (x) { rp.speed = [0.5, 1, 2, 4].reduce(function (b, s) { return Math.abs(s - x) < Math.abs(b - x) ? s : b; }, 1); },
      replaySeek: function (ms) { if (rp.log) rp.raw = Math.max(0, Math.min(rp.log.dur, ms)); },
      replayLoop: function (on) { rp.loop = !!on; },
      // Your car photo: ?carphoto=<url> for screenshots, else one picked here, kept in this browser.
      carPhoto: function () {
        var m = /[?&]carphoto=([^&]+)/.exec(location.search);
        if (m) return decodeURIComponent(m[1]);
        try { return localStorage.getItem("s1carphoto") || ""; } catch (e) { return ""; }
      },
      introLogo: function () {
        var m = /[?&]logo=([^&]+)/.exec(location.search);
        if (m) return decodeURIComponent(m[1]);
        try { return localStorage.getItem("s1logo") || ""; } catch (e) { return ""; }
      },
      introLogoPick: function () { this.carPhotoPick("s1logo"); },
      introLogoClear: function () { try { localStorage.removeItem("s1logo"); } catch (e) {} },
      carPhotoPick: function (key) {
        var inp = document.createElement("input");
        inp.type = "file"; inp.accept = "image/*";
        inp.onchange = function () {
          var fr = new FileReader();
          fr.onload = function () {
            var img = new Image();
            img.onload = function () {
              var k = Math.min(1, 1600 / img.width), cv = document.createElement("canvas");
              cv.width = Math.round(img.width * k); cv.height = Math.round(img.height * k);
              cv.getContext("2d").drawImage(img, 0, 0, cv.width, cv.height);
              try { localStorage.setItem(key || "s1carphoto", cv.toDataURL("image/png")); } catch (e) {}
              var changed = key ? window.introLogoChanged : window.carPhotoChanged;
              if (changed) changed("");
            };
            img.src = fr.result;
          };
          if (inp.files[0]) fr.readAsDataURL(inp.files[0]);
        };
        inp.click();
      },
      carPhotoClear: function () { try { localStorage.removeItem("s1carphoto"); } catch (e) {} },
      version: function () { return "browser demo"; },
      setMode: function () {}, resetPeak: function () { peak = 0; }, pollFocus: function () {},
      clutchInfo: function () { return JSON.stringify({ gears: demoGears }); }, clutchReset: function () { demoGears = []; },
      haldexDtcs: function () { return JSON.stringify({ state: "done", dtcs: [] }); },
      haldexDtcRead: function () {}, haldexDtcClear: function () {},
      // ?media and ?nav pretend a song is playing and a route is running, for the centre display pages.
      nowPlaying: function () {
        if (!/[?&]media/.test(location.search)) return "";
        var t = (Date.now() - t0) % 243000;
        return JSON.stringify({ title: "Midnight City", artist: "M83", app: "Spotify", playing: !demoPaused, pos: 98000 + (/[?&]still/.test(location.search) ? 0 : t), dur: 243000, art: "demo" });
      },
      mediaArt: function () { return DEMO_ART; },
      navInfo: function () {
        if (!/[?&]nav/.test(location.search)) return "";
        var m = /[?&]still/.test(location.search) ? 300 : Math.max(0, 900 - Math.floor((Date.now() - t0) / 1000) * 25);
        return JSON.stringify({ app: "Google Maps", dist: m >= 1000 ? (m / 1000).toFixed(1) + " km" : m + " m", meters: m, instruction: "Turn right onto London Road", eta: "18:42", remain: "12 min · 8.2 km", turn: "right" });
      },
      mediaControl: function (c) { if (c === "toggle") demoPaused = !demoPaused; },
      mediaSources: function () {
        return JSON.stringify({ allowed: true, players: [{ app: "Spotify", pkg: "com.spotify.music", title: "Midnight City", artist: "M83", state: "playing" }],
          notifications: [{ app: "Google Maps", pkg: "com.google.android.apps.maps", category: "navigation", title: "300 m", text: "Turn right onto London Road", nav: true }],
          connected: true, navLog: ["18:30:12 com.google.android.apps.maps navigation ongoing | 300 m | Turn right onto London Road | 12 min · 8.2 km -> 300 m · right · Turn right onto London Road"] });
      },
      bmHistory: function (range) {
        var n = range === "week" ? 28 : range === "month" ? 30 : 48, span = range === "week" ? 7 * 86400 : range === "month" ? 30 * 86400 : 86400, now = Math.floor(Date.now() / 1000), b = [];
        for (var i = 0; i < n; i++) { var drive = (i * 7) % 11 < 2, base = drive ? 14.2 : 12.7 - (i % 5) * 0.04; b.push({ at: now - span + i * span / n, min: +(base - (drive ? 0.3 : 0.05)).toFixed(2), max: +(base + 0.05).toFixed(2), avg: +base.toFixed(2), starts: drive && (i * 7) % 11 === 0 ? 1 : 0 }); }
        return JSON.stringify({ range: range, buckets: b });
      },
      bmChargeVerdict: function (a, l, r) { var t = r < 13.5 ? ["low", "Under 13.5 V at revs: the alternator or its belt isn't keeping up"] : l < 13.0 ? ["weak", "Drops under 13.0 V with loads on"] : ["good", "Charging is normal"]; return JSON.stringify({ verdict: t[0], text: t[1] }); },
      crankVerdict: function (m) { return m >= 10.5 ? "good" : m >= 9.6 ? "fair" : "weak"; },
      trips: function () {
        var now = Date.now(), pts = [];
        for (var i = 0; i < 120; i++) { var a = i / 119 * Math.PI * 1.3; pts.push([now - 3600e3 + i * 20e3, 48.77 + Math.sin(a) * 0.03 + i * 0.0002, 11.42 + Math.cos(a) * 0.05]); }
        var p = pts[pts.length - 1];
        return JSON.stringify({ parked: [now - 2 * 3600e3, p[1], p[2]], moving: false, trips: [
          { start: now - 2.7 * 3600e3, end: now - 2 * 3600e3, km: 23.4, maxKmh: 112, pts: pts, parked: [now - 2 * 3600e3, p[1], p[2]] },
          { start: now - 26 * 3600e3, end: now - 25.5 * 3600e3, km: 8.1, maxKmh: 64, pts: pts.slice(0, 40), parked: null }] });
      },
      openMap: function () {},
      hasDragyApp: function () { return true; }, openDragy: function () { return false; },
      dragyCheck: function () { setTimeout(function () { window.dragyResult(JSON.stringify({ found: true, name: "DRGUS-DEMO", lines: 180, fix: false, sats: 0, sample: "@,,,,,0,00,99.99,", note: "It sends lines but has no satellite fix yet. Try outside with a clear sky" })); }, 1500); },
      updState: function () { return JSON.stringify(demoUpd); },
      updCheck: function () { demoUpd.status = "checking"; setTimeout(function () { demoUpd.status = "available"; demoUpd.latest = "0.1.22"; demoUpd.checkedAt = Date.now(); }, 800); },
      updDownload: function () { demoUpd.status = "downloading"; demoUpd.progress = 0; var iv = setInterval(function () { demoUpd.progress += 20; if (demoUpd.progress >= 100) { clearInterval(iv); demoUpd.status = "ready"; } }, 300); },
      logState: function () { return JSON.stringify(demoLog); },
      logSyncNow: function () { demoLog.running = true; demoLog.msg = "sending"; setTimeout(function () { demoLog.running = false; demoLog.pending = 0; demoLog.last = Date.now(); demoLog.msg = "sent 3"; }, 1500); },
      logForget: function () { demoLog.paired = null; },
      trackerScreen: function () {
        var n = Date.now();
        return JSON.stringify({ on: settings.trackCar === "1", waiting: 0, last: n - 40000, msg: "all sent", paired: true,
          events: [{ t: n - 3600000, e: "parked", x: {} }, { t: n - 5400000, e: "ignition_on", x: {} }, { t: n - 86400000, e: "gps_lost", x: {} }],
          sms: [{ t: n - 7200000, m: "answered WHERE to …123" }],
          others: { at: n - 30000, list: [{ device: "t1000", source: "lorawan", ts: new Date(n - 1500000).toISOString(), lat: 48.8020, lon: 11.4130, extra: { battery: 76 } }] } });
      },
      trackState: function () { return JSON.stringify({ on: settings.trackCar === "1", waiting: 0, last: Date.now() - 40000, msg: "all sent" }); },
      smsState: function () { return JSON.stringify({ on: settings.smsEnabled === "1", phone: true, allowed: false, pin: !!demoSmsPin, numbers: (settings.smsNumbers || "").split(/[,;\n]+/).filter(function (n) { return n.replace(/\D/g, "").length >= 6; }).length, msg: "" }); },
      setSmsPin: function (pin) { if (!/^\d{4,}$/.test(pin)) return "The PIN is 4 or more digits"; demoSmsPin = true; return ""; },
      logPair: function (s, code, dev) { setTimeout(function () { if (code === "123456") { demoLog.paired = dev || "S1 Dash"; demoLog.server = s; demoLog.msg = "paired"; } window.logPairResult(code === "123456" ? "" : "Wrong or expired code: make a new one"); }, 600); },
      logPickFolder: function () { demoLog.folder = "Documents/simostools"; setTimeout(function () { window.logSyncChanged(); }, 300); },
      logFolderReset: function () { demoLog.folder = "Documents/S1Dash/logs"; },
      logPickSimos: function () { demoLog.simos = "Documents/simostools"; setTimeout(function () { window.logSyncChanged(); }, 300); },
      updInstall: function () { return "This is the browser demo: nothing to install"; },
      updReleases: function () { setTimeout(function () { window.updReleasesResult(JSON.stringify({ current: "0.1.22", list: [
        { version: "0.1.23", date: "2026-12-09", newer: true, installed: false, notes: "• Settings in pages that fit the screen; Dragy in Chrono" },
        { version: "0.1.22", date: "2026-12-09", newer: false, installed: true, notes: "• Updates inside the app, from the GitHub releases" },
        { version: "0.1.21", date: "2026-12-09", newer: false, installed: false, notes: "• BM6 parity: battery type, history, start verdicts, charging test, trips and parking" }] })); }, 500); },
      updPick: function (v) { demoUpd.latest = v; B.updDownload(); return ""; },
      bmInfo: function () {
        var now = Math.floor(Date.now() / 1000), park = [], crank = [];
        for (var i = 0; i < 160; i++) park.push(+(12.74 - 0.26 * Math.pow(i / 159, 0.6) + (i % 7 === 0 ? -0.01 : 0)).toFixed(2));
        for (var j = 0; j < 120; j++) crank.push(+(j < 4 ? 12.32 : j < 30 ? 10.8 + 0.25 * Math.abs(Math.sin(j * 1.3)) : Math.min(14.1, 11.2 + (j - 30) * 0.06)).toFixed(2));
        return JSON.stringify({ rest: { from: now - 33600 - 9 * 3600, to: now - 33600 + 600, volts: 12.48, min: 12.48, ongoing: false, curve: park },
          crank: { at: now - 33000, min: 10.75, curve: crank }, cranks: [{ at: now - 3 * 86400, min: 10.9 }, { at: now - 86400, min: 10.82 }, { at: now - 33000, min: 10.75 }],
          lastRead: now - 32900, records: 5212 });
      },
      chrono: function () {
        var now = Date.now(), lapT = (now - t0) % 92000 + 31000;
        return JSON.stringify({ gps: { ok: true, src: "this device", acc: 3, hz: 10, status: "fix ±3 m" }, link: "",
          lap: { line: true, running: true, elapsed: lapT, last: 94310, best: 92870, delta: /[?&]still/.test(location.search) ? -420 : Math.round(Math.sin(now / 4000) * 900),
            laps: [{ n: 4, ms: 94310 }, { n: 3, ms: 92870 }, { n: 2, ms: 95120 }, { n: 1, ms: 98640 }] },
          perf: { armed: true, running: false, results: [{ name: "0-100 km/h", ms: 5320, extra: "" }, { name: "0-60 mph", ms: 5010, extra: "" },
            { name: "1/4 mile", ms: 13740, extra: "168 km/h" }, { name: "100-200 km/h", ms: 17920, extra: "" }, { name: "100-0 km/h", ms: 2940, extra: "34.6 m" }] } });
      },
      chronoCmd: function () { return ""; },
      ohBackups: function () { return JSON.stringify({ server: !!settings.backupServer, list: demoBackups }); },
      ohBackupsRefresh: function () {}, ohKeepConfig: function () { demoCfg = ""; },
      ohBackupNow: function () { demoMsg = "Backed up. Copy in Downloads/openhaldex-2026-11-27T10-00-00Z.json"; },
      ohRestore: function () { demoRestore = "Restored ✓"; demoCfg = ""; },
      ecuDtcs: function () { return JSON.stringify({ state: "done", dtcs: [{ code: "P3019-00", active: false, confirmed: true }, { code: "U0155-00", active: false, confirmed: true }] }); },
      ecuDtcRead: function () {}, ecuDtcClear: function () {},
      faultState: function () { return JSON.stringify(demoFaults()); },
      faultScan: function () { demoFault.busy = "scan"; setTimeout(function () { demoFault.busy = ""; demoFault.at = Date.now(); }, 2500); return true; },
      faultProbe: function () { demoFault.busy = "probe"; setTimeout(function () { demoFault.busy = ""; }, 2500); return true; },
      faultClear: function (w) { demoFault.cleared[w] = true; return true; },
      mapSlotRetry: function () { return true; },
      // made-up identification (no real VIN in the public repo)
      ecuInfo: function () { return JSON.stringify({ at: Date.now() - 60000, busy: false, rows: [{ key: "part", label: "Part number", value: "8X0906259" }, { key: "sw", label: "Software version", value: "0003" },
        { key: "hw", label: "Hardware number", value: "06K907425B" }, { key: "engine", label: "Engine code", value: "CWZA" }, { key: "asam", label: "ASAM / ODX file", value: "EV_ECM20TFS0208X0906259" }, { key: "vin", label: "VIN", value: "WAUZZZ8X0XX000000" }],
        flashes: [{ date: "2026-12-14", cal: "V02C", asw: "3F", check: "A1", hsl: true }, { date: "2026-12-09", cal: "V01A", asw: "3F", check: "77", hsl: true }, { date: "2026-11-13", cal: "SC8H", asw: "C4", check: "0E", hsl: false }] }); },
      ecuInfoRead: function () { return true; },
      faultExport: function () { return "Downloads/S1Dash-faults-demo.txt and Downloads/S1Dash-faults-demo.csv"; },
      // Connections demo: ?lk=home (docked, no helper), ?lk=lost, ?lk=notoken; plain = in the car.
      links: function () {
        var m = (/[?&]lk=(\w+)/.exec(location.search) || [])[1] || "", home = m === "home", d = demoLk;
        ["wifi", "bluetooth", "hotspot"].forEach(function (k) { if (d.ask[k] && Date.now() > d.ask[k].t) { d[k] = d.ask[k].on; delete d.ask[k]; } });
        function st(k, dflt) { return d[k] === undefined ? dflt : d[k]; }
        function one(k, dflt, o) { o.state = st(k, dflt) ? "on" : "off"; o.pending = d.ask[k] ? (d.ask[k].on ? "on" : "off") : ""; o.note = ""; return o; }
        var rel = { token: m !== "notoken" || d.token, busy: false, error: "", pending: d.op && Date.now() < d.opT ? d.op : "", host: "192.168.43.20" };
        if (m === "lost") rel.error = "not found";
        else if (rel.token) { rel.auto = d.auto !== false; rel.where = home ? "home" : "car"; rel.uplink = home ? "HomeNet" : "CarSpot"; rel.signal = -54; rel.internet = true; rel.ap = "CarWiFi"; rel.clients = 2; rel.ageS = 1; }
        return JSON.stringify({ helper: !home, wifi: one("wifi", home, { ssid: "HomeNet", signal: -51 }), bluetooth: one("bluetooth", true, { devices: home ? [] : ["Phone", "BLE_TO_ISOTP20"], uses: home ? [] : ["the ECU dongle is connected"] }), hotspot: one("hotspot", !home, {}), relay: rel });
      },
      linkSet: function (k, on) { demoLk.ask[k] = { on: on, t: Date.now() + 1500 }; }, linkAndroid: function () {}, relayRefresh: function () {},
      relayOp: function (o) { demoLk.op = o; demoLk.opT = Date.now() + 4000; if (o === "car") demoLk.auto = false; if (o === "auto" || o === "reboot") demoLk.auto = true; },
      relayToken: function (t) { if (!/^[\w.~+\/=-]{32,128}$/.test(t.trim())) return false; demoLk.token = true; return true; },
      logStart: function () { logging = true; logAt = Date.now(); }, logStop: function () { logging = false; },
      logInfo: function () { return JSON.stringify({ active: logging, auto: !logging && autoRec, why: "WOT", sessions: 12, dir: "/sdcard/Android/data/com.louij2.s1dash/files/logs", file: "" }); },
      pairedDevices: function () { return JSON.stringify([{ name: "OBDII", mac: "00:1D:A5:68:98:8A" }, { name: "BLE_TO_ISOTP20", mac: "24:0A:C4:11:22:33" }]); },
      openSimosTools: function () { return false; }, reconnect: function () {},
      launchableApps: function (all) {
        var l = [{ pkg: "com.zjinnova.zlink", name: "ZLink", carplay: true }, { pkg: "com.app.simostools", name: "Simos Tools", carplay: false }, { pkg: "com.spotify.music", name: "Spotify", carplay: false }];
        if (all) l.unshift({ pkg: "com.carlinkit.carplay", name: "CarPlay", carplay: true, system: true });
        return JSON.stringify(l);
      },
      openApp: function () { return true; },
      // The demo is a fully set-up device; ?perms pretends two permissions are missing, to try the prompt.
      permState: function () { var miss = /[?&]perms/.test(location.search); return JSON.stringify({ overlay: !miss, notif: true, battery: !miss }); },
      askPerm: function () {}, overlayAllowed: function () { return /[?&]overlay/.test(location.search); }, askOverlay: function () {},
      adbHomeState: function () { return JSON.stringify({ granted: !/[?&]nogrant/.test(location.search), bgLocation: !/[?&]nogrant/.test(location.search), ssid: "HomeNet", homes: demoAdbHomes, status: settings.adbHome === "1" ? (demoAdbHomes.length ? "on: HomeNet" : "no home Wi-Fi set") : "off", adbWifi: settings.adbHome === "1" && demoAdbHomes.length > 0, pkg: "com.louij2.s1dash" }); },
      adbHomeUseThis: function () { demoAdbHomes = ["HomeNet"]; return "HomeNet"; },
      adbHomeClear: function () { demoAdbHomes = []; },
      cfgExport: function () { setTimeout(function () { window.cfgDone("Saved: s1dash-settings-demo.json"); }, 300); },
      cfgImport: function () { setTimeout(function () { window.cfgPreview(/[?&]badcfg/.test(location.search) ? { error: "not an S1 Dash settings file" } : { count: 64, changed: 3, skipped: 1, from: "2026-12-11T08:10:00+00:00", version: "0.1.41" }); }, 300); },
      cfgApply: function () { return 64; },
      alertHistory: function () { return JSON.stringify(demoAlerts.slice().reverse()); },
      alertDismiss: function (n) { demoAlerts.forEach(function (x) { if (x.n === n) x.dismissedAt = Date.now(); }); },
      alertShowAgain: function (n) { demoAlerts.forEach(function (x) { if (x.n === n && !x.resolvedAt) x.dismissedAt = 0; }); },
      alertClearHistory: function () { demoAlerts = demoAlerts.filter(function (x) { return !x.resolvedAt; }); },
      alertTestChime: function () {},
      connLog: function () { return "21 Nov 10:00:01  sources started\n21 Nov 10:00:02  OpenHaldex: connected\n21 Nov 10:00:03  ECU: connected (SimosTools dongle)\n21 Nov 10:04:12  ECU: BLE link dropped (status 8: link timeout, the radio lost the dongle), asking again"; },
      calState: function () {
        var o = { state: cal.state, message: "", slots: cal.slots };
        if (cal.state) { o.slot = cal.slot; o.name = cal.slots[cal.slot].name; }
        if (cal.state === "check") { o.canFlash = !/[?&]flashblock/.test(location.search); o.checks = [
          { label: "ECU connection", state: "pass", detail: "Connected" }, { label: "Engine off", state: o.canFlash ? "pass" : "fail", detail: o.canFlash ? "Stopped" : "Engine is running" },
          { label: "Parked", state: "pass", detail: "Not moving" }, { label: "Battery", state: "warn", detail: "12.4 V. A charger is safer" },
          { label: "Software number", state: "pass", detail: "8X0906259 B" }, { label: "Fault codes saved", state: "pass", detail: "SimosTools clears them while flashing" }]; }
        if (cal.state === "handoff") o.file = "S1Dash-slot1-" + o.name + ".bin";
        if (cal.state === "verify") o.checks = [
          { label: "ECU answers", state: "pass", detail: "Connected" }, { label: "Software number", state: "pass", detail: "8X0906259 B" },
          { label: "Flash recorded", state: "pass", detail: "New record on the ECU" }, { label: "Fault codes", state: "warn", detail: "New: U0155-00" },
          { label: "Idle", state: "wait", detail: "Watching: 6 of 15 s, don't touch the pedal" }];
        return JSON.stringify(o);
      },
      calPick: function (n) { cal.slots[n] = { slot: n, name: "new-file-" + (n + 1), box: "8X0906259 B", sha: "9f3a10c2" }; },
      calClear: function (n) { cal.slots[n] = { slot: n }; },
      calPrepare: function (n) { cal.slot = n; cal.state = "check"; },
      calStart: function () { cal.state = "handoff"; return ""; },
      calReopen: function () {}, calFinished: function () { cal.state = "verify"; }, calCancel: function () { cal.state = ""; },
      calFinalise: function () { cal.slots[cal.slot].last = "2026-11-06 18:20"; cal.state = ""; }
    };
  }

  function $(id) { return document.getElementById(id); }
  function num(x, d) { return x === undefined || x === null ? "--" : x.toFixed(d); }
  function pad2(n) { return n < 10 ? "0" + n : "" + n; }
  function esc(s) { return String(s).replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;"); }
  var settings = JSON.parse(B.settings());
  var snap = { v: {}, s: {}, peak: 0 };
  var MODES = ["Stock", "FWD", "50 : 50", "60 : 40", "75 : 25", "Expert"];

  // ---------- stage scaling: the largest size at which 800 x 480 logical px fits, then fill what's left ----------
  var W = 800, H = 480;
  function layout() {
    var sw = window.innerWidth, sh = window.innerHeight;
    if (!sw || !sh) return; // a WebView can report nothing until it's laid out; resize comes after
    var scale = Math.min(sw / 800, sh / 480) * (parseInt(settings.uiScale, 10) || 100) / 100;
    W = Math.floor(sw / scale); H = Math.floor(sh / scale);
    var st = $("stage");
    st.style.width = W + "px"; st.style.height = H + "px";
    st.style.transform = "scale(" + scale + ")";
    // Chrono: side by side, or on tall screens (a phone upright) a bigger circle above the numbers.
    var sp = $("sp"), tall = H >= 1000;
    sp.className = "sp" + (tall ? " tall" : "");
    sp.style.left = Math.max(0, Math.round((W - 800) / 2)) + "px";
    sp.style.top = (tall ? 70 : 64 + Math.max(0, Math.round((H - 480) / 2))) + "px";
    $("gsvg").setAttribute("width", tall ? 600 : 360);
    $("gsvg").setAttribute("height", tall ? 600 : 360);
    var cl = $("cluster"), stats = $("perf-stats");
    stats.className = "stats";
    cl.style.top = (58 + Math.max(0, Math.round((H - 480) / 2))) + "px";
    if (W >= 1100) {
      cl.style.left = "0px";
      stats.className = "stats on";
      stats.style.cssText = "left:820px;right:28px;top:76px;bottom:54px;overflow-y:auto";
      if ($("perf-tiles").children.length !== PERF_KEYS.length) buildTiles("perf-tiles", PERF_KEYS);
      fitTiles("perf-tiles", W - 848, H - 130);
    } else if (H >= 700) {
      // Portrait or tall screens: the whole engine data set under the cluster.
      cl.style.left = Math.round((W - 800) / 2) + "px";
      cl.style.top = "58px";
      stats.className = "stats on";
      stats.style.cssText = "left:28px;right:28px;top:450px;bottom:54px;overflow-y:auto";
      if ($("perf-tiles").children.length !== ENGINE_KEYS.length) buildTiles("perf-tiles", ENGINE_KEYS);
      fitTiles("perf-tiles", W - 56, H - 504);
    } else {
      cl.style.left = Math.round((W - 800) / 2) + "px";
    }
    if (current) pushFocus();
    fitPages($(current));
  }
  // Enough columns that all the tiles fit, unless they'd get too narrow to read.
  function fitTiles(id, w, h) {
    var n = $(id).children.length, cols = 2;
    while (Math.ceil(n / cols) * TILE_H > h && w / (cols + 1) >= TILE_MIN_W) cols++;
    setTileWidth(id, (100 / cols).toFixed(2) + "%");
  }
  function setTileWidth(id, w) {
    var t = $(id).children;
    for (var i = 0; i < t.length; i++) t[i].style.width = w;
    $(id).setAttribute("data-w", w);
  }

  // ---------- dial themes ----------
  var THEMES = {
    s1: { faces: [["#d3d5d7", "#8c8f93"], ["#d3d5d7", "#8c8f93"]], band: "#7e8185", metal: true,
      tick: "#fbfbfb", num: "#eceded", numStroke: "#55585c", sub: "#e4e5e6", needle: "#fafafa", needleEdge: "#55585c",
      red: "#e1182e", badge: "s1" },
    quattro: { faces: [["#cf2a33", "#5c0a0f"], ["#2b2c2e", "#060606"]], band: null,
      tick: "#f5f5f5", num: "#f5f5f5", numStroke: "none", sub: "#e8e8e8", needle: "#f5f5f5", needleEdge: "#888",
      red: "#ff2a3c", badge: "quattro" },
    mmi: { faces: [["#1c1e21", "#050505"], ["#1c1e21", "#050505"]], band: null,
      tick: "#f2f2f2", num: "#b8bcc0", numStroke: "none", sub: "#9a9ea3", needle: "#ff3b52", needleEdge: "#ff3b52",
      red: "#d1102a", badge: null }
  };
  var theme = THEMES.s1;

  var C = 150;
  function pt(deg, r, cx, cy) {
    if (cx === undefined) { cx = C; cy = C; }
    return [cx + r * Math.cos(deg * Math.PI / 180), cy + r * Math.sin(deg * Math.PI / 180)];
  }
  function arc(a0, a1, r, cx, cy) {
    var p0 = pt(a0, r, cx, cy), p1 = pt(a1, r, cx, cy);
    return "M" + p0[0] + " " + p0[1] + " A" + r + " " + r + " 0 " + (a1 - a0 > 180 ? 1 : 0) + " 1 " + p1[0] + " " + p1[1];
  }
  var FONT = 'font-family="Barlow, sans-serif" font-style="italic"';

  // Needle and boss drawn pointing at 0 degrees; the group is rotated live.
  function needleGroup(cls, len, tail, w, cx, cy, capR) {
    var g = '<g class="' + cls + '" transform="rotate(0 ' + cx + ' ' + cy + ')">' +
      '<polygon points="' + (cx - tail) + ',' + (cy - w) + ' ' + (cx + len) + ',' + (cy - 0.9) + ' ' + (cx + len) + ',' + (cy + 0.9) + ' ' + (cx - tail) + ',' + (cy + w) + '" fill="' + theme.needle + '" stroke="' + theme.needleEdge + '" stroke-width=".6"/>' +
      '<circle cx="' + cx + '" cy="' + cy + '" r="' + (capR + 2) + '" fill="#9a9da1"/>' +
      '<circle cx="' + cx + '" cy="' + cy + '" r="' + capR + '" fill="url(#boss)"/>' +
      '<line x1="' + (cx - capR * 0.55) + '" y1="' + cy + '" x2="' + (cx + capR * 0.55) + '" y2="' + cy + '" stroke="#55585c" stroke-width="' + capR * 0.35 + '" stroke-linecap="round"/></g>';
    return g;
  }

  var badgeN = 0;   // each badge its own gradient id: a shared one would vanish while its first copy is hidden
  function s1Badge(x, y, k) {
    var gid = "s1chrome" + (++badgeN);
    var S = "M37 3.3 H8.4 Q3.3 3.3 3.3 6.8 Q3.3 10.25 8.4 10.25 H28.6 Q33.7 10.25 33.7 13.7 Q33.7 17.2 28.6 17.2 H0";
    return '<g transform="translate(' + x + ',' + y + ') scale(' + k + ') skewX(-17)">' +
      '<rect x="0" y="0" width="36" height="34" fill="#e1182e" stroke="#fdfdfd" stroke-width="1.4"/>' +
      '<defs><linearGradient id="' + gid + '" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#ffffff"/><stop offset=".48" stop-color="#e9ebee"/>' +
        '<stop offset=".52" stop-color="#b9bdc2"/><stop offset="1" stop-color="#dfe2e5"/></linearGradient></defs>' +
      '<g transform="translate(23,8.5)"><path d="' + S + '" fill="none" stroke="#0b0b0c" stroke-width="9.6" stroke-linejoin="round"/>' +
      '<path d="' + S + '" fill="none" stroke="url(#' + gid + ')" stroke-width="6.2"/></g>' +
      '<polygon transform="translate(66,8.5)" points="0,5.4 8.6,0 14,0 14,20.5 8.4,20.5 8.4,7.4 1.6,11" fill="url(#' + gid + ')" stroke="#0b0b0c" stroke-width="3.2" stroke-linejoin="round" paint-order="stroke"/></g>';
  }

  function metalSheen(id) {
    var w = "";
    for (var i = 0; i < 8; i++) {
      var a0 = i * 45 - 70, a1 = a0 + 45, p0 = pt(a0, 160), p1 = pt(a1, 160), light = i % 2 === 0;
      w += '<path d="M' + C + ' ' + C + ' L' + p0[0] + ' ' + p0[1] + ' A160 160 0 0 1 ' + p1[0] + ' ' + p1[1] + ' Z" fill="' + (light ? "#fff" : "#000") + '" opacity="' + (light ? 0.10 : 0.06) + '"/>';
    }
    return '<defs><filter id="grain' + id + '" x="0" y="0" width="100%" height="100%">' +
      '<feTurbulence type="fractalNoise" baseFrequency="0.9 0.02" numOctaves="2" seed="3"/>' +
      '<feColorMatrix values="0 0 0 0 1  0 0 0 0 1  0 0 0 0 1  0 0 0 .09 0"/></filter>' +
      '<filter id="soft' + id + '" x="-20%" y="-20%" width="140%" height="140%"><feGaussianBlur stdDeviation="9"/></filter>' +
      '<clipPath id="faceclip' + id + '"><circle cx="' + C + '" cy="' + C + '" r="139"/></clipPath></defs>' +
      '<g clip-path="url(#faceclip' + id + ')"><g filter="url(#soft' + id + ')">' + w + '</g>' +
      '<rect x="0" y="0" width="300" height="300" filter="url(#grain' + id + ')" opacity=".8"/></g>';
  }

  // Seating the dial's numbers: how wide a number is (Barlow 600 italic, in em), and the furthest out it can sit
  // with every corner inside lim, so wide ones ("-100", "160") move in a little instead of touching a tick or the red arc.
  function numW(txt, size) {
    var w = 0;
    for (var i = 0; i < txt.length; i++) w += { "-": 0.4, ".": 0.27, "1": 0.36 }[txt.charAt(i)] || 0.56;
    return w * size;
  }
  function corner(a, r, w, h) {
    var x = Math.abs(r * Math.cos(a * Math.PI / 180)) + w / 2, y = Math.abs(r * Math.sin(a * Math.PI / 180)) + h / 2;
    return Math.sqrt(x * x + y * y);
  }
  function seat(a, w, h, rMax, lim) { var r = rMax; while (r > 10 && corner(a, r, w, h) > lim) r -= 0.5; return r; }
  /** Distance from a point to a box centred at b (0 = inside it). */
  function clear(b, w, h, x, y) {
    var dx = Math.max(0, Math.abs(b[0] - x) - w / 2), dy = Math.max(0, Math.abs(b[1] - y) - h / 2);
    return Math.sqrt(dx * dx + dy * dy);
  }
  var CAP_H = 0.72;   // a digit's height, in em

  var START = 140, SWEEP = 260, SST = 200, SSW = 140, SX = C, SY = 222, SR = 44;
  var dials = {};

  // One cluster dial plus its sub-dial. Returns angle mappers for the live update.
  function buildDial(id, side, main, sub, unit, subIcon, marker) {
    var t = theme, face = t.faces[side];
    function ang(v, o, st, sw) {
      o = o || main; st = st === undefined ? START : st; sw = sw === undefined ? SWEEP : sw;
      return st + sw * (Math.min(Math.max(v, o.min), o.max) - o.min) / (o.max - o.min);
    }
    function sang(v) { return ang(v, sub, SST, SSW); }
    var g = '<svg viewBox="0 0 300 300" xmlns="http://www.w3.org/2000/svg"><defs>' +
      '<radialGradient id="face' + id + '" cx="45%" cy="38%" r="70%"><stop offset="0" stop-color="' + face[0] + '"/><stop offset="1" stop-color="' + face[1] + '"/></radialGradient>' +
      '<linearGradient id="bezel' + id + '" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#f7f7f7"/><stop offset=".45" stop-color="#8e9195"/><stop offset=".55" stop-color="#5d6064"/><stop offset="1" stop-color="#e6e7e8"/></linearGradient>' +
      '<radialGradient id="boss" cx="40%" cy="35%" r="70%"><stop offset="0" stop-color="#4a4d51"/><stop offset="1" stop-color="#0d0e0f"/></radialGradient></defs>' +
      '<circle cx="' + C + '" cy="' + C + '" r="147" fill="#0b0b0c"/>' +
      '<circle cx="' + C + '" cy="' + C + '" r="143" fill="none" stroke="url(#bezel' + id + ')" stroke-width="6"/>' +
      '<circle cx="' + C + '" cy="' + C + '" r="139" fill="url(#face' + id + ')"/>';
    if (t.metal) g += metalSheen(id);
    if (t.band) g += '<circle cx="' + C + '" cy="' + C + '" r="129" fill="none" stroke="' + t.band + '" stroke-width="20" opacity=".55"/>';
    var steps = Math.round((main.max - main.min) / main.minor), nums = [], i;
    var hotA = main.hot !== undefined ? ang(main.hot) : 999, markA = marker !== undefined ? ang(marker) : 999;
    for (i = 0; i <= steps; i++) {
      var v = main.min + i * main.minor, k = (v - main.min) / main.step, major = Math.abs(k - Math.round(k)) < 1e-6;
      var hot = main.hot !== undefined && v >= main.hot - 1e-9, a = ang(v);
      var p0 = pt(a, major ? 120 : 129), p1 = pt(a, 138);
      g += '<line x1="' + p0[0] + '" y1="' + p0[1] + '" x2="' + p1[0] + '" y2="' + p1[1] + '" stroke="' + (hot ? t.red : t.tick) + '" stroke-width="' + (major ? 3.2 : 1.6) + '"/>';
      if (major) {
        nums.push({ a: a, hot: hot, txt: String(main.labels ? main.labels(v) : +(v / (main.div || 1)).toFixed(main.dec || 0)) });
      }
    }
    // One size for the whole dial: 28, or smaller when a wide number would reach the small dial.
    var size = 28, fits = false;
    while (true) {
      fits = nums.every(function (n) {
        var w = numW(n.txt, size), h = CAP_H * size, span = w / 2 / 95 * 180 / Math.PI + 2;
        var lim = Math.abs(n.a - markA) < span + 2.4 ? 102 : n.a + span > hotA ? 112.5 : 117.5;
        n.p = pt(n.a, seat(n.a, w, h, 101, lim));
        return clear(n.p, w, h, SX, SY) > SR + 1.5;
      });
      if (fits || size <= 20) break;
      size -= 1;
    }
    nums.forEach(function (n) {
      g += '<text x="' + n.p[0] + '" y="' + (n.p[1] + CAP_H * size / 2) + '" fill="' + (n.hot ? t.red : t.num) + '" stroke="' + t.numStroke + '" stroke-width=".6" font-size="' + size + '" font-weight="600" text-anchor="middle" ' + FONT + '>' + n.txt + '</text>';
    });
    if (main.hot !== undefined) g += '<path d="' + arc(ang(main.hot), ang(main.max), 117) + '" fill="none" stroke="' + t.red + '" stroke-width="4"/>';
    if (marker !== undefined) {
      // Expected peak: a small red marker just inside the ticks, like the cluster's limit marks.
      var ma = ang(marker), m0 = pt(ma, 104), m1 = pt(ma - 2.4, 115), m2 = pt(ma + 2.4, 115);
      g += '<polygon points="' + m0[0] + ',' + m0[1] + ' ' + m1[0] + ',' + m1[1] + ' ' + m2[0] + ',' + m2[1] + '" fill="' + t.red + '"/>';
    }
    if (t.badge === "s1" && side === 0) g += s1Badge(126, 90, 0.68);
    if (t.badge === "quattro" && side === 0) g += '<text x="' + C + '" y="98" fill="#f5f5f5" font-size="19" font-weight="600" text-anchor="middle" letter-spacing="1" ' + FONT + '>quattro</text>';
    // The caption follows the rim, so a long one ("boost · bar over atm") stays on its band.
    g += '<defs><path id="rim' + id + '" d="M' + (C - 133) + ' ' + C + ' A133 133 0 0 0 ' + (C + 133) + ' ' + C + '"/></defs>' +
      '<text fill="' + t.num + '" font-size="12" text-anchor="middle" ' + FONT + '><textPath href="#rim' + id + '" startOffset="50%">' + unit + '</textPath></text>';
    // sub-dial
    g += '<circle cx="' + SX + '" cy="' + SY + '" r="' + SR + '" fill="none" stroke="' + t.sub + '" stroke-width="1" opacity=".6"/>';
    // Its numbers sit between the boss and the ticks: one size for all three, smaller when one is wide.
    var sdiv = sub.div || 1, stxt = sub.marks.map(function (mv) { return String(+(mv / sdiv).toFixed(2)); }), ssize = 14, seats;
    while (true) {
      seats = sub.marks.map(function (mv, k) { return pt(sang(mv), seat(sang(mv), numW(stxt[k], ssize), CAP_H * ssize, SR - 19, SR - 10.5), 0, 0); });
      if (ssize <= 10 || seats.every(function (p, k) { return clear(p, numW(stxt[k], ssize), CAP_H * ssize, 0, 0) >= 12; })) break;
      ssize -= 0.5;
    }
    sub.marks.forEach(function (mv, k) {
      var shot = sub.hot !== undefined && mv >= sub.hot, sa = sang(mv);
      var q0 = pt(sa, SR - 8, SX, SY), q1 = pt(sa, SR - 1, SX, SY), qn = [SX + seats[k][0], SY + seats[k][1]];
      g += '<line x1="' + q0[0] + '" y1="' + q0[1] + '" x2="' + q1[0] + '" y2="' + q1[1] + '" stroke="' + (shot ? t.red : t.tick) + '" stroke-width="2.4"/>' +
        '<text x="' + qn[0] + '" y="' + (qn[1] + CAP_H * ssize / 2) + '" fill="' + (shot ? t.red : t.num) + '" font-size="' + ssize + '" font-weight="600" text-anchor="middle" ' + FONT + '>' + stxt[k] + '</text>';
    });
    g += '<text x="' + SX + '" y="' + (SY + 28) + '" fill="' + t.sub + '" font-size="' + Math.min(11, 54 / (0.46 * subIcon.length)).toFixed(1) + '" text-anchor="middle" ' + FONT + '>' + subIcon + '</text>';
    g += needleGroup("ns", SR - 4, 8, 2, SX, SY, 9);
    // peak-hold mark (main dial only)
    g += '<g class="pk" transform="rotate(0 ' + C + ' ' + C + ')" opacity="0"><line x1="' + (C + 108) + '" y1="' + C + '" x2="' + (C + 138) + '" y2="' + C + '" stroke="' + t.red + '" stroke-width="2.5"/></g>';
    g += needleGroup("nm", 132, 26, 3.4, C, C, 21);
    g += '</svg>';
    var el = $(id);
    el.innerHTML = g;
    return { main: main, sub: sub, ang: function (v) { return ang(v); }, sang: sang,
      nm: el.querySelector(".nm"), ns: el.querySelector(".ns"), pk: el.querySelector(".pk"), cur: { m: null, s: null } };
  }

  // ---------- units: values arrive metric (bar, kPa, °C, km/h, Nm, kW); shown in the units chosen in Settings ----------
  function unitOf(kind) {
    var d = { pressure: "bar", tyre: "psi", temp: "C", speed: "kmh", torque: "Nm", power: "PS" }[kind];
    return settings["unit" + kind.charAt(0).toUpperCase() + kind.slice(1)] || d;
  }
  /** [value, label, decimals] for x given in the metric unit src ("bar", "kPa", "°C", "km/h", "Nm"); dec = metric decimals. */
  function conv(src, x, dec) {
    // Tyre pressures: kPa above the atmosphere (a gauge's reading), in their own unit (psi by default, the UK norm; boost stays bar).
    if (src === "kPag") {
      var tu = unitOf("tyre"), no = x === undefined || x === null;
      if (tu === "psi") return [no ? x : x * 0.145038, "psi", Math.max(dec - 1, 0)];
      if (tu === "kPa") return [x, "kPa", Math.max(dec - 2, 0)];
      return [no ? x : x / 100, "bar", dec];
    }
    var p = unitOf("pressure");
    if (src === "bar" || src === "kPa") {
      var bar = src === "kPa" ? (x === undefined ? x : x / 100) : x;
      var isAbs = src === "kPa"; // kPa values are absolute pressures (MAP and friends); keep their sense
      if (p === "psi") return [bar === undefined ? bar : bar * 14.5038, "psi", src === "kPa" ? 1 : Math.max(dec - 1, 0)];
      if (p === "kPa") return [bar === undefined ? bar : bar * 100, "kPa", src === "kPa" ? dec : Math.max(dec - 2, 0)];
      // Default "bar" keeps the kPa readings (MAP, ambient, pre-throttle) in kPa, as before units existed.
      return src === "kPa" ? [x, "kPa", dec] : [bar, "bar", dec];
    }
    if (src === "°C") return unitOf("temp") === "F" ? [x === undefined ? x : x * 9 / 5 + 32, "°F", dec] : [x, "°C", dec];
    if (src === "km/h") return unitOf("speed") === "mph" ? [x === undefined ? x : x * 0.621371, "mph", dec] : [x, "km/h", dec];
    if (src === "Nm") return unitOf("torque") === "lbft" ? [x === undefined ? x : x * 0.737562, "lb-ft", dec] : [x, "Nm", dec];
    if (src === "kW") { var pw = unitOf("power"); return pw === "kW" ? [x, "kW", 0] : pw === "hp" ? [x === undefined ? x : x * 1.34102, "hp", 0] : [x === undefined ? x : x * 1.35962, "PS", 0]; }
    return [x, src, dec];
  }
  /** "1.23 bar" style text in the chosen unit. */
  function fmt(src, x, dec) { var c = conv(src, x, dec); return num(c[0], c[2]) + " " + c[1]; }
  function P(barValue) { return conv("bar", barValue, 2)[0]; }
  function T(celsius) { return conv("°C", celsius, 0)[0]; }
  function powerText(kw) {
    if (kw === undefined) return "--";
    var u = unitOf("power"), x = Math.max(0, kw);
    return u === "kW" ? x.toFixed(0) + " kW" : u === "hp" ? (x * 1.34102).toFixed(0) + " hp" : (x * 1.35962).toFixed(0) + " PS";
  }

  // ---------- what the dials and the centre display show (Settings > Dials) ----------
  // The four defaults (boost, coolant, oil, Haldex clutch) keep their hand-picked scales, also in
  // psi / kPa / °F; any other choice gets a round-numbered scale in whatever unit is set.
  function hotBar() { var t = parseFloat(settings.boostTarget) || 1.8; return Math.min(1.9, Math.round((t + 0.1) * 10) / 10); }
  function fahr() { return unitOf("temp") === "F"; }
  var DIAL_METRICS = {
    boost: { name: "Boost", src: "bar", val: function (v) { return v.boost; },
      cap: function (u, small) { return "boost · " + u + (small ? "" : " over atm"); },
      big: function () {
        var pu = unitOf("pressure"), hb = hotBar();
        return pu === "psi" ? { min: -15, max: 30, step: 5, minor: 1, hot: Math.round(P(hb)), dec: 0 }
          : pu === "kPa" ? { min: -100, max: 200, step: 50, minor: 10, hot: Math.round(P(hb)), dec: 0 }
          : { min: -1, max: 2, step: 0.5, minor: 0.1, hot: hb, dec: 1,
              labels: function (v) { if (Math.abs(v) < 1e-9) return "0"; var s = (+v.toFixed(1)).toString(); return s.replace(/^(-?)0\./, "$1."); } };
      },
      small: { min: -1, max: 2, hot: 1.9 } },
    coolant: { name: "Coolant", src: "°C", val: function (v) { return v.coolant; }, cap: "coolant",
      big: { min: 40, max: 140, step: 20, minor: 5, hot: 110 },
      small: function () { return fahr() ? { min: 120, max: 270, marks: [120, 195, 270], hot: 266 } : { min: 50, max: 130, marks: [50, 90, 130], hot: 130 }; } },
    oil: { name: "Oil", src: "°C", val: function (v) { return v.oil; }, cap: "oil",
      big: function () { return fahr() ? { min: 100, max: 340, step: 40, minor: 10, hot: 266 } : { min: 40, max: 160, step: 20, minor: 5, hot: 130 }; },
      small: { min: 40, max: 160, hot: 130 } },
    hxClutchTemp: { name: "Haldex clutch temp", src: "°C", val: function (v) { return v.hxClutchTemp; }, cap: "Haldex",
      big: { min: 0, max: 150, step: 25, minor: 5, hot: 120 },
      small: function () { return fahr() ? { min: 30, max: 300, marks: [30, 165, 300], hot: 300 } : { min: 0, max: 150, marks: [0, 75, 150], hot: 150 }; } },
    iat: { name: "Intake air", src: "°C", val: function (v) { return v.iat; }, cap: "intake", big: { min: -20, max: 80, step: 20, minor: 5, hot: 60 }, small: { min: 0, max: 80, hot: 60 } },
    rpm: { name: "Engine speed", src: "rpm ×1000", val: function (v) { return v.rpm === undefined ? v.rpm : v.rpm / 1000; }, cap: "",
      big: { min: 0, max: 8, step: 1, minor: 0.25, hot: 7 }, small: { min: 0, max: 8, hot: 7 } },
    map: { name: "MAP (absolute)", src: "kPa", val: function (v) { return v.map; }, cap: "MAP", big: { min: 0, max: 300, step: 50, minor: 10, hot: 290 }, small: { min: 0, max: 300, hot: 290 } },
    hxLock: { name: "Haldex lock", src: "%", val: function (v) { return v.hxLock; }, cap: "Haldex lock", big: { min: 0, max: 100, step: 20, minor: 5 }, small: { min: 0, max: 100 } },
    torque: { name: "Torque", src: "Nm", val: function (v) { return v.torque; }, cap: "torque", big: { min: 0, max: 500, step: 100, minor: 20, hot: 450 }, small: { min: 0, max: 500, hot: 450 } },
    power: { name: "Power (ECU est.)", src: "kW", val: function (v) { return v.torque !== undefined && v.rpm !== undefined ? Math.max(0, v.torque * v.rpm / 9549) : undefined; }, cap: "power",
      big: { min: 0, max: 300, step: 50, minor: 10, hot: 260 }, small: { min: 0, max: 300, hot: 260 } },
    ecuSpeed: { name: "Speed", src: "km/h", val: function (v) { return v.ecuSpeed; }, cap: "speed", big: { min: 0, max: 260, step: 40, minor: 10 }, small: { min: 0, max: 260 } },
    lambda: { name: "Lambda", src: "λ", val: function (v) { return v.lambda; }, cap: "lambda", big: { min: 0.6, max: 1.4, step: 0.2, minor: 0.05, dec: 1 }, small: { min: 0.6, max: 1.4 } },
    fpDi: { name: "Fuel DI pressure", src: "bar", val: function (v) { return v.fpDi; }, cap: "fuel DI", big: { min: 0, max: 400, step: 50, minor: 10, hot: 350 }, small: { min: 0, max: 400, hot: 350 } },
    bmVolts: { name: "Battery (BM6)", src: "V", val: function (v) { return v.bmVolts; }, cap: "battery", big: { min: 10, max: 16, step: 1, minor: 0.25, hot: 15 }, small: { min: 10, max: 16, hot: 15 } },
    battery: { name: "Battery", src: "V", val: function (v) { return v.battery; }, cap: "battery", big: { min: 10, max: 16, step: 1, minor: 0.25, hot: 15.5 }, small: { min: 10, max: 16, hot: 15.5 } },
    turbo: { name: "Turbo speed", src: "krpm", val: function (v) { return v.turbo; }, cap: "turbo", big: { min: 0, max: 220, step: 40, minor: 10, hot: 195 }, small: { min: 0, max: 220, hot: 195 } },
    timing: { name: "Ignition timing", src: "°", val: function (v) { return v.timing; }, cap: "ignition", big: { min: -10, max: 40, step: 10, minor: 2 }, small: { min: -10, max: 40 } }
  };
  var DIAL_SLOTS = [["dialL", "Left dial", "boost"], ["dialLs", "Left small dial", "coolant"], ["dialR", "Right dial", "oil"], ["dialRs", "Right small dial", "hxClutchTemp"]];
  function dialKey(slot) { var d = DIAL_SLOTS.filter(function (x) { return x[0] === slot; })[0]; var k = settings[slot] || d[2]; return DIAL_METRICS[k] ? k : d[2]; }
  /** A scale with round numbers covering lo..hi, about six labelled steps. */
  function niceScale(lo, hi, hot) {
    var raw = (hi - lo) / 6, mag = Math.pow(10, Math.floor(Math.log(raw) / Math.LN10)), step = mag;
    [1, 2, 2.5, 5, 10].some(function (f) { step = f * mag; return step >= raw; });
    var min = Math.floor(lo / step) * step, max = Math.ceil(hi / step) * step;
    return { min: min, max: max, step: step, minor: step / 5, hot: hot, dec: step < 1 ? (step < 0.1 ? 2 : 1) : 0 };
  }
  function cv(m, x) { return x === undefined || x === null ? x : conv(m.src, x, 2)[0]; }
  /** Scales in the thousands (fuel pressure in psi or kPa) are numbered 1, 2, 3… with ×1000 (or MPa) in the caption. */
  function thousands(sc) { if (sc.max >= 1000) { sc.div = 1000; sc.dec = 1; } return sc; }
  function bigScale(m) {
    if (typeof m.big === "function") return m.big();
    if (conv(m.src, 0, 0)[1] === m.src) return m.big;
    return thousands(niceScale(cv(m, m.big.min), cv(m, m.big.max), cv(m, m.big.hot)));
  }
  function smallScale(m) {
    var sc = typeof m.small === "function" ? m.small() : m.small;
    if (sc.marks) return sc;
    var conv0 = conv(m.src, 0, 0)[1] !== m.src, lo = conv0 ? cv(m, sc.min) : sc.min, hi = conv0 ? cv(m, sc.max) : sc.max;
    var n = niceScale(lo, hi);
    return thousands({ min: n.min, max: n.max, marks: [n.min, +((n.min + n.max) / 2).toFixed(n.dec), n.max], hot: sc.hot === undefined ? undefined : (conv0 ? cv(m, sc.hot) : sc.hot) });
  }
  function caption(m, sc, small) {
    var u = conv(m.src, 0, 0)[1];
    if (sc.div) u = u === "kPa" ? "MPa" : u + " ×1000";
    return typeof m.cap === "function" ? m.cap(u, small) : (m.cap ? (small && sc.div ? m.cap.replace("fuel ", "") : m.cap) + " " : "") + u;
  }

  function buildDials() {
    theme = THEMES[settings.theme] || THEMES.s1;
    var target = parseFloat(settings.boostTarget) || 1.8;
    var L = DIAL_METRICS[dialKey("dialL")], Ls = DIAL_METRICS[dialKey("dialLs")], Rm = DIAL_METRICS[dialKey("dialR")], Rs = DIAL_METRICS[dialKey("dialRs")];
    // The expected-peak marker belongs to boost, wherever boost is shown.
    var bl = bigScale(L), sl = smallScale(Ls), br = bigScale(Rm), sr = smallScale(Rs);
    dials.L = buildDial("dialL", 0, bl, sl, caption(L, bl), caption(Ls, sl, true), dialKey("dialL") === "boost" ? P(target) : undefined);
    dials.R = buildDial("dialR", 1, br, sr, caption(Rm, br), caption(Rs, sr, true), dialKey("dialR") === "boost" ? P(target) : undefined);
  }

  // Centre display lines (Settings > Dials): label + formatted value; line 4 has a bar for percentages.
  var CENTRE = {
    peak: ["Peak", "Peak boost", function (v) { return snap.peak > 0.05 ? fmt("bar", snap.peak, 2) : "--"; }],
    atm: ["Atm", "Atmospheric pressure", function (v) { return v.ambientBar !== undefined ? fmt("bar", v.ambientBar, 3) : "--"; }],
    hxVolts: ["Haldex", "Haldex volts", function (v) { return v.hxVolts !== undefined ? v.hxVolts.toFixed(1) + " V" : "--"; }],
    clutchLoad: ["Clutch est.", "Clutch load estimate", function (v) { return num(v.clutchLoad, 0) + " %"; }, "clutchLoad"],
    boost: ["Boost", "Boost", function (v) { return fmt("bar", v.boost, 2); }],
    oil: ["Oil", "Oil temp", function (v) { return fmt("°C", v.oil, 0); }],
    coolant: ["Coolant", "Coolant temp", function (v) { return fmt("°C", v.coolant, 0); }],
    iat: ["Intake", "Intake air temp", function (v) { return fmt("°C", v.iat, 0); }],
    hxClutchTemp: ["Haldex °", "Haldex clutch temp", function (v) { return fmt("°C", v.hxClutchTemp, 0); }],
    hxLock: ["Lock", "Haldex lock", function (v) { return num(v.hxLock, 0) + " %"; }, "hxLock"],
    power: ["Power", "Power (ECU est.)", function (v) { return powerText(v.torque !== undefined && v.rpm !== undefined ? v.torque * v.rpm / 9549 : undefined); }],
    torque: ["Torque", "Torque", function (v) { return fmt("Nm", v.torque, 0); }],
    rpm: ["rpm", "Engine speed", function (v) { return num(v.rpm, 0); }],
    gear: ["Gear", "Gear", function (v) { return num(v.gear, 0); }],
    ecuSpeed: ["Speed", "Speed", function (v) { return fmt("km/h", v.ecuSpeed, 0); }],
    lambda: ["Lambda", "Lambda", function (v) { return num(v.lambda, 2); }],
    knockAvg: ["Knock", "Knock average", function (v) { return num(v.knockAvg, 1) + "°"; }],
    battery: ["Volts", "Battery", function (v) { return num(v.battery, 1) + " V"; }],
    bmVolts: ["Battery", "Battery (BM6)", function (v) { return num(v.bmVolts, 2) + " V"; }],
    pedal: ["Pedal", "Pedal", function (v) { return num(v.pedal, 0) + " %"; }, "pedal"]
  };
  var CENTRE_SLOTS = [["cen1", "Centre line 1", "peak"], ["cen2", "Centre line 2", "atm"], ["cen3", "Centre line 3", "hxVolts"], ["cen4", "Centre line 4", "clutchLoad"]];
  function centreKey(i) { var d = CENTRE_SLOTS[i]; var k = settings[d[0]] || d[2]; return CENTRE[k] ? k : d[2]; }

  // Ease needles toward their targets every frame.
  var targets = { L: { m: -1, s: 50, pk: null }, R: { m: 40, s: 0, pk: null } };
  // Weighted needles: the target angle is lightly filtered (readings arrive at ~10 Hz with noise),
  // then a critically damped spring moves the needle, so it accelerates and settles without
  // overshoot like a real gauge. w = natural frequency (rad/s), lp = target filter time (s).
  var NEEDLE = { smooth: { w: 7, lp: 0.12 }, sport: { w: 14, lp: 0.05 } };
  var lastFrame = 0;
  function stepNeedle(cur, k, target, dt, feel) {
    if (cur[k] === null) { cur[k] = target; cur[k + "v"] = 0; cur[k + "f"] = target; return; }
    var f = cur[k + "f"] + (target - cur[k + "f"]) * (1 - Math.exp(-dt / feel.lp));
    var acc = feel.w * feel.w * (f - cur[k]) - 2 * feel.w * cur[k + "v"];
    cur[k + "v"] += acc * dt;
    cur[k] += cur[k + "v"] * dt;
    cur[k + "f"] = f;
  }
  function animate(now) {
    var dt = lastFrame && now ? Math.min(0.05, Math.max(0.001, (now - lastFrame) / 1000)) : 1 / 60;
    lastFrame = now || 0;
    var feel = NEEDLE[settings.needleFeel] || NEEDLE.smooth;
    ["L", "R"].forEach(function (k) {
      var d = dials[k]; if (!d) return;
      stepNeedle(d.cur, "m", d.ang(targets[k].m), dt, feel);
      stepNeedle(d.cur, "s", d.sang(targets[k].s), dt, feel);
      d.nm.setAttribute("transform", "rotate(" + d.cur.m.toFixed(2) + " " + C + " " + C + ")");
      d.ns.setAttribute("transform", "rotate(" + d.cur.s.toFixed(2) + " " + SX + " " + SY + ")");
      if (targets[k].pk !== undefined && targets[k].pk !== null && targets[k].pk > 0.05) {
        d.pk.setAttribute("opacity", "1");
        d.pk.setAttribute("transform", "rotate(" + d.ang(targets[k].pk).toFixed(2) + " " + C + " " + C + ")");
      } else d.pk.setAttribute("opacity", "0");
    });
    requestAnimationFrame(animate);
  }

  // ---------- value tiles (engine data, and the extra panel on big screens) ----------
  var TILE = {
    boost: ["Boost", "bar", 2], map: ["MAP", "kPa", 0], mapSp: ["MAP target", "kPa", 0], ambient: ["Ambient press.", "kPa", 1],
    rpm: ["Engine speed", "rpm", 0], iat: ["Intake air", "°C", 0], coolant: ["Coolant", "°C", 0], oil: ["Oil temp", "°C", 0],
    knockAvg: ["Knock avg", "°", 2], knock1: ["Knock cyl 1", "°", 2], knock2: ["Knock cyl 2", "°", 2], knock3: ["Knock cyl 3", "°", 2], knock4: ["Knock cyl 4", "°", 2],
    timing: ["Ignition", "°", 1], wastegate: ["Wastegate", "%", 0], put: ["Pre-throttle", "kPa", 0], afr: ["AFR", "", 1], lambda: ["Lambda", "λ", 2],
    stft: ["STFT", "%", 1], ltft: ["LTFT", "%", 1], fpDi: ["Fuel DI", "bar", 0], fpMpi: ["Fuel MPI", "bar", 2], pedal: ["Pedal", "%", 0],
    battery: ["ECU volts", "V", 1], ecuSpeed: ["Speed", "km/h", 0], gear: ["Gear", "", 0], misfires: ["Misfires", "", 0], turbo: ["Turbo speed", "krpm", 0],
    hxLock: ["Haldex lock", "%", 0], hxLockTarget: ["Haldex target", "%", 0], hxClutchTemp: ["Haldex clutch", "°C", 0], hxModuleTemp: ["Haldex module", "°C", 0],
    hxVolts: ["Haldex volts", "V", 1], torque: ["Torque", "Nm", 0],
    bmVolts: ["Battery (BM6)", "V", 2], bmSoc: ["Battery charge", "%", 0], bmTemp: ["Battery temp", "°C", 0],
    putSp: ["Pre-throttle target", "kPa", 0], lambdaSp: ["Lambda target", "λ", 2], torqueReq: ["Torque request", "Nm", 0],
    fpDiSp: ["Fuel DI target", "bar", 0], fpMpiSp: ["Fuel MPI target", "bar", 2], lpfpDuty: ["LPFP duty", "%", 0],
    boostDev: ["Boost vs target", "bar", 2], lambdaDev: ["Lambda vs target", "λ", 2], fpDiDev: ["Fuel DI vs target", "bar", 0], fpMpiDev: ["Fuel MPI vs target", "bar", 2], clutchSlip: ["Clutch slip", "%", 1], clutchLoad: ["Clutch load est.", "%", 0],
    tpmsFL: ["Tyre front left", "kPag", 2], tpmsFR: ["Tyre front right", "kPag", 2], tpmsRL: ["Tyre rear left", "kPag", 2], tpmsRR: ["Tyre rear right", "kPag", 2],
    tpmsTFL: ["Tyre temp FL", "°C", 0], tpmsTFR: ["Tyre temp FR", "°C", 0], tpmsTRL: ["Tyre temp RL", "°C", 0], tpmsTRR: ["Tyre temp RR", "°C", 0]
  };
  var ENGINE_KEYS = ["boost", "map", "mapSp", "ambient", "rpm", "iat", "coolant", "oil", "knockAvg", "knock1", "knock2", "knock3", "knock4",
    "timing", "wastegate", "put", "afr", "lambda", "stft", "ltft", "fpDi", "fpMpi", "pedal", "battery", "bmVolts", "bmSoc", "bmTemp", "ecuSpeed", "gear", "torque", "clutchSlip", "clutchLoad", "misfires", "turbo",
    "boostDev", "putSp", "lambdaSp", "lambdaDev", "torqueReq", "fpDiSp", "fpDiDev", "fpMpiSp", "fpMpiDev", "lpfpDuty",
    "hxLock", "hxLockTarget", "hxClutchTemp", "hxModuleTemp", "hxVolts",
    "tpmsFL", "tpmsFR", "tpmsRL", "tpmsRR", "tpmsTFL", "tpmsTFR", "tpmsTRL", "tpmsTRR"];
  var TILE_H = 72, TILE_MIN_W = 140;
  // Engine data in pages of up to 16 tiles; the default set, and the driver's own (Edit) in the engPages setting.
  var ENGINE_PAGES = [
    ["Overview", ["boost", "map", "rpm", "pedal", "iat", "coolant", "oil", "timing", "knockAvg", "lambda", "afr", "wastegate", "ecuSpeed", "gear", "torque", "battery"]],
    ["Boost and fuel", ["mapSp", "boostDev", "turbo", "put", "putSp", "lambdaSp", "lambdaDev", "stft", "ltft", "fpDi", "fpDiSp", "fpDiDev", "fpMpi", "fpMpiSp", "fpMpiDev", "lpfpDuty"]],
    ["Knock and clutch", ["knock1", "knock2", "knock3", "knock4", "misfires", "torqueReq", "clutchSlip", "clutchLoad", "ambient"]],
    ["Haldex and battery", ["hxLock", "hxLockTarget", "hxClutchTemp", "hxModuleTemp", "hxVolts", "bmVolts", "bmSoc", "bmTemp"]],
    ["Tyres", ["tpmsFL", "tpmsFR", "tpmsRL", "tpmsRR", "tpmsTFL", "tpmsTFR", "tpmsTRL", "tpmsTRR"]]];
  /** The tyres (#982) have a source: a receiver, the head unit, or the simulator (also in demo mode). */
  function tyresOn() { return (settings.tpmsSource && settings.tpmsSource !== "off") || settings.demo === "1"; }
  /** The standard pages; the Tyres page only with tyres set up. */
  function defaultEngPages() { return ENGINE_PAGES.filter(function (p) { return p[0] !== "Tyres" || tyresOn(); }); }
  var ENG_PER_PAGE = 16, engEdit = false;
  function engPages() {
    try {
      var p = JSON.parse(settings.engPages || "null");
      if (p && p.length) return p.map(function (x) { return [String(x[0]), (x[1] || []).filter(function (k) { return TILE[k]; }).slice(0, ENG_PER_PAGE)]; });
    } catch (e) {}
    return defaultEngPages().map(function (x) { return [x[0], x[1].slice()]; });
  }
  function saveEngPages(p) {
    var v = JSON.stringify(p) === JSON.stringify(defaultEngPages()) ? "" : JSON.stringify(p);
    B.setSetting("engPages", v); settings.engPages = v;
  }
  function buildEngine() {
    var pages = engPages(), h = "";
    pages.forEach(function (pg, pi) {
      h += '<div class="epage">';
      pg[1].forEach(function (k, ti) { h += '<div class="tile" data-k="' + k + '" data-slot="' + pi + ":" + ti + '"><div class="k">' + TILE[k][0] + '</div><div class="v">--</div></div>'; });
      if (engEdit && pg[1].length < ENG_PER_PAGE) h += '<div class="tile add" data-slot="' + pi + ":" + pg[1].length + '"><div class="k">Add a value</div><div class="v">+</div></div>';
      h += "</div>";
    });
    if (engEdit) h += '<div class="epage"><div class="tile add" data-slot="' + pages.length + ':0"><div class="k">New page</div><div class="v">+</div></div></div>';
    var el = $("eng-tiles");
    el.innerHTML = h;
    pager(el, function (p) { engTitle(p); });
    $("engine").className = $("engine").className.replace(/\s*editing\b/, "") + (engEdit ? " editing" : "");
    var tiles = el.querySelectorAll("[data-slot]");
    for (var i = 0; i < tiles.length; i++) tiles[i].onclick = function () { if (engEdit) pickEngTile(this.getAttribute("data-slot")); };
    $("eng-edit").textContent = engEdit ? "Done" : "Edit";
    $("eng-default").hidden = !engEdit;
    pageFit(el); engTitle(el._pg.page);
  }
  function engTitle(p) { var pages = engPages(); $("eng-page").textContent = pages[p] ? pages[p][0] : "New page"; }
  /** Choose what a tile shows: every engine, Haldex and battery value, or empty the tile. */
  function pickEngTile(slot) {
    var a = slot.split(":"), pi = +a[0], ti = +a[1], pages = engPages();
    var cur = pages[pi] && pages[pi][1][ti];
    var keys = ENGINE_KEYS.concat(Object.keys(TILE).filter(function (k) { return ENGINE_KEYS.indexOf(k) < 0; }));
    var h = keys.map(function (k) { return '<span class="pick' + (k === cur ? " on" : "") + '" data-pk="' + k + '">' + esc(TILE[k][0]) + "</span>"; }).join("") +
      (cur ? '<span class="pick clear" data-pk="">Empty this tile</span>' : "");
    openModal(cur ? "Change “" + TILE[cur][0] + "”" : "Add a value", (pages[pi] ? pages[pi][0] : "New page") + ": pick what this tile shows.", h, null, null);
    var els = document.querySelectorAll("#m-list [data-pk]");
    for (var i = 0; i < els.length; i++) els[i].onclick = function () {
      var k = this.getAttribute("data-pk");
      if (!pages[pi]) pages.push(["Page " + (pi + 1), []]);
      if (k) pages[pi][1][ti] = k; else pages[pi][1].splice(ti, 1);
      pages = pages.filter(function (p) { return p[1].length; });
      saveEngPages(pages); closeModal(); buildEngine();
    };
  }

  var PERF_KEYS = ["rpm", "iat", "knockAvg", "timing", "wastegate", "lambda", "clutchSlip", "clutchLoad", "hxLock", "hxClutchTemp", "ltft", "battery"];

  function buildTiles(id, keys) {
    var h = "", w = $(id).getAttribute("data-w") || "";
    keys.forEach(function (k) {
      h += '<div class="tile" data-k="' + k + '"' + (w ? ' style="width:' + w + '"' : "") + '><div class="k">' + TILE[k][0] + '</div><div class="v">--</div></div>';
    });
    $(id).innerHTML = h;
  }
  function clutchState(x) { return x >= 90 ? "alarm" : x >= 70 ? "warn" : ""; }
  function tileState(k, x) {
    if (x === undefined) return "";
    if (k === "knockAvg" || /^knock\d$/.test(k)) return x <= -3 ? "alarm" : x <= -1.5 ? "warn" : "";
    if (k === "oil") return x >= 130 ? "alarm" : x < 80 ? "warn" : "";
    if (k === "coolant") return x >= 110 ? "alarm" : "";
    if (k === "boost") return x > (parseFloat(settings.boostTarget) || 1.8) + 0.1 ? "warn" : "";
    if (k === "battery" || k === "hxVolts") return x < 11.5 ? "warn" : "";
    if (k === "bmVolts") return batState(x);
    if (k === "clutchLoad") return clutchState(x);
    if (k === "clutchSlip") return snap.v.clutchWarn === 1 ? "alarm" : "";
    if (/^tpms(FL|FR|RL|RR)$/.test(k)) return tyreState(snap.v["tpmsS" + k.slice(4)]);
    if (/^tpmsT/.test(k)) return x > 85 ? "alarm" : "";
    return "";
  }
  function updateTiles(id) {
    var t = $(id).querySelectorAll(".tile[data-k]"), v = snap.v;
    for (var i = 0; i < t.length; i++) {
      var k = t[i].getAttribute("data-k"), def = TILE[k], x = v[k];
      t[i].className = "tile " + tileState(k, x);
      var c = conv(def[1], x, def[2]);
      t[i].lastChild.innerHTML = num(c[0], c[2]) + (c[1] ? "<small>" + c[1] + "</small>" : "");
    }
  }

  // ---------- navigation ----------
  var stack = [];
  var current = null;
  function go(id, noPush) {
    if (typeof clearFocus === "function") clearFocus();
    if (current && !noPush && current !== id) stack.push(current);
    var s = document.querySelectorAll(".screen");
    for (var i = 0; i < s.length; i++) s[i].className = s[i].className.replace(/\s*on\b/, "") + (s[i].id === id ? " on" : "");
    current = id;
    try { localStorage.setItem("s1screen", id); } catch (e) {}
    if (id === "faults") renderFaults();
    if (id === "battery") batShown = false;
    if (id === "trips") renderTrips();
    if (id === "settings") { setCat = startCat; startCat = null; renderSettings(); }
    var pgs = $(id) ? $(id).querySelectorAll(".paged") : [];
    for (var pi = 0; pi < pgs.length; pi++) pgs[pi]._pg.page = 0;
    setTimeout(function () { fitPages($(id)); }, 0);
    if (id === "logger") renderLogger();
    if (id === "connect") lkTicks = 0;
    if (id === "tune") tuneShown = "";
    pushFocus();
    render();
  }
  // Slow adapters only fetch the core dials, unless this screen shows the rest.
  function pushFocus() {
    B.pollFocus(current === "engine" || (current === "perf" && $("perf-stats").className.indexOf("on") >= 0));
  }
  function dataNote() {
    var s = snap.s;
    if (!s.ecuRate) return "";
    return s.ecuData === "core" ? "slow adapter, core dials first · " + s.ecuRate + " updates/s" : "all values · " + s.ecuRate + " updates/s";
  }
  window.goBack = function () {
    if ($("modal").className.indexOf("on") >= 0) { closeModal(); return true; }
    if (current === "settings" && setCat) { setCat = null; renderSettings(); pushFocus(); return true; }
    if (!stack.length) { if (current !== "perf") { go("perf", true); return true; } return false; }
    go(stack.pop(), true);
    return true;
  };
  document.addEventListener("click", function (e) {
    var el = e.target;
    while (el && el !== document.body) {
      if (el.hasAttribute && el.hasAttribute("data-go")) { go(el.getAttribute("data-go")); return; }
      if (el.hasAttribute && el.hasAttribute("data-back")) { window.goBack(); return; }
      el = el.parentNode;
    }
  });

  // ---------- modal ----------
  var modalOk = null;
  // ---------- pages you swipe across, instead of scrolling down ----------
  // A long list flows into columns as wide as the list (CSS columns), shown one at a time: swipe sideways,
  // tap a dot, or let the wheel/rotary focus walk onto the next page. Nothing scrolls up and down.
  var PAGE_GAP = 40;
  function pager(el, onPage) {
    if (!el) return null;
    if (el._pg) { if (onPage) el._pg.onPage = onPage; return el._pg; }
    var pg = el._pg = { page: 0, n: 1, onPage: onPage || null, dots: document.createElement("div") };
    el.classList.add("paged");
    pg.dots.className = "pdots";
    // On a screen the dots sit in the top bar right after the title; in a dialog, under its list.
    var hdr = el.closest(".screen") && el.closest(".screen").querySelector(".hdr .title");
    if (hdr && !el.closest(".modal")) hdr.insertAdjacentElement("afterend", pg.dots); else el.insertAdjacentElement("afterend", pg.dots);
    pg.dots.onclick = function (e) { var i = Array.prototype.indexOf.call(pg.dots.children, e.target); if (i >= 0) pageTo(el, i); };
    var sx = 0, sy = 0, down = false, moved = false;
    el.addEventListener("pointerdown", function (e) { down = true; moved = false; sx = e.clientX; sy = e.clientY; });
    el.addEventListener("pointermove", function (e) { if (down && Math.abs(e.clientX - sx) > 14) moved = true; });
    el.addEventListener("pointerup", function (e) {
      if (!down) return; down = false;
      var dx = e.clientX - sx, dy = e.clientY - sy;
      // A carousel: past the last page comes the first again, and back from the first goes to the last.
      if (Math.abs(dx) > 50 && Math.abs(dx) > Math.abs(dy) * 1.2) pageTo(el, (pg.page + (dx < 0 ? 1 : -1) + pg.n) % pg.n);
    });
    el.addEventListener("pointercancel", function () { down = false; });
    // A swipe isn't a tap on the row it started on.
    el.addEventListener("click", function (e) { if (moved) { moved = false; e.stopPropagation(); e.preventDefault(); } }, true);
    // Focus moved onto another page (wheel, rotary): settle on that page.
    el.addEventListener("scroll", function () {
      var w = el.clientWidth + PAGE_GAP, p = Math.round(el.scrollLeft / w);
      if (p !== pg.page || Math.abs(el.scrollLeft - p * w) > 1) pageTo(el, p);
    });
    return pg;
  }
  function pageFit(el) {
    var pg = el && el._pg;
    if (!pg || !el.clientWidth) return;
    if (el.style.columnWidth !== el.clientWidth + "px") { el.style.columnWidth = el.clientWidth + "px"; el.style.columnGap = PAGE_GAP + "px"; }
    pg.n = Math.max(1, Math.round((el.scrollWidth + PAGE_GAP) / (el.clientWidth + PAGE_GAP)));
    pageTo(el, Math.min(pg.page, pg.n - 1), true);
  }
  function pageTo(el, p, quiet) {
    var pg = el._pg; if (!pg) return;
    p = Math.max(0, Math.min(pg.n - 1, p));
    var changed = p !== pg.page;
    pg.page = p;
    el.scrollLeft = p * (el.clientWidth + PAGE_GAP);
    var h = "";
    if (pg.n > 1) for (var i = 0; i < pg.n; i++) h += '<span' + (i === p ? ' class="on"' : "") + "></span>";
    if (pg.dots.innerHTML !== h) pg.dots.innerHTML = h;
    if (changed && pg.onPage) pg.onPage(p);
    if (changed && !quiet && kfocus && !document.body.contains(kfocus)) kfocus = null;
  }
  /** Every pager on a screen (or in the open dialog): refit after its content changed. */
  function fitPages(root) {
    if (!root) return;
    var els = root.querySelectorAll(".paged");
    for (var i = 0; i < els.length; i++) pageFit(els[i]);
  }
  // The dialog's list gets what the title, text and buttons leave of it, and pages only when that isn't enough.
  var MODAL_H = 440, MODAL_DOTS = 22;
  function fitModalList() {
    var el = $("m-list");
    el.classList.remove("paged"); el.style.columnWidth = ""; el.style.height = ""; el.scrollLeft = 0;
    if (el._pg) { el._pg.page = 0; el._pg.dots.innerHTML = ""; }
    if (el.style.display === "none") return;
    el.style.height = "0px";
    var room = MODAL_H - el.parentNode.offsetHeight;
    el.style.height = "";
    if (el.scrollHeight <= room) return;
    el.style.height = Math.max(104, room - MODAL_DOTS) + "px";
    pager(el); el.classList.add("paged"); pageFit(el);
  }

  function openModal(title, text, listHtml, okLabel, onOk) {
    $("m-title").textContent = title; $("m-text").textContent = text || "";
    $("m-list").innerHTML = listHtml || ""; $("m-list").style.display = listHtml ? "block" : "none";
    $("m-ok").textContent = okLabel || "OK"; $("m-ok").style.display = onOk ? "block" : "none";
    modalOk = onOk; $("modal").className = "modal on";
    fitModalList();
  }
  function closeModal() { $("modal").className = "modal"; modalOk = null; if (keyTester && B.keyProbe) B.keyProbe(false); keyTester = false; }
  $("m-cancel").onclick = closeModal;
  $("m-ok").onclick = function () { var f = modalOk; closeModal(); if (f) f(); };

  // ---------- screens ----------
  function buildModes() {
    var h = "";
    MODES.forEach(function (m, i) { h += '<div class="row" data-mode="' + i + '"><span class="radio"></span>' + m + (i === 5 ? '<span class="sub">map from OpenHaldex</span>' : "") + "</div>"; });
    h += '<div class="row alert" id="a-modenote" style="display:none"></div>';
    h += '<div class="row alert" id="a-diag" style="display:none"></div>';
    h += '<div class="row alert" id="a-cfg" style="display:none"></div>';
    $("modes").innerHTML = h;
    var rows = $("modes").children;
    for (var i = 0; i < rows.length; i++) rows[i].onclick = function () {
      var m = parseInt(this.getAttribute("data-mode"), 10);
      modePending = { mode: m, t: Date.now() };
      B.setMode(m);
    };
  }

  function dtcTotal() {
    var a = snap.v.dtcEcu, b = snap.v.dtcHaldex, c = snap.v.dtcCrit;   // dtcCrit: ABS, airbag, Haldex, cluster (#1330)
    if (a === undefined && b === undefined && c === undefined) return null;
    return (a || 0) + (b || 0) + (c || 0);
  }

  var DTC_ICON = '<svg width="22" height="16" viewBox="0 0 22 16"><path d="M3 5h2V3h7v2h3l2 2h2v-2h2v7h-2v-2h-2v4h-4l-2 2H6l-1-2H3v-3H1v-3h2z" fill="none" stroke="#f0a81c" stroke-width="1.5" stroke-linejoin="round"/></svg>';

  // OpenHaldex overrides (#1049). The flags come from /api/dashboard; which triggers force a mode,
  // to what, and in which order come from /api/settings. Same rule as the firmware's
  // get_forced_mode_value(): the first enabled + active trigger in priority order wins, then drive mode.
  var FORCE_ORDER = [[1, 0, 2], [0, 1, 2], [1, 2, 0], [0, 2, 1], [2, 0, 1], [2, 1, 0]]; // 0 TC, 1 hazards, 2 button
  var FORCE_BY = ["TC off", "hazards", "button"];
  function overrides() {
    var v = snap.v, cfg = {}, chips = [];
    try { cfg = JSON.parse(snap.s.ohForce || "{}"); } catch (e) {}
    if (v.hxTcOff === 1) chips.push("TC OFF"); else if (v.hxAsrOff === 1) chips.push("ASR OFF");
    if (v.hxHazard === 1) chips.push("HAZARD");
    if (v.hxExtBtn === 1) chips.push("BUTTON");
    var flags = [v.hxTcOff === 1, v.hxHazard === 1, v.hxExtBtn === 1], trig = [cfg.tc, cfg.hz, cfg.ext];
    var order = FORCE_ORDER[cfg.prio] || FORCE_ORDER[0], forced = -1, by = "";
    for (var i = 0; i < 3 && forced < 0; i++) {
      var k = order[i];
      if (trig[k] && trig[k][0] && flags[k]) { forced = trig[k][1]; by = FORCE_BY[k]; }
    }
    if (forced < 0 && v.hxDriveForce !== undefined && v.hxDriveForce >= 0) { forced = v.hxDriveForce; by = "drive mode"; }
    if (!MODES[forced]) forced = -1;
    if (forced >= 0) chips.push("FORCED " + MODES[forced]);
    return { chips: chips, forced: forced, by: by };
  }

  // ---------- map slot (switch patch), read from the ECU through HSL ----------
  function slotRawText() {
    var a = snap.v.mapSlotRaw, m = snap.v.mapMenuRaw;
    if (a === undefined) return "--";
    var sa = slotOf(a);
    return "active F801 = " + a + ", menu F806 = " + m + " → map " + (sa || "?");
  }
  var SLOT_DEFAULT = ["", "", "", "", "", ""];   // your own names go in Settings › Map slots (kept on this device)
  var SLOT_COLOR = ["#f4f4f4", "#c79bff", "#4fce83", "#5ab8ff", "#ffb347", "#ff4d5e"];
  function slotNames() {
    var n = (settings.mapSlotNames || "").split("|");
    return SLOT_DEFAULT.map(function (d, i) { return n[i] && n[i].trim() ? n[i].trim() : d; });
  }
  function slotOf(raw) {
    if (raw === undefined || raw === null) return null;
    var s = raw - (parseInt(settings.mapSlotBase, 10) || 0) + 1;
    return s >= 1 && s <= 6 ? s : null;
  }
  var lastSlot = null, slotFlashUntil = 0;
  /** The header chip: MAP 1 (and its name); "→ 3" while the stalk menu is choosing; flashes when it changes. */
  function renderSlot() {
    var on = settings.mapSlot === "1", a = slotOf(snap.v.mapSlotRaw), m = slotOf(snap.v.mapMenuRaw), names = slotNames();
    if (a !== null && lastSlot !== null && a !== lastSlot) slotFlashUntil = Date.now() + 3200;
    if (a !== null) lastSlot = a;
    var h = "", cls = "mslot", col = "";
    if (on && a !== null) {
      col = SLOT_COLOR[a - 1];
      if (m !== null && m !== a) { h = "MAP " + a + " → <b>" + m + (names[m - 1] ? '<span class="nm"> ' + esc(names[m - 1]) + "</span>" : "") + "</b>"; cls += " choosing"; col = SLOT_COLOR[m - 1]; }
      else h = "MAP <b>" + a + "</b>" + (names[a - 1] ? '<span class="nm"> ' + esc(names[a - 1]) + "</span>" : "");
      if (Date.now() < slotFlashUntil) cls += " flash";
    } else if (on && snap.s.mapSlot && /connected/.test(snap.s.ecu || "")) h = "MAP ?";
    var els = document.querySelectorAll(".mslot");
    for (var i = 0; i < els.length; i++) {
      if (els[i].innerHTML !== h) els[i].innerHTML = h;
      if (els[i].className !== cls) els[i].className = cls;
      els[i].style.color = col; els[i].style.borderColor = col;
      var amb = els[i].parentNode.querySelector(".amb");
      if (amb) amb.style.display = h ? "none" : "";
    }
  }
  function showSlotHow() {
    openModal("Changing the map", "With the switch patch, the cruise stalk picks the map. S1 Dash shows it top right: “→” while you choose, and it flashes when the new map is set.",
      '<div class="row dim" style="white-space:normal;font-size:17px;line-height:1.4;align-items:flex-start;padding:8px 4px">' +
      "1. Cruise stalk to Cancel.<br>2. Hold SET for about 10 seconds, then let go: the rev needle goes to 1,000 rpm (1,000 per map).<br>" +
      "3. Stalk up or down to the map you want; the needle follows.<br>4. Press SET again: the engine light flashes about 5 times when it's set.<br>" +
      "Some maps can be set up to change only with the engine off.</div>", null, null);
  }

  var linkDown = { ecu: 0, oh: 0 }, upWaiting = 0, commonTicks = 0;
  var LINK_GRACE = /[?&](ecudown|ohdown)/.test(location.search) ? 0 : 20000;   // a link has to be down this long for its chip (demo: at once)
  function setChips(sel, text, title) {
    var els = document.querySelectorAll(sel);
    for (var i = 0; i < els.length; i++) {
      if (els[i].textContent !== text) els[i].textContent = text;
      els[i].classList.toggle("show", !!text); els[i].title = title;
    }
  }
  /**
   * The top bar always ends with the clock: when the title, page dots and chips are too wide together, it first
   * closes the gaps, then drops "Car ›", the map's name, the page's name, and the CarPlay app's name, only as far as needed.
   */
  function fitHeader() {
    var hdr = $(current) && $(current).querySelector(".hdr"); if (!hdr) return;
    var st = hdr.querySelector(".status"), dots = hdr.querySelector(".pdots");
    var sig = W + "|" + hdr.querySelector(".title").textContent + "|" + (dots ? dots.children.length : 0);
    for (var c = st.firstChild; c; c = c.nextSibling) if (c.nodeType === 1) sig += "|" + (c.hidden || getComputedStyle(c).display === "none" ? "" : c.textContent);
    if (hdr._sig === sig) return;
    var k = hdr.getBoundingClientRect().width / hdr.offsetWidth, end = hdr.getBoundingClientRect().right - parseFloat(getComputedStyle(hdr).paddingRight) * k + 0.5;
    if (!(k > 0)) return; // not on screen yet
    hdr._sig = sig;
    for (var f = 0; f <= 5; f++) {
      hdr.className = "hdr"; for (var j = 1; j <= f; j++) hdr.className += " f" + j;
      if (st.lastElementChild.getBoundingClientRect().right <= end) break;
    }
  }
  // ---------- alerts (#1508): the ones going on now come with the snapshot; worst first ----------
  var alertIdx = 0, alertShown = null;
  function alertsNow() {
    var a = [];
    try { a = JSON.parse(snap.s.alerts || "{}").active || []; } catch (e) {}
    return a.filter(function (x) { return !x.dismissedAt; });
  }
  function alertBar() {
    var b = $("alertbar");
    if (!b) {
      b = document.createElement("div"); b.id = "alertbar"; b.className = "alertbar"; b.hidden = true;
      b.innerHTML = '<div class="atxt" id="ab-txt"><div class="at" id="ab-t"></div><div class="ad" id="ab-d"></div></div>' +
        '<span class="btn" id="ab-next"></span><span class="btn" id="ab-all">All</span><span class="btn" id="ab-ok">Dismiss</span>';
      document.body.appendChild(b);
      $("ab-ok").onclick = function () { alertDismissShown(); };
      $("ab-next").onclick = function () { alertIdx++; renderAlerts(); };
      $("ab-all").onclick = showAlertHistory;
      $("ab-txt").onclick = showAlertHistory;
    }
    return b;
  }
  function alertDismissShown() {
    if (!alertShown) return;
    if (typeof B.alertDismiss === "function") B.alertDismiss(alertShown.n);
    alertShown.dismissedAt = Date.now();          // gone now, not at the next snapshot
    var s = {}; try { s = JSON.parse(snap.s.alerts || "{}"); } catch (e) {}
    (s.active || []).forEach(function (x) { if (x.n === alertShown.n) x.dismissedAt = Date.now(); });
    snap.s.alerts = JSON.stringify(s);
    renderAlerts();
  }
  function renderAlerts() {
    var list = alertsNow(), b = alertBar();
    if (!list.length || ($("intro") && !$("intro").hidden)) { b.hidden = true; alertShown = null; return; }   // not over the start-up car
    if (alertIdx >= list.length) alertIdx = 0;
    var a = list[alertIdx];
    alertShown = a;
    b.hidden = false;
    b.className = "alertbar " + a.level;
    $("ab-t").textContent = a.title;
    $("ab-d").textContent = a.detail || "";
    $("ab-next").style.display = list.length > 1 ? "" : "none";
    $("ab-next").textContent = "Next " + (alertIdx + 1) + "/" + list.length;
  }
  /** The knob and keys while an alert is up and nothing is highlighted: OK dismisses, ‹ › step through them. */
  function alertKey(k) {
    if (!alertShown || modalOpen() || kfocus) return false;
    if (k === "Enter" || k === " " || k === "Select") { alertDismissShown(); return true; }
    if ((k === "ArrowRight" || k === "ArrowLeft") && alertsNow().length > 1) { alertIdx += k === "ArrowRight" ? 1 : alertsNow().length - 1; renderAlerts(); return true; }
    return false;
  }
  var ALERT_VALUE = { hxTemp: ["Haldex", "°C"], hxLock: ["lock", "%"], hxMode: ["mode", ""], hxClutchTemp: ["clutch", "°C"], hxBusFps: ["bus", "fps"],
    ohWakeThr: ["sleeps below", "fps"], coolant: ["coolant", "°C"], oil: ["oil", "°C"], clutchSlip: ["slip", "%"], clutchLoad: ["load", "%"],
    knockAvg: ["knock", "°"], boost: ["boost", "bar"], dtcHaldex: ["codes", ""] };
  function alertValues(v) {
    return Object.keys(v || {}).map(function (k) {
      var u = ALERT_VALUE[k] || [k, ""], x = v[k];
      return u[0] + " " + (k === "hxMode" ? (MODES[x] || x) : Math.abs(x) < 10 && x % 1 ? x.toFixed(2) : Math.round(x)) + (u[1] ? " " + u[1] : "");
    }).join(" · ");
  }
  function showAlertHistory() {
    var h = [];
    try { h = JSON.parse(typeof B.alertHistory === "function" ? B.alertHistory() : "[]"); } catch (e) {}
    var rows = h.length ? h.map(function (a) {
      var st = a.resolvedAt > 0 ? "ended " + when(a.resolvedAt).replace(/^\d+ \w+ /, "") :
        a.resolvedAt < 0 ? "ended (S1 Dash restarted)" : a.dismissedAt ? "still on · dismissed" : "still on";
      return '<div class="row"><span class="lv ' + a.level + '"></span>' + esc(when(a.at)) + " · " + esc(a.title) +
        '<span class="st' + (a.resolvedAt === 0 ? " on" : "") + '">' + esc(st) + "</span>" +
        '<div class="d">' + esc(a.detail || "") + (Object.keys(a.values || {}).length ? "<br>" + esc(alertValues(a.values)) : "") + "</div>" +
        (a.resolvedAt === 0 && a.dismissedAt ? '<span class="btn" data-again="' + a.n + '">Show again</span>' : "") + "</div>";
    }).join("") : '<div class="row dim">No alerts yet</div>';
    openModal("Alerts", "Newest first, the last 200. Red = critical, amber = warning.", '<div class="ahist">' + rows + "</div>",
      h.length ? "Clear list" : null, h.length ? function () { if (typeof B.alertClearHistory === "function") B.alertClearHistory(); closeModal(); } : null);
    var again = document.querySelectorAll("#m-list [data-again]");
    for (var i = 0; i < again.length; i++) again[i].onclick = function () {
      if (typeof B.alertShowAgain === "function") B.alertShowAgain(+this.getAttribute("data-again"));
      closeModal(); alertIdx = 0;
    };
  }

  function renderCommon() {
    if (settings.mapSlot !== "1" && /^HSL found: map slot reading switched on/.test(snap.s.mapSlot || "")) settings.mapSlot = "1";
    renderSlot();
    var d = new Date(), clock = pad2(d.getHours()) + ":" + pad2(d.getMinutes());
    var els = document.querySelectorAll(".clock");
    for (var i = 0; i < els.length; i++) els[i].textContent = clock;
    var total = dtcTotal(), show = settings.dtcIndicator === "1" && total;
    var dt = document.querySelectorAll(".dtc");
    for (i = 0; i < dt.length; i++) { dt[i].className = "dtc" + (show ? " show" : ""); dt[i].innerHTML = show ? DTC_ICON + total : ""; }
    var st = snap.s.simos ? "SimosTools connected" : snap.s.ecu === "paused for SimosTools" ? "SimosTools open" : "";
    var si = document.querySelectorAll(".simos");
    for (i = 0; i < si.length; i++) { si[i].textContent = st; si[i].style.display = st ? "block" : "none"; }
    var cpn = canSwitch() && settings.carplayPkg ? (settings.carplayName || "CarPlay") + " ↗" : "";
    var cpe = document.querySelectorAll(".cp");
    for (i = 0; i < cpe.length; i++) {
      if (cpe[i].textContent !== cpn) cpe[i].innerHTML = cpn ? '<span class="nm">' + esc(cpn.slice(0, -2)) + " </span>↗" : "";
      cpe[i].style.display = cpn ? "block" : "none";
    }
    var ov = overrides().chips.join(" · ");
    var oe = document.querySelectorAll(".ovr");
    for (i = 0; i < oe.length; i++) { oe[i].textContent = ov; oe[i].style.display = ov ? "block" : "none"; }
    // Recording, on every screen's top bar: red REC by hand, blue WOT / cruise when auto-record caught it. Tap = Data logger.
    var rm = snap.logMode || (snap.logging ? "manual" : ""), rt = rm === "manual" ? "REC" : rm === "auto" ? (snap.logWhy || "AUTO") : "";
    var rc = document.querySelectorAll(".recchip");
    for (i = 0; i < rc.length; i++) { rc[i].className = "recchip" + (rm ? " show " + rm : ""); rc[i].innerHTML = rt ? "<i></i>" + esc(rt) : ""; }
    // Only when something needs a look: a link lost for over 20 s, logs waiting to upload.
    var ecuDown = !replayLive() && settings.ecuAdapter !== "none" && snap.s.ecu && !/^(connected|demo|off|paused|in use|released)/.test(snap.s.ecu);
    var ohDown = !replayLive() && settings.ohEnabled === "1" && snap.s.oh && !/^(connected|demo|off)/.test(snap.s.oh);
    var nowMs = Date.now();
    linkDown.ecu = ecuDown ? linkDown.ecu || nowMs : 0; linkDown.oh = ohDown ? linkDown.oh || nowMs : 0;
    if (!(commonTicks++ % 10) && typeof B.logState === "function") { var lsu = logState(); upWaiting = lsu.paired && lsu.pending > 0 ? lsu.pending : 0; }
    setChips(".chip-ecu", linkDown.ecu && nowMs - linkDown.ecu >= LINK_GRACE ? "ECU" : "", "ECU link: " + (snap.s.ecu || ""));
    setChips(".chip-oh", linkDown.oh && nowMs - linkDown.oh >= LINK_GRACE ? "AWD" : "", "OpenHaldex link: " + (snap.s.oh || ""));
    setChips(".chip-up", upWaiting ? "↑" + upWaiting : "", upWaiting + " logs waiting to upload");
    var amb = document.querySelectorAll(".amb"), a = snap.v.ambientBar;
    for (i = 0; i < amb.length; i++) amb[i].textContent = a !== undefined ? fmt("bar", a, 3) : "";
    fitHeader();
    renderReplay();
  }

  // ---------- replay a real log (#1301): the REPLAY badge on every screen, the control bar and the log picker ----------
  var rpShowUntil = 0, rpHidden = false, rpPrev = "", rpDrag = false;
  var RP_NOBAR = /[?&]rphide/.test(location.search);   // ?rphide: replay without its bar (README screenshots)
  function replayLive() { var r = snap.replay; return !!r && (r.state === "playing" || r.state === "paused"); }
  function mmss(ms) { var x = Math.max(0, Math.floor((ms || 0) / 1000)); return Math.floor(x / 60) + ":" + pad2(x % 60); }
  function replayLine() {
    var r = snap.replay;
    if (!r || r.state === "none") return r && r.why ? r.why : "no log chosen";
    return (r.name || "log") + " · " + (r.why || (r.state === "playing" ? "playing" : r.state === "paused" ? "paused" : "stopped"));
  }
  function rpBarOn() { rpShowUntil = Date.now() + 6000; rpHidden = false; }
  function renderReplay() {
    var r = snap.replay, st = r ? r.state : "", live = replayLive(), i;
    var txt = live ? "REPLAY" + (st === "paused" ? " ❚❚" : "") : st === "stopped" ? "REPLAY stopped" : st === "none" ? "Replay: pick a log" : "";
    var cls = "rpl" + (live ? " on" : " idle");
    var ch = document.querySelectorAll(".rpl");
    for (i = 0; i < ch.length; i++) { if (ch[i].textContent !== txt) ch[i].textContent = txt; ch[i].className = cls; ch[i].style.display = txt ? "block" : "none"; }
    if (st !== rpPrev) {
      if (live && rpPrev !== "playing" && rpPrev !== "paused") rpBarOn();   // just started: show the controls a moment
      if (st === "stopped" || st === "paused") rpHidden = false;
      rpPrev = st;
    }
    var bar = $("rpbar");
    var show = !!r && st !== "none" && !modalOpen() && !rpHidden && !RP_NOBAR && (rpDrag || Date.now() < rpShowUntil || st !== "playing");
    if (bar.hidden !== !show) bar.hidden = !show;
    if (!show) return;
    $("rp-play").textContent = st === "playing" ? "❚❚" : "▶";
    $("rp-name").textContent = (r.name || "") + (r.format ? " · " + r.format : "");
    $("rp-time").textContent = mmss(r.pos) + " / " + mmss(r.dur);
    var pc = r.dur ? Math.min(100, 100 * r.pos / r.dur) : 0;
    $("rp-fill").style.width = pc.toFixed(2) + "%";
    $("rp-knob").style.left = pc.toFixed(2) + "%";
    $("rp-speed").textContent = (r.speed === 0.5 ? "½" : r.speed) + "×";
    $("rp-loop").className = "btn" + (r.loop ? " on" : "");
    $("rp-why").textContent = r.why || "";
    $("rp-why").style.display = r.why ? "block" : "none";
  }
  function rpAct(f) { return function (e) { e.stopPropagation(); rpBarOn(); f(); tick(); }; }
  $("rp-play").onclick = rpAct(function () {
    var r = snap.replay || {};
    if (r.state === "playing") B.replayPause();
    else B.replayPlay();   // why not (if not) shows on the bar from the next snapshot
  });
  $("rp-speed").onclick = rpAct(function () {
    var sp = [0.5, 1, 2, 4], cur = (snap.replay || {}).speed || 1;
    B.replaySpeed(sp[(sp.indexOf(cur) + 1) % sp.length]);
  });
  $("rp-loop").onclick = rpAct(function () { B.replayLoop(!(snap.replay || {}).loop); });
  $("rp-log").onclick = rpAct(openReplayPicker);
  $("rp-close").onclick = rpAct(function () {
    B.replayClose();
    B.setSetting("demo", "0"); settings.demo = "0";
    if (current === "settings") renderSettings();
  });
  (function () {
    var tr = $("rp-track");
    function seek(e) {
      var r = snap.replay, q = tr.getBoundingClientRect();
      if (!r || !r.dur || !q.width) return;
      B.replaySeek(Math.max(0, Math.min(1, (e.clientX - q.left) / q.width)) * r.dur);
      rpBarOn();
    }
    tr.addEventListener("pointerdown", function (e) { rpDrag = true; seek(e); try { tr.setPointerCapture(e.pointerId); } catch (x) {} });
    tr.addEventListener("pointermove", function (e) { if (rpDrag) seek(e); });
    tr.addEventListener("pointerup", function () { rpDrag = false; });
    tr.addEventListener("pointercancel", function () { rpDrag = false; });
  })();
  function onReplayChip(e) {
    e.stopPropagation();
    var r = snap.replay;
    if (!r || r.state === "none") { openReplayPicker(); return; }
    if (!$("rpbar").hidden) { rpHidden = true; rpShowUntil = 0; } else rpBarOn();
    renderReplay();
  }

  var rpLogs = [];
  function openReplayPicker() {
    rpPickList(null, "Looking for logs on s1-logs…");
    if (typeof B.replayLogs === "function") B.replayLogs();
  }
  function rpPickList(logs, text) {
    rpLogs = logs || [];
    var h = '<div class="row" id="rp-file">Open a file…<span class="sub">S1 Dash or SimosTools CSV</span><span class="chev">›</span></div>' +
      '<div class="row" id="rp-sample">Sample log<span class="sub">made up, 45 s</span><span class="chev">›</span></div>' +
      rpLogs.map(function (l, i) {
        var bits = [mmss((l.duration_s || 0) * 1000), (l.n_pulls || 0) + (l.n_pulls === 1 ? " pull" : " pulls")];
        if (l.tune) bits.push(l.tune);
        return '<div class="row" data-rplog="' + i + '">' + esc(l.started_at ? when(l.started_at) : l.filename) +
          '<span class="sub">' + esc(bits.join(" · ")) + '</span><span class="chev">›</span></div>';
      }).join("");
    openModal(rpLogs.length ? "Replay a log · newest first" : "Replay a log", text, h, null, null);
    $("rp-file").onclick = function () { closeModal(); B.replayOpenFile(); };
    $("rp-sample").onclick = function () {
      openModal("Replay a log", "Loading the sample…", "", null, null);
      replaySample(function (txt) { window.replayChanged(!txt ? "The sample log didn't load" : typeof B.replayOpenText === "function" ? B.replayOpenText(txt, "sample-replay.csv") : "Update S1 Dash for the sample"); });
    };
    var rows = document.querySelectorAll("#m-list [data-rplog]");
    for (var i = 0; i < rows.length; i++) rows[i].onclick = function () {
      var l = rpLogs[+this.getAttribute("data-rplog")];
      openModal("Replay a log", "Downloading " + l.filename + "…", "", null, null);
      B.replayOpenLog(l.id, l.filename);
    };
  }
  window.replayLogsResult = function (j) {
    if (!modalOpen() || !$("rp-file")) return;   // closed or moved on meanwhile
    var o = {};
    try { o = JSON.parse(j); } catch (e) {}
    var logs = o.logs || [];
    // With a list that pages, no line of text: the dialog wouldn't fit the screen with both.
    rpPickList(logs, o.error ? o.error : logs.length ? "" : "No logs on s1-logs yet");
  };
  /** A log was loaded (or not): "" or why not. */
  window.replayChanged = function (err) {
    if (err) { openModal("Can't replay that", err, "", null, null); return; }
    if (modalOpen() && $("m-title").textContent.indexOf("Replay a log") === 0) closeModal();
    settings.demo = "2";
    tick();
    rpBarOn();
    if (current === "settings") renderSettings();
  };

  function batState(x) { return x === undefined ? "" : x > 15 || x < 11.8 ? "alarm" : x > 14.8 || x < 12.2 ? "warn" : ""; }
  function batAlert() { try { return snap.s.bmAlert ? JSON.parse(snap.s.bmAlert) : null; } catch (e) { return null; } }
  function disMessage(v, s) {
    if (s.faultAlert && Date.now() - (+s.faultAlertAt || 0) < 15 * 60000) return ["alarm", esc(s.faultAlert.split(":")[0]) + "<br>new fault"];
    var ba = batAlert();
    if (ba) return [ba.level >= 2 ? "alarm" : "warn", esc(ba.text.split(":")[0]) + "<br>" + esc((ba.text.split(":")[1] || "").trim().split(",")[0])];
    var ta = tyreAlerts()[0];
    if (ta) return [ta.level >= 2 ? "alarm" : "warn", esc(ta.text.split(":")[0]) + "<br>" + esc((ta.text.split(":")[1] || "").trim().split(",")[0])];
    if (v.hxTempProt === 1) return ["alarm", "Haldex temp<br>protection active"];
    if (v.coolant !== undefined && v.coolant >= 110) return ["alarm", "Coolant hot<br>" + fmt("°C", v.coolant, 0)];
    if (v.oil !== undefined && v.oil >= 130) return ["alarm", "Oil hot<br>" + fmt("°C", v.oil, 0)];
    if (v.clutchWarn === 1) return ["alarm", "Clutch slipping<br>" + num(v.clutchSlip, 0) + " %"];
    if (v.clutchLoad !== undefined && v.clutchLoad >= 90) return ["alarm", "Clutch hot<br>estimate"];
    if (v.knockAvg !== undefined && v.knockAvg <= -3) return ["warn", "Knock<br>" + v.knockAvg.toFixed(1) + "°"];
    if (v.clutchLoad !== undefined && v.clutchLoad >= 70) return ["warn", "Clutch warm<br>estimate"];
    if (v.oil !== undefined && v.oil < 80) return ["", "Oil warming up<br>avoid full load"];
    if (replayLive()) return ["", ""];   // a replay: the car isn't connected, and that's expected
    if (settings.ohEnabled === "1" && s.oh && s.oh !== "connected" && s.oh !== "demo") return ["warn", "OpenHaldex<br>" + s.oh];
    if (settings.ecuAdapter !== "none" && s.ecu && s.ecu.indexOf("connected") !== 0 && s.ecu !== "demo") return ["warn", "ECU<br>" + s.ecu];
    return ["", ""];
  }

  function renderPerf() {
    var v = snap.v, s = snap.s;
    function tgt(slot) { var m = DIAL_METRICS[dialKey(slot)], x = cv(m, m.val(v)); return x === undefined || x === null ? -1e9 : x; } // -1e9 = rests at the stop
    targets.L.m = tgt("dialL"); targets.L.s = tgt("dialLs");
    targets.R.m = tgt("dialR"); targets.R.s = tgt("dialRs");
    var pk = snap.peak > 0.05 ? P(snap.peak) : null;
    targets.L.pk = dialKey("dialL") === "boost" ? pk : null;
    targets.R.pk = dialKey("dialR") === "boost" ? pk : null;
    sweepTargets();
    var ovp = overrides();
    $("d-mode").textContent = ovp.forced >= 0 ? MODES[ovp.forced] : v.hxMode !== undefined ? MODES[v.hxMode] || "--" : "--";
    $("d-lock").textContent = ovp.forced >= 0 ? "forced · " + ovp.by : "lock " + num(v.hxLock, 0) + " %";
    var rear = document.querySelectorAll("#perf .rear"), op = v.hxLock !== undefined ? 0.25 + 0.75 * Math.min(100, v.hxLock) / 100 : 0.25;
    for (var i = 0; i < rear.length; i++) rear[i].setAttribute("opacity", op.toFixed(2));
    renderPerfTyres();
    for (var ci = 0; ci < 4; ci++) {
      var c = CENTRE[centreKey(ci)];
      $("d-k" + (ci + 1)).textContent = c[0];
      $("d-v" + (ci + 1)).textContent = c[2](v);
    }
    // The bar under line 4 shows a percentage (clutch load by default), coloured like the clutch warning.
    var c4 = CENTRE[centreKey(3)], pct = c4[3] ? v[c4[3]] : undefined, cb = $("d-clutchbar");
    cb.parentNode.style.display = c4[3] ? "" : "none";
    cb.style.width = (pct !== undefined ? Math.min(100, Math.max(0, pct)) : 0) + "%";
    cb.parentNode.className = "cbar " + (c4[3] === "clutchLoad" && pct !== undefined ? clutchState(pct) : "");
    var m = disMessage(v, s);
    $("d-msg").className = "msg " + m[0];
    $("d-msg").innerHTML = m[1];
    if ($("perf-stats").className.indexOf("on") >= 0) updateTiles("perf-tiles");
    renderDisPages();
  }

  // ---------- centre display pages: car, navigation, media ----------
  // Like the S1's own cluster: the next turn takes the display about 1 km before it and gives it
  // back after; a new track shows for a few seconds. A tap (or OK on the highlight) changes page;
  // with only the car page, a tap opens All-wheel drive as before.
  var NAV_TAKE_M = 1000, MEDIA_POP_MS = 6000;
  var dis = { user: "car", shown: "car", popUntil: 0, track: "", navDone: "", navAuto: false, artKey: "", media: null, nav: null };
  // Bridge calls must stay bound to B: Android's WebView refuses a Java method called on its own ("non-injected object").
  function parseOr(name) { try { var x = B[name](); return x ? JSON.parse(x) : null; } catch (e) { return null; } }
  function disPages() {
    dis.nav = settings.disNav === "1" && typeof B.navInfo === "function" ? parseOr("navInfo") : null;
    dis.media = settings.disMedia === "1" && typeof B.nowPlaying === "function" ? parseOr("nowPlaying") : null;
    var p = ["car"];
    if (dis.nav) p.push("nav");
    if (dis.media) p.push("media");
    return p;
  }
  function disChoose(pages) {
    var now = Date.now(), n = dis.nav, m = dis.media;
    // A turn that's close takes the display, once per turn: tapping away from it is respected.
    var turnKey = n ? n.instruction : "";
    var close = n && n.meters >= 0 && n.meters <= NAV_TAKE_M;
    if (close && dis.navDone !== turnKey) dis.navAuto = true;
    if (!close) { dis.navAuto = false; dis.navDone = ""; } // past the turn (or none): the next one may take the display
    if (dis.navAuto && pages.indexOf("nav") >= 0) return "nav";
    // A new track shows briefly (not on the first song after starting).
    var track = m ? m.title + "|" + m.artist : "";
    if (track && dis.track && track !== dis.track && settings.disMediaPop === "1") dis.popUntil = now + MEDIA_POP_MS;
    dis.track = track || dis.track;
    if (now < dis.popUntil && pages.indexOf("media") >= 0) return "media";
    return pages.indexOf(dis.user) >= 0 ? dis.user : "car";
  }
  var TURNS = {
    straight: '<path d="M50 92V30" fill="none" stroke="#f4f4f4" stroke-width="10"/><path d="M28 36L50 10l22 26z" fill="#f4f4f4"/>',
    right: '<path d="M38 92V52c0-8 5-13 13-13h20" fill="none" stroke="#f4f4f4" stroke-width="10" stroke-linejoin="round"/><path d="M66 20l22 19-22 19z" fill="#f4f4f4"/>',
    "slight-right": '<path d="M42 92V62c0-9 3-15 9-21l15-15" fill="none" stroke="#f4f4f4" stroke-width="10"/><path d="M84 12l-4 32-28-28z" fill="#f4f4f4"/>',
    "sharp-right": '<path d="M36 92V34c0-12 12-16 20-6l14 18" fill="none" stroke="#f4f4f4" stroke-width="10"/><path d="M84 66l-30-2 22-24z" fill="#f4f4f4"/>',
    uturn: '<path d="M66 92V42c0-14-9-22-22-22S22 28 22 42v16" fill="none" stroke="#f4f4f4" stroke-width="10"/><path d="M4 54h36L22 80z" fill="#f4f4f4"/>',
    roundabout: '<circle cx="50" cy="44" r="16" fill="none" stroke="#f4f4f4" stroke-width="8"/><path d="M50 92V60" fill="none" stroke="#f4f4f4" stroke-width="10"/><path d="M62 32l12-12" fill="none" stroke="#f4f4f4" stroke-width="10"/><path d="M86 8l-4 26-22-22z" fill="#f4f4f4"/>',
    arrive: '<path d="M50 92C36 70 26 58 26 44a24 24 0 0 1 48 0c0 14-10 26-24 48z" fill="#f4f4f4"/><circle cx="50" cy="44" r="9" fill="#000"/>'
  };
  function turnSvg(t) {
    var left = /left/.test(t), k = t.replace("left", "right");
    var g = TURNS[k] || TURNS.straight;
    return left ? '<g transform="translate(100 0) scale(-1 1)">' + g + "</g>" : g;
  }
  function mmss(ms) { if (!(ms >= 0)) return ""; var s = Math.floor(ms / 1000); return Math.floor(s / 60) + ":" + pad2(s % 60); }
  var PLAY = '<svg viewBox="0 0 24 24"><path d="M7 5l12 7-12 7z" fill="#f4f4f4"/></svg>', PAUSE = '<svg viewBox="0 0 24 24"><path d="M7 5h3v14H7zM14 5h3v14h-3z" fill="#f4f4f4"/></svg>';
  function renderDisPages() {
    var pages = disPages(), page = disChoose(pages), el = $("dis");
    if (page !== dis.shown) {
      ["car", "nav", "media"].forEach(function (p) { $("pg-" + p).hidden = p !== page; });
      dis.shown = page;
    }
    el.className = "dis" + (pages.length > 1 ? " multi" : "");
    var dots = pages.length > 1 ? pages.map(function (p) { return "<i" + (p === page ? ' class="on"' : "") + "></i>"; }).join("") : "";
    if ($("dis-dots").innerHTML !== dots) $("dis-dots").innerHTML = dots;
    if (page === "nav" && dis.nav) {
      var n = dis.nav;
      $("n-app").textContent = n.app || "";
      var svg = turnSvg(n.turn || "straight");
      if ($("n-arrow").getAttribute("data-t") !== n.turn) { $("n-arrow").innerHTML = svg; $("n-arrow").setAttribute("data-t", n.turn); }
      $("n-dist").textContent = n.dist || "";
      $("n-instr").textContent = n.instruction || "";
      $("n-eta").innerHTML = n.eta ? "ETA <b>" + esc(n.eta) + "</b>" : "";
      $("n-remain").textContent = (n.remain || "").split(" · ").pop();
    }
    if (page === "media" && dis.media) {
      var m = dis.media;
      $("p-app").textContent = m.app || "";
      $("p-title").textContent = m.title;
      $("p-artist").textContent = m.artist || "";
      if (m.art !== dis.artKey) {
        dis.artKey = m.art;
        var a = typeof B.mediaArt === "function" ? B.mediaArt() : "";
        $("p-art").src = a || ""; $("p-art").style.display = a ? "" : "none"; $("p-noart").style.display = a ? "none" : "";
      }
      var tg = m.playing ? PAUSE : PLAY;
      if ($("p-toggle").getAttribute("data-p") !== String(m.playing)) { $("p-toggle").innerHTML = tg; $("p-toggle").setAttribute("data-p", String(m.playing)); }
      var known = m.dur > 0 && m.pos >= 0;
      $("p-prog").style.width = known ? Math.min(100, 100 * m.pos / m.dur) + "%" : "0";
      $("p-pos").textContent = known ? mmss(m.pos) : "";
      $("p-dur").textContent = known ? mmss(m.dur) : "";
    }
  }
  $("dis").onclick = function (e) {
    var mc = e.target.closest ? e.target.closest("[data-mc]") : null;
    if (mc) { e.stopPropagation(); if (B.mediaControl) B.mediaControl(mc.getAttribute("data-mc")); return; }
    var pages = disPages();
    if (pages.length < 2) { go("awd"); return; }
    var i = pages.indexOf(dis.shown);
    if (dis.shown === "nav" && dis.nav) dis.navDone = dis.nav.instruction; // tapped away: leave this turn alone
    dis.navAuto = false; dis.popUntil = 0;
    dis.user = pages[(i + 1) % pages.length];
    renderDisPages();
  };

  // OpenHaldex never answers POST /api/mode, so the only sign a tap worked is the mode it reports next.
  var modePending = null;
  function modeNote() {
    if (snap.s.oh === "demo") { modePending = null; return ""; }
    if (snap.s.ohDisabled === "1") return "OpenHaldex has Disable controller on in its settings, so it ignores modes from here. Its own button still works.";
    if (!modePending) return "";
    var age = Date.now() - modePending.t;
    if (snap.v.hxMode === modePending.mode || age > 10000) { modePending = null; return ""; }
    if (age < 2500) return "";
    if (modePending.mode === 0 && snap.s.ohStandalone === "1") return "OpenHaldex is in standalone mode, where Stock isn't a mode: it keeps the last one.";
    if (snap.s.oh !== "connected") return "Not connected to OpenHaldex (" + (snap.s.oh || "--") + "). Is this device on its Wi-Fi?";
    return "OpenHaldex didn't take " + MODES[modePending.mode] + ".";
  }

  /** The Haldex's own state as OpenHaldex reports it (#1508): "OK", or what's wrong. */
  function haldexHealth(v) {
    var bad = [];
    if (v.hxLimp === 1) bad.push("limp");
    if (v.hxWarnFault === 1) bad.push("fault");
    if (v.hxAwdLamp === 1) bad.push("lamp");
    if (v.hxTempProt === 1) bad.push("too hot");
    if (bad.length) return bad.join(", ");
    if (v.hxFaultStored === 1) return "OK, codes stored";
    return v.hxLimp === undefined && v.hxTempProt === undefined ? "--" : "OK";
  }
  function renderAwd() {
    var v = snap.v, rows = $("modes").children;
    var note = modeNote(), el = $("a-modenote");
    el.textContent = note;
    el.style.display = note ? "" : "none";
    for (var i = 0; i < MODES.length; i++) {
      var on = v.hxMode === i;
      rows[i].className = "row" + (on ? " sel" : "");
      rows[i].firstChild.className = "radio" + (on ? " on" : "");
    }
    $("a-lock").textContent = num(v.hxLock, 0) + " %";
    $("a-lockbar").style.width = (v.hxLock !== undefined ? Math.min(100, v.hxLock) : 0) + "%";
    $("a-target").textContent = num(v.hxLockTarget, 0) + " %";
    // Live Diagnostics gives the clutch's own sensor; without it, the Haldex's temperature from its CAN messages (#1508).
    $("a-clutch").textContent = v.hxClutchTemp === undefined && v.hxTemp !== undefined ? fmt("°C", v.hxTemp, 0) + " (CAN)" :
      v.hxClutchTemp === undefined && v.hxModuleTemp === undefined ? "--" : (v.hxClutchTemp === undefined ? "--" : num(conv("°C", v.hxClutchTemp, 0)[0], 0)) + " / " + fmt("°C", v.hxModuleTemp, 0);
    $("a-volts").textContent = num(v.hxVolts, 1) + " V";
    $("a-prot").textContent = haldexHealth(v);
    $("a-prot").style.color = /limp|fault|lamp|too hot/.test($("a-prot").textContent) ? "#ff6b74" : "";
    var sl = snap.s.ohSleep, thr = v.ohWakeThr, fps = v.hxBusFps;
    $("a-sleep").textContent = (fps !== undefined ? Math.round(fps) : "--") + " / " + (!sl ? "--" : sl === "off" ? "never" : (thr !== undefined ? Math.round(thr) : "?") + " fps");
    $("a-sleep").style.color = sl && sl !== "off" && fps !== undefined && thr !== undefined && fps < thr * 1.15 ? "#ff6b74" : "";
    $("a-oh").textContent = snap.s.oh || "--";
    // Haldex voltage / temps come from OpenHaldex's live diagnostics, which the firmware ships switched off.
    var dn = $("a-diag"), dmsg = "";
    if (snap.s.oh === "connected" && v.hxVolts === undefined && v.hxClutchTemp === undefined) {
      if (snap.s.ohDiagTool === "1") dmsg = "Haldex data paused: VCDS or SimosTools is using it";
      else if (snap.s.ohLiveDiag === "0") dmsg = 'Live Diagnostics is off in OpenHaldex<span class="btn" id="a-diag-on" style="white-space:nowrap;margin-left:auto">Turn on</span>';
      else if (snap.s.ohLiveDiag === "1") dmsg = "Live Diagnostics on, no Haldex reply yet";
    }
    if (dn.getAttribute("data-msg") !== dmsg) {
      dn.setAttribute("data-msg", dmsg); dn.innerHTML = dmsg; dn.style.display = dmsg ? "" : "none";
      if ($("a-diag-on")) $("a-diag-on").onclick = function () {
        openModal("Turn on Live Diagnostics?", "OpenHaldex will poll the Haldex over its diagnostic channel for voltage, temperatures and clutch current. Turn it off in OpenHaldex before using VCDS on the Haldex.", "", "Turn on",
          function () { B.ohLiveDiag(true); });
      };
    }
    var ova = overrides();
    $("a-ovr").textContent = ova.forced >= 0 ? ova.by : "none";
    var cw = cfgWarning(), cn = $("a-cfg"), cmsg = cw ? "OpenHaldex settings changed since the backup" + '<span class="btn" id="a-cfg-go" style="white-space:nowrap;margin-left:auto">Fix…</span>' : "";
    if (cn.getAttribute("data-msg") !== cmsg) {
      cn.setAttribute("data-msg", cmsg); cn.innerHTML = cmsg; cn.style.display = cmsg ? "" : "none";
      if ($("a-cfg-go")) $("a-cfg-go").onclick = function (e) { e.stopPropagation(); showCfgWarning(); };
    }
  }

  // ---------- Battery (BM6 monitor) ----------
  var batShown = false;
  function chart(vals, ref, refLabel) {
    if (!vals || vals.length < 2) return "";
    var lo = Math.min.apply(null, vals.concat([ref])) - 0.15, hi = Math.max.apply(null, vals.concat([ref])) + 0.1, W = 600, H = 120;
    function y(v) { return (H - 4 - (v - lo) / (hi - lo) * (H - 8)).toFixed(1); }
    var pts = vals.map(function (v, i) { return (i * W / (vals.length - 1)).toFixed(1) + "," + y(v); }).join(" ");
    return '<svg viewBox="0 0 ' + W + " " + H + '" preserveAspectRatio="none"><line class="ref" x1="0" x2="' + W + '" y1="' + y(ref) + '" y2="' + y(ref) + '"/><polyline class="line" points="' + pts + '"/></svg>' +
      '<div class="t"><span>' + esc(refLabel) + "</span><span>" + Math.min.apply(null, vals).toFixed(2) + " – " + Math.max.apply(null, vals).toFixed(2) + " V</span></div>";
  }
  // Minutes under an hour (35 min was rounding up to "1 h ago"), then hours, then days.
  function ago(sec) { if (sec < 3600) return Math.min(59, Math.max(0, Math.round(sec / 60))) + " min ago"; var h = Math.round(sec / 3600); return h < 48 ? h + " h ago" : Math.round(h / 24) + " days ago"; }
  function hrs(sec) { var m = Math.round(sec / 60); return Math.floor(m / 60) + " h " + pad2(m % 60) + " min"; }
  function renderBatteryNow() {
    var v = snap.v, el = $("bat-now");
    if (!el) return;
    el.className = "bat-now " + batState(v.bmVolts);
    $("bat-v").innerHTML = v.bmVolts !== undefined ? v.bmVolts.toFixed(2) + "<small>V</small>" : "--<small>V</small>";
    $("bat-soc").textContent = v.bmSoc !== undefined ? v.bmSoc.toFixed(0) + " %" : "--";
    $("bat-temp").textContent = v.bmTemp !== undefined ? fmt("°C", v.bmTemp, 0) : "--";
    $("bat-mode").textContent = v.bmVolts === undefined ? "--" : v.bmCharging === 1 || v.bmVolts >= 13.2 ? "charging" : "resting";
    var a = batAlert(), al = $("bat-alert");
    al.style.display = a ? "" : "none"; al.textContent = a ? a.text : "";
    $("bat-status").textContent = "Monitor: " + (snap.s.bm6 || "--");
  }
  function renderBattery() {
    batShown = true;
    var o = {};
    try { o = JSON.parse(B.bmInfo ? B.bmInfo() : "{}"); } catch (e) {}
    var now = Date.now() / 1000, h = '<div class="bat-now" id="bat-now"><div class="v" id="bat-v"></div>' +
      '<div class="bk">charge <b id="bat-soc"></b></div><div class="bk">temp <b id="bat-temp"></b></div><div class="bk"><b id="bat-mode"></b></div></div>' +
      '<div class="row alert" id="bat-alert" style="display:none"></div>';
    if (o.rest) {
      var r = o.rest, good = r.volts >= 12.6;
      h += '<div class="bat-chart"><div class="t">' + (r.ongoing ? "Parked now" : "Last park") + ": resting " + r.volts.toFixed(2) + " V" +
        "<span>" + hrs(r.to - r.from) + (r.ongoing ? "" : ", ended " + ago(now - r.to)) + (good ? "" : " · below 12.6 V: weak or not fully charged") + "</span></div>" +
        chart(r.curve, 12.6, "12.6 V = healthy at rest") + "</div>";
    } else h += '<div class="row dim">No overnight history yet. The monitor keeps a reading every 2 minutes; S1 Dash reads them when it connects.</div>';
    if (o.crank) {
      var c = o.crank;
      var cv = B.crankVerdict ? B.crankVerdict(c.min) : "";
      h += '<div class="bat-chart"><div class="t">Last start: lowest ' + c.min.toFixed(2) + ' V <span class="verdict ' + cv + '">' + cv + "</span><span>" + ago(now - c.at) + "</span></div>" +
        chart(c.curve, 9.6, "9.6 V = weak battery while cranking") + "</div>";
      if (o.cranks && o.cranks.length > 1) h += '<div class="row">Recent starts<span class="val">' + o.cranks.slice().reverse().map(function (x) { return x.min.toFixed(2) + " V"; }).join(" · ") + "</span></div>";
    }
    h += '<div class="bat-tabs" id="bat-tabs"><span data-br="day">Day</span><span data-br="week">Week</span><span data-br="month">Month</span></div><div class="bat-chart" id="bat-hist"></div>';
    h += '<div class="row" id="bat-ctest">Charging test<span class="val">' + esc(lastChargeTest()) + '</span><span class="btn">Start</span></div>';
    h += '<div class="row dim">History<span class="val">' + (o.records ? o.records + " readings" + (o.lastRead ? ", read " + ago(now - o.lastRead) : "") : "none yet") + "</span></div>";
    $("bat-list").innerHTML = h;
    var tabs = document.querySelectorAll("#bat-tabs [data-br]");
    for (var ti = 0; ti < tabs.length; ti++) tabs[ti].onclick = function () { batRange = this.getAttribute("data-br"); renderBatHistory(); };
    renderBatHistory();
    $("bat-ctest").onclick = chargeTest;
    renderBatteryNow();
  }

  // ---------- Tyres (#982): a USB TPMS receiver, here or on the head unit ----------
  var TYRES = [["FL", "Front left"], ["FR", "Front right"], ["RL", "Rear left"], ["RR", "Rear right"]];
  function tyreState(x) { return x === 2 ? "alarm" : x === 1 ? "warn" : ""; }
  function tyreAlerts() { try { return snap.s.tpmsAlerts ? JSON.parse(snap.s.tpmsAlerts) : []; } catch (e) { return []; } }
  function tyreAge(sec) { return sec === undefined ? "" : sec < 60 ? Math.round(sec) + " s ago" : sec < 3600 ? Math.round(sec / 60) + " min ago" : Math.round(sec / 3600) + " h ago"; }
  /** The Car menu's line: the worst alert, else the four pressures. */
  function tyreLine() {
    var a = tyreAlerts()[0], v = snap.v;
    if (a) return TYRES[a.wheel][0] + " " + (a.text.split(":")[0].replace(/^Tyre \w+ \w+ ?/, "") || (a.text.split(":")[1] || "").trim());
    var ps = TYRES.map(function (t) { return v["tpms" + t[0]]; });
    if (ps.every(function (x) { return x === undefined; })) return "";
    var c = conv("kPag", 0, 1)[1];
    return ps.map(function (x) { var k = conv("kPag", x, 1); return num(k[0], k[2]); }).join(" ") + " " + c;
  }
  /** Each wheel's worst level, 0 / 1 (warn) / 2 (alarm), from its state and the live alerts (low, high, hot, leak). */
  function tyreLevels() {
    var v = snap.v, lv = TYRES.map(function (t) { var x = v["tpmsS" + t[0]]; return x === 1 || x === 2 ? x : 0; });
    tyreAlerts().forEach(function (a) { if (a.wheel >= 0 && a.wheel < 4) lv[a.wheel] = Math.max(lv[a.wheel], a.level || 1); });
    return lv;
  }
  /** The four pressures as a 2x2 square laid out like the car's corners (FL FR over RL RR); big adds each tyre's temperature. */
  function tyreSquare(big) {
    var v = snap.v;
    if (TYRES.every(function (t) { return v["tpms" + t[0]] === undefined; })) return "";
    var lv = tyreLevels();
    return '<span class="tsq' + (big ? " big" : "") + '">' + TYRES.map(function (t, i) {
      var k = conv("kPag", v["tpms" + t[0]], 1), tc = v["tpmsT" + t[0]];
      return '<span class="tq ' + tyreState(lv[i]) + '"><i>' + t[0] + "</i>" + num(k[0], k[2]) +
        (big && tc !== undefined ? "<small>" + num(T(tc), 0) + "°</small>" : "") + "</span>";
    }).join("") + "</span>";
  }
  /** Pressures beside the wheels of the Performance car, coloured when a tyre is low, high or hot. */
  function renderPerfTyres() {
    var box = $("d-tyres"), sq = settings.perfTyres !== "0" && TYRES.some(function (t) { return snap.v["tpms" + t[0]] !== undefined; });
    box.style.display = sq ? "" : "none";
    if (!sq) return;
    var lv = tyreLevels();
    TYRES.forEach(function (t, i) {
      var el = $("d-tp" + t[0]), k = conv("kPag", snap.v["tpms" + t[0]], 1);
      el.textContent = num(k[0], k[2]);
      el.className = "wp " + t[0].toLowerCase() + " " + tyreState(lv[i]);
    });
  }
  function buildTyres() {
    var h = "";
    TYRES.forEach(function (t) {
      h += '<div class="tw ' + t[0].toLowerCase() + '" id="tw-' + t[0] + '"><div class="pos">' + t[1] + '</div><div class="p">--</div>' +
        '<div class="t"></div><div class="age"></div><div class="flg"></div></div>';
    });
    // The car from above, its wheels coloured with the tyres' state.
    h += '<svg class="tcar" viewBox="0 0 120 250"><path class="body" d="M30 18 Q60 4 90 18 L96 60 L98 200 Q96 236 60 240 Q24 236 22 200 L24 60 Z"/>' +
      '<path class="glass" d="M34 70 Q60 60 86 70 L82 96 Q60 90 38 96 Z"/><path class="glass" d="M38 182 Q60 188 82 182 L84 200 Q60 208 36 200 Z"/>' +
      '<rect class="whl" id="tc-FL" x="8" y="42" width="14" height="38" rx="4"/><rect class="whl" id="tc-FR" x="98" y="42" width="14" height="38" rx="4"/>' +
      '<rect class="whl" id="tc-RL" x="8" y="168" width="14" height="38" rx="4"/><rect class="whl" id="tc-RR" x="98" y="168" width="14" height="38" rx="4"/></svg>';
    $("tyre-view").innerHTML = h;
  }
  function renderTyres() {
    var v = snap.v, s = snap.s, ids = [];
    try { ids = JSON.parse(s.tpmsIds || "[]"); } catch (e) {}
    if (!$("tw-FL")) buildTyres();
    TYRES.forEach(function (t, i) {
      var c = t[0], st = tyreState(v["tpmsS" + c]), p = conv("kPag", v["tpms" + c], 2), fl = v["tpmsB" + c] || 0;
      var el = $("tw-" + c);
      el.className = "tw " + c.toLowerCase() + " " + st;
      el.children[1].innerHTML = num(p[0], p[2]) + "<small>" + p[1] + "</small>";
      el.children[2].textContent = v["tpmsT" + c] !== undefined ? fmt("°C", v["tpmsT" + c], 0) : "";
      el.children[3].textContent = v["tpms" + c] === undefined ? (settings.tpmsSource === "off" && settings.demo !== "1" ? "" : "no reading yet") : tyreAge(v["tpmsA" + c]);
      var note = [fl & 1 ? "sensor battery low" : "", fl & 2 ? "leaking" : "", fl & 4 ? "no signal" : ""].filter(String).join(", ");
      el.children[4].innerHTML = (note ? '<div class="note">' + esc(note) + "</div>" : "") + (ids[i] ? "<div>ID " + esc(ids[i]) + "</div>" : "");
      $("tc-" + c).setAttribute("class", "whl " + (v["tpms" + c] === undefined ? "none" : st || "ok"));
    });
    var pu = function (k) { return fmt("kPag", parseFloat(settings[k]) || (k === "tpmsFront" ? 230 : 220), 2); };
    $("ty-front").textContent = pu("tpmsFront");
    $("ty-rear").textContent = pu("tpmsRear");
    $("ty-src").textContent = { usb: "USB receiver here", link: "head unit", sim: "simulated" }[settings.demo === "1" ? "sim" : settings.tpmsSource] || "off";
    var al = tyreAlerts(), h = "";
    if (!tyresOn()) h = '<div class="row dim">Set up in Settings › Tyres (TPMS)</div>';
    else if (!al.length) h = '<div class="row dim">' + (TYRES.some(function (t) { return v["tpms" + t[0]] !== undefined; }) ? "All four fine" : "No readings yet") + "</div>";
    al.slice(0, 3).forEach(function (a) { h += '<div class="row alert ' + (a.level >= 2 ? "alarm" : "") + '">' + esc(a.text) + "</div>"; });
    if (al.length > 3) h += '<div class="row dim">+' + (al.length - 3) + " more</div>";
    if ($("ty-alerts").innerHTML !== h) $("ty-alerts").innerHTML = h;
    $("tyre-status").textContent = s.tpms ? "Tyres: " + s.tpms : "";
  }

  // ---------- your car: paint, start-up, needle sweep, live lights ----------
  // Ideas from MMI customising (your car in your paint at start-up and in the main menu, a car that
  // shows brake lights and indicators), drawn here from scratch for the S1 rather than the MMI.
  var PAINTS = [["misano", "Misano Red", "#b3121c"], ["sepang", "Sepang Blue", "#203f8c"], ["daytona", "Daytona Grey", "#56595d"],
    ["nardo", "Nardo Grey", "#8b8e90"], ["glacier", "Glacier White", "#eceeef"], ["ibis", "Ibis White", "#f3f2ee"],
    ["mythos", "Mythos Black", "#141517"], ["phantom", "Phantom Black", "#1b1b1e"], ["vegas", "Vegas Yellow", "#e6c21b"]];
  var ROOFS = [["body", "Same as body", null], ["black", "Black", "#141517"], ["silver", "Ice Silver", "#c8cbcd"], ["grey", "Daytona Grey", "#56595d"], ["white", "White", "#eceeef"]];
  function pick(list, k) { for (var i = 0; i < list.length; i++) if (list[i][0] === k) return list[i]; return list[0]; }
  function shade(hex, f) { // f > 0 lighter, < 0 darker
    var n = parseInt(hex.slice(1), 16), c = [n >> 16, (n >> 8) & 255, n & 255].map(function (x) { return Math.round(f > 0 ? x + (255 - x) * f : x * (1 + f)); });
    return "#" + c.map(function (x) { return ("0" + x.toString(16)).slice(-2); }).join("");
  }
  var carN = 0;
  /**
   * Side view of an S1: a short, tall three-door hatch (3.98 m long, 2.47 m wheelbase, 1.42 m high),
   * with the A1 family's contrast roof arch from the A-pillar over the roof to the C-pillar. Front left.
   */
  // The parking brake as the cluster shows it: a red P in a circle between two arcs, on a dark disc so it reads on any paint.
  var PBRAKE_G = '<circle cx="24" cy="20" r="19.5" fill="rgba(0,0,0,.6)"/>' +
    '<circle cx="24" cy="20" r="11.5" fill="none" stroke="#ff2b3a" stroke-width="3"/>' +
    '<path d="M10.5 9.5A16 16 0 0 0 10.5 30.5M37.5 9.5A16 16 0 0 1 37.5 30.5" fill="none" stroke="#ff2b3a" stroke-width="3" stroke-linecap="round"/>' +
    '<text x="24" y="26" text-anchor="middle" fill="#ff2b3a" font-size="17" font-weight="700" font-family="sans-serif">P</text>';
  function carSide(sheen) {
    var id = "c" + (carN++), paint = pick(PAINTS, settings.carPaint)[2], roofC = pick(ROOFS, settings.carRoof)[2];
    var body = "M26 128C21 122 20 112 24 104C26 98 30 94 40 90L120 74L176 30C182 26 188 25 196 25L300 24C318 24 330 30 338 40L356 62C366 68 372 74 373 86L374 118C374 124 372 128 368 128L348 128A33 33 0 0 0 282 128L133 128A33 33 0 0 0 67 128Z";
    function wheel(x) {
      var sp = "";
      for (var i = 0; i < 5; i++) { var a = (i * 72 - 90) * Math.PI / 180; sp += '<line x1="' + x + '" y1="117" x2="' + (x + 17 * Math.cos(a)).toFixed(1) + '" y2="' + (117 + 17 * Math.sin(a)).toFixed(1) + '" stroke="#7c8084" stroke-width="4.5" stroke-linecap="round"/>'; }
      return '<circle cx="' + x + '" cy="117" r="27" fill="#141516"/><circle cx="' + x + '" cy="117" r="20" fill="url(#rim' + id + ')"/>' + sp +
        '<path d="M' + (x - 10) + ' 104a14 14 0 0 1 20 0" stroke="#1d1e20" stroke-width="5" fill="none"/><circle cx="' + x + '" cy="117" r="4.5" fill="#2a2c2f"/>';
    }
    return '<svg viewBox="0 0 400 150" width="400" height="150" class="car-live" xmlns="http://www.w3.org/2000/svg"><defs>' +
      '<linearGradient id="p' + id + '" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="' + shade(paint, 0.3) + '"/><stop offset=".5" stop-color="' + paint + '"/><stop offset="1" stop-color="' + shade(paint, -0.5) + '"/></linearGradient>' +
      '<linearGradient id="g' + id + '" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#454a51"/><stop offset="1" stop-color="#0d0e10"/></linearGradient>' +
      '<radialGradient id="rim' + id + '" cx="40%" cy="35%" r="70%"><stop offset="0" stop-color="#dfe2e4"/><stop offset="1" stop-color="#7d8186"/></radialGradient>' +
      '<linearGradient id="s' + id + '" x1="0" x2="1"><stop offset="0" stop-color="#fff" stop-opacity="0"/><stop offset=".5" stop-color="#fff" stop-opacity=".55"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></linearGradient>' +
      '<clipPath id="k' + id + '"><path d="' + body + '"/></clipPath></defs>' +
      '<ellipse cx="200" cy="143" rx="178" ry="5" fill="#000" opacity=".6"/>' +
      '<path d="' + body + '" fill="url(#p' + id + ')"/>' +
      // glass: the side window line rises towards the back
      '<path d="M134 74L178 37C182 34 186 33 192 33L292 33C306 33 318 37 326 44L338 60C339 63 337 65 334 65L140 76C134 77 131 76 134 74Z" fill="url(#g' + id + ')"/>' +
      '<rect x="234" y="33" width="5" height="38" fill="#0d0e10"/>' +
      // the roof arch: A-pillar, roof and C-pillar in the contrast colour (or the paint, a shade darker)
      '<path d="M120 76L176 30C182 26 188 25 196 25L300 24C318 24 330 30 338 40L357 64L347 66L330 45C322 36 310 32 296 32L192 32C186 32 182 34 178 37L132 76Z" fill="' + (roofC || shade(paint, -0.12)) + '"/>' +
      '<path d="M42 96L366 80" stroke="' + shade(paint, -0.4) + '" stroke-width="1.6" fill="none" opacity=".8"/>' +
      '<path d="M133 119L282 119L282 128L133 128Z" fill="#121315" opacity=".9"/>' +
      '<path d="M136 72l17 -6l2 9l-17 2z" fill="' + (roofC || shade(paint, -0.15)) + '"/>' +
      '<rect x="262" y="84" width="13" height="3" rx="1.5" fill="' + shade(paint, -0.35) + '"/>' +
      '<path d="M24 104L33 101L33 124L27 126Z" fill="#111214"/>' +
      '<path d="M30 95L74 88L72 97L34 102Z" fill="#dfe3e6"/><path d="M33 98L70 92" stroke="#9fd0ff" stroke-width="1.2" opacity=".8"/>' +
      '<rect class="ind" x="66" y="90" width="6" height="4" rx="1" fill="transparent"/>' +
      '<path class="tl" d="M352 68L372 76L372 88L350 81Z" fill="#6d0a12"/>' +
      '<rect class="ind" x="358" y="74" width="7" height="4" rx="1" fill="transparent"/>' +
      '<rect x="352" y="125" width="14" height="4" rx="2" fill="#3a3c3f"/>' +
      wheel(100) + wheel(315) +
      (sheen ? '<g clip-path="url(#k' + id + ')"><rect class="sheen" x="0" y="0" width="140" height="150" fill="url(#s' + id + ')"/></g>' : "") +
      '<g class="pbrake" transform="translate(340,98) scale(1.2)">' + PBRAKE_G + "</g>" +
      "</svg>";
  }
  // The picture of your car: the built-in S1 photo (recoloured to your paint), your own photo
  // (a cut-out on a transparent background looks best) or the drawing. Light spots on a photo glow
  // red with the brake and blink amber with the hazards; "f" spots (front indicators) only blink.
  var carPhotoUrl = "";
  try { carPhotoUrl = B.carPhoto ? B.carPhoto() : ""; } catch (e) {}
  var PHOTO_LIGHTS = [[2.9, 31.3], [89.4, 60.4, "f"]];
  function picMode() {
    var m = settings.carPicture || "photo";
    if (m === "own" && carPhotoUrl) return "own";
    return m === "drawn" || !window.S1_PHOTO ? "drawn" : "photo";
  }
  function photoLights() {
    if (picMode() === "photo") return PHOTO_LIGHTS;
    try { var a = JSON.parse(settings.carPhotoLights || "[]"); return a.length ? a : []; } catch (e) { return []; }
  }
  /** The built-in photo in your paint: the blue body panels take the chosen colour, the rest stays. Cached per paint. */
  var paintedPhoto = { key: "", url: "" };
  function photoInPaint(cb) {
    var hex = pick(PAINTS, settings.carPaint)[2];
    if (settings.carPaint === "sepang") { cb(window.S1_PHOTO); return; }
    var key = "1 " + hex;
    if (paintedPhoto.key === key) { cb(paintedPhoto.url); return; }
    try { var c = JSON.parse(localStorage.getItem("s1photo-paint") || "null"); if (c && c.key === key) { paintedPhoto = c; cb(c.url); return; } } catch (e) {}
    var img = new Image();
    img.onload = function () {
      var cv = document.createElement("canvas"); cv.width = img.width; cv.height = img.height;
      var g = cv.getContext("2d"); g.drawImage(img, 0, 0);
      var d = g.getImageData(0, 0, cv.width, cv.height), p = d.data;
      var n = parseInt(hex.slice(1), 16), T = hsl((n >> 16) / 255, ((n >> 8) & 255) / 255, (n & 255) / 255);
      var light = T[2] > 0.8, dark = T[2] < 0.15, grey = T[1] < 0.12;
      for (var i = 0; i < p.length; i += 4) {
        if (p[i + 3] === 0) continue;
        var c = hsl(p[i] / 255, p[i + 1] / 255, p[i + 2] / 255), hd = Math.abs(c[0] - 222);
        var s0 = light ? 0.07 : 0.18; // a light paint must reach the darker, greyer blues too or they show as specks
        if (hd > 38 || c[1] < s0) continue;
        var w = Math.min(1, (38 - hd) / 12) * Math.min(1, (c[1] - s0) / 0.15); // feather the edges of the paint
        var l = c[2], nl = light ? Math.min(0.96, T[2] - 0.04 + (l - 0.45) * 0.6) : dark ? T[2] + (l - 0.45) * 0.55 : T[2] + (l - 0.45) * 0.9;
        var rgb = rgbOf(T[0], grey ? T[1] : T[1] * Math.min(1, c[1] / 0.7), Math.max(0, Math.min(1, nl)));
        p[i] = p[i] + (rgb[0] * 255 - p[i]) * w; p[i + 1] = p[i + 1] + (rgb[1] * 255 - p[i + 1]) * w; p[i + 2] = p[i + 2] + (rgb[2] * 255 - p[i + 2]) * w;
      }
      g.putImageData(d, 0, 0);
      var url = cv.toDataURL("image/webp", 0.9);
      if (url.indexOf("data:image/webp") !== 0) url = cv.toDataURL("image/png");
      paintedPhoto = { key: key, url: url };
      try { localStorage.setItem("s1photo-paint", JSON.stringify(paintedPhoto)); } catch (e) {}
      cb(url);
    };
    img.onerror = function () { cb(window.S1_PHOTO); };
    img.src = window.S1_PHOTO;
  }
  function hsl(r, g, b) {
    var mx = Math.max(r, g, b), mn = Math.min(r, g, b), l = (mx + mn) / 2, h = 0, s = 0, d = mx - mn;
    if (d > 0) {
      s = d / (1 - Math.abs(2 * l - 1));
      h = mx === r ? ((g - b) / d) % 6 : mx === g ? (b - r) / d + 2 : (r - g) / d + 4;
      h = (h * 60 + 360) % 360;
    }
    return [h, s, l];
  }
  function rgbOf(h, s, l) {
    var c = (1 - Math.abs(2 * l - 1)) * s, x = c * (1 - Math.abs((h / 60) % 2 - 1)), m = l - c / 2, k = Math.floor(h / 60) % 6;
    var t = [[c, x, 0], [x, c, 0], [0, c, x], [0, x, c], [x, 0, c], [c, 0, x]][k];
    return [t[0] + m, t[1] + m, t[2] + m];
  }
  /** The picture for the start-up (sheen) or the menu, as HTML, handed to cb (the paint may take a moment). */
  function carPicture(sheen, cb) {
    var mode = picMode();
    if (mode === "drawn") { cb(carSide(sheen)); return; }
    function html(url) {
      var u = url.replace(/"/g, "%22");
      return '<div class="carphoto"><img alt="" src="' + u + '"><div class="car-live">' +
        photoLights().map(function (p) { return '<span class="lamp' + (p[2] === "f" ? " f" : "") + '" style="left:' + p[0] + "%;top:" + p[1] + '%"></span>'; }).join("") +
        '<span class="pbrake"><svg viewBox="0 0 48 40">' + PBRAKE_G + "</svg></span></div>" +
        (sheen ? '<div class="sheen" style="-webkit-mask-image:url(&quot;' + u + '&quot;);mask-image:url(&quot;' + u + '&quot;)"></div>' : "") + "</div>";
    }
    if (mode === "own") cb(html(carPhotoUrl));
    else photoInPaint(function (url) { cb(html(url)); });
  }
  window.carPhotoChanged = function (err) {
    if (err) { openModal("Your car photo", err, "", null, null); return; }
    try { carPhotoUrl = B.carPhoto() || ""; } catch (e) { carPhotoUrl = ""; }
    B.setSetting("carPhotoLights", "[]"); settings.carPhotoLights = "[]"; B.setSetting("carPhotoLamp", ""); settings.carPhotoLamp = "";
    if (carPhotoUrl) { B.setSetting("carPicture", "own"); settings.carPicture = "own"; }
    buildCars(); renderSettings();
    if (carPhotoUrl) markLights();
  };
  /** Tap the tail lights (and indicators) on your photo; tap a spot again to remove it. */
  function markLights() {
    var pts = photoLights();
    function draw() {
      $("ml-spots").innerHTML = pts.map(function (p, i) { return '<span class="spot" data-i="' + i + '" style="left:' + p[0] + "%;top:" + p[1] + '%"></span>'; }).join("");
      var sp = $("ml-spots").children;
      for (var i = 0; i < sp.length; i++) sp[i].onclick = function (e) { e.stopPropagation(); pts.splice(parseInt(this.getAttribute("data-i"), 10), 1); draw(); };
    }
    openModal("Mark the lights", "Tap your tail lights and indicators. They light up with the brake and the hazards.",
      '<div class="marklights" id="ml"><img alt="" src="' + carPhotoUrl.replace(/"/g, "%22") + '"><div id="ml-spots"></div></div>', "Save",
      function () { var v = JSON.stringify(pts); B.setSetting("carPhotoLights", v); settings.carPhotoLights = v; buildCars(); });
    $("ml").onclick = function (e) {
      var r = this.querySelector("img").getBoundingClientRect();
      var x = (e.clientX - r.left) / r.width * 100, y = (e.clientY - r.top) / r.height * 100;
      if (x < 0 || x > 100 || y < 0 || y > 100 || pts.length >= 8) return;
      pts.push([Math.round(x * 10) / 10, Math.round(y * 10) / 10]); draw();
    };
    draw();
  }
  /** Tap the headlight on your photo: the start-up begins there. Tap it again to take it off. */
  function lampSpot() { try { var a = JSON.parse(settings.carPhotoLamp || "null"); return a && a.length === 2 ? a : null; } catch (e) { return null; } }
  function markLamp() {
    var spot = lampSpot();
    function draw() { $("ml-spots").innerHTML = spot ? '<span class="spot" style="left:' + spot[0] + "%;top:" + spot[1] + '%"></span>' : ""; }
    openModal("Mark the headlight", "Tap the headlight nearest to you. The start-up begins there and lights it.",
      '<div class="marklights" id="ml"><img alt="" src="' + carPhotoUrl.replace(/"/g, "%22") + '"><div id="ml-spots"></div></div>', "Save",
      function () { var v = spot ? JSON.stringify(spot) : ""; B.setSetting("carPhotoLamp", v); settings.carPhotoLamp = v; });
    $("ml").onclick = function (e) {
      var r = this.querySelector("img").getBoundingClientRect(), x = (e.clientX - r.left) / r.width * 100, y = (e.clientY - r.top) / r.height * 100;
      if (x < 0 || x > 100 || y < 0 || y > 100) return;
      spot = spot && Math.abs(spot[0] - x) < 4 && Math.abs(spot[1] - y) < 6 ? null : [Math.round(x * 10) / 10, Math.round(y * 10) / 10];
      draw();
    };
    draw();
  }
  window.introLogoChanged = function (err) {
    if (err) { openModal("Your start-up logo", err, "", null, null); return; }
    renderSettings();
  };
  function introLogo() { try { return B.introLogo ? B.introLogo() || "" : ""; } catch (e) { return ""; } }
  function badgeSvg(sheen) {
    return '<svg viewBox="-12 -3 112 42" width="112" height="42">' + s1Badge(0, 0, 1) +
      (sheen ? '<g transform="skewX(-17)" clip-path="url(#s1clip)"><rect class="bsheen" x="-30" y="0" width="14" height="34" fill="url(#s1sheen)"/></g>' +
        '<defs><clipPath id="s1clip"><rect x="0" y="0" width="36" height="34"/></clipPath><linearGradient id="s1sheen"><stop offset="0" stop-color="#fff" stop-opacity="0"/><stop offset=".5" stop-color="#fff" stop-opacity=".55"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></linearGradient></defs>' : "") + "</svg>";
  }
  // Live: brake lights, hazards, handbrake (OpenHaldex), on every car picture.
  function renderLiveCars() {
    var v = snap.v, cls = "car-live" + (v.hxBrake === 1 ? " brake" : "") + (v.hxHazard === 1 ? " haz" : "") + (v.hxHandbrake === 1 ? " hand" : "");
    var els = document.querySelectorAll(".car-live");
    for (var i = 0; i < els.length; i++) if (els[i].getAttribute("class") !== cls) els[i].setAttribute("class", cls);
  }
  // ---------- Car page "Ring" style: your car in the middle, the menu round it, like the MMI's Car page ----------
  // A tap opens an item. Turning the knob (left/right keys, the wheel later) or dragging sideways moves the
  // highlight round the ring, and pressing opens it. Items and live values come from the Classic tiles, so the
  // two styles never differ in what they offer. Settings › Your car › Car page switches between them.
  var LK_ICON = {
    wifi: '<path d="M2.5 9a14 14 0 0 1 19 0M5.8 12.6a9.2 9.2 0 0 1 12.4 0M9 16.1a4.5 4.5 0 0 1 6 0"/><circle cx="12" cy="19.4" r=".8"/>',
    bluetooth: '<path d="M6.5 7.5l11 9L12 21V3l5.5 4.5-11 9"/>',
    hotspot: '<circle cx="12" cy="13" r="2"/><path d="M8.2 16.8a5.4 5.4 0 1 1 7.6 0M5.3 19.7a9.5 9.5 0 1 1 13.4 0"/>',
    relay: '<rect x="3" y="13" width="18" height="7" rx="1.5"/><path d="M7 16.5h.01M11 16.5h.01M17 13V9M14.2 7.3a4 4 0 0 1 5.6 0M12 5a7 7 0 0 1 10 0"/>'
  };
  var RING_ICON = {
    sport: '<circle cx="12" cy="13" r="8"/><path d="M12 13l4-3M12 5V3M9 3h6"/>',
    awd: '<circle cx="6" cy="6" r="2.5"/><circle cx="18" cy="6" r="2.5"/><circle cx="6" cy="18" r="2.5"/><circle cx="18" cy="18" r="2.5"/><path d="M8.5 6h7M8.5 18h7M12 6v12"/>',
    engine: '<path d="M4 10h3l2-2h6l2 2h2v6h-2l-2 2H9l-2-2H4z"/><path d="M2 12h2M20 13h2"/>',
    battery: '<rect x="3" y="7" width="18" height="12" rx="1.5"/><path d="M7 7V5M17 7V5M7 13h3M15.5 11.5v3M14 13h3"/>',
    tyres: '<circle cx="12" cy="12" r="9"/><circle cx="12" cy="12" r="4"/><path d="M12 3v3M12 18v3M3 12h3M18 12h3M5.6 5.6l2.1 2.1M16.3 16.3l2.1 2.1M5.6 18.4l2.1-2.1M16.3 7.7l2.1-2.1"/>',
    trips: '<path d="M12 21s-6-6.2-6-11a6 6 0 0 1 12 0c0 4.8-6 11-6 11z"/><circle cx="12" cy="10" r="2.2"/>',
    faults: '<path d="M3 9h2V7h7v2h3l2 2h2V9h2v7h-2v-2h-2v4h-4l-2 2H6l-1-2H3v-3H1v-3h2z"/>',
    logger: '<path d="M4 18l5-6 4 3 7-9"/><path d="M4 4v16h16"/>',
    tune: '<rect x="5" y="3" width="14" height="18" rx="1.5"/><path d="M9 8h6M9 12h6M9 16h3"/>',
    connect: LK_ICON.wifi,
    settings: '<circle cx="12" cy="12" r="3.2"/><path d="M12 2.5v3M12 18.5v3M2.5 12h3M18.5 12h3M5.3 5.3l2.1 2.1M16.6 16.6l2.1 2.1M5.3 18.7l2.1-2.1M16.6 7.4l2.1-2.1"/>',
    carplay: '<rect x="3" y="5" width="18" height="13" rx="2"/><path d="M10 9.5v5l4-2.5z"/>',
    update: '<path d="M12 3v12M7 10l5 5 5-5M4 20h16"/>'
  };
  var ringSel = 0, ringItems = [], ringSig = "", ringGeo = null;
  function ringRows() { return Array.prototype.slice.call(document.querySelectorAll("#menu .mgrid .row")).filter(function (e) { return e.style.display !== "none"; }); }
  function ringSigOf(rows) { return rows.map(function (e) { return e.id || e.getAttribute("data-go"); }).join(","); }
  function ringMode() { return settings.menuStyle === "ring"; }
  /** The corner soft keys swap sides so Back / Performance sit on the driver's side (right-hand drive: bottom right). */
  function applySide() { document.body.classList.toggle("rhd", settings.driveSide !== "lhd"); }

  function buildRing() {
    var menu = $("menu"), on = ringMode();
    menu.className = menu.className.replace(/\s*ringmenu\b/, "") + (on ? " ringmenu" : "");
    // In the ring the car in the middle goes back to Performance (in Classic it opens All-wheel drive).
    $("menu-car").setAttribute("data-go", on ? "perf" : "awd");
    // The ring sizes and places the car inline; Classic lays it out in CSS, so those have to go or the car lands on the tiles.
    if (!on) { var mc = $("menu-car").style; mc.width = mc.left = mc.top = ""; return; }
    if (!$("menu-ring")) {
      var r = document.createElement("div"); r.id = "menu-ring"; r.className = "ring";
      r.innerHTML = '<svg class="track"></svg><div class="ring-cap" id="ring-cap"><b></b><span></span></div>';
      menu.appendChild(r);
      // The ring layer lets taps through (soft keys, the car); its items and the drag are on the Car page itself.
      ringDrag(menu);
    }
    var rows = ringRows();
    ringSig = ringSigOf(rows);
    ringItems = rows.map(function (e) {
      var key = e.getAttribute("data-go") || (e.id === "m-carplay" ? "carplay" : e.id === "m-update" ? "update" : "");
      return { row: e, key: key, label: key === "update" ? "Update" : e.firstChild.textContent.replace(/ ↗$/, "").trim() };
    });
    if (ringSel >= ringItems.length) ringSel = 0;
    var m = /[?&]ringSel=(\w+)/.exec(location.search);
    if (m) ringItems.forEach(function (it, i) { if (it.key === m[1]) ringSel = i; });
    var r2 = $("menu-ring");
    Array.prototype.slice.call(r2.querySelectorAll(".ritem")).forEach(function (x) { x.remove(); });
    ringItems.forEach(function (it, i) {
      var d = document.createElement("div"); d.className = "ritem"; d.setAttribute("data-ri", i);
      d.innerHTML = '<span class="ico"><svg viewBox="0 0 24 24">' + (RING_ICON[it.key] || '<circle cx="12" cy="12" r="6"/>') + '</svg></span><span class="lab">' + esc(it.label) + '</span><span class="rv"></span>';
      d.onclick = function () { ringSel = i; renderRing(); it.row.click(); };
      r2.appendChild(d);
      it.el = d;
    });
    renderRing();
  }
  /** Places the items on an ellipse round the car (wider screens get a wider ring), highlights the selected one. */
  function renderRing() {
    if (!ringMode()) return;
    // The setting and the page's look must agree: rebuild if the rows changed or the page isn't drawn as the ring.
    if (ringSigOf(ringRows()) !== ringSig || !/\bringmenu\b/.test($("menu").className)) { buildRing(); return; }
    if (!ringItems.length) return;
    var top = 64, bottom = H - 46, n = ringItems.length, cx = W / 2, cy = (top + bottom) / 2 + 2;
    var rx = Math.min(W / 2 - 70, 330 + Math.max(0, W - 800) * 0.35), ry = (bottom - top) / 2 - 40;
    // Clockwise from the top, evenly spaced along the ring (equal angles would crowd the steep sides);
    // the bottom centre stays free for the name under the car.
    var NS = 720, cum = [0], i0;
    function ept(a) { return [rx * Math.cos(a), ry * Math.sin(a)]; }
    for (i0 = 1; i0 <= NS; i0++) { var p0 = ept(-Math.PI / 2 + 2 * Math.PI * (i0 - 1) / NS), p1 = ept(-Math.PI / 2 + 2 * Math.PI * i0 / NS); cum.push(cum[i0 - 1] + Math.sqrt((p1[0] - p0[0]) * (p1[0] - p0[0]) + (p1[1] - p0[1]) * (p1[1] - p0[1]))); }
    function angleOf(i) {
      var f = ((i + (n % 2 ? 0 : 0.5)) / n) % 1, want = f * cum[NS], k = 0;
      while (k < NS && cum[k] < want) k++;
      return -Math.PI / 2 + 2 * Math.PI * k / NS;
    }
    // The picture's own shape decides its size: a side photo is wide, a front view or a square logo is taller.
    var pic = $("menu-carpic"), aspect = pic && pic.offsetWidth ? pic.offsetHeight / pic.offsetWidth : 0.5;
    if (!(aspect > 0.2 && aspect < 2)) aspect = 0.5;
    // Height free between the top items' labels and the bottom items' icons, less the name under the picture.
    var room = 1.9 * ry - 160;
    var carW = Math.min(260 + Math.max(0, W - 800) * 0.1, room / aspect), carH = carW * aspect;
    var svg = $("menu-ring").querySelector(".track");
    svg.setAttribute("width", W); svg.setAttribute("height", H);
    var selA = 0;
    ringItems.forEach(function (it, i) {
      var a = angleOf(i), x = cx + rx * Math.cos(a), y = cy + ry * Math.sin(a);
      it.a = a;
      it.el.style.left = (x - 66).toFixed(0) + "px"; it.el.style.top = (y - 34).toFixed(0) + "px";
      it.el.className = "ritem" + (i === ringSel ? " sel" : "") + (it.key === "update" ? " upd" : "");
      var v = it.row.querySelector(".val"), sq = it.key === "tyres" ? tyreSquare(false) : "";
      if (sq) it.el.lastChild.innerHTML = sq;
      else it.el.lastChild.textContent = it.key === "update" ? $("m-update-t").textContent.replace(/^Update /, "") : v ? v.textContent : "";
      if (i === ringSel) selA = a;
    });
    ringGeo = { rx: rx, ry: ry };
    function pt(a) { return (cx + rx * Math.cos(a)).toFixed(1) + " " + (cy + ry * Math.sin(a)).toFixed(1); }
    // The track, and a red pointer at the selected item like the MMI knob's.
    svg.innerHTML = '<ellipse cx="' + cx + '" cy="' + cy + '" rx="' + rx + '" ry="' + ry + '" class="tr"/>' +
      '<path class="ptr" d="M' + pt(selA - 0.2) + " A" + rx + " " + ry + " 0 0 1 " + pt(selA + 0.2) + '"/>';
    var it = ringItems[ringSel], cap = $("ring-cap"), car = $("menu-car");
    cap.firstChild.textContent = it.label;
    var bigSq = it.key === "tyres" ? tyreSquare(true) : "";
    cap.className = "ring-cap" + (bigSq ? " sq" : "");   // the label beside the square: the space under the car is two lines high
    if (bigSq) cap.lastChild.innerHTML = bigSq; else cap.lastChild.textContent = it.el.lastChild.textContent;
    car.style.width = carW + "px";
    var carTop = cy + 8 - (carH + 56) / 2;
    car.style.left = (cx - carW / 2) + "px"; car.style.top = carTop + "px";
    cap.style.width = (carW + 60) + "px"; cap.style.left = (cx - carW / 2 - 30) + "px"; cap.style.top = (carTop + carH + 14) + "px";
  }
  function ringTurn(d) { if (!ringItems.length) return false; ringSel = (ringSel + d + ringItems.length) % ringItems.length; renderRing(); return true; }
  /** Drag round the ring like turning the knob: every 45 px sideways is one step. */
  function ringDrag(el) {
    var sx = null, moved = false;
    el.addEventListener("pointerdown", function (e) { sx = ringMode() ? e.clientX : null; moved = false; });
    el.addEventListener("pointermove", function (e) {
      if (sx === null) return;
      var d = e.clientX - sx;
      if (Math.abs(d) >= 45) { ringTurn(d > 0 ? 1 : -1); sx = e.clientX; moved = true; }
    });
    el.addEventListener("pointerup", function () { sx = null; });
    el.addEventListener("click", function (e) { if (moved) { moved = false; e.stopPropagation(); e.preventDefault(); } }, true);
  }

  function buildCars() {
    carPicture(false, function (h) { $("menu-carpic").innerHTML = h; renderLiveCars(); });
    // The centre display's top view gets tail lights and indicator corners.
    var top = document.querySelector("#pg-car svg");
    if (top && !top.querySelector(".tl")) {
      top.setAttribute("class", "car-live");
      top.insertAdjacentHTML("beforeend", '<rect class="tl" x="20" y="82" width="9" height="3" rx="1" fill="#5a0a10"/><rect class="tl" x="41" y="82" width="9" height="3" rx="1" fill="#5a0a10"/>' +
        '<rect class="ind" x="17" y="6" width="5" height="3" fill="transparent"/><rect class="ind" x="48" y="6" width="5" height="3" fill="transparent"/>' +
        '<rect class="ind" x="17" y="83" width="5" height="3" fill="transparent"/><rect class="ind" x="48" y="83" width="5" height="3" fill="transparent"/>');
    }
  }
  // Start-up. "1" (New, boot.js): your logo, the headlight, then the car turns into the Car page and the options swing in round it.
  // "classic": the S1 badge on its own, a light sweep across it. "0": straight in. Then the needles sweep, like the cluster at ignition.
  var sweepAt = 0, SWEEP_MS = 1900, skipBoot = null, leaveMenu = 0;
  function sweep() { if (settings.needleSweep === "1") sweepAt = Date.now(); }
  /** first: the screen to end up on. The new start-up shows the Car page, and goes on to that screen if nothing is touched. */
  function startup(first) {
    if (/[?&]still/.test(location.search) || settings.startupAnim === "0") { if (!/[?&]still/.test(location.search)) sweep(); return; }
    var calm = window.matchMedia && matchMedia("(prefers-reduced-motion: reduce)").matches;
    if (settings.startupAnim === "classic" || calm || !window.S1Boot || picMode() === "drawn") { classicStart(); return; }
    var own = picMode() === "own", logo = introLogo(), fz = /[?&]boot=([\d.]+)/.exec(location.search);
    go("menu", true); buildRing();
    try { localStorage.setItem("s1screen", first); } catch (e) {}   // the Car page is only passing through
    skipBoot = window.S1Boot({
      el: $("intro"), W: W, H: H, own: own, spot: own ? lampSpot() : null, freeze: fz ? parseFloat(fz[1]) : null,
      logo: logo ? '<div class="own" style="-webkit-mask-image:url(&quot;' + logo + '&quot;);mask-image:url(&quot;' + logo + '&quot;)"><img alt="" src="' + logo + '"></div>' : badgeSvg(false),
      photo: function (cb) { if (own) cb(carPhotoUrl); else photoInPaint(cb); },
      target: function () {
        var c = $("menu-car"), p = $("menu-carpic");
        return { x: c.offsetLeft + p.offsetLeft, y: c.offsetTop + p.offsetTop, w: p.offsetWidth };
      },
      options: swingOptions,
      done: function (skipped) { bootEnd(first, skipped); },
      fail: function () { skipBoot = null; go(first, true); classicStart(); }
    });
    $("intro").onclick = function () { if (skipBoot) skipBoot(); };
  }
  function classicStart() {
    $("intro").innerHTML = '<div class="mark" id="intro-badge">' + badgeSvg(true) + "</div>";
    $("intro").className = ""; $("intro").hidden = false;
    var done = false;
    function end() { if (done) return; done = true; $("intro").hidden = true; sweep(); }
    setTimeout(end, 2300);
    $("intro").onclick = end;
  }
  function bootEnd(first, skipped) {
    skipBoot = null;
    if (first === "menu") return;
    if (skipped) { go(first, true); sweep(); return; }   // in a hurry: straight there
    // Left alone, it goes on to the screen chosen in Settings; any touch or key keeps the Car page.
    leaveMenu = setTimeout(function () { leaveMenu = 0; if (current === "menu" && !modalOpen()) { go(first, true); sweep(); } }, 3000);
    ["pointerdown", "keydown"].forEach(function (n) { document.addEventListener(n, stayOnMenu, true); });
  }
  function stayOnMenu() {
    clearTimeout(leaveMenu); leaveMenu = 0;
    ["pointerdown", "keydown"].forEach(function (n) { document.removeEventListener(n, stayOnMenu, true); });
  }
  /** The Car page's options on their way in: k 0 = not there yet, 1 = home. The ring's swing round it, Classic's tiles slide in. */
  function swingOptions(k) {
    var menu = $("menu"), home = k >= 1, els = ringMode() ? ringItems.map(function (it) { return it.el; }) : ringRows(), n = els.length || 1;
    $("menu-carpic").style.visibility = home ? "" : "hidden";
    menu.style.setProperty("--in", home ? "" : k.toFixed(3));
    menu.classList.toggle("landing", !home);
    els.forEach(function (e, i) {
      if (home) { e.style.transform = e.style.opacity = ""; return; }
      var p = Math.max(0, Math.min(1, (k - i / n * 0.35) / 0.65)), q = 1 - Math.pow(1 - p, 3), left = 1 - q;
      if (ringMode() && ringGeo) {
        var a = ringItems[i].a, b = a - 2.1 * left, r = 1 - 0.25 * left;
        e.style.transform = "translate(" + (ringGeo.rx * (Math.cos(b) * r - Math.cos(a))).toFixed(1) + "px," + (ringGeo.ry * (Math.sin(b) * r - Math.sin(a))).toFixed(1) + "px) scale(" + (0.55 + 0.45 * q).toFixed(3) + ")";
      } else e.style.transform = "translateX(" + (-40 * left).toFixed(1) + "px)";
      e.style.opacity = Math.min(1, p * 1.6).toFixed(3);
    });
  }
  /** During the sweep the needles aim at the top of the scale, then back to the stop, then the readings. */
  function sweepTargets() {
    if (!sweepAt) return false;
    var t = Date.now() - sweepAt;
    if (t > SWEEP_MS) { sweepAt = 0; return false; }
    var x = t < SWEEP_MS * 0.45 ? 1e9 : -1e9;
    targets.L.m = targets.L.s = targets.R.m = targets.R.s = x;
    targets.L.pk = targets.R.pk = null;
    return true;
  }

  // Day / week / month: each bucket's lowest-highest band, its mean, and the sensor's start marks.
  var batRange = "day";
  function renderBatHistory() {
    var tabs = document.querySelectorAll("#bat-tabs [data-br]");
    for (var i = 0; i < tabs.length; i++) tabs[i].className = tabs[i].getAttribute("data-br") === batRange ? "on" : "";
    var o = {};
    try { o = JSON.parse(B.bmHistory ? B.bmHistory(batRange) : "{}"); } catch (e) {}
    var b = (o.buckets || []).filter(function (x) { return x.min !== null; });
    if (!b.length) { $("bat-hist").innerHTML = '<div class="t"><span>No readings in this range yet</span></div>'; return; }
    var all = o.buckets, n = all.length, lo = 99, hi = 0;
    b.forEach(function (x) { lo = Math.min(lo, x.min); hi = Math.max(hi, x.max); });
    lo = Math.min(lo, 12.2) - 0.1; hi = Math.max(hi, 12.8) + 0.1;
    var W = 600, H = 120, bw = W / n;
    function y(v) { return (H - 4 - (v - lo) / (hi - lo) * (H - 8)).toFixed(1); }
    var g = '<svg viewBox="0 0 ' + W + " " + H + '" preserveAspectRatio="none"><line class="ref" x1="0" x2="' + W + '" y1="' + y(12.6) + '" y2="' + y(12.6) + '"/>', line = [];
    all.forEach(function (x, i) {
      if (x.min === null) return;
      g += '<rect class="band" x="' + (i * bw).toFixed(1) + '" width="' + Math.max(1, bw - 1).toFixed(1) + '" y="' + y(x.max) + '" height="' + Math.max(1, y(x.min) - y(x.max)).toFixed(1) + '"/>';
      line.push(((i + 0.5) * bw).toFixed(1) + "," + y(x.avg));
      if (x.starts) g += '<rect class="start" x="' + ((i + 0.5) * bw - 1.5).toFixed(1) + '" y="0" width="3" height="8"/>';
    });
    g += '<polyline class="line" points="' + line.join(" ") + '"/></svg>';
    var label = batRange === "day" ? "last 24 hours" : batRange === "week" ? "last 7 days" : "last 30 days";
    $("bat-hist").innerHTML = g + '<div class="t"><span>' + label + " · band = low to high, line = average, marks = starts · 12.6 V dashed</span><span>" + lo.toFixed(1) + " – " + hi.toFixed(1) + " V</span></div>";
  }

  // Charging test, like a battery tester's: idle, idle with loads on, then revs with loads on.
  function lastChargeTest() { try { var t = JSON.parse(localStorage.getItem("s1chargeTest") || "null"); return t ? t.verdict + ", " + when(new Date(t.at).toISOString()) : "3 steps, about 30 s"; } catch (e) { return ""; } }
  function chargeTest() {
    var steps = [["Engine idling, lights and fan off", "idle"], ["Still idling: headlights, fan on full, rear demister on", "loaded"], ["Loads still on: hold about 2,500 rpm", "revved"]], res = {}, k = 0;
    function show() {
      if (k >= steps.length) {
        var v = {};
        try { v = JSON.parse(B.bmChargeVerdict(res.idle, res.loaded, res.revved)); } catch (e) {}
        try { localStorage.setItem("s1chargeTest", JSON.stringify({ verdict: v.verdict, at: Date.now(), r: res })); } catch (e) {}
        openModal("Charging test: " + (v.verdict || "?"), (v.text || "") + ". Idle " + res.idle.toFixed(2) + " V, with loads " + res.loaded.toFixed(2) + " V, at revs " + res.revved.toFixed(2) + " V.", "", null, null);
        if (current === "battery") renderBattery();
        return;
      }
      openModal("Charging test " + (k + 1) + " of 3", steps[k][0] + ", then press Measure. It reads the battery for 8 seconds.", "", "Measure", measure);
    }
    function measure() {
      var vals = [], t0 = Date.now();
      openModal("Measuring…", steps[k][0] + ". Hold it there.", "", null, null);
      var iv = setInterval(function () {
        var v = snap.v.bmVolts !== undefined ? snap.v.bmVolts : snap.v.battery;
        if (v !== undefined) vals.push(v);
        if (Date.now() - t0 > 8000) {
          clearInterval(iv);
          if (!vals.length) { openModal("No battery reading", "The BM6 (or the ECU dongle) isn't connected, so there's nothing to measure.", "", null, null); return; }
          res[steps[k][1]] = vals.reduce(function (a, b) { return a + b; }, 0) / vals.length; k++; show();
        }
      }, 250);
    }
    show();
  }

  // ---------- updates from GitHub, inside the app ----------
  var demoUpd = { current: "browser demo", status: "idle", latest: null, notes: "", progress: 0, checkedAt: 0, canInstall: true, error: "" };
  function updState() { return parseOr("updState") || {}; }
  function updLine(u) {
    switch (u.status) {
      case "checking": return "Checking…";
      case "uptodate": return "Up to date";
      case "available": return "v" + u.latest + " available";
      case "downloading": return "Downloading v" + u.latest + " · " + u.progress + "%";
      case "ready": return "v" + u.latest + " ready to install";
      case "installing": return "Installing…";
      case "error": return u.error || "Something went wrong";
      default: return u.checkedAt ? "Checked " + ago((Date.now() - u.checkedAt) / 1000) : "Not checked yet";
    }
  }
  function updAction() {
    var u = updState();
    if (u.status === "available") { B.updDownload(); return; }
    if (u.status === "ready") {
      openModal("Install v" + u.latest + "?", "S1 Dash closes, updates and opens again in about 10 seconds. Android asks you to confirm." + (u.canInstall ? "" : " The first time, allow S1 Dash to install apps, then press Install again."),
        u.notes ? '<div class="row dim" style="white-space:pre-wrap;font-size:15px">' + esc(u.notes) + "</div>" : "", "Install", function () {
          var r = B.updInstall();
          if (r) openModal("Not installed", r, "", null, null);
        });
      return;
    }
    if (u.status !== "checking" && u.status !== "downloading" && u.status !== "installing") B.updCheck();
  }
  function renderUpdRow() {
    if (!$("upd-row")) return;
    var u = updState(), lbl = { available: "Download", ready: "Install", checking: "", downloading: "", installing: "" }[u.status];
    $("upd-val").textContent = updLine(u);
    $("upd-btn").textContent = lbl === undefined ? "Check" : lbl;
    $("upd-btn").style.display = lbl === "" ? "none" : "";
  }
  // All releases: newest first, what each changed; a newer one (or this one again) can be picked to install.
  function showReleases() {
    openModal("Releases", "Loading from GitHub…", "", null, null);
    B.updReleases();
  }
  window.updReleasesResult = function (j) {
    var o = {}; try { o = JSON.parse(j); } catch (e) {}
    if (o.error) { openModal("Releases", o.error, "", null, null); return; }
    var list = o.list || [];
    var rows = list.map(function (r, i) {
      var tag = r.installed ? "installed" : r.newer ? "newer" : "older";
      return '<div class="row' + (r.newer || r.installed ? "" : " dim") + '" data-rel="' + i + '">v' + esc(r.version) + '<span class="sub">' + esc(r.date) + "</span>" +
        '<span class="val">' + (i === 0 ? "latest · " : "") + tag + '</span><span class="chev">›</span></div>';
    }).join("");
    openModal("Releases", "This unit has " + (/^\d/.test(o.current) ? "v" : "") + o.current + ". Pick one to see what changed.", rows || '<div class="row dim">No releases found</div>', null, null);
    var els = document.querySelectorAll("#m-list [data-rel]");
    for (var k = 0; k < els.length; k++) els[k].onclick = function () { showRelease(list[+this.getAttribute("data-rel")]); };
  };
  function showRelease(r) {
    var notes = '<div class="row dim" style="white-space:pre-wrap;font-size:16px;line-height:1.35;align-items:flex-start;padding-top:8px">' + esc(r.notes || "No notes") + "</div>";
    if (!r.newer && !r.installed) { openModal("v" + r.version + " (" + r.date + ")", "Older than this one: Android only goes back if S1 Dash is uninstalled first, which loses its settings.", notes, null, null); return; }
    openModal("v" + r.version + " (" + r.date + ")", r.installed ? "This is the version on this unit; installing it again repairs it." : "Download it now; Install comes up when it's ready.", notes,
      r.installed ? "Reinstall" : "Download", function () {
        var why = B.updPick(r.version);
        if (why) openModal("Not now", why, "", null, null);
        else if (current === "settings") renderUpdRow();
      });
  }

  function renderMenuUpd() {
    if (typeof B.updState !== "function") return;
    var u = updState(), show = u.status === "ready" || u.status === "available";
    $("m-update").style.display = show ? "" : "none";
    $("m-update").onclick = updAction;
    if (show) $("m-update-t").textContent = u.status === "ready" ? "Update v" + u.latest + " ready: install" : "Update v" + u.latest + " available";
  }

  // ---------- logs to s1-logs (#947): pairing, SimosTools folder, sync ----------
  var demoSmsPin = false;
  var demoAdbHomes = [];
  // Settings file: the app says how saving went, and what an import would change before it does it.
  window.cfgDone = function (msg) { var v = $("cfg-val"); if (v) v.textContent = msg; };
  window.cfgPreview = function (r) {
    if (!r || r.error) { openModal("Can't import that file", (r && r.error) || "unreadable", "", "", null); return; }
    var when = r.from ? " from " + String(r.from).slice(0, 16).replace("T", " ") : "";
    openModal("Import these settings?", r.count + " settings" + when + (r.version ? " (v" + r.version + ")" : "") + ": " + r.changed + " differ from now" +
      (r.skipped ? ", " + r.skipped + " not used here" : "") + ". The PIN, pairing and picked folders stay as they are.", "", "Import", function () { B.cfgApply(); });
  };
  // Fault memory demo (#1330): made-up codes in a few modules
  var demoFault = { busy: "", at: Date.now() - 3 * 3600e3, cleared: {} };
  function demoFaults() {
    var M = [["01", "Engine", 1, 1], ["03", "ABS / ESC", 1, 1], ["05", "Access / start", 0, 1], ["08", "Climate", 0, 1], ["10", "Parking aid", 0, 1], ["15", "Airbag", 1, 1],
      ["16", "Steering column", 0, 1], ["17", "Instruments", 1, 1], ["20", "High beam assist", 0, 1], ["22", "All-wheel drive", 1, 1], ["25", "Immobiliser", 0, 1],
      ["2B", "Steering column lock", 0, 1], ["44", "Power steering", 0, 1], ["55", "Headlight range", 0, 1], ["09", "Body control", 0, 0], ["19", "Gateway", 0, 0],
      ["42", "Driver's door", 0, 0], ["47", "Sound system", 0, 0], ["52", "Passenger door", 0, 0], ["5F", "MMI", 0, 0], ["62", "Rear left door", 0, 0], ["72", "Rear right door", 0, 0]];
    // [VCDS number, SAE code, text, active, confirmed], as the bridge sends them after #1382
    var codes = { "01": [[21388, "P3019-00", "Valve for Exhaust Flap 1 (N321): Open Circuit", 0, 1], [19868, "U0155-00", "No Communication with Instrument Cluster", 0, 1]],
      "03": [[48, "U1121-00", "Databus: Missing Message", 1, 1]], "44": [[1072640, "U1122-00", "Databus: Implausible Message", 0, 1]], "55": [[82, "U1111-00", "Function Restricted due to Missing Message(s)", 0, 0]] };
    var busy = demoFault.busy;
    return { busy: busy, progress: busy === "scan" ? "03 ABS / ESC (2/14)" : busy === "probe" ? "asking 713 for 03 (2/13)" : "", at: demoFault.at, probe: "",
      // ?noecudata: a Clear refused because no revs or speed came in, to try "clear anyway"
      notice: /[?&]noecudata/.test(location.search) && !demoFault.cleared.all ? "Not cleared: S1 Dash isn't getting the revs or the speed from the ECU, so it can't tell the car is stopped." : "",
      force: /[?&]noecudata/.test(location.search) && !demoFault.cleared.all ? "all" : "",
      modules: M.map(function (m) {
        var c = demoFault.cleared[m[0]] || demoFault.cleared.all ? [] : (codes[m[0]] || []);
        return { addr: m[0], name: m[1], critical: !!m[2], uds: !!m[3], id: "", state: !m[3] ? "vcds" : m[0] === "20" ? "notfound" : c.length ? "faults" : "ok",
          count: !m[3] || m[0] === "20" ? -1 : c.length, at: demoFault.at, msg: "",
          dtcs: c.map(function (d) { return { code: d[1], num: d[0], sae: d[1], text: d[2], active: !!d[3], confirmed: !!d[4] }; }) };
      }) };
  }
  var demoLog = { server: "", paired: /[?&]upwait/.test(location.search) ? "s1-logs" : null, pending: 3, last: 0, msg: "not paired", running: false, simos: null, folder: "Documents/S1Dash/logs" };
  var logDevName = "S1 Dash";
  function logState() { return parseOr("logState") || {}; }
  function trackLine() {
    var t = parseOr("trackState");
    if (!t) return "--";
    if (!t.on) return "off";
    var h = [];
    if (t.waiting > 0) h.push(t.waiting + " waiting");
    if (t.last) h.push("last sent " + when(new Date(t.last).toISOString()));
    if (t.msg && t.msg !== "all sent") h.push(t.msg);
    return h.join(" · ") || "on";
  }

  function smsLine(o) {
    if (!o.on) return "off";
    if (o.phone === false) return "this unit can't send texts";
    if (!o.allowed) return "SMS permission needed (Permissions)";
    if (!o.pin) return "set a PIN";
    if (!o.numbers) return "add your numbers";
    return o.msg || ("on, " + o.numbers + (o.numbers === 1 ? " number" : " numbers"));
  }

  function logLine(o) {
    if (!o.paired) return o.server ? "not paired" : "off";
    var h = [];
    if (o.pending > 0) h.push(o.pending + " waiting");
    if (o.last) h.push("last sent " + when(new Date(o.last).toISOString()));
    if (o.running) h.push("sending…");
    else if (o.msg && !/^sent|^all sent|^paired/.test(o.msg)) h.push(o.msg);
    return h.join(" · ") || "all sent";
  }
  window.logPairResult = function (r) {
    if (r) openModal("Not paired", r, "", null, null);
    else { openModal("Paired", "Logs from this unit (and SimosTools', once its folder is picked) now go to s1-logs by themselves whenever there's internet.", "", null, null); }
    if (current === "settings") renderSettings();
  };
  window.logSyncChanged = function () { if (current === "settings") renderSettings(); if (current === "logger") renderLogger(); };
  function logPair() {
    var server = ($("log-server") && $("log-server").value.trim()) || settings.logServer;
    var code = $("log-code") ? $("log-code").value.trim() : "";
    if (!/^https?:\/\//.test(server || "")) { openModal("Server address", "Type the s1-logs address first, starting with https://", "", null, null); return; }
    if (!/^\d{6}$/.test(code)) { openModal("Pairing code", "On the s1-logs website open Devices → Pair a device, and type the 6-digit code here.", "", null, null); return; }
    openModal("Pairing…", "Asking " + server, "", null, null);
    B.logPair(server, code, ($("log-device") && $("log-device").value.trim()) || "S1 Dash");
  }

  // ---------- trips and where the car is parked ----------
  function distText(km) { return settings.unitSpeed === "mph" ? (km / 1.609344).toFixed(1) + " mi" : km.toFixed(1) + " km"; }
  function speedText(kmh) { return settings.unitSpeed === "mph" ? Math.round(kmh / 1.609344) + " mph" : Math.round(kmh) + " km/h"; }
  function dur(ms) { var m = Math.round(ms / 60000); return m < 60 ? m + " min" : Math.floor(m / 60) + " h " + pad2(m % 60); }
  var EVENT_NAMES = { ignition_on: "Engine on", ignition_off: "Engine off", parked: "Parked", moved_while_off: "Moved while off",
    gps_lost: "GPS lost", jamming_suspected: "Jamming suspected", heartbeat: "Still powered" };
  function distM(a, b) {
    var k = Math.PI / 180, x = (b[1] - a[1]) * k * Math.cos((a[0] + b[0]) / 2 * k), y = (b[0] - a[0]) * k;
    return Math.sqrt(x * x + y * y) * 6371000;
  }
  function distShort(m) { return m < 1000 ? Math.round(m) + " m" : distText(m / 1000); }
  /** The trip, the parked spot and the other trackers, north up, no map tiles (nothing leaves the device). */
  function miniMap(pts, parked, others) {
    var all = pts.map(function (p) { return [p[1], p[2]]; });
    var ref = all.length ? all[all.length - 1] : parked ? [parked[1], parked[2]] : null;
    if (parked) all.push([parked[1], parked[2]]);
    var near = (others || []).filter(function (t) { return ref && t.lat != null && distM(ref, [t.lat, t.lon]) < 20000; });
    near.forEach(function (t) { all.push([t.lat, t.lon]); });
    if (!all.length) return "";
    var la = all.map(function (p) { return p[0]; }), lo = all.map(function (p) { return p[1]; });
    var minLa = Math.min.apply(null, la), maxLa = Math.max.apply(null, la), minLo = Math.min.apply(null, lo), maxLo = Math.max.apply(null, lo);
    var k = Math.cos((minLa + maxLa) / 2 * Math.PI / 180), w = Math.max(0.002, (maxLo - minLo) * k), hg = Math.max(0.002, maxLa - minLa), W = 700, H = 150;
    var sc = Math.min((W - 40) / w, (H - 30) / hg);
    function x(p) { return (20 + (p[1] - minLo) * k * sc + (W - 40 - w * sc) / 2).toFixed(1); }
    function y(p) { return (H - 15 - (p[0] - minLa) * sc - (H - 30 - hg * sc) / 2).toFixed(1); }
    var g = "";
    if (pts.length > 1) g += '<polyline class="line" points="' + pts.map(function (p) { return x([p[1], p[2]]) + "," + y([p[1], p[2]]); }).join(" ") + '"/>';
    if (parked) { var pp = [parked[1], parked[2]]; g += '<circle class="pk" r="7" cx="' + x(pp) + '" cy="' + y(pp) + '"/><text x="' + (+x(pp) + 10) + '" y="' + (+y(pp) + 5) + '">P</text>'; }
    near.forEach(function (t) { var q = [t.lat, t.lon]; g += '<circle class="ot" r="6" cx="' + x(q) + '" cy="' + y(q) + '"/><text x="' + (+x(q) + 9) + '" y="' + (+y(q) + 5) + '">' + esc(t.device) + "</text>"; });
    if (pts.length) { var e = pts[pts.length - 1]; g += '<circle class="b" r="6" cx="' + x([e[1], e[2]]) + '" cy="' + y([e[1], e[2]]) + '"/>'; }
    return '<div class="trk mini"><svg viewBox="0 0 ' + W + " " + H + '">' + g + "</svg></div>";
  }
  function trackerBlock(o) {
    if (typeof B.trackerScreen !== "function") return "";
    var t = parseOr("trackerScreen") || {}, now = Date.now(), on = settings.trackCar === "1";
    var pts = (o.openPts && o.openPts.length ? o.openPts : ((o.trips || [])[0] || {}).pts) || [];
    var others = (t.others && t.others.list) || [];
    var h = miniMap(pts, o.parked, others);
    h += '<div class="row" id="trk-toggle"><span class="box' + (on ? " on" : "") + '"></span><span style="white-space:nowrap">Track the car</span><span class="sub">' +
      esc(on ? trackLine() : (t.paired ? "off" : "pair s1-logs first (Settings › Logs & upload)")) + "</span></div>";
    var ev = (t.events || []).slice(0, 4);
    if (ev.length) h += ev.map(function (e) {
      var d = e.x && e.x.metres ? " · " + distShort(e.x.metres) : "";
      return '<div class="row' + (/moved|jamming/.test(e.e) ? " alert" : "") + '">' + esc(EVENT_NAMES[e.e] || e.e) + '<span class="sub">' + ago((now - e.t) / 1000) + d + "</span></div>";
    }).join("");
    (t.sms || []).slice(0, 2).forEach(function (m) { h += '<div class="row">Text<span class="sub">' + esc(m.m) + " · " + ago((now - m.t) / 1000) + "</span></div>"; });
    others.forEach(function (r) {
      var ref = o.parked ? [o.parked[1], o.parked[2]] : null, age = (now - Date.parse(r.ts)) / 1000;
      var bits = [r.source, ago(age)];
      if (ref && r.lat != null) bits.push(distShort(distM(ref, [r.lat, r.lon])) + " from P");
      if (r.extra && r.extra.battery != null) bits.push(r.extra.battery + " %");
      h += '<div class="row">' + esc(r.device) + '<span class="sub">' + esc(bits.join(" · ")) + "</span></div>";
    });
    return h;
  }
  function renderTrips() {
    var o = {};
    try { o = JSON.parse(B.trips ? B.trips() : "{}"); } catch (e) {}
    var now = Date.now(), h = trackerBlock(o);
    if (o.parked) {
      var p = o.parked;
      h += '<div class="park"><div class="t">Parked ' + ago((now - p[0]) / 1000) + '</div><div class="s">' + p[1].toFixed(5) + ", " + p[2].toFixed(5) + " · " + when(new Date(p[0]).toISOString()) +
        (settings.parkWebhook ? " · sent to Home Assistant" : "") + '</div></div><div class="row" id="park-map">Open in Maps<span class="chev">↗</span></div>';
    } else h += '<div class="row dim">No parked spot yet. S1 Dash saves where a trip ends, from this device\'s GPS or a phone sending to the dash (Settings › Chrono &amp; logger).</div>';
    if (o.moving) h += '<div class="row alert">A trip is being recorded</div>';
    h += '<div class="row head">Trips</div>' + ((o.trips || []).length ? o.trips.map(function (t, i) {
      return '<div class="row" data-trip="' + i + '">' + when(new Date(t.start).toISOString()) + '<span class="sub">' + dur(t.end - t.start) + " · " + distText(t.km) + " · top " + speedText(t.maxKmh) + '</span><span class="chev">›</span></div>';
    }).join("") : '<div class="row dim">No trips yet</div>');
    $("trip-list").innerHTML = h;
    if ($("trk-toggle")) $("trk-toggle").onclick = function () { var v = settings.trackCar === "1" ? "0" : "1"; B.setSetting("trackCar", v); settings.trackCar = v; renderTrips(); };
    if ($("park-map")) $("park-map").onclick = function () { B.openMap(o.parked[1], o.parked[2]); };
    var rows = document.querySelectorAll("#trip-list [data-trip]");
    for (var i = 0; i < rows.length; i++) rows[i].onclick = function () { showTrack(o.trips[+this.getAttribute("data-trip")]); };
  }
  /** The route as a line, north up, no map tiles (nothing leaves the device). */
  function showTrack(t) {
    var pts = t.pts || [];
    if (pts.length < 2) { openModal("Trip", "No GPS track for this trip.", "", null, null); return; }
    var la = pts.map(function (p) { return p[1]; }), lo = pts.map(function (p) { return p[2]; });
    var minLa = Math.min.apply(null, la), maxLa = Math.max.apply(null, la), minLo = Math.min.apply(null, lo), maxLo = Math.max.apply(null, lo);
    var k = Math.cos((minLa + maxLa) / 2 * Math.PI / 180), w = Math.max(1e-5, (maxLo - minLo) * k), hgt = Math.max(1e-5, maxLa - minLa), W = 560, H = 260, s = Math.min((W - 20) / w, (H - 20) / hgt);
    function x(p) { return (10 + ((p[2] - minLo) * k) * s + (W - 20 - w * s) / 2).toFixed(1); }
    function y(p) { return (H - 10 - (p[1] - minLa) * s - (H - 20 - hgt * s) / 2).toFixed(1); }
    var svg = '<div class="trk"><svg viewBox="0 0 ' + W + " " + H + '"><polyline class="line" points="' + pts.map(function (p) { return x(p) + "," + y(p); }).join(" ") + '"/>' +
      '<circle class="a" r="6" cx="' + x(pts[0]) + '" cy="' + y(pts[0]) + '"/><circle class="b" r="6" cx="' + x(pts[pts.length - 1]) + '" cy="' + y(pts[pts.length - 1]) + '"/></svg></div>';
    openModal(when(new Date(t.start).toISOString()), dur(t.end - t.start) + " · " + distText(t.km) + " · top " + speedText(t.maxKmh) + ". Green = start, red = end.", svg, null, null);
  }

  // ---------- OpenHaldex config backups ----------
  // The app backs the controller's settings up whenever they change a little. A big change
  // (another generation, many settings at once: a factory reset) isn't saved; it shows here.
  function cfgWarning() {
    if (!snap.s.ohCfg) return null;
    try { return JSON.parse(snap.s.ohCfg); } catch (e) { return null; }
  }
  function when(iso) {
    var d = new Date(iso);
    if (isNaN(d)) return iso || "?";
    return d.getDate() + " " + "Jan Feb Mar Apr May Jun Jul Aug Sep Oct Nov Dec".split(" ")[d.getMonth()] + " " + pad2(d.getHours()) + ":" + pad2(d.getMinutes());
  }
  function showCfgWarning() {
    var w = cfgWarning();
    if (!w) return;
    openModal(w.factory ? "OpenHaldex looks reset to factory settings" : "OpenHaldex settings changed",
      w.count + " settings differ from the backup of " + when(w.at) + ": " + w.changes + ". Restore that backup, or keep these settings as the new backup.",
      '<div class="row" id="cfg-keep">Keep these settings<span class="sub">they’re right; back them up</span></div>', "Restore…", function () { openRestore(); });
    $("cfg-keep").onclick = function () { B.ohKeepConfig(); closeModal(); };
  }
  // Once per warning, whatever screen is up: a reset controller drives differently.
  var cfgPrompted = "";
  function promptCfg() {
    var w = cfgWarning(), sig = w ? w.at + w.changes : "";
    if (!sig) { cfgPrompted = ""; return; }
    if (sig === cfgPrompted || modalOpen()) return;
    cfgPrompted = sig;
    showCfgWarning();
  }
  function openRestore() {
    var data = { list: [] };
    try { data = JSON.parse(B.ohBackups()); } catch (e) {}
    if (B.ohBackupsRefresh) B.ohBackupsRefresh();
    var where = { here: "on this device", both: "here and on the server", server: "on the server" };
    var h = data.list.length ? data.list.map(function (b) {
      return '<div class="row" data-bk="' + esc(b.name) + '">' + when(b.at) + '<span class="sub">generation ' + b.gen + (b.fw ? ", v" + esc(b.fw) : "") + ", " + where[b.where] + "</span></div>";
    }).join("") : '<div class="row dim">No backups yet. One is made when S1 Dash first reads OpenHaldex.</div>';
    openModal("Restore OpenHaldex settings", "Newest first. Server backups show once the list has loaded: reopen to refresh.", h, null, null);
    var rows = document.querySelectorAll("#m-list [data-bk]");
    for (var i = 0; i < rows.length; i++) rows[i].onclick = function () { confirmRestore(this.getAttribute("data-bk"), this.firstChild.textContent); };
  }
  function confirmRestore(name, label) {
    openModal("Restore the backup of " + label + "?",
      "This replaces OpenHaldex’s tune, settings and frame edits, like Import on its own page. Wi-Fi names come back where they differ. Passwords aren’t in backups: type them only if they need setting again.",
      '<div class="row">Home Wi-Fi password<span class="sub">the hotspot OpenHaldex joins</span><input id="rs-sta" type="password" placeholder="leave blank"></div>' +
      '<div class="row">OpenHaldex Wi-Fi password<span class="sub">its own access point</span><input id="rs-ap" type="password" placeholder="leave blank"></div>',
      "Restore", function () {
        var sta = $("rs-sta").value, ap = $("rs-ap").value;
        if ((sta && sta.length < 8) || (ap && ap.length < 8)) { openModal("Password too short", "Wi-Fi passwords are 8 characters or more. Nothing was changed.", "", null, null); return; }
        B.ohRestore(name, ap, sta);
        go("settings");
      });
  }

  // Chrono: g-force circle. gLat + = pushed right (a left turn), gLon + = pushed forward (braking).
  // The dot shows the force the driver feels: up when braking, left in a right turn.
  var G_PX = 160 / 1.5, gTrail = [], gPeak = { l: 0, r: 0, b: 0, a: 0 };
  function buildSport() {
    var svg = $("gsvg"), h = "";
    [0.5, 1, 1.5].forEach(function (g) {
      h += '<circle class="ring' + (g === 1 ? " one" : "") + '" r="' + g * G_PX + '"/>';
      h += '<text x="' + (g * G_PX - 30) + '" y="16">' + g + " g</text>";
    });
    h += '<line class="axis" x1="-170" y1="0" x2="170" y2="0"/><line class="axis" x1="0" y1="-170" x2="0" y2="170"/>';
    h += '<text x="-30" y="-166" style="font-size:12px">BRAKE</text><text x="-24" y="178" style="font-size:12px">ACCEL</text>';
    h += '<polyline class="trail" id="g-trail" points=""/>';
    ["l", "r", "b", "a"].forEach(function (k) { h += '<circle class="peak" id="g-pk-' + k + '" r="5" cx="0" cy="0" style="display:none"/>'; });
    h += '<circle class="dot" id="g-dot" r="11" cx="0" cy="0"/>';
    svg.innerHTML = h;
  }
  // ---------- Chrono: laps and performance timers (native ChronoHub) ----------
  var chronoTab = "laps", chronoMsg = "", chronoMsgAt = 0;
  function lapFmt(ms) { if (ms === null || ms === undefined) return "--"; var s = ms / 1000; return Math.floor(s / 60) + ":" + (s % 60 < 10 ? "0" : "") + (s % 60).toFixed(2); }
  function secFmt(ms) { return (ms / 1000).toFixed(2) + " s"; }
  function chronoCmd(c) { var m = B.chronoCmd ? B.chronoCmd(c) : ""; if (m) { chronoMsg = m; chronoMsgAt = Date.now(); } renderChrono(); }
  function gpsText(c) {
    if (Date.now() - chronoMsgAt < 5000 && chronoMsg) return chronoMsg;
    var g = c.gps || {};
    if (g.ok) return "GPS: " + g.src + (g.acc ? " · ±" + Math.round(g.acc) + " m" : "") + (g.hz ? " · " + g.hz.toFixed(0) + " Hz" : "");
    return "No GPS" + (g.status ? " (" + g.status + ")" : "") + (c.link ? " · " + c.link : "") + ". Laps by hand: tap Lap.";
  }
  function renderChrono() {
    if (typeof B.chrono !== "function") return;
    var c = {};
    try { c = JSON.parse(B.chrono()); } catch (e) {}
    var l = c.lap || {}, p = c.perf || {};
    $("lap-now").textContent = l.running ? lapFmt(l.elapsed) : l.line ? "cross the line" : "set the line";
    $("lap-now").style.fontSize = l.running ? "" : "30px";
    var d = $("lap-delta");
    if (l.delta !== null && l.delta !== undefined && l.running) { d.textContent = (l.delta > 0 ? "+" : "−") + (Math.abs(l.delta) / 1000).toFixed(2); d.className = "delta " + (l.delta > 0 ? "behind" : "ahead"); }
    else { d.textContent = ""; d.className = "delta"; }
    $("lap-last").textContent = lapFmt(l.last); $("lap-best").textContent = lapFmt(l.best);
    $("lap-list").innerHTML = (l.laps || []).map(function (x) {
      return '<div class="' + (x.ms === l.best ? "best" : "") + '"><span>Lap ' + x.n + (x.manual ? " (by hand)" : "") + "</span><b>" + lapFmt(x.ms) + "</b></div>";
    }).join("") || '<div><span>No laps yet</span></div>';
    $("lap-line").textContent = l.line ? "Move line here" : "Set line here";
    var st = $("t-state");
    st.className = "tstate" + (p.running ? " running" : p.armed ? " armed" : "");
    st.textContent = p.running ? "Timing…" : p.armed ? "Ready: go when you like" : "Stop for a second to arm a standing run (rolling 100-200 and braking 100-0 time by themselves)";
    $("t-list").innerHTML = (p.results || []).map(function (r) {
      return "<div><span>" + esc(r.name) + "</span><b>" + (r.name.indexOf("100-0") === 0 ? esc(r.extra) + "<i>" + secFmt(r.ms) + "</i>" : secFmt(r.ms) + (r.extra ? "<i>" + esc(r.extra) + "</i>" : "")) + "</b></div>";
    }).join("") || '<div><span>No runs yet</span></div>';
    $("gps-line").textContent = $("gps-line2").textContent = gpsText(c);
  }
  var cts = document.querySelectorAll("[data-ct]");
  for (var cti = 0; cti < cts.length; cti++) cts[cti].onclick = function () {
    chronoTab = this.getAttribute("data-ct");
    for (var j = 0; j < cts.length; j++) cts[j].className = cts[j] === this ? "on" : "";
    ["laps", "timers", "g"].forEach(function (k) { $("ct-" + k).hidden = k !== chronoTab; });
  };
  $("lap-line").onclick = function () { chronoCmd("line"); };
  $("lap-manual").onclick = function () { chronoCmd("lap"); };
  $("lap-tap").onclick = function () { chronoCmd("lap"); };
  $("lap-reset").onclick = function () { openModal("Reset the laps?", "The line stays where it is.", "", "Reset", function () { chronoCmd("reset"); }); };
  $("t-clear").onclick = function () { chronoCmd("clearRuns"); };
  if (typeof B.hasDragyApp === "function" && B.hasDragyApp()) { $("t-dragy").hidden = false; $("t-dragy").onclick = openDragy; }

  function resetGPeaks() { gPeak = { l: 0, r: 0, b: 0, a: 0 }; gTrail = []; }
  $("g-reset").onclick = resetGPeaks;
  function gx(v) { return Math.max(-1.6, Math.min(1.6, v)) * G_PX; }
  function renderSport() {
    var v = snap.v, s = snap.s, have = v.gLat !== undefined && v.gLon !== undefined, now = Date.now();
    var note = "";
    if (!have) note = s.g === "no motion sensor" ? "No motion sensor in this screen. Use a phone: on the phone, S1 Dash › Settings › Chrono & logger › This device is: phone sending to the dash."
      : s.g === "learning" ? "Learning which way is down: keep the car still a moment." : "No g-force reading yet.";
    $("g-note").textContent = note;
    $("g-dot").style.display = have ? "" : "none";
    if (have) {
      gPeak.l = Math.max(gPeak.l, -v.gLat); gPeak.r = Math.max(gPeak.r, v.gLat);
      gPeak.b = Math.max(gPeak.b, v.gLon); gPeak.a = Math.max(gPeak.a, -v.gLon);
      gTrail.push([now, gx(v.gLat), gx(-v.gLon)]);
      $("g-dot").setAttribute("cx", gx(v.gLat)); $("g-dot").setAttribute("cy", gx(-v.gLon));
    }
    while (gTrail.length && gTrail[0][0] < now - 3000) gTrail.shift();
    $("g-trail").setAttribute("points", gTrail.map(function (p) { return p[1].toFixed(1) + "," + p[2].toFixed(1); }).join(" "));
    var pos = { l: [-gPeak.l, 0], r: [gPeak.r, 0], b: [0, -gPeak.b], a: [0, gPeak.a] };
    for (var k in pos) {
      var el = $("g-pk-" + k), on = gPeak[k] >= 0.05;
      el.style.display = on ? "" : "none";
      if (on) { el.setAttribute("cx", gx(pos[k][0])); el.setAttribute("cy", gx(pos[k][1])); }
    }
    $("g-lat").textContent = have ? Math.abs(v.gLat).toFixed(2) + " g" : "--";
    $("g-lonl").textContent = have && v.gLon < 0 ? "Accel." : "Braking";
    $("g-lon").textContent = have ? Math.abs(v.gLon).toFixed(2) + " g" : "--";
    $("pk-l").textContent = gPeak.l.toFixed(2) + " g"; $("pk-r").textContent = gPeak.r.toFixed(2) + " g";
    $("pk-b").textContent = gPeak.b.toFixed(2) + " g"; $("pk-a").textContent = gPeak.a.toFixed(2) + " g";
    // Power from the ECU's own torque figure: P = T x rpm / 9549 kW, shown in PS like the cluster.
    var kw = v.torque !== undefined && v.rpm !== undefined ? v.torque * v.rpm / 9549 : undefined;
    $("sp-pow").textContent = powerText(kw);
    $("sp-boost").textContent = fmt("bar", v.boost, 2);
    $("sp-oil").textContent = fmt("°C", v.oil, 0);
    $("sp-lock").textContent = num(v.hxLock, 0) + " %";
  }

  // Fault memory: engine (via the ECU dongle) and Haldex (via OpenHaldex).
  var faultGroup = "01";
  function codeRows(json) {
    var o = {};
    try { o = JSON.parse(json); } catch (e) {}
    if (!o.state) return '<div class="row dim">Not read yet</div>';
    if (o.state === "busy") return '<div class="row dim">Reading…</div>';
    if (o.state === "error") return '<div class="row dim">' + (o.message || "Error") + "</div>";
    if (!o.dtcs || !o.dtcs.length) return '<div class="row dim">No fault codes</div>';
    return o.dtcs.map(function (d) {
      return '<div class="row">' + d.code + '<span class="val">' + (d.active ? "active" : d.confirmed ? "stored" : "pending") + "</span></div>";
    }).join("");
  }
  // Fault memory (#1330): every module the bridge reaches through the gateway, like a VCDS auto-scan.
  // 22 is also readable through OpenHaldex (its own group). Old KWP modules are listed as VCDS only.
  function faultState() { try { return typeof B.faultState === "function" ? JSON.parse(B.faultState()) : null; } catch (e) { return null; } }
  var FAULT_BUSY = { scan: "Scanning", probe: "Finding modules", clear: "Clearing" };
  function faultBadge(m) {
    if (m.count > 0) return m.count;
    if (m.count === 0) return "0";
    return { unknown: "find", notfound: "—", noreply: "no reply", refused: "refused" }[m.state] || "—";
  }
  function faultCodes(m) {
    var h = (m.dtcs || []).map(function (d) {
      // Like VCDS: the VW fault number, the SAE code, the text (#1382). An older bridge only sends code.
      var head = d.num !== undefined ? d.num + (d.sae ? " · " + d.sae : "") : d.code;
      return '<div class="row dtc-row"><span class="dnum">' + esc(head) + "</span>" + (d.text ? '<span class="dtext">' + esc(d.text) + "</span>" : "") +
        '<span class="val">' + (d.active ? "active" : d.confirmed ? "stored" : "intermittent") + "</span></div>";
    }).join("");
    if (!h) h = '<div class="row dim">' + (m.count === 0 ? "No fault codes" : m.state === "unknown" ? "Not found yet: Find… looks for it" :
      m.state === "notfound" ? "Didn't answer: VCDS reaches it, S1 Dash may not" : !m.at ? "Not scanned yet" : esc(m.msg || "No codes read")) + "</div>";
    else if (m.msg) h += '<div class="row dim">' + esc(m.msg) + "</div>";
    return h;
  }
  function renderFaults() {
    var v = snap.v, fs = faultState();
    if (!fs) {   // an older bridge: engine and OpenHaldex only
      $("fault-list").innerHTML = '<div class="row head' + (faultGroup === "01" ? " sel" : "") + '" data-group="01">01 Engine electronics<span class="badge' + (v.dtcEcu ? " warn" : "") + '">' + num(v.dtcEcu, 0) + "</span></div>" +
        (faultGroup === "01" ? codeRows(B.ecuDtcs()) : "") + hxGroup(v);
    } else {
      var pick = (settings.faultMods || "").split(",").filter(Boolean);
      var ecuUp = !snap.s.ecu || snap.s.ecu.indexOf("connected") === 0 || snap.s.ecu === "demo";
      var line = fs.busy ? (FAULT_BUSY[fs.busy] || fs.busy) + (fs.progress ? ": " + fs.progress : "…") :
        faultAsked && !ecuUp && Date.now() - faultAsked < 600000 ? "waiting for the ECU link (" + snap.s.ecu + ")" :
        fs.notice || (fs.at ? "last scan " + ago((Date.now() - fs.at) / 1000) : "not scanned yet");
      var h = '<div class="row" id="f-top">Modules<span class="val' + (fs.notice && !fs.busy ? " warn" : "") + '">' + esc(line) + '</span>' +
        '<span class="btn" id="f-pick">Choose…</span><span class="btn" id="f-probe">Find…</span></div>';
      fs.modules.forEach(function (m) {
        if (!m.uds || (pick.length && pick.indexOf(m.addr) < 0)) return;
        h += '<div class="row head' + (faultGroup === m.addr ? " sel" : "") + '" data-group="' + m.addr + '">' + m.addr + " " + esc(m.name) +
          (m.critical || m.id ? '<span class="sub">' + [m.critical ? "watched" : "", m.id && m.addr !== "01" ? "id " + m.id : ""].filter(Boolean).join(" · ") + "</span>" : "") +
          '<span class="badge' + (m.count > 0 ? " warn" : "") + '">' + faultBadge(m) + "</span></div>";
        if (faultGroup === m.addr) h += faultCodes(m);
      });
      h += hxGroup(v);
      var old = fs.modules.filter(function (m) { return !m.uds; }).map(function (m) { return m.addr + " " + m.name; });
      h += '<div class="row dim" style="font-size:15px;white-space:normal">VCDS only (older protocol the bridge can\'t speak): ' + esc(old.join(", ")) + "</div>";
      if (typeof B.faultExport === "function" && fs.at) h += '<div class="row" id="f-export">Export the codes<span class="sub">share as text · text + CSV in Downloads</span><span class="chev">›</span></div>';
      // Refused only because no revs or speed came in: the driver can say the engine is off.
      if (fs.force && !fs.busy) h = h.replace('<div class="row head', '<div class="row" id="f-anyway">The engine is off: clear anyway<span class="chev">›</span></div><div class="row head');
      $("fault-list").innerHTML = h;
      if ($("f-anyway")) $("f-anyway").onclick = function () {
        openModal("Clear anyway?", "Only if the car is parked with the engine off (ignition on). S1 Dash can't read the revs or the speed to check. If it sees the car moving or revving it still won't clear.", "", "Clear",
          function () { faultGo(typeof B.faultClearAnyway === "function" ? B.faultClearAnyway(fs.force) : B.faultClear(fs.force)); });
      };
      $("f-pick").onclick = faultPick;
      if ($("f-export")) $("f-export").onclick = function () {
        var where = B.faultExport();
        openModal("Fault codes exported", "Saved: " + where + ". Pick an app in the share sheet to send the list.", "", null, null);
      };
      $("f-probe").onclick = faultProbeAsk;
    }
    var heads = document.querySelectorAll("#fault-list .head");
    for (var i = 0; i < heads.length; i++) heads[i].onclick = function () { var g = this.getAttribute("data-group"); faultGroup = faultGroup === g ? "" : g; renderFaults(); };
  }
  function hxGroup(v) {
    return '<div class="row head' + (faultGroup === "hx" ? " sel" : "") + '" data-group="hx">22 All-wheel drive · via OpenHaldex<span class="badge' + (v.dtcHaldex ? " warn" : "") + '">' + num(v.dtcHaldex, 0) + "</span></div>" +
      (faultGroup === "hx" ? codeRows(B.haldexDtcs()) : "");
  }
  function faultPick() {
    var fs = faultState(), pick = (settings.faultMods || "").split(",").filter(Boolean);
    var mods = fs.modules.filter(function (m) { return m.uds; });
    var on = {}; mods.forEach(function (m) { on[m.addr] = !pick.length || pick.indexOf(m.addr) >= 0; });
    function list() {
      return mods.map(function (m) { return '<div class="row" data-fpick="' + m.addr + '"><span class="box' + (on[m.addr] ? " on" : "") + '"></span>' + m.addr + " " + esc(m.name) + "</div>"; }).join("");
    }
    openModal("Modules to scan", "Scan reads these, one at a time. The watched ones are also counted while driving.", list(), "Save", function () {
      var sel = mods.filter(function (m) { return on[m.addr]; }).map(function (m) { return m.addr; });
      var v = sel.length === mods.length ? "" : sel.join(",");
      B.setSetting("faultMods", v); settings.faultMods = v; renderFaults();
    });
    $("m-list").onclick = function (e) {
      var r = e.target.closest && e.target.closest("[data-fpick]");
      if (!r) return;
      var a = r.getAttribute("data-fpick"); on[a] = !on[a]; $("m-list").innerHTML = list();
    };
  }
  function faultProbeAsk() {
    openModal("Find the modules", "Ignition on, car parked. S1 Dash asks each module for its name and reads nothing else: about a minute. Needs the SimosTools bridge.",
      '<div class="row" id="f-sweep">Also try every other address (about 2 min)<span class="chev">›</span></div>', "Find", function () { faultGo(B.faultProbe(false)); });
    $("f-sweep").onclick = function () { closeModal(); faultGo(B.faultProbe(true)); };
  }
  var faultAsked = 0;   // a scan/find/clear waits in the ECU thread's queue until the dongle connects
  function faultGo(ok) {
    if (ok) faultAsked = Date.now();
    if (ok === false) openModal("No ECU link", "Fault memory talks to the car through the ECU adapter: set one up in Settings › Engine ECU.", "", null, null);
    setTimeout(renderFaults, 300);
  }
  $("f-read").onclick = function () {
    if (faultGroup === "hx") { B.haldexDtcRead(); setTimeout(renderFaults, 300); return; }
    if (typeof B.faultScan === "function") faultGo(B.faultScan()); else { B.ecuDtcRead(); setTimeout(renderFaults, 300); }
  };
  $("f-clear").onclick = function () {
    var fs = faultState();
    if (faultGroup === "hx" || !fs) {
      var hx = faultGroup === "hx";
      openModal("Clear " + (hx ? "Haldex" : "engine") + " fault codes?", "Car stationary, engine off or idling. Codes for faults that are still there will come back.", "", "Clear",
        function () { if (hx) B.haldexDtcClear(); else B.ecuDtcClear(); setTimeout(renderFaults, 500); });
      return;
    }
    var m = fs.modules.filter(function (x) { return x.addr === faultGroup && x.uds; })[0];
    var text = "Only with the car parked: engine off with the ignition on (or idling at 0 km/h). This erases the stored codes; faults that are still there come back. Nothing else is changed.";
    openModal(m ? "Clear " + m.addr + " " + m.name + "?" : "Clear fault codes?", m ? (m.dtcs || []).map(function (d) { return d.code; }).join(", ") + (m.dtcs && m.dtcs.length ? ". " : "") + text : text,
      '<div class="row" id="f-clear-all">Clear every module ticked for scanning<span class="chev">›</span></div>', m ? "Clear" : null,
      m ? function () { faultGo(B.faultClear(m.addr)); } : null);
    $("f-clear-all").onclick = function () {
      openModal("Clear every ticked module?", text, "", "Clear all", function () { faultGo(B.faultClear("all")); });
    };
  };

  // Logger
  /** Auto-record (#1300): WOT, a map slot, or both. The cruise stalk is the map menu, so old cruise settings mean WOT. */
  function autoLogMode() { var a = settings.autoLog || "off"; return a === "cruise" || a === "either" ? "pedal" : a; }
  var AUTO_NAMES = { off: "Off", pedal: "WOT", slot: "Map slot", both: "WOT + map" };
  var AUTO_BTN = { off: "Off", pedal: "WOT", slot: "Map", both: "Both" };
  function autoRows() {
    var cur = autoLogMode(), slot = parseInt(settings.autoLogSlot || "2", 10), names = slotNames();
    var h = '<div class="row"><span style="white-space:nowrap">Auto-record</span><span class="val"></span>' + ["off", "pedal", "slot", "both"].map(function (k) {
      return '<span class="btn' + (k === cur ? " on" : "") + '" data-alog="' + k + '">' + AUTO_BTN[k] + "</span>";
    }).join("") + "</div>";
    if (cur === "slot" || cur === "both") {
      h += '<div class="row"><span style="white-space:nowrap">Map slot</span><span class="val"></span>' + [1, 2, 3, 4, 5, 6].map(function (n) {
        return '<span class="btn' + (n === slot ? " on" : "") + '" data-aslot="' + n + '" title="' + esc(names[n - 1] || "") + '">' + n + "</span>";
      }).join("") + "</div>";
      if (settings.mapSlot !== "1") h += '<div class="row dim warn" style="font-size:15px;white-space:normal">Map slot reading is off (Settings › Map slots): it needs that to know which map runs.</div>';
    }
    return h + '<div class="row dim" style="font-size:15px;white-space:normal">' +
      (cur === "off" ? "Records only when you tap the button." :
       "WOT: each pull over 70 % pedal, 2 s before to 5 s after; pulls under 10 s apart make one log." +
       (cur !== "pedal" ? " Map: the whole time MAP " + slot + " runs. Switch to it to start a log, away to end it." : "")) + "</div>";
  }
  var recStart = 0, recShown = "";
  function renderLogger() {
    var info = JSON.parse(B.logInfo());
    // Red dot = recording by hand, blue = auto-record caught a pull or cruise (as in SimosTools).
    var auto = !info.active && (info.auto || snap.logMode === "auto");
    $("rec").className = "rec" + (info.active ? " on" : auto ? " on auto" : "");
    // While recording, every logged ECU value is read each cycle; the real rate is the ECU's cycles per second.
    var hz = snap.s.ecuRate ? snap.s.ecuRate + " rows/s" : "10 rows/s";
    $("rec-note").textContent = info.active ? "Recording · " + hz : auto ? "Auto · " + (snap.logWhy || info.why || "trigger") + " · " + hz : "Tap to record";
    if (!info.active && !auto) $("rec-time").textContent = "00:00";
    // Auto-record is chosen right here: WOT (pedal over 70 %) is the one to use when the cruise stalk is the map menu.
    var ls = typeof B.logState === "function" ? logState() : null;
    $("log-list").innerHTML = autoRows() +
      '<div class="row" id="lg-folder"><span style="white-space:nowrap">Saved logs</span><span class="val one">' + info.sessions + (ls ? " · " + esc((ls.folder || "Documents/S1Dash/logs").split("/").slice(-2).join("/")) : "") + "</span>" +
        (ls ? '<span class="btn">Change…</span>' : "") + "</div>" +
      (ls ? '<div class="row" id="lg-sync">Upload<span class="val">' + esc(logLine(ls)) + '</span><span class="btn">' + (ls.paired ? "Sync now" : "Set up…") + "</span></div>" +
        '<div class="row" id="lg-simos">SimosTools logs<span class="val">' + esc(ls.simos || "folder not picked") + '</span><span class="btn">' + (ls.simos ? "Change…" : "Pick…") + "</span></div>" : "") +
      '<div class="row dim" style="font-size:15px;white-space:normal">Every ECU, Haldex and battery value S1 Dash reads. While recording, all of them are read each ECU cycle, one row per cycle.' +
      (typeof B.logState === "function" ? " Each log is also saved as a SimosTools file (simos_…) for YakTuner and ECUxPlot" + (/^ready/.test(snap.s.hsl || "") ? ", recorded over HSL." : ".") : "") + "</div>";
  }
  // The logger screen's own controls (rebuilt with the list).
  $("log-list").addEventListener("click", function (e) {
    var b = e.target.closest && e.target.closest("[data-alog]");
    if (b) { var v = b.getAttribute("data-alog"); B.setSetting("autoLog", v); settings.autoLog = v; renderLogger(); return; }
    var sl = e.target.closest && e.target.closest("[data-aslot]");
    if (sl) { var n = sl.getAttribute("data-aslot"); B.setSetting("autoLogSlot", n); settings.autoLogSlot = n; renderLogger(); return; }
    var row = e.target.closest && e.target.closest("#lg-sync, #lg-simos, #lg-folder");
    if (!row) return;
    var ls = logState();
    if (row.id === "lg-folder") {
      if (!ls.folder || ls.folder === "Documents/S1Dash/logs") { B.logPickFolder(); return; }
      openModal("Where log copies go", "Now: " + ls.folder + ". Every finished log is also copied there (the uploader keeps reading S1 Dash's own copy).", "", "Pick another…", function () { B.logPickFolder(); });
      $("m-list").innerHTML = '<div class="row" id="lg-folder-reset">Back to Documents/S1Dash/logs<span class="chev">›</span></div>'; $("m-list").style.display = "block";
      $("lg-folder-reset").onclick = function () { B.logFolderReset(); closeModal(); setTimeout(renderLogger, 500); };
      return;
    }
    if (row.id === "lg-simos") { B.logPickSimos(); return; }
    if (ls.paired) { B.logSyncNow(); setTimeout(renderLogger, 800); }
    else { go("settings"); setCat = "logs"; renderSettings(); }
  });
  $("rec-btn").onclick = function () {
    var info = JSON.parse(B.logInfo());
    if (!info.active && replayLive()) { openModal("Not while replaying", "The logger records the car, not a replayed log. Close the replay first (✕ on its bar).", "", null, null); return; }
    if (info.active) B.logStop(); else { B.logStart(); recStart = Date.now(); }
    setTimeout(renderLogger, 150);
  };

  // ECU files: five CAL slots. SimosTools does the flash; this screen checks before and after.
  var tuneShown = "";
  var CHK = { pass: "✓", warn: "!", fail: "✕", wait: "…" };
  function checkRows(checks) {
    return checks.map(function (c) {
      return '<div class="row"><span class="chk ' + c.state + '">' + (CHK[c.state] || "") + "</span>" + esc(c.label) + '<span class="det">' + esc(c.detail) + "</span></div>";
    }).join("");
  }
  function softKey(id, label, cls, fn) {
    var el = $(id);
    el.textContent = label || "";
    el.className = "sk " + (id === "tune-left" ? "bl" : "br") + (cls ? " " + cls : "");
    el.onclick = fn || null;
    el.style.display = label ? "block" : "none";
  }
  function renderTune() {
    var json = B.calState();
    if (json === tuneShown) return;
    tuneShown = json;
    var o = JSON.parse(json), h = "";
    if (o.message) h += '<div class="row alert">' + esc(o.message) + "</div>";
    if (!o.state) {
      h += '<div class="row head">CAL slots · flashed by SimosTools</div>';
      o.slots.forEach(function (s) {
        var n = s.slot + 1;
        if (!s.name) { h += '<div class="row dim">Slot ' + n + ' · empty<span class="val"></span><span class="btn" data-pick="' + s.slot + '">Add…</span></div>'; return; }
        h += '<div class="row">' + n + " · " + esc(s.name) + (s.last ? '<span class="sub">last flashed ' + esc(s.last) + "</span>" : "") +
          '<span class="val"></span><span class="btn" data-prep="' + s.slot + '">Flash…</span><span class="btn" data-pick="' + s.slot + '">Replace</span><span class="btn" data-clear="' + s.slot + '">✕</span></div>';
      });
      h += '<div class="row note">"Last flashed" is what you confirmed here. The ECU can\'t say which file it holds.</div>';
      softKey("tune-left", "Back", "", function () { window.goBack(); });
      softKey("tune-right", "");
    } else if (o.state === "check") {
      h += '<div class="row head">Before flashing · ' + esc(o.name) + "</div>" + checkRows(o.checks) +
        '<div class="row note">Ignition on, engine off. Take out any other dongle, and keep the phone or head unit powered.</div>';
      softKey("tune-left", "Cancel", "", function () { B.calCancel(); tuneShown = ""; });
      softKey("tune-right", o.canFlash ? "Open SimosTools" : "Waiting for checks", o.canFlash ? "go" : "off", o.canFlash ? function () {
        openModal("Flash in SimosTools?", "Take out any other dongle. S1 Dash lets go of its dongle and leaves it alone until you say the flash is over. In SimosTools, choose " + o.name + " from Downloads and confirm.", "", "Open SimosTools",
          function () { var err = B.calStart(); tuneShown = ""; if (err) openModal("Not started", err, "", null, null); });
      } : null);
    } else if (o.state === "handoff") {
      h += '<div class="row head">Flashing in SimosTools · ' + esc(o.name) + "</div>" +
        '<div class="row">File in Downloads<span class="det">' + esc(o.file || "") + "</span></div>" +
        '<div class="row">Dongle<span class="det">Released until you tap below</span></div>' +
        '<div class="row note">Don\'t switch off the ignition or close SimosTools during the flash. When SimosTools says it\'s done, close it, switch the ignition off and on, and tap Flash finished.</div>' +
        '<div class="row" id="tune-reopen">Back to SimosTools<span class="chev" style="margin-left:auto">↗</span></div>' +
        '<div class="row dim" id="tune-noflash">I didn\'t flash it<span class="chev" style="margin-left:auto">›</span></div>';
      softKey("tune-left", "");
      softKey("tune-right", "Flash finished", "go", function () { B.calFinished(); tuneShown = ""; });
    } else if (o.state === "verify") {
      h += '<div class="row head">Health check · ' + esc(o.name) + "</div>" + checkRows(o.checks) +
        '<div class="row note">Nothing is cleared here. Clear codes in Fault memory when you\'re ready, after any tests that need them.</div>';
      softKey("tune-left", "");
      softKey("tune-right", "Finish", "go", function () {
        var waiting = o.checks.some(function (c) { return c.state === "wait"; });
        if (!waiting) { B.calFinalise(); tuneShown = ""; return; }
        openModal("Finish now?", "Some checks haven't finished. This records the slot as flashed anyway.", "", "Finish", function () { B.calFinalise(); tuneShown = ""; });
      });
    }
    $("tune-list").innerHTML = h;
    function each(sel, fn) { var r = document.querySelectorAll("#tune-list " + sel); for (var i = 0; i < r.length; i++) r[i].onclick = fn; }
    each("[data-pick]", function () { B.calPick(parseInt(this.getAttribute("data-pick"), 10)); tuneShown = ""; });
    each("[data-prep]", function () { B.calPrepare(parseInt(this.getAttribute("data-prep"), 10)); tuneShown = ""; });
    each("[data-clear]", function () {
      var n = parseInt(this.getAttribute("data-clear"), 10);
      openModal("Empty slot " + (n + 1) + "?", "This only removes the file from S1 Dash, not from the ECU.", "", "Empty", function () { B.calClear(n); tuneShown = ""; });
    });
    if ($("tune-reopen")) $("tune-reopen").onclick = function () { B.calReopen(); };
    if ($("tune-noflash")) $("tune-noflash").onclick = function () {
      openModal("Didn't flash it?", "Only say so if SimosTools never started writing. S1 Dash takes the dongle back straight away.", "", "I didn't flash", function () { B.calCancel(); tuneShown = ""; });
    };
  }

  // Settings
  // Pickers for Settings > Dials.
  function pickFrom(title, opts, cur, onPick) {
    var h = opts.map(function (o) { return '<div class="row' + (o[0] === cur ? " sel" : "") + '" data-pick="' + o[0] + '">' + esc(o[1]) + "</div>"; }).join("");
    openModal(title, "", h, null, null);
    var rows = document.querySelectorAll("#m-list [data-pick]");
    for (var i = 0; i < rows.length; i++) rows[i].onclick = function () { var k = this.getAttribute("data-pick"); closeModal(); onPick(k); };
  }
  function pickDial(slot) {
    var label = DIAL_SLOTS.filter(function (d) { return d[0] === slot; })[0][1];
    pickFrom(label, Object.keys(DIAL_METRICS).map(function (k) { return [k, DIAL_METRICS[k].name]; }), dialKey(slot), function (k) {
      B.setSetting(slot, k); settings[slot] = k; buildDials(); renderSettings();
    });
  }
  function pickCentre(i) {
    pickFrom(CENTRE_SLOTS[i][1], Object.keys(CENTRE).map(function (k) { return [k, CENTRE[k][1]]; }), centreKey(i), function (k) {
      B.setSetting(CENTRE_SLOTS[i][0], k); settings[CENTRE_SLOTS[i][0]] = k; renderSettings();
    });
  }

  // ---------- Android permissions the optional features need (#1060, #1061) ----------
  var PERMS = {
    overlay: ["Display over other apps", "the floating S1 button, and opening when this unit starts"],
    notif: ["Notifications", "shows S1 Dash staying connected in the background, with Disconnect"],
    battery: ["Battery: not restricted", "otherwise Android may stop S1 Dash behind CarPlay"],
    bluetooth: ["Bluetooth (nearby devices)", "to reach the ECU dongle"],
    listener: ["Notification access", "the song and the next turn on the centre display"],
    location: ["Location", "GPS for Chrono, trips and Track the car"],
    sms: ["SMS", "to answer WHERE and STATUS texts"]
  };
  function permState() { try { return JSON.parse(B.permState()); } catch (e) { return {}; } }
  function missingPerms() { var st = permState(); return Object.keys(PERMS).filter(function (k) { return st[k] === false; }); }
  function permRows() {
    var st = permState(), keys = Object.keys(PERMS).filter(function (k) { return st[k] !== undefined; });
    if (!keys.length) return '<div class="row dim">Nothing needed for the features that are on</div>';
    return keys.map(function (k) {
      return '<div class="row' + (st[k] ? "" : " alert") + '">' + PERMS[k][0] + '<span class="sub">' + PERMS[k][1] + "</span>" +
        (st[k] ? '<span class="val">allowed</span>' : '<span class="val"></span><span class="btn" data-perm="' + k + '">Grant…</span>') + "</div>";
    }).join("");
  }
  // Back from Android's settings, or after a permission prompt: show the new state.
  window.permsChanged = function () { if (current === "settings") renderSettings(); };
  // Once per set of missing permissions: offer to set them up, so nothing silently doesn't work.
  function promptPerms() {
    if (typeof B.permState !== "function") return;
    var miss = missingPerms(), sig = miss.slice().sort().join(",");
    if (!miss.length || settings.permPrompted === sig || $("modal").className.indexOf("on") >= 0) return;
    B.setSetting("permPrompted", sig); settings.permPrompted = sig;
    var list = miss.map(function (k) { return '<div class="row">' + PERMS[k][0] + '<span class="sub">' + PERMS[k][1] + "</span></div>"; }).join("");
    openModal("Android permissions needed", "Some features you have on need a permission. Grant them in Settings › Permissions.", list, "Set up", function () {
      go("settings");
      setTimeout(function () { var h = $("perm-head"); if (h) h.scrollIntoView(); }, 50);
    });
  }

  // Expected-peak-boost buttons in the chosen pressure unit: [step shown, the same step in bar]. Stored in bar.
  function boostSteps(kind) {
    var pu = unitOf(kind || "pressure");
    if (kind === "tyre" && pu === "psi") return [-1, -0.5, 0.5, 1].map(function (d) { return [d, +(d / 14.5038).toFixed(5)]; });
    var s = pu === "psi" ? [1, 0.1] : pu === "kPa" ? [10, 1] : [0.1, 0.01], k = pu === "psi" ? 1 / 14.5038 : pu === "kPa" ? 0.01 : 1;
    return [-s[0], -s[1], s[1], s[0]].map(function (d) { return [d, +(d * k).toFixed(5)]; });
  }

  function opt(id) { return $(id) || {}; }
  var setCat = null;   // the open settings page, null = the page list
  var startCat = (location.search.match(/[?&]cat=(\w+)/) || [])[1] || null;   // ?cat=<page> opens one first (README screenshots)
  // ---------- Dragy (GPS box): open its app, or check what it sends ----------
  var dragyNote = "GPS box: its app, or check what it sends";
  function openDragy() {
    if (!B.openDragy || !B.openDragy()) openModal("No Dragy app", "The Dragy app isn't installed on this unit. Install it from the app store, or use it on your phone.", "", null, null);
  }
  function dragyCheck() {
    dragyNote = "Listening for 20 s…"; if ($("dragy-val")) $("dragy-val").textContent = dragyNote;
    openModal("Checking the Dragy", "Switch the Dragy on and close the Dragy app first: it takes the only connection. S1 Dash listens for 20 seconds and saves what it sends.", "", null, null);
    B.dragyCheck();
  }
  window.dragyResult = function (j) {
    var o = {}; try { o = JSON.parse(j); } catch (e) {}
    dragyNote = o.found ? (o.lines || 0) + " lines" + (o.fix ? ", fix, " + o.sats + " satellites" : ", no fix") : "not found";
    if ($("dragy-val")) $("dragy-val").textContent = dragyNote;
    openModal(o.found ? "Dragy: " + (o.name || "") : "Dragy not found", o.note || "", o.sample ? '<div class="row dim" style="font-family:monospace;font-size:15px">' + esc(o.sample) + "</div>" : "", null, null);
  };
  function renderSettings() {
    settings = JSON.parse(B.settings());
    var s = snap.s, h = "";
    function radio(key, val, label, sub) {
      return '<div class="row" data-set="' + key + '" data-val="' + val + '"><span class="radio' + (settings[key] === val ? " on" : "") + '"></span>' + label + (sub ? '<span class="sub">' + sub + "</span>" : "") + "</div>";
    }
    // One row per quantity, its choices as buttons; the chosen one is highlighted.
    function unitRow(key, label, opts) {
      var cur = settings[key] || opts[0][0];
      return '<div class="row">' + label + '<span class="val"></span>' + opts.map(function (o) {
        return '<span class="btn' + (o[0] === cur ? " on" : "") + '" data-unit="' + key + '" data-uval="' + o[0] + '">' + o[1] + "</span>";
      }).join("") + "</div>";
    }
    function toggle(key, label, sub) {
      var on = settings[key] === "1";
      return '<div class="row" data-set="' + key + '" data-val="' + (on ? "0" : "1") + '"><span class="box' + (on ? " on" : "") + '"></span>' + label + (sub ? '<span class="sub">' + sub + "</span>" : "") + "</div>";
    }
    var gears = [];
    try { gears = JSON.parse(B.clutchInfo()).gears; } catch (e) {}
    // Settings pages: each fits the screen without scrolling, rows two to a line; .wide takes the whole line.
    function wide(row) { return row.replace('<div class="row', '<div class="row wide'); }
    function stat(id, label, text) { return '<div class="row dim">' + label + '<span class="val" id="' + id + '">' + esc(text || "--") + "</span></div>"; }
    // #1307: Wireless debugging back after a restart, on the home Wi-Fi only.
    function adbHomeRows() {
      var a = parseOr("adbHomeState") || {}, homes = a.homes || [], here = a.ssid && homes.indexOf(a.ssid) < 0;
      var h = toggle("adbHome", "Wireless debugging at home", "back on after a restart, home Wi-Fi only") +
        '<div class="row" id="adb-wifi"><span style="white-space:nowrap">Home Wi-Fi</span><span class="val" style="padding-left:12px">' + esc(homes.join(", ") || "not set") + '</span><span class="btn">' +
        (here ? "Add " + esc(a.ssid) : homes.length ? "Clear" : "Use this Wi-Fi") + "</span></div>";
      var pk = esc(a.pkg || "com.louij2.s1dash"), need = [];
      if (!a.granted) need.push("adb shell pm grant " + pk + " android.permission.WRITE_SECURE_SETTINGS");
      if (a.bgLocation === false) need.push("adb shell pm grant " + pk + " android.permission.ACCESS_BACKGROUND_LOCATION");   // the Wi-Fi name after a restart
      if (settings.adbHome === "1") h += !need.length ? wide(stat("adb-st", "Wireless debugging", a.status)) :
        wide('<div class="row dim" style="font-size:15px;white-space:normal">One-off, from a computer over ADB: ' + need.join(" ; ") + "</div>");
      return h;
    }
    function link(id, label, val, chev) { return '<div class="row" id="' + id + '">' + label + '<span class="val">' + esc(val || "") + '</span><span class="chev">' + (chev || "›") + "</span></div>"; }
    var UNITS_SHORT = { bar: "bar", psi: "psi", kPa: "kPa", C: "°C", F: "°F", kmh: "km/h", mph: "mph" };
    var cats = [];
    function cat(key, title, sum, html, alert) { cats.push({ key: key, title: title, sum: sum, html: html, alert: !!alert }); }

    cat("display", "Display", pick([["s1", "S1 cluster"], ["quattro", "A1 quattro"], ["mmi", "MMI black"]], settings.theme)[1] +
        (settings.uiScale && settings.uiScale !== "100" ? " · " + settings.uiScale + " %" : ""),
      wide(unitRow("theme", "Theme", [["s1", "S1 cluster"], ["quattro", "A1 quattro"], ["mmi", "MMI black"]])) +
      wide(unitRow("uiScale", "Screen size", [["100", "Auto fit"], ["90", "90 %"], ["80", "80 %"], ["70", "70 %"]])) +
      toggle("dtcIndicator", "Fault light in the header"));

    cat("units", "Units", [settings.unitPressure, (settings.unitTyre || "psi") + " tyres", settings.unitTemp, settings.unitSpeed].map(function (u) { return UNITS_SHORT[u] || u; }).join(", "),
      wide(unitRow("unitPressure", "Boost & engine", [["bar", "bar"], ["psi", "psi"], ["kPa", "kPa"]])) +
      wide(unitRow("unitTyre", "Tyres", [["psi", "psi"], ["bar", "bar"], ["kPa", "kPa"]])) +
      wide(unitRow("unitTemp", "Temperature", [["C", "°C"], ["F", "°F"]])) +
      wide(unitRow("unitSpeed", "Speed", [["kmh", "km/h"], ["mph", "mph"]])) +
      wide(unitRow("unitTorque", "Torque", [["Nm", "Nm"], ["lbft", "lb-ft"]])) +
      wide(unitRow("unitPower", "Power", [["PS", "PS"], ["hp", "hp"], ["kW", "kW"]])));

    if (typeof B.nowPlaying === "function")
      cat("centre", "Centre display", [settings.disNav === "1" ? "next turn" : "", settings.disMedia === "1" ? "now playing" : ""].filter(String).join(", ") || "dials only",
        wide(toggle("disNav", "Next turn", "from Google Maps, Waze, OsmAnd…; takes the display 1 km before a turn")) +
        wide(toggle("disMedia", "Now playing", "song, cover and controls; tap the display to change page")) +
        wide(toggle("disMediaPop", "Show each new song for a few seconds")) +
        (typeof B.mediaSources === "function" ? wide(link("media-src", "What S1 Dash can see", "players and navigation apps")) : ""));

    cat("dials", "Dials", DIAL_METRICS[dialKey("dialL")].name + " · " + DIAL_METRICS[dialKey("dialR")].name,
      unitRow("needleFeel", "Needles", [["smooth", "Smooth"], ["sport", "Sport"]]) +
      '<div class="row" id="dials-reset">Default dials<span class="val"></span><span class="btn">Reset</span></div>' +
      '<div class="row wide">Expected peak boost<span class="val">' + fmt("bar", parseFloat(settings.boostTarget) || 1.8, 2) + '</span>' +
        boostSteps().map(function (d) { return '<span class="btn" data-step="' + d[1] + '">' + (d[0] < 0 ? "−" : "+") + Math.abs(d[0]) + "</span>"; }).join("") + "</div>" +
      DIAL_SLOTS.map(function (d, i) {
        return '<div class="row" data-dslot="' + d[0] + '">' + d[1] + '<span class="val">' + DIAL_METRICS[dialKey(d[0])].name + '</span><span class="chev">›</span></div>' +
          '<div class="row" data-cslot="' + i + '">' + CENTRE_SLOTS[i][1] + '<span class="val">' + CENTRE[centreKey(i)][1] + '</span><span class="chev">›</span></div>';
      }).join(""));

    cat("car", "Your car", picMode() === "own" ? "your photo" : pick(PAINTS, settings.carPaint)[1],
      wide(unitRow("menuStyle", "Car page", [["tiles", "Classic"], ["ring", "Ring round the car"]])) +
      wide(unitRow("carPicture", "Picture", [["photo", "S1 photo"], ["own", "Your photo"], ["drawn", "Drawing"]])) +
      (picMode() === "own" ? wide('<div class="row">Your photo<span class="val"></span><span class="btn" id="photo-pick">Change…</span><span class="btn" id="photo-lights">Lights…</span><span class="btn" id="photo-lamp">Headlight…</span><span class="btn" id="photo-clear">Remove</span></div>') :
        wide('<div class="row">Paint<span class="val">' + pick(PAINTS, settings.carPaint)[1] + '</span><span class="btn" id="pick-paint">Choose…</span></div>')) +
      (picMode() === "drawn" ? wide(unitRow("carRoof", "Contrast roof", ROOFS.map(function (r) { return [r[0], r[0] === "body" ? "None" : r[1]]; }))) : "") +
      wide(unitRow("startupAnim", "Start-up", [["1", "New"], ["classic", "Classic"], ["0", "Off"]])) +
      (settings.startupAnim === "1" ? '<div class="row">Start-up logo<span class="val">' + (introLogo() ? "yours" : "S1 badge") + '</span><span class="btn" id="logo-pick">Choose…</span>' + (introLogo() ? '<span class="btn" id="logo-clear">Remove</span>' : "") + "</div>" : "") +
      wide(unitRow("openScreen", "Then open", [["perf", "Performance"], ["last", "Last screen"], ["menu", "Car page"]])) +
      toggle("needleSweep", "Needle sweep at start") +
      wide('<div class="row">Clutch estimate: learned gears<span class="val">' + (gears.length ? gears.join(" ") : "none yet, cruise in each gear") + '</span><span class="btn" id="clutch-reset">Reset</span></div>'));

    var bkHtml = "", bkAlert = false;
    if (typeof B.ohBackups === "function") {
      var bk = { list: [] };
      try { bk = JSON.parse(B.ohBackups()); } catch (e) {}
      var nHere = bk.list.filter(function (b) { return b.where !== "server"; }).length, newest = bk.list[0];
      bkAlert = !!cfgWarning();
      bkHtml = (bkAlert ? wide('<div class="row alert" id="bk-warn">Settings changed since the backup<span class="btn" style="margin-left:auto">Fix…</span></div>') : "") +
        wide('<div class="row">Backups<span class="val">' + (newest ? nHere + " here, newest " + when(newest.at) : "none yet") + '</span><span class="btn" id="bk-now">Back up now</span><span class="btn" id="bk-restore">Restore…</span></div>') +
        wide('<div class="row">Backup server<span class="sub">blank = the paired s1-logs server</span><input id="bk-server" value="' + esc(settings.backupServer || "") + '" placeholder="the s1-logs server"></div>') +
        wide(stat("st-bk", "Last backup", s.ohRestore || s.ohBackupMsg || "made by itself when the settings change"));
    }
    cat("haldex", "OpenHaldex", settings.ohEnabled === "1" ? (s.oh || "--") : "off",
      toggle("ohEnabled", "Use OpenHaldex", "over its Wi-Fi") + stat("st-oh", "Status", s.oh) +
      wide('<div class="row">Address<span class="sub">auto finds it, also on this unit’s hotspot</span><input id="oh-host" value="' + esc(settings.ohHost) + '" placeholder="auto"></div>') +
      wide(stat("st-ohat", "Using", s.ohAt)) + bkHtml, bkAlert);

    cat("ecu", "Engine ECU", settings.ecuAdapter === "none" ? "off" : (s.ecu || "--"),
      wide(unitRow("ecuAdapter", "Adapter", [["none", "None"], ["bridge", "SimosTools dongle"], ["elm", "ELM327 (slower)"]])) +
      wide('<div class="row">Dongle<span class="val">' + (settings.ecuMac || (settings.ecuAdapter === "bridge" ? "find by name " + settings.bridgeName : "not set")) + '</span><span class="btn" id="pick-dev">Choose…</span><span class="btn" id="clear-dev">Clear</span></div>') +
      (settings.ecuAdapter === "bridge" ? wide('<div class="row">Dongle password<span class="sub">only if you set one in SimosTools</span><input id="br-pass" value="' + esc(settings.bridgePassword || "") + '" placeholder="default"></div>') : "") +
      wide(stat("st-ecu", "Status", s.ecu)) + wide(stat("st-data", "Data", dataNote())) +
      (settings.stayConnected !== undefined ? toggle("stayConnected", "Stay connected behind CarPlay") : "") +
      link("set-simos", "Open SimosTools", "frees the dongle", "↗"));

    // #1039: ECU information, read-only, like SimosTools' Get ECU Information, plus the flash record.
    var ei = typeof B.ecuInfo === "function" ? parseOr("ecuInfo") : null;
    if (ei) {
      var eiRows = (ei.rows || []).map(function (r) { return wide(stat("ei-" + r.key, r.label, r.value)); }).join("");
      var eiFl = (ei.flashes || []).map(function (f, i) {
        return wide('<div class="row' + (i ? " dim" : "") + '">' + (i ? "Earlier flash" : "Last flash") + '<span class="val">' + esc(f.date) + " · CAL " + esc(f.cal || "?") +
          " · ASW " + esc(f.asw) + (f.hsl ? ' · <b class="hsltag">HSL build</b>' : "") + "</span></div>");
      }).join("");
      var eiLast = (ei.flashes || [])[0];
      cat("ecuinfo", "ECU information", ei.busy ? "reading…" : ei.rows && ei.rows.length ? (eiLast ? "last flash " + eiLast.date + (eiLast.hsl ? " · HSL" : "") : (ei.rows[0].value || "")) : "not read yet",
        (eiRows || wide('<div class="row dim">Not read yet: S1 Dash reads it a few seconds after the ECU connects.</div>')) + eiFl +
        wide('<div class="row" id="ei-read">Read again<span class="val">' + (ei.busy ? "reading…" : ei.at ? "read " + ago((Date.now() - ei.at) / 1000) : "") + '</span><span class="btn">Read</span></div>') +
        wide('<div class="row dim" style="font-size:15px;white-space:normal">Read-only. The flash record is what SimosTools writes on each flash: date, the CAL\'s id and a check value of the software (ASW). A build that answered HSL here is marked HSL build.</div>'));
    }

    var sNames = slotNames(), sNow = slotOf(snap.v.mapSlotRaw);
    cat("slots", "Map slots", settings.mapSlot === "1" ? (sNow ? ("MAP " + sNow + " " + sNames[sNow - 1]).trim() : (s.mapSlot || "waiting for the ECU")) : "off",
      toggle("mapSlot", "Show the map slot", "switch patch + HSL, SimosTools dongle") + stat("st-slot", "Status", s.mapSlot) +
      (settings.mapSlot === "1" ? wide('<div class="row" id="slot-test">Test HSL now<span class="val" id="st-slotreply">' + esc(s.mapSlotReply || "") + '</span><span class="btn">Test</span></div>') : "") +
      wide(stat("st-slotraw", "ECU says", slotRawText())) +
      unitRow("mapSlotBase", "ECU value of map 1", [["0", "0"], ["1", "1"]]) + link("slot-how", "How to change the map") +
      sNames.map(function (n, i) { return '<div class="row">Map ' + (i + 1) + '<input data-sname="' + i + '" value="' + esc(n) + '" placeholder="name, e.g. Road"></div>'; }).join(""));

    cat("battery", "Battery & trips", settings.bm6Enabled === "1" ? (s.bm6 || "--") : "off",
      toggle("bm6Enabled", "Use the BM6", "don't use the BM6 app") + stat("st-bm6", "Status", s.bm6) +
      wide('<div class="row">Monitor<span class="sub">blank finds it by name</span><input id="bm-mac" value="' + esc(settings.bm6Mac || "") + '" placeholder="BM6"></div>') +
      wide(unitRow("bm6Type", "Battery type", [["", "Leave as is"], ["lead", "Lead-acid"], ["agm", "AGM"], ["lithium", "Lithium"]])) +
      wide('<div class="row">Parked spot to Home Assistant<span class="sub">webhook URL</span><input id="park-hook" value="' + esc(settings.parkWebhook || "") + '" placeholder="off"></div>') +
      link("set-trips", "Trips and parking"));

    // Tyres (#982): the receiver on this unit or the head unit's, targets in the pressure unit, wheels swapped after a tyre rotation.
    var tsrc = settings.tpmsSource || "off";
    function tyreTarget(key, label) {
      return '<div class="row wide">' + label + '<span class="val">' + fmt("kPag", parseFloat(settings[key]) || 0, 2) + "</span>" +
        boostSteps("tyre").map(function (d) { return '<span class="btn" data-tstep="' + key + ":" + d[1] * 100 + '">' + (d[0] < 0 ? "−" : "+") + Math.abs(d[0]) + "</span>"; }).join("") + "</div>";
    }
    cat("tyres", "Tyres (TPMS)", tsrc === "off" ? (settings.demo === "1" ? "demo" : "off") : (s.tpms || "--"),
      wide(unitRow("tpmsSource", "Source", [["off", "Off"], ["usb", "USB receiver here"], ["link", "From the head unit"], ["sim", "Simulated"]])) +
      (tsrc === "usb" || tsrc === "sim" ? toggle("tpmsRelay", "Send to the dash", "over the Wi-Fi link") : "") +
      (tsrc === "usb" ? unitRow("tpmsBaud", "Baud", [["9600", "9600"], ["19200", "19200"], ["38400", "38400"], ["115200", "115k"]]) : "") +
      tyreTarget("tpmsFront", "Front, cold") + tyreTarget("tpmsRear", "Rear, cold") +
      wide(toggle("perfTyres", "Pressures on the Performance car", "at each wheel, beside the Haldex lock")) +
      wide(unitRow("tpmsSwap", "Wheels", [["none", "As paired"], ["fr", "Front ↔ rear"], ["lr", "Left ↔ right"], ["x", "Crossed"]])) +
      wide(stat("st-tpms", "Status", s.tpms)) +
      (tsrc === "link" ? wide('<div class="row dim" style="font-size:15px;white-space:normal">Both units on the same Wi-Fi, with S1 Dash on the head unit set to “USB receiver here” and “Send to the dash”.</div>') : ""));

    var dragy = typeof B.dragyCheck === "function" ?
      wide('<div class="row">Dragy<span class="val" id="dragy-val">' + esc(dragyNote) + '</span>' +
        (typeof B.openDragy === "function" ? '<span class="btn" id="dragy-open">Open app</span>' : "") + '<span class="btn" id="dragy-check">Check</span></div>') : "";
    cat("chrono", "Chrono & logger", settings.linkRole === "sensor" ? "phone sends to the dash" : (s.gps ? "GPS " + s.gps : "laps, timers, g-force"),
      wide(unitRow("linkRole", "This device is", [["dash", "The dash"], ["sensor", "A phone sending to the dash"]])) +
      (settings.linkRole === "sensor" ? wide('<div class="row dim">Keep this phone in the car on the same Wi-Fi as the dash, with S1 Dash running. It sends its g-force and GPS.</div>') :
        toggle("chronoGps", "Use this device's GPS") +
        '<div class="row" id="chrono-noline">Start/finish line<span class="val"></span><span class="btn" id="chrono-clearline">Forget</span></div>' +
        unitRow("gSource", "G-force", [["auto", "Auto"], ["device", "Here"], ["phone", "Phone"]]) +
        unitRow("gpsSource", "GPS", [["auto", "Auto"], ["device", "Here"], ["phone", "Phone"]])) +
      wide(stat("st-link", "Status", (s.link || "") + (s.gps ? (s.link ? " · " : "") + "GPS " + s.gps : ""))) +
      wide('<div class="row" data-go="logger">Auto-record<span class="val">' + AUTO_NAMES[autoLogMode()] +
        (autoLogMode() === "slot" || autoLogMode() === "both" ? " · MAP " + esc(settings.autoLogSlot || "2") : "") + '</span><span class="chev">›</span></div>') +
      toggle("hslLog", "Record over HSL", "for YakTuner, ECUxPlot") + stat("st-hsl", "HSL", s.hsl) + dragy);

    if (typeof B.logState === "function") {
      var lg = logState();
      cat("logs", "Logs & upload", logLine(lg),
        (lg.paired ?
          wide('<div class="row">s1-logs<span class="val">' + esc(lg.server) + " · paired as " + esc(lg.paired) + '</span><span class="btn" id="log-forget">Unpair</span></div>') :
          wide('<div class="row">s1-logs server<input id="log-server" value="' + esc(settings.logServer || lg.server || "") + '" placeholder="https://…"></div>') +
          '<div class="row">Name<input id="log-device" value="' + esc(logDevName) + '" placeholder="S1 Dash"></div>' +
          '<div class="row">Code<input id="log-code" style="width:200px" inputmode="numeric" maxlength="6" placeholder="6 digits"><span class="btn" id="log-pair">Pair</span></div>') +
        wide('<div class="row">SimosTools logs<span class="val">' + esc(lg.simos || "folder not picked") + '</span><span class="btn" id="log-simos">' + (lg.simos ? "Change…" : "Pick folder…") + "</span></div>") +
        '<div class="row">Tune label<input id="log-tune" value="' + esc(settings.logTune || "") + '" placeholder="optional"></div>' +
        '<div class="row" id="log-now">Sync now<span class="chev">↑</span></div>' +
        wide(stat("st-logs", "Status", logLine(lg))) +
        (typeof B.trackState === "function" ? toggle("trackCar", "Track the car", "to this server only") +
          stat("st-track", "Tracker", trackLine()) : "") +
        wide('<div class="row dim" style="font-size:15px;white-space:normal">Logs stay on this unit (and in Documents/S1Dash/logs) and go up whenever there\'s internet: after each log, every 15 minutes, never over the OpenHaldex Wi-Fi. Pair with the code from the s1-logs website: Devices → Pair a device.' + (typeof B.trackState === "function" ? " Track the car sends where the car is, every 5 s while the engine runs, plus start, stop and parked, to this server only." : "") + '</div>'),
        lg.paired && /refused|pick it again/.test(lg.msg || ""));
    }

    if (typeof B.smsState === "function") {
      var sm = parseOr("smsState") || {};
      cat("sms", "Text the car", smsLine(sm),
        toggle("smsEnabled", "Answer texts", "WHERE and STATUS only") +
        '<div class="row">PIN<input id="sms-pin" type="password" inputmode="numeric" placeholder="' + (sm.pin ? "set: type to change" : "4+ digits") + '"><span class="btn" id="sms-pin-set">Set</span></div>' +
        wide('<div class="row">Your numbers<span class="sub">only these get a reply</span><input id="sms-numbers" value="' + esc(settings.smsNumbers || "") + '" placeholder="07…, 07…"></div>') +
        wide(stat("st-sms", "Status", smsLine(sm))) +
        wide('<div class="row dim" style="font-size:15px;white-space:normal">Text this unit\'s SIM “S1 PIN WHERE” (position and map links) or “S1 PIN STATUS” (plus engine, speed, battery). Only from your numbers, with the PIN, one reply a minute, 10 a day; 5 wrong PINs lock it for an hour; anything else gets no reply. Works only while the unit has power.</div>'),
        sm.on && (!sm.allowed || !sm.pin || !sm.numbers || sm.phone === false));
    }

    if (typeof B.alertHistory === "function") {
      var nAl = alertsNow().length;
      cat("alerts", "Alerts", nAl ? nAl + " going on" : "none now",
        link("alert-history", "Alert history", "dismissed ones too") +
        wide('<div class="row" data-set="alertChime" data-val="' + (settings.alertChime === "1" ? "0" : "1") + '"><span class="box' + (settings.alertChime === "1" ? " on" : "") +
          '"></span>Chime for critical alerts<span class="sub">quiet, on the notification volume</span><span class="btn" id="alert-test">Test</span></div>') +
        toggle("alertOverlay", "Show over CarPlay", "critical ones; needs display over other apps") +
        wide(unitRow("alertExpertMin", "Remind me after Expert mode for", [["0", "Never"], ["15", "15 min"], ["30", "30 min"], ["60", "1 h"]])) +
        wide('<div class="row dim" style="font-size:15px;white-space:normal">Critical alerts come up in red on every screen, and over CarPlay. Dismiss hides one until it ends and comes back, or gets worse. They come from OpenHaldex (limp mode, faults, the AWD lamp, overheating, CAN sleep, losing the Haldex), the engine and clutch, the battery and new fault codes.</div>'), nAl > 0);
    }
    cat("controls", "Controls & CarPlay", canSwitch() ? (settings.carplayName || "CarPlay app not set") : "key tester",
      wide(unitRow("driveSide", "Back / Performance keys", [["rhd", "Right (right-hand drive)"], ["lhd", "Left (left-hand drive)"]])) +
      link("key-tester", "Key tester") +
      (settings.mediaKeysFlip !== undefined ? toggle("mediaKeysFlip", "Wheel ‹ › flips screens", "off = they skip tracks") : "") +
      (canSwitch() ? wide('<div class="row">CarPlay app<span class="val">' + esc(settings.carplayName || "not set") + '</span><span class="btn" id="pick-cp">Choose…</span></div>') +
        toggle("returnBubble", "Floating S1 button", "a small S1 badge over CarPlay: tap to come back") : "") +
      (settings.openAtBoot !== undefined && settings.linkRole !== "sensor" ?
        toggle("openAtBoot", "Open when this unit starts", "needs display over other apps") +
        toggle("tailscaleAtBoot", "Start Tailscale when this unit starts", "so logs can upload") : "") +
      (typeof B.connLog === "function" ? link("conn-log", "Connection log") : "") +
      (typeof B.adbHomeState === "function" ? adbHomeRows() : ""));

    if (typeof B.permState === "function") {
      var pst = permState(), missing = Object.keys(PERMS).filter(function (k) { return pst[k] === false; }).length;
      cat("perms", "Permissions", missing ? missing + " needed" : "all allowed", '<div class="perm-list">' + permRows() + "</div>", missing > 0);
    }
    var u = typeof B.updState === "function" ? updState() : null;
    cat("system", "Updates & demo", u ? updLine(u) : "demo mode",
      (u ? wide('<div class="row" id="upd-row">S1 Dash ' + esc(/^\d/.test(B.version()) ? "v" + B.version() : B.version()) + '<span class="val" id="upd-val"></span><span class="btn" id="upd-btn">Check</span></div>') +
        link("upd-all", "All releases", "pick one to install") +
        toggle("updateCheck", "Look for updates", "every 6 h") + toggle("updateAuto", "Download them by themselves", "installing waits for you") : "") +
      (typeof B.cfgExport === "function" ? wide('<div class="row" id="cfg-row"><span style="white-space:nowrap">Settings file</span><span class="val" id="cfg-val" style="padding-left:12px">every setting except the PIN and pairing</span>' +
        '<span class="btn" id="cfg-export">Export…</span><span class="btn" id="cfg-import">Import…</span></div>') : "") +
      (typeof B.replayState === "function" ?
        wide(unitRow("demo", "Demo", [["0", "Off"], ["1", "Made-up"], ["2", "Replay a log"]])) +
        (settings.demo === "2" ? wide('<div class="row" id="rp-row">Replaying<span class="val" id="rp-set">' + esc(replayLine()) + '</span><span class="btn" id="rp-choose">Choose…</span></div>') : "")
        : toggle("demo", "Demo mode", "made-up readings")), u && (u.status === "ready" || u.status === "available"));

    // Page list order: look and feel, then the car's systems, then data, then the device itself (3 to a row).
    var ORDER = ["display", "units", "dials", "centre", "car", "slots", "haldex", "ecu", "ecuinfo", "battery", "tyres", "chrono", "logs", "sms", "alerts", "controls", "perms", "system"];
    cats.sort(function (x, y) { return ORDER.indexOf(x.key) - ORDER.indexOf(y.key); });
    var cur = setCat && cats.filter(function (c) { return c.key === setCat; })[0];
    if (setCat && !cur) setCat = null;
    $("set-title").innerHTML = cur ? '<span>Settings ›</span> ' + esc(cur.title) : "<span>Car ›</span> Settings";
    if (!cur) {
      // 3 to a row; from 16 pages on, 4 to a row (and from 17, lower tiles) so the list still fits without scrolling.
      h = '<div class="set-tiles' + (cats.length > 15 ? " four" : "") + (cats.length > 16 ? " five" : "") + '">' + cats.map(function (c) {
        return '<div class="set-tile' + (c.alert ? " alert" : "") + '" data-cat="' + c.key + '"><b>' + esc(c.title) + "</b><span>" + esc(c.sum) + "</span></div>";
      }).join("") + "</div>";
    } else h = '<div class="set-page">' + cur.html + "</div>";
    $("set-list").innerHTML = h;
    var rows = document.querySelectorAll("#set-list [data-set]");
    for (var i = 0; i < rows.length; i++) rows[i].onclick = function () {
      var k = this.getAttribute("data-set"), val = this.getAttribute("data-val");
      B.setSetting(k, val); settings[k] = val;
      // Switched off by hand: S1 Dash stops switching it on by itself when HSL answers.
      if (k === "mapSlot" && val === "0") { B.setSetting("mapSlotAuto", "0"); settings.mapSlotAuto = "0"; }
      if (k === "theme" || k === "boostTarget") buildDials();
      if (k === "uiScale") layout();
      if (k === "adbHome") setTimeout(function () { if (setCat === "controls") renderSettings(); }, 1200);   // the check runs in the background
      renderSettings();
    };
    if ($("br-pass")) $("br-pass").onchange = function () { B.setSetting("bridgePassword", this.value.trim()); };
    if ($("pick-cp")) $("pick-cp").onclick = pickApp;
    if ($("cfg-export")) $("cfg-export").onclick = function (e) { e.stopPropagation(); B.cfgExport(); };
    if ($("cfg-import")) $("cfg-import").onclick = function (e) { e.stopPropagation(); B.cfgImport(); };
    if ($("adb-wifi")) $("adb-wifi").onclick = function () {
      var a = parseOr("adbHomeState") || {}, homes = a.homes || [];
      if (a.ssid && homes.indexOf(a.ssid) < 0) { B.adbHomeUseThis(); renderSettings(); }
      else if (homes.length) openModal("Forget the home Wi-Fi?", "Wireless debugging then stays off after a restart until a home Wi-Fi is set again.", "", "Forget", function () { B.adbHomeClear(); renderSettings(); });
      else openModal("Not on a Wi-Fi", "Connect this unit to the home Wi-Fi first. (Android only gives the name with Location allowed.)", "", "", null);
    };
    if ($("conn-log")) $("conn-log").onclick = showConnLog;
    if ($("alert-history")) $("alert-history").onclick = showAlertHistory;
    if ($("alert-test")) $("alert-test").onclick = function (e) { e.stopPropagation(); if (typeof B.alertTestChime === "function") B.alertTestChime(); };
    if ($("chrono-clearline")) $("chrono-clearline").onclick = function (e) { e.stopPropagation(); chronoCmd("clearLine"); renderSettings(); };
    if ($("pick-paint")) $("pick-paint").onclick = function (e) { e.stopPropagation(); pickPaint(); };
    if ($("media-src")) $("media-src").onclick = showMediaSources;
    opt("key-tester").onclick = openKeyTester;
    var dsl = document.querySelectorAll("#set-list [data-dslot]");
    for (var di = 0; di < dsl.length; di++) dsl[di].onclick = function (e) { e.stopPropagation(); pickDial(this.getAttribute("data-dslot")); };
    var csl = document.querySelectorAll("#set-list [data-cslot]");
    for (var cj = 0; cj < csl.length; cj++) csl[cj].onclick = function (e) { e.stopPropagation(); pickCentre(+this.getAttribute("data-cslot")); };
    opt("dials-reset").onclick = function (e) {
      e.stopPropagation();
      DIAL_SLOTS.forEach(function (d) { B.setSetting(d[0], d[2]); settings[d[0]] = d[2]; });
      CENTRE_SLOTS.forEach(function (d) { B.setSetting(d[0], d[2]); settings[d[0]] = d[2]; });
      buildDials(); renderSettings();
    };
    var pb = document.querySelectorAll("#set-list [data-perm]");
    for (var pi = 0; pi < pb.length; pi++) pb[pi].onclick = function (e) { e.stopPropagation(); B.askPerm(this.getAttribute("data-perm")); };
    opt("oh-host").onchange = function () { B.setSetting("ohHost", this.value.trim() || "auto"); };
    opt("bm-mac").onchange = function () { B.setSetting("bm6Mac", this.value.trim()); };
    if ($("park-hook")) $("park-hook").onchange = function () { B.setSetting("parkWebhook", this.value.trim()); };
    if ($("bk-now")) {
      $("bk-now").onclick = function (e) { e.stopPropagation(); B.ohBackupNow(); };
      $("bk-restore").onclick = function (e) { e.stopPropagation(); openRestore(); };
      $("bk-server").onchange = function () { B.setSetting("backupServer", this.value.trim()); };
      if ($("bk-warn")) $("bk-warn").onclick = showCfgWarning;
    }
    function stepBoost(d) {
      var x = Math.max(0.5, Math.min(1.9, Math.round(((parseFloat(settings.boostTarget) || 1.8) + d) * 1000) / 1000));
      B.setSetting("boostTarget", x.toFixed(3)); settings.boostTarget = x.toFixed(3); buildDials(); renderSettings();
    }
    var ub = document.querySelectorAll("#set-list [data-unit]");
    for (var ui = 0; ui < ub.length; ui++) ub[ui].onclick = function (e) {
      e.stopPropagation();
      var k = this.getAttribute("data-unit"), val = this.getAttribute("data-uval");
      if (k === "carPicture" && val === "own" && !carPhotoUrl) { pickPhoto(); return; }
      if (k === "demo" && val === "2") { openReplayPicker(); return; }   // a log first; choosing one switches the demo over
      B.setSetting(k, val); settings[k] = val; buildDials(); if (k === "carRoof" || k === "carPicture") buildCars(); if (k === "menuStyle") buildRing(); if (k === "driveSide") applySide(); if (k === "tpmsSource" && !settings.engPages) buildEngine(); renderSettings();
    };
    var tst = document.querySelectorAll("#set-list [data-tstep]");
    for (i = 0; i < tst.length; i++) tst[i].onclick = function (e) {
      e.stopPropagation();
      var a = this.getAttribute("data-tstep").split(":"), x = (parseFloat(settings[a[0]]) || 0) + parseFloat(a[1]);
      if (unitOf("tyre") === "psi") x = Math.round(x * 0.145038 * 2) / 2 / 0.145038;   // whole and half psi, as a gauge reads
      x = Math.max(100, Math.min(450, Math.round(x * 10) / 10));
      B.setSetting(a[0], String(x)); settings[a[0]] = String(x); renderSettings();
    };
    var steps = document.querySelectorAll("#set-list [data-step]");
    for (i = 0; i < steps.length; i++) steps[i].onclick = function (e) { e.stopPropagation(); stepBoost(parseFloat(this.getAttribute("data-step"))); };
    opt("pick-dev").onclick = function (e) { e.stopPropagation(); pickDevice(); };
    if ($("photo-pick")) $("photo-pick").onclick = function (e) { e.stopPropagation(); pickPhoto(); };
    if ($("photo-lamp")) $("photo-lamp").onclick = function (e) { e.stopPropagation(); markLamp(); };
    if ($("logo-pick")) $("logo-pick").onclick = function (e) { e.stopPropagation(); if (B.introLogoPick) B.introLogoPick(); };
    if ($("logo-clear")) $("logo-clear").onclick = function (e) { e.stopPropagation(); B.introLogoClear(); renderSettings(); };
    if ($("photo-lights")) $("photo-lights").onclick = function (e) { e.stopPropagation(); markLights(); };
    if ($("photo-clear")) $("photo-clear").onclick = function (e) {
      e.stopPropagation();
      openModal("Remove your photo?", "The S1 photo in your paint comes back.", "", "Remove", function () {
        B.carPhotoClear(); carPhotoUrl = ""; B.setSetting("carPhotoLights", "[]"); settings.carPhotoLights = "[]";
        B.setSetting("carPicture", "photo"); settings.carPicture = "photo"; buildCars(); renderSettings();
      });
    };
    opt("clear-dev").onclick = function (e) { e.stopPropagation(); B.setSetting("ecuMac", ""); renderSettings(); };
    opt("set-simos").onclick = openSimos;
    opt("clutch-reset").onclick = function (e) {
      e.stopPropagation();
      openModal("Forget learned gears?", "Do this after changing tyre size or gearbox. They are learned again while cruising.", "", "Forget",
        function () { B.clutchReset(); renderSettings(); });
    };
    if ($("upd-row")) { $("upd-row").onclick = updAction; renderUpdRow(); }
    var tiles = document.querySelectorAll("#set-list [data-cat]");
    for (var t = 0; t < tiles.length; t++) tiles[t].onclick = function () { setCat = this.getAttribute("data-cat"); renderSettings(); pushFocus(); };
    opt("set-trips").onclick = function () { go("trips"); };
    opt("slot-how").onclick = showSlotHow;
    opt("ei-read").onclick = function () {
      if (!B.ecuInfoRead()) { openModal("No ECU link", "ECU information is read through the ECU adapter: set one up in Settings › Engine ECU.", "", null, null); return; }
      setTimeout(renderSettings, 300); setTimeout(renderSettings, 3000);
    };
    opt("slot-test").onclick = function () {
      if (typeof B.mapSlotRetry !== "function" || !B.mapSlotRetry()) { openModal("No ECU link", "Map slots are read through the SimosTools dongle: set it up in Settings › Engine ECU.", "", null, null); return; }
      $("st-slotreply").textContent = "testing…";
    };
    opt("log-pair").onclick = function (e) { e.stopPropagation(); logPair(); };
    if ($("sms-pin-set")) $("sms-pin-set").onclick = function (e) {
      e.stopPropagation();
      var r = B.setSmsPin($("sms-pin").value.trim());
      if (r) openModal("PIN not set", r, "", null, null);
      else { $("sms-pin").value = ""; openModal("PIN set", "Texts with this PIN and one of your numbers get a reply.", "", null, null); renderSettings(); }
    };
    if ($("sms-numbers")) $("sms-numbers").onchange = function () { var v = this.value.trim(); B.setSetting("smsNumbers", v); settings.smsNumbers = v; };
    opt("log-forget").onclick = function (e) { e.stopPropagation(); openModal("Unpair?", "Logs stop going to s1-logs until it's paired again. Logs on this unit stay.", "", "Unpair", function () { B.logForget(); renderSettings(); }); };
    opt("log-simos").onclick = function (e) { e.stopPropagation(); B.logPickSimos(); };
    opt("log-now").onclick = function () { B.logSyncNow(); setTimeout(function () { if (current === "settings") renderSettings(); }, 800); };
    if ($("log-server")) $("log-server").onchange = function () { var v = this.value.trim(); B.setSetting("logServer", v); settings.logServer = v; };
    if ($("log-device")) $("log-device").onchange = function () { logDevName = this.value.trim() || "S1 Dash"; };
    if ($("log-tune")) $("log-tune").onchange = function () { B.setSetting("logTune", this.value.trim()); settings.logTune = this.value.trim(); };
    var sn = document.querySelectorAll("#set-list [data-sname]");
    for (var si = 0; si < sn.length; si++) sn[si].onchange = function () {
      var all = slotNames(); all[+this.getAttribute("data-sname")] = this.value.trim().replace(/\|/g, "/");
      var v = all.every(function (x, i) { return x === SLOT_DEFAULT[i]; }) ? "" : all.join("|");
      B.setSetting("mapSlotNames", v); settings.mapSlotNames = v;
    };
    opt("upd-all").onclick = showReleases;
    opt("rp-choose").onclick = function (e) { e.stopPropagation(); openReplayPicker(); };
    opt("dragy-open").onclick = function (e) { e.stopPropagation(); openDragy(); };
    opt("dragy-check").onclick = function (e) { e.stopPropagation(); dragyCheck(); };
    var ver = B.version();
    $("ver").textContent = /^\d/.test(ver) ? "v" + ver : ver;
  }

  // Which players and navigation notifications S1 Dash can see: answers whether a head unit's CarPlay app shares the song or route.
  function showMediaSources() {
    var o = parseOr("mediaSources") || {};
    if (!o.allowed) { openModal("Notification access is off", "Android shows S1 Dash the players and the navigation apps' turns only with notification access.", "", "Allow…", function () { B.askPerm("listener"); }); return; }
    function row(a, b, c) { return '<div class="row" style="font-size:17px">' + esc(a) + '<span class="sub">' + esc(b) + '</span><span class="val">' + esc(c) + "</span></div>"; }
    var h = '<div class="row head">Players</div>' + ((o.players || []).length ? o.players.map(function (p) { return row(p.app, (p.title ? p.title + (p.artist ? " · " + p.artist : "") : "no song info") + " (" + p.pkg + ")", p.state); }).join("") : '<div class="row dim">None</div>') +
      '<div class="row head">Ongoing notifications</div>' + ((o.notifications || []).length ? o.notifications.map(function (n) { return row(n.app, (n.title || "") + (n.text ? " · " + n.text : "") + " (" + n.pkg + (n.category ? ", " + n.category : "") + ")", n.nav ? "route" : ""); }).join("") : '<div class="row dim">None</div>') +
      '<div class="row head">Navigation, lately</div>' + ((o.navLog || []).length ? o.navLog.map(function (l) { return '<div class="row" style="font-size:15px;white-space:normal">' + esc(l) + "</div>"; }).join("") : '<div class="row dim">Nothing from a navigation app yet</div>');
    if (o.connected === false) h = '<div class="row" style="white-space:normal">Android hasn\'t connected S1 Dash to the notifications yet. It asks again every minute; if this stays, turn notification access off and on.</div>' + h;
    openModal("What S1 Dash can see", "Play a song and start a route (on the phone through CarPlay too), then open this. Whatever is listed here can go on the centre display. Nothing leaves this device.", h, null, null);
  }

  function pickPhoto() {
    if (B.carPhotoPick) B.carPhotoPick();
    else openModal("Your car photo", "This version of the app can't pick photos yet. Update S1 Dash.", "", null, null);
  }
  function pickPaint() {
    var h = PAINTS.map(function (p) {
      return '<div class="row" data-paint="' + p[0] + '"><span style="display:inline-block;width:26px;height:26px;border-radius:13px;margin-right:14px;border:1px solid #777;background:' + p[2] + '"></span>' + p[1] +
        (p[0] === settings.carPaint ? '<span class="val">chosen</span>' : "") + "</div>";
    }).join("");
    openModal("Paint", "Your S1's colour, for the start-up and the menu.", h, null, null);
    var rows = document.querySelectorAll("#m-list [data-paint]");
    for (var i = 0; i < rows.length; i++) rows[i].onclick = function () {
      var k = this.getAttribute("data-paint"); B.setSetting("carPaint", k); settings.carPaint = k; closeModal(); buildCars(); renderSettings();
    };
  }

  function pickDevice() {
    var devs = [];
    try { devs = JSON.parse(B.pairedDevices()); } catch (e) {}
    var h = devs.length ? devs.map(function (d) {
      return '<div class="row" data-mac="' + d.mac + '">' + d.name + '<span class="val">' + d.mac + "</span></div>";
    }).join("") : '<div class="row dim">No paired devices. Pair the dongle in Android Bluetooth settings first.</div>';
    openModal("Choose dongle", "Paired Bluetooth devices", h, null, null);
    var rows = document.querySelectorAll("#m-list [data-mac]");
    for (var i = 0; i < rows.length; i++) rows[i].onclick = function () {
      B.setSetting("ecuMac", this.getAttribute("data-mac")); closeModal(); renderSettings();
    };
  }

  // S1 Dash <-> CarPlay switch (#1060): Android head unit only; the iPhone build has no app switching.
  function canSwitch() { return typeof B.openApp === "function" && typeof B.launchableApps === "function"; }
  function openCarPlay() {
    if (!settings.carplayPkg) { pickApp(); return; }
    if (!B.openApp(settings.carplayPkg)) openModal("App not found", (settings.carplayName || settings.carplayPkg) + " isn't installed any more. Choose the CarPlay app again in Settings.", "", null, null);
  }
  // A built-in (system) CarPlay app may have no launcher icon and not show in the app switcher,
  // so the picker can list every app that has a screen to open.
  var pickAll = false;
  function pickApp() {
    var apps = [];
    try { apps = JSON.parse(B.launchableApps(pickAll)); } catch (e) {}
    var h = '<div class="row" id="pick-all"><span class="tick' + (pickAll ? " on" : "") + '"></span>Show system apps<span class="sub">built-in, no icon</span></div>';
    h += apps.length ? apps.map(function (a) {
      var tags = (a.carplay ? "looks like CarPlay" : "") + (a.system ? (a.carplay ? " · " : "") + "system" : "");
      return '<div class="row" data-pkg="' + esc(a.pkg) + '" data-name="' + esc(a.name) + '">' + esc(a.name) + (tags ? '<span class="sub">' + tags + "</span>" : "") + '<span class="val">' + esc(a.pkg) + "</span></div>";
    }).join("") : '<div class="row dim">No apps found.</div>';
    openModal("Choose the CarPlay app", "The app that shows CarPlay on this head unit", h, null, null);
    $("pick-all").onclick = function () { pickAll = !pickAll; pickApp(); };
    var rows = document.querySelectorAll("#m-list [data-pkg]");
    for (var i = 0; i < rows.length; i++) rows[i].onclick = function () {
      B.setSetting("carplayPkg", this.getAttribute("data-pkg")); B.setSetting("carplayName", this.getAttribute("data-name"));
      settings = JSON.parse(B.settings()); closeModal(); if (current === "settings") renderSettings();
    };
  }

  // Every OpenHaldex / ECU status change with its time, newest first (#1061). Also in logs/connections.log.
  function showConnLog() {
    var lines = (B.connLog() || "").split("\n").filter(function (l) { return l; }).reverse();
    var h = lines.length ? lines.map(function (l) { return '<div class="row" style="font-size:17px">' + esc(l) + "</div>"; }).join("")
      : '<div class="row dim">Nothing yet</div>';
    openModal("Connection log", "Newest first. The full log is connections.log in the logs folder.", h, null, null);
  }

  function openSimos() {
    if (!B.openSimosTools()) openModal("SimosTools not installed", "Install SimosTools on this head unit to open it from here.", "", null, null);
  }

  $("m-carplay").onclick = openCarPlay;
  // Back from Android's "draw over other apps" screen: show the new permission state.
  document.addEventListener("visibilitychange", function () { if (!document.hidden && current === "settings") renderSettings(); });

  // Tap the boost dial to reset the peak-hold.
  $("dialL").onclick = function () { B.resetPeak(); };

  var ticks = 0;
  function render() {
    renderScreens();
    // Screens redraw their rows' classes; keep the key highlight on (or drop it if its element was replaced).
    if (kfocus) { if (!document.body.contains(kfocus)) kfocus = null; else if (!kfocus.classList.contains("kfocus")) kfocus.classList.add("kfocus"); }
  }

  function renderScreens() {
    ticks++;
    if (ticks % 10 === 5) fitPages($(current));
    renderCommon();
    renderAlerts();
    renderLiveCars();
    promptCfg();
    if (current === "perf") renderPerf();
    else if (current === "tyres") renderTyres();
    else if (current === "connect") renderLinks();
    else if (current === "awd") renderAwd();
    else if (current === "sport") { renderSport(); if (chronoTab !== "g") renderChrono(); }
    else if (current === "trips") { if (ticks % 50 === 1) renderTrips(); }
    else if (current === "battery") { if (ticks % 50 === 0 || !batShown) renderBattery(); else renderBatteryNow(); }
    else if (current === "engine") { updateTiles("eng-tiles"); $("eng-status").textContent = snap.s.ecuRate ? "ECU " + snap.s.ecuRate + " updates/s" : "ECU: " + (snap.s.ecu || "--"); }
    else if (current === "menu") {
      if (ringMode() && ticks % 5 === 0) renderRing();
      if (ticks % 10 === 0) renderMenuUpd();
      $("m-mode").textContent = snap.v.hxMode !== undefined ? MODES[snap.v.hxMode] : "";
      var t = dtcTotal(); $("m-dtc").textContent = t === null ? "" : t + " codes";
      if (ticks % 10 === 0 || snap.logging) {
        var ls = typeof B.logState === "function" ? logState() : {};
        $("m-log").textContent = snap.logging ? (snap.logMode === "auto" ? "auto · " + (snap.logWhy || "recording") : "recording") : !ls.paired ? "" : ls.running ? "sending…" : ls.pending > 0 ? ls.pending + " to send" : ls.last ? "sent " + when(new Date(ls.last).toISOString()).replace(/^.* /, "") : "";
      }
      $("m-tune").textContent = snap.s.ecu === "paused for flash" ? "flashing" : "";
      $("m-bat").textContent = snap.v.bmVolts !== undefined ? snap.v.bmVolts.toFixed(2) + " V" : "";
      $("m-tyres").style.display = tyresOn() ? "" : "none";
      $("m-tyr").textContent = tyreLine();
      $("mc-mode").textContent = snap.v.hxMode !== undefined ? MODES[snap.v.hxMode] || "" : "";
      var bv = snap.v.bmVolts !== undefined ? snap.v.bmVolts : snap.v.battery;
      $("mc-bat").textContent = bv !== undefined ? bv.toFixed(1) + " V" : "";
      $("mc-oil").textContent = snap.v.oil !== undefined ? "oil " + fmt("°C", snap.v.oil, 0) : "";
      $("m-carplay").style.display = canSwitch() ? "" : "none";
      $("m-cpname").textContent = settings.carplayName || "choose the app";
    } else if (current === "faults") {
      if (ticks % 10 === 0) renderFaults();
    } else if (current === "tune") {
      if (ticks % 5 === 0 || !tuneShown) renderTune();
    } else if (current === "settings") {
      if (ticks % 5 === 0) renderUpdRow();
      if ($("st-slotraw")) $("st-slotraw").textContent = slotRawText();
      if ($("st-logs") && ticks % 10 === 0) $("st-logs").textContent = logLine(logState());
      if ($("st-track") && ticks % 10 === 0) $("st-track").textContent = trackLine();
      if ($("st-slot")) $("st-slot").textContent = snap.s.mapSlot || "--";
      if ($("st-hsl")) $("st-hsl").textContent = snap.s.hsl || "--";
      if ($("st-slotreply") && snap.s.mapSlotReply) $("st-slotreply").textContent = snap.s.mapSlotReply;
      // Only the status lines: rebuilding the list would drop focus from the address box.
      if ($("st-oh")) $("st-oh").textContent = snap.s.oh || "--";
      if ($("st-ohat")) $("st-ohat").textContent = snap.s.ohAt || "--";
      if ($("st-ecu")) $("st-ecu").textContent = snap.s.ecu || "--";
      if ($("st-link")) $("st-link").textContent = (snap.s.link || "") + (snap.s.gps ? (snap.s.link ? " · " : "") + "GPS " + snap.s.gps : "") || "--";
      if ($("st-bm6")) $("st-bm6").textContent = snap.s.bm6 || "--";
      if ($("st-tpms")) $("st-tpms").textContent = snap.s.tpms || "--";
      if ($("st-data")) $("st-data").textContent = dataNote() || "--";
      if ($("st-bk") && (snap.s.ohRestore || snap.s.ohBackupMsg)) $("st-bk").textContent = snap.s.ohRestore || snap.s.ohBackupMsg;
    } else if (current === "logger") {
      // The dot follows auto-record starting and stopping by itself.
      var mode = snap.logMode || (snap.logging ? "manual" : "");
      if (mode !== recShown) { recShown = mode; renderLogger(); }
      if (!snap.logging) return;
      var sec = Math.floor((Date.now() - (snap.logSince || recStart || Date.now())) / 1000);
      $("rec-time").textContent = pad2(Math.floor(sec / 60)) + ":" + pad2(sec % 60);
    }
  }

  function tick() {
    try { snap = JSON.parse(B.snapshot()); } catch (e) {}
    render();
  }

  // ---------- start ----------
  (function () {
    var h = document.querySelectorAll(".hdr .status");
    for (var i = 0; i < h.length; i++) {
      var p = document.createElement("span"); p.className = "simos"; h[i].insertBefore(p, h[i].firstChild);
      var o = document.createElement("span"); o.className = "ovr"; h[i].insertBefore(o, h[i].firstChild);
      var c = document.createElement("span"); c.className = "cp"; c.onclick = openCarPlay; h[i].insertBefore(c, h[i].firstChild);
      var rb = document.createElement("span"); rb.className = "rpl"; rb.onclick = onReplayChip; h[i].insertBefore(rb, h[i].firstChild);
    }
  })();
  buildDials();
  buildSport();
  buildModes();
  buildCars();
  buildLinks();
  (function () {
    var st = document.querySelectorAll(".hdr .status");
    for (var i = 0; i < st.length; i++) {
      var c = document.createElement("span"); c.className = "mslot"; st[i].insertBefore(c, st[i].firstChild);
      [["chip warn chip-oh", ""], ["chip warn chip-ecu", ""], ["chip chip-up", "logger"]].forEach(function (c) {
        var e = document.createElement("span"); e.className = c[0]; if (c[1]) e.setAttribute("data-go", c[1]); st[i].insertBefore(e, st[i].firstChild);
      });
      var r = document.createElement("span"); r.className = "recchip"; r.setAttribute("data-go", "logger"); st[i].insertBefore(r, st[i].firstChild);
      // Connections, one tap from every screen: left of the clock, clear of the corner a head unit's own button covers.
      if (typeof B.links === "function" && !st[i].closest("#connect")) {
        var lb = document.createElement("span"); lb.className = "linkbtn"; lb.setAttribute("data-go", "connect"); lb.innerHTML = lkSvg("wifi");
        st[i].insertBefore(lb, st[i].querySelector(".clock"));
      }
    }
  })();
  // Every list and tile grid pages sideways (the Car menu's tiles always fit).
  (function () {
    var ls = document.querySelectorAll(".screen .list, .screen .grid");
    for (var i = 0; i < ls.length; i++) if (!ls[i].classList.contains("mgrid")) pager(ls[i]);
  })();
  setTimeout(buildRing, 0);
  // Screenshot test: ?fromring draws the ring first, then switches to Classic the way Settings does (the car once stayed where the ring put it).
  // It then puts a stale ring placement back on the car, which Classic's CSS must override, and notes where the car ended up.
  if (/[?&]fromring/.test(location.search)) setTimeout(function () {
    settings.menuStyle = "ring"; buildRing(); renderRing(); settings.menuStyle = "tiles"; buildRing();
    var c = $("menu-car"); c.style.left = "300px"; c.style.top = "170px"; c.style.width = "210px";
    setTimeout(function () { document.body.setAttribute("data-carx", (c.getBoundingClientRect().left / window.innerWidth).toFixed(2)); }, 50);
  }, 50);
  if (/[?&]alerthist/.test(location.search)) setTimeout(showAlertHistory, 300);   // screenshot of the alert history (#1508)
  applySide();
  buildEngine();
  $("eng-edit").onclick = function (e) { e.stopPropagation(); engEdit = !engEdit; buildEngine(); };
  $("eng-default").onclick = function (e) {
    e.stopPropagation();
    openModal("Default engine pages?", "Puts back the standard pages: " + defaultEngPages().map(function (p) { return p[0]; }).join(", ") + ".", "", "Default",
      function () { saveEngPages(defaultEngPages()); buildEngine(); });
  };
  buildTiles("perf-tiles", PERF_KEYS);
  layout();
  window.addEventListener("resize", layout);
  var first = "perf";
  try {
    var want = settings.openScreen || "perf", saved = want === "last" ? localStorage.getItem("s1screen") : want;
    first = (location.search.match(/screen=(\w+)/) || [])[1] || (saved !== "settings" && saved) || "perf";
  } catch (e) {}
  if (!$(first)) first = "perf";
  // ---------- Connections (#1472): Wi-Fi, Bluetooth, the hotspot and the car's repeater ----------
  // The tiles are built once and only their text changes, so the key highlight stays where it is.
  // Everything shown is read back from Android or the repeater, never what was asked for.
  var links = {}, lkTicks = 0;
  function lkSvg(k) { return '<svg viewBox="0 0 24 24">' + LK_ICON[k] + "</svg>"; }
  function buildLinks() {
    function tile(k, name, btns) { return '<div class="lk" id="lk-' + k + '"><div class="t">' + lkSvg(k) + name + '<b></b></div><div class="d"></div><div class="b">' + btns + "</div></div>"; }
    function radio(k, name, more) { return tile(k, name, '<span class="btn main" data-lk="' + k + '"></span><span class="btn" data-lka="' + k + '">' + more + "</span>"); }
    $("links").innerHTML = radio("wifi", "Wi-Fi", "Networks…") + radio("bluetooth", "Bluetooth", "Devices…") + radio("hotspot", "Hotspot", "Set up…") +
      tile("relay", "Car repeater", '<span class="btn main" id="lk-token">Add its token…</span><span class="btn main" data-op="auto">Auto</span><span class="btn main" data-op="car">Car only</span><span class="btn" id="lk-restart">Restart…</span>');
  }
  function sig(dbm) { return dbm >= -60 ? "strong" : dbm >= -72 ? "fair" : "weak"; }
  function lkTile(k, on, state, cls, text, warn) {
    var t = $("lk-" + k), b = t.querySelector(".t b"), d = t.querySelector(".d");
    t.className = "lk" + (on ? " on" : "");
    b.textContent = state; b.className = cls || "";
    d.textContent = text || ""; d.className = "d" + (warn ? " warn" : "");
  }
  function renderLinks() {
    if (typeof B.links !== "function") return;
    if (!(lkTicks % 50)) B.relayRefresh();       // every 5 s; the repeater pings the internet to answer
    if (lkTicks++ % 5) return;
    links = JSON.parse(B.links());
    ["wifi", "bluetooth", "hotspot"].forEach(function (k) {
      var l = links[k], on = l.state === "on", busy = l.pending || /ing$/.test(l.state), txt = "", btn = $("lk-" + k).querySelector("[data-lk]");
      if (l.note) txt = l.note;
      else if (k === "wifi") txt = on ? (l.ssid ? l.ssid + (l.signal ? " · " + sig(l.signal) : "") : "Not connected to a network") : "";
      else if (k === "bluetooth") txt = on ? (l.devices.length ? l.devices.join(", ") : "Nothing connected") : "";
      else txt = on ? "Sharing this unit's mobile internet" : "";
      lkTile(k, on, busy ? (l.pending === "off" || l.state === "stopping" ? "Turning off…" : "Turning on…") : on ? "On" : l.state === "unknown" ? "--" : "Off", busy ? "busy" : "", txt, !!l.note);
      btn.textContent = on ? "Turn off" : "Turn on";
    });
    var r = links.relay, op = r.pending, has = r.where !== undefined, up = has && r.uplink;
    var btns = $("lk-relay").querySelectorAll("[data-op]");
    $("lk-token").hidden = r.token && r.error !== "wrong token";
    $("lk-token").textContent = r.error === "wrong token" ? "Change its token…" : "Add its token…";
    for (var i = 0; i < btns.length; i++) { btns[i].hidden = !$("lk-token").hidden; btns[i].classList.toggle("sel", has && (btns[i].getAttribute("data-op") === "auto") === r.auto); }
    $("lk-restart").hidden = !$("lk-token").hidden;
    var OPS = { car: "Switching…", auto: "Switching…", restart: "Restarting…", reboot: "Rebooting…" };
    if (!r.token) lkTile("relay", false, "", "", "Its token stays on this unit", false);
    else if (op) lkTile("relay", !!up, OPS[op], "busy", op === "reboot" ? "Back in about 90 seconds" : "The link drops for a few seconds", false);
    else if (!has) lkTile("relay", false, r.error && r.error !== "not found" ? "No answer" : r.busy || !r.error ? "Looking…" : "Not found", r.error ? "warn" : "busy", r.error === "wrong token" ? "It refused the token" : r.error ? "It has to be on this unit's hotspot, or the same Wi-Fi" : "", false);
    else lkTile("relay", !!up, up ? (r.internet ? "Online" : "No internet") : "Not connected", up && r.internet ? "" : "warn",
      r.error ? "Last answer " + r.ageS + " s ago: " + r.error : up ? "On " + r.uplink + (r.where === "car" ? " (car hotspot)" : "") + (r.signal ? " · " + sig(r.signal) : "") : r.auto ? "Looking for home Wi-Fi or the car hotspot" : "Waiting for the car hotspot", !!r.error);
    $("lk-foot").textContent = links.helper ? "" : "One-tap switching needs the S1 Dash Switches app";
  }
  function lkAsk(title, text, ok, f) { openModal(title, text, "", ok, f); }
  $("links").addEventListener("click", function (e) {
    var b = e.target.closest && e.target.closest(".btn"); if (!b) return;
    var k = b.getAttribute("data-lk"), more = b.getAttribute("data-lka"), op = b.getAttribute("data-op");
    function soon() { lkTicks = 1; setTimeout(function () { lkTicks = 5; }, 150); }
    if (more) { B.linkAndroid(more === "hotspot" && links.helper && /Modify system settings/.test(links.hotspot.note) ? "hotspotAllow" : more); return; }
    if (k) {
      var on = links[k] && links[k].state === "on", go1 = function () { B.linkSet(k, !on); soon(); };
      if (k === "bluetooth" && on && (links.bluetooth.uses.length || links.bluetooth.devices.length))
        lkAsk("Turn Bluetooth off?", links.bluetooth.uses.length ? "Right now " + links.bluetooth.uses.join(", and ") + ". Turning it off ends that." : links.bluetooth.devices.join(", ") + " will disconnect.", "Turn off", go1);
      else if (k === "wifi" && !on && links.hotspot && links.hotspot.state === "on")
        lkAsk("Switch to Wi-Fi?", "The hotspot goes off first, so the repeater, OpenHaldex and your phone lose their connection. In the car, leave Wi-Fi off.", "Switch", go1);
      else if (k === "hotspot" && on)
        lkAsk("Turn the hotspot off?", "Everything on it loses its connection: the repeater, OpenHaldex and your phone.", "Turn off", go1);
      else go1();
      return;
    }
    if (op) { B.relayOp(op); soon(); return; }
    if (b.id === "lk-restart") {
      openModal("Restart the repeater?", "Restarting its Wi-Fi takes a few seconds. A full reboot takes about 90 seconds, and puts it back on Auto.", '<div class="row" id="lk-reboot">Full reboot<span class="chev">›</span></div>', "Restart Wi-Fi", function () { B.relayOp("restart"); soon(); });
      $("lk-reboot").onclick = function () { closeModal(); B.relayOp("reboot"); soon(); };
    }
    if (b.id === "lk-token") {
      openModal("The repeater's token", "", '<input class="tok" id="lk-tok" autocomplete="off" autocapitalize="off" autocorrect="off" spellcheck="false">', "Save", function () {
        if (!B.relayToken(tok.value)) lkAsk("That isn't a token", "It's 32 characters or more, with no spaces.", null, null);
        lkTicks = 0;
      });
      var tok = $("lk-tok"); tok.focus();
    }
  });

  // ---------- keys: remote, MMI knob, steering wheel (#1078) ----------
  // The car's controls reach the Tbox through CarPlay as ordinary key events, like a remote's.
  // Arrows / Tab / the knob move a highlight, OK / Enter presses, Back / Escape goes back.
  // Touch keeps working; the highlight shows only after a key press.
  var kfocus = null, keyLog = [], keyTester = false, nativeKeys = false;
  var MAIN_SCREENS = ["perf", "awd", "engine", "sport"];
  var FOCUSABLE = '.editing .tile, .pick, .set-tile, .row[data-dslot], .row[data-cslot], .row[data-go], .row[data-set], .row[data-mode], .row[data-pkg], .row[data-mac], .row[id], .btn, .sk, .cp, [data-go], #m-ok, #m-cancel, #dialL, #dis, .dis .pg:not([hidden]) [data-mc], .tick';
  function modalOpen() { return $("modal").className.indexOf("on") >= 0; }
  function focusables() {
    var root = modalOpen() ? $("modal") : $(current);
    if (!root) return [];
    var els = Array.prototype.slice.call(root.querySelectorAll(FOCUSABLE)).filter(function (e) {
      var r = e.getBoundingClientRect();
      return r.width > 0 && r.height > 0 && e.style.display !== "none" && !e.classList.contains("dim");
    });
    // The screen's own items first, the top bar's chips (faults, CarPlay) last: the first key lands on content.
    function inHdr(e) { return !!(e.closest && e.closest(".hdr")); }
    return els.filter(function (e) { return !inHdr(e); }).concat(els.filter(inHdr));
  }
  function setFocus(e) {
    if (kfocus) kfocus.classList.remove("kfocus");
    kfocus = e;
    if (e) { e.classList.add("kfocus"); try { e.scrollIntoView({ block: "nearest" }); } catch (x) {} }
  }
  function clearFocus() { setFocus(null); }
  /** Nearest focusable in a direction (dx, dy = -1/0/1), by distance along it plus twice the sideways offset. */
  /** Is e on the page its pager shows now (not on a page off to the side)? */
  function onShownPage(e) {
    var p = e.closest && e.closest(".paged");
    if (!p) return true;
    var r = e.getBoundingClientRect(), q = p.getBoundingClientRect();
    return r.right > q.left + 2 && r.left < q.right - 2;
  }
  /** Wheel/keys at the edge of a page: turn the page and land on its first (or last) item. */
  function pageStep(d) {
    var p = kfocus && kfocus.closest && kfocus.closest(".paged");
    if (!p || !p._pg) return false;
    var np = p._pg.page + d;
    if (np < 0 || np >= p._pg.n) return false;
    pageTo(p, np);
    var mine = focusables().filter(function (e) { return p.contains(e) && onShownPage(e); });
    if (mine.length) setFocus(d > 0 ? mine[0] : mine[mine.length - 1]);
    return true;
  }
  /** Left/right with nothing to focus on that side (e.g. Engine data's tiles): turn the screen's page. */
  function pageScreen(d) {
    var p = $(current) && $(current).querySelector(".paged");
    if (!p || !p._pg) return false;
    var np = p._pg.page + d;
    if (np < 0 || np >= p._pg.n) return false;
    pageTo(p, np); return true;
  }
  function moveFocus(dx, dy) {
    var list = focusables().filter(onShownPage);
    if (!list.length) return false;
    if (!kfocus || list.indexOf(kfocus) < 0) { setFocus(list[0]); return true; }
    var a = kfocus.getBoundingClientRect(), ax = a.left + a.width / 2, ay = a.top + a.height / 2, best = null, bs = 1e9;
    list.forEach(function (e) {
      if (e === kfocus) return;
      var r = e.getBoundingClientRect(), ddx = r.left + r.width / 2 - ax, ddy = r.top + r.height / 2 - ay;
      var along = dx ? ddx * dx : ddy * dy;
      if (along <= 2) return;
      var score = along + 2 * (dx ? Math.abs(ddy) : Math.abs(ddx));
      if (score < bs) { bs = score; best = e; }
    });
    // Nothing further on this page in that direction: the next page of the same list, if there is one.
    var sameList = best && kfocus.closest && kfocus.closest(".paged") && kfocus.closest(".paged").contains(best);
    if ((!best || !sameList) && kfocus.closest && kfocus.closest(".paged") && pageStep(dx + dy > 0 ? 1 : -1)) return true;
    if (best) setFocus(best);
    return !!best;
  }
  /** Tab / knob turns: the next or previous one in screen order. */
  function stepFocus(d) {
    var list = focusables();
    if (!list.length) return;
    var i = kfocus ? list.indexOf(kfocus) : -1;
    setFocus(list[(i + d + list.length) % list.length]);
  }
  /** Left / right on a main screen with nothing further that way, or wheel next / previous: flip screens. */
  window.flipScreen = function (d, screensOnly) {
    // The wheel's next / previous turn a screen's pages first (Engine data's four), then go to the next screen.
    if (!screensOnly && !modalOpen() && pageScreen(d)) return;
    var i = MAIN_SCREENS.indexOf(current);
    clearFocus();
    go(i < 0 ? "perf" : MAIN_SCREENS[(i + d + MAIN_SCREENS.length) % MAIN_SCREENS.length], true);
  };
  function keyName(e) { return e.key + (e.code && e.code !== e.key ? " (" + e.code + ")" : ""); }
  function logKey(name, from) {
    keyLog.unshift(new Date().toTimeString().slice(0, 8) + "  " + name + (from ? "  ·  " + from : ""));
    if (keyLog.length > 12) keyLog.pop();
    if (keyTester) renderKeyTester();
  }
  /** Every key Android gets, with the device it came from, for the key tester. */
  window.onNativeKey = function (code, name, device) { nativeKeys = true; logKey(name + " " + code, device); };
  // Buttons that don't arrive as key events: the media session, head-unit broadcasts, the system log.
  window.onProbe = function (what, from) { logKey(what, from); };
  var probeOn = "";
  window.keyProbeResume = function () { if (keyTester && B.keyProbe) { probeOn = B.keyProbe(true); renderKeyTester(); } };
  function renderKeyTester() {
    $("m-list").innerHTML = (probeOn ? '<div class="row dim" style="font-size:15px">Listening for: ' + esc(probeOn) + "</div>" : "") +
      (keyLog.length ? keyLog.map(function (l) { return '<div class="row" style="font-size:17px">' + esc(l) + "</div>"; }).join("")
      : '<div class="row dim">Press a button…</div>');
    $("m-list").style.display = "block";
  }
  function openKeyTester() {
    keyLog = []; keyTester = true;
    probeOn = typeof B.keyProbe === "function" ? B.keyProbe(true) : "";
    openModal("Key tester", "Press each MMI, steering-wheel and remote button once. Newest first; also saved to logs/keys.log. While this is open, S1 Dash takes the media buttons (music keeps playing). Back or Cancel closes." +
      (probeOn.indexOf("system log: off") >= 0 ? " To see the head unit’s own key messages too, run once from a computer: adb shell pm grant com.louij2.s1dash android.permission.READ_LOGS" : ""), "", null, null);
    renderKeyTester();
  }
  document.addEventListener("keydown", function (e) {
    if (!nativeKeys) logKey(keyName(e), "");
    if (keyTester) { if (e.key === "Escape" || e.key === "Backspace" || e.key === "GoBack") { closeModal(); e.preventDefault(); } return; }
    var t = e.target && e.target.tagName;
    if (t === "INPUT" || t === "TEXTAREA") { if (e.key === "Escape") e.target.blur(); return; }
    var k = e.key, handled = true, first = !kfocus;
    if (skipBoot) { skipBoot(); e.preventDefault(); return; }   // any key skips the start-up
    if (alertKey(k)) { e.preventDefault(); return; }
    if (current === "menu" && ringMode() && !modalOpen() && (k === "ArrowLeft" || k === "ArrowRight" || k === "ArrowUp" || k === "ArrowDown" || k === "Enter")) {
      if (k === "Enter") ringItems[ringSel].row.click(); else ringTurn(k === "ArrowRight" || k === "ArrowDown" ? 1 : -1);
      e.preventDefault(); return;
    }
    if (k === "ArrowDown") { if (!first) moveFocus(0, 1); else moveFocus(0, 0); }
    else if (k === "ArrowUp") { if (!first) moveFocus(0, -1); else moveFocus(0, 0); }
    else if (k === "ArrowRight" || k === "ArrowLeft") {
      var d = k === "ArrowRight" ? 1 : -1;
      var spg = !modalOpen() && $(current) && $(current).querySelector(".paged");
      // Focus outside the screen's pages (or none there to focus, as on Engine data): left/right turns the page.
      if (spg && spg._pg && spg._pg.n > 1 && !(kfocus && spg.contains(kfocus)) && pageScreen(d)) {}
      else if (first) moveFocus(0, 0);
      else if (!moveFocus(d, 0) && !(modalOpen() ? false : pageScreen(d)) && !modalOpen() && MAIN_SCREENS.indexOf(current) >= 0) window.flipScreen(d, true);
    }
    else if (k === "Tab") stepFocus(e.shiftKey ? -1 : 1);
    else if (k === "Enter" || k === " " || k === "Select") { if (kfocus) kfocus.click(); else moveFocus(0, 0); }
    else if (k === "Escape" || k === "Backspace" || k === "GoBack" || k === "BrowserBack") { clearFocus(); window.goBack(); }
    else handled = false;
    if (handled) e.preventDefault();
  }, true);
  // A touch or click puts the highlight away; it comes back with the next key.
  document.addEventListener("pointerdown", function (e) { if (e.pointerType !== "mouse") clearFocus(); }, true);

  go(first, true);
  tick();
  startup(first);
  setTimeout(promptPerms, 2500);
  setInterval(tick, 100);
  requestAnimationFrame(animate);
})();
