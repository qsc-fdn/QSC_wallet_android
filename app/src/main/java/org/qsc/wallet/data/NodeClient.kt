package org.qsc.wallet.data

import com.google.protobuf.ByteString
import io.grpc.ManagedChannel
import io.grpc.StatusRuntimeException
import io.grpc.okhttp.OkHttpChannelBuilder
import org.qsc.wallet.core.Hex
import org.qsc.wallet.core.QscAddress
import org.qsc.wallet.core.TransactionCodec
import org.qsc.wallet.proto.GetAddressStateReq
import org.qsc.wallet.proto.GetBlockByNumberReq
import org.qsc.wallet.proto.GetNodeStateReq
import org.qsc.wallet.proto.GetTransactionsByAddressReq
import org.qsc.wallet.proto.GetTransactionResp
import org.qsc.wallet.proto.PublicAPIGrpc
import org.qsc.wallet.proto.PushTransactionReq
import org.qsc.wallet.proto.Transaction
import org.qsc.wallet.proto.TransferCoinsReq
import java.io.Closeable
import java.math.BigInteger
import java.util.concurrent.TimeUnit

data class NodeStatus(
    val height: Long,
    val finalizedHeight: Long,
    val baseFee: Long,
    val synced: Boolean,
    val version: String,
    val networkId: String,
)

data class AccountState(
    val balance: Long,
    val staked: Long,
    val unbonding: Long,
    val unbondingHeight: Long,
    val pendingReward: Long,
    val nonce: Long,
    val transactionCount: Long,
)

data class HistoryItem(
    val txHash: String,
    val incoming: Boolean,
    val amountShor: Long,
    val counterparty: String,
    val timestampSeconds: Long,
    val confirmations: Long,
)

/** History plus whether it is known complete; partial is never passed off as complete. */
data class HistoryResult(
    val items: List<HistoryItem>,
    val complete: Boolean,
)

data class PushOutcome(
    val submitted: Boolean,
    val code: String,
    val description: String,
    val txHash: String,
)

/**
 * gRPC client for one node endpoint. Transport security comes from the
 * endpoint: grpcs:// uses TLS with system trust and hostname verification;
 * plaintext is only used for an explicitly acknowledged grpc:// (or
 * acknowledged bare) endpoint — an unacknowledged plaintext endpoint is
 * refused here as well as in the repository, so no code path can silently
 * fall back to cleartext.
 *
 * All node-reported uint64 values are range-checked: a value that does not
 * fit a non-negative Long is an error, never a wrapped/negative amount.
 * Errors propagate to the caller; nothing is masked as zero/empty here.
 */
class NodeClient(private val endpoint: NodeEndpoint) : Closeable {
    private val channel: ManagedChannel = run {
        require(!endpoint.requiresPlaintextAcknowledgement) {
            "this node connection is unencrypted. Confirm the insecure-connection " +
                "warning in Settings, or use a grpcs:// endpoint."
        }
        val builder = OkHttpChannelBuilder.forAddress(endpoint.host, endpoint.port)
            .maxInboundMessageSize(64 * 1024 * 1024)
        if (endpoint.useTls) builder.useTransportSecurity() else builder.usePlaintext()
        builder.build()
    }
    private val stub: PublicAPIGrpc.PublicAPIBlockingStub =
        PublicAPIGrpc.newBlockingStub(channel)

