package com.louij2.s1dash

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Fault memory for every module (#1330): reads (and on request clears) fault codes in the car's
 * other control units, through the SimosTools BLE bridge and the CAN gateway, like a VCDS auto-scan.
 *
 * Only UDS modules are reachable: the bridge speaks ISO-TP, not VW TP2.0, so the older KWP2000
 * modules (body control, gateway, doors, sound, MMI on the A1) stay "VCDS only".
 *
 * Safety: read-only apart from ClearDiagnosticInformation (0x14 FF FF FF), and that only when the
 * car is stopped and after a confirm. Default session only: no session change, no security access,
 * no coding or adaptation writes. One request at a time with a gap between them (the bus also
 * carries an immobiliser, #767). A scan stops when two modules in a row don't answer.
 *
 * Runs on the ECU thread (EcuPoller's command queue), which owns the bridge.
 */
object FaultScan {
    /**
     * A module: VCDS address, name, whether its faults matter while driving, whether the bridge can
     * reach it (UDS), the request ids to try first, and words its system name (DID F197) contains.
     * VW UDS replies come on request id + 0x6A; the engine is the exception (7E0 / 7E8).
     */
    class Module(val addr: String, val name: String, val critical: Boolean, val uds: Boolean,
                 val ids: List<Int>, val hints: List<String>)

    val MODULES = listOf(
        Module("01", "Engine", true, true, listOf(0x7E0), listOf("R4", "TFSI", "SIMOS", "ECM")),
        Module("03", "ABS / ESC", true, true, listOf(0x713), listOf("ESP", "ABS")),
        Module("05", "Access / start", false, true, emptyList(), listOf("KESSY")),
        Module("08", "Climate", false, true, listOf(0x746), listOf("KLIMA", "CLIMA")),
        Module("10", "Parking aid", false, true, listOf(0x70A), listOf("PARK", "PDC")),
        Module("15", "Airbag", true, true, listOf(0x715), listOf("AIRBAG")),
        Module("16", "Steering column", false, true, listOf(0x70C), listOf("LENKS", "MFL")),
        Module("17", "Instruments", true, true, listOf(0x714), listOf("KOMBI")),
        Module("20", "High beam assist", false, true, emptyList(), listOf("FLA")),
        Module("22", "All-wheel drive", true, true, emptyList(), listOf("HALDEX", "4MOTION", "AWD", "ALLRAD")),
        Module("25", "Immobiliser", false, true, listOf(0x711), listOf("IMMO")),
        Module("2B", "Steering column lock", false, true, emptyList(), listOf("ELV")),
        Module("44", "Power steering", false, true, listOf(0x712), listOf("EPS", "LENKHILFE")),
        Module("55", "Headlight range", false, true, emptyList(), listOf("LWR")),
        Module("09", "Body control", false, false, emptyList(), emptyList()),
        Module("19", "Gateway", false, false, emptyList(), emptyList()),
        Module("42", "Driver's door", false, false, emptyList(), emptyList()),
        Module("47", "Sound system", false, false, emptyList(), emptyList()),
        Module("52", "Passenger door", false, false, emptyList(), emptyList()),
        Module("5F", "MMI", false, false, emptyList(), emptyList()),
        Module("62", "Rear left door", false, false, emptyList(), emptyList()),
        Module("72", "Rear right door", false, false, emptyList(), emptyList()),
    )
    fun module(addr: String) = MODULES.firstOrNull { it.addr == addr }

    /** Faults in these are flagged while driving; the rest are listed quietly. 01 is also counted by EcuPoller. */
    val WATCH = listOf("01", "03", "15", "22", "17")

    /** Every status bit VCDS shows as a stored fault: failed, pending, confirmed, failed since clear. */
    const val STATUS_MASK = 0x2D
    const val GAP_MS = 120L
    const val WATCH_EVERY_MS = 60_000L
    /** The probe's id sweep: request ids nobody claimed yet, in this range. */
    val SWEEP = 0x700..0x77F

    fun replyId(req: Int) = if (req == 0x7E0) 0x7E8 else req + 0x6A

    // ---------- pure parts (unit tested) ----------

    class Dtc(val code: String, val raw: String, val status: Int) {
        val active get() = status and 0x01 != 0
        val confirmed get() = status and 0x08 != 0
        fun json(): JSONObject = JSONObject().put("code", code).put("raw", raw).put("status", status)
            .put("active", active).put("confirmed", confirmed)
    }

    /** A 59 02 reply: mask byte, then 3-byte DTC + status byte each. Null when it isn't one. */
    fun parseDtcs(r: ByteArray?): List<Dtc>? {
        if (r == null || r.size < 3 || r[0] != 0x59.toByte() || r[1] != 0x02.toByte()) return null
        val out = ArrayList<Dtc>()
        var i = 3
        while (i + 3 < r.size) {
            val code = ((r[i].toInt() and 0xFF) shl 16) or ((r[i + 1].toInt() and 0xFF) shl 8) or (r[i + 2].toInt() and 0xFF)
            out.add(Dtc(EcuPoller.formatDtc(code), String.format("%06X", code), r[i + 3].toInt() and 0xFF))
            i += 4
        }
        return out
    }

    /** A 59 01 reply's count. */
    fun parseCount(r: ByteArray?): Int? =
        if (r != null && r.size >= 6 && r[0] == 0x59.toByte() && r[1] == 0x01.toByte())
            ((r[4].toInt() and 0xFF) shl 8) or (r[5].toInt() and 0xFF) else null

    /** Which module a system name (DID F197, e.g. "ESP9.0i") belongs to, among those still unclaimed. */
    fun matchName(name: String, open: Collection<String>): String? {
        val n = name.uppercase()
        return MODULES.firstOrNull { m -> m.uds && m.addr in open && m.hints.any { n.contains(it) } }?.addr
    }

    /**
     * Why Clear can't go ahead now, in plain words; null when the car is stopped. Stopped means the engine
     * off (0 rpm: ignition on, engine off, the usual way to clear) or a known 0 km/h at idle. The speed
     * often isn't read while parked, so 0 rpm alone is enough.
     */
    fun whyNotStopped(kmh: Double?, rpm: Double?): String? = when {
        kmh != null && kmh >= 1.0 -> "Not cleared: the car is moving (${kmh.toInt()} km/h). Stop first."
        rpm != null && rpm >= 1200 -> "Not cleared: the engine is at ${rpm.toInt()} rpm. Let it idle or switch it off."
        rpm != null && rpm < 1.0 -> null
        kmh != null -> null
        rpm != null -> "Not cleared: the engine is running and S1 Dash can't read the speed. Switch the engine off (ignition on) and try again."
        else -> "Not cleared: S1 Dash isn't getting the revs or the speed from the ECU, so it can't tell the car is stopped."
    }

    fun stopped(kmh: Double?, rpm: Double?): Boolean = whyNotStopped(kmh, rpm) == null

    /** Moving or revving: never cleared, not even with "clear anyway". */
    fun moving(kmh: Double?, rpm: Double?): Boolean = (kmh ?: 0.0) >= 1.0 || (rpm ?: 0.0) >= 1200

    fun nrcText(r: ByteArray?): String = if (r != null && r.size >= 3 && r[0] == 0x7F.toByte())
        String.format("refused (NRC %02X)", r[2].toInt() and 0xFF) else "no reply"

    // ---------- state ----------

    private const val P_IDS = "faultIds"          // {"03": 1811, ...} request ids found by the probe
    private const val P_PROBE = "faultProbe"      // the last probe's report
    private val lock = Any()
    @Volatile private var busy = ""                // what's running: "", "scan", "probe", "clear"
    @Volatile private var progress = ""
    @Volatile private var notice = ""
    /** The module (or "all") a Clear was refused for only because the revs and speed couldn't be read. */
    @Volatile private var forceable = ""
    private var results = JSONObject()             // addr -> {state, dtcs, at, count}
    private var lastScanAt = 0L
    private var watchAt = 0L
    private var watchNext = 0
    private val lastCounts = HashMap<String, Int>()
    private var loaded = false
    private var app: Context? = null

    fun init(ctx: Context) {
        app = ctx.applicationContext
        synchronized(lock) {
            if (loaded) return
            loaded = true
            try {
                val f = File(ctx.filesDir, "faults-last.json")
                if (f.exists()) JSONObject(f.readText()).let { results = it.optJSONObject("modules") ?: JSONObject(); lastScanAt = it.optLong("at") }
            } catch (_: Exception) {}
        }
    }

    fun ids(): Map<String, Int> {
        val o = try { JSONObject(DataHub.prefs.getString(P_IDS, "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
        val m = HashMap<String, Int>()
        o.keys().forEach { m[it] = o.optInt(it) }
        m["01"] = 0x7E0
        return m
    }

    private fun saveIds(m: Map<String, Int>) {
        val o = JSONObject(); m.forEach { (k, v) -> if (k != "01") o.put(k, v) }
        DataHub.prefs.edit().putString(P_IDS, o.toString()).apply()
    }

    /** The modules ticked in Fault memory (setting faultMods, empty = every one the bridge can reach). */
    fun chosen(): List<Module> {
        val pick = DataHub.setting("faultMods").split(',').map { it.trim().uppercase() }.filter { it.isNotEmpty() }.toSet()
        return MODULES.filter { it.uds && (pick.isEmpty() || it.addr in pick) }
    }

    fun stateJson(): String = synchronized(lock) {
        val ids = ids()
        val mods = JSONArray()
        MODULES.forEach { m ->
            val r = results.optJSONObject(m.addr)
            mods.put(JSONObject().put("addr", m.addr).put("name", m.name).put("critical", m.critical).put("uds", m.uds)
                .put("id", ids[m.addr]?.let { String.format("%03X", it) } ?: "")
                .put("state", r?.optString("state") ?: if (!m.uds) "vcds" else if (ids[m.addr] == null) "unknown" else "")
                .put("count", r?.optInt("count", -1) ?: -1).put("at", r?.optLong("at") ?: 0)
                .put("dtcs", VagDtc.enrich(m.addr, r?.optJSONArray("dtcs"))).put("msg", r?.optString("msg") ?: ""))
        }
        JSONObject().put("busy", busy).put("progress", progress).put("notice", notice).put("force", forceable).put("at", lastScanAt)
            .put("probe", DataHub.prefs.getString(P_PROBE, "") ?: "").put("modules", mods).toString()
    }

    private fun put(addr: String, o: JSONObject) = synchronized(lock) { results.put(addr, o) }

    /** Text report and CSV of every module's last result (#1382). */
    fun export(): Pair<String, String> = synchronized(lock) {
        VagDtc.export(MODULES.filter { it.uds }.map { Triple(it.addr, it.name, results.optJSONObject(it.addr)) }, null)
    }

    private fun persist(kind: String, touched: List<String>) {
        val ctx = app ?: return
        val now = System.currentTimeMillis()
        synchronized(lock) {
            if (kind == "scan") lastScanAt = now
            try { File(ctx.filesDir, "faults-last.json").writeText(JSONObject().put("at", lastScanAt).put("modules", results).toString()) } catch (_: Exception) {}
            val mods = JSONArray()
            touched.forEach { a -> results.optJSONObject(a)?.let { r ->
                mods.put(JSONObject(r.toString()).put("addr", a).put("name", module(a)?.name ?: a).put("dtcs", VagDtc.enrich(a, r.optJSONArray("dtcs"))))
            } }
            val rec = JSONObject().put("ts", now).put("kind", kind).put("modules", mods)
            try {
                File(ctx.filesDir, "faults-history.jsonl").appendText(rec.toString() + "\n")
                File(ctx.filesDir, "faults-queue.jsonl").appendText(rec.toString() + "\n")
            } catch (_: Exception) {}
        }
        Thread({ send(ctx) }, "s1-faults-send").start()
    }

    // ---------- on the ECU thread ----------

    private fun ask(t: UdsTransport, id: Int, req: ByteArray, timeout: Long = 1500): ByteArray? {
        // an ELM327 only reaches the engine, through its own request()
        val r = if (!t.canAddress && id == 0x7E0) t.request(req, timeout) else t.requestTo(id, replyId(id), req, timeout)
        Thread.sleep(GAP_MS)
        return r
    }

    /** Read the chosen modules' fault codes, one at a time. */
    fun scan(t: UdsTransport) {
        busy = "scan"; notice = if (t.canAddress) "" else "Only the engine: other modules need the SimosTools bridge"
        val ids = ids()
        val list = chosen().filter { ids[it.addr] != null && (t.canAddress || it.addr == "01") }
        val touched = ArrayList<String>()
        var silent = 0
        var lastSilent = ""
        try {
            list.forEachIndexed { i, m ->
                progress = "${m.addr} ${m.name} (${i + 1}/${list.size})"
                val r = ask(t, ids.getValue(m.addr), byteArrayOf(0x19, 0x02, STATUS_MASK.toByte()), 3000)
                val d = parseDtcs(r)
                val now = System.currentTimeMillis()
                touched.add(m.addr)
                if (d == null) {
                    put(m.addr, JSONObject().put("state", if (r == null) "noreply" else "refused").put("msg", nrcText(r)).put("at", now).put("count", -1))
                    if (r == null) {
                        silent++
                        if (silent >= 2) { notice = "Stopped: $lastSilent and ${m.addr} didn't answer in a row. Is the ignition on?"; return }
                        lastSilent = m.addr
                    } else silent = 0
                } else {
                    silent = 0
                    val arr = JSONArray(); d.forEach { arr.put(it.json()) }
                    put(m.addr, JSONObject().put("state", if (d.isEmpty()) "ok" else "faults").put("dtcs", arr).put("count", d.size).put("at", now))
                    lastCounts[m.addr] = d.size
                    if (m.addr == "01") DataHub.put("dtcEcu", d.size.toDouble())
                }
            }
        } finally {
            busy = ""; progress = ""
            updateCritical()
            if (touched.isNotEmpty()) persist("scan", touched)
        }
    }

    /**
     * Find which request ids answer: the known ones first, then (when [sweep]) every free id in
     * [SWEEP]. Asks each for its system name (DID F197), read-only, and matches it to a module.
     */
    fun probe(t: UdsTransport, sweep: Boolean) {
        if (!t.canAddress) { notice = "Finding modules needs the SimosTools bridge"; return }
        busy = "probe"; notice = ""
        val found = HashMap<String, Int>()
        val seen = JSONArray()
        val readName = byteArrayOf(0x22, 0xF1.toByte(), 0x97.toByte())
        fun nameOf(r: ByteArray?): String? = if (r != null && r.size > 3 && r[0] == 0x62.toByte())
            String(r.copyOfRange(3, r.size), Charsets.ISO_8859_1).trim { it <= ' ' } else null
        try {
            val known = MODULES.filter { it.uds && it.addr != "01" }
            known.forEachIndexed { i, m ->
                m.ids.forEach { id ->
                    if (found[m.addr] != null) return@forEach
                    progress = "asking ${String.format("%03X", id)} for ${m.addr} (${i + 1}/${known.size})"
                    val r = ask(t, id, readName, 800)
                    if (r != null) {
                        val n = nameOf(r) ?: ""
                        seen.put(JSONObject().put("id", String.format("%03X", id)).put("name", n).put("reply", BridgeFramer.hex(r, 6)))
                        // a known id that answers counts for its module, even if its name doesn't match the hints
                        val who = matchName(n, known.map { it.addr } - found.keys) ?: m.addr
                        if (found[who] == null) found[who] = id
                    }
                }
            }
            if (sweep) {
                val tried = MODULES.flatMap { it.ids }.toSet()
                val free = SWEEP.filter { it !in tried && it !in found.values }
                free.forEachIndexed { i, id ->
                    progress = "looking at ${String.format("%03X", id)} (${i + 1}/${free.size})"
                    val r = t.requestTo(id, replyId(id), readName, 400, 400)
                    Thread.sleep(GAP_MS)
                    if (r != null) {
                        val n = nameOf(r) ?: ""
                        seen.put(JSONObject().put("id", String.format("%03X", id)).put("name", n).put("reply", BridgeFramer.hex(r, 6)))
                        matchName(n, known.map { it.addr } - found.keys)?.let { found[it] = id }
                    }
                }
            }
            saveIds(found)
            val report = JSONObject().put("at", System.currentTimeMillis()).put("sweep", sweep).put("answered", seen)
                .put("found", JSONObject(found.mapValues { String.format("%03X", it.value) } as Map<*, *>))
            DataHub.prefs.edit().putString(P_PROBE, report.toString()).apply()
            synchronized(lock) {
                MODULES.filter { it.uds && it.addr != "01" && found[it.addr] == null }.forEach {
                    results.put(it.addr, JSONObject().put("state", "notfound").put("msg", "didn't answer the probe").put("count", -1))
                }
            }
            try { app?.let { File(it.filesDir, "faults-probe.json").writeText(report.toString(2)) } } catch (_: Exception) {}
        } finally { busy = ""; progress = "" }
    }

    /** ClearDiagnosticInformation (0x14 FF FF FF) in one module or every chosen one, then read them again. */
    fun clear(t: UdsTransport, which: String, anyway: Boolean = false) {
        val kmh = DataHub.get("ecuSpeed") ?: DataHub.get("speed")
        val rpm = DataHub.get("rpm")
        forceable = ""
        val why = whyNotStopped(kmh, rpm)
        if (why != null && (!anyway || moving(kmh, rpm))) {
            notice = why
            if (!moving(kmh, rpm)) forceable = which
            return
        }
        if (!t.canAddress && which != "01") { notice = "Clearing other modules needs the SimosTools bridge"; return }
        busy = "clear"; notice = ""
        val ids = ids()
        val list = (if (which == "all") chosen() else listOfNotNull(module(which))).filter { it.uds && ids[it.addr] != null }
        val touched = ArrayList<String>()
        try {
            list.forEachIndexed { i, m ->
                progress = "clearing ${m.addr} ${m.name} (${i + 1}/${list.size})"
                val id = ids.getValue(m.addr)
                val r = ask(t, id, byteArrayOf(0x14, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()), 3000)
                val ok = r != null && r.isNotEmpty() && r[0] == 0x54.toByte()
                val d = parseDtcs(ask(t, id, byteArrayOf(0x19, 0x02, STATUS_MASK.toByte()), 3000))
                val arr = JSONArray(); d?.forEach { arr.put(it.json()) }
                put(m.addr, JSONObject().put("state", if (d == null) "noreply" else if (d.isEmpty()) "ok" else "faults")
                    .put("dtcs", arr).put("count", d?.size ?: -1).put("at", System.currentTimeMillis()).put("cleared", ok)
                    .put("msg", if (ok) (if (d.isNullOrEmpty()) "cleared" else "cleared; these came back") else "not cleared: " + nrcText(r)))
                d?.let { lastCounts[m.addr] = it.size }
                touched.add(m.addr)
            }
        } finally {
            busy = ""; progress = ""
            updateCritical()
            if (touched.isNotEmpty()) persist("clear", touched)
        }
    }

    /**
     * While connected: every [WATCH_EVERY_MS] count the faults in one critical module (round robin,
     * 01 is EcuPoller's). A count that goes up raises the alert; other modules are never polled.
     */
    fun watch(t: UdsTransport, now: Long) {
        if (!t.canAddress || busy.isNotEmpty() || now - watchAt < WATCH_EVERY_MS) return
        watchAt = now
        val ids = ids()
        val mods = WATCH.filter { it != "01" && ids[it] != null }
        if (mods.isEmpty()) return
        val addr = mods[watchNext++ % mods.size]
        val n = parseCount(ask(t, ids.getValue(addr), byteArrayOf(0x19, 0x01, STATUS_MASK.toByte()))) ?: return
        val before = lastCounts[addr]
        lastCounts[addr] = n
        if (before != null && n > before) {
            DataHub.status["faultAlert"] = "${module(addr)?.name ?: addr}: new fault"
            DataHub.status["faultAlertAt"] = now.toString()
        }
        synchronized(lock) {
            val r = results.optJSONObject(addr) ?: JSONObject()
            if (r.optInt("count", -1) != n) results.put(addr, r.put("count", n).put("state", if (n == 0) "ok" else "faults").put("at", now).put("msg", "counted while driving; scan for the codes"))
        }
        updateCritical()
    }

    /** Faults in the watched modules other than the engine, for the header chip. */
    private fun updateCritical() {
        val n = WATCH.filter { it != "01" }.sumOf { lastCounts[it] ?: 0 }
        DataHub.put("dtcCrit", n.toDouble())
        if (n == 0) DataHub.status.remove("faultAlert")
    }

    // ---------- upload to s1-logs ----------

    @Volatile private var sending = false

    /** Sends queued scans and clears to the paired s1-logs server (/api/scans). */
    fun send(ctx: Context) {
        if (sending) return
        sending = true
        try {
            val f = File(ctx.filesDir, "faults-queue.jsonl")
            val lines = synchronized(lock) { if (f.exists()) f.readLines().filter { it.isNotBlank() } else emptyList() }
            if (lines.isEmpty()) return
            val body = JSONObject().put("scans", JSONArray(lines.map { JSONObject(it) })).toString().toByteArray()
            val r = LogSync.post(ctx, "/api/scans", body, "application/json") ?: return
            if (r.first in 200..299 || r.first == 400) synchronized(lock) {
                val now = if (f.exists()) f.readLines().filter { it.isNotBlank() } else emptyList()
                f.writeText(now.drop(lines.size).joinToString("") { it + "\n" })
            }
        } catch (_: Exception) {
        } finally { sending = false }
    }
}
