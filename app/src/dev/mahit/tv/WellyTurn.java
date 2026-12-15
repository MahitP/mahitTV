package dev.mahit.tv;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * One request to Welly, however many steps and brains it takes: what's done, so a step never runs twice (a second brain
 * takes over where the first stopped), when its time is up, and whether it was stopped or someone else is in. Pure Java,
 * for tools/WellyTurnTest.java.
 */
final class WellyTurn {
    static final long TIME_MS = 30_000;

    final String who;
    private final long until;
    private volatile boolean stopped;
    private final Map<String, String> results = new HashMap<>();
    final List<String> done = new ArrayList<>();
    final List<String> failed = new ArrayList<>();

    WellyTurn(String who, long now) {
        this.who = who;
        until = now + TIME_MS;
    }

    void stop() {
        stopped = true;
    }

    /** The next step may run: not stopped, and the same person is still in. */
    boolean goes(String current) {
        return !stopped && who.equals(current);
    }

    /** The time left, 0 when it's up. */
    long left(long now) {
        return Math.max(0, until - now);
    }

    static String step(String tool, Map<String, String> args) {
        return tool + " " + new TreeMap<>(args);
    }

    /** What this very step answered when it ran before in this request; null: it hasn't. */
    String before(String step) {
        return results.get(step);
    }

    /** A step ran. One that changed something is remembered, so it isn't done again. */
    void ran(String step, boolean acted, boolean wrong, String answer) {
        if (wrong) {
            if (!failed.contains(step)) failed.add(step);
        } else {
            failed.remove(step);   // a second try worked
            if (acted) {
                results.put(step, answer);
                done.add(step);
            }
        }
    }

    /** For the next brain: what the last one got done. "" when nothing. */
    String note() {
        if (done.isEmpty()) return "";
        StringBuilder s = new StringBuilder("Already done for this request, so don't do it again (carry on with what's missing, then answer for all of it): ");
        for (int i = 0; i < done.size(); i++) s.append(i == 0 ? "" : "; ").append(done.get(i));
        return s.append('.').toString();
    }
}
