package org.echoreborn.display.core.setup;

import org.echoreborn.display.core.util.Json;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * A page for phones on the home Wi-Fi, open only while its code is on the
 * screen. It takes recipes, shopping and the keys and logins that would be
 * painful to type on the display.
 *
 * A home device cannot have an https certificate, so the page encrypts what it
 * sends with the code itself. The code is in the part of the scanned address
 * that phones never send, so listening to the network reveals nothing. This does
 * not protect against someone who can alter traffic on the Wi-Fi, which is why
 * the page says to use it at home only.
 */
public final class PhoneLink implements AutoCloseable {
    /** Receives one delivery on a background thread. Returns what to tell the phone, or throws IllegalArgumentException with the reason. */
    public interface Inbox { String accept(String kind, Map<String, Object> fields); }

    public static final long OPEN_MS = 10 * 60_000;
    private static final int MAX_BODY = 200_000, MAX_WRONG = 40;
    private static final String LETTERS = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";

    private final ServerSocket server;
    private final String code, page;
    private final Inbox inbox;
    private final Runnable ended;
    private final LongSupplier elapsed;
    private final long deadline;
    private final boolean spanish;
    private final byte[] encryptKey, verifyKey;
    private final Set<String> seen = new HashSet<>();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final ExecutorService workers = new ThreadPoolExecutor(0, 6, 5, TimeUnit.SECONDS, new SynchronousQueue<>(), r -> { Thread t = new Thread(r, "phone-page"); t.setDaemon(true); return t; });
    private int wrong;

