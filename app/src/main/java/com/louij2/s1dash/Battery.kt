package com.louij2.s1dash

import kotlin.math.max

/** Battery history and alerts from the BM6 (with the ECU and OpenHaldex voltages as a second opinion). Free of Android. */
object Battery {
    data class Sample(val at: Long, val volts: Double, val soc: Int, val tempC: Int, val flags: Int)

    /**
     * Adds one history read to what's stored. Record k of the read was taken k x 2 min before
     * [readAt] (epoch seconds); empty records are skipped. Stored samples from the time the read
     * covers are replaced by it, older ones kept. Returns samples oldest first, at most [keepDays].
     */
    fun merge(stored: List<Sample>, read: List<Bm6.Record?>, readAt: Long, keepDays: Int = 35): List<Sample> {
        val fresh = read.mapIndexedNotNull { k, r -> r?.let { Sample(readAt - k * Bm6.RECORD_SECONDS, it.volts, it.soc, it.tempC, it.flags) } }
        if (read.isEmpty()) return stored
        val from = readAt - (read.size - 1) * Bm6.RECORD_SECONDS - Bm6.RECORD_SECONDS / 2
        val cutoff = readAt - keepDays * 86400L
        return (stored.filter { it.at < from } + fresh.sortedBy { it.at }).filter { it.at >= cutoff }
    }

    /** How many records to ask for: everything since the last read, plus a little overlap. */
    fun recordsToRead(lastReadAt: Long?, now: Long): Int =
        if (lastReadAt == null) Bm6.HISTORY_PAGE
        else ((now - lastReadAt) / Bm6.RECORD_SECONDS + 5).toInt().coerceIn(30, Bm6.HISTORY_PAGE)

    data class Rest(val from: Long, val to: Long, val volts: Double, val minVolts: Double, val ongoing: Boolean) {
        val hours get() = (to - from) / 3600.0
    }

    const val CHARGING_V = 13.2
    const val PARKED_MIN_S = 3 * 3600L

    /**
     * The last time the car stood parked for at least 3 h (no charging voltage), and the voltage
     * at the end of it: the "morning resting voltage" (12.6 V or more is a healthy battery).
     */
    fun lastRest(samples: List<Sample>): Rest? {
        var end = samples.size - 1
        while (end >= 0) {
            while (end >= 0 && samples[end].volts >= CHARGING_V) end--
            if (end < 0) return null
            var start = end
            while (start > 0 && samples[start - 1].volts < CHARGING_V && samples[start].at - samples[start - 1].at <= 3 * Bm6.RECORD_SECONDS) start--
            if (samples[end].at - samples[start].at >= PARKED_MIN_S) {
                val part = samples.subList(start, end + 1)
                return Rest(samples[start].at, samples[end].at, samples[end].volts, part.minOf { it.volts }, end == samples.size - 1)
            }
            end = start - 1
        }
        return null
    }

    /** At most [n] points, keeping each bucket's lowest value (a dip mustn't vanish in a small chart). */
    fun thin(values: List<Double>, n: Int): List<Double> {
        if (values.size <= n) return values
        val step = values.size.toDouble() / n
        return (0 until n).map { i -> values.subList((i * step).toInt(), minOf(values.size, ((i + 1) * step).toInt()).coerceAtLeast((i * step).toInt() + 1)).min() }
    }

    // ---------------- alerts ----------------
    data class Alert(val code: String, val level: Int, val text: String)

    const val HIGH_V = 15.0
    const val LOW_OFF_V = 11.8
    const val SAG_RUNNING_V = 13.0
    const val WEAK_CRANK_V = 9.6

    /**
     * Over-voltage (a failing regulator), low voltage parked, not charging while running. Each
     * must hold for a while, and a second sensor (ECU battery, OpenHaldex's Haldex supply) that
     * plainly disagrees turns an alarm into a "check the sensor" note.
     */
    class Watch(private val now: () -> Long) {
        private val since = HashMap<String, Long>()
        private var current: Alert? = null
        private var clearSince = 0L

        fun update(bm: Double?, ecu: Double?, haldex: Double?, rpm: Double?): Alert? {
            val others = listOfNotNull(ecu, haldex)
            val v = bm ?: ecu
            val src = if (bm != null) "Battery" else "ECU battery"
            val running = if (rpm != null) rpm > 400 else (v != null && v >= CHARGING_V)
            val t = now()
            fun held(code: String, cond: Boolean, ms: Long): Boolean {
                if (!cond) { since.remove(code); return false }
                val s = since.getOrPut(code) { t }
                return t - s >= ms
            }
            val second = if (bm != null) others else listOfNotNull(haldex)
            val found = when {
                v == null -> null
                held("high", v > HIGH_V, 5_000) ->
                    if (second.isNotEmpty() && second.all { it < HIGH_V - 0.5 })
                        Alert("high-check", 1, "$src reads ${f(v)} V but ${secondName(bm, ecu, haldex)} ${f(second.max())} V: check the sensor")
                    else Alert("high", 2, "$src ${f(v)} V: charging too high, voltage regulator? Switch off what you can")
                held("low", !running && v < LOW_OFF_V, 30_000) ->
                    if (second.isNotEmpty() && second.all { it > LOW_OFF_V + 0.4 }) Alert("low-check", 1, "$src reads ${f(v)} V but ${secondName(bm, ecu, haldex)} ${f(second.min())} V: check the sensor")
                    else Alert("low", 2, "$src ${f(v)} V with the engine off: charge it before it won't start")
                held("sag", running && v < SAG_RUNNING_V, 60_000) ->
                    if (second.isNotEmpty() && second.all { it >= CHARGING_V + 0.3 }) Alert("sag-check", 1, "$src reads ${f(v)} V but ${secondName(bm, ecu, haldex)} ${f(second.max())} V: check the sensor")
                    else Alert("sag", 2, "Not charging: $src ${f(v)} V with the engine running")
                else -> null
            }
            if (found != null) { current = found; clearSince = 0L; return found }
            // Hold an alert 10 s after its cause goes, so it doesn't flicker on the threshold.
            if (current != null) {
                if (clearSince == 0L) clearSince = t
                if (t - clearSince >= 10_000) current = null
            }
            return current
        }

        private fun secondName(bm: Double?, ecu: Double?, haldex: Double?) =
            if (bm != null && ecu != null) "the ECU says" else if (haldex != null) "OpenHaldex says" else "the ECU says"
    }

    fun crankAlert(minVolts: Double): Alert? =
        if (minVolts < WEAK_CRANK_V) Alert("crank", 1, "Weak start: the battery fell to ${f(minVolts)} V while cranking") else null

    private fun f(v: Double) = "%.1f".format(max(0.0, v))
}
