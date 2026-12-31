package dev.showdown.lite;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The one thing you are working on (the card on the Battle tab), and the review note written from it.
 *
 * A focus is a line of text and, when it came from the scorecard, a key that says which calls are about it:
 * "dmg\tKingambit" (damage you deal into Kingambit), "play\tProtect" (their play, on turns they Protect),
 * or a kind alone ("order"). A focus you wrote yourself has no key, so no calls are counted for it.
 */
final class Focus {
    private Focus() { }

    static final int DAYS = 14, MIN_CALLS = 8;
    static final String[] HELD = {"h", "p", "l"};
    static final String[] HELD_NAMES = {"Held it", "Partly", "Lost it"};

    /** Options → Today's focus. Off, there is no focus anywhere; the one you had is kept for when it is turned on again. */
    static boolean on(SharedPreferences p) { return p.getBoolean("focusOn", false); }

    static String text(SharedPreferences p) { return on(p) ? p.getString("focusText", "") : ""; }
    static String key(SharedPreferences p) { return on(p) ? p.getString("focusKey", "") : ""; }

    static void set(SharedPreferences p, String text, String key) {
        p.edit().putString("focusText", text == null ? "" : text.trim()).putString("focusKey", key == null ? "" : key).apply();
    }

    static String label(String key) {
        int t = key.indexOf('\t');
        String kind = t < 0 ? key : key.substring(0, t), arg = t < 0 ? "" : key.substring(t + 1);
        if (kind.equals(Train.K_DMG) && !arg.isEmpty()) return "Damage you deal into " + arg;
        if (kind.equals(Train.K_PLAY) && !arg.isEmpty())
            return "Their play, when they " + (arg.equals("Move") ? "use a move" : arg.equals("Switch") ? "switch" : "Protect");
        return Train.kindName(kind);
    }

    /** The opposing Pokémon a focus names ("" when it names none). */
    static String foe(String key) { return key.startsWith(Train.K_DMG + "\t") ? key.substring(key.indexOf('\t') + 1) : ""; }

    private static String last(String subject) { int b = subject.lastIndexOf('|'); return b < 0 ? subject : subject.substring(b + 1); }

    /** Whether a saved call (a row of the scorecard's file) is about this focus. */
    static boolean about(String key, String[] r) {
        if (key.isEmpty() || r.length < 7) return false;
        int t = key.indexOf('\t');
        String kind = t < 0 ? key : key.substring(0, t), arg = t < 0 ? "" : key.substring(t + 1);
        if (!r[2].equals(kind)) return false;
        if (arg.isEmpty()) return true;
        return kind.equals(Train.K_DMG) ? last(r[3]).equals(arg) : r[5].equals(arg);
    }

    private static boolean graded(String[] r) { return r[6].equals("right") || r[6].equals("wrong"); }

    private static long time(String[] r) { try { return Long.parseLong(r[0]); } catch (NumberFormatException e) { return 0; } }

    /** {right, graded} for the calls about a focus since a time. room: only that battle's ("" for any). */
    static int[] tally(List<String[]> calls, String key, long since, String room) {
        int[] n = new int[2];
        for (String[] r : calls) {
            if (!graded(r) || time(r) < since || !about(key, r)) continue;
            if (!room.isEmpty() && (r.length < 8 || !r[7].equals(room))) continue;
            n[1]++;
            if (r[6].equals("right")) n[0]++;
        }
        return n;
    }

    static final class Sug { String key, label; int right, n; }

    /** Your weakest areas over the last 14 days: at most three, each with 8 graded calls or more, weakest first. */
    static List<Sug> suggest(Context ctx) {
        long since = System.currentTimeMillis() - DAYS * 86_400_000L;
        Map<String, int[]> by = new LinkedHashMap<>();
        for (String[] r : Train.load(ctx)) {
            if (!graded(r) || time(r) < since) continue;
            String key = r[2].equals(Train.K_DMG) ? r[2] + "\t" + last(r[3]) : r[2].equals(Train.K_PLAY) ? r[2] + "\t" + r[5] : r[2];
            if (key.endsWith("\t")) continue;
            if (!r[2].equals(Train.K_DMG) && !r[2].equals(Train.K_PLAY) && !r[2].equals(Train.K_ORDER) && !r[2].equals(Train.K_LIVE) && !r[2].equals(Train.K_LEAD)) continue;
            int[] n = by.get(key);
            if (n == null) by.put(key, n = new int[2]);
            n[1]++;
            if (r[6].equals("right")) n[0]++;
        }
        List<Sug> out = new ArrayList<>();
        for (Map.Entry<String, int[]> en : by.entrySet()) {
            int[] n = en.getValue();
            if (n[1] < MIN_CALLS || n[0] * 100 >= n[1] * 85) continue; // too few to say, or not a weakness
            Sug s = new Sug();
            s.key = en.getKey();
            s.label = label(s.key);
            s.right = n[0];
            s.n = n[1];
            out.add(s);
        }
        out.sort((a, b) -> Integer.compare(a.right * b.n, b.right * a.n));
        return out.size() > 3 ? new ArrayList<>(out.subList(0, 3)) : out;
    }

