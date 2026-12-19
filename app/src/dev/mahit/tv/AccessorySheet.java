package dev.mahit.tv;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Choreographer;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;

import java.io.IOException;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Add Accessory, and an accessory's own sheet, after Apple's Home app: one card whose page changes. It searches as it
 * opens; what's found appears by itself. A light asks for its room and is done. A hub (Hue, Home Assistant) is
 * connected first, by its button or with a phone, and then brings its lights and their rooms along.
 */
final class AccessorySheet extends Dialog {
    private static final int INK = 0xFF1C1C1E, WHITE = 0xFFF5F5F7, AMBER = 0xFFFF9F0A, BLUE = 0xFF0A84FF, GREEN = 0xFF34C759;
    private static final int SEARCH_MS = 10_000, PRESS_MS = 60_000;
    private static final int NONE = 0, SPIN = 1, RING = 2, QR = 3, DONE = 4;

    /** The one that's open: Home, and leaving the home screen, close it. */
    private static AccessorySheet open;

    private static final class Row {
        final String key;
        String label, detail = "", symbol = "";
        int tint = 0xFF8E8E93;
        boolean red, checked, checks, chevron, slider;
        Runnable run;
        // Cut to the card, once (Face.fit).
        String shownLabel = "", shownDetail = "";

        Row(String key, String label, Runnable run) {
            this.key = key;
            this.label = label;
            this.run = run;
        }

        Row icon(String symbol, int tint) {
            this.symbol = symbol;
            this.tint = tint;
            return this;
        }

        Row detail(String text) {
            detail = text;
            return this;
        }
    }

    private final Activity activity;
    private final HomeStore store;
    private final boolean plan;   // a floor plan build: only printers are added, into its own rooms
    private final Runnable changed;
    private final boolean dark;
    private final Face face;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<HomeDrivers.Found> found = new ArrayList<>();
    private HomeFinder finder;
    private HaSignIn signIn;
    private int page;              // counts pages: an answer that comes back to an older one is dropped
    private Runnable back;
    private boolean searching;

    /** Add Accessory, from its search. `changed` runs after everything that changes the home. */
    static void add(Activity a, Runnable changed) {
        new AccessorySheet(a, changed).search();
    }

    /** An accessory's own sheet: brightness, name, room, what it shows as, remove. */
    static void open(Activity a, String fixture, Runnable changed) {
        HomeStore.Accessory x = SmartHome.store(a).accessory(fixture.substring(fixture.indexOf('.') + 1));
        if (x != null) new AccessorySheet(a, changed).details(x.id);
    }

    static void close() {
        if (open != null) open.dismiss();
    }

