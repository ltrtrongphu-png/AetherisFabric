# Changelog — AetherisFabric

## Unreleased — chuyển đổi Fabric server-side
- Replaced the Paper/Bukkit Maven clone with a native Fabric Loom Gradle project for Minecraft 26.3 / Java 25.
- Added server-only fabric.mod.json, Loom server run configuration and Gradle 9.6.0 bootstrap scripts.
- Ported JDK-only v4 handshake codec, report assembler, Ed25519 key store and verification registry.
- Copied protocol regression tests into com.aetheris.core; the existing protocol-vectors-v4.json resource remains unchanged.
- Added Fabric custom payload envelopes on original legendary:challenge and legendary:report identifiers; payload body is the raw v4 byte stream.
- Added Fabric config, allowlist, OP/configured-UUID staff notifications, handshake lifecycle, admin commands and Verification Gate callbacks.
- Added narrow Mixin for server inventory click/drag/button and creative-slot packet handlers because Fabric API has no cancellable server-side inventory click/drag event equivalent.
- /aetheris is primary command; /legendary remains an alias. v4 identifiers are intentionally unchanged.
- AntiESP and ContainerGuard remain deferred; see README risk notes.
- Build and dedicated server startup are pending the first successful CI run.
