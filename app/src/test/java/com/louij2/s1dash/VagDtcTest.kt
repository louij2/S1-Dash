package com.louij2.s1dash

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VagDtcTest {
    @Test fun readsVwFaultNumbersLikeVcds() {
        // 12-13 scan vs VCDS: the engine's 0x004D9C is 19868 = U0155, not "P004D-9C"
        val e = VagDtc.describe("01", "004D9C")
        assertEquals(19868, e.num); assertEquals("U0155-00", e.sae)
        assertEquals("19868 · U0155-00 · No Communication with Instrument Cluster", e.line)
        assertEquals("U1111-00", VagDtc.describe("08", "000078").sae)      // was "P0000-78"
        assertEquals("U1121-00", VagDtc.describe("03", "000030").sae)      // the ABS "active" one: a databus message
        assertEquals("U1122-00", VagDtc.describe("44", "105E00").sae)      // not P105E
    }

    @Test fun fallsBackToTheSaeReadingOnlyWhenTheFirstByteIsUsed() {
        assertEquals("U0123-45", VagDtc.describe("10", "C12345").sae)     // not in the table: SAE layout
        val u = VagDtc.describe("08", "000999")
        assertEquals(2457, u.num); assertEquals("", u.sae); assertEquals("2457", u.line)
    }

    @Test fun decodesEngineNumbersWithTheEcusOwnTable() {
        assertEquals(928, EngineDtc.size)
        val misfires = mapOf("003B21" to "P0300", "003B15" to "P0301", "003B18" to "P0302", "003B1B" to "P0303", "003B1E" to "P0304")
        misfires.forEach { (raw, sae) ->
            val i = VagDtc.describe("01", raw)
            assertEquals("$sae-00", i.sae); assertTrue(i.text.contains("Misfire"))
        }
        assertEquals("15125 · P0301-00 · Cylinder 1 Misfire Detected", VagDtc.describe("01", "003B15").line)
        // every engine code VCDS showed on the car agrees with the ECU's table
        mapOf(15072 to "P1570", 17187 to "P0568", 19868 to "U0155", 19870 to "U0146", 19874 to "U0415", 21297 to "U0415",
            21302 to "U0415", 21388 to "P3019", 21630 to "U0164").forEach { (n, sae) -> assertEquals(sae, EngineDtc.sae(n)) }
        assertEquals("", VagDtc.describe("03", "003B15").sae)      // engine only: the same number means something else elsewhere
        assertEquals("17391", VagDtc.code("01", "0043EF"))         // the ECU has no SAE code for it: just the number
    }

    @Test fun correctsTheStoredCode() {
        val d = VagDtc.enrich("01", JSONArray().put(JSONObject().put("raw", "003B15").put("code", "P003B-15"))).getJSONObject(0)
        assertEquals("P0301-00", d.getString("code"))
        assertEquals("48", VagDtc.enrich("08", JSONArray().put(JSONObject().put("raw", "000030").put("code", "P0000-30"))).getJSONObject(0).getString("code"))
        assertEquals("P0301-00 (15125)", VagDtc.label("01", "003B15"))
    }

    @Test fun exportsTextAndCsv() {
        val dtcs = JSONArray().put(JSONObject().put("raw", "004D9C").put("status", 0x2E).put("active", false).put("confirmed", true))
        val r = JSONObject().put("state", "faults").put("at", 1765665000000L).put("dtcs", dtcs).put("msg", "")
        val (txt, csv) = VagDtc.export(listOf(Triple("01", "Engine", r), Triple("16", "Steering column", null)), 64800.0)
        assertTrue(txt.contains("Address 01: Engine"))
        assertTrue(txt.contains("19868 · U0155-00 · No Communication with Instrument Cluster [stored] raw 004D9C"))
        assertTrue(txt.contains("64800 km"))
        val lines = csv.trim().lines()
        assertEquals("module,address,vcds_number,code,description,status,raw,status_byte,scanned_at,km", lines[0])
        assertTrue(lines[1].startsWith("Engine,01,19868,U0155-00,No Communication with Instrument Cluster,stored,004D9C,46,"))
        assertEquals(2, lines.size)    // a module never scanned isn't listed
    }
}
