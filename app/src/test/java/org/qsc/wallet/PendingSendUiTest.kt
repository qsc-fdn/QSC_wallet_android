package org.qsc.wallet

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.qsc.wallet.data.HistoryItem
import org.qsc.wallet.data.PendingTx
import org.qsc.wallet.data.SendResult
import org.qsc.wallet.data.SendStatus
import org.qsc.wallet.ui.WalletUiState
import org.qsc.wallet.ui.WalletViewModel
import org.qsc.wallet.ui.i18n.EnglishTexts
import org.qsc.wallet.ui.i18n.LocalTexts
import org.qsc.wallet.ui.screens.HomeScreen
import org.qsc.wallet.ui.screens.SendScreen
import org.qsc.wallet.ui.theme.QscTheme
import org.robolectric.annotation.Config

/**
 * Headless UI tests for the pending send flow:
 * - the home screen shows a pending row and never duplicates a confirmed row;
 * - the send screen closes itself when the send is submitted.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class PendingSendUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val pendingHash = "ab".repeat(32)
    private val otherHash = "cd".repeat(32)
    private val nowMs = 1_700_000_000_000L

    private fun pending() = PendingTx(
        txHash = pendingHash,
        senderAddress = TEST_ADDRESS,
        recipient = OTHER_ADDRESS,
        amountShor = 1_500_000_000L,
        feeShor = 100L,
        feeCapShor = 10_000L,
        submittedAtMs = nowMs,
    )

    private fun confirmed(hash: String) = HistoryItem(
        txHash = hash,
        incoming = false,
        amountShor = 2_500_000_000L,
        counterparty = OTHER_ADDRESS,
        timestampSeconds = 1_699_999_000L,
        confirmations = 5,
    )

    private fun showHome(state: WalletUiState) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = FakeWalletRepository(context)
        val vm = WalletViewModel(repo)
        rule.setContent {
            CompositionLocalProvider(LocalTexts provides EnglishTexts) {
                QscTheme {
                    HomeScreen(
                        state = state,
                        viewModel = vm,
                        onSend = {},
                        onReceive = {},
                        onSettings = {},
                    )
                }
            }
        }
    }

    @Test
    fun pendingSendIsShownWhenHistoryIsEmpty() {
        showHome(
            WalletUiState(
                wallet = testEntry(),
                balanceKnown = true,
                balanceShor = 10_000_000_000L,
                history = emptyList(),
                pendingTxns = listOf(pending()),
            ),
        )
        rule.waitForIdle()
        rule.onNodeWithText("No transactions yet.").assertDoesNotExist()
        // The activity list is below the balance card: scroll to the row.
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Pending"))
        rule.onAllNodesWithText("Pending").assertCountEquals(1)
        rule.onNodeWithText("−1.5 QSC").assertExists()
    }

    @Test
    fun pendingSendIsShownAboveConfirmedHistory() {
        showHome(
            WalletUiState(
                wallet = testEntry(),
                balanceKnown = true,
                balanceShor = 10_000_000_000L,
                history = listOf(confirmed(otherHash)),
                pendingTxns = listOf(pending()),
            ),
        )
        rule.waitForIdle()
        // Pending row on top, confirmed row below it.
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Pending"))
        rule.onNodeWithText("Pending").assertExists()
        rule.onNodeWithText("−1.5 QSC").assertExists()
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("−2.5 QSC"))
        rule.onNodeWithText("−2.5 QSC").assertExists()
    }

    @Test
    fun confirmedTransactionIsNotDuplicatedByPendingEntry() {
        showHome(
            WalletUiState(
                wallet = testEntry(),
                balanceKnown = true,
                balanceShor = 10_000_000_000L,
                history = listOf(confirmed(pendingHash)),
                pendingTxns = listOf(pending()),
            ),
        )
        rule.waitForIdle()
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("−2.5 QSC"))
        rule.onAllNodesWithText("Pending").assertCountEquals(0)
        rule.onAllNodesWithText("Sent").assertCountEquals(1)
    }

    @Test
    fun sendScreenClosesWhenSendIsSubmitted() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = FakeWalletRepository(context)
        val vm = WalletViewModel(repo)
        var closed = false
        rule.setContent {
            CompositionLocalProvider(LocalTexts provides EnglishTexts) {
                QscTheme {
                    SendScreen(
                        state = WalletUiState(
                            wallet = testEntry(),
                            balanceKnown = true,
                            balanceShor = 10_000_000_000L,
                            baseFeeShor = 1L,
                            pendingTxns = listOf(pending()),
                            sent = SendResult(
                                txHash = pendingHash,
                                description = "Submitted but not yet confirmed.",
                                status = SendStatus.SUBMITTED_UNCONFIRMED,
                                feeShor = 100L,
                                nonce = 2L,
                            ),
                        ),
                        viewModel = vm,
                        onBack = { closed = true },
                    )
                }
            }
        }
        rule.waitForIdle()
        assertTrue(closed)
        rule.onNodeWithText("Confirm transfer").assertDoesNotExist()
    }
}
