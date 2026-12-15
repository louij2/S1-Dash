package com.louij2.s1dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AmapNavTest {
    private val frame = mapOf<String, Any?>("KEY_TYPE" to 10001, "TYPE" to 0, "NEW_ICON" to 3, "ICON" to 3, "SEG_REMAIN_DIS" to 350,
        "NEXT_ROAD_NAME" to "London Road", "ROUTE_REMAIN_DIS" to 8200, "ROUTE_REMAIN_TIME" to 720)
    private fun nav(x: Map<String, Any?>, mph: Boolean = false, now: Int = 18 * 60 + 30) = (AmapNav.read(x, mph, now) as AmapNav.Guidance).nav

    @Test fun aTurn() {
        val n = nav(frame)
        assertEquals("350 m", n.dist)
        assertEquals(350, n.meters)
        assertEquals("Turn right onto London Road", n.instruction)
        assertEquals("right", n.turn)
        assertEquals("18:42", n.eta)
        assertEquals("12 min · 8.2 km", n.remain)
    }

    @Test fun milesAndYards() {
        assertEquals("380 yd", nav(frame, mph = true).dist)
        assertEquals("0.5 mi", nav(frame + ("SEG_REMAIN_DIS" to 800), mph = true).dist)
        assertEquals("12 min · 5.1 mi", nav(frame, mph = true).remain)
    }

    @Test fun numbersAsText() {
        assertEquals(nav(frame), nav(frame.mapValues { it.value.toString() }))
    }

    @Test fun roundaboutsOnEitherSideOfTheRoad() {
        for (i in listOf(11, 12, 17, 18, 21, 28)) assertEquals("roundabout", nav(frame + ("NEW_ICON" to i)).turn)
        assertEquals("Roundabout, exit 2 onto London Road", nav(frame + ("NEW_ICON" to 17) + ("ROUNG_ABOUT_NUM" to 2)).instruction)
    }

    @Test fun olderVersionsHaveOnlyIcon() {
        assertEquals("left", nav(frame - "NEW_ICON" + ("ICON" to 2)).turn)
        assertEquals("left", nav(frame + ("NEW_ICON" to 0) + ("ICON" to 2)).turn)
    }

    @Test fun missingPartsStayEmpty() {
        val n = nav(mapOf("KEY_TYPE" to 10001, "NEW_ICON" to 9, "NEXT_ROAD_NAME" to "无名道路"))
        assertEquals("Continue", n.instruction)
        assertEquals("", n.dist)
        assertNull(n.meters)
        assertEquals("", n.eta)
        assertEquals("", n.remain)
    }

    @Test fun arrivalPastMidnight() {
        assertEquals("00:15", nav(frame + ("ROUTE_REMAIN_TIME" to 1800), now = 23 * 60 + 45).eta)
        assertEquals("1 h 30 min · 8.2 km", nav(frame + ("ROUTE_REMAIN_TIME" to 5400)).remain)
    }

    @Test fun theRouteEnds() {
        for (s in listOf(2, 9, 12)) assertEquals(AmapNav.End, AmapNav.read(mapOf("KEY_TYPE" to 10019, "EXTRA_STATE" to s), false, 0))
        assertNull(AmapNav.read(mapOf("KEY_TYPE" to 10019, "EXTRA_STATE" to 4), false, 0)) // only went to the background
    }

    @Test fun notTheRoute() {
        assertNull(AmapNav.read(frame + ("TYPE" to 2), false, 0)) // driving without a route
        assertNull(AmapNav.read(mapOf("KEY_TYPE" to 10046), false, 0))
        assertNull(AmapNav.read(mapOf("KEY_TYPE" to 10001), false, 0))
        assertNull(AmapNav.read(emptyMap(), false, 0))
    }
}
