package com.louij2.s1dash

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/** The real polling loop against a made-up SC8H65 with the HSL patch: warm-up, the table, a recording, and refusals. */
class HslPollTest {
    /** [longList] false: HSL takes only the short table. [silentRead]: takes the long one, but won't read it back. */
    /** [standalone]: BinToolz' SL HSL v1.1 alone, as on the S1 (#1448): only 3E 02 / 3E 04 <table> FF FF, NRC 12 for 3E 32 and 3E 33. */
    private class FakeEcu(val software: String = "0003", val longList: Boolean = true, val silentRead: Boolean = false,
                          val standalone: Boolean = false) : UdsTransport {
        override val label = "test"
        override val multiFrame = true
        val asked: MutableList<String> = Collections.synchronizedList(ArrayList())
        @Volatile var kmh = 0
        private val table = ByteArray(0x400)
        private fun u(b: ByteArray, i: Int) = b[i].toInt() and 0xFF
        override fun open() = true
        override fun close() {}
        override fun request(req: ByteArray, timeoutMs: Long, singleFrame: Boolean): ByteArray? {
            asked += BridgeFramer.hex(req, 8)
            Thread.sleep(5)
            if (req[0] == 0x3E.toByte()) {
                val write = if (standalone) 0x02.toByte() else 0x32.toByte()
                val read = if (standalone) 0x04.toByte() else 0x33.toByte()
                if (req[1] != write && req[1] != read) return byteArrayOf(0x7F, 0x3E, 0x12)
                if (standalone && req[1] == read && (req.size != 8 || u(req, 6) != 0xFF || u(req, 7) != 0xFF)) return byteArrayOf(0x7F, 0x3E, 0x13)
                val at = (u(req, 4) shl 8 or u(req, 5)) - 0xE700
                if (req[1] == write) {
                    if (!longList && req.size > 60) return byteArrayOf(0x7F, 0x3E, 0x31)
                    System.arraycopy(req, 8, table, at, req.size - 8)
                    return byteArrayOf(0x7E, 0, (req.size - 8).toByte())
                }
                val out = arrayListOf<Byte>(0x7E)
                var i = 0
                while (table[i] != 0.toByte()) {
                    val addr = (1..4).fold(0L) { v, k -> (v shl 8) or u(table, i + k).toLong() }
                    val v = when (addr) { 0xD000F801L -> 1; 0xD000F806L -> 1; 0xD0011D6AL -> 3000; 0xD00145BAL -> 32768; 0xD000B987L -> 3; else -> 0 }
                    for (b in 0 until table[i]) out.add((v shr (8 * b)).toByte())
                    i += 5
                }
                return if (silentRead && out.size > 10) byteArrayOf(0x7F, 0x3E, 0x31) else out.toByteArray()
            }
            if (req[0] != 0x22.toByte()) return null
            val out = arrayListOf<Byte>(0x62)
            for (i in 1 until req.size step 2) {
                val did = u(req, i) shl 8 or u(req, i + 1)
                out.add(req[i]); out.add(req[i + 1])
                when (did) {
                    0xF187 -> return out.toByteArray() + "8X0906259  ".toByteArray()
                    0xF189 -> return out.toByteArray() + software.toByteArray()
                }
                val p = EcuPids.ALL.firstOrNull { it.did == did } ?: return byteArrayOf(0x7F, 0x22, 0x31)
                val v = when (p.key) { "rpm" -> 900 * 4; "ecuSpeed" -> kmh * 100; "battery" -> 140; else -> 0 }
                for (b in p.len - 1 downTo 0) out.add((v shr (8 * b)).toByte())
            }
            return out.toByteArray()
        }
    }

    private val prefs = ConcurrentHashMap<String, Any>()
    private var poller: EcuPoller? = null

