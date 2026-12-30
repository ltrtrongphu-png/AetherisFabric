package com.aetheris.fabric;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.Arrays;

/**
 * Transport envelopes for the legacy v4 channels. The payload body is the original v4 byte sequence:
 * no additional length prefix or envelope header is written into the body.
 */
public final class ProtocolPayloads {
    private ProtocolPayloads() { }

    public record Challenge(byte[] bytes) implements CustomPacketPayload {
        public static final Type<Challenge> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath("legendary", "challenge"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Challenge> CODEC =
                StreamCodec.of(ProtocolPayloads::writeChallenge, ProtocolPayloads::readChallenge);

        public Challenge {
            if (bytes == null || bytes.length != 159) throw new IllegalArgumentException("v4 challenge must be 159 bytes");
            bytes = bytes.clone();
        }
        @Override public byte[] bytes() { return bytes.clone(); }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Report(byte[] bytes) implements CustomPacketPayload {
        public static final Type<Report> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath("legendary", "report"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Report> CODEC =
                StreamCodec.of(ProtocolPayloads::writeReport, ProtocolPayloads::readReport);

        public Report {
            if (bytes == null || bytes.length < 114 || bytes.length > 24_576)
                throw new IllegalArgumentException("v4 report packet size outside supported bounds");
            bytes = bytes.clone();
        }
        @Override public byte[] bytes() { return bytes.clone(); }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    private static void writeChallenge(RegistryFriendlyByteBuf buf, Challenge payload) {
        buf.writeBytes(payload.bytes);
    }
    private static Challenge readChallenge(RegistryFriendlyByteBuf buf) {
        if (buf.readableBytes() != 159) throw new IllegalArgumentException("invalid v4 challenge length");
        byte[] data = new byte[buf.readableBytes()];
        buf.readBytes(data);
        return new Challenge(data);
    }
    private static void writeReport(RegistryFriendlyByteBuf buf, Report payload) {
        buf.writeBytes(payload.bytes);
    }
    private static Report readReport(RegistryFriendlyByteBuf buf) {
        int length = buf.readableBytes();
        if (length < 114 || length > 24_576) throw new IllegalArgumentException("invalid v4 report length");
        byte[] data = new byte[length];
        buf.readBytes(data);
        return new Report(data);
    }

    public static void registerTypes() {
        net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.clientboundPlay().register(Challenge.TYPE, Challenge.CODEC);
        net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.serverboundPlay().register(Report.TYPE, Report.CODEC);
    }
}
