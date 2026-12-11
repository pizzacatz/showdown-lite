package dev.showdown.lite;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Battle state + protocol -> human log. Singles only for v0. */
final class Battle {
    static final class Mon {
        String name, species;
        int hp = 100, maxhp = 100, level = 100;
        String status = "";
        boolean fainted;
        String tera;
        /** Item and ability as shown in this battle (names; item "" = none left); null = not seen yet. */
        String item, ability;
        /** It has been on the field this battle (History: the Pokémon each side brought). */
        boolean seen;
        int shown; // times it has come in, less the times that turned out to be another Pokémon's Illusion
        /** The moves it has used this battle, in the order first seen (what is known of its set without a team sheet). */
        final java.util.LinkedHashSet<String> used = new java.util.LinkedHashSet<>();
        final LinkedHashMap<String, Integer> boosts = new LinkedHashMap<>();
        /** The stat Protosynthesis / Quark Drive is raising ("atk", "def", "spa", "spd", "spe"), or null. */
        String paradox;
        /**
         * Speed investments this battle's turn order has ruled out (Calc.speIdx: alignment lean × points);
         * null = nothing learned yet. Only for opposing Pokémon.
         */
        boolean[] speOut;
        /** The same for HP, Attack, Defense, Sp. Atk and Sp. Def (index 0–4), from damage dealt and taken; a stat's entry is null until something is learned. */
        boolean[][] statOut;
        /** It has used (or tried to use) a move since it last came in: Fake Out and First Impression are spent. */
        boolean acted;
        /** The last move of its own since it came in (what a Choice item locks it into), or null. */
        String lastMove;
        /** Protect-like moves in a row, and the turn of the last one: the next one works 1 time in 3^stall when that was last turn. */
        int stall, stallTurn = -9;

        float frac() { return maxhp <= 0 ? 0 : Math.max(0, Math.min(1, hp / (float) maxhp)); }

        String[] types() {
            if (tera != null && !tera.equals("Stellar")) return new String[]{tera};
            Dex.Species s = Dex.species(species);
            return s == null ? null : s.types;
        }
    }

    /** One Pokémon of an open team sheet, as the server shows it: names are squashed ("FocusSash"), stats are left out. */
    static final class Shown {
        String species = "", item = "", ability = "", nature = "";
        final List<String> moves = new ArrayList<>();
    }

    static final class Side {
        String id, name = "";
        final Mon[] active = new Mon[3]; // slot a/b/c
        int teamSize = 6;
        final LinkedHashMap<String, Mon> team = new LinkedHashMap<>();
        final List<String> conditions = new ArrayList<>();
        final List<String> preview = new ArrayList<>(); // species shown at team preview
        final List<String> leads = new ArrayList<>();   // species on the field when turn 1 began
        final List<String> picked = new ArrayList<>();  // your own side: the Pokémon the game says you are playing with
        final List<String> onField = new ArrayList<>(); // your own side: the ones the game says are on the field now
        final List<Shown> sheet = new ArrayList<>();    // this side's open team sheet, when the format shows them

        Mon mon(String name) {
            Mon m = team.get(name);
            if (m == null) { m = new Mon(); m.name = name; m.species = name; team.put(name, m); }
            return m;
        }

        int fainted() { int n = 0; for (Mon m : team.values()) if (m.fainted) n++; return n; }

        /** This Pokémon's line on the side's open team sheet (a Mega is found under its plain form), or null. */
        Shown shownFor(String species) {
            if (species == null) return null;
            for (Shown x : sheet) if (x.species.equals(species)) return x;
            for (Shown x : sheet) if (species.startsWith(x.species + "-")) return x;
            return null;
        }
    }

    /** NICKNAMES / FOE NAMES options: show species instead of nicknames (set from MainActivity). */
    static volatile boolean hideOwnNicks, hideFoeNicks;

    /** The name to show for a Pokémon: its nickname, or its species when that side's nicknames are hidden. */
    static String shown(String nickname, String species, boolean mine) {
        boolean hide = mine ? hideOwnNicks : hideFoeNicks;
        return hide && species != null && !species.isEmpty() ? species : nickname;
    }

    static String shown(Mon m, boolean mine) { return m == null ? "" : shown(m.name, m.species, mine); }

    interface Log { void line(String text, int kind); }
    static final int K_NORMAL = 0, K_TURN = 1, K_CHAT = 2, K_MINOR = 3, K_BIG = 4, K_ERR = 5;

    final String room;
    int activeCount = 1; // 2 for doubles
    String title = "", format = "";
    final Side p1 = new Side(), p2 = new Side();
    String me; // "p1"/"p2" once we get a request or see our name in |player|
    String myName;
    int turn;
    boolean started, ended;
    boolean rated; // a ladder battle (|rated|): it changes your Elo
    String winner;
    /** Each player's ladder rating before and after this battle (by user id), once the server has sent it. */
    final java.util.Map<String, int[]> ratingChange = new java.util.HashMap<>();
    private static final java.util.regex.Pattern RATING = java.util.regex.Pattern.compile("(?m)^(.+?)'s rating: (\\d+)\\D+?(\\d+)");
    String weather;
    final List<String> field = new ArrayList<>();
    /** The turn each weather ("w"), field effect ("f:Trick Room") and side condition ("s:p1:Tailwind") began. */
    final java.util.Map<String, Integer> since = new java.util.HashMap<>();
    /** How long each of those lasts when it is not the usual length (8 turns with the item that extends it). */
    final java.util.Map<String, Integer> lens = new java.util.HashMap<>();
    /** How much of the field the log's turn band says: 0 names and turns left, 1 names only (Train), 2 nothing (Event). */
    static volatile int fieldNums;
    private Mon lastMover, lastStall;
    /** Things worth a line in the training notes as they happen (Protect after Protect, a spent Fake Out); the screen takes them after each feed. */
    final List<String> events = new ArrayList<>();
    private static final java.util.Set<String> STALL = new java.util.HashSet<>(java.util.Arrays.asList("protect", "detect", "spikyshield",
            "kingsshield", "banefulbunker", "silktrap", "burningbulwark", "obstruct", "endure", "wideguard", "quickguard"));

