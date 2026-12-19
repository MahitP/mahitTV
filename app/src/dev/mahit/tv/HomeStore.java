package dev.mahit.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * The person's home, made on the TV (docs/notes/PUBLIC-PLAN.md): its rooms, its accessories and the hubs they hang on
 * (a Hue Bridge, Home Assistant), in home.json in the app's private files. A hub's key is in there too: backups are
 * off, it's never logged, and no tool returns it. Every change is written at once, to a new file that then replaces
 * the old one, so a power cut leaves the last good home. All methods are safe from any thread.
 */
final class HomeStore {
    /** What an accessory is to the person: a lamp on a smart plug can be shown as a light. */
    static final String LIGHT = "light", OUTLET = "outlet", PRINTER = "printer";   // a printer is only read, never switched
    private static final int VERSION = 1, MAX_NAME = 40;

    static final class Room {
        final String id;
        final String name;

        Room(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    /** A bridge that answers for its accessories. key: its password for us; pin: its certificate's SHA-256. */
    static final class Hub {
        String id = "", brand = "", uid = "", host = "", name = "", key = "", pin = "", client = "";
        int port;
    }

    /** One thing that turns on and off. uid: the device's own id (a MAC); ref: which part of it, or its id in the hub. */
    static final class Accessory {
        String id = "", room = "", name = "", brand = "", uid = "", host = "", ref = "", show = LIGHT, hub = "";
        boolean dim;

        /** The id the rest of Welly uses: "r1.d3", as the floor plan's "living.bulb"; "other.d3" without a room. */
        String fixture() {
            return (room.isEmpty() ? NO_ROOM : room) + "." + id;
        }
    }

    static final String NO_ROOM = "other";

    private final File file;
    private final List<Room> rooms = new ArrayList<>();
    private final List<Hub> hubs = new ArrayList<>();
    private final List<Accessory> accessories = new ArrayList<>();
    private int next = 1;
    private long stamp = -1;

    HomeStore(File file) {
        this.file = file;
        reload();
    }

    /** Reads home.json again if another of Welly's processes wrote it. True if it changed. */
    synchronized boolean reload() {
        long now = file.lastModified() * 31 + file.length();
        if (now == stamp) return false;
        stamp = now;
        rooms.clear();
        hubs.clear();
        accessories.clear();
        next = 1;
        if (!file.exists()) return true;
        try {
            parse(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        } catch (IOException | JSONException | RuntimeException e) {
            // Kept aside, not overwritten by the next change: it may be a newer Welly's, or worth reading by hand.
            AppLog.w("home.json can't be read: " + e.getClass().getSimpleName());
            rooms.clear();
            hubs.clear();
            accessories.clear();
            if (!file.renameTo(new File(file.getPath() + ".bad"))) AppLog.w("home.json.bad wasn't written");
        }
        return true;
    }

    private void parse(String text) throws JSONException {
        JSONObject o = new JSONObject(text);
        if (o.optInt("version", 1) > VERSION) throw new JSONException("a newer version");
        next = Math.max(1, o.optInt("next", 1));
        JSONArray a = o.optJSONArray("rooms");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject r = a.getJSONObject(i);
            rooms.add(new Room(r.getString("id"), r.getString("name")));
        }
        a = o.optJSONArray("hubs");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject h = a.getJSONObject(i);
            Hub hub = new Hub();
            hub.id = h.getString("id");
            hub.brand = h.getString("brand");
            hub.uid = h.optString("uid");
            hub.host = h.optString("host");
            hub.port = h.optInt("port");
            hub.name = h.optString("name");
            hub.key = h.optString("key");
            hub.pin = h.optString("pin");
            hub.client = h.optString("client");
            hubs.add(hub);
        }
        a = o.optJSONArray("accessories");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject d = a.getJSONObject(i);
            Accessory x = new Accessory();
            x.id = d.getString("id");
            x.room = d.optString("room");
            x.name = d.getString("name");
            x.brand = d.getString("brand");
            x.uid = d.optString("uid");
            x.host = d.optString("host");
            x.ref = d.optString("ref");
            x.show = OUTLET.equals(d.optString("show")) || PRINTER.equals(d.optString("show")) ? d.optString("show") : LIGHT;
            x.hub = d.optString("hub");
            x.dim = d.optBoolean("dim");
            accessories.add(x);
        }
    }

    private String write() throws JSONException {
        JSONArray rs = new JSONArray(), hs = new JSONArray(), as = new JSONArray();
        for (Room r : rooms) rs.put(new JSONObject().put("id", r.id).put("name", r.name));
        for (Hub h : hubs) {
            hs.put(new JSONObject().put("id", h.id).put("brand", h.brand).put("uid", h.uid).put("host", h.host).put("port", h.port)
                    .put("name", h.name).put("key", h.key).put("pin", h.pin).put("client", h.client));
        }
        for (Accessory x : accessories) {
            as.put(new JSONObject().put("id", x.id).put("room", x.room).put("name", x.name).put("brand", x.brand).put("uid", x.uid)
                    .put("host", x.host).put("ref", x.ref).put("show", x.show).put("hub", x.hub).put("dim", x.dim));
        }
        return new JSONObject().put("version", VERSION).put("next", next).put("rooms", rs).put("hubs", hs)
                .put("accessories", as).toString();
    }

