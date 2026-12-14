package dev.showdown.lite;

import static dev.showdown.lite.Views.dp;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/** Finding a battle: the ladder search, challenges, friends and the Challenge page. Works on MainActivity's state. */
final class Matchmaking {
    private final MainActivity host;
    private final SharedPreferences prefs;

    Matchmaking(MainActivity host, SharedPreferences prefs) {
        this.host = host;
        this.prefs = prefs;
    }

    // ================= actions =================
    /** Sends /utm for a format: the team in use, or none if the format brings its own. */
    boolean useTeamFor(String fmt) {
        if (!Formats.needsTeam(fmt)) { host.send("|/utm null"); return true; }
        Teams.T t = Teams.current(prefs);
        List<Team.Set> sets = t == null ? new ArrayList<>() : t.sets();
        if (sets.isEmpty()) {
            host.notice(Formats.name(fmt) + " needs a team. Add one here, then tap the format again.");
            host.go(MainActivity.M_TEAMS);
            return false;
        }
        host.send("|/utm " + Team.toJson(sets));
        Teams.noteSent(prefs, t);
        return true;
    }

    void search(String fmt) {
        host.lastFormat = fmt;
        prefs.edit().putString("lastFormat", fmt).apply(); // Home marks it "Last played"
        if (!host.named) {
            // Reconnecting, or signing back in: one sign-in is already on its way, so wait for it instead of
            // starting another (a second one for an account with a password fails, and several stack up).
            boolean saved = prefs.contains("sid") || !prefs.getString("name", "").isEmpty();
            if (host.signIn.loginBusy > 0 || host.signIn.trnPending || (host.challstr == null && saved)) {
                host.pendingSearch = fmt;
                host.signIn.pendingSearchAt = System.currentTimeMillis();
                host.notice(host.challstr == null ? "Reconnecting. The search starts once you're signed in." : "Signing in. The search starts when that's done.");
                return;
            }
            if (host.challstr == null) { host.notice("Still connecting. The dot turns green when it's ready."); return; }
            host.pendingSearch = fmt;
            host.signIn.pendingSearchAt = System.currentTimeMillis();
            host.hideKeyboard();
            String name = host.nameIn.getText().toString().trim();
            if (name.isEmpty()) name = "Lite" + (100000 + new Random().nextInt(900000));
            String n = name, cs = host.challstr;
            host.signIn.login(() -> Login.guestName(n, cs), false);
            return;
        }
        if (!useTeamFor(fmt)) return;
        host.send("|/search " + fmt);
        host.searching = true;
        host.searchingFmt = fmt;
        host.searchStart = System.currentTimeMillis();
        host.refresh();
    }

    /** The Challenge page's format (null = your first home format) and its two text fields (kept across rebuilds). */
    String challFmt;
    EditText chalIn, friendIn;

    /** Opens the Challenge page (challenge by name, and your friends), with this format picked if given. */
    void openChallenge(String fmt) {
        if (fmt != null) challFmt = fmt;
        host.go(MainActivity.M_CHALLENGE);
        queryFriends();
    }

    /** Asks the server whether each friend is online (answers arrive as |queryresponse|userdetails|). */
    long friendsAskedAt;

    void queryFriends() {
        if (!host.connected) return;
        friendsAskedAt = System.currentTimeMillis();
        List<String> fs = Friends.all(prefs);
        for (int i = 0; i < fs.size() && i < 50; i++) {
            String id = Login.toId(fs.get(i));
            host.main.postDelayed(() -> host.send("|/cmd userdetails " + id), 120L * i); // gently: the server rate-limits
        }
    }

    List<String> challengeFormats() {
        List<String> fmts = Formats.home(prefs);
        if (challFmt != null && !fmts.contains(challFmt)) fmts.add(0, challFmt);
        if (challFmt == null || !fmts.contains(challFmt)) challFmt = fmts.isEmpty() ? null : fmts.get(0);
        return fmts;
    }

