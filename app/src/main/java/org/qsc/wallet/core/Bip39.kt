package org.qsc.wallet.core

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * BIP39 24-word English phrases, with the same checks as the node
 * (qsc/crypto/bip39.py). Only 24-word phrases are accepted.
 */
object Bip39 {
    const val WORD_COUNT = 24
    private const val ENTROPY_BYTES = 32
    private const val CHECKSUM_BITS = 8

    private val wordlist: List<String> by lazy {
        val stream = Bip39::class.java.getResourceAsStream("/bip39_english.txt")
            ?: error("the BIP39 word list is missing")
        stream.bufferedReader(Charsets.UTF_8).use { reader ->
            reader.readLines().map { it.trim() }.filter { it.isNotEmpty() }
        }.also { require(it.size == 2048) { "the BIP39 word list must have 2048 words" } }
    }

    private val wordIndex: Map<String, Int> by lazy {
        wordlist.withIndex().associate { (i, word) -> word to i }
    }

    fun wordlist(): List<String> = wordlist

    fun isWord(word: String): Boolean = wordIndex.containsKey(word)

    fun normalizeText(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFKD)

    fun normalizeMnemonic(phrase: String): String =
        normalizeText(phrase).trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

    fun entropyToMnemonic(entropy: ByteArray): String {
        require(entropy.size == ENTROPY_BYTES) { "BIP39 entropy must be 32 bytes" }
        val checksum = MessageDigest.getInstance("SHA-256").digest(entropy)[0]
        val words = ArrayList<String>(WORD_COUNT)
        var acc = 0L
        var accBits = 0
        for (byte in entropy + byteArrayOf(checksum)) {
            acc = (acc shl 8) or (byte.toLong() and 0xFF)
            accBits += 8
            while (accBits >= 11) {
                accBits -= 11
                words += wordlist[((acc ushr accBits) and 0x7FF).toInt()]
            }
        }
        require(words.size == WORD_COUNT)
        return words.joinToString(" ")
    }

    fun generateMnemonic(random: SecureRandom = SecureRandom()): String {
        val entropy = ByteArray(ENTROPY_BYTES)
        random.nextBytes(entropy)
        return entropyToMnemonic(entropy)
    }

    @Throws(IllegalArgumentException::class)
    fun mnemonicToEntropy(phrase: String): ByteArray {
        val normalized = normalizeMnemonic(phrase)
        val words = if (normalized.isEmpty()) emptyList() else normalized.split(' ')
        if (words.size != WORD_COUNT) {
            throw IllegalArgumentException("A recovery phrase must have 24 words.")
        }
        var bits = BigInteger.ZERO
        for ((i, word) in words.withIndex()) {
            val index = wordIndex[word]
                ?: throw IllegalArgumentException("The recovery phrase has a word that is not in the BIP39 word list.")
            bits = bits.shiftLeft(11).or(BigInteger.valueOf(index.toLong()))
        }
        val checksum = bits.and(BigInteger.valueOf(0xFF)).toInt()
        val entropyInt = bits.shiftRight(CHECKSUM_BITS)
        val raw = entropyInt.toByteArray()
        val entropy = ByteArray(ENTROPY_BYTES)
        val start = if (raw.size > ENTROPY_BYTES) raw.size - ENTROPY_BYTES else 0
        val length = raw.size - start
        System.arraycopy(raw, start, entropy, ENTROPY_BYTES - length, length)
        val expected = MessageDigest.getInstance("SHA-256").digest(entropy)[0].toInt() and 0xFF
        if (expected != checksum) {
            throw IllegalArgumentException("The recovery phrase checksum is not valid.")
        }
        return entropy
    }

    fun mnemonicToSeed(phrase: String, passphrase: String = ""): ByteArray {
        val normalized = normalizeMnemonic(phrase)
        val salt = "mnemonic" + normalizeText(passphrase)
        val spec = PBEKeySpec(
            normalized.toCharArray(),
            salt.toByteArray(Charsets.UTF_8),
            2048,
            512,
        )
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA512").generateSecret(spec).encoded
    }
}
