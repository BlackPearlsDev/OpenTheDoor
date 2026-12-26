package openthedoor.network;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.*;
import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(45)
final class CertificatesTest {
    @TempDir static Path temp;
    private static Path file;
    private static Certificates.Info info;
    private static final char[] PASSWORD="Only-In-Tests9".toCharArray();

    @BeforeAll static void setup() throws Exception {
        file=temp.resolve("first.p12");
        info=Certificates.generate(file,"Démo, local",PASSWORD);
    }

    private static KeyStore read(Path file) throws Exception {
        var store=KeyStore.getInstance("PKCS12");
        try(var in=Files.newInputStream(file)){ store.load(in,PASSWORD); }
        return store;
    }

    private static Path write(String name,KeyStore store) throws Exception {
        Path output=temp.resolve(name+".p12");
        try(var out=Files.newOutputStream(output)){store.store(out,PASSWORD);}
        return output;
    }

    private static KeyPair pair() throws GeneralSecurityException {
        var generator=KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    @Test void newKeysPublicDerAndNoSystemTrustChanges() throws Exception {
        var original=javax.net.ssl.SSLContext.getDefault();
        var trust=System.getProperty("javax.net.ssl.trustStore");
        var second=Certificates.generate(temp.resolve("second.p12"),"Second",PASSWORD);
        assertNotEquals(info.sha256(),second.sha256());
        assertEquals(info,Certificates.inspect(file,PASSWORD));
        assertEquals("Démo, local",info.name());
        assertEquals("VALID",info.state());
        assertTrue(info.names().contains("localhost"));
        assertTrue(info.names().contains("127.0.0.1"));
        assertTrue(info.created()<=System.currentTimeMillis());
        assertTrue(info.expires()>System.currentTimeMillis());
        assertFalse(info.toString().contains(new String(PASSWORD)));
        var exported=temp.resolve("server.cer");
        Certificates.export(file,PASSWORD,exported);
        byte[] publicDer=Files.readAllBytes(exported);
        var cert=(X509Certificate)CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(publicDer));
        assertArrayEquals(cert.getEncoded(),publicDer);
        assertEquals(read(file).getCertificate("server"),cert);
        assertEquals(info.sha256(),HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(publicDer)));
        cert.checkValidity();
        cert.verify(cert.getPublicKey());
        assertEquals(-1,cert.getBasicConstraints());
        assertEquals(List.of("1.3.6.1.5.5.7.3.1"),cert.getExtendedKeyUsage());
        assertEquals(3,cert.getSubjectAlternativeNames().size());
        Certificates.client(file,PASSWORD);
        Certificates.server(file,PASSWORD);
        assertSame(original,javax.net.ssl.SSLContext.getDefault());
        assertEquals(trust,System.getProperty("javax.net.ssl.trustStore"));
    }

    @Test void refusesClobberLinksOversizeAndWrongPassword() throws Exception {
        var other=temp.resolve("inert.p12");
        Files.writeString(other,"unmodified");
        assertThrows(FileAlreadyExistsException.class,()->Certificates.generate(other,"new",PASSWORD));
        assertThrows(FileAlreadyExistsException.class,()->Certificates.export(file,PASSWORD,other));
        assertEquals("unmodified",Files.readString(other));
        assertThrows(IOException.class,()->Certificates.inspect(other,PASSWORD));
        assertThrows(IOException.class,()->Certificates.inspect(file,"Wrong-Key-31".toCharArray()));
        assertThrows(IllegalArgumentException.class,()->Certificates.generate(temp.resolve("bad.p12"),"invalid\nname",PASSWORD));
        assertThrows(IllegalArgumentException.class,()->Certificates.generate(temp.resolve("bad.p12"),"invalid",new char[0]));
        Files.write(other,new byte[(1<<20)+1]);
        assertThrows(IOException.class,()->Certificates.inspect(other,PASSWORD));
        var link=temp.resolve("link.p12");
        try {
            Files.createSymbolicLink(link,file);
        } catch(UnsupportedOperationException|FileSystemException unavailable) {
            // Windows without developer mode lacks symlink privileges.
            return;
        }
        assertThrows(IOException.class,()->Certificates.server(link,PASSWORD));
    }

    @Test void expiredAndFutureIdentitiesStayInspectableButCannotStartOrBeTrusted() throws Exception {
        var keys=pair();
        var now=Instant.now();
        for(int offset:new int[]{-2,1}){
            var start=now.plus(Duration.ofDays(offset));
            var leaf=LoopbackCertificate.issue(keys,"dated",start,start.plus(Duration.ofDays(1)));
            var store=KeyStore.getInstance("PKCS12");
            store.load(null,null);
            store.setKeyEntry("dated",keys.getPrivate(),PASSWORD,new X509Certificate[]{leaf});
            var source=write("dates"+offset,store);
            assertEquals(offset<0?"EXPIRED":"NOT_YET_VALID",Certificates.inspect(source,PASSWORD).state());
            assertThrows(CertificateException.class,()->Certificates.server(source,PASSWORD));
            assertThrows(CertificateException.class,()->Certificates.client(source,PASSWORD));
        }
    }

    @Test void rejectsAmbiguousMissingAndUnrelatedKeys() throws Exception {
        var known=read(file);
        var cert=(X509Certificate)known.getCertificate("server");
        var store=KeyStore.getInstance("PKCS12");
        store.load(null,null);
        store.setCertificateEntry("public",cert);
        var publicOnly=write("public",store);
        assertThrows(KeyStoreException.class,()->Certificates.server(publicOnly,PASSWORD));
        store.setKeyEntry("wrong",pair().getPrivate(),PASSWORD,new X509Certificate[]{cert});
        var wrong=write("wrong",store);
        assertEquals("INVALID",Certificates.inspect(wrong,PASSWORD).state());
        assertThrows(InvalidKeyException.class,()->Certificates.server(wrong,PASSWORD));
        store.setKeyEntry("second",known.getKey("server",PASSWORD),PASSWORD,new X509Certificate[]{cert});
        var ambiguous=write("ambiguous",store);
        assertThrows(KeyStoreException.class,()->Certificates.server(ambiguous,PASSWORD));
    }
}
