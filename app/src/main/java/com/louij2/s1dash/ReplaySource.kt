package com.louij2.s1dash

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONObject

/**
 * The replay demo (#1301): a real log, from a CSV picked on this unit or from s1-logs, played back at its
 * own timing on every screen, alert and Android Auto tile, as if it were coming in from the car.
 *
 * - Its readings sit on top of the live ones ([DataHub.putReplay]) and never mix into them: the logger,
 *   trips, the tracker, texts, the clutch model, battery alerts and the flash checks only see real data.
 * - It stops by itself as soon as real data comes in from the ECU or OpenHaldex, or the car moves (> 3 km/h
 *   from the ECU, OpenHaldex or GPS), and doesn't start then. A REPLAY badge shows on every screen while it runs.
 * - Play / pause, 0.5x to 4x, seek, loop. The s1-logs download goes over the default network (Tailscale),
 *   never bound to the OpenHaldex Wi-Fi, through [LogSync.get] with this unit's paired token.
 */
object Replay {
    private const val TICK_MS = 50L
    private const val MAX_BYTES = 32L * 1024 * 1024   // about 3 h of an S1 Dash log; more won't fit a head unit's memory

    @Volatile private var log: ReplayLog? = null
    @Volatile private var clock: ReplayClock? = null
    @Volatile private var thread: Thread? = null
    @Volatile private var from = ""
    /** Why it stopped by itself (or didn't start), shown on the replay bar. */
    @Volatile var why = ""
        private set

    val running: Boolean get() = thread != null

    // ---------- loading ----------

    /** Loads a parsed log and starts it. "" when it plays, else why not (it stays loaded). */
    @Synchronized
    fun load(l: ReplayLog, source: String): String {
        close()
        // The made-up demo and a replay don't mix: "Replay a log" is the demo mode while a log plays.
        if (DataHub.setting("demo") != "2") DataHub.setSetting("demo", "2")
        log = l
        clock = ReplayClock(l.durationMs)
        from = source
        ConnLog.add("Replay: ${l.name} (${l.format}, ${l.rows} rows, ${l.durationMs / 1000} s)")
        return play()
    }

    /** A CSV picked with Android's document picker. "" or why not. */
    fun fromUri(ctx: Context, uri: Uri): String = try {
        var name = "picked log"
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getString(0)?.let { name = it }
                if (!c.isNull(1) && c.getLong(1) > MAX_BYTES) throw LogReplay.NotALog("That file is too big to replay")
            }
        }
        val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw LogReplay.NotALog("Can't read that file")
        load(LogReplay.parse(text, name), "file")
    } catch (e: LogReplay.NotALog) { e.message ?: "Not a log" } catch (e: Exception) { "Can't read that file: " + (e.message ?: e.javaClass.simpleName) }

    /** A log handed over as text (the built-in sample). "" or why not. */
    fun fromText(text: String, name: String): String =
        try { load(LogReplay.parse(text, name), "sample") } catch (e: LogReplay.NotALog) { e.message ?: "Not a log" }

    /** A log from the paired s1-logs server. Blocking: call it off the UI thread. "" or why not. */
    fun fromServer(ctx: Context, id: Int, name: String): String {
        if (!LogSync.configured(ctx)) return "Pair with s1-logs first: Settings › Logs & upload"
        val r = LogSync.get(ctx, "/logs/$id/csv") ?: return "Can't reach s1-logs (internet, Tailscale?)"
        return when (r.first) {
            200 -> try { load(LogReplay.parse(r.second, name.ifBlank { "log $id" }), "s1-logs") } catch (e: LogReplay.NotALog) { e.message ?: "Not a log" }
            401 -> "s1-logs refused this unit's token: pair again"
            404, 410 -> "That log isn't on s1-logs any more"
            else -> "s1-logs said ${r.first}"
        }
    }

    /** The newest logs on s1-logs, as {"logs": [...]} or {"error": "..."}. Blocking. */
    fun serverList(ctx: Context): String {
        fun err(m: String) = JSONObject().put("error", m).toString()
        if (!LogSync.configured(ctx)) return err("Pair with s1-logs first: Settings › Logs & upload")
        val r = LogSync.get(ctx, "/api/logs?limit=50") ?: return err("Can't reach s1-logs (internet, Tailscale?)")
        return when (r.first) {
            200 -> try { JSONObject(r.second).toString() } catch (_: Exception) { err("Odd reply from s1-logs") }
            401 -> err("s1-logs refused this unit's token: pair again")
            404 -> err("s1-logs needs version 0.4.3 to list logs")
            else -> err("s1-logs said ${r.first}")
        }
    }

    // ---------- playing ----------

    private fun blockedNow(starting: Boolean): String? = ReplayGuard.blocked(DataHub.liveEngineData(), DataHub.liveKmh(),
        starting && (DataHub.Logger.active || DataHub.AutoLogger.recording))

    /** Starts or carries on. "" or why it can't. */
    @Synchronized
    fun play(): String {
        val l = log ?: return "Pick a log first"
        val c = clock ?: return "Pick a log first"
        blockedNow(true)?.let { why = "Not started: $it"; return why }
        if (!c.loop && c.posMs >= l.durationMs) c.seek(0.0)
        c.playing = true
        why = ""
        if (thread == null) {
            DataHub.replayPeak = 0.0
            thread = Thread({ run(l, c) }, "replay").also { it.start() }
        }
        return ""
    }

    fun pause() { clock?.playing = false }
    fun speed(x: Double) { clock?.speed = x }
    fun seek(ms: Double) { clock?.seek(ms) }
    fun loop(on: Boolean) { clock?.loop = on }

    /** Stops feeding readings; the log stays loaded, so Play starts it again. */
    @Synchronized
    fun stop(reason: String = "") {
        val t = thread
        thread = null
        t?.interrupt()
        if (t != null && t !== Thread.currentThread()) try { t.join(300) } catch (_: InterruptedException) {}
        DataHub.clearReplay()
        clock?.playing = false
        if (t != null && reason.isNotEmpty()) { why = "Stopped: $reason"; ConnLog.add("Replay stopped: $reason") }
    }

    /** Stops and forgets the log. */
    @Synchronized
    fun close() {
        stop()
        log = null
        clock = null
        why = ""
    }

    private fun run(l: ReplayLog, c: ReplayClock) {
        val me = Thread.currentThread()
        var last = System.currentTimeMillis()
        try {
            while (thread === me) {
                blockedNow(false)?.let { reason -> if (thread === me) stop(reason); return }
                val now = System.currentTimeMillis()
                c.advance(now - last)
                last = now
                for ((k, v) in l.at(c.posMs.toLong())) DataHub.putReplay(k, v)
                if (thread === me) DataHub.replaying = true
                Thread.sleep(TICK_MS)
            }
        } catch (_: InterruptedException) {}
    }

    // ---------- state for the UI ----------

    /** For the snapshot: what the replay bar shows. Null when there's no replay to show. */
    fun brief(): JSONObject? {
        val l = log
        val c = clock
        if (l == null || c == null) {
            return if (DataHub.setting("demo") == "2" || why.isNotEmpty()) JSONObject().put("state", "none").put("why", why) else null
        }
        return JSONObject()
            .put("state", if (thread == null) "stopped" else if (c.playing) "playing" else "paused")
            .put("name", l.name).put("format", l.format).put("from", from)
            .put("pos", c.posMs.toLong()).put("dur", l.durationMs)
            .put("speed", c.speed).put("loop", c.loop).put("why", why)
    }

    fun stateJson(): String = (brief() ?: JSONObject().put("state", "none")).toString()
}
