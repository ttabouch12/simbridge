package io.github.sparkcyf.voicesipagent.opus

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import io.github.sparkcyf.voicesipagent.sip.media.OpusDecoder
import io.github.sparkcyf.voicesipagent.sip.media.OpusEncoder
import io.github.sparkcyf.voicesipagent.sip.media.OpusFactory
import io.github.sparkcyf.voicesipagent.sip.media.OpusPacket
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Android's own Opus codec (every phone since Android 10 should have it), as the call audio needs it. */
object AndroidOpus : OpusFactory {
    private const val MIME = MediaFormat.MIMETYPE_AUDIO_OPUS
    private const val RATE = 16000
    private const val FRAME = RATE / 50
    /** Constant: the size of a packet then says nothing about what is said, even though it is encrypted. */
    private const val BITRATE = 32000

    @Volatile override var ready = false
        private set
    private val asked = AtomicBoolean()

    /** Tries the codec once in the background, which takes a moment; [ready] tells how it went. */
    fun prepare(): AndroidOpus {
        if (asked.compareAndSet(false, true)) Thread({ ready = works() }, "opus-check").apply { isDaemon = true }.start()
        return this
    }

    override fun encoder(): OpusEncoder = made { Encoder() }
    override fun decoder(): OpusDecoder = made { Decoder() }

    /** A phone that can't make one now (say, too many codecs in use) goes back to the plain formats. */
    private fun <T> made(make: () -> T): T = try { make() } catch (e: Exception) { ready = false; throw e }

    /** Sends a short tone through both: a codec that exists but mangles or swallows the sound is no use. */
    fun works(): Boolean = try {
        var peak = 0; var frames = 0
        Encoder().use { enc -> Decoder().use { dec ->
            for (i in 0 until 10) {
                val pcm = ShortArray(FRAME) { (8000 * sin(2 * PI * 500 * (i * FRAME + it) / RATE)).toInt().toShort() }
                enc.encode(pcm, i.toLong()) { t, data, n ->
                    if (OpusPacket.valid(data, 0, n)) dec.decode(data, 0, n, t) { _, out ->
                        if (out.size == FRAME) frames++
                        for (s in out) peak = maxOf(peak, abs(s.toInt()))
                    }
                }
            }
        } }
        frames >= 7 && peak in 4000..16000
    } catch (_: Exception) { false }

    /**
     * Feeds a codec one frame at a time and takes out what is done. Frames are numbered by their time inside
     * the codec, so what comes out late still finds its RTP timestamp.
     */
    private abstract class Pump(private val codec: MediaCodec, format: MediaFormat, flags: Int) : Closeable {
        private val info = MediaCodec.BufferInfo()
        private val timestamps = LongArray(64)
        private var fed = 0L
        private var done = 0L
        private var refused = 0

        init {
            try {
                codec.configure(format, null, null, flags)
                codec.start()
            } catch (e: Exception) { codec.release(); throw e }
        }

        protected fun pump(timestamp: Long, fill: (ByteBuffer) -> Unit, take: (Long, ByteBuffer) -> Unit) {
            val i = codec.dequeueInputBuffer(WAIT_US)
            if (i >= 0) {
                refused = 0
                val b = codec.getInputBuffer(i) ?: error("no input buffer")
                b.clear()
                fill(b)
                timestamps[(fed % timestamps.size).toInt()] = timestamp
                codec.queueInputBuffer(i, 0, b.position(), fed * FRAME_US, 0)
                fed++
            } else if (++refused >= 50) error("codec is stuck")   // a second long; one refused frame is only dropped
            val until = System.nanoTime() + WAIT_US * 1000
            while (done < fed) {
                val o = codec.dequeueOutputBuffer(info, ((until - System.nanoTime()) / 1000).coerceAtLeast(0))
                if (o == MediaCodec.INFO_TRY_AGAIN_LATER) break
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) format(codec.outputFormat)
                if (o < 0) continue
                try {
                    if (info.size <= 0 || info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) continue
                    val n = (info.presentationTimeUs + FRAME_US / 2) / FRAME_US
                    if (n < done || n >= fed) continue
                    done = n + 1
                    val b = codec.getOutputBuffer(o) ?: continue
                    b.position(info.offset).limit(info.offset + info.size)
                    if (fed - n < timestamps.size) take(timestamps[(n % timestamps.size).toInt()], b)
                } finally { codec.releaseOutputBuffer(o, false) }
            }
        }

