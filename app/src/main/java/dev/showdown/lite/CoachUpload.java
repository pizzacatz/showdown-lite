package dev.showdown.lite;

import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;

/** Private battle files go directly to the configured receiver. No login or replay client. */
final class CoachUpload {
    static boolean valid(String address) {
        try {
            URI u = new URI(address);
            return "https".equalsIgnoreCase(u.getScheme()) && u.getHost() != null
                    && u.getRawUserInfo() == null && u.getRawFragment() == null
                    && u.getPort() != 0 && u.getPort() <= 65535 && !u.getRawAuthority().endsWith(":");
        } catch (Exception invalid) { return false; }
    }

    /** 200 means acknowledged, 400/413 need a new revision, 0 means try later. */
    static int post(String address, byte[] body) {
        if (!valid(address)) return 0;
        if (body.length > 1_000_000) return 413;
        HttpsURLConnection conn = null;
        try {
            conn = (HttpsURLConnection) new URI(address).toURL().openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(8000);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setDoOutput(true);
            conn.setFixedLengthStreamingMode(body.length);
            try (OutputStream out = conn.getOutputStream()) { out.write(body); }
            int code = conn.getResponseCode();
            if (code == 400 || code == 413) return code;
            if (code != 200) return 0;
            try (InputStream in = conn.getInputStream()) {
                byte[] buf = new byte[4097];
                int len = 0, n;
                while (len < buf.length && (n = in.read(buf, len, buf.length - len)) != -1) len += n;
                if (len == buf.length) return 0;
                JSONTokener tok = new JSONTokener(new String(buf, 0, len, StandardCharsets.UTF_8));
                JSONObject ack = new JSONObject(tok);
                return Boolean.TRUE.equals(ack.opt("ok")) && tok.nextClean() == 0 ? 200 : 0;
            }
        } catch (Exception unavailable) {
            return 0;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
