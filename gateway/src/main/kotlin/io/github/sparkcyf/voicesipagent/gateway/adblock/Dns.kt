package io.github.sparkcyf.voicesipagent.gateway.adblock

/** Just enough of the DNS wire format for a filtering forwarder (RFC 1035). */
object Dns {
    const val A = 1
    const val NS = 2
    const val CNAME = 5
    const val SOA = 6
    const val PTR = 12
    const val MX = 15
    const val TXT = 16
    const val AAAA = 28
    const val SRV = 33
    const val OPT = 41
    const val SVCB = 64
    const val HTTPS = 65
    const val ANY = 255

    const val NOERROR = 0
    const val SERVFAIL = 2
    const val NXDOMAIN = 3

    fun typeName(t: Int): String = when (t) {
        A -> "A"; AAAA -> "AAAA"; HTTPS -> "HTTPS"; SVCB -> "SVCB"; PTR -> "PTR"; CNAME -> "CNAME"
        MX -> "MX"; TXT -> "TXT"; SRV -> "SRV"; NS -> "NS"; SOA -> "SOA"; ANY -> "ANY"; else -> "TYPE$t"
    }

    class Question(val id: Int, val name: String, val type: Int, val qclass: Int, val end: Int, val rd: Boolean)

    /** A standard query with exactly one question, or null. Names come back lower case without the root dot. */
    fun parseQuestion(m: ByteArray, len: Int = m.size): Question? {
        if (len < 17) return null
        val flags = u16(m, 2)
        if (flags and 0x8000 != 0 || (flags shr 11) and 0xF != 0) return null
        if (u16(m, 4) != 1) return null
        val sb = StringBuilder()
        var i = 12
        while (true) {
            if (i >= len) return null
            val l = m[i].toInt() and 0xFF
            if (l == 0) { i++; break }
            if (l and 0xC0 != 0 || i + 1 + l > len) return null
            if (sb.isNotEmpty()) sb.append('.')
            for (k in 1..l) sb.append(Char(m[i + k].toInt() and 0xFF))
            i += l + 1
            if (sb.length > 253) return null
        }
        if (i + 4 > len) return null
        return Question(u16(m, 0), sb.toString().lowercase(), u16(m, i), u16(m, i + 2), i + 4, flags and 0x0100 != 0)
    }

    /** A reply to [q] with the given answers (each the RDATA for [rtype]) under the question name. */
    fun reply(q: Question, query: ByteArray, rcode: Int, rtype: Int = q.type, rdatas: List<ByteArray> = emptyList(), ttl: Int = 0): ByteArray {
        val qlen = q.end - 12
        var size = 12 + qlen
        for (r in rdatas) size += 12 + r.size
        val out = ByteArray(size)
        put16(out, 0, q.id)
        put16(out, 2, 0x8000 or (if (q.rd) 0x0100 else 0) or 0x0080 or (rcode and 0xF))
        put16(out, 4, 1)
        put16(out, 6, rdatas.size)
        System.arraycopy(query, 12, out, 12, qlen)
        var o = 12 + qlen
        for (r in rdatas) {
            out[o] = 0xC0.toByte(); out[o + 1] = 12
            put16(out, o + 2, rtype)
            put16(out, o + 4, 1)
            put32(out, o + 6, ttl)
            put16(out, o + 10, r.size)
            System.arraycopy(r, 0, out, o + 12, r.size)
            o += 12 + r.size
        }
        return out
    }

    fun encodeName(name: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        for (label in name.trimEnd('.').split('.')) {
            if (label.isEmpty()) continue
            val b = label.toByteArray(Charsets.US_ASCII)
            out.write(b.size.coerceAtMost(63)); out.write(b, 0, b.size.coerceAtMost(63))
        }
        out.write(0)
        return out.toByteArray()
    }

    /** What an upstream answer says, plus where its TTLs sit so a cached copy can be aged. */
    class Info(
        val rcode: Int, val truncated: Boolean, val answers: Int,
        val types: Set<Int>, val cnameTargets: List<String>, val minTtl: Int?,
        val ttlOffsets: IntArray, val addresses: List<ByteArray>,
    ) {
        fun replyType(): String = when {
            rcode == NXDOMAIN -> "NXDOMAIN"
            rcode != NOERROR -> "SERVFAIL"
            A in types || AAAA in types -> "IP"
            CNAME in types && types.size == 1 -> "CNAME"
            answers == 0 -> "NODATA"
            else -> "BLOB"
        }
    }

