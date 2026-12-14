package dev.mahit.tv;

/** The command that lets Welly run in the background on TCL: this firmware knows only one of the op's two names. */
public final class TclAppBootTest {
    public static void main(String[] args) {
        String c = TclAppBoot.allow("dev.mahit.tv");
        if (!c.equals("appops set dev.mahit.tv AUTO_START allow || appops set dev.mahit.tv APP_AUTO_START allow")) {
            throw new AssertionError(c);
        }
        for (String word : new String[] {"wifi", "pm ", "settings ", "cmd "}) {
            if (c.contains(word)) throw new AssertionError("only the app-op: " + word);
        }
        System.out.println("TclAppBootTest: 2 checks passed");
    }
}
