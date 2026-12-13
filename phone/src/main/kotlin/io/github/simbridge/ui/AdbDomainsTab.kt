package io.github.simbridge.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.simbridge.AdblockApi
import io.github.simbridge.R
import kotlinx.coroutines.launch

/** Allow and block rules: exact names, wildcards (a site and all its subdomains) and regexes. */
@Composable
internal fun AdbDomainsTab(api: AdblockApi) {
    var rules by remember { mutableStateOf(emptyList<AdblockApi.Rule>()) }
    var reload by remember { mutableIntStateOf(0) }
    var show by remember { mutableStateOf("all") }
    var text by remember { mutableStateOf("") }
    var comment by remember { mutableStateOf("") }
    var block by remember { mutableStateOf(true) }
    var kind by remember { mutableIntStateOf(1) }   // 0 exact, 1 wildcard, 2 regex
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun act(f: suspend () -> Unit) = scope.launch { runCatching { f() }.onSuccess { error = null }.onFailure { error = it.message }; reload++ }
    LaunchedEffect(api, reload) { runCatching { rules = api.rules() }.onFailure { error = it.message } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "add") {
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.abd_do_add), style = MaterialTheme.typography.titleSmall)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        SegmentedButton(block, { block = true }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.abd_do_block)) }
                        SegmentedButton(!block, { block = false }, SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.abd_do_allow)) }
                    }
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf(R.string.abd_do_exact, R.string.abd_do_wildcard, R.string.abd_do_regex).forEachIndexed { i, r ->
                            SegmentedButton(kind == i, { kind = i }, SegmentedButtonDefaults.itemShape(i, 3)) { Text(stringResource(r)) }
                        }
                    }
                    Text(stringResource(when (kind) { 0 -> R.string.abd_do_exact_hint; 1 -> R.string.abd_do_wildcard_hint; else -> R.string.abd_do_regex_hint }),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(if (kind == 2) R.string.abd_do_pattern else R.string.abd_do_domain)) })
                    OutlinedTextField(comment, { comment = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.abd_li_comment)) })
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    FilledTonalButton({
                        val t = text.trim(); val c = comment.trim(); val type = if (block) "deny" else "allow"
                        act {
                            when (kind) {
                                0 -> api.addRule(t.lowercase(), type, "exact", c)
                                1 -> api.addRule("(\\.|^)" + t.lowercase().removePrefix("*.").replace(".", "\\.") + "$", type, "regex", c)
                                else -> api.addRule(t, type, "regex", c)
                            }
                            text = ""; comment = ""
                        }
                    }, enabled = text.isNotBlank()) { Text(stringResource(R.string.abd_add)) }
                }
            }
        }
        item(key = "filter") {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("all" to R.string.abd_q_all, "deny" to R.string.abd_do_blocked, "allow" to R.string.abd_do_allowed).forEach { (k, r) ->
                    FilterChip(show == k, { show = k }, { Text(stringResource(r) + " (" + rules.count { k == "all" || it.type == k } + ")") })
                }
            }
        }
        val shown = rules.filter { show == "all" || it.type == show }.sortedByDescending { it.added }
        if (shown.isEmpty()) item(key = "empty") { Text(stringResource(R.string.abd_do_empty), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(shown, key = { it.id }) { r ->
            ElevatedCard(Modifier.fillMaxWidth().animateItem()) {
                Row(Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.domain, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            color = if (r.type == "deny") AdbColors.Blocked else AdbColors.Allowed)
                        Text(stringResource(if (r.type == "deny") R.string.abd_do_block else R.string.abd_do_allow) + " · " + r.kind +
                            (if (r.comment.isNotBlank()) " · " + r.comment else ""), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Switch(r.enabled, { on -> act { api.setRule(r, enabled = on) } })
                    IconButton({ act { api.deleteRule(r) } }) { Icon(Icons.Filled.Delete, stringResource(R.string.abd_delete)) }
                }
            }
        }
    }
}