    fun inspect(m: ByteArray, len: Int = m.size): Info? {
        if (len < 12) return null
        val flags = u16(m, 2)
        val qd = u16(m, 4); val an = u16(m, 6); val ns = u16(m, 8); val ar = u16(m, 10)
        var i = 12
        repeat(qd) { i = skipName(m, i, len) + 4; if (i > len) return null }
        val types = HashSet<Int>(); val cnames = ArrayList<String>(); val ttls = ArrayList<Int>(); val addrs = ArrayList<ByteArray>()
        var minTtl: Int? = null
        for (n in 0 until an + ns + ar) {
            i = skipName(m, i, len)
            if (i + 10 > len) return null
            val type = u16(m, i); val ttl = u32(m, i + 4); val rdlen = u16(m, i + 8)
            val rd = i + 10
            if (rd + rdlen > len) return null
            if (type != OPT) {
                ttls.add(i + 4)
                if (n < an || (n < an + ns && type == SOA)) minTtl = minOf(minTtl ?: Int.MAX_VALUE, ttl)
            }
            if (n < an) {
                types.add(type)
                when (type) {
                    CNAME -> readName(m, rd, len)?.let(cnames::add)
                    A -> if (rdlen == 4) addrs.add(m.copyOfRange(rd, rd + 4))
                    AAAA -> if (rdlen == 16) addrs.add(m.copyOfRange(rd, rd + 16))
                }
            }
            i = rd + rdlen
        }
        return Info(flags and 0xF, flags and 0x0200 != 0, an, types, cnames, minTtl, ttls.toIntArray(), addrs)
    }

    /** A copy of a cached answer for a new query id, its TTLs lowered by [elapsedSec]. */
    fun refresh(cached: ByteArray, info: Info, id: Int, elapsedSec: Int): ByteArray {
        val out = cached.copyOf()
        put16(out, 0, id)
        if (elapsedSec > 0) for (o in info.ttlOffsets) put32(out, o, (u32(out, o) - elapsedSec).coerceAtLeast(0))
        return out
    }

    fun withId(m: ByteArray, id: Int): ByteArray = m.copyOf().also { put16(it, 0, id) }

    fun skipName(m: ByteArray, start: Int, len: Int): Int {
        var i = start
        while (i < len) {
            val l = m[i].toInt() and 0xFF
            if (l == 0) return i + 1
            if (l and 0xC0 == 0xC0) return i + 2
            i += l + 1
        }
        return len + 1
    }

    fun readName(m: ByteArray, start: Int, len: Int): String? {
        val sb = StringBuilder()
        var i = start
        var jumps = 0
        while (true) {
            if (i >= len) return null
            val l = m[i].toInt() and 0xFF
            when {
                l == 0 -> return sb.toString().lowercase()
                l and 0xC0 == 0xC0 -> {
                    if (i + 1 >= len || ++jumps > 20) return null
                    i = ((l and 0x3F) shl 8) or (m[i + 1].toInt() and 0xFF)
                }
                else -> {
                    if (i + 1 + l > len) return null
                    if (sb.isNotEmpty()) sb.append('.')
                    for (k in 1..l) sb.append(Char(m[i + k].toInt() and 0xFF))
                    i += l + 1
                }
            }
        }
    }

    /** Reverse-lookup names for private, loopback and link-local addresses. */
    fun isPrivateReverse(name: String): Boolean {
        if (name.endsWith(".in-addr.arpa")) {
            val p = name.removeSuffix(".in-addr.arpa").split('.').reversed()
            val a = p.getOrNull(0)?.toIntOrNull() ?: return false
            val b = p.getOrNull(1)?.toIntOrNull()
            return a == 10 || a == 127 || (a == 192 && b == 168) || (a == 172 && b != null && b in 16..31) ||
                (a == 169 && b == 254) || (a == 100 && b != null && b in 64..127)
        }
        if (name.endsWith(".ip6.arpa")) {
            val n = name.removeSuffix(".ip6.arpa").split('.').reversed().joinToString("")
            return n.startsWith("fd") || n.startsWith("fc") || n.startsWith("fe8") || n.startsWith("fe9") ||
                n.startsWith("fea") || n.startsWith("feb") || n == "0".repeat(31) + "1"
        }
        return false
    }

    fun u16(m: ByteArray, o: Int) = ((m[o].toInt() and 0xFF) shl 8) or (m[o + 1].toInt() and 0xFF)
    fun u32(m: ByteArray, o: Int) = (u16(m, o) shl 16) or u16(m, o + 2)
    fun put16(m: ByteArray, o: Int, v: Int) { m[o] = (v shr 8).toByte(); m[o + 1] = v.toByte() }
    fun put32(m: ByteArray, o: Int, v: Int) { put16(m, o, v ushr 16); put16(m, o + 2, v and 0xFFFF) }
}
