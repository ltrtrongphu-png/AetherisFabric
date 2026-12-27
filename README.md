# LegendaryFabric

The Fabric client companion for [LegendaryPaper](https://github.com/ltrtrongphu-png/LegendaryPaper). This repository contains a client mod, not a Bukkit/Paper server plugin. Server-side policy and enforcement remain in LegendaryPaper.

## One-JAR support

The distribution is **one file: `LegendaryFabric-4.0.0.jar`** for Minecraft Java **1.21.4 through 1.21.11**. Do not choose a separate JAR for 1.21.11.

The shared JAR is built against the 1.21.4 toolchain and remapped to Fabric Intermediary. Minecraft releases through 1.21.11 still use the obfuscated/Intermediary runtime. The identifier bridge resolves the Intermediary class and method names at runtime instead of relying on unmapped `Class.forName` strings.

CI compiles and runs the protocol test suite against **all eight patch releases** (1.21.4, 1.21.5, 1.21.6, 1.21.7, 1.21.8, 1.21.9, 1.21.10 and 1.21.11), then packages and uploads **only one** distributable JAR. These are compile/unit-test compatibility checks; the intermediate versions are not each launched as full Minecraft clients. A live client-to-LegendaryPaper runtime test is still required before calling every release fully runtime-verified.

Requirements: Java 21+, Fabric Loader and the Fabric API build matching the installed Minecraft version.

## Client features

- Registers `legendary:challenge` (S2C) and `legendary:report` (C2S).
- Verifies the 159-byte Ed25519-signed protocol v4 challenge against pinned server trust anchors.
- Rejects invalid signatures, unknown/revoked keys, expired challenges, malformed lengths and protocol mismatch.
- Generates per-round X25519 ephemeral keys/nonces; derives AES-256 session keys with HKDF-SHA256.
- Scans Fabric Loader mod metadata and SHA-256 hashes regular-file mod origins on each handshake/heartbeat.
- Serializes reports in Java modified-UTF format, zlib compresses them, and sends AES-256-GCM chunks.
- Bounds packet sizes, prevents challenge queue buildup, and binds each report to the server connection that issued its challenge.
- Verifies the server signature and scan flags before reading or hashing local mod files.
- Keeps cryptography, hashing and compression off the render thread.

## Pair with LegendaryPaper

1. Install LegendaryPaper and start the server.
2. Run `/legendary exportkey` or `legendary exportkey` in console.
3. Copy the public `keyId:base64` line. Never copy or share the private key.
4. Paste it into `config/legendary-trustanchor.txt` in the Minecraft instance.
5. Restart the client and join the server.

A missing trust-anchor file is created with comments on first launch. Add `revoked:keyId` to revoke a compromised key.

## Build

Requires JDK 21 and Gradle 9.2.1.

Build the shared release JAR:

```sh
gradle --no-daemon -Pminecraft_version=1.21.4 -Pfabric_api_version=0.119.4+1.21.4 -Ploader_version=0.16.9 clean test build
```

Run the endpoint checks locally:

```sh
gradle --no-daemon -Pminecraft_version=1.21.4 -Pfabric_api_version=0.119.4+1.21.4 -Ploader_version=0.16.9 clean test
gradle --no-daemon -Pminecraft_version=1.21.11 -Pfabric_api_version=0.141.7+1.21.11 -Ploader_version=0.18.1 clean test
```

GitHub Actions compiles/tests all eight supported patch releases before packaging. The packaging job builds the shared Intermediary JAR once and uploads one artifact containing only `LegendaryFabric-4.0.0.jar`.

## v4 wire contract

- Challenge: 159 bytes; first 95 bytes signed with context `LegendaryMod-v4-Challenge\\0`.
- Response header: 98 bytes; protocol, keyId, challengeId, client X25519 key, client nonce, chunk index/total and 12-byte IV.
- AAD: `version || keyId || challengeId || index || total` (22 bytes).
- Session key: X25519 + HKDF-SHA256; salt `serverNonce || clientNonce`; info `LegendaryMod-v4-Session\\0 || challengeId || keyId`.
- AES-256-GCM; zlib; at most 16 chunks and 24,576 bytes per packet.
- Decompressed reports are capped at 2 MiB and a 20:1 compression ratio, matching LegendaryPaper.

The authoritative vectors are in LegendaryPaper `src/test/resources/protocol-vectors-v4.json`; the same file is mirrored here byte-for-byte. The packaging CI job fetches the Paper main-branch vector and fails if the Fabric copy drifts. Fabric's golden-vector test verifies the signed challenge, exact report bytes, zlib semantics and every encrypted response chunk against the Paper vector.

## Security note

A client report is not cryptographic proof that the client is honest. A modified client can forge or omit its own report. LegendaryPaper must enforce gameplay rules server-side and treat the inventory as a signal, not attestation. The trust anchor authenticates the server challenge, not the client.

## License

MIT.
