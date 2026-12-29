package org.qsc.wallet.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.qsc.wallet.core.SignatureScheme
import org.qsc.wallet.core.WalletEntry
import org.qsc.wallet.data.HistoryItem
import org.qsc.wallet.data.PendingTx
import org.qsc.wallet.data.SendRefusedException
import org.qsc.wallet.data.SendResult
import org.qsc.wallet.data.SendStatus
import org.qsc.wallet.data.WalletRepository
import org.qsc.wallet.ui.i18n.AppLanguage

data class SubmitUnknown(
    val recipient: String,
    val amountShor: Long,
    val feeCapShor: Long,
    val detail: String?,
)

/**
 * UI state. Security-relevant fields:
 * - [locked]: app-lock gate. While true the wallet UI is not rendered and
 *   sensitive ViewModel actions refuse to run. This is a UI gate only; the
 *   vault Keystore key is not user-authentication-bound (core), so it does
 *   not protect against an attacker who can run code as the app.
 * - [balanceKnown]/[balanceError]: a failed refresh must never render as a
 *   0 balance. [balanceKnown] is false until a snapshot succeeds; after a
 *   later failure the last known balance stays visible but marked stale via
 *   [balanceError].
 * - [submitUnknown]: a send whose outcome could not be determined. While
 *   set, further sends are blocked until the user checks history and
 *   acknowledges, because resending can double-pay.
 */
data class WalletUiState(
    val wallet: WalletEntry? = null,
    val locked: Boolean = false,
    val balanceKnown: Boolean = false,
    val balanceError: String? = null,
    val baseFeeShor: Long? = null,
    val historyComplete: Boolean = true,
    val submitUnknown: SubmitUnknown? = null,
    val entryCount: Int = 0,
    val storedWallet: Boolean = false,
    val signedOut: Boolean = false,
    val endpoint: String = "",
    val language: AppLanguage = AppLanguage.SYSTEM,
    val balanceShor: Long = 0,
    val stakedShor: Long = 0,
    val pendingRewardShor: Long = 0,
    val history: List<HistoryItem> = emptyList(),
    /** Pushed transactions not yet seen in history; shown as pending. */
    val pendingTxns: List<PendingTx> = emptyList(),
    val blockHeight: Long? = null,
    val synced: Boolean? = null,
    val networkId: String? = null,
    val loading: Boolean = false,
    val busy: Boolean = false,
    val busyLabel: String? = null,
    val error: String? = null,
    val notice: String? = null,
    val sent: SendResult? = null,
    val createdMnemonic: String? = null,
    val restoring: Boolean = false,
)

