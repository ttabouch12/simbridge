package io.github.simbridge.ui

import android.app.DownloadManager
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.simbridge.LinkCore
import io.github.simbridge.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private data class Dl(
    val id: String, val torrent: Boolean, val name: String, val size: Long, val done: Long, val state: String,
    val paused: Boolean, val error: String, val down: Long, val up: Long, val peers: Int,
) {
    companion object {
        fun of(o: JSONObject) = Dl(o.optString("id"), o.optString("kind") == "torrent", o.optString("name"), o.optLong("size", -1),
            o.optLong("done"), o.optString("state"), o.optBoolean("paused"), o.optString("error"), o.optLong("down"), o.optLong("up"), o.optInt("peers"))
    }
}

private fun size(b: Long): String = when {
    b < 0 -> "?"
    b < 1024 -> "$b B"
    b < 1024 * 1024 -> "%.0f KB".format(b / 1024.0)
    b < 1024L * 1024 * 1024 -> "%.1f MB".format(b / 1048576.0)
    else -> "%.2f GB".format(b / 1073741824.0)
}

private fun eta(left: Long, rate: Long): String? {
    if (rate <= 0 || left <= 0) return null
    val s = left / rate
    return when { s < 60 -> "${s}s"; s < 3600 -> "${s / 60}m"; else -> "${s / 3600}h ${(s % 3600) / 60}m" }
}

/**
 * The SIM phone's download manager: add a web link or a magnet link, watch progress, then save
 * the finished files to this phone over the local network.
 */
