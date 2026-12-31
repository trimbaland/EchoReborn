package org.echoreborn.display.core.setup;

import org.echoreborn.display.core.util.Json;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

/** The phone's side: links to a display with the code on its screen, then shares to it. Waits for answers, so never on the main thread. */
public final class DisplayClient {
    /** The display has forgotten this phone, or is another one. */
    public static final class UnknownPhone extends IOException { UnknownPhone() { super("Not linked"); } }
    public static final class Reply { public final boolean ok; public final String message; Reply(boolean ok, String message) { this.ok = ok; this.message = message; } }

    public final String host, id; final byte[] key;
    private final int port;
    public DisplayClient(String host, String id, byte[] key) { this(host, HomeDoor.PORT, id, key); }
    DisplayClient(String host, int port, String id, byte[] key) { this.host = host; this.port = port; this.id = id; this.key = key.clone(); }
    /** The same phone and display, found at another address. */
    public DisplayClient at(String newHost) { return new DisplayClient(newHost, port, id, key); }

    public String encode() { return Json.write(Json.o("host", host, "id", id, "key", Base64.getEncoder().encodeToString(key))); }
    /** Null if there is nothing usable. */
    public static DisplayClient decode(String saved) {
        try {
            Object o = Json.parse(saved); String host = Json.str(Json.path(o, "host")), id = Json.str(Json.path(o, "id"));
            return host == null || id == null ? null : new DisplayClient(host, id, HomeDoor.key(Json.str(Json.path(o, "key"))));
        } catch (RuntimeException e) { return null; }
    }

    /** What a link from the display's page must look like: a home address with its port, and a code. */
    public static boolean plausible(String address, String code) {
        if (address == null || code == null || !address.matches("\\d{1,3}(\\.\\d{1,3}){3}:\\d{2,5}") || !code.matches("[0-9A-Z]{12}")) return false;
        try { InetAddress a = InetAddress.getByName(address.split(":")[0]); return PhoneLink.home(a) && Integer.parseInt(address.split(":")[1]) < 65536; } catch (IOException e) { return false; }
    }
    /** Makes this phone's key and hands it over under the code on the screen. */
    public static DisplayClient link(String address, String code, String phoneName) throws IOException { return link(address, code, phoneName, HomeDoor.PORT); }
    static DisplayClient link(String address, String code, String phoneName, int doorPort) throws IOException {
        byte[] key = HomeDoor.random(32); String id = Base64.getUrlEncoder().withoutPadding().encodeToString(HomeDoor.random(16));
        String host = address.split(":")[0];
        Object said = ask(host, Integer.parseInt(address.split(":")[1]), "/send", PhoneLink.seal(code, Json.write(Json.o("kind", "link", "fields",
                Json.o("id", id, "name", phoneName, "key", Base64.getEncoder().encodeToString(key)))), HomeDoor.random(16)), 20_000);
        if (!Boolean.TRUE.equals(Json.path(said, "ok"))) throw new IllegalArgumentException(String.valueOf(Json.path(said, "message")));
        DisplayClient made = new DisplayClient(host, doorPort, id, key);
        // The page's answer proves nothing by itself; the display's door does.
        for (int i = 0; ; i++) try { made.send("hello", "hello", Json.o()); return made; }
        catch (IOException e) { if (i >= 5) throw e; try { Thread.sleep(400); } catch (InterruptedException stop) { throw new IOException("Interrupted"); } }
    }

    /** messageId is the same when the same thing is sent again, so it is never done twice. */
    public Reply send(String messageId, String kind, Map<String, Object> fields) throws IOException {
        for (int i = 0; ; i++) {
            Object challenge = Json.path(ask(host, port, "/hello", null, 4000), "k");
            if (!(challenge instanceof String)) throw new IOException("Not a display");
            byte[] k;
            try { k = Base64.getDecoder().decode((String) challenge); } catch (IllegalArgumentException e) { throw new IOException("Not a display"); }
            Map<String, Object> sealed = HomeDoor.seal(key, "phone", k, Json.write(Json.o("id", messageId, "kind", kind, "fields", fields)));
            sealed.put("p", id); sealed.put("k", challenge);
            Object said = ask(host, port, "/share", Json.write(sealed), 60_000);
            if (Boolean.TRUE.equals(Json.path(said, "stale")) && i < 2) continue;
            if (Boolean.TRUE.equals(Json.path(said, "unknown"))) throw new UnknownPhone();
            String text;
            try { text = HomeDoor.unseal(key, "display", Base64.getDecoder().decode((String) sealed.get("n")), said); } catch (RuntimeException e) { text = null; }
            if (text == null) throw new IOException("Not the linked display");
            Object reply = Json.parse(text);
            return new Reply(Boolean.TRUE.equals(Json.path(reply, "ok")), String.valueOf(Json.path(reply, "message")));
        }
    }
    private static Object ask(String host, int port, String path, String body, int waitMs) throws IOException {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, port), 2500); s.setSoTimeout(waitMs);
            byte[] data = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
            s.getOutputStream().write(((body == null ? "GET " : "POST ") + path + " HTTP/1.1\r\nHost: display\r\n" + (body == null ? "" : "Content-Type: application/json\r\nContent-Length: " + data.length + "\r\n") + "\r\n").getBytes(StandardCharsets.US_ASCII));
            s.getOutputStream().write(data); s.getOutputStream().flush();
            ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] b = new byte[4096]; int n; InputStream in = s.getInputStream();
            while ((n = in.read(b)) > 0) { out.write(b, 0, n); if (out.size() > 100_000) throw new IOException("Too large"); }
            String all = new String(out.toByteArray(), StandardCharsets.UTF_8); int at = all.indexOf("\r\n\r\n");
            if (!all.startsWith("HTTP/1.1 200") || at < 0) throw new IOException("No answer");
            try { return Json.parse(all.substring(at + 4)); } catch (RuntimeException e) { throw new IOException("Unreadable answer"); }
        }
    }
}
