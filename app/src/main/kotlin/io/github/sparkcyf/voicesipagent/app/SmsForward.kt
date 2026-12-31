package io.github.sparkcyf.voicesipagent.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Forwards received texts to chat apps and web services, straight from the SIM phone, so they
 * arrive even when the main phone is off or away. Each destination is one JSON object:
 * {id, type, name, on, ...fields}. Types and their fields:
 *  telegram (token, chat), discord (url), slack (url), whatsapp via CallMeBot (phone, key),
 *  ntfy (server, topic, token?), gotify (server, token), pushbullet (token),
 *  matrix (server, room, token), webhook (url, secret?).
 * Filters: only senders containing [from], only texts containing [contains] (both optional,
 * comma separated). Failed sends are retried for a day.
 */
object SmsForward {
    val TYPES = listOf("telegram", "whatsapp", "discord", "slack", "ntfy", "gotify", "pushbullet", "matrix", "webhook")
    private val pool = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "sms-forward").apply { isDaemon = true } }
    private const val DAY = 24 * 3600_000L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("sms_forward", Context.MODE_PRIVATE)

    fun config(ctx: Context): JSONObject = runCatching { JSONObject(prefs(ctx).getString("config", null) ?: "{}") }.getOrDefault(JSONObject())
        .let { if (!it.has("targets")) it.put("targets", JSONArray()) else it }

    fun setConfig(ctx: Context, o: JSONObject) {
        val clean = JSONObject().put("on", o.optBoolean("on")).put("from", o.optString("from").take(300)).put("contains", o.optString("contains").take(300))
            .put("sim", o.optBoolean("sim", true)).put("calls", o.optBoolean("calls"))
        o.optJSONObject("commands")?.let { c ->
            clean.put("commands", JSONObject().put("on", c.optBoolean("on"))
                .put("pin", c.optString("pin").filter { it.isDigit() }.take(8))
                .put("numbers", c.optString("numbers").take(300)))
        }
        val t = JSONArray()
        val a = o.optJSONArray("targets") ?: JSONArray()
        for (i in 0 until minOf(a.length(), 12)) {
            val x = a.optJSONObject(i) ?: continue
            if (x.optString("type") !in TYPES) continue
            val y = JSONObject()
            x.keys().forEach { k -> if (k.length < 20) y.put(k, x.opt(k).let { v -> if (v is String) v.take(500) else v }) }
            if (!y.has("id")) y.put("id", java.util.UUID.randomUUID().toString().take(8))
            t.put(y)
        }
        clean.put("targets", t)
        prefs(ctx).edit().putString("config", clean.toString()).apply()
        syncLocked(ctx)
    }

    /** A copy readable before the first unlock after a restart (for [lockedAlert]). */
    fun syncLocked(ctx: Context) = runCatching {
        ctx.createDeviceProtectedStorageContext().getSharedPreferences("sms_forward_de", Context.MODE_PRIVATE)
            .edit().putString("config", config(ctx).apply { if (Privacy.on(ctx)) put("on", false) }.toString()).apply()
    }

    /** Sent from [LockedBootReceiver]: the phone restarted and waits for its PIN. [de] = device-protected context. */
    fun lockedAlert(de: Context) {
        val c = runCatching { JSONObject(de.getSharedPreferences("sms_forward_de", Context.MODE_PRIVATE).getString("config", null) ?: return) }.getOrNull() ?: return
        val a = c.optJSONArray("targets") ?: return
        if (!c.optBoolean("on") || a.length() == 0) return
        val text = de.getString(R.string.locked_alert)
        for (i in 0 until a.length()) runCatching { send(a.getJSONObject(i), text, "SimBridge", text) }
    }

    /** Called for every received text. */
    fun onSms(ctx: Context, from: String?, body: String, sim: Int?) {
        val c = config(ctx)
        if (!c.optBoolean("on") || Privacy.on(ctx)) return
        if (!matches(from.orEmpty(), c.optString("from")) || !matches(body, c.optString("contains"))) return
        val text = buildString {
            append("📩 ").append(from ?: "?")
            ContactNames.lookup(ctx, from)?.takeIf { it.isNotBlank() }?.let { append(" (").append(it).append(')') }
            if (c.optBoolean("sim", true) && sim != null) append(" · SIM ").append(sim)
            append('\n').append(body)
        }
        val targets = c.optJSONArray("targets") ?: return
        for (i in 0 until targets.length()) {
            val t = targets.optJSONObject(i) ?: continue
            if (!t.optBoolean("on", true)) continue
            queue(ctx, t.optString("id"), text, from.orEmpty(), body, System.currentTimeMillis())
        }
    }

    /** A call nobody answered on the main phone: forwarded when "calls" is on. */
    fun onMissedCall(ctx: Context, from: String?, sim: Int?) {
        val c = config(ctx)
        if (!c.optBoolean("on") || !c.optBoolean("calls") || Privacy.on(ctx)) return
        if (!matches(from.orEmpty(), c.optString("from"))) return
        val text = buildString {
            append("📞 Missed call from ").append(from?.takeIf { it.isNotBlank() } ?: "a hidden number")
            ContactNames.lookup(ctx, from)?.takeIf { it.isNotBlank() }?.let { append(" (").append(it).append(')') }
            if (c.optBoolean("sim", true) && sim != null) append(" · SIM ").append(sim)
        }
        val targets = c.optJSONArray("targets") ?: return
        for (i in 0 until targets.length()) {
            val t = targets.optJSONObject(i) ?: continue
            if (t.optBoolean("on", true)) queue(ctx, t.optString("id"), text, from.orEmpty(), text, System.currentTimeMillis())
        }
    }

    /** Sends a test message to one destination now and returns null or the error. */
    fun test(ctx: Context, t: JSONObject): String? = runCatching { send(t, "✅ SimBridge test: texts received on the SIM phone will arrive here.", "SimBridge", "test") }
        .exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }

    private fun matches(v: String, filter: String): Boolean {
        val words = filter.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        return words.isEmpty() || words.any { v.contains(it, ignoreCase = true) }
    }

    // ------------------------------------------------------------ retry queue (a file, so it survives restarts)

    private fun qFile(ctx: Context) = File(ctx.filesDir, "sms_forward_queue.json")

    @Synchronized private fun readQ(ctx: Context): JSONArray = runCatching { JSONArray(qFile(ctx).readText()) }.getOrDefault(JSONArray())
    @Synchronized private fun writeQ(ctx: Context, a: JSONArray) { runCatching { qFile(ctx).writeText(a.toString()) } }

    private fun queue(ctx: Context, target: String, text: String, from: String, body: String, at: Long) {
        synchronized(this) {
            val q = readQ(ctx)
            if (q.length() < 500) q.put(JSONObject().put("t", target).put("text", text).put("from", from).put("body", body).put("at", at).put("n", 0))
            writeQ(ctx, q)
        }
        pool.execute { flush(ctx.applicationContext) }
    }

    private fun flush(ctx: Context) {
        if (Privacy.on(ctx)) return
        val targets = config(ctx).optJSONArray("targets") ?: JSONArray()
        val byId = (0 until targets.length()).mapNotNull { targets.optJSONObject(it) }.associateBy { it.optString("id") }
        val q = synchronized(this) { readQ(ctx) }
        val keep = JSONArray()
        var failed = false
        for (i in 0 until q.length()) {
            val m = q.getJSONObject(i)
            val t = byId[m.optString("t")] ?: continue
            if (System.currentTimeMillis() - m.optLong("at") > DAY) { AppLog.w("forward: gave up on a text after a day"); continue }
            val err = runCatching { send(t, m.optString("text"), m.optString("from"), m.optString("body")) }.exceptionOrNull()
            if (err != null) {
                failed = true
                AppLog.w("forward to ${t.optString("type")} failed: ${err.message}")
                keep.put(m.put("n", m.optInt("n") + 1))
            }
        }
        synchronized(this) {
            // Texts queued while this ran are at the end of the file.
            val now = readQ(ctx)
            for (i in q.length() until now.length()) keep.put(now.get(i))
            writeQ(ctx, keep)
        }
        if (failed) pool.schedule({ flush(ctx) }, 2, TimeUnit.MINUTES)
        else if (q.length() > 0) AppLog.i("forwarded ${q.length()} text(s)")
    }

    /** Resends anything left from before a restart. */
    fun start(ctx: Context) {
        syncLocked(ctx)
        pool.schedule({ flush(ctx.applicationContext) }, 20, TimeUnit.SECONDS)
    }

    // ------------------------------------------------------------ the services

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun send(t: JSONObject, text: String, from: String, body: String) {
        fun f(k: String) = t.optString(k).trim()
        fun need(vararg k: String) = k.forEach { if (f(it).isEmpty()) throw Exception("missing $it") }
        fun base(k: String, def: String = "") = f(k).ifEmpty { def }.trimEnd('/').also {
            if (!it.startsWith("https://") && !it.startsWith("http://")) throw Exception("$k must start with https://")
        }
        when (t.optString("type")) {
            "telegram" -> { need("token", "chat")
                http("POST", "https://api.telegram.org/bot${f("token")}/sendMessage", JSONObject().put("chat_id", f("chat")).put("text", text).toString()) }
            "discord" -> { need("url"); http("POST", base("url"), JSONObject().put("content", text.take(1990)).toString()) }
            "slack" -> { need("url"); http("POST", base("url"), JSONObject().put("text", text).toString()) }
            "whatsapp" -> { need("phone", "key")
                http("GET", "https://api.callmebot.com/whatsapp.php?phone=${enc(f("phone"))}&text=${enc(text)}&apikey=${enc(f("key"))}") }
            "ntfy" -> { need("topic")
                val h = mutableMapOf("Title" to "SMS from $from".filter { it.code in 32..126 })
                if (f("token").isNotEmpty()) h["Authorization"] = "Bearer ${f("token")}"
                http("POST", base("server", "https://ntfy.sh") + "/" + enc(f("topic")), text, "text/plain; charset=utf-8", h) }
            "gotify" -> { need("server", "token")
                http("POST", base("server") + "/message", JSONObject().put("title", "SMS from $from").put("message", body).put("priority", 5).toString(),
                    headers = mapOf("X-Gotify-Key" to f("token"))) }
            "pushbullet" -> { need("token")
                http("POST", "https://api.pushbullet.com/v2/pushes", JSONObject().put("type", "note").put("title", "SMS from $from").put("body", body).toString(),
                    headers = mapOf("Access-Token" to f("token"))) }
            "matrix" -> { need("server", "room", "token")
                val txn = "sb" + System.nanoTime()
                http("PUT", base("server") + "/_matrix/client/v3/rooms/${enc(f("room"))}/send/m.room.message/$txn",
                    JSONObject().put("msgtype", "m.text").put("body", text).toString(), headers = mapOf("Authorization" to "Bearer ${f("token")}")) }
            "webhook" -> { need("url")
                val h = if (f("secret").isNotEmpty()) mapOf("Authorization" to "Bearer ${f("secret")}") else emptyMap()
                http("POST", base("url"), JSONObject().put("from", from).put("text", body).put("message", text).put("time", System.currentTimeMillis()).toString(), headers = h) }
            else -> throw Exception("unknown destination")
        }
    }

    private fun http(method: String, url: String, body: String? = null, type: String = "application/json; charset=utf-8", headers: Map<String, String> = emptyMap()) {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method; connectTimeout = 15_000; readTimeout = 20_000; instanceFollowRedirects = true
            setRequestProperty("User-Agent", "SimBridge")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            if (body != null) { doOutput = true; setRequestProperty("Content-Type", type) }
        }
        try {
            if (body != null) c.outputStream.use { it.write(body.toByteArray()) }
            val code = c.responseCode
            if (code !in 200..299) {
                val msg = runCatching { c.errorStream?.bufferedReader()?.readText()?.take(200) }.getOrNull().orEmpty()
                throw Exception("HTTP $code ${msg.replace(Regex("bot[0-9]+:[A-Za-z0-9_-]+"), "bot***")}".trim())
            }
            // CallMeBot answers 200 with an HTML error page when the key is wrong.
            if (url.contains("callmebot")) {
                val page = runCatching { c.inputStream.bufferedReader().readText() }.getOrDefault("")
                if (page.contains("apikey is invalid", true) || page.contains("not activated", true))
                    throw Exception("CallMeBot refused it: check the phone number and API key")
            }
        } finally { c.disconnect() }
    }
}
