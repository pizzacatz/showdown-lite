package dev.showdown.lite;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Damage estimates and speed checks for the battle screen, using Showdown's own Gen 9 damage formula
 * (sim/battle-actions.ts getDamage / modifyDamage: the 4096-based modifier chains, pokeRound, the 16
 * random rolls). Your Pokémon use the exact stats the server sends; an opposing Pokémon's stats, item and
 * ability are what it has shown in this battle, otherwise its most used set on Showdown's ladder.
 *
 * Covered: boosts, crits (always-crit moves), STAB with Tera and Adaptability, weather, terrains, screens,
 * spread moves, burn, the common damage items and abilities (and ability immunities), -ate abilities,
 * Tera Blast, Weather Ball, Knock Off, Last Respects, Liquid Voice, Supreme Overlord, Facade, Hex, Acrobatics, Body Press, Foul Play, Psyshock, weight-based
 * moves, Eruption-style moves, Stored Power, multi-hit moves, Parental Bond, Toxic Boost / Flare Boost,
 * Protosynthesis / Quark Drive (once active) and the Ruin abilities of the Pokémon on the field. Not covered:
 * Helping Hand, Friend Guard and moves whose power depends on history.
 */
final class Calc {
    private Calc() { }

    /** One side of a calculation. Item and ability are ids ("choiceband", "intimidate"); "" = none. */
    static final class Poke {
        String species = "", item = "", ability = "", status = "";
        String tera;            // active Tera type, or null
        String[] types;         // its own types (before Tera)
        int level = 50;
        int[] stats = new int[6]; // HP is the max HP
        float hpFrac = 1f;
        Map<String, Integer> boosts = new HashMap<>();
        String paradox;         // stat raised by an active Protosynthesis / Quark Drive, or null
        double weight;
        /** What was assumed rather than seen (opposing Pokémon only), for the details dialog. */
        String assumed = "";
        int speMin = -1, speMax = -1; // possible Speed range (opposing Pokémon: before boosts and items)
        boolean itemKnown;      // an opposing Pokémon's item is seen or on its team sheet, not guessed
        boolean scarfLikely;
        boolean speLearned; // the range has been narrowed by this battle's turn order

        String[] effTypes() {
            if (tera != null && !tera.equals("Stellar")) return new String[]{tera};
            return types == null ? new String[0] : types;
        }
        boolean hasType(String t) { for (String x : effTypes()) if (x.equals(t)) return true; return false; }
        int boost(String k) { Integer b = boosts.get(k); return b == null ? 0 : b; }
    }

    static final class Field {
        String weather = "", terrain = "";
        boolean doubles, spread, trickRoom, gravity;
        int allyFainted; // fainted Pokémon on the attacking side (Last Respects)
        boolean helpingHand; // the attacker is under Helping Hand (power ×1.5)
        boolean crit; // what-if: every hit is a critical hit (the calcs after a battle)
        boolean champions; // Pokémon Champions rules (its move changes, Toxic Boost ×2)
        boolean reflect, lightScreen, veil; // on the defending side
        /** Ruin abilities on the field (tabletsofruin, vesselofruin, swordofruin, beadsofruin). */
        java.util.Set<String> ruin = new java.util.HashSet<>();
        boolean fairyAura; // Fairy Aura is on the field: everyone's Fairy moves are stronger
    }

    static final class Result {
        int min, max, hp, hits = 1;
        String type, note = "";
        boolean immune;
        float minPct() { return hp <= 0 ? 0 : 100f * min / hp; }
        float maxPct() { return hp <= 0 ? 0 : 100f * max / hp; }

        /** "38–45%" (or "immune"). */
        String pct() {
            if (immune) return "immune";
            return fmt(minPct()) + "–" + fmt(maxPct()) + "%";
        }
        static String fmt(float p) { return p >= 100 ? String.valueOf(Math.round(Math.floor(p))) : p < 10 ? String.format(Locale.US, "%.1f", p) : String.valueOf(Math.round(Math.floor(p))); }

        /** Against the defender's HP left (as a fraction): "KO", "may KO", or "" when it can't. */
        String ko(float hpFrac) {
            if (immune || hp <= 0) return "";
            float left = hpFrac * 100f;
            if (minPct() >= left) return "KO";
            if (maxPct() >= left) return "may KO";
            return "";
        }

        /** "2HKO" style hits to KO from full: guaranteed (min) and best case (max). */
        String hitsToKo() {
            if (immune || min <= 0) return "";
            int g = (int) Math.ceil(hp / (double) min), b = (int) Math.ceil(hp / (double) Math.max(1, max));
            if (g == b) return g == 1 ? "OHKO" : g + "HKO";
            return (b == 1 ? "OHKO" : b + "HKO") + " to " + g + "HKO";
        }
    }

    // ---------------------------------------------------------------- building the two sides

    /** Your Pokémon: exact stats, item and ability from the battle request. */
    static Poke mine(Battle.Mon m, JSONObject req) {
        Poke p = new Poke();
        p.species = m.species;
        p.level = m.level;
        p.status = m.status;
        p.hpFrac = m.frac();
        p.boosts.putAll(m.boosts);
        p.paradox = m.paradox;
        p.tera = m.tera;
        Dex.Species sp = Dex.species(m.species);
        p.types = sp == null ? new String[0] : sp.types;
        p.weight = sp == null ? 0 : sp.weight;
        p.stats[0] = m.maxhp;
        JSONObject st = req == null ? null : req.optJSONObject("stats");
        String[] keys = {"hp", "atk", "def", "spa", "spd", "spe"};
        Dex.Mon dm = Dex.mon(m.species);
        for (int i = 1; i < 6; i++) p.stats[i] = st != null ? st.optInt(keys[i]) : dm != null ? dm.base[i] + 20 : 80;
        if (req != null) {
            p.item = req.optString("item", "");
            p.ability = req.optString("ability", req.optString("baseAbility", ""));
        }
        p.speMin = p.speMax = p.stats[5];
        return p;
    }

