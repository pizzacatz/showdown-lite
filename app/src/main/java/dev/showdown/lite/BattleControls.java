package dev.showdown.lite;

import static dev.showdown.lite.Views.dp;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** The battle controls: moves, targets, switches, team preview and what was chosen while waiting. Part of MainActivity's battle screen. */
final class BattleControls {
    private final MainActivity host;
    private final SharedPreferences prefs;

    BattleControls(MainActivity host, SharedPreferences prefs) {
        this.host = host;
        this.prefs = prefs;
    }

    // ---------- choices ----------
    static boolean fainted(JSONObject p) { return p == null || p.optString("condition").endsWith("fnt"); }

    void resetPicksIfNewRequest() {
        if (host.battle.rqid != host.pickRqid) {
            host.pickRqid = host.battle.rqid;
            if (host.logFull) { host.logFull = false; host.controls.setVisibility(View.VISIBLE); host.logToggle.setText("Full log"); } // your turn: the controls come back
            host.picks.clear();
            host.previewOrder.clear();
            host.targetMove = -1;
            host.showSwitch = false;
            host.gimmick = false;
        }
    }

    /** Bench indices (1-based) already chosen to switch in this turn. */
    List<Integer> pickedSwitches() {
        List<Integer> out = new ArrayList<>();
        for (String p : host.picks) if (p.startsWith("switch ")) out.add(Integer.parseInt(p.substring(7).trim()));
        return out;
    }

    /** The Pokémon in this slot used Revival Blessing: the server wants a fainted Pokémon, not a healthy one. */
    static boolean reviving(JSONArray mons, int slot) {
        JSONObject p = mons == null ? null : mons.optJSONObject(slot);
        return p != null && p.optBoolean("reviving");
    }

    int fallen(JSONArray mons) {
        int n = 0;
        List<Integer> taken = pickedSwitches();
        if (mons != null) for (int i = 0; i < mons.length(); i++) if (fainted(mons.optJSONObject(i)) && !taken.contains(i + 1)) n++;
        return n;
    }

    int benchAvailable(JSONArray mons) {
        int n = 0;
        List<Integer> taken = pickedSwitches();
        if (mons != null) for (int i = 0; i < mons.length(); i++) {
            JSONObject p = mons.optJSONObject(i);
            if (!p.optBoolean("active") && !fainted(p) && !taken.contains(i + 1)) n++;
        }
        return n;
    }

    boolean anyGimmickPicked() {
        for (String p : host.picks) if (p.endsWith(" terastallize") || p.endsWith(" mega") || p.endsWith(" dynamax")) return true;
        return false;
    }

    void addPick(String choice) {
        if (host.capture != null) host.capture.select();
        host.picks.add(choice);
        host.targetMove = -1;
        host.showSwitch = false;
        host.gimmick = false;
        host.refresh();
    }

    void undoPick() {
        if (host.capture != null) host.capture.change();
        host.targetMove = -1;
        host.showSwitch = false;
        host.gimmick = false;
        // drop the last real pick and any auto "pass" picks after it
        while (!host.picks.isEmpty()) {
            String p = host.picks.remove(host.picks.size() - 1);
            if (!p.equals("pass")) break;
        }
        host.refresh();
    }

    /**
     * Your name as this battle has it. The name the app is signed in under can differ for a moment (a guest
     * name straight after a reconnect), and a result judged by that one called a win a loss.
     */
    private String myName() {
        Battle b = host.battle;
        return b != null && b.me != null && !b.mine().name.isEmpty() ? b.mine().name : host.username;
    }

