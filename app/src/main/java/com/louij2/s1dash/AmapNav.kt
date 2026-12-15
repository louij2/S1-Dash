package com.louij2.s1dash

/**
 * Turn-by-turn from Amap's car version, which sends its route to the whole head unit as a broadcast
 * (launchers and instrument clusters read the same one). No notification access needed, and the distance
 * counts down about once a second. S1 Dash only listens; it sends Amap nothing.
 */
object AmapNav {
    const val ACTION = "AUTONAVI_STANDARD_BROADCAST_SEND"
    /** Amap says when a route ends, but not if it is killed: after this long without a word the route is over. */
    const val STALE_MS = 60_000L
    val KEYS = listOf("KEY_TYPE", "EXTRA_STATE", "TYPE", "NEW_ICON", "ICON", "SEG_REMAIN_DIS", "NEXT_ROAD_NAME",
        "ROUTE_REMAIN_DIS", "ROUTE_REMAIN_TIME", "ROUNG_ABOUT_NUM", "ROUND_ABOUT_NUM")

    sealed class Event
    data class Guidance(val nav: NavParse.Nav) : Event()
    object End : Event()

    /** What one broadcast means; null for the many that aren't about the route. [minuteOfDay] is the time now, for the arrival time. */
    fun read(x: Map<String, Any?>, mph: Boolean, minuteOfDay: Int): Event? {
        // Versions differ in whether a number comes as a number or as text.
        fun int(k: String) = x[k]?.toString()?.trim()?.toDoubleOrNull()?.toInt()
        when (int("KEY_TYPE")) {
            10019 -> return if (int("EXTRA_STATE") in ENDED) End else null
            10001 -> {}
            else -> return null
        }
        if (int("TYPE") == CRUISE) return null // driving without a route
        val icon = int("NEW_ICON")?.takeIf { it > 0 } ?: int("ICON")?.takeIf { it > 0 } ?: 0
        val meters = int("SEG_REMAIN_DIS")?.takeIf { it >= 0 }
        if (icon == 0 && meters == null) return null
        val road = x["NEXT_ROAD_NAME"]?.toString()?.trim().orEmpty().takeIf { it !in NO_NAME }
        val exit = (int("ROUNG_ABOUT_NUM") ?: int("ROUND_ABOUT_NUM"))?.takeIf { it > 0 } // the first spelling is Amap's own
        val turn = turn(icon)
        val words = words(icon, turn) + (if (turn == "roundabout" && exit != null) ", exit $exit" else "")
        val left = int("ROUTE_REMAIN_TIME")?.takeIf { it >= 0 }
        val toGo = int("ROUTE_REMAIN_DIS")?.takeIf { it >= 0 }
        return Guidance(NavParse.Nav(
            dist = meters?.let { distance(it, mph) }.orEmpty(),
            meters = meters,
            instruction = when {
                road == null -> words
                turn == "arrive" -> "$words: $road"
                else -> "$words onto $road"
            },
            eta = left?.let { clock(minuteOfDay + (it + 30) / 60) }.orEmpty(),
            remain = listOfNotNull(left?.let { duration(it) }, toGo?.let { distance(it, mph) }).joinToString(" · "),
            turn = turn))
    }

    // App closed, route stopped, simulated route stopped.
    private val ENDED = setOf(2, 9, 12)
    private const val CRUISE = 2
    private val NO_NAME = setOf("", "null", "无名道路", "无名路", "未知道路")

    private fun turn(icon: Int) = when (icon) {
        2 -> "left"
        3 -> "right"
        4 -> "slight-left"
        5 -> "slight-right"
        6 -> "sharp-left"
        7 -> "sharp-right"
        8, 19 -> "uturn"
        10, 15 -> "arrive"
        11, 12, 17, 18, in 21..28 -> "roundabout" // separate numbers for driving on the right and on the left
        else -> "straight"
    }

    private fun words(icon: Int, turn: String) = when (turn) {
        "left" -> "Turn left"
        "right" -> "Turn right"
        "slight-left" -> "Keep left"
        "slight-right" -> "Keep right"
        "sharp-left" -> "Sharp left"
        "sharp-right" -> "Sharp right"
        "uturn" -> "Make a U-turn"
        "roundabout" -> "Roundabout"
        "arrive" -> if (icon == 10) "Stop on the way" else "Destination"
        else -> "Continue"
    }

    fun distance(m: Int, mph: Boolean): String = when {
        mph && m < 400 -> "${Math.round(m / 0.9144 / 10) * 10} yd"
        mph -> tenths(m / 1609.344) + " mi"
        m < 1000 -> "$m m"
        else -> tenths(m / 1000.0) + " km"
    }

    private fun tenths(v: Double) = String.format(java.util.Locale.UK, if (v < 99.95) "%.1f" else "%.0f", v)

    private fun duration(s: Int): String {
        val min = (s + 30) / 60
        return if (min < 60) "$min min" else "${min / 60} h ${min % 60} min"
    }

    private fun clock(min: Int) = String.format(java.util.Locale.UK, "%02d:%02d", min / 60 % 24, min % 60)
}
