package io.github.sparkcyf.voicesipagent.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** UI language. Pure presentation; stored as "ru"/"en" in settings. */
enum class UiLang { RU, EN, ZH;
    companion object { fun of(s: String?) = if (s == "en") EN else RU }
}

/**
 * Current UI language. A plain top-level value (not a CompositionLocal) so that [t] can be called
 * from ordinary lambdas too (e.g. a Choice's option-name lambda or a Toggle's detail lambda), not
 * only from @Composable scope. [Screen] keeps it in sync with the saved setting on every
 * recomposition, and a language change re-emits settings → recomposes → updates this before the
 * subtree reads it.
 */
@Volatile
var currentUiLang: UiLang = UiLang.RU

/**
 * A text from string resources, in the app's language (the phone's language, or the one picked for
 * SimBridge Gateway in Android's per-app language settings). Safe to call anywhere.
 */
fun tr(@androidx.annotation.StringRes id: Int, vararg args: Any?): String =
    GatewayApp.instance.resources.let { if (args.isEmpty()) it.getString(id) else it.getString(id, *args) }

/** Opens Android's language setting for this app (per-app language on Android 13+). */
fun openLanguageSettings(ctx: android.content.Context) {
    val i = if (android.os.Build.VERSION.SDK_INT >= 33)
        android.content.Intent(android.provider.Settings.ACTION_APP_LOCALE_SETTINGS, android.net.Uri.fromParts("package", ctx.packageName, null))
    else android.content.Intent(android.provider.Settings.ACTION_LOCALE_SETTINGS)
    runCatching { ctx.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** Pick the string for the current UI language. Safe to call anywhere. */
fun t(ru: String, en: String, zh: String): String = when (currentUiLang) {
    UiLang.RU -> ru
    UiLang.EN -> en
    UiLang.ZH -> zh
}

/**
 * A small "ⓘ" affordance next to a label. Tapping it opens a dialog that explains, in the current
 * language, what the setting is, why it matters and (where relevant) where to get what it needs.
 * [key] selects the text from [helpText]; unknown keys render nothing.
 */
@Composable
fun InfoButton(key: String) {
    val lang = currentUiLang
    val entry = helpText(key, lang) ?: return
    var open by remember { mutableStateOf(false) }
    Text(
        "  ⓘ",
        color = MaterialTheme.colorScheme.primary,
        fontSize = 16.sp,
        modifier = Modifier.clickable { open = true }.padding(2.dp),
    )
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            confirmButton = { TextButton(onClick = { open = false }) { Text(tr(R.string.gw_got_it)) } },
            title = { Text(entry.first, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(entry.second, fontSize = 14.sp, lineHeight = 20.sp)
                }
            },
        )
    }
}

/** A label line that carries an inline info button. */
@Composable
fun LabelWithInfo(label: String, infoKey: String?, style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.bodyMedium) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = style)
        if (infoKey != null) InfoButton(infoKey)
    }
}

/**
 * Help / info text per key, returned as (title, body) already localized.
 * Keep bodies self-contained and practical: what it is, why, and where to get anything it needs.
 */
fun helpText(key: String, lang: UiLang): Pair<String, String>? {
    val (title, body) = when (key) {
        "takeover" -> R.string.help_takeover_title to R.string.help_takeover_body
        "server_mode" -> R.string.help_server_mode_title to R.string.help_server_mode_body
        "local_port" -> R.string.help_local_port_title to R.string.help_local_port_body
        "lease" -> R.string.help_lease_title to R.string.help_lease_body
        "pbx" -> R.string.help_pbx_title to R.string.help_pbx_body
        "inbound_target" -> R.string.help_inbound_target_title to R.string.help_inbound_target_body
        "prefixes" -> R.string.help_prefixes_title to R.string.help_prefixes_body
        "busy" -> R.string.help_busy_title to R.string.help_busy_body
        "call_access" -> R.string.help_call_access_title to R.string.help_call_access_body
        "keep_dialer" -> R.string.help_keep_dialer_title to R.string.help_keep_dialer_body
        "audio_method" -> R.string.help_audio_method_title to R.string.help_audio_method_body
        "mute_earpiece" -> R.string.help_mute_earpiece_title to R.string.help_mute_earpiece_body
        "loopback" -> R.string.help_loopback_title to R.string.help_loopback_body
        "debug_log" -> R.string.help_debug_log_title to R.string.help_debug_log_body
        "language" -> R.string.help_language_title to R.string.help_language_body
        else -> return null
    }
    return tr(title) to tr(body)
}
