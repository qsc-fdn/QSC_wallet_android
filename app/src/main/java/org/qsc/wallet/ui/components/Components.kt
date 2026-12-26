package org.qsc.wallet.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.NorthEast
import androidx.compose.material.icons.outlined.SouthWest
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.qsc.wallet.data.HistoryItem
import org.qsc.wallet.ui.i18n.LocalTexts
import org.qsc.wallet.ui.i18n.str
import org.qsc.wallet.ui.formatQscGrouped
import org.qsc.wallet.ui.formatTimestamp
import org.qsc.wallet.ui.theme.QscBackground
import org.qsc.wallet.ui.theme.QscGold
import org.qsc.wallet.ui.theme.QscMuted
import org.qsc.wallet.ui.theme.QscOutline
import org.qsc.wallet.ui.theme.QscSuccess
import org.qsc.wallet.ui.theme.QscSurface
import org.qsc.wallet.ui.theme.QscSurfaceHigh
import org.qsc.wallet.ui.theme.QscTeal
import org.qsc.wallet.ui.theme.QscText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QscTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    TopAppBar(
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = QscText,
            )
        },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = str("Back"))
                }
            }
        },
        actions = { actions() },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = QscBackground),
    )
}

@Composable
fun MessageBanner(
    error: String?,
    notice: String?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val text = error ?: notice ?: return
    val isError = error != null
    val container = if (isError) Color(0xFF3A1517) else Color(0xFF12291F)
    val accent = if (isError) MaterialTheme.colorScheme.error else QscSuccess
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clickable(onClick = onDismiss),
        colors = CardDefaults.cardColors(containerColor = container),
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (isError) Icons.Outlined.ErrorOutline else Icons.Outlined.SouthWest,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = QscText,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = str("Dismiss"),
                style = MaterialTheme.typography.labelSmall,
                color = accent,
            )
        }
    }
}

@Composable
fun BalanceCard(
    balanceShor: Long,
    balanceKnown: Boolean = true,
    balanceError: String? = null,
    stakedShor: Long,
    pendingRewardShor: Long,
    address: String,
    synced: Boolean?,
    blockHeight: Long?,
    loading: Boolean,
    onCopyAddress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = QscSurface),
    ) {
        Box(
            Modifier.background(
                Brush.linearGradient(
                    listOf(Color(0xFF1C2330), QscSurface, Color(0xFF161508)),
                ),
            ),
        ) {
            Column(Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        str("Spendable balance"),
                        style = MaterialTheme.typography.labelLarge,
                        color = QscMuted,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    when (synced) {
                                        true -> QscSuccess
                                        false -> QscGold
                                        null -> QscOutline
                                    },
                                ),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = when {
                                loading -> str("Syncing…")
                                synced == true -> str("Synced")
                                synced == false -> str("Node syncing")
                                else -> str("Offline")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = QscMuted,
                        )
                    }
                }
                Spacer(Modifier.size(10.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        // A failed load is shown as unknown, never as 0.
                        text = if (balanceKnown) formatQscGrouped(balanceShor) else "—",
                        style = MaterialTheme.typography.displaySmall,
                        color = QscText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "QSC",
                        style = MaterialTheme.typography.titleMedium,
                        color = QscGold,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                }
                if (!balanceKnown || balanceError != null) {
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = if (balanceKnown) {
                            str("Balance may be out of date: the last refresh failed. Pull Refresh to retry.")
                        } else {
                            str("Balance could not be loaded. This does not mean the balance is zero. Check the node connection and refresh.")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = QscGold,
                    )
                }
                Spacer(Modifier.size(14.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0x33000000))
                        .clickable(onClick = onCopyAddress)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = address.take(12) + "…" + address.takeLast(6),
                        style = MaterialTheme.typography.labelSmall,
                        color = QscMuted,
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Icons.Outlined.ContentCopy,
                        contentDescription = str("Copy address"),
                        tint = QscMuted,
                        modifier = Modifier.size(13.dp),
                    )
                }
                if (stakedShor > 0 || pendingRewardShor > 0) {
                    Spacer(Modifier.size(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        if (stakedShor > 0) {
                            LabelValue(str("Staked"), "${formatQscGrouped(stakedShor)} QSC")
                        }
                        if (pendingRewardShor > 0) {
                            LabelValue(str("Pending reward"), "${formatQscGrouped(pendingRewardShor)} QSC")
                        }
                    }
                }
                blockHeight?.let {
                    Spacer(Modifier.size(10.dp))
                    Text(
                        str("Block height %,d", it),
                        style = MaterialTheme.typography.labelSmall,
                        color = QscMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun LabelValue(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = QscMuted)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = QscText)
    }
}

@Composable
fun SectionHeader(title: String, action: (@Composable () -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = QscText,
        )
        action?.invoke()
    }
}

@Composable
fun ActivityRow(item: HistoryItem, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(if (item.incoming) Color(0xFF12291F) else QscSurfaceHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (item.incoming) Icons.Outlined.SouthWest else Icons.Outlined.NorthEast,
                contentDescription = null,
                tint = if (item.incoming) QscSuccess else QscGold,
                modifier = Modifier.size(17.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = if (item.incoming) str("Received") else str("Sent"),
                style = MaterialTheme.typography.bodyLarge,
                color = QscText,
            )
            Text(
                text = if (item.counterparty.isNotBlank()) item.counterparty.take(10) + "…" + item.counterparty.takeLast(6)
                else str("QSC transfer"),
                style = MaterialTheme.typography.labelSmall,
                color = QscMuted,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = (if (item.incoming) "+" else "−") + formatQscGrouped(item.amountShor) + " QSC",
                style = MaterialTheme.typography.bodyLarge,
                color = if (item.incoming) QscSuccess else QscText,
                fontFamily = FontFamily.Monospace,
            )
            Text(
                text = if (item.confirmations > 0) {
                    formatTimestamp(item.timestampSeconds, LocalTexts.current)
                } else {
                    str("Pending")
                },
                style = MaterialTheme.typography.labelSmall,
                color = QscMuted,
            )
        }
    }
}

@Composable
fun QscCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = QscSurface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(Modifier.padding(16.dp)) { content() }
    }
}
