package org.echoreborn.display.core.home;

import org.echoreborn.display.core.util.Json;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Talks to one Tapo bulb or plug directly over the home network, using the
 * local KLAP v2 login (two hash challenges, then AES-CBC messages with a
 * running counter). No cloud, hub or extra library. The TP-Link password is
 * never kept: only the one-way hash the device itself checks.
 */
public final class TapoKlap {
    /** The device answered but would not accept this account. */
    public static final class LoginException extends IOException { LoginException(){super("The Tapo e-mail or password was not accepted");} }
    /** Local control is switched off for this device in the Tapo app. */
    public static final class BlockedException extends IOException { BlockedException(){super("Third-Party Compatibility is off");} }

    public static final class Reply {
        public final int code; public final byte[] body; public final String cookie;
        public Reply(int code,byte[] body,String cookie){this.code=code;this.body=body;this.cookie=cookie;}
    }
    public interface Transport { Reply post(String url,byte[] body,String cookie) throws IOException; }

    private final String base;
    private final List<byte[]> accounts;
    private final Transport http;
    private final SecureRandom random;
    private byte[] key,ivBase,signature;
    private String cookie;
    private int sequence;

    public TapoKlap(String host,int port,List<byte[]> accounts){this(host,port,accounts,TapoKlap::post,new SecureRandom());}
    TapoKlap(String host,int port,List<byte[]> accounts,Transport http,SecureRandom random){
        if(!host.matches("[0-9.]{7,15}")||port<1||port>65535)throw new IllegalArgumentException("Invalid device address");
        base="http://"+host+":"+port+"/app/";this.accounts=accounts;this.http=http;this.random=random;
    }

