package dev.mahit.tv;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.channels.FileLock;
import java.nio.charset.Charset;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The home of this TV for "Continue on any TV": its id, the home's key, and the other TVs with their addresses
 * (files/tvs/home.json, private app storage). Also the pairing state and the client that sends sealed messages.
 * The file is shared by two processes (:home and :keys) and any number of instances, so nothing is kept in memory:
 * readers read the file, writers read it again under a lock, then write a new file and rename it. The key is never logged.
 */
final class TvHome {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final SecureRandom RANDOM = new SecureRandom();
    static final long CODE_MS = 120_000;
    static final int TRIES = 3;
    private static final int ANSWER_MAX = 64 * 1024, HEAD_MAX = 8192;
    private static final long SEEN_REFRESH_MS = 600_000;
    /** FileLock throws inside one process when two threads ask, so threads queue here first. */
    private static final Object JVM_LOCK = new Object();

    /** Tests only: lets send() reach 127.0.0.1. */
    static boolean allowLoopback = false;
    /** The whole of a send(), in ms (settable for tests). */
    static long deadlineMs = 10_000;

    /** An error whose text is fit to show on the TV. */
    private static final class Plain extends IOException {
        Plain(String why) { super(why); }
    }

    /** One other TV of the home. `seen` is the last time it answered or was found (ms). */
    static final class Member {
        final String tv, name, host;
        final int port;
        final boolean web;
        final long seen;

        Member(String tv, String name, String host, int port, boolean web, long seen) {
            this.tv = tv; this.name = name; this.host = host; this.port = port; this.web = web; this.seen = seen;
        }

        JSONObject json() {
            try {
                return new JSONObject().put("tv", tv).put("name", name).put("host", host).put("port", port).put("web", web).put("seen", seen);
            } catch (Exception e) {
                throw new IllegalStateException(e); // android.jar's put() declares JSONException; only a NaN can raise it
            }
        }

        /** Null when there is no id or the port is out of range. */
        static Member of(JSONObject o) {
            String tv = o.optString("tv", "");
            int port = o.optInt("port", 7084);
            return tv.isEmpty() || !portOk(port) ? null : new Member(tv, o.optString("name", ""), o.optString("host", ""), port, o.optBoolean("web"), o.optLong("seen"));
        }
    }

    /** What is on disk. */
    private static final class State {
        String tv;
        byte[] key;
        String home;
        final List<Member> members = new ArrayList<>();
        boolean exists, broken;
    }

    private interface Edit { boolean apply(State s) throws IOException; } // true: write it

    private final File dir, file, lockFile;
    private volatile String tvId; // the last id seen; the file's wins
    private final Seal.Seen seen = new Seal.Seen();

    private TvHome(File dir) {
        this.dir = dir;
        this.file = new File(dir, "home.json");
        this.lockFile = new File(dir, "home.lock");
        this.tvId = randomHex(8);
    }

    static TvHome at(File filesDir) {
        TvHome h = new TvHome(new File(filesDir, "tvs"));
        try {
            h.change(new Edit() { public boolean apply(State s) { return false; } }); // makes the id, sets a broken file aside
        } catch (IOException e) {
            android.util.Log.i("Welly", "TV home not saved: " + e.getMessage()); // this run's id stays in memory
        }
        return h;
    }

    // ---- reading (what is on disk now)

    private State read() {
        State s = new State();
        if (!file.exists()) return s;
        s.exists = true;
        try {
            JSONObject o = new JSONObject(new String(readAll(file), UTF8));
            String id = o.optString("tv", "");
            if (!id.matches("[0-9a-f]{16}")) { s.broken = true; return s; }
            s.tv = id;
            String k = o.optString("key", "");
            if (!k.isEmpty()) {
                byte[] kb = Seal.hex(k);
                if (kb == null || kb.length != 32 || o.optString("home", "").isEmpty()) { s.broken = true; return s; }
                s.key = kb;
                s.home = o.optString("home");
                JSONArray a = o.optJSONArray("members");
                for (int i = 0; a != null && i < a.length(); i++) {
                    JSONObject mo = a.optJSONObject(i);
                    Member m = mo == null ? null : Member.of(mo);
                    if (m != null) s.members.add(m);
                }
            }
        } catch (Exception e) {
            s = new State();
            s.exists = s.broken = true;
        }
        return s;
    }

