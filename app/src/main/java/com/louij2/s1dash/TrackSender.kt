package com.louij2.s1dash

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * "Track the car" (#1263, Settings › Logs & upload, off unless switched on): sends [TrackPlan]'s rows
 * to the paired s1-logs server's /api/positions, with the same device token as the log uploads.
 *
 * Rows are queued in a file first (they survive the power cut at ignition off) and sent in batches
 * every [SEND_MS], or straight away after an event, only when the default network really reaches the
 * internet or is a VPN (Tailscale): never over the OpenHaldex Wi-Fi. Positions go only to that server.
 */
object TrackSender {
    private const val SEND_MS = 30_000L
    private const val BATCH = 500
    private const val MAX_QUEUE = 20_000          // ~28 h of driving at one point every 5 s
    private const val P_SAVED = "trackSaved"
    private const val P_MSG = "trackMsg"
    private const val P_LAST = "trackLast"

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "track-send").apply { isDaemon = true } }
    private val lock = Any()
    private var plan: TrackPlan? = null
    @Volatile private var lastSend = 0L
    @Volatile private var sending = false

    private val ctx: Context get() = DataHub.appContext
    private fun file() = File(ctx.filesDir, "track-queue.jsonl")
    fun enabled() = DataHub.setting("trackCar") == "1"

    // ---------- rows <-> JSON (pure, unit-tested) ----------

    fun rowJson(r: TrackPlan.Row): JSONObject = JSONObject().apply {
        put("ts", r.t); put("source", "gps")
        r.lat?.let { put("lat", it) }; r.lon?.let { put("lon", it) }
        r.acc?.let { put("accuracy_m", Math.round(it * 10) / 10.0) }
        r.kmh?.let { put("speed_kmh", Math.round(it * 10) / 10.0) }
        r.heading?.let { put("heading", Math.round(it).toDouble()) }
        r.volts?.let { put("volts", Math.round(it * 100) / 100.0) }
        r.ignition?.let { put("ignition", it) }
        r.event?.let { put("event", it) }
        if (r.extra.isNotEmpty()) put("extra", JSONObject(r.extra))
    }

    fun savedJson(s: TrackPlan.Saved): String = JSONObject().put("running", s.running).put("spot", s.spot?.let {
        JSONObject().put("t", it.t).put("lat", it.lat).put("lon", it.lon).put("acc", it.acc ?: JSONObject.NULL) } ?: JSONObject.NULL).toString()

    fun savedFrom(s: String?): TrackPlan.Saved? = try {
        s?.let { JSONObject(it) }?.let { o ->
            TrackPlan.Saved(o.optJSONObject("spot")?.let { p ->
                TrackPlan.Spot(p.getLong("t"), p.getDouble("lat"), p.getDouble("lon"), if (p.isNull("acc")) null else p.getDouble("acc")) }, o.optBoolean("running"))
        }
    } catch (_: Exception) { null }

    // ---------- called once a second from the trips thread ----------

    fun tick(now: Long, engine: Boolean, fix: Geo.Fix?) {
        if (!enabled()) { plan = null; return }
        val p = plan ?: TrackPlan(savedFrom(DataHub.prefs.getString(P_SAVED, null))).also { plan = it }
        // "online" = mobile data or Wi-Fi with real internet underneath: Tailscale stays up as a network
        // after the mobile data dies, so the VPN alone doesn't count here (it would hide jamming).
        val volts = DataHub.liveGet("bmVolts")
        val rows = p.tick(now, engine, fix, LogSync.underlyingOnline(ctx)).map { if (now - it.t < 3000) it.copy(volts = volts) else it }
        if (rows.isNotEmpty()) {
            append(rows)
            DataHub.prefs.edit().putString(P_SAVED, savedJson(p.saved())).apply()
            remember(rows.filter { it.event != null && it.event != "heartbeat" })
            rows.firstOrNull { it.event == "heartbeat" && it.extra["n"] == 1 }?.let { ConnLog.add("Tracker: still powered 5 min after the engine stopped") }
            rows.firstOrNull { it.event == "moved_while_off" }?.let { ConnLog.add("Tracker: the car moved ${it.extra["metres"]} m while it was off") }
        }
        if (now - lastSend >= SEND_MS || rows.any { it.event != null }) { lastSend = now; io.execute { send() } }
    }

    /** Rows in the queue file, kept in memory (read once) so the Settings status doesn't re-read the file. */
    @Volatile private var count = -1

    private fun countLocked(): Int {
        if (count < 0) count = if (file().exists()) file().readLines().count { it.isNotBlank() } else 0
        return count
    }

    private fun append(rows: List<TrackPlan.Row>) = synchronized(lock) {
        val f = file()
        val before = countLocked()      // before the append, or a first read counts the new rows twice
        // A row cut short (app killed mid-write) must not glue itself to the next one.
        // Only the last byte: the queue can hold thousands of rows after a long time offline, and this runs every 5 s.
        val lead = if (f.exists() && f.length() > 0 &&
            java.io.RandomAccessFile(f, "r").use { it.seek(f.length() - 1); it.read() } != '\n'.code) "\n" else ""
        f.appendText(lead + rows.joinToString("") { rowJson(it).toString() + "\n" })
        count = before + rows.size
        if (count > MAX_QUEUE) {     // way over: keep the newest
            val keep = f.readLines().filter { it.isNotBlank() }.takeLast(MAX_QUEUE)
            f.writeText(keep.joinToString("") { it + "\n" })
            count = keep.size
        }
    }

    private fun queued(): List<String> = synchronized(lock) { if (file().exists()) file().readLines().filter { it.isNotBlank() } else emptyList() }

    private fun dropFirst(n: Int) = synchronized(lock) {
        val rest = queued().drop(n)
        file().writeText(rest.joinToString("") { it + "\n" })
        count = rest.size
    }

    /** One event row at the last known spot (e.g. an SMS answered), if tracking is on. */
    fun note(event: String, extra: Map<String, Any>) {
        if (!enabled()) return
        val s = savedFrom(DataHub.prefs.getString(P_SAVED, null))?.spot
        append(listOf(TrackPlan.Row(System.currentTimeMillis(), s?.lat, s?.lon, s?.acc, ignition = null, event = event, extra = extra)))
        io.execute { send() }
    }

    /** Sends the queue in batches. On the tracker's own thread; never blocks the trips loop. */
    fun send() {
        if (sending || !LogSync.configured(ctx) || !LogSync.internet(ctx)) return
        sending = true
        try {
            while (true) {
                val batch = queued().take(BATCH)
                if (batch.isEmpty()) { say("all sent"); return }
                // One unreadable row (half-written when the app was killed) used to stop the whole queue for good.
                val rows = batch.mapNotNull { try { JSONObject(it) } catch (_: Exception) { null } }
                if (rows.size < batch.size) ConnLog.add("Tracker: skipped ${batch.size - rows.size} unreadable queued rows")
                if (rows.isEmpty()) { dropFirst(batch.size); continue }
                val body = JSONObject().put("positions", JSONArray(rows)).toString().toByteArray()
                val r = LogSync.post(ctx, "/api/positions", body, "application/json") ?: run { say("server unreachable, will retry"); return }
                when (r.first) {
                    200, 201 -> { dropFirst(batch.size); DataHub.prefs.edit().putLong(P_LAST, System.currentTimeMillis()).apply()
                        val bad = try { JSONObject(r.second).optJSONArray("rejected")?.length() ?: 0 } catch (_: Exception) { 0 }
                        if (bad > 0) ConnLog.add("Tracker: the server refused $bad of ${batch.size} rows") }
                    400, 413 -> { dropFirst(batch.size); say("server said ${r.first}: batch dropped") }
                    401 -> { say("the server refused the token: pair again"); return }
                    else -> { say("server said ${r.first}, will retry"); return }
                }
            }
        } catch (e: Exception) { say("send failed: " + (e.message ?: e.javaClass.simpleName))
        } finally { sending = false }
    }

    private fun say(msg: String) { DataHub.prefs.edit().putString(P_MSG, msg).apply() }

    // ---------- for the Trips & tracker screen ----------

    private const val P_EVENTS = "trackEvents"
    private const val P_OTHERS = "trackOthers"
    @Volatile private var othersAt = 0L

    /** The last 20 events this unit raised (ignition, parked, moved, GPS lost, jamming, texts), newest first. */
    private fun remember(rows: List<TrackPlan.Row>) {
        if (rows.isEmpty()) return
        val old = try { JSONArray(DataHub.prefs.getString(P_EVENTS, "[]")) } catch (_: Exception) { JSONArray() }
        val all = rows.reversed().map { JSONObject().put("t", it.t).put("e", it.event).put("x", JSONObject(it.extra)) } +
            (0 until old.length()).map { old.getJSONObject(it) }
        DataHub.prefs.edit().putString(P_EVENTS, JSONArray(all.take(20)).toString()).apply()
    }

    /** The other trackers (T1000, Find My, ...) from the server's /api/positions/latest; at most once a minute. */
    fun refreshOthers() {
        if (System.currentTimeMillis() - othersAt < 60_000 || !LogSync.configured(ctx)) return
        othersAt = System.currentTimeMillis()
        io.execute {
            val r = LogSync.get(ctx, "/api/positions/latest") ?: return@execute
            if (r.first == 200) try {
                val me = DataHub.prefs.getString("logDeviceName", "") ?: ""
                val a = JSONArray(r.second)
                val keep = (0 until a.length()).map { a.getJSONObject(it) }
                    .filter { val d = it.optString("device"); d != me && !d.startsWith("ha:") && it.optString("source") != "gps" }
                DataHub.prefs.edit().putString(P_OTHERS, JSONObject().put("at", System.currentTimeMillis()).put("list", JSONArray(keep)).toString()).apply()
            } catch (_: Exception) {}
        }
    }

    fun screenJson(): String {
        val o = JSONObject(stateJson())
        o.put("events", try { JSONArray(DataHub.prefs.getString(P_EVENTS, "[]")) } catch (_: Exception) { JSONArray() })
        o.put("others", try { JSONObject(DataHub.prefs.getString(P_OTHERS, null) ?: "{}") } catch (_: Exception) { JSONObject() })
        o.put("paired", LogSync.configured(ctx))
        o.put("sms", SmsReceiver.logJson())
        return o.toString()
    }

    /** For Settings: on/off, rows waiting, last sent, last message. */
    fun stateJson(): String = JSONObject().put("on", enabled()).put("waiting", synchronized(lock) { countLocked() })
        .put("last", DataHub.prefs.getLong(P_LAST, 0)).put("msg", DataHub.prefs.getString(P_MSG, "") ?: "").toString()
}
