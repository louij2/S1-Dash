package com.louij2.s1dash

import android.content.ContentValues
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Sends finished logs to an s1-logs server (#947), its own and SimosTools' (#946). Store and forward:
 *
 * - Logs are always written on this device first (as before), and a copy goes to Documents/S1Dash/logs
 *   so it outlives an uninstall. Nothing waits for a connection.
 * - A background job (WorkManager, needs a network) sends whatever hasn't gone yet: after each log,
 *   every 15 minutes, and on "Sync now". It uses the default network, so it goes through Tailscale when
 *   that's on, and never through a Wi-Fi without internet (the OpenHaldex hotspot).
 * - The server dedupes by content, so a resend is harmless. A device token comes from pairing with a
 *   6-digit code shown on the server's /devices page.
 * - SimosTools logs come from a folder picked once (Android's folder picker; Android 13 keeps sync
 *   apps out of app folders). Its raw CAN dumps are skipped.
 */
object LogSync {
    private const val P_TOKEN = "logToken"
    private const val P_DEVICE = "logDeviceName"
    private const val P_PAIRED_AT = "logPairedAt"
    private const val P_DONE = "logSynced"
    private const val P_MIRRORED = "logMirrored"
    private const val P_LAST = "logLastUpload"
    private const val P_MSG = "logSyncMsg"
    private const val P_TREE = "simosTree"
    private const val P_FOLDER = "logFolderTree"   // where finished S1 Dash logs are copied; unset = Documents/S1Dash/logs
    private const val SETTLE_MS = 30_000L    // a file still being written is left alone

    @Volatile private var running = false
    @Volatile private var pendingCount = -1
    @Volatile private var countedAt = 0L

    data class Item(val key: String, val name: String, val modified: Long, val dash: Boolean, val open: () -> InputStream?)

    // ---------- pure helpers (unit-tested) ----------

    fun isSimosLog(name: String) = name.startsWith("simostools-") && !name.startsWith("simostools-CAN") && name.endsWith(".csv")
    /** S1 Dash's own log written again in SimosTools' format ([SimosCsv]): never uploaded, or s1-logs would have each pull twice. */
    fun isSimosCopy(name: String) = name.startsWith(SimosCsv.PREFIX) && name.endsWith(".csv")
    fun isDashLog(name: String) = name.startsWith("s1dash_") && name.endsWith(".csv")

    /** Whether the server should post its check results: only for a real drive, not an idle or short log. */
    fun worthNotifying(csv: String): Boolean {
        val lines = csv.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.size < 2) return false
        val head = lines[0].split(",")
        val rpmCol = head.indexOf("rpm")
        val lastMs = lines.last().substringBefore(",").toDoubleOrNull() ?: return false
        val maxRpm = if (rpmCol < 0) 0.0 else lines.drop(1).maxOf { it.split(",").getOrNull(rpmCol)?.toDoubleOrNull() ?: 0.0 }
        return lastMs >= 30_000 && maxRpm >= 3500
    }

    fun multipartHead(boundary: String, fields: Map<String, String>, fileName: String): ByteArray {
        val sb = StringBuilder()
        for ((k, v) in fields) sb.append("--$boundary\r\nContent-Disposition: form-data; name=\"$k\"\r\n\r\n$v\r\n")
        sb.append("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"${fileName.replace("\"", "")}\"\r\nContent-Type: text/csv\r\n\r\n")
        return sb.toString().toByteArray()
    }

    // ---------- scheduling ----------

    fun schedule(ctx: Context) {
        if (!configured(ctx)) return
        val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("logsync",
            ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<Job>(15, TimeUnit.MINUTES).setConstraints(net).build())
    }

    /** Right away when there's a network (after a log ends, or "Sync now"). */
    fun kick(ctx: Context) {
        // The shared copy (Documents/S1Dash/logs) doesn't wait for pairing or a network.
        val app = ctx.applicationContext
        Thread({ try { mirror(app) } catch (_: Exception) {} }, "s1-logmirror").start()
        if (!configured(ctx)) return
        val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("logsync-now", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<Job>().setConstraints(net).build())
    }

    class Job(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
        override fun doWork(): Result {
            DataHub.init(applicationContext)
            return when (sync(applicationContext)) { Outcome.RETRY -> Result.retry(); else -> Result.success() }
        }
    }

    // ---------- state ----------

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("s1dash", Context.MODE_PRIVATE)
    private fun server(ctx: Context) = (prefs(ctx).getString("logServer", "") ?: "").trim().trimEnd('/')
    fun configured(ctx: Context) = server(ctx).isNotEmpty() && !prefs(ctx).getString(P_TOKEN, null).isNullOrEmpty()

    fun stateJson(ctx: Context): String {
        val p = prefs(ctx)
        // The Car page asks about once a second; the folder listing is cached for 30 s.
        if (System.currentTimeMillis() - countedAt > 30_000 && !running) {
            pendingCount = try { pending(ctx).size } catch (_: Exception) { -1 }
            countedAt = System.currentTimeMillis()
        }
        val pending = pendingCount
        val tree = p.getString(P_TREE, null)
        return JSONObject().put("server", server(ctx)).put("paired", if (configured(ctx)) p.getString(P_DEVICE, "") else JSONObject.NULL)
            .put("pending", pending).put("last", p.getLong(P_LAST, 0)).put("msg", p.getString(P_MSG, "") ?: "")
            .put("running", running).put("simos", tree?.let { folderLabel(Uri.parse(it)) } ?: JSONObject.NULL)
            .put("folder", p.getString(P_FOLDER, null)?.let { folderLabel(Uri.parse(it)) } ?: "Documents/S1Dash/logs").toString()
    }

    private fun say(ctx: Context, msg: String) { prefs(ctx).edit().putString(P_MSG, msg).apply() }
    private fun folderLabel(u: Uri) = try { DocumentsContract.getTreeDocumentId(u).substringAfter(':').ifEmpty { "picked folder" } } catch (_: Exception) { "picked folder" }

    fun setSimosFolder(ctx: Context, tree: Uri) {
        try { ctx.contentResolver.takePersistableUriPermission(tree, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
        prefs(ctx).edit().putString(P_TREE, tree.toString()).apply()
        countedAt = 0
        kick(ctx)
    }

    /** Copies of finished logs go to this folder from now on (all logs are copied there once). Null = back to Documents/S1Dash/logs. */
    fun setLogFolder(ctx: Context, tree: Uri?) {
        if (tree != null) try {
            ctx.contentResolver.takePersistableUriPermission(tree, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (_: Exception) {}
        prefs(ctx).edit().apply { if (tree == null) remove(P_FOLDER) else putString(P_FOLDER, tree.toString()) }.remove(P_MIRRORED).apply()
        kick(ctx)
    }

    fun forget(ctx: Context) {
        prefs(ctx).edit().remove(P_TOKEN).remove(P_PAIRED_AT).putString(P_MSG, "not paired").apply()
        WorkManager.getInstance(ctx).cancelUniqueWork("logsync")
    }

    // ---------- pairing ----------

    /** Blocking. Trades the server's 6-digit code for this device's token. "" on success, else why not. */
    fun pair(ctx: Context, serverUrl: String, code: String, device: String): String {
        val s = serverUrl.trim().trimEnd('/')
        if (!s.startsWith("http")) return "The server address starts with https://"
        val name = device.trim().ifEmpty { "S1 Dash" }
        val r = http(ctx, "POST", "$s/api/pair", JSONObject().put("code", code.trim()).put("device", name).toString().toByteArray(), "application/json", null)
            ?: return "Can't reach the server (internet, Tailscale?)"
        if (r.first != 201) return when (r.first) { 403 -> "Wrong or expired code: make a new one"; 429 -> "Too many tries: wait a minute"; else -> "Server said ${r.first}" }
        val token = try { JSONObject(r.second).getString("token") } catch (_: Exception) { return "Odd reply from the server" }
        prefs(ctx).edit().putString("logServer", s).putString(P_TOKEN, token).putString(P_DEVICE, name)
            .putLong(P_PAIRED_AT, System.currentTimeMillis()).putString(P_MSG, "paired").apply()
        schedule(ctx); kick(ctx)
        return ""
    }

    // ---------- what's waiting ----------

    private fun done(ctx: Context) = prefs(ctx).getStringSet(P_DONE, emptySet()) ?: emptySet()

    fun pending(ctx: Context): List<Item> {
        val now = System.currentTimeMillis()
        val doneKeys = done(ctx)
        val out = ArrayList<Item>()
        val live = DataHub.Logger.file?.takeIf { DataHub.Logger.active }
        DataHub.Logger.dir().listFiles()?.filter { isDashLog(it.name) && it != live && now - it.lastModified() > SETTLE_MS }?.forEach { f ->
            val key = "dash:${f.name}"
            if (key !in doneKeys) out.add(Item(key, f.name, f.lastModified(), true) { f.inputStream() })
        }
        prefs(ctx).getString(P_TREE, null)?.let { t ->
            val tree = Uri.parse(t)
            try {
                val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
                ctx.contentResolver.query(kids, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val name = c.getString(1) ?: continue
                        val mod = c.getLong(3)
                        if (!isSimosLog(name) || now - mod < SETTLE_MS) continue
                        val key = "simos:$name:${c.getLong(2)}"
                        val doc = DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
                        if (key !in doneKeys) out.add(Item(key, name, mod, false) { ctx.contentResolver.openInputStream(doc) })
                    }
                }
            } catch (_: Exception) { say(ctx, "SimosTools folder no longer readable: pick it again") }
        }
        return out.sortedBy { it.modified }
    }

    // ---------- the sync ----------

    enum class Outcome { DONE, RETRY, STOP }

    fun sync(ctx: Context): Outcome {
        if (running) return Outcome.DONE
        running = true
        try {
            mirror(ctx)
            if (!configured(ctx)) return Outcome.STOP
            if (!internet(ctx)) { say(ctx, "waiting for internet"); return Outcome.RETRY }
            FaultScan.send(ctx)   // fault scans and clears (#1330), small, before the logs
            val items = pending(ctx)
            if (items.isEmpty()) { say(ctx, "all sent"); return Outcome.DONE }
            StartUp.nudgeTailscale(ctx, "logs to send")   // the server is on the tailnet; a woken unit may not be (#1501)
            val p = prefs(ctx)
            val pairedAt = p.getLong(P_PAIRED_AT, 0)
            var sent = 0
            for (item in items) {
                val bytes = item.open()?.use { s -> s.readBytes() } ?: continue
                // Only fresh logs may post to Discord: old SimosTools files picked up at pairing stay quiet.
                val fresh = item.modified > pairedAt && System.currentTimeMillis() - item.modified < 24 * 3600_000L
                val notify = fresh && (!item.dash || worthNotifying(String(bytes)))
                val fields = linkedMapOf("notify" to notify.toString(), "notes" to (if (item.dash) "S1 Dash" else "SimosTools") + " via " + p.getString(P_DEVICE, "S1 Dash"))
                p.getString("logTune", "")?.takeIf { t -> t.isNotBlank() }?.let { t -> fields["tune"] = t }
                val boundary = "s1dash-" + UUID.randomUUID()
                val body = multipartHead(boundary, fields, item.name) + bytes + "\r\n--$boundary--\r\n".toByteArray()
                val r = http(ctx, "POST", server(ctx) + "/api/upload", body, "multipart/form-data; boundary=$boundary", p.getString(P_TOKEN, null))
                    ?: run { say(ctx, "server unreachable, $sent sent, will retry"); return Outcome.RETRY }
                when (r.first) {
                    200, 201, 422 -> {   // stored, already there, or not a log it can read: either way, don't send again
                        p.edit().putStringSet(P_DONE, done(ctx) + item.key).putLong(P_LAST, System.currentTimeMillis()).apply(); sent++
                    }
                    401 -> { say(ctx, "the server refused the token: pair again"); return Outcome.STOP }
                    else -> { say(ctx, "server said ${r.first}, will retry"); return Outcome.RETRY }
                }
            }
            say(ctx, "sent $sent")
            return Outcome.DONE
        } catch (e: Exception) {
            say(ctx, "sync failed: " + (e.message ?: e.javaClass.simpleName)); return Outcome.RETRY
        } finally { running = false; countedAt = 0 }
    }

    /** The default network, if it really reaches the internet (or is a VPN such as Tailscale). Not the OpenHaldex hotspot. */
    fun internet(ctx: Context): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) } ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
            (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
    }

    /** A real (non-VPN) network with validated internet: mobile data or a Wi-Fi with internet. Not the VPN on top. */
    fun underlyingOnline(ctx: Context): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return cm.allNetworks.any { n -> cm.getNetworkCapabilities(n)?.let {
            !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) } == true }
    }

    /** GET from the paired server with this device's token. Null = no internet or no answer. */
    fun get(ctx: Context, path: String): Pair<Int, String>? =
        if (!configured(ctx)) null else http(ctx, "GET", server(ctx) + path, null, null, prefs(ctx).getString(P_TOKEN, null))

    /** POST to the paired server with this device's token (the tracker, #1263). Null = no internet or no answer. */
    fun post(ctx: Context, path: String, body: ByteArray, type: String): Pair<Int, String>? =
        if (!configured(ctx)) null else http(ctx, "POST", server(ctx) + path, body, type, prefs(ctx).getString(P_TOKEN, null))

    /** Over the default network, unbound, so a VPN (Tailscale) carries it to a server on the tailnet. */
    private fun http(ctx: Context, method: String, url: String, body: ByteArray?, type: String?, token: String?): Pair<Int, String>? = try {
        if (!internet(ctx)) null else {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000; c.readTimeout = 60_000; c.requestMethod = method
            token?.let { c.setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) {
                c.doOutput = true; c.setFixedLengthStreamingMode(body.size)
                type?.let { c.setRequestProperty("Content-Type", it) }
                c.outputStream.use { it.write(body) }
            }
            try {
                val code = c.responseCode
                code to (try { (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.readText() } catch (_: Exception) { null }).orEmpty()
            } finally { c.disconnect() }
        }
    } catch (_: Exception) { null }

    // ---------- the shared copy ----------

    /** Copies finished S1 Dash logs to Documents/S1Dash/logs once each, so they outlive the app. Best effort. */
    /** File names already in a picked folder, so a log isn't copied twice (createDocument would add " (1)"). */
    private fun existingNames(ctx: Context, tree: Uri): Set<String> = try {
        val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        ctx.contentResolver.query(kids, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            val s = HashSet<String>(); while (c.moveToNext()) c.getString(0)?.let { s.add(it) }; s
        } ?: emptySet()
    } catch (_: Exception) { emptySet() }

    @Synchronized private fun mirror(ctx: Context) {
        val p = prefs(ctx)
        val have = p.getStringSet(P_MIRRORED, emptySet()) ?: emptySet()
        val now = System.currentTimeMillis()
        val live = DataHub.Logger.file?.takeIf { DataHub.Logger.active }
        // The SimosTools-format copies go along (for YakTuner and ECUxPlot), but only here: s1-logs gets the S1 Dash log.
        val files = (DataHub.Logger.dir().listFiles()?.filter { isDashLog(it.name) && it != live } ?: return) +
            (File(DataHub.Logger.dir(), SimosCsv.FOLDER).listFiles()?.filter { isSimosCopy(it.name) && (live == null || !it.name.startsWith(SimosCsv.baseFor(live.name))) } ?: emptyList())
        val todo = files.filter { now - it.lastModified() > SETTLE_MS && it.name !in have }
        val added = HashSet<String>()
        val folder = p.getString(P_FOLDER, null)?.let { Uri.parse(it) }
        val there = folder?.let { existingNames(ctx, it) }
        for (f in todo) {
            try {
                if (folder != null) {
                    if (there?.contains(f.name) != true) {
                        val parent = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
                        val doc = DocumentsContract.createDocument(ctx.contentResolver, parent, "text/csv", f.name) ?: continue
                        ctx.contentResolver.openOutputStream(doc)?.use { o -> f.inputStream().use { it.copyTo(o) } }
                    }
                } else if (Build.VERSION.SDK_INT >= 29) {
                    val v = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, f.name); put(MediaStore.MediaColumns.MIME_TYPE, "text/csv")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS + "/S1Dash/logs")
                    }
                    val u = ctx.contentResolver.insert(MediaStore.Files.getContentUri("external"), v) ?: continue
                    ctx.contentResolver.openOutputStream(u)?.use { o -> f.inputStream().use { it.copyTo(o) } }
                } else {
                    @Suppress("DEPRECATION")
                    val d = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "S1Dash/logs").apply { mkdirs() }
                    f.copyTo(File(d, f.name), overwrite = true)
                }
                added.add(f.name)
            } catch (_: Exception) { /* no storage permission on Android 9: the app copy is still there */ }
        }
        if (added.isNotEmpty()) p.edit().putStringSet(P_MIRRORED, have + added).apply()
    }

}
