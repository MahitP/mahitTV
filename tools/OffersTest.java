package dev.mahit.tv;

import java.util.*;

/** Offers: which place another TV offers, family matching across makers, labels, when to send. */
public final class OffersTest {
    private static final long H = 3600_000L, NOW = 100 * H;
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static Offers.Place p(String tv, String profile, String family, String title, long at) {
        Offers.Place p = new Offers.Place();
        p.tv = tv; p.tvName = tv; p.profile = Offers.profileKey(profile); p.role = ProfileManager.STANDARD;
        p.family = family; p.pkg = family; p.app = family; p.title = title;
        p.pos = 1000; p.dur = 10000; p.at = at;
        return p;
    }

    private static Set<String> set(String... s) { return new HashSet<String>(Arrays.asList(s)); }

    private static Offers.Place pick(List<Offers.Place> l, String role, Set<String> inst, Set<String> notNow, Set<String> hidden) {
        return Offers.pick(l, "me", "Mahit", role, inst, notNow, hidden, NOW);
    }

    private static Offers.Place pick(List<Offers.Place> l) {
        return pick(l, ProfileManager.STANDARD, set("netflix", "youtube"), set(), set());
    }

    public static void main(String[] args) throws Exception {
        List<Offers.Place> l = new ArrayList<Offers.Place>();
        l.add(p("a", "mahit", "netflix", "Old", NOW - 2 * H));
        l.add(p("b", "mahit", "youtube", "New", NOW - H));
        check("New".equals(pick(l).title), "newestWins");

        l.clear(); l.add(p("a", "mahit", "netflix", "X", NOW - 4 * H));
        check(pick(l) != null, "4 h exactly still offered");
        l.clear(); l.add(p("a", "mahit", "netflix", "X", NOW - 4 * H - 1));
        check(pick(l) == null, "fourHoursThenGone");

        Offers.Place pl = p("a", "mahit", "netflix", "X", NOW - 10_000);
        pl.playing = true;
        l.clear(); l.add(pl);
        check(pick(l) != null, "playingStillOffered: fresh heartbeat");
        pl.at = NOW - 5 * H;
        check(pick(l) == null, "playing with no heartbeat for 5 h is gone");

        Offers.Place fin = p("a", "mahit", "netflix", "X", NOW - H);
        fin.pos = 9500;
        l.clear(); l.add(fin);
        check(pick(l) == null, "finishedNotOffered: 95 %");
        fin.pos = 9400;
        check(pick(l) != null, "94 % offered");
        fin.dur = 0; fin.pos = 99999;
        check(pick(l) != null, "unknown duration passes");

        l.clear(); l.add(p("a", "Mahit ", "netflix", "X", NOW - H));
        check(Offers.profileKey("  Mahit   B ").equals("mahit b"), "profileKey collapses");
        check(pick(l) != null, "nameNormalised");

        l.clear(); l.add(p("a", "mahit", "netflix", "X", NOW - H));
        check(pick(l, ProfileManager.GUEST, set("netflix"), set(), set()) == null, "guestNever");

        Offers.Place k = p("a", "mahit", "netflix", "Kid", NOW - H); k.role = ProfileManager.KIDS;
        Offers.Place adult = p("a", "mahit", "netflix", "Adult", NOW - 1000);
        l.clear(); l.add(k); l.add(adult);
        check("Adult".equals(pick(l).title), "standard sees newest");
        check("Kid".equals(pick(l, ProfileManager.KIDS, set("netflix"), set(), set()).title), "kidsOnlyKids");
        l.remove(k);
        check(pick(l, ProfileManager.KIDS, set("netflix"), set(), set()) == null, "kids never get an adult place");

        l.clear(); l.add(p("a", "mahit", "netflix", "X", NOW - H));
        check(pick(l, ProfileManager.STANDARD, set("youtube"), set(), set()) == null, "notInstalledNotOffered");

        check("netflix".equals(Offers.family("com.netflix.ninja")), "netflix android");
        check("netflix".equals(Offers.family("netflix")), "netflix lg");
        check("netflix".equals(Offers.family("11101200001")), "netflix samsung");
        check("youtube".equals(Offers.family("com.liskovsoft.smarttubetv")), "smarttube is youtube");
        check("youtube".equals(Offers.family("com.google.android.youtube.tv")), "youtube android");
        check("com.unknown.app".equals(Offers.family("com.unknown.app")), "unknown maps to itself");

        Offers.Place n = p("a", "mahit", "netflix", "The Show", NOW - H);
        l.clear(); l.add(n);
        check(pick(l, ProfileManager.STANDARD, set("netflix"), set(n.key()), set()) == null, "notNowSticks");
        check(n.key().equals("a|mahit|netflix|the show"), "key format");
        check(pick(l, ProfileManager.STANDARD, set("netflix"), set(), set(n.titleKey())) == null, "hidden");
        check(n.titleKey().equals("netflix|the show"), "titleKey");

        l.clear(); l.add(p("me", "mahit", "netflix", "X", NOW - H));
        check(pick(l) == null, "ownTvNotOffered");
        l.clear(); l.add(p("a", "other", "netflix", "X", NOW - H));
        check(pick(l) == null, "other person never");

        Offers.Place s = p("a", "mahit", "netflix", "X", 100_000);
        s.playing = true;
        Offers.Place t = p("a", "mahit", "netflix", "X", 100_000);
        t.playing = true;
        check(!Offers.shouldSend(s, t), "same state, soon: no");
        t.at = 129_999;
        check(!Offers.shouldSend(s, t), "29.9 s: no");
        t.at = 130_000;
        check(Offers.shouldSend(s, t), "30 s while playing: yes");
        t.at = 125_000; t.playing = false;
        check(Offers.shouldSend(s, t), "state change");
        t.playing = true; t.family = "youtube";
        check(Offers.shouldSend(s, t), "app change");
        check(Offers.shouldSend(null, s), "first one");
        s.playing = false;
        Offers.Place u = p("a", "mahit", "netflix", "X", 100_000 + 60_000);
        check(!Offers.shouldSend(s, u), "paused: no heartbeat");

        Offers.Place lb = p("a", "mahit", "netflix", "The Show", NOW);
        lb.pos = 3_723_000; lb.dur = 7_200_000;
        String[] a = Offers.label(lb);
        check("Continue {title}".equals(a[0]) && "The Show".equals(a[1]) && a[2] == null, "labelNoTimeUnlessExact");
        lb.exact = true;
        check("57:57".equals(Offers.label(lb)[2]), "time left M:SS");
        lb.dur = 14_400_000;
        check("2:57:57".equals(Offers.label(lb)[2]), "time left H:MM:SS");
        lb.title = "";
        a = Offers.label(lb);
        check("Continue in {app}".equals(a[0]) && "netflix".equals(a[1]), "no title: app");
        check(!Offers.exact("netflix") && !Offers.exact("") && !Offers.exact("com.unknown"), "no app is exact until a TV showed it");

        Offers.Place rt = Offers.Place.from(new org.json.JSONObject(n.json().toString()));
        check(rt.key().equals(n.key()) && rt.at == n.at && rt.dur == n.dur, "json round trip");

        org.json.JSONObject wire = new org.json.JSONObject("{\"tv\":\"a\",\"profile\":\" Mahit  P \",\"family\":\"netflix\",\"title\":null,\"link\":null,\"exact\":true}");
        Offers.Place w = Offers.Place.from(wire);
        check(w.profile.equals("mahit p"), "a profile from the wire is normalised");
        check(w.title.isEmpty() && w.link.isEmpty() && w.app.isEmpty(), "null is no text");
        check(!w.exact, "exact only where this TV knows the app is");

        notNow();
        receive();

        System.out.println("OffersTest: " + checks + " checks passed");
    }

