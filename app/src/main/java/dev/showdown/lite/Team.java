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
        /** Lines this parser doesn't know ("Gigantamax: Yes", "Pokeball: …"): written back unchanged. */
        final List<String> extra = new ArrayList<>();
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
            } else cur.extra.add(line);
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

    // ---- writing (the team editor) ----
    static final String[] STAT_NAMES = {"HP", "Atk", "Def", "SpA", "SpD", "Spe"};

    /** Showdown's export text for a team (what its teambuilder's Export shows). */
    static String export(List<Set> team) {
        StringBuilder b = new StringBuilder();
        for (Set s : team) {
            if (b.length() > 0) b.append('\n');
            String first = s.name.isEmpty() || s.name.equals(s.species) ? s.species : s.name + " (" + s.species + ")";
            b.append(first);
            if (!s.gender.isEmpty()) b.append(" (").append(s.gender).append(')');
            if (!s.item.isEmpty()) b.append(" @ ").append(s.item);
            b.append('\n');
            if (!s.ability.isEmpty()) b.append("Ability: ").append(s.ability).append('\n');
            if (s.level > 0 && s.level != 100) b.append("Level: ").append(s.level).append('\n');
            if (s.shiny) b.append("Shiny: Yes\n");
            if (s.happiness >= 0 && s.happiness != 255) b.append("Happiness: ").append(s.happiness).append('\n');
            for (String x : s.extra) b.append(x).append('\n');
            if (!s.tera.isEmpty()) b.append("Tera Type: ").append(s.tera).append('\n');
            String evs = statLine(s.evs, 0);
            if (!evs.isEmpty()) b.append("EVs: ").append(evs).append('\n');
            if (!s.nature.isEmpty()) b.append(s.nature).append(" Nature\n");
            String ivs = statLine(s.ivs, 31);
            if (!ivs.isEmpty()) b.append("IVs: ").append(ivs).append('\n');
            for (String m : s.moves) {
                if (m.startsWith("Hidden Power ") && !m.contains("[")) m = "Hidden Power [" + m.substring(13) + "]";
                b.append("- ").append(m).append('\n');
            }
        }
        return b.toString();
    }

    private static String statLine(int[] v, int def) {
        if (v == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            if (v[i] == def) continue;
            if (b.length() > 0) b.append(" / ");
            b.append(v[i]).append(' ').append(STAT_NAMES[i]);
        }
        return b.toString();
    }

    // ---- natures (Champions: Stat Alignment) ----
    /** Each nature's raised and lowered stat (1=Atk … 5=Spe); equal = neutral. */
    private static final String[] NATURES = {
            "Hardy 1 1", "Lonely 1 2", "Adamant 1 3", "Naughty 1 4", "Brave 1 5",
            "Bold 2 1", "Docile 2 2", "Impish 2 3", "Lax 2 4", "Relaxed 2 5",
            "Modest 3 1", "Mild 3 2", "Bashful 3 3", "Rash 3 4", "Quiet 3 5",
            "Calm 4 1", "Gentle 4 2", "Careful 4 3", "Quirky 4 4", "Sassy 4 5",
            "Timid 5 1", "Hasty 5 2", "Jolly 5 3", "Naive 5 4", "Serious 5 5"};

    /** {raised, lowered} stat index for a nature name, or {0, 0} when neutral/unknown. */
    static int[] natureStats(String nature) {
        for (String n : NATURES) {
            String[] f = n.split(" ");
            if (f[0].equalsIgnoreCase(nature)) {
                int up = Integer.parseInt(f[1]), down = Integer.parseInt(f[2]);
                return up == down ? new int[]{0, 0} : new int[]{up, down};
            }
        }
        return new int[]{0, 0};
    }

    /** The nature that raises one stat and lowers another; "Serious" when they're the same or unset. */
    static String natureFor(int up, int down) {
        if (up < 1 || down < 1 || up == down) return "Serious";
        for (String n : NATURES) {
            String[] f = n.split(" ");
            if (Integer.parseInt(f[1]) == up && Integer.parseInt(f[2]) == down) return f[0];
        }
        return "Serious";
    }

    // ---- stats ----
    static final int SP_TOTAL = 66, SP_MAX = 32, EV_TOTAL = 510, EV_MAX = 252;

    /**
     * Final stats. Stat Points (Champions, as Showdown's champions mod computes them): HP = base + SP + 75,
     * others = base + SP + 20, then the nature's ×1.1 / ×0.9. EVs: the main-series formula at the set's level.
     */
    static int[] finalStats(int[] base, Set s, boolean statPoints) {
        int[] out = new int[6];
        int[] nat = natureStats(s.nature);
        int level = s.level > 0 ? s.level : 100;
        for (int i = 0; i < 6; i++) {
            int pts = s.evs == null ? 0 : s.evs[i];
            int st;
            if (statPoints) {
                st = base[i] + pts + (i == 0 ? 75 : 20);
            } else {
                int iv = s.ivs == null ? 31 : s.ivs[i];
                int core = (2 * base[i] + iv + pts / 4) * level / 100;
                st = i == 0 ? core + level + 10 : core + 5;
            }
            if (i > 0 && nat[0] == i) st = st * 110 / 100;
            else if (i > 0 && nat[1] == i) st = st * 90 / 100;
            out[i] = st;
        }
        if (base[0] == 1) out[0] = 1; // Shedinja
        return out;
    }

    /** Whether a team's EVs lines read as Champions Stat Points (every value ≤ 32 and each total ≤ 66). */
    static boolean looksLikeStatPoints(List<Set> team) {
        for (Set s : team) {
            if (s.evs == null) continue;
            int sum = 0;
            for (int v : s.evs) { if (v > SP_MAX) return false; sum += v; }
            if (sum > SP_TOTAL) return false;
        }
        return true;
    }

    /** Convert every set between EVs and Stat Points (SP = (EV + 4) / 8; EV = 8·SP − 4). */
    static void convert(List<Set> team, boolean toStatPoints) {
        for (Set s : team) {
            if (s.evs == null) continue;
            for (int i = 0; i < 6; i++) {
                int v = s.evs[i];
                s.evs[i] = toStatPoints ? Math.min(SP_MAX, (v + 4) / 8) : v <= 0 ? 0 : Math.min(EV_MAX, 8 * v - 4);
            }
            if (toStatPoints) {
                int sum = 0;
                for (int i = 0; i < 6; i++) { int take = Math.min(s.evs[i], Math.max(0, SP_TOTAL - sum)); s.evs[i] = take; sum += take; }
            }
        }
    }

    static String summary(List<Set> team) {
        StringBuilder b = new StringBuilder();
        for (Set s : team) { if (b.length() > 0) b.append(", "); b.append(s.species); }
        return b.toString();
    }
}
