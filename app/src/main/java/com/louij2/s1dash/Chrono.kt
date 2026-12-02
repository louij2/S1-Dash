package com.louij2.s1dash

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Chrono: lap timer and performance timers, from GPS fixes (head unit or a phone). Free of
 * Android so it can be tested. Crossing times are interpolated between fixes, so a 1 Hz GPS
 * still times laps to a tenth or two; 5-10 Hz is better.
 */
object Geo {
    /** [t] epoch ms, [speed] m/s, [bearing] degrees from north (null if unknown), [acc] metres. */
    data class Fix(val t: Long, val lat: Double, val lon: Double, val speed: Double, val bearing: Double? = null, val acc: Double? = null)

    private const val R = 6_371_000.0

    /** Metres east and north of [o]: flat-earth, plenty for a track a few km across. */
    fun en(o: Fix, p: Fix): Pair<Double, Double> {
        val x = Math.toRadians(p.lon - o.lon) * cos(Math.toRadians((o.lat + p.lat) / 2)) * R
        val y = Math.toRadians(p.lat - o.lat) * R
        return x to y
    }

    fun dist(a: Fix, b: Fix): Double = en(a, b).let { sqrt(it.first * it.first + it.second * it.second) }

    /** Direction of travel from a to b, degrees from north. */
    fun bearing(a: Fix, b: Fix): Double = en(a, b).let { (Math.toDegrees(atan2(it.first, it.second)) + 360) % 360 }
}

/** A start/finish line: across the track at [origin], for traffic going [heading]. */
class Gate(val origin: Geo.Fix, val heading: Double, val halfWidth: Double = 20.0) {
    private val dx = sin(Math.toRadians(heading))
    private val dy = cos(Math.toRadians(heading))

    private fun along(p: Geo.Fix) = Geo.en(origin, p).let { it.first * dx + it.second * dy }
    private fun across(p: Geo.Fix) = Geo.en(origin, p).let { -it.first * dy + it.second * dx }

    /** When the car crossed the line between [a] and [b] in the gate's direction, or null. */
    fun crossing(a: Geo.Fix, b: Geo.Fix): Long? {
        val s0 = along(a)
        val s1 = along(b)
        if (!(s0 < 0 && s1 >= 0)) return null
        val f = -s0 / (s1 - s0)
        val side = across(a) + (across(b) - across(a)) * f
        if (abs(side) > halfWidth) return null
        return a.t + ((b.t - a.t) * f).toLong()
    }
}

class LapTimer {
    data class Lap(val n: Int, val ms: Long, val manual: Boolean)

    var gate: Gate? = null
        private set
    val laps = ArrayList<Lap>()
    /** When the lap now running began; null = waiting for the first crossing. */
    var lapStart: Long? = null
        private set
    private var last: Geo.Fix? = null
    // distance into the lap -> elapsed ms, for this lap and the best one: the live delta
    private val trace = ArrayList<Pair<Double, Long>>()
    private var bestTrace: List<Pair<Double, Long>> = emptyList()
    private var lapDist = 0.0

    val best: Lap? get() = laps.filter { !it.manual }.minByOrNull { it.ms } ?: laps.minByOrNull { it.ms }

    /** Puts the line where the car is, across its direction of travel (from the GPS or the last movement). */
    fun setGate(here: Geo.Fix, previous: Geo.Fix? = last): Boolean {
        val h = here.bearing ?: previous?.takeIf { Geo.dist(it, here) > 3 }?.let { Geo.bearing(it, here) } ?: return false
        gate = Gate(here, h)
        reset()
        return true
    }

    fun restoreGate(g: Gate) { gate = g; reset() }
    fun clearGate() { gate = null; reset() }

    fun reset() {
        laps.clear(); lapStart = null; trace.clear(); bestTrace = emptyList(); lapDist = 0.0
    }

    /** A stopwatch lap by hand (tap or wheel button): works with no GPS at all. */
    fun manualLap(now: Long): Lap? {
        val s = lapStart
        lapStart = now
        trace.clear(); lapDist = 0.0
        if (s == null) return null
        return Lap(laps.size + 1, now - s, true).also { laps += it }
    }

    /** Feeds a GPS fix; returns a lap when one finished. */
    fun feed(f: Geo.Fix): Lap? {
        val p = last
        last = f
        if (p == null || f.t <= p.t) return null
        if (lapStart != null) { lapDist += Geo.dist(p, f); trace += lapDist to (f.t - lapStart!!) }
        val g = gate ?: return null
        val t = g.crossing(p, f) ?: return null
        val s = lapStart
        lapStart = t
        val done = if (s != null && t - s > MIN_LAP_MS) Lap(laps.size + 1, t - s, false) else null
        if (done != null) {
            laps += done
            if (best == done) bestTrace = ArrayList(trace)
        }
        trace.clear(); lapDist = 0.0
        return done
    }

