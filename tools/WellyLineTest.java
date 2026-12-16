package dev.mahit.tv;

import java.util.Arrays;
import java.util.Calendar;

/** WellyLine: which one line Welly says first, how long it stays, birthdays as people write them, rain from the forecast. */
public final class WellyLineTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        check(WellyLine.monthDay("March 3") == 303 && WellyLine.monthDay("3rd of march") == 303 && WellyLine.monthDay("14 Feb") == 214, "named months");
        check(WellyLine.monthDay("12/25") == 1225 && WellyLine.monthDay("born 2010-07-04") == 704, "numbers");
        check(WellyLine.monthDay("soon") == 0 && WellyLine.monthDay("13/40") == 0, "unreadable");
        Calendar day = Calendar.getInstance();
        day.set(2026, Calendar.MARCH, 3);
        check(WellyLine.isToday("march 3", day) && !WellyLine.isToday("march 4", day), "today");

        long now = 1_800_000_000_000L, hour = 3_600_000L;
        WellyLine.Facts f = new WellyLine.Facts();
        check(WellyLine.pick(f, "", 0, now, false).isEmpty(), "nothing to say");
        f.rainAt = now + 2 * hour;
        check(WellyLine.pick(f, "", 0, now, true).equals("rain"), "Guest gets the rain");
        f.film = "Dune";
        f.filmLeft = 20;
        f.birthday = true;
        check(WellyLine.pick(f, "", 0, now, false).equals("birthday"), "a birthday first");
        check(WellyLine.pick(f, "", 0, now, true).equals("rain"), "nothing personal for Guest");
        check(WellyLine.pick(f, "rain", now - hour, now, false).equals("rain"), "the line stays a while");
        check(WellyLine.pick(f, "rain", now - 4 * hour, now, false).equals("birthday"), "then changes");
        f.rainAt = 0;
        check(WellyLine.pick(f, "rain", now - hour, now, false).equals("birthday"), "a line that no longer holds goes");
        f.birthday = false;
        f.filmLeft = 3;
        check(WellyLine.pick(f, "", 0, now, false).isEmpty(), "3 minutes left isn't worth saying");

        f.show = "Severance";
        check(WellyLine.pick(f, "", 0, now, false).equals("episode") && WellyLine.pick(f, "", 0, now, true).isEmpty(), "a new episode, not for Guest");
        f.gameAt = now + hour;
        check(WellyLine.pick(f, "", 0, now, false).equals("game"), "a game tonight comes first");
        check(WellyLine.pick(f, "game", now, now + 2 * hour, false).equals("episode"), "once it has started it's old news");
        check(WellyLine.time("2027-01-15T08:00Z") == now && WellyLine.time("TBD") == 0, "ESPN's time");
        check(WellyLine.rainAt(Arrays.asList(now + hour, now + 2 * hour, now + 3 * hour), Arrays.asList(3, 61, 63), now) == now + 2 * hour, "rain from the second hour");
        check(WellyLine.rainAt(Arrays.asList(now + 13 * hour), Arrays.asList(63), now) == 0, "only the next 12 hours");
        check(WellyLine.rainAt(Arrays.asList(now + hour), Arrays.asList(71), now) == 0, "snow isn't rain");
        System.out.println("WellyLineTest: " + checks + " checks passed");
    }
}
