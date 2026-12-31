package dev.showdown.lite;

import static dev.showdown.lite.Views.dp;
import android.content.SharedPreferences;
import java.util.Arrays;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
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
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** Reports, game plans, the focus, the battle review and the notes on opposing Pokémon (see Ledger). Drawn into MainActivity's page column. */
final class ReportPages {
    private final MainActivity act;
    private final SharedPreferences prefs;

    ReportPages(MainActivity act, SharedPreferences prefs) {
        this.act = act;
        this.prefs = prefs;
    }

    // ================= reports and game plans (see Ledger) =================
    final Ledger.Filter repFilter = new Ledger.Filter();
    final java.util.Set<String> repOpen = new java.util.HashSet<>(); // sections showing every row
    boolean repToughest, repMoves, repFoeMoves, backfilling;
    boolean repCurrent = true; // reports start on the team in use, as its six Pokémon are now
    static long firstTime(List<History.E> newestFirst) { return newestFirst.get(newestFirst.size() - 1).time; }

    int repTab; // Reports' view: 0 Summary, 1 Your team, 2 Opponents, 3 Sets
    boolean repVerFromCur; // the version in view was picked from the current-six view: unpicking it goes back there
    String planId = "";


    static int pctInk(Ledger.WL wl) {
        if (wl.n < 3) return Emerald.DIM; // too few battles to call it good or bad
        int p = wl.pct();
        return p >= 60 ? Emerald.good() : p < 40 ? Emerald.bad() : Emerald.dark ? Emerald.TTL : Emerald.NAVY;
    }

    /** A row of Pokémon icons. */
    LinearLayout monIcons(List<String> species, int w, int h) {
        LinearLayout r = Emerald.hrow(act);
        for (String sp : species) {
            ImageView iv = new ImageView(act);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            Icons.load(iv, sp);
            iv.setContentDescription(sp);
            r.addView(iv, new LinearLayout.LayoutParams(dp(w), dp(h)));
        }
        return r;
    }

    /** A table cell: the win rate over "won of played", or a dash when there were none. */
    View statCell(Ledger.WL wl) {
        LinearLayout c = new LinearLayout(act);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView a = Views.text(act, wl.n == 0 ? "–" : wl.pct() + "%", 14, wl.n == 0 ? Emerald.DIM : pctInk(wl), true);
        a.setGravity(Gravity.CENTER);
        c.addView(a);
        if (wl.n > 0) {
            TextView b = Views.text(act, wl.w + "/" + wl.n, 11, Emerald.DIM, false);
            b.setGravity(Gravity.CENTER);
            c.addView(b);
        }
        c.setContentDescription(wl.n == 0 ? "none" : "won " + wl.w + " of " + wl.n);
        return c;
    }

    static final int CELL = 62;

    /** The column titles over a table's cells. */
    View statHead(String... cols) { return statHead(CELL, cols); }

    View statHead(int cell, String... cols) {
        LinearLayout r = Emerald.hrow(act);
        r.addView(new View(act), MainActivity.textWeight());
        for (String s : cols) {
            TextView t = Views.text(act, s, 11, Emerald.DIM, true);
            t.setGravity(Gravity.CENTER);
            r.addView(t, new LinearLayout.LayoutParams(dp(cell), -2));
        }
        return r;
    }

    LinearLayout statRow(List<String> icons, CharSequence name, Ledger.WL... cells) {
        LinearLayout r = Emerald.hrow(act);
        r.setMinimumHeight(dp(44));
        r.addView(monIcons(icons, 36, 32));
        TextView n = Views.text(act, name, 13.5f, Emerald.TTL, false); // wraps between words: a long name is never cut off
        n.setPadding(dp(6), 0, dp(4), 0);
        r.addView(n, MainActivity.textWeight());
        Views.fitWords(n); // "Amoonguss" in a three-column row: smaller, not broken across two lines
        for (Ledger.WL wl : cells) r.addView(statCell(wl), new LinearLayout.LayoutParams(dp(CELL), -2));
        return r;
    }

    /** A report card: a title, an optional line under it, and rows; past `first` rows a link shows the rest. */
    LinearLayout section(String key, String title, String sub) {
        LinearLayout w = Emerald.win(act);
        w.setTag(key);
        w.addView(Emerald.label(act, title));
        if (sub != null) {
            TextView s = Emerald.dim(act, sub, 12.5f);
            s.setSingleLine(false);
            w.addView(s, Views.full(-1, 2));
        }
        return w;
    }

    void sectionRows(LinearLayout w, List<View> rows, int first) {
        String key = (String) w.getTag();
        boolean open = repOpen.contains(key);
        int most = 60; // hundreds of rows would make the page slow to draw and no easier to read
        for (int i = 0; i < rows.size() && i < (open ? most : first); i++) w.addView(rows.get(i), Views.full(-1, 4));
        if (rows.size() > first) {
            TextView more = Views.text(act, open ? "Show fewer" : rows.size() > most ? "Show " + most + " of " + rows.size() : "Show all " + rows.size(), 13.5f, Emerald.dark ? Emerald.VAL : Emerald.NAVY, true);
            more.setGravity(Gravity.CENTER);
            more.setBackground(Emerald.rowRipple());
            more.setOnClickListener(v -> { if (!repOpen.remove(key)) repOpen.add(key); act.builtMode = -1; act.refresh(); });
            w.addView(more, Views.full(40, 6));
        }
    }

    // ------------------------------------------------------------------ at a glance

    /** A part of the glance: its name and, under it, which battles it is about. */
    private void glanceHead(String title, String scope) {
        TextView t = Views.text(act, title, 15, Emerald.dark ? Emerald.TTL : Emerald.NAVY, true);
        t.setPadding(dp(4), 0, dp(4), 0);
        act.homeCol.addView(t, Views.full(-1, 14));
        TextView sc = Emerald.dim(act, scope, 12);
        sc.setSingleLine(false);
        sc.setPadding(dp(4), 0, dp(4), 0);
        act.homeCol.addView(sc, Views.full(-1, 0));
    }

