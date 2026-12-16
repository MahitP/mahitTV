package dev.mahit.tv;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * What a profile likes, added up from its diary and what it said (docs/superpowers/specs/2026-12-15-welly-ai-design.md §6):
 * older watching counts less (half after 90 days), a taste needs 5 titles, and what they said always wins. Pure, for
 * tools/TasteTest.java.
 */
final class Taste {
    static final int ENOUGH = 5;
    static final float FINISHED = 0.9f;
    private static final double HALF_LIFE = 90.0 * WellyMemory.DAY;

    /** TMDB's film genres as people say them: id, the name, then other words that mean it. */
    private static final String[][] NAMES = {
            {"28", "action"}, {"12", "adventure"}, {"16", "animation", "animated", "anime", "cartoon"}, {"35", "comed(?:y|ies)", "funny", "sitcom"},
            {"80", "crime", "heist", "gangster"}, {"99", "documentar(?:y|ies)", "docuseries"}, {"18", "drama"}, {"10751", "family"}, {"14", "fantasy"},
            {"27", "horror", "scary", "slasher"}, {"9648", "myster(?:y|ies)", "whodunit", "detective"}, {"10749", "romance", "romantic", "rom-?com"},
            {"878", "sci-?fi", "science fiction"}, {"53", "thriller"}, {"10752", "war (?:film|movie|stor)", "war"}, {"37", "western"},
    };
    private static final String[] SHOWN = {"action", "adventure", "animation", "comedy", "crime", "documentary", "drama", "family", "fantasy", "horror",
            "mystery", "romance", "science fiction", "thriller", "war", "western"};

    /** Genres and people at least 5 titles point to, best first, never one they've said they don't like. */
    final List<Integer> genres = new ArrayList<>();
    final List<String> people = new ArrayList<>();
    /** The usual film's length in minutes, and the decade and language most are in; 0 and "" when there's no pattern. */
    int minutes, decade;
    String language = "";
    /** What they watch most on weekdays and at the weekend, when the two differ; 0 when not known. */
    int weekday, weekend;
    /** Genres they said no to. */
    final Set<Integer> never = new HashSet<>();
    /** Genres they only seem not to like (WellyMemory.notice): lower in suggestions, not gone. */
    final Set<Integer> cool = new HashSet<>();

    /** The film genre these words name ("scary movies" → horror), or 0. */
    static int genre(String words) {
        String w = words == null ? "" : words.toLowerCase(Locale.ROOT);
        for (String[] g : NAMES) {
            for (int i = 1; i < g.length; i++) if (Pattern.compile("\\b" + g[i]).matcher(w).find()) return Integer.parseInt(g[0]);
        }
        return 0;
    }

    /**
     * The subject a taste is about when TMDB has no genre for it ("superhero films" → "superhero"), or "" when it names a
     * genre or one title. Outside "genre" only words that can't be a title count: "Friends" is a show.
     */
    static String subject(String kind, String text) {
        String w = text.toLowerCase(Locale.ROOT).trim();
        if (genre(w) > 0 || !kind.equals("genre") && !w.matches(".+ (?:films|movies|shows)|superhero(?:es)?|zombies?|vampires?|musicals?")) return "";
        return w.replaceAll("(?:^| )(?:films?|movies?|shows?|series|stories)$", "").trim();
    }

    static String name(int genre) {
        for (int i = 0; i < NAMES.length; i++) if (NAMES[i][0].equals(String.valueOf(genre))) return SHOWN[i];
        return "";
    }

    /** How much one title says about them, before its age: finished is good, again better, dropped early a little bad. */
    static double worth(WellyMemory.Seen s, long now) {
        double v = s.again > 0 ? 1.5 : s.part >= FINISHED ? 1 : s.part >= 0.15f ? 0.5
                : s.part >= 0 ? now - s.at > 14 * WellyMemory.DAY ? -0.3 : 0
                : s.app.isEmpty() ? 0 : 0.3;   // the app never said how far they got
        if (s.listed) v += 0.3;
        if (s.hidden) v -= 0.3;
        return v;
    }

    static Taste of(WellyMemory m, long now) {
        return m == null ? new Taste() : of(m.diary(), m.told(), m.asked(), m.wrong(), now);
    }

