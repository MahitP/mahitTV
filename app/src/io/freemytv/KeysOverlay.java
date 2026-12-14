package io.freemytv;

import android.accessibilityservice.AccessibilityService;
import android.graphics.PixelFormat;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * The volume and the brightness over every app but the home screen (which shows its own): the key service's own
 * windows (TYPE_ACCESSIBILITY_OVERLAY, which needs no other permission), on its thread, so they come with the key.
 * - The HUD: VolumeHud, as the home screen's, against the left edge.
 * - The dimmer: black over everything at 0.78 × (100 − brightness) %, as the home screen's own, so the channel keys dim
 *   the picture on any TV (many TCL panels ignore screen_brightness, which HomeMode.brightness also sets in mahitTV
 *   mode). While the home screen is in front it's hidden: the home screen dims itself.
 * Nothing is added until it's needed; the windows go with the service.
 */
final class KeysOverlay {
    private final AccessibilityService service;
    private final WindowManager wm;
    private View dimmer, tint;
    private VolumeHud hud;
    private boolean homeInFront = true, tintOn, bedtimeWatched;
    /** Bedtime's tint: warm amber, light enough to read through. */
    private static final int TINT = 0xFFFF8A1F;
    private static final float TINT_ALPHA = 0.2f;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable bedtimeTick = new Runnable() {
        @Override public void run() {
            bedtime();
            checkLimit();
            main.postDelayed(this, 60_000L - System.currentTimeMillis() % 60_000L);
        }
    };
    private final android.content.BroadcastReceiver settings = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context c, android.content.Intent i) { bedtime(); }
    };

    KeysOverlay(AccessibilityService service) {
        this.service = service;
        wm = (WindowManager) service.getSystemService(android.content.Context.WINDOW_SERVICE);
    }

    private boolean ensure() {
        if (hud != null) return true;
        try {
            DisplayMetrics m = new DisplayMetrics();
            wm.getDefaultDisplay().getRealMetrics(m);
            float k = m.widthPixels / 1920f;
            int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
            View d = new View(service);
            d.setBackgroundColor(0xFF000000);
            d.setAlpha(0);
            d.setVisibility(View.GONE);
            WindowManager.LayoutParams dp = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    flags | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
            wm.addView(d, dp);
            View t = new View(service);   // Bedtime's tint, over every app and the home screen alike
            t.setBackgroundColor(TINT);
            t.setAlpha(0);
            t.setVisibility(View.GONE);
            wm.addView(t, new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    flags | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT));
            tint = t;
            VolumeHud h = new VolumeHud(service, null);
            int hw = Math.round(VolumeHud.VIEW_W * k), hh = Math.round(VolumeHud.VIEW_H * k);
            WindowManager.LayoutParams hp = new WindowManager.LayoutParams(hw, hh,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT);
            hp.gravity = Gravity.TOP | Gravity.LEFT;
            hp.x = 0;
            hp.y = Math.round(VolumeHud.CENTER_Y * k) - hh / 2;   // the middle of the left edge, as on the home screen
            wm.addView(Rtl.mirror(h), hp);
            dimmer = d;
            hud = h;
            return true;
        } catch (RuntimeException e) {
            AppLog.w("keys overlay: " + e.getMessage());
            return false;
        }
    }

    /** A channel key in another app: the brightness by `delta` percent, the dimmer at once, the HUD with the sun. */
    void brightness(int delta) {
        if (!ensure()) return;
        int was = Prefs.brightness(), b = Math.max(0, Math.min(100, was + delta));
        if (b != was) {
            Prefs.setBrightness(b);
            HomeMode.brightness(service, b);   // the TV's own too, in mahitTV mode
        }
        dim();
        hud.showBrightness(b, b == was ? Integer.signum(delta) : 0);
    }

    /** A volume key in another app, once the volume changed (RemoteKeys.adjustVolume): the HUD with the speaker. */
    void volume(int percent, boolean muted, int push) {
        if (!ensure()) return;
        hud.show(percent, muted, push);
    }

    /** The window in front changed: over the home screen, neither (it has its own); anywhere else, the dimmer. */
    void home(boolean inFront) {
        homeInFront = inFront;
        if (inFront && hud != null) hud.dismiss();
        dim();
    }

    private void dim() {
        int b = Prefs.brightness();
        boolean on = !homeInFront && b < 100;
        if (on && !ensure()) return;
        if (dimmer == null) return;
        dimmer.setAlpha(0.78f * (100 - b) / 100f);
        dimmer.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    /** Bedtime: checked every minute and when Settings changes it, for as long as the service runs. */
    void watchBedtime() {
        if (bedtimeWatched) return;
        bedtimeWatched = true;
        android.content.IntentFilter f = new android.content.IntentFilter(GlowRing.ACTION_SETTINGS);
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33) service.registerReceiver(settings, f, android.content.Context.RECEIVER_NOT_EXPORTED);
            else service.registerReceiver(settings, f);
        } catch (RuntimeException e) {
            AppLog.w("bedtime: " + e.getMessage());
        }
        main.post(bedtimeTick);
    }

    /** Whether Bedtime's tint shows at this hour: from `start` (0 is off) until 7 AM. */
    static boolean bedtime(int start, int hour) {
        return start != 0 && (hour >= start || hour < 7);
    }

    private void bedtime() {
        boolean on = bedtime(Prefs.bedtime(), java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY));
        if (on == tintOn || on && !ensure() || tint == null) return;
        tintOn = on;
        final View t = tint;
        t.animate().cancel();
        if (on) {
            t.setVisibility(View.VISIBLE);
            t.animate().alpha(TINT_ALPHA).setDuration(3000).start();
        } else {
            t.animate().alpha(0).setDuration(3000).withEndAction(() -> t.setVisibility(View.GONE)).start();
        }
    }

    private long timesUpAt;

    /**
     * Kids mode's Daily Limit (AppLock.limitOnFile): once today's time in apps reaches it, the home screen comes back
     * over the app with "Time's up" (HomeActivity.EXTRA_TIMES_UP), again each minute an app is open. Off the main thread.
     */
    private void checkLimit() {
        int limit = AppLock.limitOnFile(service);
        if (limit <= 0 || homeInFront || System.currentTimeMillis() - timesUpAt < 55_000) return;
        new Thread(() -> {
            if (!ScreenTime.allowed(service)) return;
            long used = 0;
            for (ScreenTime.Entry e : ScreenTime.today(service)) used += e.ms;
            if (used < limit * 60_000L) return;
            main.post(() -> {
                if (homeInFront) return;
                timesUpAt = System.currentTimeMillis();
                try {
                    service.startActivity(new android.content.Intent(service, HomeActivity.class)
                            .putExtra(HomeActivity.EXTRA_TIMES_UP, true).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                    AppLog.w("Daily Limit reached");
                } catch (RuntimeException e) {
                    AppLog.w("Daily Limit: " + e.getMessage());
                }
            });
        }, "limit").start();
    }

    /** The service is going (Original, or the switch turned it off): its windows with it. */
    void gone() {
        main.removeCallbacks(bedtimeTick);
        if (bedtimeWatched) {
            try {
                service.unregisterReceiver(settings);
            } catch (RuntimeException ignored) {
            }
            bedtimeWatched = false;
        }
        for (View v : new View[] {dimmer, tint, hud}) {
            if (v == null) continue;
            try {
                wm.removeView(v);
            } catch (RuntimeException ignored) {
            }
        }
        dimmer = tint = null;
        tintOn = false;
        hud = null;
    }
}
