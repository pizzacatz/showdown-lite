package dev.showdown.lite;

import static dev.showdown.lite.Views.dp;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * One Pokémon's set, edited with controls instead of text, laid out like VGC Dex's (ChampsDex) build
 * editor: held item, ability chips, Stat Alignment (raise / lower), a slider per stat with Min and Max,
 * and the moves from its learnset. Every change is written straight back into the team's Showdown text.
 *
 * Stats are Champions Stat Points (0–32 each, 66 in all; Showdown's champions formats read the EVs line
 * as Stat Points) or classic EVs (0–252, 510 in all), whichever the team uses. The final stat is shown
 * beside each slider: green with ▲ for the stat the alignment raises, red with ▼ for the one it lowers.
 */
final class SetEditor {
    interface Host {
        Context ctx();
        List<Team.Set> team();
        void commit(List<Team.Set> team);
        boolean statPoints();
        void addWin(View v, int topMarginDp);
        TextView winButton(String label, View.OnClickListener l);
        void rebuild();
        void done();
    }

    static final String[] TYPES = {"Normal", "Fire", "Water", "Electric", "Grass", "Ice", "Fighting", "Poison", "Ground",
            "Flying", "Psychic", "Bug", "Rock", "Ghost", "Dragon", "Dark", "Steel", "Fairy", "Stellar"};

    private final Host h;
    private final Context c;
    private final int index;
    private List<Team.Set> team;
    private Team.Set set;
    private boolean sp;
    private final TextView[] finals = new TextView[6], points = new TextView[6];
    private final SeekBar[] bars = new SeekBar[6];
    private TextView remaining;
    /** A half-chosen alignment (only raise or only lower picked), kept until the other side is picked. */
    private int pUp = -1, pDown = -1;

    private int[] shownAlignment() {
        int[] n = Team.natureStats(set.nature);
        return pUp >= 0 ? new int[]{pUp, pDown} : new int[]{n[0], n[1]};
    }

    SetEditor(Host h, int index) {
        this.h = h;
        this.c = h.ctx();
        this.index = index;
    }

    /** The page title: the Pokémon being edited. */
    String title() {
        List<Team.Set> t = h.team();
        if (index < 0 || index >= t.size()) return "Edit Pokémon";
        Team.Set s = t.get(index);
        return s.name.isEmpty() || s.name.equals(s.species) ? s.species : s.name;
    }

    static int up() { return Emerald.dark ? 0xFF4CD07D : 0xFF1E8A3C; }
    static int down() { return Emerald.dark ? 0xFFFF6B60 : 0xFFC62828; }

    void build() {
        team = h.team();
        sp = h.statPoints();
        if (index < 0 || index >= team.size()) { h.done(); return; }
        set = team.get(index);
        Dex.Mon mon = Dex.mon(set.species);
        if (set.ability.isEmpty() && mon != null && mon.abilities.length > 0) { set.ability = mon.abilities[0]; save(); }
        header(mon);
        details(mon);
        stats(mon);
        moves(mon);
        more();
        // No Done button: every change is already in the team, and the back arrow returns to it.
        if (h.team().size() < 6) h.addWin(h.winButton("Duplicate (add a copy to the team)", v -> {
            List<Team.Set> t = h.team();
            if (index >= t.size() || t.size() >= 6) return;
            List<Team.Set> copy = Team.parse(Team.export(java.util.Collections.singletonList(t.get(index))));
            if (copy.isEmpty()) return;
            t.add(index + 1, copy.get(0));
            h.commit(t);
            h.done();
        }), 12);
        android.widget.TextView rm = h.winButton("Remove from team", v -> {
            String who = set.name.isEmpty() ? set.species : set.name;
            new Sheet(h.ctx())
                    .setMessage("Remove " + who + " from the team?")
                    .setPositiveButton("Remove", (d, x) -> {
                        List<Team.Set> t = h.team();
                        if (index < t.size()) t.remove(index);
                        h.commit(t);
                        h.done();
                    })
                    .setNegativeButton("Cancel", null).show();
        });
        rm.setTextColor(Emerald.ERR);
        h.addWin(rm, 12);
    }

    private void save() { h.commit(team); }

    /** Whether the "More" section (nickname, level, gender, shiny) is open; kept while the app runs. */
    private static boolean moreOpen;

