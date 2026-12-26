package org.qsc.wallet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.qsc.wallet.core.Bip39
import org.qsc.wallet.core.Bip39Derivation
import org.qsc.wallet.core.Hex
import org.qsc.wallet.core.QscAddress
import org.qsc.wallet.core.SignatureScheme

/**
 * BIP39 derivation vectors from the 2026-12-26 security review
 * (notes-crypto.md), computed independently across Android-formula / web /
 * node for the standard test phrase `abandon` x23 + `art` (all-zero
 * 32-byte entropy). No real keys.
 *
 * These pin the whole chain: BIP39 seed -> QSC wallet seed -> scheme seed
 * -> Bouncy Castle seeded keypair -> QIP-55 address. If a Bouncy Castle
 * upgrade changes seeded keygen expansion, these fail instead of silently
 * restoring a different wallet.
 *
 * NOTE: requires the BIP39 wordlist resource on the unit-test classpath
 * (same resource the app loads) and the Bouncy Castle dependency.
 */
class DerivationVectorsTest {

    private val phrase = (List(23) { "abandon" } + "art").joinToString(" ")

    private data class Vector(
        val scheme: SignatureScheme,
        val index: Long,
        val passphrase: String,
        val schemeSeedPrefixHex: String,
        val address: String,
    )

    private val vectors = listOf(
        Vector(SignatureScheme.ML_DSA_44, 0, "", "4de2f0006d8818b291fe286c62bcba97",
            "Q154F092ad6Db8408FDA0EC87e3A8EF0AB727B8Fbf1CDeF8c8BE464B9c841199E93E6Cb3984C25534bE4416952493F2350a882583dC99C897dE085228170328c5"),
        Vector(SignatureScheme.ML_DSA_44, 0, "TREZOR", "671bca150faab69f62855d9428a9bf1e",
            "Q6393e54D495a0029dE729D1CdAb7B4cBCbB0F2d6ce146C9022B1E222c674cAAB608540e7eAA745096FcB8946D62c2bE687c8DbD894d677f9b887C12c3595f54a"),
        Vector(SignatureScheme.ML_DSA_44, 1, "", "f23fb4b7634808ebb16e3111f6139950",
            "Q7FCb459c00F9dc3bD7F67327a814e2D40E0aa347Cf3d322A349539e0b53a99E174B2FdC29A9d7D4d4cDcd52b6da98e6e2368d024e3688e517f97685C0481894f"),
        Vector(SignatureScheme.ML_DSA_44, 1, "TREZOR", "405f469c58fdf463cd6060ef9fbd4703",
            "Q135D48335C450936Edc342fb31Eb743ACe6D14f143820B562338aEeCdcb55Bf2BFF4e4C56702981247888bA07E7cbc7b416121e64092af016803CD02b675D7DD"),
        Vector(SignatureScheme.ML_DSA_65, 0, "", "269ebaa0355d11d88c498b17e212e947",
            "Q09A34bB7b37f9E9a302a0AD1Da18c6265455D9b8050D64ab2B0A26bf36665acD3AfD9Eb45a869A46b93ffB37351b7841bcED946502E6605BA1D324AE4B4fC29c"),
        Vector(SignatureScheme.ML_DSA_65, 0, "TREZOR", "346fe42494492124d5985e505f09a81c",
            "Q75Df8d4B32b1136b8eB8A1655f5E664642d41b1FBfb9E818b247f245EFb0A8DABCD62eeb6A8F77fBF16B6716Af1153b427AE1bACddD478A9e6B64d289A60ca41"),
        Vector(SignatureScheme.ML_DSA_65, 1, "", "080dffcbe192d272ba4d6c7611ddd495",
            "Q836dAa30c37b7286720eF6A2730D54450d374f18A0c09C892bb89891A6ed09FC0b7EEfB775ff726628AF16353fBD8846d7fF2B3eE29b8DbAb186453A400429a3"),
        Vector(SignatureScheme.ML_DSA_65, 1, "TREZOR", "41d13a7820725f3aa8f80852e6adf085",
            "Q2A65001fd758530f5E38b3defdBE6EA39358d246e5B89A2c3c53c2C15276600D4C36FA4f39a4e7aBb84A195358D0Ebc1d3a9D2bb0eF874856C6DBfe978868635"),
        Vector(SignatureScheme.ML_DSA_87, 0, "", "d3bf441a45990a25d516054f2a7b387a",
            "Q3790782110723b7B384D27d95049B15dd75cc2Fef9463806EA6f55A5b6382FAeb42Ca949449F208de9cE956D692b2b0Ccf86BCCB8bA78cBB35bBA00fdAb36Ab9"),
        Vector(SignatureScheme.ML_DSA_87, 0, "TREZOR", "5445c31c74e444616ae1884092aedb8f",
            "Q346Ada98B2eEC635024B16B1820f9018509f43073731299aFA85a7FD05172263c8D777b02a75B6eb96D9822B5F64d7dA21C6BcefaB6d0d7866a4b2bd5D7A9407"),
        Vector(SignatureScheme.ML_DSA_87, 1, "", "7ab804a697ebe1753bd9e73631f8b121",
            "Qa20928c057F9390e1965AfD903f73B0a358F3a42BcB64f1970D0838336264Cd9C7b68D9280b1Ca99fB95f2E2bdB7809082F516c51b581b55073fF86367810Ab3"),
        Vector(SignatureScheme.ML_DSA_87, 1, "TREZOR", "ec9bcf9f076602cbd2884354c33281c5",
            "Q8B0a6B337CCd556876ed4f4eC361803c9633403B88097d7965843DfAeB51Eec2b3A97579851C3d3f0472fdDbf5d7ee9dA9dC0E5AC0f56cb05E367fb25245f213"),
        Vector(SignatureScheme.SLH_DSA_SHA2_256S, 0, "", "b9fa3dc772c591ee72b8bdb4f8fc4373",
            "Q4016f8f30f2b76d2B0ddC4Ee8d527031B2Ab4c0607A2EC559BF92CD49931011a4c712FBd12788a772731Fb5f85365cE6c04E82DE5923E08F22A58E75F2Ace40C"),
        Vector(SignatureScheme.SLH_DSA_SHA2_256S, 0, "TREZOR", "8a0a06414e58c3cebafd9b5d682db8fe",
            "QbCB42D289310fc115729f374ee9a3a8579585BB7FAF2932BD2F5844C5a2a674C4Fdd10735f8041C8B3121A77bA67a9FCD6Ce96CfBa0f845bd153165FD2349488"),
        Vector(SignatureScheme.SLH_DSA_SHA2_256S, 1, "", "45ff7b2d6523689e7bc72bdadf194d72",
            "Q69B23F8302a9065aFEFbA1C42A380565af1e543A1DB6eB9A320fcB6276204DF955f4EbB876Bf091369b47e563857242B93d68fC101446933ef90f60f669a5adC"),
        Vector(SignatureScheme.SLH_DSA_SHA2_256S, 1, "TREZOR", "f8c9a5af6d79336ef5fd69b8a6dbb476",
            "QEE4a22BDB0E8dAe05E838FC5336d937e731433eD5835975256940E9355143D5EfFcEEd6Eb503640BF51c471364144Ec766614ed57862d3B86EF747F5f528Acd2"),
    )

