package com.louij2.s1dash

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Polls the OpenHaldex-C6 controller's HTTP API over its Wi-Fi access point.
 * OpenHaldex stays the only thing that controls the Haldex; mode changes are
 * requests to it (POST /api/mode).
 */
class OpenHaldexSource(private val ctx: Context, setting: String) {
    @Volatile private var running = false
    private var thread: Thread? = null
    private val commands = LinkedBlockingQueue<() -> Unit>()
    private val address = OhAddress(setting, DataHub.prefs.getString(LAST_FOUND, null)) {
        DataHub.prefs.edit().putString(LAST_FOUND, it).apply()
    }
    private val finder = if (address.auto) OhFinder(ctx) { found, how ->
        address.found(found, how)
        showAddress()
    } else null
    private val host get() = address.host

    fun start() {
        running = true
        DataHub.holdLonger(KEYS, HOLD_MS)
        // Read every 5 minutes and every 30 s: the 10 s hold blanked them between reads (#1508).
        DataHub.holdLonger(listOf("dtcHaldex"), 6 * 60_000L)
        DataHub.holdLonger(listOf("ohWakeThr", "ohSleepCalFps"), 70_000L)
        BusRate.reset()
        showAddress()
        finder?.search()
        thread = Thread({ loop() }, "openhaldex").apply { start() }
    }

    fun stop() {
        running = false
        finder?.stop()
        thread?.interrupt()
    }

    private fun showAddress() {
        DataHub.status["ohAt"] = "${address.host} (${address.source})"
    }

    fun setMode(mode: Int) = commands.offer {
        post("/api/mode", JSONObject().put("mode", mode).toString(), MODE_READ_MS)
        lastSettings = 0L // re-read the flags that can make the controller ignore it
    }

    @Volatile private var lastSettings = 0L
    /** Off until the settings say which generation this is, so a PQ car never flashes "ASR OFF". */
    @Volatile private var asrReliable = false

    /** Switches OpenHaldex's "Enable Live Diagnostics" (the Haldex voltage and temperatures need it). */
    fun setLiveDiag(on: Boolean) = commands.offer {
        post("/api/settings", JSONObject().put("liveDiagEnabled", on).toString())
        lastSettings = 0L // read it back
    }

    /** Backs up the controller's settings now, as they are, with a copy in Downloads. */
    fun backupNow() = commands.offer {
        val o = get("/api/settings")?.let { JSONObject(it) }
        DataHub.status["ohBackupMsg"] = if (o == null) "Not connected to OpenHaldex" else try {
            val f = OhBackups.save(o, readWifi())
            "Backed up. Copy in " + OhBackups.toDownloads(f)
        } catch (e: Exception) { "Backed up here; no copy in Downloads (${e.message})" }
    }

    /** The settings the controller has now are right: keep them as the backup. */
    fun keepConfig() = commands.offer {
        OhBackups.keepNext()
        lastSettings = 0L
    }

    /**
     * Puts a backup back, the same way as the OpenHaldex page's Import. Wi-Fi goes last, and
     * only where it differs, since it restarts the controller's Wi-Fi (and this connection).
     */
    fun restore(name: String, apPw: String, staPw: String) = commands.offer {
        fun say(m: String) { DataHub.status["ohRestore"] = m }
        say("Restoring…")
        val b = OhBackups.load(name) ?: return@offer say("Couldn't read that backup")
        for ((path, body) in OhConfig.restoreSteps(b)) {
            val r = post(path, body) ?: return@offer say("Stopped part-way: OpenHaldex didn't answer. Restore again once it's connected")
            if (path == "/api/tune" && !(try { JSONObject(r).optBoolean("ok") } catch (_: Exception) { false }))
                return@offer say("Stopped: OpenHaldex refused the tune table")
        }
        val wifi = readWifi()
        val steps = OhConfig.wifiSteps(b, wifi?.apSsid, wifi?.staSsid, apPw, staPw)
        var wifiFailed = 0
        for ((path, body) in steps) if (post(path, body) == null) wifiFailed++
        ConnLog.add("OpenHaldex config restored from $name")
        say(when {
            wifiFailed > 0 -> "Settings restored. Wi-Fi didn't all take: set it on the OpenHaldex page"
            steps.isNotEmpty() -> "Restored. OpenHaldex is restarting its Wi-Fi: reconnecting…"
            else -> "Restored ✓"
        })
        lastSettings = 0L // read it back: the warning clears once it matches
    }

