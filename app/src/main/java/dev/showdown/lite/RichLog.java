package dev.showdown.lite;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the full battle log adds to Showdown's wording (docs/battle-log.md): for each protocol line, a Note
 * saying what to put beside its text (the target, HP left, odds, a multiplier…) and how to restyle it (cross
 * out, band, edge, indent). Showdown's sentences are never reworded here, with one exception the renderer
 * applies from Note.eff: "extremely effective" for 4× and "mostly ineffective" for ¼×.
 *
 * It listens to Battle.feed line by line, so it sees the battle exactly as it was before and after each line
 * (the estimates need the state before a hit). PsLog draws the notes.
 */
final class RichLog implements Battle.Tap {
    // ---- tag kinds ----
    static final int NEUTRAL = 0, GOOD = 1, BAD = 2, WARN = 3, UP_GOOD = 4, UP_BAD = 5, PLAIN = 6, BAR = 7, MOVE = 8, MOVE_X = 9;
    // ---- bands ----
    static final int B_GOOD = 1, B_BAD = 2, B_RAIN = 3, B_SUN = 4, B_SAND = 5, B_SNOW = 6, B_ROOM = 7, B_TERRAIN = 8, B_MEGA = 9, B_INFO = 10;
    // ---- lines of its own ----
    static final int X_DIVIDER = 1, X_ORDER = 2, X_TIMING = 3, X_TAGS = 4, X_RANGE = 5, X_BAND = 6;

    static final class Tag {
        final String text; final int kind;
        String anchor;   // the tag goes on the line of the message holding this text (null: its last line)
        String type;     // MOVE / MOVE_X: the move's type
        float frac;      // BAR
        boolean ifAbsent; // only when the sentence doesn't already name it
        Tag(String text, int kind) { this.text = text; this.kind = kind; }
    }

    static final class Extra {
        final int kind;
        String text = "";
        int side = -1, band;
        final List<Tag> tags = new ArrayList<>();
        final List<String[]> names = new ArrayList<>(); // X_ORDER: {name, "0" yours / "1" theirs}
        Extra(int kind) { this.kind = kind; }
    }

    static final class Note {
        int side = -1;       // the edge: 0 yours, 1 theirs
        int band, depth, hue = -1;
        boolean dim;
        float eff;           // 4 or 0.25: the wording changes
        final List<String[]> strike = new ArrayList<>(0);    // {text, side or "-1"}
        final List<String[]> sideWords = new ArrayList<>(0); // {text, side}
        final List<String> italic = new ArrayList<>(0), dotted = new ArrayList<>(0);
        String moveInfo; boolean moveStruck, moveNew;
        String target; int targetSide;
        final List<Tag> tags = new ArrayList<>(0);
        String right; float bar = -1;
        String icon; final List<String> iconAt = new ArrayList<>(0);
        final List<Extra> before = new ArrayList<>(0), after = new ArrayList<>(0);
        // a turn header
        String field; int[] score; boolean key;
        boolean empty() {
            return side < 0 && band == 0 && depth == 0 && hue < 0 && !dim && eff == 0 && strike.isEmpty() && sideWords.isEmpty() && italic.isEmpty()
                    && dotted.isEmpty() && moveInfo == null && target == null && tags.isEmpty() && right == null && bar < 0 && icon == null
                    && before.isEmpty() && after.isEmpty() && field == null && score == null;
        }
    }

    private static final Set<String> STALL = new HashSet<>(java.util.Arrays.asList(
            "protect", "detect", "spikyshield", "kingsshield", "banefulbunker", "burningbulwark", "silktrap", "obstruct", "endure"));
    private static final Set<String> WEATHER_ACC = new HashSet<>(java.util.Arrays.asList(
            "blizzard", "thunder", "hurricane", "bleakwindstorm", "wildboltstorm", "sandsearstorm"));
    private static final Pattern CHANCE = Pattern.compile("(\\d+)% chance to"), TOTAL = Pattern.compile("Time left: (\\d+) sec this turn");

    private Battle b;
    /** A replay: the whole log and where the feed is in it (look-ahead). Live battles look ahead in the chunk being fed. */
    List<String> all; int pos;
    /** A replay knows its key turn from the start; a live battle works it out when it ends (from history + the chunk). */
    int keyTurnNo;
    List<String> history;
    /** Your own choice this turn, per field slot: the move's name (set by the battle screen when it is sent). */
    final String[] chosen = new String[3];

    private String[] chunk; private int ci;
    private Note cur;
    private final List<Note> out = new ArrayList<>();
    private final List<Extra> carry = new ArrayList<>();

    // the turn
    private int phase = -1; // -1 before turn 1, 0 turn header shown, 1 actions, 2 end of turn, 3 after upkeep
    private boolean dividerPending, timingPending, orderDone, bo3Done;
    private final List<String[]> order = new ArrayList<>();
    private final Set<String> moved = new HashSet<>(), switched = new HashSet<>();
    private final Map<String, String> lastHit = new HashMap<>(); // target -> the move that last hit it this turn
    private long lastStamp = -1, took = -1; private int clock = -1;
    // the block (one action and what follows from it)
    private int blockSide = -1; private boolean minorSeen, abilityChain;
    // the move being resolved
    private String mvUser, mvId; private Dex.Move mvDex; private boolean mvSpread, mvStruck;
    private boolean mvDirty;                                  // something came between the move and its damage (a berry, Substitute, a forme change…)
    private final Set<String> helped = new HashSet<>();       // Pokémon under Helping Hand this turn
    private final Set<String> mvCrit = new HashSet<>();
    // across turns
    private final Map<String, int[]> stall = new HashMap<>(); // mon -> {times in a row, turn}
    private final Set<String> gone = new HashSet<>();         // mon + "|" + item that was used up
    private final Set<String> dead = new HashSet<>();         // fainted, from its faint line on
    // a hit in progress
    private float hpBefore; private Calc.Result expected; private Set<String> rangeBefore; private boolean wasNewAbility, wasNewItem;

    void begin(Battle battle) { b = battle; out.clear(); }

    // what a folded turn says: who fainted, then the biggest hits
    private final Map<Integer, List<String>> turnFaints = new HashMap<>();
    private final Map<Integer, Map<String, Integer>> turnHits = new HashMap<>();

    /** "Meowscarada fainted · Kingambit −78%": the two biggest things from that turn, for its folded header. */
    String summary(int turn) {
        List<String> parts = new ArrayList<>();
        List<String> f = turnFaints.get(turn);
        if (f != null) for (String n : f) parts.add(n + " fainted");
        Map<String, Integer> h = turnHits.get(turn);
        if (h != null) {
            List<Map.Entry<String, Integer>> es = new ArrayList<>(h.entrySet());
            es.sort((x, y) -> y.getValue() - x.getValue());
            for (Map.Entry<String, Integer> e : es) if (f == null || !f.contains(e.getKey())) parts.add(e.getKey() + " −" + e.getValue() + "%");
        }
        if (parts.isEmpty()) return "no damage";
        return String.join(" · ", parts.subList(0, Math.min(2, parts.size()))); // two fit on the header line
    }

