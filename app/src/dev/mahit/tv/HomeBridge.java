package dev.mahit.tv;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The home made on this TV (HomeStore) as the one bridge the rest of Welly knows (SmartHome.Bridge): the Home tab,
 * Welly, Claude's tools and the phone remote. Each device is read and switched off the main thread, several at once, so
 * one that's unplugged doesn't hold up the others; presses on the same one are done in order and only the last counts.
 */
final class HomeBridge implements SmartHome.Bridge {
    private static final long SEARCH_GAP_MS = 60_000L;

    private final Context context;
    private final HomeStore store;
    private final ExecutorService workers = Executors.newFixedThreadPool(6);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, SmartHome.Device> known = new HashMap<>();   // accessory id → what we last knew
    private final Map<String, Integer> wish = new HashMap<>();             // accessory id → its newest press
    private long searched = -SEARCH_GAP_MS;

    HomeBridge(Context c, HomeStore store) {
        context = c;
        this.store = store;
    }

    @Override public synchronized List<SmartHome.Device> devices() {
        store.reload();
        List<SmartHome.Device> out = new ArrayList<>();
        for (HomeStore.Accessory a : store.accessories()) if (!a.show.equals(HomeStore.PRINTER)) out.add(device(a));   // AccessoryGrid reads printers itself
        return out;
    }

    private SmartHome.Device device(HomeStore.Accessory a) {
        SmartHome.Device d = known.get(a.id);
        if (d == null || !d.fixture.equals(a.fixture())) {   // new, or in another room now: the same state, another name
            SmartHome.Device n = new SmartHome.Device(a.fixture(), a.host, a.show.equals(HomeStore.LIGHT) ? "bulb" : "plug");
            if (d != null) {
                n.on = d.on;
                n.known = d.known;
                n.level = d.level;
                n.reachable = d.reachable;
                n.problem = d.problem;
            }
            known.put(a.id, d = n);
        }
        d.light = a.show.equals(HomeStore.LIGHT);
        d.dims = a.dim;
        return d;
    }

    private static String id(String fixture) {
        return fixture.substring(fixture.lastIndexOf('.') + 1);
    }

    @Override public synchronized SmartHome.Device device(String fixture) {
        HomeStore.Accessory a = store.accessory(id(fixture));
        return a == null || a.show.equals(HomeStore.PRINTER) ? null : device(a);   // a printer is never a device
    }

    @Override public void set(SmartHome.Device d, boolean on, SmartHome.Callback cb) {
        write(d, on, -1, cb);
    }

    @Override public void level(SmartHome.Device d, int level, SmartHome.Callback cb) {
        write(d, level > 0, level, cb);
    }

    private void write(SmartHome.Device d, boolean on, int level, SmartHome.Callback cb) {
        String id = id(d.fixture);
        int mine;
        synchronized (this) {
            mine = wish.containsKey(id) ? wish.get(id) + 1 : 1;
            wish.put(id, mine);
        }
        workers.execute(() -> {
            boolean ok = true;
            synchronized (d) {   // one at a time for this device; the lock isn't held by anything on the main thread
                boolean newest;
                synchronized (this) {
                    newest = wish.get(id) == mine;
                }
                if (newest) {
                    ok = attempt(d, id, () -> {
                        HomeStore.Accessory a = store.accessory(id);
                        if (a == null) throw new IOException("removed");
                        HomeDrivers.write(a, store.hub(a.hub), on, level);
                        return null;
                    });
                    if (ok) {
                        d.on = on;
                        d.known = true;
                        if (level > 0) d.level = level;
                    }
                }
            }
            post(cb, d, ok);
        });
    }

    @Override public void refresh(SmartHome.Callback cb) {
        Map<String, List<SmartHome.Device>> hubs = new HashMap<>();
        for (SmartHome.Device d : devices()) {
            String id = id(d.fixture);
            HomeStore.Accessory a = store.accessory(id);
            if (a == null) continue;
            if (!a.hub.isEmpty()) {
                if (!hubs.containsKey(a.hub)) hubs.put(a.hub, new ArrayList<>());
                hubs.get(a.hub).add(d);
                continue;
            }
            int before = presses(id);
            workers.execute(() -> {
                HomeDrivers.State[] s = {null};
                boolean ok = attempt(d, id, () -> {
                    HomeStore.Accessory now = store.accessory(id);
                    if (now == null) throw new IOException("removed");
                    return s[0] = HomeDrivers.read(now);
                });
                if (ok && presses(id) == before) learn(d, s[0]);   // pressed meanwhile: what it said is old
                post(cb, d, ok);
            });
        }
        for (Map.Entry<String, List<SmartHome.Device>> e : hubs.entrySet()) {
            workers.execute(() -> readHub(e.getKey(), e.getValue(), cb));
        }
    }

