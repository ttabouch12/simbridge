package io.github.simbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * The hand-written voice detector against ONNX Runtime running the original model. The signals here and
 * in tools/export_silero_vad.py are the same (checked by CRC); the reference answers come from there.
 */
class SileroNetTest {
    private val file = File("src/translate/assets/silero_vad_16k.bin").readBytes()
    private val weights = SileroWeights(file)

    @Test
    fun sameAnswersAsOnnxRuntime() {
        val speech = resource("speech.wav").let { b ->
            // A plain 44-byte WAV header, then samples.
            val s = ByteBuffer.wrap(b, 44, b.size - 44).slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            IntArray(s.remaining()) { s[it].toInt() }
        }
        val signals = signals(speech)
        val lines = String(resource("reference.txt")).lines().filter { it.isNotEmpty() && it[0] != '#' }
        assertEquals(signals.keys, lines.map { it.substringBefore('\t') }.toSet())
        // One detector for all of them, with a reset in between, as well as a new one each time.
        val reused = SileroNet(weights)
        for (line in lines) {
            val (name, crc, values) = line.split('\t')
            val x = signals.getValue(name)
            assertEquals("$name: not the signal the reference was made from", crc, crcOf(x))
            val want = values.split(' ').map { it.toFloat() }
            reused.reset()
            for (net in listOf(reused, SileroNet(weights))) {
                val got = probabilities(net, x)
                assertEquals(want.size, got.size)
                val diffs = want.indices.map { abs(want[it] - got[it]) }
                println("Silero %-24s %5d chunks, difference max %.6f mean %.7f".format(name, want.size, diffs.max(), diffs.average()))
                assertTrue("$name: off by ${diffs.max()} at chunk ${diffs.indexOf(diffs.max())}", diffs.max() < 1e-3)
            }
        }
    }

    @Test
    fun callFramesGiveTheSameAnswersAsWholeChunks() {
        val x = vowels(RATE * 3)
        val want = probabilities(SileroNet(weights), x)
        val vad = SileroVad.create(RATE) { weights }!!
        val got = ArrayList<Float>()
        var pushed = 0
        for (i in 0 until x.size / 320) {
            vad.push(ShortArray(320) { x[i * 320 + it].toShort() })
            pushed += 320
            if (pushed / 512 > got.size) got += vad.prob
        }
        assertEquals(want, got)
        // An 8 kHz call is resampled first.
        val slow = SileroVad.create(8000) { weights }!!
        for (i in 0 until x.size / 160) { slow.push(ShortArray(160) { x[i * 160 + it].toShort() }); assertTrue(slow.prob in 0f..1f) }
    }

    @Test
    fun aDamagedModelMeansNoDetector() {
        fun load(b: ByteArray) = SileroVad.create(RATE) { SileroWeights(b) }
        assertNotNull(load(file))
        for (n in listOf(0, 3, 4, 8, 100, file.size / 2, file.size - 4, file.size - 1)) assertNull("$n bytes", load(file.copyOf(n)))
        assertNull("too long", load(file.copyOf(file.size + 4)))
        for (at in listOf(0, 5, 8, 5000, file.size - 1)) {
            val b = file.copyOf()
            b[at] = (b[at].toInt() xor 0x40).toByte()
            assertNull("byte $at changed", load(b))
        }
        assertNull("missing file", SileroVad.create(RATE) { throw java.io.FileNotFoundException() })
    }

    @Test
    fun neverAnInvalidAnswer() {
        // Full scale square waves at every pitch for a minute, then noise far beyond what 16 bits can hold.
        val net = SileroNet(weights)
        val x = FloatArray(SileroNet.INPUT)
        for (chunk in 0 until 1900) {
            for (i in x.indices) x[i] = if ((chunk * 512 + i) / (1 + chunk % 300) % 2 == 0) 1f else -1f
            assertTrue(net.run(x) in 0f..1f)
        }
        for (i in x.indices) x[i] = if (i % 3 == 0) 1e4f else -1e4f
        repeat(100) { assertTrue(net.run(x) in 0f..1f) }
        // After a reset it answers as if nothing had happened.
        net.reset()
        val v = vowels(RATE)
        assertEquals(probabilities(SileroNet(weights), v), probabilities(net, v))
    }

