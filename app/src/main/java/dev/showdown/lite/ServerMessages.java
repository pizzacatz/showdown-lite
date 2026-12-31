package dev.showdown.lite;

import android.content.SharedPreferences;
import android.text.SpannableStringBuilder;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** What the server sends: global messages, private messages, best-of sets and each battle room's lines, and what follows a battle update. Works on MainActivity's state. */
final class ServerMessages {
    private final MainActivity host;
    private final SharedPreferences prefs;

    ServerMessages(MainActivity host, SharedPreferences prefs) {
        this.host = host;
        this.prefs = prefs;
    }

    void handleMessage(String data) {
        String[] lines = data.split("\n");
        int start = 0;
        String room = "";
        if (lines.length > 0 && lines[0].startsWith(">")) { room = lines[0].substring(1).trim(); start = 1; }
        if (room.startsWith("battle-") || room.startsWith("game-")) {
            if (lines.length > start && lines[start].startsWith("|deinit")) { roomsSeen.remove(room); roomsAsked.remove(room); } else roomsSeen.add(room);
        }
        if (room.startsWith("battle-")) { onBattleMessage(room, lines, start); return; }
        if (room.startsWith("game-bestof")) { onBestOfMessage(room, lines, start); return; }
        for (int i = start; i < lines.length; i++) onGlobal(lines[i]);
    }

    // ---- best-of sets (Bo3 formats): the parent room "game-bestof3-…" holds the set; each game is a battle room ----
    /** The set waiting for "I'm ready" between games: its room, the command Showdown's button sends, the next game. */
    String boRoom, boReadyCmd;
    int boNextGame;
    boolean boReadySent;
    /** Sets that are over (room -> winner's name, "" = tie), e.g. after a player forfeits the whole set. */
    final java.util.Map<String, String> boEnded = new java.util.HashMap<>();
    static final java.util.regex.Pattern BO_READY = java.util.regex.Pattern.compile("ready for game (\\d+)"),
            BO_CMD = java.util.regex.Pattern.compile("name=\"send\" value=\"([^\"]+)\"");

    void onBestOfMessage(String room, String[] lines, int start) {
        for (int i = start; i < lines.length; i++) {
            String l = lines[i];
            if (l.startsWith("|c|~|/uhtml controls,")) {
                String html = l.substring(21);
                if (html.trim().isEmpty()) { if (room.equals(boRoom)) { boReadyCmd = null; boReadySent = false; } continue; }
                java.util.regex.Matcher g = BO_READY.matcher(html), c = BO_CMD.matcher(html);
                boRoom = room;
                boNextGame = g.find() ? Integer.parseInt(g.group(1)) : 0;
                boReadySent = html.contains("disabled");
                if (c.find()) boReadyCmd = c.group(1).replace("&#44;", ",");
                else if (!boReadySent) boReadyCmd = null;
            } else if (l.startsWith("|win|") || l.equals("|tie") || l.startsWith("|tie|")) {
                boEnded.put(room, l.startsWith("|win|") ? l.substring(5) : "");
                // Also when a player gave up the rest of the set: the games alone wouldn't say it is over.
                String sw = boEnded.get(room);
                History.setSetResult(prefs, room, sw.isEmpty() ? 'T' : Login.toId(sw).equals(Login.toId(host.username)) ? 'W' : 'L');
                if (room.equals(boRoom)) { boRoom = null; boReadyCmd = null; }
            } else if (l.startsWith("|deinit")) {
                boEnded.remove(room);
                if (room.equals(boRoom)) { boRoom = null; boReadyCmd = null; }
            }
        }
        host.refresh();
    }

    /** Taps Showdown's "I'm ready!" for the next game of the set. */
    void confirmReady() {
        if (boReadyCmd == null) return;
        host.send("|" + boReadyCmd);
        boReadySent = true;
        host.refresh();
    }