    public PhoneLink(InetAddress address, boolean spanish, LongSupplier elapsed, Inbox inbox, Runnable ended) throws IOException {
        this.inbox = inbox; this.ended = ended; this.elapsed = elapsed; this.spanish = spanish;
        SecureRandom random = new SecureRandom();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 12; i++) b.append(LETTERS.charAt(random.nextInt(32)));
        code = b.toString();
        byte[] key = sha(("echo-reborn/1/" + code).getBytes(StandardCharsets.UTF_8));
        encryptKey = hmac(key, "encrypt".getBytes(StandardCharsets.UTF_8)); verifyKey = hmac(key, "verify".getBytes(StandardCharsets.UTF_8));
        try (InputStream in = PhoneLink.class.getResourceAsStream("phone.html")) {
            if (in == null) throw new IOException("Page missing");
            page = new String(all(in, 200_000), StandardCharsets.UTF_8);
        }
        server = new ServerSocket();
        server.bind(new InetSocketAddress(address, 0));
        server.setSoTimeout(1000);
        deadline = elapsed.getAsLong() + OPEN_MS;
    }

    /** For people typing: the address and, separately, the code. */
    public String address() { return server.getInetAddress().getHostAddress() + ":" + server.getLocalPort(); }
    public String code() { return code.substring(0, 4) + "-" + code.substring(4, 8) + "-" + code.substring(8); }
    /** For the camera: everything, opening at one part of the page ("recipe") if given. */
    public String link(String part) { return "http://" + address() + "/#" + code + (part.isEmpty() ? "" : "." + part); }

    public void start() {
        Thread t = new Thread(() -> {
            try {
                while (!closed.get() && elapsed.getAsLong() < deadline) {
                    Socket s;
                    try { s = server.accept(); } catch (SocketTimeoutException quiet) { continue; } catch (IOException gone) { if (closed.get()) break; pause(); continue; }
                    if (!home(s.getInetAddress())) { s.close(); continue; }
                    try { workers.execute(() -> { try { s.setSoTimeout(4000); handle(s); } catch (IOException | RuntimeException ignored) { /* the phone went away */ } finally { shut(s); } }); }
                    catch (java.util.concurrent.RejectedExecutionException busy) { shut(s); }
                }
            } catch (IOException ignored) { /* closing */ }
            finally { close(); ended.run(); }
        }, "phone-page-door");
        t.setDaemon(true); t.start();
    }
    private static void pause() { try { Thread.sleep(200); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }
    private static boolean home(InetAddress a) { return a.isSiteLocalAddress() || a.isLoopbackAddress(); }
    private static void shut(Socket s) { try { s.close(); } catch (IOException ignored) { } }

    @Override public void close() {
        if (!closed.compareAndSet(false, true)) return;
        try { server.close(); } catch (IOException ignored) { }
        // A reply already on its way, such as "Saved", still reaches the phone.
        workers.shutdown();
    }

    /** This device's address on the home network, or null. */
    public static InetAddress homeAddress() throws IOException {
        InetAddress other = null;
        for (Enumeration<NetworkInterface> all = NetworkInterface.getNetworkInterfaces(); all != null && all.hasMoreElements(); ) {
            NetworkInterface n = all.nextElement();
            if (!n.isUp() || n.isLoopback()) continue;
            for (InetAddress a : Collections.list(n.getInetAddresses())) if (a instanceof Inet4Address && a.isSiteLocalAddress()) {
                if (n.getName().startsWith("wlan") || n.getName().startsWith("wifi")) return a;
                if (other == null) other = a;
            }
        }
        return other;
    }

    // ------------------------------------------------------------ the page

    private void handle(Socket socket) throws IOException {
        InputStream in = socket.getInputStream(); OutputStream out = socket.getOutputStream();
        String request = line(in, 2048);
        if (request == null) return;
        String[] parts = request.split(" ");
        if (parts.length != 3) return;
        int length = -1, headers = 0; String header;
        while ((header = line(in, 8192)) != null && !header.isEmpty()) {
            if (++headers > 60) return;
            int colon = header.indexOf(':');
            if (colon < 1) continue;
            if (header.substring(0, colon).trim().equalsIgnoreCase("content-length")) try { length = Integer.parseInt(header.substring(colon + 1).trim()); } catch (NumberFormatException e) { return; }
        }
        if (parts[0].equals("GET") && (parts[1].equals("/") || parts[1].startsWith("/?"))) {
            byte[] n = new byte[16]; new SecureRandom().nextBytes(n);
            String nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(n);
            reply(out, 200, "text/html; charset=utf-8", page.replace("{{NONCE}}", nonce).replace("{{LANG}}", spanish ? "es" : "en"),
                    "Content-Security-Policy: default-src 'none'; style-src 'nonce-" + nonce + "'; script-src 'nonce-" + nonce + "'; connect-src 'self'; form-action 'none'; base-uri 'none'; frame-ancestors 'none'\r\n");
        } else if (parts[0].equals("POST") && parts[1].equals("/send")) {
            if (length < 1 || length > MAX_BODY) { answer(out, false, spanish ? "Demasiado largo." : "That is too long."); return; }
            byte[] body = new byte[length];
            for (int at = 0; at < length; ) { int got = in.read(body, at, length - at); if (got < 0) return; at += got; }
            receive(out, new String(body, StandardCharsets.UTF_8));
        } else reply(out, 404, "text/plain", "Not found", "");
    }
    private void receive(OutputStream out, String body) throws IOException {
        if (closed.get()) return;
        String text = open(body);
        if (text == null) {
            boolean enough; synchronized (this) { enough = ++wrong >= MAX_WRONG; }
            answer(out, false, spanish ? "El código no coincide. Vuelve a escanear la pantalla." : "The code doesn't match. Scan the display again.");
            if (enough) close();
            return;
        }
        String said; boolean ok = true;
        try {
            Object message = Json.parse(text);
            Map<String, Object> fields = Json.obj(Json.path(message, "fields"));
            said = inbox.accept(String.valueOf(Json.path(message, "kind")), fields == null ? Json.o() : fields);
        } catch (IllegalArgumentException e) { ok = false; said = e.getMessage(); }
        catch (RuntimeException e) { ok = false; said = null; }
        answer(out, ok, said == null ? (spanish ? "No ha funcionado. Inténtalo otra vez." : "That didn't work. Try again.") : said);
    }
    private static void answer(OutputStream out, boolean ok, String message) throws IOException { reply(out, 200, "application/json; charset=utf-8", Json.write(Json.o("ok", ok, "message", message)), ""); }
    private static void reply(OutputStream out, int status, String type, String body, String more) throws IOException {
        byte[] data = body.getBytes(StandardCharsets.UTF_8);
        out.write(("HTTP/1.1 " + status + (status == 200 ? " OK" : " Error") + "\r\nContent-Type: " + type + "\r\nContent-Length: " + data.length
                + "\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\n" + more + "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(data); out.flush();
    }
    private String line(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (int i = 0; i < limit; i++) {
            if (closed.get()) throw new IOException("Closed");
            int c = in.read();
            if (c < 0) return null;
            if (c == '\n') return new String(b.toByteArray(), StandardCharsets.ISO_8859_1);
            if (c != '\r') b.write(c);
        }
        throw new IOException("Line too long");
    }
    private static byte[] all(InputStream in, int most) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] b = new byte[8192]; int n;
        while ((n = in.read(b)) > 0) { out.write(b, 0, n); if (out.size() > most) throw new IOException("Too large"); }
        return out.toByteArray();
    }

    // ------------------------------------------------------------ the envelope: HMAC-SHA256 in counter mode, then a tag over all of it

    /** The message inside, or null if it was not made with this code, was altered, or has been sent before. */
    private String open(String body) {
        try {
            Object o = Json.parse(body);
            Base64.Decoder d = Base64.getDecoder();
            byte[] nonce = d.decode(String.valueOf(Json.path(o, "n"))), text = d.decode(String.valueOf(Json.path(o, "c"))), tag = d.decode(String.valueOf(Json.path(o, "t")));
            if (nonce.length != 16 || !MessageDigest.isEqual(tag, hmac(verifyKey, nonce, text))) return null;
            synchronized (this) { if (seen.size() > 500 || !seen.add(Arrays.toString(nonce))) return null; }
            stream(encryptKey, nonce, text);
            return new String(text, StandardCharsets.UTF_8);
        } catch (RuntimeException e) { return null; }
    }
    private static void stream(byte[] key, byte[] nonce, byte[] data) {
        for (int i = 0; i * 32 < data.length; i++) {
            byte[] s = hmac(key, nonce, new byte[]{(byte) (i >>> 24), (byte) (i >>> 16), (byte) (i >>> 8), (byte) i});
            for (int j = 0; j < 32 && i * 32 + j < data.length; j++) data[i * 32 + j] ^= s[j];
        }
    }
    /** What the page's own script does; used by tests. */
    static String seal(String code, String text, byte[] nonce) {
        byte[] key = sha(("echo-reborn/1/" + code.replace("-", "")).getBytes(StandardCharsets.UTF_8)), data = text.getBytes(StandardCharsets.UTF_8);
        stream(hmac(key, "encrypt".getBytes(StandardCharsets.UTF_8)), nonce, data);
        Base64.Encoder e = Base64.getEncoder();
        return Json.write(Json.o("n", e.encodeToString(nonce), "c", e.encodeToString(data), "t", e.encodeToString(hmac(hmac(key, "verify".getBytes(StandardCharsets.UTF_8)), nonce, data))));
    }
    private static byte[] sha(byte[] b) { try { return MessageDigest.getInstance("SHA-256").digest(b); } catch (GeneralSecurityException e) { throw new AssertionError(e); } }
    private static byte[] hmac(byte[] key, byte[]... parts) {
        try { Mac m = Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(key, "HmacSHA256")); for (byte[] p : parts) m.update(p); return m.doFinal(); }
        catch (GeneralSecurityException e) { throw new AssertionError(e); }
    }
}
