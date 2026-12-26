package org.qsc.wallet.core

import org.bouncycastle.crypto.digests.KeccakDigest
import org.bouncycastle.crypto.digests.SHAKEDigest

/**
 * QSC addresses are the last 64 bytes of Keccak-512("QSC-ADDR-v1" || public key).
 * The display form is "Q" plus 128 hex characters, with a SHAKE-256 based
 * mixed-case checksum (QIP-55). See qsc/crypto/address.py in the node.
 */
object QscAddress {
    private val DOMAIN = "QSC-ADDR-v1".toByteArray(Charsets.US_ASCII)
    const val PREFIX = 'Q'
    const val ADDRESS_BYTES = 64
    const val STRING_LENGTH = 1 + ADDRESS_BYTES * 2

    fun fromPublicKey(publicKey: ByteArray): ByteArray {
        val digest = KeccakDigest(512)
        digest.update(DOMAIN, 0, DOMAIN.size)
        digest.update(publicKey, 0, publicKey.size)
        val hash = ByteArray(64)
        digest.doFinal(hash, 0)
        return hash
    }

    fun toQString(address: ByteArray): String {
        require(address.size == ADDRESS_BYTES) { "address must be 64 bytes" }
        val hex = Hex.encode(address)
        val shake = SHAKEDigest(256)
        val ascii = hex.toByteArray(Charsets.US_ASCII)
        shake.update(ascii, 0, ascii.size)
        val checksum = ByteArray(ADDRESS_BYTES)
        shake.doFinal(checksum, 0, checksum.size)
        val out = hex.toCharArray()
        for (i in out.indices) {
            if (out[i] in 'a'..'f') {
                val nibble = if (i % 2 == 0) {
                    (checksum[i / 2].toInt() ushr 4) and 0x0f
                } else {
                    checksum[i / 2].toInt() and 0x0f
                }
                if (nibble >= 8) out[i] = out[i].uppercaseChar()
            }
        }
        return PREFIX + String(out)
    }

    fun decode(value: String): ByteArray {
        val text = value.trim()
        require(text.startsWith(PREFIX)) { "an address starts with Q" }
        require(text.length == STRING_LENGTH) { "an address is 129 characters" }
        val hexPart = text.substring(1)
        require(Hex.isHex(hexPart)) { "the address is not hexadecimal" }
        val bytes = Hex.decode(hexPart)
        require(bytes.size == ADDRESS_BYTES) { "an address is 64 bytes" }
        val lower = hexPart.lowercase()
        val upper = hexPart.uppercase()
        if (hexPart != lower && hexPart != upper && text != toQString(bytes)) {
            throw IllegalArgumentException("the address checksum is wrong")
        }
        return bytes
    }

    fun isValid(value: String): Boolean = try {
        decode(value)
        true
    } catch (_: Exception) {
        false
    }

    fun short(value: String, head: Int = 10, tail: Int = 8): String =
        if (value.length <= head + tail + 1) value else value.take(head) + "…" + value.takeLast(tail)
}
