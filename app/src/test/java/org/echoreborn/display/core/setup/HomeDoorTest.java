package org.echoreborn.display.core.setup;

import org.echoreborn.display.core.util.Json;
import org.junit.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.Assert.*;

/** A phone and a display talking over a real socket. */
public class HomeDoorTest {
    private final List<String> got = Collections.synchronizedList(new ArrayList<>());
    private final List<HomeDoor.Phone> phones = Collections.synchronizedList(new ArrayList<>());
    private HomeDoor door; private PhoneLink page;
    private HomeDoor.Phone find(String id) { synchronized (phones) { for (HomeDoor.Phone p : phones) if (p.id.equals(id)) return p; } return null; }
    private HomeDoor open() throws IOException {
        HomeDoor d = new HomeDoor(0, this::find, (from, kind, f) -> {
            if (!kind.equals("hello")) got.add(from.name + " " + kind + " " + Json.write(f));
            if (kind.equals("bad")) throw new IllegalArgumentException("Ya hay una lista con ese nombre."); if (kind.equals("odd")) throw new IllegalStateException("secret detail");
            return "Saved 🎶";
        });
        d.start(); return d;
    }
    @Before public void start() throws Exception {
        door = open();
        page = new PhoneLink(InetAddress.getByName("127.0.0.1"), false, new AtomicLong()::get, (kind, f) -> { assertEquals("link", kind); phones.add(new HomeDoor.Phone((String) f.get("id"), (String) f.get("name"), HomeDoor.key((String) f.get("key")))); return "Linked."; }, () -> {});
        page.start();
    }
    @After public void stop() { page.close(); door.close(); }
    private DisplayClient join(String name) throws IOException { return DisplayClient.link(page.address(), page.code().replace("-", ""), name, door.port()); }

