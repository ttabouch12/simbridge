package io.github.simbridge

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import io.github.sparkcyf.voicesipagent.voice.MediaPort

/**
 * Plays what the SIM phone hears before an outgoing call is answered: operator messages such as
 * "the number you called can't be reached". Listen-only: the microphone stays closed and silence is
 * sent back. Captions get the audio too, when translation is on. Stopped once the call is answered.
 */
class EarlyAudio(
    private val translator: () -> CallTranslator?,
    /** Called once when real sound arrives, so the local ringback tone can stop. */
    private val onSound: () -> Unit,
) {
    @Volatile private var running = false
    private var thread: Thread? = null

    @Synchronized fun start(port: MediaPort) {
        if (running) return
        running = true
        thread = Thread({ run(port) }, "early-audio").also { it.start() }
    }

    @Synchronized fun stop() {
        running = false
        thread?.join(600)
        thread = null
    }

    private fun run(port: MediaPort) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val rate = port.format.sampleRate
        val n = port.format.frameSamples
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(maxOf(min, n * 2 * 6)).setTransferMode(AudioTrack.MODE_STREAM).build()
        }.getOrElse { Log.w("early audio: no playback", it); return }
        val zero = ShortArray(n)
        var loudFrames = 0
        var heardSound = false
        try {
            track.play()
            repeat(2) { track.write(zero, 0, n) }
            Log.i("early audio: started ${rate}Hz")
            while (running) {
                port.writeFrame(zero.copyOf())
                val down = port.readFrame()
                // 200 ms of clear sound: the network is playing something, so stop our own ringback.
                if (!heardSound) {
                    if (Pcm.rms(down) > 300) { if (++loudFrames >= 10) { heardSound = true; onSound() } } else loudFrames = 0
                }
                translator()?.heard(down)
                track.write(down, 0, down.size)   // blocking: paces the loop at the call's rate
            }
        } catch (t: Throwable) {
            Log.w("early audio stopped", t)
        } finally {
            runCatching { track.stop() }
            track.release()
            Log.i("early audio: stopped")
        }
    }
}
