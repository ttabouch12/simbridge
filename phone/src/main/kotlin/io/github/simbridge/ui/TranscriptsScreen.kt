package io.github.simbridge.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import io.github.simbridge.Transcript
import io.github.simbridge.Transcripts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Saved call transcripts: a list of calls, and one call's lines as a conversation. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TranscriptsScreen(core: LinkCore, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var list by remember { mutableStateOf<List<Transcript>?>(null) }
    var open by remember { mutableStateOf<Transcript?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) { list = withContext(Dispatchers.IO) { Transcripts.all(ctx) } }
    androidx.activity.compose.BackHandler(open != null) { open = null }
    val me = stringResource(R.string.tx_me)
    val them = stringResource(R.string.tx_them)
    val t = open
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(t?.who ?: stringResource(R.string.tx_title)) },
            navigationIcon = { IconButton({ if (t != null) open = null else onBack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            actions = {
                if (t != null) {
                    IconButton({
                        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, Transcripts.text(t, me, them)), null))
                    }) { Icon(Icons.Filled.Share, stringResource(R.string.share)) }
                    IconButton({ Transcripts.delete(t); open = null; reload++ }) { Icon(Icons.Filled.Delete, stringResource(R.string.delete)) }
                }
            })
    }) { pad ->
        Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.TopCenter) {
            if (t == null) {
                val items = list.orEmpty()
                if (list != null && items.isEmpty()) Text(stringResource(R.string.tx_empty), Modifier.padding(32.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(Modifier.fillMaxWidth().widthIn(max = 720.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
                    item {
                        var save by remember { mutableStateOf(core.prefs.saveTranscripts) }
                        Group(rows = listOf {
                            GroupRow(Icons.Filled.Subtitles, stringResource(R.string.tx_save), stringResource(R.string.tx_save_sub), Tint.Green,
                                { save = !save; core.prefs.saveTranscripts = save },
                                trailing = { androidx.compose.material3.Switch(save, { save = it; core.prefs.saveTranscripts = it }) })
                        })
                        androidx.compose.foundation.layout.Spacer(Modifier.padding(8.dp))
                    }
                    item {
                        if (items.isNotEmpty()) Group(rows = items.map<Transcript, @Composable () -> Unit> { x -> {
                            GroupRow(Icons.Filled.Subtitles, x.who.ifBlank { x.number },
                                "${java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(x.start))} · " +
                                    stringResource(R.string.tx_lines, x.lines.size), Tint.Blue, { open = x })
                        } })
                    }
                }
            } else {
                LazyColumn(Modifier.fillMaxWidth().widthIn(max = 720.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(t.lines) { c -> Line(c, if (c.fromCaller) them else me) }
                }
            }
        }
    }
}

@Composable
private fun Line(c: io.github.simbridge.Caption, who: String) {
    val mine = !c.fromCaller
    // Every text uses the full-contrast "on" color of its bubble, so it stays readable in light, dark and black themes.
    val cs = MaterialTheme.colorScheme
    val bg = if (mine) cs.primaryContainer else cs.surfaceContainerHighest
    val fg = if (mine) cs.onPrimaryContainer else cs.onSurface
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(Modifier.widthIn(max = 520.dp)
            .background(bg, RoundedCornerShape(20.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(who, style = MaterialTheme.typography.labelMedium, color = fg, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            Text(c.heard, style = MaterialTheme.typography.bodyLarge, color = fg)
            c.translated?.takeIf { it.isNotBlank() }?.let {
                androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 6.dp), color = fg.copy(alpha = 0.25f))
                Text(it, style = MaterialTheme.typography.bodyLarge, color = fg, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
            }
        }
    }
}
