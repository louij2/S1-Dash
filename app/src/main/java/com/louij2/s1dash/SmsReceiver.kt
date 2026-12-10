package com.louij2.s1dash

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsManager
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * "Text the car" (#1263, Settings › Text the car, off unless switched on): answers WHERE / STATUS texts
 * from the numbers on the list that carry the PIN (rules in [SmsCommand]). S1 Dash doesn't have to be
 * the default SMS app: any app with RECEIVE_SMS gets incoming texts and can send with SEND_SMS; it just
 * can't write to the Messages app's store, which it doesn't need. Only works while the unit has power.
 */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        DataHub.init(ctx)          // the text may wake the app from cold
        if (DataHub.setting("smsEnabled") != "1") return
        val msgs = try { Telephony.Sms.Intents.getMessagesFromIntent(intent) } catch (_: Exception) { null } ?: return
        val byFrom = msgs.filterNotNull().groupBy { it.originatingAddress ?: "" }
        val pending = goAsync()
        Thread({
            try { byFrom.forEach { (from, parts) -> handle(ctx.applicationContext, from, parts.joinToString("") { it.messageBody ?: "" }) } }
            finally { pending.finish() }
        }, "sms-cmd").start()
    }

    companion object {
        private const val P_GUARD = "smsGuard"
        private const val P_HASH = "smsPinHash"    // not a DataHub setting: never goes to the WebView
        private const val P_SALT = "smsPinSalt"
        private const val P_MSG = "smsMsg"

        fun canText(ctx: Context): Boolean {
            val pm = ctx.packageManager
            return if (Build.VERSION.SDK_INT >= 33) pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_MESSAGING)
            else pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
        }

        fun allowed(ctx: Context) = listOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS)
            .all { ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

        /** Stores a new PIN as a salted hash; "" = the PIN is too short. */
        fun setPin(pin: String): String {
            val p = pin.trim()
            if (p.length < 4 || !p.all { it.isDigit() }) return "The PIN is 4 or more digits"
            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
            DataHub.prefs.edit().putString(P_SALT, salt).putString(P_HASH, SmsCommand.pinHash(p, salt)).apply()
            return ""
        }

        fun stateJson(ctx: Context): String = JSONObject().put("on", DataHub.setting("smsEnabled") == "1")
            .put("phone", canText(ctx)).put("allowed", allowed(ctx))
            .put("pin", !DataHub.prefs.getString(P_HASH, null).isNullOrEmpty())
            .put("numbers", SmsCommand.numbers(DataHub.setting("smsNumbers")).size)
            .put("msg", DataHub.prefs.getString(P_MSG, "") ?: "").toString()

        private const val P_LOG = "smsLog"

        private fun say(msg: String) {
            DataHub.prefs.edit().putString(P_MSG, SimpleDateFormat("HH:mm", Locale.UK).format(Date()) + " " + msg).apply()
            ConnLog.add("Text the car: $msg")
            val old = logJson()
            val all = listOf(JSONObject().put("t", System.currentTimeMillis()).put("m", msg)) + (0 until old.length()).map { old.getJSONObject(it) }
            DataHub.prefs.edit().putString(P_LOG, JSONArray(all.take(10)).toString()).apply()
        }

        /** The last 10 texts answered or ignored (listed numbers only, by their last 3 digits), newest first. */
        fun logJson(): JSONArray = try { JSONArray(DataHub.prefs.getString(P_LOG, "[]")) } catch (_: Exception) { JSONArray() }

        @Synchronized
        private fun handle(ctx: Context, from: String, body: String) {
            val p = DataHub.prefs
            val parsed = SmsCommand.parse(body, p.getString(P_HASH, "") ?: "", p.getString(P_SALT, "") ?: "")
            val now = System.currentTimeMillis()
            val day = SimpleDateFormat("yyyy-MM-dd", Locale.UK).format(Date(now))
            val (verdict, guard) = SmsCommand.check(loadGuard(), from, SmsCommand.numbers(DataHub.setting("smsNumbers")), parsed, now, day)
            saveGuard(guard)
            val tail = SmsCommand.normNumber(from).takeLast(3)
            if (verdict is SmsCommand.Verdict.Ignore) {
                // strangers and plain texts aren't logged by number; listed numbers are, by their last 3 digits
                if (verdict.why != "number not on the list" && verdict.why != "not a command") say("ignored a text from …$tail: ${verdict.why}")
                return
            }
            val cmd = (parsed as SmsCommand.Parsed.Ok).cmd
            if (!allowed(ctx)) { say("can't reply: SMS permission missing"); return }
            val car = car(now)
            try {
                @Suppress("DEPRECATION")
                val sms = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java) else SmsManager.getDefault()
                sms.sendMultipartTextMessage(from, null, sms.divideMessage(SmsCommand.reply(cmd, car, now)), null, null)
                say("answered ${cmd.name} to …$tail")
                TrackSender.note("sms_${cmd.name.lowercase()}", mapOf("to" to "…$tail"))
            } catch (e: Exception) { say("reply failed: ${e.javaClass.simpleName}") }
        }

        /** The newest we know: a live fix, else the tracker's last spot, else the trips' parked spot. */
        private fun car(now: Long): SmsCommand.Car {
            val live = ChronoHub.lastFix()?.takeIf { now - it.t < 120_000 }
            val spot = TrackSender.savedFrom(DataHub.prefs.getString("trackSaved", null))?.spot
            val parked = try { DataHub.prefs.getString("parked", null)?.let { JSONArray(it) } } catch (_: Exception) { null }
            val parkedAt = parked?.optLong(0)
            val rpm = DataHub.liveGet("rpm") ?: DataHub.liveGet("ohRpm")
            val engine = rpm?.let { it > 400 } ?: DataHub.liveGet("bmCharging")?.let { it == 1.0 }
            val v = DataHub.liveGet("bmVolts")
            return when {
                live != null -> SmsCommand.Car(live.lat, live.lon, live.acc, live.t, live.speed * 3.6, engine, v, parkedAt)
                spot != null -> SmsCommand.Car(spot.lat, spot.lon, spot.acc, spot.t, null, engine, v, parkedAt)
                parked != null -> SmsCommand.Car(parked.optDouble(1), parked.optDouble(2), null, parkedAt, null, engine, v, parkedAt)
                else -> SmsCommand.Car(null, null, null, null, null, engine, v, null)
            }
        }

        private fun loadGuard(): SmsCommand.Guard = try {
            DataHub.prefs.getString(P_GUARD, null)?.let { s ->
                val o = JSONObject(s)
                val last = o.optJSONObject("last") ?: JSONObject()
                SmsCommand.Guard(last.keys().asSequence().associateWith { last.getLong(it) }, o.optString("day"), o.optInt("today"),
                    o.optJSONArray("bad")?.let { a -> (0 until a.length()).map { a.getLong(it) } } ?: emptyList(), o.optLong("lock"))
            } ?: SmsCommand.Guard()
        } catch (_: Exception) { SmsCommand.Guard() }

        private fun saveGuard(g: SmsCommand.Guard) {
            DataHub.prefs.edit().putString(P_GUARD, JSONObject().put("last", JSONObject(g.lastReply)).put("day", g.day).put("today", g.today)
                .put("bad", JSONArray(g.badPins)).put("lock", g.lockedUntil).toString()).apply()
        }
    }
}
