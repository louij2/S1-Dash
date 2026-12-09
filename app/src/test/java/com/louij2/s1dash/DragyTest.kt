package com.louij2.s1dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DragyTest {
    @Test fun linesAcrossNotifications() {
        val r = Dragy.Lines()
        assertEquals(emptyList<String>(), r.feed("@,,,,,0,00".toByteArray()))
        assertEquals(listOf("@,,,,,0,00,99.99,"), r.feed(",99.99,\r\n@,1".toByteArray()))
        assertEquals(listOf("@,12"), r.feed("2\r\n".toByteArray()))
    }

    @Test fun noFixLineAsCapturedIndoors() {
        val f = Dragy.fixOf("@,,,,,0,00,99.99,")!!
        assertFalse(f.ok); assertEquals(0, f.sats)
        assertNull(Dragy.fixOf("garbage"))
    }

    @Test fun names() {
        assertTrue(Dragy.isDragyName("DRGUS-090A9D"))
        assertTrue(Dragy.isDragyName("Dragy Pro"))
        assertFalse(Dragy.isDragyName("BM6"))
        assertFalse(Dragy.isDragyName(null))
    }
}
