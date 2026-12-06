package io.github.simbridge

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * The SIM phone's ad blocker (Pi-hole style API, docs/adblock-api.md) as typed calls for the
 * native dashboard. [base] is e.g. "http://10.26.24.234:8080"; [sid] is a session the SIM phone
 * handed over the SimBridge link, so no password is typed here. All calls are suspend + IO.
 */
class AdblockApi(val base: String, private val sid: String) {
    class HttpException(val code: Int, message: String) : Exception(message)

    data class Summary(
        val total: Long, val blocked: Long, val percent: Double, val uniqueDomains: Long, val forwarded: Long,
        val cached: Long, val types: Map<String, Long>, val activeClients: Int, val totalClients: Int,
        val gravityDomains: Long, val gravityUpdated: Long,
    )
    data class Slot(val time: Long, val total: Int, val blocked: Int, val cached: Int, val forwarded: Int)
    data class Top(val name: String, val count: Long)
    data class Upstream(val ip: String, val name: String, val count: Long, val avgMs: Double)
    data class Query(
        val id: Long, val time: Double, val type: String, val domain: String, val client: String,
        val status: String, val reply: String, val replyMs: Double,
    ) {
        val blocked get() = status in BLOCKED
    }
    data class AdList(
        val id: Long, val address: String, val comment: String, val enabled: Boolean, val domains: Long,
        val invalid: Long, val status: String, val updated: Long, val error: String?,
    )
    data class Suggested(val address: String, val comment: String, val size: String)
    data class Rule(val id: Long, val domain: String, val type: String, val kind: String, val comment: String, val enabled: Boolean, val added: Long)
    data class Client(
        val mac: String, val ip: String, val hostname: String, val name: String, val online: Boolean,
        val firstSeen: Long, val lastSeen: Long, val queries: Long,
    )
    data class Host(val ip: String, val domain: String)
    data class Cname(val domain: String, val target: String)
    data class Blocking(val enabled: Boolean, val timer: Int?)
    data class Gravity(val running: Boolean, val log: List<String>, val finished: Long)
    data class Settings(
        val upstreams: List<String>, val blockingMode: String, val blockedTtl: Int, val bogusPriv: Boolean,
        val domainNeeded: Boolean, val cnameDeepInspect: Boolean, val cacheSize: Int, val queryLogging: Boolean,
        val privacyLevel: Int, val retentionDays: Int,
    )
    data class Preset(val name: String, val servers: List<String>)
    data class SystemInfo(
        val state: String, val message: String, val hotspot: Boolean, val upstreamIface: String, val uptime: Long,
        val memoryMb: Long, val battery: Int, val charging: Boolean, val version: String,
        val rxBytes: Long, val txBytes: Long, val rxPackets: Long, val txPackets: Long,
    )
    data class Search(val domain: String, val blocked: Boolean, val reason: String?, val lists: List<String>, val rules: List<String>)

