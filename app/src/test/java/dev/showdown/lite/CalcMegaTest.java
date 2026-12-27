package dev.showdown.lite;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;

/** Mega Evolve switched on for the turn: which Mega a stone gives, its stats, and what its ability brings to the field. */
public class CalcMegaTest {
    private static Object oldStones, oldMons;

    private static Field dex(String name) throws Exception { Field f = Dex.class.getDeclaredField(name); f.setAccessible(true); return f; }

    private static java.util.List<String> asset(String name) throws Exception {
        File f = new File("src/main/assets/" + name);
        if (!f.isFile()) f = new File("app/src/main/assets/" + name);
        return Files.readAllLines(f.toPath(), StandardCharsets.UTF_8);
    }

    /** The app's own stones and species, without Android's asset loader. */
    @BeforeClass public static void load() throws Exception {
        HashMap<String, String> stones = new HashMap<>();
        for (String l : asset("items.tsv")) { String[] f = l.split("\t"); if (f.length > 3 && !f[3].isEmpty()) stones.put(f[0], f[3]); }
        HashMap<String, Dex.Mon> mons = new HashMap<>();
        for (String l : asset("species.tsv")) {
            String[] f = l.split("\t", -1);
            Dex.Mon m = new Dex.Mon();
            m.id = f[0]; m.name = f[1];
            String[] b = f[2].split(",");
            for (int i = 0; i < 6; i++) m.base[i] = Integer.parseInt(b[i]);
            m.abilities = f[3].split("\\|");
            mons.put(m.id, m);
        }
        oldStones = dex("megaStoneFor").get(null);
        oldMons = dex("monById").get(null);
        dex("megaStoneFor").set(null, stones);
        dex("monById").set(null, mons);
    }

    @AfterClass public static void restore() throws Exception {
        dex("megaStoneFor").set(null, oldStones);
        dex("monById").set(null, oldMons);
    }

    private static String form(String species, String stone) { Dex.Mon m = Dex.megaForm(species, stone); return m == null ? null : m.name; }

    @Test public void aStoneFindsItsMega() {
        assertEquals("Charizard-Mega-X", form("Charizard", "charizarditex"));
        assertEquals("Charizard-Mega-Y", form("Charizard", "charizarditey"));
        assertEquals("Garchomp-Mega", form("Garchomp", "garchompite"));
        assertEquals("Garchomp-Mega-Z", form("Garchomp", "garchompitez"));
        assertNull(form("Garchomp", "charizarditex"));
        assertNull(form("Garchomp", ""));
    }

    @Test public void alsoWhenTheMegaIsNotNamedAfterThePokemon() {
        assertEquals("Floette-Mega", form("Floette-Eternal", "floettite"));
        assertEquals("Greninja-Mega", form("Greninja", "greninjite"));
        assertEquals("Greninja-Mega", form("Greninja-Bond", "greninjite"));
        assertEquals("Meowstic-M-Mega", form("Meowstic", "meowsticite"));
        assertEquals("Meowstic-F-Mega", form("Meowstic-F", "meowsticite"));
        assertEquals("Tatsugiri-Curly-Mega", form("Tatsugiri", "tatsugirinite"));
        assertEquals("Tatsugiri-Stretchy-Mega", form("Tatsugiri-Stretchy", "tatsugirinite"));
    }

    private static Calc.Poke mega(String species, String stone, int spa) {
        Calc.Poke p = new Calc.Poke();
        p.species = species; p.item = stone; p.level = 50;
        p.stats[3] = spa;
        return Calc.asMega(p);
    }

    @Test public void theMegasStatsAndAbilityAreUsed() {
        Calc.Poke f = mega("Floette-Eternal", "floettite", 177);
        assertEquals("Floette-Mega", f.species);
        assertEquals("fairyaura", f.ability);
        assertEquals(207, f.stats[3]);
        assertEquals(211, mega("Charizard", "charizarditey", 161).stats[3]);
    }

    @Test public void itsAbilityIsOnTheField() {
        assertEquals("sun", Calc.megaField(new Calc.Field(), mega("Charizard", "charizarditey", 161)).weather);
        assertEquals("", Calc.megaField(new Calc.Field(), mega("Charizard", "charizarditex", 161)).weather);
        assertTrue(Calc.megaField(new Calc.Field(), mega("Floette-Eternal", "floettite", 177)).fairyAura);
        Calc.Field rain = new Calc.Field();
        rain.weather = "rain";
        assertEquals("sand", Calc.megaField(rain, mega("Tyranitar", "tyranitarite", 100)).weather);
    }
}
