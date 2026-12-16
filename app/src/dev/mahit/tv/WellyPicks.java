package dev.mahit.tv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Which suggestions come first (docs/superpowers/specs/2026-12-15-welly-ai-design.md §11), decided on the TV, not by the
 * AI: what they've seen or hid leaves, the rest is scored (what they asked for most, then their taste, today's kind of
 * watching, the rating, TMDB's order and a little surprise that changes daily), then mixed so no three are alike and one
 * in three is a bit outside their usual. Each pick keeps why it came. Pure Java, for tools/WellyPicksTest.java.
 */
final class WellyPicks {
    private WellyPicks() {}

    /** One title a search found. `why` is filled in here: "asked:35", "taste:80", "today:35", "rated:8.1", "different", "popular", "season:christmas". */
    static final class Pick {
        final long id;
        final String title;
        final List<Integer> genres;
        final double rating;
        final int rank;   // TMDB's order, 0 first
        boolean seen;
        double score;
        final List<String> why = new ArrayList<>();
        Object item;   // the caller's own (a Recs.Pick)

        Pick(long id, String title, List<Integer> genres, double rating, int rank) {
            this.id = id;
            this.title = title;
            this.genres = genres == null ? Collections.<Integer>emptyList() : genres;
            this.rating = rating;
            this.rank = rank;
        }
    }

    /**
     * `asked`: the genre they asked for (0: none); `taste`: theirs, best first (Taste.genres); `today`: what they watch on
     * this kind of day (Taste.weekday or weekend, 0: no pattern); `cool`: genres they seem not to like (Taste.cool); `seed`:
     * the same all day. Returns them all, best first, mixed, without the seen ones.
     */
    static List<Pick> order(List<Pick> all, int asked, List<Integer> taste, int today, java.util.Set<Integer> cool, long seed) {
        List<Pick> out = new ArrayList<>();
        for (Pick p : all) {
            if (p.seen) continue;
            score(p, asked, taste, today, new Random(seed * 31 + p.id).nextDouble() * 0.6);
            for (int g : p.genres) if (g != asked && cool.contains(g)) p.score -= 2;
            out.add(p);
        }
        Collections.sort(out, (a, b) -> Double.compare(b.score, a.score));
        return mix(out, taste);
    }

    private static void score(Pick p, int asked, List<Integer> taste, int today, double surprise) {
        double s = surprise - p.rank * 0.03;
        p.why.clear();
        if (asked > 0 && p.genres.contains(asked)) {
            s += 3;
            p.why.add("asked:" + asked);
        }
        double[] weight = {1.5, 1.0, 0.7, 0.5};
        for (int i = 0; taste != null && i < taste.size() && i < weight.length; i++) {
            int g = taste.get(i);
            if (g == asked || !p.genres.contains(g)) continue;
            s += weight[i];
            if (p.why.size() < 2) p.why.add("taste:" + g);
        }
        if (today > 0 && p.genres.contains(today)) {
            s += 0.5;
            if (!p.why.contains("taste:" + today)) p.why.add("today:" + today);
        }
        s += Math.max(-1, Math.min(1, (p.rating - 6.5) * 0.4));
        if (p.rating >= 7.5) p.why.add("rated:" + String.format(Locale.ROOT, "%.1f", p.rating));
        if (p.why.isEmpty()) p.why.add("popular");
        p.score = s;
    }

    /** No three in a row of the same main genre; with a taste, one of the first three from outside it. */
    static List<Pick> mix(List<Pick> ranked, List<Integer> taste) {
        List<Pick> left = new ArrayList<>(ranked), out = new ArrayList<>();
        while (!left.isEmpty()) {
            Pick next = left.get(0);
            for (Pick p : left) {
                if (!twoAlready(out, main(p))) {
                    next = p;
                    break;
                }
            }
            left.remove(next);
            out.add(next);
        }
        if (taste == null || taste.isEmpty() || out.size() < 4) return out;
        for (int i = 0; i < 3; i++) if (outside(out.get(i), taste)) return out;
        for (int i = 3; i < out.size(); i++) {
            if (!outside(out.get(i), taste)) continue;
            Pick different = out.remove(i);
            different.why.add(0, "different");
            out.add(2, different);
            break;
        }
        return out;
    }

    private static int main(Pick p) {
        return p.genres.isEmpty() ? 0 : p.genres.get(0);
    }

    private static boolean twoAlready(List<Pick> so, int genre) {
        int n = so.size();
        return genre != 0 && n >= 2 && main(so.get(n - 1)) == genre && main(so.get(n - 2)) == genre;
    }

    private static boolean outside(Pick p, List<Integer> taste) {
        for (int g : p.genres) if (taste.contains(g)) return false;
        return !p.genres.isEmpty();
    }

    /** `front` (the season's and their taste's, ForYou) before the rest; each title once. */
    static List<Pick> lead(List<Pick> front, List<Pick> ranked) {
        List<Pick> out = new ArrayList<>(front);
        for (Pick p : ranked) {
            boolean there = false;
            for (Pick f : front) there |= f.id == p.id;
            if (!there) out.add(p);
        }
        return out;
    }

    /** Why, as the model reads it: "you asked for comedy; you watch a lot of crime; rated 8.1". */
    static String english(List<String> why) {
        List<String> out = new ArrayList<>();
        for (String w : why) {
            String[] k = w.split(":", 2);
            String g = k.length > 1 && k[0].matches("asked|taste|today") ? Taste.name(Integer.parseInt(k[1])) : "";
            switch (k[0]) {
                case "asked": out.add("you asked for " + g); break;
                case "taste": out.add("you watch a lot of " + g); break;
                case "today": out.add(g + " is what you often watch on this kind of day"); break;
                case "rated": out.add("rated " + k[1] + " on TMDB"); break;
                case "season": out.add("it's for " + Seasons.english(k[1])); break;
                case "different": out.add("a bit different from your usual"); break;
                default: out.add("popular on your apps now"); break;
            }
        }
        StringBuilder s = new StringBuilder();
        for (String x : out) s.append(s.length() == 0 ? "" : "; ").append(x);
        return s.toString();
    }
}