    private static Set<String> sift(List<Offers.NotNow> l, Offers.Place... held) {
        Set<String> out = new HashSet<String>();
        Offers.sift(l, Arrays.asList(held), out);
        return out;
    }

    /** Who here may receive a place another TV sends (a push, Move back, continue_here). */
    private static void receive() {
        Offers.Place grown = p("a", "mahit", "netflix", "X", NOW), kid = p("a", "Alex", "netflix", "Y", NOW);
        kid.role = ProfileManager.KIDS;
        check("nobody".equals(Offers.mayReceive(grown, "", "")), "nobody signed in here");
        check("nobody".equals(Offers.mayReceive(grown, "Guest", ProfileManager.GUEST)), "Guest here takes no push");
        check(Offers.mayReceive(kid, " alex ", ProfileManager.KIDS) == null, "a kid takes their own place");
        check("kids".equals(Offers.mayReceive(grown, "Alex", ProfileManager.KIDS)), "a kid never gets a grown-up's");
        check("kids".equals(Offers.mayReceive(kid, "Sam", ProfileManager.KIDS)), "nor another kid's");
        Offers.Place grownAlex = p("a", "Alex", "netflix", "Z", NOW);
        check("kids".equals(Offers.mayReceive(grownAlex, "Alex", ProfileManager.KIDS)), "the same name, not a kids profile there");
        check(Offers.mayReceive(grown, "Mahit", ProfileManager.STANDARD) == null && Offers.mayReceive(kid, "Mahit", ProfileManager.MANAGER) == null,
                "a grown-up takes a grown-up's or a kid's push");
    }

