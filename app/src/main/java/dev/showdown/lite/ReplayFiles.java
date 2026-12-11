package dev.showdown.lite;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Replays saved as Showdown's own replay files (the HTML its "Download replay" button makes): they open
 * in any browser and in the app's viewer. They go to the app's folder, or a folder the user picked
 * (Storage Access Framework tree, prefs "replayTree").
 */
final class ReplayFiles {
    static final class Item {
        String name;
        Uri uri;
        long time;
    }

    /** What a replay's search matches: the players, the winner, the format and every Pokémon in it. */
    static final class Info {
        String p1 = "", p2 = "", winner = "", format = "";
        int turns;
        final java.util.LinkedHashSet<String> species = new java.util.LinkedHashSet<>();
        /** Each player's team (index 0 = p1, 1 = p2): the team preview, and the ones that came onto the field. */
        @SuppressWarnings("unchecked")
        final java.util.LinkedHashSet<String>[] preview = new java.util.LinkedHashSet[]{new java.util.LinkedHashSet<String>(), new java.util.LinkedHashSet<String>()},
                brought = new java.util.LinkedHashSet[]{new java.util.LinkedHashSet<String>(), new java.util.LinkedHashSet<String>()},
                leads = new java.util.LinkedHashSet[]{new java.util.LinkedHashSet<String>(), new java.util.LinkedHashSet<String>()}; // sent out before turn 1
        /** A side's Pokémon for the row's icons: its preview if there was one, else the ones seen. */
        String teamCsv(int side) { return String.join(",", preview[side].isEmpty() ? brought[side] : preview[side]); }
        String broughtCsv(int side) { return preview[side].isEmpty() ? "" : String.join(",", brought[side]); }

        String search() { return (p1 + " " + p2 + " " + format + " " + String.join(" ", species)).toLowerCase(Locale.ROOT); }
    }

    static final java.util.regex.Pattern LOG = java.util.regex.Pattern.compile("class=\"battle-log-data\">([\\s\\S]*?)</script>");

    /** Reads a replay file's log for its Info (cached in prefs "replayIdx" by file name, since files don't change). */
    static Info info(Context c, SharedPreferences p, Item it, org.json.JSONObject cache) {
        Info in = new Info();
        org.json.JSONObject o = cache.optJSONObject(it.name);
        if (o == null || !o.has("l1")) { // not read yet, or read before the rows showed both teams
            try {
                String html = read(c, it.uri);
                java.util.regex.Matcher m = LOG.matcher(html);
                String log = m.find() ? m.group(1).replace("\\/", "/") : "";
                for (String l : log.split("\n")) {
                    String[] a = l.split("\\|", -1);
                    if (a.length < 3) continue;
                    switch (a[1]) {
                        case "player": if (a.length > 3 && !a[3].isEmpty()) { if (a[2].equals("p1")) in.p1 = a[3]; else if (a[2].equals("p2")) in.p2 = a[3]; } break;
                        case "tier": in.format = a[2]; break;
                        case "win": in.winner = a[2]; break;
                        case "turn": try { in.turns = Math.max(in.turns, Integer.parseInt(a[2].trim())); } catch (NumberFormatException ignored) { } break;
                        case "poke":
                            in.species.add(a[3].split(",")[0].replace("-*", ""));
                            in.preview[a[2].startsWith("p2") ? 1 : 0].add(a[3].split(",")[0].replace("-*", ""));
                            break;
                        case "switch": case "drag": case "replace":
                            if (a.length > 3) {
                                in.species.add(a[3].split(",")[0]);
                                in.brought[a[2].startsWith("p2") ? 1 : 0].add(a[3].split(",")[0].replaceFirst("-Mega(-[XYZ])?$", ""));
                                if (in.turns == 0) in.leads[a[2].startsWith("p2") ? 1 : 0].add(a[3].split(",")[0].replaceFirst("-Mega(-[XYZ])?$", ""));
                            }
                            break;
                        case "detailschange": if (a.length > 3) in.species.add(a[3].split(",")[0]); break;
                        default: break;
                    }
                }
                o = new org.json.JSONObject().put("p1", in.p1).put("p2", in.p2).put("w", in.winner).put("f", in.format)
                        .put("sp", String.join(",", in.species)).put("tn", in.turns)
                        .put("t1", String.join(",", in.preview[0])).put("t2", String.join(",", in.preview[1]))
                        .put("b1", String.join(",", in.brought[0])).put("b2", String.join(",", in.brought[1]))
                        .put("l1", String.join(",", in.leads[0])).put("l2", String.join(",", in.leads[1]));
                cache.put(it.name, o);
            } catch (Exception e) {
                return in;
            }
        } else {
            in.p1 = o.optString("p1");
            in.p2 = o.optString("p2");
            in.winner = o.optString("w");
            in.format = o.optString("f");
            in.turns = o.optInt("tn");
            for (String sp : o.optString("sp").split(",")) if (!sp.isEmpty()) in.species.add(sp);
            for (int k = 0; k < 2; k++) {
                for (String sp : o.optString(k == 0 ? "t1" : "t2").split(",")) if (!sp.isEmpty()) in.preview[k].add(sp);
                for (String sp : o.optString(k == 0 ? "b1" : "b2").split(",")) if (!sp.isEmpty()) in.brought[k].add(sp);
                for (String sp : o.optString(k == 0 ? "l1" : "l2").split(",")) if (!sp.isEmpty()) in.leads[k].add(sp);
            }
        }
        return in;
    }