    /** The item a Pokémon is known to hold (seen in battle, or on its open team sheet), as an id; "" when not known or gone. */
    String itemId(Mon m) {
        if (m == null) return "";
        if (m.item != null) return Login.toId(m.item);
        Side s = p1.team.containsValue(m) ? p1 : p2;
        Shown sh = s.shownFor(m.species);
        return sh == null ? "" : Login.toId(sh.item);
    }

    /** The move a Choice item holds this Pokémon to, or null. */
    String lockedInto(Mon m) { return m != null && m.lastMove != null && itemId(m).startsWith("choice") ? m.lastMove : null; }

    /** Fake Out and First Impression only work before the Pokémon has acted since coming in. */
    static boolean firstTurnOnly(String moveId) { return moveId.equals("fakeout") || moveId.equals("firstimpression"); }
    static boolean stallMove(String moveId) { return STALL.contains(moveId) && !moveId.equals("wideguard") && !moveId.equals("quickguard"); }

    /** "1 in 3" when this Pokémon used a Protect-like move last turn (1 in 9 after two…), or null when Protect works for sure. */
    String protectOdds(Mon m) {
        if (m == null || m.stall <= 0 || m.stallTurn != turn - 1) return null;
        return "1 in " + (int) Math.pow(3, Math.min(6, m.stall));
    }

    /** A weather, terrain or screen began: note who set it, for the item that makes it last 8 turns. */
    private void noteLength(String key, String line, String want) {
        Mon by = lastMover;
        int of = line.indexOf("[of] ");
        if (of >= 0) { String id = line.substring(of + 5); int bar = id.indexOf('|'); if (bar >= 0) id = id.substring(0, bar); try { by = mon(id); } catch (RuntimeException e) { by = null; } }
        if (by != null && itemId(by).equals(want)) lens.put(key, 8); else lens.remove(key);
    }

    /** How many turns it has left counting this one (" 3"), from its usual length; "" when unknown or overdue. */
    private String left(String key, int length) {
        Integer t = since.get(key);
        if (t == null || fieldNums != 0) return "";
        Integer other = lens.get(key);
        if (other != null) length = other;
        int l = length - (Math.max(1, turn) - t);
        return l > 0 ? " " + l : "";
    }

    /** What is up on the field at the start of this turn, for the log's turn band: "Rain 3 · Tailwind 2 (yours)". */
    String fieldSummary() {
        List<String> out = new ArrayList<>();
        if (fieldNums == 2) return "";
        if (weather != null) {
            String w = weather.equals("RainDance") || weather.equals("PrimordialSea") ? "Rain" : weather.equals("SunnyDay") || weather.equals("DesolateLand") ? "Sun"
                    : weather.equals("Sandstorm") ? "Sand" : weather.equals("Snowscape") || weather.equals("Hail") ? "Snow" : weather;
            out.add(w + left("w", 5));
        }
        for (String f : field) out.add(f + left("f:" + f, 5));
        for (Side sd : new Side[]{p1, p2}) for (String c : sd.conditions) {
            int len = c.equals("Tailwind") ? 4 : c.equals("Reflect") || c.equals("Light Screen") || c.equals("Aurora Veil") ? 5 : 0;
            if (len == 0) continue;
            out.add(c + left("s:" + (sd == p2 ? "p2" : "p1") + ":" + c, len) + (sd == mine() ? " (yours)" : " (foe)"));
        }
        return String.join(" · ", out);
    }
    JSONObject request;
    int rqid = -1;
    boolean waiting; // choice sent, awaiting next request
    /** The battle timer: seconds you had left this turn at timerAt (ms), or -1 when there's no timer for you. */
    int timerSec = -1;
    long timerAt;
    int timerTurn = -1; // what this turn started with (the 30 s warning only when it started with more)

    /** The turn summary (Options → Turn summary): what changed in the last turn, per side; null before turn 1. */
    String[] lastTurn; // {your side, the foe's side}; "" when nothing changed there
    int lastTurnNo;    // the turn it covers (0 = the lead switch-ins before turn 1)
    private static final class Snap { int pct; boolean fainted; String status; LinkedHashMap<String, Integer> boosts; }
    private final java.util.HashMap<Mon, Snap> snap = new java.util.HashMap<>();
    private final java.util.HashMap<Mon, List<String>> turnNotes = new java.util.HashMap<>();

    private void note(Mon m, String s) {
        List<String> l = turnNotes.get(m);
        if (l == null) turnNotes.put(m, l = new ArrayList<>());
        l.add(s);
    }

    /** At each turn's start (and the battle's end): compares every Pokémon with the last turn's start. */
    private void closeTurn() {
        if (!started) return;
        lastTurn = new String[]{summary(mine(), true), summary(foe(), false)};
        lastTurnNo = turn;
        snap.clear();
        for (Side s : new Side[]{p1, p2}) for (Mon m : s.team.values()) {
            Snap n = new Snap();
            n.pct = pct(m); n.fainted = m.fainted; n.status = m.status; n.boosts = new LinkedHashMap<>(m.boosts);
            snap.put(m, n);
        }
        turnNotes.clear();
    }

    /** The turn in progress so far (for a mid-turn forced switch): {your side, the foe's side}. */
    String[] turnSoFar() { return new String[]{summary(mine(), true), summary(foe(), false)}; }

