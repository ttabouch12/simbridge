package io.github.simbridge.ui

import io.github.simbridge.LinkStatus
import io.github.simbridge.LinkService
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.automirrored.filled.PhoneCallback
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.launch
import android.app.TimePickerDialog
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.unit.dp
import io.github.simbridge.CallQuality
import io.github.simbridge.GatewayStatus
import io.github.simbridge.LinkCore
import io.github.simbridge.LinkState
import io.github.simbridge.NightMode
import io.github.simbridge.R
import io.github.simbridge.Telecom
import io.github.simbridge.WifiLink
import io.github.simbridge.isDefaultSmsApp
import kotlinx.coroutines.delay

private fun linkText(w: WifiLink) = "${w.band} · ↓${w.rx} ↑${w.tx} Mb/s · ${w.rssi} dBm"

/** Wi-Fi of both phones at a glance. What to do about a slow one is among the checks. */
@Composable
fun LinkHealth(core: LinkCore, s: GatewayStatus?) {
    val ctx = LocalContext.current
    val tick = rememberTick(5_000)
    val mine = remember(tick) { WifiLink.local(ctx) }
    val theirs = s?.wifi

    val rows = mutableListOf<@Composable () -> Unit>()
    rows += { GroupRow(Icons.Filled.Wifi, stringResource(R.string.health_this),
            mine?.let { (it.ssid.takeIf { n -> n.isNotBlank() && !n.startsWith("<") } ?: "Wi-Fi") + " · " + linkText(it) } ?: stringResource(R.string.health_no_wifi),
            if (mine?.weak == true) Status.warn() else Status.ok(), opens = false) }
    rows += {
            GroupRow(Icons.Filled.Wifi, stringResource(R.string.health_sim),
                when {
                    s?.hotspot == true -> stringResource(R.string.health_hotspot, s.clients.size) +
                        (s.apBand?.let { b -> " · " + when (b) { 5 -> "5 GHz"; 2 -> "2.4 GHz"; else -> stringResource(R.string.hs_auto) } } ?: "")
                    theirs != null -> theirs.ssid + " · " + linkText(theirs)
                    else -> stringResource(R.string.health_no_wifi)
                }, if (theirs?.weak == true) Status.warn() else Status.ok(), opens = false)
        }
    Group(stringResource(R.string.health_title), rows)
}

/** The last call's audio: how much was missing and the Wi-Fi it ran on. */
@Composable
fun LastCallCard(core: LinkCore) {
    val q = remember { CallQuality.parse(core.prefs.lastCall) } ?: return
    val (label, color) = when (q.verdict) {
        0 -> stringResource(R.string.cq_good) to Status.ok()
        1 -> stringResource(R.string.cq_fair) to Status.warn()
        else -> stringResource(R.string.cq_poor) to Status.bad()
    }
    Group(stringResource(R.string.cq_title), listOf {
        GroupRow(Icons.Filled.GraphicEq, label + " · " + duration((q.seconds / 60).toInt().coerceAtLeast(1)),
            stringResource(R.string.cq_detail, "%.1f".format(q.lossPct), q.late) +
                (q.wifi?.let { " · " + it.band + " ↑${it.tx} Mb/s" } ?: "") +
                (if (q.verdict > 0) "\n" + stringResource(R.string.cq_tip) else ""),
            color, opens = false)
    })
}

internal data class Check(
    val ok: Boolean?, val title: String, val detail: String, val fix: (() -> Unit)? = null, val fixLabel: String? = null,
    /** The detail only says how to fix it, so it is hidden once the check passes. */
    val fixText: Boolean = fixLabel != null,
    /** No calls or texts until the user does something: it turns the SIM phone's card red. */
    val urgent: Boolean = false,
)

