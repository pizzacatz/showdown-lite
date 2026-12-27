package dev.showdown.lite;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class CoachStoreTest {
    private static final String ROOM = "battle-gen9championsvgc2026regmd-1";

    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private FakePrefs p;
    private Context c;
    private final List<JSONObject> posted = Collections.synchronizedList(new ArrayList<>());
    private volatile int answer = 200;

    @Before public void start() {
        p = new FakePrefs();
        p.edit().putString("coachUrl", "https://example.test/in").apply();
        History.useFile(new File(tmp.getRoot(), "history.jsonl"));
        c = new ContextWrapper(null) {
            @Override public File getFilesDir() { return tmp.getRoot(); }
            @Override public Context getApplicationContext() { return this; }
        };
        restart();
    }

    @After public void stop() { CoachStore.drain(); }

    private void restart() {
        CoachStore.use(c, p, (url, body) -> {
            try { posted.add(new JSONObject(new String(body, StandardCharsets.UTF_8))); }
            catch (Exception e) { throw new AssertionError(e); }
            return answer;
        });
        settle();
    }

    /** The start's scan queues more file work, so wait more than once. */
    private static void settle() { for (int i = 0; i < 3; i++) CoachStore.drain(); }

    private static JSONObject choice(int rqid, String raw) throws Exception {
        return new JSONObject().put("type", "choice").put("choice", new JSONObject().put("rqid", rqid).put("raw", raw).put("state", "sent"));
    }

    private static JSONObject state(int rqid, String s) throws Exception { return new JSONObject().put("type", "state").put("rqid", rqid).put("state", s); }

    private static JSONObject meta() throws Exception { return new JSONObject().put("type", "meta"); }

    private History.E finish(String room) {
        History.E e = new History.E();
        e.room = room;
        e.time = 1798255826000L;
        e.result = 'W';
        History.add(p, e);
        CoachStore.changed(room);
        settle();
        return e;
    }

    private File file(String room, String ext) { return new File(tmp.getRoot(), "coach/" + room + ext); }

    private JSONObject doc() throws Exception {
        return new JSONObject(new String(Files.readAllBytes(file(ROOM, ".json").toPath()), StandardCharsets.UTF_8));
    }

    private JSONObject last() { return posted.get(posted.size() - 1); }

    @Test public void aFinishedBattleIsBuiltAndSent() throws Exception {
        CoachStore.record(ROOM, meta().put("start", 100).put("side", "p1").put("p1", "PlayerOne"));
        CoachStore.record(ROOM, choice(2, "team 3152"));
        CoachStore.record(ROOM, meta().put("start", 900).put("p2", "PlayerTwo").put("team", new JSONObject().put("id", "abc")));
        settle();
        assertTrue(posted.isEmpty()); // nothing goes out while it is being played
        Marks.add(c, ROOM, 3, Marks.STAR, "");
        Files.write(new File(tmp.getRoot(), "calls.tsv").toPath(),
                ("1\tf\tplay\tA\tMove\tMove\tright\t" + ROOM + "\t1\t1\n2\tf\tplay\tA\tMove\tMove\tright\tbattle-other\t1\t1\n").getBytes(StandardCharsets.UTF_8));
        finish(ROOM);

        assertEquals(1, posted.size());
        JSONObject d = last();
        assertEquals(1, d.getInt("v"));
        assertEquals(1, d.getInt("rev"));
        assertEquals(ROOM, d.getString("room"));
        assertEquals(100, d.getLong("start")); // the first one stays
        assertEquals("PlayerOne", d.getString("p1"));
        assertEquals("PlayerTwo", d.getString("p2"));
        assertEquals("abc", d.getJSONObject("team").getString("id"));
        assertEquals("W", d.getJSONObject("history").getString("r"));
        assertEquals("[[3,\"star\",\"\"]]", d.getJSONArray("marks").toString());
        assertEquals(1, d.getJSONArray("calls").length());
        assertEquals("1", d.getJSONArray("calls").getJSONArray(0).get(9));
        assertEquals(0, p.getInt("coachPending", -1));
        assertEquals("", p.getString("coachError", null));
        assertTrue(p.getLong("coachLast", 0) > 0);
    }

    @Test public void aStateChangesTheLastAttemptOnly() throws Exception {
        CoachStore.record(ROOM, choice(4, "move 1"));
        CoachStore.record(ROOM, state(4, "undone"));
        CoachStore.record(ROOM, choice(4, "move 2"));
        CoachStore.record(ROOM, state(4, "rejected"));
        CoachStore.record(ROOM, state(9, "undone")); // no such request
        finish(ROOM);
        JSONArray a = doc().getJSONArray("choices");
        assertEquals(2, a.length());
        assertEquals("undone", a.getJSONObject(0).getString("state"));
        assertEquals("rejected", a.getJSONObject(1).getString("state"));
    }

    @Test public void onlyARealChangeMakesANewRevision() throws Exception {
        CoachStore.record(ROOM, choice(2, "team 1234"));
        History.E e = finish(ROOM);
        CoachStore.changed(ROOM);
        settle();
        assertEquals(1, posted.size());
        e.note = "late note";
        CoachStore.changed(ROOM);
        settle();
        assertEquals(2, posted.size());
        assertEquals(2, last().getInt("rev"));
        assertEquals("late note", last().getJSONObject("history").getString("n"));
    }

    @Test public void detailsThatComeAfterTheEndAreSentToo() throws Exception {
        CoachStore.record(ROOM, choice(2, "team 1234"));
        finish(ROOM);
        CoachStore.record(ROOM, meta().put("side", "p2"));
        settle();
        assertEquals(2, last().getInt("rev"));
        assertEquals("p2", last().getString("side"));
    }

    @Test public void anUnsentBattleIsKeptAndSentAfterARestart() throws Exception {
        answer = 0;
        CoachStore.record(ROOM, choice(2, "team 1234"));
        finish(ROOM);
        assertEquals(1, p.getInt("coachPending", -1));
        assertFalse(p.getString("coachError", "").isEmpty());
        answer = 200;
        restart();
        assertEquals(2, posted.size());
        assertEquals(1, last().getInt("rev"));
        assertEquals(0, p.getInt("coachPending", -1));
        restart();
        assertEquals(2, posted.size()); // sent once is enough
    }

    @Test public void aRefusedRevisionWaitsForAChange() throws Exception {
        answer = 400;
        CoachStore.record(ROOM, choice(2, "team 1234"));
        History.E e = finish(ROOM);
        answer = 200;
        CoachStore.retry();
        settle();
        restart();
        assertEquals(1, posted.size());
        assertEquals(1, p.getInt("coachPending", -1));
        e.fix = "protect more";
        CoachStore.changed(ROOM);
        settle();
        assertEquals(2, posted.size());
        assertEquals(0, p.getInt("coachPending", -1));
    }

    @Test public void changingTheAddressDoesNotResendABlockedRevision() throws Exception {
        answer = 413;
        CoachStore.record(ROOM, choice(2, "team 1234"));
        finish(ROOM);
        answer = 200;
        p.edit().putString("coachUrl", "https://example.test/other").apply();
        CoachStore.retry();
        settle();
        assertEquals(1, posted.size());
        assertEquals(1, p.getInt("coachPending", -1));
    }

    @Test public void anInterruptedBattleIsSentAtTheNextStartAndAgainWhenItEnds() throws Exception {
        CoachStore.record(ROOM, choice(2, "team 1234"));
        CoachStore.flush();
        Files.write(file(ROOM, ".jsonl").toPath(), "{\"type\":\"cho".getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
        restart();
        assertEquals(1, posted.size());
        assertFalse(last().has("history"));
        CoachStore.record(ROOM, choice(4, "move 1"));
        finish(ROOM);
        assertEquals(2, last().getInt("rev"));
        assertEquals(2, last().getJSONArray("choices").length()); // the torn line took nothing with it
        assertTrue(last().has("history"));
    }

    @Test public void aLostFileIsBuiltAgainWithAHigherRevision() throws Exception {
        CoachStore.record(ROOM, choice(2, "team 1234"));
        finish(ROOM);
        assertTrue(file(ROOM, ".json").delete());
        restart();
        assertEquals(2, last().getInt("rev"));
    }

    @Test public void withoutAnAddressNothingIsSentButAllIsKept() throws Exception {
        p.edit().remove("coachUrl").apply();
        CoachStore.record(ROOM, choice(2, "team 1234"));
        finish(ROOM);
        assertTrue(posted.isEmpty());
        assertEquals(1, p.getInt("coachPending", -1));
        p.edit().putString("coachUrl", "https://example.test/in").apply();
        CoachStore.retry();
        settle();
        assertEquals(1, posted.size());
    }

    @Test public void aBattleWithoutAJournalIsLeftAlone() {
        finish(ROOM);
        assertTrue(posted.isEmpty());
        assertFalse(file(ROOM, ".json").exists());
    }

    @Test public void clearingDeletesEverything() throws Exception {
        answer = 0;
        CoachStore.record(ROOM, choice(2, "team 1234"));
        finish(ROOM);
        CoachStore.clear();
        settle();
        assertEquals(0, new File(tmp.getRoot(), "coach").list().length);
        assertEquals(0, p.getInt("coachPending", -1));
        int n = posted.size();
        CoachStore.changed(ROOM);
        CoachStore.retry();
        settle();
        assertEquals(n, posted.size());
    }
    @Test public void eventBattleStaysPrivateAndALaterNoteRevisesIt() throws Exception {
        String team = "Garchomp @ Life Orb\n- Dragon Claw\n\nWhimsicott\n- Tailwind\n\nBasculegion\n- Surf\n\nCharizard\n- Protect";
        Teams.T t = new Teams.T("Example team", team);
        t.id = "example";
        Teams.noteSent(p, t);
        p.edit().putString("sid", "never-export-this").apply();
        Battle b = new Battle(ROOM);
        long[] clock = {1000};
        CoachCapture cap = new CoachCapture(ROOM, CoachStore::record, x -> CoachCapture.sentTeam(p, x),
                () -> 1798255826000L + clock[0], () -> clock[0]);
        String[] lines = { "|t:|1798255826", "|player|p1|Alder", "|player|p2|Bianca",
                "|turn|1", CoachCaptureTest.turn(4)};
        b.feed(lines, 0, (text, kind) -> { });
        cap.update(b, lines, 0, false, true);
        cap.select();
        clock[0] += 2000;
        cap.submit(b, "move 2 1, switch 3", Train.EVENT, "", "");
        CoachStore.flush();
        History.E e = finish(ROOM);
        assertEquals(team, last().getJSONObject("team").getString("text"));
        assertEquals("Basculegion", last().getJSONArray("choices").getJSONObject(0)
                .getJSONArray("slots").getJSONObject(1).getString("to"));
        assertFalse(last().toString().contains("never-export-this"));
        Marks.add(c, ROOM, 1, Marks.NOTE, "private reasoning");
        e.turns = 1;
        e.mode = Train.EVENT;
        e.opp = "Bianca";
        e.format = b.formatId();
        CoachStore.changed(ROOM);
        settle();
        assertEquals(2, last().getInt("rev"));
        assertTrue(last().toString().contains("private reasoning"));
        String html = ReplayFiles.html(b, java.util.Arrays.asList(lines));
        for (String secret : new String[]{"private reasoning", "Life Orb", "move 2 1, switch 3", "never-export-this"})
            assertFalse(html.contains(secret));
    }
    @Test public void startupRecoversALateHistoryEdit() throws Exception {
        CoachStore.record(ROOM, choice(1, "team 1234"));
        History.E row = finish(ROOM);
        row.note = "watch the lead";
        History.save(p, History.all(p));
        History.flush();
        restart();
        assertEquals(2, last().getInt("rev"));
        assertEquals(row.note, last().getJSONObject("history").getString("n"));
    }
}
