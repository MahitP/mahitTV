package dev.mahit.tv;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * How Welly gets to know a profile (docs/superpowers/specs/2026-12-15-welly-ai-design.md §6): its remember, forget and
 * learning tools, and the diary kept up from the Watch Log, each title's genres and people looked up once on TMDB.
 */
final class WellyLearn {
    private static final int LOOKUPS = 5;   // a visit: the rest wait for the next one
    /** Its context is read when used: the tools make this before they have one. */
    private final WellyTools tools;
    /** Films and shows with the people they don't like, by name: asked once while Welly runs. */
    private final Map<String, Set<Long>> with = new HashMap<>();

    WellyLearn(WellyTools tools) {
        this.tools = tools;
    }

    /** Keeps the profile's diary up to date. Off the UI thread; nothing for Guest or with learning off. */
    void learn(WellyMemory m, ProfileManager.Profile p) {
        long now = System.currentTimeMillis();
        if (p.guest() || !m.learning(now)) return;
        List<WatchLog.Entry> log = WatchLog.all(tools.context, p);
        List<Recs.Pick> list = MyList.list(tools.context);   // the current profile's
        if (!ProfileManager.current(tools.context).id.equals(p.id)) return;
        m.absorb(log, list, WellyTools.streaming(), now);
        long imported = History.when(tools.context, p.id);
        if (imported > 0) {
            History.Taste t = History.load(tools.context, p.id);
            m.absorb(t.shows, t.movies, imported, now);
        }
        if (Recs.key().isEmpty()) return;
        for (WellyMemory.Seen s : m.unknown(LOOKUPS)) {
            try {
                look(m, s);
            } catch (IOException | JSONException e) {
                return;   // no internet: the next visit
            }
        }
    }

    private void look(WellyMemory m, WellyMemory.Seen s) throws IOException, JSONException {
        String kind = s.kind;
        long id = s.tmdb;
        boolean known = "movie".equals(kind) || "tv".equals(kind);
        if (id <= 0 || !known) {
            JSONArray found = tools.tmdb("/search/" + (known ? kind : "multi") + "?query=" + WellyTools.enc(s.title) + "&include_adult=false&language="
                    + WellyTools.tmdbLanguage()).optJSONArray("results");
            id = 0;
            for (int i = 0; found != null && i < found.length() && id == 0; i++) {   // only the very same title: no guessing
                JSONObject o = found.getJSONObject(i);
                String k = o.optString("media_type", kind);
                if (!k.equals("movie") && !k.equals("tv")) continue;
                if (!s.title.equalsIgnoreCase(o.optString(k.equals("movie") ? "title" : "name"))) continue;
                id = o.optLong("id");
                kind = k;
            }
        }
        if (id <= 0) {
            m.details(s, kind, 0, null, null, 0, 0, "");
            return;
        }
        JSONObject o = tools.tmdb("/" + kind + "/" + id + "?append_to_response=credits");
        boolean tv = kind.equals("tv");
        List<Integer> genres = new ArrayList<>();
        JSONArray gs = o.optJSONArray("genres");
        for (int i = 0; gs != null && i < gs.length(); i++) {
            int g = WellyTools.movieGenre(gs.getJSONObject(i).optInt("id"), tv);
            if (g > 0 && !genres.contains(g)) genres.add(g);
        }
        List<String> people = new ArrayList<>();
        JSONObject credits = o.optJSONObject("credits");
        JSONArray cast = credits == null ? null : credits.optJSONArray("cast"), crew = tv ? o.optJSONArray("created_by") : credits == null ? null : credits.optJSONArray("crew");
        for (int i = 0; cast != null && i < cast.length() && i < 3; i++) people.add(cast.getJSONObject(i).optString("name"));
        for (int i = 0; crew != null && i < crew.length() && people.size() < 5; i++) {
            JSONObject c = crew.getJSONObject(i);
            if ((tv || "Director".equals(c.optString("job"))) && !people.contains(c.optString("name"))) people.add(c.optString("name"));
        }
        String date = o.optString(tv ? "first_air_date" : "release_date");
        int year = date.matches("\\d{4}.*") ? Integer.parseInt(date.substring(0, 4)) : 0;
        m.details(s, kind, id, genres, people, year, tv ? 0 : o.optInt("runtime"), o.optString("original_language"));
    }

    // MARK: - What Welly noticed, and today's news for the line under the hello

