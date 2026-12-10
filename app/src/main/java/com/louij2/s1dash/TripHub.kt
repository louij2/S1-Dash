package com.louij2.s1dash

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Trips and where the car was left, from the engine state and the same GPS as Chrono (this
 * device, or a phone sending to the dash). Kept on this device; the parked spot can also go to
 * your own Home Assistant (a webhook URL in Settings). The BM6 app does this with the phone's GPS
 * and sends it to its maker; this never does.
 */
object TripHub {
    @Volatile private var running = false
    private var thread: Thread? = null
    private val ctx: Context get() = DataHub.appContext
    private fun file() = File(ctx.filesDir, "trips.json")

    fun start() {
        if (running) return
        running = true
        val rec = TripRecorder { o -> saveOpen(o) }
        loadOpen()?.let { rec.resume(it)?.let(::finished) }
        thread = Thread({
            while (running) {
                try {
                    // Real readings only: a replayed log (#1301) never starts a trip or tells the tracker the engine runs.
                    val rpm = DataHub.liveGet("rpm") ?: DataHub.liveGet("ohRpm")
                    val bm = DataHub.liveGet("bmVolts")
                    val engine = (rpm != null && rpm > 400) || DataHub.liveGet("bmCharging") == 1.0 || (rpm == null && bm != null && bm > 13.3)
                    val kmh = DataHub.liveGet("gpsSpeed") ?: DataHub.liveGet("ecuSpeed") ?: DataHub.liveGet("speed")
                    val now = System.currentTimeMillis()
                    rec.tick(now, engine, ChronoHub.lastFix(), kmh)?.let(::finished)
                    TrackSender.tick(now, engine, ChronoHub.lastFix())
                    Thread.sleep(1000)
                } catch (_: InterruptedException) { break } catch (_: Exception) {}
            }
        }, "trips").apply { start() }
    }

    fun stop() { running = false; thread?.interrupt() }

    private fun saveOpen(o: TripRecorder.Open?) {
        val e = DataHub.prefs.edit()
        if (o == null) e.remove("tripOpen") else e.putString("tripOpen", JSONObject().put("start", o.start).put("last", o.last)
            .put("m", o.metres).put("v", o.maxKmh).put("pts", pts(o.points.takeLast(300)))
            .put("pos", o.lastPos?.let { JSONArray().put(it.t).put(it.lat).put(it.lon) } ?: JSONObject.NULL).toString())
        e.apply()
    }

    private fun loadOpen(): TripRecorder.Open? = try {
        DataHub.prefs.getString("tripOpen", null)?.let { s ->
            val o = JSONObject(s)
            val p = o.optJSONArray("pos")
            TripRecorder.Open(o.getLong("start"), o.getLong("last"), o.getDouble("m"), o.getDouble("v"), points(o.getJSONArray("pts")),
                p?.let { TripRecorder.Point(it.getLong(0), it.getDouble(1), it.getDouble(2)) })
        }
    } catch (_: Exception) { null }

    private fun pts(l: List<TripRecorder.Point>) = JSONArray().also { a -> l.forEach { a.put(JSONArray().put(it.t).put(it.lat).put(it.lon)) } }
    private fun points(a: JSONArray) = (0 until a.length()).map { a.getJSONArray(it).let { p -> TripRecorder.Point(p.getLong(0), p.getDouble(1), p.getDouble(2)) } }

    @Synchronized
    private fun finished(t: TripRecorder.Trip) {
        if (t.end - t.start < TripRecorder.START_MS) return
        val all = load()
        all.put(JSONObject().put("start", t.start).put("end", t.end).put("km", t.metres / 1000).put("maxKmh", t.maxKmh)
            .put("pts", pts(thin(t.points, 300)))
            .put("parked", t.parked?.let { JSONArray().put(it.t).put(it.lat).put(it.lon) } ?: JSONObject.NULL))
        val keep = JSONArray((0 until all.length()).map { all.getJSONObject(it) }.takeLast(50))
        file().writeText(keep.toString())
        DataHub.prefs.edit().remove("tripOpen").apply()
        t.parked?.let { DataHub.prefs.edit().putString("parked", JSONArray().put(it.t).put(it.lat).put(it.lon).toString()).apply(); sendParked() }
        ConnLog.add("Trip: %.1f km, %d min".format(t.metres / 1000, (t.end - t.start) / 60000))
    }

    private fun thin(l: List<TripRecorder.Point>, n: Int) = if (l.size <= n) l else l.filterIndexed { i, _ -> i % ((l.size + n - 1) / n) == 0 } + l.last()

    private fun load(): JSONArray = try { JSONArray(file().readText()) } catch (_: Exception) { JSONArray() }

    /** For the Trips screen: where the car is, then the trips, newest first. */
    fun json(): String {
        val trips = load()
        val list = JSONArray((0 until trips.length()).map { trips.getJSONObject(it) }.reversed())
        val parked = DataHub.prefs.getString("parked", null)?.let { JSONArray(it) }
        val open = try { DataHub.prefs.getString("tripOpen", null)?.let { JSONObject(it).optJSONArray("pts") } } catch (_: Exception) { null }
        return JSONObject().put("parked", parked ?: JSONObject.NULL).put("trips", list)
            .put("moving", open != null).put("openPts", open ?: JSONArray()).toString()
    }

    /** POSTs the parked spot to the Home Assistant webhook, if one is set. */
    fun sendParked() {
        val url = DataHub.setting("parkWebhook").trim()
        val p = DataHub.prefs.getString("parked", null) ?: return
        if (url.isEmpty()) return
        Thread({
            try {
                val a = JSONArray(p)
                val body = JSONObject().put("latitude", a.getDouble(1)).put("longitude", a.getDouble(2)).put("parked_at", a.getLong(0) / 1000)
                    .put("source", "S1 Dash").toString()
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 5000; c.readTimeout = 5000; c.requestMethod = "POST"; c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray()) }
                val code = c.responseCode
                c.disconnect()
                ConnLog.add("Parked spot sent to Home Assistant (HTTP $code)")
            } catch (e: Exception) { ConnLog.add("Parked spot not sent: ${e.javaClass.simpleName}") }
        }, "park-send").start()
    }
}