    /** As mine(), Mega Evolved for this turn's preview: the Mega's stats, types and ability. */
    static Poke asMega(Poke p) {
        Dex.Mon from = Dex.mon(p.species), to = Dex.megaForm(p.species, p.item);
        if (from == null || to == null) return p;
        Poke q = copy(p);
        q.species = to.name;
        for (int i = 1; i < 6; i++) q.stats[i] = Math.max(1, p.stats[i] + (to.base[i] - from.base[i]) * p.level / 50);
        Dex.Species sp = Dex.species(to.name);
        if (sp != null) { q.types = sp.types; q.weight = sp.weight; }
        if (to.abilities.length > 0) q.ability = Login.toId(to.abilities[0]);
        return q;
    }

    // ---- Speed an opposing Pokémon can have: its alignment's lean (0 lowers Speed, 1 neutral, 2 raises) × its points
    static int speSteps(boolean champions) { return champions ? Team.SP_MAX + 1 : Team.EV_MAX / 4 + 1; }
    static int speIdx(int lean, int step) { return lean * 64 + step; }
    static int speAt(Dex.Mon dm, int level, boolean champions, int lean, int step) {
        Team.Set s = new Team.Set();
        s.level = level;
        s.evs = new int[6];
        s.evs[5] = champions ? step : step * 4;
        s.nature = lean == 0 ? "Brave" : lean == 2 ? "Timid" : "Serious";
        return Team.finalStats(dm.base, s, champions)[5];
    }
    /** Whether the sheet (when it gives the alignment) allows this lean. */
    static boolean leanOk(Battle.Shown sh, int lean) {
        if (sh == null || sh.nature.isEmpty()) return true;
        int[] ns = Team.natureStats(sh.nature);
        return lean == (ns[0] == 5 ? 2 : ns[1] == 5 ? 0 : 1);
    }

    /** A stat other than Speed at one investment (damage seen narrows these): lean 0 lowered, 1 neutral, 2 raised by the alignment. */
    static int statAt(Dex.Mon dm, int level, boolean champions, int stat, int lean, int step) {
        Team.Set s = new Team.Set();
        s.level = level;
        s.evs = new int[6];
        s.evs[stat] = champions ? step : step * 4;
        s.nature = "Serious";
        int v = Team.finalStats(dm.base, s, champions)[stat];
        return stat == 0 || lean == 1 ? v : lean == 2 ? v * 11 / 10 : v * 9 / 10;
    }
    static boolean leanOk(Battle.Shown sh, int stat, int lean) {
        if (stat == 0) return lean == 1;
        if (sh == null || sh.nature.isEmpty()) return true;
        int[] ns = Team.natureStats(sh.nature);
        return lean == (ns[0] == stat && ns[1] != stat ? 2 : ns[1] == stat && ns[0] != stat ? 0 : 1);
    }

    static Poke copy(Poke p) {
        Poke q = new Poke();
        q.species = p.species; q.item = p.item; q.ability = p.ability; q.status = p.status; q.tera = p.tera;
        q.types = p.types; q.level = p.level; q.stats = p.stats.clone(); q.hpFrac = p.hpFrac;
        q.boosts = new HashMap<>(p.boosts); q.paradox = p.paradox; q.weight = p.weight; q.assumed = p.assumed;
        q.speMin = p.speMin; q.speMax = p.speMax; q.speLearned = p.speLearned; q.scarfLikely = p.scarfLikely; q.itemKnown = p.itemKnown;
        return q;
    }

    /**
     * An opposing Pokémon: what it has shown (forme, item, ability, Tera, boosts, HP), and for the rest its
     * most used set on Showdown's ladder. Random battles: Showdown's random sets (84 EVs each, neutral).
     */
    static Poke foe(Battle.Mon m, boolean champions, boolean random) { return foe(m, champions, random, null); }

