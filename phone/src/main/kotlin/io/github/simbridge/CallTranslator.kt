package io.github.simbridge

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import kotlin.math.max
import kotlin.math.sqrt

/** OFF: nothing. CAPTIONS: the caller's speech shows translated. VOICE: also, my speech is spoken to them translated. */
enum class TranslateMode { OFF, CAPTIONS, VOICE }

/** One line: who spoke, what was heard, and its translation (null while translating). */
data class Caption(val id: Long, val fromCaller: Boolean, val heard: String, val translated: String?)

/** Captions of the current (or last) call, shown by CaptionActivity and the floating bubble. Main thread only. */
object Captions {
    val lines = mutableStateListOf<Caption>()
    var info by mutableStateOf("")
    var mode by mutableStateOf(TranslateMode.OFF)
    private val main = Handler(Looper.getMainLooper())
    /** Told about every new or changed line (main thread): the call notification shows it on the lock screen. */
    @Volatile var onChange: ((Caption) -> Unit)? = null
    fun add(c: Caption) { main.post { lines += c; if (lines.size > 300) lines.removeAt(0); onChange?.invoke(c) } }
    fun update(id: Long, translated: String) {
        main.post { val i = lines.indexOfFirst { it.id == id }; if (i >= 0) { lines[i] = lines[i].copy(translated = translated); onChange?.invoke(lines[i]) } }
    }
    /** The line being spoken right now (one per direction); the final caption replaces it. */
    fun live(fromCaller: Boolean, heard: String, translated: String?) {
        main.post {
            val c = Caption(if (fromCaller) LIVE_CALLER else LIVE_ME, fromCaller, heard, translated)
            val i = lines.indexOfFirst { it.id == c.id }
            if (i >= 0) lines[i] = c else lines += c
            onChange?.invoke(c)
        }
    }
    /** Removes a line that turned out not to be speech meant for the call (noise, a background voice). */
    fun remove(id: Long) { main.post { lines.removeAll { it.id == id } } }
    fun endLive(fromCaller: Boolean) { main.post { lines.removeAll { it.id == if (fromCaller) LIVE_CALLER else LIVE_ME } } }
    private const val LIVE_CALLER = -1L
    private const val LIVE_ME = -2L
    fun say(s: String) { main.post { info = s } }
    fun showMode(m: TranslateMode) { main.post { mode = m } }
    fun clear() { main.post { lines.clear(); info = "" } }
}

/**
 * Translates one call. The audio thread only measures loudness and queues finished utterances;
 * recognition, translation and speech run on one worker per direction, so the call never stutters.
 */
