package org.qsc.wallet.core

import org.bouncycastle.crypto.digests.SHAKEDigest
import java.security.MessageDigest

/**
 * Fixed QSC BIP39 key derivation rule (V1), identical to the node
 * (qsc/crypto/bip39_derivation.py).
 *
 * 1. QSC wallet seed: SHAKE256("QSC-BIP39-SEED-V1" || index_be32 || BIP39 seed), 48 bytes.
 * 2. Scheme seed: SHA-256 for ML-DSA (32 bytes) or SHAKE256 for SLH-DSA (96 bytes) of
 *    the scheme tag || scheme id || QSC wallet seed.
 */
object Bip39Derivation {
    private val WALLET_SEED_TAG = "QSC-BIP39-SEED-V1".toByteArray(Charsets.US_ASCII)
    private val ML_DSA_TAG = "QSC-BIP39-ML-DSA-V1".toByteArray(Charsets.US_ASCII)
    private val SLH_DSA_TAG = "QSC-BIP39-SLH-DSA-V1".toByteArray(Charsets.US_ASCII)
    private const val WALLET_SEED_SIZE = 48
    private const val ML_DSA_SEED_SIZE = 32
    private const val SLH_DSA_SEED_SIZE = 96
    const val MAX_INDEX = 0xFFFFFFFFL

    fun validateIndex(index: Long): Long {
        require(index in 0..MAX_INDEX) { "Key index must be between 0 and 4294967295" }
        return index
    }

    fun walletSeed(bip39Seed: ByteArray, index: Long): ByteArray {
        require(bip39Seed.size == 64) { "BIP39 seed must be 64 bytes" }
        validateIndex(index)
        val digest = SHAKEDigest(256)
        digest.update(WALLET_SEED_TAG, 0, WALLET_SEED_TAG.size)
        val indexBytes = byteArrayOf(
            (index ushr 24).toByte(),
            (index ushr 16).toByte(),
            (index ushr 8).toByte(),
            index.toByte(),
        )
        digest.update(indexBytes, 0, 4)
        digest.update(bip39Seed, 0, bip39Seed.size)
        val out = ByteArray(WALLET_SEED_SIZE)
        digest.doFinal(out, 0, out.size)
        return out
    }

    fun schemeSeed(walletSeed: ByteArray, scheme: SignatureScheme): ByteArray {
        require(walletSeed.size == WALLET_SEED_SIZE) { "QSC wallet seed must be 48 bytes" }
        return if (scheme == SignatureScheme.SLH_DSA_SHA2_256S) {
            val data = SLH_DSA_TAG + byteArrayOf(scheme.id.toByte()) + walletSeed
            val digest = SHAKEDigest(256)
            digest.update(data, 0, data.size)
            val out = ByteArray(SLH_DSA_SEED_SIZE)
            digest.doFinal(out, 0, out.size)
            out
        } else {
            MessageDigest.getInstance("SHA-256")
                .digest(ML_DSA_TAG + byteArrayOf(scheme.id.toByte()) + walletSeed)
                .also { require(it.size == ML_DSA_SEED_SIZE) }
        }
    }

    fun deriveKey(
        phrase: String,
        scheme: SignatureScheme,
        index: Long = 0,
        passphrase: String = "",
    ): WalletCrypto.GeneratedKey {
        val normalized = Bip39.normalizeMnemonic(phrase)
        Bip39.mnemonicToEntropy(normalized)
        validateIndex(index)
        val seed = Bip39.mnemonicToSeed(normalized, passphrase)
        val walletSeed = walletSeed(seed, index)
        return WalletCrypto.fromSeed(scheme, schemeSeed(walletSeed, scheme))
    }
}
