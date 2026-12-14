package dev.showdown.lite;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Switching, fainting, forced switches and a battle read again after a reconnect, on a log written by hand
 * in the server's format (battles/switch-faint-win.txt). Each test stops the log where its question is.
 */
public class BattleFlowTest {
    static final String ROOM = "battle-gen9championsvgc2026regmd-2";

    static String[] all() throws Exception { return BattleFixtureTest.lines("switch-faint-win.txt"); }

    /** The log up to and including the first line that starts with this. */
    static String[] upTo(String start) throws Exception {
        String[] l = all();
        for (int i = 0; i < l.length; i++) if (l[i].startsWith(start)) return Arrays.copyOf(l, i + 1);
        throw new AssertionError("no line " + start);
    }

    static Battle play(String[] lines, String me) {
        Battle b = new Battle(ROOM);
        b.myName = me;
        b.feed(lines, 0, (t, k) -> { });
        return b;
    }

    /** Everything the screen reads off the battle, as one string, so two battles can be compared. */
    static String state(Battle b) {
        StringBuilder sb = new StringBuilder();
        sb.append(b.turn).append(b.started).append(b.ended).append(b.winner).append(b.weather).append(b.field);
        for (Battle.Side s : new Battle.Side[]{b.p1, b.p2}) {
            sb.append('|').append(s.name).append(s.conditions).append(s.leads).append(s.fainted());
            for (Battle.Mon m : s.active) sb.append('/').append(m == null ? "-" : m.species);
            for (Battle.Mon m : s.team.values())
                sb.append(';').append(m.species).append(m.hp).append('/').append(m.maxhp).append(m.status).append(m.fainted)
                        .append(m.boosts).append(m.used).append(m.seen).append(m.shown).append(m.acted).append(m.lastMove);
        }
        return sb.toString();
    }

    @Test public void leadsAndEntryAbilities() throws Exception {
        Battle b = play(upTo("|turn|1"), "Alder");
        assertEquals(Arrays.asList("Incineroar", "Whimsicott"), b.p1.leads);
        assertEquals(Arrays.asList("Garchomp", "Milotic"), b.p2.leads);
        assertEquals(Integer.valueOf(-1), b.p2.active[0].boosts.get("atk"));
        assertEquals(Integer.valueOf(2), b.p2.active[1].boosts.get("spa"));
        assertEquals("Intimidate", b.p1.active[0].ability);
        assertEquals("Competitive", b.p2.active[1].ability);
    }

    /** Your own side reads the exact HP of a split line; the other side reads the percentage. */
    @Test public void splitLinesGiveTheOwnerExactHp() throws Exception {
        Battle mine = play(upTo("|cant|p2a"), "Bianca"), theirs = play(upTo("|cant|p2a"), "Alder");
        assertEquals(160, mine.p2.active[0].hp);
        assertEquals(183, mine.p2.active[0].maxhp);
        assertEquals(88, theirs.p2.active[0].hp);
        assertEquals(100, theirs.p2.active[0].maxhp);
    }

    @Test public void movesAreRememberedAndSideConditionsStart() throws Exception {
        Battle b = play(upTo("|turn|2"), "Alder");
        assertTrue(b.p1.active[0].used.contains("Fake Out"));
        assertTrue(b.p1.active[0].acted);
        assertEquals("Muddy Water", b.p2.active[1].lastMove);
        assertTrue(b.p2.active[0].acted); // a flinch still spends its first turn
        assertEquals(Arrays.asList("Tailwind"), b.p1.conditions);
        assertEquals(22, b.p1.active[0].hp);
        assertEquals(Integer.valueOf(-1), b.p1.active[1].boosts.get("accuracy"));
    }

