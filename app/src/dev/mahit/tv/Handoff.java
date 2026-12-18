package dev.mahit.tv;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.KeyEvent;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * Continue on any TV (docs/superpowers/specs/2026-12-17-continue-on-any-tv-design.md), in the key service's process
 * (:keys), which keeps running while an app plays: the small server the home's other TVs talk to, where each profile
 * left off (here and there), the code that pairs a TV, and the "Moved to" banner. :home reads the places from a file.
 * Only a message's kind is ever logged: never a title, a name, a key, a code or an address.
 */
final class Handoff {
    private Handoff() {}

    /** Settings changed something (a switch, its page, the home), or a place was taken: :keys reads its files again. */
    static final String ACTION = "dev.mahit.tv.HANDOFF";
    /** The held places changed: :home reads them again. */
    static final String PLACES = "dev.mahit.tv.HANDOFF_PLACES";
    /** The home screen came up: ask the other TVs. */
    static final String ASK = "dev.mahit.tv.HANDOFF_ASK";

    static final int PORT = 7084, FIND_PORT = 7083;
    private static final String FIND = "welly-tv?";
    private static final int MAX_BODY = 64 * 1024, MAX_ANSWERING = 4, MAX_HELD = 50, MAX_TVS = 32;
    private static final long READ_FOR_NS = 10_000_000_000L, PAGE_MS = 600_000, TAKE_MS = 1500;
    private static final String PLACES_FILE = "handoff-places.json", PORT_FILE = "handoff-port.txt", PROFILE_FILE = "handoff-profile.txt",
            PAGE_FILE = "handoff-page.txt", TOOK_DIR = "handoff-took", PLAY_FILE = "handoff-play.json";

    // MARK: - For :home

    /** Every place this TV holds, its own and the others', newest first: a JSON list of Places ("[]" for none). */
    static String held(Context c) {
        return write(parse(read(c, PLACES_FILE), System.currentTimeMillis()));
    }

    /**
     * Settings' Other TVs page is open (say it again every few minutes: it counts for 10) or closed. Only then may this
     * TV show a code, and a TV in no home listen at all. Through a file: an Intent could come from any app.
     */
    static void pairing(Context c, boolean open) {
        write(c, PAGE_FILE, open ? String.valueOf(System.currentTimeMillis()) : "");
        changed(c);
    }

    /**
     * `p` plays on this TV now: it's withdrawn everywhere. `paused`: `take` came back with a new place (that TV paused
     * it, so it shows "Moved to" this one), not with the place it was given.
     */
    static void took(Context c, Offers.Place p, boolean paused) {
        try {
            queue(new File(c.getFilesDir(), TOOK_DIR), new JSONObject().put("place", p.json()).put("paused", paused).toString());
        } catch (JSONException | IOException e) {
            AppLog.w("handoff: took wasn't kept");
            return;
        }
        changed(c);
    }

    /** Not now on `p` (:home): every TV drops it too, as when it's taken, but nothing was taken (an LG doesn't pause). */
    static void dismissed(Context c, Offers.Place p) {
        try {
            queue(new File(c.getFilesDir(), TOOK_DIR), new JSONObject().put("place", p.json()).put("notNow", true).toString());
        } catch (JSONException | IOException e) {
            AppLog.w("handoff: not now wasn't kept");
            return;
        }
        changed(c);
    }

    private static void changed(Context c) {
        c.sendBroadcast(new Intent(ACTION).setPackage(HomeMode.PKG));
    }

    /** Who's signed in, for :keys: "name\nrole", or "" for nobody (ProfileManager, in :home). */
    static void profile(Context c, String who) {
        if (who.isEmpty() && read(c, PROFILE_FILE).isEmpty()) return;   // asked often while nobody is in
        write(c, PROFILE_FILE, who);
    }

    /** The plain words for a refused play_here's `error` (Handoff.refusal); `app` is the app's name. */
    static String why(String error, String app) {
        switch (error) {
            case "nobody": return Ui.tr("Choose a profile on that TV first.");
            case "app": return Ui.trf("{app} isn’t on that TV.", "app", app);
            case "kids":
            case "locked": return Ui.trf("That TV’s profile can’t open {app}.", "app", app);
            default: return Ui.tr("That TV couldn’t open it.");
        }
    }

    // MARK: - Talking to another TV (any process, never on the main thread)

    interface Finder { TvHome.Member find(String tv); }

    private static TvHome home;

    private static synchronized TvHome home(Context c) {
        if (home == null) home = TvHome.at(c.getFilesDir());
        return home;
    }

    /** A sealed message to a TV of the home and its answer. The reason of an IOException is fit to show. */
    static JSONObject send(Context c, TvHome.Member m, String kind, JSONObject body) throws IOException {
        return deliver(home(c), m, kind, stamp(c, m.tv, body), finder(c));
    }

    /** Where a TV answers now, by its id (UDP, 700 ms); null when it doesn't. */
    static Finder finder(Context c) {
        return tv -> {
            for (JSONObject o : find(c, 700, tv)) return new TvHome.Member(tv, "", o.optString("host"), o.optInt("port"), false, 0);
            return null;
        };
    }

    /** Sends; when that fails, looks for the TV by its id once and tries where it answered from. */
    static JSONObject deliver(TvHome home, TvHome.Member m, String kind, JSONObject body, Finder finder) throws IOException {
        return deliver(home, null, m, kind, body, finder);
    }

    /** The same sealed with `key` (Forget's `members` goes under the old key, which the others still hold); null = the home's own. */
    static JSONObject deliver(TvHome home, byte[] key, TvHome.Member m, String kind, JSONObject body, Finder finder) throws IOException {
        if (m.web) throw new IOException("that TV can't be sent to");
        TvHome.Member at = m;
        JSONObject answer;
        try {
            answer = key == null ? home.send(m, kind, body) : home.send(key, m, kind, body);
        } catch (IOException e) {
            at = finder.find(m.tv);
            if (at == null || at.host.equals(m.host) && at.port == m.port) throw e;
            answer = key == null ? home.send(at, kind, body) : home.send(key, at, kind, body);
        }
        if (answer != null) home.saw(m.tv, at.host, at.port);   // only a sealed answer proves the address
        return answer;
    }

