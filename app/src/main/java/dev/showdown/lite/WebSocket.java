package dev.showdown.lite;

import android.util.Base64;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** Minimal RFC 6455 client (TLS, text frames, ping/pong). Avoids pulling in OkHttp + Kotlin stdlib. */
final class WebSocket {
    interface Listener {
        void onOpen();
        void onMessage(String text);
        void onClose(String reason);
    }

    private static final SecureRandom RND = new SecureRandom();
    private final String host, path;
    private final int port;
    private final boolean secure;
    private final Listener listener;
    private volatile Socket sock;
    private OutputStream out;
    private volatile boolean closed;
    /** When anything last arrived (a message, or the answer to a ping): how MainActivity tells a dead connection from a quiet one. */
    volatile long lastRx = System.currentTimeMillis();

    /** url: wss://host[:port]/path or ws://host[:port]/path */
    WebSocket(String url, Listener listener) {
        java.net.URI u = java.net.URI.create(url);
        this.secure = !"ws".equals(u.getScheme());
        this.host = u.getHost();
        this.port = u.getPort() > 0 ? u.getPort() : (secure ? 443 : 80);
        String path = u.getRawPath();
        this.path = path == null || path.isEmpty() ? "/" : path;
        this.listener = listener;
    }

    void connect() {
        Thread t = new Thread(this::run, "ws-reader");
        t.setDaemon(true);
        t.start();
    }

    private void run() {
        try {
            Socket raw = new Socket();
            raw.setTcpNoDelay(true);
            raw.connect(new InetSocketAddress(host, port), 10000);
            Socket s = raw;
            if (secure) {
                SSLSocket ss = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                        .createSocket(raw, host, port, true);
                ss.startHandshake();
                if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, ss.getSession()))
                    throw new IOException("TLS hostname mismatch");
                s = ss;
            }
            sock = s;
            InputStream in = new BufferedInputStream(s.getInputStream(), 1 << 16);
            out = new BufferedOutputStream(s.getOutputStream(), 1 << 13);
            byte[] key = new byte[16];
            RND.nextBytes(key);
            String req = "GET " + path + " HTTP/1.1\r\n"
                    + "Host: " + host + (port == 443 || port == 80 ? "" : ":" + port) + "\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Sec-WebSocket-Key: " + Base64.encodeToString(key, Base64.NO_WRAP) + "\r\n"
                    + "Sec-WebSocket-Version: 13\r\n"
                    + "Origin: https://play.pokemonshowdown.com\r\n"
                    + "User-Agent: ShowdownLite/0.1\r\n\r\n";
            synchronized (this) {
                out.write(req.getBytes(StandardCharsets.US_ASCII));
                out.flush();
            }
            String status = readLine(in);
            if (status == null || !status.contains(" 101")) throw new IOException("Handshake failed: " + status);
            for (String h; (h = readLine(in)) != null && !h.isEmpty(); ) { /* skip headers */ }
            s.setSoTimeout(0);
            listener.onOpen();

            ByteArrayOutputStream msg = new ByteArrayOutputStream(1 << 14);
            while (!closed) {
                int b0 = in.read();
                if (b0 < 0) break;
                int b1 = rd(in);
                boolean fin = (b0 & 0x80) != 0;
                int op = b0 & 0x0F;
                long len = b1 & 0x7F;
                if (len == 126) len = (rd(in) << 8) | rd(in);
                else if (len == 127) {
                    len = 0;
                    for (int i = 0; i < 8; i++) len = (len << 8) | rd(in);
                }
                byte[] mask = null;
                if ((b1 & 0x80) != 0) {
                    mask = new byte[4];
                    readFully(in, mask);
                }
                if (len > (64 << 20)) throw new IOException("Frame too large");
                byte[] p = new byte[(int) len];
                readFully(in, p);
                if (mask != null) for (int i = 0; i < p.length; i++) p[i] ^= mask[i & 3];
                lastRx = System.currentTimeMillis();
                if (op == 0x8) break;
                if (op == 0x9) { sendFrame(0xA, p); continue; }
                if (op == 0xA) continue;
                msg.write(p, 0, p.length);
                if (fin) {
                    listener.onMessage(new String(msg.toByteArray(), StandardCharsets.UTF_8));
                    msg.reset();
                }
            }
            if (!closed) listener.onClose("Connection closed");
        } catch (IOException e) {
            if (!closed) listener.onClose(e.getMessage() == null ? e.toString() : e.getMessage());
        } finally {
            closed = true;
            try { if (sock != null) sock.close(); } catch (IOException ignored) { }
        }
    }

    /** Blocking; call off the main thread. */
    void send(String text) throws IOException {
        sendFrame(0x1, text.getBytes(StandardCharsets.UTF_8));
    }

    private synchronized void sendFrame(int op, byte[] p) throws IOException {
        if (out == null || closed) throw new IOException("Not connected");
        out.write(0x80 | op);
        if (p.length < 126) out.write(0x80 | p.length);
        else if (p.length < 65536) { out.write(0x80 | 126); out.write(p.length >>> 8); out.write(p.length & 0xFF); }
        else { out.write(0x80 | 127); for (int i = 7; i >= 0; i--) out.write(i >= 4 ? 0 : (p.length >>> (8 * i)) & 0xFF); }
        byte[] m = new byte[4];
        RND.nextBytes(m);
        out.write(m);
        byte[] masked = new byte[p.length];
        for (int i = 0; i < p.length; i++) masked[i] = (byte) (p[i] ^ m[i & 3]);
        out.write(masked);
        out.flush();
    }

    /** Asks the server to answer (a WebSocket ping). Blocking; call off the main thread. */
    void ping() throws IOException { sendFrame(0x9, new byte[0]); }

    boolean isOpen() { return out != null && !closed; }

    /** True once the socket has failed or been closed (false while still handshaking). */
    boolean isClosed() { return closed; }

    /** Safe from any thread: TLS close writes to the network, so do it off the caller's thread. */
    void close() {
        closed = true;
        Socket s = sock;
        if (s != null) new Thread(() -> { try { s.close(); } catch (IOException ignored) { } }, "ws-close").start();
    }

    private static int rd(InputStream in) throws IOException {
        int b = in.read();
        if (b < 0) throw new EOFException();
        return b;
    }

    private static void readFully(InputStream in, byte[] b) throws IOException {
        int off = 0;
        while (off < b.length) {
            int n = in.read(b, off, b.length - off);
            if (n < 0) throw new EOFException();
            off += n;
        }
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (int c; (c = in.read()) >= 0; ) {
            if (c == '\n') return sb.toString().trim();
            sb.append((char) c);
        }
        return null;
    }
}
