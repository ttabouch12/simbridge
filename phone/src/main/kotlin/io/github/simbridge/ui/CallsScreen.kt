package io.github.simbridge.ui

import androidx.compose.material.icons.automirrored.filled.PhoneCallback
import androidx.compose.material.icons.filled.Subtitles
import android.content.Intent
import android.net.Uri
import android.provider.CallLog
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Voicemail
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Call
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import io.github.simbridge.LinkCore
import io.github.simbridge.MessageStore
import io.github.simbridge.MissedCallLog
import io.github.simbridge.Msg
import io.github.simbridge.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Calls: the call list first, with a filter for missed calls and voicemails. Everything that is
 * set once (voicemail, translation, quiet hours, blocked numbers) is behind the gear.
 */
@Composable
fun CallsScreen(core: LinkCore, onSettings: (Int) -> Unit, onChat: (String, String) -> Unit, onDial: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    val version by core.store.version.collectAsState()
    var filter by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(0) }
    var calls by remember { mutableStateOf(emptyList<MissedCallLog.Entry>()) }
    var voicemails by remember { mutableStateOf(emptyList<Msg>()) }
    var changed by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        val seen = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { changed++ }
        }
        runCatching { ctx.contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, seen) }
        onDispose { ctx.contentResolver.unregisterContentObserver(seen) }
    }
    LaunchedEffect(version, changed) {
        withContext(Dispatchers.IO) {
            calls = MissedCallLog.all(ctx, 40)
            voicemails = core.store.voicemails(10)
        }
    }
    val own = remember { io.github.simbridge.Telecom.selfManaged(ctx) }
    fun dial(number: String) {
        if (own) io.github.simbridge.Telecom.call(ctx, number)
        else runCatching { ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))) }
    }


    Box(Modifier.fillMaxSize()) {
        PageScaffold(stringResource(R.string.tab_calls), onBack = null, actions = {
            IconButton({ onSettings(1) }) { Icon(Icons.Filled.Settings, stringResource(R.string.calls_features)) }
        }) {
            SimAccountsNotice(core)
            ChipRow {
                listOfNotNull(R.string.filter_all, R.string.calls_missed, if (io.github.simbridge.BuildConfig.PLAY) null else R.string.calls_voicemails).forEachIndexed { i, l ->
                    androidx.compose.material3.FilterChip(filter == i, { filter = i }, { Text(stringResource(l)) })
                }
            }
            val shownCalls = if (filter == 1) calls.filter { it.type == CallLog.Calls.MISSED_TYPE || it.type == CallLog.Calls.REJECTED_TYPE } else calls
            if (filter == 2 && voicemails.isNotEmpty()) Group(null, voicemails.map { m ->
                {
                    GroupRow(Icons.Filled.Voicemail, core.contacts.lookup(m.address)?.name ?: m.address,
                        m.body.substringAfter('\n', "").ifBlank { m.body } + " · " + shortTime(m.time), Tint.Green,
                        { onChat(MessageStore.keyOf(m.address), m.address) })
                }
            })
            if (if (filter == 2) voicemails.isEmpty() else shownCalls.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(top = 96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(if (filter == 2) Icons.Filled.Voicemail else Icons.Filled.Call, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.outlineVariant)
                    VSpace(12.dp)
                    Text(stringResource(if (filter == 2) R.string.calls_no_voicemail else R.string.calls_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else if (filter != 2) Group(null, shownCalls.map { c ->
                {
                    val (icon, tint) = when (c.type) {
                        CallLog.Calls.MISSED_TYPE, CallLog.Calls.REJECTED_TYPE -> Icons.AutoMirrored.Filled.CallMissed to Status.bad()
                        CallLog.Calls.OUTGOING_TYPE -> Icons.AutoMirrored.Filled.CallMade to Tint.Blue
                        else -> Icons.AutoMirrored.Filled.CallReceived to Status.ok()
                    }
                    GroupRow(icon, c.name ?: c.number.ifBlank { stringResource(R.string.missed_hidden) },
                        shortTime(c.at) + (if (c.durationSec > 0) " · " + duration((c.durationSec / 60).toInt().coerceAtLeast(1)) else "") + (core.sims.tag(c.sim)?.let { " · $it" } ?: ""),
                        tint, onClick = if (c.number.isNotBlank()) ({ dial(c.number) }) else null, opens = false,
                        trailing = if (c.number.isNotBlank()) ({
                            IconButton({ onChat(MessageStore.keyOf(c.number), c.number) }) {
                                Icon(Icons.AutoMirrored.Filled.Message, stringResource(R.string.message), tint = MaterialTheme.colorScheme.primary)
                            }
                        }) else null)
                }
            })
            VSpace(80.dp)
        }
        ExtendedFloatingActionButton(
            onClick = { if (own) onDial("") else runCatching { ctx.startActivity(Intent(Intent.ACTION_DIAL)) } },
            icon = { Icon(Icons.Filled.Dialpad, null) }, text = { Text(stringResource(R.string.calls_dial)) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }
}
