package app.dsi_app.core.dsi.publish

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class KeyBackupEdgeCasesTest {
    private val seed = ByteArray(32) { (it * 7).toByte() }
    private val pass = "correct horse".toCharArray()
    private fun blob() = KeyBackup.encrypt(seed, pass, iterations = 1_000)

    @Test
    fun roundTrip() = assertContentEquals(seed, KeyBackup.decrypt(blob(), pass))

    @Test
    fun wrongPassphraseGivesNull() = assertNull(KeyBackup.decrypt(blob(), "wrong".toCharArray()))

    @Test
    fun tamperedHeaderOrCiphertextGivesNull() {
        for (pos in listOf(9, 20, 30, 40, blob().size - 1)) { // salt, salt, iv, ciphertext, tag
            val b = blob().also { it[pos] = (it[pos].toInt() xor 1).toByte() }
            assertNull(KeyBackup.decrypt(b, pass), "byte $pos")
        }
    }

    @Test
    fun truncatedOrForeignBlobsGiveNull() {
        assertNull(KeyBackup.decrypt(blob().copyOf(20), pass))
        assertNull(KeyBackup.decrypt(ByteArray(80), pass))
        assertNull(KeyBackup.decrypt(blob().also { it[0] = 'X'.code.toByte() }, pass))
    }

    @Test
    fun iterationCountOutsideBoundsIsRejected() {
        fun withIterations(n: Int) = blob().also {
            it[5] = (n ushr 24).toByte(); it[6] = (n ushr 16).toByte(); it[7] = (n ushr 8).toByte(); it[8] = n.toByte()
        }
        assertNull(KeyBackup.decrypt(withIterations(999), pass))
        assertNull(KeyBackup.decrypt(withIterations(10_000_001), pass))
    }

    @Test
    fun encryptValidatesInput() {
        assertFailsWithIllegalArgument { KeyBackup.encrypt(ByteArray(31), pass, 1_000) }
        assertFailsWithIllegalArgument { KeyBackup.encrypt(seed, CharArray(0), 1_000) }
        assertFailsWithIllegalArgument { KeyBackup.encrypt(seed, pass, 999) }
        assertFailsWithIllegalArgument { KeyBackup.encrypt(seed, pass, 10_000_001) }
    }

    @Test
    fun textFormRoundTripsAndToleratesSurroundingText() {
        val b = blob()
        val text = KeyBackup.toText(b)
        assertContentEquals(b, KeyBackup.fromText(text))
        assertContentEquals(b, KeyBackup.fromText("<html>my backup: $text </html>\nmore"))
        assertNull(KeyBackup.fromText("no token here"))
        assertEquals(seed.toList(), KeyBackup.decrypt(assertNotNull(KeyBackup.fromText("x $text y")), pass)?.toList())
    }

    private fun assertFailsWithIllegalArgument(block: () -> Unit) {
        kotlin.test.assertFailsWith<IllegalArgumentException> { block() }
    }
}
