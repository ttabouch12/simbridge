package io.github.sparkcyf.voicesipagent.app

import androidx.compose.ui.res.stringResource
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PhoneForwarded
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import android.widget.Toast
import android.graphics.Bitmap
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.Checkbox
import androidx.compose.material.icons.rounded.MobileOff
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sparkcyf.voicesipagent.privileged.ShizukuConnector
import kotlinx.coroutines.delay
import io.github.sparkcyf.voicesipagent.app.ui.FlatCard
import io.github.sparkcyf.voicesipagent.app.ui.Status
import java.net.Inet4Address
import java.net.NetworkInterface

internal val Good = Color(0xFF1E8E3E)
private val Bad = Color(0xFFD93025)
private val Warn = Color(0xFFF29900)
private const val UnknownLanAddress = "this phone's IP"

@Composable
fun GatewayTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme: ColorScheme = when {
        Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(ctx)
        Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(ctx)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

/** IPv4 addresses the main phone can register to, labelled by interface type. */
internal fun localAddresses(): List<Pair<Int, String>> = runCatching {
    NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }.flatMap { nif ->
        nif.inetAddresses.toList().filterIsInstance<Inet4Address>().map { addr ->
            val n = nif.name
            val label = when {
                n.startsWith("wlan") -> R.string.home_wifi
                n.startsWith("swlan") || n.startsWith("ap") || n.startsWith("wigig") -> R.string.phone_hotspot
                n.startsWith("rndis") || n.startsWith("usb") -> R.string.usb_tether
                else -> null
            }
            label?.let { it to addr.hostAddress.orEmpty() }
        }.filterNotNull()
    }
}.getOrDefault(emptyList())

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun HeroCard(h: HealthState, takeover: Boolean, fix: Pair<String, () -> Unit>?, pills: @Composable () -> Unit) {
    val ok = takeover && h.cellularReady && h.sip.ready
    val (title, sub) = when {
        !takeover -> stringResource(R.string.forwarding_off) to stringResource(R.string.calls_stay)
        ok -> stringResource(R.string.forwarding_to_main) to stringResource(R.string.forwarding_to_main_details)
        !h.sip.ready -> stringResource(R.string.main_not_connected) to stringResource(R.string.open_simbridge)
        h.shizuku != ShizukuConnector.State.CONNECTED -> stringResource(R.string.shizuku_not_running) to stringResource(R.string.shizuku_needed)
        else -> stringResource(R.string.setting_up) to h.readinessDetail
    }
    val tint = if (ok) Status.ok() else if (!takeover) MaterialTheme.colorScheme.outline else Status.bad()
    androidx.compose.material3.Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(tint.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                    Icon(if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline, null, tint = tint, modifier = Modifier.size(34.dp))
                }
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (h.session != null) Text(stringResource(R.string.call_in_progress), color = Status.ok(), style = MaterialTheme.typography.labelLarge)
                }
            }
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { pills() }
            fix?.let { (label, action) -> Button(action, Modifier.fillMaxWidth()) { Text(label) } }
        }
    }
}

@Composable
internal fun GroupCard(title: String, content: @Composable () -> Unit) {
    FlatCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 4.dp))
            content()
        }
    }
}

@Composable
private fun StatusRow(icon: ImageVector, title: String, detail: String, ok: Boolean, neutralWhenOk: Boolean = false) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        headlineContent = { Text(title) },
        supportingContent = { Text(detail) },
        trailingContent = {
            if (!(ok && neutralWhenOk)) Box(Modifier.size(10.dp).clip(CircleShape).background(if (ok) Good else Bad))
        },
    )
}

@Composable
internal fun NetworkCard(addresses: List<Pair<Int, String>>, port: Int) {
    val ctx = LocalContext.current
    GroupCard(stringResource(R.string.connect_to)) {
        if (addresses.isEmpty()) {
            StatusRow(Icons.Rounded.Wifi, stringResource(R.string.no_network), stringResource(R.string.no_network_details), false)
        }
        addresses.forEach { (label, ip) ->
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                leadingContent = { Icon(if (label == R.string.phone_hotspot) Icons.Rounded.WifiTethering else Icons.Rounded.Wifi, null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                headlineContent = { Text(stringResource(label)) },
                supportingContent = { Text("$ip:$port", fontFamily = FontFamily.Monospace) },
                trailingContent = {
                    IconButton(onClick = {
                        ctx.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText("gateway", "sip:$ip:$port;transport=udp"))
                    }) { Icon(Icons.Rounded.ContentCopy, stringResource(R.string.copy)) }
                },
            )
        }
    }
}

