package org.qsc.wallet.core

import org.bouncycastle.crypto.digests.KeccakDigest
import org.qsc.wallet.proto.Transaction
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

/**
 * Mirrors qsc/core/txs/Transaction.py:
 *
 *   hash     = SHA-256 for envelope version 1, Keccak-512 for version 2.
 *              Version 2 starts at height KECCAK512_ACTIVATION_HEIGHT (3200).
 *   signable = hash("QSC-TX-V2" || chain_id || tx_type(1 byte) || version_be4
 *                   || nonce_be8 || payload_hash || scheme_id_be4)
 *   payload  = master_addr || fee_be8 || message_data || addr_to || amount_be8 ...
 *   tx_hash  = hash(payload_hash || signature || public_key || nonce_be8
 *                   || scheme_id_be4 || version_be4)
 *
 * The chain id is genesis_prev_headerhash || genesis_header_hash.
 */
object TransactionCodec {
    private val DOMAIN = "QSC-TX-V2".toByteArray(Charsets.US_ASCII)
    private const val TRANSFER_TYPE = 1

    const val VERSION_SHA256 = 1
    const val VERSION_KECCAK512 = 2
    const val KECCAK512_ACTIVATION_HEIGHT = 3200L

    /** Envelope version the node requires for a transaction in block [height]. */
    fun versionAt(height: Long): Int =
        if (height >= KECCAK512_ACTIVATION_HEIGHT) VERSION_KECCAK512 else VERSION_SHA256

    fun payloadHash(tx: Transaction): ByteArray {
        require(tx.hasTransfer()) { "the prepared transaction has no transfer body" }
        val out = ByteArrayOutputStream()
        out.write(tx.masterAddr.toByteArray())
        out.write(be8(tx.fee))
        out.write(tx.transfer.messageData.toByteArray())
        val addresses = tx.transfer.addrsToList
        val amounts = tx.transfer.amountsList
        require(addresses.size == amounts.size) { "address and amount counts differ" }
        for (i in addresses.indices) {
            out.write(addresses[i].toByteArray())
            out.write(be8(amounts[i]))
        }
        return hashForVersion(out.toByteArray(), tx.version)
    }

    fun signableHash(tx: Transaction, chainId: ByteArray): ByteArray {
        require(chainId.isNotEmpty()) { "the chain id is empty" }
        val out = ByteArrayOutputStream()
        out.write(DOMAIN)
        out.write(chainId)
        out.write(TRANSFER_TYPE)
        out.write(be4(tx.version))
        out.write(be8(tx.nonce))
        out.write(payloadHash(tx))
        out.write(be4(tx.signatureSchemeValue))
        return hashForVersion(out.toByteArray(), tx.version)
    }

    fun txHash(tx: Transaction, signature: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(payloadHash(tx))
        out.write(signature)
        out.write(tx.publicKey.toByteArray())
        out.write(be8(tx.nonce))
        out.write(be4(tx.signatureSchemeValue))
        out.write(be4(tx.version))
        return hashForVersion(out.toByteArray(), tx.version)
    }

    /**
     * Sets the version, nonce and scheme tag, signs the result, and returns the
     * finished transaction. Call [prepare] first to obtain the transaction from
     * the node.
     */
    fun finalize(
        prepared: Transaction,
        chainId: ByteArray,
        nonce: Long,
        scheme: SignatureScheme,
        secretKey: ByteArray,
        version: Int,
    ): Transaction {
        val tagged = prepared.toBuilder()
            .setVersion(version)
            .setNonce(nonce)
            .setSignatureSchemeValue(scheme.id)
            .build()
        val signable = signableHash(tagged, chainId)
        val signature = WalletCrypto.sign(scheme, secretKey, signable)
        val hash = txHash(tagged, signature)
        return tagged.toBuilder()
            .setSignature(com.google.protobuf.ByteString.copyFrom(signature))
            .setTransactionHash(com.google.protobuf.ByteString.copyFrom(hash))
            .build()
    }

    private fun hashForVersion(data: ByteArray, version: Int): ByteArray =
        if (version >= VERSION_KECCAK512) keccak512(data) else sha256(data)

    private fun be4(value: Int): ByteArray = byteArrayOf(
        (value ushr 24).toByte(),
        (value ushr 16).toByte(),
        (value ushr 8).toByte(),
        value.toByte(),
    )

    private fun be8(value: Long): ByteArray {
        val out = ByteArray(8)
        for (i in 7 downTo 0) {
            out[i] = (value ushr ((7 - i) * 8)).toByte()
        }
        return out
    }

    private fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    private fun keccak512(data: ByteArray): ByteArray {
        val digest = KeccakDigest(512)
        digest.update(data, 0, data.size)
        val out = ByteArray(64)
        digest.doFinal(out, 0)
        return out
    }
}