    /** True while this battle is a game of a set that isn't decided yet. */
    boolean midSet(Battle b) { return b != null && b.isBestOf() && !setOver(b); }

    boolean setOver(Battle b) { return b.seriesOver() || (b.ended && b.bestOfRoom != null && boEnded.containsKey(b.bestOfRoom)); }

    /** Game rooms this connection has heard from (the server puts you in your own games), and ones already asked for. */
    final java.util.Set<String> roomsSeen = new java.util.HashSet<>(), roomsAsked = new java.util.HashSet<>();

    /**
     * Joins one of your games the server lists, once, and only if it hasn't put you in it itself. It does that
     * when a game starts, so asking again was a wasted message every time the list changed: in a best-of-three
     * those added up between games and the server began refusing messages.
     */
    void joinGame(String room) {
        if (roomsSeen.contains(room) || !roomsAsked.add(room)) return;
        // Just connected: rejoin at once. Otherwise give the server a moment to bring the room itself.
        boolean fresh = System.currentTimeMillis() - connectedAt < 5000;
        if (fresh) { host.send("|/join " + room); return; }
        host.main.postDelayed(() -> { if (!host.destroyed && host.connected && !roomsSeen.contains(room)) host.send("|/join " + room); }, 1200);
    }

    long connectedAt;

    final LadderBots ladderBots = new LadderBots();

    /** Opts in to or out of ladder bots when the server's setting isn't the option's. Before any search, which keeps the setting it started with. */
    void syncBots() {
        String c = host.named ? ladderBots.command(host.opt("allowBots", false)) : null;
        if (c != null) host.send(c);
    }

