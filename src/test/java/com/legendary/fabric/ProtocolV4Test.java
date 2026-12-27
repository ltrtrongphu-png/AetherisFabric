package com.legendary.fabric;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.spec.NamedParameterSpec;
import java.security.spec.XECPrivateKeySpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.zip.InflaterInputStream;

import static org.junit.jupiter.api.Assertions.*;

class ProtocolV4Test {
    private static final HexFormat HEX = HexFormat.of();

    @Test
    void aadIsExactly22Bytes() {
        byte[] id = HEX.parseHex("000102030405060708090a0b0c0d0e0f");
        assertEquals(
            "0401000102030405060708090a0b0c0d0e0f00020004",
            HEX.formatHex(ProtocolV4.aad(1, id, 2, 4))
        );
    }

    @Test
    void hkdfMatchesRfc5869CaseOne() throws Exception {
        byte[] ikm = HEX.parseHex("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b");
        byte[] salt = HEX.parseHex("000102030405060708090a0b0c");
        byte[] info = HEX.parseHex("f0f1f2f3f4f5f6f7f8f9");
        assertEquals(
            "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865",
            HEX.formatHex(ProtocolV4.hkdf(ikm, salt, info, 42))
        );
    }

    @Test
    void reportUsesPaperModifiedUtfLayout() throws Exception {
        byte[] bytes = ProtocolV4.serialize(
            List.of(new ProtocolV4.ModEntry("fabric-api", "0.119.4+1.21.4", new byte[32]))
        );
        assertEquals(0, bytes[0]);
        assertEquals(5, bytes[1]);
        assertTrue(bytes.length > 40);
    }

