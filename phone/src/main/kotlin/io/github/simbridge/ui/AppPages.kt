package io.github.simbridge.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.simbridge.Backup
import io.github.simbridge.BuildConfig
import io.github.simbridge.DisplayMode
import io.github.simbridge.LinkCore
import io.github.simbridge.R
import io.github.simbridge.UpdateCheck
import io.github.simbridge.Updater

/** Settings > App and help: how the app looks, its backup and updates, credits. */
@Composable
internal fun AppPage(core: LinkCore, onSection: (Int) -> Unit) {
    val latest by UpdateCheck.latest.collectAsState()
    var whatsapp by remember { mutableStateOf(false) }
    Group(null, rows(
        if (BuildConfig.PLAY) null else ({ GroupRow(Icons.Filled.SystemUpdate, stringResource(R.string.set_updates),
            latest?.let { stringResource(R.string.set_update_available, it) } ?: stringResource(R.string.set_updates_text, BuildConfig.VERSION_NAME), Tint.Teal, { onSection(Sections.UPDATES) }) }),
        { GroupRow(Icons.Filled.Info, stringResource(R.string.about_title), stringResource(R.string.about_sub), Tint.Teal, { onSection(Sections.ABOUT) }) },
        if (BuildConfig.PLAY) null else ({ GroupRow(Icons.Filled.Sms, stringResource(R.string.wa_title), null, Tint.Teal, { whatsapp = true }) }),
    ))
    BackupRows()
    Group(stringResource(R.string.set_display_title), DisplayMode.entries.map { m -> {
        Choice(core.prefs.displayMode == m, stringResource(m.stringRes), null) { core.prefs.displayMode = m }
    } })
    if (whatsapp) AlertDialog({ whatsapp = false }, title = { Text(stringResource(R.string.wa_title)) }, text = { Text(stringResource(R.string.wa_text)) },
        confirmButton = { TextButton({ whatsapp = false }) { Text(stringResource(R.string.ok)) } })
}

