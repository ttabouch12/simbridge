package io.github.simbridge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.simbridge.PiHole
import io.github.simbridge.Prefs
import io.github.simbridge.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Ad blocking through the user's own Pi-hole (reached over Tailscale on the go): whether this
 * phone is protected right now, today's numbers, pause / resume, and allowing a blocked site.
 */
@Composable
internal fun PiholeCard(prefs: Prefs, open: (String) -> Unit) {
    var url by remember { mutableStateOf(prefs.piholeUrl) }
    var pw by remember { mutableStateOf(prefs.piholePassword) }
    var protects by remember { mutableStateOf<Boolean?>(null) }
    var summary by remember { mutableStateOf<PiHole.Summary?>(null) }
    var recent by remember { mutableStateOf(emptyList<String>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val hole = remember(url, pw) { if (url.startsWith("http")) PiHole(url, pw) else null }

    LaunchedEffect(hole, refresh) {
        while (true) {
            withContext(Dispatchers.IO) {
                protects = PiHole.protects()
                if (hole != null) runCatching { summary = hole.summary(); recent = hole.recentBlocked(); error = null }
                    .onFailure { error = it.message }
            }
            delay(30_000)
        }
    }
    fun act(block: (PiHole) -> Unit) {
        val h = hole ?: return
        scope.launch { withContext(Dispatchers.IO) { runCatching { block(h) }.onFailure { error = it.message } }; refresh++ }
    }

    val s = summary
    Card(Icons.Filled.Shield, stringResource(R.string.ph_title),
        when (protects) {
            true -> stringResource(R.string.ph_protected)
            false -> stringResource(R.string.ph_not_protected)
            null -> stringResource(R.string.ph_checking)
        }, ok = protects == true) {
        if (s != null) {
            Text(stringResource(R.string.ph_today, s.blocked, s.total, s.percent), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(if (s.blocking) R.string.ph_on else R.string.ph_paused), style = MaterialTheme.typography.bodyMedium,
                color = if (s.blocking) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (s.blocking) FilledTonalButton({ act { it.setBlocking(false, 300) } }) { Text(stringResource(R.string.ph_pause)) }
                else FilledTonalButton({ act { it.setBlocking(true) } }) { Text(stringResource(R.string.ph_resume)) }
            }
            if (recent.isNotEmpty()) {
                Text(stringResource(R.string.ph_recent), style = MaterialTheme.typography.labelLarge)
                recent.forEach { d ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(d, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton({ act { it.allow(d) } }) { Text(stringResource(R.string.ph_allow)) }
                    }
                }
            }
        }
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        OutlinedTextField(url, { url = it; prefs.piholeUrl = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.ph_url)) }, placeholder = { Text("http://100.x.y.z") })
        KeyField(stringResource(R.string.ph_password), pw, url.ifBlank { "http://pi.hole" } + "/admin/settings/api", open) { pw = it; prefs.piholePassword = it }
        Text(stringResource(R.string.ph_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton({ open("https://tailscale.com/docs/solutions/block-ads-all-devices-anywhere-using-raspberry-pi") }) { Text(stringResource(R.string.ph_guide)) }
    }
}
