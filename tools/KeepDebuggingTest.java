package dev.mahit.tv;

/** Keep Debugging On: when USB and Wireless debugging go back on, the back-off after refusals, and reopening 5555. */
public final class KeepDebuggingTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        long min = 60_000L, now = 1_800_000_000_000L;
        // gaps: 1, 2, 4 minutes ... capped at 6 hours
        check(KeepDebugging.Rules.gap(0) == min, "first gap 1 min");
        check(KeepDebugging.Rules.gap(2) == 4 * min, "third gap 4 min");
        check(KeepDebugging.Rules.gap(99) == 6 * 60 * min, "capped at 6 h");

        // Wireless debugging: left alone below Android 11, where never seen on, or while 5555 is open
        check(KeepDebugging.Rules.wifiToKeep(null, true, false) == null, "no wireless debugging below Android 11");
        check(KeepDebugging.Rules.wifiToKeep(false, false, false) == null, "never on here: leave it");
        check(KeepDebugging.Rules.wifiToKeep(false, true, true) == null, "5555 open: no need");
        check(Boolean.FALSE.equals(KeepDebugging.Rules.wifiToKeep(false, true, false)), "seen on, now off, 5555 closed");
        check(Boolean.TRUE.equals(KeepDebugging.Rules.wifiToKeep(true, false, false)), "on");

        long[] d = KeepDebugging.Rules.decide(false, null, 0, 0, now);
        check(d[0] == 1 && d[1] == 0, "USB off: back on, nothing for wireless");
        d = KeepDebugging.Rules.decide(true, true, now - min, 3, now);
        check(d[0] == 0 && d[1] == 0 && d[3] == 0, "wireless on: refusals forgotten");
        d = KeepDebugging.Rules.decide(true, false, 0, 0, now);
        check(d[1] == 1 && d[2] == now && d[3] == 0, "first write");
        d = KeepDebugging.Rules.decide(true, false, now - 30_000, 0, now);
        check(d[1] == 0 && d[2] == now - 30_000 && d[3] == 0, "refused once: wait a minute");
        d = KeepDebugging.Rules.decide(true, false, now - min, 0, now);
        check(d[1] == 1 && d[3] == 1, "after a minute: again, one refusal counted");
        d = KeepDebugging.Rules.decide(true, false, now - 3 * min, 2, now);
        check(d[1] == 0, "three refusals: wait 4 min");
        d = KeepDebugging.Rules.decide(true, false, now + min, 2, now);
        check(d[1] == 1, "clock went back: try again");

        // 5555: only where seen open, after 2 closed checks, 10 min apart, 3 tries at most
        check(!KeepDebugging.Rules.reopen5555(false, 5, 0, now, 0), "never seen open");
        check(!KeepDebugging.Rules.reopen5555(true, 1, 0, now, 0), "one closed check");
        check(KeepDebugging.Rules.reopen5555(true, 2, 0, now, 0), "two closed checks");
        check(!KeepDebugging.Rules.reopen5555(true, 2, now - 5 * min, now, 1), "5 min after a toggle");
        check(KeepDebugging.Rules.reopen5555(true, 2, now - 10 * min, now, 1), "10 min after a toggle");
        check(!KeepDebugging.Rules.reopen5555(true, 2, now - 60 * min, now, 3), "three tries: stop");
        System.out.println("KeepDebuggingTest: " + checks + " checks passed");
    }
}
