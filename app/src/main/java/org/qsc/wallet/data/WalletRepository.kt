package org.qsc.wallet.data

import android.content.Context
import io.grpc.StatusException
import io.grpc.StatusRuntimeException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.qsc.wallet.core.Bip39
import org.qsc.wallet.core.Bip39Derivation
import org.qsc.wallet.core.Hex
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
import java.math.BigInteger

data class RemoteSnapshot(
    val status: NodeStatus,
    val account: AccountState,
    val history: List<HistoryItem>,
    /** False when some history records could not be read; do not present as complete. */
    val historyComplete: Boolean = true,
    /** True when the node connection used for this snapshot was plaintext. */
    val insecurePlaintext: Boolean = false,
)

/**
 * Outcome of a send. Only [CONFIRMED] is success: the locally computed
 * tx hash was observed in history. [SUBMITTED_UNCONFIRMED] means the node
 * accepted the transaction and echoed our hash, but inclusion was not
 * observed in time. [UNKNOWN] means the signature left this device and
 * the outcome could not be determined — the UI must tell the user to
 * check history before sending again, and must never auto-retry (a retry
 * with a fresh nonce could double-pay).
 */
enum class SendStatus { CONFIRMED, SUBMITTED_UNCONFIRMED, UNKNOWN }

/**
 * The send was definitively refused: either it stopped before the signature
 * left the device (validation, node preparation, verification, fee cap), or
 * the node explicitly rejected the pushed transaction. No transaction is in
 * flight, so the user may correct the input and send again.
 */
