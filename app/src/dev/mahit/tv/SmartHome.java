package dev.mahit.tv;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The home's lights and plugs, for everything that shows or switches them: the Home tab, Welly, Claude's tools, the
 * phone remote and Settings. They're the ones added on the TV (HomeStore, HomeBridge); a build that packs its own
 * floor plan (personal/assets/house.json, never in a release) has that plan's fixtures instead, bound by `kasa=`.
 * Either way a fixture's id is "room.device". Network work is off the UI thread; callbacks arrive on the main thread.
 */
final class SmartHome {
    private SmartHome() {}

    /**
     * One light or plug: its fixture id ("living.bulb", "r1.d3"), the device's address and kind, and what we last knew.
     * host starts as the configured address and follows the device when the router moves it.
     */
    static final class Device {
        final String fixture, configured, kind;   // kind: "bulb" or "plug"
        volatile String host, mac = "";           // mac: "001122334455" once the device has answered here
        volatile boolean on, known, reachable = true;
        volatile String problem = "";       // "" or why it can't be reached ("needs KLAP", "no answer")
        volatile int level = -1;            // brightness 1–100, or -1
        volatile boolean dims, light = true;   // light: shown and spoken of as one (a plug with a lamp in it can be)

        Device(String fixture, String host, String kind) {
            this.fixture = fixture;
            this.host = this.configured = host;
            this.kind = kind;
        }
    }

    interface Callback {
        /** The device's state after the call (on the main thread); ok = the device answered. */
        void done(Device d, boolean ok);
    }

    interface Bridge {
        List<Device> devices();
        Device device(String fixture);       // null when the fixture has no device
        void set(Device d, boolean on, Callback cb);
        void refresh(Callback cb);           // reads every device's state
        default void level(Device d, int level, Callback cb) {   // 1–100, or 0: off
            set(d, level > 0, cb);
        }
    }

    private static Bridge bridge;

    /** The bridge for this TV's config (one per process). */
    static synchronized Bridge get(Context c) {
        if (bridge == null) bridge = make(c.getApplicationContext());
        return bridge;
    }

    private static Bridge make(Context c) {
        return plan(c) ? new KasaClient(Config.KASA, c.getSharedPreferences("kasa", Context.MODE_PRIVATE)) : new HomeBridge(c, store(c));
    }

    private static HomeStore store;

    static synchronized HomeStore store(Context c) {
        if (store == null) store = new HomeStore(new java.io.File(c.getApplicationContext().getFilesDir(), "home.json"));
        return store;
    }

    // MARK: - Names

    private static JSONObject plan;
    private static boolean planRead;

    /** The room with this name, made if there's none. */
    static String addRoom(Context c, String name) {
        String n = HomeStore.clean(name);
        return store(c).room(n, n.equalsIgnoreCase("Living Room") || n.equalsIgnoreCase(Ui.tr("Living Room")));
    }

    /** This build packs a floor plan (HouseView). */
    static boolean plan(Context c) {
        return house(c) != null;
    }

    private static synchronized JSONObject house(Context c) {
        if (planRead) return plan;
        planRead = true;
        try (InputStream in = c.getAssets().open("house.json")) {
            plan = new JSONObject(new String(WellyTools.readAll(in), StandardCharsets.UTF_8));
        } catch (FileNotFoundException none) {
            plan = null;   // most builds
        } catch (IOException | JSONException e) {
            AppLog.w("house.json: " + e.getMessage());
        }
        return plan;
    }

    /** {its room, its own name} in the TV's language; the room is "" when it has none. */
    static String[] name(Context c, String fixture) {
        int dot = fixture.indexOf('.');
        String room = dot < 0 ? "" : fixture.substring(0, dot), id = fixture.substring(dot + 1);
        JSONObject h = house(c);
        if (h == null) {
            HomeStore.Accessory a = store(c).accessory(id);
            return new String[] {store(c).roomName(a == null ? room : a.room), a == null ? id : a.name};
        }
        String own = id;
        JSONArray f = h.optJSONArray("fixtures");
        for (int i = 0; f != null && i < f.length(); i++) {
            JSONObject o = f.optJSONObject(i);
            if (o != null && o.optString("id").equals(fixture)) own = HouseView.name(o.optString("name", "Lightbulb"));
        }
        String name = rooms(c).get(room);
        return new String[] {name == null ? "" : name, own};
    }

