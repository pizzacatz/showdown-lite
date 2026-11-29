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
        T(String name, String text) { this.name = name; this.text = text; }
        List<Team.Set> sets() { return Team.parse(text); }
    }

    private Teams() { }

    static List<T> all(SharedPreferences p) {
        migrate(p);
        List<T> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p.getString("teams", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new T(o.optString("name", "Team " + (i + 1)), o.optString("text", "")));
            }
        } catch (Exception ignored) { }
        return out;
    }

    static void save(SharedPreferences p, List<T> teams) {
        JSONArray a = new JSONArray();
        try {
            for (T t : teams) a.put(new JSONObject().put("name", t.name).put("text", t.text));
        } catch (Exception ignored) { }
        p.edit().putString("teams", a.toString()).apply();
    }

    static int inUse(SharedPreferences p) {
        int n = all(p).size();
        int i = p.getInt("teamInUse", 0);
        return n == 0 ? -1 : Math.max(0, Math.min(n - 1, i));
    }

    static void setInUse(SharedPreferences p, int i) { p.edit().putInt("teamInUse", i).apply(); }

    static T current(SharedPreferences p) {
        List<T> all = all(p);
        int i = inUse(p);
        return i < 0 ? null : all.get(i);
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
            for (T t : found) a.put(new JSONObject().put("name", t.name).put("text", t.text));
        } catch (Exception ignored) { }
        e.putString("teams", a.toString()).putInt("teamInUse", 0).apply();
    }
}
