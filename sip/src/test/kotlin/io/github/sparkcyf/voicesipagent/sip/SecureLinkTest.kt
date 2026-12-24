package io.github.sparkcyf.voicesipagent.sip

import io.github.sparkcyf.voicesipagent.voice.CallLeg
import io.github.sparkcyf.voicesipagent.voice.LegState
import io.github.sparkcyf.voicesipagent.voice.Party
import io.github.sparkcyf.voicesipagent.voice.VoiceFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.KeyManagerFactory
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Gateway + phone user agents on loopback: pinned TLS, digest on every request, SRTP audio,
 * SIP MESSAGE both ways. Needs `keytool` from the running JDK to make a test key.
 */
class SecureLinkTest {
    private val log = object : SipLog {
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

    private fun gateway(ks: KeyStore, received: MutableList<Pair<String, String>>, legOut: AtomicReference<CallLeg>,
                        codecs: List<io.github.sparkcyf.voicesipagent.sip.media.AudioCodec> = listOf(
                            io.github.sparkcyf.voicesipagent.sip.media.AudioCodec.PCMU),
                        appAccounts: Map<String, String> = emptyMap()): SipUserAgent {
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(ks, "changeit".toCharArray()) }
        val gw = SipUserAgent(SipConfig(
            SipAccount(server = "", username = "gateway", password = ""), localPort = 0, serverMode = true,
            registrarPassword = "s3cret", tls = TlsSettings(TlsPinning.serverContext(kmf.keyManagers), 0),
            udpEnabled = false, srtp = SrtpMode.REQUIRED, codecs = codecs, appAccounts = { appAccounts }), log)
        gw.setIncomingCallHandler { leg -> legOut.set(leg); leg.answer() }
        gw.outgoingMessageHandler = { to, text, meta -> received += to to (text + (meta.ref?.let { "#$it" } ?: "")); true }
        gw.start()
        repeat(50) { if (gw.tlsPort == null) Thread.sleep(20) }
        return gw
    }

    private fun phone(port: Int, pin: String, password: String = "s3cret", user: String = "phone",
                      codecs: List<io.github.sparkcyf.voicesipagent.sip.media.AudioCodec> = listOf(
                          io.github.sparkcyf.voicesipagent.sip.media.AudioCodec.PCMU)): SipUserAgent = SipUserAgent(SipConfig(
        SipAccount("127.0.0.1", port, user, password, domain = "127.0.0.1"), localPort = 0,
        tls = TlsSettings(TlsPinning.clientContext(pin), 0), srtp = SrtpMode.REQUIRED, registerExpiresSec = 120,
        codecs = codecs), log)

    private fun awaitReady(ua: SipUserAgent, ms: Long): Boolean {
        val l = CountDownLatch(1)
        ua.addStatusListener { _, st -> if (st.ready) l.countDown() }
        if (ua.status.ready) return true
        return l.await(ms, TimeUnit.MILLISECONDS)
    }

