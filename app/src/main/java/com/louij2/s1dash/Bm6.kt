package com.louij2.s1dash

import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The Leagend BM6 battery monitor's BLE protocol. Kept free of Android so it can be tested.
 * Reference: github.com/antonkostryukov/bm6-ble-protocol (read off real sensors and the vendor
 * app); the live frame also matches github.com/JeffWDH/bm6-battery-monitor.
 *
 * Service FFF0, write FFF3, notify FFF4. Every 16-byte block is AES-128 encrypted on its own
 * (CBC with a zero IV and no chaining between blocks), so long replies are decrypted block by block.
 */
object Bm6 {
    val KEY = hex("6c656167656e64fffe30313030303039")              // "leagend" FF FE "0100009"
    val KEY_BM7 = KEY.copyOf().also { it[15] = 0x40 }               // rebadged BM7 / Ancel units

    val VERSION = hex("d15501")
    val CRANK = hex("d15503")
    val LIVE = hex("d15507")
    /** The vendor app's "lock" command. What it does, and whether unlock undoes it, isn't known: never send it. */
    private val LOCK = hex("d1550211")

    /**
     * Battery type, as the vendor app sets it: 1 lead-acid, 2 AGM, 5 lithium (their built-in
     * charge tables). The custom-table codes (3, 4, 6, 7) need two packets and aren't offered.
     */
    val BATTERY_TYPES = mapOf("lead" to 1, "agm" to 2, "lithium" to 5)
    fun batteryType(code: Int): ByteArray = byteArrayOf(0xd1.toByte(), 0x55, 0x08, code.toByte())

    /** Records [start, end) of the history, index 0 = newest, one record every 2 minutes. */
    fun history(start: Int, end: Int): ByteArray = byteArrayOf(0xd1.toByte(), 0x55, 0x05,
        0, (start shr 8).toByte(), start.toByte(), 0, (end shr 8).toByte(), end.toByte())

    /** A page this size keeps the reply's 16-bit length (4 x records + 9) in range. */
    const val HISTORY_PAGE = 8000
    const val RECORD_SECONDS = 120L

    fun encrypt(key: ByteArray, cmd: ByteArray): ByteArray {
        require(!(cmd.size >= 4 && cmd.copyOf(4).contentEquals(LOCK))) { "BM6 lock command refused" }
        return blocks(Cipher.ENCRYPT_MODE, key, cmd.copyOf(((cmd.size + 15) / 16).coerceAtLeast(1) * 16))
    }

    fun decrypt(key: ByteArray, data: ByteArray): ByteArray = blocks(Cipher.DECRYPT_MODE, key, data.copyOf(data.size / 16 * 16))

    private fun blocks(mode: Int, key: ByteArray, data: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/CBC/NoPadding")
        val k = SecretKeySpec(key, "AES")
        val out = ByteArray(data.size)
        for (i in data.indices step 16) {
            c.init(mode, k, IvParameterSpec(ByteArray(16)))
            c.doFinal(data, i, 16, out, i)
        }
        return out
    }

    /** A reply decrypted with the right key starts d1 55, or is one of the history markers. */
    fun plausible(p: ByteArray): Boolean = p.size >= 4 && (
        (u(p[0]) == 0xd1 && u(p[1]) == 0x55) || (u(p[0]) == 0xff && u(p[1]) == 0xfe && u(p[2]) == 0xfe) ||
            (u(p[0]) == 0xfe && u(p[1]) == 0xfe && u(p[2]) == 0xfe))

    // ---------------- 07: live, streamed about once a second after one request ----------------
    data class Live(val volts: Double, val tempC: Int, val soc: Int, val status: Int) {
        val charging get() = status == 2
    }

    /** A live frame, or null: not one, or byte 3 = ff (the acknowledgement, all zeros: not a 0 V battery). */
    fun live(p: ByteArray): Live? {
        if (p.size < 9 || u(p[0]) != 0xd1 || u(p[1]) != 0x55 || u(p[2]) != 0x07 || u(p[3]) == 0xff) return null
        val v = (((u(p[7]) and 0x0f) shl 8) or u(p[8])) / 100.0
        if (v <= 0.0) return null
        return Live(v, if (u(p[3]) == 1) -u(p[4]) else u(p[4]), u(p[6]), u(p[5]))
    }