/** Everything that can keep calls and texts from arriving, each with what to do about it. Quick enough to run every few seconds. */
internal fun simChecks(ctx: android.content.Context, core: LinkCore, s: GatewayStatus?, link: LinkStatus): List<Check> {
    fun open(i: Intent) = { runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }; Unit }
    val mine = WifiLink.local(ctx)
    val perm = { p: String -> ctx.checkSelfPermission(p) == android.content.pm.PackageManager.PERMISSION_GRANTED }
    val calls = perm(android.Manifest.permission.RECORD_AUDIO) && perm(android.Manifest.permission.POST_NOTIFICATIONS)
    return listOfNotNull(
        Check(link.state == LinkState.CONNECTED, ctx.getString(R.string.chk_link),
            if (link.state == LinkState.CONNECTED) ctx.getString(R.string.set_connected_via, link.network ?: "", link.host ?: "") else link.detail.ifBlank { ctx.getString(R.string.chk_link_fix) }),
        Check(calls, ctx.getString(R.string.chk_perms), ctx.getString(R.string.chk_perms_fix),
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + ctx.packageName))), ctx.getString(R.string.chk_open), urgent = true),
        if (Telecom.selfManaged(ctx) && core.prefs.fullScreenCalls) Check(ctx.getSystemService(android.app.NotificationManager::class.java).canUseFullScreenIntent(),
            ctx.getString(R.string.chk_fsi), ctx.getString(R.string.chk_fsi_fix),
            open(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, android.net.Uri.parse("package:" + ctx.packageName))), ctx.getString(R.string.chk_allow))
        else Telecom.turnedOff(ctx).let { off -> Check(off.isEmpty(), ctx.getString(R.string.chk_account),
            ctx.getString(R.string.acct_turn_on, off.joinToString(", ")), { Telecom.openAccounts(ctx) }, ctx.getString(R.string.chk_open),
            // Without the permission Android doesn't tell which accounts are on: no reason for an alarm.
            urgent = perm(android.Manifest.permission.READ_PHONE_STATE) && !Telecom.isEnabled(ctx)) },
        Check(ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName), ctx.getString(R.string.chk_battery),
            ctx.getString(R.string.chk_battery_fix),
            open(batterySettings(ctx)), ctx.getString(R.string.chk_allow)),
        if (LinkService.micReady || !calls) null else Check(null, ctx.getString(R.string.set_audio), ctx.getString(R.string.set_audio_off)),
        Check(if (mine == null) null else !mine.weak, ctx.getString(R.string.chk_wifi),
            mine?.let { linkText(it) + if (it.weak) "\n" + ctx.getString(R.string.health_weak_sub) else "" } ?: ctx.getString(R.string.health_no_wifi)),
        if (mine?.stuckAx == true) Check(false, ctx.getString(R.string.chk_wifi6), ctx.getString(R.string.chk_wifi6_fix)) else null,
        if (!io.github.simbridge.smsRoleAvailable(ctx)) null else Check(isDefaultSmsApp(ctx).takeIf { it }, ctx.getString(R.string.chk_sms), ctx.getString(R.string.chk_sms_fix), fixText = true),
        if (s == null) Check(false, ctx.getString(R.string.chk_sim_phone), ctx.getString(R.string.dash_waiting)) else null,
        s?.let { st ->
            val low = (st.battery ?: 100) < 20 && !st.charging
            Check(!low, ctx.getString(R.string.chk_sim_battery), "${st.battery ?: "—"} %" + if (low) " · " + ctx.getString(R.string.chk_sim_battery_fix) else "", urgent = low)
        },
        s?.let { st ->
            val best = st.sims.maxOfOrNull { it.level } ?: -1
            Check(best > 0, ctx.getString(R.string.chk_signal),
                if (st.sims.isEmpty()) ctx.getString(R.string.dash_no_sim) else st.sims.joinToString(" · ") { core.sims.label(it.slot) + ": ${it.level}/4 ${it.network}" })
        },
        s?.pingMs?.let { p -> if (p >= 0) Check(true, ctx.getString(R.string.dash_internet_ms, p), "") else Check(false, ctx.getString(R.string.dash_no_internet), ctx.getString(R.string.chk_sim_phone)) },
        s?.takeIf { it.hotspot }?.let { st ->
            Check(if (st.apBand == 2) null else true, ctx.getString(R.string.chk_band),
                if (st.apBand == 2) ctx.getString(R.string.chk_band_fix) else ctx.getString(R.string.chk_band_ok), { core.control.setHotspotBand(5) }, "5 GHz", fixText = false)
        },
        // Android marks a phone's hotspot as metered, but not between all phones: then every app syncs over the SIM's data.
        if (!core.onSimPhonesHotspot) null else ctx.getSystemService(android.net.ConnectivityManager::class.java).isActiveNetworkMetered.let { metered ->
            Check(if (metered) true else null, ctx.getString(R.string.chk_metered), ctx.getString(if (metered) R.string.chk_metered_ok else R.string.chk_metered_fix),
                open(Intent(Settings.ACTION_WIFI_SETTINGS)), ctx.getString(R.string.chk_open))
        },
        // Turned off on purpose, mostly: worth a line, not an alarm.
        s?.let { st -> Check(if (st.dataOn) true else null, ctx.getString(R.string.dash_mobile_data), if (st.dataOn) ctx.getString(R.string.on) else ctx.getString(R.string.chk_data_fix)) },
        // Restarts: Samsung's / Google's 72-hour inactivity restart leaves the SIM phone locked.
        s?.risks?.let { r ->
            if (r.lockedRestartAt > 0) Check(false, ctx.getString(R.string.chk_restart),
                ctx.getString(R.string.chk_restart_fix, java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(r.lockedRestartAt)),
                    r.lockedWaitMin / 60, r.lockedWaitMin % 60),
                { core.control.control("open-security", true) }, ctx.getString(R.string.chk_open_there))
            else Check(true, ctx.getString(R.string.chk_restart), ctx.getString(R.string.chk_restart_ok), fixText = true)
        },
        if (io.github.simbridge.BuildConfig.PLAY) null else s?.risks?.takeIf { it.shizukuVersion.isNotEmpty() }?.let { r ->
            Check(if (r.shizukuAutostart) true else null, ctx.getString(R.string.chk_shizuku),
                if (r.shizukuAutostart) ctx.getString(R.string.chk_shizuku_ok) else ctx.getString(R.string.chk_shizuku_fix),
                open(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/thedjchi/Shizuku/releases"))), ctx.getString(R.string.chk_open))
        },
        s?.risks?.unrestricted?.let { ok ->
            Check(ok, ctx.getString(R.string.chk_sim_sleep), ctx.getString(R.string.chk_sim_sleep_fix),
                { core.control.control("open-never-sleep", true) }, ctx.getString(R.string.chk_open_there))
        },
        s?.risks?.wifiCalling?.takeIf { it }?.let {
            Check(null, ctx.getString(R.string.chk_wfc), ctx.getString(R.string.chk_wfc_fix),
                { core.control.control("open-wifi-calling", true) }, ctx.getString(R.string.chk_open_there))
        },
    )
}