    private String summary(Side side, boolean mine) {
        List<String> out = new ArrayList<>();
        List<Mon> active = java.util.Arrays.asList(side.active);
        for (Mon m : side.team.values()) {
            Snap b = snap.get(m);
            List<String> parts = new ArrayList<>();
            List<String> notes = turnNotes.get(m);
            if (notes != null) parts.addAll(notes);
            if (m.fainted) { if (b == null || !b.fainted) parts.add("fainted"); }
            else {
                int before = b == null ? 100 : b.pct, d = pct(m) - before;
                if (d != 0) parts.add((d > 0 ? "+" : "\u2212") + Math.abs(d) + "% \u2192 " + pct(m) + "%");
                String st = b == null ? "" : b.status;
                if (!m.status.equals(st)) parts.add(m.status.isEmpty() ? "cured" : statusName(m.status));
                if (active.contains(m) && b != null && !b.boosts.isEmpty() && m.boosts.isEmpty()) parts.add("stat changes cleared");
                else if (active.contains(m)) {
                    java.util.LinkedHashSet<String> keys = new java.util.LinkedHashSet<>(m.boosts.keySet());
                    if (b != null) keys.addAll(b.boosts.keySet());
                    for (String k : keys) {
                        Integer now = m.boosts.get(k), was = b == null ? null : b.boosts.get(k);
                        int bd = (now == null ? 0 : now) - (was == null ? 0 : was);
                        if (bd != 0) parts.add(statName(k) + (bd > 0 ? " +" : " \u2212") + Math.abs(bd));
                    }
                }
            }
            if (!parts.isEmpty()) out.add(shown(m, mine) + " " + String.join(", ", parts));
        }
        return String.join(" · ", out);
    }

    /**
     * A best-of-N set (Bo3 formats): this battle is game {@link #game} of it, in the parent room bestOfRoom
     * ("game-bestof3-…"). winsBefore = each side's game wins before this game {p1, p2}. Empty when not a set.
     */
    String bestOfRoom;
    int bestOf, game;
    final int[] winsBefore = new int[2];

    boolean isBestOf() { return bestOf > 1; }

    // What turn order has shown about opposing Speed, kept while the app runs: per set (so games 2 and 3 of a
    // best-of-three start with it) or per battle room (so a reconnect does too), then per species.
    private static final java.util.HashMap<String, boolean[]> SPE_MEMO = new java.util.HashMap<>();
    private String speKey(Mon m) {
        String sp = m.species == null ? "" : m.species.toLowerCase(java.util.Locale.ROOT);
        int mg = sp.indexOf("-mega");
        return (bestOfRoom != null ? bestOfRoom : room) + "|" + Login.toId(mg > 0 ? sp.substring(0, mg) : sp);
    }
    /** Gives an opposing Pokémon what earlier games of this set (or this battle before a reconnect) learned about its Speed. */
    void recallSpeed(Mon m) {
        if (m == null) return;
        if (m.speOut != null) { recallStats(m); return; }
        boolean[] k;
        synchronized (SPE_MEMO) { k = SPE_MEMO.get(speKey(m)); }
        if (k != null) m.speOut = k.clone();
        recallStats(m);
    }
    private static final java.util.HashMap<String, boolean[][]> STAT_MEMO = new java.util.HashMap<>();
    private void recallStats(Mon m) {
        if (m.statOut != null) return;
        boolean[][] k;
        synchronized (STAT_MEMO) { k = STAT_MEMO.get(speKey(m)); }
        if (k == null) return;
        m.statOut = new boolean[5][];
        for (int i = 0; i < 5; i++) if (k[i] != null) m.statOut[i] = k[i].clone();
    }
    void rememberStats(Mon m) {
        if (m == null || m.statOut == null) return;
        boolean[][] c = new boolean[5][];
        for (int i = 0; i < 5; i++) if (m.statOut[i] != null) c[i] = m.statOut[i].clone();
        synchronized (STAT_MEMO) {
            if (STAT_MEMO.size() > 300) STAT_MEMO.clear();
            STAT_MEMO.put(speKey(m), c);
        }
    }
    void rememberSpeed(Mon m) {
        if (m == null || m.speOut == null) return;
        synchronized (SPE_MEMO) {
            if (SPE_MEMO.size() > 300) SPE_MEMO.clear();
            SPE_MEMO.put(speKey(m), m.speOut.clone());
        }
    }

    /** Wins after this game (once it's over), {p1, p2}. */
    int[] wins() {
        int[] w = winsBefore.clone();
        if (ended && winner != null) {
            if (Login.toId(winner).equals(Login.toId(p1.name))) w[0]++;
            else if (Login.toId(winner).equals(Login.toId(p2.name))) w[1]++;
        }
        return w;
    }

    /** True once the set is decided (a side has the wins it needs, or every game is played). */
    boolean seriesOver() {
        if (!isBestOf()) return ended;
        if (!ended) return false;
        int[] w = wins();
        return Math.max(w[0], w[1]) >= bestOf / 2 + 1 || game >= bestOf;
    }

    private static final java.util.regex.Pattern BO_HEAD = java.util.regex.Pattern.compile(
            "Game (\\d+)</strong> of <a href=\"/(game-bestof(\\d+)-[^\"]+)\"");

