package com.legendary.fabric.protocol;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class ProtocolV4Test {
    private static final HexFormat HEX = HexFormat.of();
    private static final long VECTOR_TIMESTAMP = 1767225600000L;

    @Test
    void verifiesPaperChallengeVector() throws Exception {
        PublicKey publicKey = ProtocolV4.ed25519PublicKeyFromRaw(HEX.parseHex(vectorField("ed25519PublicRaw")));
        ProtocolV4.Challenge decoded = ProtocolV4.verifyChallenge(
                HEX.parseHex(vectorField("challenge")), Map.of(1, publicKey), VECTOR_TIMESTAMP);

        assertEquals(1, decoded.keyId());
        assertEquals(4, decoded.maxChunks());
        assertEquals(1, decoded.scanFlags());
        assertEquals("000102030405060708090a0b0c0d0e0f", HEX.formatHex(decoded.challengeId()));
    }

    @Test
    void rejectsModifiedChallengeSignature() throws Exception {
        PublicKey publicKey = ProtocolV4.ed25519PublicKeyFromRaw(HEX.parseHex(vectorField("ed25519PublicRaw")));
        byte[] altered = HEX.parseHex(vectorField("challenge"));
        altered[altered.length - 1] ^= 1;
        assertThrows(ProtocolV4.ProtocolException.class,
                () -> ProtocolV4.verifyChallenge(altered, Map.of(1, publicKey), VECTOR_TIMESTAMP));
    }

    @Test
    void rejectsExpiredChallenge() throws Exception {
        PublicKey publicKey = ProtocolV4.ed25519PublicKeyFromRaw(HEX.parseHex(vectorField("ed25519PublicRaw")));
        assertThrows(ProtocolV4.ProtocolException.class,
                () -> ProtocolV4.verifyChallenge(HEX.parseHex(vectorField("challenge")),
                        Map.of(1, publicKey), VECTOR_TIMESTAMP + 100_000L));
    }

    @Test
    void derivesTheSharedSessionKeyFromPaperVector() throws Exception {
        PublicKey publicKey = ProtocolV4.ed25519PublicKeyFromRaw(HEX.parseHex(vectorField("ed25519PublicRaw")));
        ProtocolV4.Challenge challenge = ProtocolV4.verifyChallenge(
                HEX.parseHex(vectorField("challenge")), Map.of(1, publicKey), VECTOR_TIMESTAMP);
        PrivateKey clientPrivate = ProtocolV4.rawX25519PrivateKey(
                HEX.parseHex(vectorField("clientEphemeralPrivate")));
        byte[] clientNonce = HEX.parseHex(vectorField("clientNonce"));

        byte[] key = ProtocolV4.deriveSessionKey(clientPrivate, challenge, clientNonce);
        assertEquals(vectorField("sessionKey"), HEX.formatHex(key));
    }

    @Test
    void serializesTheSharedReportVector() throws Exception {
        byte[] plaintext = ProtocolV4.serializeReport(vectorField("selfVersion"), vectorEntries());
        assertEquals(vectorField("plaintext"), HEX.formatHex(plaintext));
    }

    @Test
    void encodesThePaperChunkVectorByteForByte() throws Exception {
        byte[] packet = ProtocolV4.encodeChunk(
                Integer.parseInt(vectorField("keyId")),
                HEX.parseHex(vectorField("challengeId")),
                HEX.parseHex(vectorField("clientEphemeralPublicRaw")),
                HEX.parseHex(vectorField("clientNonce")),
                0,
                Integer.parseInt(vectorField("maxChunks")),
                HEX.parseHex(vectorArray("ivs").get(0)),
                HEX.parseHex(vectorArray("compressedParts").get(0)),
                HEX.parseHex(vectorField("sessionKey")));

        assertEquals(vectorArray("packets").get(0), HEX.formatHex(packet));
    }

    @Test
    void createsBoundedReportChunksForThePaperPlugin() throws Exception {
        PublicKey publicKey = ProtocolV4.ed25519PublicKeyFromRaw(HEX.parseHex(vectorField("ed25519PublicRaw")));
        ProtocolV4.Challenge challenge = ProtocolV4.verifyChallenge(
                HEX.parseHex(vectorField("challenge")), Map.of(1, publicKey), VECTOR_TIMESTAMP);

        List<byte[]> packets = ProtocolV4.createReportChunks(challenge, "4.0.0", vectorEntries());
        assertFalse(packets.isEmpty());
        assertTrue(packets.size() <= challenge.maxChunks());
        long totalBytes = 0;
        for (int i = 0; i < packets.size(); i++) {
            byte[] packet = packets.get(i);
            totalBytes += packet.length;
            assertTrue(packet.length >= ProtocolV4.REPORT_HEADER_LENGTH + ProtocolV4.GCM_TAG_LENGTH);
            assertTrue(packet.length <= ProtocolV4.MAX_PACKET_BYTES);
            assertEquals(ProtocolV4.VERSION, packet[0] & 0xFF);
            assertEquals(1, packet[1] & 0xFF);
            assertEquals(i, ((packet[82] & 0xFF) << 8) | (packet[83] & 0xFF));
            assertEquals(packets.size(), ((packet[84] & 0xFF) << 8) | (packet[85] & 0xFF));
        }
        assertTrue(totalBytes <= ProtocolV4.MAX_TOTAL_PACKET_BYTES);
    }

    @Test
    void rejectsUnknownTrustAnchor() throws Exception {
        assertThrows(ProtocolV4.ProtocolException.class,
                () -> ProtocolV4.verifyChallenge(HEX.parseHex(vectorField("challenge")), Map.of(), VECTOR_TIMESTAMP));
    }

    private static List<ProtocolV4.ModEntry> vectorEntries() throws IOException {
        List<ProtocolV4.ModEntry> result = new ArrayList<>();
        for (String entry : vectorArray("entries")) {
            String[] fields = entry.split("\\|", -1);
            if (fields.length != 3) {
                throw new IOException("Entry không đúng định dạng trong protocol vector.");
            }
            result.add(new ProtocolV4.ModEntry(fields[0], fields[1], fields[2]));
        }
        return List.copyOf(result);
    }

    private static List<String> vectorArray(String name) throws IOException {
        Matcher array = Pattern.compile("\"" + Pattern.quote(name) + "\"\\s*:\\s*\\[(.*?)]", Pattern.DOTALL)
                .matcher(vectorJson());
        if (!array.find()) {
            throw new IOException("Không tìm thấy mảng " + name + " trong protocol vector.");
        }
        Matcher values = Pattern.compile("\"([^\"]*)\"").matcher(array.group(1));
        List<String> result = new ArrayList<>();
        while (values.find()) {
            result.add(values.group(1));
        }
        return List.copyOf(result);
    }

    private static String vectorField(String name) throws IOException {
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(name) + "\"\\s*:\\s*\"([^\"]*)\"")
                .matcher(vectorJson());
        if (!matcher.find()) {
            throw new IOException("Không tìm thấy trường " + name + " trong protocol vector.");
        }
        return matcher.group(1);
    }

    private static String vectorJson() throws IOException {
        try (InputStream input = ProtocolV4Test.class.getClassLoader()
                .getResourceAsStream("protocol-vectors-v4.json")) {
            if (input == null) {
                throw new IOException("Thiếu protocol-vectors-v4.json.");
            }
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
