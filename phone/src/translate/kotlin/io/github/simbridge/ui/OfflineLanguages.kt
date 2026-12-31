package io.github.simbridge.ui

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.simbridge.Langs
import io.github.simbridge.OfflineTranslate
import io.github.simbridge.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The offline translation languages: what is missing for [a] and [b], the download, and what is on this phone. */
@Composable
internal fun OfflineLanguages(a: String, b: String) {
    val ctx = LocalContext.current
    if (!OfflineTranslate.available) {
        Text(stringResource(R.string.offline_unsupported), style = MaterialTheme.typography.bodySmall)
        return
    }
    val progress by OfflineTranslate.progress.collectAsState()
    val changed by OfflineTranslate.changed.collectAsState()
    val missing by produceState<Long?>(null, a, b, changed, progress == null) { value = withContext(Dispatchers.IO) { OfflineTranslate.missing(ctx, a, b) } }
    val here by produceState(emptyList<Pair<String, Long>>(), changed) { value = withContext(Dispatchers.IO) { OfflineTranslate.languages(ctx) } }
    fun size(n: Long) = Formatter.formatShortFileSize(ctx, n)

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val p = progress
        if (p != null && p.error == null) {
            LinearProgressIndicator({ if (p.total > 0) p.done.toFloat() / p.total else 0f }, Modifier.fillMaxWidth())
            Text(stringResource(R.string.offline_progress, size(p.done), size(p.total)), style = MaterialTheme.typography.bodySmall)
        } else {
            if (p?.error != null) Text(stringResource(R.string.offline_failed, p.error), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            val m = missing
            if (m != null && m > 0) TextButton({ OfflineTranslate.prepare(ctx, a, b) }) { Text(stringResource(R.string.offline_get, size(m))) }
        }
        here.forEach { (lang, bytes) ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${Langs.label(lang)} · ${size(bytes)}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton({ OfflineTranslate.delete(ctx, lang) }) { Text(stringResource(R.string.offline_delete)) }
            }
        }
    }
}