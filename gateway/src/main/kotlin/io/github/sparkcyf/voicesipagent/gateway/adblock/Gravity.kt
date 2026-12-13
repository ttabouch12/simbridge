package io.github.sparkcyf.voicesipagent.gateway.adblock

/**
 * Domains from the block lists, kept as sorted 64-bit hashes (8 bytes a domain instead of a
 * string), so half a million entries fit in about 4 MB. Plain entries block that exact name, as in
 * Pi-hole; Adblock-style `||example.com^` and `*.example.com` entries also block subdomains.
 */
class Gravity private constructor(private val exact: LongArray, private val wild: LongArray) {
    val size: Int get() = exact.size + wild.size

    fun matches(domain: String): Boolean {
        if (exact.isNotEmpty() && exact.binarySearch(hash(domain)) >= 0) return true
        if (wild.isEmpty()) return false
        var d = domain
        while (true) {
            if (wild.binarySearch(hash(d)) >= 0) return true
            val i = d.indexOf('.')
            if (i < 0) return false
            d = d.substring(i + 1)
        }
    }

    class Builder {
        private var exact = LongArray(1024); private var ne = 0
        private var wild = LongArray(64); private var nw = 0

        /** Adds one list line; returns 1 if it held a domain, 0 for comments/blank, -1 if unusable. */
        fun addLine(line: String): Int {
            val e = parseLine(line) ?: return if (isIgnorable(line)) 0 else -1
            if (e.second) { if (nw == wild.size) wild = wild.copyOf(nw * 2); wild[nw++] = hash(e.first) }
            else { if (ne == exact.size) exact = exact.copyOf(ne * 2); exact[ne++] = hash(e.first) }
            return 1
        }

        fun build(): Gravity = Gravity(sortedUnique(exact, ne), sortedUnique(wild, nw))

        private fun sortedUnique(a: LongArray, n: Int): LongArray {
            if (n == 0) return LongArray(0)
            val s = a.copyOf(n); s.sort()
            var w = 1
            for (r in 1 until n) if (s[r] != s[w - 1]) s[w++] = s[r]
            return s.copyOf(w)
        }
    }

    companion object {
        val EMPTY = Gravity(LongArray(0), LongArray(0))

        private val DOMAIN = Regex("^(?=.{1,253}$)([a-z0-9_]([a-z0-9_-]{0,61}[a-z0-9_])?\\.)+[a-z0-9][a-z0-9-]{0,61}[a-z0-9]$")
        private val SKIP = setOf("localhost", "localhost.localdomain", "local", "broadcasthost", "ip6-localhost",
            "ip6-loopback", "ip6-localnet", "ip6-mcastprefix", "ip6-allnodes", "ip6-allrouters", "ip6-allhosts", "0.0.0.0")
        private val HOST_IPS = setOf("0.0.0.0", "127.0.0.1", "::", "::1", "::0", "0", "255.255.255.255", "fe80::1%lo0", "ff00::0", "ff02::1", "ff02::2", "ff02::3")

        fun isValidDomain(d: String) = DOMAIN.matches(d)

        private fun isIgnorable(raw: String): Boolean {
            val l = raw.trim()
            return l.isEmpty() || l[0] == '#' || l[0] == '!' || l[0] == '[' ||
                l.split(Regex("\\s+")).let { it.size >= 2 && it[0] in HOST_IPS && it[1].lowercase() in SKIP }
        }

        /** (domain, coversSubdomains) for a hosts, plain-domain, wildcard or Adblock line. */
        fun parseLine(raw: String): Pair<String, Boolean>? {
            var l = raw.trim()
            if (l.isEmpty() || l[0] == '#' || l[0] == '!' || l[0] == '[') return null
            l.indexOf(" #").takeIf { it > 0 }?.let { l = l.substring(0, it).trim() }
            l.indexOf('\t').takeIf { it >= 0 }?.let { l = l.replace('\t', ' ') }
            var wildcard = false
            if (l.startsWith("||")) {
                val end = l.indexOf('^').takeIf { it > 2 } ?: return null
                val rest = l.substring(end + 1)
                if (rest.isNotEmpty() && rest != "\$important" && rest != "|") return null
                l = l.substring(2, end); wildcard = true
            } else if (l.startsWith("@@") || l.startsWith("/") || l.contains("##")) {
                return null
            } else {
                val parts = l.split(' ').filter { it.isNotEmpty() }
                l = when {
                    parts.size >= 2 && parts[0] in HOST_IPS -> parts[1]
                    parts.size == 1 -> parts[0]
                    else -> return null
                }
                if (l.startsWith("*.")) { l = l.substring(2); wildcard = true }
            }
            l = l.lowercase().trimEnd('.')
            if (l in SKIP || !isValidDomain(l)) return null
            return l to wildcard
        }

        /** 64-bit FNV-1a: collisions between list entries are vanishingly rare at this size. */
        fun hash(s: String): Long {
            var h = -0x340d631b7bdddcdbL
            for (c in s) { h = h xor c.code.toLong(); h *= 0x100000001b3L }
            return h
        }
    }
}
