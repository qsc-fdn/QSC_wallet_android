package org.qsc.wallet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.qsc.wallet.core.WalletCipher
import java.text.Normalizer
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * QSCW2 interop (review H5): the web wallet writes QSCW2 at 600,000 PBKDF2
 * iterations with an NFKC-normalised passphrase; Android historically wrote
 * and read only 200,000 with no normalisation, so web exports could not be
 * imported on Android. Android must read BOTH, and new exports must be
 * readable at 600k (OWASP) by web/node.
 *
 * Fixtures are constructed independently here (fixed salt/nonce), not via
 * WalletCipher.encrypt, so a format change cannot silently move both sides.
 *
 * Core now writes 600k and reads 600k/200k (NFKC, then raw), and refuses
 * QSCW3/QSCW4 as unsupported; these tests pin that behaviour.
 */
class WalletCipherInteropTest {

    private val passphrase = "correct horse battery staple"
    private val plaintext = "0123456789abcdef".repeat(4).toByteArray(Charsets.US_ASCII)
    private val salt = ByteArray(16) { it.toByte() }
    private val nonce = ByteArray(12) { (it + 16).toByte() }

    private fun qscw2Payload(iterations: Int, pass: String, normalize: Boolean): String {
        val effective = if (normalize) {
            Normalizer.normalize(pass, Normalizer.Form.NFKC)
        } else {
            pass
        }
        val spec = PBEKeySpec(effective.toCharArray(), salt, iterations, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec).encoded
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD("QSCW2".toByteArray(Charsets.US_ASCII))
        val body = "QSCW2".toByteArray(Charsets.US_ASCII) + salt + nonce +
            cipher.doFinal(plaintext)
        return Base64.getEncoder().encodeToString(body)
    }

    private fun decryptQscw2(payload: String, iterations: Int, pass: String): ByteArray {
        val raw = Base64.getDecoder().decode(payload)
        val body = raw.copyOfRange(5, raw.size)
        val fixtureSalt = body.copyOfRange(0, 16)
        val fixtureNonce = body.copyOfRange(16, 28)
        val ciphertext = body.copyOfRange(28, body.size)
        val effective = Normalizer.normalize(pass, Normalizer.Form.NFKC)
        val spec = PBEKeySpec(effective.toCharArray(), fixtureSalt, iterations, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec).encoded
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"),
            GCMParameterSpec(128, fixtureNonce),
        )
        cipher.updateAAD("QSCW2".toByteArray(Charsets.US_ASCII))
        return cipher.doFinal(ciphertext)
    }

    @Test
    fun readsLegacyAndroid200kPayload() {
        val payload = qscw2Payload(200_000, passphrase, normalize = false)
        assertEquals(
            String(plaintext, Charsets.US_ASCII),
            String(WalletCipher.decrypt(payload, passphrase.toCharArray()), Charsets.US_ASCII),
        )
    }

    @Test
    fun readsWeb600kNfkcPayload() {
        val payload = qscw2Payload(600_000, passphrase, normalize = true)
        assertEquals(
            String(plaintext, Charsets.US_ASCII),
            String(WalletCipher.decrypt(payload, passphrase.toCharArray()), Charsets.US_ASCII),
        )
    }

    @Test
    fun newExportsAreReadableAt600k() {
        val payload = WalletCipher.encrypt(plaintext, passphrase.toCharArray())
        // Web/node read path at 600k must open a fresh Android export.
        assertEquals(
            String(plaintext, Charsets.US_ASCII),
            String(decryptQscw2(payload, 600_000, passphrase), Charsets.US_ASCII),
        )
        // And Android must read its own export.
        assertEquals(
            String(plaintext, Charsets.US_ASCII),
            String(WalletCipher.decrypt(payload, passphrase.toCharArray()), Charsets.US_ASCII),
        )
    }

    @Test
    fun wrongPassphraseIsRejected() {
        val payload = qscw2Payload(600_000, passphrase, normalize = true)
        try {
            WalletCipher.decrypt(payload, "wrong passphrase".toCharArray())
            fail("wrong passphrase must not decrypt a QSCW2 payload")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun qscw3IsUnsupportedNotLegacyDecrypted() {
        // QSCW3 (iterative-Keccak node format) must be refused explicitly.
        // Pre-fix core fell through to legacy AES-CTR and returned garbage.
        val raw = "QSCW3".toByteArray(Charsets.US_ASCII) + ByteArray(64) { 7 }
        val payload = Base64.getEncoder().encodeToString(raw)
        try {
            WalletCipher.decrypt(payload, passphrase.toCharArray())
            fail("QSCW3 payload must be refused as unsupported, not legacy-decrypted")
        } catch (e: IllegalArgumentException) {
            val message = (e.message ?: "").lowercase()
            assertTrue(
                "error should name QSCW3/unsupported, was: ${e.message}",
                message.contains("qscw3") || message.contains("unsupported"),
            )
        }
    }

    @Test
    fun unknownQscwMagicIsUnsupported() {
        val raw = "QSCW9".toByteArray(Charsets.US_ASCII) + ByteArray(64) { 3 }
        val payload = Base64.getEncoder().encodeToString(raw)
        try {
            WalletCipher.decrypt(payload, passphrase.toCharArray())
            fail("unknown QSCW* payload must be refused, not legacy-decrypted")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }
}
