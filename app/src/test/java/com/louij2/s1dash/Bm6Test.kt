package com.louij2.s1dash

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Bm6Test {
    private fun h(s: String) = Bm6.hex(s.replace(" ", ""))

    @Test fun encryptsEachBlockOnItsOwn() {
        // Identical plaintext blocks give identical ciphertext: no chaining (the reference's tell-tale).
        val c = Bm6.encrypt(Bm6.KEY, ByteArray(32))
        assertArrayEquals(c.copyOfRange(0, 16), c.copyOfRange(16, 32))
        assertArrayEquals(ByteArray(32), Bm6.decrypt(Bm6.KEY, c))
    }

    @Test fun shortCommandsArePaddedToABlock() {
        val c = Bm6.encrypt(Bm6.KEY, Bm6.LIVE)
        assertEquals(16, c.size)
        assertArrayEquals(h("d1550700000000000000000000000000"), Bm6.decrypt(Bm6.KEY, c))
    }

    @Test fun refusesTheLockCommand() {
        try { Bm6.encrypt(Bm6.KEY, h("d1550211")); throw AssertionError("sent LOCK") } catch (_: IllegalArgumentException) {}
        Bm6.encrypt(Bm6.KEY, h("d1550200")) // unlock is fine to build (S1 Dash doesn't need it)
    }

    @Test fun batteryTypeCommand() {
        assertArrayEquals(h("d1550802"), Bm6.batteryType(Bm6.BATTERY_TYPES.getValue("agm")))
        assertArrayEquals(h("d155080200000000000000000000000000".take(32)), Bm6.decrypt(Bm6.KEY, Bm6.encrypt(Bm6.KEY, Bm6.batteryType(2))))
    }

    @Test fun bm7KeyDiffersInTheLastByte() {
        assertEquals(0x40, Bm6.KEY_BM7[15].toInt())
        assertEquals(Bm6.KEY.take(15), Bm6.KEY_BM7.take(15))
        val frame = h("d1550700190264055600000000020000")
        assertFalse(Bm6.plausible(Bm6.decrypt(Bm6.KEY, Bm6.encrypt(Bm6.KEY_BM7, frame))))
        assertTrue(Bm6.plausible(Bm6.decrypt(Bm6.KEY_BM7, Bm6.encrypt(Bm6.KEY_BM7, frame))))
    }

    @Test fun liveFrameFromTheReference() {
        // d1 55 07 | 00 | 19 | 02 | 64 | 05 56 ...: +25 °C, charging, 100 %, 13.66 V
        val l = Bm6.live(h("d1550700190264055600000000020000"))!!
        assertEquals(13.66, l.volts, 0.001)
        assertEquals(25, l.tempC)
        assertEquals(100, l.soc)
        assertTrue(l.charging)
    }

    @Test fun negativeTemperature() {
        assertEquals(-5, Bm6.live(h("d1550701050164050000000000020000"))!!.tempC)
    }

    @Test fun acknowledgementIsNotAZeroVoltReading() {
        assertNull(Bm6.live(h("d15507ff000000000000000000000000")))
        assertNull(Bm6.live(h("d1550100000000000000000000000000")))
    }

    @Test fun historyRecordFromTheReference() {
        val r = Bm6.record(h("52e64180"), 0)!!
        assertEquals(13.26, r.volts, 0.001)
        assertEquals(100, r.soc)
        assertEquals(24, r.tempC)
        assertEquals(0, r.flags)
        assertNull(Bm6.record(h("00000000"), 0))
        assertEquals(4, Bm6.record(h("4e2501a4"), 0)!!.flags)
    }

    @Test fun historyRequestIsHalfOpenBigEndian() {
        assertArrayEquals(h("d15505 000000 001f40"), Bm6.history(0, 8000))
        assertArrayEquals(h("d15505 001f3f 003e7f"), Bm6.history(7999, 15999))
    }

    @Test fun historyCountComesFromTheTerminatorNotThePadding() {
        val r = Bm6.HistoryReader()
        assertTrue(r.feed(h("d15505000300000000000000000000ff")))
        // One packet: 3 records, then zero padding that would read as 37 more.
        val pkt = ByteArray(160)
        h("52e64180 52d64180 00000000").copyInto(pkt)
        assertTrue(r.feed(pkt))
        assertFalse(r.done)
        assertTrue(r.feed(h("fffefe00" + "0015" + "00000000000000000000"))) // 4*3+9 = 21 = 0x15
        assertTrue(r.done)
        assertEquals(3, r.records.size)
        assertEquals(13.26, r.records[0]!!.volts, 0.001)
        assertEquals(13.25, r.records[1]!!.volts, 0.001)
        assertNull(r.records[2]) // the sensor's own empty record
        assertFalse(r.broken)
    }

    @Test fun historyWithNothingAccumulated() {
        val r = Bm6.HistoryReader()
        r.feed(h("fefefe00000000000000000000000000"))
        r.feed(h("fffefe00000c00000000000000000000"))
        assertTrue(r.done)
        assertTrue(r.records.isEmpty())
    }

    @Test fun historyCutShortIsMarkedBroken() {
        val r = Bm6.HistoryReader()
        val pkt = ByteArray(8); h("52e6418052d64180").copyInto(pkt)
        r.feed(pkt)
        r.feed(h("fffefe00" + "0019" + "00000000000000000000")) // promises 4
        assertTrue(r.broken)
        assertEquals(2, r.records.size)
    }

    @Test fun liveFramesDuringHistoryArentHistory() {
        val r = Bm6.HistoryReader()
        assertFalse(r.feed(h("d1550700190264055600000000020000")))
    }

    @Test fun crankCurveLayoutFromTheReference() {
        // d1 55 03 | 01 | 0433 (10.75 V) | 0d66 | 1cb6 (7350 x 2 min) | ff ff fe | samples 3 hex digits each | ff fe fe
        val samples = listOf(1232, 1232, 1075, 1081, 1180, 1140)
        val body = "d15503" + "01" + "0433" + "0d66" + "1cb6" + "fffffe" +
            samples.joinToString("") { "%03x".format(it) } + "fffefe"
        val padded = body.padEnd((body.length + 31) / 32 * 32, '0')
        val packets = listOf(h("d15503ff000000000000000000000000")) + padded.chunked(32).map { h(it) }
        val c = Bm6.crank(packets)!!
        assertEquals(10.75, c.minVolts, 0.001)
        assertEquals(14700, c.ageMinutes)
        assertEquals(samples.map { it / 100.0 }, c.samples)
    }

    @Test fun crankAlreadyCollectedIsNothing() {
        assertNull(Bm6.crank(listOf(h("d15503ff000000000000000000000000"))))
        assertNull(Bm6.crank(emptyList()))
    }
}
