package io.github.sparkcyf.voicesipagent.privileged.shell

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Removes the main phone's own voice from the call's downlink capture.
 *
 * On some Qualcomm/Samsung HALs (seen on a Galaxy A05s) the voice we inject as the uplink comes
 * back inside the captured downlink, so the main phone user hears themselves. The injected audio
 * is known exactly, so it is the reference of an adaptive filter (NLMS) that learns the echo path
 * and subtracts it.
 *
 * Alignment: [reference] gets uplink samples in the order they are written to the AudioTrack.
 * For each captured frame the caller passes how many samples have been written so far
 * ([written]); a smoothed offset absorbs the jitter between the two threads. (Reading the
 * track's play position instead is a call into the audio service on some HALs, too slow for
 * the capture loop.) The remaining HAL delay is
 * found by cross-correlation (decimated to keep it cheap) and re-checked every second.
 *
 * Nothing is changed until a clear echo is measured, so phones without this problem pass
 * through untouched. Pure Kotlin, no Android types, so it is unit tested on the JVM.
 */
class EchoCanceller(private val rate: Int, private val clock: () -> Long = System::nanoTime) {
    private val taps = rate / 1000 * 32                 // 32 ms filter
    private val lead = taps / 8                          // taps before the estimated delay
    private val maxLag = rate / 4                        // HAL delay searched: 0..250 ms
    private val refSize = rate * 2
    private val ref = FloatArray(refSize)
    @Volatile var written = 0L; private set             // reference samples written so far
    private val w = FloatArray(taps)
    private var xb = FloatArray(rate / 50 + taps)
    /** Echo amplitude relative to the reference, from the correlation (regression slope). */
    @Volatile private var gain = 1f
    @Volatile private var pendingReset = false
    /** Set when cancelling got too slow on this phone; audio then passes untouched. */
    @Volatile var disabled = false; private set
    private var cost = 0.0
    private var frames = 0

    // Delay estimation over the last second of capture and its aligned reference.
    private val dec = 4
    private val winSize = rate / dec
    private val capWin = FloatArray(winSize)
    private val refWin = FloatArray(winSize + maxLag / dec + 1)
    private var winFill = 0
    private var decCap = 0f; private var decRef = 0f; private var decN = 0

    private var offset = Double.NaN                      // smoothed (play position - capture count)
    private var jump = 0
    private var initFrames = 0
    private var initSum = 0.0
    private var captured = 0L
    @Volatile var delay = -1; private set                // in samples, -1 = not found yet
    @Volatile var correlation = 0f; private set
    @Volatile var active = false; private set
    private var inE = 0.0; private var outE = 0.0
    private var lockout = 0
    private var longErle = 0.0
    /** Samples the filter learned from (diagnostics and tests). */
    var adapted = 0L; private set

    /** Echo return loss enhancement over the last stats period, in dB (0 when inactive). */
    fun erle(): Float = if (outE <= 0.0 || inE <= 0.0) 0f else (10 * kotlin.math.log10(inE / outE)).toFloat()
    fun resetStats() { inE = 0.0; outE = 0.0 }

    /** The uplink frame just handed to the AudioTrack (16-bit little-endian PCM). */
    fun reference(pcm: ByteArray, len: Int) {
        var i = 0
        while (i + 1 < len) {
            ref[(written % refSize).toInt()] = sample(pcm, i)
            written++; i += 2
        }
    }

    /** A new AudioTrack (play position restarts at 0): forget the alignment and the filter. */
    fun reset() { pendingReset = true }

    private fun doReset() {
        pendingReset = false
        written = 0; ref.fill(0f); w.fill(0f); offset = Double.NaN; jump = 0; captured = 0; initFrames = 0; initSum = 0.0
        capWin.fill(0f); refWin.fill(0f)
        delay = -1; active = false; winFill = 0; correlation = 0f
    }

    /**
     * Cleans one captured downlink frame in place. [playedFrames] is the AudioTrack's play
     * position (in samples) read right after the capture returned.
     */
    fun process(pcm: ByteArray, len: Int, playedFrames: Long) {
        if (disabled) return
        if (pendingReset) doReset()
        val t0 = clock()
        work(pcm, len, playedFrames)
        // Safety net: if cancelling ever costs more than a quarter of the frame time on this
        // phone, stop for the rest of the call rather than slow the audio down.
        val spent = clock() - t0
        cost += 0.05 * (spent - cost)
        if (++frames > 50 && cost > len / 2 * 1e9 / rate / 4) { disabled = true; active = false }
    }

