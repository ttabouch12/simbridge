package io.github.sparkcyf.voicesipagent.app.router

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import io.github.sparkcyf.voicesipagent.gateway.adblock.AdblockSettings
import io.github.sparkcyf.voicesipagent.gateway.adblock.DomainRule
import io.github.sparkcyf.voicesipagent.gateway.adblock.QueryEntry
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.LinkedBlockingQueue

/** A block list (Pi-hole "adlist"). */
data class AdList(
    val id: Long, val address: String, val comment: String = "", val enabled: Boolean = true,
    val number: Int = 0, val invalid: Int = 0, val status: String = "never", val updated: Long = 0, val error: String? = null,
) {
    fun json(): JSONObject = JSONObject().put("id", id).put("address", address).put("comment", comment)
        .put("enabled", enabled).put("type", "block").put("number", number).put("invalid", invalid)
        .put("status", status).put("date_updated", updated).put("error", error ?: JSONObject.NULL)

    companion object {
        fun of(o: JSONObject) = AdList(o.getLong("id"), o.getString("address"), o.optString("comment"), o.optBoolean("enabled", true),
            o.optInt("number"), o.optInt("invalid"), o.optString("status", "never"), o.optLong("date_updated"),
            o.optString("error").takeIf { it.isNotEmpty() && it != "null" })
    }
}

/** Everything the ad blocker keeps, in one JSON file, plus a SQLite query log. */
class AdblockStore(private val ctx: Context) {
    private val dir = File(ctx.filesDir, "adblock").apply { mkdirs() }
    val listDir = File(dir, "lists").apply { mkdirs() }
    private val file = File(dir, "config.json")
    private var root: JSONObject = load()

    private fun load(): JSONObject = runCatching { JSONObject(file.readText()) }.getOrElse {
        JSONObject().put("lists", JSONArray().put(AdList(1, DEFAULT_LIST, "Pi-hole default (StevenBlack)").json())).put("nextId", 2)
    }

    @Synchronized fun save() {
        val tmp = File(dir, "config.json.tmp")
        tmp.writeText(root.toString())
        tmp.renameTo(file)
    }

    @Synchronized fun nextId(): Long = root.optLong("nextId", 2).also { root.put("nextId", it + 1) }

    // ---- switch, password ----
    var enabled: Boolean
        @Synchronized get() = root.optBoolean("enabled")
        @Synchronized set(v) { root.put("enabled", v); save() }

    /** Shown on the main phone; created the first time it is asked for. */
    @Synchronized fun password(): String {
        root.optString("password").takeIf { it.isNotEmpty() }?.let { return it }
        val abc = "abcdefghjkmnpqrstuvwxyz23456789"
        val r = SecureRandom()
        val pw = (1..10).map { abc[r.nextInt(abc.length)] }.joinToString("")
        root.put("password", pw); save()
        return pw
    }

    @Synchronized fun setPassword(pw: String) { root.put("password", pw); save() }

    fun checkPassword(pw: String): Boolean = MessageDigest.isEqual(pw.toByteArray(), password().toByteArray())

    // ---- settings ----
    @get:Synchronized @set:Synchronized
    var settings: AdblockSettings
        get() {
            val o = root.optJSONObject("settings") ?: JSONObject()
            val d = AdblockSettings()
            return AdblockSettings(
                upstreams = o.optJSONArray("upstreams")?.let { a -> (0 until a.length()).map { a.getString(it) } }?.ifEmpty { null } ?: d.upstreams,
                blockingMode = o.optString("blockingMode", d.blockingMode),
                blockedTtl = o.optInt("blockedTtl", d.blockedTtl),
                bogusPriv = o.optBoolean("bogusPriv", d.bogusPriv),
                domainNeeded = o.optBoolean("domainNeeded", d.domainNeeded),
                cnameDeepInspect = o.optBoolean("cnameDeepInspect", d.cnameDeepInspect),
                cacheSize = o.optInt("cacheSize", d.cacheSize),
                queryLogging = o.optBoolean("queryLogging", d.queryLogging),
                privacyLevel = o.optInt("privacyLevel", d.privacyLevel),
                retentionDays = o.optInt("retentionDays", d.retentionDays),
            )
        }
        set(s) {
            root.put("settings", settingsJson(s)); save()
        }

    fun settingsJson(s: AdblockSettings): JSONObject = JSONObject().put("upstreams", JSONArray(s.upstreams))
        .put("blockingMode", s.blockingMode).put("blockedTtl", s.blockedTtl).put("bogusPriv", s.bogusPriv)
        .put("domainNeeded", s.domainNeeded).put("cnameDeepInspect", s.cnameDeepInspect).put("cacheSize", s.cacheSize)
        .put("queryLogging", s.queryLogging).put("privacyLevel", s.privacyLevel).put("retentionDays", s.retentionDays)