    /** Nickname, level, gender and shiny: rarely changed, so folded away under one row at the bottom. */
    private void more() {
        LinearLayout w = Emerald.win(c);
        LinearLayout head = Emerald.hrow(c);
        head.addView(Emerald.label(c, "More"), new LinearLayout.LayoutParams(0, -2, 1));
        String sum = (set.name.isEmpty() ? "" : set.name + " · ") + (sp ? "Level 50" : "Level " + shownLevel())
                + (set.gender.isEmpty() ? "" : " · " + (set.gender.equals("M") ? "Male" : "Female")) + (set.shiny ? " · Shiny" : "");
        TextView st = Emerald.dim(c, moreOpen ? "" : sum, 13);
        st.setSingleLine();
        st.setEllipsize(android.text.TextUtils.TruncateAt.END);
        head.addView(st);
        head.addView(Views.text(c, moreOpen ? "  ▴" : "  ▾", 13, Emerald.DIM, false));
        head.setMinimumHeight(dp(32));
        head.setClickable(true);
        head.setContentDescription(moreOpen ? "More, hide" : "More: " + sum + ", show");
        head.setOnClickListener(v -> { moreOpen = !moreOpen; h.rebuild(); });
        w.addView(head);
        if (moreOpen) {
            w.addView(moreRow("Nickname", set.name.isEmpty() ? "None" : set.name, v -> askText("Nickname", set.name, false, t -> set.name = t.equals(set.species) ? "" : t)), Views.full(46, 6));
            if (!sp) w.addView(moreRow("Level", String.valueOf(shownLevel()), v -> askText("Level (1 to 100)", String.valueOf(shownLevel()), true, t -> {
                int n = 0;
                try { n = Integer.parseInt(t); } catch (NumberFormatException ignored) { }
                set.level = n < 1 || n >= 100 ? 0 : n; // 0 = the default, level 100
            })), Views.full(46, 6));
            w.addView(moreRow("Gender", set.gender.isEmpty() ? "Random" : set.gender.equals("M") ? "Male" : "Female", v -> {
                List<Picker.Entry> g = new ArrayList<>();
                g.add(new Picker.Entry("R", "Random", null));
                g.add(new Picker.Entry("M", "Male", null));
                g.add(new Picker.Entry("F", "Female", null));
                Picker.mark = set.gender.isEmpty() ? "R" : set.gender;
                Picker.show(c, "Gender", g, false, id -> { set.gender = id.equals("R") ? "" : id; save(); h.rebuild(); });
            }), Views.full(46, 6));
            w.addView(moreRow("Shiny", set.shiny ? "Yes" : "No", v -> { set.shiny = !set.shiny; save(); h.rebuild(); }), Views.full(46, 6));
        }
        h.addWin(w, 12);
    }

    private int shownLevel() { return set.level > 0 ? set.level : 100; }

    private View moreRow(String label, String value, View.OnClickListener l) {
        LinearLayout r = Emerald.hrow(c);
        r.setBackground(Emerald.field());
        r.setPadding(dp(12), 0, dp(10), 0);
        r.addView(Views.text(c, label, 14.5f, Emerald.TTL, false), new LinearLayout.LayoutParams(0, -2, 1));
        TextView v = Views.text(c, value, 14.5f, Emerald.DIM, false);
        v.setSingleLine();
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        r.addView(v);
        r.addView(Views.text(c, "  ›", 18, Emerald.DIM, false));
        r.setClickable(true);
        r.setOnClickListener(l);
        return r;
    }

    private void askText(String title, String value, boolean number, java.util.function.Consumer<String> set2) {
        android.widget.EditText f = new android.widget.EditText(c);
        f.setText(value);
        f.setSelectAllOnFocus(true);
        f.setSingleLine();
        f.setTextColor(Emerald.TTL);
        f.setTextSize(16);
        f.setBackground(Emerald.field());
        f.setPadding(dp(12), dp(10), dp(12), dp(10));
        f.setInputType(number ? android.text.InputType.TYPE_CLASS_NUMBER : android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        new Sheet(c).setTitle(title).setView(f)
                .setPositiveButton("Set", (d, x) -> { set2.accept(f.getText().toString().trim()); save(); h.rebuild(); })
                .setNegativeButton("Cancel", null).show();
    }

    // ---- species ----
    private void header(Dex.Mon mon) {
        LinearLayout w = Emerald.hrow(c);
        w.setBackground(Emerald.button(Emerald.WIN));
        w.setPadding(dp(10), dp(8), dp(16), dp(8));
        ImageView icon = new ImageView(c);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Icons.load(icon, set.species);
        w.addView(icon, new LinearLayout.LayoutParams(dp(64), dp(56)));
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        String nick = set.name.isEmpty() || set.name.equals(set.species) ? "" : set.name + " · ";
        if (!nick.isEmpty()) col.addView(Emerald.title(c, set.species, 16));
        col.addView(typeChips(set.species), Views.full(-1, nick.isEmpty() ? 0 : 4));
        if (mon != null) {
            int bst = 0;
            for (int b : mon.base) bst += b;
            col.addView(Emerald.dim(c, "Base stat total " + bst, 12.5f), Views.full(-1, 4));
        }
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1);
        cp.leftMargin = dp(8);
        w.addView(col, cp);
        w.addView(Emerald.value(c, "Replace", 15));
        w.setClickable(true);
        w.setOnClickListener(v -> pickSpecies(c, sp, name -> {
            newPokemon(set, name, sp, team);
            save();
            h.rebuild();
        }));
        h.addWin(w, 12);
        if (mon == null && Dex.loaded()) {
            TextView t = Emerald.dim(c, "Not in the app's Pokédex: stats and learnset unknown.", 13);
            h.addWin(t, 6);
        }
    }

