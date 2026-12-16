package dev.mahit.tv;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Kids mode: the remote's lock file (allowed apps after "!kids") and which watched titles become posters. */
public final class KidsTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static void ageLimit() {
        // The Top Shelf and the screensaver keep to a child's age limit.
        Recs.Pick r = new Recs.Pick(), pg = new Recs.Pick(), none = new Recs.Pick(), tube = new Recs.Pick();
        r.kind = pg.kind = none.kind = "movie";
        tube.kind = "youtube";
        r.cert = "R";
        pg.cert = "PG";
        none.cert = null;
        tube.cert = null;
        check(Kids.sees(r, false, false) && Kids.sees(none, false, false), "everyone else sees all");
        check(!Kids.sees(r, true, false) && Kids.sees(pg, true, false), "a child: PG, not R");
        check(!Kids.sees(pg, true, true), "Youngest Kids: not PG");
        check(!Kids.sees(none, true, false) && !Kids.sees(tube, true, false), "no rating stays out");
    }

    public static void main(String[] args) {
        ageLimit();
        String[] plain = {"com.netflix.ninja"}, kids = {"!kids", "com.google.android.youtube.tvkids"};
        check(AppLock.lockedIn(plain, "com.netflix.ninja", "dev.mahit.tv"), "App Lock: a listed app is locked");
        check(!AppLock.lockedIn(plain, "com.disney", "dev.mahit.tv"), "App Lock: others open");
        check(!AppLock.lockedIn(kids, "com.google.android.youtube.tvkids", "dev.mahit.tv"), "Kids: an allowed app opens");
        check(AppLock.lockedIn(kids, "com.netflix.ninja", "dev.mahit.tv"), "Kids: any other app is locked");
        check(!AppLock.lockedIn(kids, "dev.mahit.tv", "dev.mahit.tv"), "Kids: Welly itself never is");
        String[] limited = {"!kids 90", "com.google.android.youtube.tvkids"};
        check(AppLock.limitIn(limited) == 90, "Daily Limit: read from the first line");
        check(AppLock.limitIn(kids) == 0 && AppLock.limitIn(plain) == 0, "Daily Limit: none without a number");
        check(AppLock.limitIn(new String[]{"!kids x"}) == 0, "Daily Limit: a bad number is none");
        check(!AppLock.lockedIn(limited, "com.google.android.youtube.tvkids", "dev.mahit.tv")
                && AppLock.lockedIn(limited, "com.netflix.ninja", "dev.mahit.tv"), "Daily Limit: still Kids mode");
        check(AppLock.lockedIn(new String[] {"!kids"}, "com.android.tv.settings", "dev.mahit.tv"), "Kids: nothing allowed, all locked");

        Set<String> allowed = new HashSet<>(Arrays.asList("com.disney.disneyplus"));
        WatchLog.Entry e = new WatchLog.Entry();
        e.title = "Bluey";
        e.pkg = "com.disney.disneyplus";
        check(Kids.poster(e, allowed), "a show in an allowed app is a poster");
        e.hidden = true;
        check(!Kids.poster(e, allowed), "a hidden one isn't");
        e.hidden = false;
        e.pkg = "com.netflix.ninja";
        check(!Kids.poster(e, allowed), "nor one from an app that isn't allowed");
        e.pkg = "com.disney.disneyplus";
        e.title = " ";
        check(!Kids.poster(e, allowed), "nor one without a name");
        for (String r : new String[] {"G", "PG", " pg "}) check(Kids.fits("movie", r, false), "a film rated " + r);
        for (String r : new String[] {"PG-13", "R", "NC-17", "NR", "", null, "TV-G"}) check(!Kids.fits("movie", r, false), "not a film rated " + r);
        for (String r : new String[] {"TV-Y", "TV-Y7", "TV-G", "TV-PG"}) check(Kids.fits("tv", r, false), "a show rated " + r);
        for (String r : new String[] {"TV-14", "TV-MA", "", null, "PG"}) check(!Kids.fits("tv", r, false), "not a show rated " + r);
        check(Kids.fits("movie", "G", true) && !Kids.fits("movie", "PG", true) && Kids.fits("tv", "TV-Y", true) && !Kids.fits("tv", "TV-PG", true), "little ones");
        System.out.println("KidsTest: " + checks + " checks passed");
    }
}
