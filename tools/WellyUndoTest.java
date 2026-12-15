package dev.mahit.tv;

import java.util.List;

/** WellyUndo: one request is one Undo, an hour at most, and never another profile's. Run by tools/check.sh. */
public final class WellyUndoTest {
    private static int checks;

    private static void check(String what, boolean ok) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    private static String names(List<WellyUndo.Step> l) {
        StringBuilder b = new StringBuilder();
        for (WellyUndo.Step s : l) b.append(s.tool).append(' ');
        return b.toString().trim();
    }

    public static void main(String[] a) {
        WellyUndo u = new WellyUndo();
        WellyUndo.Back back = () -> {};
        u.begin();
        u.add("a", "volume", "volume down", 1000, back);
        u.begin();
        u.add("a", "lights", "lights off", 2000, back);
        u.add("a", "brightness", "darker", 2100, back);
        u.add("a", "launch_app", "opened an app", 2200, null);
        u.begin();
        u.add("b", "volume", "volume up", 3000, back);

        check("newest first", names(u.did("a", 3000)).equals("launch_app brightness lights volume"));
        check("only their own", names(u.did("b", 3000)).equals("volume"));
        check("nothing for someone new", u.did("c", 3000).isEmpty() && u.takeLast("c", 3000).isEmpty());
        check("one request, last step first", names(u.takeLast("a", 3000)).equals("brightness lights"));
        check("then the one before", names(u.takeLast("a", 3000)).equals("volume"));
        check("then nothing", u.takeLast("a", 3000).isEmpty());
        check("the other's is still there", names(u.takeLast("b", 3000)).equals("volume"));
        check("what can't be put back is still told", names(u.did("a", 3000)).equals("launch_app"));
        u.add("a", "volume", "", 4000, back);
        check("gone after an hour", u.takeLast("a", 4001 + WellyUndo.KEEP_MS).isEmpty() && u.did("a", 4001 + WellyUndo.KEEP_MS).isEmpty());
        System.out.println("WellyUndoTest: " + checks + " checks passed");
    }
}
