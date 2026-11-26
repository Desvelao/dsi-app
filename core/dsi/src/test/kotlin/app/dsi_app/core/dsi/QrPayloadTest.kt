package app.dsi_app.core.dsi

import app.dsi_app.core.dsi.publish.KeyBackup
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class QrPayloadTest {
    @Test fun normalisesLineEndings() {
        val r = QrPayload.forCard("BEGIN:VCARD\r\nFN:A\r\nEND:VCARD\r\n")
        assertEquals(QrResult.Fits("BEGIN:VCARD\nFN:A\nEND:VCARD"), r)
    }

    @Test fun oversizedCardIsRejected() {
        assertIs<QrResult.TooLarge>(QrPayload.forCard("x".repeat(QrPayload.MAX_BYTES + 1)))
    }

    @Test fun keyBackupIsFoundInsideSurroundingText() {
        val blob = KeyBackup.encrypt(ByteArray(32) { it.toByte() }, "pw".toCharArray(), iterations = 1_000)
        val text = KeyBackup.toText(blob)
        assertContentEquals(blob, KeyBackup.fromText("<html>\n$text\n</html>"))
        assertNull(KeyBackup.fromText("no key here"))
    }
}