    /**
     * As above, with its line on an open team sheet when there is one: the item, ability and stat alignment
     * are then the real ones, and only how its stat points are spent is still taken from the ladder.
     */
    static Poke foe(Battle.Mon m, boolean champions, boolean random, Battle.Shown sh) {
        Dex.Mon dm = Dex.mon(m.species);
        if (dm == null) return null;
        Poke p = new Poke();
        p.species = m.species;
        p.level = m.level;
        p.status = m.status;
        p.hpFrac = m.frac();
        p.boosts.putAll(m.boosts);
        p.paradox = m.paradox;
        p.tera = m.tera;
        Dex.Species sp = Dex.species(m.species);
        p.types = sp == null ? new String[0] : sp.types;
        p.weight = sp == null ? 0 : sp.weight;
        Dex.Usage u = random ? null : Dex.usage(m.species, champions);
        Team.Set s = new Team.Set();
        s.level = m.level;
        List<String> assumed = new ArrayList<>();
        if (random) {
            s.nature = "Serious";
            s.evs = new int[]{84, 84, 84, 84, 84, 84};
            assumed.add("random-battle set (84 EVs each)");
        } else if (u != null) {
            s.nature = u.nature;
            s.evs = u.spread.clone();
            if (u.champions != champions) Team.convert(java.util.Collections.singletonList(s), champions);
            boolean natKnown = sh != null && !sh.nature.isEmpty();
            if (natKnown) s.nature = sh.nature;
            List<String> inv = new ArrayList<>();
            for (int i = 0; i < 6; i++) if (s.evs[i] > 0) inv.add(s.evs[i] + " " + Team.STAT_NAMES[i]);
            if (!natKnown) assumed.add((u.nature.isEmpty() ? "Serious" : u.nature) + (inv.isEmpty() ? "" : " · " + String.join(" / ", inv)));
            else if (!inv.isEmpty()) assumed.add(String.join(" / ", inv));
        } else {
            s.nature = sh != null && !sh.nature.isEmpty() ? sh.nature : "Serious";
            s.evs = new int[6];
            assumed.add("no usage data: no investment");
        }
        // Speed points are the one thing the sheet leaves out. Its alignment says most of it: one that raises
        // Speed goes with full Speed, one that lowers it with none. Without usage data, a fast Pokémon is taken
        // as fully invested (the ladder's stats lag a new regulation by a month or more).
        if (!random) {
            int[] ns = sh != null && !sh.nature.isEmpty() ? Team.natureStats(sh.nature) : null;
            int full = champions ? Team.SP_MAX : Team.EV_MAX, was = s.evs[5];
            if (ns != null && ns[0] == 5 && ns[1] != 5) s.evs[5] = full;
            else if (ns != null && ns[1] == 5 && ns[0] != 5) s.evs[5] = 0;
            else if (u == null && dm.base[5] >= 80) s.evs[5] = full;
            if (s.evs[5] != was) assumed.add(s.evs[5] == 0 ? "no Speed points (its alignment lowers Speed)" : "full Speed points");
        }
        // A random battle's sets are built the mainline way even in Champions (84 EVs each, at the set's level)
        p.stats = Team.finalStats(dm.base, s, champions && !random);
        // Speed range: no investment and a lowering nature, up to full investment and a raising one
        Team.Set lo = new Team.Set(), hi = new Team.Set();
        lo.level = hi.level = m.level;
        lo.evs = new int[6]; hi.evs = new int[6];
        hi.evs[5] = champions ? Team.SP_MAX : Team.EV_MAX;
        lo.nature = "Brave"; hi.nature = "Timid";
        if (sh != null && !sh.nature.isEmpty()) lo.nature = hi.nature = sh.nature; // the alignment is on the sheet: only the points are unknown
        p.speMin = Team.finalStats(dm.base, lo, champions)[5];
        p.speMax = Team.finalStats(dm.base, hi, champions)[5];
        if (random) p.speMin = p.speMax = p.stats[5];
        else if (m.speOut != null) {
            // What the turn order so far has left possible: the range runs over those Speed values only
            int min = Integer.MAX_VALUE, max = -1;
            for (int lean = 0; lean < 3; lean++) {
                if (!leanOk(sh, lean)) continue;
                for (int step = 0; step < speSteps(champions); step++) {
                    if (m.speOut[speIdx(lean, step)]) continue;
                    int v = speAt(dm, m.level, champions, lean, step);
                    min = Math.min(min, v); max = Math.max(max, v);
                }
            }
            if (max >= 0) {
                p.speMin = min; p.speMax = max; p.speLearned = true;
                p.stats[5] = Math.max(min, Math.min(max, p.stats[5]));
            }
        }

        // HP, attack and defence stats: damage seen this battle has ruled some investments out; the assumed
        // value moves to the nearest one still possible
        if (!random && m.statOut != null) {
            boolean moved = false;
            for (int i = 0; i < 5; i++) {
                boolean[] out = m.statOut[i];
                if (out == null) continue;
                int min = Integer.MAX_VALUE, max = -1;
                for (int lean = 0; lean < 3; lean++) {
                    if (!leanOk(sh, i, lean)) continue;
                    for (int step = 0; step < speSteps(champions); step++) {
                        if (out[speIdx(lean, step)]) continue;
                        int v = statAt(dm, m.level, champions, i, lean, step);
                        min = Math.min(min, v); max = Math.max(max, v);
                    }
                }
                if (max >= 0 && (p.stats[i] < min || p.stats[i] > max)) { p.stats[i] = Math.max(min, Math.min(max, p.stats[i])); moved = true; }
            }
            if (moved) assumed.add("stats corrected from damage seen");
        }

        if (m.item != null) { p.item = Login.toId(m.item); p.itemKnown = true; }
        else if (sh != null) { p.item = Login.toId(sh.item); p.itemKnown = true; }
        else {
            p.item = u != null ? u.item : "";
            if (u != null && !u.item.isEmpty()) assumed.add(Dex.itemName(u.item));
        }
        if (!p.itemKnown && u != null) { Integer sc = u.items.get("choicescarf"); p.scarfLikely = sc != null && sc >= 5; }
        if (m.ability != null) p.ability = Login.toId(m.ability);
        else if (sh != null && sh.species.equals(m.species) && !sh.ability.isEmpty()) p.ability = Login.toId(sh.ability); // not once it has Mega Evolved: that changes the ability
        else if (dm.abilities.length == 1) p.ability = Login.toId(dm.abilities[0]);
        else {
            String ab = u != null && !u.ability.isEmpty() ? u.ability : dm.abilities.length > 0 ? dm.abilities[0] : "";
            p.ability = Login.toId(ab);
            if (!ab.isEmpty()) assumed.add(ab);
        }
        p.assumed = String.join(", ", assumed);
        return p;
    }

    /** The battle's weather, terrain, Trick Room and Gravity; the defending side's screens come from def. */
    static Field field(Battle b, Battle.Side defSide) {
        Field f = new Field();
        f.doubles = b.activeCount > 1;
        f.champions = b.formatId().contains("champions");
        String w = b.weather == null ? "" : b.weather;
        f.weather = w.equals("SunnyDay") || w.equals("DesolateLand") ? "sun" : w.equals("RainDance") || w.equals("PrimordialSea") ? "rain"
                : w.equals("Sandstorm") ? "sand" : w.equals("Snow") || w.equals("Snowscape") || w.equals("Hail") ? "snow" : "";
        for (String fl : b.field) {
            if (fl.endsWith(" Terrain")) f.terrain = fl.substring(0, fl.length() - 8).toLowerCase(Locale.ROOT);
            if (fl.equals("Trick Room")) f.trickRoom = true;
            if (fl.equals("Gravity")) f.gravity = true;
        }
        f.allyFainted = (defSide == b.mine() ? b.foe() : b.mine()).fainted();
        for (String c : defSide.conditions) {
            if (c.equals("Reflect")) f.reflect = true;
            if (c.equals("Light Screen")) f.lightScreen = true;
            if (c.equals("Aurora Veil")) f.veil = true;
        }
        for (Battle.Side s : new Battle.Side[]{b.mine(), b.foe()})
            for (Battle.Mon m : s.active) {
                if (m == null || m.fainted) continue;
                String ab = m.ability != null ? Login.toId(m.ability) : "";
                if (ab.isEmpty()) { Dex.Mon dm = Dex.mon(m.species); if (dm != null && dm.abilities.length == 1) ab = Login.toId(dm.abilities[0]); }
                if (ab.endsWith("ofruin")) f.ruin.add(ab);
                if (ab.equals("fairyaura")) f.fairyAura = true;
            }
        return f;
    }

