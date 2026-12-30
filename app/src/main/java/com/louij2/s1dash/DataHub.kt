package com.louij2.s1dash

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Shared state between the data sources and the UI. Sources call [put]; the
 * WebView polls [snapshot]. Values older than [STALE_MS] are left out so the
 * UI shows "--" instead of a frozen reading.
 */
object DataHub {
    const val STALE_MS = 3000L

    private val values = ConcurrentHashMap<String, Double>()
    private val stamps = ConcurrentHashMap<String, Long>()
    private val holds = ConcurrentHashMap<String, Long>()  // ECU values: how long this adapter's readings stay good
    @Volatile var focusAll = false                         // a screen is showing values beyond the core dials
    val status = ConcurrentHashMap<String, String>()

    @Volatile var haldexDtcJson: String = "{}"
    @Volatile var ecuDtcJson: String = "{}"
    @Volatile var boostPeak: Double = 0.0
    @Volatile var ecuPart: String? = null       // spare part number, 0xF187
    @Volatile var ecuFlashLog: String? = null   // flash record, 0xF15B; empty = couldn't be read
    @Volatile var ecuInfo: Map<String, String> = emptyMap()   // #1039: the identification DIDs, by EcuInfo key
    @Volatile var ecuInfoAt = 0L
    @Volatile var ecuInfoBusy = false

    lateinit var prefs: SharedPreferences
        private set
    lateinit var appContext: Context
        private set

    private var openHaldex: OpenHaldexSource? = null
    private var bm6: Bm6Source? = null
    private var ecu: EcuPoller? = null
    private var demo: DemoSource? = null