    private fun probabilities(net: SileroNet, x: IntArray): List<Float> {
        val input = FloatArray(SileroNet.INPUT)
        return List(x.size / 512) { n ->
            for (i in 0 until 512) input[64 + i] = x[n * 512 + i] / 32768f
            net.run(input).also { System.arraycopy(input, 512, input, 0, 64) }
        }
    }

    private fun resource(name: String) = javaClass.getResourceAsStream("/silero/$name")!!.use { it.readBytes() }

    private fun crcOf(x: IntArray): String {
        val b = ByteBuffer.allocate(x.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (v in x) b.putShort(v.toShort())
        return "%08x".format(CRC32().apply { update(b.array()) }.value)
    }

    // The same signals as in tools/export_silero_vad.py.

    private fun signals(speech: IntArray): Map<String, IntArray> {
        val hiss = noise(speech.size, 900, 77)
        val s = linkedMapOf(
            "silence" to IntArray(3 * RATE),
            "noise" to noise(3 * RATE, 300, 1) + noise(3 * RATE, 4000, 2) + noise(3 * RATE, 30000, 3),
            "tones" to tones(),
            "vowels" to vowels(12 * RATE),
            "extremes" to extremes(),
            "speech" to speech,
            "quiet speech in noise" to IntArray(speech.size) { (speech[it] shr 3) + hiss[it] },
        )
        val once = listOf("speech", "noise", "vowels", "quiet speech in noise", "tones", "silence", "extremes")
            .fold(IntArray(0)) { all, k -> all + s.getValue(k) }
        s["long"] = once + once + once
        return s
    }

    private fun noise(n: Int, amp: Int, seed: Int): IntArray {
        var s = seed.toLong()
        return IntArray(n) {
            s = (s * 1103515245 + 12345) and 0x7FFFFFFF
            (((s shr 15).toInt() - 32768) * amp) shr 15
        }
    }

    private fun tones() = listOf(60, 110, 220, 440, 1000, 2500, 4000, 7900).fold(IntArray(0)) { all, hz ->
        all + IntArray(RATE) { floor(sin(2 * PI * hz * it / RATE) * 9000 + 0.5).toInt() }
    }

    private fun vowels(n: Int): IntArray {
        val formants = listOf(listOf(700, 1200, 2600), listOf(300, 2300, 3000), listOf(500, 900, 2400), listOf(400, 2000, 2550), listOf(350, 800, 2300))
        val y1 = IntArray(3)
        val y2 = IntArray(3)
        var phase = 0
        return IntArray(n) { i ->
            val syllable = i / 2880
            val at = i % 2880
            val loud = if (syllable % 7 == 6) 0 else minOf(at, 2880 - at, 700)
            phase += 100 + (syllable * 37) % 60 + at / 200
            var pulse = 0
            if (phase >= RATE) { phase -= RATE; pulse = 6000 }
            var total = 0
            formants[syllable % 5].forEachIndexed { f, hz ->
                val c = floor(2 * 0.97 * cos(2 * PI * hz / RATE) * 16384 + 0.5).toInt()
                val y = pulse + ((c.toLong() * y1[f] - 15415L * y2[f]) shr 14).toInt()
                y2[f] = y1[f]; y1[f] = y
                total += y
            }
            Math.floorDiv(total.toLong() * loud, 700L).toInt().coerceIn(-32768, 32767)
        }
    }

    private fun extremes(): IntArray {
        val s = 8000
        return IntArray(s) { 32767 } + IntArray(s) { -32768 } + IntArray(s) { if (it % 2 != 0) 32767 else -32768 } +
            IntArray(s) { if (it / 80 % 2 != 0) 32767 else -32768 } + IntArray(s) { if (it % 4000 == 0) 32767 else 0 } +
            IntArray(s) { it % 2 } + noise(s, 32767, 5)
    }

    private companion object { const val RATE = 16000 }
}
