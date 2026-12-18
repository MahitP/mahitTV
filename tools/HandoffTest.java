package dev.mahit.tv;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Handoff's pure parts: requests, what's playing, held places, who may take, the pairing host, trusting a sender. */
public final class HandoffTest {
    private static int checks;
    private static final long NOW = 1_800_000_000_000L;
    private static final SecureRandom RANDOM = new SecureRandom();

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static TvHome tv() throws Exception {
        File d = java.nio.file.Files.createTempDirectory("handoff").toFile();
        d.deleteOnExit();
        return TvHome.at(d);
    }

    private static Offers.Place place(String tv, String profile, String family, String title, long at) {
        Offers.Place p = new Offers.Place();
        p.tv = tv; p.profile = profile; p.role = ProfileManager.STANDARD; p.family = family; p.title = title; p.at = at;
        return p;
    }

    static void heads() {
        String[] h = Handoff.parseHead("POST /handoff/msg?x=1 HTTP/1.1\r\nHost: a\r\n\r\n");
        check(h[0].equals("POST") && h[1].equals("/handoff/msg"), "method and path, the query left out");
        for (String bad : new String[] {null, "", "\r\n\r\n", "GET\r\n\r\n", "GET /x\r\n\r\n", "GET /x SPDY/3\r\n\r\n", "GET x HTTP/1.1\r\n\r\n"}) {
            check(Handoff.parseHead(bad) == null, "not a request: " + bad);
        }
        check("hello".equals(Handoff.route("GET", "/handoff/hello")), "hello");
        check("pair/start".equals(Handoff.route("POST", "/handoff/pair/start")) && "pair/1".equals(Handoff.route("POST", "/handoff/pair/1"))
                && "pair/2".equals(Handoff.route("POST", "/handoff/pair/2")) && "msg".equals(Handoff.route("POST", "/handoff/msg")), "posts");
        check("options".equals(Handoff.route("OPTIONS", "/handoff/msg")), "a browser's question first");
        check(Handoff.route("GET", "/handoff/msg") == null && Handoff.route("POST", "/handoff/hello") == null
                && Handoff.route("POST", "/handoff/pair/3") == null && Handoff.route("GET", "/") == null && Handoff.route("OPTIONS", "/") == null, "nothing else");
        check(Handoff.bodyLength("POST / HTTP/1.1\r\nContent-Length: 65536\r\n\r\n") == 65536, "64 KB fits");
        check(Handoff.bodyLength("POST / HTTP/1.1\r\nContent-Length: 65537\r\n\r\n") == -1, "more doesn't");
        check(Handoff.bodyLength("POST / HTTP/1.1\r\nContent-Length: -5\r\n\r\n") == -1
                && Handoff.bodyLength("POST / HTTP/1.1\r\nContent-Length: x\r\n\r\n") == -1, "nonsense doesn't");
    }

    static void sessions() {
        boolean[] all = {true, true, true};
        check(Handoff.pickSession(new int[] {2, 3, 1}, all) == 1, "the one playing before a paused one");
        check(Handoff.pickSession(new int[] {1, 2, 2}, all) == 1, "else the newest paused one");
        check(Handoff.pickSession(new int[] {2, 6, 1}, all) == 1, "buffering is playing");
        check(Handoff.pickSession(new int[] {2, 3, 1}, new boolean[] {true, false, true}) == 0, "music and IPTV are left out");
        check(Handoff.pickSession(new int[] {0, 1, 7}, all) == -1 && Handoff.pickSession(new int[0], new boolean[0]) == -1, "nothing");

        Offers.Place playing = place("a", "mahit", "netflix", "X", NOW);
        playing.playing = true; playing.pos = 1000; playing.dur = 20_000;
        Offers.Place s = Handoff.stopped(playing, NOW + 5000);
        check(!s.playing && s.pos == 6000 && s.at == NOW + 5000 && s.title.equals("X") && playing.playing, "gone while it played: where it must have been");
        check(Handoff.stopped(playing, NOW + 60_000).pos == 20_000, "never past the end");
        playing.dur = playing.pos = 0;
        check(Handoff.stopped(playing, NOW + 5000).pos == 0, "live has no place");

        Offers.Place paused = place("a", "mahit", "netflix", "X", NOW), other = place("a", "alex", "netflix", "X", NOW);
        check(!Handoff.counts(null, paused), "a paused session nobody was seen playing belongs to nobody");
        check(Handoff.counts(null, playing) && Handoff.counts(playing, paused), "played, then paused");
        check(!Handoff.counts(playing, other), "someone else signed in: not their show");
        check(!Handoff.counts(playing, place("a", "mahit", "youtube", "Y", NOW)), "another app that's only paused");
    }

