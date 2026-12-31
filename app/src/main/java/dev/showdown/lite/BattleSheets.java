package dev.showdown.lite;

import static dev.showdown.lite.Views.dp;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** What a battle shows beside its controls: the damage tables after it ends, the open team sheets and the moves overlay. Part of MainActivity's battle screen. */
final class BattleSheets {
    private final MainActivity host;
    private final SharedPreferences prefs;

    BattleSheets(MainActivity host, SharedPreferences prefs) {
        this.host = host;
        this.prefs = prefs;
    }

    /** One row of the result screen: one or two buttons side by side. */
    /**
     * After a battle: what the moves of any Pokémon you brought would do to any of theirs that showed up, and
     * theirs to yours, with the field as it stood when the battle ended (weather, terrain, screens, Trick Room,
     * Tailwind) and everything learned about their sets on the way. A Pokémon that fainted is measured from
     * full HP ("2HKO"); one still standing from the HP it had left ("KO"). "Critical hits" recounts all of it
     * as critical hits.
     */
    void showEndCalcs() {
        Battle b = host.battle;
        JSONObject sd = b == null || b.request == null ? null : b.request.optJSONObject("side");
        JSONArray side = sd == null ? null : sd.optJSONArray("pokemon");
        if (side == null || !Dex.loaded()) return;
        String f = b.formatId();
        boolean champ = f.contains("champions"), random = f.contains("random");
        List<JSONObject> myReq = new ArrayList<>();
        List<Battle.Mon> myMons = new ArrayList<>(), foes = new ArrayList<>();
        List<String> myNames = new ArrayList<>(), foeNames = new ArrayList<>();
        int[] sel = {0, 0};
        boolean[] crit = {false}, open = {false};
        // The field, as it ended; every part of it can be changed in the sheet
        Calc.Field f0 = Calc.field(b, b.foe()), f1 = Calc.field(b, b.mine());
        String[] WX = {"", "sun", "rain", "sand", "snow"}, TR = {"", "electric", "grassy", "psychic", "misty"};
        String[] fld = {f0.weather, f0.terrain};
        // Trick Room; your Tailwind, Reflect, Light Screen; their Tailwind, Reflect, Light Screen
        boolean[] on = {f0.trickRoom, b.mine().conditions.contains("Tailwind"), f1.reflect || f1.veil, f1.lightScreen || f1.veil,
                b.foe().conditions.contains("Tailwind"), f0.reflect || f0.veil, f0.lightScreen || f0.veil, false, false}; // …and Helping Hand: yours, theirs
        // Stat changes per Pokémon (Atk, Def, Sp. Atk, Sp. Def, Speed): they start as the battle has them
        String[] BK = {"atk", "def", "spa", "spd", "spe"}, BN = {"Atk", "Def", "SpA", "SpD", "Spe"};
        java.util.Map<Battle.Mon, int[]> stages = new java.util.HashMap<>();
        boolean live = !b.ended;
        for (int i = 0; i < side.length(); i++) {
            JSONObject p = side.optJSONObject(i);
            if (p == null) continue;
            Battle.Mon me = b.mine().team.get(Battle.identName(p.optString("ident")));
            if (me == null) continue;
            myReq.add(p); myMons.add(me);
            myNames.add(sheetSpecies(me.species)[0] + sheetSpecies(me.species)[1]);
        }
        for (Battle.Mon m : b.foe().team.values()) {
            if (!m.seen || Dex.mon(m.species) == null) continue;
            if (!m.fainted && (foes.isEmpty() || foes.get(sel[1]).fainted)) sel[1] = foes.size();
            foes.add(m);
            foeNames.add(sheetSpecies(m.species)[0] + sheetSpecies(m.species)[1]);
        }
        if (myMons.isEmpty() || foes.isEmpty()) { host.notice("Nothing to calculate: no Pokémon were seen in this battle."); return; }
        for (int i = 0; i < myMons.size(); i++) if (!myMons.get(i).fainted) { sel[0] = i; break; }
        if (live) for (Battle.Mon m : b.foe().active) { int ix = m == null || m.fainted ? -1 : foes.indexOf(m); if (ix >= 0) { sel[1] = ix; break; } }
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            box.removeAllViews();
            box.addView(Emerald.label(host, "Your Pokémon"));
            box.addView(host.historyPages.chipRow(myNames, sel[0], ix -> { sel[0] = ix; draw[0].run(); }, 10, 6), Views.full(-2, 4));
            box.addView(Emerald.label(host, "Their Pokémon"), Views.full(-2, 10));
            box.addView(host.historyPages.chipRow(foeNames, sel[1], ix -> { sel[1] = ix; draw[0].run(); }, 10, 6), Views.full(-2, 4));
            box.addView(host.historyPages.chipRow(java.util.Arrays.asList("Normal hits", "Critical hits"), crit[0] ? 1 : 0, ix -> { crit[0] = ix == 1; draw[0].run(); }, 10, 6), Views.full(-2, 10));
            Battle.Mon me = myMons.get(sel[0]), fm = foes.get(sel[1]);
            for (Battle.Mon m : new Battle.Mon[]{me, fm}) if (!stages.containsKey(m)) {
                int[] st = new int[5];
                for (int i = 0; i < 5; i++) { Integer v = m.boosts.get(BK[i]); st[i] = v == null ? 0 : v; }
                stages.put(m, st);
            }
            // The field: one line saying what is active, opened to change any of it
            List<String> act = new ArrayList<>();
            if (!fld[0].isEmpty()) act.add(fld[0]);
            if (!fld[1].isEmpty()) act.add(fld[1] + " terrain");
            String[] ON = {"Trick Room", "your Tailwind", "your Reflect", "your Light Screen", "their Tailwind", "their Reflect", "their Light Screen", "your Helping Hand", "their Helping Hand"};
            for (int i = 0; i < on.length; i++) if (on[i]) act.add(ON[i]);
            for (int w = 0; w < 2; w++) { int[] st = stages.get(w == 0 ? me : fm); for (int i = 0; i < 5; i++) if (st[i] != 0) act.add((w == 0 ? "your " : "their ") + BN[i] + " " + (st[i] > 0 ? "+" : "−") + Math.abs(st[i])); }
            LinearLayout fr = Emerald.hrow(host);
            TextView ft = Views.text(host, "Field and effects: " + (act.isEmpty() ? "nothing active" : String.join(", ", act)), 13, Emerald.TTL, false);
            fr.addView(ft, new LinearLayout.LayoutParams(0, -2, 1));
            View chg = host.historyPages.chipRow(java.util.Collections.singletonList(open[0] ? "Done" : "Change"), -1, ix -> { open[0] = !open[0]; draw[0].run(); }, 10, 6);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, -2);
            cp.leftMargin = dp(8);
            fr.addView(chg, cp);
            box.addView(fr, Views.full(-2, 10));
            if (open[0]) {
                int wi = java.util.Arrays.asList(WX).indexOf(fld[0]), ti = java.util.Arrays.asList(TR).indexOf(fld[1]);
                // a second tap on the weather or terrain that is on turns it off
                box.addView(host.historyPages.chipRow(java.util.Arrays.asList("Sun", "Rain", "Sand", "Snow"), wi - 1, ix -> { fld[0] = ix == wi - 1 ? "" : WX[ix + 1]; draw[0].run(); }, 10, 6), Views.full(-2, 6));
                box.addView(host.historyPages.chipRow(java.util.Arrays.asList("Electric", "Grassy", "Psychic", "Misty"), ti - 1, ix -> { fld[1] = ix == ti - 1 ? "" : TR[ix + 1]; draw[0].run(); }, 10, 6), Views.full(-2, 6));
                String[][] rows = {{"Trick Room"}, {"Yours:", "Tailwind", "Reflect", "Light Screen"}, {":", "Helping Hand"},
                        {"Theirs:", "Tailwind", "Reflect", "Light Screen"}, {":", "Helping Hand"}};
                int[] first = {0, 1, 7, 4, 8};
                for (int r = 0; r < rows.length; r++) {
                    LinearLayout row = Emerald.hrow(host);
                    int k = first[r];
                    for (String name : rows[r]) {
                        if (name.endsWith(":")) { row.addView(Views.text(host, name.equals(":") ? "" : name, 13, Emerald.DIM, false), new LinearLayout.LayoutParams(dp(52), -2)); continue; }
                        int ix = k++;
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                        if (row.getChildCount() > 0 && ix != first[r]) lp.leftMargin = dp(6);
                        row.addView(host.historyPages.chipRow(java.util.Collections.singletonList(name), on[ix] ? 0 : -1, z -> { on[ix] = !on[ix]; draw[0].run(); }, 10, 6), lp);
                    }
                    box.addView(row, Views.full(-2, 6));
                }
                // Stat changes of the two Pokémon picked: five boxes of one width each, a tap raises, holding lowers
                for (int w = 0; w < 2; w++) {
                    int[] st = stages.get(w == 0 ? me : fm);
                    TextView cap = Emerald.dim(host, (w == 0 ? myNames.get(sel[0]) : foeNames.get(sel[1])) + "'s stat changes · tap raises, hold lowers", 12);
                    box.addView(cap, Views.full(-2, 10));
                    LinearLayout row = Emerald.hrow(host);
                    for (int i = 0; i < 5; i++) {
                        int ix = i;
                        boolean set = st[i] != 0;
                        int acc = Emerald.ACCENT == Emerald.WIN ? Emerald.VAL : Emerald.ACCENT;
                        TextView t = Views.text(host, BN[i] + " " + (st[i] > 0 ? "+" : st[i] < 0 ? "−" : "") + Math.abs(st[i]), 13, set ? (Emerald.dark ? 0xFF9DBDFF : acc) : Emerald.TTL, true);
                        t.setGravity(Gravity.CENTER);
                        t.setSingleLine();
                        GradientDrawable cg = Views.round(set ? (Emerald.dark ? 0xFF1E2C47 : 0xFFE3EAFB) : Emerald.BTN == Emerald.WIN ? Emerald.FIELD : Emerald.BTN, Views.R_ROUND);
                        if (set) cg.setStroke(dp(1), acc);
                        t.setBackground(cg);
                        t.setContentDescription(BN[i] + " stage " + st[i] + ". Tap to raise, hold to lower.");
                        t.setOnClickListener(v -> { if (st[ix] < 6) st[ix]++; draw[0].run(); });
                        t.setOnLongClickListener(v -> { if (st[ix] > -6) st[ix]--; draw[0].run(); return true; });
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(32), 1);
                        if (i > 0) lp.leftMargin = dp(5);
                        row.addView(t, lp);
                    }
                    box.addView(row, Views.full(-2, 4));
                }
            }
            Battle.Shown sh = b.foe().shownFor(fm.species);
            Calc.Poke mp = null, fp = null;
            try {
                mp = Calc.mine(me, myReq.get(sel[0]));
                b.recallSpeed(fm);
                fp = Calc.foe(fm, champ, random, sh);
            } catch (RuntimeException ignored) { }
            if (mp == null || fp == null) { box.addView(Emerald.dim(host, "No estimate for this pair.", 13), Views.full(-2, 10)); return; }
            for (int w = 0; w < 2; w++) {
                int[] st = stages.get(w == 0 ? me : fm);
                Calc.Poke pk = w == 0 ? mp : fp;
                for (int i = 0; i < 5; i++) if (st[i] == 0) pk.boosts.remove(BK[i]); else pk.boosts.put(BK[i], st[i]);
            }
            List<String> mine = new ArrayList<>(), theirs = new ArrayList<>(sh != null ? sh.moves : fm.used);
            JSONArray mv = myReq.get(sel[0]).optJSONArray("moves");
            if (mv != null) for (int i = 0; i < mv.length(); i++) mine.add(mv.optString(i));
            Calc.Field fl = Calc.field(b, b.foe()), flMe = Calc.field(b, b.mine());
            for (Calc.Field x : new Calc.Field[]{fl, flMe}) { x.weather = fld[0]; x.terrain = fld[1]; x.trickRoom = on[0]; x.veil = false; }
            fl.reflect = on[5]; fl.lightScreen = on[6];
            flMe.reflect = on[2]; flMe.lightScreen = on[3];
            fl.helpingHand = on[7]; flMe.helpingHand = on[8];
            endCalcRows(box, myNames.get(sel[0]) + " into " + foeNames.get(sel[1]), mine, mp, fp, fm, fl, crit[0], champ, live);
            endCalcRows(box, foeNames.get(sel[1]) + " into " + myNames.get(sel[0]), theirs, fp, mp, me, flMe, crit[0], champ, live);
            // Speed, on the same field
            boolean myTw = on[1], foeTw = on[4];
            int ms = Calc.speed(mp, fl, myTw, mp.stats[5]);
            int lo = Calc.speed(fp, fl, foeTw, fp.speMin), hi = Calc.speed(fp, fl, foeTw, fp.speMax);
            if (lo > hi) { int t = lo; lo = hi; hi = t; }
            String order = ms > hi ? (fl.trickRoom ? "theirs moves first" : "yours moves first") : ms < lo ? (fl.trickRoom ? "yours moves first" : "theirs moves first") : "the order is not certain";
            TextView spd = Views.text(host, "Speed " + ms + " against " + (lo == hi ? String.valueOf(lo) : lo + "–" + hi) + ": " + order + (fl.trickRoom ? " in Trick Room" : "") + ".", 13, Emerald.TTL, false);
            box.addView(spd, Views.full(-2, 12));
            TextView note = Views.text(host, live ? "Estimates. The field and stat changes start as they are now; nothing here changes the battle."
                    : "Estimates, as during the battle. The field and stat changes start as they were at the end.", 12, Emerald.DIM, false);
            box.addView(note, Views.full(-2, 6));
        };
        draw[0].run();
        int maxH = host.getResources().getDisplayMetrics().heightPixels * 66 / 100; // the Close button stays on screen
        ScrollView sv = new ScrollView(host) {
            @Override protected void onMeasure(int w, int h) { super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST)); }
        };
        sv.addView(box);
        new Sheet(host).setTitle("Damage calcs").setView(sv).setNegativeButton("Close", null).show();
    }

    /** One direction of the calcs after a battle: a heading with the target's HP, then a row per move. */
    void endCalcRows(LinearLayout box, String title, List<String> moves, Calc.Poke atk, Calc.Poke def, Battle.Mon target, Calc.Field fl, boolean crit, boolean champ, boolean live) {
        boolean down = target.fainted || target.hp <= 0;
        int left = Math.max(1, Math.round(target.frac() * 100));
        TextView h = Views.text(host, title, 14, Emerald.TTL, true);
        h.setSingleLine(); h.setEllipsize(TextUtils.TruncateAt.END);
        box.addView(h, Views.full(-2, 14));
        box.addView(Emerald.dim(host, down ? "The target fainted, so hits are counted from full HP" : live ? "The target has " + left + "% HP" : "The target ended with " + left + "% HP", 12), Views.full(-2, 1));
        if (moves.isEmpty()) { box.addView(Emerald.dim(host, "No move seen", 13), Views.full(-2, 4)); return; }
        fl.crit = crit;
        for (String raw : moves) {
            String id = Login.toId(raw);
            Dex.Move dm = Dex.move(id, champ);
            String val = "–", tail = "";
            if (dm != null && dm.cat != '-') try {
                fl.spread = fl.doubles && ("allAdjacentFoes".equals(dm.target) || "allAdjacent".equals(dm.target));
                Calc.Result r = Calc.damage(atk, def, id, fl);
                if (r != null) { val = r.pct(); tail = r.immune ? "" : down ? r.hitsToKo() : r.ko(target.frac()); }
            } catch (RuntimeException ignored) { }
            LinearLayout row = new LinearLayout(host);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView t = Views.text(host, sheetName(raw, 2), 13, 0xFFFFFFFF, true);
            t.setSingleLine(); t.setEllipsize(TextUtils.TruncateAt.END);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setPadding(dp(8), 0, dp(6), 0);
            t.setBackground(Views.round(dm == null || dm.type == null || dm.type.isEmpty() ? host.C_BTN : Views.darken(Dex.typeColor(dm.type), 0.78f), 6));
            row.addView(t, new LinearLayout.LayoutParams(0, dp(26), 1.2f));
            boolean none = val.equals("–") || val.equals("immune");
            TextView v = Views.text(host, val, 13, none ? Emerald.DIM : Emerald.TTL, !none);
            v.setSingleLine(); v.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(0, dp(26), 0.9f);
            vp.leftMargin = dp(6);
            row.addView(v, vp);
            boolean ko = tail.equals("KO") || tail.equals("OHKO");
            TextView k = Views.text(host, tail, 13, ko ? Emerald.ERR : Emerald.TTL, ko);
            k.setSingleLine(); k.setEllipsize(TextUtils.TruncateAt.END);
            k.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(k, new LinearLayout.LayoutParams(0, dp(26), 0.9f));
            box.addView(row, Views.full(-2, 4));
        }
    }

    void endRow(View a, View b, int heightDp) {
        if (a == null && b == null) return;
        LinearLayout row = new LinearLayout(host);
        if (a != null) row.addView(a, Views.weight(1));
        if (b != null) {
            LinearLayout.LayoutParams bp = Views.weight(1);
            if (a != null) bp.leftMargin = dp(8);
            row.addView(b, bp);
        }
        host.controls.addView(row, Views.full(heightDp, 6));
    }

    /** A move's effectiveness against these types, with the moves that break the type chart (Freeze-Dry, Flying Press). */
    static float moveEff(String moveId, String type, String[] types) {
        float e = Dex.effectiveness(type, types);
        if (types == null || moveId == null) return e;
        String id = Login.toId(moveId);
        if (id.equals("freezedry")) { for (String t : types) if ("Water".equals(t)) e *= 4; }
        else if (id.equals("flyingpress")) e *= Dex.effectiveness("Flying", types);
        return e;
    }

    /** A side's open team sheet: a row per Pokémon with its item, ability and moves, all on show at once. Null when none was shown. */
    LinearLayout sheetList(Battle.Side sd, boolean inSheet) {
        if (sd.sheet.isEmpty()) return null;
        int ink = inSheet ? Emerald.TTL : MainActivity.C_TEXT, dim = inSheet ? Emerald.DIM : host.C_DIM; // a bottom sheet follows the theme; the battle screen is always dark
        LinearLayout col = new LinearLayout(host);
        col.setOrientation(LinearLayout.VERTICAL);
        for (Battle.Shown m : sd.sheet) {
            LinearLayout row = new LinearLayout(host);
            row.setGravity(Gravity.CENTER_VERTICAL);
            ImageView iv = new ImageView(host);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            Icons.load(iv, m.species);
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(40), dp(34));
            ip.rightMargin = dp(8);
            row.addView(iv, ip);
            LinearLayout tx = new LinearLayout(host);
            tx.setOrientation(LinearLayout.VERTICAL);
            SpannableStringBuilder l1 = new SpannableStringBuilder(m.species);
            l1.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, l1.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            String item = sheetName(m.item, 0), abil = sheetName(m.ability, 1);
            int s0 = l1.length();
            l1.append("  ").append(item.isEmpty() ? "No item" : item).append(abil.isEmpty() ? "" : "  ·  " + abil);
            l1.setSpan(new android.text.style.ForegroundColorSpan(dim), s0, l1.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            TextView t1 = Views.text(host, "", 13.5f, ink, false);
            t1.setText(l1);
            tx.addView(t1); // wraps: nothing on a sheet is cut off
            List<String> mv = new ArrayList<>();
            for (String x : m.moves) mv.add(sheetName(x, 2));
            TextView t2 = Views.text(host, String.join("  ·  ", mv), 12.5f, ink, false);
            tx.addView(t2, Views.full(-1, 1));
            row.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
            col.addView(row, Views.full(-1, col.getChildCount() == 0 ? 0 : 7));
        }
        return col;
    }

    /** A sheet's squashed name ("FocusSash") as it is written: looked up, else split at its capitals. kind: 0 item, 1 ability, 2 move. */
    static String sheetName(String raw, int kind) {
        if (raw == null || raw.isEmpty()) return "";
        String id = Login.toId(raw);
        String n = kind == 0 ? Dex.itemName(id) : kind == 1 ? Dex.abilityName(id) : Dex.moveName(id);
        return n != null && !n.equals(id) && !n.equals(raw) ? n : raw.replaceAll("(?<=[a-z])(?=[A-Z])", " ");
    }

    /**
     * ⋮ → Show their moves: over the field, what each move of the opposing Pokémon on the field would do to
     * each of yours there, before it is used. With an open team sheet all four moves are known, and the item,
     * ability and alignment are the real ones; without one, only the moves already used. Estimates, as on
     * your own moves: how the other side's stat points are spent is the ladder's usual way. A tap hides it.
     */
    void renderMovesOverlay(boolean on) {
        Battle b = host.battle;
        if (!on || b == null || !Dex.loaded()) {
            if (host.movesOver.getVisibility() != View.GONE) { host.movesOver.setVisibility(View.GONE); host.movesKey = ""; }
            return;
        }
        String f = b.formatId();
        boolean champ = f.contains("champions"), random = f.contains("random");
        // Your Pokémon on the field, from the request (exact stats); null where one has fainted
        List<Calc.Poke> mine = new ArrayList<>();
        List<String> myNames = new ArrayList<>();
        JSONArray side = b.request.optJSONObject("side") == null ? null : b.request.optJSONObject("side").optJSONArray("pokemon");
        if (side != null) for (int i = 0; i < side.length() && mine.size() < b.activeCount; i++) {
            JSONObject p = side.optJSONObject(i);
            if (p == null || !p.optBoolean("active") || p.optString("condition").endsWith(" fnt")) continue;
            try {
                Battle.Mon me = b.mine().mon(Battle.identName(p.optString("ident")));
                mine.add(Calc.mine(me, p));
                myNames.add(sheetSpecies(me.species)[0] + sheetSpecies(me.species)[1]);
            } catch (RuntimeException ignored) { }
        }
        // What to show, as text first: the overlay is only rebuilt when that changes
        List<String[]> rows = new ArrayList<>(); // {kind, a, b, c…}: "h" foe name; "m" move, type, value per Pokémon of yours; "n" a note
        for (int j = 0; j < b.activeCount; j++) {
            Battle.Mon m = b.foe().active[j];
            if (m == null || m.fainted) continue;
            Battle.Shown sh = b.foe().shownFor(m.species);
            Calc.Poke fp;
            b.recallSpeed(m);
            try { fp = Calc.foe(m, champ, random, sh); } catch (RuntimeException e) { fp = null; }
            rows.add(new String[]{"h", m.species});
            List<String> moves = new ArrayList<>(sh != null ? sh.moves : m.used);
            if (moves.isEmpty()) { rows.add(new String[]{"n", "No move seen yet"}); continue; }
            for (String raw : moves) {
                String id = Login.toId(raw);
                Dex.Move dm = Dex.move(id, champ);
                String[] row = new String[3 + mine.size()];
                row[0] = "m";
                row[1] = sheetName(raw, 2);
                row[2] = dm == null ? "" : dm.type;
                for (int k = 0; k < mine.size(); k++) {
                    String val = "–";
                    if (fp != null && dm != null && dm.cat != '-') try {
                        Calc.Field fl = Calc.field(b, b.mine());
                        int partner = 0;
                        for (int x = 0; x < b.activeCount; x++) { Battle.Mon o = b.foe().active[x]; if (x != j && o != null && !o.fainted) partner++; }
                        int hit = "allAdjacentFoes".equals(dm.target) ? mine.size() : "allAdjacent".equals(dm.target) ? mine.size() + partner : 1;
                        fl.spread = fl.doubles && hit > 1;
                        Calc.Result r = Calc.damage(fp, mine.get(k), id, fl);
                        if (r != null) { String ko = r.ko(mine.get(k).hpFrac); val = r.pct() + (ko.isEmpty() ? "" : " " + ko); }
                    } catch (RuntimeException ignored) { }
                    row[3 + k] = val;
                }
                // what it can't do this turn: a Choice lock, a spent Fake Out, Protect after Protect
                String lk = b.lockedInto(m), cant = lk != null && !Login.toId(lk).equals(id) ? "locked" : Battle.firstTurnOnly(id) && m.acted ? "spent"
                        : Battle.stallMove(id) ? b.protectOdds(m) : null;
                if (cant != null) for (int k = 0; k < mine.size(); k++) row[3 + k] = cant;
                rows.add(row);
            }
        }
        StringBuilder kb = new StringBuilder(b.room).append('|').append(host.fieldWrap.getWidth()).append('|').append(String.join(",", myNames));
        for (String[] r : rows) kb.append('|').append(String.join(",", r));
        String key = kb.toString();
        host.movesOver.setVisibility(View.VISIBLE);
        if (key.equals(host.movesKey)) return;
        host.movesKey = key;
        host.movesOver.removeAllViews();
        for (String[] r : rows) {
            LinearLayout row = new LinearLayout(host);
            row.setGravity(Gravity.CENTER_VERTICAL);
            boolean head = r[0].equals("h");
            if (head) {
                LinearLayout nm = new LinearLayout(host);
                nm.setGravity(Gravity.CENTER_VERTICAL);
                ImageView iv = new ImageView(host);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                Icons.load(iv, r[1]);
                LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(20), dp(16));
                ip.rightMargin = dp(3);
                nm.addView(iv, ip);
                TextView t = Views.text(host, sheetSpecies(r[1])[0] + sheetSpecies(r[1])[1], 12, MainActivity.C_TEXT, true);
                t.setSingleLine(true);
                t.setEllipsize(TextUtils.TruncateAt.END);
                nm.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
                row.addView(nm, new LinearLayout.LayoutParams(0, dp(17), 1.3f));
                for (String n : myNames) {
                    TextView t2 = Views.text(host, n, 10.5f, 0xFFAAB2BD, false);
                    t2.setSingleLine(true);
                    t2.setEllipsize(TextUtils.TruncateAt.END);
                    t2.setGravity(Gravity.CENTER);
                    LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(0, dp(17), 1);
                    hp.leftMargin = dp(4);
                    row.addView(t2, hp);
                }
            } else if (r[0].equals("n")) {
                row.addView(Views.text(host, r[1], 11, 0xFFAAB2BD, false), new LinearLayout.LayoutParams(-1, dp(17)));
            } else {
                TextView t = Views.text(host, r[1], 10.5f, 0xFFFFFFFF, true);
                t.setSingleLine(true);
                t.setEllipsize(TextUtils.TruncateAt.END);
                t.setGravity(Gravity.CENTER_VERTICAL);
                t.setPadding(dp(6), 0, dp(4), 0);
                t.setBackground(Views.round(r[2].isEmpty() ? host.C_BTN : Views.darken(Dex.typeColor(r[2]), 0.78f), 5));
                row.addView(t, new LinearLayout.LayoutParams(0, dp(17), 1.3f));
                for (int k = 3; k < r.length; k++) {
                    boolean ko = r[k].endsWith("KO"), none = r[k].equals("–") || r[k].equals("immune");
                    TextView v = Views.text(host, r[k], 11, ko ? 0xFFFF8F8F : none ? 0xFFAAB2BD : MainActivity.C_TEXT, !none);
                    v.setSingleLine(true);
                    v.setGravity(Gravity.CENTER);
                    v.setBackground(Views.round(0x59000000, 5));
                    LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(0, dp(17), 1);
                    vp.leftMargin = dp(4);
                    row.addView(v, vp);
                }
            }
            host.movesOver.addView(row, Views.full(-2, host.movesOver.getChildCount() == 0 ? 0 : head ? 5 : 2));
        }
    }

    /**
     * Team preview: the other side's open team sheet over the field, two columns of three, so your own picks
     * stay on screen. Each Pokémon: its name and types, then item · ability · alignment, then its four moves
     * in boxes of their type's colour, two to a row and all the same width. Nothing wraps: what doesn't fit is
     * cut with "…" (see sheetCut). A tap hides the sheet to show the field (a "Team sheet" pill brings it
     * back); holding a Pokémon shows everything about it in full.
     */
    void renderSheetOverlay(Battle.Side foe) {
        boolean has = foe != null && !foe.sheet.isEmpty();
        if (host.battle != null && !host.battle.room.equals(host.sheetRoom)) { host.sheetRoom = host.battle.room; host.sheetHidden = false; }
        int w = host.fieldWrap.getWidth() > 0 ? host.fieldWrap.getWidth() : host.getResources().getDisplayMetrics().widthPixels;
        String key = !has ? "" : host.battle.room + "/" + foe.sheet.size() + "/" + host.sheetHidden + "/" + w + "/" + Dex.loaded();
        if (key.equals(host.sheetKey)) return;
        host.sheetKey = key;
        host.sheetOver.removeAllViews();
        host.sheetOver.setVisibility(has && !host.sheetHidden ? View.VISIBLE : View.GONE);
        host.sheetPill.setVisibility(has && host.sheetHidden ? View.VISIBLE : View.GONE);
        if (!has || host.sheetHidden) return;
        host.sheetOver.setBackgroundColor(0xB30F1115); // 70% dark: the field shows through
        host.sheetOver.setPadding(dp(8), dp(7), dp(8), dp(8));
        View.OnClickListener hide = v -> { host.sheetHidden = true; host.refresh(); };
        host.sheetOver.setOnClickListener(hide);
        int cellW = (w - dp(16) - dp(10)) / 2;
        boolean champ = host.battle.formatId().contains("champions");
        for (int i = 0; i < foe.sheet.size(); i += 2) {
            LinearLayout row = new LinearLayout(host);
            for (int k = i; k < i + 2; k++) {
                View cell = k < foe.sheet.size() ? sheetCell(foe.sheet.get(k), cellW, champ, hide) : new View(host);
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(cellW, -2);
                if (k > i) cp.leftMargin = dp(10);
                row.addView(cell, cp);
            }
            host.sheetOver.addView(row, Views.full(-2, i == 0 ? 0 : 7));
        }
    }

    View sheetCell(Battle.Shown m, int cellW, boolean champ, View.OnClickListener hide) {
        LinearLayout cell = new LinearLayout(host);
        cell.setOrientation(LinearLayout.VERTICAL);
        // Line 1: icon, name, type labels. The labels are never cut; the name gives way.
        LinearLayout l1 = new LinearLayout(host);
        l1.setGravity(Gravity.CENTER_VERTICAL);
        ImageView iv = new ImageView(host);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Icons.load(iv, m.species);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(20), dp(17));
        ip.rightMargin = dp(3);
        l1.addView(iv, ip);
        String[] name = sheetSpecies(m.species);
        TextView nm = Views.text(host, "", 12, MainActivity.C_TEXT, true);
        nm.setSingleLine(true);
        l1.addView(nm, new LinearLayout.LayoutParams(-2, -2));
        float used = dp(23);
        Dex.Species sp = Dex.species(m.species);
        if (sp != null && sp.types != null) for (String t : sp.types) {
            TextView tl = Views.text(host, t, 9.5f, 0xFFFFFFFF, true);
            tl.setSingleLine(true);
            tl.setPadding(dp(4), 0, dp(4), 0);
            tl.setBackground(Views.round(Views.darken(Dex.typeColor(t), 0.78f), Views.R_TAG));
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
            tp.leftMargin = dp(3);
            l1.addView(tl, tp);
            used += tl.getPaint().measureText(t) + dp(11);
        }
        nm.setText(sheetCut(name[0], name[1], nm.getPaint(), cellW - used - dp(1)));
        cell.addView(l1);
        // Line 2: item · ability · alignment. The alignment is whole; the item and ability share what is left.
        TextView l2 = Views.text(host, "", 11, 0xFFAAB2BD, false);
        l2.setSingleLine(true);
        android.text.TextPaint p2 = l2.getPaint();
        String item = sheetName(m.item, 0), abil = sheetName(m.ability, 1), sep = " · ";
        if (item.isEmpty()) item = "No item";
        java.util.regex.Matcher im = java.util.regex.Pattern.compile("^(.*)( [A-Z])$").matcher(item); // a Mega Stone's letter is kept
        String ih = im.matches() ? im.group(1) : item, it = im.matches() ? im.group(2) : "";
        float avail = cellW - p2.measureText(sep) - (m.nature.isEmpty() ? 0 : p2.measureText(sep + m.nature));
        float iw = p2.measureText(item), aw = p2.measureText(abil);
        if (iw + aw > avail) {
            float ia = avail * iw / (iw + aw);
            item = sheetCut(ih, it, p2, ia);
            abil = sheetCut(abil, "", p2, avail - p2.measureText(item));
        }
        l2.setText(item + sep + abil + (m.nature.isEmpty() ? "" : sep + m.nature));
        cell.addView(l2);
        // Moves: two rows of two boxes, all the same width, in the colour of the move's type.
        for (int r = 0; r < 2; r++) {
            LinearLayout mr = new LinearLayout(host);
            for (int c = 0; c < 2; c++) {
                int ix = r * 2 + c;
                TextView mb = Views.text(host, "", 9.5f, 0xFFFFFFFF, true);
                mb.setSingleLine(true);
                mb.setEllipsize(TextUtils.TruncateAt.END);
                mb.setGravity(Gravity.CENTER);
                mb.setPadding(dp(2), 0, dp(2), 0);
                if (ix < m.moves.size()) {
                    String raw = m.moves.get(ix);
                    Dex.Move mv = Dex.move(Login.toId(raw), champ);
                    mb.setText(sheetName(raw, 2));
                    mb.setBackground(Views.round(mv == null ? host.C_BTN : Views.darken(Dex.typeColor(mv.type), 0.78f), 5));
                } else mb.setVisibility(View.INVISIBLE);
                LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, dp(17), 1);
                if (c > 0) bp.leftMargin = dp(3);
                mr.addView(mb, bp);
            }
            cell.addView(mr, Views.full(-2, 3));
        }
        cell.setOnClickListener(hide);
        cell.setOnLongClickListener(v -> { // everything in full, for whatever was cut
            List<String> mv = new ArrayList<>();
            for (String x : m.moves) mv.add(sheetName(x, 2));
            String types = sp == null || sp.types == null ? "" : String.join(" / ", sp.types);
            String it0 = sheetName(m.item, 0);
            new Sheet(host).setTitle(m.species + (types.isEmpty() ? "" : "  ·  " + types))
                    .setMessage("Item: " + (it0.isEmpty() ? "none" : it0) + "\nAbility: " + sheetName(m.ability, 1)
                            + (m.nature.isEmpty() ? "" : "\nStat alignment: " + m.nature) + "\n\n" + String.join("\n", mv))
                    .setPositiveButton("Close", null).show();
            return true;
        });
        return cell;
    }

    /**
     * Forms that are only looks: the same types, stats, abilities and moves as the plain Pokémon in the
     * Champions data (every Pokémon with more than one form was compared). Squawkabilly-White and -Yellow are
     * not here: they are the same as each other but not as the plain one (Sheer Force in place of Guts).
     */
    static final java.util.Set<String> LOOKS_ONLY = new java.util.HashSet<>(java.util.Arrays.asList(
            "Squawkabilly-Blue", "Tatsugiri-Droopy", "Tatsugiri-Stretchy"));

    /**
     * A Pokémon's name for the sheet as {what may be cut, what is kept}. A form or gender that matters in
     * battle (Lycanroc-Dusk, Basculegion-F) is kept whole when the name is cut. A form that is only looks
     * is left out altogether.
     */
    static String[] sheetSpecies(String species) {
        int i = species.lastIndexOf('-');
        if (i <= 0) return new String[]{species, ""};
        if (LOOKS_ONLY.contains(species)) return new String[]{species.substring(0, i), ""};
        return new String[]{species.substring(0, i), species.substring(i)};
    }

    /** head + tail if it fits in avail pixels; otherwise head is cut with "…" and tail (a form, a Mega Stone's letter) stays whole. */
    static String sheetCut(String head, String tail, android.text.TextPaint p, float avail) {
        if (p.measureText(head + tail) <= avail) return head + tail;
        return TextUtils.ellipsize(head, p, Math.max(0, avail - p.measureText(tail)), TextUtils.TruncateAt.END) + tail;
    }
}
