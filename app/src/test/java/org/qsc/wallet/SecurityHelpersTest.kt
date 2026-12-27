package org.qsc.wallet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.qsc.wallet.core.SignatureScheme
import org.qsc.wallet.ui.EndpointSecurity
import org.qsc.wallet.ui.EXPORT_MIN_PASSPHRASE_LENGTH
import org.qsc.wallet.ui.FeeEstimate
import org.qsc.wallet.ui.ImportRisk
import org.qsc.wallet.ui.ImportRiskClassifier
import org.qsc.wallet.ui.SensitiveAction
import org.qsc.wallet.ui.failsClosedWithoutDeviceLock
import org.qsc.wallet.ui.groupedAddress
import org.qsc.wallet.ui.hasNoChecksumCasing
import org.qsc.wallet.ui.looksLikeLocalValidationError
import org.qsc.wallet.ui.looksLikeUnknownSubmitOutcome
import java.util.Base64

/** Pure UI security helpers: endpoint, import warning, fee cap, lock policy. */
class SecurityHelpersTest {

    @Test
    fun onlyExplicitTlsEndpointsAreTls() {
        assertTrue(EndpointSecurity.isTlsEndpoint("grpcs://node.example.com:19009"))
        assertTrue(EndpointSecurity.isTlsEndpoint("https://node.example.com:19009"))
        assertTrue(EndpointSecurity.isPlaintextEndpoint("170.106.143.251:19009"))
        assertTrue(EndpointSecurity.isPlaintextEndpoint("grpc://node.example.com:19009"))
        assertTrue(EndpointSecurity.isPlaintextEndpoint("http://node.example.com:19009"))
        assertTrue(EndpointSecurity.isPlaintextEndpoint("node.example.com:19009"))
        assertFalse(EndpointSecurity.isPlaintextEndpoint("grpcs://node.example.com:19009"))
    }

    @Test
    fun ipLiteralDetection() {
        assertTrue(EndpointSecurity.isIpLiteral("grpcs://170.106.143.251:19009"))
        assertTrue(EndpointSecurity.isIpLiteral("[2001:db8::1]:19009"))
        assertFalse(EndpointSecurity.isIpLiteral("grpcs://node.example.com:19009"))
    }

    @Test
    fun importClassification() {
        fun payload(magic: String, filler: Byte = 0): String =
            Base64.getEncoder().encodeToString(magic.toByteArray() + ByteArray(64) { filler })

        assertEquals(
            ImportRisk.ENCRYPTED_QSCW2,
            ImportRiskClassifier.classify(
                """{"encrypted":true,"addresses":[{"hexseed":"${payload("QSCW2")}"}]}""",
            ).risk,
        )
        // Salt bytes change the base64 characters after the magic; the
        // classification must decode the magic, not match a fixed prefix.
        assertEquals(
            ImportRisk.ENCRYPTED_QSCW2,
            ImportRiskClassifier.classify(
                """{"encrypted":true,"addresses":[{"hexseed":"${payload("QSCW2", 0xAB.toByte())}"}]}""",
            ).risk,
        )
        assertEquals(
            ImportRisk.PLAINTEXT,
            ImportRiskClassifier.classify(
                """{"encrypted":false,"addresses":[{"hexseed":"${"ab".repeat(64)}"}]}""",
            ).risk,
        )
        assertEquals(
            ImportRisk.LEGACY_OR_UNKNOWN_ENCRYPTED,
            ImportRiskClassifier.classify(
                """{"encrypted":true,"addresses":[{"hexseed":"${payload("XXXXX")}"}]}""",
            ).risk,
        )
        assertEquals(
            ImportRisk.UNSUPPORTED_QSCW3,
            ImportRiskClassifier.classify(
                """{"encrypted":true,"addresses":[{"hexseed":"${payload("QSCW3")}"}]}""",
            ).risk,
        )
        val qscw4 = ImportRiskClassifier.classify(
            """{"encrypted":true,"addresses":[{"hexseed":"${payload("QSCW4", 0xAB.toByte())}"}]}""",
        )
        assertEquals(ImportRisk.ENCRYPTED_QSCW4, qscw4.risk)
        assertFalse("QSCW4 is a supported encrypted format and needs no warning", qscw4.requiresWarning)
        assertFalse(ImportRiskClassifier.classify("""{"encrypted":true,"addresses":[{"hexseed":"${payload("QSCW2")}"}]}""").requiresWarning)
        assertTrue(ImportRiskClassifier.classify("{}").requiresWarning)
    }

    @Test
    fun feeEstimateOverflowAndUnknown() {
        assertNull(FeeEstimate.estimatedMinimumFee(null, SignatureScheme.ML_DSA_44))
        assertNull(FeeEstimate.estimatedMinimumFee(-1, SignatureScheme.ML_DSA_44))
        assertNull(FeeEstimate.estimatedMinimumFee(Long.MAX_VALUE, SignatureScheme.ML_DSA_44))
        assertEquals(0L, FeeEstimate.estimatedMinimumFee(0, SignatureScheme.ML_DSA_44))
        val estimate = FeeEstimate.estimatedMinimumFee(10, SignatureScheme.ML_DSA_44)
        assertTrue(estimate != null && estimate > 0)
    }

    @Test
    fun addressDisplayAndChecksumCasing() {
        assertEquals("Q154F092 ad6Db840", groupedAddress("Q154F092ad6Db840"))
        assertTrue(hasNoChecksumCasing("Q" + "ab".repeat(64)))
        assertTrue(hasNoChecksumCasing("Q" + "AB".repeat(64)))
        assertFalse(hasNoChecksumCasing("Q154F092ad6Db840"))
    }

    @Test
    fun submitOutcomeClassification() {
        assertTrue(looksLikeUnknownSubmitOutcome("the node did not answer in time"))
        assertTrue(looksLikeUnknownSubmitOutcome("cannot reach the node"))
        assertTrue(looksLikeUnknownSubmitOutcome(null))
        assertTrue(looksLikeLocalValidationError("the balance does not cover the amount and fee"))
        assertFalse(looksLikeUnknownSubmitOutcome("the balance does not cover the amount"))
    }

    @Test
    fun lockPolicy() {
        assertEquals(12, EXPORT_MIN_PASSPHRASE_LENGTH)
        assertTrue(SensitiveAction.REVEAL_PHRASE.failsClosedWithoutDeviceLock())
        assertTrue(SensitiveAction.EXPORT.failsClosedWithoutDeviceLock())
        assertFalse(SensitiveAction.SEND.failsClosedWithoutDeviceLock())
        assertFalse(SensitiveAction.ERASE.failsClosedWithoutDeviceLock())
        assertFalse(SensitiveAction.ENDPOINT_CHANGE.failsClosedWithoutDeviceLock())
        assertFalse(SensitiveAction.UNLOCK.failsClosedWithoutDeviceLock())
    }
}
