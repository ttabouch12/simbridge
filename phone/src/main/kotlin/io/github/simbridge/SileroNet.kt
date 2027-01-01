package io.github.simbridge

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * The numbers Silero VAD learned (16 kHz part only), written by tools/export_silero_vad.py. Read once
 * and shared by every stream: nothing changes them. Throws when the file is damaged.
 */
class SileroWeights(file: ByteArray) {
    val conv1: FloatArray
    val bias1: FloatArray
    val conv2: FloatArray
    val bias2: FloatArray
    val conv3: FloatArray
    val bias3: FloatArray
    val conv4: FloatArray
    val bias4: FloatArray
    val lstmIn: FloatArray
    val lstmHidden: FloatArray
    val lstmBias: FloatArray
    val head: FloatArray
    val headBias: FloatArray

    init {
        require(file.size == BYTES) { "voice model: ${file.size} bytes instead of $BYTES" }
        val b = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)
        require(b.getInt() == MAGIC) { "not a voice model" }
        val crc = CRC32().apply { update(file, HEADER, file.size - HEADER) }
        require(b.getInt() == crc.value.toInt()) { "voice model is damaged" }
        val f = b.asFloatBuffer()
        fun next(n: Int) = FloatArray(n).also { f.get(it) }
        // Same order and sizes as in the export script.
        conv1 = next(3 * 129 * 128); bias1 = next(128)
        conv2 = next(3 * 128 * 64); bias2 = next(64)
        conv3 = next(2 * 64 * 64); bias3 = next(64)
        conv4 = next(64 * 128); bias4 = next(128)
        lstmIn = next(128 * 512); lstmHidden = next(128 * 512); lstmBias = next(512)
        head = next(128); headBias = next(1)
    }

    private companion object {
        const val MAGIC = 0x31445653   // "SVD1"
        const val HEADER = 8
        const val BYTES = HEADER + 4 * 222_593
    }
}

/**
 * Silero VAD's network, written by hand so the app needs no machine learning library: spectrum of the
 * 36 ms window, four small convolutions, one LSTM cell that remembers the past, one output.
 * Runs on the audio threads, so all buffers are made up front. One per audio stream; not thread-safe.
 */
class SileroNet(private val w: SileroWeights) {
    private val window = FloatArray(N) { (0.5 - 0.5 * cos(2 * PI * it / N)).toFloat() }
    private val cosT = FloatArray(N / 2) { cos(2 * PI * it / N).toFloat() }
    private val sinT = FloatArray(N / 2) { sin(2 * PI * it / N).toFloat() }
    private val swap = IntArray(N) { Integer.reverse(it) ushr 24 }
    private val re = FloatArray(N)
    private val im = FloatArray(N)

    private val padded = FloatArray(INPUT + PAD)
    private val spec = Array(4) { FloatArray(129) }
    private val a = Array(4) { FloatArray(128) }
    private val b = Array(2) { FloatArray(64) }
    private val c = FloatArray(64)
    private val d = FloatArray(128)
    private val gates = FloatArray(512)
    private val hidden = FloatArray(128)
    private val cell = FloatArray(128)

    /** Forgets what was heard so far. */
    fun reset() { hidden.fill(0f); cell.fill(0f) }

