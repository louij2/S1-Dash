package com.louij2.s1dash

import kotlin.math.roundToInt

/**
 * What the Android Auto screens show, kept free of Android so it can be unit tested.
 * Readings are tiles: a picture of a dial ([Tile]) with the reading under it. Ranges and
 * warning levels match the head unit's dials (assets/ui/app.js).
 */
object CarRows {
    /** The dial picture: how full the arc is (0..1, null = no reading), its colour, and the text in it. */
    data class Tile(val frac: Double?, val level: Int, val big: String, val small: String) {
        companion object { const val OK = 0; const val WARN = 1; const val ALARM = 2; const val SELECTED = 3 }
    }
    data class Row(val id: String, val title: String, val subtitle: String = "", val group: String = "", val tile: Tile? = null)

    /** The app's unit settings. Values come in metric. */
    data class Units(val pressure: String = "bar", val temp: String = "C", val speed: String = "kmh") {
        fun boost(bar: Double) = when (pressure) { "psi" -> bar * 14.5038 to "psi"; "kPa" -> bar * 100 to "kPa"; else -> bar to "bar" }
        fun boostDecimals() = if (pressure == "bar") 2 else 1
        fun fuel(bar: Double) = when (pressure) { "psi" -> bar * 14.5038 to "psi"; "kPa" -> bar * 100 to "kPa"; else -> bar to "bar" }
        fun temp(c: Double) = if (temp == "F") c * 1.8 + 32 to "°F" else c to "°C"
        fun speed(kmh: Double) = if (speed == "mph") kmh / 1.609344 to "mph" else kmh to "km/h"
    }

    val MODES = listOf("Stock", "FWD", "50 : 50", "60 : 40", "75 : 25", "Expert")
    /** Share of torque to the rear in each mode, for the mode tiles; null = it varies. */
    private val REAR = listOf(null, 0.0, 0.5, 0.4, 0.25, null)
    private const val MODE_PREFIX = "mode:"

    fun modeId(mode: Int) = "$MODE_PREFIX$mode"
    fun modeFrom(id: String?): Int? =
        id?.takeIf { it.startsWith(MODE_PREFIX) }?.removePrefix(MODE_PREFIX)?.toIntOrNull()?.takeIf { it in MODES.indices }

    private fun fmt(x: Double, d: Int) = "%.${d}f".format(x).replace("-", "−")
    /** Two percent steps: enough for a picture, and a list that hasn't visibly changed isn't sent again. */
    private fun frac(x: Double, min: Double, max: Double) = (((x - min) / (max - min)).coerceIn(0.0, 1.0) * 50).roundToInt() / 50.0

    private class Dial(val key: String, val label: String, val min: Double, val max: Double, val decimals: Int,
                       val show: (Double, Units) -> Pair<Double, String>, val level: (Double) -> Int = { Tile.OK })

    private fun lvl(warn: Boolean, alarm: Boolean) = if (alarm) Tile.ALARM else if (warn) Tile.WARN else Tile.OK

    private fun dials(boostTarget: Double) = listOf(
        Dial("boost", "Boost", -1.0, maxOf(2.0, boostTarget + 0.2), 2, { x, u -> u.boost(x) }, { lvl(it > boostTarget + 0.1, false) }),
        Dial("oil", "Oil", 40.0, 160.0, 0, { x, u -> u.temp(x) }, { lvl(it < 80, it >= 130) }),
        Dial("coolant", "Coolant", 40.0, 140.0, 0, { x, u -> u.temp(x) }, { lvl(false, it >= 110) }),
        Dial("iat", "Intake air", -20.0, 80.0, 0, { x, u -> u.temp(x) }, { lvl(it >= 60, false) }),
        Dial("knockAvg", "Knock", 0.0, -6.0, 1, { x, _ -> x to "°" }, { lvl(it <= -1.5, it <= -3) }),
        Dial("rpm", "Engine", 0.0, 8000.0, 0, { x, _ -> x to "rpm" }, { lvl(it >= 7000, false) }),
        Dial("battery", "Battery", 10.0, 16.0, 1, { x, _ -> x to "V" }, { lvl(it < 12.0, it >= 15.5) }),
        Dial("hxLock", "Haldex lock", 0.0, 100.0, 0, { x, _ -> x to "%" }),
        Dial("hxClutchTemp", "Haldex clutch", 0.0, 150.0, 0, { x, u -> u.temp(x) }, { lvl(it >= 100, it >= 120) }),
        Dial("clutchLoad", "Clutch load", 0.0, 100.0, 0, { x, _ -> x to "%" }, { lvl(it >= 70, it >= ClutchModel.LOAD_HOT_PCT) }),
    )

