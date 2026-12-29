package org.qsc.wallet.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import org.qsc.wallet.data.HistoryItem
import org.qsc.wallet.ui.WalletUiState
import org.qsc.wallet.ui.EndpointSecurity
import org.qsc.wallet.ui.WalletViewModel
import org.qsc.wallet.ui.components.ActivityRow
import org.qsc.wallet.ui.components.BalanceCard
import org.qsc.wallet.ui.components.MessageBanner
import org.qsc.wallet.ui.components.QscBottomBar
import org.qsc.wallet.ui.components.QscCard
import org.qsc.wallet.ui.components.QscTopBar
import org.qsc.wallet.ui.components.SectionHeader
import org.qsc.wallet.ui.i18n.str
import org.qsc.wallet.ui.theme.QscBackground
import org.qsc.wallet.ui.theme.QscMuted
import org.qsc.wallet.ui.theme.QscText

@Composable
fun HomeScreen(
    state: WalletUiState,
    viewModel: WalletViewModel,
    onSend: () -> Unit,
    onReceive: () -> Unit,
    onSettings: () -> Unit,
) {
    val entry = state.wallet ?: return
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val copiedText = str("Address copied")
    var showSignOut by remember { mutableStateOf(false) }

    // Pending sends are shown first, as "Pending", until the background check
    // sees the transaction in history and the list refreshes.
    val pendingItems = state.pendingTxns
        .filter { p -> state.history.none { it.txHash.equals(p.txHash, ignoreCase = true) } }
        .map { p ->
            HistoryItem(
                txHash = p.txHash,
                incoming = false,
                amountShor = p.amountShor,
                counterparty = p.recipient,
                timestampSeconds = p.submittedAtMs / 1000,
                confirmations = 0,
            )
        }
    val activity = pendingItems + state.history

    Scaffold(
        containerColor = QscBackground,
        topBar = {
            Column {
                QscTopBar(
                    title = str("QSC Wallet"),
                    actions = {
                        IconButton(onClick = { viewModel.refresh() }) {
                            Icon(Icons.Outlined.Refresh, contentDescription = str("Refresh"))
                        }
                        IconButton(onClick = { showSignOut = true }) {
                            Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = str("Sign out"))
                        }
                    },
                )
                if (state.loading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
        bottomBar = { QscBottomBar(currentRoute = "home", onNavigate = { if (it == "settings") onSettings() }) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                MessageBanner(
                    error = state.error,
                    notice = state.notice,
                    onDismiss = viewModel::clearMessages,
                    modifier = Modifier.padding(horizontal = 0.dp),
                )
            }
            if (EndpointSecurity.needsPlaintextAcknowledgement(state.endpoint)) {
                item {
                    QscCard {
                        Text(
                            str("Plaintext node connection"),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            str(
                                "This wallet is talking to %s without encryption. Anyone on the network " +
                                    "path can see your address and transactions and can impersonate the node. " +
                                    "Use a grpcs:// endpoint with a valid TLS certificate (see Settings).",
                                state.endpoint,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = QscMuted,
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { viewModel.acknowledgePlaintextEndpoint() }) {
                            Text(str("Connect anyway"))
                        }
                    }
                }
            }
            item {
                BalanceCard(
                    balanceShor = state.balanceShor,
                    balanceKnown = state.balanceKnown,
                    balanceError = state.balanceError,
                    stakedShor = state.stakedShor,
                    pendingRewardShor = state.pendingRewardShor,
                    address = entry.address,
                    synced = state.synced,
                    blockHeight = state.blockHeight,
                    loading = state.loading,
                    onCopyAddress = {
                        clipboard.setText(AnnotatedString(entry.address))
                        Toast.makeText(context, copiedText, Toast.LENGTH_SHORT).show()
                    },
                )
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onSend,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text(str("Send"))
                    }
                    OutlinedButton(
                        onClick = onReceive,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp),
                    ) {
                        Icon(Icons.Outlined.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text(str("Receive"))
                    }
                }
            }
            item {
                Spacer(Modifier.height(4.dp))
                SectionHeader(str("Recent activity"))
            }
            if (!state.historyComplete) {
                item {
                    QscCard {
                        Text(
                            str("Some activity could not be loaded, so this history may be incomplete."),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
            if (activity.isEmpty()) {
                item {
                    val activityUnknown = !state.historyComplete ||
                        (state.balanceError != null && !state.balanceKnown)
                    QscCard {
                        Text(
                            if (activityUnknown) {
                                str("Activity could not be loaded.")
                            } else {
                                str("No transactions yet.")
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = QscMuted,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (activityUnknown) {
                                str("The node did not return all activity. Empty here does not mean there is no activity.")
                            } else {
                                str("Send or receive QSC to see activity here.")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = QscMuted,
                        )
                    }
                }
            } else {
                items(activity, key = { it.txHash }) { item ->
                    QscCard(modifier = Modifier.padding(horizontal = 0.dp)) {
                        ActivityRow(item)
                    }
                }
            }
            item {
                Spacer(Modifier.height(6.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "${entry.scheme.title} · ${entry.shortAddress}",
                        style = MaterialTheme.typography.labelSmall,
                        color = QscMuted,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        str("Signed on this device. Keys never leave it."),
                        style = MaterialTheme.typography.labelSmall,
                        color = QscMuted,
                    )
                }
            }
        }
    }

    if (showSignOut) {
        SignOutDialog(
            onConfirm = {
                showSignOut = false
                viewModel.signOut()
            },
            onDismiss = { showSignOut = false },
        )
    }
}

@Composable
internal fun SignOutDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str("Sign out?")) },
        text = {
            Text(
                str("The wallet stays on this device. You can open it again with Open saved wallet."),
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(str("Sign out")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(str("Cancel")) }
        },
    )
}
