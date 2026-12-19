package com.louij2.s1dash

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HslChannelsTest {
    @get:Rule val tmp = TemporaryFolder()

    /** An ECU with the HSL patch: keeps the table it's sent and answers the read from [ram]. */
    private class FakeHsl(val ram: Map<Long, Int>) {
        val table = ByteArray(0x400)
        fun u8(b: ByteArray, i: Int) = b[i].toInt() and 0xFF
        fun request(q: ByteArray): ByteArray {
            val at = ((u8(q, 2).toLong() shl 24) or (u8(q, 3).toLong() shl 16) or (u8(q, 4).toLong() shl 8) or u8(q, 5).toLong()) - 0xB001E700L
            if (q[1] == 0x32.toByte()) {
                val n = (u8(q, 6) shl 8) or u8(q, 7)
                assertEquals(q.size - 8, n)
                System.arraycopy(q, 8, table, at.toInt(), n)
                return byteArrayOf(0x7E, 0, n.toByte())
            }
            val out = arrayListOf<Byte>(0x7E)
            var i = 0
            while (table[i] != 0.toByte()) {
                val a = (1..4).fold(0L) { v, k -> (v shl 8) or u8(table, i + k).toLong() }
                for (b in 0 until table[i]) out.add(((ram[a] ?: 0) shr (8 * b)).toByte())
                i += 5
            }
            return out.toByteArray()
        }
    }

    private val pull = mapOf(
        0xD000F801L to 2, 0xD000F806L to 3,
        0xD0011D6AL to 4200, 0xD00120F0L to 30150, 0xD0011F22L to 12060, 0xD0012216L to 31356, 0xD001468EL to 31000,
        0xD0000DD4L to 128, 0xD0000DD7L to 124, 0xD0000DD5L to 120, 0xD0000DD6L to 128,
        0xD000B987L to 3, 0xD000B9BBL to 135, 0xD0013744L to 2638, 0xD0011A7CL to 870, 0xD001209CL to 760,
        0xD0014C08L to (-320 and 0xFFFF), 0xD00145BAL to 32768, 0xD00145AEL to 16384, 0xD000B47AL to 5, 0xD0016BD8L to (-3277 and 0xFFFF),
        0xD00119D4L to 8192, 0xD0011EDCL to 4718, 0xD0012864L to 1024,
    )

    private fun sample(ram: Map<Long, Int> = pull): DoubleArray {
        val ecu = FakeHsl(ram)
        for (f in HslChannels.frames(MapSlot.Dialect.SWITCH)) assertTrue(MapSlot.tableTaken(ecu.request(f), f))
        return HslChannels.decode(ecu.request(MapSlot.read(MapSlot.Dialect.SWITCH)))!!
    }

    private fun DoubleArray.of(name: String) = this[HslChannels.ALL.indexOfFirst { it.name == name }]

    @Test fun tableIsCutUpLikeSimosTools() {
        val f = HslChannels.frames(MapSlot.Dialect.SWITCH)
        assertEquals(2, f.size)
        assertEquals(0x8F, f[0].size - 8)
        assertEquals("3E 32 B0 01 E7 00 00 8F", BridgeFramer.hex(f[0].copyOf(8), 8))
        assertEquals("3E 32 B0 01 E7 8F", BridgeFramer.hex(f[1].copyOf(6), 6))          // straight after the first piece
        assertEquals(0, f[1].last().toInt())
        assertEquals(HslChannels.CHANNELS * 5 + 1, f.sumOf { it.size - 8 })
        // the two slot bytes first, as in the short table
        assertArrayEquals(MapSlot.table(d = MapSlot.Dialect.SWITCH).copyOfRange(8, 18), f[0].copyOfRange(8, 18))
    }

    @Test fun decodesAPull() {
        val v = sample()
        assertEquals(4200.0, v.of("Engine Speed"), 1e-9)
        assertEquals(250.0, v.of("MAP"), 0.01)
        assertEquals(1.5, v.of("Boost"), 0.001)
        assertEquals(-1.5, v.of("Knock Cyl 2"), 1e-6)       // the last of the four bytes
        assertEquals(-3.0, v.of("Knock Cyl 3"), 1e-6)
        assertEquals(95.0, v.of("Oil Temp"), 1e-9)
        assertEquals(700.0, v.of("LPFP_FP"), 0.1)           // kPa
        assertEquals(7.0, v.of("FP MPI"), 0.001)            // the same reading in bar
        assertEquals(-10.0, v.of("Torque"), 1e-9)           // signed
        assertEquals(-10.0, v.of("WG I Value"), 0.01)
        assertEquals(50.0, v.of("WG Pos Final"), 1e-9)
        assertEquals(1.0, v.of("Exh Flow Fac"), 1e-9)
        assertEquals(5.0, v.of("Comb Mode"), 1e-9)
        assertEquals(100.0, v.of("Fuel Flow SP"), 0.01)
        assertEquals(50.0, v.of("Wastegate"), 1e-9)
        assertEquals(760 / 4200.0 * 8333.3333, v.of("Airmass"), 0.01)
    }

    @Test fun mapSlotReadsFromTheLongReplyToo() {
        val ecu = FakeHsl(pull)
        HslChannels.frames(MapSlot.Dialect.SWITCH).forEach { ecu.request(it) }
        assertEquals(2 to 3, MapSlot.parse(ecu.request(MapSlot.read(MapSlot.Dialect.SWITCH))))
    }

    @Test fun wrongRepliesAreNotReadings() {
        assertNull(HslChannels.decode(null))
        assertNull(HslChannels.decode(byteArrayOf(0x7F, 0x3E, 0x31)))
        assertNull(HslChannels.decode(ByteArray(HslChannels.REPLY_SIZE - 1).also { it[0] = 0x7E }))   // cut short
        assertNull(HslChannels.decode(ByteArray(78).also { it[0] = 0x7E }))                          // SimosTools' own list
    }

    @Test fun onlyThisSoftware() {
        assertTrue(HslChannels.forEcu("8X0906259  ", "0003"))
        assertFalse(HslChannels.forEcu("8X0906259", "0004"))
        assertFalse(HslChannels.forEcu("8X0906259B", "0003"))
        assertFalse(HslChannels.forEcu("5G0906259L", "0002"))
        assertFalse(HslChannels.forEcu(null, null))
    }

    @Test fun dashValues() {
        val d = HslChannels.dash(sample())
        assertEquals(3.0, d["gear"]!!, 1e-9)
        assertEquals(7.0, d["fpMpi"]!!, 0.001)              // bar, whichever column it came from
        assertEquals(870 / 1024.0 * 14.7, d["afr"]!!, 1e-9)
        assertEquals(9.0, HslChannels.dash(sample(pull + (0xD000B987L to 0)))["gear"]!!, 1e-9)   // neutral, as mode 22 shows it
        // everything mode 22 gives is still read: in the list, worked out, or in the side request
        val covered = d.keys + HslChannels.SIDE.map { it.key }
        assertTrue((EcuPids.ALL.map { it.key } - covered).toString(), covered.containsAll(EcuPids.ALL.map { it.key }))
        assertTrue(HslChannels.SIDE.size in 1..EcuPids.MAX_PER_REQUEST)
        assertTrue(DataHub.LOG_COLUMNS.containsAll(HslChannels.NEW_KEYS))
        assertEquals(DataHub.LOG_COLUMNS.size, DataHub.LOG_COLUMNS.distinct().size)
    }

    private fun write(rows: List<SimosRow>): List<File> {
        val dir = File(tmp.root, "simostools")
        SimosCsv(dir, SimosCsv.baseFor("s1dash_auto_2026-12-15_18-00-00.csv"), "0.1.54").apply { write(rows); close() }
        return dir.listFiles()!!.sortedBy { it.name }
    }

    @Test fun simosToolsFile() {
        val v = sample()
        val f = write(listOf(SimosRow(1, 1000, true, v), SimosRow(2, 1070, true, v))).single()
        assertEquals("simos_auto_2026-12-15_18-00-00.csv", f.name)
        val l = f.readLines()
        assertTrue(l[0].startsWith("Time,Engine Speed (rpm),Boost (bar),PUT (kpa),"))
        assertTrue(l[0].endsWith(",SimosTools [S1 Dash 0.1.54:HSL]"))     // YakTuner drops the last column: it must be this one
        assertTrue(l[2].startsWith("0.070,4200.000,1.5"))
        assertTrue(l[2].endsWith(",0"))
        assertEquals(1, l.map { it.split(',').size }.distinct().size)
        assertTrue(l[0].indexOf("LPFP_FP (") < l[0].indexOf("FP MPI ("))
        // and it replays here as a SimosTools log
        val r = LogReplay.parse(f.readText())
        assertEquals("SimosTools", r.format)
        assertEquals(50.0, r.at(0)["wgFinal"]!!, 1e-9)
        assertEquals(7.0, r.at(0)["fpMpi"]!!, 0.01)
        assertTrue(r.keys.containsAll(HslChannels.KEYS))
    }

    @Test fun mode22FileHasTheSameNames() {
        val dash = mapOf("rpm" to 3000.0, "gear" to 9.0, "fpMpi" to 7.0, "map" to 180.0)
        val f = write(listOf(SimosRow(1, 0, false, SimosCsv.mode22(dash::get)))).single().readLines()
        val row = f[0].split(',').zip(f[1].split(',')).toMap()
        assertEquals("700.000", row["LPFP_FP (kpa)"])
        assertEquals("0.000", row["Gear ()"])
        assertEquals("", row["PUT (kpa)"])                   // no reading: blank, never a made-up 0
        assertNull(row["WG Pos Final (%)"])                  // mode 22 doesn't have it
        assertNotNull(row["SimosTools [S1 Dash 0.1.54:mode 22]"])
    }

    @Test fun aChangeOfSourceStartsAnotherFile() {
        val m = SimosCsv.mode22 { 1.0 }
        val files = write(listOf(SimosRow(1, 0, true, sample()), SimosRow(2, 100, false, m), SimosRow(3, 200, false, m)))
        assertEquals(listOf("simos_auto_2026-12-15_18-00-00-2.csv", "simos_auto_2026-12-15_18-00-00.csv"), files.map { it.name })
        assertEquals(3, files[0].readLines().size)
    }

    @Test fun neverUploadedAsWellAsTheDashLog() {
        assertTrue(LogSync.isSimosCopy("simos_2026-12-15_18-00-00.csv"))
        assertFalse(LogSync.isDashLog("simos_2026-12-15_18-00-00.csv"))
        assertFalse(LogSync.isSimosLog("simos_2026-12-15_18-00-00.csv"))
    }

    /** HSL_OUT=<file>: writes a made-up pull there, to try in YakTuner and ECUxPlot. */
    @Test fun writesASampleWhenAsked() {
        val out = System.getenv("HSL_OUT") ?: return
        val rows = (0..200).map { i ->
            SimosRow(i.toLong(), i * 60L, true, sample(pull + (0xD0011D6AL to 2500 + i * 20) + (0xD00120F0L to 24000 + i * 40)))
        }
        val f = write(rows).single()
        f.copyTo(File(out), overwrite = true)
    }
}
