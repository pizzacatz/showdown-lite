package dev.showdown.lite;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

public class FocusTest {
    /** The switch is off until it is turned on, and turning it off hides the focus without losing it. */
    @Test public void offByDefaultAndKept() {
        FakePrefs p = new FakePrefs();
        Focus.set(p, "Call their Protect", "play");
        assertFalse(Focus.on(p));
        assertEquals("", Focus.text(p));
        assertEquals("", Focus.key(p));
        p.edit().putBoolean("focusOn", true).apply();
        assertEquals("Call their Protect", Focus.text(p));
        assertEquals("play", Focus.key(p));
    }
}
