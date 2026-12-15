package com.louij2.s1dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NavParseTest {
    @Test fun googleMapsStyleDistanceTitle() {
        val n = NavParse.parse("300 m", "Turn right onto London Road", "12 min · 8.2 km · 18:42 ETA")!!
        assertEquals("300 m", n.dist)
        assertEquals(300, n.meters)
        assertEquals("Turn right onto London Road", n.instruction)
        assertEquals("18:42", n.eta)
        assertEquals("12 min · 8.2 km", n.remain)
        assertEquals("right", n.turn)
    }

    @Test fun milesAndYards() {
        assertEquals(402, NavParse.parse("0.25 mi", "Keep left at the fork", null)!!.meters)
        assertEquals("slight-left", NavParse.parse("0.25 mi", "Keep left at the fork", null)!!.turn)
        assertEquals(91, NavParse.parse("100 yd", "Turn left", null)!!.meters)
    }

    @Test fun commaDecimalAndKm() {
        assertEquals(1200, NavParse.parse("1,2 km", "Take the 2nd exit at the roundabout", null)!!.meters)
        assertEquals("roundabout", NavParse.parse("1,2 km", "Take the 2nd exit at the roundabout", null)!!.turn)
    }

    @Test fun distanceLeadingTheText() {
        val n = NavParse.parse("Waze", "200 m Turn left onto High St", "ETA 9:05 pm")!!
        assertEquals(200, n.meters)
        assertEquals("Turn left onto High St", n.instruction)
        assertEquals("9:05 pm", n.eta)
        assertEquals("left", n.turn)
    }

    @Test fun noDistanceStillGivesTheInstruction() {
        val n = NavParse.parse("Head north on A3", "towards Guildford", null)!!
        assertNull(n.meters)
        assertEquals("Head north on A3 · towards Guildford", n.instruction)
        assertEquals("straight", n.turn)
    }

    @Test fun roadNumbersArentDistances() {
        // "A3" or "M25" mustn't read as metres.
        assertNull(NavParse.parse("Continue on M25", "", null)!!.meters)
    }

    @Test fun arrivalAndUturn() {
        assertEquals("arrive", NavParse.parse("50 m", "Your destination is on the right", null)!!.turn)
        assertEquals("uturn", NavParse.parse("100 m", "Make a U-turn", null)!!.turn)
    }

    @Test fun emptyIsNothing() {
        assertNull(NavParse.parse("", "", "18:00"))
        assertNull(NavParse.parse(null, null, null))
    }

    @Test fun noBreakSpacesAsMapsWriteThem() {
        val n = NavParse.parse("300\u00A0m", "Turn right onto London Road", "12\u202Fmin · 8.2\u00A0km · 18:42")!!
        assertEquals(300, n.meters)
        assertEquals("300 m", n.dist)
        assertEquals("12\u202Fmin · 8.2\u00A0km", n.remain)
        assertEquals("18:42", n.eta)
    }

    @Test fun distanceInsideTheSentence() {
        val n = NavParse.parse("Turn left in 300 m onto High St", "", null)!!
        assertEquals(300, n.meters)
        assertEquals("Turn left onto High St", n.instruction)
        assertEquals("left", n.turn)
    }

    @Test fun fractionsOfAMile() {
        assertEquals(402, NavParse.parse("¼ mi", "Turn left", null)!!.meters)
        assertEquals(2414, NavParse.parse("1½ mi", "Keep right", null)!!.meters)
    }

    @Test fun chineseWording() {
        val n = NavParse.parse("300米后左转", "进入人民路", "剩余5.2公里 10分钟 预计12:30到达")!!
        assertEquals(300, n.meters)
        assertEquals("左转", n.instruction)
        assertEquals("left", n.turn)
        assertEquals("12:30", n.eta)
        assertEquals("10分钟 · 5.2公里", n.remain)
        val r = NavParse.parse("高德地图", "前方1.2公里右转进入人民路", null)!!
        assertEquals(1200, r.meters)
        assertEquals("right", r.turn)
        assertEquals("uturn", NavParse.parse("50米", "左转掉头", null)!!.turn)
        assertEquals("roundabout", NavParse.parse("50米", "进入环岛", null)!!.turn)
        assertEquals("arrive", NavParse.parse("50米", "到达目的地", null)!!.turn)
    }

    @Test fun chineseDistanceToTheEndIsntTheTurn() {
        assertNull(NavParse.parse("高德地图", "剩余5.2公里 10分钟", null)!!.meters)
        assertNull(NavParse.parse("高德地图", "剩余 5.2公里", null)!!.meters)
    }
}