    // ---- transport ----
    private suspend fun call(method: String, path: String, body: JSONObject? = null): JSONObject = withContext(Dispatchers.IO) {
        val c = (URL(base + path).openConnection() as HttpURLConnection).apply {
            requestMethod = if (method == "PATCH") "POST" else method
            if (method == "PATCH") setRequestProperty("X-HTTP-Method-Override", "PATCH")
            connectTimeout = 4000; readTimeout = 15000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("X-FTL-SID", sid)
            if (body != null) { doOutput = true; setRequestProperty("Content-Type", "application/json") }
        }
        try {
            body?.let { b -> c.outputStream.use { it.write(b.toString().toByteArray()) } }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            if (code !in 200..299) {
                val msg = runCatching { JSONObject(text).getJSONObject("error").getString("message") }.getOrNull() ?: "HTTP $code"
                throw HttpException(code, msg)
            }
            if (text.isBlank()) JSONObject() else JSONObject(text)
        } finally { c.disconnect() }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    private fun JSONArray?.objs(): List<JSONObject> = this?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty()
    private fun JSONArray?.strs(): List<String> = this?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
    private fun JSONObject.str(k: String) = if (isNull(k)) "" else optString(k)

    // ---- status and statistics ----
    suspend fun blocking(): Blocking = call("GET", "/api/dns/blocking").let {
        Blocking(it.optString("blocking") != "disabled", if (it.isNull("timer")) null else it.optInt("timer"))
    }
    /** Pause for [seconds] (null = until resumed), or resume with on = true. */
    suspend fun setBlocking(on: Boolean, seconds: Int? = null): Blocking =
        call("POST", "/api/dns/blocking", JSONObject().put("blocking", on).put("timer", seconds ?: JSONObject.NULL)).let {
            Blocking(it.optString("blocking") != "disabled", if (it.isNull("timer")) null else it.optInt("timer"))
        }

    suspend fun summary(): Summary {
        val o = call("GET", "/api/stats/summary")
        val q = o.optJSONObject("queries") ?: JSONObject()
        val t = q.optJSONObject("types") ?: JSONObject()
        val c = o.optJSONObject("clients") ?: JSONObject()
        val g = o.optJSONObject("gravity") ?: JSONObject()
        return Summary(q.optLong("total"), q.optLong("blocked"), q.optDouble("percent_blocked", 0.0), q.optLong("unique_domains"),
            q.optLong("forwarded"), q.optLong("cached"), t.keys().asSequence().associateWith { t.optLong(it) },
            c.optInt("active"), c.optInt("total"), g.optLong("domains_being_blocked"), g.optLong("last_update"))
    }

    /** 144 ten-minute slots, oldest first. */
    suspend fun history(): List<Slot> = call("GET", "/api/history").optJSONArray("history").objs().map {
        Slot(it.optLong("timestamp"), it.optInt("total"), it.optInt("blocked"), it.optInt("cached"), it.optInt("forwarded"))
    }

    suspend fun topDomains(blocked: Boolean, count: Int = 10): List<Top> =
        call("GET", "/api/stats/top_domains?blocked=$blocked&count=$count").optJSONArray("domains").objs().map { Top(it.optString("domain"), it.optLong("count")) }

    suspend fun topClients(count: Int = 10): List<Top> = call("GET", "/api/stats/top_clients?count=$count").optJSONArray("clients").objs()
        .map { Top(it.optString("name").ifBlank { it.optString("ip") }, it.optLong("count")) }

    suspend fun upstreams(): List<Upstream> = call("GET", "/api/stats/upstreams").optJSONArray("upstreams").objs().map {
        Upstream(it.optString("ip"), it.optString("name"), it.optLong("count"), (it.optJSONObject("statistics")?.optDouble("response", 0.0) ?: 0.0) * 1000)
    }

    // ---- query log ----
    /** Newest first. [status] one of [STATUSES] or null; [type] "A", "AAAA", ... or null. */
    suspend fun queries(length: Int = 200, domain: String? = null, client: String? = null, status: String? = null, type: String? = null): List<Query> {
        val q = buildString {
            append("/api/queries?length=").append(length)
            domain?.takeIf { it.isNotBlank() }?.let { append("&domain=").append(enc(it)) }
            client?.takeIf { it.isNotBlank() }?.let { append("&client=").append(enc(it)) }
            status?.let { append("&status=").append(it) }
            type?.let { append("&type=").append(it) }
        }
        return call("GET", q).optJSONArray("queries").objs().map {
            val r = it.optJSONObject("reply") ?: JSONObject()
            Query(it.optLong("id"), it.optDouble("time"), it.optString("type"), it.optString("domain"),
                it.optJSONObject("client")?.optString("ip").orEmpty(), it.optString("status"), r.optString("type"), r.optDouble("time", 0.0))
        }
    }

    suspend fun flushLogs() { call("POST", "/api/logs/flush") }

    // ---- lists ----
    suspend fun lists(): List<AdList> = call("GET", "/api/lists").optJSONArray("lists").objs().map(::list)
    private fun list(o: JSONObject) = AdList(o.optLong("id"), o.optString("address"), o.str("comment"), o.optBoolean("enabled", true),
        o.optLong("number"), o.optLong("invalid"), o.optString("status"), o.optLong("date_updated"), o.str("error").ifBlank { null })
    suspend fun addList(address: String, comment: String = "") {
        call("POST", "/api/lists", JSONObject().put("address", address.trim()).put("comment", comment))
    }
    suspend fun setList(id: Long, enabled: Boolean? = null, comment: String? = null) {
        val b = JSONObject(); enabled?.let { b.put("enabled", it) }; comment?.let { b.put("comment", it) }
        call("PUT", "/api/lists/$id", b)
    }
    suspend fun deleteList(id: Long) { call("DELETE", "/api/lists/$id") }
    suspend fun suggestedLists(): List<Suggested> = call("GET", "/api/lists/suggested").optJSONArray("lists").objs()
        .map { Suggested(it.optString("address"), it.optString("comment"), it.optString("size")) }
    /** Downloads all enabled lists again; poll [gravity] for progress. */
    suspend fun updateGravity(): Gravity = gravity(call("POST", "/api/action/gravity"))
    suspend fun gravity(): Gravity = gravity(call("GET", "/api/action/gravity"))
    private fun gravity(o: JSONObject) = Gravity(o.optBoolean("running"), o.optJSONArray("log").strs(), o.optLong("finished"))

    // ---- domain rules ----
    suspend fun rules(): List<Rule> = call("GET", "/api/domains").optJSONArray("domains").objs().map {
        Rule(it.optLong("id"), it.optString("domain"), it.optString("type"), it.optString("kind"), it.str("comment"), it.optBoolean("enabled", true), it.optLong("date_added"))
    }
    /** type "allow" | "deny", kind "exact" | "regex". Throws HttpException with a readable message for a bad entry. */
    suspend fun addRule(domain: String, type: String, kind: String, comment: String = "") {
        call("POST", "/api/domains/$type/$kind", JSONObject().put("domain", domain).put("comment", comment))
    }
    suspend fun setRule(r: Rule, enabled: Boolean? = null, comment: String? = null) {
        val b = JSONObject(); enabled?.let { b.put("enabled", it) }; comment?.let { b.put("comment", it) }
        call("PUT", "/api/domains/${r.type}/${r.kind}/${enc(r.domain)}", b)
    }
    suspend fun deleteRule(r: Rule) { call("DELETE", "/api/domains/${r.type}/${r.kind}/${enc(r.domain)}") }
    suspend fun allow(domain: String) = addRule(domain, "allow", "exact", "Allowed from the query log")
    suspend fun deny(domain: String) = addRule(domain, "deny", "exact", "Blocked from the query log")

    suspend fun search(domain: String): Search {
        val s = call("GET", "/api/search/${enc(domain.trim().lowercase())}").getJSONObject("search")
        return Search(s.optString("domain"), s.optBoolean("blocked"), s.str("reason").ifBlank { null },
            s.optJSONArray("gravity").objs().map { it.optString("address") },
            s.optJSONArray("domains").objs().map { "${it.optString("type")}/${it.optString("kind")}: ${it.optString("domain")}" })
    }

    // ---- clients ----
    suspend fun clients(): List<Client> = call("GET", "/api/clients").optJSONArray("clients").objs().map {
        Client(it.optString("mac"), it.optString("ip"), it.optString("hostname"), it.optString("name"), it.optBoolean("online"),
            it.optLong("first_seen"), it.optLong("last_seen"), it.optLong("queries"))
    }
    suspend fun nameClient(mac: String, name: String) { call("PUT", "/api/clients/${enc(mac)}", JSONObject().put("name", name)) }

    // ---- local DNS ----
    suspend fun hosts(): List<Host> = call("GET", "/api/config/dns/hosts").optJSONArray("hosts").objs().map { Host(it.optString("ip"), it.optString("domain")) }
    suspend fun addHost(ip: String, domain: String) { call("POST", "/api/config/dns/hosts", JSONObject().put("ip", ip).put("domain", domain)) }
    suspend fun deleteHost(h: Host) { call("DELETE", "/api/config/dns/hosts", JSONObject().put("ip", h.ip).put("domain", h.domain)) }
    suspend fun cnames(): List<Cname> = call("GET", "/api/config/dns/cnameRecords").optJSONArray("cnameRecords").objs().map { Cname(it.optString("domain"), it.optString("target")) }
    suspend fun addCname(domain: String, target: String) { call("POST", "/api/config/dns/cnameRecords", JSONObject().put("domain", domain).put("target", target)) }
    suspend fun deleteCname(c: Cname) { call("DELETE", "/api/config/dns/cnameRecords", JSONObject().put("domain", c.domain).put("target", c.target)) }

    // ---- settings ----
    suspend fun settings(): Settings = call("GET", "/api/config").getJSONObject("config").getJSONObject("dns").let { d ->
        Settings(d.optJSONArray("upstreams").strs(), d.optString("blockingMode", "NULL"), d.optInt("blockedTtl", 2), d.optBoolean("bogusPriv", true),
            d.optBoolean("domainNeeded", true), d.optBoolean("cnameDeepInspect", true), d.optInt("cacheSize", 10000),
            d.optBoolean("queryLogging", true), d.optInt("privacyLevel"), d.optInt("retentionDays", 7))
    }
    suspend fun saveSettings(s: Settings) {
        val d = JSONObject().put("upstreams", JSONArray(s.upstreams)).put("blockingMode", s.blockingMode).put("blockedTtl", s.blockedTtl)
            .put("bogusPriv", s.bogusPriv).put("domainNeeded", s.domainNeeded).put("cnameDeepInspect", s.cnameDeepInspect)
            .put("cacheSize", s.cacheSize).put("queryLogging", s.queryLogging).put("privacyLevel", s.privacyLevel).put("retentionDays", s.retentionDays)
        call("PATCH", "/api/config", JSONObject().put("config", JSONObject().put("dns", d)))
    }
    suspend fun setPassword(pw: String) {
        call("PATCH", "/api/config", JSONObject().put("config", JSONObject().put("webserver", JSONObject().put("password", pw))))
    }
    suspend fun upstreamPresets(): List<Preset> = call("GET", "/api/config/upstreams/presets").optJSONArray("presets").objs()
        .map { Preset(it.optString("name"), it.optJSONArray("servers").strs()) }

    // ---- system, backup ----
    suspend fun system(): SystemInfo = call("GET", "/api/info/system").getJSONObject("system").let { s ->
        val b = s.optJSONObject("battery") ?: JSONObject(); val t = s.optJSONObject("tunnel") ?: JSONObject()
        SystemInfo(s.optString("state"), s.str("message"), s.optBoolean("hotspot"), s.str("upstream_iface"), s.optLong("uptime"),
            s.optLong("memory_mb"), b.optInt("level", -1), b.optBoolean("charging"), s.optString("version"),
            t.optLong("rx_bytes"), t.optLong("tx_bytes"), t.optLong("rx_packets"), t.optLong("tx_packets"))
    }
    /** Settings, lists, rules, local DNS and client names as JSON text (no password). */
    suspend fun backup(): String = call("GET", "/api/teleporter").toString(2)
    suspend fun restore(json: String) { call("POST", "/api/teleporter", JSONObject(json)) }

    companion object {
        val BLOCKED = setOf("GRAVITY", "GRAVITY_CNAME", "DENYLIST", "REGEX")
        val STATUSES = listOf("GRAVITY", "GRAVITY_CNAME", "DENYLIST", "REGEX", "FORWARDED", "CACHE", "ALLOWLIST", "LOCAL", "SPECIAL", "FAILED")
        val MODES = listOf("NULL", "NXDOMAIN", "NODATA", "IP_NODATA_AAAA")
    }
}