    /** A saved call as the review shows it: "✗ T4 Sacred Sword · called KO · was Half+". */
    static String callLine(String[] r) {
        String[] s = r[3].split("\\|", -1);
        String what = r[2].equals(Train.K_DMG) && s.length > 2 ? s[1] + " → " + s[2] : r[2].equals(Train.K_PLAY) ? r[3] : Train.kindName(r[2]);
        String turn = r.length > 8 && !r[8].equals("0") && !r[8].isEmpty() ? "T" + r[8] + " " : "";
        return Train.mark(r[6]) + " " + turn + what + " · called " + r[4] + (r[5].isEmpty() || r[5].equals(r[4]) ? "" : " · was " + r[5]);
    }

    static String day(long time) { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(time)); }

    static long dayStart(long time) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(time);
        c.set(java.util.Calendar.HOUR_OF_DAY, 0);
        c.set(java.util.Calendar.MINUTE, 0);
        c.set(java.util.Calendar.SECOND, 0);
        c.set(java.util.Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    private static String game(History.E e) { return (e.set.isEmpty() || e.game <= 0 ? "" : "G" + e.game + " ") + "vs " + e.opp; }

    /**
     * One day's review as a note, under the four headings the training vault's review files use.
     * Returns null when nothing on that day has been reviewed.
     */
    static String note(Context ctx, List<History.E> all, long when) {
        long from = dayStart(when), to = from + 86_400_000L;
        List<History.E> day = new ArrayList<>();
        for (History.E e : all) if (e.time >= from && e.time < to) day.add(e);
        day.sort((a, b) -> Long.compare(a.time, b.time));
        boolean any = false;
        for (History.E e : day) if (!e.fix.isEmpty() || !e.held.isEmpty() || !e.why.isEmpty() || e.keyTurn > 0 || !e.note.isEmpty()) any = true;
        if (!any) return null;
        List<String[]> calls = Train.load(ctx);
        StringBuilder sb = new StringBuilder("# Review · ").append(day(when)).append("\n\n")
                .append("Written by Showdown Lite from the reviews of this day's battles.\n\n");
        // the goal: each focus played under that day
        List<String> goals = new ArrayList<>(), keys = new ArrayList<>();
        for (History.E e : day) if (!e.focus.isEmpty() && !goals.contains(e.focus)) { goals.add(e.focus); keys.add(e.focusKey); }
        sb.append("**Goal for the session:** ").append(goals.isEmpty() ? "none set" : String.join(" · ", goals)).append("\n\n");
        sb.append("**The decision that cost each loss** (preview · lead · turn N):\n");
        int losses = 0, wins = 0;
        for (History.E e : day) {
            if (e.result == 'W') wins++;
            if (e.result != 'L') continue;
            losses++;
            sb.append("- ").append(game(e)).append(": ").append(e.keyTurn > 0 ? "turn " + e.keyTurn : "not marked");
            if (!e.why.isEmpty()) sb.append(" · ").append(Ledger.whyName(e.why));
            sb.append('\n');
        }
        if (losses == 0) sb.append("- no losses\n");
        sb.append("\n**Feedback (numbers):**\n");
        int held = 0, partly = 0, reviewed = 0;
        java.util.Set<String> modes = new java.util.LinkedHashSet<>();
        for (History.E e : day) {
            if (e.mode >= 0 && e.mode < Train.NAMES.length) modes.add(Train.NAMES[e.mode]);
            if (e.held.isEmpty()) continue;
            reviewed++;
            if (e.held.equals("h")) held++;
            else if (e.held.equals("p")) partly++;
        }
        sb.append("- ").append(modes.isEmpty() ? "" : String.join(" and ", modes) + " mode · ").append(day.size()).append(day.size() == 1 ? " game" : " games")
                .append(" (").append(wins).append(" W / ").append(losses).append(" L)");
        if (reviewed > 0) sb.append(" · focus held in ").append(held).append(", partly in ").append(partly).append(", lost in ").append(reviewed - held - partly);
        sb.append('\n');
        java.util.Set<String> rooms = new java.util.HashSet<>();
        Map<String, History.E> byRoom = new java.util.HashMap<>();
        for (History.E e : day) { rooms.add(e.room); byRoom.put(e.room, e); }
        int right = 0, n = 0, fr = 0, fn = 0;
        List<String> missed = new ArrayList<>();
        for (String[] r : calls) {
            if (r.length < 8 || !rooms.contains(r[7]) || !graded(r)) continue;
            n++;
            if (r[6].equals("right")) right++;
            History.E e = byRoom.get(r[7]);
            if (e == null || !about(e.focusKey, r)) continue;
            fn++;
            if (r[6].equals("right")) fr++;
            else if (missed.size() < 12) missed.add("- " + game(e) + " · " + callLine(r));
        }
        if (fn > 0) sb.append("- Calls on the focus: ").append(fr).append(" of ").append(fn).append(" right\n");
        if (n > 0) sb.append("- All calls: ").append(right).append(" of ").append(n).append(" right\n");
        for (String m : missed) sb.append(m).append('\n');
        sb.append("\n**One correction:**\n");
        int fixes = 0;
        for (History.E e : day) if (!e.fix.isEmpty()) { fixes++; sb.append("- ").append(game(e)).append(": ").append(e.fix).append('\n'); }
        if (fixes == 0) sb.append("- none written\n");
        boolean notes = false;
        for (History.E e : day) if (!e.note.isEmpty()) {
            if (!notes) { sb.append("\n**Notes:**\n"); notes = true; }
            sb.append("- ").append(game(e)).append(": ").append(e.note.replace('\n', ' ')).append('\n');
        }
        return sb.toString();
    }
}