    @Test
    fun registerTextAndSecureCallOverPinnedTls() {
        val ks = gatewayKey() ?: return   // no keytool: skip
        val pin = TlsPinning.fingerprint(ks.getCertificate("gw") as X509Certificate)
        val texts = CopyOnWriteArrayList<Pair<String, String>>()
        val gwLeg = AtomicReference<CallLeg>()
        val gw = gateway(ks, texts, gwLeg)
        val ph = phone(gw.tlsPort!!, pin)
        val inbox = CopyOnWriteArrayList<String>()
        ph.incomingMessageHandler = { from, name, text, meta ->
            inbox += "$from|$name|$text|${meta.sim}|${meta.gatewayAlert?.id}"
            true
        }
        val phCtl = CopyOnWriteArrayList<String>(); val gwCtl = CopyOnWriteArrayList<String>()
        ph.controlHandler = { j, _ -> phCtl += j }
        gw.controlHandler = { j, _ -> gwCtl += j }
        try {
            ph.start()
            assertTrue("phone registers over TLS", awaitReady(ph, 5000))
            assertTrue("registered TLS connection exposes its actual source address",
                ph.tlsClientLocalAddress?.isLoopbackAddress == true)
            assertTrue(awaitReady(gw, 2000))

            // Text phone -> SIM (challenged, then accepted)
            val code = AtomicInteger(-1); val sent = CountDownLatch(1)
            ph.sendMessageTo("5555", "KALAN", TextMeta(ref = "r1")) { code.set(it ?: 0); sent.countDown() }
            assertTrue(sent.await(5, TimeUnit.SECONDS))
            assertTrue("MESSAGE accepted, got ${code.get()}", code.get() in 200..299)
            assertEquals(listOf("5555" to "KALAN#r1"), texts.toList())

            // Text SIM -> phone
            assertTrue(gw.sendMessage("+905551112233", "merhaba", "Ali", TextMeta(sim = 2)))
            repeat(50) { if (inbox.isEmpty()) Thread.sleep(20) }
            assertEquals("+905551112233|Ali|merhaba|2|null", inbox.firstOrNull())
            assertTrue(gw.sendMessage("gateway", "Power disconnected", "SimBridge Gateway",
                TextMeta(gatewayAlert = GatewayAlertKind.POWER_DISCONNECTED)))
            assertTrue(gw.sendMessage("gateway", "Old alert", "SimBridge Gateway"))
            repeat(50) { if (inbox.size < 3) Thread.sleep(20) }
            assertEquals("gateway|SimBridge Gateway|Power disconnected|null|power-disconnected", inbox.getOrNull(1))
            assertEquals("gateway|SimBridge Gateway|Old alert|null|null", inbox.getOrNull(2))

            // Control messages both ways
            ph.sendControl("""{"op":"status"}""")
            assertTrue(gw.sendControl("""{"op":"missed","from":"123"}"""))
            repeat(100) { if (phCtl.isEmpty() || gwCtl.isEmpty()) Thread.sleep(20) }
            assertEquals(listOf("""{"op":"status"}"""), gwCtl.toList())
            assertEquals(listOf("""{"op":"missed","from":"123"}"""), phCtl.toList())

            // Call phone -> gateway with SRTP audio
            val leg = ph.dial("4441444", Party(null))
            repeat(150) { if (leg.state != LegState.CONNECTED || gwLeg.get()?.state != LegState.CONNECTED) Thread.sleep(20) }
            assertEquals(LegState.CONNECTED, leg.state)
            val g = gwLeg.get(); assertNotNull(g)
            val pm = leg.media!!; val gm = g.media!!
            var peak = 0
            for (i in 0 until 60) {
                val f = ShortArray(VoiceFormat.FRAME_SAMPLES) { k -> (8000 * sin(2 * PI * 440 * (i * 160 + k) / 8000.0)).toInt().toShort() }
                pm.writeFrame(f)
                gm.writeFrame(ShortArray(VoiceFormat.FRAME_SAMPLES))
                Thread.sleep(20)
                for (s in gm.readFrame()) peak = maxOf(peak, abs(s.toInt()))
            }
            assertTrue("audio crossed the SRTP link (peak=$peak)", peak > 3000)
            assertTrue((leg as SipCall).mediaStats, leg.mediaStats.contains("srtp authFail=0"))
            leg.hangup()
            repeat(100) { if (g.state != LegState.ENDED) Thread.sleep(20) }
            assertEquals(LegState.ENDED, g.state)
        } finally {
            ph.stop(500); gw.stop(500)
        }
    }

