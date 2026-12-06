package io.github.simbridge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import io.github.simbridge.AdblockApi
import io.github.simbridge.R
import kotlinx.coroutines.launch

/** Local DNS (hosts + CNAME) tab. */
@Composable
internal fun AdbLocalDnsTab(api: AdblockApi) {
    var hosts by remember { mutableStateOf(emptyList<AdblockApi.Host>()) }
    var cnames by remember { mutableStateOf(emptyList<AdblockApi.Cname>()) }
    var hostError by remember { mutableStateOf<String?>(null) }
    var cnameError by remember { mutableStateOf<String?>(null) }
    var hostDomain by remember { mutableStateOf("") }
    var hostIp by remember { mutableStateOf("") }
    var cnameDomain by remember { mutableStateOf("") }
    var cnameTarget by remember { mutableStateOf("") }

    LaunchedEffect(api) {
        runCatching { hosts = api.hosts(); cnames = api.cnames(); hostError = null; cnameError = null }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // ---- Hosts section ----
        item {
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.abd_ld_records), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.abd_ld_records_hint), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = hostDomain, onValueChange = { hostDomain = it },
                            modifier = Modifier.weight(1f), singleLine = true,
                            label = { Text(stringResource(R.string.abd_ld_domain)) })
                        OutlinedTextField(value = hostIp, onValueChange = { hostIp = it },
                            modifier = Modifier.weight(1f), singleLine = true,
                            label = { Text(stringResource(R.string.abd_ld_ip)) })
                    }
                    hostError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    FilledTonalButton(onClick = {
                        hostError = null
                        kotlinx.coroutines.GlobalScope.launch {
                            runCatching { api.addHost(hostIp.trim(), hostDomain.trim()) }
                                .onSuccess { hosts = api.hosts() }
                                .onFailure { e -> hostError = e.message }
                            hostDomain = ""
                            hostIp = ""
                        }
                    }) {
                        Text(stringResource(R.string.abd_add))
                    }
                }
            }
        }
        items(hosts, key = { it.domain + it.ip }) { h ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(h.domain, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text("→ ${h.ip}", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                IconButton(onClick = {
                    kotlinx.coroutines.GlobalScope.launch {
                        runCatching { api.deleteHost(h) }
                        hosts = api.hosts()
                    }
                }) {
                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.abd_delete))
                }
            }
        }

        // ---- CNAME section ----
        item {
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.abd_ld_cnames), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.abd_ld_cnames_hint), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = cnameDomain, onValueChange = { cnameDomain = it },
                            modifier = Modifier.weight(1f), singleLine = true,
                            label = { Text(stringResource(R.string.abd_ld_domain)) })
                        OutlinedTextField(value = cnameTarget, onValueChange = { cnameTarget = it },
                            modifier = Modifier.weight(1f), singleLine = true,
                            label = { Text(stringResource(R.string.abd_ld_target)) })
                    }
                    cnameError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    FilledTonalButton(onClick = {
                        cnameError = null
                        kotlinx.coroutines.GlobalScope.launch {
                            runCatching { api.addCname(cnameDomain.trim(), cnameTarget.trim()) }
                                .onSuccess { cnames = api.cnames() }
                                .onFailure { e -> cnameError = e.message }
                            cnameDomain = ""
                            cnameTarget = ""
                        }
                    }) {
                        Text(stringResource(R.string.abd_add))
                    }
                }
            }
        }
        items(cnames, key = { it.domain + it.target }) { c ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(c.domain, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text("→ ${c.target}", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                IconButton(onClick = {
                    kotlinx.coroutines.GlobalScope.launch {
                        runCatching { api.deleteCname(c) }
                        cnames = api.cnames()
                    }
                }) {
                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.abd_delete))
                }
            }
        }
    }
}
