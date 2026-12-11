package com.louij2.s1dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigFileTest {
    private val now = mapOf("mapSlotNames" to "A\nB", "smsNumbers" to "07000000000", "bridgePassword" to "secret", "demo" to "0", "unitSpeed" to "mph")

    @Test fun exportLeavesSecretsOut() {
        val o = ConfigFile.export(now, "0.1.42", 0L)
        val s = o.getJSONObject("settings")
        assertEquals("s1dash-settings", o.getString("kind"))
        assertEquals("A\nB", s.getString("mapSlotNames"))
        assertFalse(s.has("bridgePassword")); assertFalse(s.has("demo"))
    }

    @Test fun roundTrip_onlyChangesCounted() {
        val text = ConfigFile.export(now, "0.1.42").toString()
        val p = ConfigFile.parse(text, now.keys, now + ("unitSpeed" to "kmh"))
        assertEquals("mph", p.apply["unitSpeed"]); assertEquals(listOf("unitSpeed"), p.changed)
        assertFalse(p.apply.containsKey("bridgePassword"))
    }

    @Test fun unknownAndExcludedSkipped() {
        val text = """{"kind":"s1dash-settings","settings":{"unitSpeed":"kmh","futureThing":"1","demo":"1","bridgePassword":"x","engPages":{"a":1}}}"""
        val p = ConfigFile.parse(text, now.keys + "engPages", now)
        assertEquals(mapOf("unitSpeed" to "kmh"), p.apply); assertEquals(4, p.skipped)
    }

    @Test fun badFilesRefused() {
        for (t in listOf("hello", """{"kind":"other","settings":{}}""", """{"kind":"s1dash-settings"}""", """{"kind":"s1dash-settings","settings":{"x":"1"}}""")) {
            val e = runCatching { ConfigFile.parse(t, now.keys, now) }.exceptionOrNull()
            assertTrue(t, e is IllegalArgumentException)
        }
    }
}
