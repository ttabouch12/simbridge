package io.github.sparkcyf.voicesipagent.app

import android.Manifest
import android.app.ActivityManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MobileOff
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.sparkcyf.voicesipagent.app.ui.Fix
import io.github.sparkcyf.voicesipagent.app.ui.Group
import io.github.sparkcyf.voicesipagent.app.ui.GroupRow
import io.github.sparkcyf.voicesipagent.app.ui.Hint
import io.github.sparkcyf.voicesipagent.app.ui.Notice
import io.github.sparkcyf.voicesipagent.app.ui.PageScaffold
import io.github.sparkcyf.voicesipagent.app.ui.StatusCard
import io.github.sparkcyf.voicesipagent.app.ui.SwitchRow
import io.github.sparkcyf.voicesipagent.app.ui.Tint
import io.github.sparkcyf.voicesipagent.privileged.AudioMethod
import io.github.sparkcyf.voicesipagent.privileged.CallAccess
import io.github.sparkcyf.voicesipagent.privileged.HealthKeys
import io.github.sparkcyf.voicesipagent.privileged.ShizukuConnector
import io.github.sparkcyf.voicesipagent.sip.LinkMux
import kotlinx.coroutines.delay

/**
 * The pages of this app. ADVANCED is "App and help" and DIAG is "Check": the names are kept because
 * Android may still hold a page of an older version when the app is updated.
 */
enum class GwPage { HOME, GUIDE, DEMO, POWER, ADVANCED, CALLS, APPS, SERVER, DIAG, LOCK, PHONES, IPHONE, LOG }

/** What only the activity can do: change the phone app of this phone, and the main switch (it may ask for that role). */
class DialerActions(val become: () -> Unit, val restore: () -> Unit, val choose: () -> Unit, val cancel: () -> Unit, val forward: (Boolean) -> Unit)

private val CALLS_AND_TEXTS = listOf(Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE, Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS)

/** Everything the first page and Check know about this phone, read again every 2 seconds. */
class PhoneState(val facts: Facts, val needs: List<Need>, val addresses: List<Pair<Int, String>>, val sims: List<Sims.Sim>, val phones: Int, val smsApp: Boolean)

/** Runs [block] again and again while the app is on the screen, and not behind it: this phone should sleep. */
@Composable
private fun Every(ms: Long, block: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { delay(ms); block() } } }
}

@Composable
fun rememberPhoneState(rt: GatewayRuntime): PhoneState {
    val ctx = rt.app
    val h by rt.health.collectAsState()
    val cur by rt.settingsFlow.collectAsState()
    val battery by rt.battery.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    Every(2000) { tick++ }
    // Right after a start or after switching on, nothing is wrong yet.
    var since by remember { mutableLongStateOf(Process.getStartElapsedRealtime()) }
    var was by remember { mutableStateOf(h.takeover) }
    LaunchedEffect(h.takeover) { if (h.takeover != was) { was = h.takeover; since = SystemClock.elapsedRealtime() } }
    return remember(h, cur, battery, since, tick) {
        val age = SystemClock.elapsedRealtime() - since
        val addresses = localAddresses()
        val sims = Sims.list(ctx)
        val facts = Facts(h, BuildConfig.PLAY, ctx.shizukuVersion() != null, ctx.allowed(CALLS_AND_TEXTS), ctx.allowed(PERMISSIONS),
            if (ctx.allowed(listOf(Manifest.permission.READ_PHONE_STATE))) sims.size else null,
            cur.serverMode, cur.registrarPassword.isNotEmpty(), addresses.isNotEmpty(), cur.keepDefaultDialer,
            ctx.getSystemService(ActivityManager::class.java).isBackgroundRestricted,
            ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName),
            battery?.let { it.percent < 20 && !it.charging } == true, age < 8_000, age < 40_000)
        PhoneState(facts, needs(facts), addresses, sims, rt.sipRegisteredPhones(), MmsGateway.isDefaultSmsApp(ctx))
    }
}

