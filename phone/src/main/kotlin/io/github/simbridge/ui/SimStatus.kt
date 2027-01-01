package io.github.simbridge.ui

import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PhonelinkOff
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.simbridge.GatewayStatus
import io.github.simbridge.BuildConfig
import io.github.simbridge.Demo
import io.github.simbridge.LinkCore
import io.github.simbridge.LinkState
import io.github.simbridge.LinkStatus
import io.github.simbridge.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Asks the SIM phone how it is, every 30 s while the app is in front. Once for the whole app. */
@Composable
fun KeepFresh(core: LinkCore) {
    val link by core.status.collectAsState()
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, link.state) {
        if (link.state == LinkState.CONNECTED) owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { while (true) { core.control.refresh(); delay(30_000) } }
    }
}

/** Pull down: a new status, or a new look for the SIM phone. */
suspend fun refreshNow(core: LinkCore) {
    val before = core.control.status.value?.at
    if (!core.control.refresh()) core.reconnect()
    withTimeoutOrNull(4_000) { core.control.status.first { it?.at != before } }
}

/** The link needs the user, or has been gone too long to be a normal change of networks. */
@Composable
fun rememberLost(core: LinkCore, link: LinkStatus): Boolean {
    val tick = rememberTick(2_000)
    return remember(tick, link) {
        link.state == LinkState.NEEDS_PASSWORD || link.state != LinkState.CONNECTED && core.offlineSince.let { it > 0 && System.currentTimeMillis() - it > 15_000 }
    }
}

/** Four signal bars, [max] dp high; [level] 0..4 (-1 unknown). They grow to the right in every language, as in the status bar. */
@Composable
fun Bars(level: Int, max: Int = 21) = CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for (i in 1..4) {
            Box(Modifier.width((max / 4).dp).height((max * (i + 1) / 5).dp)
                .background(if (level >= i) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(1.dp)))
        }
    }
}

/** At the top of Messages, Calls and Settings: the SIM phone's signal and battery, or that it is away. Opens its page. */
@Composable
fun StatusChip(core: LinkCore, onClick: () -> Unit) {
    val link by core.status.collectAsState()
    val s by core.control.status.collectAsState()
    if (core.prefs.paired == null) return
    val online = link.state == LinkState.CONNECTED
    val lost = !online && rememberLost(core, link)
    val level = s?.sims?.maxOfOrNull { it.level } ?: -1
    val battery = s?.battery
    val low = battery != null && battery < 20 && s?.charging != true
    val say = stringResource(R.string.tab_sim_phone) + ": " + listOfNotNull(
        stringResource(if (online) R.string.dash_connected else if (lost) R.string.dash_offline else R.string.looking),
        if (online && level >= 0) stringResource(R.string.chk_signal) + " $level/4" else null,
        if (online && battery != null) stringResource(R.string.tool_battery) + " $battery %" else null).joinToString(", ")
    Row(Modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(onClick = onClick)
        .clearAndSetSemantics { contentDescription = say; role = Role.Button; onClick { onClick(); true } }
        .padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        when {
            lost -> Icon(Icons.Filled.PhonelinkOff, null, Modifier.size(22.dp), tint = Status.bad())
            !online -> Icon(Icons.Filled.Sync, null, Modifier.size(20.dp), tint = color)
            else -> {
                if (level >= 0) Bars(level, 15)
                if (low) Icon(Icons.Filled.ErrorOutline, null, Modifier.size(18.dp), tint = Status.bad())
                if (battery != null) Text("$battery%", style = MaterialTheme.typography.labelLarge, color = color)
            }
        }
    }
}

