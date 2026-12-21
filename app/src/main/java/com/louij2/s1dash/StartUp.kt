package com.louij2.s1dash

import android.content.Context
import android.content.Intent
import android.provider.Settings

/**
 * When the unit starts: open S1 Dash, and ask Tailscale to connect so logs can upload (Luca 2026-12-19).
 *
 * Only on the dash itself: a phone sending its g-force and GPS to the dash (linkRole "sensor") is left alone.
 * Android lets an app open its screen from the background only with "display over other apps" allowed, which
 * the floating S1 button already needs. Tailscale takes a connect request from other apps (its IPNReceiver,
 * the one Tasker uses); Tailscale's own "Always-on VPN" setting in Android does the same job more firmly.
 */
object StartUp {
    const val TAILSCALE = "com.tailscale.ipn"
    const val CONNECT = "com.tailscale.ipn.CONNECT_VPN"

    /** What to do at start-up from the settings, as they are stored ([get] returns null for one never set). */
    fun plan(get: (String) -> String?): Set<String> {
        if ((get("linkRole") ?: "dash") == "sensor") return emptySet()
        val out = LinkedHashSet<String>()
        if ((get("tailscaleAtBoot") ?: "1") == "1") out += "tailscale"
        if ((get("openAtBoot") ?: "1") == "1") out += "open"
        return out
    }

    /**
     * A head unit often wakes from standby instead of booting, so the start-up request never comes (21 Dec: the
     * Tbox had internet for two days but never joined the tailnet, and no log went up). So S1 Dash also asks
     * when it comes to the front and before each upload, if no VPN is up, at most every [NUDGE_MS].
     */
    fun shouldNudge(todo: Set<String>, vpnUp: Boolean, now: Long, last: Long): Boolean =
        "tailscale" in todo && !vpnUp && (last == 0L || now - last >= NUDGE_MS)

    const val NUDGE_MS = 5 * 60_000L
    @Volatile private var lastNudge = 0L

    fun nudgeTailscale(ctx: Context, why: String) {
        val p = ctx.getSharedPreferences("s1dash", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!shouldNudge(plan { k -> p.getString(k, null) }, vpnUp(ctx), now, lastNudge)) return
        lastNudge = now
        try {
            ctx.packageManager.getPackageInfo(TAILSCALE, 0)
            ctx.sendBroadcast(Intent(CONNECT).setClassName(TAILSCALE, "$TAILSCALE.IPNReceiver"))
            ConnLog.add("Tailscale off ($why): asked it to connect")
        } catch (e: Exception) { ConnLog.add("Tailscale off ($why): not asked (${e.javaClass.simpleName})") }
    }

    /** Any VPN up (Tailscale is one). */
    @Suppress("DEPRECATION")
    private fun vpnUp(ctx: Context): Boolean = try {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true }
    } catch (_: Exception) { false }

    fun onBoot(ctx: Context) {
        val p = ctx.getSharedPreferences("s1dash", Context.MODE_PRIVATE)
        val todo = plan { k -> p.getString(k, null) }
        if ("tailscale" in todo) try {
            ctx.sendBroadcast(Intent(CONNECT).setClassName(TAILSCALE, "$TAILSCALE.IPNReceiver"))
            ConnLog.add("Start-up: asked Tailscale to connect")
        } catch (e: Exception) { ConnLog.add("Start-up: Tailscale not asked (${e.javaClass.simpleName})") }
        if ("open" in todo) {
            if (!Settings.canDrawOverlays(ctx)) { ConnLog.add("Start-up: not opened, 'display over other apps' isn't allowed"); return }
            try {
                ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                ConnLog.add("Start-up: opened S1 Dash")
            } catch (e: Exception) { ConnLog.add("Start-up: Android didn't let S1 Dash open (${e.javaClass.simpleName})") }
        }
    }
}
