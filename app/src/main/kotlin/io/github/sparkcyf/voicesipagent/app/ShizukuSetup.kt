package io.github.sparkcyf.voicesipagent.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.sparkcyf.voicesipagent.privileged.ShizukuConnector
import kotlinx.coroutines.delay

/**
 * Starting Shizuku with no computer: Android 11+ pairs wireless debugging on the phone itself,
 * and Shizuku takes the pairing code from its own notification. This walks through it, checking
 * each step live, and ends with the forks' Start on boot so it survives restarts.
 */
private const val SHIZUKU = "moe.shizuku.privileged.api"

private fun Context.wifiUp() = getSystemService(ConnectivityManager::class.java).let { cm ->
    cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
}
private fun Context.devOptions() = Settings.Global.getInt(contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
private fun Context.adbWifi() = runCatching { Settings.Global.getInt(contentResolver, "adb_wifi_enabled", 0) == 1 }.getOrDefault(false)
private fun Context.shizukuVersion() = runCatching { packageManager.getPackageInfo(SHIZUKU, 0).versionName.orEmpty() }.getOrNull()

private fun Context.open(i: Intent) = runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

private fun Context.openWirelessDebugging() {
    // Not a public action; Samsung and AOSP both have this screen. Fall back to Developer options.
    val tries = listOf(
        Intent("android.settings.WIRELESS_DEBUGGING_SETTINGS"),
        Intent().setComponent(ComponentName("com.android.settings", "com.android.settings.Settings\$WirelessDebuggingActivity")),
        Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
    )
    tries.firstOrNull { open(it) }
}

@Composable
fun ShizukuSetupDialog(rt: GatewayRuntime, onDone: () -> Unit) {
    val ctx = rt.app
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1500); tick++ } }
    val h by rt.health.collectAsState()
    @Suppress("UNUSED_EXPRESSION") tick
    val version = ctx.shizukuVersion()
    val running = h.shizuku != ShizukuConnector.State.SHIZUKU_NOT_RUNNING && h.shizuku != ShizukuConnector.State.STOPPED
    val granted = h.shizuku == ShizukuConnector.State.CONNECTED
    val fork = version != null && Regex("thedjchi|next|plus", RegexOption.IGNORE_CASE).containsMatchIn(version)

    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.szs_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(stringResource(R.string.szs_intro), style = MaterialTheme.typography.bodyMedium)
                Step(1, ctx.wifiUp(), stringResource(R.string.szs_wifi), stringResource(R.string.szs_wifi_sub),
                    stringResource(R.string.szs_open_wifi)) { ctx.open(Intent(Settings.ACTION_WIFI_SETTINGS)) }
                Step(2, ctx.devOptions(), stringResource(R.string.szs_dev), stringResource(R.string.szs_dev_sub),
                    stringResource(R.string.szs_open_about)) { ctx.open(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) }
                Step(3, version != null, stringResource(R.string.szs_install), stringResource(R.string.szs_install_sub),
                    stringResource(R.string.szs_download)) { ctx.open(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/thedjchi/Shizuku/releases/latest"))) }
                Step(4, running || ctx.adbWifi(), stringResource(R.string.szs_pair), stringResource(R.string.szs_pair_sub),
                    stringResource(R.string.szs_open_shizuku), stringResource(R.string.szs_open_wd), { ctx.openWirelessDebugging() }) {
                    ctx.packageManager.getLaunchIntentForPackage(SHIZUKU)?.let { ctx.open(it) }
                }
                Step(5, running, stringResource(R.string.szs_start), stringResource(R.string.szs_start_sub),
                    stringResource(R.string.szs_open_shizuku)) { ctx.packageManager.getLaunchIntentForPackage(SHIZUKU)?.let { ctx.open(it) } }
                Step(6, granted, stringResource(R.string.szs_allow), stringResource(R.string.szs_allow_sub),
                    stringResource(R.string.szs_allow_btn)) { rt.shizuku.requestPermission() }
                Step(7, fork, stringResource(R.string.szs_boot), stringResource(R.string.szs_boot_sub),
                    stringResource(R.string.szs_open_shizuku)) { ctx.packageManager.getLaunchIntentForPackage(SHIZUKU)?.let { ctx.open(it) } }
            }
        },
        confirmButton = { TextButton(onDone) { Text(stringResource(if (granted) R.string.szs_done else R.string.close)) } },
    )
}

@Composable
private fun Step(n: Int, done: Boolean, title: String, sub: String, action: String, action2: String? = null,
                 onAction2: (() -> Unit)? = null, onAction: () -> Unit) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(if (done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null,
            tint = if (done) Good else MaterialTheme.colorScheme.outline, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("$n. $title", style = MaterialTheme.typography.titleSmall)
            if (!done) {
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    FilledTonalButton(onAction) { Text(action) }
                    if (action2 != null && onAction2 != null) FilledTonalButton(onAction2) { Text(action2) }
                }
            }
        }
    }
}
