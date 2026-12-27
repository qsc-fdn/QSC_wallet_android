package org.qsc.wallet.core

import org.bouncycastle.crypto.digests.KeccakDigest
import org.qsc.wallet.proto.Transaction
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.MessageDigest

/**
 * Mirrors qsc/core/txs/Transaction.py:
 *
 *   signable = Keccak-512("QSC-TX-V2" || chain_id || tx_type(1 byte)
 *                   || version_be4 || nonce_be8 || payload_hash || scheme_id_be4)
 *   payload  = master_addr || fee_be8 || message_data || addr_to || amount_be8 ...
 *   tx_hash  = Keccak-512(payload_hash || signature || public_key || nonce_be8
 *                   || scheme_id_be4 || version_be4)
 *
 * Signing policy (ported from the web wallet, qsc_core.js):
 * - Only envelope version 2 is ever signed. Version 1 is a refused downgrade,
 *   whatever height a node claims.
 * - The chain_id is pinned to QSC mainnet in this client. A node-supplied
 *   chain_id is only ever compared against the pin, never trusted.
 * - A node-prepared transaction is verified field by field against the
 *   user-confirmed intent before signing ([verifyPrepared]); signing a
 *   prepared transaction any other way is not supported.
 */
object TransactionCodec {
    private val DOMAIN = "QSC-TX-V2".toByteArray(Charsets.US_ASCII)
    private const val TRANSFER_TYPE = 1

    const val VERSION_SHA256 = 1
    const val VERSION_KECCAK512 = 2
    const val KECCAK512_ACTIVATION_HEIGHT = 3200L

    /**
     * Pinned QSC mainnet chain_id (82 bytes: genesis prev-header hash ||
     * genesis header hash, verified against mainnet genesis; same pin as
     * the web wallet's MAINNET_CHAIN_ID in qsc_core.js).
     */
    const val MAINNET_CHAIN_ID_HEX: String =
        "696e20746865206d6964646c65206f6620657665727920646966666963756c747920" +
            "6c696573206f70706f7274756e697479d87c255152c7100a42ede40210c61c94574" +
            "087fe48ec18e3dc7778af7a0977f7"

    /** Fresh copy of the pinned mainnet chain_id bytes. */
    val mainnetChainId: ByteArray get() = Hex.decode(MAINNET_CHAIN_ID_HEX)

    /** chain_id length: genesis prev-header hash (50 bytes) || header hash (32). */
    const val CHAIN_ID_SIZE = 82

    /** Blank-fee cap bounds in shor: at most 0.01 QSC, at least 0.001 QSC. */
    const val BLANK_FEE_CAP_MAX_SHOR = 10_000_000L
    const val BLANK_FEE_CAP_MIN_SHOR = 1_000_000L

    /**
     * Fee cap when the user left the fee blank, from local constants only
     * (never node-supplied base_fee/size, which a lying node could inflate
     * to raise its own cap): 5% of the amount, floored at 0.001 QSC so a
     * tiny payment can still pay a real network fee, capped at 0.01 QSC.
     * Same rule as the web wallet's blankFeeCap.
     */
    fun blankFeeCap(amountShor: Long): Long {
        require(amountShor > 0) { "enter an amount greater than zero" }
        val byAmount = amountShor / 20
        val cap = maxOf(byAmount, BLANK_FEE_CAP_MIN_SHOR)
        return minOf(cap, BLANK_FEE_CAP_MAX_SHOR)
    }

    /** Interpret a protobuf uint64 (carried in a signed Long) as unsigned. */
    fun unsignedValue(value: Long): BigInteger =
        if (value >= 0) BigInteger.valueOf(value)
        else BigInteger.valueOf(value and Long.MAX_VALUE).setBit(63)

    /** Envelope version the node requires for a transaction in block [height]. */
    fun versionAt(height: Long): Int =
        if (height >= KECCAK512_ACTIVATION_HEIGHT) VERSION_KECCAK512 else VERSION_SHA256

    /**
     * Check a node-claimed chain_id against the pin. Returns the pinned
     * chain_id to sign with; throws on any mismatch, so a signature is
     * never produced for a chain this wallet is not configured for.
     *
     * [expected] defaults to the mainnet pin and is only overridden by
     * integration tests that run against a private devnet. Production code
     * (WalletRepository.send) never passes it.
     */
    fun verifyChainId(nodeChainId: ByteArray, expected: ByteArray = mainnetChainId): ByteArray {
        val pinned = expected
        require(pinned.isNotEmpty()) { "the expected chain id is invalid. Nothing was signed." }
        require(MessageDigest.isEqual(nodeChainId, pinned)) {
            "the node is on a different chain than this wallet is configured for. Nothing was signed."
        }
        return pinned
    }

