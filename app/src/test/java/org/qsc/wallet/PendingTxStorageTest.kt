package org.qsc.wallet

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.qsc.wallet.data.PendingTx
import org.qsc.wallet.data.WalletRepository
import org.robolectric.annotation.Config

/** Storage tests for pending transactions in the real repository (SharedPreferences). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class PendingTxStorageTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private val tx1 = PendingTx(
        txHash = "11".repeat(32),
        senderAddress = TEST_ADDRESS,
        recipient = OTHER_ADDRESS,
        amountShor = 1_234_567_890L,
        feeShor = 500L,
        feeCapShor = 9_999L,
        submittedAtMs = 1_700_000_000_000L,
    )
    private val tx2 = PendingTx(
        txHash = "22".repeat(32),
        senderAddress = TEST_ADDRESS,
        recipient = OTHER_ADDRESS,
        amountShor = 42L,
        feeShor = 0L,
        feeCapShor = 0L,
        submittedAtMs = 1_700_000_100_000L,
    )

    @Test
    fun emptyByDefault() {
        val repo = WalletRepository(context)
        assertTrue(repo.loadPending().isEmpty())
    }

    @Test
    fun savedPendingRoundTrips() {
        val repo = WalletRepository(context)
        repo.savePending(listOf(tx1, tx2))
        assertEquals(listOf(tx1, tx2), repo.loadPending())
    }

    @Test
    fun savedPendingSurvivesNewRepositoryInstance() {
        WalletRepository(context).savePending(listOf(tx1))
        assertEquals(listOf(tx1), WalletRepository(context).loadPending())
    }

    @Test
    fun emptyListClearsPending() {
        val repo = WalletRepository(context)
        repo.savePending(listOf(tx1))
        repo.savePending(emptyList())
        assertTrue(repo.loadPending().isEmpty())
    }

    @Test
    fun corruptStoredJsonGivesEmptyList() {
        context.getSharedPreferences("qsc-wallet", Context.MODE_PRIVATE)
            .edit()
            .putString("pending_txs", "{not a json array")
            .commit()
        assertTrue(WalletRepository(context).loadPending().isEmpty())
    }

    @Test
    fun deleteWalletClearsPending() {
        val repo = WalletRepository(context)
        repo.savePending(listOf(tx1))
        repo.deleteWallet()
        assertTrue(repo.loadPending().isEmpty())
    }
}
