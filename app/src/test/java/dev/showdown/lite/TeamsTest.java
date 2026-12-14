package dev.showdown.lite;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class TeamsTest {
    /** Teams A, B, C with C in use: deleting A must leave C in use (it was picking B). */
    @Test public void deletingAnEarlierTeamKeepsTheSameTeamInUse() {
        assertEquals(1, Teams.inUseAfterDelete(2, 0));
        assertEquals(1, Teams.inUseAfterDelete(2, 1));
        assertEquals(2, Teams.inUseAfterDelete(3, 1));
    }

    @Test public void deletingALaterTeamChangesNothing() {
        assertEquals(0, Teams.inUseAfterDelete(0, 1));
        assertEquals(1, Teams.inUseAfterDelete(1, 2));
    }

    @Test public void deletingTheTeamInUseHandsOverToTheOneAbove() {
        assertEquals(1, Teams.inUseAfterDelete(2, 2));
        assertEquals(0, Teams.inUseAfterDelete(1, 1));
        assertEquals(0, Teams.inUseAfterDelete(0, 0)); // the new first team
    }

    /** The same thing end to end over a list, by team identity instead of position. */
    @Test public void theTeamInUseSurvivesEveryDelete() {
        for (int n = 2; n <= 5; n++) for (int use = 0; use < n; use++) for (int del = 0; del < n; del++) {
            if (del == use) continue;
            java.util.List<Integer> l = new java.util.ArrayList<>();
            for (int i = 0; i < n; i++) l.add(i);
            l.remove(del);
            assertEquals("n=" + n + " use=" + use + " del=" + del, use, (int) l.get(Teams.inUseAfterDelete(use, del)));
        }
    }
}
