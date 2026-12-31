package io.github.simbridge.ui

import androidx.compose.material3.RadioButton
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.telecom.TelecomManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PhoneCallback
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Voicemail
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.navigationBarsPadding
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Refresh
import io.github.simbridge.R
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.simbridge.BuildConfig
import io.github.simbridge.DisplayMode
import io.github.simbridge.LinkCore
import io.github.simbridge.PairedGateway
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import io.github.simbridge.LinkService
import io.github.simbridge.LinkState
import io.github.simbridge.SystemSms
import io.github.simbridge.isDefaultSmsApp
import io.github.simbridge.Telecom
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(core: LinkCore, section: Int? = null, onSection: (Int?) -> Unit = {}, onSimPhone: () -> Unit = {},
                   onBlocked: () -> Unit = {}, onRecordings: () -> Unit = {}, onTool: (Tool) -> Unit = {}, onTranscripts: () -> Unit = {}) {
    if (section == null) { SettingsHub(core, onSection); return }
    if (section == ABOUT_SECTION) { AboutScreen { onSection(null) }; return }
    val ctx = LocalContext.current
    val status by core.status.collectAsState()
    var pasting by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<PairedGateway?>(null) }
    var confirmUnpair by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1500); tick++ } }   // refresh account / battery state after returning
    val accountOn = remember(tick) { Telecom.isEnabled(ctx) }
    val batteryOk = remember(tick) { ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName) }
    val smsRole = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { tick++ }

    val scan = rememberPairingScanner(onPaste = { pasting = true }) { pending = it }

    val tab = section
    PageScaffold(stringResource(SECTIONS[section].title), onBack = { onSection(null) }) {
            val connected = status.state == LinkState.CONNECTED
            val mirrorOk = remember(tick) { SystemSms.permitted(ctx) }
            val smsDefault = remember(tick) { isDefaultSmsApp(ctx) }
            var mirrorOn by remember { mutableStateOf(core.prefs.mirrorToSystem) }
            val paired = remember(tick) { core.prefs.paired }
            var autoRec by remember { mutableStateOf(core.prefs.autoRecord) }
            var backupPw by remember { mutableStateOf<String?>(null) }
            var pwAsk by remember { mutableStateOf<Pair<String, android.net.Uri?>?>(null) }
            val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
                uri ?: return@rememberLauncherForActivityResult
                val r = runCatching { io.github.simbridge.Backup.export(ctx, uri, backupPw) }
                backupPw = null
                android.widget.Toast.makeText(ctx, r.fold({ ctx.getString(R.string.backup_exported, it) }, { ctx.getString(R.string.backup_export_failed, it.message.orEmpty()) }),
                    android.widget.Toast.LENGTH_LONG).show()
            }
            val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
                uri ?: return@rememberLauncherForActivityResult
                // An encrypted file: ask for its password, then import.
                if (runCatching { io.github.simbridge.Backup.isEncrypted(ctx, uri) }.getOrDefault(false)) { pwAsk = "import" to uri; return@rememberLauncherForActivityResult }
                val r = runCatching { io.github.simbridge.Backup.import(ctx, uri) }
                android.widget.Toast.makeText(ctx, r.fold({ ctx.getString(R.string.backup_imported, it) }, { ctx.getString(R.string.backup_import_failed, it.message.orEmpty()) }),
                    android.widget.Toast.LENGTH_LONG).show()
            }
            var web by remember { mutableStateOf(core.prefs.webTexts) }
            var webCode by remember { mutableStateOf(core.web.code) }
            var share by remember { mutableStateOf(core.prefs.shareContacts) }
            var remote by remember { mutableStateOf(core.prefs.remoteHost) }
            var remoteSaved by remember { mutableStateOf(core.prefs.remoteHost) }
            var vpnOnly by remember { mutableStateOf(core.prefs.vpnOnly) }
            val latest by io.github.simbridge.UpdateCheck.latest.collectAsState()
            var upd by remember { mutableStateOf(core.prefs.updateCheck) }
            if (tab == 0) {
                Card(Icons.Filled.Wifi, stringResource(R.string.set_connection),
                    if (connected) stringResource(R.string.set_connected_via, status.network ?: "",status.host ?: "") else status.detail.ifBlank { stringResource(R.string.not_connected) },
                    ok = connected) {
                    FilledTonalButton({ core.reconnect() }) { Text(stringResource(R.string.reconnect)) }
                }
                if (!BuildConfig.PLAY) Group(null, listOf { GroupRow(Icons.Filled.Wifi, stringResource(R.string.tool_hotspot), stringResource(R.string.places_title) + " · " + stringResource(R.string.links_title),
                    Tint.Teal, { onTool(Tool.HOTSPOT) }) })
                Card(Icons.Filled.QrCodeScanner, stringResource(R.string.set_pair),
                    if (paired != null) stringResource(R.string.set_paired, paired.fingerprint.take(8))
                    else stringResource(R.string.set_pair_how),
                    ok = paired != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(scan) { Text(if (paired == null) stringResource(R.string.scan_code) else stringResource(R.string.scan_again)) }
                        TextButton({ pasting = !pasting }) { Text(stringResource(R.string.paste_link)) }
                        if (paired != null) TextButton({ confirmUnpair = true }) { Text(stringResource(R.string.unpair)) }
                    }
                    if (pasting) {
                        OutlinedTextField(link, { link = it.trim() }, singleLine = true, label = { Text("simbridge://pair?…") },
                            modifier = Modifier.fillMaxWidth())
                        Button({ pending = PairedGateway.parse(link) ?: run {
                            android.widget.Toast.makeText(ctx, ctx.getString(R.string.not_pair_link), android.widget.Toast.LENGTH_SHORT).show(); null
                        } }, enabled = link.isNotEmpty()) { Text(stringResource(R.string.pair)) }
                    }
                }
                Card(Icons.Filled.BatteryChargingFull, stringResource(R.string.set_battery),
                    if (batteryOk) stringResource(R.string.set_battery_on)
                    else stringResource(R.string.set_battery_off),
                    ok = batteryOk) {
                    if (!batteryOk) Button({
                        runCatching {
                            ctx.startActivity(batterySettings(ctx).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }) { Text(stringResource(R.string.allow)) }
                }
                Card(Icons.Filled.Contacts, stringResource(R.string.set_more_title), stringResource(R.string.set_more_text), ok = true) {
                    SwitchLine(stringResource(R.string.set_share_contacts), share, onChange = { share = it; core.prefs.shareContacts = it; if (it) core.control.syncContacts() })
                    OutlinedTextField(remote, { remote = it.trim() }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.set_remote)) }, supportingText = { Text(stringResource(R.string.set_remote_help)) })
                    TextButton({
                        core.prefs.remoteHost = remote; remoteSaved = remote
                        if (remote.isBlank()) { vpnOnly = false; core.prefs.vpnOnly = false }
                        core.reconnect()
                    }) { Text(stringResource(R.string.save)) }
                    if (remoteSaved.isNotBlank()) SwitchLine(stringResource(R.string.vpn_only), vpnOnly, stringResource(R.string.vpn_only_n)) {
                        vpnOnly = it; core.prefs.vpnOnly = it; core.reconnect() }
                }
                Text(stringResource(R.string.set_footer),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp))
            }
            if (tab == 1) {
                val gwNow = core.control.status.collectAsState().value
                if (BuildConfig.PLAY) Group(null, listOf { GroupRow(Icons.Filled.Block, stringResource(R.string.blocked_title), stringResource(R.string.blocked_sub), Tint.Red, onBlocked) })
                else Group(null, listOf(
                    { GroupRow(Icons.Filled.Voicemail, stringResource(R.string.tool_calls),
                        stringResource(if (gwNow?.vmOn == true) R.string.home_vm_on else R.string.home_vm_off), Tint.Green, { onTool(Tool.CALLS) }) },
                    { GroupRow(Icons.Filled.Translate, stringResource(R.string.set_translate), stringResource(R.string.calls_translate_sub), Tint.Blue, { onSection(TRANSLATE_SECTION) }) },
                    { GroupRow(Icons.Filled.Subtitles, stringResource(R.string.tx_title), stringResource(R.string.tx_row_sub), Tint.Teal, onTranscripts) },
                    { GroupRow(Icons.Filled.Mic, stringResource(R.string.recordings), null, Tint.Purple, onRecordings) },
                    { GroupRow(Icons.Filled.Block, stringResource(R.string.blocked_title), stringResource(R.string.blocked_sub), Tint.Red, onBlocked) },
                ))
                QuietCard(core)
                var own by remember { mutableStateOf(Telecom.selfManaged(ctx)) }
                val ready = own || accountOn
                Card(Icons.Filled.Phone, stringResource(if (own) R.string.own_calls_title else R.string.set_calls),
                    stringResource(if (own) R.string.own_calls_on else if (ready) R.string.set_calls_on else R.string.set_calls_off) +
                        (if (ready) "" else "\n" + stringResource(R.string.acct_turn_on, Telecom.turnedOff(ctx).joinToString(", "))), ok = ready) {
                    if (!ready) Button({
                        runCatching { ctx.startActivity(Intent(TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }) { Text(stringResource(R.string.set_open_accounts)) }
                    // Tablets without a Phone app have no other way.
                    if (!Telecom.noPhoneApp(ctx)) SwitchLine(stringResource(R.string.own_calls_title), own, stringResource(R.string.own_calls_sub)) {
                        Telecom.setOwnCallScreen(ctx, it); own = it
                    }
                }
                SimCallsCard(core, tick)
                Card(Icons.Filled.Mic, stringResource(R.string.set_audio),
                    if (LinkService.micReady) stringResource(R.string.ready) else stringResource(R.string.set_audio_off),
                    ok = LinkService.micReady) {}
                if (!BuildConfig.PLAY) Card(Icons.Filled.Mic, stringResource(R.string.set_recording),
                    stringResource(R.string.set_recording_text), ok = true) {
                    SwitchLine(stringResource(R.string.set_record_all), autoRec, onChange = { autoRec = it; core.prefs.autoRecord = it })
                }
                if (own) {
                    var full by remember { mutableStateOf(core.prefs.fullScreenCalls) }
                    Card(Icons.Filled.Call, stringResource(R.string.call_alert_title), stringResource(R.string.call_alert_sub), ok = true) {
                        for ((value, title, sub) in listOf(Triple(true, R.string.call_alert_full, R.string.call_alert_full_sub),
                                Triple(false, R.string.call_alert_notif, R.string.call_alert_notif_sub))) {
                            Row(Modifier.fillMaxWidth().clickable { full = value; core.prefs.fullScreenCalls = value }.padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(full == value, { full = value; core.prefs.fullScreenCalls = value })
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
                                    Text(stringResource(sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                LastCallCard(core)
                var asked by remember { mutableStateOf(false) }
                Group(null, listOf { GroupRow(Icons.AutoMirrored.Filled.PhoneCallback, stringResource(R.string.testcall_title),
                    stringResource(if (asked) R.string.testcall_asked else R.string.testcall_sub), Tint.Teal, { asked = core.control.testCall(10) }, opens = false) })
            }
            if (!BuildConfig.PLAY && tab == TRANSLATE_SECTION) { if (core.prefs.privateMode) Text(stringResource(R.string.priv_translate), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 8.dp)); TranslationCard(core) }
            val smsRoleOk = remember { io.github.simbridge.smsRoleAvailable(ctx) }
            if (tab == 2) {
                if (smsRoleOk) Card(Icons.Filled.Sms, stringResource(R.string.set_sms),
                    if (smsDefault) stringResource(R.string.set_sms_on)
                    else stringResource(R.string.set_sms_off),
                    ok = true) {
                    if (!smsDefault) FilledTonalButton({ smsRole.launch(ctx.getSystemService(android.app.role.RoleManager::class.java)
                        .createRequestRoleIntent(android.app.role.RoleManager.ROLE_SMS)) }) { Text(stringResource(R.string.set_sms_make)) }
                }
                if (!BuildConfig.PLAY && smsRoleOk && !smsDefault) Card(Icons.Filled.Sms, stringResource(R.string.set_mirror),
                    when {
                        !mirrorOn -> stringResource(R.string.set_mirror_off)
                        mirrorOk -> stringResource(R.string.set_mirror_on)
                        else -> stringResource(R.string.set_mirror_adb) +
                            "adb shell appops set ${ctx.packageName} WRITE_SMS allow"
                    }, ok = true) {
                    SwitchLine(stringResource(R.string.set_mirror_switch), mirrorOn, onChange = { mirrorOn = it; core.prefs.mirrorToSystem = it })
                }
                if (!BuildConfig.PLAY) Card(Icons.Filled.Computer, stringResource(R.string.set_web_title), stringResource(R.string.set_web_text), ok = true) {
                    SwitchLine(stringResource(R.string.set_web_switch), web, onChange = { on -> web = on; core.prefs.webTexts = on; if (on) { webCode = core.web.newCode(); core.web.start() } else core.web.stop() })
                    if (web) {
                        val ip = remember { localIp() }
                        Text("https://${ip ?: "…"}:${core.web.port}", style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.set_web_code, webCode), style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(R.string.set_web_warning), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                RulesCard(core)
                Card(Icons.Filled.Sms, stringResource(R.string.set_swipe), stringResource(R.string.set_swipe_text), ok = true) {
                    Column {
                        SwipePicker(stringResource(R.string.set_swipe_right), core.prefs.swipeRight) { core.prefs.swipeRight = it }
                        SwipePicker(stringResource(R.string.set_swipe_left), core.prefs.swipeLeft) { core.prefs.swipeLeft = it }
                    }
                }
                var otp by remember { mutableStateOf(core.prefs.otpCopy) }
                Card(Icons.Filled.Sms, stringResource(R.string.set_otp), stringResource(R.string.set_otp_text), ok = true) {
                    SwitchLine(stringResource(R.string.set_otp_switch), otp, onChange = { otp = it; core.prefs.otpCopy = it })
                }
                // Texts on this phone: the SIM phone keeps them all, so older ones can live there.
                var keep by remember { mutableStateOf(core.prefs.keepMessagesDays) }
                Card(Icons.Filled.Inbox, stringResource(R.string.msg_keep_title), stringResource(R.string.msg_keep_text), ok = true) {
                    ChipRow {
                        listOf(0 to R.string.keep_all, 365 to R.string.keep_1y, 90 to R.string.keep_3m, 30 to R.string.keep_1m).forEach { (d, label) ->
                            androidx.compose.material3.FilterChip(keep == d, {
                                keep = d; core.prefs.keepMessagesDays = d; core.store.applyRetention(d)
                            }, { Text(stringResource(label)) })
                        }
                    }
                }
                if (!BuildConfig.PLAY) Card(Icons.Filled.Sms, stringResource(R.string.wa_title), stringResource(R.string.wa_text), ok = true) {}
            }
            if (tab == BACKUP_SECTION) {
                Card(Icons.Filled.Save, stringResource(R.string.set_backup),
                    stringResource(R.string.set_backup_text), ok = true) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton({ pwAsk = "export" to null }) { Text(stringResource(R.string.backup_export)) }
                        TextButton({ importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) { Text(stringResource(R.string.backup_import)) }
                    }
                }
                pwAsk?.let { (mode, uri) ->
                    var pw by remember { mutableStateOf("") }
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { pwAsk = null },
                        title = { Text(stringResource(R.string.backup_pw_title)) },
                        text = {
                            Column {
                                Text(stringResource(if (mode == "export") R.string.backup_pw_export else R.string.backup_pw_import))
                                OutlinedTextField(pw, { pw = it }, singleLine = true,
                                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
                            }
                        },
                        confirmButton = {
                            TextButton({
                                pwAsk = null
                                if (mode == "export") {
                                    backupPw = pw.ifEmpty { null }
                                    exportLauncher.launch("simbridge-backup-${java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())}" +
                                        if (pw.isEmpty()) ".json" else ".sbx")
                                } else {
                                    val r = runCatching { io.github.simbridge.Backup.import(ctx, uri!!, pw) }
                                    android.widget.Toast.makeText(ctx, r.fold({ ctx.getString(R.string.backup_imported, it) }, { ctx.getString(R.string.backup_import_failed, it.message.orEmpty()) }),
                                        android.widget.Toast.LENGTH_LONG).show()
                                }
                            }, enabled = mode == "export" || pw.isNotEmpty()) { Text(stringResource(R.string.ok)) }
                        },
                        dismissButton = { TextButton({ pwAsk = null }) { Text(stringResource(R.string.cancel)) } },
                    )
                }
            }
            if (tab == 3) {
                // Display options (applies instantly, no restart)
                val dm = core.prefs.displayMode
                Card(Icons.Filled.Visibility, stringResource(R.string.set_display_title), stringResource(R.string.set_display_text), ok = true) {
                    for (mode in DisplayMode.values()) {
                        Row(Modifier.fillMaxWidth().clickable { core.prefs.displayMode = mode }.padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = dm == mode, onClick = { core.prefs.displayMode = mode })
                            Text(stringResource(mode.stringRes), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                val openUrl: (String) -> Unit = { u -> runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u))) } }
                var ownPihole by remember { mutableStateOf(core.prefs.piholeUrl.isNotBlank()) }
                // Ad blocking on the SIM phone lives in the SIM phone tab; this is for a Pi-hole of your own.
                if (BuildConfig.PLAY) Unit
                else if (ownPihole) PiholeCard(core.prefs, openUrl)
                else TextButton({ ownPihole = true }) { Text(stringResource(R.string.ab_own_pihole)) }

            }
            if (tab == PRIVACY_SECTION) PrivacyCards(core)
            if (!BuildConfig.PLAY && tab == UPDATES_SECTION) {
                if (core.prefs.privateMode) Text(stringResource(R.string.priv_updates), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 8.dp))
                val upState by io.github.simbridge.Updater.state.collectAsState()
                var auto by remember { mutableStateOf(core.prefs.autoUpdate) }
                val gw = core.control.status.collectAsState().value
                val release = latest ?: io.github.simbridge.UpdateCheck.releaseVersion(ctx)
                val gwOld = gw != null && gw.version.isNotBlank() && release != null &&
                    io.github.sparkcyf.voicesipagent.voice.GitHubRelease.newer(release, gw.version)
                Card(Icons.Filled.Refresh, stringResource(R.string.set_updates),
                    latest?.let { stringResource(R.string.set_update_available, it) } ?: stringResource(R.string.set_updates_text, io.github.simbridge.BuildConfig.VERSION_NAME),
                    ok = latest == null && !gwOld) {
                    SwitchLine(stringResource(R.string.set_update_daily), upd, onChange = { upd = it; core.prefs.updateCheck = it })
                    SwitchLine(stringResource(R.string.upd_auto), auto, onChange = { auto = it; core.prefs.autoUpdate = it })
                    var wifiOnly by remember { mutableStateOf(core.prefs.updateWifiOnly) }
                    SwitchLine(stringResource(R.string.upd_wifi), wifiOnly, onChange = { wifiOnly = it; core.prefs.updateWifiOnly = it })
                    var beta by remember { mutableStateOf(core.prefs.updateBeta) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.upd_beta), style = MaterialTheme.typography.bodyLarge)
                            Text(stringResource(R.string.upd_beta_n), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(beta, { beta = it; core.control.setBeta(it); io.github.simbridge.UpdateCheck.maybeCheck(ctx, force = true) })
                    }
                    // What's new in the offered version, from its release notes.
                    val notes = io.github.simbridge.UpdateCheck.notes(ctx)
                    if (latest != null && notes.isNotBlank()) {
                        Text(stringResource(R.string.upd_whats_new), style = MaterialTheme.typography.labelLarge)
                        Text(notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    when (upState.phase) {
                        io.github.simbridge.Updater.Phase.DOWNLOADING -> {
                            Text(stringResource(R.string.upd_downloading, upState.progress), style = MaterialTheme.typography.bodyMedium)
                            androidx.compose.material3.LinearProgressIndicator({ upState.progress / 100f }, Modifier.fillMaxWidth())
                        }
                        io.github.simbridge.Updater.Phase.INSTALLING -> Text(stringResource(R.string.upd_installing), style = MaterialTheme.typography.bodyMedium)
                        io.github.simbridge.Updater.Phase.NEEDS_TAP -> Text(stringResource(R.string.upd_tap_text), style = MaterialTheme.typography.bodyMedium)
                        io.github.simbridge.Updater.Phase.FAILED -> Text(stringResource(R.string.upd_failed, upState.error.orEmpty()),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        else -> Unit
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton({ io.github.simbridge.UpdateCheck.maybeCheck(ctx, force = true) }) { Text(stringResource(R.string.set_check_now)) }
                        if (latest != null) FilledTonalButton({ io.github.simbridge.Updater.install(ctx, latest!!) },
                            enabled = upState.phase != io.github.simbridge.Updater.Phase.DOWNLOADING && upState.phase != io.github.simbridge.Updater.Phase.INSTALLING
                        ) { Text(stringResource(R.string.upd_install)) }
                        if (latest != null) TextButton({ io.github.simbridge.UpdateCheck.skip(ctx, latest!!) }) { Text(stringResource(R.string.upd_skip)) }
                    }
                    // The SIM phone updates itself too; this asks it to do it now.
                    if (gw != null && gw.version.isNotBlank()) {
                        Text(stringResource(if (gwOld) R.string.upd_gw_old else R.string.upd_gw_ok, gw.version, release ?: gw.version),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        var asked by remember { mutableStateOf(false) }
                        if (gwOld) FilledTonalButton({ asked = core.control.updateGateway(core.prefs.updateBeta) }, enabled = !asked) {
                            Text(stringResource(if (asked) R.string.upd_gw_asked else R.string.upd_gw_now))
                        }
                    }
                }
            }
    }
    ConfirmPairing(core, pending) { pending = null; pasting = false; link = ""; tick++ }
    if (confirmUnpair) AlertDialog(
        onDismissRequest = { confirmUnpair = false },
        title = { Text(stringResource(R.string.unpair_q)) },
        text = { Text(stringResource(R.string.unpair_text)) },
        confirmButton = { TextButton({ core.unpair(); confirmUnpair = false; tick++ }) { Text(stringResource(R.string.unpair)) } },
        dismissButton = { TextButton({ confirmUnpair = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun ConfirmPairing(core: LinkCore, g: PairedGateway?, onDone: () -> Unit) {
    if (g == null) return
    val current = core.prefs.paired
    val replaces = current != null && (current.id != g.id || current.fingerprint != g.fingerprint)
    AlertDialog(
        onDismissRequest = onDone,
        icon = { Icon(Icons.Filled.QrCodeScanner, null) },
        title = { Text(stringResource(R.string.pair_q)) },
        text = {
            Column {
                Text(stringResource(R.string.pair_q_text, g.id.take(6), g.fingerprint.take(8)))
                // A link from a web page or a chat can open this too: say plainly what is replaced.
                if (replaces) {
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.pair_replace_warning), color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            TextButton({ core.pair(g); onDone() }) {
                Text(stringResource(if (replaces) R.string.pair_replace else R.string.pair),
                    color = if (replaces) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.Unspecified)
            }
        },
        dismissButton = { TextButton(onDone) { Text(stringResource(R.string.cancel)) } },
    )
}



/** A settings card: heading, one line of explanation, then its controls. [ok] false shows what is wrong in red. */
@Composable
internal fun Card(icon: ImageVector, title: String, text: String, ok: Boolean, tint: Color = MaterialTheme.colorScheme.primary, actions: @Composable () -> Unit) = Panel {
    Row(verticalAlignment = if (text.length > 90) Alignment.Top else Alignment.CenterVertically) {
        TintedIcon(if (ok) icon else Icons.Filled.Warning, if (ok) tint else Status.bad())
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (text.isNotBlank()) Text(text, style = MaterialTheme.typography.bodyMedium,
                color = if (ok) MaterialTheme.colorScheme.onSurfaceVariant else Status.bad())
        }
    }
    Spacer(Modifier.size(8.dp))
    actions()
}

/** Where battery optimization is turned off: a direct question, or (Play edition) Android's own list. */
internal fun batterySettings(ctx: android.content.Context) = if (BuildConfig.PLAY) Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    else Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))

/** This phone's Wi-Fi / LAN IPv4 address, for the browser link. */
private fun localIp(): String? = runCatching {
    java.net.NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.toList() }.firstOrNull { it is java.net.Inet4Address && it.isSiteLocalAddress }?.hostAddress
}.getOrNull()

@Composable
private fun TranslationCard(core: LinkCore) {
    val ctx = LocalContext.current
    val prefs = core.prefs
    var mode by remember { mutableStateOf(prefs.translateMode) }
    var engine by remember { mutableStateOf(prefs.translateEngine) }
    var caller by remember { mutableStateOf(prefs.callerLang) }
    var mine by remember { mutableStateOf(prefs.myLang) }
    var pause by remember { mutableIntStateOf(prefs.pauseMs) }
    var onDevice by remember { mutableStateOf(prefs.translateOnDevice) }
    var speakToMe by remember { mutableStateOf(prefs.speakToMe) }
    var bubble by remember { mutableStateOf(prefs.captionBubble) }
    var large by remember { mutableStateOf(prefs.captionLarge) }
    var groq by remember { mutableStateOf(prefs.groqKey) }
    var cerebras by remember { mutableStateOf(prefs.cerebrasKey) }
    var gemini by remember { mutableStateOf(prefs.geminiKey) }
    var model by remember { mutableStateOf(prefs.translateModel) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1500); tick++ } }
    val overlayOk = remember(tick) { Settings.canDrawOverlays(ctx) }
    fun open(url: String) = runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }

    Card(Icons.Filled.Translate, stringResource(R.string.set_translate), stringResource(R.string.set_translate_text), ok = true) {
        Text(stringResource(R.string.set_tr_start), style = MaterialTheme.typography.labelLarge)
        ChipRow {
            listOf(io.github.simbridge.TranslateMode.OFF to R.string.tr_off, io.github.simbridge.TranslateMode.CAPTIONS to R.string.tr_captions,
                io.github.simbridge.TranslateMode.VOICE to R.string.tr_voice).forEach { (m, label) ->
                androidx.compose.material3.FilterChip(mode == m, { mode = m; prefs.translateMode = m }, { Text(stringResource(label)) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LangPicker(stringResource(R.string.set_tr_caller), caller, Modifier.weight(1f)) { caller = it; prefs.callerLang = it }
            LangPicker(stringResource(R.string.set_tr_me), mine, Modifier.weight(1f)) { mine = it; prefs.myLang = it }
        }

        Spacer(Modifier.size(8.dp))
        Text(stringResource(R.string.set_tr_engine), style = MaterialTheme.typography.labelLarge)
        io.github.simbridge.Engine.entries.forEach { e ->
            Row(Modifier.fillMaxWidth().clickable { engine = e; prefs.translateEngine = e }, verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.RadioButton(engine == e, { engine = e; prefs.translateEngine = e })
                Column(Modifier.weight(1f)) {
                    Text(stringResource(e.title), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(e.note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (!onDevice) {
            KeyField(stringResource(R.string.set_groq_key), groq, "https://console.groq.com/keys", ::open) { groq = it; prefs.groqKey = it }
            if (engine == io.github.simbridge.Engine.CEREBRAS)
                KeyField(stringResource(R.string.set_cerebras_key), cerebras, engine.keyUrl, ::open) { cerebras = it; prefs.cerebrasKey = it }
            if (engine == io.github.simbridge.Engine.GEMINI)
                KeyField(stringResource(R.string.set_gemini_key), gemini, engine.keyUrl, ::open) { gemini = it; prefs.geminiKey = it }
            if (engine != io.github.simbridge.Engine.ON_DEVICE)
                OutlinedTextField(model, { model = it; prefs.translateModel = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.set_translate_model)) }, placeholder = { Text(engine.model) })
        }
        VoiceSettings(prefs, geminiKeyShown = !onDevice && engine == io.github.simbridge.Engine.GEMINI, open = ::open)

        Spacer(Modifier.size(8.dp))
        Text(stringResource(R.string.set_tr_pause), style = MaterialTheme.typography.labelLarge)
        ChipRow {
            listOf(250 to R.string.set_tr_fast, 450 to R.string.set_tr_normal, 800 to R.string.set_tr_patient).forEach { (ms, label) ->
                androidx.compose.material3.FilterChip(pause == ms, { pause = ms; prefs.pauseMs = ms }, { Text(stringResource(label)) })
            }
        }
        SwitchRow(stringResource(R.string.set_tr_bubble), bubble) {
            bubble = it; prefs.captionBubble = it
            if (it && !overlayOk)
                runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName))) }
        }
        if (bubble && !overlayOk) TextButton({
            runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName))) }
        }) { Text(stringResource(R.string.set_tr_bubble_allow)) }
        var liveCap by remember { mutableStateOf(prefs.liveCaptions) }
        SwitchRow(stringResource(R.string.set_tr_live), liveCap) { liveCap = it; prefs.liveCaptions = it }
        SwitchRow(stringResource(R.string.set_tr_speak_me), speakToMe) { speakToMe = it; prefs.speakToMe = it }
        SwitchRow(stringResource(R.string.set_tr_large), large) { large = it; prefs.captionLarge = it }
        SwitchRow(stringResource(R.string.set_translate_offline), onDevice) {
            onDevice = it; prefs.translateOnDevice = it
            if (it) { io.github.simbridge.OfflineTranslate.prepare(ctx, caller, mine); io.github.simbridge.OnDeviceStt.prepare(ctx, listOf(caller, mine)) }
        }
        OfflineLanguages(caller, mine)
    }
}

@Composable
internal fun SwitchRow(text: String, on: Boolean, set: (Boolean) -> Unit) = SwitchLine(text, on, onChange = set)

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
        androidx.compose.material3.OutlinedButton({ open = true }, Modifier.fillMaxWidth()) {
            Column {
                Text(label, style = MaterialTheme.typography.labelSmall)
                Text(io.github.simbridge.Langs.label(code))
            }
        }
        androidx.compose.material3.DropdownMenu(open, { open = false }) {
            io.github.simbridge.Langs.all.forEach { c ->
                androidx.compose.material3.DropdownMenuItem({ Text(io.github.simbridge.Langs.label(c) + "  ·  " + io.github.simbridge.Langs.name(c)) },
                    { pick(c); open = false })
            }
        }
    }
}

/** One swipe direction on a conversation and what it does. */
@Composable
private fun SwipePicker(label: String, value: String, set: (String) -> Unit) {
    var current by remember { mutableStateOf(value) }
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Box {
            TextButton({ open = true }) { Text(stringResource(ConvAction.label(current))) }
            androidx.compose.material3.DropdownMenu(open, { open = false }) {
                ConvAction.all.forEach { a ->
                    androidx.compose.material3.DropdownMenuItem(text = { Text(stringResource(ConvAction.label(a))) },
                        onClick = { current = a; set(a); open = false })
                }
            }
        }
    }
}

/** The settings sections: one row each on the Settings page. */
internal data class SettingsSection(val title: Int, val summary: Int, val icon: ImageVector, val tint: Color)

internal val SECTIONS = listOf(
    SettingsSection(R.string.set_tab_connection, R.string.sec_connection_sub, Icons.Filled.Link, Tint.Blue),
    SettingsSection(R.string.set_tab_calls, R.string.sec_calls_sub, Icons.Filled.Call, Tint.Green),
    SettingsSection(R.string.set_tab_messages, R.string.sec_messages_sub, Icons.Filled.Sms, Tint.Purple),
    SettingsSection(R.string.set_sec_display, R.string.sec_display_sub, Icons.Filled.Visibility, Tint.Orange),
    SettingsSection(R.string.about_title, R.string.about_sub, Icons.Filled.Info, Tint.Teal),
    SettingsSection(R.string.set_translate, R.string.calls_translate_sub, Icons.Filled.Translate, Tint.Blue),
    SettingsSection(R.string.set_backup, R.string.sec_backup_sub, Icons.Filled.Save, Tint.Teal),
    SettingsSection(R.string.set_updates, R.string.sec_updates_sub, Icons.Filled.Refresh, Tint.Green),
    SettingsSection(R.string.sec_privacy, R.string.sec_privacy_sub, Icons.Filled.Security, Tint.Red),
)
internal const val ABOUT_SECTION = 4
internal const val TRANSLATE_SECTION = 5
internal const val BACKUP_SECTION = 6
internal const val UPDATES_SECTION = 7
internal const val PRIVACY_SECTION = 8

/** The order on the Settings page (the numbers above are kept, other pages link to them). */
private val HUB = if (BuildConfig.PLAY) listOf(listOf(0, 1, 2), listOf(PRIVACY_SECTION, 3, BACKUP_SECTION, ABOUT_SECTION)) else listOf(listOf(0, 1, TRANSLATE_SECTION, 2), listOf(PRIVACY_SECTION, 3, BACKUP_SECTION, UPDATES_SECTION, ABOUT_SECTION))

/** Settings, top level: the connection state, then one row per section. */
@Composable
private fun SettingsHub(core: LinkCore, onSection: (Int) -> Unit) {
    val status by core.status.collectAsState()
    val connected = status.state == LinkState.CONNECTED
    PageScaffold(stringResource(R.string.tab_settings), onBack = null) {
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
                    Text("v" + io.github.simbridge.BuildConfig.VERSION_NAME + " · " + core.prefs.user,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                StatusPill(if (connected) stringResource(R.string.dash_connected) else status.detail.ifBlank { stringResource(R.string.dash_offline) },
                    if (connected) Status.ok() else Status.bad())
            }
        }
        HUB.forEach { part ->
            VSpace(4.dp)
            Group(null, part.map { i -> { val sec = SECTIONS[i]; GroupRow(sec.icon, stringResource(sec.title), stringResource(sec.summary), sec.tint, { onSection(i) }) } })
        }
    }
}
