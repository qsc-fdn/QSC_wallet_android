package org.qsc.wallet.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.qsc.wallet.core.QscAddress
import org.qsc.wallet.data.SendStatus
import org.qsc.wallet.ui.WalletUiState
import org.qsc.wallet.ui.AuthOutcome
import org.qsc.wallet.ui.EndpointSecurity
import org.qsc.wallet.ui.FeeEstimate
import org.qsc.wallet.ui.SensitiveAction
import org.qsc.wallet.ui.WalletViewModel
import org.qsc.wallet.ui.groupedAddress
import org.qsc.wallet.ui.hasNoChecksumCasing
import org.qsc.wallet.ui.rememberDeviceAuthenticator
import org.qsc.wallet.ui.components.MessageBanner
import org.qsc.wallet.ui.components.QscCard
import org.qsc.wallet.ui.components.QscTopBar
import org.qsc.wallet.ui.i18n.str
import org.qsc.wallet.ui.formatQsc
import org.qsc.wallet.ui.formatQscGrouped
import org.qsc.wallet.ui.parseQsc
import org.qsc.wallet.ui.theme.QscBackground
import org.qsc.wallet.ui.theme.QscGold
import org.qsc.wallet.ui.theme.QscMuted
import org.qsc.wallet.ui.theme.QscSurface
import org.qsc.wallet.ui.theme.QscText

