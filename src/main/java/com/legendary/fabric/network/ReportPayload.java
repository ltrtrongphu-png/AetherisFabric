package com.legendary.fabric.network;

import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public record ReportPayload(byte[] data) implements CustomPayload {
    public static final Id<ReportPayload> ID =
            new Id<>(Identifier.of("legendary", "report"));

    public static final PacketCodec<RegistryByteBuf, ReportPayload> CODEC = PacketCodec.of(
            (payload, buffer) -> buffer.writeBytes(payload.data),
            buffer -> {
                int length = buffer.readableBytes();
                if (length < 114 || length > 24_576) {
                    throw new DecoderException("Legendary v4 report chunk has an invalid length.");
                }
                byte[] data = new byte[length];
                buffer.readBytes(data);
                return new ReportPayload(data);
            });

    public ReportPayload {
        if (data == null || data.length < 114 || data.length > 24_576) {
            throw new IllegalArgumentException("Report chunk length is outside protocol limits.");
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
