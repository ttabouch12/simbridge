package io.github.sparkcyf.voicesipagent.app

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PhoneForwarded
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MobileOff
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.FilledTonalButton
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.sparkcyf.voicesipagent.app.ui.Group
import io.github.sparkcyf.voicesipagent.app.ui.GroupLabel
import io.github.sparkcyf.voicesipagent.app.ui.GroupRow
import io.github.sparkcyf.voicesipagent.app.ui.PageScaffold
import io.github.sparkcyf.voicesipagent.app.ui.Status
import io.github.sparkcyf.voicesipagent.app.ui.Tile
import io.github.sparkcyf.voicesipagent.app.ui.TileGrid
import io.github.sparkcyf.voicesipagent.app.ui.Tint
import io.github.sparkcyf.voicesipagent.privileged.ShizukuConnector
import kotlinx.coroutines.delay

/**
 * The SIM phone's home screen, in the main phone app's design: status, quick tiles, pairing and
 * a few rows. Everything for other SIP apps and the raw gateway settings lives under Advanced.
 */
@Composable
fun HomeScreen(rt: GatewayRuntime, setTakeover: (Boolean) -> Unit, openAdvanced: () -> Unit) {
    val ctx = LocalContext.current
    val h by rt.health.collectAsState()
    val cur by rt.settingsFlow.collectAsState()
    val power by rt.companionPower.collectAsState()
    val quiet by rt.quietFlags.collectAsState()
    val battery by rt.battery.collectAsState()
    val log by AppLog.tail.collectAsState()
    var sleep by remember { mutableStateOf(BatteryMode.sleepBetweenCalls(ctx)) }
    var showLog by remember { mutableStateOf(false) }
    var showIphone by remember { mutableStateOf(false) }
    var showShizukuSetup by remember { mutableStateOf(false) }
    val shz = h.shizuku == ShizukuConnector.State.CONNECTED
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(5000); tick++ } }

    PageScaffold(stringResource(R.string.app_name), onBack = null, actions = {
        IconButton({ rt.runSetup(); rt.restartSip() }) { Icon(Icons.Rounded.Refresh, stringResource(R.string.refresh)) }
        IconButton({ openLanguageSettings(ctx) }) { Icon(Icons.Rounded.Language, stringResource(R.string.gw_language)) }
        IconButton(openAdvanced) { Icon(Icons.Rounded.Tune, stringResource(R.string.advanced)) }
    }) {
        HeroCard(h, cur.takeover)
        if (!shz) FilledTonalButton({ showShizukuSetup = true }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.szs_button)) }

        Group(stringResource(R.string.status), listOf(
            { GroupRow(Icons.Rounded.Shield, stringResource(R.string.shizuku_helper),
                if (shz) stringResource(R.string.running) else stringResource(R.string.not_running, h.shizukuDetail.ifBlank { h.shizuku.name }),
                if (shz) Status.ok() else Status.bad(),
                onClick = if (h.shizuku == ShizukuConnector.State.PERMISSION_REQUIRED || h.shizuku == ShizukuConnector.State.PERMISSION_DENIED)
                    ({ rt.shizuku.requestPermission() }) else null) },
            { GroupRow(Icons.Rounded.Smartphone, stringResource(R.string.main_phone),
                if (h.sip.ready) stringResource(R.string.connected) else h.sip.detail.replaceFirstChar { it.uppercase() },
                if (h.sip.ready) Status.ok() else Status.warn()) },
            { GroupRow(Icons.Rounded.GraphicEq, stringResource(R.string.call_audio),
                if (h.audioReady) stringResource(R.string.ready) else stringResource(R.string.not_ready),
                if (h.audioReady) Status.ok() else Status.warn()) },
            { val b = battery
              GroupRow(if (b?.charging == true) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryFull, stringResource(R.string.battery),
                b?.let { "${it.percent}%" + if (it.charging) stringResource(R.string.battery_charging) else stringResource(R.string.battery_unplugged) }
                    ?: stringResource(R.string.unknown), Tint.Green) },
        ))

        GroupLabel(stringResource(R.string.controls))
        TileGrid(listOf(
            { m -> Tile(Icons.AutoMirrored.Rounded.PhoneForwarded, stringResource(R.string.forward_calls),
                when { h.takeoverOffPending -> stringResource(R.string.turning_off); h.takeoverOnPending -> stringResource(R.string.turning_on)
                    cur.takeover -> stringResource(R.string.on); else -> stringResource(R.string.off) },
                cur.takeover, m, busy = h.takeoverOffPending || h.takeoverOnPending) { setTakeover(!cur.takeover) } },
            { m -> Tile(Icons.Rounded.BatterySaver, stringResource(R.string.companion_saver),
                if (power) stringResource(R.string.on) else stringResource(R.string.off), power, m, enabled = shz) { rt.setCompanionPower(!power) } },
            { m -> Tile(Icons.Rounded.Bedtime, stringResource(R.string.sleep_between_calls),
                if (sleep) stringResource(R.string.on) else stringResource(R.string.off), sleep, m) {
                    sleep = !sleep; BatteryMode.setSleepBetweenCalls(ctx, sleep)
                    Toast.makeText(ctx, if (sleep) R.string.sleep_between_calls_on else R.string.sleep_between_calls_off, Toast.LENGTH_LONG).show()
                } },
            { m -> Tile(Icons.AutoMirrored.Rounded.VolumeOff, stringResource(R.string.silent_in_call),
                if (cur.muteEarpiece) stringResource(R.string.on) else stringResource(R.string.off), cur.muteEarpiece, m) { rt.setMuteEarpiece(!cur.muteEarpiece) } },
        ))

        if (power) Group(stringResource(R.string.companion_saver), listOf(
            { QuietSwitch(Icons.Rounded.NotificationsOff, stringResource(R.string.no_sounds), stringResource(R.string.no_sounds_details), quiet, 1, rt::setQuietFlags) },
            { QuietSwitch(Icons.Rounded.Vibration, stringResource(R.string.no_vibration), stringResource(R.string.no_vibration_details), quiet, 2, rt::setQuietFlags) },
            { QuietSwitch(Icons.Rounded.MobileOff, stringResource(R.string.screen_off), stringResource(R.string.screen_off_details), quiet, 4, rt::setQuietFlags) },
            { QuietSwitch(Icons.Rounded.MobileOff, stringResource(R.string.oled_saver), stringResource(R.string.oled_saver_details), quiet, 8, rt::setQuietFlags) },
        ))

        PairingGroup(rt, cur.registrarPassword)

        val isSmsApp = remember(tick) { MmsGateway.isDefaultSmsApp(ctx) }
        Group(stringResource(R.string.more), listOf(
            { GroupRow(Icons.Rounded.Sms, stringResource(R.string.mms_group),
                if (isSmsApp) stringResource(R.string.mms_enabled) else stringResource(R.string.mms_disabled),
                if (isSmsApp) Tint.Green else Tint.Orange, onClick = { openSmsRole(ctx, rt) }) },
            { GroupRow(Icons.Rounded.SystemUpdate, stringResource(R.string.updates_row),
                stringResource(R.string.updates_row_sub, currentVersion(ctx)), Tint.Blue,
                onClick = { rt.control.updateNow(); Toast.makeText(ctx, R.string.update_checking, Toast.LENGTH_SHORT).show() }) },
            { GroupRow(Icons.Rounded.PhoneIphone, stringResource(R.string.iphone_title),
                if (IPhoneLink.config(ctx).ready) stringResource(R.string.iphone_row_on) else stringResource(R.string.iphone_row_off), Tint.Blue,
                onClick = { showIphone = true }) },
            { GroupRow(Icons.Rounded.History, stringResource(R.string.recent_activity), log.lastOrNull(), Tint.Purple, onClick = { showLog = true }) },
            { GroupRow(Icons.Rounded.Tune, stringResource(R.string.advanced_settings), stringResource(R.string.advanced_sub), Tint.Teal, onClick = openAdvanced) },
        ))
    }

    if (showIphone) IPhoneDialog(rt) { showIphone = false }
    if (showShizukuSetup) ShizukuSetupDialog(rt) { showShizukuSetup = false }
    if (showLog) AlertDialog(onDismissRequest = { showLog = false },
        title = { Text(stringResource(R.string.recent_activity)) },
        text = { Column(Modifier.size(width = 320.dp, height = 420.dp).verticalScroll(rememberScrollState())) {
            log.takeLast(80).reversed().forEach { Text(it, style = MaterialTheme.typography.bodySmall) } } },
        confirmButton = { TextButton({ showLog = false }) { Text(stringResource(R.string.done)) } })
}

