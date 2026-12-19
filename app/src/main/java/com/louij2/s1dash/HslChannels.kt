package com.louij2.s1dash

/**
 * The HSL (mode 3E) log list: the same channels, names and units as the SimosTools list for this ECU
 * (S1-Tune simostools/tools/h65_hsl.py, #1441), so a log means the same thing in either app and
 * YakTuner, ECUxPlot and s1-logs read both.
 *
 * RAM addresses belong to one software version. These are for 8X0906259 0003 (SC8H65) and no other:
 * [forEcu] hands the list out only when the ECU says it is that one, since another Simos18 would answer
 * with whatever it keeps at these addresses. Values come back little-endian, in table order.
 */
class HslChannel(
    val name: String,
    val unit: String,
    val addr: Long,          // 0 = worked out from the others
    val len: Int,
    val key: String?,        // the S1 Dash value it feeds; null = only in the SimosTools-format log
    val signed: Boolean = false,
    /** From the dash value back to this column, for logs made over mode 22. Null = mode 22 doesn't have it. */
    val fromDash: ((Double) -> Double)? = null,
    /** To the dash value, when that isn't this column's own number. */
    val toDash: (Double) -> Double = { it },
    val conv: (Double) -> Double,
) {
    val header: String get() = "$name ($unit)"
}

object HslChannels {
    private val same: (Double) -> Double = { it }
    private const val KPA = 120.60176665
    private const val BAR_LOW = 376.880521
    private const val BAR_HIGH = 188.44026

    /** Worked out from the other columns, as SimosTools does with its 0xFFFFFFFF rows. */
    private const val BOOST = "Boost"
    private const val AIRMASS = "Airmass"

