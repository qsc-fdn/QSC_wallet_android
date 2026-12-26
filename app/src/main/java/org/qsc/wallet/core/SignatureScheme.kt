package org.qsc.wallet.core

/**
 * Scheme ids are consensus values (qsc/crypto/slhdsa.py SIGNATURE_TYPES).
 * Never change or reuse an id.
 */
enum class SignatureScheme(
    val id: Int,
    val wireName: String,
    val title: String,
    val note: String,
    val publicKeySize: Int,
    val secretKeySize: Int,
    val signatureSize: Int,
) {
    ML_DSA_44(
        id = 3,
        wireName = "ml_dsa_44",
        title = "ML-DSA-44",
        note = "Recommended for daily use. Smallest ML-DSA keys and fastest signing.",
        publicKeySize = 1312,
        secretKeySize = 2560,
        signatureSize = 2420,
    ),
    ML_DSA_65(
        id = 4,
        wireName = "ml_dsa_65",
        title = "ML-DSA-65",
        note = "Higher ML-DSA security level. Larger keys and signatures.",
        publicKeySize = 1952,
        secretKeySize = 4032,
        signatureSize = 3309,
    ),
    ML_DSA_87(
        id = 5,
        wireName = "ml_dsa_87",
        title = "ML-DSA-87",
        note = "Highest ML-DSA security level. Largest ML-DSA keys.",
        publicKeySize = 2592,
        secretKeySize = 4896,
        signatureSize = 4627,
    ),
    SLH_DSA_SHA2_256S(
        id = 2,
        wireName = "slh_dsa_sha2_256s",
        title = "SLH-DSA-SHA2-256s",
        note = "Hash-based, critical-use scheme. Very slow signing and a 29 KB signature.",
        publicKeySize = 64,
        secretKeySize = 128,
        signatureSize = 29_792,
    );

    companion object {
        fun fromPublicKeySize(size: Int): SignatureScheme? = entries.firstOrNull { it.publicKeySize == size }
        fun fromId(id: Int): SignatureScheme? = entries.firstOrNull { it.id == id }
        fun fromName(name: String?): SignatureScheme? =
            entries.firstOrNull { it.wireName.equals(name, ignoreCase = true) }
    }
}
