package io.github.simbridge

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

/**
 * A Pi-hole v6 through its REST API: status, today's numbers, pause / resume, and allowing a
 * blocked domain. Session login with an app password; the session is reused until it expires.
 * Worker threads only.
 */
class PiHole(private val base: String, private val password: String) {
    data class Summary(val blocking: Boolean, val total: Long, val blocked: Long, val percent: Double, val timer: Int?)

    private var sid: String? = null
    private var sidUntil = 0L

    private fun login(): String {
        sid?.takeIf { System.currentTimeMillis() < sidUntil }?.let { return it }
        val j = call("POST", "/api/auth", JSONObject().put("password", password), auth = false)
        val s = j.optJSONObject("session") ?: error("no session")
        check(s.optBoolean("valid")) { s.optString("message").ifBlank { "wrong password" } }
        sidUntil = System.currentTimeMillis() + (s.optLong("validity", 300) - 30).coerceAtLeast(30) * 1000
        return s.getString("sid").also { sid = it }
    }

    private fun call(method: String, path: String, body: JSONObject? = null, auth: Boolean = true): JSONObject {
        val c = (URL(base + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method; connectTimeout = 5000; readTimeout = 8000
            setRequestProperty("Accept", "application/json")
            if (auth && password.isNotBlank()) setRequestProperty("X-FTL-SID", login())
            if (body != null) { doOutput = true; setRequestProperty("Content-Type", "application/json") }
        }
        body?.let { b -> c.outputStream.use { it.write(b.toString().toByteArray()) } }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
        if (code == 401 && auth) { sid = null; error("Pi-hole refused the password") }
        check(code in 200..299) { "Pi-hole: HTTP $code ${text.take(120)}" }
        return if (text.isBlank()) JSONObject() else JSONObject(text)
    }

    fun summary(): Summary {
        val b = call("GET", "/api/dns/blocking")
        val q = call("GET", "/api/stats/summary").optJSONObject("queries") ?: JSONObject()
        return Summary(b.optString("blocking") == "enabled", q.optLong("total"), q.optLong("blocked"),
            q.optDouble("percent_blocked", 0.0), b.optDouble("timer", Double.NaN).takeIf { !it.isNaN() }?.toInt())
    }

    /** Pauses blocking for [seconds] (Pi-hole resumes by itself), or resumes with null. */
    fun setBlocking(on: Boolean, seconds: Int? = null) {
        val body = JSONObject().put("blocking", on)
        if (!on && seconds != null) body.put("timer", seconds)
        call("POST", "/api/dns/blocking", body)
    }

    /** Recently blocked domains, newest first, without repeats. */
    fun recentBlocked(limit: Int = 6): List<String> {
        val qs = call("GET", "/api/queries?length=100").optJSONArray("queries") ?: return emptyList()
        val out = LinkedHashSet<String>()
        for (i in 0 until qs.length()) {
            val q = qs.getJSONObject(i)
            val st = q.optString("status")
            if (st.startsWith("GRAVITY") || st.startsWith("REGEX") || st.startsWith("DENYLIST") || st.startsWith("EXTERNAL_BLOCKED"))
                q.optString("domain").takeIf { it.isNotBlank() }?.let(out::add)
            if (out.size >= limit) break
        }
        return out.toList()
    }

    /** Lets [domain] through from now on (exact allow-list entry). */
    fun allow(domain: String) {
        call("POST", "/api/domains/allow/exact", JSONObject().put("domain", domain).put("comment", "Allowed from SimBridge"))
    }

    companion object {
        /**
         * Is this phone's DNS going through a Pi-hole right now? A known ad domain resolves to
         * 0.0.0.0 (or ::) when it is. Works for any blocker in null mode, wherever the phone is.
         */
        fun protects(): Boolean = runCatching {
            InetAddress.getAllByName("doubleclick.net").all { it.isAnyLocalAddress }
        }.getOrDefault(false)
    }
}