    val DEFAULTS = mapOf(
        "theme" to "s1",              // s1 | quattro | mmi
        "ohEnabled" to "1",
        "ohHost" to "auto",           // auto = find OpenHaldex by name (#992); or a typed address
        "ecuAdapter" to "none",       // none | bridge (SimosTools dongle) | elm (ELM327, e.g. the wheel's dongle)
        "ecuMac" to "",               // adapter MAC; for the bridge, empty = find it by name
        "bridgeName" to "BLE_TO_ISOTP20",
        "bridgePassword" to "",       // the bridge's adapter password as set in SimosTools; empty = its default
        "dtcIndicator" to "1",
        "boostTarget" to "1.8",       // expected peak boost, bar, marked on the dial
        "autoLog" to "pedal",         // off | pedal | slot | both: record on its own (#1038, #1300). WOT by default; old cruise/either mean WOT (the stalk is the map menu)
        "autoLogSlot" to "2",         // the map slot that records the whole time it runs (autoLog slot / both)
        "carplayPkg" to "",           // the head unit's CarPlay app, picked in Settings (#1060)
        "carplayName" to "",
        "returnBubble" to "1",        // floating "S1" button over other apps to come back
        "openAtBoot" to "1",          // open S1 Dash when the unit starts (the dash only, not the phone sending to it)
        "tailscaleAtBoot" to "1",     // and ask Tailscale to connect, so logs can upload
        "alertChime" to "1",          // #1508: a quiet double beep when a critical alert comes up
        "alertOverlay" to "1",        // and a red banner over CarPlay / other apps (needs display over other apps)
        "alertExpertMin" to "0",      // remind after this many minutes in OpenHaldex Expert mode; 0 = never
        "adbHome" to "0",             // #1307: Wireless debugging back after a restart, home Wi-Fi only
        "adbHomeWifi" to "",          // home Wi-Fi names, one per line
        "stayConnected" to "1",       // keep OpenHaldex and the dongle going behind CarPlay (#1061)
        "unitPressure" to "bar",      // bar | psi | kPa: what the screens show; logs stay metric
        "unitTyre" to "psi",          // psi | bar | kPa: tyre pressures only (UK gauges read psi; boost stays in unitPressure)
        "unitTemp" to "C",            // C | F
        "unitSpeed" to "kmh",         // kmh | mph
        "unitTorque" to "Nm",         // Nm | lbft
        "unitPower" to "PS",          // PS | hp | kW
        "permPrompted" to "",         // which missing permissions the start-up prompt already asked about
        "mediaKeysFlip" to "0",       // wheel next/previous flip S1 Dash screens while it's in front (#1078)
        "needleFeel" to "smooth",     // smooth | sport: how the dial needles move
        "dialL" to "boost",         // what the dials and centre lines show (Settings > Dials)
        "dialLs" to "coolant",
        "dialR" to "oil",
        "dialRs" to "hxClutchTemp",
        "cen1" to "peak",
        "cen2" to "atm",
        "cen3" to "hxVolts",
        "cen4" to "clutchLoad",
        "disNav" to "1",              // centre display: navigation page from a nav app's turn notification
        "disMedia" to "1",            // centre display: media page for the player that's playing
        "disMediaPop" to "1",         // show the media page for a few seconds when the track changes
        "bm6Enabled" to "1",          // Leagend BM6 battery monitor over BLE: searched for by name unless bm6Mac is set
        "bm6Mac" to "",
        "bm6Type" to "",              // battery type sent to the BM6: "" leaves it, lead | agm | lithium
        "menuStyle" to "tiles",
        "driveSide" to "rhd",         // soft keys Back / Performance on the driver's side: "rhd" bottom right, "lhd" bottom left       // Car page: "tiles" (Classic) or "ring" (the menu round the car)
        "logServer" to "",            // s1-logs server for the log uploader (#947); set by pairing
        "logTune" to "",              // optional tune label sent with each log
        "mapSlot" to "0",             // read the switch patch's map slot through HSL (3E); off for ECUs without the patch
        "mapSlotAuto" to "1",         // try HSL once per connection and switch mapSlot on when it answers; 0 once the user switches it off
        "mapSlotBase" to "0",         // the raw value for slot 1 (0 as the patch's code suggests)
        "mapSlotNames" to "",         // the six slot names, | separated; blank = the defaults
        "hslLog" to "1",              // record over HSL (3E) when the ECU is one whose addresses are known (HslChannels)
        "engPages" to "",             // Engine data pages and their tiles (JSON); blank = the default four
        "updateCheck" to "1",         // look for a new S1 Dash release on GitHub every 6 hours
        "updateAuto" to "1",          // and download it in the background (installing always takes a tap)
        "trackCar" to "0",
        "smsEnabled" to "0",          // answer WHERE/STATUS texts from the listed numbers with the PIN (#1263); off unless switched on
        "faultMods" to "",            // modules Fault memory scans, comma separated VCDS addresses; empty = every one it can reach (#1330)
        "smsNumbers" to "",           // the numbers allowed to text the car, comma separated (the PIN is kept apart, hashed)            // send where the car is to the paired s1-logs server (#1263); off unless switched on
        "parkWebhook" to "",          // Home Assistant webhook for where the car was parked; blank = this device only
        "carPaint" to "sepang",       // your S1's paint, for the start-up and the menu car
        "carRoof" to "body",          // contrast roof colour, or "body"
        "carPicture" to "photo",      // start-up and Car menu: "photo" (built-in, in your paint), "own" photo, or "drawn"
        "carPhotoLights" to "[]",     // your photo: light spots as [[x%, y%], ...] for brake lights and hazards
        "carPhotoLamp" to "",         // your photo: the headlight as [x%, y%], where the new start-up begins
        "startupAnim" to "1",         // start-up: "1" new (logo, headlight, the car turns into the Car page), "classic" the S1 badge, "0" off
        "openScreen" to "perf",       // where the start-up ends: "perf", "last" (the screen you left) or "menu" (the Car page)
        "needleSweep" to "1",
        "chronoGps" to "1",           // Chrono: this device's GPS for laps and timers
        "gSource" to "auto",          // g-force: auto (this device, else a phone) | device | phone
        "gpsSource" to "auto",        // GPS: auto (this device while it has a fix, else a phone) | device | phone
        "linkRole" to "dash",         // dash | sensor: this device is the phone sending its g-force and GPS to the dash
        "tpmsSource" to "off",        // tyres (#982): off | usb (a receiver on this unit) | link (the head unit sends them) | sim
        "tpmsRelay" to "0",           // a unit with the receiver also sends the tyres to the dash over the Wi-Fi link
        "tpmsBaud" to "19200",        // the receiver's serial speed
        "tpmsFront" to "230",         // cold target pressures, kPa above the atmosphere (2.3 / 2.2 bar)
        "tpmsRear" to "220",
        "perfTyres" to "1",           // the four pressures beside the wheels of the Performance screen's car
        "tpmsSwap" to "none",         // sensors moved round: none | fr (front-rear) | lr (left-right) | x (crossed)
        "backupServer" to "",         // where OpenHaldex config backups go too; blank = the paired s1-logs server (Logs), if any
        "demo" to "0",               // 0 off | 1 made-up readings | 2 replay a real log (#1301)
        "uiScale" to "100",           // percent of the largest size that fits the screen
    )

