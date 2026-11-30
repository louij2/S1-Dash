package com.louij2.s1dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryTest {
    private fun rec(v: Double) = Bm6.Record(v, 80, 15, 0)

    @Test fun mergeTimesRecordsBackFromTheRead() {
        val m = Battery.merge(emptyList(), listOf(rec(12.5), null, rec(12.6)), readAt = 10_000)
        assertEquals(listOf(9_760L, 10_000L), m.map { it.at })
        assertEquals(listOf(12.6, 12.5), m.map { it.volts })
    }

    @Test fun mergeReplacesTheOverlapAndKeepsOlder() {
        val first = Battery.merge(emptyList(), List(5) { rec(12.0 + it / 10.0) }, readAt = 1_000_000)
        val second = Battery.merge(first, List(3) { rec(14.0) }, readAt = 1_000_240) // 2 new + overlap
        assertEquals(listOf(12.4, 12.3, 12.2, 12.1, 14.0, 14.0, 14.0), second.map { it.volts }) // only the 12.0 record at the read time overlaps
        assertEquals(second.map { it.at }.sorted(), second.map { it.at })
        assertEquals(second.size, second.map { it.at }.toSet().size)
    }

    @Test fun oldSamplesAreDropped() {
        val old = listOf(Battery.Sample(0, 12.0, 50, 10, 0))
        assertEquals(1, Battery.merge(old, listOf(rec(12.5)), readAt = 40L * 86400).size)
    }

    @Test fun readOnlyWhatsNew() {
        assertEquals(Bm6.HISTORY_PAGE, Battery.recordsToRead(null, 0))
        assertEquals(30, Battery.recordsToRead(1000, 1060))
        assertEquals(725, Battery.recordsToRead(0, 86_400))
        assertEquals(Bm6.HISTORY_PAGE, Battery.recordsToRead(0, 40L * 86400))
    }

    /** Drive, park 10 h (12.7 falling to 12.45), drive again. */
    private fun day(): List<Battery.Sample> {
        val out = ArrayList<Battery.Sample>()
        var t = 0L
        repeat(30) { out += Battery.Sample(t, 14.2, 100, 20, 0); t += 120 }
        repeat(300) { out += Battery.Sample(t, 12.7 - it * 0.25 / 300, 90, 10, 0); t += 120 }
        repeat(30) { out += Battery.Sample(t, 14.3, 100, 20, 0); t += 120 }
        return out
    }

    @Test fun morningRestingVoltage() {
        val r = Battery.lastRest(day())!!
        assertEquals(12.45, r.volts, 0.01)
        assertEquals(10.0, r.hours, 0.1)
        assertTrue(!r.ongoing)
    }

    @Test fun shortStopsArentAPark() {
        val s = day().toMutableList()
        // a 20-min stop after the drive doesn't replace the night
        var t = s.last().at + 120
        repeat(10) { s += Battery.Sample(t, 12.6, 90, 10, 0); t += 120 }
        assertEquals(12.45, Battery.lastRest(s)!!.volts, 0.01)
    }

    @Test fun parkedNowIsOngoing() {
        val s = day().dropLast(30)
        assertTrue(Battery.lastRest(s)!!.ongoing)
        assertNull(Battery.lastRest(day().take(30)))
    }

    @Test fun thinKeepsTheDip() {
        val v = List(1000) { if (it == 517) 9.1 else 12.0 }
        val t = Battery.thin(v, 100)
        assertEquals(100, t.size)
        assertEquals(9.1, t.min(), 0.0)
    }

    // ---------------- alerts ----------------
    private var clock = 0L
    private val w = Battery.Watch { clock }
    private fun run(seconds: Int, bm: Double?, ecu: Double? = null, hx: Double? = null, rpm: Double? = 900.0): Battery.Alert? {
        var a: Battery.Alert? = null
        repeat(seconds) { a = w.update(bm, ecu, hx, rpm); clock += 1000 }
        return a
    }

    @Test fun overVoltageAfterFiveSeconds() {
        assertNull(run(3, 15.3))
        assertEquals("high", run(3, 15.3)!!.code)
    }

    @Test fun overVoltageTheEcuDisputesIsASensorCheck() {
        assertEquals("high-check", run(6, 15.4, ecu = 14.1)!!.code)
    }

    @Test fun overVoltageTheEcuAgreesWith() {
        assertEquals("high", run(6, 15.4, ecu = 15.2)!!.code)
    }

    @Test fun ecuAloneStillCatchesOverVoltage() {
        assertEquals("high", run(6, null, ecu = 15.6)!!.code)
    }

    @Test fun lowOnlyWithTheEngineOff() {
        assertNull(run(40, 11.6, rpm = 900.0).let { if (it?.code == "low") it else null })
        assertEquals("low", run(40, 11.6, rpm = 0.0)!!.code)
    }

    @Test fun notChargingWhileRunning() {
        assertNull(run(30, 12.6))
        assertEquals("sag", run(40, 12.6)!!.code)
    }

    @Test fun normalIsQuietAndAlertsClearAfterAWhile() {
        assertNull(run(60, 14.1))
        assertNotNull(run(6, 15.2))
        assertNotNull(run(5, 14.1))   // held
        assertNull(run(10, 14.1))     // gone
    }

    @Test fun weakCrank() {
        assertEquals("crank", Battery.crankAlert(9.3)!!.code)
        assertNull(Battery.crankAlert(10.8))
    }
}
