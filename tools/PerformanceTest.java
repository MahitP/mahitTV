package dev.mahit.tv;

/** The home screen's self-check: when it goes lite, when it measures again, what Settings overrides. */
public final class PerformanceTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        long now = 100L * Performance.WEEK;
        Performance.State fresh = Performance.State.parse("");
        check(fresh.setting.equals(Performance.AUTO) && !fresh.liteAt(now, false) && fresh.measureAt(now, false), "new: full, measuring");
        check(fresh.liteAt(now, true) && !fresh.measureAt(now, true), "small memory: lite as before, nothing to measure");

        Performance.State slow = Performance.State.parse("setting=auto\nlite=1\ntold=1\nat=" + (now - 86_400_000L));
        check(slow.liteAt(now, false) && !slow.measureAt(now, false) && slow.told, "measured slow yesterday: lite, no new measurement");
        check(!slow.liteAt(now + Performance.WEEK, false) && slow.measureAt(now + Performance.WEEK, false), "a week on: full again, measured anew");

        Performance.State full = Performance.State.parse("setting=full\nlite=1\nat=" + now);
        check(!full.liteAt(now, false) && !full.liteAt(now, true) && !full.measureAt(now, false), "Full: always full, never measured");
        Performance.State lite = Performance.State.parse("setting=lite");
        check(lite.liteAt(now, false) && !lite.measureAt(now, false), "Lite: always lite");
        check(Performance.State.parse("setting=turbo\nat=x").setting.equals(Performance.AUTO), "junk: automatic");
        check(Performance.State.parse(slow.text()).text().equals(slow.text()), "written as read");

        check(!Performance.slow(1200, 120) && Performance.slow(1200, 121) && !Performance.slow(0, 0), "more than 10 % slow frames");
        System.out.println("PerformanceTest: " + checks + " checks passed");
    }
}
