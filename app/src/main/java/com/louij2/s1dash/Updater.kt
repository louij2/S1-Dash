package com.louij2.s1dash

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Updates straight from the GitHub releases, inside the app: check, download, check the file, install.
 *
 * - Checks at most every 6 hours (and from Settings), only over a network that really reaches the internet,
 *   so the OpenHaldex Wi-Fi is never used for it.
 * - The download must match the release's size and SHA-256, and be signed with the same key as the app
 *   that's installed; anything else is deleted.
 * - Installing always needs a tap, never while moving, and Android shows its own confirm screen.
 */
object Updater {
    const val REPO = "louij2/S1-Dash"
    private const val CHECK_EVERY_MS = 6 * 3600_000L

    @Volatile private var status = "idle"     // idle, checking, uptodate, available, downloading, ready, installing, error
    @Volatile private var error = ""
    @Volatile private var progress = 0
    @Volatile private var release: Release? = null
    @Volatile private var busy = false

    data class Release(val version: String, val notes: String, val url: String, val size: Long, val sha256: String?, val date: String = "")
    @Volatile private var all: List<Release> = emptyList()

    /** True when [latest] is a higher x.y.z than [current]. Anything that isn't a version is never newer. */
    fun newer(latest: String, current: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").split(".").map { it.takeWhile(Char::isDigit) }
            .takeIf { p -> p.size >= 2 && p.all { it.isNotEmpty() } }?.map { it.toInt() }
        val a = parts(latest) ?: return false
        val b = parts(current) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** The release JSON from the GitHub API, down to what the updater needs. Null if it has no APK. */
    fun parseRelease(json: String): Release? = parseRelease(JSONObject(json))

    /** The releases list from the GitHub API (newest first), skipping drafts, pre-releases and ones without an APK. */
    fun parseReleases(json: String): List<Release> {
        val a = org.json.JSONArray(json)
        return (0 until a.length()).mapNotNull { parseRelease(a.getJSONObject(it)) }
    }

    /** GitHub's generated notes, readable on the dash: bullets kept, "by @x in https://…" and the changelog link dropped. */
    fun cleanNotes(md: String): String = md.lines().mapNotNull { l ->
        val t = l.trim()
        when {
            t.isEmpty() || t.startsWith("**Full Changelog**") || t.startsWith("## ") -> null
            else -> t.replace(Regex("""\s+by @\S+ in https://\S+$"""), "").replace(Regex("^[*-] "), "• ")
        }
    }.joinToString("\n")

    /** This app's APK by name: a release can carry other APKs (a generic DashDeck build, #1334), which must never install over S1 Dash. */
    val APK_NAME = Regex("""S1-Dash-[0-9][^/]*\.apk""")

    fun parseRelease(o: JSONObject): Release? {
        if (o.optBoolean("draft") || o.optBoolean("prerelease")) return null
        val assets = o.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (!APK_NAME.matches(a.optString("name"))) continue
            val digest = a.optString("digest", "").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
            return Release(o.optString("tag_name").removePrefix("v"), cleanNotes(o.optString("body", "")),
                a.getString("browser_download_url"), a.optLong("size"), digest, o.optString("published_at", "").take(10))
        }
        return null
    }

    fun current(ctx: Context) = BuildConfigInfo.version(ctx)

    fun json(ctx: Context): String {
        val r = release
        return JSONObject().put("current", current(ctx)).put("status", status).put("error", error).put("progress", progress)
            .put("latest", r?.version ?: JSONObject.NULL).put("notes", r?.notes?.take(600) ?: "")
            .put("checkedAt", DataHub.prefs.getLong("updChecked", 0))
            .put("canInstall", Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()).toString()
    }

    /** Called when the app comes to the front; does nothing if checked recently or switched off. */
    fun maybeCheck(ctx: Context) {
        if (DataHub.setting("updateCheck") == "0") return
        if (System.currentTimeMillis() - DataHub.prefs.getLong("updChecked", 0) < CHECK_EVERY_MS) return
        check(ctx)
    }

    fun check(ctx: Context) {
        if (busy) return
        busy = true; status = "checking"; error = ""
        val app = ctx.applicationContext
        Thread({
            try {
                val r = parseRelease(get(app, "https://api.github.com/repos/$REPO/releases/latest"))
                DataHub.prefs.edit().putLong("updChecked", System.currentTimeMillis()).apply()
                release = r
                status = if (r != null && newer(r.version, current(app))) "available" else "uptodate"
                if (status == "available") {
                    val f = apkFile(app, r!!.version)
                    if (f.exists() && f.length() == r.size) status = "ready"
                    else if (DataHub.setting("updateAuto") != "0") { busy = false; download(app); return@Thread }
                }
            } catch (e: Exception) { status = "error"; error = "Couldn't reach GitHub: " + (e.message ?: e.javaClass.simpleName) }
            busy = false
        }, "s1-update-check").start()
    }

    /** Blocking: the last 20 releases, for the list in Settings. JSON {current, list:[{version,date,notes,newer,installed}]} or {error}. */
    fun releases(ctx: Context): String {
        val cur = current(ctx)
        return try {
            all = parseReleases(get(ctx.applicationContext, "https://api.github.com/repos/$REPO/releases?per_page=20"))
            val arr = org.json.JSONArray()
            all.forEach { r ->
                arr.put(JSONObject().put("version", r.version).put("date", r.date).put("notes", r.notes.take(800))
                    .put("newer", newer(r.version, cur)).put("installed", r.version == cur))
            }
            JSONObject().put("current", cur).put("list", arr).toString()
        } catch (e: Exception) {
            JSONObject().put("current", cur).put("error", "Couldn't reach GitHub: " + (e.message ?: e.javaClass.simpleName)).toString()
        }
    }

