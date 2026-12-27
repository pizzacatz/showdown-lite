package dev.showdown.lite;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Your finished battles, kept on the phone (newest first, at most MAX): the format, the opponent, the
 * result, the team you used, both sides' Pokémon, your Elo after the battle (filled in once
 * pokemonshowdown.com shows the new rating) and the saved or uploaded replay.
 *
 * They live in their own file (files/history.jsonl, one battle per line, oldest first), not in the
 * settings: the settings file is read at every start and rewritten at every change, and thousands of
 * battles don't belong in it. The file is read once, off the main thread, and kept in memory; a finished
 * battle appends one line.
 */
final class History {
    static final int MAX = 10000;

    static final class E {
        long time;
        String room = "", format = "", formatName = "", opp = "", team = "", replay = "";
        char result; // 'W', 'L' or 'T'
        String mine = "", theirs = ""; // species, comma-separated
        /** Species each side brought (were on the field) and led with; comma-separated, "" for battles before 0.28. */
        String myBrought = "", oppBrought = "", myLeads = "", oppLeads = "";
        int turns, elo = -1, gamesBefore = -1; // gamesBefore: the format's W+L before this battle (to spot the new rating)
        boolean uploaded;
        /** Who Mega Evolved (species, "" for nobody), the best-of set this was a game of (its room, "" for none) and which game. */
        String mega = "", oppMega = "", set = "";
        int game;
        /** Open team sheets were shown; a note of your own. */
        boolean ots;
        String note = "";
        /** The turn you marked as the one that decided the battle; 0 when not marked. */
        int keyTurn;
        /** The mode it was played in (Train.STUDY, TRAIN or EVENT); -1 for battles from before modes. */
        int mode = -1;
        /** Turns starred or noted, and whether the replay has been opened since (the "To review" list). */
        int stars;
        boolean starSeen;
        /** Your own answer to "why did you lose?" (one of Ledger.WHY's keys), "" when not reviewed. */
        String why = "";
        /** The focus this was played under (its text, and the key that says which calls are about it), whether you held to it
         *  ("h", "p" or "l"; "" when not reviewed) and the one correction you wrote. */
        String focus = "", focusKey = "", held = "", fix = "";
        /** On the game that ended a best-of set: how the set went for you ('W', 'L' or 'T'), 0 when not known. */
        char setWon;
        /** Which exact version of the team this was played with (see Ledger.teamVersion), "" when not known. */
        String teamVer = "";
        /** The permanent id of the saved team this was played with (see Teams.T.id), "" before 0.58 or with no team. */
        String teamId = "";
        /** Not stored: the team's id however it is known, worked out once by Ledger.teamKey. */
        transient String tkey;
        /** The moves were read from the log (so a report needn't look for the replay file again). */
        boolean scanned;
        /** How much the rating changed in this battle (the server's own figure), or NO_DELTA when it wasn't told. */
        int delta = NO_DELTA;
        static final int NO_DELTA = Integer.MIN_VALUE;

