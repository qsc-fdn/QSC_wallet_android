package org.qsc.wallet.ui.screens

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.qsc.wallet.BuildConfig
import org.qsc.wallet.ui.WalletUiState
import org.qsc.wallet.ui.WalletViewModel
import org.qsc.wallet.ui.components.MessageBanner
import org.qsc.wallet.ui.components.QscBottomBar
import org.qsc.wallet.ui.components.QscCard
import org.qsc.wallet.ui.components.QscTopBar
import org.qsc.wallet.ui.components.RecoveryPhraseDialog
import org.qsc.wallet.ui.components.SectionHeader
import org.qsc.wallet.ui.i18n.AppLanguage
import org.qsc.wallet.ui.i18n.str
import org.qsc.wallet.ui.theme.QscBackground
import org.qsc.wallet.ui.theme.QscGold
import org.qsc.wallet.ui.theme.QscMuted
import org.qsc.wallet.ui.theme.QscText
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(
    state: WalletUiState,
    viewModel: WalletViewModel,
    onHome: () -> Unit,
) {
    val entry = state.wallet ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var endpointText by remember(state.endpoint) { mutableStateOf(state.endpoint) }
    var showExport by remember { mutableStateOf(false) }
    var showPhrase by remember { mutableStateOf(false) }
    var showSignOut by remember { mutableStateOf(false) }
    var showErase by remember { mutableStateOf(false) }
    var passphrase by remember { mutableStateOf("") }
    var confirmPassphrase by remember { mutableStateOf("") }
    var exportError by remember { mutableStateOf<String?>(null) }
    var pendingJson by remember { mutableStateOf<String?>(null) }
    val exportedText = str("Encrypted wallet exported")
    val writeFailText = str("Could not write the file")
    val shortPassText = str("Use at least 8 characters.")
    val mismatchText = str("The passphrases do not match.")
    val exportFailText = str("The export failed.")
    val unlockTitle = str("Unlock to show the recovery phrase")
    val keyguard = remember(context) {
        context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
    }
    val phraseUnlockLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) showPhrase = true
    }

    val exportLauncher = rememberLauncherForActivityResult(CreateDocumentContract) { uri ->
        val json = pendingJson
        pendingJson = null
        if (uri == null || json == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(json.toByteArray(Charsets.UTF_8))
                    }
                    true
                } catch (_: Exception) {
                    false
                }
            }
            Toast.makeText(
                context,
                if (ok) exportedText else writeFailText,
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    Scaffold(
        containerColor = QscBackground,
        topBar = { QscTopBar(title = str("Settings")) },
        bottomBar = { QscBottomBar(currentRoute = "settings", onNavigate = { if (it == "home") onHome() }) },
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
            item {
                SectionHeader(str("Network"))
                Spacer(Modifier.height(8.dp))
                QscCard {
                    OutlinedTextField(
                        value = endpointText,
                        onValueChange = { endpointText = it },
                        label = { Text(str("Node gRPC endpoint")) },
                        placeholder = { Text("host:19009") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { viewModel.saveEndpoint(endpointText) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.height(16.dp))
                        Spacer(Modifier.height(0.dp))
                        Text(str(" Save and refresh"))
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        buildString {
                            append(str("Height: %s", state.blockHeight?.let { String.format("%,d", it) } ?: "—"))
                            append("   ·   ")
                            append(if (state.synced == true) str("Synced") else str("Not synced"))
                            state.networkId?.takeIf { it.isNotBlank() }?.let {
                                append("\n")
                                append(str("Network: %s", it))
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = QscMuted,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        str("This node connection is not encrypted. Do not use it on public Wi-Fi."),
                        style = MaterialTheme.typography.labelSmall,
                        color = QscGold,
                    )
                }
            }
            item {
                SectionHeader(str("Language"))
                Spacer(Modifier.height(8.dp))
                QscCard {
                    AppLanguage.entries.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.saveLanguage(option) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = state.language == option,
                                onClick = { viewModel.saveLanguage(option) },
                            )
                            Text(
                                text = str(option.labelKey),
                                style = MaterialTheme.typography.bodyLarge,
                                color = QscText,
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        str("Text switches at once. Node error messages stay in English."),
                        style = MaterialTheme.typography.labelSmall,
                        color = QscMuted,
                    )
                }
            }
            item {
                SectionHeader(str("Wallet"))
                Spacer(Modifier.height(8.dp))
                QscCard {
                    InfoLine(str("Address"), entry.address, monospace = true)
                    Spacer(Modifier.height(10.dp))
                    InfoLine(str("Scheme"), entry.scheme.title)
                    Spacer(Modifier.height(6.dp))
                    InfoLine(str("Addresses in wallet"), state.entryCount.toString())
                    if (entry.mnemonic != null) {
                        Spacer(Modifier.height(6.dp))
                        InfoLine(str("Key index"), entry.index.toString())
                    }
                    Spacer(Modifier.height(14.dp))
                    if (entry.mnemonic != null) {
                        OutlinedButton(
                            onClick = {
                                val intent = if (keyguard?.isDeviceSecure == true) {
                                    keyguard.createConfirmDeviceCredentialIntent(unlockTitle, null)
                                } else {
                                    null
                                }
                                if (intent != null) phraseUnlockLauncher.launch(intent) else showPhrase = true
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(str("Show recovery phrase"))
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    OutlinedButton(
                        onClick = {
                            passphrase = ""
                            confirmPassphrase = ""
                            exportError = null
                            showExport = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.height(17.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(str("Export encrypted backup"))
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { showSignOut = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null, modifier = Modifier.height(17.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(str("Sign out"))
                    }
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { showErase = true }) {
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.height(16.dp),
                            tint = MaterialTheme.colorScheme.error,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(str("Erase wallet from this phone"), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            item {
                SectionHeader(str("Security"))
                Spacer(Modifier.height(8.dp))
                QscCard {
                    Text(
                        str("Secret keys are stored in an app-private file encrypted with a non-exportable Android Keystore key."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = QscText,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        str("Transactions are signed on this device with %s. Screenshots are blocked in the app.", entry.scheme.title),
                        style = MaterialTheme.typography.bodyMedium,
                        color = QscMuted,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        str("The node sees your address and transactions. Use your own node for best privacy."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = QscMuted,
                    )
                }
            }
            item {
                SectionHeader(str("About"))
                Spacer(Modifier.height(8.dp))
                QscCard {
                    InfoLine(str("App version"), BuildConfig.VERSION_NAME)
                    Spacer(Modifier.height(6.dp))
                    InfoLine(str("Chain"), "Quantum Safe Coin")
                    Spacer(Modifier.height(6.dp))
                    InfoLine(str("Unit"), "1 QSC = 1,000,000,000 shor")
                }
            }
        }
    }

    if (showExport) {
        AlertDialog(
            onDismissRequest = { showExport = false },
            title = { Text(str("Export encrypted backup")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        str("The file is a QSC wallet.json. The same passphrase opens it in the node CLI or the web wallet."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = QscMuted,
                    )
                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = {
                            passphrase = it
                            exportError = null
                        },
                        label = { Text(str("Passphrase (8+ characters)")) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = confirmPassphrase,
                        onValueChange = {
                            confirmPassphrase = it
                            exportError = null
                        },
                        label = { Text(str("Repeat passphrase")) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    exportError?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        when {
                            passphrase.length < 8 -> exportError = shortPassText
                            passphrase != confirmPassphrase -> exportError = mismatchText
                            else -> scope.launch {
                                try {
                                    val json = viewModel.buildExport(passphrase.toCharArray())
                                    pendingJson = json
                                    showExport = false
                                    val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                                    exportLauncher.launch("qsc-wallet-$stamp.json")
                                } catch (e: Exception) {
                                    exportError = e.message ?: exportFailText
                                }
                            }
                        }
                    },
                ) { Text(str("Export")) }
            },
            dismissButton = { TextButton(onClick = { showExport = false }) { Text(str("Cancel")) } },
        )
    }

    if (showPhrase) {
        val phrase = entry.mnemonic
        if (phrase != null) {
            RecoveryPhraseDialog(
                phrase = phrase,
                title = str("Your 24-word recovery phrase"),
                note = str("Write these words on paper and keep them offline. Anyone with these words can take your coins. If you used a BIP39 passphrase, keep it too."),
                onDismiss = { showPhrase = false },
            )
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

    if (showErase) {
        AlertDialog(
            onDismissRequest = { showErase = false },
            title = { Text(str("Erase this wallet?")) },
            text = {
                Text(
                    str("The local wallet is deleted. Funds stay on chain. Without an exported backup you cannot spend them again."),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showErase = false
                        viewModel.eraseWallet()
                    },
                ) { Text(str("Erase"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showErase = false }) { Text(str("Cancel")) } },
        )
    }
}

@Composable
private fun InfoLine(label: String, value: String, monospace: Boolean = false) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = QscMuted)
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = QscText,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
        )
    }
}

private val CreateDocumentContract = ActivityResultContracts.CreateDocument("application/json")
