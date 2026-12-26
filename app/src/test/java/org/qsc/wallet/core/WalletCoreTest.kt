package org.qsc.wallet.core

import com.google.protobuf.ByteString
import org.bouncycastle.crypto.params.MLDSAParameters
import org.bouncycastle.crypto.params.MLDSAPublicKeyParameters
import org.bouncycastle.crypto.signers.MLDSASigner
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import org.qsc.wallet.proto.TransferCoinsResp
import org.qsc.wallet.proto.Transaction

class WalletCoreTest {

    @Test
    fun addressMatchesNodeVector() {
        val publicKey = ByteArray(1312) { 1 }
        val expected = "QEC716E16A4B0C3037eFc0C48C5A102689780ceb70344A9e38Ba1Bd955f4D8dE8C34F879E2e9A48E33786565560325956F31B4D61a4E8A1Ff1ce50fAf8F8Fde16"
        assertEquals(expected, QscAddress.toQString(QscAddress.fromPublicKey(publicKey)))
        assertArrayEquals(
            QscAddress.fromPublicKey(publicKey),
            QscAddress.decode(expected),
        )
    }

    @Test
    fun parsesNodeTransferResponseAndHashesIt() {
        val hex = requireNotNull(javaClass.classLoader?.getResourceAsStream("transfer_coins_resp.hex"))
            .bufferedReader()
            .use { it.readText() }
            .trim()
        val response = TransferCoinsResp.parseFrom(Hex.decode(hex))
        val tx = response.extendedTransactionUnsigned.tx

        assertEquals(1, tx.version)
        assertEquals(3, tx.signatureSchemeValue)
        assertEquals(12345L, tx.fee)
        assertEquals(5L, tx.nonce)
        assertEquals(987654321L, tx.transfer.amountsList[0])
        assertEquals(64, tx.transfer.addrsToList[0].size())
        assertEquals(1312, tx.publicKey.size())

        // Version 1 envelopes are refused: only v2 is signed (see PR #1).
        var refused = false
        try {
            TransactionCodec.signableHash(tx, TransactionCodec.mainnetChainId)
        } catch (_: IllegalArgumentException) {
            refused = true
        }
        assertTrue(refused)
    }

    @Test
    fun finalizeSignsWithNodeCompatibleMlDsa() {
        val key = WalletCrypto.generate(SignatureScheme.ML_DSA_44)
        val recipient = ByteArray(64) { 0x22 }
        val prepared = Transaction.newBuilder()
            .setVersion(2)
            .setFee(100)
            .setPublicKey(ByteString.copyFrom(key.publicKey))
            .setTransfer(
                Transaction.Transfer.newBuilder()
                    .addAddrsTo(ByteString.copyFrom(recipient))
                    .addAmounts(5000),
            )
            .build()
        val chainId = TransactionCodec.mainnetChainId
        val signed = TransactionCodec.finalize(
            prepared = prepared,
            chainId = chainId,
            nonce = 9,
            scheme = SignatureScheme.ML_DSA_44,
            secretKey = key.secretKey,
            version = TransactionCodec.VERSION_KECCAK512,
        )

        val signature = signed.signature.toByteArray()
        assertEquals(2420, signature.size)
        val signer = MLDSASigner()
        signer.init(false, MLDSAPublicKeyParameters(MLDSAParameters.ml_dsa_44, key.publicKey))
        val signable = TransactionCodec.signableHash(signed, chainId)
        signer.update(signable, 0, signable.size)
        assertTrue(signer.verifySignature(signature))
        assertArrayEquals(TransactionCodec.txHash(signed, signature), signed.transactionHash.toByteArray())
    }

    @Test
    fun versionTwoUsesKeccak512() {
        assertEquals(1, TransactionCodec.versionAt(3199))
        assertEquals(2, TransactionCodec.versionAt(3200))
        val key = WalletCrypto.generate(SignatureScheme.ML_DSA_44)
        val prepared = Transaction.newBuilder()
            .setVersion(2)
            .setFee(100)
            .setPublicKey(ByteString.copyFrom(key.publicKey))
            .setTransfer(
                Transaction.Transfer.newBuilder()
                    .addAddrsTo(ByteString.copyFrom(ByteArray(64) { 0x22 }))
                    .addAmounts(5000),
            )
            .build()
        val chainId = TransactionCodec.mainnetChainId
        val signed = TransactionCodec.finalize(
            prepared = prepared,
            chainId = chainId,
            nonce = 9,
            scheme = SignatureScheme.ML_DSA_44,
            secretKey = key.secretKey,
            version = TransactionCodec.VERSION_KECCAK512,
        )
        assertEquals(2, signed.version)
        assertEquals(64, TransactionCodec.payloadHash(signed).size)
        assertEquals(64, TransactionCodec.signableHash(signed, chainId).size)
        assertEquals(64, signed.transactionHash.size())
        val signer = MLDSASigner()
        signer.init(false, MLDSAPublicKeyParameters(MLDSAParameters.ml_dsa_44, key.publicKey))
        val signable = TransactionCodec.signableHash(signed, chainId)
        signer.update(signable, 0, signable.size)
        assertTrue(signer.verifySignature(signed.signature.toByteArray()))
        assertArrayEquals(
            TransactionCodec.txHash(signed, signed.signature.toByteArray()),
            signed.transactionHash.toByteArray(),
        )
    }

