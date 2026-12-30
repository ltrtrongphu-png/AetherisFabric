package com.aetheris.fabric;

import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Raw v4 payload wrapper. The Identifier/channel IDs and the byte content are deliberately
 * identical to the Paper transport: legendary:challenge and legendary:report.
 */
public record AetherisPayload(Type<AetherisPayload> type, byte[] data) implements CustomPacketPayload {
    public static final int MAX_REPORT_BYTES = 24_576;
    public static final int CHALLENGE_BYTES = 159;

    public static final Type<AetherisPayload> CHALLENGE_TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("legendary", "challenge"));
    public static final Type<AetherisPayload> REPORT_TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("legendary", "report"));

    public static final StreamCodec<RegistryFriendlyByteBuf, AetherisPayload> CHALLENGE_CODEC =
            codec(CHALLENGE_TYPE, CHALLENGE_BYTES);
    public static final StreamCodec<RegistryFriendlyByteBuf, AetherisPayload> REPORT_CODEC =
            codec(REPORT_TYPE, MAX_REPORT_BYTES);

    public AetherisPayload {
        if (type == null || data == null) {
            throw new IllegalArgumentException("Payload type/data cannot be null");
        }
        int max = type.equals(CHALLENGE_TYPE) ? CHALLENGE_BYTES : MAX_REPORT_BYTES;
        if (data.length > max) {
            throw new IllegalArgumentException("Payload exceeds " + max + " bytes");
        }
        data = data.clone();
    }

    @Override
    public byte[] data() {
        return data.clone();
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return type;
    }

    private static StreamCodec<RegistryFriendlyByteBuf, AetherisPayload> codec(
            Type<AetherisPayload> type, int maxBytes) {
        return StreamCodec.of((buffer, payload) -> {
            byte[] bytes = payload.data;
            if (bytes.length > maxBytes) {
                throw new EncoderException("Aetheris payload exceeds " + maxBytes + " bytes");
            }
            buffer.writeBytes(bytes);
        }, buffer -> {
            int length = buffer.readableBytes();
            if (length > maxBytes || (type.equals(CHALLENGE_TYPE) && length != CHALLENGE_BYTES)) {
                throw new DecoderException("Invalid Aetheris payload length: " + length);
            }
            byte[] bytes = new byte[length];
            buffer.readBytes(bytes);
            return new AetherisPayload(type, bytes);
        });
    }
}
