package io.github.simbridge.ui

import androidx.compose.material3.FilterChip
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.simbridge.AdblockApi
import io.github.simbridge.LinkCore
import io.github.simbridge.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The pages of the ad-blocking dashboard; each is its own file (AdbXxxTab.kt). */
internal enum class AdbPage(val title: Int) {
    OVERVIEW(R.string.abd_tab_overview), QUERIES(R.string.abd_tab_queries), CLIENTS(R.string.abd_tab_clients), LISTS(R.string.abd_tab_lists),
    DOMAINS(R.string.abd_tab_domains), SETTINGS(R.string.abd_tab_settings), LOCAL_DNS(R.string.abd_tab_localdns), TOOLS(R.string.abd_tab_tools),
}

/** Four tabs; the ones with several pages have chips to choose. */
private enum class AdbTab(val title: Int, vararg val pages: AdbPage) {
    OVERVIEW(R.string.abd_tab_overview, AdbPage.OVERVIEW),
    ACTIVITY(R.string.abd_tab_activity, AdbPage.QUERIES, AdbPage.CLIENTS),
    RULES(R.string.abd_tab_rules, AdbPage.LISTS, AdbPage.DOMAINS),
    ADVANCED(R.string.advanced, AdbPage.SETTINGS, AdbPage.LOCAL_DNS, AdbPage.TOOLS),
}

/**
 * Pi-hole on the SIM phone, as a native screen: switch with battery warning, live status and
 * pause, then the full dashboard in tabs. Talks straight to the SIM phone's API with a session
 * the SIM phone hands over the link (works on its hotspot and on the same Wi-Fi).
 */
