# QSC Wallet for Android

A native Android wallet for the QSC (Quantum Safe Coin) chain. It follows the
sibling projects `QSC_wallet`, `QSC_node` and `QSC_explorer`:

- addresses are `Keccak-512("QSC-ADDR-v1" || public key)[-64:]`
- keys and signatures are ML-DSA-44/65/87 and SLH-DSA-SHA2-256s
- the wallet file is the node's `wallet.json` format. Exports use QSCW2
  (AES-256-GCM + PBKDF2, 200,000 iterations — the only QSCW2 count the node
  and the web wallet read); imports also read the node's current QSCW4
  (scrypt) files
- transactions are signed on the device and pushed back to the node; the
  prepared transaction must be verified locally against the recipient,
  amount and fee cap the user confirmed before signing (never blind-sign
  node-prepared bytes)

## Features

- Create a wallet with ML-DSA-44 (default), ML-DSA-65, ML-DSA-87 or
  SLH-DSA-SHA2-256s. Creation shows a 24-word BIP39 recovery phrase and
  requires a word check before the wallet is saved.
- Restore from a 24-word BIP39 recovery phrase (scheme, key index and
  optional BIP39 passphrase selectable on restore; creation is index 0 with
  no BIP39 passphrase), and reveal the phrase later from Settings after
  device-credential authentication.
- Import an existing `wallet.json` (node CLI or web wallet) with the in-app
  file picker, including encrypted QSCW2 and QSCW4 (scrypt) files. There is
  no "open with" intent: the file must be chosen from inside the app.
  Plaintext, legacy-encrypted and unsupported-format (QSCW3) files produce an
  explicit warning before import and are refused unless the user confirms.
- Show balance, stake, pending rewards, block height and recent activity. A
  failed balance load is shown as unknown, never as 0.
- Send QSC with an optional fee and a maximum fee cap confirmed in the
  review dialog, which shows the full recipient address. The app uses the
  node's minimum fee when the fee field is empty (up to the cap) and signs
  locally. A send whose outcome is unknown blocks resending until the user
  checks history.
- Receive with a QR code, copy or share.
- Export an encrypted node-compatible backup (passphrase at least 12
  characters) before you need it.
- App lock: opening the wallet and sending, exporting, revealing the phrase,
  erasing, or changing the node endpoint require device-credential
  authentication (biometric/PIN/pattern/password via the system keyguard).
  The wallet auto-locks after time in the background. If the device has no
  secure lock screen, phrase reveal and export are disabled and other
  actions warn explicitly; set a device lock.
- Keys are encrypted at rest with a non-exportable Android Keystore key.
- `FLAG_SECURE` is set on the activity window; whether Compose dialog
  windows (phrase, restore, export) inherit it still needs on-device
  verification, so do not rely on screenshot blocking for dialogs yet. The
  wallet is excluded from cloud backup and device transfer
  (`allowBackup=false`, `data_extraction_rules.xml`).

## Build

Requirements: JDK 17 or 21, Android SDK 35, Gradle 8.9+ (Android Studio Ladybug
or newer works too).

```sh
./gradlew assembleDebug
```

or open the folder in Android Studio and run the `app` configuration.

### Release build

The release build is signed with `qsc-release.jks` (alias `qsc`). The signing
data is read from `keystore.properties` in the project root:

```
storeFile=qsc-release.jks
storePassword=...
keyAlias=qsc
keyPassword=...
```

Both files are gitignored. **Keep `qsc-release.jks` and its password safe and
backed up.** An APK update must use the same key, or Android rejects the
install. Losing the key means you cannot update the app on Play or on a phone.

To make the release files:

```sh
./gradlew assembleRelease bundleRelease
```

- `app/build/outputs/apk/release/app-release.apk` — signed APK for direct install
- `app/build/outputs/bundle/release/app-release.aab` — App Bundle for Google Play

The release build is minified and resource-shrunk with R8, not debuggable, and
uses the same version code and name in `app/build.gradle.kts`.

The node connection uses TLS by default: the built-in default is
`grpcs://shorqs.com:443`, where the node presents a valid TLS certificate for
that hostname. You can configure another `grpcs://hostname:port` endpoint in
**Settings → Network**. A plaintext endpoint (`grpc://host:port` or a bare
`host:port`) is not encrypted: over plaintext gRPC anyone on the network path can impersonate
the node, see your address and transactions, and feed the app false data.
The app therefore refuses to connect to an unacknowledged plaintext
endpoint. It asks for a one-time confirmation before the first plaintext
connection and before saving a new plaintext endpoint; after that the
confirmed endpoint is used without repeated warnings. A TLS certificate is
normally issued for a DNS hostname, not a bare IP, so the node needs a
hostname. Use your own node for best privacy. The manifest and
`network_security_config.xml` also disable cleartext for the platform HTTP
stack; the gRPC client is separate, so only the app's own endpoint warning
stops a plaintext gRPC connection.

