package io.github.simbridge.ui

import io.github.sparkcyf.voicesipagent.sip.GatewayAlertKind
import io.github.simbridge.MessageStore
import androidx.compose.material.icons.filled.Add
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.simbridge.LinkCore
import io.github.simbridge.R
import io.github.simbridge.Rules

/** Settings > Messages: spam filter and rules for who notifies, stays silent, is archived or blocked. */
@Composable
internal fun RulesPage(core: LinkCore) {
    val prefs = core.prefs
    var spam by remember { mutableStateOf(prefs.spamFilter) }
    var rules by remember { mutableStateOf(Rules.load(prefs.rules)) }
    var adding by remember { mutableStateOf(false) }
    fun save(l: List<Rules.Rule>) { rules = l; prefs.rules = Rules.save(l) }
    Group(null, rows({ GroupSwitch(stringResource(R.string.rules_spam), spam, stringResource(R.string.rules_text)) { spam = it; prefs.spamFilter = it } }))
    Group(null, rules.map<Rules.Rule, @Composable () -> Unit> { r -> {
        GroupRow(null, listOfNotNull(r.from.ifBlank { null }, r.word.ifBlank { null }?.let { "“$it”" }, if (r.sim > 0) core.sims.label(r.sim) else null)
            .joinToString(" · ").ifEmpty { stringResource(R.string.rules_anyone) }, stringResource(actionLabel(r.action)),
            trailing = { IconButton({ save(rules - r) }) { Icon(Icons.Filled.Close, stringResource(R.string.remove)) } })
    } } + rows({ GroupRow(Icons.Filled.Add, stringResource(R.string.rules_add), null, Tint.Purple, { adding = true }, opens = false) }))
    if (adding) {
        var from by remember { mutableStateOf("") }
        var word by remember { mutableStateOf("") }
        var sim by remember { mutableStateOf(0) }
        var action by remember { mutableStateOf(Rules.Action.SILENT) }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text(stringResource(R.string.rules_add)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(from, { from = it }, singleLine = true, label = { Text(stringResource(R.string.rules_from)) })
                    OutlinedTextField(word, { word = it }, singleLine = true, label = { Text(stringResource(R.string.rules_word)) })
                    ChipRow {
                        listOf(0, 1, 2).forEach { n -> FilterChip(sim == n, { sim = n }, label = { Text(if (n == 0) stringResource(R.string.rules_any_sim) else core.sims.label(n)) }) }
                    }
                    ChipRow {
                        Rules.Action.entries.forEach { a -> FilterChip(action == a, { action = a }, label = { Text(stringResource(actionLabel(a))) }) }
                    }
                }
            },
            confirmButton = {
                TextButton({ save(rules + Rules.Rule(from.trim(), word.trim(), sim, action)); adding = false },
                    enabled = from.isNotBlank() || word.isNotBlank()) { Text(stringResource(R.string.add)) }
            },
            dismissButton = { TextButton({ adding = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

private fun actionLabel(a: Rules.Action) = when (a) {
    Rules.Action.ALERT -> R.string.rules_alert
    Rules.Action.SILENT -> R.string.rules_silent
    Rules.Action.ARCHIVE -> R.string.act_archive
    Rules.Action.BLOCK -> R.string.block
}

/** Settings > Notifications: quiet hours and the VIP contacts who still get through. */
@Composable
internal fun QuietPage(core: LinkCore) {
    val ctx = LocalContext.current
    val prefs = core.prefs
    var on by remember { mutableStateOf(prefs.quietOn) }
    var start by remember { mutableStateOf(prefs.quietStart) }
    var end by remember { mutableStateOf(prefs.quietEnd) }
    var vip by remember { mutableStateOf(prefs.vip) }
    var adding by remember { mutableStateOf(false) }
    fun pick(m: Int, set: (Int) -> Unit) = TimePickerDialog(ctx, { _, h, mi -> set(h * 60 + mi) }, m / 60, m % 60, true).show()
    Group(null, rows(
        { GroupSwitch(stringResource(R.string.quiet_on), on, stringResource(R.string.quiet_text)) { on = it; prefs.quietOn = it } },
        { Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ pick(start) { start = it; prefs.quietStart = it } }) { Text(stringResource(R.string.quiet_from, hm(start))) }
            TextButton({ pick(end) { end = it; prefs.quietEnd = it } }) { Text(stringResource(R.string.quiet_to, hm(end))) }
        } },
    ))
    Group(stringResource(R.string.quiet_vip), vip.map<String, @Composable () -> Unit> { n -> {
        GroupRow(null, core.contacts.lookup(n)?.name ?: n, trailing = {
            IconButton({ vip = vip - n; prefs.vip = vip }) { Icon(Icons.Filled.Close, stringResource(R.string.remove)) } })
    } } + rows({ GroupRow(Icons.Filled.Add, stringResource(R.string.quiet_add_vip), null, Tint.Purple, { adding = true }, opens = false) }))
    if (adding) {
        var n by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text(stringResource(R.string.quiet_add_vip)) },
            text = { OutlinedTextField(n, { n = it }, singleLine = true, label = { Text(stringResource(R.string.quiet_number)) }) },
            confirmButton = { TextButton({ vip = vip + n.trim(); prefs.vip = vip; adding = false }, enabled = n.count { it.isDigit() } >= 3) { Text(stringResource(R.string.add)) } },
            dismissButton = { TextButton({ adding = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** What the SIM phone sends as a message about itself, and which of it notifies on this phone. */
@Composable
internal fun AlertsPage(core: LinkCore) {
    val prefs = core.prefs
    val s by core.control.status.collectAsState()
    val key = MessageStore.keyOf(io.github.simbridge.GATEWAY_CONVERSATION)
    var on by remember { mutableStateOf(prefs.gatewayNotifications) }
    var kinds by remember { mutableStateOf(GatewayAlertKind.entries.associateWith(prefs::gatewayAlertEnabled)) }
    if (!io.github.simbridge.BuildConfig.PLAY) Group(null, rows({ GroupSwitch(stringResource(R.string.dash_report), s?.dailyReport, stringResource(R.string.dash_report_sub), enabled = s != null) {
        core.control.setDailyReport(it) } }))
    Group(stringResource(R.string.gateway_notifications), rows(
        { GroupSwitch(stringResource(R.string.gateway_notifications_all), on, stringResource(R.string.gateway_notifications_summary)) {
            on = it; prefs.gatewayNotifications = it
            if (!it) core.notifier.cancel(key)
        } },
    ) + GatewayAlertKind.entries.map<GatewayAlertKind, @Composable () -> Unit> { kind -> {
        GroupSwitch(stringResource(when (kind) {
            GatewayAlertKind.DAILY_REPORT -> R.string.dash_report
            GatewayAlertKind.POWER_DISCONNECTED -> R.string.gateway_notification_power
            GatewayAlertKind.LOW_BATTERY -> R.string.gateway_notification_battery
            GatewayAlertKind.RESTART -> R.string.gateway_notification_restart
            GatewayAlertKind.SHIZUKU -> R.string.gateway_notification_shizuku
            GatewayAlertKind.DATA_LIMIT -> R.string.gateway_notification_data_limit
            GatewayAlertKind.UPDATE -> R.string.gateway_notification_update
            GatewayAlertKind.SERVICE -> R.string.gateway_notification_service
            GatewayAlertKind.OTHER -> R.string.gateway_notification_other
        }), kinds.getValue(kind), enabled = on) {
            kinds = kinds + (kind to it)
            prefs.setGatewayAlertEnabled(kind, it)
            if (!it) core.notifier.cancel(key)
        }
    } })
}

/** The list of changes made on the SIM phone: what, when and from which phone. */
@Composable
internal fun AuditDialog(core: LinkCore, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val audit by core.control.audit.collectAsState()
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.audit_title)) },
        text = {
            androidx.compose.foundation.lazy.LazyColumn {
                if (audit.isEmpty()) item { Text(stringResource(R.string.audit_none)) }
                items(audit.reversed().size) { i ->
                    val e = audit.reversed()[i]
                    Text(android.text.format.DateUtils.formatDateTime(ctx, e.at,
                        android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_SHOW_TIME) + "  " + e.what +
                        (if (e.from.isNotBlank()) "  ·  " + e.from else ""), style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp))
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text(stringResource(R.string.ok)) } },
    )
}
