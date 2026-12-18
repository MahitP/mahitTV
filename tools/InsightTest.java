package dev.mahit.tv;

import org.json.JSONArray;
import org.json.JSONObject;

/** InSight (WellyTools.insight): the music credits; Catch Me Up (catch_up): what to recap, never what's next. */
public class InsightTest {
    private static void ok(boolean v, String m) { if (!v) throw new AssertionError(m); }

    private static JSONArray crew(String list) throws Exception {
        return new JSONObject("{\"crew\":" + list + "}").getJSONArray("crew");
    }

    public static void main(String[] args) throws Exception {
        // A film's credits: one job each, the director left out, the composer named once.
        JSONArray film = crew("[{\"name\":\"A Director\",\"job\":\"Director\"},"
                + "{\"name\":\"Hans Zimmer\",\"job\":\"Original Music Composer\"},"
                + "{\"name\":\"Hans Zimmer\",\"job\":\"Original Music Composer\"},"
                + "{\"name\":\"Sue Super\",\"job\":\"Music Supervisor\"}]");
        JSONArray m = WellyTools.musicCredits(film);
        ok(m.length() == 2, "film: composer and supervisor, once each: " + m);
        ok(m.getJSONObject(0).getString("name").equals("Hans Zimmer") && m.getJSONObject(1).getString("job").equals("Music Supervisor"), "film order");
        // A show's aggregate credits: a person's jobs in a list.
        JSONArray show = crew("[{\"name\":\"Ramin\",\"jobs\":[{\"job\":\"Original Music Composer\"},{\"job\":\"Producer\"}]},"
                + "{\"name\":\"Writer\",\"jobs\":[{\"job\":\"Writer\"}]}]");
        m = WellyTools.musicCredits(show);
        ok(m.length() == 1 && m.getJSONObject(0).getString("name").equals("Ramin"), "show: the composer only: " + m);
        ok(WellyTools.musicCredits(null).length() == 0, "no crew");
        // Catch Me Up: before S2 E5 → S2 up to E4; before S3 E1 → all of S2; S1 E1 or no season → nothing.
        ok(java.util.Arrays.equals(WellyTools.catchUpRange(2, 5), new int[] {2, 4}), "mid-season");
        ok(java.util.Arrays.equals(WellyTools.catchUpRange(3, 1), new int[] {2, Integer.MAX_VALUE}), "a new season: the last one whole");
        ok(java.util.Arrays.equals(WellyTools.catchUpRange(3, 0), new int[] {2, Integer.MAX_VALUE}), "episode unknown: the season before");
        ok(WellyTools.catchUpRange(1, 1)[0] == 0 && WellyTools.catchUpRange(0, 4)[0] == 0, "nothing before, or no season");
        ok(WatchNext.leading("2") == 2 && WatchNext.leading("12A") == 12 && WatchNext.leading("") == 0 && WatchNext.leading(null) == 0
                && WatchNext.leading("Special") == 0, "display numbers");
        // Family Pick: genres two or more share come first; a show's genre turned into a film's.
        java.util.Map<Integer, Integer> a = new java.util.HashMap<>(), b = new java.util.HashMap<>(), c = new java.util.HashMap<>();
        a.put(28, 3); a.put(35, 1); a.put(27, 5);   // action, comedy, horror (only a likes horror)
        b.put(35, 2); b.put(28, 1);
        c.put(35, 1); c.put(878, 4);
        java.util.List<Integer> g = WellyTools.sharedGenres(java.util.Arrays.asList(a, b, c));
        ok(g.equals(java.util.Arrays.asList(35, 28)), "shared: comedy (3 people), action (2), not horror or sci-fi: " + g);
        g = WellyTools.sharedGenres(java.util.Arrays.asList(a, new java.util.HashMap<Integer, Integer>()));
        ok(g.get(0) == 27 && g.size() == 3, "nothing shared: one profile's taste, most watched first: " + g);
        ok(WellyTools.sharedGenres(new java.util.ArrayList<java.util.Map<Integer, Integer>>()).isEmpty(), "no tastes");
        ok(WellyTools.movieGenre(10759, true) == 28 && WellyTools.movieGenre(9648, true) == 9648 && WellyTools.movieGenre(10765, true) == 14
                && WellyTools.movieGenre(10762, true) == 0 && WellyTools.movieGenre(27, false) == 27, "show genres as film genres");
        // The Top Shelf's trailer: a YouTube Trailer, official first, then a Teaser; never a Featurette or another site.
        JSONArray videos = new JSONObject("{\"v\":[{\"site\":\"YouTube\",\"type\":\"Featurette\",\"key\":\"feat123\",\"official\":true},"
                + "{\"site\":\"Vimeo\",\"type\":\"Trailer\",\"key\":\"vimeo12\",\"official\":true},"
                + "{\"site\":\"YouTube\",\"type\":\"Teaser\",\"key\":\"teaser1\",\"official\":true},"
                + "{\"site\":\"YouTube\",\"type\":\"Trailer\",\"key\":\"fanmade\",\"official\":false},"
                + "{\"site\":\"YouTube\",\"type\":\"Trailer\",\"key\":\"real_Tr-1\",\"official\":true}]}").getJSONArray("v");
        ok("real_Tr-1".equals(TrailerView.pickTrailer(videos)), "trailer: the official one");
        ok("".equals(TrailerView.pickTrailer(new JSONObject("{\"v\":[{\"site\":\"YouTube\",\"type\":\"Clip\",\"key\":\"clip123\"}]}").getJSONArray("v"))), "trailer: none");
        ok("".equals(TrailerView.pickTrailer(new JSONObject("{\"v\":[{\"site\":\"YouTube\",\"type\":\"Trailer\",\"key\":\"x');alert(1)//\"}]}").getJSONArray("v"))), "trailer: an odd id");
        ok(TrailerView.page("real_Tr-1").contains("videoId:'real_Tr-1'"), "trailer page");
        boolean refused = false;
        try { TrailerView.page("a'b"); } catch (IllegalArgumentException e) { refused = true; }
        ok(refused, "trailer page: only a plain id");
        // SmartTube takes YouTube's video links only, not the app's home or other sites.
        ok(TrailerView.youTubeVideo("https://www.youtube.com/watch?v=LY19rHKAaAg") && TrailerView.youTubeVideo("https://youtu.be/LY19rHKAaAg")
                && TrailerView.youTubeVideo("https://m.youtube.com/shorts/abc123"), "youtube video links");
        ok(!TrailerView.youTubeVideo("https://www.youtube.com/") && !TrailerView.youTubeVideo("https://www.youtube.com.evil.com/watch?v=x")
                && !TrailerView.youTubeVideo("https://www.netflix.com/title/1") && !TrailerView.youTubeVideo(null), "not youtube videos");
        // The US rating a Kids profile goes by: a film's first certification that isn't empty, a show's rating; else none.
        ok("PG".equals(WellyTools.usRating(new JSONObject("{\"results\":[{\"iso_3166_1\":\"DE\",\"release_dates\":[{\"certification\":\"16\"}]},"
                + "{\"iso_3166_1\":\"US\",\"release_dates\":[{\"certification\":\"\"},{\"certification\":\"PG\"}]}]}"))), "film rating");
        ok("TV-MA".equals(WellyTools.usRating(new JSONObject("{\"results\":[{\"iso_3166_1\":\"US\",\"rating\":\"TV-MA\"}]}"))), "show rating");
        ok("".equals(WellyTools.usRating(new JSONObject("{\"results\":[{\"iso_3166_1\":\"DE\",\"rating\":\"6\"}]}")))
                && "".equals(WellyTools.usRating(new JSONObject("{}"))), "no US rating");
        // A team named by its city, its short name or a word of its whole name; the game from that team's side.
        JSONArray teams = new JSONArray("[{\"team\":{\"id\":\"13\",\"displayName\":\"Los Angeles Lakers\",\"shortDisplayName\":\"Lakers\",\"abbreviation\":\"LAL\",\"location\":\"Los Angeles\"}},"
                + "{\"team\":{\"id\":\"12\",\"displayName\":\"LA Clippers\",\"shortDisplayName\":\"Clippers\",\"abbreviation\":\"LAC\",\"location\":\"LA\"}}]");
        ok(WellyTools.matchTeam(teams, "the Lakers").optString("id").equals("13") && WellyTools.matchTeam(teams, "lac").optString("id").equals("12"), "team by name");
        ok(WellyTools.matchTeam(teams, "Angeles").optString("id").equals("13") && WellyTools.matchTeam(teams, "Celtics") == null, "team by a word, or none");
        JSONObject event = new JSONObject("{\"date\":\"2026-12-15T03:00Z\",\"name\":\"New Orleans at Los Angeles\",\"competitions\":[{\"competitors\":["
                + "{\"id\":\"13\",\"homeAway\":\"home\",\"winner\":true,\"score\":{\"displayValue\":\"111\"},\"team\":{\"displayName\":\"Los Angeles Lakers\"}},"
                + "{\"id\":\"3\",\"homeAway\":\"away\",\"winner\":false,\"score\":{\"displayValue\":\"103\"},\"team\":{\"displayName\":\"New Orleans Pelicans\"}}]}]}");
        JSONObject game = (JSONObject) WellyTools.game(event, "13");
        ok(game.optBoolean("won") && game.optBoolean("home") && game.optString("their_score").equals("111") && game.optString("other_score").equals("103")
                && game.optString("against").equals("New Orleans Pelicans"), "the game, from their side: " + game);
        ok(WellyTools.game(null, "13") == JSONObject.NULL, "no game");
        // The last game and the next one, whichever way ESPN lists them (soccer: newest first).
        String post = "\",\"status\":{\"type\":{\"state\":\"post\"}}}", pre = "\",\"status\":{\"type\":{\"state\":\"pre\"}}}";
        JSONArray season = new JSONArray("[{\"date\":\"2026-12-13T14:00Z" + post + ",{\"date\":\"2026-12-06T16:30Z" + post
                + ",{\"date\":\"2026-12-27T19:00Z" + pre + ",{\"date\":\"2026-12-20T16:30Z" + pre + "]");
        ok(WellyTools.nearest(season, true).optString("date").startsWith("2026-12-13") && WellyTools.nearest(season, false).optString("date").startsWith("2026-12-20")
                && WellyTools.nearest(new JSONArray(), true) == null, "the last game and the next");
        // Wikipedia: the edition for the TV's language, and what Welly says without an AI.
        ok(WellyTools.wikiLanguage("zh-TW").equals("zh") && WellyTools.wikiLanguage("pt").equals("pt") && WellyTools.wikiLanguage("").equals("en"), "wiki editions");
        ok(WellyTools.firstSentences("Tom Hanks is an actor. He was born in 1956. He won two Oscars.", 2).equals("Tom Hanks is an actor. He was born in 1956."), "two sentences");
        ok(WellyTools.firstSentences("No full stop here", 2).equals("No full stop here"), "no sentence end");
        System.out.println("InsightTest: passed");
    }
}
