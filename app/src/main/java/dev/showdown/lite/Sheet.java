package dev.showdown.lite;

import static dev.showdown.lite.Views.dp;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * The app's own dialog and menu: a sheet that slides up from the bottom in the app's colours, in place
 * of Android's stock AlertDialog and PopupMenu. It takes the same calls as AlertDialog.Builder (title,
 * message, a view, a list of items, a positive and a negative button), so a confirmation, a text prompt
 * and a menu all look alike. A button or item that removes, deletes or forfeits is red.
 */
final class Sheet {
    private final Context c;
    private CharSequence title, message, posLabel, negLabel;
    private View view;
    private CharSequence[] items;
    private DialogInterface.OnClickListener posClick, negClick, itemClick;

    Sheet(Context c) { this.c = c; }

    Sheet setTitle(CharSequence t) { title = t; return this; }
    Sheet setMessage(CharSequence m) { message = m; return this; }
    Sheet setView(View v) { view = v; return this; }
    Sheet setItems(CharSequence[] names, DialogInterface.OnClickListener l) { items = names; itemClick = l; return this; }
    Sheet setPositiveButton(CharSequence label, DialogInterface.OnClickListener l) { posLabel = label; posClick = l; return this; }
    Sheet setNegativeButton(CharSequence label, DialogInterface.OnClickListener l) { negLabel = label; negClick = l; return this; }

    /** Words that mark an action as one you can't take back. */
    private static boolean danger(CharSequence s) {
        String t = s.toString();
        return t.startsWith("Remove") || t.startsWith("Delete") || t.startsWith("Forfeit");
    }

    Dialog show() {
        Dialog d = new Dialog(c) {
            @Override public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
                if (getWindow() != null) Views.tapTouch(getWindow().getDecorView(), ev);
                return super.dispatchTouchEvent(ev);
            }
        };
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Emerald.WIN);
        float r = dp(18);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        if (!Emerald.dark) bg.setStroke(dp(2), Emerald.FRAME);
        box.setBackground(bg);
        box.setPadding(dp(18), dp(8), dp(18), dp(16));

        View grab = new View(c);
        grab.setBackground(Views.round(Emerald.dark ? 0xFF4A5260 : Emerald.DIVIDER, 2));
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(dp(36), dp(4));
        gl.gravity = Gravity.CENTER_HORIZONTAL;
        gl.bottomMargin = dp(10);
        box.addView(grab, gl);

        if (title != null) {
            TextView t = Views.text(c, title, 17, Emerald.TTL, true);
            box.addView(t, Views.full(-1, 0));
        }
        if (message != null) {
            TextView m = Views.text(c, message, 14.5f, title == null ? Emerald.TTL : Emerald.DIM, false);
            m.setLineSpacing(dp(2), 1f);
            m.setTextIsSelectable(true);
            ScrollView sv = new ScrollView(c);
            sv.addView(m);
            LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(-1, -2);
            ml.topMargin = dp(title == null ? 2 : 8);
            // A long message scrolls inside the sheet instead of pushing the buttons off the screen.
            int maxH = c.getResources().getDisplayMetrics().heightPixels * 55 / 100;
            m.measure(View.MeasureSpec.makeMeasureSpec(c.getResources().getDisplayMetrics().widthPixels - dp(36), View.MeasureSpec.AT_MOST), View.MeasureSpec.UNSPECIFIED);
            if (m.getMeasuredHeight() > maxH) ml.height = maxH;
            box.addView(sv, ml);
        }
        if (view != null) {
            if (view.getParent() != null) ((android.view.ViewGroup) view.getParent()).removeView(view);
            box.addView(view, Views.full(-1, 8));
        }
        if (items != null) {
            LinearLayout list = new LinearLayout(c);
            list.setOrientation(LinearLayout.VERTICAL);
            for (int i = 0; i < items.length; i++) {
                int ix = i;
                TextView row = Views.text(c, items[i], 15.5f, danger(items[i]) ? Emerald.ERR : Emerald.TTL, false);
                row.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(6), 0, dp(6), 0);
                row.setBackground(Emerald.rowRipple());
                row.setClickable(true);
                row.setOnClickListener(v -> { d.dismiss(); if (itemClick != null) itemClick.onClick(d, ix); });
                if (i > 0) {
                    View line = new View(c);
                    line.setBackgroundColor(Emerald.dark ? 0xFF2A313C : Emerald.DIVIDER);
                    list.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) / 2)));
                }
                list.addView(row, new LinearLayout.LayoutParams(-1, dp(52)));
            }
            ScrollView sv = new ScrollView(c);
            sv.addView(list);
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, -2);
            ll.topMargin = dp(title == null ? 0 : 6);
            if (items.length > 8) ll.height = dp(52 * 8);
            box.addView(sv, ll);
        }
        if (posLabel != null || negLabel != null) {
            LinearLayout row = new LinearLayout(c);
            if (negLabel != null) row.addView(button(d, negLabel, Emerald.dark ? Emerald.BTN : Emerald.FIELD, Emerald.TTL, negClick, DialogInterface.BUTTON_NEGATIVE),
                    new LinearLayout.LayoutParams(0, dp(48), 1));
            if (posLabel != null) {
                boolean bad = danger(posLabel);
                int fill = bad ? (Emerald.dark ? 0xFFD9443F : 0xFFC62828) : (Emerald.dark ? Emerald.ACCENT : Emerald.VAL);
                LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(0, dp(48), 1);
                if (negLabel != null) pl.leftMargin = dp(10);
                row.addView(button(d, posLabel, fill, 0xFFFFFFFF, posClick, DialogInterface.BUTTON_POSITIVE), pl);
            }
            box.addView(row, Views.full(-1, 16));
        }

        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            w.setWindowAnimations(android.R.style.Animation_InputMethod); // slides up, slides down
            w.setDimAmount(0.6f);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        d.show();
        return d;
    }

    private TextView button(Dialog d, CharSequence label, int fill, int ink, DialogInterface.OnClickListener l, int which) {
        TextView b = Views.text(c, label, 15, ink, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Views.ripple(fill, Views.R_LARGE));
        b.setClickable(true);
        b.setOnClickListener(v -> { d.dismiss(); if (l != null) l.onClick(d, which); });
        return b;
    }
}
