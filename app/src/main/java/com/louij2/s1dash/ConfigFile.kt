package com.louij2.s1dash

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * All of S1 Dash's settings as one JSON file, to keep or to set up another unit the same way.
 * Not in the file: the SMS PIN, the s1-logs pairing, the dongle password, folders picked with Android's picker
 * (their permission belongs to this unit) and demo mode.
 */
object ConfigFile {
    const val KIND = "s1dash-settings"
    /** Secrets, one-unit things and states that mustn't travel. */
    val EXCLUDE = setOf("bridgePassword", "permPrompted", "demo", "linkRole")

    fun export(settings: Map<String, String>, version: String, now: Long = System.currentTimeMillis()): JSONObject {
        val s = JSONObject()
        for ((k, v) in settings.toSortedMap()) if (k !in EXCLUDE) s.put(k, v)
        return JSONObject().put("kind", KIND).put("app", "S1 Dash").put("version", version)
            .put("exported", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.UK).format(Date(now))).put("settings", s)
    }

    fun fileName(now: Long = System.currentTimeMillis()) = "s1dash-settings-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.UK).format(Date(now)) + ".json"

    class Parsed(val apply: Map<String, String>, val changed: List<String>, val skipped: Int, val from: String, val version: String)

    /** Reads a file; only known settings are kept, never the excluded ones. Throws IllegalArgumentException with a reason. */
    fun parse(text: String, known: Set<String>, current: Map<String, String>): Parsed {
        val o = try { JSONObject(text) } catch (_: Exception) { throw IllegalArgumentException("not a settings file (not JSON)") }
        if (o.optString("kind") != KIND) throw IllegalArgumentException("not an S1 Dash settings file")
        val s = o.optJSONObject("settings") ?: throw IllegalArgumentException("the file has no settings in it")
        val apply = LinkedHashMap<String, String>()
        var skipped = 0
        for (k in s.keys()) {
            val v = s.opt(k)
            if (k !in known || k in EXCLUDE || v == null || v == JSONObject.NULL || v is JSONObject || v is org.json.JSONArray) { skipped++; continue }
            apply[k] = v.toString()
        }
        if (apply.isEmpty()) throw IllegalArgumentException("nothing in the file this version knows")
        return Parsed(apply, apply.filter { (k, v) -> current[k] != v }.keys.toList(), skipped, o.optString("exported"), o.optString("version"))
    }
}