class CallTranslator(private val ctx: Context, private val prefs: Prefs, private val rate: Int, private val frame: Int) {
    private val callerLang = prefs.callerLang
    private val myLang = prefs.myLang
    private val speech = Speech(ctx, prefs)
    private val callerJobs = Executors.newSingleThreadExecutor()
    private val myJobs = Executors.newSingleThreadExecutor()
    // Translation and speech of a finished line run apart from recognition, so the next
    // sentence is already being recognized while this one is translated.
    private val callerMt = Executors.newSingleThreadExecutor()
    private val myMt = Executors.newSingleThreadExecutor()
    // Live captions: what is being said right now, before the sentence ends.
    private val liveJobs = Executors.newSingleThreadExecutor()
    private val liveBusy = java.util.concurrent.atomic.AtomicBoolean()
    private val live = prefs.liveCaptions && speech.canLive
    /** Sentence counters (caller, me): a live result for a sentence that already ended is dropped. */
    private val callerGen = AtomicLong()
    private val myGen = AtomicLong()
    // Voice filter: a speech detector instead of loudness, and only the main talker on each side.
    private val filter = prefs.voiceFilter
    /** Gemini Live Translate: speech to speech in a voice like the speaker's, instead of the steps below. */
    private val useLive = prefs.liveTranslate && prefs.geminiKey.isNotBlank()
    private val callerVad = if (filter) SileroVad.create(ctx, rate) else null
    private val myVad = if (filter) SileroVad.create(ctx, rate) else null
    private val callerLevel = LevelGate()
    private val myLevel = LevelGate()
    private val theirs = Segmenter(rate, prefs.pauseMs, callerVad, onPartial = if (live) ({ pcm: ShortArray -> partial(pcm, fromCaller = true) }) else null) { pcm, level ->
        callerGen.incrementAndGet()
        if (filter && !callerLevel.accept(level)) { Captions.endLive(true); Log.i("translate: skipped quiet background speech (caller side)") }
        else runCatching { callerJobs.execute { handle(pcm, fromCaller = true) } }
    }
    private val mine = Segmenter(rate, prefs.pauseMs, myVad, onPartial = if (live) ({ pcm: ShortArray -> partial(pcm, fromCaller = false) }) else null) { pcm, level ->
        myGen.incrementAndGet()
        if (filter && !myLevel.accept(level)) { Captions.endLive(false); Log.i("translate: skipped quiet background speech (my side)") }
        else runCatching { myJobs.execute { handle(pcm, fromCaller = false) } }
    }
    // Natural voices: spoken on their own thread per direction, sentence by sentence as the translation arrives.
    private val natural = NaturalVoice(prefs)
    private val callerTts = Executors.newSingleThreadExecutor()
    private val myTts = Executors.newSingleThreadExecutor()
    private val callerPitch = ArrayDeque<Double>()
    private val myPitch = ArrayDeque<Double>()
    private var liveCaller: LiveTranslate? = null
    private var liveMine: LiveTranslate? = null
    private val hangMs = IntArray(2)
    /** Before an outgoing call is answered: captions only, nothing is spoken (operator messages). */
    @Volatile var early = false
    // Echo guard: what was just played into my ear can leak into my mic and get translated back.
    private val echo = EchoGuard()
    private val echoes = ArrayDeque<Pair<Long, List<String>>>()
    /** Translated speech for the caller, and for me, in call-sized frames (up to 60 s each). */
    private val toCaller = LinkedBlockingQueue<ShortArray>(3000)
    private val toMe = LinkedBlockingQueue<ShortArray>(3000)
    private val silence = ShortArray(frame)
    private val recent = ArrayDeque<String>()
    private val seq = AtomicLong()
    private var voice: Voice? = null

    @Volatile var mode: TranslateMode = prefs.translateMode
        set(v) {
            field = v
            Captions.showMode(v)
            if (v == TranslateMode.VOICE || prefs.speakToMe) runCatching { myJobs.execute { voice() } }   // warm up TTS
        }

    init {
        Captions.showMode(mode)
        if (mode == TranslateMode.VOICE || prefs.speakToMe) myJobs.execute { voice() }
        Thread({ speech.warmUp() }, "translate-warmup").start()
    }

    /** Audio thread: one frame of the caller's voice, as received. */
    fun heard(down: ShortArray) {
        if (mode == TranslateMode.OFF) return
        if (useLive) liveSession(fromCaller = true)?.push(gated(down, callerVad, 0)) else theirs.push(down)
    }

    /** Audio thread: what I hear; translations read to me are mixed over the (quieter) caller. */
    fun downlink(down: ShortArray): ShortArray {
        if (mode == TranslateMode.OFF) { toMe.clear(); return down }
        val t = toMe.poll() ?: return down.also { echo.played(Pcm.rms(it)) }
        // While I talk, the translation in my ear goes quiet so the mic doesn't pick it up.
        val gain = if (mode == TranslateMode.VOICE && echo.meTalking) 0.3 else 1.0
        val out = ShortArray(down.size) { i -> (down[i] * 0.3 + t[i] * gain).toInt().coerceIn(-32768, 32767).toShort() }
        echo.played(Pcm.rms(out))
        return out
    }

    private var frames = 0
    @Volatile private var offline = false

