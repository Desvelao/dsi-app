package app.dsi_app.social.github

import org.bouncycastle.crypto.digests.Blake2bDigest
import org.bouncycastle.crypto.engines.XSalsa20Engine
import org.bouncycastle.crypto.macs.Poly1305
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.crypto.params.ParametersWithIV
import org.bouncycastle.math.ec.rfc7748.X25519
import java.security.SecureRandom

/**
 * libsodium's `crypto_box_seal`, which is what GitHub requires for repository secrets
 * (`encrypted_value`). Built from BouncyCastle primitives; verified against PyNaCl in the unit test.
 *
 * sealed = ephemeralPublic(32) || crypto_box(message, nonce = blake2b_24(ephemeralPublic || recipientPublic), ephemeralSecret, recipientPublic)
 */
object SealedBox {
    fun seal(message: ByteArray, recipientPublic: ByteArray, ephemeralSecret: ByteArray = ByteArray(32).also { SecureRandom().nextBytes(it) }): ByteArray {
        require(recipientPublic.size == 32 && ephemeralSecret.size == 32) { "X25519 keys are 32 bytes" }
        val epk = ByteArray(32).also { X25519.scalarMultBase(ephemeralSecret, 0, it, 0) }
        val nonce = ByteArray(24).also {
            Blake2bDigest(192).apply { update(epk, 0, 32); update(recipientPublic, 0, 32) }.doFinal(it, 0)
        }
        val shared = ByteArray(32).also { X25519.scalarMult(ephemeralSecret, 0, recipientPublic, 0, it, 0) }
        // crypto_box_beforenm: the secretbox key is HSalsa20(shared, 0^16).
        val key = hsalsa20(shared, ByteArray(16))
        return epk + secretBox(message, nonce, key)
    }

    /** crypto_secretbox: XSalsa20-Poly1305; output is the 16-byte tag followed by the ciphertext. */
    private fun secretBox(message: ByteArray, nonce: ByteArray, key: ByteArray): ByteArray {
        val engine = XSalsa20Engine().apply { init(true, ParametersWithIV(KeyParameter(key), nonce)) }
        val polyKey = ByteArray(32)
        engine.processBytes(ByteArray(32), 0, 32, polyKey, 0) // first 32 keystream bytes key the MAC
        val ct = ByteArray(message.size)
        engine.processBytes(message, 0, message.size, ct, 0)
        val tag = ByteArray(16)
        Poly1305().apply { init(KeyParameter(polyKey)); update(ct, 0, ct.size) }.doFinal(tag, 0)
        return tag + ct
    }

    private fun rotl(v: Int, c: Int) = (v shl c) or (v ushr (32 - c))

    private fun le(b: ByteArray, o: Int) =
        (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8) or ((b[o + 2].toInt() and 0xff) shl 16) or ((b[o + 3].toInt() and 0xff) shl 24)

    /** HSalsa20 core (20 rounds) as used by NaCl to derive the box key; BouncyCastle exposes it only inside XSalsa20. */
    internal fun hsalsa20(k: ByteArray, n: ByteArray): ByteArray {
        val x = IntArray(16)
        x[0] = 0x61707865; x[5] = 0x3320646e; x[10] = 0x79622d32; x[15] = 0x6b206574
        for (i in 0..3) { x[1 + i] = le(k, 4 * i); x[11 + i] = le(k, 16 + 4 * i); x[6 + i] = le(n, 4 * i) }
        repeat(10) {
            x[4] = x[4] xor rotl(x[0] + x[12], 7); x[8] = x[8] xor rotl(x[4] + x[0], 9)
            x[12] = x[12] xor rotl(x[8] + x[4], 13); x[0] = x[0] xor rotl(x[12] + x[8], 18)
            x[9] = x[9] xor rotl(x[5] + x[1], 7); x[13] = x[13] xor rotl(x[9] + x[5], 9)
            x[1] = x[1] xor rotl(x[13] + x[9], 13); x[5] = x[5] xor rotl(x[1] + x[13], 18)
            x[14] = x[14] xor rotl(x[10] + x[6], 7); x[2] = x[2] xor rotl(x[14] + x[10], 9)
            x[6] = x[6] xor rotl(x[2] + x[14], 13); x[10] = x[10] xor rotl(x[6] + x[2], 18)
            x[3] = x[3] xor rotl(x[15] + x[11], 7); x[7] = x[7] xor rotl(x[3] + x[15], 9)
            x[11] = x[11] xor rotl(x[7] + x[3], 13); x[15] = x[15] xor rotl(x[11] + x[7], 18)
            x[1] = x[1] xor rotl(x[0] + x[3], 7); x[2] = x[2] xor rotl(x[1] + x[0], 9)
            x[3] = x[3] xor rotl(x[2] + x[1], 13); x[0] = x[0] xor rotl(x[3] + x[2], 18)
            x[6] = x[6] xor rotl(x[5] + x[4], 7); x[7] = x[7] xor rotl(x[6] + x[5], 9)
            x[4] = x[4] xor rotl(x[7] + x[6], 13); x[5] = x[5] xor rotl(x[4] + x[7], 18)
            x[11] = x[11] xor rotl(x[10] + x[9], 7); x[8] = x[8] xor rotl(x[11] + x[10], 9)
            x[9] = x[9] xor rotl(x[8] + x[11], 13); x[10] = x[10] xor rotl(x[9] + x[8], 18)
            x[12] = x[12] xor rotl(x[15] + x[14], 7); x[13] = x[13] xor rotl(x[12] + x[15], 9)
            x[14] = x[14] xor rotl(x[13] + x[12], 13); x[15] = x[15] xor rotl(x[14] + x[13], 18)
        }
        val out = ByteArray(32)
        val words = intArrayOf(x[0], x[5], x[10], x[15], x[6], x[7], x[8], x[9])
        for (i in 0..7) for (j in 0..3) out[4 * i + j] = (words[i] ushr (8 * j)).toByte()
        return out
    }
}
