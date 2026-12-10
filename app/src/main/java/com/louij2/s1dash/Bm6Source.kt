package com.louij2.s1dash

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.ParcelUuid
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * The Leagend BM6 on the battery posts. It takes ONE connection and stops advertising while it's
 * held, so S1 Dash connects the moment it sees an advertisement and keeps the link: the live
 * reading streams once a second after one request. On every connect it first collects the last
 * start's voltage curve and the history since the last read (a record every 2 minutes, kept by
 * the sensor while the head unit is off), which gives the overnight resting voltage.
 * Never the vendor app: it would take the connection (and it reports GPS home).
 */
@SuppressLint("MissingPermission")
class Bm6Source(private val ctx: Context, private val mac: String) {
    @Volatile private var running = false
    private var thread: Thread? = null
    @Volatile private var gatt: BluetoothGatt? = null
    @Volatile private var tx: BluetoothGattCharacteristic? = null
    private val packets = LinkedBlockingQueue<ByteArray>()
    @Volatile private var key: ByteArray? = null
    private var ready = CountDownLatch(1)
    @Volatile private var ok = false
    @Volatile private var linkDown = false
    private val watch = Battery.Watch { System.currentTimeMillis() }

    fun start() {
        running = true
        DataHub.holdLonger(KEYS, 5_000)
        thread = Thread({ loop() }, "bm6").apply { start() }
    }

    fun stop() {
        running = false
        thread?.interrupt()
        close()
    }

    private fun say(s: String) {
        if (DataHub.status["bm6"] != s) ConnLog.add("Battery monitor: $s")
        DataHub.status["bm6"] = s
    }

    private fun loop() {
        val backoff = Backoff(longArrayOf(8_000, 15_000, 30_000, 60_000))
        while (running) {
            try {
                if (IsoTpBleTransport.heldElsewhere(ctx, mac, NAME)) {
                    say("held by another app (the BM6 app?): close it")
                    sleep(30_000); continue
                }
                say("searching")
                val dev = find()
                if (dev == null) { say("not in range: on the battery, nothing else connected?"); sleep(backoff.next()); continue }
                if (!connect(dev)) { say("didn't connect"); close(); sleep(backoff.next()); continue }
                backoff.reset()
                session()
            } catch (_: InterruptedException) {
                break
            } catch (e: Exception) {
                say("error: ${e.javaClass.simpleName}")
            }
            close()
            if (running) sleep(backoff.next())
        }
        close()
    }

