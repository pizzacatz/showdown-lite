package dev.showdown.lite;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reports and game plans over the match history, modelled on Battle Ledger (github.com/pizzacatz/battle-ledger):
 * usage and win rates, lead and back pairs, the matchup against every opposing Pokémon, move usage, best-of
 * sets, and plans against opposing archetypes with your real record for each.
 *
 * Nothing here touches the network. The history already holds each battle's teams, leads and result, so a
 * report is a pass over a list in memory. Moves are the one thing the history doesn't hold: they are read
 * from the battle's log when it ends (or later from its saved replay file) into their own file
 * (files/moves.jsonl), which is only opened when a report shows moves.
 */
final class Ledger {
    private Ledger() { }

    // ------------------------------------------------------------------ reading a log

    /** What a battle's log says beyond what the history keeps. Index 0 = p1, 1 = p2. */
    static final class Scan {
        final String[] name = {"", ""}, mega = {"", ""};
        boolean ots;
        @SuppressWarnings("unchecked")
        final Map<String, Map<String, Integer>>[] moves = new Map[]{new LinkedHashMap<String, Map<String, Integer>>(), new LinkedHashMap<String, Map<String, Integer>>()};
    }

    private static String base(String details) {
        return details.split(",")[0].replaceFirst("-Mega(-[XYZ])?$", "");
    }

    /** "p1a: Nick" → "p1: Nick" (a Pokémon keeps its name when it changes slot). */
    private static String ident(String s) {
        int c = s.indexOf(':');
        return c < 2 ? s : s.substring(0, 2) + s.substring(c);
    }

    static Scan scan(Iterable<String> lines) {
        Scan sc = new Scan();
        Map<String, String> species = new HashMap<>();
        for (String l : lines) {
            if (l.length() < 3 || l.charAt(0) != '|') continue;
            String[] a = l.split("\\|", -1);
            if (a.length < 3) continue;
            int side = a[2].startsWith("p2") ? 1 : 0;
            switch (a[1]) {
                case "player":
                    if (a.length > 3 && !a[3].isEmpty()) sc.name[side] = a[3];
                    break;
                case "showteam":
                    sc.ots = true;
                    break;
                case "switch": case "drag": case "replace":
                    if (a.length > 3) species.put(ident(a[2]), base(a[3]));
                    break;
                case "detailschange":
                    if (a.length > 3 && a[3].split(",")[0].matches(".*-Mega(-[XYZ])?$")) sc.mega[side] = base(a[3]);
                    break;
                case "-mega":
                    if (a.length > 3 && sc.mega[side].isEmpty()) {
                        String sp = species.get(ident(a[2]));
                        sc.mega[side] = sp != null ? sp : a[3];
                    }
                    break;
                case "move": {
                    if (a.length < 4) break;
                    boolean called = false; // a move another move or an ability made it use isn't a choice
                    for (int i = 4; i < a.length; i++) if (a[i].startsWith("[from]")) called = true;
                    if (called) break;
                    String sp = species.get(ident(a[2]));
                    if (sp == null) break;
                    sc.moves[side].computeIfAbsent(sp, k -> new LinkedHashMap<>()).merge(a[3], 1, Integer::sum);
                    break;
                }
                default: break;
            }
        }
        return sc;
    }

    // ------------------------------------------------------------------ the moves file

    private static File movesFile;
    private static Map<String, JSONObject> moves; // by battle room; guarded by Ledger.class

