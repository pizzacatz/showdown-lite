package dev.showdown.lite;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UpdaterTest {
    private static final String RELEASE = "{\"name\":\"Showdown Lite 0.82.0 (abc1234)\",\"assets\":["
            + "{\"name\":\"notes.txt\",\"browser_download_url\":\"https://example.invalid/notes.txt\",\"size\":10},"
            + "{\"name\":\"showdown-lite.apk\",\"browser_download_url\":\"https://example.invalid/showdown-lite.apk\",\"size\":1234567}]}";

    @Test public void codeMatchesBuildGradle() {
        assertEquals(8101, Updater.code("0.81.1"));
        assertEquals(10000, Updater.code("1.0.0"));
        assertEquals(8200, Updater.code("0.82"));
        assertTrue(Updater.code("0.82.0") > Updater.code("0.81.12"));
    }

    @Test public void readsTheReleaseTitleAndApk() {
        Updater.Info i = Updater.parse(RELEASE);
        assertNotNull(i);
        assertEquals("0.82.0", i.version);
        assertEquals("https://example.invalid/showdown-lite.apk", i.url);
        assertEquals(1234567, i.size);
    }

    @Test public void anAnswerItCannotReadIsNoRelease() {
        assertNull(Updater.parse(""));
        assertNull(Updater.parse("<html>rate limited</html>"));
        assertNull(Updater.parse("{\"message\":\"Not Found\"}"));
        assertNull(Updater.parse("{\"name\":\"Showdown Lite 0.82.0\",\"assets\":[]}"));
        assertNull(Updater.parse("{\"name\":\"latest\",\"assets\":[{\"name\":\"a.apk\"}]}"));
    }

    /** No answer must not read as "you have the latest version". */
    @Test public void aFailedCheckIsNotUpToDate() {
        Updater.Result r = Updater.result(null, 8101);
        assertTrue(r.failed);
        assertNull(r.info);
    }

    @Test public void aNewerReleaseIsAnUpdate() {
        Updater.Info i = Updater.parse(RELEASE);
        Updater.Result r = Updater.result(i, 8101);
        assertFalse(r.failed);
        assertSame(i, r.info);
    }

    @Test public void theSameOrAnOlderReleaseIsUpToDate() {
        for (long current : new long[]{8200, 8201, 10000}) {
            Updater.Result r = Updater.result(Updater.parse(RELEASE), current);
            assertFalse(r.failed);
            assertNull(r.info);
        }
    }
}
