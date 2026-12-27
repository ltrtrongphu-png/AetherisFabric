package com.legendary.fabric.protocol;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class TrustAnchorStore {
    private TrustAnchorStore() {
    }

    public static Path ensureConfigFile(Path gameConfigDirectory, InputStream bundledExample) throws IOException {
        Path directory = gameConfigDirectory.resolve("legendarymod");
        Files.createDirectories(directory);
        Path configFile = directory.resolve("trust-anchors.txt");
        if (Files.exists(configFile)) {
            if (bundledExample != null) {
                bundledExample.close();
            }
            return configFile;
        }

        if (bundledExample == null) {
            Files.writeString(configFile,
                    "# Paste the public line from /legendary exportkey: keyId:base64\n",
                    StandardCharsets.UTF_8);
        } else {
            try (InputStream input = bundledExample) {
                Files.copy(input, configFile);
            }
        }
        return configFile;
    }

    public static Map<Integer, PublicKey> load(Path gameConfigDirectory, InputStream bundledExample)
            throws IOException, GeneralSecurityException {
        Path path = ensureConfigFile(gameConfigDirectory, bundledExample);
        return parseLines(Files.readAllLines(path, StandardCharsets.UTF_8));
    }

    public static Map<Integer, PublicKey> parseLines(List<String> lines) throws GeneralSecurityException, IOException {
        Map<Integer, PublicKey> anchors = new HashMap<>();
        int lineNumber = 0;
        for (String rawLine : lines) {
            lineNumber++;
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }

            int separator = line.indexOf(':');
            if (separator <= 0 || separator == line.length() - 1) {
                throw new IOException("Trust anchor sai định dạng tại dòng " + lineNumber + ".");
            }

            final int keyId;
            try {
                keyId = Integer.parseInt(line.substring(0, separator).trim());
            } catch (NumberFormatException ex) {
                throw new IOException("keyId không hợp lệ tại dòng " + lineNumber + ".", ex);
            }
            if (keyId < 0 || keyId > 255) {
                throw new IOException("keyId phải nằm trong 0..255 tại dòng " + lineNumber + ".");
            }

            byte[] rawKey;
            try {
                rawKey = Base64.getDecoder().decode(line.substring(separator + 1).trim());
            } catch (IllegalArgumentException ex) {
                throw new IOException("Base64 không hợp lệ tại dòng " + lineNumber + ".", ex);
            }
            if (rawKey.length != 32) {
                throw new IOException("Ed25519 public key phải đủ 32 byte tại dòng " + lineNumber + ".");
            }

            PublicKey publicKey = ProtocolV4.ed25519PublicKeyFromRaw(rawKey);
            if (anchors.putIfAbsent(keyId, publicKey) != null) {
                throw new IOException("keyId " + keyId + " bị khai báo lặp.");
            }
        }
        return Map.copyOf(anchors);
    }
}