    private static Map<String, JSONObject> moves(Context c) {
        synchronized (Ledger.class) {
            if (moves != null) return moves;
            movesFile = new File(c.getFilesDir(), "moves.jsonl");
            Map<String, JSONObject> m = new HashMap<>();
            if (movesFile.exists()) {
                try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(movesFile), StandardCharsets.UTF_8), 65536)) {
                    for (String l; (l = r.readLine()) != null; ) {
                        try { JSONObject o = new JSONObject(l); m.put(o.optString("r"), o); } catch (Exception ignored) { }
                    }
                } catch (Exception ignored) { }
            }
            return moves = m;
        }
    }

    /** Keeps one battle's moves: yours under "m", the opponent's under "o". */
    static void putMoves(Context c, String room, Scan sc, int me) {
        if (room == null || room.isEmpty()) return;
        try {
            JSONObject o = new JSONObject().put("r", room).put("m", json(sc.moves[me])).put("o", json(sc.moves[1 - me]));
            synchronized (Ledger.class) {
                moves(c).put(room, o);
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(movesFile, true)) {
                    out.write((o + "\n").getBytes(StandardCharsets.UTF_8));
                }
            }
        } catch (Exception ignored) { }
    }

    private static JSONObject json(Map<String, Map<String, Integer>> m) throws Exception {
        JSONObject o = new JSONObject();
        for (Map.Entry<String, Map<String, Integer>> e : m.entrySet()) {
            JSONObject mv = new JSONObject();
            for (Map.Entry<String, Integer> x : e.getValue().entrySet()) mv.put(x.getKey(), x.getValue());
            o.put(e.getKey(), mv);
        }
        return o;
    }

    /** One Pokémon's moves over a set of battles. */
    static final class MoveUse {
        String species;
        int games; // battles it used a move in
        final Map<String, int[]> moves = new LinkedHashMap<>(); // move → {times used, battles used in}
    }

    /** Your Pokémon's (or, with foe, the opponents') move usage over these battles, most used Pokémon first. */
    static List<MoveUse> moveUse(Context c, List<History.E> list, boolean foe) {
        Map<String, JSONObject> all = moves(c);
        Map<String, MoveUse> by = new LinkedHashMap<>();
        synchronized (Ledger.class) {
            for (History.E e : list) {
                JSONObject o = all.get(e.room);
                JSONObject side = o == null ? null : o.optJSONObject(foe ? "o" : "m");
                if (side == null) continue;
                for (java.util.Iterator<String> it = side.keys(); it.hasNext(); ) {
                    String sp = it.next();
                    JSONObject mv = side.optJSONObject(sp);
                    if (mv == null || mv.length() == 0) continue;
                    MoveUse u = by.computeIfAbsent(sp, k -> { MoveUse x = new MoveUse(); x.species = k; return x; });
                    u.games++;
                    for (java.util.Iterator<String> mi = mv.keys(); mi.hasNext(); ) {
                        String name = mi.next();
                        int[] n = u.moves.computeIfAbsent(name, k -> new int[2]);
                        n[0] += mv.optInt(name);
                        n[1]++;
                    }
                }
            }
        }
        List<MoveUse> out = new ArrayList<>(by.values());
        out.sort((x, y) -> y.games - x.games);
        for (MoveUse u : out) {
            List<Map.Entry<String, int[]>> es = new ArrayList<>(u.moves.entrySet());
            es.sort((x, y) -> y.getValue()[0] - x.getValue()[0]);
            u.moves.clear();
            for (Map.Entry<String, int[]> x : es) u.moves.put(x.getKey(), x.getValue());
        }
        return out;
    }

    /**
     * Battles from before moves were kept: reads each one's saved replay file once for its moves, Mega and
     * team sheets. Runs off the main thread; returns how many battles it filled in.
     */
    static int backfill(Context c, SharedPreferences p) {
        List<History.E> list = History.all(p);
        List<History.E> todo = new ArrayList<>();
        for (History.E e : list) if (!e.scanned && !e.replay.isEmpty()) todo.add(e);
        if (todo.isEmpty()) return 0;
        Map<String, ReplayFiles.Item> files = new HashMap<>();
        for (ReplayFiles.Item it : ReplayFiles.list(c, p)) files.put(it.name, it);
        int n = 0;
        for (History.E e : todo) {
            e.scanned = true; // a missing or unreadable file isn't looked for again
            ReplayFiles.Item it = files.get(e.replay);
            if (it == null) continue;
            try {
                java.util.regex.Matcher m = ReplayFiles.LOG.matcher(ReplayFiles.read(c, it.uri));
                if (!m.find()) continue;
                Scan sc = scan(Arrays.asList(m.group(1).replace("\\/", "/").split("\n")));
                String opp = Login.toId(e.opp);
                int me = Login.toId(sc.name[0]).equals(opp) ? 1 : Login.toId(sc.name[1]).equals(opp) ? 0 : -1;
                if (me < 0) continue;
                e.mega = sc.mega[me];
                e.oppMega = sc.mega[1 - me];
                e.ots = sc.ots;
                putMoves(c, e.room, sc, me);
                n++;
            } catch (Exception ignored) { }
        }
        History.save(p, History.all(p)); // the same battles, now marked as read
        return n;
    }

    // ------------------------------------------------------------------ names and team versions

    /** Two names for one Pokémon: the same, or one is a form of the other ("Aegislash" and "Aegislash-Blade"). */
    static boolean sameMon(String a, String b) {
        return a.equals(b) || a.startsWith(b + "-") || b.startsWith(a + "-");
    }

    /**
     * Names as the team lists them. A battle keeps its teams under the names shown at team preview, but who came
     * in and who led under the form they had at the time, so a Pokémon that changed form would count as another.
     */
    static List<String> fold(String namesCsv, String teamCsv) {
        List<String> team = csv(teamCsv), out = new ArrayList<>();
        for (String n : csv(namesCsv)) {
            String as = n;
            if (!team.contains(n)) for (String t : team) if (sameMon(n, t)) { as = t; break; }
            if (!out.contains(as)) out.add(as);
        }
        return out;
    }

    static List<String> myLeads(History.E e) { return fold(e.myLeads, e.mine); }
    static List<String> oppLeads(History.E e) { return fold(e.oppLeads, e.theirs); }

    /** Everything a side brought; the leads are always part of it. */
    static List<String> myBrought(History.E e) { return fold(e.myLeads + "," + e.myBrought, e.mine); }
    static List<String> oppBrought(History.E e) { return fold(e.oppLeads + "," + e.oppBrought, e.theirs); }

    /** Your Pokémon that were brought but did not lead. */
    static List<String> back(History.E e) {
        List<String> b = myBrought(e);
        b.removeAll(myLeads(e));
        return b;
    }

    /** Whether a battle's team is these Pokémon and no others. */
    static boolean sameTeam(List<String> team, List<String> members) {
        if (team.size() != members.size()) return false;
        for (String m : members) {
            boolean found = false;
            for (String t : team) if (sameMon(t, m)) { found = true; break; }
            if (!found) return false;
        }
        return true;
    }

    private static Map<String, Ver> versions; // the team versions written down so far, by fingerprint; guarded by Ledger.class

    /**
     * A short fingerprint of a team exactly as it is now: any change to a Pokémon, move, item or stat gives
     * another, the order of the Pokémon doesn't. Each battle keeps the fingerprint of the team it was played
     * with, and the team's text is written once per fingerprint to files/teamvers.jsonl, so a report can later
     * tell one version of a team from the next.
     */
    static String[] fingerprint(String text) {
        try {
            List<String> blocks = new ArrayList<>();
            for (String b : text.replace("\r", "").trim().split("\n\\s*\n")) {
                StringBuilder sb = new StringBuilder();
                for (String l : b.split("\n")) if (!l.trim().isEmpty()) sb.append(l.trim()).append('\n');
                if (sb.length() > 0) blocks.add(sb.toString());
            }
            if (blocks.isEmpty()) return null;
            java.util.Collections.sort(blocks);
            String norm = String.join("\n", blocks);
            byte[] h = java.security.MessageDigest.getInstance("SHA-1").digest(norm.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 5; i++) hex.append(String.format("%02x", h[i]));
            return new String[]{hex.toString(), norm};
        } catch (Exception ex) {
            return null;
        }
    }

    /** A team version as it was written down: its fingerprint, the team's name then, and its text. */
    static final class Ver {
        String v = "", name = "", text = "";
    }

    private static Map<String, Ver> vers(Context c) {
        synchronized (Ledger.class) {
            if (versions != null) return versions;
            Map<String, Ver> m = new HashMap<>();
            File f = new File(c.getFilesDir(), "teamvers.jsonl");
            if (f.exists()) try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(f), StandardCharsets.UTF_8))) {
                for (String l; (l = r.readLine()) != null; ) try {
                    JSONObject o = new JSONObject(l);
                    Ver x = new Ver();
                    x.v = o.optString("v");
                    x.name = o.optString("name");
                    x.text = o.optString("text");
                    m.put(x.v, x);
                } catch (Exception ignored) { }
            } catch (Exception ignored) { }
            return versions = m;
        }
    }

    static Ver version(Context c, String v) {
        synchronized (Ledger.class) { return vers(c).get(v); }
    }

    /** The fingerprint of the team as it is now, written down with its text the first time it is seen. */
    static String teamVersion(Context c, String name, String text) {
        String[] fp = fingerprint(text);
        if (fp == null) return "";
        synchronized (Ledger.class) {
            Map<String, Ver> m = vers(c);
            if (!m.containsKey(fp[0])) {
                Ver x = new Ver();
                x.v = fp[0];
                x.name = name;
                x.text = fp[1];
                m.put(x.v, x);
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(new File(c.getFilesDir(), "teamvers.jsonl"), true)) {
                    out.write((new JSONObject().put("v", x.v).put("name", name).put("t", System.currentTimeMillis()).put("text", x.text) + "\n").getBytes(StandardCharsets.UTF_8));
                } catch (Exception ignored) { }
            }
        }
        return fp[0];
    }

    /** What changed from one version of a team to the next, one line per Pokémon, in plain words. */
    static List<String> changes(String oldText, String newText) {
        Map<String, Team.Set> was = new LinkedHashMap<>(), now = new LinkedHashMap<>();
        for (Team.Set x : Team.parse(oldText)) was.put(x.species, x);
        for (Team.Set x : Team.parse(newText)) now.put(x.species, x);
        List<String> out = new ArrayList<>(), gone = new ArrayList<>(), came = new ArrayList<>();
        for (String sp : was.keySet()) if (!now.containsKey(sp)) gone.add(sp);
        for (String sp : now.keySet()) if (!was.containsKey(sp)) came.add(sp);
        if (gone.size() == 1 && came.size() == 1) out.add(gone.get(0) + " replaced by " + came.get(0));
        else {
            for (String sp : gone) out.add(sp + " removed");
            for (String sp : came) out.add(sp + " added");
        }
        for (Map.Entry<String, Team.Set> en : now.entrySet()) {
            Team.Set a = was.get(en.getKey()), b = en.getValue();
            if (a == null) continue;
            List<String> parts = new ArrayList<>();
            if (!a.item.equals(b.item)) parts.add((a.item.isEmpty() ? "no item" : a.item) + " → " + (b.item.isEmpty() ? "no item" : b.item));
            if (!a.ability.equals(b.ability)) parts.add((a.ability.isEmpty() ? "no ability" : a.ability) + " → " + (b.ability.isEmpty() ? "no ability" : b.ability));
            List<String> out2 = new ArrayList<>(a.moves), in2 = new ArrayList<>(b.moves);
            out2.removeAll(b.moves);
            in2.removeAll(a.moves);
            if (out2.size() == in2.size()) for (int i = 0; i < out2.size(); i++) parts.add(out2.get(i) + " → " + in2.get(i));
            else {
                for (String m : out2) parts.add(m + " dropped");
                for (String m : in2) parts.add(m + " added");
            }
            if (!a.nature.equals(b.nature) || !Arrays.equals(a.evs, b.evs) || !Arrays.equals(a.ivs, b.ivs)) parts.add("stats changed");
            if (parts.isEmpty() && (!a.name.equals(b.name) || !a.gender.equals(b.gender) || !a.tera.equals(b.tera) || a.level != b.level
                    || a.shiny != b.shiny || a.happiness != b.happiness || !a.extra.equals(b.extra))) parts.add("other details changed");
            if (!parts.isEmpty()) out.add(en.getKey() + ": " + String.join(", ", parts));
        }
        return out;
    }

    /** Forgets the moves and team versions kept for the history (when the history itself is deleted). */
    static void clear(Context c) {
        synchronized (Ledger.class) {
            new File(c.getFilesDir(), "moves.jsonl").delete();
            new File(c.getFilesDir(), "teamvers.jsonl").delete();
            if (moves != null) moves.clear();
            versions = null;
        }
    }

    /** Drops the moves of battles that are no longer in the history, once there are enough of them to matter. */
    static void pruneMoves(Context c, List<History.E> all) {
        synchronized (Ledger.class) {
            Map<String, JSONObject> m = moves(c);
            if (m.size() <= all.size() + 50) return;
            java.util.Set<String> rooms = new java.util.HashSet<>();
            for (History.E e : all) rooms.add(e.room);
            m.keySet().retainAll(rooms);
            File tmp = new File(movesFile.getPath() + ".tmp");
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(tmp)) {
                for (JSONObject o : m.values()) out.write((o + "\n").getBytes(StandardCharsets.UTF_8));
            } catch (Exception ex) { return; }
            tmp.renameTo(movesFile);
        }
    }

    // ------------------------------------------------------------------ filters

    static final class Filter {
        String format = "", team = "", vs = "";
        List<String> members; // only battles played with exactly these Pokémon; null for any
        String version = "";  // only battles played with this exact version of a team; "" for any
        int days; // 0 = all time
        char result; // 0 = any, 'W' or 'L'

        boolean any() { return !team.isEmpty() || !vs.isEmpty() || days > 0 || result != 0; }
    }

    static List<String> csv(String s) {
        List<String> out = new ArrayList<>();
        for (String x : s.split(",")) if (!x.isEmpty()) out.add(x);
        return out;
    }

    static List<History.E> filter(List<History.E> all, Filter f) {
        long since = f.days > 0 ? System.currentTimeMillis() - f.days * 86_400_000L : 0;
        List<History.E> out = new ArrayList<>();
        for (History.E e : all) {
            if (!f.format.isEmpty() && !e.format.equals(f.format)) continue;
            if (!f.team.isEmpty() && !e.team.equals(f.team)) continue;
            if (f.members != null && !sameTeam(csv(e.mine), f.members)) continue;
            if (!f.version.isEmpty() && !e.teamVer.equals(f.version)) continue;
            if (e.time < since) continue;
            if (f.result != 0 && e.result != f.result) continue;
            if (!f.vs.isEmpty() && !csv(e.theirs).contains(f.vs)) continue;
            out.add(e);
        }
        return out;
    }

    // ------------------------------------------------------------------ the report

    /** A count of battles and how many of them were won. */
    static final class WL {
        int n, w;
        void add(boolean win) { n++; if (win) w++; }
        int pct() { return n == 0 ? 0 : Math.round(100f * w / n); }
    }

    static final class Mon {
        String name;
        final WL team = new WL(), brought = new WL(), led = new WL(), mega = new WL();
    }

    static final class Pair {
        String a, b;
        final WL wl = new WL();
    }

    /** A best-of set: its games oldest first. */
    static final class SetRec {
        String opp;
        long time;
        final List<History.E> games = new ArrayList<>();
        int w, l, need = 2; // need: the wins that take the set (2 in a best of three)
        char decided;       // how the set ended when the game says so (a player can give up the rest): 'W', 'L' or 'T'
        boolean won() { return decided != 0 ? decided == 'W' : w > l; }
        boolean tied() { return decided == 'T'; }
        boolean complete() { return decided != 0 || w >= need || l >= need; }
    }

    static final class Report {
        final WL all = new WL(), ots = new WL(), cts = new WL(), megaGames = new WL(), noMega = new WL();
        int losses, ties;
        float turnsWin = -1, turnsLoss = -1;
        final List<Mon> mine = new ArrayList<>(), foes = new ArrayList<>();
        final List<Pair> leads = new ArrayList<>(), backs = new ArrayList<>(), foeLeads = new ArrayList<>();
        final List<SetRec> sets = new ArrayList<>();
        int setsWon, setsLost;
        boolean anyPreview, anyOts;
    }

    private static Pair pair(Map<String, Pair> m, List<String> two) {
        List<String> s = new ArrayList<>(two);
        java.util.Collections.sort(s);
        return m.computeIfAbsent(s.get(0) + "+" + s.get(1), k -> { Pair p = new Pair(); p.a = s.get(0); p.b = s.get(1); return p; });
    }

    private static Mon mon(Map<String, Mon> m, String sp) {
        return m.computeIfAbsent(sp, k -> { Mon x = new Mon(); x.name = k; return x; });
    }

    private static final java.util.regex.Pattern BEST_OF = java.util.regex.Pattern.compile("bestof(\\d+)");

    static Report report(List<History.E> list) {
        Report r = new Report();
        Map<String, Mon> mine = new LinkedHashMap<>(), foes = new LinkedHashMap<>();
        Map<String, Pair> leads = new LinkedHashMap<>(), backs = new LinkedHashMap<>(), foeLeads = new LinkedHashMap<>();
        Map<String, SetRec> sets = new LinkedHashMap<>();
        long tw = 0, tl = 0;
        int nw = 0, nl = 0;
        for (History.E e : list) {
            boolean win = e.result == 'W';
            r.all.add(win);
            if (e.result == 'L') r.losses++; else if (!win) r.ties++;
            if (e.turns > 0) { if (win) { tw += e.turns; nw++; } else if (e.result == 'L') { tl += e.turns; nl++; } }
            if (!e.set.isEmpty()) {
                SetRec s = sets.computeIfAbsent(e.set, k -> {
                    SetRec x = new SetRec();
                    java.util.regex.Matcher bo = BEST_OF.matcher(k);
                    if (bo.find()) x.need = Integer.parseInt(bo.group(1)) / 2 + 1;
                    return x;
                });
                if (e.setWon != 0) s.decided = e.setWon;
                s.games.add(0, e); // the list is newest first
                s.opp = e.opp;
                s.time = e.time;
                if (win) s.w++; else if (e.result == 'L') s.l++;
            }
            if (!win && e.result != 'L') continue; // a tie is neither a win nor a loss: it stays out of every win rate
            if (e.scanned || e.ots) { (e.ots ? r.ots : r.cts).add(win); if (e.ots) r.anyOts = true; }
            if (e.scanned) (e.mega.isEmpty() ? r.noMega : r.megaGames).add(win);
            List<String> myLeads = myLeads(e), oppLeads = oppLeads(e);
            boolean preview = !e.myBrought.isEmpty() || !e.oppBrought.isEmpty();
            if (preview) r.anyPreview = true;
            for (String sp : csv(e.mine)) mon(mine, sp).team.add(win);
            for (String sp : myBrought(e)) mon(mine, sp).brought.add(win);
            for (String sp : myLeads) mon(mine, sp).led.add(win);
            for (String sp : fold(e.mega, e.mine)) mon(mine, sp).mega.add(win);
            for (String sp : csv(e.theirs)) mon(foes, sp).team.add(win);
            for (String sp : oppBrought(e)) mon(foes, sp).brought.add(win);
            for (String sp : oppLeads) mon(foes, sp).led.add(win);
            for (String sp : fold(e.oppMega, e.theirs)) mon(foes, sp).mega.add(win);
            if (myLeads.size() == 2) pair(leads, myLeads).wl.add(win);
            if (oppLeads.size() == 2) pair(foeLeads, oppLeads).wl.add(win);
            List<String> bk = back(e);
            if (bk.size() == 2) pair(backs, bk).wl.add(win);
        }
        if (nw > 0) r.turnsWin = tw / (float) nw;
        if (nl > 0) r.turnsLoss = tl / (float) nl;
        r.mine.addAll(mine.values());
        r.mine.sort((x, y) -> y.brought.n != x.brought.n ? y.brought.n - x.brought.n : y.team.n - x.team.n);
        r.foes.addAll(foes.values());
        r.foes.sort((x, y) -> y.team.n != x.team.n ? y.team.n - x.team.n : y.brought.n - x.brought.n);
        for (List<Pair> ps : Arrays.asList(r.leads, r.backs, r.foeLeads)) {
            ps.addAll((ps == r.leads ? leads : ps == r.backs ? backs : foeLeads).values());
            ps.sort((x, y) -> y.wl.n - x.wl.n);
        }
        for (SetRec s : sets.values()) {
            r.sets.add(s);
            if (s.complete() && !s.tied()) { if (s.won()) r.setsWon++; else r.setsLost++; }
        }
        return r;
    }

    // ------------------------------------------------------------------ game plans

    static final class Plan {
        final String[] lead = {"", ""}, back = {"", ""};
        String notes = "";

        List<String> leads() { return filled(lead); }
        List<String> backs() { return filled(back); }
        boolean empty() { return leads().isEmpty() && backs().isEmpty() && notes.trim().isEmpty(); }
    }

    private static List<String> filled(String[] a) {
        List<String> out = new ArrayList<>();
        for (String s : a) if (s != null && !s.isEmpty()) out.add(s);
        return out;
    }

    /** An opposing team you want a plan for: its Pokémon and your plans against it. */
    static final class Arch {
        String id = "", name = "";
        final List<String> team = new ArrayList<>();
        final List<Plan> plans = new ArrayList<>();
    }

    static List<Arch> archs(SharedPreferences p) {
        List<Arch> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p.getString("plans", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Arch x = new Arch();
                x.id = o.optString("id");
                x.name = o.optString("name");
                x.team.addAll(csv(o.optString("team")));
                JSONArray ps = o.optJSONArray("plans");
                for (int k = 0; ps != null && k < ps.length(); k++) {
                    JSONObject po = ps.getJSONObject(k);
                    Plan pl = new Plan();
                    List<String> l = csv(po.optString("lead")), b = csv(po.optString("back"));
                    for (int j = 0; j < 2; j++) { if (j < l.size()) pl.lead[j] = l.get(j); if (j < b.size()) pl.back[j] = b.get(j); }
                    pl.notes = po.optString("notes");
                    x.plans.add(pl);
                }
                out.add(x);
            }
        } catch (Exception ignored) { }
        return out;
    }

    static void saveArchs(SharedPreferences p, List<Arch> list) {
        JSONArray a = new JSONArray();
        try {
            for (Arch x : list) {
                JSONArray ps = new JSONArray();
                for (Plan pl : x.plans)
                    ps.put(new JSONObject().put("lead", String.join(",", pl.leads())).put("back", String.join(",", pl.backs())).put("notes", pl.notes));
                a.put(new JSONObject().put("id", x.id).put("name", x.name).put("team", String.join(",", x.team)).put("plans", ps));
            }
        } catch (Exception ignored) { }
        p.edit().putString("plans", a.toString()).apply();
    }

    /** How many Pokémon a team must share with an archetype to count as it (3 to 6; fewer when the archetype is smaller). */
    static int need(SharedPreferences p, Arch a) {
        return Math.min(a.team.size(), Math.max(3, Math.min(6, p.getInt("archMatch", 5))));
    }

    static int overlap(List<String> team, Arch a) {
        int n = 0;
        for (String s : a.team) if (team.contains(s)) n++;
        return n;
    }

    /** The battles against teams that count as this archetype, newest first. */
    static List<History.E> archGames(SharedPreferences p, List<History.E> all, Arch a) {
        int need = need(p, a);
        List<History.E> out = new ArrayList<>();
        if (a.team.isEmpty()) return out;
        for (History.E e : all) if (overlap(csv(e.theirs), a) >= need) out.add(e);
        return out;
    }

    private static boolean sameSet(List<String> x, List<String> y) {
        return x.size() == y.size() && y.containsAll(x);
    }

    /** Of those battles, the ones where you led and backed as the plan says. */
    static List<History.E> planGames(List<History.E> games, Plan pl) {
        List<String> lead = pl.leads(), back = pl.backs();
        List<History.E> out = new ArrayList<>();
        if (lead.isEmpty() && back.isEmpty()) return out;
        for (History.E e : games) {
            if (!lead.isEmpty() && !sameSet(lead, myLeads(e))) continue;
            if (!back.isEmpty() && !sameSet(back, back(e))) continue;
            out.add(e);
        }
        return out;
    }

    /** The archetype a team at preview matches best, or null. */
    static Arch match(SharedPreferences p, List<String> preview) {
        Arch best = null;
        int bestN = 0;
        for (Arch a : archs(p)) {
            int n = overlap(preview, a);
            if (!a.team.isEmpty() && n >= need(p, a) && n > bestN) { best = a; bestN = n; }
        }
        return best;
    }

    static WL record(List<History.E> games) {
        WL wl = new WL();
        for (History.E e : games) if (e.result == 'W' || e.result == 'L') wl.add(e.result == 'W');
        return wl;
    }
}
