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
    private static final int OV_NONE = 0, OV_FORMATS = 1, OV_PICK = 2; // Options, and its Formats page
    private final java.util.Set<String> openSections = new java.util.HashSet<>(); // expanded format categories
    private int overlay = OV_NONE;
    private boolean doublesOnly = true;

    // home screens (Showdown Advance's window stack); M_LOG shows the chat/log full height
    private static final int M_HOME = 0, M_TEAMS = 1, M_EDIT = 2, M_ACCOUNT = 3, M_CARD = 4, M_LOG = 5, M_REPLAYS = 6, M_SET = 7;
    private static final int REQ_REPLAY_FOLDER = 42;
    private int homeMode = M_HOME, builtMode = -1;
    private boolean builtNamed;
    private LinearLayout homeCol, topBar, editIcons;
    /** The editors' app bar (as in ChampsDex): pinned above the page, so Save is always in reach. */
    private LinearLayout pinBar;
    private ScrollView homeScroll;
    private TextView searchTimer;
    private EditText teamNameIn;
    private TextView doneBtn;
    private String searchingFmt;
    private long searchStart;
    private int editIndex = -1;
    /** Team editor state: the team's name while editing, the set open in the set editor, stats as SP or EVs. */
    private String editName = "";
    private SetEditor setEditor;
    private boolean editSp = true;
    private Runnable modeUpd;
    private boolean pickingTeam; // Teams opened from the home screen's "Change": choosing one goes straight back

    // views
    private LinearLayout root, home, battleView, controls, chatRow;
    private LinearLayout singleField, doubleField, previewField, previewGrid, overlayBox, overlayList, fieldBox;
    private Scene scene; // Showdown's animated battle scene (null until warmed / if disabled)
    private final List<String> battleRaw = new ArrayList<>(); // current battle's protocol, for replaying into the scene
    private ScrollView overlayScroll;
    private TextView status, topBtn, loginInfo, fieldInfo, overlayTitle;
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
        Icons.init(this);
        try { // the team's icons, ready before home is first drawn
            java.util.List<String> sp = new java.util.ArrayList<>();
            Teams.T t = Teams.current(prefs);
            if (t != null) for (Team.Set st : t.sets()) sp.add(st.species);
            Icons.preload(sp);
        } catch (Exception ignored) { }
        Ratings.init(prefs);
        Emerald.apply(prefs.getBoolean("dark", true));
        Battle.hideOwnNicks = prefs.getBoolean("ignoreNicks", false);
        Battle.hideFoeNicks = Battle.hideOwnNicks || prefs.getBoolean("ignoreOpp", false);
        Formats.ensure(prefs);
        if (Build.VERSION.SDK_INT >= 28) {
            android.view.WindowManager.LayoutParams wl = getWindow().getAttributes();
            wl.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= 30
                    ? android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    : android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(wl);
        }
        buildUi();
        setContentView(root);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        showSystemBars();
        Dex.loadAsync(this, () -> main.post(this::refresh));
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::onBack);
        }
        refresh();
        main.postDelayed(tick, 1000);
        Looper.myQueue().addIdleHandler(() -> { main.postDelayed(this::warmScene, 250); return false; });
    }

    private boolean animOn() { return prefs.getBoolean("anim", true); }
    private boolean opt(String key, boolean def) { return prefs.getBoolean(key, def); }

    /** Re-colour the long-lived menu views after the theme changes; screens rebuild on refresh. */
    private void applyTheme(boolean dark) {
        Emerald.apply(dark);
        home.setBackgroundColor(Emerald.BG);
        pinBar.setBackgroundColor(Emerald.BG);
        overlayBox.setBackgroundColor(Emerald.BG);
        overlayTitle.setTextColor(Emerald.dark ? Emerald.TTL : Emerald.NAVY);
        loginInfo.setTextColor(Emerald.ERR);
        doneBtn.setBackground(Emerald.button(Emerald.WIN));
        doneBtn.setTextColor(Emerald.TTL);
        for (EditText e : new EditText[]{nameIn, passIn, overlaySearch, teamIn}) {
            e.setBackground(Emerald.field());
            e.setTextColor(Emerald.TTL);
            e.setHintTextColor(Emerald.HINT);
        }
        int pad = dp(12);
        teamIn.setPadding(dp(10), dp(10), dp(10), dp(10));
        for (EditText e : new EditText[]{nameIn, passIn, overlaySearch}) e.setPadding(pad, 0, pad, 0);
        builtMode = -1;
        refresh();
    }

    // ---- updates (Updater: the GitHub "latest" release) ----
    private Updater.Info update;
    private String updateStatus;
    private long lastUpdateCheck;
    private boolean updating;

    private void checkForUpdate(boolean manual) {
        lastUpdateCheck = System.currentTimeMillis();
        if (manual) { updateStatus = "Checking…"; builtMode = -1; refresh(); if (overlay != OV_NONE) renderFormatList(); }
        Updater.check(this, info -> {
            if (destroyed) return;
            update = info;
            if (manual) updateStatus = info == null ? "You have the latest version." : null;
            builtMode = -1;
            refresh();
            if (overlay != OV_NONE) renderFormatList();
        });
    }

    private void installUpdate() {
        if (update == null || updating) return;
        updating = true;
        Updater.install(this, update, msg -> {
            updateStatus = msg;
            if (!msg.startsWith("Downloading") && !msg.startsWith("Installing")) updating = false;
            builtMode = -1;
            refresh();
            if (overlay != OV_NONE) renderFormatList();
        });
    }

    /** The update window (home and Options): version, progress, tap to install. */
    private View updateWindow() {
        LinearLayout w = Emerald.hrow(this);
        w.setBackground(Emerald.button(Emerald.ACCENT));
        w.setPadding(dp(16), dp(10), dp(16), dp(10));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = Views.text(this, "Update to " + update.version, 16, Color.WHITE, true);
        col.addView(t);
        TextView d = Views.text(this, updateStatus != null && (updating || !updateStatus.startsWith("You"))
                ? updateStatus : "Tap to download and install", 13, 0xDDFFFFFF, false);
        col.addView(d, Views.full(-1, 2));
        w.addView(col, textWeight());
        w.setClickable(true);
        w.setOnClickListener(v -> installUpdate());
        return w;
    }

    private String appVersion() {
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return pi.versionName + " (" + pi.getLongVersionCode() + ")";
        } catch (Exception e) { return "?"; }
    }

    private void sendSceneOpts() {
        Battle.hideOwnNicks = opt("ignoreNicks", false);
        Battle.hideFoeNicks = opt("ignoreNicks", false) || opt("ignoreOpp", false);
        if (battle != null) refresh();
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
        if (battle == null && homeMode != M_HOME) {
            go(homeMode == M_SET ? M_EDIT : homeMode == M_EDIT ? M_TEAMS : homeMode == M_CARD || homeMode == M_REPLAYS ? M_ACCOUNT : M_HOME);
            return;
        }
        moveTaskToBack(true); // keep the socket alive
    }

    /** Status and navigation bars stay visible; their colour and icons follow the screen (applyBars). */
    @SuppressWarnings("deprecation")
    private void showSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            android.view.WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) c.show(WindowInsets.Type.systemBars());
        } else {
            getWindow().getDecorView().setSystemUiVisibility(barLight ? lightFlags() : 0);
        }
    }

    private int barColor;
    private boolean barLight;

    @SuppressWarnings("deprecation")
    private static int lightFlags() {
        return View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
    }

    /** Paint the strips behind the status and navigation bars in the screen's colour, with icons that read on it. */
    @SuppressWarnings("deprecation")
    private void applyBars(int color) {
        if (color == barColor) return;
        barColor = color;
        barLight = Color.luminance(color) > 0.5f;
        root.setBackgroundColor(color);
        getWindow().setStatusBarColor(color);
        getWindow().setNavigationBarColor(color);
        if (Build.VERSION.SDK_INT >= 30) {
            android.view.WindowInsetsController c = getWindow().getInsetsController();
            int both = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            if (c != null) c.setSystemBarsAppearance(barLight ? both : 0, both);
        } else {
            getWindow().getDecorView().setSystemUiVisibility(barLight ? lightFlags() : 0);
        }
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) showSystemBars();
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
        showSystemBars();
        if (scene != null) { scene.onResume(); scene.catchUp(); }
        if (ws == null || ws.isClosed()) main.post(this::reconnectIfNeeded);
        if (opt("autoUpdate", true) && !updating && System.currentTimeMillis() - lastUpdateCheck > 3600_000L) checkForUpdate(false);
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
        connect(); // the connection dot shows this; no chat line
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
            searchingFmt = null;
            refresh();
            main.postDelayed(this::reconnectIfNeeded, reconnectDelay);
            reconnectDelay = Math.min(reconnectDelay * 2, 15000);
        });
    }

    private void send(String msg) {
        WebSocket w = ws;
        sendQ.execute(() -> {
            try { w.send(msg); } catch (IOException e) { main.post(() -> notice("Not connected yet. The dot turns green when it is.")); }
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
            fetchRatings();
            refresh();
        } else if (line.startsWith("|updatesearch|")) {
            try {
                JSONObject o = new JSONObject(line.substring(14));
                JSONArray s = o.optJSONArray("searching");
                searching = s != null && s.length() > 0;
                String f = searching ? s.optString(0, lastFormat) : null;
                if (f != null && !f.equals(searchingFmt)) searchStart = System.currentTimeMillis();
                searchingFmt = f;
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
            String msg = Battle.stripHtml(line.substring(7).replaceFirst("^\\|html\\|", "").replace("||", "\n")).trim();
            java.util.regex.Matcher link = java.util.regex.Pattern.compile("https?://replay\\S+").matcher(msg);
            if (link.find()) { // uploaded replay: quietly noted in the log, no popup or clipboard
                addLog("Replay uploaded: " + link.group(), Battle.K_MINOR);
                return;
            }
            addLog(msg, Battle.K_ERR);
            notice(msg);
        } else if (line.startsWith("|nametaken|")) {
            String[] a = line.substring(11).split("\\|", 2);
            String msg = a.length > 1 ? a[1] : "Name unavailable";
            loginInfo.setText(msg);
            addLog(msg, Battle.K_ERR);
            notice(msg);
            pendingSearch = null;
        } else if (line.startsWith("|pm|")) {
            String[] a = line.substring(4).split("\\|", 3);
            if (a.length == 3) onPm(stripRank(a[0]), stripRank(a[1]), a[2]);
        } else if (line.startsWith("|raw|") || line.startsWith("|html|")) {
            addLog(Battle.stripHtml(line.substring(line.indexOf('|', 1) + 1)), Battle.K_MINOR);
        } else if (line.startsWith("|error|")) {
            addLog(line.substring(7), Battle.K_ERR);
            notice(line.substring(7));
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
            if (!Login.toId(from).equals(Login.toId(username))) notice("Message from " + from + ": " + msg);
        }
    }

    private void onBattleMessage(String room, String[] lines, int start) {
        boolean init = false;
        for (int i = start; i < lines.length && i < start + 3; i++) if (lines[i].startsWith("|init|")) init = true;
        boolean deinit = lines.length > start && lines[start].startsWith("|deinit");
        if ((battle == null || !battle.room.equals(room)) && (deinit || (!init && battle == null))) return; // a room we already left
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
        for (int i = start; i < lines.length; i++) battleRaw.add(lines[i]); // before saving: the |win| line is in this chunk
        afterBattleUpdate(wasEnded, hadRequest, prevRqid);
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
            main.postDelayed(this::fetchRatings, 4000);
            if (opt("replayUpload", false)) send(b.room + "|/savereplay");
            if (opt("replaySave", false)) saveReplay(b);
            if (!resumed && opt("notify", false)) Notify.show(this, "Battle over", b.winner == null ? "Tie" : shownName(b.winner) + " won");
            if (opt("findAgain", false)) {
                String f = b.formatId();
                main.postDelayed(() -> { if (battle == b && !searching) search(f); }, 1500);
            }
        }
    }

    // ================= login =================
    /** False once a login fails or the user signs out: stop showing the remembered name. */
    private boolean rememberedOk = true;

    /**
     * The name to show: the signed-in name, or (while the automatic sign-in on startup is still under way)
     * the name from the last session, so home looks loaded at once instead of "-----" then the name.
     */
    private String homeName() {
        if (named) return username;
        String n = prefs.getString("name", null);
        return rememberedOk && n != null && !n.isEmpty() ? n : null;
    }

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
            rememberedOk = false;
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
    /** Sends /utm for a format: the team in use, or none if the format brings its own. */
    private boolean useTeamFor(String fmt) {
        if (!Formats.needsTeam(fmt)) { send("|/utm null"); return true; }
        Teams.T t = Teams.current(prefs);
        List<Team.Set> sets = t == null ? new ArrayList<>() : t.sets();
        if (sets.isEmpty()) {
            notice(Formats.name(fmt) + " needs a team. Add one here, then tap the format again.");
            go(M_TEAMS);
            return false;
        }
        send("|/utm " + Team.toJson(sets));
        return true;
    }

    private void search(String fmt) {
        lastFormat = fmt;
        if (!named) {
            if (challstr == null) { notice("Still connecting. The dot turns green when it's ready."); return; }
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
        searchingFmt = fmt;
        searchStart = System.currentTimeMillis();
        refresh();
    }

    /** Challenge a player by name; the format defaults to the one given, else your first home format. */
    private void challengeDialog(String fmt) {
        if (!named) { notice("Pick a name first (Sign in), then challenge."); return; }
        List<String> fmts = Formats.home(prefs);
        if (fmt != null && !fmts.contains(fmt)) fmts.add(0, fmt);
        if (fmts.isEmpty()) { notice("Choose formats in Options first."); return; }
        EditText who = field("Username to challenge", false);
        android.widget.RadioGroup rg = new android.widget.RadioGroup(this);
        for (int i = 0; i < fmts.size(); i++) {
            android.widget.RadioButton rb = new android.widget.RadioButton(this);
            rb.setText(Formats.name(fmts.get(i)));
            rb.setId(1000 + i);
            rb.setTextSize(15);
            rg.addView(rb);
        }
        rg.check(1000 + Math.max(0, fmt == null ? 0 : fmts.indexOf(fmt)));
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(20), dp(8), dp(20), 0);
        wrap.addView(who, Views.full(48, 0));
        wrap.addView(rg, Views.full(-1, 8));
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("Challenge")
                .setView(wrap)
                .setPositiveButton("Challenge", (d, w) -> {
                    String u = who.getText().toString().trim();
                    String f = fmts.get(Math.max(0, rg.getCheckedRadioButtonId() - 1000));
                    if (u.isEmpty() || !useTeamFor(f)) return;
                    lastFormat = f;
                    send("|/challenge " + u + ", " + f);
                    notice("Challenged " + u + " to " + Formats.name(f) + ".");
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
        homeMode = M_HOME;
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

    private void toast(String s) {
        if (battle == null) notice(s); else Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    /** Notices (errors, PMs, search cancelled) show as a toast; repeats within a few seconds are dropped. */
    private String lastNotice;
    private long lastNoticeAt;

    private void notice(String s) {
        if (s == null || s.trim().isEmpty()) return;
        long now = System.currentTimeMillis();
        if (s.equals(lastNotice) && now - lastNoticeAt < 4000) return;
        lastNotice = s;
        lastNoticeAt = now;
        Toast.makeText(this, s, s.length() > 60 ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
    }

    /** Writes the finished battle as a Showdown replay file (off the main thread). */
    private void saveReplay(Battle b) {
        String html = ReplayFiles.html(b, new ArrayList<>(battleRaw));
        String name = ReplayFiles.fileName(b);
        new Thread(() -> {
            String err = null; // saved quietly; only a failure is worth a message
            try { ReplayFiles.save(this, prefs, name, html); }
            catch (Exception e) { err = "Couldn't save the replay: " + e.getMessage(); }
            String m = err;
            main.post(() -> { if (m != null) notice(m); if (homeMode == M_REPLAYS) { builtMode = -1; refresh(); } });
        }, "replay-save").start();
    }

    private void pickReplayFolder() {
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION | android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | android.content.Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { startActivityForResult(i, REQ_REPLAY_FOLDER); }
        catch (Exception e) { notice("No folder picker on this phone."); }
    }

    @Override protected void onActivityResult(int req, int res, android.content.Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_REPLAY_FOLDER || res != RESULT_OK || data == null || data.getData() == null) return;
        android.net.Uri tree = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(tree,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION | android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (Exception ignored) { }
        prefs.edit().putString("replayTree", tree.toString()).apply();
        if (overlay != OV_NONE) renderFormatList();
        builtMode = -1;
        refresh();
    }

    private void fetchRatings() {
        if (!named || !DEFAULT_SERVER.equals(prefs.getString("server", DEFAULT_SERVER))) return;
        Ratings.fetch(Login.toId(username), this::refresh);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (destroyed) return;
            if (searching) {
                if (searchTimer != null) searchTimer.setText(elapsed());
            }
            main.postDelayed(this, 1000);
        }
    };

    private String elapsed() {
        long sec = Math.max(0, (System.currentTimeMillis() - searchStart) / 1000);
        return (sec / 60) + ":" + (sec % 60 < 10 ? "0" : "") + (sec % 60);
    }

    // ================= UI construction =================
    private void buildUi() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_BG);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v, ins) -> {
                // No cutout padding: the app draws right up to the top edge, around the camera hole.
                Insets i = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            });
        }

        // --- top bar ---
        LinearLayout top = new LinearLayout(this);
        topBar = top;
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
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0);
        hl.weight = 1;
        root.addView(home, hl);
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
        home.setBackgroundColor(Emerald.BG);
        homeScroll = new ScrollView(this);
        homeScroll.setFillViewport(true);
        homeCol = new LinearLayout(this);
        homeCol.setOrientation(LinearLayout.VERTICAL);
        homeCol.setPadding(dp(14), dp(14), dp(14), dp(10));
        homeScroll.addView(homeCol);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0);
        sl.weight = 1;
        pinBar = new LinearLayout(this);
        pinBar.setOrientation(LinearLayout.VERTICAL);
        pinBar.setBackgroundColor(Emerald.BG);
        pinBar.setPadding(dp(14), dp(10), dp(14), dp(8));
        pinBar.setVisibility(View.GONE);
        home.addView(pinBar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        // A shadow under the bar once the page scrolls beneath it
        homeScroll.setOnScrollChangeListener((v, x, y, ox, oy) -> pinBar.setElevation(y > 0 ? dp(6) : 0));
        home.addView(homeScroll, sl);

        // sign-in widgets live on the Account page; kept as fields so typing survives refreshes
        nameIn = field("Username", false);
        passIn = field("Password (optional)", true);
        nameIn.setText(prefs.getString("name", ""));
        loginInfo = Views.text(this, "", 13, Emerald.ERR, false);
    }

    private EditText field(String hint, boolean password) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(Emerald.HINT);
        e.setTextColor(Emerald.TTL);
        e.setTextSize(15);
        e.setSingleLine();
        e.setBackground(Emerald.field());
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
        overlayBox.setPadding(dp(14), dp(12), dp(14), dp(8));
        overlayBox.setBackgroundColor(Emerald.BG);
        overlayBox.setVisibility(View.GONE);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        overlayTitle = Views.text(this, "", 22, Emerald.dark ? Emerald.TTL : Emerald.NAVY, true);
        head.addView(overlayTitle, Views.weight(1));
        TextView done = winButton("Done", v -> closeOverlay());
        doneBtn = done;
        done.setGravity(Gravity.CENTER);
        done.setMinHeight(dp(40));
        head.addView(done, new LinearLayout.LayoutParams(dp(96), dp(40)));
        overlayBox.addView(head, Views.full(44, 0));

        overlaySearch = field("Search formats", false);
        overlaySearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { if (overlay == OV_PICK) renderFormatList(); }
        });
        overlayBox.addView(overlaySearch, Views.full(44, 6));

        teamIn = new EditText(this);
        teamIn.setTextColor(Emerald.TTL);
        teamIn.setHintTextColor(Emerald.HINT);
        teamIn.setHint("Paste your team here (Showdown export format):\n\nIncineroar @ Sitrus Berry\nAbility: Intimidate\nLevel: 50\nTera Type: Grass\nEVs: 252 HP / 4 Atk / 252 SpD\nCareful Nature\n- Fake Out\n- Knock Off\n- Parting Shot\n- Flare Blitz\n\n…");
        teamIn.setTextSize(13);
        teamIn.setTypeface(Typeface.MONOSPACE);
        teamIn.setGravity(Gravity.TOP | Gravity.START);
        teamIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        teamIn.setHorizontallyScrolling(false);
        teamIn.setBackground(Emerald.field());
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
        overlaySearch.setVisibility(View.GONE);
        overlayScroll.scrollTo(0, 0);
        refresh();
    }

    /** The home-screen format picker, its own page under Options (categories start collapsed). */
    private void openFormatPicker() {
        overlay = OV_PICK;
        overlayTitle.setText("Formats");
        overlaySearch.setVisibility(View.VISIBLE);
        overlaySearch.setText("");
        openSections.clear();
        overlayScroll.scrollTo(0, 0);
        refresh();
    }

    private void closeOverlay() {
        if (overlay == OV_PICK) { hideKeyboard(); openFormats(); return; } // Done/back: up to Options
        overlay = OV_NONE;
        logStick = true;
        hideKeyboard();
        refresh();
    }

    private void renderFormatList() {
        overlayList.removeAllViews();
        List<String> sel = Formats.home(prefs);

        if (overlay != OV_PICK) {
            sectionHeader("Home screen");
            overlayList.addView(optionRow("Formats", sel.size() + " on home  ›", null, v -> openFormatPicker()), Views.full(52, 0));
            renderOptions();
            versionFooter();
            return;
        }

        TextView dbl = winButton(doublesOnly ? "Showing: Doubles only (tap for all)" : "Showing: All formats (tap for Doubles only)",
                v -> { doublesOnly = !doublesOnly; renderFormatList(); });
        overlayList.addView(dbl, Views.full(48, 0));

        if (!sel.isEmpty()) {
            sectionHeader("On your home screen, in this order (tap to remove)");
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
                    TextView up = winButton("↑", v -> {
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
            TextView t = Views.text(this, "Format list loads once connected…", 14, Emerald.NAVY, false);
            overlayList.addView(t, Views.full(-1, 14));
            return;
        }
        String q = overlaySearch.getText().toString().trim().toLowerCase();
        // group by category; each category is a header that expands on tap (searching opens matches)
        java.util.LinkedHashMap<String, List<Formats.F>> groups = new java.util.LinkedHashMap<>();
        for (Formats.F f : Formats.list()) {
            if (sel.contains(f.id)) continue;
            if (!f.searchable() && !f.challengeable()) continue;
            if (doublesOnly && !f.doubles()) continue;
            if (!q.isEmpty() && !f.name.toLowerCase().contains(q) && !f.section.toLowerCase().contains(q)) continue;
            List<Formats.F> g = groups.get(f.section);
            if (g == null) { g = new ArrayList<>(); groups.put(f.section, g); }
            g.add(f);
        }
        if (!groups.isEmpty()) sectionHeader(q.isEmpty() ? "Add a format (tap a category)" : "Matches");
        for (java.util.Map.Entry<String, List<Formats.F>> en : groups.entrySet()) {
            String sec = en.getKey();
            boolean open = !q.isEmpty() || openSections.contains(sec);
            TextView head = winButton((open ? "▾  " : "▸  ") + (sec.isEmpty() ? "Other" : sec) + "  (" + en.getValue().size() + ")", v -> {
                if (!openSections.remove(sec)) openSections.add(sec);
                renderFormatList();
            });
            overlayList.addView(head, Views.full(48, 6));
            if (!open) continue;
            for (Formats.F f : en.getValue()) {
                String label = f.name + (f.searchable() ? "" : "  (challenge only)") + (f.needsTeam() ? "" : "  · team provided");
                TextView row = formatRow(label, false, v -> {
                    List<String> s2 = Formats.home(prefs);
                    if (!s2.contains(f.id)) s2.add(f.id);
                    Formats.setHome(prefs, s2);
                    renderFormatList();
                });
                LinearLayout.LayoutParams lp = Views.full(48, 6);
                lp.leftMargin = dp(18);
                overlayList.addView(row, lp);
            }
        }
    }

    /** Showdown Advance's options that apply to this client, as tap-to-cycle rows. */
    private void renderOptions() {
        sectionHeader("Display");
        toggleRow("Theme", "dark", true, "Dark", "Light", () -> applyTheme(opt("dark", true)));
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

        sectionHeader("Replays");
        toggleRow("Save replays", "replaySave", false, "On (after each battle)", "Off", null);
        overlayList.addView(optionRow("Replay folder", ReplayFiles.folderLabel(this, prefs) + "  ›", null, v -> pickReplayFolder()), Views.full(52, 6));
        if (ReplayFiles.tree(prefs) != null)
            overlayList.addView(winButton("Use the app folder instead", v -> {
                prefs.edit().remove("replayTree").apply();
                renderFormatList();
            }), Views.full(48, 6));
        toggleRow("Upload replays", "replayUpload", false, "On (replay.pokemonshowdown.com)", "Off", null);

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

    /** Which build this is (versions and changes: CHANGELOG.md in the repo). */
    private void versionFooter() {
        sectionHeader("About");
        LinearLayout w = Emerald.win(this);
        w.addView(Emerald.title(this, "Showdown Lite " + appVersion(), 15));
        w.addView(Emerald.dim(this, "Changes per version: CHANGELOG.md in the repository", 13), Views.full(-1, 4));
        overlayList.addView(w, Views.full(-1, 6));
        if (update != null) overlayList.addView(updateWindow(), Views.full(-1, 6));
        else overlayList.addView(optionRow("Check for updates", updateStatus != null ? updateStatus : "", null,
                v -> checkForUpdate(true)), Views.full(52, 6));
        toggleRow("Check on start", "autoUpdate", true, "On (once an hour at most)", "Off", null);
    }

    private void toggleRow(String label, String key, boolean def, String on, String off, Runnable after) {
        boolean v = opt(key, def);
        // On/Off settings get a switch; two-way choices (Dark/Light, Show/Hide…) show the current value.
        boolean isSwitch = on.startsWith("On") && off.startsWith("Off");
        overlayList.addView(optionRow(label, isSwitch ? null : (v ? on : off), isSwitch ? v : null, x -> {
            prefs.edit().putBoolean(key, !opt(key, def)).apply();
            if (after != null) after.run();
            renderFormatList();
            refresh();
        }), Views.full(52, 6));
    }

    private void volumeRow(String label, String key) {
        int v = prefs.getInt(key, 0);
        overlayList.addView(optionRow(label, v == 0 ? "Off" : v + "%", null, x -> {
            prefs.edit().putInt(key, (prefs.getInt(key, 0) + 25) % 125).apply();
            sendSceneOpts();
            renderFormatList();
        }), Views.full(52, 6));
    }

    /** A settings row: label on the left; a value (or a switch, when on != null) on the right. */
    private View optionRow(String label, String value, Boolean on, View.OnClickListener l) {
        LinearLayout r = Emerald.hrow(this);
        r.setBackground(Emerald.button(Emerald.BTN));
        r.setPadding(dp(16), 0, dp(14), 0);
        TextView t = Views.text(this, label, 15, Emerald.TTL, true);
        r.addView(t, textWeight());
        if (on != null) {
            r.addView(Emerald.toggle(this, on), new LinearLayout.LayoutParams(dp(38), dp(22)));
        } else if (value != null) {
            TextView v = Views.text(this, value, 14, Emerald.dark ? Emerald.DIM : Emerald.VAL, true);
            v.setGravity(Gravity.END);
            r.addView(v);
        }
        r.setClickable(true);
        r.setFocusable(true);
        r.setOnClickListener(l);
        return r;
    }

    private void sectionHeader(String s) {
        TextView t = Views.text(this, s.toUpperCase(), 12, Emerald.NAVY, true);
        t.setLetterSpacing(0.09f);
        t.setPadding(dp(2), dp(14), 0, dp(2));
        overlayList.addView(t, Views.full(-1, 0));
    }

    private TextView formatRow(String label, boolean selected, View.OnClickListener l) {
        TextView b = winButton(label, l);
        if (selected) b.setTextColor(Emerald.VAL);
        return b;
    }

    /** A one-line window that acts as a button. */
    private TextView winButton(String label, View.OnClickListener l) {
        TextView b = Views.text(this, label, 15, Emerald.TTL, true);
        b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        b.setBackground(Emerald.button(Emerald.BTN));
        b.setPadding(dp(16), dp(6), dp(16), dp(6));
        b.setMinHeight(dp(48));
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnClickListener(l);
        return b;
    }

    // ================= rendering =================
    private void refresh() {
        if (root == null) return;
        boolean ov = overlay != OV_NONE;
        boolean inBattle = battle != null && !ov;
        boolean logMode = !ov && battle == null && homeMode == M_LOG;
        boolean menu = !ov && battle == null && !logMode;
        topBar.setVisibility(inBattle || logMode ? View.VISIBLE : View.GONE);
        home.setVisibility(menu ? View.VISIBLE : View.GONE);
        battleView.setVisibility(inBattle ? View.VISIBLE : View.GONE);
        overlayBox.setVisibility(ov ? View.VISIBLE : View.GONE);
        boolean logWasHidden = logScroll.getVisibility() != View.VISIBLE;
        logScroll.setVisibility(inBattle || logMode ? View.VISIBLE : View.GONE);
        if (logWasHidden && (inBattle || logMode)) {
            // It was hidden while text arrived: re-measure, then show the newest lines.
            logStick = true;
            logView.requestLayout();
            logScroll.post(() -> logScroll.scrollTo(0, Math.max(0, logView.getHeight() - logScroll.getHeight())));
        }
        chatRow.setVisibility(inBattle || logMode ? View.VISIBLE : View.GONE);
        applyBars(inBattle || logMode ? C_PANEL : Emerald.BG);
        refreshStatus();
        if (ov) renderFormatList();
        else if (inBattle) renderBattle();
        else if (menu) renderHome();
    }

    private void refreshStatus() {
        SpannableStringBuilder s = new SpannableStringBuilder("● ");
        s.setSpan(new ForegroundColorSpan(dotColor()), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (!connected) s.append("Connecting…");
        else s.append(username.isEmpty() ? "Showdown Lite" : shownName(username));
        if (battle != null) {
            if (battle.turn > 0) s.append("  ·  Turn ").append(String.valueOf(battle.turn));
            if (!battle.foe().name.isEmpty()) s.append("  ·  vs ").append(battle.foe().name);
        } else if (searching) s.append("  ·  Searching…");
        status.setText(s);
        status.setTextColor(connected ? C_TEXT : C_DIM);

        if (overlay != OV_NONE) {
            topBtn.setVisibility(View.GONE);
        } else if (battle == null && homeMode == M_LOG) {
            topBtn.setVisibility(View.VISIBLE);
            topBtn.setText("Back");
            topBtn.setBackground(Views.ripple(C_BTN, 8));
            topBtn.setOnClickListener(v -> go(M_HOME));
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

    // ================= menu screens (Showdown Advance's window stack) =================
    /** Go to a menu screen with a short fade (Advance: a fade for going somewhere). */
    /** Switch menu screens instantly (no fade: it flashed black between screens). */
    private void go(int mode) {
        hideKeyboard();
        if (mode == M_HOME) pickingTeam = false;
        homeMode = mode;
        refresh();
        homeScroll.scrollTo(0, 0);
    }

    private int dotColor() {
        return !connected ? Emerald.DOT_RED : named ? Emerald.DOT_GREEN : Emerald.DOT_GRAY;
    }

    private String statusLine() {
        if (!connected) return "Offline · reconnecting";
        if (searching) return "Searching" + (searchingFmt == null ? "" : " · " + Formats.name(searchingFmt)) + " · " + elapsed();
        if (!named) return "Connected · not signed in";
        return "Online as " + shownName(username);
    }

    private void renderHome() {
        // Pages with text fields are built once per visit so typing (and the keyboard) survive refreshes.
        boolean keep = (homeMode == M_EDIT || homeMode == M_SET || (homeMode == M_ACCOUNT && builtNamed == named)) && builtMode == homeMode;
        if (!keep) {
            homeCol.removeAllViews();
            pinBar.removeAllViews();
            pinBar.setVisibility(View.GONE);
            pinBar.setElevation(0);
            searchTimer = null;
            switch (homeMode) {
                case M_TEAMS: buildTeams(); break;
                case M_EDIT: buildTeamEdit(); break;
                case M_SET: buildSetEdit(); break;
                case M_ACCOUNT: buildAccount(); break;
                case M_CARD: buildCard(); break;
                case M_REPLAYS: buildReplays(); break;
                default: buildMenu();
            }
            builtMode = homeMode;
            builtNamed = named;
        }
    }

    private void addWin(View v, int topMarginDp) {
        homeCol.addView(v, Views.full(-1, topMarginDp));
    }

    /** A window that opens something: title on the left, a blue value on the right. */
    private View menuWindow(String title, String value, View.OnClickListener l) {
        LinearLayout w = Emerald.hrow(this);
        w.setBackground(Emerald.button(Emerald.BTN));
        w.setPadding(dp(16), 0, dp(16), 0);
        w.setMinimumHeight(dp(54));
        w.addView(Emerald.title(this, title, 17), textWeight());
        if (!value.isEmpty()) {
            TextView v = Emerald.value(this, value, 14);
            v.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            w.addView(v, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        w.setClickable(true);
        w.setOnClickListener(l);
        return w;
    }

    /** Six icon slots spread evenly across the window's width. */
    private LinearLayout iconRow(List<Team.Set> sets, int count) {
        LinearLayout r = Emerald.hrow(this);
        for (int i = 0; i < count; i++) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            Icons.load(iv, i < sets.size() ? sets.get(i).species : null);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(52));
            p.weight = 1;
            r.addView(iv, p);
        }
        return r;
    }

    private void buildMenu() {
        List<String> fmts = Formats.home(prefs);
        Teams.T team = Teams.current(prefs);
        String shown = homeName();
        String me = shown == null ? "" : Login.toId(shown);

        // ---- BATTLE: biggest, first, and the status panel ----
        LinearLayout bw = Emerald.win(this);
        LinearLayout r1 = Emerald.hrow(this);
        r1.addView(Emerald.title(this, "Battle", 24), textWeight());
        int fill = dotColor();
        int rim = fill == Emerald.DOT_GREEN ? Emerald.RIM_GREEN : fill == Emerald.DOT_GRAY ? Emerald.RIM_GRAY : Emerald.RIM_RED;
        View dot = Emerald.dot(this, fill, rim);
        dot.setContentDescription(statusLine());
        r1.addView(dot, new LinearLayout.LayoutParams(dp(14), dp(14)));
        bw.addView(r1, Views.full(34, 0));

        LinearLayout r2 = Emerald.hrow(this);
        TextView pl = Emerald.label(this, "Player");
        r2.addView(pl, new LinearLayout.LayoutParams(dp(84), LinearLayout.LayoutParams.WRAP_CONTENT));
        TextView nm = Emerald.value(this, shown != null ? shownName(shown) : "-----", 16);
        nm.setGravity(Gravity.END);
        r2.addView(nm, textWeight());
        bw.addView(r2, Views.full(28, 2));

        // team in use (one team for every format that needs one)
        LinearLayout tr = new LinearLayout(this);
        tr.setOrientation(LinearLayout.VERTICAL);
        tr.setBackground(Emerald.rowRipple());
        tr.setPadding(dp(4), dp(6), dp(4), dp(6));
        LinearLayout th = Emerald.hrow(this);
        th.addView(Emerald.label(this, "Team"), new LinearLayout.LayoutParams(dp(80), LinearLayout.LayoutParams.WRAP_CONTENT));
        th.addView(Emerald.value(this, team == null ? "None yet" : team.name, 16), textWeight());
        th.addView(Emerald.dim(this, team == null ? "Add" : "Change", 13));
        tr.addView(th, Views.full(-1, 0));
        if (team != null) tr.addView(iconRow(team.sets(), 6), Views.full(52, 4));
        tr.setClickable(true);
        tr.setOnClickListener(v -> { pickingTeam = true; go(M_TEAMS); });
        LinearLayout.LayoutParams tp = Views.full(-1, 4);
        tp.setMargins(-dp(4), dp(4), -dp(4), 0);
        bw.addView(tr, tp);

        // incoming challenges
        if (challengesFrom != null) for (Iterator<String> it = challengesFrom.keys(); it.hasNext(); ) {
            String who = it.next(), fmt = challengesFrom.optString(who);
            TextView t = Emerald.title(this, who + " challenges you · " + Formats.name(fmt), 15);
            bw.addView(t, Views.full(-1, 10));
            LinearLayout row = Emerald.hrow(this);
            row.addView(winButton("Accept", v -> { if (useTeamFor(fmt)) send("|/accept " + who); }), Views.weight(1));
            LinearLayout.LayoutParams rp = Views.weight(1);
            rp.leftMargin = dp(8);
            row.addView(winButton("Decline", v -> send("|/reject " + who)), rp);
            bw.addView(row, Views.full(50, 6));
        }

        View div = new View(this);
        div.setBackgroundColor(Emerald.DIVIDER);
        bw.addView(div, Views.full(2, 10));
        bw.addView(Emerald.label(this, "Find a match"), Views.full(-1, 10));

        if (fmts.isEmpty()) bw.addView(winButton("Choose formats in Options", v -> openFormats()), Views.full(56, 8));
        for (int fi = 0; fi < fmts.size(); fi++) bw.addView(formatButton(fmts.get(fi), team, me, fi == 0), Views.full(-1, 8));

        LinearLayout ch = Emerald.hrow(this);
        ch.setBackground(Emerald.rowRipple());
        ch.setPadding(dp(4), 0, dp(4), 0);
        ch.addView(Emerald.title(this, "Challenge", 16), textWeight());
        ch.addView(Emerald.dim(this, "By name", 13));
        ch.setClickable(true);
        ch.setOnClickListener(v -> challengeDialog(null));
        LinearLayout.LayoutParams cp = Views.full(44, 8);
        cp.setMargins(-dp(4), dp(8), -dp(4), 0);
        bw.addView(ch, cp);
        if (update != null) addWin(updateWindow(), 0);
        addWin(bw, update != null ? 10 : 0);

        // ---- the other choices, equal size ----
        addWin(menuWindow("Teams", "", v -> { pickingTeam = false; go(M_TEAMS); }), 12);
        addWin(menuWindow("Options", "", v -> openFormats()), 12);
        addWin(menuWindow("Account", "", v -> go(M_ACCOUNT)), 12);
        addWin(menuWindow("Chat and log", "", v -> go(M_LOG)), 12);
    }

    /** One format from Options: queues it with exactly what it shows; while searching, cancels. */
    private View formatButton(String id, Teams.T team, String me, boolean first) {
        Formats.F ff = Formats.get(id);
        boolean challengeOnly = ff != null && !ff.searchable();
        boolean needsTeam = Formats.needsTeam(id);
        boolean on = searching && id.equals(searchingFmt);
        Ratings.R r = me.isEmpty() ? null : Ratings.get(me, id);

        LinearLayout b = Emerald.hrow(this);
        boolean dk = Emerald.dark;
        b.setBackground(Emerald.button(on ? Emerald.SEARCHING : dk ? (first ? Emerald.ACCENT : Emerald.BTN) : Emerald.WIN));
        b.setPadding(dp(16), dp(10), dp(16), dp(10));
        b.setMinimumHeight(dp(68));
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView ttl = Emerald.title(this, on ? "Cancel search" : Formats.name(id), 17);
        if (dk) ttl.setTextColor(Emerald.ON_FILL);
        left.addView(ttl, Views.full(-1, 0));
        String sub = on ? Formats.name(id) + " · searching"
                : challengeOnly ? "Challenge a player"
                : !needsTeam ? "Brings its own team"
                : team == null ? "No team yet: tap to add one"
                : "With " + team.name;
        TextView subv = Emerald.dim(this, sub, 13);
        if (dk) subv.setTextColor(0xC8FFFFFF);
        left.addView(subv, Views.full(-1, 3));
        b.addView(left, Views.weight(1));

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.END);
        TextView big = Emerald.value(this, on ? elapsed() : r != null ? String.valueOf(r.elo) : "—", 21);
        big.setGravity(Gravity.END);
        big.setFontFeatureSettings("tnum");
        if (dk) { big.setTextColor(Emerald.ON_FILL); big.setTypeface(Typeface.DEFAULT_BOLD); }
        right.addView(big);
        TextView small = Emerald.label(this, on ? "Waiting" : r != null ? "Elo" : "Unrated");
        small.setTextSize(10);
        small.setGravity(Gravity.END);
        if (dk) small.setTextColor(0xC8FFFFFF);
        right.addView(small);
        b.addView(right, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        if (on) searchTimer = big;

        b.setContentDescription((on ? "Cancel search, " : "Find a match, ") + Formats.name(id) + (r != null ? ", Elo " + r.elo : ""));
        b.setClickable(true);
        b.setOnClickListener(v -> {
            if (on) {
                send("|/cancelsearch");
                searching = false;
                searchingFmt = null;
                refresh();
            } else if (challengeOnly) challengeDialog(id);
            else {
                if (searching) send("|/cancelsearch");
                search(id);
            }
        });
        return b;
    }

    /** The page title window, with the search chip while a search is running. */
    private void pageHeader(String title, String value) { pageHeader(title, value, null); }

    /** The page title window; extra (e.g. the Save button) goes at its right end. */
    private void pageHeader(String title, String value, View extra) {
        LinearLayout h = Emerald.hrow(this);
        h.setBackground(Emerald.window(Emerald.WIN));
        h.setPadding(dp(16), 0, dp(16), 0);
        h.setMinimumHeight(dp(54));
        h.addView(Emerald.title(this, title, 22), textWeight());
        if (searching) {
            TextView chip = Emerald.value(this, "Searching " + elapsed(), 13);
            searchTimer = null;
            h.addView(chip);
            chip.setOnClickListener(v -> go(M_HOME));
        } else if (!value.isEmpty()) h.addView(Emerald.value(this, value, 14));
        if (extra != null) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(40));
            p.leftMargin = dp(10);
            h.addView(extra, p);
        }
        if (homeMode == M_EDIT || homeMode == M_SET) {
            // Editors: the header is an app bar pinned above the scrolling page, with a back arrow.
            TextView back = Views.text(this, "←", 22, Emerald.TTL, true);
            back.setGravity(Gravity.CENTER);
            back.setBackground(Emerald.rowRipple());
            back.setContentDescription("Back");
            back.setOnClickListener(v -> onBack());
            h.addView(back, 0, new LinearLayout.LayoutParams(dp(40), dp(44)));
            h.setPadding(dp(6), 0, dp(12), 0);
            pinBar.removeAllViews();
            pinBar.addView(h, Views.full(-1, 0));
            pinBar.setVisibility(View.VISIBLE);
            return;
        }
        addWin(h, 0);
    }

    private void buildTeams() {
        List<Teams.T> list = Teams.all(prefs);
        int inUse = Teams.inUse(prefs);
        pageHeader("Teams", list.size() + " on this phone");
        List<View> rows = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            Teams.T t = list.get(i);
            int idx = i;
            LinearLayout w = new LinearLayout(this);
            w.setOrientation(LinearLayout.VERTICAL);
            w.setBackground(i == inUse ? Emerald.selected(Emerald.WIN) : Emerald.button(Emerald.WIN));
            w.setPadding(dp(14), dp(10), dp(10), dp(10));
            LinearLayout top = Emerald.hrow(this);
            TextView name = i == inUse ? Emerald.value(this, t.name, 17) : Emerald.title(this, t.name, 17);
            top.addView(name, textWeight());
            if (i == inUse) {
                TextView use = Emerald.label(this, "In use");
                use.setTextColor(Emerald.VAL);
                top.addView(use);
            }
            TextView edit = Views.text(this, "Edit", 14, Emerald.VAL, true);
            edit.setGravity(Gravity.CENTER);
            edit.setPadding(dp(14), 0, dp(8), 0);
            edit.setBackground(Emerald.rowRipple());
            edit.setOnClickListener(v -> {
                startEdit(idx, t.name, t.text);
            });
            top.addView(edit, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(40)));
            w.addView(top, Views.full(40, 0));
            w.addView(iconRow(t.sets(), 6), Views.full(52, 2));
            w.setClickable(true);
            w.setOnClickListener(v -> {
                if (Teams.inUse(prefs) == idx) { if (pickingTeam) go(M_HOME); return; }
                Teams.setInUse(prefs, idx);
                if (searching && searchingFmt != null && Formats.needsTeam(searchingFmt)) {
                    send("|/cancelsearch");
                    searching = false;
                    searchingFmt = null;
                    notice("Search cancelled: the team changed, so it would have used the old one.");
                }
                if (pickingTeam) go(M_HOME); else refresh();
            });
            addWin(w, 12);
            rows.add(w);
        }
        // Hold a team and drag it to reorder; the one in use stays in use.
        DragSort.attach(homeCol, homeScroll, rows, order -> {
            List<Teams.T> l = Teams.all(prefs);
            if (l.size() != order.length) { refresh(); return; }
            int use = Teams.inUse(prefs);
            List<Teams.T> out = new ArrayList<>();
            int newUse = use;
            for (int i = 0; i < order.length; i++) { out.add(l.get(order[i])); if (order[i] == use) newUse = i; }
            Teams.save(prefs, out);
            Teams.setInUse(prefs, newUse);
            builtMode = -1;
            refresh();
        });
        if (list.size() > 1) {
            TextView hint = Views.text(this, "Hold a team and drag to reorder.", 13, Emerald.DIM, false);
            homeCol.addView(hint, Views.full(-1, 8));
        }
        if (list.isEmpty()) {
            TextView t = Views.text(this, "No teams yet. Make one in Showdown's teambuilder, export it, and paste it here.", 15, Emerald.NAVY, false);
            homeCol.addView(t, Views.full(-1, 14));
        }
        LinearLayout row = Emerald.hrow(this);
        row.addView(winButton("New team", v -> startEdit(-1, "", "")), Views.weight(1));
        LinearLayout.LayoutParams rp = Views.weight(1);
        rp.leftMargin = dp(12);
        row.addView(winButton("Paste team", v -> startEdit(-1, "", clipboard())), rp);
        addWin(row, 12);
        homeCol.getChildAt(homeCol.getChildCount() - 1).getLayoutParams().height = dp(54);
        addWin(winButton("Back", v -> go(M_HOME)), 12);
    }

    private String clipboard() {
        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
            CharSequence c = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
            return c == null ? "" : c.toString();
        }
        return "";
    }

    private void startEdit(int idx, String name, String text) {
        editIndex = idx;
        editName = name;
        teamIn.setText(text);
        editSp = Team.looksLikeStatPoints(Team.parse(text));
        go(M_EDIT);
    }

    /** The team page: a card per Pokémon (tap to edit it), the stats mode, and the Showdown text. */
    private void buildTeamEdit() {
        List<Teams.T> list = Teams.all(prefs);
        boolean existing = editIndex >= 0 && editIndex < list.size();
        pageHeader(existing ? "Edit team" : "New team", "", saveIcon());
        LinearLayout w = Emerald.win(this);
        w.addView(Emerald.label(this, "Name"));
        teamNameIn = field("Team name", false);
        teamNameIn.setText(editName);
        teamNameIn.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence x, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence x, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) { editName = e.toString(); }
        });
        w.addView(teamNameIn, Views.full(46, 6));
        addWin(w, 12);

        // Pokémon: one card each, plus Add
        LinearLayout mons = Emerald.win(this);
        addWin(mons, 12);

        // Stat Points vs EVs is read from the text (Team.looksLikeStatPoints), with no control: Champions
        // teams are Stat Points; a classic EV team (a stat over 32 or over 66 in all) still gets the right math.
        modeUpd = null;

        LinearLayout tw = Emerald.win(this);
        tw.addView(Emerald.label(this, "Showdown text"));
        if (teamIn.getParent() != null) ((android.view.ViewGroup) teamIn.getParent()).removeView(teamIn);
        teamIn.setMinLines(10);
        teamIn.setMaxLines(Integer.MAX_VALUE); // grows with the team, so the page scrolls through all of it
        tw.addView(teamIn, Views.full(-1, 6));
        LinearLayout row = Emerald.hrow(this);
        row.addView(winButton("Paste", v -> {
            String t = clipboard();
            editSp = Team.looksLikeStatPoints(Team.parse(t));
            teamIn.setText(t);
            if (modeUpd != null) modeUpd.run();
        }), Views.weight(1));
        LinearLayout.LayoutParams cp = Views.weight(1);
        cp.leftMargin = dp(10);
        row.addView(winButton("Copy", v -> {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("team", teamIn.getText().toString()));
        }), cp);
        LinearLayout.LayoutParams cp2 = Views.weight(1);
        cp2.leftMargin = dp(10);
        row.addView(winButton("Clear", v -> teamIn.setText("")), cp2);
        tw.addView(row, Views.full(50, 12));
        addWin(tw, 12);

        teamInfoUpd = () -> drawMembers(mons);
        teamInfoUpd.run();

        TextView save = winButton("Save team", v -> saveTeam());
        save.setTextSize(18);
        addWin(save, 12);
        if (existing) addWin(winButton("Delete team", v -> new AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
                .setMessage("Delete “" + list.get(editIndex).name + "”?")
                .setPositiveButton("Delete", (d, x) -> {
                    List<Teams.T> l2 = Teams.all(prefs);
                    if (editIndex < l2.size()) l2.remove(editIndex);
                    Teams.save(prefs, l2);
                    int u = Teams.inUse(prefs);
                    if (u >= editIndex && u > 0) Teams.setInUse(prefs, u - 1);
                    go(M_TEAMS);
                })
                .setNegativeButton("Cancel", null).show()), 12);
        addWin(winButton("Back", v -> go(M_TEAMS)), 12);
    }

    /** The team page's Pokémon cards: icon, name, item, ability, moves and final stats; tap to edit. */
    private void drawMembers(LinearLayout box) {
        box.removeAllViews();
        List<Team.Set> sets = Team.parse(teamIn.getText().toString());
        // Text that can't be Stat Points (a stat over 32, or over 66 in all) is EVs.
        if (editSp && !Team.looksLikeStatPoints(sets)) { editSp = false; if (modeUpd != null) modeUpd.run(); }
        box.addView(Emerald.label(this, "Pokémon · " + sets.size() + " of 6 · tap to edit · hold to move"));
        List<View> cards = new ArrayList<>();
        for (int i = 0; i < sets.size(); i++) {
            Team.Set st = sets.get(i);
            int idx = i;
            LinearLayout card = Emerald.hrow(this);
            card.setBackground(Emerald.button(Emerald.BTN == Emerald.WIN ? Emerald.FIELD : Emerald.BTN));
            card.setPadding(dp(6), dp(8), dp(12), dp(8));
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            Icons.load(iv, st.species);
            card.addView(iv, new LinearLayout.LayoutParams(dp(52), dp(48)));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            String nick = st.name.isEmpty() || st.name.equals(st.species) ? "" : st.name + " · ";
            col.addView(Emerald.title(this, nick + st.species + (st.item.isEmpty() ? "" : " @ " + st.item), 15));
            col.addView(Emerald.dim(this, (st.ability.isEmpty() ? "" : st.ability + " · ") + (st.nature.isEmpty() ? "Serious" : st.nature), 12));
            StringBuilder mv = new StringBuilder();
            for (String m : st.moves) { if (mv.length() > 0) mv.append(" / "); mv.append(m); }
            if (mv.length() > 0) col.addView(Emerald.dim(this, mv.toString(), 12));
            Dex.Mon mon = Dex.mon(st.species);
            if (mon != null) col.addView(statGrid(Team.finalStats(mon.base, st, editSp), Team.natureStats(st.nature)), Views.full(-1, 4));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.leftMargin = dp(8);
            card.addView(col, lp);
            card.addView(Views.text(this, "›", 22, Emerald.DIM, false));
            card.setClickable(true);
            card.setOnClickListener(v -> openSet(idx));
            box.addView(card, Views.full(-1, 8));
            cards.add(card);
        }
        DragSort.attach(box, homeScroll, cards, order -> {
            List<Team.Set> now = Team.parse(teamIn.getText().toString());
            if (now.size() != order.length) return;
            List<Team.Set> out = new ArrayList<>();
            for (int o : order) out.add(now.get(o));
            teamIn.setText(Team.export(out)); // redraws the cards in the new order
        });
        if (sets.size() < 6) {
            TextView add = winButton("+ Add Pokémon", v -> SetEditor.pickSpecies(this, editSp, name -> {
                List<Team.Set> t = Team.parse(teamIn.getText().toString());
                Team.Set ns = new Team.Set();
                if (!t.isEmpty()) ns.level = t.get(0).level;
                t.add(ns);
                SetEditor.newPokemon(ns, name, editSp, t); // its most used set on Showdown
                teamIn.setText(Team.export(t));
                openSet(t.size() - 1);
            }));
            add.setTextColor(Emerald.VAL);
            box.addView(add, Views.full(-1, 8));
        }
    }

    /**
     * Final stats in two rows of four equal columns, Atk directly over SpA and Def over SpD:
     *   HP 202   Atk 183 ▲  Def 110
     *            SpA 90 ▼   SpD 112   Spe 80
     * Each cell is a fixed-width label, the number right-aligned, then a fixed slot for the arrow (raised
     * stat green ▲, lowered red ▼; empty when neutral), so numbers line up with or without an arrow.
     */
    private View statGrid(int[] st, int[] nat) {
        LinearLayout g = new LinearLayout(this);
        g.setOrientation(LinearLayout.VERTICAL);
        int[][] rows = {{0, 1, 2, -1}, {-1, 3, 4, 5}};
        for (int[] cells : rows) {
            LinearLayout row = Emerald.hrow(this);
            for (int i : cells) {
                LinearLayout cell = Emerald.hrow(this);
                cell.setPadding(0, 0, dp(8), 0); // a gap between one stat's arrow and the next label
                if (i >= 0) {
                    boolean upS = i > 0 && nat[0] == i, downS = i > 0 && nat[1] == i;
                    TextView name = Views.text(this, Team.STAT_NAMES[i], 12, Emerald.DIM, false);
                    name.setSingleLine();
                    cell.addView(name, new LinearLayout.LayoutParams(dp(26), -2));
                    int col = upS ? SetEditor.up() : downS ? SetEditor.down() : Emerald.TTL;
                    TextView val = Views.text(this, String.valueOf(st[i]), 12.5f, col, true);
                    val.setSingleLine();
                    val.setGravity(Gravity.END);
                    cell.addView(val, new LinearLayout.LayoutParams(0, -2, 1));
                    TextView arrow = Views.text(this, upS ? "▲" : downS ? "▼" : "", 11, col, false);
                    arrow.setGravity(Gravity.CENTER);
                    cell.addView(arrow, new LinearLayout.LayoutParams(dp(14), -2)); // kept empty when neutral
                }
                row.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
            }
            g.addView(row);
        }
        return g;
    }

    private void openSet(int idx) {
        setEditor = new SetEditor(new SetEditor.Host() {
            @Override public android.content.Context ctx() { return MainActivity.this; }
            @Override public List<Team.Set> team() { return Team.parse(teamIn.getText().toString()); }
            @Override public void commit(List<Team.Set> t) { teamIn.setText(Team.export(t)); }
            @Override public boolean statPoints() { return editSp; }
            @Override public void addWin(View v, int top) { MainActivity.this.addWin(v, top); }
            @Override public TextView winButton(String l, View.OnClickListener c) { return MainActivity.this.winButton(l, c); }
            @Override public void rebuild() {
                int y = homeScroll.getScrollY();
                homeCol.removeAllViews();
                buildSetEdit();
                homeScroll.post(() -> homeScroll.scrollTo(0, y));
            }
            @Override public void done() { go(M_EDIT); }
        }, idx);
        go(M_SET);
    }

    private void buildSetEdit() {
        pageHeader("Edit Pokémon", "", saveIcon());
        if (setEditor != null) setEditor.build();
    }

    private void saveTeam() { if (persistTeam()) go(M_TEAMS); }

    /** Saves the team being edited (and makes it the one in use), staying on the page. */
    private boolean persistTeam() {
        String text = teamIn.getText().toString().trim();
        if (Team.parse(text).isEmpty()) { notice("No Pokémon found in that text. Export from Showdown's teambuilder and paste it."); return false; }
        List<Teams.T> list = Teams.all(prefs);
        String name = editName.trim();
        if (name.isEmpty()) name = "Team " + (list.size() + (editIndex >= 0 ? 0 : 1));
        int idx;
        if (editIndex >= 0 && editIndex < list.size()) { list.get(editIndex).name = name; list.get(editIndex).text = text; idx = editIndex; }
        else { list.add(new Teams.T(name, text)); idx = list.size() - 1; }
        Teams.save(prefs, list);
        Teams.setInUse(prefs, idx);
        editIndex = idx; // a new team is now a saved one: later saves update it
        return true;
    }

    /** The app bar's Save button (disk icon): saves the team, then goes back to the previous screen. */
    private View saveIcon() {
        LinearLayout b = Emerald.hrow(this);
        int fill = Emerald.ACCENT == Emerald.WIN ? Emerald.VAL : Emerald.ACCENT;
        b.setBackground(Views.ripple(fill, 20));
        b.setPadding(dp(12), 0, dp(14), 0);
        ImageView ic = new ImageView(this);
        ic.setImageResource(R.drawable.ic_save);
        ic.setColorFilter(0xFFFFFFFF);
        b.addView(ic, new LinearLayout.LayoutParams(dp(20), dp(20)));
        TextView t = Views.text(this, "Save", 14, 0xFFFFFFFF, true);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.leftMargin = dp(6);
        b.addView(t, tp);
        b.setContentDescription("Save team");
        b.setClickable(true);
        b.setOnClickListener(v -> {
            if (!persistTeam()) return;
            v.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);
            go(homeMode == M_SET ? M_EDIT : M_TEAMS); // saved: back to the previous screen
        });
        return b;
    }

    private void buildAccount() {
        pageHeader(named ? "Account" : "Sign in", "");
        LinearLayout w = Emerald.win(this);
        if (named) {
            w.addView(Emerald.label(this, "Signed in as"));
            w.addView(Emerald.value(this, shownName(username), 20), Views.full(-1, 6));
            TextView change = winButton("Change name", v -> {
                prefs.edit().remove("sid").apply();
                named = false;
                rememberedOk = false;
                refresh();
            });
            w.addView(change, Views.full(50, 14));
        } else {
            for (EditText e : new EditText[]{nameIn, passIn}) if (e.getParent() != null) ((android.view.ViewGroup) e.getParent()).removeView(e);
            if (loginInfo.getParent() != null) ((android.view.ViewGroup) loginInfo.getParent()).removeView(loginInfo);
            w.addView(Emerald.label(this, "Name"));
            w.addView(nameIn, Views.full(46, 6));
            w.addView(Emerald.label(this, "Password (only for registered names)"), Views.full(-1, 12));
            w.addView(passIn, Views.full(46, 6));
            w.addView(loginInfo, Views.full(-1, 8));
            w.addView(winButton("Sign in", v -> onLoginClicked()), Views.full(50, 10));
        }
        addWin(w, 12);
        addWin(menuWindow("Trainer card", "", v -> go(M_CARD)), 12);
        addWin(menuWindow("Replays", "", v -> go(M_REPLAYS)), 12);
        addWin(winButton("Back", v -> go(M_HOME)), 12);
    }

    private void buildReplays() {
        pageHeader("Replays", "");
        TextView where = Emerald.dim(this, "Folder: " + ReplayFiles.folderLabel(this, prefs)
                + (opt("replaySave", false) ? "" : "  ·  saving is off (Options)"), 13);
        where.setSingleLine(false);
        homeCol.addView(where, Views.full(-1, 10));
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        homeCol.addView(list, Views.full(-1, 0));
        TextView loading = Emerald.dim(this, "Loading…", 14);
        list.addView(loading, Views.full(-1, 12));
        addWin(winButton("Back", v -> go(M_ACCOUNT)), 12);
        new Thread(() -> {
            List<ReplayFiles.Item> items = ReplayFiles.list(this, prefs);
            main.post(() -> {
                if (homeMode != M_REPLAYS) return;
                list.removeAllViews();
                if (items.isEmpty()) {
                    TextView t = Views.text(this, "No replays in this folder yet. Turn on Save replays in Options, then finish a battle.", 15, Emerald.NAVY, false);
                    list.addView(t, Views.full(-1, 12));
                }
                java.text.DateFormat df = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT);
                for (ReplayFiles.Item it : items) {
                    LinearLayout w = new LinearLayout(this);
                    w.setOrientation(LinearLayout.VERTICAL);
                    w.setBackground(Emerald.button(Emerald.WIN));
                    w.setPadding(dp(16), dp(10), dp(16), dp(10));
                    String title = it.name.replaceFirst("(?i)\\.html$", "").replaceFirst("^\\d{4}-\\d\\d-\\d\\d \\d\\d-\\d\\d ", "");
                    TextView tt = Emerald.title(this, title, 15);
                    tt.setSingleLine(false);
                    tt.setMaxLines(2);
                    w.addView(tt);
                    if (it.time > 0) w.addView(Emerald.dim(this, df.format(new java.util.Date(it.time)), 13), Views.full(-1, 3));
                    w.setClickable(true);
                    w.setOnClickListener(v -> startActivity(new android.content.Intent(this, ReplayActivity.class).setData(it.uri).putExtra("me", username)));
                    w.setOnLongClickListener(v -> {
                        new AlertDialog.Builder(this, Emerald.dark ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert)
                                .setMessage("Delete this replay?\n\n" + title)
                                .setPositiveButton("Delete", (d, x) -> {
                                    if (!ReplayFiles.delete(this, it.uri)) notice("Couldn't delete it.");
                                    builtMode = -1;
                                    refresh();
                                })
                                .setNegativeButton("Cancel", null).show();
                        return true;
                    });
                    LinearLayout.LayoutParams lp = Views.full(-1, 12);
                    list.addView(w, lp);
                }
            });
        }, "replay-list").start();
    }

    private void buildCard() {
        pageHeader("Trainer card", "");
        LinearLayout w = Emerald.win(this);
        w.addView(Emerald.label(this, "Name"));
        String shown = homeName();
        w.addView(Emerald.value(this, shown != null ? shownName(shown) : "-----", 22), Views.full(-1, 4));
        w.addView(Emerald.label(this, "Ratings"), Views.full(-1, 16));
        String me = shown == null ? "" : Login.toId(shown);
        for (String id : Formats.home(prefs)) {
            Ratings.R r = me.isEmpty() ? null : Ratings.get(me, id);
            LinearLayout row = Emerald.hrow(this);
            row.addView(Emerald.title(this, Formats.name(id), 15), textWeight());
            row.addView(Emerald.value(this, r == null ? "Unrated"
                    : r.elo + " Elo · " + String.format(java.util.Locale.US, "%.1f", r.gxe) + " GXE · " + r.w + "–" + r.l, 14));
            w.addView(row, Views.full(36, 4));
        }
        addWin(w, 12);
        addWin(winButton("Back", v -> go(M_ACCOUNT)), 12);
    }

    private static LinearLayout.LayoutParams textWeight() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.weight = 1;
        p.gravity = Gravity.CENTER_VERTICAL;
        return p;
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
        String selfName = self == null ? "?" : Battle.shown(Battle.identName(self.optString("ident")),
                self.optString("details").split(",")[0], true);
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
            t.label = Battle.shown(m, false);
            out.add(t);
        }
        for (int k = 0; k < n; k++) {
            if (k == slot ? !self : !ally) continue;
            Battle.Mon m = battle.mine().active[k];
            if (m == null || m.fainted) continue;
            Target t = new Target();
            t.loc = -(k + 1);
            t.label = (k == slot ? "Self: " : "Ally: ") + Battle.shown(m, true);
            out.add(t);
        }
        return out;
    }

    private void onMove(int slot, int idx, JSONObject mv, String gSuffix) {
        String base = "move " + (idx + 1);
        // A move with no "target" in the request is locked in (a charging two-turn move like Electro
        // Shot, Outrage, etc.): the server keeps the earlier target and rejects a new one.
        if (battle.activeCount > 1 && mv.has("target")) {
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
        String species = p.optString("details").split(",")[0];
        String ident = Battle.shown(Battle.identName(p.optString("ident")), species, true);
        Battle.Mon tmp = new Battle.Mon();
        Battle.applyCondition(tmp, p.optString("condition"));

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
