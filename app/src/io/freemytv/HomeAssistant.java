package io.freemytv;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Your own Home Assistant on mahitTV: its entities as Control Center cards, Welly's `home` tool (lights, switches, the
 * AC's temperature and mode; Matter devices too, through Home Assistant's Matter integration) and the doorbell's camera
 * snapshot (Doorbell). The address and the entities come with the build (config.properties: home_assistant_url,
 * _entities); the token never does, since any app on the TV can read an installed APK: `tools/send_key.py <IP>
 * home_assistant_token` sends it over adb into the app's private files (Secrets). Nothing runs until both are there:
 * then Control Center reads the entities' states when it opens and OK calls the entity's service. The only host is the
 * server you name. Locks, alarms, covers outside SAFE_COVERS (garage doors and gates, and those without a class), and
 * every other domain outside DOMAINS, are never offered: anyone in the room can press a TV remote (or talk to Welly).
 */
final class HomeAssistant {
    private HomeAssistant() {}

    /** What a tile can be, and what OK does with it (see service()). */
    static final List<String> DOMAINS = Collections.unmodifiableList(Arrays.asList(
            "light", "switch", "fan", "input_boolean", "cover", "scene", "script", "automation", "button", "input_button",
            "climate"));
    /** At most this many tiles: the drawer's row stays readable next to the inputs and shortcuts. */
    static final int MAX = 8;
    /** While the drawer is open, the states are read again this often. */
    static final long REFRESH_MS = 30_000;

    /**
     * The only covers offered, by Home Assistant's device class: what shades a window. Garage doors, gates and doors open a
     * way into the house, like locks, and many template and MQTT garage doors have no class: those are left out.
     */
    static final List<String> SAFE_COVERS = Collections.unmodifiableList(
            Arrays.asList("awning", "blind", "curtain", "shade", "shutter"));

    private static final String SERVER = trimSlash(Config.HA_URL.trim());

    /** One entity from home_assistant_entities. Its name and state change as the server answers. */
    static final class Control {
        final String entity, domain;
        volatile String name;
        volatile String state = "";   // as Home Assistant says it ("on", "off", "open", "unavailable"…); "" = not read
        volatile String deviceClass;   // a cover's, once read ("" when it has none); null = not read yet
        volatile double now = Double.NaN, target = Double.NaN;   // climate: the room's temperature and the one set

        Control(String entity) {
            this.entity = entity;
            this.domain = entity.substring(0, entity.indexOf('.'));
            this.name = fallbackName(entity);
        }

        /** Lit tile: a light, switch or fan that is on, a cover that is open. Scenes, scripts and buttons stay lit. */
        boolean on() {
            if (state.equals("unavailable") || state.equals("unknown")) return false;
            switch (domain) {
                case "light": case "switch": case "fan": case "input_boolean": case "automation":
                    return state.equals("on");
                case "cover":
                    return state.equals("open") || state.equals("opening");
                case "climate":
                    return !state.isEmpty() && !state.equals("off");
                default:
                    return true;
            }
        }

        /** Something that is on or off (TalkBack says which); scenes, scripts and buttons are only pressed. */
        boolean hasOnOff() {
            return !domain.equals("scene") && !domain.equals("script") && !domain.equals("button")
                    && !domain.equals("input_button");
        }

        boolean unavailable() {
            return state.equals("unavailable");
        }

        /** A tile can be shown: a cover only once its class is read, and only one of SAFE_COVERS. */
        boolean offered() {
            if (!domain.equals("cover")) return true;
            String dc = deviceClass;
            return dc != null && SAFE_COVERS.contains(dc);
        }
    }

