package io.github.simbridge

import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.BinaryBitmap
import com.google.zxing.qrcode.QRCodeReader

/** Finds the pairing code in a camera picture. No Android classes, so unit tests can run it. */
object QrDecode {
    private const val PAIRING = "simbridge://pair?"
    private val HINTS = mapOf(DecodeHintType.TRY_HARDER to true)

    /**
     * The pairing link in a picture, or null: no code, not readable, or some other QR code.
     * [y] is the brightness plane of a YUV picture. Its rows are [rowStride] bytes apart, which can be
     * more than [width], and the last row may stop at [width].
     */
    fun pairingLink(y: ByteArray, rowStride: Int, width: Int, height: Int): String? {
        if (width <= 0 || height <= 0 || rowStride < width || y.size < rowStride * (height - 1) + width) return null
        val picture = PlanarYUVLuminanceSource(y, rowStride, height, 0, 0, width, height, false)
        // Dark themes and some printers show the code light on dark.
        return (read(picture) ?: read(picture.invert()))?.takeIf { it.startsWith(PAIRING) }
    }

    private fun read(s: LuminanceSource): String? = try {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(s)), HINTS).text
    } catch (_: Exception) {
        // Most pictures have no readable code: ZXing says so with an exception.
        null
    }
}
