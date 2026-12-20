package org.echoreborn.display.core.home;

import org.junit.Test;
import static org.junit.Assert.*;
import org.echoreborn.display.core.util.Json;
import java.util.*;
import java.io.IOException;

public class TuyaCloudTest {
    private static final String ID="example_test_client", KEY="example_test_secret";
    private static Object lamp(String id,String name,boolean on){
        return Json.o("id",id,"name",name,"online",true,"category","dj",
                "status",Json.a(Json.o("code","switch_led","value",on)));
    }
    @Test public void signedTokenRequestMatchesIndependentFixture()throws Exception{
        assertEquals("1A07DD289EF1FF17C27485E165FB6C8E7F4405A043F90AC8EDB0FACF76B8D594",
                TuyaCloud.signature(ID,KEY,"","1650000000000","/v1.0/token?grant_type=1",null));
    }
    @Test public void onlyTrustedEndpointsAndIds(){
        assertThrows(IllegalArgumentException.class,()->new TuyaCloud("https://example.org",ID,KEY,"example"));
        assertThrows(IllegalArgumentException.class,()->new TuyaCloud(TuyaCloud.WEST,ID,KEY,"../other"));
    }
    @Test public void ambiguousNamesAndMalformedRecords(){
        SmartLifeLights s=SmartLifeLights.fromDevices(Json.a(null,Json.o("id","missing","category","dj"),
                lamp("1","Salón",false),lamp("2","Salon",true),lamp("3","Test room",true)));
        assertNull(s.find("salon"));
        assertNull(s.find("room"));
        assertEquals("3",s.find("test room").id);
    }
    @Test public void rejectsApiErrors(){
        TuyaCloud cloud=new TuyaCloud(TuyaCloud.WEST,ID,KEY,"example",(url,h,b)->Json.write(Json.o("success",false)));
        assertThrows(IOException.class,cloud::read);
    }
    @Test public void readCommandAndVerify()throws Exception{
        int[] n={0};
        TuyaCloud c=new TuyaCloud(TuyaCloud.CENTRAL,ID,KEY,"example",(url,h,b)->{
            assertTrue(url.startsWith(TuyaCloud.CENTRAL+"/v1.0/"));
            assertEquals(64,h.get("sign").length());
            Object result;
            if(n[0]==0){
                assertFalse(h.containsKey("access_token"));
                result=Json.o("access_token","sample_token","expire_time",7200);
            }else{
                assertEquals("sample_token",h.get("access_token"));
                if(n[0]==2){
                    assertTrue(url.endsWith("/devices/bulb/commands"));
                    assertEquals(Json.o("commands",Json.a(Json.o("code","switch_led","value",true))),Json.parse(b));
                    result=true;
                }else{
                    assertTrue(url.endsWith("/users/example/devices?page_no=1&page_size=50"));
                    result=Json.a(lamp("bulb","Lamp",n[0]>=3));
                }
            }
            n[0]++;
            return Json.write(Json.o("success",true,"result",result));
        });
        SmartLifeLights before=c.read();
        assertTrue(before.confirmed("bulb",false));
        assertTrue(c.switchPower(before,"bulb",true).confirmed("bulb",true));
        assertEquals(4,n[0]);
    }
}
