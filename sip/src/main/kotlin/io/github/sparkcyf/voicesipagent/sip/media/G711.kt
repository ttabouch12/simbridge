package io.github.sparkcyf.voicesipagent.sip.media

/** ITU-T G.711 mu-law / A-law with precomputed decode tables. */
object G711 {
    private val ulawToPcm = ShortArray(256) { decodeUlaw(it).toShort() }
    private val alawToPcm = ShortArray(256) { decodeAlaw(it).toShort() }

    fun ulawDecode(b: Byte): Short = ulawToPcm[b.toInt() and 0xff]
    fun alawDecode(b: Byte): Short = alawToPcm[b.toInt() and 0xff]

    fun ulawEncode(pcm: Short): Byte {
        val bias = 0x84
        var s = pcm.toInt()
        val sign = if (s < 0) { s = -s; 0x80 } else 0
        if (s > 32635) s = 32635
        s += bias
        var exp = 7
        var mask = 0x4000
        while (exp > 0 && (s and mask) == 0) { exp--; mask = mask shr 1 }
        val mant = (s shr (exp + 3)) and 0x0f
        return (sign or (exp shl 4) or mant).inv().toByte()
    }

    fun alawEncode(pcm: Short): Byte {
        var s = pcm.toInt()
        val sign = if (s >= 0) 0x80 else { s = -s - 1; 0 }
        if (s > 32767) s = 32767
        val out = if (s < 256) {
            s shr 4
        } else {
            var exp = 7
            var mask = 0x4000
            while ((s and mask) == 0) { exp--; mask = mask shr 1 }
            (exp shl 4) or ((s shr (exp + 3)) and 0x0f)
        }
        return ((sign or out) xor 0x55).toByte()
    }

    private fun decodeUlaw(v: Int): Int {
        val u = v.inv() and 0xff
        val sign = u and 0x80
        val exp = (u shr 4) and 0x07
        val mant = u and 0x0f
        val mag = (((mant shl 3) + 0x84) shl exp) - 0x84
        return if (sign != 0) -mag else mag
    }

    private fun decodeAlaw(v: Int): Int {
        val a = v xor 0x55
        val sign = a and 0x80
        val exp = (a shr 4) and 0x07
        val mant = a and 0x0f
        val mag = if (exp == 0) (mant shl 4) + 8 else ((mant shl 4) + 0x108) shl (exp - 1)
        return if (sign != 0) mag else -mag
    }
}

/**
 * Payload formats. G.711 is 8 kHz narrowband. L16/16000 (RFC 3551 linear PCM, big-endian) is
 * uncompressed 16 kHz wideband ("HD voice"): ~256 kbit/s, fine on Wi-Fi between two phones.
 * PCMU/16000 is the same 16 kHz sound in half the data (mu-law samples), for the Bluetooth link.
 * Opus takes a quarter of that. It is the only one with a memory, so it needs an [OpusFactory] instead of
 * [encode] and [decode], and its RTP clock always runs at 48 kHz (RFC 7587) while our PCM stays at 16 kHz.
 */
enum class AudioCodec(
    val payloadType: Int,
    val encodingName: String,
    /** RTP timestamps (and DTMF durations) count in this. */
    val clockRate: Int,
    /** Sample rate of the PCM that goes in and comes out. */
    val pcmRate: Int = clockRate,
    /** As written in SDP; Opus says 2 even for mono. */
    val channels: Int = 1,
) {
    PCMU(0, "PCMU", 8000),
    PCMA(8, "PCMA", 8000),
    L16_16K(118, "L16", 16000),
    PCMU_16K(119, "PCMU", 16000),
    OPUS(120, "opus", 48000, 16000, 2);

    /** PCM samples per 20 ms frame. */
    val frameSamples: Int get() = pcmRate / 50

    /** RTP clock ticks per 20 ms frame. */
    val frameTicks: Int get() = clockRate / 50

    /** Bytes one sample takes on the wire (not for Opus). */
    val bytesPerSample: Int get() = if (this == L16_16K) 2 else 1

    val isDynamic: Boolean get() = payloadType >= 96

    fun encode(pcm: ShortArray, out: ByteArray, offset: Int = 0) {
        when (this) {
            PCMU, PCMU_16K -> for (i in pcm.indices) out[offset + i] = G711.ulawEncode(pcm[i])
            PCMA -> for (i in pcm.indices) out[offset + i] = G711.alawEncode(pcm[i])
            L16_16K -> for (i in pcm.indices) {
                val v = pcm[i].toInt()
                out[offset + 2 * i] = (v shr 8).toByte(); out[offset + 2 * i + 1] = v.toByte()
            }
            OPUS -> error("needs an OpusEncoder")
        }
    }

    fun decode(data: ByteArray, offset: Int, length: Int): ShortArray = when (this) {
        PCMU, PCMU_16K -> ShortArray(length) { G711.ulawDecode(data[offset + it]) }
        PCMA -> ShortArray(length) { G711.alawDecode(data[offset + it]) }
        L16_16K -> ShortArray(length / 2) { ((data[offset + 2 * it].toInt() shl 8) or (data[offset + 2 * it + 1].toInt() and 0xff)).toShort() }
        OPUS -> error("needs an OpusDecoder")
    }

    companion object {
        /** Those that work everywhere, without an [OpusFactory]. */
        val BUILT_IN: List<AudioCodec> = entries - OPUS

        fun byName(name: String, rate: Int = 8000, channels: Int = 1): AudioCodec? =
            entries.firstOrNull { it.encodingName.equals(name, ignoreCase = true) && it.clockRate == rate && it.channels == channels }
    }
}
