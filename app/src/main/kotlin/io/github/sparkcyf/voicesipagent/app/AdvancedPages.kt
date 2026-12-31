package io.github.sparkcyf.voicesipagent.app

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import io.github.sparkcyf.voicesipagent.app.ui.ChoiceRows
import io.github.sparkcyf.voicesipagent.app.ui.Hint
import io.github.sparkcyf.voicesipagent.app.ui.PageScaffold
import io.github.sparkcyf.voicesipagent.app.ui.Panel
import io.github.sparkcyf.voicesipagent.app.ui.SwitchLine
import io.github.sparkcyf.voicesipagent.gateway.BusyPolicy
import io.github.sparkcyf.voicesipagent.privileged.AudioMethod
import io.github.sparkcyf.voicesipagent.privileged.CallAccess

/** How this app gets at the calls and their sound, and two tests. */
@Composable
fun CallsPage(rt: GatewayRuntime, dialer: DialerActions, message: String, onBack: () -> Unit) {
    val h by rt.health.collectAsState()
    val cur by rt.settingsFlow.collectAsState()
    PageScaffold(stringResource(R.string.gw_page_calls), onBack) {
        if (h.settingsPending) Hint(stringResource(R.string.gw_settings_will_apply_after_current))
        LabelWithInfo(stringResource(R.string.gw_cellular_audio), "audio_method")
        ChoiceRows(listOf(AudioMethod.AUTO, AudioMethod.LEGACY, AudioMethod.INCALL_MUSIC, AudioMethod.OFFICIAL), cur.audioMethod, { tr(when (it) {
            AudioMethod.AUTO -> R.string.gw_automatic; AudioMethod.LEGACY -> R.string.gw_direct_telephony
            AudioMethod.INCALL_MUSIC -> R.string.gw_incall_music; else -> R.string.gw_call_redirection }) },
            { (it != AudioMethod.OFFICIAL && it != AudioMethod.INCALL_MUSIC) || Build.VERSION.SDK_INT >= 33 }) { rt.applySettings(cur.copy(audioMethod = it)) }
        Hint(stringResource(R.string.gw_if_a_call_connects_but))
        if (cur.audioMethod == AudioMethod.INCALL_MUSIC) Hint(stringResource(R.string.gw_incall_music_hint))

        LabelWithInfo(stringResource(R.string.gw_call_access), "call_access")
        Panel {
            Chips(listOf(CallAccess.AUTO, CallAccess.COMPANION, CallAccess.DIALER), cur.callAccess, { tr(when (it) {
                CallAccess.AUTO -> R.string.gw_automatic; CallAccess.COMPANION -> R.string.gw_alongside_dialer; else -> R.string.gw_default_dialer_2 }) }) {
                rt.applySettings(cur.copy(callAccess = it)) }
            if (h.effectiveCallAccess == CallAccess.DIALER) Text(stringResource(R.string.gw_turning_on_requests_the_default), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Toggle(stringResource(R.string.gw_keep_default_dialer_role_when), cur.keepDefaultDialer, stringResource(R.string.gw_applies_the_next_time_takeover), "keep_dialer") { rt.setKeepDefaultDialer(it) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (h.holdsDialer) OutlinedButton(dialer.restore, enabled = !h.dialerChangeRunning) { Text(stringResource(R.string.gw_restore_previous_dialer)) }
                else if (h.dialerRoleAvailable) OutlinedButton(dialer.become, enabled = !h.dialerChangeRunning) { Text(stringResource(R.string.gw_become_default_dialer)) }
                OutlinedButton(dialer.choose, enabled = !h.dialerChangeRunning) { Text(stringResource(R.string.gw_choose_dialer_in_settings)) }
                if (h.dialerChangePending) OutlinedButton(dialer.cancel) { Text(stringResource(R.string.gw_cancel_dialer_change)) }
            }
            if (message.isNotEmpty()) Text(message)
        }
        LabelWithInfo(stringResource(R.string.tests), null)
        Panel {
            Toggle(stringResource(R.string.gw_loopback_test_echo_inbound_calls), h.loopbackTest, stringResource(R.string.gw_echoes_incoming_calls_instead_of), "loopback") { rt.setLoopbackTest(it) }
            Toggle(stringResource(R.string.gw_debug_log), cur.sipDebugLog, stringResource(R.string.gw_info_level_logs_with_masked), "debug_log") { rt.setSipDebugLog(it) }
        }
    }
}

/** The call in progress, the log, and everything the helper reports. In English and from left to right in every language. */
@Composable
fun LogPage(rt: GatewayRuntime, onBack: () -> Unit) {
    val h by rt.health.collectAsState()
    val cur by rt.settingsFlow.collectAsState()
    val log by AppLog.tail.collectAsState()
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr)
    PageScaffold(stringResource(R.string.log_and_details), onBack) {
        LabelWithInfo(stringResource(R.string.gw_call), null)
        Panel { Text(h.calls.summary); Text(h.session ?: stringResource(R.string.gw_no_active_session)) }
        LabelWithInfo(stringResource(R.string.gw_diagnostics), null)
        Panel {
            SelectionContainer { Text(listOf(
                "Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}",
                h.readinessDetail, "Shizuku: ${h.shizuku} ${h.shizukuDetail}", "SIP: ${h.sip.detail}",
                "requestedCallAccess=${cur.callAccess} effective=${h.effectiveCallAccess} audio=${cur.audioMethod}",
                h.privileged?.entries?.joinToString("\n") { "${it.key}=${it.value}" } ?: stringResource(R.string.gw_waiting_for_helper),
                h.privilegedDetail, h.lastSetupLog.trim()).filter { it.isNotBlank() }.joinToString("\n"), Modifier.fillMaxWidth(), style = mono) }
        }
        Hint(stringResource(R.string.gw_audio_access_and_frame_counters))
        LabelWithInfo(stringResource(R.string.gw_log), null)
        Panel { SelectionContainer { Text(log.takeLast(80).reversed().joinToString("\n"), Modifier.fillMaxWidth(), style = mono) } }
    }
}

