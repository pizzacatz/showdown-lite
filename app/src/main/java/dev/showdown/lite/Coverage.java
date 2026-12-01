package dev.showdown.lite;

import java.util.ArrayList;
import java.util.List;

/**
 * The team page's type coverage: for every attacking type, how many of the team are weak to it and how
 * many resist it (immunities count as resists), with abilities and Mega formes taken into account; and the
 * types none of the team's attacking moves hit super-effectively.
 */
final class Coverage {
    static final String[] TYPES = {"Normal", "Fire", "Water", "Electric", "Grass", "Ice", "Fighting", "Poison", "Ground",
            "Flying", "Psychic", "Bug", "Rock", "Ghost", "Dragon", "Dark", "Steel", "Fairy"};

    private Coverage() { }

    static final class Result {
        final int[] weak = new int[18], resist = new int[18], immune = new int[18];
        final List<String> noSuperEffective = new ArrayList<>();
        int members;
        boolean anyAttack; // the team has a damaging move
    }

    /** The forme a set battles as: its Mega if it holds its own Mega Stone. */
    static String battleSpecies(Team.Set s) {
        String stone = Login.toId(s.item);
        String base = Dex.megaStoneFor(stone);
        if (base == null || !base.equals(Login.toId(s.species))) return s.species;
        String last = stone.substring(stone.length() - 1);
        Dex.Mon to = null;
        for (Dex.Mon c : Dex.mons()) {
            if (!c.id.startsWith(base + "mega")) continue;
            String suf = c.id.substring(base.length() + 4);
            if (suf.isEmpty() ? to == null : suf.equals(last)) to = c;
        }
        return to == null ? s.species : to.name;
    }

    static Result of(List<Team.Set> team) {
        Result r = new Result();
        boolean[] hit = new boolean[18];
        for (Team.Set s : team) {
            String sp = battleSpecies(s);
            Dex.Species d = Dex.species(sp);
            if (d == null) continue;
            r.members++;
            String ab = Login.toId(s.ability);
            if (!sp.equals(s.species)) { Dex.Mon mm = Dex.mon(sp); if (mm != null && mm.abilities.length > 0) ab = Login.toId(mm.abilities[0]); }
            String item = Login.toId(s.item);
            for (int t = 0; t < 18; t++) {
                float e = Dex.effectiveness(TYPES[t], d.types);
                e *= abilityFactor(ab, TYPES[t]);
                if (TYPES[t].equals("Ground") && item.equals("airballoon")) e = 0;
                if (e == 0) { r.immune[t]++; r.resist[t]++; }
                else if (e > 1) r.weak[t]++;
                else if (e < 1) r.resist[t]++;
            }
            for (String mv : s.moves) {
                Dex.Move m = Dex.move(Login.toId(mv));
                if (m == null || m.cat == '-' || m.bp <= 0 && !m.flags.contains("v")) continue;
                r.anyAttack = true;
                String type = m.type;
                if (type.equals("Normal")) {
                    if (ab.equals("pixilate")) type = "Fairy"; else if (ab.equals("aerilate")) type = "Flying";
                    else if (ab.equals("refrigerate")) type = "Ice"; else if (ab.equals("galvanize")) type = "Electric";
                }
                if (Login.toId(mv).equals("terablast") && !s.tera.isEmpty()) type = s.tera;
                for (int t = 0; t < 18; t++) if (Dex.effectiveness(type, new String[]{TYPES[t]}) > 1) hit[t] = true;
                if (Login.toId(mv).equals("freezedry")) hit[2] = true;
            }
        }
        for (int t = 0; t < 18; t++) if (!hit[t]) r.noSuperEffective.add(TYPES[t]);
        return r;
    }

    private static float abilityFactor(String ab, String type) {
        switch (ab) {
            case "levitate": case "eartheater": return type.equals("Ground") ? 0 : 1;
            case "flashfire": case "wellbakedbody": return type.equals("Fire") ? 0 : 1;
            case "waterabsorb": case "stormdrain": return type.equals("Water") ? 0 : 1;
            case "dryskin": return type.equals("Water") ? 0 : type.equals("Fire") ? 1.25f : 1;
            case "voltabsorb": case "lightningrod": case "motordrive": return type.equals("Electric") ? 0 : 1;
            case "sapsipper": return type.equals("Grass") ? 0 : 1;
            case "thickfat": return type.equals("Fire") || type.equals("Ice") ? 0.5f : 1;
            case "heatproof": case "waterbubble": return type.equals("Fire") ? 0.5f : 1;
            case "purifyingsalt": return type.equals("Ghost") ? 0.5f : 1;
            case "fluffy": return type.equals("Fire") ? 2 : 1;
            default: return 1;
        }
    }

    /** "3 weak to Ground · 3 weak to Ice · nothing resists Fairy": the team's main problems, or "". */
    static String warnings(Result r) {
        List<String> out = new ArrayList<>();
        for (int t = 0; t < 18; t++) if (r.weak[t] >= 3 || (r.weak[t] >= 2 && r.resist[t] == 0)) out.add(r.weak[t] + " weak to " + TYPES[t]);
        if (r.members >= 3) for (int t = 0; t < 18; t++) if (r.resist[t] == 0 && r.weak[t] > 0 && r.weak[t] < 2) out.add("nothing resists " + TYPES[t]);
        return String.join(" · ", out);
    }
}