    private AccessorySheet(Activity a, Runnable changed) {
        super(a, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        activity = a;
        this.changed = changed;
        store = SmartHome.store(a);
        plan = SmartHome.plan(a);
        dark = Wallpaper.dark(Prefs.wallpaper(), HomeData.get(a).isNight(System.currentTimeMillis()));
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        face = Rtl.mirror(new Face(a));
        setContentView(face, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        Window w = getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);   // the phone is in use, not the remote
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        setOnDismissListener(d -> {
            end();
            page++;
            main.removeCallbacksAndMessages(null);
            worker.shutdownNow();
            if (open == this) open = null;
        });
        close();
        open = this;
        show();
        face.requestFocus();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        return super.dispatchKeyEvent(Rtl.key(e));
    }

    @Override public void onBackPressed() {
        Click.tick();
        if (back == null) dismiss();
        else back.run();
    }

    /** Stops what only the page before needed: the search, the sign-in page. */
    private void end() {
        if (finder != null) finder.stop();
        finder = null;
        if (signIn != null) signIn.close();
        signIn = null;
        searching = false;
    }

    private void show(String title, String line, int picture, List<Row> rows, Runnable back) {
        page++;
        this.back = back;
        face.set(title, line, picture, rows, null);
        Spoken.say(face, title + (line.isEmpty() ? "" : ". " + line));
    }

    /** Work away from the main thread; `then` (with what it gave, or its exception) only if this page still shows. */
    private interface Work<T> { T run() throws Exception; }
    private interface Then<T> { void got(T value, Exception failed); }

    private <T> void work(Work<T> work, Then<T> then) {
        int mine = page;
        worker.execute(() -> {
            T value = null;
            Exception failed = null;
            try {
                value = work.run();
            } catch (Exception e) {
                failed = e;
            }
            T v = value;
            Exception f = failed;
            main.post(() -> { if (mine == page) then.got(v, f); });
        });
    }

    // MARK: - The search

    private void search() {
        end();
        found.clear();
        searching = true;
        show(Ui.tr("Add Accessory"), Ui.tr("Looking for lights, plugs and hubs on your Wi-Fi…"), SPIN, searchRows(), null);
        finder = new HomeFinder(activity, SEARCH_MS, new HomeFinder.Listener() {
            @Override public void found(HomeDrivers.Found f) {
                if (plan && !f.show.equals(HomeStore.PRINTER)) return;   // the floor plan's lights come with the build
                if (f.hub || !store.has(f.brand, f.uid, f.ref)) AccessorySheet.this.found.add(f);
                searchShown();
            }
            @Override public void done() {
                searching = false;
                searchShown();
            }
        });
    }

    /** Back on the search's page, with what it has found so far. */
    private void searchPage() {
        if (finder == null) {
            search();
            return;
        }
        found.removeIf(f -> !f.hub && store.has(f.brand, f.uid, f.ref));
        page++;
        back = null;
        searchShown();
    }

    private void searchShown() {
        String line = searching ? Ui.tr("Looking for lights, plugs and hubs on your Wi-Fi…")
                : found.isEmpty() ? Ui.tr("Nothing new found. Check that it’s on, set up in its own app, and on the same Wi-Fi as this TV.")
                : Ui.tr("Choose what to add.");
        face.set(Ui.tr("Add Accessory"), line, searching ? SPIN : NONE, searchRows(), face.key());
    }

    private List<Row> searchRows() {
        List<Row> rows = new ArrayList<>();
        for (HomeDrivers.Found f : found) {
            Row r = new Row(f.key(), f.title(), () -> choose(f)).detail(f.problem.isEmpty() ? f.hub && store.hubFor(f.brand, f.uid) != null
                    ? Ui.tr("Connected") : HomeDrivers.maker(f.brand) : Ui.tr("Can’t be added"));
            boolean light = f.show.equals(HomeStore.LIGHT);
            rows.add(f.hub ? r.icon("home", AMBER) : f.show.equals(HomeStore.PRINTER) ? r.icon("printer", BLUE)
                    : r.icon(light ? "lightbulb" : "power", light ? AMBER : BLUE));
        }
        if (!searching) rows.add(new Row("again", Ui.tr("Try Again"), this::search).icon("sync", 0xFF8E8E93));
        rows.add(new Row("address", Ui.tr("Enter an Address"), this::address).icon("wifi", 0xFF8E8E93));
        return rows;
    }

    private void address() {
        Sheet.ask(activity, dark, Ui.tr("Enter an Address"), "192.168.1.20", Ui.tr("Find"), InputType.TYPE_CLASS_PHONE, typed -> {
            String host = typed.trim();
            if (!isShowing()) return;
            if (!Lan.home(host)) {
                failed(Ui.tr("That isn’t an address on your home network. It looks like 192.168.1.20, and the accessory’s own app shows it."), this::address);
                return;
            }
            show(Ui.tr("Add Accessory"), Ui.tr("Checking…"), SPIN, new ArrayList<>(), this::searchPage);
            work(() -> HomeDrivers.probe(host), (list, e) -> {
                if (list == null || list.isEmpty()) {
                    failed(Ui.tr("Nothing WellyTV knows answered there. Check the address and that it’s on."), this::address);
                    return;
                }
                for (HomeDrivers.Found f : list) {
                    found.removeIf(o -> o.key().equals(f.key()));
                    if (plan && !f.show.equals(HomeStore.PRINTER)) continue;
                    if (f.hub || !store.has(f.brand, f.uid, f.ref)) found.add(0, f);
                }
                if (list.size() == 1) choose(list.get(0));
                else searchPage();
            });
        });
    }

    private void failed(String why, Runnable again) {
        Click.boundary();
        List<Row> rows = new ArrayList<>();
        if (again != null) rows.add(new Row("again", Ui.tr("Try Again"), again).icon("sync", 0xFF8E8E93));
        rows.add(new Row("back", Ui.tr("Back to the List"), this::searchPage).icon("home", 0xFF8E8E93));
        show(Ui.tr("Couldn’t Add It"), why, NONE, rows, this::searchPage);
    }

    private void choose(HomeDrivers.Found f) {
        if (!f.problem.isEmpty()) {
            failed(HomeDrivers.says(f.problem), null);
        } else if (f.hub) {
            HomeStore.Hub h = store.hubFor(f.brand, f.uid);
            if (h != null) list(h, f);
            else connect(f);
        } else if (store.has(f.brand, f.uid, f.ref)) {
            searchPage();
        } else {
            HomeStore.Accessory a = f.accessory();
            show(f.title(), "", SPIN, new ArrayList<>(), this::searchPage);
            rooms(f.title(), f.show.equals(HomeStore.LIGHT) ? Ui.tr("It’s blinking now. Which room is it in?") : Ui.tr("Which room is it in?"), this::searchPage, room -> {
                HomeStore.Accessory kept = store.add(a);
                store.move(kept.id, room);
                changed.run();
                done(kept.name, Ui.trf("Added to {room}.", "room", roomName(room)), kept.id);
            });
            if (f.show.equals(HomeStore.LIGHT)) blink(a);   // never a plug: it may hold a heater, or the router
        }
    }

    /** Off and on again (or the other way round), so people see which light this is. */
    private void blink(HomeStore.Accessory a) {
        worker.execute(() -> {
            try {
                boolean on = HomeDrivers.read(a).on;
                for (boolean b : new boolean[] {!on, on, !on, on}) {
                    HomeDrivers.write(a, null, b, 0);
                    Thread.sleep(600);
                }
            } catch (IOException | RuntimeException e) {
                AppLog.w("blink: " + e.getMessage());
            } catch (InterruptedException closed) {
                Thread.currentThread().interrupt();
            }
        });
    }

    // MARK: - Rooms

    private static String[] ideas() {
        return new String[] {Ui.tr("Living Room"), Ui.tr("Bedroom"), Ui.tr("Kitchen"), Ui.tr("Dining Room"), Ui.tr("Bathroom"), Ui.tr("Office"),
                Ui.tr("Hallway"), Ui.tr("Outside")};
    }

    private String roomName(String id) {
        String n = plan ? SmartHome.planRooms(activity).get(id) : null;
        return n != null ? n : store.roomName(id);
    }

    private void rooms(String title, String line, Runnable back, Consumer<String> chosen) {
        List<Row> rows = new ArrayList<>();
        if (plan) {
            for (Map.Entry<String, String> r : SmartHome.planRooms(activity).entrySet()) {
                rows.add(new Row(r.getKey(), r.getValue(), () -> chosen.accept(r.getKey())).icon("home", AMBER));
            }
            show(title, line, NONE, rows, back);
            return;
        }
        List<String> have = new ArrayList<>();
        for (HomeStore.Room r : store.rooms()) {
            have.add(r.name.toLowerCase(Ui.locale()));
            rows.add(new Row(r.id, r.name, () -> chosen.accept(r.id)).icon("home", AMBER));
        }
        for (String idea : ideas()) {
            if (!have.contains(idea.toLowerCase(Ui.locale()))) rows.add(new Row(idea, idea, () -> chosen.accept(SmartHome.addRoom(activity, idea))).icon("home", 0xFF8E8E93));
        }
        rows.add(new Row("other", Ui.tr("Another Room"), () -> Sheet.ask(activity, dark, Ui.tr("Another Room"), Ui.tr("Name"), Ui.tr("Done"), InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_WORDS, name -> {
            String id = isShowing() ? SmartHome.addRoom(activity, name) : "";
            if (!id.isEmpty()) chosen.accept(id);
        })).icon("plus", 0xFF8E8E93));
        show(title, line, NONE, rows, back);
    }

    private void done(String title, String line, String id) {
        Click.select();
        List<Row> rows = new ArrayList<>();
        rows.add(new Row("done", Ui.tr("Done"), this::dismiss).icon("check", GREEN));
        rows.add(new Row("more", Ui.tr("Add Another"), this::searchPage).icon("plus", 0xFF8E8E93));
        if (id != null) rows.add(new Row("rename", Ui.tr("Rename"), () -> rename(id, () -> done(nameOf(id), line, id))).icon("info", 0xFF8E8E93));
        show(title, line, DONE, rows, this::dismiss);
    }

    private String nameOf(String id) {
        HomeStore.Accessory a = store.accessory(id);
        return a == null ? "" : a.name;
    }

    private void rename(String id, Runnable then) {
        Sheet.ask(activity, dark, Ui.tr("Name"), nameOf(id), Ui.tr("Done"), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, name -> {
            store.rename(id, name);
            changed.run();
            if (isShowing()) then.run();
        });
    }

    // MARK: - Hubs

    private void connect(HomeDrivers.Found f) {
        if (f.brand.equals(HomeDrivers.HUE)) pressButton(f);
        else phone(f);
    }

    private void pressButton(HomeDrivers.Found f) {
        show(HomeDrivers.maker(f.brand), Ui.tr("Press the round button on top of your Hue Bridge."), RING, new ArrayList<>(), this::searchPage);
        face.ringFrom = SystemClock.uptimeMillis();
        askBridge(f, SystemClock.uptimeMillis() + PRESS_MS);
    }

    private void askBridge(HomeDrivers.Found f, long until) {
        work(() -> HomeDrivers.huePair(f), (hub, e) -> {
            if (hub != null) {
                list(store.addHub(hub), f);
            } else if (SystemClock.uptimeMillis() > until) {
                failed(e == null ? Ui.tr("The button wasn’t pressed in time.") : HomeDrivers.says(HomeDrivers.why(e)), () -> pressButton(f));
            } else {
                int mine = page;
                main.postDelayed(() -> { if (mine == page) askBridge(f, until); }, 1500);
            }
        });
    }

    private void phone(HomeDrivers.Found f) {
        InetAddress lan = KeyPage.lanAddress(activity);
        try {
            if (lan == null) throw new IOException("no address");
            end();
            show("Home Assistant", Ui.tr("Scan this with your phone’s camera, on the same Wi-Fi, and sign in."), QR, new ArrayList<>(), this::searchPage);
            int mine = page;
            signIn = new HaSignIn(lan, f, new HaSignIn.Listener() {
                @Override public String signedIn(HomeStore.Hub hub) {
                    main.post(() -> { if (mine == page) list(store.addHub(hub), f); });
                    return null;
                }
                @Override public void failed(Exception e) {
                    main.post(() -> { if (mine == page) AccessorySheet.this.failed(HomeDrivers.says(HomeDrivers.why(e)), () -> phone(f)); });
                }
                @Override public void expired() {
                    main.post(() -> { if (mine == page) AccessorySheet.this.failed(Ui.tr("This code has expired."), () -> phone(f)); });
                }
            });
            face.qr(Qr.encode(signIn.url));
        } catch (IOException | RuntimeException e) {
            failed(Ui.tr("This TV isn’t on your home network."), null);
        }
    }

    /** What the hub has that isn't here yet: the lights ticked, the rest (a switch can be anything) not. */
    private void list(HomeStore.Hub h, HomeDrivers.Found f) {
        show(h.name, Ui.tr("Checking…"), SPIN, new ArrayList<>(), this::searchPage);
        work(() -> HomeDrivers.list(h), (all, e) -> {
            if (e != null) {
                if (HomeDrivers.why(e).equals(HomeDrivers.NO_ANSWER)) failed(Ui.tr("Not responding"), () -> list(h, f));
                else connect(f);   // signed out there, or another bridge now: connect again, and everything stays
                return;
            }
            changed.run();
            List<HomeDrivers.Found> fresh = new ArrayList<>(), chosen = new ArrayList<>();
            for (HomeDrivers.Listed l : all) if (!store.has(l.found.brand, l.found.uid, l.found.ref)) fresh.add(l.found);
            if (fresh.isEmpty()) {
                done(h.name, all.isEmpty() ? Ui.tr("It’s connected, but has no lights or plugs yet.") : Ui.tr("It’s connected."), null);
                return;
            }
            Collections.sort(fresh, (a, b) -> a.show.equals(b.show) ? (a.room + "|" + a.name).compareToIgnoreCase(b.room + "|" + b.name) : a.show.equals(HomeStore.LIGHT) ? -1 : 1);
            for (HomeDrivers.Found x : fresh) if (x.show.equals(HomeStore.LIGHT)) chosen.add(x);
            show(h.name, Ui.tr("Choose what to add."), NONE, listRows(h, fresh, chosen), this::searchPage);
        });
    }

    private List<Row> listRows(HomeStore.Hub h, List<HomeDrivers.Found> fresh, List<HomeDrivers.Found> chosen) {
        List<Row> rows = new ArrayList<>();
        rows.add(new Row("add", chosen.isEmpty() ? Ui.tr("Add None") : Ui.plural("plural|one:Add {n} Accessory|other:Add {n} Accessories", chosen.size()), () -> {
            for (HomeDrivers.Found x : chosen) {
                HomeStore.Accessory a = x.accessory();
                a.hub = h.id;
                a = store.add(a);
                if (!x.room.isEmpty()) store.move(a.id, SmartHome.addRoom(activity, x.room));
            }
            changed.run();
            done(h.name, chosen.isEmpty() ? Ui.tr("It’s connected.") : Ui.plural("plural|one:{n} accessory added.|other:{n} accessories added.", chosen.size()), null);
        }).icon("plus", GREEN));
        for (HomeDrivers.Found x : fresh) {
            boolean light = x.show.equals(HomeStore.LIGHT);
            Row r = new Row(x.ref, x.title(), () -> {
                if (!chosen.remove(x)) chosen.add(x);
                face.set(h.name, Ui.tr("Choose what to add."), NONE, listRows(h, fresh, chosen), x.ref);
            }).detail(x.room).icon(light ? "lightbulb" : "power", light ? AMBER : BLUE);
            r.checks = true;
            r.checked = chosen.contains(x);
            rows.add(r);
        }
        return rows;
    }

    // MARK: - One accessory

    private void details(String id) {
        detailsAt(id, null);
    }

    private void detailsAt(String id, String focus) {
        HomeStore.Accessory a = store.accessory(id);
        if (a == null) {
            dismiss();
            return;
        }
        SmartHome.Device d = SmartHome.get(activity).device(a.fixture());
        List<Row> rows = new ArrayList<>();
        boolean light = a.show.equals(HomeStore.LIGHT), printer = a.show.equals(HomeStore.PRINTER), signIn = d != null && d.problem.equals(HomeDrivers.SIGN_IN);
        Printer.Status ink = printer ? Printer.last(id) : null;
        if (ink != null) {   // what it has left, read only
            int n = 0;
            for (String[] i : Printer.inks(ink)) rows.add(new Row("ink" + n++, i[0], null).detail(i[1]).icon("printer", BLUE));
        }
        HomeStore.Hub hub = store.hub(a.hub);
        if (signIn && hub != null) {
            rows.add(new Row("connect", Ui.tr("Connect again"), () -> connect(of(hub))).icon("sync", BLUE));
        }
        if (d != null && a.dim) {
            Row r = new Row("level", Ui.tr("Brightness"), null).icon("sunny", AMBER);
            r.slider = true;
            r.detail = AccessoryGrid.percent(Math.max(0, d.on ? d.level > 0 ? d.level : 100 : 0));
            rows.add(r);
        }
        Row room = new Row("room", Ui.tr("Room"), () -> rooms(a.name, Ui.tr("Which room is it in?"), () -> detailsAt(id, "room"), to -> {
            store.move(id, to);
            changed.run();
            detailsAt(id, "room");
        })).detail(roomName(a.room)).icon("home", AMBER);
        room.chevron = true;
        rows.add(room);
        rows.add(new Row("name", Ui.tr("Rename"), () -> rename(id, () -> detailsAt(id, "name"))).icon("info", 0xFF8E8E93));
        if (!printer) rows.add(new Row("show", Ui.tr("Show As"), () -> {
            store.show(id, light ? HomeStore.OUTLET : HomeStore.LIGHT);
            changed.run();
            detailsAt(id, "show");
        }).detail(light ? Ui.tr("Light") : Ui.tr("Plug")).icon(light ? "lightbulb" : "power", light ? AMBER : BLUE));
        Row remove = new Row("remove", Ui.tr("Remove"), () -> Sheet.confirm(activity, dark, Ui.trf("Remove {name}?", "name", a.name),
                Ui.tr("It leaves the Home tab. The device itself doesn’t change."), Ui.tr("Remove"), () -> {
            store.remove(id);
            changed.run();
            dismiss();
        })).icon("delete", 0xFFFF3B30);
        remove.red = true;
        rows.add(remove);
        String line = printer ? ink != null ? ink.line() : Ui.tr("Not responding")
                : d != null && !d.problem.isEmpty() ? SmartHome.says(d.problem) : HomeDrivers.maker(a.brand);
        page++;
        back = null;
        slidden = id;
        face.set(a.name, line, NONE, rows, focus);
    }

    private static HomeDrivers.Found of(HomeStore.Hub h) {
        HomeDrivers.Found f = new HomeDrivers.Found();
        f.brand = h.brand;
        f.uid = h.uid;
        f.host = h.host;
        f.port = h.port;
        f.name = h.name;
        f.hub = true;
        f.secure = !h.pin.isEmpty();
        return f;
    }

    private String slidden = "";

    /** ← and → on Brightness: ten per cent at a time, down to off. */
    private void slide(Row r, int by) {
        HomeStore.Accessory a = store.accessory(slidden);
        SmartHome.Bridge bridge = SmartHome.get(activity);
        SmartHome.Device d = a == null ? null : bridge.device(a.fixture());
        if (d == null) return;
        int was = level(r), now = Math.max(0, Math.min(100, (Math.round(was / 10f) + by) * 10));
        if (now == was) {
            Click.boundary();
            return;
        }
        Click.tick();
        r.checked = true;   // `face.level` is ours from now on, not the device's
        face.level = now;
        r.detail = AccessoryGrid.percent(now);
        face.fit();
        Spoken.say(face, r.detail);
        int mine = page;
        bridge.level(d, now, (device, ok) -> {
            changed.run();
            if (!ok && mine == page) detailsAt(slidden, "level");   // it says why
        });
    }

    private int level(Row r) {
        if (r.checked) return face.level;
        HomeStore.Accessory a = store.accessory(slidden);
        SmartHome.Device d = a == null ? null : SmartHome.get(activity).device(a.fixture());
        return d == null || !d.on ? 0 : d.level > 0 ? d.level : 100;
    }

    // MARK: - The card

    private final class Face extends View implements Choreographer.FrameCallback {
        private static final float W = 920, PAD = 48, ROW = 88, GAP = 8, SHOWN = 5;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG),
                shadow = new Paint(Paint.ANTI_ALIAS_FLAG), picture = new Paint();
        private final Shadows shadows = new Shadows();
        private final RectF card = new RectF(), r = new RectF();
        private final Spring height = new Spring(Spring.SHEET_OPEN, 0).px(), scroll = new Spring(Spring.SPATIAL_SCROLL, 0).px(),
                glide = new Spring(Spring.SNAPPY_FOCUS, 0).px(), shown = new Spring(Spring.SHEET_OPEN, 0), bump = new Spring(Spring.BOUNDARY_BUMP, 0).px(),
                arrive = new Spring(Spring.SHEET_OPEN, 1);
        private float k = 1, rowsTop;
        private TextPaint titleP, lineP, labelP, detailP;
        private StaticLayout lines;
        private String title = "", shownTitle = "", line = "";
        private List<Row> rows = new ArrayList<>();
        private int kind, index, level;
        private boolean moved, running, down;
        private long ringFrom, last;
        private Bitmap code;

        Face(Context c) {
            super(c);
            setFocusable(true);
            setFocusableInTouchMode(true);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            picture.setFilterBitmap(false);   // the QR code's squares stay sharp
            shown.target = 1;
        }

        String key() {
            return moved && index < rows.size() ? rows.get(index).key : null;
        }

        /** `focus`: the row to stay on (by key), or null for the first. */
        void set(String title, String line, int kind, List<Row> rows, String focus) {
            boolean other = !title.equals(this.title) || !line.equals(this.line) && focus == null && moved;
            this.title = title;
            this.line = line;
            this.kind = kind;
            this.rows = rows;
            if (kind != QR) code = null;
            index = 0;
            moved = focus != null;
            for (int i = 0; focus != null && i < rows.size(); i++) if (rows.get(i).key.equals(focus)) index = i;
            if (other && !Spring.instant) {   // the new page rises in
                arrive.snap(0);
                arrive.target = 1;
            }
            fit();
            aim(other);
        }

        void qr(boolean[][] m) {
            int quiet = 4, n = m.length + 2 * quiet;
            int[] px = new int[n * n];
            java.util.Arrays.fill(px, 0xFFFFFFFF);
            for (int y = 0; y < m.length; y++) for (int x = 0; x < m.length; x++) if (m[y][x]) px[(y + quiet) * n + x + quiet] = 0xFF000000;
            code = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888);
            kick();
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            k = w / 1920f;
            int ink = dark ? WHITE : INK;
            titleP = new TextPaint(Ui.text(Ui.displaySemibold, Ui.HEADLINE * k, ink));
            lineP = new TextPaint(Ui.text(Ui.regular, 27 * k, dark ? 0xFFAEAEB2 : 0xFF6E6E73));
            labelP = new TextPaint(Ui.text(Ui.medium, Ui.BODY * k, ink));
            detailP = new TextPaint(Ui.text(Ui.regular, Ui.CAPTION * k, ink));
            shadow.setMaskFilter(Ui.LEGACY ? null : new BlurMaskFilter(60 * k, BlurMaskFilter.Blur.NORMAL));
            shadow.setColor(Ui.alpha(0xFF000000, 0.32f));
            fit();
            aim(true);
            height.snap(height.target);
        }

