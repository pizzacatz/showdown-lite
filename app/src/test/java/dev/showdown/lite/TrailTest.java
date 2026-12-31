package dev.showdown.lite;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class TrailTest {
    private static final int HOME = 0, TEAMS = 1, EDIT = 2, ACCOUNT = 3, HISTORY = 8, MORE = 10, REPORTS = 11;
    private final Trail t = new Trail(HOME);

    @Test public void backGoesWhereYouCameFrom() {
        t.move(HOME, ACCOUNT, true);
        assertEquals(HOME, t.back(ACCOUNT, MORE));
        t.move(ACCOUNT, HOME, true);
        t.move(HOME, MORE, true);
        t.move(MORE, ACCOUNT, true);
        assertEquals(MORE, t.back(ACCOUNT, HOME));
    }

    @Test public void goingBackShortensTheTrail() {
        t.move(HOME, REPORTS, true);
        t.move(REPORTS, HISTORY, true);
        assertEquals(REPORTS, t.back(HISTORY, HOME));
        t.move(HISTORY, REPORTS, true);
        assertEquals(HOME, t.back(REPORTS, HOME));
    }

    @Test public void tabsDoNotLoop() {
        t.move(HOME, TEAMS, true);
        for (int i = 0; i < 5; i++) { t.move(TEAMS, HISTORY, true); t.move(HISTORY, TEAMS, true); }
        assertEquals(HOME, t.back(TEAMS, MORE));
    }

    @Test public void aClosedEditorIsNotReturnedTo() {
        t.move(HOME, EDIT, true);
        t.move(EDIT, TEAMS, false); // the team was deleted
        assertEquals(HOME, t.back(TEAMS, MORE));
    }

    @Test public void withoutATrailTheParentIsUsed() {
        assertEquals(MORE, t.back(ACCOUNT, MORE));
        t.move(ACCOUNT, ACCOUNT, true);
        assertEquals(MORE, t.back(ACCOUNT, MORE));
    }
}
