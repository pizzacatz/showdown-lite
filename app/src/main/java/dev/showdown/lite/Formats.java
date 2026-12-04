package dev.showdown.lite;

import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;

/** The server's format list (from |formats|), plus the user's main-screen picks and saved teams. */
final class Formats {
    static final class F {
        String id, name, section;
        int code;

        /** Bit 1 = server supplies the team (random/preset); otherwise you must bring one. */
        boolean needsTeam() { return (code & 1) == 0; }
        boolean searchable() { return (code & 2) != 0; }
        boolean challengeable() { return (code & 4) != 0; }
        boolean doubles() { return isDoublesName(name); }
    }

    static final String DEFAULT_HOME = "gen9randomdoublesbattle,gen9championsvgc2026regmd";
    private static LinkedHashMap<String, F> all;

    static boolean isDoublesName(String n) {
        return n.contains("Doubles") || n.contains("VGC") || n.contains("2v2");
    }

    /** Parse a raw "|formats|..." line; cached in prefs so names show before the server sends it. */
    static void parse(String raw) {
        LinkedHashMap<String, F> m = new LinkedHashMap<>();
        String[] t = raw.split("\\|");
        String section = "";
        for (int i = 0; i < t.length; i++) {
            String s = t[i];
            if (s.isEmpty() || s.equals("formats")) continue;
            if (s.charAt(0) == ',') {
                if (i + 1 < t.length && !t[i + 1].startsWith(",")) section = t[++i];
                continue;
            }
            int c = s.lastIndexOf(',');
            F f = new F();
            f.name = c > 0 ? s.substring(0, c) : s;
            try { f.code = c > 0 ? Integer.parseInt(s.substring(c + 1), 16) : 0; } catch (NumberFormatException e) { f.code = 0; }
            f.id = Login.toId(f.name);
            f.section = section;
            m.put(f.id, f);
        }
        all = m;
    }

    static void ensure(SharedPreferences p) {
        if (all == null) {
            String raw = p.getString("formatsRaw", null);
            if (raw != null) parse(raw); else all = new LinkedHashMap<>();
        }
    }

    static boolean loaded() { return all != null && !all.isEmpty(); }

    static List<F> list() { return all == null ? new ArrayList<>() : new ArrayList<>(all.values()); }

    static F get(String id) { return all == null ? null : all.get(id); }

    /** Where format names are remembered between runs (set once by the app). */
    static SharedPreferences names;

    static String name(String id) {
        F f = get(id);
        if (f != null) {
            String n = f.name.replaceFirst("^\\[Gen 9\\] ", "").replaceFirst("^\\[Gen 9 Champions\\] ", "Champions · ");
            // Remembered, so the name still shows before the server's format list arrives (offline, or just started).
            if (names != null && !n.equals(names.getString("fn_" + id, null))) names.edit().putString("fn_" + id, n).apply();
            return n;
        }
        return names == null ? id : names.getString("fn_" + id, id);
    }

    static boolean needsTeam(String id) {
        F f = get(id);
        if (f != null) return f.needsTeam();
        return !id.contains("random") && !id.contains("hackmonscup") && !id.contains("challengecup");
    }

    static List<String> home(SharedPreferences p) {
        addRegMD(p);
        String s = p.getString("homeFormats", DEFAULT_HOME);
        List<String> out = new ArrayList<>();
        if (s.isEmpty()) return out;
        out.addAll(Arrays.asList(s.split(",")));
        return out;
    }

    /**
     * Once (0.30.0): Champions VGC Reg M-D goes on the main screen just above each Reg M-C format there
     * (Bo1 and Bo3 alike). M-C stays; remove either from the format list as usual.
     */
    private static void addRegMD(SharedPreferences p) {
        if (p.getBoolean("homeRegMD", false)) return;
        String s = p.getString("homeFormats", null);
        if (s != null && !s.isEmpty()) {
            List<String> ids = new ArrayList<>(Arrays.asList(s.split(",")));
            for (int i = 0; i < ids.size(); i++) {
                String id = ids.get(i);
                if (!id.startsWith("gen9championsvgc2026regmc")) continue;
                String md = "gen9championsvgc2026regmd" + id.substring("gen9championsvgc2026regmc".length());
                if (!ids.contains(md)) ids.add(i++, md);
            }
            setHome(p, ids);
        }
        p.edit().putBoolean("homeRegMD", true).apply();
    }

    static void setHome(SharedPreferences p, List<String> ids) {
        p.edit().putString("homeFormats", String.join(",", ids)).apply();
    }

    static String team(SharedPreferences p, String id) { return p.getString("team_" + id, ""); }

    static void setTeam(SharedPreferences p, String id, String export) {
        if (export.trim().isEmpty()) p.edit().remove("team_" + id).apply();
        else p.edit().putString("team_" + id, export).apply();
    }
}
