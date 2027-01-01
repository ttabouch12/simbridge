package io.github.simbridge.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.simbridge.BuildConfig
import io.github.simbridge.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random

private const val REPO_URL = "https://github.com/ttabouch12/simbridge"
private const val NOTICES_URL = "$REPO_URL/blob/main/THIRD_PARTY_NOTICES.md"
private const val TAPS_FOR_POPCORN = 7

/** Open-source projects, models, lists and services SimBridge builds on. Names are not translated. */
private val CREDITS = if (BuildConfig.PLAY) listOf(
    "android-voice-sip-agent (sparkcyf, csalinezh)" to "GPL-2.0+",
    "voice-sip-agent-selfhost (YANO Yasuhiro, Hndcdr)" to "GPL-2.0+",
    "ZXing" to "Apache-2.0",
    "Jetpack Compose, Material 3, AndroidX" to "Apache-2.0",
    "Kotlin coroutines" to "Apache-2.0",
    "Shizuku API (RikkaApps)" to "Apache-2.0",
    "SQLCipher (Zetetic), SQLite, LibTomCrypt" to "BSD-3, public domain",
) else listOf(
    "android-voice-sip-agent (sparkcyf, csalinezh)" to "GPL-2.0+",
    "voice-sip-agent-selfhost (YANO Yasuhiro, Hndcdr)" to "GPL-2.0+",
    "ZXing" to "Apache-2.0",
    "Linphone provisioning format" to "reference",
    "Jetpack Compose, Material 3, AndroidX" to "Apache-2.0",
    "Kotlin coroutines" to "Apache-2.0",
    "Shizuku (RikkaApps)" to "Apache-2.0",
    "OkHttp (Square)" to "Apache-2.0",
    "SQLCipher (Zetetic), SQLite, LibTomCrypt" to "BSD-3, public domain",
    "Silero VAD (speech detector)" to "MIT",
    "Firefox Translations models (Mozilla), slimt" to "MPL-2.0, GPL-2.0+",
    "ruy, SentencePiece (Google, open source)" to "Apache-2.0",
    "hev-socks5-tunnel (heiher), lwIP, libyaml" to "MIT, BSD",
    "libtorrent4j, libtorrent" to "MIT, BSD-3",
    "Pi-hole (API and design inspiration)" to "EUPL-1.2",
    "StevenBlack hosts, HaGeZi, OISD block lists" to "MIT, GPL-3.0",
    "OpenStreetMap map data" to "ODbL",
)

