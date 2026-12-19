package dev.mahit.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The makers Welly speaks to on the home network, each with its own local protocol and no cloud account
 * (docs/notes/PUBLIC-PLAN.md, Phase 2): Kasa, LIFX, WiZ, WLED, Shelly, Philips Hue and Home Assistant. For each: what
 * answers a search, what it says now, and how to switch it. Everything blocks: never on the main thread. The packets
 * and the parsing are plain functions, checked by tools/HomeDriversTest.java against tools/fake_home.py.
 */
final class HomeDrivers {
    private HomeDrivers() {}

    static final String KASA = "kasa", LIFX = "lifx", WIZ = "wiz", WLED = "wled", SHELLY = "shelly", HUE = "hue", HA = "ha", IPP = "ipp";

    // Why something can't be reached or added, in English (says() translates them).
    static final String NO_ANSWER = "No answer", PASSWORD = "It has a password", SIGNED = "Only listens to the WiZ app",
            NEW_TPLINK = "Newer TP-Link firmware", OTHER_CERTIFICATE = "Not the bridge you added", SIGN_IN = "Connect it again";

    /** A device said no, and why (one of the reasons above). */
    static final class Refused extends IOException {
        Refused(String why) {
            super(why);
        }
    }

    /** Something a search turned up: an accessory, a hub (it needs connecting first), or one that can't be added. */
    static final class Found {
        String brand = "", uid = "", host = "", name = "", ref = "", show = HomeStore.LIGHT, room = "", problem = "";
        int port;
        boolean dim, hub, secure;

        String key() {
            return brand + "|" + uid + "|" + ref;
        }

        /** Its name; WiZ keeps its lights' names in its cloud. */
        String title() {
            return !name.isEmpty() ? name : show.equals(HomeStore.OUTLET) ? Ui.tr("Plug") : Ui.tr("Light");
        }

        HomeStore.Accessory accessory() {
            HomeStore.Accessory a = new HomeStore.Accessory();
            a.brand = brand;
            a.uid = uid;
            a.host = host;
            a.name = title();
            a.ref = ref;
            a.show = show;
            a.dim = dim;
            return a;
        }
    }

    static final class State {
        boolean on, reachable = true;
        int level = -1;   // 1–100, or -1: it doesn't dim, or didn't say

        State(boolean on, int level) {
            this.on = on;
            this.level = level;
        }
    }

    interface Sink {
        void found(Found f);
    }

    /** The maker's own name, never translated. */
    static String maker(String brand) {
        switch (brand) {
            case KASA: return "TP-Link Kasa";
            case LIFX: return "LIFX";
            case WIZ: return "WiZ";
            case WLED: return "WLED";
            case SHELLY: return "Shelly";
            case HUE: return "Philips Hue";
            case HA: return "Home Assistant";
            case IPP: return "AirPrint";
            default: return brand;
        }
    }

    /** A reason above, for the screen (spelled out so tools/translate.py finds them). */
    static String says(String problem) {
        switch (problem) {
            case "": return "";
            case NO_ANSWER: return Ui.tr("Not responding");
            case PASSWORD: return Ui.tr("It has a password, which WellyTV can’t use yet");
            case SIGNED: return Ui.tr("Its newer firmware only listens to the WiZ app");
            case NEW_TPLINK: return Ui.tr("Its newer firmware needs the TP-Link app: add it to Home Assistant, then here");
            case OTHER_CERTIFICATE: return Ui.tr("Connect it again in Add Accessory");
            case SIGN_IN: return Ui.tr("Connect it again in Add Accessory");
            default: return Ui.tr("Not responding");
        }
    }

    static String why(Exception e) {
        if (e instanceof Refused) return e.getMessage();
        if (e instanceof Lan.WrongCertificate) return OTHER_CERTIFICATE;
        return NO_ANSWER;
    }

    private static JSONObject json(String text) throws IOException {
        try {
            return new JSONObject(text);
        } catch (JSONException e) {
            throw new IOException("not JSON");
        }
    }

    private static JSONArray array(String text) throws IOException {
        try {
            return new JSONArray(text);
        } catch (JSONException e) {
            throw new IOException("not JSON");
        }
    }

    private static Lan.Reply ok(Lan.Reply r, String refused) throws IOException {
        if (r.code == 401 || r.code == 403) throw new Refused(refused);
        if (r.code < 200 || r.code > 299) throw new IOException("HTTP " + r.code);
        return r;
    }

    private static int percent(double value, double full) {
        return (int) Math.max(1, Math.min(100, Math.round(value * 100 / full)));
    }

    // MARK: - Everyone

