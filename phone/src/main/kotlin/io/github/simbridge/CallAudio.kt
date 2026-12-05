package io.github.simbridge

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import io.github.sparkcyf.voicesipagent.voice.MediaPort
import kotlin.math.abs

/**
 * Moves call audio between this phone's mic/earpiece and the RTP stream from the SIM phone.
 * The mic is the clock: every 20 ms frame read from it is sent, and one frame from the jitter
 * buffer is played. Telecom already put the phone in communication mode, so routing
 * (earpiece / speaker / Bluetooth) follows Google's call screen.
 */
class CallAudio(
    /** Remembers which microphone source works on this phone (some phones silence the voice-call one). */
    private val prefs: Prefs? = null,
    /** Every microphone source stayed silent: tell the user what blocks it. */
    private val onMicBlocked: () -> Unit = {},
) {
    @Volatile var muted = false
    /** Set while the call is being recorded; gets both sides of every frame. */
    @Volatile var recorder: CallRecorder? = null
    /** Set during the call; hears the caller and may replace my voice with translated speech. */
    @Volatile var translator: CallTranslator? = null
    @Volatile private var running = false
    private var thread: Thread? = null

    var startedAt = 0L
        private set
    private var port: MediaPort? = null

    @Synchronized fun start(port: MediaPort) {
        if (running) return
        startedAt = System.currentTimeMillis(); this.port = port
        running = true
        thread = Thread({ run(port) }, "call-audio").also { it.start() }
    }

    /** How the last call sounded: length, gaps (missing audio) and late audio dropped, plus Wi-Fi. */
    fun quality(ctx: android.content.Context): CallQuality? {
        val p = port as? io.github.sparkcyf.voicesipagent.sip.media.RtpSession ?: return null
        if (startedAt == 0L) return null
        return CallQuality(System.currentTimeMillis(), (System.currentTimeMillis() - startedAt) / 1000,
            p.jitterUnderruns, p.jitterDropped, p.packetsReceived, WifiLink.local(ctx))
    }

    @Synchronized fun stop() {
        running = false
        thread?.join(600)
        thread = null
    }

    @SuppressLint("MissingPermission")
    private fun run(port: MediaPort) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val rate = port.format.sampleRate
        val n = port.format.frameSamples
        var rec: AudioRecord? = null
        var track: AudioTrack? = null
        val effects = ArrayList<android.media.audiofx.AudioEffect>()
        try {
            val inFmt = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
            val minRec = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            // Microphone sources to try, the one that worked last time first. Some phones (recent
            // Samsung with Galaxy AI call features) give other apps silence on the voice-call source.
            val sources = (listOfNotNull(prefs?.micSource) + MicSources.ORDER).distinct()
            var sourceAt = 0
            fun openMic(): AudioRecord {
                val r = AudioRecord.Builder().setAudioSource(sources[sourceAt])
                    .setAudioFormat(inFmt).setBufferSizeInBytes(maxOf(minRec, n * 2 * 6)).build()
                effects.forEach { runCatching { it.release() } }; effects.clear()
                if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(r.audioSessionId)?.let { it.enabled = true; effects += it }
                if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(r.audioSessionId)?.let { it.enabled = true; effects += it }
                r.startRecording()
                return r
            }
            val outFmt = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            val minPlay = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(outFmt).setBufferSizeInBytes(maxOf(minPlay, n * 2 * 6))
                .setTransferMode(AudioTrack.MODE_STREAM).build()
            // Ask for microphone access before opening it: a recorder opened while Android blocks
            // the mic (call answered from the lock screen, app in the background) stays silent.
            LinkService.ensureMic()
            rec = openMic()
            track.play()
            val buf = ShortArray(n)
            val zero = ShortArray(n)
            repeat(2) { track.write(zero, 0, n) }
            var upPeak = 0; var downPeak = 0; var frames = 0
            val silenced = runCatching { rec.activeRecordingConfiguration?.isClientSilenced }.getOrNull()
            AudioMeter.rate = rate
            Log.i("audio: started ${rate}Hz, aec=${effects.size}, micSilenced=$silenced, source=${MicSources.name(sources[sourceAt])}")
            // Mic watchdog: Android may silence the recorder (no mic access yet) or the audio server
            // may drop it (route change). Then reopen it, up to 10 times a call, at most every 3 s.
            var silentFrames = 0; var reopened = 0; var lastReopen = 0L; var triesOnSource = 0
            var heardFrames = 0; var saved = false; var warned = false
            fun reopen(why: String) {
                if (reopened >= 12 || System.currentTimeMillis() - lastReopen < 3000) return
                reopened++; lastReopen = System.currentTimeMillis(); silentFrames = 0
                // Two silent tries on one source: move to the next. All silent: warn once.
                val silence = why.startsWith("silenced") || why.startsWith("3 s")
                if (silence && ++triesOnSource >= 2) {
                    triesOnSource = 0
                    if (sourceAt < sources.size - 1) sourceAt++
                    else if (!warned) { warned = true; Log.w("audio: every microphone source is silent"); onMicBlocked() }
                }
                Log.w("audio: reopening the microphone ($why), source ${MicSources.name(sources[sourceAt])}")
                LinkService.micLost()
                LinkService.ensureMic()
                runCatching { rec?.stop() }; rec?.release()
                rec = runCatching { openMic() }.getOrElse { Log.w("audio: mic reopen failed", it); null }
            }
            while (running) {
                val mic = rec ?: run { Thread.sleep(20); reopen("no recorder"); null }
                var got = 0
                var err = 0
                while (mic != null && got < n && running) {
                    val r = mic.read(buf, got, n - got)
                    if (r <= 0) { err = r; break }
                    got += r
                }
                if (mic == null || got < n) {
                    if (err < 0) reopen("read error $err")
                    if (mic == null) java.util.Arrays.fill(buf, 0) else { Thread.sleep(5); continue }
                }
                if (frames % 50 == 0 && mic != null &&
                    runCatching { mic.activeRecordingConfiguration?.isClientSilenced }.getOrNull() == true) reopen("silenced by Android")
                // A real microphone is never exactly zero for 3 s; all-zero input means it's blocked.
                if (!muted && buf.all { it.toInt() == 0 }) { if (++silentFrames >= 150) reopen("3 s of digital silence") }
                else {
                    silentFrames = 0
                    // 3 s of real sound on a source other than the saved one: start there next call.
                    if (!saved && !muted && ++heardFrames >= 150) {
                        saved = true
                        if (prefs != null && prefs.micSource != sources[sourceAt]) {
                            prefs.micSource = sources[sourceAt]
                            Log.i("audio: microphone works with source ${MicSources.name(sources[sourceAt])}, saved")
                        }
                    }
                }
                val tr = translator
                val up = if (muted) zero else tr?.uplink(buf) ?: buf
                port.writeFrame(up.copyOf())
                val down = port.readFrame()
                val play = tr?.downlink(down) ?: down
                track.write(play, 0, play.size)
                tr?.heard(down)
                recorder?.write(up, down)
                if (++frames % 250 == 0) {  // every 5 s
                    Log.i("audio: upPeak=$upPeak downPeak=$downPeak muted=$muted")
                    upPeak = 0; downPeak = 0
                } else {
                    for (s in up) upPeak = maxOf(upPeak, abs(s.toInt()))
                    for (s in down) downPeak = maxOf(downPeak, abs(s.toInt()))
                    if (downPeak > AudioMeter.downMax) AudioMeter.downMax = downPeak
                    if (upPeak > AudioMeter.upMax) AudioMeter.upMax = upPeak
                }
            }
        } catch (t: Throwable) {
            Log.w("audio: failed", t)
        } finally {
            effects.forEach { runCatching { it.release() } }
            runCatching { rec?.stop() }; rec?.release()
            runCatching { track?.stop() }; track?.release()
            Log.i("audio: stopped")
        }
    }
}