@Composable
private fun CheckRow(c: Check) = GroupRow(
    when (c.ok) { true -> Icons.Filled.CheckCircle; false -> Icons.Filled.Error; null -> Icons.Filled.Warning },
    c.title, c.detail.takeUnless { c.ok == true && c.fixText },
    when (c.ok) { true -> Status.ok(); false -> if (c.urgent) Status.bad() else Status.warn(); null -> Status.warn() },
    opens = false, lines = 8,
    trailing = if (c.ok != true && c.fix != null) ({ TextButton(c.fix) { Text(c.fixLabel ?: "") } }) else null,
)

/** "What's wrong?": what needs a look first, the rest folded away, then the Wi-Fi links and the tests. */
@Composable
fun DiagnosticsPage(core: LinkCore, s: GatewayStatus?, online: Boolean) {
    val ctx = LocalContext.current
    val link by core.status.collectAsState()
    val tick = rememberTick(2_000)
    val checks = remember(tick, s, link) { simChecks(ctx, core, s, link) }
    val fine = checks.filter { it.ok == true }
    val look = checks.filter { it.ok != true }.sortedBy { if (it.ok == null) 2 else if (it.urgent) 0 else 1 }
    val bad = look.count { it.ok == false }
    Row(Modifier.padding(horizontal = 4.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (bad == 0) stringResource(R.string.chk_all_good) else stringResource(R.string.chk_some, bad), style = MaterialTheme.typography.headlineSmall)
    }
    Group(null, look.map<Check, @Composable () -> Unit> { c -> { CheckRow(c) } } + rows({ Fold(stringResource(R.string.chk_fine, fine.size)) { fine.forEach { CheckRow(it) } } }))
    if (!online) Muted(stringResource(R.string.chk_offline))
    if (s != null) Muted(listOf(s.model, "Android ${s.androidVersion}", "Gateway ${s.version}", stringResource(R.string.dash_uptime, uptime(s.uptimeMin)))
        .filter { it.isNotBlank() }.joinToString(" · "))
    LinkHealth(core, s)
    LastCallCard(core)
    Tests(core, s, online)
    androidx.compose.material3.OutlinedButton({ if (online && !io.github.simbridge.BuildConfig.PLAY) core.control.control("restart", true) else core.reconnect() }, Modifier.fillMaxWidth()) {
        Text(stringResource(if (online && !io.github.simbridge.BuildConfig.PLAY) R.string.dash_restart else R.string.reconnect))
    }
}