    /** What this accessory says now. Hubs' accessories are read together: hub(). */
    static State read(HomeStore.Accessory a) throws IOException {
        switch (a.brand) {
            case KASA: return kasaState(kasaInfo(KasaClient.send(a.host, SYSINFO)), a);
            case LIFX: return lifxState(lifxAsk(a, 101, new byte[0], 107));
            case WIZ: return wizState(wizAsk(a.host, "{\"method\":\"getPilot\",\"params\":{}}"));
            case WLED: return wledState(json(ok(Lan.http(a.host, Lan.HTTP, null, "GET", "/json/state", null, Lan.SMALL), PASSWORD).body));
            case SHELLY: return shellyState(json(shelly(a, shellyRead(a.ref))), a.ref);
            default: throw new IOException("no driver for " + a.brand);
        }
    }

    /** On or off; `level` 1–100 sets the brightness too (-1 leaves it). */
    static void write(HomeStore.Accessory a, HomeStore.Hub hub, boolean on, int level) throws IOException {
        switch (a.brand) {
            case KASA: kasaWrite(a, on, level); return;
            case LIFX: lifxWrite(a, on, level); return;
            case WIZ: wizAsk(a.host, wizSet(on, level)); return;
            case WLED: {
                String body = !on ? "{\"on\":false}" : level > 0 ? "{\"on\":true,\"bri\":" + Math.max(1, Math.round(level * 2.55f)) + "}" : "{\"on\":true}";
                ok(Lan.http(a.host, Lan.HTTP, null, "POST", "/json/state", body, Lan.SMALL), PASSWORD);
                return;
            }
            case SHELLY: shelly(a, shellyWrite(a.ref, on, level)); return;
            case HUE: hueWrite(hub, a.ref, on, level); return;
            case HA: haWrite(hub, a.ref, on, level); return;
            default: throw new IOException("no driver for " + a.brand);
        }
    }

    /** Every accessory of a hub, with its state: by ref. */
    static Map<String, State> hub(HomeStore.Hub hub) throws IOException {
        Map<String, State> out = new HashMap<>();
        for (Listed l : hub.brand.equals(HUE) ? hueList(hub, false) : haList(hub, false)) out.put(l.found.ref, l.state);
        return out;
    }

    /** What a hub has to offer, with its own names and rooms. */
    static List<Listed> list(HomeStore.Hub hub) throws IOException {
        return hub.brand.equals(HUE) ? hueList(hub, true) : haList(hub, true);
    }

    static final class Listed {
        final Found found;
        final State state;

        Listed(Found found, State state) {
            this.found = found;
            this.state = state;
        }
    }

    /** Searches by broadcast: whatever answers within `ms` goes to `sink`, some of it twice. */
    static void kasaFind(int ms, Sink sink) throws IOException {
        byte[] ask = KasaClient.encrypt(SYSINFO);
        Lan.shout(9999, Arrays.copyOfRange(ask, 4, ask.length), ms, 1000, (host, data) -> {
            try {
                for (Found f : kasaFound(kasaInfo(KasaClient.decrypt(data)), host)) sink.found(f);
            } catch (IOException notKasa) {
                // something else on 9999
            }
            return false;
        });
    }

    /** TP-Link's newer devices (Tapo, and Kasa's since 2023) answer on 20002, and want a TP-Link account: said, not added. */
    static void tplinkFind(int ms, Sink sink) throws IOException {
        Lan.shout(20002, hex("020000010000000000000000463cb5d3"), ms, 1500, (host, data) -> {
            try {
                if (data.length > 16) {
                    JSONObject r = json(new String(data, 16, data.length - 16, StandardCharsets.UTF_8)).optJSONObject("result");
                    if (r != null && r.optString("device_type").matches("(?i).*(BULB|PLUG|SWITCH).*")) {
                        Found f = new Found();
                        f.brand = "tplink";
                        f.uid = KasaClient.mac(r.optString("mac"));
                        f.host = host;
                        f.name = HomeStore.clean("TP-Link " + r.optString("device_model").replaceAll("\\(.*", ""));
                        f.problem = NEW_TPLINK;
                        sink.found(f);
                    }
                }
            } catch (IOException notTpLink) {
                // something else on 20002
            }
            return false;
        });
    }

    static void lifxFind(int ms, Sink sink) throws IOException {
        Lan.shout(56700, lifxPacket(101, null, new byte[0], 1, false), ms, 1000, (host, data) -> {
            Found f = lifxFound(data, host);
            if (f != null) sink.found(f);
            return false;
        });
    }

    static void wizFind(int ms, Sink sink) throws IOException {
        byte[] hello = ("{\"method\":\"registration\",\"params\":{\"phoneMac\":\"AAAAAAAAAAAA\",\"register\":false,"
                + "\"phoneIp\":\"1.2.3.4\",\"id\":\"1\"}}").getBytes(StandardCharsets.UTF_8);
        List<String> hosts = new ArrayList<>();
        Lan.shout(WIZ_PORT, hello, ms, 1000, (host, data) -> {
            if (!hosts.contains(host) && new String(data, StandardCharsets.UTF_8).contains("\"mac\"")) hosts.add(host);
            return false;
        });
        for (String h : hosts) {
            try {
                sink.found(wizFound(wizAsk(h, WIZ_SYSTEM), h));
            } catch (IOException gone) {
                // answered the search, then nothing
            }
        }
    }

