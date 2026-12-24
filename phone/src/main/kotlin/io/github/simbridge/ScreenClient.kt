package io.github.simbridge

import android.media.MediaCodec
import android.media.MediaFormat
import android.view.Surface
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.Executors

/** Live numbers of the remote screen: pictures in the last second and round trip in ms (-1 = not known). */
data class ScreenStats(val fps: Int, val ping: Int)

/**
 * Receives the SIM phone's live screen (H.264, decoded by the hardware decoder straight onto
 * [surface]) and sends touches and keys back on the same encrypted socket. See the gateway's
 * ScreenStream for the protocol. Callbacks come from background threads.
 */
class ScreenClient(
    private val host: String,
    private val offer: ScreenOffer,
    private val surface: Surface,
    /** Size of the SIM phone's screen; again whenever it is turned. */
    private val onSize: (realW: Int, realH: Int) -> Unit,
    private val onEnd: (String?) -> Unit,
    /** Text copied on the SIM phone (shared clipboard). */
    private val onClip: (String) -> Unit = {},
    private val onStats: (ScreenStats) -> Unit = {},
    /** The first picture is on screen. */
    private val onPicture: () -> Unit = {},
) {
    private val writer = Executors.newSingleThreadExecutor()
    @Volatile private var socket: Socket? = null
    @Volatile private var out: java.io.DataOutputStream? = null
    @Volatile private var up: GcmFrames? = null
    @Volatile private var closed = false
    @Volatile private var recorder: ScreenRecorder? = null
    @Volatile private var frames = 0
    /** 2 and up: several fingers, mouse wheel, status bar and rotation (older gateways: one finger). */
    @Volatile var protocol = 1
        private set

    fun start() = Thread({ run() }, "screen-client").apply { isDaemon = true; start() }

    /** One command, see the gateway's readInput. */
    fun send(line: String) {
        if (closed) return
        val at = line.toByteArray()
        runCatching { writer.execute { runCatching { out?.let { o -> up?.write(o, at) } } } }
    }

    fun close() {
        closed = true
        runCatching { socket?.close() }
        writer.shutdown()
    }

    /** Records the picture to a file until [stopRecording]; asks for a key frame so it starts at once. */
    fun startRecording(r: ScreenRecorder) { recorder = r; send("i") }
    fun stopRecording() { val r = recorder; recorder = null; r?.finish() }

    private fun run() {
        var decoder: Decoder? = null
        try {
            val key = hex(offer.key)
            // Retry briefly: the gateway opens the port right before it answers.
            val s = (1..5).firstNotNullOfOrNull { i ->
                if (closed) return
                runCatching { Socket().apply { tcpNoDelay = true; connect(InetSocketAddress(host, offer.port), 3000) } }
                    .getOrElse { Thread.sleep(200L * i); null }
            } ?: throw IllegalStateException("could not reach the SIM phone")
            socket = s
            if (closed) return
            s.getOutputStream().apply { write(MessageDigest.getInstance("SHA-256").digest(key).copyOf(16)); flush() }
            up = GcmFrames(key, hex(offer.ivUp))
            out = java.io.DataOutputStream(java.io.BufferedOutputStream(s.getOutputStream()))
            val down = GcmFrames(key, hex(offer.ivDown))
            val inp = DataInputStream(java.io.BufferedInputStream(s.getInputStream(), 64 * 1024))
            val head = java.nio.ByteBuffer.wrap(down.read(inp))
            val realW = head.int; val realH = head.int; var vw = head.int; var vh = head.int
            if (head.remaining() >= 4) protocol = head.int
            onSize(realW, realH)
            decoder = Decoder(vw, vh)
            Thread({ stats() }, "screen-stats").apply { isDaemon = true; start() }
            while (!closed) {
                val frame = down.read(inp)
                val data = frame.copyOfRange(1, frame.size)
                when (frame[0].toInt()) {
                    VIDEO -> { recorder?.let { r -> runCatching { r.add(data, vw, vh) }.onFailure { stopRecording() } }; decoder!!.feed(data) }
                    AUDIO -> play(data)
                    CLIP -> onClip(String(data, Charsets.UTF_8))
                    SIZE -> {
                        // A video file has one size: a recording ends when the screen is turned.
                        stopRecording()
                        val b = java.nio.ByteBuffer.wrap(data)
                        val w = b.int; val h = b.int
                        decoder!!.release()
                        onSize(w, h)
                        vw = b.int; vh = b.int
                        decoder = Decoder(vw, vh)
                    }
                    PONG -> String(data).toLongOrNull()?.let { ping = ((System.nanoTime() - it) / 1_000_000).toInt() }
                }
            }
            onEnd(null)
        } catch (t: Throwable) {
            onEnd(if (closed) null else t.message ?: "stream ended")
        } finally {
            stopRecording()
            decoder?.release()
            runCatching { track?.release() }
            runCatching { socket?.close() }
        }
    }

    @Volatile private var ping = -1

    private fun stats() {
        while (!closed && socket?.isClosed == false) {
            val before = frames
            if (protocol >= 2) send("q ${System.nanoTime()}")
            try { Thread.sleep(1000) } catch (_: InterruptedException) { return }
            onStats(ScreenStats(frames - before, ping))
        }
    }

    /** Hardware decoder with its own output thread, so each picture shows as soon as it is ready. */
    private inner class Decoder(vw: Int, vh: Int) {
        private val c = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        @Volatile private var running = true
        private val drain = Thread({
            val info = MediaCodec.BufferInfo()
            while (running) runCatching {
                val o = c.dequeueOutputBuffer(info, 100_000)
                if (o >= 0) { c.releaseOutputBuffer(o, true); if (frames++ == 0) onPicture() }
            }.onFailure { running = false }
        }, "screen-draw").apply { isDaemon = true }

        init {
            try {
                c.configure(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, vw, vh).apply {
                    setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                }, surface, null, 0)
                c.start()
            } catch (t: Throwable) { c.release(); throw t }
            drain.start()
        }

        fun feed(nal: ByteArray) {
            val type = if (nal.size > 4) nal[4].toInt() and 0x1f else 0
            val flags = if (type == 7 || type == 8) MediaCodec.BUFFER_FLAG_CODEC_CONFIG else 0
            // Wait for a free buffer instead of dropping: a lost frame smears until the next key frame.
            var i = -1
            var tries = 0
            while (i < 0 && !closed) {
                i = c.dequeueInputBuffer(50_000)
                if (i < 0 && ++tries > 40) throw IllegalStateException("the video decoder stopped")
            }
            if (i < 0) return
            c.getInputBuffer(i)!!.apply { clear(); put(nal) }
            c.queueInputBuffer(i, 0, nal.size, System.nanoTime() / 1000, flags)
        }

        fun release() {
            running = false
            runCatching { drain.join(500) }
            runCatching { c.stop() }; runCatching { c.release() }
        }
    }

    private companion object {
        const val VIDEO = 0; const val AUDIO = 1; const val CLIP = 2; const val SIZE = 3; const val PONG = 4
    }

    private var track: android.media.AudioTrack? = null

    /** Phone sound: 48 kHz stereo PCM, played as it arrives. */
    private fun play(pcm: ByteArray) {
        val t = track ?: android.media.AudioTrack.Builder()
            .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_UNKNOWN).build())
            .setAudioFormat(android.media.AudioFormat.Builder().setSampleRate(48_000)
                .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_STEREO).setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(48_000 * 4 / 5)   // 200 ms: absorbs Wi-Fi jitter
            .setPerformanceMode(android.media.AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build().also { it.play(); track = it }
        t.write(pcm, 0, pcm.size, android.media.AudioTrack.WRITE_NON_BLOCKING)
    }

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

