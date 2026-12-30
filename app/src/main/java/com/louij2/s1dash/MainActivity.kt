package com.louij2.s1dash

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONArray
import org.json.JSONObject

/**
 * Full-screen WebView running the MMI-style UI from assets/ui. The UI polls
 * [Bridge.snapshot] and calls the other bridge methods for actions.
 */
class MainActivity : Activity() {
    @Volatile private var pendingConfig: Map<String, String>? = null
    private lateinit var web: WebView
    private var probe: KeyProbe? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        DataHub.init(this)
        AdbHome.watch(this)
        FaultScan.init(this)
        LogSync.schedule(this)
        LogSync.kick(this)   // copies any finished logs to Documents/S1Dash/logs, and uploads if paired
        CalFlash.init(this)

        web = WebView(this)
        web.setBackgroundColor(0xFF000000.toInt())
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.textZoom = 100 // the phone's font size setting would break the fixed layout
        web.isVerticalScrollBarEnabled = false
        web.isHorizontalScrollBarEnabled = false
        web.overScrollMode = View.OVER_SCROLL_NEVER
        web.webViewClient = WebViewClient()
        web.webChromeClient = WebChromeClient()
        web.addJavascriptInterface(Bridge(), "S1")
        web.isFocusable = true
        web.isFocusableInTouchMode = true // so arrows / the knob reach the page even after a touch
        setContentView(web)
        web.loadUrl("file:///android_asset/ui/index.html")
        web.requestFocus()

