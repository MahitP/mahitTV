package dev.mahit.tv;

import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.SecureRandom;
import org.json.JSONObject;

/** Settings › Other TVs, the doing of it: typing the code from this TV's side against a real host, Forget, the plain HTTP client. */
public final class OtherTvsTest {
    private static int checks;
    private static final SecureRandom RANDOM = new SecureRandom();

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static TvHome tv() throws Exception {
        File d = java.nio.file.Files.createTempDirectory("othertvs").toFile();
        d.deleteOnExit();
        return TvHome.at(d);
    }

    /** The routes of a Handoff host, called directly: what the HTTP server would do with each. */
    private static final class Direct implements OtherTvs.Wire {
        final Handoff.Host host;
        final String from;

        Direct(Handoff.Host host, String from) {
            this.host = host;
            this.from = from;
        }

        @Override public String[] get(String path) throws IOException {
            try {
                JSONObject o = new JSONObject().put("tv", host.home.tvId()).put("name", "Living Room").put("port", 7084).put("paired", host.home.key() != null);
                if (host.pageOpen(System.currentTimeMillis())) o.put("pairing", true);
                return new String[] {"200", o.toString()};
            } catch (Exception e) {
                throw new IOException(e);
            }
        }

        @Override public String[] post(String path, String body) throws IOException {
            try {
                JSONObject b = new JSONObject(body);
                long now = System.currentTimeMillis();
                Handoff.Answer a = path.endsWith("start") ? host.start(b, now) : path.endsWith("/1") ? host.one(b, now)
                        : host.two(b, from, "192.168.1.10", 7084, "Living Room", now);
                return new String[] {String.valueOf(a.status), a.body};
            } catch (Exception e) {
                throw new IOException(e);
            }
        }
    }

    private static TvHome.Member of(Handoff.Host host) {
        return new TvHome.Member(host.home.tvId(), "Living Room", "192.168.1.10", 7084, false, 0);
    }

    private static OtherTvs.Link link(TvHome joiner, Handoff.Host host) {
        return new OtherTvs.Link(joiner, new Direct(host, "192.168.1.11"), of(host), "Bedroom", 7085, tv -> null);
    }

    private static Handoff.Host open(TvHome home) {
        Handoff.Host h = new Handoff.Host(home, RANDOM);
        h.page(System.currentTimeMillis() + 600_000);
        return h;
    }

    static void typing() throws Exception {
        TvHome living = tv(), bed = tv();
        Handoff.Host host = open(living);
        OtherTvs.Link l = link(bed, host);
        check(!l.hostPaired(), "a TV with no home says so");
        l.start();
        long now = System.currentTimeMillis();
        String code = host.code(now);
        check(code != null && code.matches("[UDLR]{6}"), "six arrows");

        String wrong = (code.charAt(0) == 'U' ? "D" : "U") + code.substring(1);
        OtherTvs.Result r = l.type(wrong, now);
        check(r.kind == OtherTvs.Result.WRONG && r.tries == 2, "a wrong code, two tries left");
        check(bed.key() == null, "nothing joined");
        r = l.type(code, now);
        check(r.kind == OtherTvs.Result.PAIRED, "the right code pairs");
        check(java.util.Arrays.equals(bed.key(), living.key()) && bed.home().equals(living.home()), "one home, one key");
        check(bed.members().size() == 1 && bed.members().get(0).tv.equals(living.tvId()) && bed.members().get(0).host.equals("192.168.1.10"), "this TV knows the host");
        check(living.members().size() == 1 && living.members().get(0).tv.equals(bed.tvId()) && living.members().get(0).port == 7085, "and the host this TV, at its port");

        // The code is spent.
        OtherTvs.Result again = l.type(code, now);
        check(again.kind == OtherTvs.Result.OVER, "a code works once");

        // Three wrong ones end it.
        TvHome guest = tv();
        Handoff.Host h2 = open(tv());
        OtherTvs.Link g = link(guest, h2);
        g.start();
        String c2 = h2.code(now);
        String bad = (c2.charAt(0) == 'U' ? "D" : "U") + c2.substring(1);
        check(g.type(bad, now).tries == 2 && g.type(bad, now).tries == 1, "tries count down");
        OtherTvs.Result last = g.type(bad, now);
        check(last.kind == OtherTvs.Result.OVER, "no tries left: it ran out");
    }

