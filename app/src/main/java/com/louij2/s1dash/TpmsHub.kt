package com.louij2.s1dash

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

/**
 * Tyres (#982). The readings come from one of:
 *  - "usb": a TPMS receiver on this unit's USB (the head unit, usually), read with Android's USB host;
 *  - "link": the head unit's S1 Dash, over the same Wi-Fi link a phone uses (SensorLink, UDP 47811);
 *  - "sim": made-up tyres, also in demo mode.
 * With "Send to the dash" on, a unit with the receiver broadcasts what it has every 2 s, so the dash
 * on another unit shows it. Each screen applies its own wheel swap and targets, and judges the alerts.
 * The receiver is only ever read: nothing is sent to it, and nothing to the car.
 */
object TpmsHub {
    val KEYS = Tpms.CODES.flatMap { listOf("tpms$it", "tpmsT$it", "tpmsA$it", "tpmsS$it", "tpmsB$it") }

    private val raw = arrayOfNulls<Tpms.Wheel>(4)   // receiver positions, before the swap
    @Volatile private var running = false
    private var thread: Thread? = null
    private var usb: TpmsUsbSource? = null
    private var decoder: TpmsDecoder = GenericTpmsDecoder()
    private var watch = Tpms.Watch(0)
    @Volatile private var source = "off"
    @Volatile private var linkAt = 0L
    @Volatile private var linkName = ""
    @Volatile private var linkNote = ""
    private val notified = HashSet<String>()

    @Synchronized
    fun start(ctx: Context, demo: Boolean) {
        stop()
        source = if (demo) "sim" else DataHub.setting("tpmsSource")
        if (source !in setOf("usb", "link", "sim")) { source = "off"; DataHub.status["tpms"] = "off"; return }
        running = true
        synchronized(raw) { raw.fill(null) }
        decoder = GenericTpmsDecoder()
        rawBytes = 0L; understood = false
        watch = Tpms.Watch(System.currentTimeMillis(), ::fmtP, ::fmtT)
        notified.clear()
        linkAt = 0L
        DataHub.holdLonger(KEYS, 5_000)
        when (source) {
            "usb" -> usb = TpmsUsbSource(ctx, DataHub.setting("tpmsBaud").toIntOrNull() ?: 19200) { b, n -> bytes(b, n, true) }.also { it.start() }
            "link" -> DataHub.status["tpms"] = "waiting for the head unit"
            "sim" -> DataHub.status["tpms"] = "simulated"
        }
        val relay = !demo && source != "link" && DataHub.setting("tpmsRelay") == "1"
        thread = Thread({ loop(ctx, relay) }, "tpms").apply { start() }
    }

    @Synchronized
    fun stop() {
        running = false
        source = "off"
        thread?.let { it.interrupt(); try { it.join(500) } catch (_: InterruptedException) {} }
        thread = null
        usb?.stop(); usb = null
        DataHub.status.remove("tpmsAlert"); DataHub.status.remove("tpmsAlerts")
    }

    /** The receiver was plugged in (UsbAttachActivity): look for it now rather than at the next try. */
    fun usbAttached() { usb?.poke() }

    /** Bytes from the receiver (or the simulator, [real] false: those aren't written to the raw log). */
    fun bytes(b: ByteArray, n: Int, real: Boolean) {
        if (real) RawLog.bytes(b, n)
        val frames = decoder.feed(b, n)
        val now = System.currentTimeMillis()
        synchronized(raw) { for (f in frames) raw[f.wheel] = Tpms.merge(raw[f.wheel], f, now) }
        if (real) for (f in frames) RawLog.note("  -> ${Tpms.CODES[f.wheel]} " + (f.kPa?.let { "%.1f kPa %.0f °C flags %d".format(it, f.tempC ?: 0.0, f.flags) } ?: "sensor ${f.sensorId}"))
        if (!real) return
        rawBytes += n
        if (frames.isNotEmpty()) { understood = true; DataHub.status["tpms"] = "receiving (${decoder.name})" }
        else if (!understood) DataHub.status["tpms"] = "$rawBytes bytes in, none understood yet: see logs/tpms-raw.log"
    }
    @Volatile private var rawBytes = 0L
    @Volatile private var understood = false

