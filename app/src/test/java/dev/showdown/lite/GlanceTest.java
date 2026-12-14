package dev.showdown.lite;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The "At a glance" figures. Lists are newest first. */
public class GlanceTest {
    static History.E e(char result, String fmt, int elo, int delta) {
        History.E x = new History.E();
        x.result = result; x.format = fmt; x.formatName = fmt.toUpperCase(); x.elo = elo; x.delta = delta;
        return x;
    }

    static History.E led(char result, String leads, String theirs) {
        History.E x = e(result, "f", -1, History.E.NO_DELTA);
        x.mine = "A,B,C,D"; x.myLeads = leads; x.theirs = theirs; x.oppBrought = theirs;
        return x;
    }

    @Test public void lastTwentyOldestFirstWithoutTies() {
        List<History.E> l = new ArrayList<>();
        l.add(e('W', "f", -1, 0)); l.add(e('T', "f", -1, 0)); l.add(e('L', "f", -1, 0));
        assertArrayEquals(new boolean[]{false, true}, Glance.last(l));
        for (int i = 0; i < 30; i++) l.add(e('L', "f", -1, 0));
        boolean[] a = Glance.last(l);
        assertEquals(20, a.length);
        assertEquals(true, a[19]); // the newest is last
        assertEquals(0, Glance.last(new ArrayList<>()).length);
    }

    @Test public void bestLeadNeedsFiveBattles() {
        List<History.E> l = new ArrayList<>();
        for (int i = 0; i < 4; i++) l.add(led('W', "A,B", "X"));            // 4 of 4: too few
        for (int i = 0; i < 6; i++) l.add(led(i < 4 ? 'W' : 'L', "C,D", "X")); // 4 of 6
        for (int i = 0; i < 5; i++) l.add(led(i < 2 ? 'W' : 'L', "A,C", "X")); // 2 of 5
        Ledger.Pair p = Glance.bestLead(Ledger.report(l));
        assertEquals("C", p.a);
        assertEquals("D", p.b);
        assertEquals(67, p.wl.pct());
        assertNull(Glance.bestLead(Ledger.report(l.subList(0, 4))));
    }

    @Test public void toughestIsTheLowestRateWithEnoughBattles() {
        List<History.E> l = new ArrayList<>();
        for (int i = 0; i < 3; i++) l.add(led('L', "A,B", "Rare"));              // 0 of 3: too few
        for (int i = 0; i < 8; i++) l.add(led(i < 2 ? 'W' : 'L', "A,B", "Torkoal,Common"));
        for (int i = 0; i < 8; i++) l.add(led('W', "A,B", "Common"));
        Ledger.Mon m = Glance.toughest(Ledger.report(l));
        assertEquals("Torkoal", m.name);
        assertEquals(25, m.brought.pct());
        assertEquals(8, m.brought.n);
        // on their team eight times and never brought: it was not what you lost to
        List<History.E> shown = new ArrayList<>();
        for (int i = 0; i < 8; i++) { History.E x = led(i < 2 ? 'W' : 'L', "A,B", "Bench,Common"); x.oppBrought = "Common"; shown.add(x); }
        for (int i = 0; i < 8; i++) shown.add(led('W', "A,B", "Other"));
        assertEquals("Common", Glance.toughest(Ledger.report(shown)).name);
        // a Pokémon you beat as often as everything else is not "tough"
        List<History.E> even = new ArrayList<>();
        for (int i = 0; i < 9; i++) even.add(led(i < 6 ? 'W' : 'L', "A,B", "Common"));
        assertNull(Glance.toughest(Ledger.report(even)));
    }

