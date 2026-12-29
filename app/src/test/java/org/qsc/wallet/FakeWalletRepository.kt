package org.qsc.wallet

import android.content.Context
import org.qsc.wallet.core.SignatureScheme
import org.qsc.wallet.core.Wallet
import org.qsc.wallet.core.WalletEntry
import org.qsc.wallet.data.AccountState
import org.qsc.wallet.data.HistoryItem
import org.qsc.wallet.data.NodeEndpoint
import org.qsc.wallet.data.NodeStatus
import org.qsc.wallet.data.PendingTx
import org.qsc.wallet.data.RemoteSnapshot
import org.qsc.wallet.data.SendResult
import org.qsc.wallet.data.SendStatus
import org.qsc.wallet.data.WalletRepository
import org.qsc.wallet.ui.i18n.AppLanguage
import org.qsc.wallet.ui.i18n.EnglishTexts
import org.qsc.wallet.ui.i18n.Texts

/** Valid-format QSC address (all lowercase hex is accepted by decode). */
val TEST_ADDRESS: String = "Q" + "ab".repeat(64)
val OTHER_ADDRESS: String = "Q" + "cd".repeat(64)

/** Test wallet entry with fixed keys; the secret key is never used. */
fun testEntry(): WalletEntry = WalletEntry(
    address = TEST_ADDRESS,
    publicKey = ByteArray(32),
    secretKey = ByteArray(32),
    scheme = SignatureScheme.ML_DSA_44,
)

fun testWallet(): Wallet = Wallet(listOf(testEntry()))

/**
 * In-memory stand-in for WalletRepository, used by the ViewModel and UI
 * tests. Only the node and vault calls are replaced; the real SharedPreferences
 * from the superclass is not touched.
 */
class FakeWalletRepository(context: Context) : WalletRepository(context) {
    var openedWallet: Wallet? = testWallet()
    var existingWallet: Boolean = true
    var signedOutFlag: Boolean = false

    var balanceShor: Long = 10_000_000_000L
    var snapshotHistory: List<HistoryItem> = emptyList()
    var snapshotHistoryComplete: Boolean = true
    var snapshotCalls: Int = 0
    var snapshotError: Exception? = null

    var sendCalls: Int = 0
    var sendResult: SendResult = SendResult(
        txHash = "",
        description = "Submitted",
        status = SendStatus.SUBMITTED_UNCONFIRMED,
        feeShor = 100L,
        nonce = 1L,
    )
    var sendError: Exception? = null
    var lastSendRecipient: String? = null
    var lastSendAmount: Long? = null
    var lastSendFeeCap: Long? = null

    var included: MutableSet<String> = mutableSetOf()
    var hasTxError: Exception? = null
    var hasTxCalls: Int = 0
    var lastCheckedHash: String? = null

    var savedPending: List<PendingTx> = emptyList()
    var storedPending: List<PendingTx> = emptyList()

    var endpointChanges: Int = 0
    var signedOutCalls: Int = 0
    var deleteCalls: Int = 0

    override fun texts(): Texts = EnglishTexts

    override fun endpoint(): NodeEndpoint = NodeEndpoint.parse(NodeEndpoint.DEFAULT)

    override fun language(): AppLanguage = AppLanguage.ENGLISH

    override fun hasWallet(): Boolean = existingWallet

    override fun isSignedOut(): Boolean = signedOutFlag

    override fun wallet(): Wallet? = openedWallet

    override suspend fun openSavedWallet(): Wallet? {
        signedOutFlag = false
        return openedWallet
    }

    override fun signOut() {
        signedOutCalls++
        signedOutFlag = true
    }

    override fun deleteWallet() {
        deleteCalls++
        storedPending = emptyList()
    }

    override fun loadPending(): List<PendingTx> = storedPending

    override fun savePending(list: List<PendingTx>) {
        savedPending = list
    }

    override fun setEndpoint(input: String, plaintextAcknowledged: Boolean) {
        endpointChanges++
    }

    override fun acknowledgePlaintextEndpoint() {
        endpointChanges++
    }

    override fun setLanguage(language: AppLanguage) = Unit

    override suspend fun snapshot(): RemoteSnapshot {
        snapshotCalls++
        snapshotError?.let { throw it }
        return RemoteSnapshot(
            status = NodeStatus(
                height = 4000,
                finalizedHeight = 3990,
                baseFee = 1,
                synced = true,
                version = "test",
                networkId = "mainnet",
            ),
            account = AccountState(
                balance = balanceShor,
                staked = 0,
                unbonding = 0,
                unbondingHeight = 0,
                pendingReward = 0,
                nonce = 1,
                transactionCount = 0,
            ),
            history = snapshotHistory,
            historyComplete = snapshotHistoryComplete,
        )
    }

    override suspend fun send(
        recipient: String,
        amountShor: Long,
        feeShor: Long,
        feeCapShor: Long?,
    ): SendResult {
        sendCalls++
        lastSendRecipient = recipient
        lastSendAmount = amountShor
        lastSendFeeCap = feeCapShor
        sendError?.let { throw it }
        return sendResult
    }

    override suspend fun hasTransaction(txHashHex: String): Boolean {
        hasTxCalls++
        lastCheckedHash = txHashHex
        hasTxError?.let { throw it }
        return txHashHex in included
    }
}
