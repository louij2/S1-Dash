package com.louij2.s1dash

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * The song and the route for the centre display's media and navigation pages. Both come
 * through notification access: with it, Android lists the players' media sessions (title,
 * artist, cover, position, controls) and shows S1 Dash the navigation apps' turn notifications.
 * Nothing leaves the device.
 */
object MediaNav {
    @Volatile private var media: MediaController? = null
    @Volatile var art: String = ""
        private set
    @Volatile private var artKey = ""
    /** Every live route notification by key: one app can have several (route, "rerouting", location sharing). */
    private class Route(val json: JSONObject, val hasDist: Boolean, val at: Long)
    private val routes = java.util.concurrent.ConcurrentHashMap<String, Route>()
    /** What the navigation apps posted lately and what S1 Dash made of it, for "What S1 Dash can see" and navlog.txt. */
    private val navLog = java.util.ArrayDeque<String>()
    @Volatile private var logFile: java.io.File? = null
    @Volatile private var rebindAt = 0L
    private val main = Handler(Looper.getMainLooper())

    fun allowed(ctx: Context): Boolean =
        Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners")?.contains(ctx.packageName) == true

    fun askIntent() = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

    // ---------------- media ----------------
    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = updateArt()
        override fun onPlaybackStateChanged(state: PlaybackState?) {}
        override fun onSessionDestroyed() { media = null }
    }

    private var sessions: MediaSessionManager? = null
    private var component: ComponentName? = null
    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { pick(it) }

    fun start(ctx: Context) {
        val m = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        val c = ComponentName(ctx, S1NotificationListener::class.java)
        sessions = m
        component = c
        try {
            m.addOnActiveSessionsChangedListener(sessionsChanged, c, main)
            pick(m.getActiveSessions(c))
        } catch (_: SecurityException) {}
    }

    fun stop() {
        try { sessions?.removeOnActiveSessionsChangedListener(sessionsChanged) } catch (_: Exception) {}
        media?.unregisterCallback(callback)
        media = null
        sessions = null
    }

    /** The player that's playing, else the one Android ranks first. S1 Dash's own key-tester session never counts. */
    private fun pick(list: List<MediaController>?) {
        val others = list.orEmpty().filter { !it.packageName.startsWith("com.louij2.s1dash") }
        val best = others.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: others.firstOrNull()
        if (best?.sessionToken == media?.sessionToken) return
        media?.unregisterCallback(callback)
        media = best
        best?.registerCallback(callback, main)
        updateArt()
    }

    /** Re-checks which player is in front; Android doesn't call back when one only starts playing. */
    fun refresh() {
        val m = sessions ?: return
        val c = component ?: return
        try { pick(m.getActiveSessions(c)) } catch (_: Exception) {}
    }

    private fun updateArt() {
        val md = media?.metadata
        val bmp = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        val key = (md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "") + "|" + (bmp?.generationId ?: 0)
        if (key == artKey) return
        artKey = key
        art = bmp?.let { dataUri(it) } ?: ""
    }

    private fun dataUri(b: Bitmap): String {
        val side = 192
        val s = if (b.width > side || b.height > side) Bitmap.createScaledBitmap(b, side, side * b.height / maxOf(1, b.width), true) else b
        val out = ByteArrayOutputStream()
        s.compress(Bitmap.CompressFormat.JPEG, 85, out)
        return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    /** What's playing, with the position worked out for now; "" when nothing is. */
    fun nowPlaying(ctx: Context): String {
        val c = media ?: return ""
        val md = c.metadata ?: return ""
        val title = md.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: return ""
        val st = c.playbackState
        val playing = st?.state == PlaybackState.STATE_PLAYING
        var pos = st?.position ?: -1L
        if (playing && st != null && st.lastPositionUpdateTime > 0) pos += ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
        val dur = md.getLong(MediaMetadata.METADATA_KEY_DURATION)
        return JSONObject()
            .put("title", title)
            .put("artist", md.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: "")
            .put("app", label(ctx, c.packageName))
            .put("playing", playing)
            .put("pos", if (pos >= 0 && dur > 0) pos.coerceAtMost(dur) else -1)
            .put("dur", if (dur > 0) dur else -1)
            .put("art", artKey)
            .toString()
    }

    fun control(cmd: String) {
        val t = media?.transportControls ?: return
        when (cmd) {
            "toggle" -> if (media?.playbackState?.state == PlaybackState.STATE_PLAYING) t.pause() else t.play()
            "next" -> t.skipToNext()
            "prev" -> t.skipToPrevious()
        }
    }

    // ---------------- navigation ----------------
    private fun isNav(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification
        if (sbn.packageName.startsWith("com.louij2.s1dash")) return false
        return sbn.packageName in NavParse.APPS && (n.flags and Notification.FLAG_ONGOING_EVENT) != 0 ||
            n.category == Notification.CATEGORY_NAVIGATION
    }

    /** Worth logging: a navigation app, a navigation notification, or the app that shows CarPlay (#1437). */
    private fun watched(sbn: StatusBarNotification) = sbn.packageName in NavParse.APPS ||
        sbn.notification.category == Notification.CATEGORY_NAVIGATION || AppSwitch.looksLikeCarPlay(sbn.packageName, "")

    fun posted(ctx: Context, sbn: StatusBarNotification) {
        if (sbn.packageName.startsWith("com.louij2.s1dash")) return
        val e = sbn.notification.extras
        val title = e.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = (e.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: e.getCharSequence(Notification.EXTRA_TEXT))?.toString()
        val sub = e.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        val nav = isNav(sbn)
        val p = if (nav) NavParse.parse(title, text, sub) else null
        // An app's other ongoing notifications ("Location sharing", "Waze is running") aren't the route: only
        // a navigation-category notification may go without a distance.
        val route = p != null && (p.meters != null || p.turn == "arrive" || sbn.notification.category == Notification.CATEGORY_NAVIGATION)
        if (watched(sbn)) log(ctx, "${sbn.packageName} ${sbn.notification.category ?: "-"}${if ((sbn.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) " ongoing" else ""}" +
            " | ${title.orEmpty()} | ${text.orEmpty()} | ${sub.orEmpty()} -> " +
            (if (route) "${p!!.dist.ifEmpty { "no distance" }} · ${p.turn} · ${p.instruction}" else if (!nav) "not a route" else "skipped: no distance"))
        if (!route) { routes.remove(sbn.key); return }
        if (sbn.packageName in AMAP && amapRoute() != null) { routes.remove(sbn.key); return } // its broadcast says the same, and more
        routes[sbn.key] = Route(JSONObject().put("app", label(ctx, sbn.packageName)).put("dist", p!!.dist).put("meters", p.meters ?: -1)
            .put("instruction", p.instruction).put("eta", p.eta).put("remain", p.remain).put("turn", p.turn)
            .put("at", System.currentTimeMillis()), p.meters != null, System.currentTimeMillis())
    }

    fun removed(sbn: StatusBarNotification) { routes.remove(sbn.key) }

    /** The route to show: one with a distance before one without, then the newest. */
    fun navInfo(): String {
        amapRoute() // forgets one that went quiet
        return routes.values.maxWithOrNull(compareBy<Route>({ it.hasDist }, { it.at }))?.json?.toString() ?: ""
    }

    /** Notification access came or went: forget the notifications' routes, not Amap's broadcast one. */
    fun clearNav() { routes.keys.removeAll { it != AMAP_KEY } }

    private const val AMAP_KEY = "amap broadcast"
    private val AMAP = setOf("com.autonavi.amapauto", "com.autonavi.minimap")
    private var amapReceiver: BroadcastReceiver? = null
    @Volatile private var amapSaid = ""

    private fun amapRoute(): Route? {
        val r = routes[AMAP_KEY] ?: return null
        if (System.currentTimeMillis() - r.at <= AmapNav.STALE_MS) return r
        routes.remove(AMAP_KEY, r)
        amapSaid = ""
        return null
    }

    /** Listens for the route Amap's car version broadcasts (#1437); once, for as long as S1 Dash runs. */
    fun listenAmap(ctx: Context) {
        if (amapReceiver != null) return
        val app = ctx.applicationContext
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = try { amap(app, i) } catch (_: Exception) {} // another app's extras: never trust them to unpack
        }
        val f = IntentFilter(AmapNav.ACTION)
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33) app.registerReceiver(r, f, Context.RECEIVER_EXPORTED) else app.registerReceiver(r, f)
            amapReceiver = r
        } catch (_: Exception) {}
    }

    private fun amap(ctx: Context, i: Intent) {
        if (DataHub.setting("disNav") != "1") { routes.remove(AMAP_KEY); return }
        val b = i.extras ?: return
        @Suppress("DEPRECATION") val x = AmapNav.KEYS.filter { b.containsKey(it) }.associateWith { b.get(it) }
        val now = java.util.Calendar.getInstance()
        val e = AmapNav.read(x, DataHub.setting("unitSpeed") == "mph", now.get(java.util.Calendar.HOUR_OF_DAY) * 60 + now.get(java.util.Calendar.MINUTE)) ?: return
        if (e is AmapNav.Guidance) {
            val n = e.nav
            val at = System.currentTimeMillis()
            routes[AMAP_KEY] = Route(JSONObject().put("app", "Amap").put("dist", n.dist).put("meters", n.meters ?: -1)
                .put("instruction", n.instruction).put("eta", n.eta).put("remain", n.remain).put("turn", n.turn).put("at", at), n.meters != null, at)
            // It comes every second: one line per turn is enough.
            if (n.instruction != amapSaid) log(ctx, "Amap broadcast $x -> ${n.dist.ifEmpty { "no distance" }} · ${n.turn} · ${n.instruction}")
            amapSaid = n.instruction
        } else {
            if (routes.remove(AMAP_KEY) != null) log(ctx, "Amap broadcast $x -> route ended")
            amapSaid = ""
        }
    }

    private fun log(ctx: Context, line: String) {
        val l = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.UK).format(java.util.Date()) + " " + line.replace('\n', ' ')
        synchronized(navLog) {
            if (navLog.peekLast()?.substring(9) == l.substring(9)) return // the same update again
            navLog.addLast(l)
            while (navLog.size > 40) navLog.removeFirst()
        }
        // Also on the device for ADB (Android/data/com.louij2.s1dash/files/navlog.txt): street names stay on it.
        try {
            val f = logFile ?: ctx.getExternalFilesDir(null)?.let { java.io.File(it, "navlog.txt") }?.also { logFile = it } ?: return
            if (f.length() > 512_000) f.writeText(f.readLines().takeLast(1500).joinToString("\n", postfix = "\n"))
            f.appendText(java.text.SimpleDateFormat("yyyy-MM-dd ", java.util.Locale.UK).format(java.util.Date()) + l + "\n")
        } catch (_: Exception) {}
    }

    /**
     * Android sometimes leaves a notification listener unbound after an update, a crash or a low-memory kill
     * and only binds it again at the next restart: then the route never shows (#1437). Ask again, at most once a minute.
     */
    fun ensureBound(ctx: Context) {
        if (S1NotificationListener.instance != null || !allowed(ctx)) return
        val now = SystemClock.elapsedRealtime()
        if (rebindAt != 0L && now - rebindAt < 60_000) return
        rebindAt = now
        try { NotificationListenerService.requestRebind(ComponentName(ctx, S1NotificationListener::class.java)) } catch (_: Exception) {}
    }

    // ---------------- what S1 Dash can see, for the sources screen ----------------
    /** Every player and ongoing notification, so a head unit's CarPlay app can be checked for a song or route. */
    fun sources(ctx: Context): String {
        val o = JSONObject().put("allowed", allowed(ctx)).put("connected", S1NotificationListener.instance != null)
        o.put("navLog", JSONArray(synchronized(navLog) { navLog.toList().takeLast(15).reversed() }))
        val players = JSONArray()
        try {
            sessions?.getActiveSessions(component)?.forEach { c ->
                players.put(JSONObject().put("app", label(ctx, c.packageName)).put("pkg", c.packageName)
                    .put("title", c.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "")
                    .put("artist", c.metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "")
                    .put("state", stateName(c.playbackState?.state)))
            }
        } catch (_: Exception) {}
        o.put("players", players)
        val notes = JSONArray()
        try {
            S1NotificationListener.instance?.activeNotifications?.filter {
                (it.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0 && !it.packageName.startsWith("com.louij2.s1dash")
            }?.take(20)?.forEach { sbn ->
                val e = sbn.notification.extras
                notes.put(JSONObject().put("app", label(ctx, sbn.packageName)).put("pkg", sbn.packageName)
                    .put("category", sbn.notification.category ?: "")
                    .put("title", e.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "")
                    .put("text", e.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: "")
                    .put("nav", isNav(sbn)))
            }
        } catch (_: Exception) {}
        o.put("notifications", notes)
        return o.toString()
    }

    private fun stateName(s: Int?) = when (s) {
        PlaybackState.STATE_PLAYING -> "playing"; PlaybackState.STATE_PAUSED -> "paused"; PlaybackState.STATE_STOPPED -> "stopped"
        PlaybackState.STATE_BUFFERING -> "buffering"; null -> "no state"; else -> "state $s"
    }

    private fun label(ctx: Context, pkg: String): String = try {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg }
}

/** Notification access: how Android lets S1 Dash see the players and the navigation apps' turn notifications. */
class S1NotificationListener : NotificationListenerService() {
    override fun onListenerConnected() {
        instance = this
        MediaNav.start(this)
        MediaNav.clearNav()
        try { activeNotifications?.forEach { MediaNav.posted(this, it) } } catch (_: Exception) {}
    }

    override fun onListenerDisconnected() {
        instance = null
        MediaNav.stop()
        MediaNav.clearNav()
        try { requestRebind(ComponentName(this, S1NotificationListener::class.java)) } catch (_: Exception) {}
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        MediaNav.posted(this, sbn)
        MediaNav.refresh() // a player that starts posts its notification: look again for the one playing
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) = MediaNav.removed(sbn)

    companion object {
        @Volatile var instance: S1NotificationListener? = null
    }
}