The node must accept connections on that address. A node that binds
`public_api_host: 127.0.0.1` is reachable only on the machine it runs on.

## Layout

```
app/src/main/proto/qscwallet.proto        subset of the node public API
app/src/main/java/org/qsc/wallet/
  core/QscAddress.kt                     address derivation and QIP-55
  core/Bip39.kt, Bip39Derivation.kt      24-word phrase + QSC key derivation
  core/WalletCrypto.kt                   Bouncy Castle key generation / signing
  core/TransactionCodec.kt               node-identical signing and tx hashes
  core/WalletCipher.kt                   QSCW2/QSCW4 and legacy wallet payload encryption
  core/WalletJson.kt                     wallet.json import / export
  core/KeystoreVault.kt                  at-rest encryption with Android Keystore
  data/NodeClient.kt                     gRPC calls
  data/WalletRepository.kt               storage, refresh and send flow
  ui/                                    Compose screens, theme, view model,
                                         app lock (DeviceAuth.kt)
```

## Compatibility notes

- The node pins `pqcrypto==0.3.4` (liboqs). Bouncy Castle 1.86 produces
  ML-DSA signatures that this version accepts. Signatures from newer liboqs
  builds (for example pqcrypto 1.0.0) use a different ML-DSA message encoding;
  the node's version is the one that matters here.
- The node requires a signature-scheme tag on every transaction. The app sets
  the tag and signs it; the older web wallet does not set it.
- The mainnet chain id is pinned in the client (genesis
  `genesis_prev_headerhash || genesis_header_hash`); a node reporting a
  different chain id must be refused, never signed for. Do not read the
  chain id from the connected node at send time and trust it: that allows
  cross-chain/fork replay. A devnet override, if any, must be explicit
  local configuration, never a node claim.
- Only single-address `wallet.json` files are created. Import can read several
  addresses; the first one is used by the UI.
- Mnemonic recovery IS available: wallets are created from a 24-word BIP39
  phrase, can be restored from it, and the phrase can be revealed in
  Settings after authentication. Write the phrase down offline; also keep
  an encrypted `wallet.json` backup. If a BIP39 passphrase was used on
  restore, the phrase alone does not restore that wallet — keep the
  passphrase too. Derivation is compatible with the web wallet and node for
  all four schemes at the formula level (see the unit-test vectors), subject
  to on-device verification of Bouncy Castle seeded key generation.

## Verification done during development

The crypto and transaction hashing were checked on a JVM against the node's own
Python code:

- Bouncy Castle key pairs and signatures for all four schemes verify with the
  node's `pqcrypto==0.3.4` and `qsc.crypto.address`.
- The signing hash and transaction hash for a prepared transfer match the
  node's `Transaction` class byte for byte, and the node's verifier accepts the
  signed transaction.

Unit tests under `app/src/test/java/org/qsc/wallet/` cover the BIP39
derivation vectors (all four schemes, index 0/1, with/without passphrase),
prepared-transaction substitution refusal, and QSCW2 (200k/600k) and QSCW4
(scrypt) interop plus QSCW3-unsupported handling, in addition to the earlier
address-vector, proto-fixture, signing-hash and ML-DSA tests. Run them with:

```sh
./gradlew testDebugUnitTest
```

`DevnetIntegrationTest` runs against a real local devnet node
(`Tutorial/devnet.py` in the node repository) and is skipped unless the
environment points at it:

```sh
QSC_DEVNET_RPC=127.0.0.1:21409 \
QSC_DEVNET_VALIDATOR_KEY=/tmp/qsc-wallet-devnet/pos-validator.json \
QSC_NODE_SRC=/path/to/QSC_node \
QSC_PYTHON=/path/to/venv/bin/python \
./gradlew testDebugUnitTest --tests 'org.qsc.wallet.DevnetIntegrationTest'
```

It checks node status, the devnet chain id against the mainnet pin,
prepare/verify/sign/push of real transfers (validator → fresh BIP39 wallet,
then wallet → validator), balance and nonce changes, incoming/outgoing
history, tampered-transaction refusal, and wallet-format interop with the
node's `AESHelper` in both directions.

`./gradlew assembleDebug` builds a signed debug APK at
`app/build/outputs/apk/debug/app-debug.apk`. The app was not installed or run
on a device or emulator during development, and the security fixes described
above have likewise not been verified on a real device. Before trusting it
with real funds: run it on hardware and verify the keyguard/app-lock flow,
auto-lock, `FLAG_SECURE` on dialog windows, TLS endpoint connection, and
BIP39 restore against the web/node vectors.