    /** Showdown's set header (|uhtml|bestof|…) and the wins table it posts at the start of each game. */
    private boolean bestOfLine(String cmd, String[] a) {
        String html = a.length > 2 ? join(a, 2) : "";
        if ((cmd.equals("uhtml") || cmd.equals("uhtmlchange")) && a.length > 2 && a[1].equals("bestof")) {
            java.util.regex.Matcher m = BO_HEAD.matcher(html);
            if (m.find()) { game = Integer.parseInt(m.group(1)); bestOfRoom = m.group(2); bestOf = Integer.parseInt(m.group(3)); }
            return true;
        }
        if ((cmd.equals("uhtml") || cmd.equals("uhtmlchange")) && a.length > 1 && a[1].equals("next")) return true;
        html = join(a, 1);
        if (cmd.equals("html") && html.startsWith("<table width=\"100%\">") && html.contains("fa-circle")) {
            // <tr><td>P1</td><td>P2</tr><tr><td>wins</td><td>wins</tr> (Showdown leaves some </td> out): the second row's cells
            String[] rows = html.split("<tr>");
            if (rows.length >= 3) {
                String[] cells = rows[2].split("<td");
                for (int i = 0; i < 2 && i + 1 < cells.length; i++) {
                    String c = cells[i + 1];
                    int n = 0;
                    for (int k = c.indexOf("fa-circle\""); k >= 0; k = c.indexOf("fa-circle\"", k + 1)) n++;
                    winsBefore[i] = n;
                }
            }
            return true;
        }
        return false;
    }

    Battle(String room) {
        this.room = room;
        p1.id = "p1";
        p2.id = "p2";
    }

    /** "battle-gen9vgc2025regi-123" -> "gen9vgc2025regi" */
    private static final java.util.regex.Pattern TIME_LEFT = java.util.regex.Pattern.compile("^Time left: (\\d+) sec this turn"),
            HAS_LEFT = java.util.regex.Pattern.compile("^(.+) has (\\d+) seconds left");

    /** "Time left: 150 sec this turn | …" (sent to you each turn) and "Name has 30 seconds left." keep the countdown exact. */
    private void timerLine(String t) {
        java.util.regex.Matcher m = TIME_LEFT.matcher(t);
        if (m.find()) { timerSec = timerTurn = Integer.parseInt(m.group(1)); timerAt = System.currentTimeMillis(); return; }
        m = HAS_LEFT.matcher(t);
        if (m.find() && myName != null && Login.toId(m.group(1)).equals(Login.toId(myName))) {
            timerSec = Integer.parseInt(m.group(2));
            timerAt = System.currentTimeMillis();
            if (timerTurn < 0) timerTurn = Integer.MAX_VALUE; // rejoined mid-turn: the turn's start wasn't seen
        }
    }

    /** Seconds left to choose this turn now, or -1 (no timer). */
    int timeLeft() {
        if (timerSec < 0 || ended) return -1;
        return (int) Math.max(0, timerSec - (System.currentTimeMillis() - timerAt) / 1000);
    }

    String formatId() {
        String[] p = room.split("-");
        return p.length >= 3 ? p[1] : "";
    }

    Side side(String id) { return id.startsWith("p2") ? p2 : p1; }
    Side mine() { return "p2".equals(me) ? p2 : p1; }
    Side foe() { return "p2".equals(me) ? p1 : p2; }

    // ---------- request ----------
    void setRequest(String json) {
        if (json.isEmpty()) return;
        try {
            JSONObject r = new JSONObject(json);
            request = r;
            rqid = r.optInt("rqid", -1);
            waiting = false;
            JSONObject side = r.optJSONObject("side");
            if (side != null) {
                me = side.optString("id", me);
                Side s = mine();
                if (s.name.isEmpty()) s.name = side.optString("name");
                JSONArray ps = side.optJSONArray("pokemon");
                if (ps != null) {
                    s.teamSize = ps.length();
                    // After team preview the list holds only the Pokémon you picked, whether or not they come in.
                    if (!r.optBoolean("teamPreview")) {
                        s.picked.clear();
                        s.onField.clear();
                        for (int i = 0; i < ps.length(); i++) {
                            String sp = ps.getJSONObject(i).optString("details").split(",")[0].replaceFirst("-Mega(-[XYZ])?$", "");
                            if (!sp.isEmpty() && !s.picked.contains(sp)) s.picked.add(sp);
                            if (!sp.isEmpty() && ps.getJSONObject(i).optBoolean("active")) s.onField.add(sp);
                        }
                    }
                    int slot = 0;
                    for (int i = 0; i < ps.length(); i++) {
                        JSONObject p = ps.getJSONObject(i);
                        Mon m = s.mon(identName(p.optString("ident")));
                        applyDetails(m, p.optString("details"));
                        applyCondition(m, p.optString("condition"));
                        if (p.optBoolean("active") && slot < 3) s.active[slot++] = m;
                        String it = p.optString("item", null);
                        if (it != null) m.item = it.isEmpty() ? "" : Dex.itemName(it);
                        String ab = p.optString("ability", p.optString("baseAbility", ""));
                        if (!ab.isEmpty()) m.ability = Dex.abilityName(ab);
                        String tt = p.optString("terastallized", "");
                        if (!tt.isEmpty()) m.tera = tt;
                    }
                }
            }
        } catch (Exception ignored) { }
    }

    // ---------- protocol ----------
    void feed(String[] lines, int start, Log log) { feed(lines, start, log, null); }

    /**
     * @param text if non-null, receives each effective protocol line for Showdown's text parser, with
     *             |-damage| lines given the percentage battle.js would compute (the parser needs it).
     */
    void feed(String[] lines, int start, Log log, List<String> text) {
        for (int i = start; i < lines.length; i++) {
            String l = lines[i];
            if (l.startsWith("|split|")) {
                // Next line is the exact (owner) version, the one after is public. Use exact for our side.
                boolean ours = me != null && l.substring(7).equals(me);
                if (i + 2 < lines.length) {
                    l = ours ? lines[i + 1] : lines[i + 2];
                    i += 2;
                } else continue;
            }
            textLine = l;
            if (tap != null) tap.before(l, lines, i);
            handle(l, log);
            boolean added = text != null && textLine != null && !l.startsWith("|request|");
            if (added) text.add(textLine);
            if (tap != null) tap.after(l, added ? text.size() - 1 : -1);
        }
    }

