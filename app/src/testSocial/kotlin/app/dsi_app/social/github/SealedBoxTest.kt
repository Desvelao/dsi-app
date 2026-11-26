package app.dsi_app.social.github

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SealedBoxTest {
    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    /** Vector generated with PyNaCl/libsodium: crypto_box_seal_open accepts it, so the construction is the real one. */
    @Test
    fun matchesLibsodiumVector() {
        val rpk = hex("07a37cbc142093c8b755dc1b10e86cb426374ad16aa853ed0bdfc0b2b86d1c7c")
        val esk = hex("65666768696a6b6c6d6e6f707172737475767778797a7b7c7d7e7f8081828384")
        val sealed = SealedBox.seal("super secret github value".toByteArray(), rpk, esk)
        assertEquals(
            "5714769d116bf76436ae74bc793d2c30ad1903c59ac5273805c7e2698b410c36d02113578e0ed1ea461a526cb8feb77952eb53077125ef63798e5ec7e910d7879e1899b3f0f2efd9ea",
            sealed.hex(),
        )
    }

    @Test
    fun randomEphemeralKeysGiveDifferentOutput() {
        val rpk = hex("07a37cbc142093c8b755dc1b10e86cb426374ad16aa853ed0bdfc0b2b86d1c7c")
        assertFalse(SealedBox.seal(byteArrayOf(1), rpk).contentEquals(SealedBox.seal(byteArrayOf(1), rpk)))
    }
}
