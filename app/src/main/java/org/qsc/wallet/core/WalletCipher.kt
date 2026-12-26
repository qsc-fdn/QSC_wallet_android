package org.qsc.wallet.core

import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Wallet payload encryption, interoperable with the web wallet (qsc_core.js)
 * and the node's AESHelper:
 *
 *   QSCW2: base64("QSCW2" || salt16 || nonce12 || AES-256-GCM(ciphertext || tag16))
 *          key = PBKDF2-HMAC-SHA256(NFKC(passphrase) as UTF-8, salt, iterations, 32),
 *          magic as AAD. New writes use 600,000 iterations; reads also accept
 *          the historical 200,000 (NFKC first, then the raw UTF-8 passphrase
 *          historical node/Android writers used).
 *   legacy: base64(iv16 || AES-256-CTR(ciphertext)), key = SHA-256(passphrase).
 *          Unauthenticated and read only, and only when the caller explicitly
 *          allows it after warning the user ([decryptDetailed] reports it).
 *   QSCW3 / QSCW4 (and any other QSCW* magic): recognised explicitly and
 *          refused as unsupported. They must never fall through to the
 *          legacy CTR path, which would decrypt them to garbage.
 *
 * PBKDF2 is implemented directly over HmacSHA256 so the passphrase encoding
 * is exactly UTF-8 on every platform; PBEKeySpec's char-to-byte conversion
 * is provider-dependent for non-ASCII passphrases.
 */
object WalletCipher {
    private const val MAGIC_TEXT = "QSCW2"
    private val MAGIC = MAGIC_TEXT.toByteArray(Charsets.US_ASCII)
    private const val SALT_SIZE = 16
    private const val NONCE_SIZE = 12
    private const val TAG_SIZE = 16
    private const val LEGACY_IV_SIZE = 16

    /** Iterations for new writes (OWASP recommendation for PBKDF2-HMAC-SHA256). */
    const val ITERATIONS_NEW = 600_000

    /** Iterations historical QSCW2 writers used; still accepted on read. */
    const val ITERATIONS_OLD = 200_000

    /** A recognised wallet payload format this wallet cannot decrypt. */
    class UnsupportedFormatException(message: String) : IllegalArgumentException(message)

    /** Decrypted payload plus how it was protected, so callers can warn. */
    data class Decrypted(
        val plaintext: ByteArray,
        /** True for the unauthenticated legacy AES-CTR format. */
        val legacy: Boolean,
        /** "QSCW2" or "legacy". */
        val format: String,
    )