    /** What Mega Evolving brings to the field before anyone moves: the weather or terrain its ability sets, or its aura. */
    static Field megaField(Field f, Poke mega) {
        switch (mega.ability) {
            case "drought": f.weather = "sun"; break;
            case "drizzle": f.weather = "rain"; break;
            case "sandstream": f.weather = "sand"; break;
            case "snowwarning": f.weather = "snow"; break;
            case "electricsurge": f.terrain = "electric"; break;
            case "fairyaura": f.fairyAura = true; break;
            default: break;
        }
        return f;
    }

    // ---------------------------------------------------------------- damage

    private static int chain(int a, int b) { return (int) (((long) a * b + 2048) >> 12); }
    /** Showdown's battle.modify(value, modifier/4096) with pokeRound. */
    private static int modify(int v, int mod) { return (int) (((long) v * mod + 2047) / 4096); }
    private static int boosted(int stat, int b) {
        double[] t = {1, 1.5, 2, 2.5, 3, 3.5, 4};
        b = Math.max(-6, Math.min(6, b));
        return b >= 0 ? (int) Math.floor(stat * t[b]) : (int) Math.floor(stat / t[-b]);
    }

    private static boolean grounded(Poke p, Field f) {
        if (f.gravity) return true;
        return !p.hasType("Flying") && !p.ability.equals("levitate") && !p.item.equals("airballoon");
    }

    // ---- priority, and what stops it

    private static final java.util.Set<String> DRAINS = new java.util.HashSet<>(java.util.Arrays.asList(
            "absorb", "megadrain", "gigadrain", "drainpunch", "leechlife", "hornleech", "drainingkiss", "paraboliccharge",
            "oblivionwing", "dreameater", "bitterblade", "matchagotcha"));
    /** Abilities that stop priority moves aimed at their holder or its ally. */
    static final java.util.Set<String> PRIORITY_GUARDS = new java.util.HashSet<>(java.util.Arrays.asList("armortail", "queenlymajesty", "dazzling"));

    /** A move's priority as this Pokémon would use it now: its own, raised by Prankster, Gale Wings, Triage or Grassy Glide's terrain. */
    static int priority(Poke a, String moveId, Dex.Move m, Field f) {
        int p = m.prio;
        if (a.ability.equals("prankster") && m.cat == '-') p += 1;
        if (a.ability.equals("galewings") && "Flying".equals(moveType(a, moveId, m, f)) && a.hpFrac >= 1f) p += 1;
        if (a.ability.equals("triage") && DRAINS.contains(moveId)) p += 3;
        if (moveId.equals("grassyglide") && f.terrain.equals("grassy") && grounded(a, f)) p += 1;
        return p;
    }

    /**
     * What would stop this move from affecting this opposing Pokémon because it is a priority move, or null:
     * "Psychic Terrain" (a grounded target), or the name of an ability on the target's side. guard is that
     * ability's id, given only when it is KNOWN to be there (seen, on the team sheet, or the only one the
     * Pokémon can have): a guess would sometimes call a move blocked that is not. Mold Breaker and its kind go
     * through the ability, not through the terrain.
     */
    static String priorityBlocked(Poke a, String moveId, Dex.Move m, Poke d, String guard, Field f) {
        if (priority(a, moveId, m, f) <= 0) return null;
        if (f.terrain.equals("psychic") && d != null && grounded(d, f)) return "Psychic Terrain";
        if (guard != null && PRIORITY_GUARDS.contains(guard) && !a.ability.equals("moldbreaker") && !a.ability.equals("teravolt") && !a.ability.equals("turboblaze"))
            return guard.equals("armortail") ? "Armor Tail" : guard.equals("queenlymajesty") ? "Queenly Majesty" : "Dazzling";
        return null;
    }

    private static final Map<String, String> TYPE_ITEM = new HashMap<>(), RESIST_BERRY = new HashMap<>();
    static {
        String[][] ti = {{"silkscarf", "Normal"}, {"charcoal", "Fire"}, {"mysticwater", "Water"}, {"magnet", "Electric"},
                {"miracleseed", "Grass"}, {"nevermeltice", "Ice"}, {"blackbelt", "Fighting"}, {"poisonbarb", "Poison"},
                {"softsand", "Ground"}, {"sharpbeak", "Flying"}, {"twistedspoon", "Psychic"}, {"silverpowder", "Bug"},
                {"hardstone", "Rock"}, {"spelltag", "Ghost"}, {"dragonfang", "Dragon"}, {"blackglasses", "Dark"},
                {"metalcoat", "Steel"}, {"fairyfeather", "Fairy"}, {"pixieplate", "Fairy"}, {"flameplate", "Fire"},
                {"splashplate", "Water"}, {"zapplate", "Electric"}, {"meadowplate", "Grass"}, {"icicleplate", "Ice"},
                {"fistplate", "Fighting"}, {"toxicplate", "Poison"}, {"earthplate", "Ground"}, {"skyplate", "Flying"},
                {"mindplate", "Psychic"}, {"insectplate", "Bug"}, {"stoneplate", "Rock"}, {"spookyplate", "Ghost"},
                {"dracoplate", "Dragon"}, {"dreadplate", "Dark"}, {"ironplate", "Steel"}, {"seaincense", "Water"},
                {"waveincense", "Water"}, {"roseincense", "Grass"}, {"oddincense", "Psychic"}, {"rockincense", "Rock"}};
        for (String[] x : ti) TYPE_ITEM.put(x[0], x[1]);
        String[][] rb = {{"occaberry", "Fire"}, {"passhoberry", "Water"}, {"wacanberry", "Electric"}, {"rindoberry", "Grass"},
                {"yacheberry", "Ice"}, {"chopleberry", "Fighting"}, {"kebiaberry", "Poison"}, {"shucaberry", "Ground"},
                {"cobaberry", "Flying"}, {"payapaberry", "Psychic"}, {"tangaberry", "Bug"}, {"chartiberry", "Rock"},
                {"kasibberry", "Ghost"}, {"habanberry", "Dragon"}, {"colburberry", "Dark"}, {"babiriberry", "Steel"},
                {"roseliberry", "Fairy"}, {"chilanberry", "Normal"}};
        for (String[] x : rb) RESIST_BERRY.put(x[0], x[1]);
    }

