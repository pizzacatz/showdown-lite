package dev.showdown.lite;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** Priority moves into Psychic Terrain and into Armor Tail and its kind: what the move's chip calls "blocked". */
public class CalcPriorityTest {
    private static Calc.Poke poke(String ability, String... types) { Calc.Poke p = new Calc.Poke(); p.ability = ability; p.types = types; return p; }
    private static Dex.Move move(String type, char cat, int prio) { Dex.Move m = new Dex.Move(); m.type = type; m.cat = cat; m.bp = cat == '-' ? 0 : 40; m.prio = prio; return m; }
    private static Calc.Field field(String terrain) { Calc.Field f = new Calc.Field(); f.terrain = terrain; return f; }

    private static final Dex.Move FAKE_OUT = move("Normal", 'P', 3), AQUA_JET = move("Water", 'P', 1), SURF = move("Water", 'S', 0),
            ENCORE = move("Normal", '-', 0), BRAVE_BIRD = move("Flying", 'P', 0), GIGA_DRAIN = move("Grass", 'S', 0), GLIDE = move("Grass", 'P', 0);
    private static final Calc.Poke GROUNDED = poke("", "Dragon", "Ground"), FLYER = poke("", "Fire", "Flying"), FLOATER = poke("levitate", "Ghost");

    private static String blocked(Calc.Poke a, String id, Dex.Move m, Calc.Poke d, String guard, String terrain) {
        return Calc.priorityBlocked(a, id, m, d, guard, field(terrain));
    }

    @Test public void psychicTerrainStopsPriorityIntoGroundedTargetsOnly() {
        Calc.Poke me = poke("", "Fighting");
        assertEquals("Psychic Terrain", blocked(me, "fakeout", FAKE_OUT, GROUNDED, null, "psychic"));
        assertEquals("Psychic Terrain", blocked(me, "aquajet", AQUA_JET, GROUNDED, null, "psychic"));
        assertNull(blocked(me, "aquajet", AQUA_JET, FLYER, null, "psychic"));
        assertNull(blocked(me, "aquajet", AQUA_JET, FLOATER, null, "psychic"));
        assertNull(blocked(me, "surf", SURF, GROUNDED, null, "psychic"));       // not a priority move
        assertNull(blocked(me, "fakeout", FAKE_OUT, GROUNDED, null, "grassy")); // another terrain
        assertNull(blocked(me, "fakeout", FAKE_OUT, GROUNDED, null, ""));
    }

    @Test public void aKnownGuardAbilityStopsPriorityWhateverTheTarget() {
        Calc.Poke me = poke("", "Fighting");
        assertEquals("Armor Tail", blocked(me, "fakeout", FAKE_OUT, FLYER, "armortail", ""));
        assertEquals("Queenly Majesty", blocked(me, "aquajet", AQUA_JET, GROUNDED, "queenlymajesty", ""));
        assertEquals("Dazzling", blocked(me, "aquajet", AQUA_JET, FLOATER, "dazzling", ""));
        assertNull(blocked(me, "fakeout", FAKE_OUT, FLYER, null, ""));          // not known: never guessed
        assertNull(blocked(me, "fakeout", FAKE_OUT, FLYER, "intimidate", ""));
        assertNull(blocked(me, "surf", SURF, GROUNDED, "armortail", ""));
    }

    @Test public void moldBreakerGoesThroughTheAbilityButNotTheTerrain() {
        Calc.Poke breaker = poke("moldbreaker", "Dragon");
        assertNull(blocked(breaker, "fakeout", FAKE_OUT, GROUNDED, "armortail", ""));
        assertEquals("Psychic Terrain", blocked(breaker, "fakeout", FAKE_OUT, GROUNDED, "armortail", "psychic"));
    }

    @Test public void abilitiesThatGivePriority() {
        Calc.Field none = field("");
        Calc.Poke prankster = poke("prankster", "Grass", "Fairy");
        assertEquals(1, Calc.priority(prankster, "encore", ENCORE, none));
        assertEquals(0, Calc.priority(prankster, "surf", SURF, none));           // only status moves
        assertEquals("Psychic Terrain", blocked(prankster, "encore", ENCORE, GROUNDED, null, "psychic"));
        assertNull(blocked(poke("", "Grass"), "encore", ENCORE, GROUNDED, null, "psychic"));

        Calc.Poke gale = poke("galewings", "Fire", "Flying");
        assertEquals(1, Calc.priority(gale, "bravebird", BRAVE_BIRD, none));
        gale.hpFrac = 0.9f;
        assertEquals(0, Calc.priority(gale, "bravebird", BRAVE_BIRD, none));     // only at full HP

        assertEquals(3, Calc.priority(poke("triage", "Grass"), "gigadrain", GIGA_DRAIN, none));
        assertEquals(0, Calc.priority(poke("triage", "Grass"), "surf", SURF, none));

        assertEquals(1, Calc.priority(poke("", "Grass"), "grassyglide", GLIDE, field("grassy")));
        assertEquals(0, Calc.priority(poke("", "Grass", "Flying"), "grassyglide", GLIDE, field("grassy"))); // not grounded
        assertEquals(0, Calc.priority(poke("", "Grass"), "grassyglide", GLIDE, none));
    }

    /** The power the move button shows is the power the estimate uses. */
    @Test public void weatherBallAndTerrainPulseDoubleWhereTheyShould() {
        Dex.Move ball = move("Normal", 'S', 0), pulse = move("Normal", 'S', 0);
        ball.bp = 50; pulse.bp = 50;
        Calc.Field sun = field(""), clear = field(""), grassy = field("grassy");
        sun.weather = "sun";
        assertEquals(100, Calc.power(GROUNDED, "weatherball", ball, sun));
        assertEquals(50, Calc.power(GROUNDED, "weatherball", ball, clear));
        assertEquals(100, Calc.power(GROUNDED, "terrainpulse", pulse, grassy));
        assertEquals(50, Calc.power(FLYER, "terrainpulse", pulse, grassy)); // not on the ground: the terrain does nothing for it
        assertEquals(40, Calc.power(GROUNDED, "surf", SURF, sun));
    }
}
