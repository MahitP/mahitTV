package dev.mahit.tv;

import java.util.Arrays;
import java.util.Collections;

/** What's sent to a brain: no names and no addresses, and everything back in place afterwards. */
public final class WellyVeilTest {
    private static int checks;

    private static void same(String want, String got, String message) {
        checks++;
        if (!want.equals(got)) throw new AssertionError(message + ": \"" + got + "\", not \"" + want + "\"");
    }

    public static void main(String[] a) {
        WellyVeil v = new WellyVeil("Max", Arrays.asList("Max", "Ana Lu", "Zoë", "Ana"));
        same("a film for {name} and {p2}", v.hide("a film for Max and Ana Lu"), "names go out as marks, the longer one whole");
        same("{p3}, {p4}'s list", v.hide("Zoë, Ana's list"), "accents and a possessive");
        same("Maximum Anaconda", v.hide("Maximum Anaconda"), "a name inside a word isn't a name");
        same("Mad {name}", v.hide("Mad Max"), "a title with the name in it");
        same("Mad Max", v.show("Mad {name}"), "comes back whole");
        same("{\"profiles\":\"Max, Ana\"}", v.show("{\"profiles\":\"{name}, {p4}\"}"), "in a tool's arguments too");
        same("The TV is at {ip1}, the other at {ip2}; {ip1}", v.hide("The TV is at 10.0.0.5, the other at 10.0.0.9; 10.0.0.5"), "addresses");
        same("It's 10.0.0.5.", v.show("It's {ip1}."), "the TV can still say its own address");
        same("Android 14.0.1 and 1.2.3.4.5", v.hide("Android 14.0.1 and 1.2.3.4.5"), "a version isn't an address");
        same("Hi Max!", v.show("Hi { Name }!"), "a mark written a bit differently");
        same("Hi, there", v.show("Hi {p9}, there"), "a mark nobody has is left out");
        same("$1 \\ Max", new WellyVeil("Max", Collections.<String>emptyList()).show("$1 \\ {name}"), "no regex surprises");
        same("Guest?", new WellyVeil("", null).hide("Guest?"), "no name, nothing hidden");
        same(v.hide("Max"), v.hide(v.hide("Max")), "hiding twice is hiding once");
        System.out.println("WellyVeilTest: " + checks + " checks passed");
    }
}
