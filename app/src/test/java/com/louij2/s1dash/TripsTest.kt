package com.louij2.s1dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos

class TripsTest {
    private fun fix(t: Long, north: Double) = Geo.Fix(t, 51.0 + Math.toDegrees(north / 6_371_000.0), -1.0, 20.0)

    @Test fun tripStartsAfterTheEngineRunsAndEndsAfterAMinuteStopped() {
        var saved: TripRecorder.Open? = null
        val r = TripRecorder { saved = it }
        var t = 0L
        repeat(5) { assertNull(r.tick(t, true, null, 0.0)); t += 1000 }
        // drive north at 20 m/s for 100 s
        for (i in 0..100) { assertNull(r.tick(t, true, fix(t, i * 20.0), 72.0)); t += 1000 }
        assertNotNull(saved)
        // a 30 s stop at lights isn't the end
        repeat(30) { assertNull(r.tick(t, false, null, 0.0)); t += 1000 }
        repeat(10) { assertNull(r.tick(t, true, fix(t, 2000.0), 0.0)); t += 1000 }
        var trip: TripRecorder.Trip? = null
        repeat(70) { trip = trip ?: r.tick(t, false, null, 0.0); t += 1000 }
        assertNotNull(trip)
        assertEquals(2000.0, trip!!.metres, 30.0)
        assertEquals(72.0, trip!!.maxKmh, 0.1)
        assertEquals(2000.0 / 6_371_000.0, Math.toRadians(trip!!.parked!!.lat - 51.0), 1e-6)
        assertNull(saved) // closed: nothing left open
    }

    @Test fun shortEngineRunsArentTrips() {
        val r = TripRecorder()
        var t = 0L
        repeat(5) { r.tick(t, true, null, 0.0); t += 1000 }
        repeat(120) { assertNull(r.tick(t, false, null, 0.0)); t += 1000 }
    }

    @Test fun aPowerCutLeavesTheTripToCloseNextTime() {
        var saved: TripRecorder.Open? = null
        val r = TripRecorder { saved = it }
        var t = 0L
        for (i in 0..60) { r.tick(t, true, fix(t, i * 10.0), 36.0); t += 1000 }
        // head unit dies with the ignition: no stop seen
        val next = TripRecorder()
        val trip = next.resume(saved)!!
        assertTrue(trip.metres > 400)
        assertNotNull(trip.parked)
    }

    @Test fun gpsJumpsDontAddDistance() {
        val r = TripRecorder()
        var t = 0L
        repeat(12) { r.tick(t, true, fix(t, 0.0), 0.0); t += 1000 }
        r.tick(t, true, fix(t, 5000.0), 0.0); t += 1000 // glitch
        var trip: TripRecorder.Trip? = null
        repeat(70) { trip = trip ?: r.tick(t, false, null, 0.0); t += 1000 }
        assertEquals(0.0, trip!!.metres, 1.0)
    }

    // ---------------- battery history and verdicts ----------------
    @Test fun bucketsSplitHistoryByTime() {
        val s = (0 until 100).map { Battery.Sample(it * 120L, 12.0 + (it % 10) / 10.0, 80, 15, if (it == 50) 2 else 0) }
        val b = Battery.buckets(s, 0, 12_000, 4)
        assertEquals(4, b.size)
        assertEquals(12.0, b[0].min!!, 0.001)
        assertEquals(12.9, b[0].max!!, 0.001)
        assertEquals(1, b.sumOf { it.starts })
        assertNull(Battery.buckets(emptyList(), 0, 100, 2)[0].avg)
    }

    @Test fun verdicts() {
        assertEquals("good", Battery.crankVerdict(10.8))
        assertEquals("fair", Battery.crankVerdict(10.0))
        assertEquals("weak", Battery.crankVerdict(9.2))
        assertEquals("good", Battery.chargeVerdict(Battery.ChargeTest(14.2, 13.9, 14.3)).first)
        assertEquals("high", Battery.chargeVerdict(Battery.ChargeTest(15.1, 14.9, 15.2)).first)
        assertEquals("weak", Battery.chargeVerdict(Battery.ChargeTest(14.0, 12.8, 13.8)).first)
        assertEquals("low", Battery.chargeVerdict(Battery.ChargeTest(13.6, 13.2, 13.3)).first)
    }
}