    /**
     * One line of the glance: icons (or none), a name with the detail under it, the figure at the right, and a
     * chevron when a tap leads somewhere. Rows are plain lines in one card, split by hairlines: no tile in a card.
     */
    private LinearLayout glanceRow(LinearLayout card, View icons, CharSequence title, CharSequence sub, CharSequence figure, View.OnClickListener l) {
        if (card.getChildCount() > 0) {
            View line = new View(act);
            line.setBackgroundColor(Emerald.dark ? 0xFF2A313C : Emerald.DIVIDER);
            card.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) / 2)));
        }
        LinearLayout row = Emerald.hrow(act);
        row.setMinimumHeight(dp(52));
        row.setPadding(dp(2), dp(7), dp(2), dp(7));
        if (icons != null) {
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(-2, -2);
            ip.rightMargin = dp(8);
            row.addView(icons, ip);
        }
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = Views.text(act, "", 14.5f, Emerald.dark ? Emerald.TTL : Emerald.NAVY, true);
        t.setText(title);
        col.addView(t);
        if (sub != null && sub.length() > 0) {
            TextView st = Emerald.dim(act, "", 12.5f);
            st.setText(sub);
            st.setSingleLine(false);
            col.addView(st, Views.full(-1, 1));
        }
        row.addView(col, MainActivity.textWeight());
        if (figure != null) {
            TextView f = Views.text(act, "", 17, Emerald.dark ? Emerald.TTL : Emerald.NAVY, true);
            f.setText(figure);
            f.setPadding(dp(10), 0, 0, 0);
            row.addView(f);
        }
        if (l != null) {
            LinearLayout.LayoutParams chp = new LinearLayout.LayoutParams(dp(18), dp(18));
            chp.leftMargin = dp(4);
            row.addView(Views.chevron(act, Emerald.DIM), chp);
            row.setBackground(Emerald.rowRipple());
            row.setClickable(true);
            row.setOnClickListener(l);
        }
        card.addView(row, Views.full(-1, 0));
        return row;
    }

    private static CharSequence inked(String s, int ink) {
        SpannableStringBuilder sb = new SpannableStringBuilder(s);
        sb.setSpan(new ForegroundColorSpan(ink), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sb;
    }

    /** "Best lead" with a small grey "early · 5 games" after it when the sample is small. */
    private static CharSequence withSample(String title, int n) {
        String tag = Glance.sample(n);
        if (tag.isEmpty()) return title;
        SpannableStringBuilder sb = new SpannableStringBuilder(title + "   " + tag);
        int at = title.length() + 3;
        sb.setSpan(new ForegroundColorSpan(Emerald.DIM), at, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new RelativeSizeSpan(0.8f), at, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new StyleSpan(Typeface.NORMAL), at, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sb;
    }

    /**
     * Reports → Summary opens with this, in two parts that say what they cover (see Glance). "These battles"
     * follows the filters above: the last 20, the best lead, the toughest Pokémon brought against you. "Your
     * training" is about you whatever is filtered: the rating, the week's calls, what waits for review, the focus.
     */
    private void glance(List<History.E> list, Ledger.Report r, String scope) {
        int link = Emerald.dark ? Emerald.VAL : Emerald.NAVY;

        glanceHead("These battles", scope);
        LinearLayout w = Emerald.win(act);
        boolean[] last = Glance.last(list);
        int won = 0;
        for (boolean x : last) if (x) won++;
        if (last.length == 0) glanceRow(w, null, "Last 20", "None won or lost yet", "–", null);
        else {
            Ledger.WL wl = new Ledger.WL();
            wl.n = last.length; wl.w = won;
            glanceRow(w, null, last.length == Glance.LAST ? "Last 20" : last.length == 1 ? "Last battle" : "Last " + last.length,
                    won + " won, " + (last.length - won) + " lost", inked(wl.pct() + "%", pctInk(wl)), null);
            // one mark a battle, oldest on the left: a win is filled, a loss is hollow, so they read without colour
            LinearLayout strip = new LinearLayout(act);
            for (int i = 0; i < Glance.LAST; i++) {
                View m = new View(act);
                if (i < last.length) {
                    GradientDrawable g = Views.round(last[i] ? Emerald.good() : 0, 5);
                    if (!last[i]) g.setStroke(dp(1.5f), Emerald.bad());
                    m.setBackground(g);
                }
                LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(0, dp(10), 1);
                if (i > 0) mp.leftMargin = dp(3);
                strip.addView(m, mp);
            }
            strip.setContentDescription(won + " won, " + (last.length - won) + " lost, oldest first");
            LinearLayout.LayoutParams sp = Views.full(10, 0);
            sp.bottomMargin = dp(9);
            sp.leftMargin = sp.rightMargin = dp(2);
            w.addView(strip, sp);
        }
        Ledger.Pair lead = Glance.bestLead(r);
        if (lead == null) glanceRow(w, null, "Best lead", "No pair has led " + Glance.MIN + " battles yet", "–", null);
        else glanceRow(w, monIcons(Arrays.asList(lead.a, lead.b), 30, 26), withSample("Best lead", lead.wl.n),
                lead.a + " + " + lead.b + "\nwon " + lead.wl.w + " of " + lead.wl.n, inked(lead.wl.pct() + "%", pctInk(lead.wl)),
                v -> { repTab = 1; repChanged(); act.homeScroll.scrollTo(0, 0); });
        Ledger.Mon foe = Glance.toughest(r);
        if (foe == null) {
            boolean any = false;
            for (Ledger.Mon m : r.foes) if (m.brought.n >= Glance.MIN) any = true;
            glanceRow(w, null, "Toughest brought", any ? "Nothing you do worse against than your " + r.all.pct() + "% overall" : "Nothing brought against you " + Glance.MIN + " times yet", "–", null);
        } else glanceRow(w, monIcons(java.util.Collections.singletonList(foe.name), 30, 26), withSample("Toughest brought", foe.brought.n),
                foe.name + "\nwon " + foe.brought.w + " of the " + foe.brought.n + " it came to", inked(foe.brought.pct() + "%", pctInk(foe.brought)),
                v -> { repTab = 2; repToughest = true; repChanged(); act.homeScroll.scrollTo(0, 0); });
        act.addWin(w, 8);

        glanceHead("Your training", "All your battles, whatever is filtered above");
        LinearLayout t = Emerald.win(act);
        Glance.Elo el = Glance.elo(History.all(prefs));
        if (el == null) glanceRow(t, null, "Elo", "No rated battles yet", "–", null);
        else {
            SpannableStringBuilder fig = new SpannableStringBuilder(String.valueOf(el.now));
            if (el.over > 0) {
                int at = fig.length();
                fig.append("  " + (el.change > 0 ? "+" : el.change < 0 ? "−" : "±") + Math.abs(el.change));
                fig.setSpan(new ForegroundColorSpan(el.change > 0 ? Emerald.good() : el.change < 0 ? Emerald.bad() : Emerald.DIM), at, fig.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                fig.setSpan(new RelativeSizeSpan(0.78f), at, fig.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            glanceRow(t, null, "Elo", Formats.name(el.format).replaceFirst("^Champions · ", "") + (el.over == 0 ? "" : " · last " + el.over + (el.over == 1 ? " battle" : " battles")), fig,
                    v -> act.go(MainActivity.M_ACCOUNT));
        }
        int[] calls = Glance.calls(Train.load(act), System.currentTimeMillis() - 7L * 86_400_000L);
        glanceRow(t, null, "Calls right", calls[1] == 0 ? "No graded calls in the last 7 days" : calls[0] + " of " + calls[1] + " graded in 7 days",
                calls[1] == 0 ? "–" : Math.round(100f * calls[0] / calls[1]) + "%", v -> act.trainCalls.showScorecard());
        int review = Glance.toReview(History.all(prefs), act.historyPages.histFmt);
        glanceRow(t, null, "To review", review == 0 ? "Nothing is waiting" : "Losses with no reason given, starred turns not opened",
                review == 0 ? "None" : inked(String.valueOf(review), link), v -> { act.historyPages.histResult = 3; act.go(MainActivity.M_HISTORY); });
        if (Focus.on(prefs)) {
            String[] fl = focusLines();
            LinearLayout fr = glanceRow(t, null, inked("Today's focus", Emerald.dark ? C_FOCUS : Emerald.NAVY), null, null, v -> pickFocus());
            // the focus itself reads as the row's main text, under its name; then how today went with it
            LinearLayout fcol = (LinearLayout) fr.getChildAt(0);
            fcol.addView(Views.text(act, fl[0], 14.5f, Emerald.dark ? Emerald.TTL : Emerald.NAVY, false), Views.full(-1, 1));
            TextView fs = Emerald.dim(act, fl[1], 12.5f);
            fs.setSingleLine(false);
            fcol.addView(fs, Views.full(-1, 1));
            fr.setContentDescription("Today's focus: " + fl[0] + ". " + fl[1] + ". Tap to change.");
        }
        act.addWin(t, 8);
    }

    /** A filter pill: outlined and tinted when it narrows the report. */
    /**
     * Two versions of a team side by side: record and win rate, the same for the battles where each changed
     * Pokémon was brought (where a change to it shows most), and in plain words whether the gap is more than luck.
     */
    void compareVersions(String whenA, List<History.E> a, String whenB, List<History.E> b, List<String> changes) {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        for (String c : changes) {
            TextView ct = Views.text(act, c, 13.5f, Emerald.TTL, false);
            box.addView(ct, Views.full(-1, 2));
        }
        LinearLayout head = Emerald.hrow(act);
        head.addView(new View(act), MainActivity.textWeight());
        for (String h : new String[]{"Before", "After"}) {
            TextView t = Emerald.dim(act, h, 12.5f);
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
        TextView vt = Views.text(act, verdict, 14, Emerald.TTL, true);
        box.addView(vt, Views.full(-1, 14));
        TextView note = Emerald.dim(act, "Other things changed between the two as well: who you faced, and how you played.", 12.5f);
        note.setSingleLine(false);
        box.addView(note, Views.full(-1, 4));
        ScrollView sv = new ScrollView(act);
        sv.addView(box);
        new Sheet(act).setTitle("Did the change help?").setView(sv).setPositiveButton("Close", null).show();
    }

    /** A row of the comparison: what, before, after. size: the values' text size (0 = the usual). better: 1 paints the second green, -1 red. */
    View cmpRow(String label, String a, String b, int size, int better) {
        LinearLayout row = Emerald.hrow(act);
        TextView l = Views.text(act, label, 13.5f, Emerald.TTL, false);
        row.addView(l, MainActivity.textWeight());
        float ts = size > 0 ? size : 13.5f;
        TextView ta = Views.text(act, a, ts, Emerald.TTL, size == 0), tb = Views.text(act, b, ts, better > 0 ? Emerald.good() : better < 0 ? Emerald.bad() : Emerald.TTL, size == 0);
        ta.setGravity(Gravity.CENTER);
        tb.setGravity(Gravity.CENTER);
        row.addView(ta, new LinearLayout.LayoutParams(dp(100), -2));
        row.addView(tb, new LinearLayout.LayoutParams(dp(100), -2));
        return row;
    }

    /** The gold of the focus: its card, its line at preview, the outline on the Pokémon it names. */
    static final int C_FOCUS = 0xFFE8C04A;

    /** The focus and the line under it: {text, how today went with it}. The Battle tab's card and Reports' glance both show it. */
    String[] focusLines() {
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
            List<String[]> calls = key.isEmpty() ? new ArrayList<>() : Train.load(act);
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
        return new String[]{text, sub};
    }

    /** The Battle tab's card for the one thing you are working on. Tapping it opens the picker. */
    View focusCard() {
        LinearLayout w = Emerald.win(act);
        if (Emerald.dark) {
            GradientDrawable g = Views.round(Emerald.WIN, 12);
            g.setStroke(dp(1.5f), C_FOCUS);
            w.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x40FFFFFF), g, null));
        } else w.setBackground(Emerald.button(Emerald.WIN));
        TextView k = Emerald.label(act, "Today's focus");
        k.setTextColor(Emerald.dark ? C_FOCUS : Emerald.NAVY);
        w.addView(k);
        String[] fl = focusLines();
        String text = fl[0], sub = fl[1];
        TextView t = Views.text(act, text, 16, Emerald.TTL, true);
        w.addView(t, Views.full(-1, 3));
        TextView st = Emerald.dim(act, sub, 12.5f);
        st.setSingleLine(false);
        w.addView(st, Views.full(-1, 2));
        w.setClickable(true);
        w.setContentDescription("Today's focus: " + text + ". " + sub + ". Tap to change.");
        w.setOnClickListener(v -> pickFocus());
        return w;
    }

    /** Choose the focus: your weakest areas from the scorecard, your own words, or none. */
    void pickFocus() {
        List<Focus.Sug> sugs = Focus.suggest(act);
        String now = Focus.text(prefs), nowKey = Focus.key(prefs);
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        int none = sugs.size();
        int[] sel = {-1};
        if (now.isEmpty()) sel[0] = none;
        for (int i = 0; i < sugs.size(); i++) if (sugs.get(i).key.equals(nowKey)) sel[0] = i;
        EditText own = act.field("Or write your own", false);
        own.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        if (!now.isEmpty() && sel[0] < 0) own.setText(now);
        TextView hd = Emerald.label(act, "From your misses · last " + Focus.DAYS + " days");
        box.addView(hd);
        if (sugs.isEmpty()) {
            TextView nt = Views.text(act, "Nothing to suggest yet. An area is suggested once it has " + Focus.MIN_CALLS + " graded calls in " + Focus.DAYS + " days and you miss more than 1 in 7 of them.", 13, act.C_DIM, false);
            box.addView(nt, Views.full(-1, 6));
        }
        LinearLayout rows = new LinearLayout(act);
        rows.setOrientation(LinearLayout.VERTICAL);
        box.addView(rows, Views.full(-1, 4));
        Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            rows.removeAllViews();
            for (int i = 0; i <= none; i++) {
                int ix = i;
                boolean on = sel[0] == i && own.getText().toString().trim().isEmpty();
                LinearLayout r = Emerald.hrow(act);
                r.setMinimumHeight(dp(46));
                r.setPadding(dp(10), dp(4), dp(10), dp(4));
                GradientDrawable g = Views.round(on ? (Emerald.dark ? 0xFF1E2C47 : 0xFFE3EAFB) : 0, 10);
                if (on) g.setStroke(dp(1.5f), MainActivity.C_ACCENT);
                r.setBackground(g);
                TextView t = Views.text(act, i == none ? "No focus" : sugs.get(i).label, 14.5f, MainActivity.C_TEXT, on);
                r.addView(t, MainActivity.textWeight());
                if (i < none) r.addView(Views.text(act, sugs.get(i).right + " of " + sugs.get(i).n, 13, Emerald.bad(), true));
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
        ScrollView sv = new ScrollView(act);
        sv.addView(box);
        new Sheet(act).setTitle("Today's focus").setView(sv).setPositiveButton("Set focus", (d, x) -> {
            String mine = own.getText().toString().trim();
            if (!mine.isEmpty()) Focus.set(prefs, mine, "");
            else if (sel[0] >= 0 && sel[0] < none) Focus.set(prefs, sugs.get(sel[0]).label, sugs.get(sel[0]).key);
            else if (sel[0] == none) Focus.set(prefs, "", "");
            act.builtMode = -1;
            act.refresh();
        }).setNegativeButton("Cancel", null).show();
    }

    /** Writes the day's review note beside the replays (off the main thread: the folder may be slow). */
    void writeReviewNote(long when) {
        List<History.E> all = History.all(prefs);
        new Thread(() -> {
            try {
                String note = Focus.note(act, all, when);
                if (note != null) ReplayFiles.saveText(act, prefs, "review-" + Focus.day(when) + ".md", "text/markdown", note);
            } catch (Exception ex) {
                act.main.post(() -> act.notice("Couldn't save the review note: " + ex.getMessage()));
            }
        }, "review-note").start();
    }

    /**
     * Review a battle: whether you held your focus, for a loss what it was down to (one tap, and tapping it again
     * clears it), the turn that decided it, and the one correction. Saving also writes the day's review note.
     */
    void reviewBattle(History.E e) {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        String[] why = {e.why}, held = {e.held};
        if (!e.focus.isEmpty()) {
            TextView fl = Emerald.dim(act, "Focus: " + e.focus, 13);
            fl.setSingleLine(false);
            box.addView(fl);
            LinearLayout hc = new LinearLayout(act);
            box.addView(hc, Views.full(-2, 6));
            Runnable[] drawH = new Runnable[1];
            drawH[0] = () -> {
                hc.removeAllViews();
                int sel = java.util.Arrays.asList(Focus.HELD).indexOf(held[0]);
                hc.addView(act.historyPages.chipRow(java.util.Arrays.asList(Focus.HELD_NAMES), sel, ix -> { held[0] = ix == sel ? "" : Focus.HELD[ix]; drawH[0].run(); }));
            };
            drawH[0].run();
            // the calls that touched the focus in this battle: misses first, four lines at most
            List<String> lines = new ArrayList<>();
            int right = 0, n = 0;
            for (int pass = 0; pass < 2; pass++) for (String[] r : Train.load(act)) {
                if (r.length < 8 || !r[7].equals(e.room) || !Focus.about(e.focusKey, r)) continue;
                boolean ok = r[6].equals("right");
                if (!ok && !r[6].equals("wrong")) continue;
                if (pass == 0) { n++; if (ok) right++; }
                if ((pass == 0) != ok && lines.size() < 4) lines.add(Focus.callLine(r));
            }
            if (n > 0) {
                TextView ct = Views.text(act, PsLog.drawn("Calls on it this game: " + right + " of " + n + " right\n" + TextUtils.join("\n", lines)), 12.5f, act.C_DIM, false);
                ct.setPadding(dp(10), dp(8), dp(10), dp(8));
                ct.setBackground(Views.round(Emerald.dark ? 0xFF0F1115 : Emerald.FIELD, 10));
                box.addView(ct, Views.full(-1, 6));
            }
        }
        if (e.result == 'L') {
            box.addView(Emerald.dim(act, "Why did you lose?", 13), Views.full(-1, e.focus.isEmpty() ? 0 : 12));
            LinearLayout chips = new LinearLayout(act);
            box.addView(chips, Views.full(-2, 6));
            List<String> names = new ArrayList<>();
            for (String[] w : Ledger.WHY) names.add(w[1]);
            Runnable[] draw = new Runnable[1];
            draw[0] = () -> {
                chips.removeAllViews();
                int sel = -1;
                for (int i = 0; i < Ledger.WHY.length; i++) if (Ledger.WHY[i][0].equals(why[0])) sel = i;
                int was = sel;
                chips.addView(act.historyPages.chipRow(names, sel, ix -> { why[0] = ix == was ? "" : Ledger.WHY[ix][0]; draw[0].run(); }, 9, 6));
            };
            draw[0].run();
        }
        // The one turn that decided it: found first, before the rest of the review
        int[] key = {e.keyTurn};
        LinearLayout kt = new LinearLayout(act);
        kt.setGravity(Gravity.CENTER_VERTICAL);
        TextView kl = Emerald.dim(act, "The turn that decided it", 13);
        kt.addView(kl, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView kv = Views.text(act, "", 15, Emerald.TTL, true);
        kv.setGravity(Gravity.CENTER);
        Runnable showKey = () -> kv.setText(key[0] <= 0 ? "–" : String.valueOf(key[0]));
        showKey.run();
        int maxTurn = Math.max(1, e.turns);
        TextView minus = Views.smallButton(act, "−", act.C_BTN, v -> { key[0] = Math.max(0, key[0] - 1); showKey.run(); });
        TextView plus = Views.smallButton(act, "+", act.C_BTN, v -> { key[0] = Math.min(maxTurn, key[0] + 1); showKey.run(); });
        minus.setContentDescription("Earlier turn");
        plus.setContentDescription("Later turn");
        kt.addView(minus, new LinearLayout.LayoutParams(dp(44), dp(38)));
        kt.addView(kv, new LinearLayout.LayoutParams(dp(44), LinearLayout.LayoutParams.WRAP_CONTENT));
        kt.addView(plus, new LinearLayout.LayoutParams(dp(44), dp(38)));
        box.addView(kt, Views.full(-2, e.result == 'L' || !e.focus.isEmpty() ? 12 : 0));
        // The one correction, said as what you will do: specific, and about next time
        box.addView(Emerald.dim(act, "One correction", 13), Views.full(-1, 12));
        EditText fx = act.field("Next time I will…", false);
        fx.setSingleLine(false);
        fx.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        fx.setPadding(dp(12), dp(10), dp(12), dp(10));
        fx.setText(e.fix);
        fx.setSelection(fx.getText().length());
        box.addView(fx, Views.full(-2, 6));
        EditText f = act.field("What happened", false);
        f.setSingleLine(false);
        f.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        f.setPadding(dp(12), dp(10), dp(12), dp(10));
        f.setText(e.note);
        f.setVisibility(e.note.isEmpty() ? View.GONE : View.VISIBLE);
        TextView more = Views.text(act, "More notes  ▾", 13.5f, Emerald.dark ? 0xFF9DBDFF : Emerald.NAVY, true);
        more.setPadding(0, dp(12), dp(12), dp(8));
        more.setVisibility(e.note.isEmpty() ? View.VISIBLE : View.GONE);
        more.setOnClickListener(v -> { more.setVisibility(View.GONE); f.setVisibility(View.VISIBLE); f.requestFocus(); });
        box.addView(more);
        box.addView(f, Views.full(-2, 8));
        fx.requestFocus(); // ready to type: the keyboard comes up with the sheet
        fx.postDelayed(() -> { android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager) act.getSystemService(act.INPUT_METHOD_SERVICE); if (im != null) im.showSoftInput(fx, 0); }, 250);
        ScrollView sv = new ScrollView(act);
        sv.addView(box);
        new Sheet(act).setTitle("Review this battle").setView(sv).setPositiveButton("Save", (d, x) -> {
            e.note = f.getText().toString().trim();
            e.fix = fx.getText().toString().trim();
            e.held = held[0];
            e.keyTurn = key[0];
            e.why = why[0];
            History.save(prefs, History.all(prefs));
            CoachStore.changed(e.room);
            writeReviewNote(e.time);
            act.builtMode = -1;
            act.refresh();
        }).setNegativeButton("Cancel", null).show();
    }

    TextView filterPill(String label, boolean on, View.OnClickListener l) {
        int ink = Emerald.dark ? Emerald.VAL : Emerald.NAVY;
        TextView t = Views.text(act, label + "  ▾", 13, on ? ink : Emerald.dark ? Emerald.TTL : Emerald.NAVY, on);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12), 0, dp(12), 0);
        GradientDrawable g = Views.round(on ? (ink & 0x00FFFFFF) | 0x29000000 : Emerald.dark ? Emerald.BTN : Emerald.INNER, Views.R_ROUND);
        if (on) g.setStroke(dp(1.5f), ink);
        t.setBackground(g);
        t.setOnClickListener(l);
        return t;
    }

    final ReportSteps steps = new ReportSteps();
    private ReportSteps.View shown; // the view on screen

    /** The tab or a filter was changed by a tap: remember the view it was made from, and draw the new one. */
    void repChanged() {
        if (shown != null) {
            shown.scroll = act.homeScroll.getScrollY();
            steps.move(shown, view());
        }
        act.builtMode = -1;
        act.refresh();
    }

    private ReportSteps.View view() {
        ReportSteps.View v = new ReportSteps.View();
        v.format = act.historyPages.histFmt;
        v.vs = repFilter.vs;
        v.team = repFilter.team;
        v.version = repFilter.version;
        v.four = repFilter.four;
        v.days = repFilter.days;
        v.tab = repTab;
        v.current = repCurrent;
        v.verFromCur = repVerFromCur;
        v.toughest = repToughest;
        return v;
    }

    /** Back on Reports: undoes the last tap that changed the tab or a filter. False when there is none left. */
    boolean undo() {
        ReportSteps.View v = steps.back(view());
        if (v == null) return false;
        act.historyPages.histFmt = v.format;
        repFilter.vs = v.vs;
        repFilter.team = v.team;
        repFilter.version = v.version;
        repFilter.four = v.four;
        repFilter.days = v.days;
        repTab = v.tab;
        repCurrent = v.current;
        repVerFromCur = v.verFromCur;
        repToughest = v.toughest;
        act.builtMode = -1;
        act.refresh();
        act.scrollBack(MainActivity.M_REPORTS, v.scroll);
        return true;
    }

    /** History → Reports: usage and win rates, leads, matchups, sets and moves over the battles the filters leave. */
    void buildReports() {
        List<History.E> all = History.all(prefs);
        // Formats, most played first (the same chips, and the same choice, as History)
        java.util.LinkedHashMap<String, Integer> count = new java.util.LinkedHashMap<>();
        java.util.Map<String, String> names = new java.util.HashMap<>();
        for (History.E e : all) { count.merge(e.format, 1, Integer::sum); if (!names.containsKey(e.format)) names.put(e.format, e.fmtName()); }
        List<String> fmts = new ArrayList<>(count.keySet());
        fmts.sort((a, b) -> count.get(b) - count.get(a));
        if (!act.historyPages.histFmt.isEmpty() && !count.containsKey(act.historyPages.histFmt)) act.historyPages.histFmt = "";
        if (fmts.size() == 1) act.historyPages.histFmt = fmts.get(0);
        repFilter.format = act.historyPages.histFmt;
        List<History.E> inFmt = new ArrayList<>();
        for (History.E e : all) if (act.historyPages.histFmt.isEmpty() || e.format.equals(act.historyPages.histFmt)) inFmt.add(e);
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
        // every filter is checked against the battles there are before any of them is used
        java.util.LinkedHashSet<String> teams = new java.util.LinkedHashSet<>();
        for (History.E e : inFmt) if (!e.tkey.isEmpty()) teams.add(e.tkey);
        if (!repFilter.team.isEmpty() && !teams.contains(repFilter.team)) { repFilter.team = ""; repFilter.version = ""; }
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
        shown = view();
        List<History.E> list = Ledger.filter(all, repFilter);
        TextView plansBtn = Views.text(act, "Game plans", 13.5f, Emerald.dark ? Emerald.TTL : Emerald.NAVY, true);
        plansBtn.setGravity(Gravity.CENTER);
        plansBtn.setPadding(dp(12), 0, dp(12), 0);
        plansBtn.setBackground(Views.ripple(Emerald.dark ? Emerald.BTN : Emerald.INNER, Views.R_SMALL));
        plansBtn.setOnClickListener(v -> act.go(MainActivity.M_PLANS));
        act.pageHeader("Reports", list.size() + (list.size() == 1 ? " battle" : " battles"), plansBtn);
        if (all.isEmpty()) {
            TextView t = Views.text(act, "No battles yet. Reports fill in as you play.", 15, Emerald.dark ? Emerald.DIM : Emerald.NAVY, false);
            act.homeCol.addView(t, Views.full(-1, 12));
            return;
        }
        // One row of filters: format, team, opposing Pokémon, period. (The format used to have a row of its own.)
        LinearLayout pills = Emerald.hrow(act);
        if (repFilter.four != null) { // set by tapping a row of "Your fours": shown first, so it can't be on unnoticed
            TextView fourPill = filterPill("One four", true, v -> { repFilter.four = null; repChanged(); });
            fourPill.setText("One four  ✕");
            fourPill.setContentDescription("Only one four's battles. Tap to show every battle.");
            LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-2, dp(34));
            fl.rightMargin = fmts.size() > 1 ? dp(8) : 0; // the format pill has no gap of its own; the others bring theirs
            pills.addView(fourPill, fl);
        }
        if (fmts.size() > 1) {
            List<String> fmtNames = new ArrayList<>();
            fmtNames.add("All formats");
            for (String f : fmts) fmtNames.add(names.get(f));
            pills.addView(filterPill(act.historyPages.histFmt.isEmpty() ? "All formats" : names.get(act.historyPages.histFmt), !act.historyPages.histFmt.isEmpty(), v -> new Sheet(act).setTitle("Format")
                    .setItems(fmtNames.toArray(new String[0]), (d, i) -> { act.historyPages.histFmt = i == 0 ? "" : fmts.get(i - 1); repChanged(); }).show()),
                    new LinearLayout.LayoutParams(-2, dp(34)));
        }
        boolean hasCur = anyCur, hasVer = anyVer;
        String verLabel = "";
        if (!repFilter.version.isEmpty()) {
            long first = Long.MAX_VALUE;
            for (History.E e : all) if (e.teamVer.equals(repFilter.version) && repFilter.team.equals(e.tkey)) first = Math.min(first, e.time);
            verLabel = teamName.get(repFilter.team) + " · " + (repFilter.version.equals(curVer) && repFilter.team.equals(curKey) ? "this exact version" : "version from " + HistoryPages.dayDate(first));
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
            new Sheet(act).setTitle("Team").setItems(items.toArray(new String[0]), (d, i) -> {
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
            Picker.show(act, "Against a team with", es, true, id -> { repFilter.vs = id; repChanged(); });
        });
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-2, dp(34));
        pp.leftMargin = pills.getChildCount() > 0 ? dp(8) : 0;
        pills.addView(vsPill, pp);
        String[] periods = {"All time", "Last 7 days", "Last 30 days", "Last 90 days"};
        int[] days = {0, 7, 30, 90};
        int pi = repFilter.days == 7 ? 1 : repFilter.days == 30 ? 2 : repFilter.days == 90 ? 3 : 0;
        LinearLayout.LayoutParams pp2 = new LinearLayout.LayoutParams(-2, dp(34));
        pp2.leftMargin = dp(8);
        pills.addView(filterPill(periods[pi], repFilter.days > 0, v -> new Sheet(act).setTitle("Period")
                .setItems(periods, (d, i) -> { repFilter.days = days[i]; repChanged(); }).show()), pp2);
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(act);
        hs.setHorizontalScrollBarEnabled(false);
        // the row runs off the right edge: it fades out there, to say there is more to scroll to
        hs.setHorizontalFadingEdgeEnabled(true);
        hs.setFadingEdgeLength(dp(44));
        hs.addView(pills);
        act.homeCol.addView(hs, Views.full(-2, 10));

        if (list.isEmpty()) {
            TextView t = Views.text(act, "No battles match these filters.", 15, Emerald.dark ? Emerald.DIM : Emerald.NAVY, false);
            act.homeCol.addView(t, Views.full(-1, 14));
            return;
        }
        // The sections are split over four views, each a screen or two long.
        LinearLayout tabs = new LinearLayout(act);
        String[] tabNames = {"Summary", "Your team", "Opponents", "Sets"};
        int tabInk = Emerald.dark ? Emerald.VAL : Emerald.NAVY;
        for (int i = 0; i < tabNames.length; i++) {
            int ix = i;
            boolean on = i == repTab;
            LinearLayout tb = new LinearLayout(act);
            tb.setOrientation(LinearLayout.VERTICAL);
            TextView tt = Views.text(act, tabNames[i], 14, on ? tabInk : Emerald.DIM, true);
            tt.setGravity(Gravity.CENTER);
            tt.setSingleLine(true);
            tb.addView(tt, new LinearLayout.LayoutParams(-1, 0, 1));
            if (act.getResources().getConfiguration().fontScale > 1.01f) tt.setPadding(dp(5), 0, dp(5), 0); // large text: the shrunk names keep a gap between them
            Views.fitLine(tt, 0);
            View bar = new View(act);
            bar.setBackgroundColor(on ? tabInk : Emerald.dark ? 0xFF343C49 : Emerald.DIVIDER);
            tb.addView(bar, new LinearLayout.LayoutParams(-1, on ? dp(2) : Math.max(1, dp(1) / 2)));
            tb.setBackground(Emerald.rowRipple());
            tb.setContentDescription(tabNames[i] + (on ? ", selected" : ""));
            tb.setOnClickListener(v -> { if (repTab != ix) { repTab = ix; repChanged(); act.homeScroll.scrollTo(0, 0); } });
            tabs.addView(tb, new LinearLayout.LayoutParams(0, dp(42), 1));
        }
        act.homeCol.addView(tabs, Views.full(42, 4));
        Ledger.Report r = Ledger.report(list);

        if (repTab == 0) glance(list, r, "Follows the filters above · " + list.size() + (list.size() == 1 ? " battle" : " battles"));

        if (repTab == 0) {
        // ---- summary ----
        LinearLayout sw = Emerald.win(act);
        sw.addView(Emerald.label(act, "Record"));
        sw.addView(Emerald.value(act, HistoryPages.record(r.all.w, r.losses, r.ties), 20), Views.full(-1, 4));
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
            TextView t = Emerald.dim(act, f, 13.5f);
            t.setSingleLine(false);
            sw.addView(t, Views.full(-1, 4));
        }
        act.addWin(sw, 12);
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
                cw.addView(new EloChart(act, a, "%", "Win rate over time, from " + a[0] + "% to " + a[a.length - 1] + "%", true), Views.full(130, 6));
                act.addWin(cw, 12);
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
                    LinearLayout row = Emerald.hrow(act);
                    row.setMinimumHeight(dp(32));
                    row.addView(Views.text(act, Ledger.whyName(k), 14.5f, Emerald.TTL, true), MainActivity.textWeight());
                    int n = by.get(k);
                    row.addView(Emerald.value(act, n + "  ·  " + Math.round(100f * n / done) + "%", 14));
                    w.addView(row, Views.full(-1, 2));
                }
                int left = losses - done;
                if (left > 0) {
                    TextView go = Views.text(act, (done == 0 ? "None of these " + losses + (losses == 1 ? " loss is" : " losses are") + " reviewed yet. " : left + (left == 1 ? " loss" : " losses") + " not reviewed. ")
                            + "Review them in History  ›", 13, Emerald.VAL, false);
                    go.setSingleLine(false);
                    go.setPadding(0, dp(6), 0, dp(4));
                    go.setOnClickListener(v -> { act.historyPages.histResult = 3; act.builtMode = -1; act.go(MainActivity.M_HISTORY); });
                    w.addView(go, Views.full(-1, 2));
                }
                act.addWin(w, 12);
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
                row.setOnClickListener(v -> { repFilter.vs = m.name; repChanged(); act.homeScroll.scrollTo(0, 0); });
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
                act.addWin(w, 12);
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
                    LinearLayout row = Emerald.hrow(act);
                    row.setMinimumHeight(dp(36));
                    TextView n = Views.text(act, teamName.get(en.getKey()), 14.5f, Emerald.TTL, true);
                    n.setPadding(0, 0, dp(8), 0);
                    row.addView(n, MainActivity.textWeight());
                    int[] c = en.getValue();
                    row.addView(Emerald.value(act, HistoryPages.record(c[0], c[1], c[2]), 14));
                    row.setBackground(Emerald.rowRipple());
                    row.setOnClickListener(v -> { repCurrent = false; repFilter.team = en.getKey(); repChanged(); });
                    tw.addView(row, Views.full(-1, 4));
                }
                act.addWin(tw, 12);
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
                    Ledger.Ver me = Ledger.version(act, prefs, verTeam, v);
                    // The version this one was made from: the one it wrote down, or (before 0.58) the one played before it.
                    Ledger.Ver older = me == null ? null : Ledger.versionAt(act, prefs, me.parent);
                    for (int k = i + 1; k < order.size() && older == null && me != null; k++) older = Ledger.version(act, prefs, verTeam, order.get(k));
                    long first = firstTime(games), last = games.get(0).time;
                    String when = HistoryPages.dayDate(first).equals(HistoryPages.dayDate(last)) ? HistoryPages.dayDate(first) : HistoryPages.dayDate(first) + " – " + HistoryPages.dayDate(last);
                    LinearLayout row = new LinearLayout(act);
                    row.setOrientation(LinearLayout.VERTICAL);
                    row.setPadding(dp(8), dp(6), dp(8), dp(6));
                    LinearLayout l1 = Emerald.hrow(act);
                    boolean isCur = v.equals(curVer) && verTeam.equals(curKey);
                    TextView nm = Views.text(act, when + (isCur ? "  ·  current" : ""), 14.5f, Emerald.TTL, true);
                    l1.addView(nm, MainActivity.textWeight());
                    Ledger.WL wl = Ledger.record(games);
                    l1.addView(Views.text(act, wl.n == 0 ? "–" : wl.w + "–" + (wl.n - wl.w) + "  ·  " + wl.pct() + "%", 14, pctInk(wl), true));
                    row.addView(l1);
                    TextView cnt = Emerald.dim(act, games.size() + (games.size() == 1 ? " battle" : " battles")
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
                        TextView ct = Views.text(act, c, 13, Emerald.TTL, false); // wraps: a long change is never cut off
                        row.addView(ct, Views.full(-1, 2));
                    }
                    // Did the change help? This version against the one it was made from, when both have battles in view.
                    List<History.E> before0 = older == null || !older.team.equals(verTeam) ? null : byVer.get(older.v);
                    if (before0 != null && me != null) {
                        List<String> chg = Ledger.changes(older.text, me.text);
                        long bFirst = firstTime(before0), bLast = before0.get(0).time;
                        String bWhen = HistoryPages.dayDate(bFirst).equals(HistoryPages.dayDate(bLast)) ? HistoryPages.dayDate(bFirst) : HistoryPages.dayDate(bFirst) + " – " + HistoryPages.dayDate(bLast);
                        TextView cmp = Views.text(act, "Compare with the version before  ›", 13, Emerald.dark ? Emerald.VAL : Emerald.NAVY, true);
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
                    TextView bt = Emerald.dim(act, "Before versions were kept (0.56): " + before.w + "–" + (before.n - before.w) + ". Those battles can't be told apart by version.", 12.5f);
                    bt.setSingleLine(false);
                    bt.setPadding(dp(8), dp(4), dp(8), 0);
                    rows.add(bt);
                }
                sectionRows(w, rows, 4);
                act.addWin(w, 12);
            }
        }
        }

        if (repTab == 1) {
        // ---- your Pokémon ----
        boolean megas = false;
        for (Ledger.Mon m : r.mine) if (m.mega.n > 0) megas = true;
        if (!r.mine.isEmpty()) {
            LinearLayout w = section("mine", "Your Pokémon", "How often each came (bar: filled led, outlined in back), and your win rate when brought, when leading and when waiting in back.");
            w.addView(statHead(USE_CELL, "Brought", "Led", "Back"), Views.full(-1, 8));
            List<View> rows = new ArrayList<>();
            for (Ledger.Mon m : r.mine) {
                if (m.brought.n == 0 && m.team.n == 0) continue;
                rows.add(usageRow(m));
            }
            sectionRows(w, rows, 6);
            act.addWin(w, 12);
        }
        pairSection("leads", "Your leads", r.leads);
        fourSection(r);
        pairSection("backs", "Your back pairs", r.backs);
        }

        if (repTab == 2) {
        // ---- opposing Pokémon ----
        if (!r.foes.isEmpty()) {
            LinearLayout w = section("foes", "Opposing Pokémon",
                    "Your win rate when it was on their team, when they brought it and when it led. Tap one to see only those battles. Hold one to write a note that shows at team preview.");
            w.addView(act.historyPages.chipRow(java.util.Arrays.asList("Most seen", "Toughest"), repToughest ? 1 : 0, i -> { repToughest = i == 1; repChanged(); }), Views.full(-2, 8));
            List<Ledger.Mon> fs = repToughest ? Glance.toughestOrder(r.foes) : new ArrayList<>(r.foes);
            if (repToughest) w.addView(Emerald.dim(act, fs.isEmpty() ? "Nothing has been brought against you " + Glance.MIN + " times yet." : "Lowest win rate when they brought it, from " + Glance.MIN + " battles up.", 12), Views.full(-1, 6));
            w.addView(statHead("On team", "Brought", "Led"), Views.full(-1, 8));
            List<View> rows = new ArrayList<>();
            for (Ledger.Mon m : fs) {
                String note = monNote(m.name);
                LinearLayout row = statRow(java.util.Collections.singletonList(m.name), note.isEmpty() ? m.name : capped(m.name, note), m.team, m.brought, m.led);
                row.setBackground(Emerald.rowRipple());
                row.setOnLongClickListener(v -> { editMonNote(m.name, this::repChanged); return true; });
                row.setOnClickListener(v -> { repFilter.vs = m.name; repChanged(); act.homeScroll.scrollTo(0, 0); });
                rows.add(row);
            }
            if (rows.isEmpty()) w.addView(Emerald.dim(act, "Nothing faced three times yet.", 13), Views.full(-1, 6));
            sectionRows(w, rows, 8);
            act.addWin(w, 12);
        }
        pairSection("foeLeads", "Opposing leads", r.foeLeads);
        }

        if (repTab == 3) {
        // ---- best-of sets ----
        if (!r.sets.isEmpty()) {
            LinearLayout w = section("sets", "Best-of sets", r.setsWon + " won, " + r.setsLost + " lost");
            List<View> rows = new ArrayList<>();
            for (Ledger.SetRec s : r.sets) {
                LinearLayout row = new LinearLayout(act);
                row.setOrientation(LinearLayout.VERTICAL);
                LinearLayout l1 = Emerald.hrow(act);
                TextView res = Views.text(act, !s.complete() ? "Unfinished" : s.tied() ? "Tied " + s.w + "–" + s.l : s.won() ? "Won " + s.w + "–" + s.l : "Lost " + s.w + "–" + s.l, 14,
                        !s.complete() || s.tied() ? Emerald.DIM : s.won() ? Emerald.good() : Emerald.bad(), true);
                l1.addView(res);
                TextView who = Views.text(act, "  vs " + s.opp, 14, Emerald.TTL, false);
                l1.addView(who, MainActivity.textWeight());
                row.addView(l1);
                StringBuilder g = new StringBuilder();
                for (History.E e : s.games) g.append(g.length() > 0 ? " " : "").append(e.result == 'W' ? "W" : e.result == 'L' ? "L" : "T");
                row.addView(Emerald.dim(act, g + "  ·  " + HistoryPages.shortDate(s.time), 12.5f), Views.full(-1, 1));
                row.setPadding(0, dp(4), 0, dp(4));
                rows.add(row);
            }
            sectionRows(w, rows, 5);
            act.addWin(w, 12);
        } else {
            TextView t = Views.text(act, "No best-of sets among these battles.", 15, Emerald.dark ? Emerald.DIM : Emerald.NAVY, false);
            act.homeCol.addView(t, Views.full(-1, 12));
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
                int n = Ledger.backfill(act, prefs);
                act.main.post(() -> { backfilling = false; if (n > 0 && act.homeMode == MainActivity.M_REPORTS) repChanged(); });
            }, "ledger-backfill").start();
        }
        if (backfilling) {
            TextView t = Emerald.dim(act, "Reading saved replays for moves, Megas and team sheets…", 12.5f);
            t.setSingleLine(false);
            t.setPadding(dp(4), 0, dp(4), 0);
            act.homeCol.addView(t, Views.full(-1, 10));
        }
    }

    /** The pair with the lowest win rate among those played at least `min` times and under `below` percent. */
    static Ledger.Pair worst(List<Ledger.Pair> pairs, int min, int below) {
        Ledger.Pair w = null;
        for (Ledger.Pair p : pairs)
            if (p.wl.n >= min && p.wl.pct() < below && (w == null || p.wl.pct() < w.wl.pct() || (p.wl.pct() == w.wl.pct() && p.wl.n > w.wl.n))) w = p;
        return w;
    }

    /** A name with a smaller, dimmer line under it saying what the number beside it counts. */
    static CharSequence capped(String name, String caption) {
        SpannableStringBuilder sb = new SpannableStringBuilder(name).append('\n');
        int st = sb.length();
        sb.append(caption);
        sb.setSpan(new ForegroundColorSpan(Emerald.DIM), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new android.text.style.RelativeSizeSpan(0.88f), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sb;
    }

    /** A row of "Where you lose" that opens the Reports view holding its full list. */
    LinearLayout loseRow(List<String> icons, CharSequence name, Ledger.WL wl, int tab) {
        LinearLayout row = statRow(icons, name, wl);
        row.setBackground(Emerald.rowRipple());
        row.setOnClickListener(v -> { repTab = tab; repChanged(); act.homeScroll.scrollTo(0, 0); });
        return row;
    }

    /**
     * One of your Pokémon: under its name a bar of how often it came (filled = led, outlined = in back, the
     * empty rest = left at home) and that share in words, then the win rate when brought, led and in back.
     */
    static final int USE_CELL = 54; // narrower than CELL: the name's column also holds the usage line

    LinearLayout usageRow(Ledger.Mon m) {
        LinearLayout r = Emerald.hrow(act);
        r.setMinimumHeight(dp(52));
        r.addView(monIcons(java.util.Collections.singletonList(m.name), 36, 32));
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(6), 0, dp(8), 0);
        TextView n = Views.text(act, m.name, 13.5f, Emerald.TTL, false);
        col.addView(n);
        Views.fitWords(n);
        int of = Math.max(m.team.n, m.brought.n), led = Math.min(m.led.n, m.brought.n);
        if (of > 0) {
            LinearLayout bar = new LinearLayout(act);
            bar.setBackground(Views.round(Emerald.dark ? 0x1FFFFFFF : 0x14000000, 3)); // the whole bar is every battle it could have come to
            View a = new View(act), b = new View(act), rest = new View(act);
            a.setBackground(Views.round(Emerald.dark ? 0xFF5B8BE6 : 0xFF4A6FC4, 3));
            GradientDrawable o = Views.round(0x00000000, 3);
            o.setStroke(dp(1.5f), Emerald.dark ? 0xFF7D8798 : 0xFF9AA0B5);
            b.setBackground(o);
            if (led > 0) bar.addView(a, new LinearLayout.LayoutParams(0, -1, led));
            if (m.brought.n > led) bar.addView(b, new LinearLayout.LayoutParams(0, -1, m.brought.n - led));
            if (of > m.brought.n) bar.addView(rest, new LinearLayout.LayoutParams(0, -1, of - m.brought.n));
            col.addView(bar, Views.full(6, 3));
            int share = Math.round(100f * m.brought.n / of);
            for (String line : new String[]{share + "% of battles", m.mega.n > 0 ? "Mega " + m.mega.pct() + "%, " + m.mega.w + "/" + m.mega.n : null}) {
                if (line == null) continue;
                TextView u = Views.text(act, line, 11, Emerald.DIM, false);
                col.addView(u, Views.full(-1, 2));
                Views.fitLine(u, 15, true); // one line, smaller if the column is tight
            }
            r.setContentDescription(m.name + ", brought to " + m.brought.n + " of " + of + " battles, led " + led);
        }
        r.addView(col, MainActivity.textWeight());
        for (Ledger.WL wl : new Ledger.WL[]{m.brought, m.led, m.back}) r.addView(statCell(wl), new LinearLayout.LayoutParams(dp(USE_CELL), -2));
        return r;
    }

    /** "Your fours": the four you brought together, most brought first, with the record. Tapping one filters the reports to it. */
    void fourSection(Ledger.Report r) {
        if (r.fours.isEmpty()) return;
        boolean one = repFilter.four != null;
        LinearLayout w = section("fours", "Your fours", one ? "Only the battles you brought this four to. Tap it to show every battle again."
                : "The four you brought, from " + Glance.MIN + " battles up. Filled led it most, outlined waited in back. " + r.fours.size() + (r.fours.size() == 1 ? " four in " : " different fours in ") + r.fourGames + " battles. Tap one to see only those battles.");
        List<View> rows = new ArrayList<>();
        for (Ledger.Four f : r.fours) {
            if (!one && f.wl.n < Glance.MIN) continue;
            LinearLayout row = Emerald.hrow(act);
            row.setMinimumHeight(dp(48));
            for (int i = 0; i < f.mons.size(); i++) {
                LinearLayout cell = new LinearLayout(act);
                cell.setGravity(Gravity.CENTER);
                if (i < 2) cell.setBackground(Views.round(Emerald.dark ? 0xFF27406B : 0xFFC9DAFA, 9));
                else {
                    GradientDrawable o = Views.round(0x00000000, 9);
                    o.setStroke(dp(1.5f), Emerald.dark ? 0xFF4A5466 : 0xFF9AA0B5);
                    cell.setBackground(o);
                }
                ImageView iv = new ImageView(act);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                Icons.load(iv, f.mons.get(i));
                iv.setContentDescription(f.mons.get(i));
                cell.addView(iv, new LinearLayout.LayoutParams(dp(34), dp(30)));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(40), dp(38));
                lp.rightMargin = dp(5);
                row.addView(cell, lp);
            }
            TextView early = Views.text(act, f.wl.n >= Glance.MIN && f.wl.n < 10 ? "early" : "", 11, Emerald.DIM, false);
            early.setPadding(dp(4), 0, 0, 0);
            row.addView(early, MainActivity.textWeight());
            row.addView(statCell(f.wl), new LinearLayout.LayoutParams(dp(CELL), -2));
            row.setBackground(Emerald.rowRipple());
            row.setContentDescription(String.join(", ", f.mons) + ": won " + f.wl.w + " of " + f.wl.n);
            row.setOnClickListener(v -> { repFilter.four = one ? null : new ArrayList<>(f.mons); repChanged(); act.homeScroll.scrollTo(0, 0); });
            rows.add(row);
        }
        if (rows.isEmpty()) w.addView(Emerald.dim(act, "No four has been brought " + Glance.MIN + " times yet.", 13), Views.full(-1, 6));
        sectionRows(w, rows, 5);
        Ledger.Mon home = Glance.leftHome(r);
        if (home != null && !one) {
            TextView t = Views.text(act, "Left at home most: " + home.name + ", " + (home.team.n - home.brought.n) + " of " + home.team.n + " battles", 13, Emerald.DIM, false);
            w.addView(t, Views.full(-1, 8));
        }
        act.addWin(w, 12);
    }

    void pairSection(String key, String title, List<Ledger.Pair> pairs) {
        if (pairs.isEmpty()) return;
        LinearLayout w = section(key, title, null);
        w.addView(statHead("Won"), Views.full(-1, 8));
        List<View> rows = new ArrayList<>();
        for (Ledger.Pair p : pairs) rows.add(statRow(java.util.Arrays.asList(p.a, p.b), p.a + " + " + p.b, p.wl));
        sectionRows(w, rows, 5);
        act.addWin(w, 12);
    }

    void moveSection(List<History.E> list, boolean foe) {
        boolean open = foe ? repFoeMoves : repMoves;
        LinearLayout w = section(foe ? "foeMoves" : "moves", foe ? "Opposing moves" : "Your moves",
                open ? "How often each move was chosen, and in how many of the Pokémon's battles." : null);
        act.addWin(w, 12);
        if (!open) {
            TextView show = Views.text(act, "Show", 13.5f, Emerald.dark ? Emerald.VAL : Emerald.NAVY, true);
            show.setGravity(Gravity.CENTER);
            show.setBackground(Emerald.rowRipple());
            show.setOnClickListener(v -> { if (foe) repFoeMoves = true; else repMoves = true; repChanged(); });
            w.addView(show, Views.full(40, 2));
            return;
        }
        TextView wait = Emerald.dim(act, "Reading…", 13);
        w.addView(wait, Views.full(-1, 6));
        new Thread(() -> {
            Ledger.pruneMoves(act, History.all(prefs));
            List<Ledger.MoveUse> use = Ledger.moveUse(act, list, foe);
            act.main.post(() -> {
                if (w.getParent() == null) return; // the page was rebuilt meanwhile
                w.removeView(wait);
                if (use.isEmpty()) {
                    TextView none = Emerald.dim(act, "No moves recorded for these battles. They are kept from this version on, and read from saved replay files for older battles.", 13);
                    none.setSingleLine(false);
                    w.addView(none, Views.full(-1, 6));
                    return;
                }
                List<View> rows = new ArrayList<>();
                for (Ledger.MoveUse u : use) {
                    LinearLayout box = new LinearLayout(act);
                    box.setOrientation(LinearLayout.VERTICAL);
                    LinearLayout head = Emerald.hrow(act);
                    head.addView(monIcons(java.util.Collections.singletonList(u.species), 36, 32));
                    TextView n = Views.text(act, u.species, 14, Emerald.TTL, true);
                    n.setPadding(dp(6), 0, dp(6), 0);
                    head.addView(n, MainActivity.textWeight());
                    head.addView(Emerald.dim(act, u.games + (u.games == 1 ? " battle" : " battles"), 12.5f));
                    box.addView(head);
                    for (java.util.Map.Entry<String, int[]> mv : u.moves.entrySet()) {
                        LinearLayout row = Emerald.hrow(act);
                        row.setPadding(dp(42), 0, 0, 0);
                        TextView mn = Views.text(act, mv.getKey(), 13.5f, Emerald.TTL, false);
                        row.addView(mn, MainActivity.textWeight());
                        int[] c = mv.getValue();
                        row.addView(Emerald.dim(act, c[0] + "×  ·  " + Math.round(100f * c[1] / u.games) + "% of battles", 12.5f));
                        box.addView(row, Views.full(-1, 3));
                    }
                    rows.add(box);
                }
                sectionRows(w, rows, 6);
            });
        }, "ledger-moves").start();
    }

    // ---------------- game plans ----------------

    static String recText(Ledger.WL wl) {
        return wl.n == 0 ? "No battles yet" : wl.w + "–" + (wl.n - wl.w) + "  ·  " + wl.pct() + "% won";
    }

    /** History → Game plans: the opposing teams you have plans for, each with your record against it. */
    void buildPlans() {
        List<Ledger.Arch> archs = Ledger.archs(prefs);
        List<History.E> all = History.all(prefs);
        act.pageHeader("Game plans", archs.size() + (archs.size() == 1 ? " team" : " teams"));
        TextView intro = Emerald.dim(act, archs.isEmpty()
                ? "Save a team you keep running into, then write down how you want to play it: your leads, your back two and notes. When that team shows up at team preview, the plan appears above your picks."
                : "When one of these teams shows up at team preview, its plans appear above your picks.", 13.5f);
        intro.setSingleLine(false);
        intro.setPadding(dp(4), 0, dp(4), 0);
        act.homeCol.addView(intro, Views.full(-1, 4));
        for (Ledger.Arch a : archs) {
            LinearLayout w = new LinearLayout(act);
            w.setOrientation(LinearLayout.VERTICAL);
            w.setBackground(Emerald.button(Emerald.WIN));
            w.setPadding(dp(14), dp(10), dp(10), dp(10));
            LinearLayout top = Emerald.hrow(act);
            TextView nm = Views.text(act, a.name, 16.5f, Emerald.TTL, true);
            top.addView(nm, MainActivity.textWeight());
            top.addView(Views.chevron(act, Emerald.DIM), new LinearLayout.LayoutParams(dp(20), dp(20)));
            w.addView(top);
            w.addView(monIcons(a.team, 46, 42), Views.full(-1, 4));
            int plans = 0;
            for (Ledger.Plan pl : a.plans) if (!pl.empty()) plans++;
            w.addView(Emerald.dim(act, recText(Ledger.record(Ledger.archGames(prefs, all, a))) + "  ·  " + plans + (plans == 1 ? " plan" : " plans"), 12.5f), Views.full(-1, 4));
            w.setClickable(true);
            w.setOnClickListener(v -> { planId = a.id; act.go(MainActivity.M_PLAN); });
            act.addWin(w, 12);
        }
        int need = Math.max(3, Math.min(6, prefs.getInt("archMatch", 5)));
        LinearLayout g = act.groupCard();
        act.addRow(g, act.listRow("A team counts when it shares", "", need + " of 6 Pokémon", v -> new Sheet(act).setTitle("A team counts when it shares at least")
                .setItems(new String[]{"3 of 6 Pokémon", "4 of 6 Pokémon", "5 of 6 Pokémon", "6 of 6 Pokémon"}, (d, i) -> {
                    prefs.edit().putInt("archMatch", i + 3).apply();
                    act.builtMode = -1;
                    act.refresh();
                }).show()));
        act.addWin(g, 16);
        act.footBar.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        act.footBar.setPadding(dp(14), dp(6), dp(14), dp(8));
        act.footBar.addView(act.primaryButton("+  New team to plan for", v -> new Sheet(act).setTitle("New team to plan for")
                .setItems(new String[]{"A team you have faced", "Paste from the clipboard (Showdown text or pokepast.es link)"},
                        (d, i) -> { if (i == 0) pickFacedTeam(); else act.teamPages.pasteTeam(t -> {
                            List<String> sp = new ArrayList<>();
                            for (Team.Set s : Team.parse(t[1])) if (s.species != null && !s.species.isEmpty()) sp.add(s.species.replaceFirst("-Mega(-[XYZ])?$", ""));
                            if (sp.isEmpty()) { act.notice("No team on the clipboard."); return; }
                            newArch(t[0], sp);
                        }); }).show()), new LinearLayout.LayoutParams(dp(230), dp(46)));
        act.footBar.setVisibility(View.VISIBLE);
    }

    /** The opposing teams in the history, most faced first, to turn one into a team to plan for. */
    void pickFacedTeam() {
        java.util.LinkedHashMap<String, Object[]> seen = new java.util.LinkedHashMap<>(); // sorted species → {team, count, last opponent}
        for (History.E e : History.all(prefs)) {
            List<String> t = Ledger.csv(e.theirs);
            if (t.size() < 4 || e.oppBrought.isEmpty()) continue; // needs a team preview
            List<String> k = new ArrayList<>(t);
            java.util.Collections.sort(k);
            Object[] o = seen.computeIfAbsent(String.join("|", k), x -> new Object[]{t, new int[1], e.opp});
            ((int[]) o[1])[0]++;
        }
        if (seen.isEmpty()) { act.notice("No battles with a team preview in the history yet."); return; }
        List<Object[]> list = new ArrayList<>(seen.values());
        list.sort((a, b) -> ((int[]) b[1])[0] - ((int[]) a[1])[0]);
        android.app.Dialog[] dlg = new android.app.Dialog[1];
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < list.size() && i < 40; i++) {
            Object[] o = list.get(i);
            @SuppressWarnings("unchecked") List<String> t = (List<String>) o[0];
            int n = ((int[]) o[1])[0];
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(6), dp(6), dp(6), dp(6));
            row.setBackground(Emerald.rowRipple());
            row.addView(monIcons(t, 44, 40));
            row.addView(Emerald.dim(act, n + (n == 1 ? " battle" : " battles") + "  ·  last vs " + o[2], 12.5f), Views.full(-1, 2));
            row.setClickable(true);
            row.setOnClickListener(v -> { if (dlg[0] != null) dlg[0].dismiss(); newArch("", t); });
            col.addView(row, Views.full(-1, i == 0 ? 0 : 2));
        }
        ScrollView sv = new ScrollView(act);
        sv.addView(col);
        LinearLayout box = new LinearLayout(act);
        box.addView(sv, new LinearLayout.LayoutParams(-1, list.size() * dp(70) > act.getResources().getDisplayMetrics().heightPixels * 6 / 10
                ? act.getResources().getDisplayMetrics().heightPixels * 6 / 10 : -2));
        dlg[0] = new Sheet(act).setTitle("Teams you have faced").setView(box).show();
    }

    void newArch(String name, List<String> team) {
        Ledger.Arch a = new Ledger.Arch();
        a.id = "a" + Long.toString(System.currentTimeMillis(), 36);
        a.name = name != null && !name.trim().isEmpty() ? name.trim() : team.get(0) + (team.size() > 1 ? " / " + team.get(1) : "");
        a.team.addAll(team.size() > 6 ? team.subList(0, 6) : team);
        a.plans.add(new Ledger.Plan());
        List<Ledger.Arch> l = Ledger.archs(prefs);
        l.add(a);
        Ledger.saveArchs(prefs, l);
        planId = a.id;
        act.go(MainActivity.M_PLAN);
    }

    /** One team to plan for: its record, your plans against it, and what you have actually brought. */
    void buildPlan() {
        List<Ledger.Arch> archs = Ledger.archs(prefs);
        Ledger.Arch found = null;
        for (Ledger.Arch x : archs) if (x.id.equals(planId)) found = x;
        if (found == null) { act.homeMode = MainActivity.M_PLANS; buildPlans(); return; }
        Ledger.Arch a = found;
        Runnable save = () -> Ledger.saveArchs(prefs, archs);
        Runnable redo = () -> { save.run(); act.builtMode = -1; act.refresh(); };
        List<History.E> games = Ledger.archGames(prefs, History.all(prefs), a);

        ImageView more = new ImageView(act);
        more.setImageResource(R.drawable.ic_dots);
        more.setColorFilter(Emerald.dark ? Emerald.TTL : Emerald.NAVY);
        more.setPadding(dp(8), dp(8), dp(8), dp(8));
        more.setBackground(Emerald.rowRipple());
        more.setContentDescription("Rename or delete");
        more.setOnClickListener(v -> new Sheet(act).setItems(new String[]{"Rename", "Delete this team and its plans"}, (d, i) -> {
            if (i == 0) {
                EditText f = act.field("Name", false);
                f.setText(a.name);
                f.setSelectAllOnFocus(true);
                new Sheet(act).setTitle("Name").setView(f).setPositiveButton("Set", (d2, x) -> {
                    String t = f.getText().toString().trim();
                    if (!t.isEmpty()) a.name = t;
                    redo.run();
                }).setNegativeButton("Cancel", null).show();
            } else new Sheet(act).setMessage("Delete \"" + a.name + "\" and its plans?")
                    .setPositiveButton("Delete", (d2, x) -> { archs.remove(a); save.run(); act.go(MainActivity.M_PLANS); })
                    .setNegativeButton("Cancel", null).show();
        }).show());
        LinearLayout hx = Emerald.hrow(act);
        hx.addView(more, new LinearLayout.LayoutParams(dp(40), dp(40)));
        act.pageHeader(a.name, "", hx);

        LinearLayout tw = Emerald.win(act);
        tw.addView(monIcons(a.team, 50, 46));
        tw.addView(Emerald.value(act, recText(Ledger.record(games)), 17), Views.full(-1, 6));
        int need = Ledger.need(prefs, a);
        TextView nt = Emerald.dim(act, games.size() + (games.size() == 1 ? " battle" : " battles") + " against teams sharing at least " + need + " of these Pokémon", 12.5f);
        nt.setSingleLine(false);
        tw.addView(nt, Views.full(-1, 2));
        act.addWin(tw, 4);

        // Your Pokémon to choose from: the team in use, then anything else you brought against this team.
        java.util.LinkedHashSet<String> mine = new java.util.LinkedHashSet<>();
        Teams.T cur = Teams.current(prefs);
        if (cur != null) for (Team.Set s : cur.sets()) if (s.species != null && !s.species.isEmpty()) mine.add(s.species.replaceFirst("-Mega(-[XYZ])?$", ""));
        for (History.E e : games) mine.addAll(Ledger.csv(e.mine));

        for (int pi = 0; pi < a.plans.size(); pi++) {
            Ledger.Plan pl = a.plans.get(pi);
            LinearLayout w = Emerald.win(act);
            LinearLayout head = Emerald.hrow(act);
            head.addView(Emerald.label(act, "Plan " + (pi + 1)), MainActivity.textWeight());
            TextView del = Views.text(act, "✕", 15, Emerald.DIM, true);
            del.setGravity(Gravity.CENTER);
            del.setBackground(Emerald.rowRipple());
            del.setContentDescription("Delete plan " + (pi + 1));
            del.setOnClickListener(v -> {
                if (pl.empty()) { a.plans.remove(pl); redo.run(); return; }
                new Sheet(act).setMessage("Delete this plan?").setPositiveButton("Delete", (d, x) -> { a.plans.remove(pl); redo.run(); })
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
                TextView rec = Emerald.dim(act, "Played this way: " + recText(Ledger.record(pg)) + (marks.length() > 0 ? "  ·" + marks : ""), 12.5f);
                rec.setSingleLine(false);
                w.addView(rec, Views.full(-1, 8));
            }
            EditText notes = act.field("Notes: turn 1, what to watch for…", false);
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
            act.addWin(w, 12);
        }
        act.addWin(act.winButton("+  Add a plan", v -> { a.plans.add(new Ledger.Plan()); redo.run(); }), 12);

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
                LinearLayout row = Emerald.hrow(act);
                row.setMinimumHeight(dp(44));
                row.setBackground(Emerald.rowRipple());
                row.addView(monIcons(l, 36, 32));
                TextView sep = Views.text(act, "then", 11.5f, Emerald.DIM, false);
                sep.setPadding(dp(6), 0, dp(6), 0);
                row.addView(sep);
                row.addView(monIcons(b, 36, 32));
                row.addView(new View(act), MainActivity.textWeight());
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
            act.addWin(w, 16);
        }
    }

    /** "Lead" or "Back": two slots, each one of your Pokémon or empty; a tap chooses. */
    View planSlots(String label, String[] slots, java.util.Collection<String> mine, Runnable changed) {
        LinearLayout r = Emerald.hrow(act);
        TextView lb = Views.text(act, label, 13, Emerald.DIM, true);
        r.addView(lb, new LinearLayout.LayoutParams(dp(44), -2));
        for (int i = 0; i < 2; i++) {
            int ix = i;
            String sp = slots[i];
            LinearLayout b = Emerald.hrow(act);
            b.setMinimumHeight(dp(44));
            b.setPadding(dp(6), dp(2), dp(8), dp(2));
            b.setBackground(Views.ripple(Emerald.dark ? Emerald.BTN : Emerald.INNER, Views.R_TILE));
            if (sp.isEmpty()) {
                TextView t = Views.text(act, "Choose", 13.5f, Emerald.DIM, false);
                t.setPadding(dp(6), 0, 0, 0);
                b.addView(t, MainActivity.textWeight());
            } else {
                b.addView(monIcons(java.util.Collections.singletonList(sp), 36, 32));
                TextView t = Views.text(act, sp, 13, Emerald.TTL, false);
                t.setPadding(dp(4), 0, 0, 0);
                b.addView(t, MainActivity.textWeight());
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
                if (mine.isEmpty()) { act.notice("Put a team in use first, so there are Pokémon to choose from."); return; }
                Picker.mark = sp;
                Picker.show(act, label + " " + (ix + 1), es, false, id -> { slots[ix] = id; changed.run(); });
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
            if (i > 0) p.leftMargin = dp(8);
            r.addView(b, p);
        }
        return r;
    }

    /** At team preview: when the opponent's team is one you have plans for, they show above your picks. */
    // ---- notes on one opposing Pokémon: shown at team preview whenever it is across from you ----

    static String noteKey(String species) {
        return Login.toId(species.replaceFirst("-\\*$", "").replaceFirst("-Mega(-[XYZ])?$", ""));
    }

    String monNote(String species) {
        try { return new JSONObject(prefs.getString("monNotes", "{}")).optString(noteKey(species)); } catch (org.json.JSONException e) { return ""; }
    }

    void editMonNote(String species, Runnable after) {
        String name = species.replaceFirst("-\\*$", "");
        EditText f = act.field("How to play against it", false);
        f.setSingleLine(false);
        f.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        f.setPadding(dp(12), dp(10), dp(12), dp(10));
        f.setText(monNote(species));
        f.setSelection(f.getText().length());
        android.widget.FrameLayout box = new android.widget.FrameLayout(act);
        box.addView(f, new android.widget.FrameLayout.LayoutParams(-1, -2));
        new Sheet(act).setTitle("Note on " + name).setView(box).setPositiveButton("Save", (d, x) -> {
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
    void renderMonNotes() {
        List<String> foe = new ArrayList<>();
        for (String sp : act.battle.foe().preview) foe.add(sp.replaceFirst("-\\*$", ""));
        if (foe.isEmpty()) return;
        LinearLayout w = new LinearLayout(act);
        w.setOrientation(LinearLayout.VERTICAL);
        w.setPadding(dp(12), dp(4), dp(12), dp(4));
        w.setBackground(Views.round(MainActivity.C_PANEL, 12));
        int shown = 0;
        for (String sp : foe) {
            String note = monNote(sp);
            if (note.isEmpty()) continue;
            LinearLayout row = Emerald.hrow(act);
            row.setMinimumHeight(dp(34));
            row.addView(monIcons(java.util.Collections.singletonList(sp), 32, 28));
            SpannableStringBuilder sb = new SpannableStringBuilder(sp);
            sb.setSpan(new ForegroundColorSpan(PsLog.FOE), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new StyleSpan(Typeface.BOLD), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append("  ").append(note);
            TextView t = Views.text(act, "", 13, MainActivity.C_TEXT, false);
            t.setText(sb);
            t.setSingleLine(false); // a note is never cut off
            t.setPadding(dp(6), dp(3), 0, dp(3));
            row.addView(t, MainActivity.textWeight());
            row.setBackground(Emerald.rowRipple());
            row.setContentDescription("Note on " + sp + ": " + note + ". Tap to change it.");
            row.setOnClickListener(v -> editMonNote(sp, act.battleControls::renderControls));
            w.addView(row);
            shown++;
        }
        TextView add = Views.text(act, shown == 0 ? "+  Note on one of their Pokémon" : "+  Another note", 12.5f, act.C_DIM, false);
        add.setGravity(Gravity.CENTER_VERTICAL);
        add.setMinHeight(dp(28));
        add.setBackground(Emerald.rowRipple());
        add.setOnClickListener(v -> new Sheet(act).setTitle("Note on which Pokémon?")
                .setItems(foe.toArray(new String[0]), (d, i) -> editMonNote(foe.get(i), act.battleControls::renderControls)).show());
        w.addView(add);
        act.controls.addView(w, Views.full(-1, 6));
    }

    void renderPlanAtPreview(JSONObject req, JSONArray mons, int pick) {
        List<String> foe = new ArrayList<>();
        for (String sp : act.battle.foe().preview) foe.add(sp.replaceFirst("-\\*$", ""));
        Ledger.Arch a = foe.isEmpty() ? null : Ledger.match(prefs, foe);
        if (a == null) return;
        List<History.E> games = Ledger.archGames(prefs, History.all(prefs), a);
        LinearLayout w = new LinearLayout(act);
        w.setOrientation(LinearLayout.VERTICAL);
        w.setPadding(dp(12), dp(8), dp(12), dp(10));
        GradientDrawable bg = Views.round(MainActivity.C_PANEL, 12);
        bg.setStroke(dp(1.5f), MainActivity.C_ACCENT);
        w.setBackground(bg);
        LinearLayout head = Emerald.hrow(act);
        TextView nm = Views.text(act, "Plan: " + a.name, 14.5f, MainActivity.C_TEXT, true);
        head.addView(nm, MainActivity.textWeight());
        Ledger.WL rec = Ledger.record(games);
        head.addView(Views.text(act, rec.n == 0 ? "First time" : rec.w + "–" + (rec.n - rec.w), 13, act.C_DIM, true));
        w.addView(head);
        int shown = 0;
        for (Ledger.Plan pl : a.plans) {
            if (pl.empty()) continue;
            shown++;
            List<String> l = pl.leads(), b = pl.backs();
            LinearLayout row = Emerald.hrow(act);
            row.setMinimumHeight(dp(40));
            if (!l.isEmpty()) row.addView(monIcons(l, 36, 32));
            if (!l.isEmpty() && !b.isEmpty()) {
                TextView sep = Views.text(act, "then", 11.5f, act.C_DIM, false);
                sep.setPadding(dp(6), 0, dp(6), 0);
                row.addView(sep);
            }
            if (!b.isEmpty()) row.addView(monIcons(b, 36, 32));
            row.addView(new View(act), MainActivity.textWeight());
            Ledger.WL pr = Ledger.record(Ledger.planGames(games, pl));
            if (pr.n > 0) {
                TextView rc = Views.text(act, pr.w + "–" + (pr.n - pr.w), 13, act.C_DIM, true);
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
                TextView use = Views.smallButton(act, "Use", MainActivity.C_ACCENT, v -> {
                    if (act.capture != null) { if (act.previewOrder.isEmpty()) act.capture.select(); else act.capture.change(); }
                    act.previewOrder.clear();
                    act.previewOrder.addAll(order);
                    if (act.previewOrder.size() == pick) {
                        StringBuilder s = new StringBuilder();
                        for (int k : act.previewOrder) s.append(k);
                        for (int k = 1; k <= mons.length(); k++) if (!act.previewOrder.contains(k)) s.append(k);
                        act.sendChoice("team " + s);
                    } else act.refresh();
                });
                use.setContentDescription("Use this plan: pick " + String.join(", ", want));
                row.addView(use, new LinearLayout.LayoutParams(dp(64), dp(36)));
            }
            w.addView(row, Views.full(-1, 4));
            if (!pl.notes.trim().isEmpty()) {
                TextView nt = Views.text(act, pl.notes.trim(), 13, MainActivity.C_TEXT, false);
                nt.setLineSpacing(dp(2), 1f);
                w.addView(nt, Views.full(-1, 2));
            }
        }
        if (shown == 0) w.addView(Views.text(act, "No plan written for this team yet.", 13, act.C_DIM, false), Views.full(-1, 4));
        act.controls.addView(w, Views.full(-1, 6));
    }
}
