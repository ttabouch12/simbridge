package io.github.sparkcyf.voicesipagent.app.router

import io.github.sparkcyf.voicesipagent.app.AppLog
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * The SOCKS5 server behind the hotspot tunnel (loopback only). TCP connections and UDP flows are
 * opened from this app to the real internet; anything addressed to port 53 never leaves: it is
 * answered by [dns] (the ad blocker), so devices that hard-code a DNS server are filtered too.
 */
class Socks5Server(private val dns: (ByteArray, Int, String) -> ByteArray?) {
    private var server: ServerSocket? = null
    private val pool: ExecutorService = Executors.newCachedThreadPool { r -> Thread(r, "socks").apply { isDaemon = true } }
    // Bounded: when upstream DNS is slow, drop extra queries rather than answer them too late.
    private val dnsPool: ExecutorService = java.util.concurrent.ThreadPoolExecutor(8, 8, 30, java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.ArrayBlockingQueue(256), { r -> Thread(r, "socks-dns").apply { isDaemon = true } },
        java.util.concurrent.ThreadPoolExecutor.DiscardPolicy())
    val connections = AtomicLong()
    val active = AtomicLong()

    val port: Int get() = server?.localPort ?: 0

    @Synchronized fun start(): Int {
        server?.let { return it.localPort }
        val ss = ServerSocket(0, 256, InetAddress.getByName("127.0.0.1"))
        server = ss
        Thread({
            while (!ss.isClosed) {
                val s = runCatching { ss.accept() }.getOrNull() ?: break
                pool.execute { session(s) }
            }
        }, "socks-accept").apply { isDaemon = true }.start()
        return ss.localPort
    }

    @Synchronized fun stop() {
        runCatching { server?.close() }
        server = null
    }

    private fun session(s: Socket) {
        connections.incrementAndGet(); active.incrementAndGet()
        try {
            s.tcpNoDelay = true
            s.soTimeout = 15_000
            val inp = DataInputStream(s.getInputStream()); val out = DataOutputStream(s.getOutputStream())
            if (inp.readUnsignedByte() != 5) return
            val n = inp.readUnsignedByte(); inp.readFully(ByteArray(n))
            out.write(byteArrayOf(5, 0)); out.flush()
            if (inp.readUnsignedByte() != 5) return
            val cmd = inp.readUnsignedByte(); inp.readUnsignedByte()
            val dst = readAddress(inp) ?: return
            when (cmd) {
                1 -> connect(s, inp, out, dst)
                3 -> udpAssociate(s, inp, out)
                else -> { out.write(byteArrayOf(5, 7, 0, 1, 0, 0, 0, 0, 0, 0)); out.flush() }
            }
        } catch (_: Exception) {
        } finally {
            active.decrementAndGet()
            runCatching { s.close() }
        }
    }

    private fun readAddress(inp: DataInputStream): InetSocketAddress? {
        val host: InetAddress = when (inp.readUnsignedByte()) {
            1 -> InetAddress.getByAddress(ByteArray(4).also { inp.readFully(it) })
            4 -> InetAddress.getByAddress(ByteArray(16).also { inp.readFully(it) })
            3 -> { val l = inp.readUnsignedByte(); InetAddress.getByName(String(ByteArray(l).also { inp.readFully(it) })) }
            else -> return null
        }
        return InetSocketAddress(host, inp.readUnsignedShort())
    }

    private fun reply(out: OutputStream, code: Int) { out.write(byteArrayOf(5, code.toByte(), 0, 1, 0, 0, 0, 0, 0, 0)); out.flush() }

    // Egress only: the proxy must not let a hotspot client pivot to this phone's own services or the LAN behind it (same guard as HttpProxy).
    private fun InetAddress.isInternal() = isLoopbackAddress || isAnyLocalAddress || isLinkLocalAddress ||
        isSiteLocalAddress || isMulticastAddress || io.github.sparkcyf.voicesipagent.sip.LanSourceFilter.isPrivate(this)

    private fun connect(s: Socket, inp: DataInputStream, out: DataOutputStream, dst: InetSocketAddress) {
        if (dst.port == 53) { reply(out, 0); tcpDns(s, inp, out, client(dst)); return }
        if (dst.address.isInternal()) { reply(out, 2); return }  // 2 = connection not allowed by ruleset
        val up = Socket()
        try {
            up.tcpNoDelay = true
            up.receiveBufferSize = 1 shl 20; up.sendBufferSize = 1 shl 20
            up.connect(dst, 10_000)
        } catch (e: Exception) {
            runCatching { up.close() }
            reply(out, if (e is SocketTimeoutException) 6 else 5)
            return
        }
        reply(out, 0)
        // Idle connections end after 5 minutes, like hev's own tcp-read-write-timeout.
        s.soTimeout = 300_000
        up.soTimeout = 300_000
        runCatching { s.receiveBufferSize = 1 shl 20; s.sendBufferSize = 1 shl 20 }
        up.use {
            val back = pool.submit { pipe(up.getInputStream(), s.getOutputStream()); runCatching { s.shutdownOutput() } }
            pipe(inp, up.getOutputStream()); runCatching { up.shutdownOutput() }
            runCatching { back.get(300, java.util.concurrent.TimeUnit.SECONDS) }
            runCatching { s.close() }
        }
    }

