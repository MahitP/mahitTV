package dev.mahit.tv;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/** Seasons: which one a day is in, the order of preference, and whose turn it is. */
public final class SeasonsTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    /** Each rung as "season/genre". */
    private static String words(List<Seasons.Rung> ladder) {
        StringBuilder s = new StringBuilder();
        for (Seasons.Rung r : ladder) s.append(s.length() == 0 ? "" : " ").append(r.season).append('/').append(r.genre);
        return s.toString();
    }

    private static void days() {
        Set<String> all = Collections.emptySet(), off = Collections.singleton("christmas");
        check(Seasons.on(2026, 9, 30, all).equals("") && Seasons.on(2026, 10, 1, all).equals("halloween")
                && Seasons.on(2026, 10, 31, all).equals("halloween"), "October");
        check(Seasons.on(2026, 11, 1, all).equals("") && Seasons.on(2026, 11, 30, all).equals(""), "not yet");
        check(Seasons.on(2026, 12, 1, all).equals("christmas") && Seasons.on(2026, 12, 26, all).equals("christmas"), "Christmas");
        check(Seasons.on(2026, 12, 27, all).equals("newyear") && Seasons.on(2027, 1, 2, all).equals("newyear"), "New Year");
        check(Seasons.on(2027, 1, 3, all).equals(""), "gone on 3 January");
        check(Seasons.on(2027, 2, 6, all).equals("") && Seasons.on(2027, 2, 7, all).equals("valentine")
                && Seasons.on(2027, 2, 14, all).equals("valentine") && Seasons.on(2027, 2, 15, all).equals(""), "Valentine's");
        check(Seasons.on(2026, 12, 10, off).equals(""), "switched off");
        check(Seasons.on(1970, 1, 1, all).equals(""), "the clock isn't set yet");
        check(Seasons.keyword("halloween") == 3335 && Seasons.keyword("christmas") == 207317
                && Seasons.keyword("newyear") == 613 && Seasons.keyword("valentine") == 160404, "TMDB's keywords");
    }

    private static void order() {
        check(words(Seasons.ladder("christmas", Arrays.asList(27, 35, 53, 18), true))
                .equals("christmas/27 christmas/35 christmas/53 christmas/0 /27 /35 /53"), "the order, three genres at most");
        check(words(Seasons.ladder("", Arrays.asList(27, 35), true)).equals("/27 /35"), "no season");
        check(words(Seasons.ladder("christmas", new ArrayList<Integer>(), true)).equals("christmas/0"), "no taste yet");
        check(words(Seasons.ladder("christmas", Arrays.asList(27), false)).equals("christmas/0"), "Guest and kids: nothing personal");
        check(Seasons.ladder("", Arrays.asList(27), false).isEmpty(), "Guest and kids, no season: nothing");
    }

    private static void turns() {
        List<List<String>> r = Arrays.asList(Arrays.asList("h1"), Arrays.asList("c1", "c2"));
        check(Seasons.turn(r, 0).equals("h1") && Seasons.turn(r, 2).equals("h1"), "even hours: the first choice");
        check(Seasons.turn(r, 1).equals("c1") && Seasons.turn(r, 3).equals("c2") && Seasons.turn(r, 5).equals("h1"), "odd hours: all in turn");
        List<List<String>> two = Arrays.asList(Arrays.asList("h1", "h2"));
        check(Seasons.turn(two, 0).equals("h1") && Seasons.turn(two, 1).equals("h2"), "only one choice: the next title each hour");
        for (int first = 1; first <= 8; first++) {   // someone who turns the TV on at the same time every evening
            for (int more = 0; first + more <= 8; more++) {
                List<String> a = new ArrayList<>(), b = new ArrayList<>();
                for (int i = 0; i < first; i++) a.add("a" + i);
                for (int i = 0; i < more; i++) b.add("b" + i);
                List<List<String>> l = Arrays.asList(a, b);
                for (int at = 0; at < 24; at++) {
                    java.util.Set<String> met = new java.util.HashSet<>();
                    for (int day = 0; day < 8; day++) {
                        String now = Seasons.turn(l, day * 24 + at);
                        int size = at % 2 == 0 ? first : first + more;
                        check(size == 1 || !now.equals(Seasons.turn(l, day * 24 + 24 + at)), "not the same one two evenings running: " + first + "+" + more + " at " + at);
                        met.add(now);
                    }
                    check(met.size() == (at % 2 == 0 ? first : first + more), "every title gets its evening: " + first + "+" + more + " at " + at + ": " + met);
                }
            }
        }
        List<List<String>> seen = Arrays.asList(new ArrayList<String>(), Arrays.asList("c1"));
        check(Seasons.turn(seen, 0).equals("c1"), "all horror seen: the second genre");
        check(Seasons.turn(new ArrayList<List<String>>(), 0) == null && Seasons.turn(Arrays.asList(new ArrayList<String>()), 1) == null, "nothing to show");
    }

    private static Recs.Pick pick(int id) {
        Recs.Pick p = new Recs.Pick();
        p.id = id;
        p.kind = "movie";
        return p;
    }

    private static String ids(List<Recs.Pick> l) {
        StringBuilder s = new StringBuilder();
        for (Recs.Pick p : l) s.append(s.length() == 0 ? "" : " ").append(p.id);
        return s.toString();
    }

    private static void joined() {
        List<Recs.Pick> none = new ArrayList<>();
        check(ids(Seasons.join(pick(1), Arrays.asList(pick(2), pick(3)), Arrays.asList(pick(4), pick(2)), Arrays.asList(pick(5), pick(1), pick(6)), 5))
                .equals("1 2 3 4 5"), "opened, seasonal, taste, this hour's, the app's; each once; at most 5");
        check(ids(Seasons.join(null, none, none, Arrays.asList(pick(5), pick(6)), 8)).equals("5 6"), "nothing personal: as today");
    }

    public static void main(String[] args) {
        joined();
        days();
        order();
        turns();
        System.out.println("SeasonsTest: " + checks + " checks passed");
    }
}