    fun encrypt(plaintext: ByteArray, passphrase: CharArray): String {
        require(passphrase.isNotEmpty()) { "a passphrase is required" }
        val random = SecureRandom()
        val salt = ByteArray(SALT_SIZE).also(random::nextBytes)
        val nonce = ByteArray(NONCE_SIZE).also(random::nextBytes)
        val key = deriveKey(normalizedUtf8(passphrase), salt, ITERATIONS_NEW)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_SIZE * 8, nonce))
        cipher.updateAAD(MAGIC)
        val encrypted = cipher.doFinal(plaintext)
        val body = MAGIC + salt + nonce + encrypted
        return Base64.getEncoder().encodeToString(body)
    }

    /**
     * Decrypt, reporting the format. Legacy AES-CTR payloads are refused
     * unless [allowLegacy] is true; the caller is expected to have warned
     * the user first and to surface [Decrypted.legacy] afterwards.
     * QSCW3/QSCW4 payloads throw [UnsupportedFormatException].
     */
    fun decryptDetailed(payload: String, passphrase: CharArray, allowLegacy: Boolean = false): Decrypted {
        val raw = decodeBase64(payload)
        val magic = magicOf(raw)
        if (magic != null && magic != MAGIC_TEXT) {
            throw UnsupportedFormatException(
                "this is a $magic wallet file, which this wallet does not support yet. " +
                    "Open it in the app that created it and export the secret key or recovery phrase instead.",
            )
        }
        if (magic == MAGIC_TEXT) {
            val body = raw.copyOfRange(MAGIC.size, raw.size)
            require(body.size >= SALT_SIZE + NONCE_SIZE + TAG_SIZE) { "the encrypted payload is truncated" }
            val salt = body.copyOfRange(0, SALT_SIZE)
            val nonce = body.copyOfRange(SALT_SIZE, SALT_SIZE + NONCE_SIZE)
            val ciphertext = body.copyOfRange(SALT_SIZE + NONCE_SIZE, body.size)
            // 600k NFKC (current), 200k NFKC (historical web), then 200k raw
            // UTF-8 (historical node/Android). Identical attempts (the usual
            // ASCII case) are tried once.
            val normalized = normalizedUtf8(passphrase)
            val rawPassphrase = utf8(passphrase)
            val attempts = ArrayList<Pair<Int, ByteArray>>(3)
            attempts += ITERATIONS_NEW to normalized
            attempts += ITERATIONS_OLD to normalized
            if (!rawPassphrase.contentEquals(normalized)) {
                attempts += ITERATIONS_OLD to rawPassphrase
            }
            for ((iterations, passwordBytes) in attempts) {
                val key = deriveKey(passwordBytes, salt, iterations)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    SecretKeySpec(key, "AES"),
                    GCMParameterSpec(TAG_SIZE * 8, nonce),
                )
                cipher.updateAAD(MAGIC)
                try {
                    return Decrypted(cipher.doFinal(ciphertext), legacy = false, format = MAGIC_TEXT)
                } catch (_: Exception) {
                    // Wrong key for this attempt; try the next historical form.
                }
            }
            throw IllegalArgumentException("wrong passphrase or corrupted wallet")
        }
        if (!allowLegacy) {
            throw IllegalArgumentException(
                "this is a legacy wallet file with unauthenticated encryption. " +
                    "Confirm the warning to import it.",
            )
        }
        require(raw.size > LEGACY_IV_SIZE) { "the encrypted payload is truncated" }
        val iv = raw.copyOfRange(0, LEGACY_IV_SIZE)
        val ciphertext = raw.copyOfRange(LEGACY_IV_SIZE, raw.size)
        val key = MessageDigest.getInstance("SHA-256").digest(utf8(passphrase))
        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return Decrypted(cipher.doFinal(ciphertext), legacy = true, format = "legacy")
    }

    /**
     * Decrypt a QSCW2 payload. Kept for compatibility; legacy payloads are
     * refused here (use [decryptDetailed] with an explicit warning flow).
     */
    fun decrypt(payload: String, passphrase: CharArray): ByteArray =
        decryptDetailed(payload, passphrase, allowLegacy = false).plaintext

    /** True for a QSCW3/QSCW4 (or other QSCW*) payload this wallet cannot read. */
    fun isUnsupportedPayload(value: String?): Boolean {
        if (value.isNullOrBlank()) return false
        return try {
            val magic = magicOf(Base64.getDecoder().decode(value.trim()))
            magic != null && magic != MAGIC_TEXT
        } catch (_: Exception) {
            false
        }
    }

    /** True for a payload with no QSCW magic, i.e. the legacy AES-CTR form. */
    fun isLegacyPayload(value: String?): Boolean {
        if (value.isNullOrBlank()) return false
        return try {
            val raw = Base64.getDecoder().decode(value.trim())
            magicOf(raw) == null && raw.size > LEGACY_IV_SIZE
        } catch (_: Exception) {
            false
        }
    }

    fun isEncryptedPayload(value: String?): Boolean {
        if (value.isNullOrBlank()) return false
        return try {
            val raw = Base64.getDecoder().decode(value.trim())
            when (magicOf(raw)) {
                MAGIC_TEXT -> raw.size >= MAGIC.size + SALT_SIZE + NONCE_SIZE + TAG_SIZE
                // Recognised but unsupported formats are still encrypted
                // payloads; decryptDetailed refuses them explicitly.
                null -> raw.size > LEGACY_IV_SIZE
                else -> true
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun decodeBase64(payload: String): ByteArray = try {
        Base64.getDecoder().decode(payload.trim())
    } catch (_: IllegalArgumentException) {
        throw IllegalArgumentException("the encrypted payload is not valid base64")
    }

    /** "QSCW" + digit prefix of [raw], or null if there is none. */
    private fun magicOf(raw: ByteArray): String? {
        if (raw.size < MAGIC.size) return null
        val head = String(raw.copyOfRange(0, MAGIC.size), Charsets.US_ASCII)
        return if (head.startsWith("QSCW") && head[4].isDigit()) head else null
    }

    private fun normalizedUtf8(passphrase: CharArray): ByteArray =
        Normalizer.normalize(String(passphrase), Normalizer.Form.NFKC).toByteArray(Charsets.UTF_8)

    private fun utf8(chars: CharArray): ByteArray = String(chars).toByteArray(Charsets.UTF_8)

    /** PBKDF2-HMAC-SHA256 with a 32-byte output (one block is enough). */
    private fun deriveKey(passwordBytes: ByteArray, salt: ByteArray, iterations: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        // HMAC with an empty key is well-defined (zero-padded); SecretKeySpec
        // rejects empty keys, so substitute the equivalent zero block.
        val keyBytes = if (passwordBytes.isEmpty()) ByteArray(64) else passwordBytes
        mac.init(SecretKeySpec(keyBytes, "HmacSHA256"))
        mac.update(salt)
        var block = mac.doFinal(byteArrayOf(0, 0, 0, 1))
        val out = block.copyOf()
        repeat(iterations - 1) {
            block = mac.doFinal(block)
            for (i in out.indices) {
                out[i] = (out[i].toInt() xor block[i].toInt()).toByte()
            }
        }
        return out
    }
}
