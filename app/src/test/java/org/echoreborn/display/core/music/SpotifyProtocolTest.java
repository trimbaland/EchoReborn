package org.echoreborn.display.core.music;
import org.echoreborn.display.core.util.Json;
import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class SpotifyProtocolTest {
    @Test public void pkceMatchesRfc(){
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",SpotifyProtocol.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"));
        String url=SpotifyProtocol.authorize("00112233445566778899aabbccddeeff","state","verifier");
        assertTrue(url.contains("code_challenge_method=S256"));
        assertTrue(url.contains("redirect_uri=org.echoreborn.display.spotify%3A%2F%2Fcallback"));
        assertFalse(url.contains("client_secret"));
    }
    private Object track(String id,String title,String artist){return Json.o("uri","spotify:track:"+id,"name",title,"artists",Json.a(Json.o("name",artist)));}
    @Test public void useRealUrisAndRejectAmbiguity(){
        Object a=track("AAAAAAAAAAAAAAAAAAAAAA","Toxic","Britney Spears"),
          b=track("BBBBBBBBBBBBBBBBBBBBBB","Toxic","Other Artist");
        List<SpotifyProtocol.Item> rows=SpotifyProtocol.items(Json.o("tracks",Json.o("items",Json.a(a,b,a))),"search",10);
        assertEquals(2,rows.size());assertNull(SpotifyProtocol.exact(rows,"Toxic",""));
        SpotifyProtocol.Item item=SpotifyProtocol.exact(rows,"Toxic","Britney Spears");assertNotNull(item);
        assertEquals(Json.a("spotify:track:AAAAAAAAAAAAAAAAAAAAAA"),Json.path(Json.parse(SpotifyProtocol.playBody(item)),"uris"));
        assertNull(SpotifyProtocol.exact(rows,"Different song","Britney Spears"));
    }
    @Test public void recentPlaylistAndRestrictedDevice(){
        Object a=track("AAAAAAAAAAAAAAAAAAAAAA","Example","Artist");
        assertEquals(1,SpotifyProtocol.items(Json.o("items",Json.a(Json.o("track",a),Json.o("track",a))),"recent",30).size());
        List<SpotifyProtocol.Item> p=SpotifyProtocol.items(Json.o("items",Json.a(Json.o("uri","spotify:playlist:AAAAAAAAAAAAAAAAAAAAAA","name","Dinner","owner",Json.o("display_name","Example")))),"playlist",20);
        assertEquals("spotify:playlist:AAAAAAAAAAAAAAAAAAAAAA",Json.path(Json.parse(SpotifyProtocol.playBody(p.get(0))),"context_uri"));
        assertEquals(1,SpotifyProtocol.devices(Json.o("devices",Json.a(Json.o("id","a","name","Echo","type","Speaker"),Json.o("id","b","name","Other","is_restricted",true)))).size());
    }
    @Test public void genrePlaylistResolution(){
        Object result=Json.o("playlists",Json.o("items",Json.a(null,
          Json.o("uri","spotify:playlist:AAAAAAAAAAAAAAAAAAAAAA","name","Chill House Mix"),
          Json.o("uri","spotify:playlist:BBBBBBBBBBBBBBBBBBBBBB","name","Spanish Guitar Music for Dinner"),
          Json.o("uri","spotify:playlist:CCCCCCCCCCCCCCCCCCCCCC","name","Christmas Music"),
          Json.o("uri","spotify:playlist:DDDDDDDDDDDDDDDDDDDDDD","name","Guitarra española"))));
        List<SpotifyProtocol.Item> hits=SpotifyProtocol.items(result,"playlist_search",10);
        assertEquals(4,hits.size());
        assertEquals("Chill House Mix",SpotifyProtocol.playlistMatch(hits,"chill house",false).title);
        assertEquals("Spanish Guitar Music for Dinner",SpotifyProtocol.playlistMatch(hits,"Spanish guitar music",false).title);
        assertEquals("Christmas Music",SpotifyProtocol.playlistMatch(hits,"Christmas",false).title);
        assertEquals("Guitarra española",SpotifyProtocol.playlistMatch(hits,"guitarra espanola",false).title);
        assertNull(SpotifyProtocol.playlistMatch(hits,"chill jazz",false));
        assertNull(SpotifyProtocol.playlistMatch(hits,"chill house",true));
    }
}
