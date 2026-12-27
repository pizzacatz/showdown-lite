package dev.showdown.lite;

import android.content.SharedPreferences;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * Hears one battle of yours and passes on each choice you send, how long it took and what became of it
 * (CoachStore keeps it). It shows nothing and does no file work. One object lasts for the whole battle room, also
 * across a reconnect, so a request the server sends again keeps the clock it started with. Main thread only.
 *
 * Events: {"type":"choice","choice":{…}}, {"type":"meta",…} with only what is new, and
 * {"type":"state","rqid":…,"state":"sent|undone|rejected","at":…}. "at" names the exact attempt: an undo the
 * server refuses can bring back an attempt that isn't the request's last one.
 */
final class CoachCapture {
    /** One choice handed to the server. */
    static final class Attempt {
        final int rqid;
        final long at;
        final String raw;
        String state = "sent";
        Attempt(int rqid, long at, String raw) { this.raw = raw; this.rqid = rqid; this.at = at; }
    }

    final String room;
    private final BiConsumer<String, JSONObject> out;
    private final Function<Battle, JSONObject> teamOf;
    private final LongSupplier wall, mono;

    // the battle
    private boolean seen, late, teamDone;
    private long start = -1;
    private String side = "", p1 = "", p2 = "";
    private final List<Attempt> attempts = new ArrayList<>();
    private Attempt undoing; // the attempt the last /undo was for, until the server is known to have refused it

    // the request being answered
    private int rqid = Integer.MIN_VALUE;
    private long requestAt = -1;    // mono; -1 = it was made while the app wasn't there to see it
    private boolean clockUnknown;   // the next request was already waiting when the app (re)joined
    private boolean open, asked, interrupted;
    private long firstAt = -1, trainAt = -1, trainMs;
    private int changes;

    CoachCapture(String room, BiConsumer<String, JSONObject> out, Function<Battle, JSONObject> teamOf, LongSupplier wall, LongSupplier mono) {
        this.room = room;
        this.out = out;
        this.teamOf = teamOf;
        this.wall = wall;
        this.mono = mono;
    }

    static CoachCapture live(String room, SharedPreferences p) {
        return new CoachCapture(room, CoachStore::record, b -> sentTeam(p, b), System::currentTimeMillis, SystemClock::elapsedRealtime);
    }

    // ---------- what the server says ----------

    /** After the battle has read these lines. init: the room's whole log came (a new battle, or a reconnect). */
    void update(Battle b, String[] lines, int from, boolean init, boolean onScreen) {
        try {
            boolean request = false;
            if (init) {
                boolean underWay = false;
                for (int i = from; i < lines.length; i++)
                    if (lines[i].equals("|start") || lines[i].startsWith("|turn|")) { underWay = true; break; }
                if (!seen) late = underWay;
                clockUnknown = seen || underWay;
                seen = true;
            }
            for (int i = from; i < lines.length; i++) {
                String l = lines[i];
                if (undoing != null && undoing.rqid == b.rqid && l.equals("|sentchoice|" + undoing.raw))
                    undoRefused();
                // A turn can resolve before /undo gets to the server, without a separate error.
                if (!init && undoing != null && undoing == attempts.get(attempts.size() - 1)
                        && (l.startsWith("|move|") || l.startsWith("|switch|") || l.startsWith("|turn|")
                        || l.equals("|start") || l.startsWith("|cant|"))) undoRefused();
                if (start < 0 && l.startsWith("|t:|")) {
                    try { start = Long.parseLong(l.substring(4).trim()); } catch (NumberFormatException ignored) { }
                } else if (l.startsWith("|error|")) error(l.substring(7));
                else if (l.startsWith("|request|") && l.length() > 9) request = true;
            }
            if (b.request == null) return; // watching: not ours to record
            if (request) request(b, onScreen);
            meta(b);
        } catch (RuntimeException | JSONException ignored) { } // recording never gets in the way of the battle
    }

