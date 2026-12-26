package org.qsc.wallet.core

object Hex {
    private val DIGITS = "0123456789abcdef".toCharArray()

    fun encode(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xff
            out[i * 2] = DIGITS[v ushr 4]
            out[i * 2 + 1] = DIGITS[v and 0x0f]
        }
        return String(out)
    }

    fun decode(text: String): ByteArray {
        val clean = text.trim().removePrefix("0x").removePrefix("0X")
        require(clean.length % 2 == 0) { "hex string has an odd length" }
        val out = ByteArray(clean.length / 2)
        for (i in out.indices) {
            val hi = digit(clean[i * 2])
            val lo = digit(clean[i * 2 + 1])
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    fun isHex(text: String): Boolean =
        text.isNotEmpty() && text.length % 2 == 0 && text.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

    private fun digit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> throw IllegalArgumentException("invalid hex character")
    }
}
