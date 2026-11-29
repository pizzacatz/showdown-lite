package dev.showdown.lite;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Tiny sprite loader: memory LRU + disk cache, nearest-neighbour scaling for crisp pixels. */
final class Sprites {
    private static final LruCache<String, Bitmap> MEM = new LruCache<>(48);
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static File dir;

    static void init(Context c) {
        dir = new File(c.getCacheDir(), "sprites");
    }

    static void load(ImageView v, String spriteId, boolean back) {
        if (spriteId == null || spriteId.isEmpty()) { v.setTag(null); v.setImageDrawable(null); return; }
        String key = (back ? "b_" : "f_") + spriteId;
        if (key.equals(v.getTag())) return;
        v.setTag(key);
        Bitmap cached = MEM.get(key);
        if (cached != null) { set(v, cached); return; }
        v.setImageDrawable(null);
        POOL.execute(() -> {
            Bitmap b = fetch(key, spriteId, back);
            if (b == null) return;
            MEM.put(key, b);
            MAIN.post(() -> { if (key.equals(v.getTag())) set(v, b); });
        });
    }

    private static void set(ImageView v, Bitmap b) {
        BitmapDrawable d = new BitmapDrawable(v.getResources(), b);
        d.setFilterBitmap(false);
        d.setAntiAlias(false);
        v.setImageDrawable(d);
    }

    private static Bitmap fetch(String key, String id, boolean back) {
        File f = new File(dir, key + ".png");
        if (f.isFile()) {
            Bitmap b = BitmapFactory.decodeFile(f.getPath());
            if (b != null) return b;
        }
        String url = "https://play.pokemonshowdown.com/sprites/" + (back ? "gen5-back/" : "gen5/") + id + ".png";
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            if (c.getResponseCode() != 200) { c.disconnect(); return null; }
            ByteArrayOutputStream bo = new ByteArrayOutputStream(8192);
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) bo.write(buf, 0, n);
            } finally { c.disconnect(); }
            byte[] data = bo.toByteArray();
            Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length);
            if (b != null) {
                dir.mkdirs();
                try (FileOutputStream o = new FileOutputStream(f)) { o.write(data); } catch (Exception ignored) { }
            }
            return b;
        } catch (Exception e) {
            return null;
        }
    }
}
