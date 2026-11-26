package app.dsi_app.ui.components

import android.graphics.Bitmap
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/** Reads the text of a QR code in an image (a photo or screenshot), or null when there is none. */
fun decodeQr(bitmap: Bitmap): String? {
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
    return runCatching { QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), mapOf(DecodeHintType.TRY_HARDER to true)).text }.getOrNull()
}

/**
 * Reads a QR code from one camera frame: [luma] is the Y (brightness) plane, [rowStride] bytes per row.
 * The frame is tried as it is and rotated by 90 degrees, since the sensor orientation is not the screen's.
 */
fun decodeQrLuma(luma: ByteArray, width: Int, height: Int, rowStride: Int = width): String? {
    val packed = if (rowStride == width) luma else ByteArray(width * height).also { out ->
        for (y in 0 until height) System.arraycopy(luma, y * rowStride, out, y * width, width)
    }
    fun read(data: ByteArray, w: Int, h: Int): String? = runCatching {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(PlanarYUVLuminanceSource(data, w, h, 0, 0, w, h, false)))).text
    }.getOrNull()
    read(packed, width, height)?.let { return it }
    val rotated = ByteArray(packed.size)
    for (y in 0 until height) for (x in 0 until width) rotated[x * height + (height - 1 - y)] = packed[y * width + x]
    return read(rotated, height, width)
}
