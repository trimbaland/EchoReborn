package org.echoreborn.display.core.setup;

import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import static org.junit.Assert.*;

/** Every size was read back with zxing-cpp when this was written; the fingerprints below are of those codes. */
public class QrTest {
    static String print(Qr q) throws Exception {
        StringBuilder b = new StringBuilder(); for (int y = 0; y < q.size; y++) for (int x = 0; x < q.size; x++) b.append(q.dark(x, y) ? '1' : '0');
        StringBuilder h = new StringBuilder(); for (byte c : MessageDigest.getInstance("SHA-256").digest(b.toString().getBytes(StandardCharsets.US_ASCII))) h.append(String.format("%02x", c)); return q.size + " " + h.substring(0, 16);
    }
    static String text(int bytes) { StringBuilder b = new StringBuilder("http://192.168.1.50:40123/#"); while (b.length() < bytes) b.append((char) ('A' + b.length() * 7 % 26)); return b.substring(0, bytes); }
    @Test public void codesHaveNotChanged() throws Exception {
        assertEquals("29 00913ed48912ca21", print(Qr.of(text(40)))); assertEquals("53 b4d9cb524fbf254c", print(Qr.of(text(200)))); assertEquals("97 65e0c380b4e0a7d5", print(Qr.of(text(800))));
    }
    @Test public void tooLongIsRefused() { assertNotNull(Qr.of(text(Qr.MAX_BYTES))); assertNull(Qr.of(text(900))); }
}