    fun init(ctx: Context) {
        appContext = ctx.applicationContext
        prefs = appContext.getSharedPreferences("s1dash", Context.MODE_PRIVATE)
    }

    fun setting(key: String): String = prefs.getString(key, DEFAULTS[key] ?: "") ?: ""

    fun settingsJson(): String {
        val o = JSONObject()
        for (k in DEFAULTS.keys) o.put(k, setting(k))
        return o.toString()
    }

    fun setSetting(key: String, value: String) {
        if (key !in DEFAULTS) return
        prefs.edit().putString(key, value).apply()
        if (key == "autoLog" || key == "autoLogSlot") AutoLogger.restart()
        if (key == "stayConnected") KeepAliveService.apply(appContext)
        if (key == "adbHome") AdbHome.kick(appContext, if (value == "1") "switched on" else "switched off")
        if (key == "demo" && value != "2") Replay.close()
        if (key in setOf("tpmsSource", "tpmsRelay", "tpmsBaud") && sourceOwners.isNotEmpty() && setting("demo") != "1") TpmsHub.start(appContext, false)
        if (key in setOf("ohEnabled", "ohHost", "ecuAdapter", "ecuMac", "bridgeName", "bridgePassword", "demo", "bm6Enabled", "bm6Mac", "bm6Type", "chronoGps", "gSource", "gpsSource", "linkRole")) restartSources()
    }

    fun put(key: String, v: Double?) {
        if (v == null || v.isNaN() || v.isInfinite()) return
        values[key] = v
        stamps[key] = System.currentTimeMillis()
        if (key == "boost" && v > boostPeak) boostPeak = v
    }

    // ---------- replay (#1301): a real log's readings laid over the live ones, kept apart from them ----------
    private val rValues = ConcurrentHashMap<String, Double>()
    private val rStamps = ConcurrentHashMap<String, Long>()
    /** A replay is feeding readings: screens, alerts and Android Auto see them, the logger, trips and tracker don't. */
    @Volatile var replaying = false
    @Volatile var replayPeak = 0.0

    fun putReplay(key: String, v: Double) {
        if (v.isNaN() || v.isInfinite()) return
        rValues[key] = v
        rStamps[key] = System.currentTimeMillis()
        if (key == "boost" && v > replayPeak) replayPeak = v
    }

    fun clearReplay() { replaying = false; rValues.clear(); rStamps.clear(); replayPeak = 0.0 }

    private fun replayFresh(key: String): Double? {
        if (!replaying) return null
        val t = rStamps[key] ?: return null
        return if (System.currentTimeMillis() - t <= STALE_MS) rValues[key] else null
    }

    /** A real reading only, never a replayed one: for trips, the tracker, the clutch model and the replay's own guard. */
    fun liveGet(key: String): Double? = fresh(key) ?: FALLBACK[key]?.let { fresh(it) }

    /** Readings are coming in from the ECU or OpenHaldex right now. */
    fun liveEngineData(): Boolean {
        val now = System.currentTimeMillis()
        for ((k, t) in stamps) {
            if (now - t > holdFor(k)) continue
            if (holds.containsKey(k) || k.startsWith("hx") || k.startsWith("oh") || k == "speed" || k in ECU_KEYS) return true
        }
        return false
    }
    private val ECU_KEYS by lazy { EcuPids.ALL.map { it.key }.toSet() }

    /** The fastest live speed, km/h: ECU, OpenHaldex or GPS. Null = nothing says. */
    fun liveKmh(): Double? = listOf("ecuSpeed", "speed", "gpsSpeed").mapNotNull { fresh(it) }.maxOrNull()

    /** Values OpenHaldex can stand in for when the ECU dongle isn't connected. The ECU wins when both exist. */
    private val FALLBACK = mapOf("oil" to "ohOil", "coolant" to "ohCoolant", "boost" to "ohBoost")

    /** Hold times for sources other than the ECU (OpenHaldex); dropEcuValues leaves these alone. */
    private val sourceHolds = ConcurrentHashMap<String, Long>()

    fun holdLonger(keys: List<String>, ms: Long) { for (k in keys) sourceHolds[k] = ms }

