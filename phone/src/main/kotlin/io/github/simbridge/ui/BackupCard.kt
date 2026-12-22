package io.github.simbridge.ui

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.simbridge.LinkApp
import io.github.simbridge.PhotoBackup
import io.github.simbridge.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Photo and file backup to the SIM phone: folders, where to keep them, back up now, free up space. */
@Composable
internal fun BackupCard() {
    val ctx = LocalContext.current
    val core = remember { LinkApp.core(ctx) }
    val prefs = core.prefs
    var on by remember { mutableStateOf(prefs.backupOn) }
    var folders by remember { mutableStateOf(prefs.backupFolders) }
    var target by remember { mutableStateOf(prefs.backupTarget) }
    val st by PhotoBackup.state.collectAsState()
    val roots by core.control.backupRoots.collectAsState()
    var freeable by remember { mutableStateOf(0 to 0L) }
    var freeMsg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(st.running) { freeable = withContext(Dispatchers.IO) { PhotoBackup.freeable(ctx) } }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            folders = folders + uri.toString(); prefs.backupFolders = folders; PhotoBackup.schedule(ctx)
        }
    }

    Card(Icons.Filled.PhotoLibrary, stringResource(R.string.bk_title), stringResource(R.string.bk_text), ok = !on || folders.isNotEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.bk_switch), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(on, { on = it; prefs.backupOn = it; PhotoBackup.schedule(ctx) })
        }
        folders.forEach { f ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val name = runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(f)).substringAfter(':').ifBlank { "/" } }.getOrDefault(f)
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                IconButton({
                    runCatching { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(f), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
                    folders = folders - f; prefs.backupFolders = folders; PhotoBackup.schedule(ctx)
                }) { Icon(Icons.Filled.Close, stringResource(R.string.bk_remove_folder)) }
            }
        }
        TextButton({ pick.launch(null) }) { Text(stringResource(R.string.bk_add_folder)) }
        // Where on the SIM phone: its storage, or the SD card when one is in.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("internal" to R.string.bk_to_phone, "sd" to R.string.bk_to_sd).forEach { (id, label) ->
                if (id == "internal" || "sd" in roots) FilterChip(target == id, { target = id; prefs.backupTarget = id }, {
                    Text(stringResource(label) + (roots[id]?.let { " · " + ctx.getString(R.string.bk_free_gb, it / 1_073_741_824.0) } ?: ""))
                })
            }
        }
        Text(st.message ?: if (prefs.lastBackup > 0) stringResource(R.string.bk_last,
            android.text.format.DateUtils.getRelativeTimeSpanString(prefs.lastBackup)) else stringResource(R.string.bk_when),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (st.running && st.total > 0) androidx.compose.material3.LinearProgressIndicator({ st.done / st.total.toFloat() }, Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton({ Thread({ PhotoBackup.run(ctx, manual = true) }, "backup-now").start() },
                enabled = folders.isNotEmpty() && !st.running) { Text(stringResource(R.string.bk_now)) }
            if (st.running) TextButton({ PhotoBackup.stop() }) { Text(stringResource(R.string.cancel)) }
        }
        // Free up space: only files the SIM phone confirms it has.
        if (freeable.first > 0 && !st.running) {
            TextButton({
                scope.launch {
                    freeMsg = withContext(Dispatchers.IO) {
                        runCatching { ctx.getString(R.string.bk_freed, PhotoBackup.freeUp(ctx) / 1_048_576) }.getOrElse { it.message }
                    }
                    freeable = withContext(Dispatchers.IO) { PhotoBackup.freeable(ctx) }
                }
            }) { Text(stringResource(R.string.bk_free_space, freeable.first, freeable.second / 1_048_576)) }
        }
        freeMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
