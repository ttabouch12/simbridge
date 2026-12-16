package io.github.sparkcyf.voicesipagent.app.router

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import io.github.sparkcyf.voicesipagent.app.AppLog
import io.github.sparkcyf.voicesipagent.gateway.adblock.DomainRule
import io.github.sparkcyf.voicesipagent.gateway.adblock.Gravity
import io.github.sparkcyf.voicesipagent.gateway.adblock.Rules
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * The ad blocker's dashboard and API on port 8080 (Pi-hole v6 style, see docs/adblock-api.md).
 * Static pages come from assets/adblock; every /api call except login needs a session.
 */
object AdminServer {
    private val lan = io.github.sparkcyf.voicesipagent.sip.LanSourceFilter(io.github.sparkcyf.voicesipagent.sip.LanSourceFilter::notMobile)
    const val PORT = 8080
    private const val SESSION_SECONDS = 1800
    private lateinit var app: Context
    private var server: ServerSocket? = null
    private val pool = Executors.newFixedThreadPool(6) { r -> Thread(r, "admin-http").apply { isDaemon = true } }
    private val sessions = ConcurrentHashMap<String, Long>()
    private val rnd = SecureRandom()
    private val failed = ConcurrentHashMap<String, Pair<Int, Long>>()
    @Volatile private var globalMinute = 0L
    @Volatile private var globalFails = 0