    /**
     * A move's power as this Pokémon uses it now, where that doesn't depend on the target: Weather Ball in
     * weather and Terrain Pulse on terrain are 100. The move button and the estimate both read it from here.
     */
    static int power(Poke a, String moveId, Dex.Move m, Field f) {
        if (moveId.equals("weatherball") && !f.weather.isEmpty()) return 100;
        if (moveId.equals("terrainpulse") && !f.terrain.isEmpty() && grounded(a, f)) return 100;
        return m.bp;
    }

    /**
     * The type a move really has when this Pokémon uses it now: Tera Blast, Weather Ball and Terrain Pulse
     * change with the battle; Pixilate and its kind turn Normal moves into their own type, Normalize turns
     * everything Normal, and Liquid Voice turns sound moves Water. Also what the move button shows.
     */
    static String moveType(Poke a, String moveId, Dex.Move m, Field f) { return moveType(a, moveId, m, f, new boolean[1]); }

    /** ate[0] is set when an ability like Pixilate changed the type (those also raise the power). */
    private static String moveType(Poke a, String moveId, Dex.Move m, Field f, boolean[] ate) {
        String type = m.type, aAb = a.ability;
        if ((moveId.equals("terablast") || moveId.equals("terastarstorm")) && a.tera != null && !a.tera.equals("Stellar")) type = a.tera;
        if (moveId.equals("weatherball") && !f.weather.isEmpty())
            type = f.weather.equals("sun") ? "Fire" : f.weather.equals("rain") ? "Water" : f.weather.equals("sand") ? "Rock" : "Ice";
        if (moveId.equals("terrainpulse") && !f.terrain.isEmpty() && grounded(a, f))
            type = f.terrain.equals("electric") ? "Electric" : f.terrain.equals("grassy") ? "Grass" : f.terrain.equals("psychic") ? "Psychic" : "Fairy";
        if (type.equals("Normal")) {
            String t = aAb.equals("pixilate") ? "Fairy" : aAb.equals("aerilate") ? "Flying" : aAb.equals("refrigerate") ? "Ice"
                    : aAb.equals("galvanize") ? "Electric" : aAb.equals("dragonize") ? "Dragon" : null;
            if (t != null) { type = t; ate[0] = true; }
        }
        if (aAb.equals("normalize")) type = "Normal";
        if (aAb.equals("liquidvoice") && m.flags.contains("d")) type = "Water"; // sound moves become Water (no power bonus)
        return type;
    }

    private static float effectiveness(String type, Poke d, String moveId, String atkAbility) {
        float e = 1f;
        for (String t : d.effTypes()) {
            float x = Dex.effectiveness(type, new String[]{t});
            if (x == 0 && t.equals("Ghost") && (type.equals("Normal") || type.equals("Fighting"))
                    && (atkAbility.equals("scrappy") || atkAbility.equals("mindseye"))) x = 1;
            if (moveId.equals("freezedry") && t.equals("Water")) x = 2;
            e *= x;
        }
        return e;
    }

