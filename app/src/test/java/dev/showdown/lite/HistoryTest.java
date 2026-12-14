package dev.showdown.lite;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

public class HistoryTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private FakePrefs p;
    private File file;

    @Before public void start() throws Exception {
        p = new FakePrefs();
        file = new File(tmp.getRoot(), "history.jsonl");
        History.useFile(file);
    }

    private static History.E battle(int n) {
        History.E e = new History.E();
        e.time = 1765000000000L + n;
        e.room = "battle-gen9championsvgc2026regmd-" + n;
        e.format = "gen9championsvgc2026regmd";
        e.opp = "Opponent " + n;
        e.result = n % 2 == 0 ? 'W' : 'L';
        e.mine = "Pelipper,Archaludon";
        e.turns = n;
        return e;
    }

    private List<String> lines() throws Exception {
        History.flush();
        return Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
    }

    @Test public void aBattleRoundTripsThroughItsLine() throws Exception {
        History.E e = battle(7);
        e.note = "led wrong";
        e.keyTurn = 4;
        e.stars = 2;
        e.teamId = "abc1234567";
        e.delta = -12;
        e.setWon = 'L';
        History.E b = History.E.from(new JSONObject(e.json().toString()));
        assertEquals(e.json().toString(), b.json().toString());
        assertEquals("led wrong", b.note);
        assertEquals(4, b.keyTurn);
        assertEquals(-12, b.delta);
        assertEquals('L', b.setWon);
    }

    @Test public void addedBattlesAreInTheFileOldestFirstAndOnce() throws Exception {
        for (int i = 1; i <= 3; i++) History.add(p, battle(i));
        History.add(p, battle(2)); // the same room again
        List<String> l = lines();
        assertEquals(3, l.size());
        for (int i = 0; i < 3; i++) assertEquals("Opponent " + (i + 1), new JSONObject(l.get(i)).getString("o"));
        assertEquals("Opponent 3", History.all(p).get(0).opp); // newest first in memory
    }

    /** A change saved many times in a row ends with the last state in the file, and nothing lost. */
    @Test public void repeatedSavesEndWithTheLastState() throws Exception {
        for (int i = 1; i <= 200; i++) History.add(p, battle(i));
        for (int k = 1; k <= 50; k++) {
            History.find(p, "battle-gen9championsvgc2026regmd-200").stars = k;
            History.save(p, History.all(p));
        }
        History.add(p, battle(201)); // an append right behind the rewrites
        List<String> l = lines();
        assertEquals(201, l.size());
        assertEquals(50, new JSONObject(l.get(199)).getInt("st"));
        assertEquals("Opponent 201", new JSONObject(l.get(200)).getString("o"));
    }

    @Test public void theFileIsReadBackTheSame() throws Exception {
        for (int i = 1; i <= 20; i++) History.add(p, battle(i));
        History.all(p).get(3).note = "a note";
        History.save(p, History.all(p));
        List<String> before = lines();
        History.useFile(file); // as after a restart
        assertEquals(20, History.count(p));
        History.save(p, History.all(p));
        assertEquals(before, lines());
        assertTrue(before.get(16).contains("a note"));
    }

    @Test public void clearingEmptiesTheFile() throws Exception {
        for (int i = 1; i <= 5; i++) History.add(p, battle(i));
        History.save(p, new java.util.ArrayList<>());
        assertEquals(0, lines().size());
        assertEquals(0, History.count(p));
    }
}
