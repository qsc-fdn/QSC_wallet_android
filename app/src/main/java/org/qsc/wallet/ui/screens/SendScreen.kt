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
import org.qsc.wallet.ui.WalletUiState
import org.qsc.wallet.ui.WalletViewModel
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
    var localError by remember { mutableStateOf<String?>(null) }
    var showReview by remember { mutableStateOf(false) }

    val amountShor = parseQsc(amountText)
    val feeShor = if (feeText.isBlank()) 0L else parseQsc(feeText)

    val msgAddress = str("Enter a valid QSC address.")
    val msgAmount = str("Enter a valid amount with at most 9 decimals.")
    val msgZero = str("Enter an amount greater than zero.")
    val msgFee = str("Enter a valid fee with at most 9 decimals.")
    val msgBalance = str("The balance does not cover the amount and fee.")

    fun validationError(): String? {
        if (!QscAddress.isValid(recipient)) return msgAddress
        val amount = amountShor ?: return msgAmount
        if (amount <= 0) return msgZero
        val fee = feeShor ?: return msgFee
        if (amount + fee > state.balanceShor) return msgBalance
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
                    QscAddress.short(entry.address, 14, 10),
                    style = MaterialTheme.typography.bodyLarge,
                    color = QscText,
                    fontFamily = FontFamily.Monospace,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    str("Available %s QSC", formatQscGrouped(state.balanceShor)),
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
                            clipboard.getText()?.text?.let { recipient = it.trim() }
                        },
                    ) {
                        Icon(Icons.Outlined.ContentPaste, contentDescription = str("Paste"))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )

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
                            val fee = feeShor ?: 0
                            val max = (state.balanceShor - fee).coerceAtLeast(0)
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
                supportingText = { Text(str("Leave empty to let the node apply the network minimum.")) },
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
        AlertDialog(
            onDismissRequest = { showReview = false },
            title = { Text(str("Confirm transfer")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ReviewLine(str("To"), QscAddress.short(recipient, 16, 12))
                    ReviewLine(str("Amount"), "${formatQscGrouped(amount)} QSC")
                    ReviewLine(str("Fee"), if (fee == 0L) str("Network minimum") else "${formatQscGrouped(fee)} QSC")
                    ReviewLine(str("Total"), "${formatQscGrouped(amount + fee)} QSC")
                    Text(
                        str("This action cannot be undone."),
                        style = MaterialTheme.typography.labelSmall,
                        color = QscMuted,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showReview = false
                        viewModel.send(recipient, amount, fee)
                    },
                ) { Text(str("Sign & send")) }
            },
            dismissButton = { TextButton(onClick = { showReview = false }) { Text(str("Cancel")) } },
        )
    }

    state.sent?.let { sent ->
        AlertDialog(
            onDismissRequest = {
                viewModel.clearSent()
                onBack()
            },
            title = { Text(str("Transaction submitted")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (sent.description.isNotBlank()) sent.description else str("The node accepted the transaction."),
                        style = MaterialTheme.typography.bodyMedium,
                    )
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