    View typeChips(String species) {
        LinearLayout r = Emerald.hrow(c);
        Dex.Species s = Dex.species(species);
        if (s == null) return r;
        for (String t : s.types) {
            TextView chip = Views.text(c, t.toUpperCase(), 11, 0xFFFFFFFF, true);
            chip.setPadding(dp(8), dp(2), dp(8), dp(2));
            chip.setBackground(Views.round(Views.darken(Dex.typeColor(t), 0.8f), 4));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
            p.rightMargin = dp(6);
            r.addView(chip, p);
        }
        return r;
    }

    /**
     * A Pokémon that's new to the team (added, or swapped in with Change): its most used set on Showdown's
     * ladder (usage.tsv: Champions VGC for Stat Points teams, main-series VGC for EV teams). The item is the
     * most used one no teammate holds (Item Clause). Without usage data: its first ability and no moves it
     * can't learn.
     */
    static void newPokemon(Team.Set s, String name, boolean sp, List<Team.Set> team) {
        s.name = "";
        s.species = name;
        s.extra.clear();
        Dex.Mon m = Dex.mon(name);
        Dex.Usage u = Dex.usage(name, sp);
        List<String> learn = m == null ? new ArrayList<>() : m.moves(sp);
        if (u == null) {
            if (m != null) s.ability = m.abilities.length > 0 ? m.abilities[0] : "";
            if (!learn.isEmpty()) s.moves.removeIf(mv -> !learn.contains(Login.toId(mv)));
            return;
        }
        s.ability = u.ability;
        if (m != null) {
            boolean ok = false;
            for (String a : m.abilities) if (a.equalsIgnoreCase(u.ability)) ok = true;
            if (!ok) s.ability = m.abilities.length > 0 ? m.abilities[0] : "";
        }
        // Item: the most used set's, else the next most used, skipping ones a teammate holds.
        List<String> held = new ArrayList<>();
        for (Team.Set t : team) if (t != s && !t.item.isEmpty()) held.add(Login.toId(t.item));
        List<String> cands = new ArrayList<>();
        if (!u.item.isEmpty()) cands.add(u.item);
        cands.addAll(u.items.keySet());
        s.item = "";
        String baseId = baseId(name);
        for (String id : cands) {
            if (held.contains(id)) continue;
            String mega = Dex.megaStoneFor(id);
            if (mega != null && !(("," + mega + ",").contains("," + baseId + ","))) continue;
            s.item = Dex.itemName(id);
            break;
        }
        s.moves.clear();
        for (String mv : u.moves) if (learn.isEmpty() || learn.contains(mv)) s.moves.add(Dex.moveName(mv));
        s.nature = u.nature;
        s.evs = u.spread.clone();
        if (u.champions != sp) {
            List<Team.Set> one = new ArrayList<>();
            one.add(s);
            Team.convert(one, sp);
        }
        s.tera = sp ? "" : u.tera;
        if (!sp && s.level == 0) s.level = 50;
    }

    /** "Charizard-Mega-Y" -> "charizard"; other species -> their id. */
    static String baseId(String species) {
        String low = species.toLowerCase(java.util.Locale.ROOT);
        int mg = low.indexOf("-mega");
        if (mg < 0) mg = low.indexOf("-primal");
        return Login.toId(mg > 0 ? species.substring(0, mg) : species);
    }