    private void request(Battle b, boolean onScreen) {
        boolean unknown = clockUnknown;
        clockUnknown = false;
        if (b.rqid == rqid) return; // sent again after a reconnect: the same decision, the same clock
        rqid = b.rqid;
        requestAt = unknown ? -1 : mono.getAsLong();
        open = !b.request.optBoolean("wait");
        asked = false;
        interrupted = open && (unknown || !onScreen);
        firstAt = trainAt = -1;
        trainMs = 0;
        changes = 0;
    }

    private void meta(Battle b) throws JSONException {
        JSONObject m = new JSONObject();
        if (start >= 0 && !startSent) { m.put("start", start); startSent = true; }
        if (b.me != null && !b.me.equals(side)) m.put("side", side = b.me);
        if (!b.p1.name.isEmpty() && !b.p1.name.equals(p1)) m.put("p1", p1 = b.p1.name);
        if (!b.p2.name.isEmpty() && !b.p2.name.equals(p2)) m.put("p2", p2 = b.p2.name);
        if (!teamDone) {
            teamDone = true;
            // Joined part-way (the app was restarted): the team was written down when the battle began, and the
            // one sent last by now need not be this battle's.
            JSONObject t = late ? null : teamOf.apply(b);
            if (t != null) m.put("team", t);
        }
        if (m.length() > 0) out.accept(room, m.put("type", "meta"));
    }
    private boolean startSent;

    /** The server refused a choice, or refused to take one back. */
    private void error(String text) {
        if (!text.startsWith("[Invalid choice]") && !text.startsWith("[Unavailable choice]")) return;
        String t = text.toLowerCase(java.util.Locale.ROOT).replace('’', '\'');
        if (t.contains("undo") || t.contains("nothing to cancel") || t.contains("too late to cancel")) {
            undoRefused();
            return;
        }
        Attempt a = attempts.isEmpty() ? null : attempts.get(attempts.size() - 1);
        if (a == null || !(a.state.equals("sent") || a == undoing)) return;
        reject(a);
    }

    private void reject(Attempt a) {
        if (a == undoing) undoing = null;
        state(a, "rejected");
        if (a.rqid == rqid) open = true;
    }

    /** The choice taken back stands after all: the undo came too late, or never left the phone. */
    void undoRefused() {
        Attempt a = undoing;
        undoing = null;
        if (a == null || !a.state.equals("undone")) return;
        state(a, "sent");
        if (a.rqid == rqid) open = false;
    }

    private void state(Attempt a, String s) {
        if (a.state.equals(s)) return;
        a.state = s;
        try { out.accept(room, new JSONObject().put("type", "state").put("rqid", a.rqid).put("state", s).put("at", a.at)); }
        catch (RuntimeException | JSONException ignored) { }
    }

    // ---------- what you do ----------

    /** Something was picked (a move, a target, a switch, a place at team preview). */
    void select() { if (open && firstAt < 0) firstAt = mono.getAsLong(); }

    /** A pick was taken back before anything was sent. */
    void change() { training(false); if (open) changes++; }

    /** Team preview asked for their lead: beside your own picks, so it has no time of its own. */
    void askedLead() { if (open) asked = true; }

    /** The training calls came on screen (true), or went without the turn being sent. */
    void training(boolean on) {
        if (on) {
            if (!open) return;
            asked = true;
            if (trainAt < 0) trainAt = mono.getAsLong();
        } else if (trainAt >= 0) {
            trainMs += mono.getAsLong() - trainAt;
            trainAt = -1;
        }
    }

    /** The app left the screen or the connection was lost: it counts only while you still have to choose. */
    void interrupt() { if (open) interrupted = true; }

    void undo() {
        if (attempts.isEmpty()) return;
        Attempt a = attempts.get(attempts.size() - 1);
        if (a.rqid != rqid || !a.state.equals("sent")) return;
        undoing = a;
        state(a, "undone");
        open = true;
    }

    /** The message could not be sent: the server never had this choice. */
    void unsent(Attempt a) { if (a != null && !a.state.equals("rejected")) reject(a); }