    /** The notes for the text lines of this feed (index = position in the feed's text list). */
    Note[] notes(int n) {
        Note[] r = new Note[n];
        for (int i = 0; i < n && i < out.size(); i++) r[i] = out.get(i);
        return r;
    }

    // ------------------------------------------------------------------ small helpers

    private boolean champ() { return b.formatId().contains("champions"); }
    private boolean mine(String ident) { return ident.startsWith("p2".equals(b.me) ? "p2" : "p1"); }
    private static String key(String ident) {
        int c = ident.indexOf(':');
        return c < 2 ? ident : ident.substring(0, 2) + ident.substring(c);
    }
    private Battle.Mon mon(String ident) {
        if (ident == null || ident.length() < 3 || ident.indexOf(':') < 0) return null;
        return b.side(ident).team.get(Battle.identName(ident));
    }
    private static boolean isIdent(String s) { return s.length() > 4 && s.charAt(0) == 'p' && s.indexOf(": ") >= 2 && s.indexOf(": ") <= 3; }
    private static String kw(String[] a, String k) {
        for (int i = 2; i < a.length; i++) if (a[i].startsWith(k)) return a[i].substring(k.length()).trim();
        return null;
    }
    private static boolean has(String[] a, String k) { return kw(a, k) != null; }
    private void names(List<String[]> to, String ident, Battle.Mon m) {
        String sd = mine(ident) ? "0" : "1";
        String n = Battle.identName(ident);
        to.add(new String[]{n, sd});
        if (m != null && m.species != null && !m.species.equals(n)) {
            to.add(new String[]{m.species, sd});
            int d = m.species.indexOf('-');
            if (d > 0) to.add(new String[]{m.species.substring(0, d), sd});
        }
    }
    private String shown(String ident) {
        Battle.Mon m = mon(ident);
        return m == null ? Battle.identName(ident) : Battle.shown(m, mine(ident));
    }
    private JSONObject req(Battle.Mon m) {
        if (b.request == null || m == null) return null;
        JSONObject side = b.request.optJSONObject("side");
        JSONArray ps = side == null ? null : side.optJSONArray("pokemon");
        if (ps == null) return null;
        for (int i = 0; i < ps.length(); i++) {
            JSONObject p = ps.optJSONObject(i);
            if (p != null && Battle.identName(p.optString("ident")).equals(m.name)) return p;
        }
        return null;
    }
    private Calc.Poke poke(Battle.Mon m, boolean my) {
        try {
            if (my) { JSONObject r = req(m); return r == null ? null : Calc.mine(m, r); }
            String f = b.formatId();
            b.recallSpeed(m);
            return Calc.foe(m, f.contains("champions"), f.contains("random"), b.foe().shownFor(m.species));
        } catch (RuntimeException e) { return null; }
    }
    private String peek(int k) {
        if (all != null) return pos + k < all.size() ? all.get(pos + k) : null;
        return chunk != null && ci + k < chunk.length ? chunk[ci + k] : null;
    }
    /** What took or gave the HP, named the way the game names it, from a line's [from]. */
    private static String cause(String from) {
        if (from == null || from.isEmpty()) return null;
        String f = from.replaceFirst("^(item|ability|move): ?", "");
        switch (Login.toId(f)) {
            case "": return null;
            case "psn": case "tox": return "poison";
            case "brn": return "burn";
            case "recoil": return "recoil";
            case "drain": return "drain";
            case "confusion": return "confusion";
            default: return Dex.move(Login.toId(f), false) != null && f.equals(Login.toId(f)) ? Dex.moveName(Login.toId(f)) : f; // "highjumpkick"
        }
    }
    private Tag tag(String text, int kind) { Tag t = new Tag(text, kind); cur.tags.add(t); return t; }
    private static String clockText(long s) { return (s / 60) + ":" + (s % 60 < 10 ? "0" : "") + (s % 60); }
    private static String ordinal(int n) { return n == 2 ? "2nd" : n == 3 ? "3rd" : n + "th"; }
    private void startBlock(String ident) { blockSide = mine(ident) ? 0 : 1; minorSeen = false; abilityChain = false; }
    private void addOrder(String ident) {
        String n = shown(ident), sd = mine(ident) ? "0" : "1";
        for (String[] o : order) if (o[0].equals(n) && o[1].equals(sd)) return;
        order.add(new String[]{n, sd});
    }
    private Extra orderLine() {
        if (orderDone || order.size() < 2) return null;
        orderDone = true;
        Extra x = new Extra(X_ORDER);
        x.names.addAll(order);
        return x;
    }
    private static String itemName(String id) {
        switch (id) {
            case "choiceband": return "Choice Band"; case "choicescarf": return "Choice Scarf"; case "choicespecs": return "Choice Specs";
            default: return id;
        }
    }

    // ------------------------------------------------------------------ before a line is applied

    @Override public void before(String l, String[] lines, int i) {
        cur = new Note();
        chunk = lines; ci = i;
        expected = null; rangeBefore = null; wasNewAbility = false; wasNewItem = false;
        if (b == null) return;
        try { pre(l); } catch (RuntimeException ignored) { }
    }

    private void pre(String l) {
        String[] a = l.split("\\|", -1);
        if (a.length < 2) return;
        String cmd = a[1];
        if (cmd.isEmpty() && a.length == 2) { blank(); return; }
        boolean noSheet = b.foe().sheet.isEmpty();
        // an ability or item named as the cause of this line
        String from = kw(a, "[from]");
        if (from != null && a.length > 2) {
            String of = kw(a, "[of]");
            String owner = of != null && isIdent(of) ? of : isIdent(a[2]) ? a[2] : null;
            Battle.Mon om = owner == null ? null : mon(owner);
            if (from.startsWith("ability:") && om != null && !mine(owner) && noSheet && om.ability == null) wasNewAbility = true;
        }
        if (cmd.equals("-enditem") || cmd.equals("-activate") || cmd.equals("-start") || cmd.equals("-end") || cmd.equals("-formechange")
                || cmd.equals("-transform") || cmd.equals("-block") || cmd.equals("-fieldactivate") || cmd.equals("-item")) mvDirty = true;
        if (cmd.equals("-singleturn") && a.length > 3 && a[3].contains("Helping Hand") && isIdent(a[2])) helped.add(key(a[2]));
        switch (cmd) {
            case "move": preMove(a); break;
            case "cant": {
                if (a.length < 4 || !isIdent(a[2])) break;
                startBlock(a[2]);
                addOrder(a[2]);
                moved.add(key(a[2]));
                Battle.Mon m = mon(a[2]);
                cur.icon = m == null ? null : m.species;
                names2(cur.iconAt, a[2], m);
                if (a[3].equals("flinch")) {
                    Dex.Move d = Dex.move(lastHit.get(key(a[2])) == null ? "" : lastHit.get(key(a[2])), champ());
                    Matcher c = d == null ? null : CHANCE.matcher(d.desc);
                    if (c != null && d.desc.contains("flinch") && c.find() && Integer.parseInt(c.group(1)) < 100) tag(c.group(1) + "%", WARN);
                } else if (a[3].equals("par")) tag("25%", WARN);
                int slot = Battle.slot(a[2]);
                if (mine(a[2]) && slot >= 0 && slot < chosen.length && chosen[slot] != null) {
                    tag("had chosen", PLAIN);
                    Dex.Move d = Dex.move(Login.toId(chosen[slot]), champ());
                    Tag t = tag(chosen[slot], MOVE_X);
                    t.type = d == null ? "Normal" : d.type;
                }
                break;
            }
            case "switch": case "drag": if (a.length > 2 && isIdent(a[2])) { startBlock(a[2]); switched.add(key(a[2])); stall.remove(key(a[2])); } break;
            case "-damage": {
                if (a.length < 3 || !isIdent(a[2])) break;
                Battle.Mon m = mon(a[2]);
                if (m == null) break;
                hpBefore = m.frac();
                if (from == null && mvUser != null && mvDex != null && mvDex.multihit.isEmpty() && !mvDirty && a.length > 3)
                    try { narrowStats(a, m); } catch (RuntimeException ignored) { }
                if (from == null && mvUser != null && mvDex != null) {
                    if (!mvCrit.contains(a[2]) && mvDex.multihit.isEmpty()) expected = estimate(mvUser, a[2]);
                    if (!mine(a[2])) rangeBefore = inRange(m);
                }
                break;
            }
            case "-ability": {
                if (a.length < 4 || !isIdent(a[2])) break;
                Battle.Mon m = mon(a[2]);
                if (m != null && !mine(a[2]) && noSheet && m.ability == null) wasNewAbility = true;
                break;
            }
            case "-item": case "-enditem": case "-mega": {
                if (a.length < 4 || !isIdent(a[2])) break;
                Battle.Mon m = mon(a[2]);
                if (m != null && !mine(a[2]) && noSheet && m.item == null) wasNewItem = true;
                break;
            }
            case "turn": case "win": case "tie": { Extra x = orderLine(); if (x != null) cur.before.add(x); break; }
            default: break;
        }
    }