    void challengeUser(String user) {
        user = user.trim();
        if (!host.named) { host.notice("Pick a name first (Account → Sign in), then challenge."); return; }
        if (Login.toId(user).isEmpty()) { host.notice("Type the name of the player to challenge."); return; }
        if (Login.toId(user).equals(Login.toId(host.username))) { host.notice("That's you."); return; }
        if (challFmt == null) { host.notice("Choose formats in Options first."); return; }
        if (host.challengeTo != null) { host.notice("You're already challenging " + host.challengeTo + ". Cancel that first."); return; }
        if (!useTeamFor(challFmt)) return;
        host.lastFormat = challFmt;
        host.send("|/challenge " + user + ", " + challFmt);
        host.notice("Challenged " + user + " to " + Formats.name(challFmt) + ".");
    }

    /** Home → Challenge: challenge a name in a format, and your friends list with who's online. */
    void buildChallenge() {
        List<String> fmts = challengeFormats();
        List<String> friends = Friends.all(prefs);
        host.pageHeader("Challenge", friends.isEmpty() ? "" : Friends.online(prefs) + " of " + friends.size() + " online");

        if (chalIn == null) chalIn = host.field("Player's name", false);
        if (friendIn == null) friendIn = host.field("Name to add", false);
        for (EditText e : new EditText[]{chalIn, friendIn})
            if (e.getParent() != null) ((android.view.ViewGroup) e.getParent()).removeView(e);

        // ---- pending challenges ----
        if (host.challengeTo != null) {
            String who = host.challengeTo;
            LinearLayout pw = Emerald.win(host);
            pw.addView(Emerald.label(host, "Waiting"));
            pw.addView(Emerald.value(host, who + " · " + Formats.name(host.challengeToFmt), 17), Views.full(-1, 4));
            pw.addView(host.winButton("Cancel challenge", v -> host.send("|/cancelchallenge " + who)), Views.full(48, 10));
            host.addWin(pw, 12);
        }
        if (host.challengesFrom != null) for (Iterator<String> it = host.challengesFrom.keys(); it.hasNext(); ) {
            String who = it.next(), fmt = host.challengesFrom.optString(who);
            LinearLayout iw = Emerald.win(host);
            iw.addView(Emerald.label(host, "Challenge from"));
            iw.addView(Emerald.value(host, who + " · " + Formats.name(fmt), 17), Views.full(-1, 4));
            LinearLayout row = Emerald.hrow(host);
            row.addView(fillButton("Accept", Emerald.ACCENT, v -> { if (useTeamFor(fmt)) host.send("|/accept " + who); }), Views.weight(1));
            LinearLayout.LayoutParams rp = Views.weight(1);
            rp.leftMargin = dp(8);
            row.addView(fillButton("Decline", Emerald.BTN, v -> host.send("|/reject " + who)), rp);
            iw.addView(row, Views.full(48, 10));
            host.addWin(iw, 12);
        }

        // ---- challenge by name ----
        LinearLayout cw = Emerald.win(host);
        cw.addView(Emerald.label(host, "Player"));
        cw.addView(chalIn, Views.full(46, 6));
        cw.addView(Emerald.label(host, "Format"), Views.full(-1, 12));
        if (fmts.isEmpty()) cw.addView(host.winButton("Choose formats in Options", v -> host.openFormats()), Views.full(48, 6));
        else {
            // One format per line, so a long name is never pushed off the edge; the chosen one is outlined.
            int selF = Math.max(0, fmts.indexOf(challFmt));
            for (int i = 0; i < fmts.size(); i++) {
                int ix = i;
                boolean on = i == selF;
                int acc = Emerald.ACCENT == Emerald.WIN ? Emerald.VAL : Emerald.ACCENT;
                TextView t = Views.text(host, Formats.name(fmts.get(i)), 14, on ? (Emerald.dark ? 0xFF9DBDFF : acc) : Emerald.TTL, true);
                t.setGravity(Gravity.CENTER_VERTICAL);
                t.setPadding(dp(12), 0, dp(12), 0);
                GradientDrawable cg = Views.round(on ? (Emerald.dark ? 0xFF1E2C47 : 0xFFE3EAFB) : Emerald.BTN == Emerald.WIN ? Emerald.FIELD : Emerald.BTN, 10);
                if (on) cg.setStroke(dp(1), acc);
                t.setBackground(cg);
                t.setOnClickListener(v -> { challFmt = fmts.get(ix); host.builtMode = -1; host.refresh(); });
                cw.addView(t, Views.full(38, 6));
            }
        }
        cw.addView(fillButton("Challenge", Emerald.ACCENT, v -> { host.hideKeyboard(); challengeUser(chalIn.getText().toString()); }), Views.full(52, 14));
        host.addWin(cw, 12);

        // ---- friends ----
        LinearLayout fw = Emerald.win(host);
        fw.addView(Emerald.label(host, friends.isEmpty() ? "Friends" : "Friends (" + friends.size() + ")"));
        LinearLayout add = Emerald.hrow(host);
        add.addView(friendIn, new LinearLayout.LayoutParams(0, dp(46), 1));
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-2, dp(46));
        ap.leftMargin = dp(8);
        TextView addB = fillButton("Add", Emerald.BTN, v -> {
            String n = friendIn.getText().toString().trim();
            if (Login.toId(n).isEmpty()) { host.notice("Type a name to add."); return; }
            if (!Friends.add(prefs, n)) { host.notice(n + " is already a friend."); return; }
            friendIn.setText("");
            host.hideKeyboard();
            if (host.connected) host.send("|/cmd userdetails " + Login.toId(n));
            host.builtMode = -1;
            host.refresh();
        });
        addB.setPadding(dp(20), 0, dp(20), 0);
        add.addView(addB, ap);
        fw.addView(add, Views.full(-2, 6));
        if (friends.isEmpty()) {
            TextView nf0 = Emerald.dim(host, "No friends yet. Add a name here, or tap Add friend after a battle.", 14);
            nf0.setSingleLine(false);
            fw.addView(nf0, Views.full(-1, 10));
        } else {
            // online first, then the rest, each in the order added
            List<String> sorted = new ArrayList<>(friends);
            sorted.sort((a, b) -> Integer.compare(Math.min(Friends.status(b), Friends.ONLINE), Math.min(Friends.status(a), Friends.ONLINE)));
            for (String f : sorted) fw.addView(friendRow(f), Views.full(-1, 6));
            fw.addView(Emerald.dim(host, "Tap a friend to challenge them in the format above. Hold to remove.", 12), Views.full(-1, 8));
        }
        host.addWin(fw, 12);
    }

    List<String> namesOf(List<String> fmts) {
        List<String> n = new ArrayList<>();
        for (String f : fmts) n.add(Formats.name(f));
        return n;
    }

    /** A filled button in the menu's colours (white text on dark fills; the light theme's own look otherwise). */
    TextView fillButton(String label, int fill, View.OnClickListener l) {
        TextView b = Views.text(host, label, 15, fill == Emerald.ACCENT && Emerald.dark ? Emerald.ON_FILL : Emerald.TTL, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Emerald.button(fill));
        b.setClickable(true);
        b.setOnClickListener(l);
        return b;
    }

    View friendRow(String name) {
        int st = Friends.status(name);
        LinearLayout r = Emerald.hrow(host);
        r.setBackground(Emerald.rowRipple());
        r.setPadding(dp(4), dp(8), dp(4), dp(8));
        View dot = st >= Friends.ONLINE ? Emerald.dot(host, Emerald.DOT_GREEN, Emerald.RIM_GREEN) : Emerald.dot(host, Emerald.DOT_GRAY, Emerald.RIM_GRAY);
        LinearLayout.LayoutParams dp1 = new LinearLayout.LayoutParams(dp(12), dp(12));
        dp1.rightMargin = dp(12);
        r.addView(dot, dp1);
        r.addView(Emerald.title(host, name, 16), MainActivity.textWeight());
        String what = st == Friends.BATTLING ? "In a battle" : st == Friends.ONLINE ? "Online" : st == Friends.OFFLINE ? "Offline" : host.connected ? "Checking…" : "";
        r.addView(Emerald.dim(host, what, 13));
        r.setClickable(true);
        r.setOnClickListener(v -> {
            if (st == Friends.OFFLINE) { host.notice(name + " is offline."); return; }
            challengeUser(name);
        });
        r.setOnLongClickListener(v -> {
            new Sheet(host)
                    .setMessage("Remove " + name + " from your friends?")
                    .setPositiveButton("Remove", (d, w) -> { Friends.remove(prefs, name); host.builtMode = -1; host.refresh(); })
                    .setNegativeButton("Cancel", null).show();
            return true;
        });
        return r;
    }
}
