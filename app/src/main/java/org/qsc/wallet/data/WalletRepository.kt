package org.qsc.wallet.data

import android.content.Context
import io.grpc.StatusException
import io.grpc.StatusRuntimeException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.qsc.wallet.core.Bip39
import org.qsc.wallet.core.Bip39Derivation
import org.qsc.wallet.core.KeystoreVault
import org.qsc.wallet.core.QscAddress
import org.qsc.wallet.core.SignatureScheme
import org.qsc.wallet.core.TransactionCodec
import org.qsc.wallet.core.Wallet
import org.qsc.wallet.core.WalletCrypto
import org.qsc.wallet.core.WalletEntry
import org.qsc.wallet.core.WalletJson
import org.qsc.wallet.ui.i18n.AppLanguage
import org.qsc.wallet.ui.i18n.Texts
import org.qsc.wallet.ui.i18n.textsFor

data class RemoteSnapshot(
    val status: NodeStatus,
    val account: AccountState,
    val history: List<HistoryItem>,
)

data class SendResult(val txHash: String, val description: String)

class WalletRepository(context: Context) {
    private val appContext = context.applicationContext
    private val vault = KeystoreVault(appContext)
    private val prefs = appContext.getSharedPreferences("qsc-wallet", Context.MODE_PRIVATE)

    @Volatile
    private var cached: Wallet? = null

    @Volatile
    private var sharedClient: NodeClient? = null

    @Volatile
    private var sharedEndpoint: NodeEndpoint? = null

    fun wallet(): Wallet? {
        cached?.let { return it }
        val data = vault.read() ?: return null
        val wallet = WalletJson.parse(String(data, Charsets.UTF_8))
        cached = wallet
        return wallet
    }

    fun hasWallet(): Boolean = vault.exists()

    fun isSignedOut(): Boolean = prefs.getBoolean(KEY_SIGNED_OUT, false)

    /** Drop the open wallet and stay signed out until the user opens it again. */
    fun signOut() {
        cached = null
        prefs.edit().putBoolean(KEY_SIGNED_OUT, true).apply()
    }

    suspend fun openSavedWallet(): Wallet? = withContext(Dispatchers.IO) {
        val wallet = wallet()
        if (wallet != null) prefs.edit().putBoolean(KEY_SIGNED_OUT, false).apply()
        wallet
    }

    fun endpoint(): NodeEndpoint = try {
        // An old build stored a previous Oracle address. Move it to the new default.
        val stored = prefs.getString(KEY_ENDPOINT, null)
        if (stored in NodeEndpoint.LEGACY_DEFAULTS) {
            prefs.edit().putString(KEY_ENDPOINT, NodeEndpoint.DEFAULT).apply()
            NodeEndpoint.parse(NodeEndpoint.DEFAULT)
        } else {
            NodeEndpoint.parse(stored ?: NodeEndpoint.DEFAULT)
        }
    } catch (_: Exception) {
        NodeEndpoint.parse(NodeEndpoint.DEFAULT)
    }

    fun setEndpoint(input: String) {
        val endpoint = NodeEndpoint.parse(input)
        prefs.edit().putString(KEY_ENDPOINT, endpoint.toString()).apply()
        dropClient()
    }

    fun language(): AppLanguage =
        AppLanguage.fromId(prefs.getString(KEY_LANGUAGE, AppLanguage.SYSTEM.id))