    @Test
    fun zeroEntropyIsAbandonArtPhrase() {
        assertEquals(phrase, Bip39.entropyToMnemonic(ByteArray(32)))
        assertTrue(Bip39.mnemonicToEntropy(phrase).all { it == 0.toByte() })
    }

    @Test
    fun bip39SeedPrefixes() {
        // Full seeds were truncated in the review notes; pin prefix+suffix.
        val empty = Hex.encode(Bip39.mnemonicToSeed(phrase, ""))
        assertTrue(empty.startsWith("408b285c12383600"))
        assertTrue(empty.endsWith("d399480840"))
        val trezor = Hex.encode(Bip39.mnemonicToSeed(phrase, "TREZOR"))
        assertTrue(trezor.startsWith("bda85446c6841370"))
        assertTrue(trezor.endsWith("2f92fcc8"))
    }

    @Test
    fun allSchemeIndexPassphraseVectors() {
        for (vector in vectors) {
            val bip39Seed = Bip39.mnemonicToSeed(phrase, vector.passphrase)
            val walletSeed = Bip39Derivation.walletSeed(bip39Seed, vector.index)
            val schemeSeed = Bip39Derivation.schemeSeed(walletSeed, vector.scheme)
            assertEquals(
                "scheme seed ${vector.scheme} index=${vector.index}",
                vector.schemeSeedPrefixHex,
                Hex.encode(schemeSeed.copyOfRange(0, 16)),
            )
            val key = Bip39Derivation.deriveKey(
                phrase, vector.scheme, vector.index, vector.passphrase,
            )
            assertEquals(vector.scheme.publicKeySize, key.publicKey.size)
            assertEquals(vector.scheme.secretKeySize, key.secretKey.size)
            val address = QscAddress.toQString(QscAddress.fromPublicKey(key.publicKey))
            assertEquals(
                "address ${vector.scheme} index=${vector.index} pass=${vector.passphrase}",
                vector.address,
                address,
            )
        }
    }
}