    private fun readWifi(): OhBackups.Wifi? {
        val ap = get("/api/wifi/ssid")?.let { JSONObject(it) } ?: return null
        val pw = get("/api/wifi")?.let { JSONObject(it) }
        val sta = get("/api/wifi/sta")?.let { JSONObject(it) }
        return OhBackups.Wifi(ap.optString("ssid").ifEmpty { null }, pw?.optBoolean("passwordSet") == true,
            sta?.optString("ssid")?.ifEmpty { null }, sta?.optBoolean("passwordSet") == true)
    }

    fun readDtcs() = commands.offer { dtcJob(false) }

    fun clearDtcs() = commands.offer { dtcJob(true) }

    private fun loop() {
        var lastDtc = 0L
        var lastGood = System.currentTimeMillis()
        // Lost means no good reply for LOST_MS, not a count of misses: one slow C6 reply isn't a drop (#1061).
        fun lost(why: String) {
            if (System.currentTimeMillis() - lastGood > LOST_MS) DataHub.status["oh"] = why
        }
        while (running) {
            try {
                while (true) {
                    val cmd = commands.poll() ?: break
                    cmd()
                }
                val body = get("/api/dashboard")
                if (body == null) {
                    lost("no reply")
                    if (address.failed()) { // moved (bridge mode on a hotspot)? look for it by name
                        showAddress()
                        finder?.search()
                    }
                    sleep(1000)
                    continue
                }
                lastGood = System.currentTimeMillis()
                address.answered()
                DataHub.status["oh"] = "connected"
                parse(JSONObject(body))
                // Flags that make OpenHaldex ignore mode requests, on connect and every 30 s.
                if (System.currentTimeMillis() - lastSettings > 30_000L) {
                    lastSettings = System.currentTimeMillis()
                    get("/api/settings")?.let {
                        val o = JSONObject(it)
                        readSettings(o)
                        OhBackups.check(o) { readWifi() }
                    }
                }
                // Haldex fault codes on connect and every 5 minutes.
                if (System.currentTimeMillis() - lastDtc > 5 * 60_000L) {
                    lastDtc = System.currentTimeMillis()
                    dtcJob(false)
                }
                commands.poll(200, TimeUnit.MILLISECONDS)?.invoke()
            } catch (_: InterruptedException) {
                break
            } catch (e: Exception) {
                lost("error: ${e.javaClass.simpleName}")
                sleep(1000)
            }
        }
    }

    private fun parse(o: JSONObject) {
        fun num(obj: JSONObject, k: String): Double? = if (obj.isNull(k)) null else obj.optDouble(k, Double.NaN)
        DataHub.put("hxMode", num(o, "mode"))
        DataHub.put("hxLock", num(o, "lockActual") ?: num(o, "haldexEngagement"))
        DataHub.put("hxLockTarget", num(o, "lockTarget"))
        if (!o.isNull("tempProtection")) DataHub.put("hxTempProt", if (o.optBoolean("tempProtection")) 1.0 else 0.0)
        DataHub.put("ohRpm", num(o, "rpm"))
        // OpenHaldex 11.x: boost is gauge mbar (clamped at 0), oil/coolant are whole °C from
        // Kombi_2 (null when stale). Used only when the ECU dongle gives nothing (DataHub.FALLBACK).
        num(o, "boost")?.let { DataHub.put("ohBoost", it / 1000.0) }
        DataHub.put("ohOil", num(o, "oilTemp"))
        DataHub.put("ohCoolant", num(o, "coolantTemp"))
        DataHub.put("speed", num(o, "speed"))
        DataHub.put("throttle", num(o, "throttle"))
        o.optJSONObject("uds")?.let { u ->
            DataHub.put("hxVolts", num(u, "terminalVoltage"))
            DataHub.put("hxClutchTemp", num(u, "clutchTemp"))
            DataHub.put("hxModuleTemp", num(u, "moduleTemp"))
            DataHub.put("hxFinTemp", num(u, "coolingFinTemp"))
            DataHub.put("hxClutchCurrent", num(u, "clutchCurrent"))
        }
        DataHub.status["ohDiagTool"] = if (o.optBoolean("diagToolActive")) "1" else "0"
        parseHealth(o)
        // Force-mode triggers (#1049); null while OpenHaldex has no chassis CAN, so they go stale.
        fun flag(k: String, onWhen: Boolean) {
            if (o.has(k) && !o.isNull(k)) DataHub.put(FLAG_KEYS.getValue(k), if (o.optBoolean(k) == onWhen) 1.0 else 0.0)
        }
        flag("tcOn", false)
        if (asrReliable) flag("asrOn", false) // a PQ car's asrOn is always false: see OhConfig.asrFlagReliable
        flag("hazardActive", true)
        // Brake and handbrake for the live car (brake lights): the wired input or the chassis CAN, whichever is on.
        fun anyOn(vararg k: String): Double? = k.filter { o.has(it) && !o.isNull(it) }.takeIf { it.isNotEmpty() }?.let { ks -> if (ks.any { o.optBoolean(it) }) 1.0 else 0.0 }
        anyOn("brakeIn", "brakeFromCAN")?.let { DataHub.put("hxBrake", it) }
        anyOn("handbrakeIn", "handbrakeFromCAN")?.let { DataHub.put("hxHandbrake", it) }
        flag("extButtonActive", true)
        o.optJSONObject("driveMode")?.let { d -> if (!d.isNull("forcing")) DataHub.put("hxDriveForce", d.optDouble("forcing", -1.0)) }
    }

