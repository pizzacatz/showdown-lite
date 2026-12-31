package dev.showdown.lite;

import static dev.showdown.lite.Views.dp;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Study, Train and Event modes: the calls you make each turn, their grading, the notes they write in the log and the scorecard. Part of MainActivity's battle screen. */
final class TrainCalls {
    private final MainActivity host;
    private final SharedPreferences prefs;

    TrainCalls(MainActivity host, SharedPreferences prefs) {
        this.host = host;
        this.prefs = prefs;
    }

    // ================= Study / Train / Event =================

    /** Options → Mode: the mode, Train's own switches, and the scorecard. */
    void renderModeOptions() {
        host.sectionHeader("Mode");
        int m = host.mode();
        host.addOpt(host.optionRow("Mode (" + Train.WHAT[m] + ")", Train.NAMES[m] + " ›", null, v -> pickMode()));
        if (m == Train.TRAIN) {
            host.switchRow("Call the damage you deal (knockout, half or more, or less)", "trDmg", true, false, null);
            host.switchRow("Call their play (a move, Protect or a switch)", "trPlay", true, false, null);
            host.switchRow("Call who moves first (among moves of the same priority)", "trOrder", false, false, null);
            host.switchRow("Call the damage you take (whether each of yours lasts the turn)", "trLive", false, false, null);
            host.switchRow("Call their lead (at team preview)", "trLead", true, false, null);
            host.switchRow("Show each choice on its tab (in doubles: the move and target your first Pokémon has, above the second one's moves)", "trPickLine", true, false, null);
        } else if (m == Train.STUDY) {
            host.switchRow("Call their play (a move, Protect or a switch; graded like Train's)", "stPlay", false, false, null);
            host.switchRow("Call their lead (at team preview)", "stLead", false, false, null);
            host.switchRow("Show each choice on its tab (in doubles: the move and target your first Pokémon has, above the second one's moves)", "stPickLine", true, false, null);
        }
        host.addOpt(host.optionRow("Training scorecard (how your calls have gone)", "›", null, v -> showScorecard()));
    }

    void pickMode() {
        if (host.modeLocked()) {
            new Sheet(host).setTitle("Event mode").setMessage("Event mode stays on until this battle is over.").setNegativeButton("OK", null).show();
            return;
        }
        int cur = host.mode();
        String[] items = new String[3];
        for (int i = 0; i < 3; i++) items[i] = Train.NAMES[i] + (i == cur ? "  ✓" : "") + " · " + Train.WHAT[i].toLowerCase(java.util.Locale.ROOT);
        new Sheet(host).setTitle("Mode").setItems(items, (d, i) -> {
            prefs.edit().putInt("mode", i).apply();
            host.applyMode();
            host.movesKey = "";
            if (host.overlay != MainActivity.OV_NONE) host.renderFormatList();
            host.refresh();
        }).show();
    }

    /** Train: the calls for this turn, asked once every Pokémon has its choice. True while they are on screen. */
    boolean callStep(JSONArray mons, JSONArray act) {
        int cm = host.mode();
        if (!(cm == Train.TRAIN || (cm == Train.STUDY && host.opt("stPlay", false))) || host.train == null || host.battle.rqid == host.callsSent || mons == null || act == null) return false;
        String key = host.battle.rqid + "|" + TextUtils.join(",", host.picks);
        if (!key.equals(host.callsKey)) { host.callsKey = key; host.calls = buildCalls(mons, act); }
        int left = host.battle.timeLeft();
        if (left >= 0 && left < 20) host.calls = new ArrayList<>(); // never at the cost of the turn
        host.train.pending.clear();
        if (host.calls.isEmpty()) return false;
        for (Train.Call c : host.calls) if (c.call.isEmpty()) { renderCalls(); return true; }
        lockCalls();
        return false;
    }

