package com.louij2.s1dash

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * #1508: one list of alerts for the whole app. On 19 Dec the Haldex went into limp mode and S1 Dash said
 * nothing, although OpenHaldex was reporting it. Every check that can tell the driver something is wrong
 * lives here, with one way to show it (the banner on every screen, the banner over CarPlay, the chime)
 * and one history.
 *
 * An alert is raised when its rule has held for [Rule.raiseMs], and resolved when the rule has been quiet
 * for [Rule.clearMs]. Dismissing hides it until it resolves and comes back, or gets worse.
 * Plain Kotlin, so the tests drive it with made-up readings and a made-up clock.
 */
object AlertRules {
    enum class Level(val word: String) { INFO("info"), WARN("warn"), CRIT("crit") }

    /** What the rules see: live readings and status, never a replayed log. */
    interface Inputs {
        fun v(key: String): Double?
        fun s(key: String): String?
        fun setting(key: String): String
    }

    class Hit(val level: Level, val title: String, val detail: String, val values: Map<String, Double?> = emptyMap())

    class Rule(val id: String, val raiseMs: Long, val clearMs: Long, val check: (Inputs, Engine, Long) -> Hit?)

    class Entry(
        val n: Long, val rule: String, var level: Level, var title: String, var detail: String, val at: Long,
        val values: Map<String, Double>, var resolvedAt: Long = 0L, var dismissedAt: Long = 0L,
    ) {
        val active get() = resolvedAt == 0L
        fun json(): JSONObject = JSONObject().put("n", n).put("rule", rule).put("level", level.word).put("title", title)
            .put("detail", detail).put("at", at).put("resolvedAt", resolvedAt).put("dismissedAt", dismissedAt)
            .put("values", JSONObject().also { o -> values.forEach { (k, v) -> o.put(k, v) } })

        companion object {
            fun from(o: JSONObject): Entry? = try {
                val vals = o.optJSONObject("values")
                Entry(o.getLong("n"), o.getString("rule"), Level.values().first { it.word == o.getString("level") },
                    o.getString("title"), o.optString("detail"), o.getLong("at"),
                    vals?.keys()?.asSequence()?.associateWith { vals.getDouble(it) } ?: emptyMap(),
                    o.optLong("resolvedAt"), o.optLong("dismissedAt"))
            } catch (_: Exception) { null }
        }
    }

    /** What happened in one step, for the chime and the banner over other apps. */
    class Step(val raised: List<Entry>, val changed: Boolean)

    class Engine(val rules: List<Rule> = RULES, history: List<Entry> = emptyList()) {
        private val entries = ArrayList<Entry>(history)
        private var nextN = (history.maxOfOrNull { it.n } ?: 0L) + 1
        private val since = HashMap<String, Long>()       // rule id -> when it started holding
        private val lastTrue = HashMap<String, Long>()    // rule id -> last time it held
        private val active = HashMap<String, Entry>()

        // What some rules remember about this drive.
        var runningSince = 0L; private set
        var stoppedSince = 0L; private set
        var ohSeenThisDrive = false; private set
        var dtcHaldexFirst: Double? = null; private set
        var dtcEcuFirst: Double? = null; private set
        var expertSince = 0L; private set

        init {
            // Anything still open when S1 Dash last stopped: it ended then, as far as we know (-1 = unknown).
            for (e in entries) if (e.active) e.resolvedAt = -1L
        }

        fun step(i: Inputs, now: Long): Step {
            trackDrive(i, now)
            val raised = ArrayList<Entry>()
            var changed = false
            for (r in rules) {
                val hit = try { r.check(i, this, now) } catch (_: Exception) { null }
                val open = active[r.id]
                if (hit != null) {
                    lastTrue[r.id] = now
                    val start = since.getOrPut(r.id) { now }
                    if (open != null) {
                        if (hit.level > open.level) {      // worse: a new alert, shown even if the milder one was dismissed
                            open.resolvedAt = now
                            raised += open(r, hit, now); changed = true
                        } else if (open.title != hit.title || open.detail != hit.detail) {
                            open.title = hit.title; open.detail = hit.detail; changed = true
                        }
                    } else if (now - start >= r.raiseMs) {
                        raised += open(r, hit, now); changed = true
                    }
                } else {
                    since.remove(r.id)
                    if (open != null && now - (lastTrue[r.id] ?: 0L) >= r.clearMs) {
                        open.resolvedAt = now; active.remove(r.id); changed = true
                    }
                }
            }
            return Step(raised, changed)
        }

