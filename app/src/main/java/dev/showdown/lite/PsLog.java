package dev.showdown.lite;

import static dev.showdown.lite.Views.dp;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.LineBackgroundSpan;
import android.text.style.LineHeightSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;

import org.json.JSONArray;

/**
 * Renders log entries from Showdown's BattleTextParser (scene.html psText) with Showdown's dark log
 * styles (battle-log.css): 10pt text in #CCC on #333, lines starting with two spaces in &lt;small&gt;,
 * **bold** move names, a full-width #555 band for each turn, chat as a coloured bold name and #8097BA text.
 */
final class PsLog {
    static final int BG = 0xFF161A21, TEXT = 0xFFD5D9E0; // the app's panel colour, not Showdown's grey
    private static final int ERR = 0xFFF4776E, TIMER = 0xFFC98A86, CHAT = 0xFF8097BA, GRAY = 0xFF888888;
    private static final int X = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
    private static final float SMALL = 0.83f; // a browser's <small>
    private static final float CHAT_SIZE = 0.9f; // .chat is 9pt in a 10pt log

    /** "Name has 30 seconds left." and "Time left: 150 sec this turn | …". */
    static final java.util.regex.Pattern COUNTDOWN = java.util.regex.Pattern.compile("( has \\d+ seconds left)|(^Time left: )");

    private PsLog() { }

    /** @return the styled text, or null if the JSON is unusable (the caller falls back). */
    static SpannableStringBuilder render(String json) {
        try {
            JSONArray a = new JSONArray(json);
            SpannableStringBuilder sb = new SpannableStringBuilder();
            for (int i = 0; i < a.length(); i++) {
                JSONArray e = a.optJSONArray(i);
                if (e == null) continue;
                switch (e.optString(0)) {
                    case "h2": turn(sb, e.optString(1)); break;
                    case "m": message(sb, e.optString(1)); break;
                    case "chat": chat(sb, e.optString(1), e.optString(2), e.optString(3), e.optString(4), false); break;
                    case "emote": chat(sb, e.optString(1), e.optString(2), e.optString(3), e.optString(4), true); break;
                    case "err": colored(sb, e.optString(1), ERR, 1f); break;
                    case "timer":
                        // The countdown is in the battle header; its lines would only crowd the log.
                        if (!COUNTDOWN.matcher(e.optString(1)).find()) colored(sb, e.optString(1), TIMER, CHAT_SIZE);
                        break;
                    default: break;
                }
            }
            arrows(sb, 0);
            // "1000 → 1040(+40 for winning)": Showdown's line break before the bracket becomes a space.
            for (int k = sb.length() - 2; k > 0; k--)
                if (sb.charAt(k) == '(' && Character.isDigit(sb.charAt(k - 1)) && (sb.charAt(k + 1) == '+' || sb.charAt(k + 1) == '-')) sb.insert(k, " ");
            return sb;
        } catch (Exception ex) {
            return null;
        }
    }

    /** Draws every "→" from this position on as an arrow centred on the digits beside it (rating changes). */
    static void arrows(SpannableStringBuilder sb, int from) {
        for (int k = Math.max(0, from); k < sb.length(); k++)
            if (sb.charAt(k) == '→') sb.setSpan(new Arrow(), k, k + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    /**
     * An arrow drawn at the middle of the digits' height. The "→" character itself sits lower than that in
     * the system font, so beside numbers it looked off centre.
     */
    private static final class Arrow extends android.text.style.ReplacementSpan {
        @Override public int getSize(Paint p, CharSequence t, int s, int e, Paint.FontMetricsInt fm) {
            return Math.round(p.getTextSize() * 1.05f);
        }
        @Override public void draw(Canvas c, CharSequence t, int s, int e, float x, int top, int y, int bottom, Paint p) {
            android.graphics.Rect r = new android.graphics.Rect();
            p.getTextBounds("0", 0, 1, r); // a digit's height: the arrow goes through its middle
            float w = p.getTextSize() * 1.05f, mid = y - r.height() / 2f, head = p.getTextSize() * 0.22f;
            float x0 = x + w * 0.08f, x1 = x + w * 0.92f;
            Paint.Style st = p.getStyle();
            float sw = p.getStrokeWidth();
            Paint.Cap cap = p.getStrokeCap();
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, p.getTextSize() * 0.085f));
            p.setStrokeCap(Paint.Cap.ROUND);
            c.drawLine(x0, mid, x1, mid, p);
            c.drawLine(x1, mid, x1 - head, mid - head, p);
            c.drawLine(x1, mid, x1 - head, mid + head, p);
            p.setStyle(st);
            p.setStrokeWidth(sw);
            p.setStrokeCap(cap);
        }
    }

    /** &lt;h2 class="battle-history"&gt;Turn 7&lt;/h2&gt; after a 6px spacer. */
    private static void turn(SpannableStringBuilder sb, String text) {
        int s = sb.length();
        sb.append(text);
        int e = sb.length();
        sb.append('\n');
        sb.setSpan(new Band(), s, e + 1, X);
        sb.setSpan(new LeadingMarginSpan.Standard(dp(8)), s, e + 1, X);
        sb.setSpan(new RelativeSizeSpan(0.92f), s, e, X);
        sb.setSpan(new StyleSpan(Typeface.BOLD), s, e, X);
        sb.setSpan(new ForegroundColorSpan(0xFF9AA3AE), s, e, X);
    }