    /** A head unit's packet (SensorLink). Used only when this unit's source is "link". */
    fun fromLink(o: JSONObject, note: String, name: String) {
        if (source != "link") return
        val now = System.currentTimeMillis()
        linkAt = now; linkName = name; linkNote = note
        val ws = Tpms.fromLinkJson(o, now)
        synchronized(raw) {
            for (i in 0..3) {
                val w = ws[i] ?: continue
                val old = raw[i]
                // The age comes in whole ms off another clock: the same reading again isn't a new one.
                if (old != null && old.kPa == w.kPa && old.tempC == w.tempC && old.flags == w.flags && Math.abs(old.at - w.at) < 3000) continue
                raw[i] = w
            }
        }
        DataHub.status["tpms"] = "from $name" + (if (note.isNotEmpty()) ": $note" else "")
    }

    private fun loop(ctx: Context, relay: Boolean) {
        val sim = if (source == "sim") TpmsSim(target("tpmsFront", 230.0), target("tpmsRear", 220.0)) else null
        val t0 = System.currentTimeMillis()
        var sock: DatagramSocket? = null
        var lastSend = 0L
        val name = (Build.MANUFACTURER + " " + Build.MODEL).trim()
        try {
            if (relay) sock = DatagramSocket().apply { broadcast = true }
            while (running) {
                val now = System.currentTimeMillis()
                if (sim != null) {
                    // In odd chunks, the way a serial port hands bytes over.
                    val b = sim.bytes(now - t0)
                    var i = 0
                    while (i < b.size) { val k = minOf(b.size - i, 1 + Random.nextInt(12)); bytes(b.copyOfRange(i, i + k), k, false); i += k }
                }
                if (source == "link" && linkAt > 0 && now - linkAt > 10_000) DataHub.status["tpms"] = "$linkName quiet: same Wi-Fi? S1 Dash running there?"
                publish(ctx, now)
                if (sock != null && now - lastSend >= 2000) {
                    lastSend = now
                    val o = JSONObject().put("v", 1).put("id", SensorLink.me).put("src", name).put("t", now)
                        .put("tpms", Tpms.linkJson(synchronized(raw) { raw.toList() }, now)).put("tpmsSt", (DataHub.status["tpms"] ?: "").take(80))
                    val bytes = o.toString().toByteArray()
                    for (a in SensorLink.broadcasts()) try { sock.send(DatagramPacket(bytes, bytes.size, a, SensorLink.PORT)) } catch (_: Exception) {}
                }
                Thread.sleep(1000)
            }
        } catch (_: InterruptedException) {
        } catch (e: Exception) { DataHub.status["tpms"] = "stopped: ${e.javaClass.simpleName}" }
        finally { sock?.close() }
    }

    private fun target(key: String, def: Double) = DataHub.setting(key).toDoubleOrNull()?.takeIf { it in 50.0..600.0 } ?: def

