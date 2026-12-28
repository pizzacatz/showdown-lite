package dev.showdown.lite;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The three ways to play (Options → Mode) and Train's calls.
 *
 * Study shows every number the app works out. Train hides them until you have made a call about the turn,
 * then grades the call against what happened. Event shows nothing: no aids, no prompts.
 *
 * A call is graded right or wrong, or set aside: "luck" when the estimate allowed both your answer and what
 * happened (a damage roll), "void" when the turn never put it to the test (a critical hit, a miss, Protect,
 * the Pokémon never moved), "open" when no answer could be known (overlapping Speed ranges).
 */
final class Train {
    static final int STUDY = 0, TRAIN = 1, EVENT = 2;
    static final String[] NAMES = {"Study", "Train", "Event"};
    static final String[] WHAT = {
            "Every estimate, deduction and guess is shown",
            "Numbers stay hidden until you call the turn; each call is graded",
            "No aids, no prompts: as at a real event"};

    static final String K_DMG = "dmg", K_PLAY = "play", K_ORDER = "order", K_LIVE = "live", K_LEAD = "lead";
    static String kindName(String k) {
        switch (k) {
            case K_DMG: return "Damage you deal";
            case K_PLAY: return "Their play";
            case K_ORDER: return "Who moves first";
            case K_LIVE: return "Damage you take";
            case K_LEAD: return "Their lead";
            default: return k;
        }
    }

    static final class Call {
        String kind, subject = "", label = "", call = "", actual = "", grade = "", shown = "";
        boolean blocked;
        // damage: who uses what on whom ("p1a", "p2b"), the target's HP (percent) when called, and the estimate
        String atk = "", tgt = "", move = "";
        float before = -1, lo = -1, hi = -1;
        // their play / damage you take: the slot it is about
        String slot = "";
        String used = ""; // their play: the move they used, by name
        boolean done() { return !grade.isEmpty(); }
        boolean counts() { return grade.equals("right") || grade.equals("wrong"); }
    }

    /** The calls waiting for this turn to play out, and the last turn's, graded. */
    final List<Call> pending = new ArrayList<>(), last = new ArrayList<>();
    int lastTurn;

    // What the grader follows through a turn
    private final Map<String, Float> pct = new HashMap<>();     // "p2a" → HP percent
    private final Map<String, String> first = new HashMap<>();  // slot → its first action this turn: "move", "protect", "switch", "none"
    private final Map<String, String> firstMove = new HashMap<>(); // slot → the name of that action's move
    private final Set<String> fainted = new HashSet<>(), left = new HashSet<>();
    private String curAtk = "", curTgt = "";
    private Call cur;
    private boolean upkeep;
    private int turn;

    private static final Set<String> PROTECT = new HashSet<>(java.util.Arrays.asList(
            "protect", "detect", "spikyshield", "kingsshield", "banefulbunker", "silktrap", "burningbulwark", "obstruct", "endure", "maxguard"));

    static String slotOf(String ident) { int c = ident.indexOf(':'); return c > 0 ? ident.substring(0, c).trim() : ident.trim(); }

    private static float readPct(String cond) {
        if (cond == null) return -1;
        cond = cond.trim();
        if (cond.endsWith("fnt") || cond.startsWith("0 ")) return 0;
        int sp = cond.indexOf(' ');
        if (sp > 0) cond = cond.substring(0, sp);
        int sl = cond.indexOf('/');
        try {
            if (sl < 0) return -1;
            float a = Float.parseFloat(cond.substring(0, sl)), b = Float.parseFloat(cond.substring(sl + 1));
            return b <= 0 ? -1 : 100f * a / b;
        } catch (NumberFormatException e) { return -1; }
    }

    float hp(String slot) { Float f = pct.get(slot); return f == null ? -1 : f; }

