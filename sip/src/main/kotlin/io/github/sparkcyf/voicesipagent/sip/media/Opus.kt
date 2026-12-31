package io.github.sparkcyf.voicesipagent.sip.media

import java.io.Closeable

/**
 * Where Opus comes from. This module has no codec of its own: the apps hand in Android's (AndroidOpus),
 * the tests a fake one. Each encoder or decoder belongs to one direction of one call and to one thread.
 */
interface OpusFactory {
    /** False until a codec was really made and tried on this phone, and again once making one fails. */
    val ready: Boolean

    /** Throws when the phone can't make one (right now). */
    fun encoder(): OpusEncoder
    fun decoder(): OpusDecoder
}

/**
 * 20 ms of 16 kHz PCM in, one packet out. A codec may hand a packet over a call or two later, so every
 * frame carries its RTP timestamp along. May wait a few milliseconds, never longer than a frame; a frame
 * that would take longer is dropped. Throws when the codec broke: then it is closed and replaced.
 */
interface OpusEncoder : Closeable {
    /** [out]: timestamp, buffer, length. The buffer is only valid during the call. */
    fun encode(pcm: ShortArray, timestamp: Long, out: (Long, ByteArray, Int) -> Unit)
}

/** One packet in, 20 ms of 16 kHz PCM out; same rules as [OpusEncoder]. */
interface OpusDecoder : Closeable {
    fun decode(data: ByteArray, offset: Int, length: Int, timestamp: Long, out: (Long, ShortArray) -> Unit)
}

/**
 * Checks a packet from the network before the phone's codec gets to see it (RFC 6716 section 3): a broken
 * one can put the codec into an error state, and it would have to be started again in the middle of the call.
 */
object OpusPacket {
    /** The largest single frame Opus allows; ours have about 80 bytes. */
    const val MAX_BYTES = 1275

    /** 20 ms of silence, for when there is no encoder: keeps the other phone from hanging up. */
    val SILENCE = byteArrayOf(0xf8.toByte(), 0xff.toByte(), 0xfe.toByte())

    /** True for a well-formed packet of exactly 20 ms, the only length SimBridge sends. */
    fun valid(b: ByteArray, offset: Int, length: Int): Boolean =
        length in 1..MAX_BYTES && offset >= 0 && offset + length <= b.size && ticks(b, offset, length) == 960

    /** Length in 48 kHz ticks, or -1 if the packet doesn't add up. */
    private fun ticks(b: ByteArray, offset: Int, length: Int): Int {
        val end = offset + length
        val toc = b[offset].toInt() and 0xff
        val config = toc shr 3
        val frame = when {
            config < 12 -> intArrayOf(480, 960, 1920, 2880)[config and 3]   // speech (SILK)
            config < 16 -> intArrayOf(480, 960)[config and 1]               // both
            else -> 120 shl (config and 3)                                  // music (CELT)
        }
        var p = offset + 1

        /** A frame length written in one or two bytes; -1 when cut off. */
        fun size(): Int {
            if (p >= end) return -1
            val a = b[p++].toInt() and 0xff
            if (a < 252) return a
            if (p >= end) return -1
            return a + 4 * (b[p++].toInt() and 0xff)
        }
        when (toc and 3) {
            0 -> return frame
            1 -> return if ((end - p) % 2 == 0) 2 * frame else -1
            2 -> {
                val first = size()
                return if (first >= 0 && first <= end - p) 2 * frame else -1
            }
        }
        // Any number of frames, with optional padding: also how an encoder fills up to a constant size.
        if (p >= end) return -1
        val head = b[p++].toInt() and 0xff
        val count = head and 0x3f
        if (count == 0 || count * frame > 5760) return -1
        var padding = 0
        if (head and 0x40 != 0) while (true) {
            if (p >= end) return -1
            val n = b[p++].toInt() and 0xff
            padding += if (n == 255) 254 else n
            if (n != 255) break
        }
        if (head and 0x80 != 0) {
            var sum = 0
            repeat(count - 1) { val n = size(); if (n < 0) return -1; sum += n }
            if (sum > end - p - padding) return -1
        } else if (end - p - padding < 0 || (end - p - padding) % count != 0) return -1
        return count * frame
    }
}