    private void readHub(String hubId, List<SmartHome.Device> on, SmartHome.Callback cb) {
        Map<SmartHome.Device, Integer> before = new HashMap<>();
        for (SmartHome.Device d : on) before.put(d, presses(id(d.fixture)));
        Map<String, HomeDrivers.State> states = null;
        String problem = HomeDrivers.NO_ANSWER;
        for (int tries = 0; tries < 2 && states == null; tries++) {
            HomeStore.Hub hub = store.hub(hubId);
            if (hub == null) return;
            try {
                states = HomeDrivers.hub(hub);
            } catch (IOException | RuntimeException e) {
                problem = HomeDrivers.why(e);
                if (!problem.equals(HomeDrivers.NO_ANSWER) || !moved(hub.brand, hub.uid, hub.host)) break;
            }
        }
        for (SmartHome.Device d : on) {
            String id = id(d.fixture);
            HomeStore.Accessory a = store.accessory(id);
            HomeDrivers.State s = states == null || a == null ? null : states.get(a.ref);
            boolean ok = s != null && s.reachable;
            d.reachable = ok;
            d.problem = ok ? "" : states == null ? problem : HomeDrivers.NO_ANSWER;
            if (ok && presses(id) == before.get(d)) learn(d, s);
            post(cb, d, ok);
        }
    }

    private synchronized int presses(String id) {
        return wish.containsKey(id) ? wish.get(id) : 0;
    }

    private static void learn(SmartHome.Device d, HomeDrivers.State s) {
        d.on = s.on;
        if (s.level > 0) d.level = s.level;
        d.known = true;
    }

    private interface Ask {
        Object run() throws IOException;
    }

    /** Asks; with no answer, looks for the device at another address (the router moved it) and asks once more. */
    private boolean attempt(SmartHome.Device d, String id, Ask ask) {
        String problem;
        try {
            ask.run();
            problem = "";
        } catch (IOException | RuntimeException e) {
            problem = HomeDrivers.why(e);
            HomeStore.Accessory a = store.accessory(id);
            HomeStore.Hub hub = a == null ? null : store.hub(a.hub);
            if (problem.equals(HomeDrivers.NO_ANSWER) && a != null && moved(a.brand, a.uid, hub == null ? a.host : hub.host)) {
                try {
                    ask.run();
                    problem = "";
                } catch (IOException | RuntimeException again) {
                    problem = HomeDrivers.why(again);
                }
            }
        }
        d.problem = problem;
        d.reachable = problem.isEmpty();
        return d.reachable;
    }

    private final Object searching = new Object();

    /** Searches the network (once a minute at most) and keeps every new address. True if this one isn't where it was. */
    private boolean moved(String brand, String uid, String host) {
        synchronized (searching) {
            if (SystemClock.elapsedRealtime() - searched >= SEARCH_GAP_MS) {
                searched = SystemClock.elapsedRealtime();
                java.util.concurrent.CountDownLatch over = new java.util.concurrent.CountDownLatch(1);
                HomeFinder[] finder = {null};
                main.post(() -> finder[0] = new HomeFinder(context, 2500, new HomeFinder.Listener() {
                    @Override public void found(HomeDrivers.Found f) {
                        if (!f.brand.equals(HomeDrivers.HA)) store.moved(f.brand, f.uid, f.host);
                    }

                    @Override public void done() {
                        finder[0].stop();
                        over.countDown();
                    }
                }));
                try {
                    over.await(8, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        for (HomeStore.Accessory a : store.accessories()) if (a.brand.equals(brand) && a.uid.equals(uid) && a.hub.isEmpty()) return !a.host.equals(host);
        HomeStore.Hub h = store.hubFor(brand, uid);
        return h != null && !h.host.equals(host);
    }

    private void post(SmartHome.Callback cb, SmartHome.Device d, boolean ok) {
        if (cb != null) main.post(() -> cb.done(d, ok));
    }
}