    static void words() {
        check(Handoff.bannerText("Moved to {name}", "Guest Room", "ab12cd34").equals("Moved to Guest Room"), "the TV's name");
        check(Handoff.bannerText("Moved to {name}", " ", "ab12cd34").equals("Moved to TV ab12"), "no name: its id");
        check(Handoff.bannerText("Moved to {name}", "a\n\u0007b", "ab12cd34").equals("Moved to a b"), "one plain line");
        check(Handoff.bannerText("{name}", new String(new char[300]).replace('\0', 'x'), "ab12").length() == 40, "at most 40 letters");
        check(Handoff.bannerText("{name} →", "$1\\", "ab12").equals("$1\\ →"), "a name is only a name");
        check(Handoff.codeText("UDLR", "Up", "Down", "Left", "Right").equals("Up, Down, Left, Right"), "the arrows in words");
    }

    static void held() throws Exception {
        List<Offers.Place> l = new ArrayList<>();
        l = Handoff.merge(l, place("a", "mahit", "netflix", "X", NOW - 1000), NOW);
        l = Handoff.merge(l, place("a", "mahit", "youtube", "Y", NOW - 500), NOW);
        check(l.size() == 1 && l.get(0).family.equals("youtube"), "one place per TV and profile: the newest");
        l = Handoff.merge(l, place("a", "mahit", "netflix", "X", NOW - 900), NOW);
        check(l.size() == 1 && l.get(0).family.equals("youtube"), "an older one changes nothing");
        l = Handoff.merge(l, place("a", "alex", "netflix", "X", NOW - 800), NOW);
        l = Handoff.merge(l, place("b", "mahit", "netflix", "Z", NOW - 700), NOW);
        check(l.size() == 3 && l.get(0).family.equals("youtube"), "other people and other TVs stay, newest first");
        l = Handoff.merge(l, place("b", "mahit", "youtube", "y", NOW), NOW);
        check(l.size() == 2 && l.get(0).tv.equals("b"), "the same show carried on elsewhere: the old TV's place goes");
        l = Handoff.merge(l, place("c", "mahit", "netflix", "Q", NOW - Offers.WINDOW_MS - 1), NOW);
        check(l.size() == 2, "too old to keep");
        check(Handoff.merge(l, place("c", "lee", "netflix", "Q", NOW), NOW + Offers.WINDOW_MS - 1).size() == 2, "old ones go when a new one comes");
        Offers.Place guest = place("c", "guest", "netflix", "Q", NOW);
        guest.role = ProfileManager.GUEST;
        check(Handoff.merge(l, guest, NOW).size() == 2 && Handoff.merge(l, place("c", "", "netflix", "Q", NOW), NOW).size() == 2, "never Guest's, never nobody's");
        List<Offers.Place> many = new ArrayList<>();
        for (int i = 0; i < 60; i++) many = Handoff.merge(many, place("t" + i, "mahit", "netflix", "S" + i, NOW + i), NOW + 100);
        check(many.size() == 50 && many.get(0).tv.equals("t59") && many.get(49).tv.equals("t10"), "at most 50, oldest out");

        List<Offers.Place> back = Handoff.parse(Handoff.write(l), NOW);
        check(back.size() == 2 && back.get(0).key().equals(l.get(0).key()), "written and read");
        check(Handoff.parse(Handoff.write(l), NOW + Offers.WINDOW_MS + 1).isEmpty(), "reading drops old ones");
        check(Handoff.parse("", NOW).isEmpty() && Handoff.parse("{", NOW).isEmpty() && Handoff.parse("[1,null]", NOW).isEmpty(), "a broken file is no places");
        check(Handoff.drop(l, "b", "mahit", "youtube|y").size() == 1 && Handoff.drop(l, "b", "mahit", "netflix|y").size() == 2, "gone: that show of that TV only");

        TvHome mine = tv();
        mine.startHome(RANDOM);
        mine.add(new TvHome.Member("b", "B", "192.168.1.20", 7084, false, 1));
        List<Offers.Place> three = new ArrayList<>();
        for (String t : new String[] {mine.tvId(), "b", "gone"}) three.add(place(t, "mahit", "netflix", t, NOW));
        check(Handoff.ofHome(three, mine).size() == 2, "a TV that left the home takes its places along");
        mine.leave();
        check(Handoff.ofHome(three, mine).size() == 1, "out of the home: only this TV's own");

        JSONObject wire = place("a", " Mahit", "netflix", "X", NOW + 60_000).json().put("exact", true).put("pos", -4);
        Offers.Place r = Handoff.received(wire, NOW);
        check(r.at == NOW && !r.exact && r.pos == 0 && r.profile.equals("mahit"), "from the wire: not from the future, not exact by its own word");
        check(Handoff.received(null, NOW) == null && Handoff.received(new JSONObject(), NOW) == null, "not a place");
        check(Handoff.received(wire.put("title", new String(new char[500])), NOW).title.length() == 200, "a title has an end");
    }

