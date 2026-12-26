package org.qsc.wallet.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.qsc.wallet.core.SignatureScheme
import org.qsc.wallet.core.WalletEntry
import org.qsc.wallet.data.HistoryItem
import org.qsc.wallet.data.SendResult
import org.qsc.wallet.data.WalletRepository
import org.qsc.wallet.ui.i18n.AppLanguage

data class WalletUiState(
    val wallet: WalletEntry? = null,
    val entryCount: Int = 0,
    val storedWallet: Boolean = false,
    val signedOut: Boolean = false,
    val endpoint: String = "",
    val language: AppLanguage = AppLanguage.SYSTEM,
    val balanceShor: Long = 0,
    val stakedShor: Long = 0,
    val pendingRewardShor: Long = 0,
    val history: List<HistoryItem> = emptyList(),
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

class WalletViewModel(private val repository: WalletRepository) : ViewModel() {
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

    init {
        restore()
    }

    private fun restore() {
        val stored = repository.hasWallet()
        _state.update { it.copy(storedWallet = stored) }
        if (!stored) {
            _state.update { it.copy(restoring = false) }
            return
        }
        if (repository.isSignedOut()) {
            _state.update { it.copy(signedOut = true, restoring = false) }
            return
        }
        viewModelScope.launch {
            try {
                val wallet = withContext(Dispatchers.IO) { repository.wallet() }
                if (wallet == null) {
                    _state.update { it.copy(restoring = false) }
                    return@launch
                }
                _state.update {
                    it.copy(
                        wallet = wallet.primary,
                        entryCount = wallet.entries.size,
                        storedWallet = true,
                        restoring = false,
                    )
                }
                refresh()
            } catch (e: Exception) {
                _state.update { it.copy(restoring = false, error = messageOf(e)) }
            }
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

    fun importWallet(text: String, passphrase: CharArray?) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, busyLabel = t("Importing wallet…"), error = null) }
            try {
                val entry = repository.importWallet(text, passphrase)
                val count = repository.wallet()?.entries?.size ?: 1
                _state.update {
                    it.copy(
                        wallet = entry,
                        entryCount = count,
                        storedWallet = true,
                        signedOut = false,
                        notice = t("Wallet imported."),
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
        if (_state.value.wallet == null) return
        viewModelScope.launch {
            if (showSpinner) _state.update { it.copy(loading = true) }
            try {
                val snapshot = repository.snapshot()
                _state.update {
                    it.copy(
                        balanceShor = snapshot.account.balance,
                        stakedShor = snapshot.account.staked,
                        pendingRewardShor = snapshot.account.pendingReward,
                        history = snapshot.history,
                        blockHeight = snapshot.status.height,
                        synced = snapshot.status.synced,
                        networkId = snapshot.status.networkId,
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(error = messageOf(e)) }
            } finally {
                _state.update { it.copy(loading = false) }
            }
        }
    }

    fun send(recipient: String, amountShor: Long, feeShor: Long) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update {
                it.copy(busy = true, busyLabel = t("Signing and sending…"), error = null, sent = null)
            }
            try {
                val result = repository.send(recipient, amountShor, feeShor)
                _state.update { it.copy(sent = result, notice = t("Transaction submitted.")) }
                refresh(showSpinner = false)
            } catch (e: Exception) {
                _state.update { it.copy(error = messageOf(e)) }
            } finally {
                _state.update { it.copy(busy = false, busyLabel = null) }
            }
        }
    }

    suspend fun buildExport(passphrase: CharArray): String = withContext(Dispatchers.IO) {
        repository.exportWallet(passphrase)
    }

    fun saveEndpoint(input: String) {
        try {
            repository.setEndpoint(input)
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
        repository.signOut()
        _state.value = WalletUiState(
            endpoint = repository.endpoint().toString(),
            language = repository.language(),
            storedWallet = repository.hasWallet(),
            signedOut = true,
            notice = repository.texts().get("You are signed out. The wallet stays on this device."),
        )
    }

    fun openSavedWallet() {
        if (_state.value.busy) return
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

    /** The user closed the new recovery phrase check. Delete the new wallet. */
    fun cancelWalletCreation() {
        pendingWallet = null
        _state.value = WalletUiState(
            endpoint = repository.endpoint().toString(),
            language = repository.language(),
            storedWallet = repository.hasWallet(),
            notice = repository.texts().get("Wallet creation cancelled. No wallet was saved."),
        )
    }

    fun eraseWallet() {
        pendingWallet = null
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
