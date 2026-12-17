package dev.mahit.tv;

import java.util.Arrays;
import java.util.List;

/** Move to another TV: private addresses, and which of the home's TVs was meant. */
public final class MoveTvTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        check(MoveTv.privateIp("172.16.0.1") && MoveTv.privateIp("172.31.255.255") && !MoveTv.privateIp("172.32.0.1")
                && !MoveTv.privateIp("192.169.0.1") && !MoveTv.privateIp("10.0.0.256"), "private ranges");

        TvHome.Member bedroom = new TvHome.Member("0123456789abcdef", "Bedroom TV", "192.168.1.51", 7084, false, 0);
        TvHome.Member kitchen = new TvHome.Member("fedcba9876543210", "Kitchen", "10.0.0.7", 7084, true, 0);
        List<TvHome.Member> all = Arrays.asList(bedroom, kitchen);
        check(MoveTv.pick(all, "the bedroom") == bedroom && MoveTv.pick(all, "kitchen") == kitchen, "pick by part of the name");
        check(MoveTv.pick(all, " The Bedroom TV ") == bedroom, "the whole name, any case");
        check(MoveTv.pick(all, "") == null && MoveTv.pick(all, null) == null && MoveTv.pick(all, "garage") == null, "two TVs and none said: ask");
        check(MoveTv.pick(all.subList(1, 2), null) == kitchen, "one TV: that one");
        check(MoveTv.pick(Arrays.<TvHome.Member>asList(), "bedroom") == null, "no TVs");
        System.out.println("MoveTvTest: " + checks + " checks passed");
    }
}