    static void taking() {
        // share, the asked profile is signed in, a held place of its own, its app's session (0 none, 1 paused, 2 playing), anything playing
        check(Handoff.takeRule(true, true, false, 2, true) == Handoff.PAUSE, "playing: pause it and answer");
        check(Handoff.takeRule(false, true, true, 2, true) == Handoff.NOTHING, "not shared");
        check(Handoff.takeRule(true, false, true, 2, true) == Handoff.NOTHING, "someone else is watching: never paused");
        check(Handoff.takeRule(true, false, false, 2, true) == Handoff.NOTHING, "nor without a place");
        check(Handoff.takeRule(true, false, true, 0, false) == Handoff.HELD, "left off, then signed out: the held place");
        check(Handoff.takeRule(true, true, true, 1, true) == Handoff.HELD, "paused, and another app plays: that one isn't touched");
        check(Handoff.takeRule(true, true, false, 1, false) == Handoff.NOTHING, "paused by who knows whom");
        check(Handoff.takeRule(true, true, false, 0, false) == Handoff.NOTHING, "nothing there");
    }

    // ---- pairing: both sides

    private static JSONObject body(Handoff.Answer a) throws Exception { return new JSONObject(a.body); }

    private static JSONObject ask(TvHome tv) throws Exception { return new JSONObject().put("tv", tv.tvId()).put("name", "TV " + tv.tvId()).put("port", 7085); }

    private static String error(Handoff.Answer a) throws Exception { return a.status + " " + body(a).optString("error"); }

    /** The joiner's whole side; the opened answer of pair/2, or null when the code didn't match. */
    private static JSONObject join(Handoff.Host host, TvHome me, String address, boolean offerHome, long now) throws Exception {
        Handoff.Answer a = host.start(ask(me), now);
        check(a.status == 200 && body(a).optBoolean("ok"), "a code shows");
        TvHome.Pairing p = me.joinPairing(host.code(now), host.home.tvId());
        JSONObject one = body(host.one(ask(me).put("X", Seal.hex(p.message())), now));
        if (!p.receive(Seal.hex(one.getString("Y")), Seal.hex(one.getString("confirmH")))) return null;
        JSONObject two = ask(me).put("confirmJ", Seal.hex(p.confirm()));
        if (offerHome) {
            two.put("box", Seal.seal(p.sessionKey(), me.tvId(), now, new JSONObject().put("home_key", Seal.hex(me.key()))
                    .put("home", me.home()).put("members", members(me))));
        }
        Handoff.Answer b = host.two(two, address, "192.168.1.10", 7084, "Living Room", now);
        check(b.status == 200, "joined: " + b.body);
        check(host.code(now) == null, "the code is gone");
        Seal.Opened o = Seal.open(p.sessionKey(), b.body, now, new Seal.Seen());
        check(o.status == Seal.OK && o.body.getString("from").equals(host.home.tvId()), "sealed with the session");
        return o.body;
    }

    private static JSONArray members(TvHome t) {
        JSONArray a = new JSONArray();
        for (TvHome.Member m : t.members()) a.put(m.json());
        return a;
    }

    private static void take(TvHome me, JSONObject home) throws Exception {
        me.join(Seal.hex(home.getString("home_key")), home.getString("home"), Handoff.members(home));
    }

