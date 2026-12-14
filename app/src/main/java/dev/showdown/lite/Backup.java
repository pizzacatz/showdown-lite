package dev.showdown.lite;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * A full backup of what the app keeps on this phone, as one zip file: every saved setting (teams with their
 * notes and ids, game plans, friends, options…) and the data files (match history, team versions, opponents'
 * moves, training calls, replay marks). Left out: the sign-in, caches that download again, and saved replay
 * files (they live in their own folder and can be large).
 *
 * The zip holds "manifest.json", "prefs.json" and "files/…". Nothing here touches Android beyond java.io, so
 * the whole round trip runs in a unit test.
 */
final class Backup {
    static final String FORMAT = "showdown-lite-backup";
    static final int VERSION = 1;

    /** Settings that never go in a backup and are never replaced by one: the sign-in, per-phone permissions, caches. */
    static final Set<String> SKIP = new HashSet<>(java.util.Arrays.asList(
            "sid", "replayTree", "formatsRaw", "usageCheckedAt"));

    /** Data files in the app's files folder (see History, Ledger, Train); "marks/" is a folder (Marks). */
    static final String[] FILES = {"history.jsonl", "moves.jsonl", "teamvers.jsonl", "calls.tsv"};
    static final String MARKS = "marks";

    private static final long MAX_ENTRY = 64L << 20, MAX_TOTAL = 256L << 20;
    private static final int MAX_ENTRIES = 20000;

    private Backup() { }

    /** What a backup file holds, read and checked but not yet applied. */
    static final class Data {
        String app = "", made = "";
        /** Settings by key: String, Boolean, Integer, Long, Float or Set&lt;String&gt;. */
        final Map<String, Object> prefs = new LinkedHashMap<>();
        /** Data files by their path under the files folder ("history.jsonl", "marks/abc"). */
        final Map<String, byte[]> files = new LinkedHashMap<>();

        int teams() {
            Object t = prefs.get("teams");
            try { return t instanceof String ? new JSONArray((String) t).length() : 0; } catch (Exception e) { return 0; }
        }

        int battles() { return lines(files.get("history.jsonl")); }
    }

    static int lines(byte[] b) {
        if (b == null) return 0;
        int n = 0, last = -1;
        for (int i = 0; i < b.length; i++) if (b[i] == '\n') { if (i > last + 1) n++; last = i; }
        if (last < b.length - 1) n++;
        return n;
    }

    // ---- writing