/** One sentence for each thing that is wrong. */
@Composable
private fun needText(n: Need, rt: GatewayRuntime, h: HealthState): String = when (n) {
    Need.RESTRICTED -> stringResource(R.string.need_restricted)
    Need.SHIZUKU_MISSING -> stringResource(R.string.need_shizuku_missing)
    Need.SHIZUKU_OFF -> stringResource(R.string.need_shizuku_off)
    Need.SHIZUKU_ASK -> stringResource(R.string.need_shizuku_ask)
    Need.SHIZUKU_ERROR -> stringResource(R.string.need_shizuku_error)
    Need.PERMISSIONS -> stringResource(R.string.need_permissions)
    Need.MORE_PERMISSIONS -> stringResource(R.string.need_more_permissions)
    Need.NO_SIM -> stringResource(R.string.need_sim)
    Need.DIALER -> stringResource(if (h.dialerRoleAvailable) R.string.need_dialer else R.string.gw_default_dialer_selection_is_unavailable)
    Need.CALLS -> stringResource(R.string.need_calls)
    Need.AUDIO -> stringResource(R.string.need_audio)
    Need.ECHO_TEST -> stringResource(R.string.need_echo_test)
    Need.PAIR -> stringResource(R.string.need_pair)
    Need.NETWORK -> stringResource(R.string.need_network)
    Need.MAIN_AWAY -> stringResource(R.string.need_main_away)
    Need.SERVER -> stringResource(R.string.need_server)
    Need.DIALER_STUCK -> stringResource(R.string.need_dialer_stuck)
    Need.DIALER_WAIT -> stringResource(when { h.dialerChangeRunning -> R.string.gw_changing_the_default_dialer
        h.dialerChangeAcquire -> R.string.gw_waiting_to_become_the_default; else -> R.string.gw_waiting_to_restore_your_previous })
    Need.BACKGROUND -> stringResource(R.string.need_background)
    Need.BATTERY -> stringResource(R.string.need_battery, rt.battery.value?.percent ?: 0)
    Need.OTHER -> h.readinessDetail
}

/** The buttons for each thing that is wrong, the best one first. */
@Composable
private fun rememberFixes(rt: GatewayRuntime, dialer: DialerActions, open: (GwPage) -> Unit, pair: () -> Unit): @Composable (Need) -> List<Fix> {
    val ctx = rt.app
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        // Android stops showing the question after two refusals: only the settings page is left.
        if (!ctx.allowed(CALLS_AND_TEXTS)) ctx.open(ctx.appSettings())
        rt.runSetup()
    }
    return { n ->
        val h by rt.health.collectAsState()
        val guide = Fix(stringResource(R.string.sg_row)) { open(GwPage.GUIDE) }
        val restart = Fix(stringResource(R.string.restart_link)) { restartLink(rt) }
        val choose = Fix(stringResource(R.string.gw_choose_dialer_in_settings), dialer.choose)
        when (n) {
            Need.RESTRICTED -> listOf(Fix(stringResource(R.string.sg_batt_btn)) { ctx.open(ctx.appSettings()) })
            Need.SHIZUKU_MISSING -> listOf(guide)
            Need.SHIZUKU_OFF -> listOf(Fix(stringResource(R.string.szs_start)) { if (!ctx.openShizuku()) open(GwPage.GUIDE) }, guide)
            Need.SHIZUKU_ASK -> listOf(Fix(stringResource(R.string.szs_allow)) { rt.shizuku.requestPermission() }, Fix(stringResource(R.string.szs_open_shizuku)) { ctx.openShizuku() })
            Need.SHIZUKU_ERROR -> listOf(Fix(stringResource(R.string.szs_open_shizuku)) { if (!ctx.openShizuku()) open(GwPage.GUIDE) }, guide)
            Need.PERMISSIONS, Need.MORE_PERMISSIONS -> listOf(Fix(stringResource(R.string.sg_perms_btn)) {
                ask.launch((if (BuildConfig.PLAY) PERMISSIONS else CALLS_AND_TEXTS).toTypedArray()) })
            Need.NO_SIM -> listOf(Fix(stringResource(R.string.sim_settings)) { ctx.openSimSettings() })
            Need.DIALER -> if (h.dialerRoleAvailable) listOf(Fix(stringResource(R.string.gw_become_default_dialer)) { dialer.forward(true) }) else listOf(choose)
            Need.DIALER_STUCK -> if (h.holdsDialer) listOf(Fix(stringResource(R.string.gw_restore_previous_dialer), dialer.restore), choose) else listOf(choose)
            Need.DIALER_WAIT -> if (h.dialerChangeRunning) emptyList() else listOf(Fix(stringResource(R.string.gw_cancel_dialer_change), dialer.cancel))
            Need.CALLS, Need.OTHER, Need.MAIN_AWAY -> listOf(restart)
            Need.AUDIO -> listOf(Fix(stringResource(R.string.audio_method)) { open(GwPage.CALLS) }, restart)
            Need.ECHO_TEST -> listOf(Fix(stringResource(R.string.turn_off)) { rt.setLoopbackTest(false) })
            Need.PAIR -> listOf(Fix(stringResource(R.string.pair_phone), pair))
            Need.NETWORK -> listOf(Fix(stringResource(R.string.szs_open_wifi)) { ctx.open(Intent(Settings.ACTION_WIFI_SETTINGS)) })
            Need.SERVER -> listOf(Fix(stringResource(R.string.gw_page_server)) { open(GwPage.SERVER) })
            Need.BACKGROUND -> listOf(Fix(stringResource(R.string.sg_batt_btn)) { ctx.open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) })
            Need.BATTERY -> emptyList()
        }
    }
}

