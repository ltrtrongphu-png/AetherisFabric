# LegendaryFabric

The actual Fabric client mod paired with [LegendaryPaper](https://github.com/ltrtrongphu-png/LegendaryPaper). This repository is not a Bukkit/Paper plugin; server-side policy stays in LegendaryPaper.

## Supported range

Minecraft Java 1.21.4–1.21.11, Java 21+, Fabric Loader and Fabric API. CI compiles the same source against 1.21.4 and 1.21.11 endpoint toolchains. The 1.21.4 artifact is the compatibility build for the 1.21.4–1.21.10 line; use the 1.21.11 artifact for 1.21.11. Intermediate releases are included in metadata but must pass the runtime matrix before a production release is labelled fully verified.

## Client features

- Registers `legendary:challenge` (S2C) and `legendary:report` (C2S).
- Verifies the 159-byte Ed25519-signed protocol v4 challenge against pinned server trust anchors.
- Rejects invalid signatures, unknown/revoked keys, expired challenges, malformed lengths and protocol mismatch.
- Generates per-round X25519 ephemeral keys/nonces; derives AES-256 session keys with HKDF-SHA256.
- Scans Fabric Loader mod metadata; SHA-256 hashes regular-file mod origins.
- Serializes the report in Java modified-UTF format, zlib compresses it and sends AES-256-GCM chunks.
- Keeps crypto, hashing and compression off the render thread.

## Pair with LegendaryPaper

1. Install LegendaryPaper and start the server.
2. Run `/legendary exportkey` or `legendary exportkey` in console.
3. Copy the public `keyId:base64` line (never copy/share the private key).
4. Paste it into `config/legendary-trustanchor.txt` in the Minecraft instance.
5. Restart the client and join the server.

A missing trust-anchor file is created with comments on first launch. Add `revoked:keyId` to revoke a compromised key.

## Build

Requires JDK 21 and Gradle 9.2.1.

```sh
gradle clean test build
gradle -Pminecraft_version=1.21.4 -Pfabric_api_version=0.119.4+1.21.4 -Ploader_version=0.16.9 clean test build
gradle -Pminecraft_version=1.21.11 -Pfabric_api_version=0.141.1+1.21.11 -Ploader_version=0.18.1 clean test build
```

GitHub Actions builds both endpoints and runs protocol tests. The tests use the shared LegendaryPaper golden vector copied into `src/test/resources/protocol-vectors-v4.json`.

## v4 wire contract

- Challenge: 159 bytes; first 95 bytes signed with context `LegendaryMod-v4-Challenge\\0`.
- Response header: 98 bytes; protocol, keyId, challengeId, client X25519 key, client nonce, chunk index/total and 12-byte IV.
- AAD: `version || keyId || challengeId || index || total` (22 bytes).
- Session key: X25519 + HKDF-SHA256; salt `serverNonce || clientNonce`; info `LegendaryMod-v4-Session\\0 || challengeId || keyId`.
- AES-256-GCM; zlib; at most 16 chunks and 24,576 bytes per packet. Decompressed reports are capped at 2 MiB and 20:1 compression ratio, matching LegendaryPaper.

The authoritative vectors are in LegendaryPaper `src/test/resources/protocol-vectors-v4.json`; the same file is mirrored in this repository. Fabric's golden-vector test verifies the signed challenge, exact report bytes, zlib stream and every encrypted response chunk against the Paper vector. Any wire change must be made and tested in both repositories.

## Security note

A client report is not cryptographic proof that the client is honest. A modified client can forge or omit its own report. LegendaryPaper must enforce gameplay rules server-side and treat the inventory as a signal, not attestation. The trust anchor authenticates the server challenge, not the client.

## License

MIT.
