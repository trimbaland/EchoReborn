package org.echoreborn.display.core.net;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Small RFC 6455 WebSocket client (text/binary messages, ping/pong, close,
 * fragmentation) so the app needs no networking library. Works on the JVM and
 * on Android. For wss:// the certificate chain is validated by the platform
 * trust store and the hostname is verified explicitly.
 *
 * One reader thread per connection delivers callbacks; sends may come from
 * any thread.
 */
public final class WebSocketClient {

    public interface Listener {
        void onOpen();
        /** Text frames, and binary frames decoded as UTF-8 (the Live API sends JSON in both). */
        void onMessage(String text);
        void onClosed(int code, String reason);
        void onError(Exception e);
    }

    private static final String GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final int MAX_MESSAGE = 16 * 1024 * 1024;
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    /** How long a server that accepted the connection may stay silent before the upgrade is given up. */
    private final int handshakeTimeoutMs;

    private final URI uri;
    private final Listener listener;
    private final SecureRandom random = new SecureRandom();
    private volatile Socket socket;
    private volatile OutputStream out;
    private volatile boolean closed;
    private final java.util.concurrent.locks.ReentrantLock sending = new java.util.concurrent.locks.ReentrantLock();
    private Thread reader;

    public WebSocketClient(URI uri, Listener listener) { this(uri, listener, CONNECT_TIMEOUT_MS); }

    WebSocketClient(URI uri, Listener listener, int handshakeTimeoutMs) {
        this.uri = uri;
        this.listener = listener;
        this.handshakeTimeoutMs = handshakeTimeoutMs;
    }

    /** Connects on a background thread; onOpen or onError follows. */
    public void connectAsync() {
        reader = new Thread(this::run, "ws-reader");
        reader.setDaemon(true);
        reader.start();
    }

    private void run() {
        try {
            open();
            if (closed) { closeQuietly(); return; }
            listener.onOpen();
            readLoop();
        } catch (Exception e) {
            boolean expected = closed;
            closed = true;
            closeQuietly();
            if (!expected) listener.onError(e);
        }
    }