    private fun setUp(ecu: FakeEcu) {
        val editor = object { var p: SharedPreferences.Editor? = null }
        editor.p = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences.Editor::class.java)) { _, m, a ->
            if (m.name.startsWith("put")) prefs[a[0] as String] = a[1]
            if (m.returnType == SharedPreferences.Editor::class.java) editor.p else if (m.name == "commit") true else null
        } as SharedPreferences.Editor
        val sp = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, m, a ->
            if (m.name == "edit") editor.p else prefs[a[0] as String] ?: a[1]
        } as SharedPreferences
        DataHub::class.java.getDeclaredField("prefs").apply { isAccessible = true }.set(null, sp)
        prefs["mapSlot"] = "1"
        DataHub.status.clear(); DataHub.ecuInfo = emptyMap(); DataHub.dropEcuValues()
        MapSlot.dialect = MapSlot.Dialect.SWITCH
        val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        val ctx = unsafe.javaClass.getMethod("allocateInstance", Class::class.java).invoke(unsafe, ContextWrapper::class.java) as Context
        poller = EcuPoller(ctx, "bridge", "", "", connect = { ecu }).also { it.start() }
    }

    private fun record(on: Boolean) = DataHub.Logger::class.java.getDeclaredField("active").apply { isAccessible = true }.setBoolean(null, on)

    private fun waitFor(what: String, ms: Long = 25_000, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!ok()) { assertTrue("$what; status ${DataHub.status}", System.currentTimeMillis() < end); Thread.sleep(50) }
    }

    @After fun stop() { record(false); poller?.stop(); Thread.sleep(200); DataHub.dropEcuValues(); DataHub.status.clear(); MapSlot.dialect = MapSlot.Dialect.SWITCH }

    /** #1448: the S1's ECU has BinToolz' HSL alone, which said "refused 3E (NRC 12)" to SimosTools' 3E 32. */
    @Test fun recordsOverStandaloneHsl() {
        val ecu = FakeEcu(standalone = true)
        setUp(ecu)
        waitFor("the list is set") { DataHub.status["hsl"]?.startsWith("ready") == true && DataHub.status["ecuData"] != null }
        assertEquals(MapSlot.Dialect.STANDALONE, MapSlot.dialect)
        assertEquals(1.0, DataHub.get("mapSlotRaw")!!, 0.0)
        ecu.kmh = 60
        Thread.sleep(1500)
        val seen = SimosFeed.last()
        record(true)
        Thread.sleep(3000)
        val rows = SimosFeed.after(seen)
        assertTrue("all HSL", rows.all { it.hsl })
        assertTrue("${rows.size} rows in 3 s", rows.size >= 30)
        assertEquals(50.0, DataHub.get("wgFinal")!!, 1e-9)
        val asked = ecu.asked.toList()
        val sub3E = asked.filter { it.startsWith("3E") }.map { it.substring(3, 5) }.toSet()
        assertEquals("only these 3E sub-functions: $sub3E", setOf("32", "02", "04"), sub3E)   // 32 once, refused; never 33 or 10
        assertEquals("the switch-patch table is tried once", 1, asked.count { it.startsWith("3E 32") })
    }

    @Test fun recordsOverHsl() {
        val ecu = FakeEcu()
        setUp(ecu)
        waitFor("the list is set") { DataHub.status["hsl"]?.startsWith("ready") == true && DataHub.status["ecuData"] != null }
        assertEquals(1.0, DataHub.get("mapSlotRaw")!!, 0.0)                // the slot still reads, from the long reply
        ecu.kmh = 60
        Thread.sleep(1500)
        ecu.asked.clear()
        val seen = SimosFeed.last()
        record(true)
        Thread.sleep(3000)
        val rows = SimosFeed.after(seen)
        val asked = ecu.asked.toList()
        println("HSL rows in 3 s: ${rows.size}, requests: ${asked.size}")
        assertTrue("all HSL", rows.all { it.hsl })
        assertTrue("${rows.size} rows in 3 s", rows.size >= 30)            // mode 22 managed about 4 a second
        assertEquals(3000.0, rows.last().v[0], 0.0)
        assertEquals(50.0, DataHub.get("wgFinal")!!, 1e-9)
        assertEquals(3.0, DataHub.get("gear")!!, 0.0)
        assertTrue("battery still read", DataHub.get("battery") != null)
        assertFalse("nothing written while moving", asked.any { it.startsWith("3E 32") })
        assertTrue("never more than 20 requests a second: ${asked.size}", asked.size <= 62)
    }

    @Test fun refusedListKeepsTheMapSlotAndLogsOverMode22() {
        val ecu = FakeEcu(longList = false)
        setUp(ecu)
        waitFor("gives up on the list") { DataHub.status["hsl"]?.contains("mode 22") == true }
        waitFor("warm") { DataHub.status["ecuData"] != null }
        waitFor("map slot back") { DataHub.status["mapSlot"] == "reading (HSL)" }
        val seen = SimosFeed.last()
        record(true)
        Thread.sleep(2500)
        val rows = SimosFeed.after(seen)
        assertTrue(rows.isNotEmpty() && rows.none { it.hsl })
        assertEquals(900.0, rows.last().v[0], 0.0)
        assertNull(DataHub.get("wgFinal"))
    }

    @Test fun unreadableListFallsBackToo() {
        setUp(FakeEcu(silentRead = true))
        waitFor("gives up on the list") { DataHub.status["hsl"]?.contains("mode 22") == true }
        waitFor("map slot back") { DataHub.status["mapSlot"] == "reading (HSL)" }
    }

    @Test fun anotherSoftwareNeverGetsTheseAddresses() {
        val ecu = FakeEcu(software = "0004")
        setUp(ecu)
        waitFor("warm") { DataHub.status["ecuData"] != null }
        Thread.sleep(2500)
        assertNull(DataHub.status["hsl"])
        val writes = ecu.asked.filter { it.startsWith("3E 32") }
        assertTrue("only the short slot table: $writes", writes.isNotEmpty() && writes.all { it.startsWith("3E 32 B0 01 E7 00 00 0B") })
    }
}