    /** Picks a release from the list: downloads it (checked as usual); Install then puts it on. */
    fun choose(ctx: Context, version: String): String {
        val r = all.firstOrNull { it.version == version } ?: return "Open the list again"
        if (newer(current(ctx), r.version)) return "Android can't go back to an older version without uninstalling S1 Dash (which loses its settings)"
        if (busy) return "Busy: wait for the download to finish"
        release = r
        val f = apkFile(ctx, r.version)
        if (f.exists() && f.length() == r.size) { status = "ready"; return "" }
        download(ctx); return ""
    }

    fun download(ctx: Context) {
        val r = release ?: return
        if (busy) return
        busy = true; status = "downloading"; progress = 0; error = ""
        val app = ctx.applicationContext
        Thread({
            val dir = File(app.filesDir, "update").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }      // older downloads
            val part = File(dir, "download.part")
            try {
                val c = open(app, r.url)
                c.inputStream.use { inp ->
                    part.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024); var n: Int; var got = 0L
                        val md = MessageDigest.getInstance("SHA-256")
                        while (inp.read(buf).also { n = it } >= 0) {
                            out.write(buf, 0, n); md.update(buf, 0, n); got += n
                            if (r.size > 0) progress = (got * 100 / r.size).toInt()
                        }
                        if (r.size > 0 && got != r.size) throw Exception("download was cut short")
                        val hex = md.digest().joinToString("") { "%02x".format(it) }
                        if (r.sha256 != null && !hex.equals(r.sha256, true)) throw Exception("the file doesn't match the release")
                    }
                }
                if (!sameSigner(app, part)) throw Exception("the file isn't signed like this app, so it was deleted")
                part.renameTo(apkFile(app, r.version))
                status = "ready"; progress = 100
            } catch (e: Exception) {
                part.delete(); status = "error"; error = "Download failed: " + (e.message ?: e.javaClass.simpleName)
            }
            busy = false
        }, "s1-update-download").start()
    }

    /** Starts the install. Returns a short reason when it can't, or "" when Android takes over. */
    fun install(act: Activity): String {
        val r = release ?: return "Check for updates first"
        val f = apkFile(act, r.version)
        if (!f.exists()) return "Download it first"
        val kmh = DataHub.liveGet("ecuSpeed") ?: DataHub.liveGet("speed") ?: 0.0
        if (kmh > 3) return "Stop the car first: the dash restarts while it updates"
        if (Build.VERSION.SDK_INT >= 26 && !act.packageManager.canRequestPackageInstalls()) {
            act.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + act.packageName)))
            return "Allow S1 Dash to install apps, then press Install again"
        }
        return try {
            val pi = act.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(act.packageName)
                if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val id = pi.createSession(params)
            pi.openSession(id).use { s ->
                s.openWrite("s1dash.apk", 0, f.length()).use { out -> f.inputStream().use { it.copyTo(out) }; s.fsync(out) }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val cb = PendingIntent.getBroadcast(act, id, Intent(act, UpdateReceiver::class.java).setAction(UpdateReceiver.RESULT), flags)
                s.commit(cb.intentSender)
            }
            status = "installing"; ""
        } catch (e: Exception) { status = "error"; error = "Install failed: " + (e.message ?: ""); error }
    }

    fun installFailed(msg: String) { status = "error"; error = "Install failed: $msg" }

    private fun apkFile(ctx: Context, v: String) = File(File(ctx.filesDir, "update"), "S1-Dash-$v.apk")

    @Suppress("DEPRECATION")
    private fun sameSigner(ctx: Context, apk: File): Boolean {
        val pm = ctx.packageManager
        val flag = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val theirs = pm.getPackageArchiveInfo(apk.path, flag) ?: return false
        if (theirs.packageName != ctx.packageName) return false
        val mine = pm.getPackageInfo(ctx.packageName, flag)
        fun certs(p: android.content.pm.PackageInfo) =
            (if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.apkContentsSigners else p.signatures)?.map { it.toCharsString() }?.toSet() ?: emptySet()
        val a = certs(theirs); val b = certs(mine)
        return a.isNotEmpty() && a == b
    }

    /** A connection through a network that has been checked to reach the internet (not the OpenHaldex Wi-Fi). */
    private fun open(ctx: Context, url: String): HttpURLConnection {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        val net = cm.activeNetwork?.takeIf { validated(cm, it) } ?: cm.allNetworks.firstOrNull { validated(cm, it) }
            ?: throw Exception("no internet connection")
        val c = net.openConnection(URL(url)) as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 30_000; c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "S1-Dash-updater")
        c.setRequestProperty("Accept", "application/vnd.github+json")
        if (c.responseCode !in 200..299) throw Exception("HTTP ${c.responseCode}")
        return c
    }

    private fun validated(cm: ConnectivityManager, n: android.net.Network) = cm.getNetworkCapabilities(n)?.let {
        it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    } == true

    private fun get(ctx: Context, url: String) = open(ctx, url).inputStream.bufferedReader().use { it.readText() }
}

/** Android's answer to the install, and the restart after an update. */
class UpdateReceiver : BroadcastReceiver() {
    companion object { const val RESULT = "com.louij2.s1dash.UPDATE_RESULT" }

    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            RESULT -> when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION") val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                    confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { ctx.startActivity(it) }
                }
                PackageInstaller.STATUS_SUCCESS -> {}
                else -> Updater.installFailed(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "cancelled")
            }
            Intent.ACTION_MY_PACKAGE_REPLACED -> try {
                File(ctx.filesDir, "update").listFiles()?.forEach { it.delete() }
                ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {}
        }
    }
}
