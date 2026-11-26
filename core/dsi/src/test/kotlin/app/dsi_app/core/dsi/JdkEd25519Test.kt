package app.dsi_app.core.dsi

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Checks the JDK adapter used by every signature test against RFC 8032, section 7.1, test 1 (empty message). */
class JdkEd25519Test {
    private val seed = Trust.hexToBytes("9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60")!!
    private val publicKey = Trust.hexToBytes("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a")!!
    private val signature = "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e065224901555fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b"

    @Test
    fun seedDerivesTheRfcPublicKeyAndSignature() {
        val kp = JdkEd25519.keyPairFromSeed(seed)
        assertEquals(Ed25519Keys.spkiB64(publicKey), JdkEd25519.publicB64(kp))
        assertEquals(signature, JdkEd25519.sign(kp, ByteArray(0)))
    }

    @Test
    fun verifyAcceptsTheRfcSignatureAndRejectsATamperedOne() {
        val pub = Ed25519Keys.spkiB64(publicKey)
        assertTrue(JdkEd25519.verify(pub, ByteArray(0), Trust.hexToBytes(signature)!!))
        assertFalse(JdkEd25519.verify(pub, byteArrayOf(0), Trust.hexToBytes(signature)!!))
    }
}