    String tvId() {
        State s = read();
        if (s.tv != null) tvId = s.tv;
        return tvId;
    }

    /** The TV's own name if it has one, else "TV " and the first 4 hex of its id. */
    String name(String tvName) {
        return tvName != null && !tvName.trim().isEmpty() ? tvName.trim() : "TV " + tvId().substring(0, 4);
    }

    byte[] key() { return read().key; }

    String home() { return read().home; }

    List<Member> members() { return read().members; }

    // ---- changing

    /** Under both locks: reads the file afresh, applies the edit, writes it (temp file, fsync, rename). Nothing changes if that fails. */
    private void change(Edit e) throws IOException {
        synchronized (JVM_LOCK) {
            dir.mkdirs();
            try (RandomAccessFile raf = new RandomAccessFile(lockFile, "rw"); FileLock l = raf.getChannel().lock()) {
                State s = read();
                boolean write = !s.exists;
                if (s.tv == null) { // no file, or a broken one (set aside, never wiped)
                    boolean wasBroken = s.broken;
                    if (wasBroken && !file.renameTo(new File(dir, "home.json.broken-" + System.currentTimeMillis()))) throw new Plain("couldn't set the broken file aside");
                    s = new State();
                    s.tv = wasBroken ? randomHex(8) : tvId;
                    write = true;
                } else if (s.broken) { // a bad key: keep the id, no home
                    if (!file.renameTo(new File(dir, "home.json.broken-" + System.currentTimeMillis()))) throw new Plain("couldn't set the broken file aside");
                    State fresh = new State();
                    fresh.tv = s.tv;
                    s = fresh;
                    write = true;
                }
                if (e.apply(s)) write = true;
                if (write) save(s);
                tvId = s.tv;
            } catch (java.nio.channels.OverlappingFileLockException x) {
                throw new Plain("the TV's home file is busy");
            } catch (Plain x) {
                throw x;
            } catch (IOException x) {
                throw new Plain("couldn't save this TV's home");
            }
        }
    }

    /** Starts a home of one (the host of the first pairing): a new key and id, only when it has none. */
    void startHome(final SecureRandom r) throws IOException {
        change(new Edit() {
            public boolean apply(State s) {
                if (s.key != null) return false;
                s.key = new byte[32];
                r.nextBytes(s.key);
                s.home = randomHex(8);
                return true;
            }
        });
    }

    /** Adds a TV, or updates it when the id is known. Only a private IPv4 address and a real port are kept. */
    void add(final Member m) throws IOException {
        if (!okHost(m.host) || !portOk(m.port)) return;
        change(new Edit() {
            public boolean apply(State s) {
                if (s.key == null || m.tv.equals(s.tv)) return false;
                for (int i = 0; i < s.members.size(); i++) {
                    if (s.members.get(i).tv.equals(m.tv)) { s.members.set(i, m); return true; }
                }
                s.members.add(m);
                return true;
            }
        });
    }

    /** A TV was found at this address (UDP answer, a hello, a message from it): only a member, only a private address. Saved only if it moved or `seen` is old. */
    void saw(final String tv, final String host, final int port) {
        if (!okHost(host) || !portOk(port)) return;
        try {
            change(new Edit() {
                public boolean apply(State s) {
                    long now = System.currentTimeMillis();
                    for (int i = 0; i < s.members.size(); i++) {
                        Member m = s.members.get(i);
                        if (!m.tv.equals(tv)) continue;
                        if (m.host.equals(host) && m.port == port && now - m.seen < SEEN_REFRESH_MS) return false;
                        s.members.set(i, new Member(m.tv, m.name, host, port, m.web, now));
                        return true;
                    }
                    return false;
                }
            });
        } catch (IOException e) {
            android.util.Log.i("Welly", "TV address not saved: " + e.getMessage());
        }
    }

