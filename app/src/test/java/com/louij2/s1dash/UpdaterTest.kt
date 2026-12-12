package com.louij2.s1dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    @Test fun versions() {
        assertTrue(Updater.newer("0.1.22", "0.1.21"))
        assertTrue(Updater.newer("v0.2.0", "0.1.99"))
        assertTrue(Updater.newer("0.1.10", "0.1.9"))       // numbers, not text
        assertTrue(Updater.newer("1.0", "0.9.9"))
        assertFalse(Updater.newer("0.1.21", "0.1.21"))
        assertFalse(Updater.newer("0.1.20", "0.1.21"))
        assertFalse(Updater.newer("0.1.22", "?"))           // unknown installed version: don't guess
        assertFalse(Updater.newer("nightly", "0.1.21"))
        assertTrue(Updater.newer("0.1.22", "0.1.21-debug"))
    }

    private fun rel(draft: Boolean = false, asset: String = "S1-Dash-0.1.22.apk", digest: String? = "sha256:ab12") = """
        {"tag_name":"v0.1.22","draft":$draft,"prerelease":false,"body":"What's new\n- trips",
         "assets":[{"name":"notes.txt","browser_download_url":"https://x/notes.txt","size":3},
                   {"name":"$asset","browser_download_url":"https://x/$asset","size":4583893${digest?.let { ",\"digest\":\"$it\"" } ?: ""}}]}"""

    @Test fun parsesTheApk() {
        val r = Updater.parseRelease(rel())!!
        assertEquals("0.1.22", r.version)
        assertEquals("https://x/S1-Dash-0.1.22.apk", r.url)
        assertEquals(4583893L, r.size)
        assertEquals("ab12", r.sha256)
        assertTrue(r.notes.startsWith("What's new"))
    }

    @Test fun releaseListAndNotes() {
        val list = Updater.parseReleases("[" + rel() + "," + rel(draft = true) + "," + rel(asset = "x.zip") + "]")
        assertEquals(1, list.size)
        assertEquals("What's new\n• trips", list[0].notes)
        assertEquals("• BM6 parity\n• Fix", Updater.cleanNotes(
            "## What's Changed\n* BM6 parity by @someone in https://github.com/o/r/pull/45\n- Fix\n\n**Full Changelog**: https://x"))
    }

    @Test fun skipsDraftsAndReleasesWithoutAnApk() {
        assertNull(Updater.parseRelease(rel(draft = true)))
        assertNull(Updater.parseRelease(rel(asset = "S1-Dash.zip")))
        assertNull(Updater.parseRelease(rel(digest = null))!!.sha256)
    }

    @Test fun picksTheS1DashApkByNameAmongOthers() {
        // #1334: one release may carry a DashDeck APK as well; the order of the assets mustn't matter.
        fun two(first: String, second: String) = """{"tag_name":"v0.2.0","draft":false,"prerelease":false,"body":"",
            "assets":[{"name":"$first","browser_download_url":"https://x/$first","size":1},
                      {"name":"$second","browser_download_url":"https://x/$second","size":2}]}"""
        assertEquals("https://x/S1-Dash-0.2.0.apk", Updater.parseRelease(org.json.JSONObject(two("DashDeck-0.2.0.apk", "S1-Dash-0.2.0.apk")))!!.url)
        assertEquals("https://x/S1-Dash-0.2.0.apk", Updater.parseRelease(org.json.JSONObject(two("S1-Dash-0.2.0.apk", "DashDeck-0.2.0.apk")))!!.url)
        assertNull(Updater.parseRelease(org.json.JSONObject(two("DashDeck-0.2.0.apk", "notes.txt"))))   // no S1 Dash APK: not an update for us
        assertNull(Updater.parseRelease(org.json.JSONObject(two("app-release.apk", "S1-Dash.zip"))))
    }
}
