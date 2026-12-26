package org.qsc.wallet.ui.screens

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.qsc.wallet.core.Bip39
import org.qsc.wallet.core.Bip39Derivation
import org.qsc.wallet.core.SignatureScheme
import org.qsc.wallet.ui.WalletUiState
import org.qsc.wallet.ui.WalletViewModel
import org.qsc.wallet.ui.components.MessageBanner
import org.qsc.wallet.ui.components.RestorePhraseDialog
import org.qsc.wallet.ui.i18n.LocalTexts
import org.qsc.wallet.ui.i18n.str
import org.qsc.wallet.ui.theme.QscBackground
import org.qsc.wallet.ui.theme.QscGold
import org.qsc.wallet.ui.theme.QscMuted
import org.qsc.wallet.ui.theme.QscOutline
import org.qsc.wallet.ui.theme.QscSurface
import org.qsc.wallet.ui.theme.QscSurfaceHigh
import org.qsc.wallet.ui.theme.QscText

@Composable
fun OnboardingScreen(state: WalletUiState, viewModel: WalletViewModel) {
    var scheme by remember { mutableStateOf(SignatureScheme.ML_DSA_44) }
    var importText by remember { mutableStateOf<String?>(null) }
    var importName by remember { mutableStateOf("") }
    var passphrase by remember { mutableStateOf("") }
    var showImportDialog by remember { mutableStateOf(false) }
    var showEraseDialog by remember { mutableStateOf(false) }
    var showRestoreDialog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val texts = LocalTexts.current

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) { readText(context, uri) }
            if (text != null) {
                importText = text
                importName = displayName(context, uri)
                passphrase = ""
                showImportDialog = true
            }
        }
    }

    Surface(color = QscBackground, modifier = Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0x332A2005), QscBackground),
                        radius = 1200f,
                    ),
                ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(horizontal = 20.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(18.dp))
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .clip(CircleShape)
                        .border(2.dp, QscGold, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Q",
                        style = MaterialTheme.typography.headlineSmall,
                        color = QscGold,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    str("QSC Wallet"),
                    style = MaterialTheme.typography.headlineSmall,
                    color = QscText,
                )
                Text(
                    str("Quantum Safe Coin"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = QscMuted,
                )
                Spacer(Modifier.height(28.dp))

                MessageBanner(
                    error = state.error,
                    notice = state.notice,
                    onDismiss = viewModel::clearMessages,
                )

                if (state.signedOut && state.storedWallet) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = QscSurface),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Column(Modifier.padding(18.dp)) {
                            Text(
                                str("Wallet on this device"),
                                style = MaterialTheme.typography.titleLarge,
                                color = QscText,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                str("You are signed out. The wallet stays on this device."),
                                style = MaterialTheme.typography.bodyMedium,
                                color = QscMuted,
                            )
                            Spacer(Modifier.height(14.dp))
                            Button(
                                onClick = { viewModel.openSavedWallet() },
                                enabled = !state.busy,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(8.dp))
                                Text(str("Open saved wallet"))
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                } else if (state.storedWallet) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF2A1518)),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text(
                                str("The saved wallet cannot be opened"),
                                style = MaterialTheme.typography.titleMedium,
                                color = QscText,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                str("Erase the local wallet file first, then restore it from an encrypted backup."),
                                style = MaterialTheme.typography.bodyMedium,
                                color = QscMuted,
                            )
                            Spacer(Modifier.height(10.dp))
                            TextButton(onClick = { showEraseDialog = true }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(6.dp))
                                Text(str("Erase local wallet"), color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }

                if (!state.storedWallet) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = QscSurface),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Column(Modifier.padding(18.dp)) {
                            Text(str("Create a wallet"), style = MaterialTheme.typography.titleLarge, color = QscText)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                str("A new 24-word recovery phrase is made on this device. The key never leaves your phone."),
                                style = MaterialTheme.typography.bodyMedium,
                                color = QscMuted,
                            )
                            Spacer(Modifier.height(12.dp))
                            SignatureScheme.entries.forEach { option ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { scheme = option }
                                        .padding(vertical = 6.dp, horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(selected = scheme == option, onClick = { scheme = option })
                                    Column(Modifier.weight(1f)) {
                                        Text(option.title, style = MaterialTheme.typography.bodyLarge, color = QscText)
                                        Text(
                                            str(option.note),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = QscMuted,
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = { viewModel.createWallet(scheme) },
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
                                }
                                Text(str("Create %s wallet", scheme.title))
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = QscSurface),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Column(Modifier.padding(18.dp)) {
                            Text(str("Restore from recovery phrase"), style = MaterialTheme.typography.titleLarge, color = QscText)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                str("Enter your 24 BIP39 words. Use the same scheme, key index, and BIP39 passphrase that the wallet was created with."),
                                style = MaterialTheme.typography.bodyMedium,
                                color = QscMuted,
                            )
                            Spacer(Modifier.height(14.dp))
                            OutlinedButton(
                                onClick = { showRestoreDialog = true },
                                enabled = !state.busy,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(8.dp))
                                Text(str("Enter 24 words"))
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = QscSurfaceHigh),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Column(Modifier.padding(18.dp)) {
                            Text(str("Import a wallet"), style = MaterialTheme.typography.titleLarge, color = QscText)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                str("Open a wallet.json from the QSC node or web wallet. Encrypted files need their passphrase."),
                                style = MaterialTheme.typography.bodyMedium,
                                color = QscMuted,
                            )
                            Spacer(Modifier.height(14.dp))
                            OutlinedButton(
                                onClick = { filePicker.launch(arrayOf("application/json", "text/plain", "*/*")) },
                                enabled = !state.busy,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Outlined.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(8.dp))
                                Text(str("Choose wallet file"))
                            }
                        }
                    }
                }

                Spacer(Modifier.height(28.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Lock, contentDescription = null, tint = QscMuted, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(
                        str("Keys are stored with the Android Keystore"),
                        style = MaterialTheme.typography.labelSmall,
                        color = QscMuted,
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    str("Protect your phone and keep an exported backup. Losing both the device and the backup loses the funds."),
                    style = MaterialTheme.typography.labelSmall,
                    color = QscOutline,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text(str("Open %s", importName.ifBlank { str("wallet file") })) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        str("Leave the passphrase empty if this wallet file is not encrypted."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = QscMuted,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it },
                        label = { Text(str("Wallet passphrase")) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val text = importText ?: return@TextButton
                        showImportDialog = false
                        viewModel.importWallet(text, passphrase.takeIf { it.isNotEmpty() }?.toCharArray())
                    },
                ) { Text(str("Import")) }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text(str("Cancel")) }
            },
        )
    }

    if (showRestoreDialog) {
        RestorePhraseDialog(
            onDismiss = { showRestoreDialog = false },
            onRestore = { phrase, chosenScheme, chosenIndex, chosenPassphrase ->
                showRestoreDialog = false
                viewModel.restoreFromMnemonic(phrase, chosenScheme, chosenIndex, chosenPassphrase)
            },
        )
    }

    if (showEraseDialog) {
        AlertDialog(
            onDismissRequest = { showEraseDialog = false },
            title = { Text(str("Erase local wallet?")) },
            text = {
                Text(str("This deletes the wallet file on this phone. Funds stay on chain and can be restored only from a backup."))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEraseDialog = false
                        viewModel.eraseWallet()
                    },
                ) { Text(str("Erase"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showEraseDialog = false }) { Text(str("Cancel")) } },
        )
    }
}

private fun readText(context: Context, uri: Uri): String? = try {
    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
} catch (_: Exception) {
    null
}

private fun displayName(context: Context, uri: Uri): String {
    return try {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else ""
        } ?: ""
    } catch (_: Exception) {
        ""
    }
}
