package io.github.simbridge.ui

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Voicemail
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.simbridge.BuildConfig
import io.github.simbridge.LinkCore
import io.github.simbridge.MessageStore
import io.github.simbridge.MissedCallLog
import io.github.simbridge.Msg
import io.github.simbridge.R
import io.github.simbridge.Recordings
import io.github.simbridge.Telecom
import io.github.simbridge.Transcripts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What was kept of a call: its recording, or the transcript of its translation. */
private class Saved(val icon: ImageVector, val title: String, val about: String, val at: Long, val open: () -> Unit, val share: (() -> Unit)?)

/** Calls: the list, missed ones, voicemails, and what was saved of calls. A row opens what can be done with it. */
@Composable
fun CallsScreen(core: LinkCore, onSimPhone: () -> Unit, onChat: (String, String) -> Unit, onTranscript: (String) -> Unit = {}, onDial: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    val version by core.store.version.collectAsState()
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var calls by remember { mutableStateOf(emptyList<MissedCallLog.Entry>()) }
    var voicemails by remember { mutableStateOf(emptyList<Msg>()) }
    var saved by remember { mutableStateOf(emptyList<Saved>()) }
    var changed by remember { mutableIntStateOf(0) }
    var picked by remember { mutableStateOf<MissedCallLog.Entry?>(null) }
    DisposableEffect(Unit) {
        val seen = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { changed++ }
        }
        runCatching { ctx.contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, seen) }
        onDispose { ctx.contentResolver.unregisterContentObserver(seen) }
    }
    LaunchedEffect(version, changed, filter) {
        withContext(Dispatchers.IO) {
            calls = MissedCallLog.all(ctx, 40)
            voicemails = core.store.voicemails(10)
            if (filter == 3 && !BuildConfig.PLAY) saved = saved(ctx, onTranscript)
        }
    }

    Box(Modifier.fillMaxSize()) {
        PageScaffold(stringResource(R.string.tab_calls), onBack = null, actions = { StatusChip(core, onSimPhone) }) {
            LinkBanner(core, onSimPhone)
            SimAccountsNotice(core)
            ChipRow {
                listOfNotNull(R.string.filter_all, R.string.calls_missed, if (BuildConfig.PLAY) null else R.string.calls_voicemail, if (BuildConfig.PLAY) null else R.string.calls_recorded).forEachIndexed { i, l ->
                    FilterChip(filter == i, { filter = i }, { Text(stringResource(l)) })
                }
            }
            when (filter) {
                2 -> if (voicemails.isEmpty()) Empty(Icons.Filled.Voicemail, R.string.calls_no_voicemail) else Group(null, voicemails.map { m -> {
                    GroupRow(Icons.Filled.Voicemail, core.contacts.lookup(m.address)?.name ?: m.address,
                        m.body.substringAfter('\n', "").ifBlank { m.body } + " · " + shortTime(m.time), Tint.Green,
                        { onChat(MessageStore.keyOf(m.address), m.address) })
                } })
                3 -> if (saved.isEmpty()) Empty(Icons.Filled.Mic, R.string.calls_no_recorded) else Group(null, saved.map { r -> {
                    GroupRow(r.icon, r.title, r.about, Tint.Green, r.open, opens = r.share == null,
                        trailing = r.share?.let { s -> { IconButton(s) { Icon(Icons.Filled.Share, stringResource(R.string.share)) } } })
                } })
                else -> {
                    val shown = if (filter == 1) calls.filter { it.type == CallLog.Calls.MISSED_TYPE || it.type == CallLog.Calls.REJECTED_TYPE } else calls
                    if (shown.isEmpty()) Empty(Icons.Filled.Call, R.string.calls_none) else Group(null, shown.map { c -> {
                        val (icon, what) = when (c.type) {
                            CallLog.Calls.MISSED_TYPE, CallLog.Calls.REJECTED_TYPE -> Icons.AutoMirrored.Filled.CallMissed to stringResource(R.string.calls_missed)
                            CallLog.Calls.OUTGOING_TYPE -> Icons.AutoMirrored.Filled.CallMade to null
                            else -> Icons.AutoMirrored.Filled.CallReceived to null
                        }
                        GroupRow(icon, c.name ?: if (c.number.isBlank()) stringResource(R.string.missed_hidden) else numberText(c.number),
                            listOfNotNull(what, shortTime(c.at), if (c.durationSec > 0) duration((c.durationSec / 60).toInt().coerceAtLeast(1)) else null, core.sims.tag(c.sim)).joinToString(" · "),
                            if (what != null) Status.bad() else Tint.Green, if (c.number.isBlank()) null else ({ picked = c }), opens = false,
                            trailing = if (c.number.isBlank()) null else ({
                                IconButton({ Telecom.call(ctx, c.number) }) { Icon(Icons.Filled.Call, stringResource(R.string.call) + " " + (c.name ?: c.number)) }
                            }))
                    } })
                }
            }
            VSpace(80.dp)
        }
        ExtendedFloatingActionButton(
            onClick = { onDial("") },
            icon = { Icon(Icons.Filled.Dialpad, stringResource(R.string.call_keypad)) }, text = { Text(stringResource(R.string.call_keypad)) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }
    picked?.let { c -> CallSheet(core, c, onChat) { picked = null } }
}

/** Recordings and transcripts together, newest first. */
private fun saved(ctx: Context, onTranscript: (String) -> Unit): List<Saved> {
    val rec = Recordings.list(ctx).map { r ->
        Saved(Icons.Filled.Mic, r.name.removeSuffix(".m4a"), "%d:%02d · %d KB".format(r.durationMs / 60000, (r.durationMs / 1000) % 60, r.size / 1024), r.date,
            open = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(r.uri, "audio/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) } },
            share = { runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("audio/mp4")
                .putExtra(Intent.EXTRA_STREAM, r.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), ctx.getString(R.string.share_recording))) } })
    }
    val text = Transcripts.all(ctx).map { t ->
        Saved(Icons.Filled.Subtitles, t.who.ifBlank { t.number }, shortTime(t.start) + " · " + ctx.getString(R.string.tx_lines, t.lines.size), t.start, { onTranscript(t.file.name) }, null)
    }
    return (rec + text).sortedByDescending { it.at }
}

