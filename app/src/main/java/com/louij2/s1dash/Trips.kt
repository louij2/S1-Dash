package com.louij2.s1dash

import kotlin.math.max

/**
 * Trips and where the car was left (the BM6 app's "vehicle finder", done privately: positions
 * stay on this device, or go to your own Home Assistant). A trip starts once the engine has run
 * for a while and ends when it stops; the head unit usually loses power with the ignition, so the
 * open trip and the last position are saved as it goes and closed on the next start. Free of Android.
 */
class TripRecorder(private val save: (Open?) -> Unit = {}) {
    data class Point(val t: Long, val lat: Double, val lon: Double)
    data class Trip(val start: Long, val end: Long, val metres: Double, val maxKmh: Double, val points: List<Point>, val parked: Point?)
    data class Open(val start: Long, val last: Long, val metres: Double, val maxKmh: Double, val points: List<Point>, val lastPos: Point?)

    private var open: Open? = null
    private var runningSince: Long? = null
    private var stoppedSince: Long? = null
    private var lastFix: Geo.Fix? = null
    private var early = 0.0 // metres driven before the run counted as a trip

    private fun step(fix: Geo.Fix?, now: Long): Double {
        if (fix == null || now - fix.t >= 3000) return 0.0
        val p = lastFix
        lastFix = fix
        if (p == null || fix.t <= p.t) return 0.0
        val d = Geo.dist(p, fix)
        return if (d < 200) d else 0.0 // a jump of more than 200 m between fixes is a GPS glitch, not driving
    }

    /** A trip left open by a power cut (ignition off): close it from what was saved. */
    fun resume(saved: Open?): Trip? = saved?.let { close(it) }

    /**
     * Called about once a second: [running] = engine running (rpm, or the battery charging),
     * [fix] = the newest GPS fix if any. Returns a trip when one has just ended.
     */
    fun tick(now: Long, running: Boolean, fix: Geo.Fix?, kmh: Double?): Trip? {
        if (running) {
            stoppedSince = null
            if (runningSince == null) { runningSince = now; early = 0.0 }
            if (open == null && now - runningSince!! >= START_MS) open = Open(runningSince!!, now, early, 0.0, emptyList(), null)
        } else {
            runningSince = null
            if (open != null && stoppedSince == null) stoppedSince = now
        }
        val d = step(fix, now)
        val o = open ?: run { if (runningSince != null) early += d; return null }
        val metres = o.metres + d
        var pts = o.points
        var lastPos = o.lastPos
        if (fix != null && now - fix.t < 3000) {
            lastPos = Point(fix.t, fix.lat, fix.lon)
            if (pts.isEmpty() || fix.t - pts.last().t >= POINT_MS) pts = (pts + lastPos).takeLast(MAX_POINTS)
        }
        val v = max(o.maxKmh, kmh ?: fix?.let { it.speed * 3.6 } ?: 0.0)
        val updated = Open(o.start, now, metres, v, pts, lastPos)
        open = updated
        if (stoppedSince != null && now - stoppedSince!! >= END_MS) { open = null; stoppedSince = null; save(null); return close(updated) }
        if (now - o.last >= SAVE_MS || lastPos != o.lastPos) save(updated)
        return null
    }

    private fun close(o: Open) = Trip(o.start, o.last, o.metres, o.maxKmh, o.points, o.lastPos)

    companion object {
        const val START_MS = 10_000L     // engine running this long before it's a trip
        const val END_MS = 60_000L       // stopped this long and it's over (a junction isn't the end)
        const val POINT_MS = 5_000L      // a track point every 5 s
        const val SAVE_MS = 10_000L
        const val MAX_POINTS = 2000
    }
}
