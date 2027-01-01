package io.github.sparkcyf.voicesipagent.app

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import io.github.sparkcyf.voicesipagent.app.ui.Fix
import io.github.sparkcyf.voicesipagent.app.ui.GuideStep
import io.github.sparkcyf.voicesipagent.app.ui.GuideSteps
import io.github.sparkcyf.voicesipagent.app.ui.Notice
import io.github.sparkcyf.voicesipagent.app.ui.PageScaffold
import io.github.sparkcyf.voicesipagent.app.ui.Tint
import io.github.sparkcyf.voicesipagent.privileged.ShizukuConnector
import io.github.sparkcyf.voicesipagent.voice.GitHubRelease
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The first-time guide of the SIM phone: Shizuku without a computer (Android 11+ pairs wireless
 * debugging on the phone itself, and Shizuku takes the pairing code from its own notification),
 * then the app for the main phone and pairing. Each step is checked live.
 */
object SetupGuide {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("setup_guide", Context.MODE_PRIVATE)

    /** Opens by itself until it was closed once; a phone that is already paired doesn't need it. */
    fun wanted(rt: GatewayRuntime) = !flag(rt.app, "closed") && rt.settingsFlow.value.registrarPassword.isEmpty()
    fun close(ctx: Context) = set(ctx, "closed")

    /** Steps this app can't check, confirmed by the user. */
    fun flag(ctx: Context, name: String) = prefs(ctx).getBoolean(name, false)
    fun set(ctx: Context, name: String) = prefs(ctx).edit().putBoolean(name, true).apply()
}

private const val SHIZUKU = "moe.shizuku.privileged.api"

