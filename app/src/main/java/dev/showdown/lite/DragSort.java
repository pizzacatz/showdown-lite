package dev.showdown.lite;

import static dev.showdown.lite.Views.dp;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Hold and drag to reorder rows of a vertical LinearLayout (the team page's Pokémon, the Teams list).
 * A long press lifts the row; it follows the finger, the other rows step around it, and the page scrolls
 * when the finger nears its top or bottom edge. On release, onDrop gets the new order as the rows'
 * original positions (e.g. {1, 0, 2} = the first two swapped). A tap still opens the row as before.
 *
 * The lifted row itself is never removed from its parent while it's being dragged (that would end the
 * touch); its neighbours are moved around it instead.
 */
final class DragSort {
    private final LinearLayout box;
    private final ScrollView scroll;
    private final List<View> rows;
    private final Consumer<int[]> onDrop;
    private View lifted;
    private float lastY;
    private boolean edgeLoop;

    private DragSort(LinearLayout box, ScrollView scroll, List<View> rows, Consumer<int[]> onDrop) {
        this.box = box;
        this.scroll = scroll;
        this.rows = new ArrayList<>(rows);
        this.onDrop = onDrop;
    }

    /** rows: children of box, in order and next to each other. */
    static void attach(LinearLayout box, ScrollView scroll, List<View> rows, Consumer<int[]> onDrop) {
        if (rows.size() < 2) return;
        DragSort d = new DragSort(box, scroll, rows, onDrop);
        for (View r : rows) {
            r.setOnLongClickListener(v -> { d.lift(v); return true; });
            //noinspection ClickableViewAccessibility -- only follows a drag that a long press started; taps and clicks pass through untouched
            r.setOnTouchListener((v, e) -> d.touch(v, e));
        }
    }

    private void lift(View v) {
        lifted = v;
        v.setElevation(dp(10));
        v.animate().scaleX(1.03f).scaleY(1.03f).setDuration(120).start();
        v.setAlpha(0.95f);
        ViewGroup p = (ViewGroup) box.getParent();
        if (p != null) p.requestDisallowInterceptTouchEvent(true);
        if (scroll != null) scroll.requestDisallowInterceptTouchEvent(true);
    }

    private boolean touch(View v, MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) lastY = e.getRawY();
        if (lifted != v) return false; // not dragging: taps and long presses work as usual
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                move(e.getRawY() - lastY);
                lastY = e.getRawY();
                edgeScroll();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                drop();
                return true;
        }
        return true;
    }

    private void move(float dy) {
        View v = lifted;
        v.setTranslationY(v.getTranslationY() + dy);
        int at = box.indexOfChild(v);
        int first = Integer.MAX_VALUE, last = -1; // the rows' block is contiguous
        for (View r : rows) { int i = box.indexOfChild(r); first = Math.min(first, i); last = Math.max(last, i); }
        // Past the next row's middle: that row moves above the lifted one.
        while (at < last) {
            View next = box.getChildAt(at + 1);
            float step = next.getHeight() + topMargin(next);
            if (v.getTranslationY() < step / 2) break;
            box.removeViewAt(at + 1);
            box.addView(next, at);
            v.setTranslationY(v.getTranslationY() - step);
            at++;
        }
        while (at > first) {
            View prev = box.getChildAt(at - 1);
            float step = prev.getHeight() + topMargin(v);
            if (v.getTranslationY() > -step / 2) break;
            box.removeViewAt(at - 1);
            box.addView(prev, at);
            v.setTranslationY(v.getTranslationY() + step);
            at--;
        }
    }

    private static int topMargin(View v) {
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        return lp instanceof ViewGroup.MarginLayoutParams ? ((ViewGroup.MarginLayoutParams) lp).topMargin : 0;
    }

    /** Near the top or bottom of the visible page: keep scrolling while the finger stays there. */
    private void edgeScroll() {
        if (scroll == null || edgeLoop) return;
        edgeLoop = true;
        scroll.postOnAnimation(new Runnable() {
            @Override public void run() {
                if (lifted == null) { edgeLoop = false; return; }
                int[] loc = new int[2];
                scroll.getLocationOnScreen(loc);
                float y = lastY - loc[1];
                int zone = dp(72), by = 0;
                if (y < zone) by = -Math.round(dp(14) * (1 - Math.max(0, y) / zone));
                else if (y > scroll.getHeight() - zone) by = Math.round(dp(14) * (1 - Math.max(0, scroll.getHeight() - y) / zone));
                int before = scroll.getScrollY();
                if (by != 0) scroll.scrollBy(0, by);
                int moved = scroll.getScrollY() - before;
                if (moved != 0) move(moved); // the row stays under the finger as the page moves
                if (by == 0 || moved == 0) { edgeLoop = false; return; }
                scroll.postOnAnimation(this);
            }
        });
    }

    private void drop() {
        View v = lifted;
        lifted = null;
        v.animate().translationY(0).scaleX(1f).scaleY(1f).setDuration(120)
                .withEndAction(() -> { v.setElevation(0); v.setAlpha(1f); }).start();
        int[] order = new int[rows.size()];
        List<View> now = new ArrayList<>();
        for (int i = 0; i < box.getChildCount(); i++) if (rows.contains(box.getChildAt(i))) now.add(box.getChildAt(i));
        boolean changed = false;
        for (int i = 0; i < now.size(); i++) {
            order[i] = rows.indexOf(now.get(i));
            if (order[i] != i) changed = true;
        }
        if (changed) box.postDelayed(() -> onDrop.accept(order), 140);
    }
}
