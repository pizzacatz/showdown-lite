package dev.showdown.lite;

import static dev.showdown.lite.Views.dp;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Plays a saved replay like the battle screen: Showdown's animated scene on top, replay controls, and the
 * Showdown-styled log underneath, which follows playback line by line. Same colours as the battle screen.
 */
public final class ReplayActivity extends Activity {
    private static final int C_BG = 0xFF0F1115, C_PANEL = 0xFF161A21, C_BTN = 0xFF262C36, C_ACCENT = 0xFF3D7BF0,
            C_TEXT = 0xFFE6E9EE;
    /** Showdown's replay speeds: message fade ms, message shown ms. */
    private static final String[] SPEED_NAMES = {"Very slow", "Slow", "Normal", "Fast", "Hyper"};
    private static final int[][] SPEEDS = {{1000, 1000}, {500, 1000}, {300, 700}, {50, 300}, {40, 1}};
    private static final int C_SLOW = 0xFF3D7BF0, C_MID = 0xFF35B567, C_FAST = 0xFFD9443F;

    private final Handler main = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private Scene scene;
    private boolean champs = true; // a Champions format: its own move data
    private RichLog richNotes; // the loaded log's notes: a folded turn's summary comes from here
    private TextView titleView, turnText, playBtn, logView, speedText, musicBtn;
    private ScrollView logScroll;
    private SeekBar seek, speedBar;
    private TextView keyBtn;
    private boolean dragging, destroyed, music;
    private final List<String> lines = new ArrayList<>();
    private final List<CharSequence> chunks = new ArrayList<>(); // styled log text per protocol line
    /** The compact log (one line per action) for the whole replay, and how much of it each protocol line reaches. */
    private SpannableStringBuilder compactText;
    private int[] compactEnds;
    private boolean compact;
    private TextView logToggle, fullToggle;
    /** Full log: the whole battle is in the log, however far the replay has played. bigLog: the log has the screen to itself. */
    private boolean fullLog, bigLog, pausedForLog, paused;
    private int step; // where the scene was when it was last asked
    private final List<android.view.View> aboveLog = new ArrayList<>(); // what a full-screen log hides
    private Object backCall; // Android 13+: Back leaves the full-screen log first
    private int shown = -1, totalTurns, speed = 2;
    private String view = "p1";
    // Train: the replay stops at each turn and asks what the other side will do, then grades it
    private boolean trainOn;
    private TextView trainBtn;
    private LinearLayout trainBox;
    private int askedTurn = -1, trainRight, trainCounted;
    private List<Train.Call> rcalls = new ArrayList<>(), rlast = new ArrayList<>();
    private boolean rlocked;
    // What was added to the battle when it was played: stars, notes, calls, what the app learned (see Marks)
    private String room = "";
    private int userKey, curTurn;
    private boolean notesOn;
    private List<String[]> marks = new ArrayList<>();
    private TextView starBtn, nextStarBtn, notesToggle;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Views.density = getResources().getDisplayMetrics().density;
        prefs = getSharedPreferences("sd", MODE_PRIVATE);
        // Android can recreate just the viewer after the process was killed.
        Backup.recover(getFilesDir(), prefs.getString(Backup.TOKEN_PREF, ""));
        History.init(this, prefs);
        CoachStore.init(getApplicationContext(), prefs);
        Scene.noTips = false; // a replay is review: details on a hold, whatever the mode
        room = getIntent().getStringExtra("room") == null ? "" : getIntent().getStringExtra("room");
        userKey = getIntent().getIntExtra("keyTurn", 0);
        notesOn = prefs.getBoolean("replayNotes", false);
        marks = Marks.load(this, room);
        speed = Math.max(0, Math.min(SPEEDS.length - 1, prefs.getInt("replaySpeed2", 2)));
        music = prefs.getBoolean("replayMusic", prefs.getInt("musicVol", 0) > 0);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        buildUi();
        Uri uri = getIntent().getData();
        if (uri == null) { finish(); return; }
        new Thread(() -> {
            try {
                String html = ReplayFiles.read(this, uri);
                runOnUiThread(() -> load(html));
            } catch (Exception e) {
                runOnUiThread(() -> fail("Couldn't open this replay: " + e.getMessage()));
            }
        }, "replay-read").start();
    }

    @SuppressWarnings("deprecation")
    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_PANEL);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v, ins) -> {
                android.graphics.Insets i = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        getWindow().setStatusBarColor(C_PANEL);
        getWindow().setNavigationBarColor(C_PANEL);

        // top bar, as in battle
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(14), 0, dp(10), 0);
        top.setBackgroundColor(C_PANEL);
        titleView = Views.text(this, "Replay", 14, C_TEXT, true);
        titleView.setSingleLine();
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleView.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(titleView, Views.weight(1));
        trainBtn = Views.text(this, "Train", 13, Color.WHITE, true);
        trainBtn.setGravity(Gravity.CENTER);
        trainBtn.setPadding(dp(12), 0, dp(12), 0);
        trainBtn.setOnClickListener(v -> setTrain(!trainOn));
        LinearLayout.LayoutParams tbp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32));
        tbp.rightMargin = dp(6);
        top.addView(trainBtn, tbp);
        musicBtn = Views.text(this, "Music", 13, Color.WHITE, true);
        musicBtn.setGravity(Gravity.CENTER);
        musicBtn.setPadding(dp(12), 0, dp(12), 0);
        musicBtn.setOnClickListener(v -> setMusic(!music));
        renderMusic();
        top.addView(musicBtn, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32)));
        root.addView(top, Views.full(44, 0));
        aboveLog.add(top);

        // the animated scene
        try {
            scene = new Scene(this, () -> main.post(() -> fail("Showdown's battle engine didn't load. It needs internet the first time.")));
            root.addView(scene, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            aboveLog.add(scene);
            scene.warm();
            sendOpts();
        } catch (Throwable t) {
            scene = null;
        }

        // controls
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setBackgroundColor(C_BG);
        controls.setPadding(dp(8), dp(6), dp(8), dp(8));

        LinearLayout r1 = new LinearLayout(this);
        r1.setGravity(Gravity.CENTER_VERTICAL);
        turnText = Views.text(this, "Start", 14, C_TEXT, true);
        turnText.setFontFeatureSettings("tnum");
        turnText.setGravity(Gravity.CENTER);
        turnText.setPadding(dp(10), 0, dp(10), 0);
        turnText.setMinWidth(dp(96));
        turnText.setBackground(Views.ripple(C_BTN, Views.R_SMALL));
        turnText.setOnClickListener(v -> pickTurn());
        r1.addView(turnText, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36)));
        seek = new SeekBar(this);
        seek.setContentDescription("Turn: drag to move through the replay");
        seek.setPadding(dp(14), 0, dp(10), 0);
        seek.setProgressTintList(ColorStateList.valueOf(C_ACCENT));
        seek.setThumbTintList(ColorStateList.valueOf(C_ACCENT));
        seek.setProgressBackgroundTintList(ColorStateList.valueOf(0xFF4A5260));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (user) turnText.setText(turnLabel(p));
            }
            @Override public void onStartTrackingTouch(SeekBar s) { dragging = true; }
            @Override public void onStopTrackingTouch(SeekBar s) {
                dragging = false;
                if (scene != null) scene.run("psSeekTurn(" + s.getProgress() + ")");
            }
        });
        r1.addView(seek, Views.weight(1));
        // The turn the battle was decided on (see keyTurn): one tap goes there. Hidden until the file says there is one.
        keyBtn = Views.text(this, "", 13, C_TEXT, true);
        keyBtn.setGravity(Gravity.CENTER);
        keyBtn.setPadding(dp(10), 0, dp(10), 0);
        keyBtn.setBackground(Views.ripple(C_BTN, Views.R_SMALL));
        keyBtn.setVisibility(android.view.View.GONE);
        r1.addView(keyBtn, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36)));
        // Your own marks: star the turn on screen, and step through the starred turns (and the one you said decided it)
        starBtn = Views.text(this, "☆", 17, C_TEXT, true);
        starBtn.setGravity(Gravity.CENTER);
        starBtn.setBackground(Views.ripple(C_BTN, Views.R_SMALL));
        starBtn.setOnClickListener(v -> {
            if (room.isEmpty() || curTurn < 1) return;
            boolean on = Marks.toggleStar(this, room, curTurn);
            marks = Marks.load(this, room);
            if (!on && stops().contains(curTurn)) { // the star is off but the turn is still stepped to: say why
                boolean noted = false;
                for (String[] m : marks) if (m[1].equals(Marks.NOTE) && Marks.turn(m) == curTurn) noted = true;
                Toast.makeText(this, "Star taken off. Turn " + curTurn + " stays in the ★ list because "
                        + (noted ? "it has a note." : "you named it as the turn that decided the battle."), Toast.LENGTH_LONG).show();
            }
            History.E e = History.lookup(prefs, room, null);
            if (e != null) { e.stars = Marks.starTurns(marks).size(); History.save(prefs, History.all(prefs)); CoachStore.changed(e.room); }
            renderStars();
            loadText();
        });
        LinearLayout.LayoutParams sbp = new LinearLayout.LayoutParams(dp(40), dp(36));
        sbp.leftMargin = dp(6);
        r1.addView(starBtn, sbp);
        nextStarBtn = Views.text(this, "★ ▶", 13, 0xFFFFD34D, true);
        nextStarBtn.setGravity(Gravity.CENTER);
        nextStarBtn.setPadding(dp(8), 0, dp(8), 0);
        nextStarBtn.setBackground(Views.ripple(C_BTN, Views.R_SMALL));
        nextStarBtn.setContentDescription("Go to the next starred turn");
        nextStarBtn.setOnClickListener(v -> {
            java.util.TreeSet<Integer> st = stops();
            if (st.isEmpty() || scene == null) return;
            Integer to = st.higher(curTurn);
            if (to == null) to = st.first();
            seek.setProgress(to);
            turnText.setText(turnLabel(to));
            scene.run("psSeekTurn(" + to + ")");
        });
        LinearLayout.LayoutParams nsp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36));
        nsp.leftMargin = dp(6);
        r1.addView(nextStarBtn, nsp);
        starBtn.setVisibility(room.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
        renderStars();
        controls.addView(r1, Views.full(40, 0));

        LinearLayout r2 = new LinearLayout(this);
        TextView prev = Views.button(this, "◀  Turn", C_BTN, v -> { if (scene != null) scene.run("psSeekBy(-1)"); });
        playBtn = Views.button(this, "❚❚  Pause", C_ACCENT, v -> { if (scene != null) scene.run("psPlayPause()"); });
        TextView next = Views.button(this, "Turn  ▶", C_BTN, v -> { if (scene != null) scene.run("psSeekBy(1)"); });
        for (TextView t : new TextView[]{prev, playBtn, next}) t.setTextSize(16);
        r2.addView(prev, Views.weight(1));
        LinearLayout.LayoutParams mp = Views.weight(1.2f);
        mp.leftMargin = dp(6);
        mp.rightMargin = dp(6);
        r2.addView(playBtn, mp);
        r2.addView(next, Views.weight(1));
        controls.addView(r2, Views.full(54, 4));

        controls.addView(buildSpeedRow(), Views.full(40, 6));
        trainBox = new LinearLayout(this);
        trainBox.setOrientation(LinearLayout.VERTICAL);
        trainBox.setBackground(Views.round(C_PANEL, 10));
        trainBox.setPadding(dp(12), dp(8), dp(12), dp(10));
        trainBox.setVisibility(android.view.View.GONE);
        controls.addView(trainBox, Views.full(-1, 8));
        renderTrainBtn();
        root.addView(controls, Views.full(-1, 0));
        aboveLog.add(controls);

        // the log's header: its name, and what it shows: the training notes, one line per action, the whole battle
        LinearLayout lh = new LinearLayout(this);
        lh.setGravity(Gravity.CENTER_VERTICAL);
        lh.setBackgroundColor(PsLog.BG);
        lh.setPadding(dp(12), 0, dp(10), 0);
        TextView ll = Views.text(this, "BATTLE LOG", 11, 0xFF8D96A6, true);
        ll.setLetterSpacing(0.09f);
        ll.setSingleLine(true);
        ll.setGravity(Gravity.CENTER_VERTICAL);
        lh.addView(ll, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1));
        // Training notes: the calls made and what the app learned, at the turn they belong to. Off, the log is the battle's own.
        notesToggle = headToggle(lh, "Notes", v -> {
            notesOn = !notesOn;
            prefs.edit().putBoolean("replayNotes", notesOn).apply();
            renderLogToggles();
            loadText();
        });
        boolean anyNotes = false;
        for (String[] m : marks) if (m[1].equals(Marks.CALL) || m[1].equals(Marks.LEARN)) anyNotes = true;
        notesToggle.setVisibility(anyNotes ? android.view.View.VISIBLE : android.view.View.GONE);
        compact = prefs.getBoolean("replayCompact", prefs.getBoolean("compactLog", false)); // starts as the battle option is set
        logToggle = headToggle(lh, "Compact", v -> {
            compact = !compact;
            prefs.edit().putBoolean("replayCompact", compact).apply();
            renderLogToggles();
            redrawLog();
        });
        fullToggle = headToggle(lh, "Full log", v -> {
            fullLog = !fullLog;
            renderLogToggles();
            logView.setText(""); // opens at the turn on screen, not at what was read before
            redrawLog();
        });
        renderLogToggles();
        root.addView(lh, Views.full(44, 0));

        // the log, styled like Showdown's
        logScroll = new ScrollView(this);
        logScroll.setBackgroundColor(PsLog.BG);
        logScroll.setFillViewport(true);
        logView = Views.text(this, "Loading…", 13.5f, PsLog.TEXT, false);
        PsLog.attach(logView, new PsLog.Taps() {
            @Override public void mon(String side, String name, float x, float y) {
                if (scene == null) return;
                int[] a = new int[2], b = new int[2];
                logView.getLocationInWindow(a);
                scene.getLocationInWindow(b);
                scene.tipFor(side, name, a[0] + Math.round(x) - b[0], a[1] + Math.round(y) - b[1]);
            }
            @Override public void move(String name) {
                CharSequence[] t = PsLog.moveText(name, champs);
                new Sheet(ReplayActivity.this).setTitle(t[0]).setMessage(t[1]).setPositiveButton("Close", null).show();
            }
            @Override public void turn(PsLog.Hit h) {
                if (!(logView.getText() instanceof android.text.Editable)) return;
                int n;
                try { n = Integer.parseInt(h.a); } catch (RuntimeException e) { return; }
                PsLog.toggleFold((android.text.Editable) logView.getText(), h, richNotes == null ? "" : richNotes.summary(n));
                logView.requestLayout();
            }
            @Override public void watch(int turn) {
                if (scene == null) return;
                pausedForLog = false; // it plays from there in any case
                setBigLog(false);
                scrollToTurn(turn);
                seek.setProgress(turn);
                turnText.setText(turnLabel(turn));
                scene.run("if(B){B.seekTurn(" + turn + ");if(B.paused)B.play();}");
            }
        }, () -> setBigLog(!bigLog));
        logView.setPadding(dp(12), dp(8), dp(12), dp(8));
        logView.setLineSpacing(dp(2), 1f);
        logScroll.addView(logView);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0);
        lp.weight = 1;
        root.addView(logScroll, lp);
        setContentView(root);
    }

    /** Speed slider: five notches, Very slow at the left end; blue (slow), green (normal), red (fast). */
    private LinearLayout buildSpeedRow() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        speedText = Views.text(this, "", 13, C_TEXT, true);
        speedText.setGravity(Gravity.CENTER);
        speedText.setMinWidth(dp(96));
        row.addView(speedText, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        speedBar = new SeekBar(this);
        speedBar.setContentDescription("Playback speed");
        speedBar.setMax(SPEEDS.length - 1);
        speedBar.setPadding(dp(14), 0, dp(14), 0);
        android.graphics.drawable.GradientDrawable track = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, new int[]{C_SLOW, C_MID, C_FAST});
        track.setCornerRadius(dp(3));
        android.graphics.drawable.LayerDrawable ld = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{track});
        ld.setLayerGravity(0, Gravity.CENTER_VERTICAL | Gravity.FILL_HORIZONTAL);
        ld.setLayerHeight(0, dp(6));
        speedBar.setProgressDrawable(ld);
        android.graphics.drawable.GradientDrawable tick = new android.graphics.drawable.GradientDrawable();
        tick.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        tick.setColor(0xFFE6E9EE);
        tick.setSize(dp(8), dp(8));
        speedBar.setTickMark(tick);
        speedBar.setProgress(speed);
        speedBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) { if (user) setSpeed(p); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        row.addView(speedBar, Views.weight(1));

        TextView sw = Views.smallButton(this, "Switch sides", C_BTN, v -> switchSides());
        sw.setTextSize(13);
        sw.setMinHeight(dp(36));
        sw.setPadding(dp(12), 0, dp(12), 0);
        row.addView(sw, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36)));
        renderSpeed();
        return row;
    }

    private int speedColor(int i) {
        return i < 2 ? C_SLOW : i == 2 ? C_MID : C_FAST;
    }

    private void renderSpeed() {
        int c = speedColor(speed);
        speedText.setText(SPEED_NAMES[speed]);
        speedText.setTextColor(c == C_SLOW ? 0xFF7FA8FF : c == C_MID ? 0xFF5FD48C : 0xFFF07470);
        speedBar.setThumbTintList(ColorStateList.valueOf(c));
    }

    private void setSpeed(int i) {
        if (i == speed) return;
        speed = i;
        prefs.edit().putInt("replaySpeed2", i).apply();
        if (scene != null) scene.run("psSpeed(" + SPEEDS[i][0] + "," + SPEEDS[i][1] + ")");
        renderSpeed();
    }

    /** An on/off button, as Train and Music are: filled while it is on. Its name never changes. */
    private void renderToggle(TextView t, boolean on, String says) {
        t.setBackground(Views.ripple(on ? C_ACCENT : C_BTN, Views.R_SMALL));
        t.setContentDescription(says);
    }

    private TextView headToggle(LinearLayout row, String name, android.view.View.OnClickListener l) {
        TextView t = Views.text(this, name, 13, Color.WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setPadding(dp(12), 0, dp(12), 0);
        t.setOnClickListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32));
        p.leftMargin = dp(6);
        row.addView(t, p);
        return t;
    }

    private void renderMusic() { renderToggle(musicBtn, music, music ? "Music is on" : "Music is off"); }

    private void setMusic(boolean on) {
        music = on;
        prefs.edit().putBoolean("replayMusic", on).apply();
        renderMusic();
        if (scene != null) sendOpts();
    }

    private int musicVolume() {
        if (!music) return 0;
        int v = prefs.getInt("musicVol", 0);
        return v > 0 ? v : 50;
    }

    /** Tapping the turn counter: jump straight to a turn. */
    private void pickTurn() {
        if (scene == null || totalTurns <= 0) return;
        android.widget.NumberPicker np = new android.widget.NumberPicker(this);
        String[] names = new String[totalTurns + 1];
        for (int i = 0; i <= totalTurns; i++) names[i] = i == 0 ? "Start" : "Turn " + i;
        np.setMinValue(0);
        np.setMaxValue(totalTurns);
        np.setDisplayedValues(names);
        np.setWrapSelectorWheel(false);
        np.setValue(Math.min(totalTurns, seek.getProgress()));
        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        box.setPadding(0, dp(8), 0, 0);
        box.addView(np, new android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Go to turn")
                .setView(box)
                .setPositiveButton("Go", (d, w) -> {
                    int t = np.getValue();
                    seek.setProgress(t);
                    turnText.setText(turnLabel(t));
                    scene.run("psSeekTurn(" + t + ")");
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private String me() {
        String m = getIntent().getStringExtra("me");
        return m == null ? "" : m;
    }

    private void sendOpts() {
        try {
            JSONObject o = new JSONObject();
            o.put("music", musicVolume());
            o.put("se", prefs.getInt("seVol", 0));
            o.put("ignoreNicks", prefs.getBoolean("ignoreNicks", false));
            o.put("ignoreOpp", prefs.getBoolean("ignoreOpp", false));
            o.put("streaming", prefs.getBoolean("streaming", false));
            o.put("me", me());
            scene.opts(o);
        } catch (Exception ignored) { }
    }

    /** Pulls the protocol log out of a Showdown replay file and starts playback. */
    private void load(String html) {
        Matcher m = Pattern.compile("<script type=\"text/plain\" class=\"(?:battle-log-data|log)\">(.*?)</script>",
                Pattern.DOTALL).matcher(html);
        if (!m.find()) { fail("This file isn't a Showdown replay."); return; }
        String tier = "", p1 = "", p2 = "";
        for (String l : m.group(1).replace("\\/", "/").split("\n")) {
            l = l.replace("\r", "");
            if (l.isEmpty()) continue;
            lines.add(l);
            if (l.startsWith("|turn|")) totalTurns++;
            else if (l.startsWith("|tier|")) tier = l.substring(6);
            else if (l.startsWith("|player|p1|") && l.length() > 11) p1 = l.substring(11).split("\\|")[0];
            else if (l.startsWith("|player|p2|") && l.length() > 11) p2 = l.substring(11).split("\\|")[0];
        }
        List<String> whole = ReplayFiles.whole(lines);
        if (whole != lines) { // the opening was saved twice (a reconnect, before 0.63.3): play the battle once
            List<String> keep = new ArrayList<>(whole);
            lines.clear();
            lines.addAll(keep);
            totalTurns = 0;
            for (String l : lines) if (l.startsWith("|turn|")) totalTurns++;
        }
        addMissingWin(p1, p2);
        String meId = Login.toId(me());
        if (!meId.isEmpty() && meId.equals(Login.toId(p2))) view = "p2"; // your side at the bottom
        // Who played, then the format under it in small type (the format alone used to push the names off the bar).
        SpannableStringBuilder tt = new SpannableStringBuilder(p1 + " vs " + p2);
        if (!tier.isEmpty()) {
            int s0 = tt.length();
            tt.append('\n').append(tier.replaceFirst("^\\[Gen 9\\] ", "").replaceFirst("^\\[Gen 9 Champions\\] ", "Champions · "));
            tt.setSpan(new android.text.style.RelativeSizeSpan(0.8f), s0, tt.length(), 0);
            tt.setSpan(new android.text.style.ForegroundColorSpan(0xFF8D96A6), s0, tt.length(), 0);
            tt.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.NORMAL), s0, tt.length(), 0);
        }
        titleView.setSingleLine(false);
        titleView.setMaxLines(2);
        titleView.setText(tt);
        seek.setMax(Math.max(1, totalTurns));
        champs = tier.contains("Champions");
        int[] key = keyTurn(lines, p1, p2);
        if (key != null && key[0] >= 1) {
            String who = key[1] == 0 ? p1 : p2;
            keyBtn.setText("Key turn " + key[0]);
            keyBtn.setContentDescription("Go to turn " + key[0] + ", where " + (meId.equals(Login.toId(who)) ? "you" : who) + " took a " + key[2] + "–" + key[3] + " lead in Pokémon and never lost it");
            keyBtn.setVisibility(android.view.View.VISIBLE);
            keyBtn.setOnClickListener(v -> {
                if (scene == null) return;
                seek.setProgress(key[0]);
                turnText.setText(turnLabel(key[0]));
                scene.run("psSeekTurn(" + key[0] + ")");
                android.widget.Toast.makeText(this, "Key turn " + key[0] + ": " + (meId.equals(Login.toId(who)) ? "you" : who) + " took a " + key[2] + "–" + key[3] + " lead in Pokémon and never lost it.", android.widget.Toast.LENGTH_LONG).show();
            });
        }
        if (scene == null) { fail("This phone has no WebView to play replays."); return; }
        scene.replay("replay", lines, view);
        scene.run("psSpeed(" + SPEEDS[speed][0] + "," + SPEEDS[speed][1] + ")");
        loadText();
        main.postDelayed(poll, 300);
    }

    /**
     * Replays saved by versions before 0.14.1 are missing the battle's last server message. For a forfeit
     * or timer loss that message is just the |win| line (the forfeit notice came before it, so it's in the
     * file). For a battle won by knockouts it is the whole final turn: its moves, its knockouts and |win|.
     * The winner is still known in most cases (see {@link #winnerByFaints}); the viewer says when the last
     * turn is missing, and says so plainly when the file can't tell who won, rather than guessing.
     */
    private void addMissingWin(String p1, String p2) {
        for (String l : lines) if (l.startsWith("|win|") || l.equals("|tie") || l.startsWith("|tie|")) return;
        String winner = null;
        for (int i = lines.size() - 1; i >= 0 && winner == null; i--) {
            String l = lines.get(i);
            if (!l.startsWith("|-message|")) continue;
            String m = l.substring(10);
            String who = m.endsWith(" forfeited.") ? m.substring(0, m.length() - 11)
                    : m.endsWith(" lost due to inactivity.") ? m.substring(0, m.length() - 24) : null;
            if (who == null) continue;
            if (Login.toId(who).equals(Login.toId(p1))) winner = p2;
            else if (Login.toId(who).equals(Login.toId(p2))) winner = p1;
        }
        boolean lastTurnMissing = false;
        if (winner == null) {
            String[] r = winnerByFaints(p1, p2);
            winner = r[0];
            lastTurnMissing = r[1] != null;
        }
        lines.add("|");
        if (winner == null || winner.isEmpty()) {
            lines.add("|-message|The last turn of this battle wasn't saved (a bug in Showdown Lite before 0.14.1), "
                    + "and both sides were down to their last Pokémon, so this file can't tell who won.");
            return;
        }
        if (lastTurnMissing)
            lines.add("|-message|The last turn of this battle wasn't saved (a bug in Showdown Lite before 0.14.1).");
        lines.add("|win|" + winner);
    }

    /**
     * {winner, "lastTurn" or null}. Counts each side's Pokémon still standing: team size is the last
     * |teamsize| (4 after VGC team preview), else the |poke| count, else 6; each Pokémon faints once (by side
     * and name) and Revival Blessing brings one back.
     * - A side with none left lost (the file is complete up to the result).
     * - Otherwise the final turn is missing. Only Pokémon on the field can faint in one turn, so a side could
     *   only have lost then if it had no more left than it has on the field (2 in doubles). If exactly one
     *   side was that low, it lost; if both were, the file can't say (null).
     */
    /**
     * The turn a battle was decided on: the first turn after which the winner had more Pokémon left than the
     * loser and never gave that lead back. {turn, winner's side (0 or 1), the winner's Pokémon left after
     * that turn, the loser's}, or null when the file names no
     * winner or the winner was never ahead (a forfeit from an even position, a tie).
     */
    static int[] keyTurn(List<String> lines, String p1, String p2) {
        int win = -1, turn = 0;
        int[] down = new int[2], size = new int[2], pokes = new int[2];
        List<int[]> downAt = new ArrayList<>(); // after each turn: each side's knockouts so far
        downAt.add(new int[2]);
        List<Integer> lead = new ArrayList<>(); // after each turn: side 1's knockouts minus side 0's (so > 0 means side 0 is ahead)
        lead.add(0);
        for (String l : lines) {
            String[] a = l.split("\\|", -1);
            if (a.length < 3) continue;
            switch (a[1]) {
                case "turn": turn++; lead.add(lead.get(lead.size() - 1)); downAt.add(down.clone()); break;
                case "teamsize": if (a.length > 3) try { size[a[2].equals("p1") ? 0 : 1] = Integer.parseInt(a[3].trim()); } catch (NumberFormatException ignored) { } break;
                case "poke": pokes[a[2].equals("p1") ? 0 : 1]++; break;
                case "faint":
                    if (a[2].startsWith("p1")) down[0]++; else if (a[2].startsWith("p2")) down[1]++;
                    lead.set(turn, down[1] - down[0]);
                    downAt.set(turn, down.clone());
                    break;
                case "-heal":
                    if (l.contains("Revival Blessing")) {
                        if (a[2].startsWith("p1")) down[0]--; else if (a[2].startsWith("p2")) down[1]--;
                        lead.set(turn, down[1] - down[0]);
                        downAt.set(turn, down.clone());
                    }
                    break;
                case "win": win = Login.toId(a[2]).equals(Login.toId(p1)) ? 0 : Login.toId(a[2]).equals(Login.toId(p2)) ? 1 : -1; break;
                default: break;
            }
        }
        if (win < 0) return null;
        int sign = win == 0 ? 1 : -1, t = lead.size();
        while (t > 0 && lead.get(t - 1) * sign > 0) t--;
        if (t >= lead.size()) return null;
        for (int i = 0; i < 2; i++) if (size[i] <= 0) size[i] = pokes[i] > 0 ? pokes[i] : 6;
        int[] d = downAt.get(t);
        return new int[]{t, win, Math.max(0, size[win] - d[win]), Math.max(0, size[1 - win] - d[1 - win])}; // then: Pokémon left, winner's and loser's
    }

    private String[] winnerByFaints(String p1, String p2) {
        int[] size = {0, 0}, pokes = {0, 0};
        int active = 1;
        java.util.Set<String> out = new java.util.HashSet<>();
        for (String l : lines) {
            String[] a = l.split("\\|", -1);
            if (a.length < 3) continue;
            if (a[1].equals("gametype")) { active = a[2].equals("doubles") ? 2 : a[2].equals("triples") ? 3 : 1; continue; }
            int sd = a[2].startsWith("p1") ? 0 : a[2].startsWith("p2") ? 1 : -1;
            if (sd < 0) continue;
            switch (a[1]) {
                case "teamsize": try { size[sd] = Integer.parseInt(a[3].trim()); } catch (Exception ignored) { } break;
                case "poke": pokes[sd]++; break;
                case "faint": out.add(key(a[2])); break;
                case "-heal":
                    if (l.contains("Revival Blessing")) out.remove(key(a[2]));
                    break;
                default: break;
            }
        }
        int[] left = new int[2];
        for (int sd = 0; sd < 2; sd++) {
            int n = size[sd] > 0 ? size[sd] : pokes[sd] > 0 ? pokes[sd] : 6;
            int k = 0;
            for (String o : out) if (o.startsWith("p" + (sd + 1) + ":")) k++;
            left[sd] = Math.max(0, n - k);
        }
        if (left[0] == 0 && left[1] > 0) return new String[]{p2, null};
        if (left[1] == 0 && left[0] > 0) return new String[]{p1, null};
        boolean low0 = left[0] <= active, low1 = left[1] <= active;
        if (low0 && !low1) return new String[]{p2, "lastTurn"};
        if (low1 && !low0) return new String[]{p1, "lastTurn"};
        return new String[]{null, "lastTurn"};
    }

    /** "p1a: Name" → "p1:Name". */
    private static String key(String ident) {
        int c = ident.indexOf(':');
        return ident.substring(0, 2) + ":" + (c >= 0 ? ident.substring(c + 1).trim() : ident);
    }

    /** Styled log text for every line, from Showdown's parser, seen from the current side. */
    private void loadText() {
        // Run the lines through the app's battle model first: it fills in damage percentages the way
        // battle.js does (saved logs don't carry them), one text line per protocol line.
        Battle b = new Battle("replay");
        b.me = view;
        List<String> text = new ArrayList<>();
        // Line by line, so each turn band can say what was on the field when that turn began.
        String[] bands = new String[lines.size()];
        String[] one = new String[1];
        // The full log's notes (RichLog), worked out as the model reads each line
        RichLog rich = new RichLog();
        rich.all = lines;
        String n1 = "", n2 = "";
        for (String l : lines) {
            if (l.startsWith("|player|p1|") && l.length() > 11) n1 = l.substring(11).split("\\|")[0];
            else if (l.startsWith("|player|p2|") && l.length() > 11) n2 = l.substring(11).split("\\|")[0];
        }
        int[] kt = keyTurn(lines, n1, n2);
        rich.keyTurnNo = kt == null ? 0 : kt[0];
        rich.begin(b);
        b.tap = rich;
        richNotes = rich;
        for (int i = 0; i < lines.size(); i++) {
            one[0] = lines.get(i);
            int before = text.size();
            rich.pos = i;
            b.feed(one, 0, (t, k) -> { }, text);
            if (text.size() == before) text.add(""); // a line the model keeps to itself: still one entry per line
            bands[i] = one[0].startsWith("|turn|") ? b.fieldSummary() : "";
        }
        List<String> forText = text.size() == lines.size() ? text : lines;
        final RichLog.Note[] notes = forText == text ? rich.notes(text.size()) : null;
        PsLog.rich = prefs.getBoolean("richLog", true);
        compactEnds = new int[forText.size()];
        compactText = new CompactLog().all(forText, b, bands, compactEnds);
        final CharSequence[][] add = markLines(forText.size());
        if (add != null) { // the compact log is one text with an end per line: put the marks in and move the ends along
            SpannableStringBuilder res = new SpannableStringBuilder();
            int prev = 0;
            for (int i = 0; i < compactEnds.length; i++) {
                int end = Math.min(compactEnds[i], compactText.length());
                // A line of the compact log is only closed when the next one starts, so what is new here can begin
                // with the end of the line above: a note goes after that, on a line of its own.
                if (end > prev && compactText.charAt(prev) == '\n' && endsLine(res)) prev++; // a note closed it already
                int cut = add[0][i] == null ? prev : CompactLog.lastLine(compactText, prev, end);
                if (cut > prev) res.append(compactText.subSequence(prev, cut));
                if (add[0][i] != null) { if (!endsLine(res)) res.append('\n'); res.append(add[0][i]); }
                if (end > cut) res.append(compactText.subSequence(cut, end));
                if (add[1][i] != null) { if (!endsLine(res)) res.append('\n'); res.append(add[1][i]); }
                prev = Math.max(prev, end);
                compactEnds[i] = res.length();
            }
            compactText = res;
        }
        scene.call("psTextEach(" + new JSONArray(forText) + "," + JSONObject.quote(view) + ")", json -> {
            if (json == null) return;
            List<CharSequence> out = new ArrayList<>();
            try {
                JSONArray a = new JSONArray(json);
                for (int i = 0; i < a.length(); i++) {
                    PsLog.band = i < bands.length ? bands[i] : "";
                    RichLog.Note[] one1 = notes != null && i < notes.length ? new RichLog.Note[]{notes[i]} : null;
                    SpannableStringBuilder sb = PsLog.render(a.getJSONArray(i).toString(), b, one1); // coloured, like the battle's log
                    if (add != null && i < add[0].length && (add[0][i] != null || add[1][i] != null)) {
                        SpannableStringBuilder with = new SpannableStringBuilder();
                        if (add[0][i] != null) with.append(add[0][i]);
                        if (sb != null) with.append(sb);
                        if (add[1][i] != null) with.append(add[1][i]);
                        sb = with;
                    }
                    out.add(sb == null ? "" : sb);
                }
            } catch (Exception ignored) { }
            PsLog.band = null;
            chunks.clear();
            chunks.addAll(out);
            shown = -1; // redraw from scratch
        });
    }

    private void switchSides() {
        if (scene == null) return;
        scene.run("psSwitch()");
        view = view.equals("p1") ? "p2" : "p1";
        loadText();
    }

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (destroyed || scene == null) return;
            scene.call("psState()", json -> {
                if (json != null) apply(json);
                if (!destroyed) main.postDelayed(poll, 250);
            });
        }
    };

    private String turnLabel(int t) {
        return (t <= 0 ? "Start" : "Turn " + t) + " / " + totalTurns;
    }

    private void apply(String json) {
        try {
            JSONObject o = new JSONObject(json);
            step = Math.min(o.optInt("step"), lines.size());
            int turn = Math.max(0, o.optInt("turn"));
            if (turn != curTurn) { curTurn = turn; renderStars(); }
            paused = o.optBoolean("paused");
            boolean done = o.optBoolean("done");
            if (!dragging) {
                seek.setProgress(turn);
                turnText.setText(turnLabel(turn));
            }
            playBtn.setText(done ? "↺  Replay" : paused ? "▶  Play" : "❚❚  Pause");
            if (trainOn && !o.optBoolean("seeking") && !dragging) trainTick(turn, done);
            if (!o.optBoolean("seeking")) showLog(step);
        } catch (Exception ignored) { }
    }

    /** Show the log for lines before the scene's current step (append, or rebuild after a seek back). */
    private void showLog(int step) {
        if (chunks.isEmpty() || step == shown) return;
        if (fullLog) { // the whole battle: written once, and never scrolled by the replay playing on
            if (shown < 0) writeFullLog();
            shown = step;
            return;
        }
        if (compact && compactText != null && compactEnds != null) {
            int end = step <= 0 ? 0 : compactEnds[Math.min(step, compactEnds.length) - 1];
            CharSequence part = compactText.subSequence(0, Math.min(end, compactText.length()));
            PsLog.unfoldAll(part);
            logView.setText(part, TextView.BufferType.EDITABLE);
        } else if (shown >= 0 && step > shown) {
            android.text.Editable ed = (android.text.Editable) logView.getText();
            for (int i = shown; i < step && i < chunks.size(); i++) ed.append(chunks.get(i));
        } else {
            SpannableStringBuilder sb = new SpannableStringBuilder();
            for (int i = 0; i < step && i < chunks.size(); i++) sb.append(chunks.get(i));
            PsLog.unfoldAll(sb); // written out again: nothing is folded
            logView.setText(sb, TextView.BufferType.EDITABLE);
        }
        shown = step;
        logView.requestLayout();
        logScroll.post(() -> logScroll.scrollTo(0, Math.max(0, logView.getHeight() - logScroll.getHeight())));
    }

    /** The log in another style, or whole: written again at once. */
    private void redrawLog() {
        shown = -1;
        showLog(step);
    }

    /** Every line of the battle, each turn with a Watch of its own. Opens at the turn on screen; written again, at the turn being read. */
    private void writeFullLog() {
        android.text.Layout was = logView.getLayout();
        boolean reading = PsLog.turnAt(logView.getText(), totalTurns) >= 0 && was != null;
        int turn = reading ? PsLog.turnOf(logView.getText(), was.getLineEnd(was.getLineForVertical(logScroll.getScrollY()))) : curTurn;
        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (compact && compactText != null) sb.append(compactText);
        else for (CharSequence c : chunks) sb.append(c);
        PsLog.unfoldAll(sb);
        PsLog.addWatch(sb);
        logView.setText(sb, TextView.BufferType.EDITABLE);
        logView.requestLayout();
        scrollToTurn(turn);
    }

    private void scrollToTurn(int turn) {
        logScroll.post(() -> {
            int at = PsLog.turnAt(logView.getText(), turn);
            android.text.Layout lay = logView.getLayout();
            logScroll.scrollTo(0, at < 0 || lay == null ? 0 : lay.getLineTop(lay.getLineForOffset(at)) + logView.getPaddingTop());
        });
    }

    /** A double tap on the log gives it the whole screen; another, or Back, returns to the replay, which waits meanwhile. */
    private void setBigLog(boolean on) {
        if (on == bigLog) return;
        bigLog = on;
        for (android.view.View v : aboveLog) v.setVisibility(on ? android.view.View.GONE : android.view.View.VISIBLE);
        if (on) { pausedForLog = !paused; if (pausedForLog && scene != null) scene.run("if(B)B.pause()"); }
        else if (pausedForLog && scene != null) { pausedForLog = false; scene.run("if(B&&B.paused)B.play()"); }
        if (!fullLog) logScroll.post(() -> logScroll.scrollTo(0, Math.max(0, logView.getHeight() - logScroll.getHeight())));
        if (Build.VERSION.SDK_INT >= 33) {
            if (backCall == null) backCall = (android.window.OnBackInvokedCallback) () -> setBigLog(false);
            if (on) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, (android.window.OnBackInvokedCallback) backCall);
            else getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((android.window.OnBackInvokedCallback) backCall);
        }
    }

    //noinspection GestureBackNavigation -- Android 13+ gets back through the callback setBigLog registers; this is for older ones
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (bigLog) setBigLog(false); else super.onBackPressed();
    }

    // ---------------------------------------------------------------- stars, notes and the training notes

    private void renderLogToggles() {
        renderToggle(notesToggle, notesOn, notesOn ? "Notes are on: your calls and what the app learned are in the log" : "Notes are off");
        renderToggle(logToggle, compact, compact ? "Compact is on: one line per action" : "Compact is off: the log has Showdown's wording");
        renderToggle(fullToggle, fullLog, fullLog ? "Full log is on: the whole battle is in the log" : "Full log is off: the log follows the replay");
    }

    /** The turns the star button steps through: starred or noted ones, and the turn you said decided the battle. */
    private java.util.TreeSet<Integer> stops() {
        java.util.TreeSet<Integer> st = Marks.starTurns(marks);
        if (userKey > 0) st.add(userKey);
        return st;
    }

    private void renderStars() {
        if (starBtn == null) return;
        boolean on = Marks.starred(marks, curTurn);
        starBtn.setText(on ? "★" : "☆");
        starBtn.setTextColor(on ? 0xFFFFD34D : C_TEXT);
        starBtn.setContentDescription(on ? "Turn " + curTurn + " is starred. Tap to take the star off." : "Star turn " + curTurn);
        java.util.TreeSet<Integer> st = stops();
        nextStarBtn.setVisibility(st.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
        nextStarBtn.setText("★ " + st.size() + " ▶");
    }

    private CharSequence markText(String line, int head) {
        SpannableStringBuilder sb = new SpannableStringBuilder("  " + line + "\n");
        final int E = android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
        sb.setSpan(new android.text.style.ForegroundColorSpan(0xFF9AA3AE), 0, sb.length(), E);
        int sp = line.indexOf(' ');
        if (sp > 0) {
            sb.setSpan(new android.text.style.ForegroundColorSpan(head), 2, 2 + sp, E);
            sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 2, 2 + sp, E);
        }
        PsLog.noteMove(sb, 2, line, champs);
        PsLog.arrows(sb, 0); // a call's "Iron Head → Oranguru": drawn, like the log's own arrows
        return sb;
    }

    /**
     * What goes into the log, per protocol line: [0] before the line's own text, [1] after it. Stars, notes and
     * your deciding turn sit under their turn's heading, always. Calls and "Learned" lines close the turn they
     * belong to (so a turn is over before they show), and only with Training notes on. Null when there's nothing.
     */
    private CharSequence[][] markLines(int n) {
        if (marks.isEmpty() && userKey <= 0) return null;
        CharSequence[][] out = new CharSequence[2][n];
        java.util.Map<Integer, Integer> start = new java.util.HashMap<>();
        int endLine = Math.max(0, Math.min(n, lines.size()) - 1);
        for (int i = 0; i < lines.size() && i < n; i++) {
            String l = lines.get(i);
            if (l.startsWith("|turn|")) try { start.put(Integer.parseInt(l.substring(6).trim()), i); } catch (NumberFormatException ignored) { }
            else if (l.startsWith("|win|") || l.startsWith("|tie")) endLine = i;
        }
        boolean any = false;
        if (userKey > 0 && start.containsKey(userKey)) { put(out[1], start.get(userKey), markText("★ The turn you said decided it", 0xFFFFD34D)); any = true; }
        for (String[] m : marks) {
            int t = Marks.turn(m);
            boolean mine = m[1].equals(Marks.STAR) || m[1].equals(Marks.NOTE);
            if (mine) {
                Integer at = start.get(t);
                if (at == null) continue;
                put(out[1], at, markText(m[1].equals(Marks.STAR) ? "★ Starred" : "★ Note: " + m[2], 0xFFFFD34D));
                any = true;
            } else if (notesOn) {
                Integer next = start.get(t + 1);
                int at = next != null ? next : endLine;
                String line = m[1].equals(Marks.LEARN) ? "Learned: " + m[2] : m[2];
                int col = line.startsWith("✓") ? 0xFF3FCF7A : line.startsWith("✗") ? 0xFFF0655C : 0xFFFFD34D;
                put(out[0], at, markText(line, col));
                any = true;
            }
        }
        return any ? out : null;
    }

    private static boolean endsLine(CharSequence t) { return t.length() == 0 || t.charAt(t.length() - 1) == '\n'; }

    private static void put(CharSequence[] arr, int i, CharSequence t) {
        if (i < 0 || i >= arr.length) return;
        if (arr[i] == null) arr[i] = t; else arr[i] = new SpannableStringBuilder(arr[i]).append(t);
    }

    // ---------------------------------------------------------------- Train on a replay

    private void renderTrainBtn() {
        renderToggle(trainBtn, trainOn, trainOn ? "Train is on: the replay stops each turn for your call" : "Train: call each turn before it plays");
    }

    private void setTrain(boolean on) {
        trainOn = on;
        askedTurn = -1;
        rcalls = new ArrayList<>();
        rlast = new ArrayList<>();
        rlocked = false;
        trainRight = trainCounted = 0;
        renderTrainBtn();
        trainBox.setVisibility(on ? android.view.View.VISIBLE : android.view.View.GONE);
        if (on) { trainBox.removeAllViews(); trainBox.addView(Views.text(this, "Train: the replay stops at each turn. Call what the other side does, then it plays and your call is graded. Switch sides to call for the other player.", 12.5f, 0xFF9AA3AE, false)); }
    }

    /** The line index of "|turn|t" (or -1). */
    private int turnLine(int t) {
        String want = "|turn|" + t;
        for (int i = 0; i < lines.size(); i++) if (lines.get(i).equals(want)) return i;
        return -1;
    }

    /** Called with the scene's state: a new turn stops the replay and asks; a finished one shows how the calls went. */
    private void trainTick(int turn, boolean done) {
        if (done) {
            if (rlocked && !rcalls.isEmpty()) { rlocked = false; rlast = rcalls; rcalls = new ArrayList<>(); count(rlast); renderTrain(-1); }
            return;
        }
        if (turn < 1 || turn == askedTurn) return;
        int at = turnLine(turn);
        if (at < 0) return;
        if (rlocked && !rcalls.isEmpty()) { rlast = rcalls; count(rlast); } else if (turn != askedTurn + 1) rlast = new ArrayList<>();
        rlocked = false;
        askedTurn = turn;
        // who is on the field as the turn starts
        String them = view.equals("p1") ? "p2" : "p1";
        java.util.TreeMap<String, String[]> on = new java.util.TreeMap<>(); // slot → {name, species}
        for (int i = 0; i <= at; i++) {
            String l = lines.get(i);
            if (l.startsWith("|switch|") || l.startsWith("|drag|") || l.startsWith("|replace|")) {
                String[] a = l.substring(1).split("\\|", -1);
                if (a.length < 3) continue;
                int c = a[1].indexOf(':');
                on.put(Train.slotOf(a[1]), new String[]{c > 0 ? a[1].substring(c + 1).trim() : a[1], a[2].split(",")[0]});
            } else if (l.startsWith("|faint|")) on.remove(Train.slotOf(l.substring(7)));
        }
        rcalls = new ArrayList<>();
        for (java.util.Map.Entry<String, String[]> en : on.entrySet()) {
            if (!en.getKey().startsWith(them)) continue;
            Train.Call c = new Train.Call();
            c.kind = Train.K_PLAY;
            c.slot = en.getKey();
            c.label = en.getValue()[1];
            c.subject = en.getValue()[1];
            rcalls.add(c);
        }
        if (rcalls.isEmpty()) { renderTrain(turn); return; }
        // Stop at the very start of the turn: the state is only read a few times a second, so the turn's
        // first move may already be on screen. Going to the turn again puts it back before anything happened.
        if (scene != null) scene.run("if(B){B.pause();B.seekTurn(" + turn + ");}");
        if (!fullLog) shown = -1;
        renderTrain(turn);
    }

    private void count(List<Train.Call> done) {
        for (Train.Call c : done) if (c.counts()) { trainCounted++; if (c.grade.equals("right")) trainRight++; }
        Train.save(this, "replay", done);
    }

    /** Every call for the turn is in: grade them against the turn as it was played, and let it play. */
    private void lockTrain(int turn) {
        Train g = new Train();
        int at = turnLine(turn);
        for (int i = 0; i <= at; i++) g.line(lines.get(i));
        g.pending.addAll(rcalls);
        boolean graded = false;
        for (int i = at + 1; i < lines.size() && !graded; i++) graded = g.line(lines.get(i));
        if (!graded) for (Train.Call c : rcalls) if (c.grade.isEmpty()) c.grade = "void";
        rlocked = true;
        renderTrain(turn);
        if (scene != null) scene.run("if(B&&B.paused)B.play()");
    }

    private void renderTrain(int turn) {
        trainBox.removeAllViews();
        final int E = android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
        if (!rlast.isEmpty()) {
            SpannableStringBuilder sb = new SpannableStringBuilder();
            for (Train.Call c : rlast) {
                if (sb.length() > 0) sb.append("    ");
                int st = sb.length();
                String mk = Train.mark(c.grade);
                sb.append(mk);
                sb.setSpan(new android.text.style.ForegroundColorSpan(c.grade.equals("right") ? 0xFF3FCF7A : c.grade.equals("wrong") ? 0xFFF0655C : 0xFF9AA3AE), st, sb.length(), E);
                sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), st, sb.length(), E);
                sb.append(' ').append(c.label).append(": ").append(c.grade.equals("void") ? "did not act" : c.actual);
                if (c.grade.equals("wrong")) sb.append(" (you said ").append(c.call).append(")");
            }
            TextView t = Views.text(this, "", 12.5f, C_TEXT, false);
            t.setText(sb);
            trainBox.addView(t);
        }
        if (trainCounted > 0) trainBox.addView(Views.text(this, "This replay: " + trainRight + " of " + trainCounted + " right", 12, 0xFF9AA3AE, false), Views.full(-1, rlast.isEmpty() ? 0 : 3));
        if (turn < 0) return;
        if (rlocked) { trainBox.addView(Views.text(this, "Playing turn " + turn + "…", 12.5f, 0xFF9AA3AE, false), Views.full(-1, 6)); return; }
        if (rcalls.isEmpty()) return;
        trainBox.addView(Views.text(this, "Turn " + turn + ": what will they do?", 12.5f, 0xFF9AA3AE, false), Views.full(-1, trainBox.getChildCount() > 0 ? 8 : 0));
        for (Train.Call c : rcalls) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView lt = Views.text(this, c.label, 13, PsLog.FOE, true);
            lt.setSingleLine();
            lt.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(lt, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            for (String an : new String[]{"Move", "Protect", "Switch"}) {
                TextView chip = Views.text(this, an, 13, C_TEXT, true);
                chip.setGravity(Gravity.CENTER);
                chip.setBackground(Views.ripple(an.equals(c.call) ? C_ACCENT : C_BTN, Views.R_SMALL));
                chip.setOnClickListener(v -> {
                    c.call = an;
                    for (Train.Call o : rcalls) if (o.call.isEmpty()) { renderTrain(turn); return; }
                    lockTrain(turn);
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(70), dp(34));
                lp.leftMargin = dp(6);
                row.addView(chip, lp);
            }
            trainBox.addView(row, Views.full(34, 6));
        }
    }

    private void fail(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        logView.setText(msg);
    }

    @Override protected void onPause() {
        super.onPause();
        if (scene != null) scene.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (scene != null) scene.onResume();
    }

    @Override protected void onDestroy() {
        destroyed = true;
        main.removeCallbacksAndMessages(null);
        if (scene != null) scene.destroy();
        super.onDestroy();
    }
}
