package org.echoreborn.display.core.audio;

import org.junit.Test;

import static org.junit.Assert.*;

public class VoiceLevelTest {
    private static byte[] tone(double peak, double seconds) {
        byte[] b = new byte[2 * (int) (24000 * seconds)];
        for (int i = 0; i < b.length / 2; i++) { int v = (int) (32767 * peak * Math.sin(2 * Math.PI * 1000 * i / 24000)); b[2 * i] = (byte) v; b[2 * i + 1] = (byte) (v >> 8); }
        return b;
    }
    private static int peak(byte[] b, int from) { int m = 0; for (int i = from; i + 1 < b.length; i += 2) m = Math.max(m, Math.abs((short) (b[i] & 255 | b[i + 1] << 8))); return m; }
    private static float level(byte[] b) { VoiceLevel v = new VoiceLevel(); v.match(b, 0, 0); return v.learn(0); }

    @Test public void aSoftVoiceIsBroughtUpToTheOther() {
        float soft = level(tone(.06, 2)), loud = level(tone(.16, 2)); assertTrue(soft < loud - 8 && loud > VoiceLevel.TARGET);
        byte[] out = new VoiceLevel().match(tone(.06, 1), soft, loud);
        assertEquals("from the first word", .16 * 32767, peak(out, 0), 120);
    }
    @Test public void unknownVoicesRiseWithoutAJump() {
        byte[] in = tone(.06, 3); VoiceLevel v = new VoiceLevel(); byte[] out = new byte[0]; int first = 0;
        for (int i = 0; i < 30; i++) { out = v.match(java.util.Arrays.copyOfRange(in, i * 4800, (i + 1) * 4800), 0, 0); if (i == 0) first = peak(out, 0); }
        assertEquals(.06 * 32767, first, 40); assertEquals(VoiceLevel.TARGET, level(loop(out)), .6);
    }
    private static byte[] loop(byte[] b) { byte[] o = new byte[b.length * 20]; for (int i = 0; i < 20; i++) System.arraycopy(b, 0, o, i * b.length, b.length); return o; }
    @Test public void aLoudVoiceIsLeftAlone() { byte[] in = tone(.4, 1); assertSame(in, new VoiceLevel().match(in, level(in), -25)); }
    @Test public void raisedPeaksNeverWrapRound() {
        byte[] in = tone(.9, .5), out = new VoiceLevel().match(in, -30, 0);
        for (int i = 0; i < in.length; i += 2) assertTrue((short) (in[i] & 255 | in[i + 1] << 8) * (short) (out[i] & 255 | out[i + 1] << 8) >= 0);
    }
    @Test public void silenceAndScrapsTeachNothing() { assertEquals(0, level(new byte[96000]), 0); assertEquals(0, level(tone(.1, .3)), 0); }
}
