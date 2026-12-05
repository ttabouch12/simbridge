package io.github.simbridge

import android.util.Base64
import androidx.annotation.StringRes
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Who reads translations aloud. */
enum class VoiceEngine(@StringRes val title: Int, @StringRes val note: Int) {
    SYSTEM(R.string.voice_system, R.string.voice_system_n),
    GEMINI(R.string.voice_gemini, R.string.voice_gemini_n),
    ELEVENLABS(R.string.voice_eleven, R.string.voice_eleven_n),
}

/**
 * Natural cloud voices for translated speech. Audio is streamed: the first words play while the
 * rest is still being made. Every call returns false when nothing was produced, so the caller
 * can fall back to the phone's own voice.
 */
class NaturalVoice(private val prefs: Prefs) {
    private var elevenVoices: List<JSONObject>? = null

    /**
     * [toCaller]: my words, spoken to the caller (my cloned voice when there is one).
     * [male]: the speaker's voice as heard so far (null = not known yet).
     */
    fun speak(text: String, lang: String, toCaller: Boolean, male: Boolean?, rate: Int, sink: (ShortArray) -> Unit): Boolean {
        val engine = prefs.voiceEngine
        return runCatching {
            when (engine) {
                VoiceEngine.ELEVENLABS -> prefs.elevenKey.isNotBlank() && eleven(text, lang, elevenVoice(toCaller, male), rate, sink)
                VoiceEngine.GEMINI -> prefs.geminiKey.isNotBlank() && gemini(text, lang, geminiVoice(toCaller, male), rate, sink)
                VoiceEngine.SYSTEM -> false
            }
        }.onFailure { Log.w("translate: ${engine.name.lowercase()} voice failed, using the phone's voice", it); Captions.say("Voice: ${it.message?.take(80)}") }
            .getOrDefault(false)
    }

    // ElevenLabs Flash v2.5: ~75 ms model time, 32 languages incl. Turkish, raw 16 kHz PCM.
    private fun eleven(text: String, lang: String, voice: String, rate: Int, sink: (ShortArray) -> Unit): Boolean {
        val c = post("https://api.elevenlabs.io/v1/text-to-speech/${URLEncoder.encode(voice, "UTF-8")}/stream?output_format=pcm_16000")
        c.setRequestProperty("xi-api-key", prefs.elevenKey)
        c.setRequestProperty("Content-Type", "application/json")
        val body = JSONObject().put("text", text).put("model_id", "eleven_flash_v2_5").put("language_code", lang)
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        check(c)
        return pcmStream(c.inputStream, 16000, rate, sink)
    }

    /** My clone when I made one; otherwise a stock voice that matches the speaker (male or female). */
    private fun elevenVoice(toCaller: Boolean, male: Boolean?): String {
        if (toCaller && prefs.myVoiceId.isNotBlank()) return prefs.myVoiceId
        val wantMale = male ?: true
        val list = elevenVoices ?: runCatching {
            val c = URL("https://api.elevenlabs.io/v1/voices").openConnection() as HttpURLConnection
            c.connectTimeout = 4000; c.readTimeout = 8000
            c.setRequestProperty("xi-api-key", prefs.elevenKey)
            check(c)
            val a = JSONObject(c.inputStream.use { it.bufferedReader().readText() }).getJSONArray("voices")
            (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("category") == "premade" }
        }.getOrDefault(emptyList()).also { elevenVoices = it }
        val match = list.filter { (it.optJSONObject("labels")?.optString("gender") == "male") == wantMale }
        // Two different voices when both sides have the same gender, so it's clear who is talking.
        val pick = match.getOrNull(if (toCaller) 0 else 1) ?: match.firstOrNull()
        return pick?.optString("voice_id")?.takeIf { it.isNotBlank() } ?: if (wantMale) ELEVEN_MALE else ELEVEN_FEMALE
    }