    /** The rooms with something in them: id, then name, in the home's order. */
    static Map<String, String> rooms(Context c) {
        Map<String, String> out = new LinkedHashMap<>();
        Set<String> used = new HashSet<>();
        for (Device d : get(c).devices()) used.add(d.fixture.split("\\.", 2)[0]);
        JSONObject h = house(c);
        if (h == null) {
            for (HomeStore.Room r : store(c).rooms()) if (used.contains(r.id)) out.put(r.id, r.name);
            return out;
        }
        JSONArray r = h.optJSONArray("rooms");
        for (int i = 0; r != null && i < r.length(); i++) {
            JSONObject o = r.optJSONObject(i);
            if (o != null && used.contains(o.optString("id"))) out.put(o.optString("id"), HouseView.name(o.optString("name")));
        }
        return out;
    }

    /** Every room of the floor plan, id then name (empty without one): where a printer can go. */
    static Map<String, String> planRooms(Context c) {
        Map<String, String> out = new LinkedHashMap<>();
        JSONObject h = house(c);
        JSONArray r = h == null ? null : h.optJSONArray("rooms");
        for (int i = 0; r != null && i < r.length(); i++) {
            JSONObject o = r.optJSONObject(i);
            if (o != null) out.put(o.optString("id"), HouseView.name(o.optString("name")));
        }
        return out;
    }

    /** The id of the room someone means ("living", "the kitchen", its name in the TV's language), or null. */
    static String room(Context c, String said) {
        String s = said.trim().toLowerCase(Locale.ROOT).replaceFirst("^(the|my) ", "");
        Map<String, String> rooms = rooms(c);
        if (rooms.containsKey(s)) return s;
        if (plan(c) && s.equals("bedroom")) return "mine";
        for (Map.Entry<String, String> r : rooms.entrySet()) if (r.getValue().equalsIgnoreCase(s)) return r.getKey();
        for (Map.Entry<String, String> r : rooms.entrySet()) {   // "kitchen" for "Kitchen & Dining", "living" for "Living Room"
            if (s.length() > 2 && r.getValue().toLowerCase(Locale.ROOT).startsWith(s)) return r.getKey();
        }
        return null;
    }

    /**
     * What "the lamp in the kitchen" names. Only what's shown as a light, unless it's called by its own name: "all the
     * lights off" must never turn off the fridge's plug.
     */
    static List<Device> named(Context c, String room, String fixture) {
        boolean all = room.trim().isEmpty() || room.equalsIgnoreCase("all");
        String id = all ? null : room(c, room), kind = fixture.trim().toLowerCase(Locale.ROOT), said = room.trim().toLowerCase(Locale.ROOT);
        List<Device> out = new ArrayList<>();
        for (Device d : get(c).devices()) {
            String[] f = d.fixture.split("\\.", 2);
            String name = name(c, d.fixture)[1].toLowerCase(Locale.ROOT);
            boolean called = !kind.isEmpty() && (plan(c) ? f[1].startsWith(kind) : name.contains(kind));
            if (id == null && !all) {
                if (said.length() > 2 && name.contains(said)) out.add(d);   // not a room: "turn off the reading lamp"
            } else if ((all || f[0].equals(id)) && (kind.isEmpty() ? d.light : called)) out.add(d);
        }
        return out;
    }

    /** A Device's problem, for the screen. */
    static String says(String problem) {
        return problem.equals(KasaClient.NEEDS_KLAP) || problem.equals(KasaClient.NOT_HERE) ? KasaClient.says(problem) : HomeDrivers.says(problem);
    }
}