/** Loudest samples heard in the current call (for the audio self-test). */
object AudioMeter {
    @Volatile var downMax = 0
    @Volatile var upMax = 0
    @Volatile var rate = 0
    fun reset() { downMax = 0; upMax = 0 }
}

/** One call's audio health; [gaps] and [late] count 20 ms frames. */
data class CallQuality(val at: Long, val seconds: Long, val gaps: Long, val late: Long, val packets: Long, val wifi: WifiLink?) {
    /** Share of the call with missing audio. */
    val lossPct get() = if (seconds <= 0) 0.0 else gaps * 2.0 / seconds   // 20 ms frames: gaps*0.02 s / seconds * 100
    val verdict get() = when { lossPct < 1 && late < seconds / 4 -> 0; lossPct < 4 -> 1; else -> 2 }   // good, fair, poor

    fun json(): String = org.json.JSONObject().put("at", at).put("s", seconds).put("g", gaps).put("l", late).put("p", packets)
        .put("w", wifi?.let { "${it.band}|${it.rssi}|${it.tx}|${it.rx}" } ?: "").toString()

    companion object {
        fun parse(s: String?): CallQuality? = runCatching {
            val o = org.json.JSONObject(s!!)
            val w = o.optString("w").split('|').takeIf { it.size == 4 }
            CallQuality(o.getLong("at"), o.getLong("s"), o.getLong("g"), o.getLong("l"), o.getLong("p"),
                w?.let { WifiLink("", if (it[0] == "5 GHz") 5200 else if (it[0] == "6 GHz") 6000 else 2400, it[1].toInt(), it[2].toInt(), it[3].toInt()) })
        }.getOrNull()
    }
}

/** Microphone sources SimBridge can record a call from, best first. */
object MicSources {
    val ORDER = listOf(MediaRecorder.AudioSource.VOICE_COMMUNICATION, MediaRecorder.AudioSource.MIC, MediaRecorder.AudioSource.VOICE_RECOGNITION)

    fun name(s: Int) = when (s) {
        MediaRecorder.AudioSource.VOICE_COMMUNICATION -> "voice-call"
        MediaRecorder.AudioSource.MIC -> "mic"
        MediaRecorder.AudioSource.VOICE_RECOGNITION -> "voice-recognition"
        else -> s.toString()
    }

    /**
     * Records [ms] from each source until one hears something; returns the source and its peak,
     * or null when all are silent (microphone blocked). Call off the main thread.
     */
    @SuppressLint("MissingPermission")
    fun test(ms: Int = 1500): Pair<Int, Int>? {
        val rate = 16000
        for (src in ORDER) {
            val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val r = runCatching { AudioRecord(src, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 6400)) }.getOrNull() ?: continue
            var peak = 0
            try {
                r.startRecording()
                val buf = ShortArray(320)
                val end = System.currentTimeMillis() + ms
                while (System.currentTimeMillis() < end) {
                    val n = r.read(buf, 0, buf.size)
                    if (n <= 0) break
                    for (i in 0 until n) peak = maxOf(peak, abs(buf[i].toInt()))
                }
            } catch (_: Exception) {
            } finally { runCatching { r.stop() }; r.release() }
            if (peak > 0) return src to peak
        }
        return null
    }
}
