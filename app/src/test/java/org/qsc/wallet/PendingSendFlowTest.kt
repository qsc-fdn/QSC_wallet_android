package org.qsc.wallet

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.qsc.wallet.data.PendingTx
import org.qsc.wallet.data.SendRefusedException
import org.qsc.wallet.data.SendResult
import org.qsc.wallet.data.SendStatus
import org.qsc.wallet.ui.PENDING_CONFIRM_TIMEOUT_MS
import org.qsc.wallet.ui.PENDING_POLL_MS
import org.qsc.wallet.ui.WalletViewModel
import org.robolectric.annotation.Config

/**
 * Tests the "send in the background" flow of [WalletViewModel]:
 * submit returns at once, the transaction is shown as pending, history is
 * checked in the background, and balance and history refresh on inclusion.
 * The node is replaced by [FakeWalletRepository]; time is virtual.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class PendingSendFlowTest {
    private val dispatcher = StandardTestDispatcher()
    private val scheduler get() = dispatcher.scheduler
    private lateinit var repo: FakeWalletRepository
    private lateinit var vm: WalletViewModel

    private val txHash = "aa".repeat(32)
    private val amount = 1_500_000_000L
    private val feeCap = 10_000L
    private val baseTime = 1_700_000_000_000L

    /** Virtual wall clock that follows the coroutine test scheduler. */
    private fun now(): Long = baseTime + scheduler.currentTime

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        repo = FakeWalletRepository(context)
        repo.sendResult = SendResult(
            txHash = txHash,
            description = "Submitted but not yet confirmed.",
            status = SendStatus.SUBMITTED_UNCONFIRMED,
            feeShor = 100L,
            nonce = 2L,
        )
        vm = WalletViewModel(repo) { now() }
        scheduler.runCurrent()
        vm.unlock()
        scheduler.runCurrent()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun pendingTx(address: String = TEST_ADDRESS, hash: String = txHash) = PendingTx(
        txHash = hash,
        senderAddress = address,
        recipient = OTHER_ADDRESS,
        amountShor = amount,
        feeShor = 100L,
        feeCapShor = feeCap,
        submittedAtMs = now(),
    )

    @Test
    fun unlockLoadsWalletAndBalance() {
        assertFalse(vm.state.value.locked)
        assertEquals(TEST_ADDRESS, vm.state.value.wallet?.address)
        assertTrue(vm.state.value.balanceKnown)
        assertEquals(10_000_000_000L, vm.state.value.balanceShor)
    }

    @Test
    fun submittedSendReturnsAtOnceAndShowsPending() {
        val snapshotsBefore = repo.snapshotCalls
        vm.send(OTHER_ADDRESS, amount, 0L, feeCap)
        scheduler.runCurrent()

        assertFalse(vm.state.value.busy)
        assertNull(vm.state.value.busyLabel)
        assertNull(vm.state.value.error)
        assertNull(vm.state.value.submitUnknown)
        assertEquals(1, repo.sendCalls)
        assertEquals(OTHER_ADDRESS, repo.lastSendRecipient)
        assertEquals(amount, repo.lastSendAmount)
        assertEquals(feeCap, repo.lastSendFeeCap)

        val sent = vm.state.value.sent
        assertNotNull(sent)
        assertEquals(txHash, sent!!.txHash)
        assertEquals(SendStatus.SUBMITTED_UNCONFIRMED, sent.status)

        val pending = vm.state.value.pendingTxns
        assertEquals(1, pending.size)
        assertEquals(txHash, pending[0].txHash)
        assertEquals(TEST_ADDRESS, pending[0].senderAddress)
        assertEquals(OTHER_ADDRESS, pending[0].recipient)
        assertEquals(amount, pending[0].amountShor)
        assertEquals(100L, pending[0].feeShor)
        assertEquals(feeCap, pending[0].feeCapShor)
        assertEquals(pending, repo.savedPending)
        assertEquals(
            "Transaction submitted. It is pending until it is included in a block.",
            vm.state.value.notice,
        )
        // Balance and history are refreshed once right after the submit.
        assertTrue(repo.snapshotCalls > snapshotsBefore)
    }

    @Test
    fun backgroundCheckConfirmsAndRefreshes() {
        vm.send(OTHER_ADDRESS, amount, 0L, feeCap)
        scheduler.runCurrent()
        val snapshotsAfterSend = repo.snapshotCalls

        // First poll: not in history yet, row stays pending.
        scheduler.advanceTimeBy(PENDING_POLL_MS)
        scheduler.runCurrent()
        assertTrue(repo.hasTxCalls >= 1)
        assertEquals(txHash, repo.lastCheckedHash)
        assertEquals(1, vm.state.value.pendingTxns.size)
        assertEquals(1, repo.sendCalls)

        // Chain includes the transaction; next poll confirms it.
        repo.included += txHash
        scheduler.advanceTimeBy(PENDING_POLL_MS)
        scheduler.runCurrent()

        assertTrue(vm.state.value.pendingTxns.isEmpty())
        assertTrue(repo.savedPending.isEmpty())
        assertEquals("Transaction confirmed in your history.", vm.state.value.notice)
        assertTrue(repo.snapshotCalls > snapshotsAfterSend)
        assertEquals(1, repo.sendCalls)
    }

    @Test
    fun readErrorsKeepWaitingThenConfirm() {
        vm.send(OTHER_ADDRESS, amount, 0L, feeCap)
        scheduler.runCurrent()

        repo.hasTxError = IllegalStateException("node unreachable")
        scheduler.advanceTimeBy(PENDING_POLL_MS * 5)
        scheduler.runCurrent()
        // Read errors are not evidence of absence: the row stays pending.
        assertEquals(1, vm.state.value.pendingTxns.size)
        assertNull(vm.state.value.submitUnknown)

        repo.hasTxError = null
        repo.included += txHash
        scheduler.advanceTimeBy(PENDING_POLL_MS)
        scheduler.runCurrent()
        assertTrue(vm.state.value.pendingTxns.isEmpty())
        assertEquals("Transaction confirmed in your history.", vm.state.value.notice)
    }

    @Test
    fun missingTransactionTimesOutAndWarns() {
        vm.send(OTHER_ADDRESS, amount, 0L, feeCap)
        scheduler.runCurrent()
        val snapshotsAfterSend = repo.snapshotCalls

        // Just before the timeout the row is still pending.
        scheduler.advanceTimeBy(PENDING_CONFIRM_TIMEOUT_MS - PENDING_POLL_MS)
        scheduler.runCurrent()
        assertEquals(1, vm.state.value.pendingTxns.size)

        scheduler.advanceTimeBy(PENDING_POLL_MS * 2)
        scheduler.runCurrent()
        assertTrue(vm.state.value.pendingTxns.isEmpty())
        assertTrue(repo.savedPending.isEmpty())
        assertEquals(
            "The node reported the transaction as submitted. It is not confirmed until it appears in your history.",
            vm.state.value.notice,
        )
        assertTrue(repo.snapshotCalls > snapshotsAfterSend)
        assertEquals(1, repo.sendCalls)

        // The monitor has stopped: no more history calls after the timeout.
        val callsAtTimeout = repo.hasTxCalls
        scheduler.advanceTimeBy(PENDING_POLL_MS * 10)
        scheduler.runCurrent()
        assertEquals(callsAtTimeout, repo.hasTxCalls)
    }

    @Test
    fun refusedSendShowsErrorAndNoPendingRow() {
        repo.sendError = SendRefusedException("the node rejected the transaction")
        vm.send(OTHER_ADDRESS, amount, 0L, feeCap)
        scheduler.runCurrent()

        assertFalse(vm.state.value.busy)
        assertEquals("the node rejected the transaction", vm.state.value.error)
        assertNull(vm.state.value.sent)
        assertNull(vm.state.value.submitUnknown)
        assertTrue(vm.state.value.pendingTxns.isEmpty())
        assertTrue(repo.savedPending.isEmpty())
    }

    @Test
    fun unknownOutcomeBlocksResendAndShowsNoPendingRow() {
        repo.sendResult = SendResult(
            txHash = txHash,
            description = "The outcome is unknown",
            status = SendStatus.UNKNOWN,
        )
        vm.send(OTHER_ADDRESS, amount, 0L, feeCap)
        scheduler.runCurrent()

        assertFalse(vm.state.value.busy)
        assertNotNull(vm.state.value.submitUnknown)
        assertNull(vm.state.value.sent)
        assertTrue(vm.state.value.pendingTxns.isEmpty())
        assertTrue(repo.savedPending.isEmpty())

        // A second send is refused while the outcome is unknown.
        vm.send(OTHER_ADDRESS, amount, 0L, feeCap)
        scheduler.runCurrent()
        assertEquals(1, repo.sendCalls)
        assertNotNull(vm.state.value.error)
    }

    @Test
    fun transportFailureAfterPushIsUnknownNotEmpty() {
        repo.sendError = IllegalStateException("connection reset")
        vm.send(OTHER_ADDRESS, amount, 0L, feeCap)
        scheduler.runCurrent()

        assertFalse(vm.state.value.busy)
        assertNotNull(vm.state.value.submitUnknown)
        assertNull(vm.state.value.sent)
        assertTrue(vm.state.value.pendingTxns.isEmpty())
        assertTrue(repo.savedPending.isEmpty())
    }

    @Test
    fun pendingIsRestoredAfterLockAndUnlock() {
        repo.storedPending = listOf(pendingTx())
        vm.lockNow()
        assertTrue(vm.state.value.pendingTxns.isEmpty())

        vm.unlock()
        scheduler.runCurrent()
        assertEquals(1, vm.state.value.pendingTxns.size)
        assertEquals(txHash, vm.state.value.pendingTxns[0].txHash)

        repo.included += txHash
        scheduler.advanceTimeBy(PENDING_POLL_MS)
        scheduler.runCurrent()
        assertTrue(vm.state.value.pendingTxns.isEmpty())
        assertEquals("Transaction confirmed in your history.", vm.state.value.notice)
    }

    @Test
    fun pendingForAnotherWalletIsNotRestored() {
        repo.storedPending = listOf(pendingTx(address = OTHER_ADDRESS))
        vm.unlock()
        scheduler.runCurrent()
        assertTrue(vm.state.value.pendingTxns.isEmpty())
        assertEquals(0, repo.hasTxCalls)
    }

    @Test
    fun lockClearsPendingRowAndStopsChecks() {
        vm.send(OTHER_ADDRESS, amount, 0L, feeCap)
        scheduler.runCurrent()
        val calls = repo.hasTxCalls

        vm.lockNow()
        assertTrue(vm.state.value.pendingTxns.isEmpty())
        scheduler.advanceTimeBy(PENDING_POLL_MS * 5)
        scheduler.runCurrent()
        assertEquals(calls, repo.hasTxCalls)
    }

    @Test
    fun pendingHashAlreadyInHistoryIsNotCheckedAgainOnUnlock() {
        // History has it already (for example the app restarted after the
        // block): the monitor confirms and removes the pending row at once.
        repo.included += txHash
        repo.storedPending = listOf(pendingTx())
        vm.unlock()
        scheduler.runCurrent()
        scheduler.advanceTimeBy(PENDING_POLL_MS)
        scheduler.runCurrent()
        assertTrue(vm.state.value.pendingTxns.isEmpty())
        assertTrue(repo.savedPending.isEmpty())
    }
}