    @Test
    fun sipAppAccountTextsButCannotSendControlOrUseThePairingPassword() {
        val ks = gatewayKey() ?: return
        val pin = TlsPinning.fingerprint(ks.getCertificate("gw") as X509Certificate)
        val texts = CopyOnWriteArrayList<Pair<String, String>>()
        val gw = gateway(ks, texts, AtomicReference(), appAccounts = mapOf("sipapp-01" to "app-pw"))
        val gwCtl = CopyOnWriteArrayList<String>()
        gw.controlHandler = { j, _ -> gwCtl += j }
        val app = phone(gw.tlsPort!!, pin, password = "app-pw", user = "sipapp-01")
        val masterOnAppName = phone(gw.tlsPort!!, pin, password = "s3cret", user = "sipapp-01")
        try {
            app.start()
            assertTrue("app account registers with its own password", awaitReady(app, 5000))
            val code = AtomicInteger(-1); val sent = CountDownLatch(1)
            app.sendMessageTo("5555", "hi", TextMeta()) { code.set(it ?: 0); sent.countDown() }
            assertTrue(sent.await(5, TimeUnit.SECONDS))
            assertTrue("app may text, got ${code.get()}", code.get() in 200..299)
            app.sendControl("""{"op":"control","action":"hotspot"}""")
            Thread.sleep(600)
            assertTrue("control from an app account is refused", gwCtl.isEmpty())
            app.stop(300)
            masterOnAppName.start()
            assertFalse("an app username only works with its own password", awaitReady(masterOnAppName, 1500))
        } finally {
            app.stop(300); masterOnAppName.stop(300); gw.stop(300)
        }
    }

    @Test
    fun clientRefusesCallsFromCallersNotOnItsList() {
        val ks = gatewayKey() ?: return
        val pin = TlsPinning.fingerprint(ks.getCertificate("gw") as X509Certificate)
        val gw = gateway(ks, CopyOnWriteArrayList(), AtomicReference())
        val rang = AtomicInteger()
        val ph = SipUserAgent(SipConfig(
            SipAccount("127.0.0.1", gw.tlsPort!!, "phone", "s3cret", domain = "127.0.0.1"), localPort = 0,
            tls = TlsSettings(TlsPinning.clientContext(pin), 0), srtp = SrtpMode.REQUIRED, registerExpiresSec = 120,
            codecs = listOf(io.github.sparkcyf.voicesipagent.sip.media.AudioCodec.PCMU),
            allowedCallers = setOf("alice@sip.example.org")), log)
        ph.setIncomingCallHandler { rang.incrementAndGet() }
        try {
            ph.start()
            assertTrue(awaitReady(ph, 5000))
            assertTrue(awaitReady(gw, 2000))
            val leg = gw.dial("phone", Party("alice", "Alice"))
            repeat(150) { if (leg.state != LegState.ENDED) Thread.sleep(20) }
            assertEquals(LegState.ENDED, leg.state)
            assertEquals("a caller not on the list never rings", 0, rang.get())
        } finally {
            ph.stop(300); gw.stop(300)
        }
    }

    @Test
    fun wrongPinOrPasswordNeverRegisters() {
        val ks = gatewayKey() ?: return
        val pin = TlsPinning.fingerprint(ks.getCertificate("gw") as X509Certificate)
        val gw = gateway(ks, CopyOnWriteArrayList(), AtomicReference())
        val impostorPin = pin.reversed()
        val a = phone(gw.tlsPort!!, impostorPin)
        val b = phone(gw.tlsPort!!, pin, password = "wrong")
        try {
            a.start(); b.start()
            assertFalse("pinned TLS rejects another key", awaitReady(a, 2500))
            assertFalse("bad password rejected", awaitReady(b, 500))
            assertFalse(gw.status.ready)
        } finally {
            a.stop(300); b.stop(300); gw.stop(300)
        }
    }

