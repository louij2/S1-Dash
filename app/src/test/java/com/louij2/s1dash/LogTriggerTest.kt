package com.louij2.s1dash

import com.louij2.s1dash.LogTrigger.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogTriggerTest {
    @Test fun wotIsAPullOver70() {
        val t = LogTrigger("pedal")
        assertTrue(t.fires(71.0, null))
        assertFalse(t.fires(70.0, null))            // strictly greater-than, as in SimosTools' "pedal > 70"
        assertFalse(t.fires(null, 2))
        assertFalse(LogTrigger("off").armed)
    }

    @Test fun oldCruiseSettingsMeanWot() {
        // The stalk is the map menu now: cruise fired on map changes, so it's gone (#1300 a).
        assertEquals("pedal", LogTrigger("either").mode)
        assertEquals("pedal", LogTrigger("cruise").mode)
        assertTrue(LogTrigger("either").fires(90.0, null))
    }

    @Test fun mapSlotRecordsWhileThatSlotRuns() {
        val t = LogTrigger("slot", 2)
        assertTrue(t.armed)
        assertTrue(t.fires(0.0, 2)); assertEquals("MAP 2", t.why(0.0, 2))
        assertFalse(t.fires(99.0, 1))               // WOT alone doesn't count in slot-only mode
        assertFalse(LogTrigger("slot", null).armed) // no slot chosen
        val b = LogTrigger("both", 3)
        assertEquals("WOT", b.why(90.0, 1)); assertEquals("MAP 3", b.why(10.0, 3)); assertEquals(null, b.why(10.0, 1))
    }

    @Test fun joinsPullsLessThan10sApart() {
        val t = LogTrigger("pedal")
        assertEquals(State.IDLE, t.update(0, 20.0, null))
        assertEquals(State.ON, t.update(1000, 90.0, null))
        assertEquals(State.ON, t.update(6000, 30.0, null))     // 5 s tail
        assertEquals(State.GAP, t.update(7000, 30.0, null))    // held back: a new pull may follow
        assertEquals(State.ON, t.update(9000, 85.0, null))     // 8 s later: same log
        assertEquals("WOT", t.cause)
        assertEquals(State.GAP, t.update(18000, 0.0, null))
        assertEquals(State.IDLE, t.update(19100, 0.0, null))   // over 10 s: the log ends
    }

    @Test fun saysWhatStartedTheRecording() {
        val t = LogTrigger("both", 2)
        t.update(0, 0.0, 2); assertEquals("MAP 2", t.cause)
        t.update(500, 95.0, 2); assertEquals("MAP 2", t.cause)  // a pull during it keeps the label
        t.update(30000, 95.0, 1); assertEquals("WOT", t.cause)  // a new recording, started by the pedal
    }
}