    private void names2(List<String> to, String ident, Battle.Mon m) {
        to.add(Battle.identName(ident));
        if (m != null && m.species != null && !to.contains(m.species)) to.add(m.species);
    }

    /** An empty line opens each part of a turn: the actions, then what happens at its end. */
    private void blank() {
        blockSide = -1;
        if (phase == 0) { phase = 1; timingPending = true; return; }
        if (phase != 1) return;
        for (int k = 1; k < 4; k++) { // a switch asked for in the middle of a turn (U-turn): the turn goes on
            String n = peek(k);
            if (n == null) break;
            if (n.startsWith("|t:|")) continue;
            if (n.startsWith("|switch|") || n.startsWith("|drag|")) return;
            break;
        }
        phase = 2;
        dividerPending = true;
        mvUser = null; mvDex = null;
    }

    /**
     * A move aimed at more than one Pokémon is a spread move, with its reduced damage, whatever happens to
     * each target: the server's [spread] list names only the ones it reached, so a Protect drops out of it.
     */
    private boolean spreadNow(String user, Dex.Move d) {
        if (d == null || user.length() < 2) return false;
        boolean foes = d.target.equals("allAdjacentFoes"), all = d.target.equals("allAdjacent");
        if (!foes && !all) return false;
        Battle.Side own = user.startsWith("p2") ? b.p2 : b.p1, other = own == b.p1 ? b.p2 : b.p1;
        Battle.Mon me = mon(user);
        int n = 0;
        for (Battle.Mon m : other.active) if (m != null && !m.fainted) n++;
        if (all) for (Battle.Mon m : own.active) if (m != null && !m.fainted && m != me) n++;
        return n > 1;
    }

    private void preMove(String[] a) {
        if (a.length < 4 || !isIdent(a[2])) return;
        String user = a[2], name = a[3], tgt = a.length > 4 ? a[4] : "";
        boolean my = mine(user), called = has(a, "[from]");
        Battle.Mon um = mon(user);
        Dex.Move d = Dex.move(Login.toId(name), champ());
        startBlock(user);
        String sp = kw(a, "[spread]");
        mvUser = user; mvId = Login.toId(name); mvDex = d; mvSpread = (sp != null && sp.contains(",")) || spreadNow(user, d); mvStruck = false;
        mvCrit.clear(); mvDirty = false;
        cur.icon = um == null ? null : um.species;
        names2(cur.iconAt, user, um);
        if (!my && um != null && b.foe().sheet.isEmpty() && !um.used.contains(name) && !called) cur.moveNew = true;
        if (!tgt.isEmpty() && isIdent(tgt) && !tgt.equals(user) && !mvSpread && !has(a, "[notarget]")) {
            cur.target = shown(tgt);
            cur.targetSide = mine(tgt) ? 0 : 1;
        }
        if (mvSpread) tag("spread", NEUTRAL);
        // did it do anything? (the lines that follow, up to the next action)
        int blocked = 0, hits = 0;
        String why = null;
        for (int k = 1; k < 40; k++) {
            String n = peek(k);
            if (n == null || !n.startsWith("|-")) break;
            String[] x = n.split("\\|", -1);
            String c = x[1];
            String r = null;
            if (c.equals("-fail")) r = "failed";
            else if (c.equals("-miss")) r = "missed";
            else if (c.equals("-immune")) r = "0× immune";
            else if (c.equals("-notarget")) r = "no target";
            else if (c.equals("-activate") && x.length > 3 && (x[3].contains("Protect") || STALL.contains(Login.toId(Battle.eff(x[3])))
                    || x[3].contains("Wide Guard") || x[3].contains("Quick Guard")) && !x[2].equals(user)) r = Battle.eff(x[3]);
            else if (c.equals("-hint") || c.equals("-anim") || c.equals("-message")) continue;
            if (r != null) { blocked++; if (why == null) why = r; } else hits++;
        }
        if (blocked > 0 && hits == 0) {
            mvStruck = cur.moveStruck = true;
            tag(why, why.startsWith("0×") ? (my ? BAD : GOOD) : WARN);
        }
        // Protect and the like, again straight away
        String uk = key(user);
        if (STALL.contains(mvId)) {
            int[] st = stall.get(uk);
            int n = st != null && st[1] == b.turn - 1 ? st[0] + 1 : 1;
            if (n >= 2) tag(ordinal(n) + " in a row · 1 in " + (int) Math.pow(3, n - 1), WARN);
            if (cur.moveStruck) stall.remove(uk); else stall.put(uk, new int[]{n, b.turn});
        } else stall.remove(uk);
        // locked in by a Choice item
        if (um != null && !mvId.equals("struggle")) {
            String item = "";
            if (my) { JSONObject r = req(um); if (r != null) item = Login.toId(r.optString("item")); }
            else if (um.item != null) item = Login.toId(um.item);
            else { Battle.Shown sh = b.foe().shownFor(um.species); if (sh != null) item = Login.toId(sh.item); }
            if (item.startsWith("choice") && !gone.contains(uk + "|" + item)) tag("locked · " + itemName(item), NEUTRAL);
        }
        if (!called) {
            if (!my && d != null && um != null) movedFirst(user, um, d);
            learnSpeed(user, um, d, my);
            addOrder(user);
            moved.add(uk);
        }
    }