    void renderControls() {
        host.controls.removeAllViews();
        JSONObject req = host.battle.request;
        if (host.opt("turnSummary", false) && host.mode() != Train.EVENT) turnSummary();
        host.trainCalls.callResults();
        if (host.battle.ended) {
            String w = host.battle.winner == null ? "Tie!" : (host.battle.winner.equals(myName()) ? "You won!" : host.battle.winner + " won.");
            if (host.battle.isBestOf()) {
                int[] wins = host.battle.wins();
                boolean p1me = host.battle.mine() == host.battle.p1;
                int mine = wins[p1me ? 0 : 1], theirs = wins[p1me ? 1 : 0];
                String score = (host.battle.request != null ? "You " : host.battle.mine().name + " ") + mine + "–" + theirs + " " + host.battle.foe().name;
                if (host.serverMessages.midSet(host.battle)) {
                    prompt((host.battle.winner == null ? "Game " + host.battle.game + " was a tie." : host.battle.winner.equals(myName()) ? "You won game " + host.battle.game + "!" : host.battle.winner + " won game " + host.battle.game + ".")
                            + "\nBest-of-" + host.battle.bestOf + " · " + score);
                    if (host.battle.request != null) renderSetControls();
                    History.E played = host.battle.request != null && host.mode() != Train.EVENT ? History.find(prefs, host.battle.room) : null;
                    if (played != null) {
                        // Between games: what to change, while there is still a game to change it in
                        // the review saves "one correction" as fix and the longer note as note: either answers the question
                        String said = !played.fix.isEmpty() ? played.fix : played.note;
                        TextView nb = Views.text(host, said.isEmpty() ? "What will you change next game?" : said, 15, said.isEmpty() ? Emerald.HINT : Emerald.TTL, false);
                        nb.setBackground(Emerald.field());
                        nb.setPadding(dp(12), dp(10), dp(12), dp(10));
                        nb.setMinHeight(dp(44));
                        nb.setGravity(Gravity.CENTER_VERTICAL);
                        nb.setOnClickListener(v -> host.reportPages.reviewBattle(played));
                        host.controls.addView(nb, Views.full(-2, 8));
                    }
                    View watch = watchReplay();
                    if (watch != null) host.controls.addView(watch, Views.full(44, 8));
                    host.controls.addView(Views.button(host, "Back to menu (the next game still opens)", host.C_BTN, v -> host.leaveBattle()), Views.full(50, 8));
                    return;
                }
                String setWinner = host.battle.bestOfRoom != null && host.serverMessages.boEnded.containsKey(host.battle.bestOfRoom) ? host.serverMessages.boEnded.get(host.battle.bestOfRoom)
                        : host.battle.winner == null ? "" : host.battle.winner;
                boolean forfeited = !host.battle.seriesOver(); // decided by a forfeit, not by the games
                w = (setWinner.isEmpty() ? "The set is tied" : Login.toId(setWinner).equals(Login.toId(myName())) ? "You won the set" : setWinner + " won the set")
                        + (forfeited ? " by forfeit (" + mine + "–" + theirs + ")." : " " + Math.max(mine, theirs) + "–" + Math.min(mine, theirs) + "!");
            }
            {
                // The result as a banner: green for a win, red for a loss, plain when watching or tied. Under it
                // the rating change (when the server has sent it) and what was played.
                boolean mePlaying = host.battle.request != null;
                String won = host.battle.isBestOf() ? (host.battle.bestOfRoom != null && host.serverMessages.boEnded.containsKey(host.battle.bestOfRoom) ? host.serverMessages.boEnded.get(host.battle.bestOfRoom) : host.battle.winner) : host.battle.winner;
                int res = won == null || won.isEmpty() || !mePlaying ? 0 : Login.toId(won).equals(Login.toId(myName())) ? 1 : -1;
                if (!host.battle.isBestOf() && res != 0) w = res > 0 ? "You won" : "You lost";
                LinearLayout bn = new LinearLayout(host);
                bn.setOrientation(LinearLayout.VERTICAL);
                bn.setGravity(Gravity.CENTER_HORIZONTAL);
                bn.setPadding(dp(10), dp(9), dp(10), dp(9));
                bn.setBackground(Views.round(res > 0 ? 0xFF16301E : res < 0 ? 0xFF3A1A18 : MainActivity.C_PANEL, 10));
                TextView bt = Views.text(host, w, 19, res > 0 ? 0xFF3FCF7A : res < 0 ? 0xFFF0655C : MainActivity.C_TEXT, true);
                bt.setGravity(Gravity.CENTER);
                bn.addView(bt);
                int[] rc = mePlaying ? host.battle.ratingChange.get(Login.toId(myName())) : null;
                if (rc != null) {
                    int dlt = rc[1] - rc[0];
                    // Old rating, a drawn arrow, new rating, the change. The arrow is an icon centred on the
                    // digits: the "→" character sits below the middle of the line.
                    LinearLayout rr = new LinearLayout(host);
                    rr.setGravity(Gravity.CENTER);
                    rr.setContentDescription("Rating " + rc[0] + " to " + rc[1]);
                    TextView from = Views.text(host, String.valueOf(rc[0]), 15, MainActivity.C_TEXT, false);
                    from.setIncludeFontPadding(false);
                    rr.addView(from);
                    ImageView ar = new ImageView(host);
                    ar.setImageResource(R.drawable.ic_arrow_right);
                    ar.setColorFilter(host.C_DIM);
                    LinearLayout.LayoutParams arp = new LinearLayout.LayoutParams(dp(15), dp(15));
                    arp.leftMargin = dp(6); arp.rightMargin = dp(6);
                    rr.addView(ar, arp);
                    TextView to = Views.text(host, String.valueOf(rc[1]), 15, MainActivity.C_TEXT, false);
                    to.setIncludeFontPadding(false);
                    rr.addView(to);
                    TextView dt = Views.text(host, dlt > 0 ? "+" + dlt : dlt < 0 ? "−" + (-dlt) : "±0", 15,
                            dlt > 0 ? 0xFF3FCF7A : dlt < 0 ? 0xFFF0655C : host.C_DIM, true);
                    dt.setIncludeFontPadding(false);
                    LinearLayout.LayoutParams dtp = new LinearLayout.LayoutParams(-2, -2);
                    dtp.leftMargin = dp(10);
                    rr.addView(dt, dtp);
                    bn.addView(rr, Views.full(-1, 3));
                }
                String what = Formats.name(host.battle.formatId().isEmpty() ? host.lastFormat : host.battle.formatId());
                if (mePlaying && !host.battle.foe().name.isEmpty()) what += " · vs " + host.battle.foe().name;
                TextView sub = Views.text(host, what, 12, host.C_DIM, false);
                sub.setGravity(Gravity.CENTER);
                sub.setSingleLine();
                sub.setEllipsize(TextUtils.TruncateAt.END);
                bn.addView(sub, Views.full(-1, 1));
                host.controls.addView(bn, Views.full(-1, 6));
            }
            String f = host.battle.formatId().isEmpty() ? host.lastFormat : host.battle.formatId();
            Formats.F ff = Formats.get(f);
            String opp = host.battle.foe().name;
            boolean player = host.battle.request != null;
            boolean rematch = player && host.opt("rematch", true); // Options → Rematch
            String theirFmt = rematch ? host.challengeFrom(opp) : null;
            // Rematch and Add friend share one row, so both stay on screen.
            boolean canFriend = player && host.opt("addFriend", true) && !opp.isEmpty() && !Friends.has(prefs, opp); // Options → Add friend
            View friendBtn = !canFriend ? null : Views.button(host, "Add friend", host.C_BTN, v -> {
                Friends.add(prefs, opp);
                host.notice(opp + " added to your friends (Home → Challenge and friends).");
                host.refresh();
            });
            View rematchBtn = null;
            if (theirFmt != null) {
                // They asked for a rematch: answer it right here.
                prompt(opp + " wants a rematch · " + Formats.name(theirFmt));
                LinearLayout row = new LinearLayout(host);
                row.addView(Views.button(host, "Accept", MainActivity.C_ACCENT, v -> { if (host.matchmaking.useTeamFor(theirFmt)) host.send("|/accept " + opp); }), Views.weight(1));
                LinearLayout.LayoutParams rp = Views.weight(1);
                rp.leftMargin = dp(8);
                row.addView(Views.button(host, "Decline", host.C_BTN, v -> host.send("|/reject " + opp)), rp);
                host.controls.addView(row, Views.full(60, 6));
            } else if (rematch && host.challengeTo != null && Login.toId(host.challengeTo).equals(Login.toId(opp))) {
                prompt("Rematch sent. Waiting for " + opp + "…");
                rematchBtn = Views.button(host, "Cancel rematch", host.C_BTN, v -> host.send("|/cancelchallenge " + opp));
            } else if (rematch && !f.isEmpty() && !opp.isEmpty()) {
                rematchBtn = Views.button(host, "Rematch", ff == null || ff.searchable() ? host.C_BTN : MainActivity.C_ACCENT, v -> {
                    if (!host.matchmaking.useTeamFor(f)) return;
                    host.lastFormat = f;
                    host.send("|/challenge " + opp + ", " + f);
                });
            }
            // A loss can be put down to something while it is fresh: one tap, kept with the battle in History.
            History.E lost = player ? History.find(prefs, host.battle.room) : null;
            if (lost != null && lost.result == 'L') {
                TextView q = Views.text(host, "Why did you lose?", 13, host.C_DIM, false);
                host.controls.addView(q, Views.full(-1, 8));
                List<String> names = new ArrayList<>();
                int sel = -1;
                for (int i = 0; i < Ledger.WHY.length; i++) { names.add(Ledger.WHY[i][1]); if (Ledger.WHY[i][0].equals(lost.why)) sel = i; }
                int was = sel;
                host.controls.addView(host.historyPages.chipRow(names, sel, ix -> {
                    lost.why = ix == was ? "" : Ledger.WHY[ix][0];
                    History.save(prefs, History.all(prefs));
                    CoachStore.changed(lost.room);
                    host.refresh();
                }, 9, 6), Views.full(-2, 4));
                // …and explained in your own words. The box opens the review sheet, so nothing typed is lost
                // when this screen redraws (a chat line, the opponent leaving).
                String said = !lost.fix.isEmpty() ? lost.fix : lost.note; // the review's "one correction", or the longer note
                TextView nb = Views.text(host, said.isEmpty() ? "What happened, what to change" : said, 15, said.isEmpty() ? Emerald.HINT : Emerald.TTL, false);
                nb.setBackground(Emerald.field());
                nb.setPadding(dp(12), dp(10), dp(12), dp(10));
                nb.setMinHeight(dp(44));
                nb.setGravity(Gravity.CENTER_VERTICAL);
                nb.setContentDescription(said.isEmpty() ? "Write why you lost" : "Your note: " + said + ". Tap to change it.");
                nb.setOnClickListener(v -> host.reportPages.reviewBattle(lost));
                host.controls.addView(nb, Views.full(-2, 8));
            }
            // Two rows of two: Play again and Rematch, then Back to menu and Add friend. Watch replay takes a free place or a row of its own.
            View again = !f.isEmpty() && (ff == null || ff.searchable())
                    ? Views.button(host, "Play again", MainActivity.C_ACCENT, v -> { host.leaveBattle(); host.matchmaking.search(f); }) : null;
            if (again != null) again.setContentDescription("Play again, " + Formats.name(f));
            View back = Views.button(host, "Back to menu", host.C_BTN, v -> host.leaveBattle());
            host.battleSheets.endRow(again, rematchBtn, 48);
            View watch = watchReplay();
            host.battleSheets.endRow(back, friendBtn != null ? friendBtn : watch, 44);
            if (friendBtn != null) host.battleSheets.endRow(watch, null, 44);
            return;
        }
        if (req == null) { prompt("Waiting for the battle to start…"); return; }
        if (req.optBoolean("wait")) { prompt("Waiting for opponent…"); return; }
        if (host.battle.waiting) {
            waitingSummary(req);
            host.controls.addView(Views.button(host, "Change my choice", host.C_BTN, v -> {
                final CoachCapture cap = host.capture;
                if (cap != null) cap.undo();
                host.send(host.battle.room + "|/undo", cap == null ? null : cap::undoRefused);
                host.battle.waiting = false;
                host.pickRqid = Integer.MIN_VALUE; // start this request's picks over
                host.callsSent = Integer.MIN_VALUE;
                host.callsKey = "";
                if (host.train != null) host.train.pending.clear();
                host.refresh();
            }), Views.full(44, 6));
            return;
        }
        resetPicksIfNewRequest();
        JSONObject side = req.optJSONObject("side");
        JSONArray mons = side == null ? null : side.optJSONArray("pokemon");

        if (req.optBoolean("teamPreview")) { renderTeamPreview(req, mons); return; }

        JSONArray fs = req.optJSONArray("forceSwitch");
        JSONArray act = req.optJSONArray("active");
        int n = fs != null ? fs.length() : act != null ? act.length() : 1;

        // auto-fill slots that need no decision
        while (host.picks.size() < n) {
            int i = host.picks.size();
            boolean need;
            if (fs != null) need = fs.optBoolean(i) && (reviving(mons, i) ? fallen(mons) > 0 : benchAvailable(mons) > 0);
            else {
                JSONObject a = act == null ? null : act.optJSONObject(i);
                // A Tatsugiri inside Dondozo (Commander) can't act: the server marks it "commanding" on the
                // side's Pokémon list (not the active entry) and expects a "pass" for its slot.
                JSONObject me = mons == null ? null : mons.optJSONObject(i);
                need = a != null && me != null && !a.optBoolean("commanding") && !me.optBoolean("commanding") && !fainted(me);
            }
            if (need) break;
            host.picks.add("pass");
        }
        if (host.picks.size() >= n) {
            boolean allPass = true;
            for (String p : host.picks) if (!p.equals("pass")) { allPass = false; break; }
            if (allPass && fs == null) { prompt("Waiting…"); return; }
            if (fs == null && host.trainCalls.callStep(mons, act)) {
                if (host.capture != null) host.capture.training(true);
                return;
            }
            host.sendChoice(TextUtils.join(", ", host.picks));
            return;
        }

        int slot = host.picks.size();
        JSONObject self = mons == null ? null : mons.optJSONObject(slot);
        String selfName = self == null ? "?" : Battle.shown(Battle.identName(self.optString("ident")),
                self.optString("details").split(",")[0], true);
        boolean hasPrev = false;
        for (String p : host.picks) if (!p.equals("pass")) { hasPrev = true; break; }
        if (fs != null) {
            if (n > 1) stepRow(n, slot, mons, selfName, null);
            boolean revive = reviving(mons, slot);
            hint(revive ? "Revival Blessing: choose a fainted Pokémon to revive" : n == 1 ? "Choose a Pokémon to send in" : "Choose who replaces " + selfName);
            addSwitches(mons, revive);
            return;
        }
        JSONObject a0 = act.optJSONObject(slot);

        // Mega / Tera / Dynamax: a toggle at the right of the Left / Right tabs. Its place is there for the
        // whole turn whenever one of your Pokémon can use it, so the tabs keep their size from step to step;
        // when none can (most Champions turns) there is no slot and the tabs share the full width.
        String gimmickCmd = null, gimmickLabel = null;
        String tera = a0.optString("canTerastallize", "");
        if (!tera.isEmpty() && !tera.equals("false")) { gimmickCmd = "terastallize"; gimmickLabel = "Tera " + tera; }
        else if (a0.optBoolean("canMegaEvo")) { gimmickCmd = "mega"; gimmickLabel = "Mega"; }
        else if (a0.optBoolean("canDynamax")) { gimmickCmd = "dynamax"; gimmickLabel = "Dynamax"; }
        boolean taken = anyGimmickPicked();
        String slotLabel = gimmickLabel;
        for (int k = 0; slotLabel == null && k < act.length(); k++) {
            JSONObject ak = act.optJSONObject(k);
            if (ak == null) continue;
            String tk = ak.optString("canTerastallize", "");
            if (!tk.isEmpty() && !tk.equals("false")) slotLabel = "Tera";
            else if (ak.optBoolean("canMegaEvo")) slotLabel = "Mega";
            else if (ak.optBoolean("canDynamax")) slotLabel = "Dynamax";
        }
        TextView gchip = null;
        if (slotLabel != null) {
            boolean usable = gimmickCmd != null && !taken && !host.showSwitch && host.targetMove < 0;
            boolean lit = taken || (host.gimmick && gimmickCmd != null && !host.showSwitch);
            int col = slotLabel.startsWith("Tera") ? (gimmickCmd != null && gimmickCmd.equals("terastallize") ? Dex.typeColor(tera) : 0xFF6C7A92) : 0xFF9B59D0;
            gchip = Views.text(host, slotLabel, 12.5f, lit ? Color.WHITE : lighten(col), true); // no tick when on: the colour shows it
            gchip.setGravity(Gravity.CENTER);
            gchip.setSingleLine();
            gchip.setPadding(dp(9), 0, dp(9), 0);
            gchip.setMinWidth(dp(64));
            gchip.setBackground(Views.ripple(lit ? Views.darken(col, 0.8f) : Views.darken(col, 0.28f), Views.R_ROUND));
            gchip.setContentDescription(slotLabel + (lit ? ", on" : ", off"));
            if (usable) gchip.setOnClickListener(v -> { host.gimmick = !host.gimmick; host.refresh(); });
            else if (!lit) gchip.setAlpha(0.4f);
        }
        if (host.targetMove >= 0) {
            if (n > 1 || gchip != null) stepRow(n, slot, mons, selfName, gchip);
            renderTargets(a0, slot, mons);
            return;
        }
        if (n > 1 || gchip != null) stepRow(n, slot, mons, selfName, gchip);

        boolean trapped = a0.optBoolean("trapped");
        int avail = benchAvailable(mons);
        LinearLayout tabs = new LinearLayout(host);
        TextView fight = Views.smallButton(host, "Fight", host.showSwitch ? host.C_BTN : MainActivity.C_ACCENT, v -> { host.showSwitch = false; host.refresh(); });
        TextView sw = Views.smallButton(host, "Switch · " + avail, host.showSwitch ? MainActivity.C_ACCENT : host.C_BTN, v -> { host.showSwitch = true; host.refresh(); });
        fight.setMinHeight(dp(36));
        sw.setMinHeight(dp(36));
        fight.setTextSize(15);
        sw.setTextSize(15);
        fight.setPadding(0, 0, 0, 0);
        sw.setPadding(0, 0, 0, 0);
        tabs.addView(fight, Views.weight(1));
        LinearLayout.LayoutParams swp = Views.weight(1);
        swp.leftMargin = dp(8);
        tabs.addView(sw, swp);
        Views.enable(sw, !trapped && avail > 0);
        host.controls.addView(tabs, Views.full(36, 6));

        if (host.showSwitch) { addSwitches(mons); return; }

        final String gSuffix = host.gimmick && gimmickCmd != null && !anyGimmickPicked() ? " " + gimmickCmd : "";
        host.battleCalc.prepareCalc(slot, self, gSuffix.isEmpty() ? null : gimmickCmd, tera);
        host.battleCalc.calcAlly = null;
        for (int k = 0; host.battleCalc.calcAtk != null && mons != null && k < host.battle.activeCount; k++) { // your other Pokémon on the field, for the speed order
            JSONObject o = k == slot ? null : mons.optJSONObject(k);
            if (o == null || fainted(o) || !o.optBoolean("active")) continue;
            try {
                Battle.Mon am = host.battle.mine().mon(Battle.identName(o.optString("ident")));
                host.battleCalc.calcAlly = Calc.mine(am, o);
                host.battleCalc.calcAllyName = Battle.shown(am, false);
            } catch (RuntimeException e) { host.battleCalc.calcAlly = null; }
        }
        if (host.opt("speedCheck", true) && host.study()) host.battleCalc.speedCheck();

        // Moves in two columns, so the battle log below keeps most of the screen's lower half.
        JSONArray moves = a0.optJSONArray("moves");
        List<View> tiles = new ArrayList<>();
        if (moves != null) for (int i = 0; i < moves.length(); i++) {
            JSONObject mv = moves.optJSONObject(i);
            int idx = i;
            View b = moveButton(mv, v -> onMove(slot, idx, mv, gSuffix));
            if (host.battleCalc.calcAtk != null && host.calcOn()) b.setOnLongClickListener(v -> { host.battleCalc.showCalc(mv); return true; });
            tiles.add(b);
        }
        addGrid(tiles, host.battle.activeCount > 1 ? 82 : 62); // doubles: two matchup chips under the move, whole
    }

