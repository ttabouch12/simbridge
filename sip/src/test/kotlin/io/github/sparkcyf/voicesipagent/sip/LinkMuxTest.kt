package io.github.sparkcyf.voicesipagent.sip

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** Both ends on one computer, joined by a TCP connection that stands in for Bluetooth. */
class LinkMuxTest {
    private val lo = InetAddress.getByName("127.0.0.1")   // the main phone
    private val sim = InetAddress.getByName("127.0.0.2")  // the SIM phone
    private val open = ArrayList<AutoCloseable>()
    @After fun tearDown() { open.reversed().forEach { runCatching { it.close() } } }

    private fun pair(ports: Set<Int>, closed: () -> Unit = {}): Pair<LinkMux, LinkMux> {
        val l = ServerSocket(0, 1, lo)
        val a = Socket(lo, l.localPort); val b = l.accept(); l.close()
        val s = LinkMux.server(b.getInputStream(), b.getOutputStream(), ports, sim, closed)
        val c = LinkMux.client(a.getInputStream(), a.getOutputStream(), ports, lo, closed)
        open += s; open += c
        return c to s
    }

    /** An echo server on the "SIM phone" that remembers who connected. */
    private fun echo(peers: MutableList<String> = ArrayList()): ServerSocket {
        val e = ServerSocket(0, 8, sim); open += e
        Thread {
            while (true) {
                val s = try { e.accept() } catch (x: Exception) { return@Thread }
                synchronized(peers) { peers += s.inetAddress.hostAddress }
                Thread { runCatching { s.getInputStream().copyTo(s.getOutputStream()); s.close() } }.apply { isDaemon = true }.start()
            }
        }.apply { isDaemon = true }.start()
        return e
    }

    @Test fun carriesALargeStreamUnchanged() {
        val peers = ArrayList<String>(); val e = echo(peers)
        pair(setOf(e.localPort))
        val sent = Random(1).nextBytes(700_000)
        Socket(LinkMux.HOST, e.localPort).use { s ->
            s.soTimeout = 10_000
            Thread { runCatching { s.getOutputStream().write(sent) } }.start()
            val got = ByteArray(sent.size); var n = 0
            while (n < got.size) { val r = s.getInputStream().read(got, n, got.size - n); if (r < 0) break; n += r }
            assertArrayEquals(sent, got)
        }
        assertTrue(peers.single().startsWith("127.83.1."))
    }

    @Test fun refusesOtherPorts() {
        val secret = echo(); val e = echo()
        // The client offers both, the SIM phone allows one.
        val l = ServerSocket(0, 1, lo); val a = Socket(lo, l.localPort); val b = l.accept(); l.close()
        open += LinkMux.server(b.getInputStream(), b.getOutputStream(), setOf(e.localPort), sim)
        open += LinkMux.client(a.getInputStream(), a.getOutputStream(), setOf(e.localPort, secret.localPort))
        Socket(LinkMux.HOST, secret.localPort).use { s -> s.soTimeout = 5_000; assertEquals(-1, s.getInputStream().read()) }
    }

    @Test fun carriesAudioBothWaysWhileDataFlows() {
        val e = echo(); val (client, server) = pair(setOf(e.localPort))
        val main = DatagramSocket(InetSocketAddress(lo, 20444)); val far = DatagramSocket(InetSocketAddress(sim, 10444))
        open += main; open += far
        client.media(20444, 10444)
        val bulk = Socket(LinkMux.HOST, e.localPort); open += bulk
        Thread { runCatching { while (true) bulk.getOutputStream().write(ByteArray(4096)) } }.apply { isDaemon = true }.start()
        Thread { runCatching { val x = ByteArray(8192); while (true) bulk.getInputStream().read(x) } }.apply { isDaemon = true }.start()
        Thread.sleep(300)
        fun run(from: DatagramSocket, to: DatagramSocket, port: Int, n: Int): Int {
            val got = CountDownLatch(n); to.soTimeout = 2_000
            val t = Thread { runCatching { while (true) { val p = DatagramPacket(ByteArray(2048), 2048); to.receive(p); assertEquals(652, p.length); assertEquals(port, from.localPort.let { p.port }); got.countDown() } } }
            t.isDaemon = true; t.start()
            repeat(n) { from.send(DatagramPacket(ByteArray(652), 652, from.localAddress, to.localPort)); Thread.sleep(5) }
            got.await(3, TimeUnit.SECONDS)
            return n - got.count.toInt()
        }
        // Each side sees the other's own port number as the sender, as on a real network.
        assertTrue(run(main, far, 20444, 100) >= 95)
        assertTrue(run(far, main, 10444, 100) >= 95)
        assertTrue(client.audioCarried >= 95 && server.audioCarried >= 95)
    }

    @Test fun bothEndsCloseTogether() {
        val done = CountDownLatch(2); val (client, server) = pair(setOf(echo().localPort)) { done.countDown() }
        client.close()
        assertTrue(done.await(3, TimeUnit.SECONDS))
        assertTrue(server.isClosed)
    }
}