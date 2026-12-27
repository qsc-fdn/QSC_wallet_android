package org.qsc.wallet

import com.google.protobuf.ByteString
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.qsc.wallet.core.Bip39
import org.qsc.wallet.core.Bip39Derivation
import org.qsc.wallet.core.Hex
import org.qsc.wallet.core.QscAddress
import org.qsc.wallet.core.SignatureScheme
import org.qsc.wallet.core.TransactionCodec
import org.qsc.wallet.core.WalletCipher
import org.qsc.wallet.data.NodeClient
import org.qsc.wallet.data.NodeEndpoint
import java.io.File
import java.math.BigInteger
import java.util.Base64

/**
 * Integration tests against a real QSC devnet node (Tutorial/devnet.py) and,
 * optionally, the node's own Python AESHelper for wallet-format interop.
 *
 * These tests are skipped unless the environment points at a running devnet:
 *
 *   QSC_DEVNET_RPC=http://127.0.0.1:21409  (plain host:port, no scheme)
 *   QSC_DEVNET_VALIDATOR_KEY=/tmp/qsc-wallet-devnet/pos-validator.json
 *   QSC_NODE_SRC=/path/to/QSC_node           (optional, for AESHelper interop)
 *   QSC_PYTHON=/path/to/python               (optional, default python3)
 *
 * The devnet chain id differs from the pinned mainnet chain id, so the tests
 * pass the devnet chain id explicitly to TransactionCodec. Production code
 * (WalletRepository.send) always uses the pinned mainnet chain id.
 */
class DevnetIntegrationTest {
    private val rpc: String? = System.getenv("QSC_DEVNET_RPC")
    private val validatorKeyPath: String? = System.getenv("QSC_DEVNET_VALIDATOR_KEY")
    private val nodeSrc: String? = System.getenv("QSC_NODE_SRC")
    private val python: String = System.getenv("QSC_PYTHON") ?: "python3"
    private val scheme = SignatureScheme.ML_DSA_44

    private fun assumeDevnet() {
        assumeTrue("QSC_DEVNET_RPC is not set; skipping devnet integration tests", !rpc.isNullOrBlank())
        assumeTrue(
            "QSC_DEVNET_VALIDATOR_KEY is not set; skipping devnet integration tests",
            !validatorKeyPath.isNullOrBlank(),
        )
    }

    private fun openClient(): NodeClient = NodeClient(NodeEndpoint.parse("grpc://$rpc"))

    /** Validator public/secret key from the devnet key file (no org.json in JVM tests). */
    private fun validator(): Pair<ByteArray, ByteArray> {
        val text = File(validatorKeyPath!!).readText()
        fun field(name: String): String =
            Regex("\"$name\"\\s*:\\s*\"([0-9a-fA-F]+)\"").find(text)?.groupValues?.get(1)
                ?: error("validator key file has no field $name")
        return Hex.decode(field("public_key")) to Hex.decode(field("secret_key"))
    }

    private data class Signed(
        val hash: String,
        val feeShor: Long,
        val nonce: Long,
    )

    /**
     * The app's send path: verify the node-prepared transfer against the
     * user-confirmed intent, size/raise the fee up to the cap, sign locally
     * and push once. Returns the locally computed tx hash.
     */
    private fun prepareSignPush(
        client: NodeClient,
        chainId: ByteArray,
        senderScheme: SignatureScheme,
        senderPk: ByteArray,
        senderSk: ByteArray,
        toAddress: ByteArray,
        amountShor: Long,
        feeCapShor: Long,
        requestedFee: Long = 0L,
    ): Signed {
        val from = QscAddress.fromPublicKey(senderPk)
        val account = client.accountState(from)
        val nonce = account.nonce + 1
        val intent = TransactionCodec.Intent(
            fromAddress = from,
            publicKey = senderPk,
            scheme = senderScheme,
            toAddress = toAddress,
            amountShor = amountShor,
            feeCapShor = feeCapShor,
            expectedNonce = nonce,
        )
        val status = client.nodeStatus()
        var verified = TransactionCodec.verifyPrepared(
            client.prepareTransfer(senderPk, toAddress, amountShor, requestedFee),
            intent,
            chainId = chainId,
        )
        val required = BigInteger.valueOf(status.baseFee) *
            BigInteger.valueOf(TransactionCodec.estimatedSignedSize(verified.taggedTx, senderScheme).toLong())
        if (required > BigInteger.valueOf(verified.feeShor)) {
            val fee = required.toLong()
            assertTrue("network minimum fee must fit the confirmed cap", fee <= feeCapShor)
            verified = TransactionCodec.verifyPrepared(
                client.prepareTransfer(senderPk, toAddress, amountShor, fee),
                intent,
                chainId = chainId,
            )
        }
        val signed = TransactionCodec.signVerified(verified, senderScheme, senderSk, chainId = chainId)
        val localHash = Hex.encode(signed.transactionHash.toByteArray())
        val outcome = client.push(signed)
        assertTrue(
            "node must accept the transfer: ${outcome.code} ${outcome.description}",
            outcome.submitted,
        )
        assertTrue("node must echo the locally computed hash", localHash.equals(outcome.txHash, ignoreCase = true))
        return Signed(localHash, verified.feeShor, nonce)
    }