    private void open() throws IOException {
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        boolean tls = scheme.equals("wss");
        if (!tls && !scheme.equals("ws")) throw new IOException("Unsupported scheme " + scheme);
        String host = uri.getHost();
        int port = uri.getPort() > 0 ? uri.getPort() : (tls ? 443 : 80);

        Socket raw = new Socket();
        // Known to close() from the start, so giving up while connecting never leaves a socket or thread behind.
        socket = raw;
        if (closed) throw new IOException("Closed");
        raw.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
        raw.setTcpNoDelay(true);
        raw.setSoTimeout(handshakeTimeoutMs);
        if (tls) {
            SSLSocket ssl = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                    .createSocket(raw, host, port, true);
            ssl.startHandshake();
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, ssl.getSession())) {
                ssl.close();
                throw new IOException("TLS hostname verification failed for " + host);
            }
            socket = ssl;
        }
        OutputStream out = socket.getOutputStream();
        InputStream in = socket.getInputStream();

        byte[] keyBytes = new byte[16];
        random.nextBytes(keyBytes);
        String key = Base64.getEncoder().encodeToString(keyBytes);
        String path = (uri.getRawPath() == null || uri.getRawPath().isEmpty()) ? "/" : uri.getRawPath();
        if (uri.getRawQuery() != null) path += "?" + uri.getRawQuery();
        String hostHeader = host + (uri.getPort() > 0 ? ":" + port : "");
        String request = "GET " + path + " HTTP/1.1\r\n"
                + "Host: " + hostHeader + "\r\n"
                + "Upgrade: websocket\r\n"
                + "Connection: Upgrade\r\n"
                + "Sec-WebSocket-Key: " + key + "\r\n"
                + "Sec-WebSocket-Version: 13\r\n"
                + "User-Agent: EchoReborn\r\n\r\n";
        out.write(request.getBytes(StandardCharsets.US_ASCII));
        out.flush();

        String headers = readHeaders(in);
        String status = headers.split("\r\n", 2)[0];
        if (!status.contains(" 101")) {
            // Never echo the URL (it contains the API key).
            throw new IOException("WebSocket upgrade refused: " + status);
        }
        String expected = accept(key);
        boolean ok = false;
        for (String line : headers.split("\r\n")) {
            int c = line.indexOf(':');
            if (c > 0 && line.substring(0, c).trim().equalsIgnoreCase("Sec-WebSocket-Accept")) {
                ok = line.substring(c + 1).trim().equals(expected);
            }
        }
        if (!ok) throw new IOException("Bad Sec-WebSocket-Accept");
        socket.setSoTimeout(0);
        this.out = out;
    }

    static String accept(String key) {
        try {
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            byte[] d = sha1.digest((key + GUID).getBytes(StandardCharsets.US_ASCII));
            return Base64.getEncoder().encodeToString(d);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String readHeaders(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int matched = 0;
        while (matched < 4) {
            int c = in.read();
            if (c < 0) throw new EOFException("Connection closed during handshake");
            b.write(c);
            matched = (c == (matched % 2 == 0 ? '\r' : '\n')) ? matched + 1 : (c == '\r' ? 1 : 0);
            if (b.size() > 16 * 1024) throw new IOException("Handshake headers too large");
        }
        return b.toString("ISO-8859-1");
    }

    private void readLoop() throws IOException {
        InputStream in = socket.getInputStream();
        ByteArrayOutputStream message = new ByteArrayOutputStream();
        while (!closed) {
            int b0 = in.read();
            if (b0 < 0) throw new EOFException("Connection closed");
            int b1 = readByte(in);
            boolean fin = (b0 & 0x80) != 0;
            int opcode = b0 & 0x0F;
            boolean masked = (b1 & 0x80) != 0;
            long len = b1 & 0x7F;
            if (len == 126) len = (readByte(in) << 8) | readByte(in);
            else if (len == 127) {
                len = 0;
                for (int i = 0; i < 8; i++) len = (len << 8) | readByte(in);
            }
            if (len < 0 || len > MAX_MESSAGE) throw new IOException("Frame too large: " + len);
            byte[] mask = null;
            if (masked) {
                mask = new byte[4];
                readFully(in, mask);
            }
            byte[] payload = new byte[(int) len];
            readFully(in, payload);
            if (mask != null) for (int i = 0; i < payload.length; i++) payload[i] ^= mask[i & 3];

            switch (opcode) {
                case 0x0: // continuation
                case 0x1: // text
                case 0x2: // binary
                    if (message.size() + payload.length > MAX_MESSAGE) throw new IOException("Message too large");
                    message.write(payload);
                    if (fin) {
                        String text = new String(message.toByteArray(), StandardCharsets.UTF_8);
                        message.reset();
                        listener.onMessage(text);
                    }
                    break;
                case 0x8: { // close
                    int code = payload.length >= 2 ? ((payload[0] & 0xFF) << 8) | (payload[1] & 0xFF) : 1005;
                    String reason = payload.length > 2
                            ? new String(payload, 2, payload.length - 2, StandardCharsets.UTF_8) : "";
                    if (!closed) {
                        try { sendFrame(0x8, payload.length >= 2 ? new byte[]{payload[0], payload[1]} : new byte[0]); }
                        catch (IOException ignored) { }
                    }
                    closed = true;
                    closeQuietly();
                    listener.onClosed(code, reason);
                    return;
                }
                case 0x9: // ping
                    sendFrame(0xA, payload);
                    break;
                case 0xA: // pong
                    break;
                default:
                    throw new IOException("Unknown opcode " + opcode);
            }
        }
    }

    private static int readByte(InputStream in) throws IOException {
        int b = in.read();
        if (b < 0) throw new EOFException();
        return b;
    }

    private static void readFully(InputStream in, byte[] buf) throws IOException {
        int off = 0;
        while (off < buf.length) {
            int n = in.read(buf, off, buf.length - off);
            if (n < 0) throw new EOFException();
            off += n;
        }
    }

    public void sendText(String text) throws IOException {
        sendFrame(0x1, text.getBytes(StandardCharsets.UTF_8));
    }

    private void sendFrame(int opcode, byte[] payload) throws IOException {
        sending.lock();
        try { writeFrame(opcode, payload); } finally { sending.unlock(); }
    }

    private void writeFrame(int opcode, byte[] payload) throws IOException {
        OutputStream out = this.out;
        if (out == null) throw new IOException("Not connected");
        int len = payload.length;
        byte[] header;
        if (len < 126) {
            header = new byte[]{(byte) (0x80 | opcode), (byte) (0x80 | len)};
        } else if (len < 65536) {
            header = new byte[]{(byte) (0x80 | opcode), (byte) (0x80 | 126), (byte) (len >>> 8), (byte) len};
        } else {
            header = new byte[10];
            header[0] = (byte) (0x80 | opcode);
            header[1] = (byte) (0x80 | 127);
            for (int i = 0; i < 8; i++) header[9 - i] = (byte) ((long) len >>> (8 * i));
        }
        byte[] mask = new byte[4];
        random.nextBytes(mask);
        byte[] masked = new byte[len];
        for (int i = 0; i < len; i++) masked[i] = (byte) (payload[i] ^ mask[i & 3]);
        out.write(header);
        out.write(mask);
        out.write(masked);
        out.flush();
    }

    /** Sends a close frame and closes the socket. Safe to call more than once. */
    public void close(int code, String reason) {
        if (closed) return;
        closed = true;
        // On a dead connection a send can block for minutes; do not wait politely behind it.
        boolean free = false;
        try { free = sending.tryLock(500, java.util.concurrent.TimeUnit.MILLISECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        if (free) try {
            byte[] r = reason.getBytes(StandardCharsets.UTF_8);
            byte[] p = new byte[2 + Math.min(r.length, 120)];
            p[0] = (byte) (code >>> 8);
            p[1] = (byte) code;
            System.arraycopy(r, 0, p, 2, p.length - 2);
            writeFrame(0x8, p);
        } catch (IOException ignored) {
        } finally { sending.unlock(); }
        closeQuietly();
    }

    public boolean isClosed() {
        return closed;
    }

    private void closeQuietly() {
        try {
            if (socket != null) socket.close();
        } catch (IOException ignored) {
        }
    }
}
