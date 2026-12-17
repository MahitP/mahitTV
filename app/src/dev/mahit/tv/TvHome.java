package dev.mahit.tv;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.Charset;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The home of this TV for "Continue on any TV": its id, the home's key, and the other TVs with their addresses
 * (files/tvs/home.json, private app storage). Also the pairing state and the client that sends sealed messages.
 * The key is never logged.
 */
final class TvHome {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final SecureRandom RANDOM = new SecureRandom();
    static final long CODE_MS = 120_000;
    static final int TRIES = 3;
    private static final int ANSWER_MAX = 64 * 1024;

    /** Tests only: lets send() reach 127.0.0.1. */
    static boolean allowLoopback = false;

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

        static Member of(JSONObject o) {
            String tv = o.optString("tv", "");
            return tv.isEmpty() ? null : new Member(tv, o.optString("name", ""), o.optString("host", ""), o.optInt("port", 7084), o.optBoolean("web"), o.optLong("seen"));
        }
    }

    private final File file;
    private final String tvId;
    private byte[] key;
    private String home;
    private final List<Member> members = new ArrayList<>();
    private final Seal.Seen seen = new Seal.Seen();

    private TvHome(File file, String tvId) {
        this.file = file;
        this.tvId = tvId;
    }

    static TvHome at(File filesDir) {
        File dir = new File(filesDir, "tvs");
        dir.mkdirs();
        File f = new File(dir, "home.json");
        TvHome h = null;
        if (f.exists()) {
            try {
                h = parse(f, new JSONObject(new String(read(f), UTF8)));
            } catch (Exception e) {
                h = null;
            }
            if (h == null) f.renameTo(new File(dir, "home.json.broken-" + System.currentTimeMillis())); // set aside, never wiped
        }
        if (h == null) {
            h = new TvHome(f, randomHex(8));
            h.save();
        }
        return h;
    }

    private static TvHome parse(File f, JSONObject o) {
        String id = o.optString("tv", "");
        if (!id.matches("[0-9a-f]{16}")) return null;
        TvHome h = new TvHome(f, id);
        String k = o.optString("key", "");
        if (!k.isEmpty()) {
            byte[] kb = Seal.hex(k);
            if (kb == null || kb.length != 32 || o.optString("home", "").isEmpty()) return null;
            h.key = kb;
            h.home = o.optString("home");
            JSONArray a = o.optJSONArray("members");
            for (int i = 0; a != null && i < a.length(); i++) {
                Member m = Member.of(a.optJSONObject(i) == null ? new JSONObject() : a.optJSONObject(i));
                if (m != null) h.members.add(m);
            }
        }
        return h;
    }

    String tvId() { return tvId; }

    /** The TV's own name if it has one, else "TV " and the first 4 hex of its id. */
    String name(String tvName) {
        return tvName != null && !tvName.trim().isEmpty() ? tvName.trim() : "TV " + tvId.substring(0, 4);
    }

    synchronized byte[] key() { return key == null ? null : key.clone(); }

    synchronized String home() { return home; }

    synchronized List<Member> members() { return new ArrayList<>(members); }

    /** Starts a home of one (the host of the first pairing): a new key and id, only when it has none. */
    synchronized void startHome(SecureRandom r) {
        if (key != null) return;
        key = new byte[32];
        r.nextBytes(key);
        home = randomHex(8);
        save();
    }

    /** Adds a TV, or updates it when the id is known. Only a private IPv4 address is kept. */
    synchronized void add(Member m) {
        if (key == null || m.tv.equals(tvId) || !okHost(m.host)) return;
        for (int i = 0; i < members.size(); i++) {
            if (members.get(i).tv.equals(m.tv)) { members.set(i, m); save(); return; }
        }
        members.add(m);
        save();
    }

    /** A TV was found at this address (UDP answer, a hello, a message from it): only a member, only a private address. */
    synchronized void saw(String tv, String host, int port) {
        if (!okHost(host) || port < 1 || port > 65535) return;
        for (int i = 0; i < members.size(); i++) {
            Member m = members.get(i);
            if (m.tv.equals(tv)) {
                members.set(i, new Member(m.tv, m.name, host, port, m.web, System.currentTimeMillis()));
                save();
                return;
            }
        }
    }

    /** Replaces any old home (the caller asked first). This TV itself and public addresses are left out of the list. */
    synchronized void join(byte[] newKey, String newHome, List<Member> list) {
        if (newKey == null || newKey.length != 32 || newHome == null || newHome.isEmpty()) throw new IllegalArgumentException("bad home");
        key = newKey.clone();
        home = newHome;
        members.clear();
        for (Member m : list) if (!m.tv.equals(tvId) && okHost(m.host)) members.add(m);
        save();
    }

    synchronized void leave() {
        key = null;
        home = null;
        members.clear();
        save();
    }

    /**
     * Drops a TV, makes and stores a new key, returns it. Null when not in a home. The caller sends `members`
     * (with the new key inside) to each remaining member sealed with the OLD key, so keep the old key() until then.
     */
    synchronized byte[] forget(String tv) {
        if (key == null) return null;
        for (int i = members.size() - 1; i >= 0; i--) if (members.get(i).tv.equals(tv)) members.remove(i);
        key = new byte[32];
        RANDOM.nextBytes(key);
        save();
        return key.clone();
    }

    private static boolean okHost(String ip) {
        if (ip == null) return false;
        if (allowLoopback && ip.equals("127.0.0.1")) return true;
        try {
            return MoveTv.privateIp(ip);
        } catch (NumberFormatException e) {
            return false;
        }
    }

    // ---- client

    /**
     * Sends one sealed message (the body plus `kind`) to a member and opens its sealed answer; null on 204.
     * Plain socket HTTP, a private IPv4 host only, no redirects. The reason of an IOException is fit to show.
     */
    JSONObject send(Member m, String kind, JSONObject body) throws IOException {
        byte[] k;
        synchronized (this) { k = key; }
        if (k == null) throw new IOException("this TV isn't in a home yet");
        if (!okHost(m.host)) throw new IOException("that TV's address isn't on your network");
        byte[] payload;
        try {
            payload = Seal.seal(k, tvId, System.currentTimeMillis(), new JSONObject(body.toString()).put("kind", kind)).getBytes(UTF8);
        } catch (JSONException e) {
            throw new IOException("the message couldn't be written");
        }
        byte[] head = ("POST /handoff/msg HTTP/1.1\r\nHost: " + m.host + ":" + m.port + "\r\nContent-Type: text/plain\r\nContent-Length: "
            + payload.length + "\r\nConnection: close\r\n\r\n").getBytes(UTF8);
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(m.host, m.port), 1500);
            s.setSoTimeout(8000);
            OutputStream out = s.getOutputStream();
            out.write(head);
            out.write(payload);
            out.flush();
            String all = new String(readAnswer(s.getInputStream()), UTF8);
            int e = all.indexOf("\r\n\r\n");
            String[] line = all.split("\r\n", 2)[0].split(" ");
            if (e < 0 || line.length < 2) throw new IOException("that TV didn't answer properly");
            String code = line[1];
            if (code.equals("204")) return null;
            if (!code.equals("200")) throw new IOException("that TV answered " + code);
            Seal.Opened o = Seal.open(k, all.substring(e + 4).trim(), System.currentTimeMillis(), seen);
            if (o.status == Seal.CLOCK) throw new IOException("that TV's clock is off");
            if (o.status != Seal.OK) throw new IOException("that TV's answer couldn't be trusted");
            return o.body;
        }
    }

    /** Reads the head and the body (Content-Length when given, else to the end), at most 64 KB of body. */
    private static byte[] readAnswer(InputStream in) throws IOException {
        ByteArrayOutputStream got = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int need = -1, head = -1;
        while (need < 0 || got.size() < head + need) {
            int n = in.read(buf);
            if (n < 0) break;
            got.write(buf, 0, n);
            if (got.size() > ANSWER_MAX + 8192) throw new IOException("that TV's answer was too long");
            if (need < 0) {
                String so = new String(got.toByteArray(), UTF8);
                int e = so.indexOf("\r\n\r\n");
                if (e >= 0) {
                    head = got.toString("ISO-8859-1").indexOf("\r\n\r\n") + 4;
                    java.util.regex.Matcher c = java.util.regex.Pattern.compile("(?i)\r\ncontent-length: *(\\d+)").matcher(so.substring(0, e));
                    need = c.find() ? Integer.parseInt(c.group(1)) : Integer.MAX_VALUE;
                    if (need > ANSWER_MAX) throw new IOException("that TV's answer was too long");
                }
            }
        }
        return got.toByteArray();
    }

    // ---- pairing

    /** The host's side: shows the code, answers a joiner's X, checks its proof. */
    Pairing hostPairing(SecureRandom r, long now) {
        return new Pairing(true, Spake2.newCode(r), tvId, null, now);
    }

    /** The joiner's side: the code the person typed and the host's tv id. */
    Pairing joinPairing(String code, String hostTv) {
        return new Pairing(false, code, tvId, hostTv, 0);
    }

    static final class Pairing {
        private final boolean host;
        private final String code, me, other;
        private final long made;
        private int tries = TRIES;
        private boolean done;
        private Spake2 sp;

        private Pairing(boolean host, String code, String me, String other, long made) {
            this.host = host; this.code = code; this.me = me; this.other = other; this.made = made;
        }

        String code() { return code; }

        /** Host: still taking tries (2 minutes, 3 tries, one success). */
        synchronized boolean open(long now) {
            return host && !done && tries > 0 && now - made < CODE_MS;
        }

        /** Host: {Y, confirmH} for the joiner's X, or null when closed or X is no good (which costs a try). */
        synchronized byte[][] answer(String joinerTv, byte[] x, long now) {
            if (!open(now)) return null;
            Spake2 s = new Spake2(false, code, joinerTv, me); // a new exchange for each try
            if (!s.receive(x)) { tries--; sp = null; return null; }
            sp = s;
            return new byte[][] {s.message(), s.myConfirm()};
        }

        /** Host: the session key when the joiner's proof is right; a wrong one costs a try. */
        synchronized byte[] finish(byte[] confirmJ, long now) {
            if (!open(now) || sp == null) return null;
            Spake2 s = sp;
            sp = null;
            if (!s.checkConfirm(confirmJ)) { tries--; return null; }
            done = true;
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
            Spake2 s = joiner();
            return s.receive(y) && s.checkConfirm(confirmH);
        }

        synchronized byte[] confirm() { return joiner().myConfirm(); }

        synchronized byte[] sessionKey() { return joiner().sessionKey(); }
    }

    // ---- files

    private synchronized void save() {
        try {
            JSONObject o = new JSONObject().put("tv", tvId);
            if (key != null) {
                JSONArray a = new JSONArray();
                for (Member m : members) a.put(m.json());
                o.put("key", Seal.hex(key)).put("home", home).put("members", a);
            }
            File tmp = new File(file.getParentFile(), "home.json.tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(o.toString().getBytes(UTF8));
                out.getFD().sync();
            }
            if (!tmp.renameTo(file)) throw new IOException("rename failed");
        } catch (Exception e) {
            android.util.Log.i("Welly", "TV home not saved: " + e.getMessage()); // never the key
        }
    }

    private static byte[] read(File f) throws IOException {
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
