package io.github.simbridge

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File

/** Speech for upload as a small AAC .m4a: about 8 times smaller than WAV, so it reaches the server sooner. */
object Aac {
    /** Null when this phone can't encode it; then the caller sends WAV. Worker thread only. */
    fun m4a(ctx: Context, pcm: ShortArray, rate: Int): ByteArray? = runCatching {
        val f = File.createTempFile("stt", ".m4a", ctx.cacheDir)
        try {
            encode(pcm, rate, f)
            f.readBytes().takeIf { it.size > 64 }
        } finally { f.delete() }
    }.onFailure { Log.w("translate: AAC upload unavailable, sending WAV", it) }.getOrNull()

    private fun encode(pcm: ShortArray, rate: Int, f: File) {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 32_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val muxer = MediaMuxer(f.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var started = false
        try {
            codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val bytes = Pcm.bytes(pcm)
            val info = MediaCodec.BufferInfo()
            var track = -1
            var pos = 0
            var inputDone = false
            var ptsUs = 0L
            val deadline = System.currentTimeMillis() + 3000
            while (true) {
                check(System.currentTimeMillis() < deadline) { "AAC encoder too slow" }
                if (!inputDone) {
                    val ii = codec.dequeueInputBuffer(5_000)
                    if (ii >= 0) {
                        val buf = codec.getInputBuffer(ii)!!
                        buf.clear()
                        val n = minOf(buf.remaining(), bytes.size - pos, 4096) and 1.inv()
                        if (n <= 0) {
                            codec.queueInputBuffer(ii, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            buf.put(bytes, pos, n)
                            codec.queueInputBuffer(ii, 0, n, ptsUs, 0)
                            pos += n
                            ptsUs += (n / 2) * 1_000_000L / rate
                        }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 5_000)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    started = true
                } else if (oi >= 0) {
                    val out = codec.getOutputBuffer(oi)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0 && started) {
                        out.position(info.offset)
                        out.limit(info.offset + info.size)
                        muxer.writeSampleData(track, out, info)
                    }
                    codec.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
            if (started) runCatching { muxer.stop() }
            muxer.release()
        }
    }
}