    /** The taste guesses in the TV's language: {its key for WellyMemory.notThat, the line}. */
    static List<String[]> guesses(WellyMemory m) {
        List<String[]> out = new ArrayList<>();
        for (String[] g : Taste.of(m, System.currentTimeMillis()).guesses()) {
            String kind = g[0].split(":")[0], v = g[1], line;
            switch (kind) {
                case "genre": line = Ui.trf("You often watch: {thing}", "thing", genreName(v)); break;
                case "person": line = Ui.trf("Often in what you watch: {name}", "name", v); break;
                case "length": line = Ui.trf("Your usual film: about {n} min", "n", v); break;
                case "decade": line = Ui.trf("You often watch: {thing}", "thing", Ui.trf("the {year}s", "year", v)); break;
                case "language": line = Ui.trf("You often watch: {thing}", "thing", new Locale(v).getDisplayLanguage(Ui.locale())); break;
                default: line = Ui.trf("Weekdays: {a} · Weekends: {b}", "a", genreName(v.split("/")[0]), "b", genreName(v.split("/")[1])); break;
            }
            out.add(new String[] {g[0], line});
        }
        return out;
    }

    static String genreName(String english) {
        switch (english) {
            case "action": return Ui.tr("genre|Action");
            case "adventure": return Ui.tr("genre|Adventure");
            case "animation": return Ui.tr("genre|Animation");
            case "comedy": return Ui.tr("genre|Comedy");
            case "crime": return Ui.tr("genre|Crime");
            case "documentary": return Ui.tr("genre|Documentaries");
            case "drama": return Ui.tr("genre|Drama");
            case "family": return Ui.tr("genre|Family");
            case "fantasy": return Ui.tr("genre|Fantasy");
            case "horror": return Ui.tr("genre|Horror");
            case "mystery": return Ui.tr("genre|Mystery");
            case "romance": return Ui.tr("genre|Romance");
            case "science fiction": return Ui.tr("genre|Science Fiction");
            case "thriller": return Ui.tr("genre|Thrillers");
            case "war": return Ui.tr("genre|War");
            case "western": return Ui.tr("genre|Westerns");
            default: return english;
        }
    }

    /** Today's new episode of a show they watch, and their team's game: asked on TMDB and ESPN at most every 3 hours. */
    static final class News {
        final String who;
        final long at = System.currentTimeMillis();
        String show = "", team = "", against = "";
        long gameAt;

        News(String who) {
            this.who = who;
        }
    }

    private volatile News news;
    private static final int SHOWS = 6;
    private static final long NEWS_FOR = 3 * 60 * 60_000L, WATCHING_NOW = 45 * WellyMemory.DAY;

    /** This profile's, or null when it isn't known yet, or is yesterday's. */
    News news(ProfileManager.Profile p) {
        News n = news;
        return n != null && n.who.equals(p.id) && day(n.at).equals(day(System.currentTimeMillis())) ? n : null;
    }

    private static String day(long at) {
        return new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(at);
    }

    /** Off the UI thread. Nothing for Guest or with Suggestions off; without learning, no shows (the diary stands still). */
    void refreshNews(WellyMemory m, ProfileManager.Profile p) {
        News was = news(p);
        long now = System.currentTimeMillis();
        if (p.guest() || !m.suggest() || was != null && now - was.at < NEWS_FOR) return;
        News n = new News(p.id);
        boolean failed = false;
        try {
            if (m.learning(now) && !Recs.key().isEmpty()) n.show = newEpisode(m, now);
        } catch (IOException | JSONException e) {
            failed = true;
            AppLog.w("Welly news: " + e.getClass().getSimpleName());
        }
        boolean team = false;
        for (WellyMemory.Told t : m.told()) team |= t.kind.equals("team") && t.like >= 0;
        try {
            if (team) {
                JSONObject o = new JSONObject(tools.team("", "").json), next = o.optJSONObject("next_game");
                long at = next == null ? 0 : WellyLine.time(next.optString("date"));
                if (at > 0 && day(at).equals(day(now))) {
                    n.team = o.optString("team");
                    n.against = next.optString("against");
                    n.gameAt = at;
                }
            }
        } catch (Exception e) {
            failed = true;
            AppLog.w("Welly news: " + e.getClass().getSimpleName());
        }
        if (!failed) news = n;   // no internet: asked again at the next visit
    }

    private String newEpisode(WellyMemory m, long now) throws IOException, JSONException {
        List<WellyMemory.Seen> shows = new ArrayList<>();
        for (WellyMemory.Seen s : m.diary()) if ("tv".equals(s.kind) && s.tmdb > 0 && !s.hidden && !s.imported && now - s.at < WATCHING_NOW) shows.add(s);
        Collections.sort(shows, (a, b) -> Long.compare(b.at, a.at));
        for (WellyMemory.Seen s : shows.subList(0, Math.min(SHOWS, shows.size()))) {
            JSONObject o = tools.tmdb("/tv/" + s.tmdb + "?language=" + WellyTools.tmdbLanguage());
            for (String k : new String[] {"next_episode_to_air", "last_episode_to_air"}) {   // on the day it can be either
                JSONObject e = o.optJSONObject(k);
                if (e != null && e.optString("air_date").equals(day(now))) return o.optString("name", s.title);
            }
        }
        return "";
    }

