package com.louij2.s1dash

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TpmsTest {
    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    // ---------------- decoder ----------------
    @Test fun decodesATyreFrame() {
        // 55 AA 08 10 40 46 10 cc: rear left, 64 x 3.44 = 220.16 kPa, 70 - 50 = 20 °C, sensor battery low
        val f = GenericTpmsDecoder.stateFrame(Tpms.RL, 220.0, 20.0, 0x10)
        assertEquals("55 AA 08 10 40 46 10", f.take(7).joinToString(" ") { "%02X".format(it) })
        val out = GenericTpmsDecoder().feed(f)
        assertEquals(1, out.size)
        val x = out[0]
        assertEquals(Tpms.RL, x.wheel)
        assertEquals(220.16, x.kPa!!, 1e-9)
        assertEquals(20.0, x.tempC!!, 1e-9)
        assertTrue(x.lowBattery); assertFalse(x.leak); assertFalse(x.noSignal)
    }

    @Test fun checksumIsXorOfAllButTheLast() {
        // cedricp/USB-TPMS: the query-ID command 55 AA 06 07 00 cc
        val f = intArrayOf(0x55, 0xAA, 0x06, 0x07, 0x00, 0)
        assertEquals(0x55 xor 0xAA xor 0x06 xor 0x07, GenericTpmsDecoder.checksum(f))
    }

    @Test fun flagsAndPositions() {
        val d = GenericTpmsDecoder()
        val all = d.feed(GenericTpmsDecoder.stateFrame(Tpms.FL, 230.0, 25.0, 0x08) + GenericTpmsDecoder.stateFrame(Tpms.FR, 230.0, 25.0, 0x80) +
            GenericTpmsDecoder.stateFrame(Tpms.RR, 230.0, 25.0, 0x20))
        assertEquals(listOf(Tpms.FL, Tpms.FR, Tpms.RR), all.map { it.wheel })
        assertTrue(all[0].leak)
        assertTrue(all[1].noSignal)
        assertTrue(all[2].noSignal)
    }

    @Test fun badChecksumIsDroppedAndCounted() {
        val d = GenericTpmsDecoder()
        val f = GenericTpmsDecoder.stateFrame(Tpms.FL, 230.0, 25.0)
        f[7] = (f[7] + 1).toByte()
        assertTrue(d.feed(f).isEmpty())
        assertEquals(1, d.bad)
        assertEquals(1, d.feed(GenericTpmsDecoder.stateFrame(Tpms.FR, 230.0, 25.0)).size) // and the next good one still comes
    }

    @Test fun framesSplitAcrossReads() {
        val d = GenericTpmsDecoder()
        val f = GenericTpmsDecoder.stateFrame(Tpms.FR, 240.0, 30.0)
        assertTrue(d.feed(f.copyOfRange(0, 1)).isEmpty())
        assertTrue(d.feed(f.copyOfRange(1, 3)).isEmpty())
        assertTrue(d.feed(f.copyOfRange(3, 7)).isEmpty())
        val out = d.feed(f.copyOfRange(7, 8))
        assertEquals(1, out.size)
        assertEquals(Tpms.FR, out[0].wheel)
    }

    @Test fun framesMergedInOneReadWithJunkBetween() {
        val d = GenericTpmsDecoder()
        val a = GenericTpmsDecoder.stateFrame(Tpms.FL, 230.0, 21.0)
        val b = GenericTpmsDecoder.idFrame(Tpms.RR, 0x0A0B0C0DL)
        val c = GenericTpmsDecoder.stateFrame(Tpms.RL, 210.0, 22.0)
        val ack = bytes(0x55, 0xAA, 0x06, 0x18, 0x00, 0x55 xor 0xAA xor 0x06 xor 0x18) // a pairing answer: skipped
        val stream = bytes(0x00, 0x55, 0x13) + a + bytes(0xFF, 0x55) + ack + b + c
        // in 3-byte reads
        val out = ArrayList<Tpms.Frame>()
        var i = 0
        while (i < stream.size) { val k = minOf(3, stream.size - i); out += d.feed(stream.copyOfRange(i, i + k), k); i += k }
        assertEquals(3, out.size)
        assertEquals(Tpms.FL, out[0].wheel)
        assertEquals(Tpms.RR, out[1].wheel); assertNull(out[1].kPa); assertEquals("0A0B0C0D", out[1].sensorId)
        assertEquals(Tpms.RL, out[2].wheel)
        assertEquals(0, d.bad)
    }

    @Test fun aFalseHeaderInsideAFrameResyncs() {
        val d = GenericTpmsDecoder()
        // pressure byte 0x55 followed by temperature 0xAA looks like a header mid-frame
        val f = GenericTpmsDecoder.stateFrame(Tpms.FL, 0x55 * 3.44, 0xAA - 50.0)
        val out = d.feed(bytes(0x55, 0xAA) + f) // a stray header first
        assertEquals(1, out.size)
        assertEquals(0x55 * 3.44, out[0].kPa!!, 1e-9)
    }

    @Test fun lenLongerThanTheBufferIsSkipped() {
        val d = GenericTpmsDecoder()
        assertTrue(d.feed(bytes(0x55, 0xAA, 0xF0, 1, 2, 3)).isEmpty())
        assertEquals(1, d.feed(GenericTpmsDecoder.stateFrame(Tpms.FL, 230.0, 21.0)).size)
    }

    @Test fun anIdFrameKeepsTheReading() {
        val w = Tpms.merge(null, Tpms.Frame(Tpms.FL, 230.0, 20.0), 1000)
        val w2 = Tpms.merge(w, Tpms.Frame(Tpms.FL, null, null, sensorId = "ABCD"), 2000)
        assertEquals(230.0, w2.kPa!!, 0.0); assertEquals(1000L, w2.at); assertEquals("ABCD", w2.id)
        val w3 = Tpms.merge(w2, Tpms.Frame(Tpms.FL, 228.0, 21.0), 3000)
        assertEquals("ABCD", w3.id); assertEquals(3000L, w3.at)
    }

    @Test fun simulatorGoesThroughTheDecoder() {
        val sim = TpmsSim()
        val d = GenericTpmsDecoder()
        val seen = HashSet<Int>()
        var t = 0L
        while (t <= 12_000) { d.feed(sim.bytes(t)).filter { it.kPa != null }.forEach { seen += it.wheel }; t += 1000 }
        assertEquals(setOf(0, 1, 2, 3), seen)
        assertEquals(0, d.bad)
        // the rear right is the slow puncture: below the others and falling over half an hour
        assertTrue(sim.reading(Tpms.RR, 0).first < sim.reading(Tpms.RL, 0).first - 20)
        assertTrue(sim.reading(Tpms.RR, 60 * 60_000).first < sim.reading(Tpms.RR, 20 * 60_000).first)
    }

    // ---------------- swap ----------------
    @Test fun swaps() {
        val raw = listOf("fl", "fr", "rl", "rr")
        assertEquals(raw, Tpms.swapped(raw, "none"))
        assertEquals(listOf("rl", "rr", "fl", "fr"), Tpms.swapped(raw, "fr"))
        assertEquals(listOf("fr", "fl", "rr", "rl"), Tpms.swapped(raw, "lr"))
        assertEquals(listOf("rr", "rl", "fr", "fl"), Tpms.swapped(raw, "x"))
        for (m in listOf("fr", "lr", "x")) assertEquals(raw, Tpms.swapped(Tpms.swapped(raw, m), m)) // each undoes itself
    }

    // ---------------- link packet ----------------
    @Test fun linkRoundTrip() {
        val raw = listOf(Tpms.Wheel(230.16, 21.0, 0, 9_000, "1A2B3C00"), null, Tpms.Wheel(205.4, null, Tpms.LOW_BATTERY, 4_000), Tpms.Wheel(null, null, 0, 0, "ID"))
        val o = Tpms.linkJson(raw, 10_000)
        assertEquals(setOf("FL", "RL"), o.keySet())
        assertEquals("""[230.2,21,0,1000,"1A2B3C00"]""", o.getJSONArray("FL").toString())
        assertEquals("""[205.4,null,1,6000,null]""", o.getJSONArray("RL").toString())
        // through a JSON v1 packet as SensorLink sends it, read on another unit whose clock says 50 000
        val pkt = JSONObject().put("v", 1).put("id", "abcd1234").put("src", "head unit").put("t", 10_000).put("tpms", o).toString()
        val back = Tpms.fromLinkJson(JSONObject(pkt).getJSONObject("tpms"), 50_000)
        assertEquals(230.2, back[0]!!.kPa!!, 1e-9); assertEquals(49_000L, back[0]!!.at); assertEquals("1A2B3C00", back[0]!!.id)
        assertNull(back[1])
        assertNull(back[2]!!.tempC); assertEquals(Tpms.LOW_BATTERY, back[2]!!.flags); assertEquals(44_000L, back[2]!!.at)
        assertNull(back[3])
        assertTrue(pkt.length < 1024) // SensorLink's receive buffer
    }

    @Test fun badLinkEntriesAreSkipped() {
        val o = JSONObject("""{"FL":["x"],"FR":[-5,20,0,0,null],"RL":[230,20,0,-100,null],"RR":"no"}""")
        val w = Tpms.fromLinkJson(o, 1000)
        assertNull(w[0]); assertNull(w[1]); assertNull(w[3])
        assertEquals(1000L, w[2]!!.at) // a negative age is taken as now
    }

    // ---------------- alerts ----------------
    private fun wheels(p: Double, t: Double = 25.0, at: Long, flags: Int = 0) = List(4) { Tpms.Wheel(p, t, flags, at) }
    private fun codes(a: List<Tpms.Alert>) = a.map { it.code + Tpms.CODES[it.wheel] }

    @Test fun fineTyresNoAlerts() {
        val w = Tpms.Watch(0)
        assertTrue(w.update(1000, wheels(232.0, at = 1000), 230.0, 220.0, 50.0).isEmpty())
    }

    @Test fun lowAndVeryLow() {
        val w = Tpms.Watch(0)
        val ws = listOf(Tpms.Wheel(230.0, 20.0, 0, 1000), Tpms.Wheel(205.0, 20.0, 0, 1000), Tpms.Wheel(175.0, 20.0, 0, 1000), Tpms.Wheel(220.0, 20.0, 0, 1000))
        val a = w.update(1000, ws, 230.0, 220.0, 0.0)
        assertEquals(listOf("vlowRL", "lowFR"), codes(a)) // worst first
        assertEquals(2, a[0].level); assertEquals(1, a[1].level)
        assertEquals("Tyre rear left very low: 1.75 bar, set 2.20 bar", a[0].text)
        assertEquals(listOf(0, 1, 2, 0), Tpms.states(a).toList())
    }

    @Test fun highHotAndSensorFlags() {
        val w = Tpms.Watch(0)
        val ws = listOf(Tpms.Wheel(310.0, 30.0, 0, 1000), Tpms.Wheel(235.0, 92.0, 0, 1000), Tpms.Wheel(220.0, 20.0, Tpms.LOW_BATTERY, 1000), Tpms.Wheel(220.0, 20.0, Tpms.LEAK, 1000))
        val a = w.update(1000, ws, 230.0, 220.0, 0.0)
        assertEquals(listOf("leakRR", "hotFR", "highFL", "batteryRL"), codes(a))
    }

    @Test fun fastLeakButNotASlowOne() {
        val w = Tpms.Watch(0)
        // slow: 2 kPa a minute
        var t = 0L
        for (i in 0..6) { t = i * 30_000L; assertTrue(w.update(t, wheels(232.0 - i, at = t), 230.0, 220.0, 60.0).none { it.code == "leak" }) }
        // fast on the front left: 30 kPa a minute, still above the low line at first
        val w2 = Tpms.Watch(0)
        val start = 1_000_000L
        assertTrue(w2.update(start, listOf(Tpms.Wheel(250.0, 25.0, 0, start)) + wheels(230.0, at = start).drop(1), 230.0, 220.0, 60.0).isEmpty())
        val t2 = start + 30_000
        val a = w2.update(t2, listOf(Tpms.Wheel(235.0, 25.0, 0, t2)) + wheels(230.0, at = t2).drop(1), 230.0, 220.0, 60.0)
        assertEquals(listOf("leakFL"), codes(a))
        assertEquals(2, a[0].level)
    }

    @Test fun stepJitterIsNotALeak() {
        val w = Tpms.Watch(0)
        // two of the receiver's 3.44 kPa steps down in 20 s is "20.6 kPa a minute", but only 6.9 kPa
        var t = 0L
        for (p in listOf(230.0 * 1, 226.6, 223.1, 226.6, 230.0, 223.1)) {
            assertTrue(w.update(t, listOf(Tpms.Wheel(p, 25.0, 0, t)) + wheels(230.0, at = t).drop(1), 230.0, 220.0, 60.0).none { it.code == "leak" })
            t += 10_000
        }
    }

    @Test fun lostOnlyWhileDriving() {
        val w = Tpms.Watch(0)
        val seen = List(4) { i -> if (i == Tpms.RR) Tpms.Wheel(220.0, 20.0, 0, 0) else null }
        // parked an hour: quiet sensors are normal
        assertTrue(w.update(60 * 60_000L, seen, 230.0, 220.0, 0.0).none { it.code == "lost" })
        // driving: after 3 minutes on the move, everything not heard from in 10 minutes is lost
        val t0 = 61 * 60_000L
        assertTrue(w.update(t0, seen, 230.0, 220.0, 80.0).none { it.code == "lost" })
        val a = w.update(t0 + 3 * 60_000, seen, 230.0, 220.0, 80.0)
        assertEquals(setOf("lostFL", "lostFR", "lostRL", "lostRR"), codes(a).filter { it.startsWith("lost") }.toSet())
        // speed unknown: no change in what's judged
        assertTrue(w.update(t0 + 4 * 60_000, seen, 230.0, 220.0, null).any { it.code == "lost" })
    }

    @Test fun theReceiverSaysNoSignal() {
        val w = Tpms.Watch(0)
        val a = w.update(1000, wheels(230.0, at = 1000, flags = Tpms.NO_SIGNAL), 230.0, 220.0, null)
        assertEquals(4, a.count { it.code == "lost" })
    }

    @Test fun alertHoldsTenSecondsThenClears() {
        val w = Tpms.Watch(0)
        assertEquals(1, w.update(0, listOf(Tpms.Wheel(200.0, 20.0, 0, 0)) + wheels(230.0, at = 0).drop(1), 230.0, 220.0, 0.0).size)
        val ok = wheels(230.0, at = 5_000)
        assertEquals(1, w.update(5_000, ok, 230.0, 220.0, 0.0).size)
        assertEquals(1, w.update(10_000, ok, 230.0, 220.0, 0.0).size)
        assertTrue(w.update(10_001, ok, 230.0, 220.0, 0.0).isEmpty())
    }

    @Test fun staleReadingsAreNotJudged() {
        val w = Tpms.Watch(0)
        val now = 2 * 60 * 60_000L
        assertTrue(w.update(now, wheels(150.0, at = 0), 230.0, 220.0, 0.0).isEmpty())
    }

    @Test fun pressureUnitsInTheText() {
        val w = Tpms.Watch(0, { "%.1f psi".format(it * 0.145038) })
        val a = w.update(0, listOf(Tpms.Wheel(200.0, 20.0, 0, 0)) + wheels(230.0, at = 0).drop(1), 230.0, 220.0, 0.0)
        assertEquals("Tyre front left low: 29.0 psi, set 33.4 psi", a[0].text)
    }
}

class TpmsChipListTest {
    /** The code's chip list and device_filter.xml must stay the same list. */
    @org.junit.Test fun chipListMatchesDeviceFilter() {
        val xml = java.io.File("src/main/res/xml/device_filter.xml").readText()
        val inXml = Regex("""vendor-id="(\d+)" product-id="(\d+)"""").findAll(xml).map { it.groupValues[1].toInt() to it.groupValues[2].toInt() }.toSet()
        org.junit.Assert.assertEquals(inXml, TpmsUsbSource.RECEIVER_CHIPS)
    }

    @Test fun tyresHaveTheirOwnUnitPsiByDefault() {
        // UK gauges read psi; boost and the other pressures stay in bar (#982).
        assertEquals("psi", DataHub.DEFAULTS["unitTyre"])
        assertEquals("bar", DataHub.DEFAULTS["unitPressure"])
        assertEquals("1", DataHub.DEFAULTS["perfTyres"])
    }
}
