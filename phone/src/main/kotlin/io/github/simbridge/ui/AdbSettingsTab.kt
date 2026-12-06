package io.github.simbridge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.simbridge.AdblockApi
import io.github.simbridge.R
import kotlinx.coroutines.launch

/** DNS settings (upstreams, blocking mode, privacy, cache, log) and the dashboard password. */
@Composable
internal fun AdbSettingsTab(api: AdblockApi, password: String) {
    var s by remember { mutableStateOf<AdblockApi.Settings?>(null) }
    var presets by remember { mutableStateOf(emptyList<AdblockApi.Preset>()) }
    var custom by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf<String?>(null) }
    var pw1 by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var pwMsg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val savedText = stringResource(R.string.abd_se_saved)
    val pwDone = stringResource(R.string.abd_se_pw_done)
    val pwBad = stringResource(R.string.abd_se_pw_bad)

    LaunchedEffect(api) {
        runCatching {
            presets = api.upstreamPresets()
            val cur = api.settings(); s = cur
            val known = presets.flatMap { it.servers }.toSet()
            custom = cur.upstreams.filter { it !in known }.joinToString(", ")
        }.onFailure { saved = it.message }
    }
    val cur = s ?: run { Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) { CircularProgressIndicator() }; return }
    fun edit(f: (AdblockApi.Settings) -> AdblockApi.Settings) { s = f(cur); saved = null }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "up") {
            Card(stringResource(R.string.abd_se_upstreams), stringResource(R.string.abd_se_upstreams_hint)) {
                presets.forEach { p ->
                    val on = p.servers.all { it in cur.upstreams }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(on, { want ->
                            edit { it.copy(upstreams = if (want) (it.upstreams + p.servers).distinct() else it.upstreams - p.servers.toSet()) }
                        })
                        Column {
                            Text(p.name, style = MaterialTheme.typography.bodyMedium)
                            Text(p.servers.joinToString(", ").replace("operator", stringResource(R.string.abd_se_operator)),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                OutlinedTextField(custom, { custom = it; saved = null }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.abd_se_custom)) }, placeholder = { Text("9.9.9.11, 2620:fe::11") })
            }
        }
        item(key = "mode") {
            Card(stringResource(R.string.abd_se_mode), null) {
                AdblockApi.MODES.forEach { m ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(cur.blockingMode == m, { edit { it.copy(blockingMode = m) } })
                        Column {
                            Text(m, style = MaterialTheme.typography.bodyMedium)
                            Text(stringResource(when (m) { "NXDOMAIN" -> R.string.abd_se_mode_nx; "NODATA" -> R.string.abd_se_mode_nodata
                                "IP_NODATA_AAAA" -> R.string.abd_se_mode_ip; else -> R.string.abd_se_mode_null }),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        item(key = "opts") {
            Card(stringResource(R.string.abd_se_options), null) {
                Toggle(stringResource(R.string.abd_se_cname), cur.cnameDeepInspect) { v -> edit { it.copy(cnameDeepInspect = v) } }
                Toggle(stringResource(R.string.abd_se_bogus), cur.bogusPriv) { v -> edit { it.copy(bogusPriv = v) } }
                Toggle(stringResource(R.string.abd_se_fqdn), cur.domainNeeded) { v -> edit { it.copy(domainNeeded = v) } }
                Toggle(stringResource(R.string.abd_se_log), cur.queryLogging) { v -> edit { it.copy(queryLogging = v) } }
                Num(stringResource(R.string.abd_se_ttl), cur.blockedTtl) { v -> edit { it.copy(blockedTtl = v) } }
                Num(stringResource(R.string.abd_se_cache), cur.cacheSize) { v -> edit { it.copy(cacheSize = v) } }
                Num(stringResource(R.string.abd_se_retention), cur.retentionDays) { v -> edit { it.copy(retentionDays = v) } }
            }
        }
        item(key = "privacy") {
            Card(stringResource(R.string.abd_se_privacy), null) {
                listOf(R.string.abd_se_priv0, R.string.abd_se_priv1, R.string.abd_se_priv2, R.string.abd_se_priv3).forEachIndexed { i, r ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(cur.privacyLevel == i, { edit { it.copy(privacyLevel = i) } })
                        Text(stringResource(r), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        item(key = "save") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton({
                    val extra = custom.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }
                    val known = presets.flatMap { it.servers }.toSet()
                    val next = cur.copy(upstreams = (cur.upstreams.filter { it in known } + extra).distinct())
                    scope.launch { saved = runCatching { api.saveSettings(next); s = api.settings(); savedText }.getOrElse { it.message } }
                }) { Text(stringResource(R.string.abd_save)) }
                saved?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
        item(key = "pw") {
            Card(stringResource(R.string.abd_se_password), stringResource(R.string.abd_se_password_hint, password)) {
                OutlinedTextField(pw1, { pw1 = it; pwMsg = null }, Modifier.fillMaxWidth(), singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), label = { Text(stringResource(R.string.abd_se_pw_new)) })
                OutlinedTextField(pw2, { pw2 = it; pwMsg = null }, Modifier.fillMaxWidth(), singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), label = { Text(stringResource(R.string.abd_se_pw_again)) })
                pwMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                FilledTonalButton({
                    if (pw1.length < 6 || pw1 != pw2) pwMsg = pwBad
                    else scope.launch { pwMsg = runCatching { api.setPassword(pw1); pw1 = ""; pw2 = ""; pwDone }.getOrElse { it.message } }
                }) { Text(stringResource(R.string.abd_se_pw_change)) }
            }
        }
    }
}

@Composable
private fun Card(title: String, hint: String?, content: @Composable () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            content()
        }
    }
}

@Composable
private fun Toggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(value, onChange)
    }
}

@Composable
private fun Num(label: String, value: Int, onChange: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(text, { t -> text = t.filter { it.isDigit() }.take(6); text.toIntOrNull()?.let(onChange) }, Modifier.fillMaxWidth(),
        singleLine = true, label = { Text(label) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
}
