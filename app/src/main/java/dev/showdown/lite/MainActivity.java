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
    static final int C_BG = 0xFF0F1115, C_PANEL = 0xFF161A21, C_ACCENT = 0xFF3D7BF0, C_TEXT = 0xFFE6E9EE,
            C_DIM = 0xFF9AA3AE, C_RED = 0xFFD9443F, C_BTN = 0xFF262C36, C_GREEN = 0xFF2E9E5B;

    final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService sendQ = Executors.newSingleThreadExecutor();
    final ExecutorService loginQ = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    TeamPages teamPages;
    private OptionsPage optionsPage;
    HistoryPages historyPages;
    ReportPages reportPages;
    HomePage homePage;
    TrainCalls trainCalls;
    BattleSheets battleSheets;
    BattleCalc battleCalc;
    BattleControls battleControls;
    ServerMessages serverMessages;
    SignIn signIn;
    Matchmaking matchmaking;

    private WebSocket ws;
    boolean connected, named, searching, destroyed;
    String challstr, username = "", pendingSearch;
    private int reconnectDelay = 1000;
    Battle battle;
    CoachCapture capture; // records the choices of the battle room last joined; kept through a reconnect
    String lastFormat = "";
    JSONObject challengesFrom;
    /** Your outgoing challenge (Showdown allows one at a time): the challenged user's name and the format, or null. */
    String challengeTo, challengeToFmt;

    // per-request choice state (one pick per active slot)
    int pickRqid = Integer.MIN_VALUE;
    final ArrayList<String> picks = new ArrayList<>();
    final ArrayList<Integer> previewOrder = new ArrayList<>();
    int targetMove = -1; // move index waiting for a target, or -1
    boolean showSwitch, gimmick;

    // overlays
    static final int OV_NONE = 0, OV_FORMATS = 1, OV_PICK = 2; // Options, and its Formats page
    private final java.util.Set<String> openSections = new java.util.HashSet<>(); // expanded format categories
    int overlay = OV_NONE;
    private boolean doublesOnly = true;

    // home screens (Showdown Advance's window stack); M_LOG shows the chat/log full height
    static final int M_HOME = 0, M_TEAMS = 1, M_EDIT = 2, M_ACCOUNT = 3, M_CARD = 4, M_LOG = 5, M_REPLAYS = 6, M_SET = 7, M_HISTORY = 8, M_CHALLENGE = 9, M_MORE = 10, M_REPORTS = 11, M_PLANS = 12, M_PLAN = 13;
    static final int REQ_REPLAY_FOLDER = 42, REQ_BACKUP = 43, REQ_RESTORE = 44, REQ_DECK = 45, REQ_FULL_BACKUP = 46, REQ_FULL_RESTORE = 47;
    int homeMode = M_HOME, builtMode = -1;
    private final Trail trail = new Trail(M_HOME); // how you got to homeMode
    private boolean builtNamed;
    private int builtConn;
    LinearLayout homeCol, topBar, editIcons;
    /** The editors' app bar (as in ChampsDex): pinned above the page, so Save is always in reach. */
    LinearLayout pinBar;
    LinearLayout footBar; // a page's floating action bar at the bottom (Teams)
    ScrollView homeScroll;
    Runnable onHomeScroll; // set by a page that adds to itself as it is scrolled
    TextView searchTimer;
    /** The battle timer's countdown above the move buttons (null when not shown), and the warnings already given. */
    TextView timerPill, logToggle;
    private LinearLayout logHead;
    boolean logFull; // the log covers the battle controls ("Full log")
    private int timerWarned = Integer.MAX_VALUE, timerWarnRqid = -1;
    private TextView doneBtn;
    private ImageView overlayBack;
    private LinearLayout navBar, optGroup;
    String searchingFmt;
    long searchStart;

    // views
    LinearLayout root, home, battleView, controls, chatRow;
    private LinearLayout singleField, doubleField, previewField, previewGrid, overlayBox, overlayList, fieldBox;
    android.widget.FrameLayout fieldWrap;
    private TextView skipPill; // over the scene while a turn plays
    LinearLayout sheetOver, movesOver;
    String movesKey = "";
    TextView sheetPill;
    boolean sheetHidden;        // the team sheet over the field was tapped away (for this battle)
    String sheetKey = "", sheetRoom = "";
    Scene scene; // Showdown's animated battle scene (null until warmed / if disabled)
    final List<String> battleRaw = new ArrayList<>(); // current battle's protocol, for replaying into the scene
    private ScrollView overlayScroll;
    private ImageView logBack;
    TextView status, topBtn, loginInfo, fieldInfo, overlayTitle;
    EditText nameIn, passIn, chatIn, overlaySearch;
    private Views.MonCard oppCard, myCard;
    private ImageView oppSprite, mySprite;
    private final Views.MonCard[][] dCards = new Views.MonCard[2][2]; // [0]=foe [1]=mine
    private final ImageView[][] dSprites = new ImageView[2][2];
    private ScrollView logScroll;
    private TextView logView;
    /** The compact log (Options → Compact battle log): the same battle, one line per action. */
    TextView logViewB;
    private LinearLayout logBox;
    CompactLog compact;
    RichLog richLog; // the full log's notes for the battle on screen (targets, HP left, odds…)
    boolean logStick = true, logTouching, resumed;
    final java.util.Set<String> timerRooms = new java.util.HashSet<>();
    int lastNotifiedRqid = -1;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        recordCrashes();
        connect(); // network first: the socket handshake overlaps with UI construction
        CoachStore.init(getApplicationContext(), prefs); // after connect(): it finishes an interrupted restore first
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

    boolean animOn() { return prefs.getBoolean("anim", true); }
    boolean opt(String key, boolean def) { return prefs.getBoolean(key, def); }

    // ---- Study / Train / Event (Options → Mode) ----
    int mode() {
        if (!prefs.contains("mode")) {
            // A phone that already had the app carries on with the numbers one call away (Train); a new install starts plain (Event).
            boolean fresh = true;
            try { android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0); fresh = pi.firstInstallTime == pi.lastUpdateTime; } catch (Exception ignored) { }
            prefs.edit().putInt("mode", fresh ? Train.EVENT : Train.TRAIN).apply();
        }
        return prefs.getInt("mode", Train.TRAIN);
    }
    /** The numbers above the moves are on screen while you choose: Study only. */
    boolean study() { return mode() == Train.STUDY; }
    boolean calcOn() { return opt("calc", true) && study(); }
    void applyMode() { int m = mode(); Battle.fieldNums = 0; Scene.noTips = m == Train.EVENT; }
    /** Event mode can't be left while a battle is being played: that is what makes it Event. */
    boolean modeLocked() { return mode() == Train.EVENT && battle != null && battle.started && !battle.ended; }
    Train train;
    List<Train.Call> calls = new ArrayList<>();
    String callsKey = "";
    int callsSent = Integer.MIN_VALUE;
    final List<String> leadCall = new ArrayList<>();
    String leadRoom = "";
    boolean leadGraded;
    List<Object[]> orderField = new ArrayList<>();
    String deckJson;
    /** Set around one bench tile: what the opposing Pokémon could do to it ("takes ≤62%"). */
    String tileExtra;
    boolean callsOpen;

    /** Re-colour the long-lived menu views after the theme changes; screens rebuild on refresh. */
    void applyTheme(boolean dark) {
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
        teamPages.teamIn.setTextColor(Emerald.TTL);
        teamPages.teamIn.setHintTextColor(Emerald.HINT);
        for (EditText e : new EditText[]{nameIn, passIn, overlaySearch}) {
            e.setBackground(Emerald.field());
            e.setTextColor(Emerald.TTL);
            e.setHintTextColor(Emerald.HINT);
        }
        // A search box that sits on the page (not inside a card) needs a fill the page doesn't have.
        if (Emerald.dark) overlaySearch.setBackground(Views.round(Emerald.BTN, 10));
        int pad = dp(12);
        teamPages.teamIn.setPadding(dp(2), dp(4), dp(2), dp(4));
        for (EditText e : new EditText[]{nameIn, passIn, overlaySearch}) e.setPadding(pad, 0, pad, 0);
        builtMode = -1;
        refresh();
    }

    // ---- updates (Updater: the GitHub "latest" release) ----
    Updater.Info update;
    String updateStatus;
    private long lastUpdateCheck;
    private boolean updating;

    void checkForUpdate(boolean manual) {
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
    View updateWindow() {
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

    String appVersion() {
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return pi.versionName + " (" + Updater.versionCode(pi) + ")";
        } catch (Exception e) { return "?"; }
    }

    void sendSceneOpts() {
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
    String shownName(String name) {
        return opt("streaming", false) && name != null && !name.isEmpty() && Login.toId(name).equals(Login.toId(username)) ? "Trainer" : name;
    }

    /** Create the WebView scene after first paint so it never delays startup. */
    void warmScene() {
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
    void replayScene() {
        if (scene == null || battle == null || !animOn()) return;
        scene.start(battle.room);
        scene.view(battle.me);
        String[] all = battleRaw.toArray(new String[0]);
        scene.feed(battle.room, all, 0, battle.me);
        for (String l : all) if (l.startsWith("|turn|")) { scene.catchUp(); break; }
    }

    private final Runnable skipCheck = this::watchScene;

    /** Shows Skip turn while the scene is animating, and looks again until it has finished. Called whenever the scene gets something to play. */
    void watchScene() {
        main.removeCallbacks(skipCheck);
        if (destroyed || skipPill == null) return;
        if (!resumed || !opt("skipTurn", true) || !sceneLive()) { skipPill.setVisibility(View.GONE); return; }
        scene.call("psBusy()", json -> {
            boolean busy = "true".equals(json) && !destroyed && opt("skipTurn", true) && sceneLive();
            skipPill.setVisibility(busy ? View.VISIBLE : View.GONE);
            main.removeCallbacks(skipCheck);
            if (busy) main.postDelayed(skipCheck, 250);
        });
    }

    private boolean sceneLive() { return scene != null && !scene.failed() && animOn() && battle != null && scene.isFor(battle.room); }

    //noinspection GestureBackNavigation -- Android 13+ gets back through the OnBackInvokedCallback set in onCreate; this is for older ones
    @Override public void onBackPressed() { onBack(); }

    /**
     * One step back. In a battle: close the full log, then the target picker or the Switch tab; once it is over,
     * the main menu (as Back to menu does). A live battle is never left this way: the app goes to the background.
     */
    private void onBack() {
        if (overlay != OV_NONE) { closeOverlay(); return; }
        if (battle != null) {
            if (logFull) { logFull = false; refresh(); return; }
            if (battle.ended) { leaveBattle(); return; }
            if (targetMove >= 0) { targetMove = -1; refresh(); return; }
            if (showSwitch) { showSwitch = false; refresh(); return; }
        } else if (homeMode != M_HOME) {
            if (homeMode == M_REPORTS && reportPages.undo() || homeMode == M_HISTORY && historyPages.undo()) return;
            int parent = homeMode == M_SET ? M_EDIT : homeMode == M_EDIT ? M_TEAMS : homeMode == M_REPLAYS ? M_HISTORY : homeMode == M_PLANS ? M_REPORTS : homeMode == M_PLAN ? M_PLANS : homeMode == M_CARD || homeMode == M_ACCOUNT || homeMode == M_LOG ? M_MORE : M_HOME;
            goBack(trail.back(homeMode, parent));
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
        if (capture != null) capture.interrupt();
        if (battle == null && (homeMode == M_EDIT || homeMode == M_SET)) teamPages.autosaveTeam(false); // leaving the app mid-edit
        if (scene != null) scene.onPause();
        syncService(); // still allowed to start it here, just before the app goes to the background
    }

    /** Options → Background battles: run BattleService while searching or in a battle of yours. */
    void syncService() {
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
        CoachStore.retry(); // what couldn't be sent before; also runs when the app is opened
        applyMode(); // the replay viewer turns tooltips back on for itself
        if (historyPages.replayOf != null) {
            if (historyPages.replayOf.stars != historyPages.replayStars) { builtMode = -1; refresh(); }
            historyPages.replayOf = null;
        }
        Notify.clear(this);
        showSystemBars();
        if (scene != null) { scene.onResume(); scene.catchUp(); watchScene(); }
        if (ws == null || ws.isClosed()) main.post(this::reconnectIfNeeded);
        if (opt("autoUpdate", true) && !updating && System.currentTimeMillis() - lastUpdateCheck > 3600_000L) checkForUpdate(false);
    }

    private Runnable onHistory; // what this screen gave History.onLoaded, if anything

    @Override protected void onDestroy() {
        destroyed = true;
        if (History.onLoaded == onHistory) History.onLoaded = null; // nothing static may keep this screen after it is closed
        PsLog.forget(battle);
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
        if (teamPages == null) teamPages = new TeamPages(this, prefs);
        if (optionsPage == null) optionsPage = new OptionsPage(this, prefs);
        if (historyPages == null) historyPages = new HistoryPages(this, prefs);
        if (reportPages == null) reportPages = new ReportPages(this, prefs);
        if (homePage == null) homePage = new HomePage(this, prefs);
        if (trainCalls == null) trainCalls = new TrainCalls(this, prefs);
        if (battleSheets == null) battleSheets = new BattleSheets(this, prefs);
        if (battleCalc == null) battleCalc = new BattleCalc(this, prefs);
        if (battleControls == null) battleControls = new BattleControls(this, prefs);
        if (serverMessages == null) serverMessages = new ServerMessages(this, prefs);
        if (signIn == null) signIn = new SignIn(this, prefs);
        if (matchmaking == null) matchmaking = new Matchmaking(this, prefs);
        // Home's team record comes from a summary until the battles are read; redraw if they were read after it was drawn.
        if (!History.loaded()) History.onLoaded = onHistory = () -> main.post(() -> { if (!destroyed && battle == null && (homeMode == M_HOME || homeMode == M_TEAMS)) { builtMode = -1; refresh(); } });
        Backup.recover(getFilesDir(), prefs.getString(Backup.TOKEN_PREF, "")); // a restore the app did not live to finish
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
    boolean relogin; // the connection was lost while logged in: getting that login back is still being tried
    int reloginTries, reloginRounds; // logins retried after "name taken": on this connection, and connections made for it (see |nametaken|)
    private long lostAt;
    private String lostWhy = "";
    private boolean lostHidden;

    @Override public void onOpen() {
        main.post(() -> {
            connected = true;
            serverMessages.connectedAt = System.currentTimeMillis();
            serverMessages.roomsSeen.clear();
            serverMessages.roomsAsked.clear();
            reconnectDelay = 1000;
            connFails = 0;
            reloginTries = 0;
            if (lostAt > 0 && battle != null && !battle.ended) {
                // Said out loud: a lost connection costs timer time, and the other player is told you disconnected.
                long sec = Math.max(1, Math.round((serverMessages.connectedAt - lostAt) / 1000.0));
                notice("Reconnected after " + sec + " s. The connection was lost" + (lostHidden ? " while the app was in the background" : "")
                        + (lostWhy.isEmpty() ? "." : " (" + lostWhy + ")."));
            }
            lostAt = 0;
            refreshStatus();
        });
    }

    @Override public void onMessage(String text) { main.post(() -> serverMessages.handleMessage(text)); }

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
        if (capture != null) capture.interrupt();
        if (connected && named && battle != null && !battle.ended && lostAt == 0) { // named: not a connection made only to log in again
            lostAt = System.currentTimeMillis();
            lostWhy = reason == null ? "" : reason;
            lostHidden = !resumed;
        }
        if (named) relogin = true;
        connected = false;
        challstr = null;
        named = false;
        signIn.trnPending = false;
        searching = false;
        searchingFmt = null;
        refresh();
    }

    /** Drops a connection known to be dead and makes a new one at once, without waiting for the phone to give up on it. */
    void reconnectNow(String reason) {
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

    void send(String msg) { send(msg, null); }

    /** failed (may be null) runs on the main thread when the message could not be sent. */
    void send(String msg, Runnable failed) {
        WebSocket w = ws;
        sendQ.execute(() -> {
            long now = System.currentTimeMillis(), wait = sendAt - now - 3 * 600;
            if (wait > 0) { try { Thread.sleep(Math.min(wait, 6000)); } catch (InterruptedException ignored) { } now = System.currentTimeMillis(); }
            sendAt = Math.max(now, sendAt) + 600;
            try {
                if (w == null) throw new IOException("Not connected");
                w.send(msg);
            } catch (IOException | RuntimeException e) { main.post(() -> { if (failed != null) failed.run(); notice("Not connected yet. The dot turns green when it is."); }); }
        });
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

    void sendChoice(String choice) {
        if (battle == null) return;
        noteChoice(choice);
        final CoachCapture cap = capture;
        final CoachCapture.Attempt sent = cap == null ? null : cap.submit(battle, choice, mode(), Focus.text(prefs), Focus.key(prefs));
        send(battle.room + "|/choose " + choice + "|" + battle.rqid, sent == null ? null : () -> cap.unsent(sent));
        battle.waiting = true;
        refresh();
    }

    void leaveBattle() {
        if (battle != null && !battle.ended && battle.request != null) CoachStore.changed(battle.room); // left before its end: what was played still counts
        if (battle != null) send("|/leave " + battle.room);
        if (battle != null && battle.bestOfRoom != null && serverMessages.setOver(battle)) send("|/leave " + battle.bestOfRoom);
        battle = null;
        homeMode = M_HOME;
        trail.clear();
        if (scene != null) scene.stop();
        watchScene();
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

    void hideKeyboard() {
        View f = getCurrentFocus();
        if (f != null) {
            ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(f.getWindowToken(), 0);
            f.clearFocus();
        }
    }

    void toast(String s) {
        if (battle == null) notice(s); else Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    /** Notices (errors, PMs, search cancelled) show as a toast; repeats within a few seconds are dropped. */
    private String lastNotice;
    private long lastNoticeAt;

    void notice(String s) {
        if (s == null || s.trim().isEmpty()) return;
        long now = System.currentTimeMillis();
        if (s.equals(lastNotice) && now - lastNoticeAt < 4000) return;
        lastNotice = s;
        lastNoticeAt = now;
        Toast.makeText(this, s, s.length() > 60 ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
    }

    /** Writes the finished battle as a Showdown replay file (off the main thread). */
    void saveReplay(Battle b, String name) {
        String html = ReplayFiles.html(b, new ArrayList<>(battleRaw));
        new Thread(() -> {
            String err = null; // saved quietly; only a failure is worth a message
            try { ReplayFiles.save(this, prefs, name, html); }
            catch (Exception e) { err = "Couldn't save the replay: " + e.getMessage(); }
            String m = err;
            main.post(() -> { if (m != null) notice(m); if (homeMode == M_REPLAYS) { builtMode = -1; refresh(); } });
        }, "replay-save").start();
    }

    /** Watch replay on the end screen: this battle from its own log, so it needs no saved or uploaded replay. */
    void watchReplay() {
        Battle b = battle;
        if (b == null) return;
        String html = ReplayFiles.html(b, new ArrayList<>(battleRaw));
        History.E e = b.request == null ? null : History.find(prefs, b.room);
        new Thread(() -> {
            java.io.File f = new java.io.File(getCacheDir(), "last-battle.html"); // one file, written over each time
            String err = null;
            try (java.io.OutputStream o = new java.io.FileOutputStream(f)) { o.write(html.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
            catch (Exception x) { err = "Couldn't open the replay: " + x.getMessage(); }
            String m = err;
            main.post(() -> {
                if (destroyed || battle != b) return;
                if (m != null) notice(m); else historyPages.openReplay(android.net.Uri.fromFile(f), e);
            });
        }, "watch-replay").start();
    }

    void pickReplayFolder() {
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION | android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | android.content.Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { startActivityForResult(i, REQ_REPLAY_FOLDER); }
        catch (Exception e) { notice("No folder picker on this phone."); }
    }

    @Override protected void onActivityResult(int req, int res, android.content.Intent data) {
        super.onActivityResult(req, res, data);
        if ((req == REQ_BACKUP || req == REQ_RESTORE) && res == RESULT_OK && data != null && data.getData() != null) {
            if (req == REQ_BACKUP) teamPages.writeBackup(data.getData()); else teamPages.readBackup(data.getData());
            return;
        }
        if ((req == REQ_FULL_BACKUP || req == REQ_FULL_RESTORE) && res == RESULT_OK && data != null && data.getData() != null) {
            if (req == REQ_FULL_BACKUP) optionsPage.writeFullBackup(data.getData()); else optionsPage.readFullBackup(data.getData());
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

    void fetchRatings() {
        if (!named || !DEFAULT_SERVER.equals(prefs.getString("server", DEFAULT_SERVER))) return;
        String me = Login.toId(username);
        Ratings.fetch(me, () -> {
            if (History.fillElo(prefs, me) && homeMode == M_HISTORY) builtMode = -1;
            refresh();
        });
    }

    /** Adds the battle that just ended to the match history (Account → Match history). */
    void recordHistory(Battle b, String replayName) {
        History.E e = new History.E();
        e.time = System.currentTimeMillis();
        e.room = b.room;
        e.format = b.formatId();
        e.formatName = b.format.isEmpty() ? "" : b.format.replaceFirst("^\\[Gen 9\\] ", "");
        e.opp = b.foe().name;
        // Won or lost goes by your side of the battle: the name the app is signed in under can be a guest name for a
        // moment after a reconnect. The team is the one that was sent for this battle, not the one in use by now.
        String myName = b.me != null && !b.mine().name.isEmpty() ? b.mine().name : username;
        e.result = b.winner == null ? 'T' : Login.toId(b.winner).equals(Login.toId(myName)) ? 'W' : 'L';
        Teams.T sent = Teams.sent(prefs);
        Teams.T t = !Formats.needsTeam(e.format) ? null : sent != null ? sent : Teams.current(prefs);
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
            if (serverMessages.setOver(b)) {
                String sw;
                if (serverMessages.boEnded.containsKey(b.bestOfRoom)) sw = serverMessages.boEnded.get(b.bestOfRoom);
                else { int[] w = b.wins(); sw = w[0] == w[1] ? "" : w[0] > w[1] ? b.p1.name : b.p2.name; }
                e.setWon = sw.isEmpty() ? 'T' : Login.toId(sw).equals(Login.toId(myName)) ? 'W' : 'L';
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
        if (named && (b.rated || (b.isBestOf() && serverMessages.setOver(b)))) e.gamesBefore = r == null ? 0 : r.w + r.l;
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

    /** The turn's countdown, in the battle header (amber from 30 seconds, red from 10). Hidden when there is no timer. */
    private void updateTimerPill() {
        if (timerPill == null) return;
        Battle b = battle;
        int left = b == null || overlay != OV_NONE ? -1 : b.timeLeft();
        timerPill.setVisibility(left >= 0 ? View.VISIBLE : View.GONE);
        if (left < 0) return;
        timerPill.setText(timerText(left));
        // quiet with time in hand, amber from 30 seconds, red for the last 10
        timerPill.setTextColor(left <= 10 ? 0xFFFF8A80 : left <= 30 ? 0xFFF0B03C : C_TEXT);
        timerPill.setBackground(Views.round(left <= 10 ? 0xFF4A1F1D : left <= 30 ? 0xFF3D3115 : C_BTN, Views.R_ROUND));
    }

    @SuppressWarnings("deprecation")
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        Views.tapTouch(getWindow().getDecorView(), ev);
        return super.dispatchTouchEvent(ev);
    }

    void buzz(long[] pattern) {
        try {
            android.os.Vibrator v = (android.os.Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(android.os.VibrationEffect.createWaveform(pattern, -1));
            else v.vibrate(pattern, -1);
        } catch (Exception ignored) { }
    }

    String elapsed() {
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
        logBack.setOnClickListener(v -> onBack());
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
        timerPill.setBackground(Views.round(C_BTN, Views.R_ROUND));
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
        topBtn.setBackground(Views.ripple(C_RED, Views.R_SMALL));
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
        //noinspection ClickableViewAccessibility -- only notes that a finger is on the log (it stops following the newest line); it handles nothing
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
        logToggle.setBackground(Views.ripple(C_PANEL, Views.R_SMALL));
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
        TextView sendBtn = Views.smallButton(this, "Send", C_BTN, v -> sendChat());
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
        // Tells the phone's password manager which box is which, so it can fill them and offer to save them.
        nameIn.setAutofillHints(View.AUTOFILL_HINT_USERNAME);
        passIn.setAutofillHints(View.AUTOFILL_HINT_PASSWORD);
        nameIn.setText(prefs.getString("name", ""));
        loginInfo = Views.text(this, "", 13, Emerald.ERR, false);
    }

    EditText field(String hint, boolean password) {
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
        skipPill = Views.text(this, "Skip turn", 12, C_TEXT, true);
        skipPill.setGravity(Gravity.CENTER);
        skipPill.setSingleLine();
        skipPill.setBackground(Views.ripple(0xD90F1115, Views.R_SMALL));
        skipPill.setVisibility(View.GONE);
        skipPill.setOnClickListener(v -> {
            skipPill.setVisibility(View.GONE);
            if (scene != null) scene.catchUp();
            watchScene();
        });
        android.widget.FrameLayout.LayoutParams kl = new android.widget.FrameLayout.LayoutParams(dp(58), dp(36), Gravity.BOTTOM | Gravity.END); // fits the strip under their team icons, clear of the messages
        kl.bottomMargin = dp(6);
        kl.rightMargin = dp(3);
        fieldWrap.addView(skipPill, kl);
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
        sheetPill.setGravity(Gravity.CENTER);
        sheetPill.setPadding(dp(11), 0, dp(11), 0);
        sheetPill.setBackground(Views.ripple(0xD90F1115, Views.R_SMALL));
        sheetPill.setVisibility(View.GONE);
        sheetPill.setOnClickListener(v -> { sheetHidden = false; refresh(); });
        android.widget.FrameLayout.LayoutParams pl = new android.widget.FrameLayout.LayoutParams(-2, dp(36), Gravity.TOP | Gravity.END);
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

        teamPages.makeInput();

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
    void openFormats() {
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

    void closeOverlay() {
        if (overlay == OV_PICK) { hideKeyboard(); openFormats(); return; } // Done/back: up to Options
        overlay = OV_NONE;
        logStick = true;
        hideKeyboard();
        refresh();
    }

    void renderFormatList() {
        overlayList.removeAllViews();
        optGroup = null;
        List<String> sel = Formats.home(prefs);

        if (overlay != OV_PICK) {
            trainCalls.renderModeOptions();
            sectionHeader("Home screen");
            addOpt(optionRow("Formats", sel.size() + " on home ›", null, v -> openFormatPicker()));
            switchRow("Today's focus (one thing to work on, also shown at team preview, in Reports and when you review a battle)", "focusOn", false, false, null);
            optionsPage.renderOptions();
            optionsPage.versionFooter();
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

    /** A switch for a yes/no setting. invert: the stored flag means the opposite (Showdown's "ignore…" options). */
    void switchRow(String label, String key, boolean def, boolean invert, Runnable after) {
        addOpt(optionRow(label, null, opt(key, def) ^ invert, x -> {
            prefs.edit().putBoolean(key, !opt(key, def)).apply();
            if (after != null) after.run();
            renderFormatList();
            refresh();
        }));
    }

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
    void addOpt(View row) {
        if (optGroup == null) { overlayList.addView(row, Views.full(-1, 6)); return; }
        addRow(optGroup, row);
    }

    /**
     * A settings row: label on the left; a value (or a switch, when on != null) on the right. A label
     * written "Title (explanation)" shows the explanation as a smaller second line.
     */
    View optionRow(String label, String value, Boolean on, View.OnClickListener l) {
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

    void sectionHeader(String s) {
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

    /** The one main action on a page: filled blue in both themes. */
    TextView primaryButton(String label, View.OnClickListener l) {
        TextView b = Views.text(this, label, 15, 0xFFFFFFFF, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Views.ripple(Emerald.dark ? Emerald.ACCENT : Emerald.VAL, Views.R_LARGE));
        b.setClickable(true);
        b.setOnClickListener(l);
        return b;
    }

    /** A one-line window that acts as a button. */
    TextView winButton(String label, View.OnClickListener l) {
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
    void refresh() {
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
            topBtn.setBackground(Views.ripple(C_BTN, Views.R_SMALL));
            topBtn.setOnClickListener(v -> battleMenu());
        } else if (battle != null) {
            // After the battle the same menu stays, with Leave in it (the end screen has Back to menu as well)
            topBtn.setVisibility(View.VISIBLE);
            topBtn.setText("⋮");
            topBtn.setContentDescription("Battle menu");
            topBtn.setBackground(Views.ripple(C_BTN, Views.R_SMALL));
            topBtn.setOnClickListener(v -> battleMenu());
        } else {
            topBtn.setVisibility(View.VISIBLE);
            topBtn.setText("Options");
            topBtn.setBackground(Views.ripple(C_BTN, Views.R_SMALL));
            topBtn.setOnClickListener(v -> openFormats());
        }
    }

    /** The ⋮ menu of a battle. During it: options, their moves, damage calcs, their sheet, forfeit. After it: Leave takes Forfeit's place. */
    private void battleMenu() {
        Battle b = battle;
        if (b == null) return;
        LinearLayout sheet = battleSheets.sheetList(b.foe(), true);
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
            else if (it.startsWith("Mode: ")) trainCalls.pickMode();
            else if (it.startsWith("Star turn") || it.startsWith("Unstar turn")) trainCalls.starTurn();
            else if (it.equals("Add a note")) trainCalls.noteTurn();
            else if (it.equals("What is known")) trainCalls.showKnown();
            else if (it.endsWith("their moves")) { prefs.edit().putBoolean("theirMoves", !movesOn).apply(); refresh(); }
            else if (it.equals("Damage calcs")) battleSheets.showEndCalcs();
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
    void go(int mode) {
        hideKeyboard();
        boolean editing = homeMode == M_EDIT || homeMode == M_SET;
        if (editing && mode != M_EDIT && mode != M_SET) teamPages.autosaveTeam(true);
        trail.move(homeMode, mode, homeMode != M_SET && homeMode != M_PLAN && (homeMode != M_EDIT || mode == M_SET));
        scrolledTo.put(homeMode, homeScroll.getScrollY());
        if (mode == M_REPORTS && homeMode != M_REPORTS && !returning) reportPages.steps.clear(); // opened anew: Back leaves it
        if (mode == M_HISTORY && homeMode != M_HISTORY && !returning) historyPages.steps.clear();
        homeMode = mode;
        refresh();
        homeScroll.scrollTo(0, 0);
    }

    /** How far down each menu screen was when it was left. */
    private final android.util.SparseIntArray scrolledTo = new android.util.SparseIntArray();

    boolean returning; // the page being built is one Back returns to

    /** Return to a screen where it was left, not at its top. */
    void goBack(int mode) {
        int y = scrolledTo.get(mode);
        returning = true;
        go(mode);
        returning = false;
        scrollBack(mode, y);
    }

    /** Scroll a page that was just drawn to y. */
    void scrollBack(int mode, int y) {
        homeScroll.scrollTo(0, 0);
        if (y > 0) homeScroll.post(() -> scrollBack(mode, y, 60));
    }

    /** The new page has to be laid out before it can scroll. */
    private void scrollBack(int mode, int y, int tries) {
        if (destroyed || battle != null || homeMode != mode || homeScroll.getScrollY() != 0) return;
        if (!homeScroll.isLayoutRequested()) homeScroll.scrollTo(0, y); // stops at the page's end
        else if (tries > 0) homeScroll.postDelayed(() -> scrollBack(mode, y, tries - 1), 16);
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

    int dotColor() {
        return !connected ? Emerald.DOT_RED : named ? Emerald.DOT_GREEN : Emerald.DOT_GRAY;
    }

    String statusLine() {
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
                case M_TEAMS: teamPages.buildTeams(); break;
                case M_EDIT: teamPages.buildTeamEdit(); break;
                case M_SET: teamPages.buildSetEdit(); break;
                case M_ACCOUNT: buildAccount(); break;
                case M_CARD: buildCard(); break;
                case M_REPLAYS: historyPages.buildReplays(); break;
                case M_HISTORY: historyPages.buildHistory(); break;
                case M_CHALLENGE: matchmaking.buildChallenge(); break;
                case M_MORE: buildMore(); break;
                case M_REPORTS: reportPages.buildReports(); break;
                case M_PLANS: reportPages.buildPlans(); break;
                case M_PLAN: reportPages.buildPlan(); break;
                default: homePage.buildMenu();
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
    LinearLayout groupCard() {
        LinearLayout g = new LinearLayout(this);
        g.setOrientation(LinearLayout.VERTICAL);
        g.setBackground(Emerald.window(Emerald.WIN)); // lists of things to open sit on the darker card, like the team and history cards
        if (!Emerald.dark) g.setPadding(dp(6), dp(6), dp(6), dp(6)); // inside the light theme's frame
        return g;
    }

    void addRow(LinearLayout group, View row) {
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
    LinearLayout listRow(String title, String sub, String value, View.OnClickListener l) {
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
        addRow(g, listRow("Training scorecard", "", Train.NAMES[mode()] + " mode", v -> trainCalls.showScorecard()));
        addWin(g, 10);
        TextView ver = Emerald.dim(this, "Showdown Lite " + appVersion(), 12.5f);
        ver.setPadding(dp(4), 0, 0, 0);
        homeCol.addView(ver, Views.full(-1, 14));
    }

    void addWin(View v, int topMarginDp) {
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
    LinearLayout iconRow(List<Team.Set> sets, int count) {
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


    /** The page title window, with the search chip while a search is running. */
    void pageHeader(String title, String value) { pageHeader(title, value, null); }

    /**
     * The page title: plain text on the background, the same on every page. Pages you go into (editors,
     * Account, Replays…) pin it above the scrolling page with a back arrow; extra goes at its right end.
     */
    void pageHeader(String title, String value, View extra) {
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
    void alignTop() {
        if (homeCol.getChildCount() > 0 && homeCol.getChildAt(0).getLayoutParams() instanceof LinearLayout.LayoutParams)
            ((LinearLayout.LayoutParams) homeCol.getChildAt(0).getLayoutParams()).topMargin = 0;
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

    /** A collapsible section header ("▸ Type coverage"); open/closed is remembered under key. */
    View section(String label, String key, View body, boolean def) {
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
            body.setVisibility(open && (!"teCov".equals(key) || Coverage.of(Team.parse(teamPages.teamIn.getText().toString())).members > 0) ? View.VISIBLE : View.GONE);
        };
        h.setOnClickListener(v -> { prefs.edit().putBoolean(key, !prefs.getBoolean(key, def)).apply(); apply.run(); });
        h.post(apply);
        return h;
    }

    private void buildAccount() {
        pageHeader(named ? "Account" : "Sign in", "");
        if (!connected) addWin(connCard(), 4);
        LinearLayout w = Emerald.win(this);
        if (named) {
            w.addView(Emerald.label(this, "Signed in as"));
            TextView who = Emerald.value(this, shownName(username), 20);
            who.setOnLongClickListener(v -> { signIn.checkBotLabel(); return true; }); // hidden: is this account labelled a bot?
            w.addView(who, Views.full(-1, 6));
            TextView change = winButton("Change name", v -> {
                prefs.edit().remove("sid").apply();
                named = false;
                signIn.rememberedOk = false;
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
            w.addView(primaryButton("Sign in", v -> signIn.onLoginClicked()), Views.full(48, 10));
        }
        addWin(w, connected ? 4 : 12);
    }




    void openUrl(String url) {
        try { startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))); }
        catch (Exception ex) { notice("No browser to open " + url); }
    }

    private void buildCard() {
        pageHeader("Trainer card", "");
        LinearLayout w = Emerald.win(this);
        w.addView(Emerald.label(this, "Name"));
        String shown = signIn.homeName();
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

    static LinearLayout.LayoutParams textWeight() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.weight = 1;
        p.gravity = Gravity.CENTER_VERTICAL;
        return p;
    }

    private void renderBattle() {
        Battle.Side me = battle.mine(), foe = battle.foe();
        boolean dbl = battle.activeCount > 1;
        boolean preview = !battle.ended && battle.request != null && battle.request.optBoolean("teamPreview") && !foe.preview.isEmpty();
        battleSheets.renderSheetOverlay(preview ? foe : null);
        battleSheets.renderMovesOverlay(!preview && !battle.ended && battle.request != null && opt("theirMoves", false) && study());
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
        if (anim) { fieldInfo.setVisibility(View.GONE); battleControls.renderControls(); return; }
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
        battleControls.renderControls();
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
            if (!ff.isEmpty() && Login.toId(sp.replaceFirst("-\\*$", "")).equals(ff)) cellBg.setStroke(dp(1.5f), ReportPages.C_FOCUS); // the Pokémon your focus names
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
                    c.setBackground(Views.round(Views.darken(Dex.typeColor(t), 0.75f), Views.R_TAG));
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

    /** After choosing: what was sent for each Pokémon, while waiting for the opponent. */
    /** The format of a pending challenge from this user, or null. */
    String challengeFrom(String user) {
        if (challengesFrom == null || user == null) return null;
        String id = Login.toId(user);
        for (Iterator<String> it = challengesFrom.keys(); it.hasNext(); ) {
            String k = it.next();
            if (Login.toId(k).equals(id)) return challengesFrom.optString(k);
        }
        return null;
    }

    // ================= log =================
    void styleLine(SpannableStringBuilder sb, String text, int kind) {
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

    void addLog(String text, int kind) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        styleLine(sb, text, kind);
        appendLog(sb);
        if (battle != null) appendTo(logViewB, new SpannableStringBuilder(sb)); // the compact log gets app notices too
    }

    void appendLog(CharSequence chunk) { appendTo(logView, chunk); }

    void appendTo(TextView view, CharSequence chunk) {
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

    void clearLog() {
        if (logView != null) ((Editable) logView.getText()).clear();
        if (logViewB != null) ((Editable) logViewB.getText()).clear();
    }
}
