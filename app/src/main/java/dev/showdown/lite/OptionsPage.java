package dev.showdown.lite;

import static dev.showdown.lite.Views.dp;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;

/**
 * The Options page: its settings, the full backup and restore, and the footer with the version, updates and
 * usage data. The rows are drawn with MainActivity's row helpers into its overlay list.
 */
final class OptionsPage {
    private final MainActivity act;
    private final SharedPreferences prefs;

    OptionsPage(MainActivity act, SharedPreferences prefs) {
        this.act = act;
        this.prefs = prefs;
    }

    /**
     * The options, in short groups. Anything with two states is a switch (also the ones Showdown words as
     * Show / Hide); a row that opens something ends in a chevron; the two volumes are sliders.
     */
    void renderOptions() {
        act.sectionHeader("Display");
        act.switchRow("Dark theme", "dark", true, false, () -> act.applyTheme(act.opt("dark", true)));
        act.switchRow("Vibration (the buzz on a long press, and the timer warnings)", "vibration", true, false, () -> {
            Views.haptics = act.opt("vibration", true);
            act.main.post(() -> Views.applyHaptics(act.getWindow().getDecorView()));
        });
        if (Views.haptics) act.switchRow("Tap feedback (a light tick when you tap a button)", "tapHaptic", false, false, () -> Views.tapHaptics = act.opt("tapHaptic", false));

        act.sectionHeader("Scene and sound");
        act.switchRow("Battle scene (the animated battle; off shows compact cards)", "anim", true, false, () -> { if (act.animOn()) { act.warmScene(); act.replayScene(); } });
        act.switchRow("Fast animations (shorter moves and messages)", "fastAnim", false, false, act::sendSceneOpts);
        act.switchRow("Skip turn button (on the battle scene while a turn plays; jumps to its end)", "skipTurn", true, false, act::watchScene);
        sliderRow("Music volume", "musicVol");
        sliderRow("Sound effects", "seVol");

        act.sectionHeader("Timer");
        act.switchRow("Start the timer (turns it on at the start of every battle)", "timer", false, false, () -> {
            if (act.opt("timer", false) && act.battle != null && !act.battle.ended && act.battle.request != null && act.timerRooms.add(act.battle.room))
                act.send(act.battle.room + "|/timer on");
        });
        if (Views.haptics) act.switchRow("Timer warning (vibrate at 30 s and 10 s left)", "timerBuzz", true, false, null);

        act.sectionHeader("Helpers above the moves");
        act.switchRow("Turn summary (what changed last turn)", "turnSummary", false, false, null);
        act.switchRow("Damage estimates (on the moves; hold a move for details)", "calc", true, false, null);
        act.switchRow("Speed check (who moves first)", "speedCheck", true, false, null);

        act.sectionHeader("When a battle ends");
        act.switchRow("Rematch button (offer and answer rematches)", "rematch", true, false, null);
        act.switchRow("Add friend button", "addFriend", true, false, null);
        act.switchRow("Watch replay button (opens the battle's replay at once; it needn't be saved)", "watchReplay", false, false, null);
        act.switchRow("Search again (finds another battle in the same format by itself)", "findAgain", false, false, null);
        act.switchRow(act.serverMessages.ladderBots.accountFlagged
                ? "Match with ladder bots (Showdown has marked this account as a bot, so off may not work: open a help ticket on its website, \"I've been wrongly flagged as a bot\")"
                : "Match with ladder bots (a change applies from your next search)", "allowBots", false, false, act.serverMessages::syncBots);

        act.sectionHeader("Log and chat");
        act.switchRow("Compact battle log (one line per action during a turn; Full log keeps Showdown's wording)", "compactLog", false, false, null);
        act.switchRow("Detailed battle log (targets, HP left, odds, field and more beside Showdown's wording in the full log)", "richLog", true, false, null);
        act.switchRow("Chat box (the text field and Send under the battle log)", "chatBox", true, false, null);
        act.switchRow("Nicknames (off shows species names)", "ignoreNicks", false, true, act::sendSceneOpts);
        act.switchRow("Opponent's name and chat", "ignoreOpp", false, true, act::sendSceneOpts);
        act.switchRow("Spectators' chat", "ignoreSpects", false, true, act::sendSceneOpts);
        act.switchRow("Battle chat (off hides all chat in the log)", "hideChat", false, true, act::sendSceneOpts);
        act.switchRow("Streaming (hides your name on screen)", "streaming", false, false, act::sendSceneOpts);

        act.sectionHeader("Replays");
        act.switchRow("Save replays (a file after each battle)", "replaySave", false, false, null);
        act.addOpt(act.optionRow("Replay folder", ReplayFiles.folderLabel(act, prefs) + " ›", null, v -> act.pickReplayFolder()));
        if (ReplayFiles.tree(prefs) != null)
            act.addOpt(act.optionRow("Use the app folder instead", null, null, v -> {
                prefs.edit().remove("replayTree").apply();
                act.renderFormatList();
            }));
        act.switchRow("Upload replays (to replay.pokemonshowdown.com)", "replayUpload", false, false, null);

        act.sectionHeader("Alerts");
        act.switchRow("Notifications (your move and battle over, while the app is in the background)", "notify", false, false, () -> {
            if (act.opt("notify", false)) Notify.askPermission(act);
        });
        act.switchRow("Alert sound (when a battle starts)", "alertSound", false, false, null);
        if (Views.haptics) act.switchRow("Battle start vibration (two short pulses when a battle starts)", "startBuzz", true, false, null);
        act.switchRow("Background battles (stay connected in other apps; shows a quiet notification)", "bgBattles", true, false, act::syncService);

        act.sectionHeader("Account");
        act.switchRow("Stay signed in", "staySignedIn", true, false, () -> { if (!act.opt("staySignedIn", true)) prefs.edit().remove("sid").apply(); });
    }

