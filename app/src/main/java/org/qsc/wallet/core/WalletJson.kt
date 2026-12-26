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
 */
object WalletJson {
    private const val VERSION = 1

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

    fun importNodeWallet(text: String, passphrase: CharArray?): Wallet {
        val root = runCatching { JSONObject(text) }.getOrNull()
        val array = when {
            root != null && root.has("addresses") -> root.getJSONArray("addresses")
            else -> runCatching { JSONArray(text) }.getOrElse {
                throw IllegalArgumentException("this file is not a QSC wallet")
            }
        }
        require(array.length() > 0) { "the wallet file has no addresses" }
        val encrypted = root?.optBoolean("encrypted", false) ?: false
        val entries = ArrayList<WalletEntry>(array.length())
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            entries += importEntry(item, encrypted, passphrase)
        }
        return Wallet(entries)
    }

    private fun importEntry(item: JSONObject, encrypted: Boolean, passphrase: CharArray?): WalletEntry {
        val addressText = item.optString("address").ifBlank { item.optString("qaddress") }
        val publicKeyHex = item.optString("pk")
        var hexSeed = item.optString("hexseed")
        val mnemonicText = item.optString("mnemonic")
        if (encrypted) {
            val pass = passphrase ?: throw IllegalArgumentException("this wallet needs its passphrase")
            hexSeed = String(WalletCipher.decrypt(hexSeed, pass), Charsets.US_ASCII).trim()
        }
        val mnemonic = if (mnemonicText.isBlank()) {
            null
        } else {
            val plain = if (encrypted) {
                String(WalletCipher.decrypt(mnemonicText, passphrase!!), Charsets.UTF_8).trim()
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
        return entry
    }

    private fun validate(entry: WalletEntry) {
        require(QscAddress.isValid(entry.address)) { "invalid wallet address" }
        require(entry.publicKey.size == entry.scheme.publicKeySize) { "invalid public key size" }
        require(entry.secretKey.size == entry.scheme.secretKeySize) { "invalid secret key size" }
        val derived = QscAddress.toQString(QscAddress.fromPublicKey(entry.publicKey))
        require(derived.equals(entry.address, ignoreCase = true)) { "address and key do not match" }
    }
}
