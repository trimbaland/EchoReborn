package org.echoreborn.display.core.music;

import org.echoreborn.display.core.util.Json;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Official API wire format; pure Java for mocked response tests. No provider data goes to Gemini. */
public final class SpotifyProtocol {
    public static final String REDIRECT="org.echoreborn.display.spotify://callback";
    public static final String SCOPES="user-read-playback-state user-modify-playback-state user-read-recently-played playlist-read-private playlist-read-collaborative";
    private SpotifyProtocol(){}
    public static String enc(String v){try{return URLEncoder.encode(v,"UTF-8");}catch(java.io.UnsupportedEncodingException e){throw new AssertionError(e);}}
    public static boolean clientId(String value){return value!=null&&value.matches("[a-fA-F0-9]{32}");}
    public static String challenge(String verifier){
        try{return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));}
        catch(Exception e){throw new IllegalStateException("PKCE unavailable");}
    }
    public static String authorize(String id,String state,String verifier){
        if(!clientId(id))throw new IllegalArgumentException("Invalid Spotify client ID");
        return "https://accounts.spotify.com/authorize?response_type=code&client_id="+enc(id)+"&redirect_uri="+enc(REDIRECT)
            +"&state="+enc(state)+"&code_challenge_method=S256&code_challenge="+enc(challenge(verifier))+"&scope="+enc(SCOPES);
    }
    public static final class Item {
        public final String uri,title,artist;
        public final boolean playlist;
        Item(String uri,String title,String artist,boolean playlist){this.uri=uri;this.title=title;this.artist=artist;this.playlist=playlist;}
    }
    public static boolean validUri(String uri,boolean playlist){return uri!=null&&uri.matches("spotify:"+(playlist?"playlist":"track")+":[A-Za-z0-9]{22}");}
    private static String text(Object x){return x instanceof String?(String)x:"";}
    private static Item item(Object obj,boolean playlist) {
        String uri=text(Json.path(obj,"uri")),title=text(Json.path(obj,"name"));
        if(!validUri(uri,playlist)||title.isEmpty()||Boolean.FALSE.equals(Json.path(obj,"is_playable"))||Boolean.TRUE.equals(Json.path(obj,"is_local")))return null;
        String artist="";
        if(playlist)artist=text(Json.path(obj,"owner","display_name"));
        else {List<Object> ar=Json.arr(Json.path(obj,"artists"));if(ar!=null&&!ar.isEmpty())artist=text(Json.path(ar.get(0),"name"));}
        return new Item(uri,title,artist,playlist);
    }
    public static List<Item> items(Object response,String type,int limit){
        Object rows=type.equals("search")?Json.path(response,"tracks","items"):type.equals("playlist_search")?Json.path(response,"playlists","items"):Json.path(response,"items");
        List<Object> a=Json.arr(rows);List<Item> out=new ArrayList<>();Set<String> seen=new HashSet<>();
        if(a!=null)for(Object row:a){
            Item item=item(type.equals("recent")?Json.path(row,"track"):row,type.equals("playlist")||type.equals("playlist_search"));
            if(item!=null&&seen.add(item.uri))out.add(item);
            if(out.size()>=limit)break;
        }
        return Collections.unmodifiableList(out);
    }
    public static Item exact(List<Item> items,String title,String artist){
        List<Item> matches=new ArrayList<>();
        for(Item i:items)if(LyricsMatcher.same(i.title,title)&&(artist.isEmpty()||LyricsMatcher.same(i.artist,artist)))matches.add(i);
        if(matches.isEmpty())return null;
        // When an artist was not specified, don't silently choose between artists.
        if(artist.isEmpty())for(Item i:matches)if(!LyricsMatcher.same(i.artist,matches.get(0).artist))return null;
        return matches.get(0);
    }
    private static Set<String> words(String title){
        String normalized=java.text.Normalizer.normalize(title,java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+","").toLowerCase(Locale.ROOT);
        Set<String> result=new HashSet<>(Arrays.asList(normalized.split("[^\\p{L}\\p{N}]+")));
        result.removeAll(Arrays.asList("","music","musica","playlist","lista","the","a","de","para","for"));
        return result;
    }
    /** Exact playlist names first; broad genre requests must match every meaningful query token. */
    public static Item playlistMatch(List<Item> items,String query,boolean named){
        for(Item i:items)if(i.playlist&&LyricsMatcher.same(i.title,query))return i;
        Set<String> wanted=words(query);
        if(wanted.isEmpty())return null;
        for(Item i:items)if(i.playlist){
            Set<String> actual=words(i.title);
            if(named?actual.equals(wanted):actual.containsAll(wanted))return i;
        }
        return null;
    }
    public static final class Device{
        public final String id,name,type;
        public Device(String id,String name,String type){this.id=id;this.name=name;this.type=type;}
    }
    public static List<Device> devices(Object response){
        List<Device> out=new ArrayList<>();List<Object> a=Json.arr(Json.path(response,"devices"));
        if(a!=null)for(Object v:a){String id=text(Json.path(v,"id")),name=text(Json.path(v,"name")),type=text(Json.path(v,"type"));
            if(!id.isEmpty()&&!name.isEmpty()&&!Boolean.TRUE.equals(Json.path(v,"is_restricted")))out.add(new Device(id,name,type));
            if(out.size()==20)break;
        }
        return Collections.unmodifiableList(out);
    }
    public static String playBody(Item item){
        if(!validUri(item.uri,item.playlist))throw new IllegalArgumentException("Invalid track");
        return Json.write(item.playlist?Json.o("context_uri",item.uri):Json.o("uris",Json.a(item.uri)));
    }
}
