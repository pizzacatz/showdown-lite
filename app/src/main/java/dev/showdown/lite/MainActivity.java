package dev.showdown.lite;

import static dev.showdown.lite.Views.dp;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedDispatcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

public final class MainActivity extends Activity implements WebSocket.Listener {
    private static final String DEFAULT_SERVER = "wss://sim3.psim.us/showdown/websocket";
    private static final int C_BG = 0xFF0F1115, C_PANEL = 0xFF161A21, C_ACCENT = 0xFF3D7BF0, C_TEXT = 0xFFE6E9EE,
            C_DIM = 0xFF9AA3AE, C_RED = 0xFFD9443F, C_BTN = 0xFF262C36, C_GREEN = 0xFF2E9E5B;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService sendQ = Executors.newSingleThreadExecutor();
    private final ExecutorService loginQ = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;

    private WebSocket ws;
    private boolean connected, named, searching, destroyed;
    private String challstr, username = "", pendingSearch;
    private int reconnectDelay = 1000;
    private Battle battle;
    private String lastFormat = "";
    private JSONObject challengesFrom;

    // per-request choice state (one pick per active slot)
    private int pickRqid = Integer.MIN_VALUE;
    private final ArrayList<String> picks = new ArrayList<>();
    private final ArrayList<Integer> previewOrder = new ArrayList<>();
    private int targetMove = -1; // move index waiting for a target, or -1
    private boolean showSwitch, gimmick;

    // overlays
    private static final int OV_NONE = 0, OV_FORMATS = 1, OV_TEAM = 2;
    private int overlay = OV_NONE;
    private String teamFormat; // format whose team is being edited
    private boolean doublesOnly = true;

