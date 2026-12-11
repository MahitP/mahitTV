package io.freemytv;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

import java.util.List;

/**
 * Sees the remote's keys before any app does, so the app buttons work from inside Netflix, Disney and the rest. The
 * system waits for it on every key (up to half a second), so it runs in a process of its own and does next to nothing.
 * On Fire TV it also keeps mahitTV on screen (upstream #539): Amazon's launcher starts itself on every Home press, and
 * the home screen's task comes back over it.
 */
public class RemoteKeyService extends AccessibilityService {
    /** Its windows over other apps (the volume and the brightness, KeysOverlay) are made on the first key that needs them. */
    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        RemoteKeys.serviceStarted(this);
        KeepDebugging.start(this);   // Settings > System > Keep Debugging On: every 60 s while this process lives
        if (!HomeMode.AMAZON) return;
        // No remote button is ours on Fire TV: without the key filter the system never waits for this service on a key.
        if (!RemoteKeys.supported()) {
            try {
                AccessibilityServiceInfo info = getServiceInfo();
                if (info != null && (info.flags & AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS) != 0) {
                    info.flags &= ~AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
                    setServiceInfo(info);
                }
            } catch (RuntimeException e) {
                AppLog.w("key filter: " + e);
            }
        }
        // At a power-on Amazon's launcher can be up before this service, so its window change is never seen: bring the
        // home screen up once then. Connected later, it waits for the next Home press, never over what's playing.
        handler.postDelayed(() -> {
            if (SystemClock.elapsedRealtime() < BOOT_SETTLE && HomeMode.fireHome(this)) showHome();
        }, 3000);
    }

    private long lastHome;
    private static final long BOOT_SETTLE = 180_000;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override public void onDestroy() {
        RemoteKeys.serviceStopped();
        super.onDestroy();
    }

    @Override protected boolean onKeyEvent(KeyEvent event) {
        return RemoteKeys.onKey(this, event);
    }

    /** Which window is in front (only its package and class): the home screen shows the volume and brightness itself. */
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        RemoteKeys.windowChanged(event.getPackageName(), event.getClassName());
        if (!HomeMode.AMAZON) return;
        CharSequence pkg = event.getPackageName();
        if (pkg == null || !"com.amazon.tv.launcher".contentEquals(pkg)) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastHome < 1000) return;   // one Home press can report its window more than once
        if (!HomeMode.fireHome(this) || HomeMode.homeHeld(this)) return;
        lastHome = now;
        showHome();
    }

    /**
     * Brings mahitTV's home screen task back to the front. Fire OS holds a background app's activity starts for seconds
     * after Home, but moving a task the app owns isn't a start, so this is immediate. Nothing may escape: this process
     * has no watchdog, and a service that keeps crashing is one the system stops binding.
     */
    private void showHome() {
        try {
            ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            List<ActivityManager.AppTask> tasks = am == null ? null : am.getAppTasks();
            if (tasks != null) {
                for (ActivityManager.AppTask task : tasks) {
                    ActivityManager.RecentTaskInfo info = task.getTaskInfo();
                    if (info.id < 0) continue;   // one still being created
                    ComponentName top = info.topActivity != null ? info.topActivity : info.baseActivity;
                    // Only the home screen's task: Home never comes back to the settings.
                    if (top == null || !top.getClassName().endsWith("HomeActivity")) continue;
                    task.moveToFront();
                    AppLog.w("Home: task " + info.id + " back to the front");
                    return;
                }
            }
        } catch (RuntimeException e) {   // a task that went away meanwhile: start the home screen instead
            AppLog.w("Home: couldn't bring the home screen's task back: " + e);
        }
        try {
            startActivity(new Intent(this, FireHomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        } catch (RuntimeException e) {
            AppLog.w("Home: couldn't start the home screen: " + e);
        }
    }

    @Override public void onInterrupt() {}
}
