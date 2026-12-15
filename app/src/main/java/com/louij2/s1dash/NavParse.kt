package com.louij2.s1dash

/**
 * Turn-by-turn from a navigation app's ongoing notification (Google Maps, Waze, OsmAnd and
 * others put the next turn there). Wording differs by app, version and language, so this
 * looks for the parts rather than fixed positions: a distance, an instruction, a clock time.
 */
object NavParse {
    data class Nav(val dist: String, val meters: Int?, val instruction: String, val eta: String, val remain: String, val turn: String)

    /** Apps whose ongoing notification is the route; any app's "navigation" category notification counts too. */
    val APPS = setOf("com.google.android.apps.maps", "com.google.android.apps.mapslite", "com.waze", "net.osmand", "net.osmand.plus",
        "com.here.app.maps", "com.sygic.aura", "com.mapfactor.navigator", "cz.seznam.mapy", "ru.yandex.yandexnavi",
        "com.tomtom.gplay.navapp", "com.tomtom.amigo", "com.generalmagic.magicearth", "app.organicmaps", "app.comaps",
        "com.huawei.maps.app", "com.autonavi.amapauto", "com.autonavi.minimap", "com.baidu.BaiduMap", "com.alk.copilot.mapviewer")

    // Maps put a no-break or narrow no-break space between number and unit ("300\u00A0m"), which plain \s doesn't match on the JVM.
    private const val SP = """[\s\u00A0\u202F]"""

    private val DIST = Regex("""(?i)(?<![\d.,])(\d+(?:[.,]\d+)?|\d*[¼½¾])$SP?((?:km|m|mi|ft|yd|miles?|yards?|feet|metres?|meters?)\b|公里|千米|米)""")
    /** "Turn left in 300 m": a distance after "in", anywhere in the line. */
    private val IN_DIST = Regex("""(?i)\bin$SP+${DIST.pattern.removePrefix("(?i)")}""")
    // Amap and Baidu in Chinese: "前方300米右转" (right in 300 m), but not "剩余5.2公里" (5.2 km left to the end).
    private val ZH_DIST = Regex("""(?<![\d.,])(?<!(?:剩余|剩|全程|还有|共)$SP?)\d+(?:\.\d+)?$SP?(?:公里|千米|米)""")
    private val ZH_CLOCK = Regex("""(?<!\d)(?:[01]?\d|2[0-3])[:：][0-5]\d(?=$SP?(?:到|抵))""")
    private val ZH_DURATION = Regex("""(?<!\d)(?:\d+$SP?小时$SP?)?\d+$SP?分钟?""")
    private val CLOCK = Regex("""\b([01]?\d|2[0-3])[:.]([0-5]\d)(?:$SP?(?:am|pm|AM|PM)\b)?""")
    private val DURATION = Regex("""(?i)\b(\d+$SP?(?:h|hr|hrs|hours?)$SP?)?\d+$SP?(?:min|mins|minutes?)\b""")

    fun parse(title: String?, text: String?, sub: String?): Nav? {
        val t = title.orEmpty().trim()
        val x = text.orEmpty().trim()
        val s = sub.orEmpty().trim()
        if (t.isEmpty() && x.isEmpty()) return null
        // The distance to the turn is usually the whole title ("300 m"); sometimes it leads the text.
        val inTitle = DIST.find(t)?.takeIf { it.range.first == 0 }
        val inText = if (inTitle == null) DIST.find(x)?.takeIf { it.range.first == 0 } else null
        val inside = if (inTitle == null && inText == null) (IN_DIST.find(t) ?: IN_DIST.find(x) ?: ZH_DIST.find(t) ?: ZH_DIST.find(x)) else null
        val d = inTitle ?: inText ?: inside?.let { DIST.find(it.value) }
        val instruction = when {
            inTitle != null -> (t.substring(inTitle.range.last + 1).trim(*TRIM).ifEmpty { x })
            inText != null -> (x.substring(inText.range.last + 1).trim(*TRIM).ifEmpty { t })
            // "Turn left in 300 m onto X": the turn without its distance, which the display shows on its own
            inside != null -> listOf(t, x).filter { it.isNotEmpty() }.joinToString(" · ").replace(inside.value, "")
                .replace(Regex("""$SP{2,}"""), " ").trim(*TRIM)
            else -> listOf(t, x).filter { it.isNotEmpty() }.joinToString(" · ")
        }.trim().removePrefix("后").trim(*TRIM) // "300米后左转": "after" belongs to the distance
        val all = "$s $x $t"
        val eta = CLOCK.find(s)?.value ?: CLOCK.find(all)?.value ?: ZH_CLOCK.find(all)?.value ?: ""
        val remain = listOfNotNull((DURATION.find(s) ?: ZH_DURATION.find(s))?.value, DIST.find(s)?.value).joinToString(" · ")
        return Nav(d?.value?.replace(Regex("""$SP+"""), " ").orEmpty(), d?.let { meters(it.groupValues[1], it.groupValues[2]) },
            instruction, eta, remain, turn(instruction))
    }

    private val TRIM = charArrayOf(' ', '\u00A0', '\u202F', '·', '-', ',')

    fun meters(n: String, unit: String): Int? {
        val frac = when (n.lastOrNull()) { '¼' -> 0.25; '½' -> 0.5; '¾' -> 0.75; else -> null }
        val v = if (frac != null) (n.dropLast(1).toIntOrNull() ?: 0) + frac else n.replace(',', '.').toDoubleOrNull() ?: return null
        val u = unit.lowercase()
        val m = when {
            u == "km" || u == "公里" || u == "千米" -> v * 1000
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
            has("掉头", "调头") -> "uturn"
            has("环岛") -> "roundabout"
            has("左前方", "靠左", "偏左") -> "slight-left"
            has("右前方", "靠右", "偏右") -> "slight-right"
            has("左后方") -> "sharp-left"
            has("右后方") -> "sharp-right"
            has("左转") -> "left"
            has("右转") -> "right"
            has("目的地", "终点") -> "arrive"
            else -> "straight"
        }
    }
}
