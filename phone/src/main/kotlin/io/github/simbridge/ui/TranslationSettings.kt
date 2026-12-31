package io.github.simbridge.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.simbridge.Engine
import io.github.simbridge.Langs
import io.github.simbridge.LinkCore
import io.github.simbridge.NaturalVoice
import io.github.simbridge.OfflineTranslate
import io.github.simbridge.OnDeviceStt
import io.github.simbridge.R
import io.github.simbridge.TranslateMode
import io.github.simbridge.VoiceEngine

private fun web(ctx: Context, url: String) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }

/** Settings > Calls > Translation: what most people need. The engines and voices are one page further. */
@Composable
internal fun TranslationPage(core: LinkCore, onMore: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = core.prefs
    var mode by remember { mutableStateOf(prefs.translateMode) }
    var caller by remember { mutableStateOf(prefs.callerLang) }
    var mine by remember { mutableStateOf(prefs.myLang) }
    var onDevice by remember { mutableStateOf(prefs.translateOnDevice) }
    var groq by remember { mutableStateOf(prefs.groqKey) }
    var bubble by remember { mutableStateOf(prefs.captionBubble) }
    var large by remember { mutableStateOf(prefs.captionLarge) }
    var speakToMe by remember { mutableStateOf(prefs.speakToMe) }
    val tick = rememberTick(1_500)
    val overlayOk = remember(tick) { Settings.canDrawOverlays(ctx) }
    fun askOverlay() { runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName))) } }

    if (prefs.privateMode) Text(stringResource(R.string.priv_translate), Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium)
    Group(null, rows(
        { GroupChoice(stringResource(R.string.set_tr_start), stringResource(R.string.set_translate_text)) {
            ChipRow(Modifier.padding(top = 8.dp)) {
                listOf(TranslateMode.OFF to R.string.tr_off, TranslateMode.CAPTIONS to R.string.tr_captions, TranslateMode.VOICE to R.string.tr_voice).forEach { (m, label) ->
                    FilterChip(mode == m, { mode = m; prefs.translateMode = m }, { Text(stringResource(label)) })
                }
            }
        } },
        { Row(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
            LangPicker(stringResource(R.string.set_tr_caller), caller, Modifier.weight(1f)) { caller = it; prefs.callerLang = it }
            LangPicker(stringResource(R.string.set_tr_me), mine, Modifier.weight(1f)) { mine = it; prefs.myLang = it }
        } },
    ))
    Group(stringResource(R.string.set_tr_where), rows(
        { Choice(!onDevice, stringResource(R.string.set_tr_online), stringResource(R.string.set_tr_online_n), enabled = !prefs.privateMode) { onDevice = false; prefs.translateOnDevice = false } },
        { Choice(onDevice, stringResource(R.string.eng_device), stringResource(R.string.set_tr_device_n), enabled = !prefs.privateMode) {
            onDevice = true; prefs.translateOnDevice = true
            OfflineTranslate.prepare(ctx, caller, mine); OnDeviceStt.prepare(ctx, listOf(caller, mine))
        } },
        if (onDevice) null else ({ GroupChoice(null) {
            KeyField(stringResource(R.string.set_groq_key), groq, "https://console.groq.com/keys", { web(ctx, it) }) { groq = it; prefs.groqKey = it }
        } }),
        if (!onDevice) null else ({ GroupChoice(null) { OfflineLanguages(caller, mine) } }),
    ))
    Group(null, rows(
        { GroupSwitch(stringResource(R.string.set_tr_bubble), bubble) { bubble = it; prefs.captionBubble = it; if (it && !overlayOk) askOverlay() } },
        if (!bubble || overlayOk) null else ({ GroupRow(null, stringResource(R.string.set_tr_bubble_allow), onClick = ::askOverlay) }),
        { GroupSwitch(stringResource(R.string.set_tr_large), large) { large = it; prefs.captionLarge = it } },
        { GroupSwitch(stringResource(R.string.set_tr_speak_me), speakToMe) { speakToMe = it; prefs.speakToMe = it } },
    ))
    Group(null, rows({ GroupRow(Icons.Filled.Tune, stringResource(R.string.advanced), stringResource(R.string.set_tr_more_sub), Tint.Green, onMore) }))
}

