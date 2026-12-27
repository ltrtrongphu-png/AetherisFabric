package com.legendary.fabric;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import java.util.Arrays;
public record ChallengePayload(byte[] bytes) implements CustomPacketPayload {
 public static final Type<ChallengePayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("legendary","challenge"));
 public static final StreamCodec<RegistryFriendlyByteBuf,ChallengePayload> CODEC = StreamCodec.of(
  (buf,p)->buf.writeBytes(p.bytes()), buf->{byte[] b=new byte[buf.readableBytes()];buf.readBytes(b);return new ChallengePayload(b);});
 public ChallengePayload { bytes=Arrays.copyOf(bytes,bytes.length); }
 @Override public byte[] bytes(){return Arrays.copyOf(bytes,bytes.length);}
 @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
