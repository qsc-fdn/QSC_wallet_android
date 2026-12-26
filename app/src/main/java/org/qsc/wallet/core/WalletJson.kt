package org.qsc.wallet.core

import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

/**
 * Two formats live here:
 *
 * - [serialize] / [parse] is the app's internal form. Secret keys are already
 *   encrypted by [KeystoreVault] when this text is written to disk.
 * - [importNodeWallet] / [exportNodeWallet] read and write the wallet.json
 *   format used by the node and the web wallet, including encrypted hexseeds.
 *
 * Import safety:
 * - Every entry's secret key is bound to its public key
 *   ([WalletCrypto.keyPairMatches]) and its address to the public key, so a
 *   tampered or mismatched file cannot import as receivable-but-unspendable.
 * - Plaintext wallet.json and legacy unauthenticated AES-CTR payloads are
 *   refused unless the caller passes allowLegacy after warning the user;
 *   [importNodeWalletDetailed] reports them via [ImportResult.legacy] and
 *   [ImportResult.warnings] so the warning can also be shown afterwards.
 * - QSCW3/QSCW4 payloads are refused explicitly by [WalletCipher].
 */
object WalletJson {
    private const val VERSION = 1

    /** Result of an import that may have needed a legacy warning. */
    data class ImportResult(
        val wallet: Wallet,
        /** True if any part was plaintext or legacy unauthenticated encryption. */
        val legacy: Boolean,
        /** Human-readable warnings to show the user about this import. */
        val warnings: List<String>,
    )

    fun serialize(wallet: Wallet): String {
        val entries = JSONArray()
        for (entry in wallet.entries) {
            entries.put(
                JSONObject()
                    .put("address", entry.address)
                    .put("pk", Base64.getEncoder().encodeToString(entry.publicKey))
                    .put("sk", Base64.getEncoder().encodeToString(entry.secretKey))
                    .put("scheme", entry.scheme.wireName)
                    .put("label", entry.label ?: JSONObject.NULL)
                    .put("mnemonic", entry.mnemonic ?: JSONObject.NULL)
                    .put("index", entry.index),
            )
        }
        return JSONObject().put("version", VERSION).put("entries", entries).toString()
    }

    fun parse(text: String): Wallet {
        val root = JSONObject(text)
        require(root.optInt("version", VERSION) == VERSION) { "unknown wallet file version" }
        val entries = root.getJSONArray("entries")
        val decoded = ArrayList<WalletEntry>(entries.length())
        for (i in 0 until entries.length()) {
            val item = entries.getJSONObject(i)
            val scheme = SignatureScheme.fromName(item.getString("scheme"))
                ?: throw IllegalArgumentException("unknown signature scheme")
            val entry = WalletEntry(
                address = item.getString("address"),
                publicKey = Base64.getDecoder().decode(item.getString("pk")),
                secretKey = Base64.getDecoder().decode(item.getString("sk")),
                scheme = scheme,
                label = item.optString("label").takeIf { it.isNotBlank() },
                mnemonic = item.optString("mnemonic").takeIf { it.isNotBlank() },
                index = item.optLong("index", 0L).coerceAtLeast(0L),
            )
            validate(entry)
            decoded += entry
        }
        require(decoded.isNotEmpty()) { "the wallet has no addresses" }
        return Wallet(decoded)
    }

    fun exportNodeWallet(wallet: Wallet, passphrase: CharArray): String {
        require(passphrase.isNotEmpty()) { "a passphrase is required" }
        val addresses = JSONArray()
        for (entry in wallet.entries) {
            validate(entry)
            val hexSeed = Hex.encode(entry.secretKey)
            val encryptedHexSeed = WalletCipher.encrypt(hexSeed.toByteArray(Charsets.US_ASCII), passphrase)
            addresses.put(
                JSONObject()
                    .put("address", entry.address)
                    .put("pk", Hex.encode(entry.publicKey))
                    .put("hexseed", encryptedHexSeed)
                    .put("mnemonic", WalletCipher.encrypt((entry.mnemonic ?: "").toByteArray(Charsets.UTF_8), passphrase))
                    .put("height", 0)
                    .put("hashFunction", entry.scheme.wireName)
                    .put("signatureType", entry.scheme.id)
                    .put("index", entry.index),
            )
        }
        return JSONObject()
            .put("addresses", addresses)
            .put("encrypted", true)
            .put("version", VERSION)
            .toString(2)
    }

