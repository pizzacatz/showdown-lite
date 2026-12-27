package dev.showdown.lite;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** What is recorded of the choices you send: what they were, how long they took and what became of them. */
public class CoachCaptureTest {
    static final String ROOM = "battle-gen9championsvgc2026regmd-7";
    static final long WALL = 1798255826000L;

    final List<JSONObject> events = new ArrayList<>();
    long now = 1000;
    Battle b = new Battle(ROOM);
    final CoachCapture cap = new CoachCapture(ROOM, (r, e) -> { assertEquals(ROOM, r); events.add(e); },
            x -> new JSONObject(java.util.Collections.singletonMap("id", "abc")),() -> WALL + now, () -> now);

    void feed(boolean init, String... lines) {
        b.feed(lines, 0, (t, k) -> { });
        cap.update(b, lines, 0, init, true);
    }

    void begin() throws Exception { feed(true, "|init|battle", "|title|Alder vs. Bianca"); feed(false, "|t:|1798255826", "|player|p1|Alder", "|player|p2|Bianca"); }

    static JSONObject mon(String nick, String species, boolean active, boolean fainted) throws Exception {
        return new JSONObject().put("ident", "p1: " + nick).put("details", species + ", L50, M").put("condition", fainted ? "0 fnt" : "100/100").put("active", active);
    }

    static JSONObject side(boolean firstFainted) throws Exception {
        return new JSONObject().put("id", "p1").put("name", "Alder").put("pokemon", new JSONArray()
                .put(mon("Chompy", "Garchomp", true, firstFainted)).put(mon("Fluff", "Whimsicott", true, false))
                .put(mon("Fish", "Basculegion", false, false)).put(mon("Char", "Charizard", false, false)));
    }

    static JSONObject move(String name, String target) throws Exception { return new JSONObject().put("move", name).put("id", Login.toId(name)).put("pp", 8).put("maxpp", 8).put("target", target); }

    static String turn(int rqid) throws Exception {
        JSONObject a = new JSONObject().put("moves", new JSONArray().put(move("Protect", "self").put("disabled", true)).put(move("Dragon Claw", "normal"))).put("canMegaEvo", true);
        JSONObject c = new JSONObject().put("moves", new JSONArray().put(move("Tailwind", "allySide"))).put("maybeTrapped", true);
        return "|request|" + new JSONObject().put("rqid", rqid).put("active", new JSONArray().put(a).put(c)).put("side", side(false));
    }

    static String forced(int rqid, boolean fainted) throws Exception {
        return "|request|" + new JSONObject().put("rqid", rqid).put("forceSwitch", new JSONArray().put(true).put(false)).put("side", side(fainted));
    }

    CoachCapture.Attempt send(String raw) { return cap.submit(b, raw, 1, "Protect less", "play"); }

    List<JSONObject> of(String type) throws Exception {
        List<JSONObject> l = new ArrayList<>();
        for (JSONObject e : events) if (e.getString("type").equals(type)) l.add(e);
        return l;
    }

    JSONObject choice(int i) throws Exception { return of("choice").get(i).getJSONObject("choice"); }

    String states() throws Exception {
        StringBuilder sb = new StringBuilder();
        for (JSONObject e : of("state")) sb.append(e.getInt("rqid")).append(e.getString("state")).append(' ');
        return sb.toString().trim();
    }

    @Test public void metaIsSentOnceWithTheFirstServerTime() throws Exception {
        begin();
        feed(false, turn(2));
        feed(false, "|t:|1798255999", "|turn|1");
        assertEquals(1, of("meta").size());
        JSONObject m = of("meta").get(0);
        assertEquals(1798255826L, m.getLong("start"));
        assertEquals("p1", m.getString("side"));
        assertEquals("Bianca", m.getString("p2"));
        assertEquals("abc", m.getJSONObject("team").getString("id"));
    }

    @Test public void watchingRecordsNothing() throws Exception {
        begin();
        feed(false, "|turn|1");
        assertTrue(events.isEmpty());
    }

