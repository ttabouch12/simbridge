package io.github.simbridge.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.simbridge.NaturalVoice
import io.github.simbridge.Pcm
import io.github.simbridge.Prefs
import io.github.simbridge.R
import io.github.simbridge.VoiceEngine
import kotlinx.coroutines.delay

/** Translation settings for voices, the background-voice filter and Gemini Live Translate. */
@Composable
internal fun VoiceSettings(prefs: Prefs, geminiKeyShown: Boolean, open: (String) -> Unit) {
    var engine by remember { mutableStateOf(prefs.voiceEngine) }
    var eleven by remember { mutableStateOf(prefs.elevenKey) }
    var gemini by remember { mutableStateOf(prefs.geminiKey) }
    var voiceId by remember { mutableStateOf(prefs.myVoiceId) }
    var ttsModel by remember { mutableStateOf(prefs.ttsModel) }
    var filter by remember { mutableStateOf(prefs.voiceFilter) }
    var liveTr by remember { mutableStateOf(prefs.liveTranslate) }

    Spacer(Modifier.size(8.dp))
    Text(stringResource(R.string.set_tr_voice), style = MaterialTheme.typography.labelLarge)
    VoiceEngine.entries.forEach { e ->
        Row(Modifier.fillMaxWidth().clickable { engine = e; prefs.voiceEngine = e }, verticalAlignment = Alignment.CenterVertically) {
            RadioButton(engine == e, { engine = e; prefs.voiceEngine = e })
            Column(Modifier.weight(1f)) {
                Text(stringResource(e.title), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(e.note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if ((engine == VoiceEngine.GEMINI || liveTr) && !geminiKeyShown)
        KeyField(stringResource(R.string.set_gemini_key), gemini, "https://aistudio.google.com/apikey", open) { gemini = it; prefs.geminiKey = it }
    if (engine == VoiceEngine.GEMINI)
        OutlinedTextField(ttsModel, { ttsModel = it; prefs.ttsModel = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.set_tts_model)) }, placeholder = { Text(NaturalVoice.GEMINI_TTS) })
    if (engine == VoiceEngine.ELEVENLABS) {
        KeyField(stringResource(R.string.set_eleven_key), eleven, "https://elevenlabs.io/app/settings/api-keys", open) { eleven = it; prefs.elevenKey = it }
        OutlinedTextField(voiceId, { voiceId = it; prefs.myVoiceId = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.set_my_voice_id)) })
        if (eleven.isNotBlank()) CloneMyVoice(prefs) { voiceId = it }
    }

    Spacer(Modifier.size(8.dp))
    SwitchRow(stringResource(R.string.set_tr_filter), filter) { filter = it; prefs.voiceFilter = it }
    Text(stringResource(R.string.set_tr_filter_n), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    SwitchRow(stringResource(R.string.set_tr_live_s2s), liveTr) { liveTr = it; prefs.liveTranslate = it }
    Text(stringResource(R.string.set_tr_live_s2s_n), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Records about 30 s of my voice and turns it into an ElevenLabs voice clone used for my translated words. */
@Composable
private fun CloneMyVoice(prefs: Prefs, onDone: (String) -> Unit) {
    val ctx = LocalContext.current
    val rec = remember { VoiceRecorder() }
    var recording by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var seconds by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("") }
    DisposableEffect(Unit) { onDispose { rec.cancel() } }

    fun finish() {
        recording = false
        val wav = rec.stop()
        if (seconds < 10) { status = ctx.getString(R.string.clone_short); return }
        busy = true
        status = ctx.getString(R.string.clone_working)
        Thread {
            runCatching { NaturalVoice.cloneMyVoice(prefs.elevenKey, wav) }
                .onSuccess { id -> prefs.myVoiceId = id; onDone(id); status = ctx.getString(R.string.clone_done) }
                .onFailure { status = ctx.getString(R.string.clone_failed, it.message ?: "") }
            busy = false
        }.start()
    }

    fun begin() {
        status = ""
        seconds = 0
        recording = rec.start()
        if (!recording) status = ctx.getString(R.string.clone_mic)
    }

    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) begin() else status = ctx.getString(R.string.clone_mic)
    }
    LaunchedEffect(recording) {
        while (recording) {
            delay(250)
            seconds = rec.seconds()
            if (seconds >= 45) finish()
        }
    }

    Text(stringResource(R.string.clone_consent), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (recording) {
        Text(stringResource(R.string.clone_read), style = MaterialTheme.typography.labelLarge)
        Text(stringResource(R.string.clone_text), style = MaterialTheme.typography.bodyLarge)
        FilledTonalButton({ finish() }) { Text(stringResource(R.string.clone_stop, seconds)) }
    } else {
        FilledTonalButton({
            if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) begin()
            else askMic.launch(Manifest.permission.RECORD_AUDIO)
        }, enabled = !busy) { Text(stringResource(R.string.clone_record)) }
    }
    if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodyMedium)
}

/** Plain 16 kHz mono recording into memory (a minute is under 2 MB). */
private class VoiceRecorder {
    @Volatile private var running = false
    private var thread: Thread? = null
    private val parts = ArrayList<ShortArray>()

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val r = runCatching {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 6400))
        }.getOrNull() ?: return false
        if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); return false }
        synchronized(parts) { parts.clear() }
        running = true
        thread = Thread({
            runCatching {
                r.startRecording()
                val buf = ShortArray(1600)
                while (running) {
                    val n = r.read(buf, 0, buf.size)
                    if (n > 0) synchronized(parts) { parts += buf.copyOf(n) }
                }
                r.stop()
            }
            r.release()
        }, "voice-clone-rec").apply { start() }
        return true
    }

    fun seconds(): Int = synchronized(parts) { parts.sumOf { it.size } } / RATE

    fun stop(): ByteArray {
        running = false
        thread?.join(1000)
        return Pcm.wav(synchronized(parts) { Pcm.concat(parts) }, RATE)
    }

    fun cancel() { running = false }

    private companion object { const val RATE = 16000 }
}
