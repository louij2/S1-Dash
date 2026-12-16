package com.louij2.s1dash

import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject

/**
 * This unit's Wi-Fi, Bluetooth and hotspot for the Connections screen (#1472).
 *
 * S1 Dash can't switch them itself: Android ignores Wi-Fi calls from apps built for 29 or newer and Bluetooth calls
 * from 33 on. The "S1 Dash Switches" helper (switches/, built for 28, same signing key) does it in one tap. Without
 * it, or when Android refuses the helper, a tap opens Android's own panel for that radio, one tap further away.
 * What's shown is always read back from Android, never what was asked for.
 */
object Links {
    const val HELPER = "com.louij2.s1dash.switches"
    private val HELPER_URI: Uri get() = Uri.parse("content://$HELPER")
    private const val WAIT_MS = 20_000L

    /** One radio, in the words the page uses. */
    fun wifiWord(s: Int) = when (s) { 0 -> "stopping"; 1 -> "off"; 2 -> "starting"; 3 -> "on"; else -> "unknown" }
    fun btWord(s: Int) = when (s) { BluetoothAdapter.STATE_OFF -> "off"; BluetoothAdapter.STATE_TURNING_ON -> "starting"
        BluetoothAdapter.STATE_ON -> "on"; BluetoothAdapter.STATE_TURNING_OFF -> "stopping"; else -> "unknown" }
    /** The hotspot, from the interfaces Android is sharing on: a Wi-Fi one means on. USB and Bluetooth sharing don't count. */
    fun apWord(shared: List<String>?) = if (shared.orEmpty().any { i -> listOf("wlan", "swlan", "ap", "softap", "wifi").any { i.startsWith(it) } }) "on" else "off"

    private class Ask(val on: Boolean, val at: Long)
    private val asked = java.util.concurrent.ConcurrentHashMap<String, Ask>()
    private val notes = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** "" = settled; "on"/"off" = asked and not there yet. Gives up after [WAIT_MS] and says so. */
    private fun pending(which: String, now: String): String {
        val a = asked[which] ?: return ""
        val want = if (a.on) "on" else "off"
        if (now == want) { asked.remove(which); notes.remove(which); return "" }
        if (System.currentTimeMillis() - a.at > WAIT_MS) { asked.remove(which); notes[which] = "Android didn't switch it $want"; return "" }
        return want
    }

    fun helperInstalled(ctx: Context) = try { ctx.packageManager.getPackageInfo(HELPER, 0); true } catch (_: Exception) { false }

    fun stateJson(ctx: Context): String {
        val wm = ctx.applicationContext.getSystemService(WifiManager::class.java)
        val bt = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        val wifi = wifiWord(wm?.wifiState ?: -1)
        val blue = btWord(try { bt?.state ?: -1 } catch (_: SecurityException) { -1 })
        val ap = apWord(shared(ctx))
        val w = JSONObject().put("state", wifi).put("pending", pending("wifi", wifi)).put("note", notes["wifi"] ?: "")
        if (wifi == "on") {
            w.put("ssid", AdbHome.ssid(ctx) ?: JSONObject.NULL)
            @Suppress("DEPRECATION") val i = wm?.connectionInfo
            if (i != null && i.networkId != -1 && i.rssi in -120..-1) w.put("signal", i.rssi)
        }
        val b = JSONObject().put("state", blue).put("pending", pending("bluetooth", blue)).put("note", notes["bluetooth"] ?: "")
            .put("devices", JSONArray(if (blue == "on") connected(ctx, bt) else emptyList<String>())).put("uses", JSONArray(bluetoothUses()))
        val h = JSONObject().put("state", ap).put("pending", pending("hotspot", ap)).put("note", notes["hotspot"] ?: "")
        return JSONObject().put("helper", helperInstalled(ctx)).put("wifi", w).put("bluetooth", b).put("hotspot", h).put("relay", CarRelay.json(ctx)).toString()
    }