    private fun isHaldex(key: String) = key.startsWith("hx")

    /** The Dash tab: warnings first, then a tile per reading, then where the data comes from. */
    fun live(get: (String) -> Double?, ecuStatus: String?, ohStatus: String? = null, units: Units = Units(), boostTarget: Double = 1.8): List<Row> {
        val out = ArrayList<Row>()
        val warn = "Warnings"
        val load = get("clutchLoad")
        if (get("clutchWarn") == 1.0) out += Row("w:clutch", "Clutch slipping", "%.0f %% slip".format(get("clutchSlip") ?: 0.0), warn)
        else if (load != null && load >= ClutchModel.LOAD_HOT_PCT) out += Row("w:clutch", "Clutch hot", "Estimate", warn)
        get("oil")?.takeIf { it >= 130 }?.let { out += Row("w:oil", "Oil hot", show(units.temp(it), 0), warn) }
        get("coolant")?.takeIf { it >= 110 }?.let { out += Row("w:coolant", "Coolant hot", show(units.temp(it), 0), warn) }
        get("knockAvg")?.takeIf { it <= -3 }?.let { out += Row("w:knock", "Knock", fmt(it, 1) + "° average retard", warn) }
        for (d in dials(boostTarget)) {
            val x = get(d.key)
            val src = if (isHaldex(d.key)) ohStatus else ecuStatus
            val waiting = if (src == null || src == "connected" || src == "demo" || src.startsWith("connected")) "" else
                if (isHaldex(d.key)) "OpenHaldex: $src" else "ECU: $src"
            val group = if (isHaldex(d.key) || d.key == "clutchLoad") "Drivetrain" else "Engine"
            out += if (x == null) Row("v:${d.key}", d.label, waiting.ifEmpty { "no reading" }, group, Tile(null, Tile.OK, "--", ""))
            else {
                val (v, unit) = d.show(x, units)
                val dec = if (d.key == "boost") units.boostDecimals() else d.decimals
                Row("v:${d.key}", d.label, fmt(v, dec) + if (unit == "%" || unit.startsWith("°")) unit else " $unit", group,
                    Tile(frac(x, d.min, d.max), d.level(x), fmt(v, dec), unit))
            }
        }
        out += Row("s:ecu", "ECU", ecuStatus ?: "--", "Connections")
        out += Row("s:oh", "OpenHaldex", ohStatus ?: "--", "Connections")
        return out
    }

    private fun show(p: Pair<Double, String>, d: Int) = fmt(p.first, d) + " " + p.second

    /** The Engine tab: the rest of the SimosTools set, as a plain list. */
    fun engine(get: (String) -> Double?, units: Units = Units()): List<Row> {
        fun row(key: String, label: String, text: (Double) -> String) = Row("e:$key", label, get(key)?.let(text) ?: "--")
        return listOf(
            row("ecuSpeed", "Speed") { show(units.speed(it), 0) },
            row("gear", "Gear") { fmt(it, 0) },
            row("pedal", "Pedal") { fmt(it, 0) + " %" },
            row("torque", "Torque (ECU)") { fmt(it, 0) + " Nm" },
            row("timing", "Ignition timing") { fmt(it, 1) + "°" },
            row("wastegate", "Wastegate") { fmt(it, 0) + " %" },
            row("lambda", "Lambda") { fmt(it, 2) },
            row("stft", "Short-term trim") { fmt(it, 1) + " %" },
            row("ltft", "Long-term trim") { fmt(it, 1) + " %" },
            row("fpDi", "Fuel pressure DI") { show(units.fuel(it), 0) },
            row("fpMpi", "Fuel pressure MPI") { show(units.fuel(it), if (units.pressure == "bar") 1 else 0) },
            row("turbo", "Turbo speed") { fmt(it, 0) + " krpm" },
            row("hxVolts", "Haldex voltage") { fmt(it, 1) + " V" },
            row("hxModuleTemp", "Haldex module") { show(units.temp(it), 0) },
        )
    }

    fun modes(current: Int?, haldexStatus: String?): List<Row> = MODES.mapIndexed { i, name ->
        val on = i == current
        val rear = REAR[i]
        Row(modeId(i), name, if (on) "active" else if (i == 0) "OpenHaldex: ${haldexStatus ?: "--"}" else "",
            tile = Tile(rear, if (on) Tile.SELECTED else Tile.OK, if (rear == null) (if (i == 0) "Stock" else "Map") else name.replace(" ", ""),
                "")) // the arc is the rear share
    }
}
