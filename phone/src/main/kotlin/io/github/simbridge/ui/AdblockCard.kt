package io.github.simbridge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import io.github.simbridge.PiHole
import io.github.simbridge.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

/**
 * Pi-hole on the SIM phone: blocks ads for every device on its hotspot (this phone included when
 * it is on the hotspot) with nothing set up on those devices. Switch, battery warning, today's
 * numbers, pause, recently blocked sites and the full dashboard.
 */
@Composable
internal fun AdblockCard(open: (String) -> Unit, ownPihole: () -> Unit) {
    val ctx = LocalContext.current
    val core = remember { LinkApp.core(ctx) }
    val st by core.control.adblock.collectAsState()
    var warn by remember { mutableStateOf(false) }
    var base by remember { mutableStateOf<String?>(null) }
    var recent by remember { mutableStateOf(emptyList<String>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(tick) {
        while (true) { core.control.loadAdblock(); delay(15_000) }
    }
    val on = st?.optBoolean("on") == true
    val password = st?.optString("password").orEmpty()
    val urls = st?.optJSONArray("urls")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()

    // The dashboard address this phone can reach (hotspot or home Wi-Fi), and recent blocks from it.
    LaunchedEffect(urls, password) {
        if (!on || urls.isEmpty()) { base = null; return@LaunchedEffect }
        withContext(Dispatchers.IO) {
            base = urls.firstOrNull { u -> runCatching {
                val x = URL(u); Socket().use { it.connect(InetSocketAddress(x.host, x.port), 1500) }; true }.getOrDefault(false) }
            base?.let { b -> runCatching { recent = PiHole(b.removeSuffix("/admin/"), password).recentBlocked(); error = null }.onFailure { error = it.message } }
        }
    }
    fun act(block: (PiHole) -> Unit) {
        val b = base ?: return
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { block(PiHole(b.removeSuffix("/admin/"), password)) }.onFailure { error = it.message } }
            tick++
        }
    }

    val state = st?.optString("state").orEmpty()
    val subtitle = when {
        st == null -> stringResource(R.string.ph_checking)
        !on -> stringResource(R.string.ab_off)
        state == "active" -> stringResource(R.string.ab_active)
        state == "waiting_hotspot" -> stringResource(R.string.ab_waiting)
        state == "error" -> stringResource(R.string.ab_error, st?.optString("message").orEmpty())
        else -> stringResource(R.string.ab_starting)
    }
    Card(Icons.Filled.Shield, stringResource(R.string.ab_title), subtitle, ok = on && state == "active") {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.ab_switch), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(on, { want -> if (want) warn = true else { core.control.setAdblock(false); tick++ } }, enabled = st != null)
        }
        if (!on) Text(stringResource(R.string.ab_explain), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val sum = st?.optJSONObject("summary")?.optJSONObject("queries")
        if (on && sum != null) {
            Text(stringResource(R.string.ph_today, sum.optLong("blocked"), sum.optLong("total"), sum.optDouble("percent_blocked", 0.0)),
                style = MaterialTheme.typography.bodyMedium)
            val blocking = st?.optJSONObject("blocking")?.optString("blocking") != "disabled"
            Text(stringResource(if (blocking) R.string.ph_on else R.string.ph_paused), style = MaterialTheme.typography.bodyMedium,
                color = if (blocking) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (blocking) FilledTonalButton({ act { it.setBlocking(false, 300) } }, enabled = base != null) { Text(stringResource(R.string.ph_pause)) }
                else FilledTonalButton({ act { it.setBlocking(true) } }, enabled = base != null) { Text(stringResource(R.string.ph_resume)) }
                FilledTonalButton({ base?.let { open(it + "?sid=" + st?.optString("sid").orEmpty()) } }, enabled = base != null) {
                    Text(stringResource(R.string.ab_open))
                }
            }
            if (recent.isNotEmpty()) {
                Text(stringResource(R.string.ph_recent), style = MaterialTheme.typography.labelLarge)
                recent.forEach { d ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(d, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton({ act { it.allow(d) } }) { Text(stringResource(R.string.ph_allow)) }
                    }
                }
            }
            if (password.isNotEmpty()) Text(stringResource(R.string.ab_password, password), style = MaterialTheme.typography.bodySmall)
            (base ?: urls.firstOrNull())?.let { Text(stringResource(R.string.ab_address, it), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text(stringResource(R.string.ab_battery_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        error?.takeIf { on }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        TextButton(ownPihole) { Text(stringResource(R.string.ab_own_pihole)) }
    }

    if (warn) AlertDialog(
        onDismissRequest = { warn = false },
        title = { Text(stringResource(R.string.ab_battery_title)) },
        text = { Text(stringResource(R.string.ab_battery_body)) },
        confirmButton = { TextButton({ warn = false; core.control.setAdblock(true); tick++ }) { Text(stringResource(R.string.ab_turn_on)) } },
        dismissButton = { TextButton({ warn = false }) { Text(stringResource(R.string.cancel)) } },
    )
}
