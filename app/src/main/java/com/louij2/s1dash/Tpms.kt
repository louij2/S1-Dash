package com.louij2.s1dash

import org.json.JSONArray
import org.json.JSONObject

/**
 * Tyre pressures and temperatures from a USB TPMS receiver (#982): the frames, the alerts and the
 * packet that carries them from the head unit to the dash. Free of Android, so it's unit tested.
 * Pressures are kPa above the atmosphere (what a tyre gauge reads), temperatures °C.
 */
object Tpms {
    const val FL = 0
    const val FR = 1
    const val RL = 2
    const val RR = 3
    val CODES = listOf("FL", "FR", "RL", "RR")
    val NAMES = listOf("front left", "front right", "rear left", "rear right")

    // Wheel.flags
    const val LOW_BATTERY = 1
    const val LEAK = 2        // the sensor or receiver itself says it's leaking
    const val NO_SIGNAL = 4   // the receiver says it lost the sensor

    /** One reading from the receiver. A frame with only [sensorId] (the receiver's ID answer) has no pressure. */
    data class Frame(
        val wheel: Int, val kPa: Double?, val tempC: Double?,
        val lowBattery: Boolean = false, val leak: Boolean = false, val noSignal: Boolean = false,
        val sensorId: String? = null,
    ) {
        val flags get() = (if (lowBattery) LOW_BATTERY else 0) or (if (leak) LEAK else 0) or (if (noSignal) NO_SIGNAL else 0)
    }

    /** What's known of one wheel: the last reading and when it came ([at], ms). */
    data class Wheel(val kPa: Double?, val tempC: Double?, val flags: Int, val at: Long, val id: String? = null)

    /** Merges a frame into what's known of its wheel. An ID-only frame keeps the last reading. */
    fun merge(old: Wheel?, f: Frame, now: Long): Wheel =
        if (f.kPa == null) (old ?: Wheel(null, null, 0, 0)).copy(id = f.sensorId ?: old?.id)
        else Wheel(f.kPa, f.tempC, f.flags, now, f.sensorId ?: old?.id)

    /**
     * Sensors moved to other corners (tyres rotated): display position i shows receiver position
     * swap(mode)[i]. "fr" front <-> rear, "lr" left <-> right, "x" crossed.
     */
    fun swap(mode: String): IntArray = when (mode) {
        "fr" -> intArrayOf(RL, RR, FL, FR)
        "lr" -> intArrayOf(FR, FL, RR, RL)
        "x" -> intArrayOf(RR, RL, FR, FL)
        else -> intArrayOf(FL, FR, RL, RR)
    }

    fun <T> swapped(raw: List<T>, mode: String): List<T> = swap(mode).map { raw[it] }

    // ---------------- the link: head unit -> dash ----------------
    /**
     * The "tpms" part of a SensorLink packet (JSON v1, UDP 47811): receiver positions, not swapped,
     * so each screen applies its own wheel swap. {"FL":[kPa, °C, flags, age ms, "id"], ...};
     * a wheel never heard from is left out, an unknown value is null.
     */
    fun linkJson(raw: List<Wheel?>, now: Long): JSONObject {
        val o = JSONObject()
        raw.forEachIndexed { i, w ->
            if (w == null || w.kPa == null) return@forEachIndexed
            o.put(CODES[i], JSONArray().put(round1(w.kPa)).put(w.tempC?.let { round1(it) } ?: JSONObject.NULL)
                .put(w.flags).put((now - w.at).coerceAtLeast(0)).put(w.id ?: JSONObject.NULL))
        }
        return o
    }

    /** The other side of [linkJson]: wheels stamped with this device's clock. Bad entries are skipped. */
    fun fromLinkJson(o: JSONObject, now: Long): List<Wheel?> = CODES.map { c ->
        val a = o.optJSONArray(c) ?: return@map null
        try {
            val kPa = a.getDouble(0)
            if (kPa.isNaN() || kPa < 0 || kPa > 1000) return@map null
            val age = a.optLong(3, 0).coerceIn(0, 24 * 3600_000L)
            Wheel(kPa, if (a.isNull(1)) null else a.getDouble(1), a.optInt(2, 0), now - age, if (a.isNull(4)) null else a.optString(4))
        } catch (_: Exception) { null }
    }

