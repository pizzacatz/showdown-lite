package dev.showdown.lite;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Teams saved on this phone (a name and the Showdown export text each), with one "in use" for every
 * format that needs a team. Replaces the old one-team-per-format storage, which is migrated once.
 */
final class Teams {
    static final class T {
        String name, text;
        /** A permanent hidden id, given once: renaming or editing the team keeps it, a copy gets its own. */
        String id = newId();
        /** The version this team was last played with, as "team id/fingerprint" (see Ledger.teamVersion); "" if never. */
        String head = "";
        /** Your own notes on the team, written in the team builder. */
        String notes = "";
        T(String name, String text) { this.name = name; this.text = text; }
        List<Team.Set> sets() { return Team.parse(text); }
    }

    private Teams() { }

    private static final java.util.Random RND = new java.util.Random();

    static String newId() {
        return Long.toHexString(RND.nextLong() | Long.MIN_VALUE).substring(0, 10);
    }

    static List<T> all(SharedPreferences p) {
        migrate(p);
        List<T> out = new ArrayList<>();
        boolean noId = false;
        try {
            JSONArray a = new JSONArray(p.getString("teams", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                T t = new T(o.optString("name", "Team " + (i + 1)), o.optString("text", ""));
                if (o.optString("id").isEmpty()) noId = true; else t.id = o.optString("id");
                t.head = o.optString("head");
                t.notes = o.optString("notes");
                out.add(t);
            }
        } catch (Exception ignored) { }
        if (noId) save(p, out); // teams from before ids: each keeps the one it was just given
        return out;
    }

    static void save(SharedPreferences p, List<T> teams) {
        JSONArray a = new JSONArray();
        try {
            for (T t : teams) a.put(new JSONObject().put("name", t.name).put("text", t.text).put("id", t.id).put("head", t.head).put("notes", t.notes));
        } catch (Exception ignored) { }
        p.edit().putString("teams", a.toString()).apply();
    }

    /**
     * The team in use, as a place in the list (-1 with no teams). It is remembered by the team's permanent id
     * ("teamInUseId"), so adding, deleting, reordering or restoring teams never changes which team it is. The
     * place ("teamInUse") is what builds before 0.82.1 kept; it is still written, and used when the id is
     * missing or its team is gone.
     */
    static int inUse(SharedPreferences p) { return inUse(p, all(p)); }

    static int inUse(SharedPreferences p, List<T> teams) {
        int n = teams.size();
        if (n == 0) return -1;
        String id = p.getString("teamInUseId", "");
        if (!id.isEmpty()) for (int i = 0; i < n; i++) if (teams.get(i).id.equals(id)) return i;
        // No id yet (data from before 0.82.1), or its team is gone: go by the place, and remember that team's id
        // now, so the next change to the list can't move the choice to another team.
        int i = Math.max(0, Math.min(n - 1, p.getInt("teamInUse", 0)));
        p.edit().putString("teamInUseId", teams.get(i).id).putInt("teamInUse", i).apply();
        return i;
    }

    /** Puts the team at this place of the saved list in use. Call it after saving a changed list, not before. */
    static void setInUse(SharedPreferences p, int i) {
        List<T> teams = all(p);
        SharedPreferences.Editor e = p.edit().putInt("teamInUse", i);
        if (i >= 0 && i < teams.size()) e.putString("teamInUseId", teams.get(i).id); else e.remove("teamInUseId");
        e.apply();
    }

    /**
     * Where the team in use sits once the team at {@code deleted} is gone, both as positions in the list
     * before the delete. A team below the deleted one moves up a place; deleting the one in use hands over
     * to the team above it (or the new first team). Only deleting the team in use needs this now that the
     * team in use is remembered by id.
     */
    /**
     * The team as it was sent to the server for a battle: its id, name and text at that moment. The battle is
     * recorded under this one, so switching or editing the team in use while it runs can't put the result on
     * another team or another version.
     */
    static void noteSent(SharedPreferences p, T t) {
        try {
            p.edit().putString("sentTeam", new org.json.JSONObject().put("id", t.id).put("name", t.name).put("text", t.text).toString()).apply();
        } catch (org.json.JSONException ignored) { }
    }

    /** The team last sent for a battle (see noteSent), or null when none was noted. */
    static T sent(SharedPreferences p) {
        try {
            org.json.JSONObject o = new org.json.JSONObject(p.getString("sentTeam", ""));
            T t = new T(o.getString("name"), o.getString("text"));
            t.id = o.getString("id");
            return t;
        } catch (org.json.JSONException e) { return null; }
    }

    static int inUseAfterDelete(int inUse, int deleted) {
        return inUse >= deleted && inUse > 0 ? inUse - 1 : inUse;
    }

    static T current(SharedPreferences p) {
        List<T> all = all(p); // read once: the place is worked out from this same list
        int i = inUse(p, all);
        return i < 0 ? null : all.get(i);
    }

    /**
     * All teams as one text file in the teambuilder's backup format (Showdown's "Backup all teams"):
     * "=== Name ===", a blank line, the team's export, a blank line.
     */
    static String backup(List<T> teams) {
        StringBuilder b = new StringBuilder();
        for (T t : teams) b.append("=== ").append(t.name.replace("===", "")).append(" ===\n\n").append(t.text.trim()).append("\n\n\n");
        return b.toString();
    }

    private static final java.util.regex.Pattern HEADER = java.util.regex.Pattern.compile("^===\\s*(?:\\[([^\\]]*)\\]\\s*)?(.*?)\\s*===\\s*$");

    /** Teams from a backup file (or Showdown's teambuilder backup); text with no "=== Name ===" lines is one team. */
    static List<T> parseBackup(String text, String fallbackName) {
        List<T> out = new ArrayList<>();
        String name = null;
        StringBuilder cur = new StringBuilder();
        for (String line : text.replace("\r", "").split("\n", -1)) {
            java.util.regex.Matcher m = HEADER.matcher(line.trim());
            if (m.matches()) {
                add(out, name, cur, fallbackName);
                name = m.group(2).trim();
                if (name.endsWith("/")) name = name.substring(0, name.length() - 1); // folder-only names
                int slash = name.lastIndexOf('/'); // "Folder/Team" → "Team"
                if (slash >= 0 && slash < name.length() - 1) name = name.substring(slash + 1);
                cur.setLength(0);
            } else cur.append(line).append('\n');
        }
        add(out, name, cur, fallbackName);
        return out;
    }

    private static void add(List<T> out, String name, StringBuilder text, String fallback) {
        String t = text.toString().trim();
        if (t.isEmpty() || Team.parse(t).isEmpty()) return;
        out.add(new T(name == null || name.isEmpty() ? fallback + (out.isEmpty() ? "" : " " + (out.size() + 1)) : name, t));
    }

    private static final java.util.regex.Pattern PASTE = java.util.regex.Pattern.compile("pokepast\\.es/([0-9a-fA-F]{6,})");

    /** The pokepast.es paste id in a text ("https://pokepast.es/1a2b3c…"), or null. */
    static String pasteId(String text) {
        if (text == null) return null;
        java.util.regex.Matcher m = PASTE.matcher(text);
        return m.find() ? m.group(1).toLowerCase(java.util.Locale.ROOT) : null;
    }

    /** Downloads a pokepast.es paste (network: call off the main thread): {title, team text}. */
    static String[] fetchPaste(String id) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL("https://pokepast.es/" + id + "/json").openConnection();
        try {
            c.setConnectTimeout(8000);
            c.setReadTimeout(10000);
            if (c.getResponseCode() != 200) throw new java.io.IOException(c.getResponseCode() == 404 ? "that paste doesn't exist" : "HTTP " + c.getResponseCode());
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            try (java.io.InputStream in = c.getInputStream()) {
                byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) bo.write(buf, 0, n);
            }
            JSONObject o = new JSONObject(bo.toString("UTF-8"));
            return new String[]{o.optString("title", "").trim(), o.optString("paste", "").replace("\r", "").replaceAll("[ \t]+\n", "\n").trim()};
        } finally {
            c.disconnect();
        }
    }

    /** Uploads a team to pokepast.es (its own web form) and returns the new paste's link. */
    static String uploadPaste(String title, String text) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL("https://pokepast.es/create").openConnection();
        try {
            c.setConnectTimeout(8000);
            c.setReadTimeout(15000);
            c.setInstanceFollowRedirects(false); // the answer is a redirect to the new paste
            c.setDoOutput(true);
            c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            String body = "title=" + java.net.URLEncoder.encode(title, "UTF-8") + "&author=&notes="
                    + "&paste=" + java.net.URLEncoder.encode(text.replace("\r", "").replace("\n", "\r\n"), "UTF-8");
            try (java.io.OutputStream o = c.getOutputStream()) { o.write(body.getBytes("UTF-8")); }
            int code = c.getResponseCode();
            String loc = c.getHeaderField("Location");
            if (code / 100 != 3 || loc == null) throw new java.io.IOException("pokepast.es answered HTTP " + code);
            String id = loc.replaceFirst("^https?://pokepast\\.es", "").replaceAll("^/+|/+$", "");
            if (pasteId("https://pokepast.es/" + id) == null) throw new java.io.IOException("unexpected answer: " + loc);
            return "https://pokepast.es/" + id;
        } finally {
            c.disconnect();
        }
    }

    /** Old builds kept one pasted team per format ("team_<formatid>"): turn each distinct one into a saved team. */
    private static void migrate(SharedPreferences p) {
        if (p.contains("teams")) return;
        List<T> found = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        SharedPreferences.Editor e = p.edit();
        for (Map.Entry<String, ?> en : p.getAll().entrySet()) {
            if (!en.getKey().startsWith("team_") || !(en.getValue() instanceof String)) continue;
            String text = ((String) en.getValue()).trim();
            e.remove(en.getKey());
            if (text.isEmpty() || texts.contains(text) || Team.parse(text).isEmpty()) continue;
            texts.add(text);
            found.add(new T(Formats.name(en.getKey().substring(5)) + " team", text));
        }
        JSONArray a = new JSONArray();
        try {
            for (T t : found) a.put(new JSONObject().put("name", t.name).put("text", t.text).put("id", t.id).put("head", t.head).put("notes", t.notes));
        } catch (Exception ignored) { }
        e.putString("teams", a.toString()).putInt("teamInUse", 0).apply();
    }
}
