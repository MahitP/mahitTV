package dev.mahit.tv;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * App Lock (docs/notes/DESIGN-PASSCODE.md): apps of a profile that ask for a passcode before they open from Welly (the Dock, All
 * Apps, Control Center, Welly, Recent Apps, the screensaver, the remote's app buttons). Each profile keeps its own
 * list and how they unlock: with the profile's passcode, or with one App Passcode for all of them, which the profile's
 * passcode resets when it's forgotten. AppLockView asks; HomeApps.open checks (needs) and lets one opening through after
 * the right code (pass). The remote's buttons run in `:keys`, so the current profile's list is also kept in a file there
 * (locked-apps.txt; no SharedPreferences across processes).
 *
 * Kids mode (a `kids` profile) turns it around: every app is locked but the ones a manager allowed (`kidsApps`), and so
 * are Welly's Settings; the manager's passcode opens them. The file then starts with KIDS_LINE and lists the allowed.
 */
final class AppLock {
    private AppLock() {}

    static final String WITH_PROFILE = "profile", WITH_APP = "app";
    private static final String FILE = "locked-apps.txt", KIDS_LINE = "!kids";
    /** What a kids profile's lock calls Welly's own Settings (not an app's package). */
    static final String SETTINGS_KEY = "dev.mahit.tv.settings";
    /** How long a right code lets its app through (the opening that asked for it). */
    private static final long PASS_MS = 8_000;

    /** Who asks for the code: the home screen while it's in front (AppLockView), else it's brought forward to ask. */
    interface Gate {
        /** Asks for `it`'s code over the home screen, and opens it when it's right. False: can't ask now. */
        boolean ask(HomeApps.Item it);
    }

    static Gate gate;
    private static String passPkg;
    private static long passUntil;

    private static SharedPreferences prefs(Context c) {
        return ProfileManager.prefs(c);
    }

    /** The current profile's locked apps (none for Guest; for a kids profile, see allowedApps). */
    static Set<String> lockedApps(Context c) {
        if (ProfileManager.current(c).guest()) return Collections.emptySet();
        return new HashSet<>(prefs(c).getStringSet("lockedApps", Collections.emptySet()));
    }

    /** The current profile is in Kids mode. */
    static boolean kids(Context c) {
        return ProfileManager.current(c).kids();
    }

    /** A kids profile's Daily Limit in minutes (Settings > Profiles > Screen Time; 0 is none). */
    static int dailyLimit(Context c) {
        return kids(c) ? prefs(c).getInt("kidsLimit", 0) : 0;
    }

    static void setDailyLimit(Context c, int minutes) {
        prefs(c).edit().putInt("kidsLimit", minutes).apply();
        profileChanged(c);
    }

    /** A kids profile's allowed apps (Settings > Profiles > Allowed Apps). */
    static Set<String> allowedApps(Context c) {
        return new HashSet<>(prefs(c).getStringSet("kidsApps", Collections.emptySet()));
    }

    static boolean locked(Context c, String pkg) {
        if (pkg == null) return false;
        if (kids(c)) return !pkg.equals(c.getPackageName()) && !allowedApps(c).contains(pkg);
        return lockedApps(c).contains(pkg);
    }

    /** Kids mode: `pkg` shows in the Dock and All Apps (allowed, or nothing to ask for). Else always. */
    static boolean shown(Context c, String pkg) {
        return !kids(c) || !hasCode(c) || !locked(c, pkg);
    }

    static void setLocked(Context c, String pkg, boolean on) {
        if (kids(c)) {
            Set<String> allowed = allowedApps(c);
            if (on ? !allowed.remove(pkg) : !allowed.add(pkg)) return;
            prefs(c).edit().putStringSet("kidsApps", allowed).apply();
            writeFile(c, allowed);
            return;
        }
        Set<String> apps = lockedApps(c);
        if (on ? !apps.add(pkg) : !apps.remove(pkg)) return;
        prefs(c).edit().putStringSet("lockedApps", apps).apply();
        writeFile(c, apps);
    }

    /** Whose passcode opens the locks: the profile's own, or in Kids mode the manager's. */
    private static ProfileManager.Profile owner(Context c) {
        return kids(c) ? ProfileManager.manager(c) : ProfileManager.current(c);
    }

    /** "profile" (the profile's passcode) or "app" (the App Passcode). */
    static String with(Context c) {
        if (kids(c)) return WITH_PROFILE;   // the manager's passcode
        String v = prefs(c).getString("lockWith", "");
        if (!v.isEmpty()) return v;
        return ProfileManager.needsPin(c, ProfileManager.current(c)) ? WITH_PROFILE : WITH_APP;
    }

    static void setWith(Context c, String v) {
        prefs(c).edit().putString("lockWith", v).apply();
    }

    static boolean usesProfile(Context c) {
        return WITH_PROFILE.equals(with(c));
    }

    static boolean hasAppCode(Context c) {
        return !prefs(c).getString("appCodeHash", "").isEmpty();
    }

    /** The one App Passcode for all the locked apps (a remote passcode). */
    static void setAppCode(Context c, String code) {
        String salt = ProfileManager.newSalt();
        prefs(c).edit().putString("appCodeSalt", salt).putString("appCodeHash", ProfileManager.sha256(salt + code))
                .putInt("appCodeLength", code.length()).apply();
    }

    private static String waitKey(Context c) {
        return "app-lock:" + ProfileManager.current(c).id;
    }

    /** A code that unlocks the locked apps: the profile's or the App Passcode, with the same wait after five wrong. */
    static boolean check(Context c, String code) {
        ProfileManager.Profile me = owner(c);
        if (usesProfile(c)) return ProfileManager.checkPin(c, me, code);
        if (!hasAppCode(c)) return true;
        SharedPreferences sp = prefs(c);
        boolean right = ProfileManager.sha256(sp.getString("appCodeSalt", "") + code).equals(sp.getString("appCodeHash", ""));
        return ProfileManager.checkHash(waitKey(c), right);
    }

    /** Milliseconds before another try (0: now). */
    static long waitLeft(Context c) {
        return usesProfile(c) ? ProfileManager.waitLeft(owner(c)) : ProfileManager.waitLeft(waitKey(c));
    }

    /** The code that unlocks them is typed with the arrows (else it's an older four-digit PIN). */
    static boolean remoteCode(Context c) {
        return !usesProfile(c) || ProfileManager.remotePin(c, owner(c));
    }

    static int codeLength(Context c) {
        if (usesProfile(c)) return ProfileManager.pinLength(c, owner(c));
        return prefs(c).getInt("appCodeLength", PasscodePad.REMOTE_LENGTH);
    }

    /** There's a code to ask for at all: the profile's, or a set App Passcode. */
    static boolean hasCode(Context c) {
        return usesProfile(c) ? ProfileManager.needsPin(c, owner(c)) : hasAppCode(c);
    }

    /**
     * Who can reset a forgotten code: for the App Passcode, this profile (with its passcode); for the profile's own,
     * the manager. Null: nobody can (it isn't offered).
     */
    static ProfileManager.Profile recoverer(Context c) {
        ProfileManager.Profile me = ProfileManager.current(c), manager = ProfileManager.manager(c);
        if (!usesProfile(c) && ProfileManager.needsPin(c, me)) return me;
        if (manager != null && !manager.id.equals(me.id) && ProfileManager.needsPin(c, manager)) return manager;
        return null;
    }

    // MARK: - Opening

    /** `it` asks for its code before it opens (and no right code just let it through). */
    static boolean needs(Context c, HomeApps.Item it) {
        String key = key(c, it);
        if (key == null || !locked(c, key) || !hasCode(c)) return false;
        if (key.equals(passPkg) && SystemClock.uptimeMillis() < passUntil) {
            passPkg = null;   // one opening
            return false;
        }
        return true;
    }

    /** What the lock goes by: an app's package; in Kids mode also Welly's and the TV's settings. Null: never locked. */
    static String key(Context c, HomeApps.Item it) {
        if (it == null) return null;
        if (it.kind == HomeApps.APP) return it.pkg;
        if (it.kind == HomeApps.SETTINGS && kids(c)) return SETTINGS_KEY;
        if (it.kind == HomeApps.ANDROID_SETTINGS && kids(c)) return "com.android.tv.settings";
        return null;
    }

    /** The right code: `pkg`'s next opening goes through. */
    static void pass(String pkg) {
        passPkg = pkg;
        passUntil = SystemClock.uptimeMillis() + PASS_MS;
    }

    /** Asks for the code (the home screen in front asks itself; elsewhere it comes forward to ask). */
    static boolean ask(Context c, HomeApps.Item it) {
        Gate g = gate;
        if (g != null && g.ask(it)) return true;
        try {
            c.startActivity(new Intent(c, HomeActivity.class).putExtra(HomeActivity.EXTRA_UNLOCK, key(c, it))
                    .putExtra(HomeActivity.EXTRA_UNLOCK_URI, it.uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (RuntimeException e) {
            AppLog.w("app lock: couldn't ask: " + e.getMessage());
            return false;
        }
    }

    // MARK: - The remote's buttons (:keys)

    /** Another profile is in: its list for the remote's buttons. */
    static void profileChanged(Context c) {
        writeFile(c, kids(c) ? allowedApps(c) : lockedApps(c));
    }

    /** `apps`: the locked ones, or in Kids mode the allowed ones. */
    private static void writeFile(Context c, Set<String> apps) {
        boolean kids = kids(c) && hasCode(c);
        if (!hasCode(c)) apps = Collections.emptySet();   // nothing to ask for: the buttons open them
        File f = new File(c.getFilesDir(), FILE), tmp = new File(c.getFilesDir(), FILE + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            String head = kids ? KIDS_LINE + (dailyLimit(c) > 0 ? " " + dailyLimit(c) : "") + "\n" : "";
            out.write((head + String.join("\n", apps)).getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            AppLog.w("app lock: " + e.getMessage());
            return;
        }
        //noinspection ResultOfMethodCallIgnored
        tmp.renameTo(f);
    }

    /** For `:keys`: `pkg` is locked in the current profile (the file the home screen keeps). */
    static boolean lockedOnFile(Context c, String pkg) {
        File f = new File(c.getFilesDir(), FILE);
        if (pkg == null || !f.isFile() || f.length() == 0 || f.length() > 64_000) return false;
        try {
            String[] lines = new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).split("\n");
            return lockedIn(lines, pkg, c.getPackageName());
        } catch (Exception ignored) {
        }
        return false;
    }

    /** For `:keys`: the kids profile's Daily Limit in minutes ("!kids 90"), 0 when none or not in Kids mode. */
    static int limitOnFile(Context c) {
        File f = new File(c.getFilesDir(), FILE);
        if (!f.isFile() || f.length() == 0 || f.length() > 64_000) return 0;
        try {
            return limitIn(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).split("\n"));
        } catch (Exception ignored) {
        }
        return 0;
    }

    static int limitIn(String[] lines) {
        String first = lines.length > 0 ? lines[0].trim() : "";
        if (!first.startsWith(KIDS_LINE + " ")) return 0;
        try {
            return Math.max(0, Integer.parseInt(first.substring(KIDS_LINE.length() + 1).trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** The file's lines: the locked apps, or after KIDS_LINE the allowed ones (all others locked but Welly). */
    static boolean lockedIn(String[] lines, String pkg, String self) {
        boolean kids = lines.length > 0 && (lines[0].trim().equals(KIDS_LINE) || lines[0].trim().startsWith(KIDS_LINE + " "));
        for (String line : lines) if (line.trim().equals(pkg)) return !kids;
        return kids && !pkg.equals(self);
    }
}
