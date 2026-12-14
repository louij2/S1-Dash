package com.louij2.s1dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EcuInfoTest {
    /** One F15B entry as SimosTools writes it: YY MM DD (BCD), ASW CRC8, CAL id (4 chars), CRC8, then a spare byte. */
    private fun entry(y: Int, m: Int, d: Int, asw: Int, cal: String, check: Int): ByteArray {
        fun bcd(v: Int) = (((v / 10) shl 4) or (v % 10)).toByte()
        return byteArrayOf(bcd(y), bcd(m), bcd(d), asw.toByte()) + cal.toByteArray(Charsets.ISO_8859_1) + byteArrayOf(check.toByte(), 0)
    }

    @Test fun readsTheFlashRecordNewestFirst() {
        val rec = entry(26, 11, 13, 0xC4, "SC8H", 0x0E) + entry(26, 12, 14, 0x3F, "V02C", 0xA1) + ByteArray(10) + ByteArray(10) { 0xFF.toByte() }
        val f = EcuInfo.parseFlashLog(rec)
        assertEquals(2, f.size)                       // empty (00) and unused (FF) blocks left out
        assertEquals("2026-12-14", f[0].date); assertEquals(0x3F, f[0].asw); assertEquals("V02C", f[0].cal)
        assertEquals("2026-11-13", f[1].date)
    }

    @Test fun hexAndTextHelpers() {
        assertEquals(listOf<Byte>(0x26, 0x12), EcuInfo.hex("2612")!!.toList())
        assertNull(EcuInfo.hex("")); assertNull(EcuInfo.hex(null))
        assertEquals("8X0906259", EcuInfo.text("8X0906259  \u0000".toByteArray(Charsets.ISO_8859_1)))
        assertTrue(EcuInfo.parseFlashLog(null).isEmpty())
    }
}
