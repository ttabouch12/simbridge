package io.github.simbridge

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Size
import android.view.Surface
import kotlin.math.max

/** What the screen needs to draw the preview: buffer size, how the sensor is mounted, and if there is a light. */
internal class CameraInfo(val size: Size, val sensor: Int, val light: Boolean)

/** How a TextureView has to scale and turn (around its middle) so the preview is upright and fills the view. */
internal data class PreviewFit(val scaleX: Float, val scaleY: Float, val degrees: Float)

/**
 * TextureView already turns the picture upright for the device's natural orientation and stretches it
 * over the view. This undoes the stretch, and turns it back by [display], the degrees the screen is turned.
 */
internal fun previewFit(viewW: Int, viewH: Int, bufferW: Int, bufferH: Int, sensor: Int, display: Int): PreviewFit {
    val sideways = sensor % 180 != 0
    val w = (if (sideways) bufferH else bufferW).toFloat()
    val h = (if (sideways) bufferW else bufferH).toFloat()
    val turned = display % 180 != 0
    val scale = max(viewW / (if (turned) h else w), viewH / (if (turned) w else h))
    return PreviewFit(w * scale / viewW, h * scale / viewH, -display.toFloat())
}

/**
 * The camera for one scan: shows the preview on [texture] and looks for the pairing code in the newest
 * picture. Everything runs on its own thread; the callbacks come on the main thread, none after [close].
 * Pictures stay in memory and are overwritten by the next one. The link is never logged: it holds the password.
 */
internal class QrCamera(
    private val ctx: Context,
    private val texture: SurfaceTexture,
    private val onReady: (CameraInfo) -> Unit,
    private val onFound: (PairedGateway) -> Unit,
    private val onFail: () -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("qr-camera").apply { start() }
    private val handler = Handler(thread.looper)
    @Volatile private var closed = false

    // Only touched on the camera thread.
    private var opening = false
    private var ended = false
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var request: CaptureRequest.Builder? = null
    private var reader: ImageReader? = null
    private var surface: Surface? = null
    private var bytes = ByteArray(0)

    init { handler.post(::open) }

    fun close() {
        if (closed) return
        closed = true
        handler.post {
            release()
            // A camera that is still opening or closing answers on this thread, which must live until then.
            if (!opening && device == null) thread.quitSafely()
        }
    }

    fun light(on: Boolean) {
        handler.post {
            val r = request ?: return@post
            r.set(CaptureRequest.FLASH_MODE, if (on) CameraMetadata.FLASH_MODE_TORCH else CameraMetadata.FLASH_MODE_OFF)
            runCatching { session?.setRepeatingRequest(r.build(), null, handler) }
        }
    }

    private fun tell(what: () -> Unit) { main.post { if (!closed) what() } }

    private fun fail(why: String, e: Throwable? = null) {
        if (ended || closed) return
        Log.w("pairing: camera $why", e)
        release()
        tell(onFail)
    }

    private fun release() {
        ended = true
        request = null
        runCatching { session?.close() }
        session = null
        runCatching { device?.close() }
        reader?.close()
        reader = null
        surface?.release()
        surface = null
    }

    private fun open() {
        if (closed) return
        try {
            val m = ctx.getSystemService(CameraManager::class.java)
            val (id, c) = pick(m) ?: return fail("not found")
            val size = size(c) ?: return fail("has no usable size")
            opening = true
            m.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) {
                    opening = false
                    device = d
                    if (closed || ended) d.close() else start(d, c, size)
                }

                // Another app took the camera.
                override fun onDisconnected(d: CameraDevice) { lost(d, "taken by another app") }
                override fun onError(d: CameraDevice, error: Int) { lost(d, "error $error") }

                override fun onClosed(d: CameraDevice) {
                    device = null
                    if (closed) thread.quitSafely()
                }

                private fun lost(d: CameraDevice, why: String) {
                    opening = false
                    device = d
                    fail(why)
                    d.close()
                }
            }, handler)
        } catch (e: SecurityException) {
            opening = false
            fail("not allowed", e)
        } catch (e: Exception) {
            opening = false
            fail("didn't open", e)
        }
    }

    private fun start(d: CameraDevice, c: CameraCharacteristics, size: Size) {
        try {
            texture.setDefaultBufferSize(size.width, size.height)
            val screen = Surface(texture).also { surface = it }
            val pictures = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 2).also { reader = it }
            // Decoding is slower than the camera: the pictures that came in meanwhile are skipped.
            pictures.setOnImageAvailableListener({ r -> if (!ended && r === reader) r.acquireLatestImage()?.use(::look) }, handler)
            val r = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            r.addTarget(screen)
            r.addTarget(pictures.surface)
            val focus = c.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: IntArray(0)
            if (CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE in focus)
                r.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            d.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                listOf(OutputConfiguration(screen), OutputConfiguration(pictures.surface)), { handler.post(it) },
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) {
                        if (ended) return
                        session = s
                        request = r
                        try { s.setRepeatingRequest(r.build(), null, handler) } catch (e: Exception) { return fail("didn't start", e) }
                        val info = CameraInfo(size, c.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90,
                            c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true)
                        tell { onReady(info) }
                    }

                    override fun onConfigureFailed(s: CameraCaptureSession) = fail("refused the picture size")
                }))
        } catch (e: Exception) {
            fail("didn't start", e)
        }
    }

    private fun look(image: Image) {
        val p = image.planes[0]
        val b = p.buffer
        if (bytes.size != b.remaining()) bytes = ByteArray(b.remaining())
        b.get(bytes)
        val g = QrDecode.pairingLink(bytes, p.rowStride, image.width, image.height)?.let(PairedGateway::parse) ?: return
        ended = true
        tell { onFound(g) }
    }

    /** The back camera; on devices without one, a plugged-in camera or the front one. */
    private fun pick(m: CameraManager): Pair<String, CameraCharacteristics>? {
        val order = listOf(CameraMetadata.LENS_FACING_BACK, CameraMetadata.LENS_FACING_EXTERNAL, CameraMetadata.LENS_FACING_FRONT)
        return m.cameraIdList.map { it to m.getCameraCharacteristics(it) }
            // Depth and infrared sensors are listed too, but give no normal picture.
            .filter { (_, c) -> c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                ?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE) == true }
            .minByOrNull { (_, c) -> order.indexOf(c.get(CameraCharacteristics.LENS_FACING)).let { if (it < 0) order.size else it } }
    }

    /** Big enough for the code from arm's length, small enough to decode many times a second. */
    private fun size(c: CameraCharacteristics): Size? {
        val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return null
        val shown = map.getOutputSizes(SurfaceTexture::class.java)?.toSet() ?: return null
        val both = map.getOutputSizes(ImageFormat.YUV_420_888)?.filter { it in shown }.orEmpty()
        return both.filter { it.width * it.height <= 1280 * 960 }.maxByOrNull { it.width * it.height }
            ?: both.minByOrNull { it.width * it.height }
    }
}