    private fun noInternet(): Boolean = !prefs.translateOnDevice && runCatching {
        val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java)
        cm.activeNetwork?.let(cm::getNetworkCapabilities)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) != true
    }.getOrDefault(false)

    /** Audio thread: one frame from my mic; returns what the caller hears instead. */
    fun uplink(mic: ShortArray): ShortArray {
        if (frames++ % 100 == 0) offline = noInternet()
        // Without internet (on the Bluetooth link, for example) no translation would come: the caller
        // must hear my own voice then, not silence.
        if (mode != TranslateMode.VOICE || offline) { toCaller.clear(); return mic }
        // Only my own voice is translated, not the caller or a translation leaking from the earpiece.
        val me = echo.isMe(Pcm.rms(mic))
        if (useLive) liveSession(fromCaller = false)?.push(if (me) gated(mic, myVad, 1) else ShortArray(mic.size))
        else mine.push(if (me) mic else ShortArray(mic.size))
        return toCaller.poll() ?: silence
    }

    fun close() {
        callerJobs.shutdownNow(); myJobs.shutdownNow(); callerMt.shutdownNow(); myMt.shutdownNow(); liveJobs.shutdownNow()
        callerTts.shutdownNow(); myTts.shutdownNow()
        synchronized(this) {
            voice?.shutdown(); voice = null
            liveCaller?.close(); liveCaller = null; liveMine?.close(); liveMine = null
        }
        callerVad?.close(); myVad?.close()
    }

    @Synchronized private fun voice(): Voice = voice ?: Voice(ctx).also { voice = it }

    /** The Live Translate session for one direction, opened on first use. */
    @Synchronized private fun liveSession(fromCaller: Boolean): LiveTranslate? {
        if (fromCaller) return liveCaller ?: LiveTranslate(prefs.geminiKey, myLang, rate, true) { pcm ->
            if (prefs.speakToMe && !early) liveToMe.add(pcm)
        }.also { liveCaller = it }
        return liveMine ?: LiveTranslate(prefs.geminiKey, callerLang, rate, false) { pcm ->
            if (mode == TranslateMode.VOICE) liveToCaller.add(pcm)
        }.also { liveMine = it }
    }
    private val liveToMe = FrameSink(toMe, frame)
    private val liveToCaller = FrameSink(toCaller, frame)

    /** Audio thread: the frame while someone is talking (plus 600 ms), silence otherwise. */
    private fun gated(x: ShortArray, vad: SileroVad?, side: Int): ShortArray {
        if (vad == null) return x
        vad.push(x)
        if (vad.prob > 0.5f) hangMs[side] = 600 else hangMs[side] -= x.size * 1000 / rate
        return if (hangMs[side] > 0) x else ShortArray(x.size)
    }

    private fun words(t: String) = t.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 }

    /** Remembers words just spoken into my ear, to recognize them if my mic hears them again. */
    private fun rememberEcho(text: String) {
        val w = words(text)
        if (w.isNotEmpty()) synchronized(echoes) { echoes.addLast(System.currentTimeMillis() to w); while (echoes.size > 12) echoes.removeFirst() }
    }

    /** My mic "heard" mostly the words of a translation played to me in the last 30 s: a loop, not me. */
    private fun isEcho(heard: String): Boolean {
        val w = words(heard)
        if (w.size < 2) return false
        val now = System.currentTimeMillis()
        val recent = synchronized(echoes) {
            echoes.removeAll { now - it.first > 30_000 }
            echoes.flatMap { it.second }.toHashSet()
        }
        return w.count { it in recent } * 10 >= w.size * 6
    }

    /** Voice-matched speech: remembers whether each side sounds male or female. */
    private fun notePitch(pcm: ShortArray, fromCaller: Boolean) {
        val f = Pitch.median(pcm, rate)
        if (f <= 0) return
        val q = if (fromCaller) callerPitch else myPitch
        synchronized(q) { q.addLast(f); while (q.size > 5) q.removeFirst() }
    }

    private fun male(fromCaller: Boolean): Boolean? {
        val q = if (fromCaller) callerPitch else myPitch
        val v = synchronized(q) { q.sorted() }
        return if (v.isEmpty()) null else v[v.size / 2] < 165
    }

    /** Speaks one piece of a translation on this direction's voice thread, in order. */
    private fun speak(text: String, to: String, target: LinkedBlockingQueue<ShortArray>, fromCaller: Boolean) {
        runCatching {
            (if (fromCaller) callerTts else myTts).execute {
                val t0 = System.currentTimeMillis()
                val sink = FrameSink(target, frame)
                // More than 2.5 s still waiting to be played: speak faster to catch up with a nonstop talker.
                val fast = target.size.toLong() * frame * 1000 / rate > 2500
                val ok = natural.speak(text, to, toCaller = !fromCaller, male = male(fromCaller), fast = fast, rate = rate) { sink.add(it) }
                if (!ok) voice().synth(text, to, rate, if (fast) 1.3f else 1.1f)?.let { sink.add(it) }
                sink.flush()
                Log.i("translate: voice ${if (fromCaller) "to me" else "to caller"} ${System.currentTimeMillis() - t0}ms (${prefs.voiceEngine.name.lowercase()})")
            }
        }
    }

    /** Audio thread: the sentence so far. One live job at a time; extra ones are skipped. */
    private fun partial(pcm: ShortArray, fromCaller: Boolean) {
        if (mode == TranslateMode.OFF || !liveBusy.compareAndSet(false, true)) return
        val gen = if (fromCaller) callerGen else myGen
        val g = gen.get()
        runCatching {
            liveJobs.execute {
                try {
                    val from = if (fromCaller) callerLang else myLang
                    val to = if (fromCaller) myLang else callerLang
                    val heard = speech.transcribeLive(pcm, rate, from)?.trim().orEmpty()
                    if (heard.isNotEmpty() && !Speech.isJunk(heard) && gen.get() == g) {
                        Captions.live(fromCaller, heard, null)
                        speech.translateLive(heard, from, to) { soFar -> if (gen.get() == g && !Speech.isSkip(soFar)) Captions.live(fromCaller, heard, soFar) }
                    }
                } finally {
                    liveBusy.set(false)
                }
            }
        }.onFailure { liveBusy.set(false) }
    }

    private fun handle(pcm: ShortArray, fromCaller: Boolean) {
        if (mode == TranslateMode.OFF) return
        val from = if (fromCaller) callerLang else myLang
        val t0 = System.currentTimeMillis()
        val heard = speech.transcribe(pcm, rate, from)?.trim().orEmpty()
        val t1 = System.currentTimeMillis()
        Captions.endLive(fromCaller)
        if (heard.isEmpty() || Speech.isJunk(heard)) return
        if (!fromCaller && isEcho(heard)) { Log.i("translate: skipped my mic hearing the translation played to me"); return }
        if (prefs.voiceEngine != VoiceEngine.SYSTEM) notePitch(pcm, fromCaller)
        val id = seq.incrementAndGet()
        Captions.add(Caption(id, fromCaller, heard, null))   // show what was heard right away
        val audioMs = pcm.size * 1000L / rate
        runCatching { (if (fromCaller) callerMt else myMt).execute { finish(id, heard, fromCaller, audioMs, t1 - t0) } }
    }

    /** Translates one recognized line (shown as it is written) and speaks it where asked, sentence by sentence. */
    private fun finish(id: Long, heard: String, fromCaller: Boolean, audioMs: Long, sttMs: Long) {
        val from = if (fromCaller) callerLang else myLang
        val to = if (fromCaller) myLang else callerLang
        val t1 = System.currentTimeMillis()
        val context = synchronized(recent) { recent.toList() }
        val target = when {
            !fromCaller && mode == TranslateMode.VOICE -> toCaller
            fromCaller && prefs.speakToMe && !early -> toMe
            else -> null
        }
        // Finished sentences are spoken while the rest is still being translated.
        var spoken = 0
        var firstVoice = 0L
        fun speakUpTo(text: String, all: Boolean) {
            if (target == null || Speech.isSkip(text)) return
            val end = if (all) text.length else sentenceEnd(text, spoken)
            if (end <= spoken) return
            val piece = text.substring(spoken, end).trim()
            spoken = end
            if (piece.isEmpty()) return
            if (firstVoice == 0L) firstVoice = System.currentTimeMillis()
            if (fromCaller) rememberEcho(piece)
            speak(piece, to, target, fromCaller)
        }
        var streamed = ""
        val raw = speech.translate(heard, from, to, context) { soFar ->
            if (!Speech.isSkip(soFar)) { Captions.update(id, soFar); streamed = soFar; speakUpTo(soFar, all = false) }
        }
        val t2 = System.currentTimeMillis()
        if (raw != null && Speech.isSkip(raw)) {
            Captions.remove(id)
            Log.i("translate: skipped a line that wasn't meant for the call")
            return
        }
        val said = raw?.trim()
        Captions.update(id, said ?: "(not translated)")
        synchronized(recent) { recent.addLast(heard); while (recent.size > 3) recent.removeFirst() }
        if (!said.isNullOrEmpty()) {
            // A retried (non-streamed) answer can differ from what was already spoken: then say only new text.
            if (spoken == 0 || raw.startsWith(streamed.substring(0, minOf(spoken, streamed.length)))) speakUpTo(raw, all = true)
        }
        val voiceMs = if (firstVoice == 0L) 0L else firstVoice - t1
        Log.i("translate: ${if (fromCaller) "caller" else "me"} audio=${audioMs}ms stt=${sttMs}ms mt=${t2 - t1}ms first-voice-queued=${voiceMs}ms")
    }

    /** End of the last whole sentence after [from], if the piece is long enough to be worth its own request. */
    private fun sentenceEnd(text: String, from: Int): Int {
        var end = -1
        for (i in from until text.length - 1) {
            if (text[i] in ".!?…。؟" && text[i + 1].isWhitespace()) end = i + 1
        }
        return if (end > 0 && end - from >= 40) end else from
    }

}

