package com.louij2.s1dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogSyncTest {
    @Test fun whichFiles() {
        assertTrue(LogSync.isSimosLog("simostools-2026-12-09-14-01.csv"))
        assertFalse(LogSync.isSimosLog("simostools-CAN-2026-12-09.csv"))   // raw CAN dump
        assertFalse(LogSync.isSimosLog("notes.txt"))
        assertTrue(LogSync.isDashLog("s1dash_2026-12-09_14-01-00.csv"))
        assertTrue(LogSync.isDashLog("s1dash_auto_2026-12-09_14-01-00.csv"))
        assertFalse(LogSync.isDashLog("bm6-raw.log"))
    }

    private fun csv(seconds: Int, rpm: Int) = "time_ms,rpm,boost\n" +
        (0..seconds).joinToString("\n") { "${it * 1000},${if (it == seconds / 2) rpm else 900},0.1" }

    @Test fun onlyRealDrivesNotify() {
        assertTrue(LogSync.worthNotifying(csv(60, 6000)))
        assertFalse(LogSync.worthNotifying(csv(60, 2500)))   // idle / pottering
        assertFalse(LogSync.worthNotifying(csv(10, 6000)))   // too short
        assertFalse(LogSync.worthNotifying("time_ms,rpm\n"))
    }

    @Test fun multipartFields() {
        val h = String(LogSync.multipartHead("B", linkedMapOf("notify" to "false"), "s1dash_x.csv"))
        assertEquals("--B\r\nContent-Disposition: form-data; name=\"notify\"\r\n\r\nfalse\r\n" +
            "--B\r\nContent-Disposition: form-data; name=\"file\"; filename=\"s1dash_x.csv\"\r\nContent-Type: text/csv\r\n\r\n", h)
    }
}
