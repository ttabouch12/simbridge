package io.github.simbridge

import android.util.Base64
import androidx.annotation.StringRes
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Who reads translations aloud. */
enum class VoiceEngine(@StringRes val title: Int, @StringRes val note: Int) {
    SYSTEM(R.string.voice_system, R.string.voice_system_n),
    GEMINI(R.string.voice_gemini, R.string.voice_gemini_n),
}

/**
 * Natural voices for translated speech (Gemini TTS, free tier). Audio is streamed: the first words
 * play while the rest is still being made. Returns false when nothing was produced, so the caller
 * can fall back to the phone's own voice.
 */
class NaturalVoice(private val prefs: Prefs) {
    /**
     * [toCaller]: my words, spoken to the caller. [male]: the speaker's voice as heard so far
     * (null = not known yet). [fast]: translations are piling up, so speak quicker.
     */
    fun speak(text: String, lang: String, toCaller: Boolean, male: Boolean?, fast: Boolean, rate: Int, sink: (ShortArray) -> Unit): Boolean {
        if (prefs.voiceEngine != VoiceEngine.GEMINI || prefs.geminiKey.isBlank()) return false
        return runCatching { gemini(text, lang, geminiVoice(toCaller, male), fast, rate, sink) }
            .onFailure { Log.w("translate: gemini voice failed, using the phone's voice", it); Captions.say("Voice: ${it.message?.take(80)}") }
            .getOrDefault(false)
    }

    // Gemini TTS: natural, steerable, 24 kHz PCM, streamed as server-sent events.
    private fun gemini(text: String, lang: String, voice: String, fast: Boolean, rate: Int, sink: (ShortArray) -> Unit): Boolean {
        val model = prefs.ttsModel.ifBlank { GEMINI_TTS }
        val c = (URL("https://generativelanguage.googleapis.com/v1beta/models/$model:streamGenerateContent?alt=sse").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 4000; readTimeout = 15000
        }
        c.setRequestProperty("x-goog-api-key", prefs.geminiKey)
        c.setRequestProperty("Content-Type", "application/json")
        val how = if (fast) "Say this quickly but clearly, like a friendly person on a phone call" else "Say this naturally, like a friendly person on a phone call"
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "$how: $text")))))
            .put("generationConfig", JSONObject()
                .put("responseModalities", JSONArray().put("AUDIO"))
                .put("speechConfig", JSONObject()
                    .put("languageCode", Langs.tag(lang))
                    .put("voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice)))))
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = c.responseCode
        if (code !in 200..299) throw IOException("HTTP $code ${c.errorStream?.use { it.bufferedReader().readText() }.orEmpty().take(160)}")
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

    /** Two different voices when both sides have the same gender, so it's clear who is talking. */
    private fun geminiVoice(toCaller: Boolean, male: Boolean?): String = when (male ?: true) {
        true -> if (toCaller) "Orus" else "Charon"
        false -> if (toCaller) "Kore" else "Aoede"
    }

    companion object {
        const val GEMINI_TTS = "gemini-3.1-flash-tts-preview"
    }
}