    @Test
    fun bip39MatchesOfficialVectors() {
        val phrase = "abandon abandon abandon abandon abandon abandon abandon abandon " +
            "abandon abandon abandon abandon abandon abandon abandon abandon " +
            "abandon abandon abandon abandon abandon abandon abandon art"
        assertEquals(phrase, Bip39.entropyToMnemonic(ByteArray(32)))
        assertArrayEquals(ByteArray(32), Bip39.mnemonicToEntropy(phrase))
        assertEquals(
            "bda85446c68413707090a52022edd26a1c9462295029f2e60cd7c4f2bbd309717" +
                "0af7a4d73245cafa9c3cca8d561a7c3de6f5d4a10be8ed2a5e608d68f92fcc8",
            Hex.encode(Bip39.mnemonicToSeed(phrase, "TREZOR")),
        )
        val generated = Bip39.generateMnemonic()
        assertEquals(24, generated.split(' ').size)

        var rejected = false
        try {
            Bip39.mnemonicToEntropy(phrase.replace(" art", " abandon"))
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun mnemonicDerivationMatchesNodeAddresses() {
        val phrase = "abandon abandon abandon abandon abandon abandon abandon abandon " +
            "abandon abandon abandon abandon abandon abandon abandon abandon " +
            "abandon abandon abandon abandon abandon abandon abandon art"
        val cases = listOf(
            Triple(SignatureScheme.ML_DSA_44, 0L, "Q154F092ad6Db8408FDA0EC87e3A8EF0AB727B8Fbf1CDeF8c8BE464B9c841199E93E6Cb3984C25534bE4416952493F2350a882583dC99C897dE085228170328c5"),
            Triple(SignatureScheme.ML_DSA_44, 1L, "Q7FCb459c00F9dc3bD7F67327a814e2D40E0aa347Cf3d322A349539e0b53a99E174B2FdC29A9d7D4d4cDcd52b6da98e6e2368d024e3688e517f97685C0481894f"),
            Triple(SignatureScheme.ML_DSA_65, 0L, "Q09A34bB7b37f9E9a302a0AD1Da18c6265455D9b8050D64ab2B0A26bf36665acD3AfD9Eb45a869A46b93ffB37351b7841bcED946502E6605BA1D324AE4B4fC29c"),
            Triple(SignatureScheme.ML_DSA_87, 0L, "Q3790782110723b7B384D27d95049B15dd75cc2Fef9463806EA6f55A5b6382FAeb42Ca949449F208de9cE956D692b2b0Ccf86BCCB8bA78cBB35bBA00fdAb36Ab9"),
            Triple(SignatureScheme.SLH_DSA_SHA2_256S, 0L, "Q4016f8f30f2b76d2B0ddC4Ee8d527031B2Ab4c0607A2EC559BF92CD49931011a4c712FBd12788a772731Fb5f85365cE6c04E82DE5923E08F22A58E75F2Ace40C"),
        )
        for ((scheme, index, address) in cases) {
            val key = Bip39Derivation.deriveKey(phrase, scheme, index)
            assertEquals(scheme.title, address, QscAddress.toQString(QscAddress.fromPublicKey(key.publicKey)))
        }
        val withPassphrase = Bip39Derivation.deriveKey(phrase, SignatureScheme.ML_DSA_44, 0, "TREZOR")
        assertEquals(
            "Q6393e54D495a0029dE729D1CdAb7B4cBCbB0F2d6ce146C9022B1E222c674cAAB608540e7eAA745096FcB8946D62c2bE687c8DbD894d677f9b887C12c3595f54a",
            QscAddress.toQString(QscAddress.fromPublicKey(withPassphrase.publicKey)),
        )
    }

    @Test
    fun seededKeyGenMatchesNodeVectors() {
        val mldsaSeed = ByteArray(32) { it.toByte() }
        val expected = mapOf(
            SignatureScheme.ML_DSA_44 to Pair("9f107644c1084526af3bc8098680b05499a2325a644e388fb4f970e058d19d46", "04bf6b9f579166a627961dfc5c3bf9717df868db88863856356c4668c8b56b0b"),
            SignatureScheme.ML_DSA_65 to Pair("d666806e11cee19a7c989f7445f90dd419cf4d2d51db8c0fdb4c0f0a542238c9", "9f1e24f47795fe50040384e3d6183988047170fa2d866406b70fe0a3f8216063"),
            SignatureScheme.ML_DSA_87 to Pair("91dc389cfaa01470b7f66eee45a4ae9026d154817c754dfe22298b3fa241ffcd", "764d3e223ed90c07bc91a0ab6ecd170e5c66ffe39f7039298596039a36005435"),
        )
        for ((scheme, hashes) in expected) {
            val key = WalletCrypto.fromSeed(scheme, mldsaSeed)
            assertEquals(hashes.first, sha256(key.publicKey))
            assertEquals(hashes.second, sha256(key.secretKey))
        }
        val slhSeed = ByteArray(96) { it.toByte() }
        val slh = WalletCrypto.fromSeed(SignatureScheme.SLH_DSA_SHA2_256S, slhSeed)
        assertEquals("77bc2592929e69ec3a8546a07b032c8c61db4b1241f89d06821a842e39bb8edd", sha256(slh.publicKey))
        assertEquals("56e57696c22b826a2e33b277afd6ed7e7257980556ee0bb11f828d3ba8a45e1a", sha256(slh.secretKey))
    }

    private fun sha256(bytes: ByteArray): String =
        Hex.encode(MessageDigest.getInstance("SHA-256").digest(bytes))

    @Test
    fun walletCipherRoundTrip() {
        val passphrase = "correct horse battery staple".toCharArray()
        val plaintext = "a wallet payload".toByteArray()
        val payload = WalletCipher.encrypt(plaintext, passphrase)
        assertArrayEquals(plaintext, WalletCipher.decrypt(payload, passphrase))
        assertTrue(WalletCipher.isEncryptedPayload(payload))

        var rejected = false
        try {
            WalletCipher.decrypt(payload, "wrong passphrase".toCharArray())
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }
}
