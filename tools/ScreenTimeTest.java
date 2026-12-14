package dev.mahit.tv;

import java.util.Map;

/** Screen Time's tally: foreground time per app from resume (1) and pause (2) events. */
public final class ScreenTimeTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static long of(Map<String, Long> m, String pkg) {
        Long v = m.get(pkg);
        return v == null ? 0 : v;
    }

    public static void main(String[] args) {
        ScreenTime.Tally t = new ScreenTime.Tally(1000);
        t.event("yt", 1, 2000);
        t.event("yt", 2, 5000);
        t.event("nf", 1, 5000);
        t.event("nf", 2, 9000);
        t.event("yt", 1, 9000);
        t.event("yt", 2, 10000);
        Map<String, Long> m = t.totals(20000);
        check(of(m, "yt") == 4000, "two YouTube sessions add up: " + of(m, "yt"));
        check(of(m, "nf") == 4000, "Netflix once");

        ScreenTime.Tally open = new ScreenTime.Tally(1000);
        open.event("plex", 1, 3000);
        check(of(open.totals(8000), "plex") == 5000, "still in front counts to now");

        ScreenTime.Tally midnight = new ScreenTime.Tally(1000);
        midnight.event("tv", 2, 4000);
        check(of(midnight.totals(9000), "tv") == 3000, "in front at midnight counts from the start of the day");

        ScreenTime.Tally twice = new ScreenTime.Tally(1000);
        twice.event("a", 1, 2000);
        twice.event("a", 1, 3000);   // a second activity of the same app resumes
        twice.event("a", 2, 6000);
        twice.event("a", 2, 7000);   // its stray pause adds nothing
        check(of(twice.totals(9000), "a") == 4000, "nested resumes count once: " + of(twice.totals(9000), "a"));

        ScreenTime.Tally other = new ScreenTime.Tally(1000);
        other.event("x", 7, 2000);
        other.event(null, 1, 2000);
        check(other.totals(9000).isEmpty(), "other events and no package are ignored");

        System.out.println("ScreenTimeTest: " + checks + " checks passed");
    }
}
