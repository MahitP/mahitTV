package dev.mahit.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.Charset;
import java.util.List;

/**
 * Settings › System › Other TVs, the doing of it (docs/superpowers/specs/2026-12-17-continue-on-any-tv-design.md): this
 * TV as the one that types the code, Forget, and how a paired TV is doing. Blocking: never on the main thread. No words
 * here: a Problem says which of a few things went wrong and Settings finds the line for it.
 */
final class OtherTvs {
    private OtherTvs() {}

    private static final Charset UTF8 = Charset.forName("UTF-8");

    /** What went wrong, in one of a few ways. */
    static final int CLOSED = 1, BUSY = 2, WAIT = 3, GONE = 4, CLOCK = 5, BAD = 6, UNTRUSTED = 7, SAVE = 8;

    static final class Problem extends IOException {
        final int why;

        Problem(int why) {
            super("other TVs: " + why);
            this.why = why;
        }
    }

    /** One HTTP answer: its status and its text. */
    interface Wire {
        String[] get(String path) throws IOException;

        String[] post(String path, String body) throws IOException;
    }

    /** What typing the code came to: PAIRED, WRONG (this many tries left), OVER (the code ran out). */
    static final class Result {
        static final int PAIRED = 0, WRONG = 1, OVER = 2;
        final int kind, tries;

        Result(int kind, int tries) {
            this.kind = kind;
            this.tries = tries;
        }
    }

    /** This TV pairing with `host`'s TV, from the code on that TV's screen. */
    static final class Link {
        private final TvHome home;
        private final Wire wire;
        private final TvHome.Member host;
        private final String myName;
        private final int myPort;
        private final Handoff.Finder finder;
        private boolean hostPaired;

        Link(TvHome home, Wire wire, TvHome.Member host, String myName, int myPort, Handoff.Finder finder) {
            this.finder = finder;
            this.home = home;
            this.wire = wire;
            this.host = host;
            this.myName = myName;
            this.myPort = myPort;
        }

        /** Whether that TV is in a home already (it says so when asked). */
        boolean hostPaired() throws IOException {
            String[] r = ask(false, "/handoff/hello", null);
            JSONObject o = json(r[1]);
            if (!r[0].equals("200") || o == null || !host.tv.equals(o.optString("tv"))) throw new Problem(BAD);
            hostPaired = o.optBoolean("paired");
            if (!o.optBoolean("pairing")) throw new Problem(CLOSED);
            return hostPaired;
        }

        /** That TV shows its code now; or a Problem. */
        void start() throws IOException, JSONException {
            String[] r = ask(true, "/handoff/pair/start", new JSONObject().put("tv", home.tvId()).put("name", myName).toString());
            if (r[0].equals("200")) return;
            JSONObject o = json(r[1]);
            String e = o == null ? "" : o.optString("error");
            throw new Problem(!r[0].equals("409") ? BAD : e.equals("closed") ? CLOSED : e.equals("busy") ? BUSY : e.equals("wait") ? WAIT : BAD);
        }

