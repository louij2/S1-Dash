package com.louij2.s1dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class SmsCommandTest {
    private val salt = "abc"
    private val hash = SmsCommand.pinHash("4821", salt)
    private val mine = SmsCommand.numbers("07700 900123, +44 7700 900456")
    private val day = "2026-12-10"

    private fun ok(cmd: SmsCommand.Cmd) = SmsCommand.Parsed.Ok(cmd)

    @Test fun numbersMatchWhateverWayTheyAreWritten() {
        assertEquals(setOf("447700900123", "447700900456"), mine)
        assertTrue(SmsCommand.normNumber("+447700900123") in mine)
        assertTrue(SmsCommand.normNumber("00447700900456") in mine)
        assertFalse(SmsCommand.normNumber("+447700900999") in mine)
    }

    @Test fun onlyTheTwoReadOnlyCommandsWithTheRightPin() {
        assertEquals(ok(SmsCommand.Cmd.WHERE), SmsCommand.parse("S1 4821 WHERE", hash, salt))
        assertEquals(ok(SmsCommand.Cmd.STATUS), SmsCommand.parse("  s1   4821 status ", hash, salt))
        assertEquals(SmsCommand.Parsed.BadPin, SmsCommand.parse("S1 1111 WHERE", hash, salt))
        assertEquals(SmsCommand.Parsed.NotForUs, SmsCommand.parse("S1 4821 UNLOCK", hash, salt))
        assertEquals(SmsCommand.Parsed.NotForUs, SmsCommand.parse("where are you", hash, salt))
        assertEquals(SmsCommand.Parsed.BadPin, SmsCommand.parse("S1 4821 WHERE", "", salt))   // no PIN set: never answers
    }

    @Test fun strangersAreIgnoredEvenWithThePin() {
        val (v, _) = SmsCommand.check(SmsCommand.Guard(), "+447700900999", mine, ok(SmsCommand.Cmd.WHERE), 0, day)
        assertTrue(v is SmsCommand.Verdict.Ignore)
    }

    @Test fun oneReplyAMinuteAndTenADay() {
        var g = SmsCommand.Guard()
        var t = 1_000_000L
        val (v1, g1) = SmsCommand.check(g, "07700900123", mine, ok(SmsCommand.Cmd.WHERE), t, day); g = g1
        assertEquals(SmsCommand.Verdict.Reply, v1)
        val (v2, _) = SmsCommand.check(g, "07700900123", mine, ok(SmsCommand.Cmd.WHERE), t + 30_000, day)
        assertTrue(v2 is SmsCommand.Verdict.Ignore)
        repeat(9) { t += 61_000; g = SmsCommand.check(g, "07700900123", mine, ok(SmsCommand.Cmd.WHERE), t, day).second }
        assertEquals(10, g.today)
        t += 61_000
        assertTrue(SmsCommand.check(g, "07700900123", mine, ok(SmsCommand.Cmd.WHERE), t, day).first is SmsCommand.Verdict.Ignore)
        assertEquals(SmsCommand.Verdict.Reply, SmsCommand.check(g, "07700900123", mine, ok(SmsCommand.Cmd.WHERE), t, "2026-12-11").first)
    }

    @Test fun fiveWrongPinsLockForAnHour() {
        var g = SmsCommand.Guard()
        repeat(5) { i -> g = SmsCommand.check(g, "07700900123", mine, SmsCommand.Parsed.BadPin, 1000L * i, day).second }
        assertTrue(g.lockedUntil > 0)
        assertTrue(SmsCommand.check(g, "07700900123", mine, ok(SmsCommand.Cmd.WHERE), 10_000, day).first is SmsCommand.Verdict.Ignore)
        assertEquals(SmsCommand.Verdict.Reply, SmsCommand.check(g, "07700900123", mine, ok(SmsCommand.Cmd.WHERE), 4000L + SmsCommand.LOCK_MS + 1, day).first)
    }

    @Test fun replies() {
        val now = 1_796_896_800_000L     // 2026-12-10 10:00 UTC
        val car = SmsCommand.Car(51.5, -0.12, 8.0, now - 120_000, 0.0, false, 12.61, now - 3_600_000)
        val w = SmsCommand.reply(SmsCommand.Cmd.WHERE, car, now, TimeZone.getTimeZone("UTC"))
        assertTrue(w, w.startsWith("S1 at 51.50000,-0.12000 ±8 m, fix 10 Dec 09:58 (2 min ago)"))
        assertTrue(w.contains("https://maps.google.com/?q=51.50000,-0.12000") && w.contains("https://maps.apple.com/?q="))
        val s = SmsCommand.reply(SmsCommand.Cmd.STATUS, car, now, TimeZone.getTimeZone("UTC"))
        assertTrue(s, s.endsWith("engine off, 0 km/h, battery 12.6 V, parked 10 Dec 09:00"))
        assertTrue(SmsCommand.reply(SmsCommand.Cmd.WHERE, SmsCommand.Car(null, null, null, null, null, null, null, null), now).contains("no position"))
    }
}
