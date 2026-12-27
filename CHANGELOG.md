# Changelog

## 4.0.0 — Fabric client reconstruction

- Replaced the incorrectly named Paper/Bukkit project with a real Fabric client mod.
- Added Gradle + Fabric Loom, Fabric metadata and Java 21 toolchain.
- Implemented the LegendaryPaper protocol v4 client: Ed25519 trust anchors, X25519, HKDF-SHA256, AES-256-GCM, zlib and bounded chunks.
- Added Fabric Loader mod inventory and SHA-256 origin hashing.
- Refreshes the mod inventory for each handshake/heartbeat instead of reusing a stale first-scan cache.
- Bounds challenge/report payload sizes, coalesces pending challenges and prevents a report from being sent after switching servers.
- Verifies the server signature and scan flags before scanning local mod files.
- Reads the reported client version from Fabric metadata so Gradle version bumps cannot leave stale inventory reports.
- Adds protocol rejection tests and CI compile/unit-test coverage for every Minecraft version from 1.21.4 through 1.21.11.
- Packages one shared Intermediary JAR after all eight compatibility jobs pass.
- Server-side allowlists, Verification Gate and AntiESP remain exclusively in LegendaryPaper.