    @Test
    fun forgedUdpInviteAndMessageFromRegisteredAddressAreChallengedNotExecuted() {
        val texts = CopyOnWriteArrayList<Pair<String, String>>()
        val calls = AtomicInteger()
        val gw = SipUserAgent(SipConfig(SipAccount(server = "", username = "gateway", password = ""), localPort = 0,
            serverMode = true, registrarPassword = "s3cret"), log)
        gw.setIncomingCallHandler { calls.incrementAndGet() }
        gw.outgoingMessageHandler = { to, text, _ -> texts += to to text; true }
        gw.start()
        repeat(50) { if (gw.udpPort == null) Thread.sleep(20) }
        val ph = SipUserAgent(SipConfig(SipAccount("127.0.0.1", gw.udpPort!!, "phone", "s3cret", domain = "127.0.0.1"),
            localPort = 0, registerExpiresSec = 120), log)
        java.net.DatagramSocket(0, java.net.InetAddress.getLoopbackAddress()).use { attacker ->
            try {
                ph.start()
                assertTrue(awaitReady(ph, 5000))
                // Same source IP as the registered phone (loopback), no credentials.
                attacker.soTimeout = 2000
                fun forge(method: String, body: String, ctype: String): Int {
                    val msg = "$method sip:900123@127.0.0.1 SIP/2.0\r\n" +
                        "Via: SIP/2.0/UDP 127.0.0.1:${attacker.localPort};branch=z9hG4bK${method}x1\r\n" +
                        "From: <sip:phone@127.0.0.1>;tag=evil\r\nTo: <sip:900123@127.0.0.1>\r\n" +
                        "Call-ID: forged-$method\r\nCSeq: 1 $method\r\nMax-Forwards: 70\r\n" +
                        "Contact: <sip:phone@127.0.0.1:${attacker.localPort}>\r\nContent-Type: $ctype\r\n" +
                        "Content-Length: ${body.toByteArray().size}\r\n\r\n$body"
                    val b = msg.toByteArray()
                    attacker.send(java.net.DatagramPacket(b, b.size, java.net.InetSocketAddress("127.0.0.1", gw.udpPort!!)))
                    val buf = ByteArray(4096); val pkt = java.net.DatagramPacket(buf, buf.size)
                    while (true) {
                        attacker.receive(pkt)
                        val r = SipParser.parse(buf, pkt.length) as? SipResponse ?: continue
                        if (r.code >= 200) return r.code
                    }
                }
                assertEquals(401, forge("MESSAGE", "premium sms", "text/plain"))
                val sdp = io.github.sparkcyf.voicesipagent.sip.media.Sdp.build(1, 1, "127.0.0.1", 40000,
                    listOf(0 to io.github.sparkcyf.voicesipagent.sip.media.AudioCodec.PCMU), 101)
                assertEquals(401, forge("INVITE", sdp, "application/sdp"))
                Thread.sleep(200)
                assertEquals(0, texts.size)
                assertEquals(0, calls.get())
            } finally {
                ph.stop(300); gw.stop(300)
            }
        }
    }

    @Test
    fun hdVoiceNegotiatesL16At16kAndCarriesAudio() {
        val ks = gatewayKey() ?: return
        val pin = TlsPinning.fingerprint(ks.getCertificate("gw") as X509Certificate)
        val hd = listOf(io.github.sparkcyf.voicesipagent.sip.media.AudioCodec.L16_16K,
            io.github.sparkcyf.voicesipagent.sip.media.AudioCodec.PCMU)
        val gwLeg = AtomicReference<CallLeg>()
        val gw = gateway(ks, CopyOnWriteArrayList(), gwLeg, hd)
        val ph = phone(gw.tlsPort!!, pin, codecs = hd)
        try {
            ph.start()
            assertTrue(awaitReady(ph, 5000))
            val leg = ph.dial("4441444", Party(null))
            repeat(150) { if (leg.state != LegState.CONNECTED || gwLeg.get()?.state != LegState.CONNECTED) Thread.sleep(20) }
            val pm = leg.media!!; val gm = gwLeg.get().media!!
            assertEquals(16000, pm.format.sampleRate)
            assertEquals(16000, gm.format.sampleRate)
            assertEquals(16000, gw.activeCallRate())
            var peak = 0
            for (i in 0 until 60) {
                val f = ShortArray(320) { k -> (9000 * sin(2 * PI * 3000 * (i * 320 + k) / 16000.0)).toInt().toShort() }
                pm.writeFrame(f); gm.writeFrame(ShortArray(320))
                Thread.sleep(20)
                val r = gm.readFrame(); assertEquals(320, r.size)
                for (s in r) peak = maxOf(peak, abs(s.toInt()))
            }
            // A 3 kHz tone can't survive 8 kHz G.711 band-limiting this cleanly; L16 carries it exactly.
            assertTrue("3 kHz tone over HD voice (peak=$peak)", peak > 8000)
            leg.hangup()
        } finally {
            ph.stop(500); gw.stop(500)
        }
    }