    private fun holdFor(key: String) = holds[key] ?: sourceHolds[key] ?: COUNT_HOLDS[key] ?: STALE_MS
    /** Fault counts are read every 30-60 s, not every cycle: keep them until the next read is well overdue (#1330). */
    private val COUNT_HOLDS = mapOf("dtcEcu" to 150_000L, "dtcCrit" to 300_000L)

    private fun fresh(key: String): Double? {
        val t = stamps[key] ?: return null
        return if (System.currentTimeMillis() - t <= holdFor(key)) values[key] else null
    }

    fun wantAllValues() = focusAll || Logger.active || AutoLogger.recording

    /** Values to read every cycle on top of the core dials: the auto-record trigger's, while it's armed. */
    fun extraFastKeys(): Set<String> = if (AutoLogger.armed) LogTrigger.KEYS else emptySet()

    fun setHolds(fastMs: Long, slowMs: Long, fastKeys: List<String>, derived: List<String>) {
        for (p in EcuPids.ALL) holds[p.key] = slowMs
        for (k in fastKeys) holds[k] = fastMs
        for (k in derived) holds[k] = fastMs
    }

    /** The ECU connection went: don't keep showing its values for a long hold. */
    fun dropEcuValues() {
        for (k in holds.keys) { stamps.remove(k); values.remove(k) }
        holds.clear()
        status.remove("ecuData")
        status.remove("ecuRate")
    }

    fun get(key: String): Double? = replayFresh(key) ?: fresh(key) ?: FALLBACK[key]?.let { fresh(it) }

    fun snapshot(): String {
        val now = System.currentTimeMillis()
        val v = JSONObject()
        for ((k, value) in values) {
            val t = stamps[k] ?: continue
            if (now - t <= holdFor(k)) v.put(k, value)
        }
        for ((k, fb) in FALLBACK) if (!v.has(k)) fresh(fb)?.let { v.put(k, it) }
        if (replaying) for ((k, value) in rValues) { val t = rStamps[k] ?: continue; if (now - t <= STALE_MS) v.put(k, value) }
        val s = JSONObject()
        for ((k, value) in status) s.put(k, value)
        val o = JSONObject()
            .put("v", v)
            .put("s", s)
            .put("peak", if (replaying) replayPeak else boostPeak)
            .put("logging", Logger.active || AutoLogger.recording)
            // Red dot = recording by hand, blue = auto-record (WOT / cruise), as in SimosTools.
            .put("logMode", if (Logger.active) "manual" else if (AutoLogger.recording) "auto" else "")
            .put("logWhy", if (!Logger.active && AutoLogger.recording) AutoLogger.cause else "")
            .put("logSince", if (Logger.active) Logger.since else if (AutoLogger.recording) AutoLogger.since else 0L)
            .put("t", now)
        Replay.brief()?.let { o.put("replay", it) }
        return o.toString()
    }

    /** Learned from real drives and kept across restarts. The demo uses its own model, so it can't touch these. */
    val clutch: ClutchModel by lazy {
        ClutchModel(ClutchModel.decode(prefs.getString(CLUTCH_RATIOS_KEY, "") ?: "")) { r ->
            prefs.edit().putString(CLUTCH_RATIOS_KEY, ClutchModel.encode(r)).apply()
        }
    }
    private const val CLUTCH_RATIOS_KEY = "clutchRatios"
    val CLUTCH_INPUTS = listOf("rpm", "ecuSpeed", "gear", "torque")

    /** Runs the clutch estimate on the latest readings and publishes the results. */
    fun feedClutch(model: ClutchModel) {
        val rpm = liveGet("rpm") ?: return
        val kmh = liveGet("ecuSpeed") ?: return
        val gear = liveGet("gear") ?: return
        val nm = liveGet("torque") ?: return
        val out = model.update(System.currentTimeMillis(), rpm, kmh, gear.toInt(), nm)
        put("clutchSlip", out.slipPct)
        put("clutchLoad", out.loadPct)
        put("clutchWarn", if (out.warn) 1.0 else 0.0)
    }

    fun clutchInfoJson(): String = JSONObject()
        .put("gears", org.json.JSONArray(clutch.learned().keys.sorted()))
        .toString()

    private val sourceOwners = HashSet<String>()

    /** The phone screen and Android Auto both need the data, so it runs until the last of them lets go. */
    @Synchronized
    fun acquireSources(owner: String) {
        val first = sourceOwners.isEmpty()
        sourceOwners += owner
        if (first) startSources()
    }

