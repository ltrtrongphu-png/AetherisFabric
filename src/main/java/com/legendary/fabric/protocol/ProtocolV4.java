package com.legendary.fabric.protocol;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.XECPublicKey;
import java.security.spec.NamedParameterSpec;
import java.security.spec.XECPrivateKeySpec;
import java.security.spec.XECPublicKeySpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/**
 * Pure-JDK implementation of LegendaryPaper wire protocol v4.
 * Keep every byte layout synchronized with HandshakeCodec in LegendaryPaper.
 */
public final class ProtocolV4 {
    public static final int VERSION = 4;
    public static final int CHALLENGE_SIGNED_LENGTH = 95;
    public static final int CHALLENGE_LENGTH = 159;
    public static final int CHALLENGE_ID_LENGTH = 16;
    public static final int NONCE_LENGTH = 32;
    public static final int X25519_KEY_LENGTH = 32;
    public static final int SIGNATURE_LENGTH = 64;
    public static final int REPORT_HEADER_LENGTH = 98;
    public static final int GCM_IV_LENGTH = 12;
    public static final int GCM_TAG_LENGTH = 16;
    public static final int MAX_PACKET_BYTES = 24_576;
    public static final int MAX_CHUNKS = 16;
    public static final long MAX_TOTAL_PACKET_BYTES = (long) MAX_PACKET_BYTES * MAX_CHUNKS;
    public static final int MAX_DECOMPRESSED_BYTES = 2 * 1024 * 1024;
    public static final int MAX_FIELD_LENGTH = 64;
    public static final int MAX_ENTRIES = 4_096;
    public static final int SCAN_FLAG_MODS = 0x01;
    public static final long MAX_CHALLENGE_AGE_MILLIS = 30_000L;
    public static final int MAX_CHUNK_PLAINTEXT = MAX_PACKET_BYTES - REPORT_HEADER_LENGTH - GCM_TAG_LENGTH;

