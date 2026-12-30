package dev.showdown.lite;

import org.json.JSONObject;

/**
 * Whether the ladder may match you with bots. Showdown keeps this per sign-in (allowLadderBots in |updateuser|'s
 * settings) and can start it switched on, so the app's own option (allowBots, off by default) is applied each time.
 */
final class LadderBots {
    /** Showdown's own words for the help ticket, so it can be found there. */
    static final String FLAG_NOTICE = "Showdown has marked this account as a bot, so it can still match you with bots. "
            + "On Showdown's website, open a help ticket: \"I've been wrongly flagged as a bot\".";

    /** The server's setting (null until it says; an older local server never does), and what it was last asked for. */
    private Boolean server, asked;
    /** The account last signed in to is one Showdown lists as a bot. */
    boolean accountFlagged;

    /** Reads |updateuser|name|named|avatar|settings. */
    void onUpdateUser(String line, boolean named) {
        String[] f = line.split("\\|", 6);
        if (f.length < 6) return;
        try {
            JSONObject o = new JSONObject(f[5]);
            if (!o.has("allowLadderBots")) return;
            server = o.getBoolean("allowLadderBots");
            // Opting in is asked once per sign-in: the same account open elsewhere (the desktop app) with bots off
            // wins, instead of the two undoing each other.
            if (!named || !Boolean.TRUE.equals(asked)) asked = null;
        } catch (Exception ignored) { }
    }

    /** The message that brings the server in line with the option, or null when there's nothing to send. */
    String command(boolean want) {
        if (server == null || server == want || (asked != null && asked == want)) return null;
        asked = want;
        return "|/noreply " + (want ? "/allowbots" : "/blockbots");
    }

    /**
     * True for an account Showdown lists as a bot (type 10 in the login server's signed answer:
     * challenge,userid,type,date,host;signature). It matches those with bots without looking at the opt-out.
     */
    static boolean flagged(String assertion) {
        return Boolean.TRUE.equals(label(assertion));
    }

    /** As flagged(), but null when the answer doesn't say what type the account is. */
    static Boolean label(String assertion) {
        if (assertion == null) return null;
        String[] f = assertion.split(";", 2)[0].split(",");
        return f.length > 2 && f[2].matches("\\d+") ? f[2].equals("10") : null;
    }
}