    /** R13: Not now stays through the same sitting and ends when the show is played again. */
    private static void notNow() {
        long M = 60_000L;
        Offers.Place paused = p("a", "mahit", "netflix", "X", NOW - H);
        List<Offers.NotNow> l = Offers.dismiss(new ArrayList<Offers.NotNow>(), paused);
        check(sift(l, paused).contains(paused.key()), "dismissed: not offered");
        check(pick(Arrays.asList(paused), ProfileManager.STANDARD, set("netflix"), sift(l, paused), set()) == null, "pick leaves it out");
        Offers.Place older = p("a", "mahit", "netflix", "X", NOW - 2 * H);
        check(sift(l, older).contains(older.key()), "an older report of it stays dismissed");
        Offers.Place again = p("a", "mahit", "netflix", "X", NOW - H + M);
        again.playing = true;
        check(sift(l, again).isEmpty() && l.isEmpty(), "paused, then playing again: back, and forgotten");

        l = Offers.dismiss(new ArrayList<Offers.NotNow>(), paused);
        Offers.Place still = p("a", "mahit", "netflix", "X", NOW - H + 5 * M);
        check(sift(l, still).contains(still.key()) && l.size() == 1, "paused, then a later paused report: still dismissed");
        Offers.Place late = p("a", "mahit", "netflix", "X", NOW - H + 16 * M);
        check(sift(l, late).isEmpty() && l.isEmpty(), "paused, the next report over 10 minutes later: back");

        Offers.Place play = p("a", "mahit", "netflix", "X", NOW - H);
        play.playing = true;
        l = Offers.dismiss(new ArrayList<Offers.NotNow>(), play);
        Offers.Place beat = p("a", "mahit", "netflix", "X", NOW - H + M / 2);
        beat.playing = true;
        check(sift(l, beat).contains(beat.key()) && l.get(0).at == beat.at, "a heartbeat of the same sitting: still dismissed, followed");
        Offers.Place stop = p("a", "mahit", "netflix", "X", NOW - H + 9 * M);
        check(sift(l, stop).contains(stop.key()) && !l.get(0).playing, "that sitting's pause: still dismissed");
        Offers.Place later = p("a", "mahit", "netflix", "X", NOW - H + 30 * M);
        later.playing = true;
        check(sift(l, later).isEmpty() && l.isEmpty(), "played again after the pause: back");

        l = Offers.dismiss(new ArrayList<Offers.NotNow>(), play);
        Offers.Place gap = p("a", "mahit", "netflix", "X", NOW - H + 11 * M);
        gap.playing = true;
        check(sift(l, gap).isEmpty(), "more than 10 minutes to the next report: another sitting");

        l = Offers.dismiss(new ArrayList<Offers.NotNow>(), play);
        Offers.Place other = p("b", "mahit", "netflix", "X", NOW);
        check(sift(l, other).isEmpty() && l.size() == 1, "another TV's place is another key; the dismissal is kept");

        l = new ArrayList<Offers.NotNow>();
        for (int i = 0; i < 51; i++) l = Offers.dismiss(l, p("a", "mahit", "netflix", "T" + i, NOW - H + i));
        check(l.size() == 50 && l.get(0).key.endsWith("|t1") && l.get(49).key.endsWith("|t50"), "at most 50, oldest out");
        l = Offers.dismiss(l, p("a", "mahit", "netflix", "T5", NOW));
        check(l.size() == 50 && l.get(49).at == NOW, "dismissed again: one entry, the newest");
        List<Offers.NotNow> back = Offers.notNow(Offers.save(l));
        check(back.size() == 50 && back.get(49).key.equals(l.get(49).key) && back.get(49).at == NOW, "saved and read back");
        check(Offers.notNow("").isEmpty() && Offers.notNow("not json").isEmpty() && Offers.notNow(null).isEmpty(), "nothing saved");
    }
}
