package org.qsc.wallet.data

data class NodeEndpoint(val host: String, val port: Int) {
    override fun toString(): String = if (host.contains(':')) "[$host]:$port" else "$host:$port"

    companion object {
        const val DEFAULT = "170.106.143.251:19009"
        val LEGACY_DEFAULTS = setOf("148.116.88.170:19009", "151.145.54.229:19009")
        const val DEFAULT_PORT = 19009

        fun parse(input: String): NodeEndpoint {
            var text = input.trim()
            require(text.isNotEmpty()) { "enter a node address" }
            text = text.removePrefix("http://").removePrefix("https://").removePrefix("grpc://")
            text = text.substringBefore('/')
            val host: String
            val portText: String?
            if (text.startsWith("[")) {
                val end = text.indexOf(']')
                require(end > 0) { "the IPv6 address is not closed" }
                host = text.substring(1, end)
                portText = text.substring(end + 1).removePrefix(":").ifBlank { null }
            } else {
                val colon = text.lastIndexOf(':')
                if (colon > 0 && text.indexOf(':') == colon) {
                    host = text.substring(0, colon)
                    portText = text.substring(colon + 1)
                } else {
                    host = text
                    portText = null
                }
            }
            require(host.isNotBlank()) { "enter a node host" }
            val port = portText?.toIntOrNull() ?: DEFAULT_PORT
            require(port in 1..65535) { "the node port must be between 1 and 65535" }
            return NodeEndpoint(host, port)
        }
    }
}