    private fun round1(x: Double) = Math.round(x * 10) / 10.0

    // ---------------- alerts ----------------
    data class Alert(val code: String, val wheel: Int, val level: Int, val text: String)

    const val LOW_WARN = 0.90       // of the target (cold) pressure: 10 % down
    const val LOW_ALARM = 0.80      // 20 % down, where the EU's TPMS rule (UN R141) wants a warning
    const val HIGH = 1.30           // hot tyres gain 10-15 %; 30 % over is too much air
    const val HOT_C = 85.0
    const val FAST_LEAK_KPA_MIN = 20.0  // 0.2 bar a minute
    const val LEAK_MIN_DROP = 10.0      // kPa, three of the receiver's steps
    const val LOST_MS = 10 * 60_000L
    const val MOVING_KMH = 20.0
    const val STALE_MS = 60 * 60_000L   // older readings are not judged (a parked car's sensors go quiet)

    /**
     * Low, very low, high, hot, fast leak (more than 0.2 bar a minute), the sensor's own leak and
     * battery flags, and a sensor that went quiet while driving. Each alert stays 10 s after its
     * cause goes, so it doesn't flicker on a threshold.
     */
    class Watch(
        private val start: Long,
        private val fmtP: (Double) -> String = { "%.2f bar".format(it / 100) },
        private val fmtT: (Double) -> String = { "%.0f °C".format(it) },
    ) {
        private val history = Array(4) { ArrayDeque<Pair<Long, Double>>() }
        private val lastAt = LongArray(4)
        private val raised = HashMap<String, Pair<Long, Alert>>()
        private var movingSince: Long? = null
        private var lastMoving = 0L

        /** [wheels] in display positions, [frontKPa] / [rearKPa] the cold targets, [kmh] null when unknown. */
        fun update(now: Long, wheels: List<Wheel?>, frontKPa: Double, rearKPa: Double, kmh: Double?): List<Alert> {
            if (kmh != null) {
                if (kmh >= MOVING_KMH) { if (movingSince == null) movingSince = now; lastMoving = now }
                else if (kmh < 5 && now - lastMoving > 60_000) movingSince = null
            }
            val found = ArrayList<Alert>()
            for (i in 0..3) {
                val w = wheels[i]
                val name = NAMES[i]
                val tgt = if (i < 2) frontKPa else rearKPa
                if (w?.kPa != null && w.at != lastAt[i]) {
                    lastAt[i] = w.at
                    val h = history[i]
                    h.addLast(w.at to w.kPa)
                    while (h.isNotEmpty() && w.at - h.first().first > 3 * 60_000) h.removeFirst()
                }
                val moving = movingSince?.let { now - it >= 3 * 60_000 } == true
                val seen = w?.at?.takeIf { it > 0 } ?: start
                if ((w != null && w.flags and NO_SIGNAL != 0) || (moving && now - seen > LOST_MS)) {
                    found += Alert("lost", i, 1, "Tyre $name: no signal from its sensor")
                }
                if (w?.kPa == null || now - w.at > STALE_MS) continue
                val p = w.kPa
                val rate = leakRate(history[i])
                when {
                    rate != null && rate > FAST_LEAK_KPA_MIN -> found += Alert("leak", i, 2, "Tyre $name losing air fast: ${fmtP(p)}, stop safely")
                    w.flags and LEAK != 0 -> found += Alert("leak", i, 2, "Tyre $name leaking: ${fmtP(p)}, stop safely")
                }
                if (tgt > 0) when {
                    p < tgt * LOW_ALARM -> found += Alert("vlow", i, 2, "Tyre $name very low: ${fmtP(p)}, set ${fmtP(tgt)}")
                    p < tgt * LOW_WARN -> found += Alert("low", i, 1, "Tyre $name low: ${fmtP(p)}, set ${fmtP(tgt)}")
                    p > tgt * HIGH -> found += Alert("high", i, 1, "Tyre $name high: ${fmtP(p)}, set ${fmtP(tgt)}")
                }
                if (w.tempC != null && w.tempC > HOT_C) found += Alert("hot", i, 2, "Tyre $name hot: ${fmtT(w.tempC)}")
                if (w.flags and LOW_BATTERY != 0) found += Alert("battery", i, 1, "Tyre $name: sensor battery low")
            }
            for (a in found) raised[a.code + a.wheel] = now to a
            raised.entries.removeAll { now - it.value.first > 10_000 }
            return raised.values.map { it.second }.sortedWith(compareByDescending<Alert> { it.level }.thenBy { ORDER.indexOf(it.code) }.thenBy { it.wheel })
        }

        /**
         * kPa lost per minute over the last 3 minutes (readings at least 20 s apart), or null. A drop
         * under [LEAK_MIN_DROP] doesn't count: the receiver reads in 3.44 kPa steps, and two steps of
         * jitter 20 s apart would look like 20 kPa a minute.
         */
        private fun leakRate(h: ArrayDeque<Pair<Long, Double>>): Double? {
            if (h.size < 2) return null
            val (t1, p1) = h.last()
            val first = h.firstOrNull { t1 - it.first >= 20_000 } ?: return null
            if (first.second - p1 < LEAK_MIN_DROP) return null
            return (first.second - p1) / ((t1 - first.first) / 60_000.0)
        }
    }

