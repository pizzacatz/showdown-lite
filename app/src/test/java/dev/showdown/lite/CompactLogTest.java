package dev.showdown.lite;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Where a replay's notes go in the compact log: before the turn's own line, after the end of the one above. */
public class CompactLogTest {
    private static String last(String t) { return t.substring(CompactLog.lastLine(t, 0, t.length())); }

    @Test public void theLastLineStartsAfterTheLineAbove() {
        assertEquals("Turn 2", last("\nTurn 2"));                       // the break that closes the line above
        assertEquals("Turn 2", last("   Pelipper −20%\nTurn 2"));       // a spread move's results, still to come
        assertEquals("Turn 2", last("Turn 2"));                         // the line above was closed already
        assertEquals("Alder won the battle!\n", last("\nAlder won the battle!\n"));
        assertEquals("", last(""));
    }
}
