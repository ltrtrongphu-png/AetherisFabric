package com.legendary.fabric;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.Arrays;
import java.util.Objects;

public record ChallengePayload(byte[] bytes) implements CustomPacketPayload {
    public static final Type<ChallengePayload> TYPE = PayloadTypes.create("challenge");

    public static final StreamCodec<RegistryFriendlyByteBuf, ChallengePayload> CODEC = StreamCodec.of(
        (buffer, payload) -> buffer.writeBytes(payload.bytes()),
        buffer -> {
            if (buffer.readableBytes() != ProtocolV4.CHALLENGE_LENGTH) {
                throw new IllegalArgumentException("Legendary challenge must be exactly 159 bytes");
            }
            byte[] bytes = new byte[ProtocolV4.CHALLENGE_LENGTH];
            buffer.readBytes(bytes);
            return new ChallengePayload(bytes);
        }
    );

    public ChallengePayload {
        Objects.requireNonNull(bytes, "bytes");
        if (bytes.length != ProtocolV4.CHALLENGE_LENGTH) {
            throw new IllegalArgumentException("Legendary challenge must be exactly 159 bytes");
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