    private String textLine;

    /** Hears every line just before and just after it changes the battle (RichLog: the full log's extra notes). */
    interface Tap {
        void before(String line, String[] lines, int i);
        /** textIndex: where the line went in the feed's text list, or -1 when it was kept out of it. */
        void after(String line, int textIndex);
    }
    Tap tap;

    /** Showdown's Pokemon.getFormattedRange for an exact HP change. */
    static String lostPercent(int lost, int max) {
        if (max <= 0) return "0%";
        double pct = Math.abs(lost * 100.0 / max);
        if (Math.floor(pct) == pct) return ((long) pct) + "%";
        return String.format(java.util.Locale.US, max == 100 ? "%.0f%%" : "%.1f%%", pct);
    }

    private void handle(String line, Log log) {
        if (!line.startsWith("|")) { if (!line.isEmpty()) log.line(line, K_MINOR); return; }
        String[] a = line.substring(1).split("\\|", -1);
        String cmd = a[0];
        try {
            if (bestOfLine(cmd, a)) { textLine = null; return; }
            // The set's "Are you ready for game 2?" box and its notifications (MainActivity shows its own button)
            if ((cmd.equals("c") && a.length > 2 && a[1].trim().equals("~") && a[2].startsWith("/uhtml controls,"))
                    || cmd.equals("tempnotify") || cmd.equals("tempnotifyoff")) { textLine = null; return; }
            reveal(cmd, a);
            switch (cmd) {
                case "request": setRequest(line.substring(9)); break;
                case "player":
                    if (a.length > 2 && !a[2].isEmpty()) {
                        side(a[1]).name = a[2];
                        if (me == null && myName != null && Login.toId(a[2]).equals(Login.toId(myName))) me = a[1];
                    }
                    break;
                case "teamsize": side(a[1]).teamSize = Integer.parseInt(a[2]); break;
                case "gametype":
                    activeCount = a[1].equals("doubles") ? 2 : a[1].equals("triples") ? 3 : 1;
                    break;
                case "title": title = a[1]; break;
                case "tier": format = a[1]; break;
                case "start": started = true; log.line("Battle started: " + p1.name + " vs. " + p2.name, K_BIG); break;
                case "turn":
                    closeTurn();
                    turn = Integer.parseInt(a[1]);
                    if (turn == 1) for (Side sd : new Side[]{p1, p2}) {
                        sd.leads.clear();
                        int out = 0;
                        for (Mon m : sd.active) if (m != null) out++;
                        // Your own leads as the game lists them: the log shows a Zoroark as the Pokémon it copies.
                        if (me != null && sd == mine() && !sd.onField.isEmpty() && sd.onField.size() == out) sd.leads.addAll(sd.onField);
                        else for (Mon m : sd.active) if (m != null) sd.leads.add(m.species);
                    }
                    log.line("Turn " + turn, K_TURN);
                    break;
                case "showteam": { // |showteam|p2|<packed team>: name|species|item|ability|moves|nature|…, Pokémon split by ]
                    Side sd = side(a[1]);
                    sd.sheet.clear();
                    int at = line.indexOf('|', 10);
                    if (at > 0) for (String mon : line.substring(at + 1).split("\\]")) {
                        String[] f = mon.split("\\|", -1);
                        if (f.length < 5 || f[0].isEmpty()) continue;
                        Shown x = new Shown();
                        x.species = f[1].isEmpty() ? f[0] : f[1];
                        x.item = f[2];
                        x.ability = f[3];
                        for (String mv : f[4].split(",")) if (!mv.isEmpty()) x.moves.add(mv);
                        if (f.length > 5) x.nature = f[5];
                        sd.sheet.add(x);
                    }
                    break;
                }
                case "poke": // team preview
                    side(a[1]).preview.add(a[2].split(",")[0]);
                    break;
                case "clearpoke":
                    p1.preview.clear();
                    p2.preview.clear();
                    break;
                case "switch": case "drag": case "replace": {
                    Side s = side(a[1]);
                    int slot = slot(a[1]);
                    Mon prev = s.active[slot];
                    if (prev != null) { prev.boosts.clear(); prev.paradox = null; }
                    Mon m = s.mon(identName(a[1]));
                    applyDetails(m, a[2]);
                    if (a.length > 3) applyCondition(m, a[3]);
                    s.active[slot] = m;
                    m.acted = false; m.lastMove = null; m.stall = 0;
                    m.seen = true;
                    m.shown++;
                    if (cmd.equals("replace") && prev != null && prev != m) {
                        // An Illusion ended: what looked like prev was m all along. If prev never really came in,
                        // it wasn't brought as far as anyone saw, and a lead recorded under its name was m.
                        if (--prev.shown <= 0) {
                            prev.shown = 0;
                            prev.seen = false;
                            int li = s.leads.indexOf(prev.species);
                            if (li >= 0 && !s.leads.contains(m.species)) s.leads.set(li, m.species);
                        }
                    }
                    if (!cmd.equals("replace")) {
                        if (s == foe()) log.line(s.name + " sent out " + m.name + "!", K_NORMAL);
                        else log.line("Go! " + m.name + "!", K_NORMAL);
                    }
                    break;
                }
                case "swap": { // Ally Switch etc: |swap|p1a: X|1
                    Side s = side(a[1]);
                    int from = slot(a[1]), to = Integer.parseInt(a[2].trim());
                    if (to >= 0 && to < 3 && from != to) { Mon t = s.active[to]; s.active[to] = s.active[from]; s.active[from] = t; }
                    break;
                }
                case "detailschange": {
                    Mon m = mon(a[1]);
                    String was = m.species;
                    applyDetails(m, a[2]);
                    if (!m.species.equals(was)) m.ability = null; // a Mega's ability is its own
                    break;
                }
                case "-formechange": mon(a[1]).species = a[2]; break;
                case "move": {
                    String who = name(a[1]);
                    log.line(who + " used " + a[2] + "!", K_NORMAL);
                    // Its own move, not one called by something else (Dancer, Magic Bounce, Sleep Talk's pick…)
                    if (!line.contains("|[from]") || line.contains("[from]lockedmove")) {
                        Mon mm = mon(a[1]);
                        mm.used.add(a[2]);
                        if (!mm.acted && !firstTurnOnly(Login.toId(a[2]))) {
                            Side ms = p1.team.containsValue(mm) ? p1 : p2;
                            Shown msh = ms.shownFor(mm.species);
                            if (msh != null) for (String kn : msh.moves) if (firstTurnOnly(Login.toId(kn))) events.add(mm.species + " can no longer use " + eff(kn.replaceAll("(?<=[a-z])(?=[A-Z])", " ")));
                        }
                        mm.acted = true;
                        mm.lastMove = a[2];
                        lastMover = mm;
                        if (STALL.contains(Login.toId(a[2]))) {
                            mm.stall = mm.stallTurn == turn - 1 ? mm.stall + 1 : 1;
                            mm.stallTurn = turn;
                            lastStall = mm;
                            if (mm.stall > 1 && stallMove(Login.toId(a[2]))) events.add(mm.species + " used " + a[2] + " again: it works 1 time in " + (int) Math.pow(3, Math.min(6, mm.stall - 1)));
                        }
                        else { mm.stall = 0; lastStall = null; }
                    }
                    break;
                }
                case "-damage": case "-heal": case "-sethp": {
                    Mon m = mon(a[1]);
                    int before = pct(m), hpBefore = m.hp;
                    applyCondition(m, a[2]);
                    if (cmd.equals("-damage") && !line.contains("|[from]")) {
                        String p = lostPercent(hpBefore - m.hp, m.maxhp);
                        int k = line.indexOf("|[");
                        textLine = k < 0 ? line + "|" + p : line.substring(0, k) + "|" + p + line.substring(k);
                    }
                    int after = pct(m);
                    String from = from(a);
                    String delta = cmd.equals("-heal") ? "+" + (after - before) : String.valueOf(after - before);
                    log.line("  " + name(a[1]) + " " + delta + "% → " + after + "%" + (from.isEmpty() ? "" : " (" + from + ")"), K_MINOR);
                    break;
                }
                case "faint": {
                    Mon m = mon(a[1]);
                    m.hp = 0; m.fainted = true; m.status = "";
                    log.line(name(a[1]) + " fainted!", K_BIG);
                    break;
                }
                case "-status": {
                    Mon m = mon(a[1]);
                    m.status = a[2];
                    log.line("  " + name(a[1]) + " " + statusText(a[2]) + (from(a).isEmpty() ? "" : " (" + from(a) + ")"), K_MINOR);
                    break;
                }
                case "-curestatus": mon(a[1]).status = ""; log.line("  " + name(a[1]) + " was cured of " + statusName(a[2]) + ".", K_MINOR); break;
                case "-cureteam": for (Mon m : side(a[1]).team.values()) m.status = ""; break;
                case "-boost": case "-unboost": {
                    Mon m = mon(a[1]);
                    int n = Integer.parseInt(a[3]) * (cmd.equals("-boost") ? 1 : -1);
                    Integer cur = m.boosts.get(a[2]);
                    int v = Math.max(-6, Math.min(6, (cur == null ? 0 : cur) + n));
                    if (v == 0) m.boosts.remove(a[2]); else m.boosts.put(a[2], v);
                    if (n == 0) log.line("  " + name(a[1]) + "'s " + statName(a[2]) + " won't go any " + (cmd.equals("-boost") ? "higher" : "lower") + "!", K_MINOR);
                    else log.line("  " + name(a[1]) + " " + statName(a[2]) + (n > 0 ? " +" : " ") + n, K_MINOR);
                    break;
                }
                case "-setboost": {
                    Mon m = mon(a[1]);
                    int v = Integer.parseInt(a[3]);
                    if (v == 0) m.boosts.remove(a[2]); else m.boosts.put(a[2], v);
                    break;
                }
                case "-clearboost": case "-clearallboost":
                    if (cmd.equals("-clearallboost")) {
                        for (Mon m : p1.active) if (m != null) m.boosts.clear();
                        for (Mon m : p2.active) if (m != null) m.boosts.clear();
                    }
                    else mon(a[1]).boosts.clear();
                    break;
                case "-clearnegativeboost": {
                    Mon m = mon(a[1]);
                    m.boosts.values().removeIf(v -> v < 0);
                    break;
                }
                case "-weather":
                    if (!line.contains("[upkeep]")) {
                        since.put("w", Math.max(1, turn));
                        String w0 = a[1];
                        noteLength("w", line, w0.equals("RainDance") ? "damprock" : w0.equals("SunnyDay") ? "heatrock" : w0.equals("Sandstorm") ? "smoothrock" : "icyrock");
                    }
                    weather = a[1].equals("none") ? null : a[1];
                    if (!line.contains("[upkeep]")) log.line(weather == null ? "The weather cleared." : "Weather: " + weather, K_MINOR);
                    break;
                case "-fieldstart": since.put("f:" + eff(a[1]), Math.max(1, turn)); field.add(eff(a[1]));
                    if (eff(a[1]).endsWith(" Terrain")) noteLength("f:" + eff(a[1]), line, "terrainextender"); log.line("  " + eff(a[1]) + " started.", K_MINOR); break;
                case "-fieldend": field.remove(eff(a[1])); log.line("  " + eff(a[1]) + " ended.", K_MINOR); break;
                case "-sidestart": {
                    Side s = side(a[1]);
                    s.conditions.add(eff(a[2]));
                    since.put("s:" + (s == p2 ? "p2" : "p1") + ":" + eff(a[2]), Math.max(1, turn));
                    if (!eff(a[2]).equals("Tailwind")) noteLength("s:" + (s == p2 ? "p2" : "p1") + ":" + eff(a[2]), line, "lightclay");
                    log.line("  " + eff(a[2]) + " on " + (s == foe() ? "the opposing" : "your") + " side.", K_MINOR);
                    break;
                }
                case "-sideend": side(a[1]).conditions.remove(eff(a[2])); break;
                case "-crit": log.line("  A critical hit!", K_MINOR); break;
                case "-supereffective": log.line("  It's super effective!", K_MINOR); break;
                case "-resisted": log.line("  It's not very effective…", K_MINOR); break;
                case "-immune": log.line("  It doesn't affect " + name(a[1]) + "…", K_MINOR); break;
                case "-miss": log.line("  " + name(a[1]) + "'s attack missed!", K_MINOR); break;
                case "-fail":
                    if (lastStall != null && a.length > 1 && a[1].contains(":")) try { if (mon(a[1]) == lastStall) lastStall.stall = 0; } catch (RuntimeException ignored) { }
                    log.line("  But it failed!", K_MINOR); break;
                case "cant": try { mon(a[1]).acted = true; } catch (RuntimeException ignored) { }
                    log.line(name(a[1]) + " can't move (" + cantReason(a[2]) + ").", K_NORMAL); break;
                case "-ability": log.line("  [" + name(a[1]) + "'s " + a[2] + "]", K_MINOR); break;
                case "-item": log.line("  " + name(a[1]) + " has " + a[2] + ".", K_MINOR); break;
                case "-enditem": note(mon(a[1]), line.contains("[eat]") ? "ate " + a[2] : "lost " + a[2]); log.line("  " + name(a[1]) + "'s " + a[2] + " was used up/lost.", K_MINOR); break;
                case "-terastallize": mon(a[1]).tera = a[2]; note(mon(a[1]), "Tera " + a[2]); log.line(name(a[1]) + " terastallized into " + a[2] + "!", K_BIG); break;
                case "-mega": note(mon(a[1]), "Mega Evolved"); log.line(name(a[1]) + " mega evolved!", K_BIG); break;
                case "-start": {
                    String e = eff(a[2]);
                    if (e.startsWith("protosynthesis") || e.startsWith("quarkdrive")) {
                        String stat = e.substring(e.startsWith("q") ? 10 : 14);
                        mon(a[1]).paradox = stat;
                        e = (e.startsWith("q") ? "Quark Drive" : "Protosynthesis") + " boosts " + statName(stat);
                    }
                    log.line("  " + name(a[1]) + ": " + e + (a.length > 3 && !a[3].startsWith("[") ? " " + eff(a[3]) : ""), K_MINOR);
                    break;
                }
                case "-end":
                    if (eff(a[2]).toLowerCase(java.util.Locale.ROOT).replace(" ", "").matches("(protosynthesis|quarkdrive).*")) mon(a[1]).paradox = null;
                    log.line("  " + name(a[1]) + ": " + eff(a[2]) + " ended", K_MINOR); break;
                case "-activate": if (a.length > 2) log.line("  " + (a[1].isEmpty() ? "" : name(a[1]) + ": ") + eff(a[2]), K_MINOR); break;
                case "-transform": log.line(name(a[1]) + " transformed into " + identName(a[2]) + "!", K_NORMAL); break;
                case "win": closeTurn(); ended = true; winner = a[1]; log.line(a[1] + " won the battle!", K_BIG); break;
                case "tie": closeTurn(); ended = true; log.line("The battle ended in a tie.", K_BIG); break;
                case "c": case "chat": if (a.length > 2) log.line(a[1].trim() + ": " + join(a, 2), K_CHAT); break;
                case "c:": if (a.length > 3) log.line(a[2].trim() + ": " + join(a, 3), K_CHAT); break;
                case "error": log.line(a[1], K_ERR); if (a[1].startsWith("[Invalid choice]") || a[1].startsWith("[Unavailable choice]")) waiting = false; break;
                case "message": case "-message": log.line(a[1], K_MINOR); break;
                case "rated": rated = true; break;
                case "inactive": if (!PsLog.COUNTDOWN.matcher(join(a, 1)).find() && !PsLog.TIMER_ON.matcher(join(a, 1)).find()) log.line(join(a, 1), K_MINOR); timerLine(join(a, 1)); break;
                case "inactiveoff": log.line(join(a, 1), K_MINOR); timerSec = -1; break;
                case "raw": case "html": {
                    String raw = stripHtml(join(a, 1));
                    // "Alice's rating: 1026 → 1075 (+49 for winning)": kept for the result banner.
                    java.util.regex.Matcher rm = RATING.matcher(raw);
                    if (rm.find()) ratingChange.put(Login.toId(rm.group(1)), new int[]{Integer.parseInt(rm.group(2)), Integer.parseInt(rm.group(3))});
                    log.line(raw, K_MINOR);
                    break;
                }
                case "-hint": log.line("(" + a[1] + ")", K_MINOR); break;
                case "gen": case "rule": case "upkeep": case "t:": case "j": case "J": case "l": case "L":
                case "n": case "N": case "init": case "seed": case "teampreview": case "":
                case "badge": case "uhtml": case "uhtmlchange": case "-center": case "-notarget": case "timestamp":
                    break;
                default: break; // ignore unknown/minor events in v0
            }
        } catch (RuntimeException ignored) { /* malformed line; skip */ }
    }

