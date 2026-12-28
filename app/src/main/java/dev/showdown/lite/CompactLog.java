package dev.showdown.lite;

import static dev.showdown.lite.Views.dp;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The compact battle log (Options → Compact battle log): one line per action, built from the protocol
 * instead of Showdown's sentences, so a whole doubles turn fits in the small log.
 *
 *   ● Lopunny [Fake Out] → Empoleon −5% ▬▬ [½×] [flinch]
 *
 * Who (a dot and the name in the side's colour), the move on its type colour, a drawn arrow and the target,
 * the damage with the HP left as a bar, then chips for effectiveness, stat changes, status and whatever
 * else the move did. What happens to another Pokémon goes on an indented line under it.
 */
final class CompactLog {
    private static final int X = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
    private static final int CHIP = 0xFF2A313D, TXT = 0xFFD5D9E0;
    private static final String[] STATS = {"atk", "Atk", "def", "Def", "spa", "SpA", "spd", "SpD", "spe", "Spe", "accuracy", "Acc", "evasion", "Eva"};

    private final Map<String, Float> hp = new HashMap<>();        // "p1: Name" -> 0..1
    private final Map<String, String> slot = new HashMap<>();     // "p1a" -> "p1: Name"
    private final Map<String, String> species = new HashMap<>();  // "p1: Name" -> species
    private final Set<String> seen = new HashSet<>();             // abilities and items already shown once
    private final Set<String> fainted = new HashSet<>();
    private final int[] size = {6, 6};

    private SpannableStringBuilder out;
    private Battle b;
    private String lineMon;   // the Pokémon the end of the current line is about (chips for it go there)
    private String actor;     // who made the move on the current action line
    private boolean inline;   // the action has no single target: other Pokémon's results follow on the same line
    private String moveType;
    private String lastChip;  // the ability or item named by the newest chip

    /** Formats these protocol lines (already resolved for the viewer); the returned text ends each line with \n. */
    SpannableStringBuilder feed(List<String> lines, Battle battle) {
        out = new SpannableStringBuilder();
        b = battle;
        for (String l : lines) {
            try { line(l); } catch (Exception ignored) { }
        }
        flush();
        if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') out.append('\n');
        PsLog.arrows(out, 0);
        return out;
    }

    /** What the turn band should say instead of the battle's current field state (a replay sets it per turn). */
    String band;

    /**
     * A whole log at once, for a replay: the text, and in ends[i] how much of it exists once line i has been
     * read (a spread move's results join its line when the next line starts, so they count from there).
     */
    SpannableStringBuilder all(List<String> lines, Battle battle, String[] bands, int[] ends) {
        out = new SpannableStringBuilder();
        b = battle;
        for (int i = 0; i < lines.size(); i++) {
            band = bands == null ? "" : bands[i];
            try { line(lines.get(i)); } catch (Exception ignored) { }
            ends[i] = main != null ? main.length() : out.length();
        }
        flush();
        if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') out.append('\n');
        if (!lines.isEmpty()) ends[lines.size() - 1] = out.length();
        PsLog.arrows(out, 0);
        band = null;
        return out;
    }

    /** Where the last line of text[from, to) starts (its own closing line break doesn't count). */
    static int lastLine(CharSequence text, int from, int to) {
        for (int k = to - 2; k >= from; k--) if (text.charAt(k) == '\n') return k + 1;
        return from;
    }

    // ---- small helpers ----
    private static String key(String ident) {
        int c = ident.indexOf(':');
        return c < 2 ? ident : ident.substring(0, 2) + ident.substring(c);
    }
    private static int sideNo(String keyOrIdent) { return keyOrIdent.startsWith("p2") ? 1 : 0; }
    private boolean mine(String keyOrIdent) { return keyOrIdent.startsWith(b != null && "p2".equals(b.me) ? "p2" : "p1"); }
    private int sideColor(String k) { return mine(k) ? PsLog.ME : PsLog.FOE; }
    private String shown(String k) {
        String nick = k.substring(k.indexOf(':') + 1).trim();
        return Battle.shown(nick, species.get(k), mine(k));
    }

    /** A spread move's results, one piece per target ("Beedrill ½× −13% ▬"), joined to the move's line when it ends. */
    private final java.util.LinkedHashMap<String, SpannableStringBuilder> segs = new java.util.LinkedHashMap<>();
    private SpannableStringBuilder main;

    private void flush() {
        if (main == null) return;
        out = main;
        main = null;
        for (SpannableStringBuilder sg : segs.values()) out.append("   ").append(sg);
        segs.clear();
    }

    private void newLine() {
        flush();
        if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') out.append('\n');
        lineMon = null;
        actor = null;
        inline = false;
    }
    private int mark() { return out.length(); }
    private void color(int from, int c, boolean bold) {
        out.setSpan(new ForegroundColorSpan(c), from, out.length(), X);
        if (bold) out.setSpan(new StyleSpan(Typeface.BOLD), from, out.length(), X);
    }
    private void small(int from) { out.setSpan(new RelativeSizeSpan(0.9f), from, out.length(), X); }
    private void dot(String k) {
        int s = mark();
        out.append("•");
        out.setSpan(new PsLog.Dot(sideColor(k)), s, out.length(), X);
    }
    private void name(String k) {
        int s = mark();
        out.append(shown(k));
        color(s, sideColor(k), true);
    }
    private void chip(String text, int bg, int fg) {
        out.append(' ');
        int s = mark();
        out.append(text);
        out.setSpan(new PsLog.Chip(bg, fg, true), s, out.length(), X);
    }
    private void chip(String text, int fg) { chip(text, CHIP, fg); }
    private void bar(float frac) {
        int s = mark();
        out.append("▬");
        out.setSpan(new PsLog.Bar(frac), s, out.length(), X);
    }
    private void note(String text) {
        newLine();
        int s = mark();
        out.append(text);
        color(s, PsLog.DIM, false);
        small(s);
        out.setSpan(new LeadingMarginSpan.Standard(dp(12)), s, out.length(), X);
    }

    /**
     * Puts the writing position where something about this Pokémon belongs: the end of the current line when
     * that line is already about it, the same line with its name when the move has no single target, else an
     * indented line of its own.
     */
    private void about(String k) {
        if (k.equals(lineMon)) return;
        if (inline && actor != null) {
            // No single target: everything about one Pokémon is gathered in its own piece of the line.
            if (main == null) main = out;
            SpannableStringBuilder sg = segs.get(k);
            if (sg == null) { sg = new SpannableStringBuilder(); segs.put(k, sg); out = sg; name(k); }
            else out = sg;
            lineMon = k;
            return;
        }
        boolean open = out.length() > 0 && out.charAt(out.length() - 1) != '\n';
        String a = actor;
        if (open) out.append('\n');
        int s = mark();
        out.append(" ");
        name(k);
        out.setSpan(new LeadingMarginSpan.Standard(dp(12)), s, out.length(), X);
        small(s);
        lineMon = k;
        actor = a; // still the same action: later results for other Pokémon get their own lines too
    }

    private static float frac(String cond) {
        // "261/275", "50/100y" (a colour letter after the number), "37/100 brn", "0 fnt"
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\s*(\\d+(?:\\.\\d+)?)(?:/(\\d+(?:\\.\\d+)?))?").matcher(cond);
        if (!m.find()) return 1;
        float n = Float.parseFloat(m.group(1));
        if (m.group(2) == null) return n == 0 ? 0 : 1;
        return n / Math.max(1f, Float.parseFloat(m.group(2)));
    }
    private static String pct(float d) {
        float v = Math.abs(d) * 100;
        return v >= 9.95f || Math.abs(v - Math.round(v)) < 0.05f ? String.valueOf(Math.round(v)) : String.format(java.util.Locale.US, "%.1f", v);
    }
    private static String from(String[] a) {
        for (int i = 2; i < a.length; i++) if (a[i].startsWith("[from]")) {
            String f = Battle.eff(a[i].substring(6).trim());
            switch (f) {
                case "psn": case "tox": return "poison";
                case "brn": return "burn";
                case "Recoil": case "recoil": return "recoil";
                case "confusion": return "confusion";
                default: return f;
            }
        }
        return "";
    }
    private static boolean has(String[] a, String tag) { for (String x : a) if (x.startsWith(tag)) return true; return false; }

    private float eff(String k) {
        Dex.Species sp = Dex.species(species.getOrDefault(k, ""));
        return moveType == null || sp == null ? 1f : Dex.effectiveness(moveType, sp.types);
    }

    // ---- one protocol line ----
    private void line(String l) {
        if (l == null || l.isEmpty()) return;
        if (!l.startsWith("|-heal|") && !l.startsWith("|-damage|")) lastChip = null;
        if (l.charAt(0) != '|') { note(l); return; }
        String[] a = l.substring(1).split("\\|", -1);
        String p = a.length > 1 ? a[1] : "";
        String k = p.matches("p[1-4][a-d]?: .*") ? key(p) : null;
        switch (a[0]) {
            case "teamsize": size[sideNo(p)] = Integer.parseInt(a[2]); break;
            case "turn": {
                newLine();
                PsLog.turn(out, "Turn " + p, band != null ? band : b == null ? "" : b.fieldSummary());
                break;
            }
            case "switch": case "drag": case "replace": {
                String pos = p.substring(0, p.indexOf(':'));
                String prev = slot.get(pos);
                species.put(k, a[2].split(",")[0]);
                float f = a.length > 3 ? frac(a[3]) : 1;
                hp.put(k, f);
                slot.put(pos, k);
                newLine();
                dot(k);
                if (prev != null && !prev.equals(k) && !fainted.contains(prev)) {
                    name(prev);
                    out.append(' ');
                    int s = mark();
                    out.append("⇄");
                    out.setSpan(new PsLog.Swap(), s, out.length(), X);
                    color(s, PsLog.DIM, false);
                    out.append(' ');
                    name(k);
                } else {
                    name(k);
                    int s = mark();
                    out.append(a[0].equals("drag") ? " dragged in" : " sent in");
                    color(s, PsLog.DIM, false);
                    small(s);
                }
                bar(f);
                lineMon = k;
                break;
            }
            case "detailschange": case "-formechange": if (k != null && a.length > 2) species.put(k, a[2].split(",")[0]); break;
            case "move": {
                newLine();
                Dex.Move mv = Dex.move(Login.toId(a[2]), b != null && b.formatId().contains("champions"));
                moveType = mv == null ? null : mv.type;
                dot(k);
                name(k);
                chip(a[2], mv == null ? CHIP : Views.darken(Dex.typeColor(mv.type), 0.78f), 0xFFFFFFFF);
                String t = a.length > 3 && a[3].matches("p[1-4][a-d]?: .*") ? key(a[3]) : null;
                boolean spread = has(a, "[spread]");
                actor = k;
                if (t != null && !t.equals(k) && !spread) {
                    out.append(" → ");
                    name(t);
                    lineMon = t;
                } else {
                    lineMon = k;
                    inline = true;
                }
                if (has(a, "[miss]")) chip("miss", PsLog.WARN);
                break;
            }
            case "cant": {
                newLine();
                dot(k);
                name(k);
                String r = a.length > 2 ? Battle.eff(a[2]) : "";
                String why = r.equals("flinch") ? "flinched" : r.equals("slp") ? "is asleep" : r.equals("par") ? "is paralyzed"
                        : r.equals("frz") ? "is frozen" : r.equals("recharge") ? "must recharge" : "can't move" + (r.isEmpty() ? "" : " (" + r + ")");
                int s = mark();
                out.append(' ').append(why);
                color(s, PsLog.DIM, false);
                break;
            }
            case "-damage": case "-heal": case "-sethp": {
                float now = frac(a[2]), was = hp.containsKey(k) ? hp.get(k) : 1f, d = now - was;
                hp.put(k, now);
                boolean residual = actor == null;
                if (residual) { newLine(); int s = mark(); out.append(" "); name(k); out.setSpan(new LeadingMarginSpan.Standard(dp(12)), s, out.length(), X); small(s); lineMon = k; }
                else about(k);
                int s = mark();
                out.append(' ').append(d <= 0 ? "−" : "+").append(pct(d)).append('%');
                boolean good = (d > 0) == mine(k); // your Pokémon healed, or the foe's hurt
                color(s, good ? PsLog.GOOD : PsLog.BAD, true);
                bar(now);
                String why = from(a);
                // The reason, unless the chip just before it already names it ("Sitrus Berry eaten").
                if (!why.isEmpty() && !why.equals(lastChip)) { int w = mark(); out.append(' ').append(why); color(w, PsLog.DIM, false); small(w); }
                break;
            }
            case "-supereffective": about(k); chip(eff(k) >= 4 ? "4×" : "2×", PsLog.GOOD); break;
            case "-resisted": about(k); chip(eff(k) <= 0.25f ? "¼×" : "½×", TXT); break;
            case "-immune": about(k); chip("immune", PsLog.DIM); break;
            case "-crit": about(k); chip("crit", PsLog.WARN); break;
            case "-miss": {
                String t = a.length > 2 && a[2].matches("p[1-4][a-d]?: .*") ? key(a[2]) : null;
                if (t != null) about(t);
                chip("miss", PsLog.WARN);
                break;
            }
            case "-fail": {
                if (k != null) about(k);
                // "|-fail|p1b: Kangaskhan|unboost|Attack|[from] ability: Scrappy": a stat drop that didn't land, not a failed move
                if (a.length > 2 && a[2].equals("unboost")) { String why = from(a); chip((why.isEmpty() ? "" : why + ": ") + "drop blocked", PsLog.GOOD); }
                else chip("failed", PsLog.WARN);
                break;
            }
            case "-block": if (k != null) about(k); chip("blocked", TXT); break;
            case "-boost": case "-unboost": case "-setboost": {
                about(k);
                boolean up = !a[0].equals("-unboost");
                String st = a[2];
                for (int i = 0; i < STATS.length; i += 2) if (STATS[i].equals(a[2])) st = STATS[i + 1];
                chip(st + (up ? " ▲" : " ▼") + a[3], up ? PsLog.GOOD : PsLog.BAD);
                break;
            }
            case "-clearboost": case "-clearallboost": case "-clearnegativeboost":
                if (k != null) about(k);
                chip("stats reset", TXT);
                break;
            case "-status": about(k); chip(a[2].toUpperCase(java.util.Locale.ROOT), Views.darken(Battle.statusColor(a[2]), 0.8f), 0xFFFFFFFF); break;
            case "-curestatus": about(k); chip(a[2].toUpperCase(java.util.Locale.ROOT) + " cured", PsLog.GOOD); break;
            case "-ability": case "-item": case "-enditem": {
                about(k);
                String what = Battle.eff(a[2]);
                boolean first = seen.add(k + "|" + what); // first time it is seen: marked, since that is what you scout for
                chip(what + (a[0].equals("-enditem") ? (has(a, "[eat]") ? " eaten" : " used") : ""), first ? PsLog.WARN : PsLog.DIM);
                lastChip = what;
                break;
            }
            case "-mega": about(k); chip("Mega Evolved", 0xFF6B3F96, 0xFFFFFFFF); break;
            case "-terastallize": about(k); chip("Tera " + a[2], Views.darken(Dex.typeColor(a[2]), 0.78f), 0xFFFFFFFF); break;
            case "-activate": case "-singleturn": case "-singlemove": case "-start": case "-end": case "-prepare": {
                if (k == null || a.length < 3) break;
                String what = Battle.eff(a[2]);
                if (what.isEmpty() || what.equals("typechange") && a.length > 3) what = a.length > 3 ? a[3] + " type" : what;
                if (a[0].equals("-singleturn") && k.equals(actor)) break; // "Protect" is already the move on this line
                about(k);
                chip(what + (a[0].equals("-end") ? " ended" : ""), a[0].equals("-end") ? PsLog.DIM : TXT);
                break;
            }
            case "faint": {
                fainted.add(k);
                hp.put(k, 0f);
                newLine();
                dot(k);
                int s = mark();
                out.append(shown(k));
                color(s, sideColor(k), true);
                out.setSpan(new StrikethroughSpan(), s, out.length(), X);
                s = mark();
                out.append(" fainted");
                color(s, PsLog.BAD, true);
                int gone = 0;
                for (String f : fainted) if (sideNo(f) == sideNo(k)) gone++;
                s = mark();
                out.append("  ·  ").append(String.valueOf(Math.max(0, size[sideNo(k)] - gone))).append(" left");
                color(s, PsLog.DIM, false);
                small(s);
                break;
            }
            case "-weather": {
                if (has(a, "[upkeep]")) break;
                String w = p.equals("RainDance") ? "Rain" : p.equals("SunnyDay") ? "Sun" : p.equals("Sandstorm") ? "Sand" : p.equals("Snowscape") || p.equals("Hail") ? "Snow" : p;
                note(p.equals("none") ? "The weather cleared" : w + " started");
                break;
            }
            case "-fieldstart": note(Battle.eff(p) + " started"); break;
            case "-fieldend": note(Battle.eff(p) + " ended"); break;
            case "-sidestart": note(Battle.eff(a[2]) + (mine(p) ? " on your side" : " on the foe's side")); break;
            case "-sideend": note(Battle.eff(a[2]) + (mine(p) ? " ended on your side" : " ended on the foe's side")); break;
            case "upkeep": newLine(); break; // what follows is end-of-turn damage and healing, not the last move's
            case "win": {
                newLine();
                int s = mark();
                out.append(p).append(" won the battle!");
                color(s, TXT, true);
                break;
            }
            case "tie": newLine(); out.append("The battle ended in a tie."); break;
            case "c": case "chat": case "c:": {
                int ni = a[0].equals("c:") ? 2 : 1;
                if (a.length <= ni + 1) break;
                String msg = a[ni + 1];
                if (msg.startsWith("/") && !msg.startsWith("//")) break;
                newLine();
                int s = mark();
                out.append(a[ni].trim()).append(": ");
                color(s, 0xFF8097BA, true);
                int m = mark();
                out.append(msg);
                color(m, 0xFF8097BA, false);
                small(s);
                break;
            }
            case "raw": case "html":
                note(Battle.stripHtml(l.substring(l.indexOf('|', 1) + 1)).replace("&rarr;", "→").replace("&nbsp;", " ").trim().replace("\n", " "));
                break;
            case "-message": case "message": note(p); break;
            case "-hint": note("(" + p + ")"); break;
            case "error": case "bigerror": { newLine(); int s = mark(); out.append(p); color(s, PsLog.BAD, false); break; }
            case "inactive": case "inactiveoff":
                if (!PsLog.COUNTDOWN.matcher(p).find() && !PsLog.TIMER_ON.matcher(p).find()) note(p);
                break;
            case "tier": note("Format: " + p); break;
            default: break;
        }
    }
}
