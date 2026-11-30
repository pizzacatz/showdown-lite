package dev.showdown.lite;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.PopupWindow;

/**
 * The web client's hover tooltip, shown on a long press of the battle scene: Showdown's own
 * BattleTooltips builds the HTML in the scene page (psTip), and this popup renders it with
 * battle.css, so it looks exactly like play.pokemonshowdown.com. A tap anywhere dismisses it.
 */
final class Tip {
    private static final String HEAD = "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1,user-scalable=no\">"
            + "<link rel=\"stylesheet\" href=\"https://play.pokemonshowdown.com/style/battle.css\">"
            + "<style>html,body{margin:0;padding:0;background:transparent}"
            + "#tooltipwrapper{position:static;pointer-events:auto}"
            + "#tooltipwrapper .tooltip{position:static;width:auto;background:rgba(240,240,240,.97)}"
            + "</style></head><body><div id=\"tooltipwrapper\"><div class=\"tooltipinner\">";
    private static final String TAIL = "</div></div></body></html>";

    private final View anchor;
    private final WebView web;
    private final PopupWindow pop;
    private final float dp;
    private int atX, atY, width;

    @SuppressLint({"SetJavaScriptEnabled", "ClickableViewAccessibility"})
    Tip(View anchor) {
        this.anchor = anchor;
        Context c = anchor.getContext();
        dp = c.getResources().getDisplayMetrics().density;
        web = new WebView(c);
        web.setBackgroundColor(Color.TRANSPARENT);
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.getSettings().setJavaScriptEnabled(true);
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView v, String url) {
                v.evaluateJavascript("document.getElementById('tooltipwrapper').getBoundingClientRect().height",
                        r -> place(r));
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, android.webkit.WebResourceRequest r) { return true; }
        });
        web.setOnTouchListener((v, e) -> { dismiss(); return true; });
        pop = new PopupWindow(web, 1, 1, false);
        pop.setOutsideTouchable(true);
        pop.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        pop.setClippingEnabled(true);
    }

    boolean showing() { return pop.isShowing(); }

    void dismiss() { if (pop.isShowing()) pop.dismiss(); }

    /** Show the tooltip HTML near (x, y), the press point in the anchor's own pixels. */
    void show(String html, int x, int y) {
        int screen = anchor.getRootView().getWidth();
        width = Math.min(screen - Math.round(16 * dp), Math.round(320 * dp));
        int[] loc = new int[2];
        anchor.getLocationInWindow(loc);
        atX = loc[0] + x;
        atY = loc[1] + y;
        dismiss();
        web.loadDataWithBaseURL("https://play.pokemonshowdown.com/", HEAD + html + TAIL, "text/html", "UTF-8", null);
    }

    private void place(String r) {
        if (!anchor.isAttachedToWindow()) return;
        float h;
        try { h = Float.parseFloat(r); } catch (Exception e) { return; }
        if (h <= 0) return;
        int height = Math.round(h * dp) + 2;
        View root = anchor.getRootView();
        int rootW = root.getWidth(), rootH = root.getHeight(), gap = Math.round(24 * dp), m = Math.round(8 * dp);
        int left = Math.max(m, Math.min(atX - width / 2, rootW - width - m));
        // Above the finger when it fits (so the finger doesn't cover it), otherwise below.
        int top = atY - gap - height >= m ? atY - gap - height : Math.min(atY + gap, rootH - height - m);
        top = Math.max(m, top);
        pop.setWidth(width);
        pop.setHeight(Math.min(height, rootH - 2 * m));
        if (pop.isShowing()) pop.update(left, top, width, pop.getHeight());
        else pop.showAtLocation(anchor, Gravity.NO_GRAVITY, left, top);
    }

    /**
     * An opposing Pokémon's tooltip plus what it usually runs on Showdown's ladder (usage.tsv): its possible
     * abilities (the most used first), its most used items and moves, and the most common spread.
     */
    static String withUsage(String html, String species, boolean champions) {
        Dex.Usage u = Dex.usage(species, champions);
        Dex.Mon mon = Dex.mon(species);
        if (u == null && mon == null) return html;
        StringBuilder b = new StringBuilder("<p style=\"border-top:1px solid #888;margin-top:4px;padding-top:4px\"><small>")
                .append(u == null ? "Not in the usage stats" : "Showdown usage, " + esc(u.month) + (u.champions ? " (Champions VGC)" : " (VGC)"))
                .append("</small></p>");
        if (mon != null && mon.abilities.length > 0) {
            java.util.List<String> ab = new java.util.ArrayList<>(java.util.Arrays.asList(mon.abilities));
            if (u != null && ab.remove(u.ability)) ab.add(0, u.ability + (ab.isEmpty() ? "" : " (most used)"));
            b.append("<p><small>Abilities:</small> ").append(esc(String.join(" / ", ab))).append("</p>");
        }
        if (u != null) {
            b.append(list("Items", u.items, 4, true));
            b.append(list("Moves", u.moveUse, 8, false));
            StringBuilder sp = new StringBuilder();
            for (int i = 0; i < 6; i++) if (u.spread[i] > 0)
                sp.append(sp.length() > 0 ? " / " : "").append(u.spread[i]).append(' ').append(Team.STAT_NAMES[i]);
            if (!u.nature.isEmpty() || sp.length() > 0)
                b.append("<p><small>Usual spread:</small> ").append(esc(u.nature)).append(sp.length() > 0 ? " · " + esc(sp.toString()) : "").append("</p>");
        }
        int end = html.lastIndexOf("</div>");
        return end < 0 ? html + b : html.substring(0, end) + b + html.substring(end);
    }

    private static String list(String label, java.util.Map<String, Integer> m, int n, boolean items) {
        if (m.isEmpty()) return "";
        StringBuilder b = new StringBuilder("<p><small>" + label + ":</small> ");
        int i = 0;
        for (java.util.Map.Entry<String, Integer> e : m.entrySet()) {
            if (i++ >= n) break;
            if (i > 1) b.append(" · ");
            b.append(esc(items ? Dex.itemName(e.getKey()) : Dex.moveName(e.getKey()))).append(" <small>").append(e.getValue()).append("%</small>");
        }
        return b.append("</p>").toString();
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    void destroy() {
        dismiss();
        web.destroy();
    }
}
