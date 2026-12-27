package com.legendary.fabric;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.*;
public final class LegendaryFabricClient implements ClientModInitializer {
 private static final ExecutorService WORKER=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"LegendaryFabric-Protocol");t.setDaemon(true);return t;});
 private volatile TrustAnchors anchors;private volatile List<ProtocolV4.ModEntry> modCache;
 @Override public void onInitializeClient(){
  Path p=FabricLoader.getInstance().getConfigDir().resolve("legendary-trustanchor.txt");
  try{anchors=TrustAnchors.load(p);}catch(Exception e){System.err.println("[LegendaryFabric] Trust anchor setup: "+e.getMessage());}
  PayloadTypeRegistry.playS2C().register(ChallengePayload.TYPE,ChallengePayload.CODEC);
  PayloadTypeRegistry.playC2S().register(ReportPayload.TYPE,ReportPayload.CODEC);
  ClientPlayNetworking.registerGlobalReceiver(ChallengePayload.TYPE,(payload,context)->{
   byte[] bytes=payload.bytes();Minecraft client=context.client();WORKER.submit(()->process(client,bytes));
  });
  System.out.println("[LegendaryFabric] Client initialized; protocol v4; MC 1.21.4-1.21.11.");
 }
 private void process(Minecraft client,byte[] challenge){
  try{TrustAnchors trust=anchors;if(trust==null)throw new IllegalStateException("Add server public key to config/legendary-trustanchor.txt");
   List<ProtocolV4.ModEntry> mods=modCache;if(mods==null){mods=ModScanner.scan();modCache=mods;}
   List<byte[]> packets=ProtocolV4.answer(challenge,trust,mods);
   client.execute(()->{if(client.getConnection()!=null)for(byte[] p:packets)ClientPlayNetworking.send(new ReportPayload(p));});
  }catch(Exception e){System.err.println("[LegendaryFabric] Challenge rejected; no report sent: "+e.getMessage());}
 }
}