/** Engines, voices and timing. The defaults are good for nearly everybody. */
@Composable
internal fun TranslationMore(core: LinkCore) {
    val ctx = LocalContext.current
    val prefs = core.prefs
    var engine by remember { mutableStateOf(prefs.translateEngine) }
    var cerebras by remember { mutableStateOf(prefs.cerebrasKey) }
    var gemini by remember { mutableStateOf(prefs.geminiKey) }
    var model by remember { mutableStateOf(prefs.translateModel) }
    var voice by remember { mutableStateOf(prefs.voiceEngine) }
    var ttsModel by remember { mutableStateOf(prefs.ttsModel) }
    var filter by remember { mutableStateOf(prefs.voiceFilter) }
    var liveTr by remember { mutableStateOf(prefs.liveTranslate) }
    var liveCap by remember { mutableStateOf(prefs.liveCaptions) }
    var pause by remember { mutableIntStateOf(prefs.pauseMs) }
    val onDevice = prefs.translateOnDevice

    if (onDevice) Text(stringResource(if (prefs.privateMode) R.string.priv_translate else R.string.set_tr_device_on), Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium)
    else Group(stringResource(R.string.set_tr_engine), Engine.entries.map<Engine, @Composable () -> Unit> { e ->
        { Choice(engine == e, stringResource(e.title), stringResource(e.note)) { engine = e; prefs.translateEngine = e } }
    } + rows(
        if (engine != Engine.CEREBRAS) null else ({ GroupChoice(null) {
            KeyField(stringResource(R.string.set_cerebras_key), cerebras, engine.keyUrl, { web(ctx, it) }) { cerebras = it; prefs.cerebrasKey = it } } }),
        if (engine == Engine.ON_DEVICE) null else ({ GroupChoice(null) {
            OutlinedTextField(model, { model = it; prefs.translateModel = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.set_translate_model)) }, placeholder = { Text(engine.model) }) } }),
    ))
    Group(stringResource(R.string.set_tr_voice), VoiceEngine.entries.map<VoiceEngine, @Composable () -> Unit> { e ->
        { Choice(voice == e, stringResource(e.title), stringResource(e.note)) { voice = e; prefs.voiceEngine = e } }
    } + rows(
        { GroupSwitch(stringResource(R.string.set_tr_live_s2s), liveTr, stringResource(R.string.set_tr_live_s2s_n)) { liveTr = it; prefs.liveTranslate = it } },
        // One key for whatever uses Gemini: translation, voices or live translation.
        if (!(voice == VoiceEngine.GEMINI || liveTr || (!onDevice && engine == Engine.GEMINI))) null else ({ GroupChoice(null) {
            KeyField(stringResource(R.string.set_gemini_key), gemini, "https://aistudio.google.com/apikey", { web(ctx, it) }) { gemini = it; prefs.geminiKey = it } } }),
        if (voice != VoiceEngine.GEMINI) null else ({ GroupChoice(null) {
            OutlinedTextField(ttsModel, { ttsModel = it; prefs.ttsModel = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.set_tts_model)) }, placeholder = { Text(NaturalVoice.GEMINI_TTS) }) } }),
    ))
    if (!onDevice) Group(null, rows({ GroupChoice(stringResource(R.string.eng_device)) { OfflineLanguages(prefs.callerLang, prefs.myLang) } }))
    Group(null, rows(
        { GroupChoice(stringResource(R.string.set_tr_pause)) { ChipRow {
            listOf(250 to R.string.set_tr_fast, 450 to R.string.set_tr_normal, 800 to R.string.set_tr_patient).forEach { (ms, label) ->
                FilterChip(pause == ms, { pause = ms; prefs.pauseMs = ms }, { Text(stringResource(label)) })
            }
        } } },
        { GroupSwitch(stringResource(R.string.set_tr_live), liveCap) { liveCap = it; prefs.liveCaptions = it } },
        { GroupSwitch(stringResource(R.string.set_tr_filter), filter, stringResource(R.string.set_tr_filter_n)) { filter = it; prefs.voiceFilter = it } },
    ))
}

@Composable
internal fun KeyField(label: String, value: String, url: String, open: (String) -> Unit, set: (String) -> Unit) {
    var show by remember { mutableStateOf(false) }
    OutlinedTextField(value, set, Modifier.fillMaxWidth(), singleLine = true, label = { Text(label) },
        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = { IconButton({ show = !show }) { Icon(if (show) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, stringResource(if (show) R.string.pw_hide else R.string.pw_show)) } })
    TextButton({ open(url) }) { Text(stringResource(R.string.set_get_key, Uri.parse(url).host ?: url)) }
}

@Composable
private fun LangPicker(label: String, code: String, modifier: Modifier, pick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton({ open = true }, Modifier.fillMaxWidth()) {
            Column {
                Text(label, style = MaterialTheme.typography.labelSmall)
                Text(Langs.label(code))
            }
        }
        DropdownMenu(open, { open = false }) {
            Langs.all.forEach { c ->
                DropdownMenuItem({ Text(Langs.label(c) + "  ·  " + Langs.name(c)) }, { pick(c); open = false })
            }
        }
    }
}
