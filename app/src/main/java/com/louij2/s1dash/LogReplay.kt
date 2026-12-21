package com.louij2.s1dash

import kotlin.math.abs
import kotlin.math.max

/**
 * A real log, loaded for the replay demo (#1301): times in ms from the first row and one column per
 * S1 Dash key, already in the app's units. NaN = no reading in that row.
 */
class ReplayLog(val name: String, val format: String, val keys: List<String>, val t: LongArray, val cols: List<DoubleArray>) {
    val durationMs: Long get() = if (t.isEmpty()) 0 else t[t.size - 1]
    val rows: Int get() = t.size

    /** Index of the last row at or before [ms] (0 before the first). */
    fun rowAt(ms: Long): Int {
        var lo = 0
        var hi = t.size - 1
        if (hi < 0 || ms <= t[0]) return 0
        if (ms >= t[hi]) return hi
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (t[mid] <= ms) lo = mid else hi = mid - 1
        }
        return lo
    }

    /**
     * The readings at [ms]: smooth values are interpolated between the two rows around it, steps (gear,
     * mode, flags) keep the earlier row's value. A blank reading stays blank, as it was in the car.
     * Derived values the log doesn't have (boost from MAP, lambda from AFR, the deviations) are worked out
     * the same way the ECU poller does.
     */
    fun at(ms: Long): Map<String, Double> {
        val out = LinkedHashMap<String, Double>()
        if (t.isEmpty()) return out
        val i = rowAt(ms)
        val j = if (i + 1 < t.size && ms > t[i]) i + 1 else i
        val f = if (j == i || t[j] == t[i]) 0.0 else (ms - t[i]).toDouble() / (t[j] - t[i])
        for (k in keys.indices) {
            val a = cols[k][i]
            if (a.isNaN()) continue
            val b = cols[k][j]
            out[keys[k]] = if (f <= 0.0 || b.isNaN() || keys[k] in LogReplay.STEP_KEYS) a else a + (b - a) * f
        }
        LogReplay.derive(out)
        return out
    }
}

object LogReplay {
    /** Values that change in steps: never interpolated (a gear 3.5 or half a mode doesn't exist). */
    val STEP_KEYS = setOf("gear", "cruise", "hxMode", "hxTempProt", "clutchWarn", "misfires", "dtcEcu", "dtcHaldex",
        "combMode", "putIInhibit", "valveLift",
        "hxBrake", "hxHazard", "hxHandbrake", "hxTcOff", "hxExtBtn", "bmCharging", "mapSlotRaw", "mapMenuRaw", "mapSlotNo",
        "hxLimp", "hxFaultStored", "hxAwdLamp", "hxHaldexCan")

    /** Keys an S1 Dash log may carry besides [DataHub.LOG_COLUMNS] (older or newer versions). */
    private val DASH_EXTRA = setOf("ambientBar", "misfires", "turbo", "dtcEcu", "dtcHaldex", "bmCharging", "hxFinTemp")

    const val MAX_ROWS = 400_000          // about 11 h at 10 rows a second; the rest is left out

    private val PSI_TO_BAR = 0.0689475729
    private val same: (Double) -> Double = { it }
    private val hpaToKpa: (Double) -> Double = { it / 10.0 }
    private val pct = mapOf("%" to same)
    private val deg = mapOf("°" to same, "deg" to same)
    private val degC = mapOf("°c" to same, "c" to same)
    private val bar = mapOf("bar" to same)
    private val kpa = mapOf("kpa" to same, "hpa" to hpaToKpa)
    private val nm = mapOf("nm" to same)
    private val none = mapOf("" to same)

