package io.github.simbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import kotlin.math.PI
import kotlin.math.sin

class TranslationLogicTest {
    private val rate = 16000
    private val frame = 320

    private fun tone(hz: Double, ms: Int, amp: Double = 8000.0) =
        ShortArray(rate * ms / 1000) { (sin(2 * PI * hz * it / rate) * amp).toInt().toShort() }

    @Test
    fun levelGateDropsSpeechFarBelowTheMainTalker() {
        val g = LevelGate()
        assertTrue(g.accept(4000.0))          // first line sets the main talker's level
        assertTrue(g.accept(3500.0))
        assertFalse("TV in the background, 16 dB quieter", g.accept(600.0))
        assertTrue("normal variation is kept", g.accept(2000.0))
    }

    @Test
    fun levelGateFollowsATalkerWhoGotQuieter() {
        val g = LevelGate()
        g.accept(4000.0)
        // Four quiet lines in a row lower the bar; the next quiet line gets through.
        repeat(4) { g.accept(700.0) }
        assertTrue(g.accept(700.0))
    }

    @Test
    fun pitchTellsLowAndHighVoicesApart() {
        assertEquals(110.0, Pitch.median(tone(110.0, 1000), rate), 6.0)
        assertEquals(220.0, Pitch.median(tone(220.0, 1000), rate), 10.0)
        assertEquals(0.0, Pitch.median(ShortArray(rate), rate), 0.0)
    }

    @Test
    fun frameSinkJoinsPiecesIntoWholeFrames() {
        val q = LinkedBlockingQueue<ShortArray>()
        val s = FrameSink(q, frame)
        s.add(ShortArray(500) { 1 })
        assertEquals(1, q.size)
        s.add(ShortArray(200) { 2 })
        assertEquals(2, q.size)
        s.flush()
        assertEquals(3, q.size)
        assertEquals(frame, q.toList().last().size)
    }

    @Test
    fun echoGuardIgnoresTheLeakButHearsMe() {
        val g = EchoGuard()
        assertTrue("nothing playing: the mic is me", g.isMe(50.0))
        // A translation plays loudly; the mic picks up a tenth of it.
        repeat(100) { g.played(5000.0); g.isMe(500.0) }
        assertFalse("only the leak", g.isMe(500.0))
        assertTrue("me talking over it", g.isMe(9000.0))
        assertTrue(g.meTalking)
    }

    @Test
    fun segmenterCutsANonstopTalkerIntoChunks() {
        val cuts = ArrayList<Int>()
        val seg = Segmenter(rate, pauseMs = 250) { pcm, _ -> cuts += pcm.size * 1000 / rate }
        val speech = tone(180.0, 20_000)
        var i = 0
        while (i + frame <= speech.size) { seg.push(speech.copyOfRange(i, i + frame)); i += frame }
        assertTrue("20 s without a pause gives several chunks: $cuts", cuts.size >= 3)
        assertTrue("no chunk longer than 6 s: $cuts", cuts.all { it <= 6100 })
    }

    @Test
    fun segmenterEndsAnUtteranceOnAPause() {
        val cuts = ArrayList<Int>()
        val seg = Segmenter(rate, pauseMs = 250) { pcm, _ -> cuts += pcm.size }
        val audio = tone(180.0, 1000) + ShortArray(rate / 2)
        var i = 0
        while (i + frame <= audio.size) { seg.push(audio.copyOfRange(i, i + frame)); i += frame }
        assertEquals(1, cuts.size)
    }

    @Test
    fun rmsOfSilenceAndTone() {
        assertEquals(0.0, Pcm.rms(ShortArray(frame)), 0.0)
        assertEquals(8000 / kotlin.math.sqrt(2.0), Pcm.rms(tone(200.0, 100)), 100.0)
    }
}
