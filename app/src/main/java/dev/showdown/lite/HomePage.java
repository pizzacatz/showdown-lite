package dev.showdown.lite;

import static dev.showdown.lite.Views.dp;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/** The Battle tab: the team in use, the focus, the format buttons and the challenge row. Drawn into MainActivity's page column. */
final class HomePage {
    private final MainActivity act;
    private final SharedPreferences prefs;

    HomePage(MainActivity act, SharedPreferences prefs) {
        this.act = act;
        this.prefs = prefs;
    }

    void buildMenu() {
        List<String> fmts = Formats.home(prefs);
        Teams.T team = Teams.current(prefs);
        String shown = act.signIn.homeName();
        String me = shown == null ? "" : Login.toId(shown);

        // ---- title: your name, sized and placed like every other page's title; the connection in words at the right ----
        // The connection is a dot (green online, red offline, grey not signed in); left of it, vibration on or off.
        LinearLayout px = Emerald.hrow(act);
        ImageView vib = new ImageView(act);
        vib.setImageResource(Views.haptics ? R.drawable.ic_vibe : R.drawable.ic_vibe_off);
        vib.setColorFilter(Emerald.dark ? Emerald.TTL : Emerald.NAVY);
        vib.setPadding(dp(9), dp(9), dp(9), dp(9));
        vib.setBackground(Emerald.rowRipple());
        vib.setContentDescription(Views.haptics ? "Vibration is on. Tap to turn it off." : "Vibration is off. Tap to turn it on.");
        vib.setOnClickListener(v -> {
            boolean now = !act.opt("vibration", true);
            prefs.edit().putBoolean("vibration", now).apply();
            Views.haptics = now;
            act.main.post(() -> Views.applyHaptics(act.getWindow().getDecorView()));
            // Turning it on is felt, turning it off is not: the tap tick is skipped for this icon (Views.quiet) and given here.
            if (now) {
                act.buzz(new long[]{0, 60});
                v.setHapticFeedbackEnabled(true);
                if (Views.tapHaptics) v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY, android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
            }
            act.notice(now ? "Vibration on" : "Vibration off");
            act.builtMode = -1;
            act.refresh();
        });
        Views.quiet = new java.lang.ref.WeakReference<>(vib);
        px.addView(vib, new LinearLayout.LayoutParams(dp(40), dp(40)));
        View dot = new View(act);
        dot.setBackground(Views.round(act.dotColor(), 5));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(10), dp(10));
        dl.leftMargin = dp(4);
        dl.rightMargin = dp(6);
        px.addView(dot, dl);
        act.pageHeader(shown != null ? act.shownName(shown) : "Showdown Lite", "", px);
        View hb = act.pinBar.getChildAt(0);
        hb.setBackground(Emerald.rowRipple());
        hb.setContentDescription(act.statusLine() + ". Opens Account.");
        hb.setOnClickListener(v -> act.go(MainActivity.M_ACCOUNT));
        if (act.update != null) act.addWin(act.updateWindow(), 0);

        // ---- team in use: the very card the Teams page shows, so it doesn't move when you switch tabs ----
        act.teamPages.teamRecords = History.byTeam(prefs);
        ImageView chev = Views.chevron(act, Emerald.DIM);
        chev.setPadding(dp(4), dp(3), 0, dp(3)); // in the card's 26dp slot
        LinearLayout tr = team != null ? act.teamPages.teamCard(team, true, chev, false, true) : new LinearLayout(act);
        if (team == null) {
            tr.setOrientation(LinearLayout.VERTICAL);
            tr.setBackground(Emerald.button(Emerald.WIN));
            tr.setPadding(dp(14), dp(14), dp(14), dp(14));
            tr.addView(Emerald.title(act, "No team yet", 16.5f));
            tr.addView(Emerald.dim(act, "Tap to add one. Random formats don't need a team.", 12.5f), Views.full(-1, 4));
        }
        tr.setClickable(true);
        tr.setContentDescription("Team in use: " + (team == null ? "none" : team.name) + ". Tap to change.");
        tr.setOnClickListener(v -> { if (Teams.all(prefs).isEmpty()) act.go(MainActivity.M_TEAMS); else act.teamPages.chooseTeam(); });
        act.addWin(tr, act.update != null ? 8 : 0);
        if (Focus.on(prefs)) act.addWin(act.reportPages.focusCard(), 8);