    private fun pipe(from: InputStream, to: OutputStream) {
        val buf = ByteArray(128 * 1024)
        try {
            while (true) {
                val n = from.read(buf)
                if (n < 0) break
                to.write(buf, 0, n); to.flush()
            }
        } catch (_: Exception) {}
    }

    /** DNS over TCP (dnsmasq uses it after a truncated answer). */
    private fun tcpDns(s: Socket, inp: DataInputStream, out: DataOutputStream, client: String) {
        s.soTimeout = 30_000
        while (true) {
            val len = try { inp.readUnsignedShort() } catch (_: Exception) { return }
            val q = ByteArray(len); inp.readFully(q)
            val a = dns(q, len, client) ?: return
            out.writeShort(a.size); out.write(a); out.flush()
        }
    }

    /** The tunnel's DNS relay shows up as "hotspot"; a device's own DNS server shows its server. */
    private fun client(dst: InetSocketAddress): String =
        if (dst.address.hostAddress == DNS_IP) "hotspot" else "hotspot (${dst.address.hostAddress})"

    private fun udpAssociate(s: Socket, inp: DataInputStream, out: DataOutputStream) {
        val relay = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
        val outbound = DatagramSocket()
        val peerRef = java.util.concurrent.atomic.AtomicReference<InetSocketAddress?>(null)
        val buf = ByteArray(65_535); val obuf = ByteArray(65_535)
        try {
            val p = relay.localPort
            out.write(byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, (p shr 8).toByte(), p.toByte())); out.flush()
            outbound.soTimeout = 0
            // Answers from the internet back to the tunnel.
            pool.execute {
                val pk = DatagramPacket(obuf, obuf.size)
                while (!outbound.isClosed) {
                    try { outbound.receive(pk) } catch (_: Exception) { break }
                    val to = peerRef.get() ?: continue
                    val wrapped = wrap(pk.address, pk.port, obuf, pk.length)
                    runCatching { relay.send(DatagramPacket(wrapped, wrapped.size, to)) }
                }
            }
            // From the tunnel: unwrap, answer DNS locally, send the rest out.
            pool.execute {
                val pk = DatagramPacket(buf, buf.size)
                while (!relay.isClosed) {
                    try { relay.receive(pk) } catch (_: Exception) { break }
                    if (pk.length < 10 || buf[2].toInt() != 0) continue
                    // Only the tunnel that opened this association may use it.
                    val sender = InetSocketAddress(pk.address, pk.port)
                    if (peerRef.get() == null) peerRef.set(sender) else if (peerRef.get() != sender) continue
                    var o = 3
                    val addr: InetAddress = when (buf[o++].toInt()) {
                        1 -> if (pk.length < o + 6) continue else InetAddress.getByAddress(buf.copyOfRange(o, o + 4)).also { o += 4 }
                        4 -> if (pk.length < o + 18) continue else InetAddress.getByAddress(buf.copyOfRange(o, o + 16)).also { o += 16 }
                        3 -> { val l = buf[o].toInt() and 255; runCatching { InetAddress.getByName(String(buf, o + 1, l)) }.getOrNull().also { o += 1 + l } ?: continue }
                        else -> continue
                    }
                    if (pk.length < o + 2) continue
                    val port = ((buf[o].toInt() and 255) shl 8) or (buf[o + 1].toInt() and 255); o += 2
                    val data = buf.copyOfRange(o, pk.length)
                    if (port == 53) {
                        val from = peerRef.get()!!
                        val who = client(InetSocketAddress(addr, port))
                        dnsPool.execute {
                            val a = runCatching { dns(data, data.size, who) }.getOrNull() ?: return@execute
                            val wrapped = wrap(addr, 53, a, a.size)
                            runCatching { relay.send(DatagramPacket(wrapped, wrapped.size, from)) }
                        }
                    } else {
                        if (!addr.isInternal()) runCatching { outbound.send(DatagramPacket(data, data.size, addr, port)) }
                    }
                }
            }
            // The association lives as long as its TCP connection.
            s.soTimeout = 0
            while (inp.read() >= 0) { /* nothing is sent on it */ }
        } catch (_: Exception) {
        } finally {
            runCatching { relay.close() }; runCatching { outbound.close() }
        }
    }

    private fun wrap(addr: InetAddress, port: Int, data: ByteArray, len: Int): ByteArray {
        val a = addr.address
        val out = ByteArray(4 + a.size + 2 + len)
        out[3] = if (a.size == 4) 1 else 4
        System.arraycopy(a, 0, out, 4, a.size)
        out[4 + a.size] = (port shr 8).toByte(); out[5 + a.size] = port.toByte()
        System.arraycopy(data, 0, out, 6 + a.size, len)
        return out
    }

    companion object {
        const val DNS_IP = "10.77.0.53"
        fun log(msg: String) = AppLog.i("router: $msg")
    }
}