    private fun publish(ctx: Context, now: Long) {
        val wheels = Tpms.swapped(synchronized(raw) { raw.toList() }, DataHub.setting("tpmsSwap"))
        val kmh = DataHub.get("ecuSpeed") ?: DataHub.get("speed") ?: DataHub.get("gpsSpeed")
        val alerts = watch.update(now, wheels, target("tpmsFront", 230.0), target("tpmsRear", 220.0), kmh)
        val states = Tpms.states(alerts)
        for (i in 0..3) {
            val c = Tpms.CODES[i]
            val w = wheels[i]
            if (w?.kPa != null && now - w.at <= Tpms.STALE_MS) {
                DataHub.put("tpms$c", w.kPa)
                w.tempC?.let { DataHub.put("tpmsT$c", it) }
                DataHub.put("tpmsA$c", ((now - w.at) / 1000).toDouble())
                DataHub.put("tpmsB$c", w.flags.toDouble())
            }
            DataHub.put("tpmsS$c", states[i].toDouble())
        }
        val ids = JSONArray(); wheels.forEach { ids.put(it?.id ?: "") }
        DataHub.status["tpmsIds"] = ids.toString()
        DataHub.status["tpmsBad"] = decoder.bad.toString()
        val arr = JSONArray()
        for (a in alerts) arr.put(JSONObject().put("code", a.code).put("wheel", a.wheel).put("level", a.level).put("text", a.text))
        DataHub.status["tpmsAlerts"] = arr.toString()
        DataHub.status["tpmsAlert"] = alerts.firstOrNull()?.let { JSONObject().put("code", it.code).put("level", it.level).put("text", it.text).toString() } ?: ""
        // A notification as each alert starts (S1 Dash may be behind CarPlay); again only after it cleared.
        val keys = alerts.map { it.code + it.wheel }.toSet()
        for (a in alerts) if (notified.add(a.code + a.wheel)) { ConnLog.add("Tyre alert: ${a.text}"); if (source != "sim") notify(ctx, a) }
        notified.retainAll(keys)
    }

    private fun notify(ctx: Context, a: Tpms.Alert) {
        try {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(NotificationChannel("tpms", "Tyre alerts", NotificationManager.IMPORTANCE_HIGH))
            val open = PendingIntent.getActivity(ctx, 3, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            nm.notify(9820 + a.wheel, Notification.Builder(ctx, "tpms").setSmallIcon(android.R.drawable.stat_sys_warning).setContentTitle("S1 tyres")
                .setContentText(a.text).setStyle(Notification.BigTextStyle().bigText(a.text)).setContentIntent(open).setAutoCancel(true).build())
        } catch (_: Exception) {}
    }

    fun fmtP(kPa: Double): String = when (DataHub.setting("unitPressure")) {
        "psi" -> "%.1f psi".format(kPa * 0.145038)
        "kPa" -> "%.0f kPa".format(kPa)
        else -> "%.2f bar".format(kPa / 100)
    }

    fun fmtT(c: Double): String = if (DataHub.setting("unitTemp") == "F") "%.0f °F".format(c * 9 / 5 + 32) else "%.0f °C".format(c)

    /**
     * Every byte off the receiver, with the time, so its real protocol can be read later
     * (logs/tpms-raw.log; at 2 MB it moves to tpms-raw.1.log and a new one starts).
     */
    object RawLog {
        private const val CAP = 2_000_000L
        private val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

        fun bytes(b: ByteArray, n: Int) = note("rx " + (0 until n).joinToString(" ") { "%02X".format(b[it]) })

        @Synchronized
        fun note(s: String) {
            try {
                val f = File(DataHub.Logger.dir(), "tpms-raw.log")
                if (f.length() > CAP) f.renameTo(File(f.parentFile, "tpms-raw.1.log"))
                f.appendText(stamp.format(Date()) + "  " + s + "\n")
            } catch (_: Exception) {}
        }
    }
}

/**
 * The TPMS receiver on USB: finds it (CH340, CP210x, PL2303, FTDI or CDC serial), asks for the USB
 * permission once, reads at [baud] and hands the bytes on. Unplugged, it looks again every few
 * seconds, or at once when Android says it's back (UsbAttachActivity).
 */
class TpmsUsbSource(private val ctx: Context, private val baud: Int, private val sink: (ByteArray, Int) -> Unit) {
    @Volatile private var running = false
    private var thread: Thread? = null
    private val lock = Object()
    private var asked: String? = null
    private var described: String? = null

    fun start() {
        running = true
        thread = Thread({ loop() }, "tpms-usb").apply { start() }
    }

    fun stop() {
        running = false
        thread?.interrupt()
        thread = null
    }

    fun poke() = synchronized(lock) { lock.notifyAll() }

    private fun pause(ms: Long) = synchronized(lock) { lock.wait(ms) }

