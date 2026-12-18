package dev.mahit.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Continue on any TV: which place another TV offers, and how it is labelled. Pure: no Context, no UI. */
final class Offers {
    static final long WINDOW_MS = 4 * 3600_000L, HEARTBEAT_MS = 30_000L;

    private Offers() {}

    /** Where someone left off; the fields are the Protocol's Place JSON. */
    static final class Place {
        String tv = "", tvName = "", profile = "", role = "", pkg = "", app = "", family = "", title = "", link = "";
        long pos, dur, at;
        boolean playing, exact;

        /** The Not-now key. */
        String key() { return tv + "|" + profile + "|" + titleKey(); }

        /** What Continue Watching hides by: app and title. */
        String titleKey() { return family + "|" + title.toLowerCase(Locale.ROOT); }

        JSONObject json() {
            try {
                return new JSONObject().put("tv", tv).put("tvName", tvName).put("profile", profile).put("role", role)
                        .put("pkg", pkg).put("app", app).put("family", family).put("title", title).put("link", link)
                        .put("pos", pos).put("dur", dur).put("playing", playing).put("at", at).put("exact", exact);
            } catch (Exception e) { throw new IllegalStateException(e); }
        }

        static Place from(JSONObject o) {
            Place p = new Place();
            p.tv = text(o, "tv"); p.tvName = text(o, "tvName"); p.profile = profileKey(text(o, "profile")); p.role = text(o, "role");
            p.pkg = text(o, "pkg"); p.app = text(o, "app"); p.family = text(o, "family"); p.title = text(o, "title");
            p.link = text(o, "link"); p.pos = o.optLong("pos"); p.dur = o.optLong("dur"); p.at = o.optLong("at");
            p.playing = o.optBoolean("playing"); p.exact = o.optBoolean("exact") && Offers.exact(p.family);
            return p;
        }

        /** Android's optString reads a JSON null as "null". */
        private static String text(JSONObject o, String name) { return o.isNull(name) ? "" : o.optString(name); }
    }