/** Sets everything up again. A call in progress is not cut: it waits for the end of it. */
private fun restartLink(rt: GatewayRuntime) {
    rt.runSetup(); rt.restartSip(); rt.announceAgain()
    Toast.makeText(rt.app, R.string.restart_link_now, Toast.LENGTH_SHORT).show()
}

private fun Context.appSettings() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))

private fun Context.openSimSettings() {
    listOf("android.settings.MANAGE_ALL_SIM_PROFILES_SETTINGS", Settings.ACTION_NETWORK_OPERATOR_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS)
        .firstOrNull { open(Intent(it)) }
}

/**
 * The first page: one switch, one sentence that says what is true now, and four rows. When something
 * needs the user, the card turns red and has the button that fixes it.
 */
@Composable
fun HomeScreen(rt: GatewayRuntime, dialer: DialerActions, open: (GwPage) -> Unit) {
    val ctx = LocalContext.current
    val cur by rt.settingsFlow.collectAsState()
    val s = rememberPhoneState(rt)
    val h = s.facts.h
    val pair = rememberPairing(rt)
    val fixes = rememberFixes(rt, dialer, open, pair)
    PageScaffold(stringResource(R.string.app_name), onBack = null) {
        val urgent = s.needs.firstOrNull { it.urgent }
        val on = when { h.takeoverOffPending -> false; h.takeoverOnPending -> true; else -> cur.takeover }
        val title = when {
            urgent == Need.DIALER_STUCK || urgent == null && !on -> R.string.forwarding_off
            urgent != null -> R.string.forwarding_broken
            s.facts.starting -> R.string.forwarding_starting
            else -> R.string.forwarding_on
        }
        val text = when {
            urgent != null -> needText(urgent, rt, h)
            h.takeoverOffPending -> stringResource(R.string.turning_off)
            h.takeoverOnPending -> stringResource(R.string.turning_on)
            Need.DIALER_WAIT in s.needs -> needText(Need.DIALER_WAIT, rt, h)
            !on -> stringResource(R.string.calls_stay)
            s.facts.starting -> stringResource(if (h.shizuku == ShizukuConnector.State.CONNECTED && h.privileged != null) R.string.waiting_main else R.string.wait_moment)
            h.session != null -> stringResource(R.string.call_now)
            !cur.serverMode -> stringResource(R.string.forwarding_on_server)
            else -> pluralStringResource(R.plurals.forwarding_on_text, s.phones.coerceAtLeast(1), s.phones.coerceAtLeast(1))
        }
        StatusCard(stringResource(title), text, on, urgent != null, urgent?.let { fixes(it) }.orEmpty(), !h.dialerChangeRunning, dialer.forward)
        Group(rows = listOf(
            { GroupRow(Icons.Rounded.Devices, stringResource(R.string.main_phones), phonesText(s.phones), Tint.Blue, onClick = { open(GwPage.PHONES) }) },
            { GroupRow(Icons.Rounded.Bedtime, stringResource(R.string.gw_power),
                stringResource(if (BatteryMode.sleepBetweenCalls(ctx)) R.string.sleeps_between_calls else R.string.always_awake), Tint.Teal, onClick = { open(GwPage.POWER) }) },
            { GroupRow(if (s.needs.isEmpty()) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline, stringResource(R.string.check),
                if (s.needs.isEmpty()) stringResource(R.string.all_fine) else pluralStringResource(R.plurals.needs_you, s.needs.size, s.needs.size),
                if (urgent != null) Tint.Red else Tint.Green, onClick = { open(GwPage.DIAG) }) },
            { GroupRow(Icons.AutoMirrored.Rounded.HelpOutline, stringResource(R.string.app_and_help),
                stringResource(if (BuildConfig.PLAY) R.string.app_and_help_sub_play else R.string.app_and_help_sub), Tint.Violet, onClick = { open(GwPage.ADVANCED) }) },
        ))
        // While no phone is paired the card has this button.
        if (urgent != Need.PAIR) FilledTonalButton(pair, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Icon(Icons.Rounded.Add, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.pair_phone))
        }
    }
}