    void onGlobal(String line) {
        if (line.startsWith("|challstr|")) {
            host.challstr = line.substring(10);
            host.signIn.autoLogin();
        } else if (line.startsWith("|formats|")) {
            prefs.edit().putString("formatsRaw", line).apply();
            Formats.parse(line);
            host.refresh();
        } else if (line.startsWith("|updateuser|")) {
            String[] a = line.substring(12).split("\\|");
            host.username = stripRank(a[0]);
            host.named = a.length > 1 && a[1].equals("1");
            if (host.named) { host.reloginRounds = 0; host.relogin = false; }
            host.signIn.trnPending = false;
            if (host.pendingSearch != null && System.currentTimeMillis() - host.signIn.pendingSearchAt > 60000) host.pendingSearch = null; // asked for too long ago to still be wanted
            host.sendSceneOpts();
            ladderBots.onUpdateUser(line, host.named);
            syncBots();
            if (host.named && host.pendingSearch != null) { String f = host.pendingSearch; host.pendingSearch = null; host.matchmaking.search(f); }
            host.fetchRatings();
            if (host.named) host.matchmaking.queryFriends();
            host.refresh();
        } else if (line.startsWith("|updatesearch|")) {
            try {
                JSONObject o = new JSONObject(line.substring(14));
                JSONArray s = o.optJSONArray("searching");
                host.searching = s != null && s.length() > 0;
                String f = host.searching ? s.optString(0, host.lastFormat) : null;
                if (f != null && !f.equals(host.searchingFmt)) host.searchStart = System.currentTimeMillis();
                host.searchingFmt = f;
                JSONObject games = o.optJSONObject("games");
                if (games != null) for (Iterator<String> it = games.keys(); it.hasNext(); ) {
                    String room = it.next();
                    if (host.battle == null || host.battle.ended) joinGame(room);
                    else if ((room.equals(host.battle.room) || room.equals(host.battle.bestOfRoom)) && !roomsSeen.contains(room) && roomsAsked.add(room))
                        host.send("|/join " + room); // back after a lost connection: into the battle at once, not when the server gets to it
                }
            } catch (Exception ignored) { }
            host.refresh();
        } else if (line.startsWith("|queryresponse|userdetails|")) {
            if (Friends.onDetails(line.substring(27)) != null) {
                if (host.homeMode == MainActivity.M_CHALLENGE) host.builtMode = -1;
                host.refresh();
            }
        } else if (line.startsWith("|updatechallenges|")) {
            try {
                JSONObject o = new JSONObject(line.substring(18));
                host.challengesFrom = o.optJSONObject("challengesFrom");
                JSONObject to = o.optJSONObject("challengeTo");
                host.challengeTo = to == null ? null : to.optString("to", null);
                host.challengeToFmt = to == null ? null : to.optString("format", "");
            } catch (Exception ignored) { }
            if (host.homeMode == MainActivity.M_CHALLENGE) host.builtMode = -1;
            host.refresh();
        } else if (line.startsWith("|popup|")) {
            String msg = Battle.stripHtml(line.substring(7).replaceFirst("^\\|html\\|", "").replace("||", "\n")).trim();
            java.util.regex.Matcher link = java.util.regex.Pattern.compile("https?://replay\\S+").matcher(msg);
            if (link.find()) { // uploaded replay: quietly noted in the log, no popup or clipboard
                host.addLog("Replay uploaded: " + link.group(), Battle.K_MINOR);
                return;
            }
            if (System.currentTimeMillis() - host.teamPages.teamCheckAt < 20000 && (msg.contains("valid for") || msg.contains("rejected"))) {
                host.teamPages.teamCheckAt = 0;
                new Sheet(host)
                        .setTitle(msg.contains("rejected") ? "Team not legal" : "Team is legal")
                        .setMessage(msg).setPositiveButton("OK", null).show();
                return;
            }
            host.addLog(msg, Battle.K_ERR);
            host.notice(msg);
        } else if (line.startsWith("|nametaken|")) {
            String[] a = line.substring(11).split("\\|", 2);
            String msg = a.length > 1 ? a[1] : "Name unavailable";
            host.loginInfo.setText(msg);
            host.addLog(msg, Battle.K_ERR);
            host.notice(msg);
            host.signIn.trnPending = false;
            if (!host.relogin) host.pendingSearch = null;
            // After a dropped connection the server can still hold the old one for a while, and a name without
            // a password can't be taken over from it. That left you logged out (mid-battle: out of the battle, with
            // the timer running) until you logged in by hand. The server allows three tries at a name in two minutes on
            // one connection, so: two more tries, spaced out, then a fresh connection (which starts the count
            // again), a few times over.
            if (host.relogin && !host.named && host.connected) { // only to get back a login this session had: never for a name typed in by hand
                if (!msg.startsWith("You must wait") && host.reloginTries < 2) {
                    host.main.postDelayed(() -> { if (!host.destroyed && host.connected && !host.named && host.challstr != null) host.signIn.autoLogin(); }, ++host.reloginTries == 1 ? 6000 : 12000);
                } else if (host.reloginRounds++ < 5) {
                    host.main.postDelayed(() -> { if (!host.destroyed && host.connected && !host.named) host.reconnectNow("logging in again"); }, 10000);
                } else host.relogin = false;
            }
        } else if (line.startsWith("|pm|")) {
            String[] a = line.substring(4).split("\\|", 3);
            if (a.length == 3) onPm(stripRank(a[0]), stripRank(a[1]), a[2]);
        } else if (line.startsWith("|raw|") || line.startsWith("|html|")) {
            host.addLog(Battle.stripHtml(line.substring(line.indexOf('|', 1) + 1)), Battle.K_MINOR);
        } else if (line.startsWith("|error|")) {
            host.addLog(line.substring(7), Battle.K_ERR);
            host.notice(line.substring(7));
        }
    }

    /** Showdown prefixes user names with a one-char rank (' ' for regular users). */
    static String stripRank(String s) {
        if (!s.isEmpty() && " +%@*&~#^!☆★‽".indexOf(s.charAt(0)) >= 0) s = s.substring(1);
        return s.trim();
    }