    static void problems() throws Exception {
        TvHome living = tv(), bed = tv();
        Handoff.Host closed = new Handoff.Host(living, RANDOM);   // its page isn't open
        try {
            link(bed, closed).hostPaired();
            check(false, "a closed page");
        } catch (OtherTvs.Problem p) {
            check(p.why == OtherTvs.CLOSED, "that TV isn't on its page");
        }
        try {
            link(bed, closed).start();
            check(false, "no code from a closed page");
        } catch (OtherTvs.Problem p) {
            check(p.why == OtherTvs.CLOSED, "closed, by pair/start");
        }
        Handoff.Host open = open(living);
        OtherTvs.Link first = link(bed, open);
        first.start();
        try {
            link(tv(), open).start();
            check(false, "one code at a time");
        } catch (OtherTvs.Problem p) {
            check(p.why == OtherTvs.BUSY, "busy while another TV types");
        }
        OtherTvs.Link nobody = new OtherTvs.Link(bed, new OtherTvs.Wire() {
            public String[] get(String path) throws IOException { throw new IOException("boom"); }
            public String[] post(String path, String body) throws IOException { throw new IOException("boom"); }
        }, of(open), "Bedroom", 0, tv -> null);
        try {
            nobody.start();
            check(false, "no answer");
        } catch (OtherTvs.Problem p) {
            check(p.why == OtherTvs.GONE, "that TV isn't answering");
        }
    }

    static void homes() throws Exception {
        TvHome.allowLoopback = true;
        try {
            // A TV with a home, a host with none: the host joins this one's home, and this one's other TVs are told.
            TvHome bed = tv(), living = tv();
            bed.startHome(RANDOM);
            bed.add(new TvHome.Member("00000000000000cc", "Kitchen", "127.0.0.1", 9, false, 0));   // nothing listens: the tell fails quietly
            Handoff.Host host = open(living);
            OtherTvs.Link l = link(bed, host);
            check(!l.hostPaired(), "the host has none");
            l.start();
            long now = System.currentTimeMillis();
            check(l.type(host.code(now), now).kind == OtherTvs.Result.PAIRED, "paired");
            check(java.util.Arrays.equals(living.key(), bed.key()) && living.home().equals(bed.home()), "the host joined this home");
            boolean kitchen = false, livingKnown = false;
            for (TvHome.Member m : bed.members()) {
                kitchen |= m.tv.equals("00000000000000cc");
                livingKnown |= m.tv.equals(living.tvId());
            }
            check(kitchen && livingKnown, "this TV knows the host and keeps the others");

            // Both have a home: the host's wins, and Settings has asked first.
            TvHome other = tv(), second = tv();
            other.startHome(RANDOM);
            second.startHome(RANDOM);
            Handoff.Host h2 = open(second);
            OtherTvs.Link m = link(other, h2);
            check(m.hostPaired(), "the host is in a home");
            m.start();
            check(m.type(h2.code(now), now).kind == OtherTvs.Result.PAIRED, "paired with it");
            check(java.util.Arrays.equals(other.key(), second.key()) && other.home().equals(second.home()), "this TV joined the host's home");
        } finally {
            TvHome.allowLoopback = false;
        }
    }

    static void forgetting() throws Exception {
        TvHome.allowLoopback = true;
        try {
            TvHome a = tv();
            a.startHome(RANDOM);
            a.add(new TvHome.Member("00000000000000b1", "B", "127.0.0.1", 9, false, 0));
            a.add(new TvHome.Member("00000000000000c1", "C", "127.0.0.1", 9, false, 0));
            byte[] old = a.key();
            check(OtherTvs.forget(a, "Living Room", 7084, "00000000000000b1", tv -> null) == 1, "the one left wasn't there to be told");
            check(a.members().size() == 1 && !java.util.Arrays.equals(old, a.key()), "a new key, one TV left");
            check(OtherTvs.forget(a, "Living Room", 7084, "00000000000000c1", tv -> null) == 0 && a.key() == null && a.home() == null, "the last one forgotten: out of the home");
            check(OtherTvs.forget(a, "Living Room", 7084, "00000000000000b1", tv -> null) == 0, "nothing to forget outside a home");
        } finally {
            TvHome.allowLoopback = false;
        }
    }


