package org.qsc.wallet.core

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Wallet payload encryption as implemented by the node's AESHelper:
 *
 *   v2: base64("QSCW2" || salt16 || nonce12 || AES-256-GCM(ciphertext || tag16))
 *       key = PBKDF2-HMAC-SHA256(passphrase, salt, 200000, 32), magic as AAD
 *   v1: base64(iv16 || AES-256-CTR(ciphertext)), key = SHA-256(passphrase)
 *
 * v1 is read only. New payloads use the authenticated v2 format.
 */
object WalletCipher {
    private const val MAGIC_TEXT = "QSCW2"
    private val MAGIC = MAGIC_TEXT.toByteArray(Charsets.US_ASCII)
    private const val SALT_SIZE = 16
    private const val NONCE_SIZE = 12
    private const val TAG_SIZE = 16
    private const val ITERATIONS = 200_000
    private const val LEGACY_IV_SIZE = 16

    fun encrypt(plaintext: ByteArray, passphrase: CharArray): String {
        require(passphrase.isNotEmpty()) { "a passphrase is required" }
        val random = SecureRandom()
        val salt = ByteArray(SALT_SIZE).also(random::nextBytes)
        val nonce = ByteArray(NONCE_SIZE).also(random::nextBytes)
        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_SIZE * 8, nonce))
        cipher.updateAAD(MAGIC)
        val encrypted = cipher.doFinal(plaintext)
        val body = MAGIC + salt + nonce + encrypted
        return Base64.getEncoder().encodeToString(body)
    }

    fun decrypt(payload: String, passphrase: CharArray): ByteArray {
        val raw = try {
            Base64.getDecoder().decode(payload.trim())
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("the encrypted payload is not valid base64")
        }
        if (raw.hasMagic()) {
            val body = raw.copyOfRange(MAGIC.size, raw.size)
            require(body.size >= SALT_SIZE + NONCE_SIZE + TAG_SIZE) { "the encrypted payload is truncated" }
            val salt = body.copyOfRange(0, SALT_SIZE)
            val nonce = body.copyOfRange(SALT_SIZE, SALT_SIZE + NONCE_SIZE)
            val ciphertext = body.copyOfRange(SALT_SIZE + NONCE_SIZE, body.size)
            val key = deriveKey(passphrase, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_SIZE * 8, nonce))
            cipher.updateAAD(MAGIC)
            return try {
                cipher.doFinal(ciphertext)
            } catch (_: Exception) {
                throw IllegalArgumentException("wrong passphrase or corrupted wallet")
            }
        }
        require(raw.size >= LEGACY_IV_SIZE) { "the encrypted payload is truncated" }
        val iv = raw.copyOfRange(0, LEGACY_IV_SIZE)
        val ciphertext = raw.copyOfRange(LEGACY_IV_SIZE, raw.size)
        val key = MessageDigest.getInstance("SHA-256").digest(utf8(passphrase))
        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(ciphertext)
    }

    fun isEncryptedPayload(value: String?): Boolean {
        if (value.isNullOrBlank()) return false
        return try {
            val raw = Base64.getDecoder().decode(value.trim())
            if (raw.hasMagic()) raw.size >= MAGIC.size + SALT_SIZE + NONCE_SIZE + TAG_SIZE
            else raw.size > LEGACY_IV_SIZE
        } catch (_: Exception) {
            false
        }
    }

    private fun ByteArray.hasMagic(): Boolean =
        size >= MAGIC.size && MAGIC.indices.all { this[it] == MAGIC[it] }

    private fun deriveKey(passphrase: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(passphrase, salt, ITERATIONS, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    private fun utf8(chars: CharArray): ByteArray = String(chars).toByteArray(Charsets.UTF_8)
}