    // Gemini TTS: natural, steerable, 24 kHz PCM, streamed as server-sent events.
    private fun gemini(text: String, lang: String, voice: String, rate: Int, sink: (ShortArray) -> Unit): Boolean {
        val model = prefs.ttsModel.ifBlank { GEMINI_TTS }
        val c = post("https://generativelanguage.googleapis.com/v1beta/models/$model:streamGenerateContent?alt=sse")
        c.setRequestProperty("x-goog-api-key", prefs.geminiKey)
        c.setRequestProperty("Content-Type", "application/json")
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject()
                .put("text", "Say this naturally, like a friendly person on a phone call: $text")))))
            .put("generationConfig", JSONObject()
                .put("responseModalities", JSONArray().put("AUDIO"))
                .put("speechConfig", JSONObject()
                    .put("languageCode", Langs.tag(lang))
                    .put("voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice)))))
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        check(c)
        var any = false
        c.inputStream.bufferedReader().use { r ->
            while (true) {
                val line = r.readLine() ?: break
                if (!line.startsWith("data:")) continue
                val parts = runCatching {
                    JSONObject(line.substring(5).trim()).getJSONArray("candidates").getJSONObject(0)
                        .getJSONObject("content").getJSONArray("parts")
                }.getOrNull() ?: continue
                for (i in 0 until parts.length()) {
                    val b64 = parts.getJSONObject(i).optJSONObject("inlineData")?.optString("data") ?: continue
                    val pcm = Pcm.fromBytes(Base64.decode(b64, Base64.DEFAULT))
                    if (pcm.isNotEmpty()) { sink(Pcm.resample(pcm, 24000, rate)); any = true }
                }
            }
        }
        return any
    }

    private fun geminiVoice(toCaller: Boolean, male: Boolean?): String = when (male ?: true) {
        true -> if (toCaller) "Orus" else "Charon"
        false -> if (toCaller) "Kore" else "Aoede"
    }

    private fun pcmStream(input: java.io.InputStream, from: Int, to: Int, sink: (ShortArray) -> Unit): Boolean {
        var any = false
        var carry = -1
        val buf = ByteArray(3200)   // 100 ms at 16 kHz
        input.use {
            while (true) {
                val n = it.read(buf)
                if (n < 0) break
                if (n == 0) continue
                // Keep 16-bit samples whole across reads.
                val bytes = if (carry >= 0) byteArrayOf(carry.toByte()) + buf.copyOf(n) else buf.copyOf(n)
                val even = bytes.size and 1.inv()
                carry = if (even < bytes.size) bytes[bytes.size - 1].toInt() and 0xff else -1
                val pcm = Pcm.fromBytes(bytes.copyOf(even))
                if (pcm.isNotEmpty()) { sink(Pcm.resample(pcm, from, to)); any = true }
            }
        }
        return any
    }

    private fun post(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"; doOutput = true; connectTimeout = 4000; readTimeout = 15000
    }

    companion object {
        const val GEMINI_TTS = "gemini-3.1-flash-tts-preview"
        // Stock ElevenLabs voices, used when the voice list can't be read.
        private const val ELEVEN_MALE = "JBFqnCBsd6RMkjVDRZzb"
        private const val ELEVEN_FEMALE = "EXAVITQu4vr4xnSDxMaL"

        private fun check(c: HttpURLConnection) {
            val code = c.responseCode
            if (code !in 200..299) {
                val err = c.errorStream?.use { it.bufferedReader().readText() }.orEmpty()
                throw IOException("HTTP $code ${err.take(160)}")
            }
        }

        /**
         * Makes an ElevenLabs instant voice clone from a recording of my own voice; returns its voice ID.
         * Worker thread only.
         */
        fun cloneMyVoice(key: String, wav: ByteArray): String {
            val boundary = "simbridge" + System.nanoTime()
            val c = (URL("https://api.elevenlabs.io/v1/voices/add").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; doOutput = true; connectTimeout = 6000; readTimeout = 60000
                setRequestProperty("xi-api-key", key)
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            }
            c.outputStream.use { o ->
                fun field(name: String, value: String) =
                    o.write("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray())
                field("name", "SimBridge - my voice")
                field("description", "My own voice, recorded in SimBridge for call translation")
                field("remove_background_noise", "true")
                o.write("--$boundary\r\nContent-Disposition: form-data; name=\"files\"; filename=\"my-voice.wav\"\r\nContent-Type: audio/wav\r\n\r\n".toByteArray())
                o.write(wav)
                o.write("\r\n--$boundary--\r\n".toByteArray())
            }
            check(c)
            return JSONObject(c.inputStream.use { it.bufferedReader().readText() }).getString("voice_id")
        }
    }
}
