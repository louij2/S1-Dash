package com.louij2.s1dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FaultScanTest {
    private fun b(vararg x: Int) = ByteArray(x.size) { x[it].toByte() }

    @Test fun parsesDtcList() {
        // 59 02 mask, then P3019-00 stored (status 0x08) and U0155-00 active+confirmed (0x09)
        val d = FaultScan.parseDtcs(b(0x59, 0x02, 0x2D, 0x30, 0x19, 0x00, 0x08, 0xC1, 0x55, 0x00, 0x09))!!
        assertEquals(listOf("P3019-00", "U0155-00"), d.map { it.code })
        assertFalse(d[0].active); assertTrue(d[0].confirmed)
        assertTrue(d[1].active)
        assertEquals(0, FaultScan.parseDtcs(b(0x59, 0x02, 0x2D))!!.size)
        assertNull(FaultScan.parseDtcs(b(0x7F, 0x19, 0x31)))
        assertNull(FaultScan.parseDtcs(null))
    }

    @Test fun parsesCount() {
        assertEquals(3, FaultScan.parseCount(b(0x59, 0x01, 0x2D, 0x01, 0x00, 0x03)))
        assertNull(FaultScan.parseCount(b(0x7F, 0x19, 0x11)))
    }

    @Test fun replyIds() {
        assertEquals(0x7E8, FaultScan.replyId(0x7E0))
        assertEquals(0x77D, FaultScan.replyId(0x713))
        assertEquals(0x77F, FaultScan.replyId(0x715))
    }

    @Test fun matchesSystemNames() {
        val all = FaultScan.MODULES.map { it.addr }
        assertEquals("03", FaultScan.matchName("ESP9.0i", all))
        assertEquals("15", FaultScan.matchName("Airbag10.41", all))
        assertEquals("22", FaultScan.matchName("Haldex4Motion", all))
        assertEquals("17", FaultScan.matchName("KOMBI_MEDIUM", all))
        assertNull(FaultScan.matchName("ESP9.0i", all - "03"))     // already claimed
        assertNull(FaultScan.matchName("TSG FA", all))             // a door: not reachable, never matched
    }

    @Test fun saysWhyClearWasRefused() {
        assertTrue(FaultScan.whyNotStopped(12.0, 1500.0)!!.contains("moving (12 km/h)"))
        assertTrue(FaultScan.whyNotStopped(0.0, 3000.0)!!.contains("3000 rpm"))
        assertTrue(FaultScan.whyNotStopped(null, null)!!.contains("isn't getting the revs or the speed"))
        assertTrue(FaultScan.moving(5.0, null)); assertTrue(FaultScan.moving(null, 2500.0))
        assertFalse(FaultScan.moving(null, null)); assertFalse(FaultScan.moving(0.0, 800.0))
    }

    @Test fun clearsOnlyWhenStopped() {
        assertTrue(FaultScan.stopped(0.0, 0.0))
        assertTrue(FaultScan.stopped(0.0, 850.0))
        assertTrue(FaultScan.stopped(0.0, null))
        assertTrue(FaultScan.stopped(null, 0.0))       // engine off, speed not read: the usual way to clear
        assertFalse(FaultScan.stopped(null, 850.0))    // idling and speed unknown
        assertFalse(FaultScan.stopped(null, null))     // no ECU data at all
        assertFalse(FaultScan.stopped(30.0, 0.0))      // rolling with the engine off
        assertFalse(FaultScan.stopped(12.0, 1500.0))
        assertFalse(FaultScan.stopped(0.0, 3000.0))    // revving
    }

    @Test fun onlyUdsModulesAreReachable() {
        val reach = FaultScan.MODULES.filter { it.uds }.map { it.addr }.toSet()
        assertTrue(reach.containsAll(FaultScan.WATCH))
        assertFalse(reach.contains("19")); assertFalse(reach.contains("09"))
    }
}
