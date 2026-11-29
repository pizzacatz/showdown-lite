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
    private static final String[] SPEED_NAMES = {"Slow", "Normal", "Fast", "Hyper"};
    private static final int[][] SPEEDS = {{500, 1000}, {300, 700}, {50, 300}, {40, 1}};

    private final Handler main = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private Scene scene;
    private TextView titleView, turnText, playBtn, logView;
    private ScrollView logScroll;
    private SeekBar seek;
    private LinearLayout speedRow;
    private boolean dragging, destroyed;
    private final List<String> lines = new ArrayList<>();
    private final List<CharSequence> chunks = new ArrayList<>(); // styled log text per protocol line
    private int shown = -1, totalTurns, speed = 1;
    private String view = "p1";

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Views.density = getResources().getDisplayMetrics().density;
        prefs = getSharedPreferences("sd", MODE_PRIVATE);
        speed = Math.max(0, Math.min(SPEEDS.length - 1, prefs.getInt("replaySpeed", 1)));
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
        top.setPadding(dp(14), 0, dp(6), 0);
        top.setBackgroundColor(C_PANEL);
        titleView = Views.text(this, "Replay", 14, C_TEXT, true);
        titleView.setSingleLine();
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(titleView, Views.weight(1));
        TextView close = Views.text(this, "Close", 14, Color.WHITE, true);
        close.setGravity(Gravity.CENTER);
        close.setPadding(dp(14), 0, dp(14), 0);
        close.setBackground(Views.ripple(C_BTN, 8));
        close.setOnClickListener(v -> finish());
        top.addView(close, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32)));
        root.addView(top, Views.full(44, 0));

        // the animated scene
        try {
            scene = new Scene(this, () -> main.post(() -> fail("Showdown's battle engine didn't load. It needs internet the first time.")));
            root.addView(scene, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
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
        r1.addView(turnText, new LinearLayout.LayoutParams(dp(104), LinearLayout.LayoutParams.WRAP_CONTENT));
        seek = new SeekBar(this);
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

        speedRow = new LinearLayout(this);
        controls.addView(speedRow, Views.full(40, 6));
        renderSpeeds();
        root.addView(controls, Views.full(-1, 0));

        // the log, styled like Showdown's
        logScroll = new ScrollView(this);
        logScroll.setBackgroundColor(PsLog.BG);
        logScroll.setFillViewport(true);
        logView = Views.text(this, "Loading…", 13.5f, PsLog.TEXT, false);
        logView.setPadding(dp(12), dp(8), dp(12), dp(8));
        logView.setLineSpacing(dp(2), 1f);
        logScroll.addView(logView);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0);
        lp.weight = 1;
        root.addView(logScroll, lp);
        setContentView(root);
    }

    private void renderSpeeds() {
        speedRow.removeAllViews();
        for (int i = 0; i < SPEED_NAMES.length; i++) {
            int idx = i;
            TextView c = Views.button(this, SPEED_NAMES[i], i == speed ? C_ACCENT : C_BTN, v -> setSpeed(idx));
            c.setTextSize(13);
            c.setMinHeight(dp(40));
            c.setPadding(dp(4), 0, dp(4), 0);
            LinearLayout.LayoutParams p = Views.weight(1);
            if (i > 0) p.leftMargin = dp(4);
            speedRow.addView(c, p);
        }
        TextView sw = Views.button(this, "Switch sides", C_BTN, v -> switchSides());
        sw.setTextSize(13);
        sw.setMinHeight(dp(40));
        sw.setPadding(dp(4), 0, dp(4), 0);
        LinearLayout.LayoutParams p = Views.weight(1.6f);
        p.leftMargin = dp(8);
        speedRow.addView(sw, p);
    }

    private void setSpeed(int i) {
        speed = i;
        prefs.edit().putInt("replaySpeed", i).apply();
        if (scene != null) scene.run("psSpeed(" + SPEEDS[i][0] + "," + SPEEDS[i][1] + ")");
        renderSpeeds();
    }

    private String me() {
        String m = getIntent().getStringExtra("me");
        return m == null ? "" : m;
    }

    private void sendOpts() {
        try {
            JSONObject o = new JSONObject();
            o.put("music", prefs.getInt("musicVol", 0));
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
            else if (l.startsWith("|player|p1|")) p1 = l.substring(11).split("\\|")[0];
            else if (l.startsWith("|player|p2|")) p2 = l.substring(11).split("\\|")[0];
        }
        String meId = Login.toId(me());
        if (!meId.isEmpty() && meId.equals(Login.toId(p2))) view = "p2"; // your side at the bottom
        titleView.setText((tier.isEmpty() ? "" : tier.replaceFirst("^\\[Gen 9\\] ", "") + " · ") + p1 + " vs " + p2);
        seek.setMax(Math.max(1, totalTurns));
        if (scene == null) { fail("This phone has no WebView to play replays."); return; }
        scene.replay("replay", lines, view);
        scene.run("psSpeed(" + SPEEDS[speed][0] + "," + SPEEDS[speed][1] + ")");
        loadText();
        main.postDelayed(poll, 300);
    }

    /** Styled log text for every line, from Showdown's parser, seen from the current side. */
    private void loadText() {
        // Run the lines through the app's battle model first: it fills in damage percentages the way
        // battle.js does (saved logs don't carry them), one text line per protocol line.
        Battle b = new Battle("replay");
        b.me = view;
        List<String> text = new ArrayList<>();
        b.feed(lines.toArray(new String[0]), 0, (t, k) -> { }, text);
        List<String> forText = text.size() == lines.size() ? text : lines;
        scene.call("psTextEach(" + new JSONArray(forText) + "," + JSONObject.quote(view) + ")", json -> {
            if (json == null) return;
            List<CharSequence> out = new ArrayList<>();
            try {
                JSONArray a = new JSONArray(json);
                for (int i = 0; i < a.length(); i++) {
                    SpannableStringBuilder sb = PsLog.render(a.getJSONArray(i).toString());
                    out.add(sb == null ? "" : sb);
                }
            } catch (Exception ignored) { }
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
            int step = Math.min(o.optInt("step"), lines.size());
            int turn = Math.max(0, o.optInt("turn"));
            boolean paused = o.optBoolean("paused"), done = o.optBoolean("done");
            if (!dragging) {
                seek.setProgress(turn);
                turnText.setText(turnLabel(turn));
            }
            playBtn.setText(done ? "↺  Replay" : paused ? "▶  Play" : "❚❚  Pause");
            if (!o.optBoolean("seeking")) showLog(step);
        } catch (Exception ignored) { }
    }

    /** Show the log for lines before the scene's current step (append, or rebuild after a seek back). */
    private void showLog(int step) {
        if (chunks.isEmpty() || step == shown) return;
        if (shown >= 0 && step > shown) {
            android.text.Editable ed = (android.text.Editable) logView.getText();
            for (int i = shown; i < step && i < chunks.size(); i++) ed.append(chunks.get(i));
        } else {
            SpannableStringBuilder sb = new SpannableStringBuilder();
            for (int i = 0; i < step && i < chunks.size(); i++) sb.append(chunks.get(i));
            logView.setText(sb, TextView.BufferType.EDITABLE);
        }
        shown = step;
        logView.requestLayout();
        logScroll.post(() -> logScroll.scrollTo(0, Math.max(0, logView.getHeight() - logScroll.getHeight())));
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
