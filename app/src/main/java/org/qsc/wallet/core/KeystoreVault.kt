package org.qsc.wallet.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class VaultException(message: String) : Exception(message)

/**
 * The wallet file is encrypted with an AES-256-GCM key that lives in the
 * Android Keystore and cannot be read out of the app process. The file holds
 * the IV followed by the ciphertext; AAD binds the version.
 */
class KeystoreVault(context: Context) {
    private val file = File(context.filesDir, "wallet.vault")

    fun exists(): Boolean = file.exists()

    fun read(): ByteArray? {
        if (!file.exists()) return null
        return try {
            val raw = file.readBytes()
            require(raw.size > NONCE_SIZE) { "wallet file is truncated" }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                secretKey(),
                GCMParameterSpec(TAG_BITS, raw, 0, NONCE_SIZE),
            )
            cipher.updateAAD(AAD)
            cipher.doFinal(raw, NONCE_SIZE, raw.size - NONCE_SIZE)
        } catch (e: Exception) {
            throw VaultException(
                "The wallet could not be unlocked. The Android Keystore key may be invalid. " +
                    "Restore the wallet from an exported backup.",
            )
        }
    }

    fun write(plaintext: ByteArray) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        cipher.updateAAD(AAD)
        val encrypted = cipher.doFinal(plaintext)
        val out = cipher.iv + encrypted
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(out)
        if (!tmp.renameTo(file)) {
            file.writeBytes(out)
            tmp.delete()
        }
    }

    fun clear() {
        file.delete()
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "qsc-wallet-vault-v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val NONCE_SIZE = 12
        const val TAG_BITS = 128
        val AAD = "QSC-WALLET-VAULT-1".toByteArray(Charsets.US_ASCII)
    }
}