    /** Replaces any old home (the caller asked first). This TV itself, bad addresses and ports, and repeated ids are left out. */
    void join(final byte[] newKey, final String newHome, final List<Member> list) throws IOException {
        if (newKey == null || newKey.length != 32 || newHome == null || newHome.isEmpty()) throw new IllegalArgumentException("bad home");
        change(new Edit() {
            public boolean apply(State s) {
                s.key = newKey.clone();
                s.home = newHome;
                s.members.clear();
                outer:
                for (Member m : list) {
                    if (m.tv.equals(s.tv) || !okHost(m.host) || !portOk(m.port)) continue;
                    for (Member x : s.members) if (x.tv.equals(m.tv)) continue outer;
                    s.members.add(m);
                }
                return true;
            }
        });
    }

    void leave() throws IOException {
        change(new Edit() {
            public boolean apply(State s) {
                s.key = null;
                s.home = null;
                s.members.clear();
                return true;
            }
        });
    }

    /**
     * Drops a TV, makes and stores a new key, returns it. Null when not in a home. The caller sends `members`
     * (with the new key inside) to each remaining member sealed with the OLD key, so read key() first.
     */
    byte[] forget(final String tv) throws IOException {
        final byte[][] out = new byte[1][];
        change(new Edit() {
            public boolean apply(State s) {
                if (s.key == null) return false;
                for (int i = s.members.size() - 1; i >= 0; i--) if (s.members.get(i).tv.equals(tv)) s.members.remove(i);
                s.key = new byte[32];
                RANDOM.nextBytes(s.key);
                out[0] = s.key.clone();
                return true;
            }
        });
        return out[0];
    }

    /** Drops one TV and nothing else: the key stays (it left; it forgets the key itself). */
    void remove(final String tv) throws IOException {
        change(new Edit() {
            public boolean apply(State s) {
                boolean any = false;
                for (int i = s.members.size() - 1; i >= 0; i--) if (s.members.get(i).tv.equals(tv)) { s.members.remove(i); any = true; }
                return any;
            }
        });
    }

