package com.louij2.s1dash

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface

/**
 * Chrono's sources and timers. GPS comes from this device or from a phone running S1 Dash as a
 * sensor (see [SensorLink]); g-force from this device's accelerometer or that phone's. The lap
 * and performance timers run on whichever GPS is best, with the ECU speed as a last resort for
 * the performance timers.
 */
object ChronoHub {
    val laps = LapTimer()
    val perf = PerfTimer()
    @Volatile private var lastFix: Geo.Fix? = null
    @Volatile private var prevFix: Geo.Fix? = null
    @Volatile private var localFixAt = 0L
    @Volatile private var gpsSrc = ""
    @Volatile private var gpsAcc: Double? = null
    private val fixTimes = ArrayDeque<Long>()
    private var speedThread: Thread? = null
    @Volatile private var running = false

    fun start() {
        restoreGate()
        running = true
        // Performance timers with no GPS: the ECU's speed, 10 times a second.
        speedThread = Thread({
            while (running) {
                val now = System.currentTimeMillis()
                if (now - (lastFix?.t ?: 0L) > 2000) {
                    val kmh = DataHub.get("ecuSpeed") ?: DataHub.get("speed")
                    if (kmh != null) synchronized(this) { perf.feed(now, kmh / 3.6).forEach { logResult(it, if (DataHub.replaying) "replayed log" else "ECU speed") } }
                }
                try { Thread.sleep(100) } catch (_: InterruptedException) { break }
            }
        }, "chrono-speed").apply { start() }
    }

    fun stop() { running = false; speedThread?.interrupt() }

    /** A GPS fix from this device ([local]) or a phone. In "auto" this device wins while it has a fix. */
    @Synchronized
    fun gpsFix(f: Geo.Fix, src: String, local: Boolean) {
        val pref = DataHub.setting("gpsSource")
        if (pref == "device" && !local) return
        if (pref == "phone" && local) return
        if (!local && pref == "auto" && f.t - localFixAt < 3000) return
        if (local) localFixAt = f.t
        prevFix = lastFix
        lastFix = f
        gpsSrc = src
        gpsAcc = f.acc
        fixTimes.addLast(f.t); while (fixTimes.size > 11) fixTimes.removeFirst()
        DataHub.put("gpsSpeed", f.speed * 3.6)
        laps.feed(f)?.let { ConnLog.add("Chrono: lap ${it.n} ${fmt(it.ms)}") }
        perf.feed(f.t, f.speed).forEach { logResult(it, "GPS") }
    }

    private fun logResult(r: PerfTimer.Result, how: String) = ConnLog.add("Chrono: ${r.name} ${fmt(r.ms)} ${r.extra} ($how)".trim())

    @Synchronized
    fun command(cmd: String): String = when (cmd) {
        "line" -> {
            val f = lastFix
            if (f == null || System.currentTimeMillis() - f.t > 3000) "No GPS fix: the line needs one"
            else if (laps.setGate(f, prevFix)) { saveGate(); "Line set here" } else "Drive a few metres first, so the line knows the direction"
        }
        "lap" -> { laps.manualLap(System.currentTimeMillis()); "" }
        "reset" -> { laps.reset(); "" }
        "clearLine" -> { laps.reset(); DataHub.prefs.edit().remove("chronoGate").apply(); restoreGate(true); "" }
        "clearRuns" -> { perf.results.clear(); "" }
        else -> ""
    }

    private fun saveGate() {
        val g = laps.gate ?: return
        DataHub.prefs.edit().putString("chronoGate", JSONObject().put("lat", g.origin.lat).put("lon", g.origin.lon).put("h", g.heading).toString()).apply()
    }

    private fun restoreGate(clear: Boolean = false) {
        if (clear) { laps.clearGate(); return }
        if (laps.gate != null) return
        val s = DataHub.prefs.getString("chronoGate", null) ?: return
        try {
            val o = JSONObject(s)
            laps.restoreGate(Gate(Geo.Fix(0, o.getDouble("lat"), o.getDouble("lon"), 0.0), o.getDouble("h")))
        } catch (_: Exception) {}
    }

