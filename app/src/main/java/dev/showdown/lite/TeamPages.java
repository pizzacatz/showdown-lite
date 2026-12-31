package dev.showdown.lite;

import static dev.showdown.lite.Views.dp;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The Teams tab, the team chooser on Home, the team editor and what hangs off them (backups of teams,
 * pokepast.es, the legality check). The pages are drawn into MainActivity's page column.
 */
final class TeamPages {
    private final MainActivity act;
    private final SharedPreferences prefs;

    TeamPages(MainActivity act, SharedPreferences prefs) {
        this.act = act;
        this.prefs = prefs;
    }

    EditText teamNameIn;
    int editIndex = -1;
    /** Team editor state: the team's name while editing, the set open in the set editor, stats as SP or EVs. */
    String editName = "", editNotes = "";
    SetEditor setEditor;
    boolean editSp = true;
    Runnable modeUpd;
    Runnable teamInfoUpd;
    EditText teamIn;

    /** The Showdown text box: made once, with the rest of the UI, and moved into the team page when it is drawn. */
    void makeInput() {
        teamIn = new EditText(act);
        teamIn.setTextColor(Emerald.TTL);
        teamIn.setHintTextColor(Emerald.HINT);
        teamIn.setHint("Paste your team here (Showdown export format):\n\nIncineroar @ Sitrus Berry\nAbility: Intimidate\nLevel: 50\nTera Type: Grass\nEVs: 252 HP / 4 Atk / 252 SpD\nCareful Nature\n- Fake Out\n- Knock Off\n- Parting Shot\n- Flare Blitz\n\n…");
        teamIn.setTextSize(13);
        teamIn.setTypeface(Typeface.MONOSPACE);
        teamIn.setGravity(Gravity.TOP | Gravity.START);
        teamIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        teamIn.setHorizontallyScrolling(false);
        teamIn.setBackground(null); // the card around it is the frame: no box inside a box
        teamIn.setPadding(dp(2), dp(4), dp(2), dp(4));
        teamIn.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { if (teamInfoUpd != null) teamInfoUpd.run(); }
        });
    }

    java.util.Map<String, int[]> teamRecords = new java.util.HashMap<>();

    /** "12–5 · 71% won" (match history, battles with this team's name). */
    static String teamRecordText(int[] r) {
        int n = r[0] + r[1] + r[2];
        return r[0] + "–" + r[1] + (r[2] > 0 ? "–" + r[2] : "") + " · " + Math.round(100f * r[0] / Math.max(1, n)) + "% won";
    }

    void buildTeams() {
        teamRecords = History.byTeam(prefs);
        List<Teams.T> list = Teams.all(prefs);
        int inUse = Teams.inUse(prefs);
        // Back up and Restore are rare, so they live in the title's menu.
        ImageView more = new ImageView(act);
        more.setImageResource(R.drawable.ic_dots);
        more.setColorFilter(Emerald.dark ? Emerald.TTL : Emerald.NAVY);
        more.setPadding(dp(8), dp(8), dp(8), dp(8));
        more.setBackground(Emerald.rowRipple());
        more.setContentDescription("Back up or restore teams");
        more.setOnClickListener(v -> {
            new Sheet(act).setItems(new String[]{"Back up all teams to a file", "Restore teams from a file"},
                    (d, i) -> { if (i == 0) backupTeams(); else restoreTeams(); }).show();
        });
        LinearLayout hx = Emerald.hrow(act);
        hx.addView(more, new LinearLayout.LayoutParams(dp(40), dp(40)));
        act.pageHeader("Teams", "", hx);
        List<View> rows = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            Teams.T t = list.get(i);
            int idx = i;
            // "In use" is a status; "Use" on the others is a button.
            boolean cur = i == inUse;
            TextView pill = Views.text(act, cur ? "IN USE" : "USE", 11, cur ? Emerald.VAL : Emerald.DIM, true);
            pill.setLetterSpacing(0.06f);
            pill.setGravity(Gravity.CENTER);
            pill.setPadding(dp(11), 0, dp(11), 0);
            pill.setBackground(cur ? Views.round((Emerald.VAL & 0x00FFFFFF) | 0x29000000, Views.R_ROUND)
                    : new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x40FFFFFF), Views.round(Emerald.dark ? Emerald.BTN : Emerald.INNER, Views.R_ROUND), null));
            // This page builds teams: a tap opens the editor. The team in use has the outline it has on Home.
            LinearLayout w = teamCard(t, cur, pill, true, cur);
            if (!cur) {
                pill.setContentDescription("Use " + t.name);
                pill.setOnClickListener(v -> { useTeam(idx); act.builtMode = -1; act.refresh(); });
            }
            w.setClickable(true);
            w.setContentDescription(t.name + (cur ? ", in use" : "") + ". Tap to edit.");
            w.setOnClickListener(v -> startEdit(idx, t.name, t.text));
            act.addWin(w, 12);
            rows.add(w);
        }
        // Hold a team and drag it to reorder; the one in use stays in use.
        DragSort.attach(act.homeCol, act.homeScroll, rows, order -> {
            List<Teams.T> l = Teams.all(prefs);
            if (l.size() != order.length) { act.refresh(); return; }
            int use = Teams.inUse(prefs);
            List<Teams.T> out = new ArrayList<>();
            int newUse = use;
            for (int i = 0; i < order.length; i++) { out.add(l.get(order[i])); if (order[i] == use) newUse = i; }
            Teams.save(prefs, out);
            Teams.setInUse(prefs, newUse);
            act.builtMode = -1;
            act.refresh();
        });
        if (list.size() > 1) {
            TextView hint = Views.text(act, "Hold and drag a team to reorder.", 12.5f, Emerald.dark ? Emerald.DIM : Emerald.NAVY, false);
            hint.setPadding(dp(4), 0, 0, 0);
            act.homeCol.addView(hint, Views.full(-1, 10));
        }
        if (list.isEmpty()) {
            TextView t = Views.text(act, "No teams yet. Tap New team to build one, or copy a team's Showdown text or a pokepast.es link and tap Paste.", 15, Emerald.dark ? Emerald.DIM : Emerald.NAVY, false);
            t.setPadding(dp(4), 0, dp(4), 0);
            act.homeCol.addView(t, Views.full(-1, 14));
        }
        // The two common actions float above the tabs: New is the main one.
        act.footBar.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        act.footBar.setPadding(dp(14), dp(6), dp(14), dp(8));
        TextView paste = act.winButton("Paste", v -> pasteTeam(t -> startEdit(-1, t[0], t[1])));
        paste.setGravity(Gravity.CENTER);
        paste.setContentDescription("Paste a team from the clipboard: Showdown text or a pokepast.es link");
        act.footBar.addView(paste, new LinearLayout.LayoutParams(dp(92), dp(46)));
        TextView nw = act.primaryButton("+  New team", v -> startEdit(-1, "", ""));
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(dp(150), dp(46));
        np.leftMargin = dp(8);
        act.footBar.addView(nw, np);
        act.footBar.setVisibility(View.VISIBLE);
    }

    void backupTeams() {
        if (Teams.all(prefs).isEmpty()) { act.notice("No teams to back up yet."); return; }
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("text/plain")
                .putExtra(android.content.Intent.EXTRA_TITLE, "Showdown Lite teams " + new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date()) + ".txt");
        try { act.startActivityForResult(i, MainActivity.REQ_BACKUP); } catch (Exception e) { act.notice("No file picker on this phone."); }
    }

    void restoreTeams() {
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(android.content.Intent.EXTRA_MIME_TYPES, new String[]{"text/*", "application/octet-stream"});
        try { act.startActivityForResult(i, MainActivity.REQ_RESTORE); } catch (Exception e) { act.notice("No file picker on this phone."); }
    }

    /**
     * A team as a card: its name, something at the right (a pill, or a chevron), its six icons and its record.
     * Home and the Teams page both use it, so the team in use looks and sits the same on both.
     */
    LinearLayout teamCard(Teams.T t, boolean inUse, View right, boolean edit, boolean scroll) {
        LinearLayout w = new LinearLayout(act);
        w.setOrientation(LinearLayout.VERTICAL);
        w.setBackground(inUse ? Emerald.selected(Emerald.WIN) : Emerald.button(Emerald.WIN));
        w.setPadding(dp(14), dp(10), dp(10), dp(10));
        LinearLayout top = Emerald.hrow(act);
        TextView nm = Emerald.title(act, t.name, 16.5f);
        if (scroll) {
            // The team in use: a name too long for the card scrolls through it instead of being cut off.
            nm.setEllipsize(android.text.TextUtils.TruncateAt.MARQUEE);
            nm.setMarqueeRepeatLimit(-1);
            nm.setHorizontalFadingEdgeEnabled(true);
            nm.setSelected(true); // a marquee only runs on a selected view
        }
        top.addView(nm, MainActivity.textWeight());
        if (right != null) top.addView(right, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(26)));
        w.addView(top, Views.full(34, 0));
        w.addView(act.iconRow(t.sets(), 6), Views.full(46, 2));
        int[] rec = teamRecords.get(t.id);
        TextView rc = Emerald.dim(act, rec != null ? teamRecordText(rec) : "No games with this team yet", 12.5f);
        if (!edit) { w.addView(rc, Views.full(-1, 4)); return w; }
        // On the Teams page the card says where a tap leads.
        LinearLayout bot = Emerald.hrow(act);
        bot.addView(rc, MainActivity.textWeight());
        int ink = Emerald.dark ? Emerald.VAL : Emerald.NAVY;
        ImageView pen = new ImageView(act);
        pen.setImageResource(R.drawable.ic_edit);
        pen.setColorFilter(ink);
        bot.addView(pen, new LinearLayout.LayoutParams(dp(14), dp(14)));
        TextView et = Views.text(act, "Edit", 12.5f, ink, true);
        et.setPadding(dp(4), 0, dp(4), 0);
        bot.addView(et);
        w.addView(bot, Views.full(-1, 4));
        return w;
    }

    /** Puts a team in use; a search that needs a team is cancelled, since it would have used the old one. */
    void useTeam(int idx) {
        if (Teams.inUse(prefs) == idx) return;
        Teams.setInUse(prefs, idx);
        if (act.searching && act.searchingFmt != null && Formats.needsTeam(act.searchingFmt)) {
            act.send("|/cancelsearch");
            act.searching = false;
            act.searchingFmt = null;
            act.notice("Search cancelled: the team changed, so it would have used the old one.");
        }
    }

    /** A ring, filled in the middle when it is the chosen one. */
    android.graphics.drawable.Drawable radio(boolean on) {
        int ink = on ? (Emerald.dark ? Emerald.VAL : Emerald.NAVY) : Emerald.DIM;
        android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
        ring.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        ring.setColor(0);
        ring.setStroke(dp(2), ink);
        if (!on) return ring;
        android.graphics.drawable.GradientDrawable dot = new android.graphics.drawable.GradientDrawable();
        dot.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        dot.setColor(ink);
        android.graphics.drawable.LayerDrawable l = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{ring, dot});
        l.setLayerInset(1, dp(6), dp(6), dp(6), dp(6));
        return l;
    }

    /**
     * Home's team card opens this: a sheet that only chooses. Building, pasting, backing up and
     * reordering live on the Teams page, which the link at the bottom opens.
     */
    void chooseTeam() {
        List<Teams.T> list = Teams.all(prefs);
        int inUse = Teams.inUse(prefs);
        teamRecords = History.byTeam(prefs);
        android.app.Dialog[] dlg = new android.app.Dialog[1];
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < list.size(); i++) {
            Teams.T t = list.get(i);
            int idx = i;
            boolean cur = i == inUse;
            LinearLayout row = Emerald.hrow(act);
            row.setMinimumHeight(dp(68));
            row.setPadding(dp(10), dp(6), dp(6), dp(6));
            int tint = ((Emerald.dark ? Emerald.VAL : Emerald.NAVY) & 0x00FFFFFF) | 0x1C000000;
            row.setBackground(cur ? Views.ripple(tint, 12) : Emerald.rowRipple());
            LinearLayout left = new LinearLayout(act);
            left.setOrientation(LinearLayout.VERTICAL);
            LinearLayout top = Emerald.hrow(act);
            TextView nm = Views.text(act, t.name, 15.5f, Emerald.TTL, true);
            top.addView(nm, new LinearLayout.LayoutParams(-2, -2, 0));
            int[] rec = teamRecords.get(t.id);
            TextView rc = Emerald.dim(act, rec != null ? teamRecordText(rec) : "No games yet", 12);
            rc.setSingleLine(true);
            rc.setPadding(dp(8), 0, 0, 0);
            top.addView(rc, new LinearLayout.LayoutParams(-2, -2, 0));
            // A long name wraps onto a second line; it is never cut off.
            nm.setMaxWidth(dp(190));
            left.addView(top);
            LinearLayout icons = Emerald.hrow(act);
            List<Team.Set> sets = t.sets();
            for (int k = 0; k < 6; k++) {
                ImageView iv = new ImageView(act);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                Icons.load(iv, k < sets.size() ? sets.get(k).species : null);
                icons.addView(iv, new LinearLayout.LayoutParams(dp(38), dp(36)));
            }
            left.addView(icons);
            row.addView(left, MainActivity.textWeight());
            View rd = new View(act);
            rd.setBackground(radio(cur));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(dp(22), dp(22));
            rp.rightMargin = dp(6);
            row.addView(rd, rp);
            row.setClickable(true);
            row.setContentDescription(t.name + (cur ? ", in use" : ". Tap to use."));
            row.setOnClickListener(v -> {
                if (dlg[0] != null) dlg[0].dismiss();
                if (!cur) { useTeam(idx); act.builtMode = -1; act.refresh(); }
            });
            col.addView(row, Views.full(-1, i == 0 ? 0 : 2));
        }
        ScrollView sv = new ScrollView(act);
        sv.addView(col);
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        // More teams than fit scroll inside the sheet, so the link below stays on screen.
        int maxH = act.getResources().getDisplayMetrics().heightPixels * 55 / 100;
        box.addView(sv, new LinearLayout.LayoutParams(-1, list.size() * dp(70) > maxH ? maxH : -2));
        View line = new View(act);
        line.setBackgroundColor(Emerald.dark ? 0xFF2A313C : Emerald.DIVIDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) / 2));
        lp.topMargin = dp(8);
        box.addView(line, lp);
        int ink = Emerald.dark ? Emerald.VAL : Emerald.NAVY;
        LinearLayout link = Emerald.hrow(act);
        link.setGravity(Gravity.CENTER);
        link.setBackground(Emerald.rowRipple());
        link.addView(Views.text(act, "Edit team", 14.5f, ink, true));
        ImageView ch = Views.chevron(act, ink);
        link.addView(ch, new LinearLayout.LayoutParams(dp(18), dp(18)));
        link.setClickable(true);
        // Straight to the editor of the team in use (the one marked in the list); the Teams tab has the rest.
        boolean has = inUse >= 0 && inUse < list.size();
        link.setContentDescription(has ? "Edit team: opens " + list.get(inUse).name + " in the editor" : "Edit team");
        link.setOnClickListener(v -> {
            if (dlg[0] != null) dlg[0].dismiss();
            if (has) startEdit(inUse, list.get(inUse).name, list.get(inUse).text); else act.go(MainActivity.M_TEAMS);
        });
        box.addView(link, new LinearLayout.LayoutParams(-1, dp(48)));
        dlg[0] = new Sheet(act).setTitle("Choose a team").setView(box).show();
    }

    /**
     * The clipboard as a team: {name, text}. A pokepast.es link is downloaded first (its title becomes the
     * name); anything else is used as Showdown text.
     */
    void pasteTeam(java.util.function.Consumer<String[]> got) {
        String c = clipboard();
        String id = Teams.pasteId(c);
        if (id == null) { got.accept(new String[]{"", c}); return; }
        act.notice("Getting the team from pokepast.es…");
        new Thread(() -> {
            String[] r = null;
            String err = null;
            try { r = Teams.fetchPaste(id); } catch (Exception e) { err = e.getMessage(); }
            String[] rr = r;
            String ee = err;
            act.main.post(() -> {
                if (act.destroyed) return;
                if (rr == null || rr[1].isEmpty()) { act.notice("Couldn't get that pokepast.es team" + (ee != null ? ": " + ee : ".")); return; }
                got.accept(rr);
            });
        }, "pokepaste").start();
    }

    /**
     * Uploads the team to pokepast.es (after asking), copies the link and opens the share sheet. The same
     * text uploaded again reuses its link (prefs "pasteUrls": text hash -> link) instead of a new paste.
     */
    void sharePaste(String name, String text) {
        String t = text.replace("\r", "").trim();
        if (Team.parse(t).isEmpty()) { act.notice("Add a Pokémon first: there's no team to share."); return; }
        String title = name.trim().isEmpty() ? "Showdown team" : name.trim();
        String key = Integer.toHexString((title + "\n" + t).hashCode());
        JSONObject known;
        try { known = new JSONObject(prefs.getString("pasteUrls", "{}")); } catch (Exception e) { known = new JSONObject(); }
        String had = known.optString(key, "");
        if (!had.isEmpty()) { shareLink(title, had); return; }
        JSONObject k = known;
        new Sheet(act)
                .setTitle("Share on pokepast.es")
                .setMessage("Upload “" + title + "” to pokepast.es? Anyone with the link can see the whole team. A paste can't be deleted later.")
                .setPositiveButton("Upload", (d, w) -> {
                    act.notice("Uploading to pokepast.es…");
                    new Thread(() -> {
                        String url = null, err = null;
                        try { url = Teams.uploadPaste(title, t); } catch (Exception e) { err = e.getMessage(); }
                        String u = url, ee = err;
                        act.main.post(() -> {
                            if (act.destroyed) return;
                            if (u == null) { act.notice("Couldn't upload to pokepast.es" + (ee != null ? ": " + ee : ".")); return; }
                            try { k.put(key, u); prefs.edit().putString("pasteUrls", k.toString()).apply(); } catch (Exception ignored) { }
                            shareLink(title, u);
                        });
                    }, "pokepaste-up").start();
                })
                .setNegativeButton("Cancel", null).show();
    }

    void shareLink(String title, String url) {
        android.content.ClipboardManager cm = (android.content.ClipboardManager) act.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("pokepaste", url));
        act.notice("Link copied: " + url);
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                .putExtra(android.content.Intent.EXTRA_SUBJECT, title).putExtra(android.content.Intent.EXTRA_TEXT, url);
        try { act.startActivity(android.content.Intent.createChooser(i, "Share team")); } catch (Exception ignored) { }
    }

    void writeBackup(android.net.Uri uri) {
        String text = Teams.backup(Teams.all(prefs));
        int n = Teams.all(prefs).size();
        new Thread(() -> {
            String m;
            try (java.io.OutputStream o = act.getContentResolver().openOutputStream(uri, "wt")) {
                if (o == null) throw new java.io.IOException("can't write there");
                o.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                m = "Backed up " + n + (n == 1 ? " team." : " teams.");
            } catch (Exception e) { m = "Couldn't save the backup: " + e.getMessage(); }
            String mm = m;
            act.main.post(() -> act.notice(mm));
        }, "backup").start();
    }

    void readBackup(android.net.Uri uri) {
        new Thread(() -> {
            String text = null, err = null;
            try (java.io.InputStream in = act.getContentResolver().openInputStream(uri)) {
                if (in == null) throw new java.io.IOException("can't read it");
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) { bo.write(buf, 0, n); if (bo.size() > 4_000_000) throw new java.io.IOException("too big for a team backup"); }
                text = bo.toString("UTF-8");
            } catch (Exception e) { err = e.getMessage(); }
            String t = text, e2 = err;
            act.main.post(() -> {
                if (act.destroyed) return;
                if (t == null) { act.notice("Couldn't read that file: " + e2); return; }
                List<Teams.T> found = Teams.parseBackup(t, "Restored team");
                List<Teams.T> have = Teams.all(prefs);
                List<Teams.T> add = new ArrayList<>();
                int same = 0;
                for (Teams.T f : found) {
                    boolean dup = false;
                    for (Teams.T h : have) if (h.text.trim().equals(f.text.trim()) && h.name.equals(f.name)) dup = true;
                    if (dup) same++; else add.add(f);
                }
                if (found.isEmpty()) { act.notice("No teams found in that file."); return; }
                if (add.isEmpty()) { act.notice("All " + found.size() + " teams in that file are already here."); return; }
                new Sheet(act)
                        .setMessage("Add " + add.size() + (add.size() == 1 ? " team" : " teams") + " from this backup?"
                                + (same > 0 ? "\n\n" + same + " already here will be skipped." : "") + "\n\nYour current teams stay as they are.")
                        .setPositiveButton("Add", (d, x) -> {
                            List<Teams.T> l = Teams.all(prefs);
                            l.addAll(0, add); // restored teams go to the top, like new ones
                            Teams.save(prefs, l); // the team in use is remembered by id, so it stays in use
                            act.notice("Added " + add.size() + (add.size() == 1 ? " team." : " teams."));
                            act.builtMode = -1;
                            act.refresh();
                        })
                        .setNegativeButton("Cancel", null).show();
            });
        }, "restore").start();
    }

    String clipboard() {
        android.content.ClipboardManager cm = (android.content.ClipboardManager) act.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
        if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
            CharSequence c = cm.getPrimaryClip().getItemAt(0).coerceToText(act);
            return c == null ? "" : c.toString();
        }
        return "";
    }

    void startEdit(int idx, String name, String text) {
        editIndex = idx;
        editName = name;
        List<Teams.T> all = Teams.all(prefs);
        editNotes = idx >= 0 && idx < all.size() ? all.get(idx).notes : "";
        teamIn.setText(text);
        editSp = Team.looksLikeStatPoints(Team.parse(text));
        act.go(MainActivity.M_EDIT);
    }

    /** The team page: a card per Pokémon (tap to edit it), the stats mode, and the Showdown text. */
    void buildTeamEdit() {
        List<Teams.T> list = Teams.all(prefs);
        boolean existing = editIndex >= 0 && editIndex < list.size();
        LinearLayout extra = Emerald.hrow(act);
        TextView more = Views.text(act, "⋮", 22, Emerald.TTL, true);
        more.setGravity(Gravity.CENTER);
        more.setBackground(Emerald.rowRipple());
        more.setContentDescription("More team options");
        more.setOnClickListener(v -> teamMenu(v, existing));
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(dp(36), dp(44));
        mp.leftMargin = dp(4);
        extra.addView(more, mp);
        // As VGC Dex: the team's name is the title; tap it to rename. Changes save when you leave.
        String shownName = editName.trim().isEmpty() ? "New team" : editName.trim();
        teamNameIn = null;
        act.pageHeader(shownName, "", extra);
        if (act.pinBar.getChildCount() > 0 && act.pinBar.getChildAt(0) instanceof LinearLayout) {
            LinearLayout h = (LinearLayout) act.pinBar.getChildAt(0);
            for (int i = 0; i < h.getChildCount(); i++) {
                View c = h.getChildAt(i);
                if (c instanceof TextView && shownName.contentEquals(((TextView) c).getText())) {
                    TextView tv = (TextView) c;
                    tv.setSingleLine();
                    tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    tv.setBackground(Emerald.rowRipple());
                    tv.setContentDescription("Team name: " + shownName + ". Tap to rename.");
                    tv.setOnClickListener(v -> renameTeam());
                    break;
                }
            }
        }
        int[] rec = existing ? History.byTeam(prefs).get(list.get(editIndex).id) : null;
        if (rec != null) act.homeCol.addView(Emerald.dim(act, "Record with this team: " + teamRecordText(rec), 13), Views.full(-1, 2));

        // Pokémon: one card each, plus Add
        // No window around the cards: they span the page like the cards on every other page.
        LinearLayout mons = new LinearLayout(act);
        mons.setOrientation(LinearLayout.VERTICAL);
        act.addWin(mons, 0);
        // Notes: your own words on the team (the plan, what it struggles with), saved with it.
        LinearLayout nw = Emerald.win(act);
        EditText notesIn = act.field("How the team plays, what to remember…", false);
        notesIn.setSingleLine(false);
        notesIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        notesIn.setGravity(Gravity.TOP | Gravity.START);
        notesIn.setMinLines(3);
        notesIn.setMaxLines(Integer.MAX_VALUE); // grows with the text, so none of it is cut off
        notesIn.setPadding(dp(12), dp(10), dp(12), dp(10));
        notesIn.setLineSpacing(dp(2), 1f);
        notesIn.setText(editNotes);
        notesIn.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence q, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence q, int a, int b, int c) { }
            @Override public void afterTextChanged(android.text.Editable q) { editNotes = q.toString(); }
        });
        nw.addView(notesIn, Views.full(-1, 0));
        act.homeCol.addView(act.section("Notes", "teNotes", nw, true), Views.full(-1, 14));
        act.addWin(nw, 4);

        LinearLayout cov = Emerald.win(act);
        act.homeCol.addView(act.section("Type coverage", "teCov", cov, false), Views.full(-1, 14));
        act.addWin(cov, 4);

        // Stat Points vs EVs is read from the text (Team.looksLikeStatPoints), with no control: Champions
        // teams are Stat Points; a classic EV team (a stat over 32 or over 66 in all) still gets the right math.
        modeUpd = null;

        LinearLayout tw = Emerald.win(act);
        if (teamIn.getParent() != null) ((android.view.ViewGroup) teamIn.getParent()).removeView(teamIn);
        teamIn.setMinLines(10);
        teamIn.setMaxLines(Integer.MAX_VALUE); // grows with the team, so the page scrolls through all of it
        tw.addView(teamIn, Views.full(-1, 6));
        LinearLayout row = Emerald.hrow(act);
        row.addView(act.winButton("Paste", v -> pasteTeam(r -> {
            String t = r[1];
            editSp = Team.looksLikeStatPoints(Team.parse(t));
            teamIn.setText(t);
            if (!r[0].isEmpty() && editName.trim().isEmpty()) { editName = r[0]; act.builtMode = -1; act.refresh(); }
            if (modeUpd != null) modeUpd.run();
        })), Views.weight(1));
        LinearLayout.LayoutParams cp = Views.weight(1);
        cp.leftMargin = dp(10);
        row.addView(act.winButton("Copy", v -> copyTeamText()), cp);
        LinearLayout.LayoutParams cp2 = Views.weight(1);
        cp2.leftMargin = dp(10);
        row.addView(act.winButton("Clear", v -> teamIn.setText("")), cp2);
        tw.addView(row, Views.full(50, 12));
        act.homeCol.addView(act.section("Showdown text", "teText", tw, false), Views.full(-1, 10));
        act.addWin(tw, 4);

        teamInfoUpd = () -> {
            drawMembers(mons);
            drawCoverage(cov);
            if (!prefs.getBoolean("teCov", false)) cov.setVisibility(View.GONE); // collapsed
        };
        teamInfoUpd.run();
        // Check team, Copy, Share, Duplicate and Delete are in the app bar's ⋮ menu.
    }

    void renameTeam() {
        EditText in = act.field("Team name", false);
        in.setText(editName);
        in.setSelection(in.getText().length());
        android.widget.FrameLayout f = new android.widget.FrameLayout(act);
        f.addView(in, new android.widget.FrameLayout.LayoutParams(-1, dp(46)));
        new Sheet(act)
                .setTitle("Rename team").setView(f)
                .setPositiveButton("Rename", (d, x) -> {
                    editName = in.getText().toString().trim();
                    act.builtMode = -1;
                    act.refresh();
                })
                .setNegativeButton("Cancel", null).show();
        in.requestFocus();
    }

    /**
     * Saves the team being edited when you leave the editor (no Save button). Only when something changed:
     * an edited team keeps its place and whether it's in use; a new team goes to the top and becomes the
     * one in use, as Save did. A team with no Pokémon isn't saved (a new one is just dropped).
     */
    void autosaveTeam(boolean tell) {
        String text = teamIn.getText().toString().trim();
        if (Team.parse(text).isEmpty()) return;
        List<Teams.T> list = Teams.all(prefs);
        String name = editName.trim();
        if (editIndex >= 0 && editIndex < list.size()) {
            Teams.T t = list.get(editIndex);
            if (name.isEmpty()) name = t.name;
            if (t.text.trim().equals(text) && t.name.equals(name) && t.notes.equals(editNotes.trim())) return;
            t.name = name;
            t.text = text;
            t.notes = editNotes.trim();
            Teams.save(prefs, list);
        } else {
            if (name.isEmpty()) name = "Team " + (list.size() + 1);
            Teams.T nt = new Teams.T(name, text);
            nt.notes = editNotes.trim();
            list.add(0, nt); // the newest team goes to the top
            Teams.save(prefs, list);
            Teams.setInUse(prefs, 0);
            editIndex = 0;
        }
        editName = name;
        if (tell) act.notice("Saved “" + name + "”.");
    }

    void copyTeamText() {
        android.content.ClipboardManager cm = (android.content.ClipboardManager) act.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("team", teamIn.getText().toString()));
        act.notice("Copied the team's Showdown text.");
    }

    /** The app bar's ⋮ menu: what used to be the buttons under the team. */
    void teamMenu(View anchor, boolean existing) {
        List<String> names = new ArrayList<>(java.util.Arrays.asList("Check legality", "Copy Showdown text", "Share on pokepast.es"));
        if (existing) { names.add("Duplicate team"); names.add("Delete team"); }
        new Sheet(act).setItems(names.toArray(new String[0]), (d, i) -> {
            switch (i) {
                case 0: checkTeam(teamIn.getText().toString()); break;
                case 1: copyTeamText(); break;
                case 2: sharePaste(editName, teamIn.getText().toString()); break;
                case 3: duplicateTeam(); break;
                case 4: deleteTeam(); break;
            }
        }).show();
    }

    void duplicateTeam() {
        if (!persistTeam()) return; // the copy includes unsaved edits, and so does the original
        List<Teams.T> l = Teams.all(prefs);
        if (editIndex < 0 || editIndex >= l.size()) return;
        Teams.T src = l.get(editIndex);
        Teams.T copy = new Teams.T(src.name + " (copy)", src.text);
        copy.notes = src.notes;
        copy.head = src.head; // its own team from here on, starting from the version the original was last played with
        l.add(0, copy); // the newest team goes to the top
        Teams.save(prefs, l); // the team in use is remembered by id, so it stays in use
        act.notice("Copied: now editing “" + src.name + " (copy)”.");
        startEdit(0, src.name + " (copy)", src.text);
        act.builtMode = -1;
        act.refresh();
    }

    void deleteTeam() {
        List<Teams.T> list = Teams.all(prefs);
        if (editIndex < 0 || editIndex >= list.size()) return;
        new Sheet(act)
                .setTitle("Delete team?")
                .setMessage("“" + list.get(editIndex).name + "” will be removed.")
                .setPositiveButton("Delete", (d, x) -> {
                    List<Teams.T> l2 = Teams.all(prefs);
                    if (editIndex >= 0 && editIndex < l2.size()) {
                        int u = Teams.inUse(prefs); // read before the list gets shorter: inUse() clamps to the list's size
                        l2.remove(editIndex);
                        Teams.save(prefs, l2);
                        Teams.setInUse(prefs, Teams.inUseAfterDelete(u, editIndex));
                    }
                    editIndex = -1;
                    teamIn.setText(""); // nothing left for the autosave on leaving
                    act.go(MainActivity.M_TEAMS);
                })
                .setNegativeButton("Cancel", null).show();
    }

    /** Team page → Type coverage: weak / resist counts per attacking type, the main problems, and missing coverage. */
    void drawCoverage(LinearLayout box) {
        box.removeAllViews();
        List<Team.Set> sets = Team.parse(teamIn.getText().toString());
        Coverage.Result r = Coverage.of(sets);
        if (r.members == 0) { box.setVisibility(View.GONE); return; }
        box.setVisibility(View.VISIBLE);
        // What the two numbers are, said once, in the numbers' own colours.
        SpannableStringBuilder key = new SpannableStringBuilder("");
        int k0 = key.length();
        key.append("weak");
        key.setSpan(new ForegroundColorSpan(Emerald.bad()), k0, key.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        key.append(" / ");
        k0 = key.length();
        key.append("resist");
        key.setSpan(new ForegroundColorSpan(Emerald.good()), k0, key.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        key.append("  ·  number of your Pokémon");
        TextView kt = Emerald.dim(act, "", 12);
        kt.setText(key);
        box.addView(kt);
        for (int row = 0; row < 6; row++) {
            LinearLayout line = Emerald.hrow(act);
            for (int c = 0; c < 3; c++) {
                int t = row * 3 + c;
                LinearLayout cell = Emerald.hrow(act);
                TextView chip = Views.text(act, Coverage.TYPES[t], 11, Color.WHITE, true);
                chip.setGravity(Gravity.CENTER);
                chip.setSingleLine();
                android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
                bg.setColor(Views.darken(Dex.typeColor(Coverage.TYPES[t]), 0.8f));
                bg.setCornerRadius(dp(4));
                chip.setBackground(bg);
                cell.addView(chip, new LinearLayout.LayoutParams(dp(58), dp(22)));
                int wk = r.weak[t], rs = r.resist[t];
                boolean bad = wk >= 3 || (wk >= 2 && rs == 0);
                SpannableStringBuilder sb = new SpannableStringBuilder();
                sb.append(String.valueOf(wk));
                sb.setSpan(new ForegroundColorSpan(bad ? Emerald.bad() : wk > rs ? 0xFFE0A030 : Emerald.TTL), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.append(" / ");
                int st = sb.length();
                sb.append(String.valueOf(rs));
                sb.setSpan(new ForegroundColorSpan(rs > 0 ? Emerald.good() : Emerald.DIM), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                TextView v = Views.text(act, "", 13, Emerald.TTL, true);
                v.setText(sb);
                v.setPadding(dp(6), 0, 0, 0);
                cell.addView(v);
                if (!bad && wk <= rs) v.setAlpha(0.45f); // nothing to worry about: the numbers fade, the type stays readable
                line.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
            }
            box.addView(line, Views.full(-1, 5));
        }
        String warn = Coverage.warnings(r);
        if (!warn.isEmpty()) {
            TextView w = Views.text(act, "Watch out: " + warn, 13, Emerald.bad(), false);
            box.addView(w, Views.full(-1, 8));
        }
        if (!r.anyAttack) return;
        TextView off = Emerald.dim(act, r.noSuperEffective.isEmpty() ? "Your moves hit every type super-effectively."
                : "No super-effective move against: " + String.join(", ", r.noSuperEffective), 13);
        off.setSingleLine(false);
        box.addView(off, Views.full(-1, 6));
    }

    /** Team page → Check team: the server validates the team for a format (/utm, then /vtm); its answer comes as a popup. */
    long teamCheckAt;

    void checkTeam(String text) {
        List<Team.Set> sets = Team.parse(text);
        if (sets.isEmpty()) { act.notice("Add a Pokémon first."); return; }
        if (!act.connected) { act.notice("Not connected to the server yet."); return; }
        if (act.searching) { act.notice("Cancel the search first: checking a team changes the team the search would use."); return; }
        List<String> fmts = new ArrayList<>();
        for (String f : Formats.home(prefs)) if (Formats.needsTeam(f)) fmts.add(f);
        if (fmts.isEmpty()) { act.notice("Add a format that needs a team on the home screen (Options → Formats) first."); return; }
        java.util.function.Consumer<String> run = f -> {
            act.send("|/utm " + Team.toJson(sets));
            act.send("|/vtm " + f);
            teamCheckAt = System.currentTimeMillis();
        };
        if (fmts.size() == 1) { run.accept(fmts.get(0)); return; }
        String[] names = new String[fmts.size()];
        for (int i = 0; i < names.length; i++) names[i] = Formats.name(fmts.get(i));
        new Sheet(act)
                .setTitle("Check the team for")
                .setItems(names, (d, i) -> run.accept(fmts.get(i)))
                .setNegativeButton("Cancel", null).show();
    }

    /** The team page's Pokémon cards: icon, name, item, ability, moves and final stats; tap to edit. */
    void drawMembers(LinearLayout box) {
        box.removeAllViews();
        List<Team.Set> sets = Team.parse(teamIn.getText().toString());
        // Text that can't be Stat Points (a stat over 32, or over 66 in all) is EVs.
        if (editSp && !Team.looksLikeStatPoints(sets)) { editSp = false; if (modeUpd != null) modeUpd.run(); }
        // A full team needs no count; leaving the label out keeps all six cards on one screen.
        if (sets.size() < 6) box.addView(Emerald.label(act, "Pokémon · " + sets.size() + " of 6"));
        List<View> cards = new ArrayList<>();
        for (int i = 0; i < sets.size(); i++) {
            Team.Set st = sets.get(i);
            int idx = i;
            // Compact card (about 88dp, so six fit on one screen): icon, name + item chip + ⋮, ability · nature;
            // the moves on one line; then the six final stats in one strip.
            LinearLayout card = new LinearLayout(act);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(Emerald.button(Emerald.WIN)); // a card you open: the darker surface, like the team cards
            card.setPadding(dp(10), dp(6), dp(4), dp(7));
            LinearLayout top = Emerald.hrow(act);
            ImageView iv = new ImageView(act);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            Icons.load(iv, st.species);
            top.addView(iv, new LinearLayout.LayoutParams(dp(40), dp(34)));
            LinearLayout col = new LinearLayout(act);
            col.setOrientation(LinearLayout.VERTICAL);
            String nick = st.name.isEmpty() || st.name.equals(st.species) ? "" : st.name + " · ";
            LinearLayout head = Emerald.hrow(act);
            TextView ttl = Emerald.title(act, nick + st.species, 14.5f);
            ttl.setSingleLine();
            ttl.setEllipsize(android.text.TextUtils.TruncateAt.END);
            head.addView(ttl, new LinearLayout.LayoutParams(0, -2, 1));
            if (!st.item.isEmpty()) {
                TextView chip = Views.text(act, st.item, 11, Emerald.DIM, false);
                chip.setSingleLine();
                GradientDrawable cb = new GradientDrawable();
                cb.setColor(Emerald.dark ? 0xFF323A47 : Emerald.INNER);
                cb.setCornerRadius(dp(10));
                chip.setBackground(cb);
                chip.setPadding(dp(7), dp(1), dp(7), dp(2));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
                clp.leftMargin = dp(6);
                head.addView(chip, clp);
            }
            TextView dots = Views.text(act, "⋮", 18, Emerald.DIM, true);
            dots.setGravity(Gravity.CENTER);
            dots.setBackground(Emerald.rowRipple());
            dots.setContentDescription("Slot options");
            dots.setOnClickListener(v -> slotMenu(v, idx));
            head.addView(dots, new LinearLayout.LayoutParams(dp(30), dp(24)));
            col.addView(head);
            TextView sub = Emerald.dim(act, (st.ability.isEmpty() ? "" : st.ability + " · ") + (st.nature.isEmpty() ? "Serious" : st.nature), 11.5f);
            sub.setSingleLine();
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(sub);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.leftMargin = dp(8);
            top.addView(col, lp);
            card.addView(top);
            StringBuilder mv = new StringBuilder();
            for (String m : st.moves) { if (mv.length() > 0) mv.append(" · "); mv.append(m); }
            if (mv.length() > 0) {
                // A hairline under the header: the moves and stats below it run the card's full width on purpose.
                View r0 = new View(act);
                r0.setBackgroundColor(Emerald.dark ? 0xFF343C49 : Emerald.DIVIDER);
                LinearLayout.LayoutParams r0p = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) / 2));
                r0p.topMargin = dp(4); r0p.bottomMargin = dp(1); r0p.rightMargin = dp(6);
                card.addView(r0, r0p);
                TextView mvt = Views.text(act, mv.toString(), 11.5f, Emerald.TTL, false);
                mvt.setSingleLine();
                mvt.setEllipsize(android.text.TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-1, -2);
                mlp.topMargin = dp(2); mlp.rightMargin = dp(6);
                card.addView(mvt, mlp);
            }
            Dex.Mon mon = Dex.mon(st.species);
            if (mon != null) {
                View rule = new View(act);
                rule.setBackgroundColor(Emerald.dark ? 0xFF343C49 : Emerald.DIVIDER);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) / 2));
                rlp.topMargin = dp(4); rlp.bottomMargin = dp(3); rlp.rightMargin = dp(6);
                card.addView(rule, rlp);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
                slp.rightMargin = dp(6);
                card.addView(statGrid(Team.finalStats(mon.base, st, editSp), Team.natureStats(st.nature), st.evs), slp);
            }

            card.setClickable(true);
            card.setOnClickListener(v -> openSet(idx));
            box.addView(card, Views.full(-1, 6));
            cards.add(card);
        }
        DragSort.attach(box, act.homeScroll, cards, order -> {
            List<Team.Set> now = Team.parse(teamIn.getText().toString());
            if (now.size() != order.length) return;
            List<Team.Set> out = new ArrayList<>();
            for (int o : order) out.add(now.get(o));
            teamIn.setText(Team.export(out)); // redraws the cards in the new order
        });
        for (int i = sets.size(); i < 6; i++) {
            TextView add = act.winButton("+  Add member", v -> SetEditor.pickSpecies(act, editSp, name -> {
                List<Team.Set> t = Team.parse(teamIn.getText().toString());
                Team.Set ns = new Team.Set();
                if (!t.isEmpty()) ns.level = t.get(0).level;
                t.add(ns);
                SetEditor.newPokemon(ns, name, editSp, t); // its most used set on Showdown
                teamIn.setText(Team.export(t));
                openSet(t.size() - 1);
            }));
            add.setTextColor(Emerald.VAL);
            box.addView(add, Views.full(48, 8));
        }
    }

    /** A member's ⋮ menu: Edit, Move up/down, Remove. */
    void slotMenu(View anchor, int idx) {
        List<Team.Set> t = Team.parse(teamIn.getText().toString());
        List<String> names = new ArrayList<>();
        List<Integer> ids = new ArrayList<>();
        names.add("Edit"); ids.add(1);
        if (idx > 0) { names.add("Move up"); ids.add(2); }
        if (idx < t.size() - 1) { names.add("Move down"); ids.add(3); }
        names.add("Replace"); ids.add(5);
        names.add("Remove from team"); ids.add(4);
        String title = idx < t.size() ? (t.get(idx).name.isEmpty() ? t.get(idx).species : t.get(idx).name) : null;
        new Sheet(act).setTitle(title).setItems(names.toArray(new String[0]), (dlg, which) -> slotAction(idx, ids.get(which))).show();
    }

    boolean slotAction(int idx, int action) {
        {
            List<Team.Set> now = Team.parse(teamIn.getText().toString());
            if (idx >= now.size()) return true;
            switch (action) {
                case 1: openSet(idx); return true;
                case 2: java.util.Collections.swap(now, idx, idx - 1); break;
                case 3: java.util.Collections.swap(now, idx, idx + 1); break;
                case 4: {
                    String who = now.get(idx).name.isEmpty() ? now.get(idx).species : now.get(idx).name;
                    new Sheet(act)
                            .setMessage("Remove " + who + " from the team?")
                            .setPositiveButton("Remove", (d, x) -> {
                                List<Team.Set> cur = Team.parse(teamIn.getText().toString());
                                if (idx < cur.size()) { cur.remove(idx); teamIn.setText(Team.export(cur)); }
                            })
                            .setNegativeButton("Cancel", null).show();
                    return true;
                }
                case 5: // a new Pokémon in this slot, starting on its most used set (as Add does)
                    SetEditor.pickSpecies(act, editSp, name -> {
                        List<Team.Set> cur = Team.parse(teamIn.getText().toString());
                        if (idx >= cur.size()) return;
                        Team.Set ns = new Team.Set();
                        ns.level = cur.get(idx).level;
                        cur.set(idx, ns);
                        SetEditor.newPokemon(ns, name, editSp, cur);
                        teamIn.setText(Team.export(cur));
                        openSet(idx);
                    });
                    return true;
            }
            teamIn.setText(Team.export(now));
            return true;
        }
    }

    /**
     * Final stats in one strip of six equal columns: HP 202  Atk 183▲  Def 110  SpA 90▼  SpD 112  Spe 80.
     * A stat with points (or EVs) in it, or raised by the nature, is green; one the nature lowers is red.
     * Only the nature's two stats carry an arrow.
     */
    View statGrid(int[] st, int[] nat, int[] evs) {
        LinearLayout row = Emerald.hrow(act);
        for (int i = 0; i < 6; i++) {
            boolean upS = i > 0 && nat[0] == i, downS = i > 0 && nat[1] == i;
            boolean invested = evs != null && evs[i] > 0;
            int col = invested || upS ? SetEditor.up() : downS ? SetEditor.down() : Emerald.TTL;
            android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
            String name = Team.STAT_NAMES[i] + " ";
            sb.append(name);
            sb.setSpan(new android.text.style.ForegroundColorSpan(Emerald.DIM), 0, name.length(), 0);
            sb.setSpan(new android.text.style.RelativeSizeSpan(0.78f), 0, name.length(), 0);
            int v0 = sb.length();
            sb.append(String.valueOf(st[i]));
            sb.setSpan(new android.text.style.ForegroundColorSpan(col), v0, sb.length(), 0);
            sb.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), v0, sb.length(), 0);
            if (upS || downS) {
                int a0 = sb.length();
                sb.append(upS ? "▲" : "▼");
                sb.setSpan(new android.text.style.ForegroundColorSpan(upS ? SetEditor.up() : SetEditor.down()), a0, sb.length(), 0);
                sb.setSpan(new android.text.style.RelativeSizeSpan(0.7f), a0, sb.length(), 0);
            }
            TextView cell = Views.text(act, "", 11.5f, Emerald.TTL, false); // six fit across a 360dp screen
            cell.setText(sb);
            cell.setSingleLine();
            row.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
        }
        return row;
    }

    void openSet(int idx) {
        setEditor = new SetEditor(new SetEditor.Host() {
            @Override public android.content.Context ctx() { return act; }
            @Override public List<Team.Set> team() { return Team.parse(teamIn.getText().toString()); }
            @Override public void commit(List<Team.Set> t) { teamIn.setText(Team.export(t)); }
            @Override public boolean statPoints() { return editSp; }
            @Override public void addWin(View v, int top) { act.addWin(v, top); }
            @Override public TextView winButton(String l, View.OnClickListener c) { return act.winButton(l, c); }
            @Override public void rebuild() {
                int y = act.homeScroll.getScrollY();
                act.homeCol.removeAllViews();
                buildSetEdit();
                act.alignTop();
                act.homeScroll.post(() -> act.homeScroll.scrollTo(0, y));
            }
            @Override public void done() { act.goBack(MainActivity.M_EDIT); }
        }, idx);
        act.go(MainActivity.M_SET);
    }

    void buildSetEdit() {
        act.pageHeader(setEditor == null ? "Edit Pokémon" : setEditor.title(), "");
        if (setEditor != null) setEditor.build();
    }


    /** Saves the team being edited (and makes it the one in use), staying on the page. */
    boolean persistTeam() {
        String text = teamIn.getText().toString().trim();
        if (Team.parse(text).isEmpty()) { act.notice("No Pokémon found in that text. Export from Showdown's teambuilder and paste it."); return false; }
        List<Teams.T> list = Teams.all(prefs);
        String name = editName.trim();
        if (name.isEmpty()) name = "Team " + (list.size() + (editIndex >= 0 ? 0 : 1));
        int idx;
        if (editIndex >= 0 && editIndex < list.size()) { list.get(editIndex).name = name; list.get(editIndex).text = text; list.get(editIndex).notes = editNotes.trim(); idx = editIndex; }
        else { Teams.T nt = new Teams.T(name, text); nt.notes = editNotes.trim(); list.add(0, nt); idx = 0; } // the newest team goes to the top
        Teams.save(prefs, list);
        Teams.setInUse(prefs, idx);
        editIndex = idx; // a new team is now a saved one: later saves update it
        return true;
    }
}