    @Test public void aTurnIsReadWithSpeciesTargetsAndOptions() throws Exception {
        begin();
        feed(false, turn(4), "|turn|1");
        now += 5000; cap.select();
        now += 7040; send("move 2 1 mega, switch 3");
        JSONObject c = choice(0);
        assertEquals("turn", c.getString("kind"));
        assertEquals(1, c.getInt("turn"));
        assertEquals(12040, c.getLong("ms"));
        assertEquals(5000, c.getLong("firstSelectionMs"));
        assertEquals(WALL + now, c.getLong("at"));
        assertEquals("sent", c.getString("state"));
        assertEquals("Protect less", c.getString("focus"));
        assertFalse(c.has("left")); // no timer
        JSONObject s0 = c.getJSONArray("slots").getJSONObject(0), s1 = c.getJSONArray("slots").getJSONObject(1);
        assertEquals("Garchomp", s0.getString("mon"));
        assertEquals("Dragon Claw", s0.getString("move"));
        assertEquals("foe-1", s0.getString("target"));
        assertTrue(s0.getBoolean("mega"));
        assertTrue(s0.getJSONObject("options").getJSONArray("moves").getJSONObject(0).getBoolean("disabled"));
        assertTrue(s0.getJSONObject("options").getBoolean("canMega"));
        assertEquals("[\"Basculegion\",\"Charizard\"]", s0.getJSONObject("options").getJSONArray("switches").toString());
        assertEquals("Basculegion", s1.getString("to"));
        assertTrue(s1.getJSONObject("options").getBoolean("maybeTrapped"));
    }

    @Test public void allyTargetsAndNoTarget() throws Exception {
        begin();
        feed(false, turn(4), "|turn|1");
        send("move 2 -2, move 1");
        JSONArray s = choice(0).getJSONArray("slots");
        assertEquals("ally-2", s.getJSONObject(0).getString("target"));
        assertTrue(s.getJSONObject(1).isNull("target"));
        assertTrue(s.getJSONObject(1).has("target"));
    }

    @Test public void previewListsOnlyTheFourPicked() throws Exception {
        begin();
        JSONObject side = side(false);
        side.getJSONArray("pokemon").put(mon("Inci", "Incineroar", false, false)).put(mon("Milo", "Milotic", false, false));
        feed(false, "|request|" + new JSONObject().put("rqid", 2).put("teamPreview", true).put("maxChosenTeamSize", 4).put("side", side));
        send("team 315246");
        JSONObject c = choice(0);
        assertEquals("preview", c.getString("kind"));
        assertEquals(0, c.getInt("turn"));
        assertEquals("team 315246", c.getString("raw"));
        assertEquals("[\"Basculegion\",\"Garchomp\",\"Incineroar\",\"Whimsicott\"]", c.getJSONArray("picks").toString());
        assertEquals(6, c.getJSONObject("options").getJSONArray("team").length());
    }

    @Test public void aFaintIsAReplaceAndASwitchMoveIsAPivot() throws Exception {
        begin();
        feed(false, forced(6, true));
        send("switch 3, pass");
        feed(false, forced(8, false));
        send("switch 4, pass");
        assertEquals("replace", choice(0).getString("kind"));
        assertEquals("pivot", choice(1).getString("kind"));
        assertEquals("pass", choice(1).getJSONArray("slots").getJSONObject(1).getString("do"));
    }

    @Test public void theClockRunsOnAfterAnUndo() throws Exception {
        begin();
        feed(false, turn(4), "|turn|1");
        now += 3000; send("move 2 1, move 1");
        now += 1000; cap.undo();
        now += 4000; send("move 2 2, move 1");
        assertEquals("4undone", states());
        assertEquals(8000, choice(1).getLong("ms"));
    }

    @Test public void aRefusedUndoBringsTheChoiceBack() throws Exception {
        for (String why : new String[]{"Can't undo: A trapping/disabling effect would cause undo to leak information", "Sorry, too late to cancel; the next turn has already started", "There's nothing to cancel"}) {
            events.clear();
            begin();
            int rq = why.length();
            feed(false, turn(rq), "|turn|1");
            send("move 2 1, move 1");
            cap.undo();
            feed(false, turn(rq + 100)); // the turn may have been played by the time the answer comes
            feed(false, "|error|[Invalid choice] " + why);
            assertEquals(rq + "undone " + rq + "sent", states());
        }
    }

    @Test public void aChoiceAfterARefusedUndoIsTheRejectedOne() throws Exception {
        begin();
        feed(false, turn(4), "|turn|1");
        CoachCapture.Attempt first = send("move 2 1, move 1");
        cap.undo();
        now += 500;
        CoachCapture.Attempt second = send("move 2 2, move 1");
        feed(false, "|error|[Invalid choice] Can't undo: A trapping/disabling effect would cause undo to leak information");
        feed(false, "|error|[Invalid choice] There's nothing to choose");
        assertEquals("sent", first.state);
        assertEquals("rejected", second.state);
        assertEquals(first.at, of("state").get(1).getLong("at"));
        assertEquals(second.at, of("state").get(2).getLong("at"));
    }