    /** Scans briefly; the BM6 advertises every few seconds and only while nobody holds it. */
    private fun find(): BluetoothDevice? {
        val bt = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter ?: return null
        if (!bt.isEnabled) { say("Bluetooth is off"); return null }
        val scanner = bt.bluetoothLeScanner ?: return null
        val found = LinkedBlockingQueue<BluetoothDevice>()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, r: ScanResult) {
                val name = r.device.name ?: r.scanRecord?.deviceName ?: ""
                if (mac.isNotBlank()) { if (r.device.address.equals(mac.trim(), true)) found.offer(r.device) }
                else if (name.startsWith(NAME) || r.scanRecord?.serviceUuids?.contains(ParcelUuid(SERVICE)) == true) found.offer(r.device)
            }
        }
        val filters = if (mac.isNotBlank()) listOf(ScanFilter.Builder().setDeviceAddress(mac.trim().uppercase()).build())
        else listOf(ScanFilter.Builder().setDeviceName(NAME).build(), ScanFilter.Builder().setServiceUuid(ParcelUuid(SERVICE)).build())
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        return try {
            scanner.startScan(filters, settings, cb)
            found.poll(15, TimeUnit.SECONDS) // the gap between adverts can reach ~40 s; the next scan catches those
        } catch (_: Exception) { null } finally {
            try { scanner.stopScan(cb) } catch (_: Exception) {}
        }
    }

    private fun connect(dev: BluetoothDevice): Boolean {
        say("connecting")
        ready = CountDownLatch(1)
        ok = false
        linkDown = false
        key = null
        packets.clear()
        gatt = dev.connectGatt(ctx, false, callback, BluetoothDevice.TRANSPORT_LE)
        return ready.await(15, TimeUnit.SECONDS) && ok
    }

    private fun session() {
        // Which key: a BM6 answers only commands made with its own.
        if (!handshake()) { say("connected, but it doesn't answer like a BM6"); return }
        setBatteryType()
        say("reading the last start")
        readCrank()
        say("reading its history")
        readHistory()
        say("connected")
        write(Bm6.LIVE)
        var last = System.currentTimeMillis()
        var asked = last
        while (running && !linkDown) {
            val p = packets.poll(1, TimeUnit.SECONDS)
            val now = System.currentTimeMillis()
            val l = p?.let { Bm6.live(it) }
            if (l != null) {
                last = now
                DataHub.put("bmVolts", l.volts)
                DataHub.put("bmTemp", l.tempC.toDouble())
                DataHub.put("bmSoc", l.soc.toDouble())
                DataHub.put("bmCharging", if (l.charging) 1.0 else 0.0)
            }
            alert(watch.update(DataHub.liveGet("bmVolts"), DataHub.liveGet("battery"), DataHub.liveGet("hxVolts"), DataHub.liveGet("rpm")))
            if (now - last > 10_000 && now - asked > 10_000) { write(Bm6.LIVE); asked = now }
            if (now - last > 30_000) { say("stopped sending: reconnecting"); return }
        }
        if (linkDown) say("link dropped")
    }

    private fun handshake(): Boolean {
        for (k in listOf(Bm6.KEY, Bm6.KEY_BM7)) {
            key = k
            packets.clear()
            write(Bm6.VERSION)
            val r = packets.poll(2500, TimeUnit.MILLISECONDS)
            if (r != null && Bm6.plausible(r)) return true
        }
        key = Bm6.KEY
        return false
    }

    /** Sends the battery type chosen in Settings, once per change. "Leave as it is" sends nothing. */
    private fun setBatteryType() {
        val want = DataHub.setting("bm6Type")
        val code = Bm6.BATTERY_TYPES[want] ?: return
        if (DataHub.prefs.getString("bm6TypeSent", "") == want) return
        packets.clear()
        if (!write(Bm6.batteryType(code))) return
        packets.poll(1500, TimeUnit.MILLISECONDS)
        DataHub.prefs.edit().putString("bm6TypeSent", want).apply()
        ConnLog.add("Battery monitor: battery type set to $want")
    }

    /** The sensor hands the last start's curve out once; keep it. Nothing new is just the ff acknowledgement. */
    private fun readCrank() {
        packets.clear()
        write(Bm6.CRANK)
        val got = ArrayList<ByteArray>()
        val end = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < end) {
            val p = packets.poll(if (got.size > 1) 800 else 2000, TimeUnit.MILLISECONDS) ?: break
            if (Bm6.live(p) != null) continue
            got += p
            if (Bm6.toHex(p).contains("fffefe")) break
        }
        Bm6Store.rawLog("crank", got)
        val c = Bm6.crank(got) ?: return
        Bm6Store.addCrank(c, System.currentTimeMillis() / 1000)
        Battery.crankAlert(c.minVolts)?.let { ConnLog.add("Battery alert: ${it.text}"); notify(it) } // the Battery screen marks it too
    }

    private fun readHistory() {
        val now = System.currentTimeMillis() / 1000
        val n = Battery.recordsToRead(Bm6Store.lastRead(), now)
        packets.clear()
        val reader = Bm6.HistoryReader()
        write(Bm6.history(0, n))
        val end = System.currentTimeMillis() + 40_000
        while (!reader.done && System.currentTimeMillis() < end && !linkDown) {
            val p = packets.poll(5, TimeUnit.SECONDS) ?: break
            reader.feed(p)
        }
        if (!reader.done || reader.broken) { Bm6Store.rawNote("history read incomplete (asked $n, done=${reader.done})"); return }
        Bm6Store.addHistory(reader.records, now)
    }

    @Volatile private var lastAlert: String? = null

    /** On screen through status bmAlert; a notification when one starts (it may be behind CarPlay). */
    private fun alert(a: Battery.Alert?) {
        if (a == null) { if (lastAlert != null) { lastAlert = null; DataHub.status["bmAlert"] = "" }; return }
        DataHub.status["bmAlert"] = JSONObject().put("code", a.code).put("level", a.level).put("text", a.text).toString()
        if (a.code == lastAlert) return
        lastAlert = a.code
        ConnLog.add("Battery alert: ${a.text}")
        notify(a)
    }

    private fun notify(a: Battery.Alert) {
        try {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(NotificationChannel(ALERTS, "Battery alerts", NotificationManager.IMPORTANCE_HIGH))
            val open = PendingIntent.getActivity(ctx, 2, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            nm.notify(NOTE_ID, Notification.Builder(ctx, ALERTS).setSmallIcon(android.R.drawable.stat_sys_warning).setContentTitle("S1 battery")
                .setContentText(a.text).setStyle(Notification.BigTextStyle().bigText(a.text)).setContentIntent(open).setAutoCancel(true).build())
        } catch (_: Exception) {}
    }

    // ---------------- GATT ----------------
    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) g.discoverServices()
            else { if (ok) linkDown = true; ok = false; ready.countDown() }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS || g.getService(SERVICE) == null) { ready.countDown(); return }
            g.requestMtu(247) // a history packet is 160 bytes in one notification
        }

        @Suppress("DEPRECATION")
        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            val svc = g.getService(SERVICE) ?: run { ready.countDown(); return }
            tx = svc.getCharacteristic(WRITE)
            val rx = svc.getCharacteristic(NOTIFY) ?: run { ready.countDown(); return }
            g.setCharacteristicNotification(rx, true)
            val cccd = rx.getDescriptor(IsoTpBleTransport.CCCD) ?: run { ready.countDown(); return }
            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            g.writeDescriptor(cccd)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            ok = status == BluetoothGatt.GATT_SUCCESS && tx != null
            ready.countDown()
        }

        @Deprecated("Android 12 and older")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33) received(c.value ?: return)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) = received(value)
    }

    private fun received(raw: ByteArray) {
        if (raw.size < 16) return
        packets.offer(Bm6.decrypt(key ?: Bm6.KEY, raw))
    }

    @Suppress("DEPRECATION")
    private fun write(cmd: ByteArray): Boolean {
        val g = gatt ?: return false
        val c = tx ?: return false
        val pkt = Bm6.encrypt(key ?: Bm6.KEY, cmd)
        val type = if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0)
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        return if (Build.VERSION.SDK_INT >= 33) g.writeCharacteristic(c, pkt, type) == android.bluetooth.BluetoothStatusCodes.SUCCESS
        else { c.writeType = type; c.value = pkt; g.writeCharacteristic(c) }
    }

    private fun close() {
        try { gatt?.disconnect() } catch (_: Exception) {}
        try { gatt?.close() } catch (_: Exception) {}
        gatt = null
        tx = null
    }

    private fun sleep(ms: Long) { try { Thread.sleep(ms) } catch (_: InterruptedException) { running = false } }

    companion object {
        const val NAME = "BM6"
        val SERVICE: UUID = UUID.fromString("0000fff0-0000-1000-8000-00805f9b34fb")
        val WRITE: UUID = UUID.fromString("0000fff3-0000-1000-8000-00805f9b34fb")
        val NOTIFY: UUID = UUID.fromString("0000fff4-0000-1000-8000-00805f9b34fb")
        val KEYS = listOf("bmVolts", "bmTemp", "bmSoc", "bmCharging")
        private const val ALERTS = "battery-alerts"
        private const val NOTE_ID = 61
    }
}

