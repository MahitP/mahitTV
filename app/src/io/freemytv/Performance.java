package io.freemytv;

import android.app.Activity;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.FrameMetrics;
import android.view.Window;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The home screen measures itself (couch-tv #5): while it moves, the frames it draws are timed (FrameMetrics); after
 * FRAMES of them, more than SLOW_SHARE slower than two refreshes makes the next start use the lighter drawing (Ui.LEGACY:
 * no GPU layers, cached shadows), and it says so once. A week later the next start tries the full look again and measures
 * anew, so an update or a faster TV earns it back. Settings > System > Performance overrides it: Full or Lite.
 * Only where LEGACY isn't already forced (Android 12+, 3 GB or more), and Full can't lift what Android 8 to 11 need.
 * Read before Ui.init (no Context): the file is found by path, in user 0's data, which is the TV's.
 */
final class Performance {
    private Performance() {}

    static final String AUTO = "auto", FULL = "full", LITE = "lite";
    static final String[] SETTINGS = {AUTO, FULL, LITE};
    static final int FRAMES = 1200;
    static final float SLOW_SHARE = 0.10f;
    static final long WEEK = 7 * 86_400_000L;

    private static final File FILE = new File("/data/data/io.freemytv/files/performance.txt");

    /** What the file says: the setting, the last measurement (lite or not), when, and whether lite was announced. */
    static final class State {
        String setting = AUTO;
        boolean lite, told;
        long at;

        static State parse(String text) {
            State s = new State();
            for (String line : text.split("\n")) {
                int eq = line.indexOf('=');
                if (eq < 0) continue;
                String k = line.substring(0, eq).trim(), v = line.substring(eq + 1).trim();
                if (k.equals("setting") && java.util.Arrays.asList(SETTINGS).contains(v)) s.setting = v;
                else if (k.equals("lite")) s.lite = v.equals("1");
                else if (k.equals("told")) s.told = v.equals("1");
                else if (k.equals("at")) try { s.at = Long.parseLong(v); } catch (NumberFormatException ignored) {}
            }
            return s;
        }

        String text() {
            return "setting=" + setting + "\nlite=" + (lite ? 1 : 0) + "\ntold=" + (told ? 1 : 0) + "\nat=" + at + "\n";
        }

        /** Lighter drawing at a start `now`: chosen, or measured slow within the week. `forced`: small memory. */
        boolean liteAt(long now, boolean forced) {
            if (setting.equals(LITE)) return true;
            if (setting.equals(FULL)) return false;
            return forced || lite && now - at < WEEK;
        }

        /** Measure at this start: automatic, not forced, and no measurement still standing. */
        boolean measureAt(long now, boolean forced) {
            return setting.equals(AUTO) && !forced && (at == 0 || now - at >= WEEK);
        }
    }

    /** The decision a finished measurement makes. */
    static boolean slow(int frames, int slowFrames) {
        return frames > 0 && slowFrames > frames * SLOW_SHARE;
    }

    static State read() {
        try {
            return State.parse(new String(Files.readAllBytes(FILE.toPath()), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            return new State();
        }
    }

    private static synchronized void write(State s) {
        try {
            File tmp = new File(FILE.getPath() + ".tmp");
            Files.write(tmp.toPath(), s.text().getBytes(StandardCharsets.UTF_8));
            if (!tmp.renameTo(FILE)) tmp.delete();
        } catch (IOException | RuntimeException e) {
            AppLog.w("performance: " + e.getMessage());
        }
    }

    /** What this process started with (Ui.LEGACY's part of it, and the setting), so Settings' change can be noticed. */
    private static State atStart;

    /** Ui.LEGACY's part: read once, at class load. `smallMemory`: under 3 GB, which lite was before this. */
    static synchronized boolean liteAtStart(boolean smallMemory) {
        atStart = read();
        return atStart.liteAt(System.currentTimeMillis(), smallMemory);
    }

    static String setting() {
        return read().setting;
    }

    static void setSetting(String v) {
        State s = read();
        s.setting = v;
        write(s);
    }

    /** The setting changed since this process started: the home screen starts again to use it (HomeActivity.onResume). */
    static boolean changedSinceStart() {
        State start = atStart;
        return start != null && !start.setting.equals(setting());
    }

    // MARK: - Measuring (the home screen's window, :home)

    private static Window.OnFrameMetricsAvailableListener listener;
    private static int frames, slowFrames;
    private static boolean done;

    /** Starts timing the home screen's frames, if this start should measure. Once per process. */
    static void measure(Activity a, boolean smallMemory) {
        if (listener != null || Build.VERSION.SDK_INT < 31 || !read().measureAt(System.currentTimeMillis(), smallMemory)) return;
        float hz = a.getWindowManager().getDefaultDisplay().getRefreshRate();
        long budget = (long) (2 * 1e9 / Math.max(24, hz));   // two refreshes
        HandlerThread t = new HandlerThread("frame-times");
        t.start();
        Activity[] held = {a};
        listener = (window, metrics, dropped) -> {
            if (done || metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1) return;   // a window's first frame is always slow
            frames++;
            if (metrics.getMetric(FrameMetrics.TOTAL_DURATION) > budget) slowFrames++;
            if (frames < FRAMES) return;
            done = true;
            boolean slow = slow(frames, slowFrames);
            AppLog.w("performance: " + slowFrames + " of " + frames + " frames slow" + (slow ? ": lite from the next start" : ""));
            State s = read();
            boolean tell = slow && !s.told;
            s.lite = slow;
            s.at = System.currentTimeMillis();
            s.told |= tell;
            write(s);
            Activity act = held[0];
            act.runOnUiThread(() -> {
                try {
                    act.getWindow().removeOnFrameMetricsAvailableListener(listener);
                } catch (RuntimeException ignored) {
                }
                if (tell) Toast.makeText(act, Ui.tr("mahitTV will use lighter animations to stay smooth on this TV. Settings > System > Performance changes it."),
                        Toast.LENGTH_LONG).show();
            });
            t.quitSafely();
        };
        a.getWindow().addOnFrameMetricsAvailableListener(listener, new Handler(t.getLooper()));
    }
}
