package dev.showdown.lite;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** The type a move really has when a given Pokémon uses it (0.81.1: Hyper Voice with Liquid Voice read "Normal"). */
public class CalcMoveTypeTest {
    private static Calc.Poke with(String ability) { Calc.Poke p = new Calc.Poke(); p.ability = ability; p.types = new String[]{"Normal"}; return p; }

    private static Dex.Move move(String type, String flags) { Dex.Move m = new Dex.Move(); m.type = type; m.cat = 'S'; m.bp = 90; m.flags = flags; return m; }

    private static final Dex.Move HYPER_VOICE = move("Normal", "d"), RETURN = move("Normal", "c"), MOONBLAST = move("Fairy", "");

    private static String type(String ability, String id, Dex.Move m) { return Calc.moveType(with(ability), id, m, new Calc.Field()); }

    @Test public void liquidVoiceMakesSoundMovesWater() {
        assertEquals("Water", type("liquidvoice", "hypervoice", HYPER_VOICE));
        assertEquals("Normal", type("liquidvoice", "return", RETURN));
        assertEquals("Fairy", type("liquidvoice", "moonblast", MOONBLAST));
    }

    @Test public void ateAbilitiesChangeNormalMovesOnly() {
        assertEquals("Fairy", type("pixilate", "hypervoice", HYPER_VOICE));
        assertEquals("Flying", type("aerilate", "hypervoice", HYPER_VOICE));
        assertEquals("Ice", type("refrigerate", "return", RETURN));
        assertEquals("Electric", type("galvanize", "return", RETURN));
        assertEquals("Dragon", type("dragonize", "return", RETURN));
        assertEquals("Fairy", type("aerilate", "moonblast", MOONBLAST));
    }

    @Test public void normalizeAndNoAbility() {
        assertEquals("Normal", type("normalize", "moonblast", MOONBLAST));
        assertEquals("Normal", type("", "hypervoice", HYPER_VOICE));
        assertEquals("Normal", type("intimidate", "hypervoice", HYPER_VOICE));
    }

    @Test public void weatherBallFollowsTheWeather() {
        Dex.Move wb = move("Normal", "");
        Calc.Field f = new Calc.Field();
        assertEquals("Normal", Calc.moveType(with("drizzle"), "weatherball", wb, f));
        f.weather = "rain";
        assertEquals("Water", Calc.moveType(with("drizzle"), "weatherball", wb, f));
        f.weather = "sun";
        assertEquals("Fire", Calc.moveType(with("drizzle"), "weatherball", wb, f));
        f.weather = "rain";
        assertEquals("Water", Calc.moveType(with("pixilate"), "weatherball", wb, f)); // no longer Normal when Pixilate looks
    }

    @Test public void teraBlastFollowsTheTeraType() {
        Calc.Poke p = with("");
        p.tera = "Fire";
        assertEquals("Fire", Calc.moveType(p, "terablast", move("Normal", ""), new Calc.Field()));
    }
}
