package com.aetheris.fabric;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AllowlistStoreTest {
    private static final String HASH = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    @TempDir
    Path directory;

    @Test
    void createsBaseAllowlistAndPersistsExplicitHash() throws IOException {
        AllowlistStore store = new AllowlistStore(directory);
        assertTrue(store.snapshot().get("fabricloader").contains("*"));
        assertTrue(store.allow("sodium", HASH));

        AllowlistStore reloaded = new AllowlistStore(directory);
        assertEquals(Set.of(HASH), reloaded.snapshot().get("sodium"));
    }

    @Test
    void rejectsMalformedHashesAndModIds() throws IOException {
        AllowlistStore store = new AllowlistStore(directory);
        assertThrows(IllegalArgumentException.class, () -> store.allow("bad mod id", HASH));
        assertThrows(IllegalArgumentException.class, () -> store.allow("sodium", "not-a-sha256"));
    }

    @Test
    void publishedSnapshotCannotBeMutatedByCallers() throws IOException {
        AllowlistStore store = new AllowlistStore(directory);
        store.allow("sodium", HASH);
        assertThrows(UnsupportedOperationException.class,
                () -> store.snapshot().get("sodium").add("*"));
        assertFalse(store.snapshot().get("sodium").contains("*"));
    }
}
