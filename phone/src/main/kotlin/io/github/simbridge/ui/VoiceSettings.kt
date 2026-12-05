package io.github.simbridge.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.simbridge.NaturalVoice
import io.github.simbridge.Prefs
import io.github.simbridge.R
import io.github.simbridge.VoiceEngine

/** Translation settings for voices, the background-voice filter and Gemini Live Translate (all free). */
@Composable
internal fun VoiceSettings(prefs: Prefs, geminiKeyShown: Boolean, open: (String) -> Unit) {
    var engine by remember { mutableStateOf(prefs.voiceEngine) }
    var gemini by remember { mutableStateOf(prefs.geminiKey) }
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

    Spacer(Modifier.size(8.dp))
    SwitchRow(stringResource(R.string.set_tr_filter), filter) { filter = it; prefs.voiceFilter = it }
    Text(stringResource(R.string.set_tr_filter_n), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    SwitchRow(stringResource(R.string.set_tr_live_s2s), liveTr) { liveTr = it; prefs.liveTranslate = it }
    Text(stringResource(R.string.set_tr_live_s2s_n), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