        private float pictureHeight() {
            return (kind == NONE ? 0 : kind == QR ? 372 : kind == RING ? 196 : 108) * k;
        }

        private float rowsHeight() {
            int n = rows.size();
            return n == 0 ? 0 : (Math.min(n, SHOWN) * (ROW + GAP) - GAP + (n > SHOWN ? ROW * 0.45f : 0)) * k;   // a part of the next row: there's more
        }

        /** Measures and cuts the texts, and the card's height with them. */
        void fit() {
            if (titleP == null) return;
            float inner = (W - 2 * PAD) * k;
            shownTitle = TextUtils.ellipsize(title, titleP, inner, TextUtils.TruncateAt.END).toString();
            lines = line.isEmpty() ? null : StaticLayout.Builder.obtain(line, 0, line.length(), lineP, Math.round(inner))
                    .setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(4).setEllipsize(TextUtils.TruncateAt.END).build();
            for (Row x : rows) {
                x.shownDetail = TextUtils.ellipsize(x.detail, detailP, inner * 0.42f, TextUtils.TruncateAt.END).toString();
                x.shownLabel = TextUtils.ellipsize(x.label, labelP, inner - 150 * k - (x.slider ? inner * 0.5f : detailP.measureText(x.shownDetail)), TextUtils.TruncateAt.END).toString();
            }
            rowsTop = (PAD + 44) * k + (lines == null ? 0 : lines.getHeight() + 14 * k) + pictureHeight() + (kind == NONE ? 0 : 24 * k) + 28 * k;
            height.target = rowsTop + rowsHeight() + (rows.isEmpty() ? 12 : PAD) * k;
            kick();
        }