    /** Reports' "Toughest" list opens with the Pokémon the summary names, whatever its rate when merely on their team. */
    @Test public void toughestListStartsWithTheToughestNamed() {
        List<History.E> l = new ArrayList<>();
        // Bench: on their team in 16 battles (9 won), brought to 5 of them (1 won)
        for (int i = 0; i < 5; i++) l.add(led(i < 1 ? 'W' : 'L', "A,B", "Bench,Filler"));
        for (int i = 0; i < 11; i++) { History.E x = led(i < 8 ? 'W' : 'L', "A,B", "Bench,Filler"); x.oppBrought = "Filler"; l.add(x); }
        // Steady: always brought, 3 of 8 won: worse than Bench "on team", better when brought
        for (int i = 0; i < 8; i++) l.add(led(i < 3 ? 'W' : 'L', "A,B", "Steady"));
        for (int i = 0; i < 3; i++) l.add(led('L', "A,B", "Rare")); // too few
        Ledger.Report r = Ledger.report(l);
        List<Ledger.Mon> order = Glance.toughestOrder(r.foes);
        assertEquals("Bench", Glance.toughest(r).name);
        assertEquals("Bench", order.get(0).name);
        for (Ledger.Mon m : order) assertTrue(m.name, m.brought.n >= Glance.MIN);
        for (int i = 1; i < order.size(); i++) assertTrue(order.get(i - 1).brought.pct() <= order.get(i).brought.pct());
    }

    @Test public void callsCountGradedOnesOfTheWeekOutsideStudy() {
        List<String[]> rows = Arrays.asList(
                new String[]{"1000", "f", "dmg", "s", "c", "a", "right", "", "", "1"},
                new String[]{"1000", "f", "play", "s", "c", "a", "wrong", "", "", "1"},
                new String[]{"1000", "f", "order", "s", "c", "a", "aside", "", "", "1"}, // set aside: not graded
                new String[]{"1000", "f", "dmg", "s", "c", "a", "right", "", "", "0"},   // made in Study
                new String[]{"10", "f", "dmg", "s", "c", "a", "right", "", "", "1"},      // too old
                new String[]{"1000", "f", "look", "s", "c", "a", "right"},                // a look-up, not a call
                new String[]{"1000", "f", "lead", "s", "c", "a", "right"});               // an old row with no mode
        assertArrayEquals(new int[]{2, 3}, Glance.calls(rows, 500));
    }

    @Test public void toReviewMatchesTheHistoryFilter() {
        History.E lostNoWhy = e('L', "a", -1, 0), lostWhy = e('L', "a", -1, 0), starred = e('W', "b", -1, 0), seen = e('W', "a", -1, 0);
        lostWhy.why = "lead";
        starred.stars = 2;
        seen.stars = 1; seen.starSeen = true;
        List<History.E> l = Arrays.asList(lostNoWhy, lostWhy, starred, seen);
        assertEquals(2, Glance.toReview(l, ""));
        assertEquals(1, Glance.toReview(l, "a"));
        assertEquals(1, Glance.toReview(l, "b"));
        // however old: every battle that waits counts
        List<History.E> many = new ArrayList<>();
        for (int i = 0; i < 200; i++) many.add(e('L', "a", -1, 0));
        assertEquals(200, Glance.toReview(many, ""));
    }

    @Test public void smallSamplesSaySo() {
        assertEquals("", Glance.sample(4));
        assertEquals("early · 5 games", Glance.sample(5));
        assertEquals("early · 9 games", Glance.sample(9));
        assertEquals("", Glance.sample(10));
    }

    @Test public void eloFollowsTheFormatPlayedLast() {
        List<History.E> l = Arrays.asList(e('W', "x", -1, History.E.NO_DELTA), e('W', "md", 1211, 11), e('L', "mc", 1500, -9), e('W', "md", 1200, 14), e('L', "md", 1186, -12));
        Glance.Elo el = Glance.elo(l);
        assertEquals("md", el.format);
        assertEquals("MD", el.name);
        assertEquals(1211, el.now);
        assertEquals(13, el.change);
        assertEquals(3, el.over);
    }

    @Test public void eloFallsBackToTheRatingsWhenAChangeIsUnknown() {
        List<History.E> l = Arrays.asList(e('W', "md", 1211, 11), e('W', "md", 1200, History.E.NO_DELTA), e('L', "md", 1186, -12));
        Glance.Elo el = Glance.elo(l);
        assertEquals(25, el.change);
        assertEquals(2, el.over);
        Glance.Elo one = Glance.elo(Arrays.asList(e('W', "md", 1211, History.E.NO_DELTA)));
        assertEquals(1211, one.now);
        assertEquals(0, one.over);
        assertNull(Glance.elo(Arrays.asList(e('W', "md", -1, 0))));
    }
}
