package com.legendary.fabric;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
final class TrustAnchors {
 private final Map<Integer,byte[]> keys; private final Set<Integer> revoked;
 private TrustAnchors(Map<Integer,byte[]> k,Set<Integer> r){keys=Map.copyOf(k);revoked=Set.copyOf(r);}
 static TrustAnchors load(Path p)throws IOException{
  if(Files.notExists(p)){Files.createDirectories(p.getParent());Files.writeString(p,"# Public keys from /legendary exportkey only. Never put private keys here.\n# keyId:base64-raw-ed25519-public-key\n# revoked:keyId\n");throw new IOException("Created trust anchor template: "+p+"; paste the line from /legendary exportkey.");}
  Map<Integer,byte[]> k=new HashMap<>();Set<Integer> r=new HashSet<>();List<String> lines=Files.readAllLines(p);
  for(int n=1;n<=lines.size();n++){String s=lines.get(n-1).trim();if(s.isEmpty()||s.startsWith("#"))continue;
   if(s.startsWith("revoked:")){r.add(id(s.substring(8),n));continue;}
   int x=s.indexOf(':');if(x<1||x==s.length()-1)throw new IOException("Invalid trust anchor line "+n);
   int id=id(s.substring(0,x),n);byte[] raw;try{raw=Base64.getDecoder().decode(s.substring(x+1).trim());}catch(IllegalArgumentException e){throw new IOException("Invalid Base64 at line "+n,e);}
   if(raw.length!=32)throw new IOException("Ed25519 key must be 32 bytes at line "+n);if(k.putIfAbsent(id,raw)!=null)throw new IOException("Duplicate keyId "+id);
  }return new TrustAnchors(k,r);
 }
 byte[] keyFor(int id)throws IOException{if(revoked.contains(id))throw new IOException("Server keyId "+id+" revoked");byte[] b=keys.get(id);if(b==null)throw new IOException("No trusted key for keyId "+id);return b.clone();}
 private static int id(String s,int n)throws IOException{try{int v=Integer.parseInt(s.trim());if(v<0||v>255)throw new NumberFormatException();return v;}catch(NumberFormatException e){throw new IOException("Invalid keyId at line "+n,e);}}
}
