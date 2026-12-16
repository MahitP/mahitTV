package dev.mahit.tv;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

/**
 * The smart home's drivers against pretend devices on this computer, one per maker, each answering as its maker's
 * protocol says (docs/notes/PUBLIC-REPORT.md names the sources), and the home's own file.
 */
public final class HomeDriversTest {
    private static int checks;
    private static final String HERE = "127.0.0.1";

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private interface Run {
        void run() throws Exception;
    }

    private static String refused(Run r) {
        try {
            r.run();
            return "";
        } catch (Exception e) {
            return HomeDrivers.why(e);
        }
    }

    private static HomeStore.Accessory accessory(HomeDrivers.Found f) {
        return f.accessory();
    }

    private static void answer(HttpExchange x, int code, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().add("Content-Type", "application/json");
        x.sendResponseHeaders(code, b.length == 0 ? -1 : b.length);
        if (b.length > 0) x.getResponseBody().write(b);
        x.close();
    }

    private static String body(HttpExchange x) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        for (int n; (n = x.getRequestBody().read(buffer)) > 0; ) out.write(buffer, 0, n);
        return out.toString("UTF-8");
    }

    public static void main(String[] args) throws Exception {
        addresses();
        store();
        Lan.loopback = true;
        kasa();
        lifx();
        wiz();
        http();
        hue();
        homeAssistant();
        System.out.println("HomeDriversTest: " + checks + " checks passed");
        System.exit(0);   // the pretend devices' threads
    }

    private static void addresses() {
        for (String ok : new String[] {"192.168.1.20", "10.0.0.4", "172.16.0.1", "172.31.255.1", "169.254.1.1"}) check(Lan.home(ok), ok);
        for (String no : new String[] {"8.8.8.8", "172.32.0.1", "172.15.0.1", "127.0.0.1", "192.169.1.1", "example.com", "192.168.1.20.example.com", "", null,
                "192.168.1.1@8.8.8.8"}) check(!Lan.home(no), "not home: " + no);
        check(!refused(() -> Lan.http("8.8.8.8", 80, null, "GET", "/", null, 100)).isEmpty(), "never leaves the home");
    }

    private static void store() throws Exception {
        File dir = Files.createTempDirectory("welly-home").toFile(), file = new File(dir, "home.json");
        HomeStore s = new HomeStore(file);
        String living = s.room("Living Room", true), kitchen = s.room("  Kitchen\n ", false), same = s.room("KITCHEN", false);
        check(living.equals("living"), "the living room has its own id, which guests' rule knows");
        check(kitchen.equals(same) && s.roomName(kitchen).equals("Kitchen"), "one room per name, tidied");
        HomeStore.Accessory a = new HomeStore.Accessory();
        a.brand = "wled";
        a.uid = "aabbcc";
        a.host = "192.168.1.9";
        a.ref = "strip";
        a.name = "Shelf";
        a.room = living;
        a.dim = true;
        s.add(a);
        check(a.fixture().equals("living." + a.id), "room.device");
        HomeStore.Accessory again = new HomeStore.Accessory();
        again.brand = "wled";
        again.uid = "aabbcc";
        again.ref = "strip";
        again.host = "192.168.1.10";
        again.name = "WLED";
        check(s.add(again).name.equals("Shelf") && s.accessories().size() == 1, "added twice: the name they gave stays");
        check(a.host.equals("192.168.1.10"), "but its new address is kept");
        HomeStore.Hub h = new HomeStore.Hub();
        h.brand = "hue";
        h.uid = "00178";
        h.host = "192.168.1.2";
        h.key = "first";
        s.addHub(h);
        HomeStore.Accessory onHub = new HomeStore.Accessory();
        onHub.brand = "hue";
        onHub.uid = "00178";
        onHub.ref = "1";
        onHub.name = "Desk";
        onHub.hub = h.id;
        s.add(onHub);
        HomeStore.Hub paired = new HomeStore.Hub();
        paired.brand = "hue";
        paired.uid = "00178";
        paired.key = "second";
        check(s.addHub(paired).id.equals(h.id) && s.hubs().size() == 1, "paired again: the same hub, its accessories stay");
        s.moved("hue", "00178", "192.168.1.77");
        HomeStore back = new HomeStore(file);
        check(back.accessories().size() == 2 && back.rooms().size() == 2 && back.hubs().get(0).key.equals("second")
                && back.hubs().get(0).host.equals("192.168.1.77"), "read back as written");
        s.removeRoom(living);
        check(s.accessory(a.id).fixture().equals("other." + a.id), "its room went, it stays");
        check(back.reload() && back.rooms().size() == 1, "another process sees the change");
        s.removeHub(h.id);
        check(s.accessories().size() == 1 && s.hubs().isEmpty(), "a hub takes its accessories along");
        check(HomeStore.clean("a‮b").equals("a b") && HomeStore.clean(new String(new char[99]).replace('\0', 'x')).length() == 40, "names are cleaned");
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write("{\"version\":1,\"acc".getBytes(StandardCharsets.UTF_8));
        }
        check(new HomeStore(file).accessories().isEmpty() && new File(file.getPath() + ".bad").exists(), "a broken file is set aside, not lost");
    }

    // MARK: - Kasa

    private static void kasa() throws Exception {
        boolean[] on = {false, true};
        int[] bright = {40};
        String[] kind = {"bulb"};
        ServerSocket server = new ServerSocket();
        server.setReuseAddress(true);
        server.bind(new InetSocketAddress(HERE, 9999));
        thread(() -> {
            while (true) {
                try (Socket s = server.accept()) {
                    DataInputStream in = new DataInputStream(s.getInputStream());
                    byte[] d = new byte[in.readInt()];
                    in.readFully(d);
                    String q = KasaClient.decrypt(d);
                    String reply;
                    if (q.contains("get_sysinfo")) {
                        String head = "{\"system\":{\"get_sysinfo\":{\"err_code\":0,\"alias\":\"Ceiling\",\"deviceId\":\"AB\",";
                        reply = kind[0].equals("bulb") ? head + "\"mic_mac\":\"50C7BF0A1B2C\",\"model\":\"KL110\",\"is_dimmable\":1,\"light_state\":"
                                + (on[0] ? "{\"on_off\":1,\"brightness\":" + bright[0] + "}" : "{\"on_off\":0,\"dft_on_state\":{\"brightness\":" + bright[0] + "}}") + "}}}"
                                : head + "\"mac\":\"00:11:22:33:44:55\",\"model\":\"HS300\",\"children\":[{\"id\":\"00\",\"alias\":\"Fan\",\"state\":" + (on[0] ? 1 : 0)
                                + "},{\"id\":\"01\",\"alias\":\"Lamp\",\"state\":" + (on[1] ? 1 : 0) + "}]}}}";
                    } else {
                        boolean want = q.contains("\"on_off\":1") || q.contains("\"state\":1");
                        on[q.contains("AB01") ? 1 : 0] = want;
                        int b = q.indexOf("\"brightness\":");
                        if (b > 0) bright[0] = Integer.parseInt(q.substring(b + 13).split("[^0-9]")[0]);
                        reply = "{\"system\":{\"set_relay_state\":{\"err_code\":0}}}";
                    }
                    s.getOutputStream().write(KasaClient.encrypt(reply));
                }
            }
        });
        List<HomeDrivers.Found> f = HomeDrivers.kasaFound(HomeDrivers.kasaInfo(KasaClient.send(HERE, "{\"system\":{\"get_sysinfo\":{}}}")), HERE);
        check(f.size() == 1 && f.get(0).name.equals("Ceiling") && f.get(0).dim && f.get(0).uid.equals("50C7BF0A1B2C"), "Kasa bulb found");
        HomeStore.Accessory a = accessory(f.get(0));
        check(!HomeDrivers.read(a).on && HomeDrivers.read(a).level == 40, "Kasa bulb off, its last brightness known");
        HomeDrivers.write(a, null, true, 70);
        check(on[0] && bright[0] == 70 && HomeDrivers.read(a).level == 70, "Kasa bulb on at 70 %");
        kind[0] = "strip";
        check(refused(() -> HomeDrivers.read(a)).equals(HomeDrivers.NO_ANSWER), "another device at its address isn't it");
        f = HomeDrivers.kasaFound(HomeDrivers.kasaInfo(KasaClient.send(HERE, "{}".replace("{}", "{\"system\":{\"get_sysinfo\":{}}}"))), HERE);
        check(f.size() == 2 && f.get(1).name.equals("Lamp") && f.get(1).show.equals(HomeStore.OUTLET), "Kasa strip: each outlet");
        HomeStore.Accessory lamp = accessory(f.get(1));
        check(HomeDrivers.read(lamp).on, "the second outlet is on");
        HomeDrivers.write(lamp, null, false, -1);
        check(on[0] && !on[1], "only that outlet went off");
        server.close();
        check(refused(() -> HomeDrivers.write(lamp, null, true, -1)).equals(HomeDrivers.NEW_TPLINK), "its port closed: newer firmware, said so");
    }

    // MARK: - LIFX

    private static void lifx() throws Exception {
        int[] state = {0x1234, 0x8000, 32768, 3500, 0};   // hue, saturation, brightness, kelvin, power
        byte[] serial = {(byte) 0xd0, 0x73, (byte) 0xd5, 1, 2, 3, 0, 0};
        int[] lost = {1};   // the first packet never arrives: UDP
        DatagramSocket s = new DatagramSocket(new InetSocketAddress(HERE, 56700));
        udp(s, d -> {
            if (lost[0]-- > 0) return null;
            ByteBuffer in = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
            check((in.getShort(0) & 0xFFFF) == d.length, "LIFX size");
            int type = in.getShort(32) & 0xFFFF;
            boolean tagged = (in.getShort(2) & 0x2000) != 0;
            if (!tagged && !Arrays.equals(Arrays.copyOfRange(d, 8, 16), serial)) return null;
            byte[] payload = new byte[0];
            int reply = 45;
            if (type == 101) {
                reply = 107;
                ByteBuffer p = ByteBuffer.allocate(52).order(ByteOrder.LITTLE_ENDIAN);
                for (int i = 0; i < 4; i++) p.putShort((short) state[i]);
                p.putShort((short) 0).putShort((short) state[4]).put("Sofa".getBytes(StandardCharsets.UTF_8));
                payload = p.array();
            } else if (type == 102) {
                check((in.get(22) & 2) != 0, "asks for a receipt");
                for (int i = 0; i < 4; i++) state[i] = in.getShort(37 + 2 * i) & 0xFFFF;
            } else if (type == 117) state[4] = in.getShort(36) & 0xFFFF;
            byte[] out = HomeDrivers.lifxPacket(reply, serial, payload, 1, false);
            System.arraycopy(d, 4, out, 4, 4);
            return out;
        });
        HomeDrivers.Found[] found = {null};
        Lan.ask(HERE, 56700, HomeDrivers.lifxPacket(101, null, new byte[0], 1, false), 3000, 200, (h, d) -> (found[0] = HomeDrivers.lifxFound(d, h)) != null);
        check(found[0] != null && found[0].name.equals("Sofa") && found[0].uid.equals("d073d5010203"), "LIFX found after a lost packet");
        HomeStore.Accessory a = accessory(found[0]);
        check(!HomeDrivers.read(a).on && HomeDrivers.read(a).level == 50, "LIFX off at 50 %");
        HomeDrivers.write(a, null, true, 25);
        check(state[4] == 65535 && Math.abs(state[2] - 16384) < 3 && state[0] == 0x1234 && state[3] == 3500, "LIFX dims and keeps its colour");
        HomeDrivers.write(a, null, false, -1);
        check(state[4] == 0 && !HomeDrivers.read(a).on, "LIFX off");
        check(HomeDrivers.lifxFound(new byte[5], HERE) == null && HomeDrivers.lifxFound(new byte[88], HERE) == null, "junk isn't a light");
        s.close();
    }

    // MARK: - WiZ

    private static void wiz() throws Exception {
        boolean[] on = {true}, signed = {false};
        int[] dim = {80};
        DatagramSocket s = new DatagramSocket(new InetSocketAddress(HERE, 38899));
        udp(s, d -> {
            JSONObject q = new JSONObject(new String(d, StandardCharsets.UTF_8));
            String m = q.optString("method"), r;
            if (m.equals("getSystemConfig")) r = "\"result\":{\"mac\":\"a8bb50112233\",\"moduleName\":\"ESP01_SHRGB1C_31\"}";
            else if (m.equals("getPilot")) r = "\"result\":{\"mac\":\"a8bb50112233\",\"state\":" + on[0] + ",\"dimming\":" + dim[0] + "}";
            else if (signed[0]) r = "\"error\":{\"code\":-32602,\"message\":\"Invalid params\"}";
            else {
                on[0] = q.optJSONObject("params").optBoolean("state");
                dim[0] = q.optJSONObject("params").optInt("dimming", dim[0]);
                r = "\"result\":{\"success\":true}";
            }
            return ("{\"method\":\"" + m + "\",\"env\":\"pro\"," + r + "}").getBytes(StandardCharsets.UTF_8);
        });
        HomeStore.Accessory a = new HomeStore.Accessory();
        a.brand = HomeDrivers.WIZ;
        a.host = HERE;
        a.dim = true;
        check(HomeDrivers.read(a).on && HomeDrivers.read(a).level == 80, "WiZ read");
        HomeDrivers.write(a, null, true, 3);
        check(dim[0] == 10, "WiZ dims to 10 % at least");
        HomeDrivers.write(a, null, false, -1);
        check(!on[0], "WiZ off");
        signed[0] = true;
        check(refused(() -> HomeDrivers.write(a, null, true, -1)).equals(HomeDrivers.SIGNED), "WiZ's signed firmware, said so");
        check(HomeDrivers.wizFound(new JSONObject("{\"mac\":\"A8\",\"moduleName\":\"ESP10_SOCKET_06\"}"), HERE).show.equals(HomeStore.OUTLET), "a WiZ plug");
        s.close();
        long t = System.nanoTime();
        check(refused(() -> HomeDrivers.read(a)).equals(HomeDrivers.NO_ANSWER) && System.nanoTime() - t < 4_000_000_000L, "unplugged: no answer, in time");
    }

    // MARK: - WLED and Shelly

    private static void http() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(HERE, 0), 0);
        String[] wled = {"{\"on\":true,\"bri\":128}"}, gen = {"2"}, last = {""};
        boolean[] locked = {false}, out = {false};
        server.createContext("/json/info", x -> answer(x, 200, "{\"ver\":\"0.15.0\",\"leds\":{\"count\":60},\"name\":\"Shelf\",\"mac\":\"AABBCC001122\",\"brand\":\"WLED\"}"));
        server.createContext("/json/state", x -> {
            if (x.getRequestMethod().equals("POST")) wled[0] = body(x);
            answer(x, 200, wled[0]);
        });
        server.createContext("/", x -> {
            String path = x.getRequestURI().toString();
            if (path.contains("turn=") || path.contains(".Set?")) {
                last[0] = path;
                out[0] = path.contains("turn=on") || path.contains("on=true");
            }
            if (path.equals("/shelly")) {
                answer(x, 200, gen[0].equals("2") ? "{\"name\":null,\"id\":\"shellyplus2pm-a1\",\"mac\":\"A8032AB12345\",\"model\":\"SNSW-102P16EU\",\"gen\":2,\"app\":\"Plus2PM\",\"auth_en\":" + locked[0] + "}"
                        : "{\"type\":\"SHDM-2\",\"mac\":\"A8032AB12346\",\"auth\":false}");
            } else if (path.equals("/rpc/Shelly.GetStatus")) answer(x, 200, "{\"sys\":{},\"switch:0\":{\"id\":0,\"output\":false},\"switch:1\":{\"id\":1,\"output\":true}}");
            else if (path.equals("/rpc/Shelly.GetConfig")) {
                answer(x, 200, "{\"sys\":{\"device\":{\"name\":\"Hall\"}},\"switch:0\":{\"name\":\"Porch\"},\"switch:1\":{\"name\":null}}");
            } else if (path.startsWith("/rpc/Switch.GetStatus")) answer(x, 200, "{\"id\":0,\"output\":" + out[0] + "}");
            else if (path.equals("/status")) answer(x, 200, "{\"lights\":[{\"ison\":true}],\"relays\":[]}");
            else if (path.equals("/settings")) answer(x, 200, "{\"name\":\"Dimmer\"}");
            else if (path.startsWith("/light/0")) answer(x, 200, "{\"ison\":" + out[0] + ",\"brightness\":33}");
            else if (path.startsWith("/redirect")) {
                x.getResponseHeaders().add("Location", "http://8.8.8.8/");
                answer(x, 302, "");
            } else answer(x, path.startsWith("/rpc") ? 200 : 404, "{}");
        });
        server.start();
        Lan.HTTP = server.getAddress().getPort();

        HomeDrivers.Found f = HomeDrivers.wledFound(HERE);
        check(f.name.equals("Shelf") && f.uid.equals("aabbcc001122"), "WLED found");
        HomeStore.Accessory a = accessory(f);
        check(HomeDrivers.read(a).on && HomeDrivers.read(a).level == 50, "WLED 128 of 255 is 50 %");
        HomeDrivers.write(a, null, true, 100);
        check(wled[0].contains("255"), "WLED full");
        HomeDrivers.write(a, null, false, -1);
        check(!HomeDrivers.read(a).on, "WLED off");

        List<HomeDrivers.Found> s = HomeDrivers.shellyFound(HERE);
        check(s.size() == 2 && s.get(0).name.equals("Porch") && s.get(1).name.equals("Hall 2"), "Shelly Gen2: both relays, by their names");
        HomeStore.Accessory sh = accessory(s.get(1));
        HomeDrivers.write(sh, null, true, -1);
        check(last[0].equals("/rpc/Switch.Set?id=1&on=true") && HomeDrivers.read(sh).on, "Shelly Gen2 on");
        locked[0] = true;
        check(HomeDrivers.shellyFound(HERE).get(0).problem.equals(HomeDrivers.PASSWORD), "a Shelly with a password says so");
        gen[0] = "1";
        s = HomeDrivers.shellyFound(HERE);
        check(s.size() == 1 && s.get(0).name.equals("Dimmer") && s.get(0).dim, "Shelly Gen1 dimmer");
        HomeDrivers.write(accessory(s.get(0)), null, true, 60);
        check(last[0].equals("/light/0?turn=on&brightness=60") && HomeDrivers.read(accessory(s.get(0))).level == 33, "Shelly Gen1 dims");

        check(Lan.http(HERE, Lan.HTTP, null, "GET", "/redirect", null, 1000).code == 302, "a redirect is an answer, never followed");
        check(!refused(() -> Lan.http(HERE, Lan.HTTP, null, "GET", "/json/info", null, 10)).isEmpty(), "longer than allowed: stopped");
        check(!refused(() -> Lan.http(HERE, Lan.HTTP, null, "GET", "/x", null, 1000, "A", "b\r\nC: d")).isEmpty(), "no header smuggled in");
        Lan.Reply r = new Lan.Reply();
        Lan.read(new java.io.ByteArrayInputStream("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n4\r\nWell\r\n1\r\ny\r\n0\r\n\r\n".getBytes()), r, 100, Long.MAX_VALUE);
        check(r.body.equals("Welly"), "chunked");
        check(!refused(() -> Lan.read(new java.io.ByteArrayInputStream("HTTP/1.1 200 OK\r\nContent-Length: 9\r\n\r\nabc".getBytes()), new Lan.Reply(), 100, Long.MAX_VALUE)).isEmpty(), "cut short");
        server.stop(0);
    }

    // MARK: - Hue

    private static HttpsServer https(File dir, String name) throws Exception {
        File store = new File(dir, name + ".p12");
        new ProcessBuilder(System.getProperty("java.home") + "/bin/keytool", "-genkeypair", "-alias", "a", "-keyalg", "EC", "-dname", "CN=" + name,
                "-keystore", store.getPath(), "-storepass", "pretend", "-storetype", "PKCS12", "-validity", "2").redirectErrorStream(true).start().waitFor();
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = new FileInputStream(store)) {
            ks.load(in, "pretend".toCharArray());
        }
        KeyManagerFactory k = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        k.init(ks, "pretend".toCharArray());
        SSLContext c = SSLContext.getInstance("TLS");
        c.init(k.getKeyManagers(), null, null);
        HttpsServer s = HttpsServer.create(new InetSocketAddress(HERE, 0), 0);
        s.setHttpsConfigurator(new HttpsConfigurator(c));
        return s;
    }

    private static void hue() throws Exception {
        File dir = Files.createTempDirectory("welly-hue").toFile();
        boolean[] pressed = {false}, on = {true};
        String[] last = {""};
        String key = "abcdefghijklmnopqrstuvwxyz0123456789ABCD";
        HttpHandler bridge = x -> {
            String path = x.getRequestURI().getPath();
            if (path.equals("/api/config")) answer(x, 200, "{\"name\":\"Hue Bridge\",\"bridgeid\":\"001788FFFE112233\",\"modelid\":\"BSB002\"}");
            else if (path.equals("/api")) {
                answer(x, 200, pressed[0] ? "[{\"success\":{\"username\":\"" + key + "\",\"clientkey\":\"00\"}}]"
                        : "[{\"error\":{\"type\":101,\"address\":\"\",\"description\":\"link button not pressed\"}}]");
            } else if (!key.equals(x.getRequestHeaders().getFirst("hue-application-key"))) answer(x, 403, "{}");
            else if (path.endsWith("/light")) {
                answer(x, 200, "{\"errors\":[],\"data\":[{\"id\":\"l-1\",\"owner\":{\"rid\":\"d-1\",\"rtype\":\"device\"},\"metadata\":{\"name\":\"Sofa left\",\"archetype\":\"sultan_bulb\"},\"on\":{\"on\":"
                        + on[0] + "},\"dimming\":{\"brightness\":45.5}},{\"id\":\"l-2\",\"owner\":{\"rid\":\"d-2\"},\"metadata\":{\"name\":\"Plug\",\"archetype\":\"plug\"},\"on\":{\"on\":true}}]}");
            } else if (path.endsWith("/room")) answer(x, 200, "{\"data\":[{\"metadata\":{\"name\":\"Living room\"},\"children\":[{\"rid\":\"d-1\",\"rtype\":\"device\"}]}]}");
            else if (path.endsWith("/zigbee_connectivity")) answer(x, 200, "{\"data\":[{\"owner\":{\"rid\":\"d-2\"},\"status\":\"connectivity_issue\"}]}");
            else {
                last[0] = x.getRequestMethod() + " " + path + " " + body(x);
                on[0] = last[0].contains("\"on\":true");
                answer(x, 200, "{}");
            }
        };
        HttpsServer s = https(dir, "bridge");
        s.createContext("/", bridge);
        s.start();
        int port = s.getAddress().getPort();
        HomeDrivers.Found f = HomeDrivers.hueFound(HERE, port);
        check(f.hub && f.uid.equals("001788fffe112233"), "Hue Bridge found");
        check(HomeDrivers.huePair(f) == null, "its button isn't pressed yet: keep asking");
        pressed[0] = true;
        HomeStore.Hub h = HomeDrivers.huePair(f);
        check(h.key.equals(key) && h.pin.length() == 64, "paired, and its certificate remembered");
        List<HomeDrivers.Listed> l = HomeDrivers.list(h);
        check(l.size() == 2 && l.get(0).found.room.equals("Living room") && l.get(0).found.dim && l.get(0).state.level == 46, "Hue lights with their rooms");
        check(l.get(1).found.show.equals(HomeStore.OUTLET) && !l.get(1).state.reachable, "a Hue plug out of reach");
        HomeDrivers.write(accessory(l.get(0).found), h, true, 30);
        check(last[0].startsWith("PUT /clip/v2/resource/light/l-1 ") && last[0].contains("\"brightness\":30"), "Hue dims");
        Map<String, HomeDrivers.State> all = HomeDrivers.hub(h);
        check(all.get("l-1").on && all.size() == 2, "all of them in one go");
        HomeStore.Hub wrong = new HomeStore.Hub();
        wrong.brand = "hue";
        wrong.host = HERE;
        wrong.port = port;
        wrong.pin = h.pin;
        wrong.key = "forgotten";
        check(refused(() -> HomeDrivers.hub(wrong)).equals(HomeDrivers.SIGN_IN), "a key the bridge forgot: connect again");
        HttpsServer other = https(dir, "impostor");
        boolean[] told = {false};
        other.createContext("/", x -> {
            told[0] = true;
            answer(x, 200, "{}");
        });
        other.start();
        h.port = other.getAddress().getPort();
        check(refused(() -> HomeDrivers.hub(h)).equals(HomeDrivers.OTHER_CERTIFICATE) && !told[0], "something else at its address never gets the key");
        s.stop(0);
        other.stop(0);
    }

    // MARK: - Home Assistant

    private static void homeAssistant() throws Exception {
        HttpServer s = HttpServer.create(new InetSocketAddress(HERE, 0), 0);
        String[] last = {"", ""};
        int[] renewals = {0};
        boolean[] signedOut = {false};
        s.createContext("/", x -> {
            String path = x.getRequestURI().getPath(), b = body(x);
            if (path.equals("/manifest.json")) answer(x, 200, "{\"name\":\"Home Assistant\",\"short_name\":\"Home Assistant\"}");
            else if (path.equals("/auth/token")) {
                last[0] = b;
                if (b.contains("authorization_code")) answer(x, 200, "{\"access_token\":\"A\",\"expires_in\":1800,\"refresh_token\":\"R\",\"token_type\":\"Bearer\"}");
                else {
                    renewals[0]++;
                    answer(x, signedOut[0] ? 400 : 200, signedOut[0] ? "{\"error\":\"invalid_grant\"}" : "{\"access_token\":\"B\",\"expires_in\":1800}");
                }
            } else if (!"Bearer B".equals(x.getRequestHeaders().getFirst("Authorization"))) answer(x, 401, "{}");
            else if (path.equals("/api/states")) {
                answer(x, 200, "[{\"entity_id\":\"light.desk\",\"state\":\"on\",\"attributes\":{\"friendly_name\":\"Desk\",\"brightness\":128,\"supported_color_modes\":[\"brightness\"]}},"
                        + "{\"entity_id\":\"light.old\",\"state\":\"unavailable\",\"attributes\":{\"supported_color_modes\":[\"onoff\"]}},"
                        + "{\"entity_id\":\"switch.heater\",\"state\":\"off\",\"attributes\":{\"friendly_name\":\"Heater\"}},"
                        + "{\"entity_id\":\"lock.front_door\",\"state\":\"locked\",\"attributes\":{}},{\"entity_id\":\"cover.garage\",\"state\":\"closed\",\"attributes\":{}}]");
            } else if (path.equals("/api/template")) answer(x, 200, "{\"light.desk\": \"Office\"}");
            else {
                last[1] = path + " " + b;
                answer(x, 200, "[]");
            }
        });
        s.start();
        HomeDrivers.Found f = HomeDrivers.haFound(HERE, s.getAddress().getPort());
        check(f.hub && !f.secure, "Home Assistant found");
        HomeStore.Hub h = HomeDrivers.haPair(f, "http://192.168.1.5:9/", "co de", "v");
        check(h.key.equals("R") && last[0].contains("code=co+de") && last[0].contains("client_id=http%3A%2F%2F192.168.1.5%3A9%2F"), "signed in with the phone's code");
        List<HomeDrivers.Listed> l = HomeDrivers.list(h);
        check(l.size() == 3, "lights and switches, never a lock or a garage door");
        check(l.get(0).found.room.equals("Office") && l.get(0).found.dim && l.get(0).state.level == 50, "its room and brightness");
        check(!l.get(1).found.dim && !l.get(1).state.reachable && l.get(1).found.name.equals("old"), "an old one: on and off only, unavailable");
        HomeDrivers.write(accessory(l.get(0).found), h, true, 20);
        check(last[1].startsWith("/api/services/light/turn_on ") && last[1].contains("\"brightness_pct\":20"), "Home Assistant dims");
        check(renewals[0] == 1, "one key serves its half hour");
        HomeStore.Accessory lock = new HomeStore.Accessory();
        lock.brand = "ha";
        lock.ref = "lock.front_door";
        check(!refused(() -> HomeDrivers.write(lock, h, false, -1)).isEmpty(), "a lock is refused even if asked for by name");
        signedOut[0] = true;
        HomeStore.Hub out = new HomeStore.Hub();
        out.brand = "ha";
        out.host = HERE;
        out.port = h.port;
        out.key = "gone";
        check(refused(() -> HomeDrivers.hub(out)).equals(HomeDrivers.SIGN_IN), "signed out there: connect again");
        s.stop(0);
    }

    private interface Udp {
        byte[] answer(byte[] d) throws Exception;
    }

    private static void udp(DatagramSocket s, Udp u) {
        thread(() -> {
            byte[] buffer = new byte[2048];
            while (true) {
                DatagramPacket p = new DatagramPacket(buffer, buffer.length);
                s.receive(p);
                byte[] out = u.answer(Arrays.copyOf(buffer, p.getLength()));
                if (out != null) s.send(new DatagramPacket(out, out.length, p.getSocketAddress()));
            }
        });
    }

    private static void thread(Run r) {
        Thread t = new Thread(() -> {
            try {
                r.run();
            } catch (java.net.SocketException closed) {
                // the test is done with it
            } catch (Exception e) {
                e.printStackTrace();
            }
        });
        t.setDaemon(true);
        t.start();
    }
}
