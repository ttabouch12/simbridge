package io.github.simbridge

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.TextureView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.simbridge.ui.LinkTheme
import io.github.simbridge.ui.ScanScreen

/** What the scanner shows. */
internal enum class ScanStep { ASK, BLOCKED, CAMERA, FAILED }

/**
 * Full-screen scanner for the SIM phone's pairing code; start it with [io.github.simbridge.ui.rememberPairingScanner].
 * Other QR codes are ignored. The camera is only on while this screen is in front.
 */
class ScanActivity : ComponentActivity() {
    private var step by mutableStateOf(ScanStep.ASK)
    /** The camera's light, null if it has none. */
    private var light by mutableStateOf<Boolean?>(null)
    private var front = false
    private var camera: QrCamera? = null
    private var info: CameraInfo? = null
    private lateinit var preview: TextureView

    private val ask = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        // Android stops showing the question after two refusals: only the settings page is left.
        step = when {
            ok -> ScanStep.CAMERA
            shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) -> ScanStep.ASK
            else -> ScanStep.BLOCKED
        }
        start()
    }

    /** Turning a tablet from one landscape to the other changes nothing else, but the preview would be upside down. */
    private val turned = object : DisplayManager.DisplayListener {
        override fun onDisplayChanged(id: Int) = fit()
        override fun onDisplayAdded(id: Int) = Unit
        override fun onDisplayRemoved(id: Int) = Unit
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        // Always, also when "Hide the screen" is off: the code holds the password. After super, where AppLock sets its own.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        preview = TextureView(this).apply {
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) = start()
                override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) = fit()
                override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean { stop(); return true }
                override fun onSurfaceTextureUpdated(s: SurfaceTexture) = Unit
            }
        }
        setContent {
            LinkTheme {
                ScanScreen(step, preview, light,
                    onLight = { on -> light = on; camera?.light(on) },
                    onAllow = { ask.launch(Manifest.permission.CAMERA) },
                    onSettings = {
                        runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
                    },
                    onRetry = { step = ScanStep.CAMERA; start() },
                    onPaste = { setResult(PASTE); finish() },
                    onBack = { finish() })
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // The app lock closed while this was in the background: go back to the lock screen.
        if (AppLock.locked) { finish(); return }
        front = true
        getSystemService(DisplayManager::class.java).registerDisplayListener(turned, null)
        val allowed = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (allowed) step = ScanStep.CAMERA else if (step == ScanStep.CAMERA || step == ScanStep.FAILED) step = ScanStep.ASK
        start()
    }

    override fun onPause() {
        front = false
        getSystemService(DisplayManager::class.java).unregisterDisplayListener(turned)
        stop()
        super.onPause()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        fit()
    }

    private fun start() {
        val texture = preview.surfaceTexture
        if (!front || isFinishing || step != ScanStep.CAMERA || camera != null || texture == null) return
        camera = QrCamera(this, texture,
            onReady = { info = it; light = if (it.light) false else null; fit() },
            onFound = { g ->
                found = g
                preview.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                setResult(RESULT_OK)
                finish()
            },
            onFail = { stop(); step = ScanStep.FAILED })
    }

    private fun stop() {
        camera?.close()
        camera = null
        light = null
    }

    private fun fit() {
        val i = info ?: return
        val w = preview.width
        val h = preview.height
        if (w == 0 || h == 0) return
        val f = previewFit(w, h, i.size.width, i.size.height, i.sensor, (preview.display?.rotation ?: 0) * 90)
        preview.setTransform(Matrix().apply {
            setScale(f.scaleX, f.scaleY, w / 2f, h / 2f)
            postRotate(f.degrees, w / 2f, h / 2f)
        })
    }

    companion object {
        /** Result: the user would rather paste the link. */
        const val PASTE = RESULT_FIRST_USER

        // Handed over in memory: a result Intent would carry the password through the system.
        private var found: PairedGateway? = null

        /** The scanned code, once. */
        fun take(): PairedGateway? = found.also { found = null }
    }
}