@Composable
internal fun AdblockScreen(core: LinkCore) {
    val st by core.control.adblock.collectAsState()
    var warn by remember { mutableStateOf(false) }
    var api by remember { mutableStateOf<AdblockApi?>(null) }
    var unreachable by remember { mutableStateOf(false) }
    var page by rememberSaveable { mutableStateOf(AdbPage.OVERVIEW) }
    var blocking by remember { mutableStateOf<AdblockApi.Blocking?>(null) }
    var poke by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(poke) { while (true) { core.control.loadAdblock(); delay(15_000) } }
    val on = st?.optBoolean("on") == true
    val state = st?.optString("state").orEmpty()
    val sid = st?.optString("sid").orEmpty()
    val bases = st?.optJSONArray("urls")?.let { a -> (0 until a.length()).map { a.getString(it).substringBefore("/admin") } }.orEmpty()

    // Keep one working connection; only look again when it stops answering or the addresses change.
    LaunchedEffect(on, bases) {
        if (!on || bases.isEmpty() || sid.isEmpty()) { api = null; return@LaunchedEffect }
        if (api?.base in bases) return@LaunchedEffect
        val found = bases.firstNotNullOfOrNull { b -> AdblockApi(b, sid).takeIf { runCatching { it.blocking() }.isSuccess } }
        api = found; unreachable = found == null
    }
    LaunchedEffect(api) {
        val a = api ?: return@LaunchedEffect
        while (true) {
            runCatching { blocking = a.blocking() }.onFailure { e ->
                if (e is AdblockApi.HttpException && e.code == 401) { api = null; poke++ }
            }
            delay(5_000)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Header(on, state, st?.optString("message").orEmpty(), blocking, enabled = st != null,
            onSwitch = { want -> if (want) warn = true else { core.control.setAdblock(false); poke++ } },
            onPause = { secs -> api?.let { a -> scope.launch { runCatching { blocking = a.setBlocking(false, secs) } } } },
            onResume = { api?.let { a -> scope.launch { runCatching { blocking = a.setBlocking(true) } } } })
        when {
            st == null -> Centered { Text(stringResource(R.string.ph_checking)) }
            !on -> Intro { warn = true }
            api == null -> Centered {
                Text(stringResource(if (unreachable) R.string.abd_unreachable else R.string.abd_connecting),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> {
                val tab = AdbTab.entries.first { page in it.pages }
                ScrollableTabRow(selectedTabIndex = tab.ordinal, edgePadding = 0.dp) {
                    AdbTab.entries.forEach { t -> Tab(tab == t, { if (tab != t) page = t.pages.first() }, text = { Text(stringResource(t.title)) }) }
                }
                if (tab.pages.size > 1) ChipRow(Modifier.padding(top = 4.dp)) {
                    tab.pages.forEach { p -> FilterChip(page == p, { page = p }, { Text(stringResource(p.title)) }) }
                }
                val a = api!!
                AnimatedContent(page, Modifier.fillMaxSize(), label = "adb-tab", transitionSpec = {
                    val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                    (slideInHorizontally(tween(260)) { it / 6 * dir } + fadeIn(tween(260))) togetherWith
                        (slideOutHorizontally(tween(200)) { -it / 6 * dir } + fadeOut(tween(160)))
                }) { t ->
                    when (t) {
                        AdbPage.OVERVIEW -> AdbOverviewTab(a)
                        AdbPage.QUERIES -> AdbQueriesTab(a)
                        AdbPage.LISTS -> AdbListsTab(a)
                        AdbPage.DOMAINS -> AdbDomainsTab(a)
                        AdbPage.CLIENTS -> AdbClientsTab(a)
                        AdbPage.LOCAL_DNS -> AdbLocalDnsTab(a)
                        AdbPage.SETTINGS -> AdbSettingsTab(a, st?.optString("password").orEmpty())
                        AdbPage.TOOLS -> AdbToolsTab(a, bases.firstOrNull { it == a.base }.orEmpty() + "/admin/?sid=" + sid)
                    }
                }
            }
        }
    }

    if (warn) AlertDialog(
        onDismissRequest = { warn = false },
        title = { Text(stringResource(R.string.ab_battery_title)) },
        text = { Text(stringResource(R.string.ab_battery_body)) },
        confirmButton = { TextButton({ warn = false; core.control.setAdblock(true); poke++ }) { Text(stringResource(R.string.ab_turn_on)) } },
        dismissButton = { TextButton({ warn = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Header(
    on: Boolean, state: String, message: String, blocking: AdblockApi.Blocking?, enabled: Boolean,
    onSwitch: (Boolean) -> Unit, onPause: (Int?) -> Unit, onResume: () -> Unit,
) {
    val active = on && state == "active" && blocking?.enabled != false
    val dot by animateColorAsState(when {
        !on -> MaterialTheme.colorScheme.outline
        state == "error" -> Tint.Red
        blocking?.enabled == false -> Tint.Orange
        state == "active" -> Tint.Green
        else -> Tint.Orange
    }, tween(400), label = "dot")
    Panel(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.ab_switch), style = MaterialTheme.typography.titleMedium)
                Text(when {
                    !on -> stringResource(R.string.ab_off)
                    blocking?.enabled == false -> blocking.timer?.let { stringResource(R.string.abd_paused_for, it / 60, it % 60) }
                        ?: stringResource(R.string.ph_paused)
                    state == "active" -> stringResource(R.string.ab_active)
                    state == "waiting_hotspot" -> stringResource(R.string.ab_waiting)
                    state == "error" -> stringResource(R.string.ab_error, message)
                    else -> stringResource(R.string.ab_starting)
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(on, onSwitch, enabled = enabled)
        }
        AnimatedVisibility(on && blocking != null) {
            Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (blocking?.enabled == false) AssistChip({ onResume() }, { Text(stringResource(R.string.ph_resume)) })
                else {
                    AssistChip({ onPause(60) }, { Text(stringResource(R.string.abd_pause_1m)) })
                    AssistChip({ onPause(300) }, { Text(stringResource(R.string.abd_pause_5m)) })
                    AssistChip({ onPause(1800) }, { Text(stringResource(R.string.abd_pause_30m)) })
                    AssistChip({ onPause(null) }, { Text(stringResource(R.string.abd_pause_off)) })
                }
            }
        }
        if (active) Text(stringResource(R.string.ab_battery_note), Modifier.padding(top = 6.dp),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Intro(onTurnOn: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(4.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(stringResource(R.string.ab_explain), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.abd_features), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onTurnOn, Modifier.fillMaxWidth()) { Text(stringResource(R.string.ab_turn_on)) }
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) =
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { content() }

/** Colors used across the dashboard tabs. */
internal object AdbColors {
    val Allowed = Color(0xFF1E8E3E)
    val Blocked = Color(0xFFD93025)
    val Cached = Color(0xFF1A73E8)
    val Neutral = Color(0xFF80868B)
    val Chart = listOf(Color(0xFF1A73E8), Color(0xFF1E8E3E), Color(0xFFE8710A), Color(0xFFD93025),
        Color(0xFF9334E6), Color(0xFF12B5CB), Color(0xFFF9AB00), Color(0xFF80868B))
}