@Composable
fun SendScreen(state: WalletUiState, viewModel: WalletViewModel, onBack: () -> Unit) {
    val entry = state.wallet ?: return
    val clipboard = LocalClipboardManager.current
    var recipient by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var feeText by remember { mutableStateOf("") }
    var feeCapText by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    var pasteWarning by remember { mutableStateOf(false) }
    var showReview by remember { mutableStateOf(false) }
    var showNoLockSendWarning by remember { mutableStateOf(false) }

    val amountShor = parseQsc(amountText)
    val feeShor = if (feeText.isBlank()) 0L else parseQsc(feeText)
    val estimatedMinimumFee = FeeEstimate.estimatedMinimumFee(state.baseFeeShor, entry.scheme)
    // The cap the user confirms in review. Blank cap = the entered fee, or
    // the estimated network minimum when no fee was entered. The node must
    // never be able to raise the fee above this without new confirmation
    // (enforced at signing time in core/data; checked again in the VM).
    val feeCapShor: Long? = when {
        feeCapText.isNotBlank() -> parseQsc(feeCapText)
        (feeShor ?: 0L) > 0L -> feeShor
        else -> estimatedMinimumFee
    }

    val msgAuthFailed = str("Authentication was cancelled or failed.")
    val authenticate = rememberDeviceAuthenticator { _, outcome ->
        when (outcome) {
            AuthOutcome.AUTHENTICATED -> {
                viewModel.noteAuthenticated()
                val amount = amountShor ?: 0L
                val fee = feeShor ?: 0L
                val cap = feeCapShor ?: fee
                viewModel.send(recipient, amount, fee, cap)
            }
            // Send does not fail closed without a device lock, but it must
            // never proceed silently: explicit warning + confirmation.
            AuthOutcome.NO_DEVICE_LOCK -> showNoLockSendWarning = true
            AuthOutcome.CANCELLED_OR_FAILED ->
                localError = msgAuthFailed
        }
    }

    val msgAddress = str("Enter a valid QSC address.")
    val msgAmount = str("Enter a valid amount with at most 9 decimals.")
    val msgZero = str("Enter an amount greater than zero.")
    val msgFee = str("Enter a valid fee with at most 9 decimals.")
    val msgBalance = str("The balance does not cover the amount and fee cap.")
    val msgBalanceUnknown = str("The balance could not be loaded. Refresh before sending; an unknown balance is not zero.")
    val msgFeeCap = str("Enter a valid fee cap, or refresh so the network minimum fee is known.")
    val msgFeeCapLow = str("The fee cap is below the estimated network minimum fee. Raise the cap or the fee.")
    val msgUnknownOutcome = str("A previous transaction outcome is unknown. Check your history before sending again.")
    val msgSelf = str("The recipient is the sending address.")

    fun validationError(): String? {
        if (state.submitUnknown != null) return msgUnknownOutcome
        if (!state.balanceKnown) return msgBalanceUnknown
        if (!QscAddress.isValid(recipient)) return msgAddress
        if (recipient.equals(entry.address, ignoreCase = true)) {
            return msgSelf
        }
        val amount = amountShor ?: return msgAmount
        if (amount <= 0) return msgZero
        val fee = feeShor ?: return msgFee
        val cap = feeCapShor ?: return msgFeeCap
        if (cap < fee) return msgFeeCapLow
        if (estimatedMinimumFee != null && cap < estimatedMinimumFee) return msgFeeCapLow
        // Overflow-safe form of amount + cap > balance.
        if (amount > state.balanceShor - cap) return msgBalance
        return null
    }

    Scaffold(
        containerColor = QscBackground,
        topBar = {
            Column {
                QscTopBar(title = str("Send QSC"), onBack = onBack)
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            MessageBanner(
                error = state.error,
                notice = state.notice,
                onDismiss = viewModel::clearMessages,
                modifier = Modifier.padding(horizontal = 0.dp),
            )
            QscCard {
                Text(str("From"), style = MaterialTheme.typography.labelSmall, color = QscMuted)
                Spacer(Modifier.height(4.dp))
                Text(
                    groupedAddress(entry.address),
                    style = MaterialTheme.typography.bodyMedium,
                    color = QscText,
                    fontFamily = FontFamily.Monospace,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (state.balanceKnown) {
                        str("Available %s QSC", formatQscGrouped(state.balanceShor))
                    } else {
                        str("Balance could not be loaded — refresh before sending.")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = QscGold,
                )
            }

            OutlinedTextField(
                value = recipient,
                onValueChange = {
                    recipient = it.trim()
                    localError = null
                },
                label = { Text(str("Recipient address")) },
                placeholder = { Text("Q…") },
                singleLine = false,
                maxLines = 3,
                trailingIcon = {
                    IconButton(
                        onClick = {
                            clipboard.getText()?.text?.let {
                                recipient = it.trim()
                                pasteWarning = true
                            }
                        },
                    ) {
                        Icon(Icons.Outlined.ContentPaste, contentDescription = str("Paste"))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            if (pasteWarning) {
                Text(
                    str("Pasted from the clipboard. Clipboard contents can be swapped by other apps: verify the full recipient address in the review step before signing."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (recipient.isNotBlank() && QscAddress.isValid(recipient) &&
                hasNoChecksumCasing(recipient)
            ) {
                Text(
                    str("This address has no QIP-55 checksum casing (all one case), so a typo would not be caught. Prefer the checksummed mixed-case form."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (EndpointSecurity.isPlaintextEndpoint(state.endpoint)) {
                Text(
                    str("Warning: the node connection (%s) is not encrypted. A network attacker can impersonate the node; only the local checks in this app stand between that node and your signature.", state.endpoint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            OutlinedTextField(
                value = amountText,
                onValueChange = {
                    amountText = it.filter { c -> c.isDigit() || c == '.' }
                    localError = null
                },
                label = { Text(str("Amount (QSC)")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                trailingIcon = {
                    TextButton(
                        onClick = {
                            val cap = feeCapShor ?: feeShor ?: 0
                            val max = if (state.balanceKnown) {
                                (state.balanceShor - cap).coerceAtLeast(0)
                            } else {
                                0
                            }
                            amountText = formatQsc(max)
                            localError = null
                        },
                    ) { Text(str("MAX")) }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = feeText,
                onValueChange = {
                    feeText = it.filter { c -> c.isDigit() || c == '.' }
                    localError = null
                },
                label = { Text(str("Fee (QSC, optional)")) },
                supportingText = { Text(str("Leave empty to pay the network minimum, up to the fee cap below. Zero does not mean a zero fee.")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = feeCapText,
                onValueChange = {
                    feeCapText = it.filter { c -> c.isDigit() || c == '.' }
                    localError = null
                },
                label = { Text(str("Maximum fee cap (QSC)")) },
                supportingText = {
                    Text(
                        when {
                            estimatedMinimumFee != null -> str(
                                "Estimated network minimum: %s QSC. The fee must never exceed your cap; if the node demands more, the send must stop and ask again.",
                                formatQscGrouped(estimatedMinimumFee),
                            )
                            state.baseFeeShor == null -> str(
                                "Network minimum fee is unknown (refresh first) or enter a cap yourself.",
                            )
                            else -> str("The fee must never exceed your cap.")
                        },
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )

            localError?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Button(
                onClick = {
                    localError = validationError()
                    if (localError == null) showReview = true
                },
                enabled = !state.busy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
            ) {
                if (state.busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.size(10.dp))
                    Text(state.busyLabel ?: str("Sending…"))
                } else {
                    Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(str("Review transaction"))
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(QscSurface, RoundedCornerShape(12.dp))
                    .padding(12.dp),
            ) {
                Text(
                    str("Signing uses %s on this device. The secret key is never sent to the node.", entry.scheme.title),
                    style = MaterialTheme.typography.labelSmall,
                    color = QscMuted,
                )
            }
        }
    }

    if (showReview) {
        val amount = amountShor ?: 0
        val fee = feeShor ?: 0
        val cap = feeCapShor ?: fee
        AlertDialog(
            onDismissRequest = { showReview = false },
            title = { Text(str("Confirm transfer")) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Full addresses, never truncated: this is the last
                    // chance to catch a clipboard swap or typo.
                    Text(str("To (full address)"), style = MaterialTheme.typography.labelSmall, color = QscMuted)
                    Text(
                        groupedAddress(recipient),
                        style = MaterialTheme.typography.bodyMedium,
                        color = QscText,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(str("From (full address)"), style = MaterialTheme.typography.labelSmall, color = QscMuted)
                    Text(
                        groupedAddress(entry.address),
                        style = MaterialTheme.typography.bodyMedium,
                        color = QscText,
                        fontFamily = FontFamily.Monospace,
                    )
                    ReviewLine(str("Amount"), "${formatQscGrouped(amount)} QSC")
                    ReviewLine(
                        str("Fee"),
                        if (fee == 0L) {
                            str("Network minimum (estimated %s QSC)", formatQscGrouped(estimatedMinimumFee ?: 0L))
                        } else {
                            "${formatQscGrouped(fee)} QSC"
                        },
                    )
                    ReviewLine(str("Fee cap (maximum)"), "${formatQscGrouped(cap)} QSC")
                    // amount <= balance - cap was validated, so this cannot overflow.
                    ReviewLine(str("Maximum total"), "${formatQscGrouped(amount + cap)} QSC")
                    if (hasNoChecksumCasing(recipient)) {
                        Text(
                            str("Warning: this recipient address has no checksum casing."),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Text(
                        str("If the node asks for a fee above the cap, or a different recipient or amount, the transaction must be refused, not signed. This action cannot be undone."),
                        style = MaterialTheme.typography.labelSmall,
                        color = QscMuted,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showReview = false
                        // Step-up device-credential authentication to sign.
                        authenticate(SensitiveAction.SEND)
                    },
                ) { Text(str("Authenticate, sign & send")) }
            },
            dismissButton = { TextButton(onClick = { showReview = false }) { Text(str("Cancel")) } },
        )
    }

    if (showNoLockSendWarning) {
        AlertDialog(
            onDismissRequest = { showNoLockSendWarning = false },
            title = { Text(str("No device lock is set")) },
            text = {
                Text(
                    str("This device has no PIN, pattern, password or biometric lock, so sending cannot be authenticated. Anyone holding this phone can send your funds. Set a device lock in Android Settings."),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showNoLockSendWarning = false
                        val amount = amountShor ?: 0L
                        val fee = feeShor ?: 0L
                        viewModel.send(recipient, amount, fee, feeCapShor ?: fee)
                    },
                ) { Text(str("I understand, send anyway")) }
            },
            dismissButton = {
                TextButton(onClick = { showNoLockSendWarning = false }) { Text(str("Cancel")) }
            },
        )
    }

    state.submitUnknown?.let { unknown ->
        AlertDialog(
            onDismissRequest = { /* must acknowledge explicitly */ },
            title = { Text(str("Transaction outcome unknown")) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        str("The send did not finish cleanly, so the transaction may already be on chain. Do NOT send again yet: a second send could pay twice."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Text(str("Recipient (full address)"), style = MaterialTheme.typography.labelSmall, color = QscMuted)
                    Text(
                        groupedAddress(unknown.recipient),
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                    )
                    ReviewLine(str("Amount"), "${formatQscGrouped(unknown.amountShor)} QSC")
                    ReviewLine(str("Fee cap (maximum)"), "${formatQscGrouped(unknown.feeCapShor)} QSC")
                    unknown.detail?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = QscMuted)
                    }
                    Text(
                        str("Refresh and check your history for this payment. Only send again if it is clearly absent."),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.acknowledgeSubmitUnknown() }) {
                    Text(str("I checked my history"))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.refresh() }) { Text(str("Refresh")) }
            },
        )
    }

    state.sent?.let { sent ->
        AlertDialog(
            onDismissRequest = {
                viewModel.clearSent()
                onBack()
            },
            title = {
                Text(
                    if (sent.status == SendStatus.CONFIRMED) {
                        str("Transaction confirmed")
                    } else {
                        str("Node reported: submitted (not yet confirmed)")
                    },
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (sent.status == SendStatus.CONFIRMED) {
                            str("The locally computed transaction hash was observed in your history.")
                        } else {
                            str("The node says it accepted the transaction. That is the node's claim, not proof: the payment is confirmed only when it appears in your history with confirmations. Do not resend while you wait.")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (sent.feeShor > 0) {
                        ReviewLine(str("Fee paid"), "${formatQscGrouped(sent.feeShor)} QSC")
                    }
                    if (sent.description.isNotBlank()) {
                        Text(sent.description, style = MaterialTheme.typography.labelSmall, color = QscMuted)
                    }
                    Text(str("Transaction hash"), style = MaterialTheme.typography.labelSmall, color = QscMuted)
                    Text(
                        sent.txHash.ifBlank { "—" },
                        style = MaterialTheme.typography.labelSmall,
                        color = QscText,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearSent()
                        onBack()
                    },
                ) { Text(str("Done")) }
            },
        )
    }
}

@Composable
private fun ReviewLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = QscMuted)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = QscText)
    }
}
