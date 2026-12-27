package org.qsc.wallet

import com.google.protobuf.ByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.qsc.wallet.core.Hex
import org.qsc.wallet.core.QscAddress
import org.qsc.wallet.core.SignatureScheme
import org.qsc.wallet.core.TransactionCodec
import org.qsc.wallet.proto.Transaction

/**
 * Prepared-transaction substitution refusal (review C1), against the core
 * verification API that landed in parallel:
 * `TransactionCodec.verifyPrepared(prepared, Intent)` +
 * `TransactionCodec.verifyChainId(nodeChainId)` (pinned mainnet chain id).
 * A malicious/MITM node substituting recipient, amount, extra outputs, fee
 * above the cap, masterAddr, messageData, publicKey, nonce, scheme or
 * envelope version must be refused before signing.
 */
class TransactionSubstitutionTest {

    private val publicKey = ByteArray(1312) { 4 }
    private val fromAddress = QscAddress.fromPublicKey(publicKey)
    private val recipient = ByteArray(64) { 2 }
    private val attacker = ByteArray(64) { 3 }
    private val amount = 1_000_000_000L
    private val fee = 10_000L
    private val feeCap = 20_000L
    private val nonce = 7L

    private val intent = TransactionCodec.Intent(
        fromAddress = fromAddress,
        publicKey = publicKey,
        scheme = SignatureScheme.ML_DSA_44,
        toAddress = recipient,
        amountShor = amount,
        feeCapShor = feeCap,
        expectedNonce = nonce,
    )

    private fun prepared(
        masterAddr: ByteArray = ByteArray(0),
        to: List<ByteArray> = listOf(recipient),
        amounts: List<Long> = listOf(amount),
        txFee: Long = fee,
        messageData: ByteArray = ByteArray(0),
        pk: ByteArray = publicKey,
        version: Int = TransactionCodec.VERSION_KECCAK512,
        txNonce: Long = nonce,
        schemeId: Int = SignatureScheme.ML_DSA_44.id,
    ): Transaction {
        val transfer = Transaction.Transfer.newBuilder()
            .setMessageData(ByteString.copyFrom(messageData))
        to.forEach { transfer.addAddrsTo(ByteString.copyFrom(it)) }
        amounts.forEach { transfer.addAmounts(it) }
        return Transaction.newBuilder()
            .setMasterAddr(ByteString.copyFrom(masterAddr))
            .setFee(txFee)
            .setPublicKey(ByteString.copyFrom(pk))
            .setNonce(txNonce)
            .setVersion(version)
            .setSignatureSchemeValue(schemeId)
            .setTransfer(transfer.build())
            .build()
    }

    private fun assertRefused(label: String, tx: Transaction) {
        try {
            TransactionCodec.verifyPrepared(tx, intent)
            fail("substituted transaction must be refused: $label")
        } catch (e: IllegalArgumentException) {
            assertTrue(
                "refusal should state nothing was signed ($label): ${e.message}",
                (e.message ?: "").contains("Nothing was signed"),
            )
        }
    }

    @Test
    fun honestPreparedTransactionVerifies() {
        val verified = TransactionCodec.verifyPrepared(prepared(), intent)
        assertEquals(fee, verified.feeShor)
        assertEquals(nonce, verified.nonce)
        assertEquals(TransactionCodec.VERSION_KECCAK512, verified.taggedTx.version)
        // The node leaves nonce/scheme unset and prepares the unsigned
        // transfer with envelope version 0 or its default legacy version 1;
        // the wallet tags all of them as the current v2 envelope locally.
        val untagged = prepared(version = 0, txNonce = 0, schemeId = 0)
        assertEquals(fee, TransactionCodec.verifyPrepared(untagged, intent).feeShor)
        val nodeDefault = prepared(version = TransactionCodec.VERSION_SHA256, txNonce = 0, schemeId = 0)
        val tagged = TransactionCodec.verifyPrepared(nodeDefault, intent)
        assertEquals(TransactionCodec.VERSION_KECCAK512, tagged.taggedTx.version)
        assertEquals(fee, tagged.feeShor)
    }

    @Test
    fun substitutionsAreRefused() {
        assertRefused("recipient", prepared(to = listOf(attacker)))
        assertRefused("amount", prepared(amounts = listOf(amount * 100)))
        assertRefused(
            "extra output",
            prepared(to = listOf(recipient, attacker), amounts = listOf(amount, amount)),
        )
        assertRefused("fee above cap", prepared(txFee = feeCap + 1))
        assertRefused("fee escalation", prepared(txFee = fee * 1000))
        assertRefused("masterAddr", prepared(masterAddr = attacker))
        assertRefused("messageData", prepared(messageData = "pay attacker".toByteArray()))
        assertRefused("publicKey", prepared(pk = ByteArray(1312) { 8 }))
        assertRefused("nonce", prepared(txNonce = nonce + 1))
        assertRefused("scheme", prepared(schemeId = SignatureScheme.ML_DSA_65.id))
        assertRefused(
            "unknown envelope version",
            prepared(version = 3),
        )
    }

    @Test
    fun chainIdIsPinned() {
        val pinned = TransactionCodec.verifyChainId(TransactionCodec.mainnetChainId)
        assertTrue(pinned.contentEquals(TransactionCodec.mainnetChainId))
        try {
            TransactionCodec.verifyChainId(ByteArray(82) { 9 })
            fail("a foreign chain id must be refused")
        } catch (_: IllegalArgumentException) {
            // expected
        }
        // The default signing path is pinned: a verified transaction hashes
        // under the mainnet pin, never under a node-supplied chain id.
        val verified = TransactionCodec.verifyPrepared(prepared(), intent)
        assertTrue(
            verified.signableHash.contentEquals(
                TransactionCodec.signableHash(prepared(), TransactionCodec.mainnetChainId),
            ),
        )
    }

    @Test
    fun everySubstitutedFieldChangesTheSignedPayload() {
        val honest = prepared()
        val mutations = listOf(
            prepared(to = listOf(attacker)),
            prepared(amounts = listOf(amount * 100)),
            prepared(txFee = fee * 1000),
            prepared(masterAddr = attacker),
            prepared(messageData = "pay attacker".toByteArray()),
        )
        for (mutated in mutations) {
            assertFalse(
                Hex.encode(TransactionCodec.payloadHash(honest)) ==
                    Hex.encode(TransactionCodec.payloadHash(mutated)),
            )
        }
    }

    @Test
    fun publicKeyIsBoundIntoTheTxHash() {
        val signature = ByteArray(2420) { 6 }
        assertFalse(
            Hex.encode(TransactionCodec.txHash(prepared(), signature)) ==
                Hex.encode(
                    TransactionCodec.txHash(prepared(pk = ByteArray(1312) { 8 }), signature),
                ),
        )
    }

    @Test
    fun versionFloorAtActivationHeight() {
        assertEquals(
            TransactionCodec.VERSION_SHA256,
            TransactionCodec.versionAt(TransactionCodec.KECCAK512_ACTIVATION_HEIGHT - 1),
        )
        assertEquals(
            TransactionCodec.VERSION_KECCAK512,
            TransactionCodec.versionAt(TransactionCodec.KECCAK512_ACTIVATION_HEIGHT),
        )
    }
}