private fun Context.wifiUp() = getSystemService(ConnectivityManager::class.java).let { cm ->
    cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
}
private fun Context.devOptions() = Settings.Global.getInt(contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
private fun Context.adbWifi() = runCatching { Settings.Global.getInt(contentResolver, "adb_wifi_enabled", 0) == 1 }.getOrDefault(false)
internal fun Context.shizukuVersion() = runCatching { packageManager.getPackageInfo(SHIZUKU, 0).versionName.orEmpty() }.getOrNull()

private const val SHIZUKU_REPO = "thedjchi/Shizuku"
/** SHA-256 of the certificate every thedjchi release is signed with. */
private const val SHIZUKU_CERT = "947e81ed49d6cde4006bd64b94ab69e63f50074ce01451d1bf30acb14e591f37"

/** Everything from Google Play in the Play edition, everything from GitHub in the other. */
private const val PLAY_PAGE = "https://play.google.com/store/apps/details?id="

/** The Play edition asks for these itself; in the GitHub edition Shizuku grants them. */
internal val PERMISSIONS = listOf(
    Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_PHONE_NUMBERS,
    Manifest.permission.CALL_PHONE, Manifest.permission.READ_CONTACTS, Manifest.permission.RECEIVE_SMS,
    Manifest.permission.SEND_SMS, Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_MMS,
    Manifest.permission.RECEIVE_WAP_PUSH,
).filter { it != Manifest.permission.POST_NOTIFICATIONS || Build.VERSION.SDK_INT >= 33 }

/** Downloads the latest thedjchi Shizuku and opens the package installer. Throws when it isn't really theirs. */
private fun installShizuku(ctx: Context, onProgress: (Int) -> Unit) {
    val rel = GitHubRelease.latest(SHIZUKU_REPO)
    val apk = File(ctx.cacheDir, "shizuku/shizuku.apk")
    GitHubRelease.download(rel.assets.entries.first { it.key.endsWith(".apk") }.value, apk, onProgress)
    val info = ctx.packageManager.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
    val certs = info?.signingInfo?.apkContentsSigners.orEmpty().map { GitHubRelease.sha256Hex(it.toByteArray()) }
    if (info?.packageName != SHIZUKU || certs != listOf(SHIZUKU_CERT)) { apk.delete(); error("not signed by thedjchi") }
    ctx.startActivity(Intent(Intent.ACTION_VIEW)
        .setDataAndType(FileProvider.getUriForFile(ctx, "${ctx.packageName}.mms", apk), "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
}

internal fun Context.open(i: Intent) = runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
internal fun Context.allowed(p: List<String>) = p.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
internal fun Context.openShizuku() = packageManager.getLaunchIntentForPackage(SHIZUKU)?.let { open(it) } == true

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
private fun Code(text: String) {
    val bmp = remember(text) { qrBitmap(text, 720) }
    Image(bmp.asImageBitmap(), stringResource(R.string.pairing_code), Modifier.size(220.dp).clip(RoundedCornerShape(12.dp)))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Buttons(vararg b: Pair<Int, () -> Unit>) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    b.forEachIndexed { i, (label, act) ->
        if (i == 0) Button(act) { Text(stringResource(label)) } else FilledTonalButton(act) { Text(stringResource(label)) }
    }
}

@Composable
fun SetupGuidePage(rt: GatewayRuntime, onDemo: () -> Unit, onDone: () -> Unit) {
    val ctx = rt.app
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1500); tick++ } }
    val h by rt.health.collectAsState()
    val cur by rt.settingsFlow.collectAsState()
    val scope = rememberCoroutineScope()
    var download by remember { mutableStateOf<Int?>(null) }
    var failed by remember { mutableStateOf(false) }
    val sms = rememberSmsRole(rt)
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        // Android stops showing the question after two refusals: only the settings page is left.
        if (!ctx.allowed(PERMISSIONS)) ctx.open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)))
        rt.runSetup(); tick++
    }

    PageScaffold(stringResource(R.string.sg_title), onBack = null, actions = {
        TextButton(onDone) { Text(stringResource(R.string.sg_later)) }
    }) {
        @Suppress("UNUSED_EXPRESSION") tick
        val version = ctx.shizukuVersion()
        val fork = version != null && Regex("thedjchi", RegexOption.IGNORE_CASE).containsMatchIn(version)
        val allowed = h.shizuku == ShizukuConnector.State.CONNECTED
        val running = h.shizuku != ShizukuConnector.State.SHIZUKU_NOT_RUNNING && h.shizuku != ShizukuConnector.State.STOPPED
        val phone = rt.sipAgent?.phoneAddresses.orEmpty().isNotEmpty()
        val openShizuku = { ctx.openShizuku(); Unit }
        val project = { ctx.open(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/$SHIZUKU_REPO"))); Unit }
        fun confirm(name: String) = { SetupGuide.set(ctx, name); tick++; Unit }

        val steps = listOfNotNull(
            if (!BuildConfig.PLAY) null else GuideStep(stringResource(R.string.sg_perms), stringResource(R.string.sg_perms_sub), ctx.allowed(PERMISSIONS)) {
                Buttons(R.string.sg_perms_btn to { ask.launch(PERMISSIONS.toTypedArray()) })
            },
            GuideStep(stringResource(R.string.szs_wifi), stringResource(R.string.szs_wifi_sub), running || ctx.wifiUp()) {
                Buttons(R.string.szs_open_wifi to { ctx.open(Intent(Settings.ACTION_WIFI_SETTINGS)) })
            },
            GuideStep(stringResource(R.string.szs_install), stringResource(if (BuildConfig.PLAY) R.string.sg_play_shizuku else R.string.sg_install_sub), version != null) {
                val pct = download
                if (failed) Text(stringResource(R.string.sg_install_failed), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                if (pct != null) LinearProgressIndicator({ pct / 100f }, Modifier.fillMaxWidth())
                else if (BuildConfig.PLAY) Buttons(R.string.sg_open_play to { ctx.open(Intent(Intent.ACTION_VIEW, Uri.parse(PLAY_PAGE + SHIZUKU))); Unit })
                else Buttons(R.string.sg_install to {
                    download = 0; failed = false
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { runCatching { installShizuku(ctx) { download = it } } }
                        r.onFailure { AppLog.w("setup: Shizuku download failed: ${it.message}") }
                        failed = r.isFailure; download = null
                    }
                }, R.string.sg_project to project)
            },
            GuideStep(stringResource(R.string.szs_dev), stringResource(R.string.szs_dev_sub), running || ctx.devOptions()) {
                Buttons(R.string.szs_open_about to { ctx.open(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) })
            },
            GuideStep(stringResource(R.string.sg_wd), stringResource(R.string.sg_wd_sub), running || ctx.adbWifi()) {
                Buttons(R.string.szs_open_wd to { ctx.openWirelessDebugging() })
            },
            GuideStep(stringResource(R.string.sg_pair), stringResource(R.string.sg_pair_sub), running) {
                Buttons(R.string.szs_open_shizuku to openShizuku, R.string.szs_open_wd to { ctx.openWirelessDebugging() })
            },
            GuideStep(stringResource(R.string.szs_allow), stringResource(R.string.szs_allow_sub), allowed) {
                Buttons(R.string.szs_allow_btn to { rt.shizuku.requestPermission() })
            },
            GuideStep(stringResource(R.string.szs_boot), stringResource(if (fork) R.string.szs_boot_sub else if (BuildConfig.PLAY) R.string.sg_play_boot else R.string.sg_boot_other), SetupGuide.flag(ctx, "boot")) {
                Buttons(*listOfNotNull(R.string.sg_boot_done to confirm("boot"), R.string.szs_open_shizuku to openShizuku,
                    if (fork || BuildConfig.PLAY) null else R.string.sg_project to project).toTypedArray())
            },
            if (!BuildConfig.PLAY) null else GuideStep(stringResource(R.string.sg_batt), stringResource(R.string.sg_batt_sub),
                ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)) {
                Buttons(R.string.sg_batt_btn to { ctx.open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) })
            },
            GuideStep(stringResource(R.string.mms_group), stringResource(R.string.mms_disabled), MmsGateway.isDefaultSmsApp(ctx) || SetupGuide.flag(ctx, "mms")) {
                Buttons(R.string.make_sms_app to sms, R.string.skip to confirm("mms"))
            },
            GuideStep(stringResource(R.string.sg_main_app), stringResource(R.string.sg_main_app_sub), phone || SetupGuide.flag(ctx, "main_app")) {
                Code(if (BuildConfig.PLAY) PLAY_PAGE + "io.github.simbridge.play" else GitHubRelease.apkUrl("SimBridge", currentVersion(ctx)))
                Buttons(R.string.sg_installed to confirm("main_app"))
            },
            GuideStep(stringResource(R.string.pair_phone), stringResource(R.string.sg_pair_main_sub) + " " + stringResource(R.string.pairing_password), phone) {
                // The first look at this step makes the key the code contains.
                LaunchedEffect(Unit) { if (rt.settingsFlow.value.registrarPassword.isEmpty()) rt.resetPairing() }
                if (cur.registrarPassword.isNotEmpty()) {
                    val uri = remember(cur.registrarPassword) { rt.pairing.pairingUri(cur.registrarPassword) }
                    Code(uri)
                    Buttons(R.string.copy_link to { copy(ctx, uri) })
                }
            },
        )
        if (steps.all { it.done }) Notice(Icons.Rounded.CheckCircle, stringResource(R.string.sg_ready), stringResource(R.string.sg_ready_text),
            tint = Tint.Green, fixes = listOf(Fix(stringResource(R.string.done), onDone)))
        else Text(stringResource(R.string.sg_intro), style = MaterialTheme.typography.bodyLarge)
        if (BuildConfig.PLAY && cur.registrarPassword.isEmpty()) Notice(Icons.Rounded.PlayCircle, stringResource(R.string.demo_offer), stringResource(R.string.demo_about_text),
            tint = Tint.Violet, fixes = listOf(Fix(stringResource(R.string.demo_start), onDemo)))
        GuideSteps(steps)
    }
}
