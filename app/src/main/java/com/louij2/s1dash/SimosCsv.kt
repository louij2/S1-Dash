package com.louij2.s1dash

import java.io.File
import java.io.FileWriter
import java.io.IOException
import java.util.Locale

/** One set of ECU readings for the SimosTools-format log. [hsl]: the columns are [HslChannels.ALL], else [HslChannels.MODE22]. */
class SimosRow(val seq: Long, val t: Long, val hsl: Boolean, val v: DoubleArray)

/** The last readings, newest last: the poller adds them, each logger takes what it hasn't had. */
object SimosFeed {
    private const val KEEP = 400
    private val rows = ArrayDeque<SimosRow>()
    private var seq = 0L

    @Synchronized fun add(hsl: Boolean, v: DoubleArray, t: Long = System.currentTimeMillis()) {
        rows.addLast(SimosRow(++seq, t, hsl, v))
        while (rows.size > KEEP) rows.removeFirst()
    }

    @Synchronized fun after(seen: Long): List<SimosRow> = rows.filter { it.seq > seen }
    @Synchronized fun last(): Long = seq
}

/**
 * The same recording again as a SimosTools CSV (`Time,Engine Speed (rpm),…`, seconds, its channel names), for
 * YakTuner, ECUxPlot and anything else that reads SimosTools logs. One row per ECU sample. It sits beside the
 * S1 Dash log, in logs/simostools, and isn't uploaded: s1-logs already gets the S1 Dash one.
 *
 * The columns depend on how the readings came (HSL or mode 22), so if that changes mid-recording the rest goes
 * to a second file. A write error here never stops the S1 Dash log.
 */
class SimosCsv(private val dir: File, private val base: String, private val version: String) {
    private var w: FileWriter? = null
    private var hsl = false
    private var t0 = 0L
    private var part = 0

    fun write(rows: List<SimosRow>) {
        for (r in rows) try {
            if (w == null || r.hsl != hsl) {
                close()
                dir.mkdirs()
                w = FileWriter(File(dir, base + (if (part == 0) "" else "-${part + 1}") + ".csv"))
                part++
                hsl = r.hsl
                t0 = r.t
                w?.write(header(hsl, version))
            }
            w?.write(line(r, t0))
        } catch (_: IOException) { close() }
    }

    fun close() {
        try { w?.close() } catch (_: IOException) {}
        w = null
    }

    companion object {
        const val FOLDER = "simostools"
        const val PREFIX = "simos_"

        /** "s1dash_auto_2026-12-15_18-00-00.csv" -> "simos_auto_2026-12-15_18-00-00". */
        fun baseFor(dashLog: String) = PREFIX + dashLog.removePrefix("s1dash_").removeSuffix(".csv")

        fun columns(hsl: Boolean) = if (hsl) HslChannels.ALL else HslChannels.MODE22

        /**
         * SimosTools ends its header with "SimosTools [version]" over a column of zeros. Both matter: ECUxPlot
         * and s1-logs know the format by that name, and YakTuner throws the last column of every log away.
         */
        fun header(hsl: Boolean, version: String) =
            "Time," + columns(hsl).joinToString(",") { it.header } + ",SimosTools [S1 Dash ${version.replace(',', ' ')}:${if (hsl) "HSL" else "mode 22"}]\n"

        fun line(r: SimosRow, t0: Long): String {
            val s = StringBuilder(String.format(Locale.UK, "%.3f", (r.t - t0) / 1000.0))
            for (v in r.v) { s.append(','); if (!v.isNaN()) s.append(String.format(Locale.UK, "%.3f", v)) }
            return s.append(",0\n").toString()
        }

        /** A mode 22 sample from the dash's current values; NaN where one is missing. */
        fun mode22(get: (String) -> Double?): DoubleArray =
            DoubleArray(HslChannels.MODE22.size) { i -> HslChannels.MODE22[i].let { c -> get(c.key!!)?.let(c.fromDash!!) ?: Double.NaN } }
    }
}