    List<Train.Call> buildCalls(JSONArray mons, JSONArray act) {
        List<Train.Call> out = new ArrayList<>();
        Battle b = host.battle;
        String me = b.me == null ? "p1" : b.me, them = me.equals("p1") ? "p2" : "p1";
        boolean champ = b.formatId().contains("champions");
        int liveFoes = 0;
        for (int j = 0; j < b.activeCount; j++) { Battle.Mon fm = b.foe().active[j]; if (fm != null && !fm.fainted) liveFoes++; }
        boolean tr = host.mode() == Train.TRAIN; // Study shows the numbers, so only what they don't answer is asked there
        if (tr && host.opt("trDmg", true) && Dex.loaded()) for (int i = 0; i < host.picks.size(); i++) try {
            String[] t = host.picks.get(i).split(" ");
            if (!t[0].equals("move") || t.length < 2) continue;
            JSONObject a = act.optJSONObject(i), self = mons.optJSONObject(i);
            JSONArray mvs = a == null ? null : a.optJSONArray("moves");
            JSONObject mv = mvs == null ? null : mvs.optJSONObject(Integer.parseInt(t[1]) - 1);
            if (mv == null || self == null) continue;
            Dex.Move d = Dex.move(mv.optString("id"), champ);
            if (d == null || d.cat == '-') continue;
            int loc = 0;
            String gim = null;
            for (int j = 2; j < t.length; j++) if (t[j].matches("-?\\d+")) loc = Integer.parseInt(t[j]); else gim = t[j];
            if (loc < 0) continue;
            String target = mv.optString("target", d.target == null ? "normal" : d.target);
            boolean spread = BattleCalc.isSpread(target);
            if (loc == 0 && !spread && b.activeCount > 1 && liveFoes != 1) continue;
            host.battleCalc.prepareCalc(i, self, gim, a.optString("canTerastallize", ""));
            String mySpecies = self.optString("details").split(",")[0];
            for (int j = 0; j < b.activeCount; j++) {
                Battle.Mon fm = b.foe().active[j];
                if (fm == null || fm.fainted || (loc > 0 && loc != j + 1)) continue;
                Train.Call c = new Train.Call();
                c.kind = Train.K_DMG;
                c.atk = me + (char) ('a' + i);
                c.tgt = them + (char) ('a' + j);
                c.move = mv.optString("move");
                c.label = c.move + " → " + Battle.shown(fm, false);
                c.subject = mySpecies + "|" + c.move + "|" + fm.species;
                c.before = fm.frac() * 100;
                Calc.Result r = host.battleCalc.estimate(mv, j);
                if (r != null) {
                    c.lo = r.immune ? 0 : r.minPct();
                    c.hi = r.immune ? 0 : r.maxPct();
                    String ko = host.battleCalc.calcFoes[j] == null ? "" : r.ko(host.battleCalc.calcFoes[j].hpFrac);
                    c.shown = r.pct() + (ko.isEmpty() ? "" : " " + ko);
                }
                out.add(c);
            }
        } catch (RuntimeException ignored) { } // a move or Pokémon the data doesn't know: no call for it
        if (tr ? host.opt("trPlay", true) : host.opt("stPlay", false)) for (int j = 0; j < b.activeCount; j++) {
            Battle.Mon fm = b.foe().active[j];
            if (fm == null || fm.fainted) continue;
            Train.Call c = new Train.Call();
            c.kind = Train.K_PLAY;
            c.slot = them + (char) ('a' + j);
            c.label = Battle.shown(fm, false);
            c.subject = fm.species;
            out.add(c);
        }
        if (tr && host.opt("trLive", false)) for (int i = 0; i < b.activeCount && i < mons.length(); i++) {
            JSONObject o = mons.optJSONObject(i);
            if (o == null || BattleControls.fainted(o) || !o.optBoolean("active")) continue;
            Train.Call c = new Train.Call();
            c.kind = Train.K_LIVE;
            c.slot = me + (char) ('a' + i);
            c.label = BattleControls.monName(o);
            StringBuilder vs = new StringBuilder(o.optString("details").split(",")[0]).append(" vs");
            for (int j = 0; j < b.activeCount; j++) { Battle.Mon fm = b.foe().active[j]; if (fm != null && !fm.fainted) vs.append(' ').append(fm.species); }
            c.subject = vs.toString();
            out.add(c);
        }
        if (tr && host.opt("trOrder", false) && Dex.loaded()) {
            try { host.orderField = speedField(mons); } catch (RuntimeException e) { host.orderField = new ArrayList<>(); }
            if (host.orderField.size() > 2) {
                Train.Call c = new Train.Call();
                c.kind = Train.K_ORDER;
                c.label = Calc.field(b, b.foe()).trickRoom ? "First to move (Trick Room)" : "First to move";
                StringBuilder sb = new StringBuilder();
                for (Object[] f : host.orderField) sb.append(sb.length() > 0 ? ", " : "").append(f[0]);
                c.subject = sb.toString();
                out.add(c);
            }
        }
        return out;
    }

    /** Everyone on the field with the Speed they can have now: {name, side (0 yours, 1 theirs), slowest, fastest}. */
    List<Object[]> speedField(JSONArray mons) {
        List<Object[]> out = new ArrayList<>();
        Battle b = host.battle;
        Calc.Field fl = Calc.field(b, b.foe());
        boolean myTw = b.mine().conditions.contains("Tailwind"), foeTw = b.foe().conditions.contains("Tailwind");
        String f = b.formatId();
        boolean champ = f.contains("champions"), random = f.contains("random");
        for (int k = 0; k < b.activeCount && k < mons.length(); k++) {
            JSONObject o = mons.optJSONObject(k);
            if (o == null || BattleControls.fainted(o) || !o.optBoolean("active")) continue;
            Battle.Mon am = b.mine().mon(Battle.identName(o.optString("ident")));
            Calc.Poke p = Calc.mine(am, o);
            int sp = Calc.speed(p, fl, myTw, p.stats[5]);
            out.add(new Object[]{Battle.shown(am, true), 0, sp, sp});
        }
        for (int j = 0; j < b.activeCount; j++) {
            Battle.Mon m = b.foe().active[j];
            if (m == null || m.fainted) continue;
            b.recallSpeed(m);
            Calc.Poke fp = Calc.foe(m, champ, random, b.foe().shownFor(m.species));
            boolean itemKnown = m.item != null || fp.itemKnown;
            Calc.Poke lo = Calc.copy(fp), hi = Calc.copy(fp);
            if (!itemKnown) { lo.item = ""; hi.item = fp.scarfLikely || fp.item.equals("choicescarf") ? "choicescarf" : ""; }
            int min = Calc.speed(lo, fl, foeTw, fp.speMin), max = Calc.speed(hi, fl, foeTw, fp.speMax);
            if (min > max) { int t = min; min = max; max = t; }
            out.add(new Object[]{Battle.shown(m, false), 1, min, max});
        }
        return out;
    }

