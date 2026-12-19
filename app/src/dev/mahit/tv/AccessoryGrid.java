package dev.mahit.tv;

import android.app.Activity;
import android.content.Context;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Choreographer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The Home tab, after Apple's Home app: a summary, then each room with its lights and plugs as tiles, and Add
 * Accessory last. OK switches a tile at once (and back, with the reason, if the device doesn't answer); holding OK
 * opens its sheet (AccessorySheet). With nothing added yet, one sentence and one button. Everything is laid out and
 * measured when it changes (build), so drawing allocates nothing; it only draws while something moves.
 */
final class AccessoryGrid extends HomeTab implements Choreographer.FrameCallback {
    private static final int COLS = 4, ADD = -1;
    /** In a 1920×1080 space. FADE_TOP: rows fade out below the tab bar as they scroll under it. */
    private static final float X = Ui.SAFE_X, GAP = 24, TILE_W = (1920 - 2 * X - (COLS - 1) * GAP) / COLS, TILE_H = 124;
    private static final float TITLE_Y = 178, FIRST = 290, HEADER = 62, SECTION_GAP = 34, FADE_TOP = 138, BOTTOM = 1080 - Ui.SAFE_Y;
    private static final float ICON = 64, PAD = 24, TEXT_X = PAD + ICON + 20, LIFT = 1.06f;
    private static final int AMBER = 0xFFFF9F0A, BLUE = 0xFF0A84FF, OFF = 0xA6202226, LIT = 0xF5FFFFFF, INK = 0xFF1C1C1E;
    /** While the tab shows: a light switched from its own app or a wall shows here too. */
    private static final long REFRESH_MS = 15_000;

    private static final String MAKERS = "Philips Hue  ·  LIFX  ·  WiZ  ·  Shelly  ·  WLED  ·  TP-Link Kasa  ·  Home Assistant";

    private static final class Tile {
        SmartHome.Device d;   // null: Add Accessory, or a printer
        HomeStore.Accessory p;   // a printer: only read (Printer), never switched
        String name = "", state = "", room = "", full = "";   // `name` and `state` are cut to the tile, `full` is its whole name
        float x, y;           // its place on the page, before scrolling
        boolean on, away;
        Spring lit, focus;
        int section;
    }

    private final Activity activity;
    private final SmartHome.Bridge bridge;
    private final List<Tile> tiles = new ArrayList<>();
    private final Map<String, Tile> kept = new HashMap<>();   // by fixture: their springs outlive a new layout
    private String[] headers = new String[0];
    private float[] headerY = new float[0];
    private String title = "", summary = "", emptyTitle = "", emptyLine = "", addWord = "";
    private float k = 1, page;
    private int index, generation = -1;
    private boolean focused, bumped, running, reading;
    private long lastNanos;
    private final Spring scroll = new Spring(Spring.SPATIAL_SCROLL, 0).px(), bump = new Spring(Spring.BOUNDARY_BUMP, 0).px(),
            press = new Spring(Spring.MICRO_PRESS, 1);

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG), shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Shadows shadows = new Shadows();
    private TextPaint titleP, sumP, headP, nameP, stateP;
    private float titleCap, sumCap, headCap, nameCap, stateCap;

    AccessoryGrid(Context c) {
        super(c);
        activity = (Activity) c;
        bridge = SmartHome.get(c);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeCap(Paint.Cap.ROUND);
        shadow.setColor(0xFF000000);
        setWillNotDraw(false);
    }

    // MARK: - What HomeView calls

    @Override void tabShown() {
        build();
        if (!focused) {
            index = 0;
            aim(true);
        }
        removeCallbacks(again);
        postDelayed(again, REFRESH_MS);
    }

    private final Runnable again = new Runnable() {
        @Override public void run() {
            if (getAlpha() < 0.01f || !isShown()) return;   // another tab or app is up: tabShown starts it again
            refresh();
            removeCallbacks(this);
            postDelayed(this, REFRESH_MS);
        }
    };

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        removeCallbacks(again);
        if (visibility == VISIBLE) postDelayed(again, REFRESH_MS);
    }

    @Override void setFocused(boolean f) {
        focused = f;
        if (!f) {
            index = 0;   // coming back down starts at the top, where the tab bar is
            scroll.target = 0;
        }
        aim(false);
        if (f) speak();
    }

    @Override boolean move(int dx, int dy) {
        bumped = false;
        if (tiles.isEmpty()) return false;
        Tile from = tiles.get(index);
        int best = -1;
        float bestScore = Float.MAX_VALUE;
        for (int i = 0; i < tiles.size(); i++) {
            Tile t = tiles.get(i);
            float ddx = (t.x - from.x) * dx, ddy = (t.y - from.y) * dy;
            if (i == index || dx != 0 && (ddx < 1 || Math.abs(t.y - from.y) > 1) || dy != 0 && ddy < 1) continue;
            // ↓ and ↑: the next row, then the tile most nearly under this one.
            float score = dx != 0 ? ddx : ddy * 100 + Math.abs(t.x - from.x);
            if (score < bestScore) {
                bestScore = score;
                best = i;
            }
        }
        if (best < 0) {
            if (dy < 0) return false;
            bumped = true;
            bump.impulse((dx != 0 ? dx : dy) * Spring.BUMP_VELOCITY);
            bumpX = dx != 0;
            Click.boundary();
            kick();
            return true;
        }
        index = best;
        aim(false);
        speak();
        return true;
    }

    private boolean bumpX;

    @Override boolean bumped() {
        return bumped;
    }

    @Override void toggle() {
        if (tiles.isEmpty()) return;
        press.snap(0.96f);
        press.target = 1;
        Tile t = tiles.get(index);
        if (t.p != null) {   // a printer has nothing to switch: OK says what it has left
            Printer.Status s = Printer.last(t.p.id);
            StringBuilder b = new StringBuilder(t.full).append(": ").append(t.state);
            if (s != null) for (String[] ink : Printer.inks(s)) b.append("  ·  ").append(ink[0]).append(' ').append(ink[1]);
            Pill.show(getContext(), b.toString());
            return;
        }
        if (t.d == null) {
            add();
            return;
        }
        boolean want = !t.on, was = t.on;
        show(t, want, false);
        speak();
        SmartHome.Device d = t.d;
        bridge.set(d, want, (device, ok) -> {
            Tile now = kept.get(d.fixture);
            if (now == null) return;
            show(now, ok ? d.on : was, !ok);
            if (!ok) Pill.show(getContext(), now.full + ": " + SmartHome.says(d.problem));
        });
        kick();
    }

    @Override boolean holdable() {
        return !tiles.isEmpty() && tiles.get(index) != addTile && mayChange();
    }

    @Override void hold() {
        AccessorySheet.open(activity, key(tiles.get(index)), this::changed);
    }

    private void add() {
        if (!mayChange()) {
            Pill.show(getContext(), Ui.tr("Only the manager’s profile can set this up."));
            return;
        }
        AccessorySheet.add(activity, this::changed);
    }

    /** Adding, naming and removing are the manager's; everyone may switch what's here, as with a switch on the wall. */
    private boolean mayChange() {
        return ProfileManager.current(getContext()).manager();
    }

    private void changed() {
        build();
        refresh();
    }

    @Override void refresh() {
        if (SmartHome.store(getContext()).reload() || generation != Ui.generation || tiles.isEmpty()) build();
        readPrinters();
        if (reading) return;
        int[] left = {bridge.devices().size()};
        reading = left[0] > 0;
        if (!reading) return;
        bridge.refresh((d, ok) -> {
            if (--left[0] <= 0) reading = false;
            Tile t = kept.get(d.fixture);
            if (t != null) show(t, d.on, !ok);
        });
    }

    private volatile boolean readingPrinters;

    private void readPrinters() {
        List<Tile> printers = new ArrayList<>();
        for (Tile t : tiles) if (t.p != null) printers.add(t);
        if (readingPrinters || printers.isEmpty()) return;
        readingPrinters = true;
        new Thread(() -> {
            for (Tile t : printers) {
                boolean ok = Printer.refresh(t.p) != null;
                post(() -> show(t, false, !ok));
            }
            readingPrinters = false;
        }, "printers").start();
    }

    private static String key(Tile t) {
        return t.p != null ? t.p.fixture() : t.d.fixture;
    }

    // MARK: - Laying out

    private void build() {
        Context c = getContext();
        generation = Ui.generation;
        Map<String, String> rooms = SmartHome.rooms(c);
        List<SmartHome.Device> all = bridge.devices();
        String was = index < tiles.size() && tiles.get(index) != addTile ? key(tiles.get(index)) : null;
        List<HomeStore.Accessory> printers = new ArrayList<>();
        for (HomeStore.Accessory a : SmartHome.store(c).accessories()) if (a.show.equals(HomeStore.PRINTER)) printers.add(a);
        tiles.clear();
        List<String> heads = new ArrayList<>(), ids = new ArrayList<>(rooms.keySet());
        ids.add(null);   // without a room: last
        Map<String, Tile> fresh = new HashMap<>();
        for (String id : ids) {
            boolean any = false;
            for (SmartHome.Device d : all) {
                String room = d.fixture.split("\\.", 2)[0];
                if (id == null ? rooms.containsKey(room) : !room.equals(id)) continue;
                if (!any) heads.add(id != null ? rooms.get(id) : rooms.isEmpty() ? "" : Ui.tr("Other"));
                any = true;
                Tile t = kept.get(d.fixture);
                if (t == null) {
                    t = new Tile();
                    t.on = d.known && d.on;
                    t.lit = new Spring(Spring.ROOM_FADE, t.on && d.problem.isEmpty() ? 1 : 0);
                    t.focus = new Spring(Spring.SNAPPY_FOCUS, 0);
                }
                t.d = d;
                t.section = heads.size() - 1;
                t.room = id == null ? "" : rooms.get(id);
                t.name = t.full = SmartHome.name(c, d.fixture)[1];
                t.away = d.known && !d.reachable || !d.problem.isEmpty();
                t.lit.target = t.on && !t.away ? 1 : 0;
                t.state = state(t);
                fresh.put(d.fixture, t);
                tiles.add(t);
            }
            for (HomeStore.Accessory a : printers) {
                String fixture = a.fixture(), room = fixture.split("\\.", 2)[0];
                if (id == null ? rooms.containsKey(room) : !room.equals(id)) continue;
                if (!any) heads.add(id != null ? rooms.get(id) : rooms.isEmpty() ? "" : Ui.tr("Other"));
                any = true;
                Tile t = kept.get(fixture);
                if (t == null) {
                    t = new Tile();
                    t.lit = new Spring(Spring.ROOM_FADE, 0);
                    t.focus = new Spring(Spring.SNAPPY_FOCUS, 0);
                }
                t.p = a;
                t.section = heads.size() - 1;
                t.room = id == null ? "" : rooms.get(id);
                t.name = t.full = a.name;
                t.state = state(t);
                fresh.put(fixture, t);
                tiles.add(t);
            }
        }
        kept.clear();
        kept.putAll(fresh);
        Tile plus = addTile == null ? addTile = new Tile() : addTile;
        if (plus.lit == null) {
            plus.lit = new Spring(Spring.ROOM_FADE, 0);
            plus.focus = new Spring(Spring.SNAPPY_FOCUS, 0);
        }
        plus.name = addWord = Ui.tr("Add Accessory");
        plus.section = Math.max(0, heads.size() - 1);
        tiles.add(plus);
        headers = heads.toArray(new String[0]);
        headerY = new float[headers.length];
        float y = FIRST, x = 0;
        int section = -1, col = 0;
        for (Tile t : tiles) {
            if (t.section != section && t.section < headers.length) {
                if (section >= 0) y += TILE_H + SECTION_GAP;
                section = t.section;
                headerY[section] = y;
                if (!headers[section].isEmpty()) y += HEADER;
                col = 0;
            } else if (col == COLS) {
                y += TILE_H + GAP;
                col = 0;
            }
            t.x = X + col++ * (TILE_W + GAP);
            t.y = y;
        }
        page = y + TILE_H;
        title = Ui.tr("Home");
        emptyTitle = Ui.tr("Your Home, on Your TV");
        emptyLine = Ui.tr("Add your lights and plugs, then turn them on and off from the sofa.");
        index = Math.min(index, tiles.size() - 1);
        if (was != null) for (int i = 0; i < tiles.size(); i++) if (tiles.get(i) != addTile && key(tiles.get(i)).equals(was)) index = i;
        fit();
        summarize();
        aim(false);
    }

    private Tile addTile;

    /** The names cut to their tiles, once, so drawing doesn't measure. */
    private void fit() {
        if (nameP == null) return;
        float room = (TILE_W - TEXT_X - PAD) * k;
        for (Tile t : tiles) {
            t.name = TextUtils.ellipsize(t == addTile ? addWord : t.full, nameP, room, TextUtils.TruncateAt.END).toString();
            t.state = t == addTile ? "" : TextUtils.ellipsize(state(t), stateP, room, TextUtils.TruncateAt.END).toString();
        }
        for (int i = 0; i < headers.length; i++) headers[i] = TextUtils.ellipsize(headers[i], headP, (1920 - 2 * X) * k, TextUtils.TruncateAt.END).toString();
    }

    private static String state(Tile t) {
        if (t.p != null) {
            Printer.Status s = Printer.last(t.p.id);
            return s != null ? s.line() : t.away ? Ui.tr("Not responding") : "…";
        }
        if (t.away) return t.d.problem.equals(HomeDrivers.SIGN_IN) ? Ui.tr("Connect again") : Ui.tr("Not responding");
        if (!t.d.known) return "…";
        if (!t.on) return Ui.tr("Off");
        return t.d.dims && t.d.level > 0 ? percent(t.d.level) : Ui.tr("On");
    }

    /** "80 %", "80%", "%80": as the language writes it. */
    static String percent(int n) {
        return java.text.NumberFormat.getPercentInstance(Ui.locale()).format(n / 100.0);
    }

    private void show(Tile t, boolean on, boolean away) {
        t.on = on;
        t.away = away;
        t.lit.target = on && !away ? 1 : 0;
        String s = state(t);
        t.state = stateP == null ? s : TextUtils.ellipsize(s, stateP, (TILE_W - TEXT_X - PAD) * k, TextUtils.TruncateAt.END).toString();
        summarize();
        kick();
    }

    private void summarize() {
        int lights = 0, plugs = 0, away = 0;
        for (Tile t : tiles) {
            if (t.d == null) continue;
            if (t.away) away++;
            else if (t.on && t.d.light) lights++;
            else if (t.on) plugs++;
        }
        StringBuilder b = new StringBuilder();
        if (lights > 0) b.append(Ui.plural("plural|one:{n} light on|other:{n} lights on", lights));
        if (plugs > 0) b.append(b.length() > 0 ? "  ·  " : "").append(Ui.plural("plural|one:{n} plug on|other:{n} plugs on", plugs));
        if (b.length() == 0) b.append(Ui.tr("Everything is off"));
        if (away > 0) b.append("  ·  ").append(Ui.trf("{n} not responding", "n", away));
        summary = b.toString();
    }

    private void speak() {
        Tile t = tiles.get(index);
        if (t == addTile) Spoken.say(this, addWord);
        else Spoken.say(this, t.full + (t.room.isEmpty() ? "" : ", " + t.room) + ", " + t.state);
    }

    /** The focus and the scroll follow `index`. */
    private void aim(boolean snap) {
        if (tiles.isEmpty()) return;
        for (int i = 0; i < tiles.size(); i++) tiles.get(i).focus.target = focused && i == index ? 1 : 0;
        Tile t = tiles.get(index);
        float top = t.section < headerY.length && t.y - headerY[t.section] < TILE_H ? headerY[t.section] : t.y, want = scroll.target / k;
        if (t.y + TILE_H + 30 - want > BOTTOM) want = t.y + TILE_H + 30 - BOTTOM;
        if (top - 30 - want < FIRST - 80) want = top - 30 - (FIRST - 80);
        if (t.y <= tiles.get(0).y + 1) want = 0;   // the first row: the title too
        scroll.target = Math.max(0, Math.min(Math.max(0, page + 30 - BOTTOM), want)) * k;
        if (snap) {
            scroll.snap(scroll.target);
            for (Tile x : tiles) x.focus.snap(x.focus.target);
        }
        kick();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        k = w / 1920f;
        titleP = new TextPaint(Ui.text(Ui.displayBold, Ui.TITLE_L * k, 0xFFFFFFFF));
        sumP = new TextPaint(Ui.text(Ui.regular, Ui.BODY * k, 0xD9FFFFFF));
        headP = new TextPaint(Ui.text(Ui.displaySemibold, 32 * k, 0xFFFFFFFF));
        nameP = new TextPaint(Ui.text(Ui.semibold, Ui.BODY * k, 0xFFFFFFFF));
        stateP = new TextPaint(Ui.text(Ui.regular, Ui.CAPTION * k, 0xFFFFFFFF));
        titleCap = Ui.cap(titleP);
        sumCap = Ui.cap(sumP);
        headCap = Ui.cap(headP);
        nameCap = Ui.halfCap(nameP);
        stateCap = Ui.halfCap(stateP);
        shadow.setMaskFilter(Ui.LEGACY ? null : new BlurMaskFilter(28 * k, BlurMaskFilter.Blur.NORMAL));
        for (String s : new String[] {"lightbulb", "power", "printer"}) Symbols.warm(getContext(), s, ICON * 0.5f * k);
        build();
        aim(true);
    }

    // MARK: - Motion

    private void kick() {
        invalidate();
        if (running) return;
        running = true;
        lastNanos = 0;
        Choreographer.getInstance().postFrameCallback(this);
    }

    @Override public void doFrame(long nanos) {
        float dt = lastNanos == 0 ? 1 / 60f : (nanos - lastNanos) / 1e9f;
        lastNanos = nanos;
        boolean moving = scroll.step(dt) | bump.step(dt) | press.step(dt);
        for (int i = 0; i < tiles.size(); i++) {
            Tile t = tiles.get(i);
            moving |= t.lit.step(dt) | t.focus.step(dt);
        }
        invalidate();
        running = moving && isAttachedToWindow();
        if (running) Choreographer.getInstance().postFrameCallback(this);
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(again);
        Choreographer.getInstance().removeFrameCallback(this);
        running = false;
    }

    // MARK: - Drawing

    @Override protected void onDraw(Canvas c) {
        if (nameP == null || tiles.isEmpty()) return;
        if (tiles.size() == 1) {
            drawEmpty(c);
            return;
        }
        float s = scroll.value;
        float a = fade(TITLE_Y * k - s);
        if (a > 0.01f) {
            titleP.setAlpha(Math.round(255 * a));
            Rtl.text(c, title, X * k, TITLE_Y * k - s + titleCap, titleP);
            sumP.setAlpha(Math.round(0xD9 * a));
            Rtl.text(c, summary, X * k, (TITLE_Y + 62) * k - s + sumCap, sumP);
        }
        for (int i = 0; i < headers.length; i++) {
            float y = headerY[i] * k - s;
            a = fade(y);
            if (a < 0.01f || y > getHeight()) continue;
            headP.setAlpha(Math.round(255 * a));
            Rtl.text(c, headers[i], X * k, y + 8 * k + headCap, headP);
        }
        for (int i = 0; i < tiles.size(); i++) if (i != index) drawTile(c, tiles.get(i), s);
        drawTile(c, tiles.get(index), s);   // last: it lifts over its neighbours
    }

    /** What scrolls up under the tab bar fades before it gets there. */
    private float fade(float top) {
        return Ui.clamp((top - (FADE_TOP - 40) * k) / (40 * k));
    }

    private void drawTile(Canvas c, Tile t, float s) {
        float y = t.y * k - s, h = TILE_H * k, w = TILE_W * k, x = t.x * k, a = fade(y), f = Ui.clamp(t.focus.value);
        if (a < 0.01f || y > getHeight()) return;
        float lit = Ui.clamp(t.lit.value), scale = 1 + (LIFT - 1) * t.focus.value;
        if (t == tiles.get(index)) {
            scale *= press.value;
            if (bumpX) x += Spring.rubber(bump.value);
            else y += Spring.rubber(bump.value);
        }
        int save = c.save();
        c.scale(scale, scale, x + w / 2, y + h / 2);
        r.set(x, y, x + w, y + h);
        float radius = Ui.TILE_R * 1.15f * k;
        if (f > 0.01f) {
            r.offset(0, 12 * k);
            if (Ui.LEGACY) {
                shadow.setAlpha(Math.round(90 * f * a));
                shadows.draw(c, r, radius, 28 * k, shadow);
            } else {
                shadow.setAlpha(Math.round(110 * f * a));
                c.drawRoundRect(r, radius, radius, shadow);
            }
            r.offset(0, -12 * k);
        }
        fill.setColor(Ui.alpha(blend(OFF, LIT, lit), a));
        c.drawRoundRect(r, radius, radius, fill);
        edge.setStrokeWidth(Math.max(1, 1.5f * k));
        edge.setColor(Ui.alpha(0xFFFFFFFF, (1 - lit) * 0.16f * a));
        c.drawRoundRect(r, radius, radius, edge);
        if (f > 0.01f) {   // the focus: a white ring just outside, which shows around a white tile too
            float out = 8 * k;
            edge.setStrokeWidth(4 * k);
            edge.setColor(Ui.alpha(0xFFFFFFFF, f * a));
            r.inset(-out, -out);
            c.drawRoundRect(r, radius + out, radius + out, edge);
        }
        float cx = x + (PAD + ICON / 2) * k, cy = y + h / 2, dim = t.away ? 0.55f : 1;
        boolean light = t.p == null && (t.d == null || t.d.light);
        fill.setColor(Ui.alpha(blend(0x2EFFFFFF, light ? AMBER : BLUE, lit), a));
        c.drawCircle(cx, cy, ICON / 2 * k, fill);
        if (t == addTile) plus(c, cx, cy, 13 * k, 4.5f * k, a);
        else Symbols.draw(getContext(), c, t.p != null ? "printer" : light ? "lightbulb" : "power", cx, cy, ICON * 0.5f * k, Ui.alpha(0xFFFFFFFF, a * dim));
        float tx = x + TEXT_X * k;
        nameP.setColor(Ui.alpha(blend(0xFFFFFFFF, INK, lit), a));
        if (t == addTile) {
            Rtl.text(c, t.name, tx, cy + nameCap, nameP);
        } else {
            Rtl.text(c, t.name, tx, y + h * 0.36f + nameCap, nameP);
            stateP.setColor(Ui.alpha(blend(0xCCFFFFFF, 0xB31C1C1E, lit), a));
            Rtl.text(c, t.state, tx, y + h * 0.66f + stateCap, stateP);
        }
        c.restoreToCount(save);
    }

    private void plus(Canvas c, float cx, float cy, float arm, float width, float a) {
        edge.setStrokeWidth(width);
        edge.setColor(Ui.alpha(0xFFFFFFFF, a));
        c.drawLine(cx - arm, cy, cx + arm, cy, edge);
        c.drawLine(cx, cy - arm, cx, cy + arm, edge);
    }

    private void drawEmpty(Canvas c) {
        float cx = getWidth() / 2f, f = Ui.clamp(tiles.get(0).focus.value);
        fill.setColor(0x33FFFFFF);
        c.drawCircle(cx, 372 * k, 74 * k, fill);
        Symbols.draw(getContext(), c, "lightbulb", cx, 372 * k, 72 * k, 0xFFFFFFFF);
        titleP.setAlpha(255);
        Rtl.text(c, emptyTitle, cx - titleP.measureText(emptyTitle) / 2, 506 * k + titleCap, titleP);
        sumP.setAlpha(0xE6);
        Rtl.text(c, emptyLine, cx - sumP.measureText(emptyLine) / 2, 586 * k + sumCap, sumP);
        stateP.setColor(0x99FFFFFF);
        Rtl.text(c, MAKERS, cx - stateP.measureText(MAKERS) / 2, 806 * k + stateCap, stateP);
        float w = nameP.measureText(addWord) + 140 * k, h = 84 * k, y = 668 * k, scale = (1 + 0.05f * tiles.get(0).focus.value) * press.value;
        int save = c.save();
        c.scale(scale, scale, cx, y + h / 2);
        r.set(cx - w / 2 + (bumpX ? Spring.rubber(bump.value) : 0), y, cx + w / 2 + (bumpX ? Spring.rubber(bump.value) : 0), y + h);
        fill.setColor(blend(0x40FFFFFF, 0xFFFFFFFF, f));   // the white platter with ink: the focus, as everywhere
        c.drawRoundRect(r, h / 2, h / 2, fill);
        int ink = blend(0xFFFFFFFF, INK, f);
        edge.setStrokeWidth(4 * k);
        edge.setColor(ink);
        float px = r.left + 52 * k, arm = 11 * k;
        c.drawLine(px - arm, r.centerY(), px + arm, r.centerY(), edge);
        c.drawLine(px, r.centerY() - arm, px, r.centerY() + arm, edge);
        nameP.setColor(ink);
        Rtl.text(c, addWord, r.left + 88 * k, r.centerY() + nameCap, nameP);
        c.restoreToCount(save);
    }

    private static int blend(int a, int b, float f) {
        return Math.round(((a >>> 24) * (1 - f)) + (b >>> 24) * f) << 24
                | Math.round(((a >> 16 & 255) * (1 - f)) + (b >> 16 & 255) * f) << 16
                | Math.round(((a >> 8 & 255) * (1 - f)) + (b >> 8 & 255) * f) << 8
                | Math.round(((a & 255) * (1 - f)) + (b & 255) * f);
    }
}