    // ---- lists ----
    @Synchronized fun lists(): List<AdList> = root.optJSONArray("lists")?.let { a -> (0 until a.length()).map { AdList.of(a.getJSONObject(it)) } }.orEmpty()
    @Synchronized fun putLists(l: List<AdList>) { root.put("lists", JSONArray(l.map { it.json() })); save() }
    @Synchronized fun updateList(id: Long, f: (AdList) -> AdList) = putLists(lists().map { if (it.id == id) f(it) else it })
    /** Read-modify-write in one lock, so concurrent edits are not lost. */
    @Synchronized fun editLists(f: (List<AdList>) -> List<AdList>) = putLists(f(lists()))
    @Synchronized fun editRules(f: (List<DomainRule>) -> List<DomainRule>) = putRules(f(rules()))
    fun listFile(id: Long) = File(listDir, "$id.txt")

    @get:Synchronized @set:Synchronized
    var gravityUpdated: Long
        get() = root.optLong("gravityUpdated")
        set(v) { root.put("gravityUpdated", v); save() }

    // ---- domain rules ----
    @Synchronized fun rules(): List<DomainRule> = root.optJSONArray("domains")?.let { a ->
        (0 until a.length()).map { i -> a.getJSONObject(i).let { o ->
            DomainRule(o.getLong("id"), o.getString("domain"), o.getString("type"), o.getString("kind"),
                o.optString("comment"), o.optBoolean("enabled", true), o.optLong("date_added"))
        } }
    }.orEmpty()

    @Synchronized fun putRules(l: List<DomainRule>) {
        root.put("domains", JSONArray(l.map { ruleJson(it) })); save()
    }

    fun ruleJson(r: DomainRule): JSONObject = JSONObject().put("id", r.id).put("domain", r.domain).put("type", r.type)
        .put("kind", r.kind).put("comment", r.comment).put("enabled", r.enabled).put("date_added", r.added)

    // ---- local DNS ----
    @Synchronized fun hosts(): List<Pair<String, String>> = pairs("hosts", "ip", "domain")
    @Synchronized fun putHosts(l: List<Pair<String, String>>) = putPairs("hosts", "ip", "domain", l)
    @Synchronized fun cnames(): List<Pair<String, String>> = pairs("cnames", "domain", "target")
    @Synchronized fun putCnames(l: List<Pair<String, String>>) = putPairs("cnames", "domain", "target", l)

    private fun pairs(key: String, a: String, b: String) = root.optJSONArray(key)?.let { arr ->
        (0 until arr.length()).map { arr.getJSONObject(it).let { o -> o.getString(a) to o.getString(b) } }
    }.orEmpty()

    private fun putPairs(key: String, a: String, b: String, l: List<Pair<String, String>>) {
        root.put(key, JSONArray(l.map { JSONObject().put(a, it.first).put(b, it.second) })); save()
    }

    // ---- clients (names the user gave, and when devices were seen) ----
    /** A copy: callers iterate it while devices keep being recorded. */
    @Synchronized fun clients(): JSONObject = JSONObject((root.optJSONObject("clients") ?: JSONObject()).toString())
    private fun liveClients(): JSONObject = root.optJSONObject("clients") ?: JSONObject().also { root.put("clients", it) }
    @Synchronized fun touchClient(mac: String, ip: String, host: String, now: Long) {
        val all = liveClients()
        val c = all.optJSONObject(mac) ?: JSONObject().put("first_seen", now).also { all.put(mac, it) }
        c.put("last_seen", now).put("ip", ip).put("hostname", host)
    }
    @Synchronized fun nameClient(mac: String, name: String) { liveClients().optJSONObject(mac)?.put("name", name); save() }

    /** Backup without the password. */
    @Synchronized fun export(): JSONObject = JSONObject(root.toString()).apply { remove("password"); put("simbridge_adblock_backup", 1) }

    @Synchronized fun import(o: JSONObject) {
        val keep = root.optString("password")
        for (k in listOf("lists", "domains", "hosts", "cnames", "clients", "settings", "nextId")) if (o.has(k)) root.put(k, o.get(k))
        root.put("password", keep)
        save()
    }