/** The BM6's history and start curves on this device, and what the Battery screen shows of them. */
object Bm6Store {
    private val ctx get() = DataHub.appContext
    private fun dir() = File(ctx.filesDir, "bm6").also { it.mkdirs() }
    private val historyFile get() = File(dir(), "history.csv")
    private val cranksFile get() = File(dir(), "cranks.json")

    fun lastRead(): Long? = DataHub.prefs.getLong("bm6LastRead", 0L).takeIf { it > 0 }

    @Synchronized
    fun history(): List<Battery.Sample> = try {
        historyFile.readLines().mapNotNull { l ->
            val p = l.split(',')
            if (p.size < 5) null else Battery.Sample(p[0].toLong(), p[1].toDouble(), p[2].toInt(), p[3].toInt(), p[4].toInt())
        }
    } catch (_: Exception) { emptyList() }

    @Synchronized
    fun addHistory(records: List<Bm6.Record?>, readAt: Long) {
        val merged = Battery.merge(history(), records, readAt)
        val tmp = File(historyFile.path + ".tmp")
        tmp.writeText(merged.joinToString("") { "${it.at},${it.volts},${it.soc},${it.tempC},${it.flags}\n" })
        tmp.renameTo(historyFile)
        DataHub.prefs.edit().putLong("bm6LastRead", readAt).apply()
        ConnLog.add("Battery monitor: ${records.size} history records read")
    }

