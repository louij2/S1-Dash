package com.louij2.s1dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackerTest {
    private fun fix(t: Long, north: Double, acc: Double = 5.0) =
        Geo.Fix(t, 51.0 + Math.toDegrees(north / 6_371_000.0), -1.0, 20.0, 0.0, acc)

    /** Runs [secs] seconds; returns every row. */
    private fun run(p: TrackPlan, from: Long, secs: Int, engine: Boolean, online: Boolean = true, at: (Long) -> Geo.Fix?): List<TrackPlan.Row> =
        (0 until secs).flatMap { i -> val t = from + i * 1000L; p.tick(t, engine, at(t), online) }

    private fun events(rows: List<TrackPlan.Row>) = rows.mapNotNull { it.event }

    @Test fun drivingSendsAPointEvery5sThenIgnitionOffAndParked() {
        val p = TrackPlan()
        val drive = run(p, 0, 60, true) { fix(it, it / 50.0) }
        assertEquals(listOf("ignition_on"), events(drive))
        assertEquals(12, drive.count { it.event == null })
        assertTrue(drive.filter { it.event == null }.all { it.ignition == true && it.kmh == 72.0 })
        val stop = run(p, 60_000, 20, false) { null }
        assertEquals(listOf("ignition_off", "parked"), events(stop))
        assertFalse(p.saved().running)
        assertTrue(stop.last().lat != null)
    }

    @Test fun powerCutSendsParkedLateAtTheNextStart() {
        val first = TrackPlan()
        run(first, 0, 30, true) { fix(it, 0.0) }
        val saved = first.saved()                      // the Tbox lost power with the engine running
        assertTrue(saved.running)
        val next = TrackPlan(saved)
        val rows = next.tick(3_600_000, false, null, true)
        assertEquals("parked", rows.single().event)
        assertEquals(saved.spot!!.t, rows.single().t)  // stamped with the last fix, not now
        assertEquals(true, rows.single().extra["late"])
    }

    @Test fun movedWhileOffIsFlaggedOnlyBeyondTheRadius() {
        val left = TrackPlan.Spot(0, 51.0, -1.0, 5.0)
        val near = TrackPlan(TrackPlan.Saved(left, false))
        assertFalse("moved_while_off" in events(run(near, 1_000_000, 10, true) { fix(it, 100.0) }))
        val far = TrackPlan(TrackPlan.Saved(left, false))
        val rows = run(far, 1_000_000, 10, true) { fix(it, 400.0) }
        val m = rows.single { it.event == "moved_while_off" }
        assertEquals(400.0, (m.extra["metres"] as Long).toDouble(), 2.0)
        // a poor fix widens the radius: 2 x 120 m accuracy = 240 m, so 200 m is not "moved"
        val fuzzy = TrackPlan(TrackPlan.Saved(left.copy(acc = 120.0), false))
        assertFalse("moved_while_off" in events(run(fuzzy, 1_000_000, 10, true) { fix(it, 200.0) }))
    }

    @Test fun gpsLostAloneThenJammingWhenTheInternetGoesToo() {
        val p = TrackPlan()
        run(p, 0, 10, true) { fix(it, 0.0) }
        val lost = run(p, 10_000, 40, true, online = true) { null }
        assertEquals(listOf("gps_lost"), events(lost))
        val jam = run(p, 50_000, 40, true, online = false) { null }
        assertEquals(listOf("jamming_suspected"), events(jam))
        assertTrue(jam.single().lat != null)          // where it was last seen
        assertEquals(listOf<String>(), events(run(p, 90_000, 60, true, online = false) { null }))  // once per episode
    }

    @Test fun heartbeatOnlyWhileStillPoweredWithTheEngineOff() {
        val p = TrackPlan()
        run(p, 0, 10, true) { fix(it, 0.0) }
        val parked = run(p, 10_000, 11 * 60, false) { fix(it, 0.0) }
        val beats = parked.filter { it.event == "heartbeat" }
        assertEquals(2, beats.size)
        assertEquals(1, beats.first().extra["n"])
        assertEquals(false, beats.first().ignition)
    }

    @Test fun noFixNoPositionRows() {
        val p = TrackPlan()
        val rows = run(p, 0, 20, true) { null }
        assertEquals(listOf("ignition_on"), events(rows))
        assertNull(rows.single().lat)
    }

    @Test fun rowsAndStateRoundTripAsJson() {
        val r = TrackPlan.Row(1_765_000_000_000, 51.5, -0.1, 4.26, 72.04, 90.4, true, "moved_while_off", mapOf("metres" to 400L))
        val o = TrackSender.rowJson(r)
        assertEquals("gps", o.getString("source"))
        assertEquals(4.3, o.getDouble("accuracy_m"), 1e-9)
        assertEquals(400, o.getJSONObject("extra").getInt("metres"))
        assertFalse(TrackSender.rowJson(r.copy(lat = null, lon = null, event = "moved")).has("lat"))
        val s = TrackPlan.Saved(TrackPlan.Spot(5, 51.5, -0.1, null), true)
        assertEquals(s, TrackSender.savedFrom(TrackSender.savedJson(s)))
        assertNull(TrackSender.savedFrom("garbage"))
    }
}
