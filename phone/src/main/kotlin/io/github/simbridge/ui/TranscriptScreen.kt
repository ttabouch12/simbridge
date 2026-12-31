package io.github.simbridge.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.simbridge.Caption
import io.github.simbridge.R
import io.github.simbridge.Transcript
import io.github.simbridge.Transcripts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What was said in one translated call, as a conversation. [name]: its file. */
@Composable
fun TranscriptScreen(name: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val t by produceState<Transcript?>(null, name) { value = withContext(Dispatchers.IO) { Transcripts.all(ctx).firstOrNull { it.file.name == name } } }
    val me = stringResource(R.string.tx_me)
    val them = stringResource(R.string.tx_them)
    PageScaffold(t?.who?.ifBlank { null } ?: t?.number ?: "", onBack, actions = {
        IconButton({ t?.let {
            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Transcripts.text(it, me, them)), null))
        } }) { Icon(Icons.Filled.Share, stringResource(R.string.share)) }
        IconButton({ t?.let { Transcripts.delete(it) }; onBack() }) { Icon(Icons.Filled.Delete, stringResource(R.string.delete)) }
    }) {
        t?.lines?.forEach { c -> Line(c, if (c.fromCaller) them else me) }
    }
}

@Composable
private fun Line(c: Caption, who: String) {
    val mine = !c.fromCaller
    // Every text uses the full-contrast "on" color of its bubble, so it stays readable in light, dark and black themes.
    val cs = MaterialTheme.colorScheme
    val bg = if (mine) cs.primaryContainer else cs.surfaceContainerHighest
    val fg = if (mine) cs.onPrimaryContainer else cs.onSurface
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(Modifier.widthIn(max = 520.dp).background(bg, RoundedCornerShape(20.dp)).padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(who, style = MaterialTheme.typography.labelMedium, color = fg, fontWeight = FontWeight.Bold)
            Text(c.heard, style = MaterialTheme.typography.bodyLarge, color = fg)
            c.translated?.takeIf { it.isNotBlank() }?.let {
                HorizontalDivider(Modifier.padding(vertical = 6.dp), color = fg.copy(alpha = 0.25f))
                Text(it, style = MaterialTheme.typography.bodyLarge, color = fg, fontWeight = FontWeight.Medium)
            }
        }
    }
}