    /** Items and abilities a line shows: -item, -enditem, -ability, and any "[from] item: X" / "[from] ability: X". */
    private void reveal(String cmd, String[] a) {
        if (a.length < 2) return;
        boolean monArg = a[1].length() > 3 && a[1].charAt(0) == 'p' && a[1].contains(": ");
        switch (cmd) {
            case "-item": if (monArg && a.length > 2) mon(a[1]).item = a[2]; break;
            case "-enditem": if (monArg) mon(a[1]).item = ""; break;
            case "-ability": if (monArg && a.length > 2) mon(a[1]).ability = a[2]; break;
            case "-mega": if (monArg && a.length > 3 && !a[3].isEmpty()) mon(a[1]).item = a[3]; break;
        }
        String of = null, fromItem = null, fromAbility = null;
        for (int i = 2; i < a.length; i++) {
            if (a[i].startsWith("[of] ")) of = a[i].substring(5);
            else if (a[i].startsWith("[from] item: ")) fromItem = a[i].substring(13);
            else if (a[i].startsWith("[from] ability: ")) fromAbility = a[i].substring(16);
        }
        String owner = of != null ? of : monArg ? a[1] : null;
        if (owner == null || !owner.contains(": ")) return;
        if (fromItem != null && !cmd.equals("-enditem")) mon(owner).item = fromItem;
        if (fromAbility != null) mon(owner).ability = fromAbility;
    }