    void onPm(String from, String to, String msg) {
        if (msg.startsWith("/error ")) {
            host.addLog(msg.substring(7), Battle.K_ERR);
            host.toast(msg.substring(7));
        } else if (msg.startsWith("/challenge")) {
            // "/challenge fmt|…" opens a challenge between the two; a bare "/challenge" ends it (accepted,
            // declined or cancelled), and the server may send that one either way round.
            boolean mine = Login.toId(from).equals(Login.toId(host.username));
            String other = mine ? to : from;
            String fmt = msg.substring(10).trim().split("\\|")[0];
            try {
                if (host.challengesFrom == null) host.challengesFrom = new JSONObject();
                if (fmt.isEmpty()) {
                    for (Iterator<String> it = host.challengesFrom.keys(); it.hasNext(); )
                        if (Login.toId(it.next()).equals(Login.toId(other))) it.remove();
                    if (host.challengeTo != null && Login.toId(other).equals(Login.toId(host.challengeTo))) host.challengeTo = null;
                } else if (mine) { host.challengeTo = other; host.challengeToFmt = fmt; }
                else host.challengesFrom.put(other, fmt);
            } catch (Exception ignored) { }
            if (host.homeMode == MainActivity.M_CHALLENGE) host.builtMode = -1; // the page shows pending challenges
            host.refresh();
        } else if (msg.startsWith("/raw ") || msg.startsWith("/html ") || msg.startsWith("/text ")) {
            host.addLog(Battle.stripHtml(msg.substring(msg.indexOf(' ') + 1)), Battle.K_MINOR);
        } else if (!msg.startsWith("/")) {
            host.addLog("[PM] " + from + " → " + to + ": " + msg, Battle.K_CHAT);
            if (!Login.toId(from).equals(Login.toId(host.username))) host.notice("Message from " + from + ": " + msg);
        }
    }

