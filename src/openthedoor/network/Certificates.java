package openthedoor.network;

import javax.naming.ldap.LdapName;
import javax.net.ssl.*;
import java.io.*;
import java.net.Socket;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.*;
import java.security.cert.CertificateException;
import java.security.cert.CertificateExpiredException;
import java.security.cert.CertificateNotYetValidException;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Isolated TLS identities. Callers own password buffers and must clear them after the last operation. */
public final class Certificates {
    private Certificates() {}

    public record Info(String name,String type,long created,long expires,String names,String state,String sha256) {}

    private static final int MAX_CONTAINER=1<<20;
    private static final String SERVER_AUTH="1.3.6.1.5.5.7.3.1";

    /** Generate a unique local identity in a new encrypted PKCS#12. Never overwrite an existing identity. */
    public static Info generate(Path file,String name,char[] password) throws Exception {
        Path output=destination(file);
        if(name==null || name.isBlank() || name.length()>80 || !printable(name) ||
                password==null || password.length<8 || password.length>256)
            throw new IllegalArgumentException("Invalid certificate parameters");
        for(char c:password)if(c<32 || c>126)throw new IllegalArgumentException("Invalid password format");
        KeyPairGenerator generator=KeyPairGenerator.getInstance("RSA");
        generator.initialize(3072);
        var keys=generator.generateKeyPair();
        Instant now=Instant.now();
        var leaf=LoopbackCertificate.issue(keys,name.strip(),now.minusSeconds(300),now.plus(90,ChronoUnit.DAYS));
        leaf.checkValidity();
        var store=KeyStore.getInstance("PKCS12");
        store.load(null,null);
        store.setKeyEntry("server",keys.getPrivate(),password,new X509Certificate[]{leaf});
        Path stage=Files.createTempFile(output.getParent(),".otd-identity-",".p12");
        try {
            try(var out=Files.newOutputStream(stage,StandardOpenOption.WRITE,NOFOLLOW_LINKS)){
                store.store(out,password);
            }
            Info info=inspect(stage,password);
            if(!"VALID".equals(info.state()))throw new CertificateException("Certificate creation failed");
            Files.move(stage,output);
            return info;
        } finally {Files.deleteIfExists(stage);}
    }

    /** Display validity even for an expired identity. A failed password or invalid container is an error. */
    public static Info inspect(Path file,char[] password) throws Exception {
        var identity=read(file,password);
        var leaf=identity.chain()[0];
        String state="VALID";
        try { identity.validate(); }
        catch(CertificateExpiredException e){ state="EXPIRED"; }
        catch(CertificateNotYetValidException e){ state="NOT_YET_VALID"; }
        catch(GeneralSecurityException e){ state="INVALID"; }
        String name=identity.alias();
        for(var part:new LdapName(leaf.getSubjectX500Principal().getName()).getRdns()){
            if("CN".equalsIgnoreCase(part.getType()) && part.getValue() instanceof String cn){ name=cn; break; }
        }
        var fingerprint=MessageDigest.getInstance("SHA-256").digest(leaf.getEncoded());
        return new Info(clean(name,128),"PKCS12 / X.509 / "+leaf.getPublicKey().getAlgorithm(),
                leaf.getNotBefore().getTime(),leaf.getNotAfter().getTime(),names(leaf),state,
                HexFormat.of().formatHex(fingerprint));
    }

    /** Binary DER certificate only. The destination cannot be an existing file or link. */
    public static void export(Path file,char[] password,Path publicOutput) throws Exception {
        var out=destination(publicOutput);
        byte[] der=read(file,password).chain()[0].getEncoded();
        Files.write(out,der,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE,NOFOLLOW_LINKS);
    }

    public static SSLContext server(Path file,char[] password) throws Exception {
        var identity=read(file,password);
        identity.validate();
        // Keep the key manager scoped to the one private entry chosen for this server.
        var keys=KeyStore.getInstance("PKCS12");
        keys.load(null,null);
        keys.setKeyEntry("server",identity.key(),password,identity.chain());
        var factory=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        factory.init(keys,password);
        var context=SSLContext.getInstance("TLS");
        context.init(factory.getKeyManagers(),null,null);
        return context;
    }