        /** The six arrows typed, as letters U D L R. Both homes are settled before this returns. */
        Result type(String code, long now) throws IOException, JSONException {
            TvHome.Pairing p = home.joinPairing(code, host.tv);
            String[] r1 = ask(true, "/handoff/pair/1", new JSONObject().put("tv", home.tvId()).put("X", Seal.hex(p.message())).toString());
            if (r1[0].equals("409")) return new Result(Result.OVER, 0);
            JSONObject one = json(r1[1]);
            byte[] y = one == null ? null : Seal.hex(one.optString("Y")), proof = one == null ? null : Seal.hex(one.optString("confirmH"));
            if (!r1[0].equals("200") || y == null || proof == null) throw new Problem(BAD);
            int tries = Math.max(0, one.optInt("tries"));
            if (!p.receive(y, proof)) return tries > 0 ? new Result(Result.WRONG, tries) : new Result(Result.OVER, 0);
            byte[] session = p.sessionKey();
            JSONObject two = new JSONObject().put("tv", home.tvId()).put("confirmJ", Seal.hex(p.confirm()));
            if (myPort > 0) two.put("port", myPort);
            byte[] mine = home.key();
            if (mine != null && !hostPaired) {   // a TV with a home meets one with none: that one joins this one's home
                JSONArray all = new JSONArray();
                for (TvHome.Member m : home.members()) all.put(m.json());
                two.put("box", Seal.seal(session, home.tvId(), now, new JSONObject().put("home_key", Seal.hex(mine)).put("home", home.home()).put("members", all)));
            }
            String[] r2 = ask(true, "/handoff/pair/2", two.toString());
            if (r2[0].equals("409")) return new Result(Result.OVER, 0);
            if (r2[0].equals("403")) return new Result(Result.WRONG, Math.max(0, tries));
            if (!r2[0].equals("200")) throw new Problem(BAD);
            Seal.Opened o = Seal.open(session, r2[1].trim(), now, new Seal.Seen());
            if (o.status == Seal.CLOCK) throw new Problem(CLOCK);
            if (o.status != Seal.OK || !host.tv.equals(o.body.optString("from"))) throw new Problem(UNTRUSTED);
            try {
                if (o.body.optBoolean("joined")) {
                    List<TvHome.Member> mine2 = home.members();
                    TvHome.Member h = new TvHome.Member(host.tv, host.name, host.host, host.port, false, now);
                    home.add(h);
                    tell(mine2, h);
                } else {
                    byte[] key = Seal.hex(o.body.optString("home_key"));
                    String id = o.body.optString("home");
                    if (key == null || key.length != 32 || id.isEmpty()) throw new Problem(BAD);
                    home.join(key, id, Handoff.members(o.body));
                }
            } catch (IOException e) {
                if (e instanceof Problem) throw e;
                throw new Problem(SAVE);
            } catch (IllegalArgumentException e) {
                throw new Problem(BAD);
            }
            return new Result(Result.PAIRED, 0);
        }

        /** The host joined this home: the TVs here that don't know it yet are told (one that's off is told by the next `members`). */
        private void tell(List<TvHome.Member> others, TvHome.Member h) {
            JSONArray one = new JSONArray().put(h.json());
            for (TvHome.Member m : others) {
                if (m.web || m.tv.equals(h.tv)) continue;
                try {
                    Handoff.deliver(home, m, "members", stamp(new JSONObject().put("home", home.home()).put("members", one), m, home, myName, myPort), finder);
                } catch (IOException | JSONException e) {
                    AppLog.w("other TVs: a TV wasn't told");
                }
            }
        }

        private String[] ask(boolean post, String path, String body) throws IOException {
            try {
                return post ? wire.post(path, body) : wire.get(path);
            } catch (Problem e) {
                throw e;
            } catch (IOException e) {
                throw new Problem(GONE);
            }
        }
    }

    /** `body` as a message to `m`: whom it's for, who sends it, and where. */
    static JSONObject stamp(JSONObject body, TvHome.Member m, TvHome home, String tvName, int port) throws JSONException {
        body.put("for", m.tv).put("name", home.name(tvName));
        if (port > 0) body.put("port", port);
        return body;
    }

    /**
     * Forget a TV: a new key for the home, which the TVs left are told under the old one. Forgetting the last leaves the
     * home. Returns how many of those couldn't be told (off, or a web app): they must be paired again.
     */
    static int forget(TvHome home, String tvName, int port, String tv, Handoff.Finder finder) throws IOException {
        byte[] old = home.key();
        if (old == null) return 0;
        byte[] fresh = home.forget(tv);
        List<TvHome.Member> left = home.members();
        if (left.isEmpty()) {
            home.leave();
            return 0;
        }
        int missed = 0;
        try {
            JSONArray all = new JSONArray();
            for (TvHome.Member m : left) all.put(m.json());
            for (TvHome.Member m : left) {
                if (m.web) {
                    missed++;
                    continue;
                }
                try {
                    JSONObject body = new JSONObject().put("home", home.home()).put("home_key", Seal.hex(fresh)).put("members", all);
                    Handoff.deliver(home, old, m, "members", stamp(body, m, home, tvName, port), finder);
                } catch (IOException e) {
                    missed++;
                }
            }
        } catch (JSONException e) {
            throw new IOException("couldn't write the message");
        }
        return missed;
    }

