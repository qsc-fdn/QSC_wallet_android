package org.qsc.wallet.ui

import org.qsc.wallet.core.SignatureScheme

/**
 * Pure, UI-side security helpers. They deliberately depend only on the
 * existing core/data surface (scheme sizes, endpoint text, wallet-file text)
 * so the UI stays defensive while core/data are fixed in parallel. None of
 * these replace core enforcement: prepared-transaction verification, the
 * chain-id pin, TLS transport and a fee cap enforced at signing time must
 * live in core/data, because a malicious node is not bound by UI checks.
 */

/** Minimum export passphrase length (was 8; web wallet uses 12). */
const val EXPORT_MIN_PASSPHRASE_LENGTH = 12

/** Re-authenticate when returning from background after this long. */
const val AUTO_LOCK_TIMEOUT_MS = 60_000L

// ---------------------------------------------------------------------------
// Endpoint transport
// ---------------------------------------------------------------------------

object EndpointSecurity {
    /** True only for an explicitly TLS endpoint (`grpcs://` / `https://`). */
    fun isTlsEndpoint(endpoint: String): Boolean {
        val text = endpoint.trim().lowercase()
        return text.startsWith("grpcs://") || text.startsWith("https://")
    }

    /**
     * Everything that is not explicitly TLS is treated as plaintext,
     * including a bare `host:port` (what the current data layer stores and
     * returns from `NodeEndpoint.toString()`), `grpc://` and `http://`.
     * A scheme-less endpoint must never be assumed encrypted.
     */
    fun isPlaintextEndpoint(endpoint: String): Boolean =
        endpoint.isNotBlank() && !isTlsEndpoint(endpoint)

    /** Host part of `scheme://host:port`, `[ipv6]:port` or `host:port`. */
    fun hostPart(endpoint: String): String {
        var text = endpoint.trim()
        val schemeEnd = text.indexOf("://")
        if (schemeEnd >= 0) text = text.substring(schemeEnd + 3)
        text = text.substringBefore('/')
        if (text.startsWith("[")) {
            val end = text.indexOf(']')
            return if (end > 0) text.substring(1, end) else text
        }
        val colon = text.lastIndexOf(':')
        return if (colon > 0 && text.indexOf(':') == colon) text.substring(0, colon) else text
    }

    /** IPv4 or IPv6 literal (a TLS certificate is rarely valid for these). */
    fun isIpLiteral(endpoint: String): Boolean {
        val host = hostPart(endpoint)
        if (host.contains(':')) return true // IPv6 literal
        val parts = host.split('.')
        return parts.size == 4 && parts.all { part ->
            part.isNotEmpty() && part.all { it.isDigit() } &&
                (part.toIntOrNull()?.let { it in 0..255 } == true)
        }
    }
}

// ---------------------------------------------------------------------------
// Wallet-file import risk classification (warning gate, not a parser)
// ---------------------------------------------------------------------------

enum class ImportRisk {
    /** `encrypted: true` with a QSCW2 payload: the expected format. */
    ENCRYPTED_QSCW2,

    /** Secret key / mnemonic readable in the file as-is. */
    PLAINTEXT,

    /**
     * Encrypted, but the payload is not QSCW2: this is the legacy
     * unauthenticated AES-CTR format (key = SHA-256(passphrase), no salt,
     * no integrity), or an unknown format the core may mis-handle.
     */
    LEGACY_OR_UNKNOWN_ENCRYPTED,

    /** QSCW3 payload: explicitly unsupported; must not be treated as legacy. */
    UNSUPPORTED_QSCW3,

    /** QSCW4 payload (node scrypt format): support depends on core. */
    QSCW4,

    UNKNOWN,
}

data class ImportAssessment(val risk: ImportRisk) {
    /** Anything other than a plain QSCW2 import needs an explicit warning. */
    val requiresWarning: Boolean get() = risk != ImportRisk.ENCRYPTED_QSCW2
}

object ImportRiskClassifier {
    // Base64 prefixes of the payload magics: "QSCW2" -> UVNDVzI, etc.
    private const val QSCW2_B64 = "UVNDVzI"
    private const val QSCW3_B64 = "UVNDVzM"
    private const val QSCW4_B64 = "UVNDVzQ"

