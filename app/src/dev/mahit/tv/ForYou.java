package dev.mahit.tv;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Titles for the person watching (docs/superpowers/specs/2026-12-15-welly-brain-design.md §3): for a Dock app, or for
 * any app on the TV, one for the season and one by their taste, never one they've seen (Seasons has the order). TMDB is
 * asked only for a season, a genre and the services (and the name of an actor or a subject they said no to), never who or what they watched. Kept in memory, for the profile in
 * use only: another profile starts from nothing.
 */
final class ForYou {
    private static final int ENOUGH = 8, PAGES = 3;
    private static final long WAIT_S = 8;

    private final WellyTools tools;
    private final Context context;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Map<String, Titles> ready = new HashMap<>();   // by package, "" for any app; with `owner` and `busy`, under this lock
    private final Set<String> busy = new HashSet<>();
    private String owner = "";
    private final Map<String, String> providers = new HashMap<>();   // only on `io`: TMDB's numbers for a service don't change

    /** What was found for one app: a list for each choice, and the titles whose turn it is. */
    private static final class Titles {
        final List<List<Recs.Pick>> seasonal = new ArrayList<>(), taste = new ArrayList<>();
        List<Recs.Pick> shown = new ArrayList<>();
        String made = "";   // the season, the language and the tastes they were found for
        long at, hour;
        int fails;   // in a row

        boolean old(String made, long now) {
            return !this.made.equals(made) || now < at || now - at > ForYou.keep(fails);
        }
    }

    /** How long a list is kept after this many failures: when the TV starts, the Wi-Fi isn't up yet, so the first ones go fast. */
    static long keep(int fails) {
        return fails == 0 ? Recs.APP_LIST_EVERY : fails <= 5 ? 60_000L : Recs.APP_LIST_RETRY;
    }

    ForYou(WellyTools tools) {
        this.tools = tools;
        this.context = tools.context;
    }

    /** Whether this profile wants a season's titles (Settings › Welly › Seasonal Picks). */
    static boolean seasonOn(Context c, String season) {
        return ProfileManager.prefs(c).getBoolean("season:" + season, true);
    }

    static void setSeason(Context c, String season, boolean on) {
        ProfileManager.prefs(c).edit().putBoolean("season:" + season, on).apply();
    }

