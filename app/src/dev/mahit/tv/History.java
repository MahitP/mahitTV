package dev.mahit.tv;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Watch history brought in from Netflix or YouTube (couch-tv #16, `tools/import_history.py`): a summary per profile and
 * service in files/history/<profile>~<service>.json, through the photo inbox. Welly's prompt reads it (`prompt`), and
 * the home screen's picks leave out what was watched (`watched`). It never leaves the TV but inside Welly's prompt.
 */
final class History {
    private History() {}

    static final String PREFIX = "history~";
    static final int MAX_BYTES = 64 * 1024, KEEP = 60;
    private static final String[] SERVICES = {"netflix", "youtube"};

    /** One profile's summary: shows (by episodes watched), films (newest first), YouTube channels (by videos). */
    static final class Taste {
        final List<String> shows = new ArrayList<>(), movies = new ArrayList<>(), channels = new ArrayList<>();

        boolean isEmpty() {
            return shows.isEmpty() && movies.isEmpty() && channels.isEmpty();
        }
    }

    static File dir(Context c) {
        return new File(c.getFilesDir(), "history");
    }

    /** What the inbox does with `history~<profile>~<service>.json` or `history~<profile>~clear`; false: not valid. */
    static boolean accept(Context c, File sent, String name) throws IOException {
        String part = name.substring(PREFIX.length());
        File d = dir(c);
        if (part.matches("[A-Za-z0-9_-]{1,40}~clear")) {
            String profile = part.substring(0, part.length() - "~clear".length());
            File[] mine = d.listFiles((x, n) -> n.startsWith(profile + "~"));
            if (mine != null) for (File f : mine) f.delete();
            return true;
        }
        if (!part.matches("[A-Za-z0-9_-]{1,40}~(netflix|youtube)\\.json") || sent.length() > MAX_BYTES) return false;
        if (!d.isDirectory() && !d.mkdirs()) return false;
        File tmp = new File(d, "." + part + "." + android.os.Process.myPid());
        Files.copy(sent.toPath(), tmp.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        if (!tmp.renameTo(new File(d, part))) tmp.delete();
        return true;
    }

    /** The profile's summary from every service sent; empty when none was. */
    static Taste load(Context c, String profile) {
        Taste t = new Taste();
        for (String service : SERVICES) {
            File f = new File(dir(c), profile + "~" + service + ".json");
            if (!f.isFile() || f.length() > MAX_BYTES) continue;
            try {
                parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8), t);
            } catch (IOException | JSONException | RuntimeException e) {
                AppLog.w("history: " + f.getName() + ": " + e.getMessage());
            }
        }
        return t;
    }

    /** When the profile's newest import came; 0 without one. */
    static long when(Context c, String profile) {
        long at = 0;
        for (String service : SERVICES) at = Math.max(at, new File(dir(c), profile + "~" + service + ".json").lastModified());
        return at;
    }

    static void parse(String json, Taste into) throws JSONException {
        JSONObject o = new JSONObject(json);
        titles(o.optJSONArray("shows"), into.shows);
        titles(o.optJSONArray("movies"), into.movies);
        titles(o.optJSONArray("channels"), into.channels);
    }

    private static void titles(JSONArray a, List<String> into) {
        if (a == null) return;
        for (int i = 0; i < a.length() && into.size() < KEEP; i++) {
            JSONObject o = a.optJSONObject(i);
            String t = o == null ? "" : Glance.plain(o.optString("title"), 80);
            if (!t.isEmpty() && !into.contains(t)) into.add(t);
        }
    }

    /** Lower-case titles watched (shows and films), to leave out of picks: compared by Recs.franchise. */
    static Set<String> watched(Taste t) {
        Set<String> out = new HashSet<>();
        for (String s : t.shows) out.add(s.toLowerCase(Locale.ROOT));
        for (String s : t.movies) out.add(s.toLowerCase(Locale.ROOT));
        return out;
    }

    /**
     * The line Welly's prompt gets: only the YouTube channels. The shows and films stay on the TV, in the diary that
     * Taste sums up (design §5: the full list of what they watched never goes out).
     */
    static String prompt(Taste t) {
        if (t.channels.isEmpty()) return "";
        StringBuilder s = new StringBuilder();
        list(s, "YouTube channels they watch most (imported): ", t.channels, 10);
        return s.toString();
    }

    private static void list(StringBuilder s, String head, List<String> l, int max) {
        if (l.isEmpty()) return;
        s.append(head);
        for (int i = 0; i < l.size() && i < max; i++) s.append(i == 0 ? "" : "; ").append(l.get(i));
        s.append('\n');
    }
}