    void onBattleMessage(String room, String[] lines, int start) {
        boolean init = false;
        for (int i = start; i < lines.length && i < start + 3; i++) if (lines[i].startsWith("|init|")) init = true;
        boolean deinit = lines.length > start && lines[start].startsWith("|deinit");
        if ((host.battle == null || !host.battle.room.equals(room)) && (deinit || (!init && host.battle == null))) return; // a room we already left
        // The server sends a room's whole log again when the connection was lost and made again. Feeding it on
        // top of what is already here showed everything so far twice (at team preview: the format, twice) and
        // counted it twice, so the battle is started over from that log instead.
        boolean again = init && host.battle != null && host.battle.room.equals(room);
        boolean oldEnded = again && host.battle.ended, oldRequest = again && host.battle.request != null;
        if (host.battle == null || !host.battle.room.equals(room) || again) {
            if (host.battle != null && !host.battle.ended && !init) return; // one battle at a time
            if (!init && host.battle != null) return;
            if (host.battle != null && !again) host.send("|/leave " + host.battle.room); // the finished battle (a rematch starting from its screen)
            host.battle = new Battle(room);
            host.battle.myName = host.username;
            if (host.capture == null || !host.capture.room.equals(room)) host.capture = CoachCapture.live(room, prefs); // the same room again keeps its clocks
            host.train = new Train();
            host.calls = new ArrayList<>();
            host.callsKey = "";
            host.callsSent = Integer.MIN_VALUE;
            if (!again) { host.leadCall.clear(); host.leadGraded = false; host.leadRoom = room; }
            host.applyMode();
            host.battleRaw.clear();
            if (host.scene == null) host.warmScene();
            if (host.scene != null) host.scene.textReset();
            host.pickRqid = Integer.MIN_VALUE;
            host.compact = new CompactLog();
            host.richLog = new RichLog();
            host.richLog.history = host.battleRaw;
            host.battle.tap = host.richLog;
            host.clearLog();
            if (host.overlay != MainActivity.OV_NONE && !again) host.closeOverlay();
        }
        if (lines.length > start && lines[start].startsWith("|deinit")) {
            if (!host.battle.ended && host.battle.request != null) CoachStore.changed(room); // closed without a result
            host.battle = null;
            if (host.scene != null) host.scene.stop();
            host.refresh();
            return;
        }
        final SpannableStringBuilder chunk = new SpannableStringBuilder();
        final List<String> text = new ArrayList<>();
        // After a reconnect it is still the same battle: no "battle found" alert, and no second record of its end.
        boolean wasEnded = again ? oldEnded : host.battle.ended, hadRequest = again ? oldRequest : host.battle.request != null;
        int prevRqid = host.battle.rqid;
        if (host.richLog != null) host.richLog.begin(host.battle);
        final int turn0 = host.battle.turn;
        java.util.Map<Battle.Mon, int[][]> known0 = null;
        if (!init) try { known0 = host.trainCalls.knownAll(); } catch (RuntimeException ignored) { }
        boolean graded = false;
        if (host.train != null) for (int i = start; i < lines.length; i++) graded |= host.train.line(lines[i]);
        host.battle.feed(lines, start, (t, k) -> host.styleLine(chunk, t, k), text);
        if (host.capture != null) host.capture.update(host.battle, lines, start, init, host.resumed);
        if (graded && host.mode() != Train.EVENT) Train.save(host, host.battle.formatId(), host.train.last, room, host.train.lastTurn, host.mode());
        final RichLog.Note[] notes = host.richLog == null ? null : host.richLog.notes(text.size());
        // What the training tools add to the turn that just played: kept beside the battle for its replay,
        // and written into the log now (not in Event, which shows nothing extra while it is played).
        List<String> noteLines = new ArrayList<>();
        if (!init) {
            int md = host.mode();
            if (graded && md != Train.EVENT) for (Train.Call c : host.train.last) if (c.done()) { String t = Train.text(c); Marks.add(host, room, host.train.lastTurn, Marks.CALL, t); noteLines.add(t); }
            String lead = host.trainCalls.gradeLead();
            if (lead != null) { Marks.add(host, room, 1, Marks.CALL, lead); noteLines.add(lead); }
            List<String> learned = new ArrayList<>(host.battle.events);
            try { learned.addAll(host.trainCalls.learnedSince(known0)); } catch (RuntimeException ignored) { }
            for (String t : learned) { Marks.add(host, room, Math.max(1, turn0), Marks.LEARN, t); if (md != Train.EVENT) noteLines.add("Learned: " + t); }
            if (!noteLines.isEmpty() && turn0 >= 1) noteLines.add(0, "Turn " + turn0 + ", looking back:"); // they land under the next turn's heading
        } else {
            // The whole log was sent again (the connection came back): it is drawn afresh, so what was added to it
            // is put back in one block. The replay has each line at its own turn.
            int md = host.mode();
            for (String[] m : Marks.load(host, room)) {
                int t = Marks.turn(m);
                if (m[1].equals(Marks.STAR)) noteLines.add("★ Turn " + t + " starred");
                else if (m[1].equals(Marks.NOTE)) noteLines.add("★ Turn " + t + " note: " + m[2]);
                else if (md != Train.EVENT) noteLines.add("Turn " + t + " · " + (m[1].equals(Marks.LEARN) ? "Learned: " : "") + m[2]);
            }
            if (!noteLines.isEmpty()) noteLines.add(0, "Your marks and the training notes so far:");
        }
        host.battle.events.clear();
        final CharSequence extra = noteLines.isEmpty() ? null : host.trainCalls.noteText(noteLines);
        if (extra != null) host.appendTo(host.logViewB, extra);
        if (host.compact != null && !text.isEmpty()) host.appendTo(host.logViewB, host.compact.feed(text, host.battle));
        for (int i = start; i < lines.length; i++) host.battleRaw.add(lines[i]); // before saving: the |win| line is in this chunk
        afterBattleUpdate(wasEnded, hadRequest, prevRqid);
        if (host.scene != null && host.animOn()) {
            if (!host.scene.isFor(room) || again) host.replayScene(); // new battle, the scene came up mid-battle, or the log was sent again
            else {
                host.scene.view(host.battle.me);
                host.scene.feed(room, lines, start, host.battle.me);
            }
            host.watchScene();
        }
        if (host.scene != null && !host.scene.failed() && !text.isEmpty()) {
            // Showdown's own text parser (in the scene page) gives the exact Showdown log; the native
            // lines are the fallback if the page can't run it.
            host.scene.text(text, host.battle.me, json -> {
                PsLog.rich = host.opt("richLog", true) && host.mode() != Train.EVENT;
                SpannableStringBuilder ps = json == null ? null : PsLog.render(json, host.battle, notes);
                SpannableStringBuilder out = ps != null ? ps : chunk;
                if (out.length() > 0) host.appendLog(out);
                if (extra != null) host.appendLog(extra);
            });
        } else { if (chunk.length() > 0) host.appendLog(chunk); if (extra != null) host.appendLog(extra); }
        host.refresh();
    }

