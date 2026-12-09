package io.github.sparkcyf.voicesipagent.gateway.adblock

import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

data class AdblockSettings(
    val upstreams: List<String> = listOf("1.1.1.1", "1.0.0.1"),
    val blockingMode: String = "NULL",          // NULL, NXDOMAIN, NODATA, IP_NODATA_AAAA
    val blockedTtl: Int = 2,
    val bogusPriv: Boolean = true,
    val domainNeeded: Boolean = true,
    val cnameDeepInspect: Boolean = true,
    val cacheSize: Int = 10_000,
    val queryLogging: Boolean = true,
    val privacyLevel: Int = 0,
    val retentionDays: Int = 7,
)

/** Sends one DNS message to a server and returns the answer, or null on timeout. */
fun interface Upstream {
    fun query(server: String, packet: ByteArray, timeoutMs: Int): ByteArray?
}

/** Plain DNS over UDP, retried over TCP when the answer comes back truncated. */
open class PlainUpstream(private val operatorServers: () -> List<String> = { emptyList() }) : Upstream {
    /** Lets the app bind sockets to the phone's real network. */
    open fun prepare(socket: DatagramSocket) {}
    open fun prepare(socket: Socket) {}

    override fun query(server: String, packet: ByteArray, timeoutMs: Int): ByteArray? {
        val addr = InetAddress.getByName(server)
        val udp = DatagramSocket().use { s ->
            prepare(s)
            s.soTimeout = timeoutMs
            s.send(DatagramPacket(packet, packet.size, addr, 53))
            val buf = ByteArray(4096)
            val p = DatagramPacket(buf, buf.size)
            val deadline = System.currentTimeMillis() + timeoutMs
            while (true) {
                try { s.receive(p) } catch (e: java.net.SocketTimeoutException) { return null }
                if (p.length >= 12 && Dns.u16(buf, 0) == Dns.u16(packet, 0)) break
                if (System.currentTimeMillis() > deadline) return null
            }
            buf.copyOf(p.length)
        }
        if (Dns.u16(udp, 2) and 0x0200 == 0) return udp
        return runCatching { tcp(addr, packet, timeoutMs) }.getOrNull() ?: udp
    }

    private fun tcp(addr: InetAddress, packet: ByteArray, timeoutMs: Int): ByteArray = Socket().use { s ->
        prepare(s)
        s.soTimeout = timeoutMs
        s.connect(InetSocketAddress(addr, 53), timeoutMs)
        val out = DataOutputStream(s.getOutputStream())
        out.writeShort(packet.size); out.write(packet); out.flush()
        val inp = DataInputStream(s.getInputStream())
        val n = inp.readUnsignedShort()
        ByteArray(n).also { inp.readFully(it) }
    }

    fun resolveServers(list: List<String>): List<String> = list.flatMap { if (it == "operator") operatorServers() else listOf(it) }
}

/**
 * The filtering resolver: Pi-hole's decision order (allow, deny, regex, gravity), local records,
 * a small answer cache, deep CNAME inspection and statistics. Thread-safe; one call per query.
 */
