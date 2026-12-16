package dev.mahit.tv;

import java.util.ArrayList;
import java.util.List;

/** Who uses the TV (People): added, renamed, changed and removed, never without a manager. Run by tools/check.sh. */
public final class PeopleTest {
    private static int checks;

    private static void ok(boolean right, String what) {
        checks++;
        if (!right) throw new AssertionError(what);
    }

    public static void main(String[] a) {
        List<String[]> l = new ArrayList<>();
        l.add(new String[] {"me", "Me", "manager"});
        l.add(new String[] {"guest", "Guest", "guest"});
        ok(People.add(l, "p1", "  Alex \n Kim ", "standard") && l.get(2)[1].equals("Alex Kim"), "a name is one line");
        ok(!People.add(l, "p2", "  ", "kids"), "no empty name");
        ok(!People.add(l, "p1", "Sam", "kids"), "no id twice");
        ok(!People.add(l, "p3", "Guest", "guest"), "one Guest");
        ok(People.add(l, "p2", "Sam", "kids"), "a child");
        ok(!People.remove(l, "me") && !People.setRole(l, "me", "kids"), "the last manager stays one");
        ok(People.setRole(l, "p1", "manager") && People.setRole(l, "me", "standard"), "another manager, then it may change");
        ok(!People.remove(l, "p1"), "and now that one is the last");
        ok(!People.setRole(l, "guest", "manager") && !People.setRole(l, "p2", "guest"), "Guest stays Guest");
        ok(People.rename(l, "me", "Robin") && !People.rename(l, "none", "X"), "rename");
        ok(People.remove(l, "guest") && l.size() == 3, "Guest may go");
        List<String[]> back = People.read(People.write(l));
        ok(back != null && back.size() == 3 && back.get(0)[1].equals("Robin") && back.get(2)[2].equals("kids"), "kept and read");
        ok(People.read("") == null && People.read("nonsense") == null && People.read("[]") == null, "nothing saved: the build's");
        ok(People.read("[{\"id\":\"a\",\"name\":\"A\",\"role\":\"kids\"}]") == null, "no manager: the build's");
        ok(People.read("[{\"id\":\"../x\",\"name\":\"A\",\"role\":\"manager\"}]") == null, "an id is never a path");
        while (l.size() < People.MAX) People.add(l, "x" + l.size(), "X", "standard");
        ok(!People.add(l, "more", "More", "standard"), "eight at most");
        ok(People.name("abcdefghijklmnopqrstuvwxyz").length() == People.MAX_NAME, "twenty letters");
        System.out.println("PeopleTest: " + checks + " checks passed");
    }
}
