package dev.showdown.lite;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

public class TeamTest {
    private static final String TEXT =
            "Wave (Primarina) (F) @ Throat Spray\n"
            + "Ability: Liquid Voice\n"
            + "Level: 50\n"
            + "EVs: 32 HP / 2 Def / 32 SpA\n"
            + "Modest Nature\n"
            + "- Hyper Voice\n"
            + "- Moonblast\n"
            + "- Protect\n"
            + "- Icy Wind\n"
            + "\n"
            + "Sylveon @ Fairy Feather\n"
            + "Ability: Pixilate\n"
            + "Level: 50\n"
            + "Pokeball: Luxury Ball\n"
            + "Timid Nature\n"
            + "- Hyper Voice\n"
            + "- Hidden Power [Fire]\n";

    @Test public void readsNicknameSpeciesGenderItem() {
        List<Team.Set> t = Team.parse(TEXT);
        assertEquals(2, t.size());
        Team.Set a = t.get(0);
        assertEquals("Wave", a.name);
        assertEquals("Primarina", a.species);
        assertEquals("F", a.gender);
        assertEquals("Throat Spray", a.item);
        assertEquals("Liquid Voice", a.ability);
        assertEquals("Modest", a.nature);
        assertEquals(50, a.level);
        assertArrayEquals(new int[]{32, 0, 2, 32, 0, 0}, a.evs);
        assertEquals(java.util.Arrays.asList("Hyper Voice", "Moonblast", "Protect", "Icy Wind"), a.moves);
    }

    @Test public void linesItDoesNotKnowAreKept() {
        Team.Set b = Team.parse(TEXT).get(1);
        assertEquals("Sylveon", b.species);
        assertEquals(java.util.Arrays.asList("Pokeball: Luxury Ball"), b.extra);
        assertEquals("Hidden Power Fire", b.moves.get(1));
        assertTrue(Team.export(Team.parse(TEXT)).contains("Pokeball: Luxury Ball"));
    }

    /** Exporting what was read and reading that again changes nothing. */
    @Test public void exportIsStable() {
        String once = Team.export(Team.parse(TEXT));
        assertEquals(once, Team.export(Team.parse(once)));
        assertEquals(2, Team.parse(once).size());
        assertEquals("Wave", Team.parse(once).get(0).name);
    }

    @Test public void backupFormatRoundTrips() {
        List<Teams.T> in = new java.util.ArrayList<>();
        in.add(new Teams.T("Rain", TEXT));
        in.add(new Teams.T("Sun === test", TEXT));
        List<Teams.T> out = Teams.parseBackup(Teams.backup(in), "Restored team");
        assertEquals(2, out.size());
        assertEquals("Rain", out.get(0).name);
        assertEquals(TEXT.trim(), out.get(0).text);
        assertEquals("[gen9] Folder/My team".replaceAll(".*/", ""), Teams.parseBackup("=== [gen9] Folder/My team ===\n\n" + TEXT, "x").get(0).name);
    }

    @Test public void textThatIsNotATeamIsNoTeams() {
        assertEquals(0, Teams.parseBackup("", "x").size());
        assertEquals(0, Team.parse("\n\n").size());
    }
}