    /**
     * A separate context for the built-in local client. The selected certificate is the
     * only permitted leaf. Standard JSSE checks still run with the original socket or engine.
     * HttpClient uses HTTPS endpoint identification. Direct sockets must enable it as well.
     */
    public static SSLContext client(Path file,char[] password) throws Exception {
        var identity=read(file,password);
        identity.validate();
        var chain=identity.chain();
        var trust=KeyStore.getInstance("PKCS12");
        trust.load(null,null);
        trust.setCertificateEntry("anchor",chain[chain.length-1]);
        var factory=TrustManagerFactory.getInstance("PKIX");
        factory.init(trust);
        var manager=Arrays.stream(factory.getTrustManagers()).filter(X509ExtendedTrustManager.class::isInstance)
                .map(X509ExtendedTrustManager.class::cast).findFirst().orElseThrow(KeyStoreException::new);
        var context=SSLContext.getInstance("TLS");
        context.init(null,new TrustManager[]{new SelectedLeaf(manager,chain)},null);
        return context;
    }

    private record Identity(String alias,PrivateKey key,X509Certificate[] chain) {
        void validate() throws GeneralSecurityException {
            for(int i=0;i<chain.length;i++){
                var cert=chain[i];
                cert.checkValidity();
                var alg=cert.getSigAlgName().toUpperCase(Locale.ROOT).replace("-","");
                if(alg.startsWith("MD") || alg.startsWith("SHA1") || cert.hasUnsupportedCriticalExtension())
                    throw new CertificateException("Unsupported certificate algorithm or extension");
                if(i>0 && (cert.getBasicConstraints()<i-1 ||
                        cert.getKeyUsage()!=null && !cert.getKeyUsage()[5]))
                    throw new CertificateException("Invalid issuer constraints");
                if(i+1<chain.length){
                    if(!chain[i+1].getSubjectX500Principal().equals(cert.getIssuerX500Principal()))
                        throw new CertificateException("Invalid issuer");
                    cert.verify(chain[i+1].getPublicKey());
                }else if(cert.getIssuerX500Principal().equals(cert.getSubjectX500Principal())){
                    cert.verify(cert.getPublicKey());
                }
            }
            var leaf=chain[0];
            var usage=leaf.getExtendedKeyUsage();
            if(leaf.getBasicConstraints()>=0 || leaf.getKeyUsage()!=null&&!leaf.getKeyUsage()[0] ||
                    usage!=null&&!usage.contains(SERVER_AUTH) || names(leaf).isEmpty())
                throw new CertificateException("A server leaf with DNS or IP subject alternative names is required");
            String algorithm=switch(leaf.getPublicKey()){
                case RSAPublicKey rsa when rsa.getModulus().bitLength()>=2048 -> "SHA256withRSA";
                case ECPublicKey ec when ec.getParams().getCurve().getField().getFieldSize()>=256 -> "SHA256withECDSA";
                default -> throw new CertificateException("Unsupported server key");
            };
            // A container can pair an unrelated certificate and private key of the same type.
            byte[] challenge=new byte[32];
            new SecureRandom().nextBytes(challenge);
            var signature=Signature.getInstance(algorithm);
            signature.initSign(key);
            signature.update(challenge);
            byte[] proof=signature.sign();
            signature.initVerify(leaf);
            signature.update(challenge);
            try {
                if(!signature.verify(proof))throw new InvalidKeyException("Server key mismatch");
            } catch(SignatureException mismatch){
                throw new InvalidKeyException("Server key mismatch",mismatch);
            }
        }
    }

    private static Identity read(Path file,char[] password) throws Exception {
        if(password==null || password.length==0 || password.length>1024)
            throw new IllegalArgumentException("A password is required");
        Path input=local(file);
        if(!Files.isRegularFile(input,NOFOLLOW_LINKS) || Files.size(input)>MAX_CONTAINER)
            throw new IOException("Invalid PKCS12 file");
        var store=KeyStore.getInstance("PKCS12");
        try(var stream=Files.newInputStream(input,NOFOLLOW_LINKS)){
            byte[] contents=stream.readNBytes(MAX_CONTAINER+1);
            try {
                if(contents.length<2 || contents[0]!=0x30 || contents.length>MAX_CONTAINER)
                    throw new IOException("Invalid PKCS12 file");
                store.load(new ByteArrayInputStream(contents),password);
            } finally {Arrays.fill(contents,(byte)0);}
        }
        String alias=null;
        for(var it=store.aliases();it.hasMoreElements();){
            var name=it.nextElement();
            if(store.isKeyEntry(name)){
                if(alias!=null)throw new KeyStoreException("Multiple private entries");
                alias=name;
            }
        }
        if(alias==null || !(store.getKey(alias,password) instanceof PrivateKey key))
            throw new KeyStoreException("A private server key is required");
        var entries=store.getCertificateChain(alias);
        if(entries==null || entries.length<1 || entries.length>10)
            throw new CertificateException("Invalid certificate chain");
        return new Identity(alias,key,Arrays.copyOf(entries,entries.length,X509Certificate[].class));
    }