/** Under the top bar of a tab, only while something is wrong with the link. */
@Composable
fun LinkBanner(core: LinkCore, onClick: () -> Unit) {
    val link by core.status.collectAsState()
    if (BuildConfig.PLAY && Demo.on(core)) { DemoCard(core, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)); return }
    if (link.state == LinkState.CONNECTED) return
    val lost = rememberLost(core, link)
    val text = if (link.state == LinkState.SEARCHING) stringResource(R.string.looking) else link.detail.ifBlank { stringResource(R.string.dash_offline) }
    Surface(onClick, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), shape = RoundedCornerShape(20.dp),
        color = if (lost) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Icon(if (lost) Icons.Filled.ErrorOutline else Icons.Filled.Sync, null, Modifier.size(20.dp))
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/**
 * The SIM phone in one card: connected, battery, signal, and whether anything needs a look. Red only
 * when the user must act, with the button that fixes it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StatusCard(core: LinkCore, s: GatewayStatus?, link: LinkStatus, moving: String?, onPair: () -> Unit, onCheck: () -> Unit) {
    val ctx = LocalContext.current
    val online = link.state == LinkState.CONNECTED
    val lost = !online && moving == null && rememberLost(core, link)
    val tick = rememberTick(5_000)
    val checks = remember(tick, s, link) { if (s == null || !online) emptyList() else simChecks(ctx, core, s, link) }
    val act = checks.firstOrNull { it.urgent && it.ok == false }
    val red = lost || act != null
    val scheme = MaterialTheme.colorScheme
    val soft = if (red) scheme.onErrorContainer else scheme.onSurfaceVariant
    Surface(onCheck, Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = if (red) scheme.errorContainer else scheme.surfaceContainer,
        contentColor = if (red) scheme.onErrorContainer else scheme.onSurface) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.padding(end = 16.dp)) {
                    Text(when {
                        online -> stringResource(R.string.dash_connected)
                        moving != null -> stringResource(R.string.home_switching, moving)
                        lost -> stringResource(R.string.dash_offline)
                        else -> stringResource(R.string.looking)
                    }, style = MaterialTheme.typography.headlineSmall)
                    val name = s?.deviceName?.ifBlank { null } ?: s?.model?.ifBlank { null }
                    Text(listOfNotNull(name ?: stringResource(R.string.dash_sim_phone), if (online) link.network else null).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium, color = soft)
                }
                // With very large text it goes under the name instead of beside it.
                if (s?.battery != null) Column(horizontalAlignment = if (LocalDensity.current.fontScale > 1.4f) Alignment.Start else Alignment.End) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (s.charging) Icon(Icons.Filled.BatteryChargingFull, stringResource(R.string.dash_charging), Modifier.size(22.dp), tint = soft)
                        Text("${s.battery}%", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
                    }
                    val mins = if (s.charging) s.chargeMin else s.batteryMin
                    val left = when {
                        !online -> null
                        s.charging && (mins == 0 || s.battery == 100) -> stringResource(R.string.dash_full)
                        mins != null -> stringResource(if (s.charging) R.string.dash_full_in else R.string.dash_time_left, duration(mins))
                        else -> null
                    }
                    if (left != null) Text(left, style = MaterialTheme.typography.bodyMedium, color = soft)
                }
            }
            if (online) s?.sims?.forEach { sim ->
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Bars(sim.level, 16)
                    Text(core.sims.label(sim.slot), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(sim.network + if (sim.roaming) " · " + stringResource(R.string.dash_roaming) else "", style = MaterialTheme.typography.bodyMedium, color = soft)
                }
            }
            if (online && (s?.pingMs ?: 0) < 0) Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Icon(Icons.Filled.CloudOff, null, Modifier.size(20.dp), tint = soft)
                Text(stringResource(R.string.dash_no_internet), style = MaterialTheme.typography.bodyLarge)
            }
            if (!online && !lost) return@Column
            HorizontalDivider(Modifier.padding(top = 12.dp, bottom = 4.dp), color = soft.copy(alpha = 0.25f))
            if (!red) {
                val look = checks.count { it.ok == false }
                Row(Modifier.heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(when {
                        s == null -> stringResource(R.string.dash_waiting)
                        look == 0 -> stringResource(R.string.chk_all_good)
                        else -> stringResource(R.string.chk_some, look)
                    }, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = soft)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = soft)
                }
                return@Column
            }
            Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Filled.ErrorOutline, null)
                Column(Modifier.weight(1f)) {
                    if (act != null) Text(act.title, style = MaterialTheme.typography.titleMedium)
                    Text(act?.detail ?: link.detail.ifBlank { stringResource(R.string.chk_link_fix) }, style = MaterialTheme.typography.bodyMedium)
                }
            }
            FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val dark = ButtonDefaults.buttonColors(containerColor = scheme.onErrorContainer, contentColor = scheme.errorContainer)
                val plain = ButtonDefaults.textButtonColors(contentColor = scheme.onErrorContainer)
                if (lost && link.state == LinkState.NEEDS_PASSWORD) Button(onPair, colors = dark) { Text(stringResource(R.string.scan_code)) }
                else if (lost) Button({ core.reconnect() }, colors = dark) { Text(stringResource(R.string.remote_try_again)) }
                else if (act?.fix != null) Button(act.fix, colors = dark) { Text(act.fixLabel.orEmpty()) }
                TextButton(onCheck, colors = plain) { Text(stringResource(R.string.status_more)) }
            }
        }
    }
    Spacer(Modifier.height(4.dp))
}
