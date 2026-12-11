package dev.showdown.lite;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * What you and the training tools add to a battle, kept beside it (Showdown's own log has none of this):
 * stars and notes on a turn, the calls you made with how they went, and what the app worked out.
 * One file per battle room, one line per mark: turn, kind, text.
 */
final class Marks {
    static final String STAR = "star", NOTE = "note", CALL = "call", LEARN = "learn";

    private static File file(Context c, String room) {
        File d = new File(c.getFilesDir(), "marks");
        d.mkdirs();
        return new File(d, room.replaceAll("[^A-Za-z0-9_-]", "_") + ".tsv");
    }

    private static String clean(String s) { return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ').trim(); }

    static void add(Context c, String room, int turn, String kind, String text) {
        if (room == null || room.isEmpty()) return;
        try (FileWriter w = new FileWriter(file(c, room), true)) { w.write(turn + "\t" + kind + "\t" + clean(text) + "\n"); } catch (Exception ignored) { }
    }

    /** Every mark of a battle, in the order made: {turn, kind, text}. */
    static List<String[]> load(Context c, String room) {
        List<String[]> out = new ArrayList<>();
        if (room == null || room.isEmpty()) return out;
        File f = file(c, room);
        if (!f.exists()) return out;
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            String l;
            while ((l = r.readLine()) != null) {
                String[] a = l.split("\t", -1);
                if (a.length >= 3) out.add(a);
            }
        } catch (Exception ignored) { }
        return out;
    }

    static int turn(String[] m) { try { return Integer.parseInt(m[0]); } catch (NumberFormatException e) { return 0; } }

    /** The turns to come back to: starred, or with a note. */
    static TreeSet<Integer> starTurns(List<String[]> marks) {
        TreeSet<Integer> out = new TreeSet<>();
        for (String[] m : marks) if (m[1].equals(STAR) || m[1].equals(NOTE)) out.add(turn(m));
        return out;
    }

    static boolean starred(List<String[]> marks, int turn) {
        for (String[] m : marks) if (m[1].equals(STAR) && turn(m) == turn) return true;
        return false;
    }

    /** Stars the turn, or takes its star off (a note on it stays). Returns true when it is now starred. */
    static boolean toggleStar(Context c, String room, int turn) {
        List<String[]> all = load(c, room);
        if (!starred(all, turn)) { add(c, room, turn, STAR, ""); return true; }
        try (FileWriter w = new FileWriter(file(c, room), false)) {
            for (String[] m : all) if (!(m[1].equals(STAR) && turn(m) == turn)) w.write(m[0] + "\t" + m[1] + "\t" + m[2] + "\n");
        } catch (Exception ignored) { }
        return false;
    }
}