    private static String names(X509Certificate certificate) throws CertificateException {
        var entries=certificate.getSubjectAlternativeNames();
        if(entries==null)return "";
        StringJoiner names=new StringJoiner(", ");
        for(var entry:entries){
            if((Integer.valueOf(2).equals(entry.get(0)) || Integer.valueOf(7).equals(entry.get(0)))
                    && entry.get(1) instanceof String name && !name.isBlank()){
                names.add(clean(name,255));
                if(names.length()>1500){ names.add("…"); break; }
            }
        }
        return names.toString();
    }

    private static boolean printable(String text){
        return text.codePoints().noneMatch(c->Character.isISOControl(c)||Character.getType(c)==Character.FORMAT
                || Character.getType(c)==Character.LINE_SEPARATOR||Character.getType(c)==Character.PARAGRAPH_SEPARATOR);
    }

    private static String clean(String text,int max){
        if(!printable(text))return "—";
        return text.length()<=max ? text:text.substring(0,max)+"…";
    }

    private static Path destination(Path file) throws IOException {
        var target=local(file);
        if(Files.exists(target,NOFOLLOW_LINKS))throw new FileAlreadyExistsException("Choose a new file");
        return target;
    }

    private static Path local(Path file) throws IOException {
        Path target=file.toAbsolutePath().normalize();
        if(target.getParent()==null || target.toString().startsWith("\\\\") || target.toString().startsWith("//"))
            throw new IOException("Local files only");
        Path path=target.getRoot();
        for(Path child:target){
            path=path.resolve(child);
            if(path.equals(target) && Files.notExists(path,NOFOLLOW_LINKS))break;
            var attributes=Files.readAttributes(path,BasicFileAttributes.class,NOFOLLOW_LINKS);
            if(attributes.isOther() || attributes.isSymbolicLink())
                throw new IOException("Links and special paths are not supported");
        }
        return target;
    }

    private static final class SelectedLeaf extends X509ExtendedTrustManager {
        private final X509ExtendedTrustManager delegate;
        private final X509Certificate[] selected;
        SelectedLeaf(X509ExtendedTrustManager delegate,X509Certificate[] selected){
            this.delegate=delegate;
            this.selected=selected.clone();
        }
        private void verifyLeaf(X509Certificate[] presented) throws CertificateException {
            if(presented==null || presented.length==0 || !selected[0].equals(presented[0]))
                throw new CertificateException("Different server certificate");
            // A directly trusted leaf is a trust anchor. Check its dates explicitly too.
            for(var certificate:selected)certificate.checkValidity();
        }
        @Override public void checkServerTrusted(X509Certificate[] c,String type,Socket socket) throws CertificateException {
            verifyLeaf(c); delegate.checkServerTrusted(c,type,socket);
        }
        @Override public void checkServerTrusted(X509Certificate[] c,String type,SSLEngine engine) throws CertificateException {
            verifyLeaf(c); delegate.checkServerTrusted(c,type,engine);
        }
        @Override public void checkServerTrusted(X509Certificate[] c,String type) throws CertificateException {
            verifyLeaf(c); delegate.checkServerTrusted(c,type);
        }
        @Override public void checkClientTrusted(X509Certificate[] c,String type,Socket socket) throws CertificateException {
            delegate.checkClientTrusted(c,type,socket);
        }
        @Override public void checkClientTrusted(X509Certificate[] c,String type,SSLEngine engine) throws CertificateException {
            delegate.checkClientTrusted(c,type,engine);
        }
        @Override public void checkClientTrusted(X509Certificate[] c,String type) throws CertificateException {
            delegate.checkClientTrusted(c,type);
        }
        @Override public X509Certificate[] getAcceptedIssuers(){return delegate.getAcceptedIssuers();}
    }
}
