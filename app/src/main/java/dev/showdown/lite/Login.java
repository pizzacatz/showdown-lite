package dev.showdown.lite;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Talks to the Showdown login server. All methods block; call off the main thread. */
final class Login {
    private static final String ACTION = "https://play.pokemonshowdown.com/action.php";

    static final class Result {
        String username, assertion, sid, error;
        boolean needsPassword;
    }

    static String toId(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = Character.toLowerCase(s.charAt(i));
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) b.append(c);
        }
        return b.toString();
    }

    /** Unregistered name (no password). */
    static Result guestName(String name, String challstr) {
        Result r = new Result();
        r.username = name;
        try {
            String body = post("act=getassertion&userid=" + enc(toId(name)) + "&challstr=" + enc(challstr), null, null);
            body = body.trim();
            if (body.equals(";")) r.needsPassword = true;
            else if (body.startsWith(";;")) r.error = body.substring(2);
            else if (body.isEmpty() || body.startsWith("<")) r.error = "Login server error";
            else r.assertion = body;
        } catch (IOException e) {
            r.error = e.getMessage();
        }
        return r;
    }

    /** Registered name + password; also returns the sid cookie so we never store the password. */
    static Result password(String name, String pass, String challstr) {
        Result r = new Result();
        try {
            String[] cookie = new String[1];
            String body = post("act=login&name=" + enc(name) + "&pass=" + enc(pass) + "&challstr=" + enc(challstr), null, cookie);
            JSONObject o = new JSONObject(strip(body));
            if (!o.optBoolean("actionsuccess")) { r.error = o.optString("assertion", "Wrong password"); return r; }
            String a = o.optString("assertion");
            if (a.startsWith(";;")) { r.error = a.substring(2); return r; }
            r.assertion = a;
            JSONObject cu = o.optJSONObject("curuser");
            r.username = cu != null ? cu.optString("username", name) : name;
            r.sid = cookie[0];
        } catch (Exception e) {
            r.error = e.getMessage();
        }
        return r;
    }

    /** Re-login using a saved sid cookie. */
    static Result resume(String sid, String challstr) {
        Result r = new Result();
        try {
            String body = post("act=upkeep&challstr=" + enc(challstr), sid, null);
            JSONObject o = new JSONObject(strip(body));
            if (!o.optBoolean("loggedin")) { r.error = "Session expired"; return r; }
            r.username = o.optString("username");
            r.assertion = o.optString("assertion");
            r.sid = sid;
            if (r.assertion.isEmpty() || r.assertion.startsWith(";")) r.error = "Session expired";
        } catch (Exception e) {
            r.error = e.getMessage();
        }
        return r;
    }

    private static String strip(String s) {
        s = s.trim();
        return s.startsWith("]") ? s.substring(1) : s;
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (Exception e) { return s; }
    }

    private static String post(String form, String sid, String[] outSid) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(ACTION).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
        c.setRequestProperty("Origin", "https://play.pokemonshowdown.com");
        if (sid != null) c.setRequestProperty("Cookie", "sid=" + sid);
        try (OutputStream o = c.getOutputStream()) { o.write(form.getBytes(StandardCharsets.UTF_8)); }
        if (outSid != null) {
            List<String> cookies = c.getHeaderFields().get("Set-Cookie");
            if (cookies != null) for (String ck : cookies) {
                if (ck.startsWith("sid=")) {
                    int end = ck.indexOf(';');
                    outSid[0] = ck.substring(4, end < 0 ? ck.length() : end);
                }
            }
        }
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
            return b.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }
}
