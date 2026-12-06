package io.github.simbridge.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.simbridge.AdblockApi
import io.github.simbridge.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

/**
 * Block lists: one-tap protection levels and categories (beyond Pi-hole), your lists with switches
 * and counts, add any list by address, and the "update gravity" run with its live log.
 */
@Composable
internal fun AdbListsTab(api: AdblockApi) {
    var lists by remember { mutableStateOf(emptyList<AdblockApi.AdList>()) }
    var suggested by remember { mutableStateOf(emptyList<AdblockApi.Suggested>()) }
    var gravity by remember { mutableStateOf<AdblockApi.Gravity?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var address by remember { mutableStateOf("") }
    var comment by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<AdblockApi.AdList?>(null) }
    val scope = rememberCoroutineScope()
    val nf = remember { NumberFormat.getIntegerInstance() }
    val df = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }

    fun act(block: suspend () -> Unit) = scope.launch {
        runCatching { block() }.onFailure { error = it.message }.onSuccess { error = null }
        reload++
    }
    LaunchedEffect(api, reload) {
        runCatching { lists = api.lists(); if (suggested.isEmpty()) suggested = api.suggestedLists(); gravity = api.gravity() }
            .onFailure { error = it.message }
    }
    // While lists download, follow the progress and refresh the counts at the end.
    LaunchedEffect(gravity?.running) {
        while (gravity?.running == true) {
            delay(1_500)
            runCatching { gravity = api.gravity(); if (gravity?.running == false) lists = api.lists() }
        }
    }
    val have = lists.map { it.address }.toSet()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "levels") {
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.abd_li_levels), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.abd_li_levels_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    suggested.forEach { s ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(s.comment, style = MaterialTheme.typography.bodyMedium)
                                Text(s.size, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            val existing = lists.firstOrNull { it.address == s.address }
                            Switch(existing?.enabled == true, { on ->
                                act {
                                    if (existing == null) api.addList(s.address, s.comment) else api.setList(existing.id, enabled = on)
                                    gravity = api.updateGravity()
                                }
                            })
                        }
                    }
                }
            }
        }
        item(key = "gravity") {
            ElevatedCard(Modifier.fillMaxWidth().animateContentSize()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.abd_li_update), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.abd_li_update_hint), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        FilledTonalButton({ act { gravity = api.updateGravity() } }, enabled = gravity?.running != true) {
                            Text(stringResource(R.string.abd_li_update_now))
                        }
                    }
                    AnimatedVisibility(gravity?.running == true) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    gravity?.log?.takeIf { it.isNotEmpty() }?.let { log ->
                        Box(Modifier.fillMaxWidth().heightIn(max = 160.dp)) {
                            Text(log.takeLast(8).joinToString("\n"), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
        }
        error?.let { e -> item(key = "error") { Text(e, color = MaterialTheme.colorScheme.error) } }
        item(key = "mine") { Text(stringResource(R.string.abd_li_mine, lists.size), style = MaterialTheme.typography.titleSmall) }
        items(lists, key = { it.id }) { l ->
            ElevatedCard(Modifier.fillMaxWidth().animateItem()) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(l.comment.ifBlank { l.address }, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(l.address, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(l.enabled, { on -> act { api.setList(l.id, enabled = on); gravity = api.updateGravity() } })
                        IconButton({ deleting = l }) { Icon(Icons.Filled.Delete, stringResource(R.string.abd_delete)) }
                    }
                    val status = when (l.status) {
                        "ok" -> stringResource(R.string.abd_li_status_ok, nf.format(l.domains), if (l.updated > 0) df.format(Date(l.updated * 1000)) else "–")
                        "failed" -> stringResource(R.string.abd_li_status_failed, l.error.orEmpty())
                        "updating" -> stringResource(R.string.abd_li_status_updating)
                        else -> stringResource(R.string.abd_li_status_never)
                    }
                    Text(status, style = MaterialTheme.typography.labelSmall,
                        color = if (l.status == "failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item(key = "add") {
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.abd_li_add), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.abd_li_add_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.abd_li_address)) }, placeholder = { Text("https://…") })
                    OutlinedTextField(comment, { comment = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.abd_li_comment)) })
                    FilledTonalButton({
                        val a = address.trim(); val c = comment.trim()
                        act { api.addList(a, c); address = ""; comment = ""; gravity = api.updateGravity() }
                    }, enabled = address.trim().startsWith("http") && address.trim() !in have) { Text(stringResource(R.string.abd_add)) }
                }
            }
        }
    }

    deleting?.let { l ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.abd_li_delete_q)) },
            text = { Text(l.comment.ifBlank { l.address }) },
            confirmButton = { TextButton({ deleting = null; act { api.deleteList(l.id) } }) { Text(stringResource(R.string.abd_delete)) } },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.abd_cancel)) } },
        )
    }
}
