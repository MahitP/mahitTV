package dev.mahit.tv;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.SystemClock;
import android.os.Looper;

import org.json.JSONObject;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Kasa plugs and bulbs on the LAN (docs/notes/WELLY-HOME-REMOTE-SPEC.md §1.3): the legacy protocol on TCP 9999, JSON behind a
 * 4-byte length and an XOR autokey that starts at 171. Newer firmware (KLAP, port 80) refuses 9999: the device then
 * says so instead of failing quietly. One background thread; callbacks on the main thread. Each device's MAC is kept
 * once it has answered, so when the router gives it another address (or the house moves to another Wi-Fi) a broadcast
 * search finds it again and the new address is kept.
 */
final class KasaClient implements SmartHome.Bridge {
    private static final int PORT = 9999, TIMEOUT_MS = 1500, MAX_REPLY = 64 * 1024;
    private static final long SEARCH_GAP_MS = 60_000L;   // at most one broadcast search a minute
    // The reasons a device can't be reached, in English (Ui.tr keys).
    static final String NEEDS_KLAP = "Needs KLAP (newer Kasa firmware)", NO_ANSWER = "No answer",
            NOT_HERE = "Not on this TV's network: add it again in the Kasa app";
    private static final String SYSINFO = "{\"system\":{\"get_sysinfo\":{}}}";

    private final List<SmartHome.Device> devices;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SharedPreferences learned;   // fixture → "configured|mac|host" (learned())
    private final Map<String, String> seen = new HashMap<>();   // MAC → address, from the last search (worker thread)
    private long searched = -SEARCH_GAP_MS;

    KasaClient(String config, SharedPreferences learned) {
        this.learned = learned;
        devices = Collections.unmodifiableList(parse(config));
        for (SmartHome.Device d : devices) {
            String[] l = learned(learned.getString(d.fixture, null), d.configured);
            if (l != null) {
                d.mac = l[0];
                d.host = l[1];
            }
        }
    }

    /** A stored "configured|mac|host" as {mac, host}; null when absent, malformed or for another configured address. */
    static String[] learned(String stored, String configured) {
        if (stored == null) return null;
        String[] p = stored.split("\\|", -1);
        if (p.length != 3 || !p[0].equals(configured) || p[1].isEmpty() || p[2].isEmpty()) return null;
        return new String[] {p[1], p[2]};
    }

    /** "00:11:22:33:44:55" or "001122334455" (bulbs' mic_mac) as "001122334455"; "" when it isn't 12 hex digits. */
    static String mac(String s) {
        if (s == null) return "";
        String hex = s.replaceAll("[^0-9A-Fa-f]", "").toUpperCase(java.util.Locale.ROOT);
        return hex.length() == 12 ? hex : "";
    }

    private void remember(SmartHome.Device d) {
        String value = d.configured + "|" + d.mac + "|" + d.host;
        if (!value.equals(learned.getString(d.fixture, null))) learned.edit().putString(d.fixture, value).apply();
    }

    /**
     * One request to d, and when it fails, a search for d's MAC elsewhere on the network: found at another address, the
     * request goes there (and the address is kept). Without a MAC (it never answered here) the failure stands.
     */
    private String ask(SmartHome.Device d, String json) throws IOException {
        try {
            return send(d.host, json);
        } catch (IOException e) {
            if (!found(d)) throw e;
            return send(d.host, json);
        }
    }

    /** d's MAC answers at another address (searching again if the last search is a minute old): d moved there. */
    private boolean found(SmartHome.Device d) {
        if (d.mac.isEmpty()) return false;
        if (SystemClock.elapsedRealtime() - searched >= SEARCH_GAP_MS) search();
        String moved = seen.get(d.mac);
        if (moved == null || moved.equals(d.host)) return false;
        AppLog.w("Kasa " + d.fixture + " moved: " + d.host + " → " + moved);
        d.host = moved;
        remember(d);
        return true;
    }

    private static JSONObject sysinfo(String reply) throws org.json.JSONException {
        return new JSONObject(reply).getJSONObject("system").getJSONObject("get_sysinfo");
    }

    private static String macOf(JSONObject info) {
        return mac(info.optString("mac", info.optString("mic_mac", "")));
    }