        askPermissions()
        DataHub.acquireSources(OWNER)
    }

    override fun onStart() {
        super.onStart()
        ReturnBubble.hide(this)
        AlertOverlay.setInFront(this, true)
        DataHub.reconnectAfterUser()
        DataHub.screenShown()
        StartUp.nudgeTailscale(this, "S1 Dash opened")
        KeepAliveService.apply(this) // started while on screen; Android won't allow it from the background
    }

    override fun onStop() {
        // Staying connected: keep everything, the dongle included, while CarPlay or another app is in front.
        // Otherwise let go of the dongle for SimosTools as before (#967).
        if (DataHub.setting("stayConnected") != "1") DataHub.screenHidden(OWNER)
        // Out of sight (CarPlay or another app on top): offer the way back (#1060).
        if (!isFinishing && DataHub.setting("returnBubble") == "1") ReturnBubble.show(this)
        AlertOverlay.setInFront(this, false)
        super.onStop()
    }

    /** Lets the UI re-read the permission states (back from Android's settings, or after a prompt). */
    private fun permsChanged() = web.evaluateJavascript("window.permsChanged && window.permsChanged()", null)

    override fun onResume() {
        super.onResume()
        permsChanged()
        MediaNav.ensureBound(this)
        MediaNav.listenAmap(this)
        hideSystemBars()
        Updater.maybeCheck(this)
        // Back from SimosTools: take the dongle again. Not after a flash hand-off,
        // which says "paused for flash" until the user says the flash is over.
        if (DataHub.status["ecu"] == "paused for SimosTools") DataHub.restartSources()
        web.evaluateJavascript("window.keyProbeResume && window.keyProbeResume()", null)
    }

    /** Behind CarPlay the buttons belong to the music again: the tester's listeners stop until it's back. */
    override fun onPause() {
        probe?.stop()
        probe = null
        super.onPause()
    }

    @Deprecated("Fine for a single file pick")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode == RESULT_OK && uri != null && requestCode in PICK_SLOT until PICK_SLOT + CalFlash.SLOTS) {
            Thread({ CalFlash.addFile(requestCode - PICK_SLOT, uri) }, "cal-add").start()
        }
        if (requestCode == PICK_LOGDIR && resultCode == RESULT_OK && uri != null) {
            LogSync.setLogFolder(this, uri)
            web.evaluateJavascript("window.logSyncChanged && window.logSyncChanged()", null)
        }
        if (requestCode == PICK_SIMOS && resultCode == RESULT_OK && uri != null) {
            LogSync.setSimosFolder(this, uri)
            web.evaluateJavascript("window.logSyncChanged && window.logSyncChanged()", null)
        }
        if (requestCode == SAVE_CONFIG && resultCode == RESULT_OK && uri != null) Thread({
            val msg = try {
                contentResolver.openOutputStream(uri, "wt")?.use { it.write(ConfigFile.export(DataHub.DEFAULTS.keys.associateWith { DataHub.setting(it) },
                    BuildConfigInfo.version(this)).toString(2).toByteArray()) }
                "Saved: " + (uri.lastPathSegment?.substringAfterLast('/') ?: "settings file")
            } catch (e: Exception) { "Couldn't save: ${e.message ?: e.javaClass.simpleName}" }
            runOnUiThread { web.evaluateJavascript("window.cfgDone && window.cfgDone(" + JSONObject.quote(msg) + ")", null) }
        }, "cfg-save").start()
        if (requestCode == PICK_CONFIG && resultCode == RESULT_OK && uri != null) Thread({
            val out = try {
                val text = contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } ?: throw IllegalArgumentException("couldn't read the file")
                if (text.length > 512_000) throw IllegalArgumentException("too big for a settings file")
                val p = ConfigFile.parse(text, DataHub.DEFAULTS.keys, DataHub.DEFAULTS.keys.associateWith { DataHub.setting(it) })
                pendingConfig = p.apply
                JSONObject().put("count", p.apply.size).put("changed", p.changed.size).put("skipped", p.skipped).put("from", p.from).put("version", p.version)
            } catch (e: Exception) { JSONObject().put("error", e.message ?: e.javaClass.simpleName) }
            runOnUiThread { web.evaluateJavascript("window.cfgPreview && window.cfgPreview($out)", null) }
        }, "cfg-read").start()
        if (requestCode == PICK_REPLAY && resultCode == RESULT_OK && uri != null) {
            Thread({ replayChanged(Replay.fromUri(this, uri)) }, "s1-replay-file").start()
        }
        if (requestCode == PICK_LOGO && resultCode == RESULT_OK && uri != null) {
            Thread({
                val err = CarPhoto.store(this, uri, CarPhoto.LOGO)
                runOnUiThread { web.evaluateJavascript("window.introLogoChanged && window.introLogoChanged(" + JSONObject.quote(err ?: "") + ")", null) }
            }, "intro-logo").start()
        }
        if (requestCode == PICK_PHOTO && resultCode == RESULT_OK && uri != null) {
            Thread({
                val err = CarPhoto.store(this, uri)
                runOnUiThread { web.evaluateJavascript("window.carPhotoChanged && window.carPhotoChanged(" + JSONObject.quote(err ?: "") + ")", null) }
            }, "car-photo").start()
        }
    }

    /** A replay was loaded (or not): "" or why not, for the replay bar (#1301). */
    private fun replayChanged(err: String) = runOnUiThread {
        web.evaluateJavascript("window.replayChanged && window.replayChanged(" + JSONObject.quote(err) + ")", null)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        web.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
    }

    /**
     * Every key press, from the MMI knob and steering wheel (through CarPlay), a remote or a keyboard,
     * goes to the UI's key tester with the device it came from (#1078). Wheel next / previous flip
     * S1 Dash's screens when that setting is on; everything else carries on as normal.
     */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
            val dev = JSONObject.quote(e.device?.name ?: "unknown device")
            web.evaluateJavascript("window.onNativeKey && window.onNativeKey(${e.keyCode}, ${JSONObject.quote(KeyEvent.keyCodeToString(e.keyCode))}, $dev)", null)
        }
        if (DataHub.setting("mediaKeysFlip") == "1" && (e.keyCode == KeyEvent.KEYCODE_MEDIA_NEXT || e.keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS)) {
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
                web.evaluateJavascript("window.flipScreen && window.flipScreen(${if (e.keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) 1 else -1})", null)
            }
            return true
        }
        return super.dispatchKeyEvent(e)
    }

    @Deprecated("Back goes up one screen in the UI first")
    override fun onBackPressed() {
        web.evaluateJavascript("window.goBack && window.goBack()") { r ->
            @Suppress("DEPRECATION")
            if (r != "true") super.onBackPressed()
        }
    }

    override fun onDestroy() {
        probe?.stop()
        ReturnBubble.hide(this)
        DataHub.Logger.stop()
        DataHub.releaseSources(OWNER)
        web.destroy()
        super.onDestroy()
    }

    private fun askPermissions() {
        // Location: Chrono's GPS (and BLE scans on Android 11 and older).
        val want = if (Build.VERSION.SDK_INT >= 33)
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.ACCESS_FINE_LOCATION)
        else if (Build.VERSION.SDK_INT >= 31)
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.ACCESS_FINE_LOCATION)
        else if (Build.VERSION.SDK_INT < 29) arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        val missing = want.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.any { it == PackageManager.PERMISSION_GRANTED }) DataHub.restartSources()
        permsChanged()
    }

    inner class Bridge {
        @JavascriptInterface fun snapshot(): String = DataHub.snapshot()
        @JavascriptInterface fun settings(): String = DataHub.settingsJson()
        /** Settings file: save with Android's picker (Documents by default), read one back, apply after a yes. */
        @JavascriptInterface fun cfgExport() = runOnUiThread {
            val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, ConfigFile.fileName())
            try { @Suppress("DEPRECATION") startActivityForResult(i, SAVE_CONFIG) } catch (_: Exception) {}
        }
        @JavascriptInterface fun cfgImport() = runOnUiThread {
            try { @Suppress("DEPRECATION") startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_CONFIG) } catch (_: Exception) {}
        }
        @JavascriptInterface fun cfgApply(): Int {
            val p = pendingConfig ?: return 0
            pendingConfig = null
            p.forEach { (k, v) -> if (DataHub.setting(k) != v) DataHub.setSetting(k, v) }
            runOnUiThread { web.reload() }
            return p.size
        }
        @JavascriptInterface fun setSetting(key: String, value: String) = DataHub.setSetting(key, value)
        @JavascriptInterface fun version(): String = BuildConfigInfo.version(this@MainActivity)

        @JavascriptInterface fun setMode(mode: Int) { DataHub.openHaldex()?.setMode(mode) }
        @JavascriptInterface fun resetPeak() { DataHub.boostPeak = 0.0 }
        @JavascriptInterface fun pollFocus(all: Boolean) { DataHub.focusAll = all }
        @JavascriptInterface fun clutchInfo(): String = DataHub.clutchInfoJson()
        @JavascriptInterface fun clutchReset() = DataHub.clutch.reset()

        @JavascriptInterface fun haldexDtcs(): String = DataHub.haldexDtcJson
        @JavascriptInterface fun ohLiveDiag(on: Boolean) { DataHub.openHaldex()?.setLiveDiag(on) }
        @JavascriptInterface fun haldexDtcRead() { DataHub.openHaldex()?.readDtcs() }
        @JavascriptInterface fun ohBackups(): String = OhBackups.listJson()
        @JavascriptInterface fun ohBackupsRefresh() = OhBackups.refreshServer()
        @JavascriptInterface fun ohBackupNow() { DataHub.status["ohBackupMsg"] = "Backing up…"; DataHub.openHaldex()?.backupNow() ?: run { DataHub.status["ohBackupMsg"] = "OpenHaldex is off in Settings" } }
        @JavascriptInterface fun ohKeepConfig() { DataHub.openHaldex()?.keepConfig() }
        @JavascriptInterface fun ohRestore(name: String, apPw: String, staPw: String) { DataHub.openHaldex()?.restore(name, apPw, staPw) ?: run { DataHub.status["ohRestore"] = "OpenHaldex is off in Settings" } }
        @JavascriptInterface fun haldexDtcClear() { DataHub.openHaldex()?.clearDtcs() }
        @JavascriptInterface fun ecuDtcs(): String = DataHub.ecuDtcJson
        @JavascriptInterface fun ecuDtcRead() { DataHub.ecu()?.readDtcs() }
        @JavascriptInterface fun ecuDtcClear() { DataHub.ecu()?.clearDtcs() }
        // Fault memory for every module (#1330): the ECU thread does the work; no ECU link = nothing to ask.
        @JavascriptInterface fun faultState(): String = FaultScan.stateJson()
        /** ECU information (#1039): what was read, and read it again. */
        @JavascriptInterface fun ecuInfo(): String = EcuInfo.json(DataHub.ecuInfo, DataHub.ecuInfoAt, DataHub.ecuInfoBusy)
        @JavascriptInterface fun ecuInfoRead(): Boolean { val e = DataHub.ecu() ?: return false; e.readInfo(); return true }
        /** Settings › Map slots › Test HSL now. */
        @JavascriptInterface fun mapSlotRetry(): Boolean { val e = DataHub.ecu() ?: return false; e.mapSlotRetry(); return true }
        @JavascriptInterface fun faultScan(): Boolean = DataHub.ecu()?.faultScan() ?: false
        @JavascriptInterface fun faultProbe(sweep: Boolean): Boolean = DataHub.ecu()?.faultProbe(sweep) ?: false
        @JavascriptInterface fun faultClear(which: String): Boolean = DataHub.ecu()?.faultClear(which) ?: false
        /** After "the engine is off, clear anyway": only when the revs and speed can't be read, never when moving. */
        @JavascriptInterface fun faultClearAnyway(which: String): Boolean = DataHub.ecu()?.faultClear(which, true) ?: false

        @JavascriptInterface fun logStart() = DataHub.Logger.start()
        @JavascriptInterface fun logStop() = DataHub.Logger.stop()
        @JavascriptInterface fun logInfo(): String = JSONObject()
            .put("active", DataHub.Logger.active)
            .put("auto", !DataHub.Logger.active && DataHub.AutoLogger.recording)
            .put("why", DataHub.AutoLogger.cause)
            .put("sessions", DataHub.Logger.sessions())
            .put("dir", DataHub.Logger.dir().absolutePath)
            .put("file", DataHub.Logger.file?.name ?: "")
            .toString()

        /** Bonded Bluetooth devices, so the user can pick the dongle instead of typing a MAC. */
        @SuppressLint("MissingPermission")
        @JavascriptInterface fun pairedDevices(): String {
            val arr = JSONArray()
            try {
                val bt = (getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
                bt?.bondedDevices?.forEach { arr.put(JSONObject().put("name", it.name ?: "?").put("mac", it.address)) }
            } catch (_: SecurityException) {}
            return arr.toString()
        }

        /**
         * Fault memory export (#1382): the text report and a CSV go to Downloads, then the share sheet opens
         * with the report, for WhatsApp, mail or notes. Returns where the files went.
         */
        @JavascriptInterface fun faultExport(): String {
            val (txt, csv) = FaultScan.export()
            val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.UK).format(java.util.Date())
            val saved = try {
                listOf("txt" to txt, "csv" to csv).map { (ext, body) ->
                    val f = java.io.File(cacheDir, "S1Dash-faults-$stamp.$ext"); f.writeText(body)
                    OhBackups.toDownloads(f, if (ext == "csv") "text/csv" else "text/plain").also { f.delete() }
                }.joinToString(" and ")
            } catch (e: Exception) { "not saved: " + (e.message ?: "error") }
            runOnUiThread {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "S1 Dash fault memory $stamp").putExtra(Intent.EXTRA_TEXT, txt)
                try { startActivity(Intent.createChooser(send, "Share fault codes")) } catch (_: Exception) {}
            }
            return saved
        }

        /** Frees the dongle (only one app can use it) and opens SimosTools. */
        @JavascriptInterface fun openSimosTools(): Boolean {
            val intent = packageManager.getLaunchIntentForPackage("com.app.simostools") ?: return false
            DataHub.ecu()?.stop()
            DataHub.status["ecu"] = "paused for SimosTools"
            runOnUiThread { startActivity(intent) }
            return true
        }

        /** The apps for the CarPlay switch picker; [all] adds apps without a launcher icon, such as system apps. */
        @JavascriptInterface fun launchableApps(all: Boolean): String = AppSwitch.list(this@MainActivity, all)

        @JavascriptInterface fun openApp(pkg: String): Boolean {
            val intent = AppSwitch.launchIntent(this@MainActivity, pkg) ?: return false
            runOnUiThread {
                try { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
            }
            return true
        }

        /** Which optional-feature permissions are granted (#1060, #1061). */
        /** The key tester's extra ears: media session, head-unit broadcasts, system log. Returns what's listening. */
        @JavascriptInterface fun keyProbe(on: Boolean): String {
            if (!on) { probe?.stop(); probe = null; return "" }
            val p = probe ?: KeyProbe(this@MainActivity) { what, from ->
                runOnUiThread { web.evaluateJavascript("window.onProbe && window.onProbe(${JSONObject.quote(what)}, ${JSONObject.quote(from)})", null) }
            }
            probe = p
            return p.start()
        }
        @JavascriptInterface fun nowPlaying(): String = MediaNav.nowPlaying(this@MainActivity)
        @JavascriptInterface fun mediaArt(): String = MediaNav.art
        @JavascriptInterface fun navInfo(): String = MediaNav.navInfo()
        @JavascriptInterface fun mediaControl(cmd: String) = runOnUiThread { MediaNav.control(cmd) }
        @JavascriptInterface fun mediaSources(): String = MediaNav.sources(this@MainActivity)
        @JavascriptInterface fun bmInfo(): String = Bm6Store.info()
        @JavascriptInterface fun bmHistory(range: String): String = Bm6Store.historyJson(range)
        @JavascriptInterface fun trips(): String = TripHub.json()
        @JavascriptInterface fun bmChargeVerdict(idle: Double, loaded: Double, revved: Double): String =
            Battery.chargeVerdict(Battery.ChargeTest(idle, loaded, revved)).let { JSONObject().put("verdict", it.first).put("text", it.second).toString() }
        @JavascriptInterface fun crankVerdict(min: Double): String = Battery.crankVerdict(min)
        /** Opens the Dragy app if it's on this unit; false if it isn't. */
        @JavascriptInterface fun openDragy(): Boolean {
            val i = Dragy.launchIntent(this@MainActivity) ?: return false
            runOnUiThread { startActivity(i) }
            return true
        }
        @JavascriptInterface fun hasDragyApp(): Boolean = Dragy.launchIntent(this@MainActivity) != null
        /** Runs the 20 s Dragy check in the background; the result arrives in window.dragyResult(json). */
        @JavascriptInterface fun dragyCheck() {
            Thread({
                val r = Dragy.check(this@MainActivity)
                runOnUiThread { web.evaluateJavascript("window.dragyResult && window.dragyResult(" + JSONObject.quote(r) + ")", null) }
            }, "s1-dragy-check").start()
        }
        // Log uploader to s1-logs (#947 / #946)
        @JavascriptInterface fun logState(): String = LogSync.stateJson(this@MainActivity)
        @JavascriptInterface fun logSyncNow() { LogSync.kick(this@MainActivity); Thread({ LogSync.sync(this@MainActivity) }, "s1-logsync").start() }
        @JavascriptInterface fun logForget() = LogSync.forget(this@MainActivity)
        /** Android's folder picker for where log copies go (write access). */
        @JavascriptInterface fun logPickFolder() = runOnUiThread {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            try { @Suppress("DEPRECATION") startActivityForResult(i, PICK_LOGDIR) } catch (_: Exception) {}
        }
        @JavascriptInterface fun logFolderReset() = LogSync.setLogFolder(this@MainActivity, null)
        @JavascriptInterface fun trackState(): String = TrackSender.stateJson()
        @JavascriptInterface fun trackerScreen(): String { TrackSender.refreshOthers(); return TrackSender.screenJson() }
        @JavascriptInterface fun smsState(): String = SmsReceiver.stateJson(this@MainActivity)
        @JavascriptInterface fun setSmsPin(pin: String): String = SmsReceiver.setPin(pin)
        /** Pairs in the background; the result ("" or why not) arrives in window.logPairResult(text). */
        @JavascriptInterface fun logPair(server: String, code: String, device: String) {
            Thread({
                val r = LogSync.pair(this@MainActivity, server, code, device)
                runOnUiThread { web.evaluateJavascript("window.logPairResult && window.logPairResult(" + JSONObject.quote(r) + ")", null) }
            }, "s1-logpair").start()
        }
        /** Android's folder picker, starting at Documents/simostools. */
        @JavascriptInterface fun logPickSimos() = runOnUiThread {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            if (android.os.Build.VERSION.SDK_INT >= 26) i.putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI,
                android.net.Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADocuments%2Fsimostools"))
            try { @Suppress("DEPRECATION") startActivityForResult(i, PICK_SIMOS) } catch (_: Exception) {}
        }
        @JavascriptInterface fun updState(): String = Updater.json(this@MainActivity)
        @JavascriptInterface fun updCheck() = Updater.check(this@MainActivity)
        @JavascriptInterface fun updDownload() = Updater.download(this@MainActivity)
        /** The releases list, in the background; the result arrives in window.updReleasesResult(json). */
        @JavascriptInterface fun updReleases() {
            Thread({
                val r = Updater.releases(this@MainActivity)
                runOnUiThread { web.evaluateJavascript("window.updReleasesResult && window.updReleasesResult(" + JSONObject.quote(r) + ")", null) }
            }, "s1-update-list").start()
        }
        /** "" when the chosen release is downloading or ready, else why not. */
        @JavascriptInterface fun updPick(version: String): String = Updater.choose(this@MainActivity, version)
        /** "" when Android's installer takes over, else why it couldn't start. */
        @JavascriptInterface fun updInstall(): String {
            var r = ""
            val latch = java.util.concurrent.CountDownLatch(1)
            runOnUiThread { r = Updater.install(this@MainActivity); latch.countDown() }
            latch.await(10, java.util.concurrent.TimeUnit.SECONDS)
            return r
        }
        @JavascriptInterface fun openMap(lat: Double, lon: Double) = runOnUiThread {
            try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("geo:$lat,$lon?q=$lat,$lon(S1)")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
        }
        @JavascriptInterface fun chrono(): String = ChronoHub.stateJson()
        @JavascriptInterface fun chronoCmd(cmd: String): String = ChronoHub.command(cmd)
        @JavascriptInterface fun permState(): String = Perms.state(this@MainActivity)
        @JavascriptInterface fun askPerm(which: String) = runOnUiThread { Perms.ask(this@MainActivity, which) }

        @JavascriptInterface fun overlayAllowed(): Boolean = ReturnBubble.allowed(this@MainActivity)

        @JavascriptInterface fun askOverlay() = runOnUiThread {
            startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName")))
        }
        /** Status changes with times, newest last (#1061). */
        @JavascriptInterface fun connLog(): String = ConnLog.text()
        // #1508: alerts. The ones going on now come with the snapshot (status "alerts").
        @JavascriptInterface fun alertHistory(): String = Alerts.historyJson()
        @JavascriptInterface fun alertDismiss(n: Double) = Alerts.dismiss(n.toLong())
        @JavascriptInterface fun alertShowAgain(n: Double) = Alerts.showAgain(n.toLong())
        @JavascriptInterface fun alertClearHistory() = Alerts.clearHistory()
        @JavascriptInterface fun alertTestChime() = Alerts.testChime()
        // Connections (#1472): this unit's radios, and the car's Wi-Fi repeater.
        @JavascriptInterface fun links(): String = Links.stateJson(this@MainActivity)
        @JavascriptInterface fun linkSet(which: String, on: Boolean) = Links.set(this@MainActivity, which, on)
        @JavascriptInterface fun linkAndroid(which: String) = Links.openAndroid(this@MainActivity, which, true)
        @JavascriptInterface fun relayRefresh() = CarRelay.refresh(this@MainActivity)
        @JavascriptInterface fun relayOp(op: String) = CarRelay.op(this@MainActivity, op)
        @JavascriptInterface fun relayToken(token: String): Boolean = CarRelay.setToken(this@MainActivity, token)
        @JavascriptInterface fun adbHomeState(): String = AdbHome.stateJson(this@MainActivity)
        @JavascriptInterface fun adbHomeUseThis(): String = AdbHome.useThisWifi(this@MainActivity)
        @JavascriptInterface fun adbHomeClear() = AdbHome.clearHomes(this@MainActivity)

        /** Your own car photo (start-up, Car menu): a data URL or "". */
        @JavascriptInterface fun carPhoto(): String = CarPhoto.dataUrl(this@MainActivity)
        @Suppress("DEPRECATION")
        @JavascriptInterface fun carPhotoPick() = runOnUiThread {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICK_PHOTO)
        }
        @JavascriptInterface fun carPhotoClear() = CarPhoto.clear(this@MainActivity)

        /** The picture shown first at start-up: yours, or "" for the S1 badge. */
        @JavascriptInterface fun introLogo(): String = CarPhoto.dataUrl(this@MainActivity, CarPhoto.LOGO)
        @Suppress("DEPRECATION")
        @JavascriptInterface fun introLogoPick() = runOnUiThread {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICK_LOGO)
        }
        @JavascriptInterface fun introLogoClear() = CarPhoto.clear(this@MainActivity, CarPhoto.LOGO)

        @JavascriptInterface fun calState(): String = CalFlash.json()
        @Suppress("DEPRECATION")
        @JavascriptInterface fun calPick(slot: Int) = runOnUiThread {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_SLOT + slot)
        }
        @JavascriptInterface fun calClear(slot: Int) = CalFlash.clearSlot(slot)
        @JavascriptInterface fun calPrepare(slot: Int) = CalFlash.prepare(slot)
        @JavascriptInterface fun calStart(): String = CalFlash.start() ?: ""
        @JavascriptInterface fun calReopen() = CalFlash.reopenSimos()
        @JavascriptInterface fun calFinished() = CalFlash.finished()
        @JavascriptInterface fun calCancel() = CalFlash.cancel()
        @JavascriptInterface fun calFinalise() = CalFlash.finalise()

        // Replay a real log (#1301): a CSV on this unit or a log on s1-logs, on every screen; stops when real data comes in.
        @JavascriptInterface fun replayState(): String = Replay.stateJson()
        /** The newest s1-logs logs, in the background; the result arrives in window.replayLogsResult(json). */
        @JavascriptInterface fun replayLogs() {
            Thread({
                val r = Replay.serverList(this@MainActivity)
                runOnUiThread { web.evaluateJavascript("window.replayLogsResult && window.replayLogsResult(" + JSONObject.quote(r) + ")", null) }
            }, "s1-replay-list").start()
        }
        /** Downloads and plays an s1-logs log; "" or why not arrives in window.replayChanged(text). */
        @JavascriptInterface fun replayOpenLog(id: Int, name: String) {
            Thread({ replayChanged(Replay.fromServer(this@MainActivity, id, name)) }, "s1-replay-get").start()
        }
        @Suppress("DEPRECATION")
        @JavascriptInterface fun replayOpenFile() = runOnUiThread {
            try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_REPLAY) } catch (_: Exception) {}
        }
        /** The built-in sample (the UI reads sample-replay.js and hands its text over). "" or why not. */
        @JavascriptInterface fun replayOpenText(text: String, name: String): String = Replay.fromText(text, name)
        /** "" when it plays, else why not. */
        @JavascriptInterface fun replayPlay(): String = Replay.play()
        @JavascriptInterface fun replayPause() = Replay.pause()
        @JavascriptInterface fun replayStop() = Replay.stop()
        @JavascriptInterface fun replayClose() = Replay.close()
        @JavascriptInterface fun replaySpeed(x: Double) = Replay.speed(x)
        @JavascriptInterface fun replaySeek(ms: Double) = Replay.seek(ms)
        @JavascriptInterface fun replayLoop(on: Boolean) = Replay.loop(on)

        /** Reconnect the dongle after coming back from SimosTools. */
        @JavascriptInterface fun reconnect() = DataHub.restartSources()
    }
}

private const val PICK_SLOT = 100
private const val PICK_PHOTO = 90
private const val PICK_LOGO = 89
private const val PICK_SIMOS = 91
private const val PICK_LOGDIR = 92
private const val PICK_REPLAY = 93
private const val SAVE_CONFIG = 94
private const val PICK_CONFIG = 95
private const val OWNER = "screen"

object BuildConfigInfo {
    fun version(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"
    } catch (_: Exception) { "?" }
}