    static void pickSpecies(Context c, boolean champions, java.util.function.Consumer<String> done) {
        List<Picker.Entry> list = new ArrayList<>();
        boolean anyUse = false;
        for (Dex.Mon m : Dex.mons()) {
            if (champions && !m.champ) continue;
            if (m.name.contains("-Mega") || m.name.contains("-Primal")) continue; // chosen by holding the stone
            if (m.battleOnly) continue; // Aegislash-Blade: a form it takes in battle, not one a team lists
            Dex.Species s = Dex.species(m.id);
            int bst = 0;
            for (int b : m.base) bst += b;
            Picker.Entry e = new Picker.Entry(m.name, m.name,
                    (s == null ? "" : String.join(" / ", s.types) + " · ") + "BST " + bst);
            e.icon = m.name;
            e.search = String.join(" ", m.abilities) + (s == null ? "" : " " + String.join(" ", s.types));
            e.power = bst;
            Dex.Usage u = Dex.usage(m.name, champions);
            if (u != null && u.share > 0) {
                e.pct = u.share; // per thousand teams: finer than a percent, for the order
                anyUse = true;
                int pc = Math.round(u.share / 10f);
                e.right = (pc < 1 ? "<1" : String.valueOf(pc)) + "% of teams";
            }
            list.add(e);
        }
        List<Picker.Sort> sorts = new ArrayList<>();
        sorts.add(new Picker.Sort("A–Z", Picker.BY_NAME)); // alphabetical stays the first, default order
        if (anyUse) sorts.add(new Picker.Sort("Most used", Picker.BY_USAGE));
        sorts.add(new Picker.Sort("Stat total", (a, b) -> a.power != b.power ? Integer.compare(b.power, a.power) : Picker.BY_NAME.compare(a, b)));
        Picker.show(c, champions ? "Pokémon (Champions)" : "Pokémon", list, true, sorts, null, null, done);
    }

    // ---- item, ability, tera ----
    private void details(Dex.Mon mon) {
        LinearLayout w = Emerald.win(c);
        w.addView(Emerald.label(c, "Held item"));
        w.addView(selectRow(set.item.isEmpty() ? null : set.item, "None", 0, v -> pickItem()), Views.full(48, 6));

        w.addView(Emerald.label(c, "Ability"), Views.full(-1, 14));
        if (mon != null && mon.abilities.length > 0) {
            LinearLayout chips = new LinearLayout(c);
            chips.setOrientation(LinearLayout.VERTICAL);
            LinearLayout row = null;
            for (int i = 0; i < mon.abilities.length; i++) {
                if (i % 2 == 0) { row = Emerald.hrow(c); chips.addView(row, Views.full(-1, i == 0 ? 0 : 6)); }
                String a = mon.abilities[i];
                boolean on = a.equalsIgnoreCase(set.ability);
                boolean hidden = i == mon.abilities.length - 1 && mon.abilities.length == 3;
                TextView chip = chip(a + (hidden ? " (H)" : ""), on);
                chip.setOnClickListener(v -> { set.ability = a; save(); h.rebuild(); });
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(40), 1);
                if (i % 2 == 1) p.leftMargin = dp(8);
                row.addView(chip, p);
            }
            if (mon.abilities.length % 2 == 1) row.addView(new View(c), withLeft(new LinearLayout.LayoutParams(0, dp(40), 1), 8));
            w.addView(chips, Views.full(-1, 6));
        } else {
            w.addView(Emerald.value(c, set.ability.isEmpty() ? "—" : set.ability, 15), Views.full(-1, 6));
        }