/** This phone as its own SIP server, or signed in to another one. Saved with the button: a wrong value cuts the link. */
@Composable
fun ServerPage(rt: GatewayRuntime, onBack: () -> Unit) {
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
    var busy by remember(cur) { mutableStateOf(cur.busyPolicy) }
    var lease by remember(cur) { mutableStateOf(cur.registrarLeaseSec.toString()) }
    val transport = SipTransport.of(cur.sipTransport) ?: SipTransport.UDP
    PageScaffold(stringResource(R.string.gw_page_server), onBack) {
        // Core mode: this phone is its own SIP server, or it registers to an external PBX.
        Panel { Fields {
            Toggle(stringResource(R.string.gw_device_in_itself_mode_built), serverMode,
                stringResource(if (serverMode) R.string.gw_this_phone_hosts_the_sip else R.string.gw_off_this_gateway_registers_to), "server_mode") { serverMode = it }
            Field(R.string.gw_local_sip_port_registrar_listens, localPort, KeyboardType.Number, "local_port") { localPort = it }
            if (serverMode) Text(stringResource(R.string.gw_point_your_softphone_at_this, localPort), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Field(R.string.gw_registration_lease_sec, lease, KeyboardType.Number, "lease") { lease = it }
        } }
        // Password, SIP stack, transport and SRTP are set by pairing:
        // TLS 5063 with SRTP for paired phones, plain UDP only with "Allow other SIP apps".
        LabelWithInfo(stringResource(if (serverMode) R.string.gw_external_pbx_optional_in_device else R.string.gw_external_pbx), "pbx")
        Panel { Fields {
            Field(R.string.gw_pbx_host, server) { server = it }
            Field(R.string.gw_pbx_port, port, KeyboardType.Number) { port = it }
            Field(R.string.gw_sip_domain_empty_pbx_host, domain) { domain = it }
            Field(R.string.gw_extension_user, user) { user = it }
            OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.gw_password)) },
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), singleLine = true)
        } }
        LabelWithInfo(stringResource(R.string.dial_rules), null)
        Panel { Fields {
            Field(R.string.gw_cellular_inbound_sip_target_blank, target, info = "inbound_target") { target = it }
            Field(R.string.gw_allowed_dial_out_prefixes_comma, prefixes, info = "prefixes") { prefixes = it }
            LabelWithInfo(stringResource(R.string.gw_second_call_while_busy), "busy", heading = false)
            Chips(BusyPolicy.entries, busy, { tr(when (it) { BusyPolicy.REJECT -> R.string.gw_reject; BusyPolicy.IGNORE -> R.string.gw_leave_to_phone }) }) { busy = it }
        } }
        Button({
            rt.applySettings(cur.copy(
                serverMode = serverMode,
                localSipPort = localPort.toIntOrNull()?.takeIf { it in 1..65535 } ?: cur.localSipPort,
                registrarLeaseSec = lease.toIntOrNull()?.takeIf { it in 30..86400 } ?: cur.registrarLeaseSec,
                server = server, port = port.toIntOrNull() ?: transport.defaultPort, username = user, password = password,
                inboundTarget = target, allowedPrefixes = prefixes, domain = domain, sipTransport = transport.id,
                srtp = (SrtpPolicy.of(cur.srtp) ?: SrtpPolicy.OPTIONAL).id, busyPolicy = busy))
        }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.gw_save_apply)) }
    }
}

@Composable
private fun Fields(content: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

/** Two or three short options side by side; they wrap. */
@Composable
private fun <T> Chips(options: List<T>, selected: T, name: (T) -> String, onSelect: (T) -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> FilterChip(o == selected, { onSelect(o) }, { Text(name(o)) }) }
    }

@Composable
private fun Toggle(label: String, checked: Boolean, detail: String, info: String, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { SwitchLine(label, checked, detail, onChange = onChange) }
        InfoButton(info)
    }
}

@Composable
private fun Field(label: Int, value: String, type: KeyboardType = KeyboardType.Text, info: String? = null, onChange: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(value, onChange, Modifier.weight(1f), label = { Text(stringResource(label)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = type))
        if (info != null) InfoButton(info)
    }
}
