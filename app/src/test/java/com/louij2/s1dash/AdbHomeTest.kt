package com.louij2.s1dash

import com.louij2.s1dash.AdbHome.Act
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AdbHomeTest {
    private val homes = listOf("HomeNet")

    @Test fun onAtHomeOnly() {
        assertEquals(Act.ON, AdbHome.decide(true, "HomeNet", homes, adbWifiOn = false, weTurnedOn = false))
        assertEquals(Act.LEAVE, AdbHome.decide(true, "OpenHaldex-AP", homes, false, false))   // car / OpenHaldex
        assertEquals(Act.LEAVE, AdbHome.decide(true, "Luca's iPhone", homes, false, false))   // a hotspot
        assertEquals(Act.LEAVE, AdbHome.decide(true, null, homes, false, false))               // no Wi-Fi, or name hidden
        assertEquals(Act.LEAVE, AdbHome.decide(true, "HomeNet", emptyList(), false, false))    // no home set
        assertEquals(Act.LEAVE, AdbHome.decide(false, "HomeNet", homes, false, false))         // switch off
        assertEquals(Act.LEAVE, AdbHome.decide(true, "homenet", homes, false, false))          // exact name only
    }

    @Test fun offWhenLeavingHome_onlyIfWeTurnedItOn() {
        assertEquals(Act.OFF, AdbHome.decide(true, "OpenHaldex-AP", homes, adbWifiOn = true, weTurnedOn = true))
        assertEquals(Act.OFF, AdbHome.decide(true, null, homes, true, true))
        assertEquals(Act.LEAVE, AdbHome.decide(true, "OpenHaldex-AP", homes, adbWifiOn = true, weTurnedOn = false)) // on by hand
        assertEquals(Act.LEAVE, AdbHome.decide(true, "HomeNet", homes, true, true))             // already on at home
    }

    @Test fun switchOffUndoesOnlyOurs() {
        assertEquals(Act.OFF, AdbHome.decide(false, "HomeNet", homes, adbWifiOn = true, weTurnedOn = true))
        assertEquals(Act.LEAVE, AdbHome.decide(false, "HomeNet", homes, adbWifiOn = true, weTurnedOn = false))
    }

    @Test fun names() {
        assertEquals("HomeNet", AdbHome.cleanSsid("\"HomeNet\""))
        assertNull(AdbHome.cleanSsid("<unknown ssid>"))
        assertNull(AdbHome.cleanSsid("\"\""))
        assertEquals(listOf("A", "B"), AdbHome.parseHomes(" A\n\nB\nA\n"))
    }
}
