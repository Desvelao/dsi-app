package app.dsi_app.core.dsi

import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyPair
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/** JDK 17 EdDSA, used by JVM tests only (Android uses BouncyCastle behind the same interface). */
object JdkEd25519 : Ed25519 {
    override fun verify(publicKeyB64: String, message: ByteArray, signature: ByteArray): Boolean {
        val der = Base64.getDecoder().decode(publicKeyB64)
        val pub = KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(der))
        return Signature.getInstance("Ed25519").run {
            initVerify(pub); update(message); verify(signature)
        }
    }

    /** A key pair derived from [seed] (32 bytes), so tests are reproducible: the JDK key generator draws exactly the seed from the random source. */
    fun keyPairFromSeed(seed: ByteArray): KeyPair {
        require(seed.size == 32)
        val fixed = object : java.security.SecureRandom() {
            override fun nextBytes(bytes: ByteArray) { seed.copyInto(bytes, endIndex = minOf(bytes.size, seed.size)) }
        }
        return KeyPairGenerator.getInstance("Ed25519").apply { initialize(java.security.spec.NamedParameterSpec.ED25519, fixed) }.generateKeyPair()
    }

    /** Fixed seeds `fill, fill, ...` for tests that need a couple of distinct, stable keys. */
    fun testKeyPair(fill: Int): KeyPair = keyPairFromSeed(ByteArray(32) { fill.toByte() })

    fun newKeyPair(): KeyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

    fun publicB64(kp: KeyPair): String = Base64.getEncoder().encodeToString(kp.public.encoded)

    fun sign(kp: KeyPair, message: ByteArray): String =
        Trust.bytesToHex(Signature.getInstance("Ed25519").run { initSign(kp.private); update(message); sign() })
}