    /** Android keeps this message for whoever asks (checked on Android 13); its hotspot on/off one it doesn't. */
    private fun shared(ctx: Context): List<String>? = try {
        ctx.applicationContext.registerReceiver(null, IntentFilter("android.net.conn.TETHER_STATE_CHANGED"))?.getStringArrayListExtra("tetherArray")
    } catch (_: Exception) { null }

    /** What S1 Dash itself would lose with Bluetooth off, for the question before switching it off. */
    private fun bluetoothUses(): List<String> {
        val out = ArrayList<String>()
        if (DataHub.Logger.active || DataHub.AutoLogger.recording) out += "a log is recording"
        if (DataHub.status["ecu"]?.startsWith("connected") == true) out += "the ECU dongle is connected"
        if (DataHub.status["simos"] == "connected") out += "SimosTools is using the dongle"
        if (DataHub.status["bm6"]?.startsWith("connected") == true) out += "the battery monitor is connected"
        return out
    }

    /** Names of what's connected. Android has no public list across profiles; isConnected() is there on every version, unlisted. */
    @SuppressLint("MissingPermission")
    private fun connected(ctx: Context, bt: BluetoothAdapter?): List<String> = try {
        val live = LinkedHashSet<BluetoothDevice>()
        bt?.bondedDevices?.filterTo(live) { d -> try { d.javaClass.getMethod("isConnected").invoke(d) == true } catch (_: Exception) { false } }
        (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).getConnectedDevices(android.bluetooth.BluetoothProfile.GATT).forEach { live.add(it) }
        live.map { it.name ?: "unnamed" }.distinct()
    } catch (_: Exception) { emptyList() }

    /** On or off: the helper if it's there, else Android's own panel. */
    fun set(a: Activity, which: String, on: Boolean) {
        if (which !in setOf("wifi", "bluetooth", "hotspot")) return
        notes.remove(which)
        if (!helperInstalled(a)) { openAndroid(a, which, on); return }
        asked[which] = Ask(on, System.currentTimeMillis())
        Thread({
            // Android refuses Wi-Fi while the hotspot is on (checked on Android 13), so that goes off first. The page has asked.
            if (which == "wifi" && on && apWord(shared(a)) == "on") {
                call(a, "hotspot", "off")
                val t = System.currentTimeMillis()
                while (apWord(shared(a)) == "on" && System.currentTimeMillis() - t < 6_000) Thread.sleep(250)
            }
            val r = call(a, which, if (on) "on" else "off")
            if (r?.getBoolean("ok") != true) {
                asked.remove(which)
                notes[which] = r?.getString("error") ?: "the Switches helper didn't answer"
                openAndroid(a, which, on)
            }
        }, "links-$which").start()
    }

    /** The first call after a restart can come before Android has the helper ready, so one more try. */
    private fun call(ctx: Context, which: String, arg: String): android.os.Bundle? {
        for (i in 0..1) {
            try { ctx.contentResolver.call(HELPER_URI, which, arg, null)?.let { return it } } catch (_: Exception) {}
            if (i == 0) Thread.sleep(1_000)
        }
        return null
    }

    /** Android's own screen for it. Bluetooth on has a one-tap question; off and the rest are in its settings. */
    @SuppressLint("MissingPermission")
    fun openAndroid(a: Activity, which: String, on: Boolean) {
        val bt = (a.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        val btOff = try { bt?.isEnabled == false } catch (_: SecurityException) { false }
        val tries = when (which) {
            "wifi" -> listOf(if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS), Intent(Settings.ACTION_WIFI_SETTINGS))
            "bluetooth" -> (if (on && btOff) listOf(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) else emptyList()) + Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "hotspot" -> listOf(Intent("android.settings.TETHER_SETTINGS"), Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings"), Intent(Settings.ACTION_WIRELESS_SETTINGS))
            "hotspotAllow" -> listOf(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$HELPER")))
            else -> return
        } + Intent(Settings.ACTION_SETTINGS)
        a.runOnUiThread { for (i in tries) try { a.startActivity(i); break } catch (_: Exception) {} }
    }
}