        protected open fun format(f: MediaFormat) {}

        override fun close() {
            try { codec.stop() } catch (_: Exception) { /* broken; release works anyway */ } finally { codec.release() }
        }
    }

    private class Encoder(codec: MediaCodec = MediaCodec.createEncoderByType(MIME)) :
        Pump(codec, encoderFormat(codec), MediaCodec.CONFIGURE_FLAG_ENCODE), OpusEncoder {
        private val packet = ByteArray(OpusPacket.MAX_BYTES)

        override fun encode(pcm: ShortArray, timestamp: Long, out: (Long, ByteArray, Int) -> Unit) = pump(timestamp, { b ->
            b.order(ByteOrder.nativeOrder()).asShortBuffer().put(pcm)
            b.position(b.position() + pcm.size * 2)
        }) { ts, b ->
            val n = b.remaining()
            if (n <= packet.size) { b.get(packet, 0, n); out(ts, packet, n) }
        }
    }

    private class Decoder : Pump(MediaCodec.createDecoderByType(MIME), decoderFormat(), 0), OpusDecoder {
        private var third = Third()
        private var rate = 48000
        private var channels = 1

        override fun format(f: MediaFormat) {
            rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            check((rate == 48000 || rate == RATE) && channels in 1..2) { "decoder gives $rate Hz, $channels channels" }
        }

        override fun decode(data: ByteArray, offset: Int, length: Int, timestamp: Long, out: (Long, ShortArray) -> Unit) =
            pump(timestamp, { b -> b.put(data, offset, length) }) { ts, b ->
                val s = b.order(ByteOrder.nativeOrder()).asShortBuffer()
                val pcm = ShortArray(minOf(s.remaining() / channels, rate / 50)) { s.get(it * channels) }
                out(ts, if (rate == 48000) third.of(pcm) else pcm)
            }
    }

    /**
     * 48 kHz, which Android's decoder always gives, down to our 16 kHz: low-pass, then every third sample.
     * Remembers the end of the last frame, or each frame would start with a click.
     */
    private class Third {
        private val taps = FloatArray(48).also { t ->
            // Windowed sinc, cut off at 7.4 kHz.
            for (i in t.indices) {
                val x = i - (t.size - 1) / 2.0
                t[i] = (sin(2 * PI * 7400 / 48000 * x) / (PI * x) * (0.54 - 0.46 * cos(2 * PI * i / (t.size - 1)))).toFloat()
            }
            val sum = t.sum()
            for (i in t.indices) t[i] /= sum
        }
        private var past = ShortArray(taps.size - 1)

        fun of(pcm: ShortArray): ShortArray {
            val all = past + pcm
            past = all.copyOfRange(all.size - past.size, all.size)
            return ShortArray(pcm.size / 3) { i ->
                var sum = 0f
                for (k in taps.indices) sum += taps[k] * all[3 * i + 2 + k]
                sum.toInt().coerceIn(-32768, 32767).toShort()
            }
        }
    }

    private fun encoderFormat(codec: MediaCodec) = MediaFormat.createAudioFormat(MIME, RATE, 1).apply {
        setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
        setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        setInteger(MediaFormat.KEY_PRIORITY, 0)   // real time
        val can = codec.codecInfo.getCapabilitiesForType(MIME).encoderCapabilities
        if (can?.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR) == true)
            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
        // Half the effort: hardly to be heard at this rate, and the SIM phone may be an old one.
        if (can != null && 5 in can.complexityRange) setInteger(MediaFormat.KEY_COMPLEXITY, 5)
    }

    private fun decoderFormat() = MediaFormat.createAudioFormat(MIME, 48000, 1).apply {
        // What the head of an Opus file would say: version 1, mono, nothing to skip, 16 kHz, no gain.
        val head = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN)
            .put("OpusHead".toByteArray()).put(1).put(1).putShort(0).putInt(RATE).putShort(0).put(0)
        head.flip()
        setByteBuffer("csd-0", head)
        setByteBuffer("csd-1", nanoseconds(0))            // to skip at the start
        setByteBuffer("csd-2", nanoseconds(80_000_000))   // after a seek; never happens here
        setInteger(MediaFormat.KEY_PRIORITY, 0)
    }

    private fun nanoseconds(n: Long): ByteBuffer = ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putLong(n).also { it.flip() }

    private const val FRAME_US = 20_000L
    /** For a buffer to put a frame in, and again for the result: together less than a frame. */
    private const val WAIT_US = 8_000L
}