/** Saves the texts and settings to a file and brings them back, with a password if wanted. */
@Composable
private fun BackupRows() {
    val ctx = LocalContext.current
    var backupPw by remember { mutableStateOf<String?>(null) }
    var pwAsk by remember { mutableStateOf<Pair<String, Uri?>?>(null) }
    fun told(r: Result<Int>, ok: Int, bad: Int) =
        Toast.makeText(ctx, r.fold({ ctx.getString(ok, it) }, { ctx.getString(bad, it.message.orEmpty()) }), Toast.LENGTH_LONG).show()
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val r = runCatching { Backup.export(ctx, uri, backupPw) }
        backupPw = null
        told(r, R.string.backup_exported, R.string.backup_export_failed)
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        // An encrypted file: ask for its password, then import.
        if (runCatching { Backup.isEncrypted(ctx, uri) }.getOrDefault(false)) { pwAsk = "import" to uri; return@rememberLauncherForActivityResult }
        told(runCatching { Backup.import(ctx, uri) }, R.string.backup_imported, R.string.backup_import_failed)
    }
    Group(null, rows(
        { GroupRow(Icons.Filled.Save, stringResource(R.string.backup_save), stringResource(R.string.set_backup_text), Tint.Teal, { pwAsk = "export" to null }, lines = 4) },
        { GroupRow(Icons.Filled.FileOpen, stringResource(R.string.backup_restore), null, Tint.Teal, { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) },
    ))
    pwAsk?.let { (mode, uri) ->
        var pw by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pwAsk = null },
            title = { Text(stringResource(R.string.backup_pw_title)) },
            text = {
                Column {
                    Text(stringResource(if (mode == "export") R.string.backup_pw_export else R.string.backup_pw_import))
                    OutlinedTextField(pw, { pw = it }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                }
            },
            confirmButton = {
                TextButton({
                    pwAsk = null
                    if (mode == "export") {
                        backupPw = pw.ifEmpty { null }
                        exporter.launch("simbridge-backup-${java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())}" +
                            if (pw.isEmpty()) ".json" else ".sbx")
                    } else told(runCatching { Backup.import(ctx, uri!!, pw) }, R.string.backup_imported, R.string.backup_import_failed)
                }, enabled = mode == "export" || pw.isNotEmpty()) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton({ pwAsk = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** This app's updates, and the SIM phone's. */
@Composable
internal fun UpdatesPage(core: LinkCore) {
    val ctx = LocalContext.current
    val prefs = core.prefs
    val latest by UpdateCheck.latest.collectAsState()
    val state by Updater.state.collectAsState()
    val gw by core.control.status.collectAsState()
    var check by remember { mutableStateOf(prefs.updateCheck) }
    var auto by remember { mutableStateOf(prefs.autoUpdate) }
    var beta by remember { mutableStateOf(prefs.updateBeta) }
    var asked by remember { mutableStateOf(false) }
    val release = latest ?: UpdateCheck.releaseVersion(ctx)
    val theirs = gw?.version.orEmpty()
    val old = theirs.isNotBlank() && release != null && io.github.sparkcyf.voicesipagent.voice.GitHubRelease.newer(release, theirs)
    if (prefs.privateMode) Text(stringResource(R.string.priv_updates), Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium)
    Group(null, rows(
        { GroupChoice(latest?.let { stringResource(R.string.set_update_available, it) } ?: stringResource(R.string.set_updates_text, BuildConfig.VERSION_NAME)) {
            val notes = UpdateCheck.notes(ctx)
            if (latest != null && notes.isNotBlank()) {
                Text(stringResource(R.string.upd_whats_new), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
                Muted(notes)
            }
            when (state.phase) {
                Updater.Phase.DOWNLOADING -> {
                    Text(stringResource(R.string.upd_downloading, state.progress), style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator({ state.progress / 100f }, Modifier.fillMaxWidth())
                }
                Updater.Phase.INSTALLING -> Text(stringResource(R.string.upd_installing), style = MaterialTheme.typography.bodyMedium)
                Updater.Phase.NEEDS_TAP -> Text(stringResource(R.string.upd_tap_text), style = MaterialTheme.typography.bodyMedium)
                Updater.Phase.FAILED -> Text(stringResource(R.string.upd_failed, state.error.orEmpty()), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                else -> Unit
            }
            ChipRow(Modifier.padding(top = 8.dp)) {
                latest?.let { v ->
                    Button({ Updater.install(ctx, v) }, enabled = state.phase != Updater.Phase.DOWNLOADING && state.phase != Updater.Phase.INSTALLING) { Text(stringResource(R.string.upd_install)) }
                    TextButton({ UpdateCheck.skip(ctx, v) }) { Text(stringResource(R.string.upd_skip)) }
                }
                TextButton({ UpdateCheck.maybeCheck(ctx, force = true) }) { Text(stringResource(R.string.set_check_now)) }
            }
        } },
        // The SIM phone updates itself too; this asks it to do it now.
        if (theirs.isBlank()) null else ({ GroupRow(null, stringResource(if (old) R.string.upd_gw_old else R.string.upd_gw_ok, theirs, release ?: theirs),
            trailing = if (!old) null else ({ TextButton({ asked = core.control.updateGateway(prefs.updateBeta) }, enabled = !asked) { Text(stringResource(if (asked) R.string.upd_gw_asked else R.string.upd_gw_now)) } })) }),
    ))
    Group(null, rows(
        { GroupSwitch(stringResource(R.string.set_update_daily), check) { check = it; prefs.updateCheck = it } },
        { GroupSwitch(stringResource(R.string.upd_auto), auto, stringResource(R.string.upd_auto_n)) { auto = it; prefs.autoUpdate = it } },
        { GroupSwitch(stringResource(R.string.upd_beta), beta, stringResource(R.string.upd_beta_n)) { beta = it; core.control.setBeta(it); UpdateCheck.maybeCheck(ctx, force = true) } },
    ))
}