    val ALL: List<HslChannel> = listOf(
        HslChannel("Engine Speed", "rpm", 0xD0011D6A, 2, "rpm", fromDash = same) { it },
        HslChannel(BOOST, "bar", 0, 0, "boost", fromDash = same) { it },
        HslChannel("PUT", "kpa", 0xD0012216, 2, "put", fromDash = same) { it / KPA },
        HslChannel("PUT SP", "kpa", 0xD001468E, 2, "putSp", fromDash = same) { it / KPA },
        HslChannel("MAP", "kpa", 0xD00120F0, 2, "map", fromDash = same) { it / KPA },
        HslChannel("MAP SP", "kpa", 0xD0012136, 2, "mapSp", fromDash = same) { it / KPA },
        HslChannel("Ambient Press", "kpa", 0xD0011F22, 2, "ambient", fromDash = same) { it / KPA },
        // Stored in firing order 1-3-4-2, so cylinder 2 is the last byte.
        HslChannel("Knock Cyl 1", "°", 0xD0000DD4, 1, "knock1", fromDash = same) { (it - 128) / 2.66666667 },
        HslChannel("Knock Cyl 2", "°", 0xD0000DD7, 1, "knock2", fromDash = same) { (it - 128) / 2.66666667 },
        HslChannel("Knock Cyl 3", "°", 0xD0000DD5, 1, "knock3", fromDash = same) { (it - 128) / 2.66666667 },
        HslChannel("Knock Cyl 4", "°", 0xD0000DD6, 1, "knock4", fromDash = same) { (it - 128) / 2.66666667 },
        HslChannel("Ign Avg", "°", 0xD000B75A, 1, "timing", fromDash = same) { (it - 95) / 2.66666667 },
        // RAM holds the real gear, 0 = neutral or clutch. Mode 22 (0x210F) sends gear - 1, and 8 for 0, so the
        // dash value is 1-6 and 9.
        HslChannel("Gear", "", 0xD000B987, 1, "gear", fromDash = { if (it in 1.0..6.0) it else 0.0 },
            toDash = { if (it == 0.0) 9.0 else it }) { it },
        HslChannel("Oil Temp", "°C", 0xD000B9BB, 1, "oil", fromDash = same) { it - 40 },
        HslChannel("Coolant Temp", "°C", 0xD000B964, 1, "coolant", fromDash = same) { it - 40 },
        HslChannel("IAT", "°C", 0xD000DB0B, 1, "iat", fromDash = same) { it * 0.75 - 48 },
        HslChannel("Ambient Temp", "°C", 0xD000DB09, 1, "ambientTemp") { it * 0.75 - 48 },
        HslChannel("Lambda", "l", 0xD0011A7C, 2, "lambda", fromDash = same) { it / 1024 },
        HslChannel("Lambda SP", "l", 0xD0012480, 2, "lambdaSp", fromDash = same) { it / 1024 },
        // YakTuner takes the first name it knows and ignores units: its kPa pair has to come before the bar pair.
        HslChannel("LPFP_FP", "kpa", 0xD0013744, 2, "fpMpi", fromDash = { it * 100 }, toDash = { it / 100 }) { it / (BAR_LOW / 100) },
        HslChannel("LPFP_FP_SP", "kpa", 0xD0013794, 2, "fpMpiSp", fromDash = { it * 100 }, toDash = { it / 100 }) { it / (BAR_LOW / 100) },
        HslChannel("FP MPI", "bar", 0xD0013744, 2, "fpMpi", fromDash = same) { it / BAR_LOW },
        HslChannel("FP MPI SP", "bar", 0xD0013794, 2, "fpMpiSp", fromDash = same) { it / BAR_LOW },
        HslChannel("LPFP Duty", "%", 0xD0013788, 2, "lpfpDuty", fromDash = same) { it / 655.36 },
        HslChannel("FP DI", "bar", 0xD001176E, 2, "fpDi", fromDash = same) { it / BAR_HIGH },
        HslChannel("FP DI SP", "bar", 0xD001174E, 2, "fpDiSp", fromDash = same) { it / BAR_HIGH },
        HslChannel("Inj PW DI", "ms", 0xD0014ABE, 2, "injDi") { it / 250 },
        HslChannel("Inj PW MPI", "ms", 0xD00170B6, 2, "injMpi") { it / 250 },
        HslChannel("STFT", "%", 0xD000B7E1, 1, "stft", fromDash = same) { it / 1.28 - 100 },
        HslChannel("LTFT", "%", 0xD000B7E0, 1, "ltft", fromDash = same) { it / 1.28 - 100 },
        HslChannel("Airflow", "kg/hr", 0xD001209C, 2, "airflow") { it },
        HslChannel(AIRMASS, "mg/stk", 0, 0, "airmass") { it },
        HslChannel("Pedal Pos", "%", 0xD0012864, 2, "pedal", fromDash = same) { it / 10.24 },
        HslChannel("Cruise", "", 0xD00185CD, 1, "cruise", fromDash = same) { it },
        HslChannel("Vehicle Speed", "km/hr", 0xD000B9B1, 1, "ecuSpeed", fromDash = same) { it },
        HslChannel("Torque", "Nm", 0xD0014C08, 2, "torque", signed = true, fromDash = same) { it / 32 },
        HslChannel("WG Pos Final", "%", 0xD00145BA, 2, "wgFinal") { it / 655.36 },
        HslChannel("Exh Flow Fac", "", 0xD00145AE, 2, "exhFlow") { it / 16384 },
        HslChannel("Int Flow Fac", "", 0xD00145B2, 2, "intFlow") { it / 16384 },
        HslChannel("Comb Mode", "", 0xD000B47A, 1, "combMode") { it },
        HslChannel("Fuel Flow SP", "mg/stk", 0xD0011EDC, 2, "fuelFlowSp") { it / 47.181425486 },
        HslChannel("WG Pos Base", "%", 0xD0016BDE, 2, "wgBase") { it / 655.36 },
        HslChannel("WG I Value", "%", 0xD0016BD8, 2, "wgI", signed = true) { it / 327.68 },
        HslChannel("WG P-D Value", "%", 0xD0016BE0, 2, "wgPd", signed = true) { it / 327.68 },
        HslChannel("PUT I Inhibit", "", 0xD0002BC4, 1, "putIInhibit") { it },
        HslChannel("DV Position", "%", 0xD00119F4, 2, "dvPos") { it / 655.36 },
        HslChannel("Valve Lift Pos", "", 0xD000B8F3, 1, "valveLift") { it },
        HslChannel("Wastegate", "%", 0xD00119D4, 2, "wastegate", signed = true, fromDash = same) { 100 - it / 163.84 },
        HslChannel("Wastegate SP", "%", 0xD00119E0, 2, "wgSp", signed = true) { 100 - it / 163.84 },
    )