/**
 * Cuts 20 ms frames into utterances by loudness: starts on speech (with 300 ms lead-in),
 * ends after [pauseMs] of quiet (350 ms once a sentence runs past 4 s) or 12 s. The noise floor adapts so line hiss doesn't count as speech.
 */
class Segmenter(private val rate: Int, private val pauseMs: Int, private val vad: SileroVad? = null,
                private val onPartial: ((ShortArray) -> Unit)? = null,
                private val onUtterance: (pcm: ShortArray, level: Double) -> Unit) {
    private var levelSum = 0.0
    private var levelFrames = 0
    private var nextPartialMs = FIRST_PARTIAL_MS
    private val lead = ArrayDeque<ShortArray>()
    private val out = ArrayList<ShortArray>()
    private var speaking = false
    private var loudMs = 0
    private var quietMs = 0
    private var floor = 200.0

    fun push(frame: ShortArray) {
        val f = frame.copyOf()
        val ms = f.size * 1000 / rate
        val level = rms(f)
        val loud = if (vad != null) {
            // Speech detector: hysteresis so a sentence isn't cut at a soft syllable.
            vad.push(f)
            level > MIN_LEVEL / 3 && vad.prob > if (speaking) 0.35f else 0.5f
        } else level > max(MIN_LEVEL, floor * 3)
        if (loud) { levelSum += level; levelFrames++ }
        if (!speaking) {
            if (!loud) floor = floor * 0.95 + level * 0.05
            lead.addLast(f)
            while (lead.size * ms > 300) lead.removeFirst()
            if (loud) { speaking = true; loudMs = ms; quietMs = 0; nextPartialMs = FIRST_PARTIAL_MS; out.addAll(lead); lead.clear() }
            else { levelSum = 0.0; levelFrames = 0 }
            return
        }
        out += f
        if (loud) { loudMs += ms; quietMs = 0 } else quietMs += ms
        val lenMs = out.size * ms
        // A long sentence ends on a shorter pause, so its translation doesn't wait for a full stop.
        val pause = if (lenMs > 3000) minOf(pauseMs, SHORT_PAUSE_MS) else pauseMs
        // Someone who talks without stopping is translated in chunks: cut at the next breath or
        // soft syllable after 3 s, and at 6 s whatever happens, then carry on listening.
        val avg = if (levelFrames > 0) levelSum / levelFrames else level
        val dip = !loud || (vad != null && vad.prob < 0.5f) || level < avg * 0.4
        val chunk = (lenMs >= SOFT_MS && dip) || lenMs >= HARD_MS
        if (quietMs >= pause || chunk) {
            if (loudMs >= 300) onUtterance(Pcm.concat(out), avg)
            speaking = quietMs < pause    // still talking: the next chunk starts right away
            levelSum = 0.0; levelFrames = 0
            loudMs = 0; quietMs = 0; nextPartialMs = FIRST_PARTIAL_MS
            out.clear()
        } else if (onPartial != null && loud && lenMs >= nextPartialMs) {
            nextPartialMs = lenMs + PARTIAL_EVERY_MS
            onPartial(Pcm.concat(out))
        }
    }

    private fun rms(f: ShortArray): Double {
        var s = 0.0
        for (v in f) s += v.toDouble() * v
        return sqrt(s / max(1, f.size))
    }

    private companion object {
        const val MIN_LEVEL = 300.0
        const val FIRST_PARTIAL_MS = 2000
        const val PARTIAL_EVERY_MS = 3000
        const val SHORT_PAUSE_MS = 200
        const val SOFT_MS = 3000
        const val HARD_MS = 6000
    }
}