    // ---- query log ----
    private val db = object : SQLiteOpenHelper(ctx, "adblock-log.db", null, 1) {
        override fun onCreate(d: SQLiteDatabase) {
            d.execSQL("CREATE TABLE q(id INTEGER PRIMARY KEY AUTOINCREMENT, t REAL, type TEXT, domain TEXT, client TEXT, status TEXT, reply TEXT, ms REAL, upstream TEXT)")
            d.execSQL("CREATE INDEX q_t ON q(t)")
        }
        override fun onUpgrade(d: SQLiteDatabase, o: Int, n: Int) {}
    }
    private val pending = LinkedBlockingQueue<QueryEntry>(50_000)

    fun log(e: QueryEntry) { pending.offer(e) }

    /** Writes queued queries in one transaction; drops ones older than [retentionDays]. */
    fun flush(retentionDays: Int) {
        if (pending.isEmpty()) return
        val batch = ArrayList<QueryEntry>(); pending.drainTo(batch)
        val w = db.writableDatabase
        w.beginTransaction()
        try {
            for (e in batch) w.insert("q", null, ContentValues().apply {
                put("t", e.time / 1000.0); put("type", io.github.sparkcyf.voicesipagent.gateway.adblock.Dns.typeName(e.type))
                put("domain", e.domain); put("client", e.client); put("status", e.status); put("reply", e.reply)
                put("ms", e.ms); put("upstream", e.upstream)
            })
            w.setTransactionSuccessful()
        } finally { w.endTransaction() }
        if (System.currentTimeMillis() - lastPrune > 3_600_000) {
            lastPrune = System.currentTimeMillis()
            w.delete("q", "t < ?", arrayOf(((System.currentTimeMillis() / 1000) - retentionDays.coerceAtLeast(1) * 86_400L).toString()))
        }
    }
    private var lastPrune = 0L

    fun clearLog() { pending.clear(); db.writableDatabase.delete("q", null, null) }

    class Page(val rows: JSONArray, val total: Long, val filtered: Long)

    fun queries(length: Int, start: Int, from: Double?, until: Double?, domain: String?, client: String?, status: String?, type: String?): Page {
        val where = ArrayList<String>(); val args = ArrayList<String>()
        from?.let { where += "t >= ?"; args += it.toString() }
        until?.let { where += "t <= ?"; args += it.toString() }
        domain?.takeIf { it.isNotBlank() }?.let { where += "domain LIKE ?"; args += "%$it%" }
        client?.takeIf { it.isNotBlank() }?.let { where += "client LIKE ?"; args += "%$it%" }
        status?.takeIf { it.isNotBlank() }?.let { where += "status = ?"; args += it }
        type?.takeIf { it.isNotBlank() }?.let { where += "type = ?"; args += it }
        val w = if (where.isEmpty()) "" else "WHERE " + where.joinToString(" AND ")
        val r = db.readableDatabase
        val total = r.rawQuery("SELECT COUNT(*) FROM q", null).use { it.moveToFirst(); it.getLong(0) }
        val filtered = r.rawQuery("SELECT COUNT(*) FROM q $w", args.toTypedArray()).use { it.moveToFirst(); it.getLong(0) }
        val rows = JSONArray()
        r.rawQuery("SELECT id,t,type,domain,client,status,reply,ms,upstream FROM q $w ORDER BY id DESC LIMIT ? OFFSET ?",
            (args + length.coerceIn(1, 1000).toString() + start.coerceAtLeast(0).toString()).toTypedArray()).use { c ->
            while (c.moveToNext()) rows.put(JSONObject().put("id", c.getLong(0)).put("time", c.getDouble(1)).put("type", c.getString(2))
                .put("domain", c.getString(3)).put("client", JSONObject().put("ip", c.getString(4)).put("name", JSONObject.NULL))
                .put("status", c.getString(5)).put("reply", JSONObject().put("type", c.getString(6)).put("time", c.getDouble(7)))
                .put("upstream", c.getString(8) ?: JSONObject.NULL))
        }
        return Page(rows, total, filtered)
    }

    companion object {
        const val DEFAULT_LIST = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts"
        val SUGGESTED = listOf(
            Triple(DEFAULT_LIST, "StevenBlack unified hosts (Pi-hole default)", "~80k"),
            Triple("https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/adblock/light.txt", "HaGeZi Light: safe, few false positives", "~70k"),
            Triple("https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/adblock/pro.txt", "HaGeZi Pro: stronger, still balanced", "~200k"),
            Triple("https://small.oisd.nl/", "OISD small", "~50k"),
            Triple("https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/adblock/tif.mini.txt", "HaGeZi Threat Intelligence (malware, phishing)", "~100k"),
            Triple("https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/adblock/native.samsung.txt", "HaGeZi Samsung native trackers", "~1k"),
            Triple("https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/adblock/native.xiaomi.txt", "HaGeZi Xiaomi native trackers", "~1k"),
        )
    }
}
