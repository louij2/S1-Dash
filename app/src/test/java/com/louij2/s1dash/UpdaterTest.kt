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

    @Test fun skipsDraftsAndReleasesWithoutAnApk() {
        assertNull(Updater.parseRelease(rel(draft = true)))
        assertNull(Updater.parseRelease(rel(asset = "S1-Dash.zip")))
        assertNull(Updater.parseRelease(rel(digest = null))!!.sha256)
    }
}
