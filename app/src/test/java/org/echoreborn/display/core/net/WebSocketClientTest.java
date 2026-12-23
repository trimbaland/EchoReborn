package org.echoreborn.display.core.net;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/** Round-trips against a minimal in-process WebSocket server. */
public class WebSocketClientTest {

    /** Reads one masked client frame and returns its payload and opcode. */
    private static Object[] readClientFrame(InputStream in) throws Exception {
        int b0 = in.read(), b1 = in.read();
        assertTrue("client frames must be masked", (b1 & 0x80) != 0);
        int len = b1 & 0x7F;
        if (len == 126) len = (in.read() << 8) | in.read();
        else if (len == 127) { len = 0; for (int i = 0; i < 8; i++) len = (len << 8) | in.read(); }
        byte[] mask = new byte[4];
        readFully(in, mask);
        byte[] p = new byte[len];
        readFully(in, p);
        for (int i = 0; i < len; i++) p[i] ^= mask[i & 3];
        return new Object[]{b0 & 0x0F, p};
    }

    private static void readFully(InputStream in, byte[] b) throws Exception {
        int o = 0;
        while (o < b.length) { int n = in.read(b, o, b.length - o); if (n < 0) throw new Exception("eof"); o += n; }
    }

    private static void frame(OutputStream out, int finOpcode, byte[] p) throws Exception {
        out.write(finOpcode);
        if (p.length < 126) out.write(p.length);
        else { out.write(126); out.write(p.length >>> 8); out.write(p.length & 0xFF); }
        out.write(p);
        out.flush();
    }