    /** Every call is made: the order call is graded now (against the Speed the app knows), the rest when the turn plays out. */
    void lockCalls() {
        boolean tr = Calc.field(host.battle, host.battle.foe()).trickRoom;
        for (Train.Call c : host.calls) {
            if (!c.kind.equals(Train.K_ORDER)) continue;
            List<String> could = new ArrayList<>();
            boolean mine = false;
            int picked;
            try { picked = Integer.parseInt(c.slot); } catch (NumberFormatException e) { picked = -1; }
            for (int x = 0; x < host.orderField.size(); x++) {
                Object[] X = host.orderField.get(x);
                boolean can = true;
                for (int y = 0; y < host.orderField.size() && can; y++) {
                    if (y == x) continue;
                    Object[] Y = host.orderField.get(y);
                    if (tr ? (Integer) X[2] > (Integer) Y[3] : (Integer) X[3] < (Integer) Y[2]) can = false;
                }
                if (can) { could.add((String) X[0]); if (x == picked) mine = true; }
            }
            c.actual = TextUtils.join(" or ", could);
            c.grade = !mine ? "wrong" : could.size() == 1 ? "right" : "open";
            StringBuilder sb = new StringBuilder();
            List<Object[]> sorted = new ArrayList<>(host.orderField);
            sorted.sort((x, y) -> tr ? (Integer) x[2] - (Integer) y[2] : (Integer) y[3] - (Integer) x[3]);
            for (Object[] f : sorted) sb.append(sb.length() > 0 ? " · " : "").append(f[0]).append(' ').append(f[2].equals(f[3]) ? String.valueOf(f[2]) : f[2] + "–" + f[3]);
            c.shown = sb.toString();
        }
        host.train.pending.clear();
        host.train.pending.addAll(host.calls);
        host.callsSent = host.battle.rqid;
    }

    TextView callChip(String label, boolean on, int ink, View.OnClickListener l) {
        TextView t = Views.text(host, label, 13, on ? Color.WHITE : ink, true);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(dp(4), 0, dp(4), 0);
        t.setBackground(Views.ripple(on ? MainActivity.C_ACCENT : host.C_BTN, Views.R_SMALL));
        t.setOnClickListener(l);
        return t;
    }

