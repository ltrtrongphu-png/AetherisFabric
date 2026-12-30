# Changelog — AetherisFabric

## Unreleased — Minecraft 1.21.4–1.21.11
- Re-targeted the Fabric server mod from Minecraft 26.3 to the requested obfuscated Minecraft range 1.21.4–1.21.11.
- Switched to Fabric Loom remap with Mojang mappings and Java 21 bytecode.
- Kept one production-remapped JAR and configured metadata dependency predicates for the full supported range.
- Aligned server dependencies to Fabric Loader 0.18.1+, Fabric API 0.141.7+1.21.11 at build time; 1.21.4 runtime smoke uses Fabric API 0.119.4+1.21.4.
- Updated CI to build once and install the same remapped JAR into dedicated servers on both Minecraft 1.21.4 and 1.21.11.
- Preserved v4 packet IDs, payload bytes, trust-anchor format, key IDs and shared protocol test vectors.
- AntiESP, ContainerGuard and ground-item pickup blocking remain explicitly out of scope.
