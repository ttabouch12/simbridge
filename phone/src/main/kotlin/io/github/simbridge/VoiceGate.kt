package io.github.simbridge

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.sqrt

/**
 * Silero VAD (MIT, github.com/snakers4/silero-vad): the chance that the last 32 ms held speech.
 * Unlike a loudness threshold it ignores music, clicks and hiss, so Whisper is not fed noise to
 * "hear" words in. One instance per audio stream; not thread-safe.
 */
class SileroVad private constructor(private val session: OrtSession, private val rate: Int) {
    private val env = OrtEnvironment.getEnvironment()
    private val state = FloatArray(2 * 128)
    private val input = FloatArray(CONTEXT + CHUNK)
    private var filled = 0

    /** Speech probability (0..1) of the latest 32 ms. */
    var prob = 0f
        private set

    /** Feeds call audio at the stream's rate; [prob] is updated after every 512 samples at 16 kHz. */
    fun push(x: ShortArray) {
        val s = if (rate == 16000) x else Pcm.resample(x, rate, 16000)
        for (v in s) {
            input[CONTEXT + filled++] = v / 32768f
            if (filled == CHUNK) { run(); filled = 0 }
        }
    }

    private fun run() {
        try {
            OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1, input.size.toLong())).use { inT ->
                OnnxTensor.createTensor(env, FloatBuffer.wrap(state), longArrayOf(2, 1, 128)).use { stT ->
                    OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(16000)), longArrayOf()).use { srT ->
                        session.run(mapOf("input" to inT, "state" to stT, "sr" to srT)).use { out ->
                            @Suppress("UNCHECKED_CAST")
                            prob = (out[0].value as Array<FloatArray>)[0][0]
                            @Suppress("UNCHECKED_CAST")
                            val st = out[1].value as Array<Array<FloatArray>>
                            System.arraycopy(st[0][0], 0, state, 0, 128)
                            System.arraycopy(st[1][0], 0, state, 128, 128)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            prob = 1f   // never block speech because the filter failed
        }
        // The model reads the last 64 samples of the previous chunk as context.
        System.arraycopy(input, input.size - CONTEXT, input, 0, CONTEXT)
    }

    fun close() { runCatching { session.close() } }

    companion object {
        private const val CHUNK = 512
        private const val CONTEXT = 64
        @Volatile private var model: ByteArray? = null

        /** Null when the model or the ONNX runtime can't load: the caller falls back to loudness. */
        fun create(ctx: Context, rate: Int): SileroVad? = runCatching {
            val bytes = model ?: ctx.assets.open("silero_vad.onnx").use { it.readBytes() }.also { model = it }
            val opts = OrtSession.SessionOptions().apply { setIntraOpNumThreads(1); setInterOpNumThreads(1) }
            SileroVad(OrtEnvironment.getEnvironment().createSession(bytes, opts), rate)
        }.onFailure { Log.w("translate: voice filter unavailable, using loudness", it) }.getOrNull()
    }
}

/**
 * Keeps the main talker on one side of the call and drops speech that is much quieter than them:
 * a TV, or people talking across the room, reach the microphone far weaker than the person holding it.
 */
class LevelGate {
    private var ref = 0.0
    private var drops = 0

    fun accept(level: Double): Boolean {
        if (level <= 0.0) return true
        if (ref == 0.0) { ref = level; return true }
        if (level >= ref * RATIO) {
            ref = if (level > ref) ref * 0.6 + level * 0.4 else ref * 0.9 + level * 0.1
            drops = 0
            return true
        }
        // Several quiet lines in a row: the talker may have moved the phone, so lower the bar slowly.
        if (++drops >= 4) { ref *= 0.5; drops = 0 }
        return false
    }

    private companion object {
        const val RATIO = 0.25   // 12 dB below the main talker
    }
}

/** Rough pitch of a voice, used to pick a male or female voice for the translation. */
object Pitch {
    /** Median fundamental frequency (Hz) over the voiced parts of the first 3 s, or 0 if none were found. */
    fun median(pcm: ShortArray, rate: Int): Double {
        val win = rate * 40 / 1000
        val minLag = rate / 400
        val maxLag = rate / 70
        val found = ArrayList<Double>()
        var start = 0
        val end = minOf(pcm.size, rate * 3)
        while (start + win + maxLag <= end) {
            var energy = 0.0
            for (i in start until start + win) energy += pcm[i].toDouble() * pcm[i]
            if (sqrt(energy / win) > 500) {
                val r = DoubleArray(maxLag + 2)
                for (lag in minLag..maxLag) {
                    var c = 0.0
                    var e2 = 0.0
                    for (i in start until start + win) {
                        val b = pcm[i + lag].toDouble()
                        c += pcm[i] * b
                        e2 += b * b
                    }
                    r[lag] = c / sqrt(energy * e2 + 1e-9)
                }
                val best = r.max()
                // The first strong peak is the pitch; later ones (2 or 3 periods) would read an octave low.
                if (best > 0.6) {
                    val lag = (minLag..maxLag).firstOrNull { r[it] >= best * 0.9 && r[it] >= r[it - 1] && r[it] >= r[it + 1] }
                    if (lag != null) found += rate.toDouble() / lag
                }
            }
            start += win
        }
        if (found.isEmpty()) return 0.0
        found.sort()
        return found[found.size / 2]
    }
}

/** Joins audio pieces of any length into whole call frames, so streamed speech plays without gaps. */
class FrameSink(private val q: java.util.concurrent.BlockingQueue<ShortArray>, private val frame: Int) {
    private var cur = ShortArray(frame)
    private var n = 0

    fun add(x: ShortArray) {
        var i = 0
        while (i < x.size) {
            val k = minOf(frame - n, x.size - i)
            System.arraycopy(x, i, cur, n, k)
            n += k; i += k
            if (n == frame) { q.offer(cur); cur = ShortArray(frame); n = 0 }
        }
    }

    fun flush() { if (n > 0) { q.offer(cur); cur = ShortArray(frame); n = 0 } }
}

/**
 * Tells my voice apart from what the earpiece or speaker plays (the caller and the translations)
 * leaking back into my mic. It learns how loud that leak is compared with what was played, and
 * counts mic audio as me only when it is clearly louder than the leak. Audio threads.
 */
class EchoGuard {
    private val played = DoubleArray(16)   // last ~320 ms of what was played to me
    private var next = 0
    @Volatile private var lastPlayed = 0L
    @Volatile private var holdUntil = 0L
    private var coupling = 0.5

    /** Downlink thread: one frame was just played to me at this loudness. */
    fun played(rms: Double) {
        synchronized(played) { played[next++ % played.size] = rms }
        if (rms > 100) lastPlayed = System.currentTimeMillis()
    }

    /** Mic thread: true when this mic frame is (also) me talking, not only the leak. */
    fun isMe(micRms: Double): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastPlayed > TAIL_MS) return true
        val p = synchronized(played) { played.max() }.coerceAtLeast(50.0)
        val r = micRms / p
        // Follow the quietest leak quickly and louder ones slowly, so my own speech doesn't teach it.
        coupling = if (r < coupling) coupling * 0.9 + r * 0.1 else coupling * 0.995 + r * 0.005
        if (micRms > maxOf(300.0, 4 * coupling * p)) holdUntil = now + 500
        return now < holdUntil
    }

    /** I'm talking over something being played to me. */
    val meTalking: Boolean get() = System.currentTimeMillis() < holdUntil

    private companion object { const val TAIL_MS = 300L }
}