/**
 * Writes the received H.264 straight into an MP4 file: no second encoder, full quality. Starts at
 * the first key frame. Only used from the thread that receives, plus [finish].
 */
class ScreenRecorder(fd: java.io.FileDescriptor, private val done: (ok: Boolean) -> Unit) {
    private val muxer = android.media.MediaMuxer(fd, android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private var sps: ByteArray? = null
    private var pps: ByteArray? = null
    private var track = -1
    private var startNs = 0L
    private var lastUs = -1L
    private var finished = false

    @Synchronized fun add(nal: ByteArray, w: Int, h: Int) {
        if (finished || nal.size < 5) return
        when (val type = nal[4].toInt() and 0x1f) {
            7 -> sps = nal
            8 -> pps = nal
            1, 5 -> {
                if (track < 0) {
                    val a = sps; val b = pps
                    if (type != 5 || a == null || b == null) return
                    track = muxer.addTrack(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                        setByteBuffer("csd-0", java.nio.ByteBuffer.wrap(a)); setByteBuffer("csd-1", java.nio.ByteBuffer.wrap(b))
                    })
                    muxer.start(); startNs = System.nanoTime()
                }
                val us = maxOf((System.nanoTime() - startNs) / 1000, lastUs + 1)
                lastUs = us
                muxer.writeSampleData(track, java.nio.ByteBuffer.wrap(nal), MediaCodec.BufferInfo().apply {
                    set(0, nal.size, us, if (type == 5) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0) })
            }
        }
    }

    /** Closes the file and reports whether it holds a playable video. */
    @Synchronized fun finish() {
        if (finished) return
        finished = true
        val ok = track >= 0 && runCatching { muxer.stop() }.isSuccess
        runCatching { muxer.release() }
        done(ok)
    }
}

/**
 * Authenticated frames for the remote-screen socket: AES-GCM, one 12-byte nonce per frame
 * (4-byte direction prefix + 8-byte counter), so a frame that was changed, replayed or dropped
 * on the Wi-Fi fails to open and ends the session. Wire format: [int length][ciphertext + tag].
 * The same class exists in the gateway's ScreenStream; keep both in step.
 */
internal class GcmFrames(key: ByteArray, prefix: ByteArray) {
    private val k = javax.crypto.spec.SecretKeySpec(key, "AES")
    private val pre = prefix.copyOf(4)
    private var sent = 0L
    private var got = 0L

    private fun nonce(n: Long) = java.nio.ByteBuffer.allocate(12).put(pre).putLong(n).array()
    private fun gcm(mode: Int, n: Long) = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        .apply { init(mode, k, javax.crypto.spec.GCMParameterSpec(128, nonce(n))) }

    @Synchronized fun write(out: java.io.DataOutputStream, data: ByteArray, off: Int = 0, len: Int = data.size) {
        val c = gcm(javax.crypto.Cipher.ENCRYPT_MODE, sent++).doFinal(data, off, len)
        out.writeInt(c.size); out.write(c); out.flush()
    }

    fun read(inp: java.io.DataInputStream): ByteArray {
        val len = inp.readInt()
        require(len in 16..(8 shl 20)) { "bad frame" }
        val c = ByteArray(len).also { inp.readFully(it) }
        return gcm(javax.crypto.Cipher.DECRYPT_MODE, got++).doFinal(c)   // throws AEADBadTagException if tampered
    }
}