    /**
     * SimosTools PID names (header "Name (unit)") to S1 Dash keys and, per unit, a converter into the app's
     * unit. Mirrors s1-logs (s1_logs/columns.py CANON + DASH_MAP), so a log replays the way s1-logs reads it:
     * old logs have Boost in psi, newer ones in bar or hPa. GPS and other columns are left out on purpose.
     */
    private val SIMOS: Map<String, Pair<String, Map<String, (Double) -> Double>>> = LinkedHashMap<String, Pair<String, Map<String, (Double) -> Double>>>().apply {
        fun add(key: String, names: List<String>, units: Map<String, (Double) -> Double>) { for (n in names) put(n.lowercase(), key to units) }
        add("rpm", listOf("Engine Speed", "RPM"), mapOf("rpm" to same))
        add("pedal", listOf("Pedal Pos", "Accelerator Pedal"), pct)
        add("throttle", listOf("TPS", "Throttle"), pct)
        add("boost", listOf("Boost"), mapOf("bar" to same, "psi" to { v: Double -> v * PSI_TO_BAR }, "kpa" to { v: Double -> v / 100.0 }, "hpa" to { v: Double -> v / 1000.0 }))
        add("map", listOf("MAP"), kpa)
        add("mapSp", listOf("MAP SP"), kpa)
        add("put", listOf("PUT"), kpa)
        add("putSp", listOf("PUT SP"), kpa)
        add("ambient", listOf("Ambient Press"), kpa)
        for (c in 1..4) add("knock$c", listOf("Knock Cyl $c"), deg)
        add("timing", listOf("Ign Avg", "Ignition Timing"), deg)
        add("lambda", listOf("Lambda"), mapOf("l" to same, "" to same))
        add("lambdaSp", listOf("Lambda SP"), mapOf("l" to same, "" to same))
        add("iat", listOf("IAT"), degC)
        add("coolant", listOf("Coolant Temp"), degC)
        add("oil", listOf("Oil Temp"), degC)
        add("fpMpi", listOf("FP MPI"), bar)
        add("fpMpiSp", listOf("FP MPI SP"), bar)
        add("fpDi", listOf("FP DI"), bar)
        add("fpDiSp", listOf("FP DI SP"), bar)
        add("lpfpDuty", listOf("LPFP Duty"), pct)
        add("torque", listOf("Torque"), nm)
        add("torqueReq", listOf("Torque Req"), nm)
        add("wastegate", listOf("Wastegate"), pct)
        add("gear", listOf("Gear"), none)
        add("ecuSpeed", listOf("Vehicle Speed"), mapOf("km/hr" to same, "km/h" to same, "kph" to same))
        add("stft", listOf("STFT"), pct)
        add("ltft", listOf("LTFT"), pct)
        add("battery", listOf("Battery Voltage"), mapOf("v" to same))
        add("cruise", listOf("Cruise"), none)
        add("misfires", listOf("Misfires"), none)
        add("turbo", listOf("Turbo Speed"), mapOf("rpm" to same, "krpm" to same))   // the PID is already krpm (x / 163.84)
        // HSL only (HslChannels)
        add("airflow", listOf("Airflow"), mapOf("kg/hr" to same, "kg/h" to same))
        add("airmass", listOf("Airmass"), mapOf("mg/stk" to same))
        add("ambientTemp", listOf("Ambient Temp"), degC)
        add("injDi", listOf("Inj PW DI"), mapOf("ms" to same))
        add("injMpi", listOf("Inj PW MPI"), mapOf("ms" to same))
        add("fuelFlowSp", listOf("Fuel Flow SP"), mapOf("mg/stk" to same))
        add("wgFinal", listOf("WG Pos Final"), pct)
        add("wgBase", listOf("WG Pos Base"), pct)
        add("wgI", listOf("WG I Value"), pct)
        add("wgPd", listOf("WG P-D Value"), pct)
        add("wgSp", listOf("Wastegate SP"), pct)
        add("exhFlow", listOf("Exh Flow Fac"), none)
        add("intFlow", listOf("Int Flow Fac"), none)
        add("combMode", listOf("Comb Mode"), none)
        add("putIInhibit", listOf("PUT I Inhibit"), none)
        add("dvPos", listOf("DV Position"), pct)
        add("valveLift", listOf("Valve Lift Pos"), none)
    }

    private val HEADER = Regex("^(.*?)\\s*\\(([^()]*)\\)\\s*$")

    /** "Engine Speed (rpm)" -> ("Engine Speed", "rpm"); "Time" -> ("Time", ""). */
    fun splitHeader(cell: String): Pair<String, String> {
        val m = HEADER.matchEntire(cell.trim()) ?: return cell.trim() to ""
        return m.groupValues[1].trim() to m.groupValues[2].trim()
    }

    class NotALog(why: String) : IllegalArgumentException(why)