        private fun open(r: Rule, hit: Hit, now: Long): Entry {
            val e = Entry(nextN++, r.id, hit.level, hit.title, hit.detail, now,
                hit.values.filterValues { it != null && !it.isNaN() }.mapValues { it.value!! })
            active[r.id] = e
            entries += e
            while (entries.size > KEEP) {
                val old = entries.firstOrNull { !it.active } ?: break
                entries.remove(old)
            }
            return e
        }

        private fun trackDrive(i: Inputs, now: Long) {
            val rpm = i.v("rpm") ?: i.v("ohRpm")
            val moving = (i.v("gpsSpeed") ?: 0.0) > 10.0
            if ((rpm ?: 0.0) > 400.0 || moving) {
                if (runningSince == 0L) runningSince = now
                stoppedSince = 0L
            } else {
                if (stoppedSince == 0L) stoppedSince = now
                if (now - stoppedSince > 5 * 60_000L) {       // parked for 5 minutes: the next start is a new drive
                    runningSince = 0L; ohSeenThisDrive = false; expertSince = 0L
                }
            }
            if (runningSince != 0L && i.s("oh") == "connected") ohSeenThisDrive = true
            i.v("dtcHaldex")?.let { n -> if (dtcHaldexFirst == null || n < dtcHaldexFirst!!) dtcHaldexFirst = n }
            i.v("dtcEcu")?.let { n -> if (dtcEcuFirst == null || n < dtcEcuFirst!!) dtcEcuFirst = n }
            if (i.v("hxMode") == 5.0 && runningSince != 0L) { if (expertSince == 0L) expertSince = now } else expertSince = 0L
        }

        fun running() = runningSince != 0L && stoppedSince == 0L

        fun dismiss(n: Long, now: Long): Boolean {
            val e = entries.firstOrNull { it.n == n && it.active } ?: return false
            e.dismissedAt = now; return true
        }

        /** Shows a dismissed alert again, if it is still going. */
        fun showAgain(n: Long): Boolean {
            val e = entries.firstOrNull { it.n == n && it.active && it.dismissedAt != 0L } ?: return false
            e.dismissedAt = 0L; return true
        }

        fun clearHistory() { entries.retainAll { it.active } }

        fun current(): List<Entry> = active.values.sortedWith(compareByDescending<Entry> { it.level }.thenByDescending { it.at })
        fun history(): List<Entry> = entries.toList()

        /** For the screens: the alerts going on now, worst first. */
        fun activeJson(): String = JSONObject()
            .put("active", JSONArray().also { a -> current().forEach { a.put(it.json()) } })
            .put("total", entries.size)
            .toString()

        fun historyJson(): String = JSONArray().also { a -> entries.asReversed().forEach { a.put(it.json()) } }.toString()
    }

    const val KEEP = 200

    private fun f0(x: Double?) = if (x == null) "--" else String.format(Locale.UK, "%.0f", x)
    private fun on(i: Inputs, k: String) = i.v(k) == 1.0

    /** The Haldex can only be judged with the engine running: with it off the Haldex is silent (seen 2026-10-15). */
    private fun ohLive(i: Inputs) = i.setting("ohEnabled") == "1" && i.s("oh") == "connected"

