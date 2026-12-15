package dev.mahit.tv;

import java.util.HashMap;
import java.util.Map;

/** A request of several steps: none twice, stopped when the person stops it or someone else is in. */
public final class WellyTurnTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] a) {
        Map<String, String> off = new HashMap<>();
        off.put("room", "mine");
        off.put("on", "false");
        Map<String, String> same = new HashMap<>();
        same.put("on", "false");
        same.put("room", "mine");
        String lights = WellyTurn.step("lights", off), play = WellyTurn.step("open_title", new HashMap<String, String>());
        check(lights.equals(WellyTurn.step("lights", same)), "the same step whatever the order of what's asked");
        WellyTurn t = new WellyTurn("one", 1000);
        check(t.before(lights) == null && t.note().isEmpty(), "nothing done yet");
        t.ran(lights, true, false, "ok");
        check("ok".equals(t.before(lights)), "done: the answer again, not the step again");
        check(t.note().contains("lights") && t.note().contains("mine"), "the next brain is told");
        t.ran(play, true, true, "no app");
        check(t.before(play) == null && t.failed.size() == 1 && !t.note().contains("open_title"), "a failed step isn't done, and may be tried again");
        t.ran(play, true, true, "no app");
        check(t.failed.size() == 1, "failing twice is one failure");
        t.ran(play, true, false, "opened");
        check(t.failed.isEmpty() && t.done.size() == 2, "the second try worked");
        String weather = WellyTurn.step("weather", new HashMap<String, String>());
        t.ran(weather, false, false, "20");
        check(t.before(weather) == null && t.done.size() == 2, "looking something up can be done again");
        check(t.goes("one") && !t.goes("two"), "someone else is in: stop");
        check(t.left(1000) == WellyTurn.TIME_MS && t.left(1000 + WellyTurn.TIME_MS) == 0 && t.left(99_999_999) == 0, "30 seconds");
        t.stop();
        check(!t.goes("one"), "Back stops it");
        System.out.println("WellyTurnTest: " + checks + " checks passed");
    }
}