    static void write(OutputStream out, Map<String, ?> prefs, File filesDir, String appVersion, String made) throws IOException {
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            try {
                put(z, "manifest.json", new JSONObject().put("format", FORMAT).put("version", VERSION)
                        .put("app", appVersion).put("made", made).toString().getBytes(StandardCharsets.UTF_8));
                put(z, "prefs.json", prefsJson(prefs).toString().getBytes(StandardCharsets.UTF_8));
            } catch (org.json.JSONException e) { throw new IOException(e); }
            for (String f : FILES) {
                File x = new File(filesDir, f);
                if (x.isFile()) put(z, "files/" + f, read(x));
            }
            File[] marks = new File(filesDir, MARKS).listFiles();
            if (marks != null) {
                java.util.Arrays.sort(marks);
                for (File m : marks) if (m.isFile() && okName(m.getName())) put(z, "files/" + MARKS + "/" + m.getName(), read(m));
            }
        }
    }

    static JSONArray prefsJson(Map<String, ?> prefs) throws org.json.JSONException {
        JSONArray a = new JSONArray();
        List<String> keys = new ArrayList<>(prefs.keySet());
        java.util.Collections.sort(keys);
        for (String k : keys) {
            if (SKIP.contains(k)) continue;
            Object v = prefs.get(k);
            JSONObject o = new JSONObject().put("k", k);
            if (v instanceof String) o.put("t", "s").put("v", v);
            else if (v instanceof Boolean) o.put("t", "b").put("v", v);
            else if (v instanceof Integer) o.put("t", "i").put("v", v);
            else if (v instanceof Long) o.put("t", "l").put("v", v);
            else if (v instanceof Float) o.put("t", "f").put("v", (double) (Float) v);
            else if (v instanceof Set) {
                JSONArray s = new JSONArray();
                List<String> vals = new ArrayList<>();
                for (Object x : (Set<?>) v) vals.add(String.valueOf(x));
                java.util.Collections.sort(vals);
                for (String x : vals) s.put(x);
                o.put("t", "S").put("v", s);
            } else continue;
            a.put(o);
        }
        return a;
    }

    private static void put(ZipOutputStream z, String name, byte[] data) throws IOException {
        z.putNextEntry(new ZipEntry(name));
        z.write(data);
        z.closeEntry();
    }

    // ---- reading

    /** Reads and checks a backup. Throws with a plain reason when it isn't one, is damaged, or is from a newer app. */
    static Data read(InputStream in) throws IOException {
        Data d = new Data();
        boolean manifest = false, prefs = false;
        long total = 0;
        int count = 0;
        try (ZipInputStream z = new ZipInputStream(in)) {
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                if (++count > MAX_ENTRIES) throw new IOException("it has too many files in it");
                String name = e.getName();
                byte[] b = slurp(z, MAX_ENTRY);
                total += b.length;
                if (total > MAX_TOTAL) throw new IOException("it is too big");
                if (name.equals("manifest.json")) {
                    JSONObject o = json(b);
                    if (!FORMAT.equals(o.optString("format"))) throw new IOException("it isn't a Showdown Lite backup");
                    if (o.optInt("version", 0) > VERSION) throw new IOException("it was made by a newer Showdown Lite; update the app first");
                    if (o.optInt("version", 0) < 1) throw new IOException("it isn't a Showdown Lite backup");
                    d.app = o.optString("app");
                    d.made = o.optString("made");
                    manifest = true;
                } else if (name.equals("prefs.json")) {
                    readPrefs(b, d.prefs);
                    prefs = true;
                } else if (name.startsWith("files/")) {
                    String f = name.substring(6);
                    if (!okFile(f)) continue; // nothing this version knows: skip it, never write it
                    d.files.put(f, b);
                }
            }
        } catch (java.util.zip.ZipException e) {
            throw new IOException("it is damaged");
        }
        if (count == 0) throw new IOException("it isn't a Showdown Lite backup");
        if (!manifest || !prefs) throw new IOException(manifest ? "it is incomplete" : "it isn't a Showdown Lite backup");
        return d;
    }

    private static JSONObject json(byte[] b) throws IOException {
        try { return new JSONObject(new String(b, StandardCharsets.UTF_8)); }
        catch (Exception e) { throw new IOException("it is damaged"); }
    }

    private static void readPrefs(byte[] b, Map<String, Object> out) throws IOException {
        try {
            JSONArray a = new JSONArray(new String(b, StandardCharsets.UTF_8));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                String k = o.getString("k"), t = o.getString("t");
                if (SKIP.contains(k)) continue;
                switch (t) {
                    case "s": out.put(k, o.getString("v")); break;
                    case "b": out.put(k, o.getBoolean("v")); break;
                    case "i": out.put(k, o.getInt("v")); break;
                    case "l": out.put(k, o.getLong("v")); break;
                    case "f": out.put(k, (float) o.getDouble("v")); break;
                    case "S": {
                        Set<String> s = new HashSet<>();
                        JSONArray v = o.getJSONArray("v");
                        for (int j = 0; j < v.length(); j++) s.add(v.getString(j));
                        out.put(k, s);
                        break;
                    }
                    default: break; // a type from a later version
                }
            }
        } catch (Exception e) { throw new IOException("it is damaged"); }
    }

    /** A plain file name: no folders, no "..", nothing hidden. */
    static boolean okName(String n) {
        return !n.isEmpty() && n.length() <= 200 && !n.startsWith(".") && n.matches("[A-Za-z0-9._ -]+");
    }

    /** A path this version restores: one of FILES, or a plain name inside marks/. */
    static boolean okFile(String f) {
        for (String k : FILES) if (k.equals(f)) return true;
        return f.startsWith(MARKS + "/") && okName(f.substring(MARKS.length() + 1));
    }

    // ---- restoring the files (the settings are put back by the caller, which owns SharedPreferences)

    /**
     * Makes the files folder match the backup: every known data file is replaced or, when the backup has none,
     * removed. Each file is written beside its place and renamed in, so a failure part-way never leaves half a file.
     */
    static void restoreFiles(Data d, File filesDir) throws IOException {
        File marks = new File(filesDir, MARKS);
        // Write everything first; only then swap, so a full disk fails before anything is lost.
        List<File[]> swaps = new ArrayList<>();
        try {
            for (Map.Entry<String, byte[]> e : d.files.entrySet()) {
                if (!okFile(e.getKey())) continue;
                File dst = new File(filesDir, e.getKey());
                File dir = dst.getParentFile();
                if (dir != null && !dir.isDirectory() && !dir.mkdirs()) throw new IOException("couldn't make " + dir.getName());
                File tmp = new File(dst.getPath() + ".restore");
                try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(e.getValue()); o.getFD().sync(); }
                swaps.add(new File[]{tmp, dst});
            }
        } catch (IOException e) {
            for (File[] s : swaps) s[0].delete();
            throw e;
        }
        for (String f : FILES) if (!d.files.containsKey(f)) new File(filesDir, f).delete();
        File[] old = marks.listFiles();
        if (old != null) for (File m : old) if (m.isFile() && !m.getName().endsWith(".restore") && !d.files.containsKey(MARKS + "/" + m.getName())) m.delete();
        for (File[] s : swaps) if (!s[0].renameTo(s[1])) throw new IOException("couldn't replace " + s[1].getName());
    }

    private static byte[] read(File f) throws IOException {
        try (FileInputStream in = new FileInputStream(f)) { return slurp(in, MAX_ENTRY); }
    }

    private static byte[] slurp(InputStream in, long max) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        for (int n; (n = in.read(buf)) > 0; ) {
            bo.write(buf, 0, n);
            if (bo.size() > max) throw new IOException("it is too big");
        }
        return bo.toByteArray();
    }
}
