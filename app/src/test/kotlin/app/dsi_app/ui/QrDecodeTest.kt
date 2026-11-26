package app.dsi_app.ui

import app.dsi_app.ui.components.decodeQrLuma
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QrDecodeTest {
    private val text = "https://example.org/alice.vcf"

    /** The QR as an 8-bit brightness plane with a margin, like a camera frame ([stride] > width adds row padding). */
    private fun frame(scale: Int = 6, stride: Int? = null): Triple<ByteArray, Int, Int> {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 4))
        val w = m.width * scale; val h = m.height * scale
        val s = stride ?: w
        val out = ByteArray(s * h) { 0x7F }
        for (y in 0 until h) for (x in 0 until w) out[y * s + x] = if (m[x / scale, y / scale]) 0 else 0xFF.toByte()
        return Triple(out, w, h)
    }

    @Test fun decodesAnUprightFrame() {
        val (d, w, h) = frame()
        assertEquals(text, decodeQrLuma(d, w, h))
    }

    @Test fun decodesAFrameWithRowPadding() {
        val (_, w, h) = frame()
        val (d, _, _) = frame(stride = w + 24)
        assertEquals(text, decodeQrLuma(d, w, h, rowStride = w + 24))
    }

    @Test fun decodesARotatedFrame() {
        val (d, w, h) = frame()
        val rot = ByteArray(d.size)
        for (y in 0 until h) for (x in 0 until w) rot[x * h + (h - 1 - y)] = d[y * w + x]
        assertEquals(text, decodeQrLuma(rot, h, w))
    }

    @Test fun returnsNullWithoutACode() {
        assertNull(decodeQrLuma(ByteArray(200 * 200) { 0x80.toByte() }, 200, 200))
    }
}
