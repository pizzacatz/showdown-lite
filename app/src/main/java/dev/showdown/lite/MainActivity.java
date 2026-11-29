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
import java.util.Iterator;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

public final class MainActivity extends Activity implements WebSocket.Listener {
    private static final String DEFAULT_SERVER = "wss://sim3.psim.us/showdown/websocket";
    private static final String[][] FORMATS = {
            {"gen9randombattle", "Random Battle"},
            {"gen8randombattle", "Gen 8 Random Battle"},
            {"gen7randombattle", "Gen 7 Random Battle"},
            {"gen9hackmonscup", "Hackmons Cup"},
    };
    private static final int C_BG = 0xFF0F1115, C_PANEL = 0xFF161A21, C_ACCENT = 0xFF3D7BF0, C_TEXT = 0xFFE6E9EE,
            C_DIM = 0xFF9AA3AE, C_RED = 0xFFD9443F, C_BTN = 0xFF262C36;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService sendQ = Executors.newSingleThreadExecutor();
    private final ExecutorService loginQ = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;

    private WebSocket ws;
    private boolean connected, named, searching, destroyed;
    private String challstr, username = "", pendingSearch;
    private int reconnectDelay = 1000;
    private Battle battle;
    private String lastFormat = FORMATS[0][0];
    private boolean showSwitch, gimmick;
    private JSONObject challengesFrom;

