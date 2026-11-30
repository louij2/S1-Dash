package com.louij2.s1dash

/**
 * Turn-by-turn from a navigation app's ongoing notification (Google Maps, Waze, OsmAnd and
 * others put the next turn there). Wording differs by app, version and language, so this
 * looks for the parts rather than fixed positions: a distance, an instruction, a clock time.
 */
object NavParse {
    data class Nav(val dist: String, val meters: Int?, val instruction: String, val eta: String, val remain: String, val turn: String)

    /** Apps whose ongoing notification is the route; any app's "navigation" category notification counts too. */
    val APPS = setOf("com.google.android.apps.maps", "com.waze", "net.osmand", "net.osmand.plus", "com.here.app.maps",
        "com.sygic.aura", "com.mapfactor.navigator", "cz.seznam.mapy", "ru.yandex.yandexnavi", "com.tomtom.gplay.navapp")

    private val DIST = Regex("""(?i)(?<![\d.,])(\d+(?:[.,]\d+)?)\s?(km|m|mi|ft|yd|miles?|yards?|feet|metres?|meters?)\b""")
    private val CLOCK = Regex("""\b([01]?\d|2[0-3])[:.]([0-5]\d)(?:\s?(?:am|pm|AM|PM)\b)?""")
    private val DURATION = Regex("""(?i)\b(\d+\s?(?:h|hr|hrs|hours?)\s?)?\d+\s?(?:min|mins|minutes?)\b""")

    fun parse(title: String?, text: String?, sub: String?): Nav? {
        val t = title.orEmpty().trim()
        val x = text.orEmpty().trim()
        val s = sub.orEmpty().trim()
        if (t.isEmpty() && x.isEmpty()) return null
        // The distance to the turn is usually the whole title ("300 m"); sometimes it leads the text.
        val inTitle = DIST.find(t)?.takeIf { it.range.first == 0 }
        val inText = if (inTitle == null) DIST.find(x)?.takeIf { it.range.first == 0 } else null
        val d = inTitle ?: inText
        val instruction = when {
            inTitle != null -> (t.substring(inTitle.range.last + 1).trim(' ', '·', '-', ',').ifEmpty { x })
            inText != null -> (x.substring(inText.range.last + 1).trim(' ', '·', '-', ',').ifEmpty { t })
            else -> listOf(t, x).filter { it.isNotEmpty() }.joinToString(" · ")
        }.trim()
        val all = "$s $x $t"
        val eta = CLOCK.find(s)?.value ?: CLOCK.find(all)?.value ?: ""
        val remain = listOfNotNull(DURATION.find(s)?.value, DIST.find(s)?.value).joinToString(" · ")
        return Nav(d?.value?.replace(Regex("""\s+"""), " ").orEmpty(), d?.let { meters(it.groupValues[1], it.groupValues[2]) },
            instruction, eta, remain, turn(instruction))
    }

    fun meters(n: String, unit: String): Int? {
        val v = n.replace(',', '.').toDoubleOrNull() ?: return null
        val u = unit.lowercase()
        val m = when {
            u == "km" -> v * 1000
            u == "mi" || u.startsWith("mile") -> v * 1609.344
            u == "ft" || u == "feet" -> v * 0.3048
            u == "yd" || u.startsWith("yard") -> v * 0.9144
            else -> v
        }
        return m.toInt()
    }

    /** Which arrow to draw: the dash draws its own, in its own style, rather than the app's icon. */
    fun turn(instruction: String): String {
        val i = instruction.lowercase()
        fun has(vararg w: String) = w.any { i.contains(it) }
        return when {
            has("u-turn", "u turn", "make a u") -> "uturn"
            has("roundabout", "rotary", "traffic circle") -> "roundabout"
            has("arrive", "destination", "you have reached") -> "arrive"
            has("slight left", "keep left", "bear left", "fork left", "exit left") -> "slight-left"
            has("slight right", "keep right", "bear right", "fork right", "exit right") -> "slight-right"
            has("sharp left") -> "sharp-left"
            has("sharp right") -> "sharp-right"
            has("left") -> "left"
            has("right") -> "right"
            else -> "straight"
        }
    }
}
