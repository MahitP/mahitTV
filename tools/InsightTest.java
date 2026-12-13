package io.freemytv;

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
        System.out.println("InsightTest: passed");
    }
}
