package io.github.simbridge.ui

import android.app.Activity
import android.content.Intent
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.simbridge.PairedGateway
import io.github.simbridge.R
import io.github.simbridge.ScanActivity
import io.github.simbridge.ScanStep

/** Returns a function that opens the scanner. [onPaste]: the user chose to paste the link instead. */
@Composable
fun rememberPairingScanner(onPaste: () -> Unit, onResult: (PairedGateway) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val scan = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        when (r.resultCode) {
            Activity.RESULT_OK -> ScanActivity.take()?.let(onResult)
            ScanActivity.PASTE -> onPaste()
        }
    }
    return { scan.launch(Intent(ctx, ScanActivity::class.java)) }
}

/** The scanner's page: the preview, or what to do when there is none. Always light on black, like a camera app. */
@Composable
internal fun ScanScreen(step: ScanStep, preview: TextureView, light: Boolean?, onLight: (Boolean) -> Unit, onAllow: () -> Unit,
                        onSettings: () -> Unit, onRetry: () -> Unit, onPaste: () -> Unit, onBack: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (step == ScanStep.CAMERA) AndroidView({ preview }, Modifier.fillMaxSize().clipToBounds())
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp)) {
                IconButton(onBack, Modifier.background(SHADE, RoundedCornerShape(50))) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = Color.White) }
                Spacer(Modifier.weight(1f))
                if (light != null) IconToggleButton(light, onLight, Modifier.background(SHADE, RoundedCornerShape(50))) {
                    Icon(if (light) Icons.Filled.FlashOn else Icons.Filled.FlashOff, stringResource(R.string.scan_light), tint = Color.White) }
            }
            if (step == ScanStep.CAMERA) {
                Spacer(Modifier.weight(1f))
                Column(Modifier.align(Alignment.CenterHorizontally).padding(16.dp).widthIn(max = 480.dp)
                    .background(SHADE, RoundedCornerShape(16.dp)).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.scan_hint), color = Color.White, textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyLarge)
                    PasteInstead(onPaste)
                }
            } else Column(Modifier.weight(1f).align(Alignment.CenterHorizontally).widthIn(max = 480.dp)
                .verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                Alignment.CenterHorizontally) {
                Icon(Icons.Filled.QrCodeScanner, null, Modifier.size(48.dp), tint = Color.White)
                Text(stringResource(when (step) {
                    ScanStep.BLOCKED -> R.string.scan_camera_blocked
                    ScanStep.FAILED -> R.string.scan_camera_failed
                    else -> R.string.scan_camera_why
                }), color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
                when (step) {
                    ScanStep.BLOCKED -> Button(onSettings) { Text(stringResource(R.string.scan_open_settings)) }
                    ScanStep.FAILED -> Button(onRetry) { Text(stringResource(R.string.remote_try_again)) }
                    else -> Button(onAllow) { Text(stringResource(R.string.scan_camera_allow)) }
                }
                PasteInstead(onPaste)
            }
        }
    }
}

@Composable
private fun PasteInstead(onPaste: () -> Unit) = TextButton(onPaste) { Text(stringResource(R.string.paste_link), color = Color.White) }

private val SHADE = Color(0x99000000)