    /** Every line of the battle goes through here once, before the battle itself reads it. Returns true when a turn's calls were just graded. */
    boolean line(String l) {
        if (l.length() < 2 || l.charAt(0) != '|') return false;
        String[] a = l.substring(1).split("\\|", -1);
        switch (a[0]) {
            case "switch": case "drag": case "replace": {
                if (a.length < 4) break;
                String s = slotOf(a[1]);
                closeHit();
                pct.put(s, readPct(a[3]));
                fainted.remove(s);
                if (a[0].equals("switch") && !upkeep && turn > 0) { if (!first.containsKey(s)) first.put(s, "switch"); left.add(s); }
                break;
            }
            case "move": {
                if (a.length < 3) break;
                closeHit();
                String s = slotOf(a[1]), id = Login.toId(a[2]);
                if (!first.containsKey(s)) { first.put(s, PROTECT.contains(id) ? "protect" : "move"); firstMove.put(s, a[2]); }
                curAtk = s;
                curTgt = a.length > 3 ? slotOf(a[3]) : "";
                boolean spread = l.contains("[spread]");
                for (Call c : pending) {
                    if (!c.kind.equals(K_DMG) || c.done() || !c.atk.equals(s) || !Login.toId(c.move).equals(id)) continue;
                    if (!spread && !curTgt.equals(c.tgt)) { if (sameSideSingle(c, s)) c.grade = "void"; continue; }
                    c.before = hp(c.tgt); // its HP as the move starts: something may have hit it since the call
                    if (cur == null) cur = c;
                }
                break;
            }
            case "cant": if (a.length > 1 && !first.containsKey(slotOf(a[1]))) first.put(slotOf(a[1]), "none"); break;
            case "-damage": case "-heal": case "-sethp": {
                if (a.length < 3) break;
                String s = slotOf(a[1]);
                pct.put(s, readPct(a[2]));
                break;
            }
            case "-crit": case "-miss": case "-fail": case "-immune": case "-activate": case "-block": {
                if (cur == null || a.length < 2) break;
                String s = slotOf(a[1]);
                boolean block = a[0].equals("-crit") || a[0].equals("-miss") || a[0].equals("-immune") || a[0].equals("-block")
                        || (a[0].equals("-activate") && l.toLowerCase(java.util.Locale.ROOT).contains("protect"))
                        || (a[0].equals("-fail") && s.equals(curAtk));
                if (!block) break;
                for (Call c : pending) if (c.kind.equals(K_DMG) && !c.done() && c.atk.equals(curAtk)
                        && (c.tgt.equals(s) || a[0].equals("-fail") || (a[0].equals("-miss") && a.length > 2 && c.tgt.equals(slotOf(a[2]))))) c.blocked = true;
                break;
            }
            case "faint": if (a.length > 1) fainted.add(slotOf(a[1])); break;
            case "upkeep": closeHit(); upkeep = true; break;
            case "turn": case "win": case "tie": {
                closeHit();
                boolean graded = finish();
                upkeep = false;
                first.clear();
                firstMove.clear();
                left.clear();
                try { if (a[0].equals("turn")) turn = Integer.parseInt(a[1].trim()); } catch (NumberFormatException ignored) { }
                return graded;
            }
        }
        return false;
    }

    /** A single-target move of yours that went somewhere else (redirected, or its target was gone). */
    private boolean sameSideSingle(Call c, String s) { return c.atk.equals(s); }

    /** The move being followed is over: work out what each of its damage calls came to. */
    private void closeHit() {
        if (cur == null) return;
        String atk = cur.atk, move = cur.move;
        for (Call c : pending) {
            if (!c.kind.equals(K_DMG) || c.done() || !c.atk.equals(atk) || !c.move.equals(move)) continue;
            float now = hp(c.tgt);
            if (c.blocked || c.before <= 0 || now < 0) { c.grade = "void"; continue; }
            float dealt = c.before - now, start = c.before;
            c.actual = now <= 0 ? "KO" : dealt >= 50 ? "Half+" : "Less";
            // what the estimate allowed, from the HP it really had when the move landed
            Set<String> could = new HashSet<>();
            if (c.hi >= 0) {
                if (c.hi >= start) could.add("KO");
                if (c.lo < start) { if (c.lo < 50) could.add("Less"); if (c.hi >= 50 && start > 50) could.add("Half+"); }
            }
            if (c.call.equals(c.actual)) c.grade = "right";
            else c.grade = could.contains(c.call) && could.contains(c.actual) ? "luck" : "wrong";
        }
        cur = null;
    }

