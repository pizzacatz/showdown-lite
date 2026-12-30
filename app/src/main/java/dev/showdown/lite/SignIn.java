package dev.showdown.lite;

import android.content.SharedPreferences;
import android.view.autofill.AutofillManager;
import java.util.function.Supplier;

/** Signing in: the remembered session on start, a name with or without a password, and the result. Works on MainActivity's state. */
final class SignIn {
    private final MainActivity host;
    private final SharedPreferences prefs;

    SignIn(MainActivity host, SharedPreferences prefs) {
        this.host = host;
        this.prefs = prefs;
    }

    // ================= login =================
    /** False once a login fails or the user signs out: stop showing the remembered name. */
    boolean rememberedOk = true;

    /**
     * The name to show: the signed-in name, or (while the automatic sign-in on startup is still under way)
     * the name from the last session, so home looks loaded at once instead of "-----" then the name.
     */
    String homeName() {
        if (host.named) return host.username;
        String n = prefs.getString("name", null);
        return rememberedOk && n != null && !n.isEmpty() ? n : null;
    }

    void autoLogin() {
        String cs = host.challstr, sid = prefs.getString("sid", null), name = prefs.getString("name", null);
        if (sid != null) login(() -> Login.resume(sid, cs), true);
        else if (name != null && !name.isEmpty()) login(() -> Login.guestName(name, cs), true);
    }

    /** Logins on their way: asked of the login server and not yet answered, and a name sent to the game server and not yet confirmed. */
    int loginBusy;
    boolean trnPending;
    long pendingSearchAt;

    void login(Supplier<Login.Result> call, boolean auto) {
        host.loginInfo.setText("Logging in…");
        loginBusy++;
        host.loginQ.execute(() -> {
            Login.Result r;
            try { r = call.get(); }
            catch (RuntimeException e) { r = new Login.Result(); r.error = String.valueOf(e.getMessage()); }
            final Login.Result res = r;
            host.main.post(() -> { loginBusy = Math.max(0, loginBusy - 1); if (!host.destroyed) onLoginResult(res, auto); });
        });
    }

    void onLoginResult(Login.Result r, boolean auto) {
        if (r.assertion != null) {
            trnPending = true;
            host.send("|/trn " + r.username + ",0," + r.assertion);
            host.serverMessages.ladderBots.accountFlagged = LadderBots.flagged(r.assertion);
            if (host.serverMessages.ladderBots.accountFlagged && !host.opt("allowBots", false)) host.notice(LadderBots.FLAG_NOTICE);
            SharedPreferences.Editor e = prefs.edit().putString("name", r.username);
            if (r.sid != null && host.opt("staySignedIn", true)) e.putString("sid", r.sid);
            e.apply();
            host.loginInfo.setText("");
            if (!auto) { // the password manager may offer to save this login: before the box is emptied, or it sees no password
                AutofillManager af = host.getSystemService(AutofillManager.class);
                if (af != null) af.commit();
            }
            host.passIn.setText("");
        } else if (r.needsPassword) {
            host.loginInfo.setText("“" + r.username + "” is registered — enter its password.");
            host.nameIn.setText(r.username);
            host.passIn.requestFocus();
            host.pendingSearch = null;
        } else {
            if (auto && prefs.contains("sid")) prefs.edit().remove("sid").apply();
            rememberedOk = false;
            host.loginInfo.setText("Login failed: " + r.error);
            host.pendingSearch = null;
        }
        host.refresh();
    }

    private boolean checkingBot;

    /**
     * Asks the login server again whether this account is labelled a bot, and shows the answer. It only reads:
     * the sign-in on the game server and the saved session stay as they are, whatever comes back.
     */
    void checkBotLabel() {
        String cs = host.challstr, sid = prefs.getString("sid", null), me = host.username;
        if (cs == null || !host.connected) { host.toast("Still connecting…"); return; }
        if (checkingBot) return;
        checkingBot = true;
        host.toast("Checking…");
        host.loginQ.execute(() -> {
            // Without a saved session only a name with no password gets an answer.
            Login.Result r = sid != null ? Login.resume(sid, cs) : Login.guestName(me, cs);
            host.main.post(() -> {
                checkingBot = false;
                if (host.destroyed || !host.named || !Login.toId(me).equals(Login.toId(host.username))) return;
                boolean same = r.username != null && Login.toId(r.username).equals(Login.toId(me));
                Boolean bot = same && r.error == null ? LadderBots.label(r.assertion) : null;
                if (bot != null) host.serverMessages.ladderBots.accountFlagged = bot;
                String title = bot == null ? "Couldn't check" : bot ? "Labelled as a bot" : "Not labelled as a bot";
                String msg = bot == null ? (r.needsPassword || "Session expired".equals(r.error)
                                ? "There is no saved session for this account. Sign in again with \"Stay signed in\" on in Options, then check again."
                                : "Showdown's login server didn't give a usable answer. Try again in a moment.")
                        : bot ? LadderBots.FLAG_NOTICE
                        : "Showdown's login server doesn't list " + me + " as a bot right now.";
                new Sheet(host).setTitle(title).setMessage(msg).setPositiveButton("OK", null).show();
            });
        });
    }

    void onLoginClicked() {
        String name = host.nameIn.getText().toString().trim(), pass = host.passIn.getText().toString();
        if (host.challstr == null) { host.toast("Still connecting…"); return; }
        if (name.isEmpty()) { host.toast("Enter a username"); return; }
        host.hideKeyboard();
        String cs = host.challstr;
        if (pass.isEmpty()) login(() -> Login.guestName(name, cs), false);
        else login(() -> Login.password(name, pass, cs), false);
    }
}
