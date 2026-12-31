package dev.showdown.lite;

import static dev.showdown.lite.Views.dp;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** A searchable list in a window (the team editor's species, item, move and stat pickers). */
final class Picker {
    static final class Entry {
        final String id, label, sub;
        String icon;      // species name for a Pokémon icon, or null
        int swatch;       // a colour strip on the left (move type), or 0
        String search;    // extra words the search matches
        int pct = -1;     // usage percent (sorting "Most used"), -1 = not in the usage stats
        int power;        // a move's base power (sorting "Power")
        String type = ""; // a move's type (sorting "Type"); shown as a labelled chip at the left
        String note;      // a second line under sub that may wrap (what an item or move does), or null
        String right;     // text for the right edge in place of "N% use" ("36% of teams"), or null
        Entry(String id, String label, String sub) { this.id = id; this.label = label; this.sub = sub; }
    }

    /** A sort the list offers (chips under the search box); the first one is the default. */
    static final class Sort {
        final String name; final java.util.Comparator<Entry> cmp;
        Sort(String name, java.util.Comparator<Entry> cmp) { this.name = name; this.cmp = cmp; }
    }

    static final java.util.Comparator<Entry> BY_NAME = (a, b) -> a.label.compareToIgnoreCase(b.label);
    static final java.util.Comparator<Entry> BY_USAGE = (a, b) -> a.pct != b.pct ? Integer.compare(b.pct, a.pct) : BY_NAME.compare(a, b);

    /** The current choice's id or label: its row gets a tick. Set just before show(), which uses it once. */
    static String mark;

    private Picker() { }

    static void show(Context c, String title, List<Entry> all, boolean withSearch, Consumer<String> pick) {
        show(c, title, all, withSearch, null, null, null, pick);
    }

    /** Shows the list; pick() gets the chosen entry's id. withSearch=false for short lists. */
    /**
     * sorts: offered orders (null = keep the list's order). hidden: entries left out until the
     * hiddenLabel button at the bottom is tapped (other Pokémon's Mega Stones).
     */
    static void show(Context c, String title, List<Entry> given, boolean withSearch, List<Sort> sorts,
                     List<Entry> hidden, String hiddenLabel, Consumer<String> pick) {
        List<Entry> all = new ArrayList<>(given);
        final String marked = mark;
        mark = null;
        final boolean[] showHidden = {false};
        final int[] sortIx = {0};
        Dialog d = new Dialog(c) {
            @Override public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
                if (getWindow() != null) Views.tapTouch(getWindow().getDecorView(), ev);
                return super.dispatchTouchEvent(ev);
            }
        };
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        // A sheet from the bottom, like the app's other dialogs: a handle, the title, and the back gesture closes it.
        android.graphics.drawable.GradientDrawable sbg = new android.graphics.drawable.GradientDrawable();
        sbg.setColor(Emerald.WIN);
        float rad = dp(18);
        sbg.setCornerRadii(new float[]{rad, rad, rad, rad, 0, 0, 0, 0});
        if (!Emerald.dark) sbg.setStroke(dp(2), Emerald.FRAME);
        box.setBackground(sbg);
        box.setPadding(dp(14), dp(8), dp(14), dp(10));
        View grab = new View(c);
        grab.setBackground(Views.round(Emerald.dark ? 0xFF4A5260 : Emerald.DIVIDER, 2));
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(dp(36), dp(4));
        gl.gravity = Gravity.CENTER_HORIZONTAL;
        gl.bottomMargin = dp(8);
        box.addView(grab, gl);
        LinearLayout top = Emerald.hrow(c);
        top.addView(Emerald.title(c, title, 18), new LinearLayout.LayoutParams(0, -2, 1));
        box.addView(top);

        List<Entry> shown = new ArrayList<>(all);
        BaseAdapter ad = new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View cv, ViewGroup parent) {
                Row r = cv instanceof Row ? (Row) cv : new Row(c);
                Entry en = shown.get(i);
                r.bind(en, marked != null && !marked.isEmpty() && (marked.equalsIgnoreCase(en.id) || marked.equalsIgnoreCase(en.label)));
                return r;
            }
        };
        final String[] query = {""};
        Runnable refresh = () -> {
            List<Entry> src = new ArrayList<>(all);
            if (showHidden[0] && hidden != null) src.addAll(hidden);
            if (sorts != null && !sorts.isEmpty()) {
                // "No item" / neutral rows (no label sort key) stay on top
                List<Entry> pinned = new ArrayList<>();
                src.removeIf(e -> { if (e.id.isEmpty()) { pinned.add(e); return true; } return false; });
                src.sort(sorts.get(sortIx[0]).cmp);
                src.addAll(0, pinned);
            }
            String k = Login.toId(query[0]);
            shown.clear();
            if (k.isEmpty()) shown.addAll(src);
            else {
                String low = query[0].trim().toLowerCase(Locale.ROOT);
                List<Entry> later = new ArrayList<>(); // name starts with the query first, then contains it
                for (Entry en : src) {
                    String n = Login.toId(en.label);
                    if (n.startsWith(k)) shown.add(en);
                    else if (n.contains(k) || (en.search != null && en.search.toLowerCase(Locale.ROOT).contains(low))) later.add(en);
                }
                shown.addAll(later);
            }
            ad.notifyDataSetChanged();
        };
        if (withSearch) {
            EditText q = new EditText(c);
            q.setHint("Search");
            q.setHintTextColor(Emerald.HINT);
            q.setTextColor(Emerald.TTL);
            q.setTextSize(15);
            q.setSingleLine();
            q.setBackground(Emerald.field());
            q.setPadding(dp(12), 0, dp(12), 0);
            q.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            q.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int n) { }
                @Override public void onTextChanged(CharSequence s, int a, int b, int n) { }
                @Override public void afterTextChanged(Editable e) { query[0] = e.toString(); refresh.run(); }
            });
            box.addView(q, Views.full(44, 8));
        }
        if (sorts != null && sorts.size() > 1) {
            LinearLayout row = Emerald.hrow(c);
            row.addView(Views.text(c, "Sort", 13, Emerald.LBL, true), new LinearLayout.LayoutParams(-2, -2));
            List<TextView> chips = new ArrayList<>();
            Runnable paint = () -> {
                for (int i = 0; i < chips.size(); i++) {
                    boolean on = i == sortIx[0];
                    TextView t = chips.get(i);
                    t.setTextColor(on ? 0xFFFFFFFF : Emerald.TTL);
                    t.setBackground(on ? Views.round(Emerald.ACCENT == Emerald.WIN ? Emerald.VAL : Emerald.ACCENT, Views.R_ROUND)
                            : Views.round(Emerald.BTN == Emerald.WIN ? Emerald.FIELD : Emerald.BTN, Views.R_ROUND));
                }
            };
            for (int i = 0; i < sorts.size(); i++) {
                int ix = i;
                TextView t = Views.text(c, sorts.get(i).name, 13, Emerald.TTL, true);
                t.setGravity(Gravity.CENTER);
                t.setPadding(dp(12), 0, dp(12), 0);
                t.setOnClickListener(v -> { sortIx[0] = ix; paint.run(); refresh.run(); });
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(32));
                p.leftMargin = dp(8);
                row.addView(t, p);
                chips.add(t);
            }
            paint.run();
            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(c);
            hs.setHorizontalScrollBarEnabled(false);
            hs.addView(row);
            box.addView(hs, Views.full(-2, 8));
        }
        ListView lv = new ListView(c);
        lv.setDivider(new ColorDrawable(Emerald.DIVIDER));
        lv.setDividerHeight(1);
        lv.setAdapter(ad);
        lv.setOnItemClickListener((p, v, i, id) -> { d.dismiss(); pick.accept(shown.get(i).id); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, 1);
        lp.topMargin = dp(8);
        box.addView(lv, lp);
        if (hidden != null && !hidden.isEmpty()) {
            TextView more = Views.text(c, hiddenLabel + " (" + hidden.size() + ")", 14, Emerald.VAL, true);
            more.setGravity(Gravity.CENTER);
            more.setBackground(Emerald.rowRipple());
            more.setOnClickListener(v -> {
                showHidden[0] = !showHidden[0];
                more.setText(showHidden[0] ? "Hide them again" : hiddenLabel + " (" + hidden.size() + ")");
                refresh.run();
            });
            box.addView(more, Views.full(44, 4));
        }
        refresh.run();
        if (all.isEmpty()) box.addView(Emerald.dim(c, "Nothing to pick (the app's Pokédex data didn't load).", 14));

        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int h = c.getResources().getDisplayMetrics().heightPixels;
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, withSearch || all.size() > 8 ? h * 4 / 5 : WindowManager.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            w.setWindowAnimations(android.R.style.Animation_InputMethod);
            w.setDimAmount(0.7f);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        }
        d.show();
    }

    private static final class Row extends LinearLayout {
        final View swatch;
        final ImageView icon;
        final TextView label, sub, note, use, chip;
        Row(Context c) {
            super(c);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(dp(52));
            setPadding(0, dp(4), dp(6), dp(4));
            swatch = new View(c);
            LayoutParams sp = new LayoutParams(dp(5), dp(36));
            sp.rightMargin = dp(10);
            addView(swatch, sp);
            // A move's type: the same labelled chip the Pokémon editor's move rows carry.
            chip = Views.text(c, "", 10, 0xFFFFFFFF, true);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine();
            LayoutParams tp = new LayoutParams(dp(62), dp(22));
            tp.leftMargin = dp(2);
            addView(chip, tp);
            icon = new ImageView(c);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            addView(icon, new LayoutParams(dp(44), dp(40)));
            LinearLayout col = new LinearLayout(c);
            col.setOrientation(VERTICAL);
            label = Emerald.title(c, "", 16);
            sub = Emerald.dim(c, "", 13);
            note = Emerald.dim(c, "", 12);
            note.setSingleLine(false); // what it does, in full: it wraps rather than being cut off
            col.addView(label);
            col.addView(sub);
            col.addView(note);
            LayoutParams cp = new LayoutParams(0, -2, 1);
            cp.leftMargin = dp(8);
            addView(col, cp);
            // Right edge: how often it is used ("53% use"), or a tick on the current choice.
            use = Views.text(c, "", 12.5f, Emerald.DIM, false);
            use.setGravity(Gravity.END);
            use.setPadding(dp(8), 0, dp(4), 0);
            addView(use);
        }
        void bind(Entry e, boolean current) {
            use.setText(current ? "✓" : e.right != null ? e.right : e.pct > 0 ? e.pct + "% use" : "");
            use.setTextColor(current ? Emerald.VAL : Emerald.DIM);
            use.setTextSize(current ? 18 : 12.5f);
            label.setTextColor(current ? Emerald.VAL : Emerald.TTL);
            boolean typed = !e.type.isEmpty();
            chip.setVisibility(typed ? VISIBLE : GONE);
            if (typed) {
                chip.setText(e.type.toUpperCase(Locale.ROOT));
                chip.setBackground(Views.round(Views.darken(Dex.typeColor(e.type), 0.8f), Views.R_TAG));
            }
            swatch.setVisibility(e.swatch != 0 && !typed ? VISIBLE : GONE);
            if (e.swatch != 0 && !typed) swatch.setBackground(Views.round(e.swatch, 2));
            note.setText(e.note == null ? "" : e.note);
            note.setVisibility(e.note == null || e.note.isEmpty() ? GONE : VISIBLE);
            icon.setVisibility(e.icon != null ? VISIBLE : GONE);
            if (e.icon != null) Icons.load(icon, e.icon);
            label.setText(e.label);
            sub.setText(e.sub == null ? "" : e.sub);
            sub.setVisibility(e.sub == null || e.sub.isEmpty() ? GONE : VISIBLE);
        }
    }
}