    private void save(State s) throws IOException {
        JSONObject o = new JSONObject();
        try {
            o.put("tv", s.tv);
            if (s.key != null) {
                JSONArray a = new JSONArray();
                for (Member m : s.members) a.put(m.json());
                o.put("key", Seal.hex(s.key)).put("home", s.home).put("members", a);
            }
        } catch (Exception e) {
            throw new IOException(e);
        }
        File tmp = File.createTempFile("home-", ".tmp", dir);
        try {
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(o.toString().getBytes(UTF8));
                out.getFD().sync();
            }
            if (!tmp.renameTo(file)) throw new IOException("rename failed");
        } finally {
            if (tmp.exists()) tmp.delete();
        }
    }

    private static boolean portOk(int p) {
        return p >= 1 && p <= 65535;
    }

    /** Four ASCII decimal numbers that are a private address (or 127.0.0.1 for tests). */
    private static byte[] ip4(String ip) {
        if (ip == null || !ip.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) return null;
        if (!(allowLoopback && ip.equals("127.0.0.1")) && !MoveTv.privateIp(ip)) return null;
        String[] p = ip.split("\\.");
        byte[] b = new byte[4];
        for (int i = 0; i < 4; i++) b[i] = (byte) Integer.parseInt(p[i]);
        return b;
    }

    private static boolean okHost(String ip) {
        return ip4(ip) != null;
    }

    // ---- client

    /**
     * Sends one sealed message (the body plus `kind`) to a member and opens its sealed answer; null on 204.
     * Plain socket HTTP, a private IPv4 host only, no name lookup, no redirects, 10 s in all. The answer must come
     * from that member. The reason of an IOException is fit to show.
     */
    JSONObject send(Member m, String kind, JSONObject body) throws IOException {
        return send(read().key, m, kind, body);
    }

    /** The same under `k`: Forget tells the TVs left about the new key under the old one, which they still hold. */
    JSONObject send(byte[] k, Member m, String kind, JSONObject body) throws IOException {
        State st = read();
        if (k == null) throw new Plain("this TV isn't in a home yet");
        byte[] addr = ip4(m.host);
        if (addr == null) throw new Plain("that TV's address isn't on your network");
        if (!portOk(m.port)) throw new Plain("that TV's port isn't valid");
        byte[] payload;
        try {
            payload = Seal.seal(k, st.tv, System.currentTimeMillis(), new JSONObject(body == null ? "{}" : body.toString()).put("kind", kind)).getBytes(UTF8);
        } catch (Exception e) {
            throw new Plain("the message couldn't be written");
        }
        byte[] head = ("POST /handoff/msg HTTP/1.1\r\nHost: " + m.host + ":" + m.port + "\r\nContent-Type: text/plain\r\nContent-Length: "
            + payload.length + "\r\nConnection: close\r\n\r\n").getBytes(UTF8);
        long end = System.currentTimeMillis() + deadlineMs;
        byte[] answer;
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(InetAddress.getByAddress(addr), m.port), (int) Math.max(1, Math.min(1500, end - System.currentTimeMillis())));
            OutputStream out = s.getOutputStream();
            s.setSoTimeout(left(end));
            out.write(head);
            out.write(payload);
            out.flush();
            answer = readAnswer(s, end);
        } catch (Plain e) {
            throw e;
        } catch (SocketTimeoutException e) {
            throw new Plain("that TV isn't answering");
        } catch (IOException e) {
            throw new Plain("couldn't reach that TV");
        }
        if (answer == null) return null;
        Seal.Opened o = Seal.open(k, new String(answer, UTF8).trim(), System.currentTimeMillis(), seen);
        if (o.status == Seal.CLOCK) throw new Plain("that TV's clock is off");
        if (o.status != Seal.OK || !m.tv.equals(o.body.optString("from"))) throw new Plain("that TV's answer couldn't be trusted");
        return o.body;
    }

    private static int left(long end) throws SocketTimeoutException {
        long l = end - System.currentTimeMillis();
        if (l <= 0) throw new SocketTimeoutException();
        return (int) Math.min(8000, l);
    }

    /** The body of a 200 (to Content-Length, else to the end, at most 64 KB); null for a 204, whatever its headers say. */
    private static byte[] readAnswer(Socket s, long end) throws IOException {
        InputStream in = s.getInputStream();
        ByteArrayOutputStream got = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int headEnd = -1;
        long need = -1;
        while (true) {
            if (headEnd >= 0 && need >= 0 && got.size() - headEnd >= need) break;
            s.setSoTimeout(left(end));
            int n = in.read(buf);
            if (n < 0) break;
            got.write(buf, 0, n);
            if (headEnd < 0) {
                String so = got.toString("ISO-8859-1");
                int e = so.indexOf("\r\n\r\n");
                if (e < 0) {
                    if (got.size() > HEAD_MAX) throw new Plain("that TV didn't answer properly");
                    continue;
                }
                headEnd = e + 4;
                String[] lines = so.substring(0, e).split("\r\n");
                String[] first = lines[0].split(" ");
                if (first.length < 2 || !first[0].startsWith("HTTP/")) throw new Plain("that TV didn't answer properly");
                if (first[1].equals("204")) return null;
                if (!first[1].equals("200")) throw new Plain("that TV answered " + first[1]);
                for (String h : lines) {
                    String low = h.toLowerCase(java.util.Locale.ROOT);
                    if (low.startsWith("transfer-encoding:")) throw new Plain("that TV didn't answer properly");
                    if (low.startsWith("content-length:")) {
                        String v = low.substring(15).trim();
                        if (!v.matches("[0-9]{1,9}")) throw new Plain("that TV didn't answer properly");
                        need = Long.parseLong(v);
                        if (need > ANSWER_MAX) throw new Plain("that TV's answer was too long");
                    }
                }
            }
            if (headEnd >= 0 && got.size() - headEnd > ANSWER_MAX) throw new Plain("that TV's answer was too long");
        }
        if (headEnd < 0) throw new Plain("that TV didn't answer properly");
        byte[] all = got.toByteArray();
        int len = all.length - headEnd;
        if (need >= 0 && len < need) throw new Plain("that TV's answer was cut short");
        if (need >= 0) len = (int) need;
        byte[] body = new byte[len];
        System.arraycopy(all, headEnd, body, 0, len);
        return body;
    }

    // ---- pairing

    /** The host's side: shows the code, answers a joiner's X, checks its proof. */
    Pairing hostPairing(SecureRandom r, long now) {
        return new Pairing(true, Spake2.newCode(r), tvId(), null, now);
    }

    /** The joiner's side: the code the person typed and the host's tv id. */
    Pairing joinPairing(String code, String hostTv) {
        return new Pairing(false, code, tvId(), hostTv, 0);
    }

    static final class Pairing {
        private final boolean host;
        private String code; // null once the pairing is over
        private final String me, other;
        private final long made;
        private int tries = TRIES;
        private boolean done, received, ok;
        private Spake2 sp;

        private Pairing(boolean host, String code, String me, String other, long made) {
            this.host = host; this.code = code; this.me = me; this.other = other; this.made = made;
        }

        /** The host's code to show; null once the pairing is over. */
        synchronized String code() { return code; }

        /**
         * Host: can still answer or finish. Every answer gives away one guess at the code, so each costs a try,
         * and three end it; the last answer given may still be finished within the 2 minutes.
         */
        synchronized boolean open(long now) {
            boolean open = host && !done && now - made < CODE_MS && (tries > 0 || sp != null);
            if (!open && host) code = null;
            return open;
        }

        /** Host: {Y, confirmH} for the joiner's X, or null when closed or X is no good. A new answer replaces the one before. */
        synchronized byte[][] answer(String joinerTv, byte[] x, long now) {
            if (!open(now) || tries == 0) return null;
            tries--;
            sp = null;
            Spake2 s = new Spake2(false, code, joinerTv, me); // a new exchange for each try
            if (!s.receive(x)) return null;
            sp = s;
            return new byte[][] {s.message(), s.myConfirm()};
        }

        /** Host: the session key when the joiner's proof is right, else null (the answer is spent). */
        synchronized byte[] finish(byte[] confirmJ, long now) {
            if (!open(now) || sp == null) return null;
            Spake2 s = sp;
            sp = null;
            if (!s.checkConfirm(confirmJ)) { open(now); return null; }
            done = true;
            code = null;
            return s.sessionKey();
        }

        private Spake2 joiner() {
            if (sp == null) sp = new Spake2(true, code, me, other);
            return sp;
        }

        /** Joiner: X. */
        synchronized byte[] message() { return joiner().message(); }

        /** Joiner: true when the host proves it knew the same code. */
        synchronized boolean receive(byte[] y, byte[] confirmH) {
            if (received) return false;
            received = true;
            Spake2 s = joiner();
            ok = s.receive(y) && s.checkConfirm(confirmH);
            return ok;
        }

        synchronized byte[] confirm() {
            if (!ok) throw new IllegalStateException("the host hasn't proved itself");
            return sp.myConfirm();
        }

        synchronized byte[] sessionKey() {
            if (!ok) throw new IllegalStateException("the host hasn't proved itself");
            return sp.sessionKey();
        }
    }

    private static byte[] readAll(File f) throws IOException {
        try (InputStream in = new java.io.FileInputStream(f)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
            return b.toByteArray();
        }
    }

    private static String randomHex(int bytes) {
        byte[] b = new byte[bytes];
        RANDOM.nextBytes(b);
        return Seal.hex(b);
    }
}
