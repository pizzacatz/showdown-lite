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

    void destroy() {
        dismiss();
        web.destroy();
    }
}
