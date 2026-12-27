package com.legendary.fabric;
import net.fabricmc.loader.api.*;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
final class ModScanner {
 static List<ProtocolV4.ModEntry> scan()throws Exception{
  List<ProtocolV4.ModEntry> out=new ArrayList<>();
  for(ModContainer m:FabricLoader.getInstance().getAllMods()){
   String id=m.getMetadata().getId(),version=m.getMetadata().getVersion().getFriendlyString().replaceAll("[\\p{Cntrl}§]","_");
   if(version.isEmpty())version="unknown";if(version.length()>64)version=version.substring(0,64);
   out.add(new ProtocolV4.ModEntry(id,version,hash(m)));
  }
  out.sort(Comparator.comparing(ProtocolV4.ModEntry::id));if(out.size()>4096)throw new IOException("Mod inventory exceeds protocol limit");return List.copyOf(out);
 }
 private static byte[] hash(ModContainer m){
  try{MessageDigest d=MessageDigest.getInstance("SHA-256");for(Path p:m.getOrigin().getPaths())if(Files.isRegularFile(p)){try(InputStream in=Files.newInputStream(p)){byte[] b=new byte[16384];int n;while((n=in.read(b))!=-1)d.update(b,0,n);}return d.digest();}}catch(Exception ignored){}return new byte[0];
 }
}