    /** Leave the home: every TV is told `left` (sealed with the home's key), then this one forgets the key whatever answered. Returns how many weren't told. */
    static int leave(TvHome home, String tvName, int port, Handoff.Finder finder) throws IOException {
        if (home.key() == null) return 0;
        int missed = 0;
        for (TvHome.Member m : home.members()) {
            try {
                if (m.web) throw new IOException("web");
                Handoff.deliver(home, m, "left", stamp(new JSONObject(), m, home, tvName, port), finder);
            } catch (IOException | JSONException e) {
                missed++;
            }
        }
        home.leave();
        return missed;
    }

    /** A TV's clock that reads before this app was installed here has stopped, or lost its time: its own, not the other's. */
    static boolean thisClockOff(long now, long installed) {
        return now < installed - 86_400_000L;
    }

    /** True when a send failed because the clocks of the two TVs are far apart. */
    static boolean clockOff(IOException e) {
        return e instanceof Problem ? ((Problem) e).why == CLOCK : e.getMessage() != null && e.getMessage().contains("clock");
    }

    /** The six arrows as letters from the keys pressed; null for another key. Physical: Arabic and Hebrew don't swap them. */
    static String letter(int keyCode) {
        switch (keyCode) {
            case android.view.KeyEvent.KEYCODE_DPAD_UP: return "U";
            case android.view.KeyEvent.KEYCODE_DPAD_DOWN: return "D";
            case android.view.KeyEvent.KEYCODE_DPAD_LEFT: return "L";
            case android.view.KeyEvent.KEYCODE_DPAD_RIGHT: return "R";
            default: return null;
        }
    }

    // MARK: - Plain HTTP to another TV's pairing routes (private IPv4 only, no redirects, 10 s in all)

    static Wire http(final String host, final int port) {
        return new Wire() {
            @Override public String[] get(String path) throws IOException {
                return request(host, port, "GET", path, null);
            }

            @Override public String[] post(String path, String body) throws IOException {
                return request(host, port, "POST", path, body);
            }
        };
    }

    static String[] request(String host, int port, String method, String path, String body) throws IOException {
        if (!host.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}") || !(MoveTv.privateIp(host) || TvHome.allowLoopback && host.equals("127.0.0.1"))) {
            throw new IOException("that TV's address isn't on your network");
        }
        if (port < 1 || port > 65535) throw new IOException("that TV's port isn't valid");
        byte[] payload = body == null ? new byte[0] : body.getBytes(UTF8);
        long end = System.currentTimeMillis() + 10_000;
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(InetAddress.getByName(host), port), 1500);
            s.setSoTimeout((int) Math.max(1, Math.min(8000, end - System.currentTimeMillis())));
            OutputStream out = s.getOutputStream();
            out.write((method + " " + path + " HTTP/1.1\r\nHost: " + host + ":" + port + "\r\nContent-Type: text/plain\r\nContent-Length: "
                    + payload.length + "\r\nConnection: close\r\n\r\n").getBytes(UTF8));
            out.write(payload);
            out.flush();
            InputStream in = s.getInputStream();
            ByteArrayOutputStream got = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) >= 0; ) {
                got.write(buf, 0, n);
                if (got.size() > 80 * 1024) throw new IOException("that TV's answer was too long");
                s.setSoTimeout((int) Math.max(1, Math.min(8000, end - System.currentTimeMillis())));
                if (System.currentTimeMillis() > end) throw new java.net.SocketTimeoutException();
            }
            String all = new String(got.toByteArray(), UTF8);
            int cut = all.indexOf("\r\n\r\n");
            String[] first = cut < 0 ? new String[0] : all.substring(0, all.indexOf("\r\n")).split(" ");
            if (first.length < 2 || !first[0].startsWith("HTTP/") || !first[1].matches("[0-9]{3}")) throw new IOException("that TV didn't answer properly");
            return new String[] {first[1], all.substring(cut + 4)};
        }
    }

    private static JSONObject json(String s) {
        try {
            return new JSONObject(s == null ? "" : s.trim());
        } catch (JSONException e) {
            return null;
        }
    }
}
