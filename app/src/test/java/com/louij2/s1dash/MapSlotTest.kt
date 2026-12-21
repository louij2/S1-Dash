package com.louij2.s1dash

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapSlotTest {
    private fun hex(s: String) = s.split(" ").map { it.toInt(16).toByte() }.toByteArray()

    @Test fun tableLikeSimosTools() {
        // 3E 32, table address, count 11, then [len addr] x2 and the closing 0
        assertArrayEquals(hex("3e 32 b0 01 e7 00 00 0b 01 d0 00 f8 01 01 d0 00 f8 06 00"), MapSlot.table(d = MapSlot.Dialect.SWITCH))
        assertArrayEquals(hex("3e 33 b0 01 e7 00"), MapSlot.read(MapSlot.Dialect.SWITCH))
    }

    @Test fun standaloneHslDialect() {
        // BinToolz SL HSL v1.1 (VW_Flash "HSL" mode): same table and address, 3E 02 to write, 3E 04 ... FF FF to read
        val d = MapSlot.Dialect.STANDALONE
        assertArrayEquals(hex("3e 02 b0 01 e7 00 00 0b 01 d0 00 f8 01 01 d0 00 f8 06 00"), MapSlot.table(d = d))
        assertArrayEquals(hex("3e 04 b0 01 e7 00 ff ff"), MapSlot.read(d))
        assertTrue(MapSlot.tableTaken(hex("7e 00 0b"), MapSlot.table(d = d)))
        assertTrue(MapSlot.wrongDialect(hex("7f 3e 12")))
        assertFalse(MapSlot.wrongDialect(hex("7f 3e 31")))
        assertFalse(MapSlot.wrongDialect(hex("7f 22 12")))
        assertFalse(MapSlot.wrongDialect(null))
        assertEquals(MapSlot.Dialect.SWITCH, d.other())
    }

    @Test fun onlySafeSubFunctions() {
        // the standalone patch's 3E 10 leaves the running program: nothing S1 Dash builds may use another sub-function
        for (d in MapSlot.Dialect.values()) {
            val reqs = listOf(MapSlot.table(d = d), MapSlot.read(d)) + HslChannels.frames(d)
            for (r in reqs) assertTrue(r[1] in MapSlot.SAFE_SUBS)
        }
        assertFalse(0x10.toByte() in MapSlot.SAFE_SUBS)
    }

    @Test fun tableReply() {
        val req = MapSlot.table()
        assertTrue(MapSlot.tableTaken(hex("7e 00 0b"), req))
        assertFalse(MapSlot.tableTaken(hex("7f 3e 11"), req))   // no HSL: service not supported
        assertFalse(MapSlot.tableTaken(null, req))
    }

    @Test fun readReply() {
        assertEquals(2 to 2, MapSlot.parse(hex("7e 02 02")))
        assertEquals(0 to 3, MapSlot.parse(hex("7e 00 03")))
        assertNull(MapSlot.parse(hex("7f 3e 31")))
        assertNull(MapSlot.parse(hex("7e 01")))
    }

    @Test fun slotNumbers() {
        assertEquals(1, MapSlot.slot(0, 0))
        assertEquals(6, MapSlot.slot(5, 0))
        assertNull(MapSlot.slot(6, 0))
        assertEquals(1, MapSlot.slot(1, 1))
        assertNull(MapSlot.slot(0, 1))
    }

    @Test fun describesTheEcuAnswer() {
        assertEquals("no reply", MapSlot.describe(null))
        assertEquals("ECU refused 3E (NRC 12)", MapSlot.describe(byteArrayOf(0x7F, 0x3E, 0x12)))
        assertEquals("reply 7E 00 0B", MapSlot.describe(byteArrayOf(0x7E, 0x00, 0x0B)))
        // the H65 table: F801 + F806, 1 byte each = 11 table bytes, so the ECU must answer 7E 00 0B
        val req = MapSlot.table()
        assertEquals(11, req.size - 8)
        assertTrue(MapSlot.tableTaken(byteArrayOf(0x7E, 0x00, 0x0B), req))
    }

    @Test fun peakStartsAgainOnANewMap() {
        assertTrue(MapSlot.newMap(1, 4))
        assertFalse(MapSlot.newMap(4, 4))
        assertFalse(MapSlot.newMap(null, 4))   // first read after start: keep what's there
        assertFalse(MapSlot.newMap(4, null))   // a read that didn't give a slot
    }
}
