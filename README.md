# QSC Wallet for Android

A native Android wallet for the QSC (Quantum Safe Coin) chain. It follows the
sibling projects `QSC_wallet`, `QSC_node` and `QSC_explorer`:

- addresses are `Keccak-512("QSC-ADDR-v1" || public key)[-64:]`
- keys and signatures are ML-DSA-44/65/87 and SLH-DSA-SHA2-256s
- the wallet file is the node's `wallet.json` format, encrypted with the same
  QSCW2 (AES-256-GCM + PBKDF2) payload format
- transactions are prepared by the node's public gRPC API, signed on the
  device, and pushed back to the node

## Features

- Create a wallet with ML-DSA-44 (default), ML-DSA-65, ML-DSA-87 or
  SLH-DSA-SHA2-256s.
- Import an existing `wallet.json` (node CLI or web wallet), including encrypted
  files, or drop the file on the phone and open it from the app.
- Show balance, stake, pending rewards, block height and recent activity.
- Send QSC with an optional fee. The app uses the node's minimum fee when the
  fee field is empty and signs locally.
- Receive with a QR code, copy or share.
- Export an encrypted node-compatible backup before you need it.
- Keys are encrypted at rest with a non-exportable Android Keystore key.
- Screenshots are blocked; the wallet is excluded from cloud backup and device
  transfer.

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

The app talks to a node over the plaintext gRPC API on port 19009. The default
endpoint is `170.106.143.251:19009` (the Tencent node); change it in
**Settings → Network**. Use your own node for best privacy.

The node must accept connections on that address. A node that binds
`public_api_host: 127.0.0.1` is reachable only on the machine it runs on.

## Layout

```
app/src/main/proto/qscwallet.proto        subset of the node public API
app/src/main/java/org/qsc/wallet/
  core/QscAddress.kt                     address derivation and QIP-55
  core/WalletCrypto.kt                   Bouncy Castle key generation / signing
  core/TransactionCodec.kt               node-identical signing and tx hashes
  core/WalletCipher.kt                   QSCW2 and legacy wallet payload encryption
  core/WalletJson.kt                     wallet.json import / export
  core/KeystoreVault.kt                  at-rest encryption with Android Keystore
  data/NodeClient.kt                     gRPC calls
  data/WalletRepository.kt               storage, refresh and send flow
  ui/                                    Compose screens, theme and view model
```

## Compatibility notes

- The node pins `pqcrypto==0.3.4` (liboqs). Bouncy Castle 1.86 produces
  ML-DSA signatures that this version accepts. Signatures from newer liboqs
  builds (for example pqcrypto 1.0.0) use a different ML-DSA message encoding;
  the node's version is the one that matters here.
- The node requires a signature-scheme tag on every transaction. The app sets
  the tag and signs it; the older web wallet does not set it.
- The chain id is `genesis_prev_headerhash || genesis_header_hash`, read from
  block 0 on the node at send time. It is not hard-coded.
- Only single-address `wallet.json` files are created. Import can read several
  addresses; the first one is used by the UI.
- Mnemonic recovery is not available for these stateless keys. Back up the
  encrypted `wallet.json`.

## Verification done during development

The crypto and transaction hashing were checked on a JVM against the node's own
Python code:

- Bouncy Castle key pairs and signatures for all four schemes verify with the
  node's `pqcrypto==0.3.4` and `qsc.crypto.address`.
- The signing hash and transaction hash for a prepared transfer match the
  node's `Transaction` class byte for byte, and the node's verifier accepts the
  signed transaction.

Unit tests (`app/src/test/java/org/qsc/wallet/core/WalletCoreTest.kt`) check the
address vector, parsing a real `TransferCoinsResp` fixture from the node proto,
the signing hash, ML-DSA signing and the QSCW2 wallet encryption. Run them with:

```sh
./gradlew testDebugUnitTest
```

`./gradlew assembleDebug` builds a signed debug APK at
`app/build/outputs/apk/debug/app-debug.apk`. The app was not installed or run,
because no Android device or emulator was attached to the development machine.