    @Synchronized
    fun stateJson(): String {
        val now = System.currentTimeMillis()
        val f = lastFix
        val fresh = f != null && now - f.t < 3000
        val hz = if (fixTimes.size > 2) (fixTimes.size - 1) * 1000.0 / (fixTimes.last() - fixTimes.first()).coerceAtLeast(1) else 0.0
        val lapArr = JSONArray()
        laps.laps.takeLast(8).reversed().forEach { lapArr.put(JSONObject().put("n", it.n).put("ms", it.ms).put("manual", it.manual)) }
        val res = JSONArray()
        perf.results.takeLast(10).reversed().forEach { res.put(JSONObject().put("name", it.name).put("ms", it.ms).put("extra", it.extra).put("at", it.at)) }
        return JSONObject()
            .put("gps", JSONObject().put("ok", fresh).put("src", gpsSrc).put("acc", gpsAcc ?: JSONObject.NULL).put("hz", hz)
                .put("status", DataHub.status["gps"] ?: ""))
            .put("lap", JSONObject().put("line", laps.gate != null).put("running", laps.lapStart != null)
                .put("elapsed", laps.lapStart?.let { now - it } ?: JSONObject.NULL)
                .put("last", laps.laps.lastOrNull()?.ms ?: JSONObject.NULL).put("best", laps.best?.ms ?: JSONObject.NULL)
                .put("delta", laps.delta() ?: JSONObject.NULL).put("laps", lapArr))
            .put("perf", JSONObject().put("armed", perf.armed).put("running", perf.running).put("results", res))
            .put("link", DataHub.status["link"] ?: "")
            .toString()
    }

    fun fmt(ms: Long): String {
        val s = ms / 1000.0
        return if (s >= 60) "%d:%06.3f".format((s / 60).toInt(), s % 60) else "%.2f s".format(s)
    }

    fun lastFix(): Geo.Fix? = lastFix
}

/** This device's GPS, as fast as it gives fixes. */
@SuppressLint("MissingPermission")
class GpsSource(private val ctx: Context, private val forLink: Boolean = false) : LocationListener {
    private val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    @Volatile var last: Geo.Fix? = null
        private set

    fun start() {
        if (ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) { DataHub.status["gps"] = "no location permission"; return }
        if (!lm.allProviders.contains(LocationManager.GPS_PROVIDER)) { DataHub.status["gps"] = "this device has no GPS"; return }
        DataHub.status["gps"] = "searching"
        try { lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, this, Looper.getMainLooper()) } catch (_: Exception) { DataHub.status["gps"] = "GPS unavailable" }
    }

    fun stop() = try { lm.removeUpdates(this) } catch (_: Exception) {}

    override fun onLocationChanged(l: Location) {
        // Our own clock, not the GPS time stamp: the timers compare it with now.
        val f = Geo.Fix(System.currentTimeMillis(), l.latitude, l.longitude, if (l.hasSpeed()) l.speed.toDouble() else 0.0,
            if (l.hasBearing() && l.hasSpeed() && l.speed > 1) l.bearing.toDouble() else null, if (l.hasAccuracy()) l.accuracy.toDouble() else null)
        last = f
        DataHub.status["gps"] = "fix ±%.0f m".format(f.acc ?: 0.0)
        if (!forLink) ChronoHub.gpsFix(f, "this device", true)
    }

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) { DataHub.status["gps"] = "location is off" }
}

/**
 * A phone as the dash's sensor, over the car's Wi-Fi (CarPlay or hotspot): the phone broadcasts
 * its g-force and GPS on UDP [PORT] about 20 times a second; the dash listens. Broadcast needs no
 * addresses set up, and both ends are usually on the same Wi-Fi in the car.
 */
object SensorLink {
    const val PORT = 47811
    @Volatile private var running = false
    private var thread: Thread? = null
    private var lock: WifiManager.MulticastLock? = null
    private var gps: GpsSource? = null
    private var g: GSensor? = null
    @Volatile private var lastG = 0L
    val me by lazy { DataHub.prefs.getString("linkId", null) ?: java.util.UUID.randomUUID().toString().take(8).also { DataHub.prefs.edit().putString("linkId", it).apply() } }

    /** The dash: listen for a phone. */
    fun listen(ctx: Context) {
        stop()
        running = true
        lock = (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).createMulticastLock("s1dash-link").apply { setReferenceCounted(false); acquire() }
        thread = Thread({
            try {
                DatagramSocket(null).use { s ->
                    s.reuseAddress = true
                    s.broadcast = true
                    s.soTimeout = 1000
                    s.bind(InetSocketAddress(PORT))
                    val buf = ByteArray(1024)
                    while (running) {
                        val p = DatagramPacket(buf, buf.size)
                        try { s.receive(p) } catch (_: java.net.SocketTimeoutException) {
                            if (System.currentTimeMillis() - lastG > 3000 && DataHub.status["link"]?.startsWith("phone") == true) DataHub.status["link"] = "phone quiet"
                            continue
                        }
                        received(String(p.data, 0, p.length))
                    }
                }
            } catch (e: Exception) { DataHub.status["link"] = "can't listen: ${e.javaClass.simpleName}" }
        }, "sensor-link").apply { start() }
    }