    @Synchronized
    fun releaseSources(owner: String) {
        if (sourceOwners.remove(owner) && sourceOwners.isEmpty()) { Replay.stop(); stopSources() }
    }

    fun startSources() {
        ConnLog.start()
        Alerts.start()
        AutoLogger.start()
        if (setting("demo") == "1") {
            status["g"] = "demo"
            demo = DemoSource().also { it.start() }
            status["oh"] = "demo"
            status["ecu"] = "demo"
            status["bm6"] = "demo"
            TpmsHub.start(appContext, demo = true)
            return
        }
        if (setting("ohEnabled") == "1") {
            openHaldex = OpenHaldexSource(appContext, setting("ohHost")).also { it.start() }
        } else status["oh"] = "off"
        if (setting("linkRole") == "sensor") {
            SensorLink.send(appContext) // this device is the phone: its sensors go to the dash
        } else {
            if (setting("gSource") != "phone") gSensor = GSensor(appContext).also { it.start() }
            if (setting("chronoGps") == "1" && setting("gpsSource") != "phone") gps = GpsSource(appContext).also { it.start() }
            SensorLink.listen(appContext)
        }
        ChronoHub.start()
        TripHub.start()
        if (setting("bm6Enabled") == "1") bm6 = Bm6Source(appContext, setting("bm6Mac")).also { it.start() }
        else status["bm6"] = "off"
        TpmsHub.start(appContext, demo = false)
        startEcu()
    }

    private var gSensor: GSensor? = null
    private var gps: GpsSource? = null

    private fun startEcu() {
        val adapter = setting("ecuAdapter")
        if (CalFlash.holdsDongle()) {
            status["ecu"] = "paused for flash"
        } else if (adapter == "bridge" || adapter == "elm") {
            ecu = EcuPoller(appContext, adapter, setting("ecuMac"), setting("bridgeName")).also { it.start() }
        } else status["ecu"] = "off"
    }

    fun stopSources() {
        AutoLogger.stop()
        ConnLog.stop()
        openHaldex?.stop(); openHaldex = null
        ecu?.stop(); ecu = null
        // The made-up readings go with the demo, so a replay or the real car doesn't start out under them.
        demo?.let { it.stop(); values.clear(); stamps.clear() }; demo = null
        gSensor?.stop(); gSensor = null
        gps?.stop(); gps = null
        SensorLink.stop()
        ChronoHub.stop()
        TripHub.stop()
        bm6?.stop(); bm6 = null
        TpmsHub.stop()
        ecuReleased = false
    }

    @Volatile private var ecuReleased = false

    /**
     * The phone screen went out of sight. The SimosTools bridge takes one connection, so let go of
     * the dongle for SimosTools (#967), unless Android Auto is showing the data or the logger is running.
     */
    @Synchronized
    fun screenHidden(owner: String) {
        if (sourceOwners != setOf(owner) || Logger.active || ecu == null) return
        ecu?.stop(); ecu = null
        ecuReleased = true
        dropEcuValues()
        status.remove("simos")
        status["ecu"] = "released while S1 Dash is in the background"
    }

    /** Back on screen: take the dongle again if it was let go in [screenHidden]. */
    @Synchronized
    fun screenShown() {
        if (!ecuReleased) return
        ecuReleased = false
        startEcu()
    }

    /** The notification's Disconnect button: everything stops until S1 Dash is opened again. */
    @Volatile var disconnectedByUser = false
        private set

    @Synchronized
    fun disconnectByUser() {
        disconnectedByUser = true
        Replay.stop()
        stopSources()
        status["oh"] = "disconnected"
        status["ecu"] = "disconnected"
    }

    /** Back on screen after a Disconnect: connect again. */
    @Synchronized
    fun reconnectAfterUser() {
        if (!disconnectedByUser) return
        disconnectedByUser = false
        if (sourceOwners.isNotEmpty()) startSources()
    }

    fun restartSources() {
        stopSources()
        startSources()
    }

    fun openHaldex(): OpenHaldexSource? = openHaldex
    fun ecu(): EcuPoller? = ecu

