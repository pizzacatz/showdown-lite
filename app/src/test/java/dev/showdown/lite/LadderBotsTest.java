package dev.showdown.lite;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The ladder-bot option against what the server says at sign-in. */
public class LadderBotsTest {
    private static String user(boolean named, boolean bots) {
        return "|updateuser| Someone|" + (named ? 1 : 0) + "|170|{\"blockPMs\":false,\"allowLadderBots\":" + bots + ",\"language\":null}";
    }

    @Test public void switchedOffWhenTheServerHasThemOn() {
        LadderBots b = new LadderBots();
        assertNull("nothing known yet", b.command(false));
        b.onUpdateUser(user(false, false), false);
        b.onUpdateUser(user(true, true), true);
        assertEquals("|/noreply /blockbots", b.command(false));
        assertNull("asked once", b.command(false));
        b.onUpdateUser(user(true, false), true);
        assertNull("the server agrees", b.command(false));
        b.onUpdateUser(user(true, true), true); // switched on from somewhere else
        assertEquals("|/noreply /blockbots", b.command(false));
    }

    @Test public void optingInIsAskedOncePerSignIn() {
        LadderBots b = new LadderBots();
        b.onUpdateUser(user(true, false), true);
        assertEquals("|/noreply /allowbots", b.command(true));
        b.onUpdateUser(user(true, true), true);
        b.onUpdateUser(user(true, false), true); // switched off from somewhere else
        assertNull(b.command(true));
        b.onUpdateUser(user(false, false), false); // a new connection
        b.onUpdateUser(user(true, false), true);
        assertEquals("|/noreply /allowbots", b.command(true));
    }

    @Test public void aServerWithoutTheSettingIsLeftAlone() {
        LadderBots b = new LadderBots();
        b.onUpdateUser("|updateuser| Someone|1|170|{}", true);
        b.onUpdateUser("|updateuser| Someone|1|170", true);
        assertNull(b.command(false));
        assertNull(b.command(true));
    }

    @Test public void anAccountListedAsABotIsRecognised() {
        assertTrue(LadderBots.flagged("4|abc,someone,10,1700000000,sim3.psim.us;ff00"));
        assertFalse(LadderBots.flagged("4|abc,someone,4,1700000000,sim3.psim.us;ff00"));
        assertFalse(LadderBots.flagged(""));
        // The Account page's check tells "not a bot" from "no usable answer".
        assertEquals(Boolean.TRUE, LadderBots.label("4|abc,someone,10,1700000000,sim3.psim.us;ff00"));
        assertEquals(Boolean.FALSE, LadderBots.label("4|abc,someone,4,1700000000,sim3.psim.us;ff00"));
        assertNull(LadderBots.label(";;Your session has expired"));
        assertNull(LadderBots.label(null));
    }
}
