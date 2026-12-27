package com.legendary.fabric.network;

import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public record ChallengePayload(byte[] data) implements CustomPayload {
    public static final Id<ChallengePayload> ID =
            new Id<>(Identifier.of("legendary", "challenge"));

    public static final PacketCodec<RegistryByteBuf, ChallengePayload> CODEC = PacketCodec.of(
            (payload, buffer) -> buffer.writeBytes(payload.data),
            buffer -> {
                int length = buffer.readableBytes();
                if (length != 159) {
                    throw new DecoderException("Legendary v4 challenge must be exactly 159 bytes.");
                }
                byte[] data = new byte[length];
                buffer.readBytes(data);
                return new ChallengePayload(data);
            });

    public ChallengePayload {
        if (data == null || data.length != 159) {
            throw new IllegalArgumentException("Challenge payload must be exactly 159 bytes.");
        }
        data = data.clone();
    }

    @Override
    public byte[] data() {
        return data.clone();
    }

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