    /** What a log made over mode 22 can carry, with the same names and units. */
    val MODE22: List<HslChannel> = ALL.filter { it.fromDash != null }

    /** Values only HSL has; blank in the S1 Dash log when it was made over mode 22. */
    val NEW_KEYS: List<String> = ALL.filter { it.fromDash == null }.mapNotNull { it.key }
    val KEYS: List<String> = ALL.mapNotNull { it.key }.distinct()

    /** Mode 22 values the list doesn't have: one request now and then while HSL does the rest. */
    val SIDE: List<Pid> = EcuPids.ALL.filter { it.key !in KEYS && it.key != "afr" }   // afr comes from lambda

    /** The table: the switch patch's two slot bytes first (so [MapSlot.parse] reads this reply too), then each address once. */
    private val reads: List<Pair<Long, Int>> =
        listOf(MapSlot.ACTIVE to 1, MapSlot.MENU to 1) + ALL.filter { it.len > 0 }.map { it.addr to it.len }.distinct()
    private val offsets: Map<Pair<Long, Int>, Int> = HashMap<Pair<Long, Int>, Int>().apply {
        var at = 1                                   // after the 7E
        for (r in reads) { put(r, at); at += r.second }
    }
    val REPLY_SIZE = 1 + reads.sumOf { it.second }
    val CHANNELS = reads.size

    /**
     * The requests that put the list into HSL's table, cut up the way SimosTools does (UDSlog.kt): 0x8F bytes
     * at a time, each written where the one before it ended. Every one is answered `7E 00 <its size>`.
     */
    fun frames(d: MapSlot.Dialect = MapSlot.dialect): List<ByteArray> = run {
        val t = ArrayList<Byte>()
        for ((addr, len) in reads) { t.add(len.toByte()); t.addAll(MapSlot.be4(addr).toList()) }
        t.add(0)
        t.chunked(CHUNK).mapIndexed { i, c ->
            byteArrayOf(0x3E, d.write) + MapSlot.be4(MapSlot.TABLE + i * CHUNK) + byteArrayOf((c.size shr 8).toByte(), c.size.toByte()) + c.toByteArray()
        }
    }

    /** The values of [ALL], in order, or null when the reply isn't this table's (refused, cut short, or another app's list). */
    fun decode(r: ByteArray?): DoubleArray? {
        if (r == null || r.size != REPLY_SIZE || r[0] != 0x7E.toByte()) return null
        val out = DoubleArray(ALL.size)
        ALL.forEachIndexed { i, c ->
            if (c.len == 0) return@forEachIndexed
            val at = offsets.getValue(c.addr to c.len)
            var raw = 0
            for (b in c.len - 1 downTo 0) raw = (raw shl 8) or (r[at + b].toInt() and 0xFF)
            if (c.signed) raw = if (c.len == 1) raw.toByte().toInt() else raw.toShort().toInt()
            out[i] = c.conv(raw.toDouble())
        }
        fun v(name: String) = out[index.getValue(name)]
        out[index.getValue(BOOST)] = (v("MAP") - v("Ambient Press")) / 100.0
        out[index.getValue(AIRMASS)] = v("Engine Speed").let { rpm -> if (rpm > 0) v("Airflow") / rpm * 8333.33333333 else 0.0 }
        return out
    }
    private val index: Map<String, Int> by lazy { ALL.withIndex().associate { it.value.name to it.index } }

    /** The dash values in a decoded sample. */
    fun dash(v: DoubleArray): Map<String, Double> {
        val out = LinkedHashMap<String, Double>()
        ALL.forEachIndexed { i, c -> c.key?.let { out[it] = c.toDash(v[i]) } }
        out["lambda"]?.let { out["afr"] = it * 14.7 }
        return out
    }

    /** Whether the ECU is the one these addresses were found in: part and software exactly as it reports them. */
    fun forEcu(part: String?, software: String?): Boolean = part?.trim() == "8X0906259" && software?.trim() == "0003"

    const val CHUNK = 0x8F
}