    /** What's at this address? Every maker's own "who are you", in turn. Empty: nothing Welly knows. */
    static List<Found> probe(String host) {
        List<Found> out = new ArrayList<>();
        try {
            out.addAll(shellyFound(host));
        } catch (IOException no) { /* not a Shelly */ }
        if (out.isEmpty()) try {
            out.add(wledFound(host));
        } catch (IOException no) { /* not WLED */ }
        if (out.isEmpty()) try {
            out.add(hueFound(host, Lan.HTTPS));
        } catch (IOException no) { /* not a Hue Bridge */ }
        if (out.isEmpty()) try {
            out.add(haFound(host, 8123));
        } catch (IOException no) { /* not Home Assistant */ }
        if (out.isEmpty()) try {
            out.addAll(kasaFound(kasaInfo(KasaClient.send(host, SYSINFO)), host));
        } catch (IOException no) { /* not Kasa */ }
        if (out.isEmpty()) try {
            out.add(wizFound(wizAsk(host, WIZ_SYSTEM), host));
        } catch (IOException no) { /* not WiZ */ }
        if (out.isEmpty()) try {
            Lan.ask(host, 56700, lifxPacket(101, null, new byte[0], 1, false), 1500, 500, (from, data) -> {
                Found f = lifxFound(data, from);
                if (f != null) out.add(f);
                return f != null;
            });
        } catch (IOException no) { /* not LIFX */ }
        if (out.isEmpty()) try {
            out.add(Printer.found(host));
        } catch (IOException no) { /* not a printer */ }
        return out;
    }

    // MARK: - TP-Link Kasa (TCP 9999, KasaClient's envelope)

    private static final String SYSINFO = "{\"system\":{\"get_sysinfo\":{}}}";

    static JSONObject kasaInfo(String reply) throws IOException {
        JSONObject s = json(reply).optJSONObject("system"), i = s == null ? null : s.optJSONObject("get_sysinfo");
        if (i == null) throw new IOException("not Kasa");
        return i;
    }

    static List<Found> kasaFound(JSONObject i, String host) {
        List<Found> out = new ArrayList<>();
        String uid = KasaClient.mac(i.optString("mac", i.optString("mic_mac", "")));
        if (uid.isEmpty()) return out;
        JSONArray children = i.optJSONArray("children");
        int parts = children == null ? 1 : children.length();
        for (int n = 0; n < parts; n++) {
            JSONObject child = children == null ? null : children.optJSONObject(n);
            Found f = new Found();
            f.brand = KASA;
            f.uid = uid;
            f.host = host;
            f.name = HomeStore.clean((child == null ? i : child).optString("alias", i.optString("model")));
            if (i.has("light_state")) {
                f.ref = "bulb";
                f.dim = i.optInt("is_dimmable", 1) == 1;
            } else if (child != null) {
                String id = child.optString("id");
                f.ref = "child:" + (id.length() <= 2 ? i.optString("deviceId") + id : id);
                f.show = HomeStore.OUTLET;
            } else if (i.has("brightness")) {
                f.ref = "dimmer";
                f.dim = true;
            } else {
                f.ref = "plug";
                // A wall switch (HS200, KS200…) turns on a light; a plug, anything.
                f.show = i.optString("model").matches("(?i)(HS2|KS2|ES2).*") ? HomeStore.LIGHT : HomeStore.OUTLET;
            }
            out.add(f);
        }
        return out;
    }

    static State kasaState(JSONObject i, HomeStore.Accessory a) throws IOException {
        String uid = KasaClient.mac(i.optString("mac", i.optString("mic_mac", "")));
        if (!uid.isEmpty() && !a.uid.isEmpty() && !uid.equals(a.uid)) throw new IOException("another device at this address");
        if (a.ref.startsWith("child:")) {
            JSONArray c = i.optJSONArray("children");
            for (int n = 0; c != null && n < c.length(); n++) {
                JSONObject o = c.optJSONObject(n);
                if (o != null && a.ref.endsWith(o.optString("id", "?"))) return new State(o.optInt("state") == 1, -1);
            }
            throw new IOException("no such outlet");
        }
        JSONObject light = i.optJSONObject("light_state");
        if (light != null) {
            JSONObject was = light.optJSONObject("dft_on_state");
            int b = light.optInt("brightness", was == null ? 0 : was.optInt("brightness"));
            return new State(light.optInt("on_off") == 1, a.dim && b > 0 ? b : -1);
        }
        int b = i.optInt("brightness");
        return new State(i.optInt("relay_state") == 1, a.dim && b > 0 ? b : -1);
    }

