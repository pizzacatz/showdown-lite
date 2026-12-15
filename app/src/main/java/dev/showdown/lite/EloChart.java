package dev.showdown.lite;

import static dev.showdown.lite.Views.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Your Elo over time in one format (oldest on the left): a line with a dot per battle, and the range on the left. */
final class EloChart extends View {
    private final int[] elo;
    private final String suffix;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG),
            grid = new Paint(Paint.ANTI_ALIAS_FLAG), label = new Paint(Paint.ANTI_ALIAS_FLAG);

    EloChart(Context c, int[] elo) { this(c, elo, "", "Elo from " + elo[0] + " to " + elo[elo.length - 1] + " over " + elo.length + " battles", false); }

    /** Any series of whole numbers; suffix goes after the axis labels ("%"); fixed100 pins the axis to 0–100. */
    EloChart(Context c, int[] elo, String suffix, String description, boolean fixed100) {
        super(c);
        this.elo = elo;
        this.suffix = suffix;
        this.fixed = fixed100;
        int col = Emerald.ACCENT == Emerald.WIN ? Emerald.VAL : Emerald.ACCENT;
        line.setColor(col);
        line.setStrokeWidth(dp(2.5f));
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeJoin(Paint.Join.ROUND);
        dot.setColor(col);
        grid.setColor(Emerald.DIVIDER);
        grid.setStrokeWidth(dp(1));
        label.setColor(Emerald.DIM);
        label.setTextSize(dp(11));
        setContentDescription(description);
    }

    private final boolean fixed;

    @Override protected void onDraw(Canvas cv) {
        int n = elo.length;
        if (n == 0) return;
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (int e : elo) { lo = Math.min(lo, e); hi = Math.max(hi, e); }
        if (fixed) { lo = 0; hi = 100; }
        else if (hi - lo < 20) { int mid = (hi + lo) / 2; lo = mid - 10; hi = mid + 10; }
        float left = label.measureText("0000" + suffix) + dp(8), right = getWidth() - dp(8), top = dp(10), bottom = getHeight() - dp(10);
        for (int k = 0; k < 2; k++) {
            int v = k == 0 ? lo : hi;
            float y = bottom - (v - lo) * (bottom - top) / (hi - lo);
            cv.drawLine(left, y, right, y, grid);
            cv.drawText(v + suffix, 0, y + dp(4), label);
        }
        Path p = new Path();
        float r = n > 60 ? dp(1.5f) : dp(3);
        for (int i = 0; i < n; i++) {
            float x = n == 1 ? (left + right) / 2 : left + i * (right - left) / (n - 1);
            float y = bottom - (elo[i] - lo) * (bottom - top) / (hi - lo);
            if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
            cv.drawCircle(x, y, r, dot);
        }
        cv.drawPath(p, line);
    }
}