private const val KOFI_URL = "https://ko-fi.com/ttabouch12"
private const val BINANCE_URL = "https://app.binance.com/uni-qr/MFWKWLZa"
private const val MONERO = "84MwkSa3CopWyRucmN5eCGh7W9oR5HAV5ZuWRN7qxbgQbtohCH1hzwDeLf6QqNFKwYNsk5622rqVCcRZiCcekito6nHktFW"
private const val EMAIL = "simbridge.dev@gmail.com"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AboutScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    fun open(url: String) = runCatching {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    var taps by remember { mutableIntStateOf(0) }
    var popcorn by remember { mutableStateOf(false) }
    var moneroCopied by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.about_title)) },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            )
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Header: the app name and version. Tapping it seven times shows the popcorn.
                val bump = remember { Animatable(1f) }
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                        .clickable(remember { MutableInteractionSource() }, indication = null) {
                            taps++
                            scope.launch { bump.snapTo(0.92f); bump.animateTo(1f, spring(Spring.DampingRatioMediumBouncy)) }
                            if (taps >= TAPS_FOR_POPCORN) { taps = 0; popcorn = true }
                        }
                        .scale(bump.value).padding(vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("SimBridge", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text("v" + BuildConfig.VERSION_NAME, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.about_made_by), style = MaterialTheme.typography.bodyMedium)
                    if (taps in 3 until TAPS_FOR_POPCORN) {
                        Text(stringResource(R.string.about_taps_left, TAPS_FOR_POPCORN - taps),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }

                // Support (donation links outside Play billing are not for the Play edition)
                if (!BuildConfig.PLAY) FlatCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Favorite, null, tint = Color(0xFFE5534B))
                            Spacer(Modifier.size(8.dp))
                            Text(stringResource(R.string.about_support_title), style = MaterialTheme.typography.titleMedium)
                        }
                        Text(stringResource(R.string.about_support_text), style = MaterialTheme.typography.bodyMedium)
                        Button({ open(KOFI_URL) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.about_kofi)) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton({ open(BINANCE_URL) }, Modifier.weight(1f)) { Text("Binance") }
                            OutlinedButton({
                                ctx.getSystemService(android.content.ClipboardManager::class.java)
                                    .setPrimaryClip(android.content.ClipData.newPlainText("Monero", MONERO))
                                moneroCopied = true
                            }, Modifier.weight(1f)) { Text("Monero") }
                        }
                        if (moneroCopied) {
                            Text(stringResource(R.string.about_monero_copied), style = MaterialTheme.typography.bodySmall)
                            Text(MONERO, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(stringResource(R.string.about_thanks), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    }
                }

                // Source code
                FlatCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Code, null)
                            Spacer(Modifier.size(8.dp))
                            Text(stringResource(R.string.about_source_title), style = MaterialTheme.typography.titleMedium)
                        }
                        Text(stringResource(R.string.about_source_text), style = MaterialTheme.typography.bodyMedium)
                        OutlinedButton({ open(if (BuildConfig.PLAY) "$REPO_URL/blob/v${BuildConfig.VERSION_NAME}/docs/play-edition.md" else REPO_URL) }, Modifier.fillMaxWidth()) { Text("GitHub") }
                        OutlinedButton({ open("mailto:$EMAIL?subject=" + Uri.encode("SimBridge ${BuildConfig.VERSION_NAME}")) }, Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.about_email))
                        }
                    }
                }

                if (BuildConfig.PLAY) OutlinedButton({ open("$REPO_URL/blob/main/docs/privacy.md") }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.privacy_policy)) }

                // Credits
                FlatCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.about_credits_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.about_credits_text), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        CREDITS.forEach { (name, license) ->
                            Row(Modifier.fillMaxWidth()) {
                                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                Text(license, style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        OutlinedButton({ open(NOTICES_URL) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.about_licenses)) }
                    }
                }
            }

            AnimatedVisibility(popcorn, enter = fadeIn(), exit = fadeOut()) {
                PopcornParty { popcorn = false }
            }
        }
    }
}

/** The easter egg: the popcorn mascot bounces in while kernels rain down. Tap anywhere to close. */
@Composable
private fun PopcornParty(onClose: () -> Unit) {
    val spin = remember { Animatable(-25f) }
    val grow = remember { Animatable(0f) }
    val fall = remember { Animatable(0f) }
    val kernels = remember { List(28) { Triple(Random.nextFloat(), Random.nextFloat() * 0.6f, 6f + Random.nextFloat() * 8f) } }
    LaunchedEffect(Unit) {
        launch { grow.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow)) }
        launch { spin.animateTo(0f, spring(Spring.DampingRatioHighBouncy, Spring.StiffnessLow)) }
        while (true) { fall.snapTo(0f); fall.animateTo(1f, tween(2600)); delay(100) }
    }
    Box(
        Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxSize().padding(0.dp)) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Color.Black.copy(alpha = 0.55f))
                kernels.forEach { (x, start, r) ->
                    val y = ((start + fall.value * 1.4f) % 1.2f - 0.1f) * size.height
                    drawCircle(Color(0xFFFFF3C4), r.dp.toPx(), Offset(x * size.width, y))
                    drawCircle(Color(0xFFF2C14E), r.dp.toPx() * 0.45f, Offset(x * size.width + r, y + r / 2))
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.popcorn), null, Modifier.size(220.dp).scale(grow.value).rotate(spin.value))
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.about_popcorn), color = Color.White, style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
        }
    }
}
