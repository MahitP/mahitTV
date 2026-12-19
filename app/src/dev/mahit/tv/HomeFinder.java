package dev.mahit.tv;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.net.Inet4Address;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Looks for smart home devices on the home network: broadcasts for the makers that answer them (Kasa, LIFX, WiZ) and
 * mDNS for the rest (Hue, WLED, Shelly, Home Assistant), all at once. It only runs while Add Accessory is open, or for
 * a moment when a device stopped answering and may have moved to another address. Each find is told once, on the main
 * thread. stop() ends it.
 */
final class HomeFinder {
    interface Listener {
        void found(HomeDrivers.Found f);
        /** Everything has had its time: what isn't here by now isn't answering. */
        void done();
    }

    private static final String[] SERVICES = {"_hue._tcp.", "_wled._tcp.", "_shelly._tcp.", "_home-assistant._tcp.", "_ipp._tcp.", "_http._tcp."};

    private final Context context;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService workers = Executors.newFixedThreadPool(6);
    private final Set<String> told = new HashSet<>(), asked = new HashSet<>();
    private final List<NsdManager.DiscoveryListener> listening = new ArrayList<>();
    private final Deque<NsdServiceInfo> toResolve = new ArrayDeque<>();   // NsdManager resolves one at a time
    private final AtomicInteger working = new AtomicInteger();
    private NsdManager nsd;
    private WifiManager.MulticastLock lock;
    private boolean resolving, timeUp, finished;
    private volatile boolean stopped;

    /** Starts looking, for about `ms`. Main thread. */
    HomeFinder(Context c, int ms, Listener listener) {
        context = c.getApplicationContext();
        this.listener = listener;
        run(() -> HomeDrivers.kasaFind(ms, this::tell));
        run(() -> HomeDrivers.tplinkFind(ms, this::tell));
        run(() -> HomeDrivers.lifxFind(ms, this::tell));
        run(() -> HomeDrivers.wizFind(ms / 2, this::tell));
        mdns();
        main.postDelayed(() -> {
            timeUp = true;
            finish();
        }, ms);
    }

    void stop() {
        if (stopped) return;
        stopped = true;
        main.removeCallbacksAndMessages(null);
        endMdns();
        workers.shutdownNow();
    }

    private interface Job {
        void run() throws IOException;
    }

    private void run(Job job) {
        if (stopped) return;
        working.incrementAndGet();
        workers.execute(() -> {
            try {
                job.run();
            } catch (IOException e) {
                if (!stopped) AppLog.w("home search: " + e.getMessage());
            } catch (RuntimeException e) {   // a device's odd answer must not take the home screen with it
                AppLog.w("home search: " + e);
            } finally {
                working.decrementAndGet();
                main.post(this::finish);
            }
        });
    }

    private void finish() {
        if (stopped || finished || !timeUp || working.get() > 0) return;
        finished = true;
        endMdns();
        listener.done();
    }

    private void tell(HomeDrivers.Found f) {
        main.post(() -> {
            if (!stopped && told.add(f.key())) listener.found(f);
        });
    }

    // MARK: - mDNS

    private void mdns() {
        nsd = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
        if (nsd == null) return;
        WifiManager wifi = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
        try {
            if (wifi != null) {
                lock = wifi.createMulticastLock("Welly home");   // some Wi-Fi chips drop multicast without it
                lock.setReferenceCounted(false);
                lock.acquire();
            }
        } catch (RuntimeException e) {
            lock = null;
        }
        for (String type : SERVICES) {
            NsdManager.DiscoveryListener l = new NsdManager.DiscoveryListener() {
                @Override public void onServiceFound(NsdServiceInfo s) {
                    main.post(() -> heard(type, s));
                }
                @Override public void onServiceLost(NsdServiceInfo s) {}
                @Override public void onDiscoveryStarted(String t) {}
                @Override public void onDiscoveryStopped(String t) {}
                @Override public void onStartDiscoveryFailed(String t, int code) {
                    AppLog.w("mDNS " + t + ": " + code);
                }
                @Override public void onStopDiscoveryFailed(String t, int code) {}
            };
            try {
                nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, l);
                listening.add(l);
            } catch (RuntimeException e) {
                AppLog.w("mDNS " + type + ": " + e.getMessage());
            }
        }
    }

    private void endMdns() {
        for (NsdManager.DiscoveryListener l : listening) {
            try {
                nsd.stopServiceDiscovery(l);
            } catch (RuntimeException alreadyOver) {
                // it never started
            }
        }
        listening.clear();
        toResolve.clear();
        if (lock != null && lock.isHeld()) lock.release();
        lock = null;
    }

    private void heard(String type, NsdServiceInfo s) {
        // Every web page in the house is an _http._tcp: the first Shellys say no more than that, and some printers
        // (an Epson ET-2850) announce only their web page, so the rest are asked once whether they're a printer.
        if (stopped) return;
        toResolve.add(s);
        resolveNext();
    }

    @SuppressWarnings("deprecation")   // registerServiceInfoCallback is Android 14's
    private void resolveNext() {
        if (resolving || stopped || toResolve.isEmpty()) return;
        NsdServiceInfo s = toResolve.poll();
        resolving = true;
        try {
            nsd.resolveService(s, new NsdManager.ResolveListener() {
                @Override public void onResolveFailed(NsdServiceInfo i, int code) {
                    main.post(() -> resolved(null));
                }
                @Override public void onServiceResolved(NsdServiceInfo i) {
                    main.post(() -> resolved(i));
                }
            });
        } catch (RuntimeException e) {
            resolved(null);
        }
    }

    private void resolved(NsdServiceInfo i) {
        resolving = false;
        if (!stopped && i != null && i.getHost() instanceof Inet4Address) {
            String host = i.getHost().getHostAddress(), type = String.valueOf(i.getServiceType());
            boolean page = type.contains("_http") && !String.valueOf(i.getServiceName()).toLowerCase(Locale.ROOT).startsWith("shelly");
            int port = i.getPort();
            if (Lan.home(host) && asked.add(host + (type.contains("hue") ? "h" : type.contains("home-assistant") ? "a" : type.contains("ipp") || page ? "p" : ""))) {
                run(() -> {
                    if (type.contains("hue")) tell(HomeDrivers.hueFound(host, port > 0 ? port : Lan.HTTPS));
                    else if (type.contains("home-assistant")) tell(HomeDrivers.haFound(host, port > 0 ? port : 8123));
                    else if (type.contains("ipp") || page) tell(Printer.found(host));
                    else if (type.contains("wled")) tell(HomeDrivers.wledFound(host));
                    else for (HomeDrivers.Found f : HomeDrivers.shellyFound(host)) tell(f);
                });
            }
        }
        resolveNext();
    }
}