class WalletViewModel(
    private val repository: WalletRepository,
    // Wall clock for pending-transaction times; injectable for tests.
    private val nowMs: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    private val _state = MutableStateFlow(
        WalletUiState(
            endpoint = repository.endpoint().toString(),
            language = repository.language(),
            restoring = true,
        ),
    )
    val state: StateFlow<WalletUiState> = _state.asStateFlow()

    /** New wallet that is not saved until the 24-word check passes. */
    private var pendingWallet: WalletEntry? = null

    private var backgroundedAtMs: Long? = null
    private var lastAuthenticatedAtMs: Long = 0L
    private var confirmJob: Job? = null

    init {
        restore()
    }

    private fun restore() {
        val stored = repository.hasWallet()
        if (!stored) {
            _state.update { it.copy(storedWallet = false, locked = false, restoring = false) }
            return
        }
        // A stored wallet starts locked. The vault is not decrypted into UI
        // state until the user passes device-credential authentication
        // (unlock()). A wallet the user signed out of shows the onboarding
        // "Open saved wallet" card instead of the lock screen.
        val signedOut = repository.isSignedOut()
        _state.update {
            it.copy(
                storedWallet = true,
                signedOut = signedOut,
                locked = !signedOut,
                restoring = false,
            )
        }
    }

    /**
     * Called by the UI only after device-credential authentication succeeds
     * (or, on a device with no lock screen, after the explicit no-lock
     * warning is confirmed). Loads the stored wallet if it is not loaded.
     */
    fun unlock() {
        lastAuthenticatedAtMs = System.currentTimeMillis()
        backgroundedAtMs = null
        val current = _state.value
        if (current.wallet != null || pendingWallet != null) {
            _state.update {
                it.copy(
                    locked = false,
                    signedOut = false,
                    wallet = it.wallet ?: pendingWallet,
                    createdMnemonic = it.createdMnemonic ?: pendingWallet?.mnemonic,
                )
            }
            refresh()
            restorePending()
            return
        }
        if (!current.storedWallet) {
            _state.update { it.copy(locked = false) }
            return
        }
        if (current.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null, notice = null) }
            try {
                val wallet = repository.openSavedWallet()
                    ?: throw IllegalStateException(t("The saved wallet cannot be opened"))
                _state.update {
                    it.copy(
                        wallet = wallet.primary,
                        entryCount = wallet.entries.size,
                        storedWallet = true,
                        signedOut = false,
                        locked = false,
                    )
                }
                refresh()
                restorePending()
            } catch (e: Exception) {
                _state.update { it.copy(error = messageOf(e)) }
            } finally {
                _state.update { it.copy(busy = false, busyLabel = null) }
            }
        }
    }

    /** Record a successful step-up authentication for a sensitive action. */
    fun noteAuthenticated() {
        lastAuthenticatedAtMs = System.currentTimeMillis()
    }

    /** Lock now: drop the wallet from UI state; unlock reloads it. */
    fun lockNow() {
        if (!_state.value.storedWallet && _state.value.wallet == null && pendingWallet == null) return
        cancelConfirmMonitor()
        _state.update {
            it.copy(
                locked = true,
                wallet = null,
                createdMnemonic = null,
                sent = null,
                balanceKnown = false,
                balanceError = null,
                history = emptyList(),
                pendingTxns = emptyList(),
                blockHeight = null,
                synced = null,
            )
        }
    }

    fun onAppBackgrounded() {
        backgroundedAtMs = System.currentTimeMillis()
    }

    /** Auto-lock on resume after [AUTO_LOCK_TIMEOUT_MS] in the background. */
    fun onAppForegrounded() {
        val since = backgroundedAtMs ?: return
        backgroundedAtMs = null
        if (System.currentTimeMillis() - since >= AUTO_LOCK_TIMEOUT_MS) {
            lockNow()
        }
    }

    fun createWallet(scheme: SignatureScheme) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update {
                it.copy(busy = true, busyLabel = t("Creating %s keys…", scheme.title), error = null)
            }
            try {
                val entry = repository.createWallet(scheme)
                pendingWallet = entry
                _state.update {
                    it.copy(
                        wallet = entry,
                        entryCount = 1,
                        signedOut = false,
                        locked = false,
                        createdMnemonic = entry.mnemonic,
                        notice = null,
                    )
                }
                refresh()
            } catch (e: Exception) {
                _state.update { it.copy(error = messageOf(e)) }
            } finally {
                _state.update { it.copy(busy = false, busyLabel = null) }
            }
        }
    }

    /** Save the new wallet after the user typed the phrase words correctly. */
    fun confirmWalletCreation() {
        val entry = pendingWallet
        if (entry == null) {
            _state.update { it.copy(createdMnemonic = null) }
            return
        }
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null) }
            try {
                repository.saveWallet(entry)
                pendingWallet = null
                _state.update {
                    it.copy(
                        wallet = entry,
                        entryCount = 1,
                        storedWallet = true,
                        signedOut = false,
                        locked = false,
                        createdMnemonic = null,
                        notice = t("Wallet created. Keep your recovery phrase safe."),
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(error = messageOf(e)) }
            } finally {
                _state.update { it.copy(busy = false, busyLabel = null) }
            }
        }
    }

    fun restoreFromMnemonic(phrase: String, scheme: SignatureScheme, index: Long, passphrase: String) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, busyLabel = t("Restoring wallet…"), error = null) }
            try {
                val entry = repository.restoreWallet(phrase, scheme, index, passphrase)
                _state.update {
                    it.copy(
                        wallet = entry,
                        entryCount = 1,
                        storedWallet = true,
                        signedOut = false,
                        locked = false,
                        createdMnemonic = null,
                        notice = t("Wallet restored."),
                    )
                }
                refresh()
            } catch (e: Exception) {
                _state.update { it.copy(error = messageOf(e)) }
            } finally {
                _state.update { it.copy(busy = false, busyLabel = null) }
            }
        }
    }

    fun importWallet(text: String, passphrase: CharArray?, allowLegacy: Boolean = false) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, busyLabel = t("Importing wallet…"), error = null) }
            try {
                val imported = repository.importWalletDetailed(text, passphrase, allowLegacy)
                val entry = imported.entry
                val count = repository.wallet()?.entries?.size ?: 1
                _state.update {
                    it.copy(
                        wallet = entry,
                        entryCount = count,
                        storedWallet = true,
                        signedOut = false,
                        locked = false,
                        notice = if (imported.warnings.isEmpty()) {
                            t("Wallet imported.")
                        } else {
                            imported.warnings.joinToString(" ")
                        },
                    )
                }
                refresh()
            } catch (e: Exception) {
                _state.update { it.copy(error = messageOf(e)) }
            } finally {
                _state.update { it.copy(busy = false, busyLabel = null) }
            }
        }
    }

    fun refresh(showSpinner: Boolean = true) {
        if (_state.value.wallet == null || _state.value.locked) return
        // An unconfirmed plaintext endpoint must not be used yet. The UI
        // asks for the one-time confirmation instead of showing a connection
        // error. No request is made before the user confirms.
        val target = repository.endpoint()
        if (target.requiresPlaintextAcknowledgement) {
            _state.update {
                it.copy(endpoint = target.toString(), error = null, loading = false)
            }
            return
        }
        viewModelScope.launch {
            if (showSpinner) _state.update { it.copy(loading = true) }
            try {
                val snapshot = repository.snapshot()
                // Node numerics are uint64 on the wire and arrive as signed
                // Long; a negative balance/fee is a lying or broken node,
                // not a balance. Surface it as an error, never as 0.
                require(
                    snapshot.account.balance >= 0 && snapshot.account.staked >= 0 &&
                        snapshot.account.pendingReward >= 0 && snapshot.status.baseFee >= 0,
                ) { "the node returned invalid account data" }
                _state.update {
                    it.copy(
                        balanceShor = snapshot.account.balance,
                        stakedShor = snapshot.account.staked,
                        pendingRewardShor = snapshot.account.pendingReward,
                        history = snapshot.history,
                        blockHeight = snapshot.status.height,
                        synced = snapshot.status.synced,
                        networkId = snapshot.status.networkId,
                        baseFeeShor = snapshot.status.baseFee,
                        historyComplete = snapshot.historyComplete,
                        balanceKnown = true,
                        balanceError = null,
                    )
                }
            } catch (e: Exception) {
                // Keep any previously known balance (marked stale by
                // balanceError); if none was ever loaded, balanceKnown stays
                // false so the UI shows "could not load", not 0.
                // Core snapshot() propagates account/history failures
                // (no masked zero/empty), so this error state is reliable.
                _state.update { it.copy(balanceError = messageOf(e), error = messageOf(e)) }
            } finally {
                _state.update { it.copy(loading = false) }
            }
        }
    }

    /**
     * Send after the UI has (a) shown the full recipient, amount and fee cap
     * in the review dialog and (b) passed device-credential step-up auth.
     *
     * [feeCapShor] is the maximum fee the user confirmed. It is checked here
     * against the entered fee, the estimated network minimum and the known
     * balance, but UI checks cannot bind a malicious node: core/data must
     * enforce the same cap at signing time and refuse a prepared transaction
     * whose fee/recipient/amount differ from what was confirmed.
     * The cap is passed to repository.send(..., feeCapShor), which enforces
     * it in core verifyPrepared before signing.
     */
    fun send(recipient: String, amountShor: Long, feeShor: Long, feeCapShor: Long) {
        val current = _state.value
        if (current.busy) return
        if (current.locked) {
            _state.update { it.copy(error = t("The wallet is locked. Unlock it first.")) }
            return
        }
        if (current.submitUnknown != null) {
            _state.update {
                it.copy(
                    error = t(
                        "A previous transaction outcome is unknown. Check your history before sending again.",
                    ),
                )
            }
            return
        }
        if (!current.balanceKnown) {
            _state.update {
                it.copy(error = t("The balance could not be loaded. Refresh before sending."))
            }
            return
        }
        if (feeCapShor < feeShor || amountShor <= 0 || feeShor < 0 || feeCapShor < 0 ||
            amountShor > current.balanceShor - feeCapShor
        ) {
            _state.update {
                it.copy(error = t("The amount and fee cap do not fit the known balance."))
            }
            return
        }
        val estimatedMinimum = current.wallet?.let {
            FeeEstimate.estimatedMinimumFee(current.baseFeeShor, it.scheme)
        }
        if (estimatedMinimum != null && estimatedMinimum > feeCapShor) {
            _state.update {
                it.copy(
                    error = t(
                        "The estimated network minimum fee is above your fee cap. Raise the cap to continue.",
                    ),
                )
            }
            return
        }
        viewModelScope.launch {
            _state.update {
                it.copy(busy = true, busyLabel = t("Signing and sending…"), error = null, sent = null)
            }
            try {
                val result = repository.send(recipient, amountShor, feeShor, feeCapShor)
                when (result.status) {
                    SendStatus.SUBMITTED_UNCONFIRMED -> {
                        // The node accepted the transaction. Show it as pending
                        // at once, return to the home screen, and check history
                        // in the background until it is included or times out.
                        val sender = _state.value.wallet?.address
                        if (sender != null && result.txHash.isNotBlank()) {
                            addPending(
                                PendingTx(
                                    txHash = result.txHash,
                                    senderAddress = sender,
                                    recipient = recipient,
                                    amountShor = amountShor,
                                    feeShor = result.feeShor,
                                    feeCapShor = feeCapShor,
                                    submittedAtMs = nowMs(),
                                ),
                            )
                        }
                        _state.update {
                            it.copy(
                                sent = result,
                                notice = t("Transaction submitted. It is pending until it is included in a block."),
                            )
                        }
                        refresh(showSpinner = false)
                    }
                    SendStatus.CONFIRMED -> {
                        _state.update {
                            it.copy(sent = result, notice = t("Transaction confirmed in your history."))
                        }
                        refresh(showSpinner = false)
                    }
                    SendStatus.UNKNOWN -> {
                        _state.update {
                            it.copy(
                                submitUnknown = SubmitUnknown(
                                    recipient = recipient,
                                    amountShor = amountShor,
                                    feeCapShor = feeCapShor,
                                    detail = result.description,
                                ),
                                error = null,
                                notice = null,
                            )
                        }
                        refresh(showSpinner = false)
                    }
                }
            } catch (e: Exception) {
                val message = messageOf(e)
                // Only transport/outcome failures after the push are unknown.
                // A typed SendRefusedException means nothing was submitted
                // (refused before signing, or explicitly rejected by the
                // node), so it is a normal error the user can correct.
                if (e is SendRefusedException) {
                    _state.update { it.copy(error = message) }
                } else {
                    // The transaction may already be on chain. Do not present
                    // this as a clean failure and do not allow an immediate
                    // resend (double-pay risk).
                    _state.update {
                        it.copy(
                            submitUnknown = SubmitUnknown(
                                recipient = recipient,
                                amountShor = amountShor,
                                feeCapShor = feeCapShor,
                                detail = message,
                            ),
                            error = null,
                            notice = null,
                        )
                    }
                    refresh(showSpinner = false)
                }
            } finally {
                _state.update { it.copy(busy = false, busyLabel = null) }
            }
        }
    }

    /** User checked history and accepts the unknown-outcome risk. */
    fun acknowledgeSubmitUnknown() {
        _state.update { it.copy(submitUnknown = null) }
        refresh(showSpinner = false)
    }

    private fun addPending(tx: PendingTx) {
        val list = _state.value.pendingTxns
            .filterNot { it.txHash.equals(tx.txHash, ignoreCase = true) } + tx
        _state.update { it.copy(pendingTxns = list) }
        repository.savePending(list)
        startConfirmMonitor()
    }

    /** Reload pending transactions for the open wallet and resume checking. */
    private fun restorePending() {
        val entry = _state.value.wallet ?: return
        val stored = repository.loadPending()
            .filter { it.senderAddress.equals(entry.address, ignoreCase = true) }
        if (stored.isEmpty()) return
        _state.update { it.copy(pendingTxns = stored) }
        startConfirmMonitor()
    }

    private fun cancelConfirmMonitor() {
        confirmJob?.cancel()
        confirmJob = null
    }

    /**
     * Background check for pending transactions. Polls history until the
     * locally computed hash appears, then refreshes balance and history. A
     * read error keeps waiting (it is not evidence of absence). After the
     * timeout the row is removed and the user is told to check history.
     */
    private fun startConfirmMonitor() {
        if (confirmJob?.isActive == true) return
        confirmJob = viewModelScope.launch {
            while (isActive) {
                val pending = _state.value.pendingTxns
                if (pending.isEmpty() || _state.value.wallet == null || _state.value.locked) break
                val stillPending = ArrayList<PendingTx>()
                var includedAny = false
                var timedOutAny = false
                for (tx in pending) {
                    val included = try {
                        repository.hasTransaction(tx.txHash)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    val now = nowMs()
                    when {
                        included == true -> includedAny = true
                        now - tx.submittedAtMs >= PENDING_CONFIRM_TIMEOUT_MS -> timedOutAny = true
                        else -> stillPending += tx
                    }
                }
                if (includedAny || timedOutAny) {
                    _state.update { it.copy(pendingTxns = stillPending) }
                    repository.savePending(stillPending)
                    if (includedAny) {
                        _state.update {
                            it.copy(notice = t("Transaction confirmed in your history."))
                        }
                    } else {
                        _state.update {
                            it.copy(
                                notice = t(
                                    "The node reported the transaction as submitted. It is not confirmed until it appears in your history.",
                                ),
                            )
                        }
                    }
                    refresh(showSpinner = false)
                }
                if (stillPending.isEmpty()) break
                delay(PENDING_POLL_MS)
            }
        }
    }

    suspend fun buildExport(passphrase: CharArray): String {
        check(!_state.value.locked) { "the wallet is locked" }
        require(passphrase.size >= EXPORT_MIN_PASSPHRASE_LENGTH) {
            "use a passphrase of at least $EXPORT_MIN_PASSPHRASE_LENGTH characters"
        }
        return withContext(Dispatchers.IO) { repository.exportWallet(passphrase) }
    }

    /** User confirmed the plaintext-connection warning once. */
    fun acknowledgePlaintextEndpoint() {
        repository.acknowledgePlaintextEndpoint()
        _state.update {
            it.copy(
                endpoint = repository.endpoint().toString(),
                error = null,
                balanceError = null,
            )
        }
        refresh()
    }

    fun saveEndpoint(input: String, plaintextAcknowledged: Boolean = false) {
        if (_state.value.locked && _state.value.storedWallet) {
            _state.update { it.copy(error = t("The wallet is locked. Unlock it first.")) }
            return
        }
        try {
            repository.setEndpoint(input, plaintextAcknowledged)
            _state.update {
                it.copy(endpoint = repository.endpoint().toString(), notice = t("Node updated."))
            }
            refresh()
        } catch (e: Exception) {
            _state.update { it.copy(error = messageOf(e)) }
        }
    }

    fun saveLanguage(language: AppLanguage) {
        repository.setLanguage(language)
        _state.update { it.copy(language = language) }
    }

    fun signOut() {
        pendingWallet = null
        cancelConfirmMonitor()
        repository.signOut()
        // Signed out is not locked: WalletRoot shows the onboarding screen
        // with the "Open saved wallet" card, and opening it authenticates.
        _state.value = WalletUiState(
            endpoint = repository.endpoint().toString(),
            language = repository.language(),
            storedWallet = repository.hasWallet(),
            signedOut = true,
            locked = false,
            notice = repository.texts().get("You are signed out. The wallet stays on this device."),
        )
    }

    /**
     * Open the saved wallet. The UI must authenticate first; this is the
     * same path as [unlock] and is kept for the onboarding button.
     */
    fun openSavedWallet() = unlock()

    /** The user closed the new recovery phrase check. Delete the new wallet. */
    fun cancelWalletCreation() {
        pendingWallet = null
        cancelConfirmMonitor()
        _state.value = WalletUiState(
            endpoint = repository.endpoint().toString(),
            language = repository.language(),
            storedWallet = repository.hasWallet(),
            notice = repository.texts().get("Wallet creation cancelled. No wallet was saved."),
        )
    }

    fun eraseWallet() {
        // UI gates this with device-credential auth (or the explicit
        // no-device-lock warning). No locked check here: erasing an
        // unopenable stored wallet from onboarding must stay possible.
        pendingWallet = null
        cancelConfirmMonitor()
        repository.deleteWallet()
        _state.value = WalletUiState(
            endpoint = repository.endpoint().toString(),
            language = repository.language(),
            storedWallet = false,
        )
    }

    fun clearSent() = _state.update { it.copy(sent = null) }

    fun clearCreatedMnemonic() = _state.update { it.copy(createdMnemonic = null) }

    fun clearMessages() = _state.update { it.copy(error = null, notice = null) }

    private fun messageOf(e: Exception): String {
        val message = e.message?.takeIf { it.isNotBlank() }
        return if (message == null) t("Something went wrong. Try again.") else t(message)
    }

    private fun t(key: String, vararg args: Any?): String = repository.texts().get(key, *args)
}
