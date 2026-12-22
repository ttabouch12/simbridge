package io.github.sparkcyf.voicesipagent.privileged.shell

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.log10
import kotlin.math.sin
import kotlin.random.Random

class EchoCancellerTest {
    private val rate = 16000
    private val frame = 320

    /** Speech-like: noise through a resonator, switching on and off every ~0.7 s. */
    private fun voice(seed: Int, n: Int, amp: Float): FloatArray {
        val r = Random(seed); val out = FloatArray(n); var a = 0f; var b = 0f
        for (i in 0 until n) {
            val on = ((i / 11000) % 3) != 2
            val x = if (on) (r.nextFloat() - 0.5f) * amp else 0f
            val y = x + 1.6f * a - 0.8f * b; b = a; a = y
            out[i] = y * (0.6f + 0.4f * sin(i / 800f))
        }
        return out
    }

    private fun bytes(v: FloatArray, from: Int) = ByteArray(frame * 2).also { b ->
        for (j in 0 until frame) { val s = v[from + j].toInt().coerceIn(-32768, 32767); b[j * 2] = s.toByte(); b[j * 2 + 1] = (s shr 8).toByte() }
    }

    private fun floats(b: ByteArray) = FloatArray(frame) { j -> ((b[j * 2].toInt() and 0xFF) or (b[j * 2 + 1].toInt() shl 8)).toShort().toFloat() }

    /** Runs [seconds] of audio; echo = reference delayed by [delay] samples through a short path, times [g]. */
    private fun run(seconds: Int, delay: Int, g: Float, near: FloatArray?, withEcho: Boolean = true): Pair<FloatArray, FloatArray> {
        val n = rate * seconds
        val ref = voice(1, n, 1500f)
        val cap = FloatArray(n)
        for (i in 0 until n) {
            var e = 0f
            if (withEcho && i - delay - 2 >= 0) e = g * (0.7f * ref[i - delay] + 0.25f * ref[i - delay - 1] - 0.1f * ref[i - delay - 2])
            cap[i] = e + (near?.get(i) ?: 0f) + (Random(i).nextFloat() - 0.5f) * 20f
        }
        val aec = EchoCanceller(rate, clock = { 0L })   // a slow build machine must not switch it off
        val out = FloatArray(n)
        val jitter = Random(7)
        var f = 0
        while ((f + 1) * frame <= n) {
            aec.reference(bytes(ref, f * frame), frame * 2)
            val b = bytes(cap, f * frame)
            // Play position moves in HAL bursts and wobbles around the true value.
            val played = ((f + 1L) * frame / 480) * 480 + jitter.nextInt(-80, 80)
            aec.process(b, b.size, played)
            floats(b).copyInto(out, f * frame)
            if (f % 50 == 49) { println("t=${(f + 1) / 50}s active=${aec.active} delay=${aec.delay} corr=${"%.2f".format(aec.correlation)} erle=${"%.1f".format(aec.erle())} adapted=${aec.adapted}"); aec.resetStats() }
            f++
        }
        return cap to out
    }

    private fun energy(v: FloatArray, from: Int, to: Int): Double { var s = 0.0; for (i in from until to) s += v[i].toDouble() * v[i]; return s }

    @Test fun removesEchoWithDelayAndGain() {
        val (cap, out) = run(10, 1700, 1.5f, null)
        val erle = 10 * log10(energy(cap, rate * 5, rate * 10) / energy(out, rate * 5, rate * 10))
        println("ERLE $erle dB")
        assertTrue("ERLE $erle dB", erle > 15)
    }

    @Test fun keepsTheCallersVoiceDuringDoubleTalk() {
        val near = voice(99, rate * 12, 1200f).also { for (i in 0 until rate * 6) it[i] = 0f }   // caller talks from 6 s
        val (cap, out) = run(12, 1200, 0.8f, near)
        // While both talk, the output must keep the caller and lose most of the echo:
        // compare the error against the caller's voice with and without the canceller.
        fun snr(v: FloatArray): Double {
            var err = 0.0; var sig = 0.0
            for (i in rate * 7 until rate * 12) { val d = v[i] - near[i]; err += d * d; sig += near[i].toDouble() * near[i] }
            return 10 * log10(sig / err)
        }
        val gain = snr(out) - snr(cap)
        println("near-end SNR ${snr(cap)} -> ${snr(out)} dB")
        assertTrue("double-talk improvement $gain dB", gain > 6)
    }

    @Test fun leavesAudioUntouchedWithoutEcho() {
        val near = voice(5, rate * 6, 5000f)
        val aec = EchoCanceller(rate, clock = { 0L })   // a slow build machine must not switch it off
        val ref = voice(1, rate * 6, 6000f)
        for (f in 0 until rate * 6 / frame) {
            aec.reference(bytes(ref, f * frame), frame * 2)
            val b = bytes(near, f * frame); val before = b.copyOf()
            aec.process(b, b.size, (f + 1L) * frame)
            assertArrayEquals(before, b)
        }
    }
}
