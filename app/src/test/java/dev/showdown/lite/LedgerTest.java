package dev.showdown.lite;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

/** What the reports are built on: team fingerprints, what changed between versions, names and forms, a log's moves. */
public class LedgerTest {
    static final String INCI = "Incineroar @ Sitrus Berry\nAbility: Intimidate\nLevel: 50\nEVs: 32 HP / 2 Atk\nCareful Nature\n- Fake Out\n- Knock Off\n- Parting Shot\n- Flare Blitz";
    static final String AMOO = "Amoonguss @ Rocky Helmet\nAbility: Regenerator\nLevel: 50\nEVs: 32 HP / 32 Def\nBold Nature\n- Spore\n- Rage Powder\n- Pollen Puff\n- Protect";
    static final String CHOMP = "Garchomp @ Life Orb\nAbility: Rough Skin\nLevel: 50\nEVs: 32 Atk / 32 Spe\nJolly Nature\n- Earthquake\n- Dragon Claw\n- Rock Slide\n- Protect";

    @Test public void fingerprintIgnoresOrderAndSpacing() {
        String[] a = Ledger.fingerprint(INCI + "\n\n" + AMOO), b = Ledger.fingerprint(AMOO + "\n\n\n" + INCI.replace("\n", "  \r\n") + "\n");
        assertEquals(a[0], b[0]);
        assertEquals(10, a[0].length());
    }

    @Test public void fingerprintChangesWithAnyChange() {
        String base = Ledger.fingerprint(INCI + "\n\n" + AMOO)[0];
        assertNotEquals(base, Ledger.fingerprint(INCI.replace("Sitrus Berry", "Safety Goggles") + "\n\n" + AMOO)[0]);
        assertNotEquals(base, Ledger.fingerprint(INCI.replace("Knock Off", "Snarl") + "\n\n" + AMOO)[0]);
        assertNotEquals(base, Ledger.fingerprint(INCI.replace("32 HP", "30 HP") + "\n\n" + AMOO)[0]);
        assertNotEquals(base, Ledger.fingerprint(INCI)[0]);
        assertNull(Ledger.fingerprint("  \n\n "));
    }

    @Test public void changesInPlainWords() {
        String was = INCI + "\n\n" + AMOO, now = INCI.replace("Sitrus Berry", "Safety Goggles").replace("Knock Off", "Snarl") + "\n\n" + CHOMP;
        List<String> ch = Ledger.changes(was, now);
        assertEquals(Arrays.asList("Amoonguss replaced by Garchomp", "Incineroar: Sitrus Berry → Safety Goggles, Knock Off → Snarl"), ch);
        assertTrue(Ledger.changes(was, AMOO + "\n\n" + INCI).isEmpty()); // only the order
        assertEquals(Arrays.asList("Incineroar: stats changed"), Ledger.changes(INCI, INCI.replace("Careful", "Adamant")));
        assertEquals(Arrays.asList("Garchomp added"), Ledger.changes(INCI, INCI + "\n\n" + CHOMP));
    }

    @Test public void formsCountAsTheSamePokemon() {
        assertTrue(Ledger.sameMon("Aegislash", "Aegislash-Blade"));
        assertTrue(Ledger.sameMon("Urshifu-Rapid-Strike", "Urshifu"));
        assertFalse(Ledger.sameMon("Mew", "Mewtwo"));
        assertFalse(Ledger.sameMon("Raichu", "Pikachu"));
        // who came in is kept under the form it had then; the reports count it under the team's name for it
        assertEquals(Arrays.asList("Aegislash", "Incineroar"), Ledger.fold("Aegislash-Blade,Incineroar,Aegislash", "Incineroar,Aegislash,Amoonguss"));
        assertTrue(Ledger.sameTeam(Arrays.asList("Urshifu", "Incineroar"), Arrays.asList("Incineroar", "Urshifu-Rapid-Strike")));
        assertFalse(Ledger.sameTeam(Arrays.asList("Urshifu", "Incineroar"), Arrays.asList("Incineroar")));
    }

    @Test public void leadsBroughtAndBack() {
        History.E e = new History.E();
        e.mine = "Incineroar,Amoonguss,Garchomp,Milotic,Sylveon,Aegislash";
        e.myLeads = "Incineroar,Aegislash-Blade";
        e.myBrought = "Garchomp,Incineroar,Milotic";
        assertEquals(Arrays.asList("Incineroar", "Aegislash"), Ledger.myLeads(e));
        assertEquals(Arrays.asList("Incineroar", "Aegislash", "Garchomp", "Milotic"), Ledger.myBrought(e));
        assertEquals(Arrays.asList("Garchomp", "Milotic"), Ledger.back(e));
    }

    @Test public void scanCountsChosenMovesBySpecies() throws Exception {
        Ledger.Scan sc = Ledger.scan(Arrays.asList(BattleFixtureTest.lines("switch-faint-win.txt")));
        assertArrayEquals(new String[]{"Alder", "Bianca"}, sc.name);
        assertFalse(sc.ots);
        assertEquals(Integer.valueOf(1), sc.moves[0].get("Incineroar").get("Fake Out"));
        assertEquals(Integer.valueOf(1), sc.moves[0].get("Dragonite").get("Dragon Tail"));
        assertEquals(2, sc.moves[1].get("Milotic").size());
        // Garchomp moved to the other slot with Ally Switch: its moves stay under one name
        assertEquals(2, sc.moves[1].get("Garchomp").size());
        assertNull(sc.moves[1].get("Sylveon")); // dragged in, never moved
    }

    @Test public void scanLeavesOutMovesCalledByOtherMoves() {
        Ledger.Scan sc = Ledger.scan(Arrays.asList(
                "|player|p1|Alder|1|", "|player|p2|Bianca|1|",
                "|switch|p1a: Oricorio|Oricorio, L50|100/100", "|switch|p2a: Volcarona|Volcarona, L50|100/100",
                "|move|p2a: Volcarona|Quiver Dance|p2a: Volcarona",
                "|move|p1a: Oricorio|Quiver Dance|p1a: Oricorio|[from]ability: Dancer",
                "|showteam|p1|x"));
        assertTrue(sc.ots);
        assertNull(sc.moves[0].get("Oricorio"));
        assertEquals(Integer.valueOf(1), sc.moves[1].get("Volcarona").get("Quiver Dance"));
    }

    @Test public void scanNamesTheMega() {
        Ledger.Scan sc = Ledger.scan(Arrays.asList(
                "|switch|p1a: Zard|Charizard, L50, F|100/100",
                "|detailschange|p1a: Zard|Charizard-Mega-Y, L50, F",
                "|-mega|p1a: Zard|Charizard|Charizardite Y"));
        assertEquals("Charizard", sc.mega[0]);
        assertEquals("", sc.mega[1]);
    }
}
