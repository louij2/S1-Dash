package com.louij2.s1dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LogReplayTest {
    private val dash = """
        time_ms,rpm,boost,map,ambient,gear,ecuSpeed,mysteryColumn,hxMode
        0,800.000,-0.600,40.000,100.000,1.000,0.000,7,2.000
        100,1000.000,-0.400,60.000,100.000,2.000,10.000,7,
        200,3000.000,1.200,220.000,100.000,2.000,20.000,7,3.000
    """.trimIndent()

    @Test fun s1DashLog() {
        val l = LogReplay.parse(dash, "s1dash_x.csv")
        assertEquals("S1 Dash", l.format)
        assertEquals(listOf("rpm", "boost", "map", "ambient", "gear", "ecuSpeed", "hxMode"), l.keys)   // unknown column left out
        assertEquals(3, l.rows)
        assertEquals(200L, l.durationMs)
        val a = l.at(0)
        assertEquals(800.0, a["rpm"]!!, 1e-9)
        assertEquals(-0.6, a["boost"]!!, 1e-9)        // already the app's units: no conversion
        assertEquals(1.0, a["ambientBar"]!!, 1e-9)    // derived, like the ECU poller does
        val b = l.at(150)
        assertEquals(2000.0, b["rpm"]!!, 1e-9)        // halfway between rows
        assertEquals(2.0, b["gear"]!!, 1e-9)          // a step: never 2.5
        assertNull(b["hxMode"])                        // blank in that row stays blank
        assertEquals(3000.0, l.at(5000)["rpm"]!!, 1e-9)   // past the end: the last row
        assertEquals(800.0, l.at(-50)["rpm"]!!, 1e-9)
    }

    @Test fun s1DashKeysFromLogColumns() {
        val l = LogReplay.parse("time_ms,rpm,knock1,knock2,knock3,knock4,lambda,lambdaSp\n0,900,0,-1,-2,-1,0.9,0.85\n", dashKeys = DataHub.LOG_COLUMNS)
        val v = l.at(0)
        assertEquals(-1.0, v["knockAvg"]!!, 1e-9)
        assertEquals(0.05, v["lambdaDev"]!!, 1e-9)
        assertEquals(0.9 * 14.7, v["afr"]!!, 1e-9)
    }

    private val simos = "\uFEFFTime,GPS Latitude (),GPS Longitude (),Engine Speed (rpm),Boost (psi),MAP (kpa),MAP SP (kpa),Ambient Press (kpa)," +
        "Gear (),Vehicle Speed (km/hr),Knock Cyl 1 (°),Ign Avg (°),Coolant Temp (°C),Accel X (ms2),Calc HP (hp),SimosTools [R1.67:2000_0_0:00 00 00 ff]\r\n" +
        "15.200,52.1,-1.0,750.0,-11.0,22.1,22.0,98.2,0.0,0.0,0.0,5.0,80.0,0.1,10,0\r\n" +
        "15.300,52.1,-1.0,850.0,14.5,198.0,200.0,98.2,1.0,12.0,-1.5,6.0,81.0,0.1,10,0\r\n"

    @Test fun simosToolsLog() {
        val l = LogReplay.parse(simos, "simostools-2025_08_31-12_13_52.csv")
        assertEquals("SimosTools", l.format)
        assertEquals(listOf("rpm", "boost", "map", "mapSp", "ambient", "gear", "ecuSpeed", "knock1", "timing", "coolant"), l.keys)
        assertFalse(l.keys.any { it.startsWith("gps") })   // no location, ever
        assertEquals(listOf(0L, 100L), l.t.toList())      // seconds from the first row -> ms
        val v = l.at(100)
        assertEquals(850.0, v["rpm"]!!, 1e-9)
        assertEquals(14.5 * 0.0689475729, v["boost"]!!, 1e-6)  // old logs: psi -> bar
        assertEquals(12.0, v["ecuSpeed"]!!, 1e-9)
        assertEquals(-1.5, v["knock1"]!!, 1e-9)                  // negative = retard, as in the app
        assertEquals(-0.02, v["boostDev"]!!, 1e-9)               // derived: (MAP - MAP SP) / 100
        assertEquals(0.982, v["ambientBar"]!!, 1e-9)
        assertEquals(800.0, l.at(50)["rpm"]!!, 1e-9)
    }

    @Test fun simosBoostUnits() {
        fun boost(unit: String, x: String) = LogReplay.parse("Time,Boost ($unit)\n0,$x\n").at(0)["boost"]
        assertEquals(1.2, boost("bar", "1.2")!!, 1e-9)
        assertEquals(1.2, boost("hPa", "1200")!!, 1e-9)
        assertEquals(1.2, boost("kPa", "120")!!, 1e-9)
        try { LogReplay.parse("Time,Boost (inHg)\n0,3\n"); fail("unknown unit") } catch (e: LogReplay.NotALog) {}
        // MAP in hPa
        assertEquals(150.0, LogReplay.parse("Time,MAP (hPa)\n0,1500\n").at(0)["map"]!!, 1e-9)
    }

    @Test fun derivedBoostWhenTheLogHasNone() {
        val v = LogReplay.parse("Time,MAP (kpa),Ambient Press (kpa)\n0,250,100\n").at(0)
        assertEquals(1.5, v["boost"]!!, 1e-9)
    }

    @Test fun timeSteppingBackStaysInOrder() {
        val l = LogReplay.parse("Time,Engine Speed (rpm)\n10.0,1000\n10.5,1100\n10.2,1200\n11.0,1300\n")
        assertEquals(listOf(0L, 500L, 501L, 1000L), l.t.toList())
    }

    @Test fun headerSplit() {
        assertEquals("Engine Speed" to "rpm", LogReplay.splitHeader("Engine Speed (rpm)"))
        assertEquals("Gear" to "", LogReplay.splitHeader("Gear ()"))
        assertEquals("Time" to "", LogReplay.splitHeader("Time"))
    }

    @Test fun notALog() {
        for ((text, why) in listOf("" to "empty", "Time Stamp,ID,Data\n1,2,3\n" to "CAN dump", "date,value\n1,2\n" to "starts with",
            "time_ms,whatever\n0,1\n" to "No readings", "time_ms,rpm\n" to "No rows")) {
            try { LogReplay.parse(text); fail(why) } catch (e: LogReplay.NotALog) { assertTrue(e.message!!, e.message!!.contains(why)) }
        }
    }

    @Test fun clockTiming() {
        val c = ReplayClock(10_000)
        c.loop = false
        c.advance(1000)
        assertEquals(1000.0, c.posMs, 1e-9)
        c.speed = 4.0
        c.advance(1000)
        assertEquals(5000.0, c.posMs, 1e-9)
        c.speed = 3.0                           // only 0.5, 1, 2, 4
        assertEquals(2.0, c.speed, 1e-9)
        c.speed = 0.5
        c.advance(1000)
        assertEquals(5500.0, c.posMs, 1e-9)
        c.playing = false
        c.advance(1000)
        assertEquals(5500.0, c.posMs, 1e-9)    // paused: stays put
        c.playing = true
        c.speed = 4.0
        assertFalse(c.advance(5000))           // ran off the end, no loop: stops there
        assertEquals(10_000.0, c.posMs, 1e-9)
        assertFalse(c.playing)
        c.seek(-5.0); assertEquals(0.0, c.posMs, 1e-9)
        c.seek(1e9); assertEquals(10_000.0, c.posMs, 1e-9)
    }

    @Test fun clockLoops() {
        val c = ReplayClock(2000)
        assertTrue(c.loop)
        c.advance(2500)
        assertEquals(2000.0, c.posMs, 1e-9)    // holds the last reading a moment
        assertTrue(c.playing)
        c.advance(600)
        assertEquals(0.0, c.posMs, 1e-9)       // then from the top
        c.advance(300)
        assertEquals(300.0, c.posMs, 1e-9)
    }

    @Test fun guard() {
        assertNull(ReplayGuard.blocked(false, null))
        assertNull(ReplayGuard.blocked(false, 2.5))
        assertEquals("the car is moving", ReplayGuard.blocked(false, 3.5))
        assertEquals("the car is moving", ReplayGuard.blocked(true, 50.0))
        assertTrue(ReplayGuard.blocked(true, 0.0)!!.contains("ECU"))
        assertTrue(ReplayGuard.blocked(false, null, recording = true)!!.contains("recording"))
    }
}