    @Test public void linkedOnceThenSharesWithoutACode() throws Exception {
        DisplayClient phone = join("Galaxy S24"); page.close();
        DisplayClient.Reply r = phone.send("m1", "playlist", Json.o("text", "https://youtube.com/playlist?list=PL1", "name", "Acústico"));
        assertTrue(r.ok); assertEquals("Saved 🎶", r.message); assertEquals("Galaxy S24 playlist {\"text\":\"https://youtube.com/playlist?list=PL1\",\"name\":\"Acústico\"}", got.get(0));
        assertTrue("sent again after a lost answer", phone.send("m1", "playlist", Json.o()).ok); assertEquals("done once", 1, got.size());
        assertEquals("Ya hay una lista con ese nombre.", phone.send("m2", "bad", Json.o()).message); assertFalse(phone.send("m2", "bad", Json.o()).ok); assertEquals("a refusal can be tried again", 3, got.size());
        r = phone.send("m3", "odd", Json.o()); assertFalse(r.ok); assertEquals("", r.message);
    }
    @Test public void bothSidesRememberEachOther() throws Exception {
        DisplayClient phone = join("One"); String saved = HomeDoor.encode(new ArrayList<>(phones)); phones.clear(); phones.addAll(HomeDoor.decode(saved));
        DisplayClient again = DisplayClient.decode(phone.encode()); assertEquals(phone.id, again.id); assertArrayEquals(phone.key, again.key); assertEquals("127.0.0.1", again.host);
        assertTrue(phone.send("a", "x", Json.o()).ok);
        for (String junk : new String[]{"", "{}", "[]", "nonsense", "{\"host\":\"1.1.1.1\",\"id\":\"x\",\"key\":\"!!\"}"}) { assertNull(DisplayClient.decode(junk)); assertTrue(HomeDoor.decode(junk).isEmpty()); }
        assertEquals("one broken entry does not lose the others", 1, HomeDoor.decode("[{\"id\":\"short\"}," + saved.substring(1)).size());
    }
    @Test public void phonesAreForgottenOneAtATime() throws Exception {
        DisplayClient one = join("One"), two = join("Two"); phones.removeIf(p -> p.name.equals("One"));
        assertThrows(DisplayClient.UnknownPhone.class, () -> one.send("a", "x", Json.o())); assertTrue(two.send("b", "x", Json.o()).ok); assertEquals(1, got.size());
        DisplayClient liar = new DisplayClient("127.0.0.1", door.port(), two.id, HomeDoor.random(32)); assertThrows(DisplayClient.UnknownPhone.class, () -> liar.send("c", "x", Json.o())); assertEquals(1, got.size());
    }
    private Object raw(String request) throws IOException {
        try (Socket s = new Socket("127.0.0.1", door.port())) {
            s.setSoTimeout(6000); s.getOutputStream().write(request.getBytes(StandardCharsets.UTF_8)); ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] b = new byte[4096]; int n;
            while ((n = s.getInputStream().read(b)) > 0) out.write(b, 0, n); String all = new String(out.toByteArray(), StandardCharsets.UTF_8);
            return all.startsWith("HTTP/1.1 200") ? Json.parse(all.substring(all.indexOf("\r\n\r\n") + 4)) : null;
        }
    }
    private Object post(Object body) throws IOException { String s = body instanceof String ? (String) body : Json.write(body); return raw("POST /share HTTP/1.1\r\nContent-Length: " + s.getBytes(StandardCharsets.UTF_8).length + "\r\n\r\n" + s); }
    @Test public void recordedAndAlteredMessagesAreWorthNothing() throws Exception {
        DisplayClient phone = join("One"); String k = (String) Json.path(raw("GET /hello HTTP/1.1\r\n\r\n"), "k");
        Map<String, Object> m = HomeDoor.seal(phone.key, "phone", Base64.getDecoder().decode(k), "{\"id\":\"z\",\"kind\":\"shopping\",\"fields\":{\"text\":\"milk\"}}"); m.put("p", phone.id); m.put("k", k);
        assertFalse(Json.write(m).contains("milk")); Map<String, Object> bent = new LinkedHashMap<>(m); byte[] c = Base64.getDecoder().decode((String) m.get("c")); c[3] ^= 1; bent.put("c", Base64.getEncoder().encodeToString(c));
        assertEquals(true, Json.path(post(bent), "unknown")); assertEquals(0, got.size());
        Object said = post(m); assertNotNull(Json.path(said, "c")); assertEquals(1, got.size()); assertEquals("the same one again", true, Json.path(post(m), "stale")); assertEquals(1, got.size());
        String other = (String) Json.path(raw("GET /hello HTTP/1.1\r\n\r\n"), "k"); Map<String, Object> moved = new LinkedHashMap<>(m); moved.put("k", other); assertEquals("moved to a new challenge", true, Json.path(post(moved), "unknown"));
        byte[] n = Base64.getDecoder().decode((String) m.get("n")); assertNotNull(HomeDoor.unseal(phone.key, "display", n, said)); assertNull("tied to its question", HomeDoor.unseal(phone.key, "display", new byte[16], said)); assertNull(HomeDoor.unseal(phone.key, "phone", n, said));
        for (String junk : new String[]{"{}", "[]", "null", "x", "{\"p\":1,\"k\":2}", "{\"p\":\"" + phone.id + "\",\"k\":\"!\"}", "{\"p\":\"" + phone.id + "\",\"k\":\"\",\"n\":\"\",\"c\":\"\",\"t\":\"\"}"}) assertEquals(junk, true, Json.path(post(junk), "unknown"));
        for (String odd : new String[]{"GET / HTTP/1.1\r\n\r\n", "POST /share HTTP/1.1\r\nContent-Length: 999999999\r\n\r\n", "POST /send HTTP/1.1\r\nContent-Length: 2\r\n\r\n{}"}) assertNull(raw(odd));
        assertEquals(1, got.size());
    }
    @Test public void somethingElseAtTheOldAddressIsNotMistakenForTheDisplay() throws Exception {
        DisplayClient phone = join("One");
        try (ServerSocket other = new ServerSocket(0)) {
            Thread t = new Thread(() -> { for (int i = 0; i < 2; i++) try (Socket s = other.accept()) { s.getInputStream().read(new byte[4096]);
                String b = i == 0 ? "{\"k\":\"AAAAAAAAAAAAAAAAAAAAAA==\"}" : "{\"ok\":true,\"message\":\"Saved\",\"n\":\"AAAAAAAAAAAAAAAAAAAAAA==\",\"c\":\"e30=\",\"t\":\"AAAA\"}";
                s.getOutputStream().write(("HTTP/1.1 200 OK\r\n\r\n" + b).getBytes(StandardCharsets.UTF_8)); } catch (IOException e) { return; } }); t.start();
            assertThrows(IOException.class, () -> new DisplayClient("127.0.0.1", other.getLocalPort(), phone.id, phone.key).send("a", "x", Json.o()));
        }
        door.close(); assertThrows(IOException.class, () -> phone.send("a", "x", Json.o()));
    }
    @Test public void aWrongCodeLinksNothingAndOnlyHomeAddressesAreTried() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> DisplayClient.link(page.address(), "AAAABBBBCCCC", "One", door.port())); assertTrue(phones.isEmpty());
        assertTrue(DisplayClient.plausible("192.168.1.9:40000", "0123456789AB"));
        for (String at : new String[]{null, "", "8.8.8.8:80", "example.com:80", "192.168.1.9", "192.168.1.9:99999", "999.1.1.1:80"}) assertFalse(String.valueOf(at), DisplayClient.plausible(at, "0123456789AB"));
        for (String code : new String[]{null, "", "0123-4567-89AB", "0123456789ab"}) assertFalse(DisplayClient.plausible("192.168.1.9:40000", code));
    }
}
