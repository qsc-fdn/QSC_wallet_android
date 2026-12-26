package org.qsc.wallet.data

/**
 * A node gRPC endpoint with an explicit transport security state:
 *
 * - `grpcs://host[:port]` — TLS (system trust, hostname verification).
 *   Default port 443 when omitted.
 * - `grpc://host[:port]` — plaintext, explicitly chosen by the user typing
 *   the scheme. [isInsecurePlaintext] is true and the UI must warn, but
 *   the choice itself is the acknowledgement.
 * - bare `host[:port]` (including the built-in [DEFAULT] and endpoints
 *   stored by older builds) — plaintext that was never explicitly
 *   acknowledged. [requiresPlaintextAcknowledgement] is true and no
 *   connection may be made until the user acknowledges the warning
 *   (WalletRepository.acknowledgePlaintextEndpoint).
 *
 * `http://` / `https://` are rejected, never silently stripped or
 * downgraded: the user is told to use grpc:// or grpcs:// instead.
 */
data class NodeEndpoint(
    val host: String,
    val port: Int,
    val useTls: Boolean = false,
    val plaintextAcknowledged: Boolean = false,
) {
    /** True when traffic to this endpoint is unencrypted and unauthenticated. */
    val isInsecurePlaintext: Boolean get() = !useTls

    /** True when plaintext was not explicitly chosen/acknowledged yet. */
    val requiresPlaintextAcknowledgement: Boolean get() = !useTls && !plaintextAcknowledged

    override fun toString(): String {
        val authority = if (host.contains(':')) "[$host]:$port" else "$host:$port"
        return when {
            useTls -> "grpcs://$authority"
            plaintextAcknowledged -> "grpc://$authority"
            else -> authority
        }
    }

    companion object {
        /**
         * Built-in default node. It is a bare IP with no TLS, so it parses
         * as unacknowledged plaintext: usable only after the user confirms
         * the insecure-connection warning, and marked insecure in the UI.
         */
        const val DEFAULT = "170.106.143.251:19009"
        val LEGACY_DEFAULTS = setOf("148.116.88.170:19009", "151.145.54.229:19009")
        const val DEFAULT_PORT = 19009
        const val DEFAULT_TLS_PORT = 443

        fun parse(input: String): NodeEndpoint {
            val text = input.trim()
            require(text.isNotEmpty()) { "enter a node address" }
            require(text.none { it.isWhitespace() || it.isISOControl() }) {
                "the node address must not contain spaces"
            }
            val lower = text.lowercase()
            val useTls: Boolean
            val acknowledged: Boolean
            val rest: String
            when {
                lower.startsWith("grpcs://") -> {
                    useTls = true
                    acknowledged = false
                    rest = text.substring("grpcs://".length)
                }
                lower.startsWith("grpc://") -> {
                    // Typing the plaintext scheme is the explicit choice.
                    useTls = false
                    acknowledged = true
                    rest = text.substring("grpc://".length)
                }
                lower.startsWith("https://") -> throw IllegalArgumentException(
                    "use grpcs:// for a TLS node connection, not https://",
                )
                lower.startsWith("http://") -> throw IllegalArgumentException(
                    "use grpc:// for a plaintext node connection, not http://",
                )
                "://" in text -> throw IllegalArgumentException(
                    "use grpcs:// (TLS) or grpc:// (plaintext) for the node address",
                )
                else -> {
                    useTls = false
                    acknowledged = false
                    rest = text
                }
            }
            require(rest.isNotEmpty() && '/' !in rest && '?' !in rest && '#' !in rest && '@' !in rest) {
                "enter a node host and port, without a path"
            }
            val host: String
            val portText: String?
            if (rest.startsWith("[")) {
                val end = rest.indexOf(']')
                require(end > 0) { "the IPv6 address is not closed" }
                host = rest.substring(1, end)
                val tail = rest.substring(end + 1)
                require(tail.isEmpty() || tail.startsWith(":")) { "the node address is not valid" }
                portText = tail.removePrefix(":").ifBlank { null }
                require(host.contains(':')) { "the IPv6 address is not valid" }
            } else {
                val colon = rest.lastIndexOf(':')
                if (colon > 0 && rest.indexOf(':') == colon) {
                    host = rest.substring(0, colon)
                    portText = rest.substring(colon + 1)
                } else if (colon >= 0) {
                    // Bare IPv6 without brackets is ambiguous with the port.
                    throw IllegalArgumentException("put an IPv6 node address in [brackets]")
                } else {
                    host = rest
                    portText = null
                }
            }
            require(host.isNotBlank()) { "enter a node host" }
            val port = if (portText == null) {
                if (useTls) DEFAULT_TLS_PORT else DEFAULT_PORT
            } else {
                portText.toIntOrNull()
                    ?: throw IllegalArgumentException("the node port must be a number")
            }
            require(port in 1..65535) { "the node port must be between 1 and 65535" }
            return NodeEndpoint(host, port, useTls, acknowledged)
        }
    }
}
