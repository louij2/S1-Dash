package com.louij2.s1dash

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.LinkedBlockingQueue

/** Sends one UDS request to the engine ECU (0x7E0) and returns the reply, or null. */
interface UdsTransport {
    val label: String
    /** Whether multi-frame (ISO-TP) replies come back reliably, e.g. a full DTC list. */
    val multiFrame: Boolean
    fun open(): Boolean
    /** Why [open] failed, if it knows. */
    val lastError: String get() = ""
    fun request(req: ByteArray, timeoutMs: Long = 600, singleFrame: Boolean = false): ByteArray?
    /** Whether [requestTo] can reach other modules (through the gateway) by CAN id. */
    val canAddress: Boolean get() = false
    /** One UDS request to another module: [txId] is its request id, [rxId] its reply id (#1330). */
    fun requestTo(txId: Int, rxId: Int, req: ByteArray, timeoutMs: Long = 1500, minWaitMs: Long = 1000): ByteArray? = null
    fun close()
}

/**
 * Polls the Simos18 ECU through a dongle: the SimosTools BLE ISO-TP bridge, or an
 * ELM327 (for example the steering wheel's dongle, while the wheel is switched off).
 * Only one app can use a dongle at a time.
 */
class EcuPoller(
    private val ctx: Context,
    private val adapter: String,
    private val mac: String,
    private val bridgeName: String,
    private val connect: (() -> UdsTransport)? = null,   // tests: a stand-in for the dongle
) {
    @Volatile private var running = false
    private var thread: Thread? = null
    private var transport: UdsTransport? = null
    private val commands = LinkedBlockingQueue<(UdsTransport) -> Unit>()
    private val guard = PollGuard()
    /** Whether this ECU takes several DIDs per request; cleared after repeated refusals. */
    private var multiOk = true
    private var multiFails = 0
    private val backoff = Backoff()
    /** Unanswered reads in a row on the current connection. */
    private var misses = 0
    /** Map slot (HSL 3E): the table is set once per connection, while stopped; then read about once a second. */
    private var slotTable = false
    private var slotFails = 0
    private var slotAt = 0L
    private var slotGaveUpAt = 0L
    /** The table holds the whole HSL log list ([HslChannels]), not just the two slot bytes. */
    private var tableFull = false
    private var fullFails = 0          // the log list refused or unreadable on this connection: twice = slot bytes only
    private var hslCycles = 0
    private var connectedAt = 0L
    private var infoDone = false       // ECU information read on this connection
    private var autoProbed = false     // the one HSL try with map slot reading off, on this connection
    @Volatile private var slotRetry = false

    /** Settings › Map slots › Test HSL now: forget earlier failures and set the table up again at once. */
    fun mapSlotRetry() { slotRetry = true }

    /**
     * A read went unanswered. Ask again on the same connection a couple of times before
     * hanging up: reconnecting waits 2-30 s, and one lost request shouldn't cost that (#1037).
     * Returns true while it's still worth asking again.
     */
    private fun missedOnLink(t: UdsTransport): Boolean {
        misses++
        if (misses >= MISSES_BEFORE_RECONNECT) { misses = 0; return false }
        DataHub.status["ecu"] = "${noReplyReason(lastReply, t.lastError)}, asking again"
        Thread.sleep(MISS_RETRY_MS)
        return true
    }

    /** The ECU's last single-DID answer, to tell a refusal from silence. */
    private var lastReply: ByteArray? = null

    /** Lets go of the dongle and waits longer each time it fails again, so SimosTools can get in. */
    private fun waitAfterFailure(what: String) {
        val ms = backoff.next()
        DataHub.status["ecu"] = "$what, retrying in ${ms / 1000} s"
        Thread.sleep(ms)
    }

    fun start() {
        running = true
        thread = Thread({ loop() }, "ecu").apply { start() }
    }

    fun stop() {
        running = false
        thread?.interrupt()
        transport?.close()
    }

    fun readDtcs() = commands.offer { t -> readDtcList(t) }

    /** Fault memory for every module (#1330), run on this thread because it owns the bridge. */
    fun faultScan() = commands.offer { t -> FaultScan.scan(t) }
    fun faultProbe(sweep: Boolean) = commands.offer { t -> FaultScan.probe(t, sweep) }
    fun faultClear(which: String, anyway: Boolean = false) = commands.offer { t -> FaultScan.clear(t, which, anyway) }

    /** ECU information page (#1039): read the identification DIDs and the flash record again now. */
    fun readInfo() = commands.offer { t -> readEcuInfo(t) }

    /** Identification DIDs + flash record F15B, gently (a pause between requests). Read-only. */
    private fun readEcuInfo(t: UdsTransport) {
        DataHub.ecuInfoBusy = true
        try {
            val m = LinkedHashMap<String, String>()
            for ((did, key, _) in EcuInfo.DIDS) {
                readDid(t, did)?.let { EcuInfo.text(it) }?.takeIf { it.isNotEmpty() }?.let { m[key] = it }
                Thread.sleep(INFO_GAP_MS)
            }
            m["part"]?.let { DataHub.ecuPart = it }
            readDid(t, 0xF15B)?.let { DataHub.ecuFlashLog = it.joinToString("") { b -> "%02x".format(b) } }
            DataHub.ecuInfo = m
            DataHub.ecuInfoAt = System.currentTimeMillis()
            infoDone = true
        } finally { DataHub.ecuInfoBusy = false }
    }

    /** The ECU's software number and flash record, for the checks around a flash. Multi-frame, so ELM adapters may not manage them. */
    fun readIdentity() = commands.offer { t ->
        readDid(t, 0xF187)?.let { DataHub.ecuPart = String(it, Charsets.ISO_8859_1).trim() }
        DataHub.ecuFlashLog = readDid(t, 0xF15B)?.joinToString("") { "%02x".format(it) } ?: ""
    }

    private fun readDid(t: UdsTransport, did: Int): ByteArray? {
        val r = send(t, byteArrayOf(0x22, (did shr 8).toByte(), did.toByte()), 1500) ?: return null
        if (r.size < 3 || r[0] != 0x62.toByte()) return null
        return r.copyOfRange(3, r.size)
    }

    fun clearDtcs() = commands.offer { t ->
        val r = send(t, byteArrayOf(0x14, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()), 3000)
        if (r != null && r.isNotEmpty() && r[0] == 0x54.toByte()) readDtcList(t)
        else DataHub.ecuDtcJson = JSONObject().put("state", "error").put("message", nrc(r, "Clear refused")).toString()
    }

    private fun loop() {
        val plan = PollPlan(EcuPids.ALL, startReduced = adapter != "bridge")
        var lastDtcCount = 0L
        while (running) {
            try {
                var t = transport
                if (t == null) {
                    // SimosTools has it, maybe logging. Say so and leave it alone rather than keep trying.
                    if (connect == null && adapter == "bridge" && IsoTpBleTransport.heldElsewhere(ctx, mac, bridgeName)) {
                        DataHub.status["ecu"] = "in use by SimosTools"
                        DataHub.status["simos"] = "connected"
                        Thread.sleep(5000)
                        continue
                    }
                    DataHub.status.remove("simos")
                    DataHub.status["ecu"] = "connecting"
                    t = connect?.invoke() ?: if (adapter == "bridge") IsoTpBleTransport(ctx, mac, bridgeName, DataHub.setting("bridgePassword")) else ElmSppTransport(ctx, mac)
                    if (!t.open()) {
                        t.close()
                        waitAfterFailure(t.lastError.ifEmpty { "no adapter" })
                        continue
                    }
                    transport = t
                    misses = 0
                    slotTable = false; slotFails = 0; slotGaveUpAt = 0L; infoDone = false; autoProbed = false
                    tableFull = false; fullFails = 0
                    DataHub.status.remove("hsl")
                    connectedAt = System.currentTimeMillis()
                    guard.reset()
                    multiOk = true
                    multiFails = 0
                    DataHub.status["ecu"] = "connected (${t.label})"
                }
                while (true) {
                    val cmd = commands.poll() ?: break
                    cmd(t)
                }
                if (!guard.warm) {
                    // Only rpm until the engine has been running a while (#767: drops at ignition on),
                    // plus speed and battery while the ECU files check needs them.
                    val keys = guard.coldKeys(CalFlash.checkingBeforeFlash())
                    val rpm = EcuPids.ALL.first { it.key == "rpm" }
                    val ok = readPid(t, rpm)
                    if (ok) EcuPids.ALL.filter { it.key in keys && it.key != "rpm" }.forEach { readPid(t, it) }
                    guard.feedRpm(if (ok) DataHub.get("rpm") else null)
                    if (!ok) {
                        if (missedOnLink(t)) continue
                        DataHub.dropEcuValues()
                        t.close(); transport = null
                        waitAfterFailure(noReplyReason(lastReply, t.lastError))
                        continue
                    }
                    misses = 0
                    backoff.reset()
                    DataHub.status["ecu"] = if (guard.warm) "connected (${t.label})" else "connected (${t.label}), waiting for the engine"
                    DataHub.status.remove("ecuRate")
                    // The map slot is wanted with the engine off too (ignition on, parked): gently, after the ignition-on settle.
                    readMapSlot(t, cold = true)
                    if (!infoDone && System.currentTimeMillis() - connectedAt > INFO_AFTER_MS) readEcuInfo(t)
                    if (!guard.warm) Thread.sleep(PollGuard.PROBE_EVERY_MS)
                    continue
                }
                val started = System.currentTimeMillis()
                val extra = DataHub.extraFastKeys()
                // Recording (or WOT near with auto-record on): every logged value each cycle, not 3 slow ones in turn
                // (#1300). Only on a quick adapter; a slow ELM keeps the core plan.
                val recording = DataHub.logHot()
                val hot = recording && !plan.reduced
                if (recording && hslCycle(t, plan, started)) {
                    if (System.currentTimeMillis() - lastDtcCount > 30_000L) { lastDtcCount = System.currentTimeMillis(); readDtcCount(t) }
                    continue
                }
                val fast = when {
                    hot -> EcuPids.ALL
                    extra.isEmpty() -> plan.fast
                    else -> plan.fast + EcuPids.ALL.filter { it.key in extra && it !in plan.fast }
                }
                val slow = if (hot) emptyList() else plan.nextSlow(DataHub.wantAllValues())
                val readNow = readGroup(t, fast)
                val answered = readNow.size + readGroup(t, slow).size
                plan.record(fast.size + slow.size, System.currentTimeMillis() - started)
                DataHub.setHolds(plan.fastHoldMs(), plan.slowHoldMs(DataHub.wantAllValues()), fast.map { it.key }, DERIVED)
                DataHub.status["ecuData"] = if (plan.reduced) "core" else "full"
                DataHub.status["ecuRate"] = String.format(java.util.Locale.UK, "%.1f", plan.updatesPerSecond)
                derive()
                if (answered > 0) {
                    // With HSL on, the SimosTools-format log is all HSL samples, not a mix of the two.
                    if (!hslReady()) SimosFeed.add(false, SimosCsv.mode22(DataHub::liveGet))
                    DataHub.EcuClock.tick()
                }
                if (readNow.containsAll(DataHub.CLUTCH_INPUTS)) DataHub.feedClutch(DataHub.clutch)
                if (answered == 0) {
                    if (missedOnLink(t)) continue
                    DataHub.dropEcuValues()
                    t.close(); transport = null
                    waitAfterFailure(noReplyReason(lastReply, t.lastError))
                    continue
                }
                misses = 0
                backoff.reset()
                readMapSlot(t, cold = false)
                if (!infoDone && System.currentTimeMillis() - connectedAt > INFO_AFTER_MS) readEcuInfo(t)
                if (System.currentTimeMillis() - lastDtcCount > 30_000L) {
                    lastDtcCount = System.currentTimeMillis()
                    readDtcCount(t)
                }
                // the critical modules' fault counts, one module a minute, only once the engine has run a while (#767)
                if (guard.warm && !DataHub.logHot()) FaultScan.watch(t, System.currentTimeMillis())
            } catch (_: InterruptedException) {
                break
            } catch (e: Exception) {
                DataHub.dropEcuValues()
                transport?.close(); transport = null
                try { waitAfterFailure("error: ${e.javaClass.simpleName}") } catch (_: InterruptedException) { break }
            }
        }
        transport?.close()
        transport = null
        DataHub.status.remove("simos")
        DataHub.dropEcuValues()
    }

    /**
     * The switch patch's active slot and stalk-menu selection, through HSL's RAM logger (see MapSlot).
     * Only on the BLE bridge (it carries the multi-frame table), only when switched on in Settings.
     *
     * Runs with the engine off too ([cold]: ignition on, every 2 s, from 5 s after connecting so it stays
     * clear of the ignition-on CAN drops, #767); before 12-14 it only ran once the engine had been warm for
     * 10 s and waited for a known 0 km/h that the cold loop never reads, so HSL never showed. The table
     * isn't set up while the car is known to be moving. Three failures in a row: say what the ECU
     * answered and try again a minute later.
     */
    private fun readMapSlot(t: UdsTransport, cold: Boolean) {
        if (adapter != "bridge") { DataHub.status.remove("mapSlot"); return }
        val showSlot = DataHub.setting("mapSlot") == "1"
        val kmh = DataHub.get("ecuSpeed") ?: DataHub.get("speed")
        val moving = kmh != null && kmh > 1
        // The log list is only written with the car known to be standing: a speed of 0, or the engine off.
        val standing = !moving && (kmh != null || (DataHub.get("rpm") ?: 9999.0) < PollGuard.RUNNING_RPM)
        val wanted = wantLogList()
        val full = wanted && (standing || (slotTable && tableFull))
        if (wanted && !full) DataHub.status["hsl"] = "sets up when the car is stopped"
        if (!showSlot && !full) { autoProbeHsl(t); return }
        if (!showSlot) DataHub.status.remove("mapSlot")
        val now = System.currentTimeMillis()
        if (slotRetry) { slotRetry = false; slotTable = false; slotFails = 0; slotGaveUpAt = 0L; slotAt = 0L; fullFails = 0 }
        if (cold && now - connectedAt < COLD_SETTLE_MS) { DataHub.status["mapSlot"] = "starting"; return }
        if (now - slotAt < (if (cold) PollGuard.PROBE_EVERY_MS else 1000L)) return
        if (slotFails >= 3) { if (now - slotGaveUpAt < SLOT_RETRY_MS) return; slotFails = 0 }
        slotAt = now
        // The other table is wanted now (the ECU has said which one it is, or the setting changed): swap it when stopped.
        if (!slotTable || (tableFull != full && !moving)) {
            if (moving) {
                if (showSlot) DataHub.status["mapSlot"] = "sets up when the car is stopped"
                return
            }
            slotTable = false
            val (taken, r) = putTable(t) { d -> if (full) HslChannels.frames(d) else listOf(MapSlot.table(d = d)) }
            DataHub.status["mapSlotReply"] = MapSlot.describe(r)
            if (taken) {
                slotTable = true; tableFull = full; slotFails = 0
                if (showSlot) DataHub.status["mapSlot"] = "HSL found, reading"
                if (full) DataHub.status["hsl"] = "list set, reading"
                EcuInfo.learnHsl()
            } else if (full) logListFailed("refused", r)
            else if (++slotFails >= 3) { slotGaveUpAt = now; DataHub.status["mapSlot"] = "no HSL: " + MapSlot.describe(r) + " (tries again in a minute)" }
            else DataHub.status["mapSlot"] = "setting up HSL (" + MapSlot.describe(r) + ")"
            return
        }
        readTable(t)
    }

    /**
     * HSL logging (#1441 follow-up): the ECU is the one the addresses belong to, and it's switched on. The ECU's
     * name is read once per connection ([readEcuInfo]), so never on the strength of an earlier car's.
     */
    private fun wantLogList() = infoDone && fullFails < 2 && DataHub.setting("hslLog") == "1" &&
        HslChannels.forEcu(DataHub.ecuInfo["part"], DataHub.ecuInfo["sw"])

    private fun hslReady() = slotTable && tableFull && DataHub.setting("hslLog") == "1"

    /** The long list didn't work: try once more, then leave it for this connection, so the map slot still reads. */
    private fun logListFailed(what: String, r: ByteArray?) {
        slotTable = false; tableFull = false
        DataHub.status["hsl"] = "list $what (${MapSlot.describe(r)})" + if (++fullFails >= 2) ", logging over mode 22" else ", trying again"
    }

    /** Reads whichever table is set: the map slot from either, and the log list's values when it's that one. */
    private var lastSlot: Int? = null

    private fun readTable(t: UdsTransport): DoubleArray? {
        val r = send(t, MapSlot.read(), 800)
        val values = if (tableFull) HslChannels.decode(r) else null
        val v = if (tableFull && values == null) null else MapSlot.parse(r)
        DataHub.status["mapSlotReply"] = MapSlot.describe(r)
        if (v == null) {
            if (++slotFails >= 3) {
                slotTable = false; slotFails = 0
                if (tableFull) logListFailed("unreadable", r)
                if (DataHub.setting("mapSlot") == "1") DataHub.status["mapSlot"] = "lost (" + MapSlot.describe(r) + "), setting up again"
            }
            return null
        }
        slotFails = 0
        slotAt = System.currentTimeMillis()
        if (DataHub.setting("mapSlot") == "1") {
            DataHub.status["mapSlot"] = "reading (HSL)"
            DataHub.holdLonger(listOf("mapSlotRaw", "mapMenuRaw", "mapSlotNo"), 4_000)
            DataHub.put("mapSlotRaw", v.first.toDouble())
            DataHub.put("mapMenuRaw", v.second.toDouble())
            // The slot as the driver knows it (1-6), logged, and a new peak for each map.
            val slot = MapSlot.slot(v.first, DataHub.setting("mapSlotBase").toIntOrNull() ?: 0)
            slot?.let { DataHub.put("mapSlotNo", it.toDouble()) }
            if (MapSlot.newMap(lastSlot, slot)) DataHub.boostPeak = 0.0
            if (slot != null) lastSlot = slot
        }
        if (values != null) {
            DataHub.status["hsl"] = "ready: ${HslChannels.ALL.size} channels"
            SimosFeed.add(true, values)
        }
        return values
    }

    /**
     * One recording cycle over HSL: every logged channel in one request, where mode 22 needs five, plus the few
     * values the list doesn't have every [SIDE_EVERY] cycles. False = not available or it missed: do a mode 22 cycle.
     */
    private fun hslCycle(t: UdsTransport, plan: PollPlan, started: Long): Boolean {
        if (!hslReady()) return false
        val values = readTable(t) ?: return false
        HslChannels.dash(values).forEach { (k, v) -> DataHub.put(k, v) }
        if (hslCycles++ % SIDE_EVERY == 0) readGroup(t, HslChannels.SIDE)
        // Counted as the channels it carried: a single slow-looking request mustn't put the plan into its reduced mode.
        plan.record(HslChannels.CHANNELS, System.currentTimeMillis() - started)
        DataHub.setHolds(plan.fastHoldMs(), plan.fastHoldMs(), HslChannels.KEYS, DERIVED)
        DataHub.status["ecuData"] = "full"
        DataHub.status["ecuRate"] = String.format(java.util.Locale.UK, "%.1f", plan.updatesPerSecond)
        derive()
        DataHub.EcuClock.tick()
        DataHub.feedClutch(DataHub.clutch)
        misses = 0
        backoff.reset()
        return true
    }

    /**
     * Map slot reading is off: once per connection (after the ignition-on settle) ask HSL once. If it
     * answers, this ECU has the HSL patch, so switch map slot reading on by itself and remember the
     * running build as an HSL build. Not again once the user has switched it off.
     */
    private fun autoProbeHsl(t: UdsTransport) {
        DataHub.status.remove("mapSlot")
        if (autoProbed || DataHub.setting("mapSlotAuto") == "0" || System.currentTimeMillis() - connectedAt < INFO_AFTER_MS) return
        val kmh = DataHub.get("ecuSpeed") ?: DataHub.get("speed")
        if (kmh != null && kmh > 1) return
        autoProbed = true
        val (taken, r) = putTable(t) { d -> listOf(MapSlot.table(d = d)) }
        DataHub.status["mapSlotReply"] = MapSlot.describe(r)
        if (taken) {
            slotTable = true; tableFull = false; slotFails = 0
            DataHub.setSetting("mapSlot", "1")
            DataHub.status["mapSlot"] = "HSL found: map slot reading switched on"
            EcuInfo.learnHsl()
        }
    }

    /**
     * Puts a table into HSL's buffer in the dialect the ECU last took; when the ECU says it doesn't know that
     * sub-function (NRC 12), once more in the other one (#1448: the S1's standalone HSL patch). The same table at
     * the same address either way. Returns whether it was taken, and the ECU's last answer.
     */
    private fun putTable(t: UdsTransport, build: (MapSlot.Dialect) -> List<ByteArray>): Pair<Boolean, ByteArray?> {
        var d = MapSlot.dialect
        var r: ByteArray? = null
        for (attempt in 0..1) {
            val taken = build(d).all { req -> r = send(t, req, 800); MapSlot.tableTaken(r, req) }
            if (taken) { MapSlot.dialect = d; return true to r }
            if (!MapSlot.wrongDialect(r)) break
            d = d.other()
        }
        return false to r
    }

    /** Waits as long as the ceiling needs, then sends. Every request to the ECU goes through here. */
    private fun send(t: UdsTransport, req: ByteArray, timeoutMs: Long = 600, singleFrame: Boolean = false): ByteArray? {
        val wait = guard.waitMs()
        if (wait > 0) Thread.sleep(wait)
        // 3E carries HSL: only its table and read sub-functions, never another (the standalone patch's 3E 10 leaves the program)
        require(req.isEmpty() || req[0] != 0x3E.toByte() || req.size < 2 || req[1] == 0.toByte() || req[1] == 0x80.toByte() || req[1] in MapSlot.SAFE_SUBS) { "3E sub-function not allowed" }
        guard.sent()
        return t.request(req, timeoutMs, singleFrame)
    }

    /**
     * Reads [pids] and returns the keys that answered. Adapters with reliable multi-frame
     * replies (the BLE bridge) get up to 8 DIDs per request; ELM adapters ask one at a time.
     */
    private fun readGroup(t: UdsTransport, pids: List<Pid>): List<String> {
        if (!t.multiFrame || !multiOk || pids.size < 2) return pids.filter { readPid(t, it) }.map { it.key }
        val keys = ArrayList<String>()
        for (chunk in pids.chunked(EcuPids.MAX_PER_REQUEST)) {
            val got = send(t, EcuPids.request(chunk))?.let { EcuPids.decodeMulti(chunk, it) }
            if (got == null) {
                // Refused or didn't line up: ask one at a time, and stop trying after a few in a row.
                if (++multiFails >= 3) multiOk = false
                chunk.filter { readPid(t, it) }.mapTo(keys) { it.key }
                continue
            }
            multiFails = 0
            got.forEach { (k, v) -> DataHub.put(k, v) }
            keys.addAll(got.keys)
        }
        return keys
    }

    private fun readPid(t: UdsTransport, p: Pid): Boolean {
        val req = byteArrayOf(0x22, (p.did shr 8).toByte(), p.did.toByte())
        val r = send(t, req, singleFrame = true)
        lastReply = r
        if (r == null) return false
        if (r.size < 3 || r[0] != 0x62.toByte()) return false
        if ((r[1].toInt() and 0xFF) != (p.did shr 8) || (r[2].toInt() and 0xFF) != (p.did and 0xFF)) return false
        DataHub.put(p.key, EcuPids.decode(p, r, 3))
        return true
    }

    /** Boost is manifold pressure minus atmospheric, in bar. */
    private fun derive() {
        val map = DataHub.get("map")
        val amb = DataHub.get("ambient")
        if (map != null && amb != null) DataHub.put("boost", (map - amb) / 100.0)
        if (amb != null) DataHub.put("ambientBar", amb / 100.0)
        val k = listOf("knock1", "knock2", "knock3", "knock4").mapNotNull { DataHub.get(it) }
        if (k.size == 4) DataHub.put("knockAvg", k.average())
        val lambda = DataHub.get("afr")?.let { it / 14.7 }
        if (lambda != null) DataHub.put("lambda", lambda)
        // Actual minus target, so a gap shows at a glance.
        val mapSp = DataHub.get("mapSp")
        if (map != null && mapSp != null) DataHub.put("boostDev", (map - mapSp) / 100.0)
        DataHub.get("lambdaSp")?.let { sp -> if (lambda != null) DataHub.put("lambdaDev", lambda - sp) }
        dev("fpDi", "fpDiSp", "fpDiDev")
        dev("fpMpi", "fpMpiSp", "fpMpiDev")
    }

    private fun dev(actual: String, target: String, out: String) {
        val a = DataHub.get(actual) ?: return
        val sp = DataHub.get(target) ?: return
        DataHub.put(out, a - sp)
    }

    /** ReadDTCInformation, reportNumberOfDTCByStatusMask (confirmed): a single-frame reply. */
    private fun readDtcCount(t: UdsTransport) {
        val r = send(t, byteArrayOf(0x19, 0x01, 0x08), 1500) ?: return
        if (r.size >= 6 && r[0] == 0x59.toByte()) {
            DataHub.put("dtcEcu", (((r[4].toInt() and 0xFF) shl 8) or (r[5].toInt() and 0xFF)).toDouble())
        }
    }

    /** ReadDTCInformation, reportDTCByStatusMask. Multi-frame when there are more than one or two codes. */
    private fun readDtcList(t: UdsTransport) {
        val r = send(t, byteArrayOf(0x19, 0x02, 0x0D), 3000)
        val out = JSONObject()
        if (r == null || r.size < 3 || r[0] != 0x59.toByte()) {
            out.put("state", "error").put("message", if (t.multiFrame) nrc(r, "No reply") else "This adapter can't read the full list; use the SimosTools dongle")
        } else {
            val arr = JSONArray()
            var i = 3
            while (i + 3 < r.size) {
                val code = ((r[i].toInt() and 0xFF) shl 16) or ((r[i + 1].toInt() and 0xFF) shl 8) or (r[i + 2].toInt() and 0xFF)
                val st = r[i + 3].toInt() and 0xFF
                val raw = String.format("%06X", code)
                arr.put(JSONObject().put("code", VagDtc.code("01", raw)).put("raw", raw)
                    .put("status", st).put("active", st and 0x01 != 0).put("confirmed", st and 0x08 != 0))
                i += 4
            }
            out.put("state", "done").put("dtcs", arr)
            DataHub.put("dtcEcu", arr.length().toDouble())
        }
        DataHub.ecuDtcJson = out.toString()
    }

    private fun nrc(r: ByteArray?, fallback: String): String =
        if (r != null && r.size >= 3 && r[0] == 0x7F.toByte()) String.format("ECU said no (NRC %02X)", r[2]) else fallback

    companion object {
        const val MISSES_BEFORE_RECONNECT = 3
        const val COLD_SETTLE_MS = 5_000L
        const val INFO_AFTER_MS = 8_000L     // ECU information + the HSL try wait this long after connecting (#767)
        const val INFO_GAP_MS = 150L
        const val SLOT_RETRY_MS = 60_000L
        const val MISS_RETRY_MS = 500L
        const val SIDE_EVERY = 8
        /** Worked out from polled values each cycle, so they stay as current as the fast list. */
        private val DERIVED = listOf("boost", "ambientBar", "knockAvg", "lambda", "boostDev", "lambdaDev", "fpDiDev", "fpMpiDev", "clutchSlip", "clutchLoad", "clutchWarn")

        /** A 3-byte DTC in the SAE layout -> "P3019" + failure-type byte. VW modules often don't use it: see [VagDtc]. */
        fun formatDtc(code: Int): String {
            val hi = (code shr 16) and 0xFF
            val letter = "PCBU"[(hi shr 6) and 3]
            return String.format("%c%01X%01X%02X-%02X", letter, (hi shr 4) and 3, hi and 0xF, (code shr 8) and 0xFF, code and 0xFF)
        }
    }
}

/**
 * Why the ECU gave nothing usable. A negative reply (7F 22 xx) means something answered but
 * refused the VW mode-22 request: not a Simos18 engine, so S1 Dash can't read it.
 */
fun noReplyReason(lastReply: ByteArray?, transportError: String): String {
    val r = lastReply
    if (r != null && r.size >= 3 && r[0] == 0x7F.toByte() && r[1] == 0x22.toByte()) {
        return "ECU refused VW data (NRC %02X). Not a VW/Audi Simos18 engine?".format(r[2].toInt() and 0xFF)
    }
    return transportError.ifEmpty { "no ECU reply" }
}