class SendRefusedException(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

data class SendResult(
    val txHash: String,
    val description: String,
    val status: SendStatus = SendStatus.CONFIRMED,
    /** Actual fee of the signed transaction, in shor. */
    val feeShor: Long = 0,
    val nonce: Long = 0,
)

/**
 * A transaction this wallet signed and pushed, not yet seen in history.
 * Shown as pending in the activity list until the chain includes it.
 */
data class PendingTx(
    val txHash: String,
    val senderAddress: String,
    val recipient: String,
    val amountShor: Long,
    val feeShor: Long,
    val feeCapShor: Long,
    val submittedAtMs: Long,
)

/** Import outcome including legacy-format warnings for the UI to surface. */
data class WalletImport(
    val entry: WalletEntry,
    val legacy: Boolean,
    val warnings: List<String>,
)

open class WalletRepository(context: Context) {
    private val appContext = context.applicationContext
    private val vault = KeystoreVault(appContext)
    private val prefs = appContext.getSharedPreferences("qsc-wallet", Context.MODE_PRIVATE)

    @Volatile
    private var cached: Wallet? = null

    @Volatile
    private var sharedClient: NodeClient? = null

    @Volatile
    private var sharedEndpoint: NodeEndpoint? = null

    open fun wallet(): Wallet? {
        cached?.let { return it }
        val data = vault.read() ?: return null
        val wallet = WalletJson.parse(String(data, Charsets.UTF_8))
        cached = wallet
        return wallet
    }

    open fun hasWallet(): Boolean = vault.exists()

    open fun isSignedOut(): Boolean = prefs.getBoolean(KEY_SIGNED_OUT, false)

    /** Drop the open wallet and stay signed out until the user opens it again. */
    open fun signOut() {
        cached = null
        prefs.edit().putBoolean(KEY_SIGNED_OUT, true).apply()
    }

    open suspend fun openSavedWallet(): Wallet? = withContext(Dispatchers.IO) {
        val wallet = wallet()
        if (wallet != null) prefs.edit().putBoolean(KEY_SIGNED_OUT, false).apply()
        wallet
    }

    /**
     * The configured endpoint with its transport security state. A bare
     * (plaintext) endpoint, including endpoints stored by older builds, carries
     * requiresPlaintextAcknowledgement until the user confirms the
     * insecure-connection warning; no connection is made before that.
     */
    open fun endpoint(): NodeEndpoint {
        val parsed = try {
            // An old build stored a previous Oracle address. Move it to the new default.
            val stored = prefs.getString(KEY_ENDPOINT, null)
            if (stored in NodeEndpoint.LEGACY_DEFAULTS) {
                prefs.edit()
                    .putString(KEY_ENDPOINT, NodeEndpoint.DEFAULT)
                    .putBoolean(KEY_PLAINTEXT_ACK, false)
                    .apply()
                NodeEndpoint.parse(NodeEndpoint.DEFAULT)
            } else {
                NodeEndpoint.parse(stored ?: NodeEndpoint.DEFAULT)
            }
        } catch (_: Exception) {
            NodeEndpoint.parse(NodeEndpoint.DEFAULT)
        }
        return if (!parsed.useTls && !parsed.plaintextAcknowledged &&
            prefs.getBoolean(KEY_PLAINTEXT_ACK, false)
        ) {
            parsed.copy(plaintextAcknowledged = true)
        } else {
            parsed
        }
    }

    /**
     * Store a new endpoint. `grpcs://` is TLS; `grpc://` is plaintext the
     * user explicitly chose; a bare host is plaintext that still needs
     * [acknowledgePlaintextEndpoint] (or [plaintextAcknowledged] here,
     * passed only after showing the warning) before it can be used.
     */
    open fun setEndpoint(input: String, plaintextAcknowledged: Boolean = false) {
        val parsed = NodeEndpoint.parse(input)
        val acknowledged = !parsed.useTls &&
            (parsed.plaintextAcknowledged || plaintextAcknowledged)
        val endpoint = parsed.copy(plaintextAcknowledged = acknowledged)
        prefs.edit()
            .putString(KEY_ENDPOINT, endpoint.toString())
            .putBoolean(KEY_PLAINTEXT_ACK, acknowledged)
            .apply()
        dropClient()
    }

    /** Record that the user confirmed the insecure-plaintext warning for the current endpoint. */
    open fun acknowledgePlaintextEndpoint() {
        prefs.edit().putBoolean(KEY_PLAINTEXT_ACK, true).apply()
        dropClient()
    }

    open fun language(): AppLanguage =
        AppLanguage.fromId(prefs.getString(KEY_LANGUAGE, AppLanguage.SYSTEM.id))

    open fun setLanguage(language: AppLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, language.id).apply()
    }

    open fun texts(): Texts = textsFor(language())

    /** Make a new key and phrase in memory. Call [saveWallet] only after the phrase check. */
    open suspend fun createWallet(scheme: SignatureScheme): WalletEntry = withContext(Dispatchers.IO) {
        val phrase = Bip39.generateMnemonic()
        val generated = Bip39Derivation.deriveKey(phrase, scheme, 0, "")
        entryFor(generated, scheme, phrase, 0)
    }

    open suspend fun saveWallet(entry: WalletEntry) = withContext(Dispatchers.IO) {
        persist(Wallet(listOf(entry)))
    }

    open suspend fun restoreWallet(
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

    /**
     * Import a wallet file. Plaintext/legacy files are refused unless
     * [allowLegacy] is true (pass only after the user confirmed the
     * warning); the result still flags them in [WalletImport.legacy] /
     * [WalletImport.warnings] so the UI can show the warning afterwards.
     */
    open suspend fun importWalletDetailed(
        text: String,
        passphrase: CharArray?,
        allowLegacy: Boolean = false,
    ): WalletImport = withContext(Dispatchers.IO) {
        val result = try {
            WalletJson.importNodeWalletDetailed(text, passphrase, allowLegacy)
        } catch (e: org.json.JSONException) {
            throw IllegalArgumentException("this file is not a QSC wallet")
        }
        persist(result.wallet)
        WalletImport(result.wallet.primary, result.legacy, result.warnings)
    }

    /** Import, refusing plaintext/legacy files. Prefer [importWalletDetailed]. */
    open suspend fun importWallet(text: String, passphrase: CharArray?): WalletEntry =
        importWalletDetailed(text, passphrase, allowLegacy = false).entry

    open suspend fun exportWallet(passphrase: CharArray): String = withContext(Dispatchers.IO) {
        val wallet = wallet() ?: throw IllegalStateException("there is no wallet to export")
        WalletJson.exportNodeWallet(wallet, passphrase)
    }

    open fun deleteWallet() {
        vault.clear()
        cached = null
        prefs.edit().putBoolean(KEY_SIGNED_OUT, false).remove(KEY_PENDING).apply()
    }

    /** Pending (pushed, not yet included) transactions saved by the UI. */
    open fun loadPending(): List<PendingTx> {
        val raw = prefs.getString(KEY_PENDING, null) ?: return emptyList()
        return try {
            val array = org.json.JSONArray(raw)
            val list = ArrayList<PendingTx>(array.length())
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                list += PendingTx(
                    txHash = o.getString("txHash"),
                    senderAddress = o.getString("senderAddress"),
                    recipient = o.getString("recipient"),
                    amountShor = o.getLong("amountShor"),
                    feeShor = o.getLong("feeShor"),
                    feeCapShor = o.getLong("feeCapShor"),
                    submittedAtMs = o.getLong("submittedAtMs"),
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    open fun savePending(list: List<PendingTx>) {
        val array = org.json.JSONArray()
        for (p in list) {
            array.put(
                org.json.JSONObject()
                    .put("txHash", p.txHash)
                    .put("senderAddress", p.senderAddress)
                    .put("recipient", p.recipient)
                    .put("amountShor", p.amountShor)
                    .put("feeShor", p.feeShor)
                    .put("feeCapShor", p.feeCapShor)
                    .put("submittedAtMs", p.submittedAtMs),
            )
        }
        prefs.edit().putString(KEY_PENDING, array.toString()).apply()
    }

    /**
     * True if [txHashHex] (locally computed) appears in the address history.
     * Errors propagate; the caller keeps waiting instead of treating a failed
     * read as absence.
     */
    open suspend fun hasTransaction(txHashHex: String): Boolean = withContext(Dispatchers.IO) {
        val wallet = wallet() ?: return@withContext false
        client().hasTransaction(wallet.primary.addressBytes, txHashHex)
    }

    /**
     * Fresh node status, balance and history. Failures propagate: a failed
     * balance/history read is an error for the UI to show, never a masked
     * zero balance or empty history.
     */
    open suspend fun snapshot(): RemoteSnapshot = withContext(Dispatchers.IO) {
        val wallet = wallet() ?: throw IllegalStateException("there is no wallet")
        val entry = wallet.primary
        try {
            val target = endpoint()
            val client = client()
            val status = client.nodeStatus()
            val account = client.accountState(entry.addressBytes)
            val history = client.historyResult(entry.addressBytes)
            RemoteSnapshot(
                status = status,
                account = account,
                history = history.items,
                historyComplete = history.complete,
                insecurePlaintext = target.isInsecurePlaintext,
            )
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
        sharedClient = null
        sharedEndpoint = null
        // NodeClient refuses unacknowledged plaintext; let that propagate.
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

    private fun nodeError(description: String?): String =
        texts().get(description?.takeIf { it.isNotBlank() } ?: "the node call failed")

    /**
     * Send [amountShor] to [recipient]. [feeShor] is the requested fee
     * (0 = network minimum) and [feeCapShor], when given, is the maximum
     * fee the user confirmed; it is never exceeded. Without [feeCapShor],
     * an explicit [feeShor] is its own cap and a blank fee is capped by
     * [TransactionCodec.blankFeeCap] (at most 0.01 QSC). The node-prepared
     * transaction is verified field by field against this intent and the
     * pinned mainnet chain_id before signing; any mismatch refuses.
     *
     * Exactly one push is attempted, and this returns as soon as the node
     * answers; it does not wait for a block. [SendStatus.SUBMITTED_UNCONFIRMED]
     * means the node accepted the transaction and echoed our hash;
     * [SendStatus.UNKNOWN] means the signature left this device and the
     * outcome could not be determined. Inclusion is checked later in the
     * background with [hasTransaction]; the caller must not retry automatically.
     */
    open suspend fun send(
        recipient: String,
        amountShor: Long,
        feeShor: Long,
        feeCapShor: Long? = null,
    ): SendResult = withContext(Dispatchers.IO) {
        // Everything before the push is a refusal if it fails: nothing is
        // signed or submitted, so it is reported as an error (not UNKNOWN).
        val preparation = try {
            prepareAndSign(recipient, amountShor, feeShor, feeCapShor)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: SendRefusedException) {
            throw e
        } catch (e: StatusRuntimeException) {
            throw SendRefusedException(friendlyStatus(e), e)
        } catch (e: StatusException) {
            throw SendRefusedException(nodeError(e.status.description), e)
        } catch (e: Exception) {
            throw SendRefusedException(
                e.message?.takeIf { it.isNotBlank() } ?: "the transaction was refused. Nothing was signed.",
                e,
            )
        }
        val client = preparation.client
        val signed = preparation.signed
        val verifiedFee = preparation.feeShor
        val expectedNonce = preparation.nonce

        // From here the signature leaves the device exactly once. A
        // transport failure is an unknown outcome, not a failure to retry.
        val localTxHash = Hex.encode(signed.transactionHash.toByteArray())
        var outcome: PushOutcome? = null
        try {
            outcome = client.push(signed)
        } catch (_: StatusRuntimeException) {
            // Outcome unknown; inclusion polling below may still confirm it.
        } catch (_: StatusException) {
            // Outcome unknown; inclusion polling below may still confirm it.
        }
        if (outcome != null && !outcome.submitted &&
            (outcome.code == "ERROR" || outcome.code == "VALIDATION_FAILED")
        ) {
            throw SendRefusedException(
                buildString {
                    append(texts().get("the node rejected the transaction"))
                    val description = outcome.description.trim().take(200)
                    if (description.isNotBlank()) append(": $description")
                },
            )
        }
        val pushOutcome = outcome
        val claimMatches = pushOutcome != null && pushOutcome.submitted &&
            pushOutcome.txHash.equals(localTxHash, ignoreCase = true)
        val status = when {
            claimMatches -> SendStatus.SUBMITTED_UNCONFIRMED
            else -> SendStatus.UNKNOWN
        }
        val description = when (status) {
            SendStatus.CONFIRMED -> "Confirmed. Transaction $localTxHash"
            SendStatus.SUBMITTED_UNCONFIRMED ->
                "Submitted but not yet confirmed. Transaction $localTxHash has not " +
                    "appeared in history yet — check history before sending again."
            SendStatus.UNKNOWN ->
                "The outcome is unknown: the node did not confirm submission of " +
                    "transaction $localTxHash. Check history before sending again — do not resend yet."
        }
        SendResult(
            txHash = localTxHash,
            description = description,
            status = status,
            feeShor = verifiedFee,
            nonce = expectedNonce,
        )
    }

    private data class SignedPreparation(
        val client: NodeClient,
        val signed: org.qsc.wallet.proto.Transaction,
        val feeShor: Long,
        val nonce: Long,
        val addressBytes: ByteArray,
    )

    /**
     * Validate the user's intent, fetch and verify the node-prepared
     * transaction against the pinned mainnet chain_id and fee cap, then sign
     * once. Throws on any refusal; no exception here means nothing was signed.
     */
    private fun prepareAndSign(
        recipient: String,
        amountShor: Long,
        feeShor: Long,
        feeCapShor: Long?,
    ): SignedPreparation {
        require(amountShor > 0) { "enter an amount greater than zero" }
        require(feeShor >= 0) { "the fee cannot be negative" }
        require(feeCapShor == null || feeCapShor >= feeShor) {
            "the fee cap is below the requested fee"
        }
        val wallet = wallet() ?: throw IllegalStateException("there is no wallet")
        val entry = wallet.primary
        val to = QscAddress.decode(recipient)
        require(!to.contentEquals(entry.addressBytes)) { "the recipient is the sending address" }

        val client = client()
        val status = client.nodeStatus()
        if (!status.synced) {
            throw IllegalStateException("the node is not synced. Nothing was signed.")
        }
        if (status.height < TransactionCodec.KECCAK512_ACTIVATION_HEIGHT) {
            // Mainnet is far past the v2 activation height; a node
            // claiming less is on another chain or far behind. Never
            // downgrade the envelope on a node's say-so.
            throw IllegalStateException(
                "the node reports a block height before the current network. Nothing was signed.",
            )
        }
        // Refuse a node on a different chain; sign only for the pin.
        TransactionCodec.verifyChainId(client.chainId())
        val account = client.accountState(entry.addressBytes)
        if (account.nonce == Long.MAX_VALUE) {
            throw IllegalStateException("the account nonce is out of range. Nothing was signed.")
        }
        val expectedNonce = account.nonce + 1
        if (BigInteger.valueOf(amountShor) > BigInteger.valueOf(account.balance)) {
            throw IllegalStateException("the balance does not cover the amount and fee")
        }

        val feeCap = feeCapShor ?: if (feeShor == 0L) {
            TransactionCodec.blankFeeCap(amountShor)
        } else {
            feeShor
        }
        val intent = TransactionCodec.Intent(
            fromAddress = entry.addressBytes,
            publicKey = entry.publicKey,
            scheme = entry.scheme,
            toAddress = to,
            amountShor = amountShor,
            feeCapShor = feeCap,
            expectedNonce = expectedNonce,
        )

        // The node charges baseFee per byte of the final signed
        // transaction and drops transactions that pay less. Size the
        // signed form without signing, raise the requested fee when
        // needed, but never above the cap: a node inflating baseFee
        // can at most make us refuse, not burn the balance as fees.
        var fee = feeShor
        var verified: TransactionCodec.Verified? = null
        var rounds = 0
        while (verified == null) {
            val prepared = client.prepareTransfer(entry.publicKey, to, amountShor, fee)
            val candidate = TransactionCodec.verifyPrepared(prepared, intent)
            val required = BigInteger.valueOf(status.baseFee) *
                BigInteger.valueOf(
                    TransactionCodec.estimatedSignedSize(candidate.taggedTx, entry.scheme).toLong(),
                )
            when {
                required <= BigInteger.valueOf(candidate.feeShor) -> verified = candidate
                required > BigInteger.valueOf(feeCap) -> throw IllegalStateException(
                    "the network fee is above your limit. Enter a higher fee explicitly " +
                        "if you want to pay it. Nothing was signed.",
                )
                rounds >= 3 -> throw IllegalStateException(
                    "the node did not prepare the transaction with the requested fee. " +
                        "Nothing was signed.",
                )
                else -> {
                    fee = required.toLong()
                    rounds++
                }
            }
        }
        val verifiedTx = verified
            ?: throw IllegalStateException("the transaction was not verified. Nothing was signed.")
        val verifiedFee = verifiedTx.feeShor
        val total = BigInteger.valueOf(amountShor) + BigInteger.valueOf(verifiedFee)
        if (total > BigInteger.valueOf(account.balance)) {
            throw IllegalStateException("the balance does not cover the amount and fee")
        }
        val signed = TransactionCodec.signVerified(verifiedTx, entry.scheme, entry.secretKey)
        return SignedPreparation(client, signed, verifiedFee, expectedNonce, entry.addressBytes)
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
        const val KEY_PLAINTEXT_ACK = "endpoint_plaintext_acknowledged"
        const val KEY_LANGUAGE = "language"
        const val KEY_SIGNED_OUT = "signed_out"
        const val KEY_PENDING = "pending_txs"
    }
}