    private static final List<Control> CONTROLS = parse(Config.HA_ENTITIES);
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "home-assistant");
        t.setDaemon(true);
        return t;
    });
    /** The main thread's handler, made at first use (so the pure parts load in tools/HomeAssistantTest). */
    private static final class Main {
        static final Handler H = new Handler(Looper.getMainLooper());
    }
    private static volatile boolean names, fetching;
    /** Whether the token file was there at the last look (hasToken, token()): what the UI thread goes by. */
    private static volatile boolean tokenThere;
    private static volatile long readAt;

    /** Built with an address and entities (Config.HOME_ASSISTANT): only then is there a Home Settings row. */
    static boolean offered() {
        return Config.HOME_ASSISTANT && !SERVER.isEmpty();
    }

    /** At least one entity it can show, out of home_assistant_entities. */
    static boolean hasEntities() {
        return !CONTROLS.isEmpty();
    }

    /** Built with a server and entities, and its token came from a computer: without them, nothing here runs. */
    static boolean configured(Context c) {
        return offered() && hasEntities() && hasToken(c);
    }

    /** Built with a server and given its token: in mahitTV that's the opt-in. Reads the token file: not for the UI thread. */
    static boolean on(Context c) {
        return configured(c);
    }

    /** on(), with the token as last seen: no file read, for the UI thread. A token taken away shows at the next read. */
    private static boolean onNow() {
        return offered() && hasEntities() && tokenThere;
    }

    static List<Control> controls() {
        return CONTROLS;
    }

    /** The drawer's tiles, one per entity, with the names last read from the server. Off the UI thread (it reads files). */
    static List<HomeApps.Item> items(Context c) {
        return on(c) ? tiles(c) : new ArrayList<>();
    }

    /** items(), with the token as last seen: for the UI thread, once items() or a read has run. */
    static List<HomeApps.Item> itemsNow(Context c) {
        return onNow() ? tiles(c) : new ArrayList<>();
    }

    private static List<HomeApps.Item> tiles(Context c) {
        List<HomeApps.Item> out = new ArrayList<>();
        loadNames(c);
        for (Control ctl : CONTROLS) {
            if (ctl.offered()) out.add(HomeApps.homeAssistant(ctl, symbol(ctl.domain), detail(ctl)));
        }
        return out;
    }

    /** The symbol for a tile (app/assets/symbols). */
    static String symbol(String domain) {
        switch (domain) {
            case "light": return "lightbulb";
            case "switch": case "input_boolean": return "toggle";
            case "fan": return "fan";
            case "cover": return "blinds";
            case "scene": return "sparkles";
            case "script": return "play";
            case "automation": return "bolt";
            case "climate": return "snowflake";
            default: return "smart_button";
        }
    }

    /** A card's line under its name: the AC's "21° · set to 22°", else On or Off; null before the server answered. */
    static String detail(Control ctl) {
        if (ctl.state.isEmpty()) return null;
        if (ctl.unavailable()) return Ui.tr("Unavailable");
        if (ctl.domain.equals("climate") && !Double.isNaN(ctl.now)) {
            String room = degrees(ctl.now);
            return Double.isNaN(ctl.target) || !ctl.on() ? room : Ui.trf("{now} · set to {target}", "now", room, "target", degrees(ctl.target));
        }
        if (!ctl.hasOnOff()) return null;
        return ctl.on() ? Ui.tr("On") : Ui.tr("Off");
    }

    /** 21.5 → "21.5°", 22.0 → "22°". */
    static String degrees(double t) {
        return (t == Math.rint(t) ? String.valueOf((long) t) : String.valueOf(Math.round(t * 10) / 10.0)) + "°";
    }

    // MARK: - Reading the states

    /**
     * Reads every entity's state and name (and a cover's class), off the main thread; `done` runs on the main thread
     * when they're in, and then items() may have changed (a cover shows once its class is known, or goes).
     */
    static void refresh(Context c, Runnable done) {
        if (!onNow() || fetching) return;
        fetching = true;
        final Context app = c.getApplicationContext();
        IO.execute(() -> {
            boolean changed = false;
            try {
                String token = token(app);
                for (Control ctl : CONTROLS) changed |= read(ctl, token);
                readAt = System.currentTimeMillis();
            } catch (IOException e) {
                AppLog.w("home assistant: " + e.getMessage());
                for (Control ctl : CONTROLS) {
                    changed |= !ctl.state.isEmpty();
                    ctl.state = "";   // shown dimmed, as not read, until the server answers again
                }
            } finally {
                fetching = false;
            }
            if (changed) saveNames(app);
            if (done != null) Main.H.post(done);
        });
    }

    /** True if the name, the state or the class changed. A missing entity reads as unavailable; any other error stops the round. */
    private static boolean read(Control ctl, String token) throws IOException {
        String before = ctl.name + "\n" + ctl.state + "\n" + ctl.deviceClass;
        try {
            JSONObject o = new JSONObject(request(token, "GET", "/api/states/" + ctl.entity, null));
            ctl.state = o.optString("state", "");
            JSONObject attributes = o.optJSONObject("attributes");
            String name = attributes == null ? "" : attributes.optString("friendly_name", "").trim();
            if (!name.isEmpty()) ctl.name = name;
            if (ctl.domain.equals("climate") && attributes != null) {
                ctl.now = attributes.optDouble("current_temperature", Double.NaN);
                ctl.target = attributes.optDouble("temperature", Double.NaN);
            }
            if (ctl.domain.equals("cover")) {
                String dc = attributes == null ? "" : attributes.optString("device_class", "").trim().toLowerCase(Locale.ROOT);
                if (!SAFE_COVERS.contains(dc) && !dc.equals(ctl.deviceClass)) {
                    AppLog.w("home assistant: " + ctl.entity + " left out (" + (dc.isEmpty() ? "a cover without a class" : "a " + dc) + ")");
                }
                ctl.deviceClass = dc;
            }
        } catch (NotFound e) {
            ctl.state = "unavailable";
        } catch (org.json.JSONException e) {
            throw new IOException("unexpected answer for " + ctl.entity);
        }
        return !before.equals(ctl.name + "\n" + ctl.state + "\n" + ctl.deviceClass);
    }

    /** When the states were last read (0: never, or the server didn't answer). */
    static long readAt() {
        return readAt;
    }

    // MARK: - OK on a tile

    interface Result {
        void done(boolean ok);
    }

    /**
     * Calls the tile's service: a light, switch, fan or cover toggles, a scene or script turns on, an automation runs,
     * a button is pressed. The tile shows its new state at once; it is read again a moment later, and put back if the
     * call failed. `result` runs on the main thread.
     */
    static void activate(Context c, Control ctl, Result result) {
        if (!onNow() || ctl.unavailable() || !ctl.offered()) {
            if (result != null) result.done(false);
            return;
        }
        final Context app = c.getApplicationContext();
        final String before = ctl.state;
        if (toggles(ctl.domain)) ctl.state = flipped(ctl);
        IO.execute(() -> {
            boolean ok;
            String token = "";
            try {
                token = token(app);
                request(token, "POST", "/api/services/" + service(ctl), "{\"entity_id\":" + JSONObject.quote(ctl.entity) + "}");
                ok = true;
            } catch (IOException e) {
                AppLog.w("home assistant: " + ctl.entity + ": " + e.getMessage());
                ctl.state = before;
                ok = false;
            }
            final boolean worked = ok;
            Main.H.post(() -> {
                if (result != null) result.done(worked);
            });
            if (ok) {
                // Home Assistant answers before the device has changed: read it once it has.
                try {
                    Thread.sleep(1200);
                    read(ctl, token);
                } catch (InterruptedException | IOException ignored) {
                }
                if (result != null) Main.H.post(() -> result.done(true));
            }
        });
    }

    private static boolean toggles(String domain) {
        return domain.equals("light") || domain.equals("switch") || domain.equals("fan")
                || domain.equals("input_boolean") || domain.equals("cover") || domain.equals("climate");
    }

    private static String flipped(Control ctl) {
        if (ctl.domain.equals("cover")) return ctl.on() ? "closed" : "open";
        if (ctl.domain.equals("climate")) return ctl.on() ? "off" : "auto";
        return ctl.on() ? "off" : "on";
    }

    /** Domain/service for OK, as /api/services takes it. The AC turns off, or back on in the mode it had. */
    static String service(Control ctl) {
        if (ctl.domain.equals("climate")) return ctl.on() ? "climate/turn_off" : "climate/turn_on";
        return service(ctl.domain);
    }

    static String service(String domain) {
        switch (domain) {
            case "light": case "switch": case "fan": case "input_boolean": case "cover":
                return "homeassistant/toggle";
            case "scene": return "scene/turn_on";
            case "script": return "script/turn_on";
            case "automation": return "automation/trigger";
            default: return domain + "/press";   // button, input_button
        }
    }

    // MARK: - Welly's `home` tool (and Claude's, through ToolServer). Off the UI thread: it waits for the server.

    /** The entity a spoken name means: its name or id, whole, then by whole words ("the AC" finds "Bedroom AC", not "Backyard"). */
    static Control find(String said, List<Control> in) {
        String want = words(said).replaceFirst("^the ", "");
        if (want.isEmpty()) return null;
        for (Control ctl : in) {
            if (words(ctl.name).equals(want) || words(ctl.entity).equals(want)) return ctl;
        }
        for (Control ctl : in) {
            if ((" " + words(ctl.name) + " ").contains(" " + want + " ") || (" " + words(ctl.entity) + " ").contains(" " + want + " ")) return ctl;
        }
        return null;
    }

    /** "Living-Room_Lamp" → "living room lamp". */
    private static String words(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    /** warmer/cooler by `by` (1 when 0) from what's set (else the room), or `value` itself; NaN when there's nothing to go by. */
    static double nextTemperature(String action, double target, double room, double value) {
        if (action.equals("temperature")) return value;
        double base = Double.isNaN(target) ? room : target;
        return base + (action.equals("warmer") ? 1 : -1) * (value > 0 ? value : 1);
    }

    /**
     * list, or one of on, off, toggle, warmer, cooler, temperature (to `value`) and mode (heat, cool, auto, heat_cool,
     * dry, fan_only, off) for the entity `name` (the first AC when it's an AC action without a name). JSON for the model.
     */
    static JSONObject command(Context c, String action, String name, double value, String mode) throws IOException, org.json.JSONException {
        if (!offered() || !hasEntities()) throw new IOException("no Home Assistant on this TV (home_assistant_url and _entities in config.properties)");
        String token = token(c);
        for (Control ctl : CONTROLS) read(ctl, token);
        JSONObject out = new JSONObject();
        if (action.equals("list")) {
            org.json.JSONArray list = new org.json.JSONArray();
            for (Control ctl : CONTROLS) {
                if (!ctl.offered()) continue;
                JSONObject o = new JSONObject().put("name", ctl.name).put("kind", ctl.domain).put("state", ctl.state);
                if (!Double.isNaN(ctl.now)) o.put("room_temperature", ctl.now);
                if (!Double.isNaN(ctl.target)) o.put("set_to", ctl.target);
                list.put(o);
            }
            return out.put("devices", list);
        }
        boolean climate = action.equals("warmer") || action.equals("cooler") || action.equals("temperature") || action.equals("mode");
        Control ctl = name.trim().isEmpty() && climate ? firstClimate() : find(name, CONTROLS);
        if (ctl == null || !ctl.offered()) throw new IOException("no device called " + name + " (list shows them)");
        if (ctl.unavailable()) throw new IOException(ctl.name + " is unavailable in Home Assistant");
        String entity = "{\"entity_id\":" + JSONObject.quote(ctl.entity);
        switch (action) {
            case "on": case "off":
                if (!ctl.hasOnOff()) throw new IOException(ctl.name + " can't be turned " + action + "; toggle runs it");
                request(token, "POST", "/api/services/" + (ctl.domain.equals("cover") ? (action.equals("on") ? "cover/open_cover" : "cover/close_cover")
                        : ctl.domain + "/turn_" + action), entity + "}");
                break;
            case "toggle":
                request(token, "POST", "/api/services/" + service(ctl), entity + "}");
                break;
            case "warmer": case "cooler": case "temperature": {
                if (!ctl.domain.equals("climate")) throw new IOException(ctl.name + " isn't an AC or a thermostat");
                double to = nextTemperature(action, ctl.target, ctl.now, value);
                if (Double.isNaN(to) || to < 5 || to > 95) throw new IOException("no temperature to set");
                request(token, "POST", "/api/services/climate/set_temperature", entity + ",\"temperature\":" + to + "}");
                out.put("set_to", to);
                break;
            }
            case "mode": {
                if (!ctl.domain.equals("climate")) throw new IOException(ctl.name + " isn't an AC or a thermostat");
                String m = mode.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
                if (!Arrays.asList("off", "heat", "cool", "heat_cool", "auto", "dry", "fan_only").contains(m)) throw new IOException("no mode " + mode);
                request(token, "POST", "/api/services/climate/set_hvac_mode", entity + ",\"hvac_mode\":" + JSONObject.quote(m) + "}");
                out.put("mode", m);
                break;
            }
            default:
                throw new IOException("no action " + action);
        }
        return out.put("done", ctl.name);
    }

    private static Control firstClimate() {
        for (Control ctl : CONTROLS) if (ctl.domain.equals("climate")) return ctl;
        return null;
    }

    // MARK: - The doorbell's camera (Doorbell, in :keys)

    /** A camera entity, as a doorbell call names it: only camera.<id>. */
    static boolean camera(String entity) {
        return entity != null && entity.matches("camera\\.[a-z0-9_]{1,64}");
    }

    /** The camera's snapshot now (/api/camera_proxy), at most 4 MB; null without one. Off the UI thread. */
    static byte[] snapshot(Context c, String camera) {
        if (!offered() || !camera(camera)) return null;
        try {
            return requestBytes(token(c), "GET", "/api/camera_proxy/" + camera, null, 4 << 20);
        } catch (IOException e) {
            AppLog.w("home assistant: snapshot: " + e.getMessage());
            return null;
        }
    }

    // MARK: - The token, sent from a computer (tools/send_key.py → Secrets)

    /** A file read: not for the UI thread (onNow keeps what the last look saw). */
    static boolean hasToken(Context c) {
        return tokenThere = !Secrets.get(c, Secrets.HOME_ASSISTANT_TOKEN).isEmpty();
    }

    /** Read at each round, so a token sent (or taken away) while the home screen runs counts at once. Never logged. */
    private static String token(Context c) throws IOException {
        String t = Secrets.get(c, Secrets.HOME_ASSISTANT_TOKEN);
        tokenThere = !t.isEmpty();
        if (t.isEmpty()) throw new IOException("no token: send it with tools/send_key.py <IP> home_assistant_token");
        return t;
    }

    // MARK: - Names, kept so the tiles have them before the server answers

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("home-assistant", Context.MODE_PRIVATE);
    }

    private static void loadNames(Context c) {
        if (names) return;
        names = true;
        SharedPreferences p = prefs(c);
        for (Control ctl : CONTROLS) {
            String name = p.getString("name:" + ctl.entity, "");
            if (!name.isEmpty()) ctl.name = name;
            if (ctl.deviceClass == null) ctl.deviceClass = p.getString("class:" + ctl.entity, null);
        }
    }

    private static void saveNames(Context c) {
        SharedPreferences.Editor e = prefs(c).edit();
        for (Control ctl : CONTROLS) {
            e.putString("name:" + ctl.entity, ctl.name);
            if (ctl.deviceClass != null) e.putString("class:" + ctl.entity, ctl.deviceClass);
        }
        e.apply();
    }

    /** "light.living_room" → "Living room", until the server gives its name. */
    private static String fallbackName(String entity) {
        String id = entity.substring(entity.indexOf('.') + 1).replace('_', ' ').trim();
        return id.isEmpty() ? entity : id.substring(0, 1).toUpperCase(Locale.ROOT) + id.substring(1);
    }

    // MARK: - The settings and the server

    /** home_assistant_entities: comma separated, in order; anything outside DOMAINS (locks, alarms…) is left out. */
    static List<Control> parse(String setting) {
        List<Control> out = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (String raw : setting.split(",")) {
            String entity = raw.trim().toLowerCase(Locale.ROOT);
            int dot = entity.indexOf('.');
            if (dot <= 0 || dot == entity.length() - 1 || seen.contains(entity)) continue;
            if (!entity.matches("[a-z0-9_]+\\.[a-z0-9_]+")) continue;
            if (!DOMAINS.contains(entity.substring(0, dot))) {
                AppLog.w("home assistant: " + entity + " left out (only " + DOMAINS + ")");
                continue;
            }
            if (out.size() == MAX) {
                AppLog.w("home assistant: more than " + MAX + " entities, " + entity + " left out");
                break;
            }
            seen.add(entity);
            out.add(new Control(entity));
        }
        return Collections.unmodifiableList(out);
    }

    private static String trimSlash(String url) {
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        return url;
    }

    private static final class NotFound extends IOException {
        NotFound() {
            super("HTTP 404");
        }
    }

    private static String request(String token, String method, String path, String body) throws IOException {
        return new String(requestBytes(token, method, path, body, 1 << 20), StandardCharsets.UTF_8);
    }

    private static byte[] requestBytes(String token, String method, String path, String body, int max) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(SERVER + path).openConnection();
        // A redirect would carry the token to wherever it points, and past lan_server's check: none is followed.
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(3000);
        c.setReadTimeout(5000);
        c.setRequestMethod(method);
        c.setRequestProperty("Authorization", "Bearer " + token);
        c.setRequestProperty("User-Agent", "FreeMyTV");
        try {
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                try (OutputStream out = c.getOutputStream()) {
                    out.write(body.getBytes(StandardCharsets.UTF_8));
                }
            }
            int code = c.getResponseCode();
            if (code == 404) throw new NotFound();
            if (code == 401) throw new IOException("the token was refused (HTTP 401)");
            if (code >= 300 && code < 400) throw new IOException("HTTP " + code + ": redirects aren't followed");
            if (code != 200 && code != 201) throw new IOException("HTTP " + code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    out.write(buffer, 0, n);
                    if (out.size() > max) throw new IOException("answer too long");
                }
                return out.toByteArray();
            }
        } finally {
            c.disconnect();
        }
    }
}