        if (!sp) {
            w.addView(Emerald.label(c, "Tera type"), Views.full(-1, 14));
            w.addView(selectRow(set.tera.isEmpty() ? null : set.tera, "Default (first type)",
                    set.tera.isEmpty() ? 0 : Dex.typeColor(set.tera), v -> pickTera()), Views.full(48, 6));
        }
        h.addWin(w, 12);
    }

    private static LinearLayout.LayoutParams withLeft(LinearLayout.LayoutParams p, int left) { p.leftMargin = dp(left); return p; }

    private TextView chip(String text, boolean on) {
        TextView t = Views.text(c, text, 14, on ? 0xFFFFFFFF : Emerald.TTL, on);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine();
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setPadding(dp(8), 0, dp(8), 0);
        t.setBackground(on ? Views.round(Emerald.ACCENT == Emerald.WIN ? Emerald.VAL : Emerald.ACCENT, 20)
                : Emerald.button(Emerald.BTN == Emerald.WIN ? Emerald.FIELD : Emerald.BTN));
        t.setClickable(true);
        return t;
    }

    /** A field-like row that opens a list: the value (or a grey placeholder) and a chevron. Clearing is in the list. */
    private View selectRow(String value, String placeholder, int swatch, View.OnClickListener open) {
        LinearLayout r = Emerald.hrow(c);
        r.setBackground(Emerald.field());
        r.setPadding(dp(12), 0, dp(10), 0);
        if (swatch != 0) {
            View s = new View(c);
            s.setBackground(Views.round(swatch, 2));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(5), dp(24));
            p.rightMargin = dp(10);
            r.addView(s, p);
        }
        TextView t = value == null ? Views.text(c, placeholder, 15, Emerald.HINT, false) : Views.text(c, value, 15, Emerald.TTL, false);
        t.setSingleLine();
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(Views.text(c, "›", 20, Emerald.DIM, false));
        r.setClickable(true);
        r.setOnClickListener(open);
        return r;
    }

    /** Held items: most used by this Pokémon first; other Pokémon's Mega Stones hidden until asked for. */
    private void pickItem() {
        Dex.Usage u = Dex.usage(set.species, sp);
        String baseId = baseId(set.species);
        List<Picker.Entry> list = new ArrayList<>(), hidden = new ArrayList<>();
        list.add(new Picker.Entry("", "No item", null));
        for (String id : Dex.usableItems(sp)) {
            Integer pct = u == null ? null : u.items.get(id);
            String name = Dex.itemName(id);
            Picker.Entry e = new Picker.Entry(name, name, null);
            e.note = Dex.itemDesc(id); // what it does, under the name
            e.pct = pct == null ? -1 : pct;
            String mega = Dex.megaStoneFor(id);
            boolean other = mega != null && !(("," + mega + ",").contains("," + baseId + ","));
            (other ? hidden : list).add(e);
        }
        Picker.mark = set.item;
        Picker.show(c, sp ? "Held item (Champions)" : "Held item", list, true, usageSorts(false),
                sp ? hidden : null, "Show other Pokémon's Mega Stones", name -> { set.item = name; save(); h.rebuild(); });
    }

    /** Most used (from Showdown's usage stats) first, then A–Z; moves also by type and by power. */
    private static List<Picker.Sort> usageSorts(boolean moves) {
        List<Picker.Sort> l = new ArrayList<>();
        l.add(new Picker.Sort("Most used", Picker.BY_USAGE));
        l.add(new Picker.Sort("A–Z", Picker.BY_NAME));
        if (moves) {
            l.add(new Picker.Sort("Type", (a, b) -> a.type.equals(b.type) ? Picker.BY_NAME.compare(a, b) : a.type.compareTo(b.type)));
            l.add(new Picker.Sort("Power", (a, b) -> a.power != b.power ? Integer.compare(b.power, a.power) : Picker.BY_NAME.compare(a, b)));
        }
        return l;
    }

    private void pickTera() {
        List<Picker.Entry> list = new ArrayList<>();
        list.add(new Picker.Entry("", "Default (first type)", null));
        for (String t : TYPES) {
            Picker.Entry e = new Picker.Entry(t, t, null);
            e.swatch = Dex.typeColor(t);
            list.add(e);
        }
        Picker.mark = set.tera;
        Picker.show(c, "Tera type", list, false, t -> { set.tera = t; save(); h.rebuild(); });
    }

    // ---- stats ----
    private void stats(Dex.Mon mon) {
        LinearLayout w = Emerald.win(c);
        int[] nat = shownAlignment();
        LinearLayout al = Emerald.hrow(c);
        al.addView(Emerald.label(c, sp ? "Stat alignment" : "Nature"), new LinearLayout.LayoutParams(0, -2, 1));
        al.addView(Views.text(c, set.nature.isEmpty() ? "Serious" : set.nature, 15, Emerald.TTL, true));
        w.addView(al);
        LinearLayout pick = Emerald.hrow(c);
        pick.addView(alignButton(true, nat[0]), new LinearLayout.LayoutParams(0, dp(48), 1));
        pick.addView(alignButton(false, nat[1]), withLeft(new LinearLayout.LayoutParams(0, dp(48), 1), 10));
        w.addView(pick, Views.full(-1, 8));
        if (pUp >= 0) {
            String why = nat[0] > 0 && nat[0] == nat[1] ? "Raise and lower must differ: treated as neutral."
                    : "Pick the other side too: neutral until both are set.";
            w.addView(Views.text(c, why, 13, down(), false), Views.full(-1, 6));
        }

        LinearLayout sh = Emerald.hrow(c);
        sh.addView(Emerald.label(c, sp ? "Stat points" : "EVs"), new LinearLayout.LayoutParams(0, -2, 1));
        remaining = Emerald.dim(c, "", 13.5f);
        sh.addView(remaining);
        w.addView(sh, Views.full(-1, 18));
        if (mon == null) {
            w.addView(Emerald.dim(c, "Final stats need the Pokémon's base stats.", 13), Views.full(-1, 6));
        }
        if (set.evs == null) set.evs = new int[6];
        for (int i = 0; i < 6; i++) w.addView(statRow(i, mon), Views.full(-1, i == 0 ? 6 : 2));
        h.addWin(w, 12);
        updateStats(mon);
    }

    private View alignButton(boolean raise, int current) {
        LinearLayout b = Emerald.hrow(c);
        b.setBackground(Emerald.field());
        b.setPadding(dp(12), 0, dp(10), 0);
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView lbl = Views.text(c, raise ? "Raise" : "Lower", 11, Emerald.LBL, false);
        String name = current > 0 ? Team.STAT_NAMES[current] : "—";
        TextView val = Views.text(c, (current > 0 ? (raise ? "▲ " : "▼ ") : "") + name, 16,
                current > 0 ? (raise ? up() : down()) : Emerald.TTL, true);
        col.addView(lbl);
        col.addView(val);
        b.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        b.addView(Views.text(c, "›", 20, Emerald.DIM, false));
        b.setClickable(true);
        b.setOnClickListener(v -> {
            List<Picker.Entry> list = new ArrayList<>();
            list.add(new Picker.Entry("0", "No change", null));
            for (int i = 1; i < 6; i++) list.add(new Picker.Entry(String.valueOf(i), Team.STAT_NAMES[i], null));
            Picker.mark = String.valueOf(current); // the stat already chosen gets the tick
            Picker.show(c, raise ? "Raise" : "Lower", list, false, id -> {
                int k = Integer.parseInt(id);
                int[] n = shownAlignment();
                if (raise) n[0] = k; else n[1] = k;
                if (n[0] > 0 && n[1] > 0 && n[0] != n[1]) { set.nature = Team.natureFor(n[0], n[1]); pUp = pDown = -1; }
                else if (n[0] == 0 && n[1] == 0) { set.nature = "Serious"; pUp = pDown = -1; }
                else { set.nature = "Serious"; pUp = n[0]; pDown = n[1]; } // half chosen: neutral until both are set
                save();
                h.rebuild();
            });
        });
        return b;
    }

    private View statRow(int i, Dex.Mon mon) {
        int max = sp ? Team.SP_MAX : Team.EV_MAX;
        LinearLayout r = Emerald.hrow(c);
        r.setMinimumHeight(dp(44));
        LinearLayout name = new LinearLayout(c);
        name.setOrientation(LinearLayout.VERTICAL);
        name.addView(Views.text(c, Team.STAT_NAMES[i], 14, Emerald.TTL, true));
        if (mon != null) name.addView(Views.text(c, "base " + mon.base[i], 10, Emerald.DIM, false));
        r.addView(name, new LinearLayout.LayoutParams(dp(50), -2));

        SeekBar bar = new SeekBar(c);
        int step = sp ? 1 : 4;
        bar.setMax(max / step);
        bar.setProgress(Math.min(max, set.evs[i]) / step);
        bar.setPadding(dp(12), 0, dp(12), 0);
        int accent = Emerald.ACCENT == Emerald.WIN ? Emerald.VAL : Emerald.ACCENT;
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
        bar.setThumbTintList(android.content.res.ColorStateList.valueOf(accent));
        // The empty part of the track: visible on the card in both themes (it vanished in the light one).
        bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Emerald.dark ? 0xFF596273 : 0xFF8E95AD));
        bar.setProgressBackgroundTintMode(android.graphics.PorterDuff.Mode.SRC_IN);
        bars[i] = bar;
        r.addView(bar, new LinearLayout.LayoutParams(0, dp(40), 1));
        // The points, in a box: tap it to type a number or jump to none or the most.
        TextView pts = Views.text(c, "", 14, Emerald.TTL, false);
        pts.setGravity(Gravity.CENTER);
        pts.setBackground(Emerald.field());
        pts.setContentDescription("Set " + Team.STAT_NAMES[i] + " " + (sp ? "Stat Points" : "EVs"));
        pts.setOnClickListener(v -> askPoints(i, max, mon));
        points[i] = pts;
        r.addView(pts, new LinearLayout.LayoutParams(dp(sp ? 40 : 48), dp(34)));
        TextView fin = Views.text(c, "", 16, Emerald.TTL, true);
        fin.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        fin.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        finals[i] = fin;
        r.addView(fin, new LinearLayout.LayoutParams(dp(58), -2));

        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (!user) return;
                setPoints(i, p * step, mon, false);
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { save(); }
        });
        return r;
    }

    /** Tap a stat's number: type the points, or set none or the most the total still allows. */
    private void askPoints(int i, int max, Dex.Mon mon) {
        android.widget.EditText in = new android.widget.EditText(c);
        in.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        in.setText(String.valueOf(set.evs[i]));
        in.setSelectAllOnFocus(true);
        in.setTextColor(Emerald.TTL);
        in.setTextSize(18);
        in.setSingleLine();
        in.setBackground(Emerald.field());
        in.setPadding(dp(12), 0, dp(12), 0);
        LinearLayout row = Emerald.hrow(c);
        row.addView(in, new LinearLayout.LayoutParams(0, dp(48), 1));
        final android.app.Dialog[] dlg = new android.app.Dialog[1];
        for (int k = 0; k < 2; k++) {
            int to = k == 0 ? 0 : max;
            TextView b = h.winButton(k == 0 ? "None" : "Max", v -> { setPoints(i, to, mon, true); save(); if (dlg[0] != null) dlg[0].dismiss(); });
            b.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(72), dp(48));
            bp.leftMargin = dp(8);
            row.addView(b, bp);
        }
        dlg[0] = new Sheet(c).setTitle(Team.STAT_NAMES[i] + (sp ? " Stat Points" : " EVs"))
                .setMessage("0 to " + max + (sp ? "" : ", in steps of 4") + ". The total can't pass " + (sp ? Team.SP_TOTAL : Team.EV_TOTAL) + ".")
                .setView(row)
                .setPositiveButton("Set", (d, x) -> {
                    int v;
                    try { v = Integer.parseInt(in.getText().toString().trim()); } catch (NumberFormatException e) { return; }
                    setPoints(i, Math.min(max, v), mon, true);
                    save();
                })
                .setNegativeButton("Cancel", null).show();
        in.requestFocus();
        if (dlg[0].getWindow() != null) dlg[0].getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    /** Sets one stat's points, held within what the total allows (66 Stat Points, or 510 EVs). */
    private void setPoints(int i, int value, Dex.Mon mon, boolean moveBar) {
        int total = sp ? Team.SP_TOTAL : Team.EV_TOTAL;
        int others = 0;
        for (int k = 0; k < 6; k++) if (k != i) others += set.evs[k];
        int v = Math.max(0, Math.min(value, total - others));
        if (!sp) v -= v % 4;
        set.evs[i] = v;
        int step = sp ? 1 : 4;
        if (moveBar || bars[i].getProgress() != v / step) bars[i].setProgress(v / step);
        updateStats(mon);
    }

    private void updateStats(Dex.Mon mon) {
        int total = sp ? Team.SP_TOTAL : Team.EV_TOTAL, used = 0;
        for (int v : set.evs) used += v;
        int left = total - used;
        remaining.setText(left >= 0 ? left + " left of " + total : "Over by " + (-left));
        remaining.setTextColor(left >= 0 ? Emerald.DIM : down());
        int[] nat = Team.natureStats(set.nature);
        int[] fin = mon == null ? null : Team.finalStats(mon.base, set, sp);
        for (int i = 0; i < 6; i++) {
            points[i].setText(String.valueOf(set.evs[i]));
            boolean upS = i > 0 && nat[0] == i, downS = i > 0 && nat[1] == i;
            String n = fin == null ? "—" : String.valueOf(fin[i]);
            finals[i].setText(upS ? n + " ▲" : downS ? n + " ▼" : n + "  ");
            // As on the team card: green when points are invested (or the nature raises it), red when the nature lowers it.
            finals[i].setTextColor(set.evs[i] > 0 || upS ? up() : downS ? down() : Emerald.TTL);
        }
    }

    // ---- moves ----
    private void moves(Dex.Mon mon) {
        LinearLayout w = Emerald.win(c);
        w.addView(Emerald.label(c, "Moves"));
        for (int i = 0; i < 4; i++) {
            if (i > set.moves.size()) break;
            View mr = moveRow(i, mon);
            mr.setMinimumHeight(dp(56));
            mr.setPadding(mr.getPaddingLeft(), dp(6), mr.getPaddingRight(), dp(6));
            w.addView(mr, Views.full(-1, 8));
        }
        h.addWin(w, 12);
    }

    /** A move: its type as a labelled chip, the name, and category · power · accuracy. Tap to change or remove it. */
    private View moveRow(int i, Dex.Mon mon) {
        String name = i < set.moves.size() ? set.moves.get(i) : null;
        Dex.Move m = name == null ? null : Dex.move(Login.toId(name.replace("Hidden Power ", "Hidden Power")), sp);
        LinearLayout r = Emerald.hrow(c);
        r.setBackground(Emerald.button(Emerald.BTN == Emerald.WIN ? Emerald.FIELD : Emerald.BTN));
        r.setPadding(dp(10), 0, dp(10), 0);
        if (m != null) {
            TextView chip = Views.text(c, m.type.toUpperCase(), 10, 0xFFFFFFFF, true);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine();
            chip.setBackground(Views.round(Views.darken(Dex.typeColor(m.type), 0.8f), 4));
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(dp(62), dp(22));
            tp.rightMargin = dp(10);
            r.addView(chip, tp);
        }
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        if (name == null) {
            TextView add = Views.text(c, "+  Add move", 15, Emerald.VAL, true);
            add.setPadding(dp(4), 0, 0, 0);
            col.addView(add);
        } else {
            col.addView(Emerald.title(c, name, 15.5f));
            if (m != null) {
                TextView inf = Emerald.dim(c, moveInfo(m, false), 12);
                inf.setSingleLine(false); // a long line (priority, power, accuracy) wraps instead of being cut off
                col.addView(inf, Views.full(-1, 1));
            }
        }
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        if (name != null) r.addView(Views.text(c, "›", 20, Emerald.DIM, false));
        r.setClickable(true);
        r.setOnClickListener(v -> pickMove(i, mon));
        return r;
    }

    /** "Ground · Physical · 100 power · 100% acc": the numbers say what they are (the type is left out where a chip shows it). */
    static String moveInfo(Dex.Move m, boolean withType) {
        String cat = m.cat == 'P' ? "Physical" : m.cat == 'S' ? "Special" : "Status";
        StringBuilder b = new StringBuilder(withType ? m.type + " · " : "").append(cat);
        // Priority comes right after the category: at the end it was the first thing a narrow row cut off.
        if (m.prio != 0) b.append(" · ").append(m.prio > 0 ? "+" : "−").append(Math.abs(m.prio)).append(" priority");
        if (m.bp > 0) b.append(" · ").append(m.bp).append(" power");
        if (!m.acc.equals("-")) b.append(" · ").append(m.acc).append("% acc");
        return b.toString();
    }

    private void pickMove(int slot, Dex.Mon mon) {
        Dex.Usage u = Dex.usage(set.species, sp);
        List<String> ids = mon == null ? new ArrayList<>() : mon.moves(sp);
        boolean all = ids.isEmpty();
        if (all) for (String id : Dex.moveIds()) ids.add(id);
        List<String> have = new ArrayList<>();
        for (int k = 0; k < set.moves.size(); k++) if (k != slot) have.add(Login.toId(set.moves.get(k)));
        List<Picker.Entry> list = new ArrayList<>();
        for (String id : ids) {
            if (have.contains(id)) continue;
            Dex.Move m = Dex.move(id, sp);
            if (m == null) continue;
            Integer pct = u == null ? null : u.moveUse.get(id);
            Picker.Entry e = new Picker.Entry(Dex.moveName(id), Dex.moveName(id), moveInfo(m, false));
            e.note = m.desc;
            e.search = m.type;
            e.pct = pct == null ? -1 : pct;
            e.power = m.bp;
            e.type = m.type;
            list.add(e);
        }
        if (slot < set.moves.size()) {
            list.add(0, new Picker.Entry("", "No move (remove this one)", null));
            Picker.mark = set.moves.get(slot);
        }
        Picker.show(c, all ? "Moves" : set.species + "'s moves", list, true, usageSorts(true), null, null, name -> {
            if (name.isEmpty()) { if (slot < set.moves.size()) set.moves.remove(slot); }
            else if (slot < set.moves.size()) set.moves.set(slot, name); else set.moves.add(name);
            save();
            h.rebuild();
        });
    }
}
