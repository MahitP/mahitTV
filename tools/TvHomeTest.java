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

        // a wrong code never gets the session
        TvHome.Pairing h2 = h.hostPairing(new SecureRandom(), t);
        String wrong = h2.code().equals("UUUUUU") ? "DDDDDD" : "UUUUUU";
        TvHome.Pairing j2 = j.joinPairing(wrong, h.tvId());
        byte[][] a2 = h2.answer(j.tvId(), j2.message(), t);
        check(a2 != null && !j2.receive(a2[0], a2[1]), "joiner refuses a host with another code");
        check(h2.finish(j2.confirm(), t) == null && h2.open(t), "one wrong confirm costs a try, still open");

        // three wrong confirms end it, even for the right code
        for (int i = 0; i < 2; i++) {
            TvHome.Pairing jx = j.joinPairing(wrong, h.tvId());
            byte[][] ax = h2.answer(j.tvId(), jx.message(), t);
            check(ax != null && !jx.receive(ax[0], ax[1]), "answers while open");
            check(h2.finish(jx.confirm(), t) == null, "wrong confirm");
        }
        check(!h2.open(t), "closed after 3 wrong");
        TvHome.Pairing jr = j.joinPairing(h2.code(), h.tvId());
        check(h2.answer(j.tvId(), jr.message(), t) == null, "no answer once closed");

        // two minutes
        TvHome.Pairing h3 = h.hostPairing(new SecureRandom(), t);
        check(h3.open(t + 119_999) && !h3.open(t + 120_000), "the code lasts 2 minutes");
        TvHome.Pairing j3 = j.joinPairing(h3.code(), h.tvId());
        check(h3.answer(j.tvId(), j3.message(), t + 120_000) == null, "late: no answer");

        // finish without answer, and junk X
        TvHome.Pairing h4 = h.hostPairing(new SecureRandom(), t);
        check(h4.finish(new byte[32], t) == null, "finish before answer");
        check(h4.answer(j.tvId(), new byte[]{1}, t) == null, "junk X refused");
    }

    // A one-shot TV: reads one request, answers with `reply` built from the opened body.
    interface Reply { String of(JSONObject opened) throws Exception; }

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
                    String body = status == 200 && o.status == Seal.OK ? reply.of(o.body) : "";
                    String line = status == 200 && o.status != Seal.OK ? "500 Bad" : status == 200 ? "200 OK" : status + " X";
                    out.write(("HTTP/1.1 " + line + "\r\nContent-Length: " + body.length() + "\r\nConnection: close\r\n\r\n" + body).getBytes("ISO-8859-1"));
                    out.flush();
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
        sendRoundTrip();
        sendRefusals();
        System.out.println("TvHomeTest ok (" + checks + " checks)");
    }
}