    /** A peer that answers like the real host would: opens each message under its key of the moment, acts, answers sealed. */
    private static ServerSocket peer(final TvHome me, final int times) throws Exception {
        final ServerSocket ss = new ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(() -> {
            for (int i = 0; i < times; i++) {
                try (Socket s = ss.accept()) {
                    java.io.InputStream in = s.getInputStream();
                    java.io.ByteArrayOutputStream got = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int head = -1, need = -1;
                    while (need < 0 || got.size() < head + need) {
                        int n = in.read(buf);
                        if (n < 0) break;
                        got.write(buf, 0, n);
                        String so = got.toString("ISO-8859-1");
                        int e = so.indexOf("\r\n\r\n");
                        if (e >= 0 && need < 0) {
                            head = e + 4;
                            java.util.regex.Matcher m = java.util.regex.Pattern.compile("Content-Length: (\\d+)").matcher(so);
                            need = m.find() ? Integer.parseInt(m.group(1)) : 0;
                        }
                    }
                    byte[] key = me.key();
                    Seal.Opened o = Seal.open(key, got.toString("ISO-8859-1").substring(head).trim(), System.currentTimeMillis(), new Seal.Seen());
                    TvHome.Member from = Handoff.member(me, o.body.optString("from"));
                    String kind = o.body.optString("kind");
                    if (kind.equals("members")) Handoff.adopt(me, o.body, from);
                    if (kind.equals("left")) Handoff.leftBy(me, from.tv);
                    String box = Seal.seal(key, me.tvId(), System.currentTimeMillis(), new JSONObject().put("ok", true));
                    s.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: " + box.length() + "\r\nConnection: close\r\n\r\n" + box).getBytes("ISO-8859-1"));
                } catch (Exception ignored) {
                }
            }
        });
        t.setDaemon(true);
        t.start();
        return ss;
    }

    /** `a` and `b` in one home under one key, `b` listening on a socket; returns b's server. */
    private static ServerSocket pair(TvHome a, TvHome b, String name) throws Exception {
        a.startHome(RANDOM);
        b.join(a.key(), a.home(), new java.util.ArrayList<TvHome.Member>());
        ServerSocket ss = peer(b, 4);
        a.add(new TvHome.Member(b.tvId(), name, "127.0.0.1", ss.getLocalPort(), false, 0));
        b.add(new TvHome.Member(a.tvId(), "A", "127.0.0.1", 9, false, 0));
        return ss;
    }

    static void retrying() throws Exception {
        TvHome.allowLoopback = true;
        try {
            // Forget: the peer still holds the OLD key, gets `members` under it, and ends holding the NEW one.
            TvHome a = tv(), b = tv(), c = tv();
            ServerSocket ss = pair(a, b, "B");
            a.add(new TvHome.Member(c.tvId(), "C", "127.0.0.1", 9, false, 0));
            byte[] old = a.key();
            b.add(new TvHome.Member(c.tvId(), "C", "127.0.0.1", 9, false, 0));
            check(OtherTvs.forget(a, "A", 7084, c.tvId(), tv -> null) == 0, "B was told");
            check(!java.util.Arrays.equals(b.key(), old) && java.util.Arrays.equals(b.key(), a.key()), "the peer holds the new key");
            check(b.members().size() == 1 && b.members().get(0).tv.equals(a.tvId()), "and no longer lists the forgotten TV");
            ss.close();

            // Forget finds a TV that moved: the finder says where it answers now.
            TvHome a2 = tv(), b2 = tv();
            ServerSocket live = pair(a2, b2, "B");
            a2.add(new TvHome.Member("00000000000000dd", "D", "127.0.0.1", 9, false, 0));
            int port = live.getLocalPort();
            TvHome.Member stale = new TvHome.Member(b2.tvId(), "B", "127.0.0.1", 9, false, 0);
            a2.add(stale);   // moved: the saved port is wrong
            check(OtherTvs.forget(a2, "A", 7084, "00000000000000dd", tv -> new TvHome.Member(tv, "B", "127.0.0.1", port, false, 0)) == 0, "found and told");
            check(java.util.Arrays.equals(b2.key(), a2.key()), "at the new address");
            live.close();

            // The joined case: this TV (with a home) tells its own TV about the host that joined.
            TvHome me = tv(), other = tv(), host = tv();
            ServerSocket os = pair(me, other, "O");
            Handoff.Host h = open(host);
            OtherTvs.Link l = new OtherTvs.Link(me, new Direct(h, "127.0.0.1"), of(h), "Me", 7085, tv -> null);
            l.start();
            long now = System.currentTimeMillis();
            check(l.type(h.code(now), now).kind == OtherTvs.Result.PAIRED, "paired");
            boolean heard = false;
            for (TvHome.Member m : other.members()) heard |= m.tv.equals(host.tvId());
            check(heard, "the other TV heard of the host");
            os.close();
        } finally {
            TvHome.allowLoopback = false;
        }
    }

