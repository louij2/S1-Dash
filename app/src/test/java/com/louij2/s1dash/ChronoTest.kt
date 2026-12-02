package com.louij2.s1dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class ChronoTest {
    private val lat0 = 51.0
    private val lon0 = -1.0
    /** A fix [east], [north] metres from the origin. */
    private fun at(t: Long, east: Double, north: Double, speed: Double = 30.0, bearing: Double? = null) =
        Geo.Fix(t, lat0 + Math.toDegrees(north / 6_371_000.0), lon0 + Math.toDegrees(east / (6_371_000.0 * cos(Math.toRadians(lat0)))), speed, bearing)

    @Test fun distanceAndBearing() {
        assertEquals(100.0, Geo.dist(at(0, 0.0, 0.0), at(0, 0.0, 100.0)), 0.1)
        assertEquals(90.0, Geo.bearing(at(0, 0.0, 0.0), at(0, 50.0, 0.0)), 0.5)
    }

    @Test fun gateCrossingIsInterpolated() {
        val g = Gate(at(0, 0.0, 0.0), 0.0) // line across a northbound track
        val t = g.crossing(at(1000, 0.0, -10.0), at(2000, 0.0, 30.0))!!
        assertEquals(1250, t) // 10 m of 40 m
        assertNull(g.crossing(at(1000, 0.0, 30.0), at(2000, 0.0, -10.0))) // wrong way
        assertNull(g.crossing(at(1000, 50.0, -10.0), at(2000, 50.0, 30.0))) // beside the line, not on it
    }

    /** Laps round a 500 m circle at 25 m/s (about 20 s), one fix a second, ending [endFrac] of a lap past the line. */
    private fun circuit(timer: LapTimer, laps: Int, endFrac: Double = 0.0, lapSlower: (Int) -> Double = { 0.0 }) {
        val r = 80.0
        var t = 0L
        timer.setGate(at(0, 0.0, 0.0, 25.0, 90.0)) // the line at the bottom of the circle, heading east
        val line = -Math.PI / 2
        var angle = line - 0.8 // a few fixes before the line, so the first crossing has a fix either side
        val end = line + (laps + endFrac) * 2 * Math.PI
        while (angle < end) {
            val lap = ((angle - line) / (2 * Math.PI)).toInt().coerceAtLeast(0)
            angle += 25.0 / r / (1 + lapSlower(lap)); t += 1000
            timer.feed(at(t, r * cos(angle), r + r * sin(angle), 25.0))
        }
    }

    @Test fun lapsFromGps() {
        val lt = LapTimer()
        circuit(lt, 3, endFrac = 0.2)
        assertTrue("laps ${lt.laps}", lt.laps.size >= 3)
        val expected = 2 * Math.PI * 80 / 25 * 1000
        lt.laps.forEach { assertEquals(expected, it.ms.toDouble(), 600.0) }
    }

    @Test fun bestLapAndDelta() {
        val lt = LapTimer()
        circuit(lt, 3, endFrac = 0.5) { if (it == 1) 0.0 else 0.1 } // lap 2 is the quick one; stop half way round a slow lap
        val best = lt.best!!
        assertTrue(lt.laps.all { it.ms >= best.ms })
        val d = lt.delta()
        assertNotNull(d)
        assertTrue("slower lap shows behind: $d", d!! > 500) // 10 % slower over half a 20 s lap: about +1 s
    }

    @Test fun noLineNoLaps() {
        val lt = LapTimer()
        for (i in 0..300) lt.feed(at(i * 1000L, 0.0, i * 25.0))
        assertTrue(lt.laps.isEmpty())
    }

    @Test fun lineNeedsADirection() {
        val lt = LapTimer()
        assertTrue(!lt.setGate(at(0, 0.0, 0.0, 0.0, null), null))
        assertTrue(lt.setGate(at(1000, 0.0, 10.0, 10.0, null), at(0, 0.0, 0.0)))
    }

    @Test fun manualLapsWithoutGps() {
        val lt = LapTimer()
        assertNull(lt.manualLap(1000))
        assertEquals(61_000, lt.manualLap(62_000)!!.ms)
        assertEquals(59_500, lt.manualLap(121_500)!!.ms)
        assertEquals(59_500, lt.best!!.ms)
    }

    // ---------------- performance runs ----------------
    /** Constant acceleration [a] m/s² from a standstill, sampled every [dtMs]. */
    private fun run(p: PerfTimer, a: Double, dtMs: Long = 100, seconds: Double = 30.0): List<PerfTimer.Result> {
        val out = ArrayList<PerfTimer.Result>()
        var t = 0L
        repeat(20) { out += p.feed(t, 0.0); t += dtMs } // stand still to arm
        val t0 = t
        while (t - t0 < seconds * 1000) { val s = (t - t0) / 1000.0; out += p.feed(t, a * s); t += dtMs }
        return out
    }

    @Test fun zeroToHundred() {
        val r = run(PerfTimer(), 27.78 / 5.0) // 100 km/h in 5.0 s
        val z = r.first { it.name == "0-100 km/h" }
        assertEquals(5000.0, z.ms.toDouble(), 120.0)
        assertEquals(4830.0, r.first { it.name == "0-60 mph" }.ms.toDouble(), 120.0)
    }

    @Test fun quarterMileTimeAndTrapSpeed() {
        val a = 5.0
        val r = run(PerfTimer(), a)
        val q = r.first { it.name == "1/4 mile" }
        val expected = Math.sqrt(2 * 402.336 / a) * 1000
        assertEquals(expected, q.ms.toDouble(), 150.0)
        assertEquals("%.0f km/h".format(a * expected / 1000 * 3.6), q.extra)
    }

    @Test fun slowGpsStillTimesWell() {
        val r = run(PerfTimer(), 27.78 / 6.0, dtMs = 1000) // 1 Hz
        assertEquals(6000.0, r.first { it.name == "0-100 km/h" }.ms.toDouble(), 600.0)
    }

    @Test fun rollingStartIsNotAStandingRun() {
        val p = PerfTimer()
        var t = 0L
        val out = ArrayList<PerfTimer.Result>()
        for (i in 0..200) { out += p.feed(t, 10.0 + i * 0.3); t += 100 } // already moving
        assertTrue(out.none { it.name == "0-100 km/h" })
        assertNotNull(out.firstOrNull { it.name == "100-200 km/h" } ?: "no 100-200 yet is fine at this pace")
    }

    @Test fun hundredToTwoHundred() {
        val p = PerfTimer()
        var t = 0L
        val out = ArrayList<PerfTimer.Result>()
        for (i in 0..400) { out += p.feed(t, (90 + i * 0.5) / 3.6); t += 100 } // 5 km/h per second
        assertEquals(20000.0, out.first { it.name == "100-200 km/h" }.ms.toDouble(), 150.0)
    }

    @Test fun brakingDistance() {
        val p = PerfTimer()
        var t = 0L
        val out = ArrayList<PerfTimer.Result>()
        repeat(20) { out += p.feed(t, 110 / 3.6); t += 100 }
        val v0 = 110 / 3.6
        val dec = 10.0 // m/s²
        val t0 = t
        while (true) { val s = (t - t0) / 1000.0; val v = maxOf(0.0, v0 - dec * s); out += p.feed(t, v); t += 50; if (v == 0.0) { out += p.feed(t, 0.0); break } }
        val b = out.first { it.name == "100-0 km/h" }
        val expected = (100 / 3.6) * (100 / 3.6) / (2 * dec) // 38.6 m
        assertEquals(expected, b.extra.removeSuffix(" m").toDouble(), 1.0)
    }
}
