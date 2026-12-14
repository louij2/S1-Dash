package com.louij2.s1dash

import org.json.JSONArray
import org.json.JSONObject

/**
 * ECU information (#1039), read-only, like SimosTools' "Get ECU Information": the standard identification
 * DIDs plus the flash record F15B. SimosTools writes one F15B entry per flash (its UDSflash.kt
 * buildWorkshopCode): date (BCD), a CRC8 of the ASW blocks, the CAL's 4-character id, and a CRC8 of those.
 * The ASW check byte tells the builds apart, so a build S1 Dash has seen answer HSL is marked as one.
 */
object EcuInfo {
    /** DID, key, label: in the order the page shows them. */
    val DIDS = listOf(
        Triple(0xF187, "part", "Part number"),
        Triple(0xF189, "sw", "Software version"),
        Triple(0xF191, "hw", "Hardware number"),
        Triple(0xF1A3, "hwVersion", "Hardware version"),
        Triple(0xF1AD, "engine", "Engine code"),
        Triple(0xF19E, "asam", "ASAM / ODX file"),
        Triple(0xF1A2, "asamVersion", "ASAM / ODX version"),
        Triple(0xF190, "vin", "VIN"),
    )

    class Flash(val date: String, val asw: Int, val cal: String, val check: Int) {
        fun json(hsl: Set<Int>) = JSONObject().put("date", date).put("asw", String.format("%02X", asw))
            .put("cal", cal).put("check", String.format("%02X", check)).put("hsl", asw in hsl)
    }

    private fun bcd(b: Byte): Int? {
        val hi = (b.toInt() shr 4) and 0xF; val lo = b.toInt() and 0xF
        return if (hi > 9 || lo > 9) null else hi * 10 + lo
    }

    /** The flash record's entries, newest first. Empty or unused blocks (no valid date) are left out. */
    fun parseFlashLog(b: ByteArray?): List<Flash> {
        if (b == null) return emptyList()
        val out = ArrayList<Pair<Int, Flash>>()
        var i = 0
        while (i + 9 <= b.size) {
            val y = bcd(b[i]); val m = bcd(b[i + 1]); val d = bcd(b[i + 2])
            if (y != null && m != null && d != null && m in 1..12 && d in 1..31 && !(y == 0 && m == 0)) {
                val cal = String(b.copyOfRange(i + 4, i + 8), Charsets.ISO_8859_1).filter { it in ' '..'~' }.trim()
                out.add(out.size to Flash(String.format("20%02d-%02d-%02d", y, m, d), b[i + 3].toInt() and 0xFF, cal, b[i + 8].toInt() and 0xFF))
            }
            i += 10
        }
        // newest date first; the same day keeps the ECU's order
        return out.sortedWith(compareByDescending<Pair<Int, Flash>> { it.second.date }.thenBy { it.first }).map { it.second }
    }

    fun hex(s: String?): ByteArray? = s?.takeIf { it.length >= 2 && it.length % 2 == 0 }?.chunked(2)?.mapNotNull { it.toIntOrNull(16)?.toByte() }?.toByteArray()

    fun text(b: ByteArray): String = String(b, Charsets.ISO_8859_1).filter { it in ' '..'~' }.trim()

    /** ASW check bytes of builds that answered HSL on this device (learned, kept in the settings store). */
    fun hslBuilds(): Set<Int> = (DataHub.prefs.getString(P_HSL, "") ?: "").split(",").mapNotNull { it.trim().toIntOrNull(16) }.toSet()

    /** HSL answered: remember the running build (the newest flash) as an HSL build. */
    fun learnHsl() {
        val latest = parseFlashLog(hex(DataHub.ecuFlashLog)).firstOrNull() ?: return
        val set = hslBuilds() + latest.asw
        DataHub.prefs.edit().putString(P_HSL, set.joinToString(",") { String.format("%02X", it) }).apply()
    }

    fun json(values: Map<String, String>, readAt: Long, busy: Boolean): String {
        val hsl = hslBuilds()
        val rows = JSONArray()
        DIDS.forEach { (_, k, label) -> values[k]?.let { rows.put(JSONObject().put("key", k).put("label", label).put("value", it)) } }
        val flashes = JSONArray()
        parseFlashLog(hex(DataHub.ecuFlashLog)).forEach { flashes.put(it.json(hsl)) }
        return JSONObject().put("rows", rows).put("flashes", flashes).put("at", readAt).put("busy", busy).toString()
    }

    private const val P_HSL = "hslBuilds"
}
