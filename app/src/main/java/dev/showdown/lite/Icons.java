package dev.showdown.lite;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Showdown's Pokémon party icons (40×30 cells of pokemonicons-sheet.png). The sheet is downloaded once
 * into app storage; each icon is cut out with a region decoder, so the whole sheet never sits in memory.
 * icons.tsv maps species id → sheet index (Dex.getPokemonIconNum, from tools/gen_assets.py).
 */
final class Icons {
    private static final String SHEET_URL = "https://play.pokemonshowdown.com/sprites/pokemonicons-sheet.png";
    private static final ExecutorService POOL = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final LruCache<Integer, Bitmap> MEM = new LruCache<>(96);
    private static volatile HashMap<String, Integer> index;
    private static File sheet;
    private static BitmapRegionDecoder decoder;
    @android.annotation.SuppressLint("StaticFieldLeak") // the application's own context (see init), which lives as long as the app: never a screen
    private static Context app;

    private Icons() { }

    static void init(Context c) {
        app = c.getApplicationContext();
        sheet = new File(app.getFilesDir(), "pokemonicons-sheet.png");
    }

    static int num(String species) {
        HashMap<String, Integer> idx = loadIndex();
        String id = Login.toId(species);
        Integer n = idx.get(id);
        if (n == null) {
            int dash = species.indexOf('-');
            if (dash > 0) n = idx.get(Login.toId(species.substring(0, dash)));
        }
        return n == null ? 0 : n;
    }

    private static HashMap<String, Integer> loadIndex() {
        HashMap<String, Integer> idx = index;
        if (idx != null) return idx;
        idx = new HashMap<>(1600);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(app.getAssets().open("icons.tsv"), StandardCharsets.UTF_8))) {
            for (String l; (l = r.readLine()) != null; ) {
                int t = l.indexOf('\t');
                if (t > 0) idx.put(l.substring(0, t), Integer.parseInt(l.substring(t + 1).trim()));
            }
        } catch (Exception ignored) { }
        index = idx;
        return idx;
    }

    /**
     * Shows the icon for a species (scaled with nearest-neighbour), or clears the view. An icon already cut
     * out is set at once: home is rebuilt several times while starting up (formats, sign-in, ratings), and
     * waiting a frame for each fresh view made the icons flicker.
     */
    static void load(ImageView v, String species) {
        if (species == null || species.isEmpty()) { v.setTag(null); v.setImageDrawable(null); return; }
        v.setTag(species);
        if (index != null) {
            Bitmap hit = MEM.get(num(species));
            if (hit != null) { v.setImageDrawable(drawable(v, hit)); return; }
        }
        POOL.execute(() -> {
            int n = num(species);
            Bitmap b = MEM.get(n);
            if (b == null) {
                b = cut(n);
                if (b != null) MEM.put(n, b);
            }
            Bitmap fb = b;
            MAIN.post(() -> {
                if (!species.equals(v.getTag()) || fb == null) return;
                v.setImageDrawable(drawable(v, fb));
            });
        });
    }

    private static BitmapDrawable drawable(ImageView v, Bitmap b) {
        BitmapDrawable d = new BitmapDrawable(v.getResources(), b);
        d.setFilterBitmap(false);
        return d;
    }

    /** The icon now, from memory or cut out on the spot (the log's inline icons); null when there is none. */
    static Bitmap now(String species) {
        if (species == null || species.isEmpty() || app == null) return null;
        try {
            int n = num(species);
            Bitmap b = MEM.get(n);
            if (b == null) { b = cut(n); if (b != null) MEM.put(n, b); }
            return b;
        } catch (RuntimeException e) { return null; }
    }

    /** Cuts out these icons in the background (at startup: the team in use), so home can draw them at once. */
    static void preload(java.util.List<String> species) {
        POOL.execute(() -> {
            for (String sp : species) {
                if (sp == null || sp.isEmpty()) continue;
                int n = num(sp);
                if (MEM.get(n) == null) { Bitmap b = cut(n); if (b != null) MEM.put(n, b); }
            }
        });
    }

    /** newInstance(String) only exists from Android 12 (API 31); older phones have the two-argument one. */
    @SuppressWarnings("deprecation")
    private static BitmapRegionDecoder open(String path) throws java.io.IOException {
        return android.os.Build.VERSION.SDK_INT >= 31 ? BitmapRegionDecoder.newInstance(path) : BitmapRegionDecoder.newInstance(path, false);
    }

    private static Bitmap cut(int n) {
        try {
            if (decoder == null) {
                if (!sheet.exists() || sheet.length() < 1000) download();
                decoder = open(sheet.getPath());
            }
            int x = (n % 12) * 40, y = (n / 12) * 30;
            if (y + 30 > decoder.getHeight()) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            // Icons sit in 40x30 cells with ~9px of empty space each side (98% keep 4px clear):
            // trim 4px a side so they can be drawn larger in the same width.
            return decoder.decodeRegion(new Rect(x + 4, y, x + 36, y + 30), o);
        } catch (Exception e) {
            decoder = null;
            return null;
        }
    }

    private static void download() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(SHEET_URL).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        File tmp = new File(sheet.getPath() + ".part");
        try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[16384];
            for (int r; (r = in.read(buf)) > 0; ) out.write(buf, 0, r);
        } finally {
            c.disconnect();
        }
        if (!tmp.renameTo(sheet)) throw new java.io.IOException("rename");
    }
}