    /** Speech probability of [x]: the last 64 samples of the previous chunk, then 512 new ones (-1..1). */
    fun run(x: FloatArray): Float {
        // The end is mirrored, as in training.
        System.arraycopy(x, 0, padded, 0, INPUT)
        for (i in 0 until PAD) padded[INPUT + i] = x[INPUT - 2 - i]
        spectra(0, spec[0], spec[1])
        spectra(2 * HOP, spec[2], spec[3])

        for (t in 0 until 4) {
            val y = a[t]
            System.arraycopy(w.bias1, 0, y, 0, 128)
            for (k in 0 until 3) if (t + k in 1..4) addMul(w.conv1, k * 129 * 128, spec[t + k - 1], y)
            relu(y)
        }
        for (t in 0 until 2) {
            val y = b[t]
            System.arraycopy(w.bias2, 0, y, 0, 64)
            for (k in 0 until 3) if (2 * t + k >= 1) addMul(w.conv2, k * 128 * 64, a[2 * t + k - 1], y)
            relu(y)
        }
        // From here only one moment in time is left. The parts of the last two filters that would
        // reach past its edges only ever see zeros, so the weights file leaves them out.
        System.arraycopy(w.bias3, 0, c, 0, 64)
        addMul(w.conv3, 0, b[0], c)
        addMul(w.conv3, 64 * 64, b[1], c)
        relu(c)
        System.arraycopy(w.bias4, 0, d, 0, 128)
        addMul(w.conv4, 0, c, d)
        relu(d)

        System.arraycopy(w.lstmBias, 0, gates, 0, 512)
        addMul(w.lstmIn, 0, d, gates)
        addMul(w.lstmHidden, 0, hidden, gates)
        var sum = w.headBias[0]
        for (i in 0 until 128) {
            val keep = sigmoid(gates[128 + i])
            val add = sigmoid(gates[i]) * tanh(gates[256 + i])
            val m = keep * cell[i] + add
            val h = sigmoid(gates[384 + i]) * tanh(m)
            cell[i] = m
            hidden[i] = h
            if (h > 0f) sum += h * w.head[i]
        }
        return sigmoid(sum)
    }

    /**
     * How strong each of the 129 frequencies is in the windows starting at [at] and one hop later.
     * The model stores this step as a big table of sines; it is a plain Fourier transform, so an FFT
     * gives the same numbers with far less work. Two real windows fit in one complex FFT.
     */
    private fun spectra(at: Int, first: FloatArray, second: FloatArray) {
        for (i in 0 until N) {
            val j = swap[i]
            re[i] = padded[at + j] * window[j]
            im[i] = padded[at + HOP + j] * window[j]
        }
        var half = 1
        while (half < N) {
            val step = N / 2 / half
            for (k in 0 until half) {
                val wr = cosT[k * step]
                val wi = -sinT[k * step]
                var p = k
                while (p < N) {
                    val q = p + half
                    val r = re[q] * wr - im[q] * wi
                    val s = re[q] * wi + im[q] * wr
                    re[q] = re[p] - r; im[q] = im[p] - s
                    re[p] += r; im[p] += s
                    p += 2 * half
                }
            }
            half *= 2
        }
        for (k in 0..N / 2) {
            val m = (N - k) and (N - 1)
            val r1 = re[k] + re[m]
            val i1 = im[k] - im[m]
            val r2 = im[k] + im[m]
            val i2 = re[k] - re[m]
            first[k] = 0.5f * sqrt(r1 * r1 + i1 * i1)
            second[k] = 0.5f * sqrt(r2 * r2 + i2 * i2)
        }
    }

    /**
     * y += x * m, with the matrix m at [from] in [m], one row of y.size numbers per input. Going row by
     * row (not one output at a time) lets Android's compiler do several numbers at once: it doesn't for
     * float sums. Four rows per pass, so y is loaded and stored less often.
     */
    private fun addMul(m: FloatArray, from: Int, x: FloatArray, y: FloatArray) {
        val n = y.size
        var o = from
        var j = 0
        while (j + 4 <= x.size) {
            val x0 = x[j]; val x1 = x[j + 1]; val x2 = x[j + 2]; val x3 = x[j + 3]
            val o1 = o + n; val o2 = o1 + n; val o3 = o2 + n
            for (i in 0 until n) y[i] += x0 * m[o + i] + x1 * m[o1 + i] + x2 * m[o2 + i] + x3 * m[o3 + i]
            o += 4 * n
            j += 4
        }
        while (j < x.size) {
            val x0 = x[j]
            for (i in 0 until n) y[i] += x0 * m[o + i]
            o += n
            j++
        }
    }

    private fun relu(y: FloatArray) { for (i in y.indices) if (y[i] < 0f) y[i] = 0f }

    private fun sigmoid(v: Float) = 1f / (1f + exp(-v))

    companion object {
        /** Samples [run] reads: 64 old ones and 512 new ones. */
        const val INPUT = 576
        private const val N = 256
        private const val HOP = 128
        private const val PAD = 64
    }
}
