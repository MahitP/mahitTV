package dev.mahit.tv;

import java.util.List;

/** Move to another TV: the move_to setting (only private addresses with a Phone Remote secret) and which TV was meant. */
public final class MoveTvTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        String hex = "0123456789abcdef0123456789abcdef";
        List<MoveTv.Target> all = MoveTv.targets(" Bedroom TV=http://192.168.1.51:7070/" + hex + "/; Kitchen = http://10.0.0.7:7070/" + hex
                + "; Cloud=http://8.8.8.8:7070/" + hex + "; Bad=http://192.168.1.9:7070/short; =http://192.168.1.2/" + hex
                + "; Named=http://tv.local:7070/" + hex + "; Odd=http://172.32.0.1:7070/" + hex);
        check(all.size() == 2, "only private IPv4 numbers with a 32-hex secret and a name");
        check(all.get(0).name.equals("Bedroom TV") && all.get(0).host.equals("192.168.1.51") && all.get(0).secret.equals(hex), "parsed");
        check(MoveTv.targets(null).isEmpty() && MoveTv.targets("").isEmpty(), "none set");
        check(MoveTv.privateIp("172.16.0.1") && MoveTv.privateIp("172.31.255.255") && !MoveTv.privateIp("172.32.0.1")
                && !MoveTv.privateIp("192.169.0.1") && !MoveTv.privateIp("10.0.0.256"), "private ranges");

        check(MoveTv.pick(all, "the bedroom") == all.get(0) && MoveTv.pick(all, "kitchen") == all.get(1), "pick by part of the name");
        check(MoveTv.pick(all, "") == null && MoveTv.pick(all, "garage") == null, "two TVs and none said: ask");
        check(MoveTv.pick(all.subList(1, 2), null) == all.get(1), "one TV: that one");
        System.out.println("MoveTvTest: " + checks + " checks passed");
    }
}
