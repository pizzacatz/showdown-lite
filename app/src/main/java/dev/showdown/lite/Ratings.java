package dev.showdown.lite;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/** Your ladder ratings per format, from pokemonshowdown.com/users/&lt;id&gt;.json (what the official client shows). */
final class Ratings {
    static final class R { int elo, w, l; double gxe; }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile Map<String, R> map = new HashMap<>();
    private static volatile String user = "";

    private Ratings() { }

    static R get(String userid, String format) {
        if (!userid.equals(user)) return null;
        return map.get(format);
    }

    static void fetch(String userid, Runnable done) {
        if (userid == null || userid.isEmpty() || userid.startsWith("guest")) return;
        new Thread(() -> {
            Map<String, R> m = new HashMap<>();
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL("https://pokemonshowdown.com/users/" + userid + ".json").openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(10000);
                if (c.getResponseCode() == 200) {
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    try (InputStream in = c.getInputStream()) {
                        byte[] buf = new byte[8192];
                        for (int n; (n = in.read(buf)) > 0; ) bo.write(buf, 0, n);
                    }
                    JSONObject ratings = new JSONObject(bo.toString("UTF-8")).optJSONObject("ratings");
                    if (ratings != null) for (Iterator<String> it = ratings.keys(); it.hasNext(); ) {
                        String f = it.next();
                        JSONObject o = ratings.getJSONObject(f);
                        R r = new R();
                        r.elo = (int) Math.round(o.optDouble("elo", 1000));
                        r.gxe = o.optDouble("gxe", 0);
                        r.w = o.optInt("w");
                        r.l = o.optInt("l");
                        m.put(f, r);
                    }
                }
            } catch (Exception ignored) {
                return;
            } finally {
                if (c != null) c.disconnect();
            }
            map = m;
            user = userid;
            if (done != null) MAIN.post(done);
        }, "ratings").start();
    }
}
