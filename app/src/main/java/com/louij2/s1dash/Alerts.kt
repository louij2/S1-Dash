package com.louij2.s1dash

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import java.io.File

/**
 * Runs [AlertRules] twice a second on live readings (never a replay or the demo), keeps the history in
 * alerts.json, and tells the screens (status "alerts"), the banner over other apps and the chime (#1508).
 */
object Alerts {
    private const val TICK_MS = 500L
    private var engine: AlertRules.Engine? = null
    private var thread: Thread? = null
    private var lastJson = ""
    private var lastChime = 0L
    private val main by lazy { Handler(Looper.getMainLooper()) }

    private val live = object : AlertRules.Inputs {
        override fun v(key: String) = DataHub.liveGet(key)
        override fun s(key: String) = DataHub.status[key]
        override fun setting(key: String) = DataHub.setting(key)
    }

    private fun file() = File(DataHub.appContext.filesDir, "alerts.json")

    @Synchronized private fun engine(): AlertRules.Engine = engine ?: AlertRules.Engine(history = load()).also { engine = it }

    private fun load(): List<AlertRules.Entry> = try {
        val a = JSONArray(file().readText())
        (0 until a.length()).mapNotNull { AlertRules.Entry.from(a.getJSONObject(it)) }.sortedBy { it.n }
    } catch (_: Exception) { emptyList() }

    private fun save(e: AlertRules.Engine) {
        try {
            val f = file(); val tmp = File(f.path + ".tmp")
            tmp.writeText(JSONArray().also { a -> e.history().forEach { a.put(it.json()) } }.toString())
            tmp.renameTo(f)
        } catch (_: Exception) {}
    }

    /** Started with the sources; one thread for the life of the app. */
    @Synchronized fun start() {
        if (thread?.isAlive == true) return
        thread = Thread({
            while (true) {
                try { Thread.sleep(TICK_MS) } catch (_: InterruptedException) { break }
                try { tick(System.currentTimeMillis()) } catch (_: Exception) {}
            }
        }, "alerts").apply { isDaemon = true; start() }
    }

    private fun tick(now: Long) {
        if (DataHub.setting("demo") != "0" || DataHub.replaying) return    // made-up or replayed readings never alert
        val e = engine()
        val step = synchronized(this) { e.step(live, now) }
        for (a in step.raised) {
            ConnLog.add("Alert: ${a.title}: ${a.detail}")
            if (a.level == AlertRules.Level.CRIT) chime(now)
        }
        if (step.changed) save(e)
        publish(e)
    }

    private fun publish(e: AlertRules.Engine) {
        val j = synchronized(this) { e.activeJson() }
        if (j == lastJson) return
        lastJson = j
        DataHub.status["alerts"] = j
        main.post { AlertOverlay.update(DataHub.appContext, e.current()) }
    }

    /** A soft double beep on the notification stream, at most every 10 s, and only if switched on. */
    private fun chime(now: Long) {
        if (DataHub.setting("alertChime") != "1" || now - lastChime < 10_000L) return
        lastChime = now
        main.post {
            try {
                val t = ToneGenerator(AudioManager.STREAM_NOTIFICATION, CHIME_VOLUME)
                t.startTone(ToneGenerator.TONE_PROP_ACK, 300)
                main.postDelayed({ t.release() }, 600)
            } catch (_: Exception) {}
        }
    }

    /** Quiet on purpose: a car is no place for a loud beep. Out of 100. */
    private const val CHIME_VOLUME = 35

    fun dismiss(n: Long) { val e = engine(); if (synchronized(this) { e.dismiss(n, System.currentTimeMillis()) }) { save(e); lastJson = ""; publish(e) } }
    fun showAgain(n: Long) { val e = engine(); if (synchronized(this) { e.showAgain(n) }) { save(e); lastJson = ""; publish(e) } }
    fun historyJson(): String = synchronized(this) { engine().historyJson() }
    fun clearHistory() { val e = engine(); synchronized(this) { e.clearHistory() }; save(e); lastJson = ""; publish(e) }
    /** For the alerts page's Test button: the chime on its own, at the same quiet level. */
    fun testChime() { lastChime = 0L; val s = DataHub.setting("alertChime"); if (s == "1") chime(System.currentTimeMillis()) }
}
