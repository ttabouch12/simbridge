package io.github.simbridge.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.simbridge.BuildConfig
import io.github.simbridge.LinkCore
import io.github.simbridge.LinkState
import io.github.simbridge.PairedGateway
import io.github.simbridge.R
import io.github.simbridge.UpdateCheck

/** The settings pages. The first nine numbers are old ones: links to them from anywhere still work. */
internal object Sections {
    const val CONNECTION = 0; const val CALLS = 1; const val MESSAGES = 2; const val APP = 3; const val ABOUT = 4
    const val TRANSLATE = 5; const val BACKUP = 6; const val UPDATES = 7; const val PRIVACY = 8
    const val NOTIFICATIONS = 9; const val LINKS = 10; const val AWAY = 11; const val COMMANDS = 12; const val RING = 13; const val SIMS = 14
    const val TRANSLATE_MORE = 15; const val RULES = 16; const val QUIET = 17; const val ALERTS = 18; const val LOCK = 19; const val OLD = 20; const val WIPE = 21

    fun title(s: Int): Int = when (s) {
        CONNECTION -> R.string.set_tab_connection; CALLS -> R.string.set_tab_calls; MESSAGES -> R.string.set_tab_messages
        ABOUT -> R.string.about_title; TRANSLATE -> R.string.set_translate; UPDATES -> R.string.set_updates; PRIVACY -> R.string.sec_privacy
        NOTIFICATIONS -> R.string.sec_notifications; LINKS -> R.string.links_title; AWAY -> R.string.away_title; COMMANDS -> R.string.fwd_cmd_title
        RING -> R.string.ring_title; SIMS -> R.string.dash_sims; TRANSLATE_MORE -> R.string.advanced; RULES -> R.string.rules_title
        QUIET -> R.string.quiet_title; ALERTS -> R.string.alerts_title; LOCK -> R.string.lock_card; OLD -> R.string.old_title; WIPE -> R.string.wipe_title
        else -> R.string.sec_app
    }

    /** The page that opens this one; null: the Settings tab. */
    fun parent(s: Int): Int? = when (s) {
        TRANSLATE_MORE -> TRANSLATE; TRANSLATE, RING, SIMS -> CALLS; RULES -> MESSAGES; QUIET, ALERTS -> NOTIFICATIONS
        LINKS, AWAY, COMMANDS -> CONNECTION; LOCK, OLD, WIPE -> PRIVACY; ABOUT, UPDATES -> APP; else -> null
    }
}

/** [section] null: the Settings tab. [onSection] null: back. */
@Composable
fun SettingsScreen(core: LinkCore, section: Int? = null, onSection: (Int?) -> Unit = {}, onSimPhone: () -> Unit = {},
                   onBlocked: () -> Unit = {}, onRecorded: () -> Unit = {}, onTool: (Tool) -> Unit = {}) {
    if (section == null) { SettingsHub(core, onSection, onSimPhone, onBlocked, onRecorded, onTool); return }
    if (section == Sections.ABOUT) { AboutScreen { onSection(null) }; return }
    PageScaffold(stringResource(Sections.title(section)), onBack = { onSection(null) }) {
        when (section) {
            Sections.CONNECTION -> ConnectionPage(core, onSection)
            Sections.LINKS -> BackupLinksCard(core)
            Sections.AWAY -> AwayPage(core)
            Sections.COMMANDS -> CommandsPage(core)
            Sections.CALLS -> CallsPage(core, onSection, onBlocked, onTool)
            Sections.SIMS -> SimCallsCard(core, rememberTick(2_000))
            Sections.RING -> RingPage(core)
            Sections.TRANSLATE -> TranslationPage(core) { onSection(Sections.TRANSLATE_MORE) }
            Sections.TRANSLATE_MORE -> TranslationMore(core)
            Sections.MESSAGES -> MessagesPage(core, onSection, onTool)
            Sections.RULES -> RulesPage(core)
            Sections.NOTIFICATIONS -> NotificationsPage(core, onSection, onTool)
            Sections.QUIET -> QuietPage(core)
            Sections.ALERTS -> AlertsPage(core)
            Sections.PRIVACY -> PrivacyPage(core, onSection)
            Sections.LOCK -> LockPage(core)
            Sections.OLD -> OldPage(core)
            Sections.WIPE -> WipePage(core)
            Sections.UPDATES -> if (!BuildConfig.PLAY) UpdatesPage(core)
            else -> AppPage(core, onSection)
        }
    }
}

internal fun hm(m: Int) = "%02d:%02d".format(m / 60, m % 60)

