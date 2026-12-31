package io.github.sparkcyf.voicesipagent.sip.media

import io.github.sparkcyf.voicesipagent.voice.FrameClockListener
import io.github.sparkcyf.voicesipagent.voice.MediaPort
import io.github.sparkcyf.voicesipagent.voice.PcmFormat
import java.io.Closeable
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketException
import java.security.SecureRandom
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit

data class RtpParams(
    val remote: InetSocketAddress,
    val codec: AudioCodec,
    val payloadType: Int,
    val telephoneEventPt: Int?,
    val sendEnabled: Boolean,
    /** SRTP contexts (null = plain RTP). Kept per call, so re-INVITEs don't reset their state. */
    val srtpTx: SrtpContext? = null,
    val srtpRx: SrtpContext? = null,
)

/**
 * One RTP audio stream (G.711, linear PCM or Opus, + RFC 4733). Clockless: [writeFrame] calls pace the
 * outgoing stream, and [readFrame] drains the jitter buffer, so whoever drives the bridge owns the clock.
 */
class RtpSession(
    val socket: DatagramSocket,
    params: RtpParams,
    opus: OpusFactory? = null,
    private val onDtmf: (Char, Int) -> Unit,
) : MediaPort {
    @Volatile private var params = params
    private val ssrc = SecureRandom().nextInt()
    private var seq = SecureRandom().nextInt(0xffff)
    private var ts = SecureRandom().nextInt().toLong() and 0xffffffffL
    private val frameSamples = params.codec.frameSamples
    private val frameTicks = params.codec.frameTicks
    private val ticksPerMs = params.codec.clockRate / 1000
    override val format: PcmFormat = PcmFormat(params.codec.pcmRate)
    // A call to this phone itself runs over the Bluetooth link (LinkMux), which delivers audio in bursts:
    // 140 ms of buffer instead of 60.
    private val jitter = if (params.remote.address?.isLoopbackAddress == true) JitterBuffer(7, 16, frameSamples, frameTicks / frameSamples)
        else JitterBuffer(frameSamples = frameSamples, ticksPerSample = frameTicks / frameSamples)
    private val sendBuf = ByteArray(12 + 2048 + SrtpContext.TAG_LEN)
    private val dtmfQueue = ConcurrentLinkedQueue<Pair<Char, Int>>()
    private var dtmfTx: DtmfTx? = null
    private var dtmfGapFrames = 0
    private var firstPacket = true

    @Volatile private var closed = false
    private var remoteSsrc: Int? = null
    private val rxDtmf = DtmfRx(params.codec.clockRate / 1000)
    private val opusTx = opus?.takeIf { params.codec == AudioCodec.OPUS }?.let { OpusTx(it) }
    private val opusRx = opus?.takeIf { params.codec == AudioCodec.OPUS }?.let { Renewing(it::decoder) }
    private val rxThread = Thread({
        try { opusRx?.prepare(); receiveLoop() } finally { opusRx?.close() }
    }, "rtp-rx-${socket.localPort}").apply { isDaemon = true; if (opusRx != null) priority = Thread.MAX_PRIORITY }

    @Volatile var packetsSent = 0L
        private set
    @Volatile var packetsReceived = 0L
        private set
    @Volatile var lastReceiveAtMs = 0L
        private set
    /** SRTP packets dropped because their authentication tag didn't verify. */
    @Volatile var authFailures = 0L
        private set

    /** Opus: frames of ours that waited too long for the encoder. */
    val opusLate: Long get() = opusTx?.late ?: 0
    /** Opus: packets refused before they reached the decoder. */
    @Volatile var opusBad = 0L
        private set
    /** Opus: how often the phone's encoder or decoder broke. */
    val opusFailures: Long get() = (opusTx?.failures ?: 0) + (opusRx?.failures ?: 0)

    val localPort: Int get() = socket.localPort
    val jitterUnderruns: Long get() = jitter.underruns
    /** Late or surplus audio dropped to keep the delay down. */
    val jitterDropped: Long get() = jitter.dropped

    fun start() {
        lastReceiveAtMs = System.currentTimeMillis()
        rxThread.start()
        opusTx?.start()
    }

    fun update(newParams: RtpParams) {
        params = newParams
    }

    override val isClockSource: Boolean get() = false
    override fun setClockListener(listener: FrameClockListener?) {}

    override fun readFrame(): ShortArray {
        val out = ShortArray(frameSamples)
        jitter.read(out)
        return out
    }

    fun sendDtmf(digit: Char, durationMs: Int) {
        if (DtmfRx.eventCode(digit) != null) dtmfQueue += digit to durationMs.coerceIn(60, 2000)
    }

    @Synchronized
    override fun writeFrame(frame: ShortArray) {
        if (closed) return
        val p = params
        if (dtmfTx == null && dtmfGapFrames == 0 && p.telephoneEventPt != null) {
            dtmfQueue.poll()?.let { (d, ms) -> dtmfTx = DtmfTx(DtmfRx.eventCode(d)!!, ts, ms * ticksPerMs) }
        }
        val tx = dtmfTx
        if (tx != null && p.telephoneEventPt != null) {
            tx.elapsed += frameTicks
            val ending = tx.elapsed >= tx.totalTicks
            val reps = if (ending) 3 else 1
            repeat(reps) {
                writeHeader(p.telephoneEventPt, marker = tx.first, timestamp = tx.startTs)
                sendBuf[12] = tx.event.toByte()
                sendBuf[13] = ((if (ending) 0x80 else 0) or 10).toByte()
                val dur = minOf(tx.elapsed, 0xffff)
                sendBuf[14] = (dur shr 8).toByte()
                sendBuf[15] = dur.toByte()
                send(16, p)
                tx.first = false
            }
            if (ending) { dtmfTx = null; dtmfGapFrames = 3 }
        } else {
            if (dtmfGapFrames > 0) dtmfGapFrames--
            if (opusTx != null) opusTx.offer(ts, frame) else sendPcm(frame, p)
        }
        ts = (ts + frameTicks) and 0xffffffffL
    }

    private fun sendPcm(frame: ShortArray, p: RtpParams) {
        if (p.codec == AudioCodec.OPUS) return
        writeHeader(p.payloadType, marker = firstPacket, timestamp = ts)
        firstPacket = false
        p.codec.encode(frame, sendBuf, 12)
        send(12 + frame.size * p.codec.bytesPerSample, p)
    }

    /** From the encoder's thread. */
    @Synchronized
    private fun sendOpus(timestamp: Long, data: ByteArray, len: Int) {
        if (closed || len !in 1..OpusPacket.MAX_BYTES) return
        val p = params
        writeHeader(p.payloadType, marker = firstPacket, timestamp = timestamp)
        firstPacket = false
        System.arraycopy(data, 0, sendBuf, 12, len)
        send(12 + len, p)
    }

    /** A lost, late or refused packet leaves a gap, which the jitter buffer plays as silence. */
    private fun receiveOpus(timestamp: Long, buf: ByteArray, off: Int, len: Int) {
        if (!OpusPacket.valid(buf, off, len)) { opusBad++; return }
        opusRx?.use { it.decode(buf, off, len, timestamp) { ts, pcm -> jitter.put(ts, pcm) } }
    }

    private fun writeHeader(pt: Int, marker: Boolean, timestamp: Long) {
        sendBuf[0] = 0x80.toByte()
        sendBuf[1] = ((if (marker) 0x80 else 0) or (pt and 0x7f)).toByte()
        seq = (seq + 1) and 0xffff
        sendBuf[2] = (seq shr 8).toByte(); sendBuf[3] = seq.toByte()
        sendBuf[4] = (timestamp shr 24).toByte(); sendBuf[5] = (timestamp shr 16).toByte()
        sendBuf[6] = (timestamp shr 8).toByte(); sendBuf[7] = timestamp.toByte()
        sendBuf[8] = (ssrc shr 24).toByte(); sendBuf[9] = (ssrc shr 16).toByte()
        sendBuf[10] = (ssrc shr 8).toByte(); sendBuf[11] = ssrc.toByte()
    }

    private fun send(len: Int, p: RtpParams) {
        if (!p.sendEnabled) return
        val out = p.srtpTx?.protect(sendBuf, len) ?: len
        if (out < 0) return
        try {
            socket.send(DatagramPacket(sendBuf, out, p.remote))
            packetsSent++
        } catch (_: Exception) {
            // Transient network errors must not kill the clock thread; RTP timeout handles real loss.
        }
    }

    private fun receiveLoop() {
        val buf = ByteArray(2048)
        val pkt = DatagramPacket(buf, buf.size)
        while (!closed) {
            try {
                pkt.setData(buf, 0, buf.size)
                socket.receive(pkt)
            } catch (e: SocketException) {
                if (closed) return else continue
            } catch (_: Exception) {
                continue
            }
            val p = params
            var len = pkt.length
            if (len < 12 || (buf[0].toInt() and 0xc0) != 0x80) continue
            if (pkt.address != p.remote.address && !isSameHostFallback(pkt.address, p.remote.address)) continue
            if (p.srtpRx != null) {
                len = p.srtpRx.unprotect(buf, len)
                if (len < 0) { authFailures++; continue }   // forged, replayed or corrupted
            }
            val cc = buf[0].toInt() and 0x0f
            val hasExt = (buf[0].toInt() and 0x10) != 0
            val hasPad = (buf[0].toInt() and 0x20) != 0
            var off = 12 + cc * 4
            if (hasExt) {
                if (off + 4 > len) continue
                off += 4 + 4 * (((buf[off + 2].toInt() and 0xff) shl 8) or (buf[off + 3].toInt() and 0xff))
            }
            var end = len
            if (hasPad) end -= buf[len - 1].toInt() and 0xff
            if (off > end) continue
            val pt = buf[1].toInt() and 0x7f
            val timestamp = ((buf[4].toLong() and 0xff) shl 24) or ((buf[5].toLong() and 0xff) shl 16) or
                ((buf[6].toLong() and 0xff) shl 8) or (buf[7].toLong() and 0xff)
            val rssrc = ((buf[8].toInt() and 0xff) shl 24) or ((buf[9].toInt() and 0xff) shl 16) or
                ((buf[10].toInt() and 0xff) shl 8) or (buf[11].toInt() and 0xff)
            if (remoteSsrc != rssrc) {
                if (remoteSsrc != null) jitter.reset()
                remoteSsrc = rssrc
            }
            packetsReceived++
            lastReceiveAtMs = System.currentTimeMillis()
            when {
                pt == p.telephoneEventPt && end - off >= 4 -> rxDtmf.onPacket(timestamp, buf, off).forEach { (d, ms) -> onDtmf(d, ms) }
                (pt == p.payloadType || pt == p.codec.payloadType) && p.codec == AudioCodec.OPUS -> receiveOpus(timestamp, buf, off, end - off)
                pt == p.payloadType || pt == p.codec.payloadType -> jitter.put(timestamp, p.codec.decode(buf, off, end - off))
                else -> AudioCodec.entries.firstOrNull { !it.isDynamic && it.payloadType == pt && it.clockRate == p.codec.clockRate }
                    ?.let { jitter.put(timestamp, it.decode(buf, off, end - off)) }
            }
        }
    }

    private fun isSameHostFallback(a: InetAddress, b: InetAddress) = b.isAnyLocalAddress || a.isLoopbackAddress

    fun close() {
        closed = true
        socket.close()
    }

    /**
     * Encodes on its own thread: the phone's codec may take its time, and the audio clock (which calls
     * [offer]) can't wait for it. When it falls behind, the oldest sound goes. 120 ms may wait: enough for
     * an audio clock that catches up after a hiccup, and still within the other phone's jitter buffer.
     */
    private inner class OpusTx(factory: OpusFactory) {
        private val waiting = ArrayBlockingQueue<Pair<Long, ShortArray>>(6)
        private val encoder = Renewing(factory::encoder)
        @Volatile var late = 0L
            private set
        val failures: Long get() = encoder.failures

        fun start() = Thread(::run, "rtp-opus-${socket.localPort}").apply { isDaemon = true; priority = Thread.MAX_PRIORITY }.start()

        fun offer(timestamp: Long, frame: ShortArray) {
            if (frame.size != frameSamples) return
            val f = timestamp to frame.copyOf()
            while (!waiting.offer(f)) if (waiting.poll() != null) late++
        }

        private fun run() {
            try {
                encoder.prepare()
                // Making it took a few frames' time. Sent now, all at once, they would stay in the other
                // phone's jitter buffer as extra delay for the whole call.
                waiting.clear()
                while (!closed) {
                    val (timestamp, pcm) = waiting.poll(200, TimeUnit.MILLISECONDS) ?: continue
                    // Silence rather than nothing: the other phone hangs up when no audio comes at all.
                    if (!encoder.use { it.encode(pcm, timestamp, ::sendOpus) }) sendOpus(timestamp, OpusPacket.SILENCE, OpusPacket.SILENCE.size)
                }
            } finally { encoder.close() }
        }
    }

    /** One codec for one thread. When it breaks it is closed and made again, at most once a second. */
    private class Renewing<T : Closeable>(private val make: () -> T) {
        private var codec: T? = null
        private var madeAt = 0L
        @Volatile var failures = 0L
            private set

        /** Makes it ahead of the first frame, as that takes a while. */
        fun prepare() { use {} }

        /** False if there is no working codec for this frame. */
        fun use(block: (T) -> Unit): Boolean {
            val now = System.nanoTime()
            if (codec == null && madeAt != 0L && now - madeAt < 1_000_000_000L) return false
            try {
                block(codec ?: run { madeAt = now; make().also { codec = it } })
                return true
            } catch (e: Exception) {
                failures++
                close()
                return false
            }
        }

        fun close() {
            val c = codec ?: return
            codec = null
            try { c.close() } catch (_: Exception) { /* already broken */ }
        }
    }

    private class DtmfTx(val event: Int, val startTs: Long, val totalTicks: Int) {
        var elapsed = 0
        var first = true
    }

    /** RFC 4733 receiver: reports each event once, at its end packet. */
    private class DtmfRx(private val ticksPerMs: Int) {
        private var currentTs = -1L
        private var reportedTs = -1L
        private var currentEvent = -1
        private var currentDuration = 0

        fun onPacket(ts: Long, b: ByteArray, off: Int): List<Pair<Char, Int>> {
            val event = b[off].toInt() and 0xff
            val endBit = (b[off + 1].toInt() and 0x80) != 0
            val duration = ((b[off + 2].toInt() and 0xff) shl 8) or (b[off + 3].toInt() and 0xff)
            val out = ArrayList<Pair<Char, Int>>(2)
            if (ts != currentTs) {
                // A new event began before we saw the previous one's end packets: report it now.
                if (currentTs >= 0 && reportedTs != currentTs) digit(currentEvent)?.let { out += it to maxOf(currentDuration / ticksPerMs, 40) }
                currentTs = ts
                currentEvent = event
            }
            currentDuration = duration
            if (endBit && reportedTs != ts) {
                reportedTs = ts
                digit(event)?.let { out += it to maxOf(duration / ticksPerMs, 40) }
            }
            return out
        }

        companion object {
            private const val CHARS = "0123456789*#ABCD"
            fun digit(event: Int): Char? = CHARS.getOrNull(event)
            fun eventCode(c: Char): Int? = CHARS.indexOf(c.uppercaseChar()).takeIf { it >= 0 }
        }
    }

    companion object {
        /** Binds an even UDP port in [range] on [bindAddress]. */
        fun bindSocket(bindAddress: InetAddress?, range: IntRange = 10000..20000): DatagramSocket {
            val rnd = SecureRandom()
            repeat(50) {
                val port = (range.first + rnd.nextInt((range.last - range.first) / 2) * 2)
                try {
                    return DatagramSocket(InetSocketAddress(bindAddress, port))
                } catch (_: SocketException) {
                }
            }
            throw SocketException("no free RTP port in $range")
        }
    }
}
