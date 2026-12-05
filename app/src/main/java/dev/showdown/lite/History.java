package dev.showdown.lite;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Your finished battles, kept on the phone (prefs "history", newest first, at most MAX): the format, the
 * opponent, the result, the team you used, both sides' Pokémon, your Elo after the battle (filled in once
 * pokemonshowdown.com shows the new rating) and the saved or uploaded replay.
 */
final class History {
    static final int MAX = 1000;

    static final class E {
        long time;
        String room = "", format = "", formatName = "", opp = "", team = "", replay = "";
        char result; // 'W', 'L' or 'T'
        String mine = "", theirs = ""; // species, comma-separated
        /** Species each side brought (were on the field) and led with; comma-separated, "" for battles before 0.28. */
        String myBrought = "", oppBrought = "", myLeads = "", oppLeads = "";
        int turns, elo = -1, gamesBefore = -1; // gamesBefore: the format's W+L before this battle (to spot the new rating)
        boolean uploaded;

        JSONObject json() throws Exception {
            return new JSONObject().put("t", time).put("room", room).put("f", format).put("fn", formatName).put("o", opp)
                    .put("team", team).put("rp", replay).put("r", String.valueOf(result)).put("m", mine).put("th", theirs)
                    .put("turns", turns).put("elo", elo).put("gb", gamesBefore).put("up", uploaded)
                    .put("mb", myBrought).put("ob", oppBrought).put("ml", myLeads).put("ol", oppLeads);
        }

        static E from(JSONObject o) {
            E e = new E();
            e.time = o.optLong("t");
            e.room = o.optString("room");
            e.format = o.optString("f");
            e.formatName = o.optString("fn");
            e.opp = o.optString("o");
            e.team = o.optString("team");
            e.replay = o.optString("rp");
            String r = o.optString("r", "T");
            e.result = r.isEmpty() ? 'T' : r.charAt(0);
            e.mine = o.optString("m");
            e.theirs = o.optString("th");
            e.turns = o.optInt("turns");
            e.elo = o.optInt("elo", -1);
            e.gamesBefore = o.optInt("gb", -1);
            e.uploaded = o.optBoolean("up");
            e.myBrought = o.optString("mb");
            e.oppBrought = o.optString("ob");
            e.myLeads = o.optString("ml");
            e.oppLeads = o.optString("ol");
            return e;
        }

        /** The format as the rest of the app words it ("Champions · Random Doubles Battle", not "[Gen 9 Champions] …"). */
        String fmtName() {
            String n = formatName.isEmpty() ? Formats.name(format) : formatName;
            return n.replaceFirst("^\\[Gen 9\\] ", "").replaceFirst("^\\[Gen 9 Champions\\] ", "Champions · ");
        }
    }

    private History() { }

    static List<E> all(SharedPreferences p) {
        List<E> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p.getString("history", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(E.from(a.getJSONObject(i)));
        } catch (Exception ignored) { }
        return out;
    }

    static void save(SharedPreferences p, List<E> list) {
        JSONArray a = new JSONArray();
        try { for (int i = 0; i < list.size() && i < MAX; i++) a.put(list.get(i).json()); } catch (Exception ignored) { }
        p.edit().putString("history", a.toString()).apply();
    }

    /** Adds a finished battle (once per battle room). */
    static void add(SharedPreferences p, E e) {
        List<E> l = all(p);
        for (E x : l) if (!e.room.isEmpty() && x.room.equals(e.room)) return;
        l.add(0, e);
        save(p, l);
    }

    /**
     * After the ratings are fetched: the latest battles without an Elo get the format's rating, when it
     * counts more games than before that battle (so the rating shown includes it).
     */
    static boolean fillElo(SharedPreferences p, String userid) {
        List<E> l = all(p);
        boolean changed = false;
        long now = System.currentTimeMillis();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (E e : l) {
            if (now - e.time > 6 * 3600_000L) break;
            if (!seen.add(e.format)) continue; // only the newest battle of each format
            if (e.elo >= 0 || e.gamesBefore < 0) continue;
            Ratings.R r = Ratings.get(userid, e.format);
            if (r != null && r.w + r.l > e.gamesBefore) { e.elo = r.elo; changed = true; }
        }
        if (changed) save(p, l);
        return changed;
    }

    /** The species of a side that were on the field this battle. */
    static String broughtCsv(Battle.Side s) {
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        for (Battle.Mon m : s.team.values()) if (m.seen && m.species != null && !m.species.isEmpty()) seen.add(m.species.replaceFirst("-Mega(-[XYZ])?$", ""));
        return String.join(",", seen);
    }

    /** Your record against one opponent {wins, losses, ties}, and the time of the last battle (index 3, as days ago, or -1). */
    static int[] recordVs(SharedPreferences p, String opp) {
        int[] r = {0, 0, 0, -1};
        String id = Login.toId(opp);
        if (id.isEmpty()) return r;
        long now = System.currentTimeMillis();
        for (E e : all(p)) {
            if (!Login.toId(e.opp).equals(id)) continue;
            r[e.result == 'W' ? 0 : e.result == 'L' ? 1 : 2]++;
            if (r[3] < 0) r[3] = (int) ((now - e.time) / 86_400_000L);
        }
        return r;
    }

    /** Each team's record {wins, losses, ties}, by team name. */
    static java.util.Map<String, int[]> byTeam(SharedPreferences p) {
        java.util.Map<String, int[]> m = new java.util.HashMap<>();
        for (E e : all(p)) {
            if (e.team.isEmpty()) continue;
            m.computeIfAbsent(e.team, k -> new int[3])[e.result == 'W' ? 0 : e.result == 'L' ? 1 : 2]++;
        }
        return m;
    }

    /** A side's Pokémon: the six shown at team preview, or (no preview) the ones seen in the battle. */
    static String speciesCsv(Battle.Side s) {
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        if (!s.preview.isEmpty()) for (String sp : s.preview) seen.add(sp.replaceFirst("-\\*$", ""));
        else for (Battle.Mon m : s.team.values()) if (m.species != null && !m.species.isEmpty()) seen.add(m.species);
        return String.join(",", seen);
    }
}