    private void save() {
        File fresh = new File(file.getPath() + ".new");
        try {
            byte[] bytes = write().getBytes(StandardCharsets.UTF_8);
            try (FileOutputStream out = new FileOutputStream(fresh)) {
                out.write(bytes);
                out.getFD().sync();
            }
            if (!fresh.renameTo(file)) throw new IOException("rename");
            stamp = file.lastModified() * 31 + file.length();
        } catch (IOException | JSONException e) {
            AppLog.w("home.json wasn't saved: " + e.getMessage());
        }
    }

    // MARK: - Reading

    synchronized List<Room> rooms() {
        return new ArrayList<>(rooms);
    }

    synchronized List<Hub> hubs() {
        return new ArrayList<>(hubs);
    }

    synchronized List<Accessory> accessories() {
        return new ArrayList<>(accessories);
    }

    synchronized String roomName(String id) {
        for (Room r : rooms) if (r.id.equals(id)) return r.name;
        return "";
    }

    synchronized Hub hub(String id) {
        for (Hub h : hubs) if (h.id.equals(id)) return h;
        return null;
    }

    synchronized Accessory accessory(String id) {
        for (Accessory a : accessories) if (a.id.equals(id)) return a;
        return null;
    }

    /** Already here: the same part of the same device, whatever its address is now. */
    synchronized boolean has(String brand, String uid, String ref) {
        for (Accessory a : accessories) if (a.brand.equals(brand) && a.uid.equals(uid) && a.ref.equals(ref)) return true;
        return false;
    }

    synchronized Hub hubFor(String brand, String uid) {
        for (Hub h : hubs) if (h.brand.equals(brand) && h.uid.equals(uid)) return h;
        return null;
    }

    // MARK: - Changing

    /** The room with this name (made if there's none), whatever its capitals; "" for a blank name. */
    synchronized String room(String name, boolean living) {
        String n = clean(name);
        if (n.isEmpty()) return "";
        for (Room r : rooms) if (r.name.equalsIgnoreCase(n)) return r.id;
        // The living room keeps one id whatever the language: guests may switch its lights (WellyRules), and Welly knows "living".
        living = living && roomName("living").isEmpty();
        Room r = new Room(living ? "living" : "r" + next++, n);
        rooms.add(r);
        save();
        return r.id;
    }

    synchronized void renameRoom(String id, String name) {
        String n = clean(name);
        if (n.isEmpty()) return;
        for (int i = 0; i < rooms.size(); i++) if (rooms.get(i).id.equals(id)) rooms.set(i, new Room(id, n));
        save();
    }

    /** The room goes; what was in it stays, without a room. */
    synchronized void removeRoom(String id) {
        rooms.removeIf(r -> r.id.equals(id));
        for (Accessory a : accessories) if (a.room.equals(id)) a.room = "";
        save();
    }

    /** Adds it (one already here is only brought up to date) and returns the kept one. */
    synchronized Accessory add(Accessory a) {
        a.name = clean(a.name);
        for (Accessory b : accessories) {
            if (b.brand.equals(a.brand) && b.uid.equals(a.uid) && b.ref.equals(a.ref)) {
                b.host = a.host;
                b.hub = a.hub;
                b.dim = a.dim;
                save();
                return b;
            }
        }
        a.id = "d" + next++;
        accessories.add(a);
        save();
        return a;
    }

    /** A hub just paired: its new key replaces the old one, and its accessories stay. */
    synchronized Hub addHub(Hub h) {
        Hub old = hubFor(h.brand, h.uid);
        if (old != null) {
            h.id = old.id;
            hubs.set(hubs.indexOf(old), h);
        } else {
            h.id = "h" + next++;
            hubs.add(h);
        }
        save();
        return h;
    }

    synchronized void rename(String id, String name) {
        Accessory a = accessory(id);
        String n = clean(name);
        if (a == null || n.isEmpty()) return;
        a.name = n;
        save();
    }

    synchronized void move(String id, String room) {
        Accessory a = accessory(id);
        if (a == null) return;
        a.room = room;
        save();
    }

    synchronized void show(String id, String as) {
        Accessory a = accessory(id);
        if (a == null) return;
        a.show = as;
        save();
    }

    synchronized void remove(String id) {
        if (accessories.removeIf(a -> a.id.equals(id))) save();
    }

    /** A hub and everything on it. */
    synchronized void removeHub(String id) {
        hubs.removeIf(h -> h.id.equals(id));
        accessories.removeIf(a -> a.hub.equals(id));
        save();
    }

    /** It answered at another address: every part of it moved there. */
    synchronized void moved(String brand, String uid, String host) {
        if (uid.isEmpty()) return;
        boolean any = false;
        for (Accessory a : accessories) {
            if (a.brand.equals(brand) && a.uid.equals(uid) && !a.host.equals(host)) {
                a.host = host;
                any = true;
            }
        }
        for (Hub h : hubs) {
            if (h.brand.equals(brand) && h.uid.equals(uid) && !h.host.equals(host)) {
                h.host = host;
                any = true;
            }
        }
        if (any) save();
    }

    /** A hub's key or certificate changed (Home Assistant may renew its key). */
    synchronized void saveHubs() {
        save();
    }

    /** One line, no control characters, at most 40 characters: names come from devices and phones too. */
    static String clean(String s) {
        if (s == null) return "";
        String one = s.replaceAll("[\\p{Cntrl}\\p{Cf}]+", " ").trim().replaceAll("\\s+", " ");
        if (one.length() <= MAX_NAME) return one;
        int end = Character.isHighSurrogate(one.charAt(MAX_NAME - 1)) ? MAX_NAME - 1 : MAX_NAME;
        return one.substring(0, end).trim();
    }
}
