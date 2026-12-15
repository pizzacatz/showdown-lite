package dev.showdown.lite;

import java.util.ArrayList;
import java.util.List;

/**
 * The figures of Reports' "At a glance" card. Nothing here is measured anew: each is a short reading of what
 * the history, the report and the saved calls already hold. Lists of battles are newest first.
 */
final class Glance {
    /** A rate is shown only from this many battles up. */
    static final int MIN = 5;
    /** "Last 20 battles", and the stretch the rating change is taken over. */
    static final int LAST = 20;

    private Glance() { }

    /** The newest battles that were won or lost (ties left out), at most 20, oldest first: true = won. */
    static boolean[] last(List<History.E> list) {
        List<Boolean> out = new ArrayList<>();
        for (History.E e : list) {
            if (e.result != 'W' && e.result != 'L') continue;
            out.add(0, e.result == 'W');
            if (out.size() == LAST) break;
        }
        boolean[] a = new boolean[out.size()];
        for (int i = 0; i < a.length; i++) a[i] = out.get(i);
        return a;
    }

    /** The lead pair you win most with, among those led at least MIN times; more battles settle a tie. */
    static Ledger.Pair bestLead(Ledger.Report r) {
        Ledger.Pair best = null;
        for (Ledger.Pair p : r.leads)
            if (p.wl.n >= MIN && (best == null || p.wl.pct() > best.wl.pct() || (p.wl.pct() == best.wl.pct() && p.wl.n > best.wl.n))) best = p;
        return best;
    }

    /**
     * The opposing Pokémon you win least against, counted over the battles it was brought to (being on their
     * team at preview is not enough), among those brought at least MIN times; more battles settle a tie. Only
     * one you do worse against than you do overall counts: otherwise nothing is "tough".
     */
    static Ledger.Mon toughest(Ledger.Report r) {
        Ledger.Mon worst = null;
        for (Ledger.Mon m : r.foes)
            if (m.brought.n >= MIN && m.brought.pct() < r.all.pct() && (worst == null || m.brought.pct() < worst.brought.pct() || (m.brought.pct() == worst.brought.pct() && m.brought.n > worst.brought.n))) worst = m;
        return worst;
    }

    /**
     * Reports' "Toughest" order: the same measure as toughest(), so the list opens with the Pokémon the
     * summary named. Lowest win rate when brought first, among those brought at least MIN times.
     */
    static List<Ledger.Mon> toughestOrder(List<Ledger.Mon> foes) {
        List<Ledger.Mon> out = new java.util.ArrayList<>();
        for (Ledger.Mon m : foes) if (m.brought.n >= MIN) out.add(m);
        out.sort((x, y) -> x.brought.pct() != y.brought.pct() ? x.brought.pct() - y.brought.pct() : y.brought.n - x.brought.n);
        return out;
    }

    /**
     * The Pokémon you leave at home most: on your team in at least MIN battles and brought to the fewest of
     * them, by share. Null when everything on the team always comes, or nothing has MIN battles.
     */
    static Ledger.Mon leftHome(Ledger.Report r) {
        Ledger.Mon most = null;
        for (Ledger.Mon m : r.mine) {
            if (m.team.n < MIN || m.brought.n >= m.team.n) continue;
            if (most == null || (long) m.brought.n * most.team.n < (long) most.brought.n * m.team.n) most = m;
        }
        return most;
    }

    /** Your graded calls since a time, Study's left out as on the scorecard: {right, graded}. */
    static int[] calls(List<String[]> rows, long since) {
        int right = 0, n = 0;
        for (String[] r : rows) {
            if (r.length < 7) continue;
            String k = r[2];
            if (!(k.equals(Train.K_DMG) || k.equals(Train.K_PLAY) || k.equals(Train.K_ORDER) || k.equals(Train.K_LIVE) || k.equals(Train.K_LEAD))) continue;
            if (r.length > 9 && r[9].equals("0")) continue;
            try { if (Long.parseLong(r[0]) < since) continue; } catch (NumberFormatException e) { continue; }
            if (r[6].equals("right")) { right++; n++; } else if (r[6].equals("wrong")) n++;
        }
        return new int[]{right, n};
    }

    /** History draws this many battles at most. */
    static final int LISTED = 150;

    /** A battle that waits for review: a loss with no reason given, or starred turns whose replay hasn't been opened since. */
    static boolean review(History.E e) {
        return (e.result == 'L' && e.why.isEmpty()) || (e.stars > 0 && !e.starSeen);
    }

    /** How many battles wait for review in a format ("" = all), however old: what History's "To review" list holds. */
    static int toReview(List<History.E> all, String format) {
        int n = 0;
        for (History.E e : all) if ((format.isEmpty() || e.format.equals(format)) && review(e)) n++;
        return n;
    }

    /** A rate from 5 to 9 battles is an early result and says so; from 10 up it needs no label. */
    static String sample(int n) {
        return n < MIN ? "" : n < 10 ? "early · " + n + " games" : "";
    }

    /** The rating in a format now, and how it moved over its newest battles. */
    static final class Elo {
        String format = "", name = "";
        int now, change, over; // over: the battles the change is taken across; 0 = no change to show
    }

    /**
     * The format of the newest battle that has a rating, its rating then, and the change over that format's
     * newest battles (20 at most): the server's own per-battle figures when every one of them is known, else
     * the newest rating less the oldest in the stretch. Null when no battle has a rating.
     */
    static Elo elo(List<History.E> all) {
        Elo out = null;
        List<History.E> run = new ArrayList<>();
        for (History.E e : all) {
            if (e.elo < 0) continue;
            if (out == null) { out = new Elo(); out.format = e.format; out.name = e.formatName; out.now = e.elo; }
            if (!e.format.equals(out.format)) continue;
            run.add(e);
            if (run.size() == LAST) break;
        }
        if (out == null) return null;
        boolean deltas = true;
        int sum = 0;
        for (History.E e : run) { if (e.delta == History.E.NO_DELTA) deltas = false; else sum += e.delta; }
        if (deltas) { out.change = sum; out.over = run.size(); }
        else if (run.size() > 1) { out.change = out.now - run.get(run.size() - 1).elo; out.over = run.size() - 1; }
        return out;
    }
}
