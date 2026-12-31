package io.github.sparkcyf.voicesipagent.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * A text from string resources, in the app's language (the phone's language, or the one picked for
 * SimBridge Gateway in Android's per-app language settings). Safe to call anywhere.
 */
fun tr(@StringRes id: Int, vararg args: Any?): String =
    GatewayApp.instance.resources.let { if (args.isEmpty()) it.getString(id) else it.getString(id, *args) }

/** Opens Android's language setting for this app (per-app language on Android 13+). */
fun openLanguageSettings(ctx: Context) {
    val i = if (Build.VERSION.SDK_INT >= 33) Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", ctx.packageName, null))
        else Intent(Settings.ACTION_LOCALE_SETTINGS)
    runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** An "i" next to a technical setting: what it is, why it matters and where to get what it needs. */
@Composable
fun InfoButton(key: String) {
    val (title, body) = help(key) ?: return
    var open by remember { mutableStateOf(false) }
    IconButton({ open = true }) { Icon(Icons.Rounded.Info, stringResource(R.string.about_this, stringResource(title)), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        confirmButton = { TextButton({ open = false }) { Text(stringResource(R.string.gw_got_it)) } },
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(body), Modifier.verticalScroll(rememberScrollState())) },
    )
}

/** The label of a group of technical settings, with its info button. */
@Composable
fun LabelWithInfo(label: String, info: String?, heading: Boolean = true) {
    Row(Modifier.heightIn(min = if (info != null) 48.dp else 24.dp).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f, fill = false).semantics { if (heading) heading() }, style = if (heading) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium,
            color = if (heading) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        if (info != null) InfoButton(info)
    }
}

private fun help(key: String): Pair<Int, Int>? = when (key) {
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
    "loopback" -> R.string.help_loopback_title to R.string.help_loopback_body
    "debug_log" -> R.string.help_debug_log_title to R.string.help_debug_log_body
    else -> null
}
