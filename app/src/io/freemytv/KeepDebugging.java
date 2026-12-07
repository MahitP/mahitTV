package io.freemytv;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import java.io.File;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Settings > System > Keep Debugging On (on by default). Some TVs switch USB debugging or Wireless debugging off by
 * themselves (after an update, a restart or a Wi-Fi change), and everything mahitTV does through its own ADB stops:
 * Close in Recent Apps, Welly's TV tools, the mode switch and Original. Every 60 s in the key service's process, and once
 * after each boot (HomeMode.verifyNow), this puts them back.
 *
 * Only with WRITE_SECURE_SETTINGS, which mahitTV mode grants itself through its ADB (HomeMode). USB debugging is written
 * straight back. Wireless debugging (Android 11+) only where it was seen on and port 5555 is closed, backing off after
 * each refusal: Android asks "Allow wireless debugging on this network?" and switches it off on a network it doesn't
 * trust. Ported from couch-tv's KeepDebugging.kt (MIT, github.com/Seagey/couch-tv, NOTICE.txt).
 */
final class KeepDebugging {
    static final String PERMISSION = "android.permission.WRITE_SECURE_SETTINGS";
    /** Present when the person switched it off; a file, since Settings and the key service are different processes. */
    private static final String OFF_FILE = "keep-debugging-off";
    private static final long EVERY_MS = 60_000L;
    private static boolean ticking;

    private KeepDebugging() {}

    static boolean granted(Context c) {
        return c.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean wanted(Context c) {
        return !new File(c.getFilesDir(), OFF_FILE).exists();
    }

    static void setWanted(Context c, boolean on) {
        File f = new File(c.getFilesDir(), OFF_FILE);
        try {
            if (on) f.delete();
            else f.createNewFile();
        } catch (java.io.IOException e) {
            AppLog.w("keep debugging: " + e.getMessage());
        }
    }

    /** The 60 s check while this process lives (the key service's). */
    static synchronized void start(Context c) {
        if (ticking) return;
        ticking = true;
        final Context app = c.getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        main.postDelayed(new Runnable() {
            @Override public void run() {
                new Thread(() -> {
                    try {
                        check(app);
                    } catch (Exception e) {   // nothing may escape: the key service's process must stay up
                        AppLog.w("keep debugging: " + e.getMessage());
                    }
                }, "keep-debugging").start();
                main.postDelayed(this, EVERY_MS);
            }
        }, 5_000L);
    }

    /** One check: reads both switches and writes back what Rules says. Blocking (a port probe): never on the UI thread. */
    static synchronized void check(Context c) throws InterruptedException {
        if (!wanted(c) || !granted(c)) return;
        android.content.ContentResolver cr = c.getContentResolver();
        SharedPreferences p = c.getSharedPreferences("keep_debugging", Context.MODE_PRIVATE);
        boolean usb = Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0) == 1;
        Boolean wifiNow = Build.VERSION.SDK_INT >= 30 ? Settings.Global.getInt(cr, "adb_wifi_enabled", 0) == 1 : null;
        if (Boolean.TRUE.equals(wifiNow)) p.edit().putBoolean("wifi_seen", true).apply();
        boolean open = portOpen(5555);
        Boolean wifi = Rules.wifiToKeep(wifiNow, p.getBoolean("wifi_seen", false), open);
        long now = System.currentTimeMillis();
        long[] d = Rules.decide(usb, wifi, p.getLong("wifi_last", 0L), p.getInt("wifi_refused", 0), now);
        if (d[0] == 1) {
            Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 1);
            AppLog.w("keep debugging: USB debugging was off, switched it back on");
        }
        if (d[1] == 1) {
            Settings.Global.putInt(cr, "adb_wifi_enabled", 1);
            AppLog.w("keep debugging: Wireless debugging was off, switched it back on (refusals " + d[3] + ")");
        }
        p.edit().putLong("wifi_last", d[2]).putInt("wifi_refused", (int) d[3]).apply();
        // adbd can stop listening on 5555 while the switch still says on; switching USB debugging off and on reopens it.
        // Only where 5555 was seen open before, after 2 closed checks, 10 minutes apart, at most 3 times. With the port
        // closed there's no link of ours to drop.
        if (usb || d[0] == 1) {
            boolean seen = p.getBoolean("seen5555", false) || open;
            int closed = open ? 0 : p.getInt("closed5555", 0) + 1;
            int tries = open ? 0 : p.getInt("tries5555", 0);
            long last = p.getLong("toggled5555", 0L);
            boolean toggle = Rules.reopen5555(seen, closed, last, now, tries);
            SharedPreferences.Editor e = p.edit().putBoolean("seen5555", seen).putInt("closed5555", toggle ? 0 : closed)
                    .putInt("tries5555", toggle ? tries + 1 : tries);
            if (toggle) e.putLong("toggled5555", now);
            e.apply();
            if (toggle) {
                AppLog.w("keep debugging: port 5555 closed with USB debugging on, switching it off and on");
                Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 0);
                Thread.sleep(1500);
                Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 1);
            }
        }
    }

    private static boolean portOpen(int port) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", port), 500);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Plain rules, tested without a TV (tools/KeepDebuggingTest.java). */
    static final class Rules {
        static final long MIN_GAP_MS = 60_000L, MAX_GAP_MS = 6 * 60 * 60_000L, REOPEN_GAP_MS = 10 * 60_000L;
        static final int MAX_TRIES = 3;

        private Rules() {}

        /** The wait after `refused` refusals in a row: 1 min, 2, 4 ... up to 6 hours. */
        static long gap(int refused) {
            return Math.min(MIN_GAP_MS << Math.max(0, Math.min(refused, 20)), MAX_GAP_MS);
        }

        /** The Wireless debugging value decide acts on: null (leave it alone) unless it was on here before and 5555 is closed. */
        static Boolean wifiToKeep(Boolean now, boolean seenOn, boolean open5555) {
            if (now == null) return null;
            if (now) return true;
            if (!seenOn || open5555) return null;
            return false;
        }

        /** Switch USB debugging off and on to reopen 5555? */
        static boolean reopen5555(boolean seenOpen, int closedChecks, long lastToggle, long now, int tries) {
            return seenOpen && closedChecks >= 2 && tries < MAX_TRIES
                    && (lastToggle == 0L || now - lastToggle >= REOPEN_GAP_MS || now < lastToggle);
        }

        /**
         * {usb on (1/0), wifi on (1/0), next last-write time, next refusals}. last: when Wireless debugging was last
         * written on (0 = never); refused: writes in a row it didn't stay on after.
         */
        static long[] decide(boolean usbOn, Boolean wifiOn, long last, int refused, long now) {
            long usb = usbOn ? 0 : 1;
            if (wifiOn == null) return new long[] {usb, 0, last, refused};
            if (wifiOn) return new long[] {usb, 0, last, 0};   // on: any earlier refusal is forgotten
            int r = last > 0 ? refused + 1 : refused;   // off again after we wrote it on: one more refusal
            boolean due = last == 0L || now - last >= gap(r - 1) || now < last;
            return due ? new long[] {usb, 1, now, r} : new long[] {usb, 0, last, refused};
        }
    }
}