/** Small PCM16 helpers: join, resample, WAV in and out. */
object Pcm {
    fun rms(f: ShortArray): Double {
        var s = 0.0
        for (v in f) s += v.toDouble() * v
        return kotlin.math.sqrt(s / maxOf(1, f.size))
    }

    fun concat(parts: List<ShortArray>): ShortArray {
        val all = ShortArray(parts.sumOf { it.size })
        var o = 0
        for (p in parts) { System.arraycopy(p, 0, all, o, p.size); o += p.size }
        return all
    }

    /** Linear resampling; when going down, averages each window first so 24 kHz TTS doesn't alias at 8 kHz. */
    fun resample(x: ShortArray, from: Int, to: Int): ShortArray {
        if (from == to || x.isEmpty()) return x
        val ratio = from.toDouble() / to
        val n = (x.size / ratio).toInt()
        return ShortArray(n) { i ->
            val p = i * ratio
            if (ratio > 1) {
                val a = p.toInt(); val b = minOf(x.size, (p + ratio).toInt().coerceAtLeast(a + 1))
                var s = 0L
                for (j in a until b) s += x[j]
                (s / (b - a)).toInt().toShort()
            } else {
                val j = p.toInt(); val t = p - j
                val a = x[minOf(j, x.size - 1)]; val b = x[minOf(j + 1, x.size - 1)]
                (a + (b - a) * t).toInt().toShort()
            }
        }
    }