/** Things to try out: the microphone, a call, the speed between the phones, the audio of a real call. */
@Composable
private fun Tests(core: LinkCore, s: GatewayStatus?, online: Boolean) {
    val ctx = LocalContext.current
    // Microphone test: null = not run, else (works, result line).
    var mic by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var micRunning by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun testMic() {
        if (micRunning || ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        micRunning = true
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val r = io.github.simbridge.MicSources.test()
            mic = if (r == null) false to ctx.getString(R.string.chk_mic_blocked)
                else true to ctx.getString(R.string.chk_mic_ok, io.github.simbridge.MicSources.name(r.first))
            micRunning = false
        }
    }
    Group(stringResource(R.string.chk_tests), listOfNotNull(
        { GroupRow(Icons.Filled.Mic, stringResource(R.string.chk_mic),
            if (micRunning) stringResource(R.string.chk_mic_running) else mic?.second ?: stringResource(R.string.chk_mic_sub),
            if (mic?.first == false) Status.bad() else Tint.Green, ::testMic, opens = false, lines = 6) },
        { GroupRow(Icons.AutoMirrored.Filled.PhoneCallback, stringResource(R.string.testcall_title),
            stringResource(if (asked) R.string.testcall_asked else R.string.testcall_sub), Tint.Green, { asked = core.control.testCall(10) }, enabled = online, opens = false, lines = 4) },
        if (io.github.simbridge.BuildConfig.PLAY) null else ({ GroupChoice(stringResource(R.string.speed_link), stringResource(R.string.speed_link_sub)) { SpeedTest(core, online) } }),
        if (io.github.simbridge.BuildConfig.PLAY) null else ({ GroupChoice(stringResource(R.string.dash_audio_test), stringResource(R.string.dash_audio_test_sub)) { AudioTest(core, s, online) } }),
    ))
}

/** Calls a number through the SIM phone and listens whether the network's audio comes through. */
@Composable
private fun AudioTest(core: LinkCore, s: GatewayStatus?, online: Boolean) {
    val ctx = LocalContext.current
    var number by remember(s?.voicemail) { mutableStateOf(s?.voicemail.orEmpty()) }
    val test by core.control.audioTest.collectAsState()
    Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        OutlinedTextField(number, { v -> number = v.filter { it.isDigit() || it in "+*#" } }, Modifier.weight(1f), singleLine = true,
            label = { Text(stringResource(R.string.dash_test_number)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
        Button({ core.control.runAudioTest(number) }, enabled = online && number.length >= 3 && test != "…") { Text(stringResource(R.string.dash_run_test)) }
    }
    val t = test ?: return
    Spacer(Modifier.height(8.dp))
    if (t == "…") { LinearProgressIndicator(Modifier.fillMaxWidth()); return }
    Text(t, style = MaterialTheme.typography.bodyMedium)
    TextButton({
        fun enc(t: String) = android.net.Uri.encode(t)
        val body = enc("Phone: ${s?.model}\nAndroid: ${s?.androidVersion}\nGateway: ${s?.version}\nResult: $t\n")
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/ttabouch12/simbridge/issues/new?labels=compatibility&title=" +
            enc("Compatibility: ${s?.model}") + "&body=$body"))) }
    }) { Text(stringResource(R.string.dash_share_result)) }
}