    /** Same person across TVs: "Mahit " = "mahit". */
    static String profileKey(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private static final Map<String, String> FAMILY = new HashMap<String, String>();
    private static void fam(String family, String... ids) { for (String id : ids) FAMILY.put(id, family); }
    static {
        // Android packages, then LG webOS ids, then Samsung Tizen ids; "unverified id" = a guess to confirm on the TV.
        fam("netflix", "com.netflix.ninja", "netflix", "11101200001");
        fam("youtube", "com.google.android.youtube.tv", "com.liskovsoft.smarttubetv", "com.liskovsoft.smarttubetv.beta", "youtube.leanback.v4", "111299001912");
        fam("prime", "com.amazon.amazonvideo.livingroom", "amazon", "3201910019365");
        fam("disney", "com.disney.disneyplus", "com.disney.disneyplus-prod", "3201901017640");
        fam("max", "com.wbd.stream", "com.hbo.hbonow", "hbo-max"); // unverified id: hbo-max
        fam("hulu", "com.hulu.livingroomplus", "hulu"); // unverified id: hulu
        fam("plex", "com.plexapp.android", "cdp-30"); // unverified id: cdp-30
        fam("jellyfin", "org.jellyfin.androidtv");
        fam("spotify", "com.spotify.tv.android");
        fam("apple_tv", "com.apple.atve.androidtv.appletv");
        fam("paramount", "com.cbs.ott");
        fam("peacock", "com.peacocktv.peacockandroid");
        fam("crunchyroll", "com.crunchyroll.crunchyroid");
    }

    /** The app's family across makers; an unknown id is its own family. */
    static String family(String pkgOrAppId) {
        String f = FAMILY.get(pkgOrAppId);
        return f != null ? f : pkgOrAppId;
    }

    /** Every id of `family` in the table, or the family itself when the table doesn't know it. */
    static List<String> ids(String family) {
        List<String> out = new ArrayList<String>();
        for (Map.Entry<String, String> e : FAMILY.entrySet()) if (e.getValue().equals(family)) out.add(e.getKey());
        if (out.isEmpty()) out.add(family);
        return out;
    }

    // Families whose position is exact (the TCL check fills this later): one line to add an app.
    private static final Set<String> EXACT = new HashSet<String>();

    static boolean exact(String family) { return EXACT.contains(family); }

    /** The place to offer on this TV, or null. The caller has already filtered the sets for kids and App Lock. */
    static Place pick(List<Place> held, String thisTv, String profileName, String role, Set<String> installedFamilies,
                      Set<String> notNow, Set<String> hidden, long now) {
        if (ProfileManager.GUEST.equals(role)) return null;
        boolean kids = ProfileManager.KIDS.equals(role);
        String me = profileKey(profileName);
        Place best = null;
        for (Place p : held) {
            if (p.tv.equals(thisTv) || !p.profile.equals(me) || ProfileManager.GUEST.equals(p.role)) continue;
            if (kids && !ProfileManager.KIDS.equals(p.role)) continue;
            if (now - p.at > WINDOW_MS) continue; // a playing place keeps `at` fresh by heartbeat
            if (p.dur > 0 && p.pos * 100 >= p.dur * 95) continue;
            if (!installedFamilies.contains(p.family) || notNow.contains(p.key()) || hidden.contains(p.titleKey())) continue;
            if (best == null || p.at > best.at) best = p;
        }
        return best;
    }

    /**
     * Whether whoever is signed in here may receive `p` from another TV (a push, Move back, continue_here): null yes;
     * "nobody" while nobody or Guest is in; "kids" when a kids profile here gets anything but their own place. A grown-up
     * takes a grown-up's or a kid's push (someone sent it on purpose; App Lock and passcodes still apply).
     */
    static String mayReceive(Place p, String hereName, String hereRole) {
        if (hereRole == null || hereRole.isEmpty() || ProfileManager.GUEST.equals(hereRole)) return "nobody";
        if (!ProfileManager.KIDS.equals(hereRole)) return null;
        return ProfileManager.KIDS.equals(p.role) && p.profile.equals(profileKey(hereName)) ? null : "kids";
    }

    // MARK: - Not now (kept in the profile's own preferences)

    /** Longer than this between two reports of a show (heartbeats come every 30 s) is another sitting. */
    static final long SITTING_MS = 10 * 60_000L;
    private static final int MAX_NOT_NOW = 50;

    /** A dismissed place: its key, and its `at` and `playing` as last seen in the sitting it was dismissed in. */
    static final class NotNow {
        final String key;
        long at;
        boolean playing;

        NotNow(String key, long at, boolean playing) {
            this.key = key;
            this.at = at;
            this.playing = playing;
        }
    }

    /** `p` dismissed: one entry per key, the newest last, at most 50. */
    static List<NotNow> dismiss(List<NotNow> l, Place p) {
        List<NotNow> out = new ArrayList<NotNow>();
        for (NotNow n : l) if (!n.key.equals(p.key())) out.add(n);
        out.add(new NotNow(p.key(), p.at, p.playing));
        while (out.size() > MAX_NOT_NOW) out.remove(0);
        return out;
    }

    /**
     * Adds to `out` the keys of `held` still dismissed. A newer report of the same sitting (within 10 minutes, and not
     * paused turning to playing) keeps it dismissed and is followed; played again after a pause, or a gap over 10
     * minutes, brings it back and its entry goes. True when `l` changed.
     */
    static boolean sift(List<NotNow> l, List<Place> held, Set<String> out) {
        boolean changed = false;
        for (Place p : held) {
            for (Iterator<NotNow> it = l.iterator(); it.hasNext(); ) {
                NotNow n = it.next();
                if (!n.key.equals(p.key())) continue;
                if (p.at <= n.at) {
                    out.add(n.key);
                } else if (p.at - n.at <= SITTING_MS && (n.playing || !p.playing)) {
                    n.at = p.at;
                    n.playing = p.playing;
                    out.add(n.key);
                    changed = true;
                } else {
                    it.remove();
                    changed = true;
                }
            }
        }
        return changed;
    }

    static String save(List<NotNow> l) {
        JSONArray a = new JSONArray();
        try {
            for (NotNow n : l) a.put(new JSONObject().put("key", n.key).put("at", n.at).put("playing", n.playing));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return a.toString();
    }

    static List<NotNow> notNow(String saved) {
        List<NotNow> out = new ArrayList<NotNow>();
        try {
            JSONArray a = new JSONArray(saved == null || saved.isEmpty() ? "[]" : saved);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null && !o.optString("key").isEmpty()) out.add(new NotNow(o.optString("key"), o.optLong("at"), o.optBoolean("playing")));
            }
        } catch (JSONException e) {
            return new ArrayList<NotNow>();
        }
        return out;
    }

    /** Tell the other TVs when something changed, or every 30 s while playing. */
    static boolean shouldSend(Place last, Place now) {
        if (last == null) return true;
        if (last.playing != now.playing || !last.family.equals(now.family) || !last.title.equals(now.title)) return true;
        return now.playing && now.at - last.at >= HEARTBEAT_MS;
    }

    /** {pattern, title-or-app, time-left-or-null}; the caller translates the pattern and adds "· {time} left". */
    static String[] label(Place p) {
        boolean titled = !p.title.isEmpty();
        String left = null;
        if (p.exact && p.dur > 0 && p.pos >= 0 && p.pos <= p.dur) {
            long s = (p.dur - p.pos) / 1000, h = s / 3600, m = s / 60 % 60;
            left = h > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s % 60) : String.format(Locale.ROOT, "%d:%02d", m, s % 60);
        }
        return new String[]{titled ? "Continue {title}" : "Continue in {app}", titled ? p.title : (p.app.isEmpty() ? p.family : p.app), left};
    }
}