    @Test public void anUnavailableChoiceIsRejectedAndTheNewRequestHasItsOwnClock() throws Exception {
        begin();
        feed(false, turn(4), "|turn|1");
        now += 9000; send("switch 3, move 1");
        feed(false, "|error|[Unavailable choice] Can't switch: The active Pokémon is trapped");
        feed(false, turn(5));
        now += 2000; send("move 2 1, move 1");
        assertEquals("4rejected", states());
        assertEquals(5, choice(1).getInt("rqid"));
        assertEquals(2000, choice(1).getLong("ms"));
    }

    @Test public void aReconnectKeepsTheClockOfTheSameRequest() throws Exception {
        begin();
        feed(false, turn(4), "|turn|1");
        now += 6000; cap.interrupt();
        b = new Battle(ROOM);
        feed(true, "|init|battle", "|t:|1798255826", "|player|p1|Alder", "|player|p2|Bianca", "|start", "|turn|1");
        feed(false, turn(4));
        now += 1000; send("move 2 1, move 1");
        assertEquals(7000, choice(0).getLong("ms"));
        assertTrue(choice(0).getBoolean("interrupted"));
        assertEquals(1, of("meta").size());
    }

    @Test public void aRequestMadeWhileAwayHasNoTime() throws Exception {
        begin();
        feed(false, turn(4), "|turn|1");
        send("move 2 1, move 1");
        b = new Battle(ROOM);
        feed(true, "|init|battle", "|player|p1|Alder", "|player|p2|Bianca", "|start", "|turn|2");
        feed(false, turn(6));
        send("move 2 1, move 1");
        assertFalse(choice(1).has("ms"));
        assertFalse(choice(1).has("firstSelectionMs"));
        feed(false, turn(8), "|turn|3");
        now += 1500; send("move 2 1, move 1");
        assertEquals(1500, choice(2).getLong("ms"));
    }

    @Test public void joiningPartWayLeavesTheTeamOut() throws Exception {
        feed(true, "|init|battle", "|t:|1798255826", "|player|p1|Alder", "|player|p2|Bianca", "|start", "|turn|5");
        feed(false, turn(12));
        assertFalse(of("meta").get(0).has("team"));
    }

    @Test public void trainingTimeAndChangesAreCounted() throws Exception {
        begin();
        feed(false, turn(4), "|turn|1");
        cap.select();
        cap.training(true); cap.training(true); // drawn twice
        now += 2000; cap.change();              // back to the moves
        now += 5000; cap.training(true);
        now += 1000; send("move 2 1, move 1");
        cap.interrupt();                        // after sending: no matter
        JSONObject c = choice(0);
        assertTrue(c.getBoolean("calls"));
        assertEquals(3000, c.getLong("trainingMs"));
        assertEquals(1, c.getInt("selectionChanges"));
        assertFalse(c.getBoolean("interrupted"));
        feed(false, turn(6), "|turn|2");
        send("move 2 1, move 1");
        assertFalse(choice(1).getBoolean("calls"));
        assertEquals(0, choice(1).getInt("selectionChanges"));
    }

    @Test public void aChoiceThatNeverLeftThePhoneIsRejected() throws Exception {
        begin();
        feed(false, turn(4), "|turn|1");
        cap.unsent(send("move 2 1, move 1"));
        assertEquals("4rejected", states());
    }

    @Test public void turnResolvingWithoutAnUndoResponseKeepsTheOriginal() throws Exception {
        begin();
        feed(false, turn(4), "|turn|1");
        send("move 2 1, move 1");
        cap.undo();
        feed(false, "|turn|2", turn(5));
        assertEquals("4undone 4sent", states());
    }
    @Test public void reconnectShowsAChoiceThatWasNeverCancelled() throws Exception {
        begin();
        feed(false, turn(4), "|turn|1");
        send("move 2 1, move 1");
        cap.undo();
        feed(true, "|init|battle", turn(4), "|sentchoice|move 2 1, move 1");
        assertEquals("4undone 4sent", states());
    }
}