    /** A choice goes to the server. Returns its attempt (for unsent), or null if it couldn't be recorded. */
    Attempt submit(Battle b, String raw, int mode, String focus, String focusKey) {
        try {
            if (b.request == null) return null;
            long now = mono.getAsLong();
            training(false);
            if (firstAt < 0) firstAt = now;
            Attempt a = new Attempt(b.rqid, wall.getAsLong(), raw);
            JSONObject c = new JSONObject();
            String kind = kind(b.request);
            c.put("rqid", b.rqid).put("turn", kind.equals("preview") ? 0 : b.turn).put("kind", kind).put("raw", raw);
            try { describe(c, b.request, raw); } catch (RuntimeException | JSONException ignored) { } // an unusual choice: raw still says it
            c.put("at", a.at);
            if (requestAt >= 0 && b.rqid == rqid) c.put("ms", now - requestAt).put("firstSelectionMs", firstAt - requestAt);
            int left = b.timeLeft();
            if (left >= 0) c.put("left", left);
            c.put("calls", asked);
            if (asked && !kind.equals("preview")) c.put("trainingMs", trainMs);
            c.put("selectionChanges", changes).put("interrupted", interrupted).put("mode", mode);
            if (focus != null && !focus.isEmpty()) c.put("focus", focus);
            if (focusKey != null && !focusKey.isEmpty()) c.put("focusKey", focusKey);
            if (b.request.optBoolean("update")) c.put("update", true); // the server corrected the request after refusing a choice
            c.put("state", a.state);
            attempts.add(a);
            open = false;
            out.accept(room, new JSONObject().put("type", "choice").put("choice", c));
            return a;
        } catch (RuntimeException | JSONException e) { return null; }
    }

    // ---------- reading a request ----------

    private static String species(JSONObject p) { return p == null ? "" : p.optString("details").split(",")[0]; }
    private static boolean fainted(JSONObject p) { return p == null || p.optString("condition").endsWith("fnt"); }

    private static JSONArray mons(JSONObject req) {
        JSONObject s = req.optJSONObject("side");
        JSONArray a = s == null ? null : s.optJSONArray("pokemon");
        return a == null ? new JSONArray() : a;
    }

    /** preview, turn, replace (someone fainted) or pivot (a switch in the middle of a turn, or Revival Blessing). */
    static String kind(JSONObject req) {
        if (req.optBoolean("teamPreview")) return "preview";
        JSONArray fs = req.optJSONArray("forceSwitch");
        if (fs == null) return "turn";
        JSONArray mons = mons(req);
        for (int i = 0; i < fs.length(); i++) {
            JSONObject p = mons.optJSONObject(i);
            if (fs.optBoolean(i) && p != null && fainted(p) && !p.optBoolean("reviving")) return "replace";
        }
        return "pivot";
    }

