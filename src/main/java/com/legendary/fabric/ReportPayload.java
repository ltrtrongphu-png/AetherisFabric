package com.legendary.fabric;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import java.util.Arrays;
public record ReportPayload(byte[] bytes) implements CustomPacketPayload {
 public static final Type<ReportPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("legendary","report"));
 public static final StreamCodec<RegistryFriendlyByteBuf,ReportPayload> CODEC = StreamCodec.of(
  (buf,p)->buf.writeBytes(p.bytes()), buf->{byte[] b=new byte[buf.readableBytes()];buf.readBytes(b);return new ReportPayload(b);});
 public ReportPayload { bytes=Arrays.copyOf(bytes,bytes.length); }
 @Override public byte[] bytes(){return Arrays.copyOf(bytes,bytes.length);}
 @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