    @Test public void switchingOutClearsBoostsAndKeepsDamage() throws Exception {
        Battle b = play(upTo("|switch|p1b: Amoonguss"), "Alder");
        Battle.Mon whims = b.p1.team.get("Whimsicott"), amoo = b.p1.active[1];
        assertEquals("Amoonguss", amoo.species);
        assertTrue(whims.boosts.isEmpty());
        assertEquals(61, whims.hp);
        assertTrue(whims.seen);
        assertFalse(amoo.acted);
        assertNull(amoo.lastMove);
        assertEquals(1, amoo.shown);
    }

    @Test public void faintThenForcedSwitchIntoTheSameSlot() throws Exception {
        Battle b = play(upTo("|faint|p1a"), "Alder");
        Battle.Mon inc = b.p1.active[0];
        assertTrue(inc.fainted);
        assertEquals(0, inc.hp);
        assertEquals(1, b.p1.fainted());
        assertEquals(0, b.p2.fainted());

        b = play(upTo("|turn|3"), "Alder");
        assertEquals("Dragonite", b.p1.active[0].species);
        assertTrue(b.p1.team.get("Incineroar").fainted);
        assertEquals("brn", b.p1.active[1].status);
        assertEquals(66, b.p1.active[1].hp);
        assertEquals(Arrays.asList("Incineroar", "Whimsicott"), b.p1.leads); // leads are the turn 1 pair, whatever comes later
    }

    @Test public void dragAndAllySwitch() throws Exception {
        Battle b = play(upTo("|turn|4"), "Alder");
        // Dragon Tail dragged Sylveon into Milotic's slot; Ally Switch then swapped the two slots.
        assertEquals("Sylveon", b.p2.active[0].species);
        assertEquals("Garchomp", b.p2.active[1].species);
        assertEquals("slp", b.p2.active[1].status);
        Battle.Mon milo = b.p2.team.get("Milotic");
        assertEquals(75, milo.hp);
        assertTrue(milo.boosts.isEmpty());
        assertEquals("RainDance", b.weather);
        assertEquals(3, b.p2.team.size());
    }

    @Test public void theEnd() throws Exception {
        List<String> log = new ArrayList<>();
        Battle b = new Battle(ROOM);
        b.myName = "Alder";
        b.feed(all(), 0, (t, k) -> log.add(t));
        assertTrue(b.ended);
        assertEquals("Alder", b.winner);
        assertTrue(b.p1.conditions.isEmpty());
        assertEquals(4, b.turn);
        assertTrue(log.contains("Alder won the battle!"));
        assertTrue(log.contains("Incineroar fainted!"));
        assertTrue(log.contains("Bianca sent out Sylveon!"));
    }

    /**
     * A reconnect: the server sends the whole log again and a new battle reads it. Wherever the first read
     * stopped, reading the rest lands in the same place, and so does a fresh read of everything.
     */
    @Test public void readingInTwoPartsMatchesAtEverySplit() throws Exception {
        String[] l = all();
        String whole = state(play(l, "Alder"));
        for (int cut = 1; cut < l.length; cut++) {
            // a split's three lines arrive together
            if (l[cut - 1].startsWith("|split|") || (cut > 1 && l[cut - 2].startsWith("|split|"))) continue;
            Battle b = new Battle(ROOM);
            b.myName = "Alder";
            b.feed(Arrays.copyOf(l, cut), 0, (t, k) -> { });
            b.feed(l, cut, (t, k) -> { });
            assertEquals("cut at line " + cut, whole, state(b));
        }
        assertEquals(whole, state(play(l, "Alder")));
    }

    @Test public void theSameMonIsOneObjectAcrossSwitches() throws Exception {
        Battle b = play(upTo("|turn|1"), "Alder");
        Battle.Mon first = b.p1.active[1];
        b = play(all(), "Alder");
        assertSame(b.p1.team.get("Whimsicott"), b.p1.mon("Whimsicott"));
        assertEquals(first.species, b.p1.team.get("Whimsicott").species);
        assertEquals(4, b.p1.team.size()); // Incineroar, Whimsicott, Amoonguss, Dragonite
    }
}