    // ---- full backup (Backup: one zip of the settings and data files) ----

    void fullBackup() {
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("application/zip")
                .putExtra(android.content.Intent.EXTRA_TITLE, "Showdown Lite backup " + new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date()) + ".zip");
        try { act.startActivityForResult(i, MainActivity.REQ_FULL_BACKUP); } catch (Exception e) { act.notice("No file picker on this phone."); }
    }

    void fullRestore() {
        if (act.battle != null && !act.battle.ended) { act.notice("Finish your battle first."); return; }
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(android.content.Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"});
        try { act.startActivityForResult(i, MainActivity.REQ_FULL_RESTORE); } catch (Exception e) { act.notice("No file picker on this phone."); }
    }

    static String plural(int n, String one) { return n + " " + one + (n == 1 ? "" : "s"); }

    void writeFullBackup(android.net.Uri uri) {
        java.util.Map<String, ?> all = new java.util.HashMap<>(prefs.getAll());
        int teams = Teams.all(prefs).size(), battles = History.all(prefs).size();
        String ver = act.appVersion();
        String made = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(new java.util.Date());
        java.io.File dir = act.getFilesDir();
        new Thread(() -> {
            String m;
            History.flush(); // a change made a moment ago is in the file before it is copied
            try (java.io.OutputStream o = act.getContentResolver().openOutputStream(uri, "wt")) {
                if (o == null) throw new java.io.IOException("can't write there");
                Backup.write(o, all, dir, ver, made);
                m = "Backed up " + plural(teams, "team") + " and " + plural(battles, "battle") + ".";
            } catch (Exception e) { m = "Couldn't save the backup: " + e.getMessage(); }
            String mm = m;
            act.main.post(() -> act.notice(mm));
        }, "full-backup").start();
    }

    void readFullBackup(android.net.Uri uri) {
        new Thread(() -> {
            Backup.Data data = null;
            String err = null;
            try (java.io.InputStream in = act.getContentResolver().openInputStream(uri)) {
                if (in == null) throw new java.io.IOException("it can't be opened");
                data = Backup.read(in);
            } catch (Exception e) { err = e.getMessage(); }
            Backup.Data d = data;
            String e2 = err;
            act.main.post(() -> {
                if (act.destroyed) return;
                if (d == null) { act.notice("Couldn't use that file: " + e2 + "."); return; }
                new Sheet(act)
                        .setTitle("Restore this backup?")
                        .setMessage("Backup" + (d.made.isEmpty() ? "" : " from " + d.made) + (d.app.isEmpty() ? "" : ", version " + d.app) + ":\n"
                                + plural(d.teams(), "team") + " and " + plural(d.battles(), "battle") + ".\n\n"
                                + "On this phone now:\n" + plural(Teams.all(prefs).size(), "team") + " and " + plural(History.all(prefs).size(), "battle") + ".\n\n"
                                + "Everything on this phone is replaced by the backup: teams, notes, history, coaching files, game plans and options. "
                                + "Coaching uploads turn off. Your sign-in and saved replay files stay. The app then restarts.")
                        .setPositiveButton("Restore", (dl, x) -> applyFullBackup(d))
                        .setNegativeButton("Cancel", null).show();
            });
        }, "full-restore").start();
    }

    /** Replaces the data files and settings with the backup's, then restarts the app so nothing held in memory is written back over them. */
    void applyFullBackup(Backup.Data d) {
        if (act.battle != null && !act.battle.ended) { act.notice("Finish your battle first."); return; }
        java.io.File dir = act.getFilesDir();
        android.content.Context app = act.getApplicationContext();
        new Thread(() -> {
            String token = Long.toHexString(System.nanoTime()) + Long.toHexString(new java.util.Random().nextLong());
            Backup.Swap swap;
            CoachStore.pauseForRestore();
            try {
                swap = Backup.swapFiles(d, dir, token);
            } catch (Exception e) {
                CoachStore.reset();
                String m = "Couldn't restore: " + e.getMessage() + ". Nothing was changed.";
                act.main.post(() -> act.notice(m));
                return;
            }
            android.content.SharedPreferences.Editor e = prefs.edit();
            for (String k : prefs.getAll().keySet()) if (!Backup.SKIP.contains(k)) e.remove(k);
            for (java.util.Map.Entry<String, Object> en : d.prefs.entrySet()) {
                Object v = en.getValue();
                if (v instanceof String) e.putString(en.getKey(), (String) v);
                else if (v instanceof Boolean) e.putBoolean(en.getKey(), (Boolean) v);
                else if (v instanceof Integer) e.putInt(en.getKey(), (Integer) v);
                else if (v instanceof Long) e.putLong(en.getKey(), (Long) v);
                else if (v instanceof Float) e.putFloat(en.getKey(), (Float) v);
                else if (v instanceof java.util.Set) { @SuppressWarnings("unchecked") java.util.Set<String> s = (java.util.Set<String>) v; e.putStringSet(en.getKey(), s); }
            }
            e.remove("coachUrl").remove("coachLast").remove("coachError").remove("coachPending");
            e.putString(Backup.TOKEN_PREF, token); // says, with the files' own token, that both halves of the restore are in
            if (!e.commit()) {
                // The settings are not on disk, so the files go back too. What is in memory is the backup's by now:
                // the restart below loads the old settings again, so nothing half-restored is ever written.
                swap.rollback();
                act.main.post(() -> act.notice("Couldn't restore: the settings could not be saved. Nothing was changed."));
                try { Thread.sleep(2500); } catch (InterruptedException ignored) { }
            } else swap.finish();
            android.content.Intent i = app.getPackageManager().getLaunchIntentForPackage(app.getPackageName());
            if (i != null) {
                i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
                app.startActivity(i);
            }
            System.exit(0);
        }, "full-restore-apply").start();
    }

    /** The app's version, what changed, updates, and the usage data behind the "Most used" lists. */
    void versionFooter() {
        CoachSettings.show(act, prefs);
        act.sectionHeader("Your data");
        act.addOpt(act.optionRow("Back up app data to a file (teams, notes, history, coaching files, game plans and options; not saved replays or the sign-in)", "›", null, v -> fullBackup()));
        act.addOpt(act.optionRow("Restore everything from a backup file", "›", null, v -> fullRestore()));
        act.sectionHeader("About");
        View about = act.optionRow("Showdown Lite", act.appVersion(), null, null);
        about.setClickable(false);
        act.addOpt(about);
        act.addOpt(act.optionRow("What's new (the list of changes, version by version)", "›", null,
                v -> act.openUrl("https://github.com/pizzacatz/showdown-lite/blob/main/CHANGELOG.md")));
        if (act.update != null) act.addOpt(act.updateWindow());
        else act.addOpt(act.optionRow("Check for updates", act.updateStatus != null ? act.updateStatus : "›", null,
                v -> act.checkForUpdate(true)));
        act.switchRow("Check for updates on start (once an hour at most)", "autoUpdate", true, false, null);
        String um = Dex.usageMonth();
        String when = um;
        try {
            java.util.Date d = new java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.US).parse(um);
            if (d != null) when = new java.text.SimpleDateFormat("MMMM yyyy", java.util.Locale.US).format(d);
        } catch (Exception ignored) { }
        act.addOpt(act.optionRow("Usage data (" + (when.isEmpty() ? "what" : when + ": what") + " the Most used lists and default sets come from)",
                usageStatus != null ? usageStatus : "Update", null, v -> {
                    usageStatus = "Checking…";
                    act.renderFormatList();
                    Dex.refreshUsage(act, m -> act.main.post(() -> {
                        usageStatus = m;
                        prefs.edit().putLong("usageCheckedAt", System.currentTimeMillis()).apply();
                        if (act.overlay != MainActivity.OV_NONE) act.renderFormatList();
                    }));
                }));
    }

    /** A volume: label, a slider from off to 100% in steps of 5, and the figure. */
    void sliderRow(String label, String key) {
        LinearLayout r = Emerald.hrow(act);
        r.setPadding(dp(16), dp(4), dp(14), dp(4));
        r.setMinimumHeight(dp(52));
        TextView t = Views.text(act, label, 15, Emerald.TTL, false);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        r.addView(t, new LinearLayout.LayoutParams(dp(112), -2));
        android.widget.SeekBar bar = new android.widget.SeekBar(act);
        bar.setMax(20);
        bar.setProgress(Math.min(100, prefs.getInt(key, 0)) / 5);
        int accent = Emerald.ACCENT == Emerald.WIN ? Emerald.VAL : Emerald.ACCENT;
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
        bar.setThumbTintList(android.content.res.ColorStateList.valueOf(accent));
        bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Emerald.dark ? 0xFF596273 : 0xFF8E95AD));
        bar.setProgressBackgroundTintMode(android.graphics.PorterDuff.Mode.SRC_IN);
        bar.setContentDescription(label);
        r.addView(bar, new LinearLayout.LayoutParams(0, dp(40), 1));
        int v0 = prefs.getInt(key, 0);
        TextView val = Views.text(act, v0 == 0 ? "Off" : v0 + "%", 14, Emerald.DIM, false);
        val.setGravity(Gravity.END);
        r.addView(val, new LinearLayout.LayoutParams(dp(44), -2));
        bar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar sb, int p2, boolean user) {
                if (!user) return;
                prefs.edit().putInt(key, p2 * 5).apply();
                val.setText(p2 == 0 ? "Off" : p2 * 5 + "%");
                act.sendSceneOpts();
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar sb) { }
            @Override public void onStopTrackingTouch(android.widget.SeekBar sb) { }
        });
        act.addOpt(r);
    }

    String usageStatus;
}
