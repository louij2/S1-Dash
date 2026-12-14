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
        assertArrayEquals(hex("3e 32 b0 01 e7 00 00 0b 01 d0 00 f8 01 01 d0 00 f8 06 00"), MapSlot.table())
        assertArrayEquals(hex("3e 33 b0 01 e7 00"), MapSlot.READ)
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
}