        JSONObject json() throws Exception {
            JSONObject o = new JSONObject().put("t", time).put("room", room).put("f", format).put("fn", formatName).put("o", opp)
                    .put("team", team).put("rp", replay).put("r", String.valueOf(result)).put("m", mine).put("th", theirs)
                    .put("turns", turns).put("elo", elo).put("gb", gamesBefore).put("up", uploaded)
                    .put("d", delta).put("mb", myBrought).put("ob", oppBrought).put("ml", myLeads).put("ol", oppLeads);
            if (!mega.isEmpty()) o.put("mg", mega);
            if (!oppMega.isEmpty()) o.put("omg", oppMega);
            if (!set.isEmpty()) o.put("set", set).put("g", game);
            if (ots) o.put("ots", true);
            if (!note.isEmpty()) o.put("n", note);
            if (keyTurn > 0) o.put("kt", keyTurn);
            if (mode >= 0) o.put("md", mode);
            if (stars > 0) o.put("st", stars);
            if (starSeen) o.put("ss", true);
            if (!why.isEmpty()) o.put("why", why);
            if (!focus.isEmpty()) o.put("fo", focus).put("fk", focusKey);
            if (!held.isEmpty()) o.put("fh", held);
            if (!fix.isEmpty()) o.put("fx", fix);
            if (scanned) o.put("sc", true);
            if (!teamVer.isEmpty()) o.put("tv", teamVer);
            if (!teamId.isEmpty()) o.put("ti", teamId);
            if (setWon != 0) o.put("sw", String.valueOf(setWon));
            return o;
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
            e.delta = o.optInt("d", NO_DELTA);
            e.myBrought = o.optString("mb");
            e.oppBrought = o.optString("ob");
            e.myLeads = o.optString("ml");
            e.oppLeads = o.optString("ol");
            e.mega = o.optString("mg");
            e.oppMega = o.optString("omg");
            e.set = o.optString("set");
            e.game = o.optInt("g");
            e.ots = o.optBoolean("ots");
            e.note = o.optString("n");
            e.keyTurn = o.optInt("kt", 0);
            e.mode = o.optInt("md", -1);
            e.focus = o.optString("fo", "");
            e.focusKey = o.optString("fk", "");
            e.held = o.optString("fh", "");
            e.fix = o.optString("fx", "");
            e.stars = o.optInt("st", 0);
            e.starSeen = o.optBoolean("ss");
            e.why = o.optString("why");
            e.scanned = o.optBoolean("sc");
            e.teamVer = o.optString("tv");
            e.teamId = o.optString("ti");
            String sw = o.optString("sw");
            e.setWon = sw.isEmpty() ? 0 : sw.charAt(0);
            return e;
        }

        /** The format as the rest of the app words it ("Champions · Random Doubles Battle", not "[Gen 9 Champions] …"). */
        private String shownFmt; // worked out once: pages ask for it for every battle

        String fmtName() {
            if (shownFmt != null) return shownFmt;
            String n = formatName.isEmpty() ? Formats.name(format) : formatName;
            if (n.startsWith("[Gen 9] ")) n = n.substring(8);
            else if (n.startsWith("[Gen 9 Champions] ")) n = "Champions · " + n.substring(18);
            if (!formatName.isEmpty()) shownFmt = n; // a name looked up from the id can still change when the server's list arrives
            return n;
        }
    }

    static final int NO_DELTA = E.NO_DELTA;

    private History() { }

    private static java.io.File file;
    private static volatile ArrayList<E> cache; // newest first; changed only under History.class
    /** Run (on the loading thread) when reading the file changed the team records, so a page drawn before that can redraw. */
    static volatile Runnable onLoaded;
    static boolean loaded() { return cache != null; }
    /** One thread writes the file, so an append and a rewrite can't cross. */
    private static final java.util.concurrent.ExecutorService IO = java.util.concurrent.Executors.newSingleThreadExecutor();

    /** Call once at start: says where the file is and starts reading it in the background. */
    static void init(android.content.Context c, SharedPreferences p) {
        synchronized (History.class) {
            if (file != null) return;
            file = new java.io.File(c.getFilesDir(), "history.jsonl");
        }
        new Thread(() -> {
            load(p);
            boolean changed = teamSummary(p);
            Runnable r = onLoaded;
            onLoaded = null; // it is called this once: kept, it would hold the screen that set it for as long as the app lives
            if (changed && r != null) r.run();
        }, "history-load").start();
    }

    /** Tests: starts over with this file, with no Android around. */
    static void useFile(java.io.File f) {
        flush();
        synchronized (History.class) { file = f; cache = null; }
    }

