# LegendaryMod / LegendaryPaper — protocol contract v4

This document describes the shared wire contract. The authoritative server implementation is
`HandshakeCodec` in LegendaryPaper; the client implementation is `ProtocolV4` in this repository.
Do not change one side without updating the other side and the shared test vector.

## Channels

- Server to client: `legendary:challenge`
- Client to server: `legendary:report`

Each report chunk is sent as one Minecraft play custom payload.

## Server challenge (exactly 159 bytes)

All integer fields are big-endian.

| Offset | Length | Field |
|---:|---:|---|
| 0 | 1 | protocol version (`4`) |
| 1 | 1 | key ID |
| 2 | 1 | maximum chunks (`1..16`) |
| 3 | 16 | challenge ID |
| 19 | 32 | server nonce |
| 51 | 32 | ephemeral X25519 public key, raw little-endian u-coordinate |
| 83 | 4 | scan flags (`0x01` requests the mod inventory) |
| 87 | 8 | server timestamp, Unix milliseconds |
| 95 | 64 | Ed25519 signature |

Signature input is `LegendaryMod-v4-Challenge\0` followed by bytes `0..94`.
The client must check the signature against the public key selected by `keyId` and reject expired
challenges (30-second maximum age).

## Client report chunk

The fixed header is 98 bytes:

| Offset | Length | Field |
|---:|---:|---|
| 0 | 1 | protocol version (`4`) |
| 1 | 1 | key ID |
| 2 | 16 | challenge ID |
| 18 | 32 | client ephemeral X25519 public key |
| 50 | 32 | client nonce |
| 82 | 2 | chunk index (zero based) |
| 84 | 2 | total chunks |
| 86 | 12 | AES-GCM IV |
| 98 | variable | AES-GCM ciphertext and 16-byte tag |

The session key is HKDF-SHA256 over the X25519 shared secret:
- salt = `serverNonce || clientNonce`
- info = `LegendaryMod-v4-Session\0 || challengeId || keyId`
- output = 32 bytes

AES-256-GCM additional authenticated data is
`version || keyId || challengeId || chunkIndex || totalChunks` (22 bytes).

Limits enforced by both sides: 16 chunks, 24,576 bytes per packet, 393,216 bytes total packet
data, 2 MiB maximum after decompression, 20:1 maximum decompression ratio, 4,096 report
entries, and no trailing data after the zlib stream or report.

## Report plaintext

A Java `DataOutputStream` layout:
1. `writeUTF(modVersion)`
2. unsigned-short entry count
3. for every entry, sorted by lower-case mod ID:
   - `writeUTF(modId)`
   - `writeUTF(version)`
   - one-byte hash length (`0` or `32`)
   - SHA-256 bytes when present

The report contains mod identifiers, versions and (when a unique regular JAR file is available)
SHA-256 hashes. It does not upload JAR contents.

## Trust anchors

The server's Ed25519 public key is exported by `/legendary exportkey` as `keyId:base64`.
The private server key must never be distributed to the client.

## Security boundary

The server signature authenticates the server challenge, not the client. The report format is not
proof that a modified client is honest; a custom client can construct protocol-compatible data.
Verification Gate and AntiESP enforcement remain server responsibilities.