    /**
     * Reads an S1 Dash log (header `time_ms,rpm,boost,…`, the app's own units) or a SimosTools log
     * (`Time,Engine Speed (rpm),…`, seconds). Columns it doesn't know are left out. Throws [NotALog].
     */
    fun parse(text: String, name: String = "", dashKeys: Collection<String> = DataHub.LOG_COLUMNS): ReplayLog {
        if (text.isBlank()) throw NotALog("The file is empty")
        val lines = text.removePrefix("\uFEFF").lineSequence().iterator()
        val header = lines.next().trimEnd('\r').split(',')
        val first = header[0].trim().lowercase()
        val dash = first == "time_ms"
        if (!dash && first != "time") {
            if (first == "time stamp") throw NotALog("This is a SimosTools CAN dump, not a log")
            throw NotALog("Not a log S1 Dash can replay: it starts with '${header[0].take(30)}'")
        }
        val known = dashKeys.toSet() + DASH_EXTRA
        val keys = ArrayList<String>()
        val plan = ArrayList<Triple<Int, Int, (Double) -> Double>>()   // csv column, key index, converter
        for ((i, cell) in header.withIndex()) {
            if (i == 0) continue
            val (key, conv) = if (dash) {
                val k = cell.trim()
                if (k in known) k to same else null to null
            } else {
                val (n, unit) = splitHeader(cell)
                val m = SIMOS[n.lowercase()]
                val c = m?.second?.get(unit.lowercase())
                if (m != null && c != null) m.first to c else null to null
            }
            if (key == null || conv == null || key in keys) continue
            keys += key
            plan += Triple(i, keys.size - 1, conv)
        }
        if (keys.isEmpty()) throw NotALog("No readings S1 Dash knows in this log")
        val scale = if (dash) 1.0 else 1000.0
        val times = ArrayList<Long>()
        val values = keys.map { ArrayList<Double>() }
        var t0 = Double.NaN
        var last = Long.MIN_VALUE
        while (lines.hasNext() && times.size < MAX_ROWS) {
            val line = lines.next().trimEnd('\r')
            if (line.isBlank()) continue
            val r = line.split(',')
            val tv = r[0].trim().toDoubleOrNull() ?: continue
            if (!tv.isFinite()) continue
            if (t0.isNaN()) t0 = tv
            var ms = Math.round((tv - t0) * scale)
            // SimosTools time can step back after a reconnect: keep the file's order, a millisecond apart.
            if (ms <= last) ms = last + 1
            last = ms
            times += ms
            for (k in values.indices) values[k].add(Double.NaN)
            for ((col, k, conv) in plan) {
                val v = r.getOrNull(col)?.trim()?.toDoubleOrNull() ?: continue
                if (v.isFinite()) values[k][values[k].size - 1] = conv(v)
            }
        }
        if (times.isEmpty()) throw NotALog("No rows in this log")
        return ReplayLog(name, if (dash) "S1 Dash" else "SimosTools", keys, times.toLongArray(), values.map { it.toDoubleArray() })
    }

    /** What EcuPoller.derive works out, for logs that don't carry it (SimosTools has no boost deviation, for one). */
    fun derive(v: MutableMap<String, Double>) {
        val map = v["map"]
        val amb = v["ambient"]
        if ("boost" !in v && map != null && amb != null) v["boost"] = (map - amb) / 100.0
        if ("ambientBar" !in v && amb != null) v["ambientBar"] = amb / 100.0
        if ("knockAvg" !in v) {
            val k = (1..4).mapNotNull { v["knock$it"] }
            if (k.size == 4) v["knockAvg"] = k.average()
        }
        if ("lambda" !in v) v["afr"]?.let { v["lambda"] = it / 14.7 }
        if ("afr" !in v) v["lambda"]?.let { v["afr"] = it * 14.7 }
        val mapSp = v["mapSp"]
        if ("boostDev" !in v && map != null && mapSp != null) v["boostDev"] = (map - mapSp) / 100.0
        fun dev(a: String, sp: String, out: String) {
            if (out in v) return
            val x = v[a] ?: return
            val y = v[sp] ?: return
            v[out] = x - y
        }
        dev("lambda", "lambdaSp", "lambdaDev")
        dev("fpDi", "fpDiSp", "fpDiDev")
        dev("fpMpi", "fpMpiSp", "fpMpiDev")
    }
}

/** Where the replay is in the log, how fast it goes, and whether it loops. No clock of its own: [advance] moves it. */
class ReplayClock(val durationMs: Long) {
    private var raw = 0.0                 // runs on past the end for the loop's pause
    val posMs: Double get() = minOf(raw, durationMs.toDouble())
    var playing = true
    var loop = true
    var speed = 1.0
        set(v) { field = SPEEDS.minByOrNull { abs(it - v) } ?: 1.0 }

    /** Moves on by [dtMs] of real time. False once it ran off the end and stopped (not looping). */
    fun advance(dtMs: Long): Boolean {
        if (!playing) return true
        raw += dtMs * speed
        if (raw <= durationMs) return true
        if (loop && durationMs > 0) {
            if (raw >= durationMs + LOOP_GAP_MS) raw = 0.0   // the last reading held a moment: from the top again
            return true
        }
        raw = durationMs.toDouble()
        playing = false
        return false
    }

    fun seek(ms: Double) { raw = max(0.0, minOf(ms, durationMs.toDouble())) }

    companion object {
        val SPEEDS = listOf(0.5, 1.0, 2.0, 4.0)
        const val LOOP_GAP_MS = 1000L      // the last reading holds a second before it starts again
    }
}

/** When replay must not run (#1301): it never covers real data or a moving car. */
object ReplayGuard {
    const val MOVING_KMH = 3.0

    /** Why it can't run now, or null. [liveKmh] = the fastest live speed (ECU, OpenHaldex, GPS), null = none. */
    fun blocked(liveEngine: Boolean, liveKmh: Double?, recording: Boolean = false): String? = when {
        liveKmh != null && liveKmh > MOVING_KMH -> "the car is moving"
        liveEngine -> "live data is coming in from the ECU or OpenHaldex"
        recording -> "the data logger is recording"
        else -> null
    }
}
