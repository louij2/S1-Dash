package com.louij2.s1dash

import org.junit.Assert.*
import org.junit.Test

class CarRelayTest {
    private val home = """{"ok":true,"device":"s1-repeater","mode":"auto","connected":true,"uplink":"HomeNet","where":"home","signal":-48,"internet":true,"ap":".Car","uptime":123,"clients":[{"mac":"02:00:00:00:00:01","ip":"192.168.11.5"}]}"""
    private val none = """{"ok":true,"device":"s1-repeater","mode":"car","connected":false,"where":"none","internet":false,"ap":".Car","uptime":40,"clients":[]}"""

    @Test fun readsStatus() {
        val s = CarRelay.parse(home)!!
        assertTrue(s.auto); assertEquals("HomeNet", s.uplink); assertEquals(-48, s.signal); assertTrue(s.internet); assertEquals(1, s.clients)
        val n = CarRelay.parse(none)!!
        assertFalse(n.auto); assertNull(n.uplink); assertNull(n.signal); assertEquals("none", n.where)
        // Spaced the way the repeater itself writes it
        val real = CarRelay.parse("""{ "ok": true, "device": "s1-repeater", "mode": "auto", "connected": true, "uplink": "HomeNet", "where": "home", "signal": -51, "internet": true, "ap": ".Car", "uptime": 163334, "clients": [ ] }""")!!
        assertTrue(real.auto); assertEquals("home", real.where); assertEquals(0, real.clients); assertEquals(163334L, real.uptime)
        assertNull(CarRelay.parse("<html>router</html>"))
        assertNull(CarRelay.parse("""{"ok":true,"device":"something else"}"""))
    }

    @Test fun knowsTheRepeaterWithoutAToken() {
        assertTrue(CarRelay.looksLikeRelay(401, """{ "ok": false, "error": "bad token" }"""))
        assertFalse(CarRelay.looksLikeRelay(200, """{"ok":false,"error":"bad token"}"""))
        assertFalse(CarRelay.looksLikeRelay(401, "Unauthorized"))
        assertFalse(CarRelay.looksLikeRelay(401, """{"error":"login"}"""))
    }

    @Test fun tokensGoInAHeader() {
        assertTrue(CarRelay.validToken("a".repeat(48)))
        assertFalse(CarRelay.validToken("short"))
        assertFalse(CarRelay.validToken("a".repeat(40) + "\r\nX: y"))
    }

    @Test fun waitsUntilACommandShows() {
        val atHome = CarRelay.parse(home)!!; val lost = CarRelay.parse(none)!!
        assertFalse(CarRelay.done("car", atHome, 5_000))
        assertFalse(CarRelay.done("car", lost, 5_000))          // told, but not on the car hotspot yet
        assertTrue(CarRelay.done("auto", atHome, 5_000))
        assertFalse(CarRelay.done("restart", atHome, 2_000))    // still the old connection
        assertFalse(CarRelay.done("reboot", atHome, 60_000))    // up for 123 s: hasn't gone down yet
        assertTrue(CarRelay.done("reboot", lost, 90_000))
    }

    @Test fun radioWords() {
        assertEquals("on", Links.wifiWord(3)); assertEquals("starting", Links.wifiWord(2))
        assertEquals("on", Links.btWord(12)); assertEquals("stopping", Links.btWord(13))
        assertEquals("on", Links.apWord(listOf("wlan1"))); assertEquals("on", Links.apWord(listOf("ap0")))
        assertEquals("off", Links.apWord(listOf("rndis0", "bt-pan"))); assertEquals("off", Links.apWord(emptyList())); assertEquals("off", Links.apWord(null))
    }
}