@Composable
private fun QuietSwitch(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, detail: String, flags: Int, bit: Int, set: (Int) -> Unit) {
    val on = flags and bit != 0
    GroupRow(icon, title, detail, Tint.Orange, onClick = { set(flags xor bit) }, opens = false,
        trailing = { Switch(on, { set(if (it) flags or bit else flags and bit.inv()) }) })
}

/** Pairing a main phone: QR code, and a new key when a phone is lost. */
@Composable
private fun PairingGroup(rt: GatewayRuntime, current: String) {
    val ctx = LocalContext.current
    var showQr by remember { mutableStateOf(false) }
    var qrPassword by remember { mutableStateOf("") }
    var confirmReset by remember { mutableStateOf(false) }
    val fp = remember(current) { runCatching { rt.pairing.fingerprint() }.getOrDefault("") }
    val paired = current.isNotEmpty()
    Group(stringResource(R.string.security), listOf(
        { GroupRow(Icons.Rounded.QrCode2, stringResource(R.string.pair_phone),
            if (paired) stringResource(R.string.encrypted_details, fp.take(8)) else stringResource(R.string.pair_to_start),
            if (paired) Tint.Green else Tint.Orange,
            onClick = { qrPassword = if (current.isEmpty()) rt.resetPairing() else current; showQr = true }) },
        { GroupRow(Icons.Rounded.Lock, stringResource(R.string.new_key), stringResource(R.string.new_key_details), Tint.Red,
            onClick = { confirmReset = true }) },
    ))
    if (showQr) {
        val uri = remember(qrPassword) { rt.pairing.pairingUri(qrPassword) }
        val bmp = remember(uri) { qrBitmap(uri, 720) }
        AlertDialog(
            onDismissRequest = { showQr = false },
            icon = { Icon(Icons.Rounded.QrCode2, null) },
            title = { Text(stringResource(R.string.scan_with_simbridge)) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(bmp.asImageBitmap(), stringResource(R.string.pairing_code), Modifier.size(260.dp).clip(RoundedCornerShape(12.dp)))
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.pairing_steps) + stringResource(R.string.pairing_password), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton({ showQr = false }) { Text(stringResource(R.string.done)) } },
            dismissButton = { TextButton({ copy(ctx, uri); Toast.makeText(ctx, ctx.getString(R.string.pair_link_copied), Toast.LENGTH_SHORT).show() }) {
                Text(stringResource(R.string.copy_link)) } },
        )
    }
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        icon = { Icon(Icons.Rounded.Warning, null) },
        title = { Text(stringResource(R.string.new_key_confirm)) },
        text = { Text(stringResource(R.string.new_key_details)) },
        confirmButton = { TextButton({ qrPassword = rt.resetPairing(); confirmReset = false; showQr = true }) { Text(stringResource(R.string.new_key)) } },
        dismissButton = { TextButton({ confirmReset = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun openSmsRole(ctx: Context, rt: GatewayRuntime) {
    val rm = ctx.getSystemService(android.app.role.RoleManager::class.java)
    val i = rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_SMS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { ctx.startActivity(i) }.onFailure { rt.control.smsApp(true) }
}

private fun currentVersion(ctx: Context) =
    runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
