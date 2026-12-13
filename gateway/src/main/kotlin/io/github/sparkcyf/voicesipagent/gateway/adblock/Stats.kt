package io.github.sparkcyf.voicesipagent.gateway.adblock

/** One answered query, as the log and the statistics see it. */
data class QueryEntry(
    val time: Long,          // ms since epoch
    val type: Int,
    val domain: String,
    val client: String,
    val status: String,      // GRAVITY, GRAVITY_CNAME, DENYLIST, REGEX, FORWARDED, CACHE, ALLOWLIST, LOCAL, SPECIAL, FAILED
    val reply: String,       // IP, CNAME, NODATA, NXDOMAIN, BLOB, SERVFAIL, NONE
    val ms: Double,
    val upstream: String?,
) {
    val blocked get() = status == "GRAVITY" || status == "GRAVITY_CNAME" || status == "DENYLIST" || status == "REGEX"
}

/**
 * Rolling 24-hour statistics in 144 ten-minute buckets, like Pi-hole's dashboard. Each bucket keeps
 * its own small counters, so old data drops out by itself.
 */
class Stats(private val clock: () -> Long = System::currentTimeMillis) {
    class Bucket(val start: Long) {
        var total = 0; var blocked = 0; var cached = 0; var forwarded = 0
        val permitted = HashMap<String, Int>()
        val blockedDomains = HashMap<String, Int>()
        val clients = HashMap<String, Int>()
        val types = HashMap<String, Int>()
        val upstreamCount = HashMap<String, Int>()
        val upstreamMs = HashMap<String, Double>()
    }

    private val buckets = arrayOfNulls<Bucket>(SLOTS)

    private fun slot(t: Long): Bucket {
        val start = t / SLOT_MS * SLOT_MS
        val i = ((start / SLOT_MS) % SLOTS).toInt()
        val b = buckets[i]
        if (b != null && b.start == start) return b
        return Bucket(start).also { buckets[i] = it }
    }

    private fun live(): List<Bucket> {
        val from = clock() - DAY_MS
        return buckets.filterNotNull().filter { it.start + SLOT_MS > from }
    }

    @Synchronized fun add(e: QueryEntry, hideDomains: Boolean, hideClients: Boolean) {
        val b = slot(e.time)
        b.total++
        val domain = if (hideDomains) "hidden" else e.domain
        when {
            e.blocked -> { b.blocked++; b.blockedDomains.merge(domain, 1, Int::plus) }
            else -> {
                if (e.status == "CACHE") b.cached++
                if (e.status == "FORWARDED" || e.status == "ALLOWLIST") b.forwarded++
                b.permitted.merge(domain, 1, Int::plus)
            }
        }
        b.clients.merge(if (hideClients) "hidden" else e.client, 1, Int::plus)
        b.types.merge(typeKey(e.type), 1, Int::plus)
        e.upstream?.let { u -> b.upstreamCount.merge(u, 1, Int::plus); b.upstreamMs.merge(u, e.ms, Double::plus) }
    }

    @Synchronized fun clear() { buckets.fill(null) }

    class Summary(val total: Int, val blocked: Int, val cached: Int, val forwarded: Int, val unique: Int,
                  val types: Map<String, Int>, val activeClients: Int, val totalClients: Int)

    @Synchronized fun summary(): Summary {
        val l = live()
        val types = HashMap<String, Int>()
        l.forEach { b -> b.types.forEach { (k, v) -> types.merge(k, v, Int::plus) } }
        val unique = HashSet<String>(); l.forEach { unique += it.permitted.keys; unique += it.blockedDomains.keys }
        val clients = HashSet<String>(); l.forEach { clients += it.clients.keys }
        val recent = HashSet<String>(); l.filter { it.start + SLOT_MS > clock() - 3_600_000 }.forEach { recent += it.clients.keys }
        return Summary(l.sumOf { it.total }, l.sumOf { it.blocked }, l.sumOf { it.cached }, l.sumOf { it.forwarded },
            unique.size, types, recent.size, clients.size)
    }

    class Slot(val start: Long, val total: Int, val blocked: Int, val cached: Int, val forwarded: Int)

    /** 144 slots, oldest first, ending with the current one. */
    @Synchronized fun history(): List<Slot> {
        val now = clock() / SLOT_MS * SLOT_MS
        return (SLOTS - 1 downTo 0).map { k ->
            val start = now - k * SLOT_MS
            val b = buckets[((start / SLOT_MS) % SLOTS).toInt()]?.takeIf { it.start == start }
            Slot(start, b?.total ?: 0, b?.blocked ?: 0, b?.cached ?: 0, b?.forwarded ?: 0)
        }
    }

    @Synchronized fun top(blocked: Boolean, count: Int): List<Pair<String, Int>> =
        merge { if (blocked) it.blockedDomains else it.permitted }.top(count)

    @Synchronized fun topClients(count: Int): List<Pair<String, Int>> = merge { it.clients }.top(count)

    @Synchronized fun upstreams(): List<Triple<String, Int, Double>> {
        val c = merge { it.upstreamCount }
        val ms = HashMap<String, Double>(); live().forEach { b -> b.upstreamMs.forEach { (k, v) -> ms.merge(k, v, Double::plus) } }
        return c.entries.sortedByDescending { it.value }.map { Triple(it.key, it.value, (ms[it.key] ?: 0.0) / it.value) }
    }

    private fun merge(pick: (Bucket) -> Map<String, Int>): Map<String, Int> {
        val m = HashMap<String, Int>()
        live().forEach { b -> pick(b).forEach { (k, v) -> m.merge(k, v, Int::plus) } }
        return m
    }

    private fun Map<String, Int>.top(n: Int) = entries.sortedByDescending { it.value }.take(n).map { it.key to it.value }

    companion object {
        const val SLOTS = 144
        const val SLOT_MS = 600_000L
        const val DAY_MS = SLOTS * SLOT_MS
        fun typeKey(t: Int) = when (t) {
            Dns.A, Dns.AAAA, Dns.HTTPS, Dns.SVCB, Dns.PTR, Dns.SRV, Dns.MX, Dns.TXT, Dns.CNAME, Dns.NS, Dns.SOA, Dns.ANY -> Dns.typeName(t)
            else -> "OTHER"
        }
    }
}