    private static void kasaWrite(HomeStore.Accessory a, boolean on, int level) throws IOException {
        int state = on ? 1 : 0;
        String request;
        if (a.ref.equals("bulb")) {
            request = "{\"smartlife.iot.smartbulb.lightingservice\":{\"transition_light_state\":{\"on_off\":" + state
                    + (on && level > 0 ? ",\"brightness\":" + level : "") + ",\"transition_period\":300}}}";
        } else {
            String relay = "\"system\":{\"set_relay_state\":{\"state\":" + state + "}}";
            request = a.ref.startsWith("child:") ? "{\"context\":{\"child_ids\":[\"" + a.ref.substring(6) + "\"]}," + relay + "}"
                    : on && level > 0 && a.ref.equals("dimmer")
                    ? "{\"smartlife.iot.dimmer\":{\"set_brightness\":{\"brightness\":" + level + "}}," + relay + "}" : "{" + relay + "}";
        }
        String reply;
        try {
            reply = KasaClient.send(a.host, request);
        } catch (ConnectException e) {
            throw new Refused(NEW_TPLINK);   // there, but its port is closed: the newer firmware
        }
        if (reply.matches("(?s).*\"err_code\"\\s*:\\s*-?[1-9].*")) throw new IOException("Kasa refused");
    }

    // MARK: - LIFX (UDP 56700, binary, little-endian)

    private static final int LIFX_SOURCE = 0x57454C4C;

    /** Header (36 bytes) and payload. No target: everyone. `ack`: ask for a receipt, for what changes something. */
    static byte[] lifxPacket(int type, byte[] target, byte[] payload, int sequence, boolean ack) {
        ByteBuffer b = ByteBuffer.allocate(36 + payload.length).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort((short) (36 + payload.length));
        b.putShort((short) (target == null ? 0x3400 : 0x1400));   // protocol 1024, addressable, tagged for everyone
        b.putInt(LIFX_SOURCE);
        b.put(target == null ? new byte[8] : Arrays.copyOf(target, 8));
        b.put(new byte[6]);
        b.put((byte) (ack ? 2 : 0));
        b.put((byte) sequence);
        b.putLong(0);
        b.putShort((short) type);
        b.putShort((short) 0);
        b.put(payload);
        return b.array();
    }

    private static int lifxType(byte[] d) {
        if (d.length < 36) return -1;
        ByteBuffer b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
        return (b.getShort(0) & 0xFFFF) == d.length && b.getInt(4) == LIFX_SOURCE ? b.getShort(32) & 0xFFFF : -1;
    }

    static Found lifxFound(byte[] d, String host) {
        if (lifxType(d) != 107 || d.length < 88) return null;
        Found f = new Found();
        f.brand = LIFX;
        f.uid = hex(d, 8, 6);
        f.host = host;
        int end = 48;
        while (end < 80 && d[end] != 0) end++;
        f.name = HomeStore.clean(new String(d, 48, end - 48, StandardCharsets.UTF_8));
        if (f.name.isEmpty()) f.name = "LIFX";
        f.ref = "light";
        f.dim = true;
        return f;
    }

    static State lifxState(byte[] d) {
        ByteBuffer b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
        return new State((b.getShort(46) & 0xFFFF) > 0, percent(b.getShort(40) & 0xFFFF, 65535));
    }

    private static byte[] lifxAsk(HomeStore.Accessory a, int type, byte[] payload, int answer) throws IOException {
        byte[] target = hex(a.uid);
        byte[][] got = {null};
        Lan.ask(a.host, 56700, lifxPacket(type, target, payload, 1, answer == 45), 1600, 450, (host, data) -> {
            if (lifxType(data) != answer || !hex(data, 8, 6).equals(a.uid)) return false;
            got[0] = data;
            return true;
        });
        if (got[0] == null || answer == 107 && got[0].length < 88) throw new IOException("no answer");
        return got[0];
    }

