package openthedoor.network;

import javax.naming.ldap.Rdn;
import javax.security.auth.x500.X500Principal;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.security.*;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Locale;

import static java.nio.charset.StandardCharsets.US_ASCII;

/**
 * Fixed, end-entity X.509 profile for loopback. Only the DER envelope is assembled
 * here. The JDK generates the key, signs, parses and verifies the certificate.
 * No general-purpose CA, arbitrary SAN, private JDK API or external keytool.
 */
final class LoopbackCertificate {
    private LoopbackCertificate() {}

    static X509Certificate issue(KeyPair keys, String name, Instant from, Instant until)
            throws GeneralSecurityException {
        var serial=new BigInteger(158,new SecureRandom()).setBit(158);
        var principal=new X500Principal("CN="+Rdn.escapeValue(name)).getEncoded();
        byte[] algorithm=hex("300d06092a864886f70d01010b0500"); // sha256WithRSAEncryption + NULL
        byte[] names=sequence(
                der(0x82,"localhost".getBytes(US_ASCII)),
                der(0x87,new byte[]{127,0,0,1}),
                der(0x87,hex("00000000000000000000000000000001")));
        byte[] extensions=sequence(
                extension(19,true,sequence()),                 // basicConstraints, CA=false
                extension(15,true,hex("030205a0")),           // digitalSignature, keyEncipherment
                extension(37,false,hex("300a06082b06010505070301")), // id-kp-serverAuth
                extension(17,false,names));
        var tbs=sequence(
                hex("a003020102"),                            // v3
                der(0x02,serial.toByteArray()),algorithm,principal,
                sequence(date(from),date(until)),principal,
                keys.getPublic().getEncoded(),der(0xa3,extensions));
        var signer=Signature.getInstance("SHA256withRSA");
        signer.initSign(keys.getPrivate());
        signer.update(tbs);
        byte[] signed=sequence(tbs,algorithm,der(0x03,new byte[]{0},signer.sign()));
        var cert=(X509Certificate)CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(signed));
        cert.verify(keys.getPublic());
        return cert;
    }

    private static byte[] date(Instant time) {
        var utc=time.atOffset(ZoneOffset.UTC);
        boolean shortYear=utc.getYear()>=1950 && utc.getYear()<2050;
        var format=DateTimeFormatter.ofPattern(shortYear?"yyMMddHHmmss'Z'":"yyyyMMddHHmmss'Z'", Locale.ROOT);
        return der(shortYear ? 0x17:0x18,format.format(utc).getBytes(US_ASCII));
    }

    private static byte[] extension(int number,boolean critical,byte[] content) {
        // RFC 5280 extension identifiers 2.5.29.n
        return sequence(new byte[]{6,3,85,29,(byte)number},critical?hex("0101ff"):new byte[0],der(4,content));
    }

    private static byte[] hex(String s){ return HexFormat.of().parseHex(s); }
    private static byte[] sequence(byte[]... parts){ return der(0x30,parts); }

    private static byte[] der(int tag,byte[]... parts) {
        var b=new ByteArrayOutputStream();
        int len=0;
        for(var part:parts)len=Math.addExact(len,part.length);
        if(len>65535)throw new IllegalArgumentException("Certificate field too large");
        b.write(tag);
        if(len>255){ b.write(0x82); b.write(len>>>8); }
        else if(len>127)b.write(0x81);
        b.write(len);
        for(var part:parts)b.writeBytes(part);
        return b.toByteArray();
    }
}
