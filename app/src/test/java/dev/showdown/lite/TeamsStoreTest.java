package dev.showdown.lite;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** The saved teams and which one is in use, through every change the Teams page can make. */
public class TeamsStoreTest {
    private FakePrefs p;

    private static final String SET = "Pelipper @ Damp Rock\nAbility: Drizzle\n- Hurricane\n";

    @Before public void threeTeams() {
        p = new FakePrefs();
        List<Teams.T> l = new ArrayList<>();
        for (String n : new String[]{"A", "B", "C"}) { Teams.T t = new Teams.T(n, SET); t.notes = "notes for " + n; l.add(t); }
        Teams.save(p, l);
    }

    private String inUse() { Teams.T t = Teams.current(p); return t == null ? null : t.name; }

    @Test public void savedTeamsKeepTheirNotesAndIds() {
        List<Teams.T> a = Teams.all(p), b = Teams.all(p);
        assertEquals(3, a.size());
        for (int i = 0; i < 3; i++) {
            assertEquals(a.get(i).id, b.get(i).id);
            assertEquals("notes for " + a.get(i).name, a.get(i).notes);
        }
    }

    @Test public void noTeams() {
        Teams.save(p, new ArrayList<>());
        assertEquals(-1, Teams.inUse(p));
        assertNull(Teams.current(p));
    }

    @Test public void aNewTeamOnTopLeavesTheSameTeamInUse() {
        Teams.setInUse(p, 2);
        List<Teams.T> l = Teams.all(p);
        l.add(0, new Teams.T("New", SET));
        Teams.save(p, l);
        assertEquals("C", inUse());
        assertEquals(3, Teams.inUse(p));
    }

    @Test public void deletingAnotherTeamLeavesTheSameTeamInUse() {
        Teams.setInUse(p, 2);
        List<Teams.T> l = Teams.all(p);
        int u = Teams.inUse(p);
        l.remove(0);
        Teams.save(p, l);
        Teams.setInUse(p, Teams.inUseAfterDelete(u, 0));
        assertEquals("C", inUse());
    }

    @Test public void deletingTheTeamInUseHandsOverToTheOneAbove() {
        Teams.setInUse(p, 1);
        List<Teams.T> l = Teams.all(p);
        int u = Teams.inUse(p);
        l.remove(1);
        Teams.save(p, l);
        Teams.setInUse(p, Teams.inUseAfterDelete(u, 1));
        assertEquals("A", inUse());
    }

    @Test public void reorderingLeavesTheSameTeamInUse() {
        Teams.setInUse(p, 0);
        List<Teams.T> l = Teams.all(p);
        java.util.Collections.reverse(l);
        Teams.save(p, l); // no setInUse at all: the id is enough
        assertEquals("A", inUse());
        assertEquals(2, Teams.inUse(p));
    }

    @Test public void aTeamInUseThatIsGoneFallsBackToItsOldPlace() {
        Teams.setInUse(p, 2);
        List<Teams.T> l = Teams.all(p);
        l.remove(2);
        Teams.save(p, l);
        assertEquals("B", inUse()); // place 2 no longer exists: the last team
    }

    /** Data from before 0.82.1 has only the place. */
    @Test public void anOldInstallWithOnlyThePlaceStillWorks() {
        p.edit().putInt("teamInUse", 1).apply();
        assertEquals("B", inUse());
    }

    @Test public void aPlacePastTheEndIsTheLastTeam() {
        p.edit().putInt("teamInUse", 9).apply();
        assertEquals("C", inUse());
    }

    /** The first look after updating fixes the choice to that team, so a later change to the list can't move it. */
    @Test public void anOldInstallKeepsItsTeamThroughTheNextChange() {
        p.edit().putInt("teamInUse", 1).apply();
        assertEquals("B", inUse());
        List<Teams.T> l = Teams.all(p);
        l.add(0, new Teams.T("New", SET));
        Teams.save(p, l);
        assertEquals("B", inUse());
    }

    /** A battle is recorded under the team that was sent for it, whatever happens to the team in use meanwhile. */
    @Test public void theSentTeamIsKeptAsItWasSent() {
        FakePrefs p = new FakePrefs();
        org.junit.Assert.assertNull(Teams.sent(p));
        Teams.T a = new Teams.T("Rain", "Pelipper"), b = new Teams.T("Sun", "Torkoal");
        java.util.List<Teams.T> l = new java.util.ArrayList<>(java.util.Arrays.asList(a, b));
        Teams.save(p, l);
        Teams.setInUse(p, 0);
        Teams.noteSent(p, Teams.current(p));
        // mid-battle: the team is edited, and another one is put in use
        l.get(0).text = "Pelipper\n\nArchaludon";
        l.get(0).name = "Rain v2";
        Teams.save(p, l);
        Teams.setInUse(p, 1);
        Teams.T sent = Teams.sent(p);
        org.junit.Assert.assertEquals(a.id, sent.id);
        org.junit.Assert.assertEquals("Rain", sent.name);
        org.junit.Assert.assertEquals("Pelipper", sent.text);
        org.junit.Assert.assertEquals("Sun", Teams.current(p).name);
    }
}
