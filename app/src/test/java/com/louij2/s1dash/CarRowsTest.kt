package com.louij2.s1dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarRowsTest {
    private fun live(vararg v: Pair<String, Double>, status: String? = "connected", oh: String? = "connected", units: CarRows.Units = CarRows.Units()) =
        CarRows.live({ mapOf(*v)[it] }, status, oh, units)
    private fun List<CarRows.Row>.of(key: String) = first { it.id == "v:$key" }

    @Test fun showsValuesWithUnits() {
        val r = live("boost" to 1.274, "oil" to 92.4)
        assertEquals("Boost", r.of("boost").title)
        assertEquals("1.27 bar", r.of("boost").subtitle)
        assertEquals("92°C", r.of("oil").subtitle)
        assertEquals("1.27", r.of("boost").tile!!.big)
    }

    @Test fun followsTheUnitSettings() {
        val r = live("boost" to 1.0, "oil" to 100.0, units = CarRows.Units("psi", "F"))
        assertEquals("14.5 psi", r.of("boost").subtitle)
        assertEquals("212°F", r.of("oil").subtitle)
    }

    @Test fun negativeBoostUsesAProperMinus() {
        assertEquals("−0.68 bar", live("boost" to -0.68).of("boost").subtitle)
    }

    @Test fun missingValuesSayWhy() {
        val r = live(status = "no adapter", oh = "no reply")
        assertEquals("ECU: no adapter", r.of("boost").subtitle)
        assertEquals("OpenHaldex: no reply", r.of("hxClutchTemp").subtitle)
        assertNull(r.of("boost").tile!!.frac)
        assertEquals("no reading", live().of("boost").subtitle)
    }

    @Test fun hotValuesColourTheDial() {
        assertEquals(CarRows.Tile.ALARM, live("oil" to 131.0).of("oil").tile!!.level)
        assertEquals(CarRows.Tile.WARN, live("knockAvg" to -2.0).of("knockAvg").tile!!.level)
        assertEquals(CarRows.Tile.OK, live("coolant" to 90.0).of("coolant").tile!!.level)
    }

    @Test fun arcFollowsTheReading() {
        assertEquals(0.5, live("hxLock" to 50.0).of("hxLock").tile!!.frac!!, 0.001)
        assertEquals(0.0, live("boost" to -3.0).of("boost").tile!!.frac!!, 0.001)
        assertEquals(0.24, live("knockAvg" to -1.45).of("knockAvg").tile!!.frac!!, 0.001)
    }

    @Test fun warningsComeFirst() {
        assertEquals("Clutch slipping", live("clutchWarn" to 1.0, "clutchSlip" to 8.0)[0].title)
        assertEquals("Clutch hot", live("clutchLoad" to 95.0)[0].title)
        assertEquals("Oil hot", live("oil" to 131.0)[0].title)
        assertEquals("Coolant hot", live("coolant" to 111.0)[0].title)
        assertEquals("Boost", live("oil" to 100.0, "coolant" to 90.0, "clutchLoad" to 20.0)[0].title)
    }

    @Test fun groupsStayTogether() {
        val groups = live().map { it.group }
        assertEquals(groups.distinct(), groups.zipWithNext().filter { it.first != it.second }.map { it.second }.let { listOf(groups[0]) + it })
    }

    @Test fun statusIsShown() {
        assertEquals("no adapter", live(status = "no adapter").first { it.id == "s:ecu" }.subtitle)
    }

    @Test fun rowsCompareEqualSoUnchangedListsAreNotResent() {
        assertEquals(live("oil" to 92.2), live("oil" to 91.9))
    }

    @Test fun engineTabListsTheRest() {
        val e = CarRows.engine({ mapOf("timing" to 12.5, "fpDi" to 200.0)[it] }, CarRows.Units("psi"))
        assertEquals("12.5°", e.first { it.id == "e:timing" }.subtitle)
        assertEquals("2901 psi", e.first { it.id == "e:fpDi" }.subtitle)
        assertEquals("--", e.first { it.id == "e:gear" }.subtitle)
    }

    @Test fun modeIdsRoundTripAndRejectNonsense() {
        CarRows.MODES.indices.forEach { assertEquals(it, CarRows.modeFrom(CarRows.modeId(it))) }
        assertNull(CarRows.modeFrom("v:boost"))
        assertNull(CarRows.modeFrom("mode:9"))
        assertNull(CarRows.modeFrom("mode:x"))
        assertNull(CarRows.modeFrom(null))
    }

    @Test fun activeModeIsMarked() {
        val r = CarRows.modes(2, "connected")
        assertEquals(6, r.size)
        assertEquals("active", r[2].subtitle)
        assertEquals(CarRows.Tile.SELECTED, r[2].tile!!.level)
        assertEquals("50:50", r[2].tile!!.big)
        assertFalse(r[1].subtitle.contains("active"))
        assertTrue(r[0].subtitle.contains("connected"))
    }
}
