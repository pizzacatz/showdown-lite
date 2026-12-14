package dev.showdown.lite;

import static dev.showdown.lite.Views.dp;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The menu look borrowed from Showdown Advance (docs/main-menu-design.md): framed white windows on a
 * flat periwinkle background, two text roles (grey labels, blue values), no pixel font.
 */
final class Emerald {
    // Colours are set by apply(): Advance's light palette, or a dark one (the default).
    static int BG, FRAME, INNER, WIN, LBL, TTL, VAL, DIM, NAVY, SEARCHING, ERR, DIVIDER, HINT;
    static int FIELD;
    // Filled buttons (dark theme = the battle menu's look): plain button, main action, cancel.
    static int BTN, ACCENT, RED, ON_FILL;
    /** Home: best-of-N (Bo3) format buttons. */
    static int BESTOF;
    static boolean dark;
    static final int WHITE = 0xFFFFFFFF;
    static final int DOT_GREEN = 0xFF41D541, RIM_GREEN = 0xFF106A10, DOT_GRAY = 0xFFB4B4B4, RIM_GRAY = 0xFF5A5A5A,
            DOT_RED = 0xFFFF3131, RIM_RED = 0xFF8B1010;

    static { apply(true); }

    static void apply(boolean darkMode) {
        dark = darkMode;
        if (darkMode) {
            // The battle screen's palette (MainActivity C_BG / C_PANEL / C_BTN / C_ACCENT / C_RED / C_TEXT / C_DIM).
            BG = 0xFF0F1115; WIN = 0xFF161A21; FRAME = 0; INNER = 0;
            LBL = 0xFF9AA3AE; TTL = 0xFFE6E9EE; VAL = 0xFF7FA8FF; DIM = 0xFF9AA3AE; NAVY = 0xFF9AA3AE;
            SEARCHING = 0xFFD9443F; ERR = 0xFFFF7A70; DIVIDER = 0xFF262C36; HINT = 0xFF7C8594;
            FIELD = 0xFF0F1115; BTN = 0xFF262C36; ACCENT = 0xFF3D7BF0; RED = 0xFFD9443F; ON_FILL = 0xFFFFFFFF;
            BESTOF = 0xFF2E9E5B;
        } else {
            BG = 0xFF8B94FF; FRAME = 0xFF52526A; INNER = 0xFFE2E2EC; WIN = 0xFFFFFFFF;
            LBL = 0xFF5A5A5A; TTL = 0xFF3A3A3A; VAL = 0xFF3152CD; DIM = 0xFF666666; NAVY = 0xFF1F2552;
            SEARCHING = 0xFFEEF2FF; ERR = 0xFF9A1C1C; DIVIDER = 0xFFD0D0DC; HINT = 0xFF6B6B6B;
            FIELD = 0xFFF6F6F2; BTN = WIN; ACCENT = WIN; RED = SEARCHING; ON_FILL = TTL;
            BESTOF = 0xFFDDF3E3;
        }
    }

    private Emerald() { }

    /** A window: 3dp dark frame, 3dp light inner rim, filled. Dark theme: a flat rounded panel, no frame. */
    static Drawable window(int fill) {
        if (dark) {
            GradientDrawable g = new GradientDrawable();
            g.setColor(fill);
            g.setCornerRadius(dp(12));
            return g;
        }
        GradientDrawable outer = new GradientDrawable();
        outer.setColor(fill);
        outer.setCornerRadius(dp(8));
        outer.setStroke(dp(3), FRAME);
        GradientDrawable inner = new GradientDrawable();
        inner.setColor(0);
        inner.setCornerRadius(dp(5));
        inner.setStroke(dp(3), INNER);
        LayerDrawable ld = new LayerDrawable(new Drawable[]{outer, inner});
        ld.setLayerInset(1, dp(3), dp(3), dp(3), dp(3));
        return ld;
    }

    /** A window that reacts to touch. */
    static Drawable button(int fill) {
        return new RippleDrawable(ColorStateList.valueOf(dark ? 0x40FFFFFF : 0x3331527B), window(fill), null);
    }

    /** The chosen one of a list (team in use): outlined in the accent. */
    static Drawable selected(int fill) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(dark ? 12 : 8));
        g.setStroke(dp(dark ? 2 : 3), dark ? ACCENT : VAL);
        return new RippleDrawable(ColorStateList.valueOf(dark ? 0x40FFFFFF : 0x3331527B), g, null);
    }

    /** An on/off switch (38×22dp): blue track and thumb on the right when on. */
    static View toggle(Context c, boolean on) {
        android.widget.FrameLayout f = new android.widget.FrameLayout(c);
        GradientDrawable track = new GradientDrawable();
        track.setCornerRadius(dp(11));
        track.setColor(on ? (dark ? ACCENT : VAL) : (dark ? 0xFF3A414D : 0xFFB8BCC8));
        f.setBackground(track);
        View thumb = new View(c);
        GradientDrawable t = new GradientDrawable();
        t.setShape(GradientDrawable.OVAL);
        t.setColor(on ? 0xFFFFFFFF : (dark ? 0xFFC9CED6 : 0xFFFFFFFF));
        thumb.setBackground(t);
        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(dp(16), dp(16),
                Gravity.CENTER_VERTICAL | (on ? Gravity.END : Gravity.START));
        lp.setMargins(dp(3), 0, dp(3), 0);
        f.addView(thumb, lp);
        return f;
    }

    /** A plain touch highlight for rows inside a window. */
    static Drawable rowRipple() {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadius(dp(6));
        return new RippleDrawable(ColorStateList.valueOf(0x3331527B), null, mask);
    }

    static GradientDrawable field() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(FIELD);
        g.setCornerRadius(dp(dark ? 10 : 6));
        if (!dark) g.setStroke(dp(2), FRAME);
        return g;
    }

    static View dot(Context c, int fill, int rim) {
        View v = new View(c);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(fill);
        g.setStroke(dp(2), rim);
        v.setBackground(g);
        return v;
    }

    /**
     * The green of a win or a good rate and the red of a loss or a bad one, as text. On the light theme's white
     * they are darker than on the dark theme's panels, so both read at 4.5 to 1 or better.
     */
    static int good() { return dark ? 0xFF2E9E4F : 0xFF1B7A39; }
    static int bad() { return dark ? 0xFFE5484D : 0xFFC62F35; }

    static LinearLayout win(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(window(WIN));
        l.setPadding(dp(14), dp(12), dp(14), dp(12));
        return l;
    }

    static LinearLayout hrow(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    /** Grey, small caps: what a thing is. */
    static TextView label(Context c, String s) {
        TextView t = Views.text(c, s.toUpperCase(), 12, LBL, true);
        t.setLetterSpacing(0.09f);
        return t;
    }

    static TextView title(Context c, String s, float sp) {
        TextView t = Views.text(c, s, sp, TTL, true);
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    /** Blue: what is set (it changes). */
    static TextView value(Context c, String s, float sp) {
        TextView t = Views.text(c, s, sp, VAL, false);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    static TextView dim(Context c, String s, float sp) {
        TextView t = Views.text(c, s, sp, DIM, false);
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }
}
