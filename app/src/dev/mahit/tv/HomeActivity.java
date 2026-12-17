package dev.mahit.tv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.io.File;

/**
 * The Welly home screen (Android's "Home" role in Welly mode). It runs in the :home process: if it crashes,
 * the safety net in the main process keeps working. On the 3rd crash within 5 min, the Watchdog gives the home screen
 * back to the TV's original one.
 */
public class HomeActivity extends Activity {
    /** Opens All Apps (a remote's All Apps button, RemoteKeys). */
    static final String EXTRA_ALL_APPS = "dev.mahit.tv.ALL_APPS";
    /** The remote's microphone button (RemoteKeys.onMic): Welly's tab, listening, instead of Google's assistant. */
    static final String EXTRA_WELLY = "dev.mahit.tv.WELLY";
    /** The Welly tab only, never the microphone (a computer's tv_open). */
    static final String EXTRA_WELLY_TAB = "dev.mahit.tv.WELLY_TAB";
    /** Kids mode's Daily Limit was reached (KeysOverlay.checkLimit). */
    static final String EXTRA_TIMES_UP = "dev.mahit.tv.TIMES_UP";
    /** A locked app opened from outside the home screen (the remote's button, the screensaver): its passcode here. */
    static final String EXTRA_UNLOCK = "dev.mahit.tv.UNLOCK", EXTRA_UNLOCK_URI = "dev.mahit.tv.UNLOCK_URI";
    /** Opens Recent Apps (Home held, RemoteKeys). */
    static final String EXTRA_RECENTS = "dev.mahit.tv.RECENTS";
    /** Connect Claude's tv_lock: the lock screen and profile picker, as leaving the TV for the night. */
    static final String EXTRA_LOCK = "dev.mahit.tv.LOCK";
    /** A place from another TV waits in handoff-play.json (Handoff.playHere). Only a boolean: any app can start this activity. */
    static final String EXTRA_PLAY_HERE = "dev.mahit.tv.PLAY_HERE";
    /** Two Home presses this close together open Recent Apps (tvOS's double press of the TV button). */
    static final long DOUBLE_HOME_MS = 400;
    private long lastHome;
    private HomeView home;
    private WallpaperVideoView wallpaperVideo;
    private TrailerView trailer;
    private AerialCache aerialCache;
    private final AerialRequest aerialRequest = new AerialRequest();
    private int prefsVersion = Prefs.version;   // settings changed while we were away: start over
    /** The home screen while it's in front (UI thread), for what a computer changes meanwhile (McpTools). */
    private static HomeActivity front;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Fire TV: HomeActivity's resumeWhilePausing leaves window focus on Amazon's paused launcher there, so every
        // launch goes to FireHomeActivity, the Fire TV home.
        if (HomeMode.AMAZON && !(this instanceof FireHomeActivity)) {
            startActivity(new Intent(this, FireHomeActivity.class));
            finish();
            return;
        }
        Watchdog.install(this);
        SleepTimer.listen(this);
        SleepTimer.check(this);
        if (Watchdog.crashedTooOften(this)) {
            // Don't try to draw again: only show a notice while the main process restores the original home screen.
            HomeMode.requestRevertHome(this);
            // On the Frosted Horizon (day or twilight by the hour: nothing else is loaded on this path), never a void.
            int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
            boolean dark = hour < 7 || hour >= 19;
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            TextView t = new TextView(this);
            t.setText(Ui.tr("WellyTV’s home screen ran into a problem.\nGoing back to the TV’s original home screen…"));
            t.setTextColor(dark ? Color.WHITE : 0xFF1C1C1E);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
            t.setGravity(Gravity.CENTER);
            try {   // the app's own type, as everywhere; the system's if even that fails here
                Ui.init(this);
                if (Ui.medium != null) t.setTypeface(Ui.medium);
            } catch (RuntimeException | OutOfMemoryError e) {
                AppLog.w("crash notice: no font: " + e);
            }
            try {
                t.setBackground(new BitmapDrawable(getResources(), Horizon.get(dm.widthPixels, dm.heightPixels, dark)));
            } catch (RuntimeException | OutOfMemoryError e) {
                t.setBackgroundColor(dark ? 0xFF1C2638 : 0xFFDCE6EF);   // the Horizon's mid-sky
            }
            setContentView(t);
            return;
        }
        Ui.init(this);
        aerialCache = new AerialCache(new File(getCacheDir(), "aerials"));
        wallpaperVideo = new WallpaperVideoView(this);
        home = new HomeView(this, aerialCache, new HomeView.AerialPlayback() {
            @Override public void show(long generation, String url) {
                final long token = aerialRequest.show(url);
                wallpaperVideo.grade(Wallpaper.grade(Wallpaper.partOfDay(System.currentTimeMillis())));
                aerialCache.fetch(url, file -> runOnUiThread(() -> {
                    if (!aerialRequest.matches(token, url)) return;
                    if (file == null) { wallpaperVideo.hide(); home.aerialFailed(generation, url); }
                    // The sky stops drawing only once the video's first frame is on screen (no black gap while it starts).
                    else if (aerialRequest.videoReady(token, url)) wallpaperVideo.show(file, () -> home.aerialReady(generation, url), () -> home.aerialFailed(generation, url));
                }));
            }
            @Override public void hide(long generation) { aerialRequest.hide(); wallpaperVideo.hide(); }
        });
        FrameLayout root = new FrameLayout(this);
        trailer = new TrailerView(this);
        home.trailers = trailer;
        root.addView(wallpaperVideo, new FrameLayout.LayoutParams(-1, -1));
        root.addView(trailer, new FrameLayout.LayoutParams(-1, -1));
        root.addView(home, new FrameLayout.LayoutParams(-1, -1));
        setContentView(Rtl.mirror(root));
        getWindow().setBackgroundDrawable(null);
        if (getIntent().getBooleanExtra(EXTRA_ALL_APPS, false)) home.showAllApps();
        if (getIntent().getBooleanExtra(EXTRA_WELLY, false)) home.listenWelly();
        if (getIntent().getBooleanExtra(EXTRA_WELLY_TAB, false)) home.showWelly();
        if (getIntent().getBooleanExtra(EXTRA_TIMES_UP, false)) home.timesUp();
        if (getIntent().hasExtra(EXTRA_UNLOCK)) home.askUnlock(getIntent().getStringExtra(EXTRA_UNLOCK), getIntent().getStringExtra(EXTRA_UNLOCK_URI));
        if (getIntent().getBooleanExtra(EXTRA_RECENTS, false)) home.showRecents();
        if (getIntent().getBooleanExtra(EXTRA_PLAY_HERE, false)) home.playHere();
        // At power-on "Live TV" (#346): the first time the home screen comes up after a full start, in Welly mode.
        if (HomeMode.noteHomeShown(this) && SystemClock.elapsedRealtime() < 240_000 && "live".equals(Prefs.powerOn())) {
            org.json.JSONObject s = HomeMode.state(this);
            if (HomeMode.FREE.equals(s.optString("mode")) && !s.optBoolean("homeReverted")) home.postDelayed(powerOnLive, 10_000);
        }
    }

    private boolean resumed, keyPressed;

    /** At power-on's Live TV, unless something else came to the front or someone already used the remote. */
    private final Runnable powerOnLive = () -> {
        if (!resumed || keyPressed) return;
        AppLog.w("at power-on: Live TV");
        HomeApps.open(this, HomeApps.action(HomeApps.LIVE_TV, HomeApps.TOP_LIVE, Ui.tr("Live TV"), "live_tv"), null);
    };

    /** A notice in the home screen's pill (Pill.show sends it here). */
    void toast(String text) {
        if (home != null) home.showToast(text);
    }

    /** A setting changed from a computer while the home screen shows: drawn again now, as coming back would. UI thread. */
    static void refreshIfFront() {
        HomeActivity a = front;
        if (a == null || a.prefsVersion == Prefs.version) return;
        a.prefsVersion = Prefs.version;
        HomeData.get(a).settingsChanged();
        a.recreate();
    }

    /** Claude just did something from a computer: the dynamic dot shows it. UI thread. */
    static void claudeIfFront() {
        HomeActivity a = front;
        if (a != null && a.home != null) a.home.claudeChanged();
    }

    /** A notice in the pill when the home screen is in front; false when another app is. UI thread. */
    /** A computer's settings change, with OK as Undo for a few seconds (HomeView.offerUndo). */
    static void undoIfFront(String done, Runnable back) {
        HomeActivity a = front;
        if (a != null && a.home != null) a.home.offerUndo(done, back);
    }

    static boolean toastIfFront(String text) {
        HomeActivity a = front;
        if (a == null || a.home == null) return false;
        a.home.showToast(text);
        return true;
    }

    @Override protected void onResume() {
        super.onResume();
        if (Performance.changedSinceStart()) {
            // Settings > System > Performance changed: the drawing it picks (Ui.LEGACY) is set when :home starts, so it
            // starts again; Android brings the home screen straight back (not a crash: the watchdog doesn't count it).
            AppLog.w("performance: setting changed, starting the home screen again");
            android.os.Process.killProcess(android.os.Process.myPid());
            return;
        }
        Performance.measure(this, Ui.SMALL_MEMORY);
        if (home != null && home.getParent() instanceof View) {   // the language may have changed in Settings
            Rtl.mirror((View) home.getParent());
            wallpaperVideo.setScaleX(Rtl.on ? -1 : 1);
            trailer.setScaleX(Rtl.on ? -1 : 1);
        }
        resumed = true;
        front = this;
        // TCL's Android 11 records the home activity as translucent (occludesParent=false) whatever its theme says:
        // Android then keeps the app just left visible, and home tasks are layered under all others, so that app stays
        // on screen over ours. Opaque again on every resume (setTranslucent is public from Android 11).
        if (RemoteKeys.TCL && Build.VERSION.SDK_INT >= 30) setTranslucent(false);
        if (prefsVersion != Prefs.version) {
            prefsVersion = Prefs.version;
            HomeData.get(this).settingsChanged();
            recreate();   // a new language or city: draw everything again
            return;
        }
        if (home != null) home.resume();
        // Continue on any TV: :keys asks the other TVs what they're playing (it waits 10 s between rounds).
        sendBroadcast(new Intent(Handoff.ASK).setPackage(HomeMode.PKG));
        Updates.tellOnce(this);   // an update the week's check got ready: said once
    }

    /** The home already redrew itself for a new profile (HomeView.applyProfile): no recreate for that change. */
    void profileApplied() {
        prefsVersion = Prefs.version;
    }

    @Override protected void onPause() {
        resumed = false;
        if (front == this) front = null;
        AccessorySheet.close();
        aerialRequest.hide();
        if (wallpaperVideo != null) wallpaperVideo.hide();
        if (home != null) home.pause();
        if (trailer != null) trailer.release();
        super.onPause();
    }

    /**
     * Home button pressed on the home screen: back to the entry state (focus on the first app, sheet closed). Pressed
     * twice within DOUBLE_HOME_MS: Recent Apps.
     */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        AccessorySheet.close();
        if (home == null) return;
        if (intent.getBooleanExtra(EXTRA_ALL_APPS, false)) {
            home.showAllApps();
            return;
        }
        if (intent.getBooleanExtra(EXTRA_WELLY, false)) {
            home.listenWelly();
            return;
        }
        if (intent.getBooleanExtra(EXTRA_WELLY_TAB, false)) {
            home.showWelly();
            return;
        }
        if (intent.getBooleanExtra(EXTRA_TIMES_UP, false)) {
            home.timesUp();
            return;
        }
        if (intent.hasExtra(EXTRA_UNLOCK)) {
            home.askUnlock(intent.getStringExtra(EXTRA_UNLOCK), intent.getStringExtra(EXTRA_UNLOCK_URI));
            return;
        }
        if (intent.getBooleanExtra(EXTRA_LOCK, false)) {
            home.showLock();
            return;
        }
        if (intent.getBooleanExtra(EXTRA_PLAY_HERE, false)) {
            home.playHere();
            return;
        }
        if (intent.getBooleanExtra(EXTRA_RECENTS, false)) {
            lastHome = 0;
            home.showRecents();
            return;
        }
        long now = SystemClock.uptimeMillis();
        boolean twice = lastHome != 0 && now - lastHome < DOUBLE_HOME_MS;
        lastHome = twice ? 0 : now;
        if (twice) home.showRecents();
        else home.reset(true);
    }

    @Override protected void onDestroy() {
        if (home != null) {
            home.removeCallbacks(powerOnLive);
            home.destroy();
        }
        if (wallpaperVideo != null) wallpaperVideo.release();
        if (trailer != null) trailer.release();
        if (aerialCache != null) aerialCache.close();
        super.onDestroy();
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_COMPLETE) Recs.get(this).trim();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        keyPressed = true;
        if (RemoteKeys.onKey(this, event)) return true;
        event = Rtl.key(event);
        if (home != null && home.volumeKey(event)) return true;
        if (home != null && home.onKey(event)) return true;
        return super.dispatchKeyEvent(event);
    }

}
