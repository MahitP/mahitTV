package dev.mahit.tv;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

/** TvHome: the home's key and its TVs, pairing limits, and the message client. */
public final class TvHomeTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static File tmp() throws Exception {
        File d = java.nio.file.Files.createTempDirectory("tvhome").toFile();
        d.deleteOnExit();
        return d;
    }

    private static byte[] fill(int n, int b) {
        byte[] a = new byte[n];
        java.util.Arrays.fill(a, (byte) b);
        return a;
    }

    private static List<TvHome.Member> list(TvHome.Member... m) {
        List<TvHome.Member> l = new ArrayList<>();
        for (TvHome.Member x : m) l.add(x);
        return l;
    }

    private static TvHome.Member member(String tv, String host) {
        return new TvHome.Member(tv, "TV " + tv, host, 7084, false, 1L);
    }

    static void keepsIdAndKey() throws Exception {
        File d = tmp();
        TvHome a = TvHome.at(d);
        check(a.tvId().matches("[0-9a-f]{16}"), "id is 8 bytes of hex");
        check(a.key() == null && a.home() == null && a.members().isEmpty(), "starts out of a home");
        a.join(fill(32, 5), "home1", list(member("bb", "192.168.1.20")));
        TvHome b = TvHome.at(d);
        check(b.tvId().equals(a.tvId()), "same id after a restart");
        check(java.util.Arrays.equals(b.key(), fill(32, 5)) && b.home().equals("home1"), "key and home kept");
        check(b.members().size() == 1 && b.members().get(0).host.equals("192.168.1.20"), "members kept");
        b.leave();
        TvHome c = TvHome.at(d);
        check(c.key() == null && c.members().isEmpty() && c.tvId().equals(a.tvId()), "leave keeps only the id");
    }

    static void names() throws Exception {
        TvHome a = TvHome.at(tmp());
        check(a.name("Lounge").equals("Lounge"), "its own name");
        check(a.name("  ").equals("TV " + a.tvId().substring(0, 4)), "else TV and 4 hex");
        check(a.name(null).equals("TV " + a.tvId().substring(0, 4)), "null too");
    }

    static void addressMovesById() throws Exception {
        File d = tmp();
        TvHome a = TvHome.at(d);
        a.join(fill(32, 5), "h", list(member("bb", "192.168.1.20")));
        a.saw("bb", "192.168.1.77", 7085);
        TvHome.Member m = TvHome.at(d).members().get(0);
        check(m.host.equals("192.168.1.77") && m.port == 7085 && m.seen > 1L, "found again at its new address");
        a.saw("zz", "192.168.1.90", 7084);
        check(a.members().size() == 1, "a stranger is not added");
    }

    static void publicAddressRefused() throws Exception {
        TvHome a = TvHome.at(tmp());
        a.join(fill(32, 5), "h", list(member("bb", "192.168.1.20")));
        a.saw("bb", "8.8.8.8", 7084);
        a.saw("bb", "not an ip", 7084);
        a.saw("bb", "192.168.1.999", 7084);
        check(a.members().get(0).host.equals("192.168.1.20"), "only private IPv4 numbers are stored");
        a.join(fill(32, 6), "h2", list(member("cc", "8.8.8.8"), member("dd", "10.0.0.4")));
        check(a.members().size() == 1 && a.members().get(0).tv.equals("dd"), "a joined list drops a public address");
    }

    static void joinLeavesOldHome() throws Exception {
        File d = tmp();
        TvHome a = TvHome.at(d);
        a.join(fill(32, 1), "old", list(member("bb", "192.168.1.20")));
        a.join(fill(32, 2), "new", list(member("cc", "192.168.1.30"), member(a.tvId(), "192.168.1.5")));
        TvHome b = TvHome.at(d);
        check(java.util.Arrays.equals(b.key(), fill(32, 2)) && b.home().equals("new"), "second join replaces key and home");
        check(b.members().size() == 1 && b.members().get(0).tv.equals("cc"), "members replaced, itself left out");
    }

    static void forgetMakesNewKey() throws Exception {
        File d = tmp();
        TvHome a = TvHome.at(d);
        a.join(fill(32, 1), "h", list(member("bb", "192.168.1.20"), member("cc", "192.168.1.30")));
        byte[] fresh = a.forget("bb");
        check(fresh.length == 32 && !java.util.Arrays.equals(fresh, fill(32, 1)), "a new key");
        check(java.util.Arrays.equals(TvHome.at(d).key(), fresh), "and it is stored");
        check(a.members().size() == 1 && a.members().get(0).tv.equals("cc"), "the member is gone");
        check(TvHome.at(tmp()).forget("bb") == null, "no home, no key");
    }

    static void brokenFileSetAside() throws Exception {
        File d = tmp();
        File dir = new File(d, "tvs");
        dir.mkdirs();
        java.nio.file.Files.write(new File(dir, "home.json").toPath(), "{not json".getBytes("UTF-8"));
        TvHome a = TvHome.at(d);
        check(a.key() == null && a.tvId().matches("[0-9a-f]{16}"), "starts out of a home with a fresh id");
        boolean aside = false;
        for (String n : dir.list()) if (n.startsWith("home.json.broken-")) aside = true;
        check(aside, "the broken file is kept, renamed");
        check(TvHome.at(d).tvId().equals(a.tvId()), "the fresh id is stored");
        // a key of the wrong length is broken too
        File d2 = tmp();
        TvHome b = TvHome.at(d2);
        File f = new File(d2, "tvs/home.json");
        JSONObject j = new JSONObject(new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8"));
        j.put("key", "abcd").put("home", "x");
        java.nio.file.Files.write(f.toPath(), j.toString().getBytes("UTF-8"));
        check(TvHome.at(d2).key() == null, "a short key is not a key");
    }

    static void codeExpiresAndTries() throws Exception {
        TvHome h = TvHome.at(tmp());
        TvHome j = TvHome.at(tmp());
        long t = 1_000_000L;

        // a full pairing
        TvHome.Pairing host = h.hostPairing(new SecureRandom(), t);
        check(host.code().matches("[UDLR]{6}") && host.open(t), "a code, open");
        TvHome.Pairing join = j.joinPairing(host.code(), h.tvId());
        byte[][] ans = host.answer(j.tvId(), join.message(), t + 1000);
        check(ans != null && join.receive(ans[0], ans[1]), "joiner accepts the host's proof");
        byte[] session = host.finish(join.confirm(), t + 2000);
        check(session != null && java.util.Arrays.equals(session, join.sessionKey()), "same session key");
        check(!host.open(t + 2001) && host.answer(j.tvId(), join.message(), t + 2002) == null, "one use only");

        check(!host.open(t + 2001) && host.code() == null, "one use only, the code is gone");
        check(host.answer(j.tvId(), join.message(), t + 2002) == null, "no answer after success");

        // a wrong code never gets the session; each answer costs a try
        TvHome.Pairing h2 = h.hostPairing(new SecureRandom(), t);
        String wrong = h2.code().equals("UUUUUU") ? "DDDDDD" : "UUUUUU";
        TvHome.Pairing j2 = j.joinPairing(wrong, h.tvId());
        byte[][] a2 = h2.answer(j.tvId(), j2.message(), t);
        check(a2 != null && !j2.receive(a2[0], a2[1]), "joiner refuses a host with another code");
        try { j2.confirm(); check(false, "no confirm after a refusal"); } catch (IllegalStateException expected) { }
        try { j2.sessionKey(); check(false, "no session after a refusal"); } catch (IllegalStateException expected) { }
        check(h2.finish(new byte[32], t) == null && h2.open(t), "a wrong confirm gives nothing, a try is left");
        for (int i = 0; i < 2; i++) {
            TvHome.Pairing jx = j.joinPairing(wrong, h.tvId());
            check(h2.answer(j.tvId(), jx.message(), t) != null, "answers while tries are left");
        }
        check(h2.finish(new byte[32], t) == null, "wrong confirm");
        check(!h2.open(t) && h2.code() == null, "closed after 3 answers, code gone");
        TvHome.Pairing jr = j.joinPairing("UDLRUD", h.tvId());
        check(h2.answer(j.tvId(), jr.message(), t) == null, "no answer once closed");

        // two minutes
        TvHome.Pairing h3 = h.hostPairing(new SecureRandom(), t);
        String c3 = h3.code();
        check(h3.open(t + 119_999) && !h3.open(t + 120_000) && h3.code() == null, "the code lasts 2 minutes");
        TvHome.Pairing j3 = j.joinPairing(c3, h.tvId());
        check(h3.answer(j.tvId(), j3.message(), t + 120_000) == null, "late: no answer");

        // finish without answer, and junk X
        TvHome.Pairing h4 = h.hostPairing(new SecureRandom(), t);
        check(h4.finish(new byte[32], t) == null, "finish before answer");
        check(h4.answer(j.tvId(), new byte[]{1}, t) == null, "junk X refused");
        TvHome.Pairing j4 = j.joinPairing(h4.code(), h.tvId());
        check(h4.answer(j.tvId(), j4.message(), t) != null, "junk cost a try, two left");
    }

    static void threeAnswersClose() throws Exception {
        TvHome h = TvHome.at(tmp());
        TvHome j = TvHome.at(tmp());
        long t = 5_000L;
        TvHome.Pairing host = h.hostPairing(new SecureRandom(), t);
        TvHome.Pairing[] js = new TvHome.Pairing[3];
        byte[][][] as = new byte[3][][];
        for (int i = 0; i < 3; i++) {
            js[i] = j.joinPairing(host.code(), h.tvId());
            as[i] = host.answer(j.tvId(), js[i].message(), t);
            check(as[i] != null && js[i].receive(as[i][0], as[i][1]), "answer " + i);
        }
        check(host.open(t), "the last answer may still be finished");
        TvHome.Pairing late = j.joinPairing(host.code(), h.tvId());
        check(host.answer(j.tvId(), late.message(), t) == null, "a 4th answer never comes");
        check(host.finish(js[0].confirm(), t) == null, "an answer replaced by a newer one can't finish");
        check(!host.open(t), "closed");

        TvHome.Pairing h2 = h.hostPairing(new SecureRandom(), t);
        TvHome.Pairing k = null;
        byte[][] x = null;
        for (int i = 0; i < 3; i++) {
            k = j.joinPairing(h2.code(), h.tvId());
            x = h2.answer(j.tvId(), k.message(), t);
        }
        check(k.receive(x[0], x[1]), "the third");
        byte[] sess = h2.finish(k.confirm(), t + 119_000);
        check(sess != null && java.util.Arrays.equals(sess, k.sessionKey()), "the third can still finish within 2 minutes");
        check(h2.code() == null, "and the code is gone");
    }

    static void sharedFile() throws Exception {
        File d = tmp();
        TvHome a = TvHome.at(d), b = TvHome.at(d);
        check(a.tvId().equals(b.tvId()), "two instances, one id");
        a.join(fill(32, 1), "h", list(member("bb", "192.168.1.20"), member("cc", "192.168.1.30")));
        check(b.members().size() == 2, "the other instance sees it at once");
        byte[] fresh = a.forget("bb");
        b.saw("bb", "192.168.1.60", 7084);
        check(java.util.Arrays.equals(b.key(), fresh), "a late saw keeps the new key");
        check(b.members().size() == 1 && b.members().get(0).tv.equals("cc"), "and the forgotten TV stays gone");
        b.saw("cc", "192.168.1.61", 7084);
        check(java.util.Arrays.equals(a.key(), fresh) && a.members().get(0).host.equals("192.168.1.61"), "saw of a member still lands");
    }

    static void threadsLoseNothing() throws Exception {
        final File d = tmp();
        final TvHome a = TvHome.at(d), b = TvHome.at(d);
        a.startHome(new SecureRandom());
        Thread[] ts = new Thread[2];
        final Throwable[] bad = new Throwable[1];
        for (int n = 0; n < 2; n++) {
            final int who = n;
            ts[n] = new Thread(new Runnable() {
                public void run() {
                    try {
                        TvHome t = who == 0 ? a : b;
                        for (int i = 0; i < 50; i++) t.add(new TvHome.Member("t" + who + "-" + i, "n", "10.0." + who + "." + i, 7084, false, 1L));
                    } catch (Throwable e) {
                        bad[0] = e;
                    }
                }
            });
            ts[n].start();
        }
        for (Thread t : ts) t.join();
        check(bad[0] == null, "no thread failed: " + bad[0]);
        check(TvHome.at(d).members().size() == 100, "two writers lost none: " + TvHome.at(d).members().size());
    }

    static void failedSaveKeepsState() throws Exception {
        File d = tmp();
        TvHome a = TvHome.at(d);
        a.join(fill(32, 1), "h", list(member("bb", "192.168.1.20")));
        File dir = new File(d, "tvs");
        dir.setWritable(false);
        try {
            if (!dir.canWrite()) { // not as root
                try { a.join(fill(32, 2), "h2", list(member("cc", "192.168.1.30"))); check(false, "join must fail"); } catch (java.io.IOException expected) { }
                try { a.forget("bb"); check(false, "forget must fail"); } catch (java.io.IOException expected) { }
                try { a.leave(); check(false, "leave must fail"); } catch (java.io.IOException expected) { }
                try { a.startHome(new SecureRandom()); } catch (java.io.IOException expected) { }
                try { a.add(member("dd", "192.168.1.40")); check(false, "add must fail"); } catch (java.io.IOException expected) { }
                a.saw("bb", "192.168.1.99", 7084); // only logs
            }
        } finally {
            dir.setWritable(true);
        }
        check(java.util.Arrays.equals(a.key(), fill(32, 1)) && a.home().equals("h"), "the old key and home stand");
        check(a.members().size() == 1 && a.members().get(0).host.equals("192.168.1.20"), "the old members stand");
    }

    static void badPortsAndHosts() throws Exception {
        TvHome a = TvHome.at(tmp());
        a.join(fill(32, 1), "h", list(member("bb", "192.168.1.20")));
        check(TvHome.Member.of(new JSONObject().put("tv", "x").put("port", 0)) == null, "port 0 refused");
        check(TvHome.Member.of(new JSONObject().put("tv", "x").put("port", 70000)) == null, "port 70000 refused");
        a.add(new TvHome.Member("pp", "P", "192.168.1.9", 99999, false, 0));
        a.saw("bb", "192.168.1.21", 0);
        a.saw("bb", "10.-5.0.0", 7084);
        a.saw("bb", "١٠.0.0.1", 7084);
        check(a.members().size() == 1 && a.members().get(0).host.equals("192.168.1.20"), "bad ports and hosts change nothing");
        a.join(fill(32, 2), "h2", list(member("ee", "192.168.1.5"), new TvHome.Member("ff", "F", "192.168.1.6", 0, false, 0), member("ee", "192.168.1.7")));
        check(a.members().size() == 1 && a.members().get(0).host.equals("192.168.1.5"), "join: bad port dropped, one member per id");
        for (String bad : new String[] {"10.-5.0.0", "10.0.0", "10.0.0.1.2", "10.0.0.256", "a.b.c.d", ""}) {
            try { a.send(new TvHome.Member("bb", "B", bad, 7084, false, 0), "places", new JSONObject()); check(false, bad + " refused"); } catch (java.io.IOException expected) { }
        }
        try { a.send(new TvHome.Member("bb", "B", "192.168.1.5", 0, false, 0), "places", new JSONObject()); check(false, "port 0"); } catch (java.io.IOException expected) { }
        try { a.send(new TvHome.Member("bb", "B", "192.168.1.5", 70000, false, 0), "places", new JSONObject()); check(false, "port 70000"); } catch (java.io.IOException expected) { }
    }

    // A one-shot TV: reads one request, answers with `reply` built from the opened body.
    interface Reply { String of(JSONObject opened) throws Exception; }

    static boolean noLength, holdOpen, reflect;

    static ServerSocket serve(final byte[] key, final Reply reply, final int status, final String[] seenPath) throws Exception {
        final ServerSocket ss = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(new Runnable() {
            public void run() {
                try (Socket s = ss.accept()) {
                    InputStream in = s.getInputStream();
                    ByteArrayOutputStream got = new ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int need = -1, head = -1;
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
                    String all = got.toString("ISO-8859-1");
                    seenPath[0] = all.substring(0, all.indexOf("\r\n"));
                    String hex = all.substring(head).trim();
                    Seal.Opened o = Seal.open(key, hex, System.currentTimeMillis(), new Seal.Seen());
                    OutputStream out = s.getOutputStream();
                    String body = status == 200 && o.status == Seal.OK && !reflect ? reply.of(o.body) : "";
                    String line = status == 200 && o.status != Seal.OK ? "500 Bad" : status == 200 ? "200 OK" : status + " X";
                    if (reflect) body = hex;
                    String lenHead = noLength || status == 204 && holdOpen ? "" : "Content-Length: " + body.length() + "\r\n";
                    out.write(("HTTP/1.1 " + line + "\r\n" + lenHead + (holdOpen ? "" : "Connection: close\r\n") + "\r\n" + body).getBytes("ISO-8859-1"));
                    out.flush();
                    if (holdOpen) Thread.sleep(3000);
                } catch (Exception ignored) {
                }
            }
        });
        t.setDaemon(true);
        t.start();
        return ss;
    }

    static void sendRoundTrip() throws Exception {
        TvHome.allowLoopback = true;
        try {
            final byte[] key = fill(32, 7);
            TvHome a = TvHome.at(tmp());
            a.join(key, "h", new ArrayList<TvHome.Member>());
            final String[] path = new String[1];
            ServerSocket ss = serve(key, new Reply() {
                public String of(JSONObject o) throws Exception {
                    return Seal.seal(key, "bb", System.currentTimeMillis(),
                        new JSONObject().put("echo", o.getString("kind")).put("who", o.getString("from")).put("n", o.getInt("n")));
                }
            }, 200, path);
            TvHome.Member m = new TvHome.Member("bb", "B", "127.0.0.1", ss.getLocalPort(), false, 0);
            JSONObject r = a.send(m, "places", new JSONObject().put("n", 3));
            check(path[0].equals("POST /handoff/msg HTTP/1.1"), "path: " + path[0]);
            check(r.getString("echo").equals("places") && r.getString("who").equals(a.tvId()) && r.getString("from").equals("bb") && r.getInt("n") == 3, "sealed both ways");
            ss.close();

            ss = serve(key, null, 204, path);
            check(a.send(new TvHome.Member("bb", "B", "127.0.0.1", ss.getLocalPort(), false, 0), "gone", new JSONObject()) == null, "204 is null");
            ss.close();

            ss = serve(key, null, 302, path);
            try {
                a.send(new TvHome.Member("bb", "B", "127.0.0.1", ss.getLocalPort(), false, 0), "gone", new JSONObject());
                check(false, "a redirect is an error");
            } catch (java.io.IOException expected) {
            }
            ss.close();

            // an answer sealed with another key, and one with a clock far off
            final byte[] other = fill(32, 8);
            ss = serve(key, new Reply() { public String of(JSONObject o) throws Exception { return Seal.seal(other, "bb", System.currentTimeMillis(), new JSONObject()); } }, 200, path);
            try {
                a.send(new TvHome.Member("bb", "B", "127.0.0.1", ss.getLocalPort(), false, 0), "places", new JSONObject());
                check(false, "wrong key refused");
            } catch (java.io.IOException expected) {
            }
            ss.close();
            ss = serve(key, new Reply() { public String of(JSONObject o) throws Exception { return Seal.seal(key, "bb", System.currentTimeMillis() - 600_000, new JSONObject()); } }, 200, path);
            try {
                a.send(new TvHome.Member("bb", "B", "127.0.0.1", ss.getLocalPort(), false, 0), "places", new JSONObject());
                check(false, "clock refused");
            } catch (java.io.IOException expected) {
                check(expected.getMessage().contains("clock"), "plain reason: " + expected.getMessage());
            }
            ss.close();
        } finally {
            TvHome.allowLoopback = false;
        }
    }

    /** Forget: the TVs left are told the new key under the old one, which is the only one they hold. */
    static void sendUnderOldKey() throws Exception {
        TvHome.allowLoopback = true;
        try {
            final byte[] old = fill(32, 7);
            TvHome a = TvHome.at(tmp());
            a.join(old, "h", new ArrayList<TvHome.Member>());
            byte[] fresh = a.forget("zz");
            check(fresh != null && !java.util.Arrays.equals(fresh, old), "a new key");
            Reply echo = new Reply() {
                public String of(JSONObject o) throws Exception {
                    return Seal.seal(old, "bb", System.currentTimeMillis(), new JSONObject().put("kind", o.getString("kind")));
                }
            };
            final String[] path = new String[1];
            ServerSocket ss = serve(old, echo, 200, path);   // one request each: a server holds the old key only
            try {
                a.send(new TvHome.Member("bb", "B", "127.0.0.1", ss.getLocalPort(), false, 0), "members", new JSONObject());
                check(false, "the new key isn't the one it holds");
            } catch (java.io.IOException expected) {
            }
            ss.close();
            ss = serve(old, echo, 200, path);
            check(a.send(old, new TvHome.Member("bb", "B", "127.0.0.1", ss.getLocalPort(), false, 0), "members", new JSONObject()).getString("kind").equals("members"),
                    "under the old key it opens");
            ss.close();
            try {
                a.send((byte[]) null, new TvHome.Member("bb", "B", "127.0.0.1", 9, false, 0), "members", new JSONObject());
                check(false, "no key, no message");
            } catch (java.io.IOException expected) {
            }
        } finally {
            TvHome.allowLoopback = false;
        }
    }

    static void sendEdges() throws Exception {
        TvHome.allowLoopback = true;
        try {
            final byte[] key = fill(32, 7);
            TvHome a = TvHome.at(tmp());
            a.join(key, "h", new ArrayList<TvHome.Member>());
            final String[] path = new String[1];
            Reply ok = new Reply() { public String of(JSONObject o) throws Exception { return Seal.seal(key, "bb", System.currentTimeMillis(), new JSONObject().put("x", 1)); } };

            noLength = true;
            ServerSocket ss = serve(key, ok, 200, path);
            check(a.send(new TvHome.Member("bb", "B", "127.0.0.1", ss.getLocalPort(), false, 0), "places", new JSONObject()).getInt("x") == 1, "no Content-Length: read to the end");
            ss.close();
            noLength = false;

            holdOpen = true;
            ss = serve(key, ok, 204, path);
            long t0 = System.currentTimeMillis();
            check(a.send(new TvHome.Member("bb", "B", "127.0.0.1", ss.getLocalPort(), false, 0), "gone", new JSONObject()) == null, "204 without headers is null");
            check(System.currentTimeMillis() - t0 < 2000, "and at once, not at the end of the connection");
            ss.close();
            holdOpen = false;

            reflect = true;
            ss = serve(key, ok, 200, path);
            try {
                a.send(new TvHome.Member("bb", "B", "127.0.0.1", ss.getLocalPort(), false, 0), "places", new JSONObject());
                check(false, "our own message coming back is refused");
            } catch (java.io.IOException expected) {
            }
            ss.close();
            reflect = false;

            // an answer from another TV than the one asked
            ss = serve(key, ok, 200, path);
            try {
                a.send(new TvHome.Member("zz", "Z", "127.0.0.1", ss.getLocalPort(), false, 0), "places", new JSONObject());
                check(false, "an answer from another tv is refused");
            } catch (java.io.IOException expected) {
            }
            ss.close();

            // a server that drips: the whole answer has a deadline
            final ServerSocket drip = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
            Thread th = new Thread(new Runnable() {
                public void run() {
                    try (Socket s = drip.accept()) {
                        s.getInputStream().read(new byte[4096]);
                        OutputStream out = s.getOutputStream();
                        out.write("HTTP/1.1 200 OK\r\nContent-Length: 1000\r\n\r\n".getBytes("ISO-8859-1"));
                        for (int i = 0; i < 100; i++) { out.write('a'); out.flush(); Thread.sleep(100); }
                    } catch (Exception ignored) {
                    }
                }
            });
            th.setDaemon(true);
            th.start();
            TvHome.deadlineMs = 700;
            t0 = System.currentTimeMillis();
            try {
                a.send(new TvHome.Member("bb", "B", "127.0.0.1", drip.getLocalPort(), false, 0), "places", new JSONObject());
                check(false, "a dripping TV hits the deadline");
            } catch (java.io.IOException expected) {
                check(expected.getMessage().contains("isn't answering"), "plain reason: " + expected.getMessage());
            }
            check(System.currentTimeMillis() - t0 < 2000, "within the deadline");
            drip.close();
        } finally {
            TvHome.allowLoopback = false;
            TvHome.deadlineMs = 10_000;
            noLength = holdOpen = reflect = false;
        }
    }

    static void sendRefusals() throws Exception {
        TvHome a = TvHome.at(tmp());
        try {
            a.send(member("bb", "192.168.1.20"), "places", new JSONObject());
            check(false, "no home, no send");
        } catch (java.io.IOException expected) {
        }
        a.join(fill(32, 1), "h", new ArrayList<TvHome.Member>());
        try {
            a.send(new TvHome.Member("bb", "B", "127.0.0.1", 1, false, 0), "places", new JSONObject());
            check(false, "loopback refused by default");
        } catch (java.io.IOException expected) {
        }
        try {
            a.send(new TvHome.Member("bb", "B", "8.8.8.8", 7084, false, 0), "places", new JSONObject());
            check(false, "public refused");
        } catch (java.io.IOException expected) {
        }
    }

    public static void main(String[] args) throws Exception {
        keepsIdAndKey();
        names();
        addressMovesById();
        publicAddressRefused();
        joinLeavesOldHome();
        forgetMakesNewKey();
        brokenFileSetAside();
        codeExpiresAndTries();
        threeAnswersClose();
        sharedFile();
        threadsLoseNothing();
        failedSaveKeepsState();
        badPortsAndHosts();
        sendRoundTrip();
        sendUnderOldKey();
        sendEdges();
        sendRefusals();
        System.out.println("TvHomeTest ok (" + checks + " checks)");
    }
}