    /** An opposing Pokémon moving before one of yours that the app's Speed figures say is faster. */
    private void movedFirst(String user, Battle.Mon um, Dex.Move d) {
        if (b.request == null) return;
        Calc.Poke fp = poke(um, false);
        if (fp == null || (d.cat == '-' && fp.ability.equals("prankster"))) return;
        String my = "p2".equals(b.me) ? "p2" : "p1";
        for (int s = 0; s < b.activeCount; s++) {
            Battle.Mon m = b.mine().active[s];
            if (m == null || m.fainted) continue;
            String ident = my + (char) ('a' + s) + ": " + m.name, k = key(ident);
            if (moved.contains(k) || switched.contains(k)) continue;
            Dex.Move mine = null;
            for (int q = 1; q < 80; q++) { // its own move later this turn
                String n = peek(q);
                if (n == null || n.equals("|") || n.startsWith("|turn|") || n.startsWith("|upkeep") || n.startsWith("|win|")) break;
                if (n.startsWith("|move|" + ident + "|") && !n.contains("|[from]")) { mine = Dex.move(Login.toId(n.split("\\|", -1)[3]), champ()); break; }
            }
            if (mine == null || mine.prio != d.prio) continue;
            Calc.Poke mp = poke(m, true);
            if (mp == null) continue;
            Calc.Field fl = Calc.field(b, b.foe());
            int mineS = Calc.speed(mp, fl, b.mine().conditions.contains("Tailwind"), mp.stats[5]);
            boolean tw = b.foe().conditions.contains("Tailwind"), itemKnown = um.item != null || fp.itemKnown;
            Calc.Poke lo = Calc.copy(fp), hi = Calc.copy(fp);
            if (!itemKnown) { lo.item = ""; hi.item = fp.scarfLikely || fp.item.equals("choicescarf") ? "choicescarf" : ""; }
            int min = Calc.speed(lo, fl, tw, fp.speMin), max = Calc.speed(hi, fl, tw, fp.speMax);
            if (min > max) { int t = min; min = max; max = t; }
            if (fl.trickRoom ? mineS < min : mineS > max) tag("before " + Battle.shown(m, true), WARN);
        }
    }

    // Abilities, items and moves that change who moves when, apart from Speed: a turn order with one in it proves nothing
    private static final Set<String> ORDER_ABILITIES = new HashSet<>(java.util.Arrays.asList(
            "prankster", "galewings", "triage", "stall", "myceliummight", "quickdraw", "unburden", "slowstart"));
    private static final Set<String> ORDER_ITEMS = new HashSet<>(java.util.Arrays.asList("quickclaw", "custapberry", "laggingtail", "fullincense"));
    private static final Set<String> ORDER_MOVES = new HashSet<>(java.util.Arrays.asList(
            "afteryou", "quash", "instruct", "round", "firepledge", "waterpledge", "grasspledge"));
    private int noOrderTurn = -1;

    /**
     * Live battles: what this turn's order says about an opposing Pokémon's Speed. When one of yours and one of
     * theirs use moves of the same priority, the one that went first was at least as fast (the other way round in
     * Trick Room), so every Speed investment that contradicts that is struck out for the rest of the battle.
     * Checked when the first of the two moves, with the field as it is then.
     */
    private void learnSpeed(String user, Battle.Mon um, Dex.Move d, boolean my) {
        if (ORDER_MOVES.contains(mvId)) noOrderTurn = b.turn;
        if (b.request == null || um == null || d == null || noOrderTurn == b.turn || b.formatId().contains("random")) return;
        if ("grassyglide".equals(mvId)) return;
        String mySide = "p2".equals(b.me) ? "p2" : "p1", other = my ? (mySide.equals("p1") ? "p2" : "p1") : mySide;
        Battle.Side os = my ? b.foe() : b.mine();
        for (int s = 0; s < b.activeCount; s++) {
            Battle.Mon o = os.active[s];
            if (o == null || o.fainted) continue;
            String ident = other + (char) ('a' + s) + ": " + o.name, k = key(ident);
            if (moved.contains(k) || switched.contains(k)) continue;
            Dex.Move later = null;
            for (int q = 1; q < 80; q++) { // its move later this turn
                String n = peek(q);
                if (n == null || n.equals("|") || n.startsWith("|turn|") || n.startsWith("|upkeep") || n.startsWith("|win|")) break;
                String[] x = n.split("\\|", -1);
                if (x.length > 3 && x[1].equals("move") && ORDER_MOVES.contains(Login.toId(x[3]))) return;
                if (n.startsWith("|move|" + ident + "|")) {
                    if (!n.contains("|[from]") && !Login.toId(x[3]).equals("grassyglide")) later = Dex.move(Login.toId(x[3]), champ());
                    break;
                }
            }
            if (later == null || later.prio != d.prio) continue;
            try { narrowSpeed(my ? um : o, my ? o : um, !my); } catch (RuntimeException ignored) { }
        }
    }

    /** Strikes out the Speed investments of an opposing Pokémon that this order (it moved first, or yours did) rules out. */
    private void narrowSpeed(Battle.Mon mm, Battle.Mon fm, boolean foeFirst) {
        Calc.Poke mp = poke(mm, true), fp = poke(fm, false);
        Dex.Mon dm = Dex.mon(fm.species);
        JSONObject r = req(mm);
        if (mp == null || fp == null || dm == null || r == null) return;
        if (!r.optString("details").split(",")[0].trim().equals(mm.species)) return; // changed forme this turn: the request has its old Speed
        Battle.Shown sh = b.foe().shownFor(fm.species);
        boolean abKnown = fm.ability != null || dm.abilities.length == 1 || (sh != null && !sh.ability.isEmpty());
        if (!abKnown || !(fm.item != null || fp.itemKnown)) return; // an unseen Choice Scarf or Swift Swim would explain it as well
        if (ORDER_ABILITIES.contains(mp.ability) || ORDER_ABILITIES.contains(fp.ability) || ORDER_ITEMS.contains(mp.item) || ORDER_ITEMS.contains(fp.item)) return;
        Calc.Field fl = Calc.field(b, b.foe());
        int mineS = Calc.speed(mp, fl, b.mine().conditions.contains("Tailwind"), mp.stats[5]);
        boolean tw = b.foe().conditions.contains("Tailwind"), ch = champ(), faster = foeFirst != fl.trickRoom;
        boolean[] out = fm.speOut == null ? new boolean[3 * 64] : fm.speOut.clone();
        int left = 0;
        for (int lean = 0; lean < 3; lean++) {
            if (!Calc.leanOk(sh, lean)) continue;
            for (int step = 0; step < Calc.speSteps(ch); step++) {
                int i = Calc.speIdx(lean, step);
                if (out[i]) continue;
                int eff = Calc.speed(fp, fl, tw, Calc.speAt(dm, fm.level, ch, lean, step));
                if (faster ? eff >= mineS : eff <= mineS) left++; else out[i] = true;
            }
        }
        if (left > 0) { fm.speOut = out; b.rememberSpeed(fm); } // nothing left = something the app doesn't model: keep what it had
    }

