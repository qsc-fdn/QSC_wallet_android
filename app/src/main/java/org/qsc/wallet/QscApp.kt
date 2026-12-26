package org.qsc.wallet

import android.app.Application
import org.qsc.wallet.data.WalletRepository

class QscApp : Application() {
    val repository: WalletRepository by lazy { WalletRepository(this) }
}