    /**
     * The Haldex's own health and OpenHaldex's view of both buses (#1508): limp mode, faults, the AWD lamp,
     * its temperature, whether it hears the car and the Haldex, and how busy the car's bus is. Missing on
     * older firmware, and null while the Haldex is silent: those keys simply go stale.
     */
    private fun parseHealth(o: JSONObject) {
        fun bool(k: String, key: String) { if (o.has(k) && !o.isNull(k)) DataHub.put(key, if (o.optBoolean(k)) 1.0 else 0.0) }
        bool("limpMode", "hxLimp")
        bool("faultStored", "hxFaultStored")
        bool("awdWarning", "hxAwdLamp")
        bool("tempSensorFault", "hxTempSensorFault")
        bool("chassisCAN", "hxChassisCan")
        bool("haldexCAN", "hxHaldexCan")
        bool("busFailure", "hxBusFail")
        if (o.has("haldexTempC") && !o.isNull("haldexTempC")) DataHub.put("hxTemp", o.optDouble("haldexTempC", Double.NaN))
        // The list the web page turns into its HALDEX WARNING banner; empty when the generation can't say.
        o.optJSONArray("haldexWarnings")?.let { w ->
            val list = (0 until w.length()).map { w.optString(it) }
            DataHub.status["ohWarnings"] = list.joinToString(",")
            if (o.optBoolean("healthSupported", true)) {
                DataHub.put("hxWarnFault", if ("fault" in list) 1.0 else 0.0)
                DataHub.put("hxWarnPlaus", if ("plausibility" in list) 1.0 else 0.0)
            }
        }
        // Frames a second on the car's bus, the number OpenHaldex's CAN sleep compares with its wake threshold.
        if (o.has("lpChassisFrameCount") && !o.isNull("lpChassisFrameCount")) {
            val n = o.optLong("lpChassisFrameCount", -1L)
            val now = System.currentTimeMillis()
            BusRate.next(n, now)?.let { DataHub.put("hxBusFps", it) }
        }
    }

    /** Turns OpenHaldex's running frame count into frames a second, across its resets and our gaps. */
    internal object BusRate {
        private var lastN = -1L
        private var lastAt = 0L
        @Synchronized fun next(n: Long, now: Long): Double? {
            val dn = n - lastN; val dt = now - lastAt
            val ok = lastN >= 0 && n >= 0 && dn >= 0 && dt in 500L..10_000L
            if (lastN < 0 || dt >= 500L || dn < 0 || n < 0) { lastN = n; lastAt = now }
            return if (ok) dn * 1000.0 / dt else null
        }
        @Synchronized fun reset() { lastN = -1L; lastAt = 0L }
    }

    /** With Disable controller on, OpenHaldex ignores every mode request (its own button still works);
     *  in standalone mode it turns Stock into "keep the last mode". The UI explains a tap that didn't take. */
    private fun readSettings(o: JSONObject) {
        DataHub.status["ohDisabled"] = if (o.optBoolean("disableController")) "1" else "0"
        asrReliable = OhConfig.asrFlagReliable(if (o.has("haldexGeneration")) o.optInt("haldexGeneration") else null)
        DataHub.status["ohStandalone"] = if (o.optBoolean("isStandalone")) "1" else "0"
        // Off by default in the firmware; without it there's no Haldex voltage or temperature.
        DataHub.status["ohLiveDiag"] = if (o.optBoolean("liveDiagEnabled")) "1" else "0"
        // CAN sleep (#1508): below the wake threshold, with nobody on its web page, OpenHaldex sleeps; Aggressive
        // also puts its CAN chips in standby, which cuts the Haldex off from the car. Read every 30 s.
        if (o.has("canSleepEnabled")) {
            DataHub.status["ohSleep"] = if (o.optBoolean("canSleepEnabled")) (if (o.optBoolean("canSleepAggressive")) "aggressive" else "on") else "off"
            if (o.has("lpWakeThresholdFps")) DataHub.put("ohWakeThr", o.optDouble("lpWakeThresholdFps", Double.NaN))
            if (o.has("sleepCalAvgFps")) DataHub.put("ohSleepCalFps", o.optDouble("sleepCalAvgFps", Double.NaN))
        }
        // Which triggers force a mode, to what, and which wins: the UI works out the mode in use (#1049).
        DataHub.status["ohForce"] = JSONObject()
            .put("tc", org.json.JSONArray().put(o.optBoolean("tcForceMode")).put(o.optInt("tcForceModeValue", -1)))
            .put("hz", org.json.JSONArray().put(o.optBoolean("hazardForceMode")).put(o.optInt("hazardForceModeValue", -1)))
            .put("ext", org.json.JSONArray().put(o.optBoolean("extButtonForceMode")).put(o.optInt("extBtnForceModeValue", -1)))
            .put("prio", o.optInt("forceModesPriority", 0))
            .toString()
    }

