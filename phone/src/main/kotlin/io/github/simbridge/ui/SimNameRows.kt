package io.github.simbridge.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import io.github.simbridge.SimCards
import io.github.simbridge.SimNames
import io.github.simbridge.Telecom
import kotlinx.coroutines.delay

/** One SIM's name with a button to change it. */
@Composable
fun SimNameRow(core: LinkCore, sim: SimCards.Named) {
    val ctx = LocalContext.current
    var editing by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(sim.label, style = MaterialTheme.typography.bodyLarge)
            Muted(stringResource(R.string.sim_name) + " · SIM ${sim.slot}")
        }
        TextButton({ editing = true }) { Text(stringResource(R.string.edit)) }
    }
    if (editing) {
        var text by remember { mutableStateOf(sim.label) }
        fun set(name: String) {
            if (name != sim.label) { core.sims.rename(sim.slot, name); Telecom.register(ctx) }
            editing = false
        }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(stringResource(R.string.sim_name)) },
            text = {
                OutlinedTextField(text, { if (it.length <= SimNames.MAX || it.length < text.length) text = it }, singleLine = true,
                    supportingText = { Text(stringResource(R.string.sim_name_hint)) })
            },
            confirmButton = { TextButton({ set(text) }, enabled = SimNames.clean(text).isNotEmpty()) { Text(stringResource(R.string.save)) } },
            dismissButton = {
                if (sim.custom) TextButton({ set("") }) { Text(stringResource(R.string.sim_name_reset)) }
                TextButton({ editing = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

/** Which SIM calls started in SimBridge use; nothing to choose with one SIM. */
@Composable
fun CallSimChoice(core: LinkCore) {
    val sims by core.sims.all.collectAsState()
    if (sims.size < 2) return
    var sim by remember { mutableStateOf(core.prefs.callSim) }
    fun pick(slot: Int) { sim = slot; core.prefs.callSim = slot }
    Muted(stringResource(R.string.sim_calls_from))
    ChipRow {
        FilterChip(sims.none { it.slot == sim }, { pick(0) }, label = { Text(stringResource(R.string.sim_always_ask)) })
        sims.forEach { s -> FilterChip(sim == s.slot, { pick(s.slot) }, label = { Text(s.label) }) }
    }
}

/**
 * Calls tab: with two SIMs, the Phone app offers only the ones whose calling account is turned on, and
 * a new account starts turned off. Goes away once they are on, or after the user was sent there.
 */
@Composable
fun SimAccountsNotice(core: LinkCore) {
    val ctx = LocalContext.current
    val sims by core.sims.all.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(2000); tick++ } }   // turned on in Android's settings meanwhile
    val off = remember(tick, sims) { if (sims.size < 2) "" else Telecom.turnedOff(ctx).joinToString(", ") }
    var asked by remember { mutableStateOf(core.prefs.accountsAsked) }
    if (off.isEmpty() || off == asked) return
    Notice(Icons.Filled.SimCard, stringResource(R.string.sim_accounts_title), stringResource(R.string.acct_turn_on, off), stringResource(R.string.set_open_accounts)) {
        asked = off; core.prefs.accountsAsked = off
        Telecom.openAccounts(ctx)
    }
}

/**
 * Settings > Calls: the SIMs' names, the SIM for calls, and with two SIMs what still keeps the Phone
 * app from asking which one to use. [tick]: look at the accounts again.
 */
@Composable
fun SimCallsCard(core: LinkCore, tick: Int) {
    val ctx = LocalContext.current
    val sims by core.sims.all.collectAsState()
    if (sims.isEmpty()) return
    val off = remember(tick, sims) { if (sims.size < 2) "" else Telecom.turnedOff(ctx).joinToString(", ") }
    val always = remember(tick, sims) { if (off.isEmpty()) Telecom.alwaysOn(ctx) else null }
    Card(Icons.Filled.SimCard, stringResource(R.string.dash_sims), when {
        off.isNotEmpty() -> stringResource(R.string.sim_accounts_title) + ". " + stringResource(R.string.acct_turn_on, off)
        always != null -> stringResource(R.string.sim_default_on, always)
        else -> stringResource(R.string.sim_name_hint)
    }, ok = off.isEmpty()) {
        Column(Modifier.fillMaxWidth()) {
            if (off.isNotEmpty() || always != null) TextButton({ Telecom.openAccounts(ctx) }) { Text(stringResource(R.string.set_open_accounts)) }
            sims.forEach { SimNameRow(core, it) }
            Column(Modifier.padding(top = 8.dp)) { CallSimChoice(core) }
        }
    }
}
