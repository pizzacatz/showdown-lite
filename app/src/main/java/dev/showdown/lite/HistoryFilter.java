package dev.showdown.lite;

import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Which battles the History page shows and in what order, and the record over them. */
final class HistoryFilter {
    static final String[] ORDERS = {"Newest first", "Oldest first", "Longest first", "Shortest first"};

    /** "" = no filter. The player is kept as the name shown; players are told apart by their id. */
    String format = "", player = "", team = "", query = "";
    int days;   // 0 = all time
    int result; // All / Won / Lost / To review
    int order;  // a place in ORDERS

    /** How you did against one player. */
    static final class Foe {
        String name; // as in the newest battle
        int w, l, t;
        int games() { return w + l + t; }
        String record() { return w + "–" + l + (t > 0 ? "–" + t : ""); }
    }

    static String id(String player) {
        String id = Login.toId(player);
        return id.isEmpty() ? player : id; // a name with no plain letters is told apart as it is written
    }

    private static boolean inFormat(History.E e, String format) { return format.isEmpty() || e.format.equals(format); }

    /** Everyone played in a format ("" = all) by id, the most played first and the latest first among equals. all is newest first. */
    static Map<String, Foe> foes(List<History.E> all, String format) {
        Map<String, Foe> m = new LinkedHashMap<>();
        for (History.E e : all) {
            if (e.opp.isEmpty() || !inFormat(e, format)) continue;
            Foe f = m.computeIfAbsent(id(e.opp), k -> new Foe());
            if (f.name == null) f.name = e.opp;
            if (e.result == 'W') f.w++; else if (e.result == 'L') f.l++; else f.t++;
        }
        List<Map.Entry<String, Foe>> es = new ArrayList<>(m.entrySet());
        es.sort((a, b) -> b.getValue().games() - a.getValue().games()); // stable: equals stay latest first
        Map<String, Foe> out = new LinkedHashMap<>();
        for (Map.Entry<String, Foe> x : es) out.put(x.getKey(), x.getValue());
        return out;
    }

    /** The battles that pass every filter but Won / Lost / To review, as places in all, newest first: what the record counts. */
    List<Integer> counted(SharedPreferences p, List<History.E> all) {
        List<Integer> out = new ArrayList<>();
        String who = player.isEmpty() ? "" : id(player);
        long since = days > 0 ? System.currentTimeMillis() - days * 86_400_000L : 0;
        String q = query.trim().toLowerCase(Locale.ROOT);
        String[] words = q.isEmpty() ? new String[0] : q.split("\\s+");
        for (int i = 0; i < all.size(); i++) {
            History.E e = all.get(i);
            if (!inFormat(e, format) || e.time < since) continue;
            if (!who.isEmpty() && !id(e.opp).equals(who)) continue;
            if (!team.isEmpty() && !team.equals(Ledger.teamKey(p, e))) continue;
            if (words.length > 0 && !says(e, words)) continue;
            out.add(i);
        }
        return out;
    }

    private static boolean says(History.E e, String[] words) {
        String hay = (e.opp + " " + e.fmtName() + " " + e.team + " " + e.mine + " " + e.theirs + " " + e.note
                + (e.mode >= 0 && e.mode < 3 ? " " + Train.NAMES[e.mode] : "")).toLowerCase(Locale.ROOT).replace(",", " ");
        String open = hay.replace("-", " ");
        for (String w : words) if (!hay.contains(w) && !open.contains(w)) return false;
        return true;
    }

    /** The counted battles that also pass Won / Lost / To review, in the chosen order: what the page lists. */
    List<Integer> listed(List<History.E> all, List<Integer> counted) {
        List<Integer> out = new ArrayList<>();
        for (int i : counted) {
            History.E e = all.get(i);
            if (result == 0 || (result == 1 && e.result == 'W') || (result == 2 && e.result == 'L') || (result == 3 && Glance.review(e))) out.add(i);
        }
        if (order == 1) java.util.Collections.reverse(out);
        else if (order == 2) out.sort((a, b) -> all.get(b).turns - all.get(a).turns);
        else if (order == 3) out.sort((a, b) -> turnsOrLast(all.get(a)) - turnsOrLast(all.get(b)));
        return out;
    }

    private static int turnsOrLast(History.E e) { return e.turns > 0 ? e.turns : Integer.MAX_VALUE; } // length not known: at the end

    /** {wins, losses, ties} over the newest `most` of these battles. */
    static int[] record(List<History.E> all, List<Integer> places, int most) {
        int[] r = new int[3];
        for (int k = 0; k < places.size() && k < most; k++) {
            char c = all.get(places.get(k)).result;
            r[c == 'W' ? 0 : c == 'L' ? 1 : 2]++;
        }
        return r;
    }
}
