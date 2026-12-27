# LegendaryFabric — LegendaryMod client v4.0.0

**LegendaryFabric is the Fabric client companion for [LegendaryPaper](https://github.com/ltrtrongphu-png/LegendaryPaper).**
The two repositories are intended to ship together:

- **LegendaryFabric:** client-side Fabric mod. It receives a signed server challenge, validates the
  server trust anchor, scans Fabric Loader mod metadata, and sends an encrypted protocol v4 report.
- **LegendaryPaper:** server-side Paper plugin. It verifies the report, applies the mod allowlist and
  Verification Gate, and enforces the server-side AntiESP layers.

This repository is a Fabric mod, not a Bukkit/Paper plugin. Do not place this JAR in the server
`plugins/` folder.

## Compatibility

| Component | Supported target |
|---|---|
| Minecraft client | **1.21.4** |
| Fabric Loader | 0.16.9 or newer |
| Fabric API | 0.119.4+1.21.4 |
| Java | 21 |
| LegendaryPaper | 4.0.0, protocol v4 |

LegendaryPaper currently supports a broader Paper server matrix. That does **not** mean a Fabric
client built for Minecraft 1.21.4 supports every newer Minecraft client version. Fabric client
compatibility is version-specific and must be built and tested separately.

## Install

1. Install Fabric Loader for Minecraft 1.21.4 and Fabric API 0.119.4+1.21.4.
2. Put `LegendaryMod-4.0.0.jar` in the Minecraft instance `mods/` folder.
3. Start the game once so the trust-anchor file is created.
4. On the Paper server, run `/legendary exportkey` from console.
5. Copy the complete public line (`keyId:base64`) into:
   ` .minecraft/config/legendarymod/trust-anchors.txt `
   (for a launcher instance, use that instance's own `config/` directory).
6. Restart the Minecraft client and connect to the matching LegendaryPaper v4 server.

The trust anchor is a **public key**. Never copy a server `*_private.key` file to a client.
A missing or invalid trust anchor causes the client to reject the challenge and send no report.

## Build and test

Requirements: JDK 21 and Gradle 8.12.

    gradle --no-daemon clean test build

The resulting mod JAR is:

    build/libs/LegendaryMod-4.0.0.jar

GitHub Actions runs the same Gradle build and protocol tests on pushes and pull requests.

## Protocol v4

The mod and plugin use the same protocol contract and test vector:
- Server challenge: 159 bytes, signed with Ed25519.
- Ephemeral X25519 key agreement and HKDF-SHA256 derive the session key.
- AES-256-GCM encrypts the report, split into chunks for the Paper plugin messaging channels
  `legendary:challenge` and `legendary:report`.
- Both sides use the shared protocol vector at `src/test/resources/protocol-vectors-v4.json`.

See [PROTOCOL-CONTRACT-v4.md](PROTOCOL-CONTRACT-v4.md).

## What is reported

The client reports mod IDs and versions returned by Fabric Loader. It includes a SHA-256 digest
when the mod has one unambiguous regular JAR origin. Development folders, nested origins and
ambiguous multi-path origins are reported without a hash. The report does not contain JAR file
contents.

The scan and cryptographic work run on a background worker so the render/network callback is not
blocked by hashing mod files.

## Important security limitations

- The signed challenge proves the server owns the matching private key; it does not prove the
  client is unmodified or honest.
- A custom client can construct a syntactically valid report. Server-side allowlisting is a signal,
  not cryptographic client attestation.
- LegendaryPaper's Verification Gate and AntiESP checks are enforced on the server. Installing this
  client mod does not itself hide entities, filter chunk data, or replace server-side Anti-Xray.
- The server receives installed mod IDs, versions and available JAR hashes. Do not connect to a
  server unless you accept sending this inventory.

## Development notes

The wire protocol is shared behavior. Any protocol edit must update:
1. `ProtocolV4.java` in this repository.
2. `HandshakeCodec.java` in LegendaryPaper.
3. Both protocol test suites and the shared vector.
4. `PROTOCOL-CONTRACT-v4.md` and both changelogs.
