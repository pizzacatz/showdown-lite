package dev.showdown.lite;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * In-app updates from the repo's rolling "latest" GitHub release (tools/publish_apk.sh). The release is
 * titled "Showdown Lite X.Y.Z (sha)"; a higher X.Y.Z than this build means there's an update. Installing
 * downloads showdown-lite.apk and hands it to Android's PackageInstaller, which asks the user to confirm
 * (and, the first time, to allow this app to install apps). Needs the repo to be public.
 */
final class Updater {
    static final String API = "https://api.github.com/repos/pizzacatz/showdown-lite/releases/tags/latest";
    private static final String ACTION = "dev.showdown.lite.UPDATE_STATUS";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static final class Info {
        String version, url;
        long size;
    }

    interface Progress { void on(String status); }

    private Updater() { }

    /** major*10000 + minor*100 + patch, as in app/build.gradle. */
    static long code(String v) {
        String[] p = v.split("\\.");
        long c = 0;
        for (int i = 0; i < 3; i++) {
            c *= 100;
            if (i < p.length) try { c += Long.parseLong(p[i].replaceAll("\\D.*", "")); } catch (Exception ignored) { }
        }
        return c;
    }

    static long currentCode(Context c) {
        try { return versionCode(c.getPackageManager().getPackageInfo(c.getPackageName(), 0)); }
        catch (Exception e) { return Long.MAX_VALUE; }
    }

    /** The build number of a package. getLongVersionCode() only exists from Android 9 (API 28); calling it on 8 is a crash no catch (Exception) stops. */
    @SuppressWarnings("deprecation")
    static long versionCode(android.content.pm.PackageInfo pi) {
        return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
    }

    /** What a check found: an update, nothing newer, or no answer (offline, GitHub refused, a release it can't read). */
    static final class Result {
        /** The newer release, or null. */
        final Info info;
        /** True when the check itself didn't work, so "no update" is not known. */
        final boolean failed;
        Result(Info info, boolean failed) { this.info = info; this.failed = failed; }
    }

    /** The release in GitHub's answer: its version from the title and its .apk; null if it has either missing. */
    static Info parse(String json) {
        try {
            JSONObject o = new JSONObject(json);
            Matcher m = Pattern.compile("(\\d+\\.\\d+\\.\\d+)").matcher(o.optString("name"));
            JSONArray assets = o.optJSONArray("assets");
            if (!m.find() || assets == null) return null;
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.getJSONObject(i);
                if (!a.optString("name").endsWith(".apk")) continue;
                Info info = new Info();
                info.version = m.group(1);
                info.url = a.optString("browser_download_url");
                info.size = a.optLong("size");
                return info;
            }
        } catch (Exception ignored) { }
        return null;
    }

    /** The outcome of a check: {@code latest} is what {@link #parse} read (null = no usable answer), {@code current} this build's number. */
    static Result result(Info latest, long current) {
        if (latest == null) return new Result(null, true);
        return new Result(code(latest.version) > current ? latest : null, false);
    }

    /** Looks up the latest release off the main thread; calls back on the main thread with what it found. */
    static void check(Context c, java.util.function.Consumer<Result> cb) {
        Context app = c.getApplicationContext();
        new Thread(() -> {
            Info info = null;
            try {
                HttpURLConnection h = (HttpURLConnection) new URL(API).openConnection();
                h.setConnectTimeout(8000);
                h.setReadTimeout(10000);
                h.setRequestProperty("Accept", "application/vnd.github+json");
                h.setRequestProperty("User-Agent", "ShowdownLite");
                if (h.getResponseCode() == 200) info = parse(read(h.getInputStream()));
                h.disconnect();
            } catch (Exception ignored) { }
            Result r = result(info, currentCode(app));
            MAIN.post(() -> cb.accept(r));
        }, "update-check").start();
    }

    /** Downloads and installs the update; reports progress/status lines on the main thread. */
    static void install(Activity a, Info info, Progress p) {
        if (Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
            p.on("Allow Showdown Lite to install apps, then tap Update again.");
            try {
                a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName())));
            } catch (Exception ignored) { }
            return;
        }
        Context app = a.getApplicationContext();
        listen(app, p); // registered before the install can answer
        new Thread(() -> {
            PackageInstaller pi = app.getPackageManager().getPackageInstaller();
            PackageInstaller.Session s = null;
            try {
                HttpURLConnection h = (HttpURLConnection) new URL(info.url).openConnection();
                h.setInstanceFollowRedirects(true);
                h.setConnectTimeout(10000);
                h.setReadTimeout(20000);
                h.setRequestProperty("User-Agent", "ShowdownLite");
                long total = h.getContentLengthLong() > 0 ? h.getContentLengthLong() : info.size;
                PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                sp.setAppPackageName(app.getPackageName());
                if (Build.VERSION.SDK_INT >= 31) sp.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
                int id = pi.createSession(sp);
                s = pi.openSession(id);
                try (InputStream in = h.getInputStream(); OutputStream out = s.openWrite("app.apk", 0, total > 0 ? total : -1)) {
                    byte[] buf = new byte[65536];
                    long got = 0, lastPct = -1;
                    for (int n; (n = in.read(buf)) > 0; ) {
                        out.write(buf, 0, n);
                        got += n;
                        long pct = total > 0 ? got * 100 / total : -1;
                        if (pct != lastPct && pct % 5 == 0) {
                            lastPct = pct;
                            String msg = "Downloading " + info.version + "… " + pct + "%";
                            MAIN.post(() -> p.on(msg));
                        }
                    }
                    s.fsync(out);
                } finally {
                    h.disconnect();
                }
                Intent i = new Intent(ACTION).setPackage(app.getPackageName());
                int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                PendingIntent pend = PendingIntent.getBroadcast(app, id, i, flags);
                MAIN.post(() -> p.on("Installing " + info.version + "…"));
                s.commit(pend.getIntentSender());
                s.close();
            } catch (Exception e) {
                if (s != null) s.abandon();
                String msg = "Update failed: " + e.getMessage();
                MAIN.post(() -> p.on(msg));
            }
        }, "update-install").start();
    }

    private static BroadcastReceiver receiver;

    /** PackageInstaller's answers: show its confirm screen when it asks; report failures. */
    private static void listen(Context app, Progress p) {
        {
            if (receiver != null) try { app.unregisterReceiver(receiver); } catch (Exception ignored) { }
            receiver = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent in) {
                    int st = in.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
                    if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                        Intent confirm = in.getParcelableExtra(Intent.EXTRA_INTENT);
                        if (confirm != null) {
                            confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            try { c.startActivity(confirm); } catch (Exception ignored) { }
                        }
                        p.on("Confirm the update on the next screen.");
                    } else {
                        if (st == PackageInstaller.STATUS_SUCCESS) p.on("Updated."); // the app restarts into the new version
                        else {
                            String m = in.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                            p.on(st == PackageInstaller.STATUS_FAILURE_ABORTED ? "Update cancelled."
                                    : "Update failed" + (m == null ? "." : ": " + m));
                        }
                        // the last answer: the receiver (and the screen its messages go to) is let go
                        try { app.unregisterReceiver(this); } catch (Exception ignored) { }
                        if (receiver == this) receiver = null;
                    }
                }
            };
            IntentFilter f = new IntentFilter(ACTION);
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED);
            else //noinspection UnspecifiedRegisterReceiverFlag -- the flag doesn't exist before Android 13; the branch above uses it
                app.registerReceiver(receiver, f);
        }
    }

    private static String read(InputStream in) throws Exception {
        try (InputStream i = in) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = i.read(buf)) > 0; ) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        }
    }
}
