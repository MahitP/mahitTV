package dev.mahit.tv;

import java.util.ArrayList;
import java.util.List;

/**
 * What Welly did for each profile in the last hour, and how to put it back: one request is one Undo, however many steps
 * it took. In memory only, and one profile never sees another's. Pure Java, for tools/WellyUndoTest.java.
 */
final class WellyUndo {
    static final long KEEP_MS = 3_600_000L;
    private static final int MAX = 60;

    interface Back {
        void run() throws Exception;
    }

    static final class Step {
        final String who, tool, what;
        final long at;
        final int turn;
        final Back back;   // null: it can't be put back (an app opened, a film started)

        Step(String who, String tool, String what, long at, int turn, Back back) {
            this.who = who;
            this.tool = tool;
            this.what = what;
            this.at = at;
            this.turn = turn;
            this.back = back;
        }
    }

    private final List<Step> steps = new ArrayList<>();
    private int turn;

    /** A new request: what follows is undone together. */
    synchronized void begin() {
        turn++;
    }

    synchronized void add(String who, String tool, String what, long now, Back back) {
        steps.add(new Step(who, tool, what, now, turn, back));
        old(now);
        while (steps.size() > MAX) steps.remove(0);
    }

    private void old(long now) {
        while (!steps.isEmpty() && now - steps.get(0).at > KEEP_MS) steps.remove(0);
    }

    /** This profile's last hour, newest first. */
    synchronized List<Step> did(String who, long now) {
        old(now);
        List<Step> out = new ArrayList<>();
        for (int i = steps.size() - 1; i >= 0; i--) if (steps.get(i).who.equals(who)) out.add(steps.get(i));
        return out;
    }

    /** Takes out the newest request of this profile's that can be put back, its last step first; empty when there's none. */
    synchronized List<Step> takeLast(String who, long now) {
        old(now);
        int last = -1;
        for (Step s : steps) if (s.who.equals(who) && s.back != null) last = s.turn;
        List<Step> out = new ArrayList<>();
        for (int i = steps.size() - 1; i >= 0; i--) {
            Step s = steps.get(i);
            if (s.turn == last && s.who.equals(who) && s.back != null) out.add(steps.remove(i));
        }
        return out;
    }
}