@Composable
private fun phonesText(n: Int) = if (n == 0) stringResource(R.string.none_connected) else pluralStringResource(R.plurals.phones_connected, n, n)

/** The phones that may connect, and how to let another one in. */
@Composable
fun PhonesPage(rt: GatewayRuntime, open: (GwPage) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val cur by rt.settingsFlow.collectAsState()
    val s = rememberPhoneState(rt)
    val paired = cur.registrarPassword.isNotEmpty()
    val fp = remember(cur.registrarPassword) { runCatching { rt.pairing.fingerprint() }.getOrDefault("") }
    var confirm by remember { mutableStateOf(false) }
    val pair = rememberPairing(rt)
    PageScaffold(stringResource(R.string.main_phones), onBack) {
        Group(rows = listOfNotNull(
            { GroupRow(Icons.Rounded.Smartphone, phonesText(s.phones), rt.sipAgent?.phoneAddresses.orEmpty().filterNot(LinkMux::isMuxHost).joinToString(", "), Tint.Blue) },
            { GroupRow(Icons.Rounded.QrCode2, stringResource(R.string.pair_phone), if (paired) null else stringResource(R.string.pair_to_start), Tint.Blue, onClick = pair) },
            if (!paired) null else { { GroupRow(Icons.Rounded.LinkOff, stringResource(R.string.disconnect_all), stringResource(R.string.disconnect_all_sub), Tint.Blue, onClick = { confirm = true }) } },
        ))
        if (paired) Hint(stringResource(R.string.encrypted_details, fp.take(8)))
        Group(stringResource(R.string.other_devices), listOfNotNull(
            if (BuildConfig.PLAY) null else { { GroupRow(Icons.Rounded.PhoneIphone, stringResource(R.string.iphone_title),
                if (IPhoneLink.config(ctx).ready) stringResource(R.string.iphone_row_on) else stringResource(R.string.iphone_row_off), Tint.Blue, onClick = { open(GwPage.IPHONE) }) } },
            { GroupRow(Icons.Rounded.Computer, stringResource(R.string.other_sip_app), stringResource(R.string.other_sip_app_sub), Tint.Blue, onClick = { open(GwPage.APPS) }) },
        ))
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        icon = { Icon(Icons.Rounded.Warning, null) },
        title = { Text(stringResource(R.string.disconnect_all_ask)) },
        text = { Text(stringResource(R.string.new_key_details)) },
        confirmButton = { TextButton({ rt.resetPairing(); confirm = false; pair() }) { Text(stringResource(R.string.disconnect)) } },
        dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Shows the code for a main phone; makes the key first when there is none. */
@Composable
private fun rememberPairing(rt: GatewayRuntime): () -> Unit {
    val ctx = LocalContext.current
    val cur by rt.settingsFlow.collectAsState()
    var show by rememberSaveable { mutableStateOf(false) }
    if (show && cur.registrarPassword.isNotEmpty()) {
        val uri = remember(cur.registrarPassword) { rt.pairing.pairingUri(cur.registrarPassword) }
        val bmp = remember(uri) { qrBitmap(uri, 720) }
        AlertDialog(
            onDismissRequest = { show = false },
            title = { Text(stringResource(R.string.scan_with_simbridge)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(bmp.asImageBitmap(), stringResource(R.string.pairing_code), Modifier.size(260.dp).clip(RoundedCornerShape(12.dp)))
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.pairing_steps) + stringResource(R.string.pairing_password), style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = { TextButton({ show = false }) { Text(stringResource(R.string.done)) } },
            dismissButton = { TextButton({ copy(ctx, uri); Toast.makeText(ctx, R.string.pair_link_copied, Toast.LENGTH_SHORT).show() }) {
                Text(stringResource(R.string.copy_link)) } },
        )
    }
    return { if (rt.settings.registrarPassword.isEmpty()) rt.resetPairing(); show = true }
}

/** What this phone may do to save battery, and how quiet it stays. */
@Composable
fun PowerPage(rt: GatewayRuntime, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val h by rt.health.collectAsState()
    val cur by rt.settingsFlow.collectAsState()
    val saver by rt.companionPower.collectAsState()
    val quiet by rt.quietFlags.collectAsState()
    var sleep by remember { mutableStateOf(BatteryMode.sleepBetweenCalls(ctx)) }
    val shizuku = h.shizuku == ShizukuConnector.State.CONNECTED
    PageScaffold(stringResource(R.string.gw_power), onBack) {
        val p = h.privileged
        val canMute = p?.get(HealthKeys.LOCAL_SUPPRESSION) == true && when (cur.audioMethod) {
            AudioMethod.LEGACY -> p[HealthKeys.DIRECT_AUDIO] == true
            AudioMethod.OFFICIAL, AudioMethod.INCALL_MUSIC -> p[HealthKeys.REDIRECT_AUDIO] == true
            else -> true
        }
        Group(rows = listOfNotNull(
            { SwitchRow(Icons.Rounded.Bedtime, stringResource(R.string.sleep_between_calls), stringResource(if (sleep) R.string.sleep_between_calls_on else R.string.sleep_between_calls_off),
                sleep, Tint.Teal) { sleep = it; BatteryMode.setSleepBetweenCalls(ctx, it) } },
            { SwitchRow(Icons.AutoMirrored.Rounded.VolumeOff, stringResource(R.string.silent_in_call), stringResource(when {
                !cur.muteEarpiece -> R.string.gw_keeps_normal_call_output_for
                canMute || p == null -> R.string.gw_mutes_call_output_when_supported
                else -> R.string.gw_unavailable_with_the_current_platform }), cur.muteEarpiece, Tint.Teal) { rt.setMuteEarpiece(it) } },
            if (BuildConfig.PLAY) null else { { SwitchRow(Icons.Rounded.BatterySaver, stringResource(R.string.save_battery),
                stringResource(if (shizuku) R.string.save_battery_sub else R.string.needs_shizuku), saver, Tint.Teal, shizuku) { rt.setCompanionPower(it) } } },
        ))
        if (saver && !BuildConfig.PLAY) Group(stringResource(R.string.while_saving), listOf(
            { QuietSwitch(Icons.Rounded.NotificationsOff, R.string.no_sounds, R.string.no_sounds_details, quiet, 1, rt::setQuietFlags) },
            { QuietSwitch(Icons.Rounded.Vibration, R.string.no_vibration, R.string.no_vibration_details, quiet, 2, rt::setQuietFlags) },
            { QuietSwitch(Icons.Rounded.MobileOff, R.string.screen_off, R.string.screen_off_details, quiet, 4, rt::setQuietFlags) },
            { QuietSwitch(Icons.Rounded.Contrast, R.string.oled_saver, R.string.oled_saver_details, quiet, 8, rt::setQuietFlags) },
        ))
    }
}

@Composable
private fun QuietSwitch(icon: androidx.compose.ui.graphics.vector.ImageVector, title: Int, detail: Int, flags: Int, bit: Int, set: (Int) -> Unit) =
    SwitchRow(icon, stringResource(title), stringResource(detail), flags and bit != 0, Tint.Teal) { set(if (it) flags or bit else flags and bit.inv()) }

/** Everything about how it goes, in one place: what is wrong with its fix, then what is fine. */
@Composable
fun CheckPage(rt: GatewayRuntime, dialer: DialerActions, message: String, open: (GwPage) -> Unit, onBack: () -> Unit) {
    val s = rememberPhoneState(rt)
    val h = s.facts.h
    val battery by rt.battery.collectAsState()
    val pair = rememberPairing(rt)
    val fixes = rememberFixes(rt, dialer, open, pair)
    val sms = rememberSmsRole(rt)
    PageScaffold(stringResource(R.string.check), onBack) {
        s.needs.forEach { n ->
            Notice(when (n) { Need.BATTERY -> Icons.Rounded.BatteryAlert; Need.DIALER_WAIT -> Icons.Rounded.HourglassTop; else -> Icons.Rounded.ErrorOutline },
                needText(n, rt, h), if (n == Need.SHIZUKU_ERROR) h.shizukuDetail else null, n.urgent, Tint.Green, fixes(n))
        }
        if (message.isNotEmpty()) Hint(message)
        if (h.settingsPending) Hint(stringResource(R.string.gw_settings_will_apply_after_current))

        val fine: List<@Composable () -> Unit> = buildList {
            fun ok(title: @Composable () -> String, detail: @Composable () -> String? = { null }) { add { GroupRow(Icons.Rounded.CheckCircle, title(), detail(), Tint.Green) } }
            if (h.shizuku == ShizukuConnector.State.CONNECTED) ok({ "Shizuku" }, { stringResource(R.string.running) })
            if (s.facts.phonePermissions && Need.MORE_PERMISSIONS !in s.needs) ok({ stringResource(R.string.permissions_ok) })
            if (h.takeover && h.callAccessReady) ok({ stringResource(R.string.gw_call_access) },
                { stringResource(if (h.effectiveCallAccess == CallAccess.DIALER) R.string.gw_default_dialer else R.string.gw_alongside_your_dialer) })
            if (h.takeover && h.audioReady) ok({ stringResource(R.string.gw_call_audio_access) })
            if (s.facts.background && !s.facts.restricted) ok({ stringResource(R.string.background_ok) })
            if (h.sip.ready) ok({ stringResource(if (s.facts.serverMode) R.string.main_phones else R.string.gw_page_server) }, { if (s.facts.serverMode) phonesText(s.phones) else h.sip.detail })
            s.addresses.forEach { (label, ip) -> ok({ stringResource(label) }, { ip }) }
            s.sims.forEach { sim -> ok({ "SIM ${sim.slot}" }, { sim.carrier.ifBlank { sim.name } }) }
            battery?.let { b -> if (!s.facts.batteryLow) ok({ stringResource(R.string.battery) }, { "${b.percent} %" + if (b.charging) " \u00b7 " + stringResource(R.string.charging) else "" }) }
            if (s.smsApp) ok({ stringResource(R.string.mms_group) }, { stringResource(R.string.on) })
        }
        // Good news is folded away while something else needs the user.
        var unfold by rememberSaveable { mutableStateOf<Boolean?>(null) }
        val shown = unfold ?: s.needs.isEmpty()
        if (fine.isNotEmpty()) Group(rows = listOf<@Composable () -> Unit>({
            GroupRow(Icons.Rounded.CheckCircle, if (s.needs.isEmpty() && h.takeover && !s.facts.starting) stringResource(R.string.all_fine) else pluralStringResource(R.plurals.things_fine, fine.size, fine.size), null, Tint.Green,
                onClick = { unfold = !shown }, trailing = {
                    Icon(if (shown) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, stringResource(if (shown) R.string.show_less else R.string.show_more), tint = MaterialTheme.colorScheme.onSurfaceVariant) })
        }) + if (shown) fine else emptyList())

        Group(rows = listOfNotNull(
            { GroupRow(Icons.Rounded.Refresh, stringResource(R.string.restart_link), stringResource(R.string.restart_link_sub), Tint.Green, enabled = h.takeover, onClick = { restartLink(rt) }) },
            if (s.smsApp) null else { { GroupRow(Icons.Rounded.Sms, stringResource(R.string.mms_group), stringResource(R.string.mms_disabled), Tint.Green, onClick = sms) } },
            { GroupRow(Icons.Rounded.GraphicEq, stringResource(R.string.nobody_heard), stringResource(R.string.nobody_heard_sub), Tint.Green, onClick = { open(GwPage.CALLS) }) },
        ))
        Group(stringResource(R.string.advanced), listOf(
            { GroupRow(Icons.AutoMirrored.Rounded.ReceiptLong, stringResource(R.string.log_and_details), null, onClick = { open(GwPage.LOG) }) },
        ))
    }
}

/** Asks to be this phone's SMS app: Android gives picture and group messages only to that one. */
@Composable
internal fun rememberSmsRole(rt: GatewayRuntime): () -> Unit {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    return {
        runCatching { ask.launch(rt.app.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_SMS)) }
            .onFailure { rt.control.smsApp(true) }
    }
}

/** The app itself: guide, lock, language, updates, then the technical pages. */
@Composable
fun AppPage(rt: GatewayRuntime, open: (GwPage) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    PageScaffold(stringResource(R.string.app_and_help), onBack) {
        Group(rows = listOf(
            { GroupRow(Icons.Rounded.Checklist, stringResource(R.string.sg_row), stringResource(R.string.sg_row_sub), Tint.Violet, onClick = { open(GwPage.GUIDE) }) },
            { GroupRow(Icons.Rounded.Lock, stringResource(R.string.lock_card), stringResource(if (GatewayLock.on(ctx)) R.string.on else R.string.off), Tint.Violet, onClick = { open(GwPage.LOCK) }) },
            { GroupRow(Icons.Rounded.Language, stringResource(R.string.gw_language), LocalConfiguration.current.locales[0].let { it.getDisplayLanguage(it) }, Tint.Violet, onClick = { openLanguageSettings(ctx) }) },
        ))
        if (!BuildConfig.PLAY) {
            // A main phone can change it too: read it again every few seconds.
            var beta by remember { mutableStateOf(GatewayUpdater.beta(ctx)) }
            Every(5000) { beta = GatewayUpdater.beta(ctx) }
            Group(stringResource(R.string.updates_row), listOf(
                { GroupRow(Icons.Rounded.SystemUpdate, stringResource(R.string.check_updates), stringResource(R.string.version, currentVersion(ctx)), Tint.Violet,
                    onClick = { rt.control.updateNow(); Toast.makeText(ctx, R.string.update_checking, Toast.LENGTH_SHORT).show() }) },
                { SwitchRow(Icons.Rounded.Science, stringResource(R.string.upd_beta), stringResource(R.string.upd_beta_n), beta, Tint.Violet) {
                    beta = it; GatewayUpdater.setBeta(ctx, it); if (it) rt.control.updateNow() } },
            ))
        } else Group(rows = listOf(
            { GroupRow(Icons.Rounded.Policy, stringResource(R.string.privacy_policy), null, Tint.Violet, onClick = { web(ctx, "blob/main/docs/privacy.md") }) },
            // GPL: whoever has the app can get the source of exactly this version.
            { GroupRow(Icons.Rounded.Code, stringResource(R.string.source_licenses), "GPL-2.0-or-later \u00b7 " + stringResource(R.string.version, currentVersion(ctx)), Tint.Violet,
                onClick = { web(ctx, "blob/v${currentVersion(ctx)}/docs/play-edition.md") }) },
        ))
        Group(stringResource(R.string.advanced), listOf(
            { GroupRow(Icons.Rounded.GraphicEq, stringResource(R.string.gw_page_calls), stringResource(R.string.gw_page_calls_sub), onClick = { open(GwPage.CALLS) }) },
            { GroupRow(Icons.Rounded.Dns, stringResource(R.string.gw_page_server), stringResource(R.string.gw_page_server_sub), onClick = { open(GwPage.SERVER) }) },
        ))
    }
}

private fun web(ctx: Context, path: String) = runCatching {
    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${io.github.sparkcyf.voicesipagent.voice.GitHubRelease.REPO}/$path")))
}

internal fun currentVersion(ctx: Context) =
    runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