    static void pairing() throws Exception {
        TvHome living = tv(), guest = tv(), bed = tv();
        Handoff.Host host = new Handoff.Host(living, RANDOM);
        check(error(host.start(ask(guest), NOW)).equals("409 closed"), "its page isn't open");
        host.page(NOW + 600_000);
        check(host.pageOpen(NOW) && !host.pageOpen(NOW + 600_000), "open for 10 minutes");
        check(host.code(NOW) == null, "no code by itself");
        check(error(host.start(new JSONObject().put("tv", "nope"), NOW)).startsWith("400"), "an id is 16 hex");
        check(error(host.start(ask(living), NOW)).startsWith("400"), "not itself");

        JSONObject got = join(host, guest, "192.168.1.11", false, NOW);
        check(living.key() != null && got.getString("home_key").equals(Seal.hex(living.key())), "the first pairing makes the home");
        take(guest, got);
        check(guest.members().size() == 1 && guest.members().get(0).tv.equals(living.tvId()) && guest.members().get(0).host.equals("192.168.1.10")
                && guest.members().get(0).name.equals("Living Room"), "the guest knows the host");
        check(living.members().size() == 1 && living.members().get(0).host.equals("192.168.1.11") && living.members().get(0).port == 7085, "and the host the guest, at the address it came from");

        byte[] key = living.key();
        take(bed, join(host, bed, "192.168.1.12", false, NOW + 1000));
        check(java.util.Arrays.equals(key, bed.key()) && bed.members().size() == 2, "a third TV: one pairing, knows both");
        JSONObject news = new JSONObject().put("members", members(living)).put("home", living.home());
        check(Handoff.adopt(guest, news, guest.members().get(0)), "the others are told");
        check(guest.members().size() == 2 && guest.members().get(1).tv.equals(bed.tvId()), "everyone knows everyone");

        // A joiner with a home, a host with none: the host joins the joiner's.
        TvHome fresh = tv();
        Handoff.Host second = new Handoff.Host(fresh, RANDOM);
        second.page(NOW + 600_000);
        check(join(second, living, "192.168.1.10", true, NOW).optBoolean("joined"), "the host joins");
        check(java.util.Arrays.equals(fresh.key(), key) && fresh.home().equals(living.home()) && fresh.members().size() == 3, "the same home, all of them known");
        // Both have one: the host's own home is the answer.
        TvHome other = tv();
        other.startHome(RANDOM);
        JSONObject theirs = join(host, other, "192.168.1.14", true, NOW + 2000);
        check(theirs.getString("home").equals(living.home()) && java.util.Arrays.equals(living.key(), key), "a host with a home keeps it");
    }

    static void pairingLimits() throws Exception {
        TvHome living = tv(), guest = tv(), other = tv();
        Handoff.Host host = new Handoff.Host(living, RANDOM);
        host.page(NOW + 600_000);
        check(error(host.one(ask(guest).put("X", "00"), NOW)).equals("409 over"), "no code, no answer");
        host.start(ask(guest), NOW);
        String first = host.code(NOW);
        check(first != null && first.matches("[UDLR]{6}"), "six arrows");
        check(error(host.start(ask(other), NOW)).equals("409 busy"), "one code at a time");
        check(error(host.one(ask(other).put("X", "00"), NOW)).equals("409 over"), "the code is for the TV that asked");
        check(error(host.start(ask(guest), NOW)).equals("409 busy") && first.equals(host.code(NOW)), "not even the TV that asked: nobody on the Wi-Fi can cancel a code being typed");

        String wrong = host.code(NOW).startsWith("U") ? "DDDDDD" : "UUUUUU";
        for (int left = 2; left >= 0; left--) {
            TvHome.Pairing p = guest.joinPairing(wrong, living.tvId());
            JSONObject one = body(host.one(ask(guest).put("X", Seal.hex(p.message())), NOW));
            check(one.getInt("tries") == left, "tries left: " + left);
            check(!p.receive(Seal.hex(one.getString("Y")), Seal.hex(one.getString("confirmH"))), "a wrong code shows at once");
            Handoff.Answer a = host.two(ask(guest).put("confirmJ", "00"), "192.168.1.11", "192.168.1.10", 7084, "L", NOW);
            check(error(a).equals(left > 0 ? "403 code" : "409 over"), "and opens nothing");
        }
        check(host.code(NOW) == null && living.key() == null && living.members().isEmpty(), "three tries: over, nothing changed");

        host.start(ask(guest), NOW + 1000);
        check(host.nextEnd(NOW + 1000) == NOW + 1000 + TvHome.CODE_MS, "the code's window goes after its two minutes, not with the page");
        check(host.code(NOW + 1000 + TvHome.CODE_MS - 1) != null && host.code(NOW + 1000 + TvHome.CODE_MS) == null, "two minutes");
        check(host.nextEnd(NOW + 200_000) == NOW + 600_000, "no code: the page's end");
        host.start(ask(guest), NOW + 200_000);
        host.page(0);
        check(host.code(NOW + 200_000) == null, "the page closed: the code goes");
        host.page(NOW + 900_000);
        check(host.start(ask(guest), NOW + 300_000).status == 200, "the fourth code");
        host.page(0);
        host.page(NOW + 900_000);
        check(host.start(ask(guest), NOW + 400_000).status == 200, "the fifth code");
        host.page(0);
        host.page(NOW + 900_000);
        check(error(host.start(ask(guest), NOW + 450_000)).equals("409 wait"), "five codes in ten minutes");
        check(host.start(ask(guest), NOW + 600_001).status == 200, "later again");
    }