    /** The app's damage estimate for the move being resolved, against this target (opposite sides only). */
    /** Abilities that change damage in ways the estimate does not follow: a hit by or on one of these teaches nothing. */
    private static final Set<String> DMG_RISKY = new HashSet<>(java.util.Arrays.asList(
            "sheerforce", "analytic", "reckless", "rivalry", "merciless", "parentalbond", "protean", "libero", "flashfire", "stakeout",
            "neuroforce", "electromorphosis", "windpower", "defeatist", "slowstart", "stancechange", "zenmode", "piercingdrill", "unseenfist",
            "prismarmor", "terashell", "disguise", "iceface", "wonderguard", "illusion", "colorchange", "mimicry", "forecast", "plus", "minus"));
    /** The same for an ability anywhere on the field. */
    private static final Set<String> DMG_FIELD = new HashSet<>(java.util.Arrays.asList(
            "friendguard", "powerspot", "battery", "flowergift", "fairyaura", "darkaura", "aurabreak", "steelyspirit", "neutralizinggas",
            "cloudnine", "airlock", "telepathy"));

    /** A Pokémon's ability as far as it is known (yours from the request; theirs once shown, else the sheet's, else its only one), or null. */
    private String abilityOf(Battle.Mon m, boolean my) {
        if (m == null) return null;
        if (my) { JSONObject r = req(m); return r == null ? null : Login.toId(r.optString("ability", r.optString("baseAbility", ""))); }
        if (m.ability != null) return Login.toId(m.ability);
        Battle.Shown sh = b.foe().shownFor(m.species);
        if (sh != null && sh.species.equals(m.species) && !sh.ability.isEmpty()) return Login.toId(sh.ability);
        Dex.Mon dm = Dex.mon(m.species);
        return dm != null && dm.abilities.length == 1 ? Login.toId(dm.abilities[0]) : null;
    }

    /**
     * What a hit says about the other side's stat points. A hit you take is exact (your HP is known to the
     * point), so every Attack or Sp. Atk investment whose sixteen damage rolls can't give that number is
     * ruled out. A hit you land is seen in whole percent of their HP, so it rules out pairs of HP and
     * Defense (or Sp. Def) investment, with room for the rounding. Nothing is learned when the estimate may
     * be missing something: an unknown item or ability, one the estimate does not follow, a
     * berry or Substitute in the way, a multi-hit move, a hit survived on 1 HP.
     */
    private void narrowStats(String[] a, Battle.Mon tm) {
        boolean tMy = mine(a[2]);
        Battle.Mon um = mon(mvUser);
        String f = b.formatId();
        if (um == null || mine(mvUser) == tMy || f.contains("random") || !Dex.loaded()) return;
        if (mvDex.cat != 'P' && mvDex.cat != 'S') return;
        Battle.Mon fm = tMy ? um : tm, mm = tMy ? tm : um;
        Battle.Shown sh = b.foe().shownFor(fm.species);
        if (fm.item == null && sh == null) return;
        String fa = abilityOf(fm, false), ma = abilityOf(mm, true);
        if (fa == null || ma == null || DMG_RISKY.contains(fa) || DMG_RISKY.contains(ma)) return;
        for (int side = 0; side < 2; side++)
            for (Battle.Mon o : (side == 0 ? b.mine() : b.foe()).active) {
                if (o == null || o.fainted) continue;
                String oa = abilityOf(o, side == 0);
                if (oa == null || DMG_FIELD.contains(oa)) return;
            }
        Calc.Poke mp = poke(mm, true), fp = poke(fm, false);
        Dex.Mon dm = Dex.mon(fm.species);
        if (mp == null || fp == null || dm == null) return;
        String cond = a[3];
        boolean fnt = cond.endsWith(" fnt") || cond.startsWith("0 ");
        int nh = fnt ? 0 : Integer.parseInt(cond.split("[/ ]")[0]);
        if (!fnt && Integer.parseInt(cond.split("[/ ]")[1]) != tm.maxhp) return; // not on the scale this Pokémon's HP is kept in
        boolean ch = champ();
        int steps = Calc.speSteps(ch);
        Calc.Field fl = Calc.field(b, tMy ? b.mine() : b.foe());
        fl.spread = mvSpread;
        fl.crit = mvCrit.contains(a[2]);
        fl.helpingHand = helped.contains(key(mvUser));
        boolean[][] so = fm.statOut == null ? new boolean[5][] : fm.statOut;
        if (tMy) {
            int stat = mvDex.cat == 'P' ? 1 : 3, dealt = tm.hp - nh;
            if (tm.maxhp == 100 || dealt <= 0 || (!fnt && nh <= 1)) return;
            boolean[] nw = so[stat] == null ? new boolean[3 * 64] : so[stat].clone();
            int left = 0, cut = 0;
            for (int lean = 0; lean < 3; lean++) {
                if (!Calc.leanOk(sh, stat, lean)) continue;
                for (int step = 0; step < steps; step++) {
                    int i = Calc.speIdx(lean, step);
                    if (nw[i]) continue;
                    Calc.Poke c = Calc.copy(fp);
                    c.stats[stat] = Calc.statAt(dm, fm.level, ch, stat, lean, step);
                    Calc.Result r = Calc.damage(c, mp, mvId, fl);
                    if (r == null || r.immune || r.max <= 0) return;
                    if (fnt ? r.max >= dealt : r.min <= dealt && dealt <= r.max) left++; else { nw[i] = true; cut++; }
                }
            }
            if (left == 0 || cut == 0) return;
            so[stat] = nw;
        } else {
            boolean onDef = mvDex.cat == 'P' || mvId.equals("psyshock") || mvId.equals("psystrike") || mvId.equals("secretsword");
            int stat = onDef ? 2 : 4, pb = tm.hp, pa = nh;
            if (tm.maxhp != 100 || pb - pa <= 0 || (!fnt && pa <= 1)) return;
            // the damage range for each Defense investment still possible
            int[] idx = new int[3 * 64], lo = new int[3 * 64], hi = new int[3 * 64];
            int n = 0;
            for (int lean = 0; lean < 3; lean++) {
                if (!Calc.leanOk(sh, stat, lean)) continue;
                for (int step = 0; step < steps; step++) {
                    int i = Calc.speIdx(lean, step);
                    if (so[stat] != null && so[stat][i]) continue;
                    Calc.Poke c = Calc.copy(fp);
                    c.stats[stat] = Calc.statAt(dm, fm.level, ch, stat, lean, step);
                    Calc.Result r = Calc.damage(mp, c, mvId, fl);
                    if (r == null || r.immune || r.max <= 0) return;
                    idx[n] = i; lo[n] = r.min; hi[n] = r.max; n++;
                }
            }
            boolean[] defOk = new boolean[n], hpOut = so[0] == null ? new boolean[3 * 64] : so[0].clone();
            int slack = pb == 100 ? 1 : 2, hpLeft = 0, cut = 0;
            for (int step = 0; step < steps; step++) {
                int hi0 = Calc.speIdx(1, step);
                if (hpOut[hi0]) continue;
                int hp = Calc.statAt(dm, fm.level, ch, 0, 1, step);
                double dLo = (pb - pa - slack) * hp / 100.0, dHi = (pb - pa + slack) * hp / 100.0;
                boolean any = false;
                for (int k = 0; k < n; k++) {
                    boolean ok = fnt ? hi[k] >= (pb - 1) * hp / 100.0 : hi[k] >= dLo && lo[k] <= dHi;
                    if (ok) { defOk[k] = true; any = true; }
                }
                if (any) hpLeft++; else { hpOut[hi0] = true; cut++; }
            }
            boolean[] nw = so[stat] == null ? new boolean[3 * 64] : so[stat].clone();
            int defLeft = 0;
            for (int k = 0; k < n; k++) if (defOk[k]) defLeft++; else { nw[idx[k]] = true; cut++; }
            if (hpLeft == 0 || defLeft == 0 || cut == 0) return;
            so[0] = hpOut; so[stat] = nw;
        }
        fm.statOut = so;
        b.rememberStats(fm);
    }