    // MARK: - What they don't like

    /** What one profile never wants suggested: genres, and words in a title ("Saw", "Transformers"). */
    static final class Never {
        Set<Integer> genres = new HashSet<>();
        final List<String> titles = new ArrayList<>();
        final Set<Long> ids = new HashSet<>();
        final Set<Integer> keywords = new HashSet<>();   // TMDB's, for what isn't a genre: only its own search can leave them out

        /** For TMDB's discover: "&without_keywords=9715", or "". */
        String without() {
            StringBuilder s = new StringBuilder();
            for (int w : keywords) s.append(s.length() == 0 ? "&without_keywords=" : ",").append(w);
            return s.toString();
        }

        /** `genres`: the title's, as TMDB's film ones; `asked`: the genre they asked for just now, so it may come. */
        boolean has(long id, String title, Iterable<Integer> its, int asked) {
            for (int g : its) if (g != asked && genres.contains(g)) return true;
            String t = " " + title.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim() + " ";
            for (String n : titles) if (t.contains(" " + n + " ")) return true;
            return ids.contains(id);
        }
    }

    /** Everyone's given: a film for several people leaves out what any of them can't stand. Off the UI thread. */
    Never never(WellyMemory... all) {
        Never n = new Never();
        for (WellyMemory m : all) {
            if (m == null) continue;
            for (WellyMemory.Told t : m.told()) {
                if (t.like >= 0) continue;
                String subject = Taste.subject(t.kind, t.text);
                if (!subject.isEmpty()) {
                    n.keywords.addAll(keywords(subject));
                    continue;
                }
                if (t.guess && !t.kind.equals("title") && !t.kind.equals("franchise")) continue;   // a guessed genre only ranks lower (Taste.cool)
                int g = t.kind.equals("genre") ? Taste.genre(t.text) : 0;
                if (g > 0) n.genres.add(g);
                else if (t.kind.equals("title") || t.kind.equals("franchise")) {
                    n.titles.add(t.text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim());
                } else if (t.kind.equals("person")) n.ids.addAll(titlesWith(t.text));
            }
        }
        n.titles.remove("");
        return n;
    }

    private final Map<String, Set<Integer>> about = new HashMap<>();

    /** TMDB's keywords for a subject, one or many of it ("zombies" → zombie); none when it has no such word. */
    synchronized Set<Integer> keywords(String subject) {
        Set<Integer> ids = about.get(subject);
        if (ids != null) return ids;
        ids = new HashSet<>();
        try {
            JSONArray found = tools.tmdb("/search/keyword?query=" + WellyTools.enc(subject)).optJSONArray("results");
            for (int i = 0; found != null && i < found.length(); i++) {
                String name = found.getJSONObject(i).optString("name").toLowerCase(Locale.ROOT);
                if (subject.equals(name) || subject.equals(name + "s") || subject.equals(name + "es")) ids.add(found.getJSONObject(i).optInt("id"));
            }
        } catch (IOException | JSONException e) {
            return ids;   // not kept: asked again next time
        }
        about.put(subject, ids);
        return ids;
    }

    private synchronized Set<Long> titlesWith(String person) {
        String name = person.toLowerCase(Locale.ROOT);
        Set<Long> ids = with.get(name);
        if (ids != null) return ids;
        ids = new HashSet<>();
        try {
            JSONArray found = tools.tmdb("/search/person?query=" + WellyTools.enc(person)).optJSONArray("results");
            if (found != null && found.length() > 0) {
                JSONObject o = tools.tmdb("/person/" + found.getJSONObject(0).optLong("id") + "/combined_credits");
                for (String list : new String[] {"cast", "crew"}) {
                    JSONArray a = o.optJSONArray(list);
                    for (int i = 0; a != null && i < a.length(); i++) ids.add(a.getJSONObject(i).optLong("id"));
                }
            }
        } catch (IOException | JSONException e) {
            return ids;   // not kept: asked again next time
        }
        with.put(name, ids);
        return ids;
    }

    // MARK: - The tools

