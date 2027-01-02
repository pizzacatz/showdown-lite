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

import java.util.ArrayList;
import java.util.List;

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

    /** Options → Detailed battle log: off leaves Showdown's text with the colours only. */
    static volatile boolean rich = true;

    static SpannableStringBuilder render(String json, Battle b) { return render(json, b, null); }

    /**
     * b: the battle the lines belong to (for the colours and the turn band's field state), or null for plain text.
     * notes: what RichLog worked out for each protocol line of this text (see docs/battle-log.md), or null.
     */
    static SpannableStringBuilder render(String json, Battle b, RichLog.Note[] notes) {
        ctx = b;
        try {
            JSONArray a = new JSONArray(json);
            SpannableStringBuilder sb = new SpannableStringBuilder();
            int beforeDone = -1;
            for (int i = 0; i < a.length(); i++) {
                JSONArray e = a.optJSONArray(i);
                if (e == null) continue;
                String kind = e.optString(0);
                int idx = kind.equals("p") ? e.optInt(1, -1) : kind.equals("m") || kind.equals("h2") ? e.optInt(2, -1) : -1;
                RichLog.Note n = notes != null && idx >= 0 && idx < notes.length ? notes[idx] : null;
                boolean r = rich && b != null && n != null;
                if (r && beforeDone != idx) { extras(sb, n.before); beforeDone = idx; }
                switch (kind) {
                    case "h2": turn(sb, e.optString(1), band != null ? band : n != null && n.field != null ? n.field : b == null ? "" : b.fieldSummary(), r ? n : null); break;
                    case "m":
                        if (e.optInt(3) == 1) { // "X, come back!" ahead of the switch itself: the same block, none of its notes
                            RichLog.Note o = null;
                            if (n != null) { o = new RichLog.Note(); o.side = n.side; }
                            message(sb, e.optString(1), o);
                            continue;
                        }
                        message(sb, e.optString(1), n);
                        break;
                    case "chat": chat(sb, e.optString(1), e.optString(2), e.optString(3), e.optString(4), false); break;
                    case "emote": chat(sb, e.optString(1), e.optString(2), e.optString(3), e.optString(4), true); break;
                    case "err": colored(sb, e.optString(1), ERR, 1f); break;
                    case "timer":
                        // The countdown is in the battle header; its lines would only crowd the log.
                        if (!COUNTDOWN.matcher(e.optString(1)).find()) colored(sb, e.optString(1), TIMER, CHAT_SIZE);
                        break;
                    default: break;
                }
                if (r) extras(sb, n.after);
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

    /**
     * Draws every "→" from this position on as an arrow centred on the digits beside it (rating changes, a move's
     * target, a call's target).
     */
    static void arrows(SpannableStringBuilder sb, int from) {
        for (int k = Math.max(0, from); k < sb.length(); k++) {
            if (sb.charAt(k) == '→') sb.setSpan(new Arrow(), k, k + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    /** The move a training note names, in its type's colour like the log's own moves; a tap says what it does. at: where the line starts in sb. */
    static void noteMove(SpannableStringBuilder sb, int at, String line, boolean champ) {
        int[] r = Train.moveIn(line);
        if (r == null) return;
        String name = line.substring(r[0], r[1]);
        Dex.Move mv = Dex.move(Login.toId(name), champ);
        if (mv == null) return;
        sb.setSpan(new Chip(Views.darken(Dex.typeColor(mv.type), 0.78f), 0xFFFFFFFF, true), at + r[0], at + r[1], X);
        sb.setSpan(new Hit(H_MOVE, name, null), at + r[0], at + r[1], X);
    }

    /** Text with its arrows drawn: for lines shown outside the logs (the call panel, the review sheet). */
    static CharSequence drawn(CharSequence t) {
        SpannableStringBuilder sb = new SpannableStringBuilder(t);
        arrows(sb, 0);
        return sb;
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
    static void turn(SpannableStringBuilder sb, String text, String extra) { turn(sb, text, extra, null); }

    /** With a note: the key-turn mark, what is on the field as tags, and the Pokémon each side has left. */
    static void turn(SpannableStringBuilder sb, String text, String extra, RichLog.Note n) {
        int s = sb.length();
        sb.append(text);
        List<int[]> col = new ArrayList<>(); // {from, to, colour}: set after the band's own colour
        if (n != null) {
            if (n.key) chip(sb, "★ key turn", RichLog.WARN);
            if (extra != null && !extra.isEmpty()) for (String f : extra.split(" · ")) {
                int c = f.endsWith("(yours)") ? RichLog.GOOD : f.endsWith("(foe)") ? RichLog.BAD : RichLog.NEUTRAL;
                chip(sb, f, c);
            }
            if (n.score != null && n.score[1] > 0 && n.score[1] <= 6 && n.score[3] <= 6) {
                sb.append("  ");
                for (int sd = 0; sd < 2; sd++) {
                    int left = n.score[sd * 2], size = n.score[sd * 2 + 1];
                    int x = sb.length();
                    for (int k = 0; k < size; k++) sb.append(k < left ? '●' : '○');
                    col.add(new int[]{x, x + Math.max(0, Math.min(size, left)), sd == 0 ? ME : FOE});
                    if (sd == 0) sb.append(" v ");
                }
            }
        } else if (extra != null && !extra.isEmpty()) { // what is up on the field as the turn starts, smaller and plain
            int x = sb.length();
            sb.append("    ").append(extra);
            sb.setSpan(new RelativeSizeSpan(0.9f), x, sb.length(), X);
        }
        int e = sb.length();
        sb.append('\n');
        sb.setSpan(new Band(), s, e + 1, X);
        if (text.startsWith("Turn ")) sb.setSpan(new Hit(H_TURN, text.substring(5).trim(), null), s, e + 1, X); // a tap folds the turn
        sb.setSpan(new LeadingMarginSpan.Standard(dp(8)), s, e + 1, X);
        sb.setSpan(new RelativeSizeSpan(0.92f), s, e, X);
        sb.setSpan(new StyleSpan(Typeface.BOLD), s, s + text.length(), X);
        sb.setSpan(new ForegroundColorSpan(0xFF9AA3AE), s, e, X);
        for (int[] c : col) if (c[1] > c[0]) sb.setSpan(new ForegroundColorSpan(c[2]), c[0], c[1], X);
    }

    /** BattleLog.parseLogMessage: one line per \n, "  " lines in &lt;small&gt;, **bold**, ||hover||text||. */
    private static void message(SpannableStringBuilder sb, String msg, RichLog.Note n) {
        String[] lines = msg.split("\n");
        int last = -1;
        for (int i = 0; i < lines.length; i++) if (!lines[i].trim().isEmpty()) last = i;
        boolean r = rich && ctx != null;
        boolean[] iconDone = new boolean[1];
        for (int li = 0; li < lines.length; li++) {
            String line = lines[li];
            if (line.trim().isEmpty()) continue;
            boolean small = line.startsWith("  ");
            String t = line.replaceAll("\\|\\|([^|]*)\\|\\|([^|]*)\\|\\|", "$2");
            if (small) t = t.trim();
            // The one change of wording: a 4× hit is "extremely effective", a ¼× hit "mostly ineffective".
            if (n != null && n.eff == 4f) t = t.replace("super effective", "extremely effective");
            if (n != null && n.eff == 0.25f) t = t.replace("not very effective", "mostly ineffective");
            int s = sb.length();
            appendBold(sb, t);
            int e = sb.length();
            boolean bracket = false;
            if (small && e > s) sb.setSpan(new RelativeSizeSpan(SMALL), s, e, X);
            if (ctx != null && e > s) colour(sb, s, e, small, r ? n : null);
            if (r && n != null && e > s) {
                int e2 = decorate(sb, s, e, sb.subSequence(s, e).toString(), n, li == last, iconDone, small); // the text as shown: ** is gone
                if (small && e2 > e) sb.setSpan(new RelativeSizeSpan(SMALL), e, e2, X);
                if (n.dim) sb.setSpan(new ForegroundColorSpan(DIM), s, e, X);
                bracket = t.startsWith("[") && t.endsWith("]"); // an ability's own line stays out of the band it causes
                if (n.band != 0 && !bracket) {
                    sb.setSpan(new ForegroundColorSpan(BAND_FG[n.band]), s, e2, X);
                    if (n.band != RichLog.B_MEGA) sb.setSpan(new StyleSpan(Typeface.BOLD), s, e2, X);
                }
            }
            sb.append('\n');
            if (r) lineSpans(sb, s, sb.length(), n, small, bracket);
        }
    }

    // ---- colour on Showdown's wording (the default log): nothing is reworded ----
    static final int ME = 0xFF8FB8FF, FOE = 0xFFFF9D96, GOOD = 0xFF5FD98A, BAD = 0xFFF0655C, WARN = 0xFFFFD34D, DIM = 0xFF8D96A6;
    private static Battle ctx;
    /** Lets go of a battle when its screen closes, unless another screen's battle has been drawn since. */
    static void forget(Battle b) { if (ctx == b) ctx = null; }
    /** What the next turn band says instead of the battle's current field state (a replay sets it per turn), or null. */
    static String band;
    private static final java.util.regex.Pattern USED = java.util.regex.Pattern.compile(" used ([^!]+)!"),
            LOST = java.util.regex.Pattern.compile("lost (\\d+(\\.\\d+)?%)"),
            STAT = java.util.regex.Pattern.compile("\\b(rose|fell)( sharply| harshly| drastically| severely)?\\b");

    /**
     * Your Pokémon blue and the foe's red, the move in its type colour, the result lines indented under it,
     * and the words that carry the outcome (effectiveness, the damage figure, rose / fell, fainted) coloured.
     */
    private static void colour(SpannableStringBuilder sb, int s, int e, boolean small, RichLog.Note note) {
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
                boolean foe = theirs || before.endsWith("opposing ");
                sb.setSpan(new ForegroundColorSpan(foe ? FOE : ME), s + i, s + end, X);
                sb.setSpan(new StyleSpan(Typeface.BOLD), s + i, s + end, X);
                Battle.Side sd = foe ? ctx.foe() : ctx.mine();
                for (Battle.Mon mm : sd.team.values()) if (n.equals(mm.name) || n.equals(mm.species)) {
                    sb.setSpan(new Hit(H_MON, sd == ctx.p2 ? "p2" : "p1", mm.name), s + i, s + end, X); // a tap opens its details
                    break;
                }
                for (int k = i; k < end; k++) done[k] = true;
            }
        }
        java.util.regex.Matcher m = USED.matcher(t);
        if (!small && m.find()) {
            Dex.Move mv = Dex.move(Login.toId(m.group(1)), ctx.formatId().contains("champions"));
            int bg = mv == null ? 0 : Views.darken(Dex.typeColor(mv.type), 0.78f);
            if (mv != null) sb.setSpan(new Hit(H_MOVE, m.group(1), null), s + m.start(1), s + m.end(1), X); // a tap says what the move does
            if (mv != null && note != null && (note.moveInfo != null || note.moveStruck || note.moveNew))
                sb.setSpan(new MoveChip(bg, note.moveInfo, note.moveStruck, note.moveNew), s + m.start(1), s + m.end(1), X);
            else if (mv != null) sb.setSpan(new Chip(bg, 0xFFFFFFFF, true), s + m.start(1), s + m.end(1), X);
        }
        boolean foeLine = t.toLowerCase(java.util.Locale.ROOT).contains("opposing ");
        m = LOST.matcher(t);
        if (m.find()) span(sb, s + m.start(1), s + m.end(1), foeLine ? GOOD : BAD);
        m = STAT.matcher(t);
        if (m.find() && !t.contains("fell for")) span(sb, s + m.start(), s + m.end(), m.group(1).equals("rose") ? GOOD : BAD); // not "fell for the taunt"
        word(sb, s, t, "It's super effective", GOOD);
        word(sb, s, t, "It's not very effective", BAD);
        word(sb, s, t, "It's extremely effective", GOOD);
        word(sb, s, t, "It's mostly ineffective", BAD);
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

    // ---- taps in the log: a Pokémon's name, a move, a turn header ----
    static final int H_MON = 1, H_MOVE = 2, H_TURN = 3, H_WATCH = 4;

    /** Marks a stretch of the log that answers a tap. It draws nothing. A folded turn keeps its lines here. */
    static final class Hit {
        final int kind; final String a, b; // H_MON: side id, nickname. H_MOVE: the move's name. H_TURN and H_WATCH: the turn number.
        CharSequence folded; int added;
        Hit(int kind, String a, String b) { this.kind = kind; this.a = a; this.b = b; }
    }

    interface Taps {
        /** x, y: where the tap was, in the log view's own pixels. */
        void mon(String side, String name, float x, float y);
        void move(String name);
        void turn(Hit h);
        /** "Watch" on a turn's header (a replay's full log only). */
        default void watch(int turn) { }
    }

    /** Makes a log view answer taps on names, moves and turn headers. Scrolling is left to the ScrollView around it. */
    static void attach(android.widget.TextView tv, Taps l) { attach(tv, l, null); }

    /** twice: what a double tap does (null = nothing). With one, a single tap waits a moment to be sure no second follows. */
    static void attach(android.widget.TextView tv, Taps l, Runnable twice) {
        android.view.GestureDetector gd = new android.view.GestureDetector(tv.getContext(), new android.view.GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(android.view.MotionEvent e) { return true; }
            @Override public boolean onSingleTapUp(android.view.MotionEvent e) { return twice == null && tap(e); }
            @Override public boolean onSingleTapConfirmed(android.view.MotionEvent e) { return twice != null && tap(e); }
            @Override public boolean onDoubleTap(android.view.MotionEvent e) {
                if (twice == null) return false;
                twice.run();
                return true;
            }
            private boolean tap(android.view.MotionEvent e) {
                Hit h = hitAt(tv, e.getX(), e.getY());
                if (h == null) return false;
                if (h.kind == H_MON) l.mon(h.a, h.b, e.getX(), e.getY());
                else if (h.kind == H_MOVE) l.move(h.a);
                else if (h.kind == H_WATCH) l.watch(Integer.parseInt(h.a));
                else l.turn(h);
                return true;
            }
        });
        //noinspection ClickableViewAccessibility -- a tap means the name, move or turn under the finger; the log as a whole has no click
        tv.setOnTouchListener((v, e) -> { gd.onTouchEvent(e); return true; });
    }

    private static Hit hitAt(android.widget.TextView tv, float x, float y) {
        CharSequence t = tv.getText();
        android.text.Layout lay = tv.getLayout();
        if (!(t instanceof Spanned) || lay == null) return null;
        float lx = x - tv.getTotalPaddingLeft(), ly = y - tv.getTotalPaddingTop();
        if (ly < 0 || ly > lay.getHeight()) return null;
        int line = lay.getLineForVertical((int) ly), off = lay.getOffsetForHorizontal(line, lx), slop = dp(6);
        Spanned sp = (Spanned) t;
        Hit turn = null;
        for (Hit h : sp.getSpans(off, off, Hit.class)) {
            int st = sp.getSpanStart(h), en = sp.getSpanEnd(h);
            if (h.kind == H_TURN) { turn = h; continue; }
            if (lay.getLineForOffset(st) != line) continue;
            float left = lay.getPrimaryHorizontal(st), right = lay.getLineForOffset(en) == line ? lay.getPrimaryHorizontal(en) : lay.getLineRight(line);
            if (lx >= left - slop && lx <= right + slop) return h;
        }
        return turn;
    }

    /** Folds a turn to its header and a one-line summary, or opens it again. */
    static void toggleFold(android.text.Editable ed, Hit h, String summary) {
        int hs = ed.getSpanStart(h), he = ed.getSpanEnd(h);
        if (hs < 0 || he <= hs) return;
        if (h.folded == null) {
            int end = ed.length();
            for (Hit o : ed.getSpans(he, ed.length(), Hit.class)) {
                int st = ed.getSpanStart(o);
                if (o.kind == H_TURN && o != h && st >= he && st < end) end = st;
            }
            if (end <= he) return;
            h.folded = ed.subSequence(he, end);
            ed.delete(he, end);
            SpannableStringBuilder add = new SpannableStringBuilder("  ▸ " + (summary == null || summary.isEmpty() ? "folded" : summary));
            add.setSpan(new ForegroundColorSpan(DIM), 0, add.length(), X);
            add.setSpan(new RelativeSizeSpan(0.86f), 0, add.length(), X);
            h.added = add.length();
            ed.insert(he - 1, add); // ahead of the header's line break
        } else {
            if (h.added > 0 && he - 1 - h.added >= hs) ed.delete(he - 1 - h.added, he - 1);
            he = ed.getSpanEnd(h);
            CharSequence back = h.folded;
            h.folded = null; h.added = 0;
            ed.insert(he, back);
        }
    }

    /** Puts "Watch ▶" at the end of every turn's header. */
    static void addWatch(SpannableStringBuilder sb) {
        for (Hit h : sb.getSpans(0, sb.length(), Hit.class)) {
            int at = sb.getSpanEnd(h) - 1; // ahead of the header's line break
            if (h.kind != H_TURN || !h.a.matches("\\d+") || at < 0 || sb.charAt(at) != '\n') continue;
            SpannableStringBuilder w = new SpannableStringBuilder("   Watch ▶");
            w.setSpan(new ForegroundColorSpan(0xFF9DBDFF), 0, w.length(), X);
            w.setSpan(new StyleSpan(Typeface.BOLD), 0, w.length(), X);
            w.setSpan(new Hit(H_WATCH, h.a, null), 2, w.length(), X);
            sb.insert(at, w);
        }
    }

    /** Where a turn's header starts in the log, or -1. */
    static int turnAt(CharSequence t, int turn) {
        if (t instanceof Spanned) for (Hit h : ((Spanned) t).getSpans(0, t.length(), Hit.class))
            if (h.kind == H_TURN && h.a.equals(String.valueOf(turn))) return ((Spanned) t).getSpanStart(h);
        return -1;
    }

    /** The turn this place in the log belongs to (0 = before turn 1). */
    static int turnOf(CharSequence t, int at) {
        int best = -1, turn = 0;
        if (t instanceof Spanned) for (Hit h : ((Spanned) t).getSpans(0, Math.min(at, t.length()), Hit.class)) {
            int st = ((Spanned) t).getSpanStart(h);
            if (h.kind == H_TURN && h.a.matches("\\d+") && st > best && st <= at) { best = st; turn = Integer.parseInt(h.a); }
        }
        return turn;
    }

    /** A log that was written out again from scratch is open everywhere: forget what was folded. */
    static void unfoldAll(CharSequence t) {
        if (!(t instanceof Spanned)) return;
        for (Hit h : ((Spanned) t).getSpans(0, t.length(), Hit.class)) { h.folded = null; h.added = 0; }
    }

    /** What a move does, for the sheet a tap on it opens: {title, text}. Its properties are coloured tags; the effect is a sentence under them. */
    static CharSequence[] moveText(String name, boolean champions) {
        Dex.Move d = Dex.move(Login.toId(name), champions);
        if (d == null) return new CharSequence[]{name, "No details for this move."};
        SpannableStringBuilder sb = new SpannableStringBuilder();
        tag(sb, d.type, Views.darken(Dex.typeColor(d.type), 0.78f), 0xFFFFFFFF);
        if (d.cat == 'P') tag(sb, "Physical", 0xFF8A3B24, 0xFFFFD9C7);
        else if (d.cat == 'S') tag(sb, "Special", 0xFF2F4A8A, 0xFFD3E0FF);
        else tag(sb, "Status", 0xFF4A515C, 0xFFE6E9EE);
        if (d.bp > 0) tag(sb, d.bp + " power", TAG_BG[0], TAG_FG[0]);
        try {
            int acc = Integer.parseInt(d.acc);
            int k = acc >= 100 ? 1 : acc >= 80 ? 3 : 2; // sure, risky, poor
            tag(sb, acc + "% accuracy", TAG_BG[k], TAG_FG[k]);
        } catch (RuntimeException e) { if (d.cat != '-') tag(sb, "never misses", TAG_BG[1], TAG_FG[1]); }
        if (d.prio != 0) { int k = d.prio > 0 ? 1 : 2; tag(sb, "priority " + (d.prio > 0 ? "+" : "−") + Math.abs(d.prio), TAG_BG[k], TAG_FG[k]); }
        if (d.target.equals("allAdjacentFoes")) tag(sb, "hits both opposing Pokémon", TAG_BG[0], TAG_FG[0]);
        else if (d.target.equals("allAdjacent")) tag(sb, "hits every other Pokémon", TAG_BG[0], TAG_FG[0]);
        if (!d.multihit.isEmpty()) tag(sb, "hits " + d.multihit.replace("-", " to ") + " times", TAG_BG[0], TAG_FG[0]);
        if (!d.desc.isEmpty()) {
            sb.append("\n\n");
            int s = sb.length();
            sb.append(d.desc);
            sb.setSpan(new ForegroundColorSpan(TEXT), s, sb.length(), X);
        }
        return new CharSequence[]{name, sb};
    }

    private static void tag(SpannableStringBuilder sb, String text, int bg, int fg) {
        if (sb.length() > 0) sb.append("  ");
        int s = sb.length();
        sb.append(text.replace(' ', '\u00A0'));
        sb.setSpan(new Chip(bg, fg, true), s, sb.length(), X);
    }

    // ---- the full log's additions (RichLog works them out; docs/battle-log.md lists them) ----
    private static final int[] BAND_BG = {0, 0xFF1D3A28, 0xFF3A1D22, 0xFF1F3558, 0xFF4A3414, 0xFF3F3722, 0xFF1F3A44, 0xFF4A2238, 0xFF22401F, 0xFF2C2440, 0xFF1E2C47};
    private static final int[] BAND_FG = {0, 0xFF7FD99A, 0xFFFF9A9A, 0xFFA9C6FF, 0xFFFFC98A, 0xFFE2CF9A, 0xFFA9E3EE, 0xFFFFB0CF, 0xFFA8E08F, 0xFFC9B6FF, 0xFF9DBDFF};
    private static final int ITEM = 0xFFE8C04A, RULE = 0xFF39414F;
    private static final int[] TAG_BG = {0xFF2A313D, 0xFF1D3A28, 0xFF44222A, 0xFF3D3418}, TAG_FG = {TEXT, 0xFF7FD99A, 0xFFFF9A9A, 0xFFE8C04A};

    /** A small tag after the text so far. Its spaces don't break: a tag is drawn as one piece. */
    private static void chip(SpannableStringBuilder sb, String text, int kind) {
        sb.append(' ');
        int s = sb.length();
        sb.append(text.replace(' ', '\u00A0'));
        int k = kind >= 0 && kind < TAG_BG.length ? kind : 0;
        sb.setSpan(new Chip(TAG_BG[k], TAG_FG[k], true), s, sb.length(), X);
    }

    private static void tagOut(SpannableStringBuilder sb, RichLog.Tag g) {
        switch (g.kind) {
            case RichLog.UP_GOOD: case RichLog.UP_BAD: {
                sb.append(' ');
                int s = sb.length();
                sb.append(g.text);
                span(sb, s, sb.length(), g.kind == RichLog.UP_GOOD ? GOOD : BAD);
                break;
            }
            case RichLog.PLAIN: sb.append(' ').append(g.text); break;
            case RichLog.BAR: {
                sb.append(' ');
                int s = sb.length();
                sb.append('\u00A0');
                sb.setSpan(new Bar(g.frac), s, sb.length(), X);
                break;
            }
            case RichLog.MOVE: case RichLog.MOVE_X: {
                sb.append(' ');
                int s = sb.length();
                sb.append(g.text.replace(' ', '\u00A0'));
                sb.setSpan(new MoveChip(Views.darken(Dex.typeColor(g.type), 0.78f), null, g.kind == RichLog.MOVE_X, false), s, sb.length(), X);
                sb.setSpan(new Hit(H_MOVE, g.text, null), s, sb.length(), X);
                break;
            }
            default: chip(sb, g.text, g.kind);
        }
    }

    /** Is the name at i one of the other side's? ("the opposing X", or the other player's "sent out X" / "withdrew X".) */
    private static boolean foeAt(String t, int i) {
        String myName = ctx.mine().name;
        boolean theirs = (t.contains(" sent out ") || t.contains(" withdrew ")) && (myName.isEmpty() || !t.startsWith(myName + " "));
        return theirs || t.substring(Math.max(0, i - 9), i).toLowerCase(java.util.Locale.ROOT).endsWith("opposing ");
    }

    private static int find(String t, String w, int from, boolean anyCase) {
        if (w == null || w.isEmpty()) return -1;
        String a = anyCase ? t.toLowerCase(java.util.Locale.ROOT) : t, b = anyCase ? w.toLowerCase(java.util.Locale.ROOT) : w;
        for (int i = a.indexOf(b, from); i >= 0; i = a.indexOf(b, i + 1)) {
            int end = i + b.length();
            if ((i > 0 && Character.isLetterOrDigit(a.charAt(i - 1))) || (end < a.length() && Character.isLetterOrDigit(a.charAt(end)))) continue;
            return i;
        }
        return -1;
    }

    /** The note's restyling of this line's own text, then its additions after it. Returns the line's new end. */
    private static int decorate(SpannableStringBuilder sb, int s, int e, String t, RichLog.Note n, boolean lastLine, boolean[] iconDone, boolean small) {
        boolean bracket = t.startsWith("[") && t.endsWith("]");
        int sideCol = t.toLowerCase(java.util.Locale.ROOT).contains("opposing ") ? FOE : ME;
        if (bracket) span(sb, s, e, sideCol); // an ability's line, in its owner's colour
        for (String[] w : n.sideWords) {
            int i = find(t, w[0], 0, false);
            if (i >= 0) span(sb, s + i, s + i + w[0].length(), w[1].equals("0") ? ME : FOE);
        }
        for (String it : n.italic) {
            int i = find(t, it, 0, false);
            if (i < 0 || n.dotted.contains(it)) continue;
            sb.setSpan(new StyleSpan(Typeface.ITALIC), s + i, s + i + it.length(), X);
            sb.setSpan(new ForegroundColorSpan(ITEM), s + i, s + i + it.length(), X);
        }
        boolean[] struck = new boolean[t.length()];
        for (String[] w : n.strike) {
            boolean name = !w[1].equals("-1");
            for (int i = find(t, w[0], 0, !name); i >= 0; i = find(t, w[0], i + 1, !name)) {
                if (name && foeAt(t, i) != w[1].equals("1")) continue;
                if (struck[i]) continue;
                boolean dotted = false;
                for (String d : n.dotted) if (d.equalsIgnoreCase(w[0])) dotted = true;
                if (!dotted) sb.setSpan(new android.text.style.StrikethroughSpan(), s + i, s + i + w[0].length(), X);
                for (int k = i; k < i + w[0].length(); k++) struck[k] = true;
            }
        }
        for (String d : n.dotted) { // new information: a dotted underline
            int i = find(t, d, 0, false);
            if (i < 0) continue;
            boolean item = n.italic.contains(d);
            sb.setSpan(new Dotted(item ? ITEM : sideCol, item, struck[i]), s + i, s + i + d.length(), X);
        }
        if (n.hue >= 0) {
            java.util.regex.Matcher m = LOST.matcher(t);
            if (m.find()) span(sb, s + m.start(1), s + m.end(1), n.hue == 0 ? GOOD : n.hue == 1 ? 0xFFE0B030 : BAD);
        }
        int shift = 0;
        if (n.icon != null && !iconDone[0]) { // the Pokémon's icon ahead of its name
            int at = -1;
            for (String nm : n.iconAt) { at = find(t, nm, 0, false); if (at >= 0) break; }
            android.graphics.Bitmap bmp = at < 0 ? null : Icons.now(n.icon);
            if (bmp != null) {
                sb.insert(s + at, "\uFFFC");
                sb.setSpan(new Icon(bmp), s + at, s + at + 1, X);
                shift = 1;
                iconDone[0] = true;
            }
        }
        // ---- additions, after the sentence ----
        if (n.target != null && USED.matcher(t).find()) {
            sb.append(" → ");
            int x = sb.length();
            sb.append(n.target);
            span(sb, x, sb.length(), n.targetSide == 0 ? ME : FOE);
        }
        boolean anchored = false;
        for (RichLog.Tag g : n.tags) {
            // The sentence and its multiplier always agree, whichever of the two knew the target's types better.
            if (g.text.equals("2×") && t.contains("extremely effective")) g = new RichLog.Tag("4×", g.kind);
            else if (g.text.equals("½×") && t.contains("mostly ineffective")) g = new RichLog.Tag("¼×", g.kind);
            if (g.ifAbsent && t.toLowerCase(java.util.Locale.ROOT).contains(g.text.toLowerCase(java.util.Locale.ROOT))) continue;
            if (g.anchor != null) { if (t.contains(g.anchor)) { tagOut(sb, g); anchored = true; } }
            else if (lastLine) tagOut(sb, g);
        }
        if (lastLine && n.right != null) {
            sb.append(' ');
            int x = sb.length();
            sb.append('\u00A0');
            sb.setSpan(new RightGroup(n.right, n.bar), x, sb.length(), X); // keeps the room; RightNote draws it at the edge
            sb.setSpan(new RightNote(n.right, n.bar, small ? SMALL : 1f), s, sb.length(), X);
        }
        return sb.length();
    }

    /** What holds for the whole line: the room for the edge, the indent of a nested line, the edge and the band. */
    private static void lineSpans(SpannableStringBuilder sb, int s, int e, RichLog.Note n, boolean small, boolean noBand) {
        sb.setSpan(new LeadingMarginSpan.Standard(dp(7)), s, e, X);
        if (n == null) return;
        if (n.depth > 0) {
            sb.setSpan(new LeadingMarginSpan.Standard(dp(13) * n.depth), s, e, X);
            sb.setSpan(new Tree(n.depth, small), s, e, X);
        }
        if (n.band != 0 && !noBand) sb.setSpan(new Fill(BAND_BG[n.band]), s, e, X);
        if (n.side >= 0) sb.setSpan(new Edge(n.side == 0 ? ME : FOE), s, e, X);
    }

    /** Lines the log adds on its own: the end-of-turn rule, the order, the time, estimate and range notes, a band. */
    private static void extras(SpannableStringBuilder sb, List<RichLog.Extra> xs) {
        for (RichLog.Extra x : xs) {
            int s = sb.length();
            boolean indent = true;
            switch (x.kind) {
                case RichLog.X_DIVIDER:
                    sb.append("END OF TURN");
                    sb.setSpan(new RelativeSizeSpan(0.72f), s, sb.length(), X);
                    sb.setSpan(new ForegroundColorSpan(DIM), s, sb.length(), X);
                    sb.setSpan(new android.text.style.ScaleXSpan(1.12f), s, sb.length(), X);
                    indent = false;
                    break;
                case RichLog.X_ORDER: {
                    sb.append("Order: ");
                    sb.setSpan(new ForegroundColorSpan(DIM), s, sb.length(), X);
                    for (int i = 0; i < x.names.size(); i++) {
                        if (i > 0) { int q = sb.length(); sb.append(" › "); sb.setSpan(new ForegroundColorSpan(DIM), q, sb.length(), X); }
                        int q = sb.length();
                        sb.append(x.names.get(i)[0]);
                        span(sb, q, sb.length(), x.names.get(i)[1].equals("0") ? ME : FOE);
                    }
                    sb.setSpan(new RelativeSizeSpan(SMALL), s, sb.length(), X);
                    break;
                }
                case RichLog.X_TIMING:
                    sb.append(x.text);
                    sb.setSpan(new ForegroundColorSpan(DIM), s, sb.length(), X);
                    sb.setSpan(new RelativeSizeSpan(SMALL), s, sb.length(), X);
                    indent = false;
                    break;
                case RichLog.X_TAGS: case RichLog.X_RANGE: {
                    if (!x.text.isEmpty()) sb.append(x.text);
                    boolean first = x.text.isEmpty();
                    for (RichLog.Tag g : x.tags) {
                        int q = sb.length();
                        tagOut(sb, g);
                        if (first) { sb.delete(q, q + 1); first = false; } // no space ahead of the line's first tag
                    }
                    sb.setSpan(new RelativeSizeSpan(SMALL), s, sb.length(), X);
                    break;
                }
                case RichLog.X_BAND:
                    sb.append(x.text);
                    span(sb, s, sb.length(), BAND_FG[x.band]);
                    indent = false;
                    break;
                default: continue;
            }
            sb.append('\n');
            int e = sb.length();
            sb.setSpan(new LeadingMarginSpan.Standard(dp(7) + (indent ? dp(12) : 0)), s, e, X);
            if (x.kind == RichLog.X_DIVIDER) sb.setSpan(new Rule(), s, e, X);
            if (x.band != 0) sb.setSpan(new Fill(BAND_BG[x.band]), s, e, X);
            if (x.side >= 0) sb.setSpan(new Edge(x.side == 0 ? ME : FOE), s, e, X);
        }
    }

    /** A band behind the whole line (a faint, the weather, a Mega Evolution, the result). */
    static final class Fill implements LineBackgroundSpan {
        private final int color;
        Fill(int color) { this.color = color; }
        @Override public void drawBackground(Canvas c, Paint p, int left, int right, int top, int baseline, int bottom, CharSequence text, int start, int end, int lineNumber) {
            int old = p.getColor(); Paint.Style st = p.getStyle();
            p.setStyle(Paint.Style.FILL);
            p.setColor(color);
            c.drawRect(left, top, right, bottom, p);
            p.setColor(old); p.setStyle(st);
        }
    }

    /** The side's colour down the left of an action and what follows from it. */
    static final class Edge implements LineBackgroundSpan {
        private final int color;
        Edge(int color) { this.color = color; }
        @Override public void drawBackground(Canvas c, Paint p, int left, int right, int top, int baseline, int bottom, CharSequence text, int start, int end, int lineNumber) {
            int old = p.getColor(); Paint.Style st = p.getStyle();
            p.setStyle(Paint.Style.FILL);
            p.setColor(color);
            c.drawRect(left, top, left + dp(3), bottom, p);
            p.setColor(old); p.setStyle(st);
        }
    }

    /** The guide lines of a nested line: one per level, at that level's indent. */
    static final class Tree implements LineBackgroundSpan {
        private final int depth; private final boolean small;
        Tree(int depth, boolean small) { this.depth = depth; this.small = small; }
        @Override public void drawBackground(Canvas c, Paint p, int left, int right, int top, int baseline, int bottom, CharSequence text, int start, int end, int lineNumber) {
            int old = p.getColor(); Paint.Style st = p.getStyle();
            p.setStyle(Paint.Style.FILL);
            p.setColor(RULE);
            for (int k = 1; k <= depth; k++) {
                float x = left + dp(7) + (small ? dp(12) : 0) + dp(13) * k - dp(7);
                c.drawRect(x, top, x + Math.max(1, dp(1)), bottom, p);
            }
            p.setColor(old); p.setStyle(st);
        }
    }

    /** The dashed rule above "END OF TURN". */
    static final class Rule implements LineBackgroundSpan, LineHeightSpan {
        @Override public void chooseHeight(CharSequence text, int start, int end, int spanstartv, int lineHeight, Paint.FontMetricsInt fm) {
            fm.ascent -= dp(4); fm.top -= dp(4);
        }
        @Override public void drawBackground(Canvas c, Paint p, int left, int right, int top, int baseline, int bottom, CharSequence text, int start, int end, int lineNumber) {
            Paint q = new Paint();
            q.setColor(RULE);
            q.setStyle(Paint.Style.STROKE);
            q.setStrokeWidth(Math.max(1, dp(1)));
            q.setPathEffect(new android.graphics.DashPathEffect(new float[]{dp(4), dp(3)}, 0));
            float y = top + dp(3);
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(left, y);
            path.lineTo(right, y);
            c.drawPath(path, q);
        }
    }

    /** A move in its type colour with, inside the same box, its type, category, power and priority; crossed out when it did nothing. */
    static final class MoveChip extends android.text.style.ReplacementSpan {
        private final int bg; private final String info; private final boolean struck, dotted;
        MoveChip(int bg, String info, boolean struck, boolean dotted) { this.bg = bg; this.info = info == null || info.isEmpty() ? null : info; this.struck = struck; this.dotted = dotted; }
        private Paint name(Paint p) {
            Paint q = new Paint(p);
            q.setFakeBoldText(false);
            q.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            q.setTextSize(p.getTextSize() * 0.92f);
            return q;
        }
        private Paint small(Paint p) {
            Paint q = new Paint(p);
            q.setFakeBoldText(false);
            q.setTypeface(Typeface.DEFAULT);
            q.setTextSize(p.getTextSize() * 0.78f);
            return q;
        }
        private float width(Paint p, CharSequence t, int s, int e) {
            return name(p).measureText(t, s, e) + (info == null ? 0 : p.getTextSize() * 0.35f + small(p).measureText(info)) + p.getTextSize() * 0.7f;
        }
        @Override public int getSize(Paint p, CharSequence t, int s, int e, Paint.FontMetricsInt fm) { return Math.round(width(p, t, s, e)); }
        @Override public void draw(Canvas c, CharSequence t, int s, int e, float x, int top, int y, int bottom, Paint p) {
            Paint q = name(p);
            float pad = p.getTextSize() * 0.35f, w = width(p, t, s, e), nw = q.measureText(t, s, e);
            Paint.FontMetrics fm = q.getFontMetrics();
            q.setColor(bg);
            q.setStyle(Paint.Style.FILL);
            c.drawRoundRect(x, y + fm.ascent * 0.98f, x + w, y + fm.descent * 0.9f, pad * 0.9f, pad * 0.9f, q);
            q.setColor(0xFFFFFFFF);
            c.drawText(t, s, e, x + pad, y, q);
            if (info != null) {
                Paint k = small(p);
                k.setColor(0xECFFFFFF);
                c.drawText(info, x + pad + nw + pad, y, k);
            }
            Paint ln = new Paint(Paint.ANTI_ALIAS_FLAG);
            ln.setColor(0xFFFFFFFF);
            ln.setStyle(Paint.Style.STROKE);
            ln.setStrokeWidth(Math.max(1f, p.getTextSize() * 0.09f));
            if (struck) { float my = y + fm.ascent * 0.33f; c.drawLine(x + pad * 0.6f, my, x + w - pad * 0.6f, my, ln); }
            if (dotted) {
                ln.setPathEffect(new android.graphics.DashPathEffect(new float[]{p.getTextSize() * 0.14f, p.getTextSize() * 0.14f}, 0));
                android.graphics.Path path = new android.graphics.Path();
                path.moveTo(x + pad, y + fm.descent * 0.45f);
                path.lineTo(x + pad + nw, y + fm.descent * 0.45f);
                c.drawPath(path, ln);
            }
        }
    }

    /** A word with a dotted underline (an item or ability seen for the first time); also crossed out when the item is used up at once. */
    static final class Dotted extends android.text.style.ReplacementSpan {
        private final int color; private final boolean italic, struck;
        Dotted(int color, boolean italic, boolean struck) { this.color = color; this.italic = italic; this.struck = struck; }
        private Paint tp(Paint p) { Paint q = new Paint(p); if (italic) q.setTextSkewX(-0.2f); q.setColor(color); return q; }
        @Override public int getSize(Paint p, CharSequence t, int s, int e, Paint.FontMetricsInt fm) { return Math.round(tp(p).measureText(t, s, e)); }
        @Override public void draw(Canvas c, CharSequence t, int s, int e, float x, int top, int y, int bottom, Paint p) {
            Paint q = tp(p);
            float w = q.measureText(t, s, e);
            c.drawText(t, s, e, x, y, q);
            Paint ln = new Paint(Paint.ANTI_ALIAS_FLAG);
            ln.setColor(color);
            ln.setStyle(Paint.Style.STROKE);
            ln.setStrokeWidth(Math.max(1f, p.getTextSize() * 0.08f));
            if (struck) c.drawLine(x, y + q.getFontMetrics().ascent * 0.33f, x + w, y + q.getFontMetrics().ascent * 0.33f, ln);
            ln.setPathEffect(new android.graphics.DashPathEffect(new float[]{p.getTextSize() * 0.14f, p.getTextSize() * 0.14f}, 0));
            android.graphics.Path path = new android.graphics.Path();
            float uy = y + q.getFontMetrics().descent * 0.55f;
            path.moveTo(x, uy);
            path.lineTo(x + w, uy);
            c.drawPath(path, ln);
        }
    }

    /** A Pokémon's icon ahead of its name, drawn sharp (never faded) at the text's height. */
    static final class Icon extends android.text.style.ReplacementSpan {
        private final android.graphics.Bitmap bmp;
        Icon(android.graphics.Bitmap bmp) { this.bmp = bmp; }
        @Override public int getSize(Paint p, CharSequence t, int s, int e, Paint.FontMetricsInt fm) { return Math.round(p.getTextSize() * 1.75f); }
        @Override public void draw(Canvas c, CharSequence t, int s, int e, float x, int top, int y, int bottom, Paint p) {
            android.graphics.Rect r = new android.graphics.Rect();
            p.getTextBounds("0", 0, 1, r);
            float h = p.getTextSize() * 1.25f, w = h * bmp.getWidth() / Math.max(1, bmp.getHeight()), mid = y - r.height() / 2f - p.getTextSize() * 0.1f;
            Paint q = new Paint();
            q.setFilterBitmap(false);
            c.drawBitmap(bmp, null, new android.graphics.RectF(x, mid - h / 2, x + w, mid + h / 2), q);
        }
    }

    /** The room at the end of a line for what is left after a hit ("129/143" or "22% left", then the HP bar): RightNote draws it. */
    static final class RightGroup extends android.text.style.ReplacementSpan {
        private final String label; private final float frac;
        RightGroup(String label, float frac) { this.label = label; this.frac = frac; }
        static Paint tp(Paint p, float scale) {
            Paint q = new Paint(p);
            q.setFakeBoldText(false);
            q.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            q.setTextSize(p.getTextSize() * scale);
            q.setColor(TEXT);
            return q;
        }
        static float width(Paint q, String label, float frac) { return q.measureText(label) + q.getTextSize() * (frac >= 0 ? 3.05f : 0.1f); }
        @Override public int getSize(Paint p, CharSequence t, int s, int e, Paint.FontMetricsInt fm) { return Math.round(width(tp(p, 1f), label, frac)); }
        @Override public void draw(Canvas c, CharSequence t, int s, int e, float x, int top, int y, int bottom, Paint p) { }
    }

    /** Draws what is left after a hit flush with the right edge, on the last line of its paragraph (where RightGroup kept room). */
    static final class RightNote implements LineBackgroundSpan {
        private final String label; private final float frac, scale;
        RightNote(String label, float frac, float scale) { this.label = label; this.frac = frac; this.scale = scale; }
        @Override public void drawBackground(Canvas c, Paint p, int left, int right, int top, int baseline, int bottom, CharSequence text, int start, int end, int lineNumber) {
            if (!(text instanceof Spanned)) return;
            int pe = ((Spanned) text).getSpanEnd(this);
            if (end < pe && !(end == pe - 1 && text.charAt(end) == '\n')) return; // not the paragraph's last line
            Paint q = RightGroup.tp(p, scale);
            float w = RightGroup.width(q, label, frac), x0 = right - w;
            c.drawText(label, x0, baseline, q);
            if (frac < 0) return;
            android.graphics.Rect r = new android.graphics.Rect();
            q.getTextBounds("0", 0, 1, r);
            float ts = q.getTextSize(), bw = ts * 2.6f, h = ts * 0.4f, mid = baseline - r.height() / 2f, bx = right - bw;
            Paint k = new Paint(Paint.ANTI_ALIAS_FLAG);
            k.setColor(RULE);
            c.drawRoundRect(bx, mid - h / 2, bx + bw, mid + h / 2, h / 2, h / 2, k);
            if (frac > 0) {
                k.setColor(frac > 0.5f ? GOOD : frac > 0.2f ? 0xFFE0B030 : BAD);
                c.drawRoundRect(bx, mid - h / 2, bx + Math.max(h, bw * frac), mid + h / 2, h / 2, h / 2, k);
            }
        }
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
