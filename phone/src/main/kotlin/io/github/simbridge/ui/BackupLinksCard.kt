package io.github.simbridge.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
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
            if (bt) BtSteps(st?.risks?.btAddr.orEmpty(), st?.risks?.btName.orEmpty(), shared = st?.btBackup == true)
        }
    }
}

/**
 * Guided Bluetooth backup setup: pair with the SIM phone in one tap (its address comes from the
 * SIM phone), then turn on Internet access, which Android only lets the user do in Settings.
 * Each step shows a tick once done, checked every few seconds.
 */
@android.annotation.SuppressLint("MissingPermission")
@Composable
private fun BtSteps(addr: String, name: String, shared: Boolean) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(android.os.Build.VERSION.SDK_INT < 31 ||
        ctx.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted = it }
    var paired by remember { mutableStateOf(false) }
    var internet by remember { mutableStateOf(false) }
    val adapter = remember { ctx.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter }
    androidx.compose.runtime.LaunchedEffect(addr, granted) {
        while (granted && addr.isNotEmpty() && adapter != null) {
            paired = runCatching { adapter.bondedDevices.any { it.address.equals(addr, true) } }.getOrDefault(false)
            // PAN (5) is hidden as a constant, but its proxy answers the public BluetoothProfile calls.
            adapter.getProfileProxy(ctx, object : android.bluetooth.BluetoothProfile.ServiceListener {
                override fun onServiceConnected(p: Int, proxy: android.bluetooth.BluetoothProfile) {
                    internet = runCatching { proxy.connectedDevices.any { it.address.equals(addr, true) } }.getOrDefault(false)
                    adapter.closeProfileProxy(p, proxy)
                }
                override fun onServiceDisconnected(p: Int) = Unit
            }, 5)
            kotlinx.coroutines.delay(3000)
        }
    }
    val label = name.ifBlank { stringResource(R.string.bt_sim_phone) }
    Column(Modifier.padding(top = 8.dp)) {
        BtStep(shared, stringResource(R.string.bt_step_share), null) {}
        BtStep(paired, stringResource(R.string.bt_step_pair, label), stringResource(R.string.bt_pair_now)) {
            when {
                !granted -> ask.launch(android.Manifest.permission.BLUETOOTH_CONNECT)
                addr.isEmpty() || adapter == null -> runCatching { ctx.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                else -> {
                    runCatching { adapter.getRemoteDevice(addr).createBond() }
                    android.widget.Toast.makeText(ctx, R.string.bt_pair_toast, android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
        BtStep(internet, stringResource(R.string.bt_step_internet, label), stringResource(R.string.bt_open_settings)) {
            runCatching { ctx.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            android.widget.Toast.makeText(ctx, ctx.getString(R.string.bt_internet_toast, label), android.widget.Toast.LENGTH_LONG).show()
        }
        if (shared && paired && internet) Text(stringResource(R.string.bt_ready), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun BtStep(done: Boolean, title: String, action: String?, onAction: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
        androidx.compose.material3.Icon(if (done) androidx.compose.material.icons.Icons.Filled.CheckCircle else androidx.compose.material.icons.Icons.Filled.RadioButtonUnchecked,
            null, tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(start = 10.dp))
        if (!done && action != null) TextButton(onAction) { Text(action) }
    }
}
