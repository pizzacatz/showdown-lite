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
 * moves, training calls, replay marks, coaching records with what is still to be sent). Left out: the sign-in,
 * the coaching address, caches that download again, and saved replay files (they live in their own folder and
 * can be large).
 *
 * The zip holds "manifest.json", "prefs.json" and "files/…". Nothing here touches Android beyond java.io, so
 * the whole round trip runs in a unit test (CoachStore.flush() does nothing when there is no store).
 */
final class Backup {
    static final String FORMAT = "showdown-lite-backup";
    static final int VERSION = 1;

    /** Settings that never go in a backup and are never replaced by one: the sign-in, the coaching address and its status, per-phone permissions, caches. */
    static final Set<String> SKIP = new HashSet<>(java.util.Arrays.asList(
            "sid", "replayTree", "formatsRaw", "usageCheckedAt", "restoreToken", "sentTeam",
            "coachUrl", "coachLast", "coachPending", "coachError"));

    /** Data files in the app's files folder (see History, Ledger, Train); "marks/" (Marks) and "coach/" (CoachStore) are folders. */
    static final String[] FILES = {"history.jsonl", "moves.jsonl", "teamvers.jsonl", "calls.tsv"};
    static final String MARKS = "marks", COACH = "coach";
    private static final String[] FOLDERS = {MARKS, COACH};