    private static void lifxWrite(HomeStore.Accessory a, boolean on, int level) throws IOException {
        if (on && level > 0) {
            byte[] now = lifxAsk(a, 101, new byte[0], 107);   // its colour stays: only the brightness changes
            lifxAsk(a, 102, lifxColour(now, level), 45);
        }
        lifxAsk(a, 117, ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN).putShort((short) (on ? 0xFFFF : 0)).putInt(300).array(), 45);
    }

    static byte[] lifxColour(byte[] state, int level) {
        ByteBuffer b = ByteBuffer.allocate(13).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) 0);
        b.put(state, 36, 4);   // hue, saturation
        b.putShort((short) Math.round(level * 65535 / 100f));
        b.put(state, 42, 2);   // kelvin
        b.putInt(300);
        return b.array();
    }

    static byte[] hex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) out[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return out;
    }

    private static String hex(byte[] d, int from, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = from; i < from + n; i++) b.append(String.format(Locale.ROOT, "%02x", d[i]));
        return b.toString();
    }

    // MARK: - WiZ (UDP 38899, JSON)

    private static final int WIZ_PORT = 38899;
    private static final String WIZ_SYSTEM = "{\"method\":\"getSystemConfig\",\"params\":{}}";

    static String wizSet(boolean on, int level) {
        return "{\"method\":\"setPilot\",\"params\":{\"state\":" + on + (on && level > 0 ? ",\"dimming\":" + Math.max(10, level) : "") + "}}";
    }

    private static JSONObject wizAsk(String host, String request) throws IOException {
        String[] got = {null};
        String method = request.substring(11, request.indexOf('"', 11));
        Lan.ask(host, WIZ_PORT, request.getBytes(StandardCharsets.UTF_8), 2200, 600, (from, data) -> {
            String s = new String(data, StandardCharsets.UTF_8);
            if (!s.contains("\"" + method + "\"")) return false;
            got[0] = s;
            return true;
        });
        if (got[0] == null) throw new IOException("no answer");
        return wizResult(got[0]);
    }

    static JSONObject wizResult(String reply) throws IOException {
        JSONObject o = json(reply), r = o.optJSONObject("result"), e = o.optJSONObject("error");
        // Newer firmware wants each change signed with a key only the WiZ app has.
        if (e != null && (e.optInt("code") == -32602 || e.optInt("code") == -32605)) throw new Refused(SIGNED);
        if (r == null) throw new IOException("WiZ refused");
        return r;
    }

    static Found wizFound(JSONObject r, String host) {
        Found f = new Found();
        f.brand = WIZ;
        f.uid = r.optString("mac").toLowerCase(Locale.ROOT);
        f.host = host;
        boolean socket = r.optString("moduleName").toUpperCase(Locale.ROOT).contains("SOCKET");
        f.ref = socket ? "socket" : "bulb";
        f.show = socket ? HomeStore.OUTLET : HomeStore.LIGHT;
        f.dim = !socket;
        return f;
    }

    static State wizState(JSONObject r) {
        int d = r.optInt("dimming");
        return new State(r.optBoolean("state"), d > 0 ? d : -1);
    }

    // MARK: - WLED (HTTP, JSON)

    static Found wledFound(String host) throws IOException {
        JSONObject i = json(ok(Lan.http(host, Lan.HTTP, null, "GET", "/json/info", null, Lan.SMALL), PASSWORD).body);
        if (!i.has("leds") || i.optString("mac").isEmpty()) throw new IOException("not WLED");
        Found f = new Found();
        f.brand = WLED;
        f.uid = i.optString("mac").toLowerCase(Locale.ROOT);
        f.host = host;
        f.name = HomeStore.clean(i.optString("name", "WLED"));
        f.ref = "strip";
        f.dim = true;
        return f;
    }

    static State wledState(JSONObject s) {
        int b = s.optInt("bri");
        return new State(s.optBoolean("on"), b > 0 ? percent(b, 255) : -1);
    }

    // MARK: - Shelly (HTTP: Gen1's paths, and RPC since Gen2)

    /** Each relay or light of the device: ref is "switch:0", "light:0" (Gen2 and later), "relay/0" or "light/0" (Gen1). */
    static List<Found> shellyFound(String host) throws IOException {
        JSONObject who = json(ok(Lan.http(host, Lan.HTTP, null, "GET", "/shelly", null, Lan.SMALL), PASSWORD).body);
        boolean rpc = who.optInt("gen", 1) >= 2;
        String uid = KasaClient.mac(who.optString("mac"));
        if (uid.isEmpty() || !rpc && !who.has("type")) throw new IOException("not a Shelly");
        List<Found> out = new ArrayList<>();
        String model = rpc ? who.optString("app", who.optString("model")) : who.optString("type");
        if (who.optBoolean("auth_en") || who.optBoolean("auth")) {
            Found f = shellyPart(uid, host, HomeStore.clean("Shelly " + model), "", HomeStore.OUTLET);
            f.problem = PASSWORD;
            out.add(f);
            return out;
        }
        JSONObject status = json(ok(Lan.http(host, Lan.HTTP, null, "GET", rpc ? "/rpc/Shelly.GetStatus" : "/status", null, Lan.SMALL), PASSWORD).body);
        JSONObject config = new JSONObject();
        try {
            config = json(Lan.http(host, Lan.HTTP, null, "GET", rpc ? "/rpc/Shelly.GetConfig" : "/settings", null, Lan.SMALL).body);
        } catch (IOException nameless) {
            // its names only
        }
        List<String> refs = new ArrayList<>();
        if (rpc) {
            for (int n = 0; n < 8; n++) {
                if (status.has("switch:" + n)) refs.add("switch:" + n);
                if (status.has("light:" + n)) refs.add("light:" + n);
            }
        } else {
            JSONArray lights = status.optJSONArray("lights"), relays = status.optJSONArray("relays");
            for (int n = 0; lights != null && n < lights.length(); n++) refs.add("light/" + n);
            for (int n = 0; lights == null && relays != null && n < relays.length(); n++) refs.add("relay/" + n);
        }
        JSONObject sys = config.optJSONObject("sys"), device = sys == null ? null : sys.optJSONObject("device");
        String name = text(rpc ? device : config, "name");
        for (String ref : refs) {
            String own = rpc ? text(config.optJSONObject(ref), "name") : "";
            String base = name.isEmpty() ? "Shelly " + model : name;
            Found f = shellyPart(uid, host, HomeStore.clean(!own.isEmpty() ? own : refs.size() > 1 ? base + " " + (refs.indexOf(ref) + 1) : base),
                    ref, ref.startsWith("light") ? HomeStore.LIGHT : HomeStore.OUTLET);
            f.dim = ref.startsWith("light");
            out.add(f);
        }
        if (out.isEmpty()) throw new IOException("nothing to switch");
        return out;
    }

    private static Found shellyPart(String uid, String host, String name, String ref, String show) {
        Found f = new Found();
        f.brand = SHELLY;
        f.uid = uid;
        f.host = host;
        f.name = name;
        f.ref = ref;
        f.show = show;
        return f;
    }

    /** A string that's really there: org.json reads a JSON null as "null". */
    private static String text(JSONObject o, String key) {
        return o == null || o.isNull(key) ? "" : o.optString(key);
    }

    static String shellyRead(String ref) {
        int colon = ref.indexOf(':');
        return colon < 0 ? "/" + ref : "/rpc/" + (ref.startsWith("light") ? "Light" : "Switch") + ".GetStatus?id=" + ref.substring(colon + 1);
    }

    static String shellyWrite(String ref, boolean on, int level) {
        int colon = ref.indexOf(':');
        String bright = on && level > 0 && ref.startsWith("light") ? "&brightness=" + level : "";
        return colon < 0 ? "/" + ref + "?turn=" + (on ? "on" : "off") + bright
                : "/rpc/" + (ref.startsWith("light") ? "Light" : "Switch") + ".Set?id=" + ref.substring(colon + 1) + "&on=" + on + bright;
    }

    private static String shelly(HomeStore.Accessory a, String path) throws IOException {
        return ok(Lan.http(a.host, Lan.HTTP, null, "GET", path, null, Lan.SMALL), PASSWORD).body;
    }

    static State shellyState(JSONObject s, String ref) {
        int b = s.optInt("brightness");
        return new State(s.optBoolean(ref.indexOf(':') < 0 ? "ison" : "output"), ref.startsWith("light") && b > 0 ? b : -1);
    }

    // MARK: - Philips Hue (HTTPS with the bridge's own certificate; its v2 API)

    static Found hueFound(String host, int port) throws IOException {
        JSONObject c = json(ok(Lan.http(host, port, "", "GET", "/api/config", null, Lan.SMALL), SIGN_IN).body);
        if (c.optString("bridgeid").isEmpty()) throw new IOException("not a Hue Bridge");
        Found f = new Found();
        f.brand = HUE;
        f.uid = c.optString("bridgeid").toLowerCase(Locale.ROOT);
        f.host = host;
        f.port = port;
        f.name = HomeStore.clean(c.optString("name", "Hue Bridge"));
        f.hub = f.secure = true;
        return f;
    }

    /** Asks the bridge for a key. Null: its button hasn't been pressed yet, ask again. */
    static HomeStore.Hub huePair(Found f) throws IOException {
        Lan.Reply r = ok(Lan.http(f.host, f.port, "", "POST", "/api", "{\"devicetype\":\"welly#tv\",\"generateclientkey\":true}", Lan.SMALL), SIGN_IN);
        String key = hueKey(r.body);
        if (key == null) return null;
        HomeStore.Hub h = new HomeStore.Hub();
        h.brand = HUE;
        h.uid = f.uid;
        h.host = f.host;
        h.port = f.port;
        h.name = f.name;
        h.key = key;
        h.pin = r.pin;
        return h;
    }

    static String hueKey(String body) throws IOException {
        JSONObject first = array(body).optJSONObject(0);
        JSONObject yes = first == null ? null : first.optJSONObject("success"), no = first == null ? null : first.optJSONObject("error");
        if (yes != null && yes.optString("username").matches("[A-Za-z0-9-]{8,128}")) return yes.optString("username");
        if (no != null && no.optInt("type") == 101) return null;
        throw new IOException("the bridge refused");
    }

    private static JSONArray hue(HomeStore.Hub h, String what) throws IOException {
        JSONArray data = json(ok(Lan.http(h.host, h.port, h.pin, "GET", "/clip/v2/resource/" + what, null, Lan.LARGE,
                "hue-application-key", h.key), SIGN_IN).body).optJSONArray("data");
        return data == null ? new JSONArray() : data;
    }

    private static List<Listed> hueList(HomeStore.Hub h, boolean rooms) throws IOException {
        return hueLights(hue(h, "light"), rooms ? hue(h, "room") : new JSONArray(), hue(h, "zigbee_connectivity"), h);
    }

    static List<Listed> hueLights(JSONArray lights, JSONArray rooms, JSONArray links, HomeStore.Hub h) {
        Map<String, String> room = new HashMap<>();   // device → its room's name
        for (int i = 0; i < rooms.length(); i++) {
            JSONObject r = rooms.optJSONObject(i), meta = r == null ? null : r.optJSONObject("metadata");
            JSONArray in = r == null ? null : r.optJSONArray("children");
            for (int n = 0; meta != null && in != null && n < in.length(); n++) room.put(in.optJSONObject(n).optString("rid"), meta.optString("name"));
        }
        List<String> away = new ArrayList<>();
        for (int i = 0; i < links.length(); i++) {
            JSONObject l = links.optJSONObject(i), owner = l == null ? null : l.optJSONObject("owner");
            if (owner != null && !l.optString("status", "connected").equals("connected")) away.add(owner.optString("rid"));
        }
        List<Listed> out = new ArrayList<>();
        for (int i = 0; i < lights.length(); i++) {
            JSONObject l = lights.optJSONObject(i), meta = l == null ? null : l.optJSONObject("metadata"), on = l == null ? null : l.optJSONObject("on");
            if (meta == null || on == null) continue;
            JSONObject owner = l.optJSONObject("owner"), dimming = l.optJSONObject("dimming");
            String device = owner == null ? "" : owner.optString("rid");
            Found f = new Found();
            f.brand = HUE;
            f.uid = h.uid;
            f.host = h.host;
            f.name = HomeStore.clean(meta.optString("name", "Hue"));
            f.ref = l.optString("id");
            f.dim = dimming != null;
            f.show = meta.optString("archetype").equals("plug") ? HomeStore.OUTLET : HomeStore.LIGHT;
            f.room = room.containsKey(device) ? HomeStore.clean(room.get(device)) : "";
            State s = new State(on.optBoolean("on"), dimming == null ? -1 : percent(dimming.optDouble("brightness", 1), 100));
            s.reachable = !away.contains(device);
            out.add(new Listed(f, s));
        }
        return out;
    }

    private static void hueWrite(HomeStore.Hub h, String ref, boolean on, int level) throws IOException {
        if (h == null || !ref.matches("[A-Za-z0-9-]{1,64}")) throw new Refused(SIGN_IN);
        String body = "{\"on\":{\"on\":" + on + "}" + (on && level > 0 ? ",\"dimming\":{\"brightness\":" + level + "}" : "") + "}";
        ok(Lan.http(h.host, h.port, h.pin, "PUT", "/clip/v2/resource/light/" + ref, body, Lan.SMALL, "hue-application-key", h.key), SIGN_IN);
    }

    // MARK: - Home Assistant (its REST API, signed in to on the phone: HaSignIn)

    /** The access keys Home Assistant lends for half an hour, by hub: never written down. */
    private static final Map<String, String[]> LENT = new HashMap<>();

    static Found haFound(String host, int port) throws IOException {
        IOException last = null;
        for (String pin : new String[] {null, ""}) {   // plain HTTP, as it comes; HTTPS where someone turned it on
            try {
                JSONObject m = json(ok(Lan.http(host, port, pin, "GET", "/manifest.json", null, Lan.SMALL), SIGN_IN).body);
                if (!m.optString("name").contains("Home Assistant")) throw new IOException("not Home Assistant");
                Found f = new Found();
                f.brand = HA;
                f.uid = host + ":" + port;
                f.host = host;
                f.port = port;
                f.name = "Home Assistant";
                f.hub = true;
                f.secure = pin != null;
                return f;
            } catch (IOException e) {
                last = e;
            }
        }
        throw last;
    }

    private static String pin(HomeStore.Hub h) {
        return h.pin.isEmpty() ? null : h.pin;
    }

    static String form(String... pairs) {
        StringBuilder b = new StringBuilder();
        try {
            for (int i = 0; i + 1 < pairs.length; i += 2) {
                if (b.length() > 0) b.append('&');
                b.append(pairs[i]).append('=').append(URLEncoder.encode(pairs[i + 1], "UTF-8"));
            }
        } catch (java.io.UnsupportedEncodingException e) {
            throw new AssertionError(e);
        }
        return b.toString();
    }

    /** The code the phone brought back, for a key that lasts. The hub is ready to keep. */
    static HomeStore.Hub haPair(Found f, String client, String code, String verifier) throws IOException {
        Lan.Reply r = Lan.http(f.host, f.port, f.secure ? "" : null, "POST", "/auth/token", form("grant_type", "authorization_code", "code", code,
                "client_id", client, "code_verifier", verifier), Lan.SMALL, "Content-Type", "application/x-www-form-urlencoded");
        JSONObject o = json(ok(r, SIGN_IN).body);
        HomeStore.Hub h = new HomeStore.Hub();
        h.brand = HA;
        h.uid = f.uid;
        h.host = f.host;
        h.port = f.port;
        h.name = f.name;
        h.key = o.optString("refresh_token");
        h.pin = r.pin;
        h.client = client;
        if (h.key.isEmpty()) throw new IOException("no key");
        return h;
    }

    private static synchronized String haKey(HomeStore.Hub h) throws IOException {
        String[] lent = LENT.get(h.key);
        long now = System.nanoTime() / 1_000_000_000L;
        if (lent != null && now < Long.parseLong(lent[1])) return lent[0];
        Lan.Reply r = Lan.http(h.host, h.port, pin(h), "POST", "/auth/token", form("grant_type", "refresh_token", "refresh_token", h.key,
                "client_id", h.client), Lan.SMALL, "Content-Type", "application/x-www-form-urlencoded");
        if (r.code == 400) throw new Refused(SIGN_IN);   // signed out there, or unused for 90 days
        JSONObject o = json(ok(r, SIGN_IN).body);
        String key = o.optString("access_token");
        if (key.isEmpty()) throw new IOException("no key");
        LENT.put(h.key, new String[] {key, String.valueOf(now + Math.max(60, o.optInt("expires_in", 1800) - 60))});
        return key;
    }

    private static String ha(HomeStore.Hub h, String method, String path, String body, int max) throws IOException {
        if (h == null) throw new Refused(SIGN_IN);
        Lan.Reply r = Lan.http(h.host, h.port, pin(h), method, path, body, max, "Authorization", "Bearer " + haKey(h));
        if (r.code == 401) synchronized (HomeDrivers.class) {
            LENT.remove(h.key);
        }
        return ok(r, SIGN_IN).body;
    }

    private static List<Listed> haList(HomeStore.Hub h, boolean rooms) throws IOException {
        JSONObject areas = new JSONObject();
        if (rooms) try {
            // Which room each is in: only a template knows, and only an administrator may ask one.
            areas = json(ha(h, "POST", "/api/template", new JSONObject().put("template", "{% set ns = namespace(o={}) %}"
                    + "{% for s in states if s.domain in ['light','switch'] %}{% set a = area_name(s.entity_id) %}"
                    + "{% if a %}{% set ns.o = dict(ns.o, **{s.entity_id: a}) %}{% endif %}{% endfor %}{{ ns.o | to_json }}").toString(), Lan.LARGE));
        } catch (IOException | JSONException e) {
            AppLog.w("Home Assistant's rooms: " + e.getMessage());
        }
        return haEntities(array(ha(h, "GET", "/api/states", null, Lan.LARGE)), areas, h);
    }

    static List<Listed> haEntities(JSONArray states, JSONObject areas, HomeStore.Hub h) {
        List<Listed> out = new ArrayList<>();
        for (int i = 0; i < states.length(); i++) {
            JSONObject e = states.optJSONObject(i);
            String id = e == null ? "" : e.optString("entity_id");
            if (!id.matches("(light|switch)\\.[a-z0-9_]+")) continue;
            JSONObject at = e.optJSONObject("attributes");
            if (at == null) at = new JSONObject();
            boolean light = id.startsWith("light.");
            Found f = new Found();
            f.brand = HA;
            f.uid = h.uid;
            f.host = h.host;
            f.ref = id;
            f.name = HomeStore.clean(at.optString("friendly_name", id.substring(id.indexOf('.') + 1).replace('_', ' ')));
            f.show = light ? HomeStore.LIGHT : HomeStore.OUTLET;
            String modes = String.valueOf(at.opt("supported_color_modes"));
            f.dim = light && modes.contains("\"") && !modes.replaceAll("\\s", "").equals("[\"onoff\"]");
            f.room = HomeStore.clean(areas.optString(id));
            int b = at.isNull("brightness") ? 0 : at.optInt("brightness");
            State s = new State(e.optString("state").equals("on"), f.dim && b > 0 ? percent(b, 255) : -1);
            s.reachable = !e.optString("state").equals("unavailable");
            out.add(new Listed(f, s));
        }
        return out;
    }

    private static void haWrite(HomeStore.Hub h, String entity, boolean on, int level) throws IOException {
        if (!entity.matches("(light|switch)\\.[a-z0-9_]+")) throw new IOException("not a light or a switch");
        try {
            JSONObject body = new JSONObject().put("entity_id", entity);
            if (on && level > 0 && entity.startsWith("light.")) body.put("brightness_pct", level);
            ha(h, "POST", "/api/services/" + entity.substring(0, entity.indexOf('.')) + (on ? "/turn_on" : "/turn_off"), body.toString(), Lan.LARGE);
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    /** Forgetting it here signs Welly out there too (best effort: it may be off). */
    static void haForget(HomeStore.Hub h) {
        try {
            Lan.http(h.host, h.port, pin(h), "POST", "/auth/revoke", form("token", h.key), Lan.SMALL, "Content-Type", "application/x-www-form-urlencoded");
        } catch (IOException e) {
            AppLog.w("Home Assistant: not signed out: " + e.getMessage());
        }
    }
}