    // ---- who is believed

    static void trust() throws Exception {
        TvHome a = tv(), b = tv();
        a.startHome(RANDOM);
        a.add(new TvHome.Member(b.tvId(), "Old", "192.168.1.20", 7084, false, 1));
        String me = a.tvId();
        JSONObject m = new JSONObject().put("from", b.tvId()).put("for", me).put("name", "Guest Room").put("port", 7086);
        TvHome.Member got = Handoff.trust(a, m, "192.168.1.33");
        check(got != null && got.host.equals("192.168.1.33") && got.port == 7086 && got.name.equals("Guest Room"), "a member moved and was renamed");
        check(a.members().get(0).host.equals("192.168.1.33") && a.members().get(0).name.equals("Guest Room"), "and that's kept");
        check(Handoff.trust(a, new JSONObject().put("from", b.tvId()), "192.168.1.40") != null && a.members().get(0).host.equals("192.168.1.33"), "no port (a web app): its address isn't a server's");
        check(Handoff.trust(a, new JSONObject().put("from", "00112233aabbccdd"), "192.168.1.5") == null, "not a member");
        check(Handoff.trust(a, new JSONObject().put("from", me), "192.168.1.5") == null, "itself");
        check(Handoff.trust(a, new JSONObject().put("from", b.tvId()).put("for", "00112233aabbccdd"), "192.168.1.5") == null, "meant for another TV");
        check(a.members().size() == 1 && a.members().get(0).host.equals("192.168.1.33"), "refused ones change nothing");
        check(Handoff.trust(tv(), m, "192.168.1.33") == null, "no home, no members");
    }

    static void adopting() throws Exception {
        TvHome a = tv(), b = tv(), c = tv(), d = tv();
        a.startHome(RANDOM);
        byte[] old = a.key();
        a.add(new TvHome.Member(b.tvId(), "B", "192.168.1.20", 7084, false, 1));
        a.add(new TvHome.Member(d.tvId(), "D", "192.168.1.22", 7084, false, 1));
        TvHome.Member from = a.members().get(0);
        JSONArray list = new JSONArray().put(new TvHome.Member(c.tvId(), "C", "192.168.1.21", 7084, false, 1).json())
                .put(new TvHome.Member(b.tvId(), "B", "192.168.1.99", 7084, false, 1).json()).put(a.tvId());
        check(!Handoff.adopt(a, new JSONObject().put("members", list).put("home", "another"), from) && a.members().size() == 2, "another home's list");
        check(Handoff.adopt(a, new JSONObject().put("members", list).put("home", a.home()), from), "a new TV");
        check(a.members().size() == 3 && a.members().get(0).host.equals("192.168.1.20"), "added; nobody dropped or moved by hearsay");
        check(!Handoff.adopt(a, new JSONObject().put("members", list).put("home", a.home()), from), "nothing new");
        byte[] fresh = new byte[32];
        fresh[0] = 7;
        check(!Handoff.adopt(a, new JSONObject().put("members", list).put("home", "another").put("home_key", Seal.hex(fresh)), from)
                && java.util.Arrays.equals(a.key(), old), "another home's key");
        check(Handoff.adopt(a, new JSONObject().put("members", list).put("home", a.home()).put("home_key", Seal.hex(fresh)), from), "forgotten: a new key");
        check(java.util.Arrays.equals(a.key(), fresh) && a.members().size() == 2, "the new key, without the forgotten TV");
        check(a.members().get(0).tv.equals(b.tvId()) && a.members().get(0).host.equals("192.168.1.20"), "the sender where it was heard");
    }