    private Calc.Result estimate(String user, String tgt) {
        Battle.Mon u = mon(user), t = mon(tgt);
        boolean um = mine(user), tm = mine(tgt);
        if (u == null || t == null || um == tm || !Dex.loaded()) return null;
        Calc.Poke ap = poke(u, um), dp = poke(t, tm);
        if (ap == null || dp == null) return null;
        try {
            Calc.Field fl = Calc.field(b, tm ? b.mine() : b.foe());
            fl.spread = mvSpread;
            fl.helpingHand = helped.contains(key(user));
            return Calc.damage(ap, dp, mvId, fl);
        } catch (RuntimeException e) { return null; }
    }

    /** Your moves that are sure to knock this opposing Pokémon out from the HP it has now: "Name\tType". */
    private Set<String> inRange(Battle.Mon foe) {
        Set<String> r = new LinkedHashSet<>();
        if (b.request == null || !Dex.loaded() || foe.fainted) return r;
        Calc.Poke fp = poke(foe, false);
        if (fp == null) return r;
        int live = 0;
        for (int j = 0; j < b.activeCount; j++) { Battle.Mon o = b.foe().active[j]; if (o != null && !o.fainted) live++; }
        for (int s = 0; s < b.activeCount; s++) {
            Battle.Mon m = b.mine().active[s];
            JSONObject rq = m == null || m.fainted ? null : req(m);
            JSONArray mv = rq == null ? null : rq.optJSONArray("moves");
            Calc.Poke mp = rq == null ? null : poke(m, true);
            if (mv == null || mp == null) continue;
            for (int i = 0; i < mv.length(); i++) {
                String id = Login.toId(mv.optString(i));
                Dex.Move d = Dex.move(id, champ());
                if (d == null || d.cat == '-') continue;
                try {
                    Calc.Field fl = Calc.field(b, b.foe());
                    fl.spread = fl.doubles && (d.target.equals("allAdjacent") || d.target.equals("allAdjacentFoes")) && live > 1;
                    Calc.Result res = Calc.damage(mp, fp, id, fl);
                    if (res != null && !res.immune && res.min > 0 && res.minPct() >= foe.frac() * 100f) r.add(Dex.moveName(id) + "\t" + d.type);
                } catch (RuntimeException ignored) { }
            }
        }
        return r;
    }

    // ------------------------------------------------------------------ after a line is applied

    @Override public void after(String l, int idx) {
        if (b == null || cur == null) return;
        try { post(l, idx >= 0); } catch (RuntimeException ignored) { }
        if (idx >= 0) {
            if (!carry.isEmpty()) { cur.before.addAll(0, carry); carry.clear(); }
            while (out.size() <= idx) out.add(null);
            out.set(idx, cur);
        } else { carry.addAll(cur.before); carry.addAll(cur.after); }
    }

