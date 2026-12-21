package com.louij2.s1dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartUpTest {
    private fun plan(vararg kv: Pair<String, String>) = StartUp.plan { k -> kv.toMap()[k] }

    @Test fun theDashOpensAndStartsTailscaleByDefault() {
        assertEquals(setOf("tailscale", "open"), plan())
        assertEquals(setOf("tailscale", "open"), plan("linkRole" to "dash"))
    }

    @Test fun eachSwitchOnItsOwn() {
        assertEquals(setOf("tailscale"), plan("openAtBoot" to "0"))
        assertEquals(setOf("open"), plan("tailscaleAtBoot" to "0"))
        assertEquals(emptySet<String>(), plan("openAtBoot" to "0", "tailscaleAtBoot" to "0"))
    }

    @Test fun thePhoneSendingToTheDashIsLeftAlone() {
        assertEquals(emptySet<String>(), plan("linkRole" to "sensor"))
        assertEquals(emptySet<String>(), plan("linkRole" to "sensor", "openAtBoot" to "1"))
    }

    @Test fun nudgesTailscaleOnlyWhenOffAndNotTooOften() {
        val on = setOf("tailscale", "open")
        assertTrue(StartUp.shouldNudge(on, vpnUp = false, now = 1_000_000, last = 0))
        assertFalse(StartUp.shouldNudge(on, vpnUp = true, now = 1_000_000, last = 0))           // already up
        assertFalse(StartUp.shouldNudge(setOf("open"), vpnUp = false, now = 1_000_000, last = 0)) // switched off
        assertFalse(StartUp.shouldNudge(on, vpnUp = false, now = 1_000_000, last = 1_000_000 - 60_000))
        assertTrue(StartUp.shouldNudge(on, vpnUp = false, now = 1_000_000, last = 1_000_000 - StartUp.NUDGE_MS))
    }
}
