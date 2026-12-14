package dev.showdown.lite;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Showdown's own animated battle scene (the MIT-licensed battle engine from the web client),
 * hosted in a WebView sized to the 640x360 scene's aspect ratio. Battle protocol lines are
 * forwarded from the socket; all choice UI stays native.
 *
 * The page is created after the home screen is up (warm()), so it never slows app start and the
 * client's scripts are in the HTTP cache by the time a battle begins.
 */
@SuppressLint("ViewConstructor")
final class Scene extends WebView {
    /** Event mode: holding a Pokémon (or tapping its name in the log) shows nothing. */
    static volatile boolean noTips;

    interface Failure { void onFail(); }

    private boolean ready, failed;
    boolean parked; // sitting 1px in the root while warming
    /** Calls made before the page is ready: a String is plain JS; a TextReq also wants its result. */
    private final List<Object> pending = new ArrayList<>();

    interface TextResult { void onText(String json); }
    private static final class TextReq {
        final String code; final TextResult cb;
        TextReq(String code, TextResult cb) { this.code = code; this.cb = cb; }
    }
    private String startedRoom, viewpoint;
    private final Failure failure;
    private Tip tip;

    @SuppressLint("SetJavaScriptEnabled")
    Scene(Context ctx, Failure failure) {
        super(ctx);
        this.failure = failure;
        setBackgroundColor(Color.parseColor("#16202c"));
        setVerticalScrollBarEnabled(false);
        setFocusable(false);
        setFocusableInTouchMode(false);
        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        WebSettings s = getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT); // client files are served with an 8-day max-age
        setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView v, String url) {
                evaluateJavascript("window.psReady", r -> {
                    if ("true".equals(r)) {
                        ready = true;
                        flush();
                    } else fail();
                });
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return true; // the scene never navigates
            }
        });
        // The scene takes no taps or scrolls; a long press shows the web client's hover tooltip
        // for what's under the finger (Pokémon, the team icons at the sides, the turn counter).
        android.view.GestureDetector gd = new android.view.GestureDetector(ctx, new android.view.GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(android.view.MotionEvent e) {
                if (tip != null) tip.dismiss();
                return true;
            }
            @Override public void onLongPress(android.view.MotionEvent e) { tipAt(e.getX(), e.getY()); }
        });
        //noinspection ClickableViewAccessibility -- a long press shows the tooltip for what is under the finger; the scene has no click
        setOnTouchListener((v, e) -> { gd.onTouchEvent(e); return true; });
    }

    void warm() {
        try (InputStream in = getContext().getAssets().open("scene.html")) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            loadDataWithBaseURL("https://play.pokemonshowdown.com/", bo.toString("UTF-8"),
                    "text/html", "UTF-8", null);
        } catch (Exception e) {
            fail();
        }
    }

    boolean failed() { return failed; }

    private void fail() {
        failed = true;
        for (Object o : pending) if (o instanceof TextReq) ((TextReq) o).cb.onText(null);
        pending.clear();
        if (failure != null) failure.onFail();
    }

    /** Start a fresh scene for a room (idempotent per room). */
    void start(String room) {
        if (room.equals(startedRoom)) return;
        startedRoom = room;
        viewpoint = null;
        js("psStart(" + org.json.JSONObject.quote(room) + ")");
    }

    boolean isFor(String room) { return room.equals(startedRoom); }

    /** Skip queued animations straight to the latest state (after backgrounding or a mid-battle join). */
    void catchUp() { if (startedRoom != null) js("psCatchUp()"); }

    void view(String side) {
        if (side == null || side.equals(viewpoint)) return;
        viewpoint = side;
        js("psView(" + org.json.JSONObject.quote(side) + ")");
    }

    /** Forward one socket chunk. |split| groups are resolved to our side's exact line. */
    void feed(String room, String[] lines, int start, String me) {
        if (!room.equals(startedRoom)) return;
        JSONArray out = new JSONArray();
        for (int i = start; i < lines.length; i++) {
            String l = lines[i];
            if (l.startsWith("|split|")) {
                boolean ours = me != null && l.substring(7).equals(me);
                if (i + 2 < lines.length) out.put(ours ? lines[i + 1] : lines[i + 2]);
                i += 2;
                continue;
            }
            if (l.startsWith("|request|")) { request(l.substring(9)); continue; }
            if (l.startsWith("|init|") || l.startsWith("|title|")
                    || l.startsWith("|deinit") || l.startsWith("|noinit|") || l.isEmpty()) continue;
            out.put(l);
        }
        if (out.length() > 0) js("psAdd(" + out + ")");
    }

    void stop() { startedRoom = null; viewpoint = null; quiet(); }

    /** Stops the music and any sound still playing; the next battle's start turns them back on. */
    void quiet() { js("psQuiet()"); }

    /** Options for the page (speed, volumes, hiding nicknames/chat, streaming). */
    void opts(org.json.JSONObject o) { js("psOpts(" + o + ")"); }

    /** Forget the text parser's battle state (new battle). Queued in order with text(). */
    void textReset() { js("psTextReset()"); }

    /**
     * Turn protocol lines into Showdown's exact log text with its own BattleTextParser.
     * The callback gets a JSON array of entries, or null if the page can't do it (then use the fallback).
     */
    void text(List<String> lines, String me, TextResult cb) {
        if (failed) { cb.onText(null); return; }
        String code = "JSON.stringify(psText(" + new JSONArray(lines) + "," + (me == null ? "null" : org.json.JSONObject.quote(me)) + "))";
        if (!ready) { pending.add(new TextReq(code, cb)); return; }
        evalText(code, cb);
    }

    /** Replay mode: the whole log queued at once, seen from a side (ReplayActivity). */
    void replay(String id, List<String> lines, String view) {
        startedRoom = id;
        js("psReplay(" + org.json.JSONObject.quote(id) + "," + new JSONArray(lines) + "," + org.json.JSONObject.quote(view) + ")");
    }

    /** Run a JS expression and get its value as JSON (queued until the page is ready). */
    void call(String expr, TextResult cb) {
        if (failed) { cb.onText(null); return; }
        String code = "JSON.stringify(" + expr + ")";
        if (!ready) { pending.add(new TextReq(code, cb)); return; }
        evalText(code, cb);
    }

    /** Run JS for its effect (queued until the page is ready). */
    void run(String code) { js(code); }

    private void evalText(String code, TextResult cb) {
        evaluateJavascript(code, r -> {
            // evaluateJavascript returns the JSON-encoded result of JSON.stringify: a quoted string.
            String json = null;
            try { if (r != null && r.startsWith("\"")) json = new JSONArray("[" + r + "]").getString(0); } catch (Exception ignored) { }
            cb.onText(json == null || json.equals("null") ? null : json);
        });
    }

    private void js(String code) {
        if (failed) return;
        if (!ready) { pending.add(code); return; }
        evaluateJavascript(code, null);
    }

    private void flush() {
        List<Object> todo = new ArrayList<>(pending);
        pending.clear();
        for (Object o : todo) {
            if (o instanceof TextReq) evalText(((TextReq) o).code, ((TextReq) o).cb);
            else evaluateJavascript((String) o, null);
        }
    }

    private void tipAt(float x, float y) {
        if (!ready || failed || startedRoom == null || noTips) return;
        float d = getResources().getDisplayMetrics().density;
        int px = Math.round(x), py = Math.round(y);
        call("psTip(" + (x / d) + "," + (y / d) + ")", json -> {
            String html0 = null; // call() hands back the JSON of the result: a quoted string
            try { if (json != null) html0 = new JSONArray("[" + json + "]").optString(0, null); } catch (Exception ignored) { }
            if (html0 == null || html0.isEmpty() || !isAttachedToWindow()) return;
            String html = html0;
            int fm = html.lastIndexOf("<!--foe:");
            if (fm >= 0) { // an opposing Pokémon: add what it usually runs
                String sp = html.substring(fm + 8, html.length() - 3);
                html = Tip.withUsage(html.substring(0, fm), sp, startedRoom != null && startedRoom.contains("champions"));
            }
            if (tip == null) tip = new Tip(this);
            Views.haptic(this, android.view.HapticFeedbackConstants.LONG_PRESS);
            tip.show(html, px, py);
        });
    }

    /**
     * The same details as a long press on the scene, for a Pokémon named in the log. x, y: where to show them,
     * in this view's own pixels. Returns false when the scene has no battle to ask.
     */
    boolean tipFor(String side, String name, int x, int y) {
        if (!ready || failed || startedRoom == null) return false;
        if (noTips) return true;
        call("psTipFor(" + org.json.JSONObject.quote(side) + "," + org.json.JSONObject.quote(name) + ")", json -> {
            String html0 = null;
            try { if (json != null) html0 = new JSONArray("[" + json + "]").optString(0, null); } catch (Exception ignored) { }
            if (html0 == null || html0.isEmpty() || !isAttachedToWindow()) return;
            String html = html0;
            int fm = html.lastIndexOf("<!--foe:");
            if (fm >= 0) {
                String sp = html.substring(fm + 8, html.length() - 3);
                html = Tip.withUsage(html.substring(0, fm), sp, startedRoom != null && startedRoom.contains("champions"));
            }
            if (tip == null) tip = new Tip(this);
            tip.show(html, x, y);
        });
        return true;
    }

    /** The live battle's request, so tooltips show your own Pokémon's exact stats and moves. */
    private void request(String json) {
        if (json.isEmpty()) return;
        try { new org.json.JSONObject(json); } catch (Exception e) { return; }
        js("psRequest(" + json + ")");
    }

    @Override protected void onDetachedFromWindow() {
        if (tip != null) tip.dismiss();
        super.onDetachedFromWindow();
    }

    @Override public void destroy() {
        if (tip != null) { tip.destroy(); tip = null; }
        super.destroy();
    }

    @Override protected void onMeasure(int w, int h) {
        if (parked) { super.onMeasure(w, h); return; }
        int width = MeasureSpec.getSize(w);
        int height = width * 360 / 640;
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
    }
}