    @Test
    fun incomingCallRingsEveryPhoneAndFirstAnswerWins() {
        val ks = gatewayKey() ?: return
        val pin = TlsPinning.fingerprint(ks.getCertificate("gw") as X509Certificate)
        val gw = gateway(ks, CopyOnWriteArrayList(), AtomicReference())
        val a = phone(gw.tlsPort!!, pin, user = "phone-aaaa")
        val b = phone(gw.tlsPort!!, pin, user = "phone-bbbb")
        val legA = AtomicReference<CallLeg>(); val legB = AtomicReference<CallLeg>()
        a.setIncomingCallHandler { legA.set(it); it.ring() }
        b.setIncomingCallHandler { legB.set(it); it.ring() }
        val inboxA = CopyOnWriteArrayList<String>(); val inboxB = CopyOnWriteArrayList<String>()
        a.incomingMessageHandler = { _, _, t, _ -> inboxA += t; true }
        b.incomingMessageHandler = { _, _, t, _ -> inboxB += t; true }
        try {
            a.start(); b.start()
            assertTrue(awaitReady(a, 5000)); assertTrue(awaitReady(b, 5000))
            repeat(50) { if (gw.registeredPhones < 2) Thread.sleep(20) }
            assertEquals(2, gw.registeredPhones)

            assertTrue(gw.sendMessage("123", "both", null))
            repeat(100) { if (inboxA.isEmpty() || inboxB.isEmpty()) Thread.sleep(20) }
            assertEquals(listOf("both"), inboxA.toList()); assertEquals(listOf("both"), inboxB.toList())

            val call = gw.dial("phone", Party("+15550001"))
            repeat(100) { if (legA.get() == null || legB.get() == null) Thread.sleep(20) }
            assertNotNull("phone A rang", legA.get()); assertNotNull("phone B rang", legB.get())
            repeat(50) { if (call.state != LegState.RINGING) Thread.sleep(20) }
            assertEquals(LegState.RINGING, call.state)
            legB.get().answer()
            repeat(150) { if (call.state != LegState.CONNECTED || legA.get().state != LegState.ENDED) Thread.sleep(20) }
            assertEquals(LegState.CONNECTED, call.state)
            assertEquals(LegState.ENDED, legA.get().state)
            assertEquals(io.github.sparkcyf.voicesipagent.voice.HangupCause.ANSWERED_ELSEWHERE, legA.get().endCause)

            // Audio flows between the gateway and the phone that answered.
            val gm = call.media!!; val bm = legB.get().media!!
            var peak = 0
            for (i in 0 until 50) {
                gm.writeFrame(ShortArray(VoiceFormat.FRAME_SAMPLES) { k -> (8000 * sin(2 * PI * 440 * (i * 160 + k) / 8000.0)).toInt().toShort() })
                bm.writeFrame(ShortArray(VoiceFormat.FRAME_SAMPLES))
                Thread.sleep(20)
                for (s in bm.readFrame()) peak = maxOf(peak, abs(s.toInt()))
            }
            assertTrue("audio reached the answering phone (peak=$peak)", peak > 3000)
            legB.get().hangup()
            repeat(100) { if (call.state != LegState.ENDED) Thread.sleep(20) }
            assertEquals(LegState.ENDED, call.state)

            // A phone that disconnects is dropped at once, and texts report whether anyone got them.
            val delivered = java.util.concurrent.LinkedBlockingQueue<Boolean>()
            assertTrue(gw.sendMessage("1", "hi", null) { delivered.put(it) })
            assertEquals(true, delivered.poll(5, TimeUnit.SECONDS))
            a.stop(500)
            repeat(100) { if (gw.registeredPhones != 1) Thread.sleep(20) }
            assertEquals(1, gw.registeredPhones)
        } finally {
            a.stop(500); b.stop(500); gw.stop(500)
        }
    }

