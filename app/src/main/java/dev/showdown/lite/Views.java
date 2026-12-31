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

    /** Options → Tap feedback: a light tick on every tap of a button, row or other control. Off unless asked for. */
    static volatile boolean tapHaptics;
    private static float tapX, tapY;
    private static boolean tapOn, tapHeld; // tapHeld: what was touched has its own long press

    /**
     * Called with every touch a window gets (the activity and each sheet), before the views see it. A touch
     * that goes down on something tappable and comes up without having moved (so not a scroll or a drag) or
     * been a long press (which has its own buzz) gives one tick. Nothing is added to the views themselves, so
     * every button in the app is covered, and with the option off this is one boolean check per touch.
     */
    static void tapTouch(android.view.View root, android.view.MotionEvent ev) {
        if (!tapHaptics || !haptics || root == null) return;
        switch (ev.getActionMasked()) {
            case android.view.MotionEvent.ACTION_DOWN:
                tapX = ev.getRawX();
                tapY = ev.getRawY();
                tapHeld = false;
                tapOn = hit(root, (int) tapX, (int) tapY) == 1;
                break;
            case android.view.MotionEvent.ACTION_MOVE:
                if (tapOn && Math.hypot(ev.getRawX() - tapX, ev.getRawY() - tapY) > android.view.ViewConfiguration.get(root.getContext()).getScaledTouchSlop()) tapOn = false;
                break;
            case android.view.MotionEvent.ACTION_UP:
                // A slow press still presses the button. Only something with its own long press is left to that.
                if (tapOn && (!tapHeld || ev.getEventTime() - ev.getDownTime() < android.view.ViewConfiguration.getLongPressTimeout())) {
                    root.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY, android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
                }
                tapOn = false;
                break;
            case android.view.MotionEvent.ACTION_CANCEL:
            case android.view.MotionEvent.ACTION_POINTER_DOWN:
                tapOn = false;
                break;
        }
    }

    /**
     * What a touch at this point of the screen lands on, looking from the top view down: 1 for something that
     * answers a tap (a button, or a label or icon inside one; text fields don't count), -1 for something that
     * only covers what is under it (a page over the tab bar, a picture, a plain label), 0 for nothing drawn.
     */
    /** A control that gives its own feedback (the vibration switch): a tap on it gets no tick from here. */
    static java.lang.ref.WeakReference<android.view.View> quiet;

    private static int hit(android.view.View v, int x, int y) {
        if (v.getVisibility() != android.view.View.VISIBLE) return 0;
        if (quiet != null && quiet.get() == v) {
            int[] q = new int[2];
            v.getLocationOnScreen(q);
            return x < q[0] || y < q[1] || x >= q[0] + v.getWidth() || y >= q[1] + v.getHeight() ? 0 : -2; // -2: no tick, whatever it sits in
        }
        int[] at = new int[2];
        v.getLocationOnScreen(at);
        if (x < at[0] || y < at[1] || x >= at[0] + v.getWidth() || y >= at[1] + v.getHeight()) return 0;
        boolean covered = false;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = g.getChildCount() - 1; i >= 0 && !covered; i--) {
                int r = hit(g.getChildAt(i), x, y);
                if (r == 1 || r == -2) return r;
                covered = r == -1;
            }
        } else covered = v.getClass() != android.view.View.class; // a label or picture; a bare View is only a spacer
        if (v.isEnabled() && v.isClickable() && v.hasOnClickListeners() && !(v instanceof android.widget.EditText)) { tapHeld = v.isLongClickable(); return 1; }
        return covered || v.getBackground() != null || v.isClickable() ? -1 : 0;
    }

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

    // Corner sizes, by what a thing is and how tall it is: the same radius looks rounder on a shorter button.
    // Squarer means "does something"; fully round means a state (a toggle, a filter, a readout).
    static final float R_LARGE = 12; // buttons over about 40dp tall
    static final float R_TILE = 10;  // moves, targets, switches
    static final float R_SMALL = 8;  // buttons up to about 40dp tall
    static final float R_TAG = 4;    // type tags
    static final float R_ROUND = 16; // toggles, filter chips, the timer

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

    /**
     * For a one-line label in a box that does not grow, when the phone's text size is turned up: the text
     * shrinks until it fits, so it is neither cut off nor ended with "…". At the normal text size this does
     * nothing. heightDp is the label's height at the normal size (0 = leave its height alone). Call it after
     * the label has been added to its parent.
     */
    static void fitLine(TextView t, int heightDp) { fitLine(t, heightDp, false); }

    /** always: also at the normal text size, for a label whose text can be longer than its box (a long move name). */
    static void fitLine(TextView t, int heightDp, boolean always) {
        android.content.res.Resources r = t.getResources();
        if (!always && r.getConfiguration().fontScale <= 1.01f) return;
        int max = Math.max(9, Math.round(t.getTextSize() / r.getDisplayMetrics().density));
        t.setSingleLine(false);
        t.setMaxLines(1);
        t.setAutoSizeTextTypeUniformWithConfiguration(8, max, 1, android.util.TypedValue.COMPLEX_UNIT_DIP);
        android.view.ViewGroup.LayoutParams lp = t.getLayoutParams();
        if (lp != null && heightDp > 0) { lp.height = dp(heightDp); t.setLayoutParams(lp); }
    }

    /**
     * For a label that may wrap between words but must never break inside one ("Amoongus / s"): once it has
     * its width, the text is made smaller, down to 10sp, until its longest word fits on a line.
     */
    static void fitWords(TextView t) {
        float min = 10 * t.getResources().getDisplayMetrics().scaledDensity;
        t.addOnLayoutChangeListener((v, l, tp, r, b, ol, ot, or, ob) -> {
            android.text.Layout lay = t.getLayout();
            if (lay == null || t.getTextSize() <= min) return;
            CharSequence s = lay.getText();
            boolean broken = false; // a line that ends inside a word
            for (int i = 0; i < lay.getLineCount() - 1 && !broken; i++) {
                int e = lay.getLineEnd(i);
                broken = e > 0 && e < s.length() && !Character.isWhitespace(s.charAt(e - 1)) && !Character.isWhitespace(s.charAt(e));
            }
            if (broken) t.post(() -> t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t.getTextSize() - 1)); // laid out again, and looked at again
        });
    }

    static TextView button(Context c, CharSequence label, int color, View.OnClickListener l) {
        TextView b = text(c, label, 17, Color.WHITE, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(ripple(color, R_LARGE));
        b.setMinHeight(dp(54));
        b.setPadding(dp(12), dp(8), dp(12), dp(8));
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnClickListener(l);
        return b;
    }

    /** button() for a place up to about 40dp tall: smaller corners to match. */
    static TextView smallButton(Context c, CharSequence label, int color, View.OnClickListener l) {
        TextView b = button(c, label, color, l);
        b.setBackground(ripple(color, R_SMALL));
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
                    chip.setBackground(round(darken(Dex.typeColor(t), 0.75f), R_TAG));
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