    WellyTools.Result remember(WellyMemory m, String kind, String about, int like) throws JSONException {
        if (m == null || about.trim().isEmpty()) return WellyTools.error("nothing to remember");
        String text = about.trim();
        if (kind.equals("taste")) kind = Taste.genre(text) > 0 ? "genre" : "title";   // WellyWords' "I hate X"
        if (kind.equals("room")) {
            for (Map.Entry<String, String> r : rooms(tools.context).entrySet()) {
                if (!text.equalsIgnoreCase(r.getKey()) && !text.equalsIgnoreCase(r.getValue())) continue;
                m.setRoom(r.getKey());
                return did("their_room", r.getValue(), Ui.trf("Your room is {room}.", "room", r.getValue()));
            }
            WellyTools.Result none = WellyTools.error("no such room with lights; the rooms are " + rooms(tools.context).values());
            none.say = Ui.tr("I don’t know that room.");
            return none;
        }
        String no = m.tell(kind, text, like, System.currentTimeMillis());
        if (no.isEmpty()) return did("remembered", text, Ui.tr("I’ll remember that."));
        WellyTools.Result r = WellyTools.error(no.equals(WellyMemory.FULL) ? "full: 200 things are kept. Say so and offer to forget one"
                : "not kept: passwords, codes, card, ID and phone numbers, emails and addresses never are. Say so kindly, without repeating it");
        r.say = no.equals(WellyMemory.FULL) ? Ui.tr("My memory is full. Ask me to forget something first.") : Ui.tr("I don’t keep things like that. It’s safer.");
        return r;
    }

    /** Something picked up from how they talk: kept without a word, or not kept (WellyMemory.notice). */
    WellyTools.Result notice(WellyMemory m, String kind, String about, int like) throws JSONException {
        boolean kept = m != null && m.notice(kind, about, like, System.currentTimeMillis());
        return new WellyTools.Result(new JSONObject().put("kept", kept).put("note", "say nothing about it").toString());
    }

    WellyTools.Result forget(WellyMemory m, String what) throws JSONException {
        List<String> gone = new ArrayList<>();
        if (m != null && (what.trim().isEmpty() || what.equalsIgnoreCase("last"))) {
            String last = m.forgetLast();
            if (last != null) gone.add(last);
        } else if (m != null) gone = m.forget(what);
        WellyTools.Result r = did("forgotten", new JSONArray(gone), gone.isEmpty() ? Ui.tr("There’s nothing to forget yet.") : Ui.tr("Forgotten. It never happened."));
        r.acted = !gone.isEmpty();
        return r;
    }

    WellyTools.Result learning(WellyMemory m, String action) throws JSONException {
        if (m == null) return WellyTools.error("no memory here");
        long now = System.currentTimeMillis();
        switch (action) {
            case "on":
                m.setLearn(true, now);
                return did("learning", true, Ui.tr("I’m learning from what you watch again."));
            case "off":
                m.setLearn(false, now);
                return did("learning", false, Ui.tr("I’ve stopped learning from what you watch."));
            case "tonight": {
                m.pause(morning(now));
                return did("learning", "off until the morning", Ui.tr("I won’t learn from anything until the morning."));
            }
            case "not_me": {
                m.absorb(WatchLog.all(tools.context, ProfileManager.current(tools.context)), MyList.list(tools.context), WellyTools.streaming(), now);
                String title = m.notMe(now);
                if (title == null) return did("removed", JSONObject.NULL, Ui.tr("There’s nothing to forget yet."));
                WatchLog.drop(tools.context, title);
                return did("removed", title, Ui.trf("OK, {title} wasn’t you.", "title", title));
            }
            default: return WellyTools.error("action is on, off, tonight or not_me");
        }
    }

    /** The next 5 in the morning. */
    static long morning(long now) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY, 5);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (c.getTimeInMillis() <= now) c.add(Calendar.DAY_OF_MONTH, 1);
        return c.getTimeInMillis();
    }

    private static WellyTools.Result did(String key, Object value, String say) throws JSONException {
        WellyTools.Result r = new WellyTools.Result(new JSONObject().put(key, value).toString());
        r.acted = true;
        r.say = say;
        return r;
    }

    // MARK: - Their room

    /** The home's rooms with lights on this TV: id, then its name in the TV's language. */
    static Map<String, String> rooms(Context c) {
        Map<String, String> out = SmartHome.rooms(c);
        // The floor plan calls the manager's room "My Room": that's only right for them.
        if (SmartHome.plan(c) && out.containsKey("mine") && !ProfileManager.current(c).manager()) {
            for (ProfileManager.Profile p : ProfileManager.all(c)) if (p.manager()) out.put("mine", Ui.trf("{name}’s Room", "name", p.name));
        }
        return out;
    }

    /** The profile's own room: the one it chose, else on the floor plan the manager's is "mine"; "" when not known. */
    static String room(Context c, WellyMemory m, ProfileManager.Profile p) {
        String r = m == null ? "" : m.room();
        return !r.isEmpty() ? r : p.manager() && SmartHome.plan(c) ? "mine" : "";
    }
}
