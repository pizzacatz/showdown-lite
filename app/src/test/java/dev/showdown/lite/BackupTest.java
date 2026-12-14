package dev.showdown.lite;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class BackupTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static final String TEAMS = "[{\"name\":\"Rain\",\"text\":\"Pelipper\",\"id\":\"abc1234567\",\"head\":\"abc1234567/f00\",\"notes\":\"lead Pelipper + Archaludon\"},"
            + "{\"name\":\"Sun\",\"text\":\"Torkoal\",\"id\":\"def1234567\",\"head\":\"\",\"notes\":\"\"}]";

    private Map<String, Object> prefs() {
        Map<String, Object> p = new HashMap<>();
        p.put("teams", TEAMS);
        p.put("teamInUse", 1);
        p.put("dark", true);
        p.put("musicVol", 0.5f);
        p.put("usageCheckedAt", 123L);
        p.put("lastSeen", 1765000000000L);
        p.put("friends", new HashSet<>(Arrays.asList("b", "a")));
        p.put("sid", "SECRET-COOKIE");
        p.put("replayTree", "content://tree");
        return p;
    }

    private static void put(File dir, String name, String text) throws IOException {
        File f = new File(dir, name);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private static String get(File dir, String name) throws IOException {
        return new String(Files.readAllBytes(new File(dir, name).toPath()), StandardCharsets.UTF_8);
    }

    private byte[] make(File dir) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        Backup.write(bo, prefs(), dir, "0.82.0 (8200)", "2026-12-14 10:00");
        return bo.toByteArray();
    }

    @Test public void roundTripKeepsEverythingButTheSignIn() throws Exception {
        File a = tmp.newFolder("a");
        put(a, "history.jsonl", "{\"room\":\"1\"}\n{\"room\":\"2\"}\n{\"room\":\"3\"}\n");
        put(a, "teamvers.jsonl", "{\"v\":1}\n");
        put(a, "calls.tsv", "a\tb\n");
        put(a, "marks/battle-gen9-1.tsv", "3\tnote\n");
        put(a, "crash.txt", "not part of a backup");
        byte[] zip = make(a);
        assertFalse("the sign-in must not be in the file", new String(zip, StandardCharsets.ISO_8859_1).contains("SECRET-COOKIE"));

        Backup.Data d = Backup.read(new ByteArrayInputStream(zip));
        assertEquals("0.82.0 (8200)", d.app);
        assertEquals("2026-12-14 10:00", d.made);
        assertEquals(2, d.teams());
        assertEquals(3, d.battles());
        assertEquals(TEAMS, d.prefs.get("teams")); // notes, ids and version heads included
        assertEquals(1, d.prefs.get("teamInUse"));
        assertEquals(true, d.prefs.get("dark"));
        assertEquals(0.5f, d.prefs.get("musicVol"));
        assertEquals(1765000000000L, d.prefs.get("lastSeen"));
        assertEquals(new HashSet<>(Arrays.asList("a", "b")), d.prefs.get("friends"));
        for (String k : Backup.SKIP) assertFalse(k, d.prefs.containsKey(k));
        assertFalse(d.files.containsKey("crash.txt"));

        File b = tmp.newFolder("b");
        put(b, "history.jsonl", "{\"room\":\"old\"}\n");
        put(b, "moves.jsonl", "only on the new phone\n");
        put(b, "marks/battle-old.tsv", "1\told\n");
        put(b, "pokemonicons-sheet.png", "a cache: left alone");
        Backup.restoreFiles(d, b);
        assertEquals(get(a, "history.jsonl"), get(b, "history.jsonl"));
        assertEquals(get(a, "teamvers.jsonl"), get(b, "teamvers.jsonl"));
        assertEquals(get(a, "calls.tsv"), get(b, "calls.tsv"));
        assertEquals(get(a, "marks/battle-gen9-1.tsv"), get(b, "marks/battle-gen9-1.tsv"));
        assertFalse("a data file the backup has none of is removed", new File(b, "moves.jsonl").exists());
        assertFalse(new File(b, "marks/battle-old.tsv").exists());
        assertTrue(new File(b, "pokemonicons-sheet.png").exists());
        assertArrayEquals(new String[]{"battle-gen9-1.tsv"}, new File(b, "marks").list());
    }

    private static void refused(byte[] file, String why) {
        try { Backup.read(new ByteArrayInputStream(file)); fail("should be refused"); }
        catch (IOException e) { assertTrue(e.getMessage(), e.getMessage().contains(why)); }
    }

    private static byte[] zip(String... nameThenText) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bo)) {
            for (int i = 0; i < nameThenText.length; i += 2) {
                z.putNextEntry(new ZipEntry(nameThenText[i]));
                z.write(nameThenText[i + 1].getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return bo.toByteArray();
    }

    private static final String MANIFEST = "{\"format\":\"showdown-lite-backup\",\"version\":1}";

    @Test public void otherFilesAreRefused() throws Exception {
        refused("=== Rain ===\n\nPelipper\n".getBytes(StandardCharsets.UTF_8), "isn't a Showdown Lite backup");
        refused(new byte[0], "isn't a Showdown Lite backup");
        refused(zip("readme.txt", "hello"), "isn't a Showdown Lite backup");
        refused(zip("manifest.json", "{\"format\":\"something-else\",\"version\":1}", "prefs.json", "[]"), "isn't a Showdown Lite backup");
        refused(zip("manifest.json", MANIFEST), "incomplete");
        refused(zip("manifest.json", MANIFEST, "prefs.json", "{not json"), "damaged");
        refused(zip("manifest.json", "{\"format\":\"showdown-lite-backup\",\"version\":2}", "prefs.json", "[]"), "newer");
    }

    @Test public void aCutOffFileIsRefused() throws Exception {
        File a = tmp.newFolder("a");
        put(a, "history.jsonl", "{\"room\":\"1\"}\n");
        byte[] zip = make(a);
        try { Backup.read(new ByteArrayInputStream(Arrays.copyOf(zip, 40))); fail("should be refused"); }
        catch (IOException expected) { }
    }

    /** A crafted backup can't write outside the data files it is meant to hold. */
    @Test public void unknownAndEscapingPathsAreNeverWritten() throws Exception {
        byte[] z = zip("manifest.json", MANIFEST, "prefs.json", "[{\"k\":\"sid\",\"t\":\"s\",\"v\":\"planted\"}]",
                "files/../../evil.txt", "x", "files/marks/../../evil2.txt", "x", "files/marks/.hidden", "x",
                "files/shared_prefs/sd.xml", "x", "files/usage.tsv", "x", "../evil3.txt", "x", "files/marks/ok_1.tsv", "fine");
        Backup.Data d = Backup.read(new ByteArrayInputStream(z));
        assertFalse("a backup can't plant a sign-in", d.prefs.containsKey("sid"));
        assertEquals(new HashSet<>(Arrays.asList("marks/ok_1.tsv")), d.files.keySet());
        File root = tmp.newFolder("root");
        File dir = new File(root, "files");
        dir.mkdirs();
        Backup.restoreFiles(d, dir);
        assertArrayEquals(new String[]{"files"}, root.list());
        assertArrayEquals(new String[]{"marks"}, dir.list());
    }

    @Test public void countsLines() {
        assertEquals(0, Backup.lines(null));
        assertEquals(0, Backup.lines(new byte[0]));
        assertEquals(2, Backup.lines("a\nb\n".getBytes(StandardCharsets.UTF_8)));
        assertEquals(2, Backup.lines("a\n\nb".getBytes(StandardCharsets.UTF_8)));
    }
}