    /** Columns written by the data logger, in order. */
    val LOG_COLUMNS = listOf(
        "rpm", "boost", "map", "mapSp", "ambient", "iat", "coolant", "oil", "knockAvg",
        "knock1", "knock2", "knock3", "knock4", "timing", "wastegate", "put", "lambda", "afr", "stft", "ltft",
        "fpDi", "fpMpi", "pedal", "throttle", "speed", "ecuSpeed", "gear", "torque",
        "clutchSlip", "clutchLoad", "clutchWarn", "battery",
        "putSp", "lambdaSp", "torqueReq", "fpDiSp", "fpMpiSp", "lpfpDuty", "cruise", "boostDev", "lambdaDev", "fpDiDev", "fpMpiDev",
        "hxMode", "hxLock", "hxLockTarget", "hxClutchTemp", "hxModuleTemp", "hxVolts", "hxTempProt",
        "gLat", "gLon",
        // #1508: the Haldex's own health, OpenHaldex's bus rate against its sleep threshold, the fault counts.
        "hxLimp", "hxFaultStored", "hxAwdLamp", "hxTemp", "hxHaldexCan", "hxBusFps", "ohWakeThr", "dtcHaldex", "dtcEcu",
        "bmVolts", "bmTemp", "bmSoc",
        "mapSlotNo",                  // the running map slot, 1-6, read over HSL (blank without the patch)
    ) + HslChannels.NEW_KEYS          // HSL only; blank over mode 22

    private fun logHeader() = "time_ms," + LOG_COLUMNS.joinToString(",") + "\n"

    /** One CSV row of the logged columns, without the time. */
    private fun logValues(): String {
        val row = StringBuilder()
        for (c in LOG_COLUMNS) {
            row.append(',')
            get(c)?.let { row.append(String.format(Locale.UK, "%.3f", it)) }
        }
        return row.toString()
    }

