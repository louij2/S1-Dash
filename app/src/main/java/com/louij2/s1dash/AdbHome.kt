package com.louij2.s1dash

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.provider.Settings
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject

/**
 * Wireless debugging back after a restart, on the home Wi-Fi only (#1307).
 *
 * Android turns Wireless debugging off at every restart, so a unit in a dock at home can't be reached over
 * ADB until someone taps it on again. With the switch on and WRITE_SECURE_SETTINGS granted once over ADB
 * (`adb shell pm grant com.louij2.s1dash android.permission.WRITE_SECURE_SETTINGS`), S1 Dash turns it on when
 * the unit is on a Wi-Fi remembered as home, and nowhere else: never on the car's, OpenHaldex's or a phone
 * hotspot. Leaving home turns it off again, but only if S1 Dash turned it on (someone switching it on by hand
 * in the car keeps it). A computer finds the port by mDNS (_adb-tls-connect._tcp) and connects with a key the
 * unit already trusts.
 */
object AdbHome {
    const val PERM = "android.permission.WRITE_SECURE_SETTINGS"
    private const val ADB_WIFI = "adb_wifi_enabled"
    private const val WE_ON = "adbHomeWeOn"
    private const val STATUS = "adbHomeStatus"

    private fun prefs(ctx: Context): SharedPreferences = ctx.applicationContext.getSharedPreferences("s1dash", Context.MODE_PRIVATE)
    private fun on(p: SharedPreferences) = p.getString("adbHome", "0") == "1"
    fun homes(p: SharedPreferences): List<String> = parseHomes(p.getString("adbHomeWifi", "") ?: "")

    /** One network name per line. */
    fun parseHomes(s: String): List<String> = s.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    const val BG_LOC = "android.permission.ACCESS_BACKGROUND_LOCATION"
    fun granted(ctx: Context) = ctx.checkSelfPermission(PERM) == PackageManager.PERMISSION_GRANTED
    /** Without it the Wi-Fi name reads as unknown after a restart (S1 Dash in the background): it would never see home. */
    fun bgLocation(ctx: Context) = ctx.checkSelfPermission(BG_LOC) == PackageManager.PERMISSION_GRANTED

    /** The Wi-Fi this unit is on, or null (not on Wi-Fi, or Android hides the name without location). */
    fun ssid(ctx: Context): String? {
        val wm = ctx.applicationContext.getSystemService(WifiManager::class.java) ?: return null
        @Suppress("DEPRECATION") val info = wm.connectionInfo ?: return null
        return cleanSsid(info.ssid)
    }

    fun cleanSsid(raw: String?): String? {
        val s = raw?.trim()?.removeSurrounding("\"") ?: return null
        return if (s.isEmpty() || s == "<unknown ssid>" || s == "0x") null else s
    }

    /** What to do, apart from Android: turn on, turn off, or leave it. Pure, for the tests. */
    enum class Act { ON, OFF, LEAVE }
    fun decide(switchOn: Boolean, ssid: String?, homes: List<String>, adbWifiOn: Boolean, weTurnedOn: Boolean): Act {
        val home = ssid != null && ssid in homes
        return when {
            switchOn && home && !adbWifiOn -> Act.ON
            adbWifiOn && weTurnedOn && (!home || !switchOn) -> Act.OFF   // left home, or the switch went off: only undo our own
            else -> Act.LEAVE
        }
    }

    /** The "ADB on" shortcut: on now, any Wi-Fi, someone's choice. Not marked as ours, so leaving home keeps it. */
    @Synchronized fun turnOnNow(ctx: Context): String {
        if (!granted(ctx)) return "ADB on: grant WRITE_SECURE_SETTINGS once over ADB first"
        val cr = ctx.contentResolver
        return try {
            if (Settings.Global.getInt(cr, "adb_enabled", 0) == 0) Settings.Global.putInt(cr, "adb_enabled", 1)
            Settings.Global.putInt(cr, ADB_WIFI, 1)
            prefs(ctx).edit().putBoolean(WE_ON, false).apply()
            val line = "Wireless debugging on" + (ssid(ctx)?.let { " (Wi-Fi $it)" } ?: "")
            ConnLog.add("ADB at home: $line, from the shortcut"); say(prefs(ctx), "$line, from the shortcut")
        } catch (e: SecurityException) { "Android refused: ${e.message ?: "no permission"}" }
    }

