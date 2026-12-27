package com.legendary.fabric;

import javax.crypto.*;
import javax.crypto.spec.*;
import java.io.*;
import java.math.BigInteger;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.XECPublicKey;
import java.security.spec.*;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.Deflater;

final class ProtocolV4 {
    static final int VERSION = 4;
    static final int CHALLENGE_LENGTH = 159;
    static final int SIGNED_LENGTH = 95;
    static final int HEADER = 98;
    static final int MAX_PACKET = 24_576;
    static final int MAX_CHUNKS = 16;
    static final int MAX_ENTRIES = 4_096;
    static final int FIELD = 64;
    static final int MAX_DECOMPRESSED_BYTES = 2 * 1024 * 1024;
    static final int MAX_COMPRESSION_RATIO = 20;

    private static final int TAG = 16;
    private static final int IV = 12;
    private static final int MAX_PART = MAX_PACKET - HEADER - TAG;
    private static final byte[] SIGN_CTX =
        "LegendaryMod-v4-Challenge\0".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] HKDF_CTX =
        "LegendaryMod-v4-Session\0".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] ED_PREFIX = HexFormat.of().parseHex("302a300506032b6570032100");
    private static final Pattern MOD_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final SecureRandom RNG = new SecureRandom();

    record ModEntry(String id, String version, byte[] hash) {
        ModEntry {
            if (id == null || !MOD_ID.matcher(id).matches() || version == null
                || version.isEmpty() || version.length() > FIELD || hash == null
                || (hash.length != 0 && hash.length != 32)) {
                throw new IllegalArgumentException("Invalid mod entry");
            }
            hash = hash.clone();
        }

        @Override
        public byte[] hash() {
            return hash.clone();
        }
    }

    record Challenge(int keyId, int maxChunks, byte[] id, byte[] serverNonce, byte[] serverKey, int flags) {
        Challenge {
            id = id.clone();
            serverNonce = serverNonce.clone();
            serverKey = serverKey.clone();
        }
    }

    static List<byte[]> answer(
        byte[] wire, TrustAnchors anchors, String selfVersion, List<ModEntry> mods
    ) throws Exception {
        return answer(verifyChallenge(wire, anchors), selfVersion, mods);
    }

    static List<byte[]> answer(Challenge challenge, String selfVersion, List<ModEntry> mods) throws Exception {
        if (challenge == null) {
            throw new IOException("Missing verified challenge");
        }
        if ((challenge.flags() & 1) == 0) {
            throw new IOException("Server did not request mod inventory");
        }

        byte[] plaintext = serialize(selfVersion, mods);
        if (plaintext.length > MAX_DECOMPRESSED_BYTES) {
            throw new IOException("Report exceeds server decompression limit");
        }
        byte[] compressed = compress(plaintext);
        if (plaintext.length > (long) compressed.length * MAX_COMPRESSION_RATIO) {
            throw new IOException("Report compression ratio exceeds server limit of 20:1");
        }
        if (compressed.length > MAX_PART * MAX_CHUNKS) {
            throw new IOException("Compressed report too large");
        }
        return encrypt(challenge, compressed);
    }

    static Challenge verifyChallenge(byte[] wire, TrustAnchors anchors) throws Exception {
        return verifyChallenge(wire, anchors, System.currentTimeMillis());
    }

    static Challenge verifyChallenge(byte[] wire, TrustAnchors anchors, long nowMillis) throws Exception {
        if (wire == null || wire.length != CHALLENGE_LENGTH) {
            throw new IOException("Challenge must be 159 bytes");
        }
        ByteBuffer buffer = ByteBuffer.wrap(wire).order(ByteOrder.BIG_ENDIAN);
        int version = buffer.get() & 0xff;
        if (version != VERSION) {
            throw new IOException("Protocol mismatch: " + version);
        }

        int keyId = buffer.get() & 0xff;
        int maxChunks = buffer.get() & 0xff;
        if (maxChunks < 1 || maxChunks > MAX_CHUNKS) {
            throw new IOException("Invalid maxChunks");
        }

        byte[] challengeId = new byte[16];
        byte[] serverNonce = new byte[32];
        byte[] serverKey = new byte[32];
        byte[] signatureBytes = new byte[64];
        buffer.get(challengeId).get(serverNonce).get(serverKey);
        int flags = buffer.getInt();
        long timestamp = buffer.getLong();
        buffer.get(signatureBytes);

        if (timestamp < nowMillis - 30_000L || timestamp > nowMillis + 30_000L) {
            throw new IOException("Expired challenge or client/server clock skew");
        }

        PublicKey signingKey = KeyFactory.getInstance("Ed25519").generatePublic(
            new X509EncodedKeySpec(join(ED_PREFIX, anchors.keyFor(keyId)))
        );
        Signature verifier = Signature.getInstance("Ed25519");
        verifier.initVerify(signingKey);
        verifier.update(SIGN_CTX);
        verifier.update(wire, 0, SIGNED_LENGTH);
        if (!verifier.verify(signatureBytes)) {
            throw new GeneralSecurityException("Invalid server signature");
        }

        return new Challenge(keyId, maxChunks, challengeId, serverNonce, serverKey, flags);
    }

    static List<byte[]> encrypt(Challenge challenge, byte[] compressed) throws Exception {
        if (compressed == null || compressed.length == 0 || compressed.length > MAX_PART * MAX_CHUNKS) {
            throw new IOException("Payload size out of range");
        }
        KeyPair client = KeyPairGenerator.getInstance("X25519").generateKeyPair();
        byte[] clientNonce = new byte[32];
        RNG.nextBytes(clientNonce);

        int total = (compressed.length + MAX_PART - 1) / MAX_PART;
        List<byte[]> ivs = new ArrayList<>(total);
        for (int i = 0; i < total; i++) {
            byte[] iv = new byte[IV];
            RNG.nextBytes(iv);
            ivs.add(iv);
        }
        return encrypt(challenge, compressed, client, clientNonce, MAX_PART, ivs);
    }

    static List<byte[]> encrypt(
        Challenge challenge,
        byte[] compressed,
        KeyPair client,
        byte[] clientNonce,
        int partSize,
        List<byte[]> ivs
    ) throws Exception {
        if (compressed == null || compressed.length == 0 || compressed.length > MAX_PART * MAX_CHUNKS) {
            throw new IOException("Payload size out of range");
        }
        if (partSize < 1 || partSize > MAX_PART || clientNonce == null || clientNonce.length != 32) {
            throw new IOException("Invalid deterministic encryption parameters");
        }

        int total = (compressed.length + partSize - 1) / partSize;
        if (total < 1 || total > challenge.maxChunks() || total > MAX_CHUNKS || ivs.size() != total) {
            throw new IOException("Report exceeds server chunk allowance or IV count");
        }

        KeyAgreement agreement = KeyAgreement.getInstance("X25519");
        agreement.init(client.getPrivate());
        agreement.doPhase(rawPublic(challenge.serverKey()), true);
        byte[] shared = agreement.generateSecret();
        byte[] key = hkdf(
            shared,
            join(challenge.serverNonce(), clientNonce),
            join(HKDF_CTX, challenge.id(), new byte[] {(byte) challenge.keyId()}),
            32
        );

        try {
            byte[] clientPublic = rawPublic(client.getPublic());
            List<byte[]> packets = new ArrayList<>(total);
            for (int i = 0; i < total; i++) {
                byte[] iv = ivs.get(i);
                if (iv == null || iv.length != IV) {
                    throw new IOException("Each AES-GCM IV must be 12 bytes");
                }

                byte[] part = Arrays.copyOfRange(
                    compressed, i * partSize, Math.min(compressed.length, (i + 1) * partSize)
                );
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
                cipher.updateAAD(aad(challenge.keyId(), challenge.id(), i, total));
                byte[] encrypted = cipher.doFinal(part);

                ByteBuffer packet = ByteBuffer.allocate(HEADER + encrypted.length).order(ByteOrder.BIG_ENDIAN);
                packet.put((byte) VERSION).put((byte) challenge.keyId()).put(challenge.id())
                    .put(clientPublic).put(clientNonce).putShort((short) i).putShort((short) total)
                    .put(iv).put(encrypted);
                byte[] bytes = packet.array();
                if (bytes.length > MAX_PACKET) {
                    throw new IOException("Chunk overflow");
                }
                packets.add(bytes);
            }
            return List.copyOf(packets);
        } finally {
            Arrays.fill(shared, (byte) 0);
            Arrays.fill(key, (byte) 0);
        }
    }

    static byte[] aad(int keyId, byte[] id, int index, int total) {
        return ByteBuffer.allocate(22).order(ByteOrder.BIG_ENDIAN)
            .put((byte) VERSION).put((byte) keyId).put(id)
            .putShort((short) index).putShort((short) total).array();
    }

    static byte[] serialize(List<ModEntry> mods) throws IOException {
        return serialize("4.0.0", mods);
    }

    static byte[] serialize(String selfVersion, List<ModEntry> mods) throws IOException {
        if (mods == null || mods.size() > MAX_ENTRIES) {
            throw new IOException("Too many mods");
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            utf(out, selfVersion);
            out.writeShort(mods.size());
            for (ModEntry mod : mods) {
                utf(out, mod.id().toLowerCase(Locale.ROOT));
                utf(out, mod.version());
                byte[] hash = mod.hash();
                out.writeByte(hash.length);
                out.write(hash);
            }
        }
        return bytes.toByteArray();
    }

    static byte[] compress(byte[] input) throws IOException {
        Deflater deflater = new Deflater(Deflater.DEFAULT_COMPRESSION, false);
        deflater.setInput(input);
        deflater.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        try {
            while (!deflater.finished()) {
                int count = deflater.deflate(buffer);
                if (count <= 0 && deflater.needsInput()) {
                    throw new IOException("Zlib compression interrupted");
                }
                out.write(buffer, 0, count);
                if (out.size() > MAX_PART * MAX_CHUNKS) {
                    throw new IOException("Compressed payload too large");
                }
            }
        } finally {
            deflater.end();
        }
        return out.toByteArray();
    }

    static byte[] hkdf(byte[] ikm, byte[] salt, byte[] info, int length) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(salt, "HmacSHA256"));
        byte[] prk = mac.doFinal(ikm);
        mac.init(new SecretKeySpec(prk, "HmacSHA256"));

        byte[] output = new byte[length];
        byte[] previous = new byte[0];
        int offset = 0;
        int counter = 1;
        while (offset < length) {
            mac.reset();
            mac.update(previous);
            mac.update(info);
            mac.update((byte) counter++);
            previous = mac.doFinal();
            int copy = Math.min(previous.length, length - offset);
            System.arraycopy(previous, 0, output, offset, copy);
            offset += copy;
        }
        Arrays.fill(prk, (byte) 0);
        Arrays.fill(previous, (byte) 0);
        return output;
    }

    static PublicKey rawPublic(byte[] raw) throws GeneralSecurityException {
        if (raw == null || raw.length != 32) {
            throw new GeneralSecurityException("X25519 key length");
        }
        byte[] reversed = raw.clone();
        reverse(reversed);
        return KeyFactory.getInstance("X25519").generatePublic(
            new XECPublicKeySpec(NamedParameterSpec.X25519, new BigInteger(1, reversed))
        );
    }

    static byte[] rawPublic(PublicKey key) {
        BigInteger u = ((XECPublicKey) key).getU();
        byte[] bigEndian = u.toByteArray();
        byte[] raw = new byte[32];
        for (int i = 0; i < Math.min(32, bigEndian.length); i++) {
            raw[i] = bigEndian[bigEndian.length - 1 - i];
        }
        return raw;
    }

    private static void utf(DataOutputStream out, String value) throws IOException {
        if (value == null || value.isEmpty() || value.length() > FIELD) {
            throw new IOException("Invalid report field");
        }
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if (character < 32 || character == 127 || character == '§') {
                throw new IOException("Forbidden report character");
            }
        }
        out.writeUTF(value);
    }

    private static void reverse(byte[] bytes) {
        for (int i = 0, j = bytes.length - 1; i < j; i++, j--) {
            byte temp = bytes[i];
            bytes[i] = bytes[j];
            bytes[j] = temp;
        }
    }

    private static byte[] join(byte[]... arrays) {
        int length = 0;
        for (byte[] array : arrays) {
            length += array.length;
        }
        byte[] result = new byte[length];
        int offset = 0;
        for (byte[] array : arrays) {
            System.arraycopy(array, 0, result, offset, array.length);
            offset += array.length;
        }
        return result;
    }
}
