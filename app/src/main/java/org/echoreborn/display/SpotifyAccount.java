package org.echoreborn.display;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import org.echoreborn.display.core.music.SpotifyProtocol;
import org.echoreborn.display.core.util.Json;
import java.io.*;
import javax.net.ssl.HttpsURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;

/** Native, small Spotify Web API client. Explicit device selection avoids playing in the wrong room.
 * A Spotify Connect device is the audio engine; this class never launches it during playback. */
final class SpotifyAccount {
    interface Done {void complete(String error);}
    private final Context context;
    private final SharedPreferences prefs;
    private final PrivateTokenVault vault=new PrivateTokenVault("echo_spotify_pkce_v1");
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor(r->new Thread(r,"spotify-account"));
    private final Runnable redraw;
    private volatile boolean closed;
    private volatile String clientId,deviceId;
    private String access="",refresh="";
    private long expiry, retryAt; // io thread only
    private volatile boolean connected, busy;
    private String status="";
    private List<SpotifyProtocol.Item> recent=Collections.emptyList(),playlists=Collections.emptyList(),search=Collections.emptyList();
    private List<SpotifyProtocol.Device> devices=Collections.emptyList();
    private long libraryAt;
    private volatile int generation;
    SpotifyAccount(Context c,Runnable redraw){
        context=c.getApplicationContext();this.redraw=redraw;
        prefs=context.getSharedPreferences("spotify_oauth_v1",Context.MODE_PRIVATE);
        clientId=prefs.getString("client","");
        deviceId=prefs.getString("device","");
        connected=prefs.contains("tokens")&&SpotifyProtocol.clientId(clientId);
    }
    boolean connected(){return connected;}
    boolean busy(){return busy;}
    String clientId(){return clientId;}
    String status(){return status;}
    void confirmPlayback(){if(!busy&&status.startsWith("Request sent"))setStatus("");}
    List<SpotifyProtocol.Item> recent(){return recent;}
    List<SpotifyProtocol.Item> playlists(){return playlists;}
    List<SpotifyProtocol.Item> search(){return search;}
    List<SpotifyProtocol.Device> devices(){return devices;}
    String deviceName(){return prefs.getString("device_name","");}
    boolean selected(){return !deviceId.isEmpty();}
    private void setStatus(String value){status=value;redraw.run();}
    private static String random(){
        byte[] b=new byte[32];new SecureRandom().nextBytes(b);return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }
    // Explicit setup only. PKCE verifier and state survive the browser handoff/process restart.
    void authorize(String id){
        if(busy||closed)return;
        if(!SpotifyProtocol.clientId(id)){setStatus("Invalid Spotify client ID");return;}
        try{
            String state=random(),verifier=random();
            String pending=vault.encrypt(Json.write(Json.o("state",state,"verifier",verifier,"id",id,"created",System.currentTimeMillis())));
            if(!prefs.edit().putString("pending",pending).commit())throw new IOException("Cannot save authorization");
            Intent i=new Intent(Intent.ACTION_VIEW,Uri.parse(SpotifyProtocol.authorize(id,state,verifier))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(i);setStatus("Complete sign-in in your browser");
        }catch(Exception e){prefs.edit().remove("pending").apply();setStatus("Secure sign-in unavailable; check browser and Android Keystore");}
    }
    boolean callback(Uri uri){
        if(uri==null||!"org.echoreborn.display.spotify".equals(uri.getScheme())||!"callback".equals(uri.getHost()))return false;
        if(busy||closed)return true;
        try{
            Object pending=Json.parse(vault.decrypt(prefs.getString("pending","")));
            String expected=string(Json.path(pending,"state")),state=uri.getQueryParameter("state");
            long created=number(Json.path(pending,"created"),0),now=System.currentTimeMillis();
            if(expected.isEmpty()||state==null||!java.security.MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),state.getBytes(StandardCharsets.UTF_8))||now-created>600_000||now<created)
                throw new IllegalArgumentException("Invalid authorization");
            prefs.edit().remove("pending").commit();
            String code=uri.getQueryParameter("code"),id=string(Json.path(pending,"id")),verifier=string(Json.path(pending,"verifier"));
            if(code==null||code.isEmpty()){setStatus("Spotify sign-in cancelled");return true;}
            final int g=++generation;
            busy=true;setStatus("Connecting Spotify…");
            io.execute(()->{
                try{
                    Object token=exchange("grant_type=authorization_code&client_id="+SpotifyProtocol.enc(id)+"&code="+SpotifyProtocol.enc(code)+"&redirect_uri="+SpotifyProtocol.enc(SpotifyProtocol.REDIRECT)+"&code_verifier="+SpotifyProtocol.enc(verifier));
                    if(g!=generation||closed)return;
                    String a=string(Json.path(token,"access_token")),r=string(Json.path(token,"refresh_token"));
                    if(a.isEmpty()||r.isEmpty())throw new IOException("Spotify authorization incomplete");
                    long end=System.currentTimeMillis()+number(Json.path(token,"expires_in"),3600)*1000L;
                    String blob=vault.encrypt(Json.write(Json.o("access",a,"refresh",r,"expiry",end)));
                    if(!prefs.edit().putString("client",id).putString("tokens",blob).remove("device").remove("device_name").commit())throw new IOException("Cannot save authorization");
                    clientId=id;access=a;refresh=r;expiry=end;deviceId="";
                    main.post(()->{if(g!=generation||closed)return;connected=true;busy=false;recent=playlists=search=Collections.emptyList();libraryAt=0;setStatus("Spotify connected. Choose this display's player.");loadLibrary(true);});
                }catch(Exception e){finish(g,"Spotify sign-in failed; check client ID, redirect and Premium.",null);}
            });
        }catch(Exception e){setStatus("Spotify sign-in expired or callback was invalid");}
        return true;
    }
    void disconnect(){
        if(busy)return;
        generation++;connected=false;clientId="";deviceId="";recent=playlists=search=Collections.emptyList();devices=Collections.emptyList();libraryAt=0;
        prefs.edit().clear().commit();io.execute(()->{access=refresh="";expiry=0;});setStatus("Spotify disconnected");
    }
    void close(){closed=true;++generation;io.shutdownNow();}
    private static long number(Object v,long fallback){return v instanceof Number?((Number)v).longValue():fallback;}
    private static String string(Object v){return v instanceof String?(String)v:"";}
    private Object exchange(String form)throws Exception{return request("https://accounts.spotify.com/api/token","POST",null,form,"application/x-www-form-urlencoded");}
    private void ensureToken(boolean force)throws Exception{
        if(access.isEmpty()||refresh.isEmpty()){
            Object saved=Json.parse(vault.decrypt(prefs.getString("tokens","")));access=string(Json.path(saved,"access"));refresh=string(Json.path(saved,"refresh"));expiry=number(Json.path(saved,"expiry"),0);
        }
        if(!force&&!access.isEmpty()&&System.currentTimeMillis()+60_000<expiry)return;
        if(refresh.isEmpty())throw new IOException("Reconnect Spotify");
        Object result=exchange("grant_type=refresh_token&client_id="+SpotifyProtocol.enc(clientId)+"&refresh_token="+SpotifyProtocol.enc(refresh));
        String a=string(Json.path(result,"access_token")),r=string(Json.path(result,"refresh_token"));
        if(a.isEmpty())throw new IOException("Reconnect Spotify");
        access=a;if(!r.isEmpty())refresh=r;expiry=System.currentTimeMillis()+number(Json.path(result,"expires_in"),3600)*1000L;
        String blob=vault.encrypt(Json.write(Json.o("access",access,"refresh",refresh,"expiry",expiry)));
        if(!prefs.edit().putString("tokens",blob).commit())throw new IOException("Cannot save token");
    }
    private Object api(String method,String path,String body)throws Exception{
        if(!connected||closed)throw new IOException("Connect Spotify first");
        if(System.currentTimeMillis()<retryAt)throw new IOException("Spotify rate limit; try again shortly");
        ensureToken(false);
        try{return request("https://api.spotify.com/v1"+path,method,access,body,"application/json");}
        catch(ApiError e){if(e.code!=401)throw e;ensureToken(true);return request("https://api.spotify.com/v1"+path,method,access,body,"application/json");}
    }
    private static final class ApiError extends IOException{
        final int code;ApiError(int code){super("Spotify HTTP "+code);this.code=code;}
    }
    private Object request(String endpoint,String method,String bearer,String body,String contentType)throws Exception{
        HttpsURLConnection c=(HttpsURLConnection)new URL(endpoint).openConnection();
        try{
            c.setRequestMethod(method);c.setInstanceFollowRedirects(false);c.setConnectTimeout(6000);c.setReadTimeout(6000);
            c.setRequestProperty("Accept","application/json");if(bearer!=null)c.setRequestProperty("Authorization","Bearer "+bearer);
            if(body!=null){byte[] b=body.getBytes(StandardCharsets.UTF_8);c.setDoOutput(true);c.setRequestProperty("Content-Type",contentType);c.setFixedLengthStreamingMode(b.length);try(OutputStream out=c.getOutputStream()){out.write(b);}}
            int code=c.getResponseCode();
            if(code==429){long secs=60;try{secs=Long.parseLong(c.getHeaderField("Retry-After"));}catch(Exception ignored){}retryAt=System.currentTimeMillis()+Math.max(1,Math.min(3600,secs))*1000L;}
            if(code<200||code>=300)throw new ApiError(code);
            if(code==204)return Json.o();
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] b=new byte[4096];int n;long start=System.nanoTime();
                while((n=in.read(b))!=-1){if(out.size()+n>800_000||System.nanoTime()-start>8_000_000_000L)throw new IOException("Spotify response too large/slow");out.write(b,0,n);}
                String s=out.toString("UTF-8");return s.isEmpty()?Json.o():Json.parse(s);
            }
        }finally{c.disconnect();}
    }
    private static String friendly(Exception e){
        if(e instanceof ApiError){int c=((ApiError)e).code;if(c==403)return "Spotify denied access. Check Premium and developer authorization.";if(c==404)return "Spotify player unavailable. Open the player once and refresh devices.";if(c==429)return "Spotify rate limit; wait and retry.";if(c==401)return "Reconnect Spotify.";}
        return "Spotify connection failed. Check account, device and Wi-Fi.";
    }
    private void finish(int g,String msg,Runnable apply){
        main.post(()->{if(g!=generation||closed)return;busy=false;status=msg;if(apply!=null)apply.run();redraw.run();});
    }
    private interface Task{Runnable run()throws Exception;}
    private boolean start(String pending,Task task,String success){
        if(!connected||busy||closed)return false;
        busy=true;setStatus(pending);final int g=generation;
        io.execute(()->{try{Runnable apply=task.run();finish(g,success,apply);}catch(Exception e){finish(g,friendly(e),null);}});
        return true;
    }
    void loadLibrary(boolean force){
        if(!force&&System.currentTimeMillis()-libraryAt<5*60_000)return;
        start("Loading your music…",()->{
            List<SpotifyProtocol.Item> r=SpotifyProtocol.items(api("GET","/me/player/recently-played?limit=30",null),"recent",30);
            List<SpotifyProtocol.Item> p=SpotifyProtocol.items(api("GET","/me/playlists?limit=20",null),"playlist",20);
            return ()->{recent=r;playlists=p;libraryAt=System.currentTimeMillis();};
        },"");
    }
    void findDevices(Done done){
        if(!connected||busy){done.complete("Connect Spotify or wait for the current request.");return;}
        busy=true;setStatus("Finding Spotify players…");final int g=generation;
        io.execute(()->{try{List<SpotifyProtocol.Device> d=SpotifyProtocol.devices(api("GET","/me/player/devices",null));finish(g,"",()->{devices=d;done.complete(d.isEmpty()?"No Spotify players available. Open Spotify on the Echo once.":"");});}
            catch(Exception e){String msg=friendly(e);finish(g,msg,()->done.complete(msg));}});
    }
    void selectDevice(SpotifyProtocol.Device device){
        if(!devices.contains(device)||busy)return;
        deviceId=device.id;prefs.edit().putString("device",device.id).putString("device_name",device.name).apply();setStatus("Player selected: "+device.name);
    }
    boolean search(String query){
        if(query==null||query.trim().isEmpty()||query.length()>150)return false;
        if(!busy)search=Collections.emptyList();
        return start("Searching Spotify…",()->{
            Object result=api("GET","/search?type=track,playlist&limit=10&q="+SpotifyProtocol.enc(query),null);
            List<SpotifyProtocol.Item> results=new java.util.ArrayList<>(SpotifyProtocol.items(result,"search",10));
            results.addAll(SpotifyProtocol.items(result,"playlist_search",10));
            return ()->search=results;
        },"");
    }
    boolean playSong(String title,String artist){
        if(!selected()||title.isEmpty()||title.length()>150||artist.length()>150){setStatus("Choose a Spotify player first");return false;}
        return start("Finding the requested song…",()->{
            String q=title+(artist.isEmpty()?"":" "+artist);
            List<SpotifyProtocol.Item> hits=SpotifyProtocol.items(api("GET","/search?type=track&limit=10&q="+SpotifyProtocol.enc(q),null),"search",10);
            SpotifyProtocol.Item item=SpotifyProtocol.exact(hits,title,artist);
            if(item==null)return ()->{search=hits;status="No unambiguous exact match. Use Library → Search.";};
            api("PUT","/me/player/play?device_id="+SpotifyProtocol.enc(deviceId),SpotifyProtocol.playBody(item));
            return null;
        },"Request sent — waiting for player");
    }
    boolean playMusic(String query,boolean named){
        if(query==null||query.trim().isEmpty()||query.length()>150)return false;
        if(!selected()){setStatus("Choose a Spotify player first");return false;}
        final String q=query.trim();
        final List<SpotifyProtocol.Item> saved=playlists;
        return start("Finding a playlist…",()->{
            SpotifyProtocol.Item hit=SpotifyProtocol.playlistMatch(saved,q,named);
            if(hit==null){
                List<SpotifyProtocol.Item> hits=SpotifyProtocol.items(api("GET","/search?type=playlist&limit=10&q="+SpotifyProtocol.enc(q),null),"playlist_search",10);
                hit=SpotifyProtocol.playlistMatch(hits,q,named);
                if(hit==null)return ()->{search=hits;status="No matching playlist. Try another name or browse results.";};
            }
            api("PUT","/me/player/play?device_id="+SpotifyProtocol.enc(deviceId),SpotifyProtocol.playBody(hit));
            return null;
        },"Playlist request sent — check Now playing");
    }
    boolean playItem(SpotifyProtocol.Item item){
        if(!selected()){setStatus("Choose a Spotify player first");return false;}
        return start("Requesting playback…",()->{api("PUT","/me/player/play?device_id="+SpotifyProtocol.enc(deviceId),SpotifyProtocol.playBody(item));return null;},"Request sent — waiting for player");
    }
    boolean control(String action){
        if(!selected())return false;
        String endpoint;String method;switch(action){
            case "play":endpoint="play";method="PUT";break;case "pause":endpoint="pause";method="PUT";break;
            case "next":endpoint="next";method="POST";break;case "previous":endpoint="previous";method="POST";break;default:return false;
        }
        return start("Sending command…",()->{api(method,"/me/player/"+endpoint+"?device_id="+SpotifyProtocol.enc(deviceId),null);return null;},"Command sent — waiting for player");
    }
}