    private fun say(s: String) {
        if (DataHub.status["tpms"] != s) { ConnLog.add("Tyres: $s"); TpmsHub.RawLog.note("status: $s") }
        DataHub.status["tpms"] = s
    }

    companion object {
        const val PERMISSION = "com.louij2.s1dash.USB_PERMISSION"
        /** Same list as res/xml/device_filter.xml (vendor id to product id). */
        val RECEIVER_CHIPS = setOf(
            0x1A86 to 0x7523, 0x1A86 to 0x5523, 0x1A86 to 0x7522, 0x1A86 to 0x55D4, // CH340 / CH341 / CH340K / CH9102
            0x10C4 to 0xEA60, 0x10C4 to 0xEA70,                                       // CP2102 / CP2105
            0x067B to 0x2303, 0x067B to 0x23A3,                                       // PL2303 / PL2303GC
            0x0403 to 0x6001, 0x0403 to 0x6015,                                       // FTDI FT232R / FT-X
        )
    }

    private fun loop() {
        val um = ctx.getSystemService(Context.USB_SERVICE) as UsbManager
        try {
            while (running) {
                // Only the USB-serial chips in res/xml/device_filter.xml: the prober also matches any CDC device by class,
                // and the head unit's CarPlay box or CAN interface must never be asked for, opened or have DTR set.
                val drivers = try { UsbSerialProber.getDefaultProber().findAllDrivers(um) } catch (_: Exception) { emptyList() }
                    .filter { (it.device.vendorId to it.device.productId) in RECEIVER_CHIPS }
                if (drivers.isEmpty()) {
                    val others = um.deviceList.values.joinToString(", ") { id(it) }
                    say("receiver not found" + if (others.isNotEmpty()) " (USB: $others)" else ": plugged in?")
                    pause(5000); continue
                }
                val d = drivers[0]
                val dev = d.device
                val what = "${id(dev)} ${d.javaClass.simpleName.removeSuffix("SerialDriver")} ${dev.manufacturerName ?: ""} ${dev.productName ?: ""}".replace(Regex("\\s+"), " ").trim()
                if (described != what) { described = what; TpmsHub.RawLog.note("device: $what, ${dev.interfaceCount} interface(s), baud $baud") }
                if (!um.hasPermission(dev)) {
                    if (asked != dev.deviceName) {
                        asked = dev.deviceName
                        val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                        try { um.requestPermission(dev, PendingIntent.getBroadcast(ctx, 0, Intent(PERMISSION).setPackage(ctx.packageName), flags)) } catch (_: Exception) {}
                    }
                    say("waiting for USB permission: tap OK on the screen with the receiver")
                    pause(2000); continue
                }
                val conn = um.openDevice(dev)
                if (conn == null) { say("couldn't open the receiver"); pause(5000); continue }
                val port: UsbSerialPort = d.ports[0]
                try {
                    port.open(conn)
                    port.setParameters(baud, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
                    try { port.dtr = true; port.rts = true } catch (_: Exception) {} // as a PC's serial port opens; no data is sent
                    say("connected: $what at $baud baud, waiting for a sensor")
                    val buf = ByteArray(1024)
                    while (running) {
                        val n = port.read(buf, 1000)
                        if (n > 0) sink(buf, n)
                    }
                } catch (e: java.io.IOException) {
                    if (running) say("receiver unplugged or stopped (${e.message ?: e.javaClass.simpleName})")
                } finally {
                    try { port.close() } catch (_: Exception) {}
                }
                asked = null
                pause(2000)
            }
        } catch (_: InterruptedException) {}
    }

    private fun id(d: UsbDevice) = "%04X:%04X".format(d.vendorId, d.productId)

}

/**
 * Android opens this when the receiver is plugged in (device_filter.xml). It has no screen: it
 * tells the tyre source to look now, and closes. Ticking "always" in Android's question gives S1
 * Dash the receiver for good, without S1 Dash coming to the front at every start.
 */
class UsbAttachActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DataHub.init(this)
        TpmsHub.usbAttached()
        finish()
    }
}