    static void finding() throws Exception {
        byte[] ok = "{\"tv\":\"00112233aabbccdd\",\"name\":\"B\",\"port\":7085}".getBytes(StandardCharsets.UTF_8);
        JSONObject h = Handoff.heard("192.168.1.9", ok);
        check(h.getString("host").equals("192.168.1.9") && h.getInt("port") == 7085, "a Welly");
        check(Handoff.heard("8.8.8.8", ok) == null && Handoff.heard("169.254.1.1", ok) == null, "only at home");
        check(Handoff.heard("192.168.1.9", "{\"tv\":\"x\",\"port\":7085}".getBytes(StandardCharsets.UTF_8)) == null
                && Handoff.heard("192.168.1.9", "welly".getBytes(StandardCharsets.UTF_8)) == null
                && Handoff.heard("192.168.1.9", "{\"tv\":\"00112233aabbccdd\",\"port\":0}".getBytes(StandardCharsets.UTF_8)) == null, "not one");

        TvHome.allowLoopback = true;
        TvHome a = tv(), b = tv();
        a.startHome(RANDOM);
        try (ServerSocket there = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))) {
            Thread t = new Thread(() -> {
                try (Socket s = there.accept()) {
                    String head = PhoneRemote.readHead(s.getInputStream(), System.nanoTime() + 5_000_000_000L);
                    byte[] in = new byte[PhoneRemote.contentLength(head)];
                    for (int n = 0; n < in.length; ) n += s.getInputStream().read(in, n, in.length - n);
                    JSONObject q = Seal.open(a.key(), new String(in, StandardCharsets.UTF_8), System.currentTimeMillis(), new Seal.Seen()).body;
                    PhoneRemote.respond(s.getOutputStream(), "200 OK", "text/plain", Seal.seal(a.key(), b.tvId(), System.currentTimeMillis(),
                            new JSONObject().put("heard", q.getString("kind"))).getBytes(StandardCharsets.UTF_8));
                } catch (Exception e) {
                    e.printStackTrace();
                }
            });
            t.setDaemon(true);
            t.start();
            int closed;
            try (ServerSocket x = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) { closed = x.getLocalPort(); }
            TvHome.Member m = new TvHome.Member(b.tvId(), "B", "127.0.0.1", closed, false, 1);
            a.add(m);
            int[] asked = {0}, knocks = {0};
            ServerSocket dead = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
            Thread d = new Thread(() -> {
                while (!dead.isClosed()) {
                    try (Socket s = dead.accept()) {
                        synchronized (knocks) { knocks[0]++; }
                    } catch (IOException e) {
                        return;
                    }
                }
            });
            d.setDaemon(true);
            d.start();
            TvHome.Member silent = new TvHome.Member(b.tvId(), "B", "127.0.0.1", dead.getLocalPort(), false, 1);
            try {
                Handoff.deliver(a, m, "places", new JSONObject(), tv -> { asked[0]++; return null; });
                check(false, "nobody there");
            } catch (IOException expected) {
                check(asked[0] == 1 && a.members().get(0).port == closed, "asked once, nothing believed");
            }
            try {
                Handoff.deliver(a, silent, "places", new JSONObject(), tv -> new TvHome.Member(tv, "", "127.0.0.1", silent.port, false, 0));
                check(false, "it never answers");
            } catch (IOException expected) {
                Thread.sleep(200);
                synchronized (knocks) { check(knocks[0] == 1, "the same address isn't tried twice: " + knocks[0]); }
            }
            dead.close();
            JSONObject r = Handoff.deliver(a, m, "places", new JSONObject(), tv -> new TvHome.Member(tv, "", "127.0.0.1", there.getLocalPort(), false, 0));
            check(r.getString("heard").equals("places") && a.members().get(0).port == there.getLocalPort(), "found where it answered from, and kept once the sealed answer opened");
            try {
                Handoff.deliver(a, new TvHome.Member(b.tvId(), "LG", "127.0.0.1", closed, true, 1), "places", new JSONObject(), tv -> { asked[0]++; return null; });
                check(false, "a web app has no server");
            } catch (IOException expected) {
                check(asked[0] == 1, "never sent to, never looked for");
            }
        } finally {
            TvHome.allowLoopback = false;
        }
    }

    static void moving() throws Exception {
        Offers.Place mine = place("a", "mahit", "netflix", "X", NOW), got = place("a", "mahit", "netflix", "X", NOW + 5);
        check(Handoff.answered(mine, got) == got, "that TV paused it and answered");
        check(Handoff.answered(mine, null) == null, "it paused nothing (or never answered)");
        check(Handoff.answered(mine, place("a", "alex", "netflix", "X", NOW)) == null
                && Handoff.answered(mine, place("a", "mahit", "youtube", "X", NOW)) == null
                && Handoff.answered(mine, place("b", "mahit", "netflix", "X", NOW)) == null, "someone else's, another app's, another TV's");
        check(Handoff.toOrigin(true).equals("moved") && Handoff.toOrigin(false).equals("gone"), "Moved to only where something was paused");

        Handoff.Paused paused = new Handoff.Paused("mahit", "netflix", null, NOW);
        check(Handoff.showMoved(paused, mine, "mahit", NOW + 3000), "what was paused here for this person moved on");
        check(!Handoff.showMoved(null, mine, "mahit", NOW), "nothing paused here: no banner over Alex's show");
        check(!Handoff.showMoved(paused, mine, "alex", NOW), "someone else signed in since");
        check(!Handoff.showMoved(paused, mine, null, NOW), "nobody signed in");
        check(!Handoff.showMoved(paused, place("a", "mahit", "youtube", "Y", NOW), "mahit", NOW), "another app was paused");
        check(!Handoff.showMoved(paused, mine, "mahit", NOW + 60_001), "a pause long ago");
    }

    static void sharing() throws Exception {
        Offers.Place p = place("a", "mahit", "netflix", "X", NOW);
        p.playing = true;
        p.dur = 10_000;
        check(Handoff.screenOff(p, true, NOW + 1000).pos == 1000, "screen off: where it stopped");
        check(Handoff.screenOff(p, false, NOW + 1000) == null, "Share off: nothing leaves");
        p.playing = false;
        check(Handoff.screenOff(p, true, NOW) == null && Handoff.screenOff(null, true, NOW) == null, "nothing playing: nothing new");

        WatchNext.Item older = new WatchNext.Item("com.netflix.ninja", null, null), newer = new WatchNext.Item("com.netflix.ninja", null, null),
                other = new WatchNext.Item("com.google.android.youtube.tv", null, null);
        newer.title = "The Crown";
        older.title = "Dark";
        List<WatchNext.Item> list = java.util.Arrays.asList(other, newer, older);
        check(Handoff.resumeFrom(list, "com.netflix.ninja", "dark") == older, "the entry with the session's title");
        check(Handoff.resumeFrom(list, "com.netflix.ninja", "Stranger Things") == null, "no entry for it: no link to another show");
        check(Handoff.resumeFrom(list, "com.netflix.ninja", "") == newer, "no title from the app: its newest entry");
        check(Handoff.resumeFrom(list, "com.hulu.plus", "") == null, "nothing of that app");

        TvHome home = tv();
        home.startHome(RANDOM);
        for (int i = 0; i < 31; i++) home.add(new TvHome.Member(String.format("%016x", i + 1), "Living Room Television " + i, "192.168.1." + (i + 2), 7084, false, NOW));
        List<Offers.Place> held = new ArrayList<>();
        String link = "intent:#Intent;" + new String(new char[4000]).replace('\0', 'l') + ";end";
        for (int i = 0; i < 50; i++) {
            Offers.Place x = place(String.format("%016x", i % 31 + 1), "p" + i, "netflix", "Show " + i, NOW - i);
            x.link = link;
            held.add(x);
        }
        held.add(0, place(home.tvId(), "me", "netflix", "Mine", NOW + 1));
        JSONObject a = Handoff.placesAnswer(held, true, home);
        JSONArray l = a.getJSONArray("places");
        String box = Seal.seal(home.key(), home.tvId(), NOW, a.put("for", "00112233aabbccdd").put("name", "Living Room").put("port", 7084));
        check(box.length() < 48 * 1024, "the sealed answer fits the other TV's 64 KB: " + box.length());
        check(l.length() > 2 && l.getJSONObject(0).getString("title").equals("Mine") && l.getJSONObject(1).getString("title").equals("Show 0"), "newest first, as many as fit");
        check(a.getJSONArray("members").length() == 31 && a.getString("home").equals(home.home()), "and the TVs it knows");
        check(Handoff.placesAnswer(held, false, home).getJSONArray("places").getJSONObject(0).getString("title").equals("Show 0"), "Share off: none of its own");
    }

    /** The final review's findings (.superpowers/sdd/2026-12-17-continue-on-any-tv/final-fixes.md). */
    static void finalFixes() throws Exception {
        // 1. Fire TV runs the key service without ADB: amazon, its Welly mode, the service on, adb, serviceWanted
        check(Capabilities.keyService(true, true, true, false, false) == 0, "Fire TV: the service on is enough, no ADB, no remote buttons");
        check(Capabilities.keyService(true, true, false, true, false) == 2, "Fire TV: the service off in Accessibility");
        check(Capabilities.keyService(true, false, true, false, false) == 1, "Fire TV: not in WellyTV mode");
        check(Capabilities.keyService(false, false, false, false, true) == 1 && Capabilities.keyService(false, false, false, true, false) == 2
                && Capabilities.keyService(false, false, false, true, true) == 0, "Google TV as before");

        // 2. play_here refuses before answering, as the TV that gets it would
        Offers.Place push = place("a", "mahit", "netflix", "X", NOW);
        String[] grown = {"mahit", ProfileManager.STANDARD}, kid = {"ada", ProfileManager.KIDS}, guest = {"guest", ProfileManager.GUEST};
        check("nobody".equals(Handoff.refusal(push, null, "com.netflix.ninja", false)) && "nobody".equals(Handoff.refusal(push, guest, "com.netflix.ninja", false)), "nobody signed in, or Guest");
        check("kids".equals(Handoff.refusal(push, kid, "com.netflix.ninja", false)), "a grown-up's show to a kids profile");
        check("app".equals(Handoff.refusal(push, grown, null, false)), "the app isn't on that TV");
        check("locked".equals(Handoff.refusal(push, grown, "com.netflix.ninja", true)), "not allowed for that profile");
        check(Handoff.refusal(push, grown, "com.netflix.ninja", false) == null, "else it opens (App Lock's passcode is typed there)");
        check(Offers.ids("netflix").contains("com.netflix.ninja") && Offers.ids("org.x.y").equals(java.util.Collections.singletonList("org.x.y")), "a family's ids");

        // 4. untitled places (Netflix, Prime, LG and Samsung give none) are never one show: each TV keeps its own
        List<Offers.Place> l = new ArrayList<>();
        l = Handoff.merge(l, place("lg", "mahit", "netflix", "", NOW - 1000), NOW);
        l = Handoff.merge(l, place("b", "mahit", "netflix", "", NOW), NOW);
        check(l.size() == 2, "the LG's untitled Netflix stays when another TV opens Netflix");
        // and the LG pauses only on a sign that its place was taken, kept for the web members only
        TvHome h = tv();
        h.startHome(RANDOM);
        String lg = "00000000000000aa";
        h.add(new TvHome.Member(lg, "LG", "192.168.1.30", 7084, true, NOW));   // as pairing keeps one
        h.add(new TvHome.Member("00000000000000bb", "B", "192.168.1.20", 7084, false, NOW));
        Handoff.markTaken(h, place(lg, "mahit", "netflix", "", NOW - 5000), NOW);
        Handoff.markTaken(h, place("00000000000000bb", "mahit", "netflix", "", NOW - 5000), NOW);
        JSONArray t = Handoff.taken(NOW + 1000);
        check(t.length() == 1 && t.getJSONObject(0).getString("tv").equals(lg) && t.getJSONObject(0).getLong("at") == NOW - 5000, "taken: a web member's place, with its time");
        check(Handoff.taken(NOW + 600_001).length() == 0, "for 10 minutes");

        // 7. a take that answers late still makes it "moved" on the TV that paused
        Offers.Place asked = place("a", "mahit", "netflix", "X", NOW), fresh = place("a", "mahit", "netflix", "X", NOW + 2000);
        check(Handoff.settled(asked, asked, fresh) == fresh, "late: the paused place");
        check(Handoff.settled(asked, fresh, null) == fresh, "in time");
        check(Handoff.settled(asked, asked, null) == asked && Handoff.settled(asked, asked, place("a", "alex", "netflix", "X", NOW)) == asked, "nothing paused there");

        // 8. Move back through the home screen keeps whether the other TV paused
        check(Handoff.playNote(asked, true, NOW).optBoolean("paused") && !Handoff.playNote(asked, false, NOW).optBoolean("paused")
                && Handoff.playNote(asked, true, NOW).getLong("at") == NOW, "handoff-play.json says it");

        // 10. took is a list: two before :keys reads them, both withdrawn
        File q = java.nio.file.Files.createTempDirectory("took").toFile();
        Handoff.queue(q, "{\"n\":1}");
        Handoff.queue(q, "{\"n\":2}");
        List<String> got = Handoff.drain(q);
        check(got.size() == 2 && got.get(0).contains("1") && got.get(1).contains("2"), "both, in order: " + got);
        check(Handoff.drain(q).isEmpty(), "read once");
    }

    public static void main(String[] args) throws Exception {
        finalFixes();
        heads();
        sessions();
        words();
        held();
        taking();
        pairing();
        pairingLimits();
        trust();
        adopting();
        finding();
        moving();
        sharing();
        System.out.println("HandoffTest: " + checks + " checks passed");
    }
}
