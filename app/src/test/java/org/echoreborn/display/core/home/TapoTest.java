package org.echoreborn.display.core.home;

import org.echoreborn.display.core.util.Json;
import org.junit.Test;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;

/** Expected values marked "reference" were produced by python-kasa 0.13.0, an independent implementation. */
public class TapoTest {
    private static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format("%02x",x));return s.toString();}
    private static byte[] range(int from){byte[] b=new byte[16];for(int i=0;i<16;i++)b[i]=(byte)(from+i);return b;}
    private static final byte[] ACCOUNT=TapoKlap.accountHash("user@example.com","Example-Pass1");

    /** Behaves like the device's side of the login and message protocol. */
    private static final class Device implements TapoKlap.Transport {
        boolean on,blocked,dropNext,ignoresCommand; int logins,commands; String lastRequest="",firstCipher="";
        byte[] mine,theirs=range(16),account=ACCOUNT; int next;
        private byte[] d(String tag,int n){return Arrays.copyOf(TapoKlap.digest("SHA-256",tag.getBytes(UTF_8),mine,theirs,account),n);}
        private byte[] aes(int mode,byte[] in,int seq)throws Exception{
            byte[] iv=Arrays.copyOf(d("iv",32),16);for(int i=0;i<4;i++)iv[12+i]=(byte)(seq>>>(24-8*i));
            Cipher c=Cipher.getInstance("AES/CBC/PKCS5Padding");c.init(mode,new SecretKeySpec(d("lsk",16),"AES"),new IvParameterSpec(iv));return c.doFinal(in);
        }
        @Override public TapoKlap.Reply post(String url,byte[] body,String cookie)throws IOException{
            try{
                assertTrue(url,url.startsWith("http://192.168.1.20:80/app/"));
                if(url.endsWith("/handshake1")){
                    if(blocked)return new TapoKlap.Reply(403,new byte[0],null);
                    logins++;mine=body;byte[] out=Arrays.copyOf(theirs,48);
                    System.arraycopy(TapoKlap.digest("SHA-256",mine,theirs,account),0,out,16,32);
                    return new TapoKlap.Reply(200,out,"TP_SESSIONID=ABC");
                }
                assertEquals("TP_SESSIONID=ABC",cookie);
                if(url.endsWith("/handshake2")){
                    assertArrayEquals(TapoKlap.digest("SHA-256",theirs,mine,account),body);
                    byte[] iv=d("iv",32);next=(iv[28]&255)<<24|(iv[29]&255)<<16|(iv[30]&255)<<8|(iv[31]&255);
                    return new TapoKlap.Reply(200,new byte[0],null);
                }
                if(dropNext){dropNext=false;return new TapoKlap.Reply(403,new byte[0],null);}
                int seq=++next;assertTrue(url.endsWith("request?seq="+seq));
                byte[] cipher=Arrays.copyOfRange(body,32,body.length);
                assertArrayEquals(TapoKlap.digest("SHA-256",d("ldk",28),new byte[]{(byte)(seq>>>24),(byte)(seq>>>16),(byte)(seq>>>8),(byte)seq},cipher),Arrays.copyOf(body,32));
                Object request=Json.parse(new String(aes(Cipher.DECRYPT_MODE,cipher,seq),UTF_8));
                lastRequest=Json.str(Json.path(request,"method"));
                Object result=null;
                if("set_device_info".equals(lastRequest)){commands++;if(!ignoresCommand)on=(Boolean)Json.path(request,"params","device_on");}
                else result=Json.o("device_id","80220000AABBCCDD","type","SMART.TAPOPLUG","model","P110","nickname",java.util.Base64.getEncoder().encodeToString("Cafetera ñ".getBytes(UTF_8)),"device_on",on);
                byte[] reply=aes(Cipher.ENCRYPT_MODE,Json.write(Json.o("error_code",0,"result",result)).getBytes(UTF_8),seq),out=new byte[32+reply.length];
                System.arraycopy(TapoKlap.digest("SHA-256",d("ldk",28),new byte[]{(byte)(seq>>>24),(byte)(seq>>>16),(byte)(seq>>>8),(byte)seq},reply),0,out,0,32);
                System.arraycopy(reply,0,out,32,reply.length);
                return new TapoKlap.Reply(200,out,null);
            }catch(IOException e){throw e;}catch(Exception e){throw new AssertionError(e);}
        }
    }
    private static TapoKlap link(Device d,byte[]... accounts){return new TapoKlap("192.168.1.20",80,Arrays.asList(accounts),d,new SecureRandom());}

    @Test public void loginHashesMatchReference(){
        assertEquals("6358467463922d4f3730f6c4489f915c78d9fd33fd5fbd0fd3322b723186aa10",hex(ACCOUNT));
        assertEquals("7245fa539e8ae9715f2d2a9ec2688604490a2ba73acb563b8198fe5828961387",hex(TapoKlap.digest("SHA-256",range(0),range(16),ACCOUNT)));
        assertEquals("b0e82f3675f561357e4fec02ab2cd02ea3028e170301934287a6c68818046a19",hex(TapoKlap.digest("SHA-256",range(16),range(0),ACCOUNT)));
    }
    @Test public void readsAndSwitchesWithReadback()throws Exception{
        Device d=new Device();TapoKlap t=link(d,ACCOUNT);
        LightPort.Light l=t.read();
        assertEquals("Cafetera ñ",l.name);assertTrue(l.plug);assertFalse(l.on());assertEquals("80220000AABBCCDD",l.id);
        assertTrue(t.set(true).on());assertTrue(d.on);assertEquals("one login serves many requests",1,d.logins);
        d.ignoresCommand=true;assertTrue("reports what the device says, not what was asked",t.set(false).on());
    }
    @Test public void droppedSessionLogsInAgainOnce()throws Exception{
        Device d=new Device();TapoKlap t=link(d,ACCOUNT);t.read();
        d.dropNext=true;assertTrue(t.set(true).on());assertEquals(2,d.logins);
    }
    @Test public void triesEachSpellingOfTheAccountThenSaysWhatIsWrong()throws Exception{
        byte[] wrong=TapoKlap.accountHash("User@Example.com","Example-Pass1");
        assertNotNull(link(new Device(),wrong,ACCOUNT).read());
        assertThrows(TapoKlap.LoginException.class,()->link(new Device(),wrong).read());
        Device d=new Device();d.blocked=true;
        assertThrows(TapoKlap.BlockedException.class,()->link(d,ACCOUNT).read());
    }
    @Test public void onlyPlainAddresses(){
        assertThrows(IllegalArgumentException.class,()->new TapoKlap("evil.example",80,Collections.emptyList()));
        assertThrows(IllegalArgumentException.class,()->new TapoKlap("192.168.1.2",0,Collections.emptyList()));
    }

    private static byte[] reply(String type,Object scheme){
        byte[] j=Json.write(Json.o("result",Json.o("device_id","abc123456","device_type",type,"device_model","L530E(EU)","ip","192.168.1.9","mgt_encrypt_schm",scheme),"error_code",0)).getBytes(UTF_8);
        byte[] b=new byte[16+j.length];System.arraycopy(j,0,b,16,j.length);return b;
    }
    private static TapoDiscovery.Status status(String type,String login,boolean https){
        byte[] b=reply(type,Json.o("is_support_https",https,"encrypt_type",login,"http_port",80,"lv",2));
        TapoDiscovery.Found f=TapoDiscovery.parse(b,b.length,"192.168.1.9");return f==null?null:f.status;
    }
    @Test public void discoverySeparatesReadyFromLockedDevices(){
        assertEquals(TapoDiscovery.Status.READY,status("SMART.TAPOBULB","KLAP",false));
        assertEquals(TapoDiscovery.Status.NEEDS_SWITCH,status("SMART.TAPOPLUG","TPAP",false));
        assertEquals(TapoDiscovery.Status.OLD_FIRMWARE,status("SMART.TAPOPLUG","AES",false));
        assertNull("cameras and hubs are not switches",status("SMART.IPCAMERA","AES",true));
        assertNull(TapoDiscovery.parse(new byte[40],40,"192.168.1.9"));assertNull(TapoDiscovery.parse(new byte[4],4,"192.168.1.9"));
    }
    @Test public void probeHeaderMatchesReferenceLayout(){
        byte[] q=TapoDiscovery.query("KEY",0x01020304);
        assertEquals("02000001",hex(Arrays.copyOf(q,4)));assertEquals(q.length-16,(q[4]&255)<<8|q[5]&255);
        assertEquals("110001020304",hex(Arrays.copyOfRange(q,6,12)));
        byte[] blank=q.clone();blank[12]=0x5A;blank[13]=0x6B;blank[14]=0x7C;blank[15]=(byte)0x8D;
        java.util.zip.CRC32 c=new java.util.zip.CRC32();c.update(blank);
        assertEquals(String.format("%08x",c.getValue()),hex(Arrays.copyOfRange(q,12,16)));
    }
}