    @Synchronized fun apply(ctx: Context, why: String): String {
        val p = prefs(ctx)
        val cr = ctx.contentResolver
        if (!granted(ctx) || !bgLocation(ctx)) {
            return say(p, if (on(p)) "needs a one-off grant over ADB (see below)" else "off")
        }
        val adbOn = Settings.Global.getInt(cr, ADB_WIFI, 0) == 1
        val s = ssid(ctx)
        val act = decide(on(p), s, homes(p), adbOn, p.getBoolean(WE_ON, false))
        try {
            when (act) {
                Act.ON -> { Settings.Global.putInt(cr, ADB_WIFI, 1); p.edit().putBoolean(WE_ON, true).apply() }
                Act.OFF -> { Settings.Global.putInt(cr, ADB_WIFI, 0); p.edit().putBoolean(WE_ON, false).apply() }
                Act.LEAVE -> if (!adbOn) p.edit().putBoolean(WE_ON, false).apply()
            }
        } catch (e: SecurityException) {
            return say(p, "Android refused: ${e.message ?: "no permission"}")
        }
        val now = Settings.Global.getInt(cr, ADB_WIFI, 0) == 1
        val where = s ?: "no Wi-Fi"
        val line = when {
            act == Act.ON -> "turned on ($why): home Wi-Fi $where"
            act == Act.OFF -> "turned off ($why): $where isn't home"
            !on(p) -> "off" + if (now) " (Wireless debugging is on by hand)" else ""
            homes(p).isEmpty() -> "no home Wi-Fi set"
            now -> "on: $where"
            s != null && s in homes(p) -> "home Wi-Fi $where, but it didn't stay on: Developer options on?"
            else -> "waiting for home Wi-Fi (now: $where)"
        }
        ConnLog.add("ADB at home: $line")
        return say(p, line)
    }

    private fun say(p: SharedPreferences, s: String): String {
        p.edit().putString(STATUS, s).putLong("$STATUS.at", System.currentTimeMillis()).apply(); return s
    }

    fun stateJson(ctx: Context): String {
        val p = prefs(ctx)
        return JSONObject().put("granted", granted(ctx)).put("bgLocation", bgLocation(ctx)).put("ssid", ssid(ctx) ?: JSONObject.NULL)
            .put("homes", JSONArray(homes(p))).put("status", p.getString(STATUS, "") ?: "")
            .put("adbWifi", Settings.Global.getInt(ctx.contentResolver, ADB_WIFI, 0) == 1)
            .put("pkg", ctx.packageName).toString()
    }

    /** Remembers the Wi-Fi the unit is on now as home. Returns its name, or "" when not on a Wi-Fi. */
    fun useThisWifi(ctx: Context): String {
        val s = ssid(ctx) ?: return ""
        val p = prefs(ctx)
        p.edit().putString("adbHomeWifi", (homes(p) + s).distinct().joinToString("\n")).apply()
        kick(ctx, "home Wi-Fi set")
        return s
    }

    fun clearHomes(ctx: Context) { prefs(ctx).edit().putString("adbHomeWifi", "").apply(); kick(ctx, "home Wi-Fi cleared") }

    fun kick(ctx: Context, why: String) { Thread({ try { apply(ctx, why) } catch (_: Exception) {} }, "adb-home").start() }

    private var watching = false
    /** While S1 Dash runs: look again whenever the Wi-Fi changes. */
    @Synchronized fun watch(ctx: Context) {
        if (watching) return
        val cm = ctx.applicationContext.getSystemService(ConnectivityManager::class.java) ?: return
        val req = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        try {
            cm.registerNetworkCallback(req, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = kick(ctx.applicationContext, "Wi-Fi up")
                override fun onLost(network: Network) = kick(ctx.applicationContext, "Wi-Fi lost")
            })
            watching = true
        } catch (_: Exception) {}
        kick(ctx.applicationContext, "start")
    }

    /** After a restart: wait for a network, then for the Wi-Fi name, then decide. */
    fun scheduleBoot(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<BootWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("adb-home-boot", ExistingWorkPolicy.REPLACE, req)
    }

    class BootWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
        override fun doWork(): Result {
            val p = prefs(applicationContext)
            if (!on(p)) return Result.success()
            // The Wi-Fi name can lag the network by a few seconds after a restart.
            var waited = 0
            while (waited < 90 && ssid(applicationContext) == null) { Thread.sleep(3000); waited += 3 }
            apply(applicationContext, "after restart" + if (waited > 0) ", Wi-Fi name after ${waited} s" else "")
            return Result.success()
        }
    }
}

/** Restart (and S1 Dash updated): schedule the home-Wi-Fi check. Does nothing unless the switch is on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            if (ctx.getSharedPreferences("s1dash", Context.MODE_PRIVATE).getString("adbHome", "0") == "1") AdbHome.scheduleBoot(ctx)
        }
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) StartUp.onBoot(ctx)
    }
}