    @Test public void handshakeEchoPingFragmentsAndClose() throws Exception {
        ServerSocket server = new ServerSocket(0);
        List<String> received = new CopyOnWriteArrayList<>();
        String[] serverGot = new String[2];
        CountDownLatch closed = new CountDownLatch(1);
        CountDownLatch opened = new CountDownLatch(1);
        int[] closeCode = new int[1];

        Thread srv = new Thread(() -> {
            try (Socket s = server.accept()) {
                InputStream in = s.getInputStream();
                OutputStream out = s.getOutputStream();
                ByteArrayOutputStream h = new ByteArrayOutputStream();
                while (!h.toString("ISO-8859-1").endsWith("\r\n\r\n")) h.write(in.read());
                String req = h.toString("ISO-8859-1");
                assertTrue(req.startsWith("GET /ws/path?key=secret HTTP/1.1"));
                String key = null;
                for (String line : req.split("\r\n")) {
                    if (line.toLowerCase().startsWith("sec-websocket-key:")) key = line.substring(18).trim();
                }
                out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                        + "Sec-WebSocket-Accept: " + WebSocketClient.accept(key) + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                out.flush();

                // 1. Client sends a long text message (exercises 16-bit length).
                Object[] f = readClientFrame(in);
                serverGot[0] = new String((byte[]) f[1], StandardCharsets.UTF_8);
                // 2. Echo it back as a binary frame (the Live API does this).
                frame(out, 0x82, (byte[]) f[1]);
                // 3. Ping; expect a pong with the same payload.
                frame(out, 0x89, "hi".getBytes(StandardCharsets.UTF_8));
                Object[] pong = readClientFrame(in);
                assertEquals(0xA, pong[0]);
                serverGot[1] = new String((byte[]) pong[1], StandardCharsets.UTF_8);
                // 4. Fragmented text: "Hola " + "ñandú".
                frame(out, 0x01, "Hola ".getBytes(StandardCharsets.UTF_8));
                frame(out, 0x80, "ñandú".getBytes(StandardCharsets.UTF_8));
                // 5. Close 1000.
                frame(out, 0x88, new byte[]{0x03, (byte) 0xE8, 'b', 'y', 'e'});
                readClientFrame(in); // close echo
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        srv.start();

        WebSocketClient[] holder = new WebSocketClient[1];
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 500; i++) big.append("Plátanos ");
        holder[0] = new WebSocketClient(new URI("ws://127.0.0.1:" + server.getLocalPort() + "/ws/path?key=secret"),
                new WebSocketClient.Listener() {
                    @Override public void onOpen() { opened.countDown(); }
                    @Override public void onMessage(String text) { received.add(text); }
                    @Override public void onClosed(int code, String reason) { closeCode[0] = code; closed.countDown(); }
                    @Override public void onError(Exception e) { e.printStackTrace(); closed.countDown(); }
                });
        holder[0].connectAsync();
        assertTrue(opened.await(5, TimeUnit.SECONDS));
        holder[0].sendText(big.toString());
        assertTrue(closed.await(5, TimeUnit.SECONDS));
        srv.join(5000);
        server.close();

        assertEquals(big.toString(), serverGot[0]);
        assertEquals("hi", serverGot[1]);
        assertEquals(2, received.size());
        assertEquals(big.toString(), received.get(0));
        assertEquals("Hola ñandú", received.get(1));
        assertEquals(1000, closeCode[0]);
        assertTrue(holder[0].isClosed());
    }

    @Test public void refusedUpgradeIsAnErrorWithoutLeakingTheUrl() throws Exception {
        ServerSocket server = new ServerSocket(0);
        Thread srv = new Thread(() -> {
            try (Socket s = server.accept()) {
                InputStream in = s.getInputStream();
                ByteArrayOutputStream h = new ByteArrayOutputStream();
                while (!h.toString("ISO-8859-1").endsWith("\r\n\r\n")) h.write(in.read());
                s.getOutputStream().write("HTTP/1.1 403 Forbidden\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            } catch (Exception ignored) { }
        });
        srv.start();
        Exception[] err = new Exception[1];
        CountDownLatch done = new CountDownLatch(1);
        new WebSocketClient(new URI("ws://127.0.0.1:" + server.getLocalPort() + "/x?key=SECRETKEY"), new WebSocketClient.Listener() {
            @Override public void onOpen() { }
            @Override public void onMessage(String text) { }
            @Override public void onClosed(int code, String reason) { done.countDown(); }
            @Override public void onError(Exception e) { err[0] = e; done.countDown(); }
        }).connectAsync();
        assertTrue(done.await(5, TimeUnit.SECONDS));
        server.close();
        assertNotNull(err[0]);
        assertTrue(err[0].getMessage().contains("403"));
        assertFalse(err[0].getMessage().contains("SECRETKEY"));
    }

    @Test public void acceptKeyMatchesRfcExample() {
        // RFC 6455 section 1.3 example.
        assertEquals("s3pPLMBiTxaQ9kYGzzhZRbK+xOo=", WebSocketClient.accept("dGhlIHNhbXBsZSBub25jZQ=="));
    }

    private static final class Heard implements WebSocketClient.Listener {
        final CountDownLatch open = new CountDownLatch(1), error = new CountDownLatch(1);
        @Override public void onOpen() { open.countDown(); }
        @Override public void onMessage(String text) { }
        @Override public void onClosed(int code, String reason) { }
        @Override public void onError(Exception e) { error.countDown(); }
    }

    @Test public void serverThatNeverAnswersIsGivenUp() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            Heard heard = new Heard();
            new WebSocketClient(new URI("ws://127.0.0.1:" + server.getLocalPort() + "/"), heard, 300).connectAsync();
            try (Socket s = server.accept()) {
                assertTrue("reported", heard.error.await(4, TimeUnit.SECONDS));
                s.setSoTimeout(4000);
                InputStream in = s.getInputStream(); byte[] b = new byte[4096]; while (in.read(b) >= 0) { /* until the app's side closes */ }
            }
        }
    }
    @Test public void stoppingWhileConnectingClosesTheSocketAndSaysNothing() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            Heard heard = new Heard();
            WebSocketClient c = new WebSocketClient(new URI("ws://127.0.0.1:" + server.getLocalPort() + "/"), heard);
            c.connectAsync();
            try (Socket s = server.accept()) {
                Thread.sleep(150); c.close(1000, "bye");
                s.setSoTimeout(4000);
                InputStream in = s.getInputStream(); byte[] b = new byte[4096];
                try { while (in.read(b) >= 0) { /* until closed */ } } catch (java.net.SocketException reset) { /* also closed */ }
                assertFalse(heard.error.await(200, TimeUnit.MILLISECONDS)); assertEquals(1, heard.open.getCount());
            }
        }
    }
}
