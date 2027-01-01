package org.echoreborn.display.core.setup;

import org.echoreborn.display.core.util.Json;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * Takes what linked phones share, while the display is on. Each phone has its own
 * key, made when it was linked and sent under the code on the screen. Both sides
 * prove they hold it: the phone answers a fresh challenge, so a recorded message is
 * worth nothing later, and the display's reply is tied to that one message.
 */
public final class HomeDoor implements AutoCloseable {
    public static final int PORT = 47619;

    /** A phone that may share without a code. */
    public static final class Phone {
        public final String id, name; final byte[] key;
        public Phone(String id, String name, byte[] key) {
            if (id == null || !id.matches("[A-Za-z0-9_-]{16,40}") || key == null || key.length != 32) throw new IllegalArgumentException("Invalid phone");
            String n = name == null ? "" : name.replaceAll("[\\p{Cntrl}\\s]+", " ").trim();
            this.id = id; this.name = n.isEmpty() ? "Phone" : n.substring(0, Math.min(40, n.length())); this.key = key.clone();
        }
    }
    /** Receives one delivery on a background thread. Returns what to tell the phone, or throws IllegalArgumentException with the reason. */
    public interface Inbox { String accept(Phone from, String kind, Map<String, Object> fields); }

    private static final int MAX_BODY = 200_000, CHALLENGES = 64, REPLIES = 50;
    private static final long CHALLENGE_NS = 60_000_000_000L;

    private final ServerSocket server;
    private final Function<String, Phone> phones;
    private final Inbox inbox;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final ExecutorService workers = new ThreadPoolExecutor(0, 6, 5, TimeUnit.SECONDS, new SynchronousQueue<>(), r -> { Thread t = new Thread(r, "phone-door"); t.setDaemon(true); return t; });
    private final Map<String, Long> challenges = new LinkedHashMap<String, Long>() { @Override protected boolean removeEldestEntry(Map.Entry<String, Long> e) { return size() > CHALLENGES; } };
    /** A phone that heard no answer may send the same thing again; it is done once and answered twice. */
    private final Map<String, String> replies = new LinkedHashMap<String, String>() { @Override protected boolean removeEldestEntry(Map.Entry<String, String> e) { return size() > REPLIES; } };

    /** phones finds one by its id, or gives null; it is called on background threads. */
    public HomeDoor(int port, Function<String, Phone> phones, Inbox inbox) throws IOException {
        this.phones = phones; this.inbox = inbox;
        server = new ServerSocket();
        server.setReuseAddress(true);
        // Every address, so that the router giving the display a new one changes nothing. Only the home network is answered.
        server.bind(new InetSocketAddress(port));
    }
    public int port() { return server.getLocalPort(); }
    public void start() {
        Thread t = new Thread(() -> {
            while (!closed.get()) {
                Socket s;
                try { s = server.accept(); } catch (IOException gone) { if (closed.get()) return; try { Thread.sleep(200); } catch (InterruptedException e) { return; } continue; }
                if (!PhoneLink.home(s.getInetAddress())) { PhoneLink.shut(s); continue; }
                try { workers.execute(() -> { try { s.setSoTimeout(4000); handle(s); } catch (IOException | RuntimeException ignored) { /* the phone went away */ } finally { PhoneLink.shut(s); } }); }
                catch (java.util.concurrent.RejectedExecutionException busy) { PhoneLink.shut(s); }
            }
        }, "phone-door");
        t.setDaemon(true); t.start();
    }
    @Override public void close() {
        if (!closed.compareAndSet(false, true)) return;
        try { server.close(); } catch (IOException ignored) { }
        workers.shutdown();
    }

    private void handle(Socket socket) throws IOException {
        InputStream in = socket.getInputStream(); OutputStream out = socket.getOutputStream();
        String request = PhoneLink.line(in, 2048, closed), header;
        if (request == null) return;
        int length = -1, headers = 0;
        while ((header = PhoneLink.line(in, 8192, closed)) != null && !header.isEmpty()) {
            if (++headers > 60) return;
            if (header.toLowerCase(java.util.Locale.ROOT).startsWith("content-length:")) try { length = Integer.parseInt(header.substring(15).trim()); } catch (NumberFormatException e) { return; }
        }
        if (request.startsWith("GET /hello ")) { say(out, Json.o("k", challenge())); return; }
        if (!request.startsWith("POST /share ") || length < 1 || length > MAX_BODY) { PhoneLink.reply(out, 404, "text/plain", "Not found", ""); return; }
        byte[] body = new byte[length];
        for (int at = 0; at < length; ) { int got = in.read(body, at, length - at); if (got < 0) return; at += got; }
        receive(out, new String(body, StandardCharsets.UTF_8));
    }
    private static void say(OutputStream out, Map<String, Object> what) throws IOException { PhoneLink.reply(out, 200, "application/json; charset=utf-8", Json.write(what), ""); }
    private String challenge() {
        String k = Base64.getEncoder().encodeToString(random(16));
        synchronized (challenges) { challenges.put(k, System.nanoTime()); }
        return k;
    }
    private boolean fresh(String k) { Long at; synchronized (challenges) { at = challenges.remove(k); } return at != null && System.nanoTime() - at < CHALLENGE_NS; }

