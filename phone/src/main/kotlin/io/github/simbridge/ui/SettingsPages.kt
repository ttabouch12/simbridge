package io.github.simbridge.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Forward
import androidx.compose.material.icons.automirrored.filled.PhoneCallback
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoDelete
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Nightlight
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Voicemail
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.simbridge.BuildConfig
import io.github.simbridge.LinkCore
import io.github.simbridge.LinkState
import io.github.simbridge.PairedGateway
import io.github.simbridge.R
import io.github.simbridge.SystemSms
import io.github.simbridge.Telecom
import io.github.simbridge.TranslateMode
import io.github.simbridge.isDefaultSmsApp
import io.github.simbridge.smsRoleAvailable

/** Pairing and the link itself; other ways to connect are one page further. */
@Composable
internal fun ConnectionPage(core: LinkCore, onSection: (Int) -> Unit) {
    val status by core.status.collectAsState()
    val s by core.control.status.collectAsState()
    var pending by remember { mutableStateOf<PairedGateway?>(null) }
    var pasting by remember { mutableStateOf(false) }
    var confirmUnpair by remember { mutableStateOf(false) }
    var changed by remember { mutableIntStateOf(0) }
    val paired = remember(changed, status) { core.prefs.paired }
    val connected = status.state == LinkState.CONNECTED
    val scan = rememberPairingScanner(onPaste = { pasting = true }) { pending = it }

    if (paired == null) Notice(Icons.Filled.QrCodeScanner, stringResource(R.string.set_pair), stringResource(R.string.set_pair_how), stringResource(R.string.scan_code), Status.warn(), scan)
    else Group(null, rows(
        { GroupRow(Icons.Filled.Wifi, stringResource(if (connected) R.string.dash_connected else R.string.dash_offline),
            if (connected) listOfNotNull(status.network, status.host).joinToString(" · ") else status.detail, Tint.Blue, lines = 4,
            trailing = { TextButton({ core.reconnect() }) { Text(stringResource(R.string.reconnect)) } }) },
        { GroupRow(Icons.Filled.QrCodeScanner, stringResource(R.string.scan_again), stringResource(R.string.pair_key, paired.fingerprint.take(8)), Tint.Blue, scan) },
        { GroupRow(Icons.Filled.LinkOff, stringResource(R.string.unpair), null, Tint.Blue, { confirmUnpair = true }, opens = false) },
    ))
    Group(null, rows(
        if (BuildConfig.PLAY) null else ({ GroupRow(Icons.Filled.SettingsEthernet, stringResource(R.string.links_title), stringResource(R.string.links_sub), Tint.Blue, { onSection(Sections.LINKS) }) }),
        { GroupRow(Icons.Filled.VpnKey, stringResource(R.string.away_title), core.prefs.remoteHost.ifBlank { stringResource(R.string.off) }, Tint.Blue, { onSection(Sections.AWAY) }) },
        if (BuildConfig.PLAY) null else ({ GroupRow(Icons.Filled.Sms, stringResource(R.string.fwd_cmd_title), stringResource(R.string.commands_sub), Tint.Blue, { onSection(Sections.COMMANDS) }) }),
    ))
    if (s != null) PhonesCard(s)

    ConfirmPairing(core, pending) { pending = null; changed++ }
    if (pasting) PasteLink({ pasting = false }) { pending = it }
    if (confirmUnpair) AlertDialog(
        onDismissRequest = { confirmUnpair = false },
        title = { Text(stringResource(R.string.unpair_q)) },
        text = { Text(stringResource(R.string.unpair_text)) },
        confirmButton = { TextButton({ core.unpair(); confirmUnpair = false; changed++ }) { Text(stringResource(R.string.unpair)) } },
        dismissButton = { TextButton({ confirmUnpair = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

/** For when the code can't be scanned: the link the SIM phone copies. */
@Composable
private fun PasteLink(onClose: () -> Unit, onPair: (PairedGateway) -> Unit) {
    val ctx = LocalContext.current
    var link by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.paste_link)) },
        text = { OutlinedTextField(link, { link = it.trim() }, singleLine = true, label = { Text("simbridge://pair?…") }) },
        confirmButton = { TextButton({
            val g = PairedGateway.parse(link)
            if (g == null) Toast.makeText(ctx, R.string.not_pair_link, Toast.LENGTH_SHORT).show() else { onPair(g); onClose() }
        }, enabled = link.isNotEmpty()) { Text(stringResource(R.string.pair)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The SIM phone's address in the user's VPN. */
@Composable
internal fun AwayPage(core: LinkCore) {
    var remote by remember { mutableStateOf(core.prefs.remoteHost) }
    var saved by remember { mutableStateOf(core.prefs.remoteHost) }
    var vpnOnly by remember { mutableStateOf(core.prefs.vpnOnly) }
    Group(null, rows(
        { GroupChoice(null) {
            OutlinedTextField(remote, { remote = it.trim() }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.set_remote)) }, supportingText = { Text(stringResource(R.string.set_remote_help)) })
            Button({
                core.prefs.remoteHost = remote; saved = remote
                if (remote.isBlank()) { vpnOnly = false; core.prefs.vpnOnly = false }
                core.reconnect()
            }, enabled = remote != saved) { Text(stringResource(R.string.save)) }
        } },
        if (saved.isBlank()) null else ({ GroupSwitch(stringResource(R.string.vpn_only), vpnOnly, stringResource(R.string.vpn_only_n), lines = 6) {
            vpnOnly = it; core.prefs.vpnOnly = it; core.reconnect() } }),
    ))
}

/** What happens to calls; the call lists themselves are on the Calls tab. */
@Composable
internal fun CallsPage(core: LinkCore, onSection: (Int) -> Unit, onBlocked: () -> Unit, onTool: (Tool) -> Unit) {
    val ctx = LocalContext.current
    val gw by core.control.status.collectAsState()
    val sims by core.sims.all.collectAsState()
    val tick = rememberTick(2_000)
    val ringing = remember(tick) { Telecom.isEnabled(ctx) }
    val own = remember(tick) { Telecom.selfManaged(ctx) }
    val off = remember(tick, sims) { sims.size > 1 && Telecom.turnedOff(ctx).isNotEmpty() }
    var record by remember { mutableStateOf(core.prefs.autoRecord) }
    var transcripts by remember { mutableStateOf(core.prefs.saveTranscripts) }
    val blocked = core.prefs.blocked.size
    Group(null, rows(
        if (sims.isEmpty()) null else ({ GroupRow(Icons.Filled.SimCard, stringResource(R.string.dash_sims),
            if (off) stringResource(R.string.sim_accounts_title) else sims.joinToString(" · ") { it.label }, if (off) Status.warn() else Tint.Green, { onSection(Sections.SIMS) }) }),
        { GroupRow(Icons.AutoMirrored.Filled.PhoneCallback, stringResource(R.string.ring_title), stringResource(if (!ringing) R.string.ring_off else if (own) R.string.ring_own else R.string.ring_phone_app),
            if (ringing) Tint.Green else Status.bad(), { onSection(Sections.RING) }) },
        if (BuildConfig.PLAY) null else ({ GroupRow(Icons.Filled.Voicemail, stringResource(R.string.tool_calls),
            stringResource(if (gw?.vmOn == true) R.string.home_vm_on else if ((gw?.noAnswerSec ?: 0) > 0) R.string.home_vm_off else R.string.vm_ring_on), Tint.Green, { onTool(Tool.CALLS) }) }),
        if (BuildConfig.PLAY) null else ({ GroupRow(Icons.Filled.Translate, stringResource(R.string.set_translate), stringResource(when (core.prefs.translateMode) {
            TranslateMode.OFF -> R.string.off; TranslateMode.CAPTIONS -> R.string.tr_captions; else -> R.string.tr_voice }), Tint.Green, { onSection(Sections.TRANSLATE) }) }),
        { GroupRow(Icons.Filled.Block, stringResource(R.string.blocked_title), listOfNotNull(if (blocked > 0) "%d".format(blocked) else null,
            if (core.prefs.blockHidden) stringResource(R.string.screen_hidden) else null).joinToString(" · ").ifEmpty { stringResource(R.string.no_blocked) }, Tint.Green, onBlocked) },
    ))
    if (!BuildConfig.PLAY) Group(stringResource(R.string.save_calls), rows(
        { GroupSwitch(stringResource(R.string.set_record_all), record, stringResource(R.string.record_all_n), Icons.Filled.Mic, Tint.Green) { record = it; core.prefs.autoRecord = it } },
        { GroupSwitch(stringResource(R.string.tx_save), transcripts, stringResource(R.string.tx_save_sub), Icons.Filled.Subtitles, Tint.Green) { transcripts = it; core.prefs.saveTranscripts = it } },
    ))
}

/** Where calls ring: in Android's Phone app, or on SimBridge's own screen. */
@Composable
internal fun RingPage(core: LinkCore) {
    val ctx = LocalContext.current
    val tick = rememberTick(1_500)
    val accountOn = remember(tick) { Telecom.isEnabled(ctx) }
    var own by remember { mutableStateOf(Telecom.selfManaged(ctx)) }
    var full by remember { mutableStateOf(core.prefs.fullScreenCalls) }
    val ready = own || accountOn
    if (!ready) Notice(Icons.Filled.Warning, stringResource(R.string.ring_off), stringResource(R.string.set_calls_off), stringResource(R.string.set_open_accounts), Status.bad()) { Telecom.openAccounts(ctx) }
    Group(null, rows(
        // Tablets without a Phone app have no other way.
        if (Telecom.noPhoneApp(ctx)) null else ({ Choice(!own, stringResource(R.string.set_calls), stringResource(R.string.ring_phone_n)) { Telecom.setOwnCallScreen(ctx, false); own = false } }),
        { Choice(own, stringResource(R.string.own_calls_title), stringResource(R.string.own_calls_sub)) { if (!own) { Telecom.setOwnCallScreen(ctx, true); own = true } } },
    ))
    if (own) Group(stringResource(R.string.call_alert_title), rows(
        { Choice(full, stringResource(R.string.call_alert_full), stringResource(R.string.call_alert_full_sub)) { full = true; core.prefs.fullScreenCalls = true } },
        { Choice(!full, stringResource(R.string.call_alert_notif), stringResource(R.string.call_alert_notif_sub)) { full = false; core.prefs.fullScreenCalls = false } },
    ))
    else if (ready) Group(null, rows({ GroupRow(null, stringResource(R.string.set_open_accounts), onClick = { Telecom.openAccounts(ctx) }) }))
}

@Composable
internal fun MessagesPage(core: LinkCore, onSection: (Int) -> Unit, onTool: (Tool) -> Unit) {
    val ctx = LocalContext.current
    val prefs = core.prefs
    val tick = rememberTick(1_500)
    val roleOk = remember { smsRoleAvailable(ctx) }
    val isDefault = remember(tick) { isDefaultSmsApp(ctx) }
    val mirrorOk = remember(tick) { SystemSms.permitted(ctx) }
    var mirror by remember { mutableStateOf(prefs.mirrorToSystem) }
    var web by remember { mutableStateOf(prefs.webTexts) }
    var webCode by remember { mutableStateOf(core.web.code) }
    var otp by remember { mutableStateOf(prefs.otpCopy) }
    val role = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    Group(null, rows(
        if (!roleOk) null else ({ GroupRow(Icons.Filled.Sms, stringResource(R.string.set_sms), stringResource(if (isDefault) R.string.set_sms_on else R.string.set_sms_off), Tint.Purple, lines = 5,
            trailing = if (isDefault) null else ({ TextButton({
                role.launch(ctx.getSystemService(android.app.role.RoleManager::class.java).createRequestRoleIntent(android.app.role.RoleManager.ROLE_SMS))
            }) { Text(stringResource(R.string.set_sms_use)) } })) }),
        if (BuildConfig.PLAY || !roleOk || isDefault) null else ({ GroupSwitch(stringResource(R.string.set_mirror), mirror, when {
                !mirror -> stringResource(R.string.set_mirror_off)
                mirrorOk -> stringResource(R.string.set_mirror_on)
                else -> stringResource(R.string.set_mirror_adb) + "adb shell appops set ${ctx.packageName} WRITE_SMS allow"
            }, Icons.AutoMirrored.Filled.Chat, Tint.Purple, lines = 8) { mirror = it; prefs.mirrorToSystem = it } }),
        if (BuildConfig.PLAY) null else ({ GroupSwitch(stringResource(R.string.set_web_title), web, stringResource(R.string.set_web_text), Icons.Filled.Computer, Tint.Purple) { on ->
            web = on; prefs.webTexts = on
            if (on) { webCode = core.web.newCode(); core.web.start() } else core.web.stop()
        } }),
        if (!web || BuildConfig.PLAY) null else ({ GroupChoice(null) {
            val ip = remember { localIp() }
            Text("https://${ip ?: "…"}:${core.web.port}", style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.set_web_code, webCode), style = MaterialTheme.typography.bodyLarge)
            Muted(stringResource(R.string.set_web_warning))
        } }),
        if (BuildConfig.PLAY) null else ({ GroupRow(Icons.AutoMirrored.Filled.Forward, stringResource(R.string.fwd_title), stringResource(R.string.fwd_row_sub), Tint.Purple, { onTool(Tool.FORWARD) }) }),
        { GroupRow(Icons.Filled.FilterAlt, stringResource(R.string.rules_title), if (prefs.spamFilter) stringResource(R.string.rules_spam) + " · " + stringResource(R.string.on) else null, Tint.Purple, { onSection(Sections.RULES) }) },
    ))
    Group(null, rows(
        { GroupSwitch(stringResource(R.string.set_otp_switch), otp, stringResource(R.string.set_otp_text)) { otp = it; prefs.otpCopy = it } },
        { SwipePicker(stringResource(R.string.set_swipe_right), prefs.swipeRight) { prefs.swipeRight = it } },
        { SwipePicker(stringResource(R.string.set_swipe_left), prefs.swipeLeft) { prefs.swipeLeft = it } },
    ))
}

/** What may make a sound, and when. */
@Composable
internal fun NotificationsPage(core: LinkCore, onSection: (Int) -> Unit, onTool: (Tool) -> Unit) {
    val prefs = core.prefs
    var preview by remember { mutableStateOf(prefs.lockPreview) }
    Group(null, rows(
        { GroupRow(Icons.Filled.Nightlight, stringResource(R.string.quiet_title), if (prefs.quietOn) hm(prefs.quietStart) + "–" + hm(prefs.quietEnd) else stringResource(R.string.off), Tint.Purple, { onSection(Sections.QUIET) }) },
        if (BuildConfig.PLAY) null else ({ GroupRow(Icons.Filled.Apps, stringResource(R.string.notif_title), stringResource(R.string.notif_sub), Tint.Purple, { onTool(Tool.APPS) }) }),
        { GroupRow(Icons.Filled.PhoneAndroid, stringResource(R.string.alerts_title), stringResource(if (prefs.gatewayNotifications) R.string.alerts_sub else R.string.off), Tint.Purple, { onSection(Sections.ALERTS) }) },
        // Without the app lock notifications always show the text.
        { GroupSwitch(stringResource(R.string.lock_preview), if (prefs.appLock) preview else true, stringResource(if (prefs.appLock) R.string.lock_preview_n else R.string.lock_preview_needs),
            Icons.Filled.Visibility, Tint.Purple, enabled = prefs.appLock) { preview = it; prefs.lockPreview = it } },
    ))
}

/** The privacy settings that are one switch; the others have their own page. */
@Composable
internal fun PrivacyPage(core: LinkCore, onSection: (Int) -> Unit) {
    val prefs = core.prefs
    var private by remember { mutableStateOf(prefs.privateMode) }
    var share by remember { mutableStateOf(prefs.shareContacts) }
    var log by remember { mutableStateOf(false) }
    Group(null, rows(
        { GroupRow(Icons.Filled.Lock, stringResource(R.string.lock_card), stringResource(if (prefs.appLock) R.string.on else R.string.off), Tint.Amber, { onSection(Sections.LOCK) }) },
        { GroupRow(Icons.Filled.AutoDelete, stringResource(R.string.old_title), stringResource(R.string.old_sub), Tint.Amber, { onSection(Sections.OLD) }) },
        { GroupRow(Icons.Filled.DeleteForever, stringResource(R.string.wipe_title), stringResource(R.string.wipe_sub), Tint.Amber, { onSection(Sections.WIPE) }) },
        if (BuildConfig.PLAY) null else ({ GroupRow(Icons.Filled.History, stringResource(R.string.audit_title), null, Tint.Amber, { core.control.loadAudit(); log = true }) }),
    ))
    Group(null, rows(
        if (BuildConfig.PLAY) null else ({ GroupSwitch(stringResource(R.string.priv_title), private, stringResource(R.string.priv_text), Icons.Filled.CloudOff, Tint.Amber, lines = 8) {
            private = it; core.control.setPrivate(it) } }),
        { GroupSwitch(stringResource(R.string.set_share_contacts), share, null, Icons.Filled.Contacts, Tint.Amber) {
            share = it; prefs.shareContacts = it; if (it) core.control.syncContacts() } },
    ))
    if (log) AuditDialog(core) { log = false }
}

/** This phone's Wi-Fi / LAN IPv4 address, for the browser link. */
private fun localIp(): String? = runCatching {
    java.net.NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.toList() }.firstOrNull { it is java.net.Inet4Address && it.isSiteLocalAddress }?.hostAddress
}.getOrNull()

/** One swipe direction on a conversation and what it does. */
@Composable
private fun SwipePicker(label: String, value: String, set: (String) -> Unit) {
    var current by remember { mutableStateOf(value) }
    var open by remember { mutableStateOf(false) }
    Box {
        GroupRow(null, label, stringResource(ConvAction.label(current)), onClick = { open = true }, opens = false)
        DropdownMenu(open, { open = false }) {
            ConvAction.all.forEach { a -> DropdownMenuItem(text = { Text(stringResource(ConvAction.label(a))) }, onClick = { current = a; set(a); open = false }) }
        }
    }
}