    /** `for`: after a router gave a TV another's old address, the wrong one must not act on it. */
    private static JSONObject stamp(Context c, String tv, JSONObject body) {
        try {
            body.put("for", tv).put("name", home(c).name(Prefs.tvName()));
            String port = read(c, PORT_FILE);
            if (port.matches("\\d{1,5}")) body.put("port", Integer.parseInt(port));
            return body;
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The Wellys that answer on the home network within `ms`, this one left out: {tv, name, port, pairing?} and the
     * `host` each answered from (a candidate: nothing is proved yet). With `only`, that TV alone, as soon as it answers.
     */
    static List<JSONObject> find(Context c, int ms, String only) {
        Map<String, JSONObject> out = new LinkedHashMap<>();
        String me = home(c).tvId();
        try {
            Lan.shout(FIND_PORT, FIND.getBytes(StandardCharsets.UTF_8), ms, only == null ? 500 : ms, (host, data) -> {
                JSONObject o = heard(host, data);
                String tv = o == null ? me : o.optString("tv");
                if (tv.equals(me) || only != null && !only.equals(tv)) return false;
                out.put(tv, o);
                return only != null;
            });
        } catch (IOException | RuntimeException e) {
            AppLog.w("handoff find: " + e.getClass().getSimpleName());
        }
        return new ArrayList<>(out.values());
    }

    /** One UDP answer, or null when it isn't a Welly at home. */
    static JSONObject heard(String host, byte[] data) {
        JSONObject o = json(new String(data, StandardCharsets.UTF_8));
        int port = o == null ? 0 : o.optInt("port");
        if (port < 1 || port > 65535 || !tvId(o.optString("tv")) || !MoveTv.privateIp(host)) return null;
        try {
            return o.put("host", host);
        } catch (JSONException e) {
            return null;
        }
    }

    /**
     * Asks the TV `p` is on for it as it is now, which pauses it. `place` is what opens here: that answer, or `p` itself
     * after 1.5 s without one or when that TV paused nothing.
     */
    static Taking take(Context c, Offers.Place p) {
        TvHome.Member m = member(home(c), p.tv);
        if (m == null || m.web) return new Taking(p, p, null, 0);
        FutureTask<Offers.Place> asked = new FutureTask<>(() -> {
            JSONObject a = send(c, m, "take", new JSONObject().put("profile", p.profile).put("family", p.family));
            return received(a == null ? null : a.optJSONObject("place"), System.currentTimeMillis());
        });
        long until = SystemClock.elapsedRealtime() + LATE_MS;
        go("take", asked::run);
        try {
            Offers.Place now = answered(p, asked.get(TAKE_MS, TimeUnit.MILLISECONDS));
            if (now != null) return new Taking(p, now, asked, until);
        } catch (Exception e) {
            AppLog.w("handoff take: " + e.getClass().getSimpleName());
        }
        return new Taking(p, p, asked, until);
    }

    /** How long a take's answer may still come after the 1.5 s: TvHome.send's connect and read limits. */
    private static final long LATE_MS = 10_000;

    /** A take on its way: `place` opens here now; took() tells the others once it plays. */
    static final class Taking {
        final Offers.Place asked, place;
        private final FutureTask<Offers.Place> answer;
        private final long until;

        Taking(Offers.Place asked, Offers.Place place, FutureTask<Offers.Place> answer, long until) {
            this.asked = asked;
            this.place = place;
            this.answer = answer;
            this.until = until;
        }

        /** Once it plays here (off the main thread): an answer that came late still makes it "Moved to" over there. */
        void took(Context c) {
            Offers.Place late = null;
            if (answer != null && place == asked) {
                try {
                    late = answer.get(Math.max(0, until - SystemClock.elapsedRealtime()), TimeUnit.MILLISECONDS);
                } catch (Exception e) {
                    AppLog.w("handoff take: no answer (" + e.getClass().getSimpleName() + ")");
                }
            }
            Offers.Place t = settled(asked, place, late);
            Handoff.took(c, t, t != asked);
        }
    }

    // MARK: - The service (:keys)

    private static volatile AccessibilityService service;
    private static volatile Handler work;
    private static Handler main;
    private static Host host;
    private static HandoffSheet sheet;
    private static BroadcastReceiver receiver;
    private static ServerSocket server;
    private static DatagramSocket finder;
    private static final AtomicInteger answering = new AtomicInteger();
    /** One for the server's life: a message heard once is never heard again. */
    private static final Seal.Seen SEEN = new Seal.Seen();

    /** RemoteKeys.serviceStarted. Everything but the windows runs on its own thread: the remote's keys never wait. */
    static synchronized void start(AccessibilityService s) {
        if (service != null) return;
        service = s;
        main = new Handler(Looper.getMainLooper());
        host = new Host(home(s), new SecureRandom());
        sheet = new HandoffSheet(s);
        HandlerThread t = new HandlerThread("Handoff");
        t.start();
        work = new Handler(t.getLooper());
        sessions = new Sessions();
        receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { safe("event", () -> event(i.getAction())); }
        };
        IntentFilter f = new IntentFilter(ACTION);
        f.addAction(ASK);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        try {
            if (Build.VERSION.SDK_INT >= 33) s.registerReceiver(receiver, f, null, work, Context.RECEIVER_NOT_EXPORTED);
            else s.registerReceiver(receiver, f, null, work);
        } catch (RuntimeException e) {
            AppLog.w("handoff: " + e.getClass().getSimpleName());
        }
        later(RELOAD, 0);
    }

    static synchronized void stop() {
        if (service == null) return;
        try { service.unregisterReceiver(receiver); } catch (RuntimeException ignored) {}
        close();
        Handler h = work;
        Context c = service;
        Sessions old = sessions;
        sessions = null;   // a quick start again watches with its own
        h.post(() -> safe("stop", () -> unwatch(c, old)));
        h.getLooper().quitSafely();
        work = null;
        sheet.gone();
        sheet = null;
        service = null;
    }

    private static void event(String action) {
        Context c = service;
        if (c == null) return;
        if (Intent.ACTION_SCREEN_OFF.equals(action)) {
            Offers.Place p = screenOff(last, Prefs.handoffShare(), System.currentTimeMillis());
            if (p != null) {
                awake(c);   // the TV goes to sleep now: the sends must still leave
                note(c, p);
                if (sending.get() == 0) asleep();
            }
            profile(c, "");   // :home does this too, unless Android closed it: whoever turns the TV on may be someone else
            return;
        }
        if (ASK.equals(action)) {   // below Android 13 any app can send it: at most one round of asking per 10 s
            long now = SystemClock.elapsedRealtime();
            if (lastAsk != 0 && now - lastAsk < 10_000) return;
            lastAsk = now;
        }
        reload();
        if (ACTION.equals(action)) return;
        ask(c);
        if (Intent.ACTION_SCREEN_ON.equals(action)) later(ASK_AGAIN, 8000);   // Wi-Fi may still be coming back
    }

    private static long lastAsk;
    private static PowerManager.WakeLock wake;
    private static final AtomicInteger sending = new AtomicInteger();

    private static synchronized void awake(Context c) {
        if (wake == null) {
            wake = ((PowerManager) c.getSystemService(Context.POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Welly:handoff");
            wake.setReferenceCounted(false);
        }
        wake.acquire(5000);
    }

    private static synchronized void asleep() {
        if (wake != null && wake.isHeld()) wake.release();
    }

    private static final Runnable RELOAD = () -> safe("reload", Handoff::reload);
    private static final Runnable UPDATE = () -> safe("update", Handoff::update);
    private static final Runnable ASK_AGAIN = () -> safe("ask", () -> {
        if (service != null) ask(service);
    });

    private static void later(Runnable r, long ms) {
        Handler h = work;
        if (h == null) return;
        h.removeCallbacks(r);
        h.postDelayed(r, ms);
    }

    /** What the files say now: in a home or not, the page open or not, a place taken. */
    private static void reload() {
        Context c = service;
        if (c == null) return;
        long now = System.currentTimeMillis(), said = number(read(c, PAGE_FILE));
        host.page(said > 0 && said <= now ? said + PAGE_MS : 0);
        boolean in = host.home.key() != null, page = host.pageOpen(now);
        if (in || page) open(); else close();
        if (in) watch(c); else unwatch(c, sessions);
        if (!Prefs.handoffShare()) last = null;
        change(c, l -> ofHome(l, host.home));
        showCode();
        if (page) later(RELOAD, host.nextEnd(now) - now + 100);
        for (String s : drain(new File(c.getFilesDir(), TOOK_DIR))) {
            JSONObject took = json(s);
            if (took == null || took.optJSONObject("place") == null) continue;
            boolean notNow = took.optBoolean("notNow");
            withdraw(c, Offers.Place.from(took.optJSONObject("place")), !notNow && took.optBoolean("paused"), !notNow);
        }
        update();
    }

    private static synchronized void open() {
        if (service == null || server != null) return;
        for (int port = PORT; port < PORT + 10 && server == null; port++) {
            try {
                server = new ServerSocket(port, 8);   // every address: the TV's own can change; serve() checks the other's
            } catch (IOException ignored) {
            }
        }
        if (server == null) {
            AppLog.w("handoff: no free port");
            return;
        }
        write(service, PORT_FILE, String.valueOf(server.getLocalPort()));
        final ServerSocket listening = server;
        go("server", () -> serve(listening));
        try {
            finder = new DatagramSocket(FIND_PORT);
            final DatagramSocket s = finder;
            go("finder", () -> answerFinders(s));
        } catch (IOException e) {
            AppLog.w("handoff: can't be found, its port is busy");
        }
        AppLog.w("handoff: listening");
    }

    private static synchronized void close() {
        if (server == null) return;
        try { server.close(); } catch (IOException ignored) {}
        server = null;
        if (finder != null) finder.close();
        finder = null;
        write(service, PORT_FILE, "");
    }

    /** {tv, name, port}, and whether someone is on its Other TVs page: never what plays. */
    private static JSONObject hello(Context c) throws JSONException {
        JSONObject o = new JSONObject().put("tv", host.home.tvId()).put("name", host.home.name(Prefs.tvName())).put("port", (int) number(read(c, PORT_FILE)));
        if (host.pageOpen(System.currentTimeMillis())) o.put("pairing", true);
        return o;
    }

    private static void answerFinders(DatagramSocket s) {
        byte[] buf = new byte[64];
        while (!s.isClosed()) {
            try {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                s.receive(p);
                Context c = service;
                if (c == null || !PhoneRemote.privateAddress(p.getAddress())
                        || !FIND.equals(new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8).trim())) continue;
                byte[] answer = hello(c).toString().getBytes(StandardCharsets.UTF_8);
                s.send(new DatagramPacket(answer, answer.length, p.getAddress(), p.getPort()));
            } catch (IOException | JSONException | RuntimeException e) {
                SystemClock.sleep(50);   // closed, or the network is away for a moment
            }
        }
    }

    private static void serve(ServerSocket listening) {
        while (!listening.isClosed()) {
            final Socket socket;
            try {
                socket = listening.accept();
            } catch (IOException e) {
                break;
            }
            boolean ours = PhoneRemote.privateAddress(socket.getInetAddress());
            if (!ours || answering.incrementAndGet() > MAX_ANSWERING) {
                if (ours) answering.decrementAndGet();
                try { socket.close(); } catch (IOException ignored) {}
                continue;
            }
            go("answer", () -> {
                try (Socket s = socket) {
                    s.setSoTimeout(5_000);
                    answer(s, System.nanoTime() + READ_FOR_NS);
                } catch (IOException gone) {
                    // the other TV went away midway
                } finally {
                    answering.decrementAndGet();
                }
            });
        }
    }

    private static void answer(Socket s, long deadline) throws IOException {
        Context c = service;
        InputStream in = new BufferedInputStream(s.getInputStream());
        String head = PhoneRemote.readHead(in, deadline);
        String[] line = parseHead(head);
        if (c == null || line == null) return;
        String route = route(line[0], line[1]);
        int length = bodyLength(head);
        Answer a;
        if (route == null) a = Answer.error(404, "nothing here");
        else if (length < 0) a = Answer.error(413, "too long");
        else if (route.equals("options")) a = new Answer(200, "");
        else {
            byte[] body = new byte[length];
            for (int n = 0; n < length; ) {
                int got = in.read(body, n, length - n);
                if (got < 0 || System.nanoTime() > deadline) throw new IOException("cut short");
                n += got;
            }
            try {
                a = answer(c, route, new String(body, StandardCharsets.UTF_8), s.getInetAddress().getHostAddress(), s.getLocalAddress().getHostAddress());
            } catch (Exception e) {
                AppLog.w("handoff " + route + ": " + e.getClass().getSimpleName());
                a = Answer.error(500, "failed");
            }
        }
        // Everything private is sealed, so any page may ask: the LG and Samsung app calls from another origin.
        PhoneRemote.respond(s.getOutputStream(), STATUS.get(a.status), "text/plain; charset=utf-8", a.body.getBytes(StandardCharsets.UTF_8),
                "Access-Control-Allow-Origin: *\r\nAccess-Control-Allow-Methods: GET, POST\r\nAccess-Control-Allow-Headers: Content-Type\r\n");
    }

    private static final Map<Integer, String> STATUS = new HashMap<>();
    static {
        STATUS.put(200, "200 OK");
        STATUS.put(400, "400 Bad Request");
        STATUS.put(403, "403 Forbidden");
        STATUS.put(404, "404 Not Found");
        STATUS.put(409, "409 Conflict");
        STATUS.put(413, "413 Payload Too Large");
        STATUS.put(500, "500 Internal Server Error");
    }

    private static Answer answer(Context c, String route, String body, String from, String me) throws Exception {
        if (route.equals("hello")) return new Answer(200, hello(c).put("paired", host.home.key() != null).toString());
        if (route.equals("msg")) return message(c, body, from);
        JSONObject ask = json(body);
        if (ask == null) return Answer.error(400, "bad");
        long now = System.currentTimeMillis();
        Answer a = route.equals("pair/start") ? host.start(ask, now) : route.equals("pair/1") ? host.one(ask, now)
                : host.two(ask, from, me, (int) number(read(c, PORT_FILE)), host.home.name(Prefs.tvName()), now);
        AppLog.w("handoff " + route + ": " + a.status);
        later(RELOAD, 0);
        if (a.added) tellMembers(c);
        return a;
    }

    // MARK: - Messages from the home's TVs

    private static Answer message(Context c, String box, String address) throws Exception {
        TvHome home = host.home;
        byte[] key = home.key();   // a new key may come inside: the answer stays under the one it was asked with
        if (key == null) return Answer.error(403, "no");
        Seal.Opened o = Seal.open(key, box.trim(), System.currentTimeMillis(), SEEN);
        JSONObject answer;
        if (o.status == Seal.CLOCK) {
            answer = new JSONObject().put("error", "clock");   // the sender finds our time as far off as we find its
        } else {
            TvHome.Member from = o.status == Seal.OK ? trust(home, o.body, address) : null;
            if (from == null) return Answer.error(403, "no");
            String kind = o.body.optString("kind");
            answer = act(c, from, kind, o.body);
            if (answer == null) return Answer.error(400, "bad");
            if (!kind.equals("left_off")) AppLog.w("handoff heard: " + kind);
        }
        return new Answer(200, Seal.seal(key, home.tvId(), System.currentTimeMillis(), stamp(c, o.body == null ? "" : o.body.optString("from"), answer)));
    }

    /** Does what a member asked; null when the message makes no sense. */
    private static JSONObject act(Context c, TvHome.Member from, String kind, JSONObject b) throws Exception {
        long now = System.currentTimeMillis();
        String me = host.home.tvId();
        JSONObject ok = new JSONObject().put("ok", true);
        Offers.Place p = received(b.optJSONObject("place"), now);
        switch (kind) {
            case "left_off":
                if (p == null || !p.tv.equals(from.tv)) return null;
                change(c, l -> merge(l, p, now));
                return ok;
            case "places":
                return placesAnswer(parse(held(c), now), Prefs.handoffShare(), host.home).put("taken", taken(now));
            case "take": {
                Offers.Place t = takeHere(c, Offers.profileKey(b.optString("profile")), b.optString("family"), now);
                return ok.put("place", t == null ? JSONObject.NULL : t.json());
            }
            case "gone": {
                Offers.Place g = new Offers.Place();
                g.tv = b.optString("tv");
                g.profile = Offers.profileKey(b.optString("profile"));
                g.family = b.optString("family");
                g.title = b.optString("title");
                g.at = Math.min(b.optLong("at"), now);
                change(c, l -> drop(l, g.tv, g.profile, g.titleKey()));
                if (b.optBoolean("taken")) markTaken(host.home, g, now);   // an LG of the home reads it in `places`
                return ok;
            }
            case "moved": {
                if (p == null) return null;
                change(c, l -> drop(l, me, p.profile, p.titleKey()));
                String[] who = signedIn(c);
                if (!showMoved(paused, p, who == null ? null : who[0], now)) return ok;   // nothing of this TV's moved
                p.tv = from.tv;   // where it is now
                last = null;   // what's paused here was carried on elsewhere: not offered again until it plays here
                Prefs.reload();   // :keys keeps the language it started with: one picked since applies here too
                String moved = bannerText(Ui.tr("Moved to {name}"), from.name, from.tv);
                window(s -> s.banner(moved, () -> go("move back", () -> moveBack(c, p))));
                return ok;
            }
            case "play_here": {
                if (p == null) return null;
                String[] who = signedIn(c);
                String pkg = appHere(c, p);   // only what needs no screen; App Lock's passcode is typed here afterwards
                String error = refusal(p, who, pkg, who != null && ProfileManager.KIDS.equals(who[1]) && AppLock.lockedOnFile(c, pkg));
                if (error == null && !playHere(c, p, false)) error = "open";
                return error == null ? ok : new JSONObject().put("ok", false).put("error", error);
            }
            case "left":
                // the TV that leaves forgets the key itself: no new key here
                if (leftBy(host.home, from.tv)) {
                    change(c, l -> without(l, from.tv));
                    c.sendBroadcast(new Intent(ACTION).setPackage(HomeMode.PKG));
                    later(RELOAD, 0);
                }
                return ok;
            case "members":
                if (adopt(host.home, b, from)) later(RELOAD, 0);
                return ok;
            default:
                return null;
        }
    }

    private static Offers.Place takeHere(Context c, String profile, String family, long now) {
        String[] who = sharer(c);
        Offers.Place own = null;
        String me = host.home.tvId();
        for (Offers.Place x : parse(held(c), now)) if (x.tv.equals(me) && x.profile.equals(profile) && x.family.equals(family)) own = x;
        List<MediaController> all = active(c);
        MediaController mc = session(all, family), any = session(all, null);
        switch (takeRule(Prefs.handoffShare(), who != null && who[0].equals(profile), own != null,
                mc == null ? 0 : playing(mc) ? 2 : 1, any != null && playing(any))) {
            case HELD:
                return own;
            case PAUSE:
                PlaybackState s = mc.getPlaybackState();
                mc.getTransportControls().pause();
                paused = new Paused(profile, family, mc.getSessionToken(), now);
                Offers.Place p = place(c, mc, s, who, now);
                p.playing = false;
                note(c, p);
                return p;
            default:
                return null;
        }
    }

    /**
     * Hands a place to the home screen, which opens it as if picked there (App Lock, Kids and passcodes apply).
     * `paused`: the TV it came from paused it, and hears "moved" once it plays.
     */
    private static boolean playHere(Context c, Offers.Place p, boolean paused) {
        try {
            if (!write(c, PLAY_FILE, playNote(p, paused, System.currentTimeMillis()).toString())) return false;
            c.startActivity(new Intent(c, HomeMode.AMAZON ? FireHomeActivity.class : HomeActivity.class)
                    .putExtra(HomeActivity.EXTRA_PLAY_HERE, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            return true;
        } catch (JSONException | RuntimeException e) {
            AppLog.w("handoff play here: " + e.getClass().getSimpleName());
            return false;
        }
    }

    /** What `take` paused here, for "Moved to" and Move back (about a minute). */
    static final class Paused {
        final String profile, family;
        final Object token;
        final long at;

        Paused(String profile, String family, Object token, long at) {
            this.profile = profile;
            this.family = family;
            this.token = token;
            this.at = at;
        }
    }

    private static volatile Paused paused;

    /**
     * The banner's Move back. The paused session plays on only for the person who paused it, still signed in; else
     * the home screen opens it, the one way to take a place (App Lock, Kids, Who's Watching).
     */
    private static void moveBack(Context c, Offers.Place there) {
        Paused was = paused;
        paused = null;
        Taking t = take(c, there);
        Offers.Place p = t.place;
        String[] who = signedIn(c);
        MediaController mc = null;
        if (was != null && who != null && who[0].equals(p.profile)) {
            for (MediaController m : active(c)) if (m.getSessionToken().equals(was.token)) mc = m;
        }
        if (mc == null) {
            playHere(c, p, p != there);
            return;
        }
        if (p.pos > 0) mc.getTransportControls().seekTo(p.pos);
        mc.getTransportControls().play();
        t.took(c);
    }

    // MARK: - Telling and asking the others

    private static final Map<String, Offers.Place> waiting = new HashMap<>();
    private static final Set<String> telling = new HashSet<>(), asking = new HashSet<>();

    /** Each TV has its own thread, and only the newest place waits for it: one that's off delays and piles up nothing. */
    private static void tell(Context c, Offers.Place p) {
        for (TvHome.Member m : host.home.members()) {
            if (m.web) continue;
            synchronized (waiting) {
                waiting.put(m.tv, p);
                if (!telling.add(m.tv)) continue;
            }
            sending.incrementAndGet();
            go("left_off", () -> {
                while (true) {
                    Offers.Place next;
                    synchronized (waiting) {
                        next = waiting.remove(m.tv);
                        if (next == null) {
                            telling.remove(m.tv);
                            if (sending.decrementAndGet() == 0) asleep();
                            return;
                        }
                    }
                    TvHome.Member now = member(host.home, m.tv);   // its address may have changed meanwhile
                    if (now != null) safe("left_off", () -> send(c, now, "left_off", new JSONObject().put("place", next.json())));
                }
            });
        }
    }

    private static void tellMembers(Context c) {
        JSONArray tvs = new JSONArray();
        List<TvHome.Member> all = host.home.members();
        for (TvHome.Member m : all) tvs.put(m.json());
        String id = host.home.home();
        for (TvHome.Member m : all) {
            if (!m.web) go("members", () -> send(c, m, "members", new JSONObject().put("members", tvs).put("home", id)));
        }
    }

    /**
     * `p` was taken by this TV (`taken`), or dismissed with Not now: no one offers it any more, and the TV it was on says
     * where it went if it paused it. A web member's place taken is kept as `taken`: an LG pauses on it.
     */
    private static void withdraw(Context c, Offers.Place p, boolean paused, boolean taken) {
        long now = System.currentTimeMillis();
        change(c, l -> drop(l, p.tv, p.profile, p.titleKey()));
        if (taken) markTaken(host.home, p, now);
        for (TvHome.Member m : host.home.members()) {
            if (m.web) continue;
            if (m.tv.equals(p.tv) && toOrigin(paused).equals("moved")) {
                go("moved", () -> send(c, m, "moved", new JSONObject().put("to", host.home.name(Prefs.tvName())).put("place", p.json())));
            } else {
                go("gone", () -> send(c, m, "gone", new JSONObject().put("tv", p.tv).put("profile", p.profile).put("family", p.family)
                        .put("title", p.title).put("taken", taken).put("at", p.at)));
            }
        }
    }

    /** Every place the others hold, and the TVs they know (one that was off when a TV joined learns of it here). */
    private static void ask(Context c) {
        for (TvHome.Member m : host.home.members()) {
            synchronized (asking) {
                if (m.web || !asking.add(m.tv)) continue;
            }
            go("places", () -> {
                try {
                    JSONObject a = send(c, m, "places", new JSONObject());
                    if (a == null) return;
                    adopt(host.home, a, m);
                    long now = System.currentTimeMillis();
                    String me = host.home.tvId();
                    JSONArray l = a.optJSONArray("places");
                    change(c, held -> {
                        for (int i = 0; l != null && i < l.length(); i++) {
                            Offers.Place p = received(l.optJSONObject(i), now);
                            if (p != null && !p.tv.equals(me)) held = merge(held, p, now);   // this TV knows its own best
                        }
                        return ofHome(held, host.home);
                    });
                } finally {
                    synchronized (asking) { asking.remove(m.tv); }
                }
            });
        }
    }

    // MARK: - What plays here

    /** One start's watching, touched only on that start's Handoff thread. */
    private static final class Sessions {
        final List<MediaController> list = new ArrayList<>();
        MediaSessionManager.OnActiveSessionsChangedListener listener;
        MediaController.Callback callback;
    }

    private static volatile Sessions sessions;
    private static volatile Offers.Place last;   // what was last told
    private static String lastSeen = "";

    private static void watch(Context c) {
        Sessions w = sessions;
        if (w == null || w.listener != null) return;
        w.callback = new MediaController.Callback() {
            @Override public void onPlaybackStateChanged(PlaybackState s) { UPDATE.run(); }
            @Override public void onMetadataChanged(MediaMetadata m) { UPDATE.run(); }
            @Override public void onSessionDestroyed() { UPDATE.run(); }
        };
        MediaSessionManager.OnActiveSessionsChangedListener l = all -> safe("sessions", () -> follow(w, all));
        try {
            MediaSessionManager m = c.getSystemService(MediaSessionManager.class);
            m.addOnActiveSessionsChangedListener(l, NowPlaying.component(c), work);
            w.listener = l;
            follow(w, m.getActiveSessions(NowPlaying.component(c)));
        } catch (SecurityException e) {
            AppLog.w("handoff: no access to what's playing");   // tried again at the next reload
        }
    }

    private static void unwatch(Context c, Sessions w) {
        if (w == null || w.listener == null) return;
        c.getSystemService(MediaSessionManager.class).removeOnActiveSessionsChangedListener(w.listener);
        w.listener = null;
        for (MediaController mc : w.list) mc.unregisterCallback(w.callback);
        w.list.clear();
        last = null;
    }

    private static void follow(Sessions w, List<MediaController> all) {
        for (MediaController mc : w.list) mc.unregisterCallback(w.callback);
        w.list.clear();
        if (w != sessions) return;   // stopped meanwhile
        if (all != null) w.list.addAll(all);
        for (MediaController mc : w.list) mc.registerCallback(w.callback, work);
        update();
    }

    private static List<MediaController> active(Context c) {
        try {
            return c.getSystemService(MediaSessionManager.class).getActiveSessions(NowPlaying.component(c));
        } catch (SecurityException e) {
            return Collections.emptyList();
        }
    }

    /** A video app's session, of `family` unless null: the one that plays, else the newest paused one. */
    private static MediaController session(List<MediaController> all, String family) {
        int[] states = new int[all.size()];
        boolean[] fits = new boolean[all.size()];
        for (int i = 0; i < states.length; i++) {
            MediaController mc = all.get(i);
            String pkg = mc.getPackageName();
            PlaybackState s = mc.getPlaybackState();
            states[i] = s == null ? 0 : s.getState();
            fits[i] = pkg != null && !pkg.equals(HomeMode.PKG) && !Wallpaper.theaterApp(pkg) && !Wallpaper.musicApp(pkg)
                    && !GlowRing.isMusic(mc) && (family == null || Offers.family(pkg).equals(family));
        }
        int i = pickSession(states, fits);
        return i < 0 ? null : all.get(i);
    }

    private static boolean playing(MediaController mc) {
        PlaybackState s = mc.getPlaybackState();
        return s != null && Transport.isPlaying(s.getState());
    }

    private static String title(MediaMetadata md) {
        CharSequence t = md == null ? null : md.getText(MediaMetadata.METADATA_KEY_TITLE);
        if (TextUtils.isEmpty(t) && md != null) t = md.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        return t == null ? "" : t.toString().trim();
    }

    /** A session changed, or 30 s passed while playing: the others are told when it matters (Offers.shouldSend). */
    private static void update() {
        Context c = service;
        Sessions w = sessions;
        if (c == null || w == null || w.listener == null || !Prefs.handoffShare()) return;
        long now = System.currentTimeMillis();
        String[] who = sharer(c);
        Offers.Place before = last;
        MediaController mc = session(w.list, null);
        boolean playing = mc != null && playing(mc);
        if (mc == null || who == null) {   // the app closed, or whoever watched signed out
            if (before != null && before.playing && !playing) note(c, stopped(before, now));
            return;
        }
        // Apps report their state every second or so: Watch Next is only read when something is new or a heartbeat is due.
        MediaMetadata md = mc.getMetadata();
        String seen = mc.getPackageName() + "|" + title(md) + "|" + playing + "|" + who[0] + "|"
                + (md != null && md.getLong(MediaMetadata.METADATA_KEY_DURATION) > 0);
        if (before != null && seen.equals(lastSeen) && (!playing || now - before.at < Offers.HEARTBEAT_MS)) {
            if (playing) later(UPDATE, before.at + Offers.HEARTBEAT_MS - now);
            return;
        }
        Offers.Place p = place(c, mc, mc.getPlaybackState(), who, now);
        if (!counts(before, p)) return;
        lastSeen = seen;
        if (Offers.shouldSend(before != null && before.profile.equals(p.profile) ? before : null, p)) note(c, p);
    }

    /** Keeps this TV's own place and tells the others. */
    private static void note(Context c, Offers.Place p) {
        last = p;
        change(c, l -> merge(l, p, p.at));
        tell(c, p);
        if (p.playing) later(UPDATE, Offers.HEARTBEAT_MS);
    }

    private static Offers.Place place(Context c, MediaController mc, PlaybackState s, String[] who, long now) {
        Offers.Place p = new Offers.Place();
        MediaMetadata md = mc.getMetadata();
        p.tv = host.home.tvId();
        p.tvName = host.home.name(Prefs.tvName());
        p.profile = who[0];
        p.role = who[1];
        p.pkg = p.app = mc.getPackageName();
        p.family = Offers.family(p.pkg);
        p.exact = Offers.exact(p.family);
        p.title = title(md);
        p.dur = md == null ? 0 : md.getLong(MediaMetadata.METADATA_KEY_DURATION);
        p.pos = WellyTools.position(s, SystemClock.elapsedRealtime());
        p.playing = s != null && Transport.isPlaying(s.getState());
        p.at = now;
        try {
            PackageManager pm = c.getPackageManager();
            p.app = pm.getApplicationLabel(pm.getApplicationInfo(p.pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        WatchNext.Item same = WatchNext.allowed(c) ? resumeFrom(WatchNext.load(c), p.pkg, p.title) : null;
        if (same != null) {   // the app's own "resume this episode" link, when it keeps one
            if (p.title.isEmpty() && same.title != null) p.title = same.title;
            if (p.pos <= 0) p.pos = same.position;
            if (p.dur <= 0) p.dur = same.duration;
            if (same.intent != null) p.link = same.intent;
        }
        p.pos = Math.max(0, p.pos);
        if (p.dur <= 0) {   // a live stream: only the app can be carried on
            p.pos = p.dur = 0;
            p.title = p.link = "";
        }
        return p;
    }

    // MARK: - The windows (main thread)

    private static void showCode() {
        long now = System.currentTimeMillis();
        String code = host.code(now);
        if (code != null) Prefs.reload();   // the language picked since :keys started
        String text = code == null ? null : bannerText(Ui.tr("Enter these arrows on {name}"), host.codeFor(), host.codeFor());
        window(s -> {
            if (code == null) s.codeGone();
            else s.code(code, text);
        });
    }

    private static void window(Consumer<HandoffSheet> show) {
        main.post(() -> safe("window", () -> {
            if (sheet != null) show.accept(sheet);
        }));
    }

    /** RemoteKeys.onKey: true when the key was the banner's OK. */
    static boolean key(KeyEvent e) {
        HandoffSheet s = sheet;
        return s != null && s.key(e);
    }

    // MARK: - Pure (tools/HandoffTest.java)

    /** {method, path without its query}, or null when it isn't an HTTP request. */
    static String[] parseHead(String head) {
        if (head == null || !head.contains("\r\n")) return null;
        String[] l = head.substring(0, head.indexOf("\r\n")).split(" ");
        if (l.length != 3 || !l[2].startsWith("HTTP/1.") || !l[1].startsWith("/")) return null;
        int q = l[1].indexOf('?');
        return new String[] {l[0], q < 0 ? l[1] : l[1].substring(0, q)};
    }

    static String route(String method, String path) {
        if (!path.startsWith("/handoff/")) return null;
        String r = path.substring(9);
        boolean post = r.equals("msg") || r.equals("pair/start") || r.equals("pair/1") || r.equals("pair/2");
        if (!post && !r.equals("hello")) return null;
        return method.equals("OPTIONS") ? "options" : method.equals(post ? "POST" : "GET") ? r : null;
    }

    static int bodyLength(String head) {
        int n = PhoneRemote.contentLength(head);
        return n < 0 || n > MAX_BODY ? -1 : n;
    }

    /** The session that plays, else the newest paused one, among those that fit; -1 for none. */
    static int pickSession(int[] states, boolean[] fits) {
        int[] s = states.clone();
        for (int i = 0; i < s.length; i++) if (!fits[i]) s[i] = 0;
        return Transport.pick(s);
    }

    /** Where `p`, playing when last told, must have been when it stopped now. */
    static Offers.Place stopped(Offers.Place p, long now) {
        Offers.Place s = copy(p);
        if (p.dur > 0) s.pos = Math.min(p.dur, p.pos + Math.max(0, now - p.at));
        s.playing = false;
        s.at = now;
        return s;
    }

    /** A session belongs to whoever was signed in while it played: one found paused may be someone else's. */
    static boolean counts(Offers.Place last, Offers.Place now) {
        return now.playing || last != null && last.profile.equals(now.profile) && last.family.equals(now.family);
    }

    static final int NOTHING = 0, HELD = 1, PAUSE = 2;

    /**
     * What another TV's `take` may do here: pause what plays only for the person signed in, else answer the place
     * they left here. `session`: the asked app's, 0 none, 1 paused, 2 playing. `anyPlaying`: whatever app it is.
     */
    static int takeRule(boolean share, boolean signedIn, boolean own, int session, boolean anyPlaying) {
        if (!share) return NOTHING;
        if (signedIn && session == 2) return PAUSE;
        return own && (signedIn || !anyPlaying) ? HELD : NOTHING;
    }

    /** `take`'s answer, when it is the place asked for: that TV paused it. Null: it paused nothing. */
    static Offers.Place answered(Offers.Place asked, Offers.Place got) {
        return got != null && got.tv.equals(asked.tv) && got.profile.equals(asked.profile) && got.family.equals(asked.family) ? got : null;
    }

    /** What the TV a place came from is told once it plays here: "Moved to" only where `take` paused it. */
    static String toOrigin(boolean paused) {
        return paused ? "moved" : "gone";
    }

    /** "Moved to" shows only over what this TV paused for that person, who is still the one signed in, a minute at most. */
    static boolean showMoved(Paused paused, Offers.Place p, String signedIn, long now) {
        return paused != null && signedIn != null && now - paused.at <= 60_000 && signedIn.equals(p.profile)
                && paused.profile.equals(p.profile) && paused.family.equals(p.family);
    }

    /** What is told at screen off: where a show playing for someone stopped, unless Share is off. */
    static Offers.Place screenOff(Offers.Place last, boolean share, long now) {
        return share && last != null && last.playing ? stopped(last, now) : null;
    }

    /**
     * The app's Watch Next entry for what plays: the one with its title, or with no title its newest. Never another
     * show's: an offer must open where it says.
     */
    static WatchNext.Item resumeFrom(List<WatchNext.Item> all, String pkg, String title) {
        WatchNext.Item newest = null;
        for (WatchNext.Item w : all) {
            if (!pkg.equals(w.pkg)) continue;
            if (newest == null) newest = w;
            if (!title.isEmpty() && w.title != null && w.title.equalsIgnoreCase(title)) return w;
        }
        return title.isEmpty() ? newest : null;
    }

    /** `places`' answer: as many places as fit newest first, so the sealed hex stays under 48 KB (the asker takes 64). */
    static JSONObject placesAnswer(List<Offers.Place> held, boolean share, TvHome home) throws JSONException {
        JSONArray all = new JSONArray(), tvs = new JSONArray();
        for (TvHome.Member m : home.members()) tvs.put(m.json());
        int room = 22_000 - tvs.toString().getBytes(StandardCharsets.UTF_8).length;
        for (Offers.Place x : held) {
            if (!share && x.tv.equals(home.tvId())) continue;
            JSONObject j = x.json();
            int n = j.toString().getBytes(StandardCharsets.UTF_8).length + 1;
            if (n > room) continue;
            room -= n;
            all.put(j);
        }
        return new JSONObject().put("ok", true).put("places", all).put("members", tvs).put("home", home.home());
    }

    /** One plain line of at most 40 letters in place of {name}; "TV ab12" when it has none. */
    static String bannerText(String pattern, String name, String tv) {
        return pattern.replace("{name}", clean(name, tv));
    }

    private static String clean(String name, String tv) {
        String n = name == null ? "" : name.replaceAll("[\\p{Cntrl}\\s]+", " ").trim();
        if (n.length() > 40) n = n.substring(0, 40).trim();
        return n.isEmpty() ? "TV " + tv.substring(0, Math.min(4, tv.length())) : n;
    }

    /** The code for TalkBack. */
    static String codeText(String code, String up, String down, String left, String right) {
        StringBuilder b = new StringBuilder();
        for (char a : code.toCharArray()) {
            b.append(b.length() == 0 ? "" : ", ").append(a == 'U' ? up : a == 'D' ? down : a == 'L' ? left : right);
        }
        return b.toString();
    }

    /** A place as another TV sent it, or null: never from the future, never nobody's or Guest's, every text with an end. */
    static Offers.Place received(JSONObject o, long now) {
        if (o == null) return null;
        Offers.Place p = Offers.Place.from(o);
        if (p.tv.isEmpty() || p.profile.isEmpty() || p.family.isEmpty() || ProfileManager.GUEST.equals(p.role)) return null;
        p.at = Math.min(p.at, now);
        p.pos = Math.max(0, p.pos);
        p.dur = Math.max(0, p.dur);
        p.title = cut(p.title, 200);
        p.app = cut(p.app, 80);
        p.tvName = cut(p.tvName, 40);
        if (p.link.length() > 4096) p.link = "";
        return p;
    }

    /**
     * The held places with `p` in: one per TV and profile, the newest, and one per profile and show (carried on at
     * another TV, the old place is over even where `gone` wasn't heard). Newest first.
     */
    static List<Offers.Place> merge(List<Offers.Place> held, Offers.Place p, long now) {
        List<Offers.Place> all = fresh(held, now), out = new ArrayList<>();
        if (p.profile.isEmpty() || ProfileManager.GUEST.equals(p.role) || now - p.at > Offers.WINDOW_MS) return all;
        for (Offers.Place x : all) {
            // Untitled places (Netflix, Prime, LG and Samsung give none) aren't known to be one show: each TV keeps its own.
            boolean same = x.profile.equals(p.profile) && (x.tv.equals(p.tv) || !p.title.isEmpty() && x.titleKey().equals(p.titleKey()));
            if (!same) out.add(x);
            else if (x.at > p.at) return all;
        }
        out.add(p);
        Collections.sort(out, (a, b) -> Long.compare(b.at, a.at));
        return out.size() > MAX_HELD ? new ArrayList<>(out.subList(0, MAX_HELD)) : out;
    }

    private static List<Offers.Place> fresh(List<Offers.Place> held, long now) {
        List<Offers.Place> out = new ArrayList<>();
        for (Offers.Place x : held) if (now - x.at <= Offers.WINDOW_MS) out.add(x);
        return out;
    }

    static List<Offers.Place> drop(List<Offers.Place> held, String tv, String profile, String titleKey) {
        List<Offers.Place> out = new ArrayList<>();
        for (Offers.Place x : held) if (!(x.tv.equals(tv) && x.profile.equals(profile) && x.titleKey().equals(titleKey))) out.add(x);
        return out;
    }

    /** TVs that said `left`, when: a list from another TV may not add them back for a while. */
    private static final Map<String, Long> LEFT = new java.util.concurrent.ConcurrentHashMap<>();
    private static final long LEFT_MS = 600_000;

    /** A member told us it left: dropped from the list. False when it wasn't one. */
    static boolean leftBy(TvHome home, String tv) {
        for (TvHome.Member m : home.members()) {
            if (!m.tv.equals(tv)) continue;
            try {
                home.remove(tv);
            } catch (IOException e) {
                return false;
            }
            LEFT.put(tv, System.currentTimeMillis());
            return true;
        }
        return false;
    }

    static List<Offers.Place> without(List<Offers.Place> held, String tv) {
        List<Offers.Place> out = new ArrayList<>();
        for (Offers.Place p : held) if (!p.tv.equals(tv)) out.add(p);
        return out;
    }

    /** Without the places of TVs that aren't in this home (any more). */
    static List<Offers.Place> ofHome(List<Offers.Place> held, TvHome home) {
        Set<String> tvs = new HashSet<>();
        tvs.add(home.tvId());
        for (TvHome.Member m : home.members()) tvs.add(m.tv);
        List<Offers.Place> out = new ArrayList<>();
        for (Offers.Place p : held) if (tvs.contains(p.tv)) out.add(p);
        return out;
    }

    static List<Offers.Place> parse(String json, long now) {
        List<Offers.Place> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i) != null) out.add(Offers.Place.from(a.optJSONObject(i)));
        } catch (JSONException | RuntimeException e) {
            return new ArrayList<>();
        }
        return fresh(out, now);
    }

    static String write(List<Offers.Place> held) {
        JSONArray a = new JSONArray();
        for (Offers.Place p : held) a.put(p.json());
        return a.toString();
    }

    private static Offers.Place copy(Offers.Place p) {
        return Offers.Place.from(p.json());
    }

    private static String cut(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    /** The member an opened message is from, with what it says about itself kept; null: refused, and nothing changes. */
    static TvHome.Member trust(TvHome home, JSONObject b, String address) {
        String me = home.tvId();
        TvHome.Member m = member(home, b.optString("from"));
        if (m == null || m.tv.equals(me) || b.has("for") && !me.equals(b.optString("for"))) return null;
        int port = b.optInt("port");
        String name = b.isNull("name") ? m.name : clean(b.optString("name"), m.tv);
        TvHome.Member now = port < 1 || port > 65535 ? new TvHome.Member(m.tv, name, m.host, m.port, m.web, System.currentTimeMillis())
                : new TvHome.Member(m.tv, name, address, port, m.web, System.currentTimeMillis());
        if (name.equals(m.name)) {
            if (now.host.equals(address)) home.saw(m.tv, address, now.port);
        } else {
            try {
                home.add(now);
            } catch (IOException e) {
                AppLog.w("handoff: a TV's name wasn't saved");
            }
        }
        return now;
    }

    static TvHome.Member member(TvHome home, String tv) {
        for (TvHome.Member m : home.members()) if (m.tv.equals(tv)) return m;
        return null;
    }

    static List<TvHome.Member> members(JSONObject b) {
        List<TvHome.Member> out = new ArrayList<>();
        JSONArray a = b.optJSONArray("members");
        for (int i = 0; a != null && i < a.length() && out.size() < MAX_TVS; i++) {
            TvHome.Member m = a.optJSONObject(i) == null ? null : TvHome.Member.of(a.optJSONObject(i));
            if (m != null) out.add(m);
        }
        return out;
    }

    /**
     * Another TV's list of this home. TVs we don't know are added; only a new key (after a Forget) replaces the list.
     * A TV we know keeps its address: hearsay doesn't move it. True when something changed.
     */
    static boolean adopt(TvHome home, JSONObject b, TvHome.Member from) throws IOException {
        String id = home.home();
        if (id == null || !id.equals(b.optString("home"))) return false;
        List<TvHome.Member> list = members(b);
        byte[] key = b.isNull("home_key") ? null : Seal.hex(b.optString("home_key"));
        if (key != null && key.length == 32) {
            list.add(0, from);
            home.join(key, id, list);
            return true;
        }
        Set<String> known = new HashSet<>();
        known.add(home.tvId());
        for (TvHome.Member m : home.members()) known.add(m.tv);
        long now = System.currentTimeMillis();
        for (Map.Entry<String, Long> e : LEFT.entrySet()) if (now - e.getValue() < LEFT_MS) known.add(e.getKey());   // left: not added back
        boolean changed = false;
        for (TvHome.Member m : list) {
            if (known.size() > MAX_TVS || !known.add(m.tv)) continue;
            home.add(m);
            changed = true;
        }
        return changed;
    }

    /**
     * Why a pushed place (`play_here`) can't open here, before it's answered: "nobody" (nobody or Guest signed in), "kids"
     * (Offers.mayReceive), "app" (no app of its family here: `pkg` null), "locked" (a kids profile not allowed it); null opens.
     */
    static String refusal(Offers.Place p, String[] who, String pkg, boolean notAllowed) {
        if (who == null) return "nobody";
        String why = Offers.mayReceive(p, who[0], who[1]);
        if (why != null) return why;
        if (pkg == null) return "app";
        return notAllowed ? "locked" : null;
    }

    /** The app here that opens `p`, by the package manager alone (:keys): its own package, else its family's; null for none. */
    private static String appHere(Context c, Offers.Place p) {
        PackageManager pm = c.getPackageManager();
        List<String> ids = new ArrayList<>();
        ids.add(p.pkg);
        ids.addAll(Offers.ids(p.family));
        for (String id : ids) {
            if (id.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+") && HomeApps.launchIntent(pm, id) != null) return id;
        }
        return null;
    }

    /** What a take settles on once it played here: the answer in time, else a late one for that place, else the place asked. */
    static Offers.Place settled(Offers.Place asked, Offers.Place first, Offers.Place late) {
        if (first != asked) return first;
        Offers.Place l = answered(asked, late);
        return l != null ? l : asked;
    }

    /** handoff-play.json. */
    static JSONObject playNote(Offers.Place p, boolean paused, long at) throws JSONException {
        return new JSONObject().put("at", at).put("place", p.json()).put("paused", paused);
    }

    /** One entry more in `dir`, a list :keys reads (its own file each: :home and :keys may add at once). */
    static void queue(File dir, String text) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("no folder");
        String name = System.currentTimeMillis() + "-" + System.nanoTime() + "-" + java.util.UUID.randomUUID();
        File tmp = new File(dir, name + ".tmp"), f = new File(dir, name + ".json");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        if (!tmp.renameTo(f)) throw new IOException("not kept");
    }

    /** Everything queued in `dir`, oldest first, each read once (at most 50; more are dropped). */
    static List<String> drain(File dir) {
        List<String> out = new ArrayList<>();
        File[] all = dir.listFiles((d, n) -> n.endsWith(".json"));
        if (all == null) return out;
        java.util.Arrays.sort(all, (a, b) -> a.getName().compareTo(b.getName()));
        for (File f : all) {
            try {
                if (out.size() < 50 && f.length() <= 64 * 1024) out.add(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            } catch (IOException ignored) {
            }
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
        return out;
    }

    /** Web members' places another TV took: an LG can't be told, so it reads them in `places`, 10 minutes each. */
    private static final List<JSONObject> TAKEN = new ArrayList<>();

    static void markTaken(TvHome home, Offers.Place p, long now) {
        TvHome.Member m = member(home, p.tv);
        if (m == null || !m.web) return;
        synchronized (TAKEN) {
            try {
                TAKEN.add(new JSONObject().put("tv", p.tv).put("profile", p.profile).put("family", p.family).put("at", p.at).put("when", now));
            } catch (JSONException e) {
                return;
            }
            while (TAKEN.size() > 20) TAKEN.remove(0);
        }
    }

    static JSONArray taken(long now) {
        JSONArray out = new JSONArray();
        synchronized (TAKEN) {
            for (java.util.Iterator<JSONObject> it = TAKEN.iterator(); it.hasNext(); ) {
                JSONObject o = it.next();
                if (now - o.optLong("when") > 600_000) it.remove();
                else out.put(o);
            }
        }
        return out;
    }

    static final class Answer {
        final int status;
        final String body;
        /** A TV joined this one's home: the others are to be told. */
        boolean added;

        Answer(int status, String body) {
            this.status = status;
            this.body = body;
        }

        static Answer error(int status, String error) {
            return new Answer(status, "{\"error\":\"" + error + "\"}");
        }
    }

    /**
     * This TV's side of a pairing. A code shows only while its own Other TVs page is open, one at a time, at most 5 in
     * 10 minutes; TvHome.Pairing counts its 3 tries and 2 minutes.
     */
    static final class Host {
        private static final int CODES = 5;
        private static final long CODES_MS = 600_000;

        final TvHome home;
        private final SecureRandom random;
        private final ArrayDeque<Long> shown = new ArrayDeque<>();
        private TvHome.Pairing pairing;
        private String joiner = "", joinerName = "";
        private int tries;
        private long openUntil, codeEnds;

        Host(TvHome home, SecureRandom random) {
            this.home = home;
            this.random = random;
        }

        synchronized void page(long until) {
            openUntil = until;
            if (until == 0) pairing = null;
        }

        synchronized boolean pageOpen(long now) { return now < openUntil; }

        /** The code that shows now, or null. */
        synchronized String code(long now) {
            if (pairing != null && (!pageOpen(now) || !pairing.open(now))) pairing = null;
            return pairing == null ? null : pairing.code();
        }

        synchronized String codeFor() { return joinerName; }

        /** When the code's 2 minutes, else the page's 10, are over. */
        synchronized long nextEnd(long now) { return code(now) == null ? openUntil : Math.min(codeEnds, openUntil); }

        synchronized Answer start(JSONObject ask, long now) {
            String tv = ask.optString("tv");
            if (!tvId(tv) || tv.equals(home.tvId())) return Answer.error(400, "bad");
            if (!pageOpen(now)) return Answer.error(409, "closed");
            if (code(now) != null) return Answer.error(409, "busy");   // whoever asks: else anyone could cancel a code being typed
            while (!shown.isEmpty() && now - shown.peek() >= CODES_MS) shown.remove();
            if (shown.size() >= CODES) return Answer.error(409, "wait");
            shown.add(now);
            pairing = home.hostPairing(random, now);
            joiner = tv;
            joinerName = clean(ask.isNull("name") ? "" : ask.optString("name"), tv);
            tries = TvHome.TRIES;
            codeEnds = now + TvHome.CODE_MS;
            return new Answer(200, "{\"ok\":true}");
        }

        synchronized Answer one(JSONObject ask, long now) throws JSONException {
            byte[] x = Seal.hex(ask.optString("X"));
            if (code(now) == null || !joiner.equals(ask.optString("tv")) || tries == 0) return Answer.error(409, "over");
            if (x == null) return Answer.error(400, "bad");
            byte[][] a = pairing.answer(joiner, x, now);
            tries--;
            if (a == null) return Answer.error(400, "bad");
            return new Answer(200, new JSONObject().put("Y", Seal.hex(a[0])).put("confirmH", Seal.hex(a[1])).put("tries", tries).toString());
        }

        /** `from`: the joiner's address; `me`: this TV's as the joiner reached it. */
        synchronized Answer two(JSONObject ask, String from, String me, int port, String name, long now) throws IOException, JSONException {
            if (code(now) == null || !joiner.equals(ask.optString("tv"))) return Answer.error(409, "over");
            byte[] confirm = Seal.hex(ask.optString("confirmJ"));
            byte[] session = pairing.finish(confirm == null ? new byte[0] : confirm, now);
            if (session == null) return code(now) == null ? Answer.error(409, "over") : Answer.error(403, "code");
            pairing = null;
            TvHome.Member other = new TvHome.Member(joiner, joinerName, from, ask.optInt("port", PORT), ask.optBoolean("web"), now);
            JSONObject theirs = ask.isNull("box") ? null : Seal.open(session, ask.optString("box"), now, new Seal.Seen()).body;
            byte[] key = theirs == null ? null : Seal.hex(theirs.optString("home_key"));
            if (home.key() == null && key != null && key.length == 32 && !theirs.optString("home").isEmpty()) {
                List<TvHome.Member> all = members(theirs);
                all.add(0, other);
                home.join(key, theirs.optString("home"), all);
                return new Answer(200, Seal.seal(session, home.tvId(), now, new JSONObject().put("joined", true)));   // the joiner tells its home
            }
            home.startHome(random);
            home.add(other);
            JSONArray all = new JSONArray().put(new TvHome.Member(home.tvId(), name, me, port, false, now).json());
            for (TvHome.Member m : home.members()) all.put(m.json());
            Answer a = new Answer(200, Seal.seal(session, home.tvId(), now, new JSONObject().put("home_key", Seal.hex(home.key()))
                    .put("home", home.home()).put("members", all)));
            a.added = true;
            return a;
        }
    }

    private static boolean tvId(String s) { return s.matches("[0-9a-f]{16}"); }

    // MARK: - Files and threads

    /** {name key, role} of whoever is signed in here, or null. */
    private static String[] signedIn(Context c) {
        String[] l = read(c, PROFILE_FILE).split("\n");
        String name = Offers.profileKey(l[0]);
        return l.length < 2 || name.isEmpty() ? null : new String[] {name, l[1].trim()};
    }

    /** The same, or null for Guest too: nothing of a guest's is shared. */
    private static String[] sharer(Context c) {
        String[] who = signedIn(c);
        return who == null || ProfileManager.GUEST.equals(who[1]) ? null : who;
    }

    /** The one way the held places change (only :keys does). */
    private static synchronized void change(Context c, UnaryOperator<List<Offers.Place>> edit) {
        String before = held(c), after = write(edit.apply(parse(before, System.currentTimeMillis())));
        if (after.equals(before) || !write(c, PLACES_FILE, after)) return;
        c.sendBroadcast(new Intent(PLACES).setPackage(HomeMode.PKG));
    }

    private static String read(Context c, String name) {
        File f = new File(c.getFilesDir(), name);
        if (!f.isFile() || f.length() > 4 * 1024 * 1024) return "";
        try {
            return new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    /** A whole new file, renamed over the old. Its own temporary name: :home and :keys may write one at once. */
    private static boolean write(Context c, String name, String text) {
        File f = new File(c.getFilesDir(), name), tmp = new File(c.getFilesDir(), name + "." + android.os.Process.myTid() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        } catch (IOException e) {
            AppLog.w("handoff: couldn't save " + name);
            return false;
        }
        return tmp.renameTo(f);
    }

    private static long number(String s) {
        return s.matches("\\d{1,15}") ? Long.parseLong(s) : 0;
    }

    /** Null when it isn't an object; a stranger's thousand brackets must not end the process either. */
    private static JSONObject json(String s) {
        try {
            return new JSONObject(s);
        } catch (JSONException | RuntimeException | StackOverflowError e) {
            return null;
        }
    }

    private interface Job { void run() throws Exception; }

    private static void go(String what, Job job) {
        Thread t = new Thread(() -> safe(what, job), "Handoff " + what);
        t.setDaemon(true);
        t.start();
    }

    /** Nothing may escape a thread here: a crash would stop the remote's key service. */
    private static void safe(String what, Job job) {
        try {
            job.run();
        } catch (IOException e) {   // TvHome's reasons: plain words, nothing of anyone's
            AppLog.w("handoff " + what + ": " + e.getMessage());
        } catch (Exception e) {
            AppLog.w("handoff " + what + ": " + e.getClass().getSimpleName());
        }
    }
}
