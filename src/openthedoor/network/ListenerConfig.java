package openthedoor.network;

import java.net.*;
import java.util.*;

public record ListenerConfig(String id,String name,String description,Transport transport,String host,int port,
                             int timeoutSeconds,int maxConnections,int maxBytes,boolean echo,String route,List<MockRoute> mocks,
                             int fallback,String mockDir,String certificate,String tlsVersion) {
    public ListenerConfig {
        Objects.requireNonNull(transport);
        name=name.strip();
        if(!UUID.fromString(id).toString().equals(id) || name.isBlank() || name.length()>80 ||
                name.chars().anyMatch(Character::isISOControl) || description.length()>1024 ||
                !literal(host) || port<0 || port>65535 || timeoutSeconds<1 || timeoutSeconds>3600 ||
                maxConnections<1 || maxConnections>512 || maxBytes<1 || maxBytes>10485760 ||
                !MockRoute.validPath(route) || mocks.size()>16 || fallback<200 || fallback>599 ||
                !Set.of("AUTO","TLSv1.2","TLSv1.3").contains(tlsVersion) ||
                mockDir.length()>2048 || certificate.length()>2048)throw new IllegalArgumentException("CONFIG");
        mocks=List.copyOf(mocks);
        var paths=new HashSet<String>();
        int size=0;
        for(var m:mocks){
            int length=m.body().length;
            if(!paths.add(m.method()+" "+m.path()) || length>maxBytes || (size+=length)>1048576)
                throw new IllegalArgumentException("MOCK");
        }
    }
    private static boolean literal(String host){
        if(!host.matches("(?:[0-9]{1,3}\\.){3}[0-9]{1,3}|[0-9a-fA-F:]{2,45}") ||
                !(host.contains(".") || host.contains(":")))return false;
        if(host.contains(".")){
            for(String part:host.split("\\."))
                if(Integer.parseInt(part)>255 || part.length()>1 && part.charAt(0)=='0')return false;
        }
        try{return !InetAddress.getByName(host).isMulticastAddress();}
        catch(UnknownHostException e){return false;}
    }
    public static ListenerConfig local(Transport transport,int port){
        return new ListenerConfig(UUID.randomUUID().toString(),transport+" "+port,"",transport,"127.0.0.1",
                port,60,64,1048576,true,"/ws",List.of(),404,"","","AUTO");
    }
    private static final String NOVA="OpenTheDoor · Nova DEMO";
    public static ListenerConfig novaDemo(){
        return novaDemo(UUID.randomUUID().toString());
    }
    private static ListenerConfig novaDemo(String id){
        return new ListenerConfig(id,NOVA,NOVA,Transport.TCP,"127.0.0.1",
                0,60,1,1048576,false,"/ws",List.of(),404,"","","AUTO");
    }
    /** A role label for this exact template, never a statement about the origin of individual messages. */
    public boolean isNovaDemo(){
        return NOVA.equals(name) && NOVA.equals(description) && equals(novaDemo(id));
    }
    public ListenerConfig copy(String newName){
        return new ListenerConfig(UUID.randomUUID().toString(),newName,description,transport,host,port,timeoutSeconds,
                maxConnections,maxBytes,echo,route,mocks,fallback,mockDir,certificate,tlsVersion);
    }
}
