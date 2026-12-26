package org.qsc.wallet.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.qsc.wallet.ui.AuthOutcome
import org.qsc.wallet.ui.SensitiveAction
import org.qsc.wallet.ui.WalletUiState
import org.qsc.wallet.ui.i18n.str
import org.qsc.wallet.ui.rememberDeviceAuthenticator
import org.qsc.wallet.ui.theme.QscGold
import org.qsc.wallet.ui.theme.QscMuted
import org.qsc.wallet.ui.theme.QscText

/**
 * App-lock gate shown instead of any wallet content while locked. Unlocking
 * requires the device credential (biometric/PIN/pattern/password). On a
 * device with no secure lock screen the user is warned explicitly and must
 * confirm before continuing; reveal/export remain refused in that case.
 */
@Composable
fun LockScreen(state: WalletUiState, onUnlocked: () -> Unit) {
    var showNoLockWarning by remember { mutableStateOf(false) }
    var authFailed by remember { mutableStateOf(false) }

    val authenticate = rememberDeviceAuthenticator { _, outcome ->
        when (outcome) {
            AuthOutcome.AUTHENTICATED -> {
                authFailed = false
                onUnlocked()
            }
            AuthOutcome.NO_DEVICE_LOCK -> showNoLockWarning = true
            AuthOutcome.CANCELLED_OR_FAILED -> authFailed = true
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.Outlined.Lock,
            contentDescription = null,
            tint = QscGold,
            modifier = Modifier.height(44.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(str("Wallet locked"), style = MaterialTheme.typography.headlineSmall, color = QscText)
        Spacer(Modifier.height(8.dp))
        Text(
            str("Unlock with your device credential to open the wallet."),
            style = MaterialTheme.typography.bodyMedium,
            color = QscMuted,
            textAlign = TextAlign.Center,
        )
        if (authFailed) {
            Spacer(Modifier.height(10.dp))
            Text(
                str("Authentication was cancelled or failed."),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
        }
        state.error?.let { error ->
            Spacer(Modifier.height(10.dp))
            Text(
                error,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = { authenticate(SensitiveAction.UNLOCK) },
            enabled = !state.busy,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
        ) {
            if (state.busy) {
                CircularProgressIndicator(
                    modifier = Modifier.height(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(Modifier.height(0.dp))
            }
            Text(str("Unlock"))
        }
    }

    if (showNoLockWarning) {
        AlertDialog(
            onDismissRequest = { showNoLockWarning = false },
            title = { Text(str("No device lock is set")) },
            text = {
                Text(
                    str(
                        "This device has no PIN, pattern, password or biometric lock, so the wallet " +
                            "cannot verify it is you. Anyone holding this phone can open the wallet and " +
                            "send funds. Set a device lock in Android Settings. Showing the recovery " +
                            "phrase and exporting a backup stay disabled until you do.",
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showNoLockWarning = false
                        onUnlocked()
                    },
                ) { Text(str("I understand, continue")) }
            },
            dismissButton = {
                TextButton(onClick = { showNoLockWarning = false }) { Text(str("Cancel")) }
            },
        )
    }
}
