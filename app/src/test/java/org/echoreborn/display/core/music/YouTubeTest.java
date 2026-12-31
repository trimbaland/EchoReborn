package org.echoreborn.display.core.music;

import org.echoreborn.display.core.music.YouTube.Song;
import org.echoreborn.display.core.music.YouTubeSession.Problem;
import org.echoreborn.display.core.util.Json;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class YouTubeTest {
    // ---- a small stand-in for YouTube, answering in the documented shapes
    private final Map<String, Object> catalogue = new LinkedHashMap<>();
    private final List<String> requests = new ArrayList<>(), commands = new ArrayList<>();
    private List<String> found = new ArrayList<>(), playlist = new ArrayList<>();
    private String playlistTitle = "Chill House Mix";
    private Exception failure;
    private long now = 1_800_000_000_000L;
    private String saved = "";
    private YouTubeSession yt;

    private String video(String key, String title, String channel, String length, Object... extra) {
        String id = (key + "___________").substring(0, 11);
        Map<String, Object> v = Json.o("id", id, "snippet", Json.o("title", title, "channelTitle", channel),
                "contentDetails", Json.o("duration", length), "status", Json.o("embeddable", true, "privacyStatus", "public"));
        for (int i = 0; i < extra.length; i += 2) Json.obj(v.get(((String) extra[i]).split("/")[0])).put(((String) extra[i]).split("/")[1], extra[i + 1]);
        catalogue.put(id, v);
        return id;
    }
    private Object answer(String url) throws Exception {
        requests.add(url);
        if (failure != null) throw failure;
        if (url.contains("/playlists?")) return Json.o("items", Json.a());
        List<Object> items = new ArrayList<>();
        if (url.contains("/search?") && url.contains("type=playlist")) items.add(Json.o("id", Json.o("playlistId", "PL0123456789"), "snippet", Json.o("title", playlistTitle)));
        else if (url.contains("/search?")) for (String id : found) items.add(Json.o("id", Json.o("videoId", id), "snippet", Json.o("title", "Tom &amp; Jerry")));
        else if (url.contains("/playlistItems?")) {
            int from = url.contains("&pageToken=") ? Integer.parseInt(url.substring(url.indexOf("&pageToken=") + 11)) : 0, to = Math.min(playlist.size(), from + 50);
            for (String id : playlist.subList(from, to)) items.add(Json.o("contentDetails", Json.o("videoId", id)));
            if (to < playlist.size()) return Json.parse(Json.write(Json.o("items", items, "nextPageToken", String.valueOf(to))));
        }
        else for (String id : url.substring(url.indexOf("&id=") + 4).split(",")) if (catalogue.containsKey(id)) items.add(catalogue.get(id));
        return Json.parse(Json.write(Json.o("items", items)));
    }
    private YouTubeSession open() {
        return new YouTubeSession(new YouTubeSession.Player() {
            @Override public void load(String id, double at) { commands.add("load " + id.replace("_", "") + (at > 0 ? "@" + Math.round(at) : "")); }
            @Override public void play() { commands.add("play"); }
            @Override public void pause() { commands.add("pause"); }
            @Override public void volume(int v) { commands.add("volume " + v); }
            @Override public void close() { commands.add("close"); }
        }, this::answer, Runnable::run, Runnable::run, () -> now, () -> {}, saved, s -> saved = s);
    }
    private String last() { return commands.isEmpty() ? "" : commands.get(commands.size() - 1); }
    private long searches() { return requests.stream().filter(r -> r.contains("/search?")).count(); }

    @Before public void setUp() { yt = open(); yt.setKeyed(true); yt.setRegion("GB"); }

    private static Song named(String heading, String channel) { return YouTube.song("aaaaaaaaaaa", heading, channel, 200_000); }
    private static void parsed(String heading, String channel, String title, String artist) {
        Song s = named(heading, channel); assertEquals(heading, title, s.title); assertEquals(heading, artist, s.artist);
    }

    @Test public void titlesBecomeSongAndArtist() {
        parsed("Britney Spears - Toxic (Official HD Video)", "BritneySpearsVEVO", "Toxic", "Britney Spears");
        parsed("Toxic", "Britney Spears - Topic", "Toxic", "Britney Spears");
        parsed("Wonderwall (Remastered)", "Oasis - Topic", "Wonderwall", "Oasis");
        parsed("Don't Look Back in Anger - Remastered 2014", "Oasis - Topic", "Don't Look Back in Anger", "Oasis");
        parsed("Rosalía, J Balvin - Con Altura (Official Video) ft. El Guincho", "ROSALÍA", "Con Altura", "Rosalía, J Balvin");
        parsed("Joan Manuel Serrat - Mediterráneo (Audio Oficial)", "Joan Manuel Serrat", "Mediterráneo", "Joan Manuel Serrat");
        parsed("Adele - \"Hello\" [Official Music Video]", "AdeleVEVO", "Hello", "Adele");
        parsed("Mr. Brightside | Official Music Video", "The Killers", "Mr. Brightside", "The Killers");
        parsed("Hot Fuss - The Killers", "The Killers", "Hot Fuss", "The Killers");
        parsed("Ain't No Mountain High Enough", "Marvin Gaye", "Ain't No Mountain High Enough", "Marvin Gaye");
        assertEquals("Britney Spears - Toxic (Official HD Video)", named("Britney Spears - Toxic (Official HD Video)", "x").heading);
    }
    @Test public void durations() {
        assertEquals(201_000, YouTube.duration("PT3M21S")); assertEquals(3_600_000, YouTube.duration("PT1H")); assertEquals(0, YouTube.duration("P0D")); assertEquals(0, YouTube.duration("rubbish"));
    }
    @Test public void skipsWhatCannotPlayHere() {
        found = Arrays.asList(
                video("private", "Artist - Song", "Artist", "PT3M", "status/embeddable", false),
                video("blocked", "Artist - Song", "Artist", "PT3M", "contentDetails/regionRestriction", Json.o("blocked", Json.a("DE", "GB"))),
                video("only-us", "Artist - Song", "Artist", "PT3M", "contentDetails/regionRestriction", Json.o("allowed", Json.a("US"))),
                video("adult", "Artist - Song", "Artist", "PT3M", "contentDetails/contentRating", Json.o("ytRating", "ytAgeRestricted")),
                video("live", "Artist - Song", "Artist", "P0D"),
                video("good", "Artist - Song", "Artist", "PT3M"));
        yt.playSong("Song", "Artist");
        assertEquals(Arrays.asList("load good"), commands);
    }
    @Test public void prefersTheStudioRecordingOverOtherVersions() {
        found = Arrays.asList(
                video("karaoke", "Britney Spears - Toxic (Karaoke Version)", "Sing King", "PT3M20S"),
                video("live", "Britney Spears - Toxic (Live from Las Vegas)", "Britney Spears", "PT3M50S"),
                video("video", "Britney Spears - Toxic (Official HD Video)", "BritneySpearsVEVO", "PT3M31S"),
                video("hour", "Toxic - Britney Spears [1 HOUR LOOP]", "Loops", "PT1H"),
                video("studio", "Toxic", "Britney Spears - Topic", "PT3M19S"),
                video("other", "Britney Spears - Lucky", "BritneySpearsVEVO", "PT3M31S"));
        assertTrue(yt.playSong("Toxic", "Britney Spears"));
        assertEquals("load studio", last()); assertEquals("Toxic", yt.track().title);
        yt.onError(150); assertEquals("the official video is the next best", "load video", last());
        yt.playSong("Toxic live", "Britney Spears"); assertEquals("asked for, so allowed", "load live", last());
    }
    @Test public void neverSubstitutesADifferentSong() {
        found = Arrays.asList(video("other", "Britney Spears - Lucky", "BritneySpearsVEVO", "PT3M31S"), video("wrong", "Toxic - Somebody Else", "Somebody Else", "PT3M"));
        yt.playSong("Toxic", "Britney Spears");
        assertTrue(commands.isEmpty()); assertEquals(Problem.NOT_FOUND, yt.problem()); assertEquals("offered to choose from", 2, yt.results().size());
    }
    @Test public void carriesOnWithTheSameArtistAndOneSearch() {
        found = Collections.singletonList(video("toxic", "Toxic", "Britney Spears - Topic", "PT3M19S")); yt.playSong("Toxic", "Britney Spears"); yt.onState(1);
        assertEquals(1, searches());
        found = Arrays.asList("toxic______", video("lucky", "Britney Spears - Lucky (Official Video)", "BritneySpearsVEVO", "PT3M"), video("lucky2", "Lucky", "Britney Spears - Topic", "PT3M"),
                video("cover", "Britney Spears - Circus (Cover)", "Someone", "PT3M"), video("else", "Christina Aguilera - Fighter", "CAguileraVEVO", "PT4M"), video("circus", "Circus", "Britney Spears - Topic", "PT3M"));
        yt.onState(0); assertEquals("load lucky2", last()); assertEquals(2, searches());
        yt.onState(1); yt.next(); assertEquals("load circus", last()); assertEquals(2, searches());
        yt.onState(1); now += 10_000; yt.onTime(10, 180); yt.previous(); assertEquals("restarts first", "load circus", last());
        yt.previous(); assertEquals("load lucky2", last());
    }
    @Test public void mixesComeFromAPlaylist() {
        playlist = Arrays.asList(video("a", "A - One", "A", "PT4M"), video("b", "B - Two", "B", "PT5M"), video("c", "C - Three", "C", "PT5M"), video("d", "D - Four", "D", "PT5M"), video("e", "E - Five", "E", "PT5M"), video("jingle", "Intro", "F", "PT9S"));
        assertTrue(yt.playMix("chill house", false)); assertTrue(last().startsWith("load ")); assertFalse(last().contains("jingle")); assertEquals(1, searches());
        HashSet<String> all = new HashSet<>(commands); for (int i = 0; i < 4; i++) { yt.onState(1); yt.onState(0); all.addAll(commands); }
        assertEquals("all five, without another search", 5, all.size()); assertEquals(1, searches());
        playlistTitle = "Something else"; commands.clear(); yt.playMix("Dinner party", true);
        assertTrue("a named playlist is never swapped for another", commands.isEmpty()); assertEquals(Problem.NOT_FOUND, yt.problem());
    }
    @Test public void repeatingARequestDoesNotSpendAnotherSearch() {
        found = Collections.singletonList(video("toxic", "Toxic", "Britney Spears - Topic", "PT3M19S"));
        yt.playSong("Toxic", "Britney Spears"); yt.playSong("Toxic", "Britney Spears"); assertEquals(1, searches());
        now += 13 * 3600_000L; yt.playSong("Toxic", "Britney Spears"); assertEquals(2, searches());
    }
    private void playing() { found = Collections.singletonList(video("toxic", "Toxic", "Britney Spears - Topic", "PT3M19S")); yt.playSong("Toxic", "Britney Spears"); yt.onState(1); yt.onTime(30, 199); commands.clear(); }

    @Test public void alarmAndBackgroundPauseItUntilBothAreOver() {
        playing();
        yt.hold("alarm", true); assertEquals("pause", last()); assertFalse(yt.track().playing); yt.onState(2); assertTrue("not mistaken for the person pausing", yt.wanted());
        yt.hold("hidden", true); yt.hold("alarm", false); assertEquals(1, commands.size());
        yt.hold("hidden", false); assertEquals("play", last());
        yt.pause(); commands.clear(); yt.hold("alarm", true); yt.hold("alarm", false); assertFalse("a paused song stays paused", commands.contains("play"));
    }
    @Test public void requestDuringAnAlarmStartsAfterwards() {
        yt.hold("alarm", true); found = Collections.singletonList(video("toxic", "Toxic", "Britney Spears - Topic", "PT3M19S")); yt.playSong("Toxic", "Britney Spears");
        assertTrue(commands.isEmpty()); yt.hold("alarm", false); assertEquals("load toxic", last());
    }
    @Test public void longPauseFreesThePlayerAndRemembersThePlace() {
        playing(); now += 5000; yt.pause(); assertTrue(yt.alive());
        now += YouTubeSession.PAUSED_KEEP_MS - 1; yt.tick(); assertTrue(yt.alive());
        now += 1; yt.tick(); assertFalse(yt.alive()); assertEquals("close", last()); assertFalse(yt.track().hasTrack());
        yt.play(); assertEquals("load toxic@35", last()); assertTrue(yt.alive());
    }
    @Test public void pressingPauseOnTheYouTubePlayerCounts() {
        playing(); yt.onState(2); assertFalse(yt.wanted()); yt.onState(1); assertTrue(yt.wanted());
    }
    @Test public void positionMovesBetweenReports() {
        playing(); now += 2500; assertEquals(32_500, yt.track().positionMs); yt.onState(3); now += 5000; assertEquals("not while buffering", 32_500, yt.track().positionMs);
    }
    @Test public void problemsAreExplained() {
        yt.setKeyed(false); assertFalse(yt.playSong("Toxic", "")); assertEquals(Problem.NO_KEY, yt.problem()); yt.setKeyed(true); assertEquals(Problem.NONE, yt.problem());
        failure = new YouTubeSession.ApiException(403, "quotaExceeded"); yt.search("a"); assertEquals(Problem.LIMIT, yt.problem());
        failure = new YouTubeSession.ApiException(403, "SERVICE_DISABLED"); yt.search("b"); assertEquals(Problem.KEY, yt.problem());
        failure = new java.net.UnknownHostException(); yt.search("c"); assertEquals(Problem.OFFLINE, yt.problem());
        failure = null; found = Collections.singletonList(video("x", "Song", "Artist - Topic", "PT3M")); yt.playSong("Song", ""); assertEquals(Problem.NONE, yt.problem());
        now += YouTubeSession.STUCK_MS; yt.tick(); assertEquals(Problem.STUCK, yt.problem()); yt.onState(1); assertEquals(Problem.NONE, yt.problem());
        yt.onError(150); assertEquals("nothing else to try", Problem.BLOCKED, yt.problem()); assertFalse(yt.wanted());
        yt.onAutoplayBlocked(); assertEquals("a refusal is not mistaken for a missing tap", Problem.BLOCKED, yt.problem());
    }
    @Test public void playerLostToLowMemoryCanBeRestarted() {
        playing(); yt.onPlayerGone(); assertFalse(yt.alive()); assertEquals(Problem.STUCK, yt.problem()); yt.play(); assertEquals("load toxic@30", last());
    }
    @Test public void onlyTheNewestRequestCounts() {
        List<Runnable> slow = new ArrayList<>();
        yt = new YouTubeSession(new YouTubeSession.Player() {
            @Override public void load(String id, double at) { commands.add(id); } @Override public void play() {} @Override public void pause() {} @Override public void volume(int p) {} @Override public void close() {}
        }, this::answer, slow::add, Runnable::run, () -> now, () -> {}, "", s -> {});
        yt.setKeyed(true);
        found = Collections.singletonList(video("first", "First", "A - Topic", "PT3M")); yt.playSong("First", "A"); yt.playItem(named("Second", "B - Topic"));
        slow.forEach(Runnable::run); assertEquals(Collections.singletonList("aaaaaaaaaaa"), commands);
    }
    @Test public void recentPlaysAreKeptForUnderThirtyDays() {
        playing(); assertEquals(1, yt.recent().size());
        assertEquals("Toxic", open().recent().get(0).title);
        now += YouTube.KEEP_MS + 1; assertTrue(open().recent().isEmpty());
        saved = "not json"; assertTrue(open().recent().isEmpty());
    }
    @Test public void requestsNeverCarryTheKeyAndAreEncoded() {
        found = Collections.emptyList(); yt.search("Niña Pastori & más");
        assertTrue(requests.get(0).endsWith("&regionCode=GB&q=Ni%C3%B1a+Pastori+%26+m%C3%A1s")); assertFalse(requests.get(0).contains("key="));
        assertThrows(IllegalArgumentException.class, () -> YouTube.playlistItems("x&key=y"));
        assertTrue(YouTube.plausibleKey("AIzaSyA-example_key_0123456789abcdefghi")); assertFalse(YouTube.plausibleKey("hello world"));
        assertEquals("quotaExceeded", YouTube.reason(Json.o("error", Json.o("errors", Json.a(Json.o("reason", "quotaExceeded"))))));
    }
    @Test public void musicDoesNotBurstIntoLifeAfterALongTimeAway() {
        playing(); yt.hold("background", true); now += 5 * 60_000; yt.tick(); yt.hold("background", false); assertEquals("back soon: carries on", "play", last());
        yt.hold("background", true); now += YouTubeSession.PAUSED_KEEP_MS + 1; yt.hold("background", false);
        assertEquals("back much later: waits to be asked", "pause", last()); assertFalse(yt.wanted());
        yt.play(); yt.hold("background", true); now += YouTubeSession.PAUSED_KEEP_MS + 1; yt.tick();
        assertEquals("memory is freed while away", "close", last()); assertTrue(yt.canResume());
    }
    @Test public void nothingStartsAfterTheSourceIsSwitched() {
        List<Runnable> slow = new ArrayList<>();
        yt = new YouTubeSession(new YouTubeSession.Player() {
            @Override public void load(String id, double at) { commands.add(id); } @Override public void play() {} @Override public void pause() {} @Override public void volume(int p) {} @Override public void close() {}
        }, this::answer, slow::add, Runnable::run, () -> now, () -> {}, "", s -> {});
        yt.setKeyed(true); found = Collections.singletonList(video("first", "First", "A - Topic", "PT3M"));
        yt.playSong("First", "A"); yt.dispose(); slow.forEach(Runnable::run); assertFalse(yt.playSong("First", "A")); yt.play(); yt.playItem(named("Second", "B - Topic"));
        assertTrue(commands.toString(), commands.isEmpty()); assertFalse(yt.alive());
    }
    @Test public void theTestVideoNeedsNoKeyAndLeavesNoTrace() {
        yt.setKeyed(false); yt.playTest("aqz-KE-bpKQ", "Test video"); assertEquals("load aqz-KE-bpKQ", last()); yt.onState(1);
        assertTrue(yt.playing()); assertTrue(yt.recent().isEmpty()); assertEquals("", saved == null ? "" : saved);
        yt.onState(0); assertFalse("it does not lead on to other videos", yt.wanted()); assertEquals(0, searches());
    }
    @Test public void aVideoThatBuffersOnAndOffForEverIsReported() {
        found = Collections.singletonList(video("toxic", "Toxic", "Britney Spears - Topic", "PT3M19S")); yt.playSong("Toxic", "Britney Spears");
        for (int i = 0; i < 12; i++) { yt.onState(3); now += 4000; yt.tick(); yt.onState(-1); now += 1000; yt.tick(); }
        assertEquals("a minute of adverts is not a fault", Problem.NONE, yt.problem());
        for (int i = 0; i < 7; i++) { yt.onState(3); now += 4000; yt.tick(); yt.onState(-1); now += 1000; yt.tick(); }
        assertEquals(Problem.STUCK, yt.problem());
        yt.play(); yt.onState(1); assertEquals(Problem.NONE, yt.problem()); now += 60_000; yt.onState(3); now += 20_000; yt.tick();
        assertEquals("a pause for breath mid-song is given time", Problem.NONE, yt.problem());
    }
    @Test public void theNextSongFollowsEvenWhenThePlayerSaysPausedBeforeEnded() {
        playlist = Arrays.asList(video("a", "A - One", "A", "PT4M"), video("b", "B - Two", "B", "PT5M"), video("c", "C - Three", "C", "PT5M"), video("d", "D - Four", "D", "PT5M"), video("e", "E - Five", "E", "PT5M"));
        yt.playMix("chill house", false); yt.onState(1); int before = commands.size();
        yt.onState(2); now += 40; yt.onState(0); assertEquals("moves on", before + 1, commands.size()); assertTrue(last().startsWith("load ")); assertTrue(yt.wanted());
        yt.onState(1); before = commands.size(); yt.pause(); yt.onState(2); now += 40; yt.onState(0);
        assertEquals("a song paused on purpose does not", before + 1, commands.size()); assertEquals("pause", last());
        yt.play(); yt.onState(1); yt.onState(2); now += 60_000; before = commands.size(); yt.onState(0); assertEquals("nor one paused on the video itself a while ago", before, commands.size());
    }

    // ------------------------------------------------------------ favourites

    private static final long DAY = 24 * 3600_000L;
    private String hearts = "";
    private void reopen() { yt = open(); yt.restoreFavourites(hearts, s -> hearts = s); yt.setRegion("GB"); yt.setKeyed(true); }
    private Song keep(String key, String title) { Song s = YouTube.song(video(key, title, "Oasis - Topic", "PT4M"), title, "Oasis - Topic", 240_000); yt.setFavourite(s, true); return s; }

    @Test public void favouritesAreKeptAndPlayed() {
        reopen(); assertFalse(yt.playFavourites());
        Song a = keep("a", "Wonderwall"), b = keep("b", "Supersonic"); keep("c", "Live Forever"); keep("c", "Live Forever");
        assertEquals(3, yt.favouriteCount()); reopen(); assertEquals(3, yt.favourites().size()); assertEquals("newest first", "Live Forever", yt.favourites().get(0).title);
        yt.playFavourite(yt.favourites().get(1)); assertEquals("load b", last()); yt.next(); assertEquals("load a", last()); yt.next(); assertEquals("round again", "load c", last());
        assertTrue(yt.playFavourites()); java.util.Set<String> played = new HashSet<>();
        for (int i = 0; i < 3; i++) { played.add(yt.current().id); yt.next(); }
        assertEquals(3, played.size()); assertEquals("no searches used", 0, searches());
        yt.setFavourite(b, false); reopen(); assertFalse(yt.isFavourite(b)); assertTrue(yt.isFavourite(a));
        yt.playTest("aqz-KE-bpKQ", "Test"); assertNull(yt.favouritable());
    }
    @Test public void favouritesAreCheckedAgainAndNeverForgotten() {
        reopen(); keep("a", "Wonderwall"); String b = keep("b", "Supersonic").id; reopen(); requests.clear();
        now += 3 * DAY; reopen(); assertEquals("checked lately", 0, requests.size());
        now += 5 * DAY; catalogue.remove(b); reopen(); assertEquals(1, requests.size()); assertEquals(1, yt.favourites().size()); assertEquals("its place is kept", 2, yt.favouriteCount());
        requests.clear(); yt.checkFavourites(); reopen(); assertEquals("and not asked about every time", 0, requests.size());
        now += 40 * DAY; failure = new java.io.IOException(); reopen(); assertEquals("too old to show", 0, yt.favourites().size()); assertEquals(2, yt.favouriteCount());
        yt.playFavourites(); assertEquals(Problem.OFFLINE, yt.problem());
        failure = null; video("b", "Supersonic", "Oasis - Topic", "PT4M"); assertTrue(yt.playFavourites()); assertTrue(yt.alive()); assertEquals(2, yt.favourites().size());
        hearts = "[{\"id\":3},7,{\"id\":\"aaaaaaaaaaa\",\"at\":\"x\"}]"; failure = new java.io.IOException(); reopen(); assertEquals(1, yt.favouriteCount()); hearts = "rubbish"; reopen(); assertEquals(0, yt.favouriteCount());
    }
    @Test public void thereIsAnEndToFavourites() {
        reopen(); for (int i = 0; i < 200; i++) assertTrue(yt.setFavourite(YouTube.song(String.format("%011d", i), "Song " + i, "x", 200_000), true));
        assertFalse(yt.setFavourite(YouTube.song("zzzzzzzzzzz", "Song", "x", 200_000), true)); requests.clear(); yt.checkFavourites(); assertEquals(4, requests.size());
    }
    @Test public void askingForFavourites() {
        for (String s : new String[]{"my favourites", "Favorites", "our favourite songs", "mis favoritas", "mis canciones favoritas", "Play my favourites"}) assertTrue(s, YouTubeSession.meansFavourites(s));
        for (String s : new String[]{"Favourite", "My Favourite Things", "My Favourite Game", "Mi favorita", "Favourite Worst Nightmare"}) assertFalse(s, YouTubeSession.meansFavourites(s));
    }

    // ------------------------------------------------------------ saved playlists

    private String lists = "";
    private void reopenLists() { yt = open(); yt.restorePlaylists(lists, s -> lists = s); yt.setRegion("GB"); yt.setKeyed(true); }
    private void five() { playlist = Arrays.asList(video("a", "A - One", "A", "PT4M"), video("b", "B - Two", "B", "PT5M"), video("c", "C - Three", "C", "PT5M"), video("d", "D - Four", "D", "PT5M"), video("e", "E - Five", "E", "PT5M")); }
    @Test public void aMixThatPlaysCanBeSavedAndAskedForByName() {
        five(); reopenLists(); assertEquals("", yt.playingList());
        yt.playMix("chill house", false); String id = yt.playingList(); assertEquals("PL0123456789", id);
        assertEquals(YouTubeSession.Kept.SAVED, yt.savePlaylist(id, "  Chill \n house ", false)); assertFalse("no details from Google are stored", lists.contains("Mix"));
        reopenLists(); assertEquals("Chill house", yt.playlists().get(0).name); requests.clear();
        for (String said : new String[]{"chill house", "my Chill House playlist", "mi lista de chill house", "house chill"}) assertNotNull(said, yt.named(said));
        assertNull(yt.named("chill")); assertNull(yt.named("deep house")); assertEquals(1, yt.matching("chill").size()); assertEquals(0, yt.matching("jazz").size()); assertEquals(0, yt.matching("").size());
        assertTrue(yt.playPlaylist(yt.named("chill house"))); assertTrue(last().startsWith("load ")); assertEquals("no searches used", 0, searches()); assertEquals(id, yt.playingList());
        yt.playItem(named("Song", "B - Topic")); assertEquals("a single song is not a playlist", "", yt.playingList());
    }
    @Test public void namesOfPlaylistsStayApart() {
        reopenLists(); String a = "PLaaaaaaaaaa", b = "PLbbbbbbbbbb";
        yt.savePlaylist(a, "Acústico español", false);
        assertEquals(YouTubeSession.Kept.NAME_TAKEN, yt.savePlaylist(b, "acustico Español", false)); assertNull(yt.saved(b));
        assertEquals(YouTubeSession.Kept.SAVED, yt.savePlaylist(a, "Dinner", false)); assertEquals("renamed", 1, yt.playlists().size());
        yt.savePlaylist(b, "Party", false); assertEquals(YouTubeSession.Kept.SAVED, yt.savePlaylist(a, "party", true)); assertEquals("takes the name over", 1, yt.playlists().size()); assertNull(yt.saved(b));
        for (String bad : new String[]{"", "  ", null, "!!", "my favourites"}) assertEquals(YouTubeSession.Kept.BAD_NAME, yt.savePlaylist(b, bad, false));
        assertEquals(YouTubeSession.Kept.BAD_NAME, yt.savePlaylist("x&key=y", "Name", false));
        yt.removePlaylist(yt.saved(a)); reopenLists(); assertTrue(yt.playlists().isEmpty());
        for (int i = 0; i < 50; i++) assertEquals(YouTubeSession.Kept.SAVED, yt.savePlaylist("PL000000000" + i, "Number " + i, false));
        assertEquals(YouTubeSession.Kept.FULL, yt.savePlaylist(a, "One more", false)); assertEquals("room for a replacement", YouTubeSession.Kept.SAVED, yt.savePlaylist(a, "Number 7", true)); assertEquals(50, yt.playlists().size());
        for (String bad : new String[]{"rubbish", "{}", "[3,{\"id\":\"x\"},{\"id\":\"PLaaaaaaaaaa\"}]"}) { lists = bad; reopenLists(); assertTrue(yt.playlists().isEmpty()); }
    }
    @Test public void allOfALongPlaylistGetsItsTurn() {
        playlist = new ArrayList<>(); for (int i = 0; i < 180; i++) playlist.add(video("n" + i + "x", "Artist - Song " + i, "Artist", "PT4M"));
        reopenLists(); yt.savePlaylist("PLaaaaaaaaaa", "Long", false); yt.playPlaylist(yt.named("long"));
        assertEquals("four pages and one lookup", 5, requests.size());
        java.util.Set<String> heard = new HashSet<>(); for (int i = 0; i < 50; i++) { heard.add(yt.current().id); yt.next(); }
        assertEquals(50, heard.size()); assertTrue("not only the first page", heard.stream().anyMatch(id -> playlist.indexOf(id) >= 50));
    }
    @Test public void aPlaylistThatHasGoneIsExplained() {
        reopenLists(); yt.savePlaylist("PLaaaaaaaaaa", "Gone", false);
        failure = new YouTubeSession.ApiException(404, "playlistNotFound"); yt.playPlaylist(yt.named("gone")); assertEquals(Problem.NO_LIST, yt.problem()); assertEquals(Problem.NO_LIST, yt.checkPlaylist("PLaaaaaaaaaa"));
        failure = new YouTubeSession.ApiException(403, "playlistItemsNotAccessible"); assertEquals(Problem.NO_LIST, yt.checkPlaylist("PLaaaaaaaaaa"));
        failure = new java.io.IOException(); assertEquals(Problem.OFFLINE, yt.checkPlaylist("PLaaaaaaaaaa"));
        failure = null; playlist = new ArrayList<>(); assertEquals(Problem.NO_LIST, yt.checkPlaylist("PLaaaaaaaaaa")); assertEquals("still saved", 1, yt.playlists().size());
        five(); assertEquals(Problem.NONE, yt.checkPlaylist("PLaaaaaaaaaa"));
    }
    @Test public void playlistLinksAreRecognised() {
        for (String link : new String[]{"https://youtube.com/playlist?list=PL0123456789&si=abc", "https://www.youtube.com/watch?v=M7lc1UVf-VE&list=PL0123456789&index=2", "https://music.youtube.com/playlist?list=PL0123456789", "Listen to this: https://youtu.be/M7lc1UVf-VE?list=PL0123456789 good"})
            assertEquals(link, "PL0123456789", YouTube.playlistIn(link));
        for (String link : new String[]{null, "", "chill house", "https://www.youtube.com/watch?v=M7lc1UVf-VE", "https://example.com/?list=PL0123456789", "https://notyoutube.com/playlist?list=PL0123456789", "https://youtube.com/playlist?list=LL"})
            assertEquals(link, "", YouTube.playlistIn(link));
    }
    @Test public void namesAreSuggestedFromTitles() {
        String[][] t = {{"Chill House Mix 2026 🌴 | Summer Vibes", "Chill House Mix 2026"}, {"Guitarra Española - Relajante", "Guitarra Española"}, {"🔥🔥 | Party!!", "Party"}, {"(Official) Jazz", "Official Jazz"}, {"Lo-fi & chill", "Lo-fi & chill"}, {"", ""}, {null, ""}, {"💃", ""}};
        for (String[] x : t) assertEquals(x[0], x[1], YouTube.shortName(x[0]));
        String cut = YouTube.shortName("The very best acoustic Spanish songs for long Sunday mornings"); assertTrue(cut.length() <= 40); assertTrue(cut.startsWith("The very best acoustic")); assertFalse(cut.endsWith(" "));
        assertEquals("", yt.suggestName("PLaaaaaaaaaa"));
    }
    @Test public void songLinksAreRecognisedAndLookedUp() {
        for (String link : new String[]{"https://youtu.be/M7lc1UVf-VE?si=abc", "https://www.youtube.com/watch?v=M7lc1UVf-VE", "https://music.youtube.com/watch?v=M7lc1UVf-VE&si=x", "https://m.youtube.com/watch?app=desktop&v=M7lc1UVf-VE", "Hear this https://youtube.com/shorts/M7lc1UVf-VE now", "https://www.youtube.com/watch?v=M7lc1UVf-VE&list=PL0123456789"})
            assertEquals(link, "M7lc1UVf-VE", YouTube.songIn(link));
        for (String link : new String[]{null, "", "toxic", "https://youtube.com/playlist?list=PL0123456789", "https://example.com/watch?v=M7lc1UVf-VE", "https://youtu.be/short", "https://youtu.be/M7lc1UVf-VEtoolong", "https://notyoutu.be.example/M7lc1UVf-VE"})
            assertEquals(link, "", YouTube.songIn(link));
        String id = video("toxic", "Britney Spears - Toxic (Official HD Video)", "BritneySpearsVEVO", "PT3M31S");
        assertEquals("Toxic", yt.lookUp(id).song.title); assertEquals(Problem.NONE, yt.lookUp(id).problem); assertEquals(0, searches());
        assertEquals("gone, private or blocked here", Problem.BLOCKED, yt.lookUp("zzzzzzzzzzz").problem); failure = new java.io.IOException(); assertEquals(Problem.OFFLINE, yt.lookUp(id).problem); assertNull(yt.lookUp(id).song);
    }
}
