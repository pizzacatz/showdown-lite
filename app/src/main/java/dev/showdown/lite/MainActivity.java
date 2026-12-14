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
    /** Your outgoing challenge (Showdown allows one at a time): the challenged user's name and the format, or null. */
    private String challengeTo, challengeToFmt;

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
    private static final int M_HOME = 0, M_TEAMS = 1, M_EDIT = 2, M_ACCOUNT = 3, M_CARD = 4, M_LOG = 5, M_REPLAYS = 6, M_SET = 7, M_HISTORY = 8, M_CHALLENGE = 9, M_MORE = 10, M_REPORTS = 11, M_PLANS = 12, M_PLAN = 13;
    private static final int REQ_REPLAY_FOLDER = 42, REQ_BACKUP = 43, REQ_RESTORE = 44, REQ_DECK = 45, REQ_FULL_BACKUP = 46, REQ_FULL_RESTORE = 47;
    private int homeMode = M_HOME, builtMode = -1;
    private boolean builtNamed;
    private int builtConn;
    private LinearLayout homeCol, topBar, editIcons;
    /** The editors' app bar (as in ChampsDex): pinned above the page, so Save is always in reach. */
    private LinearLayout pinBar;
    private LinearLayout footBar; // a page's floating action bar at the bottom (Teams)
    private ScrollView homeScroll;
    private Runnable onHomeScroll; // set by a page that adds to itself as it is scrolled
    private TextView searchTimer;
    /** The battle timer's countdown above the move buttons (null when not shown), and the warnings already given. */
    private TextView timerPill, logToggle;
    private LinearLayout logHead;
    private boolean logFull; // the log covers the battle controls ("Full log")
    private int timerWarned = Integer.MAX_VALUE, timerWarnRqid = -1;
    private EditText teamNameIn;
    private TextView doneBtn;
    private ImageView overlayBack;
    private LinearLayout navBar, optGroup;
    private String searchingFmt;
    private long searchStart;
    private int editIndex = -1;
    /** Team editor state: the team's name while editing, the set open in the set editor, stats as SP or EVs. */
    private String editName = "", editNotes = "";
    private SetEditor setEditor;
    private boolean editSp = true;
    private Runnable modeUpd;

    // views
    private LinearLayout root, home, battleView, controls, chatRow;
    private LinearLayout singleField, doubleField, previewField, previewGrid, overlayBox, overlayList, fieldBox;
    private android.widget.FrameLayout fieldWrap;
    private LinearLayout sheetOver, movesOver;
    private String movesKey = "";
    private TextView sheetPill;
    private boolean sheetHidden;        // the team sheet over the field was tapped away (for this battle)
    private String sheetKey = "", sheetRoom = "";
    private Scene scene; // Showdown's animated battle scene (null until warmed / if disabled)
    private final List<String> battleRaw = new ArrayList<>(); // current battle's protocol, for replaying into the scene
    private ScrollView overlayScroll;
    private ImageView logBack;
    private TextView status, topBtn, loginInfo, fieldInfo, overlayTitle;
    private EditText nameIn, passIn, chatIn, overlaySearch, teamIn;
    private Views.MonCard oppCard, myCard;
    private ImageView oppSprite, mySprite;
    private final Views.MonCard[][] dCards = new Views.MonCard[2][2]; // [0]=foe [1]=mine
    private final ImageView[][] dSprites = new ImageView[2][2];
    private ScrollView logScroll;
    private TextView logView;
    /** The compact log (Options → Compact battle log): the same battle, one line per action. */
    private TextView logViewB;
    private LinearLayout logBox;
    private CompactLog compact;
    private RichLog richLog; // the full log's notes for the battle on screen (targets, HP left, odds…)
    private boolean logStick = true, logTouching, resumed;
    private final java.util.Set<String> timerRooms = new java.util.HashSet<>();
    private int lastNotifiedRqid = -1;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        recordCrashes();
        connect(); // network first: the socket handshake overlaps with UI construction
        keepTick = System.currentTimeMillis();
        main.postDelayed(keepAlive, 15000);
        watchNetwork();
        Views.density = getResources().getDisplayMetrics().density;
        Sprites.init(this);
        Icons.init(this);
        try { // the team's icons, ready before home is first drawn
            java.util.List<String> sp = new java.util.ArrayList<>();
            Teams.T t = Teams.current(prefs);
            if (t != null) for (Team.Set st : t.sets()) sp.add(st.species);
            Icons.preload(sp);
        } catch (Exception ignored) { }
        Formats.names = prefs;
        Ratings.init(prefs);
        applyMode();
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
        Views.haptics = opt("vibration", true);
        Views.tapHaptics = opt("tapHaptic", false);
        Dex.loadAsync(this, () -> main.post(() -> { refresh(); autoRefreshUsage(); }));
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

    // ---- Study / Train / Event (Options → Mode) ----
    private int mode() {
        if (!prefs.contains("mode")) {
            // A phone that already had the app carries on with the numbers one call away (Train); a new install starts plain (Event).
            boolean fresh = true;
            try { android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0); fresh = pi.firstInstallTime == pi.lastUpdateTime; } catch (Exception ignored) { }
            prefs.edit().putInt("mode", fresh ? Train.EVENT : Train.TRAIN).apply();
        }
        return prefs.getInt("mode", Train.TRAIN);
    }
    /** The numbers above the moves are on screen while you choose: Study only. */
    private boolean study() { return mode() == Train.STUDY; }
    private boolean calcOn() { return opt("calc", true) && study(); }
    private void applyMode() { int m = mode(); Battle.fieldNums = 0; Scene.noTips = m == Train.EVENT; }
    /** Event mode can't be left while a battle is being played: that is what makes it Event. */
    private boolean modeLocked() { return mode() == Train.EVENT && battle != null && battle.started && !battle.ended; }
    private Train train;
    private List<Train.Call> calls = new ArrayList<>();
    private String callsKey = "";
    private int callsSent = Integer.MIN_VALUE;
    private final List<String> leadCall = new ArrayList<>();
    private String leadRoom = "";
    private boolean leadGraded;
    private List<Object[]> orderField = new ArrayList<>();
    private String deckJson;
    /** Set around one bench tile: what the opposing Pokémon could do to it ("takes ≤62%"). */
    private String tileExtra;
    private boolean callsOpen;

    /** Re-colour the long-lived menu views after the theme changes; screens rebuild on refresh. */
    private void applyTheme(boolean dark) {
        Emerald.apply(dark);
        home.setBackgroundColor(Emerald.BG);
        pinBar.setBackgroundColor(Emerald.BG);
        footBar.setBackgroundColor(Emerald.BG);
        if (navBar != null) navBar.setBackgroundColor(Emerald.dark ? Emerald.WIN : Emerald.NAVY);
        overlayBox.setBackgroundColor(Emerald.BG);
        overlayTitle.setTextColor(Emerald.dark ? Emerald.TTL : Emerald.NAVY);
        loginInfo.setTextColor(Emerald.ERR);
        doneBtn.setBackground(Emerald.button(Emerald.WIN));
        doneBtn.setTextColor(Emerald.TTL);
        if (overlayBack != null) overlayBack.setColorFilter(Emerald.dark ? Emerald.TTL : Emerald.NAVY);
        teamIn.setTextColor(Emerald.TTL);
        teamIn.setHintTextColor(Emerald.HINT);
        for (EditText e : new EditText[]{nameIn, passIn, overlaySearch}) {
            e.setBackground(Emerald.field());
            e.setTextColor(Emerald.TTL);
            e.setHintTextColor(Emerald.HINT);
        }
        // A search box that sits on the page (not inside a card) needs a fill the page doesn't have.
        if (Emerald.dark) overlaySearch.setBackground(Views.round(Emerald.BTN, 10));
        int pad = dp(12);
        teamIn.setPadding(dp(2), dp(4), dp(2), dp(4));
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
        Updater.check(this, res -> {
            if (destroyed) return;
            if (!res.failed) update = res.info; // a check that didn't get through says nothing about an update already found
            if (manual) updateStatus = res.failed ? "Couldn't check. Try again when you're online."
                    : res.info == null ? "You have the latest version." : null;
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
        TextView d = Views.text(this, updateStatus != null && (updating || !(updateStatus.startsWith("You") || updateStatus.startsWith("Couldn't check")))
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
            return pi.versionName + " (" + Updater.versionCode(pi) + ")";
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

    //noinspection GestureBackNavigation -- Android 13+ gets back through the OnBackInvokedCallback set in onCreate; this is for older ones
    @Override public void onBackPressed() { onBack(); }

    private void onBack() {
        if (overlay != OV_NONE) { closeOverlay(); return; }
        if (battle == null && homeMode != M_HOME) {
            go(homeMode == M_SET ? M_EDIT : homeMode == M_EDIT ? M_TEAMS : homeMode == M_REPLAYS ? M_HISTORY : homeMode == M_PLANS ? M_REPORTS : homeMode == M_PLAN ? M_PLANS : homeMode == M_CARD || homeMode == M_ACCOUNT || homeMode == M_LOG ? M_MORE : M_HOME);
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
        if (battle == null && (homeMode == M_EDIT || homeMode == M_SET)) autosaveTeam(false); // leaving the app mid-edit
        if (scene != null) scene.onPause();
        syncService(); // still allowed to start it here, just before the app goes to the background
    }

    /** Options → Background battles: run BattleService while searching or in a battle of yours. */
    private void syncService() {
        if (destroyed) return;
        Battle b = battle;
        boolean inBattle = b != null && !b.ended && b.request != null;
        boolean want = opt("bgBattles", true) && (inBattle || searching);
        if (want && !BattleService.running()) {
            BattleService.start(this, inBattle ? "In a battle vs " + b.foe().name + ": staying connected" : "Searching for a battle");
        } else if (!want && BattleService.running()) BattleService.stop(this);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        applyMode(); // the replay viewer turns tooltips back on for itself
        if (replayOf != null) {
            if (replayOf.stars != replayStars) { builtMode = -1; refresh(); }
            replayOf = null;
        }
        Notify.clear(this);
        showSystemBars();
        if (scene != null) { scene.onResume(); scene.catchUp(); }
        if (ws == null || ws.isClosed()) main.post(this::reconnectIfNeeded);
        if (opt("autoUpdate", true) && !updating && System.currentTimeMillis() - lastUpdateCheck > 3600_000L) checkForUpdate(false);
    }

    @Override protected void onDestroy() {
        destroyed = true;
        BattleService.stop(this);
        if (scene != null) scene.destroy();
        if (ws != null) ws.close();
        try { if (netWatch != null) getSystemService(android.net.ConnectivityManager.class).unregisterNetworkCallback(netWatch); } catch (RuntimeException ignored) { }
        sendQ.shutdown();
        loginQ.shutdown();
        super.onDestroy();
    }

    // ================= networking =================
    private void connect() {
        if (prefs == null) prefs = getSharedPreferences("sd", MODE_PRIVATE);
        // Home's team record comes from a summary until the battles are read; redraw if they were read after it was drawn.
        History.onLoaded = () -> main.post(() -> { if (!destroyed && battle == null && (homeMode == M_HOME || homeMode == M_TEAMS)) { builtMode = -1; refresh(); } });
        History.init(this, prefs);
        ws = new WebSocket(prefs.getString("server", DEFAULT_SERVER), this);
        ws.connect();
    }

    private static boolean crashHooked;

    /** A crash leaves its report in a file; the next start shows it once, so the cause can be found. */
    private void recordCrashes() {
        final java.io.File f = new java.io.File(getFilesDir(), "crash.txt");
        if (!crashHooked) {
            crashHooked = true;
            final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
            final String ver = appVersion();
            Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
                try (java.io.PrintWriter w = new java.io.PrintWriter(f, "UTF-8")) {
                    w.println("Showdown Lite " + ver + " · Android " + Build.VERSION.RELEASE + " · thread " + t.getName());
                    e.printStackTrace(w);
                } catch (Throwable ignored) { }
                if (prev != null) prev.uncaughtException(t, e);
            });
        }
        if (!f.isFile()) return;
        String txt;
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            byte[] buf = new byte[(int) Math.min(f.length(), 20000)];
            int n = in.read(buf);
            txt = new String(buf, 0, Math.max(0, n), "UTF-8");
        } catch (Exception e) { txt = ""; }
        f.delete();
        final String report = txt.trim();
        if (report.isEmpty()) return;
        main.postDelayed(() -> {
            if (destroyed || isFinishing()) return;
            TextView tv = new TextView(this);
            tv.setText(report);
            tv.setTextSize(11);
            tv.setTextIsSelectable(true);
            tv.setPadding(dp(20), dp(8), dp(20), dp(8));
            android.widget.ScrollView sv = new android.widget.ScrollView(this);
            sv.addView(tv);
            new android.app.AlertDialog.Builder(this)
                    .setTitle("The app closed unexpectedly last time")
                    .setView(sv)
                    .setPositiveButton("Copy report", (d, w) -> {
                        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("crash", report));
                        notice("Copied");
                    })
                    .setNegativeButton("Close", null)
                    .show();
        }, 1500);
    }

    private void reconnectIfNeeded() {
        if (destroyed || (ws != null && !ws.isClosed())) return;
        connect(); // the connection dot shows this; no chat line
    }

    /** When the connection was last lost during a battle (0 = it wasn't), why, and whether the app was in the background then. */
    private boolean relogin; // the connection was lost while logged in: getting that login back is still being tried
    private int reloginTries, reloginRounds; // logins retried after "name taken": on this connection, and connections made for it (see |nametaken|)
    private long lostAt;
    private String lostWhy = "";
    private boolean lostHidden;

    @Override public void onOpen() {
        main.post(() -> {
            connected = true;
            connectedAt = System.currentTimeMillis();
            roomsSeen.clear();
            roomsAsked.clear();
            reconnectDelay = 1000;
            connFails = 0;
            reloginTries = 0;
            if (lostAt > 0 && battle != null && !battle.ended) {
                // Said out loud: a lost connection costs timer time, and the other player is told you disconnected.
                long sec = Math.max(1, Math.round((connectedAt - lostAt) / 1000.0));
                notice("Reconnected after " + sec + " s. The connection was lost" + (lostHidden ? " while the app was in the background" : "")
                        + (lostWhy.isEmpty() ? "." : " (" + lostWhy + ")."));
            }
            lostAt = 0;
            refreshStatus();
        });
    }

    @Override public void onMessage(String text) { main.post(() -> handleMessage(text)); }

    @Override public void onClose(String reason) {
        main.post(() -> {
            if (destroyed) return;
            connFails++;
            connWhy = reason == null ? "" : reason;
            lost(reason);
            main.postDelayed(this::reconnectIfNeeded, reconnectDelay);
            reconnectDelay = Math.min(reconnectDelay * 2, 15000);
        });
    }

    private void lost(String reason) {
        if (connected && named && battle != null && !battle.ended && lostAt == 0) { // named: not a connection made only to log in again
            lostAt = System.currentTimeMillis();
            lostWhy = reason == null ? "" : reason;
            lostHidden = !resumed;
        }
        if (named) relogin = true;
        connected = false;
        challstr = null;
        named = false;
        trnPending = false;
        searching = false;
        searchingFmt = null;
        refresh();
    }

    /** Drops a connection known to be dead and makes a new one at once, without waiting for the phone to give up on it. */
    private void reconnectNow(String reason) {
        WebSocket old = ws;
        if (destroyed || old == null) return;
        old.close(); // closed by us: it won't call onClose
        lost(reason);
        connect();
    }

    /**
     * Every 15 seconds the server is asked to answer. A connection that has said nothing for 45 seconds is dead
     * even if the phone hasn't noticed (it can take minutes to), so it is replaced. A check that comes late
     * (the app was asleep in the background) only asks again, so waking up doesn't cost a good connection.
     */
    private long keepTick;
    private final Runnable keepAlive = new Runnable() {
        @Override public void run() {
            if (destroyed) return;
            long now = System.currentTimeMillis();
            boolean late = now - keepTick > 30000;
            keepTick = now;
            WebSocket w = ws;
            if (w != null && connected && w.isOpen()) {
                if (!late && now - w.lastRx > 45000) reconnectNow("no answer from the server for 45 s");
                else sendQ.execute(() -> { try { w.ping(); } catch (IOException ignored) { } });
            }
            main.postDelayed(this, 15000);
        }
    };

    /** The phone moved to another network (Wi-Fi to mobile data, or back): the old connection can't follow, so a new one is made at once. */
    private android.net.Network lastNet;
    private android.net.ConnectivityManager.NetworkCallback netWatch;

    private void watchNetwork() {
        try {
            android.net.ConnectivityManager cm = getSystemService(android.net.ConnectivityManager.class);
            if (cm == null) return;
            netWatch = new android.net.ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(android.net.Network n) {
                    main.post(() -> {
                        if (destroyed) return;
                        boolean changed = lastNet != null && !lastNet.equals(n);
                        lastNet = n;
                        if (changed && connected) reconnectNow("the phone changed network");
                        else if (!connected) reconnectIfNeeded(); // the network is back: don't wait out the retry delay
                    });
                }
            };
            cm.registerDefaultNetworkCallback(netWatch);
        } catch (RuntimeException ignored) { }
    }

    /**
     * The server takes one message every 600 ms and holds at most five more; a sixth is thrown away with "you've
     * been typing too quickly", even if it was your move. sendAt is when the server will have got through
     * everything sent so far. A burst that would leave more than three waiting there is held back here instead,
     * in order, so nothing is ever dropped. (Only touched on the send thread.)
     */
    private long sendAt;

    private void send(String msg) {
        WebSocket w = ws;
        sendQ.execute(() -> {
            long now = System.currentTimeMillis(), wait = sendAt - now - 3 * 600;
            if (wait > 0) { try { Thread.sleep(Math.min(wait, 6000)); } catch (InterruptedException ignored) { } now = System.currentTimeMillis(); }
            sendAt = Math.max(now, sendAt) + 600;
            try {
                if (w == null) throw new IOException("Not connected");
                w.send(msg);
            } catch (IOException | RuntimeException e) { main.post(() -> notice("Not connected yet. The dot turns green when it is.")); }
        });
    }

    private void handleMessage(String data) {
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
    private String boRoom, boReadyCmd;
    private int boNextGame;
    private boolean boReadySent;
    /** Sets that are over (room -> winner's name, "" = tie), e.g. after a player forfeits the whole set. */
    private final java.util.Map<String, String> boEnded = new java.util.HashMap<>();
    private static final java.util.regex.Pattern BO_READY = java.util.regex.Pattern.compile("ready for game (\\d+)"),
            BO_CMD = java.util.regex.Pattern.compile("name=\"send\" value=\"([^\"]+)\"");

    private void onBestOfMessage(String room, String[] lines, int start) {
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
                History.setSetResult(prefs, room, sw.isEmpty() ? 'T' : Login.toId(sw).equals(Login.toId(username)) ? 'W' : 'L');
                if (room.equals(boRoom)) { boRoom = null; boReadyCmd = null; }
            } else if (l.startsWith("|deinit")) {
                boEnded.remove(room);
                if (room.equals(boRoom)) { boRoom = null; boReadyCmd = null; }
            }
        }
        refresh();
    }

    /** Taps Showdown's "I'm ready!" for the next game of the set. */
    private void confirmReady() {
        if (boReadyCmd == null) return;
        send("|" + boReadyCmd);
        boReadySent = true;
        refresh();
    }

    /** True while this battle is a game of a set that isn't decided yet. */
    private boolean midSet(Battle b) { return b != null && b.isBestOf() && !setOver(b); }

    private boolean setOver(Battle b) { return b.seriesOver() || (b.ended && b.bestOfRoom != null && boEnded.containsKey(b.bestOfRoom)); }

    /** Game rooms this connection has heard from (the server puts you in your own games), and ones already asked for. */
    private final java.util.Set<String> roomsSeen = new java.util.HashSet<>(), roomsAsked = new java.util.HashSet<>();

    /**
     * Joins one of your games the server lists, once, and only if it hasn't put you in it itself. It does that
     * when a game starts, so asking again was a wasted message every time the list changed: in a best-of-three
     * those added up between games and the server began refusing messages.
     */
    private void joinGame(String room) {
        if (roomsSeen.contains(room) || !roomsAsked.add(room)) return;
        // Just connected: rejoin at once. Otherwise give the server a moment to bring the room itself.
        boolean fresh = System.currentTimeMillis() - connectedAt < 5000;
        if (fresh) { send("|/join " + room); return; }
        main.postDelayed(() -> { if (!destroyed && connected && !roomsSeen.contains(room)) send("|/join " + room); }, 1200);
    }

    private long connectedAt;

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
            if (named) { reloginRounds = 0; relogin = false; }
            trnPending = false;
            if (pendingSearch != null && System.currentTimeMillis() - pendingSearchAt > 60000) pendingSearch = null; // asked for too long ago to still be wanted
            sendSceneOpts();
            if (named && !opt("allowBots", true)) send("|/noreply /blockbots");
            if (named && pendingSearch != null) { String f = pendingSearch; pendingSearch = null; search(f); }
            fetchRatings();
            if (named) queryFriends();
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
                    if (battle == null || battle.ended) joinGame(room);
                    else if ((room.equals(battle.room) || room.equals(battle.bestOfRoom)) && !roomsSeen.contains(room) && roomsAsked.add(room))
                        send("|/join " + room); // back after a lost connection: into the battle at once, not when the server gets to it
                }
            } catch (Exception ignored) { }
            refresh();
        } else if (line.startsWith("|queryresponse|userdetails|")) {
            if (Friends.onDetails(line.substring(27)) != null) {
                if (homeMode == M_CHALLENGE) builtMode = -1;
                refresh();
            }
        } else if (line.startsWith("|updatechallenges|")) {
            try {
                JSONObject o = new JSONObject(line.substring(18));
                challengesFrom = o.optJSONObject("challengesFrom");
                JSONObject to = o.optJSONObject("challengeTo");
                challengeTo = to == null ? null : to.optString("to", null);
                challengeToFmt = to == null ? null : to.optString("format", "");
            } catch (Exception ignored) { }
            if (homeMode == M_CHALLENGE) builtMode = -1;
            refresh();
        } else if (line.startsWith("|popup|")) {
            String msg = Battle.stripHtml(line.substring(7).replaceFirst("^\\|html\\|", "").replace("||", "\n")).trim();
            java.util.regex.Matcher link = java.util.regex.Pattern.compile("https?://replay\\S+").matcher(msg);
            if (link.find()) { // uploaded replay: quietly noted in the log, no popup or clipboard
                addLog("Replay uploaded: " + link.group(), Battle.K_MINOR);
                return;
            }
            if (System.currentTimeMillis() - teamCheckAt < 20000 && (msg.contains("valid for") || msg.contains("rejected"))) {
                teamCheckAt = 0;
                new Sheet(this)
                        .setTitle(msg.contains("rejected") ? "Team not legal" : "Team is legal")
                        .setMessage(msg).setPositiveButton("OK", null).show();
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
            trnPending = false;
            if (!relogin) pendingSearch = null;
            // After a dropped connection the server can still hold the old one for a while, and a name without
            // a password can't be taken over from it. That left you logged out (mid-battle: out of the battle, with
            // the timer running) until you logged in by hand. The server allows three tries at a name in two minutes on
            // one connection, so: two more tries, spaced out, then a fresh connection (which starts the count
            // again), a few times over.
            if (relogin && !named && connected) { // only to get back a login this session had: never for a name typed in by hand
                if (!msg.startsWith("You must wait") && reloginTries < 2) {
                    main.postDelayed(() -> { if (!destroyed && connected && !named && challstr != null) autoLogin(); }, ++reloginTries == 1 ? 6000 : 12000);
                } else if (reloginRounds++ < 5) {
                    main.postDelayed(() -> { if (!destroyed && connected && !named) reconnectNow("logging in again"); }, 10000);
                } else relogin = false;
            }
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
            // "/challenge fmt|…" opens a challenge between the two; a bare "/challenge" ends it (accepted,
            // declined or cancelled), and the server may send that one either way round.
            boolean mine = Login.toId(from).equals(Login.toId(username));
            String other = mine ? to : from;
            String fmt = msg.substring(10).trim().split("\\|")[0];
            try {
                if (challengesFrom == null) challengesFrom = new JSONObject();
                if (fmt.isEmpty()) {
                    for (Iterator<String> it = challengesFrom.keys(); it.hasNext(); )
                        if (Login.toId(it.next()).equals(Login.toId(other))) it.remove();
                    if (challengeTo != null && Login.toId(other).equals(Login.toId(challengeTo))) challengeTo = null;
                } else if (mine) { challengeTo = other; challengeToFmt = fmt; }
                else challengesFrom.put(other, fmt);
            } catch (Exception ignored) { }
            if (homeMode == M_CHALLENGE) builtMode = -1; // the page shows pending challenges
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
        // The server sends a room's whole log again when the connection was lost and made again. Feeding it on
        // top of what is already here showed everything so far twice (at team preview: the format, twice) and
        // counted it twice, so the battle is started over from that log instead.
        boolean again = init && battle != null && battle.room.equals(room);
        boolean oldEnded = again && battle.ended, oldRequest = again && battle.request != null;
        if (battle == null || !battle.room.equals(room) || again) {
            if (battle != null && !battle.ended && !init) return; // one battle at a time
            if (!init && battle != null) return;
            if (battle != null && !again) send("|/leave " + battle.room); // the finished battle (a rematch starting from its screen)
            battle = new Battle(room);
            battle.myName = username;
            train = new Train();
            calls = new ArrayList<>();
            callsKey = "";
            callsSent = Integer.MIN_VALUE;
            if (!again) { leadCall.clear(); leadGraded = false; leadRoom = room; }
            applyMode();
            battleRaw.clear();
            if (scene == null) warmScene();
            if (scene != null) scene.textReset();
            pickRqid = Integer.MIN_VALUE;
            compact = new CompactLog();
            richLog = new RichLog();
            richLog.history = battleRaw;
            battle.tap = richLog;
            clearLog();
            if (overlay != OV_NONE && !again) closeOverlay();
        }
        if (lines.length > start && lines[start].startsWith("|deinit")) {
            battle = null;
            if (scene != null) scene.stop();
            refresh();
            return;
        }
        final SpannableStringBuilder chunk = new SpannableStringBuilder();
        final List<String> text = new ArrayList<>();
        // After a reconnect it is still the same battle: no "battle found" alert, and no second record of its end.
        boolean wasEnded = again ? oldEnded : battle.ended, hadRequest = again ? oldRequest : battle.request != null;
        int prevRqid = battle.rqid;
        if (richLog != null) richLog.begin(battle);
        final int turn0 = battle.turn;
        java.util.Map<Battle.Mon, int[][]> known0 = null;
        if (!init) try { known0 = knownAll(); } catch (RuntimeException ignored) { }
        boolean graded = false;
        if (train != null) for (int i = start; i < lines.length; i++) graded |= train.line(lines[i]);
        battle.feed(lines, start, (t, k) -> styleLine(chunk, t, k), text);
        if (graded && mode() != Train.EVENT) Train.save(this, battle.formatId(), train.last, room, train.lastTurn, mode());
        final RichLog.Note[] notes = richLog == null ? null : richLog.notes(text.size());
        // What the training tools add to the turn that just played: kept beside the battle for its replay,
        // and written into the log now (not in Event, which shows nothing extra while it is played).
        List<String> noteLines = new ArrayList<>();
        if (!init) {
            int md = mode();
            if (graded && md != Train.EVENT) for (Train.Call c : train.last) if (c.done()) { String t = Train.text(c); Marks.add(this, room, train.lastTurn, Marks.CALL, t); noteLines.add(t); }
            String lead = gradeLead();
            if (lead != null) { Marks.add(this, room, 1, Marks.CALL, lead); noteLines.add(lead); }
            List<String> learned = new ArrayList<>(battle.events);
            try { learned.addAll(learnedSince(known0)); } catch (RuntimeException ignored) { }
            for (String t : learned) { Marks.add(this, room, Math.max(1, turn0), Marks.LEARN, t); if (md != Train.EVENT) noteLines.add("Learned: " + t); }
            if (!noteLines.isEmpty() && turn0 >= 1) noteLines.add(0, "Turn " + turn0 + ", looking back:"); // they land under the next turn's heading
        } else {
            // The whole log was sent again (the connection came back): it is drawn afresh, so what was added to it
            // is put back in one block. The replay has each line at its own turn.
            int md = mode();
            for (String[] m : Marks.load(this, room)) {
                int t = Marks.turn(m);
                if (m[1].equals(Marks.STAR)) noteLines.add("★ Turn " + t + " starred");
                else if (m[1].equals(Marks.NOTE)) noteLines.add("★ Turn " + t + " note: " + m[2]);
                else if (md != Train.EVENT) noteLines.add("Turn " + t + " · " + (m[1].equals(Marks.LEARN) ? "Learned: " : "") + m[2]);
            }
            if (!noteLines.isEmpty()) noteLines.add(0, "Your marks and the training notes so far:");
        }
        battle.events.clear();
        final CharSequence extra = noteLines.isEmpty() ? null : noteText(noteLines);
        if (extra != null) appendTo(logViewB, extra);
        if (compact != null && !text.isEmpty()) appendTo(logViewB, compact.feed(text, battle));
        for (int i = start; i < lines.length; i++) battleRaw.add(lines[i]); // before saving: the |win| line is in this chunk
        afterBattleUpdate(wasEnded, hadRequest, prevRqid);
        if (scene != null && animOn()) {
            if (!scene.isFor(room) || again) replayScene(); // new battle, the scene came up mid-battle, or the log was sent again
            else {
                scene.view(battle.me);
                scene.feed(room, lines, start, battle.me);
            }
        }
        if (scene != null && !scene.failed() && !text.isEmpty()) {
            // Showdown's own text parser (in the scene page) gives the exact Showdown log; the native
            // lines are the fallback if the page can't run it.
            scene.text(text, battle.me, json -> {
                PsLog.rich = opt("richLog", true) && mode() != Train.EVENT;
                SpannableStringBuilder ps = json == null ? null : PsLog.render(json, battle, notes);
                SpannableStringBuilder out = ps != null ? ps : chunk;
                if (out.length() > 0) appendLog(out);
                if (extra != null) appendLog(extra);
            });
        } else { if (chunk.length() > 0) appendLog(chunk); if (extra != null) appendLog(extra); }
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
            String vs = recordVsText(b.foe().name);
            if (vs != null) addLog(vs, Battle.K_MINOR);
            if (opt("alertSound", false)) Notify.sound(this);
            if (Views.haptics && opt("startBuzz", true)) buzz(new long[]{0, 120, 90, 120}); // two short pulses: not the timer's one long or three
            if (!resumed && opt("notify", false)) Notify.show(this, "Battle found", Formats.name(b.formatId()) + " vs " + b.foe().name);
        } else if (player && !b.ended && b.rqid != prevRqid && !resumed && opt("notify", false)
                && b.rqid != lastNotifiedRqid && b.request.optBoolean("wait") == false && b.turn > 0) {
            lastNotifiedRqid = b.rqid;
            Notify.show(this, "Your move", "Turn " + b.turn + " vs " + b.foe().name);
        }
        if (b.ended && scene != null) scene.quiet(); // the music and sounds stop with the match
        int[] rc = b.ended && player ? b.ratingChange.get(Login.toId(username)) : null;
        if (rc != null && History.setRating(prefs, b.room, rc[0], rc[1]) && homeMode == M_HISTORY) builtMode = -1;
        if (!wasEnded && b.ended && player) {
            main.postDelayed(this::fetchRatings, 4000);
            main.postDelayed(this::fetchRatings, 20000); // the ladder can take a moment: the history's Elo needs the new rating
            if (opt("replayUpload", false)) send(b.room + "|/savereplay");
            String replayName = opt("replaySave", false) ? ReplayFiles.fileName(b) : "";
            if (!replayName.isEmpty()) saveReplay(b, replayName);
            recordHistory(b, replayName);
            if (!resumed && opt("notify", false)) Notify.show(this, "Battle over", b.winner == null ? "Tie" : shownName(b.winner) + " won");
            if (opt("findAgain", false) && !midSet(b)) {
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

    /** Logins on their way: asked of the login server and not yet answered, and a name sent to the game server and not yet confirmed. */
    private int loginBusy;
    private boolean trnPending;
    private long pendingSearchAt;

    private void login(Supplier<Login.Result> call, boolean auto) {
        loginInfo.setText("Logging in…");
        loginBusy++;
        loginQ.execute(() -> {
            Login.Result r;
            try { r = call.get(); }
            catch (RuntimeException e) { r = new Login.Result(); r.error = String.valueOf(e.getMessage()); }
            final Login.Result res = r;
            main.post(() -> { loginBusy = Math.max(0, loginBusy - 1); if (!destroyed) onLoginResult(res, auto); });
        });
    }

    private void onLoginResult(Login.Result r, boolean auto) {
        if (r.assertion != null) {
            trnPending = true;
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
        prefs.edit().putString("lastFormat", fmt).apply(); // Home marks it "Last played"
        if (!named) {
            // Reconnecting, or signing back in: one sign-in is already on its way, so wait for it instead of
            // starting another (a second one for an account with a password fails, and several stack up).
            boolean saved = prefs.contains("sid") || !prefs.getString("name", "").isEmpty();
            if (loginBusy > 0 || trnPending || (challstr == null && saved)) {
                pendingSearch = fmt;
                pendingSearchAt = System.currentTimeMillis();
                notice(challstr == null ? "Reconnecting. The search starts once you're signed in." : "Signing in. The search starts when that's done.");
                return;
            }
            if (challstr == null) { notice("Still connecting. The dot turns green when it's ready."); return; }
            pendingSearch = fmt;
            pendingSearchAt = System.currentTimeMillis();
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

    /** The Challenge page's format (null = your first home format) and its two text fields (kept across rebuilds). */
    private String challFmt;
    private EditText chalIn, friendIn;

    /** Opens the Challenge page (challenge by name, and your friends), with this format picked if given. */
    private void openChallenge(String fmt) {
        if (fmt != null) challFmt = fmt;
        go(M_CHALLENGE);
        queryFriends();
    }

    /** Asks the server whether each friend is online (answers arrive as |queryresponse|userdetails|). */
    private long friendsAskedAt;

    private void queryFriends() {
        if (!connected) return;
        friendsAskedAt = System.currentTimeMillis();
        List<String> fs = Friends.all(prefs);
        for (int i = 0; i < fs.size() && i < 50; i++) {
            String id = Login.toId(fs.get(i));
            main.postDelayed(() -> send("|/cmd userdetails " + id), 120L * i); // gently: the server rate-limits
        }
    }

    private List<String> challengeFormats() {
        List<String> fmts = Formats.home(prefs);
        if (challFmt != null && !fmts.contains(challFmt)) fmts.add(0, challFmt);
        if (challFmt == null || !fmts.contains(challFmt)) challFmt = fmts.isEmpty() ? null : fmts.get(0);
        return fmts;
    }

    private void challengeUser(String user) {
        user = user.trim();
        if (!named) { notice("Pick a name first (Account → Sign in), then challenge."); return; }
        if (Login.toId(user).isEmpty()) { notice("Type the name of the player to challenge."); return; }
        if (Login.toId(user).equals(Login.toId(username))) { notice("That's you."); return; }
        if (challFmt == null) { notice("Choose formats in Options first."); return; }
        if (challengeTo != null) { notice("You're already challenging " + challengeTo + ". Cancel that first."); return; }
        if (!useTeamFor(challFmt)) return;
        lastFormat = challFmt;
        send("|/challenge " + user + ", " + challFmt);
        notice("Challenged " + user + " to " + Formats.name(challFmt) + ".");
    }

    /** Home → Challenge: challenge a name in a format, and your friends list with who's online. */
    private void buildChallenge() {
        List<String> fmts = challengeFormats();
        List<String> friends = Friends.all(prefs);
        pageHeader("Challenge", friends.isEmpty() ? "" : Friends.online(prefs) + " of " + friends.size() + " online");

        if (chalIn == null) chalIn = field("Player's name", false);
        if (friendIn == null) friendIn = field("Name to add", false);
        for (EditText e : new EditText[]{chalIn, friendIn})
            if (e.getParent() != null) ((android.view.ViewGroup) e.getParent()).removeView(e);

        // ---- pending challenges ----
        if (challengeTo != null) {
            String who = challengeTo;
            LinearLayout pw = Emerald.win(this);
            pw.addView(Emerald.label(this, "Waiting"));
            pw.addView(Emerald.value(this, who + " · " + Formats.name(challengeToFmt), 17), Views.full(-1, 4));
            pw.addView(winButton("Cancel challenge", v -> send("|/cancelchallenge " + who)), Views.full(48, 10));
            addWin(pw, 12);
        }
        if (challengesFrom != null) for (Iterator<String> it = challengesFrom.keys(); it.hasNext(); ) {
            String who = it.next(), fmt = challengesFrom.optString(who);
            LinearLayout iw = Emerald.win(this);
            iw.addView(Emerald.label(this, "Challenge from"));
            iw.addView(Emerald.value(this, who + " · " + Formats.name(fmt), 17), Views.full(-1, 4));
            LinearLayout row = Emerald.hrow(this);
            row.addView(fillButton("Accept", Emerald.ACCENT, v -> { if (useTeamFor(fmt)) send("|/accept " + who); }), Views.weight(1));
            LinearLayout.LayoutParams rp = Views.weight(1);
            rp.leftMargin = dp(8);
            row.addView(fillButton("Decline", Emerald.BTN, v -> send("|/reject " + who)), rp);
            iw.addView(row, Views.full(48, 10));
            addWin(iw, 12);
        }

        // ---- challenge by name ----
        LinearLayout cw = Emerald.win(this);
        cw.addView(Emerald.label(this, "Player"));
        cw.addView(chalIn, Views.full(46, 6));
        cw.addView(Emerald.label(this, "Format"), Views.full(-1, 12));
        if (fmts.isEmpty()) cw.addView(winButton("Choose formats in Options", v -> openFormats()), Views.full(48, 6));
        else {
            // One format per line, so a long name is never pushed off the edge; the chosen one is outlined.
            int selF = Math.max(0, fmts.indexOf(challFmt));
            for (int i = 0; i < fmts.size(); i++) {
                int ix = i;
                boolean on = i == selF;
                int acc = Emerald.ACCENT == Emerald.WIN ? Emerald.VAL : Emerald.ACCENT;
                TextView t = Views.text(this, Formats.name(fmts.get(i)), 14, on ? (Emerald.dark ? 0xFF9DBDFF : acc) : Emerald.TTL, true);
                t.setGravity(Gravity.CENTER_VERTICAL);
                t.setPadding(dp(12), 0, dp(12), 0);
                GradientDrawable cg = Views.round(on ? (Emerald.dark ? 0xFF1E2C47 : 0xFFE3EAFB) : Emerald.BTN == Emerald.WIN ? Emerald.FIELD : Emerald.BTN, 10);
                if (on) cg.setStroke(dp(1), acc);
                t.setBackground(cg);
                t.setOnClickListener(v -> { challFmt = fmts.get(ix); builtMode = -1; refresh(); });
                cw.addView(t, Views.full(38, 6));
            }
        }
        cw.addView(fillButton("Challenge", Emerald.ACCENT, v -> { hideKeyboard(); challengeUser(chalIn.getText().toString()); }), Views.full(52, 14));
        addWin(cw, 12);

        // ---- friends ----
        LinearLayout fw = Emerald.win(this);
        fw.addView(Emerald.label(this, friends.isEmpty() ? "Friends" : "Friends (" + friends.size() + ")"));
        LinearLayout add = Emerald.hrow(this);
        add.addView(friendIn, new LinearLayout.LayoutParams(0, dp(46), 1));
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-2, dp(46));
        ap.leftMargin = dp(8);
        TextView addB = fillButton("Add", Emerald.BTN, v -> {
            String n = friendIn.getText().toString().trim();
            if (Login.toId(n).isEmpty()) { notice("Type a name to add."); return; }
            if (!Friends.add(prefs, n)) { notice(n + " is already a friend."); return; }
            friendIn.setText("");
            hideKeyboard();
            if (connected) send("|/cmd userdetails " + Login.toId(n));
            builtMode = -1;
            refresh();
        });
        addB.setPadding(dp(20), 0, dp(20), 0);
        add.addView(addB, ap);
        fw.addView(add, Views.full(-2, 6));
        if (friends.isEmpty()) {
            TextView nf0 = Emerald.dim(this, "No friends yet. Add a name here, or tap Add friend after a battle.", 14);
            nf0.setSingleLine(false);
            fw.addView(nf0, Views.full(-1, 10));
        } else {
            // online first, then the rest, each in the order added
            List<String> sorted = new ArrayList<>(friends);
            sorted.sort((a, b) -> Integer.compare(Math.min(Friends.status(b), Friends.ONLINE), Math.min(Friends.status(a), Friends.ONLINE)));
            for (String f : sorted) fw.addView(friendRow(f), Views.full(-1, 6));
            fw.addView(Emerald.dim(this, "Tap a friend to challenge them in the format above. Hold to remove.", 12), Views.full(-1, 8));
        }
        addWin(fw, 12);
    }

    private List<String> namesOf(List<String> fmts) {
        List<String> n = new ArrayList<>();
        for (String f : fmts) n.add(Formats.name(f));
        return n;
    }

    /** A filled button in the menu's colours (white text on dark fills; the light theme's own look otherwise). */
    /** The one main action on a page: filled blue in both themes. */
    private TextView primaryButton(String label, View.OnClickListener l) {
        TextView b = Views.text(this, label, 15, 0xFFFFFFFF, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Views.ripple(Emerald.dark ? Emerald.ACCENT : Emerald.VAL, 12));
        b.setClickable(true);
        b.setOnClickListener(l);
        return b;
    }

    private TextView fillButton(String label, int fill, View.OnClickListener l) {
        TextView b = Views.text(this, label, 15, fill == Emerald.ACCENT && Emerald.dark ? Emerald.ON_FILL : Emerald.TTL, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Emerald.button(fill));
        b.setClickable(true);
        b.setOnClickListener(l);
        return b;
    }

    private View friendRow(String name) {
        int st = Friends.status(name);
        LinearLayout r = Emerald.hrow(this);
        r.setBackground(Emerald.rowRipple());
        r.setPadding(dp(4), dp(8), dp(4), dp(8));
        View dot = st >= Friends.ONLINE ? Emerald.dot(this, Emerald.DOT_GREEN, Emerald.RIM_GREEN) : Emerald.dot(this, Emerald.DOT_GRAY, Emerald.RIM_GRAY);
        LinearLayout.LayoutParams dp1 = new LinearLayout.LayoutParams(dp(12), dp(12));
        dp1.rightMargin = dp(12);
        r.addView(dot, dp1);
        r.addView(Emerald.title(this, name, 16), textWeight());
        String what = st == Friends.BATTLING ? "In a battle" : st == Friends.ONLINE ? "Online" : st == Friends.OFFLINE ? "Offline" : connected ? "Checking…" : "";
        r.addView(Emerald.dim(this, what, 13));
        r.setClickable(true);
        r.setOnClickListener(v -> {
            if (st == Friends.OFFLINE) { notice(name + " is offline."); return; }
            challengeUser(name);
        });
        r.setOnLongClickListener(v -> {
            new Sheet(this)
                    .setMessage("Remove " + name + " from your friends?")
                    .setPositiveButton("Remove", (d, w) -> { Friends.remove(prefs, name); builtMode = -1; refresh(); })
                    .setNegativeButton("Cancel", null).show();
            return true;
        });
        return r;
    }

    /** A tap on a Pokémon's name in the log: the details a long press on the scene gives, or a short sheet without a scene. */
    private void logMonTip(String side, String name, float x, float y) {
        if (battle == null) return;
        if (scene != null && scene.isShown() && scene.getHeight() > 0) {
            int[] a = new int[2], b = new int[2];
            logView.getLocationInWindow(a);
            scene.getLocationInWindow(b);
            if (scene.tipFor(side, name, a[0] + Math.round(x) - b[0], a[1] + Math.round(y) - b[1])) return;
        }
        Battle.Mon m = battle.side(side).team.get(name);
        if (m == null) return;
        StringBuilder sb = new StringBuilder();
        String[] ty = m.types();
        if (ty != null) sb.append(String.join(" / ", ty)).append('\n');
        sb.append(m.fainted ? "Fainted" : m.maxhp == 100 ? m.hp + "%" : m.hp + "/" + m.maxhp + " HP");
        if (!m.status.isEmpty()) sb.append(" · ").append(Battle.statusName(m.status));
        if (m.item != null) sb.append("\nItem: ").append(m.item.isEmpty() ? "none left" : m.item);
        if (m.ability != null) sb.append("\nAbility: ").append(m.ability);
        if (!m.boosts.isEmpty()) { sb.append("\nStat changes:"); for (java.util.Map.Entry<String, Integer> e : m.boosts.entrySet()) sb.append(' ').append(Battle.statName(e.getKey())).append(e.getValue() > 0 ? " +" : " ").append(e.getValue()); }
        if (!m.used.isEmpty()) sb.append("\nMoves seen: ").append(String.join(", ", m.used));
        new Sheet(this).setTitle(m.species).setMessage(sb.toString()).setPositiveButton("Close", null).show();
    }

    /** Tells the log's notes which move each of your Pokémon was told to use ("had chosen …" when it never moves). */
    private void noteChoice(String choice) {
        if (richLog == null || battle.request == null) return;
        try {
            JSONArray act = battle.request.optJSONArray("active");
            String[] parts = choice.split(", ");
            for (int k = 0; k < parts.length && k < richLog.chosen.length; k++) {
                richLog.chosen[k] = null;
                String[] w = parts[k].trim().split(" ");
                if (act == null || w.length < 2 || !w[0].equals("move")) continue;
                JSONArray mv = act.optJSONObject(k) == null ? null : act.optJSONObject(k).optJSONArray("moves");
                JSONObject m = mv == null ? null : mv.optJSONObject(Integer.parseInt(w[1]) - 1);
                if (m != null) richLog.chosen[k] = m.optString("move");
            }
        } catch (RuntimeException ignored) { }
    }

    private void sendChoice(String choice) {
        if (battle == null) return;
        noteChoice(choice);
        send(battle.room + "|/choose " + choice + "|" + battle.rqid);
        battle.waiting = true;
        refresh();
    }

    private void leaveBattle() {
        if (battle != null) send("|/leave " + battle.room);
        if (battle != null && battle.bestOfRoom != null && setOver(battle)) send("|/leave " + battle.bestOfRoom);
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
    private void saveReplay(Battle b, String name) {
        String html = ReplayFiles.html(b, new ArrayList<>(battleRaw));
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
        if ((req == REQ_BACKUP || req == REQ_RESTORE) && res == RESULT_OK && data != null && data.getData() != null) {
            if (req == REQ_BACKUP) writeBackup(data.getData()); else readBackup(data.getData());
            return;
        }
        if ((req == REQ_FULL_BACKUP || req == REQ_FULL_RESTORE) && res == RESULT_OK && data != null && data.getData() != null) {
            if (req == REQ_FULL_BACKUP) writeFullBackup(data.getData()); else readFullBackup(data.getData());
            return;
        }
        if (req == REQ_DECK) {
            if (res == RESULT_OK && data != null && data.getData() != null && deckJson != null)
                try (java.io.OutputStream o = getContentResolver().openOutputStream(data.getData())) { o.write(deckJson.getBytes("UTF-8")); notice("Deck saved."); }
                catch (Exception e) { notice("Could not save the deck."); }
            return;
        }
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
        String me = Login.toId(username);
        Ratings.fetch(me, () -> {
            if (History.fillElo(prefs, me) && homeMode == M_HISTORY) builtMode = -1;
            refresh();
        });
    }

    /** Adds the battle that just ended to the match history (Account → Match history). */
    private void recordHistory(Battle b, String replayName) {
        History.E e = new History.E();
        e.time = System.currentTimeMillis();
        e.room = b.room;
        e.format = b.formatId();
        e.formatName = b.format.isEmpty() ? "" : b.format.replaceFirst("^\\[Gen 9\\] ", "");
        e.opp = b.foe().name;
        e.result = b.winner == null ? 'T' : Login.toId(b.winner).equals(Login.toId(username)) ? 'W' : 'L';
        Teams.T t = Formats.needsTeam(e.format) ? Teams.current(prefs) : null;
        e.team = t == null ? "" : t.name;
        e.mine = History.speciesCsv(b.mine());
        e.theirs = History.speciesCsv(b.foe());
        e.turns = b.turn;
        e.mode = mode();
        e.focus = Focus.text(prefs);
        e.focusKey = Focus.key(prefs);
        e.stars = Marks.starTurns(Marks.load(this, b.room)).size();
        e.myBrought = History.broughtCsv(b.mine());
        // The game's own list of who you picked is better than who happened to come in: it has the Pokémon that
        // stayed in the back all battle. (Where every Pokémon is brought, who came in is still the useful list.)
        List<String> picked = b.mine().picked;
        if (!picked.isEmpty() && (b.mine().preview.isEmpty() || picked.size() < b.mine().preview.size())) e.myBrought = String.join(",", picked);
        if (t != null) { String[] tv = Ledger.teamVersion(this, prefs, t); e.teamId = tv[0]; e.teamVer = tv[1]; }
        e.oppBrought = History.broughtCsv(b.foe());
        e.myLeads = String.join(",", b.mine().leads);
        e.oppLeads = String.join(",", b.foe().leads);
        e.replay = replayName;
        e.uploaded = opt("replayUpload", false);
        if (b.isBestOf() && b.bestOfRoom != null) {
            e.set = b.bestOfRoom;
            e.game = b.game;
            if (setOver(b)) {
                String sw;
                if (boEnded.containsKey(b.bestOfRoom)) sw = boEnded.get(b.bestOfRoom);
                else { int[] w = b.wins(); sw = w[0] == w[1] ? "" : w[0] > w[1] ? b.p1.name : b.p2.name; }
                e.setWon = sw.isEmpty() ? 'T' : Login.toId(sw).equals(Login.toId(username)) ? 'W' : 'L';
            }
        }
        // What the log says beyond that: who Mega Evolved, open team sheets, and every move (kept in their own file).
        Ledger.Scan sc = Ledger.scan(new ArrayList<>(battleRaw));
        int me = "p2".equals(b.me) ? 1 : 0;
        e.mega = sc.mega[me];
        e.oppMega = sc.mega[1 - me];
        e.ots = sc.ots;
        e.scanned = true;
        String room = b.room;
        new Thread(() -> Ledger.putMoves(this, room, sc, me), "ledger-moves").start();
        Ratings.R r = named ? Ratings.get(Login.toId(username), e.format) : null;
        if (named && (b.rated || (b.isBestOf() && setOver(b)))) e.gamesBefore = r == null ? 0 : r.w + r.l;
        History.add(prefs, e);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (destroyed) return;
            if (searching) {
                if (searchTimer != null) searchTimer.setText(elapsed());
            }
            timerTick();
            main.postDelayed(this, 1000);
        }
    };

    /** Your turn's countdown, and a vibration at 30 and 10 seconds left (Options → Timer warning). */
    private void timerTick() {
        Battle b = battle;
        int left = b == null ? -1 : b.timeLeft();
        boolean choosing = left >= 0 && b.request != null && !b.request.optBoolean("wait") && !b.waiting;
        updateTimerPill();
        if (!choosing) return;
        if (b.rqid != timerWarnRqid) { timerWarnRqid = b.rqid; timerWarned = Integer.MAX_VALUE; }
        for (int at : new int[]{30, 10}) {
            if (left <= at && timerWarned > at && b.timerTurn > at) {
                timerWarned = at;
                if (Views.haptics && opt("timerBuzz", true)) buzz(at <= 10 ? new long[]{0, 180, 120, 180, 120, 180} : new long[]{0, 250});
                if (!resumed && opt("notify", false)) Notify.show(this, at + " seconds left", "Turn " + b.turn + " vs " + b.foe().name);
            }
        }
    }

    private static String timerText(int left) {
        return (left / 60) + ":" + (left % 60 < 10 ? "0" : "") + (left % 60);
    }

    /** The turn's countdown, in the battle header (red under 30 seconds). Hidden when there is no timer. */
    private void updateTimerPill() {
        if (timerPill == null) return;
        Battle b = battle;
        int left = b == null || overlay != OV_NONE ? -1 : b.timeLeft();
        timerPill.setVisibility(left >= 0 ? View.VISIBLE : View.GONE);
        if (left < 0) return;
        timerPill.setText(timerText(left));
        timerPill.setTextColor(left <= 30 ? 0xFFFF8A80 : C_TEXT);
        timerPill.setBackground(Views.round(left <= 30 ? 0xFF4A1F1D : C_BTN, 13));
    }

    @SuppressWarnings("deprecation")
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        Views.tapTouch(getWindow().getDecorView(), ev);
        return super.dispatchTouchEvent(ev);
    }

    private void buzz(long[] pattern) {
        try {
            android.os.Vibrator v = (android.os.Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(android.os.VibrationEffect.createWaveform(pattern, -1));
            else v.vibrate(pattern, -1);
        } catch (Exception ignored) { }
    }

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
        logBack = new ImageView(this);
        logBack.setImageResource(R.drawable.ic_back);
        logBack.setColorFilter(C_TEXT);
        logBack.setPadding(dp(8), dp(10), dp(8), dp(10));
        logBack.setContentDescription("Back");
        logBack.setOnClickListener(v -> go(M_MORE));
        logBack.setVisibility(View.GONE);
        top.addView(logBack, new LinearLayout.LayoutParams(dp(44), dp(48)));
        status = Views.text(this, "", 14, C_TEXT, true);
        status.setSingleLine();
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(status, Views.weight(1));
        timerPill = Views.text(this, "", 13, C_TEXT, true);
        timerPill.setGravity(Gravity.CENTER);
        timerPill.setPadding(dp(9), 0, dp(9), 0);
        timerPill.setBackground(Views.round(C_BTN, 13));
        timerPill.setVisibility(View.GONE);
        timerPill.setContentDescription("Time left this turn");
        android.graphics.drawable.Drawable clock = getDrawable(R.drawable.ic_clock);
        if (clock != null) {
            clock = clock.mutate();
            clock.setBounds(0, 0, dp(13), dp(13));
            clock.setTint(C_DIM);
            timerPill.setCompoundDrawables(clock, null, null, null);
            timerPill.setCompoundDrawablePadding(dp(4));
        }
        LinearLayout.LayoutParams tpl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(26));
        tpl.rightMargin = dp(8);
        top.addView(timerPill, tpl);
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
        logScroll.setVerticalFadingEdgeEnabled(true); // a line cut by the top edge fades out instead of being sliced
        logScroll.setFadingEdgeLength(dp(14));
        logView = Views.text(this, "", 12.5f, PsLog.TEXT, false);
        logView.setPadding(dp(12), dp(4), dp(12), dp(6));
        logView.setLineSpacing(dp(1.5f), 1f);
        logView.setHintTextColor(C_DIM);
        logView.setText("", TextView.BufferType.EDITABLE);
        PsLog.attach(logView, new PsLog.Taps() {
            @Override public void mon(String side, String name, float x, float y) { logMonTip(side, name, x, y); }
            @Override public void move(String name) {
                CharSequence[] t = PsLog.moveText(name, battle != null && battle.formatId().contains("champions"));
                new Sheet(MainActivity.this).setTitle(t[0]).setMessage(t[1]).setPositiveButton("Close", null).show();
            }
            @Override public void turn(PsLog.Hit h) {
                int n;
                try { n = Integer.parseInt(h.a); } catch (RuntimeException e) { return; }
                PsLog.toggleFold((Editable) logView.getText(), h, richLog == null ? "" : richLog.summary(n));
                logView.requestLayout();
            }
        });
        logViewB = Views.text(this, "", 12.5f, PsLog.TEXT, false);
        logViewB.setPadding(dp(12), dp(4), dp(12), dp(6));
        logViewB.setLineSpacing(dp(3), 1f);
        logViewB.setText("", TextView.BufferType.EDITABLE);
        logViewB.setVisibility(View.GONE);
        logBox = new LinearLayout(this);
        logBox.setOrientation(LinearLayout.VERTICAL);
        logBox.addView(logView, Views.full(-1, 0));
        logBox.addView(logViewB, Views.full(-1, 0));
        logScroll.addView(logBox);
        // After every layout pass, pin the log to the bottom unless the user scrolled up.
        logScroll.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            int target = Math.max(0, logBox.getHeight() - logScroll.getHeight());
            if (logStick && logScroll.getScrollY() != target) logScroll.scrollTo(0, target);
        });
        logScroll.addOnLayoutChangeListener((lv, l1, t1, r1, b1, l0, t0, r0, b0) -> {
            if (logStick && b1 - t1 != b0 - t0) logScroll.post(() -> logScroll.scrollTo(0, Math.max(0, logBox.getHeight() - logScroll.getHeight())));
        });
        logScroll.setOnScrollChangeListener((v, x, y, ox, oy) -> {
            boolean atBottom = y + logScroll.getHeight() >= logBox.getHeight() - dp(24);
            if (logScroll.getVisibility() != View.VISIBLE || logScroll.getHeight() == 0) return;
            if (atBottom) logStick = true;
            else if (logTouching) logStick = false;
        });
        logScroll.setOnTouchListener((v, ev) -> {
            int a = ev.getActionMasked();
            logTouching = a == android.view.MotionEvent.ACTION_DOWN || a == android.view.MotionEvent.ACTION_MOVE;
            return false;
        });
        // "BATTLE LOG" with a toggle that lets the log cover the battle controls.
        logHead = new LinearLayout(this);
        logHead.setGravity(Gravity.CENTER_VERTICAL);
        logHead.setPadding(dp(12), dp(2), dp(4), 0);
        logHead.setBackgroundColor(PsLog.BG);
        TextView lhl = Views.text(this, "BATTLE LOG", 10.5f, C_DIM, true);
        lhl.setLetterSpacing(0.09f);
        logHead.addView(lhl, wrapWeight());
        logToggle = Views.text(this, "Full log", 12.5f, C_DIM, false);
        logToggle.setGravity(Gravity.CENTER);
        logToggle.setPadding(dp(12), 0, dp(10), 0);
        logToggle.setBackground(Views.ripple(C_PANEL, 8));
        logToggle.setOnClickListener(v -> { logFull = !logFull; refresh(); });
        logHead.addView(logToggle, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(24)));
        root.addView(logHead, Views.full(-1, 0));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0);
        lp.weight = 1;
        root.addView(logScroll, lp);

        chatRow = new LinearLayout(this);
        chatRow.setBackgroundColor(C_PANEL);
        chatRow.setPadding(dp(8), dp(4), dp(8), dp(4));
        chatRow.setGravity(Gravity.CENTER_VERTICAL);
        chatIn = new EditText(this);
        chatIn.setHint("Message or /command");
        chatIn.setHintTextColor(0xFF5E6672);
        chatIn.setTextColor(C_TEXT);
        chatIn.setTextSize(15);
        chatIn.setSingleLine();
        chatIn.setImeOptions(EditorInfo.IME_ACTION_SEND);
        chatIn.setBackground(Views.round(0xFF0F1115, 8));
        chatIn.setPadding(dp(10), dp(6), dp(10), dp(6));
        chatIn.setOnEditorActionListener((v, id, ev) -> { sendChat(); return true; });
        chatRow.addView(chatIn, Views.weight(1));
        TextView sendBtn = Views.button(this, "Send", C_BTN, v -> sendChat());
        sendBtn.setMinHeight(dp(36));
        sendBtn.setTextSize(14);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36));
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
        homeCol.setPadding(dp(14), dp(6), dp(14), dp(10));
        homeScroll.addView(homeCol);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0);
        sl.weight = 1;
        pinBar = new LinearLayout(this);
        pinBar.setOrientation(LinearLayout.VERTICAL);
        pinBar.setBackgroundColor(Emerald.BG);
        pinBar.setPadding(dp(14), dp(10), dp(14), dp(4));
        pinBar.setVisibility(View.GONE);
        home.addView(pinBar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        // A shadow under the bar once the page scrolls beneath it
        homeScroll.setOnScrollChangeListener((v, x, y, ox, oy) -> {
            pinBar.setElevation(y > 0 ? dp(6) : 0);
            if (onHomeScroll != null) onHomeScroll.run();
        });
        home.addView(homeScroll, sl);
        footBar = new LinearLayout(this);
        footBar.setOrientation(LinearLayout.HORIZONTAL);
        footBar.setBackgroundColor(Emerald.BG);
        footBar.setElevation(dp(8));
        footBar.setPadding(dp(6), dp(4), dp(6), dp(4));
        footBar.setVisibility(View.GONE);
        home.addView(footBar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // The four top-level pages. Hidden on pages you go into (they have a back arrow instead).
        navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setBackgroundColor(Emerald.dark ? Emerald.WIN : Emerald.NAVY);
        navBar.setPadding(dp(4), dp(2), dp(4), dp(2));
        home.addView(navBar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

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
        // The field sits in a frame so the other side's team sheet can lie over it at team preview.
        fieldWrap = new android.widget.FrameLayout(this);
        fieldWrap.addView(fieldBox, new android.widget.FrameLayout.LayoutParams(-1, -2));
        sheetOver = new LinearLayout(this);
        sheetOver.setOrientation(LinearLayout.VERTICAL);
        sheetOver.setGravity(Gravity.CENTER_VERTICAL);
        sheetOver.setVisibility(View.GONE);
        // A sheet shorter than the field covers all of it, with its rows in the middle; a taller one runs on below.
        fieldBox.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (sheetOver.getMinimumHeight() != b - t) sheetOver.setMinimumHeight(b - t);
            if (movesOver.getMinimumHeight() != b - t) movesOver.setMinimumHeight(b - t);
        });
        fieldWrap.addView(sheetOver, new android.widget.FrameLayout.LayoutParams(-1, -2));
        movesOver = new LinearLayout(this);
        movesOver.setOrientation(LinearLayout.VERTICAL);
        movesOver.setGravity(Gravity.CENTER_VERTICAL);
        movesOver.setBackgroundColor(0xB30F1115);
        movesOver.setPadding(dp(8), dp(6), dp(8), dp(6));
        movesOver.setVisibility(View.GONE);
        movesOver.setOnClickListener(v -> { prefs.edit().putBoolean("theirMoves", false).apply(); refresh(); }); // a tap puts it away; ⋮ brings it back
        fieldWrap.addView(movesOver, new android.widget.FrameLayout.LayoutParams(-1, -2));
        sheetPill = Views.text(this, "Team sheet", 12.5f, C_TEXT, true);
        sheetPill.setPadding(dp(11), dp(5), dp(11), dp(5));
        sheetPill.setBackground(Views.ripple(0xD90F1115, 14));
        sheetPill.setVisibility(View.GONE);
        sheetPill.setOnClickListener(v -> { sheetHidden = false; refresh(); });
        android.widget.FrameLayout.LayoutParams pl = new android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        pl.topMargin = dp(8);
        pl.rightMargin = dp(8);
        fieldWrap.addView(sheetPill, pl);
        battleView.addView(fieldWrap, Views.full(-1, 0));

        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(dp(8), 0, dp(8), dp(2));
        battleView.addView(controls, Views.full(-1, 0));
    }

    /** Full-screen panel used for the format picker and the team editor. */
    private void buildOverlay() {
        overlayBox = new LinearLayout(this);
        overlayBox.setOrientation(LinearLayout.VERTICAL);
        overlayBox.setPadding(dp(14), dp(10), dp(14), dp(8));
        overlayBox.setBackgroundColor(Emerald.BG);
        overlayBox.setVisibility(View.GONE);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        overlayTitle = Views.text(this, "", 21, Emerald.dark ? Emerald.TTL : Emerald.NAVY, true);
        overlayTitle.setGravity(Gravity.CENTER_VERTICAL);
        ImageView oback = new ImageView(this);
        oback.setImageResource(R.drawable.ic_back);
        oback.setColorFilter(Emerald.dark ? Emerald.TTL : Emerald.NAVY);
        oback.setPadding(dp(8), dp(10), dp(8), dp(10));
        oback.setBackground(Emerald.rowRipple());
        oback.setContentDescription("Back");
        oback.setOnClickListener(v -> closeOverlay());
        overlayBack = oback;
        head.addView(oback, new LinearLayout.LayoutParams(dp(44), dp(48)));
        head.addView(overlayTitle, Views.weight(1));
        doneBtn = winButton("Done", v -> closeOverlay()); // kept for the theme code; settings apply at once, so it isn't shown
        overlayBox.addView(head, Views.full(48, 0));

        overlaySearch = field("Search formats", false);
        if (Emerald.dark) overlaySearch.setBackground(Views.round(Emerald.BTN, 10)); // on the page, not in a card: needs its own fill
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
        teamIn.setBackground(null); // the card around it is the frame: no box inside a box
        teamIn.setPadding(dp(2), dp(4), dp(2), dp(4));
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
        optGroup = null;
        List<String> sel = Formats.home(prefs);

        if (overlay != OV_PICK) {
            renderModeOptions();
            sectionHeader("Home screen");
            addOpt(optionRow("Formats", sel.size() + " on home ›", null, v -> openFormatPicker()));
            renderOptions();
            versionFooter();
            return;
        }

        LinearLayout dg = groupCard();
        addRow(dg, optionRow("Doubles formats only", null, doublesOnly, v -> { doublesOnly = !doublesOnly; renderFormatList(); }));
        overlayList.addView(dg, Views.full(-1, 0));

        if (!sel.isEmpty()) {
            sectionHeader("On your home screen");
            // One row per format: a handle (hold the row and drag to reorder), the name, and ✕ to take it off.
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            List<View> rows = new ArrayList<>();
            for (int i = 0; i < sel.size(); i++) {
                String id = sel.get(i);
                LinearLayout row = Emerald.hrow(this);
                row.setBackground(Emerald.button(Emerald.WIN));
                row.setPadding(dp(12), 0, dp(4), 0);
                TextView grip = Views.text(this, "≡", 20, Emerald.DIM, false);
                grip.setContentDescription("Hold and drag to reorder");
                row.addView(grip, new LinearLayout.LayoutParams(dp(26), -2));
                TextView nm = Views.text(this, Formats.name(id), 15, Emerald.TTL, true);
                nm.setSingleLine();
                nm.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(nm, textWeight());
                TextView x = Views.text(this, "✕", 15, Emerald.DIM, true);
                x.setGravity(Gravity.CENTER);
                x.setBackground(Emerald.rowRipple());
                x.setContentDescription("Remove " + Formats.name(id) + " from the home screen");
                x.setOnClickListener(v -> {
                    List<String> s2 = Formats.home(prefs);
                    s2.remove(id);
                    Formats.setHome(prefs, s2);
                    renderFormatList();
                });
                row.addView(x, new LinearLayout.LayoutParams(dp(44), dp(44)));
                box.addView(row, Views.full(48, i == 0 ? 0 : 6));
                rows.add(row);
            }
            overlayList.addView(box, Views.full(-1, 0));
            if (sel.size() > 1) {
                TextView how = Emerald.dim(this, "Hold a format and drag it to change the order.", 12.5f);
                how.setPadding(dp(4), 0, 0, 0);
                overlayList.addView(how, Views.full(-1, 6));
                DragSort.attach(box, overlayScroll, rows, order -> {
                    List<String> now = Formats.home(prefs);
                    if (now.size() != order.length) return;
                    List<String> out = new ArrayList<>();
                    for (int o : order) out.add(now.get(o));
                    Formats.setHome(prefs, out);
                    renderFormatList();
                });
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
        if (!groups.isEmpty()) sectionHeader(q.isEmpty() ? "Add a format" : "Matches");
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

    /**
     * The options, in short groups. Anything with two states is a switch (also the ones Showdown words as
     * Show / Hide); a row that opens something ends in a chevron; the two volumes are sliders.
     */
    private void renderOptions() {
        sectionHeader("Display");
        switchRow("Dark theme", "dark", true, false, () -> applyTheme(opt("dark", true)));
        switchRow("Vibration (the buzz on a long press, and the timer warnings)", "vibration", true, false, () -> {
            Views.haptics = opt("vibration", true);
            main.post(() -> Views.applyHaptics(getWindow().getDecorView()));
        });
        if (Views.haptics) switchRow("Tap feedback (a light tick when you tap a button)", "tapHaptic", false, false, () -> Views.tapHaptics = opt("tapHaptic", false));

        sectionHeader("Scene and sound");
        switchRow("Battle scene (the animated battle; off shows compact cards)", "anim", true, false, () -> { if (animOn()) { warmScene(); replayScene(); } });
        switchRow("Fast animations (shorter moves and messages)", "fastAnim", false, false, this::sendSceneOpts);
        sliderRow("Music volume", "musicVol");
        sliderRow("Sound effects", "seVol");

        sectionHeader("Timer");
        switchRow("Start the timer (turns it on at the start of every battle)", "timer", false, false, () -> {
            if (opt("timer", false) && battle != null && !battle.ended && battle.request != null && timerRooms.add(battle.room))
                send(battle.room + "|/timer on");
        });
        if (Views.haptics) switchRow("Timer warning (vibrate at 30 s and 10 s left)", "timerBuzz", true, false, null);

        sectionHeader("Helpers above the moves");
        switchRow("Turn summary (what changed last turn)", "turnSummary", false, false, null);
        switchRow("Damage estimates (on the moves; hold a move for details)", "calc", true, false, null);
        switchRow("Speed check (who moves first)", "speedCheck", true, false, null);

        sectionHeader("When a battle ends");
        switchRow("Rematch button (offer and answer rematches)", "rematch", true, false, null);
        switchRow("Add friend button", "addFriend", true, false, null);
        switchRow("Search again (finds another battle in the same format by itself)", "findAgain", false, false, null);

        sectionHeader("Log and chat");
        switchRow("Compact battle log (one line per action during a turn; Full log keeps Showdown's wording)", "compactLog", false, false, null);
        switchRow("Detailed battle log (targets, HP left, odds, field and more beside Showdown's wording in the full log)", "richLog", true, false, null);
        switchRow("Chat box (the text field and Send under the battle log)", "chatBox", true, false, null);
        switchRow("Nicknames (off shows species names)", "ignoreNicks", false, true, this::sendSceneOpts);
        switchRow("Opponent's name and chat", "ignoreOpp", false, true, this::sendSceneOpts);
        switchRow("Spectators' chat", "ignoreSpects", false, true, this::sendSceneOpts);
        switchRow("Battle chat (off hides all chat in the log)", "hideChat", false, true, this::sendSceneOpts);
        switchRow("Streaming (hides your name on screen)", "streaming", false, false, this::sendSceneOpts);
        switchRow("Messages from bots (ladder bots may message or challenge you)", "allowBots", true, false, () -> { if (named) send("|/noreply " + (opt("allowBots", true) ? "/allowbots" : "/blockbots")); });

        sectionHeader("Replays");
        switchRow("Save replays (a file after each battle)", "replaySave", false, false, null);
        addOpt(optionRow("Replay folder", ReplayFiles.folderLabel(this, prefs) + " ›", null, v -> pickReplayFolder()));
        if (ReplayFiles.tree(prefs) != null)
            addOpt(optionRow("Use the app folder instead", null, null, v -> {
                prefs.edit().remove("replayTree").apply();
                renderFormatList();
            }));
        switchRow("Upload replays (to replay.pokemonshowdown.com)", "replayUpload", false, false, null);

        sectionHeader("Alerts");
        switchRow("Notifications (your move and battle over, while the app is in the background)", "notify", false, false, () -> {
            if (opt("notify", false)) Notify.askPermission(this);
        });
        switchRow("Alert sound (when a battle starts)", "alertSound", false, false, null);
        if (Views.haptics) switchRow("Battle start vibration (two short pulses when a battle starts)", "startBuzz", true, false, null);
        switchRow("Background battles (stay connected in other apps; shows a quiet notification)", "bgBattles", true, false, this::syncService);

        sectionHeader("Account");
        switchRow("Stay signed in", "staySignedIn", true, false, () -> { if (!opt("staySignedIn", true)) prefs.edit().remove("sid").apply(); });
    }

    // ---- full backup (Backup: one zip of the settings and data files) ----

    private void fullBackup() {
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("application/zip")
                .putExtra(android.content.Intent.EXTRA_TITLE, "Showdown Lite backup " + new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date()) + ".zip");
        try { startActivityForResult(i, REQ_FULL_BACKUP); } catch (Exception e) { notice("No file picker on this phone."); }
    }

    private void fullRestore() {
        if (battle != null && !battle.ended) { notice("Finish your battle first."); return; }
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(android.content.Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"});
        try { startActivityForResult(i, REQ_FULL_RESTORE); } catch (Exception e) { notice("No file picker on this phone."); }
    }

    private static String plural(int n, String one) { return n + " " + one + (n == 1 ? "" : "s"); }

    private void writeFullBackup(android.net.Uri uri) {
        java.util.Map<String, ?> all = new java.util.HashMap<>(prefs.getAll());
        int teams = Teams.all(prefs).size(), battles = History.all(prefs).size();
        String ver = appVersion();
        String made = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(new java.util.Date());
        java.io.File dir = getFilesDir();
        new Thread(() -> {
            String m;
            History.flush(); // a change made a moment ago is in the file before it is copied
            try (java.io.OutputStream o = getContentResolver().openOutputStream(uri, "wt")) {
                if (o == null) throw new java.io.IOException("can't write there");
                Backup.write(o, all, dir, ver, made);
                m = "Backed up " + plural(teams, "team") + " and " + plural(battles, "battle") + ".";
            } catch (Exception e) { m = "Couldn't save the backup: " + e.getMessage(); }
            String mm = m;
            main.post(() -> notice(mm));
        }, "full-backup").start();
    }

    private void readFullBackup(android.net.Uri uri) {
        new Thread(() -> {
            Backup.Data data = null;
            String err = null;
            try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new java.io.IOException("it can't be opened");
                data = Backup.read(in);
            } catch (Exception e) { err = e.getMessage(); }
            Backup.Data d = data;
            String e2 = err;
            main.post(() -> {
                if (destroyed) return;
                if (d == null) { notice("Couldn't use that file: " + e2 + "."); return; }
                new Sheet(this)
                        .setTitle("Restore this backup?")
                        .setMessage("Backup" + (d.made.isEmpty() ? "" : " from " + d.made) + (d.app.isEmpty() ? "" : ", version " + d.app) + ":\n"
                                + plural(d.teams(), "team") + " and " + plural(d.battles(), "battle") + ".\n\n"
                                + "On this phone now:\n" + plural(Teams.all(prefs).size(), "team") + " and " + plural(History.all(prefs).size(), "battle") + ".\n\n"
                                + "Everything on this phone is replaced by the backup: teams, notes, history, game plans and options. "
                                + "Your sign-in and saved replay files stay. The app then restarts.")
                        .setPositiveButton("Restore", (dl, x) -> applyFullBackup(d))
                        .setNegativeButton("Cancel", null).show();
            });
        }, "full-restore").start();
    }

    /** Replaces the data files and settings with the backup's, then restarts the app so nothing held in memory is written back over them. */
    private void applyFullBackup(Backup.Data d) {
        if (battle != null && !battle.ended) { notice("Finish your battle first."); return; }
        java.io.File dir = getFilesDir();
        android.content.Context app = getApplicationContext();
        new Thread(() -> {
            try {
                Backup.restoreFiles(d, dir);
            } catch (Exception e) {
                String m = "Couldn't restore: " + e.getMessage() + ". Nothing was changed.";
                main.post(() -> notice(m));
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
            e.commit(); // on disk before the restart
            android.content.Intent i = app.getPackageManager().getLaunchIntentForPackage(app.getPackageName());
            if (i != null) {
                i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
                app.startActivity(i);
            }
            System.exit(0);
        }, "full-restore-apply").start();
    }

    /** The app's version, what changed, updates, and the usage data behind the "Most used" lists. */
    private void versionFooter() {
        sectionHeader("Your data");
        addOpt(optionRow("Back up everything to a file (teams, notes, history, game plans and options)", "›", null, v -> fullBackup()));
        addOpt(optionRow("Restore everything from a backup file", "›", null, v -> fullRestore()));
        sectionHeader("About");
        View about = optionRow("Showdown Lite", appVersion(), null, null);
        about.setClickable(false);
        addOpt(about);
        addOpt(optionRow("What's new (the list of changes, version by version)", "›", null,
                v -> openUrl("https://github.com/pizzacatz/showdown-lite/blob/main/CHANGELOG.md")));
        if (update != null) addOpt(updateWindow());
        else addOpt(optionRow("Check for updates", updateStatus != null ? updateStatus : "›", null,
                v -> checkForUpdate(true)));
        switchRow("Check for updates on start (once an hour at most)", "autoUpdate", true, false, null);
        String um = Dex.usageMonth();
        String when = um;
        try {
            java.util.Date d = new java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.US).parse(um);
            if (d != null) when = new java.text.SimpleDateFormat("MMMM yyyy", java.util.Locale.US).format(d);
        } catch (Exception ignored) { }
        addOpt(optionRow("Usage data (" + (when.isEmpty() ? "what" : when + ": what") + " the Most used lists and default sets come from)",
                usageStatus != null ? usageStatus : "Update", null, v -> {
                    usageStatus = "Checking…";
                    renderFormatList();
                    Dex.refreshUsage(this, m -> main.post(() -> {
                        usageStatus = m;
                        prefs.edit().putLong("usageCheckedAt", System.currentTimeMillis()).apply();
                        if (overlay != OV_NONE) renderFormatList();
                    }));
                }));
    }

    /** A switch for a yes/no setting. invert: the stored flag means the opposite (Showdown's "ignore…" options). */
    private void switchRow(String label, String key, boolean def, boolean invert, Runnable after) {
        addOpt(optionRow(label, null, opt(key, def) ^ invert, x -> {
            prefs.edit().putBoolean(key, !opt(key, def)).apply();
            if (after != null) after.run();
            renderFormatList();
            refresh();
        }));
    }

    /** A volume: label, a slider from off to 100% in steps of 5, and the figure. */
    private void sliderRow(String label, String key) {
        LinearLayout r = Emerald.hrow(this);
        r.setPadding(dp(16), dp(4), dp(14), dp(4));
        r.setMinimumHeight(dp(52));
        TextView t = Views.text(this, label, 15, Emerald.TTL, false);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        r.addView(t, new LinearLayout.LayoutParams(dp(112), -2));
        android.widget.SeekBar bar = new android.widget.SeekBar(this);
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
        TextView val = Views.text(this, v0 == 0 ? "Off" : v0 + "%", 14, Emerald.DIM, false);
        val.setGravity(Gravity.END);
        r.addView(val, new LinearLayout.LayoutParams(dp(44), -2));
        bar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar sb, int p2, boolean user) {
                if (!user) return;
                prefs.edit().putInt(key, p2 * 5).apply();
                val.setText(p2 == 0 ? "Off" : p2 * 5 + "%");
                sendSceneOpts();
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar sb) { }
            @Override public void onStopTrackingTouch(android.widget.SeekBar sb) { }
        });
        addOpt(r);
    }

    private String usageStatus;

    /**
     * Showdown's usage stats come out monthly: check for a newer usage.tsv every 3 days, quietly (the team
     * editor's defaults and sorting and the battle tooltips use it).
     */
    private void autoRefreshUsage() {
        long last = prefs.getLong("usageCheckedAt", 0), now = System.currentTimeMillis();
        if (now - last < 3L * 24 * 3600 * 1000) return;
        prefs.edit().putLong("usageCheckedAt", now).apply();
        Dex.refreshUsage(this, m -> { if (m.startsWith("Updated")) main.post(() -> notice("Usage stats u" + m.substring(1) + ".")); });
    }

    /** Adds a settings row to the current section's card (rows share one card, split by thin lines). */
    private void addOpt(View row) {
        if (optGroup == null) { overlayList.addView(row, Views.full(-1, 6)); return; }
        addRow(optGroup, row);
    }

    /**
     * A settings row: label on the left; a value (or a switch, when on != null) on the right. A label
     * written "Title (explanation)" shows the explanation as a smaller second line.
     */
    private View optionRow(String label, String value, Boolean on, View.OnClickListener l) {
        String sub = "";
        java.util.regex.Matcher pm = java.util.regex.Pattern.compile("^(.*?) \\((.*)\\)$").matcher(label);
        if (pm.find()) { label = pm.group(1); sub = pm.group(2); sub = Character.toUpperCase(sub.charAt(0)) + sub.substring(1); }
        LinearLayout r = Emerald.hrow(this);
        r.setBackground(Emerald.rowRipple());
        r.setPadding(dp(16), dp(8), dp(14), dp(8));
        r.setMinimumHeight(dp(52));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = Views.text(this, label, 15, Emerald.TTL, false);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        col.addView(t);
        if (!sub.isEmpty()) {
            TextView st = Emerald.dim(this, sub, 12.5f);
            st.setSingleLine(false);
            st.setMaxLines(2);
            col.addView(st, Views.full(-1, 2));
        }
        r.addView(col, textWeight());
        if (on != null) {
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(dp(38), dp(22));
            tl.leftMargin = dp(10);
            r.addView(Emerald.toggle(this, on), tl);
        } else if (value != null) {
            // The same "(explanation)" rule for a value: "On (starts it every battle)" shows just "On".
            // A value ending in "›" opens something: the arrow is drawn as an icon, centred on the row.
            boolean opens = value.endsWith("›");
            if (opens) value = value.substring(0, value.length() - 1).trim();
            int par = value.indexOf(" (");
            if (!value.isEmpty()) {
                TextView v = Views.text(this, par > 0 ? value.substring(0, par) : value, 14, Emerald.DIM, false);
                v.setGravity(Gravity.END);
                v.setPadding(dp(10), 0, 0, 0);
                r.addView(v);
            }
            if (opens) {
                LinearLayout.LayoutParams chp = new LinearLayout.LayoutParams(dp(20), dp(20));
                chp.leftMargin = dp(2);
                r.addView(Views.chevron(this, Emerald.DIM), chp);
            }
        }
        r.setClickable(true);
        r.setFocusable(true);
        r.setOnClickListener(l);
        return r;
    }

    private void sectionHeader(String s) {
        TextView t = Views.text(this, s.toUpperCase(), 11.5f, Emerald.NAVY, true);
        t.setLetterSpacing(0.09f);
        t.setPadding(dp(4), dp(16), 0, dp(4));
        overlayList.addView(t, Views.full(-1, 0));
        if (overlay != OV_PICK) { // Options: this section's rows go in one card
            optGroup = groupCard();
            overlayList.addView(optGroup, Views.full(-1, 0));
        }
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
        syncService();
        if (root == null) return;
        if (!Views.haptics) main.post(() -> Views.applyHaptics(getWindow().getDecorView())); // after this refresh's views exist
        boolean ov = overlay != OV_NONE;
        boolean inBattle = battle != null && !ov;
        boolean logMode = !ov && battle == null && homeMode == M_LOG;
        boolean menu = !ov && battle == null && !logMode;
        topBar.setVisibility(inBattle || logMode ? View.VISIBLE : View.GONE);
        // Chat and log wears the pages' header (back arrow, title at the same height); a battle its own compact bar.
        logBack.setVisibility(logMode ? View.VISIBLE : View.GONE);
        topBar.getLayoutParams().height = dp(logMode ? 62 : 44);
        topBar.setPadding(dp(logMode ? 14 : 12), dp(logMode ? 10 : 0), dp(logMode ? 14 : 6), dp(logMode ? 4 : 0));
        status.setTextSize(logMode ? 21 : 14);
        logView.setHint(logMode ? "Server messages and private chats show here. Type a message or a /command below." : "");
        home.setVisibility(menu ? View.VISIBLE : View.GONE);
        battleView.setVisibility(inBattle ? View.VISIBLE : View.GONE);
        overlayBox.setVisibility(ov ? View.VISIBLE : View.GONE);
        boolean logWasHidden = logScroll.getVisibility() != View.VISIBLE;
        logScroll.setVisibility(inBattle || logMode ? View.VISIBLE : View.GONE);
        logHead.setVisibility(inBattle ? View.VISIBLE : View.GONE);
        if (!inBattle) logFull = false;
        logToggle.setText(logFull ? "Close log" : "Full log");
        controls.setVisibility(logFull ? View.GONE : View.VISIBLE);
        // The small log during a turn is the compact one when that option is on; Full log is always Showdown's wording.
        boolean showB = inBattle && !logFull && opt("compactLog", false) && compact != null;
        if ((logViewB.getVisibility() == View.VISIBLE) != showB) {
            logViewB.setVisibility(showB ? View.VISIBLE : View.GONE);
            logView.setVisibility(showB ? View.GONE : View.VISIBLE);
            logStick = true;
            logScroll.post(() -> logScroll.scrollTo(0, Math.max(0, logBox.getHeight() - logScroll.getHeight())));
        }
        if (logWasHidden && (inBattle || logMode)) {
            // It was hidden while text arrived: re-measure, then show the newest lines.
            logStick = true;
            logView.requestLayout();
            logScroll.post(() -> logScroll.scrollTo(0, Math.max(0, logBox.getHeight() - logScroll.getHeight())));
        }
        chatRow.setVisibility((inBattle || logMode) && opt("chatBox", true) ? View.VISIBLE : View.GONE); // Options → Chat box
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
        else if (battle != null && !battle.foe().name.isEmpty()) s.append("vs ").append(battle.foe().name); // the opponent leads in a battle
        else s.append(username.isEmpty() ? "Showdown Lite" : shownName(username));
        if (battle != null) {
            if (battle.isBestOf()) s.append("  ·  Game ").append(String.valueOf(battle.game)).append(" of ").append(String.valueOf(battle.bestOf));
            if (battle.turn > 0) s.append("  ·  Turn ").append(String.valueOf(battle.turn));
        } else if (searching) s.append("  ·  Searching…");
        updateTimerPill();
        boolean logPage = battle == null && homeMode == M_LOG && overlay == OV_NONE;
        if (logPage) status.setText("Chat and log"); else status.setText(s);
        status.setTextColor(connected || logPage ? C_TEXT : C_DIM);

        if (overlay != OV_NONE) {
            topBtn.setVisibility(View.GONE);
        } else if (battle == null && homeMode == M_LOG) {
            topBtn.setVisibility(View.GONE); // the back arrow at the left is the way out
        } else if (battle != null && !battle.ended) {
            topBtn.setVisibility(View.VISIBLE);
            // Forfeit is in a menu, not a button: it is rarely wanted and easy to hit by mistake.
            topBtn.setText("⋮");
            topBtn.setContentDescription("Battle menu");
            topBtn.setBackground(Views.ripple(C_BTN, 8));
            topBtn.setOnClickListener(v -> battleMenu());
        } else if (battle != null) {
            // After the battle the same menu stays, with Leave in it (the end screen has Back to menu as well)
            topBtn.setVisibility(View.VISIBLE);
            topBtn.setText("⋮");
            topBtn.setContentDescription("Battle menu");
            topBtn.setBackground(Views.ripple(C_BTN, 8));
            topBtn.setOnClickListener(v -> battleMenu());
        } else {
            topBtn.setVisibility(View.VISIBLE);
            topBtn.setText("Options");
            topBtn.setBackground(Views.ripple(C_BTN, 8));
            topBtn.setOnClickListener(v -> openFormats());
        }
    }

    /** The ⋮ menu of a battle. During it: options, their moves, damage calcs, their sheet, forfeit. After it: Leave takes Forfeit's place. */
    private void battleMenu() {
        Battle b = battle;
        if (b == null) return;
        LinearLayout sheet = sheetList(b.foe(), true);
        boolean movesOn = opt("theirMoves", false), over = b.ended;
        List<String> items = new ArrayList<>();
        int md = mode();
        boolean live = !over && b.request != null && Dex.loaded() && !b.request.optBoolean("teamPreview");
        items.add("Options");
        items.add("Mode: " + Train.NAMES[md]);
        int curT = Math.max(1, b.turn);
        boolean isStar = b.started && Marks.starred(Marks.load(this, b.room), curT);
        if (b.started) items.add(isStar ? "Unstar turn " + curT : "Star turn " + curT);
        if (b.started && md != Train.EVENT) items.add("Add a note");
        if (!over && md == Train.STUDY) items.add(movesOn ? "Hide their moves" : "Show their moves");
        if (b.request != null && Dex.loaded() && !b.request.optBoolean("teamPreview") && (over || md == Train.STUDY)) items.add("Damage calcs");
        if (md == Train.STUDY && Dex.loaded() && b.started) items.add("What is known");
        if (sheet != null) items.add("Their team sheet");
        items.add(over ? "Leave" : "Forfeit");
        new Sheet(this).setItems(items.toArray(new String[0]), (d, i) -> {
            String it = items.get(i);
            if (it.equals("Options")) openFormats();
            else if (it.startsWith("Mode: ")) pickMode();
            else if (it.startsWith("Star turn") || it.startsWith("Unstar turn")) starTurn();
            else if (it.equals("Add a note")) noteTurn();
            else if (it.equals("What is known")) showKnown();
            else if (it.endsWith("their moves")) { prefs.edit().putBoolean("theirMoves", !movesOn).apply(); refresh(); }
            else if (it.equals("Damage calcs")) showEndCalcs();
            else if (it.equals("Their team sheet")) new Sheet(this).setTitle(b.foe().name + "'s team sheet").setView(sheet).show();
            else if (it.equals("Leave")) leaveBattle();
            else new Sheet(this).setTitle("Forfeit this battle?").setMessage("You lose the battle.")
                    .setPositiveButton("Forfeit", (d2, w) -> { if (battle != null) send(battle.room + "|/forfeit"); })
                    .setNegativeButton("Cancel", null).show();
        }).show();
    }

    // ================= menu screens (Showdown Advance's window stack) =================
    /** Go to a menu screen with a short fade (Advance: a fade for going somewhere). */
    /** Switch menu screens instantly (no fade: it flashed black between screens). */
    private void go(int mode) {
        hideKeyboard();
        boolean editing = homeMode == M_EDIT || homeMode == M_SET;
        if (editing && mode != M_EDIT && mode != M_SET) autosaveTeam(true);
        homeMode = mode;
        refresh();
        homeScroll.scrollTo(0, 0);
    }

    /** Connections that failed in a row since the last one that opened, and what the last one said. */
    private int connFails;
    private String connWhy = "";
    static final int C_OK = 0, C_TRYING = 1, C_NO_NET = 2, C_SERVER = 3;

    /**
     * Why there is no connection. The phone says whether it has working internet (it checks that itself); if
     * it has, and Showdown has refused twice in a row, the fault is at Showdown's end.
     */
    private int connState() {
        if (connected) return C_OK;
        boolean net = false, checked = false;
        try {
            android.net.ConnectivityManager cm = getSystemService(android.net.ConnectivityManager.class);
            android.net.Network n = cm == null ? null : cm.getActiveNetwork();
            android.net.NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            net = nc != null && nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
            checked = net && nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        } catch (RuntimeException ignored) { net = true; }
        if (!net) return C_NO_NET;
        return checked && connFails >= 2 ? C_SERVER : C_TRYING;
    }

    /** Account's first card while there is no connection: whose end the fault is at, and a way to try again now. */
    private View connCard() {
        int st = connState();
        LinearLayout w = Emerald.win(this);
        LinearLayout h = Emerald.hrow(this);
        View dot = new View(this);
        dot.setBackground(Views.round(Emerald.DOT_RED, 5));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(10), dp(10));
        dl.rightMargin = dp(8);
        h.addView(dot, dl);
        h.addView(Emerald.title(this, st == C_SERVER ? "Showdown is offline" : st == C_NO_NET ? "Your phone is offline" : "Connecting to Showdown…", 16.5f), textWeight());
        w.addView(h);
        TextView what = Emerald.dim(this, st == C_SERVER
                ? "Your phone's internet is working, but the Showdown server has not answered " + connFails + " tries in a row. It is down or restarting. The app keeps trying and connects on its own when it is back."
                : st == C_NO_NET ? "No Wi-Fi or mobile data. The app connects on its own when the phone is back online."
                : "No connection yet. The app keeps trying.", 13);
        what.setSingleLine(false);
        w.addView(what, Views.full(-1, 6));
        if (st == C_SERVER && !connWhy.isEmpty()) {
            TextView why = Emerald.dim(this, "Last answer: " + connWhy, 12);
            why.setSingleLine(false);
            w.addView(why, Views.full(-1, 4));
        }
        if (st != C_NO_NET) w.addView(winButton("Try now", v -> { reconnectIfNeeded(); notice("Trying to connect…"); }), Views.full(46, 12));
        return w;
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
        boolean keep = (homeMode == M_EDIT || homeMode == M_SET || homeMode == M_PLAN || homeMode == M_REPLAYS || homeMode == M_HISTORY || homeMode == M_CHALLENGE || (homeMode == M_ACCOUNT && builtNamed == named && builtConn == connState())) && builtMode == homeMode;
        if (!keep) {
            homeCol.removeAllViews();
            pinBar.removeAllViews();
            pinBar.setVisibility(View.GONE);
            pinBar.setElevation(0);
            footBar.removeAllViews();
            footBar.setVisibility(View.GONE);
            searchTimer = null;
            onHomeScroll = null;
            switch (homeMode) {
                case M_TEAMS: buildTeams(); break;
                case M_EDIT: buildTeamEdit(); break;
                case M_SET: buildSetEdit(); break;
                case M_ACCOUNT: buildAccount(); break;
                case M_CARD: buildCard(); break;
                case M_REPLAYS: buildReplays(); break;
                case M_HISTORY: buildHistory(); break;
                case M_CHALLENGE: buildChallenge(); break;
                case M_MORE: buildMore(); break;
                case M_REPORTS: buildReports(); break;
                case M_PLANS: buildPlans(); break;
                case M_PLAN: buildPlan(); break;
                default: buildMenu();
            }
            alignTop();
            builtMode = homeMode;
            builtNamed = named;
            builtConn = connState();
        }
        updateNav();
    }

    /** The bottom tabs: Battle, Teams, History, Reports, More. */
    private void updateNav() {
        boolean top = homeMode == M_HOME || homeMode == M_TEAMS || homeMode == M_HISTORY || homeMode == M_REPORTS || homeMode == M_MORE
                || homeMode == M_ACCOUNT; // reached from Home's header as well as from More
        navBar.setVisibility(top ? View.VISIBLE : View.GONE);
        navBar.removeAllViews();
        if (!top) return;
        navBar.addView(navButton(R.drawable.ic_battle, "Battle", homeMode == M_HOME, v -> go(M_HOME)), Views.weight(1));
        navBar.addView(navButton(R.drawable.ic_teams, "Teams", homeMode == M_TEAMS, v -> go(M_TEAMS)), Views.weight(1));
        navBar.addView(navButton(R.drawable.ic_history, "History", homeMode == M_HISTORY, v -> go(M_HISTORY)), Views.weight(1));
        navBar.addView(navButton(R.drawable.ic_reports, "Reports", homeMode == M_REPORTS, v -> go(M_REPORTS)), Views.weight(1));
        navBar.addView(navButton(R.drawable.ic_more, "More", homeMode == M_MORE || homeMode == M_ACCOUNT, v -> go(M_MORE)), Views.weight(1));
    }

    private View navButton(int icon, String label, boolean on, View.OnClickListener l) {
        int col = Emerald.dark ? (on ? Emerald.VAL : Emerald.DIM) : (on ? 0xFFFFFFFF : 0xFFB9BEE8);
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER);
        b.setPadding(0, dp(6), 0, dp(5));
        b.setBackground(Emerald.rowRipple());
        ImageView ic = new ImageView(this);
        ic.setImageResource(icon);
        ic.setColorFilter(col);
        b.addView(ic, new LinearLayout.LayoutParams(dp(24), dp(24)));
        TextView t = Views.text(this, label, 11.5f, col, on);
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.topMargin = dp(2);
        b.addView(t, tp);
        b.setContentDescription(label + (on ? ", selected" : ""));
        b.setClickable(true);
        b.setOnClickListener(l);
        b.setMinimumHeight(dp(52));
        return b;
    }

    /** A card that holds rows separated by thin lines (addRow). */
    private LinearLayout groupCard() {
        LinearLayout g = new LinearLayout(this);
        g.setOrientation(LinearLayout.VERTICAL);
        g.setBackground(Emerald.window(Emerald.WIN)); // lists of things to open sit on the darker card, like the team and history cards
        if (!Emerald.dark) g.setPadding(dp(6), dp(6), dp(6), dp(6)); // inside the light theme's frame
        return g;
    }

    private void addRow(LinearLayout group, View row) {
        if (group.getChildCount() > 0) {
            View d = new View(this);
            d.setBackgroundColor(Emerald.dark ? 0xFF343C49 : Emerald.DIVIDER);
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) / 2));
            dl.leftMargin = dp(16);
            group.addView(d, dl);
        }
        group.addView(row, Views.full(-1, 0));
    }

    /** A row for a group card: a title, an optional second line, an optional value, and a chevron when it opens something. */
    private LinearLayout listRow(String title, String sub, String value, View.OnClickListener l) {
        LinearLayout r = Emerald.hrow(this);
        r.setPadding(dp(16), dp(8), dp(12), dp(8));
        r.setMinimumHeight(dp(52));
        r.setBackground(Emerald.rowRipple());
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = Views.text(this, title, 15, Emerald.TTL, false);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        col.addView(t);
        if (sub != null && !sub.isEmpty()) col.addView(Emerald.dim(this, sub, 12.5f), Views.full(-1, 2));
        r.addView(col, textWeight());
        if (value != null && !value.isEmpty()) {
            TextView v = Emerald.dim(this, value, 13.5f);
            v.setPadding(dp(8), 0, 0, 0);
            r.addView(v);
        }
        if (l != null) {
            LinearLayout.LayoutParams chp = new LinearLayout.LayoutParams(dp(20), dp(20));
            chp.leftMargin = dp(4);
            r.addView(Views.chevron(this, Emerald.DIM), chp);
            r.setClickable(true);
            r.setOnClickListener(l);
        }
        return r;
    }

    /** More: everything that isn't Battle, Teams or History. */
    private void buildMore() {
        pageHeader("More", "");
        LinearLayout g = groupCard();
        addRow(g, listRow("Options", "", "", v -> openFormats()));
        addRow(g, listRow("Account", "", named ? shownName(username) : "Not signed in", v -> go(M_ACCOUNT)));
        addRow(g, listRow("Chat and log", "", "", v -> go(M_LOG)));
        addRow(g, listRow("Training scorecard", "", Train.NAMES[mode()] + " mode", v -> showScorecard()));
        addWin(g, 10);
        TextView ver = Emerald.dim(this, "Showdown Lite " + appVersion(), 12.5f);
        ver.setPadding(dp(4), 0, 0, 0);
        homeCol.addView(ver, Views.full(-1, 14));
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

    /** Whether a comma-separated species list has this one, allowing for forms ("Urshifu" at preview, "Urshifu-Rapid-Strike" on the field). */
    private static boolean inCsv(String csv, String sp) {
        if (csv.isEmpty()) return false;
        for (String x : csv.split(",")) if (x.equals(sp) || x.startsWith(sp + "-") || sp.startsWith(x + "-")) return true;
        return false;
    }

    /**
     * Both teams in one strip: one side's Pokémon, "vs", the other's. With team preview, the ones that stayed
     * on the bench are faded and the leads have a line under them (blue for the left side, red for the right).
     */
    private View teamsRow(String leftLabel, String leftCsv, String leftBrought, String leftLeads,
                          String rightLabel, String rightCsv, String rightBrought, String rightLeads) {
        String[] l = leftCsv.isEmpty() ? new String[0] : leftCsv.split(","), r = rightCsv.isEmpty() ? new String[0] : rightCsv.split(",");
        int n = Math.max(4, Math.max(l.length, r.length));
        float wdp = getResources().getDisplayMetrics().widthPixels / getResources().getDisplayMetrics().density;
        // One row per team, so six icons fit at a size you can recognise (the single strip made them 24dp).
        boolean two = true;
        int slot = two ? (int) Math.min(40, (wdp - 28 - 28 - 34) / n) : (int) Math.min(34, (wdp - 28 - 28 - 20) / (2 * n)); // page and card padding, the label
        LinearLayout row = two ? new LinearLayout(this) : Emerald.hrow(this);
        if (two) row.setOrientation(LinearLayout.VERTICAL);
        for (int side = 0; side < 2; side++) {
            String[] sp = side == 0 ? l : r;
            String brought = side == 0 ? leftBrought : rightBrought, leads = side == 0 ? leftLeads : rightLeads;
            LinearLayout g = new LinearLayout(this);
            g.setGravity(two || side == 0 ? Gravity.START | Gravity.CENTER_VERTICAL : Gravity.END);
            if (two) {
                if (sp.length == 0) continue;
                TextView who = Views.text(this, side == 0 ? leftLabel : rightLabel, 10.5f, side == 0 ? PsLog.ME : PsLog.FOE, true);
                g.addView(who, new LinearLayout.LayoutParams(dp(34), -2));
            }
            for (String x : sp) {
                // The tile behind an icon says what it did, and the icon itself is never faded: filled in the
                // side's colour = led, outlined = came in later, no tile = stayed on the bench.
                LinearLayout cell = new LinearLayout(this);
                cell.setGravity(Gravity.CENTER);
                boolean led = inCsv(leads, x), cameIn = !brought.isEmpty() && inCsv(brought, x);
                if (led) cell.setBackground(Views.round(side == 0 ? (Emerald.dark ? 0xFF27406B : 0xFFC9DAFA) : (Emerald.dark ? 0xFF6B2F2C : 0xFFF8CFCB), 9));
                else if (cameIn) {
                    GradientDrawable o = Views.round(0x00000000, 9);
                    o.setStroke(dp(1.5f), Emerald.dark ? 0xFF4A5466 : 0xFF9AA0B5);
                    cell.setBackground(o);
                }
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                Icons.load(iv, x);
                iv.setContentDescription(x + (led ? ", led" : cameIn ? ", came in later" : brought.isEmpty() ? "" : ", stayed on the bench"));
                cell.addView(iv, new LinearLayout.LayoutParams(dp(slot - 6), dp(Math.round((slot - 6) * 0.9f))));
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(dp(slot - 2), dp(Math.round(slot * 0.9f)));
                cp.rightMargin = dp(2);
                g.addView(cell, cp);
            }
            if (two) { row.addView(g, Views.full(-1, side == 0 ? 0 : 2)); continue; }
            row.addView(g, new LinearLayout.LayoutParams(0, -2, 1));
            if (side == 0) {
                TextView vs = Views.text(this, "vs", 10, Emerald.DIM, false);
                vs.setGravity(Gravity.CENTER);
                row.addView(vs, new LinearLayout.LayoutParams(dp(20), -2));
            }
        }
        return row;
    }

    /** "Dec 4 · 10:47 PM"; the year only when it isn't this one. */
    /** "Dec 5", with the year when it isn't this one. */
    private static String dayDate(long t) {
        java.util.Calendar c = java.util.Calendar.getInstance(), now = java.util.Calendar.getInstance();
        c.setTimeInMillis(t);
        return new java.text.SimpleDateFormat(c.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR) ? "MMM d" : "MMM d, yyyy", java.util.Locale.getDefault()).format(new java.util.Date(t));
    }

    private static String shortDate(long t) {
        java.util.Calendar c = java.util.Calendar.getInstance(), now = java.util.Calendar.getInstance();
        c.setTimeInMillis(t);
        String pat = c.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR) ? "MMM d · h:mm a" : "MMM d, yyyy · h:mm a";
        return new java.text.SimpleDateFormat(pat, java.util.Locale.getDefault()).format(new java.util.Date(t));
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

        // ---- title: your name, sized and placed like every other page's title; the connection in words at the right ----
        // The connection is a dot (green online, red offline, grey not signed in); left of it, vibration on or off.
        LinearLayout px = Emerald.hrow(this);
        ImageView vib = new ImageView(this);
        vib.setImageResource(Views.haptics ? R.drawable.ic_vibe : R.drawable.ic_vibe_off);
        vib.setColorFilter(Emerald.dark ? Emerald.TTL : Emerald.NAVY);
        vib.setPadding(dp(9), dp(9), dp(9), dp(9));
        vib.setBackground(Emerald.rowRipple());
        vib.setContentDescription(Views.haptics ? "Vibration is on. Tap to turn it off." : "Vibration is off. Tap to turn it on.");
        vib.setOnClickListener(v -> {
            boolean now = !opt("vibration", true);
            prefs.edit().putBoolean("vibration", now).apply();
            Views.haptics = now;
            main.post(() -> Views.applyHaptics(getWindow().getDecorView()));
            // Turning it on is felt, turning it off is not: the tap tick is skipped for this icon (Views.quiet) and given here.
            if (now) {
                buzz(new long[]{0, 60});
                v.setHapticFeedbackEnabled(true);
                if (Views.tapHaptics) v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY, android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
            }
            notice(now ? "Vibration on" : "Vibration off");
            builtMode = -1;
            refresh();
        });
        Views.quiet = new java.lang.ref.WeakReference<>(vib);
        px.addView(vib, new LinearLayout.LayoutParams(dp(40), dp(40)));
        View dot = new View(this);
        dot.setBackground(Views.round(dotColor(), 5));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(10), dp(10));
        dl.leftMargin = dp(4);
        dl.rightMargin = dp(6);
        px.addView(dot, dl);
        pageHeader(shown != null ? shownName(shown) : "Showdown Lite", "", px);
        View hb = pinBar.getChildAt(0);
        hb.setBackground(Emerald.rowRipple());
        hb.setContentDescription(statusLine() + ". Opens Account.");
        hb.setOnClickListener(v -> go(M_ACCOUNT));
        if (update != null) addWin(updateWindow(), 0);

        // ---- team in use: the very card the Teams page shows, so it doesn't move when you switch tabs ----
        teamRecords = History.byTeam(prefs);
        ImageView chev = Views.chevron(this, Emerald.DIM);
        chev.setPadding(dp(4), dp(3), 0, dp(3)); // in the card's 26dp slot
        LinearLayout tr = team != null ? teamCard(team, true, chev, false, true) : new LinearLayout(this);
        if (team == null) {
            tr.setOrientation(LinearLayout.VERTICAL);
            tr.setBackground(Emerald.button(Emerald.WIN));
            tr.setPadding(dp(14), dp(14), dp(14), dp(14));
            tr.addView(Emerald.title(this, "No team yet", 16.5f));
            tr.addView(Emerald.dim(this, "Tap to add one. Random formats don't need a team.", 12.5f), Views.full(-1, 4));
        }
        tr.setClickable(true);
        tr.setContentDescription("Team in use: " + (team == null ? "none" : team.name) + ". Tap to change.");
        tr.setOnClickListener(v -> { if (Teams.all(prefs).isEmpty()) go(M_TEAMS); else chooseTeam(); });
        addWin(tr, update != null ? 8 : 0);
        addWin(focusCard(), 8);

        // ---- things waiting on you: challenges, a best-of set's next game ----
        LinearLayout bw = Emerald.win(this);
        bw.setPadding(dp(14), dp(2), dp(14), dp(12));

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
        if (battle == null && boReadyCmd != null) {
            bw.addView(Emerald.title(this, "Your best-of set: game " + boNextGame + " is about to start", 15), Views.full(-1, 10));
            if (boReadySent) bw.addView(Emerald.dim(this, "Ready. Waiting for your opponent…", 14), Views.full(-1, 4));
            else bw.addView(winButton("I'm ready", v -> confirmReady()), Views.full(50, 6));
        }
        if (challengeTo != null) {
            String who = challengeTo;
            bw.addView(Emerald.title(this, "Waiting for " + who + " to accept · " + Formats.name(challengeToFmt), 15), Views.full(-1, 10));
            bw.addView(winButton("Cancel challenge", v -> send("|/cancelchallenge " + who)), Views.full(50, 6));
        }

        if (bw.getChildCount() > 0) addWin(bw, 8);

        TextView fl = Emerald.label(this, "Find a match");
        if (!Emerald.dark) fl.setTextColor(Emerald.NAVY);
        fl.setPadding(dp(4), 0, 0, 0);
        homeCol.addView(fl, Views.full(-1, 16));
        if (fmts.isEmpty()) addWin(winButton("Choose formats in Options", v -> openFormats()), 8);
        // The format you played last is the filled one (the first, until you have played).
        // The blue button never moves: it is the first format that is not a best-of set. "Last played" is said in words.
        int hl = -1;
        for (int fi = 0; fi < fmts.size() && hl < 0; fi++) if (!bestOf(fmts.get(fi))) hl = fi;
        for (int fi = 0; fi < fmts.size(); fi++) addWin(formatButton(fmts.get(fi), team, me, fi == hl), 8);

        int nf = Friends.all(prefs).size(), on = Friends.online(prefs);
        if (nf > 0 && System.currentTimeMillis() - friendsAskedAt > 60_000) main.post(this::queryFriends); // keep "N online" fresh
        LinearLayout ch = listRow("Challenge a player", nf == 0 ? "Friends or by name" : on > 0 ? on + " online" : nf + (nf == 1 ? " friend" : " friends"), "", v -> openChallenge(null));
        ch.setBackground(Emerald.button(Emerald.WIN)); // it opens a page; the lighter buttons above start a search
        addWin(ch, 12);
    }

    /** A best-of set (Bo3): its button is green wherever it is in the list. */
    private static boolean bestOf(String id) {
        Formats.F ff = Formats.get(id);
        return id.matches(".*bo\\d+$") || (ff != null && ff.name.matches(".*\\(Bo\\d+\\).*"));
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
        boolean bestOf = bestOf(id);
        b.setBackground(Emerald.button(on ? Emerald.SEARCHING : bestOf ? Emerald.BESTOF : dk ? (first ? Emerald.ACCENT : Emerald.BTN) : Emerald.WIN));
        if (!dk && first && !on && !bestOf) b.setBackground(Emerald.selected(Emerald.WIN)); // light theme: an outline marks it
        b.setPadding(dp(16), dp(10), dp(16), dp(10));
        b.setMinimumHeight(dp(60));
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView ttl = Emerald.title(this, on ? "Cancel search" : Formats.name(id), 17);
        if (dk) ttl.setTextColor(Emerald.ON_FILL);
        left.addView(ttl, Views.full(-1, 0));
        String sub = on ? Formats.name(id) + " · searching"
                : challengeOnly ? "Challenge only"
                : team == null && needsTeam ? "No team yet: tap to add one"
                : (id.equals(prefs.getString("lastFormat", "")) ? "Last played · " : "") + (needsTeam ? "Ladder" : "Random team");
        TextView subv = Emerald.dim(this, sub, 13);
        if (dk) subv.setTextColor(0xC8FFFFFF);
        left.addView(subv, Views.full(-1, 3));
        b.addView(left, Views.weight(1));

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.END);
        // No rating yet: nothing on the right (a row of dashes said nothing).
        right.setVisibility(on || r != null ? View.VISIBLE : View.GONE);
        TextView big = Emerald.value(this, on ? elapsed() : r != null ? String.valueOf(r.elo) : "", 21);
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
            } else if (challengeOnly) openChallenge(id);
            else if (!connected) notice("Offline. Reconnecting; try again in a moment.");
            else {
                if (searching) send("|/cancelsearch");
                search(id);
            }
        });
        return b;
    }

    /** The page title window, with the search chip while a search is running. */
    private void pageHeader(String title, String value) { pageHeader(title, value, null); }

    /**
     * The page title: plain text on the background, the same on every page. Pages you go into (editors,
     * Account, Replays…) pin it above the scrolling page with a back arrow; extra goes at its right end.
     */
    private void pageHeader(String title, String value, View extra) {
        boolean pushed = homeMode == M_EDIT || homeMode == M_SET || homeMode == M_ACCOUNT || homeMode == M_CARD
                || homeMode == M_REPLAYS || homeMode == M_CHALLENGE || homeMode == M_PLANS || homeMode == M_PLAN;
        int ink = Emerald.dark ? Emerald.TTL : Emerald.NAVY;
        LinearLayout h = Emerald.hrow(this);
        h.setMinimumHeight(dp(48));
        TextView ttl = Emerald.title(this, title, 21);
        ttl.setTextColor(ink);
        h.addView(ttl, textWeight());
        if (searching && homeMode != M_HOME) { // Home shows the search on the format itself
            TextView chip = Emerald.value(this, "Searching " + elapsed(), 13);
            searchTimer = null;
            h.addView(chip);
            chip.setOnClickListener(v -> go(M_HOME));
        } else if (!value.isEmpty()) {
            TextView v = Emerald.dim(this, value, 13.5f);
            if (!Emerald.dark) v.setTextColor(Emerald.NAVY);
            h.addView(v);
        }
        if (extra != null) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(40));
            p.leftMargin = dp(10);
            h.addView(extra, p);
        }
        if (pushed) {
            ImageView back = new ImageView(this);
            back.setImageResource(R.drawable.ic_back);
            back.setColorFilter(ink);
            back.setPadding(dp(8), dp(10), dp(8), dp(10));
            back.setBackground(Emerald.rowRipple());
            back.setContentDescription("Back");
            back.setOnClickListener(v -> onBack());
            h.addView(back, 0, new LinearLayout.LayoutParams(dp(44), dp(48)));
            h.setPadding(0, 0, dp(2), 0);
        } else h.setPadding(dp(4), 0, dp(2), 0);
        // Every page's title is pinned in the same bar, so it sits at the same height on all of them.
        pinBar.removeAllViews();
        pinBar.addView(h, Views.full(48, 0));
        pinBar.setVisibility(View.VISIBLE);
    }

    /** Every page's content starts at the same distance under its title. */
    private void alignTop() {
        if (homeCol.getChildCount() > 0 && homeCol.getChildAt(0).getLayoutParams() instanceof LinearLayout.LayoutParams)
            ((LinearLayout.LayoutParams) homeCol.getChildAt(0).getLayoutParams()).topMargin = 0;
    }

    private java.util.Map<String, int[]> teamRecords = new java.util.HashMap<>();

    /** "12–5 · 71% won" (match history, battles with this team's name). */
    private static String teamRecordText(int[] r) {
        int n = r[0] + r[1] + r[2];
        return r[0] + "–" + r[1] + (r[2] > 0 ? "–" + r[2] : "") + " · " + Math.round(100f * r[0] / Math.max(1, n)) + "% won";
    }

    private void buildTeams() {
        teamRecords = History.byTeam(prefs);
        List<Teams.T> list = Teams.all(prefs);
        int inUse = Teams.inUse(prefs);
        // Back up and Restore are rare, so they live in the title's menu.
        ImageView more = new ImageView(this);
        more.setImageResource(R.drawable.ic_dots);
        more.setColorFilter(Emerald.dark ? Emerald.TTL : Emerald.NAVY);
        more.setPadding(dp(8), dp(8), dp(8), dp(8));
        more.setBackground(Emerald.rowRipple());
        more.setContentDescription("Back up or restore teams");
        more.setOnClickListener(v -> {
            new Sheet(this).setItems(new String[]{"Back up all teams to a file", "Restore teams from a file"},
                    (d, i) -> { if (i == 0) backupTeams(); else restoreTeams(); }).show();
        });
        LinearLayout hx = Emerald.hrow(this);
        hx.addView(more, new LinearLayout.LayoutParams(dp(40), dp(40)));
        pageHeader("Teams", "", hx);
        List<View> rows = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            Teams.T t = list.get(i);
            int idx = i;
            // "In use" is a status; "Use" on the others is a button.
            boolean cur = i == inUse;
            TextView pill = Views.text(this, cur ? "IN USE" : "USE", 11, cur ? Emerald.VAL : Emerald.DIM, true);
            pill.setLetterSpacing(0.06f);
            pill.setGravity(Gravity.CENTER);
            pill.setPadding(dp(11), 0, dp(11), 0);
            pill.setBackground(cur ? Views.round((Emerald.VAL & 0x00FFFFFF) | 0x29000000, 13)
                    : new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x40FFFFFF), Views.round(Emerald.dark ? Emerald.BTN : Emerald.INNER, 13), null));
            // This page builds teams: a tap opens the editor. The team in use has the outline it has on Home.
            LinearLayout w = teamCard(t, cur, pill, true, cur);
            if (!cur) {
                pill.setContentDescription("Use " + t.name);
                pill.setOnClickListener(v -> { useTeam(idx); builtMode = -1; refresh(); });
            }
            w.setClickable(true);
            w.setContentDescription(t.name + (cur ? ", in use" : "") + ". Tap to edit.");
            w.setOnClickListener(v -> startEdit(idx, t.name, t.text));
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
            TextView hint = Views.text(this, "Hold and drag a team to reorder.", 12.5f, Emerald.dark ? Emerald.DIM : Emerald.NAVY, false);
            hint.setPadding(dp(4), 0, 0, 0);
            homeCol.addView(hint, Views.full(-1, 10));
        }
        if (list.isEmpty()) {
            TextView t = Views.text(this, "No teams yet. Tap New team to build one, or copy a team's Showdown text or a pokepast.es link and tap Paste.", 15, Emerald.dark ? Emerald.DIM : Emerald.NAVY, false);
            t.setPadding(dp(4), 0, dp(4), 0);
            homeCol.addView(t, Views.full(-1, 14));
        }
        // The two common actions float above the tabs: New is the main one.
        footBar.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        footBar.setPadding(dp(14), dp(6), dp(14), dp(8));
        TextView paste = winButton("Paste", v -> pasteTeam(t -> startEdit(-1, t[0], t[1])));
        paste.setGravity(Gravity.CENTER);
        paste.setContentDescription("Paste a team from the clipboard: Showdown text or a pokepast.es link");
        footBar.addView(paste, new LinearLayout.LayoutParams(dp(92), dp(46)));
        TextView nw = primaryButton("+  New team", v -> startEdit(-1, "", ""));
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(dp(150), dp(46));
        np.leftMargin = dp(8);
        footBar.addView(nw, np);
        footBar.setVisibility(View.VISIBLE);
    }

    private void backupTeams() {
        if (Teams.all(prefs).isEmpty()) { notice("No teams to back up yet."); return; }
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("text/plain")
                .putExtra(android.content.Intent.EXTRA_TITLE, "Showdown Lite teams " + new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date()) + ".txt");
        try { startActivityForResult(i, REQ_BACKUP); } catch (Exception e) { notice("No file picker on this phone."); }
    }

    private void restoreTeams() {
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(android.content.Intent.EXTRA_MIME_TYPES, new String[]{"text/*", "application/octet-stream"});
        try { startActivityForResult(i, REQ_RESTORE); } catch (Exception e) { notice("No file picker on this phone."); }
    }

    /**
     * A team as a card: its name, something at the right (a pill, or a chevron), its six icons and its record.
     * Home and the Teams page both use it, so the team in use looks and sits the same on both.
     */
    private LinearLayout teamCard(Teams.T t, boolean inUse, View right, boolean edit, boolean scroll) {
        LinearLayout w = new LinearLayout(this);
        w.setOrientation(LinearLayout.VERTICAL);
        w.setBackground(inUse ? Emerald.selected(Emerald.WIN) : Emerald.button(Emerald.WIN));
        w.setPadding(dp(14), dp(10), dp(10), dp(10));
        LinearLayout top = Emerald.hrow(this);
        TextView nm = Emerald.title(this, t.name, 16.5f);
        if (scroll) {
            // The team in use: a name too long for the card scrolls through it instead of being cut off.
            nm.setEllipsize(android.text.TextUtils.TruncateAt.MARQUEE);
            nm.setMarqueeRepeatLimit(-1);
            nm.setHorizontalFadingEdgeEnabled(true);
            nm.setSelected(true); // a marquee only runs on a selected view
        }
        top.addView(nm, textWeight());
        if (right != null) top.addView(right, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(26)));
        w.addView(top, Views.full(34, 0));
        w.addView(iconRow(t.sets(), 6), Views.full(46, 2));
        int[] rec = teamRecords.get(t.id);
        TextView rc = Emerald.dim(this, rec != null ? teamRecordText(rec) : "No games with this team yet", 12.5f);
        if (!edit) { w.addView(rc, Views.full(-1, 4)); return w; }
        // On the Teams page the card says where a tap leads.
        LinearLayout bot = Emerald.hrow(this);
        bot.addView(rc, textWeight());
        int ink = Emerald.dark ? Emerald.VAL : Emerald.NAVY;
        ImageView pen = new ImageView(this);
        pen.setImageResource(R.drawable.ic_edit);
        pen.setColorFilter(ink);
        bot.addView(pen, new LinearLayout.LayoutParams(dp(14), dp(14)));
        TextView et = Views.text(this, "Edit", 12.5f, ink, true);
        et.setPadding(dp(4), 0, dp(4), 0);
        bot.addView(et);
        w.addView(bot, Views.full(-1, 4));
        return w;
    }

    /** Puts a team in use; a search that needs a team is cancelled, since it would have used the old one. */
    private void useTeam(int idx) {
        if (Teams.inUse(prefs) == idx) return;
        Teams.setInUse(prefs, idx);
        if (searching && searchingFmt != null && Formats.needsTeam(searchingFmt)) {
            send("|/cancelsearch");
            searching = false;
            searchingFmt = null;
            notice("Search cancelled: the team changed, so it would have used the old one.");
        }
    }

    /** A ring, filled in the middle when it is the chosen one. */
    private android.graphics.drawable.Drawable radio(boolean on) {
        int ink = on ? (Emerald.dark ? Emerald.VAL : Emerald.NAVY) : Emerald.DIM;
        android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
        ring.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        ring.setColor(0);
        ring.setStroke(dp(2), ink);
        if (!on) return ring;
        android.graphics.drawable.GradientDrawable dot = new android.graphics.drawable.GradientDrawable();
        dot.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        dot.setColor(ink);
        android.graphics.drawable.LayerDrawable l = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{ring, dot});
        l.setLayerInset(1, dp(6), dp(6), dp(6), dp(6));
        return l;
    }

    /**
     * Home's team card opens this: a sheet that only chooses. Building, pasting, backing up and
     * reordering live on the Teams page, which the link at the bottom opens.
     */
    private void chooseTeam() {
        List<Teams.T> list = Teams.all(prefs);
        int inUse = Teams.inUse(prefs);
        teamRecords = History.byTeam(prefs);
        android.app.Dialog[] dlg = new android.app.Dialog[1];
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < list.size(); i++) {
            Teams.T t = list.get(i);
            int idx = i;
            boolean cur = i == inUse;
            LinearLayout row = Emerald.hrow(this);
            row.setMinimumHeight(dp(68));
            row.setPadding(dp(10), dp(6), dp(6), dp(6));
            int tint = ((Emerald.dark ? Emerald.VAL : Emerald.NAVY) & 0x00FFFFFF) | 0x1C000000;
            row.setBackground(cur ? Views.ripple(tint, 12) : Emerald.rowRipple());
            LinearLayout left = new LinearLayout(this);
            left.setOrientation(LinearLayout.VERTICAL);
            LinearLayout top = Emerald.hrow(this);
            TextView nm = Views.text(this, t.name, 15.5f, Emerald.TTL, true);
            top.addView(nm, new LinearLayout.LayoutParams(-2, -2, 0));
            int[] rec = teamRecords.get(t.id);
            TextView rc = Emerald.dim(this, rec != null ? teamRecordText(rec) : "No games yet", 12);
            rc.setSingleLine(true);
            rc.setPadding(dp(8), 0, 0, 0);
            top.addView(rc, new LinearLayout.LayoutParams(-2, -2, 0));
            // A long name wraps onto a second line; it is never cut off.
            nm.setMaxWidth(dp(190));
            left.addView(top);
            LinearLayout icons = Emerald.hrow(this);
            List<Team.Set> sets = t.sets();
            for (int k = 0; k < 6; k++) {
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                Icons.load(iv, k < sets.size() ? sets.get(k).species : null);
                icons.addView(iv, new LinearLayout.LayoutParams(dp(38), dp(36)));
            }
            left.addView(icons);
            row.addView(left, textWeight());
            View rd = new View(this);
            rd.setBackground(radio(cur));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(dp(22), dp(22));
            rp.rightMargin = dp(6);
            row.addView(rd, rp);
            row.setClickable(true);
            row.setContentDescription(t.name + (cur ? ", in use" : ". Tap to use."));
            row.setOnClickListener(v -> {
                if (dlg[0] != null) dlg[0].dismiss();
                if (!cur) { useTeam(idx); builtMode = -1; refresh(); }
            });
            col.addView(row, Views.full(-1, i == 0 ? 0 : 2));
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        // More teams than fit scroll inside the sheet, so the link below stays on screen.
        int maxH = getResources().getDisplayMetrics().heightPixels * 55 / 100;
        box.addView(sv, new LinearLayout.LayoutParams(-1, list.size() * dp(70) > maxH ? maxH : -2));
        View line = new View(this);
        line.setBackgroundColor(Emerald.dark ? 0xFF2A313C : Emerald.DIVIDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) / 2));
        lp.topMargin = dp(8);
        box.addView(line, lp);
        int ink = Emerald.dark ? Emerald.VAL : Emerald.NAVY;
        LinearLayout link = Emerald.hrow(this);
        link.setGravity(Gravity.CENTER);
        link.setBackground(Emerald.rowRipple());
        link.addView(Views.text(this, "Edit team", 14.5f, ink, true));
        ImageView ch = Views.chevron(this, ink);
        link.addView(ch, new LinearLayout.LayoutParams(dp(18), dp(18)));
        link.setClickable(true);
        // Straight to the editor of the team in use (the one marked in the list); the Teams tab has the rest.
        boolean has = inUse >= 0 && inUse < list.size();
        link.setContentDescription(has ? "Edit team: opens " + list.get(inUse).name + " in the editor" : "Edit team");
        link.setOnClickListener(v -> {
            if (dlg[0] != null) dlg[0].dismiss();
            if (has) startEdit(inUse, list.get(inUse).name, list.get(inUse).text); else go(M_TEAMS);
        });
        box.addView(link, new LinearLayout.LayoutParams(-1, dp(48)));
        dlg[0] = new Sheet(this).setTitle("Choose a team").setView(box).show();
    }

    /** A footer bar button: an icon over a short label. */
    private View footButton(int icon, String label, View.OnClickListener l) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER);
        b.setPadding(0, dp(6), 0, dp(4));
        b.setBackground(Emerald.rowRipple());
        ImageView ic = new ImageView(this);
        ic.setImageResource(icon);
        ic.setColorFilter(Emerald.VAL);
        b.addView(ic, new LinearLayout.LayoutParams(dp(24), dp(24)));
        TextView t = Views.text(this, label, 12, Emerald.dark ? Emerald.TTL : Emerald.NAVY, true);
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.topMargin = dp(2);
        b.addView(t, tp);
        b.setContentDescription(label);
        b.setClickable(true);
        b.setOnClickListener(l);
        b.setMinimumHeight(dp(52));
        return b;
    }

    /**
     * The clipboard as a team: {name, text}. A pokepast.es link is downloaded first (its title becomes the
     * name); anything else is used as Showdown text.
     */
    private void pasteTeam(java.util.function.Consumer<String[]> got) {
        String c = clipboard();
        String id = Teams.pasteId(c);
        if (id == null) { got.accept(new String[]{"", c}); return; }
        notice("Getting the team from pokepast.es…");
        new Thread(() -> {
            String[] r = null;
            String err = null;
            try { r = Teams.fetchPaste(id); } catch (Exception e) { err = e.getMessage(); }
            String[] rr = r;
            String ee = err;
            main.post(() -> {
                if (destroyed) return;
                if (rr == null || rr[1].isEmpty()) { notice("Couldn't get that pokepast.es team" + (ee != null ? ": " + ee : ".")); return; }
                got.accept(rr);
            });
        }, "pokepaste").start();
    }

    /**
     * Uploads the team to pokepast.es (after asking), copies the link and opens the share sheet. The same
     * text uploaded again reuses its link (prefs "pasteUrls": text hash -> link) instead of a new paste.
     */
    private void sharePaste(String name, String text) {
        String t = text.replace("\r", "").trim();
        if (Team.parse(t).isEmpty()) { notice("Add a Pokémon first: there's no team to share."); return; }
        String title = name.trim().isEmpty() ? "Showdown team" : name.trim();
        String key = Integer.toHexString((title + "\n" + t).hashCode());
        JSONObject known;
        try { known = new JSONObject(prefs.getString("pasteUrls", "{}")); } catch (Exception e) { known = new JSONObject(); }
        String had = known.optString(key, "");
        if (!had.isEmpty()) { shareLink(title, had); return; }
        JSONObject k = known;
        new Sheet(this)
                .setTitle("Share on pokepast.es")
                .setMessage("Upload “" + title + "” to pokepast.es? Anyone with the link can see the whole team. A paste can't be deleted later.")
                .setPositiveButton("Upload", (d, w) -> {
                    notice("Uploading to pokepast.es…");
                    new Thread(() -> {
                        String url = null, err = null;
                        try { url = Teams.uploadPaste(title, t); } catch (Exception e) { err = e.getMessage(); }
                        String u = url, ee = err;
                        main.post(() -> {
                            if (destroyed) return;
                            if (u == null) { notice("Couldn't upload to pokepast.es" + (ee != null ? ": " + ee : ".")); return; }
                            try { k.put(key, u); prefs.edit().putString("pasteUrls", k.toString()).apply(); } catch (Exception ignored) { }
                            shareLink(title, u);
                        });
                    }, "pokepaste-up").start();
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void shareLink(String title, String url) {
        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("pokepaste", url));
        notice("Link copied: " + url);
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                .putExtra(android.content.Intent.EXTRA_SUBJECT, title).putExtra(android.content.Intent.EXTRA_TEXT, url);
        try { startActivity(android.content.Intent.createChooser(i, "Share team")); } catch (Exception ignored) { }
    }

    private void writeBackup(android.net.Uri uri) {
        String text = Teams.backup(Teams.all(prefs));
        int n = Teams.all(prefs).size();
        new Thread(() -> {
            String m;
            try (java.io.OutputStream o = getContentResolver().openOutputStream(uri, "wt")) {
                if (o == null) throw new java.io.IOException("can't write there");
                o.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                m = "Backed up " + n + (n == 1 ? " team." : " teams.");
            } catch (Exception e) { m = "Couldn't save the backup: " + e.getMessage(); }
            String mm = m;
            main.post(() -> notice(mm));
        }, "backup").start();
    }

    private void readBackup(android.net.Uri uri) {
        new Thread(() -> {
            String text = null, err = null;
            try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new java.io.IOException("can't read it");
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) { bo.write(buf, 0, n); if (bo.size() > 4_000_000) throw new java.io.IOException("too big for a team backup"); }
                text = bo.toString("UTF-8");
            } catch (Exception e) { err = e.getMessage(); }
            String t = text, e2 = err;
            main.post(() -> {
                if (destroyed) return;
                if (t == null) { notice("Couldn't read that file: " + e2); return; }
                List<Teams.T> found = Teams.parseBackup(t, "Restored team");
                List<Teams.T> have = Teams.all(prefs);
                List<Teams.T> add = new ArrayList<>();
                int same = 0;
                for (Teams.T f : found) {
                    boolean dup = false;
                    for (Teams.T h : have) if (h.text.trim().equals(f.text.trim()) && h.name.equals(f.name)) dup = true;
                    if (dup) same++; else add.add(f);
                }
                if (found.isEmpty()) { notice("No teams found in that file."); return; }
                if (add.isEmpty()) { notice("All " + found.size() + " teams in that file are already here."); return; }
                new Sheet(this)
                        .setMessage("Add " + add.size() + (add.size() == 1 ? " team" : " teams") + " from this backup?"
                                + (same > 0 ? "\n\n" + same + " already here will be skipped." : "") + "\n\nYour current teams stay as they are.")
                        .setPositiveButton("Add", (d, x) -> {
                            List<Teams.T> l = Teams.all(prefs);
                            l.addAll(0, add); // restored teams go to the top, like new ones
                            Teams.save(prefs, l); // the team in use is remembered by id, so it stays in use
                            notice("Added " + add.size() + (add.size() == 1 ? " team." : " teams."));
                            builtMode = -1;
                            refresh();
                        })
                        .setNegativeButton("Cancel", null).show();
            });
        }, "restore").start();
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
        List<Teams.T> all = Teams.all(prefs);
        editNotes = idx >= 0 && idx < all.size() ? all.get(idx).notes : "";
        teamIn.setText(text);
        editSp = Team.looksLikeStatPoints(Team.parse(text));
        go(M_EDIT);
    }

    /** The team page: a card per Pokémon (tap to edit it), the stats mode, and the Showdown text. */
    private void buildTeamEdit() {
        List<Teams.T> list = Teams.all(prefs);
        boolean existing = editIndex >= 0 && editIndex < list.size();
        LinearLayout extra = Emerald.hrow(this);
        TextView more = Views.text(this, "⋮", 22, Emerald.TTL, true);
        more.setGravity(Gravity.CENTER);
        more.setBackground(Emerald.rowRipple());
        more.setContentDescription("More team options");
        more.setOnClickListener(v -> teamMenu(v, existing));
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(dp(36), dp(44));
        mp.leftMargin = dp(4);
        extra.addView(more, mp);
        // As VGC Dex: the team's name is the title; tap it to rename. Changes save when you leave.
        String shownName = editName.trim().isEmpty() ? "New team" : editName.trim();
        teamNameIn = null;
        pageHeader(shownName, "", extra);
        if (pinBar.getChildCount() > 0 && pinBar.getChildAt(0) instanceof LinearLayout) {
            LinearLayout h = (LinearLayout) pinBar.getChildAt(0);
            for (int i = 0; i < h.getChildCount(); i++) {
                View c = h.getChildAt(i);
                if (c instanceof TextView && shownName.contentEquals(((TextView) c).getText())) {
                    TextView tv = (TextView) c;
                    tv.setSingleLine();
                    tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    tv.setBackground(Emerald.rowRipple());
                    tv.setContentDescription("Team name: " + shownName + ". Tap to rename.");
                    tv.setOnClickListener(v -> renameTeam());
                    break;
                }
            }
        }
        int[] rec = existing ? History.byTeam(prefs).get(list.get(editIndex).id) : null;
        if (rec != null) homeCol.addView(Emerald.dim(this, "Record with this team: " + teamRecordText(rec), 13), Views.full(-1, 2));

        // Pokémon: one card each, plus Add
        // No window around the cards: they span the page like the cards on every other page.
        LinearLayout mons = new LinearLayout(this);
        mons.setOrientation(LinearLayout.VERTICAL);
        addWin(mons, 0);
        // Notes: your own words on the team (the plan, what it struggles with), saved with it.
        LinearLayout nw = Emerald.win(this);
        EditText notesIn = field("How the team plays, what to remember…", false);
        notesIn.setSingleLine(false);
        notesIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        notesIn.setGravity(Gravity.TOP | Gravity.START);
        notesIn.setMinLines(3);
        notesIn.setMaxLines(Integer.MAX_VALUE); // grows with the text, so none of it is cut off
        notesIn.setPadding(dp(12), dp(10), dp(12), dp(10));
        notesIn.setLineSpacing(dp(2), 1f);
        notesIn.setText(editNotes);
        notesIn.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence q, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence q, int a, int b, int c) { }
            @Override public void afterTextChanged(android.text.Editable q) { editNotes = q.toString(); }
        });
        nw.addView(notesIn, Views.full(-1, 0));
        homeCol.addView(section("Notes", "teNotes", nw, true), Views.full(-1, 14));
        addWin(nw, 4);

        LinearLayout cov = Emerald.win(this);
        homeCol.addView(section("Type coverage", "teCov", cov, false), Views.full(-1, 14));
        addWin(cov, 4);

        // Stat Points vs EVs is read from the text (Team.looksLikeStatPoints), with no control: Champions
        // teams are Stat Points; a classic EV team (a stat over 32 or over 66 in all) still gets the right math.
        modeUpd = null;

        LinearLayout tw = Emerald.win(this);
        if (teamIn.getParent() != null) ((android.view.ViewGroup) teamIn.getParent()).removeView(teamIn);
        teamIn.setMinLines(10);
        teamIn.setMaxLines(Integer.MAX_VALUE); // grows with the team, so the page scrolls through all of it
        tw.addView(teamIn, Views.full(-1, 6));
        LinearLayout row = Emerald.hrow(this);
        row.addView(winButton("Paste", v -> pasteTeam(r -> {
            String t = r[1];
            editSp = Team.looksLikeStatPoints(Team.parse(t));
            teamIn.setText(t);
            if (!r[0].isEmpty() && editName.trim().isEmpty()) { editName = r[0]; builtMode = -1; refresh(); }
            if (modeUpd != null) modeUpd.run();
        })), Views.weight(1));
        LinearLayout.LayoutParams cp = Views.weight(1);
        cp.leftMargin = dp(10);
        row.addView(winButton("Copy", v -> copyTeamText()), cp);
        LinearLayout.LayoutParams cp2 = Views.weight(1);
        cp2.leftMargin = dp(10);
        row.addView(winButton("Clear", v -> teamIn.setText("")), cp2);
        tw.addView(row, Views.full(50, 12));
        homeCol.addView(section("Showdown text", "teText", tw, false), Views.full(-1, 10));
        addWin(tw, 4);

        teamInfoUpd = () -> {
            drawMembers(mons);
            drawCoverage(cov);
            if (!prefs.getBoolean("teCov", false)) cov.setVisibility(View.GONE); // collapsed
        };
        teamInfoUpd.run();
        // Check team, Copy, Share, Duplicate and Delete are in the app bar's ⋮ menu.
    }

    /** A collapsible section header ("▸ Type coverage"); open/closed is remembered under key. */
    private View section(String label, String key, View body, boolean def) {
        LinearLayout h = Emerald.hrow(this);
        h.setPadding(dp(4), dp(6), dp(4), dp(6));
        h.setBackground(Emerald.rowRipple());
        TextView arrow = Views.text(this, "", 13, Emerald.dark ? Emerald.DIM : Emerald.NAVY, true);
        h.addView(arrow, new LinearLayout.LayoutParams(dp(18), -2));
        TextView t = Views.text(this, label.toUpperCase(java.util.Locale.ROOT), 12.5f, Emerald.dark ? Emerald.DIM : Emerald.NAVY, true);
        t.setLetterSpacing(0.06f);
        h.addView(t);
        Runnable apply = () -> {
            boolean open = prefs.getBoolean(key, def);
            arrow.setText(open ? "▾" : "▸");
            body.setVisibility(open && (!"teCov".equals(key) || Coverage.of(Team.parse(teamIn.getText().toString())).members > 0) ? View.VISIBLE : View.GONE);
        };
        h.setOnClickListener(v -> { prefs.edit().putBoolean(key, !prefs.getBoolean(key, def)).apply(); apply.run(); });
        h.post(apply);
        return h;
    }

    private void renameTeam() {
        EditText in = field("Team name", false);
        in.setText(editName);
        in.setSelection(in.getText().length());
        android.widget.FrameLayout f = new android.widget.FrameLayout(this);
        f.addView(in, new android.widget.FrameLayout.LayoutParams(-1, dp(46)));
        new Sheet(this)
                .setTitle("Rename team").setView(f)
                .setPositiveButton("Rename", (d, x) -> {
                    editName = in.getText().toString().trim();
                    builtMode = -1;
                    refresh();
                })
                .setNegativeButton("Cancel", null).show();
        in.requestFocus();
    }

    /**
     * Saves the team being edited when you leave the editor (no Save button). Only when something changed:
     * an edited team keeps its place and whether it's in use; a new team goes to the top and becomes the
     * one in use, as Save did. A team with no Pokémon isn't saved (a new one is just dropped).
     */
    private void autosaveTeam(boolean tell) {
        String text = teamIn.getText().toString().trim();
        if (Team.parse(text).isEmpty()) return;
        List<Teams.T> list = Teams.all(prefs);
        String name = editName.trim();
        if (editIndex >= 0 && editIndex < list.size()) {
            Teams.T t = list.get(editIndex);
            if (name.isEmpty()) name = t.name;
            if (t.text.trim().equals(text) && t.name.equals(name) && t.notes.equals(editNotes.trim())) return;
            t.name = name;
            t.text = text;
            t.notes = editNotes.trim();
            Teams.save(prefs, list);
        } else {
            if (name.isEmpty()) name = "Team " + (list.size() + 1);
            Teams.T nt = new Teams.T(name, text);
            nt.notes = editNotes.trim();
            list.add(0, nt); // the newest team goes to the top
            Teams.save(prefs, list);
            Teams.setInUse(prefs, 0);
            editIndex = 0;
        }
        editName = name;
        if (tell) notice("Saved “" + name + "”.");
    }

    private void copyTeamText() {
        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("team", teamIn.getText().toString()));
        notice("Copied the team's Showdown text.");
    }

    /** The app bar's ⋮ menu: what used to be the buttons under the team. */
    private void teamMenu(View anchor, boolean existing) {
        List<String> names = new ArrayList<>(java.util.Arrays.asList("Check legality", "Copy Showdown text", "Share on pokepast.es"));
        if (existing) { names.add("Duplicate team"); names.add("Delete team"); }
        new Sheet(this).setItems(names.toArray(new String[0]), (d, i) -> {
            switch (i) {
                case 0: checkTeam(teamIn.getText().toString()); break;
                case 1: copyTeamText(); break;
                case 2: sharePaste(editName, teamIn.getText().toString()); break;
                case 3: duplicateTeam(); break;
                case 4: deleteTeam(); break;
            }
        }).show();
    }

    private void duplicateTeam() {
        if (!persistTeam()) return; // the copy includes unsaved edits, and so does the original
        List<Teams.T> l = Teams.all(prefs);
        if (editIndex < 0 || editIndex >= l.size()) return;
        Teams.T src = l.get(editIndex);
        Teams.T copy = new Teams.T(src.name + " (copy)", src.text);
        copy.notes = src.notes;
        copy.head = src.head; // its own team from here on, starting from the version the original was last played with
        l.add(0, copy); // the newest team goes to the top
        Teams.save(prefs, l); // the team in use is remembered by id, so it stays in use
        notice("Copied: now editing “" + src.name + " (copy)”.");
        startEdit(0, src.name + " (copy)", src.text);
        builtMode = -1;
        refresh();
    }

    private void deleteTeam() {
        List<Teams.T> list = Teams.all(prefs);
        if (editIndex < 0 || editIndex >= list.size()) return;
        new Sheet(this)
                .setTitle("Delete team?")
                .setMessage("“" + list.get(editIndex).name + "” will be removed.")
                .setPositiveButton("Delete", (d, x) -> {
                    List<Teams.T> l2 = Teams.all(prefs);
                    if (editIndex >= 0 && editIndex < l2.size()) {
                        int u = Teams.inUse(prefs); // read before the list gets shorter: inUse() clamps to the list's size
                        l2.remove(editIndex);
                        Teams.save(prefs, l2);
                        Teams.setInUse(prefs, Teams.inUseAfterDelete(u, editIndex));
                    }
                    editIndex = -1;
                    teamIn.setText(""); // nothing left for the autosave on leaving
                    go(M_TEAMS);
                })
                .setNegativeButton("Cancel", null).show();
    }

    /** Team page → Type coverage: weak / resist counts per attacking type, the main problems, and missing coverage. */
    private void drawCoverage(LinearLayout box) {
        box.removeAllViews();
        List<Team.Set> sets = Team.parse(teamIn.getText().toString());
        Coverage.Result r = Coverage.of(sets);
        if (r.members == 0) { box.setVisibility(View.GONE); return; }
        box.setVisibility(View.VISIBLE);
        // What the two numbers are, said once, in the numbers' own colours.
        SpannableStringBuilder key = new SpannableStringBuilder("");
        int k0 = key.length();
        key.append("weak");
        key.setSpan(new ForegroundColorSpan(0xFFE5484D), k0, key.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        key.append(" / ");
        k0 = key.length();
        key.append("resist");
        key.setSpan(new ForegroundColorSpan(0xFF2E9E4F), k0, key.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        key.append("  ·  number of your Pokémon");
        TextView kt = Emerald.dim(this, "", 12);
        kt.setText(key);
        box.addView(kt);
        for (int row = 0; row < 6; row++) {
            LinearLayout line = Emerald.hrow(this);
            for (int c = 0; c < 3; c++) {
                int t = row * 3 + c;
                LinearLayout cell = Emerald.hrow(this);
                TextView chip = Views.text(this, Coverage.TYPES[t], 11, Color.WHITE, true);
                chip.setGravity(Gravity.CENTER);
                chip.setSingleLine();
                android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
                bg.setColor(Views.darken(Dex.typeColor(Coverage.TYPES[t]), 0.8f));
                bg.setCornerRadius(dp(4));
                chip.setBackground(bg);
                cell.addView(chip, new LinearLayout.LayoutParams(dp(58), dp(22)));
                int wk = r.weak[t], rs = r.resist[t];
                boolean bad = wk >= 3 || (wk >= 2 && rs == 0);
                SpannableStringBuilder sb = new SpannableStringBuilder();
                sb.append(String.valueOf(wk));
                sb.setSpan(new ForegroundColorSpan(bad ? 0xFFE5484D : wk > rs ? 0xFFE0A030 : Emerald.TTL), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.append(" / ");
                int st = sb.length();
                sb.append(String.valueOf(rs));
                sb.setSpan(new ForegroundColorSpan(rs > 0 ? 0xFF2E9E4F : Emerald.DIM), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                TextView v = Views.text(this, "", 13, Emerald.TTL, true);
                v.setText(sb);
                v.setPadding(dp(6), 0, 0, 0);
                cell.addView(v);
                if (!bad && wk <= rs) v.setAlpha(0.45f); // nothing to worry about: the numbers fade, the type stays readable
                line.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
            }
            box.addView(line, Views.full(-1, 5));
        }
        String warn = Coverage.warnings(r);
        if (!warn.isEmpty()) {
            TextView w = Views.text(this, "Watch out: " + warn, 13, 0xFFE5484D, false);
            box.addView(w, Views.full(-1, 8));
        }
        if (!r.anyAttack) return;
        TextView off = Emerald.dim(this, r.noSuperEffective.isEmpty() ? "Your moves hit every type super-effectively."
                : "No super-effective move against: " + String.join(", ", r.noSuperEffective), 13);
        off.setSingleLine(false);
        box.addView(off, Views.full(-1, 6));
    }

    /** Team page → Check team: the server validates the team for a format (/utm, then /vtm); its answer comes as a popup. */
    private long teamCheckAt;

    private void checkTeam(String text) {
        List<Team.Set> sets = Team.parse(text);
        if (sets.isEmpty()) { notice("Add a Pokémon first."); return; }
        if (!connected) { notice("Not connected to the server yet."); return; }
        if (searching) { notice("Cancel the search first: checking a team changes the team the search would use."); return; }
        List<String> fmts = new ArrayList<>();
        for (String f : Formats.home(prefs)) if (Formats.needsTeam(f)) fmts.add(f);
        if (fmts.isEmpty()) { notice("Add a format that needs a team on the home screen (Options → Formats) first."); return; }
        java.util.function.Consumer<String> run = f -> {
            send("|/utm " + Team.toJson(sets));
            send("|/vtm " + f);
            teamCheckAt = System.currentTimeMillis();
        };
        if (fmts.size() == 1) { run.accept(fmts.get(0)); return; }
        String[] names = new String[fmts.size()];
        for (int i = 0; i < names.length; i++) names[i] = Formats.name(fmts.get(i));
        new Sheet(this)
                .setTitle("Check the team for")
                .setItems(names, (d, i) -> run.accept(fmts.get(i)))
                .setNegativeButton("Cancel", null).show();
    }

    /** The team page's Pokémon cards: icon, name, item, ability, moves and final stats; tap to edit. */
    private void drawMembers(LinearLayout box) {
        box.removeAllViews();
        List<Team.Set> sets = Team.parse(teamIn.getText().toString());
        // Text that can't be Stat Points (a stat over 32, or over 66 in all) is EVs.
        if (editSp && !Team.looksLikeStatPoints(sets)) { editSp = false; if (modeUpd != null) modeUpd.run(); }
        // A full team needs no count; leaving the label out keeps all six cards on one screen.
        if (sets.size() < 6) box.addView(Emerald.label(this, "Pokémon · " + sets.size() + " of 6"));
        List<View> cards = new ArrayList<>();
        for (int i = 0; i < sets.size(); i++) {
            Team.Set st = sets.get(i);
            int idx = i;
            // Compact card (about 88dp, so six fit on one screen): icon, name + item chip + ⋮, ability · nature;
            // the moves on one line; then the six final stats in one strip.
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(Emerald.button(Emerald.WIN)); // a card you open: the darker surface, like the team cards
            card.setPadding(dp(10), dp(6), dp(4), dp(7));
            LinearLayout top = Emerald.hrow(this);
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            Icons.load(iv, st.species);
            top.addView(iv, new LinearLayout.LayoutParams(dp(40), dp(34)));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            String nick = st.name.isEmpty() || st.name.equals(st.species) ? "" : st.name + " · ";
            LinearLayout head = Emerald.hrow(this);
            TextView ttl = Emerald.title(this, nick + st.species, 14.5f);
            ttl.setSingleLine();
            ttl.setEllipsize(android.text.TextUtils.TruncateAt.END);
            head.addView(ttl, new LinearLayout.LayoutParams(0, -2, 1));
            if (!st.item.isEmpty()) {
                TextView chip = Views.text(this, st.item, 11, Emerald.DIM, false);
                chip.setSingleLine();
                GradientDrawable cb = new GradientDrawable();
                cb.setColor(Emerald.dark ? 0xFF323A47 : Emerald.INNER);
                cb.setCornerRadius(dp(10));
                chip.setBackground(cb);
                chip.setPadding(dp(7), dp(1), dp(7), dp(2));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
                clp.leftMargin = dp(6);
                head.addView(chip, clp);
            }
            TextView dots = Views.text(this, "⋮", 18, Emerald.DIM, true);
            dots.setGravity(Gravity.CENTER);
            dots.setBackground(Emerald.rowRipple());
            dots.setContentDescription("Slot options");
            dots.setOnClickListener(v -> slotMenu(v, idx));
            head.addView(dots, new LinearLayout.LayoutParams(dp(30), dp(24)));
            col.addView(head);
            TextView sub = Emerald.dim(this, (st.ability.isEmpty() ? "" : st.ability + " · ") + (st.nature.isEmpty() ? "Serious" : st.nature), 11.5f);
            sub.setSingleLine();
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(sub);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.leftMargin = dp(8);
            top.addView(col, lp);
            card.addView(top);
            StringBuilder mv = new StringBuilder();
            for (String m : st.moves) { if (mv.length() > 0) mv.append(" · "); mv.append(m); }
            if (mv.length() > 0) {
                // A hairline under the header: the moves and stats below it run the card's full width on purpose.
                View r0 = new View(this);
                r0.setBackgroundColor(Emerald.dark ? 0xFF343C49 : Emerald.DIVIDER);
                LinearLayout.LayoutParams r0p = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) / 2));
                r0p.topMargin = dp(4); r0p.bottomMargin = dp(1); r0p.rightMargin = dp(6);
                card.addView(r0, r0p);
                TextView mvt = Views.text(this, mv.toString(), 11.5f, Emerald.TTL, false);
                mvt.setSingleLine();
                mvt.setEllipsize(android.text.TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-1, -2);
                mlp.topMargin = dp(2); mlp.rightMargin = dp(6);
                card.addView(mvt, mlp);
            }
            Dex.Mon mon = Dex.mon(st.species);
            if (mon != null) {
                View rule = new View(this);
                rule.setBackgroundColor(Emerald.dark ? 0xFF343C49 : Emerald.DIVIDER);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) / 2));
                rlp.topMargin = dp(4); rlp.bottomMargin = dp(3); rlp.rightMargin = dp(6);
                card.addView(rule, rlp);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
                slp.rightMargin = dp(6);
                card.addView(statGrid(Team.finalStats(mon.base, st, editSp), Team.natureStats(st.nature), st.evs), slp);
            }

            card.setClickable(true);
            card.setOnClickListener(v -> openSet(idx));
            box.addView(card, Views.full(-1, 6));
            cards.add(card);
        }
        DragSort.attach(box, homeScroll, cards, order -> {
            List<Team.Set> now = Team.parse(teamIn.getText().toString());
            if (now.size() != order.length) return;
            List<Team.Set> out = new ArrayList<>();
            for (int o : order) out.add(now.get(o));
            teamIn.setText(Team.export(out)); // redraws the cards in the new order
        });
        for (int i = sets.size(); i < 6; i++) {
            TextView add = winButton("+  Add member", v -> SetEditor.pickSpecies(this, editSp, name -> {
                List<Team.Set> t = Team.parse(teamIn.getText().toString());
                Team.Set ns = new Team.Set();
                if (!t.isEmpty()) ns.level = t.get(0).level;
                t.add(ns);
                SetEditor.newPokemon(ns, name, editSp, t); // its most used set on Showdown
                teamIn.setText(Team.export(t));
                openSet(t.size() - 1);
            }));
            add.setTextColor(Emerald.VAL);
            box.addView(add, Views.full(48, 8));
        }
    }

    /** A member's ⋮ menu: Edit, Move up/down, Remove. */
    private void slotMenu(View anchor, int idx) {
        List<Team.Set> t = Team.parse(teamIn.getText().toString());
        List<String> names = new ArrayList<>();
        List<Integer> ids = new ArrayList<>();
        names.add("Edit"); ids.add(1);
        if (idx > 0) { names.add("Move up"); ids.add(2); }
        if (idx < t.size() - 1) { names.add("Move down"); ids.add(3); }
        names.add("Replace"); ids.add(5);
        names.add("Remove from team"); ids.add(4);
        String title = idx < t.size() ? (t.get(idx).name.isEmpty() ? t.get(idx).species : t.get(idx).name) : null;
        new Sheet(this).setTitle(title).setItems(names.toArray(new String[0]), (dlg, which) -> slotAction(idx, ids.get(which))).show();
    }

    private boolean slotAction(int idx, int action) {
        {
            List<Team.Set> now = Team.parse(teamIn.getText().toString());
            if (idx >= now.size()) return true;
            switch (action) {
                case 1: openSet(idx); return true;
                case 2: java.util.Collections.swap(now, idx, idx - 1); break;
                case 3: java.util.Collections.swap(now, idx, idx + 1); break;
                case 4: {
                    String who = now.get(idx).name.isEmpty() ? now.get(idx).species : now.get(idx).name;
                    new Sheet(this)
                            .setMessage("Remove " + who + " from the team?")
                            .setPositiveButton("Remove", (d, x) -> {
                                List<Team.Set> cur = Team.parse(teamIn.getText().toString());
                                if (idx < cur.size()) { cur.remove(idx); teamIn.setText(Team.export(cur)); }
                            })
                            .setNegativeButton("Cancel", null).show();
                    return true;
                }
                case 5: // a new Pokémon in this slot, starting on its most used set (as Add does)
                    SetEditor.pickSpecies(this, editSp, name -> {
                        List<Team.Set> cur = Team.parse(teamIn.getText().toString());
                        if (idx >= cur.size()) return;
                        Team.Set ns = new Team.Set();
                        ns.level = cur.get(idx).level;
                        cur.set(idx, ns);
                        SetEditor.newPokemon(ns, name, editSp, cur);
                        teamIn.setText(Team.export(cur));
                        openSet(idx);
                    });
                    return true;
            }
            teamIn.setText(Team.export(now));
            return true;
        }
    }

    /**
     * Final stats in one strip of six equal columns: HP 202  Atk 183▲  Def 110  SpA 90▼  SpD 112  Spe 80.
     * A stat with points (or EVs) in it, or raised by the nature, is green; one the nature lowers is red.
     * Only the nature's two stats carry an arrow.
     */
    private View statGrid(int[] st, int[] nat, int[] evs) {
        LinearLayout row = Emerald.hrow(this);
        for (int i = 0; i < 6; i++) {
            boolean upS = i > 0 && nat[0] == i, downS = i > 0 && nat[1] == i;
            boolean invested = evs != null && evs[i] > 0;
            int col = invested || upS ? SetEditor.up() : downS ? SetEditor.down() : Emerald.TTL;
            android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
            String name = Team.STAT_NAMES[i] + " ";
            sb.append(name);
            sb.setSpan(new android.text.style.ForegroundColorSpan(Emerald.DIM), 0, name.length(), 0);
            sb.setSpan(new android.text.style.RelativeSizeSpan(0.78f), 0, name.length(), 0);
            int v0 = sb.length();
            sb.append(String.valueOf(st[i]));
            sb.setSpan(new android.text.style.ForegroundColorSpan(col), v0, sb.length(), 0);
            sb.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), v0, sb.length(), 0);
            if (upS || downS) {
                int a0 = sb.length();
                sb.append(upS ? "▲" : "▼");
                sb.setSpan(new android.text.style.ForegroundColorSpan(upS ? SetEditor.up() : SetEditor.down()), a0, sb.length(), 0);
                sb.setSpan(new android.text.style.RelativeSizeSpan(0.7f), a0, sb.length(), 0);
            }
            TextView cell = Views.text(this, "", 11.5f, Emerald.TTL, false); // six fit across a 360dp screen
            cell.setText(sb);
            cell.setSingleLine();
            row.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
        }
        return row;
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
                alignTop();
                homeScroll.post(() -> homeScroll.scrollTo(0, y));
            }
            @Override public void done() { go(M_EDIT); }
        }, idx);
        go(M_SET);
    }

    private void buildSetEdit() {
        pageHeader(setEditor == null ? "Edit Pokémon" : setEditor.title(), "");
        if (setEditor != null) setEditor.build();
    }


    /** Saves the team being edited (and makes it the one in use), staying on the page. */
    private boolean persistTeam() {
        String text = teamIn.getText().toString().trim();
        if (Team.parse(text).isEmpty()) { notice("No Pokémon found in that text. Export from Showdown's teambuilder and paste it."); return false; }
        List<Teams.T> list = Teams.all(prefs);
        String name = editName.trim();
        if (name.isEmpty()) name = "Team " + (list.size() + (editIndex >= 0 ? 0 : 1));
        int idx;
        if (editIndex >= 0 && editIndex < list.size()) { list.get(editIndex).name = name; list.get(editIndex).text = text; list.get(editIndex).notes = editNotes.trim(); idx = editIndex; }
        else { Teams.T nt = new Teams.T(name, text); nt.notes = editNotes.trim(); list.add(0, nt); idx = 0; } // the newest team goes to the top
        Teams.save(prefs, list);
        Teams.setInUse(prefs, idx);
        editIndex = idx; // a new team is now a saved one: later saves update it
        return true;
    }

    private void buildAccount() {
        pageHeader(named ? "Account" : "Sign in", "");
        if (!connected) addWin(connCard(), 4);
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
            addWin(w, connected ? 4 : 12);
            // Ratings (the old Trainer card), on the same page.
            LinearLayout rw = Emerald.win(this);
            rw.addView(Emerald.label(this, "Ratings"));
            String me = Login.toId(username);
            for (String id : Formats.home(prefs)) {
                Ratings.R r = Ratings.get(me, id);
                LinearLayout row = Emerald.hrow(this);
                TextView fn = Emerald.title(this, Formats.name(id), 15);
                fn.setSingleLine();
                fn.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(fn, textWeight());
                // Unrated is grey: only a real rating gets the value colour.
                row.addView(r == null ? Emerald.dim(this, "Unrated", 14)
                        : Emerald.value(this, r.elo + " Elo · " + String.format(java.util.Locale.US, "%.1f", r.gxe) + " GXE · " + r.w + "–" + r.l, 14));
                rw.addView(row, Views.full(36, 4));
            }
            addWin(rw, 12);
            return;
        } else {
            for (EditText e : new EditText[]{nameIn, passIn}) if (e.getParent() != null) ((android.view.ViewGroup) e.getParent()).removeView(e);
            if (loginInfo.getParent() != null) ((android.view.ViewGroup) loginInfo.getParent()).removeView(loginInfo);
            w.addView(Emerald.label(this, "Name"));
            w.addView(nameIn, Views.full(46, 6));
            w.addView(Emerald.label(this, "Password"), Views.full(-1, 12));
            w.addView(passIn, Views.full(46, 6));
            w.addView(Emerald.dim(this, "Leave it empty for a name that isn't registered.", 12.5f), Views.full(-1, 6));
            w.addView(loginInfo, Views.full(-1, 8));
            w.addView(primaryButton("Sign in", v -> onLoginClicked()), Views.full(48, 10));
        }
        addWin(w, connected ? 4 : 12);
    }

    /** The replays page's filters: the search text and All / Won / Lost (0/1/2). */
    private String replayQuery = "";
    private int replayResult = 0;

    private void buildReplays() {
        pageHeader("Saved replays", "");
        TextView where = Emerald.dim(this, "Folder: " + ReplayFiles.folderLabel(this, prefs)
                + (opt("replaySave", false) ? "" : "  ·  saving is off (Options)"), 13);
        where.setSingleLine(false);
        homeCol.addView(where, Views.full(-1, 10));
        EditText q = field("Search: player, Pokémon or format", false);
        q.setText(replayQuery);
        if (Emerald.dark) q.setBackground(Views.round(Emerald.BTN, 10)); // on the page, not in a card: needs its own fill
        homeCol.addView(q, Views.full(46, 10));
        LinearLayout chips = new LinearLayout(this);
        homeCol.addView(chips, Views.full(-2, 8));
        TextView count = Emerald.dim(this, "", 13);
        homeCol.addView(count, Views.full(-1, 8));
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        homeCol.addView(list, Views.full(-1, 0));
        TextView loading = Emerald.dim(this, "Loading…", 14);
        list.addView(loading, Views.full(-1, 12));
        new Thread(() -> {
            List<ReplayFiles.Item> items = ReplayFiles.list(this, prefs);
            org.json.JSONObject cache;
            try { cache = new org.json.JSONObject(prefs.getString("replayIdx", "{}")); } catch (Exception e) { cache = new org.json.JSONObject(); }
            int before = cache.length();
            List<ReplayFiles.Info> infos = new ArrayList<>();
            for (ReplayFiles.Item it : items) infos.add(ReplayFiles.info(this, prefs, it, cache));
            // forget files that are gone, save what was read
            org.json.JSONObject keep = new org.json.JSONObject();
            for (ReplayFiles.Item it : items) { org.json.JSONObject o = cache.optJSONObject(it.name); if (o != null) try { keep.put(it.name, o); } catch (Exception ignored) { } }
            if (keep.length() != before || cache.length() != keep.length()) prefs.edit().putString("replayIdx", keep.toString()).apply();
            main.post(() -> {
                if (homeMode != M_REPLAYS) return;
                list.removeAllViews();
                if (items.isEmpty()) {
                    TextView t = Views.text(this, "No replays in this folder yet. Turn on Save replays in Options, then finish a battle.", 15, Emerald.NAVY, false);
                    list.addView(t, Views.full(-1, 12));
                    q.setVisibility(View.GONE);
                    return;
                }
                java.text.DateFormat df = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT);
                String me = Login.toId(username == null ? "" : username);
                List<View> rows = new ArrayList<>();
                for (int k = 0; k < items.size(); k++) {
                    ReplayFiles.Item it = items.get(k);
                    ReplayFiles.Info in = infos.get(k);
                    LinearLayout w = new LinearLayout(this);
                    w.setOrientation(LinearLayout.VERTICAL);
                    w.setBackground(Emerald.button(Emerald.WIN));
                    w.setPadding(dp(16), dp(10), dp(16), dp(10));
                    String title = it.name.replaceFirst("(?i)\\.html$", "").replaceFirst("^\\d{4}-\\d\\d-\\d\\d \\d\\d-\\d\\d ", "");
                    boolean mine = !me.isEmpty() && (Login.toId(in.p1).equals(me) || Login.toId(in.p2).equals(me));
                    String res = in.winner.isEmpty() || !mine ? "" : Login.toId(in.winner).equals(me) ? "Won" : "Lost";
                    // The same row as History: "Lost vs jinoj", then the format and the date (not the file's name).
                    int dash = title.indexOf(" - ");
                    String fmtName = dash > 0 ? title.substring(0, dash) : "";
                    String p1 = in.p1, p2 = in.p2;
                    if (p1.isEmpty() && dash > 0) { // a file whose players couldn't be read: its name still says who played
                        String[] vs = title.substring(dash + 3).split(" vs ", 2);
                        if (vs.length == 2) { p1 = vs[0]; p2 = vs[1]; mine = !me.isEmpty() && (Login.toId(p1).equals(me) || Login.toId(p2).equals(me)); }
                    }
                    String foeName = !mine ? "" : Login.toId(p1).equals(me) ? p2 : p1;
                    fmtName = fmtName.replaceFirst("^Gen 9 Champions ", "Champions · ").replaceFirst("^Gen 9 ", "");
                    LinearLayout top = Emerald.hrow(this);
                    if (!res.isEmpty()) top.addView(Views.text(this, res + "  ", 16, res.equals("Won") ? 0xFF2E9E4F : 0xFFE5484D, true));
                    TextView tt = Emerald.title(this, mine ? "vs " + foeName : p1.isEmpty() ? title : p1 + " vs " + p2, 16);
                    tt.setSingleLine();
                    tt.setEllipsize(TextUtils.TruncateAt.END);
                    top.addView(tt, textWeight());
                    w.addView(top);
                    String sub = (fmtName.isEmpty() ? "" : fmtName + "  ·  ") + (it.time > 0 ? shortDate(it.time) : "")
                            + (in.turns > 0 ? "  ·  " + in.turns + (in.turns == 1 ? " turn" : " turns") : "")
                            + (in.winner.isEmpty() ? "  ·  no result saved" : "");
                    if (!sub.isEmpty()) {
                        TextView st2 = Emerald.dim(this, sub, 13);
                        st2.setSingleLine(false); // the date wraps under a long format name instead of being cut off
                        w.addView(st2, Views.full(-1, 3));
                    }
                    // Both teams, as in History: your side at the left when you played, else player 1.
                    int ls = mine && Login.toId(p2).equals(me) ? 1 : 0;
                    if (!in.teamCsv(0).isEmpty() || !in.teamCsv(1).isEmpty())
                        w.addView(teamsRow(mine ? "You" : "P1", in.teamCsv(ls), in.broughtCsv(ls), String.join(",", in.leads[ls]),
                                mine ? "Foe" : "P2", in.teamCsv(1 - ls), in.broughtCsv(1 - ls), String.join(",", in.leads[1 - ls])), Views.full(-1, 6));
                    w.setTag(new Object[]{(title + " " + in.search()).toLowerCase(java.util.Locale.ROOT), res});
                    w.setClickable(true);
                    w.setOnClickListener(v -> openReplay(it.uri, History.lookup(prefs, null, it.name)));
                    w.setOnLongClickListener(v -> {
                        new Sheet(this)
                                .setMessage("Delete this replay?\n\n" + title)
                                .setPositiveButton("Delete", (d, x) -> {
                                    if (!ReplayFiles.delete(this, it.uri)) notice("Couldn't delete it.");
                                    builtMode = -1;
                                    refresh();
                                })
                                .setNegativeButton("Cancel", null).show();
                        return true;
                    });
                    list.addView(w, Views.full(-1, 12));
                    rows.add(w);
                }
                Runnable filter = () -> {
                    String[] words = replayQuery.trim().toLowerCase(java.util.Locale.ROOT).split("\\s+");
                    int n = 0;
                    for (View r : rows) {
                        Object[] tag = (Object[]) r.getTag();
                        String hay = (String) tag[0], res = (String) tag[1];
                        boolean ok = replayResult == 0 || (replayResult == 1 ? res.equals("Won") : res.equals("Lost"));
                        for (String wd : words) if (!wd.isEmpty() && !hay.contains(wd) && !hay.replace("-", " ").contains(wd)) ok = false;
                        r.setVisibility(ok ? View.VISIBLE : View.GONE);
                        if (ok) n++;
                    }
                    count.setText(n == rows.size() ? rows.size() + (rows.size() == 1 ? " replay" : " replays") : n + " of " + rows.size() + " replays");
                };
                Runnable[] drawChips = new Runnable[1];
                drawChips[0] = () -> {
                    chips.removeAllViews();
                    chips.addView(chipRow(java.util.Arrays.asList("All", "Won", "Lost"), replayResult, i -> {
                        replayResult = i;
                        drawChips[0].run();
                        filter.run();
                    }));
                };
                drawChips[0].run();
                q.addTextChangedListener(new TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence x, int a2, int b2, int c2) { }
                    @Override public void onTextChanged(CharSequence x, int a2, int b2, int c2) { }
                    @Override public void afterTextChanged(Editable e) { replayQuery = e.toString(); filter.run(); }
                });
                filter.run();
            });
        }, "replay-list").start();
    }

    /** The match history page's format filter ("" = all formats), its search text and All / Won / Lost (0/1/2). */
    private String histFmt = "";
    private String histQuery = "";
    private int histResult = 0;

    /** A row of filter chips (like the pickers' sort chips); onPick gets the chosen index. */
    private View chipRow(List<String> names, int sel, java.util.function.IntConsumer onPick) { return chipRow(names, sel, onPick, 12, 8); }

    /** padDp and gapDp: the five reasons for a loss are set a little closer so the last one isn't cut off. */
    private View chipRow(List<String> names, int sel, java.util.function.IntConsumer onPick, int padDp, int gapDp) {
        LinearLayout row = Emerald.hrow(this);
        for (int i = 0; i < names.size(); i++) {
            int ix = i;
            boolean on = i == sel;
            // A filter is not an action: the chosen chip is tinted and outlined, not filled like a primary button.
            int acc = Emerald.ACCENT == Emerald.WIN ? Emerald.VAL : Emerald.ACCENT;
            TextView t = Views.text(this, names.get(i), 13, on ? (Emerald.dark ? 0xFF9DBDFF : acc) : Emerald.TTL, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(padDp), 0, dp(padDp), 0);
            GradientDrawable cg = Views.round(on ? (Emerald.dark ? 0xFF1E2C47 : 0xFFE3EAFB) : Emerald.BTN == Emerald.WIN ? Emerald.FIELD : Emerald.BTN, 16);
            if (on) cg.setStroke(dp(1), acc);
            t.setBackground(cg);
            t.setOnClickListener(v -> onPick.accept(ix));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(32));
            if (i > 0) p.leftMargin = dp(gapDp);
            row.addView(t, p);
        }
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(row);
        return hs;
    }

    private static String record(int w, int l, int t) {
        int n = w + l;
        return w + "–" + l + (t > 0 ? "–" + t : "") + (n > 0 ? "  ·  " + Math.round(100f * w / n) + "% won" : "");
    }

    /** Account → Match history: your record per format and team, your Elo over time, and every battle. */
    private void buildHistory() {
        List<History.E> all = History.all(prefs);
        pageHeader("History", all.size() + (all.size() == 1 ? " battle" : " battles"));
        if (all.isEmpty()) {
            TextView t = Views.text(this, "No battles yet. Every battle you finish from now on shows up here, with your Elo after it on rated ladders.", 15, Emerald.dark ? Emerald.DIM : Emerald.NAVY, false);
            homeCol.addView(t, Views.full(-1, 12));
            LinearLayout files = groupCard();
            addRow(files, listRow("Saved replay files", "", "", v -> go(M_REPLAYS)));
            addWin(files, 16);
            return;
        }
        // Formats, most played first
        java.util.LinkedHashMap<String, Integer> count = new java.util.LinkedHashMap<>();
        java.util.Map<String, String> names = new java.util.HashMap<>();
        for (History.E e : all) { count.merge(e.format, 1, Integer::sum); if (!names.containsKey(e.format)) names.put(e.format, e.fmtName()); }
        List<String> fmts = new ArrayList<>(count.keySet());
        fmts.sort((a, b) -> count.get(b) - count.get(a));
        if (!histFmt.isEmpty() && !count.containsKey(histFmt)) histFmt = "";
        if (fmts.size() == 1) histFmt = fmts.get(0);
        List<String> chipNames = new ArrayList<>();
        if (fmts.size() > 1) chipNames.add("All formats");
        for (String f : fmts) chipNames.add(names.get(f));
        int sel = fmts.size() > 1 ? (histFmt.isEmpty() ? 0 : fmts.indexOf(histFmt) + 1) : 0;
        homeCol.addView(chipRow(chipNames, sel, i -> {
            histFmt = fmts.size() > 1 ? (i == 0 ? "" : fmts.get(i - 1)) : fmts.get(0);
            builtMode = -1;
            refresh();
        }), Views.full(-2, 10));

        List<History.E> list = new ArrayList<>();
        for (History.E e : all) if (histFmt.isEmpty() || e.format.equals(histFmt)) list.add(e);
        int w = 0, l = 0, t = 0, w10 = 0, l10 = 0;
        for (int i = 0; i < list.size(); i++) {
            char r = list.get(i).result;
            if (r == 'W') w++; else if (r == 'L') l++; else t++;
            if (i < 10) { if (r == 'W') w10++; else if (r == 'L') l10++; }
        }
        LinearLayout sw = Emerald.win(this);
        sw.addView(Emerald.label(this, "Record"));
        sw.addView(Emerald.value(this, record(w, l, t), 20), Views.full(-1, 4));
        if (list.size() > 10) sw.addView(Emerald.dim(this, "Last 10: " + record(w10, l10, 0), 14), Views.full(-1, 4));
        addWin(sw, 12);

        // Elo over time (rated battles of one format)
        boolean anyRated = false;
        for (History.E e : list) if (e.gamesBefore >= 0 || e.elo >= 0) anyRated = true;
        if (!histFmt.isEmpty() && anyRated) {
            List<Integer> elo = new ArrayList<>();
            for (int i = list.size() - 1; i >= 0; i--) if (list.get(i).elo >= 0) elo.add(list.get(i).elo);
            LinearLayout ew = Emerald.win(this);
            ew.addView(Emerald.label(this, "Elo"));
            if (elo.size() >= 2) {
                int[] a = new int[elo.size()];
                for (int i = 0; i < a.length; i++) a[i] = elo.get(i);
                int d = a[a.length - 1] - a[0];
                ew.addView(Emerald.value(this, a[a.length - 1] + "  (" + (d >= 0 ? "+" : "") + d + " over " + a.length + " rated battles)", 16), Views.full(-1, 4));
                ew.addView(new EloChart(this, a), Views.full(150, 8));
            } else {
                TextView note = Emerald.dim(this, elo.isEmpty() ? "Your Elo shows here once pokemonshowdown.com has the new rating; the chart appears after two rated battles."
                        : "Elo " + elo.get(0) + ". The chart appears after one more rated battle.", 14);
                note.setSingleLine(false);
                ew.addView(note, Views.full(-1, 4));
            }
            addWin(ew, 12);
        }

        // Battles, newest first: a search box and All / Won / Lost above them, as in Saved replay files
        homeCol.addView(Emerald.label(this, "Battles"), Views.full(-1, 18));
        EditText hq = field("Search: player, Pokémon, team or format", false);
        if (Emerald.dark) hq.setBackground(Views.round(Emerald.BTN, 10));
        hq.setText(histQuery);
        homeCol.addView(hq, Views.full(46, 8));
        LinearLayout hChips = new LinearLayout(this);
        homeCol.addView(hChips, Views.full(-2, 8));
        TextView hCount = Emerald.dim(this, "", 13);
        homeCol.addView(hCount, Views.full(-1, 8));
        boolean anyTeams = false;
        for (History.E e : list) if (!e.mine.isEmpty()) { anyTeams = true; break; }
        if (anyTeams) {
            TextView key = Emerald.dim(this, "Behind an icon: a filled tile led, an outlined tile came in later, no tile stayed on the bench. Hold a battle to review it: why you lost, and a note.", 12);
            key.setSingleLine(false);
            key.setPadding(dp(4), 0, dp(4), 0);
            homeCol.addView(key, Views.full(-1, 6));
        }
        // A battle's card is only made when it is about to scroll into view: making all of them at once is
        // what used to hold the page back for half a second.
        int shown = Math.min(list.size(), 150);
        LinearLayout rowsBox = new LinearLayout(this);
        rowsBox.setOrientation(LinearLayout.VERTICAL);
        homeCol.addView(rowsBox, Views.full(-1, 0));
        View[] rowView = new View[shown];
        String[] hay = new String[shown];
        for (int i = 0; i < shown; i++) {
            History.E e = list.get(i);
            hay[i] = (e.opp + " " + e.fmtName() + " " + e.team + " " + e.mine + " " + e.theirs + " " + e.note + (e.mode >= 0 && e.mode < 3 ? " " + Train.NAMES[e.mode] : "")).toLowerCase(java.util.Locale.ROOT).replace(",", " ");
        }
        java.util.function.IntFunction<View> makeRow = i -> {
            History.E e = list.get(i);
            LinearLayout bw = new LinearLayout(this);
            bw.setOrientation(LinearLayout.VERTICAL);
            bw.setBackground(Emerald.button(Emerald.WIN));
            bw.setPadding(dp(14), dp(10), dp(14), dp(8));
            LinearLayout top = Emerald.hrow(this);
            TextView res = Views.text(this, e.result == 'W' ? "Won" : e.result == 'L' ? "Lost" : "Tie", 16,
                    e.result == 'W' ? 0xFF2E9E4F : e.result == 'L' ? 0xFFE5484D : Emerald.DIM, true);
            top.addView(res, new LinearLayout.LayoutParams(-2, -2));
            TextView vs = Emerald.title(this, "  vs " + e.opp, 16);
            vs.setSingleLine(true);
            vs.setEllipsize(TextUtils.TruncateAt.END);
            top.addView(vs, textWeight());
            if (e.elo >= 0) {
                top.addView(Emerald.value(this, e.elo + " Elo", 14));
                int dl = History.deltaAt(list, i); // how much this battle moved the rating
                if (dl != History.NO_DELTA) {
                    TextView dv = Views.text(this, dl > 0 ? "+" + dl : dl < 0 ? "−" + (-dl) : "±0", 13, dl > 0 ? 0xFF2E9E4F : dl < 0 ? 0xFFE5484D : Emerald.DIM, true);
                    dv.setPadding(dp(6), 0, 0, 0);
                    top.addView(dv);
                }
            }
            boolean hasReplay = !e.replay.isEmpty() || (e.uploaded && e.room.startsWith("battle-"));
            if (hasReplay) { // at the right of the first line: the card opens the replay
                TextView rp = Views.text(this, "▶ Replay", 12, Emerald.VAL, true);
                rp.setPadding(dp(10), 0, 0, 0);
                top.addView(rp);
            }
            bw.addView(top);
            String sub = (histFmt.isEmpty() ? e.fmtName() + "  ·  " : "") + (e.team.isEmpty() ? "" : e.team + "  ·  ")
                    // the date and the turn count stay together when the line wraps (non-breaking spaces)
                    + (shortDate(e.time) + (e.turns > 0 ? " · " + e.turns + (e.turns == 1 ? " turn" : " turns") : "")).replace(' ', '\u00A0')
                    + (e.mode >= 0 && e.mode < 3 ? "  ·  " + Train.NAMES[e.mode] : "") + (e.stars > 0 ? "  ·  ★\u00A0" + e.stars : "")
                    + (e.set.isEmpty() || e.game <= 0 ? "" : "  ·  " + ("Set game " + e.game).replace(' ', '\u00A0'));
            TextView st = Emerald.dim(this, sub, 13);
            st.setSingleLine(false);
            bw.addView(st, Views.full(-1, 2));
            // Both teams: yours, then theirs. (Older entries only know the opponent's.)
            if (!e.mine.isEmpty() || !e.theirs.isEmpty())
                bw.addView(teamsRow("You", e.mine, e.myBrought, e.myLeads, "Foe", e.theirs, e.oppBrought, e.oppLeads), Views.full(-1, 6));
            if (!e.fix.isEmpty()) bw.addView(Views.text(this, e.fix.toLowerCase(java.util.Locale.ROOT).startsWith("next time") ? e.fix : "Next time: " + e.fix, 13, Emerald.TTL, false), Views.full(-1, 6));
            if (!e.note.isEmpty()) {
                TextView nt = Views.text(this, (e.keyTurn > 0 ? "Turn " + e.keyTurn + " · " : "Note: ") + e.note, 13, Emerald.TTL, false);
                bw.addView(nt, Views.full(-1, 6));
            }
            bw.setClickable(true);
            // A tap opens the replay; holding reviews the battle: why you lost it, and a note of your own.
            Runnable note = () -> reviewBattle(e);
            if (e.result == 'L') { // a loss says what it was put down to, or asks
                TextView wy = Views.text(this, e.why.isEmpty() ? "Why did you lose?" : "Lost to: " + Ledger.whyName(e.why).toLowerCase(java.util.Locale.ROOT),
                        13, e.why.isEmpty() ? Emerald.VAL : Emerald.DIM, e.why.isEmpty());
                wy.setPadding(0, dp(6), dp(12), dp(4));
                wy.setOnClickListener(v -> note.run());
                bw.addView(wy, new LinearLayout.LayoutParams(-2, -2));
            }
            bw.setOnClickListener(v -> { if (hasReplay) openHistoryReplay(e); else note.run(); });
            bw.setOnLongClickListener(v -> { note.run(); return true; });
            return bw;
        };
        // Search and Won / Lost narrow the battles (the record above stays for the whole format).
        String[][] words = {new String[0]};
        java.util.function.IntPredicate match = i -> {
            char r = list.get(i).result;
            History.E he = list.get(i);
            // To review: losses not yet put down to anything, and battles with starred turns whose replay hasn't been opened since
            if (histResult == 3) { if (!((r == 'L' && he.why.isEmpty()) || (he.stars > 0 && !he.starSeen))) return false; }
            else if (histResult != 0 && r != (histResult == 1 ? 'W' : 'L')) return false;
            for (String wd : words[0]) if (!wd.isEmpty() && !hay[i].contains(wd) && !hay[i].replace("-", " ").contains(wd)) return false;
            return true;
        };
        int[] next = {0}; // the first battle not yet looked at for a card
        Runnable more = () -> {
            for (int added = 0; next[0] < shown && added < 6; ) {
                int i = next[0]++;
                if (!match.test(i)) continue;
                if (rowView[i] == null) rowView[i] = makeRow.apply(i);
                rowsBox.addView(rowView[i], Views.full(-1, 10));
                added++;
            }
        };
        Runnable filter = () -> {
            words[0] = histQuery.trim().toLowerCase(java.util.Locale.ROOT).split("\\s+");
            int n = 0;
            for (int i = 0; i < shown; i++) if (match.test(i)) n++;
            hCount.setText(n == shown ? shown + (shown == 1 ? " battle" : " battles") : n + " of " + shown + " battles");
            rowsBox.removeAllViews();
            next[0] = 0;
            more.run();
        };
        // More cards as the list is scrolled, kept three screens ahead of the bottom edge.
        onHomeScroll = () -> {
            if (next[0] < shown && rowsBox.getBottom() - homeScroll.getScrollY() - homeScroll.getHeight() < 3 * homeScroll.getHeight()) more.run();
        };
        Runnable[] drawChips = new Runnable[1];
        drawChips[0] = () -> {
            hChips.removeAllViews();
            hChips.addView(chipRow(java.util.Arrays.asList("All", "Won", "Lost", "To review"), histResult, ix -> {
                histResult = ix;
                drawChips[0].run();
                filter.run();
            }));
        };
        drawChips[0].run();
        hq.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence x, int a2, int b2, int c2) { }
            @Override public void onTextChanged(CharSequence x, int a2, int b2, int c2) { }
            @Override public void afterTextChanged(Editable ed) { histQuery = ed.toString(); filter.run(); }
        });
        filter.run();
        if (list.size() > shown) homeCol.addView(Emerald.dim(this, "Showing the newest " + shown + " of " + list.size() + ".", 13), Views.full(-1, 8));
        LinearLayout files = groupCard();
        addRow(files, listRow("Saved replay files", "Search, watch or delete every file in the replay folder", "", v -> go(M_REPLAYS)));
        addWin(files, 16);
        addWin(winButton("Delete match history", v -> new Sheet(this)
                .setMessage("Delete all " + all.size() + " battles from the match history? Saved replays aren't touched.")
                .setPositiveButton("Delete", (d, x) -> { History.save(prefs, new ArrayList<>()); Ledger.clear(this); builtMode = -1; refresh(); })
                .setNegativeButton("Cancel", null).show()), 16);
    }

    // ================= reports and game plans (see Ledger) =================
    private final Ledger.Filter repFilter = new Ledger.Filter();
    private final java.util.Set<String> repOpen = new java.util.HashSet<>(); // sections showing every row
    private boolean repToughest, repMoves, repFoeMoves, backfilling;
    private boolean repCurrent = true; // reports start on the team in use, as its six Pokémon are now
    private static long firstTime(List<History.E> newestFirst) { return newestFirst.get(newestFirst.size() - 1).time; }

    private int repTab; // Reports' view: 0 Summary, 1 Your team, 2 Opponents, 3 Sets
    private boolean repVerFromCur; // the version in view was picked from the current-six view: unpicking it goes back there
    private String planId = "";

    private static final int GOOD = 0xFF2E9E4F, BAD = 0xFFE5484D;

    private static int pctInk(Ledger.WL wl) {
        if (wl.n < 3) return Emerald.DIM; // too few battles to call it good or bad
        int p = wl.pct();
        return p >= 60 ? GOOD : p < 40 ? BAD : Emerald.dark ? Emerald.TTL : Emerald.NAVY;
    }

    /** A row of Pokémon icons. */
    private LinearLayout monIcons(List<String> species, int w, int h) {
        LinearLayout r = Emerald.hrow(this);
        for (String sp : species) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            Icons.load(iv, sp);
            iv.setContentDescription(sp);
            r.addView(iv, new LinearLayout.LayoutParams(dp(w), dp(h)));
        }
        return r;
    }

    /** A table cell: the win rate over "won of played", or a dash when there were none. */
    private View statCell(Ledger.WL wl) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView a = Views.text(this, wl.n == 0 ? "–" : wl.pct() + "%", 14, wl.n == 0 ? Emerald.DIM : pctInk(wl), true);
        a.setGravity(Gravity.CENTER);
        c.addView(a);
        if (wl.n > 0) {
            TextView b = Views.text(this, wl.w + "/" + wl.n, 11, Emerald.DIM, false);
            b.setGravity(Gravity.CENTER);
            c.addView(b);
        }
        c.setContentDescription(wl.n == 0 ? "none" : "won " + wl.w + " of " + wl.n);
        return c;
    }

    private static final int CELL = 62;

    /** The column titles over a table's cells. */
    private View statHead(String... cols) {
        LinearLayout r = Emerald.hrow(this);
        r.addView(new View(this), textWeight());
        for (String s : cols) {
            TextView t = Views.text(this, s, 11, Emerald.DIM, true);
            t.setGravity(Gravity.CENTER);
            r.addView(t, new LinearLayout.LayoutParams(dp(CELL), -2));
        }
        return r;
    }

    private LinearLayout statRow(List<String> icons, CharSequence name, Ledger.WL... cells) {
        LinearLayout r = Emerald.hrow(this);
        r.setMinimumHeight(dp(44));
        r.addView(monIcons(icons, 36, 32));
        TextView n = Views.text(this, name, 13.5f, Emerald.TTL, false); // wraps: a long name is never cut off
        n.setPadding(dp(6), 0, dp(4), 0);
        r.addView(n, textWeight());
        for (Ledger.WL wl : cells) r.addView(statCell(wl), new LinearLayout.LayoutParams(dp(CELL), -2));
        return r;
    }

    /** A report card: a title, an optional line under it, and rows; past `first` rows a link shows the rest. */
    private LinearLayout section(String key, String title, String sub) {
        LinearLayout w = Emerald.win(this);
        w.setTag(key);
        w.addView(Emerald.label(this, title));
        if (sub != null) {
            TextView s = Emerald.dim(this, sub, 12.5f);
            s.setSingleLine(false);
            w.addView(s, Views.full(-1, 2));
        }
        return w;
    }

    private void sectionRows(LinearLayout w, List<View> rows, int first) {
        String key = (String) w.getTag();
        boolean open = repOpen.contains(key);
        int most = 60; // hundreds of rows would make the page slow to draw and no easier to read
        for (int i = 0; i < rows.size() && i < (open ? most : first); i++) w.addView(rows.get(i), Views.full(-1, 4));
        if (rows.size() > first) {
            TextView more = Views.text(this, open ? "Show fewer" : rows.size() > most ? "Show " + most + " of " + rows.size() : "Show all " + rows.size(), 13.5f, Emerald.dark ? Emerald.VAL : Emerald.NAVY, true);
            more.setGravity(Gravity.CENTER);
            more.setBackground(Emerald.rowRipple());
            more.setOnClickListener(v -> { if (!repOpen.remove(key)) repOpen.add(key); builtMode = -1; refresh(); });
            w.addView(more, Views.full(40, 6));
        }
    }

    /** A filter pill: outlined and tinted when it narrows the report. */
    /**
     * Two versions of a team side by side: record and win rate, the same for the battles where each changed
     * Pokémon was brought (where a change to it shows most), and in plain words whether the gap is more than luck.
     */
    private void compareVersions(String whenA, List<History.E> a, String whenB, List<History.E> b, List<String> changes) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        for (String c : changes) {
            TextView ct = Views.text(this, c, 13.5f, Emerald.TTL, false);
            box.addView(ct, Views.full(-1, 2));
        }
        LinearLayout head = Emerald.hrow(this);
        head.addView(new View(this), textWeight());
        for (String h : new String[]{"Before", "After"}) {
            TextView t = Emerald.dim(this, h, 12.5f);
            t.setGravity(Gravity.CENTER);
            head.addView(t, new LinearLayout.LayoutParams(dp(100), -2));
        }
        box.addView(head, Views.full(-1, 12));
        Ledger.WL wa = Ledger.record(a), wb = Ledger.record(b);
        box.addView(cmpRow("Dates", whenA, whenB, 12, 0), Views.full(-1, 4));
        box.addView(cmpRow("Battles", String.valueOf(a.size()), String.valueOf(b.size()), 0, 0), Views.full(-1, 4));
        box.addView(cmpRow("Record", wa.w + "–" + (wa.n - wa.w), wb.w + "–" + (wb.n - wb.w), 0, 0), Views.full(-1, 4));
        box.addView(cmpRow("Win rate", wa.n == 0 ? "–" : wa.pct() + "%", wb.n == 0 ? "–" : wb.pct() + "%", 0, wa.n == 0 || wb.n == 0 ? 0 : Integer.compare(wb.pct(), wa.pct())), Views.full(-1, 4));
        // The Pokémon the change touched: "Pelipper: …" or "Amoonguss replaced by Rillaboom"
        java.util.LinkedHashSet<String> touched = new java.util.LinkedHashSet<>();
        for (String c : changes) {
            int colon = c.indexOf(": "), rep = c.indexOf(" replaced by ");
            if (colon > 0) touched.add(c.substring(0, colon));
            else if (rep > 0) { touched.add(c.substring(0, rep)); touched.add(c.substring(rep + 13)); }
        }
        for (String sp : touched) {
            Ledger.WL ba = new Ledger.WL(), bb = new Ledger.WL();
            for (int k = 0; k < 2; k++) for (History.E e : k == 0 ? a : b) {
                if (e.result != 'W' && e.result != 'L') continue;
                boolean brought = false;
                for (String x : Ledger.myBrought(e)) if (Ledger.sameMon(x, sp)) brought = true;
                if (brought) (k == 0 ? ba : bb).add(e.result == 'W');
            }
            if (ba.n + bb.n == 0) continue;
            box.addView(cmpRow("With " + sp + " brought", ba.n == 0 ? "–" : ba.pct() + "%  (" + ba.w + "/" + ba.n + ")", bb.n == 0 ? "–" : bb.pct() + "%  (" + bb.w + "/" + bb.n + ")",
                    0, ba.n == 0 || bb.n == 0 ? 0 : Integer.compare(bb.pct(), ba.pct())), Views.full(-1, 4));
        }
        // Is the gap more than luck? The usual test for two win rates (a difference of proportions).
        String verdict;
        if (wa.n < 10 || wb.n < 10) verdict = "Too few battles to say: one side has fewer than 10.";
        else {
            double pa = wa.w / (double) wa.n, pb = wb.w / (double) wb.n, p = (wa.w + wb.w) / (double) (wa.n + wb.n);
            double se = Math.sqrt(p * (1 - p) * (1.0 / wa.n + 1.0 / wb.n)), z = se == 0 ? 0 : (pb - pa) / se;
            String dir = z > 0 ? "better" : "worse";
            verdict = Math.abs(z) < 1 ? "Too close to call: with this many battles, a gap this size is ordinary luck."
                    : Math.abs(z) < 1.96 ? "Leaning " + dir + " after the change, but a gap this size still happens by luck fairly often. More battles will settle it."
                    : "The team did " + dir + " after the change: a gap this size is unlikely to be luck alone.";
        }
        TextView vt = Views.text(this, verdict, 14, Emerald.TTL, true);
        box.addView(vt, Views.full(-1, 14));
        TextView note = Emerald.dim(this, "Other things changed between the two as well: who you faced, and how you played.", 12.5f);
        note.setSingleLine(false);
        box.addView(note, Views.full(-1, 4));
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new Sheet(this).setTitle("Did the change help?").setView(sv).setPositiveButton("Close", null).show();
    }

    /** A row of the comparison: what, before, after. size: the values' text size (0 = the usual). better: 1 paints the second green, -1 red. */
    private View cmpRow(String label, String a, String b, int size, int better) {
        LinearLayout row = Emerald.hrow(this);
        TextView l = Views.text(this, label, 13.5f, Emerald.TTL, false);
        row.addView(l, textWeight());
        float ts = size > 0 ? size : 13.5f;
        TextView ta = Views.text(this, a, ts, Emerald.TTL, size == 0), tb = Views.text(this, b, ts, better > 0 ? GOOD : better < 0 ? BAD : Emerald.TTL, size == 0);
        ta.setGravity(Gravity.CENTER);
        tb.setGravity(Gravity.CENTER);
        row.addView(ta, new LinearLayout.LayoutParams(dp(100), -2));
        row.addView(tb, new LinearLayout.LayoutParams(dp(100), -2));
        return row;
    }

    /** The gold of the focus: its card, its line at preview, the outline on the Pokémon it names. */
    private static final int C_FOCUS = 0xFFE8C04A;

    /** The Battle tab's card for the one thing you are working on. Tapping it opens the picker. */
    private View focusCard() {
        LinearLayout w = Emerald.win(this);
        if (Emerald.dark) {
            GradientDrawable g = Views.round(Emerald.WIN, 12);
            g.setStroke(dp(1.5f), C_FOCUS);
            w.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x40FFFFFF), g, null));
        } else w.setBackground(Emerald.button(Emerald.WIN));
        TextView k = Emerald.label(this, "Today's focus");
        k.setTextColor(Emerald.dark ? C_FOCUS : Emerald.NAVY);
        w.addView(k);
        String text = Focus.text(prefs), key = Focus.key(prefs), sub;
        if (text.isEmpty()) {
            text = "Pick a focus";
            sub = "One thing to work on, suggested from your missed calls";
        } else {
            long today = Focus.dayStart(System.currentTimeMillis());
            int games = 0, reviewed = 0, held = 0;
            for (History.E e : History.all(prefs)) {
                if (e.time < today || !e.focus.equals(text)) continue;
                games++;
                if (e.held.isEmpty()) continue;
                reviewed++;
                if (e.held.equals("h")) held++;
            }
            List<String[]> calls = key.isEmpty() ? new ArrayList<>() : Train.load(this);
            int[] day = Focus.tally(calls, key, today, ""), span = Focus.tally(calls, key, System.currentTimeMillis() - Focus.DAYS * 86_400_000L, "");
            List<String> bits = new ArrayList<>();
            if (games == 0) {
                if (span[1] > 0) bits.add(span[0] + " of " + span[1] + " right in the last " + Focus.DAYS + " days");
                bits.add("no games yet today");
            } else {
                bits.add(games + (games == 1 ? " game today" : " games today"));
                bits.add(reviewed == 0 ? "none reviewed" : "held in " + held + " of " + reviewed + " reviewed");
                if (day[1] > 0) bits.add("calls on it " + day[0] + " of " + day[1]);
            }
            sub = TextUtils.join(" · ", bits);
            sub = Character.toUpperCase(sub.charAt(0)) + sub.substring(1);
        }
        TextView t = Views.text(this, text, 16, Emerald.TTL, true);
        w.addView(t, Views.full(-1, 3));
        TextView st = Emerald.dim(this, sub, 12.5f);
        st.setSingleLine(false);
        w.addView(st, Views.full(-1, 2));
        w.setClickable(true);
        w.setContentDescription("Today's focus: " + text + ". " + sub + ". Tap to change.");
        w.setOnClickListener(v -> pickFocus());
        return w;
    }

    /** Choose the focus: your weakest areas from the scorecard, your own words, or none. */
    private void pickFocus() {
        List<Focus.Sug> sugs = Focus.suggest(this);
        String now = Focus.text(prefs), nowKey = Focus.key(prefs);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int none = sugs.size();
        int[] sel = {-1};
        if (now.isEmpty()) sel[0] = none;
        for (int i = 0; i < sugs.size(); i++) if (sugs.get(i).key.equals(nowKey)) sel[0] = i;
        EditText own = field("Or write your own", false);
        own.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        if (!now.isEmpty() && sel[0] < 0) own.setText(now);
        TextView hd = Emerald.label(this, "From your misses · last " + Focus.DAYS + " days");
        box.addView(hd);
        if (sugs.isEmpty()) {
            TextView nt = Views.text(this, "Nothing to suggest yet. An area is suggested once it has " + Focus.MIN_CALLS + " graded calls in " + Focus.DAYS + " days and you miss more than 1 in 7 of them.", 13, C_DIM, false);
            box.addView(nt, Views.full(-1, 6));
        }
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        box.addView(rows, Views.full(-1, 4));
        Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            rows.removeAllViews();
            for (int i = 0; i <= none; i++) {
                int ix = i;
                boolean on = sel[0] == i && own.getText().toString().trim().isEmpty();
                LinearLayout r = Emerald.hrow(this);
                r.setMinimumHeight(dp(46));
                r.setPadding(dp(10), dp(4), dp(10), dp(4));
                GradientDrawable g = Views.round(on ? (Emerald.dark ? 0xFF1E2C47 : 0xFFE3EAFB) : 0, 10);
                if (on) g.setStroke(dp(1.5f), C_ACCENT);
                r.setBackground(g);
                TextView t = Views.text(this, i == none ? "No focus" : sugs.get(i).label, 14.5f, C_TEXT, on);
                r.addView(t, textWeight());
                if (i < none) r.addView(Views.text(this, sugs.get(i).right + " of " + sugs.get(i).n, 13, BAD, true));
                r.setOnClickListener(v -> { sel[0] = ix; own.setText(""); own.clearFocus(); draw[0].run(); });
                rows.addView(r, Views.full(-1, 2));
            }
        };
        draw[0].run();
        own.addTextChangedListener(new android.text.TextWatcher() {
            boolean had = !own.getText().toString().trim().isEmpty();
            public void beforeTextChanged(CharSequence c, int a1, int b1, int c1) { }
            public void onTextChanged(CharSequence c, int a1, int b1, int c1) { }
            public void afterTextChanged(android.text.Editable ed) { boolean has = !ed.toString().trim().isEmpty(); if (has != had) { had = has; draw[0].run(); } }
        });
        box.addView(own, Views.full(48, 8));
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new Sheet(this).setTitle("Today's focus").setView(sv).setPositiveButton("Set focus", (d, x) -> {
            String mine = own.getText().toString().trim();
            if (!mine.isEmpty()) Focus.set(prefs, mine, "");
            else if (sel[0] >= 0 && sel[0] < none) Focus.set(prefs, sugs.get(sel[0]).label, sugs.get(sel[0]).key);
            else if (sel[0] == none) Focus.set(prefs, "", "");
            builtMode = -1;
            refresh();
        }).setNegativeButton("Cancel", null).show();
    }

    /** Writes the day's review note beside the replays (off the main thread: the folder may be slow). */
    private void writeReviewNote(long when) {
        List<History.E> all = History.all(prefs);
        new Thread(() -> {
            try {
                String note = Focus.note(this, all, when);
                if (note != null) ReplayFiles.saveText(this, prefs, "review-" + Focus.day(when) + ".md", "text/markdown", note);
            } catch (Exception ex) {
                main.post(() -> notice("Couldn't save the review note: " + ex.getMessage()));
            }
        }, "review-note").start();
    }

    /**
     * Review a battle: whether you held your focus, for a loss what it was down to (one tap, and tapping it again
     * clears it), the turn that decided it, and the one correction. Saving also writes the day's review note.
     */
    private void reviewBattle(History.E e) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        String[] why = {e.why}, held = {e.held};
        if (!e.focus.isEmpty()) {
            TextView fl = Emerald.dim(this, "Focus: " + e.focus, 13);
            fl.setSingleLine(false);
            box.addView(fl);
            LinearLayout hc = new LinearLayout(this);
            box.addView(hc, Views.full(-2, 6));
            Runnable[] drawH = new Runnable[1];
            drawH[0] = () -> {
                hc.removeAllViews();
                int sel = java.util.Arrays.asList(Focus.HELD).indexOf(held[0]);
                hc.addView(chipRow(java.util.Arrays.asList(Focus.HELD_NAMES), sel, ix -> { held[0] = ix == sel ? "" : Focus.HELD[ix]; drawH[0].run(); }));
            };
            drawH[0].run();
            // the calls that touched the focus in this battle: misses first, four lines at most
            List<String> lines = new ArrayList<>();
            int right = 0, n = 0;
            for (int pass = 0; pass < 2; pass++) for (String[] r : Train.load(this)) {
                if (r.length < 8 || !r[7].equals(e.room) || !Focus.about(e.focusKey, r)) continue;
                boolean ok = r[6].equals("right");
                if (!ok && !r[6].equals("wrong")) continue;
                if (pass == 0) { n++; if (ok) right++; }
                if ((pass == 0) != ok && lines.size() < 4) lines.add(Focus.callLine(r));
            }
            if (n > 0) {
                TextView ct = Views.text(this, PsLog.drawn("Calls on it this game: " + right + " of " + n + " right\n" + TextUtils.join("\n", lines)), 12.5f, C_DIM, false);
                ct.setPadding(dp(10), dp(8), dp(10), dp(8));
                ct.setBackground(Views.round(Emerald.dark ? 0xFF0F1115 : Emerald.FIELD, 10));
                box.addView(ct, Views.full(-1, 6));
            }
        }
        if (e.result == 'L') {
            box.addView(Emerald.dim(this, "Why did you lose?", 13), Views.full(-1, e.focus.isEmpty() ? 0 : 12));
            LinearLayout chips = new LinearLayout(this);
            box.addView(chips, Views.full(-2, 6));
            List<String> names = new ArrayList<>();
            for (String[] w : Ledger.WHY) names.add(w[1]);
            Runnable[] draw = new Runnable[1];
            draw[0] = () -> {
                chips.removeAllViews();
                int sel = -1;
                for (int i = 0; i < Ledger.WHY.length; i++) if (Ledger.WHY[i][0].equals(why[0])) sel = i;
                int was = sel;
                chips.addView(chipRow(names, sel, ix -> { why[0] = ix == was ? "" : Ledger.WHY[ix][0]; draw[0].run(); }, 9, 6));
            };
            draw[0].run();
        }
        // The one turn that decided it: found first, before the rest of the review
        int[] key = {e.keyTurn};
        LinearLayout kt = new LinearLayout(this);
        kt.setGravity(Gravity.CENTER_VERTICAL);
        TextView kl = Emerald.dim(this, "The turn that decided it", 13);
        kt.addView(kl, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView kv = Views.text(this, "", 15, Emerald.TTL, true);
        kv.setGravity(Gravity.CENTER);
        Runnable showKey = () -> kv.setText(key[0] <= 0 ? "–" : String.valueOf(key[0]));
        showKey.run();
        int maxTurn = Math.max(1, e.turns);
        TextView minus = Views.button(this, "−", C_BTN, v -> { key[0] = Math.max(0, key[0] - 1); showKey.run(); });
        TextView plus = Views.button(this, "+", C_BTN, v -> { key[0] = Math.min(maxTurn, key[0] + 1); showKey.run(); });
        minus.setContentDescription("Earlier turn");
        plus.setContentDescription("Later turn");
        kt.addView(minus, new LinearLayout.LayoutParams(dp(44), dp(38)));
        kt.addView(kv, new LinearLayout.LayoutParams(dp(44), LinearLayout.LayoutParams.WRAP_CONTENT));
        kt.addView(plus, new LinearLayout.LayoutParams(dp(44), dp(38)));
        box.addView(kt, Views.full(-2, e.result == 'L' || !e.focus.isEmpty() ? 12 : 0));
        // The one correction, said as what you will do: specific, and about next time
        box.addView(Emerald.dim(this, "One correction", 13), Views.full(-1, 12));
        EditText fx = field("Next time I will…", false);
        fx.setSingleLine(false);
        fx.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        fx.setPadding(dp(12), dp(10), dp(12), dp(10));
        fx.setText(e.fix);
        fx.setSelection(fx.getText().length());
        box.addView(fx, Views.full(-2, 6));
        EditText f = field("What happened", false);
        f.setSingleLine(false);
        f.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        f.setPadding(dp(12), dp(10), dp(12), dp(10));
        f.setText(e.note);
        f.setVisibility(e.note.isEmpty() ? View.GONE : View.VISIBLE);
        TextView more = Views.text(this, "More notes  ▾", 13.5f, Emerald.dark ? 0xFF9DBDFF : Emerald.NAVY, true);
        more.setPadding(0, dp(12), dp(12), dp(8));
        more.setVisibility(e.note.isEmpty() ? View.VISIBLE : View.GONE);
        more.setOnClickListener(v -> { more.setVisibility(View.GONE); f.setVisibility(View.VISIBLE); f.requestFocus(); });
        box.addView(more);
        box.addView(f, Views.full(-2, 8));
        fx.requestFocus(); // ready to type: the keyboard comes up with the sheet
        fx.postDelayed(() -> { android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE); if (im != null) im.showSoftInput(fx, 0); }, 250);
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new Sheet(this).setTitle("Review this battle").setView(sv).setPositiveButton("Save", (d, x) -> {
            e.note = f.getText().toString().trim();
            e.fix = fx.getText().toString().trim();
            e.held = held[0];
            e.keyTurn = key[0];
            e.why = why[0];
            History.save(prefs, History.all(prefs));
            writeReviewNote(e.time);
            builtMode = -1;
            refresh();
        }).setNegativeButton("Cancel", null).show();
    }

    private TextView filterPill(String label, boolean on, View.OnClickListener l) {
        int ink = Emerald.dark ? Emerald.VAL : Emerald.NAVY;
        TextView t = Views.text(this, label + "  ▾", 13, on ? ink : Emerald.dark ? Emerald.TTL : Emerald.NAVY, on);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12), 0, dp(12), 0);
        GradientDrawable g = Views.round(on ? (ink & 0x00FFFFFF) | 0x29000000 : Emerald.dark ? Emerald.BTN : Emerald.INNER, 16);
        if (on) g.setStroke(dp(1.5f), ink);
        t.setBackground(g);
        t.setOnClickListener(l);
        return t;
    }

    private void repChanged() { builtMode = -1; refresh(); }

    /** History → Reports: usage and win rates, leads, matchups, sets and moves over the battles the filters leave. */
    private void buildReports() {
        List<History.E> all = History.all(prefs);
        // Formats, most played first (the same chips, and the same choice, as History)
        java.util.LinkedHashMap<String, Integer> count = new java.util.LinkedHashMap<>();
        java.util.Map<String, String> names = new java.util.HashMap<>();
        for (History.E e : all) { count.merge(e.format, 1, Integer::sum); if (!names.containsKey(e.format)) names.put(e.format, e.fmtName()); }
        List<String> fmts = new ArrayList<>(count.keySet());
        fmts.sort((a, b) -> count.get(b) - count.get(a));
        if (!histFmt.isEmpty() && !count.containsKey(histFmt)) histFmt = "";
        if (fmts.size() == 1) histFmt = fmts.get(0);
        repFilter.format = histFmt;
        List<History.E> inFmt = new ArrayList<>();
        for (History.E e : all) if (histFmt.isEmpty() || e.format.equals(histFmt)) inFmt.add(e);
        // The team in use, by its six Pokémon as they are now: battles played with other Pokémon (an older
        // version of the team, another team, a random team) are left out unless "Any team" is chosen.
        Teams.T cur = Teams.current(prefs);
        List<String> curSix = new ArrayList<>();
        if (cur != null) for (Team.Set ts : cur.sets()) if (ts.species != null && !ts.species.isEmpty()) curSix.add(ts.species);
        boolean anyCur = false;
        if (!curSix.isEmpty()) for (History.E e : all) if (Ledger.sameTeam(Ledger.csv(e.mine), curSix)) { anyCur = true; break; }
        // An exact version of a team: any change to a Pokémon, move, item or stat makes another (battles from 0.56 on).
        String[] fp = cur == null ? null : Ledger.fingerprint(cur.text);
        String curVer = fp == null ? "" : fp[0], curKey = cur == null ? "" : cur.id;
        // Each battle's team by its permanent id, and a name to show for each: the saved team's name now, or
        // for a team no longer saved the name it had in its newest battle.
        java.util.Map<String, String> teamName = new java.util.HashMap<>();
        for (History.E e : all) { String k = Ledger.teamKey(prefs, e); if (!k.isEmpty() && !teamName.containsKey(k)) teamName.put(k, e.team); }
        for (Teams.T t : Teams.all(prefs)) if (teamName.containsKey(t.id)) teamName.put(t.id, t.name);
        boolean anyVer = false, verFound = repFilter.version.isEmpty();
        for (History.E e : all) {
            if (e.teamVer.isEmpty()) continue;
            if (e.teamVer.equals(curVer) && curKey.equals(e.tkey)) anyVer = true;
            if (e.teamVer.equals(repFilter.version) && repFilter.team.equals(e.tkey)) verFound = true;
        }
        if (!verFound) repFilter.version = ""; // a version is always one team's: the team filter stays on that team
        boolean useCur = repCurrent && anyCur && repFilter.version.isEmpty(); // nothing played with these six yet: every team, as before
        repFilter.members = useCur ? curSix : null;
        if (useCur) repFilter.team = "";
        List<History.E> list = Ledger.filter(all, repFilter);
        TextView plansBtn = Views.text(this, "Game plans", 13.5f, Emerald.dark ? Emerald.TTL : Emerald.NAVY, true);
        plansBtn.setGravity(Gravity.CENTER);
        plansBtn.setPadding(dp(12), 0, dp(12), 0);
        plansBtn.setBackground(Views.ripple(Emerald.dark ? Emerald.BTN : Emerald.INNER, 10));
        plansBtn.setOnClickListener(v -> go(M_PLANS));
        pageHeader("Reports", list.size() + (list.size() == 1 ? " battle" : " battles"), plansBtn);
        if (all.isEmpty()) {
            TextView t = Views.text(this, "No battles yet. Reports fill in as you play.", 15, Emerald.dark ? Emerald.DIM : Emerald.NAVY, false);
            homeCol.addView(t, Views.full(-1, 12));
            return;
        }
        // One row of filters: format, team, opposing Pokémon, period. (The format used to have a row of its own.)
        LinearLayout pills = Emerald.hrow(this);
        if (fmts.size() > 1) {
            List<String> fmtNames = new ArrayList<>();
            fmtNames.add("All formats");
            for (String f : fmts) fmtNames.add(names.get(f));
            pills.addView(filterPill(histFmt.isEmpty() ? "All formats" : names.get(histFmt), !histFmt.isEmpty(), v -> new Sheet(this).setTitle("Format")
                    .setItems(fmtNames.toArray(new String[0]), (d, i) -> { histFmt = i == 0 ? "" : fmts.get(i - 1); repChanged(); }).show()),
                    new LinearLayout.LayoutParams(-2, dp(34)));
        }
        java.util.LinkedHashSet<String> teams = new java.util.LinkedHashSet<>();
        for (History.E e : inFmt) if (!e.tkey.isEmpty()) teams.add(e.tkey);
        if (!repFilter.team.isEmpty() && !teams.contains(repFilter.team)) { repFilter.team = ""; repFilter.version = ""; }
        boolean hasCur = anyCur, hasVer = anyVer;
        String verLabel = "";
        if (!repFilter.version.isEmpty()) {
            long first = Long.MAX_VALUE;
            for (History.E e : all) if (e.teamVer.equals(repFilter.version) && repFilter.team.equals(e.tkey)) first = Math.min(first, e.time);
            verLabel = teamName.get(repFilter.team) + " · " + (repFilter.version.equals(curVer) && repFilter.team.equals(curKey) ? "this exact version" : "version from " + dayDate(first));
        }
        LinearLayout.LayoutParams teamLp = new LinearLayout.LayoutParams(-2, dp(34));
        teamLp.leftMargin = pills.getChildCount() > 0 ? dp(8) : 0;
        if (!teams.isEmpty() || hasCur) pills.addView(filterPill(!verLabel.isEmpty() ? verLabel : useCur ? cur.name + " · current six" : repFilter.team.isEmpty() ? "Any team" : teamName.get(repFilter.team),
                useCur || !repFilter.team.isEmpty() || !verLabel.isEmpty(), v -> {
            List<String> ts = new ArrayList<>(teams);
            List<String> items = new ArrayList<>();
            if (hasCur) items.add(cur.name + " · current six Pokémon");
            if (hasVer) items.add(cur.name + " · this exact version");
            items.add("Any team");
            for (String k : ts) items.add(teamName.get(k));
            int six = hasCur ? 0 : -1, ver = hasVer ? (hasCur ? 1 : 0) : -1, skip = (hasCur ? 1 : 0) + (hasVer ? 1 : 0) + 1;
            new Sheet(this).setTitle("Team").setItems(items.toArray(new String[0]), (d, i) -> {
                repCurrent = i == six;
                repFilter.version = i == ver ? curVer : "";
                repFilter.team = i == ver ? curKey : i < skip ? "" : ts.get(i - skip);
                repVerFromCur = false;
                repChanged();
            }).show();
        }), teamLp);
        TextView vsPill = filterPill(repFilter.vs.isEmpty() ? "Against any" : "Against " + repFilter.vs, !repFilter.vs.isEmpty(), v -> {
            java.util.Map<String, Integer> seen = new java.util.HashMap<>();
            for (History.E e : inFmt) for (String sp : Ledger.csv(e.theirs)) seen.merge(sp, 1, Integer::sum);
            List<Picker.Entry> es = new ArrayList<>();
            Picker.Entry none = new Picker.Entry("", "Any Pokémon", "No filter");
            es.add(none);
            List<String> sps = new ArrayList<>(seen.keySet());
            sps.sort((a, b) -> seen.get(b) - seen.get(a));
            for (String sp : sps) {
                Picker.Entry en = new Picker.Entry(sp, sp, seen.get(sp) + (seen.get(sp) == 1 ? " battle" : " battles"));
                en.icon = sp;
                es.add(en);
            }
            Picker.mark = repFilter.vs;
            Picker.show(this, "Against a team with", es, true, id -> { repFilter.vs = id; repChanged(); });
        });
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-2, dp(34));
        pp.leftMargin = pills.getChildCount() > 0 ? dp(8) : 0;
        pills.addView(vsPill, pp);
        String[] periods = {"All time", "Last 7 days", "Last 30 days", "Last 90 days"};
        int[] days = {0, 7, 30, 90};
        int pi = repFilter.days == 7 ? 1 : repFilter.days == 30 ? 2 : repFilter.days == 90 ? 3 : 0;
        LinearLayout.LayoutParams pp2 = new LinearLayout.LayoutParams(-2, dp(34));
        pp2.leftMargin = dp(8);
        pills.addView(filterPill(periods[pi], repFilter.days > 0, v -> new Sheet(this).setTitle("Period")
                .setItems(periods, (d, i) -> { repFilter.days = days[i]; repChanged(); }).show()), pp2);
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(pills);
        homeCol.addView(hs, Views.full(-2, 10));

        if (list.isEmpty()) {
            TextView t = Views.text(this, "No battles match these filters.", 15, Emerald.dark ? Emerald.DIM : Emerald.NAVY, false);
            homeCol.addView(t, Views.full(-1, 14));
            return;
        }
        // The sections are split over four views, each a screen or two long.
        LinearLayout tabs = new LinearLayout(this);
        String[] tabNames = {"Summary", "Your team", "Opponents", "Sets"};
        int tabInk = Emerald.dark ? Emerald.VAL : Emerald.NAVY;
        for (int i = 0; i < tabNames.length; i++) {
            int ix = i;
            boolean on = i == repTab;
            LinearLayout tb = new LinearLayout(this);
            tb.setOrientation(LinearLayout.VERTICAL);
            TextView tt = Views.text(this, tabNames[i], 14, on ? tabInk : Emerald.DIM, true);
            tt.setGravity(Gravity.CENTER);
            tt.setSingleLine(true);
            tb.addView(tt, new LinearLayout.LayoutParams(-1, 0, 1));
            View bar = new View(this);
            bar.setBackgroundColor(on ? tabInk : Emerald.dark ? 0xFF343C49 : Emerald.DIVIDER);
            tb.addView(bar, new LinearLayout.LayoutParams(-1, on ? dp(2) : Math.max(1, dp(1) / 2)));
            tb.setBackground(Emerald.rowRipple());
            tb.setContentDescription(tabNames[i] + (on ? ", selected" : ""));
            tb.setOnClickListener(v -> { if (repTab != ix) { repTab = ix; repChanged(); homeScroll.scrollTo(0, 0); } });
            tabs.addView(tb, new LinearLayout.LayoutParams(0, dp(42), 1));
        }
        homeCol.addView(tabs, Views.full(42, 4));
        Ledger.Report r = Ledger.report(list);

        if (repTab == 0) {
        // ---- summary ----
        LinearLayout sw = Emerald.win(this);
        sw.addView(Emerald.label(this, "Record"));
        sw.addView(Emerald.value(this, record(r.all.w, r.losses, r.ties), 20), Views.full(-1, 4));
        List<String> facts = new ArrayList<>();
        if (r.turnsWin >= 0 || r.turnsLoss >= 0)
            facts.add("Average length: " + (r.turnsWin >= 0 ? "wins " + String.format(java.util.Locale.US, "%.1f", r.turnsWin) + " turns" : "")
                    + (r.turnsWin >= 0 && r.turnsLoss >= 0 ? ", " : "") + (r.turnsLoss >= 0 ? "losses " + String.format(java.util.Locale.US, "%.1f", r.turnsLoss) + " turns" : ""));
        if (r.setsWon + r.setsLost > 0) facts.add("Best-of sets: " + r.setsWon + "–" + r.setsLost);
        if (r.megaGames.n > 0)
            facts.add("With a Mega: " + r.megaGames.w + "–" + (r.megaGames.n - r.megaGames.w) + " (" + r.megaGames.pct() + "%)"
                    + (r.noMega.n > 0 ? ". Without: " + r.noMega.w + "–" + (r.noMega.n - r.noMega.w) + " (" + r.noMega.pct() + "%)" : ""));
        if (r.anyOts && r.cts.n > 0)
            facts.add("Open team sheets: " + r.ots.w + "–" + (r.ots.n - r.ots.w) + ". Closed: " + r.cts.w + "–" + (r.cts.n - r.cts.w));
        for (String f : facts) {
            TextView t = Emerald.dim(this, f, 13.5f);
            t.setSingleLine(false);
            sw.addView(t, Views.full(-1, 4));
        }
        addWin(sw, 12);
        }

        if (repTab == 0) {
        // ---- win rate over time ----
        // Each point averages a stretch of battles; the stretch grows with the history so the line stays readable.
        int win = Math.max(10, list.size() / 12);
        if (list.size() >= 12) {
            // the newest stretch is always a point
            int step = Math.max(1, (list.size() - win) / 60);
            List<Integer> pts = new ArrayList<>();
            for (int end = list.size() - win; ; end -= step) {
                if (end < 0) end = 0;
                int wins = 0, played = 0; // ties are left out
                for (int k = end; k < end + win; k++) { char rs = list.get(k).result; if (rs == 'W') wins++; if (rs == 'W' || rs == 'L') played++; }
                if (played > 0) pts.add(Math.round(wins * 100f / played));
                if (end == 0) break;
            }
            if (pts.size() >= 2) {
                int[] a = new int[pts.size()];
                for (int i = 0; i < a.length; i++) a[i] = pts.get(i);
                LinearLayout cw = section("chart", "Win rate over time", "Each point is the last " + win + " battles.");
                cw.addView(new EloChart(this, a, "%", "Win rate over time, from " + a[0] + "% to " + a[a.length - 1] + "%", true), Views.full(130, 6));
                addWin(cw, 12);
            }
        }
        }

        if (repTab == 0) {
        // ---- why you lost: your own reviews of the losses in view ----
        {
            int losses = 0, done = 0;
            java.util.Map<String, Integer> by = new java.util.HashMap<>();
            for (History.E e : list) {
                if (e.result != 'L') continue;
                losses++;
                if (!e.why.isEmpty() && !Ledger.whyName(e.why).isEmpty()) { done++; by.merge(e.why, 1, Integer::sum); }
            }
            if (losses > 0) {
                LinearLayout w = section("why", "Why you lost", done == 0 ? null : "From your own reviews of " + done + (done == 1 ? " loss." : " losses."));
                List<String> keys = new ArrayList<>(by.keySet());
                keys.sort((x, y) -> by.get(y) - by.get(x));
                for (String k : keys) {
                    LinearLayout row = Emerald.hrow(this);
                    row.setMinimumHeight(dp(32));
                    row.addView(Views.text(this, Ledger.whyName(k), 14.5f, Emerald.TTL, true), textWeight());
                    int n = by.get(k);
                    row.addView(Emerald.value(this, n + "  ·  " + Math.round(100f * n / done) + "%", 14));
                    w.addView(row, Views.full(-1, 2));
                }
                int left = losses - done;
                if (left > 0) {
                    TextView go = Views.text(this, (done == 0 ? "None of these " + losses + (losses == 1 ? " loss is" : " losses are") + " reviewed yet. " : left + (left == 1 ? " loss" : " losses") + " not reviewed. ")
                            + "Review them in History  ›", 13, Emerald.VAL, false);
                    go.setSingleLine(false);
                    go.setPadding(0, dp(6), 0, dp(4));
                    go.setOnClickListener(v -> { histResult = 3; builtMode = -1; go(M_HISTORY); });
                    w.addView(go, Views.full(-1, 2));
                }
                addWin(w, 12);
            }
        }
        }

        if (repTab == 0 && r.all.n >= 5) {
        // ---- where you lose: the worst of each list in the other views, pulled onto the first one ----
            int overall = r.all.pct(), base = overall - 4; // a point or two under the average is noise
            List<View> rows = new ArrayList<>();
            List<Ledger.Mon> fs = new ArrayList<>(r.foes);
            fs.removeIf(m -> m.brought.n < 3 || m.brought.pct() >= base);
            fs.sort((x, y) -> x.brought.pct() != y.brought.pct() ? x.brought.pct() - y.brought.pct() : y.brought.n - x.brought.n);
            for (int i = 0; i < fs.size() && i < 3; i++) {
                Ledger.Mon m = fs.get(i);
                LinearLayout row = statRow(java.util.Collections.singletonList(m.name), capped(m.name, "when they bring it"), m.brought);
                row.setBackground(Emerald.rowRipple());
                row.setOnClickListener(v -> { repFilter.vs = m.name; repChanged(); homeScroll.scrollTo(0, 0); });
                rows.add(row);
            }
            Ledger.Pair fl = worst(r.foeLeads, 2, base), ml = worst(r.leads, 3, base), mb = worst(r.backs, 3, base);
            if (fl != null) rows.add(loseRow(java.util.Arrays.asList(fl.a, fl.b), capped(fl.a + " + " + fl.b, "when they lead it"), fl.wl, 2));
            if (ml != null) rows.add(loseRow(java.util.Arrays.asList(ml.a, ml.b), capped(ml.a + " + " + ml.b, "when you lead it"), ml.wl, 1));
            if (mb != null) rows.add(loseRow(java.util.Arrays.asList(mb.a, mb.b), capped(mb.a + " + " + mb.b, "when it is your back pair"), mb.wl, 1));
            Ledger.Mon wm = null;
            for (Ledger.Mon m : r.mine) if (m.brought.n >= 3 && m.brought.pct() < base && (wm == null || m.brought.pct() < wm.brought.pct())) wm = m;
            if (wm != null) rows.add(loseRow(java.util.Collections.singletonList(wm.name), capped(wm.name, "when you bring it"), wm.brought, 1));
            if (!rows.isEmpty()) {
                LinearLayout w = section("lose", "Where you lose", "Each of these is at least 5 points under your overall " + overall + "%. Tap a row for the full list.");
                w.addView(statHead("Won"), Views.full(-1, 8));
                for (View v : rows) w.addView(v, Views.full(-1, 4));
                addWin(w, 12);
            }
        }

        if (repTab == 0) {
        // ---- by team ----
        if (repFilter.team.isEmpty() && !useCur && repFilter.version.isEmpty()) {
            java.util.LinkedHashMap<String, int[]> byTeam = new java.util.LinkedHashMap<>();
            for (History.E e : list) if (!e.tkey.isEmpty()) byTeam.computeIfAbsent(e.tkey, k -> new int[3])[e.result == 'W' ? 0 : e.result == 'L' ? 1 : 2]++;
            if (byTeam.size() > 1) {
                LinearLayout tw = section("teams", "By team", null);
                for (java.util.Map.Entry<String, int[]> en : byTeam.entrySet()) {
                    LinearLayout row = Emerald.hrow(this);
                    row.setMinimumHeight(dp(36));
                    TextView n = Views.text(this, teamName.get(en.getKey()), 14.5f, Emerald.TTL, true);
                    n.setPadding(0, 0, dp(8), 0);
                    row.addView(n, textWeight());
                    int[] c = en.getValue();
                    row.addView(Emerald.value(this, record(c[0], c[1], c[2]), 14));
                    row.setBackground(Emerald.rowRipple());
                    row.setOnClickListener(v -> { repCurrent = false; repFilter.team = en.getKey(); repChanged(); });
                    tw.addView(row, Views.full(-1, 4));
                }
                addWin(tw, 12);
            }
        }
        }

        if (repTab == 0) {
        // ---- team versions: one team's versions, newest first, each with what changed from the one before ----
        String verTeam = useCur ? curKey : repFilter.team; // "Any team" has no one team: By team leads to each
        if (!verTeam.isEmpty()) {
            String keep = repFilter.version;
            repFilter.version = "";
            if (repVerFromCur && !keep.isEmpty() && anyCur) repFilter.members = curSix; // picked from the current six: the list stays as it was
            List<History.E> base = Ledger.filter(all, repFilter); // the same filters, every version
            repFilter.version = keep;
            repFilter.members = useCur ? curSix : null;
            java.util.Map<String, List<History.E>> byVer = new java.util.HashMap<>();
            Ledger.WL before = new Ledger.WL();
            for (History.E e : base) {
                if (!verTeam.equals(e.tkey)) continue;
                if (!e.teamVer.isEmpty()) byVer.computeIfAbsent(e.teamVer, k -> new ArrayList<>()).add(e);
                else if (e.result == 'W' || e.result == 'L') before.add(e.result == 'W');
            }
            if (byVer.size() >= 2 || (!byVer.isEmpty() && !keep.isEmpty())) {
                String tn = teamName.get(verTeam);
                LinearLayout w = section("versions", "Versions of " + tn,
                        "Any change to a Pokémon, move, item or stat starts a new version. Tap one to see only its battles.");
                // In the order the versions were first played, newest first: a version gone back to keeps its place.
                List<String> order = new ArrayList<>(byVer.keySet());
                order.sort((x, y) -> Long.compare(firstTime(byVer.get(y)), firstTime(byVer.get(x))));
                List<View> rows = new ArrayList<>();
                for (int i = 0; i < order.size(); i++) {
                    String v = order.get(i);
                    List<History.E> games = byVer.get(v);
                    Ledger.Ver me = Ledger.version(this, prefs, verTeam, v);
                    // The version this one was made from: the one it wrote down, or (before 0.58) the one played before it.
                    Ledger.Ver older = me == null ? null : Ledger.versionAt(this, prefs, me.parent);
                    for (int k = i + 1; k < order.size() && older == null && me != null; k++) older = Ledger.version(this, prefs, verTeam, order.get(k));
                    long first = firstTime(games), last = games.get(0).time;
                    String when = dayDate(first).equals(dayDate(last)) ? dayDate(first) : dayDate(first) + " – " + dayDate(last);
                    LinearLayout row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.VERTICAL);
                    row.setPadding(dp(8), dp(6), dp(8), dp(6));
                    LinearLayout l1 = Emerald.hrow(this);
                    boolean isCur = v.equals(curVer) && verTeam.equals(curKey);
                    TextView nm = Views.text(this, when + (isCur ? "  ·  current" : ""), 14.5f, Emerald.TTL, true);
                    l1.addView(nm, textWeight());
                    Ledger.WL wl = Ledger.record(games);
                    l1.addView(Views.text(this, wl.n == 0 ? "–" : wl.w + "–" + (wl.n - wl.w) + "  ·  " + wl.pct() + "%", 14, pctInk(wl), true));
                    row.addView(l1);
                    TextView cnt = Emerald.dim(this, games.size() + (games.size() == 1 ? " battle" : " battles")
                            + (me != null && !me.name.isEmpty() && !me.name.equals(tn) ? "  ·  named “" + me.name + "” then" : ""), 12.5f);
                    cnt.setSingleLine(false);
                    row.addView(cnt, Views.full(-1, 1));
                    List<String> ch = new ArrayList<>();
                    if (me != null && older == null) ch.add("First version recorded");
                    else if (me != null) {
                        if (!older.team.equals(me.team)) ch.add("Copied from " + (teamName.containsKey(older.team) ? teamName.get(older.team) : older.name));
                        ch.addAll(Ledger.changes(older.text, me.text));
                        if (ch.isEmpty()) ch.add("Small change");
                    }
                    for (String c : ch) {
                        TextView ct = Views.text(this, c, 13, Emerald.TTL, false); // wraps: a long change is never cut off
                        row.addView(ct, Views.full(-1, 2));
                    }
                    // Did the change help? This version against the one it was made from, when both have battles in view.
                    List<History.E> before0 = older == null || !older.team.equals(verTeam) ? null : byVer.get(older.v);
                    if (before0 != null && me != null) {
                        List<String> chg = Ledger.changes(older.text, me.text);
                        long bFirst = firstTime(before0), bLast = before0.get(0).time;
                        String bWhen = dayDate(bFirst).equals(dayDate(bLast)) ? dayDate(bFirst) : dayDate(bFirst) + " – " + dayDate(bLast);
                        TextView cmp = Views.text(this, "Compare with the version before  ›", 13, Emerald.dark ? Emerald.VAL : Emerald.NAVY, true);
                        cmp.setPadding(0, dp(6), dp(12), dp(4));
                        cmp.setOnClickListener(x -> compareVersions(bWhen, before0, when, games, chg));
                        row.addView(cmp, new LinearLayout.LayoutParams(-2, -2));
                    }
                    boolean on = v.equals(keep);
                    if (on) {
                        int ink = Emerald.dark ? Emerald.VAL : Emerald.NAVY;
                        GradientDrawable g = Views.round((ink & 0x00FFFFFF) | 0x1F000000, 10);
                        g.setStroke(dp(1.5f), ink);
                        row.setBackground(g);
                    } else row.setBackground(Emerald.rowRipple());
                    boolean fromCur = useCur;
                    row.setOnClickListener(x -> {
                        if (on) { // back to the view the version was picked from
                            repFilter.version = "";
                            if (repVerFromCur) { repFilter.team = ""; repCurrent = true; }
                        } else {
                            if (keep.isEmpty()) repVerFromCur = fromCur;
                            repFilter.version = v;
                            repFilter.team = verTeam;
                            repCurrent = false;
                        }
                        repChanged();
                    });
                    rows.add(row);
                }
                if (before.n > 0) {
                    TextView bt = Emerald.dim(this, "Before versions were kept (0.56): " + before.w + "–" + (before.n - before.w) + ". Those battles can't be told apart by version.", 12.5f);
                    bt.setSingleLine(false);
                    bt.setPadding(dp(8), dp(4), dp(8), 0);
                    rows.add(bt);
                }
                sectionRows(w, rows, 4);
                addWin(w, 12);
            }
        }
        }

        if (repTab == 1) {
        // ---- your Pokémon ----
        boolean megas = false;
        for (Ledger.Mon m : r.mine) if (m.mega.n > 0) megas = true;
        if (!r.mine.isEmpty()) {
            LinearLayout w = section("mine", "Your Pokémon", "Win rate when brought, when leading" + (megas ? " and when Mega Evolved." : "."));
            w.addView(megas ? statHead("Brought", "Led", "Mega") : statHead("Brought", "Led"), Views.full(-1, 8));
            List<View> rows = new ArrayList<>();
            for (Ledger.Mon m : r.mine) {
                if (m.brought.n == 0 && m.team.n == 0) continue;
                rows.add(megas ? statRow(java.util.Collections.singletonList(m.name), m.name, m.brought, m.led, m.mega)
                        : statRow(java.util.Collections.singletonList(m.name), m.name, m.brought, m.led));
            }
            sectionRows(w, rows, 6);
            addWin(w, 12);
        }
        pairSection("leads", "Your leads", r.leads);
        pairSection("backs", "Your back pairs", r.backs);
        }

        if (repTab == 2) {
        // ---- opposing Pokémon ----
        if (!r.foes.isEmpty()) {
            LinearLayout w = section("foes", "Opposing Pokémon",
                    "Your win rate when it was on their team, when they brought it and when it led. Tap one to see only those battles. Hold one to write a note that shows at team preview.");
            w.addView(chipRow(java.util.Arrays.asList("Most seen", "Toughest"), repToughest ? 1 : 0, i -> { repToughest = i == 1; repChanged(); }), Views.full(-2, 8));
            w.addView(statHead("On team", "Brought", "Led"), Views.full(-1, 8));
            List<Ledger.Mon> fs = new ArrayList<>(r.foes);
            if (repToughest) {
                fs.removeIf(m -> m.team.n < 3);
                fs.sort((x, y) -> x.team.pct() != y.team.pct() ? x.team.pct() - y.team.pct() : y.team.n - x.team.n);
            }
            List<View> rows = new ArrayList<>();
            for (Ledger.Mon m : fs) {
                String note = monNote(m.name);
                LinearLayout row = statRow(java.util.Collections.singletonList(m.name), note.isEmpty() ? m.name : capped(m.name, note), m.team, m.brought, m.led);
                row.setBackground(Emerald.rowRipple());
                row.setOnLongClickListener(v -> { editMonNote(m.name, this::repChanged); return true; });
                row.setOnClickListener(v -> { repFilter.vs = m.name; repChanged(); homeScroll.scrollTo(0, 0); });
                rows.add(row);
            }
            if (rows.isEmpty()) w.addView(Emerald.dim(this, "Nothing faced three times yet.", 13), Views.full(-1, 6));
            sectionRows(w, rows, 8);
            addWin(w, 12);
        }
        pairSection("foeLeads", "Opposing leads", r.foeLeads);
        }

        if (repTab == 3) {
        // ---- best-of sets ----
        if (!r.sets.isEmpty()) {
            LinearLayout w = section("sets", "Best-of sets", r.setsWon + " won, " + r.setsLost + " lost");
            List<View> rows = new ArrayList<>();
            for (Ledger.SetRec s : r.sets) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.VERTICAL);
                LinearLayout l1 = Emerald.hrow(this);
                TextView res = Views.text(this, !s.complete() ? "Unfinished" : s.tied() ? "Tied " + s.w + "–" + s.l : s.won() ? "Won " + s.w + "–" + s.l : "Lost " + s.w + "–" + s.l, 14,
                        !s.complete() || s.tied() ? Emerald.DIM : s.won() ? GOOD : BAD, true);
                l1.addView(res);
                TextView who = Views.text(this, "  vs " + s.opp, 14, Emerald.TTL, false);
                l1.addView(who, textWeight());
                row.addView(l1);
                StringBuilder g = new StringBuilder();
                for (History.E e : s.games) g.append(g.length() > 0 ? " " : "").append(e.result == 'W' ? "W" : e.result == 'L' ? "L" : "T");
                row.addView(Emerald.dim(this, g + "  ·  " + shortDate(s.time), 12.5f), Views.full(-1, 1));
                row.setPadding(0, dp(4), 0, dp(4));
                rows.add(row);
            }
            sectionRows(w, rows, 5);
            addWin(w, 12);
        } else {
            TextView t = Views.text(this, "No best-of sets among these battles.", 15, Emerald.dark ? Emerald.DIM : Emerald.NAVY, false);
            homeCol.addView(t, Views.full(-1, 12));
        }
        }

        // ---- moves: read from their own file, and only when asked for ----
        if (repTab == 1) moveSection(list, false);
        if (repTab == 2) moveSection(list, true);

        // Battles saved before moves were kept: their replay files are read once, in the background.
        boolean todo = false;
        for (History.E e : all) if (!e.scanned && !e.replay.isEmpty()) { todo = true; break; }
        if (todo && !backfilling) {
            backfilling = true;
            new Thread(() -> {
                int n = Ledger.backfill(this, prefs);
                main.post(() -> { backfilling = false; if (n > 0 && homeMode == M_REPORTS) repChanged(); });
            }, "ledger-backfill").start();
        }
        if (backfilling) {
            TextView t = Emerald.dim(this, "Reading saved replays for moves, Megas and team sheets…", 12.5f);
            t.setSingleLine(false);
            t.setPadding(dp(4), 0, dp(4), 0);
            homeCol.addView(t, Views.full(-1, 10));
        }
    }

    /** The pair with the lowest win rate among those played at least `min` times and under `below` percent. */
    private static Ledger.Pair worst(List<Ledger.Pair> pairs, int min, int below) {
        Ledger.Pair w = null;
        for (Ledger.Pair p : pairs)
            if (p.wl.n >= min && p.wl.pct() < below && (w == null || p.wl.pct() < w.wl.pct() || (p.wl.pct() == w.wl.pct() && p.wl.n > w.wl.n))) w = p;
        return w;
    }

    /** A name with a smaller, dimmer line under it saying what the number beside it counts. */
    private static CharSequence capped(String name, String caption) {
        SpannableStringBuilder sb = new SpannableStringBuilder(name).append('\n');
        int st = sb.length();
        sb.append(caption);
        sb.setSpan(new ForegroundColorSpan(Emerald.DIM), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new android.text.style.RelativeSizeSpan(0.88f), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sb;
    }

    /** A row of "Where you lose" that opens the Reports view holding its full list. */
    private LinearLayout loseRow(List<String> icons, CharSequence name, Ledger.WL wl, int tab) {
        LinearLayout row = statRow(icons, name, wl);
        row.setBackground(Emerald.rowRipple());
        row.setOnClickListener(v -> { repTab = tab; repChanged(); homeScroll.scrollTo(0, 0); });
        return row;
    }

    private void pairSection(String key, String title, List<Ledger.Pair> pairs) {
        if (pairs.isEmpty()) return;
        LinearLayout w = section(key, title, null);
        w.addView(statHead("Won"), Views.full(-1, 8));
        List<View> rows = new ArrayList<>();
        for (Ledger.Pair p : pairs) rows.add(statRow(java.util.Arrays.asList(p.a, p.b), p.a + " + " + p.b, p.wl));
        sectionRows(w, rows, 5);
        addWin(w, 12);
    }

    private void moveSection(List<History.E> list, boolean foe) {
        boolean open = foe ? repFoeMoves : repMoves;
        LinearLayout w = section(foe ? "foeMoves" : "moves", foe ? "Opposing moves" : "Your moves",
                open ? "How often each move was chosen, and in how many of the Pokémon's battles." : null);
        addWin(w, 12);
        if (!open) {
            TextView show = Views.text(this, "Show", 13.5f, Emerald.dark ? Emerald.VAL : Emerald.NAVY, true);
            show.setGravity(Gravity.CENTER);
            show.setBackground(Emerald.rowRipple());
            show.setOnClickListener(v -> { if (foe) repFoeMoves = true; else repMoves = true; repChanged(); });
            w.addView(show, Views.full(40, 2));
            return;
        }
        TextView wait = Emerald.dim(this, "Reading…", 13);
        w.addView(wait, Views.full(-1, 6));
        new Thread(() -> {
            Ledger.pruneMoves(this, History.all(prefs));
            List<Ledger.MoveUse> use = Ledger.moveUse(this, list, foe);
            main.post(() -> {
                if (w.getParent() == null) return; // the page was rebuilt meanwhile
                w.removeView(wait);
                if (use.isEmpty()) {
                    TextView none = Emerald.dim(this, "No moves recorded for these battles. They are kept from this version on, and read from saved replay files for older battles.", 13);
                    none.setSingleLine(false);
                    w.addView(none, Views.full(-1, 6));
                    return;
                }
                List<View> rows = new ArrayList<>();
                for (Ledger.MoveUse u : use) {
                    LinearLayout box = new LinearLayout(this);
                    box.setOrientation(LinearLayout.VERTICAL);
                    LinearLayout head = Emerald.hrow(this);
                    head.addView(monIcons(java.util.Collections.singletonList(u.species), 36, 32));
                    TextView n = Views.text(this, u.species, 14, Emerald.TTL, true);
                    n.setPadding(dp(6), 0, dp(6), 0);
                    head.addView(n, textWeight());
                    head.addView(Emerald.dim(this, u.games + (u.games == 1 ? " battle" : " battles"), 12.5f));
                    box.addView(head);
                    for (java.util.Map.Entry<String, int[]> mv : u.moves.entrySet()) {
                        LinearLayout row = Emerald.hrow(this);
                        row.setPadding(dp(42), 0, 0, 0);
                        TextView mn = Views.text(this, mv.getKey(), 13.5f, Emerald.TTL, false);
                        row.addView(mn, textWeight());
                        int[] c = mv.getValue();
                        row.addView(Emerald.dim(this, c[0] + "×  ·  " + Math.round(100f * c[1] / u.games) + "% of battles", 12.5f));
                        box.addView(row, Views.full(-1, 3));
                    }
                    rows.add(box);
                }
                sectionRows(w, rows, 6);
            });
        }, "ledger-moves").start();
    }

    // ---------------- game plans ----------------

    private static String recText(Ledger.WL wl) {
        return wl.n == 0 ? "No battles yet" : wl.w + "–" + (wl.n - wl.w) + "  ·  " + wl.pct() + "% won";
    }

    /** History → Game plans: the opposing teams you have plans for, each with your record against it. */
    private void buildPlans() {
        List<Ledger.Arch> archs = Ledger.archs(prefs);
        List<History.E> all = History.all(prefs);
        pageHeader("Game plans", archs.size() + (archs.size() == 1 ? " team" : " teams"));
        TextView intro = Emerald.dim(this, archs.isEmpty()
                ? "Save a team you keep running into, then write down how you want to play it: your leads, your back two and notes. When that team shows up at team preview, the plan appears above your picks."
                : "When one of these teams shows up at team preview, its plans appear above your picks.", 13.5f);
        intro.setSingleLine(false);
        intro.setPadding(dp(4), 0, dp(4), 0);
        homeCol.addView(intro, Views.full(-1, 4));
        for (Ledger.Arch a : archs) {
            LinearLayout w = new LinearLayout(this);
            w.setOrientation(LinearLayout.VERTICAL);
            w.setBackground(Emerald.button(Emerald.WIN));
            w.setPadding(dp(14), dp(10), dp(10), dp(10));
            LinearLayout top = Emerald.hrow(this);
            TextView nm = Views.text(this, a.name, 16.5f, Emerald.TTL, true);
            top.addView(nm, textWeight());
            top.addView(Views.chevron(this, Emerald.DIM), new LinearLayout.LayoutParams(dp(20), dp(20)));
            w.addView(top);
            w.addView(monIcons(a.team, 46, 42), Views.full(-1, 4));
            int plans = 0;
            for (Ledger.Plan pl : a.plans) if (!pl.empty()) plans++;
            w.addView(Emerald.dim(this, recText(Ledger.record(Ledger.archGames(prefs, all, a))) + "  ·  " + plans + (plans == 1 ? " plan" : " plans"), 12.5f), Views.full(-1, 4));
            w.setClickable(true);
            w.setOnClickListener(v -> { planId = a.id; go(M_PLAN); });
            addWin(w, 12);
        }
        int need = Math.max(3, Math.min(6, prefs.getInt("archMatch", 5)));
        LinearLayout g = groupCard();
        addRow(g, listRow("A team counts when it shares", "", need + " of 6 Pokémon", v -> new Sheet(this).setTitle("A team counts when it shares at least")
                .setItems(new String[]{"3 of 6 Pokémon", "4 of 6 Pokémon", "5 of 6 Pokémon", "6 of 6 Pokémon"}, (d, i) -> {
                    prefs.edit().putInt("archMatch", i + 3).apply();
                    builtMode = -1;
                    refresh();
                }).show()));
        addWin(g, 16);
        footBar.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        footBar.setPadding(dp(14), dp(6), dp(14), dp(8));
        footBar.addView(primaryButton("+  New team to plan for", v -> new Sheet(this).setTitle("New team to plan for")
                .setItems(new String[]{"A team you have faced", "Paste from the clipboard (Showdown text or pokepast.es link)"},
                        (d, i) -> { if (i == 0) pickFacedTeam(); else pasteTeam(t -> {
                            List<String> sp = new ArrayList<>();
                            for (Team.Set s : Team.parse(t[1])) if (s.species != null && !s.species.isEmpty()) sp.add(s.species.replaceFirst("-Mega(-[XYZ])?$", ""));
                            if (sp.isEmpty()) { notice("No team on the clipboard."); return; }
                            newArch(t[0], sp);
                        }); }).show()), new LinearLayout.LayoutParams(dp(230), dp(46)));
        footBar.setVisibility(View.VISIBLE);
    }

    /** The opposing teams in the history, most faced first, to turn one into a team to plan for. */
    private void pickFacedTeam() {
        java.util.LinkedHashMap<String, Object[]> seen = new java.util.LinkedHashMap<>(); // sorted species → {team, count, last opponent}
        for (History.E e : History.all(prefs)) {
            List<String> t = Ledger.csv(e.theirs);
            if (t.size() < 4 || e.oppBrought.isEmpty()) continue; // needs a team preview
            List<String> k = new ArrayList<>(t);
            java.util.Collections.sort(k);
            Object[] o = seen.computeIfAbsent(String.join("|", k), x -> new Object[]{t, new int[1], e.opp});
            ((int[]) o[1])[0]++;
        }
        if (seen.isEmpty()) { notice("No battles with a team preview in the history yet."); return; }
        List<Object[]> list = new ArrayList<>(seen.values());
        list.sort((a, b) -> ((int[]) b[1])[0] - ((int[]) a[1])[0]);
        android.app.Dialog[] dlg = new android.app.Dialog[1];
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < list.size() && i < 40; i++) {
            Object[] o = list.get(i);
            @SuppressWarnings("unchecked") List<String> t = (List<String>) o[0];
            int n = ((int[]) o[1])[0];
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(6), dp(6), dp(6), dp(6));
            row.setBackground(Emerald.rowRipple());
            row.addView(monIcons(t, 44, 40));
            row.addView(Emerald.dim(this, n + (n == 1 ? " battle" : " battles") + "  ·  last vs " + o[2], 12.5f), Views.full(-1, 2));
            row.setClickable(true);
            row.setOnClickListener(v -> { if (dlg[0] != null) dlg[0].dismiss(); newArch("", t); });
            col.addView(row, Views.full(-1, i == 0 ? 0 : 2));
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        LinearLayout box = new LinearLayout(this);
        box.addView(sv, new LinearLayout.LayoutParams(-1, list.size() * dp(70) > getResources().getDisplayMetrics().heightPixels * 6 / 10
                ? getResources().getDisplayMetrics().heightPixels * 6 / 10 : -2));
        dlg[0] = new Sheet(this).setTitle("Teams you have faced").setView(box).show();
    }

    private void newArch(String name, List<String> team) {
        Ledger.Arch a = new Ledger.Arch();
        a.id = "a" + Long.toString(System.currentTimeMillis(), 36);
        a.name = name != null && !name.trim().isEmpty() ? name.trim() : team.get(0) + (team.size() > 1 ? " / " + team.get(1) : "");
        a.team.addAll(team.size() > 6 ? team.subList(0, 6) : team);
        a.plans.add(new Ledger.Plan());
        List<Ledger.Arch> l = Ledger.archs(prefs);
        l.add(a);
        Ledger.saveArchs(prefs, l);
        planId = a.id;
        go(M_PLAN);
    }

    /** One team to plan for: its record, your plans against it, and what you have actually brought. */
    private void buildPlan() {
        List<Ledger.Arch> archs = Ledger.archs(prefs);
        Ledger.Arch found = null;
        for (Ledger.Arch x : archs) if (x.id.equals(planId)) found = x;
        if (found == null) { homeMode = M_PLANS; buildPlans(); return; }
        Ledger.Arch a = found;
        Runnable save = () -> Ledger.saveArchs(prefs, archs);
        Runnable redo = () -> { save.run(); builtMode = -1; refresh(); };
        List<History.E> games = Ledger.archGames(prefs, History.all(prefs), a);

        ImageView more = new ImageView(this);
        more.setImageResource(R.drawable.ic_dots);
        more.setColorFilter(Emerald.dark ? Emerald.TTL : Emerald.NAVY);
        more.setPadding(dp(8), dp(8), dp(8), dp(8));
        more.setBackground(Emerald.rowRipple());
        more.setContentDescription("Rename or delete");
        more.setOnClickListener(v -> new Sheet(this).setItems(new String[]{"Rename", "Delete this team and its plans"}, (d, i) -> {
            if (i == 0) {
                EditText f = field("Name", false);
                f.setText(a.name);
                f.setSelectAllOnFocus(true);
                new Sheet(this).setTitle("Name").setView(f).setPositiveButton("Set", (d2, x) -> {
                    String t = f.getText().toString().trim();
                    if (!t.isEmpty()) a.name = t;
                    redo.run();
                }).setNegativeButton("Cancel", null).show();
            } else new Sheet(this).setMessage("Delete \"" + a.name + "\" and its plans?")
                    .setPositiveButton("Delete", (d2, x) -> { archs.remove(a); save.run(); go(M_PLANS); })
                    .setNegativeButton("Cancel", null).show();
        }).show());
        LinearLayout hx = Emerald.hrow(this);
        hx.addView(more, new LinearLayout.LayoutParams(dp(40), dp(40)));
        pageHeader(a.name, "", hx);

        LinearLayout tw = Emerald.win(this);
        tw.addView(monIcons(a.team, 50, 46));
        tw.addView(Emerald.value(this, recText(Ledger.record(games)), 17), Views.full(-1, 6));
        int need = Ledger.need(prefs, a);
        TextView nt = Emerald.dim(this, games.size() + (games.size() == 1 ? " battle" : " battles") + " against teams sharing at least " + need + " of these Pokémon", 12.5f);
        nt.setSingleLine(false);
        tw.addView(nt, Views.full(-1, 2));
        addWin(tw, 4);

        // Your Pokémon to choose from: the team in use, then anything else you brought against this team.
        java.util.LinkedHashSet<String> mine = new java.util.LinkedHashSet<>();
        Teams.T cur = Teams.current(prefs);
        if (cur != null) for (Team.Set s : cur.sets()) if (s.species != null && !s.species.isEmpty()) mine.add(s.species.replaceFirst("-Mega(-[XYZ])?$", ""));
        for (History.E e : games) mine.addAll(Ledger.csv(e.mine));

        for (int pi = 0; pi < a.plans.size(); pi++) {
            Ledger.Plan pl = a.plans.get(pi);
            LinearLayout w = Emerald.win(this);
            LinearLayout head = Emerald.hrow(this);
            head.addView(Emerald.label(this, "Plan " + (pi + 1)), textWeight());
            TextView del = Views.text(this, "✕", 15, Emerald.DIM, true);
            del.setGravity(Gravity.CENTER);
            del.setBackground(Emerald.rowRipple());
            del.setContentDescription("Delete plan " + (pi + 1));
            del.setOnClickListener(v -> {
                if (pl.empty()) { a.plans.remove(pl); redo.run(); return; }
                new Sheet(this).setMessage("Delete this plan?").setPositiveButton("Delete", (d, x) -> { a.plans.remove(pl); redo.run(); })
                        .setNegativeButton("Cancel", null).show();
            });
            head.addView(del, new LinearLayout.LayoutParams(dp(36), dp(32)));
            w.addView(head);
            w.addView(planSlots("Lead", pl.lead, mine, redo), Views.full(-1, 4));
            w.addView(planSlots("Back", pl.back, mine, redo), Views.full(-1, 8));
            List<History.E> pg = Ledger.planGames(games, pl);
            if (!pl.leads().isEmpty() || !pl.backs().isEmpty()) {
                StringBuilder marks = new StringBuilder();
                for (int k = pg.size() - 1; k >= 0 && marks.length() < 40; k--) marks.append(pg.get(k).result == 'W' ? " W" : pg.get(k).result == 'L' ? " L" : " T");
                TextView rec = Emerald.dim(this, "Played this way: " + recText(Ledger.record(pg)) + (marks.length() > 0 ? "  ·" + marks : ""), 12.5f);
                rec.setSingleLine(false);
                w.addView(rec, Views.full(-1, 8));
            }
            EditText notes = field("Notes: turn 1, what to watch for…", false);
            notes.setSingleLine(false);
            notes.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            notes.setMinLines(2);
            notes.setGravity(Gravity.TOP);
            notes.setPadding(dp(12), dp(10), dp(12), dp(10));
            notes.setText(pl.notes);
            notes.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence x, int a2, int b2, int c2) { }
                @Override public void onTextChanged(CharSequence x, int a2, int b2, int c2) { }
                @Override public void afterTextChanged(Editable ed) { pl.notes = ed.toString(); save.run(); }
            });
            w.addView(notes, Views.full(-2, 8));
            addWin(w, 12);
        }
        addWin(winButton("+  Add a plan", v -> { a.plans.add(new Ledger.Plan()); redo.run(); }), 12);

        // What you actually did against it: each lead and back you brought, with its record.
        java.util.LinkedHashMap<String, Object[]> combos = new java.util.LinkedHashMap<>();
        for (History.E e : games) {
            List<String> l = Ledger.myLeads(e), b = Ledger.back(e);
            if (l.isEmpty()) continue;
            java.util.Collections.sort(l);
            java.util.Collections.sort(b);
            Object[] o = combos.computeIfAbsent(String.join("+", l) + "/" + String.join("+", b), k -> new Object[]{l, b, new Ledger.WL()});
            if (e.result == 'W' || e.result == 'L') ((Ledger.WL) o[2]).add(e.result == 'W');
        }
        if (!combos.isEmpty()) {
            LinearLayout w = section("combos", "What you have brought against it", "Tap one to make it a plan.");
            List<Object[]> cl = new ArrayList<>(combos.values());
            cl.sort((x, y) -> ((Ledger.WL) y[2]).n - ((Ledger.WL) x[2]).n);
            List<View> rows = new ArrayList<>();
            for (Object[] o : cl) {
                @SuppressWarnings("unchecked") List<String> l = (List<String>) o[0], b = (List<String>) o[1];
                LinearLayout row = Emerald.hrow(this);
                row.setMinimumHeight(dp(44));
                row.setBackground(Emerald.rowRipple());
                row.addView(monIcons(l, 36, 32));
                TextView sep = Views.text(this, "then", 11.5f, Emerald.DIM, false);
                sep.setPadding(dp(6), 0, dp(6), 0);
                row.addView(sep);
                row.addView(monIcons(b, 36, 32));
                row.addView(new View(this), textWeight());
                row.addView(statCell((Ledger.WL) o[2]), new LinearLayout.LayoutParams(dp(CELL), -2));
                row.setContentDescription("Led " + String.join(" and ", l) + ", back " + String.join(" and ", b) + ". Tap to make it a plan.");
                row.setOnClickListener(v -> {
                    Ledger.Plan np = new Ledger.Plan();
                    for (int k = 0; k < 2; k++) { if (k < l.size()) np.lead[k] = l.get(k); if (k < b.size()) np.back[k] = b.get(k); }
                    // an untouched first plan is filled in place of adding a second
                    if (a.plans.size() == 1 && a.plans.get(0).empty()) a.plans.set(0, np); else a.plans.add(np);
                    redo.run();
                });
                rows.add(row);
            }
            sectionRows(w, rows, 5);
            addWin(w, 16);
        }
    }

    /** "Lead" or "Back": two slots, each one of your Pokémon or empty; a tap chooses. */
    private View planSlots(String label, String[] slots, java.util.Collection<String> mine, Runnable changed) {
        LinearLayout r = Emerald.hrow(this);
        TextView lb = Views.text(this, label, 13, Emerald.DIM, true);
        r.addView(lb, new LinearLayout.LayoutParams(dp(44), -2));
        for (int i = 0; i < 2; i++) {
            int ix = i;
            String sp = slots[i];
            LinearLayout b = Emerald.hrow(this);
            b.setMinimumHeight(dp(44));
            b.setPadding(dp(6), dp(2), dp(8), dp(2));
            b.setBackground(Views.ripple(Emerald.dark ? Emerald.BTN : Emerald.INNER, 10));
            if (sp.isEmpty()) {
                TextView t = Views.text(this, "Choose", 13.5f, Emerald.DIM, false);
                t.setPadding(dp(6), 0, 0, 0);
                b.addView(t, textWeight());
            } else {
                b.addView(monIcons(java.util.Collections.singletonList(sp), 36, 32));
                TextView t = Views.text(this, sp, 13, Emerald.TTL, false);
                t.setPadding(dp(4), 0, 0, 0);
                b.addView(t, textWeight());
            }
            b.setContentDescription(label + " " + (i + 1) + ": " + (sp.isEmpty() ? "not chosen" : sp));
            b.setClickable(true);
            b.setOnClickListener(v -> {
                List<Picker.Entry> es = new ArrayList<>();
                es.add(new Picker.Entry("", "Nobody", "Leave this slot empty"));
                for (String m : mine) {
                    Picker.Entry en = new Picker.Entry(m, m, "");
                    en.icon = m;
                    es.add(en);
                }
                if (mine.isEmpty()) { notice("Put a team in use first, so there are Pokémon to choose from."); return; }
                Picker.mark = sp;
                Picker.show(this, label + " " + (ix + 1), es, false, id -> { slots[ix] = id; changed.run(); });
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
            if (i > 0) p.leftMargin = dp(8);
            r.addView(b, p);
        }
        return r;
    }

    /** At team preview: when the opponent's team is one you have plans for, they show above your picks. */
    // ---- notes on one opposing Pokémon: shown at team preview whenever it is across from you ----

    private static String noteKey(String species) {
        return Login.toId(species.replaceFirst("-\\*$", "").replaceFirst("-Mega(-[XYZ])?$", ""));
    }

    private String monNote(String species) {
        try { return new JSONObject(prefs.getString("monNotes", "{}")).optString(noteKey(species)); } catch (org.json.JSONException e) { return ""; }
    }

    private void editMonNote(String species, Runnable after) {
        String name = species.replaceFirst("-\\*$", "");
        EditText f = field("How to play against it", false);
        f.setSingleLine(false);
        f.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        f.setPadding(dp(12), dp(10), dp(12), dp(10));
        f.setText(monNote(species));
        f.setSelection(f.getText().length());
        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        box.addView(f, new android.widget.FrameLayout.LayoutParams(-1, -2));
        new Sheet(this).setTitle("Note on " + name).setView(box).setPositiveButton("Save", (d, x) -> {
            try {
                JSONObject o = new JSONObject(prefs.getString("monNotes", "{}"));
                String text = f.getText().toString().trim();
                if (text.isEmpty()) o.remove(noteKey(species)); else o.put(noteKey(species), text);
                prefs.edit().putString("monNotes", o.toString()).apply();
            } catch (org.json.JSONException ignored) { }
            if (after != null) after.run();
        }).setNegativeButton("Cancel", null).show();
    }

    /** At team preview: your notes on the Pokémon across from you, under any game plan, and a link to write one. */
    private void renderMonNotes() {
        List<String> foe = new ArrayList<>();
        for (String sp : battle.foe().preview) foe.add(sp.replaceFirst("-\\*$", ""));
        if (foe.isEmpty()) return;
        LinearLayout w = new LinearLayout(this);
        w.setOrientation(LinearLayout.VERTICAL);
        w.setPadding(dp(12), dp(4), dp(12), dp(4));
        w.setBackground(Views.round(C_PANEL, 12));
        int shown = 0;
        for (String sp : foe) {
            String note = monNote(sp);
            if (note.isEmpty()) continue;
            LinearLayout row = Emerald.hrow(this);
            row.setMinimumHeight(dp(34));
            row.addView(monIcons(java.util.Collections.singletonList(sp), 32, 28));
            SpannableStringBuilder sb = new SpannableStringBuilder(sp);
            sb.setSpan(new ForegroundColorSpan(PsLog.FOE), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new StyleSpan(Typeface.BOLD), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append("  ").append(note);
            TextView t = Views.text(this, "", 13, C_TEXT, false);
            t.setText(sb);
            t.setSingleLine(false); // a note is never cut off
            t.setPadding(dp(6), dp(3), 0, dp(3));
            row.addView(t, textWeight());
            row.setBackground(Emerald.rowRipple());
            row.setContentDescription("Note on " + sp + ": " + note + ". Tap to change it.");
            row.setOnClickListener(v -> editMonNote(sp, this::renderControls));
            w.addView(row);
            shown++;
        }
        TextView add = Views.text(this, shown == 0 ? "+  Note on one of their Pokémon" : "+  Another note", 12.5f, C_DIM, false);
        add.setGravity(Gravity.CENTER_VERTICAL);
        add.setMinHeight(dp(28));
        add.setBackground(Emerald.rowRipple());
        add.setOnClickListener(v -> new Sheet(this).setTitle("Note on which Pokémon?")
                .setItems(foe.toArray(new String[0]), (d, i) -> editMonNote(foe.get(i), this::renderControls)).show());
        w.addView(add);
        controls.addView(w, Views.full(-1, 6));
    }

    private void renderPlanAtPreview(JSONObject req, JSONArray mons, int pick) {
        List<String> foe = new ArrayList<>();
        for (String sp : battle.foe().preview) foe.add(sp.replaceFirst("-\\*$", ""));
        Ledger.Arch a = foe.isEmpty() ? null : Ledger.match(prefs, foe);
        if (a == null) return;
        List<History.E> games = Ledger.archGames(prefs, History.all(prefs), a);
        LinearLayout w = new LinearLayout(this);
        w.setOrientation(LinearLayout.VERTICAL);
        w.setPadding(dp(12), dp(8), dp(12), dp(10));
        GradientDrawable bg = Views.round(C_PANEL, 12);
        bg.setStroke(dp(1.5f), C_ACCENT);
        w.setBackground(bg);
        LinearLayout head = Emerald.hrow(this);
        TextView nm = Views.text(this, "Plan: " + a.name, 14.5f, C_TEXT, true);
        head.addView(nm, textWeight());
        Ledger.WL rec = Ledger.record(games);
        head.addView(Views.text(this, rec.n == 0 ? "First time" : rec.w + "–" + (rec.n - rec.w), 13, C_DIM, true));
        w.addView(head);
        int shown = 0;
        for (Ledger.Plan pl : a.plans) {
            if (pl.empty()) continue;
            shown++;
            List<String> l = pl.leads(), b = pl.backs();
            LinearLayout row = Emerald.hrow(this);
            row.setMinimumHeight(dp(40));
            if (!l.isEmpty()) row.addView(monIcons(l, 36, 32));
            if (!l.isEmpty() && !b.isEmpty()) {
                TextView sep = Views.text(this, "then", 11.5f, C_DIM, false);
                sep.setPadding(dp(6), 0, dp(6), 0);
                row.addView(sep);
            }
            if (!b.isEmpty()) row.addView(monIcons(b, 36, 32));
            row.addView(new View(this), textWeight());
            Ledger.WL pr = Ledger.record(Ledger.planGames(games, pl));
            if (pr.n > 0) {
                TextView rc = Views.text(this, pr.w + "–" + (pr.n - pr.w), 13, C_DIM, true);
                rc.setPadding(0, 0, dp(8), 0);
                row.addView(rc);
            }
            // "Use" picks the plan's Pokémon in order, when all of them are on the team you brought.
            List<Integer> order = new ArrayList<>();
            List<String> want = new ArrayList<>(l);
            want.addAll(b);
            for (String sp : want) for (int i = 0; mons != null && i < mons.length(); i++) {
                String have = mons.optJSONObject(i).optString("details").split(",")[0].replaceFirst("-Mega(-[XYZ])?$", "");
                if (have.equals(sp) && !order.contains(i + 1)) { order.add(i + 1); break; }
            }
            if (pick > 0 && order.size() == want.size() && !want.isEmpty() && want.size() <= pick) {
                TextView use = Views.button(this, "Use", C_ACCENT, v -> {
                    previewOrder.clear();
                    previewOrder.addAll(order);
                    if (previewOrder.size() == pick) {
                        StringBuilder s = new StringBuilder();
                        for (int k : previewOrder) s.append(k);
                        for (int k = 1; k <= mons.length(); k++) if (!previewOrder.contains(k)) s.append(k);
                        sendChoice("team " + s);
                    } else refresh();
                });
                use.setContentDescription("Use this plan: pick " + String.join(", ", want));
                row.addView(use, new LinearLayout.LayoutParams(dp(64), dp(36)));
            }
            w.addView(row, Views.full(-1, 4));
            if (!pl.notes.trim().isEmpty()) {
                TextView nt = Views.text(this, pl.notes.trim(), 13, C_TEXT, false);
                nt.setLineSpacing(dp(2), 1f);
                w.addView(nt, Views.full(-1, 2));
            }
        }
        if (shown == 0) w.addView(Views.text(this, "No plan written for this team yet.", 13, C_DIM, false), Views.full(-1, 4));
        controls.addView(w, Views.full(-1, 6));
    }

    /** A history row's replay: the saved file if there is one, else the uploaded one on replay.pokemonshowdown.com. */
    /** Opens a saved replay. A battle from History brings its room along, so the viewer finds its stars, notes and calls. */
    private History.E replayOf; // the battle whose replay is open, and its star count then: History's card is redrawn if it changed there
    private int replayStars;

    private void openReplay(android.net.Uri uri, History.E e) {
        android.content.Intent in = new android.content.Intent(this, ReplayActivity.class).setData(uri).putExtra("me", username);
        replayOf = e;
        replayStars = e == null ? 0 : e.stars;
        if (e != null) {
            in.putExtra("room", e.room).putExtra("keyTurn", e.keyTurn);
            if (e.stars > 0 && !e.starSeen) { e.starSeen = true; History.save(prefs, History.all(prefs)); builtMode = -1; }
        }
        startActivity(in);
    }

    private void openHistoryReplay(History.E e) {
        String online = e.uploaded && e.room.startsWith("battle-") ? "https://replay.pokemonshowdown.com/" + e.room.substring(7) : null;
        if (e.replay.isEmpty()) {
            if (online != null) openUrl(online);
            else notice("No replay of this battle (turn on Save replays or Upload replays in Options).");
            return;
        }
        new Thread(() -> {
            ReplayFiles.Item found = null;
            for (ReplayFiles.Item it : ReplayFiles.list(this, prefs)) if (it.name.equals(e.replay)) { found = it; break; }
            ReplayFiles.Item f = found;
            main.post(() -> {
                if (f != null) openReplay(f.uri, e);
                else if (online != null) openUrl(online);
                else notice("The saved replay isn't in the replay folder any more.");
            });
        }, "history-replay").start();
    }

    private void openUrl(String url) {
        try { startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))); }
        catch (Exception ex) { notice("No browser to open " + url); }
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
        renderSheetOverlay(preview ? foe : null);
        renderMovesOverlay(!preview && !battle.ended && battle.request != null && opt("theirMoves", false) && study());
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
            GradientDrawable cellBg = Views.round(0xCC161A21, 10);
            String ff = mode() == Train.EVENT ? "" : Login.toId(Focus.foe(Focus.key(prefs)));
            if (!ff.isEmpty() && Login.toId(sp.replaceFirst("-\\*$", "")).equals(ff)) cellBg.setStroke(dp(1.5f), C_FOCUS); // the Pokémon your focus names
            cell.setBackground(cellBg);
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
            if (logFull) { logFull = false; controls.setVisibility(View.VISIBLE); logToggle.setText("Full log"); } // your turn: the controls come back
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

    /** The Pokémon in this slot used Revival Blessing: the server wants a fainted Pokémon, not a healthy one. */
    private static boolean reviving(JSONArray mons, int slot) {
        JSONObject p = mons == null ? null : mons.optJSONObject(slot);
        return p != null && p.optBoolean("reviving");
    }

    private int fallen(JSONArray mons) {
        int n = 0;
        List<Integer> taken = pickedSwitches();
        if (mons != null) for (int i = 0; i < mons.length(); i++) if (fainted(mons.optJSONObject(i)) && !taken.contains(i + 1)) n++;
        return n;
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
        if (opt("turnSummary", false) && mode() != Train.EVENT) turnSummary();
        callResults();
        if (battle.ended) {
            String w = battle.winner == null ? "Tie!" : (battle.winner.equals(username) ? "You won!" : battle.winner + " won.");
            if (battle.isBestOf()) {
                int[] wins = battle.wins();
                boolean p1me = battle.mine() == battle.p1;
                int mine = wins[p1me ? 0 : 1], theirs = wins[p1me ? 1 : 0];
                String score = (battle.request != null ? "You " : battle.mine().name + " ") + mine + "–" + theirs + " " + battle.foe().name;
                if (midSet(battle)) {
                    prompt((battle.winner == null ? "Game " + battle.game + " was a tie." : battle.winner.equals(username) ? "You won game " + battle.game + "!" : battle.winner + " won game " + battle.game + ".")
                            + "\nBest-of-" + battle.bestOf + " · " + score);
                    if (battle.request != null) renderSetControls();
                    History.E played = battle.request != null && mode() != Train.EVENT ? History.find(prefs, battle.room) : null;
                    if (played != null) {
                        // Between games: what to change, while there is still a game to change it in
                        TextView nb = Views.text(this, played.note.isEmpty() ? "What will you change next game?" : played.note, 15, played.note.isEmpty() ? Emerald.HINT : Emerald.TTL, false);
                        nb.setBackground(Emerald.field());
                        nb.setPadding(dp(12), dp(10), dp(12), dp(10));
                        nb.setMinHeight(dp(44));
                        nb.setGravity(Gravity.CENTER_VERTICAL);
                        nb.setOnClickListener(v -> reviewBattle(played));
                        controls.addView(nb, Views.full(-2, 8));
                    }
                    controls.addView(Views.button(this, "Back to menu (the next game still opens)", C_BTN, v -> leaveBattle()), Views.full(50, 8));
                    return;
                }
                String setWinner = battle.bestOfRoom != null && boEnded.containsKey(battle.bestOfRoom) ? boEnded.get(battle.bestOfRoom)
                        : battle.winner == null ? "" : battle.winner;
                boolean forfeited = !battle.seriesOver(); // decided by a forfeit, not by the games
                w = (setWinner.isEmpty() ? "The set is tied" : Login.toId(setWinner).equals(Login.toId(username)) ? "You won the set" : setWinner + " won the set")
                        + (forfeited ? " by forfeit (" + mine + "–" + theirs + ")." : " " + Math.max(mine, theirs) + "–" + Math.min(mine, theirs) + "!");
            }
            {
                // The result as a banner: green for a win, red for a loss, plain when watching or tied. Under it
                // the rating change (when the server has sent it) and what was played.
                boolean mePlaying = battle.request != null;
                String won = battle.isBestOf() ? (battle.bestOfRoom != null && boEnded.containsKey(battle.bestOfRoom) ? boEnded.get(battle.bestOfRoom) : battle.winner) : battle.winner;
                int res = won == null || won.isEmpty() || !mePlaying ? 0 : Login.toId(won).equals(Login.toId(username)) ? 1 : -1;
                if (!battle.isBestOf() && res != 0) w = res > 0 ? "You won" : "You lost";
                LinearLayout bn = new LinearLayout(this);
                bn.setOrientation(LinearLayout.VERTICAL);
                bn.setGravity(Gravity.CENTER_HORIZONTAL);
                bn.setPadding(dp(10), dp(9), dp(10), dp(9));
                bn.setBackground(Views.round(res > 0 ? 0xFF16301E : res < 0 ? 0xFF3A1A18 : C_PANEL, 10));
                TextView bt = Views.text(this, w, 19, res > 0 ? 0xFF3FCF7A : res < 0 ? 0xFFF0655C : C_TEXT, true);
                bt.setGravity(Gravity.CENTER);
                bn.addView(bt);
                int[] rc = mePlaying ? battle.ratingChange.get(Login.toId(username)) : null;
                if (rc != null) {
                    int dlt = rc[1] - rc[0];
                    // Old rating, a drawn arrow, new rating, the change. The arrow is an icon centred on the
                    // digits: the "→" character sits below the middle of the line.
                    LinearLayout rr = new LinearLayout(this);
                    rr.setGravity(Gravity.CENTER);
                    rr.setContentDescription("Rating " + rc[0] + " to " + rc[1]);
                    TextView from = Views.text(this, String.valueOf(rc[0]), 15, C_TEXT, false);
                    from.setIncludeFontPadding(false);
                    rr.addView(from);
                    ImageView ar = new ImageView(this);
                    ar.setImageResource(R.drawable.ic_arrow_right);
                    ar.setColorFilter(C_DIM);
                    LinearLayout.LayoutParams arp = new LinearLayout.LayoutParams(dp(15), dp(15));
                    arp.leftMargin = dp(6); arp.rightMargin = dp(6);
                    rr.addView(ar, arp);
                    TextView to = Views.text(this, String.valueOf(rc[1]), 15, C_TEXT, false);
                    to.setIncludeFontPadding(false);
                    rr.addView(to);
                    TextView dt = Views.text(this, dlt > 0 ? "+" + dlt : dlt < 0 ? "−" + (-dlt) : "±0", 15,
                            dlt > 0 ? 0xFF3FCF7A : dlt < 0 ? 0xFFF0655C : C_DIM, true);
                    dt.setIncludeFontPadding(false);
                    LinearLayout.LayoutParams dtp = new LinearLayout.LayoutParams(-2, -2);
                    dtp.leftMargin = dp(10);
                    rr.addView(dt, dtp);
                    bn.addView(rr, Views.full(-1, 3));
                }
                String what = Formats.name(battle.formatId().isEmpty() ? lastFormat : battle.formatId());
                if (mePlaying && !battle.foe().name.isEmpty()) what += " · vs " + battle.foe().name;
                TextView sub = Views.text(this, what, 12, C_DIM, false);
                sub.setGravity(Gravity.CENTER);
                sub.setSingleLine();
                sub.setEllipsize(TextUtils.TruncateAt.END);
                bn.addView(sub, Views.full(-1, 1));
                controls.addView(bn, Views.full(-1, 6));
            }
            String f = battle.formatId().isEmpty() ? lastFormat : battle.formatId();
            Formats.F ff = Formats.get(f);
            String opp = battle.foe().name;
            boolean player = battle.request != null;
            boolean rematch = player && opt("rematch", true); // Options → Rematch
            String theirFmt = rematch ? challengeFrom(opp) : null;
            // Rematch and Add friend share one row, so both stay on screen.
            boolean canFriend = player && opt("addFriend", true) && !opp.isEmpty() && !Friends.has(prefs, opp); // Options → Add friend
            View friendBtn = !canFriend ? null : Views.button(this, "Add friend", C_BTN, v -> {
                Friends.add(prefs, opp);
                notice(opp + " added to your friends (Home → Challenge and friends).");
                refresh();
            });
            View rematchBtn = null;
            if (theirFmt != null) {
                // They asked for a rematch: answer it right here.
                prompt(opp + " wants a rematch · " + Formats.name(theirFmt));
                LinearLayout row = new LinearLayout(this);
                row.addView(Views.button(this, "Accept", C_ACCENT, v -> { if (useTeamFor(theirFmt)) send("|/accept " + opp); }), Views.weight(1));
                LinearLayout.LayoutParams rp = Views.weight(1);
                rp.leftMargin = dp(8);
                row.addView(Views.button(this, "Decline", C_BTN, v -> send("|/reject " + opp)), rp);
                controls.addView(row, Views.full(60, 6));
            } else if (rematch && challengeTo != null && Login.toId(challengeTo).equals(Login.toId(opp))) {
                prompt("Rematch sent. Waiting for " + opp + "…");
                rematchBtn = Views.button(this, "Cancel rematch", C_BTN, v -> send("|/cancelchallenge " + opp));
            } else if (rematch && !f.isEmpty() && !opp.isEmpty()) {
                rematchBtn = Views.button(this, "Rematch", ff == null || ff.searchable() ? C_BTN : C_ACCENT, v -> {
                    if (!useTeamFor(f)) return;
                    lastFormat = f;
                    send("|/challenge " + opp + ", " + f);
                });
            }
            // A loss can be put down to something while it is fresh: one tap, kept with the battle in History.
            History.E lost = player ? History.find(prefs, battle.room) : null;
            if (lost != null && lost.result == 'L') {
                TextView q = Views.text(this, "Why did you lose?", 13, C_DIM, false);
                controls.addView(q, Views.full(-1, 8));
                List<String> names = new ArrayList<>();
                int sel = -1;
                for (int i = 0; i < Ledger.WHY.length; i++) { names.add(Ledger.WHY[i][1]); if (Ledger.WHY[i][0].equals(lost.why)) sel = i; }
                int was = sel;
                controls.addView(chipRow(names, sel, ix -> {
                    lost.why = ix == was ? "" : Ledger.WHY[ix][0];
                    History.save(prefs, History.all(prefs));
                    refresh();
                }, 9, 6), Views.full(-2, 4));
                // …and explained in your own words. The box opens the review sheet, so nothing typed is lost
                // when this screen redraws (a chat line, the opponent leaving).
                TextView nb = Views.text(this, lost.note.isEmpty() ? "What happened, what to change" : lost.note, 15, lost.note.isEmpty() ? Emerald.HINT : Emerald.TTL, false);
                nb.setBackground(Emerald.field());
                nb.setPadding(dp(12), dp(10), dp(12), dp(10));
                nb.setMinHeight(dp(44));
                nb.setGravity(Gravity.CENTER_VERTICAL);
                nb.setContentDescription(lost.note.isEmpty() ? "Write why you lost" : "Your note: " + lost.note + ". Tap to change it.");
                nb.setOnClickListener(v -> reviewBattle(lost));
                controls.addView(nb, Views.full(-2, 8));
            }
            // Two rows of two: Play again and Rematch, then Back to menu and Add friend.
            View again = !f.isEmpty() && (ff == null || ff.searchable())
                    ? Views.button(this, "Play again", C_ACCENT, v -> { leaveBattle(); search(f); }) : null;
            if (again != null) again.setContentDescription("Play again, " + Formats.name(f));
            View back = Views.button(this, "Back to menu", C_BTN, v -> leaveBattle());
            endRow(again, rematchBtn, 48);
            endRow(back, friendBtn, 44);
            return;
        }
        if (req == null) { prompt("Waiting for the battle to start…"); return; }
        if (req.optBoolean("wait")) { prompt("Waiting for opponent…"); return; }
        if (battle.waiting) {
            waitingSummary(req);
            controls.addView(Views.button(this, "Change my choice", C_BTN, v -> {
                send(battle.room + "|/undo");
                battle.waiting = false;
                pickRqid = Integer.MIN_VALUE; // start this request's picks over
                callsSent = Integer.MIN_VALUE;
                callsKey = "";
                if (train != null) train.pending.clear();
                refresh();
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
        while (picks.size() < n) {
            int i = picks.size();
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
            picks.add("pass");
        }
        if (picks.size() >= n) {
            boolean allPass = true;
            for (String p : picks) if (!p.equals("pass")) { allPass = false; break; }
            if (allPass && fs == null) { prompt("Waiting…"); return; }
            if (fs == null && callStep(mons, act)) return;
            sendChoice(TextUtils.join(", ", picks));
            return;
        }

        int slot = picks.size();
        JSONObject self = mons == null ? null : mons.optJSONObject(slot);
        String selfName = self == null ? "?" : Battle.shown(Battle.identName(self.optString("ident")),
                self.optString("details").split(",")[0], true);
        boolean hasPrev = false;
        for (String p : picks) if (!p.equals("pass")) { hasPrev = true; break; }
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
            boolean usable = gimmickCmd != null && !taken && !showSwitch && targetMove < 0;
            boolean lit = taken || (gimmick && gimmickCmd != null && !showSwitch);
            int col = slotLabel.startsWith("Tera") ? (gimmickCmd != null && gimmickCmd.equals("terastallize") ? Dex.typeColor(tera) : 0xFF6C7A92) : 0xFF9B59D0;
            gchip = Views.text(this, slotLabel, 12.5f, lit ? Color.WHITE : lighten(col), true); // no tick when on: the colour shows it
            gchip.setGravity(Gravity.CENTER);
            gchip.setSingleLine();
            gchip.setPadding(dp(9), 0, dp(9), 0);
            gchip.setMinWidth(dp(64));
            gchip.setBackground(Views.ripple(lit ? Views.darken(col, 0.8f) : Views.darken(col, 0.28f), 15));
            gchip.setContentDescription(slotLabel + (lit ? ", on" : ", off"));
            if (usable) gchip.setOnClickListener(v -> { gimmick = !gimmick; refresh(); });
            else if (!lit) gchip.setAlpha(0.4f);
        }
        if (targetMove >= 0) {
            if (n > 1 || gchip != null) stepRow(n, slot, mons, selfName, gchip);
            renderTargets(a0, slot, mons);
            return;
        }
        if (n > 1 || gchip != null) stepRow(n, slot, mons, selfName, gchip);

        boolean trapped = a0.optBoolean("trapped");
        int avail = benchAvailable(mons);
        LinearLayout tabs = new LinearLayout(this);
        TextView fight = Views.button(this, "Fight", showSwitch ? C_BTN : C_ACCENT, v -> { showSwitch = false; refresh(); });
        TextView sw = Views.button(this, "Switch · " + avail, showSwitch ? C_ACCENT : C_BTN, v -> { showSwitch = true; refresh(); });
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
        controls.addView(tabs, Views.full(36, 6));

        if (showSwitch) { addSwitches(mons); return; }

        final String gSuffix = gimmick && gimmickCmd != null && !anyGimmickPicked() ? " " + gimmickCmd : "";
        prepareCalc(slot, self, gSuffix.isEmpty() ? null : gimmickCmd, tera);
        calcAlly = null;
        for (int k = 0; calcAtk != null && mons != null && k < battle.activeCount; k++) { // your other Pokémon on the field, for the speed order
            JSONObject o = k == slot ? null : mons.optJSONObject(k);
            if (o == null || fainted(o) || !o.optBoolean("active")) continue;
            try {
                Battle.Mon am = battle.mine().mon(Battle.identName(o.optString("ident")));
                calcAlly = Calc.mine(am, o);
                calcAllyName = Battle.shown(am, false);
            } catch (RuntimeException e) { calcAlly = null; }
        }
        if (opt("speedCheck", true) && study()) speedCheck();

        // Moves in two columns, so the battle log below keeps most of the screen's lower half.
        JSONArray moves = a0.optJSONArray("moves");
        List<View> tiles = new ArrayList<>();
        if (moves != null) for (int i = 0; i < moves.length(); i++) {
            JSONObject mv = moves.optJSONObject(i);
            int idx = i;
            View b = moveButton(mv, v -> onMove(slot, idx, mv, gSuffix));
            if (calcAtk != null && calcOn()) b.setOnLongClickListener(v -> { showCalc(mv); return true; });
            tiles.add(b);
        }
        addGrid(tiles, battle.activeCount > 1 ? 80 : 62);
    }

    /** A colour moved 45% of the way to white, so it reads as text on its own dark tint. */
    private static int lighten(int c) {
        return Color.rgb(Color.red(c) + (255 - Color.red(c)) * 45 / 100, Color.green(c) + (255 - Color.green(c)) * 45 / 100, Color.blue(c) + (255 - Color.blue(c)) * 45 / 100);
    }

    /** Tiles two to a row. */
    private void addGrid(List<View> tiles, int heightDp) {
        for (int i = 0; i < tiles.size(); i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.addView(tiles.get(i), Views.weight(1));
            LinearLayout.LayoutParams rp = Views.weight(1);
            rp.leftMargin = dp(6);
            row.addView(i + 1 < tiles.size() ? tiles.get(i + 1) : new View(this), rp);
            controls.addView(row, Views.full(heightDp, 6));
        }
    }

    /** A small left-aligned line above a set of choices. */
    private void hint(CharSequence s) {
        TextView t = Views.text(this, s, 12.5f, C_DIM, false);
        t.setPadding(dp(4), 0, dp(4), 0);
        controls.addView(t, Views.full(-1, 6));
    }

    private static String monName(JSONObject p) {
        return p == null ? "?" : Battle.shown(Battle.identName(p.optString("ident")), p.optString("details").split(",")[0], true);
    }

    /**
     * Doubles: a chip for each of your active Pokémon ("Left · Delphox", "Right · Vaporeon"). The one you
     * are choosing for is outlined; one already chosen has a tick and takes you back to it. A Mega / Tera
     * chip, if any, sits at the right. Singles: the Pokémon's name and that chip.
     */
    private void stepRow(int n, int slot, JSONArray mons, String selfName, View chip) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        if (n > 1) {
            String[] pos = n == 2 ? new String[]{"Left", "Right"} : new String[]{"Left", "Middle", "Right"};
            for (int k = 0; k < n && k < pos.length; k++) {
                boolean cur = k == slot, done = k < slot && k < picks.size() && !picks.get(k).equals("pass");
                String nm = cur ? selfName : monName(mons == null ? null : mons.optJSONObject(k));
                // Every tab is the same pill at the same size. A picked Pokémon turns green with a dot (no added
                // text); a name too long for the tab scrolls through it instead of being cut off.
                SpannableStringBuilder lbl = new SpannableStringBuilder(done ? "●  " : "");
                if (done) lbl.setSpan(new RelativeSizeSpan(0.6f), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                lbl.append(pos[k]).append(" · ").append(nm);
                TextView c = Views.text(this, "", 13, cur ? C_TEXT : done ? 0xFF3FCF7A : C_DIM, true);
                c.setText(lbl);
                c.setSingleLine();
                c.setEllipsize(TextUtils.TruncateAt.MARQUEE);
                c.setMarqueeRepeatLimit(-1);
                c.setHorizontalFadingEdgeEnabled(true);
                c.setSelected(true); // a marquee only runs on a selected view
                c.setGravity(Gravity.CENTER);
                c.setPadding(dp(9), 0, dp(9), 0);
                GradientDrawable g = Views.round(C_BTN, 15);
                g.setStroke(dp(1.5f), cur ? C_ACCENT : C_BTN);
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
            TextView t = Views.text(this, selfName, 14, C_TEXT, true);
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
        controls.addView(row, Views.full(30, 6));
    }

    /** After choosing: what was sent for each Pokémon, while waiting for the opponent. */
    // ================= Study / Train / Event =================

    /** Options → Mode: the mode, Train's own switches, and the scorecard. */
    private void renderModeOptions() {
        sectionHeader("Mode");
        int m = mode();
        addOpt(optionRow("Mode (" + Train.WHAT[m] + ")", Train.NAMES[m] + " ›", null, v -> pickMode()));
        if (m == Train.TRAIN) {
            switchRow("Call the damage you deal (knockout, half or more, or less)", "trDmg", true, false, null);
            switchRow("Call their play (a move, Protect or a switch)", "trPlay", true, false, null);
            switchRow("Call who moves first (among moves of the same priority)", "trOrder", false, false, null);
            switchRow("Call the damage you take (whether each of yours lasts the turn)", "trLive", false, false, null);
            switchRow("Call their lead (at team preview)", "trLead", true, false, null);
        } else if (m == Train.STUDY) {
            switchRow("Call their play (a move, Protect or a switch; graded like Train's)", "stPlay", false, false, null);
            switchRow("Call their lead (at team preview)", "stLead", false, false, null);
        }
        addOpt(optionRow("Training scorecard (how your calls have gone)", "›", null, v -> showScorecard()));
    }

    private void pickMode() {
        if (modeLocked()) {
            new Sheet(this).setTitle("Event mode").setMessage("Event mode stays on until this battle is over.").setNegativeButton("OK", null).show();
            return;
        }
        int cur = mode();
        String[] items = new String[3];
        for (int i = 0; i < 3; i++) items[i] = Train.NAMES[i] + (i == cur ? "  ✓" : "") + " · " + Train.WHAT[i].toLowerCase(java.util.Locale.ROOT);
        new Sheet(this).setTitle("Mode").setItems(items, (d, i) -> {
            prefs.edit().putInt("mode", i).apply();
            applyMode();
            movesKey = "";
            if (overlay != OV_NONE) renderFormatList();
            refresh();
        }).show();
    }

    /** Train: the calls for this turn, asked once every Pokémon has its choice. True while they are on screen. */
    private boolean callStep(JSONArray mons, JSONArray act) {
        int cm = mode();
        if (!(cm == Train.TRAIN || (cm == Train.STUDY && opt("stPlay", false))) || train == null || battle.rqid == callsSent || mons == null || act == null) return false;
        String key = battle.rqid + "|" + TextUtils.join(",", picks);
        if (!key.equals(callsKey)) { callsKey = key; calls = buildCalls(mons, act); }
        int left = battle.timeLeft();
        if (left >= 0 && left < 20) calls = new ArrayList<>(); // never at the cost of the turn
        train.pending.clear();
        if (calls.isEmpty()) return false;
        for (Train.Call c : calls) if (c.call.isEmpty()) { renderCalls(); return true; }
        lockCalls();
        return false;
    }

    private List<Train.Call> buildCalls(JSONArray mons, JSONArray act) {
        List<Train.Call> out = new ArrayList<>();
        Battle b = battle;
        String me = b.me == null ? "p1" : b.me, them = me.equals("p1") ? "p2" : "p1";
        boolean champ = b.formatId().contains("champions");
        int liveFoes = 0;
        for (int j = 0; j < b.activeCount; j++) { Battle.Mon fm = b.foe().active[j]; if (fm != null && !fm.fainted) liveFoes++; }
        boolean tr = mode() == Train.TRAIN; // Study shows the numbers, so only what they don't answer is asked there
        if (tr && opt("trDmg", true) && Dex.loaded()) for (int i = 0; i < picks.size(); i++) try {
            String[] t = picks.get(i).split(" ");
            if (!t[0].equals("move") || t.length < 2) continue;
            JSONObject a = act.optJSONObject(i), self = mons.optJSONObject(i);
            JSONArray mvs = a == null ? null : a.optJSONArray("moves");
            JSONObject mv = mvs == null ? null : mvs.optJSONObject(Integer.parseInt(t[1]) - 1);
            if (mv == null || self == null) continue;
            Dex.Move d = Dex.move(mv.optString("id"), champ);
            if (d == null || d.cat == '-') continue;
            int loc = 0;
            String gim = null;
            for (int j = 2; j < t.length; j++) if (t[j].matches("-?\\d+")) loc = Integer.parseInt(t[j]); else gim = t[j];
            if (loc < 0) continue;
            String target = mv.optString("target", d.target == null ? "normal" : d.target);
            boolean spread = isSpread(target);
            if (loc == 0 && !spread && b.activeCount > 1 && liveFoes != 1) continue;
            prepareCalc(i, self, gim, a.optString("canTerastallize", ""));
            String mySpecies = self.optString("details").split(",")[0];
            for (int j = 0; j < b.activeCount; j++) {
                Battle.Mon fm = b.foe().active[j];
                if (fm == null || fm.fainted || (loc > 0 && loc != j + 1)) continue;
                Train.Call c = new Train.Call();
                c.kind = Train.K_DMG;
                c.atk = me + (char) ('a' + i);
                c.tgt = them + (char) ('a' + j);
                c.move = mv.optString("move");
                c.label = c.move + " → " + Battle.shown(fm, false);
                c.subject = mySpecies + "|" + c.move + "|" + fm.species;
                c.before = fm.frac() * 100;
                Calc.Result r = estimate(mv, j);
                if (r != null) {
                    c.lo = r.immune ? 0 : r.minPct();
                    c.hi = r.immune ? 0 : r.maxPct();
                    String ko = calcFoes[j] == null ? "" : r.ko(calcFoes[j].hpFrac);
                    c.shown = r.pct() + (ko.isEmpty() ? "" : " " + ko);
                }
                out.add(c);
            }
        } catch (RuntimeException ignored) { } // a move or Pokémon the data doesn't know: no call for it
        if (tr ? opt("trPlay", true) : opt("stPlay", false)) for (int j = 0; j < b.activeCount; j++) {
            Battle.Mon fm = b.foe().active[j];
            if (fm == null || fm.fainted) continue;
            Train.Call c = new Train.Call();
            c.kind = Train.K_PLAY;
            c.slot = them + (char) ('a' + j);
            c.label = Battle.shown(fm, false);
            c.subject = fm.species;
            out.add(c);
        }
        if (tr && opt("trLive", false)) for (int i = 0; i < b.activeCount && i < mons.length(); i++) {
            JSONObject o = mons.optJSONObject(i);
            if (o == null || fainted(o) || !o.optBoolean("active")) continue;
            Train.Call c = new Train.Call();
            c.kind = Train.K_LIVE;
            c.slot = me + (char) ('a' + i);
            c.label = monName(o);
            StringBuilder vs = new StringBuilder(o.optString("details").split(",")[0]).append(" vs");
            for (int j = 0; j < b.activeCount; j++) { Battle.Mon fm = b.foe().active[j]; if (fm != null && !fm.fainted) vs.append(' ').append(fm.species); }
            c.subject = vs.toString();
            out.add(c);
        }
        if (tr && opt("trOrder", false) && Dex.loaded()) {
            try { orderField = speedField(mons); } catch (RuntimeException e) { orderField = new ArrayList<>(); }
            if (orderField.size() > 2) {
                Train.Call c = new Train.Call();
                c.kind = Train.K_ORDER;
                c.label = Calc.field(b, b.foe()).trickRoom ? "First to move (Trick Room)" : "First to move";
                StringBuilder sb = new StringBuilder();
                for (Object[] f : orderField) sb.append(sb.length() > 0 ? ", " : "").append(f[0]);
                c.subject = sb.toString();
                out.add(c);
            }
        }
        return out;
    }

    /** Everyone on the field with the Speed they can have now: {name, side (0 yours, 1 theirs), slowest, fastest}. */
    private List<Object[]> speedField(JSONArray mons) {
        List<Object[]> out = new ArrayList<>();
        Battle b = battle;
        Calc.Field fl = Calc.field(b, b.foe());
        boolean myTw = b.mine().conditions.contains("Tailwind"), foeTw = b.foe().conditions.contains("Tailwind");
        String f = b.formatId();
        boolean champ = f.contains("champions"), random = f.contains("random");
        for (int k = 0; k < b.activeCount && k < mons.length(); k++) {
            JSONObject o = mons.optJSONObject(k);
            if (o == null || fainted(o) || !o.optBoolean("active")) continue;
            Battle.Mon am = b.mine().mon(Battle.identName(o.optString("ident")));
            Calc.Poke p = Calc.mine(am, o);
            int sp = Calc.speed(p, fl, myTw, p.stats[5]);
            out.add(new Object[]{Battle.shown(am, true), 0, sp, sp});
        }
        for (int j = 0; j < b.activeCount; j++) {
            Battle.Mon m = b.foe().active[j];
            if (m == null || m.fainted) continue;
            b.recallSpeed(m);
            Calc.Poke fp = Calc.foe(m, champ, random, b.foe().shownFor(m.species));
            boolean itemKnown = m.item != null || fp.itemKnown;
            Calc.Poke lo = Calc.copy(fp), hi = Calc.copy(fp);
            if (!itemKnown) { lo.item = ""; hi.item = fp.scarfLikely || fp.item.equals("choicescarf") ? "choicescarf" : ""; }
            int min = Calc.speed(lo, fl, foeTw, fp.speMin), max = Calc.speed(hi, fl, foeTw, fp.speMax);
            if (min > max) { int t = min; min = max; max = t; }
            out.add(new Object[]{Battle.shown(m, false), 1, min, max});
        }
        return out;
    }

    /** Every call is made: the order call is graded now (against the Speed the app knows), the rest when the turn plays out. */
    private void lockCalls() {
        boolean tr = Calc.field(battle, battle.foe()).trickRoom;
        for (Train.Call c : calls) {
            if (!c.kind.equals(Train.K_ORDER)) continue;
            List<String> could = new ArrayList<>();
            boolean mine = false;
            int picked;
            try { picked = Integer.parseInt(c.slot); } catch (NumberFormatException e) { picked = -1; }
            for (int x = 0; x < orderField.size(); x++) {
                Object[] X = orderField.get(x);
                boolean can = true;
                for (int y = 0; y < orderField.size() && can; y++) {
                    if (y == x) continue;
                    Object[] Y = orderField.get(y);
                    if (tr ? (Integer) X[2] > (Integer) Y[3] : (Integer) X[3] < (Integer) Y[2]) can = false;
                }
                if (can) { could.add((String) X[0]); if (x == picked) mine = true; }
            }
            c.actual = TextUtils.join(" or ", could);
            c.grade = !mine ? "wrong" : could.size() == 1 ? "right" : "open";
            StringBuilder sb = new StringBuilder();
            List<Object[]> sorted = new ArrayList<>(orderField);
            sorted.sort((x, y) -> tr ? (Integer) x[2] - (Integer) y[2] : (Integer) y[3] - (Integer) x[3]);
            for (Object[] f : sorted) sb.append(sb.length() > 0 ? " · " : "").append(f[0]).append(' ').append(f[2].equals(f[3]) ? String.valueOf(f[2]) : f[2] + "–" + f[3]);
            c.shown = sb.toString();
        }
        train.pending.clear();
        train.pending.addAll(calls);
        callsSent = battle.rqid;
    }

    private TextView callChip(String label, boolean on, int ink, View.OnClickListener l) {
        TextView t = Views.text(this, label, 13, on ? Color.WHITE : ink, true);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(dp(4), 0, dp(4), 0);
        t.setBackground(Views.ripple(on ? C_ACCENT : C_BTN, 9));
        t.setOnClickListener(l);
        return t;
    }

    /** The call panel: one row per call, three answers each; the last answer sends the turn. */
    private void renderCalls() {
        hint("Call the turn. The last answer locks it in.");
        for (Train.Call c : calls) {
            boolean order = c.kind.equals(Train.K_ORDER);
            String[] ans = c.kind.equals(Train.K_DMG) ? new String[]{"KO", "Half+", "Less"} : c.kind.equals(Train.K_PLAY) ? new String[]{"Move", "Protect", "Switch"}
                    : c.kind.equals(Train.K_LIVE) ? new String[]{"Lives", "Faints"} : null;
            String lab = c.kind.equals(Train.K_PLAY) ? c.label + " will" : c.kind.equals(Train.K_LIVE) ? c.label + " this turn" : c.label;
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView lt = Views.text(this, PsLog.drawn(lab), 13, c.kind.equals(Train.K_PLAY) ? PsLog.FOE : C_TEXT, false);
            lt.setMaxLines(2);
            lt.setEllipsize(TextUtils.TruncateAt.END);
            if (order) {
                controls.addView(lt, Views.full(-1, 8));
                for (int x = 0; x < orderField.size(); x++) {
                    Object[] f = orderField.get(x);
                    int idx = x;
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(34), 1);
                    if (x > 0) lp.leftMargin = dp(6);
                    row.addView(callChip((String) f[0], String.valueOf(x).equals(c.slot), (Integer) f[1] == 1 ? PsLog.FOE : PsLog.ME, v -> { c.slot = String.valueOf(idx); c.call = (String) f[0]; refresh(); }), lp);
                }
                controls.addView(row, Views.full(34, 4));
                continue;
            }
            row.addView(lt, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            for (String an : ans) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(66), dp(34));
                lp.leftMargin = dp(6);
                row.addView(callChip(an, an.equals(c.call), C_TEXT, v -> { c.call = an; refresh(); }), lp);
            }
            controls.addView(row, Views.full(34, 6));
        }
        LinearLayout foot = new LinearLayout(this);
        foot.addView(Views.button(this, "Back", C_BTN, v -> { callsKey = ""; undoPick(); }), Views.weight(1));
        LinearLayout.LayoutParams sp = Views.weight(1);
        sp.leftMargin = dp(8);
        foot.addView(Views.button(this, "Skip the calls", C_BTN, v -> { calls = new ArrayList<>(); refresh(); }), sp);
        controls.addView(foot, Views.full(40, 10));
    }

    /** A box of calls: while waiting, what you called and what the app estimated; after the turn, how each one went. */
    private void callBox(String title, List<Train.Call> list, boolean graded) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Views.round(C_PANEL, 10));
        box.setPadding(dp(12), dp(8), dp(12), dp(9));
        TextView h = Views.text(this, title, 10.5f, C_DIM, true);
        h.setLetterSpacing(0.09f);
        box.addView(h);
        final int E = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
        if (graded) {
            // Every call that was right is only counted; the others are spelled out. A tap shows them all.
            int right = 0, counted = 0;
            for (Train.Call c : list) if (c.counts()) { counted++; if (c.grade.equals("right")) right++; }
            if (counted > 0) h.setText(title + "  ·  " + right + " OF " + counted + " RIGHT");
            box.setOnClickListener(v -> { callsOpen = !callsOpen; refresh(); });
        }
        for (Train.Call c : list) {
            if (graded && c.grade.isEmpty()) continue;
            if (graded && !callsOpen && !c.grade.equals("wrong") && !c.grade.equals("luck")) continue;
            SpannableStringBuilder sb = new SpannableStringBuilder();
            boolean now = graded || c.done();
            if (now) {
                String mk = Train.mark(c.grade);
                int col = c.grade.equals("right") ? 0xFF3FCF7A : c.grade.equals("wrong") ? 0xFFF0655C : c.grade.equals("luck") || c.grade.equals("open") ? 0xFFFFD34D : C_DIM;
                sb.append(mk).append("  ");
                sb.setSpan(new ForegroundColorSpan(col), 0, mk.length(), E);
                sb.setSpan(new StyleSpan(Typeface.BOLD), 0, mk.length(), E);
            }
            int st = sb.length();
            sb.append(c.label);
            sb.setSpan(new ForegroundColorSpan(C_TEXT), st, sb.length(), E);
            sb.append(" · ").append(c.call);
            if (now && !c.actual.isEmpty() && !c.actual.equals(c.call)) sb.append(" · was ").append(c.actual);
            if (now && c.grade.equals("void")) sb.append(" · not put to the test");
            if (!c.shown.isEmpty() && c.kind.equals(Train.K_DMG)) sb.append(" · estimate ").append(c.shown);
            if (!c.shown.isEmpty() && c.kind.equals(Train.K_ORDER)) sb.append("\n").append(c.shown);
            PsLog.arrows(sb, 0);
            TextView t = Views.text(this, "", 12.5f, C_DIM, false);
            t.setText(sb);
            box.addView(t, Views.full(-1, 4));
        }
        if (box.getChildCount() > 1 || graded) controls.addView(box, Views.full(-1, 6));
    }

    /** Train: how last turn's calls went, above the controls. */
    private void callResults() {
        if (mode() == Train.EVENT || train == null || train.last.isEmpty() || battle == null) return;
        if (battle.request != null && battle.request.optBoolean("teamPreview")) return;
        callBox(train.lastTurn > 0 ? "TURN " + train.lastTurn + " CALLS" : "YOUR CALL", train.last, true);
    }

    private static String baseId(String species) { String id = Login.toId(species.replaceAll("-.*$", "")); return id.isEmpty() ? Login.toId(species) : id; }

    /** Train: the lead called at team preview, graded once their lead is on the field. */
    private String gradeLead() {
        Battle b = battle;
        if (b == null || leadGraded || leadCall.isEmpty() || !leadRoom.equals(b.room) || b.turn < 1 || b.foe().leads.isEmpty()) return null;
        leadGraded = true;
        if (leadCall.size() != Math.min(b.activeCount, b.foe().leads.size())) return null;
        Train.Call c = new Train.Call();
        c.kind = Train.K_LEAD;
        c.label = "Their lead";
        c.call = TextUtils.join(" + ", leadCall);
        c.actual = TextUtils.join(" + ", b.foe().leads);
        int hit = 0;
        for (String s : leadCall) for (String l : b.foe().leads) if (baseId(s).equals(baseId(l))) { hit++; break; }
        c.grade = hit == leadCall.size() ? "right" : "wrong";
        if (hit > 0 && hit < leadCall.size()) c.actual += " (" + hit + " of " + leadCall.size() + ")";
        List<String> six = new ArrayList<>(b.foe().preview);
        java.util.Collections.sort(six);
        c.subject = TextUtils.join(", ", six);
        if (mode() != Train.EVENT) Train.save(this, b.formatId(), java.util.Collections.singletonList(c), b.room, 1, mode());
        if (train != null) { train.last.clear(); train.last.add(c); train.lastTurn = 0; }
        return Train.text(c);
    }

    /** Lines the training tools add to the log: a call's tick or cross and "Learned" stand out, the rest is quiet. */
    private CharSequence noteText(List<String> lines) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        final int E = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
        for (String l : lines) {
            int st = sb.length();
            sb.append("  ").append(l).append('\n');
            sb.setSpan(new ForegroundColorSpan(C_DIM), st, sb.length(), E);
            int sp = l.indexOf(' ');
            if (sp > 0) {
                String head = l.substring(0, sp);
                int col = head.equals("✓") ? 0xFF3FCF7A : head.equals("✗") ? 0xFFF0655C : head.startsWith("★") || head.equals("Learned:") || head.equals("roll") || head.equals("open") ? 0xFFFFD34D : C_DIM;
                sb.setSpan(new ForegroundColorSpan(col), st + 2, st + 2 + sp, E);
                sb.setSpan(new StyleSpan(Typeface.BOLD), st + 2, st + 2 + sp, E);
            }
        }
        PsLog.arrows(sb, 0); // "Iron Head → Oranguru": drawn, like the log's own arrows
        return sb;
    }

    /** A line of yours in both logs. */
    private void logNote(String line) {
        CharSequence t = noteText(java.util.Collections.singletonList(line));
        appendLog(t);
        appendTo(logViewB, t);
    }

    private static final String[] STAT_WORDS = {"HP", "Attack", "Defense", "Sp. Atk", "Sp. Def", "Speed"};

    /** The stats an opposing Pokémon can still have: per stat {fewest points, most points, lowest value, highest value}; null when the app has no way to say. */
    private int[][] knownRanges(Battle.Mon m) {
        Battle b = battle;
        String f = b.formatId();
        boolean champ = f.contains("champions");
        if (f.contains("random") || !Dex.loaded()) return null;
        Dex.Mon dm = Dex.mon(m.species);
        if (dm == null) return null;
        Battle.Shown sh = b.foe().shownFor(m.species);
        b.recallSpeed(m);
        int steps = Calc.speSteps(champ);
        int[][] out = new int[6][];
        for (int st = 0; st < 6; st++) {
            boolean[] gone = st == 5 ? m.speOut : m.statOut == null ? null : m.statOut[st];
            int lo = Integer.MAX_VALUE, hi = -1, pLo = Integer.MAX_VALUE, pHi = -1;
            for (int lean = 0; lean < 3; lean++) {
                if (st == 5 ? !Calc.leanOk(sh, lean) : !Calc.leanOk(sh, st, lean)) continue;
                for (int step = 0; step < steps; step++) {
                    if (gone != null && gone[Calc.speIdx(lean, step)]) continue;
                    int v = st == 5 ? Calc.speAt(dm, m.level, champ, lean, step) : Calc.statAt(dm, m.level, champ, st, lean, step);
                    lo = Math.min(lo, v); hi = Math.max(hi, v);
                    pLo = Math.min(pLo, step); pHi = Math.max(pHi, step);
                }
            }
            out[st] = hi < 0 ? null : new int[]{pLo, pHi, lo, hi};
        }
        return out;
    }

    private java.util.Map<Battle.Mon, int[][]> knownAll() {
        java.util.Map<Battle.Mon, int[][]> out = new java.util.HashMap<>();
        if (battle == null || battle.me == null) return out;
        for (Battle.Mon m : battle.foe().team.values()) if (m.seen) { int[][] r = knownRanges(m); if (r != null) out.put(m, r); }
        return out;
    }

    /** What narrowed since the snapshot: "Latios's Sp. Atk is 165–195 (0–28 points)". */
    private List<String> learnedSince(java.util.Map<Battle.Mon, int[][]> before) {
        List<String> out = new ArrayList<>();
        if (before == null || battle == null) return out;
        boolean champ = battle.formatId().contains("champions");
        int mul = champ ? 1 : 4;
        java.util.Map<Battle.Mon, int[][]> now = knownAll();
        for (java.util.Map.Entry<Battle.Mon, int[][]> en : now.entrySet()) {
            int[][] was = before.get(en.getKey()), is = en.getValue();
            if (was == null) continue;
            for (int st = 0; st < 6; st++) {
                if (was[st] == null || is[st] == null) continue;
                if (is[st][1] - is[st][0] >= was[st][1] - was[st][0]) continue; // fewer investments left: a Mega's new base stats alone are not news
                out.add(en.getKey().species + "'s " + STAT_WORDS[st] + " is " + (is[st][2] == is[st][3] ? String.valueOf(is[st][2]) : is[st][2] + "–" + is[st][3])
                        + " (" + (is[st][0] == is[st][1] ? String.valueOf(is[st][0] * mul) : is[st][0] * mul + "–" + is[st][1] * mul) + (champ ? " points)" : " EVs)"));
            }
        }
        return out;
    }

    /** Stars and notes are counted on the battle's History entry (once it has one), for its card and the To review list. */
    private void syncStars(String room) {
        History.E e = History.lookup(prefs, room, null);
        if (e == null) return;
        e.stars = Marks.starTurns(Marks.load(this, room)).size();
        e.starSeen = false;
        History.save(prefs, History.all(prefs));
        builtMode = -1;
    }

    /** ⋮ → Star this turn: one tap marks the turn to come back to; again takes the star off. */
    private void starTurn() {
        Battle b = battle;
        if (b == null) return;
        int t = Math.max(1, b.turn);
        boolean on = Marks.toggleStar(this, b.room, t);
        logNote(on ? "★ Turn " + t + " starred" : "☆ Star taken off turn " + t);
        syncStars(b.room);
    }

    /** ⋮ → Add a note: a line of your own on this turn, kept with the battle. The turn is starred with it. */
    private void noteTurn() {
        Battle b = battle;
        if (b == null) return;
        int t = Math.max(1, b.turn);
        EditText f = field("A note on turn " + t, false);
        f.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        f.setPadding(dp(12), dp(10), dp(12), dp(10));
        f.requestFocus();
        f.postDelayed(() -> { android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE); if (im != null) im.showSoftInput(f, 0); }, 250);
        new Sheet(this).setTitle("Note on turn " + t).setView(f).setPositiveButton("Save", (d, x) -> {
            String text = f.getText().toString().trim();
            if (text.isEmpty()) return;
            Marks.add(this, b.room, t, Marks.NOTE, text);
            logNote("★ Turn " + t + " note: " + text);
            syncStars(b.room);
        }).setNegativeButton("Cancel", null).show();
    }

    /** Train, at team preview: tap the Pokémon you expect them to lead. */
    private void renderLeadCall() {
        Battle b = battle;
        List<String> six = b.foe().preview;
        if (six.size() < 2 || !leadRoom.equals(b.room)) return;
        int want = Math.max(1, b.activeCount);
        hint("Call their lead: tap " + (want == 1 ? "one" : "two") + "  (" + leadCall.size() + "/" + want + ")");
        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < six.size(); i++) {
            String sp = six.get(i);
            boolean on = leadCall.contains(sp);
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setPadding(dp(2), dp(3), dp(2), dp(3));
            Icons.load(iv, sp.replace("-*", ""));
            iv.setBackground(Views.ripple(on ? C_ACCENT : C_BTN, 9));
            iv.setContentDescription(sp);
            iv.setOnClickListener(v -> {
                if (!leadCall.remove(sp) && leadCall.size() < want) leadCall.add(sp);
                refresh();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(38), 1);
            if (i > 0) lp.leftMargin = dp(5);
            row.addView(iv, lp);
        }
        controls.addView(row, Views.full(38, 4));
    }

    /** Study: what the app knows about each opposing Pokémon seen so far: the stats still possible, and what it can't do this turn. */
    private void showKnown() {
        Battle b = battle;
        if (b == null) return;
        String f = b.formatId();
        boolean champ = f.contains("champions"), random = f.contains("random");
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(4), dp(18), dp(8));
        final String[] SN = {"HP", "Atk", "Def", "SpA", "SpD", "Spe"};
        int shown = 0;
        for (Battle.Mon m : b.foe().team.values()) {
            if (!m.seen) continue;
            shown++;
            Battle.Shown sh = b.foe().shownFor(m.species);
            Dex.Mon dm = Dex.mon(m.species);
            b.recallSpeed(m);
            box.addView(Views.text(this, m.species + (m.fainted ? "  (fainted)" : ""), 15, C_TEXT, true), Views.full(-1, shown == 1 ? 4 : 14));
            List<String> facts = new ArrayList<>();
            String item = b.itemId(m);
            if (m.item != null && m.item.isEmpty()) facts.add("no item left");
            else if (!item.isEmpty()) facts.add(Dex.itemName(item));
            if (sh != null && !sh.nature.isEmpty()) facts.add(sh.nature);
            boolean active = false;
            for (Battle.Mon am : b.foe().active) if (am == m) active = true;
            if (active && !m.fainted) {
                String lk = b.lockedInto(m);
                if (lk != null) facts.add("locked into " + lk);
                if (m.acted) for (String mv : sh != null ? sh.moves : new ArrayList<>(m.used)) if (Battle.firstTurnOnly(Login.toId(mv))) facts.add(sheetName(mv, 2) + " is spent");
                String po = b.protectOdds(m);
                if (po != null) facts.add("Protect works " + po);
            }
            if (!facts.isEmpty()) box.addView(Views.text(this, TextUtils.join(" · ", facts), 12.5f, C_DIM, false), Views.full(-1, 2));
            if (dm == null || random) { box.addView(Views.text(this, random ? "Random battle: its stats are the usual ones." : "No data for its stats.", 12.5f, C_DIM, false), Views.full(-1, 2)); continue; }
            int steps = Calc.speSteps(champ);
            SpannableStringBuilder sb = new SpannableStringBuilder();
            for (int st = 0; st < 6; st++) {
                boolean[] out = st == 5 ? m.speOut : m.statOut == null ? null : m.statOut[st];
                int lo = Integer.MAX_VALUE, hi = -1, pLo = Integer.MAX_VALUE, pHi = -1, total = 0, left = 0;
                for (int lean = 0; lean < 3; lean++) {
                    if (st == 5 ? !Calc.leanOk(sh, lean) : !Calc.leanOk(sh, st, lean)) continue;
                    for (int step = 0; step < steps; step++) {
                        total++;
                        if (out != null && out[Calc.speIdx(lean, step)]) continue;
                        left++;
                        int v = st == 5 ? Calc.speAt(dm, m.level, champ, lean, step) : Calc.statAt(dm, m.level, champ, st, lean, step);
                        lo = Math.min(lo, v); hi = Math.max(hi, v);
                        pLo = Math.min(pLo, step); pHi = Math.max(pHi, step);
                    }
                }
                if (hi < 0) continue;
                if (sb.length() > 0) sb.append("\n");
                int s0 = sb.length();
                sb.append(SN[st]).append("  ").append(lo == hi ? String.valueOf(lo) : lo + "–" + hi);
                sb.setSpan(new ForegroundColorSpan(C_TEXT), s0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                int mul = champ ? 1 : 4;
                sb.append("   ").append(pLo == pHi ? String.valueOf(pLo * mul) : pLo * mul + "–" + pHi * mul).append(champ ? " points" : " EVs");
                if (left < total) {
                    int s1 = sb.length();
                    sb.append("   narrowed");
                    sb.setSpan(new ForegroundColorSpan(0xFFFFD34D), s1, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            TextView t = Views.text(this, "", 13, C_DIM, false);
            t.setText(sb);
            t.setLineSpacing(dp(2), 1f);
            box.addView(t, Views.full(-1, 4));
        }
        if (shown == 0) box.addView(Views.text(this, "None of their Pokémon has been on the field yet.", 13, C_DIM, false));
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        sv.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.min(dp(520), (int) (getResources().getDisplayMetrics().heightPixels * 0.66f))));
        new Sheet(this).setTitle("What is known").setView(sv).setNegativeButton("Close", null).show();
    }

    /** "takes ≤62%": the hardest hit the opposing Pokémon on the field could land on one of your bench, from the moves known. Null when there's no estimate. */
    private String incoming(JSONObject p) {
        Battle b = battle;
        if (b == null || !Dex.loaded() || p == null || fainted(p)) return null;
        try {
            String f = b.formatId();
            boolean champ = f.contains("champions"), random = f.contains("random");
            Battle.Mon me = b.mine().mon(Battle.identName(p.optString("ident")));
            Calc.Poke mine = Calc.mine(me, p);
            Calc.Field fl = Calc.field(b, b.mine());
            float worst = -1;
            for (int j = 0; j < b.activeCount; j++) {
                Battle.Mon m = b.foe().active[j];
                if (m == null || m.fainted) continue;
                Battle.Shown sh = b.foe().shownFor(m.species);
                b.recallSpeed(m);
                Calc.Poke fp = Calc.foe(m, champ, random, sh);
                String lk = b.lockedInto(m);
                for (String raw : sh != null ? sh.moves : new ArrayList<>(m.used)) {
                    String id = Login.toId(raw);
                    if (lk != null && !Login.toId(lk).equals(id)) continue;
                    if (Battle.firstTurnOnly(id) && m.acted) continue;
                    Dex.Move dm = Dex.move(id, champ);
                    if (dm == null || dm.cat == '-') continue;
                    Calc.Result r = Calc.damage(fp, mine, id, fl);
                    if (r != null && !r.immune) worst = Math.max(worst, r.maxPct());
                }
            }
            if (worst < 0) return null;
            return worst >= mine.hpFrac * 100f ? "may be KO'd" : "takes ≤" + Calc.Result.fmt(worst) + "%";
        } catch (RuntimeException e) { return null; }
    }

    /** Options / More → Training scorecard: how the calls have gone, what is missed most, and the misses as a deck for a flashcard trainer. */
    private void showScorecard() {
        List<String[]> all = Train.load(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(4), dp(18), dp(8));
        long week = System.currentTimeMillis() - 7L * 86_400_000L;
        final String[] kinds = {Train.K_DMG, Train.K_PLAY, Train.K_ORDER, Train.K_LIVE, Train.K_LEAD};
        int any = 0, looks = 0, looksWeek = 0;
        for (String[] r : all) if (r[2].equals("look")) { looks++; try { if (Long.parseLong(r[0]) >= week) looksWeek++; } catch (NumberFormatException ignored) { } }
        for (String k : kinds) {
            int r7 = 0, w7 = 0, rA = 0, wA = 0, aside = 0, rS = 0, wS = 0;
            for (String[] r : all) {
                if (!r[2].equals(k)) continue;
                if (r.length > 9 && r[9].equals("0")) { if (r[6].equals("right")) rS++; else if (r[6].equals("wrong")) wS++; continue; } // made in Study: counted apart
                boolean recent = false;
                try { recent = Long.parseLong(r[0]) >= week; } catch (NumberFormatException ignored) { }
                if (r[6].equals("right")) { rA++; if (recent) r7++; }
                else if (r[6].equals("wrong")) { wA++; if (recent) w7++; }
                else aside++;
            }
            if (rA + wA + aside + rS + wS == 0) continue;
            any++;
            box.addView(Views.text(this, Train.kindName(k), 15, C_TEXT, true), Views.full(-1, any == 1 ? 4 : 12));
            String line = (r7 + w7 > 0 ? "Last 7 days  " + Math.round(100f * r7 / (r7 + w7)) + "%  (" + r7 + " of " + (r7 + w7) + ")\n" : "")
                    + (rA + wA > 0 ? "All time  " + Math.round(100f * rA / (rA + wA)) + "%  (" + rA + " of " + (rA + wA) + ")" : "Nothing graded yet")
                    + (aside > 0 ? "\n" + aside + " set aside (rolls, critical hits, turns that never tested the call)" : "")
                    + (rS + wS > 0 ? "\nIn Study  " + Math.round(100f * rS / (rS + wS)) + "%  (" + rS + " of " + (rS + wS) + ")" : "");
            box.addView(Views.text(this, line, 13, C_DIM, false), Views.full(-1, 2));
        }
        if (any == 0) box.addView(Views.text(this, "No calls yet. Play a battle in Train mode: before each turn is sent the app asks what you expect, and grades it when the turn has played out.", 13, C_DIM, false));
        if (looks > 0) {
            box.addView(Views.text(this, "Field look-ups", 15, C_TEXT, true), Views.full(-1, 12));
            box.addView(Views.text(this, "Last 7 days  " + looksWeek + "\nAll time  " + looks, 13, C_DIM, false), Views.full(-1, 2));
        }
        // What is missed most: the same call about the same thing, wrong more than once comes first
        java.util.LinkedHashMap<String, int[]> miss = new java.util.LinkedHashMap<>();
        java.util.Map<String, String[]> lastOf = new java.util.HashMap<>();
        for (String[] r : all) {
            if (!r[6].equals("wrong") || r[2].equals(Train.K_PLAY) || r[2].equals(Train.K_LEAD)) continue;
            String key = r[2] + "\t" + r[3];
            int[] n = miss.get(key);
            if (n == null) miss.put(key, n = new int[1]);
            n[0]++;
            lastOf.put(key, r);
        }
        List<String> keys = new ArrayList<>(miss.keySet());
        keys.sort((x, y) -> miss.get(y)[0] - miss.get(x)[0]);
        if (!keys.isEmpty()) box.addView(Views.text(this, "Missed most", 15, C_TEXT, true), Views.full(-1, 14));
        org.json.JSONArray cards = new org.json.JSONArray();
        for (int i = 0; i < keys.size(); i++) {
            String[] r = lastOf.get(keys.get(i));
            String[] q = cardFor(r);
            if (i < 12) box.addView(Views.text(this, q[0] + "\nCalled " + r[4] + " · was " + r[5] + (miss.get(keys.get(i))[0] > 1 ? " · " + miss.get(keys.get(i))[0] + " times" : ""), 13, C_DIM, false), Views.full(-1, 6));
            try { cards.put(new JSONObject().put("front", q[0]).put("back", q[1])); } catch (org.json.JSONException ignored) { }
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        sv.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.min(dp(520), (int) (getResources().getDisplayMetrics().heightPixels * 0.66f))));
        Sheet sh = new Sheet(this).setTitle("Training scorecard").setView(sv).setNegativeButton("Close", null);
        if (cards.length() > 0) sh.setPositiveButton("Save misses", (d, w) -> {
            try {
                deckJson = new JSONObject().put("format", "fluency-trainer-deck").put("version", 1)
                        .put("name", "Showdown Lite: my missed calls").put("cards", cards).toString(2);
            } catch (org.json.JSONException e) { return; }
            android.content.Intent in = new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("application/json")
                    .putExtra(android.content.Intent.EXTRA_TITLE, "showdown-lite-missed-calls.json");
            try { startActivityForResult(in, REQ_DECK); } catch (Exception e) { notice("No file picker on this phone."); }
        });
        sh.show();
    }

    /** A missed call as a flashcard: {front, back}. */
    private static String[] cardFor(String[] r) {
        String[] s = r[3].split("\\|");
        if (r[2].equals(Train.K_DMG) && s.length == 3) return new String[]{s[0] + "'s " + s[1] + " into " + s[2] + ": KO, half or more, or less?", r[5]};
        if (r[2].equals(Train.K_ORDER)) return new String[]{"Who moves first: " + r[3] + "?", r[5]};
        if (r[2].equals(Train.K_LIVE)) return new String[]{"Does it last the turn: " + r[3] + "?", r[5]};
        return new String[]{r[3], r[5]};
    }

    private void waitingSummary(JSONObject req) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Views.round(C_PANEL, 10));
        box.setPadding(dp(12), dp(9), dp(12), dp(10));
        TextView h = Views.text(this, "WAITING FOR OPPONENT", 10.5f, C_DIM, true);
        h.setLetterSpacing(0.09f);
        box.addView(h);
        try {
            JSONObject side = req.optJSONObject("side");
            JSONArray mons = side == null ? null : side.optJSONArray("pokemon");
            JSONArray act = req.optJSONArray("active");
            if (mons != null && !req.optBoolean("teamPreview")) for (int i = 0; i < picks.size(); i++) {
                String d = describePick(i, picks.get(i), mons, act);
                if (d == null) continue;
                LinearLayout r = new LinearLayout(this);
                TextView who = Views.text(this, monName(mons.optJSONObject(i)), 13, C_DIM, false);
                who.setSingleLine();
                who.setEllipsize(TextUtils.TruncateAt.END);
                r.addView(who, new LinearLayout.LayoutParams(dp(104), LinearLayout.LayoutParams.WRAP_CONTENT));
                TextView what = Views.text(this, d, 13, C_TEXT, true);
                r.addView(what, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
                box.addView(r, Views.full(-1, 5));
            }
        } catch (RuntimeException ignored) { } // an unusual pick: the heading alone still says what's happening
        controls.addView(box, Views.full(-1, 6));
        if (mode() != Train.EVENT && train != null && !train.pending.isEmpty()) callBox("YOUR CALLS", train.pending, false);
    }

    /** "Psychic on Conkeldurr · Terastallize", "Switch to Muk", or null for a slot that had no choice. */
    private String describePick(int i, String p, JSONArray mons, JSONArray act) {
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
                Battle.Mon[] arr = loc > 0 ? battle.foe().active : battle.mine().active;
                int k = Math.abs(loc) - 1;
                if (k < arr.length && arr[k] != null) out.append(" on ").append(Battle.shown(arr[k], loc < 0));
            } else out.append(t[j].equals("terastallize") ? " · Terastallize" : t[j].equals("mega") ? " · Mega Evolve" : " · Dynamax");
        }
        return out.toString();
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

    /** Targets laid out as on the field: the two foes above, your own two below. One that can't be chosen is dimmed. */
    private void renderTargets(JSONObject a0, int slot, JSONArray mons) {
        JSONObject mv = a0.optJSONArray("moves").optJSONObject(targetMove);
        SpannableStringBuilder hd = new SpannableStringBuilder(mv.optString("move"));
        hd.setSpan(new StyleSpan(Typeface.BOLD), 0, hd.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        hd.setSpan(new ForegroundColorSpan(C_TEXT), 0, hd.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        hd.append(" · choose a target");
        hint(hd);
        int moveNo = targetMove + 1;
        Dex.Move d = Dex.move(mv.optString("id"), battle != null && battle.formatId().contains("champions"));
        List<Target> ts = targetsFor(mv.optString("target", "normal"), slot);
        // On screen the foe's first Pokémon stands on the right and yours on the left.
        int[] locs = battle.activeCount == 2 ? new int[]{2, 1, -1, -2} : null;
        List<View> tiles = new ArrayList<>();
        if (locs == null) { locs = new int[ts.size()]; for (int i = 0; i < locs.length; i++) locs[i] = ts.get(i).loc; }
        for (int loc : locs) {
            Target t = null;
            for (Target x : ts) if (x.loc == loc) t = x;
            Battle.Mon[] arr = loc > 0 ? battle.foe().active : battle.mine().active;
            int k = Math.abs(loc) - 1;
            Battle.Mon m = k < arr.length ? arr[k] : null;
            // Laid out like a switch tile: icon, name, a line under it, the HP bar. Foes are tinted red and
            // allies blue, with the word at the right of the name.
            boolean foe = loc > 0, gone = m == null || m.fainted;
            LinearLayout b = new LinearLayout(this);
            b.setOrientation(LinearLayout.VERTICAL);
            b.setPadding(dp(10), dp(6), dp(10), dp(6));
            b.setBackground(Views.ripple(foe ? 0xFF3A2226 : 0xFF1E2C44, 10));
            LinearLayout top = new LinearLayout(this);
            top.setGravity(Gravity.CENTER_VERTICAL);
            ImageView mi = new ImageView(this);
            mi.setScaleType(ImageView.ScaleType.FIT_CENTER);
            if (!gone && m.species != null) Icons.load(mi, m.species);
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(34), dp(30));
            il.rightMargin = dp(6);
            il.leftMargin = -dp(4);
            top.addView(mi, il);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            top.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            LinearLayout head = new LinearLayout(this);
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView nm = Views.text(this, gone ? "—" : Battle.shown(m, loc < 0), 15, Color.WHITE, true);
            nm.setSingleLine();
            nm.setEllipsize(TextUtils.TruncateAt.END);
            nm.setIncludeFontPadding(false);
            head.addView(nm, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            TextView side2 = Views.text(this, foe ? "FOE" : k == slot ? "YOU" : "ALLY", 10, foe ? 0xFFFF9D96 : 0xFF8FB8FF, true);
            side2.setLetterSpacing(0.06f);
            head.addView(side2);
            col.addView(head);
            b.addView(top);
            boolean immune = false;
            CharSequence line = null;
            int lineCol = C_DIM;
            if (!gone) { String[] ty = m.types(); if (ty != null) line = TextUtils.join(" / ", ty); }
            if (t != null && t.foe && d != null && d.cat != '-') {
                float e = moveEff(mv.optString("id"), shownType(mv.optString("id"), d), m == null ? null : m.types());
                Calc.Result r = calcOn() ? estimate(mv, k) : null;
                String txt = null;
                if (r != null) {
                    immune = r.immune;
                    if (r.immune) txt = "Immune";
                    else {
                        String ko = r.ko(calcFoes[k].hpFrac);
                        txt = (e != 1f ? effText(e) + " " : "") + r.pct() + (ko.isEmpty() ? "" : " · " + ko);
                    }
                } else if (e != 1f) { txt = e == 0 ? "Immune" : effText(e); immune = e == 0; }
                if (txt != null) { line = txt; lineCol = immune ? C_DIM : e > 1 ? 0xFF7CFF9B : e < 1 ? 0xFFFFB0A8 : Color.WHITE; }
            }
            if (line != null) {
                TextView c = Views.text(this, line, 11, lineCol, lineCol != C_DIM);
                c.setSingleLine();
                c.setEllipsize(TextUtils.TruncateAt.END);
                c.setIncludeFontPadding(false);
                col.addView(c, Views.full(-1, 2));
            }
            if (!gone) {
                b.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
                LinearLayout hpRow = new LinearLayout(this);
                hpRow.setGravity(Gravity.CENTER_VERTICAL);
                Views.HpBar bar = new Views.HpBar(this);
                bar.set(m.frac());
                hpRow.addView(bar, new LinearLayout.LayoutParams(0, dp(5), 1));
                TextView hp = Views.text(this, Math.round(m.frac() * 100) + "%", 11, C_TEXT, true);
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
        TextView cancel = Views.button(this, "Cancel", C_PANEL, v -> { targetMove = -1; refresh(); });
        cancel.setTextSize(15);
        controls.addView(cancel, Views.full(40, 6));
    }

    private static String effText(float e) {
        return e == 0 ? "No effect" : e >= 4 ? "4×" : e >= 2 ? "2×" : e <= 0.25f ? "¼×" : "½×";
    }

    /** "You're 2–1 against Alice (last battle 3 days ago)" from the match history, or null if you haven't played them. */
    private String recordVsText(String opp) {
        if (opp == null || opp.isEmpty()) return null;
        int[] r = History.recordVs(prefs, opp);
        if (r[0] + r[1] + r[2] == 0) return null;
        String when = r[3] <= 0 ? "today" : r[3] == 1 ? "yesterday" : r[3] + " days ago";
        return "You're " + r[0] + "–" + r[1] + (r[2] > 0 ? "–" + r[2] : "") + " against " + opp + " (last battle " + when + ")";
    }

    // ---- team preview ----
    private void renderTeamPreview(JSONObject req, JSONArray mons) {
        if (mons == null) return;
        String vs = recordVsText(battle.foe().name);
        if (vs != null) {
            TextView vt = Views.text(this, vs, 13, C_DIM, false);
            vt.setGravity(Gravity.CENTER);
            controls.addView(vt, Views.full(-1, 2));
        }
        int total = mons.length();
        int pick = req.optInt("maxChosenTeamSize", 0);
        if (pick <= 0 || pick > total) pick = 0;
        if (mode() != Train.EVENT && !Focus.text(prefs).isEmpty()) {
            LinearLayout fr = Emerald.hrow(this);
            TextView fk = Views.text(this, "FOCUS", 11, C_FOCUS, true);
            fk.setLetterSpacing(0.09f);
            fr.addView(fk);
            TextView ft = Views.text(this, Focus.text(prefs), 13, C_TEXT, false);
            ft.setSingleLine();
            ft.setEllipsize(TextUtils.TruncateAt.END);
            ft.setPadding(dp(8), 0, 0, 0);
            fr.addView(ft, textWeight());
            controls.addView(fr, Views.full(-1, 4));
        }
        if (mode() != Train.EVENT) { renderPlanAtPreview(req, mons, pick); renderMonNotes(); }
        if ((mode() == Train.TRAIN && opt("trLead", true)) || (mode() == Train.STUDY && opt("stLead", false))) renderLeadCall();
        if (pick == 0) {
            prompt("Choose your lead");
            for (int i = 0; i < total; i++) {
                int idx = i + 1;
                controls.addView(monButton(mons.optJSONObject(i), "", false, v -> sendChoice("team " + idx)), Views.full(52, 6));
            }
            return;
        }
        int need = pick;
        prompt("Pick " + need + " in order — first " + battle.activeCount + " lead  (" + previewOrder.size() + "/" + need + ")");
        for (int i = 0; i < total; i++) {
            int idx = i + 1;
            int pos = previewOrder.indexOf(idx);
            String tag = pos < 0 ? "" : (pos + 1) + (pos < battle.activeCount ? " · lead" : "");
            View b = monButton(mons.optJSONObject(i), tag, false, v -> {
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
            controls.addView(b, Views.full(52, 6));
        }
    }

    /** Between games of a set: Showdown's "I'm ready" (the next game starts when both are, or after 40 s), and forfeiting the set. */
    private void renderSetControls() {
        Battle b = battle;
        int next = b.game + 1;
        boolean thisSet = b.bestOfRoom != null && b.bestOfRoom.equals(boRoom);
        if (thisSet && boReadySent) prompt("Ready. Waiting for " + b.foe().name + "…");
        else if (thisSet && boReadyCmd != null)
            controls.addView(Views.button(this, "I'm ready for game " + (boNextGame > 0 ? boNextGame : next), C_ACCENT, v -> confirmReady()), Views.full(60, 6));
        else prompt("Game " + next + " starts soon…");
        if (b.bestOfRoom != null) {
            String setRoom = b.bestOfRoom;
            controls.addView(Views.button(this, "Forfeit the set", C_BTN, v ->
                    new Sheet(this)
                            .setMessage("Forfeit the whole best-of-" + b.bestOf + "?")
                            .setPositiveButton("Forfeit", (d, x) -> send(setRoom + "|/forfeit"))
                            .setNegativeButton("Cancel", null).show()), Views.full(50, 6));
        }
    }

    /** Options → Turn summary: what changed last turn (HP, KOs, status, stat stages), above the controls. */
    private void turnSummary() {
        Battle b = battle;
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
            sb.setSpan(new ForegroundColorSpan(i == 0 ? C_GREEN : C_RED), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(lines[i]);
        }
        if (!any) {
            if (no == 0) return; // leads came in and nothing happened: nothing to say
            sb.append(": no damage or changes.");
        }
        TextView t = Views.text(this, "", 13, C_DIM, false);
        t.setText(sb);
        t.setPadding(dp(4), dp(4), dp(4), dp(4));
        controls.addView(t, Views.full(-1, 0));
    }

    /** The format of a pending challenge from this user, or null. */
    private String challengeFrom(String user) {
        if (challengesFrom == null || user == null) return null;
        String id = Login.toId(user);
        for (Iterator<String> it = challengesFrom.keys(); it.hasNext(); ) {
            String k = it.next();
            if (Login.toId(k).equals(id)) return challengesFrom.optString(k);
        }
        return null;
    }

    /** One row of the result screen: one or two buttons side by side. */
    /**
     * After a battle: what the moves of any Pokémon you brought would do to any of theirs that showed up, and
     * theirs to yours, with the field as it stood when the battle ended (weather, terrain, screens, Trick Room,
     * Tailwind) and everything learned about their sets on the way. A Pokémon that fainted is measured from
     * full HP ("2HKO"); one still standing from the HP it had left ("KO"). "Critical hits" recounts all of it
     * as critical hits.
     */
    private void showEndCalcs() {
        Battle b = battle;
        JSONObject sd = b == null || b.request == null ? null : b.request.optJSONObject("side");
        JSONArray side = sd == null ? null : sd.optJSONArray("pokemon");
        if (side == null || !Dex.loaded()) return;
        String f = b.formatId();
        boolean champ = f.contains("champions"), random = f.contains("random");
        List<JSONObject> myReq = new ArrayList<>();
        List<Battle.Mon> myMons = new ArrayList<>(), foes = new ArrayList<>();
        List<String> myNames = new ArrayList<>(), foeNames = new ArrayList<>();
        int[] sel = {0, 0};
        boolean[] crit = {false}, open = {false};
        // The field, as it ended; every part of it can be changed in the sheet
        Calc.Field f0 = Calc.field(b, b.foe()), f1 = Calc.field(b, b.mine());
        String[] WX = {"", "sun", "rain", "sand", "snow"}, TR = {"", "electric", "grassy", "psychic", "misty"};
        String[] fld = {f0.weather, f0.terrain};
        // Trick Room; your Tailwind, Reflect, Light Screen; their Tailwind, Reflect, Light Screen
        boolean[] on = {f0.trickRoom, b.mine().conditions.contains("Tailwind"), f1.reflect || f1.veil, f1.lightScreen || f1.veil,
                b.foe().conditions.contains("Tailwind"), f0.reflect || f0.veil, f0.lightScreen || f0.veil, false, false}; // …and Helping Hand: yours, theirs
        // Stat changes per Pokémon (Atk, Def, Sp. Atk, Sp. Def, Speed): they start as the battle has them
        String[] BK = {"atk", "def", "spa", "spd", "spe"}, BN = {"Atk", "Def", "SpA", "SpD", "Spe"};
        java.util.Map<Battle.Mon, int[]> stages = new java.util.HashMap<>();
        boolean live = !b.ended;
        for (int i = 0; i < side.length(); i++) {
            JSONObject p = side.optJSONObject(i);
            if (p == null) continue;
            Battle.Mon me = b.mine().team.get(Battle.identName(p.optString("ident")));
            if (me == null) continue;
            myReq.add(p); myMons.add(me);
            myNames.add(sheetSpecies(me.species)[0] + sheetSpecies(me.species)[1]);
        }
        for (Battle.Mon m : b.foe().team.values()) {
            if (!m.seen || Dex.mon(m.species) == null) continue;
            if (!m.fainted && (foes.isEmpty() || foes.get(sel[1]).fainted)) sel[1] = foes.size();
            foes.add(m);
            foeNames.add(sheetSpecies(m.species)[0] + sheetSpecies(m.species)[1]);
        }
        if (myMons.isEmpty() || foes.isEmpty()) { notice("Nothing to calculate: no Pokémon were seen in this battle."); return; }
        for (int i = 0; i < myMons.size(); i++) if (!myMons.get(i).fainted) { sel[0] = i; break; }
        if (live) for (Battle.Mon m : b.foe().active) { int ix = m == null || m.fainted ? -1 : foes.indexOf(m); if (ix >= 0) { sel[1] = ix; break; } }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            box.removeAllViews();
            box.addView(Emerald.label(this, "Your Pokémon"));
            box.addView(chipRow(myNames, sel[0], ix -> { sel[0] = ix; draw[0].run(); }, 10, 6), Views.full(-2, 4));
            box.addView(Emerald.label(this, "Their Pokémon"), Views.full(-2, 10));
            box.addView(chipRow(foeNames, sel[1], ix -> { sel[1] = ix; draw[0].run(); }, 10, 6), Views.full(-2, 4));
            box.addView(chipRow(java.util.Arrays.asList("Normal hits", "Critical hits"), crit[0] ? 1 : 0, ix -> { crit[0] = ix == 1; draw[0].run(); }, 10, 6), Views.full(-2, 10));
            Battle.Mon me = myMons.get(sel[0]), fm = foes.get(sel[1]);
            for (Battle.Mon m : new Battle.Mon[]{me, fm}) if (!stages.containsKey(m)) {
                int[] st = new int[5];
                for (int i = 0; i < 5; i++) { Integer v = m.boosts.get(BK[i]); st[i] = v == null ? 0 : v; }
                stages.put(m, st);
            }
            // The field: one line saying what is active, opened to change any of it
            List<String> act = new ArrayList<>();
            if (!fld[0].isEmpty()) act.add(fld[0]);
            if (!fld[1].isEmpty()) act.add(fld[1] + " terrain");
            String[] ON = {"Trick Room", "your Tailwind", "your Reflect", "your Light Screen", "their Tailwind", "their Reflect", "their Light Screen", "your Helping Hand", "their Helping Hand"};
            for (int i = 0; i < on.length; i++) if (on[i]) act.add(ON[i]);
            for (int w = 0; w < 2; w++) { int[] st = stages.get(w == 0 ? me : fm); for (int i = 0; i < 5; i++) if (st[i] != 0) act.add((w == 0 ? "your " : "their ") + BN[i] + " " + (st[i] > 0 ? "+" : "−") + Math.abs(st[i])); }
            LinearLayout fr = Emerald.hrow(this);
            TextView ft = Views.text(this, "Field and effects: " + (act.isEmpty() ? "nothing active" : String.join(", ", act)), 13, Emerald.TTL, false);
            fr.addView(ft, new LinearLayout.LayoutParams(0, -2, 1));
            View chg = chipRow(java.util.Collections.singletonList(open[0] ? "Done" : "Change"), -1, ix -> { open[0] = !open[0]; draw[0].run(); }, 10, 6);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, -2);
            cp.leftMargin = dp(8);
            fr.addView(chg, cp);
            box.addView(fr, Views.full(-2, 10));
            if (open[0]) {
                int wi = java.util.Arrays.asList(WX).indexOf(fld[0]), ti = java.util.Arrays.asList(TR).indexOf(fld[1]);
                // a second tap on the weather or terrain that is on turns it off
                box.addView(chipRow(java.util.Arrays.asList("Sun", "Rain", "Sand", "Snow"), wi - 1, ix -> { fld[0] = ix == wi - 1 ? "" : WX[ix + 1]; draw[0].run(); }, 10, 6), Views.full(-2, 6));
                box.addView(chipRow(java.util.Arrays.asList("Electric", "Grassy", "Psychic", "Misty"), ti - 1, ix -> { fld[1] = ix == ti - 1 ? "" : TR[ix + 1]; draw[0].run(); }, 10, 6), Views.full(-2, 6));
                String[][] rows = {{"Trick Room"}, {"Yours:", "Tailwind", "Reflect", "Light Screen"}, {":", "Helping Hand"},
                        {"Theirs:", "Tailwind", "Reflect", "Light Screen"}, {":", "Helping Hand"}};
                int[] first = {0, 1, 7, 4, 8};
                for (int r = 0; r < rows.length; r++) {
                    LinearLayout row = Emerald.hrow(this);
                    int k = first[r];
                    for (String name : rows[r]) {
                        if (name.endsWith(":")) { row.addView(Views.text(this, name.equals(":") ? "" : name, 13, Emerald.DIM, false), new LinearLayout.LayoutParams(dp(52), -2)); continue; }
                        int ix = k++;
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                        if (row.getChildCount() > 0 && ix != first[r]) lp.leftMargin = dp(6);
                        row.addView(chipRow(java.util.Collections.singletonList(name), on[ix] ? 0 : -1, z -> { on[ix] = !on[ix]; draw[0].run(); }, 10, 6), lp);
                    }
                    box.addView(row, Views.full(-2, 6));
                }
                // Stat changes of the two Pokémon picked: five boxes of one width each, a tap raises, holding lowers
                for (int w = 0; w < 2; w++) {
                    int[] st = stages.get(w == 0 ? me : fm);
                    TextView cap = Emerald.dim(this, (w == 0 ? myNames.get(sel[0]) : foeNames.get(sel[1])) + "'s stat changes · tap raises, hold lowers", 12);
                    box.addView(cap, Views.full(-2, 10));
                    LinearLayout row = Emerald.hrow(this);
                    for (int i = 0; i < 5; i++) {
                        int ix = i;
                        boolean set = st[i] != 0;
                        int acc = Emerald.ACCENT == Emerald.WIN ? Emerald.VAL : Emerald.ACCENT;
                        TextView t = Views.text(this, BN[i] + " " + (st[i] > 0 ? "+" : st[i] < 0 ? "−" : "") + Math.abs(st[i]), 13, set ? (Emerald.dark ? 0xFF9DBDFF : acc) : Emerald.TTL, true);
                        t.setGravity(Gravity.CENTER);
                        t.setSingleLine();
                        GradientDrawable cg = Views.round(set ? (Emerald.dark ? 0xFF1E2C47 : 0xFFE3EAFB) : Emerald.BTN == Emerald.WIN ? Emerald.FIELD : Emerald.BTN, 16);
                        if (set) cg.setStroke(dp(1), acc);
                        t.setBackground(cg);
                        t.setContentDescription(BN[i] + " stage " + st[i] + ". Tap to raise, hold to lower.");
                        t.setOnClickListener(v -> { if (st[ix] < 6) st[ix]++; draw[0].run(); });
                        t.setOnLongClickListener(v -> { if (st[ix] > -6) st[ix]--; draw[0].run(); return true; });
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(32), 1);
                        if (i > 0) lp.leftMargin = dp(5);
                        row.addView(t, lp);
                    }
                    box.addView(row, Views.full(-2, 4));
                }
            }
            Battle.Shown sh = b.foe().shownFor(fm.species);
            Calc.Poke mp = null, fp = null;
            try {
                mp = Calc.mine(me, myReq.get(sel[0]));
                b.recallSpeed(fm);
                fp = Calc.foe(fm, champ, random, sh);
            } catch (RuntimeException ignored) { }
            if (mp == null || fp == null) { box.addView(Emerald.dim(this, "No estimate for this pair.", 13), Views.full(-2, 10)); return; }
            for (int w = 0; w < 2; w++) {
                int[] st = stages.get(w == 0 ? me : fm);
                Calc.Poke pk = w == 0 ? mp : fp;
                for (int i = 0; i < 5; i++) if (st[i] == 0) pk.boosts.remove(BK[i]); else pk.boosts.put(BK[i], st[i]);
            }
            List<String> mine = new ArrayList<>(), theirs = new ArrayList<>(sh != null ? sh.moves : fm.used);
            JSONArray mv = myReq.get(sel[0]).optJSONArray("moves");
            if (mv != null) for (int i = 0; i < mv.length(); i++) mine.add(mv.optString(i));
            Calc.Field fl = Calc.field(b, b.foe()), flMe = Calc.field(b, b.mine());
            for (Calc.Field x : new Calc.Field[]{fl, flMe}) { x.weather = fld[0]; x.terrain = fld[1]; x.trickRoom = on[0]; x.veil = false; }
            fl.reflect = on[5]; fl.lightScreen = on[6];
            flMe.reflect = on[2]; flMe.lightScreen = on[3];
            fl.helpingHand = on[7]; flMe.helpingHand = on[8];
            endCalcRows(box, myNames.get(sel[0]) + " into " + foeNames.get(sel[1]), mine, mp, fp, fm, fl, crit[0], champ, live);
            endCalcRows(box, foeNames.get(sel[1]) + " into " + myNames.get(sel[0]), theirs, fp, mp, me, flMe, crit[0], champ, live);
            // Speed, on the same field
            boolean myTw = on[1], foeTw = on[4];
            int ms = Calc.speed(mp, fl, myTw, mp.stats[5]);
            int lo = Calc.speed(fp, fl, foeTw, fp.speMin), hi = Calc.speed(fp, fl, foeTw, fp.speMax);
            if (lo > hi) { int t = lo; lo = hi; hi = t; }
            String order = ms > hi ? (fl.trickRoom ? "theirs moves first" : "yours moves first") : ms < lo ? (fl.trickRoom ? "yours moves first" : "theirs moves first") : "the order is not certain";
            TextView spd = Views.text(this, "Speed " + ms + " against " + (lo == hi ? String.valueOf(lo) : lo + "–" + hi) + ": " + order + (fl.trickRoom ? " in Trick Room" : "") + ".", 13, Emerald.TTL, false);
            box.addView(spd, Views.full(-2, 12));
            TextView note = Views.text(this, live ? "Estimates. The field and stat changes start as they are now; nothing here changes the battle."
                    : "Estimates, as during the battle. The field and stat changes start as they were at the end.", 12, Emerald.DIM, false);
            box.addView(note, Views.full(-2, 6));
        };
        draw[0].run();
        int maxH = getResources().getDisplayMetrics().heightPixels * 66 / 100; // the Close button stays on screen
        ScrollView sv = new ScrollView(this) {
            @Override protected void onMeasure(int w, int h) { super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST)); }
        };
        sv.addView(box);
        new Sheet(this).setTitle("Damage calcs").setView(sv).setNegativeButton("Close", null).show();
    }

    /** One direction of the calcs after a battle: a heading with the target's HP, then a row per move. */
    private void endCalcRows(LinearLayout box, String title, List<String> moves, Calc.Poke atk, Calc.Poke def, Battle.Mon target, Calc.Field fl, boolean crit, boolean champ, boolean live) {
        boolean down = target.fainted || target.hp <= 0;
        int left = Math.max(1, Math.round(target.frac() * 100));
        TextView h = Views.text(this, title, 14, Emerald.TTL, true);
        h.setSingleLine(); h.setEllipsize(TextUtils.TruncateAt.END);
        box.addView(h, Views.full(-2, 14));
        box.addView(Emerald.dim(this, down ? "The target fainted, so hits are counted from full HP" : live ? "The target has " + left + "% HP" : "The target ended with " + left + "% HP", 12), Views.full(-2, 1));
        if (moves.isEmpty()) { box.addView(Emerald.dim(this, "No move seen", 13), Views.full(-2, 4)); return; }
        fl.crit = crit;
        for (String raw : moves) {
            String id = Login.toId(raw);
            Dex.Move dm = Dex.move(id, champ);
            String val = "–", tail = "";
            if (dm != null && dm.cat != '-') try {
                fl.spread = fl.doubles && ("allAdjacentFoes".equals(dm.target) || "allAdjacent".equals(dm.target));
                Calc.Result r = Calc.damage(atk, def, id, fl);
                if (r != null) { val = r.pct(); tail = r.immune ? "" : down ? r.hitsToKo() : r.ko(target.frac()); }
            } catch (RuntimeException ignored) { }
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView t = Views.text(this, sheetName(raw, 2), 13, 0xFFFFFFFF, true);
            t.setSingleLine(); t.setEllipsize(TextUtils.TruncateAt.END);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setPadding(dp(8), 0, dp(6), 0);
            t.setBackground(Views.round(dm == null || dm.type == null || dm.type.isEmpty() ? C_BTN : Views.darken(Dex.typeColor(dm.type), 0.78f), 6));
            row.addView(t, new LinearLayout.LayoutParams(0, dp(26), 1.2f));
            boolean none = val.equals("–") || val.equals("immune");
            TextView v = Views.text(this, val, 13, none ? Emerald.DIM : Emerald.TTL, !none);
            v.setSingleLine(); v.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(0, dp(26), 0.9f);
            vp.leftMargin = dp(6);
            row.addView(v, vp);
            boolean ko = tail.equals("KO") || tail.equals("OHKO");
            TextView k = Views.text(this, tail, 13, ko ? Emerald.ERR : Emerald.TTL, ko);
            k.setSingleLine(); k.setEllipsize(TextUtils.TruncateAt.END);
            k.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(k, new LinearLayout.LayoutParams(0, dp(26), 0.9f));
            box.addView(row, Views.full(-2, 4));
        }
    }

    private void endRow(View a, View b, int heightDp) {
        if (a == null && b == null) return;
        LinearLayout row = new LinearLayout(this);
        if (a != null) row.addView(a, Views.weight(1));
        if (b != null) {
            LinearLayout.LayoutParams bp = Views.weight(1);
            if (a != null) bp.leftMargin = dp(8);
            row.addView(b, bp);
        }
        controls.addView(row, Views.full(heightDp, 6));
    }

    /** A move's effectiveness against these types, with the moves that break the type chart (Freeze-Dry, Flying Press). */
    private static float moveEff(String moveId, String type, String[] types) {
        float e = Dex.effectiveness(type, types);
        if (types == null || moveId == null) return e;
        String id = Login.toId(moveId);
        if (id.equals("freezedry")) { for (String t : types) if ("Water".equals(t)) e *= 4; }
        else if (id.equals("flyingpress")) e *= Dex.effectiveness("Flying", types);
        return e;
    }

    /** A side's open team sheet: a row per Pokémon with its item, ability and moves, all on show at once. Null when none was shown. */
    private LinearLayout sheetList(Battle.Side sd, boolean inSheet) {
        if (sd.sheet.isEmpty()) return null;
        int ink = inSheet ? Emerald.TTL : C_TEXT, dim = inSheet ? Emerald.DIM : C_DIM; // a bottom sheet follows the theme; the battle screen is always dark
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        for (Battle.Shown m : sd.sheet) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            Icons.load(iv, m.species);
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(40), dp(34));
            ip.rightMargin = dp(8);
            row.addView(iv, ip);
            LinearLayout tx = new LinearLayout(this);
            tx.setOrientation(LinearLayout.VERTICAL);
            SpannableStringBuilder l1 = new SpannableStringBuilder(m.species);
            l1.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, l1.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            String item = sheetName(m.item, 0), abil = sheetName(m.ability, 1);
            int s0 = l1.length();
            l1.append("  ").append(item.isEmpty() ? "No item" : item).append(abil.isEmpty() ? "" : "  ·  " + abil);
            l1.setSpan(new android.text.style.ForegroundColorSpan(dim), s0, l1.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            TextView t1 = Views.text(this, "", 13.5f, ink, false);
            t1.setText(l1);
            tx.addView(t1); // wraps: nothing on a sheet is cut off
            List<String> mv = new ArrayList<>();
            for (String x : m.moves) mv.add(sheetName(x, 2));
            TextView t2 = Views.text(this, String.join("  ·  ", mv), 12.5f, ink, false);
            tx.addView(t2, Views.full(-1, 1));
            row.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
            col.addView(row, Views.full(-1, col.getChildCount() == 0 ? 0 : 7));
        }
        return col;
    }

    /** A sheet's squashed name ("FocusSash") as it is written: looked up, else split at its capitals. kind: 0 item, 1 ability, 2 move. */
    private static String sheetName(String raw, int kind) {
        if (raw == null || raw.isEmpty()) return "";
        String id = Login.toId(raw);
        String n = kind == 0 ? Dex.itemName(id) : kind == 1 ? Dex.abilityName(id) : Dex.moveName(id);
        return n != null && !n.equals(id) && !n.equals(raw) ? n : raw.replaceAll("(?<=[a-z])(?=[A-Z])", " ");
    }

    /**
     * ⋮ → Show their moves: over the field, what each move of the opposing Pokémon on the field would do to
     * each of yours there, before it is used. With an open team sheet all four moves are known, and the item,
     * ability and alignment are the real ones; without one, only the moves already used. Estimates, as on
     * your own moves: how the other side's stat points are spent is the ladder's usual way. A tap hides it.
     */
    private void renderMovesOverlay(boolean on) {
        Battle b = battle;
        if (!on || b == null || !Dex.loaded()) {
            if (movesOver.getVisibility() != View.GONE) { movesOver.setVisibility(View.GONE); movesKey = ""; }
            return;
        }
        String f = b.formatId();
        boolean champ = f.contains("champions"), random = f.contains("random");
        // Your Pokémon on the field, from the request (exact stats); null where one has fainted
        List<Calc.Poke> mine = new ArrayList<>();
        List<String> myNames = new ArrayList<>();
        JSONArray side = b.request.optJSONObject("side") == null ? null : b.request.optJSONObject("side").optJSONArray("pokemon");
        if (side != null) for (int i = 0; i < side.length() && mine.size() < b.activeCount; i++) {
            JSONObject p = side.optJSONObject(i);
            if (p == null || !p.optBoolean("active") || p.optString("condition").endsWith(" fnt")) continue;
            try {
                Battle.Mon me = b.mine().mon(Battle.identName(p.optString("ident")));
                mine.add(Calc.mine(me, p));
                myNames.add(sheetSpecies(me.species)[0] + sheetSpecies(me.species)[1]);
            } catch (RuntimeException ignored) { }
        }
        // What to show, as text first: the overlay is only rebuilt when that changes
        List<String[]> rows = new ArrayList<>(); // {kind, a, b, c…}: "h" foe name; "m" move, type, value per Pokémon of yours; "n" a note
        for (int j = 0; j < b.activeCount; j++) {
            Battle.Mon m = b.foe().active[j];
            if (m == null || m.fainted) continue;
            Battle.Shown sh = b.foe().shownFor(m.species);
            Calc.Poke fp;
            b.recallSpeed(m);
            try { fp = Calc.foe(m, champ, random, sh); } catch (RuntimeException e) { fp = null; }
            rows.add(new String[]{"h", m.species});
            List<String> moves = new ArrayList<>(sh != null ? sh.moves : m.used);
            if (moves.isEmpty()) { rows.add(new String[]{"n", "No move seen yet"}); continue; }
            for (String raw : moves) {
                String id = Login.toId(raw);
                Dex.Move dm = Dex.move(id, champ);
                String[] row = new String[3 + mine.size()];
                row[0] = "m";
                row[1] = sheetName(raw, 2);
                row[2] = dm == null ? "" : dm.type;
                for (int k = 0; k < mine.size(); k++) {
                    String val = "–";
                    if (fp != null && dm != null && dm.cat != '-') try {
                        Calc.Field fl = Calc.field(b, b.mine());
                        int partner = 0;
                        for (int x = 0; x < b.activeCount; x++) { Battle.Mon o = b.foe().active[x]; if (x != j && o != null && !o.fainted) partner++; }
                        int hit = "allAdjacentFoes".equals(dm.target) ? mine.size() : "allAdjacent".equals(dm.target) ? mine.size() + partner : 1;
                        fl.spread = fl.doubles && hit > 1;
                        Calc.Result r = Calc.damage(fp, mine.get(k), id, fl);
                        if (r != null) { String ko = r.ko(mine.get(k).hpFrac); val = r.pct() + (ko.isEmpty() ? "" : " " + ko); }
                    } catch (RuntimeException ignored) { }
                    row[3 + k] = val;
                }
                // what it can't do this turn: a Choice lock, a spent Fake Out, Protect after Protect
                String lk = b.lockedInto(m), cant = lk != null && !Login.toId(lk).equals(id) ? "locked" : Battle.firstTurnOnly(id) && m.acted ? "spent"
                        : Battle.stallMove(id) ? b.protectOdds(m) : null;
                if (cant != null) for (int k = 0; k < mine.size(); k++) row[3 + k] = cant;
                rows.add(row);
            }
        }
        StringBuilder kb = new StringBuilder(b.room).append('|').append(fieldWrap.getWidth()).append('|').append(String.join(",", myNames));
        for (String[] r : rows) kb.append('|').append(String.join(",", r));
        String key = kb.toString();
        movesOver.setVisibility(View.VISIBLE);
        if (key.equals(movesKey)) return;
        movesKey = key;
        movesOver.removeAllViews();
        for (String[] r : rows) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            boolean head = r[0].equals("h");
            if (head) {
                LinearLayout nm = new LinearLayout(this);
                nm.setGravity(Gravity.CENTER_VERTICAL);
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                Icons.load(iv, r[1]);
                LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(20), dp(16));
                ip.rightMargin = dp(3);
                nm.addView(iv, ip);
                TextView t = Views.text(this, sheetSpecies(r[1])[0] + sheetSpecies(r[1])[1], 12, C_TEXT, true);
                t.setSingleLine(true);
                t.setEllipsize(TextUtils.TruncateAt.END);
                nm.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
                row.addView(nm, new LinearLayout.LayoutParams(0, dp(17), 1.3f));
                for (String n : myNames) {
                    TextView t2 = Views.text(this, n, 10.5f, 0xFFAAB2BD, false);
                    t2.setSingleLine(true);
                    t2.setEllipsize(TextUtils.TruncateAt.END);
                    t2.setGravity(Gravity.CENTER);
                    LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(0, dp(17), 1);
                    hp.leftMargin = dp(4);
                    row.addView(t2, hp);
                }
            } else if (r[0].equals("n")) {
                row.addView(Views.text(this, r[1], 11, 0xFFAAB2BD, false), new LinearLayout.LayoutParams(-1, dp(17)));
            } else {
                TextView t = Views.text(this, r[1], 10.5f, 0xFFFFFFFF, true);
                t.setSingleLine(true);
                t.setEllipsize(TextUtils.TruncateAt.END);
                t.setGravity(Gravity.CENTER_VERTICAL);
                t.setPadding(dp(6), 0, dp(4), 0);
                t.setBackground(Views.round(r[2].isEmpty() ? C_BTN : Views.darken(Dex.typeColor(r[2]), 0.78f), 5));
                row.addView(t, new LinearLayout.LayoutParams(0, dp(17), 1.3f));
                for (int k = 3; k < r.length; k++) {
                    boolean ko = r[k].endsWith("KO"), none = r[k].equals("–") || r[k].equals("immune");
                    TextView v = Views.text(this, r[k], 11, ko ? 0xFFFF8F8F : none ? 0xFFAAB2BD : C_TEXT, !none);
                    v.setSingleLine(true);
                    v.setGravity(Gravity.CENTER);
                    v.setBackground(Views.round(0x59000000, 5));
                    LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(0, dp(17), 1);
                    vp.leftMargin = dp(4);
                    row.addView(v, vp);
                }
            }
            movesOver.addView(row, Views.full(-2, movesOver.getChildCount() == 0 ? 0 : head ? 5 : 2));
        }
    }

    /**
     * Team preview: the other side's open team sheet over the field, two columns of three, so your own picks
     * stay on screen. Each Pokémon: its name and types, then item · ability · alignment, then its four moves
     * in boxes of their type's colour, two to a row and all the same width. Nothing wraps: what doesn't fit is
     * cut with "…" (see sheetCut). A tap hides the sheet to show the field (a "Team sheet" pill brings it
     * back); holding a Pokémon shows everything about it in full.
     */
    private void renderSheetOverlay(Battle.Side foe) {
        boolean has = foe != null && !foe.sheet.isEmpty();
        if (battle != null && !battle.room.equals(sheetRoom)) { sheetRoom = battle.room; sheetHidden = false; }
        int w = fieldWrap.getWidth() > 0 ? fieldWrap.getWidth() : getResources().getDisplayMetrics().widthPixels;
        String key = !has ? "" : battle.room + "/" + foe.sheet.size() + "/" + sheetHidden + "/" + w + "/" + Dex.loaded();
        if (key.equals(sheetKey)) return;
        sheetKey = key;
        sheetOver.removeAllViews();
        sheetOver.setVisibility(has && !sheetHidden ? View.VISIBLE : View.GONE);
        sheetPill.setVisibility(has && sheetHidden ? View.VISIBLE : View.GONE);
        if (!has || sheetHidden) return;
        sheetOver.setBackgroundColor(0xB30F1115); // 70% dark: the field shows through
        sheetOver.setPadding(dp(8), dp(7), dp(8), dp(8));
        View.OnClickListener hide = v -> { sheetHidden = true; refresh(); };
        sheetOver.setOnClickListener(hide);
        int cellW = (w - dp(16) - dp(10)) / 2;
        boolean champ = battle.formatId().contains("champions");
        for (int i = 0; i < foe.sheet.size(); i += 2) {
            LinearLayout row = new LinearLayout(this);
            for (int k = i; k < i + 2; k++) {
                View cell = k < foe.sheet.size() ? sheetCell(foe.sheet.get(k), cellW, champ, hide) : new View(this);
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(cellW, -2);
                if (k > i) cp.leftMargin = dp(10);
                row.addView(cell, cp);
            }
            sheetOver.addView(row, Views.full(-2, i == 0 ? 0 : 7));
        }
    }

    private View sheetCell(Battle.Shown m, int cellW, boolean champ, View.OnClickListener hide) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        // Line 1: icon, name, type labels. The labels are never cut; the name gives way.
        LinearLayout l1 = new LinearLayout(this);
        l1.setGravity(Gravity.CENTER_VERTICAL);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Icons.load(iv, m.species);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(20), dp(17));
        ip.rightMargin = dp(3);
        l1.addView(iv, ip);
        String[] name = sheetSpecies(m.species);
        TextView nm = Views.text(this, "", 12, C_TEXT, true);
        nm.setSingleLine(true);
        l1.addView(nm, new LinearLayout.LayoutParams(-2, -2));
        float used = dp(23);
        Dex.Species sp = Dex.species(m.species);
        if (sp != null && sp.types != null) for (String t : sp.types) {
            TextView tl = Views.text(this, t, 9.5f, 0xFFFFFFFF, true);
            tl.setSingleLine(true);
            tl.setPadding(dp(4), 0, dp(4), 0);
            tl.setBackground(Views.round(Views.darken(Dex.typeColor(t), 0.78f), 4));
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
            tp.leftMargin = dp(3);
            l1.addView(tl, tp);
            used += tl.getPaint().measureText(t) + dp(11);
        }
        nm.setText(sheetCut(name[0], name[1], nm.getPaint(), cellW - used - dp(1)));
        cell.addView(l1);
        // Line 2: item · ability · alignment. The alignment is whole; the item and ability share what is left.
        TextView l2 = Views.text(this, "", 11, 0xFFAAB2BD, false);
        l2.setSingleLine(true);
        android.text.TextPaint p2 = l2.getPaint();
        String item = sheetName(m.item, 0), abil = sheetName(m.ability, 1), sep = " · ";
        if (item.isEmpty()) item = "No item";
        java.util.regex.Matcher im = java.util.regex.Pattern.compile("^(.*)( [A-Z])$").matcher(item); // a Mega Stone's letter is kept
        String ih = im.matches() ? im.group(1) : item, it = im.matches() ? im.group(2) : "";
        float avail = cellW - p2.measureText(sep) - (m.nature.isEmpty() ? 0 : p2.measureText(sep + m.nature));
        float iw = p2.measureText(item), aw = p2.measureText(abil);
        if (iw + aw > avail) {
            float ia = avail * iw / (iw + aw);
            item = sheetCut(ih, it, p2, ia);
            abil = sheetCut(abil, "", p2, avail - p2.measureText(item));
        }
        l2.setText(item + sep + abil + (m.nature.isEmpty() ? "" : sep + m.nature));
        cell.addView(l2);
        // Moves: two rows of two boxes, all the same width, in the colour of the move's type.
        for (int r = 0; r < 2; r++) {
            LinearLayout mr = new LinearLayout(this);
            for (int c = 0; c < 2; c++) {
                int ix = r * 2 + c;
                TextView mb = Views.text(this, "", 9.5f, 0xFFFFFFFF, true);
                mb.setSingleLine(true);
                mb.setEllipsize(TextUtils.TruncateAt.END);
                mb.setGravity(Gravity.CENTER);
                mb.setPadding(dp(2), 0, dp(2), 0);
                if (ix < m.moves.size()) {
                    String raw = m.moves.get(ix);
                    Dex.Move mv = Dex.move(Login.toId(raw), champ);
                    mb.setText(sheetName(raw, 2));
                    mb.setBackground(Views.round(mv == null ? C_BTN : Views.darken(Dex.typeColor(mv.type), 0.78f), 5));
                } else mb.setVisibility(View.INVISIBLE);
                LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, dp(17), 1);
                if (c > 0) bp.leftMargin = dp(3);
                mr.addView(mb, bp);
            }
            cell.addView(mr, Views.full(-2, 3));
        }
        cell.setOnClickListener(hide);
        cell.setOnLongClickListener(v -> { // everything in full, for whatever was cut
            List<String> mv = new ArrayList<>();
            for (String x : m.moves) mv.add(sheetName(x, 2));
            String types = sp == null || sp.types == null ? "" : String.join(" / ", sp.types);
            String it0 = sheetName(m.item, 0);
            new Sheet(this).setTitle(m.species + (types.isEmpty() ? "" : "  ·  " + types))
                    .setMessage("Item: " + (it0.isEmpty() ? "none" : it0) + "\nAbility: " + sheetName(m.ability, 1)
                            + (m.nature.isEmpty() ? "" : "\nStat alignment: " + m.nature) + "\n\n" + String.join("\n", mv))
                    .setPositiveButton("Close", null).show();
            return true;
        });
        return cell;
    }

    /**
     * Forms that are only looks: the same types, stats, abilities and moves as the plain Pokémon in the
     * Champions data (every Pokémon with more than one form was compared). Squawkabilly-White and -Yellow are
     * not here: they are the same as each other but not as the plain one (Sheer Force in place of Guts).
     */
    private static final java.util.Set<String> LOOKS_ONLY = new java.util.HashSet<>(java.util.Arrays.asList(
            "Squawkabilly-Blue", "Tatsugiri-Droopy", "Tatsugiri-Stretchy"));

    /**
     * A Pokémon's name for the sheet as {what may be cut, what is kept}. A form or gender that matters in
     * battle (Lycanroc-Dusk, Basculegion-F) is kept whole when the name is cut. A form that is only looks
     * is left out altogether.
     */
    private static String[] sheetSpecies(String species) {
        int i = species.lastIndexOf('-');
        if (i <= 0) return new String[]{species, ""};
        if (LOOKS_ONLY.contains(species)) return new String[]{species.substring(0, i), ""};
        return new String[]{species.substring(0, i), species.substring(i)};
    }

    /** head + tail if it fits in avail pixels; otherwise head is cut with "…" and tail (a form, a Mega Stone's letter) stays whole. */
    private static String sheetCut(String head, String tail, android.text.TextPaint p, float avail) {
        if (p.measureText(head + tail) <= avail) return head + tail;
        return TextUtils.ellipsize(head, p, Math.max(0, avail - p.measureText(tail)), TextUtils.TruncateAt.END) + tail;
    }

    private void prompt(String s) {
        TextView t = Views.text(this, s, 16, C_TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(8), 0, dp(4));
        controls.addView(t, Views.full(-1, 0));
    }

    private void addSwitches(JSONArray mons) { addSwitches(mons, false); }

    /** revive: Revival Blessing asks for a fainted Pokémon, so those are the ones you can tap. */
    private void addSwitches(JSONArray mons, boolean revive) {
        if (mons == null) return;
        List<Integer> taken = pickedSwitches();
        List<View> tiles = new ArrayList<>();
        for (int i = 0; i < mons.length(); i++) {
            JSONObject p = mons.optJSONObject(i);
            if (p.optBoolean("active") && !(revive && fainted(p))) continue; // can't switch to an active mon
            int idx = i + 1;
            if (taken.contains(idx)) continue;
            tileExtra = study() && !revive ? incoming(p) : null;
            View b = monButton(p, "", v -> addPick("switch " + idx));
            tileExtra = null;
            Views.enable(b, revive == fainted(p));
            tiles.add(b);
        }
        addGrid(tiles, 64);
    }

    /**
     * A move tile: name and PP, then category · power · accuracy, then one chip per live foe with the damage
     * estimate ("Conkeldurr 108–128% KO"), or the type effectiveness when estimates are off.
     */
    private View moveButton(JSONObject mv, View.OnClickListener l) {
        String id = mv.optString("id"), name = mv.optString("move");
        Dex.Move d = Dex.move(id, battle != null && battle.formatId().contains("champions"));
        String type = d == null ? null : shownType(id, d);
        int base = type == null ? C_BTN : Views.darken(Dex.typeColor(type), 0.62f);
        boolean dbl = battle.activeCount > 1;

        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setPadding(dp(10), dp(6), dp(10), dp(6));
        b.setBackground(Views.ripple(base, 10));
        b.setClickable(true);
        b.setOnClickListener(l);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView n = Views.text(this, name, 15, Color.WHITE, true);
        n.setSingleLine();
        n.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(n, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        if (mv.has("maxpp")) {
            TextView pp = Views.text(this, mv.optInt("pp") + "/" + mv.optInt("maxpp"), 11, 0xCCFFFFFF, false);
            pp.setContentDescription(mv.optInt("pp") + " of " + mv.optInt("maxpp") + " PP");
            LinearLayout.LayoutParams ppl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            ppl.leftMargin = dp(6);
            head.addView(pp, ppl);
        }
        b.addView(head);
        if (d != null) {
            String cat = d.cat == 'P' ? "Physical" : d.cat == 'S' ? "Special" : "Status";
            String sub = type + " · " + cat + (d.bp > 0 ? " · " + d.bp : "") + (d.acc.equals("-") ? "" : " · " + d.acc + "%");
            if (dbl && isSpread(mv.optString("target"))) sub += " · spread";
            TextView s = Views.text(this, sub, 11, 0xD9FFFFFF, false);
            s.setMaxLines(1); // "· spread" at the end must not be cut: the text shrinks to fit
            if (Build.VERSION.SDK_INT >= 26) s.setAutoSizeTextTypeUniformWithConfiguration(8, 11, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
            b.addView(s, Views.full(15, 2));
        }
        List<CharSequence> chips = d != null && d.cat != '-' ? estimateChips(mv, type) : new ArrayList<>();
        if (!chips.isEmpty()) {
            b.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1)); // pushes the chips to the bottom
            for (CharSequence c : chips) {
                TextView ev = Views.text(this, c, 11, Color.WHITE, true);
                ev.setSingleLine();
                ev.setEllipsize(TextUtils.TruncateAt.END);
                ev.setBackground(Views.round(0x59000000, 8));
                ev.setPadding(dp(6), dp(1), dp(6), dp(2));
                LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                cl.topMargin = dp(1.5f);
                b.addView(ev, cl);
            }
        }

        Object dis = mv.opt("disabled");
        boolean disabled = Boolean.TRUE.equals(dis) || (dis instanceof String && !((String) dis).isEmpty())
                || (mv.has("maxpp") && mv.optInt("pp") <= 0);
        Views.enable(b, !disabled);
        return b;
    }

    /**
     * One line per live foe: its name (doubles), then the damage estimate coloured by effectiveness and
     * "KO" when it would faint; with estimates off, just the effectiveness (nothing for a neutral hit in singles).
     */
    private List<CharSequence> estimateChips(JSONObject mv, String type) {
        List<CharSequence> out = new ArrayList<>();
        boolean dbl = battle.activeCount > 1;
        for (int j = 0; j < battle.activeCount; j++) {
            Battle.Mon f = battle.foe().active[j];
            if (f == null || f.fainted) continue;
            Calc.Result r = calcAtk != null && calcOn() && j < calcFoes.length && calcFoes[j] != null ? estimate(mv, j) : null;
            float e = r != null ? (r.immune ? 0 : moveEff(mv.optString("id"), r.type, f.types())) : moveEff(mv.optString("id"), type, f.types());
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
            String ko = r == null || r.immune ? "" : r.ko(calcFoes[j].hpFrac);
            if (!ko.isEmpty()) {
                int k = sb.length();
                sb.append(ko.equals("KO") ? " KO" : " KO?");
                sb.setSpan(new ForegroundColorSpan(0xFFFFD34D), k, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            out.add(sb);
        }
        return out;
    }

    // ---- damage estimates and speed check (Options → Damage estimates / Speed check) ----
    /** This slot's Pokémon (Mega Evolved or Terastallized if that's picked) and the live foes, for Calc. */
    private Calc.Poke calcAtk;
    private Calc.Poke[] calcFoes = new Calc.Poke[0];
    private int calcSlot;
    private Calc.Poke calcAlly; private String calcAllyName = "";

    /**
     * A move's type as the Pokémon being chosen for would use it now: Liquid Voice, Pixilate and its kind,
     * Weather Ball and so on (Calc.moveType). The button, its colour and the effectiveness all use this,
     * in every mode: it is the move's real type, not an estimate.
     */
    private String shownType(String moveId, Dex.Move d) {
        if (calcAtk == null || battle == null || d.cat == '-') return d.type;
        try { return Calc.moveType(calcAtk, Login.toId(moveId), d, Calc.field(battle, battle.foe())); } catch (RuntimeException e) { return d.type; }
    }

    private void prepareCalc(int slot, JSONObject self, String gimmickCmd, String teraType) {
        calcAtk = null;
        calcFoes = new Calc.Poke[0];
        if (self == null || !Dex.loaded() || battle == null) return;
        try {
            Battle.Mon me = battle.mine().mon(Battle.identName(self.optString("ident")));
            Calc.Poke p = Calc.mine(me, self);
            if ("terastallize".equals(gimmickCmd) && teraType != null && !teraType.isEmpty()) p.tera = teraType;
            if ("mega".equals(gimmickCmd)) p = Calc.asMega(p);
            String f = battle.formatId();
            boolean champ = f.contains("champions"), random = f.contains("random");
            Calc.Poke[] foes = new Calc.Poke[battle.activeCount];
            for (int j = 0; j < foes.length; j++) {
                Battle.Mon m = battle.foe().active[j];
                battle.recallSpeed(m);
                foes[j] = m == null || m.fainted ? null : Calc.foe(m, champ, random, battle.foe().shownFor(m.species));
            }
            calcAtk = p;
            calcFoes = foes;
            calcSlot = slot;
        } catch (RuntimeException e) {
            calcAtk = null;
        }
    }

    /** How many Pokémon a spread move would hit now (live foes, plus your partner for Earthquake-style moves). */
    private int targetsHit(String target) {
        int n = 0;
        for (int j = 0; j < battle.activeCount; j++) { Battle.Mon m = battle.foe().active[j]; if (m != null && !m.fainted) n++; }
        if (target.equals("allAdjacent"))
            for (int k = 0; k < battle.activeCount; k++) {
                Battle.Mon m = battle.mine().active[k];
                if (k != calcSlot && m != null && !m.fainted) n++;
            }
        return n;
    }

    private Calc.Result estimate(JSONObject mv, int j) {
        if (calcAtk == null || j < 0 || j >= calcFoes.length || calcFoes[j] == null) return null;
        Dex.Move d = Dex.move(mv.optString("id"), battle != null && battle.formatId().contains("champions"));
        String target = mv.optString("target", d == null ? "normal" : d.target);
        Calc.Field fl = Calc.field(battle, battle.foe());
        fl.spread = fl.doubles && isSpread(target) && targetsHit(target) > 1;
        try { return Calc.damage(calcAtk, calcFoes[j], mv.optString("id"), fl); } catch (RuntimeException e) { return null; }
    }

    /** "2× 45–53% KO | ½× 8–10%": one estimate per live foe, coloured by effectiveness. Null when there's none. */
    private SpannableStringBuilder estimateTags(JSONObject mv) {
        if (calcAtk == null) return null;
        SpannableStringBuilder sb = new SpannableStringBuilder();
        boolean any = false;
        for (int j = 0; j < calcFoes.length; j++) {
            if (calcFoes[j] == null) continue;
            Calc.Result r = estimate(mv, j);
            if (r == null) continue;
            any = true;
            if (sb.length() > 0) sb.append("  |  ");
            Battle.Mon f = battle.foe().active[j];
            float e = r.immune ? 0 : Dex.effectiveness(r.type, f.types());
            int col = e == 0 ? 0xFFB8B8B8 : e > 1 ? 0xFF7CFF9B : e < 1 ? 0xFFFFB0A8 : Color.WHITE;
            int st = sb.length();
            sb.append(r.immune ? "immune" : (e != 1f ? effText(e) + " " : "") + r.pct());
            sb.setSpan(new ForegroundColorSpan(col), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            String ko = r.ko(calcFoes[j].hpFrac);
            if (!ko.isEmpty()) {
                int k = sb.length();
                sb.append(ko.equals("KO") ? " KO" : " KO?");
                sb.setSpan(new ForegroundColorSpan(0xFFFFD34D), k, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return any ? sb : null;
    }

    /** Long press on a move: the estimate in full, with what was assumed about each target. */
    private void showCalc(JSONObject mv) {
        StringBuilder b = new StringBuilder();
        String name = mv.optString("move");
        for (int j = 0; j < calcFoes.length; j++) {
            Calc.Poke foe = calcFoes[j];
            if (foe == null) continue;
            Calc.Result r = estimate(mv, j);
            if (b.length() > 0) b.append("\n\n");
            Battle.Mon m = battle.foe().active[j];
            b.append(name).append(" → ").append(Battle.shown(m, false)).append('\n');
            if (r == null) { b.append("No estimate for this move (status move, or its power depends on the battle so far)."); continue; }
            if (r.immune) b.append("No effect").append(r.note.isEmpty() ? "" : " (" + r.note + ")").append('.');
            else {
                b.append(r.pct()).append("  (").append(r.min).append("–").append(r.max).append(" of ~").append(r.hp).append(" HP)\n");
                b.append(r.hitsToKo()).append(" from full");
                String ko = r.ko(foe.hpFrac);
                int now = Math.round(foe.hpFrac * 100);
                if (now < 100) b.append(" · at ").append(now).append("% now: ").append(ko.isEmpty() ? "no KO" : ko.equals("KO") ? "KOs" : "may KO");
                if (!r.note.isEmpty()) b.append("\n").append(r.note);
            }
            String seen = (m.item != null ? (m.item.isEmpty() ? "no item" : m.item) : "") + (m.ability != null ? (m.item != null ? ", " : "") + m.ability : "");
            if (!seen.isEmpty()) b.append("\nSeen: ").append(seen);
            if (!foe.assumed.isEmpty()) b.append("\nAssumed: ").append(foe.assumed);
        }
        Calc.Field fl = Calc.field(battle, battle.foe());
        List<String> cond = new ArrayList<>();
        if (!fl.weather.isEmpty()) cond.add(battle.weather);
        if (!fl.terrain.isEmpty()) cond.add(fl.terrain.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + fl.terrain.substring(1) + " Terrain");
        if (fl.reflect) cond.add("Reflect");
        if (fl.lightScreen) cond.add("Light Screen");
        if (fl.veil) cond.add("Aurora Veil");
        for (String r : fl.ruin) cond.add(Dex.abilityName(r));
        String mineState = calcState(calcAtk);
        if (!mineState.isEmpty()) cond.add("yours: " + mineState);
        for (int j = 0; j < calcFoes.length; j++) {
            String fs = calcState(calcFoes[j]);
            if (!fs.isEmpty()) cond.add(Battle.shown(battle.foe().active[j], false) + ": " + fs);
        }
        if (calcAtk.tera != null && !calcAtk.tera.equals(battle.mine().active[calcSlot] == null ? null : battle.mine().active[calcSlot].tera)) cond.add("after Terastallizing (" + calcAtk.tera + ")");
        if (!calcAtk.species.equals(battle.mine().active[calcSlot] == null ? "" : battle.mine().active[calcSlot].species)) cond.add("after Mega Evolving");
        b.append("\n\n").append(cond.isEmpty() ? "" : "Counted: " + String.join(", ", cond) + ". ")
                .append("Not counted: Helping Hand, Friend Guard, crits (unless the move always crits).");
        new Sheet(this)
                .setTitle("Damage estimate").setMessage(b.toString()).setPositiveButton("OK", null).show();
    }

    /** "+2 Atk, −1 Def, Toxic, Protosynthesis (Atk)": the stat stages, status and boosts an estimate used. */
    private static String calcState(Calc.Poke p) {
        if (p == null) return "";
        List<String> out = new ArrayList<>();
        String[][] names = {{"atk", "Atk"}, {"def", "Def"}, {"spa", "SpA"}, {"spd", "SpD"}, {"spe", "Spe"}};
        for (String[] n : names) { int v = p.boost(n[0]); if (v != 0) out.add((v > 0 ? "+" : "−") + Math.abs(v) + " " + n[1]); }
        String st = p.status;
        if (!st.isEmpty()) out.add(st.equals("tox") ? "Toxic" : st.equals("psn") ? "Poison" : st.equals("brn") ? "Burn" : st.equals("par") ? "Paralysis" : st.equals("slp") ? "Sleep" : st.equals("frz") ? "Freeze" : st);
        if (p.paradox != null) for (String[] n : names) if (n[0].equals(p.paradox)) out.add((p.ability.equals("quarkdrive") ? "Quark Drive" : "Protosynthesis") + " (" + n[1] + ")");
        return String.join(", ", out);
    }

    /** Above the moves: whether this Pokémon moves before each foe (priority aside), from its Speed and theirs. */
    private void speedCheck() {
        if (calcAtk == null) return;
        Calc.Field fl = Calc.field(battle, battle.foe());
        boolean myTw = battle.mine().conditions.contains("Tailwind"), foeTw = battle.foe().conditions.contains("Tailwind");
        int mine = Calc.speed(calcAtk, fl, myTw, calcAtk.stats[5]);
        SpannableStringBuilder sb = new SpannableStringBuilder();
        boolean first = true;
        // everyone on the field for the order line: {name, side (0 yours, 1 theirs, 2 the one you are choosing for), slowest, fastest, usual}
        List<Object[]> field = new ArrayList<>();
        Battle.Mon self = calcSlot < battle.mine().active.length ? battle.mine().active[calcSlot] : null;
        field.add(new Object[]{self == null ? "You" : Battle.shown(self, false), 2, mine, mine, mine});
        if (calcAlly != null) { int as = Calc.speed(calcAlly, fl, myTw, calcAlly.stats[5]); field.add(new Object[]{calcAllyName, 0, as, as, as}); }
        for (int j = 0; j < calcFoes.length; j++) {
            Calc.Poke f = calcFoes[j];
            if (f == null) continue;
            Battle.Mon m = battle.foe().active[j];
            boolean itemKnown = m.item != null || f.itemKnown;
            Calc.Poke lo = Calc.copy(f), hi = Calc.copy(f);
            if (!itemKnown) { lo.item = ""; hi.item = f.scarfLikely || f.item.equals("choicescarf") ? "choicescarf" : ""; }
            int min = Calc.speed(lo, fl, foeTw, f.speMin), max = Calc.speed(hi, fl, foeTw, f.speMax), usual = Calc.speed(f, fl, foeTw, f.stats[5]);
            if (min > max) { int t = min; min = max; max = t; }
            // 1 = you move first, -1 = it does, 0 = tie; Trick Room flips the order
            int sure = mine > max ? 1 : mine < min ? -1 : 2;
            int likely = Integer.compare(mine, usual);
            if (fl.trickRoom) { sure = sure == 2 ? 2 : -sure; likely = -likely; }
            // In words, one line for both foes: "Speed 147 · moves after Blastoise 354 · before Raging Bolt 160".
            // Green = you move first, red = it does; "probably" marks a likely (not certain) order.
            String who = Battle.shown(m, false);
            field.add(new Object[]{who, 1, min, max, usual});
            String word;
            int col;
            if (sure == 1) { word = "before "; col = 0xFF3FCF7A; }
            else if (sure == -1) { word = "after "; col = 0xFFF0655C; }
            else if (likely > 0) { word = "probably before "; col = 0xFF9BD3A8; }
            else if (likely < 0) { word = "probably after "; col = 0xFFE8A0A0; }
            else { word = "may tie with "; col = 0xFFFFD34D; }
            String range = min == max ? String.valueOf(min) : min + "–" + max;
            sb.append("  ·  ");
            int st = sb.length();
            sb.append(first ? "moves " : "").append(word).append(who);
            first = false;
            sb.setSpan(new ForegroundColorSpan(col), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(' ').append(range);
        }
        if (sb.length() == 0) return;
        sb.insert(0, (fl.trickRoom ? "Trick Room · " : "") + "Speed " + mine);
        TextView t = Views.text(this, "", 12.5f, C_DIM, false);
        t.setText(sb);
        t.setMaxLines(1); // the whole line always shows: the text shrinks to fit
        if (Build.VERSION.SDK_INT >= 26) t.setAutoSizeTextTypeUniformWithConfiguration(9, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(4), 0, dp(4), 0);
        controls.addView(t, Views.full(18, 6));
        if (field.size() > 2) controls.addView(speedOrder(field, fl.trickRoom), Views.full(18, 4));
    }

    /**
     * Under the speed line: everyone on the field in the order they move (for moves of the same priority),
     * first to move on the left. Blue is yours, red is theirs, and the one you are choosing for is underlined.
     * A "?" between two names means their Speed ranges overlap, so that step of the order is not certain.
     */
    private View speedOrder(List<Object[]> field, boolean trickRoom) {
        field.sort((x, y) -> trickRoom ? (Integer) x[4] - (Integer) y[4] : (Integer) y[4] - (Integer) x[4]);
        SpannableStringBuilder sb = new SpannableStringBuilder(trickRoom ? "Order in Trick Room  " : "Order  ");
        final int E = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
        for (int i = 0; i < field.size(); i++) {
            Object[] f = field.get(i);
            int lo = (Integer) f[2], hi = (Integer) f[3], side = (Integer) f[1];
            if (i > 0) {
                Object[] p = field.get(i - 1); // p moves before f: sure only when its whole range is on the right side of f's
                boolean sure = trickRoom ? (Integer) p[3] < lo : (Integer) p[2] > hi;
                int st = sb.length();
                sb.append(sure ? " › " : " ? ");
                if (!sure) { sb.setSpan(new ForegroundColorSpan(0xFFFFD34D), st, sb.length(), E); sb.setSpan(new StyleSpan(Typeface.BOLD), st, sb.length(), E); }
            }
            int st = sb.length();
            sb.append((String) f[0]);
            sb.setSpan(new ForegroundColorSpan(side == 1 ? PsLog.FOE : PsLog.ME), st, sb.length(), E);
            sb.setSpan(new StyleSpan(Typeface.BOLD), st, sb.length(), E);
            if (side == 2) sb.setSpan(new android.text.style.UnderlineSpan(), st, sb.length(), E);
            st = sb.length();
            sb.append('\u00A0').append(lo == hi ? String.valueOf(lo) : lo + "–" + hi);
            sb.setSpan(new android.text.style.RelativeSizeSpan(0.86f), st, sb.length(), E);
        }
        TextView t = Views.text(this, "", 12.5f, C_DIM, false);
        t.setText(sb);
        t.setMaxLines(1); // the whole line always shows: the text shrinks to fit
        if (Build.VERSION.SDK_INT >= 26) t.setAutoSizeTextTypeUniformWithConfiguration(8, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(4), 0, dp(4), 0);
        return t;
    }

    private static boolean isSpread(String t) {
        return t.equals("allAdjacent") || t.equals("allAdjacentFoes");
    }

    /** A bench tile: the icon beside the name (and status) and types · item, then the HP bar and percentage. */
    private View monButton(JSONObject p, String tag, View.OnClickListener l) { return monButton(p, tag, true, l); }

    /** hpRow false leaves the HP line out (team preview, where everything is at full health). */
    private View monButton(JSONObject p, String tag, boolean hpLine, View.OnClickListener l) {
        String species = p.optString("details").split(",")[0];
        String ident = Battle.shown(Battle.identName(p.optString("ident")), species, true);
        Battle.Mon tmp = new Battle.Mon();
        Battle.applyCondition(tmp, p.optString("condition"));

        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setPadding(dp(10), dp(6), dp(10), dp(6));
        b.setBackground(Views.ripple(C_BTN, 10));
        b.setClickable(true);
        b.setOnClickListener(l);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView mi = new ImageView(this);
        mi.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Icons.load(mi, species);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(34), dp(30));
        il.rightMargin = dp(6);
        il.leftMargin = -dp(4);
        top.addView(mi, il);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        top.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView n = Views.text(this, (tag.isEmpty() ? "" : tag + "   ") + ident, 15, Color.WHITE, true);
        n.setSingleLine();
        n.setEllipsize(TextUtils.TruncateAt.END);
        n.setIncludeFontPadding(false);
        head.addView(n, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        if (!tmp.status.isEmpty() && !tmp.fainted)
            head.addView(Views.text(this, tmp.status.toUpperCase(), 11, Battle.statusColor(tmp.status), true));
        col.addView(head);
        Dex.Species sp = Dex.species(species);
        String item = p.optString("item", "");
        if (!item.isEmpty()) item = Dex.itemName(item);
        String sub = (sp != null ? TextUtils.join(" / ", sp.types) : "") + (item.isEmpty() ? "" : " · " + item);
        if (!sub.isEmpty()) {
            TextView t = Views.text(this, sub, 11, C_DIM, false);
            t.setSingleLine();
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setIncludeFontPadding(false);
            col.addView(t, Views.full(-1, 2));
        }
        b.addView(top);
        if (!hpLine) { b.setGravity(Gravity.CENTER_VERTICAL); return b; }
        b.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        LinearLayout hpRow = new LinearLayout(this);
        hpRow.setGravity(Gravity.CENTER_VERTICAL);
        Views.HpBar bar = new Views.HpBar(this);
        bar.set(tmp.frac());
        hpRow.addView(bar, new LinearLayout.LayoutParams(0, dp(5), 1));
        TextView hp = Views.text(this, tmp.fainted ? "Fainted" : Math.round(tmp.frac() * 100) + "%", 11, C_TEXT, true);
        hp.setIncludeFontPadding(false);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hl.leftMargin = dp(8);
        hpRow.addView(hp, hl);
        if (tileExtra != null) {
            TextView in = Views.text(this, tileExtra, 11, tileExtra.startsWith("may") ? 0xFFFF8F8F : C_DIM, false);
            in.setIncludeFontPadding(false);
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            ip.leftMargin = dp(8);
            hpRow.addView(in, ip);
        }
        b.addView(hpRow);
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
        PsLog.arrows(sb, st);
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
        if (battle != null) appendTo(logViewB, new SpannableStringBuilder(sb)); // the compact log gets app notices too
    }

    private void appendLog(CharSequence chunk) { appendTo(logView, chunk); }

    private void appendTo(TextView view, CharSequence chunk) {
        if (view == null) return;
        Editable ed = (Editable) view.getText();
        ed.append(chunk);
        if (ed.length() > 60000) ed.delete(0, ed.length() - 40000);
        view.requestLayout(); // a TextView doesn't always re-measure after an Editable append
        if (logStick) {
            // Pin after the text view has re-measured (it may append from an async callback).
            Runnable pin = () -> { if (logStick) logScroll.scrollTo(0, Math.max(0, logBox.getHeight() - logScroll.getHeight())); };
            logView.post(pin);
            logView.postDelayed(pin, 60);
        }
    }

    private void clearLog() {
        if (logView != null) ((Editable) logView.getText()).clear();
        if (logViewB != null) ((Editable) logViewB.getText()).clear();
    }
}