    private ReplayFiles() { }

    static Uri tree(SharedPreferences p) {
        String s = p.getString("replayTree", null);
        return s == null ? null : Uri.parse(s);
    }

    static File appDir(Context c) {
        File d = new File(c.getExternalFilesDir(null) != null ? c.getExternalFilesDir(null) : c.getFilesDir(), "Replays");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    /** A short description of where replays go. */
    static String folderLabel(Context c, SharedPreferences p) {
        Uri t = tree(p);
        if (t == null) return "App folder";
        String id = DocumentsContract.getTreeDocumentId(t);
        int colon = id.indexOf(':');
        String path = colon >= 0 ? id.substring(colon + 1) : id;
        return path.isEmpty() ? "Storage root" : path;
    }

    /** Builds the replay file the same way Showdown's client does (createReplayFile). */
    /**
     * A battle's lines without a doubled opening. Files saved before 0.63.3 hold everything up to a reconnect
     * twice, because the server sent the log again and both copies were kept. The second copy is the whole
     * battle so far, so the lines from the last |gametype| on are the battle; a log has that line once.
     */
    static List<String> whole(List<String> lines) {
        int n = 0, at = -1;
        for (int i = 0; i < lines.size(); i++) if (lines.get(i).startsWith("|gametype|")) { n++; at = i; }
        return n < 2 ? lines : new ArrayList<>(lines.subList(at, lines.size()));
    }

    static String html(Battle b, List<String> raw) {
        StringBuilder log = new StringBuilder();
        for (int i = 0; i < raw.size(); i++) {
            String l = raw.get(i);
            if (l.startsWith("|split|")) {
                boolean ours = b.me != null && l.substring(7).equals(b.me);
                if (i + 2 < raw.size()) l = ours ? raw.get(i + 1) : raw.get(i + 2);
                i += 2;
            }
            if (l.isEmpty() || l.startsWith("|request|") || l.startsWith("|init|") || l.startsWith("|title|")
                    || l.startsWith("|deinit") || l.startsWith("|noinit|") || l.startsWith("|sentchoice|")) continue;
            if (log.length() > 0) log.append('\n');
            log.append(l);
        }
        String tier = esc(b.format.isEmpty() ? b.formatId() : b.format);
        String p1 = esc(b.p1.name), p2 = esc(b.p2.name);
        String id = b.room.startsWith("battle-") ? b.room.substring(7) : b.room;
        return "<!DOCTYPE html>\n<meta charset=\"utf-8\" />\n<!-- version 1 -->\n"
                + "<title>" + tier + " replay: " + p1 + " vs. " + p2 + "</title>\n"
                + "<style>\nhtml,body {font-family:Verdana, sans-serif;font-size:10pt;margin:0;padding:0;}body{padding:12px 0;}\n</style>\n"
                + "<div class=\"wrapper replay-wrapper\" style=\"max-width:1180px;margin:0 auto\">\n"
                + "<input type=\"hidden\" name=\"replayid\" value=\"" + esc(id) + "\" />\n"
                + "<div class=\"battle\"></div><div class=\"battle-log\"></div><div class=\"replay-controls\"></div><div class=\"replay-controls-2\"></div>\n"
                + "<h1 style=\"font-weight:normal;text-align:center\"><strong>" + tier + "</strong><br />" + p1 + " vs. " + p2 + "</h1>\n"
                + "<script type=\"text/plain\" class=\"battle-log-data\">" + log.toString().replace("/", "\\/") + "</script>\n"
                + "</div>\n"
                + "<script>\nlet daily = Math.floor(Date.now()/1000/60/60/24);document.write('<script src=\"https://play.pokemonshowdown.com/js/replay-embed.js?version'+daily+'\"></'+'script>');\n</script>\n";
    }

    static String fileName(Battle b) {
        String when = new SimpleDateFormat("yyyy-MM-dd HH-mm", Locale.US).format(new Date());
        String fmt = b.format.isEmpty() ? b.formatId() : b.format.replaceFirst("^\\[Gen 9\\] ", "");
        String n = when + " " + fmt + " - " + b.p1.name + " vs " + b.p2.name;
        return n.replaceAll("[\\\\/:*?\"<>|\\[\\]]", " ").replaceAll("\\s+", " ").trim() + ".html";
    }

    /** Writes a text file beside the replays, replacing one of the same name. */
    static void saveText(Context c, SharedPreferences p, String name, String mime, String text) throws Exception {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        Uri t = tree(p);
        if (t == null) {
            try (OutputStream out = new java.io.FileOutputStream(new File(appDir(c), name))) { out.write(data); }
            return;
        }
        ContentResolver cr = c.getContentResolver();
        String docId = DocumentsContract.getTreeDocumentId(t);
        Uri doc = null;
        String[] cols = {DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME};
        try (Cursor cur = cr.query(DocumentsContract.buildChildDocumentsUriUsingTree(t, docId), cols, null, null, null)) {
            while (cur != null && cur.moveToNext()) if (name.equals(cur.getString(1))) doc = DocumentsContract.buildDocumentUriUsingTree(t, cur.getString(0));
        }
        if (doc == null) doc = DocumentsContract.createDocument(cr, DocumentsContract.buildDocumentUriUsingTree(t, docId), mime, name);
        if (doc == null) throw new java.io.IOException("Couldn't create the file");
        try (OutputStream out = cr.openOutputStream(doc, "wt")) {
            if (out == null) throw new java.io.IOException("Couldn't write the file");
            out.write(data);
        }
    }

    /** Writes the file; returns where it went (for the notice), or throws. */
    static String save(Context c, SharedPreferences p, String name, String html) throws Exception {
        byte[] data = html.getBytes(StandardCharsets.UTF_8);
        Uri t = tree(p);
        if (t == null) {
            File f = new File(appDir(c), name);
            try (OutputStream out = new java.io.FileOutputStream(f)) { out.write(data); }
            return "App folder";
        }
        ContentResolver cr = c.getContentResolver();
        Uri parent = DocumentsContract.buildDocumentUriUsingTree(t, DocumentsContract.getTreeDocumentId(t));
        Uri doc = DocumentsContract.createDocument(cr, parent, "text/html", name);
        if (doc == null) throw new java.io.IOException("Couldn't create the file");
        try (OutputStream out = cr.openOutputStream(doc)) {
            if (out == null) throw new java.io.IOException("Couldn't write the file");
            out.write(data);
        }
        return folderLabel(c, p);
    }

    /** Replay files in the folder, newest first. */
    static List<Item> list(Context c, SharedPreferences p) {
        List<Item> out = new ArrayList<>();
        Uri t = tree(p);
        if (t == null) {
            File[] fs = appDir(c).listFiles();
            if (fs != null) for (File f : fs) {
                if (!f.getName().toLowerCase(Locale.US).endsWith(".html")) continue;
                Item it = new Item();
                it.name = f.getName();
                it.uri = Uri.fromFile(f);
                it.time = f.lastModified();
                out.add(it);
            }
        } else {
            String docId = DocumentsContract.getTreeDocumentId(t);
            Uri kids = DocumentsContract.buildChildDocumentsUriUsingTree(t, docId);
            String[] cols = {DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED};
            try (Cursor cur = c.getContentResolver().query(kids, cols, null, null, null)) {
                while (cur != null && cur.moveToNext()) {
                    String name = cur.getString(1);
                    if (name == null || !name.toLowerCase(Locale.US).endsWith(".html")) continue;
                    Item it = new Item();
                    it.name = name;
                    it.uri = DocumentsContract.buildDocumentUriUsingTree(t, cur.getString(0));
                    it.time = cur.isNull(2) ? 0 : cur.getLong(2);
                    out.add(it);
                }
            } catch (Exception ignored) { }
        }
        out.sort((a, b) -> a.time != b.time ? Long.compare(b.time, a.time) : b.name.compareTo(a.name));
        return out;
    }

    static String read(Context c, Uri uri) throws Exception {
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new java.io.IOException("Couldn't open the file");
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        }
    }

    static boolean delete(Context c, Uri uri) {
        try {
            if ("file".equals(uri.getScheme())) return new File(uri.getPath()).delete();
            return DocumentsContract.deleteDocument(c.getContentResolver(), uri);
        } catch (Exception e) {
            return false;
        }
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