    /** Runs a Haldex DTC read (or clear) job on the controller and waits for the result. */
    private fun dtcJob(clear: Boolean) {
        val ok = if (clear) post("/api/dtc/clear", """{"confirm":"CLEAR"}""") else post("/api/dtc/read", "{}")
        if (ok == null) return
        for (i in 0 until 20) {
            sleep(500)
            val body = get("/api/dtc") ?: continue
            val o = JSONObject(body)
            val state = o.optString("state")
            if (state == "done" || state == "error") {
                DataHub.haldexDtcJson = body
                if (state == "done") DataHub.put("dtcHaldex", (o.optJSONArray("dtcs")?.length() ?: 0).toDouble())
                return
            }
        }
    }

    private fun open(path: String, readMs: Int = READ_MS): HttpURLConnection {
        val h = host
        val url = URL("http://$h$path")
        // The OpenHaldex AP has no internet, so bind to the network that holds its address rather
        // than let requests go out over mobile data. None holds it on this device's own hotspot.
        val c = (OhAddress.networkFor(ctx, h)?.openConnection(url) ?: url.openConnection()) as HttpURLConnection
        c.connectTimeout = CONNECT_MS
        c.readTimeout = readMs
        return c
    }

    private fun get(path: String): String? = try {
        val c = open(path)
        try { if (c.responseCode == 200) c.inputStream.bufferedReader().readText() else null } finally { c.disconnect() }
    } catch (_: Exception) { null }

    /** OpenHaldex never answers POST /api/mode (it applies the body), so don't wait long for it. */
    private fun post(path: String, json: String, readMs: Int = READ_MS): String? = try {
        val c = open(path, readMs)
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(json.toByteArray()) }
        try { c.inputStream.bufferedReader().readText() } catch (_: Exception) { "" } finally { c.disconnect() }
    } catch (_: Exception) { null }

    private fun sleep(ms: Long) { try { Thread.sleep(ms) } catch (_: InterruptedException) { running = false } }

    private companion object {
        const val LAST_FOUND = "ohLastFound"
        /** The C6 shares one radio between Wi-Fi and BLE; about 1 in 40 replies takes 2-5 s (#1061). */
        const val CONNECT_MS = 1500
        const val READ_MS = 4000
        const val MODE_READ_MS = 1000
        const val LOST_MS = 8000L
        /** OpenHaldex values stay on screen this long, so a stalled reply doesn't blank them. */
        const val HOLD_MS = 10_000L
        val KEYS = listOf("hxMode", "hxLock", "hxLockTarget", "hxTempProt", "ohRpm", "ohBoost", "ohOil", "ohCoolant",
            "speed", "throttle", "hxVolts", "hxClutchTemp", "hxModuleTemp", "hxFinTemp", "hxClutchCurrent",
            "hxTcOff", "hxAsrOff", "hxHazard", "hxExtBtn", "hxDriveForce", "dtcHaldex", "hxBrake", "hxHandbrake",
            "hxLimp", "hxFaultStored", "hxAwdLamp", "hxTempSensorFault", "hxChassisCan", "hxHaldexCan", "hxBusFail", "hxTemp",
            "hxWarnFault", "hxWarnPlaus", "hxBusFps")
        /** /api/dashboard flag -> hub key, each 1 when the override is on. */
        val FLAG_KEYS = mapOf("tcOn" to "hxTcOff", "asrOn" to "hxAsrOff", "hazardActive" to "hxHazard", "extButtonActive" to "hxExtBtn")
    }
}