    // ---------------- 05: history ----------------
    /** Flags 2 / 4 the vendor app calls start / stop: the sensor saw a voltage step, it knows nothing of the engine. */
    data class Record(val volts: Double, val soc: Int, val tempC: Int, val flags: Int)

    /** 12 bits volts/100, 8 bits SoC, 8 bits °C, 4 bits flags. An all-zero record is real but empty: null. */
    fun record(b: ByteArray, off: Int): Record? {
        val x = (u(b[off]).toLong() shl 24) or (u(b[off + 1]).toLong() shl 16) or (u(b[off + 2]).toLong() shl 8) or u(b[off + 3]).toLong()
        if (x == 0L) return null
        return Record(((x shr 20) and 0xfff) / 100.0, ((x shr 12) and 0xff).toInt(), ((x shr 4) and 0xff).toInt(), (x and 0xf).toInt())
    }

    /**
     * Collects one history reply: an acknowledgement (d1 55 05 + count), packets of up to 40
     * records (the last zero-padded), then ff fe fe 00 LL LL with LL = 4 x returned + 9. The count
     * comes from the terminator, never from the bytes, or the padding reads as zero records.
     */
    class HistoryReader {
        private val bytes = java.io.ByteArrayOutputStream()
        var done = false
            private set
        /** Records in this reply, index 0 = newest; null entries are the sensor's empty records. */
        var records: List<Record?> = emptyList()
            private set
        var broken = false
            private set

        /** Feeds one decrypted notification. Returns true if it belonged to the history reply. */
        fun feed(p: ByteArray): Boolean {
            if (done || p.size < 4) return false
            val a = u(p[0]); val b = u(p[1]); val c = u(p[2])
            if (a == 0xd1 && b == 0x55) return c == 0x05 // acknowledgement; other d1 55 frames aren't ours
            if (a == 0xfe && b == 0xfe && c == 0xfe) return true // "no records" marker; its terminator follows
            if (a == 0xff && b == 0xfe && c == 0xfe && u(p[3]) == 0 && p.size >= 6) {
                val len = (u(p[4]) shl 8) or u(p[5])
                val n = ((len - 9) / 4).coerceAtLeast(0)
                val raw = bytes.toByteArray()
                if (raw.size < n * 4) broken = true
                records = (0 until minOf(n, raw.size / 4)).map { record(raw, it * 4) }
                done = true
                return true
            }
            bytes.write(p)
            return true
        }
    }

    // ---------------- 03: the last start's voltage curve ----------------
    /** The sensor hands this out once; S1 Dash is the only one asking, so it keeps it. */
    data class Crank(val minVolts: Double, val ageMinutes: Int, val samples: List<Double>)

    /** Decrypted notifications after d15503 (in order). Null when there was nothing (only the ff ack). */
    fun crank(packets: List<ByteArray>): Crank? {
        val hex = packets.filterNot { it.size >= 4 && u(it[0]) == 0xd1 && u(it[1]) == 0x55 && u(it[2]) == 0x03 && u(it[3]) == 0xff }
            .joinToString("") { toHex(it) }
        if (!hex.startsWith("d15503") || hex.length < 26) return null
        if (hex.substring(20, 26) != "fffffe") return null
        val min = hex.substring(8, 12).toInt(16) / 100.0
        val age = hex.substring(16, 20).toInt(16) * 2
        val samples = ArrayList<Double>()
        var i = 26
        while (i + 3 <= hex.length) {
            val s = hex.substring(i, i + 3)
            if (s == "fff") break // the ff fe fe end mark
            samples += s.toInt(16) / 100.0
            i += 3
        }
        return if (samples.isEmpty()) null else Crank(min, age, samples)
    }

    // ---------------- helpers ----------------
    private fun u(b: Byte) = b.toInt() and 0xff
    fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    fun toHex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
}
