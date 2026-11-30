package dev.showdown.lite;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Your friends list, kept on the phone (prefs "friends": names in the order added). It works with any name,
 * guest or registered. Whether each friend is online comes from the server's userdetails query
 * ("|/cmd userdetails name" -> "|queryresponse|userdetails|{json}").
 */
final class Friends {
    static final int UNKNOWN = 0, OFFLINE = 1, ONLINE = 2, BATTLING = 3;
    /** userid -> one of the states above (this session only). */
    private static final Map<String, Integer> status = new HashMap<>();

    private Friends() { }

    static List<String> all(SharedPreferences p) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p.getString("friends", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception ignored) { }
        return out;
    }

    private static void save(SharedPreferences p, List<String> l) {
        p.edit().putString("friends", new JSONArray(l).toString()).apply();
    }

    static boolean has(SharedPreferences p, String name) {
        String id = Login.toId(name);
        for (String f : all(p)) if (Login.toId(f).equals(id)) return true;
        return false;
    }

    /** False if the name is empty or already a friend. */
    static boolean add(SharedPreferences p, String name) {
        name = name.trim();
        if (Login.toId(name).isEmpty() || has(p, name)) return false;
        List<String> l = all(p);
        l.add(name);
        save(p, l);
        return true;
    }

    static void remove(SharedPreferences p, String name) {
        String id = Login.toId(name);
        List<String> l = all(p);
        l.removeIf(f -> Login.toId(f).equals(id));
        save(p, l);
    }

    static int status(String name) {
        Integer s = status.get(Login.toId(name));
        return s == null ? UNKNOWN : s;
    }

    /** Reads a userdetails answer; returns the user's id, or null if it isn't one. */
    static String onDetails(String json) {
        try {
            JSONObject o = new JSONObject(json);
            String id = o.optString("userid", Login.toId(o.optString("id")));
            if (id.isEmpty()) return null;
            Object rooms = o.opt("rooms");
            int s = OFFLINE;
            if (rooms instanceof JSONObject) {
                s = ONLINE;
                for (java.util.Iterator<String> it = ((JSONObject) rooms).keys(); it.hasNext(); )
                    if (it.next().replaceFirst("^\\W", "").startsWith("battle-")) { s = BATTLING; break; }
            }
            status.put(id, s);
            return id;
        } catch (Exception e) { return null; }
    }

    static int online(SharedPreferences p) {
        int n = 0;
        for (String f : all(p)) if (status(f) >= ONLINE) n++;
        return n;
    }
}
