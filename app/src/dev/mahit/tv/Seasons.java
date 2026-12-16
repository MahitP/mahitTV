package dev.mahit.tv;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Seasonal titles (docs/superpowers/specs/2026-12-15-welly-brain-design.md §3): the season a day is in, the order a
 * person's choices are tried in, and whose turn it is this hour. Pure Java, for tools/SeasonsTest.java.
 */
final class Seasons {
    private Seasons() {}

    static final String[] ALL = {"halloween", "christmas", "newyear", "valentine"};
    private static final int GENRES = 3;

    /** One choice: a season ("" for none) with a film genre (0 for any). */
    static final class Rung {
        final String season;
        final int genre;

        Rung(String season, int genre) {
            this.season = season;
            this.genre = genre;
        }
    }

    /** The season of a day (`month` 1 to 12), or "": none, switched off, or the TV's clock isn't set yet. */
    static String on(int year, int month, int day, Set<String> off) {
        if (year < 2026) return "";
        int d = month * 100 + day;
        String s = d >= 1001 && d <= 1031 ? "halloween" : d >= 1201 && d <= 1226 ? "christmas"
                : d >= 1227 || d <= 102 ? "newyear" : d >= 207 && d <= 214 ? "valentine" : "";
        return off.contains(s) ? "" : s;
    }

    /** Its name for the model; ForYou.name is the one people see. */
    static String english(String season) {
        switch (season) {
            case "halloween": return "Halloween";
            case "christmas": return "Christmas";
            case "newyear": return "New Year";
            default: return "Valentine's Day";
        }
    }

    /** TMDB's keyword for a season. */
    static int keyword(String season) {
        switch (season) {
            case "halloween": return 3335;
            case "christmas": return 207317;
            case "newyear": return 613;
            case "valentine": return 160404;
            default: return 0;
        }
    }

    /** The order their choices are tried in; `personal` false (Guest, a child): the season alone. */
    static List<Rung> ladder(String season, List<Integer> taste, boolean personal) {
        List<Integer> mine = personal ? taste.subList(0, Math.min(GENRES, taste.size())) : new ArrayList<Integer>();
        List<Rung> out = new ArrayList<>();
        if (!season.isEmpty()) {
            for (int g : mine) out.add(new Rung(season, g));
            out.add(new Rung(season, 0));
        }
        for (int g : mine) out.add(new Rung("", g));
        return out;
    }

    /** The Top Shelf's titles: the one they `opened` there last, the ones for them, this hour's picks, the app's own; each once. */
    static List<Recs.Pick> join(Recs.Pick opened, List<Recs.Pick> forYou, List<Recs.Pick> hour, List<Recs.Pick> app, int max) {
        List<Recs.Pick> all = new ArrayList<>(), out = new ArrayList<>();
        if (opened != null) all.add(opened);
        all.addAll(forYou);
        all.addAll(hour);
        all.addAll(app);
        Set<String> seen = new HashSet<>();
        for (Recs.Pick p : all) if (out.size() < max && seen.add(p.kind + ":" + p.id)) out.add(p);   // Recs.key, which needs Android
        return out;
    }

    /**
     * This hour's title: on even hours from the first choice that has any, on odd ones from all of them in turn. The day moves
     * it on too, so the same time tomorrow has another one: 13 and 29 steps a day share no divisor with a short list's length.
     */
    static <T> T turn(List<List<T>> rungs, long hour) {
        List<T> first = null, all = new ArrayList<>();
        for (List<T> r : rungs) {
            if (first == null && !r.isEmpty()) first = r;
            all.addAll(r);
        }
        if (first == null) return null;
        long day = hour / 24, half = hour / 2 + day;
        if (first.size() == all.size()) return all.get((int) ((hour + 5 * day) % all.size()));
        return hour % 2 == 0 ? first.get((int) (half % first.size())) : all.get((int) ((half + first.size()) % all.size()));
    }
}
