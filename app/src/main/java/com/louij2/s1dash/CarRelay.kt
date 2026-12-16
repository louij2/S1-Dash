package com.louij2.s1dash

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * The car's Wi-Fi repeater (#1472): what it's connected to, and its four commands, over its small control API
 * (/cgi-bin/car.cgi on the repeater). That API needs a token, kept on this unit only: it isn't a setting, so it
 * never reaches the page, a settings file or a log.
 *
 * The repeater's address on the Tbox hotspot changes, so it's found like OpenHaldex: the last address first, then
 * every address on this device's own small subnets. It gives itself away by how it refuses a request without a
 * token, so the token is only ever sent to something that answered like the repeater.
 */
object CarRelay {
    const val PATH = "/cgi-bin/car.cgi"
    val OPS = setOf("car", "auto", "restart", "reboot")
    private const val HOST = "relayHost"
    private const val TOKEN = "relayToken"
    private const val SWEEP_EVERY_MS = 30_000L

    class State(
        val auto: Boolean, val uplink: String?, val where: String, val signal: Int?,
        val internet: Boolean, val ap: String, val uptime: Long, val clients: Int,
    )

    @Volatile private var state: State? = null
    @Volatile private var readAt = 0L
    @Volatile private var error = ""
    @Volatile private var busy = false
    @Volatile private var sweptAt = 0L
    /** After a command: what was asked, until the repeater answers again and shows it, or it has had long enough. */
    @Volatile private var pending = ""
    @Volatile private var pendingAt = 0L

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("s1dash", Context.MODE_PRIVATE)
    private fun token(ctx: Context) = prefs(ctx).getString(TOKEN, "") ?: ""

    /** Blank forgets it. Anything that can't be a token (it goes in a header) is refused. */
    fun setToken(ctx: Context, raw: String): Boolean {
        val t = raw.trim()
        if (t.isNotEmpty() && !validToken(t)) return false
        prefs(ctx).edit().putString(TOKEN, t).apply()
        state = null; error = ""; sweptAt = 0L
        if (t.isNotEmpty()) refresh(ctx)
        return true
    }
    fun validToken(t: String) = Regex("[A-Za-z0-9._~+/=-]{32,128}").matches(t)

    fun parse(body: String): State? = try {
        val o = JSONObject(body)
        if (!o.optBoolean("ok") || o.optString("device") != "s1-repeater") null
        else State(
            auto = o.optString("mode") != "car",
            uplink = if (o.optBoolean("connected")) o.optString("uplink").ifEmpty { null } else null,
            where = o.optString("where", "none"),
            signal = if (o.has("signal") && o.optInt("signal") < 0) o.optInt("signal") else null,
            internet = o.optBoolean("internet"), ap = o.optString("ap"), uptime = o.optLong("uptime"),
            clients = o.optJSONArray("clients")?.length() ?: 0,
        )
    } catch (_: Exception) { null }

    /** The repeater's refusal without a token. A router's login page or another 401 isn't this. */
    fun looksLikeRelay(code: Int, body: String): Boolean =
        code == 401 && try { JSONObject(body).let { it.has("ok") && !it.optBoolean("ok") && it.optString("error") == "bad token" } } catch (_: Exception) { false }

    /** Whether [op] has visibly happened. A reboot shows as a smaller uptime than the time since it was asked for. */
    fun done(op: String, s: State, askedMsAgo: Long): Boolean = when (op) {
        "car" -> !s.auto && s.where == "car"
        "auto" -> s.auto && s.where != "none"
        "restart" -> askedMsAgo > 8_000 && s.where != "none"
        "reboot" -> s.uptime * 1000 < askedMsAgo
        else -> true
    }
    fun allowance(op: String): Long = if (op == "reboot") 150_000L else 45_000L

    fun refresh(ctx: Context) = run(ctx, null)
    fun op(ctx: Context, op: String) { if (op in OPS) run(ctx, op) }

