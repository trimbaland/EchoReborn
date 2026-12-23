package org.echoreborn.display.core.home;

import org.echoreborn.display.core.util.Json;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;

import static java.nio.charset.StandardCharsets.UTF_8;

/** Finds Tapo devices on the home network. Only runs when asked; never in the background. */
public final class TapoDiscovery {
    public enum Status { READY, NEEDS_SWITCH, OLD_FIRMWARE, UNSUPPORTED }
    public static final class Found {
        public final String ip,id,model,type; public final int port; public final Status status;
        Found(String ip,String id,String model,String type,int port,Status status){this.ip=ip;this.id=id;this.model=model;this.type=type;this.port=port;this.status=status;}
    }
    static final int PORT=20002;
    private static final byte[] SHORT_QUERY={2,0,0,1,0,0,0,0,0,0,0,0,0x46,0x3c,(byte)0xb5,(byte)0xd3};
    private TapoDiscovery(){}

    /** The longer probe recent firmware expects: a header, a checksum and a throwaway public key. */
    static byte[] query(String publicKeyPem,int serial){
        byte[] json=Json.write(Json.o("params",Json.o("rsa_key",publicKeyPem))).getBytes(UTF_8);
        ByteBuffer b=ByteBuffer.allocate(16+json.length);
        b.put((byte)2).put((byte)0).putShort((short)1).putShort((short)json.length).put((byte)17).put((byte)0).putInt(serial).putInt(0x5A6B7C8D).put(json);
        CRC32 crc=new CRC32();crc.update(b.array());
        b.putInt(12,(int)crc.getValue());
        return b.array();
    }
    private static byte[] query(){
        try{
            KeyPairGenerator g=KeyPairGenerator.getInstance("RSA");g.initialize(2048);
            String pem="-----BEGIN PUBLIC KEY-----\n"+java.util.Base64.getMimeEncoder(64,new byte[]{'\n'}).encodeToString(g.generateKeyPair().getPublic().getEncoded())+"\n-----END PUBLIC KEY-----\n";
            return query(pem,new SecureRandom().nextInt());
        }catch(java.security.NoSuchAlgorithmException e){return SHORT_QUERY;}
    }

    /** Reads one reply; null when it is not a Tapo light, plug or switch. */
    static Found parse(byte[] data,int length,String from){
        if(length<18)return null;
        Object r;
        try{r=Json.path(Json.parse(new String(data,16,length-16,UTF_8).trim()),"result");}catch(RuntimeException e){return null;}
        String type=Json.str(Json.path(r,"device_type")),id=Json.str(Json.path(r,"device_id")),model=Json.str(Json.path(r,"device_model"));
        if(type==null||id==null||!type.matches("SMART\\.(TAPO|KASA)(BULB|PLUG|SWITCH)"))return null;
        Object scheme=Json.path(r,"mgt_encrypt_schm"),port=Json.path(scheme,"http_port");
        String login=Json.str(Json.path(scheme,"encrypt_type"));
        if(login==null||login.isEmpty())login=Json.str(Json.path(r,"encrypt_info","sym_schm"));
        Status s="TPAP".equals(login)?Status.NEEDS_SWITCH:"AES".equals(login)?Status.OLD_FIRMWARE
                :"KLAP".equals(login)&&!Boolean.TRUE.equals(Json.path(scheme,"is_support_https"))?Status.READY:Status.UNSUPPORTED;
        int p=port instanceof Number&&((Number)port).intValue()>0?((Number)port).intValue():80;
        return new Found(from,id,model==null?"Tapo":model,type,p,s);
    }

    /** Broadcasts first; if the router blocks that, asks each address on this network once. */
    public static List<Found> search(int millis) throws IOException {
        Map<String,Found> found=new LinkedHashMap<>();
        byte[] query=query();
        List<InetAddress> broadcast=new ArrayList<>(),each=new ArrayList<>();
        broadcast.add(InetAddress.getByName("255.255.255.255"));
        for(NetworkInterface n:Collections.list(NetworkInterface.getNetworkInterfaces())){
            if(!n.isUp()||n.isLoopback())continue;
            for(InterfaceAddress a:n.getInterfaceAddresses()){
                if(!(a.getAddress() instanceof Inet4Address)||!a.getAddress().isSiteLocalAddress())continue;
                if(a.getBroadcast()!=null)broadcast.add(a.getBroadcast());
                byte[] ip=a.getAddress().getAddress();
                for(int i=1;i<255;i++){ip[3]=(byte)i;each.add(InetAddress.getByAddress(ip.clone()));}
            }
        }
        try(DatagramSocket socket=new DatagramSocket()){
            socket.setBroadcast(true);
            for(int round=0;round<3;round++){send(socket,query,broadcast);send(socket,SHORT_QUERY,broadcast);listen(socket,millis/4,found);}
            if(found.isEmpty()&&each.size()<=1016)send(socket,query,each);
            listen(socket,millis/4,found);
        }
        return new ArrayList<>(found.values());
    }
    private static void send(DatagramSocket s,byte[] q,List<InetAddress> to){
        for(InetAddress a:to)try{s.send(new DatagramPacket(q,q.length,a,PORT));}catch(IOException ignored){/* unreachable address */}
    }
    private static void listen(DatagramSocket s,int millis,Map<String,Found> found) throws IOException {
        byte[] b=new byte[4096];long end=System.nanoTime()+millis*1_000_000L;
        while(found.size()<64){
            long left=(end-System.nanoTime())/1_000_000;if(left<=0)return;
            s.setSoTimeout((int)left);DatagramPacket p=new DatagramPacket(b,b.length);
            try{s.receive(p);}catch(SocketTimeoutException e){return;}
            Found f=parse(b,p.getLength(),p.getAddress().getHostAddress());
            if(f!=null)found.put(f.id,f);
        }
    }
}
