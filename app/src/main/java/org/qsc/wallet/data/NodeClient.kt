package org.qsc.wallet.data

import com.google.protobuf.ByteString
import io.grpc.ManagedChannel
import io.grpc.StatusRuntimeException
import io.grpc.okhttp.OkHttpChannelBuilder
import org.qsc.wallet.core.Hex
import org.qsc.wallet.core.QscAddress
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

data class PushOutcome(
    val submitted: Boolean,
    val code: String,
    val description: String,
    val txHash: String,
)

class NodeClient(endpoint: NodeEndpoint) : Closeable {
    private val channel: ManagedChannel = OkHttpChannelBuilder.forAddress(endpoint.host, endpoint.port)
        .usePlaintext()
        .maxInboundMessageSize(64 * 1024 * 1024)
        .build()
    private val stub: PublicAPIGrpc.PublicAPIBlockingStub =
        PublicAPIGrpc.newBlockingStub(channel)

    fun nodeStatus(): NodeStatus {
        val info = stub.withDeadlineAfter(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .getNodeState(GetNodeStateReq.getDefaultInstance())
            .info
        return NodeStatus(
            height = info.blockHeight,
            finalizedHeight = info.finalizedHeight,
            baseFee = info.baseFee,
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
            balance = state.balance,
            staked = state.stakedBalance,
            unbonding = state.unbondingBalance,
            unbondingHeight = state.unbondingHeight,
            pendingReward = state.pendingReward,
            nonce = state.nonce,
            transactionCount = state.transactionHashCount,
        )
    }

    fun chainId(): ByteArray {
        val block = stub.withDeadlineAfter(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .getBlockByNumber(GetBlockByNumberReq.newBuilder().setBlockNumber(0).build())
            .block
        val previous = block.header.hashHeaderPrev.toByteArray()
        val genesisHash = block.header.hashHeader.toByteArray()
        require(previous.isNotEmpty() && genesisHash.isNotEmpty()) { "the node did not return the genesis header" }
        return previous + genesisHash
    }

    fun prepareTransfer(publicKey: ByteArray, to: ByteArray, amountShor: Long, feeShor: Long): Transaction {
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

    fun history(address: ByteArray, limit: Int = 20): List<HistoryItem> {
        val details = try {
            historyPage(address, limit, page = 1)
        } catch (e: StatusRuntimeException) {
            // The node fails the whole page when one stored transaction has no
            // metadata. Read the items one by one and skip the bad records.
            if (e.status.code != io.grpc.Status.Code.UNKNOWN &&
                e.status.code != io.grpc.Status.Code.INTERNAL
            ) {
                throw e
            }
            historyOneByOne(address, limit)
        }
        return details.mapNotNull { detail -> toHistory(detail, address) }
    }

    private fun historyPage(address: ByteArray, limit: Int, page: Int): List<GetTransactionResp> {
        // The node counts pages from 1. Page 0 returns an empty list.
        val request = GetTransactionsByAddressReq.newBuilder()
            .setAddress(ByteString.copyFrom(address))
            .setItemPerPage(limit.toLong())
            .setPageNumber(page.toLong())
            .build()
        return stub.withDeadlineAfter(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .getTransactionsByAddress(request)
            .transactionsDetailList
    }

    private fun historyOneByOne(address: ByteArray, limit: Int): List<GetTransactionResp> {
        val details = ArrayList<GetTransactionResp>(limit)
        for (page in 1..limit) {
            val one = try {
                val request = GetTransactionsByAddressReq.newBuilder()
                    .setAddress(ByteString.copyFrom(address))
                    .setItemPerPage(1)
                    .setPageNumber(page.toLong())
                    .build()
                stub.withDeadlineAfter(ITEM_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .getTransactionsByAddress(request)
                    .transactionsDetailList
            } catch (e: StatusRuntimeException) {
                if (e.status.code == io.grpc.Status.Code.UNAVAILABLE ||
                    e.status.code == io.grpc.Status.Code.DEADLINE_EXCEEDED
                ) {
                    break
                }
                continue
            } catch (_: Exception) {
                continue
            }
            details.addAll(one)
        }
        return details
    }

    private fun toHistory(detail: GetTransactionResp, address: ByteArray): HistoryItem? {
        val tx = detail.tx
        if (!tx.hasTransfer()) return null
        val tos = tx.transfer.addrsToList
        val index = tos.indexOfFirst { it.toByteArray().contentEquals(address) }
        val incoming = index >= 0
        val amount = if (incoming) {
            tos.withIndex()
                .filter { it.value.toByteArray().contentEquals(address) }
                .sumOf { tx.transfer.getAmounts(it.index) }
        } else {
            tx.transfer.amountsList.sum()
        }
        val counterpartyBytes = if (incoming) {
            detail.addrFrom.toByteArray().takeIf { it.isNotEmpty() }
                ?: QscAddress.fromPublicKey(tx.publicKey.toByteArray())
        } else {
            tos.firstOrNull()?.toByteArray()
        }
        val hash = Hex.encode(tx.transactionHash.toByteArray())
        if (hash.isBlank()) return null
        return HistoryItem(
            txHash = hash,
            incoming = incoming,
            amountShor = amount,
            counterparty = counterpartyBytes?.let { QscAddress.toQString(it) } ?: "",
            timestampSeconds = detail.timestamp,
            confirmations = detail.confirmations,
        )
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
