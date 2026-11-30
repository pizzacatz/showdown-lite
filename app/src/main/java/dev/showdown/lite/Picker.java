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
        Entry(String id, String label, String sub) { this.id = id; this.label = label; this.sub = sub; }
    }

    private Picker() { }

    /** Shows the list; pick() gets the chosen entry's id. withSearch=false for short lists. */
    static void show(Context c, String title, List<Entry> all, boolean withSearch, Consumer<String> pick) {
        Dialog d = new Dialog(c);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Emerald.window(Emerald.WIN));
        box.setPadding(dp(14), dp(12), dp(14), dp(10));
        LinearLayout top = Emerald.hrow(c);
        top.addView(Emerald.title(c, title, 18), new LinearLayout.LayoutParams(0, -2, 1));
        TextView close = Views.text(c, "Close", 15, Emerald.VAL, true);
        close.setPadding(dp(12), dp(8), dp(4), dp(8));
        close.setOnClickListener(v -> d.dismiss());
        top.addView(close);
        box.addView(top);

        List<Entry> shown = new ArrayList<>(all);
        BaseAdapter ad = new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View cv, ViewGroup parent) {
                Row r = cv instanceof Row ? (Row) cv : new Row(c);
                r.bind(shown.get(i));
                return r;
            }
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
                @Override public void afterTextChanged(Editable e) {
                    String k = Login.toId(e.toString());
                    shown.clear();
                    if (k.isEmpty()) shown.addAll(all);
                    else {
                        List<Entry> later = new ArrayList<>(); // name starts with the query first, then contains it
                        for (Entry en : all) {
                            String n = Login.toId(en.label);
                            if (n.startsWith(k)) shown.add(en);
                            else if (n.contains(k) || (en.search != null && en.search.toLowerCase(Locale.ROOT).contains(e.toString().trim().toLowerCase(Locale.ROOT))))
                                later.add(en);
                        }
                        shown.addAll(later);
                    }
                    ad.notifyDataSetChanged();
                }
            });
            box.addView(q, Views.full(44, 8));
        }
        ListView lv = new ListView(c);
        lv.setDivider(new ColorDrawable(Emerald.DIVIDER));
        lv.setDividerHeight(1);
        lv.setAdapter(ad);
        lv.setOnItemClickListener((p, v, i, id) -> { d.dismiss(); pick.accept(shown.get(i).id); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, 1);
        lp.topMargin = dp(8);
        box.addView(lv, lp);
        if (all.isEmpty()) box.addView(Emerald.dim(c, "Nothing to pick (the app's Pokédex data didn't load).", 14));

        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int h = c.getResources().getDisplayMetrics().heightPixels;
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, withSearch || all.size() > 8 ? h * 4 / 5 : WindowManager.LayoutParams.WRAP_CONTENT);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        }
        d.show();
    }

    private static final class Row extends LinearLayout {
        final View swatch;
        final ImageView icon;
        final TextView label, sub;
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
            icon = new ImageView(c);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            addView(icon, new LayoutParams(dp(44), dp(40)));
            LinearLayout col = new LinearLayout(c);
            col.setOrientation(VERTICAL);
            label = Emerald.title(c, "", 16);
            sub = Emerald.dim(c, "", 13);
            col.addView(label);
            col.addView(sub);
            LayoutParams cp = new LayoutParams(0, -2, 1);
            cp.leftMargin = dp(8);
            addView(col, cp);
        }
        void bind(Entry e) {
            swatch.setVisibility(e.swatch != 0 ? VISIBLE : GONE);
            if (e.swatch != 0) swatch.setBackground(Views.round(e.swatch, 2));
            icon.setVisibility(e.icon != null ? VISIBLE : GONE);
            if (e.icon != null) Icons.load(icon, e.icon);
            label.setText(e.label);
            sub.setText(e.sub == null ? "" : e.sub);
            sub.setVisibility(e.sub == null || e.sub.isEmpty() ? GONE : VISIBLE);
        }
    }
}