    /** What the user confirmed on the send screen. Nothing here comes from the node. */
    data class Intent(
        val fromAddress: ByteArray,
        val publicKey: ByteArray,
        val scheme: SignatureScheme,
        val toAddress: ByteArray,
        val amountShor: Long,
        val feeCapShor: Long,
        val expectedNonce: Long,
    )

    /** A prepared transaction that passed [verifyPrepared], ready to sign. */
    data class Verified(
        val taggedTx: Transaction,
        val signableHash: ByteArray,
        val feeShor: Long,
        val nonce: Long,
    )

    /**
     * Verify a node-prepared transfer against [intent] and return the exact
     * transaction to sign (version/nonce/scheme tagged locally). Throws
     * [IllegalArgumentException] on any mismatch; the caller must not sign
     * when this throws.
     *
     * The node may leave version/nonce/scheme unset (0); if it sets them,
     * they must already equal the locally expected values. Every other
     * field must match the intent exactly: single output to the intended
     * recipient for the intended amount, fee at or under the cap, this
     * wallet's public key, empty masterAddr/messageData/signature/tx-hash,
     * and no unknown protobuf fields. The signable hash is recomputed
     * locally under the pinned chain_id; if [claimedSignableHash] is
     * supplied (a hash the node asserted) it must equal the recomputed one.
     */
    fun verifyPrepared(
        prepared: Transaction,
        intent: Intent,
        claimedSignableHash: ByteArray? = null,
        chainId: ByteArray = mainnetChainId,
    ): Verified {
        fun fail(message: String): Nothing =
            throw IllegalArgumentException("$message Nothing was signed.")

        require(intent.amountShor > 0) { "enter an amount greater than zero" }
        require(intent.feeCapShor >= 0) { "the fee cannot be negative" }
        require(intent.expectedNonce > 0) { "the expected nonce is invalid" }
        require(intent.toAddress.size == QscAddress.ADDRESS_BYTES) { "the recipient address is invalid" }
        require(intent.publicKey.size == intent.scheme.publicKeySize) { "the public key is invalid" }
        if (!QscAddress.fromPublicKey(intent.publicKey).contentEquals(intent.fromAddress)) {
            fail("The sending address does not match this wallet's key.")
        }

        if (!prepared.unknownFields.asMap().isEmpty()) {
            fail("The prepared transaction has unexpected fields.")
        }
        if (!prepared.hasTransfer()) {
            fail("The prepared transaction is not a transfer.")
        }
        val transfer = prepared.transfer
        if (!transfer.unknownFields.asMap().isEmpty()) {
            fail("The prepared transaction has unexpected fields.")
        }
        if (!prepared.masterAddr.isEmpty) {
            fail("The prepared transaction spends from another account.")
        }
        if (!transfer.messageData.isEmpty) {
            fail("The prepared transaction carries unexpected data.")
        }
        if (!prepared.signature.isEmpty || !prepared.transactionHash.isEmpty) {
            fail("The prepared transaction is already signed.")
        }
        if (!prepared.publicKey.toByteArray().contentEquals(intent.publicKey)) {
            fail("The prepared transaction is not for this wallet.")
        }
        // The node's TransferCoins prepares an unsigned transfer with its
        // default legacy envelope version (1) or leaves it unset (0); the
        // wallet stamps the current v2 envelope itself below, and only after
        // the node height check (>= KECCAK512_ACTIVATION_HEIGHT) passed. Any
        // other version is refused.
        if (prepared.version != 0 &&
            prepared.version != VERSION_SHA256 &&
            prepared.version != VERSION_KECCAK512
        ) {
            fail("The prepared transaction uses an envelope version this wallet refuses to sign.")
        }
        if (prepared.signatureSchemeValue != 0 &&
            prepared.signatureSchemeValue != intent.scheme.id
        ) {
            fail("The prepared transaction names the wrong signature scheme.")
        }
        if (prepared.nonce != 0L && prepared.nonce != intent.expectedNonce) {
            fail("The prepared transaction has an unexpected nonce.")
        }
        if (transfer.addrsToCount != 1 || transfer.amountsCount != 1) {
            fail("The prepared transaction does not have exactly one payment.")
        }
        if (!transfer.getAddrsTo(0).toByteArray().contentEquals(intent.toAddress)) {
            fail("The prepared transaction pays a different address.")
        }
        val amount = transfer.getAmounts(0)
        if (amount < 0 || amount != intent.amountShor) {
            fail("The prepared transaction pays a different amount.")
        }
        val fee = prepared.fee
        if (fee < 0 || unsignedValue(fee) > BigInteger.valueOf(intent.feeCapShor)) {
            fail("The prepared fee is above your limit.")
        }

        val tagged = prepared.toBuilder()
            .setVersion(VERSION_KECCAK512)
            .setNonce(intent.expectedNonce)
            .setSignatureSchemeValue(intent.scheme.id)
            .build()
        val recomputed = signableHash(tagged, chainId)
        if (claimedSignableHash != null &&
            !MessageDigest.isEqual(recomputed, claimedSignableHash)
        ) {
            fail("The prepared transaction hash does not match its contents.")
        }
        return Verified(
            taggedTx = tagged,
            signableHash = recomputed,
            feeShor = fee,
            nonce = intent.expectedNonce,
        )
    }