        private void aim(boolean snap) {
            float y = index * (ROW + GAP) * k, view = rowsHeight(), want = scroll.target;
            float all = Math.max(0, (rows.size() * (ROW + GAP) - GAP) * k - view);
            if (y - want < 0) want = y;
            if (y + ROW * k - want > view) want = y + ROW * k - view;
            scroll.target = Math.max(0, Math.min(all, want));
            glide.target = y;
            if (snap) {
                scroll.snap(scroll.target);
                glide.snap(y);
            }
            kick();
        }

        private void move(int by) {
            int to = index + by;
            if (to < 0 || to >= rows.size()) {
                bump.impulse(by * Spring.BUMP_VELOCITY);
                Click.boundary();
                kick();
                return;
            }
            index = to;
            moved = true;
            Click.tick();
            aim(false);
            Row x = rows.get(index);
            Spoken.say(this, x.label + (x.detail.isEmpty() ? "" : ", " + x.detail) + (x.checks ? ", " + (x.checked ? Ui.tr("On") : Ui.tr("Off")) : ""));
        }

        @Override public boolean onKeyDown(int code, KeyEvent e) {
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_UP: move(-1); return true;
                case KeyEvent.KEYCODE_DPAD_DOWN: move(1); return true;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    if (index < rows.size() && rows.get(index).slider) slide(rows.get(index), code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
                    return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                    if (e.getRepeatCount() == 0) down = true;   // the release of the hold that opened this sheet presses nothing
                    return true;
                default: return super.onKeyDown(code, e);
            }
        }