    private String season() {
        Set<String> off = new HashSet<>();
        for (String s : Seasons.ALL) if (!seasonOn(context, s)) off.add(s);
        Calendar c = Calendar.getInstance();
        return Seasons.on(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH), off);
    }

    /**
     * This hour's title for the season, then the one by taste, on this app (null: any app on the TV); either may be missing.
     * Answers at once with what's ready; the rest comes in the background, and Recs' listeners hear when it's there.
     */
    List<Recs.Pick> of(String pkg) {
        if (Config.PREVIEW || !Recs.hasKey(context)) return new ArrayList<>();
        final ProfileManager.Profile who = ProfileManager.current(context);
        final String key = pkg == null ? "" : pkg, season = season(), made = season + "/" + Ui.language + "/" + WellyMemory.of(context, who).tastes();
        long now = System.currentTimeMillis(), hour = now / 3600_000L;
        synchronized (this) {
            if (!owner.equals(who.id)) {
                ready.clear();
                owner = who.id;
            }
            Titles t = ready.get(key);
            if ((t == null || t.old(made, now) || t.hour != hour) && busy.add(who.id + "/" + key)) io.execute(() -> work(pkg, key, who, season, made));
            if (t == null || !t.made.equals(made)) return new ArrayList<>();
            List<Recs.Pick> out = new ArrayList<>(t.shown);
            for (Recs.Pick p : t.shown) {   // watched since: the next one takes its turn
                if (!Recs.get(context).seen(p)) continue;
                out.remove(p);
                if (busy.add(who.id + "/" + key)) io.execute(() -> work(pkg, key, who, season, made));
            }
            return out;
        }
    }

    /** The same, once they're found (8 s at most). Not on the UI thread. */
    List<Recs.Pick> now(String pkg) {
        List<Recs.Pick> out = of(pkg);
        synchronized (this) {
            if (!busy.contains(owner + "/" + (pkg == null ? "" : pkg))) return out;
        }
        try {
            io.submit(() -> { }).get(WAIT_S, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            AppLog.w("for you: still looking");
        }
        return of(pkg);
    }

    private void work(String pkg, String key, ProfileManager.Profile who, String season, String made) {
        long now = System.currentTimeMillis();
        Titles old;
        synchronized (this) {
            old = owner.equals(who.id) ? ready.get(key) : null;
        }
        Titles t = old;
        List<Recs.Pick> before = t == null ? new ArrayList<Recs.Pick>() : t.shown, shown = new ArrayList<>();
        try {
            if (t == null || t.old(made, now)) {
                t = new Titles();
                t.made = made;
                t.at = now;
                find(t, pkg, who, season);
            }
            shown = turn(t, pkg, now / 3600_000L);
            t.fails = 0;
        } catch (Exception e) {   // no internet: what was there stays, else the Top Shelf is as it would be without these
            if (old != null && old.made.equals(made)) {
                t = old;
                shown = before;
            }
            AppLog.w("for you: " + (e.getMessage() == null ? e.toString() : e.getMessage()));
            t.fails++;
            t.at = now;
        }
        boolean mine;
        synchronized (this) {
            busy.remove(who.id + "/" + key);
            mine = owner.equals(who.id) && ProfileManager.current(context).id.equals(who.id);
            if (mine) {
                t.shown = shown;
                t.hour = now / 3600_000L;
                ready.put(key, t);
            }
        }
        if (mine && !shown.equals(before)) Recs.get(context).notifyListeners();
    }

    /** Fills each choice's list, until there are enough for the season and enough by taste. */
    private void find(Titles t, String pkg, ProfileManager.Profile who, String season) throws Exception {
        String on = providers(pkg);
        if (on.isEmpty()) return;
        WellyMemory memory = WellyMemory.of(context, who);
        boolean personal = !who.guest() && !who.kids();
        List<Integer> taste = Taste.of(memory, System.currentTimeMillis()).ranked(memory.told());
        WellyLearn.Never never = tools.learn.never(memory);
        Set<Integer> not = new HashSet<>(never.genres);
        if (Prefs.hideAnimation()) not.add(Recs.ANIMATION);
        Set<String> hidden = new HashSet<>();
        for (WatchLog.Entry e : WatchLog.all(context, who)) if (e.hidden) hidden.add(e.title.toLowerCase(Locale.ROOT));
        String limit = !who.kids() ? "" : Kids.little(context, who) ? "G" : "PG";
        for (Seasons.Rung r : Seasons.ladder(season, taste, personal)) {
            List<List<Recs.Pick>> group = r.season.isEmpty() ? t.taste : t.seasonal;
            Set<Integer> have = new HashSet<>();
            for (List<Recs.Pick> l : group) for (Recs.Pick p : l) have.add(p.id);
            List<Recs.Pick> list = new ArrayList<>();
            int pages = 1;
            for (int page = 1; page <= Math.min(pages, PAGES) && have.size() < ENOUGH; page++) {
                JSONObject o = tools.tmdb(query(r, on, Recs.REGION, not, limit) + never.without() + "&language=" + WellyTools.tmdbLanguage() + "&page=" + page);
                pages = o.optInt("total_pages");
                JSONArray found = o.optJSONArray("results");
                for (int i = 0; found != null && i < found.length() && have.size() < ENOUGH; i++) {
                    JSONObject f = found.getJSONObject(i);
                    Recs.Pick p = tools.pick(f, "movie");
                    if (p.backdrop.isEmpty() || hidden.contains(p.title.toLowerCase(Locale.ROOT)) || Recs.get(context).seen(p)
                            || never.has(p.id, p.title, WellyTools.genres(f, false), 0) || !have.add(p.id)) continue;
                    p.tag = tag(r, personal);
                    p.why = new ArrayList<>();
                    if (!r.season.isEmpty()) p.why.add("season:" + r.season);
                    if (r.genre > 0) p.why.add("taste:" + r.genre);
                    list.add(p);
                }
            }
            group.add(list);
        }
    }

    /** This hour's two, with their details; one that turns out not to fit leaves, and the next takes its turn. */
    private List<Recs.Pick> turn(Titles t, String pkg, long hour) throws Exception {
        List<Recs.Pick> out = new ArrayList<>();
        Recs recs = Recs.get(context);
        for (List<List<Recs.Pick>> choices : Arrays.asList(t.seasonal, t.taste)) {
            for (Recs.Pick p; (p = Seasons.turn(choices, hour)) != null; ) {
                if (!p.detailed) recs.complete(p, pkg);
                if (p.pkg != null && AppLock.shown(context, p.pkg) && recs.sees(p) && !recs.seen(p) && (out.isEmpty() || out.get(0).id != p.id)) {
                    out.add(p);
                    break;
                }
                for (List<Recs.Pick> l : choices) l.remove(p);
            }
        }
        return out;
    }

    private String providers(String pkg) throws Exception {
        Set<String> keys = Recs.get(context).services(pkg);
        String key = keys.toString(), ids = keys.isEmpty() ? "" : providers.get(key);
        if (ids == null) providers.put(key, ids = Recs.get(context).providers(keys));
        return ids;
    }

    /** TMDB's films for one choice on these services. `limit`: a child's highest US rating, or "". Pure, for the test. */
    static String query(Seasons.Rung r, String providers, String region, Set<Integer> never, String limit) {
        StringBuilder q = new StringBuilder("/discover/movie?sort_by=popularity.desc&include_adult=false&vote_count.gte=30&vote_average.gte=5.5")
                .append("&watch_region=").append(region).append("&with_watch_monetization_types=").append(WellyTools.enc("flatrate|free|ads"))
                .append("&with_watch_providers=").append(WellyTools.enc(providers));
        if (!r.season.isEmpty()) q.append("&with_keywords=").append(Seasons.keyword(r.season));
        if (r.genre > 0) q.append("&with_genres=").append(r.genre);
        String not = "";
        for (int g : never) not += (not.isEmpty() ? "" : ",") + g;
        if (!not.isEmpty()) q.append("&without_genres=").append(not);
        if (!limit.isEmpty()) q.append("&certification_country=US&certification.lte=").append(limit);
        return q.toString();
    }

    /** Why it's there, before its details: "Christmas Horror You Haven’t Seen". */
    private static String tag(Seasons.Rung r, boolean personal) {
        String genre = r.genre == 0 ? "" : WellyLearn.genreName(Taste.name(r.genre));
        if (r.season.isEmpty()) return Ui.trf("Because You Like {genre}", "genre", genre);
        String season = name(r.season);
        if (!personal) return Ui.trf("{season} Pick", "season", season);
        return r.genre == 0 ? Ui.trf("{season} Pick You Haven’t Seen", "season", season)
                : Ui.trf("{season} {genre} You Haven’t Seen", "season", season, "genre", genre);
    }

    /** A season's name in the person's language. */
    static String name(String season) {
        switch (season) {
            case "halloween": return Ui.tr("Halloween");
            case "christmas": return Ui.tr("Christmas");
            case "newyear": return Ui.tr("New Year");
            default: return Ui.tr("Valentine’s Day");
        }
    }
}
