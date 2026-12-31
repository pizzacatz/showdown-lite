package dev.showdown.lite;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * Options → Background battles: while you're searching or in a battle, a foreground service (with a quiet
 * notification) keeps the app running when you switch to another app or turn the screen off. Without it
 * Android freezes the app in the background within seconds, so the connection stalls, the "Your move" and
 * timer notifications never come, and the battle timer can run out unseen.
 */
public final class BattleService extends Service {
    private static final String CHANNEL = "background";
    private static final int ID = 2;
    private static boolean running;
    /** Starts Android has not delivered yet. Stopping the service before then makes Android close the whole app. */
    private static int pending;
    /** Stop was asked for while a start was on its way: the service stops itself once it has come up. */
    private static boolean drop;
    /** Keeps the processor (and so the connection) going with the screen off; held only while the service runs. */
    private android.os.PowerManager.WakeLock wake;

    static boolean running() { return running; }

    /** Starts it (only allowed while the app is in front; false if Android refused). */
    static boolean start(Context c, String text) {
        try {
            Intent i = new Intent(c, BattleService.class).putExtra("text", text);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
            running = true;
            pending++;
            drop = false;
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    static void stop(Context c) {
        running = false;
        if (pending > 0) { drop = true; return; }
        try { c.stopService(new Intent(c, BattleService.class)); } catch (RuntimeException ignored) { }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (pending > 0) pending--;
        String text = intent == null ? null : intent.getStringExtra("text");
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Staying connected", NotificationManager.IMPORTANCE_MIN));
        PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notify)
                .setColor(Notify.COLOR)
                .setContentTitle("Showdown Lite")
                .setContentText(text == null ? "Staying connected" : text)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(ID, n);
        } catch (RuntimeException e) {
            running = false;
            stopSelf();
        }
        if (drop && pending == 0) { // the search ended before this came up
            drop = false;
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            if (wake == null) {
                android.os.PowerManager pm = getSystemService(android.os.PowerManager.class);
                if (pm != null) wake = pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "showdownlite:battle");
            }
            if (wake != null && !wake.isHeld()) wake.acquire(2 * 60 * 60 * 1000L); // a battle or a search never lasts this long
        } catch (RuntimeException ignored) { }
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        if (pending == 0) running = false; // otherwise it has been started again already
        try { if (wake != null && wake.isHeld()) wake.release(); } catch (RuntimeException ignored) { }
        super.onDestroy();
    }

    @Override public void onTaskRemoved(Intent rootIntent) { stopSelf(); } // swiped away: stop with the app

    @Override public IBinder onBind(Intent intent) { return null; }
}
