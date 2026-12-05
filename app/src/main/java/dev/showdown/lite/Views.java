package dev.showdown.lite;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Map;

/** Programmatic view helpers (no XML inflation = faster first frame). */
final class Views {
    static float density = 1f;

    /** Options → Vibration: off stops every vibration in the app (button feedback and the timer warnings). */
    static volatile boolean haptics = true;

    /** A short haptic tick on v, unless vibration is off. */
    static void haptic(android.view.View v, int type) { if (haptics) v.performHapticFeedback(type); }

    /**
     * Android's own touch feedback (the buzz on a long press) is set per view: with vibration off, turn it
     * off for every view under root (and back on when vibration is turned on again).
     */
    static void applyHaptics(android.view.View root) {
        root.setHapticFeedbackEnabled(haptics);
        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) applyHaptics(g.getChildAt(i));
        }
    }

    static int dp(float v) { return Math.round(v * density); }

    static GradientDrawable round(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    static Drawable ripple(int color, float radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), round(color, radiusDp), round(Color.WHITE, radiusDp));
    }

    /**
     * The "opens something" arrow at the right of a row: a drawn icon, not the "›" character, whose glyph
     * sits below the middle of its line and so never lined up with the row's text.
     */
    static android.widget.ImageView chevron(Context c, int color) {
        android.widget.ImageView v = new android.widget.ImageView(c);
        v.setImageResource(R.drawable.ic_chevron);
        v.setColorFilter(color);
        v.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(20), dp(20)));
        return v;
    }

    static TextView text(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setIncludeFontPadding(false);
        return t;
    }

    static TextView button(Context c, CharSequence label, int color, View.OnClickListener l) {
        TextView b = text(c, label, 17, Color.WHITE, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(ripple(color, 12));
        b.setMinHeight(dp(54));
        b.setPadding(dp(12), dp(8), dp(12), dp(8));
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnClickListener(l);
        return b;
    }

    static void enable(View v, boolean on) {
        v.setEnabled(on);
        v.setAlpha(on ? 1f : 0.35f);
    }

    static LinearLayout.LayoutParams full(int heightDp, int topMarginDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                heightDp < 0 ? LinearLayout.LayoutParams.WRAP_CONTENT : dp(heightDp));
        p.topMargin = dp(topMarginDp);
        return p;
    }

    static LinearLayout.LayoutParams weight(float w) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT);
        p.weight = w;
        return p;
    }

    static int darken(int c, float f) {
        return Color.argb(255, (int) (Color.red(c) * f), (int) (Color.green(c) * f), (int) (Color.blue(c) * f));
    }

    static int hpColor(float f) {
        return f > 0.5f ? 0xFF3FD06B : f > 0.2f ? 0xFFF2C230 : 0xFFEF4B4B;
    }

    /** Simple HP bar. */
    static final class HpBar extends View {
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG), fg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private float frac = 1f;

        HpBar(Context c) {
            super(c);
            bg.setColor(0xFF2A2F38);
        }

        void set(float f) {
            frac = f;
            fg.setColor(hpColor(f));
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float rad = getHeight() / 2f;
            r.set(0, 0, getWidth(), getHeight());
            c.drawRoundRect(r, rad, rad, bg);
            if (frac > 0) {
                r.right = Math.max(getHeight(), getWidth() * frac);
                c.drawRoundRect(r, rad, rad, fg);
            }
        }
    }

    /** Name / types / HP / status / boosts / team dots for one side's active Pokémon. */
    static final class MonCard extends LinearLayout {
        final TextView name, lvl, hpText, extra, team;
        final LinearLayout types;
        final HpBar bar;
        final boolean compact;
        boolean showTeam = true;

        MonCard(Context c, boolean alignRight) { this(c, alignRight, false); }

        /** compact = doubles layout (half-width card). */
        MonCard(Context c, boolean alignRight, boolean compact) {
            super(c);
            this.compact = compact;
            setOrientation(VERTICAL);
            if (compact) setPadding(dp(7), dp(5), dp(7), dp(5));
            else setPadding(dp(10), dp(6), dp(10), dp(6));
            setBackground(round(0xCC161A21, 12));
            int g = alignRight ? Gravity.END : Gravity.START;

            LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER_VERTICAL | g);
            name = text(c, "", compact ? 14 : 17, Color.WHITE, true);
            name.setSingleLine();
            name.setEllipsize(TextUtils.TruncateAt.END);
            lvl = text(c, "", compact ? 10 : 12, 0xFF9AA3AE, false);
            lvl.setPadding(dp(6), 0, 0, 0);
            row.addView(name);
            row.addView(lvl);
            addView(row, full(-1, 0));

            types = new LinearLayout(c);
            types.setGravity(g);
            addView(types, full(-1, compact ? 3 : 4));

            bar = new HpBar(c);
            addView(bar, full(compact ? 7 : 9, compact ? 4 : 6));

            LinearLayout r3 = new LinearLayout(c);
            r3.setGravity(Gravity.CENTER_VERTICAL | g);
            hpText = text(c, "", compact ? 12 : 14, Color.WHITE, true);
            extra = text(c, "", compact ? 10 : 12, 0xFFE6E9EE, true);
            extra.setPadding(dp(compact ? 5 : 8), 0, 0, 0);
            extra.setSingleLine();
            extra.setEllipsize(TextUtils.TruncateAt.END);
            r3.addView(hpText);
            r3.addView(extra);
            addView(r3, full(-1, compact ? 3 : 5));

            team = text(c, "", 11, 0xFFB8C0CC, false);
            team.setGravity(g);
            team.setLetterSpacing(0.15f);
            addView(team, full(-1, 4));
        }

        void bind(Battle.Mon m, Battle.Side s, boolean mine) {
            if (m == null) {
                name.setText(s.name.isEmpty() ? "—" : s.name);
                lvl.setText("");
                types.removeAllViews();
                bar.set(0);
                hpText.setText("");
                extra.setText("");
            } else {
                name.setText(Battle.shown(m, mine));
                lvl.setText(m.level == 100 ? "" : "Lv" + m.level);
                types.removeAllViews();
                String[] ts = m.types();
                if (ts != null) for (String t : ts) {
                    TextView chip = text(getContext(), t.toUpperCase(), compact ? 8.5f : 10, Color.WHITE, true);
                    chip.setPadding(dp(6), dp(2), dp(6), dp(2));
                    chip.setBackground(round(darken(Dex.typeColor(t), 0.75f), 4));
                    LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                    lp.rightMargin = dp(4);
                    types.addView(chip, lp);
                }
                bar.set(m.frac());
                int pct = Math.round(m.frac() * 100);
                hpText.setText(mine && m.maxhp != 100 && !compact ? m.hp + "/" + m.maxhp + "  " + pct + "%" : pct + "%");
                StringBuilder e = new StringBuilder();
                if (!m.status.isEmpty()) e.append(m.status.toUpperCase()).append("  ");
                for (Map.Entry<String, Integer> b : m.boosts.entrySet())
                    e.append(Battle.statName(b.getKey())).append(b.getValue() > 0 ? "+" : "").append(b.getValue()).append(' ');
                extra.setText(e.toString().trim());
                extra.setTextColor(m.status.isEmpty() ? 0xFFE6E9EE : Battle.statusColor(m.status));
            }
            team.setVisibility(showTeam ? VISIBLE : GONE);
            if (!showTeam) return;
            StringBuilder d = new StringBuilder();
            int fainted = s.fainted();
            int total = s.teamSize > 0 ? s.teamSize : s.team.size();
            for (int i = 0; i < total; i++) d.append(i < total - fainted ? '●' : '○');
            team.setText(d);
        }
    }
}
