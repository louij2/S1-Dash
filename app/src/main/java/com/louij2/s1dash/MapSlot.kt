package com.louij2.s1dash

/**
 * The ECU switch patch's map slot, read through the HSL patch's RAM logger (service 0x3E), the same
 * route SimosTools' "Mode 3E" logging uses (its UDSlog.kt):
 *
 * - `3E 32 B0 01 E7 00 <count:2> <table>` puts a list of RAM addresses into HSL's table; each entry is
 *   <length:1> <address:4>, and a 0 ends the list. Reply `7E 00 <count low byte>`.
 * - `3E 33 B0 01 E7 00` reads them all back: `7E <values>`, each little-endian.
 *
 * Two bytes are read (found in the patch's code): 0xD000F801 = the ACTIVE slot,
 * 0xD000F806 = what the stalk menu has selected before it commits. The slot number is the raw value
 * + 1 by default (0 = slot 1; the patch's rev-needle readout is 1,000 rpm x (value + 1)); a setting
 * flips that if the car shows otherwise. Read-only: the table is HSL's own logging buffer.
 */
object MapSlot {
    const val TABLE = 0xB001E700L
    const val ACTIVE = 0xD000F801L
    const val MENU = 0xD000F806L

    fun table(addrs: List<Long> = listOf(ACTIVE, MENU)): ByteArray {
        val t = ArrayList<Byte>()
        addrs.forEach { a -> t.add(1); for (s in intArrayOf(24, 16, 8, 0)) t.add((a shr s).toByte()) }
        t.add(0)
        return byteArrayOf(0x3E, 0x32) + be4(TABLE) + byteArrayOf((t.size shr 8).toByte(), t.size.toByte()) + t.toByteArray()
    }

    val READ: ByteArray = byteArrayOf(0x3E, 0x33) + be4(TABLE)

    /** The table write was taken: `7E 00 <size of the table>`. */
    fun tableTaken(r: ByteArray?, req: ByteArray): Boolean {
        val size = req.size - 8
        return r != null && r.size >= 3 && r[0] == 0x7E.toByte() && r[1] == 0.toByte() && r[2] == size.toByte()
    }

    /** (active, menu) raw bytes from a read reply, or null. */
    fun parse(r: ByteArray?): Pair<Int, Int>? {
        if (r == null || r.size < 3 || r[0] != 0x7E.toByte()) return null
        return (r[1].toInt() and 0xFF) to (r[2].toInt() and 0xFF)
    }

    /** The ECU's answer in plain words, for the status line and the Test button. */
    fun describe(r: ByteArray?): String = when {
        r == null || r.isEmpty() -> "no reply"
        r[0] == 0x7F.toByte() && r.size >= 3 -> String.format("ECU refused 3E (NRC %02X)", r[2].toInt() and 0xFF)
        else -> "reply " + r.take(8).joinToString(" ") { String.format("%02X", it.toInt() and 0xFF) } + if (r.size > 8) " …" else ""
    }

    /** Slot 1-6 from the raw byte, or null when it's outside what the patch has. */
    fun slot(raw: Int, base: Int): Int? = (raw - base + 1).takeIf { it in 1..6 }

    private fun be4(v: Long) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())
}
