package com.legendary.fabric;
import org.junit.jupiter.api.Test;
import java.util.HexFormat;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
class ProtocolV4Test {
 @Test void aadIsExactly22Bytes(){byte[] id=HexFormat.of().parseHex("000102030405060708090a0b0c0d0e0f");assertEquals("0401000102030405060708090a0b0c0d0e0f00020004",HexFormat.of().formatHex(ProtocolV4.aad(1,id,2,4)));}
 @Test void hkdfMatchesRfc5869CaseOne()throws Exception{byte[] ikm=HexFormat.of().parseHex("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b");byte[] salt=HexFormat.of().parseHex("000102030405060708090a0b0c");byte[] info=HexFormat.of().parseHex("f0f1f2f3f4f5f6f7f8f9");assertEquals("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865",HexFormat.of().formatHex(ProtocolV4.hkdf(ikm,salt,info,42)));}
 @Test void reportUsesPaperModifiedUtfLayout()throws Exception{byte[] b=ProtocolV4.serialize(List.of(new ProtocolV4.ModEntry("fabric-api","0.119.4+1.21.4",new byte[32])));assertEquals(0,b[0]);assertEquals(5,b[1]);assertTrue(b.length>40);}
 @Test void compressionProducesZlibStream()throws Exception{byte[] b=ProtocolV4.compress("Legendary protocol v4".getBytes(java.nio.charset.StandardCharsets.UTF_8));assertEquals(0x78,b[0]&255);}
}
