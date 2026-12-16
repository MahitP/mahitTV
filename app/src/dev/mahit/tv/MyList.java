package dev.mahit.tv;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * My List: titles a profile wants to watch, newest first, in its own preferences beside WatchLog (nothing for Guest).
 * Welly adds, removes and lists them (my_list); the Top Shelf mixes them in with "On My List", as Trakt's watchlist.
 */
final class MyList {
    private MyList() {}

    static final int MAX = 40;
    private static final String KEY = "myList";

    static synchronized List<Recs.Pick> list(Context c) {
        List<Recs.Pick> out = new ArrayList<>();
        ProfileManager.Profile p = ProfileManager.current(c);
        if (p.guest()) return out;
        try {
            JSONArray a = new JSONArray(ProfileManager.prefs(c, p).getString(KEY, "[]"));
            for (int i = 0; i < a.length(); i++) {
                out.add(pick(a.getJSONObject(i)));
            }
        } catch (Exception e) {
            AppLog.w("my list: " + e.getMessage());
        }
        return out;
    }

    static Recs.Pick pick(JSONObject o) {
        Recs.Pick k = new Recs.Pick();
        k.id = o.optInt("id");
        k.kind = o.optString("kind", "movie");
        k.title = o.optString("title");
        k.year = o.optString("year");
        k.backdrop = o.optString("backdrop");
        k.pkg = o.isNull("pkg") ? null : o.optString("pkg", null);
        k.service = o.optString("service", null);
        k.link = o.optString("link", null);
        k.overview = o.optString("overview");
        k.cert = o.optString("cert");   // without it a child wouldn't see their own list (Kids.sees)
        return k;
    }

    static JSONObject json(Recs.Pick k) throws org.json.JSONException {
        return new JSONObject().put("id", k.id).put("kind", k.kind).put("title", k.title).put("year", k.year)
                .put("backdrop", k.backdrop).put("pkg", k.pkg == null ? JSONObject.NULL : k.pkg).put("service", k.service)
                .put("link", k.link).put("overview", k.overview == null ? "" : WellyTools.cut(k.overview, 300)).put("cert", k.cert);
    }

    static synchronized boolean has(Context c, int id) {
        for (Recs.Pick k : list(c)) if (k.id == id) return true;
        return false;
    }

    /** Adds it first (or moves it there); false for Guest. */
    static synchronized boolean add(Context c, Recs.Pick k) {
        if (ProfileManager.current(c).guest() || k == null || k.id <= 0) return false;
        List<Recs.Pick> all = list(c);
        for (int i = all.size() - 1; i >= 0; i--) if (all.get(i).id == k.id) all.remove(i);
        all.add(0, k);
        while (all.size() > MAX) all.remove(all.size() - 1);
        save(c, all);
        return true;
    }

    /** Takes it off; the one taken off, or null when it wasn't there. */
    static synchronized Recs.Pick remove(Context c, int id) {
        List<Recs.Pick> all = list(c);
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id == id) {
                Recs.Pick gone = all.remove(i);
                save(c, all);
                return gone;
            }
        }
        return null;
    }

    private static void save(Context c, List<Recs.Pick> all) {
        JSONArray a = new JSONArray();
        try {
            for (Recs.Pick k : all) a.put(json(k));
        } catch (Exception e) {
            AppLog.w("my list: " + e.getMessage());
            return;
        }
        ProfileManager.prefs(c, ProfileManager.current(c)).edit().putString(KEY, a.toString()).apply();
    }
}
