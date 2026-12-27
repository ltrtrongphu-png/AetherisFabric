package com.legendary.fabric;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.spec.NamedParameterSpec;
import java.security.spec.XECPrivateKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
        byte[] ikm = HEX.parseHex("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b");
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
    void compressionProducesZlibStream() throws Exception {
        byte[] bytes = ProtocolV4.compress("Legendary protocol v4".getBytes(StandardCharsets.UTF_8));
        assertEquals(0x78, bytes[0] & 0xff);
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
                String[] fields = line.split("\\|", -1);
                entries.add(new ProtocolV4.ModEntry(
                    fields[0], fields[1], fields[2].isEmpty() ? new byte[0] : HEX.parseHex(fields[2])
                ));
            }

            byte[] plaintext = ProtocolV4.serialize(scalar(json, "selfVersion"), entries);
            assertArrayEquals(scalarBytes(json, "plaintext"), plaintext);

            byte[] compressed = ProtocolV4.compress(plaintext);
            ByteArrayOutputStream expectedCompressed = new ByteArrayOutputStream();
            for (String part : stringArray(json, "compressedParts")) {
                expectedCompressed.write(HEX.parseHex(part));
            }
            assertArrayEquals(expectedCompressed.toByteArray(), compressed);

            KeyPair clientKeyPair = vectorClientKeyPair(json);
            List<byte[]> ivs = stringArray(json, "ivs").stream().map(HEX::parseHex).toList();
            List<byte[]> packets = ProtocolV4.encrypt(
                challenge, compressed, clientKeyPair, scalarBytes(json, "clientNonce"), 96, ivs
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

    private static KeyPair vectorClientKeyPair(String json) throws Exception {
        byte[] scalar = scalarBytes(json, "clientEphemeralPrivate");
        PrivateKey privateKey = KeyFactory.getInstance("X25519").generatePrivate(
            new XECPrivateKeySpec(NamedParameterSpec.X25519, scalar)
        );
        return new KeyPair(ProtocolV4.rawPublic(scalarBytes(json, "clientEphemeralPublicRaw")), privateKey);
    }

    private static String loadVector() throws IOException {
        try (InputStream input = ProtocolV4Test.class.getResourceAsStream("/protocol-vectors-v4.json")) {
            assertNotNull(input, "Paper protocol vector resource missing");
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String scalar(String json, String name) {
        Matcher matcher = Pattern.compile(
            "\\"" + Pattern.quote(name) + "\\"\\s*:\\s*\\"([^\\"]*)\\""
        ).matcher(json);
        assertTrue(matcher.find(), "Missing JSON scalar: " + name);
        return matcher.group(1);
    }

    private static byte[] scalarBytes(String json, String name) {
        return HEX.parseHex(scalar(json, name));
    }

    private static List<String> stringArray(String json, String name) {
        Matcher array = Pattern.compile(
            "\\"" + Pattern.quote(name) + "\\"\\s*:\\s*\\[(.*?)\\]",
            Pattern.DOTALL
        ).matcher(json);
        assertTrue(array.find(), "Missing JSON array: " + name);
        Matcher values = Pattern.compile("\\"([^\\"]*)\\"").matcher(array.group(1));
        List<String> result = new ArrayList<>();
        while (values.find()) {
            result.add(values.group(1));
        }
        return result;
    }
}
