package io.github.simbridge.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.simbridge.AdblockApi
import io.github.simbridge.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Search the lists and rules, SIM phone status, backup / restore, clear the log, open the web page. */
@Composable
internal fun AdbToolsTab(api: AdblockApi, webUrl: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<AdblockApi.Search?>(null) }
    var info by remember { mutableStateOf<AdblockApi.SystemInfo?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    var flush by remember { mutableStateOf(false) }
    val okText = stringResource(R.string.abd_to_done)

    LaunchedEffect(api) { while (true) { runCatching { info = api.system() }; delay(5_000) } }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            msg = runCatching {
                val json = api.backup()
                withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri)!!.use { it.write(json.toByteArray()) } }
                okText
            }.getOrElse { it.message }
        }
    }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            msg = runCatching {
                val json = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) } }
                api.restore(json); okText
            }.getOrElse { it.message }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "search") {
            Box(stringResource(R.string.abd_to_search), stringResource(R.string.abd_to_search_hint)) {
                OutlinedTextField(query, { query = it; found = null }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.abd_do_domain)) }, placeholder = { Text("ads.example.com") })
                FilledTonalButton({ scope.launch { found = runCatching { api.search(query) }.getOrNull() } }, enabled = query.contains('.')) {
                    Text(stringResource(R.string.abd_to_search_go))
                }
                found?.let { f ->
                    Text(stringResource(if (f.blocked) R.string.abd_to_is_blocked else R.string.abd_to_not_blocked, f.domain) +
                        (f.reason?.let { " · " + statusLabel(it) } ?: ""),
                        color = if (f.blocked) AdbColors.Blocked else AdbColors.Allowed, style = MaterialTheme.typography.bodyMedium)
                    (f.lists + f.rules).forEach { Text("• $it", style = MaterialTheme.typography.labelSmall) }
                }
            }
        }
        item(key = "system") {
            Box(stringResource(R.string.abd_to_system), null) {
                val i = info
                if (i == null) Text("…") else {
                    Line(stringResource(R.string.abd_to_state), i.state + (if (i.message.isNotBlank()) " · " + i.message else ""))
                    Line(stringResource(R.string.abd_to_upstream), i.upstreamIface.ifBlank { "–" })
                    Line(stringResource(R.string.abd_to_uptime), "${i.uptime / 3600} h ${i.uptime % 3600 / 60} min")
                    Line(stringResource(R.string.abd_to_traffic), "↓ ${fmtBytes(i.rxBytes)}  ↑ ${fmtBytes(i.txBytes)}")
                    Line(stringResource(R.string.abd_to_memory), "${i.memoryMb} MB")
                    Line(stringResource(R.string.abd_to_battery), "${i.battery}%" + if (i.charging) " ⚡" else "")
                    Line(stringResource(R.string.abd_to_version), i.version)
                }
            }
        }
        item(key = "backup") {
            Box(stringResource(R.string.abd_to_backup), stringResource(R.string.abd_to_backup_hint)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton({ save.launch("simbridge-adblock-backup.json") }) { Text(stringResource(R.string.abd_to_export)) }
                    OutlinedButton({ load.launch(arrayOf("application/json", "text/*", "*/*")) }) { Text(stringResource(R.string.abd_to_import)) }
                }
                msg?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
        item(key = "web") {
            Box(stringResource(R.string.abd_to_web), stringResource(R.string.abd_to_web_hint)) {
                OutlinedButton({ runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(webUrl))) } }) {
                    Text(stringResource(R.string.ab_open))
                }
            }
        }
        item(key = "flush") {
            Box(stringResource(R.string.abd_to_flush), stringResource(R.string.abd_to_flush_hint)) {
                OutlinedButton({ flush = true }) { Text(stringResource(R.string.abd_to_flush)) }
            }
        }
    }
    if (flush) AlertDialog(
        onDismissRequest = { flush = false },
        title = { Text(stringResource(R.string.abd_to_flush)) },
        text = { Text(stringResource(R.string.abd_to_flush_hint)) },
        confirmButton = { TextButton({ flush = false; scope.launch { msg = runCatching { api.flushLogs(); okText }.getOrElse { it.message } } }) {
            Text(stringResource(R.string.abd_delete)) } },
        dismissButton = { TextButton({ flush = false }) { Text(stringResource(R.string.abd_cancel)) } },
    )
}

@Composable
private fun Box(title: String, hint: String?, content: @Composable () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            content()
        }
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

private fun fmtBytes(n: Long): String = when {
    n >= 1L shl 30 -> String.format("%.2f GB", n / 1073741824.0)
    n >= 1L shl 20 -> String.format("%.1f MB", n / 1048576.0)
    n >= 1L shl 10 -> String.format("%.0f KB", n / 1024.0)
    else -> "$n B"
}