    private void post(String l, boolean shown) {
        String[] a = l.split("\\|", -1);
        if (a.length < 2) return;
        String cmd = a[1];
        boolean minor = cmd.startsWith("-"), silent = l.contains("[silent]");
        String from = kw(a, "[from]");
        // lines of the turn's own, ahead of this one
        if (shown && !silent && !cmd.isEmpty() && !cmd.equals("t:") && !cmd.equals("upkeep") && !cmd.equals("inactive") && !cmd.equals("turn")) {
            if (phase == 2 && dividerPending) { dividerPending = false; cur.before.add(new Extra(X_DIVIDER)); }
            if (phase == 1 && timingPending) {
                timingPending = false;
                if (took >= 0 && took < 3600) {
                    Extra x = new Extra(X_TIMING);
                    x.text = "Took " + clockText(took) + (clock >= 0 ? " · you had " + clockText(clock) : "");
                    cur.before.add(x);
                }
            }
        }
        if (cmd.equals("start") && !bo3Done && b.isBestOf() && b.game > 0) {
            bo3Done = true;
            int mineW = b.winsBefore["p2".equals(b.me) ? 1 : 0], foeW = b.winsBefore["p2".equals(b.me) ? 0 : 1];
            Extra x = new Extra(X_BAND);
            x.band = B_INFO;
            x.text = "Game " + b.game + " of " + b.bestOf + " · " + (mineW > foeW ? "you lead " : mineW < foeW ? "you trail " : "level at ") + mineW + "–" + foeW;
            cur.before.add(x);
        }
        // whose block the line is in, and how deep
        boolean residual = phase == 2 || phase == 3;
        if (minor) {
            if (!residual) cur.side = blockSide;
            boolean caused = from != null && (from.startsWith("ability:") || from.startsWith("item:")) || (cmd.equals("-enditem") && l.contains("[eat]"));
            if (cmd.equals("-ability") && !(minorSeen && blockSide >= 0 && mvUser != null && phase == 1)) {
                if (isIdent(a[2]) && !residual) { startBlock(a[2]); cur.side = blockSide; }
                abilityChain = true;
            } else if (!residual) cur.depth = (abilityChain ? 1 : 0) + (caused && minorSeen ? 1 : 0);
            minorSeen = true;
        } else if (cmd.equals("move") || cmd.equals("cant") || cmd.equals("switch") || cmd.equals("drag") || cmd.equals("detailschange")) cur.side = blockSide;
        // Pokémon that have fainted, and items that are gone, are crossed out wherever they are named
        for (int i = 2; i < a.length; i++) {
            String v = a[i].startsWith("[of] ") ? a[i].substring(5) : a[i];
            if (!isIdent(v)) continue;
            Battle.Mon m = mon(v);
            if (m != null && (dead.contains(key(v)) || (cmd.equals("faint") && i == 2))) names(cur.strike, v, m);
        }
        if (from != null && from.startsWith("item:")) {
            String it = from.substring(5).trim();
            cur.italic.add(it);
            String of = kw(a, "[of]");
            String owner = of != null && isIdent(of) ? of : a.length > 2 && isIdent(a[2]) ? a[2] : null;
            if (owner != null && gone.contains(key(owner) + "|" + Login.toId(it))) cur.strike.add(new String[]{it, "-1"});
        }
        if (from != null && from.startsWith("ability:") && !residual && !(mvUser != null && phase == 1)) { // an ability acting on its own: its owner's block
            String of = kw(a, "[of]");
            String owner = of != null && isIdent(of) ? of : a.length > 2 && isIdent(a[2]) ? a[2] : null;
            if (owner != null) { blockSide = mine(owner) ? 0 : 1; cur.side = blockSide; }
        }
        if (from != null && from.startsWith("ability:") && wasNewAbility) {
            cur.dotted.add(from.substring(8).trim());
            tag("new", NEUTRAL).anchor = "[";
        }
        if (residual && minor && (from != null || l.contains("[upkeep]"))) cur.dim = true;

        switch (cmd) {
            case "t:": {
                long t;
                try { t = Long.parseLong(a[2]); } catch (RuntimeException e) { break; }
                if (phase == 1 && timingPending && lastStamp > 0) took = t - lastStamp;
                lastStamp = t;
                break;
            }
            case "inactive": {
                Matcher m = TOTAL.matcher(l);
                if (m.find()) clock = Integer.parseInt(m.group(1));
                break;
            }
            case "turn": {
                phase = 0; dividerPending = false; timingPending = false; orderDone = false; took = -1;
                order.clear(); moved.clear(); switched.clear(); lastHit.clear(); helped.clear();
                java.util.Arrays.fill(chosen, null);
                blockSide = -1; mvUser = null; mvDex = null;
                cur.field = b.fieldSummary();
                cur.score = new int[]{b.mine().teamSize - b.mine().fainted(), b.mine().teamSize, b.foe().teamSize - b.foe().fainted(), b.foe().teamSize};
                cur.key = keyTurnNo > 0 && keyTurnNo == b.turn;
                break;
            }
            case "upkeep": {
                phase = 3; blockSide = -1;
                Extra x = orderLine();
                if (x != null) cur.after.add(x);
                break;
            }
            case "switch": case "drag": {
                Battle.Mon m = mon(a[2]);
                if (m == null) break;
                Tag t = tag("", BAR);
                t.frac = m.frac();
                cur.icon = m.species;
                names2(cur.iconAt, a[2], m);
                break;
            }
            case "-damage": case "-heal": {
                if (a.length < 3 || !isIdent(a[2])) break;
                Battle.Mon m = mon(a[2]);
                if (m == null) break;
                boolean my = mine(a[2]), dmg = cmd.equals("-damage");
                float f = m.frac();
                cur.bar = f;
                cur.right = my && m.maxhp != 100 ? m.hp + "/" + m.maxhp : Math.round(f * 100) + "% left";
                String why = cause(from);
                if (why != null && !silent) tag(why, dmg ? BAD : GOOD).ifAbsent = true; // "lost some of its HP!" doesn't say to what
                if (!dmg) break;
                cur.hue = f > 0.5f ? 0 : f > 0.2f ? 1 : 2;
                if (from != null || mvUser == null) break;
                lastHit.put(key(a[2]), mvId);
                float lost = (hpBefore - f) * 100f;
                if (lost >= 0.5f) {
                    Map<String, Integer> th = turnHits.get(b.turn);
                    if (th == null) turnHits.put(b.turn, th = new java.util.LinkedHashMap<>());
                    Integer was = th.get(shown(a[2]));
                    th.put(shown(a[2]), (was == null ? 0 : was) + Math.round(lost));
                }
                boolean byMe = mine(mvUser);
                if (expected != null && !expected.immune && expected.max > 0 && f > 0.011f && lost > 0) {
                    float lo = expected.minPct(), hi = expected.maxPct();
                    String word = lost < lo * 0.93f - 1.5f ? (byMe ? "bulkier than usual" : "weaker than usual")
                            : lost > hi * 1.07f + 1.5f ? (byMe ? "frailer than usual" : "stronger than usual") : null;
                    if (word != null) {
                        Extra x = new Extra(X_TAGS);
                        x.side = cur.side;
                        x.tags.add(new Tag("expected " + expected.pct() + " · " + word, WARN));
                        cur.after.add(x);
                    }
                }
                if (rangeBefore != null && !m.fainted) {
                    Set<String> now = inRange(m);
                    now.removeAll(rangeBefore);
                    if (!now.isEmpty()) {
                        Extra x = new Extra(X_RANGE);
                        x.side = cur.side;
                        x.text = "Now in range of";
                        int n = 0;
                        Set<String> seen = new HashSet<>();
                        for (String s : now) {
                            String[] p = s.split("\t");
                            if (!seen.add(p[0]) || n++ >= 3) continue;
                            Tag t = new Tag(p[0], MOVE);
                            t.type = p[1];
                            x.tags.add(t);
                        }
                        cur.after.add(x);
                    }
                }
                break;
            }
            case "faint": {
                if (a.length < 3 || !isIdent(a[2])) break;
                boolean my = mine(a[2]);
                dead.add(key(a[2]));
                List<String> tf = turnFaints.get(b.turn);
                if (tf == null) turnFaints.put(b.turn, tf = new ArrayList<>());
                tf.add(shown(a[2]));
                Battle.Side sd = b.side(a[2]);
                int left = Math.max(0, sd.teamSize - sd.fainted());
                cur.band = my ? B_BAD : B_GOOD;
                tag("· " + (my ? "you have" : (sd.name.isEmpty() ? "they have" : sd.name + " has")) + " " + left + " left", PLAIN);
                break;
            }
            case "-supereffective": case "-resisted": case "-immune": {
                if (a.length < 3 || !isIdent(a[2]) || mvUser == null) break;
                Battle.Mon t = mon(a[2]);
                float e = mvDex == null || t == null || t.types() == null ? -1 : Dex.effectiveness(mvDex.type, t.types());
                boolean byMe = mine(mvUser);
                if (cmd.equals("-immune")) { if (!mvStruck) tag("0×", byMe ? BAD : GOOD); break; }
                boolean se = cmd.equals("-supereffective");
                // Champions' server says how many steps itself ("|-supereffective|p1b: Ditto|2"): that is exact
                // (it knows a transformed or type-changed target). Without it, the type chart decides.
                int steps = 0;
                if (a.length > 3 && a[3].matches("\\d")) steps = Integer.parseInt(a[3]);
                if (se) { boolean x4 = steps >= 2 || (steps == 0 && e >= 4f); tag(x4 ? "4×" : "2×", byMe ? GOOD : BAD); if (x4) cur.eff = 4f; }
                else { boolean q = steps >= 2 || (steps == 0 && e > 0 && e <= 0.25f); tag(q ? "¼×" : "½×", byMe ? BAD : GOOD); if (q) cur.eff = 0.25f; }
                break;
            }
            case "-crit": {
                if (a.length > 2) mvCrit.add(a[2]);
                if (mvDex == null || mvDex.flags.contains("k")) break;
                tag(mvDex.desc.contains("High critical hit ratio") ? "1 in 8" : "1 in 24", WARN);
                break;
            }
            case "-miss": {
                String odds = null;
                if (mvDex != null && mvUser != null) try {
                    int acc = Integer.parseInt(mvDex.acc);
                    Battle.Mon u = mon(mvUser), t = a.length > 3 && isIdent(a[3]) ? mon(a[3]) : null;
                    boolean plain = (u == null || !u.boosts.containsKey("accuracy")) && (t == null || !t.boosts.containsKey("evasion"))
                            && !(WEATHER_ACC.contains(mvId) && b.weather != null);
                    if (acc < 100 && plain) odds = (100 - acc) + "%";
                } catch (RuntimeException ignored) { }
                if (!mvStruck) tag(odds == null ? "missed" : "missed · " + odds, WARN);
                else if (odds != null) tag(odds, WARN);
                break;
            }
            case "-status": {
                if (a.length < 4 || !isIdent(a[2])) break;
                boolean my = mine(a[2]);
                tag(a[3].toUpperCase(Locale.ROOT), my ? BAD : GOOD);
                if (from == null && mvDex != null && mvDex.cat != '-' && mvUser != null && mine(mvUser) != my) {
                    Matcher c = CHANCE.matcher(mvDex.desc);
                    if (mvId.equals("direclaw")) tag("1 in 6", WARN);
                    else if (c.find() && Integer.parseInt(c.group(1)) < 100) tag(c.group(1) + "%", WARN);
                }
                break;
            }
            case "-boost": case "-unboost": {
                if (a.length < 5 || !isIdent(a[2])) break;
                int n;
                try { n = Integer.parseInt(a[4]); } catch (RuntimeException e) { break; }
                if (n <= 0) break;
                Battle.Mon m = mon(a[2]);
                boolean up = cmd.equals("-boost"), my = mine(a[2]), good = my == up;
                StringBuilder ar = new StringBuilder();
                for (int i = 0; i < n && i < 6; i++) ar.append(up ? '▲' : '▼');
                // Showdown words a boost from an item the other way round: "The Mirror Herb raised Sneasler's Attack!"
                boolean byItem = from != null && from.startsWith("item:");
                String anchor = byItem ? (up ? "raised" : "lowered") : up ? "rose" : "fell";
                tag(ar.toString(), good ? UP_GOOD : UP_BAD).anchor = anchor;
                Integer tot = m == null ? null : m.boosts.get(a[3]);
                int v = tot == null ? 0 : tot;
                tag("now " + (v > 0 ? "+" : v < 0 ? "−" : "") + Math.abs(v), good ? GOOD : BAD).anchor = anchor;
                if (from == null && mvDex != null && mvDex.cat != '-' && mvUser != null && mine(mvUser) != my && !mvUser.equals(a[2])) {
                    Matcher c = CHANCE.matcher(mvDex.desc);
                    if (c.find() && Integer.parseInt(c.group(1)) < 100) tag(c.group(1) + "%", WARN).anchor = anchor;
                }
                break;
            }
            case "-ability": {
                if (a.length < 4) break;
                if (wasNewAbility) { cur.dotted.add(a[3]); tag("new", NEUTRAL).anchor = "["; }
                break;
            }
            case "-item": {
                if (a.length < 4) break;
                cur.italic.add(a[3]);
                if (wasNewItem) { cur.dotted.add(a[3]); tag("new", NEUTRAL); }
                break;
            }
            case "-enditem": {
                if (a.length < 4 || !isIdent(a[2])) break;
                cur.italic.add(a[3]);
                cur.strike.add(new String[]{a[3], "-1"});
                gone.add(key(a[2]) + "|" + Login.toId(a[3]));
                if (wasNewItem) { cur.dotted.add(a[3]); tag("new", NEUTRAL); }
                break;
            }
            case "-mega": case "detailschange": {
                if (a.length < 4 || !isIdent(a[2])) break;
                boolean mega = cmd.equals("-mega") || a[3].contains("-Mega");
                if (!mega) break;
                startBlock(a[2]);
                cur.side = blockSide;
                cur.band = B_MEGA;
                Battle.Mon m = mon(a[2]);
                if (cmd.equals("-mega") && a.length > 4 && !a[4].isEmpty()) {
                    cur.italic.add(a[4]);
                    if (wasNewItem) { cur.dotted.add(a[4]); tag("new", NEUTRAL).anchor = a[4]; }
                }
                if (m != null) {
                    cur.icon = m.species;
                    names2(cur.iconAt, a[2], m);
                    Dex.Species sp = Dex.species(m.species);
                    Dex.Mon dm = Dex.mon(m.species);
                    if (sp != null && sp.types != null && m.species.contains("-Mega")) {
                        tag(String.join(" / ", sp.types), NEUTRAL).anchor = "Mega Evolved";
                        if (dm != null && dm.abilities != null && dm.abilities.length > 0) tag(dm.abilities[0], NEUTRAL).anchor = "Mega Evolved";
                    }
                }
                break;
            }
            case "-weather": {
                if (a.length < 3 || a[2].equals("none") || l.contains("[upkeep]")) break;
                String w = a[2];
                cur.band = w.equals("RainDance") || w.equals("PrimordialSea") ? B_RAIN : w.equals("SunnyDay") || w.equals("DesolateLand") ? B_SUN
                        : w.equals("Sandstorm") ? B_SAND : w.equals("Snowscape") || w.equals("Snow") || w.equals("Hail") ? B_SNOW : 0;
                if (cur.band != 0 && Battle.fieldNums == 0) tag("turn 1 of 5", NEUTRAL);
                break;
            }
            case "-fieldstart": {
                if (a.length < 3) break;
                String e = Battle.eff(a[2]);
                if (e.equals("Trick Room")) cur.band = B_ROOM; else if (e.endsWith(" Terrain")) cur.band = B_TERRAIN;
                if (cur.band != 0 && Battle.fieldNums == 0) tag("turn 1 of 5", NEUTRAL);
                break;
            }
            case "-fieldend": if (a.length > 2) cur.strike.add(new String[]{Battle.eff(a[2]), "-1"}); break;
            case "-sidestart": case "-sideend": {
                if (a.length < 4) break;
                String e = Battle.eff(a[3]), sd = mine(a[2]) ? "0" : "1";
                cur.sideWords.add(new String[]{e, sd});
                if (cmd.equals("-sideend")) { cur.strike.add(new String[]{e, "-1"}); break; }
                int len = e.equals("Tailwind") ? 4 : e.equals("Reflect") || e.equals("Light Screen") || e.equals("Aurora Veil") ? 5 : 0;
                if (len > 0 && Battle.fieldNums == 0) tag("turn 1 of " + len, NEUTRAL);
                break;
            }
            case "-end": if (a.length > 3 && !silent) cur.strike.add(new String[]{Battle.eff(a[3]), "-1"}); break;
            case "win": {
                boolean won = a.length > 2 && Login.toId(a[2]).equals(Login.toId(b.mine().name));
                cur.band = won ? B_GOOD : B_BAD;
                Battle.Side w = won ? b.mine() : b.foe(), o = won ? b.foe() : b.mine();
                int kt = keyTurnNo;
                if (kt <= 0 && history != null) try {
                    List<String> ls = new ArrayList<>(history);
                    for (int i = 0; chunk != null && i <= ci && i < chunk.length; i++) ls.add(chunk[i]);
                    int[] k = ReplayActivity.keyTurn(ls, b.p1.name, b.p2.name);
                    if (k != null) kt = k[0];
                } catch (RuntimeException ignored) { }
                tag("· " + Math.max(0, w.teamSize - w.fainted()) + " left to " + Math.max(0, o.teamSize - o.fainted()) + " · " + b.turn + (b.turn == 1 ? " turn" : " turns")
                        + (kt > 0 ? " · key turn " + kt : ""), PLAIN);
                break;
            }
            default: break;
        }
    }
}
