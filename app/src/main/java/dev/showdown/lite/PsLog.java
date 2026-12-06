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
    /** The timer being turned on, or the other player asking for it too: not shown in the log (the clock is at the top). */
    static final java.util.regex.Pattern TIMER_ON = java.util.regex.Pattern.compile("^Battle timer is ON|also wants the timer to be on");

    private PsLog() { }

    /** @return the styled text, or null if the JSON is unusable (the caller falls back). */
    static SpannableStringBuilder render(String json) { return render(json, null); }

    /** b: the battle the lines belong to (for the colours and the turn band's field state), or null for plain text. */
    static SpannableStringBuilder render(String json, Battle b) {
        ctx = b;
        try {
            JSONArray a = new JSONArray(json);
            SpannableStringBuilder sb = new SpannableStringBuilder();
            for (int i = 0; i < a.length(); i++) {
                JSONArray e = a.optJSONArray(i);
                if (e == null) continue;
                switch (e.optString(0)) {
                    case "h2": turn(sb, e.optString(1), band != null ? band : b == null ? "" : b.fieldSummary()); break;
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
    static final class Arrow extends android.text.style.ReplacementSpan {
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
    static void turn(SpannableStringBuilder sb, String text, String extra) {
        int s = sb.length();
        sb.append(text);
        if (extra != null && !extra.isEmpty()) { // what is up on the field as the turn starts, smaller and plain
            int x = sb.length();
            sb.append("    ").append(extra);
            sb.setSpan(new RelativeSizeSpan(0.9f), x, sb.length(), X);
        }
        int e = sb.length();
        sb.append('\n');
        sb.setSpan(new Band(), s, e + 1, X);
        sb.setSpan(new LeadingMarginSpan.Standard(dp(8)), s, e + 1, X);
        sb.setSpan(new RelativeSizeSpan(0.92f), s, e, X);
        sb.setSpan(new StyleSpan(Typeface.BOLD), s, s + text.length(), X);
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
            if (ctx != null && e > s) colour(sb, s, e, small);
        }
    }

    // ---- colour on Showdown's wording (the default log): nothing is reworded ----
    static final int ME = 0xFF8FB8FF, FOE = 0xFFFF9D96, GOOD = 0xFF5FD98A, BAD = 0xFFF0655C, WARN = 0xFFFFD34D, DIM = 0xFF8D96A6;
    private static Battle ctx;
    /** What the next turn band says instead of the battle's current field state (a replay sets it per turn), or null. */
    static String band;
    private static final java.util.regex.Pattern USED = java.util.regex.Pattern.compile(" used ([^!]+)!"),
            LOST = java.util.regex.Pattern.compile("lost (\\d+(\\.\\d+)?%)"),
            STAT = java.util.regex.Pattern.compile("\\b(rose|fell)( sharply| harshly| drastically| severely)?\\b");

    /**
     * Your Pokémon blue and the foe's red, the move in its type colour, the result lines indented under it,
     * and the words that carry the outcome (effectiveness, the damage figure, rose / fell, fainted) coloured.
     */
    private static void colour(SpannableStringBuilder sb, int s, int e, boolean small) {
        String t = sb.subSequence(s, e).toString();
        if (small) sb.setSpan(new LeadingMarginSpan.Standard(dp(12)), s, e, X);
        java.util.Set<String> names = new java.util.TreeSet<>((a, b2) -> a.length() != b2.length() ? b2.length() - a.length() : a.compareTo(b2));
        for (Battle.Side sd : new Battle.Side[]{ctx.p1, ctx.p2}) for (Battle.Mon m : sd.team.values()) {
            if (m.name != null && m.name.length() > 1) names.add(m.name);
            if (m.species != null && m.species.length() > 1) names.add(m.species);
        }
        // "Alice sent out Beedrill!" and "Alice withdrew Beedrill!" name the other player's Pokémon without "opposing".
        String myName = ctx.mine().name;
        boolean theirs = (t.contains(" sent out ") || t.contains(" withdrew ")) && (myName.isEmpty() || !t.startsWith(myName + " "));
        boolean[] done = new boolean[t.length()];
        for (String n : names) {
            for (int i = t.indexOf(n); i >= 0; i = t.indexOf(n, i + n.length())) {
                int end = i + n.length();
                if (done[i] || (i > 0 && Character.isLetterOrDigit(t.charAt(i - 1))) || (end < t.length() && Character.isLetterOrDigit(t.charAt(end)))) continue;
                String before = t.substring(Math.max(0, i - 9), i).toLowerCase(java.util.Locale.ROOT);
                sb.setSpan(new ForegroundColorSpan(theirs || before.endsWith("opposing ") ? FOE : ME), s + i, s + end, X);
                sb.setSpan(new StyleSpan(Typeface.BOLD), s + i, s + end, X);
                for (int k = i; k < end; k++) done[k] = true;
            }
        }
        java.util.regex.Matcher m = USED.matcher(t);
        if (!small && m.find()) {
            Dex.Move mv = Dex.move(Login.toId(m.group(1)), ctx.formatId().contains("champions"));
            if (mv != null) sb.setSpan(new Chip(Views.darken(Dex.typeColor(mv.type), 0.78f), 0xFFFFFFFF, true), s + m.start(1), s + m.end(1), X);
        }
        boolean foeLine = t.toLowerCase(java.util.Locale.ROOT).contains("opposing ");
        m = LOST.matcher(t);
        if (m.find()) span(sb, s + m.start(1), s + m.end(1), foeLine ? GOOD : BAD);
        m = STAT.matcher(t);
        if (m.find()) span(sb, s + m.start(), s + m.end(), m.group(1).equals("rose") ? GOOD : BAD);
        word(sb, s, t, "It's super effective", GOOD);
        word(sb, s, t, "It's not very effective", BAD);
        word(sb, s, t, "A critical hit", WARN);
        word(sb, s, t, "fainted", BAD);
        word(sb, s, t, "avoided the attack", WARN);
        word(sb, s, t, "But it failed", WARN);
    }

    private static void word(SpannableStringBuilder sb, int s, String t, String w, int color) {
        int i = t.indexOf(w);
        if (i >= 0) span(sb, s + i, s + i + w.length(), color);
    }

    private static void span(SpannableStringBuilder sb, int a, int b, int color) {
        sb.setSpan(new ForegroundColorSpan(color), a, b, X);
        sb.setSpan(new StyleSpan(Typeface.BOLD), a, b, X);
    }

    /** Text on a rounded fill: a move in its type colour, or a small tag ("2×", "Atk ▼1", "BRN"). */
    static final class Chip extends android.text.style.ReplacementSpan {
        private final int bg, fg;
        private final boolean bold;
        Chip(int bg, int fg, boolean bold) { this.bg = bg; this.fg = fg; this.bold = bold; }
        private Paint tp(Paint p) {
            Paint q = new Paint(p);
            q.setFakeBoldText(false);
            q.setTypeface(Typeface.create(Typeface.DEFAULT, bold ? Typeface.BOLD : Typeface.NORMAL));
            q.setTextSize(p.getTextSize() * 0.92f);
            return q;
        }
        @Override public int getSize(Paint p, CharSequence t, int s, int e, Paint.FontMetricsInt fm) {
            return Math.round(tp(p).measureText(t, s, e) + p.getTextSize() * 0.7f);
        }
        @Override public void draw(Canvas c, CharSequence t, int s, int e, float x, int top, int y, int bottom, Paint p) {
            Paint q = tp(p);
            float pad = p.getTextSize() * 0.35f, w = q.measureText(t, s, e) + 2 * pad;
            Paint.FontMetrics fm = q.getFontMetrics();
            q.setColor(bg);
            q.setStyle(Paint.Style.FILL);
            c.drawRoundRect(x, y + fm.ascent * 0.98f, x + w, y + fm.descent * 0.9f, pad * 0.9f, pad * 0.9f, q);
            q.setColor(fg);
            c.drawText(t, s, e, x + pad, y, q);
        }
    }

    /** A small HP bar in the line: green, yellow under half, red under a fifth. */
    static final class Bar extends android.text.style.ReplacementSpan {
        private final float frac;
        Bar(float frac) { this.frac = Math.max(0, Math.min(1, frac)); }
        @Override public int getSize(Paint p, CharSequence t, int s, int e, Paint.FontMetricsInt fm) { return Math.round(p.getTextSize() * 2.6f); }
        @Override public void draw(Canvas c, CharSequence t, int s, int e, float x, int top, int y, int bottom, Paint p) {
            android.graphics.Rect r = new android.graphics.Rect();
            p.getTextBounds("0", 0, 1, r);
            float w = p.getTextSize() * 2.3f, h = p.getTextSize() * 0.36f, mid = y - r.height() / 2f, x0 = x + p.getTextSize() * 0.15f;
            Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
            q.setColor(0xFF39414F);
            c.drawRoundRect(x0, mid - h / 2, x0 + w, mid + h / 2, h / 2, h / 2, q);
            if (frac > 0) {
                q.setColor(frac > 0.5f ? GOOD : frac > 0.2f ? 0xFFE0B030 : BAD);
                c.drawRoundRect(x0, mid - h / 2, x0 + Math.max(h, w * frac), mid + h / 2, h / 2, h / 2, q);
            }
        }
    }

    /** The dot that opens an action line, in the side's colour. */
    static final class Dot extends android.text.style.ReplacementSpan {
        private final int color;
        Dot(int color) { this.color = color; }
        @Override public int getSize(Paint p, CharSequence t, int s, int e, Paint.FontMetricsInt fm) { return Math.round(p.getTextSize() * 0.95f); }
        @Override public void draw(Canvas c, CharSequence t, int s, int e, float x, int top, int y, int bottom, Paint p) {
            android.graphics.Rect r = new android.graphics.Rect();
            p.getTextBounds("0", 0, 1, r);
            Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
            q.setColor(color);
            c.drawCircle(x + p.getTextSize() * 0.32f, y - r.height() / 2f, p.getTextSize() * 0.26f, q);
        }
    }

    /** Two arrows, one each way: a switch (drawn, like the single arrow, so it sits on the text's middle). */
    static final class Swap extends android.text.style.ReplacementSpan {
        @Override public int getSize(Paint p, CharSequence t, int s, int e, Paint.FontMetricsInt fm) { return Math.round(p.getTextSize() * 1.1f); }
        @Override public void draw(Canvas c, CharSequence t, int s, int e, float x, int top, int y, int bottom, Paint p) {
            android.graphics.Rect r = new android.graphics.Rect();
            p.getTextBounds("0", 0, 1, r);
            float w = p.getTextSize() * 1.1f, mid = y - r.height() / 2f, gap = p.getTextSize() * 0.2f, head = p.getTextSize() * 0.17f;
            float x0 = x + w * 0.1f, x1 = x + w * 0.9f;
            Paint q = new Paint(p);
            q.setStyle(Paint.Style.STROKE);
            q.setStrokeWidth(Math.max(1f, p.getTextSize() * 0.08f));
            q.setStrokeCap(Paint.Cap.ROUND);
            c.drawLine(x0, mid - gap, x1, mid - gap, q);
            c.drawLine(x1, mid - gap, x1 - head, mid - gap - head, q);
            c.drawLine(x0, mid + gap, x1, mid + gap, q);
            c.drawLine(x0, mid + gap, x0 + head, mid + gap + head, q);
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