class AdblockEngine(
    private val upstream: Upstream,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    @Volatile var settings = AdblockSettings()
    @Volatile var gravity: Gravity = Gravity.EMPTY
    @Volatile var rules: Rules = Rules.EMPTY
    /** domain -> IPv4/IPv6 address bytes. */
    @Volatile var hosts: Map<String, List<ByteArray>> = emptyMap()
    /** domain -> target. */
    @Volatile var cnames: Map<String, String> = emptyMap()
    /** Addresses `pi.hole` resolves to (the SIM phone). */
    @Volatile var selfAddresses: () -> List<ByteArray> = { emptyList() }
    /** Resolves "operator" in the upstream list. */
    @Volatile var expandServers: (List<String>) -> List<String> = { it }
    @Volatile var log: ((QueryEntry) -> Unit)? = null

    val stats = Stats(clock)

    @Volatile private var blockingOn = true
    @Volatile private var resumeAt = 0L
    @Volatile private var preferred = 0

    fun blockingActive(): Boolean {
        if (!blockingOn && resumeAt in 1..clock()) { blockingOn = true; resumeAt = 0 }
        return blockingOn
    }

    /** Seconds until blocking resumes by itself, or null. */
    fun blockingTimer(): Int? = if (!blockingActive() && resumeAt > 0) ((resumeAt - clock()) / 1000).toInt().coerceAtLeast(0) else null

    fun setBlocking(on: Boolean, seconds: Int?) {
        blockingOn = on
        resumeAt = if (!on && seconds != null && seconds > 0) clock() + seconds * 1000L else 0
        if (!on) clearCache()
    }

    // ---- cache ----
    private class Cached(val data: ByteArray, val info: Dns.Info, val stored: Long, val expires: Long)
    private val cache = object : LinkedHashMap<String, Cached>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Cached>?) = size > settings.cacheSize.coerceAtLeast(0)
    }
    fun clearCache() = synchronized(cache) { cache.clear() }

    /** Answers one query (DNS wire format) from [client]; null if it is not a query worth answering. */
    fun handle(query: ByteArray, len: Int, client: String): ByteArray? {
        val t0 = System.nanoTime()
        val q = Dns.parseQuestion(query, len) ?: return null
        val msg = if (len == query.size) query else query.copyOf(len)
        val s = settings
        var upstreamUsed: String? = null
        var status: String
        var reply: ByteArray
        var replyType: String

        fun local(rcode: Int, rtype: Int = q.type, data: List<ByteArray> = emptyList(), ttl: Int = 60): ByteArray =
            Dns.reply(q, msg, rcode, rtype, data, ttl)

        val name = q.name
        val hostAddrs = hosts[name] ?: if (name == "pi.hole" || name == "pi.hole.lan") selfAddresses() else null
        val cnameTarget = cnames[name]
        when {
            hostAddrs != null -> {
                val wanted = hostAddrs.filter { (q.type == Dns.A && it.size == 4) || (q.type == Dns.AAAA && it.size == 16) || q.type == Dns.ANY }
                reply = local(Dns.NOERROR, if (q.type == Dns.ANY) Dns.A else q.type, wanted.filter { q.type != Dns.ANY || it.size == 4 })
                status = "LOCAL"; replyType = if (wanted.isEmpty()) "NODATA" else "IP"
            }
            cnameTarget != null -> {
                reply = local(Dns.NOERROR, Dns.CNAME, listOf(Dns.encodeName(cnameTarget)))
                status = "LOCAL"; replyType = "CNAME"
            }
            s.domainNeeded && !name.contains('.') && name.isNotEmpty() -> {
                reply = local(Dns.NXDOMAIN); status = "SPECIAL"; replyType = "NXDOMAIN"
            }
            s.bogusPriv && q.type == Dns.PTR && Dns.isPrivateReverse(name) -> {
                reply = local(Dns.NXDOMAIN); status = "SPECIAL"; replyType = "NXDOMAIN"
            }
            else -> {
                val allowed = rules.allowed(name, q.type)
                val active = blockingActive()
                val blockedBy: String? = when {
                    allowed || !active -> null
                    rules.deniedExact(name) -> "DENYLIST"
                    rules.deniedRegex(name, q.type) != null -> "REGEX"
                    gravity.matches(name) -> "GRAVITY"
                    else -> null
                }
                if (blockedBy != null) {
                    reply = blocked(q, msg, s); status = blockedBy; replyType = blockedReplyType(q, s)
                } else {
                    val key = "${q.type}/${q.qclass}/$name"
                    val hit = synchronized(cache) { cache[key] }?.takeIf { it.expires > clock() }
                    if (hit != null) {
                        reply = Dns.refresh(hit.data, hit.info, q.id, ((clock() - hit.stored) / 1000).toInt())
                        status = "CACHE"; replyType = hit.info.replyType()
                    } else {
                        val (ans, server) = forward(msg, s)
                        upstreamUsed = server
                        val info = ans?.let { Dns.inspect(it) }
                        if (ans == null || info == null) {
                            reply = local(Dns.SERVFAIL); status = "FAILED"; replyType = "SERVFAIL"
                        } else if (active && !allowed && s.cnameDeepInspect && info.cnameTargets.any { blockedName(it, q.type) }) {
                            reply = blocked(q, msg, s); status = "GRAVITY_CNAME"; replyType = blockedReplyType(q, s)
                        } else {
                            reply = ans; status = if (allowed) "ALLOWLIST" else "FORWARDED"; replyType = info.replyType()
                            val ttl = when {
                                info.rcode == Dns.SERVFAIL -> 0
                                info.minTtl == null -> 60
                                else -> info.minTtl.coerceIn(0, 86_400)
                            }
                            if (ttl > 0 && s.cacheSize > 0 && !info.truncated) synchronized(cache) {
                                cache[key] = Cached(ans, info, clock(), clock() + ttl * 1000L)
                            }
                        }
                    }
                }
            }
        }
        val entry = QueryEntry(clock(), q.type, name, client, status, replyType, (System.nanoTime() - t0) / 1e6, upstreamUsed)
        if (s.privacyLevel < 3) stats.add(entry, s.privacyLevel >= 1, s.privacyLevel >= 2)
        if (s.queryLogging && s.privacyLevel < 3) log?.invoke(
            when (s.privacyLevel) { 1 -> entry.copy(domain = "hidden"); 2 -> entry.copy(domain = "hidden", client = "hidden"); else -> entry })
        return reply
    }

    private fun blockedName(name: String, type: Int): Boolean =
        !rules.allowed(name, type) && (rules.deniedExact(name) || rules.deniedRegex(name, type) != null || gravity.matches(name))

    private fun blocked(q: Dns.Question, msg: ByteArray, s: AdblockSettings): ByteArray = when (s.blockingMode) {
        "NXDOMAIN" -> Dns.reply(q, msg, Dns.NXDOMAIN, ttl = s.blockedTtl)
        "NODATA" -> Dns.reply(q, msg, Dns.NOERROR)
        "IP_NODATA_AAAA" -> if (q.type == Dns.A) Dns.reply(q, msg, Dns.NOERROR, Dns.A, selfAddresses().filter { it.size == 4 }.take(1), s.blockedTtl)
            else Dns.reply(q, msg, Dns.NOERROR)
        else -> when (q.type) {
            Dns.A -> Dns.reply(q, msg, Dns.NOERROR, Dns.A, listOf(ByteArray(4)), s.blockedTtl)
            Dns.AAAA -> Dns.reply(q, msg, Dns.NOERROR, Dns.AAAA, listOf(ByteArray(16)), s.blockedTtl)
            else -> Dns.reply(q, msg, Dns.NOERROR)
        }
    }

    private fun blockedReplyType(q: Dns.Question, s: AdblockSettings) = when (s.blockingMode) {
        "NXDOMAIN" -> "NXDOMAIN"
        "NODATA" -> "NODATA"
        "IP_NODATA_AAAA" -> if (q.type == Dns.A) "IP" else "NODATA"
        else -> if (q.type == Dns.A || q.type == Dns.AAAA) "IP" else "NODATA"
    }

    /** Tries the servers in order, starting with the last one that answered. */
    private fun forward(msg: ByteArray, s: AdblockSettings): Pair<ByteArray?, String?> {
        val servers = expandServers(s.upstreams).ifEmpty { listOf("1.1.1.1") }
        for (k in servers.indices) {
            val idx = (preferred + k) % servers.size
            val server = servers[idx]
            val ans = runCatching { upstream.query(server, msg, if (k == 0) 2000 else 1500) }.getOrNull()
            if (ans != null) { preferred = idx; return ans to server }
        }
        return null to null
    }
}
