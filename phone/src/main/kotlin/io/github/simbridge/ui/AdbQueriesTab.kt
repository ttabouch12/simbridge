package io.github.simbridge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.simbridge.AdblockApi
import io.github.simbridge.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class QFilter { ALL, BLOCKED, ALLOWED, CACHED }

/** Live query log: search, filters, colour by outcome; tap a row to allow or block that site. */
@Composable
internal fun AdbQueriesTab(api: AdblockApi) {
    var rows by remember { mutableStateOf(emptyList<AdblockApi.Query>()) }
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(QFilter.ALL) }
    var live by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<AdblockApi.Query?>(null) }
    var done by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(api, search, filter, live, reload) {
        delay(if (search.isEmpty()) 0 else 350)
        while (true) {
            runCatching {
                val st = when (filter) { QFilter.CACHED -> "CACHE"; else -> null }
                val got = api.queries(300, domain = search.trim().ifEmpty { null }, status = st)
                rows = when (filter) {
                    QFilter.BLOCKED -> got.filter { it.blocked }
                    QFilter.ALLOWED -> got.filter { !it.blocked }
                    else -> got
                }
                error = null
            }.onFailure { error = it.message }
            if (!live) break
            delay(3_000)
        }
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            singleLine = true, label = { Text(stringResource(R.string.abd_q_search)) })
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            QFilter.entries.forEach { f ->
                FilterChip(filter == f, { filter = f }, { Text(stringResource(when (f) {
                    QFilter.ALL -> R.string.abd_q_all; QFilter.BLOCKED -> R.string.abd_q_blocked
                    QFilter.ALLOWED -> R.string.abd_q_allowed; QFilter.CACHED -> R.string.abd_q_cached
                })) })
            }
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.abd_q_live), style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.width(6.dp))
            Switch(live, { live = it })
        }
        error?.let { Text(it, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error) }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (rows.isEmpty()) item { Text(stringResource(R.string.abd_q_empty), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(rows, key = { it.id }) { q -> QueryRow(q, Modifier.animateItem()) { open = q } }
        }
    }

    open?.let { q ->
        AlertDialog(
            onDismissRequest = { open = null; done = null },
            title = { Text(q.domain, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.abd_q_detail, statusLabel(q.status), q.type, q.client, q.reply, q.replyMs))
                    done?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                }
            },
            confirmButton = {
                TextButton({
                    scope.launch {
                        done = runCatching { if (q.blocked) api.allow(q.domain) else api.deny(q.domain); "✓" }.getOrElse { it.message }
                        reload++
                    }
                }) { Text(stringResource(if (q.blocked) R.string.abd_q_allow else R.string.abd_q_block)) }
            },
            dismissButton = { TextButton({ open = null; done = null }) { Text(stringResource(R.string.abd_close)) } },
        )
    }
}

private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

@Composable
private fun QueryRow(q: AdblockApi.Query, modifier: Modifier, onClick: () -> Unit) {
    val color = when {
        q.blocked -> AdbColors.Blocked
        q.status == "CACHE" -> AdbColors.Cached
        q.status == "FAILED" -> AdbColors.Neutral
        else -> AdbColors.Allowed
    }
    Surface(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick),
        tonalElevation = 1.dp, shape = RoundedCornerShape(12.dp)) {
        Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(color))
            Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(q.domain, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (q.blocked) FontWeight.SemiBold else FontWeight.Normal)
                Text("${timeFmt.format(Date((q.time * 1000).toLong()))} · ${q.type} · ${statusLabel(q.status)} · ${q.client}",
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = color)
            }
        }
    }
}

@Composable
internal fun statusLabel(status: String): String = stringResource(when (status) {
    "GRAVITY" -> R.string.abd_st_gravity
    "GRAVITY_CNAME" -> R.string.abd_st_cname
    "DENYLIST" -> R.string.abd_st_deny
    "REGEX" -> R.string.abd_st_regex
    "CACHE" -> R.string.abd_st_cache
    "ALLOWLIST" -> R.string.abd_st_allow
    "LOCAL" -> R.string.abd_st_local
    "SPECIAL" -> R.string.abd_st_special
    "FAILED" -> R.string.abd_st_failed
    else -> R.string.abd_st_forwarded
})
