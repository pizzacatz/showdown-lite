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
    static int FIELD, MSG_BG, MSG_FRAME, MSG_INNER;
    static boolean dark;
    static final int WHITE = 0xFFFFFFFF;
    static final int DOT_GREEN = 0xFF41D541, RIM_GREEN = 0xFF106A10, DOT_GRAY = 0xFFB4B4B4, RIM_GRAY = 0xFF5A5A5A,
            DOT_RED = 0xFFFF3131, RIM_RED = 0xFF8B1010;

    static { apply(true); }

    static void apply(boolean darkMode) {
        dark = darkMode;
        if (darkMode) {
            BG = 0xFF161B26; FRAME = 0xFF5A6478; INNER = 0xFF2E3748; WIN = 0xFF232B3A;
            LBL = 0xFFA3ADBD; TTL = 0xFFE8ECF2; VAL = 0xFF8DB0FF; DIM = 0xFFA0A8B4; NAVY = 0xFFC6CEDB;
            SEARCHING = 0xFF2A3A5C; ERR = 0xFFFF8A80; DIVIDER = 0xFF3A4458; HINT = 0xFF7D8696;
            FIELD = 0xFF1B2230; MSG_BG = 0xFF1E2633; MSG_FRAME = 0xFF2FB592; MSG_INNER = 0xFF234239;
        } else {
            BG = 0xFF8B94FF; FRAME = 0xFF52526A; INNER = 0xFFE2E2EC; WIN = 0xFFFFFFFF;
            LBL = 0xFF5A5A5A; TTL = 0xFF3A3A3A; VAL = 0xFF3152CD; DIM = 0xFF666666; NAVY = 0xFF1F2552;
            SEARCHING = 0xFFEEF2FF; ERR = 0xFF9A1C1C; DIVIDER = 0xFFD0D0DC; HINT = 0xFF8A8A8A;
            FIELD = 0xFFF6F6F2; MSG_BG = 0xFFF6F6F2; MSG_FRAME = 0xFF2FD5A4; MSG_INNER = 0xFFC4F6E6;
        }
    }

    private Emerald() { }

    /** A window: 3dp dark frame, 3dp light inner rim, filled. */
    static Drawable window(int fill) {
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
        return new RippleDrawable(ColorStateList.valueOf(0x3331527B), window(fill), null);
    }

    /** A plain touch highlight for rows inside a window. */
    static Drawable rowRipple() {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadius(dp(6));
        return new RippleDrawable(ColorStateList.valueOf(0x3331527B), null, mask);
    }

    /** The message window: teal frame, off-white inside. */
    static Drawable message() {
        GradientDrawable outer = new GradientDrawable();
        outer.setColor(MSG_BG);
        outer.setCornerRadius(dp(8));
        outer.setStroke(dp(3), MSG_FRAME);
        GradientDrawable inner = new GradientDrawable();
        inner.setColor(0);
        inner.setCornerRadius(dp(5));
        inner.setStroke(dp(3), MSG_INNER);
        LayerDrawable ld = new LayerDrawable(new Drawable[]{outer, inner});
        ld.setLayerInset(1, dp(3), dp(3), dp(3), dp(3));
        return new RippleDrawable(ColorStateList.valueOf(0x222FD5A4), ld, null);
    }

    static GradientDrawable field() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(FIELD);
        g.setCornerRadius(dp(6));
        g.setStroke(dp(2), FRAME);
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
