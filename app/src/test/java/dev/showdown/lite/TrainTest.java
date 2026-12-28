package dev.showdown.lite;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** The training notes under "Turn N, looking back": which move they used, and where a line names a move. */
public class TrainTest {
    private static String play(String call, String... lines) {
        Train t = new Train();
        t.line("|turn|3");
        Train.Call c = new Train.Call();
        c.kind = Train.K_PLAY; c.slot = "p2a"; c.label = "Ninetales-Alola"; c.call = call;
        t.pending.add(c);
        for (String l : lines) t.line(l);
        t.line("|turn|4");
        return Train.text(c);
    }

    private static String move(String line) {
        int[] r = Train.moveIn(line);
        return r == null ? null : line.substring(r[0], r[1]);
    }

    @Test public void theirPlayNamesTheMove() {
        String blizzard = "|move|p2a: Ninetales|Blizzard|p1a: Incineroar|[spread] p1a,p1b";
        assertEquals("✓ Ninetales-Alola · Move Blizzard", play("Move", blizzard));
        assertEquals("✗ Ninetales-Alola · Protect · was Move Blizzard", play("Protect", blizzard));
        assertEquals("✓ Ninetales-Alola · Protect", play("Protect", "|move|p2a: Ninetales|Protect|p2a: Ninetales"));
        assertEquals("✗ Ninetales-Alola · Move · was Protect Detect", play("Move", "|move|p2a: Ninetales|Detect|p2a: Ninetales"));
    }

    @Test public void aSwitchOrNoActionNamesNone() {
        // the one that came in for a switch, then a move from the other slot
        assertEquals("✗ Ninetales-Alola · Move · was Switch", play("Move", "|switch|p2a: Torkoal|Torkoal, L50|100/100", "|move|p2b: Amoonguss|Spore|p1a: Incineroar"));
        assertEquals("– Ninetales-Alola · Move · not put to the test", play("Move", "|cant|p2a: Ninetales|flinch"));
    }

    @Test public void findsTheMoveInALine() {
        assertEquals("Blizzard", move("✓ Ninetales-Alola · Move Blizzard"));
        assertEquals("Heat Wave", move("Turn 2 · ✗ Torkoal · Switch · was Move Heat Wave"));
        assertEquals("Iron Head", move("✓ Iron Head → Oranguru · Less · estimate 27–32%"));
        assertEquals("Iron Head", move("roll Iron Head → Oranguru · KO · was Half+ · estimate 90–105%"));
        assertEquals("Fake Out", move("Learned: Incineroar can no longer use Fake Out"));
        assertEquals("Protect", move("Learned: Amoonguss used Protect again: it works 1 time in 3"));
        assertNull(move("✓ Ninetales-Alola · Move")); // a battle from before moves were named
        assertNull(move("✗ Ninetales-Alola · Move · was Switch"));
        assertNull(move("Turn 3, looking back:"));
        assertNull(move("★ Note: Iron Head → Oranguru was the play"));
    }
}
