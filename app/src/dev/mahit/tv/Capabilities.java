package dev.mahit.tv;

import android.content.Context;

import java.io.File;
import java.io.IOException;

/**
 * What this TV can do, and what an option needs from it. Every option that needs something names it (SettingsActivity's
 * `need`), and the settings show it unavailable, with `missing`'s reason, wherever this TV lacks it: a new option only
 * names its need. What can be read is read here; what can only be seen at work is proven by its feature (a file per
 * proof, as the main process proves and the :home settings read).
 */
final class Capabilities {
    private Capabilities() {}

    /** Drawing over other apps (SleepOverlay): Android TV has no screen to allow it, so it's allowed through ADB. */
    static final String OVERLAY = "overlay";

    /** Reading what apps play (NowPlaying): Android hands media sessions only to an allowed notification listener. */
    static final String LISTENER = "listener";

    /** An option's needs. */
    static final String NEED_ADB = "adb", NEED_REMOTE_BUTTONS = "remote-buttons", NEED_OVERLAY = OVERLAY,
            NEED_LIVE_TV = "live-tv", NEED_LISTENER = LISTENER, NEED_SWITCH = "switch", NEED_PHONE_REMOTE = "phone-remote",
            NEED_KEY_SERVICE = "key-service", NEED_OTHER_TVS = "other-tvs";

    /** null where this TV has what `need` names; else why not, and what would change it, for the person to read. */
    static String missing(Context c, String need) {
        switch (need) {
            case NEED_ADB:
                return adb(c) ? null : Ui.tr("Needs WellyTV mode: Settings › System › Home Screen.");
            case NEED_REMOTE_BUTTONS:
                return remoteButtons() ? null : Ui.tr("This TV’s remote has no app buttons that WellyTV knows.");
            case NEED_OVERLAY:
                return overlay(c) ? null : Ui.tr("This TV doesn’t let apps show over other apps: the time left shows on the home screen.");
            case NEED_LISTENER:
                return !adb(c) ? Ui.tr("Needs WellyTV mode: Settings › System › Home Screen.")
                        : refused(c, LISTENER) ? Ui.tr("This TV doesn’t let apps see what’s playing.") : null;
            case NEED_PHONE_REMOTE:   // PhoneRemote runs in the key service, which only Welly mode turns on
                return !adb(c) ? Ui.tr("Needs WellyTV mode: Settings › System › Home Screen.")
                        : !RemoteKeys.serviceWanted() ? Ui.tr("The phone remote needs WellyTV’s key service, which this TV doesn’t run.") : null;
            case NEED_KEY_SERVICE:   // Handoff runs in the key service too, which only Welly mode turns on (Chromecast, onn: none)
                switch (keyService(HomeMode.AMAZON, HomeMode.fireHome(c), HomeMode.fireServiceOn(c), adb(c), RemoteKeys.serviceWanted())) {
                    case 1: return Ui.tr("Needs WellyTV mode: Settings › System › Home Screen.");
                    case 2: return Ui.tr("Other TVs needs WellyTV’s key service, which this TV doesn’t run.");
                    default: return null;
                }
            case NEED_OTHER_TVS:   // what plays here comes from the apps' media sessions: Now Playing's listener
                String keys = missing(c, NEED_KEY_SERVICE);
                return keys != null ? keys : missing(c, NEED_LISTENER);
            case NEED_LIVE_TV:
                return HomeApps.liveTv(c) != null ? null : Ui.tr("This TV has no live TV (antenna or cable) to open.");
            case NEED_SWITCH:   // where the switch must not run; a TV already in Welly mode can still go back
                return HomeMode.phone(c) ? HomeMode.phoneText() : HomeMode.BRICKS && !adb(c) ? HomeMode.bricksText() : null;
            default:
                return null;
        }
    }

    /**
     * Whether the key service runs here: 0 yes, 1 not in WellyTV mode, 2 not run. Fire TV's runs whenever the person turned
     * it on in Accessibility (its takeover needs it), with or without ADB and remote buttons WellyTV knows.
     */
    static int keyService(boolean amazon, boolean fireMode, boolean fireServiceOn, boolean adb, boolean wanted) {
        if (amazon) return !fireMode ? 1 : fireServiceOn ? 0 : 2;
        return !adb ? 1 : wanted ? 0 : 2;
    }

    private static long stateStamp = Long.MIN_VALUE;
    private static boolean adbNow;

    /**
     * Keys and settings through the TV's own ADB: the switch has it allowed, so in Welly mode. Read again only when
     * the state file changes, as the settings ask on every frame.
     */
    static synchronized boolean adb(Context c) {
        File f = new File(c.getFilesDir(), "home-state.json");
        long stamp = f.lastModified() * 31 + f.length();
        if (stamp != stateStamp) {
            stateStamp = stamp;
            org.json.JSONObject s = HomeMode.state(c);
            adbNow = HomeMode.FREE.equals(s.optString("mode")) && !s.optBoolean("homeReverted")
                    && (!HomeMode.AMAZON || s.optBoolean("adbAuthorized"));   // Fire TV's mode needs no ADB, so it proves none
        }
        return adbNow;
    }

    /** The remote's app buttons, on the brands whose key codes RemoteKeys knows. */
    static boolean remoteButtons() {
        return RemoteKeys.supported();
    }

    /** Over other apps: allowed, or ADB can allow it and hasn't been refused on this TV. */
    static boolean overlay(Context c) {
        return android.provider.Settings.canDrawOverlays(c) || (adb(c) && !refused(c, OVERLAY));
    }

    private static File proof(Context c, String name, boolean works) {
        return new File(c.getFilesDir(), (works ? "can-" : "cannot-") + name);
    }

    /** Tried at work and failed: the option shows unavailable on this TV. */
    static boolean refused(Context c, String name) {
        return proof(c, name, false).exists();
    }

    /** Neither proven nor refused: checked again at work (Original sets back what the check depends on). */
    static void forget(Context c, String name) {
        //noinspection ResultOfMethodCallIgnored
        proof(c, name, true).delete();
        //noinspection ResultOfMethodCallIgnored
        proof(c, name, false).delete();
    }

    /** Records what a feature saw at work: it works, or it doesn't (and then its option shows unavailable). */
    static void prove(Context c, String name, boolean works) {
        try {
            //noinspection ResultOfMethodCallIgnored
            proof(c, name, !works).delete();
            if (proof(c, name, works).createNewFile()) AppLog.w("Capability " + name + ": " + (works ? "works" : "doesn't"));
        } catch (IOException e) {
            AppLog.w("Capability " + name + ": " + e.getMessage());
        }
    }
}