    /** The call panel: one row per call, three answers each; the last answer sends the turn. */
    void renderCalls() {
        host.battleControls.hint("Call the turn. The last answer locks it in.");
        for (Train.Call c : host.calls) {
            boolean order = c.kind.equals(Train.K_ORDER);
            String[] ans = c.kind.equals(Train.K_DMG) ? new String[]{"KO", "Half+", "Less"} : c.kind.equals(Train.K_PLAY) ? new String[]{"Move", "Protect", "Switch"}
                    : c.kind.equals(Train.K_LIVE) ? new String[]{"Lives", "Faints"} : null;
            String lab = c.kind.equals(Train.K_PLAY) ? c.label + " will" : c.kind.equals(Train.K_LIVE) ? c.label + " this turn" : c.label;
            LinearLayout row = new LinearLayout(host);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView lt = Views.text(host, PsLog.drawn(lab), 13, c.kind.equals(Train.K_PLAY) ? PsLog.FOE : MainActivity.C_TEXT, false);
            lt.setMaxLines(2);
            lt.setEllipsize(TextUtils.TruncateAt.END);
            if (order) {
                host.controls.addView(lt, Views.full(-1, 8));
                for (int x = 0; x < host.orderField.size(); x++) {
                    Object[] f = host.orderField.get(x);
                    int idx = x;
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(34), 1);
                    if (x > 0) lp.leftMargin = dp(6);
                    row.addView(callChip((String) f[0], String.valueOf(x).equals(c.slot), (Integer) f[1] == 1 ? PsLog.FOE : PsLog.ME, v -> { c.slot = String.valueOf(idx); c.call = (String) f[0]; host.refresh(); }), lp);
                }
                host.controls.addView(row, Views.full(34, 4));
                continue;
            }
            row.addView(lt, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            for (String an : ans) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(66), dp(34));
                lp.leftMargin = dp(6);
                row.addView(callChip(an, an.equals(c.call), MainActivity.C_TEXT, v -> { c.call = an; host.refresh(); }), lp);
            }
            host.controls.addView(row, Views.full(34, 6));
        }
        LinearLayout foot = new LinearLayout(host);
        foot.addView(Views.smallButton(host, "Back", host.C_BTN, v -> { host.callsKey = ""; host.battleControls.undoPick(); }), Views.weight(1));
        LinearLayout.LayoutParams sp = Views.weight(1);
        sp.leftMargin = dp(8);
        foot.addView(Views.smallButton(host, "Skip the calls", host.C_BTN, v -> { host.calls = new ArrayList<>(); host.refresh(); }), sp);
        host.controls.addView(foot, Views.full(40, 10));
    }

    /** A box of calls: while waiting, what you called and what the app estimated; after the turn, how each one went. */
    void callBox(String title, List<Train.Call> list, boolean graded) {
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Views.round(MainActivity.C_PANEL, 10));
        box.setPadding(dp(12), dp(8), dp(12), dp(9));
        TextView h = Views.text(host, title, 10.5f, host.C_DIM, true);
        h.setLetterSpacing(0.09f);
        box.addView(h);
        final int E = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
        if (graded) {
            // Every call that was right is only counted; the others are spelled out. A tap shows them all.
            int right = 0, counted = 0;
            for (Train.Call c : list) if (c.counts()) { counted++; if (c.grade.equals("right")) right++; }
            if (counted > 0) h.setText(title + "  ·  " + right + " OF " + counted + " RIGHT");
            box.setOnClickListener(v -> { host.callsOpen = !host.callsOpen; host.refresh(); });
        }
        for (Train.Call c : list) {
            if (graded && c.grade.isEmpty()) continue;
            if (graded && !host.callsOpen && !c.grade.equals("wrong") && !c.grade.equals("luck")) continue;
            SpannableStringBuilder sb = new SpannableStringBuilder();
            boolean now = graded || c.done();
            if (now) {
                String mk = Train.mark(c.grade);
                int col = c.grade.equals("right") ? 0xFF3FCF7A : c.grade.equals("wrong") ? 0xFFF0655C : c.grade.equals("luck") || c.grade.equals("open") ? 0xFFFFD34D : host.C_DIM;
                sb.append(mk).append("  ");
                sb.setSpan(new ForegroundColorSpan(col), 0, mk.length(), E);
                sb.setSpan(new StyleSpan(Typeface.BOLD), 0, mk.length(), E);
            }
            int st = sb.length();
            sb.append(c.label);
            sb.setSpan(new ForegroundColorSpan(MainActivity.C_TEXT), st, sb.length(), E);
            sb.append(" · ").append(c.call);
            if (now && !c.actual.isEmpty() && !c.actual.equals(c.call)) sb.append(" · was ").append(c.actual);
            if (now && c.grade.equals("void")) sb.append(" · not put to the test");
            if (!c.shown.isEmpty() && c.kind.equals(Train.K_DMG)) sb.append(" · estimate ").append(c.shown);
            if (!c.shown.isEmpty() && c.kind.equals(Train.K_ORDER)) sb.append("\n").append(c.shown);
            PsLog.arrows(sb, 0);
            TextView t = Views.text(host, "", 12.5f, host.C_DIM, false);
            t.setText(sb);
            box.addView(t, Views.full(-1, 4));
        }
        if (box.getChildCount() > 1 || graded) host.controls.addView(box, Views.full(-1, 6));
    }

    /** Train: how last turn's calls went, above the controls. */
    void callResults() {
        if (host.mode() == Train.EVENT || host.train == null || host.train.last.isEmpty() || host.battle == null) return;
        if (host.battle.request != null && host.battle.request.optBoolean("teamPreview")) return;
        callBox(host.train.lastTurn > 0 ? "TURN " + host.train.lastTurn + " CALLS" : "YOUR CALL", host.train.last, true);
    }

    static String baseId(String species) { String id = Login.toId(species.replaceAll("-.*$", "")); return id.isEmpty() ? Login.toId(species) : id; }

    /** Train: the lead called at team preview, graded once their lead is on the field. */
    String gradeLead() {
        Battle b = host.battle;
        if (b == null || host.leadGraded || host.leadCall.isEmpty() || !host.leadRoom.equals(b.room) || b.turn < 1 || b.foe().leads.isEmpty()) return null;
        host.leadGraded = true;
        if (host.leadCall.size() != Math.min(b.activeCount, b.foe().leads.size())) return null;
        Train.Call c = new Train.Call();
        c.kind = Train.K_LEAD;
        c.label = "Their lead";
        c.call = TextUtils.join(" + ", host.leadCall);
        c.actual = TextUtils.join(" + ", b.foe().leads);
        int hit = 0;
        for (String s : host.leadCall) for (String l : b.foe().leads) if (baseId(s).equals(baseId(l))) { hit++; break; }
        c.grade = hit == host.leadCall.size() ? "right" : "wrong";
        if (hit > 0 && hit < host.leadCall.size()) c.actual += " (" + hit + " of " + host.leadCall.size() + ")";
        List<String> six = new ArrayList<>(b.foe().preview);
        java.util.Collections.sort(six);
        c.subject = TextUtils.join(", ", six);
        if (host.mode() != Train.EVENT) Train.save(host, b.formatId(), java.util.Collections.singletonList(c), b.room, 1, host.mode());
        if (host.train != null) { host.train.last.clear(); host.train.last.add(c); host.train.lastTurn = 0; }
        return Train.text(c);
    }

    /** Lines the training tools add to the log: a call's tick or cross and "Learned" stand out, the rest is quiet. */
    CharSequence noteText(List<String> lines) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        final int E = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
        for (String l : lines) {
            int st = sb.length();
            sb.append("  ").append(l).append('\n');
            sb.setSpan(new ForegroundColorSpan(host.C_DIM), st, sb.length(), E);
            int sp = l.indexOf(' ');
            if (sp > 0) {
                String head = l.substring(0, sp);
                int col = head.equals("✓") ? 0xFF3FCF7A : head.equals("✗") ? 0xFFF0655C : head.startsWith("★") || head.equals("Learned:") || head.equals("roll") || head.equals("open") ? 0xFFFFD34D : host.C_DIM;
                sb.setSpan(new ForegroundColorSpan(col), st + 2, st + 2 + sp, E);
                sb.setSpan(new StyleSpan(Typeface.BOLD), st + 2, st + 2 + sp, E);
            }
            PsLog.noteMove(sb, st + 2, l, host.battle != null && host.battle.formatId().contains("champions"));
        }
        PsLog.arrows(sb, 0); // "Iron Head → Oranguru": drawn, like the log's own arrows
        return sb;
    }

    /** A line of yours in both logs. */
    void logNote(String line) {
        CharSequence t = noteText(java.util.Collections.singletonList(line));
        host.appendLog(t);
        host.appendTo(host.logViewB, t);
    }

    static final String[] STAT_WORDS = {"HP", "Attack", "Defense", "Sp. Atk", "Sp. Def", "Speed"};

    /** The stats an opposing Pokémon can still have: per stat {fewest points, most points, lowest value, highest value}; null when the app has no way to say. */
    int[][] knownRanges(Battle.Mon m) {
        Battle b = host.battle;
        String f = b.formatId();
        boolean champ = f.contains("champions");
        if (f.contains("random") || !Dex.loaded()) return null;
        Dex.Mon dm = Dex.mon(m.species);
        if (dm == null) return null;
        Battle.Shown sh = b.foe().shownFor(m.species);
        b.recallSpeed(m);
        int steps = Calc.speSteps(champ);
        int[][] out = new int[6][];
        for (int st = 0; st < 6; st++) {
            boolean[] gone = st == 5 ? m.speOut : m.statOut == null ? null : m.statOut[st];
            int lo = Integer.MAX_VALUE, hi = -1, pLo = Integer.MAX_VALUE, pHi = -1;
            for (int lean = 0; lean < 3; lean++) {
                if (st == 5 ? !Calc.leanOk(sh, lean) : !Calc.leanOk(sh, st, lean)) continue;
                for (int step = 0; step < steps; step++) {
                    if (gone != null && gone[Calc.speIdx(lean, step)]) continue;
                    int v = st == 5 ? Calc.speAt(dm, m.level, champ, lean, step) : Calc.statAt(dm, m.level, champ, st, lean, step);
                    lo = Math.min(lo, v); hi = Math.max(hi, v);
                    pLo = Math.min(pLo, step); pHi = Math.max(pHi, step);
                }
            }
            out[st] = hi < 0 ? null : new int[]{pLo, pHi, lo, hi};
        }
        return out;
    }

    java.util.Map<Battle.Mon, int[][]> knownAll() {
        java.util.Map<Battle.Mon, int[][]> out = new java.util.HashMap<>();
        if (host.battle == null || host.battle.me == null) return out;
        for (Battle.Mon m : host.battle.foe().team.values()) if (m.seen) { int[][] r = knownRanges(m); if (r != null) out.put(m, r); }
        return out;
    }

    /** What narrowed since the snapshot: "Latios's Sp. Atk is 165–195 (0–28 points)". */
    List<String> learnedSince(java.util.Map<Battle.Mon, int[][]> before) {
        List<String> out = new ArrayList<>();
        if (before == null || host.battle == null) return out;
        boolean champ = host.battle.formatId().contains("champions");
        int mul = champ ? 1 : 4;
        java.util.Map<Battle.Mon, int[][]> now = knownAll();
        for (java.util.Map.Entry<Battle.Mon, int[][]> en : now.entrySet()) {
            int[][] was = before.get(en.getKey()), is = en.getValue();
            if (was == null) continue;
            for (int st = 0; st < 6; st++) {
                if (was[st] == null || is[st] == null) continue;
                if (is[st][1] - is[st][0] >= was[st][1] - was[st][0]) continue; // fewer investments left: a Mega's new base stats alone are not news
                out.add(en.getKey().species + "'s " + STAT_WORDS[st] + " is " + (is[st][2] == is[st][3] ? String.valueOf(is[st][2]) : is[st][2] + "–" + is[st][3])
                        + " (" + (is[st][0] == is[st][1] ? String.valueOf(is[st][0] * mul) : is[st][0] * mul + "–" + is[st][1] * mul) + (champ ? " points)" : " EVs)"));
            }
        }
        return out;
    }

    /** Stars and notes are counted on the battle's History entry (once it has one), for its card and the To review list. */
    void syncStars(String room) {
        History.E e = History.lookup(prefs, room, null);
        if (e == null) return;
        e.stars = Marks.starTurns(Marks.load(host, room)).size();
        e.starSeen = false;
        History.save(prefs, History.all(prefs));
        CoachStore.changed(e.room);
        host.builtMode = -1;
    }

    /** ⋮ → Star this turn: one tap marks the turn to come back to; again takes the star off. */
    void starTurn() {
        Battle b = host.battle;
        if (b == null) return;
        int t = Math.max(1, b.turn);
        boolean on = Marks.toggleStar(host, b.room, t);
        logNote(on ? "★ Turn " + t + " starred" : "☆ Star taken off turn " + t);
        syncStars(b.room);
    }

    /** ⋮ → Add a note: a line of your own on this turn, kept with the battle. The turn is starred with it. */
    void noteTurn() {
        Battle b = host.battle;
        if (b == null) return;
        int t = Math.max(1, b.turn);
        EditText f = host.field("A note on turn " + t, false);
        f.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        f.setPadding(dp(12), dp(10), dp(12), dp(10));
        f.requestFocus();
        f.postDelayed(() -> { android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager) host.getSystemService(host.INPUT_METHOD_SERVICE); if (im != null) im.showSoftInput(f, 0); }, 250);
        new Sheet(host).setTitle("Note on turn " + t).setView(f).setPositiveButton("Save", (d, x) -> {
            String text = f.getText().toString().trim();
            if (text.isEmpty()) return;
            Marks.add(host, b.room, t, Marks.NOTE, text);
            logNote("★ Turn " + t + " note: " + text);
            syncStars(b.room);
        }).setNegativeButton("Cancel", null).show();
    }

    /** Train, at team preview: tap the Pokémon you expect them to lead. */
    void renderLeadCall() {
        Battle b = host.battle;
        List<String> six = b.foe().preview;
        if (six.size() < 2 || !host.leadRoom.equals(b.room)) return;
        int want = Math.max(1, b.activeCount);
        host.battleControls.hint("Call their lead: tap " + (want == 1 ? "one" : "two") + "  (" + host.leadCall.size() + "/" + want + ")");
        LinearLayout row = new LinearLayout(host);
        for (int i = 0; i < six.size(); i++) {
            String sp = six.get(i);
            boolean on = host.leadCall.contains(sp);
            ImageView iv = new ImageView(host);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setPadding(dp(2), dp(3), dp(2), dp(3));
            Icons.load(iv, sp.replace("-*", ""));
            iv.setBackground(Views.ripple(on ? MainActivity.C_ACCENT : host.C_BTN, Views.R_SMALL));
            iv.setContentDescription(sp);
            iv.setOnClickListener(v -> {
                if (!host.leadCall.remove(sp) && host.leadCall.size() < want) host.leadCall.add(sp);
                host.refresh();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(38), 1);
            if (i > 0) lp.leftMargin = dp(5);
            row.addView(iv, lp);
        }
        host.controls.addView(row, Views.full(38, 4));
    }

    /** Study: what the app knows about each opposing Pokémon seen so far: the stats still possible, and what it can't do this turn. */
    void showKnown() {
        Battle b = host.battle;
        if (b == null) return;
        String f = b.formatId();
        boolean champ = f.contains("champions"), random = f.contains("random");
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(4), dp(18), dp(8));
        final String[] SN = {"HP", "Atk", "Def", "SpA", "SpD", "Spe"};
        int shown = 0;
        for (Battle.Mon m : b.foe().team.values()) {
            if (!m.seen) continue;
            shown++;
            Battle.Shown sh = b.foe().shownFor(m.species);
            Dex.Mon dm = Dex.mon(m.species);
            b.recallSpeed(m);
            box.addView(Views.text(host, m.species + (m.fainted ? "  (fainted)" : ""), 15, MainActivity.C_TEXT, true), Views.full(-1, shown == 1 ? 4 : 14));
            List<String> facts = new ArrayList<>();
            String item = b.itemId(m);
            if (m.item != null && m.item.isEmpty()) facts.add("no item left");
            else if (!item.isEmpty()) facts.add(Dex.itemName(item));
            if (sh != null && !sh.nature.isEmpty()) facts.add(sh.nature);
            boolean active = false;
            for (Battle.Mon am : b.foe().active) if (am == m) active = true;
            if (active && !m.fainted) {
                String lk = b.lockedInto(m);
                if (lk != null) facts.add("locked into " + lk);
                if (m.acted) for (String mv : sh != null ? sh.moves : new ArrayList<>(m.used)) if (Battle.firstTurnOnly(Login.toId(mv))) facts.add(BattleSheets.sheetName(mv, 2) + " is spent");
                String po = b.protectOdds(m);
                if (po != null) facts.add("Protect works " + po);
            }
            if (!facts.isEmpty()) box.addView(Views.text(host, TextUtils.join(" · ", facts), 12.5f, host.C_DIM, false), Views.full(-1, 2));
            if (dm == null || random) { box.addView(Views.text(host, random ? "Random battle: its stats are the usual ones." : "No data for its stats.", 12.5f, host.C_DIM, false), Views.full(-1, 2)); continue; }
            int steps = Calc.speSteps(champ);
            SpannableStringBuilder sb = new SpannableStringBuilder();
            for (int st = 0; st < 6; st++) {
                boolean[] out = st == 5 ? m.speOut : m.statOut == null ? null : m.statOut[st];
                int lo = Integer.MAX_VALUE, hi = -1, pLo = Integer.MAX_VALUE, pHi = -1, total = 0, left = 0;
                for (int lean = 0; lean < 3; lean++) {
                    if (st == 5 ? !Calc.leanOk(sh, lean) : !Calc.leanOk(sh, st, lean)) continue;
                    for (int step = 0; step < steps; step++) {
                        total++;
                        if (out != null && out[Calc.speIdx(lean, step)]) continue;
                        left++;
                        int v = st == 5 ? Calc.speAt(dm, m.level, champ, lean, step) : Calc.statAt(dm, m.level, champ, st, lean, step);
                        lo = Math.min(lo, v); hi = Math.max(hi, v);
                        pLo = Math.min(pLo, step); pHi = Math.max(pHi, step);
                    }
                }
                if (hi < 0) continue;
                if (sb.length() > 0) sb.append("\n");
                int s0 = sb.length();
                sb.append(SN[st]).append("  ").append(lo == hi ? String.valueOf(lo) : lo + "–" + hi);
                sb.setSpan(new ForegroundColorSpan(MainActivity.C_TEXT), s0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                int mul = champ ? 1 : 4;
                sb.append("   ").append(pLo == pHi ? String.valueOf(pLo * mul) : pLo * mul + "–" + pHi * mul).append(champ ? " points" : " EVs");
                if (left < total) {
                    int s1 = sb.length();
                    sb.append("   narrowed");
                    sb.setSpan(new ForegroundColorSpan(0xFFFFD34D), s1, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            TextView t = Views.text(host, "", 13, host.C_DIM, false);
            t.setText(sb);
            t.setLineSpacing(dp(2), 1f);
            box.addView(t, Views.full(-1, 4));
        }
        if (shown == 0) box.addView(Views.text(host, "None of their Pokémon has been on the field yet.", 13, host.C_DIM, false));
        ScrollView sv = new ScrollView(host);
        sv.addView(box);
        sv.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.min(dp(520), (int) (host.getResources().getDisplayMetrics().heightPixels * 0.66f))));
        new Sheet(host).setTitle("What is known").setView(sv).setNegativeButton("Close", null).show();
    }

    /** "takes ≤62%": the hardest hit the opposing Pokémon on the field could land on one of your bench, from the moves known. Null when there's no estimate. */
    String incoming(JSONObject p) {
        Battle b = host.battle;
        if (b == null || !Dex.loaded() || p == null || BattleControls.fainted(p)) return null;
        try {
            String f = b.formatId();
            boolean champ = f.contains("champions"), random = f.contains("random");
            Battle.Mon me = b.mine().mon(Battle.identName(p.optString("ident")));
            Calc.Poke mine = Calc.mine(me, p);
            Calc.Field fl = Calc.field(b, b.mine());
            float worst = -1;
            for (int j = 0; j < b.activeCount; j++) {
                Battle.Mon m = b.foe().active[j];
                if (m == null || m.fainted) continue;
                Battle.Shown sh = b.foe().shownFor(m.species);
                b.recallSpeed(m);
                Calc.Poke fp = Calc.foe(m, champ, random, sh);
                String lk = b.lockedInto(m);
                for (String raw : sh != null ? sh.moves : new ArrayList<>(m.used)) {
                    String id = Login.toId(raw);
                    if (lk != null && !Login.toId(lk).equals(id)) continue;
                    if (Battle.firstTurnOnly(id) && m.acted) continue;
                    Dex.Move dm = Dex.move(id, champ);
                    if (dm == null || dm.cat == '-') continue;
                    Calc.Result r = Calc.damage(fp, mine, id, fl);
                    if (r != null && !r.immune) worst = Math.max(worst, r.maxPct());
                }
            }
            if (worst < 0) return null;
            return worst >= mine.hpFrac * 100f ? "may be KO'd" : "takes ≤" + Calc.Result.fmt(worst) + "%";
        } catch (RuntimeException e) { return null; }
    }

    /** Options / More → Training scorecard: how the calls have gone, what is missed most, and the misses as a deck for a flashcard trainer. */
    void showScorecard() {
        List<String[]> all = Train.load(host);
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(4), dp(18), dp(8));
        long week = System.currentTimeMillis() - 7L * 86_400_000L;
        final String[] kinds = {Train.K_DMG, Train.K_PLAY, Train.K_ORDER, Train.K_LIVE, Train.K_LEAD};
        int any = 0, looks = 0, looksWeek = 0;
        for (String[] r : all) if (r[2].equals("look")) { looks++; try { if (Long.parseLong(r[0]) >= week) looksWeek++; } catch (NumberFormatException ignored) { } }
        for (String k : kinds) {
            int r7 = 0, w7 = 0, rA = 0, wA = 0, aside = 0, rS = 0, wS = 0;
            for (String[] r : all) {
                if (!r[2].equals(k)) continue;
                if (r.length > 9 && r[9].equals("0")) { if (r[6].equals("right")) rS++; else if (r[6].equals("wrong")) wS++; continue; } // made in Study: counted apart
                boolean recent = false;
                try { recent = Long.parseLong(r[0]) >= week; } catch (NumberFormatException ignored) { }
                if (r[6].equals("right")) { rA++; if (recent) r7++; }
                else if (r[6].equals("wrong")) { wA++; if (recent) w7++; }
                else aside++;
            }
            if (rA + wA + aside + rS + wS == 0) continue;
            any++;
            box.addView(Views.text(host, Train.kindName(k), 15, MainActivity.C_TEXT, true), Views.full(-1, any == 1 ? 4 : 12));
            String line = (r7 + w7 > 0 ? "Last 7 days  " + Math.round(100f * r7 / (r7 + w7)) + "%  (" + r7 + " of " + (r7 + w7) + ")\n" : "")
                    + (rA + wA > 0 ? "All time  " + Math.round(100f * rA / (rA + wA)) + "%  (" + rA + " of " + (rA + wA) + ")" : "Nothing graded yet")
                    + (aside > 0 ? "\n" + aside + " set aside (rolls, critical hits, turns that never tested the call)" : "")
                    + (rS + wS > 0 ? "\nIn Study  " + Math.round(100f * rS / (rS + wS)) + "%  (" + rS + " of " + (rS + wS) + ")" : "");
            box.addView(Views.text(host, line, 13, host.C_DIM, false), Views.full(-1, 2));
        }
        if (any == 0) box.addView(Views.text(host, "No calls yet. Play a battle in Train mode: before each turn is sent the app asks what you expect, and grades it when the turn has played out.", 13, host.C_DIM, false));
        if (looks > 0) {
            box.addView(Views.text(host, "Field look-ups", 15, MainActivity.C_TEXT, true), Views.full(-1, 12));
            box.addView(Views.text(host, "Last 7 days  " + looksWeek + "\nAll time  " + looks, 13, host.C_DIM, false), Views.full(-1, 2));
        }
        // What is missed most: the same call about the same thing, wrong more than once comes first
        java.util.LinkedHashMap<String, int[]> miss = new java.util.LinkedHashMap<>();
        java.util.Map<String, String[]> lastOf = new java.util.HashMap<>();
        for (String[] r : all) {
            if (!r[6].equals("wrong") || r[2].equals(Train.K_PLAY) || r[2].equals(Train.K_LEAD)) continue;
            String key = r[2] + "\t" + r[3];
            int[] n = miss.get(key);
            if (n == null) miss.put(key, n = new int[1]);
            n[0]++;
            lastOf.put(key, r);
        }
        List<String> keys = new ArrayList<>(miss.keySet());
        keys.sort((x, y) -> miss.get(y)[0] - miss.get(x)[0]);
        if (!keys.isEmpty()) box.addView(Views.text(host, "Missed most", 15, MainActivity.C_TEXT, true), Views.full(-1, 14));
        org.json.JSONArray cards = new org.json.JSONArray();
        for (int i = 0; i < keys.size(); i++) {
            String[] r = lastOf.get(keys.get(i));
            String[] q = cardFor(r);
            if (i < 12) box.addView(Views.text(host, q[0] + "\nCalled " + r[4] + " · was " + r[5] + (miss.get(keys.get(i))[0] > 1 ? " · " + miss.get(keys.get(i))[0] + " times" : ""), 13, host.C_DIM, false), Views.full(-1, 6));
            try { cards.put(new JSONObject().put("front", q[0]).put("back", q[1])); } catch (org.json.JSONException ignored) { }
        }
        ScrollView sv = new ScrollView(host);
        sv.addView(box);
        sv.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.min(dp(520), (int) (host.getResources().getDisplayMetrics().heightPixels * 0.66f))));
        Sheet sh = new Sheet(host).setTitle("Training scorecard").setView(sv).setNegativeButton("Close", null);
        if (cards.length() > 0) sh.setPositiveButton("Save misses", (d, w) -> {
            try {
                host.deckJson = new JSONObject().put("format", "fluency-trainer-deck").put("version", 1)
                        .put("name", "Showdown Lite: my missed calls").put("cards", cards).toString(2);
            } catch (org.json.JSONException e) { return; }
            android.content.Intent in = new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("application/json")
                    .putExtra(android.content.Intent.EXTRA_TITLE, "showdown-lite-missed-calls.json");
            try { host.startActivityForResult(in, MainActivity.REQ_DECK); } catch (Exception e) { host.notice("No file picker on this phone."); }
        });
        sh.show();
    }

    /** A missed call as a flashcard: {front, back}. */
    static String[] cardFor(String[] r) {
        String[] s = r[3].split("\\|");
        if (r[2].equals(Train.K_DMG) && s.length == 3) return new String[]{s[0] + "'s " + s[1] + " into " + s[2] + ": KO, half or more, or less?", r[5]};
        if (r[2].equals(Train.K_ORDER)) return new String[]{"Who moves first: " + r[3] + "?", r[5]};
        if (r[2].equals(Train.K_LIVE)) return new String[]{"Does it last the turn: " + r[3] + "?", r[5]};
        return new String[]{r[3], r[5]};
    }
}
