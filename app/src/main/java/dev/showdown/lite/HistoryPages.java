package dev.showdown.lite;

import static dev.showdown.lite.Views.dp;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** The History tab and the saved replays page: the lists, their filters, and opening a battle's replay. Drawn into MainActivity's page column. */
final class HistoryPages {
    private final MainActivity act;
    private final SharedPreferences prefs;

    HistoryPages(MainActivity act, SharedPreferences prefs) {
        this.act = act;
        this.prefs = prefs;
    }

    /** Whether a comma-separated species list has this one, allowing for forms ("Urshifu" at preview, "Urshifu-Rapid-Strike" on the field). */
    static boolean inCsv(String csv, String sp) {
        if (csv.isEmpty()) return false;
        for (String x : csv.split(",")) if (x.equals(sp) || x.startsWith(sp + "-") || sp.startsWith(x + "-")) return true;
        return false;
    }

    /**
     * Both teams in one strip: one side's Pokémon, "vs", the other's. With team preview, the ones that stayed
     * on the bench are faded and the leads have a line under them (blue for the left side, red for the right).
     */
    View teamsRow(String leftLabel, String leftCsv, String leftBrought, String leftLeads,
                          String rightLabel, String rightCsv, String rightBrought, String rightLeads) {
        String[] l = leftCsv.isEmpty() ? new String[0] : leftCsv.split(","), r = rightCsv.isEmpty() ? new String[0] : rightCsv.split(",");
        int n = Math.max(4, Math.max(l.length, r.length));
        float wdp = act.getResources().getDisplayMetrics().widthPixels / act.getResources().getDisplayMetrics().density;
        // One row per team, so six icons fit at a size you can recognise (the single strip made them 24dp).
        boolean two = true;
        int slot = two ? (int) Math.min(40, (wdp - 28 - 28 - 34) / n) : (int) Math.min(34, (wdp - 28 - 28 - 20) / (2 * n)); // page and card padding, the label
        LinearLayout row = two ? new LinearLayout(act) : Emerald.hrow(act);
        if (two) row.setOrientation(LinearLayout.VERTICAL);
        for (int side = 0; side < 2; side++) {
            String[] sp = side == 0 ? l : r;
            String brought = side == 0 ? leftBrought : rightBrought, leads = side == 0 ? leftLeads : rightLeads;
            LinearLayout g = new LinearLayout(act);
            g.setGravity(two || side == 0 ? Gravity.START | Gravity.CENTER_VERTICAL : Gravity.END);
            if (two) {
                if (sp.length == 0) continue;
                TextView who = Views.text(act, side == 0 ? leftLabel : rightLabel, 10.5f, side == 0 ? PsLog.ME : PsLog.FOE, true);
                g.addView(who, new LinearLayout.LayoutParams(dp(34), -2));
            }
            for (String x : sp) {
                // The tile behind an icon says what it did, and the icon itself is never faded: filled in the
                // side's colour = led, outlined = came in later, no tile = stayed on the bench.
                LinearLayout cell = new LinearLayout(act);
                cell.setGravity(Gravity.CENTER);
                boolean led = inCsv(leads, x), cameIn = !brought.isEmpty() && inCsv(brought, x);
                if (led) cell.setBackground(Views.round(side == 0 ? (Emerald.dark ? 0xFF27406B : 0xFFC9DAFA) : (Emerald.dark ? 0xFF6B2F2C : 0xFFF8CFCB), 9));
                else if (cameIn) {
                    GradientDrawable o = Views.round(0x00000000, 9);
                    o.setStroke(dp(1.5f), Emerald.dark ? 0xFF4A5466 : 0xFF9AA0B5);
                    cell.setBackground(o);
                }
                ImageView iv = new ImageView(act);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                Icons.load(iv, x);
                iv.setContentDescription(x + (led ? ", led" : cameIn ? ", came in later" : brought.isEmpty() ? "" : ", stayed on the bench"));
                cell.addView(iv, new LinearLayout.LayoutParams(dp(slot - 6), dp(Math.round((slot - 6) * 0.9f))));
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(dp(slot - 2), dp(Math.round(slot * 0.9f)));
                cp.rightMargin = dp(2);
                g.addView(cell, cp);
            }
            if (two) { row.addView(g, Views.full(-1, side == 0 ? 0 : 2)); continue; }
            row.addView(g, new LinearLayout.LayoutParams(0, -2, 1));
            if (side == 0) {
                TextView vs = Views.text(act, "vs", 10, Emerald.DIM, false);
                vs.setGravity(Gravity.CENTER);
                row.addView(vs, new LinearLayout.LayoutParams(dp(20), -2));
            }
        }
        return row;
    }

