package org.echoreborn.display.core.music;
import org.echoreborn.display.core.util.Json;
import org.junit.Test;
import static org.junit.Assert.*;
public class LyricsMatcherTest {
    private final TrackState track=new TrackState("Test Song","Example Artist","Album",180000,1200,true,false);
    @Test public void exactArtistTitleDurationRequired(){
        Object good=Json.o("trackName","Test Song","artistName","Example Artist","albumName","Another Album","duration",181,"syncedLyrics","[00:01]fixture");
        Object cover=Json.o("trackName","Test Song","artistName","Other Artist","duration",180,"syncedLyrics","[00:01]different");
        Object live=Json.o("trackName","Test Song","artistName","Example Artist","duration",190,"syncedLyrics","[00:01]long");
        assertEquals(good,LyricsMatcher.choose(track,Json.a(cover,live,good)));
        assertNull(LyricsMatcher.choose(track,Json.a(cover,live)));
    }
    @Test public void ambiguousMatchRejected(){
        Object a=Json.o("trackName","Test Song","artistName","Example Artist","duration",180,"plainLyrics","one");
        Object b=Json.o("trackName","Test Song","artistName","Example Artist","duration",180,"plainLyrics","two");
        assertNull(LyricsMatcher.choose(track,Json.a(a,b)));
    }
}