    /** The damage of one move, or null for status moves and moves this can't estimate. */
    static Result damage(Poke a, Poke d, String moveId, Field f) {
        Dex.Move m = Dex.move(moveId, f.champions);
        if (m == null || m.cat == '-') return null;
        String type = m.type;
        char cat = m.cat;
        int bp = m.bp;
        String aAb = a.ability;
        boolean mold = aAb.equals("moldbreaker") || aAb.equals("teravolt") || aAb.equals("turboblaze");
        String dAb = mold ? "" : d.ability;
        boolean crit = m.flags.contains("k") || f.crit;
        Result r = new Result();
        List<String> notes = new ArrayList<>();

        // type and category changes
        if ((moveId.equals("terablast") || moveId.equals("terastarstorm")) && a.tera != null
                && boosted(a.stats[1], a.boost("atk")) > boosted(a.stats[3], a.boost("spa"))) cat = 'P';
        if (moveId.equals("photongeyser") && boosted(a.stats[1], a.boost("atk")) > boosted(a.stats[3], a.boost("spa"))) cat = 'P';
        bp = power(a, moveId, m, f);
        boolean[] ateOut = new boolean[1];
        type = moveType(a, moveId, m, f, ateOut);
        boolean ate = ateOut[0];
        r.type = type;

        // variable power
        if (m.flags.contains("v")) {
            switch (moveId) {
                case "lowkick": case "grassknot": {
                    double w = d.weight;
                    bp = w >= 200 ? 120 : w >= 100 ? 100 : w >= 50 ? 80 : w >= 25 ? 60 : w >= 10 ? 40 : 20;
                    break;
                }
                case "heavyslam": case "heatcrash": {
                    double ratio = d.weight <= 0 ? 1 : a.weight / d.weight;
                    bp = ratio >= 5 ? 120 : ratio >= 4 ? 100 : ratio >= 3 ? 80 : ratio >= 2 ? 60 : 40;
                    break;
                }
                case "eruption": case "waterspout": case "dragonenergy":
                    bp = Math.max(1, (int) (150 * a.hpFrac)); break;
                case "storedpower": case "powertrip": {
                    int pos = 0;
                    for (int v : a.boosts.values()) if (v > 0) pos += v;
                    bp = 20 + 20 * pos;
                    break;
                }
                case "gyroball": {
                    int as = Math.max(1, boosted(a.stats[5], a.boost("spe"))), ds = boosted(d.stats[5], d.boost("spe"));
                    bp = Math.min(150, 25 * ds / as + 1);
                    break;
                }
                case "electroball": {
                    int ds = Math.max(1, boosted(d.stats[5], d.boost("spe"))), ratio = boosted(a.stats[5], a.boost("spe")) / ds;
                    bp = ratio >= 4 ? 150 : ratio >= 3 ? 120 : ratio >= 2 ? 80 : ratio >= 1 ? 60 : 40;
                    break;
                }
                case "tripleaxel": case "triplekick": case "populationbomb": case "flail": case "reversal":
                    if (moveId.equals("flail") || moveId.equals("reversal")) {
                        int p = (int) Math.floor(48 * a.hpFrac);
                        bp = p <= 1 ? 200 : p <= 4 ? 150 : p <= 9 ? 100 : p <= 16 ? 80 : p <= 32 ? 40 : 20;
                    }
                    break;
                case "hardpress":
                    bp = Math.max(1, (int) (100 * d.hpFrac)); break;
                default:
                    if (bp <= 1) return null; // depends on the battle's history (Rage Fist, Last Respects…)
                    notes.add("power can vary");
            }
        }
        if (bp <= 0) return null;
        // power that depends on the target or the user
        if (moveId.equals("knockoff") && !d.item.isEmpty() && Dex.megaStoneFor(d.item) == null) bp = bp * 3 / 2;
        if (moveId.equals("lastrespects")) bp = 50 + 50 * Math.max(0, f.allyFainted - (a.hpFrac <= 0 ? 1 : 0)); // itself fainted (the calcs after a battle): not its own ally
        if (moveId.equals("facade") && !a.status.isEmpty() && !a.status.equals("slp")) bp *= 2;
        if ((moveId.equals("hex") || moveId.equals("infernalparade")) && !d.status.isEmpty()) bp *= 2;
        if (moveId.equals("venoshock") && (d.status.equals("psn") || d.status.equals("tox"))) bp *= 2;
        if (moveId.equals("brine") && d.hpFrac <= 0.5f) bp *= 2;
        if (moveId.equals("acrobatics") && a.item.isEmpty()) bp *= 2;
        if (moveId.equals("solarbeam") || moveId.equals("solarblade")) { if (f.weather.equals("rain") || f.weather.equals("sand") || f.weather.equals("snow")) bp /= 2; }

        // immunities
        float eff = effectiveness(type, d, moveId, aAb);
        if (type.equals("Ground") && !grounded(d, f) && !moveId.equals("thousandarrows")) eff = 0;
        boolean immuneAb = (type.equals("Ground") && dAb.equals("eartheater"))
                || (type.equals("Fire") && (dAb.equals("flashfire") || dAb.equals("wellbakedbody")))
                || (type.equals("Water") && (dAb.equals("waterabsorb") || dAb.equals("stormdrain") || dAb.equals("dryskin")))
                || (type.equals("Electric") && (dAb.equals("voltabsorb") || dAb.equals("lightningrod") || dAb.equals("motordrive")))
                || (type.equals("Grass") && dAb.equals("sapsipper"))
                || (m.flags.contains("d") && dAb.equals("soundproof"));
        if (eff == 0 || immuneAb) {
            r.immune = true;
            r.hp = d.stats[0];
            if (immuneAb) r.note = Dex.abilityName(dAb);
            return r;
        }

        // hits
        int[] hitBp;
        String mh = m.multihit;
        if (moveId.equals("tripleaxel")) hitBp = new int[]{20, 40, 60};
        else if (moveId.equals("triplekick")) hitBp = new int[]{10, 20, 30};
        else if (!mh.isEmpty()) {
            int n;
            if (mh.contains("-")) {
                String[] lr = mh.split("-");
                int hiN = Integer.parseInt(lr[1]);
                n = aAb.equals("skilllink") ? hiN : a.item.equals("loadeddice") ? Math.min(hiN, 4) : Math.min(hiN, 3);
                if (!aAb.equals("skilllink")) notes.add(n + " hits");
            } else n = Integer.parseInt(mh);
            if (moveId.equals("populationbomb") && !aAb.equals("skilllink")) { n = a.item.equals("loadeddice") ? 7 : 6; notes.add(n + " hits"); }
            hitBp = new int[n];
            java.util.Arrays.fill(hitBp, bp);
        } else hitBp = new int[]{bp};
        boolean parental = aAb.equals("parentalbond") && hitBp.length == 1 && !(f.doubles && f.spread);
        r.hits = hitBp.length + (parental ? 1 : 0);

        // attack and defense stats
        boolean physical = cat == 'P';
        Poke atkSrc = moveId.equals("foulplay") ? d : a;
        int atkIdx = moveId.equals("bodypress") ? 2 : physical ? 1 : 3;
        String atkKey = atkIdx == 2 ? "def" : atkIdx == 1 ? "atk" : "spa";
        int defIdx = physical || moveId.equals("psyshock") || moveId.equals("psystrike") || moveId.equals("secretsword") ? 2 : 4;
        String defKey = defIdx == 2 ? "def" : "spd";
        int ab = dAb.equals("unaware") ? 0 : atkSrc.boost(atkKey);
        if (crit && ab < 0) ab = 0;
        int db = aAb.equals("unaware") || moveId.equals("sacredsword") || moveId.equals("darkestlariat") ? 0 : d.boost(defKey);
        if (crit && db > 0) db = 0;
        int atk = boosted(atkSrc.stats[atkIdx], ab), def = boosted(d.stats[defIdx], db);

        int am = 4096;
        if (atkIdx == 1 && (aAb.equals("hugepower") || aAb.equals("purepower"))) am = chain(am, 8192);
        if (atkIdx == 1 && aAb.equals("hustle")) am = chain(am, 6144);
        if (atkIdx == 1 && aAb.equals("guts") && !a.status.isEmpty()) am = chain(am, 6144);
        if (atkIdx == 1 && aAb.equals("gorillatactics")) am = chain(am, 6144);
        if (atkIdx == 3 && aAb.equals("solarpower") && f.weather.equals("sun")) am = chain(am, 6144);
        if (atkIdx == 1 && aAb.equals("orichalcumpulse") && f.weather.equals("sun")) am = chain(am, 5461);
        if (atkIdx == 3 && aAb.equals("hadronengine") && f.terrain.equals("electric")) am = chain(am, 5461);
        if (a.hpFrac <= 1f / 3 && ((aAb.equals("blaze") && type.equals("Fire")) || (aAb.equals("torrent") && type.equals("Water"))
                || (aAb.equals("overgrow") && type.equals("Grass")) || (aAb.equals("swarm") && type.equals("Bug")))) am = chain(am, 6144);
        if (aAb.equals("transistor") && type.equals("Electric")) am = chain(am, 5325);
        if (aAb.equals("dragonsmaw") && type.equals("Dragon")) am = chain(am, 6144);
        if (aAb.equals("firemane") && type.equals("Fire")) am = chain(am, 6144);
        if (aAb.equals("rockypayload") && type.equals("Rock")) am = chain(am, 6144);
        if (aAb.equals("steelworker") && type.equals("Steel")) am = chain(am, 6144);
        if (aAb.equals("waterbubble") && type.equals("Water")) am = chain(am, 8192);
        if (atkIdx == 1 && a.item.equals("choiceband")) am = chain(am, 6144);
        if (atkIdx == 3 && a.item.equals("choicespecs")) am = chain(am, 6144);
        if (atkSrc == a && a.paradox != null && a.paradox.equals(atkKey) && atkIdx != 2) am = chain(am, 5325);
        if (atkIdx == 1 && f.ruin.contains("tabletsofruin") && !atkSrc.ability.equals("tabletsofruin")) am = chain(am, 3072);
        if (atkIdx == 3 && f.ruin.contains("vesselofruin") && !atkSrc.ability.equals("vesselofruin")) am = chain(am, 3072);
        if ((type.equals("Fire") || type.equals("Ice")) && dAb.equals("thickfat")) am = chain(am, 2048);
        if (type.equals("Fire") && (dAb.equals("heatproof") || dAb.equals("waterbubble"))) am = chain(am, 2048);
        if (type.equals("Ghost") && dAb.equals("purifyingsalt")) am = chain(am, 2048);
        atk = Math.max(1, modify(atk, am));

        int dm = 4096;
        if (defIdx == 4 && d.item.equals("assaultvest")) dm = chain(dm, 6144);
        if (d.item.equals("eviolite")) dm = chain(dm, 6144);
        if (defIdx == 2 && dAb.equals("furcoat")) dm = chain(dm, 8192);
        if (defIdx == 2 && dAb.equals("marvelscale") && !d.status.isEmpty()) dm = chain(dm, 6144);
        if (defIdx == 2 && dAb.equals("grasspelt") && f.terrain.equals("grassy")) dm = chain(dm, 6144);
        if (defIdx == 4 && f.weather.equals("sand") && d.hasType("Rock")) dm = chain(dm, 6144);
        if (defIdx == 2 && f.weather.equals("snow") && d.hasType("Ice")) dm = chain(dm, 6144);
        if (d.paradox != null && d.paradox.equals(defKey)) dm = chain(dm, 5325);
        if (defIdx == 2 && f.ruin.contains("swordofruin") && !dAb.equals("swordofruin")) dm = chain(dm, 3072);
        if (defIdx == 4 && f.ruin.contains("beadsofruin") && !dAb.equals("beadsofruin")) dm = chain(dm, 3072);
        def = Math.max(1, modify(def, dm));

        // base power modifiers
        int bm = 4096;
        if (aAb.equals("technician") && bp <= 60) bm = chain(bm, 6144);
        if (ate) bm = chain(bm, 4915);
        if (f.helpingHand) bm = chain(bm, 6144);
        if (aAb.equals("supremeoverlord")) bm = chain(bm, new int[]{4096, 4506, 4915, 5325, 5734, 6144}[Math.max(0, Math.min(5, f.allyFainted - (a.hpFrac <= 0 ? 1 : 0)))]);
        if (aAb.equals("toughclaws") && m.flags.contains("c")) bm = chain(bm, 5325);
        if (aAb.equals("toxicboost") && physical && (a.status.equals("psn") || a.status.equals("tox"))) bm = chain(bm, f.champions ? 8192 : 6144); // ×2 in Champions
        if (aAb.equals("flareboost") && !physical && a.status.equals("brn")) bm = chain(bm, 6144);
        if (aAb.equals("ironfist") && m.flags.contains("p")) bm = chain(bm, 4915);
        if (aAb.equals("strongjaw") && m.flags.contains("b")) bm = chain(bm, 6144);
        if (aAb.equals("megalauncher") && m.flags.contains("u")) bm = chain(bm, 6144);
        if (aAb.equals("sharpness") && m.flags.contains("s")) bm = chain(bm, 6144);
        if (aAb.equals("punkrock") && m.flags.contains("d")) bm = chain(bm, 5325);
        if (aAb.equals("sandforce") && f.weather.equals("sand") && (type.equals("Rock") || type.equals("Ground") || type.equals("Steel"))) bm = chain(bm, 5325);
        if (dAb.equals("dryskin") && type.equals("Fire")) bm = chain(bm, 5120);
        if (type.equals("Fairy") && (f.fairyAura || aAb.equals("fairyaura") || dAb.equals("fairyaura"))) bm = chain(bm, 5448);
        String ti = TYPE_ITEM.get(a.item);
        if (ti != null && ti.equals(type)) bm = chain(bm, 4915);
        if (physical && a.item.equals("muscleband")) bm = chain(bm, 4505);
        if (!physical && a.item.equals("wiseglasses")) bm = chain(bm, 4505);
        if (!f.terrain.isEmpty() && grounded(a, f)) {
            if ((f.terrain.equals("electric") && type.equals("Electric")) || (f.terrain.equals("grassy") && type.equals("Grass"))
                    || (f.terrain.equals("psychic") && type.equals("Psychic"))) bm = chain(bm, 5325);
        }
        if (grounded(d, f)) {
            if (f.terrain.equals("misty") && type.equals("Dragon")) bm = chain(bm, 2048);
            if (f.terrain.equals("grassy") && (moveId.equals("earthquake") || moveId.equals("bulldoze") || moveId.equals("magnitude"))) bm = chain(bm, 2048);
        }

        // after the base damage
        int stab = 4096;
        boolean ownType = false;
        if (a.types != null) for (String t : a.types) if (t.equals(type)) ownType = true;
        boolean teraType = a.tera != null && a.tera.equals(type);
        boolean adapt = aAb.equals("adaptability");
        if (teraType && ownType) stab = adapt ? 9216 : 8192;
        else if (teraType || ownType) stab = adapt ? 8192 : 6144;
        else if (a.tera != null && a.tera.equals("Stellar")) stab = 4915; // Stellar: one boost per type (assume unused)

        int fm = 4096;
        boolean screen = !crit && !aAb.equals("infiltrator") && (f.veil || (physical ? f.reflect : f.lightScreen));
        if (screen) fm = chain(fm, f.doubles ? 2732 : 2048);
        if ((dAb.equals("multiscale") || dAb.equals("shadowshield")) && d.hpFrac >= 1f) fm = chain(fm, 2048);
        if (dAb.equals("fluffy") && m.flags.contains("c")) fm = chain(fm, 2048);
        if (dAb.equals("auraguard") && m.flags.contains("c")) fm = chain(fm, 2048);
        if (dAb.equals("fluffy") && type.equals("Fire")) fm = chain(fm, 8192);
        if (dAb.equals("icescales") && !physical) fm = chain(fm, 2048);
        if (dAb.equals("punkrock") && m.flags.contains("d")) fm = chain(fm, 2048);
        if (eff > 1 && (dAb.equals("filter") || dAb.equals("solidrock") || d.ability.equals("prismarmor"))) fm = chain(fm, 3072);
        if (eff < 1 && aAb.equals("tintedlens")) fm = chain(fm, 8192);
        if (eff > 1 && a.item.equals("expertbelt")) fm = chain(fm, 4915);
        if (a.item.equals("lifeorb")) fm = chain(fm, 5324);
        String berry = RESIST_BERRY.get(d.item);
        boolean berryUsed = berry != null && berry.equals(type) && (eff > 1 || type.equals("Normal"));
        if (berryUsed) fm = chain(fm, 2048);
        if (aAb.equals("sniper") && crit) fm = chain(fm, 6144);

        int wm = 4096;
        if (f.weather.equals("sun")) { if (type.equals("Fire")) wm = 6144; else if (type.equals("Water")) wm = moveId.equals("hydrosteam") ? 6144 : 2048; }
        if (f.weather.equals("rain")) { if (type.equals("Water")) wm = 6144; else if (type.equals("Fire")) wm = 2048; }

        boolean burned = a.status.equals("brn") && physical && !aAb.equals("guts") && !moveId.equals("facade");
        int level = a.level;
        int minSum = 0, maxSum = 0;
        int[] all = new int[hitBp.length + (parental ? 1 : 0)];
        for (int h = 0; h < all.length; h++) all[h] = h < hitBp.length ? hitBp[h] : hitBp[0];
        for (int h = 0; h < all.length; h++) {
            int hm = bm;
            if (parental && h == 1) hm = chain(hm, 1024);
            int power = Math.max(1, modify(all[h], hm));
            int base = (int) ((long) ((long) ((2 * level / 5 + 2) * (long) power * atk) / def) / 50);
            int lo = Integer.MAX_VALUE, hi = 0;
            for (int roll = 85; roll <= 100; roll += 15) {
                int dmg = base + 2;
                if (f.doubles && f.spread) dmg = modify(dmg, 3072);
                if (wm != 4096) dmg = modify(dmg, wm);
                if (crit) dmg = modify(dmg, 6144);
                dmg = dmg * roll / 100;
                if (stab != 4096) dmg = modify(dmg, stab);
                for (String t : d.effTypes()) {
                    float x = effectiveness(type, single(d, t), moveId, aAb);
                    if (x >= 2) dmg *= 2; else if (x > 0 && x <= 0.5f) dmg /= 2;
                }
                if (burned) dmg = modify(dmg, 2048);
                dmg = modify(dmg, fm);
                if (dmg < 1) dmg = 1;
                lo = Math.min(lo, dmg);
                hi = Math.max(hi, dmg);
            }
            minSum += lo;
            maxSum += hi;
        }
        r.min = minSum;
        r.max = maxSum;
        r.hp = d.stats[0];
        if (crit) notes.add("always crits");
        if (berryUsed) notes.add(Dex.itemName(d.item) + " halves it");
        if (parental) notes.add("Parental Bond");
        if (r.hits > 1 && !parental && !String.join(",", notes).contains("hits")) notes.add(r.hits + " hits");
        r.note = String.join(", ", notes);
        return r;
    }

