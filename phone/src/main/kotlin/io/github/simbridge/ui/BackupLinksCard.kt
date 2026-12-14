package io.github.simbridge.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.simbridge.LinkCore
import io.github.simbridge.LinkState
import io.github.simbridge.R

/** Settings → Connection: the backup links used when the phones can't meet on normal Wi-Fi. */
@Composable
fun BackupLinksCard(core: LinkCore) {
    val ctx = LocalContext.current
    val link by core.status.collectAsState()
    val st by core.control.status.collectAsState()
    val pending by core.control.pending.collectAsState()
    val online = link.state == LinkState.CONNECTED
    var direct by remember { mutableStateOf(core.prefs.directLink) }
    val bt = pending["bt-backup"] as Boolean? ?: st?.btBackup == true
    val now = if (online) stringResource(R.string.links_now, link.network ?: "") else stringResource(R.string.links_offline)
    Card(Icons.Filled.SettingsEthernet, stringResource(R.string.links_title), now, ok = online) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.direct_title), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.direct_sub), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    st?.directError?.takeIf { direct && it.isNotBlank() }?.let {
                        Text(stringResource(R.string.direct_error, it), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error)
                    }
                }
                Switch(direct, { direct = it; core.setDirectLink(it) })
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.bt_backup), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.bt_sub), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(bt, { core.control.control("bt-backup", it) }, enabled = online)
            }
            if (bt) TextButton({
                runCatching { ctx.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.bt_pair_how)) }
        }
    }
}