    val RULES: List<Rule> = listOf(
        // ---- the Haldex, as OpenHaldex reports it ----
        Rule("hxLimp", 1_000, 5_000) { i, _, _ ->
            if (ohLive(i) && on(i, "hxLimp")) Hit(Level.CRIT, "Haldex in limp mode",
                "4WD may be off. Drive gently, then scan the Haldex (OpenHaldex Faults, or VCDS 22).",
                mapOf("hxTemp" to i.v("hxTemp"), "hxLock" to i.v("hxLock"), "hxMode" to i.v("hxMode"))) else null
        },
        Rule("hxFault", 1_000, 5_000) { i, _, _ ->
            if (ohLive(i) && on(i, "hxWarnFault")) Hit(Level.CRIT, "Haldex fault",
                "The Haldex reports a clutch, pump or valve fault. 4WD may be off. Scan it (OpenHaldex Faults, or VCDS 22).") else null
        },
        Rule("hxAwdLamp", 1_000, 5_000) { i, _, _ ->
            if (ohLive(i) && on(i, "hxAwdLamp")) Hit(Level.CRIT, "4WD warning lamp", "The Haldex is asking for the AWD warning lamp. Scan it.") else null
        },
        Rule("hxOverTemp", 500, 10_000) { i, _, _ ->
            if (on(i, "hxTempProt")) Hit(Level.CRIT, "Haldex too hot",
                "Its over-temperature protection is cutting the lock. Ease off and let it cool." +
                    (i.v("hxTemp") ?: i.v("hxClutchTemp"))?.let { " Haldex ${f0(it)} °C." }.orEmpty(),
                mapOf("hxTemp" to i.v("hxTemp"), "hxClutchTemp" to i.v("hxClutchTemp"))) else null
        },
        Rule("hxPlaus", 2_000, 10_000) { i, _, _ ->
            if (ohLive(i) && on(i, "hxWarnPlaus")) Hit(Level.WARN, "Haldex signal fault", "The Haldex says the signals it gets don't make sense.") else null
        },
        Rule("hxTempSensor", 2_000, 10_000) { i, _, _ ->
            if (ohLive(i) && on(i, "hxTempSensorFault")) Hit(Level.WARN, "Haldex temperature sensor fault", "It can't protect itself from heat properly.") else null
        },
        Rule("hxStored", 5_000, 30_000) { i, e, _ ->
            if (ohLive(i) && e.running() && on(i, "hxFaultStored")) Hit(Level.WARN, "Fault stored in the Haldex",
                "Not necessarily active now. Read it on the Faults page.") else null
        },
        Rule("hxNewDtc", 0, 60_000) { i, e, _ ->
            val n = i.v("dtcHaldex"); val first = e.dtcHaldexFirst
            if (n != null && first != null && n > first) Hit(Level.WARN, "New Haldex fault code",
                "${f0(n)} codes now, ${f0(first)} when S1 Dash started. See the Faults page.", mapOf("dtcHaldex" to n)) else null
        },

        // ---- OpenHaldex itself ----
        // Below its wake threshold, with nobody on its web page, OpenHaldex sleeps; in Aggressive sleep it puts
        // its CAN chips in standby and the Haldex loses the car: limp, "22 unreachable", ABS Allrad_1 timeout.
        Rule("ohSleepRisk", 5_000, 30_000) { i, e, _ ->
            val fps = i.v("hxBusFps"); val thr = i.v("ohWakeThr")
            val sleep = i.s("ohSleep")
            if (ohLive(i) && e.running() && (sleep == "on" || sleep == "aggressive") && fps != null && thr != null && thr > 0 && fps < thr * 1.15)
                Hit(Level.CRIT, "OpenHaldex could sleep while driving",
                    "The car's bus is at ${f0(fps)} frames/s and OpenHaldex sleeps below ${f0(thr)}. " +
                        "Turn its CAN sleep off, or set the wake threshold well below the running rate.",
                    mapOf("hxBusFps" to fps, "ohWakeThr" to thr))
            else null
        },
        Rule("ohLost", 10_000, 5_000) { i, e, _ ->
            if (i.setting("ohEnabled") == "1" && e.running() && e.ohSeenThisDrive && i.s("oh") != "connected")
                Hit(Level.CRIT, "OpenHaldex stopped answering",
                    "While driving. It may have gone to CAN sleep or restarted; 4WD may be off. A Haldex fuse off/on restarts it.")
            else null
        },
        Rule("ohNoHaldex", 3_000, 5_000) { i, e, _ ->
            if (ohLive(i) && e.running() && (i.v("rpm") ?: i.v("ohRpm") ?: 0.0) > 400 && i.v("hxHaldexCan") == 0.0)
                Hit(Level.CRIT, "OpenHaldex can't hear the Haldex", "No messages from the Haldex with the engine running. 4WD may be off.")
            else null
        },
        Rule("ohNoCar", 5_000, 5_000) { i, e, _ ->
            if (ohLive(i) && e.running() && i.s("ohStandalone") != "1" && i.v("hxChassisCan") == 0.0)
                Hit(Level.WARN, "OpenHaldex can't hear the car", "No messages on the car's CAN, so its modes and readings won't work.")
            else null
        },
        Rule("expertLong", 0, 5_000) { i, e, now ->
            val mins = i.setting("alertExpertMin").toIntOrNull() ?: 0
            if (mins > 0 && e.expertSince != 0L && now - e.expertSince >= mins * 60_000L)
                Hit(Level.INFO, "Expert mode for $mins min", "A reminder you asked for. Stock mode is easier on the Haldex.")
            else null
        },

        // ---- engine and drivetrain ----
        Rule("coolantHot", 3_000, 10_000) { i, _, _ ->
            val c = i.v("coolant")
            if (c != null && c >= 110) Hit(Level.CRIT, "Coolant hot", "${f0(c)} °C. Ease off; stop if it keeps rising.", mapOf("coolant" to c)) else null
        },
        Rule("oilHot", 3_000, 10_000) { i, _, _ ->
            val o = i.v("oil")
            if (o != null && o >= 130) Hit(Level.CRIT, "Oil hot", "${f0(o)} °C. Ease off and let it cool.", mapOf("oil" to o)) else null
        },
        Rule("clutchSlip", 500, 5_000) { i, _, _ ->
            if (on(i, "clutchWarn")) Hit(Level.CRIT, "Clutch slipping", "${f0(i.v("clutchSlip"))} % slip. Ease off.", mapOf("clutchSlip" to i.v("clutchSlip"))) else null
        },
        Rule("clutchHot", 2_000, 10_000) { i, _, _ ->
            val l = i.v("clutchLoad")
            if (l != null && l >= 90) Hit(Level.WARN, "Clutch hot", "Estimated from slip. Give it a rest.", mapOf("clutchLoad" to l)) else null
        },
        Rule("knock", 1_000, 5_000) { i, _, _ ->
            val k = i.v("knockAvg")
            if (k != null && k <= -3) Hit(Level.WARN, "Knock", String.format(Locale.UK, "Average %.1f° timing pulled. Ease off.", k), mapOf("knockAvg" to k)) else null
        },
        Rule("overboost", 700, 3_000) { i, _, _ ->
            val b = i.v("boost"); val t = i.setting("boostTarget").toDoubleOrNull()
            if (b != null && t != null && t > 0 && b > t + 0.25) Hit(Level.WARN, "Overboost",
                String.format(Locale.UK, "%.2f bar, %.2f expected.", b, t), mapOf("boost" to b)) else null
        },
        Rule("battery", 2_000, 10_000) { i, _, _ ->
            val j = i.s("bmAlert")?.takeIf { it.isNotEmpty() }?.let { try { JSONObject(it) } catch (_: Exception) { null } }
            if (j != null) {
                val text = j.optString("text"); val head = text.substringBefore(":").trim()
                Hit(if (j.optInt("level") >= 2) Level.CRIT else Level.WARN, head.ifEmpty { "Battery" }, text.substringAfter(":", "").trim())
            } else null
        },
        Rule("ecuNewFault", 0, 5_000) { i, _, now ->
            val a = i.s("faultAlert"); val at = i.s("faultAlertAt")?.toLongOrNull() ?: 0L
            if (!a.isNullOrEmpty() && now - at < 15 * 60_000L) Hit(Level.WARN, "New fault code", a) else null
        },
        Rule("ecuLost", 30_000, 5_000) { i, _, _ ->
            val ecu = i.s("ecu")
            if (i.setting("ecuAdapter") != "none" && (i.v("ohRpm") ?: 0.0) > 400 && ecu != null && !ecu.startsWith("connected") && ecu != "demo")
                Hit(Level.INFO, "ECU dongle not connected", ecu) else null
        },
    )
}