    // ---------- helpers ----------
    private Mon mon(String ident) { return side(ident).mon(identName(ident)); }

    private String name(String ident) {
        if (ident.isEmpty()) return "?";
        String n = identName(ident);
        return (me != null && !ident.startsWith(me)) ? "the opposing " + n : n;
    }

    /** "p2b: Name" -> 1 */
    static int slot(String ident) {
        if (ident.length() > 2) {
            char c = ident.charAt(2);
            if (c >= 'a' && c <= 'c') return c - 'a';
        }
        return 0;
    }

    static String identName(String ident) {
        int c = ident.indexOf(": ");
        return c >= 0 ? ident.substring(c + 2) : ident;
    }

    private static void applyDetails(Mon m, String details) {
        String[] d = details.split(", ");
        m.species = d[0];
        m.level = 100;
        for (int i = 1; i < d.length; i++) if (d[i].startsWith("L")) {
            try { m.level = Integer.parseInt(d[i].substring(1)); } catch (NumberFormatException ignored) { }
        }
        if (d[0].endsWith("-Tera") || d[0].contains("-Mega")) { /* forme handled by species id */ }
    }

    static void applyCondition(Mon m, String cond) {
        if (cond == null || cond.isEmpty()) return;
        String[] parts = cond.split(" ");
        if (parts[0].equals("0") || (parts.length > 1 && parts[1].equals("fnt"))) {
            m.hp = 0; m.fainted = true; m.status = ""; return;
        }
        String[] hp = parts[0].split("/");
        try {
            m.hp = Integer.parseInt(hp[0]);
            if (hp.length > 1) m.maxhp = Integer.parseInt(hp[1]);
        } catch (NumberFormatException ignored) { }
        m.fainted = m.hp <= 0;
        m.status = parts.length > 1 ? parts[1] : "";
    }