    /** Every legacy Kasa device on the network: get_sysinfo broadcast on UDP 9999, replies for 1.5 s, into `seen`. */
    private void search() {
        searched = SystemClock.elapsedRealtime();
        seen.clear();
        byte[] body = encrypt(SYSINFO);
        body = Arrays.copyOfRange(body, 4, body.length);   // UDP: no length in front
        try (DatagramSocket s = new DatagramSocket()) {
            s.setBroadcast(true);
            s.send(new DatagramPacket(body, body.length, InetAddress.getByName("255.255.255.255"), PORT));
            long end = searched + TIMEOUT_MS;
            byte[] buf = new byte[MAX_REPLY];
            while (true) {
                long left = end - SystemClock.elapsedRealtime();
                if (left <= 0) break;
                s.setSoTimeout((int) left);
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try {
                    s.receive(p);
                } catch (SocketTimeoutException timeUp) {
                    break;
                }
                try {
                    String m = macOf(sysinfo(decrypt(Arrays.copyOf(p.getData(), p.getLength()))));
                    if (!m.isEmpty()) seen.put(m, p.getAddress().getHostAddress());
                } catch (Exception notKasa) {
                    // another device on 9999: not ours
                }
            }
        } catch (IOException e) {
            AppLog.w("Kasa search: " + e.getMessage());
        }
    }

    /** `kasa=` in config.properties: "parents.bulb=192.168.1.21:bulb,mine.lamp=192.168.1.22:plug,…". */
    static List<SmartHome.Device> parse(String config) {
        List<SmartHome.Device> out = new ArrayList<>();
        if (config == null) return out;
        for (String entry : config.split(",")) {
            int eq = entry.indexOf('=');
            if (eq <= 0) continue;
            String fixture = entry.substring(0, eq).trim(), target = entry.substring(eq + 1).trim();
            int colon = target.lastIndexOf(':');
            String host = colon < 0 ? target : target.substring(0, colon).trim();
            String kind = colon < 0 ? "plug" : target.substring(colon + 1).trim().toLowerCase(java.util.Locale.ROOT);
            if (host.isEmpty() || fixture.isEmpty()) continue;
            out.add(new SmartHome.Device(fixture, host, kind.equals("bulb") ? "bulb" : "plug"));
        }
        return out;
    }

    @Override public List<SmartHome.Device> devices() {
        return devices;
    }

    @Override public SmartHome.Device device(String fixture) {
        for (SmartHome.Device d : devices) if (d.fixture.equals(fixture)) return d;
        return null;
    }

    @Override public void set(SmartHome.Device d, boolean on, SmartHome.Callback cb) {
        worker.execute(() -> {
            boolean ok;
            try {
                int state = on ? 1 : 0;
                String request = d.kind.equals("bulb")
                        ? "{\"smartlife.iot.smartbulb.lightingservice\":{\"transition_light_state\":{\"on_off\":" + state
                                + ",\"transition_period\":300}}}"
                        : "{\"system\":{\"set_relay_state\":{\"state\":" + state + "}}}";
                JSONObject reply = new JSONObject(ask(d, request));
                JSONObject r = d.kind.equals("bulb")
                        ? reply.optJSONObject("smartlife.iot.smartbulb.lightingservice")
                        : reply.optJSONObject("system");
                JSONObject inner = r == null ? null
                        : r.optJSONObject(d.kind.equals("bulb") ? "transition_light_state" : "set_relay_state");
                ok = inner != null && inner.optInt("err_code", 0) == 0;
                if (ok) {
                    d.on = on;
                    d.known = true;
                }
                reached(d, ok ? "" : NO_ANSWER);
            } catch (Exception e) {
                ok = false;
                failed(d, e);
            }
            post(cb, d, ok);
        });
    }

    @Override public void refresh(SmartHome.Callback cb) {
        for (SmartHome.Device d : devices) {
            worker.execute(() -> {
                boolean ok;
                try {
                    JSONObject info = sysinfo(ask(d, SYSINFO));
                    String m = macOf(info);
                    if (!d.mac.isEmpty() && !m.isEmpty() && !m.equals(d.mac)) {
                        // Another light has this address now (the router shuffled them): this one is elsewhere.
                        if (!found(d)) throw new IOException("another device at " + d.host);
                        info = sysinfo(send(d.host, SYSINFO));
                        m = macOf(info);
                    }
                    if (info.has("relay_state")) {
                        d.on = info.getInt("relay_state") == 1;
                    } else {
                        JSONObject light = info.getJSONObject("light_state");
                        d.on = light.getInt("on_off") == 1;
                    }
                    d.known = true;
                    if (!m.isEmpty()) {
                        d.mac = m;
                        remember(d);
                    }
                    ok = true;
                    reached(d, "");
                } catch (Exception e) {
                    ok = false;
                    failed(d, e);
                }
                post(cb, d, ok);
            });
        }
    }