    /** Ahead (-) or behind (+) the best lap at the same distance into the lap, ms; null without one. */
    fun delta(): Long? {
        val s = lapStart ?: return null
        val cur = trace.lastOrNull() ?: return null
        if (bestTrace.size < 2) return null
        val i = bestTrace.indexOfFirst { it.first >= cur.first }
        if (i <= 0) return null
        val (d0, t0) = bestTrace[i - 1]
        val (d1, t1) = bestTrace[i]
        val bestAt = t0 + (t1 - t0) * ((cur.first - d0) / (d1 - d0).coerceAtLeast(0.01))
        return cur.second - bestAt.toLong()
    }

    companion object { const val MIN_LAP_MS = 15_000L }
}

/**
 * Standing and rolling performance runs: 0-100 / 0-60 mph, 100-200 km/h, 1/8 and 1/4 mile
 * (time and trap speed), and braking 100-0 (distance). A standing run arms after a second at a
 * standstill and starts on the first movement; times are interpolated between samples.
 */
class PerfTimer {
    data class Result(val name: String, val ms: Long, val extra: String = "", val at: Long = 0)

    val results = ArrayList<Result>()
    var armed = false
        private set
    var running = false
        private set
    private var stillSince: Long? = null
    private var start = 0L
    private var dist = 0.0
    private var prev: Pair<Long, Double>? = null   // t, m/s
    private var rolling100: Long? = null
    private var brakeFrom: Pair<Long, Double>? = null // t, dist at 100 km/h going down
    private var brakeDist = 0.0
    private val got = HashSet<String>()

    /** [speed] in m/s at [t] epoch ms. Returns a new result, if this sample finished one. */
    fun feed(t: Long, speed: Double): List<Result> {
        val out = ArrayList<Result>()
        val p = prev
        prev = t to speed
        if (p == null || t <= p.first) return out
        val (t0, v0) = p
        val kmh0 = v0 * 3.6
        val kmh1 = speed * 3.6
        fun at(target: Double): Long = t0 + ((t - t0) * ((target - kmh0) / (kmh1 - kmh0))).toLong()
        val step = (v0 + speed) / 2 * (t - t0) / 1000.0

        // standing start
        if (kmh1 < STILL_KMH) {
            if (stillSince == null) stillSince = t
            if (t - stillSince!! >= ARM_MS) { armed = true; running = false; got.clear(); dist = 0.0 }
        } else stillSince = null
        if (armed && !running && kmh0 < STILL_KMH && kmh1 >= STILL_KMH) {
            running = true; armed = false; start = at(STILL_KMH); dist = 0.0
        }
        if (running) {
            val d0 = dist
            dist += step
            fun cross(name: String, target: Double) {
                if (name !in got && kmh0 < target && kmh1 >= target) { got += name; out += Result(name, at(target) - start, at = t) }
            }
            cross("0-60 mph", 96.5604)
            cross("0-100 km/h", 100.0)
            cross("0-200 km/h", 200.0)
            for ((name, m) in listOf("1/8 mile" to 201.168, "1/4 mile" to 402.336)) {
                if (name !in got && d0 < m && dist >= m) {
                    val f = (m - d0) / (dist - d0)
                    got += name
                    out += Result(name, t0 + ((t - t0) * f).toLong() - start, "%.0f km/h".format(kmh0 + (kmh1 - kmh0) * f), t)
                }
            }
            if (t - start > MAX_RUN_MS || kmh1 < STILL_KMH) running = false
        }

        // rolling 100-200
        if (kmh0 < 100 && kmh1 >= 100) rolling100 = at(100.0)
        rolling100?.let { r -> if (kmh0 < 200 && kmh1 >= 200) { out += Result("100-200 km/h", at(200.0) - r, at = t); rolling100 = null } }
        if (kmh1 < 95) rolling100 = null

        // braking 100-0: distance from passing 100 going down to a stop
        if (kmh0 >= 100 && kmh1 < 100) { brakeFrom = at(100.0) to 0.0; brakeDist = step * ((100 - kmh1) / (kmh0 - kmh1).coerceAtLeast(0.01)) }
        else brakeFrom?.let {
            brakeDist += step
            if (kmh1 > 100) brakeFrom = null
            else if (kmh1 < STILL_KMH) { out += Result("100-0 km/h", t - it.first, "%.1f m".format(brakeDist), t); brakeFrom = null }
            else if (t - it.first > 15_000) brakeFrom = null // a slow-down, not a stop
        }

        results += out
        while (results.size > 30) results.removeAt(0)
        return out
    }

    companion object {
        const val STILL_KMH = 1.0
        const val ARM_MS = 1000L
        const val MAX_RUN_MS = 60_000L
    }
}