    private val encryptedTrue = Regex(""""encrypted"\s*:\s*true""")
    private val encryptedFalse = Regex(""""encrypted"\s*:\s*false""")
    private val hexSeedField = Regex(""""hexseed"\s*:\s*"([0-9a-fA-F]{64,})"""")
    private val mnemonicField = Regex(""""mnemonic"\s*:\s*"([a-z]+(?: [a-z]+){11,})"""")

    /**
     * Heuristic classification of wallet-file text for the import warning
     * dialog. This is intentionally conservative: when in doubt it warns.
     * The authoritative format checks (including refusing QSCW3 instead of
     * legacy-decrypting it) belong in core `WalletCipher`.
     */
    fun classify(text: String): ImportAssessment {
        val risk = when {
            text.contains(QSCW3_B64) || text.contains("QSCW3") ->
                ImportRisk.UNSUPPORTED_QSCW3
            text.contains(QSCW4_B64) || text.contains("QSCW4") ->
                ImportRisk.QSCW4
            encryptedTrue.containsMatchIn(text) && text.contains(QSCW2_B64) ->
                ImportRisk.ENCRYPTED_QSCW2
            encryptedTrue.containsMatchIn(text) ->
                ImportRisk.LEGACY_OR_UNKNOWN_ENCRYPTED
            encryptedFalse.containsMatchIn(text) ||
                hexSeedField.containsMatchIn(text) ||
                mnemonicField.containsMatchIn(text) ->
                ImportRisk.PLAINTEXT
            text.contains(QSCW2_B64) -> ImportRisk.LEGACY_OR_UNKNOWN_ENCRYPTED
            else -> ImportRisk.UNKNOWN
        }
        return ImportAssessment(risk)
    }
}

// ---------------------------------------------------------------------------
// Fee estimation / cap
// ---------------------------------------------------------------------------

object FeeEstimate {
    /**
     * Rough upper bound on the signed transaction size, used only to show
     * the user the network-minimum fee before they confirm a cap. The exact
     * size is known to core/data at signing time; the cap the user confirms
     * here must be enforced there (see WalletViewModel.send).
     */
    fun estimatedSignedSize(scheme: SignatureScheme): Long =
        scheme.signatureSize.toLong() + scheme.publicKeySize.toLong() + 512L

    /** `baseFeePerByte * estimated size`, or null on overflow/unknown fee. */
    fun estimatedMinimumFee(baseFeePerByte: Long?, scheme: SignatureScheme): Long? {
        if (baseFeePerByte == null || baseFeePerByte < 0) return null
        if (baseFeePerByte == 0L) return 0L
        return try {
            Math.multiplyExact(baseFeePerByte, estimatedSignedSize(scheme))
        } catch (_: ArithmeticException) {
            null
        }
    }
}

// ---------------------------------------------------------------------------
// Address display / submit outcome
// ---------------------------------------------------------------------------

/** Full address in space-separated groups, for the send review dialog. */
fun groupedAddress(address: String, groupSize: Int = 8): String =
    address.chunked(groupSize).joinToString(" ")

/**
 * True when the address body is all-lowercase or all-uppercase, i.e. it
 * carries no QIP-55 checksum casing and a typo would not be caught.
 */
fun hasNoChecksumCasing(address: String): Boolean {
    val body = address.removePrefix("Q")
    val hasLower = body.any { it in 'a'..'f' }
    val hasUpper = body.any { it in 'A'..'F' }
    return !(hasLower && hasUpper)
}

/**
 * Conservative classification of a send failure: network/timeout failures
 * after the transaction may have reached the node are "outcome unknown"
 * (the transaction may be on chain; resending can double-pay), not a clean
 * failure. Anything unrecognised is also treated as unknown by the caller
 * unless it is clearly a local validation error.
 */
fun looksLikeUnknownSubmitOutcome(message: String?): Boolean {
    val text = message?.lowercase() ?: return true
    val markers = listOf(
        "timeout", "timed out", "deadline", "unavailable", "cannot reach",
        "connection", "reset", "eof", "broken pipe", "unknown", "internal",
        "did not answer", "network",
    )
    return markers.any { text.contains(it) }
}

/** Local validation errors that certainly happened before any submission. */
fun looksLikeLocalValidationError(message: String?): Boolean {
    val text = message?.lowercase() ?: return false
    val markers = listOf(
        "enter ", "greater than zero", "cannot be negative", "invalid",
        "does not cover", "sending address", "fee cap", "rejected the transaction",
        "locked", "no wallet", "there is no wallet",
    )
    return markers.any { text.contains(it) }
}
