package io.github.sparkcyf.voicesipagent.sip

import io.github.sparkcyf.voicesipagent.sip.media.AudioCodec
import io.github.sparkcyf.voicesipagent.sip.media.JitterBuffer
import io.github.sparkcyf.voicesipagent.sip.media.OpusDecoder
import io.github.sparkcyf.voicesipagent.sip.media.OpusEncoder
import io.github.sparkcyf.voicesipagent.sip.media.OpusFactory
import io.github.sparkcyf.voicesipagent.sip.media.OpusPacket
import io.github.sparkcyf.voicesipagent.sip.media.RtpParams
import io.github.sparkcyf.voicesipagent.sip.media.RtpSession
import io.github.sparkcyf.voicesipagent.sip.media.Sdp
import io.github.sparkcyf.voicesipagent.voice.CallLeg
import io.github.sparkcyf.voicesipagent.voice.LegState
import io.github.sparkcyf.voicesipagent.voice.Party
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.KeyManagerFactory
import kotlin.math.abs
import kotlin.random.Random

/**
 * Opus on the Bluetooth link, with a stand-in codec: a well-formed 80-byte packet that carries the frame's
 * first sample. The real codec needs a phone.
 */
class OpusTest {
    private class FakeOpus(override var ready: Boolean = true, val lag: Int = 0) : OpusFactory {
        val open = AtomicInteger()
        val made = AtomicInteger()
        val decoded = AtomicInteger()
        @Volatile var breakEncoder = false
        @Volatile var breakDecoder = false
        @Volatile var encodeMs = 0L

        private abstract inner class Part : java.io.Closeable {
            init { open.incrementAndGet(); made.incrementAndGet() }
            private var closed = false
            override fun close() { if (!closed) open.decrementAndGet(); closed = true }
        }

        override fun encoder(): OpusEncoder = object : Part(), OpusEncoder {
            val held = ArrayDeque<Pair<Long, Short>>()
            override fun encode(pcm: ShortArray, timestamp: Long, out: (Long, ByteArray, Int) -> Unit) {
                if (encodeMs > 0) Thread.sleep(encodeMs)
                if (breakEncoder) throw IllegalStateException("encoder broke")
                held += timestamp to pcm[0]
                while (held.size > lag) held.removeFirst().let { (t, v) -> out(t, packet(v.toInt()), 80) }
            }
        }

        override fun decoder(): OpusDecoder = object : Part(), OpusDecoder {
            override fun decode(data: ByteArray, offset: Int, length: Int, timestamp: Long, out: (Long, ShortArray) -> Unit) {
                if (breakDecoder) throw IllegalStateException("decoder broke")
                decoded.incrementAndGet()
                val v = if (length < 80) 0 else (data[offset + 1].toInt() shl 8) or (data[offset + 2].toInt() and 0xff)
                out(timestamp, ShortArray(320) { v.toShort() })
            }
        }
    }

    private val open = ArrayList<AutoCloseable>()
    @After fun tearDown() { open.reversed().forEach { runCatching { it.close() } } }

