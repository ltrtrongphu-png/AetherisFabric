# Changelog — LegendaryFabric

## 4.0.0 — Fabric client companion / protocol v4

- Rebuilt this repository as a real client-side Fabric mod instead of a duplicate Paper plugin.
- Added Fabric Loom build targeting Minecraft 1.21.4, Fabric Loader 0.16.9+, Fabric API 0.119.4+1.21.4 and Java 21.
- Implemented protocol v4 challenge parsing and Ed25519 server-signature verification.
- Added X25519 ephemeral key agreement, HKDF-SHA256 and AES-256-GCM chunked reports compatible with LegendaryPaper 4.0.0.
- Added runtime trust-anchor configuration at `.minecraft/config/legendarymod/trust-anchors.txt`.
- Added Fabric Loader mod inventory scanning and SHA-256 hashing for unambiguous regular JAR origins.
- Added shared protocol-vector tests and GitHub Actions build/test workflow.
- Removed the copied Paper plugin entrypoint, Paper configuration and Bukkit/Paper dependency from this repository.

### Compatibility note

This client release targets Minecraft 1.21.4. It is not automatically compatible with every
Minecraft version supported by the Paper server plugin.
