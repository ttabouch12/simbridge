package io.github.simbridge

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Random
import kotlin.math.cos
import kotlin.math.sin

/** Pairing codes drawn into made-up camera pictures (brightness only). */
class QrDecodeTest {
    private val link = "simbridge://pair?v=2&id=4f9c2a7be1&fp=" + "Ab3-_xYz".repeat(5) + "Q7k" + "&pw=Zk4mT9wQx2LpV8sHcR6d&port=5061"
    private val w = 1280
    private val h = 720

    /** A [w] x [h] picture of [text]'s code, [side] pixels wide, turned by [degrees], rows [stride] bytes apart. */
    private fun picture(text: String, degrees: Double = 0.0, side: Double = 480.0, dark: Int = 40, light: Int = 210,
                        stride: Int = w, noise: Double = 0.0, fill: Int = 128): ByteArray {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 4))
        val a = Math.toRadians(degrees)
        val rnd = Random(7)
        val out = ByteArray(stride * (h - 1) + w) { fill.toByte() }
        for (y in 0 until h) for (x in 0 until w) {
            val dx = x - w / 2.0
            val dy = y - h / 2.0
            val u = ((dx * cos(a) + dy * sin(a)) / side + 0.5) * m.width
            val v = ((-dx * sin(a) + dy * cos(a)) / side + 0.5) * m.height
            val inside = u >= 0 && v >= 0 && u < m.width && v < m.height
            val c = if (!inside) (dark + light) / 2 else if (m.get(u.toInt(), v.toInt())) dark else light
            out[y * stride + x] = (c + rnd.nextGaussian() * noise).toInt().coerceIn(0, 255).toByte()
        }
        return out
    }

    private fun read(p: ByteArray, stride: Int = w) = QrDecode.pairingLink(p, stride, w, h)

    @Test
    fun readsACodeHeldStraight() = assertEquals(link, read(picture(link)))

    @Test
    fun readsACodeTurnedAnyWay() {
        for (d in listOf(17.0, 45.0, 90.0, 135.0, 180.0, 270.0, 341.0)) assertEquals("$d degrees", link, read(picture(link, d)))
    }

    @Test
    fun readsLightOnDark() {
        assertEquals(link, read(picture(link, dark = 210, light = 40)))
        assertEquals("turned", link, read(picture(link, 90.0, dark = 210, light = 40)))
    }

    @Test
    fun readsANoisyDimPicture() {
        assertEquals(link, read(picture(link, 8.0, noise = 18.0)))
        assertEquals("dim", link, read(picture(link, 8.0, dark = 20, light = 70, noise = 4.0)))
    }

    @Test
    fun readsASmallCode() = assertEquals(link, read(picture(link, 5.0, side = 240.0)))

    @Test
    fun skipsThePaddingAtTheEndOfEachRow() {
        // Bright and dark padding, and a last row without it, as cameras send it.
        for (fill in listOf(0, 255)) assertEquals("padding $fill", link, read(picture(link, 12.0, stride = 1344, fill = fill), 1344))
    }

    @Test
    fun ignoresOtherCodes() {
        for (t in listOf("https://example.com/?u=simbridge://pair?v=2", "WIFI:S:home;T:WPA;P:12345678;;", "simbridge://other?v=2", "4006381333931"))
            assertNull(t, read(picture(t)))
        assertNull("inverted", read(picture("https://example.com", dark = 210, light = 40)))
    }

    @Test
    fun nothingToRead() {
        assertNull("grey", read(ByteArray(w * h) { 90 }))
        assertNull("noise", read(ByteArray(w * h).also { Random(1).nextBytes(it) }))
        assertNull("too short", QrDecode.pairingLink(ByteArray(100), w, w, h))
        assertNull("bad stride", QrDecode.pairingLink(ByteArray(w * h), w - 1, w, h))
        assertNull("empty", QrDecode.pairingLink(ByteArray(0), 0, 0, 0))
    }

    /** Where the camera's picture ends up: its size on the screen, before cropping. */
    private fun shown(viewW: Int, viewH: Int, sensor: Int, display: Int): Pair<Float, Float> {
        val f = previewFit(viewW, viewH, 1280, 720, sensor, display)
        val a = f.scaleX * viewW
        val b = f.scaleY * viewH
        return if (display % 180 == 0) a to b else b to a
    }

    @Test
    fun previewKeepsItsShapeAndFillsTheScreen() {
        // A phone's sensor lies sideways: upright the picture is 720 wide and 1280 high.
        assertEquals(1350f to 2400f, shown(1080, 2400, sensor = 90, display = 0))
        assertEquals(2400f to 1350f, shown(2400, 1080, sensor = 90, display = 90))
        assertEquals(2400f to 1350f, shown(2400, 1080, sensor = 270, display = 270))
        // Tablets that are landscape by nature.
        assertEquals(2560f to 1440f, shown(2560, 1440, sensor = 0, display = 0))
        assertEquals(1440f to 2560f, shown(1440, 2560, sensor = 0, display = 90))
        assertEquals(-90f, previewFit(2400, 1080, 1280, 720, 90, 90).degrees, 0f)
        assertEquals(-180f, previewFit(1080, 2400, 1280, 720, 90, 180).degrees, 0f)
    }
}
