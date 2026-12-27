package dev.showdown.lite;

import static dev.showdown.lite.Views.dp;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** Damage estimates on the move buttons and the speed check. Part of MainActivity's battle screen. */
final class BattleCalc {
    private final MainActivity host;
    private final SharedPreferences prefs;

    BattleCalc(MainActivity host, SharedPreferences prefs) {
        this.host = host;
        this.prefs = prefs;
    }

    // ---- damage estimates and speed check (Options → Damage estimates / Speed check) ----
    /** This slot's Pokémon (Mega Evolved or Terastallized if that's picked) and the live foes, for Calc. */
    Calc.Poke calcAtk;
    Calc.Poke[] calcFoes = new Calc.Poke[0];
    int calcSlot;
    /** Mega Evolve is picked for this turn: calcAtk is the Mega, and its ability is on the field. */
    boolean calcMega;
    Calc.Poke calcAlly; String calcAllyName = "";

    /** The field a move of yours meets this turn, with what your Mega Evolution brings when it is picked. */
    Calc.Field field() {
        Calc.Field f = Calc.field(host.battle, host.battle.foe());
        return calcMega && calcAtk != null ? Calc.megaField(f, calcAtk) : f;
    }

    /**
     * A move's type as the Pokémon being chosen for would use it now: Liquid Voice, Pixilate and its kind,
     * Weather Ball and so on (Calc.moveType). The button, its colour and the effectiveness all use this,
     * in every mode: it is the move's real type, not an estimate.
     */
    String shownType(String moveId, Dex.Move d) {
        if (calcAtk == null || host.battle == null || d.cat == '-') return d.type;
        try { return Calc.moveType(calcAtk, Login.toId(moveId), d, field()); } catch (RuntimeException e) { return d.type; }
    }

    /** A move's power as it is now, whatever the target (Calc.power): the button shows this, as the estimate uses it. */
    int shownPower(String moveId, Dex.Move d) {
        if (calcAtk == null || host.battle == null || d.cat == '-') return d.bp;
        try { return Calc.power(calcAtk, Login.toId(moveId), d, field()); } catch (RuntimeException e) { return d.bp; }
    }

    void prepareCalc(int slot, JSONObject self, String gimmickCmd, String teraType) {
        calcAtk = null;
        calcMega = false;
        calcFoes = new Calc.Poke[0];
        if (self == null || !Dex.loaded() || host.battle == null) return;
        try {
            Battle.Mon me = host.battle.mine().mon(Battle.identName(self.optString("ident")));
            Calc.Poke p = Calc.mine(me, self);
            if ("terastallize".equals(gimmickCmd) && teraType != null && !teraType.isEmpty()) p.tera = teraType;
            Calc.Poke base = p;
            if ("mega".equals(gimmickCmd)) p = Calc.asMega(p);
            String f = host.battle.formatId();
            boolean champ = f.contains("champions"), random = f.contains("random");
            Calc.Poke[] foes = new Calc.Poke[host.battle.activeCount];
            for (int j = 0; j < foes.length; j++) {
                Battle.Mon m = host.battle.foe().active[j];
                host.battle.recallSpeed(m);
                foes[j] = m == null || m.fainted ? null : Calc.foe(m, champ, random, host.battle.foe().shownFor(m.species));
            }
            calcAtk = p;
            calcMega = p != base;
            calcFoes = foes;
            calcSlot = slot;
        } catch (RuntimeException e) {
            calcAtk = null;
        }
    }

    /** How many Pokémon a spread move would hit now (live foes, plus your partner for Earthquake-style moves). */
    int targetsHit(String target) {
        int n = 0;
        for (int j = 0; j < host.battle.activeCount; j++) { Battle.Mon m = host.battle.foe().active[j]; if (m != null && !m.fainted) n++; }
        if (target.equals("allAdjacent"))
            for (int k = 0; k < host.battle.activeCount; k++) {
                Battle.Mon m = host.battle.mine().active[k];
                if (k != calcSlot && m != null && !m.fainted) n++;
            }
        return n;
    }

    Calc.Result estimate(JSONObject mv, int j) {
        if (calcAtk == null || j < 0 || j >= calcFoes.length || calcFoes[j] == null) return null;
        Dex.Move d = Dex.move(mv.optString("id"), host.battle != null && host.battle.formatId().contains("champions"));
        String target = mv.optString("target", d == null ? "normal" : d.target);
        Calc.Field fl = field();
        fl.spread = fl.doubles && isSpread(target) && targetsHit(target) > 1;
        try { return Calc.damage(calcAtk, calcFoes[j], mv.optString("id"), fl); } catch (RuntimeException e) { return null; }
    }