    private static void load(SharedPreferences p) {
        synchronized (History.class) {
            if (cache != null) return;
            ArrayList<E> out = new ArrayList<>();
            if (file != null && file.exists()) {
                try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(file), java.nio.charset.StandardCharsets.UTF_8), 65536)) {
                    for (String l; (l = r.readLine()) != null; ) {
                        if (l.isEmpty()) continue;
                        try { out.add(E.from(new JSONObject(l))); } catch (Exception ignored) { } // a torn last line
                    }
                } catch (Exception ignored) { }
                java.util.Collections.reverse(out);
                cache = out;
            } else {
                // Before 0.55 the battles were one string in the settings: move them over once.
                try {
                    JSONArray a = new JSONArray(p.getString("history", "[]"));
                    for (int i = 0; i < a.length(); i++) out.add(E.from(a.getJSONObject(i)));
                } catch (Exception ignored) { }
                cache = out;
                if (file != null && p.contains("history")) {
                    String text = text(out);
                    IO.execute(() -> { if (write(text)) p.edit().remove("history").apply(); });
                }
            }
        }
    }

    /** Every battle, newest first. The list is the caller's own; the battles in it are shared. */
    static List<E> all(SharedPreferences p) {
        synchronized (History.class) {
            if (cache == null) load(p);
            return new ArrayList<>(cache);
        }
    }

    /** The battle played in this room, if it is among the newest few (the one that just ended is the newest). */
    /** Any battle by its room, or by its saved replay's file name (the whole history, not only the latest few). */
    static E lookup(SharedPreferences p, String room, String replay) {
        synchronized (History.class) {
            if (cache == null) load(p);
            for (E e : cache) if ((room != null && !room.isEmpty() && e.room.equals(room)) || (replay != null && !replay.isEmpty() && e.replay.equals(replay))) return e;
        }
        return null;
    }

    static E find(SharedPreferences p, String room) {
        synchronized (History.class) {
            if (cache == null) load(p);
            for (int i = 0; i < cache.size() && i < 5; i++) if (cache.get(i).room.equals(room)) return cache.get(i);
        }
        return null;
    }

    static int count(SharedPreferences p) {
        synchronized (History.class) {
            if (cache == null) load(p);
            return cache.size();
        }
    }

    private static String text(List<E> newestFirst) {
        StringBuilder sb = new StringBuilder(newestFirst.size() * 420);
        for (int i = Math.min(newestFirst.size(), MAX) - 1; i >= 0; i--) {
            try { sb.append(newestFirst.get(i).json()).append('\n'); } catch (Exception ignored) { }
        }
        return sb.toString();
    }

    private static boolean write(String text) {
        if (file == null) return false;
        java.io.File tmp = new java.io.File(file.getPath() + ".tmp");
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(tmp)) {
            o.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            o.getFD().sync();
        } catch (Exception e) { return false; }
        return tmp.renameTo(file);
    }

    /** Replaces the list (after a change to battles already in it): the file is rewritten in the background. */
    static void save(SharedPreferences p, List<E> list) {
        final ArrayList<E> snap;
        final int gen;
        synchronized (History.class) {
            cache = new ArrayList<>(list.size() > MAX ? list.subList(0, MAX) : list);
            snap = cache; // never changed in place: add() and save() swap in a new list
            gen = ++saveGen;
        }
        teamSummary(p);
        // Turning thousands of battles into text is the slow part, so it happens on the writer thread. A battle
        // holds only numbers and strings, so reading it there is safe. A rewrite that a later one will replace
        // is skipped: nothing between them can be lost, since the later one holds the whole list.
        IO.execute(() -> {
            synchronized (History.class) { if (gen != saveGen) return; }
            write(text(snap));
        });
    }

    private static int saveGen; // under History.class

    /** Waits for the writes asked for so far (tests; and before the file is copied into a backup). */
    static void flush() {
        try { IO.submit(() -> { }).get(10, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception ignored) { }
    }

    /** Adds a finished battle (once per battle room). */
    static void add(SharedPreferences p, E e) {
        List<E> l = all(p);
        for (E x : l) if (!e.room.isEmpty() && x.room.equals(e.room)) return;
        if (l.size() >= MAX) { l.add(0, e); save(p, l); return; }
        String line;
        try { line = e.json() + "\n"; } catch (Exception x) { return; }
        synchronized (History.class) { ArrayList<E> c = new ArrayList<>(cache); c.add(0, e); cache = c; }
        teamSummary(p);
        IO.execute(() -> {
            if (file == null) return;
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(file, true)) {
                o.write(line.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            } catch (Exception ignored) { }
        });
    }

    /** A best-of set ended (also when a player gave up the rest of it): its newest game keeps how it went. */
    static boolean setSetResult(SharedPreferences p, String setRoom, char won) {
        List<E> l = all(p);
        for (E e : l) {
            if (!e.set.equals(setRoom)) continue;
            if (e.setWon == won) return false;
            e.setWon = won;
            save(p, l);
            CoachStore.changed(e.room);
            return true;
        }
        return false;
    }

    /** The server's "rating: 1026 → 1075" for a battle just finished: its row gets the new rating and the change. */
    static boolean setRating(SharedPreferences p, String room, int from, int to) {
        List<E> l = all(p);
        for (E e : l) {
            if (!e.room.equals(room)) continue;
            if (e.elo == to && e.delta == to - from) return false;
            e.elo = to;
            e.delta = to - from;
            save(p, l);
            return true;
        }
        return false;
    }

    /**
     * The change to show on a row: the stored one, else the difference from the next older rated battle of the
     * same format (right when no rated game in between is missing from the history). list is newest first.
     */
    static int deltaAt(List<E> list, int i) {
        E e = list.get(i);
        if (e.delta != NO_DELTA) return e.delta;
        if (e.elo < 0) return NO_DELTA;
        for (int k = i + 1; k < list.size(); k++) {
            E o = list.get(k);
            if (!o.format.equals(e.format)) continue;
            return o.elo >= 0 && o.gamesBefore >= 0 && e.gamesBefore == o.gamesBefore + 1 ? e.elo - o.elo : NO_DELTA;
        }
        return NO_DELTA;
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
            if (r != null && r.w + r.l > e.gamesBefore) { e.elo = r.elo; changed = true; CoachStore.changed(e.room); }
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

    /**
     * Each team's record {wins, losses, ties}, by the team's permanent id. Home draws this at start, so it never waits for
     * the file: until the battles are in memory it answers from a small summary kept in the settings.
     */
    static java.util.Map<String, int[]> byTeam(SharedPreferences p) {
        java.util.Map<String, int[]> m = new java.util.HashMap<>();
        if (cache == null && file != null) {
            try {
                JSONObject o = new JSONObject(p.getString("teamRecId", "{}"));
                for (java.util.Iterator<String> it = o.keys(); it.hasNext(); ) {
                    String k = it.next();
                    JSONArray a = o.getJSONArray(k);
                    m.put(k, new int[]{a.getInt(0), a.getInt(1), a.getInt(2)});
                }
            } catch (Exception ignored) { }
            return m;
        }
        for (E e : all(p)) {
            String k0 = Ledger.teamKey(p, e); // by the team's permanent id, so a renamed team keeps its record
            if (k0.isEmpty()) continue;
            m.computeIfAbsent(k0, k -> new int[3])[e.result == 'W' ? 0 : e.result == 'L' ? 1 : 2]++;
        }
        return m;
    }

    /** Keeps the summary byTeam() answers from before the file is read. */
    private static boolean teamSummary(SharedPreferences p) {
        try {
            JSONObject o = new JSONObject();
            for (java.util.Map.Entry<String, int[]> e : byTeam(p).entrySet())
                o.put(e.getKey(), new JSONArray().put(e.getValue()[0]).put(e.getValue()[1]).put(e.getValue()[2]));
            String s = o.toString();
            if (s.equals(p.getString("teamRecId", "{}"))) return false;
            p.edit().putString("teamRecId", s).apply();
            return true;
        } catch (Exception ignored) { return false; }
    }

    /** A side's Pokémon: the six shown at team preview, or (no preview) the ones seen in the battle. */
    static String speciesCsv(Battle.Side s) {
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        if (!s.preview.isEmpty()) for (String sp : s.preview) seen.add(sp.replaceFirst("-\\*$", ""));
        else for (Battle.Mon m : s.team.values()) if (m.species != null && !m.species.isEmpty()) seen.add(m.species);
        return String.join(",", seen);
    }
}
