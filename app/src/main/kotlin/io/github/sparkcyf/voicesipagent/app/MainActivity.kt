package io.github.sparkcyf.voicesipagent.app

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import android.os.Build
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.ui.res.stringResource
import io.github.sparkcyf.voicesipagent.app.ui.PageScaffold
import io.github.sparkcyf.voicesipagent.app.ui.Panel
import io.github.sparkcyf.voicesipagent.app.ui.Status
import io.github.sparkcyf.voicesipagent.app.ui.SwitchLine
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sparkcyf.voicesipagent.gateway.BusyPolicy
import io.github.sparkcyf.voicesipagent.privileged.HealthKeys
import io.github.sparkcyf.voicesipagent.privileged.AudioMethod
import io.github.sparkcyf.voicesipagent.privileged.CallAccess
import io.github.sparkcyf.voicesipagent.privileged.ShizukuConnector

class MainActivity : DialerRoleActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()   // status bar icons follow light and dark
        super.onCreate(savedInstanceState)
        val runtime = GatewayRuntime.get(this)
        GatewayService.start(this)
        setContent {
            GatewayTheme {
                val message by roleMessage.collectAsState()
                var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(if (SetupGuide.wanted(runtime)) GwPage.GUIDE else GwPage.HOME) }
                val back = { page = if (page == GwPage.POWER || page == GwPage.ADVANCED || page == GwPage.GUIDE) GwPage.HOME else GwPage.ADVANCED }
                androidx.activity.compose.BackHandler(enabled = page != GwPage.HOME) { back() }
                androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                    if (GatewayLock.locked) GatewayLockScreen(this@MainActivity, runtime)
                    else androidx.compose.animation.Crossfade(page, label = "page") { p ->
                        when (p) {
                            GwPage.HOME -> HomeScreen(runtime, ::setTakeoverFromUi) { page = it }
                            GwPage.GUIDE -> SetupGuidePage(runtime) { SetupGuide.close(runtime.app); page = GwPage.HOME }
                            GwPage.POWER -> PowerPage(runtime, back)
                            GwPage.ADVANCED -> AdvancedPage({ page = it }, back)
                            GwPage.LOCK -> LockPage(this@MainActivity, back)
                            else -> AdvancedDetail(p, runtime, back, ::requestDialer, ::switchDialer,
                                ::chooseDialerInSettings, ::cancelDialerChange, ::setTakeoverFromUi, message)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdvancedDetail(page: GwPage, rt: GatewayRuntime, onBack: () -> Unit, requestDialer: () -> Unit, switchDialer: () -> Unit,
    chooseDialer: () -> Unit, cancelDialer: () -> Unit, setTakeover: (Boolean) -> Unit, roleMessage: String) {
    val h by rt.health.collectAsState()
    val log by AppLog.tail.collectAsState()
    val cur by rt.settingsFlow.collectAsState()
    val locale = LocalConfiguration.current.locales[0]
    currentUiLang = if (locale.language == "zh" && locale.script != "Hant" &&
        locale.country !in setOf("TW", "HK", "MO")) UiLang.ZH else UiLang.EN
    PageScaffold(stringResource(when (page) {
        GwPage.CALLS -> R.string.gw_page_calls; GwPage.APPS -> R.string.other_sip_app
        GwPage.SERVER -> R.string.gw_page_server; else -> R.string.gw_page_diag
    }), onBack) {
        if (page == GwPage.APPS) {
            val addresses = remember { localAddresses() }
            NetworkCard(addresses, cur.localSipPort)
            SipAppsCard(rt, cur.registrarPassword)
        }
        if (page == GwPage.SERVER) SettingsSection(rt)
        if (page == GwPage.CALLS) {
        Section(tr(R.string.gw_takeover), info = "takeover") {
            Toggle(tr(R.string.gw_take_over_calls), cur.takeover, setTakeover) {
                when {
                    h.takeoverOffPending -> tr(R.string.gw_turning_off_after_the_current)
                    h.takeoverOnPending -> tr(R.string.gw_turning_on_after_current_calls)
                    h.dialerChangeRunning -> tr(R.string.gw_changing_the_default_dialer)
                    h.dialerChangePending -> if (h.dialerChangeAcquire) tr(R.string.gw_waiting_to_become_the_default) else tr(R.string.gw_waiting_to_restore_your_previous)
                    cur.takeover -> if (h.cellularReady) tr(R.string.gw_calls_are_bridged_to_the) else h.readinessDetail
                    h.holdsDialer && cur.keepDefaultDialer -> tr(R.string.gw_gateway_off_keeping_the_default)
                    h.holdsDialer -> tr(R.string.gw_gateway_off_dialer_restoration_needs)
                    else -> tr(R.string.gw_gateway_off_calls_stay_with)
                }
            }
            if (h.effectiveCallAccess == CallAccess.DIALER) {
                Text(tr(R.string.gw_turning_on_requests_the_default),
                    style = MaterialTheme.typography.bodySmall)
            }
            if (h.settingsPending) Text(tr(R.string.gw_settings_will_apply_after_current))
        }
            Section(tr(R.string.gw_platform_integration)) {
                Choice(tr(R.string.gw_call_access), listOf(CallAccess.AUTO, CallAccess.COMPANION, CallAccess.DIALER), cur.callAccess,
                    { when (it) { CallAccess.AUTO -> tr(R.string.gw_automatic); CallAccess.COMPANION -> tr(R.string.gw_alongside_dialer); else -> tr(R.string.gw_default_dialer_2) } },
                    info = "call_access") {
                    rt.applySettings(cur.copy(callAccess = it))
                }
                Toggle(tr(R.string.gw_keep_default_dialer_role_when), cur.keepDefaultDialer,
                    { rt.setKeepDefaultDialer(it) }, info = "keep_dialer") {
                    tr(R.string.gw_applies_the_next_time_takeover)
                }
                if (h.holdsDialer) {
                    OutlinedButton(onClick = switchDialer, enabled = !h.dialerChangeRunning) { Text(tr(R.string.gw_restore_previous_dialer)) }
                } else if (h.dialerRoleAvailable) {
                    OutlinedButton(onClick = requestDialer, enabled = !h.dialerChangeRunning) { Text(tr(R.string.gw_become_default_dialer)) }
                }
                OutlinedButton(onClick = chooseDialer, enabled = !h.dialerChangeRunning) { Text(tr(R.string.gw_choose_dialer_in_settings)) }
                Choice(tr(R.string.gw_cellular_audio), listOf(AudioMethod.AUTO, AudioMethod.LEGACY, AudioMethod.INCALL_MUSIC, AudioMethod.OFFICIAL), cur.audioMethod,
                    { when (it) { AudioMethod.AUTO -> tr(R.string.gw_automatic); AudioMethod.LEGACY -> tr(R.string.gw_direct_telephony); AudioMethod.INCALL_MUSIC -> tr(R.string.gw_incall_music); else -> tr(R.string.gw_call_redirection) } },
                    enabled = { (it != AudioMethod.OFFICIAL && it != AudioMethod.INCALL_MUSIC) || Build.VERSION.SDK_INT >= 33 }, info = "audio_method") {
                    rt.applySettings(cur.copy(audioMethod = it))
                }
                Text(tr(R.string.gw_if_a_call_connects_but),
                    style = MaterialTheme.typography.bodySmall)
                if (cur.audioMethod == AudioMethod.INCALL_MUSIC) Text(tr(R.string.gw_incall_music_hint),
                    style = MaterialTheme.typography.bodySmall)
                Toggle(tr(R.string.gw_mute_local_call_output), cur.muteEarpiece, { rt.setMuteEarpiece(it) }, info = "mute_earpiece") {
                    val backendAvailable = when (cur.audioMethod) {
                        AudioMethod.LEGACY -> h.privileged?.get(HealthKeys.DIRECT_AUDIO) == true
                        AudioMethod.OFFICIAL, AudioMethod.INCALL_MUSIC -> h.privileged?.get(HealthKeys.REDIRECT_AUDIO) == true
                        else -> true
                    }
                    if (!cur.muteEarpiece)
                        tr(R.string.gw_keeps_normal_call_output_for)
                    else if (h.privileged?.get(HealthKeys.LOCAL_SUPPRESSION) == true && backendAvailable)
                        tr(R.string.gw_mutes_call_output_when_supported)
                    else tr(R.string.gw_unavailable_with_the_current_platform)
                }
                Toggle(tr(R.string.gw_loopback_test_echo_inbound_calls), h.loopbackTest, { rt.setLoopbackTest(it) }, info = "loopback") { tr(R.string.gw_echoes_incoming_calls_instead_of) }
                Toggle(tr(R.string.gw_debug_log), cur.sipDebugLog, { rt.setSipDebugLog(it) }, info = "debug_log") { tr(R.string.gw_info_level_logs_with_masked) }
            }
        }
        if (page == GwPage.DIAG) {
        Section(tr(R.string.gw_health)) {
            val p = h.privileged
            Check("Shizuku", h.shizuku == ShizukuConnector.State.CONNECTED, if (h.shizuku == ShizukuConnector.State.CONNECTED) "" else stringResource(R.string.shizuku_not_running) + " " + h.shizukuDetail)
            Check(tr(R.string.gw_call_access), h.callAccessReady,
                if (h.effectiveCallAccess == CallAccess.DIALER) tr(R.string.gw_default_dialer) else tr(R.string.gw_alongside_your_dialer))
            Check(tr(R.string.gw_call_audio_access), h.audioReady)
            Check(tr(R.string.gw_doze_allowlisted), p?.get(HealthKeys.DOZE_ALLOWLISTED) == true)
            Check(tr(R.string.gw_sip_registration), h.sip.ready, h.sip.detail)
            Text(h.readinessDetail, style = MaterialTheme.typography.bodySmall)
            if (h.effectiveCallAccess == CallAccess.DIALER && !h.holdsDialer) {
                Text(tr(R.string.gw_default_dialer_mode_bridges_calls))
                if (cur.takeover && !h.dialerChangePending) {
                    Button(onClick = { setTakeover(true) }, enabled = h.dialerRoleAvailable && !h.dialerChangeRunning) { Text(tr(R.string.gw_enable_takeover)) }
                }
                if (!h.dialerRoleAvailable) Text(tr(R.string.gw_default_dialer_selection_is_unavailable))
            }
            if (roleMessage.isNotEmpty()) Text(roleMessage)
            if (h.dialerChangeFailed || (h.holdsDialer && !cur.takeover && !cur.keepDefaultDialer)) {
                if (h.holdsDialer) OutlinedButton(onClick = switchDialer, enabled = !h.dialerChangeRunning) { Text(tr(R.string.gw_restore_previous_dialer)) }
                OutlinedButton(onClick = chooseDialer, enabled = !h.dialerChangeRunning) { Text(tr(R.string.gw_choose_dialer_in_settings)) }
            }
            if (h.dialerChangePending) OutlinedButton(onClick = cancelDialer) { Text(tr(R.string.gw_cancel_dialer_change)) }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (h.shizuku == ShizukuConnector.State.PERMISSION_REQUIRED || h.shizuku == ShizukuConnector.State.PERMISSION_DENIED) {
                    Button(onClick = { rt.shizuku.requestPermission() }) { Text(tr(R.string.gw_grant_shizuku)) }
                }
                OutlinedButton(onClick = { rt.runSetup() }) { Text(tr(R.string.gw_re_run_setup)) }
                OutlinedButton(onClick = { rt.restartSip() }) { Text(tr(R.string.gw_re_register)) }
            }
        }
        Section(tr(R.string.gw_call)) {
            Text(h.calls.summary)
            Text(h.session ?: tr(R.string.gw_no_active_session))
        }
            Section(tr(R.string.gw_log)) {
                Text(log.takeLast(60).reversed().joinToString("\n"), fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp, lineHeight = 14.sp)
            }
            Section(tr(R.string.gw_diagnostics)) {
                Text("Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}")
                Text("requestedCallAccess=${cur.callAccess} effective=${h.effectiveCallAccess} audio=${cur.audioMethod}")
                Text(h.privileged?.entries?.joinToString("\n") { "${it.key}=${it.value}" } ?: tr(R.string.gw_waiting_for_helper))
                Text(h.privilegedDetail)
                Text(h.lastSetupLog)
                Text(tr(R.string.gw_audio_access_and_frame_counters))
            }
        }
    }
}

@Composable
private fun SettingsSection(rt: GatewayRuntime) {
    // Re-seed the form whenever settings change elsewhere (e.g. adb provisioning).
    val cur by rt.settingsFlow.collectAsState()
    var serverMode by remember(cur) { mutableStateOf(cur.serverMode) }
    var localPort by remember(cur) { mutableStateOf(cur.localSipPort.toString()) }
    var server by remember(cur) { mutableStateOf(cur.server) }
    var port by remember(cur) { mutableStateOf(cur.port.toString()) }
    var user by remember(cur) { mutableStateOf(cur.username) }
    var password by remember(cur) { mutableStateOf(cur.password) }
    var target by remember(cur) { mutableStateOf(cur.inboundTarget) }
    var prefixes by remember(cur) { mutableStateOf(cur.allowedPrefixes) }
    var domain by remember(cur) { mutableStateOf(cur.domain) }
    var stack by remember(cur) { mutableStateOf(cur.sipStack) }
    var transport by remember(cur) { mutableStateOf(SipTransport.of(cur.sipTransport) ?: SipTransport.UDP) }
    var srtp by remember(cur) { mutableStateOf(SrtpPolicy.of(cur.srtp) ?: SrtpPolicy.OPTIONAL) }
    var busy by remember(cur) { mutableStateOf(cur.busyPolicy) }
    var lease by remember(cur) { mutableStateOf(cur.registrarLeaseSec.toString()) }
    var regPassword by remember(cur) { mutableStateOf(cur.registrarPassword) }
    val builtin = stack == SipStack.BUILTIN
    Section(tr(R.string.gw_settings)) {
        // Core mode: this phone is its own SIP server, or it registers to an external PBX.
        Toggle(tr(R.string.gw_device_in_itself_mode_built), serverMode, { serverMode = it }, info = "server_mode") {
            if (serverMode) tr(R.string.gw_this_phone_hosts_the_sip)
            else tr(R.string.gw_off_this_gateway_registers_to)
        }
        Field(tr(R.string.gw_local_sip_port_registrar_listens), localPort, KeyboardType.Number, info = "local_port") { localPort = it }
        if (serverMode) Text(tr(R.string.gw_point_your_softphone_at_this, localPort),
            style = MaterialTheme.typography.bodySmall)
        Field(tr(R.string.gw_registration_lease_sec), lease, KeyboardType.Number, info = "lease") { lease = it }
        // Password, SIP stack, transport and SRTP are set by pairing (Security card) in 2.0:
        // TLS 5063 with SRTP for paired phones, plain UDP only with "Allow other SIP apps".
        LabelWithInfo(if (serverMode) tr(R.string.gw_external_pbx_optional_in_device) else tr(R.string.gw_external_pbx),
            "pbx", style = MaterialTheme.typography.bodySmall)
        Field(tr(R.string.gw_pbx_host), server) { server = it }
        Field(tr(R.string.gw_pbx_port), port, KeyboardType.Number) { port = it }
        Field(tr(R.string.gw_sip_domain_empty_pbx_host), domain) { domain = it }
        Field(tr(R.string.gw_extension_user), user) { user = it }
        OutlinedTextField(
            value = password, onValueChange = { password = it }, label = { Text(tr(R.string.gw_password)) },
            visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Field(tr(R.string.gw_cellular_inbound_sip_target_blank), target, info = "inbound_target") { target = it }
        Field(tr(R.string.gw_allowed_dial_out_prefixes_comma), prefixes, info = "prefixes") { prefixes = it }
        Choice(tr(R.string.gw_second_call_while_busy), BusyPolicy.entries, busy,
            { when (it) { BusyPolicy.REJECT -> tr(R.string.gw_reject); BusyPolicy.IGNORE -> tr(R.string.gw_leave_to_phone) } }, info = "busy") {
            busy = it
        }
        Button(onClick = {
            rt.applySettings(
                cur.copy(
                    serverMode = serverMode,
                    localSipPort = localPort.toIntOrNull()?.takeIf { it in 1..65535 } ?: cur.localSipPort,
                    registrarLeaseSec = lease.toIntOrNull()?.takeIf { it in 30..86400 } ?: cur.registrarLeaseSec,
                    registrarPassword = regPassword,
                    server = server, port = port.toIntOrNull() ?: transport.defaultPort, username = user, password = password,
                    inboundTarget = target, allowedPrefixes = prefixes, domain = domain,
                    sipStack = stack, sipTransport = transport.id, srtp = srtp.id, busyPolicy = busy,
                ),
            )
        }) { Text(tr(R.string.gw_save_apply)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Choice(
    label: String,
    options: List<T>,
    selected: T,
    name: (T) -> String,
    enabled: (T) -> Boolean = { true },
    info: String? = null,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LabelWithInfo(label, info, style = MaterialTheme.typography.bodySmall)
        // Chips wrap; a row of equal segments broke words in most languages.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { opt -> androidx.compose.material3.FilterChip(opt == selected, { onSelect(opt) }, { Text(name(opt)) }, enabled = enabled(opt)) }
        }
    }
}

@Composable
private fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit, info: String? = null, detail: () -> String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) { SwitchLine(label, checked, detail(), onChange = onChange) }
        if (info != null) InfoButton(info)
    }
}

@Composable
private fun Field(label: String, value: String, type: KeyboardType = KeyboardType.Text, info: String? = null, onChange: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = type), modifier = Modifier.weight(1f),
        )
        if (info != null) InfoButton(info)
    }
}

@Composable
private fun Section(title: String, info: String? = null, content: @Composable () -> Unit) = Panel {
    LabelWithInfo(title, info, style = MaterialTheme.typography.titleMedium)
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
private fun Check(label: String, ok: Boolean, detail: String = "") {
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Icon(if (ok) androidx.compose.material.icons.Icons.Rounded.CheckCircle else androidx.compose.material.icons.Icons.Rounded.ErrorOutline,
            null, tint = if (ok) Status.ok() else Status.bad())
        Spacer(Modifier.width(12.dp))
        Column {
            Text(label)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