    private static final byte[] SIGNATURE_CONTEXT =
            "LegendaryMod-v4-Challenge\0".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] HKDF_INFO_PREFIX =
            "LegendaryMod-v4-Session\0".getBytes(StandardCharsets.US_ASCII);
    private static final Pattern MOD_ID_PATTERN = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final HexFormat HEX = HexFormat.of();

    private ProtocolV4() {
    }

    public record Challenge(int keyId, int maxChunks, byte[] challengeId, byte[] serverNonce,
                            byte[] serverEphemeralRaw, int scanFlags, long timestampMillis) {
        public Challenge {
            challengeId = challengeId.clone();
            serverNonce = serverNonce.clone();
            serverEphemeralRaw = serverEphemeralRaw.clone();
        }

        @Override
        public byte[] challengeId() {
            return challengeId.clone();
        }

        @Override
        public byte[] serverNonce() {
            return serverNonce.clone();
        }

        @Override
        public byte[] serverEphemeralRaw() {
            return serverEphemeralRaw.clone();
        }
    }

    public record ModEntry(String modId, String version, String sha256Hex) {
    }

    public static final class ProtocolException extends Exception {
        private static final long serialVersionUID = 1L;

        public ProtocolException(String message) {
            super(message);
        }
    }

    public static Challenge verifyChallenge(byte[] wire, Map<Integer, PublicKey> trustAnchors, long nowMillis)
            throws GeneralSecurityException, ProtocolException {
        if (wire == null || wire.length != CHALLENGE_LENGTH) {
            throw new ProtocolException("Challenge phải có đúng 159 byte.");
        }

        ByteBuffer input = ByteBuffer.wrap(wire);
        int version = input.get() & 0xFF;
        if (version != VERSION) {
            throw new ProtocolException("Server dùng protocol " + version + ", client hỗ trợ " + VERSION + ".");
        }

        int keyId = input.get() & 0xFF;
        int maxChunks = input.get() & 0xFF;
        if (maxChunks < 1 || maxChunks > MAX_CHUNKS) {
            throw new ProtocolException("maxChunks ngoài giới hạn protocol.");
        }

        byte[] challengeId = new byte[CHALLENGE_ID_LENGTH];
        byte[] serverNonce = new byte[NONCE_LENGTH];
        byte[] serverEphemeralRaw = new byte[X25519_KEY_LENGTH];
        input.get(challengeId);
        input.get(serverNonce);
        input.get(serverEphemeralRaw);
        int scanFlags = input.getInt();
        long timestampMillis = input.getLong();
        byte[] signatureBytes = new byte[SIGNATURE_LENGTH];
        input.get(signatureBytes);

        if ((scanFlags & SCAN_FLAG_MODS) == 0) {
            throw new ProtocolException("Server không yêu cầu quét danh sách mod.");
        }

        PublicKey trustedKey = trustAnchors == null ? null : trustAnchors.get(keyId);
        if (trustedKey == null) {
            throw new ProtocolException("Không có trust anchor cho keyId " + keyId + ".");
        }

        Signature verifier = Signature.getInstance("Ed25519");
        verifier.initVerify(trustedKey);
        verifier.update(SIGNATURE_CONTEXT);
        verifier.update(wire, 0, CHALLENGE_SIGNED_LENGTH);
        if (!verifier.verify(signatureBytes)) {
            throw new ProtocolException("Chữ ký challenge không hợp lệ.");
        }

        if (timestampMillis < nowMillis - MAX_CHALLENGE_AGE_MILLIS
                || timestampMillis > nowMillis + MAX_CHALLENGE_AGE_MILLIS) {
            throw new ProtocolException("Challenge đã hết hạn hoặc đồng hồ hệ thống bị lệch quá nhiều.");
        }

        rawToX25519PublicKey(serverEphemeralRaw);
        return new Challenge(keyId, maxChunks, challengeId, serverNonce, serverEphemeralRaw, scanFlags, timestampMillis);
    }

    public static PublicKey ed25519PublicKeyFromRaw(byte[] raw) throws GeneralSecurityException {
        if (raw == null || raw.length != 32) {
            throw new GeneralSecurityException("Ed25519 public key phải có 32 byte.");
        }
        byte[] prefix = HexFormat.of().parseHex("302a300506032b6570032100");
        byte[] encoded = new byte[prefix.length + raw.length];
        System.arraycopy(prefix, 0, encoded, 0, prefix.length);
        System.arraycopy(raw, 0, encoded, prefix.length, raw.length);
        return KeyFactory.getInstance("Ed25519").generatePublic(
                new java.security.spec.X509EncodedKeySpec(encoded));
    }

    public static PrivateKey rawX25519PrivateKey(byte[] raw) throws GeneralSecurityException {
        if (raw == null || raw.length != X25519_KEY_LENGTH) {
            throw new GeneralSecurityException("X25519 private scalar phải có 32 byte.");
        }
        return KeyFactory.getInstance("X25519")
                .generatePrivate(new XECPrivateKeySpec(NamedParameterSpec.X25519, raw.clone()));
    }

    public static PublicKey rawToX25519PublicKey(byte[] raw) throws GeneralSecurityException {
        if (raw == null || raw.length != X25519_KEY_LENGTH) {
            throw new GeneralSecurityException("X25519 public key phải có 32 byte.");
        }
        byte[] bigEndian = new byte[raw.length];
        for (int i = 0; i < raw.length; i++) {
            bigEndian[i] = raw[raw.length - 1 - i];
        }
        BigInteger u = new BigInteger(1, bigEndian);
        return KeyFactory.getInstance("X25519")
                .generatePublic(new XECPublicKeySpec(NamedParameterSpec.X25519, u));
    }

    public static byte[] x25519PublicKeyToRaw(PublicKey publicKey) {
        BigInteger u = ((XECPublicKey) publicKey).getU();
        byte[] bigEndian = u.toByteArray();
        byte[] raw = new byte[X25519_KEY_LENGTH];
        for (int i = 0; i < bigEndian.length && i < X25519_KEY_LENGTH; i++) {
            raw[i] = bigEndian[bigEndian.length - 1 - i];
        }
        return raw;
    }

    public static byte[] deriveSessionKey(PrivateKey clientEphemeralPrivate, Challenge challenge, byte[] clientNonce)
            throws GeneralSecurityException {
        if (clientNonce == null || clientNonce.length != NONCE_LENGTH) {
            throw new GeneralSecurityException("clientNonce phải có 32 byte.");
        }
        KeyAgreement agreement = KeyAgreement.getInstance("X25519");
        agreement.init(clientEphemeralPrivate);
        agreement.doPhase(rawToX25519PublicKey(challenge.serverEphemeralRaw()), true);
        byte[] sharedSecret = agreement.generateSecret();

        byte[] info = new byte[HKDF_INFO_PREFIX.length + CHALLENGE_ID_LENGTH + 1];
        System.arraycopy(HKDF_INFO_PREFIX, 0, info, 0, HKDF_INFO_PREFIX.length);
        System.arraycopy(challenge.challengeId(), 0, info, HKDF_INFO_PREFIX.length, CHALLENGE_ID_LENGTH);
        info[info.length - 1] = (byte) challenge.keyId();

        byte[] salt = new byte[NONCE_LENGTH * 2];
        System.arraycopy(challenge.serverNonce(), 0, salt, 0, NONCE_LENGTH);
        System.arraycopy(clientNonce, 0, salt, NONCE_LENGTH, NONCE_LENGTH);
        return hkdfSha256(sharedSecret, salt, info, 32);
    }

    static byte[] hkdfSha256(byte[] inputKeyMaterial, byte[] salt, byte[] info, int length)
            throws GeneralSecurityException {
        Mac extract = Mac.getInstance("HmacSHA256");
        extract.init(new SecretKeySpec(salt, "HmacSHA256"));
        byte[] prk = extract.doFinal(inputKeyMaterial);

        Mac expand = Mac.getInstance("HmacSHA256");
        expand.init(new SecretKeySpec(prk, "HmacSHA256"));
        byte[] output = new byte[length];
        byte[] previous = new byte[0];
        int offset = 0;
        byte counter = 1;
        while (offset < length) {
            expand.reset();
            expand.update(previous);
            expand.update(info);
            expand.update(counter);
            previous = expand.doFinal();
            int copyLength = Math.min(previous.length, length - offset);
            System.arraycopy(previous, 0, output, offset, copyLength);
            offset += copyLength;
            counter++;
        }
        return output;
    }

    public static byte[] serializeReport(String modVersion, List<ModEntry> entries) throws IOException {
        requireSafeText(modVersion, "modVersion");
        if (entries == null || entries.size() > MAX_ENTRIES) {
            throw new IOException("Số mod vượt giới hạn protocol.");
        }

        List<ModEntry> sorted = new ArrayList<>(entries);
        sorted.sort((left, right) -> left.modId().compareToIgnoreCase(right.modId()));

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeUTF(modVersion);
            output.writeShort(sorted.size());
            for (ModEntry entry : sorted) {
                String modId = entry.modId().toLowerCase(Locale.ROOT);
                requireSafeText(modId, "modId");
                requireSafeText(entry.version(), "version");
                if (!MOD_ID_PATTERN.matcher(modId).matches()) {
                    throw new IOException("modId không hợp lệ: " + modId);
                }
                String hashText = entry.sha256Hex() == null ? "" : entry.sha256Hex();
                byte[] hash;
                try {
                    hash = hashText.isBlank() ? new byte[0] : HEX.parseHex(hashText);
                } catch (IllegalArgumentException ex) {
                    throw new IOException("SHA-256 không hợp lệ cho mod " + modId, ex);
                }
                if (hash.length != 0 && hash.length != 32) {
                    throw new IOException("SHA-256 phải rỗng hoặc đủ 32 byte cho mod " + modId);
                }
                output.writeUTF(modId);
                output.writeUTF(entry.version());
                output.writeByte(hash.length);
                output.write(hash);
            }
        }

        byte[] report = bytes.toByteArray();
        if (report.length > MAX_DECOMPRESSED_BYTES) {
            throw new IOException("Báo cáo vượt giới hạn 2 MiB.");
        }
        return report;
    }

    public static List<byte[]> createReportChunks(Challenge challenge, String modVersion, List<ModEntry> entries)
            throws GeneralSecurityException, IOException {
        byte[] plaintext = serializeReport(modVersion, entries);
        byte[] compressed = deflate(plaintext, Deflater.BEST_SPEED);
        if (plaintext.length > (long) compressed.length * 20L) {
            compressed = deflate(plaintext, Deflater.NO_COMPRESSION);
        }

        int totalChunks = Math.max(1, (compressed.length + MAX_CHUNK_PLAINTEXT - 1) / MAX_CHUNK_PLAINTEXT);
        if (totalChunks > challenge.maxChunks() || totalChunks > MAX_CHUNKS) {
            throw new IOException("Báo cáo cần " + totalChunks + " chunk, vượt giới hạn challenge.");
        }

        KeyPairGenerator generator = KeyPairGenerator.getInstance("X25519");
        generator.initialize(NamedParameterSpec.X25519);
        KeyPair clientEphemeral = generator.generateKeyPair();
        byte[] clientEphemeralRaw = x25519PublicKeyToRaw(clientEphemeral.getPublic());
        byte[] clientNonce = new byte[NONCE_LENGTH];
        RANDOM.nextBytes(clientNonce);
        byte[] sessionKey = deriveSessionKey(clientEphemeral.getPrivate(), challenge, clientNonce);

        List<byte[]> packets = new ArrayList<>(totalChunks);
        long totalPacketBytes = 0;
        for (int index = 0; index < totalChunks; index++) {
            int start = index * MAX_CHUNK_PLAINTEXT;
            int end = Math.min(compressed.length, start + MAX_CHUNK_PLAINTEXT);
            byte[] part = Arrays.copyOfRange(compressed, start, end);
            byte[] iv = new byte[GCM_IV_LENGTH];
            RANDOM.nextBytes(iv);
            byte[] packet = encodeChunk(challenge.keyId(), challenge.challengeId(), clientEphemeralRaw,
                    clientNonce, index, totalChunks, iv, part, sessionKey);
            if (packet.length > MAX_PACKET_BYTES) {
                throw new IOException("Chunk vượt giới hạn kích thước.");
            }
            totalPacketBytes += packet.length;
            if (totalPacketBytes > MAX_TOTAL_PACKET_BYTES) {
                throw new IOException("Tổng dữ liệu vượt giới hạn protocol.");
            }
            packets.add(packet);
        }
        return List.copyOf(packets);
    }

    public static byte[] encodeChunk(int keyId, byte[] challengeId, byte[] clientEphemeralRaw, byte[] clientNonce,
                                     int chunkIndex, int totalChunks, byte[] iv, byte[] compressedPart, byte[] sessionKey)
            throws GeneralSecurityException {
        if (keyId < 0 || keyId > 255
                || challengeId.length != CHALLENGE_ID_LENGTH
                || clientEphemeralRaw.length != X25519_KEY_LENGTH
                || clientNonce.length != NONCE_LENGTH
                || iv.length != GCM_IV_LENGTH
                || totalChunks < 1 || totalChunks > MAX_CHUNKS
                || chunkIndex < 0 || chunkIndex >= totalChunks
                || compressedPart.length > MAX_CHUNK_PLAINTEXT
                || sessionKey.length != 32) {
            throw new GeneralSecurityException("Thông số chunk không hợp lệ.");
        }

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(sessionKey, "AES"),
                new GCMParameterSpec(GCM_TAG_LENGTH * 8, iv));
        cipher.updateAAD(buildAad(keyId, challengeId, chunkIndex, totalChunks));
        byte[] ciphertext = cipher.doFinal(compressedPart);

        ByteBuffer header = ByteBuffer.allocate(REPORT_HEADER_LENGTH);
        header.put((byte) VERSION);
        header.put((byte) keyId);
        header.put(challengeId);
        header.put(clientEphemeralRaw);
        header.put(clientNonce);
        header.putShort((short) chunkIndex);
        header.putShort((short) totalChunks);
        header.put(iv);

        byte[] packet = new byte[header.capacity() + ciphertext.length];
        System.arraycopy(header.array(), 0, packet, 0, header.capacity());
        System.arraycopy(ciphertext, 0, packet, header.capacity(), ciphertext.length);
        return packet;
    }

    public static byte[] buildAad(int keyId, byte[] challengeId, int chunkIndex, int totalChunks) {
        ByteBuffer aad = ByteBuffer.allocate(2 + CHALLENGE_ID_LENGTH + 4);
        aad.put((byte) VERSION);
        aad.put((byte) keyId);
        aad.put(challengeId);
        aad.putShort((short) chunkIndex);
        aad.putShort((short) totalChunks);
        return aad.array();
    }

    private static byte[] deflate(byte[] input, int level) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Deflater deflater = new Deflater(level, false);
        try (DeflaterOutputStream stream = new DeflaterOutputStream(output, deflater, 8192)) {
            stream.write(input);
            stream.finish();
        } finally {
            deflater.end();
        }
        return output.toByteArray();
    }

    private static void requireSafeText(String text, String field) throws IOException {
        if (text == null || text.isEmpty() || text.length() > MAX_FIELD_LENGTH) {
            throw new IOException(field + " rỗng hoặc dài quá " + MAX_FIELD_LENGTH + " ký tự.");
        }
        for (int i = 0; i < text.length(); i++) {
            char value = text.charAt(i);
            if (value < 32 || value == 127 || value == '§') {
                throw new IOException(field + " chứa ký tự không được phép.");
            }
        }
    }
}