    private void post(SmartHome.Callback cb, SmartHome.Device d, boolean ok) {
        if (cb != null) main.post(() -> cb.done(d, ok));
    }

    private static void reached(SmartHome.Device d, String problem) {
        d.reachable = problem.isEmpty();
        d.problem = problem;
    }

    private static void failed(SmartHome.Device d, Exception e) {
        // An address outside the TV's network: one from an older Wi-Fi. Refused on 9999 while the device is there: its
        // firmware moved to KLAP (port 80).
        reached(d, !onThisNetwork(d.host) ? NOT_HERE : e instanceof ConnectException ? NEEDS_KLAP : NO_ANSWER);
        if (!(e instanceof SocketTimeoutException)) AppLog.w("Kasa " + d.fixture + ": " + e);
    }

    /** A reason above, translated for the screen (spelled out so tools/translate.py finds them). */
    static String says(String problem) {
        switch (problem) {
            case NEEDS_KLAP: return Ui.tr("This plug’s newer firmware isn’t supported yet");
            case NO_ANSWER: return Ui.tr("No answer");
            case NOT_HERE: return Ui.tr("Not on this TV’s network: add it again in the Kasa app");
            default: return Ui.tr(problem);
        }
    }

    /** False when host is an IPv4 address outside every network this TV is on; true when that can't be told. */
    static boolean onThisNetwork(String host) {
        byte[] h = ipv4(host);
        if (h == null) return true;
        boolean any = false;
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback()) continue;
                for (InterfaceAddress a : n.getInterfaceAddresses()) {
                    if (!(a.getAddress() instanceof Inet4Address)) continue;
                    any = true;
                    if (sameNetwork(h, a.getAddress().getAddress(), a.getNetworkPrefixLength())) return true;
                }
            }
        } catch (Exception e) {
            return true;
        }
        return !any;   // offline: not this address's fault
    }

    /** "192.168.1.20" as its 4 bytes; null for anything else (a name). */
    static byte[] ipv4(String host) {
        String[] parts = host.split("\\.", -1);
        if (parts.length != 4) return null;
        byte[] out = new byte[4];
        for (int i = 0; i < 4; i++) {
            if (parts[i].isEmpty() || parts[i].length() > 3 || !parts[i].chars().allMatch(Character::isDigit)) return null;
            int v = Integer.parseInt(parts[i]);
            if (v > 255) return null;
            out[i] = (byte) v;
        }
        return out;
    }

    /** a and b share their first `prefix` bits. */
    static boolean sameNetwork(byte[] a, byte[] b, int prefix) {
        for (int bit = 0; bit < Math.min(prefix, 32); bit++) {
            int mask = 0x80 >>> (bit % 8);
            if ((a[bit / 8] & mask) != (b[bit / 8] & mask)) return false;
        }
        return true;
    }

    /** One request, one reply (both JSON), 1.5 s at most for each step. */
    static String send(String host, String json) throws IOException {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, PORT), TIMEOUT_MS);
            s.setSoTimeout(TIMEOUT_MS);
            OutputStream out = s.getOutputStream();
            out.write(encrypt(json));
            out.flush();
            DataInputStream in = new DataInputStream(s.getInputStream());
            int length = in.readInt();
            if (length < 0 || length > MAX_REPLY) throw new IOException("bad reply length " + length);
            byte[] body = new byte[length];
            in.readFully(body);
            return decrypt(body);
        }
    }

    /** The length (4 bytes, big-endian), then each byte XORed with the previous encrypted one (the first with 171). */
    static byte[] encrypt(String json) {
        byte[] plain = json.getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[4 + plain.length];
        int n = plain.length;
        out[0] = (byte) (n >>> 24);
        out[1] = (byte) (n >>> 16);
        out[2] = (byte) (n >>> 8);
        out[3] = (byte) n;
        int key = 171;
        for (int i = 0; i < n; i++) {
            int c = (plain[i] & 255) ^ key;
            key = c;
            out[4 + i] = (byte) c;
        }
        return out;
    }

    static String decrypt(byte[] body) {
        byte[] plain = new byte[body.length];
        int key = 171;
        for (int i = 0; i < body.length; i++) {
            int c = body[i] & 255;
            plain[i] = (byte) (c ^ key);
            key = c;
        }
        return new String(plain, StandardCharsets.UTF_8);
    }
}
