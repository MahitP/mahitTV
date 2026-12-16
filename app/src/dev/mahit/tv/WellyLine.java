package dev.mahit.tv;

import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Welly speaks first, a little (design §12): at most one line under the Welly tab's hello, from the TV's own data and
 * today's news of their shows and team (WellyLearn.News), kept for a few hours while it still holds. Never a pop-up, a sound or over a film.
 * Pure Java, for tools/WellyLineTest.java; WellyView words it.
 */
final class WellyLine {
    private WellyLine() {}

    static final long KEEP = 3 * 60 * 60_000L;

    /** What could be said now, best first. A personal one is never shown to Guest. */
    static final class Facts {
        boolean birthday;   // today is the birthday they told Welly
        String film = "";   // a film they're in the middle of, watched in the last 3 days
        int filmLeft;       // its minutes left
        String show = "";   // a show they watch with a new episode today
        long gameAt;        // when their team plays today, 0 for not
        long rainAt;        // when rain starts in the next 12 hours, 0 for none
    }

    /** The line's kind: "birthday", "game", "episode", "film", "rain", or "" for none; `previous` stays for KEEP while it's still true. */
    static String pick(Facts f, String previous, long previousAt, long now, boolean guest) {
        List<String> can = new java.util.ArrayList<>();
        if (f.birthday && !guest) can.add("birthday");
        if (f.gameAt > now && !guest) can.add("game");
        if (!f.show.isEmpty() && !guest) can.add("episode");
        if (!f.film.isEmpty() && f.filmLeft >= 5 && !guest) can.add("film");
        if (f.rainAt > now) can.add("rain");
        if (now - previousAt < KEEP && can.contains(previous)) return previous;
        return can.isEmpty() ? "" : can.get(0);
    }

    /** ESPN's "2026-12-16T00:30Z", or 0. */
    static long time(String iso) {
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", Locale.ROOT);
            f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            return f.parse(iso).getTime();
        } catch (java.text.ParseException e) {
            return 0;
        }
    }

    /** True when `told` ("March 3", "3rd of march", "3/14", "2010-03-14") is today. US order for a/b. */
    static boolean isToday(String told, Calendar today) {
        int md = monthDay(told);
        return md > 0 && md / 100 == today.get(Calendar.MONTH) + 1 && md % 100 == today.get(Calendar.DAY_OF_MONTH);
    }

    private static final String[] MONTHS = {"jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec"};

    /** month * 100 + day, or 0 when it can't be read. */
    static int monthDay(String told) {
        String t = told == null ? "" : told.toLowerCase(Locale.ROOT);
        Matcher iso = Pattern.compile("(\\d{4})-(\\d{1,2})-(\\d{1,2})").matcher(t);
        if (iso.find()) return valid(Integer.parseInt(iso.group(2)), Integer.parseInt(iso.group(3)));
        Matcher slash = Pattern.compile("\\b(\\d{1,2})/(\\d{1,2})\\b").matcher(t);
        if (slash.find()) return valid(Integer.parseInt(slash.group(1)), Integer.parseInt(slash.group(2)));
        for (int m = 0; m < MONTHS.length; m++) {
            Matcher named = Pattern.compile("(?:\\b(\\d{1,2})(?:st|nd|rd|th)?(?: of)? " + MONTHS[m] + "[a-z]*|\\b" + MONTHS[m] + "[a-z]* (\\d{1,2})(?:st|nd|rd|th)?\\b)").matcher(t);
            if (named.find()) return valid(m + 1, Integer.parseInt(named.group(1) != null ? named.group(1) : named.group(2)));
        }
        return 0;
    }

    private static int valid(int month, int day) {
        return month >= 1 && month <= 12 && day >= 1 && day <= 31 ? month * 100 + day : 0;
    }

    /** The first of the next 12 hours with rain, drizzle or a storm (WMO codes), or 0. */
    static long rainAt(List<Long> hours, List<Integer> codes, long now) {
        for (int i = 0; i < hours.size() && i < codes.size(); i++) {
            long at = hours.get(i);
            if (at <= now || at > now + 12 * 60 * 60_000L) continue;
            int c = codes.get(i);
            if (c >= 51 && c <= 67 || c >= 80 && c <= 82 || c >= 95) return at;
        }
        return 0;
    }
}