    private val ORDER = listOf("leak", "vlow", "hot", "low", "high", "lost", "battery")

    /** 0 fine, 1 warning, 2 alarm for each display position. */
    fun states(alerts: List<Alert>): IntArray {
        val s = IntArray(4)
        for (a in alerts) if (a.level > s[a.wheel]) s[a.wheel] = a.level
        return s
    }
}

/** Turns the bytes off the receiver's serial port into frames. Bytes come in any chunks. */
interface TpmsDecoder {
    val name: String
    /** Frames dropped for a bad checksum since the start. */
    val bad: Int
    fun feed(data: ByteArray, len: Int = data.size): List<Tpms.Frame>
}

/**
 * UNCONFIRMED: replace once the real APK is decoded. This is the commonest framing of the cheap
 * USB TPMS receivers sold with a generic Android app, as read by two open-source projects:
 *   - github.com/cedricp/USB-TPMS (tpms.py): 19200 baud, frames 55 AA len ..., XOR checksum
 *   - github.com/SamSkjord/TPMS (tpms_lib/__init__.py), "based on reverse engineering of the Android app"
 * A frame is 55 AA, a length byte (the whole frame, header and checksum included), the body, and a
 * checksum: frame[0] XOR frame[1] ... XOR frame[len - 2].
 *   len 8, a tyre: [3] position (00 FL, 01 FR, 10 RL, 11 RR, 05 spare), [4] pressure x 3.44 kPa,
 *          [5] temperature + 50 °C, [6] flags: 08 leaking, 10 sensor battery low, 20 or 80 no signal
 *          (the two projects disagree on the bit). SamSkjord also takes 20 kPa off pressures over 50
 *          "per the Android app"; cedricp doesn't, nor do we until the real app says so.
 *   len 9, a sensor ID: [3] position 1-4, [4..7] the ID.
 * Other lengths (pairing, heartbeat answers) are skipped. The spare is ignored.
 */
class GenericTpmsDecoder : TpmsDecoder {
    override val name = "generic 55 AA (unconfirmed)"
    override var bad = 0
        private set
    private val buf = ByteArray(512)
    private var n = 0

    override fun feed(data: ByteArray, len: Int): List<Tpms.Frame> {
        val out = ArrayList<Tpms.Frame>()
        var i = 0
        while (i < len) {
            val take = minOf(len - i, buf.size - n)
            System.arraycopy(data, i, buf, n, take)
            n += take; i += take
            parse(out)
            if (n == buf.size) drop(1) // garbage that never makes a frame
        }
        return out
    }

    private fun u(i: Int) = buf[i].toInt() and 0xFF

    private fun parse(out: MutableList<Tpms.Frame>) {
        while (n >= 3) {
            if (u(0) != 0x55 || u(1) != 0xAA) { drop(1); continue }
            val len = u(2)
            if (len < MIN_LEN || len > MAX_LEN) { drop(1); continue }
            if (n < len) return
            var cc = u(0)
            for (k in 1 until len - 1) cc = cc xor u(k)
            if (cc != u(len - 1)) { bad++; drop(1); continue } // a false start inside the stream: resync one byte on
            decode(len)?.let { out += it }
            drop(len)
        }
    }