    private fun logName(prefix: String): String = prefix + SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.UK).format(Date()) + ".csv"

    /**
     * Records on its own when the [LogTrigger] says so (#1038). Keeps the last 2 s of rows in memory,
     * so a recording starts with the lead-in, and closes it 2 s after the trigger lets go.
     * Stands aside while a manual recording runs.
     */
    /**
     * The ECU poller's heartbeat: one tick per completed read cycle. Log rows follow it while the ECU is live,
     * so each row is one real set of readings instead of the same values repeated every 100 ms (#1300).
     */
    object EcuClock {
        @Volatile var cycle = 0L
            private set
        @Volatile private var at = 0L
        fun tick() { cycle++; at = System.currentTimeMillis() }
        fun live(now: Long = System.currentTimeMillis()) = now - at < 1000

        /** Waits for the next row: the next ECU cycle while it's live, else 100 ms. Returns the cycle seen. */
        fun nextRow(lastSeen: Long): Long {
            val start = System.currentTimeMillis()
            while (true) {
                Thread.sleep(10)
                val now = System.currentTimeMillis()
                if (live(now)) { if (cycle != lastSeen) return cycle; if (now - start > 1000) return cycle }
                else if (now - start >= 100) return cycle
            }
        }
    }

    /** Whether the poller should read every logged value each cycle: a recording runs, or WOT is near (auto-record armed). */
    fun logHot(): Boolean = Logger.active || AutoLogger.recording || (AutoLogger.armed && (get("pedal") ?: 0.0) > 50.0)

    object AutoLogger {
        @Volatile var recording = false
            private set
        /** What started the recording in progress: "WOT" or "MAP 2". */
        @Volatile var cause = ""
            private set
        @Volatile var since = 0L
            private set
        @Volatile var armed = false
            private set
        private var thread: Thread? = null

        @Volatile private var running = false

        @Synchronized
        fun start() { running = true; restart() }

        @Synchronized
        fun stop() { running = false; thread?.interrupt(); thread = null; recording = false; armed = false }

        @Synchronized
        fun restart() {
            thread?.interrupt(); thread = null
            recording = false
            armed = false
            if (!running) return
            val trigger = LogTrigger(setting("autoLog"), setting("autoLogSlot").toIntOrNull())
            armed = trigger.armed
            if (!armed) return
            thread = Thread({ run(trigger) }, "auto-logger").also { it.start() }
        }

        private fun run(trigger: LogTrigger) {
            val lead = ArrayDeque<Pair<Long, String>>()
            val gap = ArrayList<Pair<Long, String>>()   // rows after the tail, kept only if another pull joins
            val sLead = ArrayDeque<SimosRow>()          // the same two for the SimosTools-format copy
            val sGap = ArrayList<SimosRow>()
            var simos: SimosCsv? = null
            var sSeen = SimosFeed.last()
            var out: FileWriter? = null
            var t0 = 0L
            var seen = -1L
            try {
                while (!Thread.currentThread().isInterrupted) {
                    val now = System.currentTimeMillis()
                    val row = logValues()
                    val sRows = SimosFeed.after(sSeen)
                    sRows.lastOrNull()?.let { sSeen = it.seq }
                    // Never records a replay: those readings came from a log already.
                    val slotNow = liveGet("mapSlotRaw")?.let { MapSlot.slot(it.toInt(), setting("mapSlotBase").toIntOrNull() ?: 0) }
                    val st = if (Logger.active || replaying) LogTrigger.State.IDLE else trigger.update(now, liveGet("pedal"), slotNow)
                    val on = st == LogTrigger.State.ON
                    if (st == LogTrigger.State.GAP && out != null) { gap.add(now to row); sGap += sRows; seen = EcuClock.nextRow(seen); continue }
                    if (on && out != null && gap.isNotEmpty()) { for ((t, r) in gap) out.write((t - t0).toString() + r + "\n"); gap.clear(); simos?.write(sGap) }
                    if (!on) gap.clear()
                    sGap.clear()
                    if (on && out == null) {
                        val name = logName("s1dash_auto_")
                        out = FileWriter(File(Logger.dir(), name))
                        out.write(logHeader())
                        t0 = lead.firstOrNull()?.first ?: now
                        for ((t, r) in lead) out.write((t - t0).toString() + r + "\n")
                        lead.clear()
                        simos = Logger.simosCsv(name).also { it.write(sLead) }
                        sLead.clear()
                        cause = trigger.cause; since = t0
                        recording = true
                    }
                    if (out != null && !on) {
                        // Over 10 s since the last pull (or a manual recording / replay took over): the held-back rows go.
                        simos?.close(); simos = null
                        out.close(); out = null; recording = false; LogSync.kick(appContext)
                    }
                    if (out != null) {
                        out.write((now - t0).toString() + row + "\n")
                        simos?.write(sRows)
                    } else if (replaying) {
                        lead.clear(); sLead.clear()
                    } else {
                        sLead += sRows
                        while (sLead.isNotEmpty() && now - sLead.first().t > LogTrigger.LEAD_MS) sLead.removeFirst()
                        lead.addLast(now to row)
                        while (lead.isNotEmpty() && now - lead.first().first > LogTrigger.LEAD_MS) lead.removeFirst()
                    }
                    seen = EcuClock.nextRow(seen)
                }
            } catch (_: InterruptedException) {
            } catch (_: java.io.IOException) {
            } finally {
                try { out?.close() } catch (_: Exception) {}
                simos?.close()
                recording = false
            }
        }
    }

    object Logger {
        @Volatile var active = false
            private set
        @Volatile var file: File? = null
            private set
        @Volatile var since = 0L
            private set
        private var thread: Thread? = null

        fun dir(): File = File(appContext.getExternalFilesDir(null) ?: appContext.filesDir, "logs").also { it.mkdirs() }

        /** The SimosTools-format copy of the log called [name]. */
        fun simosCsv(name: String) = SimosCsv(File(dir(), SimosCsv.FOLDER), SimosCsv.baseFor(name), BuildConfigInfo.version(appContext))

        fun sessions(): Int = dir().listFiles { f -> f.name.endsWith(".csv") }?.size ?: 0

        @Synchronized
        fun start() {
            if (active || replaying) return    // a replay isn't recorded again
            val f = File(dir(), logName("s1dash_"))
            file = f
            since = System.currentTimeMillis()
            active = true
            thread = Thread {
                val simos = simosCsv(f.name)
                var sSeen = SimosFeed.last()
                try { FileWriter(f).use { w ->
                    w.write(logHeader())
                    val t0 = System.currentTimeMillis()
                    var seen = -1L
                    while (active) {
                        w.write((System.currentTimeMillis() - t0).toString() + logValues() + "\n")
                        SimosFeed.after(sSeen).let { rows -> rows.lastOrNull()?.let { sSeen = it.seq }; simos.write(rows) }
                        try { seen = EcuClock.nextRow(seen) } catch (_: InterruptedException) { break }
                    }
                    w.flush()
                } } finally { simos.close() }
            }.also { it.name = "logger"; it.start() }
        }

        @Synchronized
        fun stop() {
            active = false
            thread?.interrupt()
            thread = null
            LogSync.kick(appContext)   // sends it once it's settled and there's a network
        }
    }
}
