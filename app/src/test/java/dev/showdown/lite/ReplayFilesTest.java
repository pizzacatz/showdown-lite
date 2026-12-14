package dev.showdown.lite;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The saved replay file: what goes into it, and reading an old one whose opening was saved twice. */
public class ReplayFilesTest {
    @Test public void aLogSavedOnceIsLeftAlone() throws Exception {
        List<String> l = Arrays.asList(BattleFixtureTest.lines("switch-faint-win.txt"));
        assertSame(l, ReplayFiles.whole(l));
    }

    @Test public void anOpeningSavedTwiceIsReadOnce() throws Exception {
        List<String> once = Arrays.asList(BattleFixtureTest.lines("switch-faint-win.txt"));
        int turn2 = once.indexOf("|turn|2"), game = once.indexOf("|gametype|doubles");
        // the server sent the log again after a reconnect on turn 2, and both copies were kept
        List<String> twice = new ArrayList<>(once.subList(0, turn2 + 1));
        twice.addAll(once.subList(game, once.size()));
        List<String> read = ReplayFiles.whole(twice);
        assertEquals(once.subList(game, once.size()), read);
        Ledger.Scan sc = Ledger.scan(twice);
        assertEquals(Integer.valueOf(1), sc.moves[0].get("Incineroar").get("Fake Out")); // not counted twice
    }

    @Test public void theFileKeepsYourSideOfSplitLinesAndDropsPrivateOnes() throws Exception {
        List<String> raw = new ArrayList<>(Arrays.asList(BattleFixtureTest.lines("switch-faint-win.txt")));
        raw.add(5, "|request|{\"side\":{\"id\":\"p2\"}}");
        raw.add("|sentchoice|move 1");
        Battle b = new Battle("battle-gen9championsvgc2026regmd-2");
        b.myName = "Bianca";
        b.feed(raw.toArray(new String[0]), 0, (t, k) -> { });
        String html = ReplayFiles.html(b, raw);
        assertTrue(html.contains("<title>[Gen 9 Champions] VGC 2026 Reg M-D replay: Alder vs. Bianca</title>"));
        assertTrue(html.contains("name=\"replayid\" value=\"gen9championsvgc2026regmd-2\""));
        assertTrue(html.contains("|switch|p2a: Garchomp|Garchomp, L50, M|183\\/183")); // exact HP: Bianca's own side
        assertFalse(html.contains("|switch|p2a: Garchomp|Garchomp, L50, M|100\\/100"));
        assertFalse(html.contains("|split|"));
        assertFalse(html.contains("|request|"));
        assertFalse(html.contains("|sentchoice|"));
        assertFalse(html.contains("|init|"));
        assertTrue(html.contains("|win|Alder"));
    }

    @Test public void fileNamesHaveNoCharactersAFolderRefuses() {
        Battle b = new Battle("battle-gen9championsvgc2026regmd-2");
        b.format = "[Gen 9 Champions] VGC 2026 Reg M-D";
        b.p1.name = "Al/der?";
        b.p2.name = "Bi:an*ca";
        String n = ReplayFiles.fileName(b);
        assertTrue(n, n.endsWith(" - Al der vs Bi an ca.html"));
        assertFalse(n, n.matches(".*[\\\\/:*?\"<>|\\[\\]].*"));
    }
}