    static void leaving() throws Exception {
        TvHome.allowLoopback = true;
        try {
            TvHome a = tv(), b = tv();
            ServerSocket ss = pair(a, b, "B");
            a.add(new TvHome.Member("00000000000000ee", "E", "127.0.0.1", 9, false, 0));   // off
            check(OtherTvs.leave(a, "A", 7084, tv -> null) == 1, "one TV wasn't told");
            check(a.key() == null && a.members().isEmpty(), "this TV is out of the home");
            boolean still = false;
            for (TvHome.Member m : b.members()) still |= m.tv.equals(a.tvId());
            check(!still, "B dropped it");
            check(b.key() != null, "B keeps its home");
            ss.close();
            check(OtherTvs.leave(a, "A", 7084, tv -> null) == 0, "nothing to leave");
        } finally {
            TvHome.allowLoopback = false;
        }
    }

    static void gone() throws Exception {
        TvHome b = tv();
        b.startHome(RANDOM);
        TvHome.Member x = new TvHome.Member("00000000000000ab", "X", "192.168.1.5", 7084, false, 0);
        b.add(x);
        check(Handoff.leftBy(b, x.tv) && b.members().isEmpty(), "dropped");
        check(!Handoff.leftBy(b, x.tv), "nothing more to drop");
        JSONObject list = new JSONObject().put("home", b.home()).put("members", new org.json.JSONArray().put(x.json()));
        check(!Handoff.adopt(b, list, new TvHome.Member("00000000000000ac", "Y", "192.168.1.6", 7084, false, 0)) && b.members().isEmpty(), "never added back");
        java.util.List<Offers.Place> held = new java.util.ArrayList<>();
        Offers.Place p = new Offers.Place();
        p.tv = x.tv;
        held.add(p);
        Offers.Place q = new Offers.Place();
        q.tv = "other";
        held.add(q);
        check(Handoff.without(held, x.tv).size() == 1, "its places go");
    }

    static void plain() throws Exception {
        check(OtherTvs.thisClockOff(1_000, 2_000_000_000L) && !OtherTvs.thisClockOff(2_000_000_000L, 2_000_000_000L - 1000)
                && !OtherTvs.thisClockOff(2_100_000_000L, 2_000_000_000L), "this TV's clock reads before the app came");
        check(OtherTvs.clockOff(new IOException("that TV's clock is off")) && !OtherTvs.clockOff(new IOException("that TV isn't answering"))
                && OtherTvs.clockOff(new OtherTvs.Problem(OtherTvs.CLOCK)), "a clock answer is told apart");
        check("U".equals(OtherTvs.letter(android.view.KeyEvent.KEYCODE_DPAD_UP)) && "L".equals(OtherTvs.letter(android.view.KeyEvent.KEYCODE_DPAD_LEFT))
                && "R".equals(OtherTvs.letter(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)) && "D".equals(OtherTvs.letter(android.view.KeyEvent.KEYCODE_DPAD_DOWN))
                && OtherTvs.letter(android.view.KeyEvent.KEYCODE_BACK) == null, "the arrows are the physical keys, never swapped");

        TvHome.allowLoopback = true;
        try {
            final ServerSocket ss = new ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"));
            final String[] got = new String[1];
            Thread t = new Thread(() -> {
                try (Socket s = ss.accept()) {
                    byte[] buf = new byte[4096];
                    StringBuilder in = new StringBuilder();
                    while (!in.toString().endsWith("}")) {   // the head and the body come apart
                        int n = s.getInputStream().read(buf);
                        if (n < 0) break;
                        in.append(new String(buf, 0, n, "UTF-8"));
                    }
                    got[0] = in.toString();
                    s.getOutputStream().write("HTTP/1.1 409 Conflict\r\nContent-Length: 17\r\nConnection: close\r\n\r\n{\"error\":\"busy\"}".getBytes("UTF-8"));
                } catch (IOException ignored) {
                }
            });
            t.start();
            String[] r = OtherTvs.request("127.0.0.1", ss.getLocalPort(), "POST", "/handoff/pair/start", "{\"tv\":\"x\"}");
            t.join();
            ss.close();
            check(r[0].equals("409") && r[1].equals("{\"error\":\"busy\"}"), "status and body: " + r[0] + " " + r[1]);
            check(got[0].startsWith("POST /handoff/pair/start HTTP/1.1\r\n") && got[0].endsWith("{\"tv\":\"x\"}"), "the request");
        } finally {
            TvHome.allowLoopback = false;
        }
        for (String bad : new String[] {"8.8.8.8", "example.com", "10.0.0", "127.0.0.1"}) {
            try {
                OtherTvs.request(bad, 7084, "GET", "/handoff/hello", null);
                check(false, "refused: " + bad);
            } catch (IOException expected) {
            }
        }
    }

    public static void main(String[] args) throws Exception {
        typing();
        problems();
        homes();
        forgetting();
        retrying();
        leaving();
        gone();
        plain();
        System.out.println("OtherTvsTest: " + checks + " checks passed");
    }
}
