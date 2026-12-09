package com.louij2.s1dash

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * The Dragy GPS box, for Chrono.
 *
 * - [launchIntent] finds the Dragy app on this unit by its name (no package name guessed).
 * - [check] listens to the Dragy for 20 s and keeps what it sends in logs/dragy-raw.log, so its data
 *   can be read properly later. It only turns on notifications for the data line (fd02): it never
 *   writes to the Dragy's settings or its firmware-update service.
 *
 * The Dragy takes one Bluetooth connection, so close the Dragy app first (like the BM6 and the dongle).
 */
object Dragy {
    val SERVICE: UUID = UUID.fromString("0000fd00-0000-1000-8000-00805f9b34fb")
    val DATA: UUID = UUID.fromString("0000fd02-0000-1000-8000-00805f9b34fb")
    private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    fun isDragyName(name: String?) = name != null && (name.startsWith("DRG", true) || name.contains("dragy", true))

    /** Lines end in CR LF; with a small MTU one line arrives in several notifications. */
    class Lines {
        private val buf = StringBuilder()
        fun feed(bytes: ByteArray): List<String> {
            buf.append(String(bytes, Charsets.US_ASCII))
            val out = ArrayList<String>()
            while (true) {
                val i = buf.indexOf("\n"); if (i < 0) break
                val line = buf.substring(0, i).trimEnd('\r'); buf.delete(0, i + 1)
                if (line.isNotEmpty()) out.add(line)
            }
            if (buf.length > 512) buf.setLength(0)
            return out
        }
    }

    /** What a line says about the fix, as far as known: "@,time,lat,lon,speed,fix,sats,accuracy,". Null if not that shape. */
    data class Fix(val ok: Boolean, val sats: Int)
    fun fixOf(line: String): Fix? {
        val f = line.split(",")
        if (f.size < 8 || f[0] != "@") return null
        val fix = f[f.size - 4].toIntOrNull() ?: return null
        val sats = f[f.size - 3].toIntOrNull() ?: return null
        return Fix(fix > 0, sats)
    }

    fun launchIntent(ctx: Context): Intent? {
        val pm = ctx.packageManager
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val hit = pm.queryIntentActivities(q, PackageManager.MATCH_ALL).firstOrNull {
            it.loadLabel(pm).toString().contains("dragy", true) || it.activityInfo.packageName.contains("dragy", true)
        } ?: return null
        return pm.getLaunchIntentForPackage(hit.activityInfo.packageName)
    }

    @Volatile private var checking = false

    /** Blocking, about 35 s at most; run it off the UI thread. JSON: {found, name, lines, fix, sats, sample, note}. */
    @SuppressLint("MissingPermission")
    fun check(ctx: Context): String {
        val o = JSONObject().put("found", false)
        if (checking) return o.put("note", "A check is already running").toString()
        checking = true
        var gatt: BluetoothGatt? = null
        try {
            val bt = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
                ?: return o.put("note", "No Bluetooth on this unit").toString()
            if (!bt.isEnabled) return o.put("note", "Bluetooth is off").toString()
            val found = LinkedBlockingQueue<BluetoothDevice>()
            val cb = object : ScanCallback() {
                override fun onScanResult(t: Int, r: ScanResult) {
                    if (isDragyName(r.device.name ?: r.scanRecord?.deviceName)) found.offer(r.device)
                }
            }
            val scanner = bt.bluetoothLeScanner ?: return o.put("note", "Bluetooth scanning isn't available").toString()
            val dev = try {
                scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
                found.poll(12, TimeUnit.SECONDS)
            } finally { try { scanner.stopScan(cb) } catch (_: Exception) {} }
                ?: return o.put("note", "No Dragy found. Switch it on and close the Dragy app (it takes the only connection)").toString()
            o.put("found", true).put("name", dev.name ?: dev.address)

            val lines = ArrayList<String>()
            val reader = Lines()
            val log = File(DataHub.Logger.dir(), "dragy-raw.log")
            val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", java.util.Locale.UK)
            log.appendText("\n# check ${stamp.format(java.util.Date())} ${dev.name} ${dev.address}\n")
            val ready = java.util.concurrent.CountDownLatch(1)
            gatt = dev.connectGatt(ctx, false, object : BluetoothGattCallback() {
                override fun onConnectionStateChange(g: BluetoothGatt, status: Int, state: Int) {
                    if (state == BluetoothProfile.STATE_CONNECTED) g.discoverServices() else ready.countDown()
                }
                override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                    val svc = g.getService(SERVICE)
                    log.appendText("# services " + g.services.joinToString(" ") { s -> s.uuid.toString().substring(4, 8) + "[" + s.characteristics.joinToString(",") { it.uuid.toString().substring(4, 8) } + "]" } + "\n")
                    val ch = svc?.getCharacteristic(DATA) ?: run { ready.countDown(); return }
                    g.setCharacteristicNotification(ch, true)
                    val d = ch.getDescriptor(CCCD) ?: run { ready.countDown(); return }
                    @Suppress("DEPRECATION")
                    d.value = byteArrayOf(1, 0)
                    @Suppress("DEPRECATION")
                    g.writeDescriptor(d)
                    ready.countDown()
                }
                @Deprecated("Android 12 and older") override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
                    @Suppress("DEPRECATION") got(c.value)
                }
                override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) = got(value)
                private fun got(v: ByteArray?) {
                    if (v == null) return
                    val t = stamp.format(java.util.Date())
                    reader.feed(v).forEach { l -> synchronized(lines) { lines.add(l) }; log.appendText("$t $l\n") }
                }
            }, BluetoothDevice.TRANSPORT_LE)
            ready.await(15, TimeUnit.SECONDS)
            Thread.sleep(20_000)
            val all = synchronized(lines) { lines.toList() }
            val fixes = all.mapNotNull { fixOf(it) }
            o.put("lines", all.size).put("sample", all.lastOrNull() ?: "")
                .put("fix", fixes.any { it.ok }).put("sats", fixes.maxOfOrNull { it.sats } ?: 0)
                .put("note", when {
                    all.isEmpty() -> "Connected, but it sent nothing. Its data may need the Dragy app's start-up, so S1 Dash keeps using the phone or this unit's GPS"
                    fixes.any { it.ok } -> "It sends positions. Saved in logs/dragy-raw.log so its speed and position can be added to Chrono"
                    else -> "It sends lines but has no satellite fix yet. Try outside with a clear sky"
                })
            log.appendText("# end: ${all.size} lines\n")
        } catch (e: SecurityException) {
            o.put("note", "S1 Dash needs the Nearby devices permission (Settings › Permissions)")
        } catch (e: Exception) {
            o.put("note", "Check failed: " + (e.message ?: e.javaClass.simpleName))
        } finally {
            try { gatt?.disconnect(); gatt?.close() } catch (_: Exception) {}
            checking = false
        }
        return o.toString()
    }
}