    /** A colour moved 45% of the way to white, so it reads as text on its own dark tint. */
    static int lighten(int c) {
        return Color.rgb(Color.red(c) + (255 - Color.red(c)) * 45 / 100, Color.green(c) + (255 - Color.green(c)) * 45 / 100, Color.blue(c) + (255 - Color.blue(c)) * 45 / 100);
    }

    /** Tiles two to a row. */
    void addGrid(List<View> tiles, int heightDp) {
        for (int i = 0; i < tiles.size(); i += 2) {
            LinearLayout row = new LinearLayout(host);
            row.addView(tiles.get(i), Views.weight(1));
            LinearLayout.LayoutParams rp = Views.weight(1);
            rp.leftMargin = dp(6);
            row.addView(i + 1 < tiles.size() ? tiles.get(i + 1) : new View(host), rp);
            host.controls.addView(row, Views.full(heightDp, 6));
        }
    }

    /** A small left-aligned line above a set of choices. */
    void hint(CharSequence s) {
        TextView t = Views.text(host, s, 12.5f, host.C_DIM, false);
        t.setPadding(dp(4), 0, dp(4), 0);
        host.controls.addView(t, Views.full(-1, 6));
    }

    static String monName(JSONObject p) {
        return p == null ? "?" : Battle.shown(Battle.identName(p.optString("ident")), p.optString("details").split(",")[0], true);
    }

