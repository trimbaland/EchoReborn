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
    private static Object entry(String title,String artist,int seconds,String synced,String plain){
        return Json.o("trackName",title,"artistName",artist,"duration",seconds,"syncedLyrics",synced,"plainLyrics",plain);
    }
    @Test public void sameWordsSentInTwiceAreNotADoubt(){
        Object a=entry("Test Song","Example Artist",180,"[00:01]one two three four","one two three four");
        Object b=entry("Test Song","Example Artist",180,"[00:02]One, two three four!","One, two three four!");
        assertEquals(a,LyricsMatcher.choose(track,Json.a(a,b)));
    }
    @Test public void timedWordsWinOverACloserLength(){
        Object plain=entry("Test Song","Example Artist",180,null,"words"),timed=entry("Test Song","Example Artist",182,"[00:01]words","words");
        assertEquals(timed,LyricsMatcher.choose(track,Json.a(plain,timed)));
    }
    @Test public void guestsRemastersAndTheAreTheSameSong(){
        assertTrue(LyricsMatcher.sameTitle("Test Song","Test Song - Remastered 2011"));
        assertTrue(LyricsMatcher.sameTitle("Test Song","Test Song (feat. Somebody)"));
        assertTrue(LyricsMatcher.sameArtist("The Beatles","Beatles"));
        assertTrue(LyricsMatcher.sameArtist("Queen","Queen & David Bowie"));
        assertFalse(LyricsMatcher.sameTitle("Test Song","Test Song (Live)"));
        assertFalse(LyricsMatcher.sameTitle("Test Song","Test Song - Remix"));
        assertFalse(LyricsMatcher.sameArtist("Queen","Queen Latifah"));
        assertEquals("Queen",LyricsMatcher.firstArtist("Queen & David Bowie"));
    }
    @Test public void aVideoWithAnIntroGetsTheNearestEditToLineUp(){
        TrackState video=new TrackState("Test Song","Example Artist","",215000,0,true,false);
        Object radio=entry("Test Song","Example Artist",150,"[00:01]a","a"),album=entry("Test Song","Example Artist",180,"[00:01]a","a"),
                live=entry("Test Song (Live)","Example Artist",215,"[00:01]a","a"),untimed=entry("Test Song","Example Artist",214,null,"a");
        assertEquals(album,LyricsMatcher.otherEdit(video,Json.a(radio,live,untimed,album)));
        assertNull(LyricsMatcher.choose(video,Json.a(radio,album)));
        assertNull(LyricsMatcher.otherEdit(video,Json.a(live,untimed)));
    }
    @Test public void aTappedLineTimesThatVideoAndIsRemembered(){
        String[] saved={""};Lrc l=Lrc.parse("[00:10]A\n[00:20]B");
        LyricTiming t=new LyricTiming("",s->saved[0]=s);
        assertSame(l,t.apply("aaaaaaaaaaa",l));
        t.sung("aaaaaaaaaaa",l,1,55_300);
        LyricTiming later=new LyricTiming(saved[0],s->{});
        assertTrue(later.knows("aaaaaaaaaaa"));assertFalse(later.knows("bbbbbbbbbbb"));
        assertEquals("A",later.apply("aaaaaaaaaaa",l).textAt(later.apply("aaaaaaaaaaa",l).current(45_000)));
        assertEquals("B",later.apply("aaaaaaaaaaa",l).textAt(later.apply("aaaaaaaaaaa",l).current(55_000)));
        assertSame(l,later.apply("bbbbbbbbbbb",l));
        // A second tap corrects the first instead of adding to it.
        t.sung("aaaaaaaaaaa",l,0,30_300);assertEquals(30_000,t.apply("aaaaaaaaaaa",l).lines.get(0).timeMs);
        assertFalse(new LyricTiming("{broken",s->{}).knows("aaaaaaaaaaa"));
    }
    @Test public void ambiguousMatchRejected(){
        Object a=Json.o("trackName","Test Song","artistName","Example Artist","duration",180,"plainLyrics","one");
        Object b=Json.o("trackName","Test Song","artistName","Example Artist","duration",180,"plainLyrics","two");
        assertNull(LyricsMatcher.choose(track,Json.a(a,b)));
    }
}