    private fun until(ms: Long = 3000, ok: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (ok()) return true; Thread.sleep(10) }
        return ok()
    }

    // ------------------------------------------------------------ packets and SDP

    @Test fun onlyWholePacketsOf20MsAreValid() {
        fun ok(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }.let { OpusPacket.valid(it, 0, it.size) }
        assertTrue(packet(5).let { OpusPacket.valid(it, 0, it.size) })
        assertTrue(OpusPacket.valid(OpusPacket.SILENCE, 0, 3))
        assertTrue("nothing to say: header only", ok(0x48))
        assertTrue("two of 10 ms, same size", ok(0x41, 1, 2, 3, 4))
        assertFalse("two of 10 ms, sizes differ", ok(0x41, 1, 2, 3))
        assertTrue("two of 10 ms, own sizes", ok(0x42, 1, 9, 8, 8))
        assertFalse("first size past the end", ok(0x42, 200, 9))
        assertFalse("size cut off", ok(0x42, 252))
        assertTrue("one of 20 ms, padded", ok(0x4b, 0x41, 2, 7, 0, 0))
        assertFalse("more padding than packet", ok(0x4b, 0x41, 9, 7, 0, 0))
        assertFalse("endless padding", ok(0x4b, 0x41, 255, 255, 255))
        assertFalse("no frames", ok(0x4b, 0))
        assertFalse("count missing", ok(0x4b))
        assertFalse("63 frames", ok(0x4b, 63))
        assertFalse("40 ms", ok(0x50, 1, 2))
        assertFalse("60 ms", ok(0x58, 1, 2))
        assertFalse("two of 20 ms", ok(0x49, 1, 2))
        assertTrue("eight of 2.5 ms", ok(0x83, 8, *IntArray(16)))
        assertFalse(OpusPacket.valid(ByteArray(0), 0, 0))
        assertFalse(OpusPacket.valid(ByteArray(2000) { 0x48 }, 0, 1276))
        assertFalse(OpusPacket.valid(ByteArray(10), 8, 5))
        val rnd = Random(7)
        repeat(200_000) { val b = rnd.nextBytes(rnd.nextInt(0, 40)); OpusPacket.valid(b, 0, b.size) }   // never throws
    }

    @Test fun offerIsRfc7587AndOldPhonesPickTheNextCodec() {
        val text = Sdp.build(1, 1, "10.0.0.2", 4000,
            listOf(AudioCodec.OPUS, AudioCodec.PCMU_16K, AudioCodec.PCMU).map { it.payloadType to it }, 101)
        assertTrue(text, text.contains("m=audio 4000 RTP/AVP 120 119 0 101 102 103\r\n"))
        assertTrue(text, text.contains("a=rtpmap:120 opus/48000/2\r\n"))
        val sdp = Sdp.parse(text)!!
        assertEquals(AudioCodec.OPUS, sdp.firstSupportedCodec(AudioCodec.entries))
        assertEquals("events in the Opus clock", 101, sdp.telephoneEventPt(48000))
        val old = listOf(AudioCodec.L16_16K, AudioCodec.PCMU_16K, AudioCodec.PCMU, AudioCodec.PCMA)
        assertEquals(AudioCodec.PCMU_16K, sdp.firstSupportedCodec(old))
        assertEquals("events in the clock of the codec it took", 102, sdp.telephoneEventPt(16000))
        assertEquals(103, sdp.telephoneEventPt(8000))
        // Without Opus nothing changed.
        assertTrue(Sdp.build(1, 1, "10.0.0.2", 4000, listOf(119 to AudioCodec.PCMU_16K, 0 to AudioCodec.PCMU), 101)
            .contains("RTP/AVP 119 0 101\r\na=rtpmap:119 PCMU/16000\r\na=rtpmap:0 PCMU/8000\r\na=rtpmap:101 telephone-event/16000\r\na=fmtp:101 0-16\r\n"))
        // Opus is always written with two channels; anything else is not it.
        assertEquals(null, AudioCodec.byName("opus", 48000, 1))
        assertEquals(AudioCodec.OPUS, AudioCodec.byName("OPUS", 48000, 2))
    }

    @Test fun jitterBufferCountsA48kClockThroughTheWrap() {
        val jb = JitterBuffer(targetFrames = 1, maxFrames = 6, frameSamples = 320, ticksPerSample = 3)
        val out = ShortArray(320)
        var ts = 0xffffffffL - 1000   // not a multiple of 3, wraps after the second frame
        for (v in 1..5) { if (v != 4) jb.put(ts, ShortArray(320) { v.toShort() }); ts = (ts + 960) and 0xffffffffL }
        for (v in 1..5) {
            assertEquals(v != 4, jb.read(out))
            assertTrue("frame $v", out.all { it.toInt() == if (v == 4) 0 else v })
        }
    }

    // ------------------------------------------------------------ one stream

    private val lo = InetAddress.getByName("127.0.0.1")
    private fun socket() = DatagramSocket(InetSocketAddress(lo, 0)).also { open += it }

    private fun session(opus: OpusFactory?, to: Int, events: MutableList<Pair<Char, Int>> = ArrayList()): RtpSession =
        RtpSession(socket(), RtpParams(InetSocketAddress(lo, to), AudioCodec.OPUS, 120, 101, true), opus) { d, ms -> events += d to ms }
            .also { s -> open += AutoCloseable { s.close() }; s.start(); Thread.sleep(100) }   // the codecs are made first

    private class Rtp(val pt: Int, val seq: Int, val ts: Long, val body: ByteArray)
    private fun DatagramSocket.next(ms: Int = 1000): Rtp {
        soTimeout = ms
        val p = DatagramPacket(ByteArray(2048), 2048); receive(p)
        val b = p.data
        fun u(i: Int) = b[i].toLong() and 0xff
        return Rtp((u(1) and 0x7f).toInt(), ((u(2) shl 8) or u(3)).toInt(), (u(4) shl 24) or (u(5) shl 16) or (u(6) shl 8) or u(7), b.copyOfRange(12, p.length))
    }

    private fun rtp(seq: Int, ts: Long, body: ByteArray, pt: Int = 120) = ByteArray(12 + body.size).also { b ->
        b[0] = 0x80.toByte(); b[1] = pt.toByte(); b[2] = (seq shr 8).toByte(); b[3] = seq.toByte()
        for (i in 0..3) b[4 + i] = (ts shr (24 - 8 * i)).toByte()
        b[11] = 9
        body.copyInto(b, 12)
    }

    @Test fun timestampsRunAt48kAndFollowTheirFrame() {
        for (lag in listOf(0, 1)) {
            val far = socket(); val s = session(FakeOpus(lag = lag), far.localPort)
            for (i in 1..8) { s.writeFrame(ShortArray(320) { (i * 100).toShort() }); Thread.sleep(20) }
            val got = List(8 - lag) { far.next() }
            got.forEachIndexed { i, p ->
                assertEquals(120, p.pt); assertEquals(80, p.body.size)
                assertEquals(960L * i, (p.ts - got[0].ts) and 0xffffffffL)
                assertEquals((got[0].seq + i) and 0xffff, p.seq)
                assertEquals("frame and timestamp stay together (lag $lag)", (i + 1) * 100, (p.body[1].toInt() shl 8) or (p.body[2].toInt() and 0xff))
            }
            assertEquals(16000, s.format.sampleRate)
        }
    }

    @Test fun digitsUseTheOpusClock() {
        val events = CopyOnWriteArrayList<Pair<Char, Int>>()
        val b = socket(); val bPort = b.localPort; b.close()
        val a = session(FakeOpus(), bPort)
        val r = RtpSession(DatagramSocket(InetSocketAddress(lo, bPort)), RtpParams(InetSocketAddress(lo, a.localPort), AudioCodec.OPUS, 120, 101, true),
            FakeOpus()) { d, ms -> events += d to ms }
        open += AutoCloseable { r.close() }; r.start()
        a.sendDtmf('5', 200); a.sendDtmf('#', 100)
        repeat(30) { a.writeFrame(ShortArray(320)); Thread.sleep(5) }
        assertTrue(until { events.size == 2 })
        assertEquals(listOf('5' to 200, '#' to 100), events.toList())
    }

    @Test fun lostBadAndOversizedPacketsAreSilenceOnly() {
        val fake = FakeOpus(); val far = socket(); val s = session(fake, far.localPort)
        fun send(b: ByteArray) = far.send(DatagramPacket(b, b.size, lo, s.localPort))
        for (i in 0 until 12) {
            val ts = 5000L + i * 960
            when (i) {
                3 -> {}                                                  // lost
                5 -> send(rtp(i, ts, ByteArray(1300) { 0x48 }))          // too big
                7 -> send(rtp(i, ts, byteArrayOf(0x4b, 0)))              // malformed
                8 -> send(rtp(i, ts, ByteArray(0)))
                9 -> send(rtp(i, ts, ByteArray(160) { 1 }, pt = 0))      // plain G.711 has no place in this call
                else -> send(rtp(i, ts, packet(1000 + i)))
            }
        }
        assertTrue(until { s.packetsReceived == 11L })
        Thread.sleep(50)
        val heard = List(12) { s.readFrame().also { f -> assertEquals(320, f.size) }[0].toInt() }
        assertEquals(List(12) { if (it in setOf(3, 5, 7, 8, 9)) 0 else 1000 + it }, heard)
        assertEquals("the codec never saw them", 7, fake.decoded.get())
        assertEquals(3L, s.opusBad)
        assertEquals(0L, s.opusFailures)
    }

    @Test fun aBrokenEncoderSendsSilenceAndIsReplaced() {
        val fake = FakeOpus(); val far = socket(); val s = session(fake, far.localPort)
        s.writeFrame(ShortArray(320) { 500 }); assertEquals(80, far.next().body.size)
        fake.breakEncoder = true
        s.writeFrame(ShortArray(320) { 500 }); assertTrue(far.next().body.contentEquals(OpusPacket.SILENCE))
        s.writeFrame(ShortArray(320) { 500 }); assertTrue("still something every 20 ms", far.next().body.contentEquals(OpusPacket.SILENCE))
        fake.breakEncoder = false
        Thread.sleep(1100)
        s.writeFrame(ShortArray(320) { 500 }); assertEquals("a new encoder after a second", 80, far.next().body.size)
        assertTrue(s.opusFailures in 1..2)
    }

    @Test fun aBrokenDecoderIsSilenceAndIsReplaced() {
        val fake = FakeOpus(); val far = socket(); val s = session(fake, far.localPort)
        var seq = 0
        fun send(n: Int) = repeat(n) { val b = rtp(seq, 960L * seq++, packet(700)); far.send(DatagramPacket(b, b.size, lo, s.localPort)) }
        fake.breakDecoder = true
        send(10); assertTrue(until { s.packetsReceived == 10L })
        repeat(5) { assertTrue(s.readFrame().all { it.toInt() == 0 }) }
        assertTrue(s.opusFailures >= 1)
        fake.breakDecoder = false
        Thread.sleep(1100)
        send(10)
        assertTrue(until { s.readFrame()[0].toInt() == 700 })
    }

    @Test fun aSlowEncoderNeverHoldsUpTheAudioClock() {
        val fake = FakeOpus().apply { encodeMs = 300 }
        val s = session(fake, socket().localPort)
        val t = System.nanoTime()
        repeat(20) { s.writeFrame(ShortArray(320)) }
        val ms = (System.nanoTime() - t) / 1_000_000
        assertTrue("20 frames took $ms ms", ms < 150)
        assertTrue("old frames are dropped", s.opusLate in 12..14)
    }

    @Test fun everyCodecIsReleasedWhenTheCallEnds() {
        for (broken in listOf(false, true)) {
            val fake = FakeOpus(); val far = socket(); val s = session(fake, far.localPort)
            assertTrue(until { fake.open.get() == 2 })
            fake.breakEncoder = broken; fake.breakDecoder = broken
            s.writeFrame(ShortArray(320))
            val b = rtp(1, 960, packet(1)); far.send(DatagramPacket(b, b.size, lo, s.localPort))
            assertTrue(until { s.packetsReceived == 1L })
            s.close()
            assertTrue("open: ${fake.open.get()}", until { fake.open.get() == 0 })
        }
    }

    // ------------------------------------------------------------ whole calls

    private val quiet = object : SipLog {
        override fun info(msg: String) {}
        override fun warn(msg: String, t: Throwable?) {}
    }

    private fun gatewayKey(): KeyStore? {
        val f = File.createTempFile("gwkey", ".p12").apply { delete(); deleteOnExit() }
        val keytool = listOf("keytool", "keytool.exe").map { File(System.getProperty("java.home"), "bin/$it") }.firstOrNull { it.exists() } ?: return null
        val p = ProcessBuilder(keytool.path, "-genkeypair", "-alias", "gw", "-keyalg", "EC", "-groupname", "secp256r1",
            "-dname", "CN=test", "-validity", "30", "-storetype", "PKCS12", "-keystore", f.path,
            "-storepass", "changeit", "-keypass", "changeit").redirectErrorStream(true).start()
        p.inputStream.readBytes()
        if (p.waitFor() != 0) return null
        return KeyStore.getInstance("PKCS12").apply { f.inputStream().use { load(it, "changeit".toCharArray()) } }
    }

    /** Stands in for the two ends of [LinkMux]: the phone calls 127.83.0.1, the gateway sees 127.83.1.x. */
    private fun bluetooth(port: Int): Int {
        val l = ServerSocket(0, 4, InetAddress.getByName(LinkMux.HOST)); open += l
        fun copy(a: Socket, b: Socket) = Thread {
            runCatching { a.getInputStream().copyTo(b.getOutputStream()) }; runCatching { a.close() }; runCatching { b.close() }
        }.apply { isDaemon = true }.start()
        Thread {
            while (true) {
                val a = try { l.accept() } catch (_: Exception) { return@Thread }
                val b = Socket(); b.bind(InetSocketAddress("127.83.1.7", 0)); b.connect(InetSocketAddress(lo, port))
                open += a; open += b
                copy(a, b); copy(b, a)
            }
        }.apply { isDaemon = true }.start()
        return l.localPort
    }

    /** One call each way between a gateway and a phone; returns the codec it used. */
    private fun call(gwOpus: FakeOpus?, phOpus: FakeOpus?, overBluetooth: Boolean = true, incoming: Boolean = false): AudioCodec {
        val ks = gatewayKey(); assumeTrue("no keytool", ks != null)
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(ks, "changeit".toCharArray()) }
        val gw = SipUserAgent(SipConfig(
            SipAccount(server = "", username = "gateway", password = ""), localPort = 0, serverMode = true,
            registrarPassword = "s3cret", tls = TlsSettings(TlsPinning.serverContext(kmf.keyManagers), 0), udpEnabled = false,
            srtp = SrtpMode.REQUIRED, opus = gwOpus,
            codecs = listOf(AudioCodec.L16_16K, AudioCodec.PCMU_16K, AudioCodec.PCMU, AudioCodec.PCMA)), quiet)
        val gwLeg = AtomicReference<CallLeg>(); val phLeg = AtomicReference<CallLeg>()
        val digits = CopyOnWriteArrayList<Pair<Char, Int>>()
        val hear = object : CallLeg.Listener {
            override fun onDtmf(leg: CallLeg, digit: Char, durationMs: Int) { digits += digit to durationMs }
        }
        gw.setIncomingCallHandler { leg -> gwLeg.set(leg); leg.addListener(hear); leg.answer() }
        gw.start(); open += AutoCloseable { gw.stop(300) }
        assertTrue(until { gw.tlsPort != null })
        val host = if (overBluetooth) LinkMux.HOST else "127.0.0.1"
        val ph = SipUserAgent(SipConfig(
            SipAccount(host, if (overBluetooth) bluetooth(gw.tlsPort!!) else gw.tlsPort!!, "phone", "s3cret", domain = host), localPort = 0,
            tls = TlsSettings(TlsPinning.clientContext(TlsPinning.fingerprint(ks!!.getCertificate("gw") as X509Certificate)), 0),
            srtp = SrtpMode.REQUIRED, registerExpiresSec = 120, opus = phOpus,
            codecs = listOf(if (overBluetooth) AudioCodec.PCMU_16K else AudioCodec.L16_16K, AudioCodec.PCMU)), quiet)
        ph.setIncomingCallHandler { leg -> phLeg.set(leg); leg.answer() }
        ph.start(); open += AutoCloseable { ph.stop(300) }
        assertTrue(until(5000) { ph.status.ready && gw.registeredPhones == 1 })
        if (incoming) gwLeg.set(gw.dial("phone", Party("+15550001")).also { it.addListener(hear) }) else phLeg.set(ph.dial("4441444", Party(null)))
        assertTrue(until { gwLeg.get()?.state == LegState.CONNECTED && phLeg.get()?.state == LegState.CONNECTED })
        assertTrue(until { gwLeg.get().media != null && phLeg.get().media != null })
        val a = phLeg.get().media!!; val b = gwLeg.get().media!!
        assertEquals(16000, a.format.sampleRate); assertEquals(16000, b.format.sampleRate)
        assertEquals("the SIM call's audio opens at the PCM rate, not the RTP clock", 16000, gw.activeCallRate())
        var up = 0; var down = 0
        for (i in 0 until 40) {
            a.writeFrame(ShortArray(320) { 4000 }); b.writeFrame(ShortArray(320) { -3000 })
            Thread.sleep(10)
            b.readFrame().let { assertEquals(320, it.size); up = maxOf(up, it.maxOf { v -> v.toInt() }) }
            a.readFrame().let { assertEquals(320, it.size); down = minOf(down, it.minOf { v -> v.toInt() }) }
        }
        assertTrue("both ways: $up $down", abs(up - 4000) < 200 && abs(down + 3000) < 200)
        phLeg.get().sendDtmf('7', 120)
        repeat(20) { a.writeFrame(ShortArray(320)); Thread.sleep(5) }
        assertTrue(until { digits.isNotEmpty() })
        assertEquals(listOf('7' to 120), digits.toList())
        val stats = (phLeg.get() as SipCall).mediaStats
        assertTrue(stats, stats.contains("authFail=0"))
        phLeg.get().hangup()
        assertTrue(until { gwLeg.get().state == LegState.ENDED })
        for (f in listOfNotNull(gwOpus, phOpus)) assertTrue("codecs released", until { f.open.get() == 0 })
        assertNotNull(stats)
        return AudioCodec.valueOf(stats.substringBefore(' '))
    }

    @Test fun twoNewPhonesUseOpusOverBluetooth() {
        assertEquals(AudioCodec.OPUS, call(FakeOpus(), FakeOpus()))
        assertEquals(AudioCodec.OPUS, call(FakeOpus(), FakeOpus(), incoming = true))
    }

    @Test fun anOldGatewayOrPhoneGetsPlainHdSound() {
        for (incoming in listOf(false, true)) {
            assertEquals("old gateway", AudioCodec.PCMU_16K, call(null, FakeOpus(), incoming = incoming))
            assertEquals("old main phone", AudioCodec.PCMU_16K, call(FakeOpus(), null, incoming = incoming))
        }
    }

    @Test fun aPhoneWhoseCodecFailedItsTestDoesNotOfferIt() {
        val bad = FakeOpus(ready = false)
        assertEquals(AudioCodec.PCMU_16K, call(FakeOpus(), bad))
        assertEquals(AudioCodec.PCMU_16K, call(bad, FakeOpus(), incoming = true))
        assertEquals("not even made", 0, bad.made.get())
    }

    @Test fun wifiKeepsUncompressedSound() {
        for (incoming in listOf(false, true))
            assertEquals(AudioCodec.L16_16K, call(FakeOpus(), FakeOpus(), overBluetooth = false, incoming = incoming))
    }

    private companion object {
        /** 20 ms of wideband speech, by its header. */
        fun packet(v: Int) = ByteArray(80).also { it[0] = 0x48; it[1] = (v shr 8).toByte(); it[2] = v.toByte() }
    }
}