        @Override public boolean onKeyUp(int code, KeyEvent e) {
            if (code != KeyEvent.KEYCODE_DPAD_CENTER && code != KeyEvent.KEYCODE_ENTER && code != KeyEvent.KEYCODE_NUMPAD_ENTER) return super.onKeyUp(code, e);
            if (down && !e.isCanceled()) press();
            down = false;
            return true;
        }

        private void press() {
            if (index >= rows.size() || rows.get(index).run == null) return;
            Click.select();
            rows.get(index).run.run();
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() != MotionEvent.ACTION_UP) return true;
            if (!card.contains(e.getX(), e.getY())) {
                onBackPressed();
                return true;
            }
            float y = e.getY() - card.top - rowsTop;
            int i = (int) ((y + scroll.value) / ((ROW + GAP) * k));
            if (y < 0 || y > rowsHeight() || i < 0 || i >= rows.size()) return true;
            index = i;
            moved = true;
            aim(false);
            press();
            return true;
        }

        private void kick() {
            invalidate();
            if (running || !isAttachedToWindow()) return;
            running = true;
            last = 0;
            Choreographer.getInstance().postFrameCallback(this);
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            kick();
        }

        @Override protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            Choreographer.getInstance().removeFrameCallback(this);
            running = false;
        }

        @Override public void doFrame(long nanos) {
            float dt = last == 0 ? 1 / 60f : (nanos - last) / 1e9f;
            last = nanos;
            boolean moving = height.step(dt) | scroll.step(dt) | glide.step(dt) | shown.step(dt) | bump.step(dt) | arrive.step(dt);
            invalidate();
            running = moving || kind == SPIN || kind == RING;
            if (running) Choreographer.getInstance().postFrameCallback(this);
        }

        @Override protected void onDraw(Canvas c) {
            if (titleP == null) return;
            float a = Ui.clamp(shown.value), w = W * k, h = height.value, cx = getWidth() / 2f, top = (getHeight() - h) / 2 + (1 - shown.value) * 60 * k;
            Ui.dim(c, getWidth(), getHeight(), dark, a, fill);
            card.set(cx - w / 2, top, cx + w / 2, top + h);
            int save = c.save();
            r.set(card);
            r.offset(0, 30 * k);
            shadow.setAlpha(Math.round(82 * a));
            shadows.draw(c, r, Ui.PANEL_R * k, 60 * k, shadow);
            Ui.sheet(c, card, Ui.PANEL_R * k, dark, a, fill, rim, k);
            c.clipRect(card);
            float in = Ui.clamp(arrive.value) * a, y = top + PAD * k + 30 * k + (1 - arrive.value) * 18 * k;
            titleP.setAlpha(Math.round(255 * in));
            Rtl.text(c, shownTitle, cx - titleP.measureText(shownTitle) / 2, y, titleP);
            y += 14 * k + 14 * k;
            if (lines != null) {
                int s = c.save();
                c.translate(card.left + PAD * k, y - 4 * k);
                lineP.setAlpha(Math.round(255 * in));
                Rtl.layout(c, lines);
                c.restoreToCount(s);
                y += lines.getHeight() + 14 * k;
            }
            drawPicture(c, cx, y + 12 * k, in);
            drawRows(c, top + rowsTop + Spring.rubber(bump.value), in);
            c.restoreToCount(save);
        }

        private void drawPicture(Canvas c, float cx, float y, float a) {
            float now = SystemClock.uptimeMillis() / 1000f, h = pictureHeight();
            int ink = dark ? WHITE : INK;
            if (kind == SPIN) {
                stroke.setStrokeWidth(6 * k);
                stroke.setColor(Ui.alpha(ink, 0.7f * a));
                Ui.spinner(c, cx, y + h / 2, 30 * k, now, stroke);
            } else if (kind == DONE) {
                fill.setColor(Ui.alpha(GREEN, a));
                float grow = 0.7f + 0.3f * arrive.value;
                c.drawCircle(cx, y + h / 2, 48 * k * grow, fill);
                Symbols.draw(activity, c, "check", cx, y + h / 2, 52 * k * grow, Ui.alpha(0xFFFFFFFF, a));
            } else if (kind == RING) {   // the bridge from above, its button in the middle, the minute running out around it
                float cy = y + h / 2, left = Math.max(0, 1 - (SystemClock.uptimeMillis() - ringFrom) / (float) PRESS_MS);
                fill.setColor(Ui.alpha(ink, 0.08f * a));
                r.set(cx - 88 * k, cy - 88 * k, cx + 88 * k, cy + 88 * k);
                c.drawRoundRect(r, 40 * k, 40 * k, fill);
                stroke.setStrokeWidth(7 * k);
                r.inset(34 * k, 34 * k);
                stroke.setColor(Ui.alpha(ink, 0.12f * a));
                c.drawOval(r, stroke);
                stroke.setColor(Ui.alpha(BLUE, a));
                c.drawArc(r, -90, 360 * left, false, stroke);
                fill.setColor(Ui.alpha(BLUE, (0.65f + 0.35f * (float) Math.sin(now * 3)) * a));
                c.drawCircle(cx, cy, 30 * k, fill);
            } else if (kind == QR) {
                float s = h / 2;
                r.set(cx - s, y, cx + s, y + h);
                fill.setColor(Ui.alpha(0xFFFFFFFF, a));
                c.drawRoundRect(r, 28 * k, 28 * k, fill);
                if (code != null) {
                    r.inset(8 * k, 8 * k);
                    picture.setAlpha(Math.round(255 * a));
                    c.drawBitmap(code, null, r, picture);   // its three corners read either way round
                }
            }
        }

        private void drawRows(Canvas c, float y0, float a) {
            if (rows.isEmpty()) return;
            float left = card.left + (PAD - 20) * k, right = card.right - (PAD - 20) * k, view = rowsHeight(), rh = ROW * k;
            int save = c.save();
            boolean more = rows.size() > SHOWN;
            c.clipRect(card.left, y0 - (more ? 4 : 30) * k, card.right, more ? card.bottom : y0 + view + 30 * k);
            float f = y0 + glide.value - scroll.value;
            r.set(left, f, right, f + rh);
            if (!dark) {
                fill.setColor(Ui.alpha(0xFF000000, 0.08f * a));
                r.offset(0, 5 * k);
                c.drawRoundRect(r, Ui.TILE_R * k, Ui.TILE_R * k, fill);
                r.offset(0, -5 * k);
            }
            fill.setColor(Ui.alpha(0xFFFFFFFF, a));
            c.drawRoundRect(r, Ui.TILE_R * k, Ui.TILE_R * k, fill);
            for (int i = 0; i < rows.size(); i++) {
                float y = y0 + i * (ROW + GAP) * k - scroll.value, cy = y + rh / 2;
                if (y + rh < y0 || y > card.bottom) continue;
                Row x = rows.get(i);
                boolean lit = i == index;
                int ink = lit || !dark ? INK : WHITE;
                float ix = left + 52 * k;
                r.set(ix - 26 * k, cy - 26 * k, ix + 26 * k, cy + 26 * k);
                fill.setColor(Ui.alpha(x.tint, a));
                c.drawRoundRect(r, 13 * k, 13 * k, fill);
                if (x.symbol.equals("plus")) {
                    stroke.setStrokeWidth(4 * k);
                    stroke.setColor(Ui.alpha(0xFFFFFFFF, a));
                    c.drawLine(ix - 11 * k, cy, ix + 11 * k, cy, stroke);
                    c.drawLine(ix, cy - 11 * k, ix, cy + 11 * k, stroke);
                } else {
                    Symbols.draw(activity, c, x.symbol, ix, cy, 30 * k, Ui.alpha(0xFFFFFFFF, a));
                }
                labelP.setColor(Ui.alpha(x.red ? 0xFFFF3B30 : ink, a));
                Rtl.text(c, x.shownLabel, left + 100 * k, cy + Ui.halfCap(labelP), labelP);
                float end = right - 28 * k;
                if (x.chevron) {
                    Symbols.draw(activity, c, "chevron_right", end - 8 * k, cy, 24 * k, Ui.alpha(ink, 0.4f * a));
                    end -= 34 * k;
                }
                if (x.checks) {
                    float r2 = 19 * k;
                    if (x.checked) {
                        fill.setColor(Ui.alpha(BLUE, a));
                        c.drawCircle(end - r2, cy, r2, fill);
                        Symbols.draw(activity, c, "check", end - r2, cy, 22 * k, Ui.alpha(0xFFFFFFFF, a));
                    } else {
                        stroke.setStrokeWidth(2.5f * k);
                        stroke.setColor(Ui.alpha(ink, 0.35f * a));
                        c.drawCircle(end - r2, cy, r2 - 1.5f * k, stroke);
                    }
                    end -= 56 * k;
                }
                detailP.setColor(Ui.alpha(ink, 0.62f * a));
                float dw = detailP.measureText(x.shownDetail);
                Rtl.text(c, x.shownDetail, end - dw, cy + Ui.halfCap(detailP), detailP);
                if (x.slider) {
                    float to = end - 96 * k, from = to - 300 * k, at = from + (to - from) * AccessorySheet.this.level(x) / 100f;
                    fill.setColor(Ui.alpha(ink, 0.15f * a));
                    r.set(from, cy - 7 * k, to, cy + 7 * k);
                    c.drawRoundRect(r, 7 * k, 7 * k, fill);
                    fill.setColor(Ui.alpha(AMBER, a));
                    r.set(from, cy - 7 * k, Math.max(from + 14 * k, at), cy + 7 * k);
                    c.drawRoundRect(r, 7 * k, 7 * k, fill);
                }
            }
            c.restoreToCount(save);
        }
    }
}