    /** `asked`: {genre, when} they asked for one; `wrong`: guesses they took back (WellyMemory.key). */
    static Taste of(List<WellyMemory.Seen> diary, List<WellyMemory.Told> told, List<long[]> asked, Set<String> wrong, long now) {
        Taste t = new Taste();
        Set<Integer> spoken = new HashSet<>();
        Set<String> names = new HashSet<>();
        for (WellyMemory.Told x : told) {
            int g = x.kind.equals("genre") ? genre(x.text) : 0;
            if (g > 0) spoken.add(g);
            if (g > 0 && x.like < 0) (x.guess ? t.cool : t.never).add(g);
            if (x.kind.equals("person")) names.add(x.text.toLowerCase(Locale.ROOT));
        }
        Map<Integer, double[]> genres = new HashMap<>(), decades = new HashMap<>(), week = new HashMap<>(), ends = new HashMap<>();
        Map<String, double[]> people = new HashMap<>(), languages = new HashMap<>();
        List<Integer> lengths = new ArrayList<>();
        Calendar day = Calendar.getInstance();
        for (WellyMemory.Seen s : diary) {
            double v = worth(s, now);
            if (v == 0) continue;
            v *= Math.pow(0.5, Math.max(0, now - s.at) / HALF_LIFE);
            day.setTimeInMillis(s.at);
            int d = day.get(Calendar.DAY_OF_WEEK);
            for (int g : s.genres) {
                add(genres, g, v);
                if (!s.imported) add(d == Calendar.SATURDAY || d == Calendar.SUNDAY ? ends : week, g, v);   // imported: no dates
            }
            for (String p : s.people) add(people, p, v);
            if (s.year > 0) add(decades, s.year / 10 * 10, v);
            if (!s.lang.isEmpty()) add(languages, s.lang, v);
            if (v > 0 && s.minutes > 0 && "movie".equals(s.kind)) lengths.add(s.minutes);
        }
        for (long[] a : asked) add(genres, (int) a[0], 0.5 * Math.pow(0.5, Math.max(0, now - a[1]) / HALF_LIFE));
        for (int g : best(genres)) if (!spoken.contains(g) && !wrong.contains("genre:" + g) && t.genres.size() < 4) t.genres.add(g);
        for (String p : best(people)) {
            String name = p.toLowerCase(Locale.ROOT);
            if (!names.contains(name) && !wrong.contains("person:" + name) && t.people.size() < 3) t.people.add(p);
        }
        List<Integer> eras = best(decades);
        double all = 0;
        for (double[] v : decades.values()) all += Math.max(0, v[0]);
        if (!eras.isEmpty() && !wrong.contains("decade") && decades.get(eras.get(0))[0] > all * 0.6) t.decade = eras.get(0);
        List<String> spokenIn = best(languages);
        for (String l : spokenIn) if (!l.equals("en") && t.language.isEmpty() && !wrong.contains("language:" + l)) t.language = l;
        if (lengths.size() >= ENOUGH && !wrong.contains("length")) {
            Collections.sort(lengths);
            t.minutes = lengths.get(lengths.size() / 2);
        }
        List<Integer> w = best(week), e = best(ends);
        if (!w.isEmpty() && !e.isEmpty() && !w.get(0).equals(e.get(0)) && !wrong.contains("week")) {
            t.weekday = w.get(0);
            t.weekend = e.get(0);
        }
        return t;
    }

    private static <K> void add(Map<K, double[]> m, K key, double v) {
        double[] a = m.get(key);
        if (a == null) m.put(key, a = new double[2]);
        a[0] += v;
        if (v > 0) a[1]++;   // how many titles point this way
    }

    /** The ones enough titles point to, best first. */
    private static <K> List<K> best(Map<K, double[]> m) {
        List<K> out = new ArrayList<>();
        for (Map.Entry<K, double[]> e : m.entrySet()) if (e.getValue()[1] >= ENOUGH && e.getValue()[0] > 0) out.add(e.getKey());
        Collections.sort(out, (a, b) -> Double.compare(m.get(b)[0], m.get(a)[0]));
        return out;
    }

    /** Their genres, best first: what they said, then what Welly picked up, then what they watch; never one they said no to. */
    List<Integer> ranked(List<WellyMemory.Told> told) {
        List<Integer> out = new ArrayList<>();
        for (boolean guess : new boolean[] {false, true}) {
            for (WellyMemory.Told x : told) {
                int g = x.guess == guess && x.kind.equals("genre") && x.like > 0 ? genre(x.text) : 0;
                if (g > 0 && !out.contains(g)) out.add(g);
            }
        }
        for (int g : genres) if (!out.contains(g)) out.add(g);
        out.removeAll(never);
        return out;
    }

    /** Left out of suggestions: one of its genres is one they said no to, unless that's what they asked for now. */
    boolean out(Iterable<Integer> its, int asked) {
        for (int g : its) if (g != asked && never.contains(g)) return true;
        return false;
    }

    /** Each guess as {its key for WellyMemory.notThat, its value}, for What Welly Noticed. */
    List<String[]> guesses() {
        List<String[]> out = new ArrayList<>();
        for (int g : genres) if (!name(g).isEmpty()) out.add(new String[] {"genre:" + g, name(g)});
        for (String p : people) out.add(new String[] {"person:" + p.toLowerCase(Locale.ROOT), p});
        if (minutes > 0) out.add(new String[] {"length", String.valueOf(minutes)});
        if (decade > 0) out.add(new String[] {"decade", String.valueOf(decade)});
        if (!language.isEmpty()) out.add(new String[] {"language:" + language, language});
        if (weekday > 0 && !name(weekday).isEmpty() && !name(weekend).isEmpty()) out.add(new String[] {"week", name(weekday) + "/" + name(weekend)});
        return out;
    }

    /** One line for the model, as a guess; "" when nothing is clear yet. */
    String line() {
        List<String> say = new ArrayList<>(), g = new ArrayList<>();
        for (int x : genres) if (!name(x).isEmpty()) g.add(name(x));
        if (!g.isEmpty()) say.add("mostly " + join(g));
        if (!people.isEmpty()) say.add("often with " + join(people));
        if (minutes > 0) say.add("films of about " + minutes + " minutes");
        if (decade > 0) say.add("from the " + decade + "s");
        if (!language.isEmpty()) say.add("also in " + new Locale(language).getDisplayLanguage(Locale.ENGLISH));
        if (weekday > 0 && !name(weekday).isEmpty() && !name(weekend).isEmpty()) say.add(name(weekday) + " on weekdays, " + name(weekend) + " at the weekend");
        return join(say);
    }

    private static String join(List<String> l) {
        StringBuilder s = new StringBuilder();
        for (String x : l) s.append(s.length() == 0 ? "" : ", ").append(x);
        return s.toString();
    }
}