    fun setLanguage(language: AppLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, language.id).apply()
    }

    fun texts(): Texts = textsFor(language())

    /** Make a new key and phrase in memory. Call [saveWallet] only after the phrase check. */
    suspend fun createWallet(scheme: SignatureScheme): WalletEntry = withContext(Dispatchers.IO) {
        val phrase = Bip39.generateMnemonic()
        val generated = Bip39Derivation.deriveKey(phrase, scheme, 0, "")
        entryFor(generated, scheme, phrase, 0)
    }

    suspend fun saveWallet(entry: WalletEntry) = withContext(Dispatchers.IO) {
        persist(Wallet(listOf(entry)))
    }

    suspend fun restoreWallet(
        phrase: String,
        scheme: SignatureScheme,
        index: Long,
        passphrase: String,
    ): WalletEntry = withContext(Dispatchers.IO) {
        val normalized = Bip39.normalizeMnemonic(phrase)
        val generated = Bip39Derivation.deriveKey(normalized, scheme, index, passphrase)
        val entry = entryFor(generated, scheme, normalized, index)
        persist(Wallet(listOf(entry)))
        entry
    }

    private fun entryFor(
        generated: WalletCrypto.GeneratedKey,
        scheme: SignatureScheme,
        phrase: String,
        index: Long,
    ): WalletEntry {
        val address = QscAddress.toQString(QscAddress.fromPublicKey(generated.publicKey))
        return WalletEntry(
            address = address,
            publicKey = generated.publicKey,
            secretKey = generated.secretKey,
            scheme = scheme,
            mnemonic = phrase,
            index = index,
        )
    }

    suspend fun importWallet(text: String, passphrase: CharArray?): WalletEntry = withContext(Dispatchers.IO) {
        val wallet = try {
            WalletJson.importNodeWallet(text, passphrase)
        } catch (e: org.json.JSONException) {
            throw IllegalArgumentException("this file is not a QSC wallet")
        }
        persist(wallet)
        wallet.primary
    }

    suspend fun exportWallet(passphrase: CharArray): String = withContext(Dispatchers.IO) {
        val wallet = wallet() ?: throw IllegalStateException("there is no wallet to export")
        WalletJson.exportNodeWallet(wallet, passphrase)
    }

    fun deleteWallet() {
        vault.clear()
        cached = null
        prefs.edit().putBoolean(KEY_SIGNED_OUT, false).apply()
    }

    suspend fun snapshot(): RemoteSnapshot = withContext(Dispatchers.IO) {
        val wallet = wallet() ?: throw IllegalStateException("there is no wallet")
        val entry = wallet.primary
        try {
            val client = client()
            val status = client.nodeStatus()
            val account = try {
                client.accountState(entry.addressBytes)
            } catch (e: StatusRuntimeException) {
                logFailure("accountState", e)
                AccountState(0, 0, 0, 0, 0, 0, 0)
            }
            val history = try {
                client.history(entry.addressBytes)
            } catch (e: Exception) {
                logFailure("history", e)
                emptyList()
            }
            RemoteSnapshot(status, account, history)
        } catch (e: StatusRuntimeException) {
            throw IllegalStateException(friendlyStatus(e), e)
        } catch (e: StatusException) {
            throw IllegalStateException(nodeError(e.status.description), e)
        }
    }

    @Synchronized
    private fun client(): NodeClient {
        val target = endpoint()
        val current = sharedClient
        if (current != null && sharedEndpoint == target) return current
        current?.let { runCatching { it.close() } }
        return NodeClient(target).also {
            sharedClient = it
            sharedEndpoint = target
        }
    }

    @Synchronized
    private fun dropClient() {
        sharedClient?.let { runCatching { it.close() } }
        sharedClient = null
        sharedEndpoint = null
    }

    private fun logFailure(step: String, e: Exception) {
        android.util.Log.w("QscWallet", "$step failed: ${e.javaClass.simpleName}: ${e.message}")
    }

    private fun nodeError(description: String?): String =
        texts().get(description?.takeIf { it.isNotBlank() } ?: "the node call failed")

    suspend fun send(
        recipient: String,
        amountShor: Long,
        feeShor: Long,
    ): SendResult = withContext(Dispatchers.IO) {
        require(amountShor > 0) { "enter an amount greater than zero" }
        require(feeShor >= 0) { "the fee cannot be negative" }
        val wallet = wallet() ?: throw IllegalStateException("there is no wallet")
        val entry = wallet.primary
        val to = QscAddress.decode(recipient)
        require(!to.contentEquals(entry.addressBytes)) { "the recipient is the sending address" }

        try {
            val client = client()
            val status = client.nodeStatus()
            val chainId = client.chainId()
            val version = TransactionCodec.versionAt(status.height + 1)
            val account = client.accountState(entry.addressBytes)
            val nonce = account.nonce + 1

            // The node charges the base fee per byte of the final signed
            // transaction and drops transactions that pay less. Sign, measure
            // the final size, and raise the fee when it is too low.
            var fee = feeShor
            var signed = prepareAndSign(client, entry, to, amountShor, fee, chainId, nonce, version)
            var rounds = 0
            while (status.baseFee > 0 && rounds < 3 &&
                signed.fee < status.baseFee * signed.serializedSize
            ) {
                fee = status.baseFee * signed.serializedSize
                require(account.balance >= amountShor + fee) {
                    "the balance does not cover the amount and fee"
                }
                signed = prepareAndSign(client, entry, to, amountShor, fee, chainId, nonce, version)
                rounds++
            }
            require(account.balance >= amountShor + signed.fee) {
                "the balance does not cover the amount and fee"
            }

            val outcome = client.push(signed)
            if (!outcome.submitted) {
                throw IllegalStateException(
                    buildString {
                        append(texts().get("the node rejected the transaction"))
                        if (outcome.description.isNotBlank()) append(": ${outcome.description}")
                    },
                )
            }
            SendResult(txHash = outcome.txHash, description = outcome.description)
        } catch (e: StatusRuntimeException) {
            throw IllegalStateException(friendlyStatus(e), e)
        } catch (e: StatusException) {
            throw IllegalStateException(nodeError(e.status.description), e)
        }
    }

    private fun prepareAndSign(
        client: NodeClient,
        entry: org.qsc.wallet.core.WalletEntry,
        to: ByteArray,
        amountShor: Long,
        feeShor: Long,
        chainId: ByteArray,
        nonce: Long,
        version: Int,
    ): org.qsc.wallet.proto.Transaction {
        val prepared = client.prepareTransfer(entry.publicKey, to, amountShor, feeShor)
        return TransactionCodec.finalize(
            prepared = prepared,
            chainId = chainId,
            nonce = nonce,
            scheme = entry.scheme,
            secretKey = entry.secretKey,
            version = version,
        )
    }

    private fun persist(wallet: Wallet) {
        vault.write(WalletJson.serialize(wallet).toByteArray(Charsets.UTF_8))
        cached = wallet
        prefs.edit().putBoolean(KEY_SIGNED_OUT, false).apply()
    }

    private fun friendlyStatus(e: StatusRuntimeException): String = when (e.status.code) {
        io.grpc.Status.Code.UNAVAILABLE ->
            texts().get("cannot reach the node at %s. Check the address in Settings and that the node is online.", endpoint())
        io.grpc.Status.Code.DEADLINE_EXCEEDED -> texts().get("the node did not answer in time")
        io.grpc.Status.Code.PERMISSION_DENIED -> texts().get("the node refused this request")
        else -> nodeError(e.status.description)
    }

    private companion object {
        const val KEY_ENDPOINT = "endpoint"
        const val KEY_LANGUAGE = "language"
        const val KEY_SIGNED_OUT = "signed_out"
    }
}