    private static Poke single(Poke d, String type) {
        Poke p = new Poke();
        p.types = new String[]{type};
        return p;
    }

    // ---------------------------------------------------------------- speed

    /** Speed in battle: stat with boosts, Choice Scarf, paralysis, Tailwind and weather abilities. */
    static int speed(Poke p, Field f, boolean tailwind, int stat) {
        int s = boosted(stat, p.boost("spe"));
        int mod = 4096;
        if (p.item.equals("choicescarf")) mod = chain(mod, 6144);
        if (p.item.equals("ironball")) mod = chain(mod, 2048);
        String ab = p.ability;
        if ((ab.equals("swiftswim") && f.weather.equals("rain")) || (ab.equals("chlorophyll") && f.weather.equals("sun"))
                || (ab.equals("sandrush") && f.weather.equals("sand")) || (ab.equals("slushrush") && f.weather.equals("snow"))
                || (ab.equals("surgesurfer") && f.terrain.equals("electric"))) mod = chain(mod, 8192);
        if (ab.equals("quickfeet") && !p.status.isEmpty()) mod = chain(mod, 6144);
        if ("spe".equals(p.paradox)) mod = chain(mod, 6144);
        if (tailwind) mod = chain(mod, 8192);
        s = modify(s, mod);
        if (p.status.equals("par") && !ab.equals("quickfeet")) s = s / 2;
        return s;
    }
}
