package io.github.sparkcyf.voicesipagent.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.sparkcyf.voicesipagent.app.ui.Group
import io.github.sparkcyf.voicesipagent.app.ui.GroupRow
import io.github.sparkcyf.voicesipagent.app.ui.PageScaffold
import io.github.sparkcyf.voicesipagent.app.ui.SwitchRow
import io.github.sparkcyf.voicesipagent.app.ui.Tint
import java.net.Inet4Address
import java.net.NetworkInterface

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

/** Main phones > Another SIP app: the address, a setup code for Linphone and others, and plain SIP. */
@Composable
fun SipAppsPage(rt: GatewayRuntime, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val cur by rt.settingsFlow.collectAsState()
    var plain by remember { mutableStateOf(rt.pairing.legacyUdp) }
    var account by remember { mutableStateOf<SipAppProvisioning.Account?>(null) }
    // Each linked app has its own account; "remove" cuts them all off without touching the pairing.
    var linked by remember { mutableIntStateOf(rt.sipApps.all().size) }
    LaunchedEffect(account) { linked = rt.sipApps.all().size }
    val addresses = remember { localAddresses() }
    val paired = cur.registrarPassword.isNotEmpty()
    PageScaffold(stringResource(R.string.other_sip_app), onBack) {
        Group(rows = listOfNotNull(
            { GroupRow(Icons.Rounded.QrCode2, stringResource(R.string.use_sip_app), if (paired) null else stringResource(R.string.pair_to_start), Tint.Blue, paired,
                onClick = { account = SipAppProvisioning.start(rt, lanAddress() ?: UnknownLanAddress) }) },
            if (linked == 0) null else { { GroupRow(Icons.Rounded.LinkOff, stringResource(R.string.sip_apps_remove, linked), null, Tint.Blue, onClick = {
                rt.sipApps.clear(); linked = 0
                Toast.makeText(ctx, R.string.sip_apps_removed, Toast.LENGTH_LONG).show() }) } },
            { SwitchRow(Icons.Rounded.LockOpen, stringResource(R.string.allow_sip_apps), stringResource(R.string.allow_sip_apps_details), plain, Tint.Blue) { plain = it; rt.setLegacyUdp(it) } },
        ))
        Group(stringResource(R.string.connect_to), if (addresses.isEmpty()) listOf(
            { GroupRow(Icons.Rounded.WifiOff, stringResource(R.string.no_network), stringResource(R.string.no_network_details), Tint.Blue) },
        ) else addresses.map { (label, ip) ->
            { GroupRow(when (label) { R.string.phone_hotspot -> Icons.Rounded.WifiTethering; R.string.usb_tether -> Icons.Rounded.Usb; else -> Icons.Rounded.Wifi },
                stringResource(label), "$ip:${cur.localSipPort}", Tint.Blue, trailing = {
                    IconButton({ copy(ctx, "sip:$ip:${cur.localSipPort};transport=udp") }) { Icon(Icons.Rounded.ContentCopy, stringResource(R.string.copy)) }
                }) }
        })
    }
    account?.let { a ->
        val bmp = remember(a.url) { qrBitmap(a.url, 720) }
        AlertDialog(
            onDismissRequest = { account = null },
            title = { Text(stringResource(R.string.other_sip_app)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.linphone_instructions))
                    Image(bmp.asImageBitmap(), stringResource(R.string.linphone_code), Modifier.size(220.dp).clip(RoundedCornerShape(12.dp)))
                    val host = if (a.host == UnknownLanAddress) stringResource(R.string.this_phone_ip) else a.host
                    Text(stringResource(R.string.sip_details, host, a.port, a.user, a.password) + stringResource(R.string.sip_encryption))
                    Text(stringResource(R.string.iphone_background))
                }
            },
            confirmButton = { TextButton({ account = null }) { Text(stringResource(R.string.done)) } },
        )
    }
}

/** This phone's address on Wi-Fi or its hotspot (what other devices on the LAN reach). */
private fun lanAddress(): String? = runCatching {
    NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback && listOf("rmnet", "ccmni", "dummy", "v4-").none { p -> it.name.startsWith(p) } }
        .flatMap { it.inetAddresses.toList() }
        .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
}.getOrNull()

internal fun qrBitmap(text: String, size: Int): Bitmap {
    val m = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, size, size,
        mapOf(com.google.zxing.EncodeHintType.MARGIN to 1))
    val px = IntArray(size * size) { i -> if (m.get(i % size, i / size)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
}

internal fun copy(ctx: Context, text: String) =
    ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("gateway", text))
