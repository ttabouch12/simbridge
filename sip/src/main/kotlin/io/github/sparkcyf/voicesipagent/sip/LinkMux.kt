package io.github.sparkcyf.voicesipagent.sip

import java.io.Closeable
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Carries the normal link between the two phones over one byte stream (a Bluetooth connection).
 *
 * The main phone connects to [HOST] on itself; each connection is passed on to the same port on the SIM
 * phone. Call audio (UDP between loopback ports) goes the same way. Everything inside stays as encrypted
 * and authenticated as on Wi-Fi: TLS pinned to the SIM phone's key, SRTP, digest login.
 *
 * Audio is sent before anything else and dropped when it is late, so a text or picture on its way
 * doesn't make a call stutter.
 */
class LinkMux private constructor(
    input: InputStream,
    private val out: OutputStream,
    private val server: Boolean,
    /** Ports on the SIM phone that may be reached. */
    private val ports: Set<Int>,
    /** SIM phone: a loopback address of its own for this connection, so that two phones don't look like one. */
    private val source: InetAddress?,
    private val onClosed: () -> Unit,
    /** This phone, as its own apps see it. Tests run both ends on one computer and give each its own. */
    private val self: InetAddress = LOOPBACK,
) : Closeable {
    private val inp = DataInputStream(input.buffered(8 * 1024))
    private val streams = ConcurrentHashMap<Int, Socket>()
    private val relays = ConcurrentHashMap<Int, DatagramSocket>()
    private val listeners = ArrayList<ServerSocket>()
    private val nextId = AtomicInteger()

    private val lock = Object()
    private val audio = ArrayDeque<ByteArray>()
    private val data = ArrayDeque<ByteArray>()
    @Volatile var isClosed = false; private set

    /** Audio frames thrown away because the connection was too slow for them. */
    @Volatile var audioDropped = 0L; private set
    @Volatile var audioCarried = 0L; private set

    private fun start() {
        thread("mux-tx", ::writeLoop)
        thread("mux-rx", ::readLoop)
        if (!server) for (p in ports) {
            val s = ServerSocket()
            s.reuseAddress = true
            s.receiveBufferSize = WINDOW
            s.bind(InetSocketAddress(LOCAL, p), 4)
            synchronized(listeners) { listeners += s }
            thread("mux-listen-$p") {
                while (!isClosed) {
                    val c = try { s.accept() } catch (e: Exception) { break }
                    val id = nextId.incrementAndGet() and 0xffff
                    streams[id] = c
                    sendData(frame(OPEN, id, p))
                    thread("mux-up-$id") { pump(id, c) }
                }
            }
        }
    }

    /** A call's audio starts: [localPort] here talks to [remotePort] on the other phone. */
    fun media(localPort: Int, remotePort: Int) {
        if (isClosed) return
        relay(remotePort)
        sendData(frame(BIND, localPort, remotePort))
    }

    // ------------------------------------------------------------ writing

    private fun frame(type: Int, a: Int, b: Int, body: ByteArray? = null, len: Int = body?.size ?: 0): ByteArray {
        val f = ByteArray(HEAD + len)
        f[0] = type.toByte()
        f[1] = (a shr 8).toByte(); f[2] = a.toByte()
        f[3] = (b shr 8).toByte(); f[4] = b.toByte()
        f[5] = (len shr 8).toByte(); f[6] = len.toByte()
        if (body != null) System.arraycopy(body, 0, f, HEAD, len)
        return f
    }

    /** Waits while too much is queued, which slows the sender down like a full TCP window. */
    private fun sendData(f: ByteArray) = synchronized(lock) {
        while (!isClosed && data.size >= MAX_DATA) lock.wait(1000)
        data += f
        lock.notifyAll()
    }

    private fun sendAudio(f: ByteArray) = synchronized(lock) {
        while (audio.size >= MAX_AUDIO) { audio.removeFirst(); audioDropped++ }
        audio += f
        audioCarried++
        lock.notifyAll()
    }

    private fun writeLoop() {
        try {
            while (!isClosed) {
                val f = synchronized(lock) {
                    while (!isClosed && audio.isEmpty() && data.isEmpty()) lock.wait()
                    if (isClosed) return
                    (audio.removeFirstOrNull() ?: data.removeFirst()).also { lock.notifyAll() }
                }
                out.write(f)
                out.flush()
            }
        } catch (e: Exception) { /* connection gone */ } finally { close() }
    }

    // ------------------------------------------------------------ reading

    private fun readLoop() {
        try {
            val head = ByteArray(HEAD)
            while (!isClosed) {
                inp.readFully(head)
                fun u16(i: Int) = ((head[i].toInt() and 0xff) shl 8) or (head[i + 1].toInt() and 0xff)
                val a = u16(1); val b = u16(3); val len = u16(5)
                if (len > MAX_BODY) return
                val body = ByteArray(len).also { inp.readFully(it) }
                when (head[0].toInt()) {
                    OPEN -> if (server) open(a, b)
                    DATA -> streams[a]?.let { s -> runCatching { s.getOutputStream().write(body) }.onFailure { drop(a, tell = true) } }
                    CLOSE -> drop(a, tell = false)
                    BIND -> if (a in RTP) relay(a)
                    AUDIO -> if (a in RTP && b in RTP) relay(a)?.let { r -> runCatching { r.send(DatagramPacket(body, len, self, b)) } }
                }
            }
        } catch (e: Exception) { /* connection gone */ } finally { close() }
    }

    private fun open(id: Int, port: Int) {
        if (port !in ports || streams.size >= MAX_STREAMS) { sendData(frame(CLOSE, id, 0)); return }
        val s = Socket()
        val ok = runCatching {
            s.receiveBufferSize = WINDOW
            s.bind(InetSocketAddress(source, 0))
            s.connect(InetSocketAddress(self, port), 3000)
            s.tcpNoDelay = true
        }.isSuccess
        if (!ok) { runCatching { s.close() }; sendData(frame(CLOSE, id, 0)); return }
        streams[id] = s
        thread("mux-up-$id") { pump(id, s) }
    }

    private fun pump(id: Int, s: Socket) {
        val buf = ByteArray(CHUNK)
        try {
            val i = s.getInputStream()
            while (!isClosed) {
                val n = i.read(buf)
                if (n < 0) break
                sendData(frame(DATA, id, 0, buf, n))
            }
        } catch (e: Exception) { /* closed */ }
        drop(id, tell = true)
    }

    private fun drop(id: Int, tell: Boolean) {
        val s = streams.remove(id) ?: return
        runCatching { s.close() }
        if (tell && !isClosed) sendData(frame(CLOSE, id, 0))
    }

    /**
     * Stands in for the other phone's audio port [port] on this phone: what SimBridge sends to it goes
     * across, and what comes from it leaves from here.
     */
    private fun relay(port: Int): DatagramSocket? {
        relays[port]?.let { return it }
        if (port !in RTP) return null
        synchronized(relays) {
            relays[port]?.let { return it }
            if (relays.size >= MAX_RELAYS) relays.keys.firstOrNull()?.let { relays.remove(it)?.close() }
            val s = try { DatagramSocket(InetSocketAddress(self, port)) } catch (e: Exception) { return null }
            relays[port] = s
            thread("mux-rtp-$port") {
                val buf = ByteArray(MAX_BODY); val p = DatagramPacket(buf, buf.size)
                s.soTimeout = 60_000
                try {
                    while (!isClosed) {
                        p.setData(buf, 0, buf.size)
                        s.receive(p)
                        sendAudio(frame(AUDIO, p.port, port, buf, p.length))
                    }
                } catch (e: Exception) { /* closed, or the call ended a minute ago */ }
                relays.remove(port, s); s.close()
            }
            return s
        }
    }

    override fun close() {
        synchronized(lock) { if (isClosed) return; isClosed = true; lock.notifyAll() }
        runCatching { out.close() }; runCatching { inp.close() }
        synchronized(listeners) { listeners.forEach { runCatching { it.close() } } }
        streams.values.forEach { runCatching { it.close() } }; streams.clear()
        relays.values.forEach { it.close() }; relays.clear()
        onClosed()
    }

    private fun thread(name: String, run: () -> Unit) = Thread(run, name).apply { isDaemon = true; start() }

    companion object {
        /** Where the main phone finds the SIM phone while a Bluetooth link is up: an address on itself. */
        const val HOST = "127.83.0.1"
        /** The Bluetooth service the SIM phone offers. */
        const val SERVICE = "5b1d6e2a-83c4-4f0e-9d57-51b81d6e0001"
        /** The SIM phone's speed test, also reachable on this link. */
        const val SPEED_PORT = 5067
        /** Audio ports the main phone uses on this link: apart from the SIM phone's, so both fit on one phone. */
        val CLIENT_RTP = 20002..23998

        private val LOCAL: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 83, 0, 1))
        private val LOOPBACK: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        private val RTP = 10000..23999
        private val sources = AtomicInteger()

        private const val OPEN = 1; private const val DATA = 2; private const val CLOSE = 3
        private const val BIND = 4; private const val AUDIO = 5
        private const val HEAD = 7
        private const val MAX_BODY = 2048
        /** Small pieces, so audio never waits long behind one. */
        private const val CHUNK = 900
        private const val MAX_DATA = 24
        /** Keeps megabytes from piling up in front of a slow connection. */
        private const val WINDOW = 16 * 1024
        /** 240 ms of audio. */
        private const val MAX_AUDIO = 12
        private const val MAX_STREAMS = 8
        private const val MAX_RELAYS = 8

        fun isMuxHost(host: String?) = host?.startsWith("127.83.") == true

        /** Main phone. [ports]: the SIM phone's ports to offer on [HOST]. */
        fun client(input: InputStream, output: OutputStream, ports: Set<Int>, self: InetAddress = LOOPBACK, onClosed: () -> Unit = {}): LinkMux {
            val m = LinkMux(input, output, false, ports, null, onClosed, self)
            try { m.start() } catch (e: Exception) { m.close(); throw e }
            return m
        }

        /** SIM phone. [ports]: the only ports the main phone may reach. */
        fun server(input: InputStream, output: OutputStream, ports: Set<Int>, self: InetAddress = LOOPBACK, onClosed: () -> Unit = {}): LinkMux {
            val n = 2 + sources.getAndIncrement() % 200
            return LinkMux(input, output, true, ports, InetAddress.getByAddress(byteArrayOf(127, 83, 1, n.toByte())), onClosed, self).also { it.start() }
        }
    }
}