package org.qsc.wallet.core

data class WalletEntry(
    val address: String,
    val publicKey: ByteArray,
    val secretKey: ByteArray,
    val scheme: SignatureScheme,
    val label: String? = null,
    val mnemonic: String? = null,
    val index: Long = 0,
) {
    val addressBytes: ByteArray get() = QscAddress.decode(address)
    val shortAddress: String get() = QscAddress.short(address)
}

data class Wallet(val entries: List<WalletEntry>) {
    val primary: WalletEntry get() = entries.first()
}
