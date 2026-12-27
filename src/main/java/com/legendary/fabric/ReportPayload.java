package com.legendary.fabric;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.Arrays;
import java.util.Objects;

public record ReportPayload(byte[] bytes) implements CustomPacketPayload {
    private static final int MIN_PACKET_LENGTH = ProtocolV4.HEADER + 16;

    public static final Type<ReportPayload> TYPE = PayloadTypes.create("report");

    public static final StreamCodec<RegistryFriendlyByteBuf, ReportPayload> CODEC = StreamCodec.of(
        (buffer, payload) -> buffer.writeBytes(payload.bytes()),
        buffer -> {
            int length = buffer.readableBytes();
            if (length < MIN_PACKET_LENGTH || length > ProtocolV4.MAX_PACKET) {
                throw new IllegalArgumentException("Legendary report packet length is out of range");
            }
            byte[] bytes = new byte[length];
            buffer.readBytes(bytes);
            return new ReportPayload(bytes);
        }
    );

    public ReportPayload {
        Objects.requireNonNull(bytes, "bytes");
        if (bytes.length < MIN_PACKET_LENGTH || bytes.length > ProtocolV4.MAX_PACKET) {
            throw new IllegalArgumentException("Legendary report packet length is out of range");
        }
        bytes = Arrays.copyOf(bytes, bytes.length);
    }

    @Override
    public byte[] bytes() {
        return Arrays.copyOf(bytes, bytes.length);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