    // views
    private LinearLayout root, home, loginBox, accountRow, formatsBox, battleView, controls, chatRow;
    private LinearLayout singleField, doubleField, previewField, previewGrid, overlayBox, overlayList, fieldBox;
    private Scene scene; // Showdown's animated battle scene (null until warmed / if disabled)
    private final List<String> battleRaw = new ArrayList<>(); // current battle's protocol, for replaying into the scene
    private ScrollView overlayScroll;
    private TextView status, topBtn, loginInfo, accountText, fieldInfo, overlayTitle;
    private EditText nameIn, passIn, chatIn, overlaySearch, teamIn;
    private Views.MonCard oppCard, myCard;
    private ImageView oppSprite, mySprite;
    private final Views.MonCard[][] dCards = new Views.MonCard[2][2]; // [0]=foe [1]=mine
    private final ImageView[][] dSprites = new ImageView[2][2];
    private ScrollView logScroll;
    private TextView logView;
    private boolean logStick = true, logTouching, resumed;
    private final java.util.Set<String> timerRooms = new java.util.HashSet<>();
    private int lastNotifiedRqid = -1;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        connect(); // network first: the socket handshake overlaps with UI construction
        Views.density = getResources().getDisplayMetrics().density;
        Sprites.init(this);
        Formats.ensure(prefs);
        buildUi();
        setContentView(root);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemBars();
        Dex.loadAsync(this, () -> main.post(this::refresh));
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::onBack);
        }
        refresh();
        Looper.myQueue().addIdleHandler(() -> { main.postDelayed(this::warmScene, 250); return false; });
    }

    private boolean animOn() { return prefs.getBoolean("anim", true); }
    private boolean opt(String key, boolean def) { return prefs.getBoolean(key, def); }

    private void sendSceneOpts() {
        if (scene == null) return;
        try {
            JSONObject o = new JSONObject();
            o.put("fast", opt("fastAnim", false));
            o.put("music", prefs.getInt("musicVol", 0));
            o.put("se", prefs.getInt("seVol", 0));
            o.put("ignoreNicks", opt("ignoreNicks", false));
            o.put("ignoreOpp", opt("ignoreOpp", false));
            o.put("ignoreSpects", opt("ignoreSpects", false));
            o.put("hideChat", opt("hideChat", false));
            o.put("streaming", opt("streaming", false));
            o.put("me", username);
            scene.opts(o);
        } catch (Exception ignored) { }
    }

    /** STREAMING mode: your name never shows on screen. */
    private String shownName(String name) {
        return opt("streaming", false) && name != null && !name.isEmpty() && Login.toId(name).equals(Login.toId(username)) ? "Trainer" : name;
    }

    /** Create the WebView scene after first paint so it never delays startup. */
    private void warmScene() {
        // The page also hosts Showdown's battle text parser, so it is created even with animations off.
        if (destroyed || scene != null) return;
        try {
            scene = new Scene(this, () -> main.post(() -> { if (scene != null) scene.setVisibility(View.GONE); refresh(); }));
        } catch (Throwable t) { scene = null; return; } // no WebView provider on this device
        // Park it visible at 1px in the root while it loads: a WebView that loads while GONE never paints.
        scene.parked = true;
        root.addView(scene, new LinearLayout.LayoutParams(1, 1));
        scene.warm();
        sendSceneOpts();
        if (battle != null) { replayScene(); refresh(); }
    }

    /** Rebuild the scene from the whole battle so far; jumps straight to the current turn if it's under way. */
    private void replayScene() {
        if (scene == null || battle == null || !animOn()) return;
        scene.start(battle.room);
        scene.view(battle.me);
        String[] all = battleRaw.toArray(new String[0]);
        scene.feed(battle.room, all, 0, battle.me);
        for (String l : all) if (l.startsWith("|turn|")) { scene.catchUp(); break; }
    }

    private boolean sceneLive() { return scene != null && !scene.failed() && animOn() && battle != null && scene.isFor(battle.room); }

    @Override public void onBackPressed() { onBack(); }

    private void onBack() {
        if (overlay != OV_NONE) { closeOverlay(); return; }
        moveTaskToBack(true); // keep the socket alive
    }

    /** Full screen: no status bar or navigation bar (a swipe from an edge shows them briefly). */
    @SuppressWarnings("deprecation")
    private void hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            android.view.WindowInsetsController c = getWindow().getInsetsController();
            if (c == null) return;
            c.hide(WindowInsets.Type.systemBars());
            c.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    @Override protected void onPause() {
        super.onPause();
        resumed = false;
        if (scene != null) scene.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        Notify.clear(this);
        hideSystemBars();
        if (scene != null) { scene.onResume(); scene.catchUp(); }
        if (ws == null || ws.isClosed()) main.post(this::reconnectIfNeeded);
    }

    @Override protected void onDestroy() {
        destroyed = true;
        if (scene != null) scene.destroy();
        if (ws != null) ws.close();
        sendQ.shutdown();
        loginQ.shutdown();
        super.onDestroy();
    }

    // ================= networking =================
    private void connect() {
        if (prefs == null) prefs = getSharedPreferences("sd", MODE_PRIVATE);
        ws = new WebSocket(prefs.getString("server", DEFAULT_SERVER), this);
        ws.connect();
    }

    private void reconnectIfNeeded() {
        if (destroyed || (ws != null && !ws.isClosed())) return;
        addLog("Reconnecting…", Battle.K_MINOR);
        connect();
    }

    @Override public void onOpen() { main.post(() -> { connected = true; reconnectDelay = 1000; refreshStatus(); }); }

    @Override public void onMessage(String text) { main.post(() -> handleMessage(text)); }

    @Override public void onClose(String reason) {
        main.post(() -> {
            if (destroyed) return;
            connected = false;
            challstr = null;
            named = false;
            searching = false;
            addLog("Disconnected: " + reason, Battle.K_ERR);
            refresh();
            main.postDelayed(this::reconnectIfNeeded, reconnectDelay);
            reconnectDelay = Math.min(reconnectDelay * 2, 15000);
        });
    }

    private void send(String msg) {
        WebSocket w = ws;
        sendQ.execute(() -> {
            try { w.send(msg); } catch (IOException e) { main.post(() -> addLog("Not connected.", Battle.K_ERR)); }
        });
    }

    private void handleMessage(String data) {
        String[] lines = data.split("\n");
        int start = 0;
        String room = "";
        if (lines.length > 0 && lines[0].startsWith(">")) { room = lines[0].substring(1).trim(); start = 1; }
        if (room.startsWith("battle-")) { onBattleMessage(room, lines, start); return; }
        for (int i = start; i < lines.length; i++) onGlobal(lines[i]);
    }

    private void onGlobal(String line) {
        if (line.startsWith("|challstr|")) {
            challstr = line.substring(10);
            autoLogin();
        } else if (line.startsWith("|formats|")) {
            prefs.edit().putString("formatsRaw", line).apply();
            Formats.parse(line);
            refresh();
        } else if (line.startsWith("|updateuser|")) {
            String[] a = line.substring(12).split("\\|");
            username = stripRank(a[0]);
            named = a.length > 1 && a[1].equals("1");
            sendSceneOpts();
            if (named && !opt("allowBots", true)) send("|/noreply /blockbots");
            if (named && pendingSearch != null) { String f = pendingSearch; pendingSearch = null; search(f); }
            refresh();
        } else if (line.startsWith("|updatesearch|")) {
            try {
                JSONObject o = new JSONObject(line.substring(14));
                JSONArray s = o.optJSONArray("searching");
                searching = s != null && s.length() > 0;
                JSONObject games = o.optJSONObject("games");
                if (games != null) for (Iterator<String> it = games.keys(); it.hasNext(); ) {
                    String room = it.next();
                    if (battle == null || battle.ended) send("|/join " + room);
                }
            } catch (Exception ignored) { }
            refresh();
        } else if (line.startsWith("|updatechallenges|")) {
            try { challengesFrom = new JSONObject(line.substring(18)).optJSONObject("challengesFrom"); } catch (Exception ignored) { }
            refresh();
        } else if (line.startsWith("|popup|")) {
            String msg = Battle.stripHtml(line.substring(7).replace("||", "\n"));
            addLog(msg, Battle.K_ERR);
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        } else if (line.startsWith("|nametaken|")) {
            String[] a = line.substring(11).split("\\|", 2);
            String msg = a.length > 1 ? a[1] : "Name unavailable";
            loginInfo.setText(msg);
            addLog(msg, Battle.K_ERR);
            pendingSearch = null;
        } else if (line.startsWith("|pm|")) {
            String[] a = line.substring(4).split("\\|", 3);
            if (a.length == 3) onPm(stripRank(a[0]), stripRank(a[1]), a[2]);
        } else if (line.startsWith("|raw|") || line.startsWith("|html|")) {
            addLog(Battle.stripHtml(line.substring(line.indexOf('|', 1) + 1)), Battle.K_MINOR);
        } else if (line.startsWith("|error|")) {
            addLog(line.substring(7), Battle.K_ERR);
        }
    }

    /** Showdown prefixes user names with a one-char rank (' ' for regular users). */
    static String stripRank(String s) {
        if (!s.isEmpty() && " +%@*&~#^!☆★‽".indexOf(s.charAt(0)) >= 0) s = s.substring(1);
        return s.trim();
    }

    private void onPm(String from, String to, String msg) {
        if (msg.startsWith("/error ")) {
            addLog(msg.substring(7), Battle.K_ERR);
            toast(msg.substring(7));
        } else if (msg.startsWith("/challenge")) {
            if (Login.toId(from).equals(Login.toId(username))) return; // our own outgoing challenge
            String fmt = msg.substring(10).trim().split("\\|")[0];
            try {
                if (challengesFrom == null) challengesFrom = new JSONObject();
                if (fmt.isEmpty()) challengesFrom.remove(from); else challengesFrom.put(from, fmt);
            } catch (Exception ignored) { }
            refresh();
        } else if (msg.startsWith("/raw ") || msg.startsWith("/html ") || msg.startsWith("/text ")) {
            addLog(Battle.stripHtml(msg.substring(msg.indexOf(' ') + 1)), Battle.K_MINOR);
        } else if (!msg.startsWith("/")) {
            addLog("[PM] " + from + " → " + to + ": " + msg, Battle.K_CHAT);
        }
    }

    private void onBattleMessage(String room, String[] lines, int start) {
        boolean init = false;
        for (int i = start; i < lines.length && i < start + 3; i++) if (lines[i].startsWith("|init|")) init = true;
        if (battle == null || !battle.room.equals(room)) {
            if (battle != null && !battle.ended && !init) return; // one battle at a time
            if (!init && battle != null) return;
            battle = new Battle(room);
            battle.myName = username;
            battleRaw.clear();
            if (scene == null) warmScene();
            if (scene != null) scene.textReset();
            pickRqid = Integer.MIN_VALUE;
            clearLog();
            if (overlay != OV_NONE) closeOverlay();
        }
        if (lines.length > start && lines[start].startsWith("|deinit")) {
            battle = null;
            if (scene != null) scene.stop();
            refresh();
            return;
        }
        final SpannableStringBuilder chunk = new SpannableStringBuilder();
        final List<String> text = new ArrayList<>();
        boolean wasEnded = battle.ended, hadRequest = battle.request != null;
        int prevRqid = battle.rqid;
        battle.feed(lines, start, (t, k) -> styleLine(chunk, t, k), text);
        afterBattleUpdate(wasEnded, hadRequest, prevRqid);
        for (int i = start; i < lines.length; i++) battleRaw.add(lines[i]);
        if (scene != null && animOn()) {
            if (!scene.isFor(room)) replayScene(); // new battle, or the scene came up mid-battle
            else {
                scene.view(battle.me);
                scene.feed(room, lines, start, battle.me);
            }
        }
        if (scene != null && !scene.failed() && !text.isEmpty()) {
            // Showdown's own text parser (in the scene page) gives the exact Showdown log; the native
            // lines are the fallback if the page can't run it.
            scene.text(text, battle.me, json -> {
                SpannableStringBuilder ps = json == null ? null : PsLog.render(json);
                SpannableStringBuilder out = ps != null ? ps : chunk;
                if (out.length() > 0) appendLog(out);
            });
        } else if (chunk.length() > 0) appendLog(chunk);
        refresh();
    }

    /** Timer, notifications, alert sound and "find again" (Showdown Advance's battle options). */
    private void afterBattleUpdate(boolean wasEnded, boolean hadRequest, int prevRqid) {
        Battle b = battle;
        if (b == null) return;
        boolean player = b.request != null;
        if (player && !b.ended && opt("timer", false) && timerRooms.add(b.room)) send(b.room + "|/timer on");
        if (player && !hadRequest && !b.ended) {
            // A new battle of ours just started.
            if (opt("alertSound", false)) Notify.sound(this);
            if (!resumed && opt("notify", false)) Notify.show(this, "Battle found", Formats.name(b.formatId()) + " vs " + b.foe().name);
        } else if (player && !b.ended && b.rqid != prevRqid && !resumed && opt("notify", false)
                && b.rqid != lastNotifiedRqid && b.request.optBoolean("wait") == false && b.turn > 0) {
            lastNotifiedRqid = b.rqid;
            Notify.show(this, "Your move", "Turn " + b.turn + " vs " + b.foe().name);
        }
        if (!wasEnded && b.ended && player) {
            if (!resumed && opt("notify", false)) Notify.show(this, "Battle over", b.winner == null ? "Tie" : shownName(b.winner) + " won");
            if (opt("findAgain", false)) {
                String f = b.formatId();
                main.postDelayed(() -> { if (battle == b && !searching) search(f); }, 1500);
            }
        }
    }

    // ================= login =================
    private void autoLogin() {
        String cs = challstr, sid = prefs.getString("sid", null), name = prefs.getString("name", null);
        if (sid != null) login(() -> Login.resume(sid, cs), true);
        else if (name != null && !name.isEmpty()) login(() -> Login.guestName(name, cs), true);
    }

    private void login(Supplier<Login.Result> call, boolean auto) {
        loginInfo.setText("Logging in…");
        loginQ.execute(() -> {
            Login.Result r = call.get();
            main.post(() -> onLoginResult(r, auto));
        });
    }

    private void onLoginResult(Login.Result r, boolean auto) {
        if (r.assertion != null) {
            send("|/trn " + r.username + ",0," + r.assertion);
            SharedPreferences.Editor e = prefs.edit().putString("name", r.username);
            if (r.sid != null && opt("staySignedIn", true)) e.putString("sid", r.sid);
            e.apply();
            loginInfo.setText("");
            passIn.setText("");
        } else if (r.needsPassword) {
            loginInfo.setText("“" + r.username + "” is registered — enter its password.");
            nameIn.setText(r.username);
            passIn.requestFocus();
            pendingSearch = null;
        } else {
            if (auto && prefs.contains("sid")) prefs.edit().remove("sid").apply();
            loginInfo.setText("Login failed: " + r.error);
            pendingSearch = null;
        }
        refresh();
    }

    private void onLoginClicked() {
        String name = nameIn.getText().toString().trim(), pass = passIn.getText().toString();
        if (challstr == null) { toast("Still connecting…"); return; }
        if (name.isEmpty()) { toast("Enter a username"); return; }
        hideKeyboard();
        String cs = challstr;
        if (pass.isEmpty()) login(() -> Login.guestName(name, cs), false);
        else login(() -> Login.password(name, pass, cs), false);
    }

    // ================= actions =================
    /** Sends /utm for a format. Returns false (and opens the team editor) if a team is needed but missing. */
    private boolean useTeamFor(String fmt) {
        if (!Formats.needsTeam(fmt)) { send("|/utm null"); return true; }
        List<Team.Set> t = Team.parse(Formats.team(prefs, fmt));
        if (t.isEmpty()) {
            toast("Paste a team for " + Formats.name(fmt) + " first");
            openTeam(fmt);
            return false;
        }
        send("|/utm " + Team.toJson(t));
        return true;
    }

    private void search(String fmt) {
        lastFormat = fmt;
        if (!named) {
            if (challstr == null) { toast("Still connecting…"); return; }
            pendingSearch = fmt;
            hideKeyboard();
            String name = nameIn.getText().toString().trim();
            if (name.isEmpty()) name = "Lite" + (100000 + new Random().nextInt(900000));
            String n = name, cs = challstr;
            login(() -> Login.guestName(n, cs), false);
            return;
        }
        if (!useTeamFor(fmt)) return;
        send("|/search " + fmt);
        searching = true;
        refresh();
    }

    private void challengeDialog(String fmt) {
        if (!named) { toast("Log in or pick a name first"); return; }
        EditText who = field("Username to challenge", false);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setPadding(dp(20), dp(8), dp(20), 0);
        wrap.addView(who, Views.full(48, 0));
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Challenge · " + Formats.name(fmt))
                .setView(wrap)
                .setPositiveButton("Challenge", (d, w) -> {
                    String u = who.getText().toString().trim();
                    if (u.isEmpty() || !useTeamFor(fmt)) return;
                    lastFormat = fmt;
                    send("|/challenge " + u + ", " + fmt);
                    addLog("Challenged " + u + " to " + Formats.name(fmt) + ". Type /cancelchallenge " + u + " to cancel.", Battle.K_MINOR);
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void sendChoice(String choice) {
        if (battle == null) return;
        send(battle.room + "|/choose " + choice + "|" + battle.rqid);
        battle.waiting = true;
        refresh();
    }

    private void leaveBattle() {
        if (battle != null) send("|/leave " + battle.room);
        battle = null;
        if (scene != null) scene.stop();
        refresh();
    }

    private void sendChat() {
        String t = chatIn.getText().toString().trim();
        if (t.isEmpty()) return;
        if (t.startsWith("/server")) { // local: /server ws://host:8000/showdown/websocket  (no arg = main server)
            String url = t.substring(7).trim();
            if (url.isEmpty()) prefs.edit().remove("server").apply(); else prefs.edit().putString("server", url).apply();
            chatIn.setText("");
            addLog("Server set to " + prefs.getString("server", DEFAULT_SERVER), Battle.K_MINOR);
            WebSocket old = ws;
            ws = null;
            if (old != null) old.close();
            connected = false;
            named = false;
            challstr = null;
            connect();
            refresh();
            return;
        }
        send((battle != null ? battle.room : "") + "|" + t);
        chatIn.setText("");
    }

    private void hideKeyboard() {
        View f = getCurrentFocus();
        if (f != null) {
            ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(f.getWindowToken(), 0);
            f.clearFocus();
        }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    // ================= UI construction =================
    private void buildUi() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_BG);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v, ins) -> {
                Insets i = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            });
        }

        // --- top bar ---
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(12), 0, dp(6), 0);
        top.setBackgroundColor(C_PANEL);
        status = Views.text(this, "", 14, C_TEXT, true);
        status.setSingleLine();
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(status, Views.weight(1));
        topBtn = Views.text(this, "", 14, Color.WHITE, true);
        topBtn.setGravity(Gravity.CENTER);
        topBtn.setPadding(dp(14), 0, dp(14), 0);
        topBtn.setBackground(Views.ripple(C_RED, 8));
        top.addView(topBtn, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32)));
        root.addView(top, Views.full(44, 0));

        buildHome();
        buildBattle();
        buildOverlay();
        root.addView(home, Views.full(-1, 0));
        root.addView(battleView, Views.full(-1, 0));
        LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0);
        ol.weight = 1;
        root.addView(overlayBox, ol);

        // --- log / chat (bottom, takes remaining space) ---
        logScroll = new ScrollView(this);
        // Never let focus land inside the log: ScrollView scrolls a newly focused child into view,
        // which yanks a long log back to its top whenever the battle controls are rebuilt.
        logScroll.setDescendantFocusability(android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        logScroll.setFocusable(false);
        logScroll.setBackgroundColor(PsLog.BG); // Showdown's dark log
        logScroll.setFillViewport(true);
        logView = Views.text(this, "", 13.5f, PsLog.TEXT, false);
        logView.setPadding(dp(12), dp(8), dp(12), dp(8));
        logView.setLineSpacing(dp(2), 1f);
        logView.setText("", TextView.BufferType.EDITABLE);
        logScroll.addView(logView);
        // After every layout pass, pin the log to the bottom unless the user scrolled up.
        logScroll.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            int target = Math.max(0, logView.getHeight() - logScroll.getHeight());
            if (logStick && logScroll.getScrollY() != target) logScroll.scrollTo(0, target);
        });
        logScroll.addOnLayoutChangeListener((lv, l1, t1, r1, b1, l0, t0, r0, b0) -> {
            if (logStick && b1 - t1 != b0 - t0) logScroll.post(() -> logScroll.scrollTo(0, Math.max(0, logView.getHeight() - logScroll.getHeight())));
        });
        logScroll.setOnScrollChangeListener((v, x, y, ox, oy) -> {
            boolean atBottom = y + logScroll.getHeight() >= logView.getHeight() - dp(24);
            if (logScroll.getVisibility() != View.VISIBLE || logScroll.getHeight() == 0) return;
            if (atBottom) logStick = true;
            else if (logTouching) logStick = false;
        });
        logScroll.setOnTouchListener((v, ev) -> {
            int a = ev.getActionMasked();
            logTouching = a == android.view.MotionEvent.ACTION_DOWN || a == android.view.MotionEvent.ACTION_MOVE;
            return false;
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0);
        lp.weight = 1;
        root.addView(logScroll, lp);

        chatRow = new LinearLayout(this);
        chatRow.setBackgroundColor(C_PANEL);
        chatRow.setPadding(dp(8), dp(6), dp(8), dp(6));
        chatRow.setGravity(Gravity.CENTER_VERTICAL);
        chatIn = new EditText(this);
        chatIn.setHint("Chat or /command");
        chatIn.setHintTextColor(0xFF5E6672);
        chatIn.setTextColor(C_TEXT);
        chatIn.setTextSize(15);
        chatIn.setSingleLine();
        chatIn.setImeOptions(EditorInfo.IME_ACTION_SEND);
        chatIn.setBackground(Views.round(0xFF0F1115, 8));
        chatIn.setPadding(dp(10), dp(8), dp(10), dp(8));
        chatIn.setOnEditorActionListener((v, id, ev) -> { sendChat(); return true; });
        chatRow.addView(chatIn, Views.weight(1));
        TextView sendBtn = Views.button(this, "Send", C_BTN, v -> sendChat());
        sendBtn.setMinHeight(dp(40));
        sendBtn.setTextSize(14);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(40));
        sp.leftMargin = dp(6);
        chatRow.addView(sendBtn, sp);
        root.addView(chatRow, Views.full(-1, 0));
    }

    private void buildHome() {
        home = new LinearLayout(this);
        home.setOrientation(LinearLayout.VERTICAL);
        home.setPadding(dp(12), dp(8), dp(12), dp(10));

        loginBox = new LinearLayout(this);
        loginBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout fields = new LinearLayout(this);
        nameIn = field("Username", false);
        passIn = field("Password (optional)", true);
        fields.addView(nameIn, Views.weight(1));
        LinearLayout.LayoutParams pw = Views.weight(1);
        pw.leftMargin = dp(8);
        fields.addView(passIn, pw);
        loginBox.addView(fields, Views.full(48, 0));
        loginBox.addView(Views.button(this, "Log in", C_BTN, v -> onLoginClicked()), Views.full(-1, 8));
        nameIn.setText(prefs.getString("name", ""));
        home.addView(loginBox, Views.full(-1, 0));

        accountRow = new LinearLayout(this);
        accountRow.setGravity(Gravity.CENTER_VERTICAL);
        accountText = Views.text(this, "", 15, C_TEXT, false);
        accountText.setGravity(Gravity.CENTER_VERTICAL);
        accountRow.addView(accountText, Views.weight(1));
        TextView change = Views.button(this, "Change name", C_BTN, v -> {
            prefs.edit().remove("sid").apply();
            named = false;
            refresh();
            nameIn.requestFocus();
        });
        change.setTextSize(13);
        change.setMinHeight(dp(36));
        accountRow.addView(change, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36)));
        home.addView(accountRow, Views.full(40, 0));

        loginInfo = Views.text(this, "", 13, 0xFFF2C230, false);
        home.addView(loginInfo, Views.full(-1, 6));

        formatsBox = new LinearLayout(this);
        formatsBox.setOrientation(LinearLayout.VERTICAL);
        home.addView(formatsBox, Views.full(-1, 4));
    }

    private EditText field(String hint, boolean password) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(0xFF5E6672);
        e.setTextColor(C_TEXT);
        e.setTextSize(15);
        e.setSingleLine();
        e.setBackground(Views.round(C_PANEL, 10));
        e.setPadding(dp(12), 0, dp(12), 0);
        e.setInputType(password ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setTypeface(Typeface.DEFAULT);
        return e;
    }

    private void buildBattle() {
        battleView = new LinearLayout(this);
        battleView.setOrientation(LinearLayout.VERTICAL);

        fieldBox = new LinearLayout(this);
        fieldBox.setOrientation(LinearLayout.VERTICAL);
        fieldBox.setPadding(dp(6), dp(5), dp(6), dp(5));
        fieldBox.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF1B2433, 0xFF1A2B25, 0xFF16261F}));

        // singles: one big card per side
        singleField = new LinearLayout(this);
        singleField.setOrientation(LinearLayout.VERTICAL);
        LinearLayout oppRow = new LinearLayout(this);
        oppRow.setGravity(Gravity.CENTER_VERTICAL);
        oppCard = new Views.MonCard(this, false);
        oppRow.addView(oppCard, wrapWeight());
        oppSprite = sprite();
        oppRow.addView(oppSprite, new LinearLayout.LayoutParams(dp(104), dp(96)));
        singleField.addView(oppRow, Views.full(-1, 0));
        LinearLayout myRow = new LinearLayout(this);
        myRow.setGravity(Gravity.CENTER_VERTICAL);
        mySprite = sprite();
        myRow.addView(mySprite, new LinearLayout.LayoutParams(dp(104), dp(96)));
        myCard = new Views.MonCard(this, true);
        myRow.addView(myCard, wrapWeight());
        singleField.addView(myRow, Views.full(-1, 2));
        fieldBox.addView(singleField, Views.full(-1, 0));

        // doubles: two half-width slots per side
        doubleField = new LinearLayout(this);
        doubleField.setOrientation(LinearLayout.VERTICAL);
        for (int side = 0; side < 2; side++) {
            LinearLayout row = new LinearLayout(this);
            for (int s = 0; s < 2; s++) {
                LinearLayout slot = new LinearLayout(this);
                slot.setGravity(Gravity.CENTER_VERTICAL);
                Views.MonCard card = new Views.MonCard(this, false, true);
                ImageView img = sprite();
                LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(58), dp(64));
                if (side == 0) { slot.addView(card, wrapWeight()); slot.addView(img, ip); }
                else { slot.addView(img, ip); slot.addView(card, wrapWeight()); }
                dCards[side][s] = card;
                dSprites[side][s] = img;
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT);
                sp.weight = 1;
                if (s == 1) sp.leftMargin = dp(6);
                row.addView(slot, sp);
            }
            doubleField.addView(row, Views.full(-1, side == 0 ? 0 : 6));
        }
        fieldBox.addView(doubleField, Views.full(-1, 0));

        previewField = new LinearLayout(this);
        previewField.setOrientation(LinearLayout.VERTICAL);
        TextView pt = Views.text(this, "OPPONENT'S TEAM", 11, 0xFFB8C0CC, true);
        pt.setLetterSpacing(0.08f);
        previewField.addView(pt, Views.full(-1, 2));
        previewGrid = new LinearLayout(this);
        previewGrid.setOrientation(LinearLayout.VERTICAL);
        previewField.addView(previewGrid, Views.full(-1, 4));
        fieldBox.addView(previewField, Views.full(-1, 0));

        fieldInfo = Views.text(this, "", 11.5f, 0xFFB8C0CC, false);
        fieldInfo.setGravity(Gravity.CENTER);
        fieldBox.addView(fieldInfo, Views.full(-1, 2));
        battleView.addView(fieldBox, Views.full(-1, 0));

        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(dp(8), dp(4), dp(8), dp(6));
        battleView.addView(controls, Views.full(-1, 0));
    }

    /** Full-screen panel used for the format picker and the team editor. */
    private void buildOverlay() {
        overlayBox = new LinearLayout(this);
        overlayBox.setOrientation(LinearLayout.VERTICAL);
        overlayBox.setPadding(dp(12), dp(8), dp(12), dp(8));
        overlayBox.setVisibility(View.GONE);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        overlayTitle = Views.text(this, "", 17, C_TEXT, true);
        head.addView(overlayTitle, Views.weight(1));
        TextView done = Views.button(this, "Done", C_ACCENT, v -> closeOverlay());
        done.setMinHeight(dp(40));
        done.setTextSize(15);
        head.addView(done, new LinearLayout.LayoutParams(dp(96), dp(40)));
        overlayBox.addView(head, Views.full(44, 0));

        overlaySearch = field("Search formats", false);
        overlaySearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { if (overlay == OV_FORMATS) renderFormatList(); }
        });
        overlayBox.addView(overlaySearch, Views.full(44, 6));

        teamIn = new EditText(this);
        teamIn.setTextColor(C_TEXT);
        teamIn.setHintTextColor(0xFF5E6672);
        teamIn.setHint("Paste your team here (Showdown export format):\n\nIncineroar @ Sitrus Berry\nAbility: Intimidate\nLevel: 50\nTera Type: Grass\nEVs: 252 HP / 4 Atk / 252 SpD\nCareful Nature\n- Fake Out\n- Knock Off\n- Parting Shot\n- Flare Blitz\n\n…");
        teamIn.setTextSize(13);
        teamIn.setTypeface(Typeface.MONOSPACE);
        teamIn.setGravity(Gravity.TOP | Gravity.START);
        teamIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        teamIn.setHorizontallyScrolling(false);
        teamIn.setBackground(Views.round(C_PANEL, 10));
        teamIn.setPadding(dp(10), dp(10), dp(10), dp(10));
        teamIn.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { if (teamInfoUpd != null) teamInfoUpd.run(); }
        });

        overlayScroll = new ScrollView(this);
        overlayList = new LinearLayout(this);
        overlayList.setOrientation(LinearLayout.VERTICAL);
        overlayScroll.addView(overlayList);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0);
        lp.weight = 1;
        lp.topMargin = dp(6);
        overlayBox.addView(overlayScroll, lp);
    }

    private static LinearLayout.LayoutParams wrapWeight() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.weight = 1;
        return p;
    }

    private ImageView sprite() {
        ImageView v = new ImageView(this);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return v;
    }

    // ================= overlays =================
    private void openFormats() {
        overlay = OV_FORMATS;
        overlayTitle.setText("Options");
        overlaySearch.setVisibility(View.VISIBLE);
        overlaySearch.setText("");
        refresh();
    }

    private void openTeam(String fmt) {
        overlay = OV_TEAM;
        teamFormat = fmt;
        overlayTitle.setText("Team · " + Formats.name(fmt));
        overlaySearch.setVisibility(View.GONE);
        teamIn.setText(Formats.team(prefs, fmt));
        refresh();
        renderTeamEditor();
    }

    private void closeOverlay() {
        if (overlay == OV_TEAM && teamFormat != null) {
            Formats.setTeam(prefs, teamFormat, teamIn.getText().toString());
        }
        overlay = OV_NONE;
        teamFormat = null;
        logStick = true;
        hideKeyboard();
        refresh();
    }

    private void renderFormatList() {
        overlayList.removeAllViews();
        List<String> sel = Formats.home(prefs);

        renderOptions();

        sectionHeader("Main-screen formats");
        TextView dbl = Views.button(this, doublesOnly ? "Showing: Doubles only (tap for all)" : "Showing: All formats (tap for Doubles only)",
                C_BTN, v -> { doublesOnly = !doublesOnly; renderFormatList(); });
        dbl.setTextSize(14);
        dbl.setMinHeight(dp(42));
        overlayList.addView(dbl, Views.full(42, 0));

        if (!sel.isEmpty()) {
            sectionHeader("On your main screen (tap to remove)");
            for (int i = 0; i < sel.size(); i++) {
                String id = sel.get(i);
                int idx = i;
                LinearLayout row = new LinearLayout(this);
                TextView b = formatRow("✓  " + Formats.name(id), true, v -> {
                    List<String> s2 = Formats.home(prefs);
                    s2.remove(id);
                    Formats.setHome(prefs, s2);
                    renderFormatList();
                });
                row.addView(b, Views.weight(1));
                if (idx > 0) {
                    TextView up = Views.button(this, "↑", C_BTN, v -> {
                        List<String> s2 = Formats.home(prefs);
                        s2.remove(idx);
                        s2.add(idx - 1, id);
                        Formats.setHome(prefs, s2);
                        renderFormatList();
                    });
                    LinearLayout.LayoutParams up2 = new LinearLayout.LayoutParams(dp(52), LinearLayout.LayoutParams.MATCH_PARENT);
                    up2.leftMargin = dp(6);
                    row.addView(up, up2);
                }
                overlayList.addView(row, Views.full(48, 6));
            }
        }

        if (!Formats.loaded()) {
            TextView t = Views.text(this, "Format list loads once connected…", 14, C_DIM, false);
            overlayList.addView(t, Views.full(-1, 14));
            return;
        }
        String q = overlaySearch.getText().toString().trim().toLowerCase();
        String lastSection = null;
        for (Formats.F f : Formats.list()) {
            if (sel.contains(f.id)) continue;
            if (!f.searchable() && !f.challengeable()) continue;
            if (doublesOnly && !f.doubles()) continue;
            if (!q.isEmpty() && !f.name.toLowerCase().contains(q) && !f.section.toLowerCase().contains(q)) continue;
            if (!f.section.equals(lastSection)) { sectionHeader(f.section); lastSection = f.section; }
            String label = f.name + (f.searchable() ? "" : "  (challenge only)") + (f.needsTeam() ? "" : "  · team provided");
            overlayList.addView(formatRow(label, false, v -> {
                List<String> s2 = Formats.home(prefs);
                if (!s2.contains(f.id)) s2.add(f.id);
                Formats.setHome(prefs, s2);
                renderFormatList();
            }), Views.full(48, 6));
        }
    }

    /** Showdown Advance's options that apply to this client, as tap-to-cycle rows. */
    private void renderOptions() {
        sectionHeader("Battle");
        toggleRow("Battle scene", "anim", true, "On", "Off (compact cards)", () -> { if (animOn()) { warmScene(); replayScene(); } });
        toggleRow("Battle speed", "fastAnim", false, "Fast", "Normal", this::sendSceneOpts);
        toggleRow("Battle timer", "timer", false, "On (starts it every battle)", "Off", () -> {
            if (opt("timer", false) && battle != null && !battle.ended && battle.request != null && timerRooms.add(battle.room))
                send(battle.room + "|/timer on");
        });
        toggleRow("After battle", "findAgain", false, "Find again", "Menu", null);
        toggleRow("Ladder bots", "allowBots", true, "On", "Off", () -> { if (named) send("|/noreply " + (opt("allowBots", true) ? "/allowbots" : "/blockbots")); });
        volumeRow("Music volume", "musicVol");
        volumeRow("Sound effects", "seVol");

        sectionHeader("Names and chat");
        toggleRow("Nicknames", "ignoreNicks", false, "Hide", "Show", this::sendSceneOpts);
        toggleRow("Foe names and chat", "ignoreOpp", false, "Hide", "Show", this::sendSceneOpts);
        toggleRow("Spectators' chat", "ignoreSpects", false, "Hide", "Show", this::sendSceneOpts);
        toggleRow("Battle chat", "hideChat", false, "Hide", "Show", this::sendSceneOpts);
        toggleRow("Streaming", "streaming", false, "On (your name is hidden)", "Off", this::sendSceneOpts);

        sectionHeader("Alerts and account");
        toggleRow("Notify", "notify", false, "On (when the app is in the background)", "Off", () -> {
            if (opt("notify", false)) Notify.askPermission(this);
        });
        toggleRow("Alert sound", "alertSound", false, "On (when a battle starts)", "Off", null);
        toggleRow("Stay signed in", "staySignedIn", true, "On", "Off", () -> { if (!opt("staySignedIn", true)) prefs.edit().remove("sid").apply(); });
    }

    private void toggleRow(String label, String key, boolean def, String on, String off, Runnable after) {
        boolean v = opt(key, def);
        TextView b = Views.button(this, label + ":  " + (v ? on : off), C_BTN, x -> {
            prefs.edit().putBoolean(key, !opt(key, def)).apply();
            if (after != null) after.run();
            renderFormatList();
            refresh();
        });
        b.setTextSize(14);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(dp(14), 0, dp(14), 0);
        b.setMinHeight(dp(44));
        overlayList.addView(b, Views.full(44, 6));
    }

    private void volumeRow(String label, String key) {
        int v = prefs.getInt(key, 0);
        TextView b = Views.button(this, label + ":  " + (v == 0 ? "Off" : v + "%"), C_BTN, x -> {
            prefs.edit().putInt(key, (prefs.getInt(key, 0) + 25) % 125).apply();
            sendSceneOpts();
            renderFormatList();
        });
        b.setTextSize(14);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(dp(14), 0, dp(14), 0);
        b.setMinHeight(dp(44));
        overlayList.addView(b, Views.full(44, 6));
    }

    private void sectionHeader(String s) {
        TextView t = Views.text(this, s.toUpperCase(), 11, C_DIM, true);
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(2), dp(14), 0, dp(2));
        overlayList.addView(t, Views.full(-1, 0));
    }

    private TextView formatRow(String label, boolean selected, View.OnClickListener l) {
        TextView b = Views.button(this, label, selected ? Views.darken(C_ACCENT, 0.7f) : C_PANEL, l);
        b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        b.setTextSize(15);
        b.setTypeface(Typeface.DEFAULT);
        b.setMinHeight(dp(48));
        return b;
    }

    private void renderTeamEditor() {
        overlayList.removeAllViews();
        if (teamIn.getParent() != null) ((LinearLayout) teamIn.getParent()).removeView(teamIn);
        teamIn.setMinLines(12);
        overlayList.addView(teamIn, Views.full(-1, 0));
        TextView info = Views.text(this, "", 13, C_DIM, false);
        teamInfoUpd = () -> {
            List<Team.Set> t = Team.parse(teamIn.getText().toString());
            info.setText(t.isEmpty() ? "No Pokémon recognised yet. Export from the Showdown teambuilder and paste here."
                    : t.size() + " Pokémon: " + Team.summary(t));
        };
        teamInfoUpd.run();
        overlayList.addView(info, Views.full(-1, 8));
        LinearLayout row = new LinearLayout(this);
        TextView paste = Views.button(this, "Paste", C_BTN, v -> {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence c = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
                teamIn.setText(c);
            }
        });
        row.addView(paste, Views.weight(1));
        TextView clear = Views.button(this, "Clear", C_BTN, v -> teamIn.setText(""));
        LinearLayout.LayoutParams cp = Views.weight(1);
        cp.leftMargin = dp(8);
        row.addView(clear, cp);
        overlayList.addView(row, Views.full(52, 8));
        String fmt = teamFormat;
        overlayList.addView(Views.button(this, "Save & find battle", C_ACCENT, v -> { closeOverlay(); search(fmt); }), Views.full(56, 8));
    }

    // ================= rendering =================
    private void refresh() {
        if (root == null) return;
        boolean ov = overlay != OV_NONE;
        boolean inBattle = battle != null && !ov;
        home.setVisibility(!ov && battle == null ? View.VISIBLE : View.GONE);
        battleView.setVisibility(inBattle ? View.VISIBLE : View.GONE);
        overlayBox.setVisibility(ov ? View.VISIBLE : View.GONE);
        logScroll.setVisibility(ov ? View.GONE : View.VISIBLE);
        chatRow.setVisibility(ov ? View.GONE : View.VISIBLE);
        refreshStatus();
        if (ov) { if (overlay == OV_FORMATS) renderFormatList(); }
        else if (inBattle) renderBattle();
        else if (battle == null) renderHome();
    }

    private void refreshStatus() {
        StringBuilder s = new StringBuilder();
        s.append(connected ? "● " : "○ ");
        if (!connected) s.append("Connecting…");
        else s.append(username.isEmpty() ? "Showdown Lite" : shownName(username));
        if (battle != null) {
            if (battle.turn > 0) s.append("  ·  Turn ").append(battle.turn);
            if (!battle.foe().name.isEmpty()) s.append("  ·  vs ").append(battle.foe().name);
        } else if (searching) s.append("  ·  Searching…");
        status.setText(s);
        status.setTextColor(connected ? C_TEXT : C_DIM);

        if (overlay != OV_NONE) {
            topBtn.setVisibility(View.GONE);
        } else if (battle != null && !battle.ended) {
            topBtn.setVisibility(View.VISIBLE);
            topBtn.setText("Forfeit");
            topBtn.setBackground(Views.ripple(C_RED, 8));
            topBtn.setOnClickListener(v -> new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setMessage("Forfeit this battle?")
                    .setPositiveButton("Forfeit", (d, w) -> { if (battle != null) send(battle.room + "|/forfeit"); })
                    .setNegativeButton("Cancel", null).show());
        } else if (battle != null) {
            topBtn.setVisibility(View.VISIBLE);
            topBtn.setText("Leave");
            topBtn.setBackground(Views.ripple(C_BTN, 8));
            topBtn.setOnClickListener(v -> leaveBattle());
        } else {
            topBtn.setVisibility(View.VISIBLE);
            topBtn.setText("Options");
            topBtn.setBackground(Views.ripple(C_BTN, 8));
            topBtn.setOnClickListener(v -> openFormats());
        }
    }

    private void renderHome() {
        loginBox.setVisibility(named ? View.GONE : View.VISIBLE);
        accountRow.setVisibility(named ? View.VISIBLE : View.GONE);
        accountText.setText("Playing as " + shownName(username));
        formatsBox.removeAllViews();
        if (challengesFrom != null) for (Iterator<String> it = challengesFrom.keys(); it.hasNext(); ) {
            String who = it.next(), fmt = challengesFrom.optString(who);
            TextView t = Views.text(this, who + " challenges you · " + Formats.name(fmt), 15, C_TEXT, true);
            formatsBox.addView(t, Views.full(-1, 8));
            LinearLayout row = new LinearLayout(this);
            row.addView(Views.button(this, "Accept", C_GREEN, v -> { if (useTeamFor(fmt)) send("|/accept " + who); }), Views.weight(1));
            LinearLayout.LayoutParams rp = Views.weight(1);
            rp.leftMargin = dp(8);
            row.addView(Views.button(this, "Decline", C_BTN, v -> send("|/reject " + who)), rp);
            formatsBox.addView(row, Views.full(54, 6));
        }
        if (searching) {
            TextView t = Views.text(this, "Searching for an opponent" + (lastFormat.isEmpty() ? "" : " · " + Formats.name(lastFormat)) + "…", 15, C_DIM, false);
            t.setGravity(Gravity.CENTER);
            formatsBox.addView(t, Views.full(-1, 6));
            formatsBox.addView(Views.button(this, "Cancel search", C_RED, v -> {
                send("|/cancelsearch");
                searching = false;
                refresh();
            }), Views.full(60, 10));
            return;
        }
        List<String> fmts = Formats.home(prefs);
        if (fmts.isEmpty()) {
            formatsBox.addView(Views.button(this, "Choose formats for this screen", C_ACCENT, v -> openFormats()), Views.full(60, 8));
            return;
        }
        boolean first = true;
        for (String id : fmts) {
            LinearLayout row = new LinearLayout(this);
            Formats.F ff = Formats.get(id);
            boolean challengeOnly = ff != null && !ff.searchable();
            TextView b = Views.button(this, Formats.name(id) + (challengeOnly ? "\nchallenge a player" : ""),
                    first ? C_ACCENT : C_BTN, v -> { if (challengeOnly) challengeDialog(id); else search(id); });
            b.setMinHeight(dp(60));
            row.addView(b, Views.weight(1));
            if (Formats.needsTeam(id)) {
                List<Team.Set> t = Team.parse(Formats.team(prefs, id));
                TextView tb = Views.button(this, t.isEmpty() ? "Add\nteam" : "Team\n" + t.size() + "/6",
                        t.isEmpty() ? 0xFF8A5A12 : C_PANEL, v -> openTeam(id));
                tb.setTextSize(13);
                LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(dp(76), LinearLayout.LayoutParams.MATCH_PARENT);
                tp.leftMargin = dp(8);
                row.addView(tb, tp);
            }
            formatsBox.addView(row, Views.full(60, 8));
            first = false;
        }
        if (!named) {
            TextView hint = Views.text(this, "Tap a format to play instantly as a guest, or log in above. Use “Formats” (top right) to change this list.", 12, C_DIM, false);
            hint.setGravity(Gravity.CENTER);
            formatsBox.addView(hint, Views.full(-1, 8));
        }
    }

    private void renderBattle() {
        Battle.Side me = battle.mine(), foe = battle.foe();
        boolean dbl = battle.activeCount > 1;
        boolean preview = !battle.ended && battle.request != null && battle.request.optBoolean("teamPreview") && !foe.preview.isEmpty();
        boolean anim = sceneLive();
        if (anim && scene.parked) {
            scene.parked = false;
            ((android.view.ViewGroup) scene.getParent()).removeView(scene);
            fieldBox.addView(scene, 0, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        if (scene != null && !scene.parked) scene.setVisibility(anim ? View.VISIBLE : View.GONE);
        fieldBox.setPadding(anim ? 0 : dp(6), anim ? 0 : dp(5), anim ? 0 : dp(6), anim ? 0 : dp(5));
        singleField.setVisibility(!anim && !preview && !dbl ? View.VISIBLE : View.GONE);
        doubleField.setVisibility(!anim && !preview && dbl ? View.VISIBLE : View.GONE);
        previewField.setVisibility(!anim && preview ? View.VISIBLE : View.GONE);
        if (anim) { fieldInfo.setVisibility(View.GONE); renderControls(); return; }
        if (preview) renderPreviewGrid(foe.preview);
        if (dbl) {
            Battle.Side[] sides = {foe, me};
            for (int side = 0; side < 2; side++) for (int s = 0; s < 2; s++) {
                Battle.Mon m = sides[side].active[s];
                Views.MonCard c = dCards[side][s];
                c.showTeam = s == 0;
                c.bind(m, sides[side], side == 1);
                Sprites.load(dSprites[side][s], m == null ? null : Dex.spriteId(m.species), side == 1);
                dSprites[side][s].setAlpha(m != null && m.fainted ? 0.2f : 1f);
            }
        } else {
            Battle.Mon fa = foe.active[0], ma = me.active[0];
            oppCard.bind(fa, foe, false);
            myCard.bind(ma, me, true);
            Sprites.load(oppSprite, fa == null ? null : Dex.spriteId(fa.species), false);
            Sprites.load(mySprite, ma == null ? null : Dex.spriteId(ma.species), true);
            oppSprite.setAlpha(fa != null && fa.fainted ? 0.2f : 1f);
            mySprite.setAlpha(ma != null && ma.fainted ? 0.2f : 1f);
        }

        StringBuilder fi = new StringBuilder();
        if (battle.weather != null) fi.append(battle.weather);
        for (String f : battle.field) fi.append(fi.length() > 0 ? " · " : "").append(f);
        if (!foe.conditions.isEmpty()) fi.append(fi.length() > 0 ? " · " : "").append("Foe: ").append(TextUtils.join(", ", foe.conditions));
        if (!me.conditions.isEmpty()) fi.append(fi.length() > 0 ? " · " : "").append("You: ").append(TextUtils.join(", ", me.conditions));
        fieldInfo.setText(fi);
        fieldInfo.setVisibility(fi.length() == 0 ? View.GONE : View.VISIBLE);
        renderControls();
    }

    private void renderPreviewGrid(List<String> species) {
        previewGrid.removeAllViews();
        LinearLayout row = null;
        for (int i = 0; i < species.size(); i++) {
            if (i % 3 == 0) {
                row = new LinearLayout(this);
                previewGrid.addView(row, Views.full(-1, i == 0 ? 0 : 4));
            }
            String sp = species.get(i);
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setBackground(Views.round(0xCC161A21, 10));
            cell.setPadding(dp(4), dp(4), dp(4), dp(6));
            ImageView img = sprite();
            Sprites.load(img, Dex.spriteId(sp), false);
            cell.addView(img, new LinearLayout.LayoutParams(dp(64), dp(60)));
            TextView n = Views.text(this, sp, 12.5f, C_TEXT, true);
            n.setSingleLine();
            n.setEllipsize(TextUtils.TruncateAt.END);
            cell.addView(n);
            Dex.Species d = Dex.species(sp);
            if (d != null) {
                LinearLayout chips = new LinearLayout(this);
                chips.setGravity(Gravity.CENTER_HORIZONTAL);
                for (String t : d.types) {
                    TextView c = Views.text(this, t.toUpperCase(), 8.5f, Color.WHITE, true);
                    c.setPadding(dp(4), dp(1), dp(4), dp(1));
                    c.setBackground(Views.round(Views.darken(Dex.typeColor(t), 0.75f), 4));
                    LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    cp.leftMargin = dp(2);
                    cp.rightMargin = dp(2);
                    chips.addView(c, cp);
                }
                LinearLayout.LayoutParams chp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                chp.topMargin = dp(3);
                cell.addView(chips, chp);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.weight = 1;
            if (i % 3 != 0) lp.leftMargin = dp(6);
            row.addView(cell, lp);
        }
    }

    // ---------- choices ----------
    private static boolean fainted(JSONObject p) { return p == null || p.optString("condition").endsWith("fnt"); }

    private void resetPicksIfNewRequest() {
        if (battle.rqid != pickRqid) {
            pickRqid = battle.rqid;
            picks.clear();
            previewOrder.clear();
            targetMove = -1;
            showSwitch = false;
            gimmick = false;
        }
    }

    /** Bench indices (1-based) already chosen to switch in this turn. */
    private List<Integer> pickedSwitches() {
        List<Integer> out = new ArrayList<>();
        for (String p : picks) if (p.startsWith("switch ")) out.add(Integer.parseInt(p.substring(7).trim()));
        return out;
    }

    private int benchAvailable(JSONArray mons) {
        int n = 0;
        List<Integer> taken = pickedSwitches();
        if (mons != null) for (int i = 0; i < mons.length(); i++) {
            JSONObject p = mons.optJSONObject(i);
            if (!p.optBoolean("active") && !fainted(p) && !taken.contains(i + 1)) n++;
        }
        return n;
    }

    private boolean anyGimmickPicked() {
        for (String p : picks) if (p.endsWith(" terastallize") || p.endsWith(" mega") || p.endsWith(" dynamax")) return true;
        return false;
    }

    private void addPick(String choice) {
        picks.add(choice);
        targetMove = -1;
        showSwitch = false;
        gimmick = false;
        refresh();
    }

    private void undoPick() {
        targetMove = -1;
        showSwitch = false;
        gimmick = false;
        // drop the last real pick and any auto "pass" picks after it
        while (!picks.isEmpty()) {
            String p = picks.remove(picks.size() - 1);
            if (!p.equals("pass")) break;
        }
        refresh();
    }

    private void renderControls() {
        controls.removeAllViews();
        JSONObject req = battle.request;
        if (battle.ended) {
            String w = battle.winner == null ? "Tie!" : (battle.winner.equals(username) ? "You won!" : battle.winner + " won.");
            prompt(w);
            String f = battle.formatId().isEmpty() ? lastFormat : battle.formatId();
            Formats.F ff = Formats.get(f);
            String opp = battle.foe().name;
            if (!f.isEmpty() && (ff == null || ff.searchable())) {
                controls.addView(Views.button(this, "Play again · " + Formats.name(f), C_ACCENT, v -> { leaveBattle(); search(f); }), Views.full(60, 6));
            } else if (!f.isEmpty() && !opp.isEmpty()) {
                controls.addView(Views.button(this, "Rematch " + opp, C_ACCENT, v -> {
                    if (!useTeamFor(f)) return;
                    leaveBattle();
                    lastFormat = f;
                    send("|/challenge " + opp + ", " + f);
                    addLog("Challenged " + opp + " to a rematch.", Battle.K_MINOR);
                }), Views.full(60, 6));
            }
            controls.addView(Views.button(this, "Back to menu", C_BTN, v -> leaveBattle()), Views.full(54, 8));
            return;
        }
        if (req == null) { prompt("Waiting for the battle to start…"); return; }
        if (req.optBoolean("wait")) { prompt("Waiting for opponent…"); return; }
        if (battle.waiting) {
            prompt("Waiting for opponent…");
            controls.addView(Views.button(this, "Undo choice", C_BTN, v -> {
                send(battle.room + "|/undo");
                battle.waiting = false;
                pickRqid = Integer.MIN_VALUE; // start this request's picks over
                refresh();
            }), Views.full(54, 6));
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
        while (picks.size() < n) {
            int i = picks.size();
            boolean need;
            if (fs != null) need = fs.optBoolean(i) && benchAvailable(mons) > 0;
            else {
                JSONObject a = act == null ? null : act.optJSONObject(i);
                need = a != null && !a.optBoolean("commanding") && mons != null && !fainted(mons.optJSONObject(i));
            }
            if (need) break;
            picks.add("pass");
        }
        if (picks.size() >= n) {
            boolean allPass = true;
            for (String p : picks) if (!p.equals("pass")) { allPass = false; break; }
            if (allPass && fs == null) { prompt("Waiting…"); return; }
            sendChoice(TextUtils.join(", ", picks));
            return;
        }

        int slot = picks.size();
        JSONObject self = mons == null ? null : mons.optJSONObject(slot);
        String selfName = self == null ? "?" : Battle.identName(self.optString("ident"));
        boolean hasPrev = false;
        for (String p : picks) if (!p.equals("pass")) { hasPrev = true; break; }
        if (n > 1 || hasPrev) slotHeader((n > 1 ? (slot == 0 ? "Left · " : "Right · ") : "") + selfName, hasPrev);

        if (fs != null) {
            if (n == 1) prompt("Choose a Pokémon to send in");
            addSwitches(mons);
            return;
        }
        JSONObject a0 = act.optJSONObject(slot);

        if (targetMove >= 0) { renderTargets(a0, slot, mons); return; }

        boolean trapped = a0.optBoolean("trapped");
        int avail = benchAvailable(mons);
        LinearLayout tabs = new LinearLayout(this);
        TextView fight = Views.button(this, "Fight", showSwitch ? C_BTN : C_ACCENT, v -> { showSwitch = false; refresh(); });
        TextView sw = Views.button(this, "Switch (" + avail + ")", showSwitch ? C_ACCENT : C_BTN, v -> { showSwitch = true; refresh(); });
        fight.setMinHeight(dp(42));
        sw.setMinHeight(dp(42));
        tabs.addView(fight, Views.weight(1));
        LinearLayout.LayoutParams swp = Views.weight(1);
        swp.leftMargin = dp(8);
        tabs.addView(sw, swp);
        Views.enable(sw, !trapped && avail > 0);
        controls.addView(tabs, Views.full(42, 2));

        if (showSwitch) { addSwitches(mons); return; }

        String gimmickCmd = null, gimmickLabel = null;
        String tera = a0.optString("canTerastallize", "");
        if (!tera.isEmpty() && !tera.equals("false")) { gimmickCmd = "terastallize"; gimmickLabel = "Terastallize · " + tera; }
        else if (a0.optBoolean("canMegaEvo")) { gimmickCmd = "mega"; gimmickLabel = "Mega Evolve"; }
        else if (a0.optBoolean("canDynamax")) { gimmickCmd = "dynamax"; gimmickLabel = "Dynamax"; }
        if (gimmickCmd != null && !anyGimmickPicked()) {
            int col = gimmickCmd.equals("terastallize") ? Dex.typeColor(tera) : 0xFF9B59D0;
            TextView gb = Views.button(this, (gimmick ? "✓ " : "") + gimmickLabel, gimmick ? Views.darken(col, 0.8f) : C_PANEL, v -> { gimmick = !gimmick; refresh(); });
            gb.setMinHeight(dp(36));
            gb.setTextSize(15);
            if (!gimmick) gb.setTextColor(col);
            controls.addView(gb, Views.full(36, 6));
        }
        final String gSuffix = gimmick && gimmickCmd != null && !anyGimmickPicked() ? " " + gimmickCmd : "";

        JSONArray moves = a0.optJSONArray("moves");
        int h = battle.activeCount > 1 ? 52 : 56;
        if (moves != null) for (int i = 0; i < moves.length(); i++) {
            JSONObject mv = moves.optJSONObject(i);
            int idx = i;
            View b = moveButton(mv, v -> onMove(slot, idx, mv, gSuffix));
            controls.addView(b, Views.full(h, 6));
        }
    }

    private void slotHeader(String text, boolean canBack) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = Views.text(this, text, 15, C_TEXT, true);
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(t, Views.weight(1));
        if (canBack) {
            TextView back = Views.button(this, "‹ Back", C_BTN, v -> undoPick());
            back.setTextSize(13);
            back.setMinHeight(dp(32));
            row.addView(back, new LinearLayout.LayoutParams(dp(84), dp(32)));
        }
        controls.addView(row, Views.full(34, 2));
    }

    // ---- targeting (doubles) ----
    private static final class Target { String label; int loc; boolean foe; }

    private List<Target> targetsFor(String type, int slot) {
        List<Target> out = new ArrayList<>();
        int n = battle.activeCount;
        boolean foes = type.equals("normal") || type.equals("any") || type.equals("adjacentFoe");
        boolean ally = type.equals("normal") || type.equals("any") || type.equals("adjacentAlly") || type.equals("adjacentAllyOrSelf");
        boolean self = type.equals("adjacentAllyOrSelf");
        if (foes) for (int j = 0; j < n; j++) {
            Battle.Mon m = battle.foe().active[j];
            if (m == null || m.fainted) continue;
            Target t = new Target();
            t.loc = j + 1;
            t.foe = true;
            t.label = m.name;
            out.add(t);
        }
        for (int k = 0; k < n; k++) {
            if (k == slot ? !self : !ally) continue;
            Battle.Mon m = battle.mine().active[k];
            if (m == null || m.fainted) continue;
            Target t = new Target();
            t.loc = -(k + 1);
            t.label = (k == slot ? "Self: " : "Ally: ") + m.name;
            out.add(t);
        }
        return out;
    }

    private void onMove(int slot, int idx, JSONObject mv, String gSuffix) {
        String base = "move " + (idx + 1);
        if (battle.activeCount > 1) {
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
                targetMove = idx;
                pendingSuffix = gSuffix;
                refresh();
                return;
            }
        }
        addPick(base + gSuffix);
    }

    private String pendingSuffix = "";
    private Runnable teamInfoUpd;

    private void renderTargets(JSONObject a0, int slot, JSONArray mons) {
        JSONObject mv = a0.optJSONArray("moves").optJSONObject(targetMove);
        prompt(mv.optString("move") + " → target?");
        int moveNo = targetMove + 1;
        Dex.Move d = Dex.move(mv.optString("id"));
        for (Target t : targetsFor(mv.optString("target", "normal"), slot)) {
            String label = t.foe ? "Foe · " + t.label : t.label;
            if (t.foe && d != null && d.cat != '-') {
                Battle.Mon m = battle.foe().active[t.loc - 1];
                float e = Dex.effectiveness(d.type, m == null ? null : m.types());
                if (e != 1f) label += "   " + effText(e);
            }
            TextView b = Views.button(this, label, t.foe ? Views.darken(C_RED, 0.75f) : C_BTN,
                    v -> addPick("move " + moveNo + " " + t.loc + pendingSuffix));
            controls.addView(b, Views.full(58, 6));
        }
        controls.addView(Views.button(this, "Cancel", C_PANEL, v -> { targetMove = -1; refresh(); }), Views.full(46, 8));
    }

    private static String effText(float e) {
        return e == 0 ? "No effect" : e >= 4 ? "4×" : e >= 2 ? "2×" : e <= 0.25f ? "¼×" : "½×";
    }

    // ---- team preview ----
    private void renderTeamPreview(JSONObject req, JSONArray mons) {
        if (mons == null) return;
        int total = mons.length();
        int pick = req.optInt("maxChosenTeamSize", 0);
        if (pick <= 0 || pick > total) pick = 0;
        if (pick == 0) {
            prompt("Choose your lead");
            for (int i = 0; i < total; i++) {
                int idx = i + 1;
                controls.addView(monButton(mons.optJSONObject(i), "", v -> sendChoice("team " + idx)), Views.full(50, 6));
            }
            return;
        }
        int need = pick;
        prompt("Pick " + need + " in order — first " + battle.activeCount + " lead  (" + previewOrder.size() + "/" + need + ")");
        for (int i = 0; i < total; i++) {
            int idx = i + 1;
            int pos = previewOrder.indexOf(idx);
            String tag = pos < 0 ? "" : (pos + 1) + (pos < battle.activeCount ? " · lead" : "");
            View b = monButton(mons.optJSONObject(i), tag, v -> {
                if (previewOrder.contains(idx)) previewOrder.remove(Integer.valueOf(idx));
                else if (previewOrder.size() < need) previewOrder.add(idx);
                if (previewOrder.size() == need) {
                    StringBuilder s = new StringBuilder();
                    for (int k : previewOrder) s.append(k);
                    // append the rest so the server gets a full order
                    for (int k = 1; k <= total; k++) if (!previewOrder.contains(k)) s.append(k);
                    sendChoice("team " + s);
                } else refresh();
            });
            if (pos >= 0) b.setBackground(Views.ripple(Views.darken(C_ACCENT, 0.7f), 12));
            controls.addView(b, Views.full(50, 6));
        }
    }

    private void prompt(String s) {
        TextView t = Views.text(this, s, 16, C_TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(8), 0, dp(4));
        controls.addView(t, Views.full(-1, 0));
    }

    private void addSwitches(JSONArray mons) {
        if (mons == null) return;
        List<Integer> taken = pickedSwitches();
        for (int i = 0; i < mons.length(); i++) {
            JSONObject p = mons.optJSONObject(i);
            if (p.optBoolean("active")) continue; // can't switch to an active mon
            int idx = i + 1;
            if (taken.contains(idx)) continue;
            View b = monButton(p, "", v -> addPick("switch " + idx));
            Views.enable(b, !fainted(p));
            controls.addView(b, Views.full(50, 6));
        }
    }

    private View moveButton(JSONObject mv, View.OnClickListener l) {
        String id = mv.optString("id"), name = mv.optString("move");
        Dex.Move d = Dex.move(id);
        String type = d == null ? null : d.type;
        int base = type == null ? C_BTN : Views.darken(Dex.typeColor(type), 0.62f);

        LinearLayout b = new LinearLayout(this);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(dp(14), 0, dp(14), 0);
        b.setBackground(Views.ripple(base, 12));
        b.setClickable(true);
        b.setOnClickListener(l);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView n = Views.text(this, name, 18, Color.WHITE, true);
        n.setSingleLine();
        left.addView(n);
        if (d != null) {
            String cat = d.cat == 'P' ? "Physical" : d.cat == 'S' ? "Special" : "Status";
            String sub = type + " · " + cat + (d.bp > 0 ? " · " + d.bp : "") + (d.acc.equals("-") ? "" : " · " + d.acc + "%");
            if (battle.activeCount > 1 && isSpread(mv.optString("target"))) sub += " · spread";
            TextView s = Views.text(this, sub, 12, 0xD9FFFFFF, false);
            s.setPadding(0, dp(3), 0, 0);
            left.addView(s);
        }
        b.addView(left, wrapWeight());

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.END);
        if (d != null && d.cat != '-') {
            // one tag per live foe (left / right in doubles)
            StringBuilder et = new StringBuilder();
            float best = -1;
            boolean any = false;
            for (int j = 0; j < battle.activeCount; j++) {
                Battle.Mon f = battle.foe().active[j];
                if (f == null || f.fainted) continue;
                float e = Dex.effectiveness(type, f.types());
                if (et.length() > 0) et.append(" | ");
                et.append(e == 1f ? "1×" : effText(e));
                if (e != 1f) any = true;
                best = Math.max(best, e);
            }
            if (any) {
                TextView ev = Views.text(this, et.toString(), 15, best > 1 ? 0xFF7CFF9B : 0xFFFFB0A8, true);
                ev.setGravity(Gravity.END);
                right.addView(ev);
            }
        }
        if (mv.has("maxpp")) {
            TextView pp = Views.text(this, mv.optInt("pp") + "/" + mv.optInt("maxpp"), 12, 0xD9FFFFFF, false);
            pp.setGravity(Gravity.END);
            pp.setPadding(0, dp(3), 0, 0);
            right.addView(pp);
        }
        b.addView(right, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        Object dis = mv.opt("disabled");
        boolean disabled = Boolean.TRUE.equals(dis) || (dis instanceof String && !((String) dis).isEmpty())
                || (mv.has("maxpp") && mv.optInt("pp") <= 0);
        Views.enable(b, !disabled);
        return b;
    }

    private static boolean isSpread(String t) {
        return t.equals("allAdjacent") || t.equals("allAdjacentFoes");
    }

    private View monButton(JSONObject p, String tag, View.OnClickListener l) {
        String ident = Battle.identName(p.optString("ident"));
        Battle.Mon tmp = new Battle.Mon();
        Battle.applyCondition(tmp, p.optString("condition"));
        String species = p.optString("details").split(",")[0];

        LinearLayout b = new LinearLayout(this);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(dp(14), 0, dp(14), 0);
        b.setBackground(Views.ripple(C_BTN, 12));
        b.setClickable(true);
        b.setOnClickListener(l);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView n = Views.text(this, (tag.isEmpty() ? "" : tag + "   ") + ident, 17, Color.WHITE, true);
        left.addView(n);
        Dex.Species sp = Dex.species(species);
        String item = p.optString("item", "");
        if (!item.isEmpty()) item = Dex.itemName(item);
        String sub = (sp != null ? TextUtils.join(" / ", sp.types) : "") + (item.isEmpty() ? "" : " · " + item);
        if (!sub.isEmpty()) {
            TextView t = Views.text(this, sub, 12, C_DIM, false);
            t.setPadding(0, dp(3), 0, 0);
            left.addView(t);
        }
        b.addView(left, wrapWeight());

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        String hpTxt = tmp.fainted ? "Fainted" : Math.round(tmp.frac() * 100) + "%" + (tmp.status.isEmpty() ? "" : "  " + tmp.status.toUpperCase());
        TextView hp = Views.text(this, hpTxt, 14, tmp.status.isEmpty() ? C_TEXT : Battle.statusColor(tmp.status), true);
        hp.setGravity(Gravity.END);
        right.addView(hp);
        Views.HpBar bar = new Views.HpBar(this);
        bar.set(tmp.frac());
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(80), dp(6));
        bp.topMargin = dp(5);
        right.addView(bar, bp);
        b.addView(right, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return b;
    }

    // ================= log =================
    private void styleLine(SpannableStringBuilder sb, String text, int kind) {
        int s = sb.length();
        int f = 0;
        while (f < text.length() && (text.charAt(f) == ' ' || text.charAt(f) == '[')) f++;
        if (f < text.length() && kind != Battle.K_CHAT && Character.isLowerCase(text.charAt(f)))
            text = text.substring(0, f) + Character.toUpperCase(text.charAt(f)) + text.substring(f + 1);
        if (kind == Battle.K_TURN && s > 0) sb.append('\n');
        int st = sb.length();
        sb.append(text).append('\n');
        int e = sb.length() - 1;
        switch (kind) {
            case Battle.K_TURN:
                sb.setSpan(new StyleSpan(Typeface.BOLD), st, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new ForegroundColorSpan(0xFF7FA8FF), st, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new RelativeSizeSpan(1.08f), st, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                break;
            case Battle.K_MINOR:
                sb.setSpan(new ForegroundColorSpan(C_DIM), st, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                break;
            case Battle.K_BIG:
                sb.setSpan(new StyleSpan(Typeface.BOLD), st, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                break;
            case Battle.K_ERR:
                sb.setSpan(new ForegroundColorSpan(0xFFFF7A70), st, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                break;
            case Battle.K_CHAT: {
                int c = text.indexOf(':');
                if (c > 0) {
                    sb.setSpan(new ForegroundColorSpan(0xFFF2C230), st, st + c, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    sb.setSpan(new StyleSpan(Typeface.BOLD), st, st + c, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                break;
            }
            default: break;
        }
    }

    private void addLog(String text, int kind) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        styleLine(sb, text, kind);
        appendLog(sb);
    }

    private void appendLog(CharSequence chunk) {
        if (logView == null) return;
        Editable ed = (Editable) logView.getText();
        ed.append(chunk);
        if (ed.length() > 60000) ed.delete(0, ed.length() - 40000);
        logView.requestLayout(); // a TextView doesn't always re-measure after an Editable append
        if (logStick) {
            // Pin after the text view has re-measured (it may append from an async callback).
            Runnable pin = () -> { if (logStick) logScroll.scrollTo(0, Math.max(0, logView.getHeight() - logScroll.getHeight())); };
            logView.post(pin);
            logView.postDelayed(pin, 60);
        }
    }

    private void clearLog() {
        if (logView != null) ((Editable) logView.getText()).clear();
    }
}