    /** "Dec 4 · 10:47 PM"; the year only when it isn't this one. */
    /** "Dec 5", with the year when it isn't this one. */
    static String dayDate(long t) {
        java.util.Calendar c = java.util.Calendar.getInstance(), now = java.util.Calendar.getInstance();
        c.setTimeInMillis(t);
        return new java.text.SimpleDateFormat(c.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR) ? "MMM d" : "MMM d, yyyy", java.util.Locale.getDefault()).format(new java.util.Date(t));
    }

    static String shortDate(long t) {
        java.util.Calendar c = java.util.Calendar.getInstance(), now = java.util.Calendar.getInstance();
        c.setTimeInMillis(t);
        String pat = c.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR) ? "MMM d · h:mm a" : "MMM d, yyyy · h:mm a";
        return new java.text.SimpleDateFormat(pat, java.util.Locale.getDefault()).format(new java.util.Date(t));
    }
    /** The replays page's filters: the search text and All / Won / Lost (0/1/2). */
    String replayQuery = "";
    int replayResult = 0;

    void buildReplays() {
        act.pageHeader("Saved replays", "");
        TextView where = Emerald.dim(act, "Folder: " + ReplayFiles.folderLabel(act, prefs)
                + (act.opt("replaySave", false) ? "" : "  ·  saving is off (Options)"), 13);
        where.setSingleLine(false);
        act.homeCol.addView(where, Views.full(-1, 10));
        EditText q = act.field("Search: player, Pokémon or format", false);
        q.setText(replayQuery);
        if (Emerald.dark) q.setBackground(Views.round(Emerald.BTN, 10)); // on the page, not in a card: needs its own fill
        act.homeCol.addView(q, Views.full(46, 10));
        LinearLayout chips = new LinearLayout(act);
        act.homeCol.addView(chips, Views.full(-2, 8));
        TextView count = Emerald.dim(act, "", 13);
        act.homeCol.addView(count, Views.full(-1, 8));
        LinearLayout list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        act.homeCol.addView(list, Views.full(-1, 0));
        TextView loading = Emerald.dim(act, "Loading…", 14);
        list.addView(loading, Views.full(-1, 12));
        new Thread(() -> {
            List<ReplayFiles.Item> items = ReplayFiles.list(act, prefs);
            org.json.JSONObject cache;
            try { cache = new org.json.JSONObject(prefs.getString("replayIdx", "{}")); } catch (Exception e) { cache = new org.json.JSONObject(); }
            int before = cache.length();
            List<ReplayFiles.Info> infos = new ArrayList<>();
            for (ReplayFiles.Item it : items) infos.add(ReplayFiles.info(act, prefs, it, cache));
            // forget files that are gone, save what was read
            org.json.JSONObject keep = new org.json.JSONObject();
            for (ReplayFiles.Item it : items) { org.json.JSONObject o = cache.optJSONObject(it.name); if (o != null) try { keep.put(it.name, o); } catch (Exception ignored) { } }
            if (keep.length() != before || cache.length() != keep.length()) prefs.edit().putString("replayIdx", keep.toString()).apply();
            act.main.post(() -> {
                if (act.homeMode != MainActivity.M_REPLAYS) return;
                list.removeAllViews();
                if (items.isEmpty()) {
                    TextView t = Views.text(act, "No replays in this folder yet. Turn on Save replays in Options, then finish a battle.", 15, Emerald.NAVY, false);
                    list.addView(t, Views.full(-1, 12));
                    q.setVisibility(View.GONE);
                    return;
                }
                java.text.DateFormat df = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT);
                String me = Login.toId(act.username == null ? "" : act.username);
                List<View> rows = new ArrayList<>();
                for (int k = 0; k < items.size(); k++) {
                    ReplayFiles.Item it = items.get(k);
                    ReplayFiles.Info in = infos.get(k);
                    LinearLayout w = new LinearLayout(act);
                    w.setOrientation(LinearLayout.VERTICAL);
                    w.setBackground(Emerald.button(Emerald.WIN));
                    w.setPadding(dp(16), dp(10), dp(16), dp(10));
                    String title = it.name.replaceFirst("(?i)\\.html$", "").replaceFirst("^\\d{4}-\\d\\d-\\d\\d \\d\\d-\\d\\d ", "");
                    boolean mine = !me.isEmpty() && (Login.toId(in.p1).equals(me) || Login.toId(in.p2).equals(me));
                    String res = in.winner.isEmpty() || !mine ? "" : Login.toId(in.winner).equals(me) ? "Won" : "Lost";
                    // The same row as History: "Lost vs jinoj", then the format and the date (not the file's name).
                    int dash = title.indexOf(" - ");
                    String fmtName = dash > 0 ? title.substring(0, dash) : "";
                    String p1 = in.p1, p2 = in.p2;
                    if (p1.isEmpty() && dash > 0) { // a file whose players couldn't be read: its name still says who played
                        String[] vs = title.substring(dash + 3).split(" vs ", 2);
                        if (vs.length == 2) { p1 = vs[0]; p2 = vs[1]; mine = !me.isEmpty() && (Login.toId(p1).equals(me) || Login.toId(p2).equals(me)); }
                    }
                    String foeName = !mine ? "" : Login.toId(p1).equals(me) ? p2 : p1;
                    fmtName = fmtName.replaceFirst("^Gen 9 Champions ", "Champions · ").replaceFirst("^Gen 9 ", "");
                    LinearLayout top = Emerald.hrow(act);
                    if (!res.isEmpty()) top.addView(Views.text(act, res + "  ", 16, res.equals("Won") ? Emerald.good() : Emerald.bad(), true));
                    TextView tt = Emerald.title(act, mine ? "vs " + foeName : p1.isEmpty() ? title : p1 + " vs " + p2, 16);
                    tt.setSingleLine();
                    tt.setEllipsize(TextUtils.TruncateAt.END);
                    top.addView(tt, MainActivity.textWeight());
                    w.addView(top);
                    String sub = (fmtName.isEmpty() ? "" : fmtName + "  ·  ") + (it.time > 0 ? shortDate(it.time) : "")
                            + (in.turns > 0 ? "  ·  " + in.turns + (in.turns == 1 ? " turn" : " turns") : "")
                            + (in.winner.isEmpty() ? "  ·  no result saved" : "");
                    if (!sub.isEmpty()) {
                        TextView st2 = Emerald.dim(act, sub, 13);
                        st2.setSingleLine(false); // the date wraps under a long format name instead of being cut off
                        w.addView(st2, Views.full(-1, 3));
                    }
                    // Both teams, as in History: your side at the left when you played, else player 1.
                    int ls = mine && Login.toId(p2).equals(me) ? 1 : 0;
                    if (!in.teamCsv(0).isEmpty() || !in.teamCsv(1).isEmpty())
                        w.addView(teamsRow(mine ? "You" : "P1", in.teamCsv(ls), in.broughtCsv(ls), String.join(",", in.leads[ls]),
                                mine ? "Foe" : "P2", in.teamCsv(1 - ls), in.broughtCsv(1 - ls), String.join(",", in.leads[1 - ls])), Views.full(-1, 6));
                    w.setTag(new Object[]{(title + " " + in.search()).toLowerCase(java.util.Locale.ROOT), res});
                    w.setClickable(true);
                    w.setOnClickListener(v -> openReplay(it.uri, History.lookup(prefs, null, it.name)));
                    w.setOnLongClickListener(v -> {
                        new Sheet(act)
                                .setMessage("Delete this replay?\n\n" + title)
                                .setPositiveButton("Delete", (d, x) -> {
                                    if (!ReplayFiles.delete(act, it.uri)) act.notice("Couldn't delete it.");
                                    act.builtMode = -1;
                                    act.refresh();
                                })
                                .setNegativeButton("Cancel", null).show();
                        return true;
                    });
                    list.addView(w, Views.full(-1, 12));
                    rows.add(w);
                }
                Runnable filter = () -> {
                    String[] words = replayQuery.trim().toLowerCase(java.util.Locale.ROOT).split("\\s+");
                    int n = 0;
                    for (View r : rows) {
                        Object[] tag = (Object[]) r.getTag();
                        String hay = (String) tag[0], res = (String) tag[1];
                        boolean ok = replayResult == 0 || (replayResult == 1 ? res.equals("Won") : res.equals("Lost"));
                        for (String wd : words) if (!wd.isEmpty() && !hay.contains(wd) && !hay.replace("-", " ").contains(wd)) ok = false;
                        r.setVisibility(ok ? View.VISIBLE : View.GONE);
                        if (ok) n++;
                    }
                    count.setText(n == rows.size() ? rows.size() + (rows.size() == 1 ? " replay" : " replays") : n + " of " + rows.size() + " replays");
                };
                Runnable[] drawChips = new Runnable[1];
                drawChips[0] = () -> {
                    chips.removeAllViews();
                    chips.addView(chipRow(java.util.Arrays.asList("All", "Won", "Lost"), replayResult, i -> {
                        replayResult = i;
                        drawChips[0].run();
                        filter.run();
                    }));
                };
                drawChips[0].run();
                q.addTextChangedListener(new TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence x, int a2, int b2, int c2) { }
                    @Override public void onTextChanged(CharSequence x, int a2, int b2, int c2) { }
                    @Override public void afterTextChanged(Editable e) { replayQuery = e.toString(); filter.run(); }
                });
                filter.run();
            });
        }, "replay-list").start();
    }

    /** What the History page shows. Its format is also the one Reports uses. */
    final HistoryFilter filter = new HistoryFilter();
    final ReportSteps steps = new ReportSteps();
    private ReportSteps.View shown; // the view on screen

    private ReportSteps.View view() {
        ReportSteps.View v = new ReportSteps.View();
        v.format = filter.format;
        v.player = filter.player;
        v.team = filter.team;
        v.days = filter.days;
        v.tab = filter.result;
        v.query = filter.query;
        return v;
    }

    /** A filter was changed by a tap: remember the view it was made from, and draw the new one. */
    private void changed(boolean toTop) {
        if (shown != null) {
            shown.query = queryBefore != null ? queryBefore : filter.query;
            shown.scroll = act.homeScroll.getScrollY();
            steps.move(shown, view());
        }
        queryBefore = null;
        redraw();
        if (toTop) act.homeScroll.scrollTo(0, 0);
    }

    private String queryBefore; // the search text a tap is about to clear

    private void redraw() {
        act.hideKeyboard();
        act.builtMode = -1;
        act.refresh();
    }

    /** Back on History: undoes the last tap that changed a filter. False when there is none left. */
    boolean undo() {
        ReportSteps.View v = steps.back(view());
        if (v == null) return false;
        filter.format = v.format;
        filter.player = v.player;
        filter.team = v.team;
        filter.days = v.days;
        filter.result = v.tab;
        filter.query = v.query;
        act.returning = true; // as many cards as before, so its place can be found again
        cardsDrawn = v.cards;
        redraw();
        act.returning = false;
        act.scrollBack(MainActivity.M_HISTORY, v.scroll);
        return true;
    }

    /** Every battle of one player in this format, with the record on top. */
    private void onlyPlayer(String name) {
        queryBefore = filter.query;
        filter.player = name;
        filter.team = "";
        filter.query = "";
        filter.days = filter.result = 0;
        changed(true);
    }

    /** Opens History on every battle that waits for review, with no other filter left on. */
    void toReview() {
        filter.player = filter.team = filter.query = "";
        filter.days = 0;
        filter.result = 3;
        act.builtMode = -1;
        act.go(MainActivity.M_HISTORY);
    }

    /** A row of filter chips (like the pickers' sort chips); onPick gets the chosen index. */
    View chipRow(List<String> names, int sel, java.util.function.IntConsumer onPick) { return chipRow(names, sel, onPick, 12, 8); }

    /** padDp and gapDp: the five reasons for a loss are set a little closer so the last one isn't cut off. */
    View chipRow(List<String> names, int sel, java.util.function.IntConsumer onPick, int padDp, int gapDp) {
        LinearLayout row = Emerald.hrow(act);
        for (int i = 0; i < names.size(); i++) {
            int ix = i;
            boolean on = i == sel;
            // A filter is not an action: the chosen chip is tinted and outlined, not filled like a primary button.
            int acc = Emerald.ACCENT == Emerald.WIN ? Emerald.VAL : Emerald.ACCENT;
            TextView t = Views.text(act, names.get(i), 13, on ? (Emerald.dark ? 0xFF9DBDFF : acc) : Emerald.TTL, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(padDp), 0, dp(padDp), 0);
            GradientDrawable cg = Views.round(on ? (Emerald.dark ? 0xFF1E2C47 : 0xFFE3EAFB) : Emerald.BTN == Emerald.WIN ? Emerald.FIELD : Emerald.BTN, Views.R_ROUND);
            if (on) cg.setStroke(dp(1), acc);
            t.setBackground(cg);
            t.setOnClickListener(v -> onPick.accept(ix));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(32));
            if (i > 0) p.leftMargin = dp(gapDp);
            row.addView(t, p);
        }
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(act);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(row);
        return hs;
    }

    static String record(int w, int l, int t) {
        int n = w + l;
        return w + "–" + l + (t > 0 ? "–" + t : "") + (n > 0 ? "  ·  " + Math.round(100f * w / n) + "% won" : "");
    }

    private static void addPill(LinearLayout pills, TextView pill) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(34));
        if (pills.getChildCount() > 0) p.leftMargin = dp(8);
        pills.addView(pill, p);
    }

    private int cardsDrawn; // battles on the History page now; it draws more as it is scrolled

    /** Account → Match history: every battle, narrowed by filters and a search, with the record over what they leave, and your Elo over time. */
    void buildHistory() {
        List<History.E> all = History.all(prefs);
        act.pageHeader("History", all.size() + (all.size() == 1 ? " battle" : " battles"));
        if (all.isEmpty()) {
            TextView t = Views.text(act, "No battles yet. Every battle you finish from now on shows up here, with your Elo after it on rated ladders.", 15, Emerald.dark ? Emerald.DIM : Emerald.NAVY, false);
            act.homeCol.addView(t, Views.full(-1, 12));
            LinearLayout files = act.groupCard();
            act.addRow(files, act.listRow("Saved replay files", "", "", v -> act.go(MainActivity.M_REPLAYS)));
            act.addWin(files, 16);
            return;
        }
        // Formats, most played first
        java.util.LinkedHashMap<String, Integer> count = new java.util.LinkedHashMap<>();
        java.util.Map<String, String> names = new java.util.HashMap<>();
        for (History.E e : all) { count.merge(e.format, 1, Integer::sum); if (!names.containsKey(e.format)) names.put(e.format, e.fmtName()); }
        List<String> fmts = new ArrayList<>(count.keySet());
        fmts.sort((a, b) -> count.get(b) - count.get(a));
        if (!filter.format.isEmpty() && !count.containsKey(filter.format)) filter.format = "";
        if (fmts.size() == 1) filter.format = fmts.get(0);
        List<History.E> inFmt = new ArrayList<>();
        for (History.E e : all) if (filter.format.isEmpty() || e.format.equals(filter.format)) inFmt.add(e);
        java.util.Map<String, HistoryFilter.Foe> foes = HistoryFilter.foes(all, filter.format);
        if (!filter.player.isEmpty() && !foes.containsKey(HistoryFilter.id(filter.player))) filter.player = "";
        // Teams by their permanent id, named as they are now (or, no longer saved, as in their newest battle)
        java.util.LinkedHashMap<String, String> teams = new java.util.LinkedHashMap<>();
        for (History.E e : inFmt) { String k = Ledger.teamKey(prefs, e); if (!k.isEmpty() && !teams.containsKey(k)) teams.put(k, e.team); }
        for (Teams.T x : Teams.all(prefs)) if (teams.containsKey(x.id)) teams.put(x.id, x.name);
        if (!filter.team.isEmpty() && !teams.containsKey(filter.team)) filter.team = "";
        shown = view();

        // One row of filters, as in Reports: player, format, team, period
        LinearLayout pills = Emerald.hrow(act);
        if (filter.player.isEmpty()) addPill(pills, act.reportPages.filterPill("Any player", false, v -> {
            List<Picker.Entry> es = new ArrayList<>();
            for (HistoryFilter.Foe f : foes.values())
                es.add(new Picker.Entry(f.name, f.name, f.record() + "  ·  " + f.games() + (f.games() == 1 ? " battle" : " battles")));
            Picker.show(act, "Battles against", es, true, name -> { filter.player = name; changed(true); });
        }));
        else {
            TextView pl = act.reportPages.filterPill("", true, v -> { filter.player = ""; changed(true); });
            pl.setText("vs " + filter.player + "  ✕");
            pl.setContentDescription("Only battles against " + filter.player + ". Tap to show every player.");
            addPill(pills, pl);
        }
        if (fmts.size() > 1) {
            List<String> fmtNames = new ArrayList<>();
            fmtNames.add("All formats");
            for (String f : fmts) fmtNames.add(names.get(f));
            addPill(pills, act.reportPages.filterPill(filter.format.isEmpty() ? "All formats" : names.get(filter.format), !filter.format.isEmpty(), v -> new Sheet(act).setTitle("Format")
                    .setItems(fmtNames.toArray(new String[0]), (d, i) -> { filter.format = i == 0 ? "" : fmts.get(i - 1); changed(true); }).show()));
        }
        if (teams.size() > 1 || !filter.team.isEmpty()) {
            List<String> ids = new ArrayList<>(teams.keySet()), items = new ArrayList<>();
            items.add("Any team");
            for (String k : ids) items.add(teams.get(k));
            addPill(pills, act.reportPages.filterPill(filter.team.isEmpty() ? "Any team" : teams.get(filter.team), !filter.team.isEmpty(), v -> new Sheet(act).setTitle("Team")
                    .setItems(items.toArray(new String[0]), (d, i) -> { filter.team = i == 0 ? "" : ids.get(i - 1); changed(true); }).show()));
        }
        String[] periods = {"All time", "Last 7 days", "Last 30 days", "Last 90 days"};
        int[] days = {0, 7, 30, 90};
        int pi = filter.days == 7 ? 1 : filter.days == 30 ? 2 : filter.days == 90 ? 3 : 0;
        addPill(pills, act.reportPages.filterPill(periods[pi], filter.days > 0, v -> new Sheet(act).setTitle("Period")
                .setItems(periods, (d, i) -> { filter.days = days[i]; changed(true); }).show()));
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(act);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setHorizontalFadingEdgeEnabled(true); // fades out at the right: there is more to scroll to
        hs.setFadingEdgeLength(dp(44));
        hs.addView(pills);
        act.homeCol.addView(hs, Views.full(-2, 10));
        EditText hq = act.field("Search: player, Pokémon, team or format", false);
        if (Emerald.dark) hq.setBackground(Views.round(Emerald.BTN, 10));
        hq.setText(filter.query);
        act.homeCol.addView(hq, Views.full(46, 10));

        // The record of the battles the filters and the search leave (Won / Lost only choose what is listed)
        LinearLayout sw = Emerald.win(act);
        TextView recLabel = Emerald.label(act, "");
        recLabel.setSingleLine(true);
        recLabel.setEllipsize(TextUtils.TruncateAt.END);
        sw.addView(recLabel);
        TextView rec = Emerald.value(act, "", 20), rec10 = Emerald.dim(act, "", 14);
        sw.addView(rec, Views.full(-1, 4));
        sw.addView(rec10, Views.full(-1, 4));
        act.addWin(sw, 12);

        // Elo over time (rated battles of one format); it is the format's, so it goes when one player, a team or a search is looked at
        LinearLayout ew = null;
        long since = filter.days > 0 ? System.currentTimeMillis() - filter.days * 86_400_000L : 0;
        boolean anyRated = false;
        for (History.E e : inFmt) if (e.time >= since && (e.gamesBefore >= 0 || e.elo >= 0)) anyRated = true;
        if (!filter.format.isEmpty() && anyRated && filter.player.isEmpty() && filter.team.isEmpty()) {
            List<Integer> elo = new ArrayList<>();
            for (int i = inFmt.size() - 1; i >= 0; i--) if (inFmt.get(i).elo >= 0 && inFmt.get(i).time >= since) elo.add(inFmt.get(i).elo);
            ew = Emerald.win(act);
            ew.addView(Emerald.label(act, "Elo"));
            if (elo.size() >= 2) {
                int[] a = new int[elo.size()];
                for (int i = 0; i < a.length; i++) a[i] = elo.get(i);
                int d = a[a.length - 1] - a[0];
                ew.addView(Emerald.value(act, a[a.length - 1] + "  (" + (d >= 0 ? "+" : "") + d + " over " + a.length + " rated battles)", 16), Views.full(-1, 4));
                ew.addView(new EloChart(act, a), Views.full(150, 8));
            } else {
                TextView note = Emerald.dim(act, elo.isEmpty() ? "Your Elo shows here once pokemonshowdown.com has the new rating; the chart appears after two rated battles."
                        : "Elo " + elo.get(0) + ". The chart appears after one more rated battle.", 14);
                note.setSingleLine(false);
                ew.addView(note, Views.full(-1, 4));
            }
            act.addWin(ew, 12);
        }
        final View eloWin = ew;

        // The battles: All / Won / Lost / To review, and their order
        act.homeCol.addView(Emerald.label(act, "Battles"), Views.full(-1, 18));
        LinearLayout hChips = new LinearLayout(act);
        act.homeCol.addView(hChips, Views.full(-2, 8));
        TextView hCount = Emerald.dim(act, "", 13);
        LinearLayout countRow = Emerald.hrow(act);
        countRow.addView(hCount, MainActivity.textWeight());
        countRow.addView(act.reportPages.filterPill(HistoryFilter.ORDERS[filter.order], filter.order > 0, v -> new Sheet(act).setTitle("Order")
                .setItems(HistoryFilter.ORDERS, (d, i) -> { filter.order = i; redraw(); }).show()), new LinearLayout.LayoutParams(-2, dp(34)));
        act.homeCol.addView(countRow, Views.full(-1, 8));
        boolean anyTeams = false;
        for (History.E e : inFmt) if (!e.mine.isEmpty()) { anyTeams = true; break; }
        if (anyTeams) {
            TextView key = Emerald.dim(act, "Behind an icon: a filled tile led, an outlined tile came in later, no tile stayed on the bench. Hold a battle to review it: why you lost, and a note.", 12);
            key.setSingleLine(false);
            key.setPadding(dp(4), 0, dp(4), 0);
            act.homeCol.addView(key, Views.full(-1, 6));
        }
        // A battle's card is only made when it is about to scroll into view: making all of them at once is
        // what used to hold the page back for half a second.
        LinearLayout rowsBox = new LinearLayout(act);
        rowsBox.setOrientation(LinearLayout.VERTICAL);
        act.homeCol.addView(rowsBox, Views.full(-1, 0));
        View[] rowView = new View[all.size()]; // by a battle's place in all
        java.util.function.IntFunction<View> makeRow = i -> {
            History.E e = all.get(i);
            LinearLayout bw = new LinearLayout(act);
            bw.setOrientation(LinearLayout.VERTICAL);
            bw.setBackground(Emerald.button(Emerald.WIN));
            bw.setPadding(dp(14), dp(10), dp(14), dp(8));
            LinearLayout top = Emerald.hrow(act);
            TextView res = Views.text(act, e.result == 'W' ? "Won" : e.result == 'L' ? "Lost" : "Tie", 16,
                    e.result == 'W' ? Emerald.good() : e.result == 'L' ? Emerald.bad() : Emerald.DIM, true);
            top.addView(res, new LinearLayout.LayoutParams(-2, -2));
            TextView vs = Emerald.title(act, "  vs " + e.opp, 16);
            vs.setSingleLine(true);
            vs.setEllipsize(TextUtils.TruncateAt.END);
            top.addView(vs, MainActivity.textWeight());
            if (e.elo >= 0) {
                top.addView(Emerald.value(act, e.elo + " Elo", 14));
                int dl = History.deltaAt(all, i); // how much this battle moved the rating
                if (dl != History.NO_DELTA) {
                    TextView dv = Views.text(act, dl > 0 ? "+" + dl : dl < 0 ? "−" + (-dl) : "±0", 13, dl > 0 ? Emerald.good() : dl < 0 ? Emerald.bad() : Emerald.DIM, true);
                    dv.setPadding(dp(6), 0, 0, 0);
                    top.addView(dv);
                }
            }
            boolean hasReplay = !e.replay.isEmpty() || (e.uploaded && e.room.startsWith("battle-"));
            if (hasReplay) { // at the right of the first line: the card opens the replay
                TextView rp = Views.text(act, "▶ Replay", 12, Emerald.VAL, true);
                rp.setPadding(dp(10), 0, 0, 0);
                top.addView(rp);
            }
            bw.addView(top);
            String sub = (filter.format.isEmpty() ? e.fmtName() + "  ·  " : "") + (e.team.isEmpty() ? "" : e.team + "  ·  ")
                    // the date and the turn count stay together when the line wraps (non-breaking spaces)
                    + (shortDate(e.time) + (e.turns > 0 ? " · " + e.turns + (e.turns == 1 ? " turn" : " turns") : "")).replace(' ', '\u00A0')
                    + (e.mode >= 0 && e.mode < 3 ? "  ·  " + Train.NAMES[e.mode] : "") + (e.stars > 0 ? "  ·  ★\u00A0" + e.stars : "")
                    + (e.set.isEmpty() || e.game <= 0 ? "" : "  ·  " + ("Set game " + e.game).replace(' ', '\u00A0'));
            TextView st = Emerald.dim(act, sub, 13);
            st.setSingleLine(false);
            bw.addView(st, Views.full(-1, 2));
            // Both teams: yours, then theirs. (Older entries only know the opponent's.)
            if (!e.mine.isEmpty() || !e.theirs.isEmpty())
                bw.addView(teamsRow("You", e.mine, e.myBrought, e.myLeads, "Foe", e.theirs, e.oppBrought, e.oppLeads), Views.full(-1, 6));
            if (!e.fix.isEmpty()) bw.addView(Views.text(act, e.fix.toLowerCase(java.util.Locale.ROOT).startsWith("next time") ? e.fix : "Next time: " + e.fix, 13, Emerald.TTL, false), Views.full(-1, 6));
            if (!e.note.isEmpty()) {
                TextView nt = Views.text(act, (e.keyTurn > 0 ? "Turn " + e.keyTurn + " · " : "Note: ") + e.note, 13, Emerald.TTL, false);
                bw.addView(nt, Views.full(-1, 6));
            }
            bw.setClickable(true);
            // A tap opens the replay; holding reviews the battle: why you lost it, and a note of your own.
            Runnable note = () -> act.reportPages.reviewBattle(e);
            LinearLayout foot = Emerald.hrow(act);
            if (e.result == 'L') { // a loss says what it was put down to, or asks
                TextView wy = Views.text(act, e.why.isEmpty() ? "Why did you lose?" : "Lost to: " + Ledger.whyName(e.why).toLowerCase(java.util.Locale.ROOT),
                        13, e.why.isEmpty() ? Emerald.VAL : Emerald.DIM, e.why.isEmpty());
                wy.setPadding(0, dp(6), dp(12), dp(4));
                wy.setOnClickListener(v -> note.run());
                foot.addView(wy, new LinearLayout.LayoutParams(-2, -2));
            }
            // Someone met more than once: your record against them, which opens those battles
            HistoryFilter.Foe foe = foes.get(HistoryFilter.id(e.opp));
            if (foe != null && foe.games() > 1 && filter.player.isEmpty()) {
                foot.addView(new View(act), new LinearLayout.LayoutParams(0, 1, 1));
                TextView h2h = Views.text(act, foe.record() + " vs them  ›", 13, Emerald.VAL, true);
                h2h.setPadding(dp(12), dp(6), 0, dp(4));
                h2h.setContentDescription("Your record against " + e.opp + ": " + foe.record() + ". Tap for all " + foe.games() + " battles.");
                h2h.setOnClickListener(v -> onlyPlayer(e.opp));
                foot.addView(h2h, new LinearLayout.LayoutParams(-2, -2));
            }
            if (foot.getChildCount() > 0) bw.addView(foot, Views.full(-1, 0));
            bw.setOnClickListener(v -> { if (hasReplay) openHistoryReplay(e); else note.run(); });
            bw.setOnLongClickListener(v -> { note.run(); return true; });
            return bw;
        };
        List<Integer> rows = new ArrayList<>(); // the battles listed, in order, as places in all
        int[] next = {0}; // the first battle not yet looked at for a card
        int[] drawn = {0};
        Runnable more = () -> {
            for (int added = 0; next[0] < rows.size() && added < 6 && drawn[0] < Glance.LISTED; ) {
                int i = rows.get(next[0]++);
                if (rowView[i] == null) rowView[i] = makeRow.apply(i);
                rowsBox.addView(rowView[i], Views.full(-1, 10));
                added++;
                drawn[0]++;
            }
            cardsDrawn = shown.cards = drawn[0];
        };
        TextView capNote = Emerald.dim(act, "", 13);
        capNote.setSingleLine(false);
        Runnable fill = () -> {
            List<Integer> counted = filter.counted(prefs, all);
            int[] r = HistoryFilter.record(all, counted, Integer.MAX_VALUE), r10 = HistoryFilter.record(all, counted, 10);
            String q = filter.query.trim();
            recLabel.setText((filter.player.isEmpty() ? "Record" : "Record vs " + filter.player) + (q.isEmpty() ? "" : "  ·  “" + q + "”"));
            rec.setText(counted.isEmpty() ? "No battles" : record(r[0], r[1], r[2]));
            rec10.setVisibility(counted.size() > 10 ? View.VISIBLE : View.GONE);
            rec10.setText("Last 10: " + record(r10[0], r10[1], r10[2]));
            if (eloWin != null) eloWin.setVisibility(q.isEmpty() ? View.VISIBLE : View.GONE);
            rows.clear();
            rows.addAll(filter.listed(all, counted));
            int n = rows.size(), of = inFmt.size();
            hCount.setText(n == of ? of + (of == 1 ? " battle" : " battles") : n + " of " + of + " battles");
            rowsBox.removeAllViews();
            next[0] = 0;
            drawn[0] = 0;
            more.run();
            capNote.setVisibility(n > Glance.LISTED ? View.VISIBLE : View.GONE);
            capNote.setText("Showing the first " + Glance.LISTED + " of " + n + " in this order. Search or filter to find the others.");
        };
        // More cards as the list is scrolled, kept three screens ahead of the bottom edge.
        act.onHomeScroll = () -> {
            if (next[0] < rows.size() && drawn[0] < Glance.LISTED && rowsBox.getBottom() - act.homeScroll.getScrollY() - act.homeScroll.getHeight() < 3 * act.homeScroll.getHeight()) more.run();
        };
        hChips.addView(chipRow(java.util.Arrays.asList("All", "Won", "Lost", "To review"), filter.result, ix -> { filter.result = ix; changed(false); }));
        hq.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence x, int a2, int b2, int c2) { }
            @Override public void onTextChanged(CharSequence x, int a2, int b2, int c2) { }
            @Override public void afterTextChanged(Editable ed) { filter.query = ed.toString(); fill.run(); }
        });
        int before = act.returning ? cardsDrawn : 0; // coming back to the page: as many cards as it had, so its place can be found again
        fill.run();
        while (drawn[0] < before && next[0] < rows.size()) more.run();
        act.homeCol.addView(capNote, Views.full(-1, 8));
        LinearLayout files = act.groupCard();
        act.addRow(files, act.listRow("Saved replay files", "Search, watch or delete every file in the replay folder", "", v -> act.go(MainActivity.M_REPLAYS)));
        act.addWin(files, 16);
        act.addWin(act.winButton("Delete match history", v -> new Sheet(act)
                .setMessage("Delete all " + all.size() + " battles and all local coaching files, including unsent updates? Saved replays aren't touched.")
                .setPositiveButton("Delete", (d, x) -> { History.save(prefs, new ArrayList<>()); Ledger.clear(act); act.builtMode = -1; act.refresh(); })
                .setNegativeButton("Cancel", null).show()), 16);
    }
    /** A history row's replay: the saved file if there is one, else the uploaded one on replay.pokemonshowdown.com. */
    /** Opens a saved replay. A battle from History brings its room along, so the viewer finds its stars, notes and calls. */
    History.E replayOf; // the battle whose replay is open, and its star count then: History's card is redrawn if it changed there
    int replayStars;

    void openReplay(android.net.Uri uri, History.E e) {
        android.content.Intent in = new android.content.Intent(act, ReplayActivity.class).setData(uri).putExtra("me", act.username);
        replayOf = e;
        replayStars = e == null ? 0 : e.stars;
        if (e != null) {
            in.putExtra("room", e.room).putExtra("keyTurn", e.keyTurn);
            if (e.stars > 0 && !e.starSeen) { e.starSeen = true; History.save(prefs, History.all(prefs)); CoachStore.changed(e.room); act.builtMode = -1; }
        }
        act.startActivity(in);
    }

    void openHistoryReplay(History.E e) {
        String online = e.uploaded && e.room.startsWith("battle-") ? "https://replay.pokemonshowdown.com/" + e.room.substring(7) : null;
        if (e.replay.isEmpty()) {
            if (online != null) act.openUrl(online);
            else act.notice("No replay of this battle (turn on Save replays or Upload replays in Options).");
            return;
        }
        new Thread(() -> {
            ReplayFiles.Item found = null;
            for (ReplayFiles.Item it : ReplayFiles.list(act, prefs)) if (it.name.equals(e.replay)) { found = it; break; }
            ReplayFiles.Item f = found;
            act.main.post(() -> {
                if (f != null) openReplay(f.uri, e);
                else if (online != null) act.openUrl(online);
                else act.notice("The saved replay isn't in the replay folder any more.");
            });
        }, "history-replay").start();
    }
}
