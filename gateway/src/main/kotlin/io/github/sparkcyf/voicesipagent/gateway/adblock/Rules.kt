package io.github.sparkcyf.voicesipagent.gateway.adblock

/** One allow/deny entry as the user typed it (Pi-hole's "domains" table). */
data class DomainRule(
    val id: Long,
    val domain: String,
    val type: String,   // "allow" | "deny"
    val kind: String,   // "exact" | "regex"
    val comment: String = "",
    val enabled: Boolean = true,
    val added: Long = System.currentTimeMillis() / 1000,
)

/**
 * Compiled allow/deny rules. Regexes follow Pi-hole: case-insensitive search anywhere in the name,
 * optionally followed by `;querytype=A` (or `;querytype=!A,AAAA`) to apply only to those types.
 */
class Rules private constructor(
    private val allowExact: Set<String>, private val denyExact: Set<String>,
    private val allowRegex: List<Compiled>, private val denyRegex: List<Compiled>,
) {
    class Compiled(val source: String, val regex: Regex, val types: Set<Int>?, val invertTypes: Boolean) {
        fun matches(domain: String, type: Int): Boolean {
            if (types != null && (type in types) == invertTypes) return false
            return regex.containsMatchIn(domain)
        }
    }

    fun allowed(domain: String, type: Int): Boolean = domain in allowExact || allowRegex.any { it.matches(domain, type) }
    fun deniedExact(domain: String): Boolean = domain in denyExact
    fun deniedRegex(domain: String, type: Int): Compiled? = denyRegex.firstOrNull { it.matches(domain, type) }

    /** Rules that match [domain], for the search tool. */
    fun matching(domain: String, type: Int = Dns.A): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        if (domain in allowExact) out += "allow/exact" to domain
        if (domain in denyExact) out += "deny/exact" to domain
        allowRegex.filter { it.matches(domain, type) }.forEach { out += "allow/regex" to it.source }
        denyRegex.filter { it.matches(domain, type) }.forEach { out += "deny/regex" to it.source }
        return out
    }

    companion object {
        val EMPTY = Rules(emptySet(), emptySet(), emptyList(), emptyList())

        private val TYPE_NUMBERS = mapOf("A" to Dns.A, "AAAA" to Dns.AAAA, "ANY" to Dns.ANY, "SRV" to Dns.SRV,
            "SOA" to Dns.SOA, "PTR" to Dns.PTR, "TXT" to Dns.TXT, "NS" to Dns.NS, "MX" to Dns.MX,
            "CNAME" to Dns.CNAME, "SVCB" to Dns.SVCB, "HTTPS" to Dns.HTTPS)

        /** Throws IllegalArgumentException with a readable message for a bad pattern. */
        fun compile(pattern: String): Compiled {
            var p = pattern; var types: Set<Int>? = null; var invert = false
            val opt = p.indexOf(";querytype=")
            if (opt >= 0) {
                var spec = p.substring(opt + ";querytype=".length)
                p = p.substring(0, opt)
                if (spec.startsWith("!")) { invert = true; spec = spec.substring(1) }
                types = spec.split(',').map { t -> TYPE_NUMBERS[t.trim().uppercase()] ?: throw IllegalArgumentException("unknown query type $t") }.toSet()
            }
            val rx = try { Regex(p, RegexOption.IGNORE_CASE) } catch (e: Exception) {
                throw IllegalArgumentException("invalid regex: ${e.message?.lineSequence()?.firstOrNull()}")
            }
            return Compiled(pattern, rx, types, invert)
        }

        fun of(list: List<DomainRule>): Rules {
            val on = list.filter { it.enabled }
            fun exact(t: String) = on.filter { it.type == t && it.kind == "exact" }.map { it.domain.lowercase() }.toHashSet()
            fun regex(t: String) = on.filter { it.type == t && it.kind == "regex" }.mapNotNull { runCatching { compile(it.domain) }.getOrNull() }
            return Rules(exact("allow"), exact("deny"), regex("allow"), regex("deny"))
        }

        fun wildcard(domain: String) = "(\\.|^)" + domain.lowercase().replace(".", "\\.") + "$"
    }
}
