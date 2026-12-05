package io.github.simbridge

import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Gemini Live Translate (gemini-3.5-live-translate-preview): speech in, translated speech out in a
 * voice like the speaker's, plus both transcripts. One session per direction of the call; it
 * translates while the person talks instead of waiting for the end of the sentence.
 */
class LiveTranslate(
    private val key: String,
    private val target: String,
    private val rate: Int,
    private val fromCaller: Boolean,
    private val onAudio: (ShortArray) -> Unit,
) {
    private val client = OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(20, TimeUnit.SECONDS).build()
    private val lock = Any()
    @Volatile private var ws: WebSocket? = null
    @Volatile private var ready = false
    @Volatile private var closed = false
    private var failures = 0
    private val chunk = ShortArray(CHUNK)
    private var filled = 0
    private val heard = StringBuilder()
    private val said = StringBuilder()
    @Volatile private var lastText = 0L
    private var lineId = System.currentTimeMillis() * 100

    init { connect() }

    private fun connect() {
        if (closed) return
        ready = false
        val req = Request.Builder().url(URL + key).build()
        ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val setup = JSONObject().put("setup", JSONObject()
                    .put("model", "models/$MODEL")
                    .put("generationConfig", JSONObject()
                        .put("responseModalities", org.json.JSONArray().put("AUDIO"))
                        .put("inputAudioTranscription", JSONObject())
                        .put("outputAudioTranscription", JSONObject())
                        .put("translationConfig", JSONObject().put("targetLanguageCode", target).put("echoTargetLanguage", false))))
                webSocket.send(setup.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) = handle(text)
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) = handle(bytes.utf8())

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                if (!closed) Log.w("translate: live session closed ($code $reason)")
                retry()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (closed) return
                Log.w("translate: live session failed (${response?.code})", t)
                Captions.say("Gemini Live Translate: ${response?.code ?: ""} ${t.message ?: ""}".trim())
                retry()
            }
        })
    }

    private fun retry() {
        if (closed) return
        ready = false
        val wait = minOf(10_000L, 500L shl minOf(failures++, 5))
        Thread({ Thread.sleep(wait); connect() }, "live-translate-retry").start()
    }

    private fun handle(text: String) {
        val j = runCatching { JSONObject(text) }.getOrNull() ?: return
        if (j.has("setupComplete")) { ready = true; failures = 0; return }
        if (j.has("goAway")) { ws?.close(1000, "go away"); retry(); return }   // the server ends long sessions; open a new one
        val c = j.optJSONObject("serverContent") ?: return
        c.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { parts ->
            for (i in 0 until parts.length()) {
                val b64 = parts.optJSONObject(i)?.optJSONObject("inlineData")?.optString("data") ?: continue
                val pcm = Pcm.fromBytes(Base64.decode(b64, Base64.DEFAULT))
                if (pcm.isNotEmpty()) onAudio(Pcm.resample(pcm, 24000, rate))
            }
        }
        val inT = c.optJSONObject("inputTranscription")?.optString("text").orEmpty()
        val outT = c.optJSONObject("outputTranscription")?.optString("text").orEmpty()
        if (inT.isNotEmpty() || outT.isNotEmpty()) {
            val snap = synchronized(lock) {
                heard.append(inT); said.append(outT)
                lastText = System.currentTimeMillis()
                heard.toString().trim() to said.toString().trim()
            }
            Captions.live(fromCaller, snap.first, snap.second.ifEmpty { null })
        }
        if (c.optBoolean("turnComplete")) finishLine()
    }

    /** Audio thread: one frame of speech (or silence while the voice filter says nobody is talking). */
    fun push(frame: ShortArray) {
        val s = if (rate == 16000) frame else Pcm.resample(frame, rate, 16000)
        for (v in s) {
            chunk[filled++] = v
            if (filled == CHUNK) { send(); filled = 0 }
        }
        // The model translates continuously; a pause in its transcripts ends the caption line.
        if (lastText != 0L && System.currentTimeMillis() - lastText > LINE_GAP_MS) finishLine()
    }

    private fun send() {
        val w = ws ?: return
        if (!ready) return
        val b64 = Base64.encodeToString(Pcm.bytes(chunk), Base64.NO_WRAP)
        w.send("""{"realtimeInput":{"audio":{"data":"$b64","mimeType":"audio/pcm;rate=16000"}}}""")
    }

    private fun finishLine() {
        val (h, s) = synchronized(lock) {
            if (lastText == 0L) return
            lastText = 0L
            val r = heard.toString().trim() to said.toString().trim()
            heard.setLength(0); said.setLength(0)
            r
        }
        Captions.endLive(fromCaller)
        if (h.isNotEmpty() || s.isNotEmpty()) Captions.add(Caption(lineId++, fromCaller, h.ifEmpty { "…" }, s.ifEmpty { "…" }))
    }

    fun close() {
        closed = true
        runCatching { ws?.close(1000, "call ended") }
        client.dispatcher.executorService.shutdown()
    }

    private companion object {
        const val MODEL = "gemini-3.5-live-translate-preview"
        const val URL = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key="
        const val CHUNK = 1600          // 100 ms at 16 kHz, as the API recommends
        const val LINE_GAP_MS = 1500L
    }
}