/** The Settings tab: search, then six rows that say how things are now. */
@Composable
private fun SettingsHub(core: LinkCore, onSection: (Int) -> Unit, onSimPhone: () -> Unit, onBlocked: () -> Unit, onRecorded: () -> Unit, onTool: (Tool) -> Unit) {
    val ctx = LocalContext.current
    val status by core.status.collectAsState()
    val latest by UpdateCheck.latest.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    PageScaffold(stringResource(R.string.tab_settings), onBack = null, actions = { StatusChip(core, onSimPhone) }) {
        TextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(28.dp),
            placeholder = { Text(stringResource(R.string.search_settings)) }, leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = if (query.isEmpty()) null else ({ IconButton({ query = "" }) { Icon(Icons.Filled.Close, stringResource(R.string.clear)) } }),
            colors = TextFieldDefaults.colors(focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
        if (query.isNotBlank()) {
            val found = remember(query) { SettingsSearch.find(ctx, query) }
            if (found.isEmpty()) Text(stringResource(R.string.no_matches), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else Group(null, found.map { f -> {
                GroupRow(null, SettingsSearch.name(ctx, f.title), stringResource(f.where), onClick = {
                    when (val go = f.go) {
                        is Go.Section -> onSection(go.section); is Go.Page -> onTool(go.tool); Go.Blocked -> onBlocked(); Go.Recorded -> onRecorded()
                    }
                })
            } })
            return@PageScaffold
        }
        val quiet = if (core.prefs.quietOn) stringResource(R.string.quiet_title) + " " + hm(core.prefs.quietStart) + "–" + hm(core.prefs.quietEnd) else stringResource(R.string.sec_notifications_sub)
        Group(null, rows(
            { GroupRow(Icons.Filled.Link, stringResource(R.string.set_tab_connection), if (status.state == LinkState.CONNECTED) stringResource(R.string.dash_connected) + (status.network?.let { " · $it" } ?: "")
                else status.detail.ifBlank { stringResource(R.string.dash_offline) }, Tint.Blue, { onSection(Sections.CONNECTION) }) },
            { GroupRow(Icons.Filled.Call, stringResource(R.string.set_tab_calls), stringResource(if (BuildConfig.PLAY) R.string.blocked_title else R.string.sec_calls_sub), Tint.Green, { onSection(Sections.CALLS) }) },
            { GroupRow(Icons.AutoMirrored.Filled.Chat, stringResource(R.string.set_tab_messages), stringResource(if (BuildConfig.PLAY) R.string.rules_title else R.string.sec_messages_sub), Tint.Purple, { onSection(Sections.MESSAGES) }) },
            { GroupRow(Icons.Filled.Notifications, stringResource(R.string.sec_notifications), quiet, Tint.Purple, { onSection(Sections.NOTIFICATIONS) }) },
            { GroupRow(Icons.Filled.Security, stringResource(R.string.sec_privacy), if (core.prefs.privateMode) stringResource(R.string.priv_title) + " · " + stringResource(R.string.on)
                else stringResource(R.string.sec_privacy_sub), Tint.Amber, { onSection(Sections.PRIVACY) }) },
            { GroupRow(Icons.AutoMirrored.Filled.HelpOutline, stringResource(R.string.sec_app), latest?.let { stringResource(R.string.set_update_available, it) } ?: stringResource(R.string.sec_app_sub),
                Tint.Teal, { onSection(Sections.APP) }) },
        ))
    }
}

@Composable
fun ConfirmPairing(core: LinkCore, g: PairedGateway?, onDone: () -> Unit) {
    if (g == null) return
    val current = core.prefs.paired
    val replaces = current != null && (current.id != g.id || current.fingerprint != g.fingerprint)
    AlertDialog(
        onDismissRequest = onDone,
        icon = { Icon(Icons.Filled.QrCodeScanner, null) },
        title = { Text(stringResource(R.string.pair_q)) },
        text = {
            Column {
                Text(stringResource(R.string.pair_q_text, g.id.take(6), g.fingerprint.take(8)))
                // A link from a web page or a chat can open this too: say plainly what is replaced.
                if (replaces) {
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.pair_replace_warning), color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            TextButton({ core.pair(g); onDone() }) {
                Text(stringResource(if (replaces) R.string.pair_replace else R.string.pair),
                    color = if (replaces) MaterialTheme.colorScheme.error else Color.Unspecified)
            }
        },
        dismissButton = { TextButton(onDone) { Text(stringResource(R.string.cancel)) } },
    )
}

/** A card: heading, one line of explanation, then its controls. [ok] false shows what is wrong in red. */
@Composable
internal fun Card(icon: ImageVector, title: String, text: String, ok: Boolean, tint: Color = MaterialTheme.colorScheme.primary, actions: @Composable () -> Unit) = Panel {
    Row(verticalAlignment = if (text.length > 90) Alignment.Top else Alignment.CenterVertically) {
        TintedIcon(if (ok) icon else Icons.Filled.Warning, if (ok) tint else Status.bad())
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (text.isNotBlank()) Text(text, style = MaterialTheme.typography.bodyMedium,
                color = if (ok) MaterialTheme.colorScheme.onSurfaceVariant else Status.bad())
        }
    }
    Spacer(Modifier.size(8.dp))
    actions()
}

/** Where battery optimization is turned off: a direct question, or (Play edition) Android's own list. */
internal fun batterySettings(ctx: Context) = if (BuildConfig.PLAY) Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    else Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
