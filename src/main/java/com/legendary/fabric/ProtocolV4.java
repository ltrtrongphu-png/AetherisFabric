package com.legendary.fabric;
import javax.crypto.*;
import javax.crypto.spec.*;
import java.io.*;
import java.math.BigInteger;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.XECPublicKey;
import java.security.spec.*;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.Deflater;

final class ProtocolV4 {
 static final int VERSION=4, CHALLENGE_LENGTH=159, SIGNED_LENGTH=95, HEADER=98, MAX_PACKET=24576, MAX_CHUNKS=16, MAX_ENTRIES=4096, FIELD=64;
 private static final int TAG=16, IV=12, MAX_PART=MAX_PACKET-HEADER-TAG;
 private static final byte[] SIGN_CTX="LegendaryMod-v4-Challenge\0".getBytes(StandardCharsets.US_ASCII), HKDF_CTX="LegendaryMod-v4-Session\0".getBytes(StandardCharsets.US_ASCII);
 private static final byte[] ED_PREFIX=HexFormat.of().parseHex("302a300506032b6570032100");
 private static final Pattern MOD_ID=Pattern.compile("[A-Za-z0-9_-]{1,64}");
 private static final SecureRandom RNG=new SecureRandom();
 record ModEntry(String id,String version,byte[] hash){
  ModEntry{if(id==null||!MOD_ID.matcher(id).matches()||version==null||version.isEmpty()||version.length()>FIELD||hash==null||(hash.length!=0&&hash.length!=32))throw new IllegalArgumentException("Invalid mod entry");hash=hash.clone();}
  @Override public byte[] hash(){return hash.clone();}
 }
 record Challenge(int keyId,int maxChunks,byte[] id,byte[] serverNonce,byte[] serverKey,int flags){
  Challenge{id=id.clone();serverNonce=serverNonce.clone();serverKey=serverKey.clone();}
 }
 static List<byte[]> answer(byte[] wire,TrustAnchors anchors,List<ModEntry> mods)throws Exception{
  Challenge c=verifyChallenge(wire,anchors);if((c.flags()&1)==0)throw new IOException("Server did not request mod inventory");
  byte[] compressed=compress(serialize(mods));if(compressed.length>MAX_PART*MAX_CHUNKS)throw new IOException("Compressed report too large");
  return encrypt(c,compressed);
 }
 static Challenge verifyChallenge(byte[] wire,TrustAnchors anchors)throws Exception{
  if(wire==null||wire.length!=CHALLENGE_LENGTH)throw new IOException("Challenge must be 159 bytes");
  ByteBuffer b=ByteBuffer.wrap(wire).order(ByteOrder.BIG_ENDIAN);int v=b.get()&255;if(v!=VERSION)throw new IOException("Protocol mismatch: "+v);
  int keyId=b.get()&255,max=b.get()&255;if(max<1||max>MAX_CHUNKS)throw new IOException("Invalid maxChunks");
  byte[] id=new byte[16],nonce=new byte[32],ephemeral=new byte[32],sig=new byte[64];b.get(id).get(nonce).get(ephemeral);int flags=b.getInt();long timestamp=b.getLong();b.get(sig);
  if(Math.abs(System.currentTimeMillis()-timestamp)>30000L)throw new IOException("Expired challenge or client/server clock skew");
  PublicKey key=KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(join(ED_PREFIX,anchors.keyFor(keyId))));
  Signature verifier=Signature.getInstance("Ed25519");verifier.initVerify(key);verifier.update(SIGN_CTX);verifier.update(wire,0,SIGNED_LENGTH);
  if(!verifier.verify(sig))throw new GeneralSecurityException("Invalid server signature");
  return new Challenge(keyId,max,id,nonce,ephemeral,flags);
 }
 static List<byte[]> encrypt(Challenge c,byte[] compressed)throws Exception{
  if(compressed.length==0||compressed.length>MAX_PART*MAX_CHUNKS)throw new IOException("Payload size out of range");
  KeyPair client=KeyPairGenerator.getInstance("X25519").generateKeyPair();byte[] clientNonce=new byte[32];RNG.nextBytes(clientNonce);
  KeyAgreement ka=KeyAgreement.getInstance("X25519");ka.init(client.getPrivate());ka.doPhase(rawPublic(c.serverKey()),true);byte[] shared=ka.generateSecret();
  byte[] key=hkdf(shared,join(c.serverNonce(),clientNonce),join(HKDF_CTX,c.id(),new byte[]{(byte)c.keyId()}),32);
  byte[] clientPub=rawPublic(client.getPublic());int total=(compressed.length+MAX_PART-1)/MAX_PART;
  if(total<1||total>c.maxChunks()||total>MAX_CHUNKS)throw new IOException("Report exceeds server chunk allowance");
  List<byte[]> packets=new ArrayList<>(total);
  for(int i=0;i<total;i++){byte[] part=Arrays.copyOfRange(compressed,i*MAX_PART,Math.min(compressed.length,(i+1)*MAX_PART));byte[] iv=new byte[IV];RNG.nextBytes(iv);
   Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));cipher.updateAAD(aad(c.keyId(),c.id(),i,total));byte[] encrypted=cipher.doFinal(part);
   ByteBuffer out=ByteBuffer.allocate(HEADER+encrypted.length).order(ByteOrder.BIG_ENDIAN);out.put((byte)VERSION).put((byte)c.keyId()).put(c.id()).put(clientPub).put(clientNonce).putShort((short)i).putShort((short)total).put(iv).put(encrypted);
   byte[] packet=out.array();if(packet.length>MAX_PACKET)throw new IOException("Chunk overflow");packets.add(packet);
  }Arrays.fill(shared,(byte)0);Arrays.fill(key,(byte)0);return List.copyOf(packets);
 }
 static byte[] aad(int keyId,byte[] id,int index,int total){return ByteBuffer.allocate(22).order(ByteOrder.BIG_ENDIAN).put((byte)VERSION).put((byte)keyId).put(id).putShort((short)index).putShort((short)total).array();}
 static byte[] serialize(List<ModEntry> mods)throws IOException{
  if(mods==null||mods.size()>MAX_ENTRIES)throw new IOException("Too many mods");ByteArrayOutputStream bytes=new ByteArrayOutputStream();
  try(DataOutputStream out=new DataOutputStream(bytes)){utf(out,"4.0.0");out.writeShort(mods.size());for(ModEntry m:mods){utf(out,m.id().toLowerCase(Locale.ROOT));utf(out,m.version());byte[] h=m.hash();out.writeByte(h.length);out.write(h);}}return bytes.toByteArray();
 }
 static byte[] compress(byte[] input)throws IOException{
  Deflater d=new Deflater(Deflater.DEFAULT_COMPRESSION,false);d.setInput(input);d.finish();ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[8192];
  try{while(!d.finished()){int n=d.deflate(buf);if(n<=0&&d.needsInput())throw new IOException("Zlib compression interrupted");out.write(buf,0,n);if(out.size()>MAX_PART*MAX_CHUNKS)throw new IOException("Compressed payload too large");}}finally{d.end();}return out.toByteArray();
 }
 static byte[] hkdf(byte[] ikm,byte[] salt,byte[] info,int len)throws GeneralSecurityException{
  Mac m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(salt,"HmacSHA256"));byte[] prk=m.doFinal(ikm);m.init(new SecretKeySpec(prk,"HmacSHA256"));
  byte[] out=new byte[len],prev=new byte[0];int off=0,counter=1;while(off<len){m.reset();m.update(prev);m.update(info);m.update((byte)counter++);prev=m.doFinal();int n=Math.min(prev.length,len-off);System.arraycopy(prev,0,out,off,n);off+=n;}Arrays.fill(prk,(byte)0);Arrays.fill(prev,(byte)0);return out;
 }
 static PublicKey rawPublic(byte[] raw)throws GeneralSecurityException{if(raw.length!=32)throw new GeneralSecurityException("X25519 key length");byte[] rev=raw.clone();reverse(rev);return KeyFactory.getInstance("X25519").generatePublic(new XECPublicKeySpec(NamedParameterSpec.X25519,new BigInteger(1,rev)));}
 static byte[] rawPublic(PublicKey key){BigInteger u=((XECPublicKey)key).getU();byte[] be=u.toByteArray(),raw=new byte[32];for(int i=0;i<Math.min(32,be.length);i++)raw[i]=be[be.length-1-i];return raw;}
 private static void utf(DataOutputStream out,String s)throws IOException{if(s==null||s.isEmpty()||s.length()>FIELD)throw new IOException("Invalid report field");for(int i=0;i<s.length();i++){char c=s.charAt(i);if(c<32||c==127||c=='§')throw new IOException("Forbidden report character");}out.writeUTF(s);}
 private static void reverse(byte[] a){for(int i=0,j=a.length-1;i<j;i++,j--){byte t=a[i];a[i]=a[j];a[j]=t;}}
 private static byte[] join(byte[]... a){int n=0;for(byte[] x:a)n+=x.length;byte[] r=new byte[n];int p=0;for(byte[] x:a){System.arraycopy(x,0,r,p,x.length);p+=x.length;}return r;}
}