    private void receive(OutputStream out, String body) throws IOException {
        Object o; Phone phone; byte[] nonce; String text;
        try {
            o = Json.parse(body);
            phone = phones.apply(String.valueOf(Json.path(o, "p")));
            // A stranger and a phone that was forgotten hear the same.
            if (phone == null) { say(out, Json.o("unknown", true)); return; }
            String k = String.valueOf(Json.path(o, "k"));
            nonce = Base64.getDecoder().decode(String.valueOf(Json.path(o, "n")));
            text = unseal(phone.key, "phone", Base64.getDecoder().decode(k), o);
            if (text == null) { say(out, Json.o("unknown", true)); return; }
            if (!fresh(k)) { say(out, Json.o("stale", true)); return; }
        } catch (RuntimeException e) { say(out, Json.o("unknown", true)); return; }
        Object message = Json.parse(text);
        String id = phone.id + " " + Json.path(message, "id"), answer;
        synchronized (replies) { answer = replies.get(id); }
        if (answer == null) {
            String said; boolean ok = true;
            try { Map<String, Object> f = Json.obj(Json.path(message, "fields")); said = inbox.accept(phone, String.valueOf(Json.path(message, "kind")), f == null ? Json.o() : f); }
            catch (IllegalArgumentException e) { ok = false; said = e.getMessage(); }
            catch (RuntimeException e) { ok = false; said = null; }
            answer = Json.write(Json.o("ok", ok, "message", said == null ? "" : said));
            if (ok) synchronized (replies) { replies.put(id, answer); }
        }
        say(out, seal(phone.key, "display", nonce, answer));
    }

    // ------------------------------------------------------------ the envelope, as in PhoneLink but with a key for each direction

    static byte[] random(int n) { byte[] b = new byte[n]; new SecureRandom().nextBytes(b); return b; }
    private static byte[] part(byte[] key, String from, String use) { return PhoneLink.hmac(key, (from + " " + use).getBytes(StandardCharsets.UTF_8)); }
    /** bound is what this message answers: the challenge, or the other side's nonce. */
    static Map<String, Object> seal(byte[] key, String from, byte[] bound, String text) {
        byte[] nonce = random(16), data = text.getBytes(StandardCharsets.UTF_8);
        PhoneLink.stream(part(key, from, "encrypt"), nonce, data);
        Base64.Encoder e = Base64.getEncoder();
        return Json.o("n", e.encodeToString(nonce), "c", e.encodeToString(data), "t", e.encodeToString(PhoneLink.hmac(part(key, from, "verify"), bound, nonce, data)));
    }
    static String unseal(byte[] key, String from, byte[] bound, Object o) {
        Base64.Decoder d = Base64.getDecoder();
        byte[] nonce = d.decode(String.valueOf(Json.path(o, "n"))), data = d.decode(String.valueOf(Json.path(o, "c"))), tag = d.decode(String.valueOf(Json.path(o, "t")));
        if (bound.length != 16 || nonce.length != 16 || !MessageDigest.isEqual(tag, PhoneLink.hmac(part(key, from, "verify"), bound, nonce, data))) return null;
        PhoneLink.stream(part(key, from, "encrypt"), nonce, data);
        return new String(data, StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------ keeping them; the text holds keys, so it is stored encrypted

    public static String encode(List<Phone> phones) {
        List<Object> out = new ArrayList<>();
        for (Phone p : phones) out.add(Json.o("id", p.id, "name", p.name, "key", Base64.getEncoder().encodeToString(p.key)));
        return Json.write(out);
    }
    public static List<Phone> decode(String saved) {
        List<Phone> out = new ArrayList<>();
        try {
            List<Object> all = Json.arr(Json.parse(saved));
            if (all != null) for (Object o : all) try { out.add(new Phone(Json.str(Json.path(o, "id")), Json.str(Json.path(o, "name")), key(Json.str(Json.path(o, "key"))))); } catch (IllegalArgumentException broken) { /* that one has to be linked again */ }
        } catch (RuntimeException e) { return new ArrayList<>(); }
        return out;
    }
    /** From the text a phone sent when it was linked. */
    public static byte[] key(String text) {
        byte[] k = Base64.getDecoder().decode(text == null ? "" : text);
        if (k.length != 32 || Arrays.equals(k, new byte[32])) throw new IllegalArgumentException("Invalid key");
        return k;
    }
}
