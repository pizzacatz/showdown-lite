package dev.showdown.lite;

import java.io.DataInputStream;
import java.net.Socket;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileInputStream;
import java.net.InetSocketAddress;
import java.security.KeyStore;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;

public class CoachUploadTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void onlyExplicitHttps() {
        for (String s : new String[]{"", "http://localhost", "https:///path", "https://user@example.org",
                "https://example.org#fragment", "https://example.org:70000", "file:///tmp/example"})
            assertFalse(s, CoachUpload.valid(s));
        assertTrue(CoachUpload.valid("https://example.org:443/coach"));
        assertEquals(413, CoachUpload.post("https://localhost", new byte[1_000_001]));
    }

    @Test public void loopbackReceiver() throws Exception {
        File ks = new File(tmp.getRoot(), "receiver.p12");
        Process keytool = new ProcessBuilder(new File(System.getProperty("java.home"), "bin/keytool").getPath(),
                "-genkeypair", "-alias", "test", "-keyalg", "RSA", "-keystore", ks.getPath(),
                "-storetype", "PKCS12", "-storepass", "only-tests", "-validity", "1",
                "-dname", "CN=localhost", "-ext", "SAN=IP:127.0.0.1").inheritIO().start();
        assertEquals(0, keytool.waitFor());
        KeyStore keys = KeyStore.getInstance("PKCS12");
        try (FileInputStream in = new FileInputStream(ks)) { keys.load(in, "only-tests".toCharArray()); }
        KeyManagerFactory km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        km.init(keys, "only-tests".toCharArray());
        TrustManagerFactory tm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tm.init(keys);
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(km.getKeyManagers(), tm.getTrustManagers(), null);
        SSLServerSocket server = (SSLServerSocket) tls.getServerSocketFactory().createServerSocket();
        server.bind(new InetSocketAddress("127.0.0.1", 0));
        AtomicInteger requests = new AtomicInteger();
        AtomicReference<String> received = new AtomicReference<>();
        String url = "https://127.0.0.1:" + server.getLocalPort();
        String battle = "{\"room\":\"test\",\"note\":\"Pokémon\"}";
        Thread receiver = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket client = server.accept()) {
                    client.setSoTimeout(4000);
                    DataInputStream in = new DataInputStream(client.getInputStream());
                    String[] request = in.readLine().split(" ");
                    String path = request[1];
                    requests.incrementAndGet();
                    java.util.Map<String,String> headers = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
                    for (String line; !(line = in.readLine()).isEmpty(); ) {
                        int i = line.indexOf(':');
                        headers.put(line.substring(0, i), line.substring(i + 1).trim());
                    }
                    byte[] body = new byte[Integer.parseInt(headers.get("Content-Length"))];
                    in.readFully(body);
                    received.set(request[0] + " " + headers.get("Content-Type") + " " + headers.get("Cookie")
                            + " " + new String(body, UTF_8));
                    int code = Integer.parseInt(path.substring(1, 4));
                    String response = path.endsWith("bad") ? "{\"ok\":\"true\"}" : "{\"ok\":true}";
                    client.getOutputStream().write(("HTTP/1.1 " + code + " Test\r\nConnection: close\r\n"
                            + (code == 307 ? "Location: " + url + "/200\r\n" : "")
                            + "Content-Length: " + response.length() + "\r\n\r\n" + response).getBytes(UTF_8));
                } catch (java.io.IOException ex) { if (!server.isClosed()) throw new AssertionError(ex); }
            }
        });
        receiver.setDaemon(true);
        SSLSocketFactory original = HttpsURLConnection.getDefaultSSLSocketFactory();
        byte[] bytes = battle.getBytes(UTF_8);
        try {
            HttpsURLConnection.setDefaultSSLSocketFactory(tls.getSocketFactory());
            receiver.start();
            assertEquals(200, CoachUpload.post(url + "/200", bytes));
            assertEquals("POST application/json null " + battle, received.get());
            assertEquals(0, CoachUpload.post(url + "/200bad", bytes));
            assertEquals(0, CoachUpload.post(url + "/307", bytes));
            assertEquals(3, requests.get());
            for (int code : new int[]{400, 413, 500})
                assertEquals(code == 500 ? 0 : code, CoachUpload.post(url + "/" + code, bytes));
        } finally {
            server.close();
            HttpsURLConnection.setDefaultSSLSocketFactory(original);
        }
        assertEquals(0, CoachUpload.post(url + "/200", bytes));
    }
}
