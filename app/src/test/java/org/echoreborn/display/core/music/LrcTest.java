package org.echoreborn.display.core.music;
import org.junit.Test;
import static org.junit.Assert.*;
public class LrcTest {
    @Test public void timestampOrderingAndOffset() {
        Lrc l=Lrc.parse("[offset:-100]\n[00:03.5]Third\n[00:01.25][00:02.0]First\n[ar:Demo]\n[00:90]invalid");
        assertEquals(3,l.lines.size());
        assertEquals(-1,l.current(1349)); assertEquals(0,l.current(1350));
        assertEquals("First",l.textAt(1)); assertEquals("Third",l.textAt(l.current(3600)));
    }
    @Test public void aPositiveOffsetMeansSooner() {
        Lrc l=Lrc.parse("[offset:500]\n[00:03.00]A"); assertEquals(2500,l.lines.get(0).timeMs);
    }
    @Test public void movedLinesAndTheTimeToTheNextOne() {
        Lrc l=Lrc.parse("[00:01.00]A\n[00:05.00]B").shifted(20_000);
        assertEquals(-1,l.current(20_999)); assertEquals("A",l.textAt(l.current(21_000)));
        assertEquals(3000,l.untilNext(22_000)); assertEquals(-1,l.untilNext(30_000));
    }
    @Test public void emptyAndMissingLyrics() {
        assertTrue(Lrc.parse(null).lines.isEmpty()); assertEquals("",Lrc.EMPTY.textAt(-1));
    }
    @Test public void actualTrackIsNotRequestAndAdIsExcluded() {
        TrackState t=new TrackState("Actual","Artist","Album",5000,7000,true,false);
        assertEquals(5000,t.positionMs);assertTrue(t.canLookupLyrics());
        assertFalse(new TrackState("Advertisement","Artist","",5000,0,true,true).canLookupLyrics());
        assertFalse(TrackState.EMPTY.hasTrack());
        assertNotEquals(t.signature(),new TrackState("Different","Artist","Album",5000,0,true,false).signature());
    }
}
