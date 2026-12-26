package org.qsc.wallet

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import org.qsc.wallet.ui.WalletRoot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Block screenshots / screen recording / recents thumbnails for the
        // activity window. Compose dialogs are separate windows: whether
        // they inherit FLAG_SECURE must still be verified on a real device
        // (seed phrase, restore and export live in dialogs).
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE,
        )
        // Ignore touches while another window obscures ours (tapjacking).
        window.decorView.filterTouchesWhenObscured = true
        enableEdgeToEdge()
        setContent {
            WalletRoot()
        }
    }
    // Auto-lock on background/resume is handled in WalletRoot via a
    // lifecycle observer feeding the ViewModel lock state, so the lock
    // survives activity recreation within the process.
}