        // ---- things waiting on you: challenges, a best-of set's next game ----
        LinearLayout bw = Emerald.win(act);
        bw.setPadding(dp(14), dp(2), dp(14), dp(12));

        // incoming challenges
        if (act.challengesFrom != null) for (Iterator<String> it = act.challengesFrom.keys(); it.hasNext(); ) {
            String who = it.next(), fmt = act.challengesFrom.optString(who);
            TextView t = Emerald.title(act, who + " challenges you · " + Formats.name(fmt), 15);
            bw.addView(t, Views.full(-1, 10));
            LinearLayout row = Emerald.hrow(act);
            row.addView(act.winButton("Accept", v -> { if (act.matchmaking.useTeamFor(fmt)) act.send("|/accept " + who); }), Views.weight(1));
            LinearLayout.LayoutParams rp = Views.weight(1);
            rp.leftMargin = dp(8);
            row.addView(act.winButton("Decline", v -> act.send("|/reject " + who)), rp);
            bw.addView(row, Views.full(50, 6));
        }
        if (act.battle == null && act.serverMessages.boReadyCmd != null) {
            bw.addView(Emerald.title(act, "Your best-of set: game " + act.serverMessages.boNextGame + " is about to start", 15), Views.full(-1, 10));
            if (act.serverMessages.boReadySent) bw.addView(Emerald.dim(act, "Ready. Waiting for your opponent…", 14), Views.full(-1, 4));
            else bw.addView(act.winButton("I'm ready", v -> act.serverMessages.confirmReady()), Views.full(50, 6));
        }
        if (act.challengeTo != null) {
            String who = act.challengeTo;
            bw.addView(Emerald.title(act, "Waiting for " + who + " to accept · " + Formats.name(act.challengeToFmt), 15), Views.full(-1, 10));
            bw.addView(act.winButton("Cancel challenge", v -> act.send("|/cancelchallenge " + who)), Views.full(50, 6));
        }

        if (bw.getChildCount() > 0) act.addWin(bw, 8);

        TextView fl = Emerald.label(act, "Find a match");
        if (!Emerald.dark) fl.setTextColor(Emerald.NAVY);
        fl.setPadding(dp(4), 0, 0, 0);
        act.homeCol.addView(fl, Views.full(-1, 16));
        if (fmts.isEmpty()) act.addWin(act.winButton("Choose formats in Options", v -> act.openFormats()), 8);
        // The format you played last is the filled one (the first, until you have played).
        // The blue button never moves: it is the first format that is not a best-of set. "Last played" is said in words.
        int hl = -1;
        for (int fi = 0; fi < fmts.size() && hl < 0; fi++) if (!bestOf(fmts.get(fi))) hl = fi;
        for (int fi = 0; fi < fmts.size(); fi++) act.addWin(formatButton(fmts.get(fi), team, me, fi == hl), 8);