    private fun work(pcm: ByteArray, len: Int, playedFrames: Long) {
        val n = len / 2
        if (xb.size < n + taps) xb = FloatArray(n + taps)
        captured += n
        // Offset between play position and capture count. The play position moves in HAL bursts,
        // so it is averaged over the first half second, then followed very slowly (clock drift);
        // a lasting jump (an underrun on either side) is taken at once.
        val o = (playedFrames - captured).toDouble()
        if (initFrames < INIT_FRAMES) {
            initSum += o
            if (++initFrames == INIT_FRAMES) offset = initSum / INIT_FRAMES
            return
        }
        if (abs(o - offset) > rate * 0.08) { if (++jump > 10) { offset = o; jump = 0; w.fill(0f) } }
        else { jump = 0; offset += 0.0005 * (o - offset) }
        val base = captured - n + offset.toLong()         // reference index playing at this frame's first sample

        var frameIn = 0.0; var frameOut = 0.0; var frameEcho = 0.0
        // Reference window for this frame, contiguous: xb[m] = reference at (first - taps + 1 + m).
        val first = base - delay + lead
        if (active) for (m in 0 until n + taps - 1) xb[m] = at(first - taps + 1 + m)
        for (j in 0 until n) {
            val d = sample(pcm, j * 2)
            feedEstimator(d, at(base + j))
            if (!active) continue
            // y = w · x, x[k] = xb[j + taps - 1 - k]
            val top = j + taps - 1
            var y = 0f; var norm = 1e-3f; var xmax = 0f
            for (k in 0 until taps) {
                val x = xb[top - k]
                y += w[k] * x; norm += x * x
                val ax = abs(x); if (ax > xmax) xmax = ax
            }
            val e = d - y
            // Geigel double-talk detector, scaled by the measured echo gain: the caller talking
            // over the echo freezes adaptation so the filter does not learn their voice.
            if (abs(d) > 1.2f * gain * xmax + 300f) lockout = rate / 10
            if (lockout > 0) lockout-- else if (xmax > 200f) {
                adapted++
                val mu = 0.2f * e / norm
                for (k in 0 until taps) w[k] += mu * xb[top - k]
            }
            frameIn += d * d; frameOut += e * e; frameEcho += y * y
            put(pcm, j * 2, e)
        }
        if (active && frameEcho > 0) {
            // Once the filter has converged, a residual far louder than the echo it predicts
            // means the caller is talking: hold adaptation for a moment.
            if (longErle > 8 && frameOut > 0.25 * frameEcho) lockout = maxOf(lockout, rate / 5)
            // Learn how well the filter does only from frames with the echo alone.
            else if (lockout == 0 && frameEcho > n * 1e4 && frameOut > 0) longErle += 0.05 * (10 * kotlin.math.log10(frameIn / frameOut) - longErle)
        }
        inE += frameIn; outE += frameOut
    }

    private fun at(i: Long): Float = if (i < 0 || i >= written || written - i > refSize) 0f else ref[(i % refSize).toInt()]

    /** Decimated windows; once a second, find the lag with the strongest normalized correlation. */
    private fun feedEstimator(d: Float, r: Float) {
        decCap += d; decRef += r
        if (++decN < dec) return
        val c = decCap / dec; val x = decRef / dec
        decCap = 0f; decRef = 0f; decN = 0
        // refWin holds maxLag/dec extra older samples in front of the capture window.
        refWin[(winFill % refWin.size)] = x
        capWin[(winFill % winSize)] = c
        winFill++
        if (winFill < refWin.size) return
        // Every 2 s until an echo is found, then every 5 s to follow a changed delay.
        if (winFill % (winSize * if (active) 5 else 2) != 0) return
        estimate()
    }

    private fun estimate() {
        val extra = refWin.size - winSize
        // Unroll the rings into time order: cap[i] and ref[extra + i] are the same moment.
        val cap = FloatArray(winSize) { i -> capWin[((winFill - winSize + i) % winSize)] }
        val rw = FloatArray(refWin.size) { i -> refWin[((winFill - refWin.size + i) % refWin.size)] }
        var capE = 0.0
        for (v in cap) capE += v * v
        var best = 0.0; var bestLag = -1; var bestSlope = 1.0
        if (capE < winSize * 400.0) return                       // nothing captured: no echo to look for
        for (lag in 0 until extra) {
            var s = 0.0; var re = 0.0
            val o = extra - lag
            for (i in 0 until winSize) { val x = rw[o + i]; s += cap[i] * x; re += x * x }
            if (re < winSize * 400.0) continue  // reference silent at this lag
            val c = abs(s) / sqrt(re * capE)
            if (c > best) { best = c; bestLag = lag; bestSlope = abs(s) / re }
        }
        correlation = best.toFloat()
        if (bestLag < 0) return
        val lag = bestLag * dec
        if (best > ON_CORRELATION) gain = bestSlope.toFloat().coerceIn(0.05f, 20f)
        if (!active && best > ON_CORRELATION) { delay = lag; active = true; w.fill(0f) }
        else if (active && abs(lag - delay) > taps / 2 && best > ON_CORRELATION) { delay = lag; w.fill(0f) }
    }

    private fun sample(b: ByteArray, i: Int): Float = ((b[i].toInt() and 0xFF) or (b[i + 1].toInt() shl 8)).toShort().toFloat()

    private fun put(b: ByteArray, i: Int, v: Float) {
        val s = v.toInt().coerceIn(-32768, 32767)
        b[i] = s.toByte(); b[i + 1] = (s shr 8).toByte()
    }

    companion object {
        /** Correlation between the uplink and the capture that counts as an echo. */
        const val ON_CORRELATION = 0.3
        private const val INIT_FRAMES = 25
    }
}
