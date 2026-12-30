package com.louij2.s1dash

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * VW fault numbers (#1382). The 3 bytes a VW module returns for a DTC are VW's own fault number, the one
 * VCDS prints in decimal ("19868 - No Communication with Instrument Cluster / U0155 00"). Some modules use
 * the SAE layout (0xC15500 = U0155-00) but many don't: the engine's 0x004D9C is 19868 = U0155, not "P004D-9C",
 * and power steering's 0x105E00 is U1122, not P105E. So S1 Dash shows the number like VCDS, with the SAE code
 * and text from this table (seeded from VCDS scans of an S1). Engine numbers not in it are looked up in the
 * ECU's own table ([EngineDtc], #1699), so a misfire reads P0301. The plain SAE reading is only a fallback.
 */
object VagDtc {
    class Info(val num: Int, val sae: String, val text: String) {
        /** "19868 · U0155-00 · No Communication with Instrument Cluster" */
        val line get() = listOf(num.toString(), sae, text).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    // address, VCDS fault number, SAE code, text: as VCDS shows them
    private const val TABLE = """
        01 15072 P1570-00 Engine Start Blocked by Immobilizer
        01 17187 P0568-00 Cruise Control Switch (E45): Implausible Signal
        01 19868 U0155-00 No Communication with Instrument Cluster
        01 19870 U0146-00 Diagnostic Gateway: No Communications
        01 19874 U0415-00 Implausible Data Received from ABS Control Module
        01 21297 U0415-00 Implausible Data Received from ABS Control Module
        01 21302 U0415-00 Implausible Data Received from ABS Control Module
        01 21388 P3019-00 Valve for Exhaust Flap 1 (N321): Open Circuit
        01 21630 U0164-00 No Communications with HVAC Control Module (J301)
        03 48 U1121-00 Databus: Missing Message
        03 625 C1146-02 Display for Tire Pressure Monitoring: Signal Failure
        03 629 C102D-00 Tire Pressure Warning
        03 630 C102D-00 Tire Pressure Warning
        03 913 U0146-00 Diagnostic Gateway: No Communications
        03 924 U0146-00 Diagnostic Gateway: No Communications
        03 928 U0155-00 No Communication with Instrument Cluster
        03 1048 U0155-00 No Communication with Instrument Cluster
        03 1230 U0155-00 No Communication with Instrument Cluster
        03 1242 U1121-00 Databus: Missing Message
        03 1245 U1014-00 Control Module Incorrectly Coded
        08 60 P150A-00 Engine Off Timer Performance
        08 120 U1111-00 Function Restricted due to Missing Message(s)
        08 148 B10BE-1C Air Blower: Voltage Implausible
        10 12664848 U1121-00 Databus: Missing Message
        10 12666403 U1121-00 Databus: Missing Message
        10 12670224 U1121-00 Databus: Missing Message
        14 36363 C1040-13 Valve for Damping Adjustment Front Left: Open Circuit
        14 36619 C1041-13 Valve for Damping Adjustment Front Right: Open Circuit
        14 36875 C1042-13 Valve for Damping Adjustment Rear Left: Open Circuit
        14 37131 C1043-13 Valve for Damping Adjustment Rear Right: Open Circuit
        14 393216 U1013-00 Control module not coded
        15 9445397 B1020-15 Key switch for deactivation of passenger-side airbag: Open or Short to Plus
        15 9446677 B1025-15 Redundant signal path for airbag shut-off; passenger side: Open or Short to Plus
        15 12670208 U0155-00 No Communication with Instrument Cluster
        15 12674816 U0167-00 Immobilizer Control Module: No Communications
        15 12850432 U0415-00 Implausible Data Received from ABS Control Module
        17 13639168 U1111-00 Function Restricted due to Missing Message(s)
        20 332548 U1111-00 Function Restricted due to Missing Message(s)
        20 884481 U1113-00 Function Restriction due to Faults in Other Modules
        22 17466 U1121-00 Databus: Missing Message
        22 17499 U1121-00 Databus: Missing Message
        22 17508 U1121-00 Databus: Missing Message
        25 9456128 B104A-00 Engine Control Module (ECM) not Authorized
        44 1063680 U1121-00 Databus: Missing Message
        44 1065472 U1121-00 Databus: Missing Message
        44 1068288 U1121-00 Databus: Missing Message
        44 1068800 U1121-00 Databus: Missing Message
        44 1069568 U1121-00 Databus: Missing Message
        44 1070336 U1121-00 Databus: Missing Message
        44 1072640 U1122-00 Databus: Implausible Message
        44 1088512 U1121-00 Databus: Missing Message
        44 1090816 U1121-00 Databus: Missing Message
        55 82 U1111-00 Function Restricted due to Missing Message(s)
        55 84 U1111-00 Function Restricted due to Missing Message(s)
        55 86 U1111-00 Function Restricted due to Missing Message(s)
        55 88 U1111-00 Function Restricted due to Missing Message(s)
        55 90 U1111-00 Function Restricted due to Missing Message(s)
        55 94 U1111-00 Function Restricted due to Missing Message(s)
        55 109 U1111-00 Function Restricted due to Missing Message(s)
"""

    private val table: Map<String, Pair<String, String>> = TABLE.lines().mapNotNull { l ->
        val p = l.trim().split(" ", limit = 4)
        if (p.size < 4) null else (p[0] + ":" + p[1]) to (p[2] to p[3])
    }.toMap()

    fun describe(addr: String, raw: String): Info {
        val n = raw.toIntOrNull(16) ?: return Info(0, raw, "")
        table["$addr:$n"]?.let { return Info(n, it.first, it.second) }
        if (addr == "01") EngineDtc.sae(n)?.let { return Info(n, "$it-00", EngineDtc.text(it)) }
        // Not in the table: the SAE reading is right when the first byte is used (U/B/C codes), not when it's 0.
        val sae = if ((n shr 16) != 0) EcuPoller.formatDtc(n) else ""
        return Info(n, sae, "")
    }

    /** The code on its own: "P0301-00", or the plain VW number when no SAE code is known. Never a made-up P-code. */
    fun code(addr: String, raw: String): String = describe(addr, raw).let { it.sae.ifEmpty { it.num.toString() } }

    /** Code and number, "P0301-00 (15125)": several numbers can share a code, so comparing scans needs both. */
    fun label(addr: String, raw: String): String = describe(addr, raw).let { if (it.sae.isEmpty()) it.num.toString() else "${it.sae} (${it.num})" }

    /** Adds num / sae / text / line to each DTC of a module's result, and corrects its code (scans are stored with the plain SAE reading). */
    fun enrich(addr: String, dtcs: JSONArray?): JSONArray {
        val out = JSONArray()
        if (dtcs == null) return out
        for (i in 0 until dtcs.length()) {
            val d = JSONObject(dtcs.optJSONObject(i)?.toString() ?: continue)
            val info = describe(addr, d.optString("raw"))
            out.put(d.put("code", info.sae.ifEmpty { info.num.toString() }).put("num", info.num).put("sae", info.sae).put("text", info.text).put("line", info.line))
        }
        return out
    }

    fun status(d: JSONObject) = if (d.optBoolean("active")) "active" else if (d.optBoolean("confirmed")) "stored" else "intermittent"

    private fun csv(s: String) = if (s.contains(',') || s.contains('"') || s.contains('\n')) "\"" + s.replace("\"", "\"\"") + "\"" else s

    /** The export (#1382): a text report and a CSV, from the stored scan results. km is the odometer when it's known. */
    fun export(modules: List<Triple<String, String, JSONObject?>>, km: Double?): Pair<String, String> {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.UK)
        val txt = StringBuilder("S1 Dash fault memory, exported " + fmt.format(Date()) + (km?.let { " · " + it.toLong() + " km" } ?: "") + "\n")
        val csv = StringBuilder("module,address,vcds_number,code,description,status,raw,status_byte,scanned_at,km\n")
        var total = 0
        for ((addr, name, r) in modules) {
            if (r == null || r.optLong("at") == 0L) continue
            val d = enrich(addr, r.optJSONArray("dtcs"))
            val at = fmt.format(Date(r.optLong("at")))
            txt.append("\nAddress ").append(addr).append(": ").append(name).append(" (scanned ").append(at).append(")\n")
            when {
                r.optString("state") == "noreply" -> txt.append("   no reply\n")
                d.length() == 0 -> txt.append("   no fault codes\n")
                else -> for (i in 0 until d.length()) {
                    val o = d.getJSONObject(i); total++
                    txt.append("   ").append(o.optString("line")).append(" [").append(status(o)).append("] raw ").append(o.optString("raw")).append("\n")
                    csv.append(listOf(name, addr, o.optInt("num").toString(), o.optString("sae"), o.optString("text"), status(o),
                        o.optString("raw"), o.optInt("status").toString(), at, km?.toLong()?.toString() ?: "").joinToString(",") { csv(it) }).append("\n")
                }
            }
            r.optString("msg").takeIf { it.isNotEmpty() && it != "cleared" }?.let { txt.append("   (").append(it).append(")\n") }
        }
        txt.append("\n").append(total).append(" fault code(s). Freeze frames aren't read yet.\n")
        return txt.toString() to csv.toString()
    }
}