    private static final long MAX_ENTRY = 64L << 20, MAX_TOTAL = 256L << 20;
    /** Room for a full history (History.MAX) with a marks file and three coaching files for every battle. */
    private static final int MAX_ENTRIES = 60000;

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
        CoachStore.flush(); // a choice recorded a moment ago is in its file before it is copied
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
            for (String folder : FOLDERS) {
                File[] in = new File(filesDir, folder).listFiles();
                if (in == null) continue;
                java.util.Arrays.sort(in);
                for (File m : in) {
                    if (!m.isFile() || leftover(m.getName()) || !okFile(folder + "/" + m.getName())) continue;
                    byte[] b;
                    try { b = read(m); }
                    catch (IOException e) { if (!m.exists()) continue; throw e; } // gone since the folder was listed (a queue file, once sent)
                    put(z, "files/" + folder + "/" + m.getName(), b);
                }
            }
        }
    }

    /** One of a restore's own files, kept beside the real ones while it runs. */
    private static boolean leftover(String name) { return name.endsWith(UNDO) || name.endsWith(STAGED) || name.endsWith(NEW); }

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

    /** A path this version restores: one of FILES, a plain name inside marks/, or a record, journal or queue file inside coach/. */
    static boolean okFile(String f) {
        for (String k : FILES) if (k.equals(f)) return true;
        if (f.startsWith(MARKS + "/")) return okName(f.substring(MARKS.length() + 1));
        return f.startsWith(COACH + "/") && okName(f.substring(COACH.length() + 1))
                && (f.endsWith(".json") || f.endsWith(".jsonl") || f.endsWith(".status"));
    }

    // ---- restoring the files (the settings are put back by the caller, which owns SharedPreferences)

    /**
     * A restore's file changes, made but not yet final: every file that was replaced or removed is kept beside
     * its place (name + ".undo") until finish(). rollback() puts them all back.
     */
    static final class Swap {
        private final List<File[]> moved = new ArrayList<>(); // {the file's place, where the old one is kept (null: there was none)}
        private final File token;
        private Swap(File token) { this.token = token; }

        /** The restore stands: the kept old files go. */
        void finish() {
            for (File[] m : moved) { if (m[1] != null) m[1].delete(); new File(m[0].getPath() + NEW).delete(); }
            token.delete();
        }

        /** The restore is off: every place gets its old file back, or is emptied if it had none. */
        void rollback() {
            for (int i = moved.size() - 1; i >= 0; i--) {
                File dst = moved.get(i)[0], old = moved.get(i)[1];
                dst.delete();
                if (old != null) old.renameTo(dst);
                new File(dst.getPath() + NEW).delete();
            }
            token.delete();
        }
    }

    static final String UNDO = ".undo", STAGED = ".restore", TOKEN = "restore.token";
    /** An empty file beside one the restore put where there was none: it tells recover to take that file away again. */
    static final String NEW = ".new";
    /** The setting that carries a finished restore's token (see recover). */
    static final String TOKEN_PREF = "restoreToken";

    /**
     * Makes the files folder match the backup: every known data file is replaced or, when the backup has none,
     * removed. Nothing is lost on the way: the new files are all written first, each old file is moved aside
     * rather than deleted, and if any step fails everything is put back and the error is thrown. The caller
     * then saves the settings and calls finish(), or rollback() if the settings could not be saved.
     *
     * token is written to files/restore.token first, and the caller saves the same token with the settings:
     * if the app dies in between, recover() can tell on the next start whether the restore went through.
     */
    static Swap swapFiles(Data d, File filesDir, String token) throws IOException {
        CoachStore.flush(); // writes still waiting land now, on the old files, not later on the restored ones
        // Stage an older snapshot as a fresh revision. Never roll back a number already known on this phone.
        Map<String, byte[]> incoming = new LinkedHashMap<>(d.files);
        for (String key : d.files.keySet()) {
            if (!key.startsWith(COACH + "/") || !key.endsWith(".json") || !okFile(key)) continue;
            File local = new File(filesDir, key);
            if (!local.isFile()) continue;
            try {
                JSONObject current = new JSONObject(new String(read(local), StandardCharsets.UTF_8));
                JSONObject restored = new JSONObject(new String(d.files.get(key), StandardCharsets.UTF_8));
                if (current.optInt("rev") <= restored.optInt("rev")) continue;
                int next = current.getInt("rev") + 1;
                incoming.put(key, restored.put("rev", next).toString().getBytes(StandardCharsets.UTF_8));
                incoming.put(key.substring(0, key.length() - 5) + ".status",
                        new JSONObject().put("rev", next).toString().getBytes(StandardCharsets.UTF_8));
            } catch (org.json.JSONException ignored) { } // leave unknown files unchanged
        }
        // 1. write everything first, so a full disk fails before anything is touched
        List<File[]> staged = new ArrayList<>();
        try {
            for (Map.Entry<String, byte[]> e : incoming.entrySet()) {
                if (!okFile(e.getKey())) continue;
                File dst = new File(filesDir, e.getKey());
                File dir = dst.getParentFile();
                if (dir != null && !dir.isDirectory() && !dir.mkdirs()) throw new IOException("couldn't make " + dir.getName());
                File tmp = new File(dst.getPath() + STAGED);
                try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(e.getValue()); o.getFD().sync(); }
                staged.add(new File[]{tmp, dst});
            }
        } catch (IOException e) {
            for (File[] s : staged) s[0].delete();
            throw e;
        }
        File tf = new File(filesDir, TOKEN);
        try (FileOutputStream o = new FileOutputStream(tf)) { o.write(token.getBytes(StandardCharsets.UTF_8)); o.getFD().sync(); }
        catch (IOException e) { for (File[] s : staged) s[0].delete(); throw e; }
        Swap swap = new Swap(tf);
        try {
            // 2. known files the backup doesn't have are moved aside
            List<File> gone = new ArrayList<>();
            for (String f : FILES) if (!incoming.containsKey(f)) gone.add(new File(filesDir, f));
            for (String folder : FOLDERS) {
                File[] old = new File(filesDir, folder).listFiles();
                if (old != null) for (File m : old)
                    if (m.isFile() && !leftover(m.getName()) && !incoming.containsKey(folder + "/" + m.getName())) gone.add(m);
            }
            for (File g : gone) {
                if (!g.exists()) continue;
                File keep = new File(g.getPath() + UNDO);
                keep.delete();
                if (!g.renameTo(keep)) throw new IOException("couldn't set aside " + g.getName());
                swap.moved.add(new File[]{g, keep});
            }
            // 3. each new file takes its place, the old one kept beside it
            for (File[] s : staged) {
                File keep = null;
                if (s[1].exists()) {
                    keep = new File(s[1].getPath() + UNDO);
                    keep.delete();
                    if (!s[1].renameTo(keep)) throw new IOException("couldn't set aside " + s[1].getName());
                } else {
                    File mark = new File(s[1].getPath() + NEW);
                    if (!mark.exists() && !mark.createNewFile()) throw new IOException("couldn't mark " + s[1].getName());
                }
                swap.moved.add(new File[]{s[1], keep});
                if (!s[0].renameTo(s[1])) throw new IOException("couldn't replace " + s[1].getName());
            }
        } catch (IOException e) {
            swap.rollback();
            for (File[] s : staged) s[0].delete();
            throw e;
        }
        return swap;
    }

    /** The whole of swapFiles and finish() in one, for when there are no settings to save with it. */
    static void restoreFiles(Data d, File filesDir) throws IOException {
        swapFiles(d, filesDir, "").finish();
    }

    /**
     * On start: tidies up after a restore the app did not live to finish. If the settings carry the restore's
     * token the restore went through, and only the kept old files are left to remove; if not, the files go back
     * to what they were, to match the settings that were never replaced. Returns what it did: 0 nothing to do,
     * 1 finished a restore, -1 undid one.
     */
    static int recover(File filesDir, String settingsToken) {
        File tf = new File(filesDir, TOKEN);
        if (!tf.exists()) return 0;
        String token = "";
        try { token = new String(read(tf), StandardCharsets.UTF_8); } catch (IOException ignored) { }
        boolean done = !token.isEmpty() && token.equals(settingsToken);
        List<File> all = new ArrayList<>();
        File[] top = filesDir.listFiles();
        if (top != null) all.addAll(java.util.Arrays.asList(top));
        for (String folder : FOLDERS) {
            File[] in = new File(filesDir, folder).listFiles();
            if (in != null) all.addAll(java.util.Arrays.asList(in));
        }
        for (File f : all) {
            String n = f.getPath();
            if (n.endsWith(STAGED)) f.delete();
            else if (n.endsWith(NEW)) {
                // put where there was no file before: an unfinished restore takes it away again
                if (!done) new File(n.substring(0, n.length() - NEW.length())).delete();
                f.delete();
            } else if (n.endsWith(UNDO)) {
                if (done) f.delete();
                else { File dst = new File(n.substring(0, n.length() - UNDO.length())); dst.delete(); f.renameTo(dst); }
            }
        }
        tf.delete();
        return done ? 1 : -1;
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