    /**
     * Import a node/web wallet.json. Plaintext and legacy-encrypted files
     * are refused unless [allowLegacy] is true, which the caller should
     * only pass after the user confirmed a warning; the returned
     * [ImportResult] still flags them.
     */
    fun importNodeWalletDetailed(
        text: String,
        passphrase: CharArray?,
        allowLegacy: Boolean = false,
    ): ImportResult {
        val root = runCatching { JSONObject(text) }.getOrNull()
        val array = when {
            root != null && root.has("addresses") -> root.getJSONArray("addresses")
            else -> runCatching { JSONArray(text) }.getOrElse {
                throw IllegalArgumentException("this file is not a QSC wallet")
            }
        }
        require(array.length() > 0) { "the wallet file has no addresses" }
        val encrypted = root?.optBoolean("encrypted", false) ?: false
        if (!encrypted && !allowLegacy) {
            throw IllegalArgumentException(
                "this wallet file is not encrypted: anyone with the file can spend from it. " +
                    "Confirm the warning to import it.",
            )
        }
        val warnings = ArrayList<String>()
        var legacy = false
        if (!encrypted) {
            legacy = true
            warnings += "This wallet file was not encrypted. Anyone who had the file " +
                "could spend from it; consider moving the funds to a new wallet."
        }
        val entries = ArrayList<WalletEntry>(array.length())
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val imported = importEntry(item, encrypted, passphrase, allowLegacy)
            if (imported.legacy) legacy = true
            entries += imported.entry
        }
        if (legacy && encrypted) {
            warnings += "This wallet file used legacy unauthenticated encryption. " +
                "Re-export it with a passphrase to protect it with the current format."
        }
        return ImportResult(Wallet(entries), legacy, warnings)
    }

    /**
     * Import, refusing plaintext/legacy files. Kept for compatibility;
     * prefer [importNodeWalletDetailed] so legacy imports can be warned
     * about and confirmed instead of just failing.
     */
    fun importNodeWallet(text: String, passphrase: CharArray?): Wallet =
        importNodeWalletDetailed(text, passphrase, allowLegacy = false).wallet

    private data class ImportedEntry(val entry: WalletEntry, val legacy: Boolean)

    private fun importEntry(
        item: JSONObject,
        encrypted: Boolean,
        passphrase: CharArray?,
        allowLegacy: Boolean,
    ): ImportedEntry {
        val addressText = item.optString("address").ifBlank { item.optString("qaddress") }
        val publicKeyHex = item.optString("pk")
        var hexSeed = item.optString("hexseed")
        val mnemonicText = item.optString("mnemonic")
        var legacy = false
        if (encrypted) {
            val pass = passphrase ?: throw IllegalArgumentException("this wallet needs its passphrase")
            val decrypted = WalletCipher.decryptDetailed(hexSeed, pass, allowLegacy)
            if (decrypted.legacy) legacy = true
            hexSeed = String(decrypted.plaintext, Charsets.US_ASCII).trim()
        }
        val mnemonic = if (mnemonicText.isBlank()) {
            null
        } else {
            val plain = if (encrypted) {
                val decrypted = WalletCipher.decryptDetailed(mnemonicText, passphrase!!, allowLegacy)
                if (decrypted.legacy) legacy = true
                String(decrypted.plaintext, Charsets.UTF_8).trim()
            } else {
                mnemonicText.trim()
            }
            plain.takeIf { it.isNotBlank() }
        }
        require(Hex.isHex(hexSeed)) { "the wallet has an invalid secret key" }
        val secretKey = Hex.decode(hexSeed)
        val publicKey = when {
            Hex.isHex(publicKeyHex) -> Hex.decode(publicKeyHex)
            else -> {
                // SLH-DSA secret keys embed the public key; ML-DSA keys do not.
                val scheme = SignatureScheme.fromName(item.optString("hashFunction"))
                if (scheme == SignatureScheme.SLH_DSA_SHA2_256S && secretKey.size == 128) {
                    secretKey.copyOfRange(64, 128)
                } else {
                    throw IllegalArgumentException("this wallet is missing its public key")
                }
            }
        }
        val scheme = SignatureScheme.fromPublicKeySize(publicKey.size)
            ?: SignatureScheme.fromId(item.optInt("signatureType", 0))
            ?: SignatureScheme.fromName(item.optString("hashFunction"))
            ?: throw IllegalArgumentException("unsupported signature scheme")
        // A declared scheme that disagrees with the key sizes is a tampered
        // or corrupt file, not something to guess around.
        val declaredByName = SignatureScheme.fromName(item.optString("hashFunction"))
        val declaredType = if (item.has("signatureType")) item.optInt("signatureType", 0) else 0
        val declaredById = SignatureScheme.fromId(declaredType)
        require(declaredType == 0 || declaredById != null) {
            "unsupported signature scheme"
        }
        require(declaredByName == null || declaredByName == scheme) {
            "the wallet's signature scheme does not match its keys"
        }
        require(declaredById == null || declaredById == scheme) {
            "the wallet's signature scheme does not match its keys"
        }
        require(secretKey.size == scheme.secretKeySize) { "the secret key size does not match the signature scheme" }
        val derived = QscAddress.toQString(QscAddress.fromPublicKey(publicKey))
        val address = if (addressText.isBlank()) derived else addressText
        require(QscAddress.isValid(address)) { "the wallet has an invalid address" }
        require(address.equals(derived, ignoreCase = true)) {
            "the address does not match the public key"
        }
        val entry = WalletEntry(
            address = derived,
            publicKey = publicKey,
            secretKey = secretKey,
            scheme = scheme,
            mnemonic = mnemonic,
            index = item.optLong("index", 0L).coerceAtLeast(0L),
        )
        validate(entry)
        return ImportedEntry(entry, legacy)
    }

    private fun validate(entry: WalletEntry) {
        require(QscAddress.isValid(entry.address)) { "invalid wallet address" }
        require(entry.publicKey.size == entry.scheme.publicKeySize) { "invalid public key size" }
        require(entry.secretKey.size == entry.scheme.secretKeySize) { "invalid secret key size" }
        val derived = QscAddress.toQString(QscAddress.fromPublicKey(entry.publicKey))
        require(derived.equals(entry.address, ignoreCase = true)) { "address and key do not match" }
        require(WalletCrypto.keyPairMatches(entry.scheme, entry.publicKey, entry.secretKey)) {
            "the secret key does not match the public key"
        }
    }
}
