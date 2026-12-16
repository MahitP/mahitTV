package dev.mahit.tv;

/** A spring that jumps (Reduce Motion, or a long gap between frames) must say so once, or its layer is never redrawn. */
public class SpringTest {
    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        Spring s = new Spring(Spring.TAB_SWAP, 0);
        check(!s.step(0.016f), "at rest: nothing moved");

        Spring.instant = true;
        s.target = 1;
        check(s.step(0.016f) && s.value == 1, "Reduce Motion: the jump is reported");
        check(!s.step(0.016f), "Reduce Motion: only once");
        Spring.instant = false;

        s.target = 0;
        check(s.step(1f) && s.value == 0, "a long gap: the jump is reported");
        check(!s.step(0.016f), "a long gap: only once");

        s.target = 1;
        int frames = 0;
        while (s.step(1 / 60f)) frames++;
        check(frames > 5 && frames < 120 && s.value == 1, "it glides and comes to rest: " + frames);
        System.out.println("SpringTest passed");
    }
}
