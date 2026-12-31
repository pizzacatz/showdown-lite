package dev.showdown.lite;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** The views of Reports (or of History, which keeps its own) tapped through (tab and filters), so that Back undoes the last tap before it leaves the page. */
final class ReportSteps {
    /** One view of the page: what it shows and how far down it was. */
    static final class View {
        String format = "", vs = "", team = "", version = "", player = "";
        List<String> four;
        int tab, days, scroll;
        boolean current, verFromCur;
        boolean toughest; // only the order of a list: comes back with the view, but changing it is no step

        String query = ""; // History's search text and cards drawn: come back with the view in the same way
        int cards;

        boolean same(View o) {
            return tab == o.tab && days == o.days && current == o.current && verFromCur == o.verFromCur && format.equals(o.format) && vs.equals(o.vs)
                    && team.equals(o.team) && version.equals(o.version) && player.equals(o.player) && Objects.equals(four, o.four);
        }
    }

    private final List<View> past = new ArrayList<>();

    /** From one view to another. Arriving at one already passed through goes back to it, so tabs never pile up. */
    void move(View from, View to) {
        if (from.same(to)) return;
        for (int i = 0; i < past.size(); i++) if (past.get(i).same(to)) { past.subList(i, past.size()).clear(); return; }
        past.add(from);
    }

    /** The view to go back to, or null when there is none and Back leaves the page. */
    View back(View now) {
        while (!past.isEmpty()) {
            View v = past.remove(past.size() - 1);
            if (!v.same(now)) return v;
        }
        return null;
    }

    void clear() { past.clear(); }
}