    /** BattleLog.parseLogMessage: one line per \n, "  " lines in &lt;small&gt;, **bold**, ||hover||text||. */
    private static void message(SpannableStringBuilder sb, String msg) {
        for (String line : msg.split("\n")) {
            if (line.trim().isEmpty()) continue;
            boolean small = line.startsWith("  ");
            String t = line.replaceAll("\\|\\|([^|]*)\\|\\|([^|]*)\\|\\|", "$2");
            if (small) t = t.trim();
            int s = sb.length();
            appendBold(sb, t);
            int e = sb.length();
            sb.append('\n');
            if (small && e > s) sb.setSpan(new RelativeSizeSpan(SMALL), s, e, X);
        }
    }

    private static void appendBold(SpannableStringBuilder sb, String t) {
        int i = 0;
        while (true) {
            int a = t.indexOf("**", i);
            int b = a < 0 ? -1 : t.indexOf("**", a + 2);
            if (b < 0) { sb.append(t.substring(i)); return; }
            sb.append(t, i, a);
            int s = sb.length();
            sb.append(t, a + 2, b);
            sb.setSpan(new StyleSpan(Typeface.BOLD), s, sb.length(), X);
            i = b + 2;
        }
    }

    /** &lt;div class="chat"&gt;&lt;strong style="color:…"&gt;name:&lt;/strong&gt; &lt;em&gt;message&lt;/em&gt;&lt;/div&gt; */
    private static void chat(SpannableStringBuilder sb, String rank, String name, String color, String msg, boolean emote) {
        int s = sb.length();
        int nameColor = TEXT;
        try { nameColor = Color.parseColor(color); } catch (Exception ignored) { }
        if (emote) {
            int a = sb.length();
            sb.append("• ").append(rank).append(name);
            sb.setSpan(new ForegroundColorSpan(nameColor), a, sb.length(), X);
            sb.setSpan(new StyleSpan(Typeface.BOLD), a, sb.length(), X);
            int m = sb.length();
            sb.append(' ').append(msg);
            sb.setSpan(new StyleSpan(Typeface.ITALIC), m, sb.length(), X);
            sb.setSpan(new ForegroundColorSpan(CHAT), m, sb.length(), X);
        } else {
            if (!rank.isEmpty()) {
                int r = sb.length();
                sb.append(rank);
                sb.setSpan(new ForegroundColorSpan(GRAY), r, sb.length(), X);
            }
            int n = sb.length();
            sb.append(name).append(':');
            sb.setSpan(new ForegroundColorSpan(nameColor), n, sb.length(), X);
            sb.setSpan(new StyleSpan(Typeface.BOLD), n, sb.length(), X);
            int m = sb.length();
            sb.append(' ').append(msg);
            sb.setSpan(new ForegroundColorSpan(CHAT), m, sb.length(), X);
        }
        sb.setSpan(new RelativeSizeSpan(CHAT_SIZE), s, sb.length(), X);
        sb.append('\n');
    }

    private static void colored(SpannableStringBuilder sb, String text, int color, float size) {
        int s = sb.length();
        sb.append(text);
        sb.setSpan(new ForegroundColorSpan(color), s, sb.length(), X);
        if (size != 1f) sb.setSpan(new RelativeSizeSpan(size), s, sb.length(), X);
        sb.append('\n');
    }

    /** The turn header band: .spacer (6px), then 4px padding, #555 fill, #5A5A5A top/bottom rules, 6px margin. */
    static final class Band implements LineBackgroundSpan, LineHeightSpan {
        private final int spacer = dp(5), pad = dp(3), after = dp(4);

        @Override public void chooseHeight(CharSequence text, int start, int end, int spanstartv, int lineHeight,
                                           Paint.FontMetricsInt fm) {
            if (!(text instanceof Spanned) || ((Spanned) text).getSpanStart(this) != start) return;
            fm.ascent -= spacer + pad;
            fm.top -= spacer + pad;
            fm.descent += pad + after;
            fm.bottom += pad + after;
        }

        @Override public void drawBackground(Canvas c, Paint p, int left, int right, int top, int baseline, int bottom,
                                             CharSequence text, int start, int end, int lineNumber) {
            if (!(text instanceof Spanned) || ((Spanned) text).getSpanStart(this) != start) return;
            int oldColor = p.getColor();
            Paint.Style oldStyle = p.getStyle();
            p.setStyle(Paint.Style.FILL);
            float t = top + spacer, b = bottom - after;
            p.setColor(0xFF1F242D);
            c.drawRect(left, t, right, b, p);
            p.setColor(0xFF2A313C);
            c.drawRect(left, t, right, t + 1, p);
            c.drawRect(left, b - 1, right, b, p);
            p.setColor(oldColor);
            p.setStyle(oldStyle);
        }
    }
}
