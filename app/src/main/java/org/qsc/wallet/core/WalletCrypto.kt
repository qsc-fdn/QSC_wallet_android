package org.qsc.wallet.core

import org.bouncycastle.crypto.generators.MLDSAKeyPairGenerator
import org.bouncycastle.crypto.generators.SLHDSAKeyPairGenerator
import org.bouncycastle.crypto.params.MLDSAKeyGenerationParameters
import org.bouncycastle.crypto.params.MLDSAParameters
import org.bouncycastle.crypto.params.MLDSAPrivateKeyParameters
import org.bouncycastle.crypto.params.MLDSAPublicKeyParameters
import org.bouncycastle.crypto.params.SLHDSAKeyGenerationParameters
import org.bouncycastle.crypto.params.SLHDSAParameters
import org.bouncycastle.crypto.params.SLHDSAPrivateKeyParameters
import org.bouncycastle.crypto.params.SLHDSAPublicKeyParameters
import org.bouncycastle.crypto.signers.MLDSASigner
import org.bouncycastle.crypto.signers.SLHDSASigner
import org.bouncycastle.crypto.signers.slhdsa.SLHDSAEngine
import java.security.SecureRandom

/**
 * Key material uses the raw FIPS 204 / FIPS 205 encodings the node's pqcrypto
 * package stores in wallet.json: ML-DSA secret keys are the expanded key
 * (2560/4032/4896 bytes), SLH-DSA keys are the 128-byte SK||PK encoding.
 */
object WalletCrypto {
    data class GeneratedKey(val publicKey: ByteArray, val secretKey: ByteArray)

    private fun mldsaParams(scheme: SignatureScheme): MLDSAParameters = when (scheme) {
        SignatureScheme.ML_DSA_44 -> MLDSAParameters.ml_dsa_44
        SignatureScheme.ML_DSA_65 -> MLDSAParameters.ml_dsa_65
        SignatureScheme.ML_DSA_87 -> MLDSAParameters.ml_dsa_87
        else -> throw IllegalArgumentException("${scheme.title} is not ML-DSA")
    }

    fun generate(scheme: SignatureScheme): GeneratedKey = when (scheme) {
        SignatureScheme.SLH_DSA_SHA2_256S -> {
            val generator = SLHDSAKeyPairGenerator()
            generator.init(SLHDSAKeyGenerationParameters(SecureRandom(), SLHDSAParameters.sha2_256s))
            val pair = generator.generateKeyPair()
            val priv = pair.private as SLHDSAPrivateKeyParameters
            val pub = pair.public as SLHDSAPublicKeyParameters
            GeneratedKey(pub.encoded, priv.encoded)
        }
        else -> {
            val generator = MLDSAKeyPairGenerator()
            generator.init(MLDSAKeyGenerationParameters(SecureRandom(), mldsaParams(scheme)))
            val pair = generator.generateKeyPair()
            val priv = pair.private as MLDSAPrivateKeyParameters
            val pub = pair.public as MLDSAPublicKeyParameters
            GeneratedKey(pub.encoded, priv.encoded)
        }
    }

    /** Build the same key pair the node builds from a fixed scheme seed. */
    fun fromSeed(scheme: SignatureScheme, seed: ByteArray): GeneratedKey {
        if (scheme == SignatureScheme.SLH_DSA_SHA2_256S) {
            require(seed.size == 96) { "SLH-DSA key generation seed must be 96 bytes" }
            val pair = SLHDSAEngine.implGenerateKeyPair(
                SLHDSAParameters.sha2_256s,
                seed.copyOfRange(0, 32),
                seed.copyOfRange(32, 64),
                seed.copyOfRange(64, 96),
            )
            val priv = pair.private as SLHDSAPrivateKeyParameters
            val pub = pair.public as SLHDSAPublicKeyParameters
            return GeneratedKey(pub.encoded, priv.encoded)
        }
        require(seed.size == 32) { "ML-DSA key generation seed must be 32 bytes" }
        val generator = MLDSAKeyPairGenerator()
        generator.init(MLDSAKeyGenerationParameters(FixedRandom(seed), mldsaParams(scheme)))
        val pair = generator.generateKeyPair()
        val priv = pair.private as MLDSAPrivateKeyParameters
        val pub = pair.public as MLDSAPublicKeyParameters
        return GeneratedKey(pub.encoded, priv.encoded)
    }

    private class FixedRandom(private val seed: ByteArray) : SecureRandom() {
        override fun nextBytes(bytes: ByteArray) {
            require(bytes.size <= seed.size) { "seed is too short" }
            System.arraycopy(seed, 0, bytes, 0, bytes.size)
        }
    }

    fun sign(scheme: SignatureScheme, secretKey: ByteArray, message: ByteArray): ByteArray {
        require(secretKey.size == scheme.secretKeySize) {
            "the secret key size does not match the signature scheme"
        }
        return when (scheme) {
            SignatureScheme.SLH_DSA_SHA2_256S -> {
                val signer = SLHDSASigner()
                signer.init(true, SLHDSAPrivateKeyParameters(SLHDSAParameters.sha2_256s, secretKey))
                signer.generateSignature(message)
            }
            else -> {
                val signer = MLDSASigner()
                signer.init(true, MLDSAPrivateKeyParameters(mldsaParams(scheme), secretKey))
                signer.update(message, 0, message.size)
                signer.generateSignature()
            }
        }
    }

    /** Verify [signature] over [message] under [publicKey]. Never throws on a bad signature. */
    fun verify(
        scheme: SignatureScheme,
        publicKey: ByteArray,
        message: ByteArray,
        signature: ByteArray,
    ): Boolean {
        if (publicKey.size != scheme.publicKeySize || signature.size != scheme.signatureSize) {
            return false
        }
        return try {
            when (scheme) {
                SignatureScheme.SLH_DSA_SHA2_256S -> {
                    val signer = SLHDSASigner()
                    signer.init(false, SLHDSAPublicKeyParameters(SLHDSAParameters.sha2_256s, publicKey))
                    signer.verifySignature(message, signature)
                }
                else -> {
                    val signer = MLDSASigner()
                    signer.init(false, MLDSAPublicKeyParameters(mldsaParams(scheme), publicKey))
                    signer.update(message, 0, message.size)
                    signer.verifySignature(signature)
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * True only if [secretKey] and [publicKey] are a matching pair for
     * [scheme]. SLH-DSA secret keys embed the public key, so that is a
     * direct comparison (and avoids a very slow SLH-DSA signature).
     * ML-DSA expanded secret keys do not embed the public key, so bind by
     * signing a fixed domain-separated challenge and verifying it under
     * the claimed public key; the signature never leaves this call.
     * Used on import so a tampered/mismatched wallet file cannot import
     * as receivable-but-unspendable.
     */
    fun keyPairMatches(scheme: SignatureScheme, publicKey: ByteArray, secretKey: ByteArray): Boolean {
        if (publicKey.size != scheme.publicKeySize || secretKey.size != scheme.secretKeySize) {
            return false
        }
        if (scheme == SignatureScheme.SLH_DSA_SHA2_256S) {
            return secretKey.copyOfRange(64, 128).contentEquals(publicKey)
        }
        val challenge = "QSC-KEY-BINDING-V1".toByteArray(Charsets.US_ASCII) + publicKey
        val signature = try {
            sign(scheme, secretKey, challenge)
        } catch (_: Exception) {
            return false
        }
        return verify(scheme, publicKey, challenge, signature)
    }
}