    private static int pct(Mon m) { return Math.round(m.frac() * 100); }

    private static String from(String[] a) {
        for (String s : a) if (s.startsWith("[from] ")) return statusName(eff(s.substring(7)));
        return "";
    }

    static String eff(String s) {
        for (String p : new String[]{"move: ", "ability: ", "item: "}) if (s.startsWith(p)) return s.substring(p.length());
        return s;
    }

    private static String join(String[] a, int from) {
        StringBuilder b = new StringBuilder();
        for (int i = from; i < a.length; i++) { if (i > from) b.append('|'); b.append(a[i]); }
        return b.toString();
    }

    static String stripHtml(String s) {
        return s.replaceAll("<br\\s*/?>", "\n").replaceAll("<[^>]+>", "").replace("&amp;", "&")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#039;", "'");
    }

    private static String cantReason(String r) {
        switch (r) {
            case "slp": return "asleep"; case "par": return "paralyzed"; case "frz": return "frozen";
            case "flinch": return "flinched"; case "recharge": return "must recharge";
            default: return eff(r);
        }
    }

    static String statName(String s) {
        switch (s) {
            case "atk": return "Atk"; case "def": return "Def"; case "spa": return "SpA"; case "spd": return "SpD";
            case "spe": return "Spe"; case "accuracy": return "Acc"; case "evasion": return "Eva"; default: return s;
        }
    }

    static String statusName(String s) {
        switch (s) {
            case "brn": return "burn"; case "par": return "paralysis"; case "slp": return "sleep"; case "frz": return "freeze";
            case "psn": return "poison"; case "tox": return "bad poison"; default: return s;
        }
    }

    private static String statusText(String s) {
        switch (s) {
            case "brn": return "was burned!"; case "par": return "is paralyzed!"; case "slp": return "fell asleep!";
            case "frz": return "was frozen!"; case "psn": return "was poisoned!"; case "tox": return "was badly poisoned!";
            default: return "got " + s;
        }
    }

    static int statusColor(String s) {
        switch (s) {
            case "brn": return 0xFFE0643A; case "par": return 0xFFD4B00F; case "slp": return 0xFF8C8C9C;
            case "frz": return 0xFF5FC4D9; case "psn": case "tox": return 0xFFA346B0; default: return 0xFF666666;
        }
    }
}