    /** Timer, notifications, alert sound and "find again" (Showdown Advance's battle options). */
    void afterBattleUpdate(boolean wasEnded, boolean hadRequest, int prevRqid) {
        Battle b = host.battle;
        if (b == null) return;
        boolean player = b.request != null;
        if (player && !b.ended && host.opt("timer", false) && host.timerRooms.add(b.room)) host.send(b.room + "|/timer on");
        if (player && !hadRequest && !b.ended) {
            // A new battle of ours just started.
            String vs = host.battleControls.recordVsText(b.foe().name);
            if (vs != null) host.addLog(vs, Battle.K_MINOR);
            if (host.opt("alertSound", false)) Notify.sound(host);
            if (Views.haptics && host.opt("startBuzz", true)) host.buzz(new long[]{0, 120, 90, 120}); // two short pulses: not the timer's one long or three
            if (!host.resumed && host.opt("notify", false)) Notify.show(host, "Battle found", Formats.name(b.formatId()) + " vs " + b.foe().name);
        } else if (player && !b.ended && b.rqid != prevRqid && !host.resumed && host.opt("notify", false)
                && b.rqid != host.lastNotifiedRqid && b.request.optBoolean("wait") == false && b.turn > 0) {
            host.lastNotifiedRqid = b.rqid;
            Notify.show(host, "Your move", "Turn " + b.turn + " vs " + b.foe().name);
        }
        if (!wasEnded && b.ended) host.logFull = false; // the result and its buttons are under the full log
        if (b.ended && host.scene != null) host.scene.quiet(); // the music and sounds stop with the match
        int[] rc = b.ended && player ? b.ratingChange.get(Login.toId(host.username)) : null;
        if (rc != null && History.setRating(prefs, b.room, rc[0], rc[1])) {
            CoachStore.changed(b.room);
            if (host.homeMode == MainActivity.M_HISTORY) host.builtMode = -1;
        }
        if (!wasEnded && b.ended && player) {
            host.main.postDelayed(host::fetchRatings, 4000);
            host.main.postDelayed(host::fetchRatings, 20000); // the ladder can take a moment: the history's Elo needs the new rating
            if (host.opt("replayUpload", false)) host.send(b.room + "|/savereplay");
            String replayName = host.opt("replaySave", false) ? ReplayFiles.fileName(b) : "";
            if (!replayName.isEmpty()) host.saveReplay(b, replayName);
            host.recordHistory(b, replayName);
            CoachStore.changed(b.room);
            if (!host.resumed && host.opt("notify", false)) Notify.show(host, "Battle over", b.winner == null ? "Tie" : host.shownName(b.winner) + " won");
            if (host.opt("findAgain", false) && !midSet(b)) {
                String f = b.formatId();
                host.main.postDelayed(() -> { if (host.battle == b && !host.searching) host.matchmaking.search(f); }, 1500);
            }
        }
    }
}