    @Synchronized fun start(ctx: Context) {
        if (server != null) return
        app = ctx.applicationContext
        val ss = runCatching { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(PORT), 32) } }
            .onFailure { AppLog.w("admin: ${it.message}") }.getOrNull() ?: return
        server = ss
        Thread({
            while (!ss.isClosed) {
                val s = runCatching { ss.accept() }.getOrNull() ?: break
                // Home Wi-Fi, hotspot, Wi-Fi Direct and VPN only: never mobile data or a public address.
                if (!lan(s.inetAddress)) { runCatching { s.close() }; continue }
                pool.execute { runCatching { serve(s) }; runCatching { s.close() } }
            }
        }, "admin-accept").apply { isDaemon = true }.start()
    }

    @Synchronized fun stop() {
        runCatching { server?.close() }
        server = null
        sessions.clear()
    }

    /** A session for the main phone, so its "Open dashboard" button logs straight in. */
    fun newSession(): String = ByteArray(18).also { val now = System.currentTimeMillis(); sessions.entries.removeIf { e -> e.value < now } }.also(rnd::nextBytes).joinToString("") { "%02x".format(it) }
        .also { sessions[it] = System.currentTimeMillis() + SESSION_SECONDS * 1000L }

    private class Req(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val body: ByteArray, val remote: String) {
        fun json(): JSONObject = if (body.isEmpty()) JSONObject() else JSONObject(String(body))
    }
    private class Resp(val code: Int, val type: String, val body: ByteArray, val extra: Map<String, String> = emptyMap())
    private class HttpError(val code: Int, msg: String) : Exception(msg)

    private fun serve(s: Socket) {
        // Only devices on the hotspot or the local Wi-Fi: never from the mobile network.
        // (Mobile carriers also use 10.x addresses, so check the interface, not the address.)
        val local = s.localAddress
        val ifName = runCatching { java.net.NetworkInterface.getByInetAddress(local)?.name }.getOrNull().orEmpty()
        if (!local.isLoopbackAddress && !(ifName.startsWith("wlan") || ifName.startsWith("swlan") || ifName.startsWith("ap") || ifName.startsWith("softap"))) return
        s.soTimeout = 10_000
        val inp = BufferedInputStream(s.getInputStream())
        val head = readHead(inp) ?: return
        val lines = head.split("\r\n")
        val (method, target) = lines[0].split(' ').let { if (it.size < 2) return else it[0] to it[1] }
        val headers = lines.drop(1).mapNotNull { l -> l.indexOf(':').takeIf { it > 0 }?.let { l.substring(0, it).trim().lowercase() to l.substring(it + 1).trim() } }.toMap()
        val len = headers["content-length"]?.toIntOrNull() ?: 0
        // Small bodies only, except a backup being restored.
        if (len > (if (target.startsWith("/api/teleporter")) 4_000_000 else 65_536) || len < 0) return
        val body = ByteArray(len); var got = 0
        while (got < len) { val n = inp.read(body, got, len - got); if (n < 0) break; got += n }
        val path = URLDecoder.decode(target.substringBefore('?'), "UTF-8")
        val query = target.substringAfter('?', "").split('&').filter { it.contains('=') }
            .associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        val req = Req(method, path, query, headers, body, s.inetAddress.hostAddress.orEmpty())
        val resp = try { route(req) } catch (e: HttpError) { err(e.code, e.message ?: "") } catch (e: Exception) {
            AppLog.w("admin: ${req.path}: ${e.message}"); err(400, e.message ?: "bad request")
        }
        write(s.getOutputStream(), resp)
    }

    private fun readHead(inp: BufferedInputStream): String? {
        val b = ByteArrayOutputStream()
        var last4 = 0
        while (b.size() < 16_384) {
            val c = inp.read(); if (c < 0) return null
            b.write(c); last4 = (last4 shl 8) or c
            if (last4 == 0x0D0A0D0A) return b.toString("ISO-8859-1").trimEnd()
        }
        return null
    }

    private fun write(out: OutputStream, r: Resp) {
        val reason = mapOf(200 to "OK", 201 to "Created", 204 to "No Content", 302 to "Found", 400 to "Bad Request", 401 to "Unauthorized",
            404 to "Not Found", 429 to "Too Many Requests", 500 to "Internal Server Error")[r.code] ?: "OK"
        val sb = StringBuilder("HTTP/1.1 ${r.code} $reason\r\nContent-Type: ${r.type}\r\nContent-Length: ${r.body.size}\r\n")
        sb.append("Cache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nConnection: close\r\n")
        r.extra.forEach { (k, v) -> sb.append(k).append(": ").append(v).append("\r\n") }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray()); out.write(r.body); out.flush()
    }

    private fun json(o: Any, code: Int = 200) = Resp(code, "application/json", o.toString().toByteArray())
    private fun err(code: Int, msg: String) = json(JSONObject().put("error", JSONObject().put("key", if (code == 401) "unauthorized" else "bad_request").put("message", msg)), code)

    private fun route(r: Req): Resp {
        if (r.path == "/" || r.path == "/admin") return Resp(302, "text/plain", ByteArray(0), mapOf("Location" to "/admin/"))
        if (r.path.startsWith("/admin/")) return asset(r.path.removePrefix("/admin/").ifEmpty { "index.html" })
        if (!r.path.startsWith("/api/")) throw HttpError(404, "not found")
        if (r.path == "/api/auth") return auth(r)
        val sid = r.headers["x-ftl-sid"] ?: r.query["sid"] ?: r.headers["cookie"]?.split(';')?.map { it.trim() }
            ?.firstOrNull { it.startsWith("sid=") }?.removePrefix("sid=")
        val until = sid?.let { sessions[it] }
        if (until == null || until < System.currentTimeMillis()) { sid?.let { sessions.remove(it) }; throw HttpError(401, "Unauthorized") }
        sessions[sid] = System.currentTimeMillis() + SESSION_SECONDS * 1000L
        return api(r)
    }

    private fun asset(name: String): Resp {
        if (name.contains("..")) throw HttpError(404, "not found")
        val bytes = runCatching { app.assets.open("adblock/$name").use { it.readBytes() } }.getOrNull() ?: throw HttpError(404, "not found")
        val type = when (name.substringAfterLast('.')) {
            "html" -> "text/html; charset=utf-8"; "js" -> "application/javascript; charset=utf-8"; "css" -> "text/css; charset=utf-8"
            "svg" -> "image/svg+xml"; "png" -> "image/png"; else -> "application/octet-stream"
        }
        return Resp(200, type, bytes, mapOf("Content-Security-Policy" to "default-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:"))
    }

    private fun auth(r: Req): Resp {
        if (r.method == "DELETE") { r.headers["x-ftl-sid"]?.let { sessions.remove(it) }; return json(JSONObject(), 200) }
        if (r.method == "GET") {
            val sid = r.headers["x-ftl-sid"] ?: r.query["sid"]
            val ok = sid != null && (sessions[sid] ?: 0) > System.currentTimeMillis()
            return json(JSONObject().put("session", JSONObject().put("valid", ok).put("validity", if (ok) SESSION_SECONDS else 0)))
        }
        // Slow down guessing: 5 tries a minute per address.
        val (n, since) = failed[r.remote] ?: (0 to System.currentTimeMillis())
        if (n >= 5 && System.currentTimeMillis() - since < 60_000) throw HttpError(429, "too many attempts, wait a minute")
        // Overall limit too, so changing address does not help: 20 wrong passwords a minute in total.
        val minute = System.currentTimeMillis() / 60_000
        if (globalMinute != minute) { globalMinute = minute; globalFails = 0 }
        if (globalFails >= 20) throw HttpError(429, "too many attempts, wait a minute")
        if (failed.size > 1000) failed.clear()
        val pw = r.json().optString("password")
        if (!AdblockRouter.store.checkPassword(pw)) {
            globalFails++
            failed[r.remote] = (if (System.currentTimeMillis() - since > 60_000) 1 else n + 1) to (if (System.currentTimeMillis() - since > 60_000) System.currentTimeMillis() else since)
            return json(JSONObject().put("session", JSONObject().put("valid", false).put("sid", JSONObject.NULL).put("validity", 0)
                .put("message", "password incorrect")), 401)
        }
        failed.remove(r.remote)
        val sid = newSession()
        val sess = JSONObject().put("valid", true).put("sid", sid).put("validity", SESSION_SECONDS).put("message", JSONObject.NULL)
        return Resp(200, "application/json", JSONObject().put("session", sess).toString().toByteArray(),
            mapOf("Set-Cookie" to "sid=$sid; Path=/; HttpOnly; SameSite=Strict"))
    }

    private val e get() = AdblockRouter.engine
    private val st get() = AdblockRouter.store

    private fun api(r: Req): Resp {
        val p = r.path.removePrefix("/api").trimEnd('/')
        val seg = p.split('/').filter { it.isNotEmpty() }
        return when {
            p == "/dns/blocking" -> {
                if (r.method == "POST") {
                    val b = r.json()
                    e.setBlocking(b.optBoolean("blocking", true), if (b.isNull("timer")) null else b.optInt("timer"))
                }
                json(blocking())
            }
            p == "/stats/summary" -> json(summary())
            p == "/history" -> json(JSONObject().put("history", JSONArray(e.stats.history().map {
                JSONObject().put("timestamp", it.start / 1000).put("total", it.total).put("cached", it.cached).put("blocked", it.blocked).put("forwarded", it.forwarded) })))
            p == "/stats/top_domains" -> {
                val blocked = r.query["blocked"] == "true"
                val s = e.stats.summary()
                json(JSONObject().put("domains", JSONArray(e.stats.top(blocked, r.query["count"]?.toIntOrNull() ?: 10).map {
                    JSONObject().put("domain", it.first).put("count", it.second) })).put("total_queries", s.total).put("blocked_queries", s.blocked))
            }
            p == "/stats/top_clients" -> json(JSONObject().put("clients", JSONArray(e.stats.topClients(r.query["count"]?.toIntOrNull() ?: 10).map {
                JSONObject().put("ip", it.first).put("name", if (it.first == "hotspot") "Hotspot (via Android's DNS relay)" else "").put("count", it.second) })))
            p == "/stats/upstreams" -> {
                val s = e.stats.summary()
                json(JSONObject().put("upstreams", JSONArray(e.stats.upstreams().map { (ip, n, ms) ->
                    JSONObject().put("ip", ip).put("name", upstreamName(ip)).put("port", 53).put("count", n)
                        .put("statistics", JSONObject().put("response", ms / 1000.0)) })).put("forwarded_queries", s.forwarded).put("total_queries", s.total))
            }
            p == "/stats/query_types" -> json(JSONObject().put("types", JSONObject(e.stats.summary().types as Map<*, *>)))
            p == "/queries" -> {
                val q = r.query
                val pg = st.queries(q["length"]?.toIntOrNull() ?: 100, q["start"]?.toIntOrNull() ?: 0, q["from"]?.toDoubleOrNull(),
                    q["until"]?.toDoubleOrNull(), q["domain"], q["client"], q["status"], q["type"])
                json(JSONObject().put("queries", pg.rows).put("recordsTotal", pg.total).put("recordsFiltered", pg.filtered))
            }
            p == "/logs/flush" -> { st.clearLog(); e.stats.clear(); json(JSONObject().put("flushed", true)) }
            p == "/lists/suggested" -> json(JSONObject().put("lists", JSONArray(AdblockStore.SUGGESTED.map { (a, c, s) ->
                JSONObject().put("address", a).put("comment", c).put("size", s) })))
            seg.firstOrNull() == "lists" -> lists(r, seg.getOrNull(1)?.toLongOrNull())
            p == "/action/gravity" -> {
                if (r.method == "POST") AdblockRouter.updateGravity()
                json(JSONObject().put("running", AdblockRouter.gravityRunning).put("log", JSONArray(AdblockRouter.gravityLog.toList()))
                    .put("finished", AdblockRouter.gravityFinished))
            }
            seg.firstOrNull() == "domains" -> domains(r, seg)
            seg.firstOrNull() == "search" && seg.size >= 2 -> json(search(seg[1].lowercase()))
            seg.firstOrNull() == "clients" -> clients(r, seg.getOrNull(1))
            p == "/config/dns/hosts" -> pairs(r, "hosts", "ip", "domain", st::hosts, st::putHosts)
            p == "/config/dns/cnameRecords" -> pairs(r, "cnameRecords", "domain", "target", st::cnames, st::putCnames)
            p == "/config/upstreams/presets" -> json(JSONObject().put("presets", JSONArray(PRESETS.map { (n, s) -> JSONObject().put("name", n).put("servers", JSONArray(s)) })))
            p == "/config" -> config(r)
            p == "/info/system" -> json(system())
            p == "/teleporter" -> if (r.method == "POST") {
                st.import(r.json()); AdblockRouter.applyConfig(); AdblockRouter.updateGravity(); json(JSONObject().put("imported", true))
            } else Resp(200, "application/json", st.export().toString(2).toByteArray(),
                mapOf("Content-Disposition" to "attachment; filename=simbridge-adblock-backup.json"))
            else -> throw HttpError(404, "not found")
        }
    }

    fun blocking(): JSONObject = JSONObject().put("blocking", if (e.blockingActive()) "enabled" else "disabled")
        .put("timer", e.blockingTimer() ?: JSONObject.NULL)

    fun summary(): JSONObject {
        val s = e.stats.summary()
        val pct = if (s.total == 0) 0.0 else s.blocked * 100.0 / s.total
        return JSONObject().put("queries", JSONObject().put("total", s.total).put("blocked", s.blocked)
            .put("percent_blocked", Math.round(pct * 10) / 10.0).put("unique_domains", s.unique).put("forwarded", s.forwarded)
            .put("cached", s.cached).put("types", JSONObject(s.types as Map<*, *>)))
            .put("clients", JSONObject().put("active", s.activeClients).put("total", s.totalClients))
            .put("gravity", JSONObject().put("domains_being_blocked", e.gravity.size).put("last_update", st.gravityUpdated / 1000))
    }

    private fun lists(r: Req, id: Long?): Resp {
        when (r.method) {
            "POST" -> {
                val b = r.json()
                val addr = b.optString("address").trim()
                require(addr.startsWith("https://") || addr.startsWith("http://")) { "the address must start with https://" }
                require(st.lists().none { it.address == addr }) { "this list is already added" }
                val l = AdList(st.nextId(), addr, b.optString("comment"), b.optBoolean("enabled", true))
                st.editLists { it + l }
                return json(JSONObject().put("lists", JSONArray().put(l.json())), 201)
            }
            "PUT", "PATCH" -> {
                val b = r.json()
                st.updateList(id ?: throw HttpError(404, "no list")) { l ->
                    l.copy(enabled = if (b.has("enabled")) b.getBoolean("enabled") else l.enabled, comment = if (b.has("comment")) b.getString("comment") else l.comment)
                }
                if (b.has("enabled")) AdblockRouter.updateGravity()
                return json(JSONObject().put("lists", JSONArray(st.lists().filter { it.id == id }.map { it.json() })))
            }
            "DELETE" -> {
                st.editLists { all -> all.filter { it.id != id } }; id?.let { st.listFile(it).delete() }
                AdblockRouter.updateGravity()
                return json(JSONObject().put("deleted", true))
            }
        }
        return json(JSONObject().put("lists", JSONArray(st.lists().map { it.json() })))
    }

    private fun domains(r: Req, seg: List<String>): Resp {
        val type = seg.getOrNull(1); val kind = seg.getOrNull(2); val target = seg.getOrNull(3)
        val all = st.rules()
        when (r.method) {
            "POST" -> {
                require(type in setOf("allow", "deny") && kind in setOf("exact", "regex")) { "use /api/domains/allow|deny/exact|regex" }
                val b = r.json()
                val d = b.optString("domain").trim().let { if (kind == "exact") it.lowercase().trimEnd('.') else it }
                if (kind == "exact") require(Gravity.isValidDomain(d)) { "not a valid domain" } else Rules.compile(d)
                require(all.none { it.domain == d && it.type == type && it.kind == kind }) { "already in the list" }
                val rule = DomainRule(st.nextId(), d, type!!, kind!!, b.optString("comment"), b.optBoolean("enabled", true))
                st.editRules { it + rule }; AdblockRouter.applyConfig()
                return json(JSONObject().put("domains", JSONArray().put(st.ruleJson(rule))), 201)
            }
            "PUT", "PATCH" -> {
                val b = r.json()
                st.editRules { cur -> cur.map { x -> if (x.domain == target && x.type == type && x.kind == kind)
                    x.copy(enabled = if (b.has("enabled")) b.getBoolean("enabled") else x.enabled, comment = if (b.has("comment")) b.getString("comment") else x.comment) else x } }
                AdblockRouter.applyConfig()
                return json(JSONObject().put("domains", JSONArray(st.rules().filter { it.domain == target && it.type == type }.map { st.ruleJson(it) })))
            }
            "DELETE" -> {
                st.editRules { cur -> cur.filterNot { it.domain == target && it.type == type && it.kind == kind } }; AdblockRouter.applyConfig()
                return json(JSONObject().put("deleted", true))
            }
        }
        return json(JSONObject().put("domains", JSONArray(all.filter { (type == null || it.type == type) && (kind == null || it.kind == kind) }.map { st.ruleJson(it) })))
    }

    private fun search(domain: String): JSONObject {
        val lists = JSONArray()
        for (l in st.lists()) {
            val f = st.listFile(l.id)
            if (!f.isFile) continue
            val hit = f.bufferedReader().useLines { lines -> lines.any { line ->
                Gravity.parseLine(line)?.let { (d, wild) -> d == domain || (wild && domain.endsWith(".$d")) } == true } }
            if (hit) lists.put(JSONObject().put("list_id", l.id).put("address", l.address).put("enabled", l.enabled))
        }
        val rules = JSONArray(e.rules.matching(domain).map { (k, d) -> JSONObject().put("type", k.substringBefore('/')).put("kind", k.substringAfter('/')).put("domain", d) })
        val reason = when {
            e.rules.allowed(domain, 1) -> "ALLOWLIST"
            e.rules.deniedExact(domain) -> "DENYLIST"
            e.rules.deniedRegex(domain, 1) != null -> "REGEX"
            e.gravity.matches(domain) -> "GRAVITY"
            else -> null
        }
        return JSONObject().put("search", JSONObject().put("domain", domain).put("gravity", lists).put("domains", rules)
            .put("blocked", reason != null && reason != "ALLOWLIST").put("reason", reason ?: JSONObject.NULL))
    }

    private fun clients(r: Req, mac: String?): Resp {
        if ((r.method == "PUT" || r.method == "PATCH") && mac != null) st.nameClient(mac, r.json().optString("name").take(60))
        val now = System.currentTimeMillis() / 1000
        val live = AdblockRouter.hotspotClients()
        live.forEach { (m, ip, host) -> st.touchClient(m, ip, host, now) }
        st.save()
        val counts = e.stats.topClients(500).toMap()
        val all = st.clients()
        val out = JSONArray()
        for (m in all.keys()) {
            val c = all.getJSONObject(m)
            out.put(JSONObject().put("mac", m).put("ip", c.optString("ip")).put("hostname", c.optString("hostname"))
                .put("name", c.optString("name")).put("online", live.any { it.first == m })
                .put("first_seen", c.optLong("first_seen")).put("last_seen", c.optLong("last_seen"))
                .put("queries", counts["hotspot (${c.optString("ip")})"] ?: 0))
        }
        return json(JSONObject().put("clients", out))
    }

    private fun pairs(r: Req, key: String, a: String, b: String, get: () -> List<Pair<String, String>>, put: (List<Pair<String, String>>) -> Unit): Resp {
        if (r.method == "POST" || r.method == "DELETE") {
            val o = r.json()
            val pair = o.getString(a).trim().lowercase() to o.getString(b).trim().lowercase()
            if (r.method == "POST") {
                if (a == "ip") require(runCatching { java.net.InetAddress.getByName(pair.first) }.isSuccess && pair.first.any { it == '.' || it == ':' }) { "not an IP address" }
                require(Gravity.isValidDomain(pair.second) || a == "ip" && pair.second.isNotEmpty()) { "not a valid domain" }
                put(get().filterNot { it == pair } + pair)
            } else put(get().filterNot { it == pair })
            AdblockRouter.applyConfig()
        }
        return json(JSONObject().put(key, JSONArray(get().map { JSONObject().put(a, it.first).put(b, it.second) })))
    }

    private fun config(r: Req): Resp {
        if (r.method == "PATCH" || r.method == "POST" || r.method == "PUT") {
            val c = r.json().optJSONObject("config") ?: JSONObject()
            c.optJSONObject("dns")?.let { d ->
                val cur = st.settings
                val ups = d.optJSONArray("upstreams")?.let { a -> (0 until a.length()).map { a.getString(it).trim() }.filter { it.isNotEmpty() } }
                ups?.forEach { u -> require(u == "operator" || u.matches(Regex("[0-9a-fA-F.:]+"))) { "upstream $u is not an IP address" } }
                val mode = d.optString("blockingMode", cur.blockingMode)
                require(mode in setOf("NULL", "NXDOMAIN", "NODATA", "IP_NODATA_AAAA")) { "unknown blocking mode" }
                st.settings = cur.copy(
                    upstreams = ups?.ifEmpty { null } ?: cur.upstreams, blockingMode = mode,
                    blockedTtl = d.optInt("blockedTtl", cur.blockedTtl).coerceIn(0, 86_400),
                    bogusPriv = d.optBoolean("bogusPriv", cur.bogusPriv), domainNeeded = d.optBoolean("domainNeeded", cur.domainNeeded),
                    cnameDeepInspect = d.optBoolean("cnameDeepInspect", cur.cnameDeepInspect),
                    cacheSize = d.optInt("cacheSize", cur.cacheSize).coerceIn(0, 100_000),
                    queryLogging = d.optBoolean("queryLogging", cur.queryLogging),
                    privacyLevel = d.optInt("privacyLevel", cur.privacyLevel).coerceIn(0, 3),
                    retentionDays = d.optInt("retentionDays", cur.retentionDays).coerceIn(1, 365))
                AdblockRouter.applyConfig()
            }
            c.optJSONObject("webserver")?.optString("password")?.takeIf { it.isNotEmpty() }?.let { pw ->
                require(pw.length >= 6) { "use at least 6 characters" }
                st.setPassword(pw); sessions.clear()
            }
        }
        return json(JSONObject().put("config", JSONObject().put("dns", st.settingsJson(st.settings))
            .put("webserver", JSONObject().put("port", PORT))))
    }

    fun system(): JSONObject {
        val bat = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lvl = bat?.let { it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / it.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1) } ?: -1
        val charging = (bat?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val t = AdblockRouter.tunnelStats()
        val rt = Runtime.getRuntime()
        val state = when (AdblockRouter.state) {
            AdblockRouter.State.ACTIVE -> "active"; AdblockRouter.State.WAITING_HOTSPOT -> "waiting_hotspot"
            AdblockRouter.State.OFF -> "off"; AdblockRouter.State.STARTING -> "starting"; AdblockRouter.State.ERROR -> "error"
        }
        val version = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull().orEmpty()
        return JSONObject().put("system", JSONObject().put("state", state).put("message", AdblockRouter.message)
            .put("hotspot", AdblockRouter.state == AdblockRouter.State.ACTIVE || AdblockRouter.state == AdblockRouter.State.STARTING)
            .put("upstream_iface", AdblockRouter.upstreamIface)
            .put("uptime", if (AdblockRouter.startedAt > 0) (System.currentTimeMillis() - AdblockRouter.startedAt) / 1000 else 0)
            .put("memory_mb", (rt.totalMemory() - rt.freeMemory()) / 1_048_576)
            .put("battery", JSONObject().put("level", lvl).put("charging", charging)).put("version", version)
            .put("tunnel", JSONObject().put("tx_packets", t[0]).put("tx_bytes", t[1]).put("rx_packets", t[2]).put("rx_bytes", t[3])))
    }

    private fun upstreamName(ip: String) = PRESETS.firstOrNull { ip in it.second }?.first ?: ip

    private val PRESETS = listOf(
        "Cloudflare" to listOf("1.1.1.1", "1.0.0.1"), "Google" to listOf("8.8.8.8", "8.8.4.4"),
        "Quad9" to listOf("9.9.9.9", "149.112.112.112"), "OpenDNS" to listOf("208.67.222.222", "208.67.220.220"),
        "AdGuard" to listOf("94.140.14.14", "94.140.15.15"), "Mobile operator" to listOf("operator"),
    )
}