    /** Little-endian 16-bit PCM bytes to samples (an odd last byte is ignored). */
    fun fromBytes(b: ByteArray): ShortArray {
        val bb = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return ShortArray(bb.remaining()).also { bb.get(it) }
    }

    fun bytes(x: ShortArray): ByteArray {
        val b = ByteArray(x.size * 2)
        for (i in x.indices) { b[2 * i] = x[i].toInt().toByte(); b[2 * i + 1] = (x[i].toInt() shr 8).toByte() }
        return b
    }

    fun wav(x: ShortArray, rate: Int): ByteArray {
        val data = bytes(x)
        val h = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()).putInt(36 + data.size).put("WAVE".toByteArray())
        h.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        h.put("data".toByteArray()).putInt(data.size)
        return h.array() + data
    }

    /** Reads a 16-bit PCM WAV (first channel) and resamples it to [rate]. */
    fun readWav(file: java.io.File, rate: Int): ShortArray? {
        val b = java.nio.ByteBuffer.wrap(file.readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        if (b.remaining() < 12) return null
        b.position(12)
        var src = 0; var ch = 1
        while (b.remaining() >= 8) {
            val id = ByteArray(4).also { b.get(it) }.decodeToString()
            var len = b.int
            if (id == "fmt ") {
                val start = b.position()
                b.short; ch = b.short.toInt(); src = b.int
                b.position(start + len)
            } else if (id == "data") {
                if (len <= 0 || len > b.remaining()) len = b.remaining()
                if (src == 0) return null
                val n = len / 2 / ch
                val x = ShortArray(n) { i -> b.getShort(b.position() + i * 2 * ch) }
                return resample(x, src, rate)
            } else {
                b.position(minOf(b.limit(), b.position() + len + (len and 1)))
            }
        }
        return null
    }
}
