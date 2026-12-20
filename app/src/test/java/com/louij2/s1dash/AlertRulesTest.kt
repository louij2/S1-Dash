package com.louij2.s1dash

import com.louij2.s1dash.AlertRules.Level
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertRulesTest {
    /** Readings, status and settings the test sets by hand. */
    private class Fake : AlertRules.Inputs {
        val v = HashMap<String, Double>()
        val s = HashMap<String, String>()
        val set = HashMap<String, String>(mapOf("ohEnabled" to "1", "ecuAdapter" to "bridge", "boostTarget" to "1.8", "alertExpertMin" to "0"))
        override fun v(key: String) = v[key]
        override fun s(key: String) = s[key]
        override fun setting(key: String) = set[key] ?: ""
    }

    private fun driving() = Fake().apply { v["rpm"] = 2500.0; s["oh"] = "connected"; s["ecu"] = "connected" }

    /** Steps the engine every 500 ms from [from] to [to], like the app does. Returns everything raised. */
    private fun run(e: AlertRules.Engine, i: Fake, from: Long, to: Long): List<AlertRules.Entry> {
        val out = ArrayList<AlertRules.Entry>()
        var t = from
        while (t <= to) { out += e.step(i, t).raised; t += 500 }
        return out
    }

    @Test fun limpModeRaisesOnceAndResolves() {
        val e = AlertRules.Engine(); val i = driving()
        run(e, i, 0, 10_000)
        assertTrue(e.current().isEmpty())
        i.v["hxLimp"] = 1.0
        val r = run(e, i, 10_500, 20_000)
        assertEquals(listOf("hxLimp"), r.map { it.rule })
        assertEquals(Level.CRIT, r[0].level)
        assertEquals("Haldex in limp mode", r[0].title)
        assertEquals(11_500L, r[0].at)                     // held for 1 s first
        i.v["hxLimp"] = 0.0
        run(e, i, 20_500, 24_500)
        assertEquals(1, e.current().size)                   // not yet: needs 5 s quiet
        run(e, i, 25_000, 26_000)
        assertTrue(e.current().isEmpty())
        assertEquals(25_000L, e.history().single().resolvedAt)
    }

    @Test fun limpModeNeedsOpenHaldexConnected() {
        val e = AlertRules.Engine(); val i = driving()
        i.v["hxLimp"] = 1.0; i.s["oh"] = "no reply"         // a stale flag from a lost link isn't news
        assertTrue(run(e, i, 0, 5_000).none { it.rule == "hxLimp" })
    }

    @Test fun dismissedStaysQuietUntilItComesBack() {
        val e = AlertRules.Engine(); val i = driving()
        i.v["hxLimp"] = 1.0
        val first = run(e, i, 0, 3_000).single()
        assertTrue(e.dismiss(first.n, 3_000))
        run(e, i, 3_500, 10_000)
        assertEquals(first.n, e.current().single().n)
        assertNotEquals(0L, e.current().single().dismissedAt)
        assertTrue(e.showAgain(first.n))
        assertEquals(0L, e.current().single().dismissedAt)
        e.dismiss(first.n, 10_000)
        i.v["hxLimp"] = 0.0; run(e, i, 10_500, 20_000)
        i.v["hxLimp"] = 1.0
        val again = run(e, i, 20_500, 25_000).single()
        assertNotEquals(first.n, again.n)
        assertEquals(0L, again.dismissedAt)                // a new one is shown, not dismissed
    }

    @Test fun worseIsANewAlert() {
        val e = AlertRules.Engine(); val i = driving()
        i.s["bmAlert"] = JSONObject().put("level", 1).put("text", "Battery low: 12.1 V, charge it").toString()
        val w = run(e, i, 0, 3_000).single()
        assertEquals(Level.WARN, w.level); assertEquals("Battery low", w.title)
        e.dismiss(w.n, 3_000)
        i.s["bmAlert"] = JSONObject().put("level", 2).put("text", "Battery flat: 11.6 V").toString()
        val c = run(e, i, 3_500, 4_000).single()
        assertEquals(Level.CRIT, c.level)
        assertEquals(0L, c.dismissedAt)
        assertEquals(3_500L, e.history().first { it.n == w.n }.resolvedAt)
    }

    @Test fun openHaldexSleepRisk() {
        val e = AlertRules.Engine(); val i = driving()
        i.s["ohSleep"] = "aggressive"; i.v["ohWakeThr"] = 1350.0; i.v["hxBusFps"] = 1300.0
        val r = run(e, i, 0, 6_000)
        assertEquals(listOf("ohSleepRisk"), r.map { it.rule })
        assertTrue(r[0].detail.contains("1300") && r[0].detail.contains("1350"))
        // A sensible threshold: nothing.
        val e2 = AlertRules.Engine(); val i2 = driving()
        i2.s["ohSleep"] = "aggressive"; i2.v["ohWakeThr"] = 500.0; i2.v["hxBusFps"] = 1300.0
        assertTrue(run(e2, i2, 0, 60_000).isEmpty())
        // Sleep off: nothing, whatever the numbers.
        val e3 = AlertRules.Engine(); val i3 = driving()
        i3.s["ohSleep"] = "off"; i3.v["ohWakeThr"] = 2000.0; i3.v["hxBusFps"] = 1300.0
        assertTrue(run(e3, i3, 0, 60_000).isEmpty())
    }

    @Test fun openHaldexLostWhileDriving() {
        val e = AlertRules.Engine(); val i = driving()
        run(e, i, 0, 5_000)
        i.s["oh"] = "no reply"
        assertTrue(run(e, i, 5_500, 14_500).isEmpty())       // 10 s grace for a slow reply
        assertEquals("ohLost", run(e, i, 15_000, 16_000).single().rule)
        // Never connected this drive: no alarm (OpenHaldex may just be switched off).
        val e2 = AlertRules.Engine(); val i2 = driving(); i2.s["oh"] = "no reply"
        assertTrue(run(e2, i2, 0, 60_000).isEmpty())
    }

    @Test fun openHaldexLostWhenParkedIsNotAnAlarm() {
        val e = AlertRules.Engine(); val i = driving()
        run(e, i, 0, 5_000)
        i.v.remove("rpm"); i.s["oh"] = "no reply"           // engine off: OpenHaldex may sleep, as it should
        assertTrue(run(e, i, 5_500, 60_000).isEmpty())
    }

    @Test fun haldexNotHeardOnlyWithTheEngineRunning() {
        val e = AlertRules.Engine(); val i = driving(); i.v["hxHaldexCan"] = 0.0
        assertEquals("ohNoHaldex", run(e, i, 0, 4_000).single().rule)
        val e2 = AlertRules.Engine(); val i2 = Fake().apply { s["oh"] = "connected"; v["hxHaldexCan"] = 0.0 }
        assertTrue(run(e2, i2, 0, 60_000).isEmpty())
    }

    @Test fun newHaldexCodeAgainstTheFirstCount() {
        val e = AlertRules.Engine(); val i = driving(); i.v["dtcHaldex"] = 10.0
        assertTrue(run(e, i, 0, 5_000).isEmpty())
        i.v["dtcHaldex"] = 11.0
        val r = run(e, i, 5_500, 6_000).single()
        assertEquals("hxNewDtc", r.rule); assertEquals(Level.WARN, r.level)
    }

    @Test fun expertReminderOnlyWhenAskedFor() {
        val e = AlertRules.Engine(); val i = driving(); i.v["hxMode"] = 5.0
        assertTrue(run(e, i, 0, 20 * 60_000L).isEmpty())
        val e2 = AlertRules.Engine(); val i2 = driving(); i2.v["hxMode"] = 5.0; i2.set["alertExpertMin"] = "15"
        val r = run(e2, i2, 1_000, 16 * 60_000L).single()   // real clocks never read 0
        assertEquals("expertLong", r.rule); assertEquals(Level.INFO, r.level); assertEquals(15 * 60_000L + 1_000, r.at)
    }

    @Test fun engineLimitsUntouchedWhenNormal() {
        val e = AlertRules.Engine(); val i = driving()
        i.v["coolant"] = 92.0; i.v["oil"] = 105.0; i.v["knockAvg"] = -0.5; i.v["boost"] = 1.9; i.v["clutchLoad"] = 30.0
        i.s["ohSleep"] = "on"; i.v["ohWakeThr"] = 500.0; i.v["hxBusFps"] = 1400.0; i.v["hxHaldexCan"] = 1.0; i.v["hxChassisCan"] = 1.0
        i.v["hxLimp"] = 0.0; i.v["hxWarnFault"] = 0.0; i.v["hxAwdLamp"] = 0.0; i.v["hxTempProt"] = 0.0
        assertTrue(run(e, i, 0, 10 * 60_000L).isEmpty())
        i.v["coolant"] = 112.0; i.v["boost"] = 2.2
        assertEquals(setOf("coolantHot", "overboost"), run(e, i, 600_500, 610_000).map { it.rule }.toSet())
    }

    @Test fun historySurvivesARestart() {
        val e = AlertRules.Engine(); val i = driving(); i.v["hxLimp"] = 1.0; i.v["hxTemp"] = 14.0
        run(e, i, 0, 3_000)
        val saved = JSONArray(e.history().map { it.json() })
        val back = (0 until saved.length()).mapNotNull { AlertRules.Entry.from(saved.getJSONObject(it)) }
        val e2 = AlertRules.Engine(history = back)
        val h = e2.history().single()
        assertEquals("Haldex in limp mode", h.title)
        assertEquals(14.0, h.values["hxTemp"]!!, 0.0)
        assertEquals(-1L, h.resolvedAt)                     // open when S1 Dash stopped: ended at an unknown time
        assertTrue(e2.current().isEmpty())
        // Still in limp after the restart: a new alert, numbered after the old ones.
        val again = run(e2, i, 100_000, 102_000).single()
        assertTrue(again.n > h.n)
        val active = JSONObject(e2.activeJson()).getJSONArray("active")
        assertEquals(1, active.length()); assertEquals("crit", active.getJSONObject(0).getString("level"))
    }

    @Test fun historyKeepsTheNewest() {
        val e = AlertRules.Engine(); val i = driving()
        var t = 0L
        repeat(AlertRules.KEEP + 20) {
            i.v["coolant"] = 115.0; run(e, i, t, t + 4_000)       // raised after 3 s
            i.v["coolant"] = 90.0; run(e, i, t + 4_500, t + 15_000) // resolved after 10 s quiet
            t += 15_500
        }
        assertEquals(AlertRules.KEEP, e.history().size)
        assertEquals((AlertRules.KEEP + 20).toLong(), e.history().last().n)
    }

    @Test fun busRateFromTheFrameCount() {
        val b = OpenHaldexSource.BusRate
        b.reset()
        assertNull(b.next(1000, 0))
        assertEquals(1300.0, b.next(2300, 1000)!!, 0.001)
        assertNull(b.next(2400, 1100))                      // too soon: wait for half a second's worth
        assertEquals(1400.0, b.next(3700, 2000)!!, 0.001)
        assertNull(b.next(50, 3000))                        // OpenHaldex restarted: start again
        assertEquals(1000.0, b.next(1050, 4000)!!, 0.001)
        b.reset()
    }
}
