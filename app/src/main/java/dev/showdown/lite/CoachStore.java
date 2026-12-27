package dev.showdown.lite;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One coaching file per battle, in files/coach:
 *   room.jsonl   the journal: every choice, state and detail as it came, only ever added to
 *   room.json    the battle built from the journal, its history row, marks and calls; what gets sent
 *   room.status  which revision was sent or refused, and how much of the journal room.json was built from
 *
 * The journal is what matters: the other two can be made again from it. Files are handled on one thread and
 * sending on another, so a slow connection never holds up a choice being written down.
 */
final class CoachStore {
    interface Poster { int post(String url, byte[] body); }

    private static final String JOURNAL = ".jsonl", DOC = ".json", STATUS = ".status";
    /** A battle with nothing recorded for this long is over, even if its end was never seen. */
    private static final long ABANDONED_MS = 3600_000L;
    /** Temporary failures in a row before a round of sending gives up. */
    private static final int MAX_FAILS = 2;

    private static final ExecutorService IO = thread("coach-files"), NET = thread("coach-send");
    private static final AtomicBoolean sendQueued = new AtomicBoolean();
    /** Held for file work and the fields below, never while sending. */
    private static final Object LOCK = new Object();

    @android.annotation.SuppressLint("StaticFieldLeak") // application context only, never an activity
    private static volatile Context ctx;
    private static volatile SharedPreferences prefs;
    private static volatile Poster poster = CoachUpload::post;

    /** Battles (by file name) with a revision not sent yet, refused ones included. */
    private static final LinkedHashSet<String> pending = new LinkedHashSet<>();
    /** Battles recorded since the app started whose end hasn't been seen: name to the time of the last record. */
    private static final Map<String, Long> live = new HashMap<>();
    /** Goes up when the files are cleared or replaced, so an answer still on its way is ignored. */
    private static int gen;
    private static volatile boolean restoring, clearing;

    private CoachStore() { }

