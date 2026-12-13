package io.freemytv;

import org.json.JSONArray;
import org.json.JSONObject;

/** InSight (WellyTools.insight): who made the music, read from TMDB's crew lists. */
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
        System.out.println("InsightTest: passed");
    }
}