    /** The turn is over: grade what is left. */
    private boolean finish() {
        if (pending.isEmpty()) return false;
        for (Call c : pending) {
            if (c.done()) continue;
            switch (c.kind) {
                case K_DMG: c.grade = "void"; break; // the move was never used
                case K_PLAY: {
                    String f = first.get(c.slot);
                    if (f == null || f.equals("none")) { c.grade = "void"; break; }
                    c.actual = f.equals("protect") ? "Protect" : f.equals("switch") ? "Switch" : "Move";
                    if (firstMove.containsKey(c.slot)) c.used = firstMove.get(c.slot);
                    c.grade = c.call.equals(c.actual) ? "right" : "wrong";
                    break;
                }
                case K_LIVE: {
                    if (left.contains(c.slot) && !fainted.contains(c.slot)) { c.grade = "void"; break; }
                    c.actual = fainted.contains(c.slot) ? "Faints" : "Lives";
                    c.grade = c.call.equals(c.actual) ? "right" : "wrong";
                    break;
                }
                default: c.grade = "void";
            }
        }
        last.clear();
        last.addAll(pending);
        lastTurn = turn;
        pending.clear();
        return true;
    }

    // ---------------------------------------------------------------- the scorecard's file

    private static File file(Context c) { return new File(c.getFilesDir(), "calls.tsv"); }

    private static String clean(String s) { return s == null ? "" : s.replace('\t', ' ').replace('\n', ' '); }

    /** Adds graded calls to the scorecard: time, format, kind, subject, call, actual, grade, room, turn, mode. */
    static void save(Context ctx, String format, List<Call> calls) { save(ctx, format, calls, "", 0, TRAIN); }

    static void save(Context ctx, String format, List<Call> calls, String room, int turn, int mode) {
        try (FileWriter w = new FileWriter(file(ctx), true)) {
            long t = System.currentTimeMillis();
            for (Call c : calls) {
                if (c.grade.isEmpty()) continue;
                w.write(t + "\t" + clean(format) + "\t" + c.kind + "\t" + clean(c.subject) + "\t" + clean(c.call) + "\t" + clean(c.actual) + "\t" + c.grade + "\t" + clean(room) + "\t" + turn + "\t" + mode + "\n");
            }
        } catch (Exception ignored) { }
    }

    /** One saved call: {time, format, kind, subject, call, actual, grade}. */
    static List<String[]> load(Context ctx) {
        List<String[]> out = new ArrayList<>();
        File f = file(ctx);
        if (!f.exists()) return out;
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            String l;
            while ((l = r.readLine()) != null) {
                String[] a = l.split("\t", -1);
                if (a.length >= 7) out.add(a);
            }
        } catch (Exception ignored) { }
        return out;
    }

    static void clear(Context ctx) { file(ctx).delete(); }

    /** A graded call in words, for the log and the replay: "✓ Iron Head → Oranguru · Less · estimate 27–32%", "✓ Ninetales-Alola · Move Blizzard". */
    static String text(Call c) {
        StringBuilder sb = new StringBuilder(mark(c.grade)).append(' ').append(c.label).append(" · ").append(c.call);
        if (!c.actual.isEmpty() && !c.actual.equals(c.call)) sb.append(" · was ").append(c.actual);
        if (!c.used.isEmpty() && !c.used.equals(c.actual)) sb.append(' ').append(c.used); // what they did ends the line, so its move follows it
        if (c.grade.equals("void")) sb.append(" · not put to the test");
        if (!c.shown.isEmpty() && c.kind.equals(K_DMG)) sb.append(" · estimate ").append(c.shown);
        return sb.toString();
    }

    private static final java.util.regex.Pattern[] MOVE_IN = {
            java.util.regex.Pattern.compile("^(?:Turn \\d+ · )?(?:✓|✗|roll|open|–) (.+?) → "),
            java.util.regex.Pattern.compile("^(?:Turn \\d+ · )?(?:✓|✗) .+ · (?:was )?(?:Move|Protect) ([^·]+)$"),
            java.util.regex.Pattern.compile("^(?:Turn \\d+ · )?Learned: .+ can no longer use (.+)$"),
            java.util.regex.Pattern.compile("^(?:Turn \\d+ · )?Learned: .+ used (.+) again: ")};

    /** Where a line of the training notes names a move: {start, end}, or null when it names none. */
    static int[] moveIn(String line) {
        for (java.util.regex.Pattern p : MOVE_IN) {
            java.util.regex.Matcher m = p.matcher(line);
            if (m.find()) return new int[]{m.start(1), m.end(1)};
        }
        return null;
    }

    static String mark(String grade) {
        switch (grade) {
            case "right": return "✓";
            case "wrong": return "✗";
            case "luck": return "roll";
            case "open": return "open";
            default: return "–";
        }
    }
}