@Composable
internal fun DownloadsScreen(core: LinkCore) {
    val ctx = LocalContext.current
    val st by core.control.downloads.collectAsState()
    val files by core.control.dlFiles.collectAsState()
    var src by remember { mutableStateOf("") }
    var settings by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Dl?>(null) }
    var showFiles by remember { mutableStateOf<Dl?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { while (true) { core.control.loadDownloads(); delay(2000) } }
    val items = remember(st) { st?.optJSONArray("items")?.let { a -> (0 until a.length()).map { Dl.of(a.getJSONObject(it)) } }.orEmpty() }
    val err = st?.optString("error").orEmpty()
    LaunchedEffect(st) { if (err.isNotEmpty()) Toast.makeText(ctx, err, Toast.LENGTH_LONG).show() }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(src, { src = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.dl_add_hint)) },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    trailingIcon = {
                        IconButton({
                            ctx.getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.let { src = it.trim() }
                        }) { Icon(Icons.Filled.ContentPaste, stringResource(R.string.dl_paste)) }
                    })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button({ core.control.addDownload(src.trim()); src = "" }, enabled = src.isNotBlank()) { Text(stringResource(R.string.dl_add)) }
                    Spacer(Modifier.weight(1f))
                    IconButton({ settings = true }) { Icon(Icons.Filled.Settings, stringResource(R.string.dl_settings)) }
                }
                val blocked = st?.optString("blocked").orEmpty()
                AnimatedVisibility(blocked.isNotEmpty()) {
                    Text(stringResource(if (blocked == "wifi") R.string.dl_wait_wifi else R.string.dl_wait_charging),
                        color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodySmall)
                }
                st?.optLong("free")?.takeIf { it > 0 }?.let {
                    Text(stringResource(R.string.dl_free, size(it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (st == null) Text(stringResource(R.string.dl_loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
        else if (items.isEmpty()) Text(stringResource(R.string.dl_empty), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp))
        LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(items, key = { it.id }) { d ->
                DlCard(d, Modifier.animateItem(),
                    onToggle = { core.control.downloadAction(d.id, if (d.paused) "resume" else "pause") },
                    onRetry = { core.control.downloadAction(d.id, "retry") },
                    onFiles = { showFiles = d; core.control.loadDownloadFiles(d.id) },
                    onRemove = { removing = d })
            }
        }
    }

    if (settings) DlSettings(st?.optJSONObject("settings") ?: JSONObject(), { settings = false }) { core.control.setDownloadSettings(it); settings = false }

    removing?.let { d ->
        AlertDialog(onDismissRequest = { removing = null },
            title = { Text(d.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = { Text(stringResource(R.string.dl_remove_text)) },
            confirmButton = { TextButton({ core.control.downloadAction(d.id, "delete"); removing = null }) {
                Text(stringResource(R.string.dl_delete_files), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ core.control.downloadAction(d.id, "remove"); removing = null }) { Text(stringResource(R.string.dl_remove_only)) } })
    }

    showFiles?.let { d ->
        val f = files?.takeIf { it.optString("id") == d.id }
        AlertDialog(onDismissRequest = { showFiles = null },
            title = { Text(d.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (f == null) Text(stringResource(R.string.dl_loading))
                    else {
                        val list = f.optJSONArray("files")
                        if (list == null || list.length() == 0) Text(stringResource(R.string.dl_no_files))
                        else {
                            if (d.state != "done" && d.state != "seeding") Text(stringResource(R.string.dl_not_finished), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                            if (list.length() > 1) TextButton({ scope.launch { for (i in 0 until list.length()) save(ctx, f, list.getJSONObject(i)) } }) {
                                Text(stringResource(R.string.dl_save_all, list.length()))
                            }
                            for (i in 0 until list.length()) {
                                val x = list.getJSONObject(i)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(x.optString("path"), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(size(x.optLong("size")), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    IconButton({ scope.launch { save(ctx, f, x) } }) { Icon(Icons.Filled.SaveAlt, stringResource(R.string.dl_save)) }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ showFiles = null }) { Text(stringResource(R.string.close)) } })
    }
}

@Composable
private fun DlCard(d: Dl, modifier: Modifier, onToggle: () -> Unit, onRetry: () -> Unit, onFiles: () -> Unit, onRemove: () -> Unit) {
    val frac = if (d.size > 0) (d.done.toFloat() / d.size).coerceIn(0f, 1f) else 0f
    val anim by animateFloatAsState(frac, tween(600), label = "dl")
    val (label, color) = when (d.state) {
        "done" -> stringResource(R.string.dl_s_done) to Color(0xFF2E7D32)
        "seeding" -> stringResource(R.string.dl_s_seeding) to Color(0xFF2E7D32)
        "downloading" -> stringResource(R.string.dl_s_downloading) to MaterialTheme.colorScheme.primary
        "metadata" -> stringResource(R.string.dl_s_metadata) to MaterialTheme.colorScheme.primary
        "paused" -> stringResource(R.string.dl_s_paused) to MaterialTheme.colorScheme.onSurfaceVariant
        "waiting" -> stringResource(R.string.dl_s_waiting) to MaterialTheme.colorScheme.tertiary
        "error" -> stringResource(R.string.dl_s_error) to MaterialTheme.colorScheme.error
        else -> stringResource(R.string.dl_s_queued) to MaterialTheme.colorScheme.onSurfaceVariant
    }
    ElevatedCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (d.torrent) Icons.Filled.Share else Icons.Filled.Language, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(d.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                StatusPill(label, color)
            }
            if (d.state == "metadata" && d.size <= 0) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LinearProgressIndicator({ anim }, Modifier.fillMaxWidth())
            val parts = buildList {
                add(if (d.size > 0) "${size(d.done)} / ${size(d.size)} · ${(frac * 100).toInt()}%" else size(d.done))
                if (d.down > 0) add("↓ ${size(d.down)}/s")
                if (d.up > 0) add("↑ ${size(d.up)}/s")
                eta(d.size - d.done, d.down)?.let { add(it) }
                if (d.torrent && d.state in setOf("downloading", "seeding")) add(stringResource(R.string.dl_peers, d.peers))
            }
            Text(parts.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            AnimatedVisibility(d.error.isNotEmpty(), enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                Text(d.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Row {
                if (d.state == "error") IconButton(onRetry) { Icon(Icons.Filled.Refresh, stringResource(R.string.dl_retry)) }
                else if (d.state != "done") IconButton(onToggle) {
                    Icon(if (d.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause, stringResource(if (d.paused) R.string.dl_resume else R.string.dl_pause))
                }
                IconButton(onFiles) { Icon(Icons.Filled.Folder, stringResource(R.string.dl_files)) }
                Spacer(Modifier.weight(1f))
                IconButton(onRemove) { Icon(Icons.Filled.Delete, stringResource(R.string.dl_remove)) }
            }
        }
    }
}

@Composable
private fun DlSettings(s: JSONObject, onDismiss: () -> Unit, onSave: (JSONObject) -> Unit) {
    var wifi by remember { mutableStateOf(s.optBoolean("wifiOnly", true)) }
    var charging by remember { mutableStateOf(s.optBoolean("chargingOnly")) }
    var seed by remember { mutableStateOf(s.optBoolean("seed")) }
    var down by remember { mutableStateOf(s.optInt("downKBs").takeIf { it > 0 }?.toString().orEmpty()) }
    var up by remember { mutableStateOf(s.optInt("upKBs", 200).takeIf { it > 0 }?.toString().orEmpty()) }
    var active by remember { mutableStateOf(s.optInt("active", 2).toString()) }
    @Composable fun sw(label: Int, sub: Int, v: Boolean, set: (Boolean) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(v, set)
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.dl_settings)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                sw(R.string.dl_wifi_only, R.string.dl_wifi_only_sub, wifi) { wifi = it }
                sw(R.string.dl_charging_only, R.string.dl_charging_only_sub, charging) { charging = it }
                sw(R.string.dl_seed, R.string.dl_seed_sub, seed) { seed = it }
                OutlinedTextField(down, { down = it.filter(Char::isDigit).take(6) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.dl_down_limit)) }, supportingText = { Text(stringResource(R.string.dl_limit_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(up, { up = it.filter(Char::isDigit).take(6) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.dl_up_limit)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(active, { active = it.filter(Char::isDigit).take(1) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.dl_active)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text(stringResource(R.string.dl_battery_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }
        },
        confirmButton = { TextButton({
            onSave(JSONObject().put("wifiOnly", wifi).put("chargingOnly", charging).put("seed", seed)
                .put("downKBs", down.toIntOrNull() ?: 0).put("upKBs", up.toIntOrNull() ?: 0).put("active", (active.toIntOrNull() ?: 2).coerceIn(1, 5)))
        }) { Text(stringResource(R.string.dl_save_settings)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } })
}

/** Finds an address of the SIM phone that answers, then lets Android's download manager copy the file into Downloads/SimBridge. */
private suspend fun save(ctx: Context, f: JSONObject, file: JSONObject) {
    val bases = f.optJSONArray("bases")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
    val base = withContext(Dispatchers.IO) {
        bases.firstOrNull { b ->
            runCatching {
                val c = java.net.URL("$b/ping").openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 1500; c.readTimeout = 1500
                (c.responseCode == 200).also { c.disconnect() }
            }.getOrDefault(false)
        }
    }
    if (base == null) { Toast.makeText(ctx, R.string.dl_unreachable, Toast.LENGTH_LONG).show(); return }
    val name = file.optString("path").substringAfterLast('/').ifBlank { "download" }
    val req = DownloadManager.Request(Uri.parse(base + file.optString("url")))
        .setTitle(name)
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "SimBridge/$name")
    runCatching { ctx.getSystemService(DownloadManager::class.java).enqueue(req) }
        .onSuccess { Toast.makeText(ctx, ctx.getString(R.string.dl_saving, name), Toast.LENGTH_SHORT).show() }
        .onFailure { Toast.makeText(ctx, it.message ?: "error", Toast.LENGTH_LONG).show() }
}
