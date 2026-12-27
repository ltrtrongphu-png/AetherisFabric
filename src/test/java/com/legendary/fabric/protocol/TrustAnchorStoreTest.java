package com.legendary.fabric.protocol;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TrustAnchorStoreTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void writesAnExampleConfigAndLoadsItAfterUserAddsAnAnchor() throws Exception {
        Path path = TrustAnchorStore.ensureConfigFile(temporaryDirectory,
                new ByteArrayInputStream("# example\n".getBytes(StandardCharsets.UTF_8)));
        assertTrue(Files.exists(path));
        Files.writeString(path,
                "# server public key\n1:d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a\n");
        Map<Integer, java.security.PublicKey> result =
                TrustAnchorStore.parseLines(Files.readAllLines(path));
        assertEquals(1, result.size());
        assertTrue(result.containsKey(1));
    }

    @Test
    void rejectsWrongKeyLengthAndDuplicateIds() {
        assertThrows(IOException.class, () -> TrustAnchorStore.parseLines(List.of("1:AAAA")));
        String valid = "1:d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a";
        assertThrows(IOException.class, () -> TrustAnchorStore.parseLines(List.of(valid, valid)));
    }
}
