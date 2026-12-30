# Changelog — AetherisFabric

## Unreleased — chuyển đổi Fabric server-side

- Replaced the Paper/Bukkit Maven clone with a native Fabric Loom Gradle project for Minecraft 26.3 / Java 25.
- Added server-only metadata, Gradle 9.6.0 bootstrap and Fabric dedicated-server run configuration.
- Ported the JDK-only v4 codec, report assembler, Ed25519 key store, verification registry and original protocol vector tests.
- Fabric v4 payload channels remain `legendary:challenge` and `legendary:report`; custom-payload body is the raw legacy v4 byte sequence.
- Added properties config, atomic allowlist persistence, UUID staff/bypass management, dynamic bypass reconciliation, admin commands and initial/heartbeat verification lifecycle.
- Verification Gate uses Fabric block/entity/item callbacks and narrow Mixin hooks for inventory open/click/drag/button, creative inventory slot, drop/drop-all and offhand swap. It does not globally block chat or commands.
- `/aetheris` is primary, with `/legendary`, `/lg`, `/laddon`, and `/modguard` aliases.
- OP command permission does not imply Gate bypass; bypass is explicit UUID configuration. Staff messages are sent to configured staff UUIDs.
- World-item pickup is not blocked by this phase. Bucket/mount paths need in-game validation with other mods.
- AntiESP and ContainerGuard remain deferred; see README for API gaps and risks.
- JUnit Platform launcher is explicitly included for Gradle 9.6 test execution.
- Dedicated-server smoke result for the latest commit is pending. No production-server test is claimed.
