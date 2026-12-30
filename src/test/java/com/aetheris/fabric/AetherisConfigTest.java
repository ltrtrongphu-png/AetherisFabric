package com.aetheris.fabric;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AetherisConfigTest {
    @TempDir
    Path directory;

    @Test
    void loadsSafeDefaultsAndPreservesCustomizedSettings() throws IOException {
        Files.createDirectories(directory);
        Files.writeString(directory.resolve("config.properties"),
                "handshake.timeout-seconds=27\nverification-gate.enabled=false\n");
        AetherisConfig config = AetherisConfig.load(directory);

        assertEquals(27, config.timeoutSeconds());
        assertFalse(config.gateEnabled());
        assertEquals(10, config.heartbeatMinutes());
        assertEquals(3, config.messageCooldownSeconds());
    }

    @Test
    void staffAndBypassUuidChangesPersistAcrossReload() throws IOException {
        AetherisConfig config = AetherisConfig.load(directory);
        UUID staff = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID bypass = UUID.fromString("00000000-0000-0000-0000-000000000002");

        config.setStaff(staff, true);
        config.setBypass(bypass, true);

        AetherisConfig reloaded = AetherisConfig.load(directory);
        assertTrue(reloaded.isStaff(staff));
        assertTrue(reloaded.isBypassed(bypass));
    }
}