    @Synchronized
    fun cranks(): JSONArray = try { JSONArray(cranksFile.readText()) } catch (_: Exception) { JSONArray() }

    @Synchronized
    fun addCrank(c: Bm6.Crank, now: Long) {
        val all = cranks()
        all.put(JSONObject().put("at", now - c.ageMinutes * 60L).put("min", c.minVolts).put("samples", JSONArray(c.samples)))
        val keep = JSONArray((0 until all.length()).map { all.getJSONObject(it) }.sortedBy { it.getLong("at") }.takeLast(30))
        cranksFile.writeText(keep.toString())
    }

    /** Raw decrypted frames of the formats that are known from one write-up only, to check against a real unit. */
    fun rawLog(what: String, packets: List<ByteArray>) {
        if (packets.isEmpty()) return
        rawNote("$what: " + packets.joinToString(" ") { Bm6.toHex(it) })
    }

    fun rawNote(s: String) {
        try {
            val f = File(DataHub.Logger.dir(), "bm6-raw.log")
            if (f.length() > 2_000_000) f.delete()
            f.appendText(java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date()) + "  $s\n")
        } catch (_: Exception) {}
    }

    /** The day / week / month chart: 48, 28 or 30 buckets ending now. */
    fun historyJson(range: String): String {
        val now = System.currentTimeMillis() / 1000
        val (span, n) = when (range) { "week" -> 7 * 86400L to 28; "month" -> 30 * 86400L to 30; else -> 86400L to 48 }
        val arr = JSONArray()
        Battery.buckets(history(), now - span, now, n).forEach { b ->
            arr.put(JSONObject().put("at", b.from).put("min", b.min ?: JSONObject.NULL).put("max", b.max ?: JSONObject.NULL)
                .put("avg", b.avg ?: JSONObject.NULL).put("starts", b.starts))
        }
        return JSONObject().put("range", range).put("buckets", arr).toString()
    }

    /** For the Battery screen: the last park (resting voltage and its curve) and the last start. */
    fun info(): String {
        val o = JSONObject()
        val h = history()
        Battery.lastRest(h)?.let { r ->
            val part = h.filter { it.at in r.from..r.to }
            o.put("rest", JSONObject().put("from", r.from).put("to", r.to).put("volts", r.volts).put("min", r.minVolts).put("ongoing", r.ongoing)
                .put("curve", JSONArray(Battery.thin(part.map { it.volts }, 160))))
        }
        val c = cranks()
        if (c.length() > 0) {
            val last = c.getJSONObject(c.length() - 1)
            val s = last.getJSONArray("samples")
            o.put("crank", JSONObject().put("at", last.getLong("at")).put("min", last.getDouble("min"))
                .put("curve", JSONArray(Battery.thin((0 until s.length()).map { s.getDouble(it) }, 120))))
            o.put("cranks", JSONArray((0 until c.length()).map { c.getJSONObject(it) }.takeLast(10).map { JSONObject().put("at", it.getLong("at")).put("min", it.getDouble("min")) }))
        }
        lastRead()?.let { o.put("lastRead", it) }
        o.put("records", h.size)
        return o.toString()
    }
}