    private fun run(ctx: Context, op: String?) {
        val app = ctx.applicationContext
        synchronized(this) { if (busy) return; busy = true }
        Thread({ try { work(app, op) } catch (e: Exception) { error = e.javaClass.simpleName } finally { busy = false } }, "car-relay").start()
    }

    private fun work(ctx: Context, op: String?) {
        val token = token(ctx)
        if (token.isEmpty()) { error = "no token"; return }
        var host = prefs(ctx).getString(HOST, "") ?: ""
        if (host.isEmpty() || !isRelay(ctx, host, 1500)) {
            host = ""
            val now = System.currentTimeMillis()
            if (op != null || now - sweptAt > SWEEP_EVERY_MS) { sweptAt = now; host = OhSweep.find { isRelay(ctx, it, 400) } ?: "" }
            if (host.isEmpty()) { state = null; error = "not found"; return }
            prefs(ctx).edit().putString(HOST, host).apply()
        }
        if (op != null) {
            val (code, body) = ask(ctx, host, token, op, 2000) ?: run { error = "no answer"; return }
            if (code != 200) { error = if (code == 401) "wrong token" else reason(body) ?: "refused ($code)"; return }
            error = ""; pending = op; pendingAt = System.currentTimeMillis()
            return   // it changes over a second later; the next reads show it
        }
        val (code, body) = ask(ctx, host, token, null, 2000) ?: run { error = "no answer"; return }
        if (code == 401) { state = null; error = "wrong token"; return }
        val s = parse(body) ?: run { error = "odd answer"; return }
        state = s; readAt = System.currentTimeMillis(); error = ""
        if (pending.isNotEmpty() && done(pending, s, readAt - pendingAt)) pending = ""
    }

    private fun reason(body: String): String? = try { JSONObject(body).optString("error").ifEmpty { null } } catch (_: Exception) { null }
    private fun isRelay(ctx: Context, host: String, connectMs: Int): Boolean =
        ask(ctx, host, null, null, connectMs)?.let { (code, body) -> looksLikeRelay(code, body) } ?: false

    private fun ask(ctx: Context, host: String, token: String?, op: String?, connectMs: Int): Pair<Int, String>? = try {
        val url = URL("http://$host$PATH")
        val c = (OhAddress.networkFor(ctx, host)?.openConnection(url) ?: url.openConnection()) as HttpURLConnection
        c.connectTimeout = connectMs; c.readTimeout = 5000   // it pings the internet before it answers
        c.instanceFollowRedirects = false; c.useCaches = false
        try {
            if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
            if (op != null) {
                c.requestMethod = "POST"; c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(JSONObject().put("op", op).toString().toByteArray()) }
            }
            val code = c.responseCode
            val s = if (code >= 400) c.errorStream else c.inputStream
            code to (s?.use { i -> val b = ByteArray(16384); var n = 0; while (n < b.size) { val r = i.read(b, n, b.size - n); if (r < 0) break; n += r }; String(b, 0, n) } ?: "")
        } finally { c.disconnect() }
    } catch (_: Exception) { null }

    fun json(ctx: Context): JSONObject {
        val now = System.currentTimeMillis()
        if (pending.isNotEmpty() && now - pendingAt > allowance(pending)) { error = "\"$pending\" didn't show within ${allowance(pending) / 1000} s"; pending = "" }
        val o = JSONObject().put("token", token(ctx).isNotEmpty()).put("busy", busy).put("error", error).put("pending", pending)
            .put("host", prefs(ctx).getString(HOST, "") ?: "")
        state?.let {
            o.put("auto", it.auto).put("uplink", it.uplink ?: JSONObject.NULL).put("where", it.where).put("signal", it.signal ?: JSONObject.NULL)
                .put("internet", it.internet).put("ap", it.ap).put("clients", it.clients).put("ageS", (now - readAt) / 1000)
        }
        return o
    }
}