    /**
     * Sign a [Verified] transaction. The signable hash is recomputed and
     * must still equal the verified one, so nothing can be swapped between
     * verification and signing. The returned transaction carries the
     * locally computed tx hash.
     */
    fun signVerified(
        verified: Verified,
        scheme: SignatureScheme,
        secretKey: ByteArray,
        chainId: ByteArray = mainnetChainId,
    ): Transaction {
        val tagged = verified.taggedTx
        require(tagged.version == VERSION_KECCAK512) { "only version 2 transactions are signed" }
        require(tagged.signatureSchemeValue == scheme.id) { "the signature scheme does not match" }
        val recomputed = signableHash(tagged, chainId)
        require(MessageDigest.isEqual(recomputed, verified.signableHash)) {
            "the transaction changed after verification. Nothing was signed."
        }
        val signature = WalletCrypto.sign(scheme, secretKey, recomputed)
        val hash = txHash(tagged, signature)
        return tagged.toBuilder()
            .setSignature(com.google.protobuf.ByteString.copyFrom(signature))
            .setTransactionHash(com.google.protobuf.ByteString.copyFrom(hash))
            .build()
    }

    /**
     * Serialized size the signed form of [taggedTx] will have, without
     * signing: signature and tx-hash lengths are fixed for a scheme, so
     * zero-filled placeholders of the right length give the exact size.
     * Lets the fee be sized (and capped) before the one signing operation.
     */
    fun estimatedSignedSize(taggedTx: Transaction, scheme: SignatureScheme): Int =
        taggedTx.toBuilder()
            .setSignature(com.google.protobuf.ByteString.copyFrom(ByteArray(scheme.signatureSize)))
            .setTransactionHash(com.google.protobuf.ByteString.copyFrom(ByteArray(64)))
            .build()
            .serializedSize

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

    /**
     * Signable hash under [chainId]. Version 2 only. Production callers use
     * the default pinned mainnet chain id; [verifyChainId] is the gate that
     * binds the override to an explicit expected value.
     */
    fun signableHash(tx: Transaction, chainId: ByteArray = mainnetChainId): ByteArray {
        require(tx.version == VERSION_KECCAK512) {
            "only version 2 transactions are signed"
        }
        require(chainId.isNotEmpty()) {
            "the chain id is invalid. Nothing was signed."
        }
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
     * Legacy entry point kept for source compatibility. It now refuses
     * anything but a version-2 transaction on the pinned chain, but it
     * cannot check the prepared fields against user intent — new code must
     * use [verifyPrepared] + [signVerified] instead.
     */
    @Deprecated("Verify the prepared transaction with verifyPrepared, then signVerified")
    fun finalize(
        prepared: Transaction,
        chainId: ByteArray,
        nonce: Long,
        scheme: SignatureScheme,
        secretKey: ByteArray,
        version: Int,
    ): Transaction {
        require(version == VERSION_KECCAK512) { "only version 2 transactions are signed" }
        require(nonce > 0) { "the nonce is invalid" }
        verifyChainId(chainId)
        require(prepared.hasTransfer()) { "the prepared transaction is not a transfer" }
        require(prepared.unknownFields.asMap().isEmpty()) {
            "the prepared transaction has unexpected fields"
        }
        require(prepared.transfer.unknownFields.asMap().isEmpty()) {
            "the prepared transaction has unexpected fields"
        }
        require(prepared.masterAddr.isEmpty) { "the prepared transaction spends from another account" }
        require(prepared.transfer.messageData.isEmpty) { "the prepared transaction carries unexpected data" }
        require(prepared.signature.isEmpty && prepared.transactionHash.isEmpty) {
            "the prepared transaction is already signed"
        }
        require(prepared.publicKey.size() == scheme.publicKeySize) {
            "the prepared transaction is not for this wallet"
        }
        require(prepared.transfer.addrsToCount == 1 && prepared.transfer.amountsCount == 1) {
            "the prepared transaction does not have exactly one payment"
        }
        val tagged = prepared.toBuilder()
            .setVersion(VERSION_KECCAK512)
            .setNonce(nonce)
            .setSignatureSchemeValue(scheme.id)
            .build()
        val verified = Verified(tagged, signableHash(tagged, mainnetChainId), tagged.fee, nonce)
        return signVerified(verified, scheme, secretKey)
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
