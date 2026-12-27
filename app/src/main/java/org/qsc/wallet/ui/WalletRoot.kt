package org.qsc.wallet.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import org.qsc.wallet.QscApp
import org.qsc.wallet.ui.screens.HomeScreen
import org.qsc.wallet.ui.screens.OnboardingScreen
import org.qsc.wallet.ui.screens.ReceiveScreen
import org.qsc.wallet.ui.screens.SendScreen
import org.qsc.wallet.ui.screens.SettingsScreen
import org.qsc.wallet.ui.components.LockScreen
import org.qsc.wallet.ui.components.RecoveryPhraseDialog
import org.qsc.wallet.ui.i18n.LocalTexts
import org.qsc.wallet.ui.i18n.str
import org.qsc.wallet.ui.i18n.textsFor
import org.qsc.wallet.ui.theme.QscBackground
import org.qsc.wallet.ui.theme.QscGold
import org.qsc.wallet.ui.theme.QscTheme

@Composable
fun WalletRoot() {
    val app = LocalContext.current.applicationContext as QscApp
    val viewModel: WalletViewModel = viewModel(
        factory = viewModelFactory {
            initializer { WalletViewModel(app.repository) }
        },
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val texts = textsFor(state.language)

    // Auto-lock: record backgrounding, re-authenticate on resume after the
    // timeout (lock state lives in the ViewModel). Short trips to the
    // keyguard/document picker do not lock.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> viewModel.onAppBackgrounded()
                Lifecycle.Event.ON_START -> viewModel.onAppForegrounded()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    CompositionLocalProvider(LocalTexts provides texts) {
        QscTheme {
            Surface(modifier = Modifier.fillMaxSize(), color = QscBackground) {
                if (state.restoring) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = QscGold)
                    }
                } else if (state.locked) {
                    LockScreen(state = state, onUnlocked = viewModel::unlock)
                } else if (state.wallet == null) {
                    OnboardingScreen(state = state, viewModel = viewModel)
                } else {
                    WalletNavigation(state = state, viewModel = viewModel)
                }
            }
            var ackPromptDismissed by remember(state.endpoint) { mutableStateOf(false) }
            val needsPlaintextAck = !state.locked && state.wallet != null &&
                state.createdMnemonic == null &&
                EndpointSecurity.needsPlaintextAcknowledgement(state.endpoint)
            if (needsPlaintextAck && !ackPromptDismissed) {
                AlertDialog(
                    onDismissRequest = { ackPromptDismissed = true },
                    title = { Text(str("Plaintext node connection")) },
                    text = {
                        Text(
                            str(
                                "This wallet is talking to %s without encryption. Anyone on the network " +
                                    "path can see your address and transactions and can impersonate the node. " +
                                    "Use a grpcs:// endpoint with a valid TLS certificate (see Settings).",
                                state.endpoint,
                            ),
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { viewModel.acknowledgePlaintextEndpoint() }) {
                            Text(str("Connect anyway"))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { ackPromptDismissed = true }) {
                            Text(str("Cancel"))
                        }
                    },
                )
            }
            if (!state.locked) state.createdMnemonic?.let { phrase ->
                RecoveryPhraseDialog(
                    phrase = phrase,
                    title = str("Your 24-word recovery phrase"),
                    note = str("Write these words on paper and keep them offline. Anyone with these words can take your coins. Never share them or store them in a screenshot."),
                    onDismiss = viewModel::confirmWalletCreation,
                    verify = true,
                    onQuit = viewModel::cancelWalletCreation,
                )
            }
        }
    }
}

@Composable
private fun WalletNavigation(state: WalletUiState, viewModel: WalletViewModel) {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = "home") {
        composable("home") {
            HomeScreen(
                state = state,
                viewModel = viewModel,
                onSend = { navController.navigate("send") },
                onReceive = { navController.navigate("receive") },
                onSettings = { navController.navigate("settings") { launchSingleTop = true } },
            )
        }
        composable("send") {
            SendScreen(
                state = state,
                viewModel = viewModel,
                onBack = { navController.popBackStack() },
            )
        }
        composable("receive") {
            ReceiveScreen(
                state = state,
                onBack = { navController.popBackStack() },
            )
        }
        composable("settings") {
            SettingsScreen(
                state = state,
                viewModel = viewModel,
                onHome = {
                    navController.popBackStack(route = "home", inclusive = false)
                },
            )
        }
    }
}