    /** A restarted gateway must take over its port: the old listener kept it, with the old key. */
    @Test
    fun restartReleasesThePortEveryTime() {
        val ks = gatewayKey() ?: return
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(ks, "changeit".toCharArray()) }
        val port = java.net.ServerSocket(0).use { it.localPort }
        repeat(15) { i ->
            val gw = SipUserAgent(SipConfig(SipAccount(server = "", username = "gateway", password = ""), localPort = 0, serverMode = true,
                registrarPassword = "s3cret", tls = TlsSettings(TlsPinning.serverContext(kmf.keyManagers), port), udpEnabled = false), log)
            gw.start()
            repeat(100) { if (gw.tlsPort == null) Thread.sleep(20) }
            assertEquals("start $i", port, gw.tlsPort)
            gw.stop(500)
            assertTrue("port still open after stop $i", runCatching { java.net.Socket("127.0.0.1", port).close() }.isFailure)
        }
    }

    /** A call that rings longer than the 32 s "no reaction" limit keeps ringing, and hanging up reaches the other side. */
    @Test
    fun longRingingIsNotCut() {
        val ks = gatewayKey() ?: return
        val leg = AtomicReference<CallLeg>()
        val gw = gateway(ks, CopyOnWriteArrayList(), leg)
        gw.setIncomingCallHandler { l -> leg.set(l); l.ring() }
        val ph = phone(gw.tlsPort!!, TlsPinning.fingerprint(ks.getCertificate("gw") as X509Certificate))
        try {
            ph.start()
            assertTrue(awaitReady(ph, 5_000))
            val out = ph.dial("5551234", Party(null))
            Thread.sleep(TX_TIMEOUT + 1_500)
            assertEquals(LegState.RINGING, out.state)
            assertEquals(LegState.RINGING, leg.get().state)
            out.hangup(io.github.sparkcyf.voicesipagent.voice.HangupCause.CANCELLED)
            repeat(50) { if (leg.get().state != LegState.ENDED) Thread.sleep(20) }
            assertEquals(LegState.ENDED, leg.get().state)
        } finally { ph.stop(500); gw.stop(500) }
    }

    /** A call that comes in while the phone is away rings once the phone is back. */
    @Test
    fun ringingCallReachesAPhoneThatConnectsLate() {
        val ks = gatewayKey() ?: return
        val gw = gateway(ks, CopyOnWriteArrayList(), AtomicReference())
        val ph = phone(gw.tlsPort!!, TlsPinning.fingerprint(ks.getCertificate("gw") as X509Certificate))
        val got = CopyOnWriteArrayList<CallLeg>()
        ph.setIncomingCallHandler { l -> got += l; l.ring() }
        try {
            val out = gw.dial("phone", Party("5551234"))
            Thread.sleep(500)
            assertEquals(LegState.PROCEEDING, out.state)
            ph.start()
            assertTrue(awaitReady(ph, 5_000))
            repeat(100) { if (out.state != LegState.RINGING) Thread.sleep(20) }
            assertEquals(LegState.RINGING, out.state)
            assertEquals("5551234", got.single().remote.number)
            ph.refreshRegistration()   // a refresh must not ring it twice
            Thread.sleep(700)
            assertEquals(1, got.size)
            got.single().answer()
            repeat(100) { if (out.state != LegState.CONNECTED) Thread.sleep(20) }
            assertEquals(LegState.CONNECTED, out.state)
            out.hangup()
            repeat(100) { if (got.single().state != LegState.ENDED) Thread.sleep(20) }
            assertEquals(LegState.ENDED, got.single().state)
        } finally { ph.stop(500); gw.stop(500) }
    }

    @Test
    fun callWithNoPhoneEnds() {
        val ks = gatewayKey() ?: return
        val gw = gateway(ks, CopyOnWriteArrayList(), AtomicReference())
        try {
            val out = gw.dial("phone", Party("5551234"))
            Thread.sleep(TX_TIMEOUT + 1_000)
            assertEquals(LegState.ENDED, out.state)
        } finally { gw.stop(500) }
    }
}