/** Night mode on the SIM phone: mobile data off and battery saver on between two times. */
@Composable
fun NightModeCard(core: LinkCore, s: GatewayStatus?, online: Boolean) {
    val ctx = LocalContext.current
    val n = s?.night ?: NightMode()
    fun hm(m: Int) = "%02d:%02d".format(m / 60, m % 60)
    fun pick(m: Int, set: (Int) -> Unit) = TimePickerDialog(ctx, { _, h, mi -> set(h * 60 + mi) }, m / 60, m % 60, true).show()
    Group(null, listOfNotNull(
        { GroupSwitch(stringResource(R.string.night_on), n.on, stringResource(R.string.night_sub), enabled = online) { core.control.setNight(n.copy(on = it)) } },
        if (!n.on) null else ({
            Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton({ pick(n.start) { core.control.setNight(n.copy(start = it)) } }, enabled = online) { Text(stringResource(R.string.quiet_from, hm(n.start))) }
                TextButton({ pick(n.end) { core.control.setNight(n.copy(end = it)) } }, enabled = online) { Text(stringResource(R.string.quiet_to, hm(n.end))) }
            }
        }),
        if (!n.on) null else ({ GroupSwitch(stringResource(R.string.night_data), n.data, enabled = online) { core.control.setNight(n.copy(data = it)) } }),
        if (!n.on) null else ({ GroupSwitch(stringResource(R.string.night_saver), n.saver, enabled = online) { core.control.setNight(n.copy(saver = it)) } }),
    ))
}

/** Monthly data limit: a text from the SIM phone at 80 % and 100 %. */
@Composable
fun DataLimit(core: LinkCore, s: GatewayStatus?, online: Boolean) = GroupChoice(stringResource(R.string.limit_title), stringResource(R.string.limit_sub)) {
            ChipRow(Modifier.padding(top = 8.dp)) {
                listOf(0.0, 5.0, 10.0, 20.0, 50.0).forEach { gb ->
                    FilterChip(s?.dataLimitGb == gb, { core.control.setDataLimit(gb) }, enabled = online,
                        label = { Text(if (gb == 0.0) stringResource(R.string.off) else "${gb.toInt()} GB") })
                }
            }
        }

/** The carrier-friendly proxy: its switch, and while it is on what to type in this phone's Wi-Fi settings. */
@Composable
internal fun proxyRows(core: LinkCore, s: GatewayStatus?, online: Boolean): List<@Composable () -> Unit> {
    val ctx = LocalContext.current
    val gw = remember(s?.hotspot) { WifiLink.gatewayIp(ctx) }
    return listOfNotNull(
        { GroupSwitch(stringResource(R.string.proxy_on), s?.proxy, stringResource(R.string.proxy_sub), enabled = online) { core.control.setProxy(it) } },
        if (s?.proxy != true) null else ({ GroupChoice(null) {
            Text(stringResource(R.string.proxy_how), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.proxy_values, gw ?: "—", s.proxyPort), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(vertical = 6.dp))
            TextButton({ runCatching { ctx.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }) {
                Text(stringResource(R.string.proxy_open))
            }
        } }),
    )
}

/** Main phones connected to the SIM phone right now. */
@Composable
fun PhonesCard(s: GatewayStatus?) {
    val list = s?.phones.orEmpty()
    Group(stringResource(R.string.phones_title), listOf {
        GroupRow(null, stringResource(R.string.phones_count, list.size),
            (list.joinToString(" · ").ifBlank { null }?.let { it + "\n" } ?: "") + stringResource(R.string.phones_sub), lines = 5)
    })
}