    /** "2× 45–53% KO | ½× 8–10%": one estimate per live foe, coloured by effectiveness. Null when there's none. */
    SpannableStringBuilder estimateTags(JSONObject mv) {
        if (calcAtk == null) return null;
        SpannableStringBuilder sb = new SpannableStringBuilder();
        boolean any = false;
        for (int j = 0; j < calcFoes.length; j++) {
            if (calcFoes[j] == null) continue;
            Calc.Result r = estimate(mv, j);
            if (r == null) continue;
            any = true;
            if (sb.length() > 0) sb.append("  |  ");
            Battle.Mon f = host.battle.foe().active[j];
            float e = r.immune ? 0 : Dex.effectiveness(r.type, f.types());
            int col = e == 0 ? 0xFFB8B8B8 : e > 1 ? 0xFF7CFF9B : e < 1 ? 0xFFFFB0A8 : Color.WHITE;
            int st = sb.length();
            sb.append(r.immune ? "immune" : (e != 1f ? BattleControls.effText(e) + " " : "") + r.pct());
            sb.setSpan(new ForegroundColorSpan(col), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            String ko = r.ko(calcFoes[j].hpFrac);
            if (!ko.isEmpty()) {
                int k = sb.length();
                sb.append(ko.equals("KO") ? " KO" : " KO?");
                sb.setSpan(new ForegroundColorSpan(0xFFFFD34D), k, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return any ? sb : null;
    }

    /** Long press on a move: the estimate in full, with what was assumed about each target. */
    void showCalc(JSONObject mv) {
        StringBuilder b = new StringBuilder();
        String name = mv.optString("move");
        for (int j = 0; j < calcFoes.length; j++) {
            Calc.Poke foe = calcFoes[j];
            if (foe == null) continue;
            Calc.Result r = estimate(mv, j);
            if (b.length() > 0) b.append("\n\n");
            Battle.Mon m = host.battle.foe().active[j];
            b.append(name).append(" → ").append(Battle.shown(m, false)).append('\n');
            if (r == null) { b.append("No estimate for this move (status move, or its power depends on the battle so far)."); continue; }
            if (r.immune) b.append("No effect").append(r.note.isEmpty() ? "" : " (" + r.note + ")").append('.');
            else {
                b.append(r.pct()).append("  (").append(r.min).append("–").append(r.max).append(" of ~").append(r.hp).append(" HP)\n");
                b.append(r.hitsToKo()).append(" from full");
                String ko = r.ko(foe.hpFrac);
                int now = Math.round(foe.hpFrac * 100);
                if (now < 100) b.append(" · at ").append(now).append("% now: ").append(ko.isEmpty() ? "no KO" : ko.equals("KO") ? "KOs" : "may KO");
                if (!r.note.isEmpty()) b.append("\n").append(r.note);
            }
            String seen = (m.item != null ? (m.item.isEmpty() ? "no item" : m.item) : "") + (m.ability != null ? (m.item != null ? ", " : "") + m.ability : "");
            if (!seen.isEmpty()) b.append("\nSeen: ").append(seen);
            if (!foe.assumed.isEmpty()) b.append("\nAssumed: ").append(foe.assumed);
        }
        Calc.Field fl = field();
        List<String> cond = new ArrayList<>();
        if (!fl.weather.isEmpty()) cond.add(fl.weather.equals(Calc.field(host.battle, host.battle.foe()).weather) ? host.battle.weather
                : fl.weather.equals("sun") ? "SunnyDay" : fl.weather.equals("rain") ? "RainDance" : fl.weather.equals("sand") ? "Sandstorm" : "Snowscape");
        if (!fl.terrain.isEmpty()) cond.add(fl.terrain.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + fl.terrain.substring(1) + " Terrain");
        if (fl.reflect) cond.add("Reflect");
        if (fl.lightScreen) cond.add("Light Screen");
        if (fl.veil) cond.add("Aurora Veil");
        for (String r : fl.ruin) cond.add(Dex.abilityName(r));
        if (fl.fairyAura) cond.add("Fairy Aura");
        String mineState = calcState(calcAtk);
        if (!mineState.isEmpty()) cond.add("yours: " + mineState);
        for (int j = 0; j < calcFoes.length; j++) {
            String fs = calcState(calcFoes[j]);
            if (!fs.isEmpty()) cond.add(Battle.shown(host.battle.foe().active[j], false) + ": " + fs);
        }
        if (calcAtk.tera != null && !calcAtk.tera.equals(host.battle.mine().active[calcSlot] == null ? null : host.battle.mine().active[calcSlot].tera)) cond.add("after Terastallizing (" + calcAtk.tera + ")");
        if (!calcAtk.species.equals(host.battle.mine().active[calcSlot] == null ? "" : host.battle.mine().active[calcSlot].species)) cond.add("after Mega Evolving");
        b.append("\n\n").append(cond.isEmpty() ? "" : "Counted: " + String.join(", ", cond) + ". ")
                .append("Not counted: Helping Hand, Friend Guard, crits (unless the move always crits).");
        new Sheet(host)
                .setTitle("Damage estimate").setMessage(b.toString()).setPositiveButton("OK", null).show();
    }

    /** "+2 Atk, −1 Def, Toxic, Protosynthesis (Atk)": the stat stages, status and boosts an estimate used. */
    static String calcState(Calc.Poke p) {
        if (p == null) return "";
        List<String> out = new ArrayList<>();
        String[][] names = {{"atk", "Atk"}, {"def", "Def"}, {"spa", "SpA"}, {"spd", "SpD"}, {"spe", "Spe"}};
        for (String[] n : names) { int v = p.boost(n[0]); if (v != 0) out.add((v > 0 ? "+" : "−") + Math.abs(v) + " " + n[1]); }
        String st = p.status;
        if (!st.isEmpty()) out.add(st.equals("tox") ? "Toxic" : st.equals("psn") ? "Poison" : st.equals("brn") ? "Burn" : st.equals("par") ? "Paralysis" : st.equals("slp") ? "Sleep" : st.equals("frz") ? "Freeze" : st);
        if (p.paradox != null) for (String[] n : names) if (n[0].equals(p.paradox)) out.add((p.ability.equals("quarkdrive") ? "Quark Drive" : "Protosynthesis") + " (" + n[1] + ")");
        return String.join(", ", out);
    }

    /** Above the moves: whether this Pokémon moves before each foe (priority aside), from its Speed and theirs. */
    void speedCheck() {
        if (calcAtk == null) return;
        Calc.Field fl = field();
        boolean myTw = host.battle.mine().conditions.contains("Tailwind"), foeTw = host.battle.foe().conditions.contains("Tailwind");
        int mine = Calc.speed(calcAtk, fl, myTw, calcAtk.stats[5]);
        SpannableStringBuilder sb = new SpannableStringBuilder();
        boolean first = true;
        // everyone on the field for the order line: {name, side (0 yours, 1 theirs, 2 the one you are choosing for), slowest, fastest, usual}
        List<Object[]> field = new ArrayList<>();
        Battle.Mon self = calcSlot < host.battle.mine().active.length ? host.battle.mine().active[calcSlot] : null;
        field.add(new Object[]{self == null ? "You" : Battle.shown(self, false), 2, mine, mine, mine});
        if (calcAlly != null) { int as = Calc.speed(calcAlly, fl, myTw, calcAlly.stats[5]); field.add(new Object[]{calcAllyName, 0, as, as, as}); }
        for (int j = 0; j < calcFoes.length; j++) {
            Calc.Poke f = calcFoes[j];
            if (f == null) continue;
            Battle.Mon m = host.battle.foe().active[j];
            boolean itemKnown = m.item != null || f.itemKnown;
            Calc.Poke lo = Calc.copy(f), hi = Calc.copy(f);
            if (!itemKnown) { lo.item = ""; hi.item = f.scarfLikely || f.item.equals("choicescarf") ? "choicescarf" : ""; }
            int min = Calc.speed(lo, fl, foeTw, f.speMin), max = Calc.speed(hi, fl, foeTw, f.speMax), usual = Calc.speed(f, fl, foeTw, f.stats[5]);
            if (min > max) { int t = min; min = max; max = t; }
            // 1 = you move first, -1 = it does, 0 = tie; Trick Room flips the order
            int sure = mine > max ? 1 : mine < min ? -1 : 2;
            int likely = Integer.compare(mine, usual);
            if (fl.trickRoom) { sure = sure == 2 ? 2 : -sure; likely = -likely; }
            // In words, one line for both foes: "Speed 147 · moves after Blastoise 354 · before Raging Bolt 160".
            // Green = you move first, red = it does; "probably" marks a likely (not certain) order.
            String who = Battle.shown(m, false);
            field.add(new Object[]{who, 1, min, max, usual});
            String word;
            int col;
            if (sure == 1) { word = "before "; col = 0xFF3FCF7A; }
            else if (sure == -1) { word = "after "; col = 0xFFF0655C; }
            else if (likely > 0) { word = "probably before "; col = 0xFF9BD3A8; }
            else if (likely < 0) { word = "probably after "; col = 0xFFE8A0A0; }
            else { word = "may tie with "; col = 0xFFFFD34D; }
            String range = min == max ? String.valueOf(min) : min + "–" + max;
            sb.append("  ·  ");
            int st = sb.length();
            sb.append(first ? "moves " : "").append(word).append(who);
            first = false;
            sb.setSpan(new ForegroundColorSpan(col), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(' ').append(range);
        }
        if (sb.length() == 0) return;
        sb.insert(0, (fl.trickRoom ? "Trick Room · " : "") + "Speed " + mine);
        TextView t = Views.text(host, "", 12.5f, host.C_DIM, false);
        t.setText(sb);
        t.setMaxLines(1); // the whole line always shows: the text shrinks to fit
        if (Build.VERSION.SDK_INT >= 26) t.setAutoSizeTextTypeUniformWithConfiguration(9, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(4), 0, dp(4), 0);
        host.controls.addView(t, Views.full(18, 6));
        if (field.size() > 2) host.controls.addView(speedOrder(field, fl.trickRoom), Views.full(18, 4));
    }

    /**
     * Under the speed line: everyone on the field in the order they move (for moves of the same priority),
     * first to move on the left. Blue is yours, red is theirs, and the one you are choosing for is underlined.
     * A "?" between two names means their Speed ranges overlap, so that step of the order is not certain.
     */
    View speedOrder(List<Object[]> field, boolean trickRoom) {
        field.sort((x, y) -> trickRoom ? (Integer) x[4] - (Integer) y[4] : (Integer) y[4] - (Integer) x[4]);
        SpannableStringBuilder sb = new SpannableStringBuilder(trickRoom ? "Order in Trick Room  " : "Order  ");
        final int E = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
        for (int i = 0; i < field.size(); i++) {
            Object[] f = field.get(i);
            int lo = (Integer) f[2], hi = (Integer) f[3], side = (Integer) f[1];
            if (i > 0) {
                Object[] p = field.get(i - 1); // p moves before f: sure only when its whole range is on the right side of f's
                boolean sure = trickRoom ? (Integer) p[3] < lo : (Integer) p[2] > hi;
                int st = sb.length();
                sb.append(sure ? " › " : " ? ");
                if (!sure) { sb.setSpan(new ForegroundColorSpan(0xFFFFD34D), st, sb.length(), E); sb.setSpan(new StyleSpan(Typeface.BOLD), st, sb.length(), E); }
            }
            int st = sb.length();
            sb.append((String) f[0]);
            sb.setSpan(new ForegroundColorSpan(side == 1 ? PsLog.FOE : PsLog.ME), st, sb.length(), E);
            sb.setSpan(new StyleSpan(Typeface.BOLD), st, sb.length(), E);
            if (side == 2) sb.setSpan(new android.text.style.UnderlineSpan(), st, sb.length(), E);
            st = sb.length();
            sb.append('\u00A0').append(lo == hi ? String.valueOf(lo) : lo + "–" + hi);
            sb.setSpan(new android.text.style.RelativeSizeSpan(0.86f), st, sb.length(), E);
        }
        TextView t = Views.text(host, "", 12.5f, host.C_DIM, false);
        t.setText(sb);
        t.setMaxLines(1); // the whole line always shows: the text shrinks to fit
        if (Build.VERSION.SDK_INT >= 26) t.setAutoSizeTextTypeUniformWithConfiguration(8, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(4), 0, dp(4), 0);
        return t;
    }

    static boolean isSpread(String t) {
        return t.equals("allAdjacent") || t.equals("allAdjacentFoes");
    }
}
