package dev.mahit.tv;

import java.util.Collections;
import java.util.Set;

/** ForYou: what TMDB is asked for each choice. */
public final class ForYouTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    /** An activity without Android: its constructor is never run. */
    static final class Screen extends android.app.Activity {
        @Override public android.content.Context getApplicationContext() { return this; }
    }

    /** What the tools make needs their context from the start: without it the home screen crashes as it opens. */
    private static void started() throws Exception {
        java.lang.reflect.Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        WellyTools tools = new WellyTools((Screen) ((sun.misc.Unsafe) f.get(null)).allocateInstance(Screen.class));
        for (Object made : new Object[] {tools.forYou, tools.learn}) {
            for (java.lang.reflect.Field c : made.getClass().getDeclaredFields()) {
                if (c.getType() != android.content.Context.class) continue;
                c.setAccessible(true);
                check(c.get(made) != null, made.getClass().getSimpleName() + " has its context");
            }
        }
    }

    public static void main(String[] args) throws Exception {
        started();
        Set<Integer> none = Collections.emptySet();
        String q = ForYou.query(new Seasons.Rung("christmas", 27), "8|9", "US", Collections.singleton(10749), "");
        for (String part : new String[] {"/discover/movie?", "with_keywords=207317", "with_genres=27", "without_genres=10749", "vote_count.gte=30",
                "vote_average.gte=5.5", "watch_region=US", "with_watch_providers=8%7C9", "with_watch_monetization_types=flatrate%7Cfree%7Cads",
                "include_adult=false", "sort_by=popularity.desc"}) check(q.contains(part), part + " in " + q);
        check(!q.contains("certification"), "no age limit for a grown-up");
        q = ForYou.query(new Seasons.Rung("christmas", 0), "8", "US", none, "PG");
        check(!q.contains("with_genres") && !q.contains("without_genres"), "any genre");
        check(q.contains("certification_country=US&certification.lte=PG"), "a child's limit");
        check(!ForYou.query(new Seasons.Rung("", 27), "8", "US", none, "").contains("with_keywords"), "no season");
        check(ForYou.keep(0) == 12 * 3600_000L, "a good list is kept 12 hours");
        check(ForYou.keep(1) == 60_000L && ForYou.keep(5) == 60_000L, "no Wi-Fi yet when the TV starts: again in a minute");
        check(ForYou.keep(6) == 15 * 60_000L, "still nothing: every 15 minutes");
        Recs.Pick mine = new Recs.Pick();
        mine.kind = "movie";
        mine.title = "A film";
        mine.cert = "PG";
        check(Kids.sees(MyList.pick(MyList.json(mine)), true, false), "a film a child put on My List stays on it");
        System.out.println("ForYouTest: " + checks + " checks passed");
    }
}
