package io.github.simbridge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import io.github.simbridge.AdblockApi
import io.github.simbridge.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** Clients (hotspot devices) tab, refreshed every 10 seconds. */
@Composable
internal fun AdbClientsTab(api: AdblockApi) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var list by remember { mutableStateOf(emptyList<AdblockApi.Client>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var renameClient by remember { mutableStateOf<AdblockApi.Client?>(null) }

    LaunchedEffect(api) {
        while (true) {
            runCatching {
                list = api.clients()
                error = null
            }.onFailure { error = it.message }
            delay(10_000)
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(stringResource(R.string.abd_cl_note), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (error != null) {
            item { Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
        if (list.isEmpty() && error == null) {
            item {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.abd_cl_empty), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        items(list, key = { it.mac }) { c ->
            ElevatedCard(Modifier.fillMaxWidth().animateItem()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(CircleShape)
                            .background(if (c.online) AdbColors.Allowed else AdbColors.Neutral))
                        Spacer(Modifier.width(10.dp))
                        Text(nameOf(c), style = MaterialTheme.typography.titleSmall)
                    }
                    DetailLine(stringResource(R.string.abd_cl_ip), c.ip)
                    DetailLine(stringResource(R.string.abd_cl_mac), c.mac)
                    if (c.hostname.isNotBlank()) DetailLine(stringResource(R.string.abd_cl_hostname), c.hostname)
                    if (c.firstSeen > 0) DetailLine(stringResource(R.string.abd_cl_first), fmtTime(c.firstSeen))
                    if (c.lastSeen > 0) DetailLine(stringResource(R.string.abd_cl_last), fmtTime(c.lastSeen))
                    DetailLine(stringResource(R.string.abd_cl_queries), c.queries.toString())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        IconButton(onClick = { renameClient = c }) {
                            Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.abd_cl_rename))
                        }
                    }
                }
            }
        }
    }

    renameClient?.let { client ->
        var text by remember(client.mac) { mutableStateOf(
            client.name.ifBlank { client.hostname.ifBlank { client.mac } }
        ) }
        AlertDialog(
            onDismissRequest = { /* prevent dismiss */ },
            title = { Text(stringResource(R.string.abd_cl_rename)) },
            text = {
                OutlinedTextField(value = text, onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
            },
            confirmButton = {
                FilledTonalButton(onClick = {
                    renameClient = null
                    scope.launch {
                        runCatching { api.nameClient(client.mac, text) }
                    }
                }) {
                    Text(stringResource(R.string.abd_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { renameClient = null }) {
                    Text(stringResource(R.string.abd_cancel))
                }
            }
        )
    }
}

private fun nameOf(c: AdblockApi.Client): String =
    c.name.ifBlank { c.hostname.ifBlank { c.mac } }

private fun fmtTime(sec: Long): String {
    val df = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
    return df.format(Date(sec * 1000))
}

@Composable
private fun DetailLine(label: String, value: String) {
    Text("$label: $value", style = MaterialTheme.typography.bodySmall)
}
