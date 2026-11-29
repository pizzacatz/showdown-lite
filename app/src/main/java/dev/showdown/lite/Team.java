package dev.showdown.lite;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Converts a pasted Showdown export (the text from the teambuilder's Import/Export) to the JSON
 * team format the server's /utm accepts (it JSON.parses bracketed teams and packs them itself).
 */
final class Team {
    static final class Set {
        String name = "", species = "", item = "", ability = "", nature = "", gender = "", tera = "";
        int level, happiness = -1;
        boolean shiny;
        int[] evs, ivs;
        final List<String> moves = new ArrayList<>();
    }

    private static final String[] STATS = {"hp", "atk", "def", "spa", "spd", "spe"};

    static List<Set> parse(String text) {
        List<Set> out = new ArrayList<>();
        Set cur = null;
        for (String raw : text.replace("\r", "").split("\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("===")) { cur = null; continue; }
            if (cur == null) {
                cur = new Set();
                out.add(cur);
                firstLine(cur, line);
                continue;
            }
            if (line.startsWith("Ability: ") || line.startsWith("Trait: ")) cur.ability = line.substring(line.indexOf(':') + 2);
            else if (line.startsWith("Level: ")) cur.level = num(line.substring(7), 0);
            else if (line.startsWith("Happiness: ")) cur.happiness = num(line.substring(11), -1);
            else if (line.equals("Shiny: Yes")) cur.shiny = true;
            else if (line.startsWith("Tera Type: ")) cur.tera = line.substring(11);
            else if (line.startsWith("EVs: ")) cur.evs = stats(line.substring(5), 0);
            else if (line.startsWith("IVs: ")) cur.ivs = stats(line.substring(5), 31);
            else if (line.matches("^[A-Za-z]+ [Nn]ature.*")) cur.nature = line.substring(0, line.indexOf(' '));
            else if (line.startsWith("-") || line.startsWith("~")) {
                String mv = line.substring(1).trim();
                if (mv.startsWith("Hidden Power [")) mv = "Hidden Power " + mv.substring(14, mv.length() - 1);
                cur.moves.add(mv);
            }
        }
        out.removeIf(s -> s.species.isEmpty());
        return out;
    }

    private static void firstLine(Set s, String line) {
        int at = line.indexOf(" @ ");
        if (at >= 0) { s.item = line.substring(at + 3).trim(); line = line.substring(0, at).trim(); }
        if (line.endsWith(" (M)")) { s.gender = "M"; line = line.substring(0, line.length() - 4); }
        else if (line.endsWith(" (F)")) { s.gender = "F"; line = line.substring(0, line.length() - 4); }
        if (line.endsWith(")") && line.contains("(")) {
            int o = line.lastIndexOf('(');
            s.name = line.substring(0, o).trim();
            s.species = line.substring(o + 1, line.length() - 1).trim();
        } else {
            s.species = line.trim();
        }
    }

    private static int[] stats(String s, int def) {
        int[] v = {def, def, def, def, def, def};
        for (String part : s.split("/")) {
            String[] kv = part.trim().split(" ");
            if (kv.length < 2) continue;
            String k = kv[1].toLowerCase();
            for (int i = 0; i < 6; i++) {
                if (STATS[i].equals(k) || (i == 3 && k.equals("spa")) || (i == 4 && k.equals("spd")) || (i == 5 && k.equals("spe")))
                    v[i] = num(kv[0], def);
            }
        }
        return v;
    }

    private static int num(String s, int def) {
        try { return Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return def; }
    }

    /** JSON PokemonSet[] for "/utm". Never contains '|' or newlines. */
    static String toJson(List<Set> team) {
        JSONArray a = new JSONArray();
        try {
            for (Set s : team) {
                JSONObject o = new JSONObject();
                o.put("name", s.name);
                o.put("species", s.species);
                o.put("item", s.item);
                o.put("ability", s.ability);
                o.put("moves", new JSONArray(s.moves));
                o.put("nature", s.nature);
                o.put("gender", s.gender);
                if (s.evs != null) o.put("evs", statObj(s.evs));
                if (s.ivs != null) o.put("ivs", statObj(s.ivs));
                if (s.level > 0) o.put("level", s.level);
                if (s.happiness >= 0) o.put("happiness", s.happiness);
                if (s.shiny) o.put("shiny", true);
                if (!s.tera.isEmpty()) o.put("teraType", s.tera);
                a.put(o);
            }
        } catch (Exception ignored) { }
        return a.toString().replace("|", "");
    }

    private static JSONObject statObj(int[] v) throws Exception {
        JSONObject o = new JSONObject();
        for (int i = 0; i < 6; i++) o.put(STATS[i], v[i]);
        return o;
    }

    static String summary(List<Set> team) {
        StringBuilder b = new StringBuilder();
        for (Set s : team) { if (b.length() > 0) b.append(", "); b.append(s.species); }
        return b.toString();
    }
}