/** What can be done with a call in the list. With two SIMs, one row for each. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CallSheet(core: LinkCore, c: MissedCallLog.Entry, onChat: (String, String) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val sims by core.sims.all.collectAsState()
    val blocked = c.number in core.prefs.blocked
    ModalBottomSheet(onClose) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.page).padding(bottom = Space.page).navigationBarsPadding()) {
            Text(c.name ?: numberText(c.number), style = MaterialTheme.typography.titleLarge)
            if (c.name != null) Text(numberText(c.number), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            VSpace()
            val call = if (sims.size < 2) listOf<@Composable () -> Unit> { GroupRow(Icons.Filled.Call, stringResource(R.string.call), null, Tint.Green, { onClose(); Telecom.call(ctx, c.number) }, opens = false) }
                else sims.map<_, @Composable () -> Unit> { s -> { GroupRow(Icons.Filled.Call, stringResource(R.string.call), s.label, Tint.Green, { onClose(); Telecom.call(ctx, c.number, s.slot) }, opens = false) } }
            Group(null, call + rows(
                { GroupRow(Icons.AutoMirrored.Filled.Message, stringResource(R.string.message), null, Tint.Purple, { onClose(); onChat(MessageStore.keyOf(c.number), c.number) }) },
                { GroupRow(Icons.Filled.Block, stringResource(if (blocked) R.string.unblock else R.string.block), null, Tint.Amber, {
                    onClose(); core.prefs.blocked = if (blocked) core.prefs.blocked - c.number else core.prefs.blocked + c.number; core.blockRulesChanged()
                }, opens = false) },
            ))
        }
    }
}

@Composable
private fun Empty(icon: ImageVector, text: Int) = Column(Modifier.fillMaxWidth().padding(top = 96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Icon(icon, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.outlineVariant)
    VSpace(12.dp)
    Text(stringResource(text), color = MaterialTheme.colorScheme.onSurfaceVariant)
}