    /**
     * Doubles: a chip for each of your active Pokémon ("Left · Delphox", "Right · Vaporeon"). The one you
     * are choosing for is outlined; one already chosen has a tick and takes you back to it. A Mega / Tera
     * chip, if any, sits at the right. Singles: the Pokémon's name and that chip.
     */
    void stepRow(int n, int slot, JSONArray mons, String selfName, View chip) {
        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        // Train and Study can show what each Pokémon has chosen on its tab (Options → Mode). The game itself has
        // no such reminder, so Event never does.
        int md = host.mode();
        boolean lines = n > 1 && md != Train.EVENT && host.opt(md == Train.TRAIN ? "trPickLine" : "stPickLine", true);
        if (lines) {
            JSONArray act = host.battle == null || host.battle.request == null ? null : host.battle.request.optJSONArray("active");
            for (int k = 0; k < n && k < 3; k++) {
                boolean cur = k == slot, done = k < slot && k < host.picks.size() && !host.picks.get(k).equals("pass");
                String nm = cur ? selfName : monName(mons == null ? null : mons.optJSONObject(k));
                String what = "";
                if (done) {
                    try { what = describePick(k, host.picks.get(k), mons, act); } catch (RuntimeException ignored) { }
                    what = what == null ? "" : what.replace(" on ", " → ").replace(" · Mega Evolve", " · Mega");
                } else if (cur) what = "Choosing";
                LinearLayout tab = new LinearLayout(host);
                tab.setOrientation(LinearLayout.VERTICAL);
                tab.setGravity(Gravity.CENTER_VERTICAL);
                tab.setPadding(dp(11), 0, dp(11), 0);
                GradientDrawable g = Views.round(host.C_BTN, 12);
                g.setStroke(dp(1.5f), cur ? MainActivity.C_ACCENT : host.C_BTN);
                tab.setBackground(g);
                // Both lines keep their height and shrink their text to fit: no scrolling text, nothing cut off.
                TextView t1 = Views.text(host, nm, 13.5f, cur || done ? MainActivity.C_TEXT : host.C_DIM, true);
                t1.setMaxLines(1);
                t1.setGravity(Gravity.CENTER_VERTICAL);
                t1.setAutoSizeTextTypeUniformWithConfiguration(9, 14, 1, android.util.TypedValue.COMPLEX_UNIT_DIP);
                tab.addView(t1, new LinearLayout.LayoutParams(-1, dp(19)));
                TextView t2 = Views.text(host, what, 12, done ? 0xFF3FCF7A : host.C_DIM, false);
                t2.setMaxLines(1);
                t2.setGravity(Gravity.CENTER_VERTICAL);
                t2.setAutoSizeTextTypeUniformWithConfiguration(8, 12, 1, android.util.TypedValue.COMPLEX_UNIT_DIP);
                tab.addView(t2, new LinearLayout.LayoutParams(-1, dp(17)));
                tab.setContentDescription(nm + (done ? ": " + what + ". Tap to change." : cur ? ", choosing now" : ""));
                if (done) tab.setOnClickListener(v -> undoPick());
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, dp(46), 1);
                if (k > 0) cp.leftMargin = dp(6);
                row.addView(tab, cp);
            }
        } else if (n > 1) {
            String[] pos = n == 2 ? new String[]{"Left", "Right"} : new String[]{"Left", "Middle", "Right"};
            for (int k = 0; k < n && k < pos.length; k++) {
                boolean cur = k == slot, done = k < slot && k < host.picks.size() && !host.picks.get(k).equals("pass");
                String nm = cur ? selfName : monName(mons == null ? null : mons.optJSONObject(k));
                // Every tab is the same pill at the same size. A picked Pokémon turns green with a dot (no added
                // text); a name too long for the tab scrolls through it instead of being cut off.
                SpannableStringBuilder lbl = new SpannableStringBuilder(done ? "●  " : "");
                if (done) lbl.setSpan(new RelativeSizeSpan(0.6f), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                lbl.append(pos[k]).append(" · ").append(nm);
                TextView c = Views.text(host, "", 13, cur ? MainActivity.C_TEXT : done ? 0xFF3FCF7A : host.C_DIM, true);
                c.setText(lbl);
                c.setSingleLine();
                c.setEllipsize(TextUtils.TruncateAt.MARQUEE);
                c.setMarqueeRepeatLimit(-1);
                c.setHorizontalFadingEdgeEnabled(true);
                c.setSelected(true); // a marquee only runs on a selected view
                c.setGravity(Gravity.CENTER);
                c.setPadding(dp(9), 0, dp(9), 0);
                GradientDrawable g = Views.round(host.C_BTN, Views.R_ROUND);
                g.setStroke(dp(1.5f), cur ? MainActivity.C_ACCENT : host.C_BTN);
                c.setBackground(g);
                if (done) {
                    c.setContentDescription("Change " + nm + "'s choice");
                    c.setOnClickListener(v -> undoPick());
                }
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, dp(30), 1);
                if (k > 0) cp.leftMargin = dp(6);
                row.addView(c, cp);
            }
        } else {
            TextView t = Views.text(host, selfName, 14, MainActivity.C_TEXT, true);
            t.setSingleLine();
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setPadding(dp(4), 0, 0, 0);
            row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        }
        if (chip != null) {
            LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(30));
            gp.leftMargin = dp(6);
            row.addView(chip, gp);
        }
        host.controls.addView(row, Views.full(lines ? 46 : 30, 6));
    }

    void waitingSummary(JSONObject req) {
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Views.round(MainActivity.C_PANEL, 10));
        box.setPadding(dp(12), dp(9), dp(12), dp(10));
        TextView h = Views.text(host, "WAITING FOR OPPONENT", 10.5f, host.C_DIM, true);
        h.setLetterSpacing(0.09f);
        box.addView(h);
        try {
            JSONObject side = req.optJSONObject("side");
            JSONArray mons = side == null ? null : side.optJSONArray("pokemon");
            JSONArray act = req.optJSONArray("active");
            if (mons != null && !req.optBoolean("teamPreview")) for (int i = 0; i < host.picks.size(); i++) {
                String d = describePick(i, host.picks.get(i), mons, act);
                if (d == null) continue;
                LinearLayout r = new LinearLayout(host);
                TextView who = Views.text(host, monName(mons.optJSONObject(i)), 13, host.C_DIM, false);
                who.setSingleLine();
                who.setEllipsize(TextUtils.TruncateAt.END);
                r.addView(who, new LinearLayout.LayoutParams(dp(104), LinearLayout.LayoutParams.WRAP_CONTENT));
                TextView what = Views.text(host, d, 13, MainActivity.C_TEXT, true);
                r.addView(what, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
                box.addView(r, Views.full(-1, 5));
            }
        } catch (RuntimeException ignored) { } // an unusual pick: the heading alone still says what's happening
        host.controls.addView(box, Views.full(-1, 6));
        if (host.mode() != Train.EVENT && host.train != null && !host.train.pending.isEmpty()) host.trainCalls.callBox("YOUR CALLS", host.train.pending, false);
    }

    /** "Psychic on Conkeldurr · Terastallize", "Switch to Muk", or null for a slot that had no choice. */
    String describePick(int i, String p, JSONArray mons, JSONArray act) {
        if (p.equals("pass")) return null;
        String[] t = p.split(" ");
        if (t[0].equals("switch") && t.length > 1) return "Switch to " + monName(mons.optJSONObject(Integer.parseInt(t[1]) - 1));
        if (!t[0].equals("move") || t.length < 2) return p;
        int mi = Integer.parseInt(t[1]) - 1;
        JSONObject a = act == null ? null : act.optJSONObject(i);
        JSONArray mvs = a == null ? null : a.optJSONArray("moves");
        JSONObject mv = mvs == null ? null : mvs.optJSONObject(mi);
        StringBuilder out = new StringBuilder(mv == null ? "Move " + (mi + 1) : mv.optString("move"));
        for (int j = 2; j < t.length; j++) {
            if (t[j].matches("-?\\d+")) {
                int loc = Integer.parseInt(t[j]);
                Battle.Mon[] arr = loc > 0 ? host.battle.foe().active : host.battle.mine().active;
                int k = Math.abs(loc) - 1;
                if (k < arr.length && arr[k] != null) out.append(" on ").append(Battle.shown(arr[k], loc < 0));
            } else out.append(t[j].equals("terastallize") ? " · Terastallize" : t[j].equals("mega") ? " · Mega Evolve" : " · Dynamax");
        }
        return out.toString();
    }

    // ---- targeting (doubles) ----
    static final class Target { String label; int loc; boolean foe; }

    List<Target> targetsFor(String type, int slot) {
        List<Target> out = new ArrayList<>();
        int n = host.battle.activeCount;
        boolean foes = type.equals("normal") || type.equals("any") || type.equals("adjacentFoe");
        boolean ally = type.equals("normal") || type.equals("any") || type.equals("adjacentAlly") || type.equals("adjacentAllyOrSelf");
        boolean self = type.equals("adjacentAllyOrSelf");
        if (foes) for (int j = 0; j < n; j++) {
            Battle.Mon m = host.battle.foe().active[j];
            if (m == null || m.fainted) continue;
            Target t = new Target();
            t.loc = j + 1;
            t.foe = true;
            t.label = Battle.shown(m, false);
            out.add(t);
        }
        for (int k = 0; k < n; k++) {
            if (k == slot ? !self : !ally) continue;
            Battle.Mon m = host.battle.mine().active[k];
            if (m == null || m.fainted) continue;
            Target t = new Target();
            t.loc = -(k + 1);
            t.label = (k == slot ? "Self: " : "Ally: ") + Battle.shown(m, true);
            out.add(t);
        }
        return out;
    }

    void onMove(int slot, int idx, JSONObject mv, String gSuffix) {
        String base = "move " + (idx + 1);
        // A move with no "target" in the request is locked in (a charging two-turn move like Electro
        // Shot, Outrage, etc.): the server keeps the earlier target and rejects a new one.
        if (host.battle.activeCount > 1 && mv.has("target")) {
            String type = mv.optString("target", "normal");
            List<Target> ts = targetsFor(type, slot);
            if (!ts.isEmpty()) {
                int foeCount = 0;
                Target onlyFoe = null;
                for (Target t : ts) if (t.foe) { foeCount++; onlyFoe = t; }
                // one live foe: aim at it without asking (ally-targeting is rare)
                if ((type.equals("normal") || type.equals("any") || type.equals("adjacentFoe")) && foeCount == 1) {
                    addPick(base + " " + onlyFoe.loc + gSuffix);
                    return;
                }
                if (ts.size() == 1) { addPick(base + " " + ts.get(0).loc + gSuffix); return; }
                if (host.capture != null) host.capture.select();
                host.targetMove = idx;
                pendingSuffix = gSuffix;
                host.refresh();
                return;
            }
        }
        addPick(base + gSuffix);
    }

    String pendingSuffix = "";

    /** Targets laid out as on the field: the two foes above, your own two below. One that can't be chosen is dimmed. */
    void renderTargets(JSONObject a0, int slot, JSONArray mons) {
        JSONObject mv = a0.optJSONArray("moves").optJSONObject(host.targetMove);
        SpannableStringBuilder hd = new SpannableStringBuilder(mv.optString("move"));
        hd.setSpan(new StyleSpan(Typeface.BOLD), 0, hd.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        hd.setSpan(new ForegroundColorSpan(MainActivity.C_TEXT), 0, hd.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        hd.append(" · choose a target");
        hint(hd);
        int moveNo = host.targetMove + 1;
        Dex.Move d = Dex.move(mv.optString("id"), host.battle != null && host.battle.formatId().contains("champions"));
        List<Target> ts = targetsFor(mv.optString("target", "normal"), slot);
        // On screen the foe's first Pokémon stands on the right and yours on the left.
        int[] locs = host.battle.activeCount == 2 ? new int[]{2, 1, -1, -2} : null;
        List<View> tiles = new ArrayList<>();
        if (locs == null) { locs = new int[ts.size()]; for (int i = 0; i < locs.length; i++) locs[i] = ts.get(i).loc; }
        for (int loc : locs) {
            Target t = null;
            for (Target x : ts) if (x.loc == loc) t = x;
            Battle.Mon[] arr = loc > 0 ? host.battle.foe().active : host.battle.mine().active;
            int k = Math.abs(loc) - 1;
            Battle.Mon m = k < arr.length ? arr[k] : null;
            // Laid out like a switch tile: icon, name, a line under it, the HP bar. Foes are tinted red and
            // allies blue, with the word at the right of the name.
            boolean foe = loc > 0, gone = m == null || m.fainted;
            LinearLayout b = new LinearLayout(host);
            b.setOrientation(LinearLayout.VERTICAL);
            b.setPadding(dp(10), dp(6), dp(10), dp(6));
            b.setBackground(Views.ripple(foe ? 0xFF3A2226 : 0xFF1E2C44, Views.R_TILE));
            LinearLayout top = new LinearLayout(host);
            top.setGravity(Gravity.CENTER_VERTICAL);
            ImageView mi = new ImageView(host);
            mi.setScaleType(ImageView.ScaleType.FIT_CENTER);
            if (!gone && m.species != null) Icons.load(mi, m.species);
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(34), dp(30));
            il.rightMargin = dp(6);
            il.leftMargin = -dp(4);
            top.addView(mi, il);
            LinearLayout col = new LinearLayout(host);
            col.setOrientation(LinearLayout.VERTICAL);
            top.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            LinearLayout head = new LinearLayout(host);
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView nm = Views.text(host, gone ? "—" : Battle.shown(m, loc < 0), 15, Color.WHITE, true);
            nm.setSingleLine();
            nm.setEllipsize(TextUtils.TruncateAt.END);
            nm.setIncludeFontPadding(false);
            head.addView(nm, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            TextView side2 = Views.text(host, foe ? "FOE" : k == slot ? "YOU" : "ALLY", 10, foe ? 0xFFFF9D96 : 0xFF8FB8FF, true);
            side2.setLetterSpacing(0.06f);
            head.addView(side2);
            col.addView(head);
            b.addView(top);
            boolean immune = false;
            CharSequence line = null;
            int lineCol = host.C_DIM;
            if (!gone) { String[] ty = m.types(); if (ty != null) line = TextUtils.join(" / ", ty); }
            if (t != null && t.foe && d != null && d.cat != '-') {
                float e = BattleSheets.moveEff(mv.optString("id"), host.battleCalc.shownType(mv.optString("id"), d), m == null ? null : m.types());
                Calc.Result r = host.calcOn() ? host.battleCalc.estimate(mv, k) : null;
                String txt = null;
                if (r != null) {
                    immune = r.immune;
                    if (r.immune) txt = "Immune";
                    else {
                        String ko = r.ko(host.battleCalc.calcFoes[k].hpFrac);
                        txt = (e != 1f ? effText(e) + " " : "") + r.pct() + (ko.isEmpty() ? "" : " · " + ko);
                    }
                } else if (e != 1f) { txt = e == 0 ? "Immune" : effText(e); immune = e == 0; }
                if (txt != null) { line = txt; lineCol = immune ? host.C_DIM : e > 1 ? 0xFF7CFF9B : e < 1 ? 0xFFFFB0A8 : Color.WHITE; }
            }
            if (line != null) {
                TextView c = Views.text(host, line, 11, lineCol, lineCol != host.C_DIM);
                c.setSingleLine();
                c.setEllipsize(TextUtils.TruncateAt.END);
                c.setIncludeFontPadding(false);
                col.addView(c, Views.full(-1, 2));
            }
            if (!gone) {
                b.addView(new View(host), new LinearLayout.LayoutParams(1, 0, 1));
                LinearLayout hpRow = new LinearLayout(host);
                hpRow.setGravity(Gravity.CENTER_VERTICAL);
                Views.HpBar bar = new Views.HpBar(host);
                bar.set(m.frac());
                hpRow.addView(bar, new LinearLayout.LayoutParams(0, dp(5), 1));
                TextView hp = Views.text(host, Math.round(m.frac() * 100) + "%", 11, MainActivity.C_TEXT, true);
                hp.setIncludeFontPadding(false);
                LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                hl.leftMargin = dp(8);
                hpRow.addView(hp, hl);
                b.addView(hpRow);
            }
            if (t != null) {
                Target ft = t;
                b.setClickable(true);
                b.setOnClickListener(v -> addPick("move " + moveNo + " " + ft.loc + pendingSuffix));
                if (immune) b.setAlpha(0.55f);
            } else Views.enable(b, false);
            tiles.add(b);
        }
        addGrid(tiles, 64);
        TextView cancel = Views.smallButton(host, "Cancel", MainActivity.C_PANEL, v -> { host.targetMove = -1; host.refresh(); });
        cancel.setTextSize(15);
        host.controls.addView(cancel, Views.full(40, 6));
    }

    static String effText(float e) {
        return e == 0 ? "No effect" : e >= 4 ? "4×" : e >= 2 ? "2×" : e <= 0.25f ? "¼×" : "½×";
    }

    /** "You're 2–1 against Alice (last battle 3 days ago)" from the match history, or null if you haven't played them. */
    String recordVsText(String opp) {
        if (opp == null || opp.isEmpty()) return null;
        int[] r = History.recordVs(prefs, opp);
        if (r[0] + r[1] + r[2] == 0) return null;
        String when = r[3] <= 0 ? "today" : r[3] == 1 ? "yesterday" : r[3] + " days ago";
        return "You're " + r[0] + "–" + r[1] + (r[2] > 0 ? "–" + r[2] : "") + " against " + opp + " (last battle " + when + ")";
    }

    // ---- team preview ----
    void renderTeamPreview(JSONObject req, JSONArray mons) {
        if (mons == null) return;
        String vs = recordVsText(host.battle.foe().name);
        if (vs != null) {
            TextView vt = Views.text(host, vs, 13, host.C_DIM, false);
            vt.setGravity(Gravity.CENTER);
            host.controls.addView(vt, Views.full(-1, 2));
        }
        int total = mons.length();
        int pick = req.optInt("maxChosenTeamSize", 0);
        if (pick <= 0 || pick > total) pick = 0;
        if (host.mode() != Train.EVENT && !Focus.text(prefs).isEmpty()) {
            LinearLayout fr = Emerald.hrow(host);
            TextView fk = Views.text(host, "FOCUS", 11, ReportPages.C_FOCUS, true);
            fk.setLetterSpacing(0.09f);
            fr.addView(fk);
            TextView ft = Views.text(host, Focus.text(prefs), 13, MainActivity.C_TEXT, false);
            ft.setSingleLine();
            ft.setEllipsize(TextUtils.TruncateAt.END);
            ft.setPadding(dp(8), 0, 0, 0);
            fr.addView(ft, MainActivity.textWeight());
            host.controls.addView(fr, Views.full(-1, 4));
        }
        if (host.mode() != Train.EVENT) { host.reportPages.renderPlanAtPreview(req, mons, pick); host.reportPages.renderMonNotes(); }
        if ((host.mode() == Train.TRAIN && host.opt("trLead", true)) || (host.mode() == Train.STUDY && host.opt("stLead", false))) {
            host.trainCalls.renderLeadCall();
            if (host.capture != null && host.battle.foe().preview.size() >= 2 && host.leadRoom.equals(host.battle.room)) host.capture.askedLead(); // when renderLeadCall asks
        }
        if (pick == 0) {
            prompt("Choose your lead");
            for (int i = 0; i < total; i++) {
                int idx = i + 1;
                host.controls.addView(monButton(mons.optJSONObject(i), "", false, v -> host.sendChoice("team " + idx)), Views.full(52, 6));
            }
            return;
        }
        int need = pick, leads = Math.min(host.battle.activeCount, need);
        // The picks as places: the leads, then the back. Coloured as History colours who led and who came in
        // later: a lead is a filled tile, a back pick an outlined one. A tap on a filled place empties it.
        int leadFill = Emerald.dark ? 0xFF27406B : 0xFFC9DAFA, backLine = Emerald.dark ? 0xFF4A5466 : 0xFF9AA0B5;
        LinearLayout heads = new LinearLayout(host), slots = new LinearLayout(host);
        for (int k = 0; k < need; k++) {
            boolean lead = k < leads;
            LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(0, -2, 1);
            if (k > 0) hp.leftMargin = dp(6);
            heads.addView(Views.text(host, k == 0 ? (leads == 1 ? "Lead" : "Leads") : k == leads ? "Back" : "", 12, host.C_DIM, true), hp);
            int idx = k < host.previewOrder.size() ? host.previewOrder.get(k) : 0;
            JSONObject mon = idx > 0 ? mons.optJSONObject(idx - 1) : null;
            LinearLayout slot = new LinearLayout(host);
            slot.setOrientation(LinearLayout.VERTICAL);
            slot.setGravity(Gravity.CENTER);
            GradientDrawable g = Views.round(mon != null && lead ? leadFill : 0, 10);
            if (mon == null) g.setStroke(dp(1.5f), backLine, dp(5), dp(4)); // an empty place: a dashed outline
            else if (!lead) g.setStroke(dp(1.5f), backLine);
            slot.setBackground(g);
            if (mon == null) {
                TextView num = Views.text(host, String.valueOf(k + 1), 13, host.C_DIM, true);
                num.setGravity(Gravity.CENTER);
                slot.addView(num, new LinearLayout.LayoutParams(-1, -2));
            }
            else {
                String species = mon.optString("details").split(",")[0];
                ImageView iv = new ImageView(host);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                Icons.load(iv, species);
                slot.addView(iv, new LinearLayout.LayoutParams(dp(34), dp(28)));
                TextView nm = Views.text(host, Battle.shown(Battle.identName(mon.optString("ident")), species, true), 11, MainActivity.C_TEXT, true);
                nm.setGravity(Gravity.CENTER);
                nm.setMaxLines(1);
                nm.setAutoSizeTextTypeUniformWithConfiguration(7, 11, 1, android.util.TypedValue.COMPLEX_UNIT_DIP);
                slot.addView(nm, new LinearLayout.LayoutParams(-1, dp(15)));
                slot.setContentDescription((lead ? "Lead " : "Back ") + (k + 1) + ": " + nm.getText() + ". Tap to take it out.");
                slot.setOnClickListener(v -> { if (host.capture != null) host.capture.change(); host.previewOrder.remove(Integer.valueOf(idx)); host.refresh(); });
            }
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, dp(54), 1);
            if (k > 0) sp.leftMargin = dp(6);
            slots.addView(slot, sp);
        }
        host.controls.addView(heads, Views.full(-1, 8));
        host.controls.addView(slots, Views.full(54, 3));
        // The six as a grid of two columns, like the Switch tab: the battle page does not scroll, and six full
        // rows under the places ran off the bottom of the screen. Colour says lead or back; the places say the order.
        List<View> tiles = new ArrayList<>();
        for (int i = 0; i < total; i++) {
            int idx = i + 1;
            int pos = host.previewOrder.indexOf(idx);
            View b = monButton(mons.optJSONObject(i), "", false, v -> {
                if (host.capture != null) { if (host.previewOrder.contains(idx)) host.capture.change(); else host.capture.select(); }
                if (host.previewOrder.contains(idx)) host.previewOrder.remove(Integer.valueOf(idx));
                else if (host.previewOrder.size() < need) host.previewOrder.add(idx);
                if (host.previewOrder.size() == need) {
                    StringBuilder s = new StringBuilder();
                    for (int k : host.previewOrder) s.append(k);
                    // append the rest so the server gets a full order
                    for (int k = 1; k <= total; k++) if (!host.previewOrder.contains(k)) s.append(k);
                    host.sendChoice("team " + s);
                } else host.refresh();
            });
            if (pos >= 0 && pos < leads) b.setBackground(Views.ripple(leadFill, Views.R_TILE));
            else if (pos >= 0) {
                GradientDrawable o = Views.round(host.C_BTN, Views.R_TILE);
                o.setStroke(dp(1.5f), backLine);
                b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x40FFFFFF), o, null));
            }
            if (pos >= 0) b.setContentDescription(b.getContentDescription() + (pos < leads ? ", lead" : ", back"));
            tiles.add(b);
        }
        addGrid(tiles, 52);
    }

    /** Options → Watch replay button: null while it is off. */
    private View watchReplay() {
        return host.opt("watchReplay", false) ? Views.button(host, "Watch replay", host.C_BTN, v -> host.watchReplay()) : null;
    }

    /** Between games of a set: Showdown's "I'm ready" (the next game starts when both are, or after 40 s), and forfeiting the set. */
    void renderSetControls() {
        Battle b = host.battle;
        int next = b.game + 1;
        boolean thisSet = b.bestOfRoom != null && b.bestOfRoom.equals(host.serverMessages.boRoom);
        if (thisSet && host.serverMessages.boReadySent) prompt("Ready. Waiting for " + b.foe().name + "…");
        else if (thisSet && host.serverMessages.boReadyCmd != null)
            host.controls.addView(Views.button(host, "I'm ready for game " + (host.serverMessages.boNextGame > 0 ? host.serverMessages.boNextGame : next), MainActivity.C_ACCENT, v -> host.serverMessages.confirmReady()), Views.full(60, 6));
        else prompt("Game " + next + " starts soon…");
        if (b.bestOfRoom != null) {
            String setRoom = b.bestOfRoom;
            host.controls.addView(Views.button(host, "Forfeit the set", host.C_BTN, v ->
                    new Sheet(host)
                            .setMessage("Forfeit the whole best-of-" + b.bestOf + "?")
                            .setPositiveButton("Forfeit", (d, x) -> host.send(setRoom + "|/forfeit"))
                            .setNegativeButton("Cancel", null).show()), Views.full(50, 6));
        }
    }

    /** Options → Turn summary: what changed last turn (HP, KOs, status, stat stages), above the controls. */
    void turnSummary() {
        Battle b = host.battle;
        if (b.lastTurn == null) return;
        // A forced switch comes mid-turn (after a KO): show that turn so far instead of the one before.
        boolean midTurn = !b.ended && b.request != null && b.request.has("forceSwitch") && b.turn > 0;
        String[] lines = midTurn ? b.turnSoFar() : b.lastTurn;
        int no = midTurn ? b.turn : b.lastTurnNo;
        SpannableStringBuilder sb = new SpannableStringBuilder(no == 0 ? "Leads" : "Turn " + no + (midTurn ? " so far" : ""));
        sb.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        boolean any = false;
        String[] who = {b.request != null ? "You" : b.mine().name, b.request != null ? "Foe" : b.foe().name};
        for (int i = 0; i < 2; i++) {
            if (lines[i].isEmpty()) continue;
            any = true;
            sb.append("\n");
            int st = sb.length();
            sb.append(who[i]).append(": ");
            sb.setSpan(new ForegroundColorSpan(i == 0 ? host.C_GREEN : host.C_RED), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(lines[i]);
        }
        if (!any) {
            if (no == 0) return; // leads came in and nothing happened: nothing to say
            sb.append(": no damage or changes.");
        }
        TextView t = Views.text(host, "", 13, host.C_DIM, false);
        t.setText(sb);
        t.setPadding(dp(4), dp(4), dp(4), dp(4));
        host.controls.addView(t, Views.full(-1, 0));
    }

    void prompt(String s) {
        TextView t = Views.text(host, s, 16, MainActivity.C_TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(8), 0, dp(4));
        host.controls.addView(t, Views.full(-1, 0));
    }

    void addSwitches(JSONArray mons) { addSwitches(mons, false); }

    /** revive: Revival Blessing asks for a fainted Pokémon, so those are the ones you can tap. */
    void addSwitches(JSONArray mons, boolean revive) {
        if (mons == null) return;
        List<Integer> taken = pickedSwitches();
        List<View> tiles = new ArrayList<>();
        for (int i = 0; i < mons.length(); i++) {
            JSONObject p = mons.optJSONObject(i);
            if (p.optBoolean("active") && !(revive && fainted(p))) continue; // can't switch to an active mon
            int idx = i + 1;
            if (taken.contains(idx)) continue;
            host.tileExtra = host.study() && !revive ? host.trainCalls.incoming(p) : null;
            View b = monButton(p, "", v -> addPick("switch " + idx));
            host.tileExtra = null;
            Views.enable(b, revive == fainted(p));
            tiles.add(b);
        }
        addGrid(tiles, 64);
    }

    /**
     * A move tile: name and PP, then category · power · accuracy, then one chip per live foe with the damage
     * estimate ("Conkeldurr 108–128% KO"), or the type effectiveness when estimates are off.
     */
    View moveButton(JSONObject mv, View.OnClickListener l) {
        String id = mv.optString("id"), name = mv.optString("move");
        Dex.Move d = Dex.move(id, host.battle != null && host.battle.formatId().contains("champions"));
        String type = d == null ? null : host.battleCalc.shownType(id, d);
        int base = type == null ? host.C_BTN : Views.darken(Dex.typeColor(type), 0.62f);
        boolean dbl = host.battle.activeCount > 1;

        LinearLayout b = new LinearLayout(host);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setPadding(dp(10), dp(6), dp(10), dp(6));
        b.setBackground(Views.ripple(base, Views.R_TILE));
        b.setClickable(true);
        b.setOnClickListener(l);

        LinearLayout head = new LinearLayout(host);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView n = Views.text(host, name, 15, Color.WHITE, true);
        n.setSingleLine();
        n.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(n, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        Views.fitLine(n, 18, true); // the button keeps its size: a name too long for it shrinks instead of ending in "…"
        if (mv.has("maxpp")) {
            TextView pp = Views.text(host, mv.optInt("pp") + "/" + mv.optInt("maxpp"), 11, 0xCCFFFFFF, false);
            pp.setContentDescription(mv.optInt("pp") + " of " + mv.optInt("maxpp") + " PP");
            LinearLayout.LayoutParams ppl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            ppl.leftMargin = dp(6);
            head.addView(pp, ppl);
        }
        b.addView(head);
        if (d != null) {
            String cat = d.cat == 'P' ? "Physical" : d.cat == 'S' ? "Special" : "Status";
            int bp = host.battleCalc.shownPower(id, d);
            String sub = type + " · " + cat + (bp > 0 ? " · " + bp : "") + (d.acc.equals("-") ? "" : " · " + d.acc + "%");
            if (dbl && BattleCalc.isSpread(mv.optString("target"))) sub += " · spread";
            TextView s = Views.text(host, sub, 11, 0xD9FFFFFF, false);
            s.setMaxLines(1); // "· spread" at the end must not be cut: the text shrinks to fit
            if (Build.VERSION.SDK_INT >= 26) s.setAutoSizeTextTypeUniformWithConfiguration(8, 11, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
            b.addView(s, Views.full(15, 2));
        }
        // A status move has no matchup to show, but it still gets a chip for a foe that priority can't reach.
        List<CharSequence> chips = d == null ? new ArrayList<>() : d.cat != '-' ? estimateChips(mv, type) : blockedChips(mv, d);
        if (!chips.isEmpty()) {
            b.addView(new View(host), new LinearLayout.LayoutParams(1, 0, 1)); // pushes the chips to the bottom
            for (CharSequence c : chips) {
                TextView ev = Views.text(host, c, 11, Color.WHITE, true);
                ev.setSingleLine();
                ev.setEllipsize(TextUtils.TruncateAt.END);
                ev.setBackground(Views.round(0x59000000, 8));
                ev.setPadding(dp(6), dp(1), dp(6), dp(2));
                LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                cl.topMargin = dp(1.5f);
                b.addView(ev, cl);
                Views.fitLine(ev, 16);
            }
        }

        Object dis = mv.opt("disabled");
        boolean disabled = Boolean.TRUE.equals(dis) || (dis instanceof String && !((String) dis).isEmpty())
                || (mv.has("maxpp") && mv.optInt("pp") <= 0);
        Views.enable(b, !disabled);
        return b;
    }

    /** The id of a priority-stopping ability this Pokémon is KNOWN to have (seen this battle, on its team sheet, or its only one), or null. */
    private String knownGuard(Battle.Mon m) {
        if (m == null || m.fainted) return null;
        String ab = m.ability;
        if (ab == null) { Battle.Shown sh = host.battle.foe().shownFor(m.species); if (sh != null && !sh.ability.isEmpty()) ab = sh.ability; }
        if (ab == null) { Dex.Mon dm = Dex.mon(m.species); if (dm != null && dm.abilities != null && dm.abilities.length == 1) ab = dm.abilities[0]; }
        String id = ab == null ? "" : Login.toId(ab);
        return Calc.PRIORITY_GUARDS.contains(id) ? id : null;
    }

    /**
     * Study and Train: what would stop this move from reaching the foe in slot j because it is a priority move
     * (Psychic Terrain, or Armor Tail and its kind on that side), or null. The move stays a choice: this only
     * says so on its chip. Event says nothing, as the game itself says nothing.
     */
    private String priorityStop(JSONObject mv, int j) {
        try {
            Calc.Poke atk = host.battleCalc.calcAtk;
            if (host.mode() == Train.EVENT || atk == null || host.battle == null) return null;
            String id = mv.optString("id"), tg = mv.optString("target");
            if (!(tg.equals("normal") || tg.equals("any") || tg.equals("adjacentFoe") || tg.equals("allAdjacentFoes") || tg.equals("allAdjacent") || tg.equals("randomNormal"))) return null;
            Dex.Move d = Dex.move(id, host.battle.formatId().contains("champions"));
            if (d == null) return null;
            String guard = null;
            for (Battle.Mon m : host.battle.foe().active) { String g = knownGuard(m); if (g != null) guard = g; }
            Calc.Poke def = j < host.battleCalc.calcFoes.length ? host.battleCalc.calcFoes[j] : null;
            return Calc.priorityBlocked(atk, id, d, def, guard, host.battleCalc.field());
        } catch (RuntimeException e) { return null; }
    }

    /** "Garchomp blocked", in the grey of "immune". */
    private CharSequence blockedChip(Battle.Mon f, boolean dbl) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (dbl) {
            String nm = Battle.shown(f, false);
            sb.append(nm.length() > 11 ? nm.substring(0, 10) + "…" : nm).append(' ');
        }
        int st = sb.length();
        sb.append("blocked");
        sb.setSpan(new ForegroundColorSpan(0xFFB8B8B8), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sb;
    }

    /** A status move's chips: one for each live foe its priority can't reach, and none otherwise. */
    private List<CharSequence> blockedChips(JSONObject mv, Dex.Move d) {
        List<CharSequence> out = new ArrayList<>();
        boolean dbl = host.battle.activeCount > 1;
        for (int j = 0; j < host.battle.activeCount; j++) {
            Battle.Mon f = host.battle.foe().active[j];
            if (f == null || f.fainted) continue;
            if (priorityStop(mv, j) != null) out.add(blockedChip(f, dbl));
        }
        return out;
    }

    /**
     * One line per live foe: its name (doubles), then the damage estimate coloured by effectiveness and
     * "KO" when it would faint; with estimates off, just the effectiveness (nothing for a neutral hit in singles).
     */
    List<CharSequence> estimateChips(JSONObject mv, String type) {
        List<CharSequence> out = new ArrayList<>();
        boolean dbl = host.battle.activeCount > 1;
        for (int j = 0; j < host.battle.activeCount; j++) {
            Battle.Mon f = host.battle.foe().active[j];
            if (f == null || f.fainted) continue;
            String stop = priorityStop(mv, j);
            if (stop != null) { out.add(blockedChip(f, dbl)); continue; }
            Calc.Result r = host.battleCalc.calcAtk != null && host.calcOn() && j < host.battleCalc.calcFoes.length && host.battleCalc.calcFoes[j] != null ? host.battleCalc.estimate(mv, j) : null;
            float e = r != null ? (r.immune ? 0 : BattleSheets.moveEff(mv.optString("id"), r.type, f.types())) : BattleSheets.moveEff(mv.optString("id"), type, f.types());
            if (r == null && !dbl && e == 1f) continue;
            SpannableStringBuilder sb = new SpannableStringBuilder();
            if (dbl) {
                String nm = Battle.shown(f, false);
                sb.append(nm.length() > 11 ? nm.substring(0, 10) + "…" : nm).append(' ');
            }
            int col = e == 0 ? 0xFFB8B8B8 : e > 1 ? 0xFF7CFF9B : e < 1 ? 0xFFFFB0A8 : Color.WHITE;
            int st = sb.length();
            sb.append(r != null ? (r.immune ? "immune" : r.pct()) : e == 0 ? "immune" : e == 1f ? "1×" : effText(e));
            sb.setSpan(new ForegroundColorSpan(col), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            String ko = r == null || r.immune ? "" : r.ko(host.battleCalc.calcFoes[j].hpFrac);
            if (!ko.isEmpty()) {
                int k = sb.length();
                sb.append(ko.equals("KO") ? " KO" : " KO?");
                sb.setSpan(new ForegroundColorSpan(0xFFFFD34D), k, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            out.add(sb);
        }
        return out;
    }

    /** A bench tile: the icon beside the name (and status) and types · item, then the HP bar and percentage. */
    View monButton(JSONObject p, String tag, View.OnClickListener l) { return monButton(p, tag, true, l); }

    /** hpRow false leaves the HP line out (team preview, where everything is at full health). */
    View monButton(JSONObject p, String tag, boolean hpLine, View.OnClickListener l) {
        String species = p.optString("details").split(",")[0];
        String ident = Battle.shown(Battle.identName(p.optString("ident")), species, true);
        Battle.Mon tmp = new Battle.Mon();
        Battle.applyCondition(tmp, p.optString("condition"));

        LinearLayout b = new LinearLayout(host);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setPadding(dp(10), dp(6), dp(10), dp(6));
        b.setBackground(Views.ripple(host.C_BTN, Views.R_TILE));
        b.setClickable(true);
        b.setOnClickListener(l);

        LinearLayout top = new LinearLayout(host);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView mi = new ImageView(host);
        mi.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Icons.load(mi, species);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(34), dp(30));
        il.rightMargin = dp(6);
        il.leftMargin = -dp(4);
        top.addView(mi, il);
        LinearLayout col = new LinearLayout(host);
        col.setOrientation(LinearLayout.VERTICAL);
        top.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

        LinearLayout head = new LinearLayout(host);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView n = Views.text(host, (tag.isEmpty() ? "" : tag + "   ") + ident, 15, Color.WHITE, true);
        n.setSingleLine();
        n.setEllipsize(TextUtils.TruncateAt.END);
        n.setIncludeFontPadding(false);
        head.addView(n, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        if (!tmp.status.isEmpty() && !tmp.fainted)
            head.addView(Views.text(host, tmp.status.toUpperCase(), 11, Battle.statusColor(tmp.status), true));
        col.addView(head);
        Dex.Species sp = Dex.species(species);
        String item = p.optString("item", "");
        if (!item.isEmpty()) item = Dex.itemName(item);
        String sub = (sp != null ? TextUtils.join(" / ", sp.types) : "") + (item.isEmpty() ? "" : " · " + item);
        if (!sub.isEmpty()) {
            TextView t = Views.text(host, sub, 11, host.C_DIM, false);
            t.setSingleLine();
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setIncludeFontPadding(false);
            col.addView(t, Views.full(-1, 2));
        }
        b.addView(top);
        if (!hpLine) { b.setGravity(Gravity.CENTER_VERTICAL); return b; }
        b.addView(new View(host), new LinearLayout.LayoutParams(1, 0, 1));
        LinearLayout hpRow = new LinearLayout(host);
        hpRow.setGravity(Gravity.CENTER_VERTICAL);
        Views.HpBar bar = new Views.HpBar(host);
        bar.set(tmp.frac());
        hpRow.addView(bar, new LinearLayout.LayoutParams(0, dp(5), 1));
        TextView hp = Views.text(host, tmp.fainted ? "Fainted" : Math.round(tmp.frac() * 100) + "%", 11, MainActivity.C_TEXT, true);
        hp.setIncludeFontPadding(false);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hl.leftMargin = dp(8);
        hpRow.addView(hp, hl);
        if (host.tileExtra != null) {
            TextView in = Views.text(host, host.tileExtra, 11, host.tileExtra.startsWith("may") ? 0xFFFF8F8F : host.C_DIM, false);
            in.setIncludeFontPadding(false);
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            ip.leftMargin = dp(8);
            hpRow.addView(in, ip);
        }
        b.addView(hpRow);
        return b;
    }
}