    fun nodeStatus(): NodeStatus {
        val info = stub.withDeadlineAfter(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .getNodeState(GetNodeStateReq.getDefaultInstance())
            .info
        return NodeStatus(
            height = checkedUint64(info.blockHeight, "block height"),
            finalizedHeight = checkedUint64(info.finalizedHeight, "finalized height"),
            baseFee = checkedUint64(info.baseFee, "base fee"),
            synced = info.stateValue == org.qsc.wallet.proto.NodeInfo.State.SYNCED_VALUE,
            version = info.version,
            networkId = info.networkId,
        )
    }

    fun accountState(address: ByteArray): AccountState {
        val request = GetAddressStateReq.newBuilder()
            .setAddress(ByteString.copyFrom(address))
            .setExcludeOtsBitfield(true)
            .setExcludeTransactionHashes(true)
            .build()
        val state = stub.withDeadlineAfter(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .getOptimizedAddressState(request)
            .state
        return AccountState(
            balance = checkedUint64(state.balance, "balance"),
            staked = checkedUint64(state.stakedBalance, "staked balance"),
            unbonding = checkedUint64(state.unbondingBalance, "unbonding balance"),
            unbondingHeight = checkedUint64(state.unbondingHeight, "unbonding height"),
            pendingReward = checkedUint64(state.pendingReward, "pending reward"),
            nonce = checkedUint64(state.nonce, "nonce"),
            transactionCount = checkedUint64(state.transactionHashCount, "transaction count"),
        )
    }

    /**
     * The chain_id the node claims (genesis prev-header hash || genesis
     * header hash). Untrusted: callers must compare it against the pinned
     * mainnet chain_id (TransactionCodec.verifyChainId) before signing.
     */
    /**
     * Chain id the node signs with: config `genesis_prev_headerhash` (the
     * node's `network_id`) || genesis header hash, as in the node's
     * `chainid.derived_chain_id()`. On mainnet the genesis block's own
     * prev-header field equals the config value; on a private devnet they
     * can differ, and the node verifies signatures with the config value, so
     * the client must use it too. It is still only ever compared against the
     * pinned mainnet chain id by the caller, never trusted as a chain claim.
     */
    fun chainId(): ByteArray {
        val info = stub.withDeadlineAfter(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .getNodeState(GetNodeStateReq.getDefaultInstance())
            .info
        val block = stub.withDeadlineAfter(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .getBlockByNumber(GetBlockByNumberReq.newBuilder().setBlockNumber(0).build())
            .block
        val networkId = info.networkId.toByteArray(Charsets.UTF_8)
        val genesisHash = block.header.hashHeader.toByteArray()
        require(networkId.isNotEmpty() && genesisHash.isNotEmpty()) {
            "the node did not return the genesis header or network id"
        }
        return networkId + genesisHash
    }

    fun prepareTransfer(publicKey: ByteArray, to: ByteArray, amountShor: Long, feeShor: Long): Transaction {
        require(amountShor > 0) { "enter an amount greater than zero" }
        require(feeShor >= 0) { "the fee cannot be negative" }
        val request = TransferCoinsReq.newBuilder()
            .addAddressesTo(ByteString.copyFrom(to))
            .addAmounts(amountShor)
            .setFee(feeShor)
            .setXmssPk(ByteString.copyFrom(publicKey))
            .build()
        return stub.withDeadlineAfter(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .transferCoins(request)
            .extendedTransactionUnsigned
            .tx
    }

    fun push(signed: Transaction): PushOutcome {
        val request = PushTransactionReq.newBuilder().setTransactionSigned(signed).build()
        val response = stub.withDeadlineAfter(TIMEOUT_SECONDS, TimeUnit.SECONDS).pushTransaction(request)
        val code = org.qsc.wallet.proto.PushTransactionResp.ResponseCode.forNumber(response.errorCodeValue)
        return PushOutcome(
            submitted = code == org.qsc.wallet.proto.PushTransactionResp.ResponseCode.SUBMITTED,
            code = code?.name ?: "UNKNOWN",
            description = response.errorDescription,
            txHash = Hex.encode(response.txHash.toByteArray()),
        )
    }

    fun history(address: ByteArray, limit: Int = 20): List<HistoryItem> =
        historyResult(address, limit).items

    fun historyResult(address: ByteArray, limit: Int = 20): HistoryResult {
        var complete = true
        val details = try {
            historyPage(address, limit, page = 1)
        } catch (e: StatusRuntimeException) {
            // The node fails the whole page when one stored transaction has no
            // metadata. Read the items one by one; records that still fail
            // make the result explicitly incomplete rather than silently
            // presenting partial history as complete.
            if (e.status.code != io.grpc.Status.Code.UNKNOWN &&
                e.status.code != io.grpc.Status.Code.INTERNAL
            ) {
                throw e
            }
            val oneByOne = historyOneByOne(address, limit)
            complete = oneByOne.complete
            oneByOne.details
        }
        val items = ArrayList<HistoryItem>(details.size)
        for (detail in details) {
            val item = toHistory(detail, address)
            if (item == null) complete = false else items += item
        }
        return HistoryResult(items, complete)
    }

    /**
     * True if a transaction with [txHashHex] (the locally computed hash)
     * appears in the address history the node reports. Used for inclusion
     * confirmation after a send; errors propagate so the caller can keep
     * polling until its deadline instead of treating failure as absence.
     */
    fun hasTransaction(address: ByteArray, txHashHex: String, limit: Int = 50): Boolean {
        val wanted = txHashHex.trim().removePrefix("0x").lowercase()
        val details = try {
            historyPage(address, limit, page = 1, timeoutSeconds = ITEM_TIMEOUT_SECONDS)
        } catch (e: StatusRuntimeException) {
            if (e.status.code != io.grpc.Status.Code.UNKNOWN &&
                e.status.code != io.grpc.Status.Code.INTERNAL
            ) {
                throw e
            }
            historyOneByOne(address, limit).details
        }
        return details.any { detail ->
            Hex.encode(detail.tx.transactionHash.toByteArray()) == wanted
        }
    }

    private fun historyPage(
        address: ByteArray,
        limit: Int,
        page: Int,
        timeoutSeconds: Long = TIMEOUT_SECONDS,
    ): List<GetTransactionResp> {
        // The node counts pages from 1. Page 0 returns an empty list.
        val request = GetTransactionsByAddressReq.newBuilder()
            .setAddress(ByteString.copyFrom(address))
            .setItemPerPage(limit.toLong())
            .setPageNumber(page.toLong())
            .build()
        return stub.withDeadlineAfter(timeoutSeconds, TimeUnit.SECONDS)
            .getTransactionsByAddress(request)
            .transactionsDetailList
    }

    private data class OneByOne(val details: List<GetTransactionResp>, val complete: Boolean)

    private fun historyOneByOne(address: ByteArray, limit: Int): OneByOne {
        val details = ArrayList<GetTransactionResp>(limit)
        var complete = true
        var successes = 0
        var firstFailure: StatusRuntimeException? = null
        for (page in 1..limit) {
            try {
                val request = GetTransactionsByAddressReq.newBuilder()
                    .setAddress(ByteString.copyFrom(address))
                    .setItemPerPage(1)
                    .setPageNumber(page.toLong())
                    .build()
                val one = stub.withDeadlineAfter(ITEM_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .getTransactionsByAddress(request)
                    .transactionsDetailList
                successes++
                if (one.isEmpty()) break
                details.addAll(one)
            } catch (e: StatusRuntimeException) {
                if (firstFailure == null) firstFailure = e
                if (e.status.code == io.grpc.Status.Code.UNAVAILABLE ||
                    e.status.code == io.grpc.Status.Code.DEADLINE_EXCEEDED
                ) {
                    // Transport is gone; further pages will fail the same way.
                    complete = false
                    break
                }
                complete = false
            }
        }
        // If every page failed this is an outage, not an empty history.
        val failure = firstFailure
        if (successes == 0 && failure != null) throw failure
        return OneByOne(details, complete)
    }

    private fun toHistory(detail: GetTransactionResp, address: ByteArray): HistoryItem? {
        val tx = detail.tx
        if (!tx.hasTransfer()) return null
        val tos = tx.transfer.addrsToList
        if (tos.size != tx.transfer.amountsCount) return null
        val index = tos.indexOfFirst { it.toByteArray().contentEquals(address) }
        val incoming = index >= 0
        var amount = BigInteger.ZERO
        for (i in tos.indices) {
            if (!incoming || tos[i].toByteArray().contentEquals(address)) {
                amount += TransactionCodec.unsignedValue(tx.transfer.getAmounts(i))
            }
        }
        if (amount > BigInteger.valueOf(Long.MAX_VALUE)) {
            throw IllegalStateException("the node returned a history amount out of range")
        }
        val counterpartyBytes = if (incoming) {
            detail.addrFrom.toByteArray().takeIf { it.size == QscAddress.ADDRESS_BYTES }
                ?: tx.publicKey.toByteArray()
                    .takeIf { it.isNotEmpty() }
                    ?.let { QscAddress.fromPublicKey(it) }
        } else {
            tos.firstOrNull()?.toByteArray()?.takeIf { it.size == QscAddress.ADDRESS_BYTES }
        }
        val hash = Hex.encode(tx.transactionHash.toByteArray())
        if (hash.isBlank()) return null
        return HistoryItem(
            txHash = hash,
            incoming = incoming,
            amountShor = amount.toLong(),
            counterparty = counterpartyBytes?.let { QscAddress.toQString(it) } ?: "",
            timestampSeconds = checkedUint64(detail.timestamp, "history timestamp"),
            confirmations = checkedUint64(detail.confirmations, "confirmations"),
        )
    }

    private fun checkedUint64(value: Long, what: String): Long {
        if (value < 0) {
            throw IllegalStateException("the node returned a $what out of range")
        }
        return value
    }

    override fun close() {
        channel.shutdown()
        if (!channel.awaitTermination(2, TimeUnit.SECONDS)) channel.shutdownNow()
    }

    private companion object {
        const val TIMEOUT_SECONDS = 60L
        const val ITEM_TIMEOUT_SECONDS = 15L
    }
}