    private static ExecutorService thread(String name) {
        return Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            return t;
        });
    }

    // ---- what the app calls

    static void init(Context c, SharedPreferences p) {
        synchronized (CoachStore.class) {
            if (ctx != null) return;
            Context a = c.getApplicationContext();
            prefs = p;
            ctx = java.util.Objects.requireNonNull(a);
        }
        IO.execute(CoachStore::scan);
    }

    /** Writes an event down. The event is read before this returns, so the caller may reuse it. */
    static void record(String room, JSONObject event) {
        if (restoring || ctx == null || event == null || room == null || room.isEmpty()) return;
        String line = event.toString();
        IO.execute(() -> {
            String name = name(room);
            synchronized (LOCK) {
                try { append(name, room, line); } catch (IOException e) { return; }
                live.put(name, System.currentTimeMillis());
            }
            // Something that arrives after the end belongs to a finished battle: bring its file up to date.
            if (file(name, DOC).isFile() && History.lookup(prefs, room, null) != null && update(name)) queueSend();
        });
    }

    /** The battle ended, or its review, marks or rating changed. */
    static void changed(String room) {
        if (restoring || ctx == null || room == null || room.isEmpty()) return;
        IO.execute(() -> { update(name(room)); queueSend(); });
    }

    static void retry() {
        if (restoring || ctx == null) return;
        IO.execute(() -> {
            List<String> old = new ArrayList<>();
            long now = System.currentTimeMillis();
            synchronized (LOCK) {
                for (Map.Entry<String, Long> e : live.entrySet()) if (now - e.getValue() > ABANDONED_MS) old.add(e.getKey());
            }
            for (String n : old) update(n);
            queueSend();
        });
    }

    /** Waits for the records asked for so far to be in their files (not for sending). */
    static void flush() { await(IO); }

    /** Deletes every coaching file on this phone. */
    static void clear() {
        if (ctx == null) return;
        clearing = true;
        IO.execute(() -> {
            synchronized (LOCK) {
                forget();
                File[] all = dir().listFiles();
                if (all != null) for (File f : all) f.delete();
            }
            clearing = false;
            prefs.edit().remove("coachLast").putInt("coachPending", 0).putString("coachError", "").apply();
        });
    }

    /** Restore runs off the UI thread and restarts the process on success. Invalidate in-flight replies. */
    static void pauseForRestore() {
        restoring = true;
        flush();
        synchronized (LOCK) { forget(); }
    }

    /** The files were replaced by a restored backup: starts over from what is there now. */
    static void reset() {
        restoring = false;
        if (ctx == null) return;
        IO.execute(() -> {
            synchronized (LOCK) { forget(); }
            scan();
        });
    }

    private static void forget() { gen++; pending.clear(); live.clear(); }

    // ---- tests

    /** Starts over with this folder and receiver, as after a restart. */
    static void use(Context c, SharedPreferences p, Poster post) {
        drain();
        synchronized (LOCK) { forget(); }
        synchronized (CoachStore.class) { ctx = null; poster = post; }
        init(c, p);
    }

    /** Waits for the files, then for the sending they led to. */
    static void drain() { await(IO); await(NET); }

    private static void await(ExecutorService e) {
        try { e.submit(() -> { }).get(10, TimeUnit.SECONDS); }
        catch (InterruptedException x) { Thread.currentThread().interrupt(); }
        catch (Exception ignored) { }
    }

    // ---- files

    private static String name(String room) { return room.replaceAll("[^A-Za-z0-9_-]", "_"); }

    private static File dir() {
        File d = new File(ctx.getFilesDir(), "coach");
        d.mkdirs();
        return d;
    }

    private static File file(String name, String ext) { return new File(dir(), name + ext); }

    private static void append(String name, String room, String line) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(file(name, JOURNAL), "rw")) {
            long len = f.length();
            StringBuilder sb = new StringBuilder();
            if (len == 0) {
                try { sb.append(new JSONObject().put("type", "room").put("room", room)).append('\n'); }
                catch (org.json.JSONException e) { throw new IOException(e); }
            } else {
                f.seek(len - 1);
                if (f.read() != '\n') sb.append('\n'); // the app died in the middle of a line: only that line is lost
            }
            f.seek(len);
            f.write(sb.append(line).append('\n').toString().getBytes(StandardCharsets.UTF_8));
            f.getFD().sync();
        }
    }

    private static byte[] read(File f) throws IOException {
        try (FileInputStream in = new FileInputStream(f)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    /** The file as JSON; null when it is missing or damaged. */
    private static JSONObject json(File f) {
        if (!f.isFile()) return null;
        try { return new JSONObject(new String(read(f), StandardCharsets.UTF_8)); } catch (Exception e) { return null; }
    }

    private static void write(File f, String text) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) {
            o.write(text.getBytes(StandardCharsets.UTF_8));
            o.getFD().sync();
        }
        if (!tmp.renameTo(f)) throw new IOException("couldn't replace " + f.getName());
    }

    private static final class Status {
        int rev, sent, blocked, historyHash;
        long marked;
        /** The journal's length when the battle's file was last built; -1 for never. */
        long built = -1;


        static Status of(String name) {
            Status s = new Status();
            JSONObject o = json(file(name, STATUS));
            if (o == null) return s;
            s.historyHash = o.optInt("historyHash");
            s.marked = o.optLong("marked");
            s.rev = o.optInt("rev");
            s.sent = o.optInt("sent");
            s.blocked = o.optInt("blocked");
            s.built = o.optLong("built", -1);
            return s;
        }

        void save(String name) throws Exception {
            write(file(name, STATUS), new JSONObject().put("rev", rev).put("sent", sent).put("blocked", blocked)
                    .put("built", built).put("historyHash", historyHash).put("marked", marked).toString());
        }
    }


    private static long marked(String name) {
        return new File(ctx.getFilesDir(), "marks/" + name + ".tsv").lastModified();
    }

    /** On start: what is still to send, and the battles the app closed on before their file was built. */
    private static void scan() {
        String[] all = dir().list();
        if (all != null) {
            // Detect a review persisted just before process death, before changed() could run.
            Map<String, History.E> rows = new HashMap<>();
            for (History.E e : History.all(prefs)) rows.put(e.room, e);
            java.util.Arrays.sort(all);
            for (String f : all) {
                if (!f.endsWith(JOURNAL)) continue;
                String name = f.substring(0, f.length() - JOURNAL.length());
                // One battle at a time, so a new battle's records don't wait behind the whole folder.
                IO.execute(() -> {
                    boolean stale;
                    synchronized (LOCK) {
                        if (restoring || live.containsKey(name)) return;
                        Status s = Status.of(name);
                        stale = s.built != file(name, JOURNAL).length() || (s.rev > 0 && !file(name, DOC).isFile());
                        History.E row = rows.get(name);
                        if (!stale && row != null) {
                            try { stale = row.json().toString().hashCode() != s.historyHash || marked(name) != s.marked; }
                            catch (Exception ignored) { }
                        }
                        if (!stale && s.rev > s.sent) pending.add(name);
                    }
                    if (stale) update(name);
                });
            }
        }
        IO.execute(CoachStore::queueSend);
    }

    // ---- building a battle's file

    /** Builds the battle's file again; a new revision only if something in it changed. True when there is something to send. */
    private static boolean update(String name) {
        if (restoring) return false;
        try {
            byte[] journal;
            synchronized (LOCK) {
                live.remove(name);
                File j = file(name, JOURNAL);
                if (!j.isFile()) return false; // played before this was recorded, or deleted since
                journal = read(j);
            }
            JSONObject doc = build(name, new String(journal, StandardCharsets.UTF_8));
            synchronized (LOCK) {
                Status s = Status.of(name);
                if (doc != null) {
                    JSONObject old = json(file(name, DOC));
                    int rev = Math.max(s.rev, old == null ? 0 : old.optInt("rev"));
                    if (old == null || !content(old).equals(content(new JSONObject(doc.toString())))) {
                        rev++;
                        write(file(name, DOC), doc.put("app", app()).put("rev", rev).toString());
                    } else rev = old.optInt("rev");
                    s.rev = rev;
                    JSONObject history = doc.optJSONObject("history");
                    s.historyHash = history == null ? 0 : history.toString().hashCode();
                    s.marked = marked(name);
                }
                s.built = journal.length;
                s.save(name);
                if (s.rev > s.sent) { pending.add(name); return true; }
                pending.remove(name);
                return false;
            }
        } catch (Exception e) { return false; } // the journal is still there: the next start tries again
    }

    /** The battle as it is sent, without "app" and "rev"; null while there is nothing worth sending. */
    private static JSONObject build(String name, String journal) throws Exception {
        String room = name;
        long start = 0;
        JSONObject meta = new JSONObject();
        List<JSONObject> choices = new ArrayList<>();
        for (String l : journal.split("\n")) {
            JSONObject o;
            try { o = new JSONObject(l); } catch (Exception e) { continue; } // a torn line
            switch (o.optString("type")) {
                case "room": room = o.optString("room", room); break;
                case "choice": {
                    JSONObject c = o.optJSONObject("choice");
                    if (c != null) choices.add(c);
                    break;
                }
                case "state": {
                    String state = o.optString("state");
                    if (state.isEmpty() || !o.has("rqid")) break;
                    int rqid = o.optInt("rqid");
                    for (int i = choices.size() - 1; i >= 0; i--) {
                        JSONObject c = choices.get(i);
                        if (!c.has("rqid") || c.optInt("rqid") != rqid) continue;
                        if (o.has("at") && o.optLong("at") != c.optLong("at")) continue;
                        c.put("state", state);
                        break;
                    }
                    break;
                }
                case "meta":
                    if (start <= 0) start = o.optLong("start"); // the first one: a rejoin shows later times
                    for (String k : new String[]{"side", "p1", "p2", "team"}) if (!o.isNull(k)) meta.put(k, o.get(k));
                    break;
                default: break;
            }
        }
        History.E e = History.lookup(prefs, room, null);
        if (choices.isEmpty() && e == null) return null;

        JSONObject d = new JSONObject().put("v", 1).put("app", "").put("rev", 0).put("room", room);
        d.put("start", start > 0 ? start : JSONObject.NULL);
        for (String k : new String[]{"side", "p1", "p2", "team"}) if (meta.has(k)) d.put(k, meta.get(k));
        JSONArray cs = new JSONArray(), marks = new JSONArray(), calls = new JSONArray();
        for (JSONObject c : choices) cs.put(c);
        d.put("choices", cs);
        if (e != null) d.put("history", e.json());
        for (String[] m : Marks.load(ctx, room)) marks.put(new JSONArray().put(Marks.turn(m)).put(m[1]).put(m[2]));
        for (String[] c : Train.load(ctx)) {
            if (c.length < 8 || !c[7].equals(room)) continue;
            JSONArray row = new JSONArray();
            for (String x : c) row.put(x);
            calls.put(row);
        }
        return d.put("marks", marks).put("calls", calls);
    }

    /** Everything but the revision and the app's version, in a fixed order, to tell whether anything changed. */
    private static String content(JSONObject doc) {
        StringBuilder sb = new StringBuilder();
        canon(doc, sb, new HashSet<>(java.util.Arrays.asList("rev", "app")));
        return sb.toString();
    }

    private static void canon(Object v, StringBuilder sb, Set<String> skip) {
        if (v instanceof JSONObject) {
            JSONObject o = (JSONObject) v;
            List<String> keys = new ArrayList<>();
            for (Iterator<String> it = o.keys(); it.hasNext(); ) { String k = it.next(); if (!skip.contains(k)) keys.add(k); }
            Collections.sort(keys);
            sb.append('{');
            for (String k : keys) { sb.append(JSONObject.quote(k)).append(':'); canon(o.opt(k), sb, Collections.emptySet()); sb.append(','); }
            sb.append('}');
        } else if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v;
            sb.append('[');
            for (int i = 0; i < a.length(); i++) { canon(a.opt(i), sb, Collections.emptySet()); sb.append(','); }
            sb.append(']');
        } else if (v instanceof String) sb.append(JSONObject.quote((String) v));
        else sb.append(v);
    }

    private static String app() {
        try { return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
    }

    // ---- sending

    private static void queueSend() {
        if (restoring || sendQueued.getAndSet(true)) return;
        NET.execute(() -> { sendQueued.set(false); send(); });
    }

    private static void send() {
        String url = prefs.getString("coachUrl", "").trim();
        List<String> todo;
        int g, fails = 0, refused = 0;
        synchronized (LOCK) { todo = new ArrayList<>(pending); g = gen; }
        if (!url.isEmpty()) for (String name : todo) {
            byte[] body;
            int rev;
            synchronized (LOCK) {
                if (clearing || restoring || gen != g || !url.equals(prefs.getString("coachUrl", "").trim())) return; // cleared or restored: that queues its own round
                if (!pending.contains(name)) continue;
                try {
                    Status s = Status.of(name);
                    body = read(file(name, DOC));
                    rev = new JSONObject(new String(body, StandardCharsets.UTF_8)).getInt("rev");
                    if (rev <= s.sent) { pending.remove(name); continue; }
                    if (rev == s.blocked) { refused++; continue; }
                } catch (Exception e) { // damaged: build it again from the journal
                    IO.execute(() -> { if (update(name)) queueSend(); });
                    pending.remove(name);
                    continue;
                }
            }
            int code;
            try { code = poster.post(url, body); } catch (RuntimeException e) { code = 0; }
            synchronized (LOCK) {
                if (clearing || restoring || gen != g || !url.equals(prefs.getString("coachUrl", "").trim())) return;
                Status s = Status.of(name);
                if (code == 200) {
                    fails = 0;
                    s.sent = rev;
                    if (s.rev <= rev) pending.remove(name); // else it changed meanwhile, and that revision is still to go
                    prefs.edit().putLong("coachLast", System.currentTimeMillis()).apply();
                } else if (code == 400 || code == 413) {
                    fails = 0;
                    refused++;
                    s.blocked = rev;
                } else {
                    // To the back of the queue, so one battle that keeps failing can't hold up the rest.
                    pending.remove(name);
                    pending.add(name);
                    if (++fails >= MAX_FAILS) break;
                    continue;
                }
                try { s.save(name); } catch (Exception ignored) { } // at worst the same revision is sent twice
            }
        }
        String error = fails > 0 ? "Couldn't send; will try again later"
                : refused > 0 ? refused + (refused == 1 ? " battle was" : " battles were") + " refused by the receiver" : "";
        synchronized (LOCK) {
            if (clearing || restoring || gen != g || !url.equals(prefs.getString("coachUrl", "").trim())) return;
            prefs.edit().putInt("coachPending", pending.size()).putString("coachError", error).apply();
        }
    }
}
