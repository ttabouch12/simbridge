package io.github.simbridge.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.simbridge.BuildConfig
import io.github.simbridge.LinkCore
import io.github.simbridge.LinkState
import io.github.simbridge.MainActivity
import io.github.simbridge.PairedGateway
import io.github.simbridge.R
import io.github.simbridge.Telecom
import io.github.simbridge.WifiLink
import io.github.sparkcyf.voicesipagent.voice.GitHubRelease
import kotlinx.coroutines.delay

private fun qrBitmap(text: String, size: Int): Bitmap {
    val m = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, size, size,
        mapOf(com.google.zxing.EncodeHintType.MARGIN to 1))
    val px = IntArray(size * size) { i -> if (m.get(i % size, i / size)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Buttons(vararg b: Pair<Int, () -> Unit>) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    b.forEachIndexed { i, (label, act) ->
        if (i == 0) Button(act) { Text(stringResource(label)) } else FilledTonalButton(act) { Text(stringResource(label)) }
    }
}

/**
 * The first-time guide of the main phone: the app for the SIM phone, permissions, pairing, then
 * what calls need on this phone and a test call. Each step is checked live.
 */
@Composable
fun SetupGuide(core: LinkCore, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1500); tick++ } }
    val link by core.status.collectAsState()
    var installed by rememberSaveable { mutableStateOf(false) }
    var tested by rememberSaveable { mutableStateOf(false) }
    var rang by rememberSaveable { mutableStateOf(false) }
    var pasting by remember { mutableStateOf(false) }
    var pasted by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<PairedGateway?>(null) }
    fun open(i: Intent) { runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    val appPage = { action: String -> open(Intent(action, android.net.Uri.parse("package:" + ctx.packageName))) }
    fun has(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    // The two that calls can't do without; the rest are asked for together with them.
    fun allowed() = has(android.Manifest.permission.RECORD_AUDIO) && has(android.Manifest.permission.POST_NOTIFICATIONS)
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        core.contacts.clearCache()
        // Android stops showing the question after two refusals: only the settings page is left.
        if (!allowed()) appPage(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        tick++
    }
    val scan = rememberPairingScanner(onPaste = { pasting = true }) { found = it }

    @Suppress("UNUSED_EXPRESSION") tick
    val paired = core.prefs.paired != null
    val online = link.state == LinkState.CONNECTED
    val steps = listOf(
        GuideStep(stringResource(R.string.sg_gateway), stringResource(R.string.sg_gateway_sub), paired || installed) {
            val url = remember { if (BuildConfig.PLAY) "https://play.google.com/store/apps/details?id=io.github.simbridge.gateway.play" else GitHubRelease.apkUrl("SimBridge-Gateway", BuildConfig.VERSION_NAME) }
            val bmp = remember { qrBitmap(url, 720) }
            Image(bmp.asImageBitmap(), url, Modifier.size(220.dp).clip(RoundedCornerShape(12.dp)))
            Buttons(R.string.sg_installed to { installed = true }, R.string.sg_send to {
                open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), null)) })
        },
        GuideStep(stringResource(R.string.sg_perms), stringResource(R.string.sg_perms_sub), allowed()) {
            Buttons(R.string.chk_allow to { ask.launch(MainActivity.PERMISSIONS.toTypedArray()) })
        },
        GuideStep(stringResource(R.string.sg_wifi), stringResource(R.string.onb_2), online || WifiLink.local(ctx) != null) {
            Buttons(R.string.sg_open_wifi to { open(Intent(Settings.ACTION_WIFI_SETTINGS)) })
        },
        GuideStep(stringResource(R.string.sg_scan), stringResource(R.string.sg_scan_sub), paired) {
            Buttons(R.string.scan_code to scan, R.string.paste_link to { pasting = !pasting })
            if (pasting) OutlinedTextField(pasted, { pasted = it; PairedGateway.parse(it)?.let { g -> found = g } }, Modifier.fillMaxWidth(),
                singleLine = true, label = { Text("simbridge://pair?…") })
        },
        GuideStep(stringResource(R.string.chk_link), link.detail.ifBlank { stringResource(R.string.chk_link_fix) }, online) {
            Buttons(R.string.reconnect to { core.reconnect() })
        },
        GuideStep(stringResource(R.string.chk_account), stringResource(R.string.chk_account_fix) +
            Telecom.turnedOff(ctx).let { if (it.isEmpty()) "" else "\n" + stringResource(R.string.acct_turn_on, it.joinToString(", ")) }, Telecom.turnedOff(ctx).isEmpty()) {
            Buttons(R.string.chk_open to { open(Intent(android.telecom.TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS)) },
                // Tablets and some ROMs don't list SimBridge there (#32).
                R.string.own_calls_title to { Telecom.setOwnCallScreen(ctx, true); tick++ })
        },
        GuideStep(stringResource(R.string.chk_battery), stringResource(R.string.chk_battery_fix),
            ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)) {
            Buttons(R.string.chk_allow to { open(batterySettings(ctx)) })
        },
        GuideStep(stringResource(R.string.sg_test), stringResource(if (tested) R.string.testcall_asked else R.string.sg_test_sub), rang) {
            if (tested) Buttons(R.string.sg_test_ok to { rang = true }, R.string.sg_test_again to { core.control.testCall(10) })
            else Buttons(R.string.sg_test_call to { tested = core.control.testCall(10) })
        },
    )
    if (steps.all { it.done }) Notice(Icons.Filled.CheckCircle, stringResource(R.string.sg_ready), stringResource(R.string.sg_ready_sub),
        stringResource(R.string.done), Status.ok(), onDone)
    else Text(stringResource(R.string.sg_intro), style = MaterialTheme.typography.bodyLarge)
    if (BuildConfig.PLAY && !paired) DemoOffer(core)
    GuideSteps(steps)
    if (paired && !rang) TextButton(onDone, Modifier.fillMaxWidth()) { Text(stringResource(R.string.sg_later)) }
    ConfirmPairing(core, found) { found = null; pasting = false; pasted = "" }
}