/** Advanced: let other SIP apps (Linphone…) register, with the details and a setup code. */
@Composable
internal fun SipAppsCard(rt: GatewayRuntime, current: String) {
    var legacy by remember { mutableStateOf(rt.pairing.legacyUdp) }
    var sipApp by remember { mutableStateOf<SipAppProvisioning.Account?>(null) }
    GroupCard(stringResource(R.string.other_sip_app)) {
        TextButton(onClick = { sipApp = SipAppProvisioning.start(rt, lanAddress() ?: UnknownLanAddress) },
            enabled = current.isNotEmpty(), modifier = Modifier.padding(horizontal = 12.dp)) {
            Text(stringResource(R.string.use_sip_app))
        }
        // Each linked app has its own account; this cuts them all off without touching the pairing.
        var linked by remember { mutableStateOf(rt.sipApps.all().size) }
        LaunchedEffect(sipApp) { linked = rt.sipApps.all().size }
        if (linked > 0) {
            val ctx = LocalContext.current
            TextButton(onClick = {
                rt.sipApps.clear(); linked = 0
                android.widget.Toast.makeText(ctx, ctx.getString(R.string.sip_apps_removed), android.widget.Toast.LENGTH_LONG).show()
            }, modifier = Modifier.padding(horizontal = 12.dp)) {
                Text(stringResource(R.string.sip_apps_remove, linked))
            }
        }
        ListItem(
            modifier = Modifier.clickable { legacy = !legacy; rt.setLegacyUdp(legacy) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = { Icon(Icons.Rounded.Warning, null, tint = if (legacy) Warn else MaterialTheme.colorScheme.onSurfaceVariant) },
            headlineContent = { Text(stringResource(R.string.allow_sip_apps)) },
            supportingContent = { Text(stringResource(R.string.allow_sip_apps_details)) },
            trailingContent = { Switch(legacy, { legacy = it; rt.setLegacyUdp(it) }) },
        )
    }
    sipApp?.let { a ->
        val bmp = remember(a.url) { qrBitmap(a.url, 720) }
        AlertDialog(
            onDismissRequest = { sipApp = null },
            title = { Text(stringResource(R.string.other_sip_app)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.linphone_instructions),
                        style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    Image(bmp.asImageBitmap(), stringResource(R.string.linphone_code), Modifier.size(220.dp).clip(RoundedCornerShape(12.dp)))
                    Spacer(Modifier.height(8.dp))
                    val host = if (a.host == UnknownLanAddress) stringResource(R.string.this_phone_ip) else a.host
                    Text(stringResource(R.string.sip_details, host, a.port, a.user, a.password) +
                        stringResource(R.string.sip_encryption),
                        style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.iphone_background),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = { TextButton({ sipApp = null }) { Text(stringResource(R.string.done)) } },
        )
    }
}

/** This phone's address on Wi-Fi or its hotspot (what other devices on the LAN reach). */
private fun lanAddress(): String? = runCatching {
    java.net.NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback && listOf("rmnet", "ccmni", "dummy", "v4-").none { p -> it.name.startsWith(p) } }
        .flatMap { it.inetAddresses.toList() }
        .firstOrNull { it is java.net.Inet4Address && it.isSiteLocalAddress }?.hostAddress
}.getOrNull()

internal fun qrBitmap(text: String, size: Int): Bitmap {
    val m = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, size, size,
        mapOf(com.google.zxing.EncodeHintType.MARGIN to 1))
    val px = IntArray(size * size) { i -> if (m.get(i % size, i / size)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
}

internal fun copy(ctx: Context, text: String) =
    ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("gateway", text))
