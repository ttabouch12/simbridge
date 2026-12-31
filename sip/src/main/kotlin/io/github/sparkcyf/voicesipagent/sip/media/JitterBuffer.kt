package io.github.sparkcyf.voicesipagent.sip.media

import io.github.sparkcyf.voicesipagent.voice.VoiceFormat
import java.util.TreeMap

/**
 * Timestamp-ordered playout buffer. Packets of any size are reassembled into 20 ms frames.
 * Primes to [targetFrames] before playing, drops ahead when the backlog exceeds [maxFrames]
 * (sender clock faster than ours), and re-primes after a sustained underrun. When it runs dry it waits
 * for the late packet instead of skipping it, up to [targetFrames] frames in total, so a link that is late
 * again and again (Bluetooth) costs a few gaps at the start of a call and not one every second.
 */
class JitterBuffer(
    private val targetFrames: Int = 3,
    private val maxFrames: Int = 8,
    private val frameSamples: Int = VoiceFormat.FRAME_SAMPLES,
    /** RTP clock ticks per PCM sample: 3 for Opus, whose timestamps run at 48 kHz. */
    private val ticksPerSample: Int = 1,
) {
    private val frame = frameSamples.toLong()
    /** By position in samples; [highestTs] alone counts in RTP ticks, which is where the 32 bits wrap. */
    private val packets = TreeMap<Long, ShortArray>()
    private var highestTs = -1L
    private var playTs = -1L
    private var playing = false
    private var emptyReads = 0
    private var highFor = 0
    /** Frames waited for late packets, not yet played off again. */
    private var waited = 0

    var underruns = 0L
        private set
    var dropped = 0L
        private set

    @Synchronized
    fun reset() {
        packets.clear()
        highestTs = -1
        playTs = -1
        playing = false
        emptyReads = 0
        waited = 0
    }

    /** [ts32] is the raw 32-bit RTP timestamp (as unsigned). */
    @Synchronized
    fun put(ts32: Long, samples: ShortArray) {
        val ticks = extend(ts32)
        val ts = Math.floorDiv(ticks, ticksPerSample.toLong())
        if (playing && ts + samples.size <= playTs) { dropped++; return }
        packets[ts] = samples
        if (ticks > highestTs) highestTs = ticks
    }

    /** Fills [out] with the next frame; returns false (and silence) when nothing was playable. */
    @Synchronized
    fun read(out: ShortArray): Boolean {
        out.fill(0)
        if (packets.isEmpty()) {
            if (playing && ++emptyReads >= targetFrames * 2) playing = false
            if (playing) { underruns++; if (waited < targetFrames) waited++ else playTs += frame }
            return false
        }
        val end = packets.lastKey() + packets.lastEntry().value.size
        if (!playing) {
            if (end - packets.firstKey() < targetFrames * frame) return false
            playing = true
            playTs = packets.firstKey()
            waited = 0
        }
        val backlog = (end - playTs) / frame
        if (backlog > maxFrames) {
            playTs = end - targetFrames * frame
            dropped++
            highFor = 0
            waited = 0
        } else if (backlog > targetFrames + 2) {
            // Delay that crept in (a Wi-Fi burst, a sender clock a bit fast) is played off quietly:
            // after a second of extra backlog, skip one frame. Keeps calls near the target delay.
            if (++highFor >= 50) { playTs += frame; dropped++; highFor = 0; if (waited > 0) waited-- }
        } else highFor = 0
        var got = false
        for (i in 0 until frameSamples) {
            val p = playTs + i
            val e = packets.floorEntry(p) ?: continue
            val off = (p - e.key).toInt()
            if (off < e.value.size) { out[i] = e.value[off]; got = true }
        }
        playTs += frame
        while (packets.isNotEmpty() && packets.firstKey() + packets.firstEntry().value.size <= playTs) packets.pollFirstEntry()
        if (got) emptyReads = 0 else underruns++
        return got
    }

    @Synchronized
    fun bufferedFrames(): Int {
        if (packets.isEmpty() || !playing) return 0
        return ((packets.lastKey() + packets.lastEntry().value.size - playTs) / frame).toInt()
    }

    private fun extend(ts32: Long): Long {
        if (highestTs < 0) return ts32
        val base = highestTs and 0xffffffffL.inv()
        var cand = base or ts32
        val half = 1L shl 31
        if (cand - highestTs > half) cand -= 1L shl 32 else if (highestTs - cand > half) cand += 1L shl 32
        return cand
    }
}
