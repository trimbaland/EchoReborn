package org.echoreborn.display.core.home;

import org.echoreborn.display.core.util.Json;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.HttpsURLConnection;
import java.io.*;
import java.net.URL;
import java.security.MessageDigest;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** One household project. All calls run on a single worker. Never log the responses or credentials. */
public final class TuyaCloud {
    public static final String CENTRAL="https://openapi.tuyaeu.com", WEST="https://openapi-weaz.tuyaeu.com";
    private final String base,client,secret,uid;
    private String token="";
    private long expiry;
    private final Transport transport;
    public interface Transport {
        String request(String url,Map<String,String> headers,String body) throws Exception;
    }
    public TuyaCloud(String endpoint,String id,String key,String user) {
        this(endpoint,id,key,user,TuyaCloud::https);
    }
    TuyaCloud(String endpoint,String id,String key,String user,Transport transport) {
        if(!(CENTRAL.equals(endpoint)||WEST.equals(endpoint)) || !id.matches("[a-zA-Z0-9_-]{8,80}") ||
           !user.matches("[a-zA-Z0-9_-]{4,100}") || !key.matches("[!-~]{12,128}"))
            throw new IllegalArgumentException("Check the data centre, access ID, secret and UID");
        this.base=endpoint;client=id;secret=key;uid=user;this.transport=transport;
    }
    private static String hex(byte[] data) {
        StringBuilder s=new StringBuilder();
        for(byte b:data)s.append(Character.forDigit((b>>>4)&15,16)).append(Character.forDigit(b&15,16));
        return s.toString();
    }
    static String signature(String client,String secret,String token,String time,String path,String body) throws Exception {
        String hash=hex(MessageDigest.getInstance("SHA-256").digest((body==null?"":body).getBytes(UTF_8)));
        String msg=client+token+time+(body==null?"GET":"POST")+"\n"+hash+"\n\n"+path;
        Mac mac=Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(UTF_8),"HmacSHA256"));
        return hex(mac.doFinal(msg.getBytes(UTF_8))).toUpperCase(Locale.ROOT);
    }
    private static String https(String url,Map<String,String> headers,String body) throws Exception {
        HttpsURLConnection c=(HttpsURLConnection)new URL(url).openConnection();
        try {
            c.setInstanceFollowRedirects(false);c.setUseCaches(false);
            c.setConnectTimeout(3500);c.setReadTimeout(4500);
            for(Map.Entry<String,String> e:headers.entrySet())c.setRequestProperty(e.getKey(),e.getValue());
            if(body!=null){
                byte[] b=body.getBytes(UTF_8);
                c.setRequestMethod("POST");c.setDoOutput(true);c.setFixedLengthStreamingMode(b.length);
                c.setRequestProperty("Content-Type","application/json");
                try(OutputStream out=c.getOutputStream()){out.write(b);}
            }
            if(c.getResponseCode()!=200)throw new IOException();
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buf=new byte[4096];int n;
                while((n=in.read(buf))!=-1){if(out.size()+n>524288)throw new IOException();out.write(buf,0,n);}
                return out.toString("UTF-8");
            }
        }finally{c.disconnect();}
    }
    private Object call(String path,String body,boolean auth) throws Exception {
        if(Thread.currentThread().isInterrupted())throw new InterruptedException();
        if(!auth && (token.isEmpty()||System.currentTimeMillis()>=expiry)){
            Object result=call("/v1.0/token?grant_type=1",null,true);
            String next=Json.str(Json.path(result,"access_token"));
            Object ttl=Json.path(result,"expire_time");
            if(next==null||!next.matches("[A-Za-z0-9._-]{8,512}")||!(ttl instanceof Number))throw new IOException();
            token=next;expiry=System.currentTimeMillis()+1000L*Math.max(0,Math.min(7200,((Number)ttl).intValue())-60);
        }
        String time=Long.toString(System.currentTimeMillis());
        Map<String,String> headers=new HashMap<>();
        headers.put("client_id",client);headers.put("t",time);headers.put("sign_method","HMAC-SHA256");
        headers.put("sign",signature(client,secret,auth?"":token,time,path,body));
        if(!auth)headers.put("access_token",token);
        Object response=Json.parse(transport.request(base+path,headers,body));
        if(!Boolean.TRUE.equals(Json.path(response,"success"))){
            token="";throw new IOException("Tuya rejected request");
        }
        return Json.path(response,"result");
    }
    public SmartLifeLights read() throws Exception {
        List<Object> devices=new ArrayList<>();
        for(int page=1;page<=6;page++){
            List<Object> batch=Json.arr(call("/v1.0/users/"+uid+"/devices?page_no="+page+"&page_size=50",null,false));
            if(batch==null||devices.size()+batch.size()>256)throw new IOException();
            devices.addAll(batch);
            if(batch.size()<50)return SmartLifeLights.fromDevices(devices);
        }
        throw new IOException();
    }
    public SmartLifeLights switchPower(SmartLifeLights before,String id,boolean on) throws Exception {
        String body=before.powerBody(id,on);
        if(!Boolean.TRUE.equals(call("/v1.0/devices/"+before.device(id)+"/commands",body,false)))throw new IOException();
        Thread.sleep(450);
        SmartLifeLights after=read();
        if(!after.confirmed(id,on)){Thread.sleep(850);after=read();}
        return after;
    }
}
