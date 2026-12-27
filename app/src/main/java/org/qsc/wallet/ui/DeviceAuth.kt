package org.qsc.wallet.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import org.qsc.wallet.ui.i18n.str

/**
 * Device-credential step-up authentication for sensitive actions.
 *
 * There is no `androidx.biometric` dependency in `app/build.gradle.kts`
 * (checked 2026-12-26: only core/lifecycle/activity/compose/navigation/
 * coroutines/gRPC/protobuf/Bouncy Castle/ZXing), and this UI change must not
 * edit the build files, so this uses [KeyguardManager] confirm-device-
 * credential, which itself offers biometric unlock when the user has enrolled
 * it, falling back to the device PIN/pattern/password. If a biometric
 * dependency is added later, swap the implementation behind
 * [rememberDeviceAuthenticator] for `BiometricPrompt` with
 * `BIOMETRIC_STRONG or DEVICE_CREDENTIAL`; call sites do not change.
 *
 * Fail-closed policy (see REVIEW.md H1):
 * - [SensitiveAction.REVEAL_PHRASE] and [SensitiveAction.EXPORT] are refused
 *   outright when the device has no secure lock screen. Export/reveal create
 *   a permanent copy of the keys, so "no lock" must never mean "no gate".
 * - Other actions report [AuthOutcome.NO_DEVICE_LOCK] and the caller must
 *   show an explicit warning and get an explicit confirmation before
 *   proceeding; they must never proceed silently. Erase in particular must
 *   stay reachable on a lock-less device.
 */
enum class SensitiveAction {
    UNLOCK,
    SEND,
    EXPORT,
    ERASE,
    REVEAL_PHRASE,
    ENDPOINT_CHANGE,
}

enum class AuthOutcome {
    AUTHENTICATED,

    /** No PIN/pattern/password/biometric is set up on this device. */
    NO_DEVICE_LOCK,

    CANCELLED_OR_FAILED,
}

/** True when the action must be refused if the device has no secure lock. */
fun SensitiveAction.failsClosedWithoutDeviceLock(): Boolean =
    this == SensitiveAction.REVEAL_PHRASE || this == SensitiveAction.EXPORT

/**
 * Returns a function that starts device-credential authentication for an
 * action and reports the result through [onOutcome]. The callback identity
 * may change between recompositions; the latest one is always used.
 */
@Composable
fun rememberDeviceAuthenticator(
    onOutcome: (SensitiveAction, AuthOutcome) -> Unit,
): (SensitiveAction) -> Unit {
    val context = LocalContext.current
    val keyguard = remember(context) {
        context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
    }
    val currentOnOutcome by rememberUpdatedState(onOutcome)
    var pendingAction by remember { mutableStateOf<SensitiveAction?>(null) }

    // Titles are resolved during composition because str() is composable.
    val titles = mapOf(
        SensitiveAction.UNLOCK to str("Unlock QSC Wallet"),
        SensitiveAction.SEND to str("Confirm to sign and send"),
        SensitiveAction.EXPORT to str("Unlock to export the encrypted backup"),
        SensitiveAction.ERASE to str("Unlock to erase this wallet"),
        SensitiveAction.REVEAL_PHRASE to str("Unlock to show the recovery phrase"),
        SensitiveAction.ENDPOINT_CHANGE to str("Unlock to change the node endpoint"),
    )

    // The map is rebuilt on every recomposition; keep the latest one without
    // recreating the returned lambda.
    val currentTitles by rememberUpdatedState(titles)

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val action = pendingAction ?: SensitiveAction.UNLOCK
        pendingAction = null
        currentOnOutcome(
            action,
            if (result.resultCode == Activity.RESULT_OK) {
                AuthOutcome.AUTHENTICATED
            } else {
                AuthOutcome.CANCELLED_OR_FAILED
            },
        )
    }

    return remember(keyguard, launcher) {
        { action: SensitiveAction ->
            if (keyguard?.isDeviceSecure != true) {
                currentOnOutcome(action, AuthOutcome.NO_DEVICE_LOCK)
            } else {
                @Suppress("DEPRECATION")
                val intent = keyguard.createConfirmDeviceCredentialIntent(
                    currentTitles[action],
                    null,
                )
                if (intent == null) {
                    // A secure lock exists but no confirm intent could be
                    // built: treat exactly like "no device lock" so the
                    // fail-closed actions stay closed.
                    currentOnOutcome(action, AuthOutcome.NO_DEVICE_LOCK)
                } else {
                    pendingAction = action
                    launcher.launch(intent)
                }
            }
        }
    }
}
