package io.github.sparkcyf.voicesipagent.gateway.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdblockEngineTest {
    private fun query(name: String, type: Int = Dns.A, id: Int = 0x1234): ByteArray {
        val qn = Dns.encodeName(name)
        val m = ByteArray(12 + qn.size + 4)
        Dns.put16(m, 0, id); Dns.put16(m, 2, 0x0100); Dns.put16(m, 4, 1)
        System.arraycopy(qn, 0, m, 12, qn.size)
        Dns.put16(m, 12 + qn.size, type); Dns.put16(m, 14 + qn.size, 1)
        return m
    }

    /** Upstream that answers every A query with 1.2.3.4, optionally behind a CNAME. */
    private class FakeUpstream(val cname: String? = null) : Upstream {
        var calls = 0
        override fun query(server: String, packet: ByteArray, timeoutMs: Int): ByteArray {
            calls++
            val q = Dns.parseQuestion(packet)!!
            if (cname == null) return Dns.reply(q, packet, Dns.NOERROR, Dns.A, listOf(byteArrayOf(1, 2, 3, 4)), 300)
            // CNAME record then an A record for the target.
            val base = Dns.reply(q, packet, Dns.NOERROR, Dns.CNAME, listOf(Dns.encodeName(cname)), 300)
            Dns.put16(base, 6, 2)
            val target = Dns.encodeName(cname)
            val a = ByteArray(target.size + 10 + 4)
            System.arraycopy(target, 0, a, 0, target.size)
            Dns.put16(a, target.size, Dns.A); Dns.put16(a, target.size + 2, 1); Dns.put32(a, target.size + 4, 300)
            Dns.put16(a, target.size + 8, 4); a[target.size + 10] = 9
            return base + a
        }
    }

    private fun engine(up: Upstream = FakeUpstream(), lists: String = "", rules: List<DomainRule> = emptyList()): AdblockEngine {
        val g = Gravity.Builder(); lists.lines().forEach { g.addLine(it) }
        return AdblockEngine(up).apply { gravity = g.build(); this.rules = Rules.of(rules) }
    }

    private fun answerA(reply: ByteArray): List<String> = Dns.inspect(reply)!!.addresses.map { it.joinToString(".") { b -> (b.toInt() and 255).toString() } }

    @Test fun gravityBlocksExactNameOnly() {
        val e = engine(lists = "0.0.0.0 ads.example.com\n# comment\n")
        assertEquals(listOf("0.0.0.0"), answerA(e.handle(query("ads.example.com"), 0x7fff.let { query("ads.example.com").size }, "c")!!))
        assertEquals(listOf("1.2.3.4"), answerA(e.handle(query("x.ads.example.com"), query("x.ads.example.com").size, "c")!!))
    }

    @Test fun adblockSyntaxBlocksSubdomains() {
        val e = engine(lists = "||tracker.net^")
        val q = query("a.b.tracker.net")
        assertEquals(listOf("0.0.0.0"), answerA(e.handle(q, q.size, "c")!!))
    }

    @Test fun allowBeatsGravityAndDeny() {
        val e = engine(lists = "ads.example.com", rules = listOf(
            DomainRule(1, "ads.example.com", "allow", "exact"), DomainRule(2, "ads.example.com", "deny", "exact")))
        val q = query("ads.example.com")
        assertEquals(listOf("1.2.3.4"), answerA(e.handle(q, q.size, "c")!!))
    }

    @Test fun regexDenyAndQueryType() {
        val e = engine(rules = listOf(DomainRule(1, "^ad[0-9]+\\.;querytype=A", "deny", "regex")))
        val a = query("ad12.site.com"); val aaaa = query("ad12.site.com", Dns.AAAA)
        assertEquals(listOf("0.0.0.0"), answerA(e.handle(a, a.size, "c")!!))
        assertEquals("FORWARDED", lastStatus(e, aaaa))
    }

    private fun lastStatus(e: AdblockEngine, q: ByteArray): String {
        var st = ""
        e.log = { st = it.status }
        e.handle(q, q.size, "c")
        return st
    }

    @Test fun nxdomainModeAndTtl() {
        val e = engine(lists = "bad.com")
        e.settings = e.settings.copy(blockingMode = "NXDOMAIN")
        val r = e.handle(query("bad.com"), query("bad.com").size, "c")!!
        assertEquals(Dns.NXDOMAIN, Dns.inspect(r)!!.rcode)
    }

    @Test fun cacheServesSecondQueryWithNewId() {
        val up = FakeUpstream()
        val e = engine(up)
        e.handle(query("site.com", id = 1), query("site.com").size, "c")
        val r = e.handle(query("site.com", id = 2), query("site.com").size, "c")!!
        assertEquals(1, up.calls)
        assertEquals(2, Dns.u16(r, 0))
        assertEquals("CACHE", lastStatus(e, query("site.com", id = 3)))
    }

    @Test fun deepCnameInspectionBlocksHiddenTracker() {
        val e = engine(FakeUpstream(cname = "metrics.tracker.io"), lists = "metrics.tracker.io")
        val q = query("innocent.com")
        assertEquals(listOf("0.0.0.0"), answerA(e.handle(q, q.size, "c")!!))
        assertEquals("GRAVITY_CNAME", lastStatus(e, query("innocent2.com").let { query("innocent.com") }))
    }

    @Test fun pausedBlockingForwards() {
        var now = 1_000_000L
        val e = AdblockEngine(FakeUpstream()) { now }.apply {
            gravity = Gravity.Builder().apply { addLine("bad.com") }.build()
        }
        e.setBlocking(false, 30)
        assertFalse(e.blockingActive())
        assertEquals(listOf("1.2.3.4"), answerA(e.handle(query("bad.com"), query("bad.com").size, "c")!!))
        now += 31_000
        assertTrue(e.blockingActive())
    }

    @Test fun specialAnswersAndLocalRecords() {
        val e = engine()
        e.hosts = mapOf("nas.lan" to listOf(byteArrayOf(10, 0, 0, 5)))
        e.selfAddresses = { listOf(byteArrayOf(10, 26, 24, 1)) }
        assertEquals(listOf("10.0.0.5"), answerA(e.handle(query("nas.lan"), query("nas.lan").size, "c")!!))
        assertEquals(listOf("10.26.24.1"), answerA(e.handle(query("pi.hole"), query("pi.hole").size, "c")!!))
        assertEquals(Dns.NXDOMAIN, Dns.inspect(e.handle(query("printer"), query("printer").size, "c")!!)!!.rcode)
        val ptr = query("5.1.168.192.in-addr.arpa", Dns.PTR)
        assertEquals(Dns.NXDOMAIN, Dns.inspect(e.handle(ptr, ptr.size, "c")!!)!!.rcode)
    }

    @Test fun statsCount() {
        val e = engine(lists = "bad.com")
        e.handle(query("bad.com"), query("bad.com").size, "c1")
        e.handle(query("good.com"), query("good.com").size, "c2")
        val s = e.stats.summary()
        assertEquals(2, s.total); assertEquals(1, s.blocked); assertEquals(2, s.totalClients)
        assertEquals("bad.com", e.stats.top(true, 5).first().first)
    }

    @Test fun parsesListFormats() {
        assertEquals("a.com" to false, Gravity.parseLine("0.0.0.0 a.com"))
        assertEquals("a.com" to false, Gravity.parseLine("127.0.0.1\ta.com # comment"))
        assertEquals("a.com" to true, Gravity.parseLine("||a.com^"))
        assertEquals("a.com" to true, Gravity.parseLine("*.a.com"))
        assertNull(Gravity.parseLine("0.0.0.0 localhost"))
        assertNull(Gravity.parseLine("||a.com^\$third-party"))
        assertNull(Gravity.parseLine("example##.ad"))
        assertNotNull(Gravity.parseLine("sub_domain.example.org"))
    }

    @Test fun wildcardRegexHelper() {
        val r = Rules.compile(Rules.wildcard("example.com"))
        assertTrue(r.matches("example.com", Dns.A)); assertTrue(r.matches("x.example.com", Dns.A))
        assertFalse(r.matches("badexample.com", Dns.A))
    }
}
