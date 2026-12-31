package dev.showdown.lite;

import java.util.ArrayList;
import java.util.List;

/** The menu screens walked through to get to the one on show, so that Back returns to the screen you came from. */
final class Trail {
    private final int home;
    private final List<Integer> past = new ArrayList<>();

    Trail(int home) { this.home = home; }

    /**
     * Moving from one screen to another. Going to Home, or to a screen already walked through, cuts the trail
     * back to there, so it never loops. keep = false for a screen Back must not return to (an editor that has closed).
     */
    void move(int from, int to, boolean keep) {
        if (to == home) { past.clear(); return; }
        if (from == to) return;
        int at = past.indexOf(to);
        if (at >= 0) past.subList(at, past.size()).clear();
        else if (keep) past.add(from);
    }

    /** The screen Back goes to from here, or otherwise when nothing is known of how you got here. */
    int back(int now, int otherwise) {
        for (int i = past.size() - 1; i >= 0; i--) if (past.get(i) != now) return past.get(i);
        return otherwise;
    }

    void clear() { past.clear(); }
}