    /** What the device compares against; the password cannot be recovered from it. */
    public static byte[] accountHash(String email,String password){
        return digest("SHA-256",digest("SHA-1",email.getBytes(UTF_8)),digest("SHA-1",password.getBytes(UTF_8)));
    }
    static byte[] digest(String algorithm,byte[]... parts){
        try{MessageDigest d=MessageDigest.getInstance(algorithm);for(byte[] p:parts)d.update(p);return d.digest();}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private static byte[] number(int n){return new byte[]{(byte)(n>>>24),(byte)(n>>>16),(byte)(n>>>8),(byte)n};}

    private static Reply post(String url,byte[] body,String cookie) throws IOException {
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        try{
            c.setRequestMethod("POST");c.setDoOutput(true);c.setUseCaches(false);c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(2500);c.setReadTimeout(4000);
            c.setRequestProperty("Content-Type","application/octet-stream");
            if(cookie!=null)c.setRequestProperty("Cookie",cookie);
            c.setFixedLengthStreamingMode(body.length);
            try(OutputStream out=c.getOutputStream()){out.write(body);}
            int code=c.getResponseCode();
            String session=null;
            List<String> set=c.getHeaderFields().get("Set-Cookie");
            if(set!=null)for(String s:set)if(s!=null&&s.startsWith("TP_SESSIONID="))session=s.split(";",2)[0];
            if(code!=200)return new Reply(code,new byte[0],session);
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] b=new byte[2048];int n;
                while((n=in.read(b))!=-1){if(out.size()+n>65536)throw new IOException("Response too large");out.write(b,0,n);}
                return new Reply(code,out.toByteArray(),session);
            }
        }finally{c.disconnect();}
    }

    private void login() throws IOException {
        key=null;cookie=null;
        byte[] mine=new byte[16];random.nextBytes(mine);
        Reply first=http.post(base+"handshake1",mine,null);
        if(first.code==403)throw new BlockedException();
        if(first.code!=200||first.body.length!=48)throw new IOException("Unexpected reply from device");
        byte[] theirs=Arrays.copyOf(first.body,16),proof=Arrays.copyOfRange(first.body,16,48),account=null;
        for(byte[] a:accounts)if(MessageDigest.isEqual(proof,digest("SHA-256",mine,theirs,a)))account=a;
        if(account==null)throw new LoginException();
        Reply second=http.post(base+"handshake2",digest("SHA-256",theirs,mine,account),first.cookie);
        if(second.code!=200)throw new IOException("Device refused the session");
        byte[] iv=digest("SHA-256","iv".getBytes(UTF_8),mine,theirs,account);
        ivBase=Arrays.copyOf(iv,12);
        sequence=(iv[28]&255)<<24|(iv[29]&255)<<16|(iv[30]&255)<<8|(iv[31]&255);
        signature=Arrays.copyOf(digest("SHA-256","ldk".getBytes(UTF_8),mine,theirs,account),28);
        cookie=first.cookie;
        key=Arrays.copyOf(digest("SHA-256","lsk".getBytes(UTF_8),mine,theirs,account),16);
    }
    private byte[] crypt(int mode,byte[] data,int offset,int length,int n) throws IOException {
        try{
            byte[] iv=Arrays.copyOf(ivBase,16);System.arraycopy(number(n),0,iv,12,4);
            Cipher c=Cipher.getInstance("AES/CBC/PKCS5Padding");
            c.init(mode,new SecretKeySpec(key,"AES"),new IvParameterSpec(iv));
            return c.doFinal(data,offset,length);
        }catch(java.security.GeneralSecurityException e){throw new IOException("Unreadable reply from device");}
    }
    private Object exchange(String request) throws IOException {
        if(key==null)login();
        int n=++sequence;
        byte[] secret=crypt(Cipher.ENCRYPT_MODE,request.getBytes(UTF_8),0,request.getBytes(UTF_8).length,n);
        byte[] sign=digest("SHA-256",signature,number(n),secret),body=new byte[32+secret.length];
        System.arraycopy(sign,0,body,0,32);System.arraycopy(secret,0,body,32,secret.length);
        Reply r=http.post(base+"request?seq="+n,body,cookie);
        if(r.code!=200||r.body.length<48)throw new IOException("Session expired");
        if(!MessageDigest.isEqual(Arrays.copyOf(r.body,32),digest("SHA-256",signature,number(n),Arrays.copyOfRange(r.body,32,r.body.length))))
            throw new IOException("Reply was not signed by the device");
        Object reply=Json.parse(new String(crypt(Cipher.DECRYPT_MODE,r.body,32,r.body.length-32,n),UTF_8));
        Object code=Json.path(reply,"error_code");
        if(!(code instanceof Number)||((Number)code).intValue()!=0)throw new IOException("Device error "+code);
        Object result=Json.path(reply,"result");
        return result==null?Json.o():result;
    }
    /** Requests state absolute values ("on"), so repeating one after a dropped session is safe. */
    private synchronized Object call(String method,Map<String,Object> params) throws IOException {
        Map<String,Object> m=Json.o("method",method,"request_time_milis",System.currentTimeMillis(),"terminal_uuid","echo-reborn");
        if(params!=null)m.put("params",params);
        try{return exchange(Json.write(m));}
        catch(LoginException|BlockedException e){key=null;throw e;}
        catch(IOException|RuntimeException first){
            // A dropped session or a device that needed a moment: log in again, once.
            key=null;
            try{Thread.sleep(250);}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException("Cancelled");}
            try{return exchange(Json.write(m));}
            catch(IOException again){key=null;throw again;}
            catch(RuntimeException again){key=null;throw new IOException("Unreadable reply from device");}
        }
    }

    /** Current name and state, or null when the device has no plain on/off control. */
    public LightPort.Light read() throws IOException {
        Object info=call("get_device_info",null);
        String id=Json.str(Json.path(info,"device_id")),type=Json.str(Json.path(info,"type"));
        Object on=Json.path(info,"device_on");
        if(id==null||!id.matches("[A-Za-z0-9_-]{8,80}")||type==null||!(on instanceof Boolean))return null;
        return new LightPort.Light(id,name(info),(Boolean)on?"on":"off",!type.contains("BULB")&&!type.contains("LIGHT"),"Tapo");
    }
    private static String name(Object info){
        String n=Json.str(Json.path(info,"nickname")),model=Json.str(Json.path(info,"model"));
        if(n!=null&&!n.isEmpty())try{n=new String(java.util.Base64.getDecoder().decode(n),UTF_8).trim();}catch(IllegalArgumentException ignored){/* older firmware: plain text */}
        if(n==null||n.isEmpty())n=model==null||model.isEmpty()?"Tapo":"Tapo "+model;
        return n.length()>100?n.substring(0,100):n;
    }
    /** Switches the device and returns the state it reports afterwards. */
    public LightPort.Light set(boolean on) throws IOException {
        call("set_device_info",Json.o("device_on",on));
        return read();
    }
}
