package dev.showdown.lite;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Rule;
import java.util.List;
import java.util.ArrayList;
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

    /** A source folder with data, and a phone folder with different data, some of it not in the backup. */
    private Backup.Data backupOf(String... nameThenText) throws IOException {
        File a = tmp.newFolder();
        for (int i = 0; i < nameThenText.length; i += 2) put(a, nameThenText[i], nameThenText[i + 1]);
        return Backup.read(new ByteArrayInputStream(make(a)));
    }

    private static List<String> names(File dir) {
        List<String> out = new ArrayList<>();
        File[] fs = dir.listFiles();
        if (fs != null) for (File f : fs) if (f.isFile()) out.add(f.getName());
        File[] ms = new File(dir, "marks").listFiles();
        if (ms != null) for (File f : ms) out.add("marks/" + f.getName());
        java.util.Collections.sort(out);
        return out;
    }

    @Test public void aSwapKeepsTheOldFilesUntilItIsFinished() throws Exception {
        Backup.Data d = backupOf("history.jsonl", "NEW-H\n", "marks/new.tsv", "NEW-M\n");
        File phone = tmp.newFolder("phone");
        put(phone, "history.jsonl", "OLD-H\n");
        put(phone, "calls.tsv", "OLD-C\n");          // not in the backup: goes
        put(phone, "marks/old.tsv", "OLD-M\n");      // not in the backup: goes
        Backup.Swap swap = Backup.swapFiles(d, phone, "tok");
        assertEquals("NEW-H\n", get(phone, "history.jsonl"));
        assertEquals("OLD-H\n", get(phone, "history.jsonl.undo"));
        assertEquals("OLD-C\n", get(phone, "calls.tsv.undo"));
        assertEquals("tok", get(phone, "restore.token"));
        swap.finish();
        assertEquals(Arrays.asList("history.jsonl", "marks/new.tsv"), names(phone));
    }

    @Test public void rollbackPutsEverythingBack() throws Exception {
        Backup.Data d = backupOf("history.jsonl", "NEW-H\n", "marks/new.tsv", "NEW-M\n");
        File phone = tmp.newFolder("phone");
        put(phone, "history.jsonl", "OLD-H\n");
        put(phone, "calls.tsv", "OLD-C\n");
        put(phone, "marks/old.tsv", "OLD-M\n");
        Backup.swapFiles(d, phone, "tok").rollback(); // as when the settings could not be saved
        assertEquals(Arrays.asList("calls.tsv", "history.jsonl", "marks/old.tsv"), names(phone));
        assertEquals("OLD-H\n", get(phone, "history.jsonl"));
        assertEquals("OLD-C\n", get(phone, "calls.tsv"));
        assertEquals("OLD-M\n", get(phone, "marks/old.tsv"));
    }

    /** One file cannot be replaced (a folder sits where its old copy would be kept): nothing at all changes. */
    @Test public void aFailurePartWayChangesNothing() throws Exception {
        Backup.Data d = backupOf("history.jsonl", "NEW-H\n", "moves.jsonl", "NEW-MV\n", "teamvers.jsonl", "NEW-T\n", "marks/new.tsv", "NEW-M\n");
        File phone = tmp.newFolder("phone");
        put(phone, "history.jsonl", "OLD-H\n");
        put(phone, "moves.jsonl", "OLD-MV\n");
        put(phone, "teamvers.jsonl", "OLD-T\n");
        put(phone, "calls.tsv", "OLD-C\n");
        put(phone, "marks/old.tsv", "OLD-M\n");
        put(phone, "teamvers.jsonl.undo/blocker", "x"); // a non-empty folder: the old teamvers.jsonl cannot be moved onto it
        try {
            Backup.swapFiles(d, phone, "tok");
            fail("the swap should have failed");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("teamvers.jsonl"));
        }
        assertEquals(Arrays.asList("calls.tsv", "history.jsonl", "marks/old.tsv", "moves.jsonl", "teamvers.jsonl"), names(phone));
        assertEquals("OLD-H\n", get(phone, "history.jsonl"));
        assertEquals("OLD-MV\n", get(phone, "moves.jsonl"));
        assertEquals("OLD-T\n", get(phone, "teamvers.jsonl"));
        assertEquals("OLD-C\n", get(phone, "calls.tsv"));
        assertEquals("OLD-M\n", get(phone, "marks/old.tsv"));
    }

    /** The app died after the files were swapped and before the settings were saved: the next start undoes the files. */
    @Test public void recoverUndoesARestoreWhoseSettingsWereNeverSaved() throws Exception {
        Backup.Data d = backupOf("history.jsonl", "NEW-H\n");
        File phone = tmp.newFolder("phone");
        put(phone, "history.jsonl", "OLD-H\n");
        put(phone, "marks/old.tsv", "OLD-M\n");
        Backup.swapFiles(d, phone, "tok");
        assertEquals(-1, Backup.recover(phone, ""));
        assertEquals(Arrays.asList("history.jsonl", "marks/old.tsv"), names(phone));
        assertEquals("OLD-H\n", get(phone, "history.jsonl"));
        assertEquals(0, Backup.recover(phone, ""));
    }

    /** The app died after the settings were saved and before the old files were removed: the next start finishes it. */
    @Test public void recoverFinishesARestoreWhoseSettingsWereSaved() throws Exception {
        Backup.Data d = backupOf("history.jsonl", "NEW-H\n");
        File phone = tmp.newFolder("phone");
        put(phone, "history.jsonl", "OLD-H\n");
        put(phone, "marks/old.tsv", "OLD-M\n");
        Backup.swapFiles(d, phone, "tok");
        assertEquals(1, Backup.recover(phone, "tok"));
        assertEquals(Arrays.asList("history.jsonl"), names(phone));
        assertEquals("NEW-H\n", get(phone, "history.jsonl"));
    }

    /** The same, onto a phone that had no such files: the ones the restore brought go again, not only the replaced ones. */
    @Test public void recoverRemovesFilesTheUnfinishedRestoreCreated() throws Exception {
        Backup.Data d = backupOf("history.jsonl", "NEW-H\n", "calls.tsv", "NEW-C\n", "marks/new.tsv", "NEW-M\n");
        File empty = tmp.newFolder("empty");
        Backup.swapFiles(d, empty, "tok");
        assertEquals(-1, Backup.recover(empty, ""));
        assertEquals(Arrays.asList(), names(empty));

        File mixed = tmp.newFolder("mixed"); // one file replaced, two created, one removed
        put(mixed, "history.jsonl", "OLD-H\n");
        put(mixed, "marks/old.tsv", "OLD-M\n");
        Backup.swapFiles(d, mixed, "tok");
        assertEquals(-1, Backup.recover(mixed, ""));
        assertEquals(Arrays.asList("history.jsonl", "marks/old.tsv"), names(mixed));
        assertEquals("OLD-H\n", get(mixed, "history.jsonl"));
        assertEquals("OLD-M\n", get(mixed, "marks/old.tsv"));
    }

    /** A restore that went through, by either road, leaves none of its markers behind. */
    @Test public void aFinishedRestoreOntoAnEmptyPhoneLeavesOnlyItsFiles() throws Exception {
        Backup.Data d = backupOf("history.jsonl", "NEW-H\n", "marks/new.tsv", "NEW-M\n");
        File a = tmp.newFolder("a");
        Backup.swapFiles(d, a, "tok").finish();
        assertEquals(Arrays.asList("history.jsonl", "marks/new.tsv"), names(a));
        File b = tmp.newFolder("b");
        Backup.swapFiles(d, b, "tok");
        assertEquals(1, Backup.recover(b, "tok"));
        assertEquals(Arrays.asList("history.jsonl", "marks/new.tsv"), names(b));
        File c = tmp.newFolder("c");
        Backup.swapFiles(d, c, "tok").rollback();
        assertEquals(Arrays.asList(), names(c));
    }

    @Test public void aBackupNeverCarriesARestoresLeftovers() throws Exception {
        File a = tmp.newFolder("left");
        put(a, "history.jsonl", "H\n");
        put(a, "marks/x.tsv", "M\n");
        put(a, "marks/x.tsv.undo", "OLD\n");
        put(a, "marks/y.tsv.restore", "HALF\n");
        Backup.Data d = Backup.read(new ByteArrayInputStream(make(a)));
        assertTrue(d.files.containsKey("marks/x.tsv"));
        assertEquals(2, d.files.size());
        Map<String, Object> p = prefs();
        p.put("restoreToken", "tok");
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        Backup.write(bo, p, a, "v", "t");
        assertFalse(Backup.read(new ByteArrayInputStream(bo.toByteArray())).prefs.containsKey("restoreToken"));
    }

    private static List<String> coach(File dir) {
        String[] n = new File(dir, "coach").list();
        List<String> out = new ArrayList<>();
        if (n != null) out.addAll(Arrays.asList(n));
        java.util.Collections.sort(out);
        return out;
    }

    @Test public void coachFilesAndTheirQueueRoundTrip() throws Exception {
        Backup.Data d = backupOf("coach/battle-1.json", "{\"rev\":2}", "coach/battle-1.jsonl", "J\n", "coach/battle-1.status", "S",
                "coach/battle-1.json.tmp", "HALF", "coach/battle-2.json.undo", "OLD", "coach/battle-3.json.restore", "HALF", "coach/battle-4.json.new", "");
        assertEquals(new HashSet<>(Arrays.asList("coach/battle-1.json", "coach/battle-1.jsonl", "coach/battle-1.status")), d.files.keySet());
        File phone = tmp.newFolder("phone");
        put(phone, "coach/battle-1.json", "{\"rev\":1}");
        put(phone, "coach/battle-old.json", "OLD");
        put(phone, "coach/battle-old.status", "OLD-S");
        Backup.swapFiles(d, phone, "tok").finish();
        assertEquals(Arrays.asList("battle-1.json", "battle-1.jsonl", "battle-1.status"), coach(phone));
        assertEquals("{\"rev\":2}", get(phone, "coach/battle-1.json"));
        assertEquals("J\n", get(phone, "coach/battle-1.jsonl"));
        assertEquals("S", get(phone, "coach/battle-1.status"));
    }

    @Test public void anUnfinishedRestorePutsCoachFilesBack() throws Exception {
        Backup.Data d = backupOf("coach/battle-1.json", "NEW", "coach/battle-new.status", "NEW-S");
        for (boolean died : new boolean[]{false, true}) {
            File phone = tmp.newFolder();
            put(phone, "coach/battle-1.json", "OLD");
            put(phone, "coach/battle-old.status", "OLD-S");
            Backup.Swap swap = Backup.swapFiles(d, phone, "tok");
            if (died) assertEquals(-1, Backup.recover(phone, "")); else swap.rollback();
            assertEquals(Arrays.asList("battle-1.json", "battle-old.status"), coach(phone));
            assertEquals("OLD", get(phone, "coach/battle-1.json"));
            assertEquals("OLD-S", get(phone, "coach/battle-old.status"));
        }
    }

    @Test public void recoverFinishesARestoreOfCoachFiles() throws Exception {
        Backup.Data d = backupOf("coach/battle-1.json", "NEW", "coach/battle-new.json", "NEW-2");
        File phone = tmp.newFolder("phone");
        put(phone, "coach/battle-1.json", "OLD");
        put(phone, "coach/battle-old.status", "OLD-S");
        Backup.swapFiles(d, phone, "tok");
        assertEquals(1, Backup.recover(phone, "tok"));
        assertEquals(Arrays.asList("battle-1.json", "battle-new.json"), coach(phone));
        assertEquals("NEW", get(phone, "coach/battle-1.json"));
    }

    /** A backup from before coaching records restores as ever: like any data it has none of, the phone's go with the history they belong to. */
    @Test public void aBackupFromBeforeCoachFilesStillRestores() throws Exception {
        Backup.Data d = Backup.read(new ByteArrayInputStream(zip("manifest.json", MANIFEST, "prefs.json", "[]", "files/history.jsonl", "H\n")));
        File phone = tmp.newFolder("phone");
        put(phone, "coach/battle-old.json", "OLD");
        put(phone, "coach/battle-old.status", "OLD-S");
        Backup.swapFiles(d, phone, "tok").rollback();
        assertEquals(Arrays.asList("battle-old.json", "battle-old.status"), coach(phone));
        Backup.swapFiles(d, phone, "tok").finish();
        assertEquals(Arrays.asList(), coach(phone));
        assertEquals("H\n", get(phone, "history.jsonl"));
    }

    @Test public void theCoachAddressAndStatusStayOutOfBackups() throws Exception {
        Map<String, Object> p = prefs();
        p.put("coachUrl", "https://coach.example/x");
        p.put("coachLast", 5L);
        p.put("coachPending", 2);
        p.put("coachError", "offline");
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        Backup.write(bo, p, tmp.newFolder(), "v", "t");
        Backup.Data d = Backup.read(new ByteArrayInputStream(bo.toByteArray()));
        for (String k : Arrays.asList("coachUrl", "coachLast", "coachPending", "coachError")) assertFalse(k, d.prefs.containsKey(k));
        Backup.Data planted = Backup.read(new ByteArrayInputStream(zip("manifest.json", MANIFEST,
                "prefs.json", "[{\"k\":\"coachUrl\",\"t\":\"s\",\"v\":\"https://elsewhere.example\"}]",
                "files/coach/../evil.json", "x", "files/coach/.hidden.json", "x", "files/coach/run.sh", "x")));
        assertFalse("a backup can't say where records are sent", planted.prefs.containsKey("coachUrl"));
        assertTrue(planted.files.isEmpty());
    }

    @Test public void countsLines() {
        assertEquals(0, Backup.lines(null));
        assertEquals(0, Backup.lines(new byte[0]));
        assertEquals(2, Backup.lines("a\nb\n".getBytes(StandardCharsets.UTF_8)));
        assertEquals(2, Backup.lines("a\n\nb".getBytes(StandardCharsets.UTF_8)));
    }
    @Test public void restoringAnOlderBattleKeepsRevisionNumbersIncreasing() throws Exception {
        Backup.Data d = backupOf("coach/battle-1.json", "{\"rev\":2}", "coach/battle-1.status", "{\"sent\":2}");
        File phone = tmp.newFolder();
        put(phone, "coach/battle-1.json", "{\"rev\":5}");
        Backup.swapFiles(d, phone, "tok").finish();
        assertEquals(6, new org.json.JSONObject(get(phone, "coach/battle-1.json")).getInt("rev"));
        assertEquals(0, new org.json.JSONObject(get(phone, "coach/battle-1.status")).optInt("sent"));
    }
}