    private static void describe(JSONObject c, JSONObject req, String raw) throws JSONException {
        JSONArray mons = mons(req);
        if (req.optBoolean("teamPreview")) {
            JSONArray six = new JSONArray(), picks = new JSONArray();
            for (int i = 0; i < mons.length(); i++) six.put(species(mons.optJSONObject(i)));
            int max = req.optInt("maxChosenTeamSize", 0);
            c.put("options", new JSONObject().put("team", six).put("pick", max > 0 && max <= mons.length() ? max : mons.length()));
            String order = raw.substring(raw.indexOf(' ') + 1).trim(); // the picks, then the rest of the team
            for (int i = 0; i < order.length() && (max <= 0 || i < max); i++) picks.put(species(mons.getJSONObject(order.charAt(i) - '1')));
            c.put("picks", picks);
            return;
        }
        JSONArray act = req.optJSONArray("active"), slots = new JSONArray();
        boolean forced = req.has("forceSwitch");
        String[] parts = raw.split(",");
        for (int i = 0; i < parts.length; i++) {
            JSONObject self = mons.optJSONObject(i), a = act == null ? null : act.optJSONObject(i), s = new JSONObject();
            String[] w = parts[i].trim().split(" ");
            if (self != null) s.put("mon", species(self));
            s.put("do", w[0]);
            if (w[0].equals("switch")) {
                s.put("to", species(mons.getJSONObject(Integer.parseInt(w[1]) - 1)));
                if (self != null && self.optBoolean("reviving")) s.put("revive", true);
            } else if (w[0].equals("move")) {
                JSONArray mv = a == null ? null : a.optJSONArray("moves");
                JSONObject m = mv == null ? null : mv.optJSONObject(Integer.parseInt(w[1]) - 1);
                s.put("move", m == null ? JSONObject.NULL : m.optString("move"));
                Object target = JSONObject.NULL;
                boolean mega = false;
                for (int k = 2; k < w.length; k++) {
                    if (w[k].equals("1") || w[k].equals("2")) target = "foe-" + w[k];
                    else if (w[k].equals("-1") || w[k].equals("-2")) target = "ally" + w[k];
                    else if (w[k].equals("mega")) mega = true;
                    else if (w[k].equals("terastallize")) s.put("tera", true);
                    else if (w[k].equals("dynamax")) s.put("dynamax", true);
                }
                s.put("target", target).put("mega", mega);
            }
            if (!w[0].equals("pass")) s.put("options", options(mons, self, forced ? null : a));
            slots.put(s);
        }
        c.put("slots", slots);
    }

    /** What this slot could have done, by the server's request. active is null for a forced switch. */
    private static JSONObject options(JSONArray mons, JSONObject self, JSONObject active) throws JSONException {
        JSONObject o = new JSONObject();
        if (active != null) {
            JSONArray in = active.optJSONArray("moves"), moves = new JSONArray();
            if (in != null) for (int i = 0; i < in.length(); i++) {
                JSONObject m = in.optJSONObject(i);
                if (m == null) continue;
                JSONObject x = new JSONObject().put("move", m.optString("move"));
                if (m.has("target")) x.put("target", m.optString("target"));
                if (m.has("pp")) x.put("pp", m.optInt("pp"));
                Object d = m.opt("disabled");
                if (Boolean.TRUE.equals(d) || (d instanceof String && !((String) d).isEmpty())) x.put("disabled", true);
                moves.put(x);
            }
            o.put("moves", moves);
            for (String k : new String[]{"trapped", "maybeTrapped", "maybeDisabled", "maybeLocked"}) if (active.optBoolean(k)) o.put(k, true);
            if (active.optBoolean("canMegaEvo")) o.put("canMega", true);
            String tera = active.optString("canTerastallize", "");
            if (!tera.isEmpty() && !tera.equals("false")) o.put("canTera", tera);
        }
        boolean revive = self != null && self.optBoolean("reviving");
        JSONArray sw = new JSONArray();
        if (active == null || !active.optBoolean("trapped")) for (int i = 0; i < mons.length(); i++) {
            JSONObject p = mons.optJSONObject(i);
            if (p != null && (revive ? fainted(p) : !fainted(p) && !p.optBoolean("active"))) sw.put(species(p));
        }
        return o.put("switches", sw);
    }

    /**
     * The team sent for this battle: {id, v, text}; empty where the format gives you one; null when it isn't
     * known, also when the last team sent isn't the one in the battle (the search was made on another device).
     */
    static JSONObject sentTeam(SharedPreferences p, Battle b) {
        if (!Formats.needsTeam(b.formatId())) return new JSONObject();
        Teams.T t = Teams.sent(p);
        if (t == null) return null;
        Set<String> have = new HashSet<>();
        for (Team.Set s : t.sets()) have.add(TrainCalls.baseId(s.species));
        JSONArray mons = mons(b.request);
        if (mons.length() == 0) return null;
        for (int i = 0; i < mons.length(); i++) if (!have.contains(TrainCalls.baseId(species(mons.optJSONObject(i))))) return null;
        String[] fp = Ledger.fingerprint(t.text);
        try { return new JSONObject().put("id", t.id).put("v", fp == null ? "" : fp[0]).put("text", t.text); }
        catch (JSONException e) { return null; }
    }
}
