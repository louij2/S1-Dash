package com.louij2.s1dash

import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * "Text the car" (#1263): an SMS to the unit's SIM such as "S1 1234 WHERE" gets a text back with
 * where the car is. Read-only: the only commands are WHERE and STATUS, and nothing else is ever acted on.
 * Only from numbers on the list, only with the PIN (kept as a salted hash), at most one reply a minute
 * per number and [DAILY_MAX] a day, and five wrong PINs lock it for an hour. Anything else is ignored
 * without a reply, so a stranger can't even tell the car answers texts. Free of Android, so it's unit-tested.
 */
object SmsCommand {
    enum class Cmd { WHERE, STATUS }

    const val MIN_GAP_MS = 60_000L
    const val DAILY_MAX = 10
    const val MAX_BAD_PINS = 5
    const val LOCK_MS = 3_600_000L

    /** Digits only, UK 07... and 0044... folded to 447..., so "+44 7700 900123" matches "07700900123". */
    fun normNumber(s: String): String {
        var d = s.filter { it.isDigit() }
        if (d.startsWith("00")) d = d.drop(2)
        if (d.startsWith("0") && d.length == 11) d = "44" + d.drop(1)
        return d
    }

    fun numbers(setting: String): Set<String> = setting.split(',', ';', '\n').map { normNumber(it) }.filter { it.length >= 6 }.toSet()

    fun pinHash(pin: String, salt: String): String =
        MessageDigest.getInstance("SHA-256").digest("$salt:$pin".toByteArray()).joinToString("") { "%02x".format(it) }

    sealed class Parsed {
        data class Ok(val cmd: Cmd) : Parsed()
        object BadPin : Parsed()
        object NotForUs : Parsed()
    }

    /** "S1 <pin> WHERE|STATUS" (any case, extra spaces fine). */
    fun parse(body: String, pinHash: String, salt: String): Parsed {
        val w = body.trim().split(Regex("\\s+"))
        if (w.size != 3 || !w[0].equals("S1", true)) return Parsed.NotForUs
        val cmd = Cmd.values().firstOrNull { it.name.equals(w[2], true) } ?: return Parsed.NotForUs
        if (pinHash.isEmpty() || pinHash(w[1], salt) != pinHash) return Parsed.BadPin
        return Parsed.Ok(cmd)
    }

    /** Rate limits and the wrong-PIN lock. State is kept by the caller (prefs) as this object. */
    data class Guard(val lastReply: Map<String, Long> = emptyMap(), val day: String = "", val today: Int = 0,
                     val badPins: List<Long> = emptyList(), val lockedUntil: Long = 0)

    sealed class Verdict {
        object Reply : Verdict()
        data class Ignore(val why: String) : Verdict()
    }

    fun check(g: Guard, from: String, allowed: Set<String>, parsed: Parsed, now: Long, day: String): Pair<Verdict, Guard> {
        val n = normNumber(from)
        if (n !in allowed) return Verdict.Ignore("number not on the list") to g
        if (now < g.lockedUntil) return Verdict.Ignore("locked after wrong PINs") to g
        return when (parsed) {
            Parsed.NotForUs -> Verdict.Ignore("not a command") to g
            Parsed.BadPin -> {
                val bad = (g.badPins + now).filter { now - it < LOCK_MS }
                val locked = if (bad.size >= MAX_BAD_PINS) now + LOCK_MS else g.lockedUntil
                Verdict.Ignore("wrong PIN") to g.copy(badPins = if (locked > now) emptyList() else bad, lockedUntil = locked)
            }
            is Parsed.Ok -> {
                val today = if (g.day == day) g.today else 0
                when {
                    now - (g.lastReply[n] ?: 0L) < MIN_GAP_MS -> Verdict.Ignore("less than a minute since the last reply") to g
                    today >= DAILY_MAX -> Verdict.Ignore("$DAILY_MAX replies today already") to g
                    else -> Verdict.Reply to g.copy(lastReply = g.lastReply + (n to now), day = day, today = today + 1)
                }
            }
        }
    }

    data class Car(val lat: Double?, val lon: Double?, val acc: Double?, val fixAt: Long?, val kmh: Double?,
                   val engine: Boolean?, val volts: Double?, val parkedAt: Long?)

    private fun hhmm(t: Long, tz: TimeZone) = SimpleDateFormat("d MMM HH:mm", Locale.UK).apply { timeZone = tz }.format(Date(t))

    private fun ago(ms: Long) = when {
        ms < 90_000 -> "just now"
        ms < 90 * 60_000 -> "${ms / 60_000} min ago"
        ms < 48 * 3_600_000L -> "${ms / 3_600_000} h ago"
        else -> "${ms / 86_400_000} days ago"
    }

    /** The reply text: one SMS where possible (WHERE), two at most (STATUS). */
    fun reply(cmd: Cmd, c: Car, now: Long, tz: TimeZone = TimeZone.getTimeZone("Europe/London")): String {
        val where = if (c.lat != null && c.lon != null) {
            val p = "%.5f,%.5f".format(Locale.UK, c.lat, c.lon)
            "S1 at $p" + (c.acc?.let { " ±%.0f m".format(Locale.UK, it) } ?: "") +
                (c.fixAt?.let { ", fix ${hhmm(it, tz)} (${ago(now - it)})" } ?: "") +
                "\nhttps://maps.google.com/?q=$p\nhttps://maps.apple.com/?q=$p"
        } else "S1: no position yet (no GPS fix since the unit started)"
        if (cmd == Cmd.WHERE) return where
        val state = when (c.engine) { true -> "engine running"; false -> "engine off"; null -> "engine unknown" }
        return where + "\n" + listOfNotNull(
            state,
            c.kmh?.let { "%.0f km/h".format(Locale.UK, it) },
            c.volts?.let { "battery %.1f V".format(Locale.UK, it) },
            c.parkedAt?.takeIf { c.engine != true }?.let { "parked ${hhmm(it, tz)}" },
        ).joinToString(", ")
    }
}