        int nf = Friends.all(prefs).size(), on = Friends.online(prefs);
        if (nf > 0 && System.currentTimeMillis() - act.matchmaking.friendsAskedAt > 60_000) act.main.post(act.matchmaking::queryFriends); // keep "N online" fresh
        LinearLayout ch = act.listRow("Challenge a player", nf == 0 ? "Friends or by name" : on > 0 ? on + " online" : nf + (nf == 1 ? " friend" : " friends"), "", v -> act.matchmaking.openChallenge(null));
        ch.setBackground(Emerald.button(Emerald.WIN)); // it opens a page; the lighter buttons above start a search
        act.addWin(ch, 12);
    }

    /** A best-of set (Bo3): its button is green wherever it is in the list. */
    static boolean bestOf(String id) {
        Formats.F ff = Formats.get(id);
        return id.matches(".*bo\\d+$") || (ff != null && ff.name.matches(".*\\(Bo\\d+\\).*"));
    }

    /** One format from Options: queues it with exactly what it shows; while searching, cancels. */
    View formatButton(String id, Teams.T team, String me, boolean first) {
        Formats.F ff = Formats.get(id);
        boolean challengeOnly = ff != null && !ff.searchable();
        boolean needsTeam = Formats.needsTeam(id);
        boolean on = act.searching && id.equals(act.searchingFmt);
        Ratings.R r = me.isEmpty() ? null : Ratings.get(me, id);

        LinearLayout b = Emerald.hrow(act);
        boolean dk = Emerald.dark;
        boolean bestOf = bestOf(id);
        b.setBackground(Emerald.button(on ? Emerald.SEARCHING : bestOf ? Emerald.BESTOF : dk ? (first ? Emerald.ACCENT : Emerald.BTN) : Emerald.WIN));
        if (!dk && first && !on && !bestOf) b.setBackground(Emerald.selected(Emerald.WIN)); // light theme: an outline marks it
        b.setPadding(dp(16), dp(10), dp(16), dp(10));
        b.setMinimumHeight(dp(60));
        LinearLayout left = new LinearLayout(act);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView ttl = Emerald.title(act, on ? "Cancel search" : Formats.name(id), 17);
        if (dk) ttl.setTextColor(Emerald.ON_FILL);
        left.addView(ttl, Views.full(-1, 0));
        Views.fitLine(ttl, 20);
        String sub = on ? Formats.name(id) + " · searching"
                : challengeOnly ? "Challenge only"
                : team == null && needsTeam ? "No team yet: tap to add one"
                : (id.equals(prefs.getString("lastFormat", "")) ? "Last played · " : "") + (needsTeam ? "Ladder" : "Random team");
        TextView subv = Emerald.dim(act, sub, 13);
        if (dk) subv.setTextColor(0xC8FFFFFF);
        left.addView(subv, Views.full(-1, 3));
        b.addView(left, Views.weight(1));

        LinearLayout right = new LinearLayout(act);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.END);
        // No rating yet: nothing on the right (a row of dashes said nothing).
        right.setVisibility(on || r != null ? View.VISIBLE : View.GONE);
        TextView big = Emerald.value(act, on ? act.elapsed() : r != null ? String.valueOf(r.elo) : "", 21);
        big.setGravity(Gravity.END);
        big.setFontFeatureSettings("tnum");
        if (dk) { big.setTextColor(Emerald.ON_FILL); big.setTypeface(Typeface.DEFAULT_BOLD); }
        right.addView(big);
        TextView small = Emerald.label(act, on ? "Waiting" : r != null ? "Elo" : "Unrated");
        small.setTextSize(10);
        small.setGravity(Gravity.END);
        if (dk) small.setTextColor(0xC8FFFFFF);
        right.addView(small);
        b.addView(right, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        if (on) act.searchTimer = big;

        b.setContentDescription((on ? "Cancel search, " : "Find a match, ") + Formats.name(id) + (r != null ? ", Elo " + r.elo : ""));
        b.setClickable(true);
        b.setOnClickListener(v -> {
            if (on) {
                act.send("|/cancelsearch");
                act.searching = false;
                act.searchingFmt = null;
                act.refresh();
            } else if (challengeOnly) act.matchmaking.openChallenge(id);
            else if (!act.connected) act.notice("Offline. Reconnecting; try again in a moment.");
            else {
                if (act.searching) act.send("|/cancelsearch");
                act.matchmaking.search(id);
            }
        });
        return b;
    }
}
