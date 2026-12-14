package dev.showdown.lite;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Real battle logs (src/test/resources/battles, player names changed) fed through the battle parser.
 * When a battle goes wrong in the app, save its log here and assert what should have happened.
 */
public class BattleFixtureTest {
    static String[] lines(String name) throws Exception {
        try (InputStream in = BattleFixtureTest.class.getResourceAsStream("/battles/" + name)) {
            assertNotNull(name, in);
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) bo.write(buf, 0, n);
            return bo.toString(StandardCharsets.UTF_8.name()).split("\n");
        }
    }

    static Battle play(String name, String myName, List<String> log) throws Exception {
        Battle b = new Battle("battle-gen9championsvgc2026regmd-1");
        b.myName = myName;
        b.feed(lines(name), 0, (text, kind) -> log.add(text));
        return b;
    }

    @Test public void doublesOpeningWithRain() throws Exception {
        List<String> log = new ArrayList<>();
        Battle b = play("ability-type-change.txt", "Bianca", log);
        assertEquals(2, b.activeCount);
        assertTrue(b.started);
        assertTrue(b.rated);
        assertEquals("gen9championsvgc2026regmd", b.formatId());
        assertEquals("Alder", b.p1.name);
        assertEquals("Bianca", b.p2.name);
        assertEquals(6, b.p1.preview.size());
        assertEquals(4, b.p1.teamSize);
        assertEquals("Pelipper", b.p1.active[0].species);
        assertEquals("Latios", b.p1.active[1].species);
        assertEquals("Primarina", b.p2.active[0].species);
        assertEquals("Sylveon", b.p2.active[1].species);
        assertEquals(java.util.Arrays.asList("Pelipper", "Latios"), b.p1.leads);
        assertEquals("RainDance", b.weather);
        assertEquals("Drizzle", b.p1.active[0].ability);
        assertEquals(1, b.turn);
        assertEquals(6, b.p1.sheet.size()); // the open team sheet
        assertTrue(!log.isEmpty());
    }

    /** Feeding the same log in two halves ends in the same place as feeding it whole (a reconnect mid-battle). */
    @Test public void feedingInPartsIsTheSame() throws Exception {
        String[] all = lines("ability-type-change.txt");
        Battle whole = new Battle("battle-gen9championsvgc2026regmd-1"), parts = new Battle("battle-gen9championsvgc2026regmd-1");
        whole.feed(all, 0, (t, k) -> { });
        int half = all.length / 2;
        parts.feed(java.util.Arrays.copyOf(all, half), 0, (t, k) -> { });
        parts.feed(all, half, (t, k) -> { });
        assertEquals(whole.turn, parts.turn);
        assertEquals(whole.weather, parts.weather);
        for (int i = 0; i < 2; i++) {
            assertEquals(whole.p1.active[i].species, parts.p1.active[i].species);
            assertEquals(whole.p2.active[i].hp, parts.p2.active[i].hp);
        }
    }
}