    // views
    private LinearLayout root, home, loginBox, accountRow, formatsBox, battleView, controls;
    private TextView status, topBtn, loginInfo, accountText, fieldInfo;
    private EditText nameIn, passIn, chatIn;
    private Views.MonCard oppCard, myCard;
    private ImageView oppSprite, mySprite;
    private ScrollView logScroll;
    private TextView logView;
    private boolean logStick = true, logTouching;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        connect(); // network first: the socket handshake overlaps with UI construction
        Views.density = getResources().getDisplayMetrics().density;
        prefs = getSharedPreferences("sd", MODE_PRIVATE);
        Sprites.init(this);
        buildUi();
        setContentView(root);
        Dex.loadAsync(this, () -> main.post(this::refresh));
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, () -> moveTaskToBack(true));
        }
        refresh();
    }

    @Override public void onBackPressed() { moveTaskToBack(true); } // keep the socket alive

    @Override protected void onResume() {
        super.onResume();
        if (ws == null || ws.isClosed()) main.post(this::reconnectIfNeeded);
    }

    @Override protected void onDestroy() {
        destroyed = true;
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
        } else if (line.startsWith("|updateuser|")) {
            String[] a = line.substring(12).split("\\|");
            username = stripRank(a[0]);
            named = a.length > 1 && a[1].equals("1");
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
        String fromName = from;
        if (msg.startsWith("/error ")) {
            addLog(msg.substring(7), Battle.K_ERR);
            toast(msg.substring(7));
        } else if (msg.startsWith("/challenge")) {
            if (Login.toId(fromName).equals(Login.toId(username))) return; // our own outgoing challenge
            String fmt = msg.substring(10).trim().split("\\|")[0];
            try {
                if (challengesFrom == null) challengesFrom = new JSONObject();
                if (fmt.isEmpty()) challengesFrom.remove(fromName); else challengesFrom.put(fromName, fmt);
            } catch (Exception ignored) { }
            refresh();
        } else if (msg.startsWith("/raw ") || msg.startsWith("/html ") || msg.startsWith("/text ")) {
            addLog(Battle.stripHtml(msg.substring(msg.indexOf(' ') + 1)), Battle.K_MINOR);
        } else if (!msg.startsWith("/")) {
            addLog("[PM] " + fromName + " → " + to + ": " + msg, Battle.K_CHAT);
        }
    }

    private void onBattleMessage(String room, String[] lines, int start) {
        boolean init = false;
        for (int i = start; i < lines.length && i < start + 3; i++) if (lines[i].startsWith("|init|")) init = true;
        if (battle == null || !battle.room.equals(room)) {
            if (battle != null && !battle.ended && !init) return; // v0: one battle at a time
            if (!init && battle != null) return;
            battle = new Battle(room);
            battle.myName = username;
            showSwitch = false;
            gimmick = false;
            clearLog();
        }
        if (lines.length > start && lines[start].startsWith("|deinit")) {
            battle = null;
            refresh();
            return;
        }
        final SpannableStringBuilder chunk = new SpannableStringBuilder();
        battle.feed(lines, start, (t, k) -> styleLine(chunk, t, k));
        if (chunk.length() > 0) appendLog(chunk);
        refresh();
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
            if (r.sid != null) e.putString("sid", r.sid);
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
        send("|/utm null");
        send("|/search " + fmt);
        searching = true;
        refresh();
    }

    private void choose(String choice) {
        if (battle == null) return;
        send(battle.room + "|/choose " + choice + "|" + battle.rqid);
        battle.waiting = true;
        gimmick = false;
        showSwitch = false;
        refresh();
    }

    private void leaveBattle() {
        if (battle != null) send("|/leave " + battle.room);
        battle = null;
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
        LinearLayout.LayoutParams tb = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32));
        top.addView(topBtn, tb);
        root.addView(top, Views.full(44, 0));

        buildHome();
        buildBattle();
        root.addView(home, Views.full(-1, 0));
        root.addView(battleView, Views.full(-1, 0));

        // --- log / chat (bottom, takes remaining space) ---
        logScroll = new ScrollView(this);
        logScroll.setBackgroundColor(0xFF0B0D10);
        logScroll.setFillViewport(true);
        logView = Views.text(this, "", 13.5f, C_TEXT, false);
        logView.setPadding(dp(12), dp(8), dp(12), dp(8));
        logView.setLineSpacing(dp(2), 1f);
        logView.setTextIsSelectable(false);
        logView.setText("", TextView.BufferType.EDITABLE);
        logScroll.addView(logView);
        // After every layout pass, pin the log to the bottom unless the user scrolled up.
        logScroll.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            int target = Math.max(0, logView.getHeight() - logScroll.getHeight());
            if (logStick && logScroll.getScrollY() != target) logScroll.scrollTo(0, target);
        });
        // Follow new lines unless the user has scrolled up to read history.
        logScroll.setOnScrollChangeListener((v, x, y, ox, oy) -> {
            boolean atBottom = y + logScroll.getHeight() >= logView.getHeight() - dp(24);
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

        LinearLayout chat = new LinearLayout(this);
        chat.setBackgroundColor(C_PANEL);
        chat.setPadding(dp(8), dp(6), dp(8), dp(6));
        chat.setGravity(Gravity.CENTER_VERTICAL);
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
        chat.addView(chatIn, Views.weight(1));
        TextView sendBtn = Views.button(this, "Send", C_BTN, v -> sendChat());
        sendBtn.setMinHeight(dp(40));
        sendBtn.setTextSize(14);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(40));
        sp.leftMargin = dp(6);
        chat.addView(sendBtn, sp);
        root.addView(chat, Views.full(-1, 0));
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
        String saved = prefs.getString("name", "");
        nameIn.setText(saved);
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

        LinearLayout fieldBox = new LinearLayout(this);
        fieldBox.setOrientation(LinearLayout.VERTICAL);
        fieldBox.setPadding(dp(8), dp(6), dp(8), dp(6));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF1B2433, 0xFF1A2B25, 0xFF16261F});
        fieldBox.setBackground(g);

        LinearLayout oppRow = new LinearLayout(this);
        oppRow.setGravity(Gravity.CENTER_VERTICAL);
        oppCard = new Views.MonCard(this, false);
        oppRow.addView(oppCard, wrapWeight());
        oppSprite = sprite();
        oppRow.addView(oppSprite, new LinearLayout.LayoutParams(dp(104), dp(96)));
        fieldBox.addView(oppRow, Views.full(-1, 0));

        LinearLayout myRow = new LinearLayout(this);
        myRow.setGravity(Gravity.CENTER_VERTICAL);
        mySprite = sprite();
        myRow.addView(mySprite, new LinearLayout.LayoutParams(dp(104), dp(96)));
        myCard = new Views.MonCard(this, true);
        myRow.addView(myCard, wrapWeight());
        fieldBox.addView(myRow, Views.full(-1, 2));

        fieldInfo = Views.text(this, "", 11.5f, 0xFFB8C0CC, false);
        fieldInfo.setGravity(Gravity.CENTER);
        fieldBox.addView(fieldInfo, Views.full(-1, 2));
        battleView.addView(fieldBox, Views.full(-1, 0));

        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(dp(8), dp(4), dp(8), dp(6));
        battleView.addView(controls, Views.full(-1, 0));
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

    // ================= rendering =================
    private void refresh() {
        if (root == null) return;
        boolean inBattle = battle != null;
        home.setVisibility(inBattle ? View.GONE : View.VISIBLE);
        battleView.setVisibility(inBattle ? View.VISIBLE : View.GONE);
        refreshStatus();
        if (inBattle) renderBattle(); else renderHome();
    }

    private void refreshStatus() {
        StringBuilder s = new StringBuilder();
        s.append(connected ? "● " : "○ ");
        if (!connected) s.append("Connecting…");
        else s.append(username.isEmpty() ? "Showdown Lite" : username);
        if (battle != null) {
            if (battle.turn > 0) s.append("  ·  Turn ").append(battle.turn);
            if (!battle.foe().name.isEmpty()) s.append("  ·  vs ").append(battle.foe().name);
        } else if (searching) s.append("  ·  Searching…");
        status.setText(s);
        status.setTextColor(connected ? C_TEXT : C_DIM);

        if (battle != null && !battle.ended) {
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
            topBtn.setVisibility(View.GONE);
        }
    }

    private void renderHome() {
        loginBox.setVisibility(named ? View.GONE : View.VISIBLE);
        accountRow.setVisibility(named ? View.VISIBLE : View.GONE);
        accountText.setText("Playing as " + username);
        formatsBox.removeAllViews();
        if (challengesFrom != null) for (Iterator<String> it = challengesFrom.keys(); it.hasNext(); ) {
            String who = it.next(), fmt = challengesFrom.optString(who);
            TextView t = Views.text(this, who + " challenges you · " + fmt, 15, C_TEXT, true);
            formatsBox.addView(t, Views.full(-1, 8));
            LinearLayout row = new LinearLayout(this);
            row.addView(Views.button(this, "Accept", 0xFF2E9E5B, v -> { send("|/utm null"); send("|/accept " + who); }), Views.weight(1));
            LinearLayout.LayoutParams rp = Views.weight(1);
            rp.leftMargin = dp(8);
            row.addView(Views.button(this, "Decline", C_BTN, v -> send("|/reject " + who)), rp);
            formatsBox.addView(row, Views.full(54, 6));
        }
        if (searching) {
            TextView t = Views.text(this, "Searching for an opponent…", 15, C_DIM, false);
            t.setGravity(Gravity.CENTER);
            formatsBox.addView(t, Views.full(-1, 6));
            formatsBox.addView(Views.button(this, "Cancel search", C_RED, v -> {
                send("|/cancelsearch");
                searching = false;
                refresh();
            }), Views.full(60, 10));
            return;
        }
        for (String[] f : FORMATS) {
            TextView b = Views.button(this, f[1], f[0].equals(lastFormat) ? C_ACCENT : C_BTN, v -> search(f[0]));
            b.setMinHeight(dp(58));
            formatsBox.addView(b, Views.full(-1, 8));
        }
        if (!named) {
            TextView hint = Views.text(this, "Tap a format to play instantly as a guest, or log in above.", 12, C_DIM, false);
            hint.setGravity(Gravity.CENTER);
            formatsBox.addView(hint, Views.full(-1, 8));
        }
    }

    private void renderBattle() {
        Battle.Side me = battle.mine(), foe = battle.foe();
        oppCard.bind(foe.active, foe, false);
        myCard.bind(me.active, me, true);
        Sprites.load(oppSprite, foe.active == null ? null : Dex.spriteId(foe.active.species), false);
        Sprites.load(mySprite, me.active == null ? null : Dex.spriteId(me.active.species), true);
        oppSprite.setAlpha(foe.active != null && foe.active.fainted ? 0.2f : 1f);
        mySprite.setAlpha(me.active != null && me.active.fainted ? 0.2f : 1f);

        StringBuilder fi = new StringBuilder();
        if (battle.weather != null) fi.append(battle.weather);
        for (String f : battle.field) fi.append(fi.length() > 0 ? " · " : "").append(f);
        if (!foe.conditions.isEmpty()) fi.append(fi.length() > 0 ? " · " : "").append("Foe: ").append(TextUtils.join(", ", foe.conditions));
        if (!me.conditions.isEmpty()) fi.append(fi.length() > 0 ? " · " : "").append("You: ").append(TextUtils.join(", ", me.conditions));
        fieldInfo.setText(fi);
        fieldInfo.setVisibility(fi.length() == 0 ? View.GONE : View.VISIBLE);
        renderControls();
    }

    private void renderControls() {
        controls.removeAllViews();
        JSONObject req = battle.request;
        if (battle.ended) {
            String w = battle.winner == null ? "Tie!" : (battle.winner.equals(username) ? "You won!" : battle.winner + " won.");
            prompt(w);
            String label = "Play again";
            for (String[] f : FORMATS) if (f[0].equals(lastFormat)) label = "Play again · " + f[1];
            controls.addView(Views.button(this, label, C_ACCENT, v -> { String f = lastFormat; leaveBattle(); search(f); }), Views.full(60, 6));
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
                refresh();
            }), Views.full(54, 6));
            return;
        }
        JSONObject side = req.optJSONObject("side");
        JSONArray mons = side == null ? null : side.optJSONArray("pokemon");
        if (req.optBoolean("teamPreview")) {
            prompt("Choose your lead");
            if (mons != null) for (int i = 0; i < mons.length(); i++) {
                JSONObject p = mons.optJSONObject(i);
                int idx = i + 1;
                controls.addView(monButton(p, true, v -> choose("team " + idx)), Views.full(52, 6));
            }
            return;
        }
        JSONArray fs = req.optJSONArray("forceSwitch");
        boolean force = fs != null && fs.optBoolean(0);
        JSONArray act = req.optJSONArray("active");
        JSONObject a0 = act == null ? null : act.optJSONObject(0);
        if (force || a0 == null) {
            prompt("Choose a Pokémon to send in");
            addSwitches(mons);
            return;
        }
        boolean trapped = a0.optBoolean("trapped");

        // Fight / Switch tabs (full width)
        LinearLayout tabs = new LinearLayout(this);
        int avail = 0;
        if (mons != null) for (int i = 0; i < mons.length(); i++) {
            JSONObject p = mons.optJSONObject(i);
            if (!p.optBoolean("active") && !p.optString("condition").endsWith("fnt")) avail++;
        }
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
        if (gimmickCmd != null) {
            int col = gimmickCmd.equals("terastallize") ? Dex.typeColor(tera) : 0xFF9B59D0;
            TextView gb = Views.button(this, (gimmick ? "✓ " : "") + gimmickLabel, gimmick ? Views.darken(col, 0.8f) : C_PANEL, v -> { gimmick = !gimmick; refresh(); });
            gb.setMinHeight(dp(36));
            gb.setTextSize(15);
            if (!gimmick) gb.setTextColor(col);
            controls.addView(gb, Views.full(36, 6));
        }
        final String gSuffix = gimmick && gimmickCmd != null ? " " + gimmickCmd : "";

        JSONArray moves = a0.optJSONArray("moves");
        if (moves != null) for (int i = 0; i < moves.length(); i++) {
            JSONObject mv = moves.optJSONObject(i);
            int idx = i + 1;
            View b = moveButton(mv, v -> choose("move " + idx + gSuffix));
            controls.addView(b, Views.full(56, 6));
        }
    }

    private void prompt(String s) {
        TextView t = Views.text(this, s, 16, C_TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(10), 0, dp(6));
        controls.addView(t, Views.full(-1, 0));
    }

    private void addSwitches(JSONArray mons) {
        if (mons == null) return;
        for (int i = 0; i < mons.length(); i++) {
            JSONObject p = mons.optJSONObject(i);
            int idx = i + 1;
            if (p.optBoolean("active")) continue; // can't switch to the active mon; save the row
            View b = monButton(p, false, v -> choose("switch " + idx));
            boolean ok = !p.optString("condition").endsWith("fnt");
            Views.enable(b, ok);
            controls.addView(b, Views.full(52, 6));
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
            TextView s = Views.text(this, sub, 12, 0xD9FFFFFF, false);
            s.setPadding(0, dp(3), 0, 0);
            left.addView(s);
        }
        b.addView(left, wrapWeight());

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.END);
        Battle.Side foe = battle.foe();
        if (d != null && d.cat != '-' && foe.active != null) {
            float e = Dex.effectiveness(type, foe.active.types());
            if (e != 1f) {
                String et = e == 0 ? "No effect" : e >= 4 ? "4×" : e >= 2 ? "2×" : e <= 0.25f ? "¼×" : "½×";
                TextView ev = Views.text(this, et, 15, e > 1 ? 0xFF7CFF9B : 0xFFFFB0A8, true);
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

    private View monButton(JSONObject p, boolean preview, View.OnClickListener l) {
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
        TextView n = Views.text(this, ident + (p.optBoolean("active") && !preview ? "  (active)" : ""), 17, Color.WHITE, true);
        left.addView(n);
        Dex.Species sp = Dex.species(species);
        if (sp != null) {
            TextView t = Views.text(this, TextUtils.join(" / ", sp.types), 12, C_DIM, false);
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
        while (f < text.length() && text.charAt(f) == ' ') f++;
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
    }

    private void clearLog() {
        if (logView != null) ((Editable) logView.getText()).clear();
    }
}