    private fun decode(len: Int): Tpms.Frame? = when (len) {
        8 -> POS[u(3)]?.let { w ->
            val f = u(6)
            Tpms.Frame(w, u(4) * KPA_PER_COUNT, (u(5) - 50).toDouble(),
                lowBattery = f and 0x10 != 0, leak = f and 0x08 != 0, noSignal = f and 0xA0 != 0)
        }
        9 -> if (u(3) in 1..4) Tpms.Frame(u(3) - 1, null, null, sensorId = (4..7).joinToString("") { "%02X".format(u(it)) }) else null
        else -> null
    }

    private fun drop(k: Int) {
        System.arraycopy(buf, k, buf, 0, n - k)
        n -= k
    }

    companion object {
        const val KPA_PER_COUNT = 3.44
        private const val MIN_LEN = 5
        private const val MAX_LEN = 32
        private val POS = mapOf(0x00 to Tpms.FL, 0x01 to Tpms.FR, 0x10 to Tpms.RL, 0x11 to Tpms.RR)
        val POS_CODE = intArrayOf(0x00, 0x01, 0x10, 0x11)

        /** A tyre frame as the receiver would send it (for the simulator and the tests). */
        fun stateFrame(wheel: Int, kPa: Double, tempC: Double, flags: Int = 0): ByteArray {
            val f = intArrayOf(0x55, 0xAA, 8, POS_CODE[wheel], Math.round(kPa / KPA_PER_COUNT).toInt().coerceIn(0, 255),
                (Math.round(tempC) + 50).toInt().coerceIn(0, 255), flags, 0)
            f[7] = checksum(f)
            return ByteArray(f.size) { f[it].toByte() }
        }

        fun idFrame(wheel: Int, id: Long): ByteArray {
            val f = intArrayOf(0x55, 0xAA, 9, wheel + 1, (id shr 24 and 0xFF).toInt(), (id shr 16 and 0xFF).toInt(), (id shr 8 and 0xFF).toInt(), (id and 0xFF).toInt(), 0)
            f[8] = checksum(f)
            return ByteArray(f.size) { f[it].toByte() }
        }

        fun checksum(f: IntArray): Int {
            var cc = f[0]
            for (k in 1 until f[2] - 1) cc = cc xor f[k]
            return cc and 0xFF
        }
    }
}

/**
 * Made-up but plausible tyres for the demo and the "Simulated" source: four sensors sending every
 * few seconds, warming up as you drive, the rear right with a slow leak and the rear left's sensor
 * battery running low. It makes the receiver's bytes, so the decoder and everything after it run
 * as they would with the real thing.
 */
class TpmsSim(private val frontKPa: Double = 230.0, private val rearKPa: Double = 220.0) {
    private var next = LongArray(4) { it * 1500L }
    private var idsSent = false

    /** The bytes the receiver would have sent between the last call and [tMs] (ms since the start). */
    fun bytes(tMs: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        if (!idsSent) { idsSent = true; for (w in 0..3) out.write(GenericTpmsDecoder.idFrame(w, 0x1A2B3C00L + w)) }
        for (w in 0..3) {
            if (tMs < next[w]) continue
            next[w] = tMs + 6000 + w * 700
            val r = reading(w, tMs)
            out.write(GenericTpmsDecoder.stateFrame(w, r.first, r.second, if (w == Tpms.RL) 0x10 else 0))
        }
        return out.toByteArray()
    }

    /** (kPa, °C) for a wheel at [tMs]. */
    fun reading(w: Int, tMs: Long): Pair<Double, Double> {
        val min = tMs / 60_000.0
        val warm = 1 - Math.exp(-min / 8)            // tyres warm over the first ~20 minutes
        val temp = 14 + warm * (if (w < 2) 22 else 18) + w
        val base = if (w < 2) frontKPa else rearKPa
        var p = base * (1 + 0.1 * warm) + (w % 2) * 2
        if (w == Tpms.RR) p = 190 + 0.1 * warm * 200 - 0.8 * min   // the slow puncture: low from the start, slowly worse
        return p.coerceAtLeast(0.0) to temp
    }
}