    @Test
    void reportCarriesTheSuppliedClientVersion() throws Exception {
        byte[] report = ProtocolV4.serialize("9.8.7", List.of());
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(report))) {
            assertEquals("9.8.7", input.readUTF());
            assertEquals(0, input.readUnsignedShort());
        }
    }

    @Test
    void compressionProducesZlibStream() throws Exception {
        byte[] bytes = ProtocolV4.compress("Legendary protocol v4".getBytes(StandardCharsets.UTF_8));
        assertEquals(0x78, bytes[0] & 0xff);
    }

    @Test
    void rejectsChallengeWithIncorrectLength() throws Exception {
        String json = loadVector();
        TrustAnchors anchors = trustAnchors(json, "");
        byte[] challenge = scalarBytes(json, "challenge");

        assertThrows(
            IOException.class,
            () -> ProtocolV4.verifyChallenge(Arrays.copyOf(challenge, challenge.length - 1),
                anchors, Long.parseLong(scalar(json, "timestampMillis")))
        );
    }

    @Test
    void rejectsExpiredAndFutureChallenges() throws Exception {
        String json = loadVector();
        TrustAnchors anchors = trustAnchors(json, "");
        byte[] challenge = scalarBytes(json, "challenge");
        long timestamp = Long.parseLong(scalar(json, "timestampMillis"));

        assertThrows(IOException.class,
            () -> ProtocolV4.verifyChallenge(challenge, anchors, timestamp + 30_001L));
        assertThrows(IOException.class,
            () -> ProtocolV4.verifyChallenge(challenge, anchors, timestamp - 30_001L));
    }

    @Test
    void rejectsTamperedChallengeSignature() throws Exception {
        String json = loadVector();
        TrustAnchors anchors = trustAnchors(json, "");
        byte[] challenge = scalarBytes(json, "challenge");
        challenge[20] ^= 0x01;

        assertThrows(
            GeneralSecurityException.class,
            () -> ProtocolV4.verifyChallenge(
                challenge, anchors, Long.parseLong(scalar(json, "timestampMillis"))
            )
        );
    }

    @Test
    void rejectsRevokedServerKey() throws Exception {
        String json = loadVector();
        TrustAnchors anchors = trustAnchors(json, "revoked:" + scalar(json, "keyId") + "\n");

        assertThrows(
            IOException.class,
            () -> ProtocolV4.verifyChallenge(
                scalarBytes(json, "challenge"), anchors,
                Long.parseLong(scalar(json, "timestampMillis"))
            )
        );
    }

    @Test
    void rejectsUnknownServerKey() throws Exception {
        String json = loadVector();
        TrustAnchors anchors = trustAnchors(json, "");
        byte[] challenge = scalarBytes(json, "challenge");
        challenge[1] = (byte) (Integer.parseInt(scalar(json, "keyId")) + 1);

        assertThrows(
            IOException.class,
            () -> ProtocolV4.verifyChallenge(
                challenge, anchors,
                Long.parseLong(scalar(json, "timestampMillis"))
            )
        );
    }
    @Test
    void rejectsReportWithTooManyEntries() {
        List<ProtocolV4.ModEntry> entries = new ArrayList<>();
        ProtocolV4.ModEntry entry = new ProtocolV4.ModEntry("example", "1.0", new byte[0]);
        for (int i = 0; i <= ProtocolV4.MAX_ENTRIES; i++) {
            entries.add(entry);
        }

        assertThrows(IOException.class, () -> ProtocolV4.serialize(entries));
    }

    @Test
    void rejectsHighlyCompressibleInventoryBeforeSending() throws Exception {
        String json = loadVector();
        TrustAnchors anchors = trustAnchors(json, "");
        List<ProtocolV4.ModEntry> entries = new ArrayList<>();
        for (int i = 0; i < 1_000; i++) {
            entries.add(new ProtocolV4.ModEntry("same", "1", new byte[0]));
        }

        ProtocolV4.Challenge verified = ProtocolV4.verifyChallenge(
            scalarBytes(json, "challenge"),
            anchors,
            Long.parseLong(scalar(json, "timestampMillis"))
        );

        assertThrows(
            IOException.class,
            () -> ProtocolV4.answer(verified, "4.0.0", entries)
        );
    }

    @Test
    void paperV4GoldenVectorMatchesChallengeCompressionAndEveryEncryptedChunk() throws Exception {
        String json = loadVector();
        byte[] challengeWire = scalarBytes(json, "challenge");
        long timestamp = Long.parseLong(scalar(json, "timestampMillis"));

        Path trustFile = Files.createTempFile("legendary-trust-", ".txt");
        try {
            Files.writeString(
                trustFile,
                scalar(json, "keyId") + ":" + Base64.getEncoder().encodeToString(scalarBytes(json, "ed25519PublicRaw")),
                StandardCharsets.UTF_8
            );
            TrustAnchors anchors = TrustAnchors.load(trustFile);
            ProtocolV4.Challenge challenge = ProtocolV4.verifyChallenge(challengeWire, anchors, timestamp);

            assertEquals(Integer.parseInt(scalar(json, "keyId")), challenge.keyId());
            assertEquals(Integer.parseInt(scalar(json, "maxChunks")), challenge.maxChunks());
            assertArrayEquals(scalarBytes(json, "challengeId"), challenge.id());
            assertArrayEquals(scalarBytes(json, "serverNonce"), challenge.serverNonce());
            assertArrayEquals(scalarBytes(json, "serverEphemeralPublicRaw"), challenge.serverKey());

            List<ProtocolV4.ModEntry> entries = new ArrayList<>();
            for (String line : stringArray(json, "entries")) {
                int first = line.indexOf('|');
                int second = line.indexOf('|', first + 1);
                assertTrue(first > 0 && second > first, "Malformed vector entry");
                String id = line.substring(0, first);
                String version = line.substring(first + 1, second);
                String hash = line.substring(second + 1);
                entries.add(new ProtocolV4.ModEntry(
                    id, version, hash.isEmpty() ? new byte[0] : HEX.parseHex(hash)
                ));
            }

            byte[] plaintext = ProtocolV4.serialize(scalar(json, "selfVersion"), entries);
            assertArrayEquals(scalarBytes(json, "plaintext"), plaintext);

            byte[] compressed = ProtocolV4.compress(plaintext);
            assertArrayEquals(plaintext, inflateForTest(compressed), "Fabric zlib output must decode to Paper plaintext");

            ByteArrayOutputStream expectedCompressed = new ByteArrayOutputStream();
            for (String part : stringArray(json, "compressedParts")) {
                expectedCompressed.write(HEX.parseHex(part));
            }
            byte[] paperCompressed = expectedCompressed.toByteArray();
            assertArrayEquals(plaintext, inflateForTest(paperCompressed), "Paper vector zlib must decode to the same plaintext");

            KeyPair clientKeyPair = vectorClientKeyPair(json);
            List<byte[]> ivs = stringArray(json, "ivs").stream().map(HEX::parseHex).toList();
            List<byte[]> packets = ProtocolV4.encrypt(
                challenge, paperCompressed, clientKeyPair, scalarBytes(json, "clientNonce"), 96, ivs
            );
            List<String> expectedPackets = stringArray(json, "packets");
            assertEquals(expectedPackets.size(), packets.size());
            for (int i = 0; i < packets.size(); i++) {
                assertArrayEquals(HEX.parseHex(expectedPackets.get(i)), packets.get(i), "Paper packet " + i);
            }
        } finally {
            Files.deleteIfExists(trustFile);
        }
    }

    private static TrustAnchors trustAnchors(String json, String extraLines) throws IOException {
        Path trustFile = Files.createTempFile("legendary-trust-", ".txt");
        try {
            Files.writeString(
                trustFile,
                scalar(json, "keyId") + ":" + Base64.getEncoder().encodeToString(scalarBytes(json, "ed25519PublicRaw"))
                    + "\n" + extraLines,
                StandardCharsets.UTF_8
            );
            return TrustAnchors.load(trustFile);
        } finally {
            Files.deleteIfExists(trustFile);
        }
    }

    private static KeyPair vectorClientKeyPair(String json) throws Exception {
        byte[] scalar = scalarBytes(json, "clientEphemeralPrivate");
        PrivateKey privateKey = KeyFactory.getInstance("X25519").generatePrivate(
            new XECPrivateKeySpec(NamedParameterSpec.X25519, scalar)
        );
        return new KeyPair(ProtocolV4.rawPublic(scalarBytes(json, "clientEphemeralPublicRaw")), privateKey);
    }

    private static byte[] inflateForTest(byte[] compressed) throws IOException {
        try (InputStream input = new InflaterInputStream(new ByteArrayInputStream(compressed))) {
            return input.readAllBytes();
        }
    }

    private static String loadVector() throws IOException {
        try (InputStream input = ProtocolV4Test.class.getResourceAsStream("/protocol-vectors-v4.json")) {
            assertNotNull(input, "Paper protocol vector resource missing");
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String scalar(String json, String name) {
        String marker = "\"" + name + "\"";
        int key = json.indexOf(marker);
        assertTrue(key >= 0, "Missing JSON scalar: " + name);
        int colon = json.indexOf(':', key + marker.length());
        assertTrue(colon >= 0, "Missing scalar colon: " + name);
        int start = json.indexOf('"', colon + 1);
        assertTrue(start >= 0, "Missing scalar value: " + name);
        int end = json.indexOf('"', start + 1);
        assertTrue(end > start, "Unterminated scalar value: " + name);
        return json.substring(start + 1, end);
    }

    private static byte[] scalarBytes(String json, String name) {
        return HEX.parseHex(scalar(json, name));
    }

    private static List<String> stringArray(String json, String name) {
        String marker = "\"" + name + "\"";
        int key = json.indexOf(marker);
        assertTrue(key >= 0, "Missing JSON array: " + name);
        int open = json.indexOf('[', key + marker.length());
        assertTrue(open >= 0, "Missing array start: " + name);
        int close = json.indexOf(']', open + 1);
        assertTrue(close > open, "Missing array end: " + name);

        String body = json.substring(open + 1, close);
        List<String> values = new ArrayList<>();
        int cursor = 0;
        while (cursor < body.length()) {
            int start = body.indexOf('"', cursor);
            if (start < 0) {
                break;
            }
            int end = body.indexOf('"', start + 1);
            assertTrue(end > start, "Unterminated string in array: " + name);
            values.add(body.substring(start + 1, end));
            cursor = end + 1;
        }
        return values;
    }
}