    private fun received(s: String) {
        val o = try { JSONObject(s) } catch (_: Exception) { return }
        if (o.optString("id") == me || o.optInt("v") != 1) return
        val now = System.currentTimeMillis()
        val name = o.optString("src", "phone").take(24)
        // The head unit's tyres (#982); a packet with only those isn't a phone.
        val tpms = o.optJSONObject("tpms")
        if (tpms != null) {
            TpmsHub.fromLink(tpms, o.optString("tpmsSt").take(80), name)
            if (!o.has("gLat") && !o.has("lat")) return
        }
        DataHub.status["link"] = "phone: $name"
        val gPref = DataHub.setting("gSource")
        if (o.has("gLat") && (gPref == "phone" || (gPref == "auto" && DataHub.status["g"] != "ok"))) {
            DataHub.put("gLat", o.getDouble("gLat")); DataHub.put("gLon", o.getDouble("gLon"))
            DataHub.status["gFrom"] = name
            lastG = now
        }
        if (o.has("lat") && o.optLong("ft") > 0) {
            // the phone's fix age, so a fix isn't stamped later than it was taken
            val age = (o.optLong("t") - o.optLong("ft")).coerceIn(0, 2000)
            val f = Geo.Fix(now - age, o.getDouble("lat"), o.getDouble("lon"), o.optDouble("spd", 0.0),
                if (o.isNull("brg") || !o.has("brg")) null else o.getDouble("brg"), if (o.has("acc")) o.getDouble("acc") else null)
            ChronoHub.gpsFix(f, name, false)
        }
    }

    /** The phone: send this device's g-force and GPS to whichever dash is listening. */
    fun send(ctx: Context) {
        stop()
        running = true
        g = GSensor(ctx).also { it.start() }
        gps = GpsSource(ctx, forLink = true).also { it.start() }
        lock = (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).createMulticastLock("s1dash-link").apply { setReferenceCounted(false); acquire() }
        val name = (Build.MANUFACTURER + " " + Build.MODEL).trim()
        thread = Thread({
            try {
                DatagramSocket().use { s ->
                    s.broadcast = true
                    var sent = 0L
                    var lastFixT = 0L
                    while (running) {
                        val o = JSONObject().put("v", 1).put("id", me).put("src", name).put("t", System.currentTimeMillis())
                        DataHub.get("gLat")?.let { o.put("gLat", it).put("gLon", DataHub.get("gLon") ?: 0.0) }
                        gps?.last?.let { f ->
                            if (f.t != lastFixT) { // a fix only once, so the dash doesn't count it twice
                                lastFixT = f.t
                                o.put("lat", f.lat).put("lon", f.lon).put("spd", f.speed).put("ft", f.t)
                                f.bearing?.let { o.put("brg", it) }; f.acc?.let { o.put("acc", it) }
                            }
                        }
                        val bytes = o.toString().toByteArray()
                        for (a in broadcasts()) try { s.send(DatagramPacket(bytes, bytes.size, a, PORT)) } catch (_: Exception) {}
                        sent++
                        if (sent % 20 == 0L) DataHub.status["link"] = "sending to the dash (g ${if (o.has("gLat")) "ok" else "--"}, GPS ${DataHub.status["gps"] ?: "--"})"
                        Thread.sleep(50)
                    }
                }
            } catch (_: InterruptedException) {
            } catch (e: Exception) { DataHub.status["link"] = "can't send: ${e.javaClass.simpleName}" }
        }, "sensor-link-send").apply { start() }
    }

    /** 255.255.255.255 plus each up interface's own broadcast address (hotspots often drop the first). */
    fun broadcasts(): List<InetAddress> {
        val out = arrayListOf(InetAddress.getByName("255.255.255.255"))
        try {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                if (!ni.isUp || ni.isLoopback) continue
                for (ia in ni.interfaceAddresses) ia.broadcast?.let { out += it }
            }
        } catch (_: Exception) {}
        return out.distinct()
    }

    fun stop() {
        running = false
        thread?.interrupt(); thread = null
        g?.stop(); g = null
        gps?.stop(); gps = null
        try { lock?.release() } catch (_: Exception) {}
        lock = null
    }
}
