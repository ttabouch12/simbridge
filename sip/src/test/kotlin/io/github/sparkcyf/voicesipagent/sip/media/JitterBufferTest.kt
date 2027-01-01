package io.github.sparkcyf.voicesipagent.sip.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JitterBufferTest {
    private val n = 320

    /** Plays [seconds] of 20 ms frames; [delay] is each packet's way in ms, -1 = lost. A stream link keeps the order. */
    private fun run(buffer: JitterBuffer, seconds: Int, stream: Boolean = true, delay: (Int) -> Int): Pair<Int, Int> {
        val total = seconds * 50
        val at = IntArray(total)
        var last = 0
        for (i in 0 until total) {
            val d = delay(i)
            at[i] = if (d < 0) Int.MAX_VALUE else (i * 20 + d).let { if (stream) maxOf(it, last) else it }
            if (d >= 0) last = at[i]
        }
        val out = ShortArray(n)
        var silent = 0
        var started = false
        var deepest = 0
        for (tick in 0 until total) {
            for (i in 0 until total) if (at[i] in (tick - 1) * 20 + 1..tick * 20 || (tick == 0 && at[i] == 0))
                buffer.put(i.toLong() * n, ShortArray(n) { (i + 1).toShort() })
            val got = buffer.read(out)
            if (got) started = true else if (started) silent++
            deepest = maxOf(deepest, buffer.bufferedFrames())
        }
        return silent to deepest
    }

    @Test fun `a link that is late every second gaps only at the start`() {
        // Bluetooth: 7 frames of buffer, one packet a second 200 ms late.
        val (gaps, deepest) = run(JitterBuffer(7, 16, n), 40) { if (it % 50 == 30) 200 else 10 }
        assertTrue("gaps $gaps", gaps <= 6)
        assertTrue("deepest $deepest", deepest <= 14)
    }

    @Test fun `a lost packet costs one frame and no delay`() {
        val b = JitterBuffer(3, 8, n)
        val (gaps, deepest) = run(b, 20, stream = false) { if (it % 100 == 60) -1 else 10 }
        assertEquals(10, gaps)
        assertTrue("deepest $deepest", deepest <= 4)
    }

    @Test fun `extra delay is played off when the link is good again`() {
        val b = JitterBuffer(3, 8, n)
        run(b, 30) { if (it in 100..400 && it % 50 == 30) 140 else 5 }
        assertTrue("left ${b.bufferedFrames()}", b.bufferedFrames() <= 5)
    }

    @Test fun `a steady link never gaps`() = assertEquals(0, run(JitterBuffer(3, 8, n), 30) { 5 + it % 3 * 10 }.first)
}