    private fun waitFor(timeoutMs: Long = 30_000, predicate: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (predicate()) return true
            Thread.sleep(500)
        }
        return predicate()
    }

    @Test
    fun devnetStatusChainIdAndMainnetPin() {
        assumeDevnet()
        openClient().use { client ->
            val status = client.nodeStatus()
            assertTrue("devnet node must be synced", status.synced)
            assertTrue("devnet node must have blocks", status.height > 0)
            assertTrue("base fee must be a non-negative uint64", status.baseFee >= 0)

            // Devnet chain id = the node's network_id (configured genesis
            // prev-header hash) || its own genesis header hash (32 bytes).
            // The genesis hash differs from mainnet, so the pin refuses it.
            val chainId = client.chainId()
            assertTrue(
                "chain id must start with the node network id: " +
                    String(chainId, Charsets.US_ASCII).take(60),
                String(chainId, Charsets.US_ASCII).startsWith(status.networkId),
            )
            assertEquals(status.networkId.toByteArray(Charsets.UTF_8).size + 32, chainId.size)
            assertFalse(
                "devnet chain id must differ from the mainnet pin",
                chainId.contentEquals(TransactionCodec.mainnetChainId),
            )

            // The production mainnet pin must refuse the devnet chain.
            try {
                TransactionCodec.verifyChainId(chainId)
                fail("mainnet pin must refuse the devnet chain id")
            } catch (e: IllegalArgumentException) {
                assertTrue((e.message ?: "").contains("Nothing was signed"))
            }
            // An explicit expected chain id (devnet tests only) accepts it.
            assertTrue(TransactionCodec.verifyChainId(chainId, chainId).contentEquals(chainId))

            val validatorPk = validator().first
            val validatorAddress = QscAddress.fromPublicKey(validatorPk)
            val account = client.accountState(validatorAddress)
            assertTrue("devnet validator needs a spendable balance", account.balance > 0)
            assertTrue("devnet validator is staked", account.staked > 0)
            assertTrue("account nonce is a non-negative uint64", account.nonce >= 0)
        }
    }

    @Test
    fun devnetCreateRestoreSendAndHistory() {
        assumeDevnet()
        val phrase = Bip39.generateMnemonic()
        val first = Bip39Derivation.deriveKey(phrase, scheme, 0, "")
        // Restore with the same phrase reproduces the same key and address.
        val restored = Bip39Derivation.deriveKey(phrase, scheme, 0, "")
        assertArrayEquals(first.publicKey, restored.publicKey)
        assertArrayEquals(first.secretKey, restored.secretKey)
        // A different index or BIP39 passphrase is a different wallet.
        val otherIndex = Bip39Derivation.deriveKey(phrase, scheme, 1, "")
        assertFalse(
            QscAddress.toQString(QscAddress.fromPublicKey(otherIndex.publicKey)) ==
                QscAddress.toQString(QscAddress.fromPublicKey(first.publicKey)),
        )
        val otherPassphrase = Bip39Derivation.deriveKey(phrase, scheme, 0, "TREZOR")
        assertFalse(
            QscAddress.toQString(QscAddress.fromPublicKey(otherPassphrase.publicKey)) ==
                QscAddress.toQString(QscAddress.fromPublicKey(first.publicKey)),
        )

        val appAddress = QscAddress.fromPublicKey(first.publicKey)
        val appAddressText = QscAddress.toQString(appAddress)
        val (validatorPk, validatorSk) = validator()
        val validatorAddress = QscAddress.fromPublicKey(validatorPk)
        val validatorAddressText = QscAddress.toQString(validatorAddress)

        openClient().use { client ->
            val chainId = client.chainId()
            val feeCap = 10_000_000L // 0.01 QSC cap
            val fundAmount = 2_000_000_000L // 2 QSC

            assertTrue(
                "devnet height must be past the v2 (Keccak-512) activation height",
                client.nodeStatus().height >= TransactionCodec.KECCAK512_ACTIVATION_HEIGHT,
            )

            // 1. Fund the fresh app wallet from the devnet validator.
            val funding = prepareSignPush(
                client, chainId, scheme, validatorPk, validatorSk, appAddress, fundAmount, feeCap,
            )
            assertTrue(
                "funding tx must appear in the recipient history",
                waitFor { client.hasTransaction(appAddress, funding.hash) },
            )
            val afterFund = client.accountState(appAddress)
            assertEquals(fundAmount, afterFund.balance)
            assertEquals(0L, afterFund.nonce)

            val incomingHistory = client.historyResult(appAddress)
            assertTrue("history must be complete", incomingHistory.complete)
            val incoming = incomingHistory.items.firstOrNull { it.txHash.equals(funding.hash, true) }
            assertNotNull("incoming tx must be in history", incoming)
            assertTrue(incoming!!.incoming)
            assertEquals(fundAmount, incoming.amountShor)
            assertEquals(validatorAddressText, incoming.counterparty)
            assertTrue("confirmation count must be readable", incoming.confirmations >= 0)

            // 2. The app wallet sends part of it back to the validator.
            val sendAmount = 500_000_000L // 0.5 QSC
            val sent = prepareSignPush(
                client, chainId, scheme, first.publicKey, first.secretKey, validatorAddress, sendAmount, feeCap,
            )
            assertTrue(
                "sent tx must appear in the sender history",
                waitFor { client.hasTransaction(appAddress, sent.hash) },
            )
            val afterSend = client.accountState(appAddress)
            assertEquals(1L, afterSend.nonce)
            assertEquals(fundAmount - sendAmount - sent.feeShor, afterSend.balance)

            val outgoingHistory = client.historyResult(appAddress)
            assertTrue("history must be complete", outgoingHistory.complete)
            val outgoing = outgoingHistory.items.firstOrNull { it.txHash.equals(sent.hash, true) }
            assertNotNull("outgoing tx must be in history", outgoing)
            assertFalse(outgoing!!.incoming)
            assertEquals(sendAmount, outgoing.amountShor)
            assertEquals(validatorAddressText, outgoing.counterparty)
            assertTrue(
                "history must list both transfers",
                outgoingHistory.items.count {
                    it.txHash.equals(funding.hash, true) || it.txHash.equals(sent.hash, true)
                } == 2,
            )

            // 3. The devnet chain id is refused by the production pin even with a funded wallet.
            try {
                TransactionCodec.verifyChainId(chainId)
                fail("mainnet pin must refuse the devnet chain")
            } catch (e: IllegalArgumentException) {
                assertTrue((e.message ?: "").contains("Nothing was signed"))
            }
            assertEquals(appAddressText, QscAddress.toQString(appAddress))
        }
    }

    @Test
    fun devnetPreparedTransferTamperingIsRefusedBeforeSigning() {
        assumeDevnet()
        val key = Bip39Derivation.deriveKey(Bip39.generateMnemonic(), scheme, 0, "")
        val from = QscAddress.fromPublicKey(key.publicKey)
        val (validatorPk, _) = validator()
        val to = QscAddress.fromPublicKey(validatorPk)

        openClient().use { client ->
            val chainId = client.chainId()
            assertTrue(
                "devnet height must be past the v2 (Keccak-512) activation height",
                client.nodeStatus().height >= TransactionCodec.KECCAK512_ACTIVATION_HEIGHT,
            )
            val validatorSk = validator().second
            // Fund the fresh wallet so the node prepares a transfer for it.
            val feeCap = 10_000_000L
            val funded = prepareSignPush(
                client, chainId, scheme, validatorPk, validatorSk, from, 1_000_000_000L, feeCap,
            )
            assertTrue(waitFor { client.hasTransaction(from, funded.hash) })
            val before = client.accountState(from)
            assertEquals(1_000_000_000L, before.balance)
            assertEquals(0L, before.nonce)

            val nonce = before.nonce + 1
            val intent = TransactionCodec.Intent(
                fromAddress = from,
                publicKey = key.publicKey,
                scheme = scheme,
                toAddress = to,
                amountShor = 500_000_000L,
                feeCapShor = feeCap,
                expectedNonce = nonce,
            )
            val prepared = client.prepareTransfer(key.publicKey, to, 500_000_000L, 0L)
            val verified = TransactionCodec.verifyPrepared(prepared, intent, chainId = chainId)
            assertEquals(nonce, verified.nonce)
            assertEquals(TransactionCodec.VERSION_KECCAK512, verified.taggedTx.version)

            // Different amount.
            val tamperedAmount = prepared.toBuilder()
                .setTransfer(prepared.transfer.toBuilder().setAmounts(0, 999_000_000_000L))
                .build()
            assertRefused { TransactionCodec.verifyPrepared(tamperedAmount, intent, chainId = chainId) }

            // Different recipient.
            val attacker = ByteArray(QscAddress.ADDRESS_BYTES) { 7 }
            val tamperedTo = prepared.toBuilder()
                .setTransfer(prepared.transfer.toBuilder().setAddrsTo(0, ByteString.copyFrom(attacker)))
                .build()
            assertRefused { TransactionCodec.verifyPrepared(tamperedTo, intent, chainId = chainId) }

            // Fee above the confirmed cap.
            val highFee = client.prepareTransfer(key.publicKey, to, 500_000_000L, feeCap + 1)
            assertRefused { TransactionCodec.verifyPrepared(highFee, intent, chainId = chainId) }

            // Unknown future envelope version.
            val future = prepared.toBuilder().setVersion(TransactionCodec.VERSION_KECCAK512 + 1).build()
            assertRefused { TransactionCodec.verifyPrepared(future, intent, chainId = chainId) }

            // Wrong chain: the mainnet pin refuses the devnet node's chain id.
            assertRefused { TransactionCodec.verifyChainId(chainId) }

            // Nothing was signed or pushed for the app account: only the
            // funding transfer is on chain.
            val after = client.accountState(from)
            assertEquals(1_000_000_000L, after.balance)
            assertEquals(0L, after.nonce)
        }
    }

    private fun assertRefused(block: () -> Unit) {
        try {
            block()
            fail("tampered transaction must be refused")
        } catch (e: IllegalArgumentException) {
            assertTrue(
                "refusal must state nothing was signed: ${e.message}",
                (e.message ?: "").contains("Nothing was signed"),
            )
        }
    }

    @Test
    fun nodeOpensAppExportAndAppReadsNodeQscw4Export() {
        val src = nodeSrc
        assumeTrue("QSC_NODE_SRC is not set; skipping node AESHelper interop test", !src.isNullOrBlank())
        val nodeRepo = File(src!!)
        val passphrase = "wallet interop passphrase 123"
        val secretHex = Hex.encode(ByteArray(2560) { (it % 251).toByte() })

        // App export is QSCW2 at 200,000 iterations; the node must open it.
        val appExport = WalletCipher.encrypt(secretHex.toByteArray(Charsets.US_ASCII), passphrase.toCharArray())
        val script = """
import sys
from qsc.crypto.AESHelper import AESHelper
helper = AESHelper(sys.argv[1])
print("DEC=" + helper.decrypt(sys.argv[2]).decode().strip())
print("ENC=" + helper.encrypt(sys.argv[3].encode()))
""".trimIndent()
        val file = File.createTempFile("qsc-helper", ".py")
        try {
            file.writeText(script)
            val process = ProcessBuilder(python, file.absolutePath, passphrase, appExport, secretHex)
                .apply { environment()["PYTHONPATH"] = File(nodeRepo.path).absolutePath + "/src" }
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().readText()
            assertEquals("node AESHelper failed: $output", 0, process.waitFor())
            val decryptedByNode = output.lineSequence().first { it.startsWith("DEC=") }.removePrefix("DEC=")
            assertEquals("the node must open the app QSCW2 export", secretHex, decryptedByNode)

            val nodeExport = output.lineSequence().first { it.startsWith("ENC=") }.removePrefix("ENC=")
            val nodeMagic = String(
                Base64.getDecoder().decode(nodeExport).copyOfRange(0, 5),
                Charsets.US_ASCII,
            )
            assertEquals("the node writes QSCW4 by default", "QSCW4", nodeMagic)
            val decrypted = WalletCipher.decryptDetailed(nodeExport, passphrase.toCharArray())
            assertEquals("QSCW4", decrypted.format)
            assertEquals(secretHex, String(decrypted.plaintext, Charsets.US_ASCII))
        } finally {
            file.delete()
        }
    }
}
