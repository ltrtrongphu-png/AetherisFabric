# Changelog

## 4.0.0 — Fabric client reconstruction

- Replaced the incorrectly named Paper/Bukkit project with a real Fabric client mod.
- Added Gradle + Fabric Loom, Fabric metadata and Java 21 toolchain.
- Implemented the LegendaryPaper protocol v4 client: Ed25519 trust anchors, X25519, HKDF-SHA256, AES-256-GCM, zlib and bounded chunks.
- Added Fabric Loader mod inventory and SHA-256 origin hashing.
- Added protocol tests and CI endpoint builds for Minecraft 1.21.4 and 1.21.11.
- Server-side allowlists, Verification Gate and AntiESP remain exclusively in LegendaryPaper.
