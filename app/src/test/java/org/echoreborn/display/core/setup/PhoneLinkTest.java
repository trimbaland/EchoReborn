package org.echoreborn.display.core.setup;

import org.echoreborn.display.core.util.Json;
import org.junit.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.Assert.*;

/** The page's own script is exercised in a real browser by tools/setup/phone-page.mjs; this covers the display's side of it. */
public class PhoneLinkTest {
    private final List<String> got = Collections.synchronizedList(new ArrayList<>());
    private final AtomicLong clock = new AtomicLong();
    private volatile boolean ended;
    private PhoneLink link;
    @Before public void open() throws Exception {
        link = new PhoneLink(InetAddress.getByName("127.0.0.1"), false, clock::get, (k, f) -> { got.add(k + " " + Json.write(f)); if (k.equals("bad")) throw new IllegalArgumentException("Not that one."); if (k.equals("odd")) throw new IllegalStateException("secret detail"); return "Done: " + k; }, () -> ended = true);
        link.start();
    }
    @After public void close() { link.close(); }
    private String http(String request) throws IOException {
        try (Socket s = new Socket("127.0.0.1", Integer.parseInt(link.address().split(":")[1]))) {
            s.setSoTimeout(6000); s.getOutputStream().write(request.getBytes(StandardCharsets.UTF_8)); s.getOutputStream().flush();
            ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] b = new byte[4096]; int n; while ((n = s.getInputStream().read(b)) > 0) out.write(b, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
    private String post(String body) throws IOException { return http("POST /send HTTP/1.1\r\nHost: x\r\nContent-Length: " + body.getBytes(StandardCharsets.UTF_8).length + "\r\n\r\n" + body); }
    private static byte[] nonce(int seed) { byte[] b = new byte[16]; new Random(seed).nextBytes(b); return b; }
    private String send(String code, String text, int seed) throws IOException { return post(PhoneLink.seal(code, text, nonce(seed))); }

    @Test public void deliversWhatWasSentAndNothingReadableTravels() throws Exception {
        String text = Json.write(Json.o("kind", "gemini", "fields", Json.o("key", "AIza-ñ-🍳-\"quoted\"")));
        String sealed = PhoneLink.seal(link.code(), text, nonce(1));
        assertFalse(sealed.contains("AIza")); assertFalse(new String(Base64.getDecoder().decode(String.valueOf(Json.path(Json.parse(sealed), "c"))), StandardCharsets.ISO_8859_1).contains("AIza"));
        assertTrue(post(sealed).contains("\"ok\":true"));
        assertEquals("gemini " + Json.write(Json.o("key", "AIza-ñ-🍳-\"quoted\"")), got.get(0));
        assertTrue("the same message again is refused", post(sealed).contains("\"ok\":false")); assertEquals(1, got.size());
    }
    @Test public void wrongCodesAndTamperingAreRefused() throws Exception {
        assertTrue(send("AAAA-BBBB-CCCC", "{\"kind\":\"x\"}", 2).contains("doesn't match"));
        String good = PhoneLink.seal(link.code(), "{\"kind\":\"town\"}", nonce(3)); Object o = Json.parse(good); byte[] c = Base64.getDecoder().decode(String.valueOf(Json.path(o, "c"))); c[2] ^= 1;
        assertTrue(post(Json.write(Json.o("n", Json.path(o, "n"), "c", Base64.getEncoder().encodeToString(c), "t", Json.path(o, "t")))).contains("\"ok\":false"));
        for (String junk : new String[]{"", "{}", "[]", "null", "{\"n\":1}", "{\"n\":\"!!\",\"c\":\"\",\"t\":\"\"}", "kind=x"}) if (!junk.isEmpty()) assertTrue(junk, post(junk).contains("\"ok\":false"));
        assertEquals(0, got.size());
        for (int i = 0; i < 40; i++) try { send("AAAA-BBBB-CCCC", "{}", 100 + i); } catch (IOException closing) { break; }
        for (int i = 0; i < 40 && !ended; i++) Thread.sleep(50); assertTrue("guessing closes the page", ended);
    }
    @Test public void reasonsReachThePhoneButInnerDetailsDoNot() throws Exception {
        assertTrue(send(link.code(), "{\"kind\":\"bad\"}", 4).contains("Not that one."));
        String odd = send(link.code(), "{\"kind\":\"odd\",\"fields\":[1]}", 5); assertTrue(odd.contains("That didn't work")); assertFalse(odd.contains("secret"));
    }
    @Test public void thePageIsLockedDownAndHoldsNoSecrets() throws Exception {
        String page = http("GET / HTTP/1.1\r\nHost: x\r\n\r\n");
        assertTrue(page.startsWith("HTTP/1.1 200")); assertTrue(page.contains("Content-Security-Policy: default-src 'none'")); assertTrue(page.contains("Cache-Control: no-store"));
        assertFalse(page.contains(link.code())); assertFalse(page.contains(link.code().replace("-", ""))); assertFalse(page.contains("{{"));
        assertTrue(http("GET /../../etc/passwd HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 404")); assertTrue(http("GET /favicon.ico HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 404"));
        assertTrue(http("POST /send HTTP/1.1\r\nContent-Length: 999999999\r\n\r\n").contains("too long"));
        for (String odd : new String[]{"\r\n\r\n", "GET\r\n\r\n", "POST /send HTTP/1.1\r\nContent-Length: x\r\n\r\n"}) assertEquals("", http(odd));
    }
    @Test public void idleConnectionsDoNotHoldUpAnother() throws Exception {
        int port = Integer.parseInt(link.address().split(":")[1]); List<Socket> idle = new ArrayList<>();
        for (int i = 0; i < 4; i++) idle.add(new Socket("127.0.0.1", port));
        long from = System.nanoTime(); assertTrue(send(link.code(), "{\"kind\":\"a\"}", 6).contains("Done")); assertTrue(System.nanoTime() - from < 2_000_000_000L);
        for (Socket s : idle) s.close();
    }
    @Test public void closesByItself() throws Exception { clock.set(PhoneLink.OPEN_MS + 1); for (int i = 0; i < 60 && !ended; i++) Thread.sleep(50); assertTrue(ended); }
    @Test public void codesAreReadableAndFresh() {
        assertTrue(link.code().matches("[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}"));
        assertTrue(link.link("recipe").matches("http://127\\.0\\.0\\.1:\\d+/#[0-9A-Z]{12}\\.recipe"));
    }
}
