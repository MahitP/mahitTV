package dev.mahit.tv;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Choreographer;
import android.view.KeyEvent;
import android.view.PixelCopy;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Holding OK on an app: the context menu an iPad shows on a long press. The home screen blurs, the app stays sharp and
 * lifted where it is, and a glass menu opens beside it (above it on the Dock, below it near the top): Edit Home
 * Screen (moves it) nearest the app, App Info, Require Passcode (App Lock), Remove App (red) farthest. Remove asks first
 * ("Delete “Netflix”?", Delete / Cancel); apps that came with the TV have no Remove row. A folder gets Edit Home Screen;
 * Kids mode only Hide on a show's poster; another TV's offer only Not Now. ↑ ↓ move, OK picks, Back closes (from the question, back to the menu).
 * While an app is lifted to be moved, Play/Pause (or holding OK) opens it with tvOS 9.2's moves instead (`showMove`):
 * New Folder, Move to “a folder” for each folder, Move to All Apps out of a folder, and Cancel (back to moving).
 * The screen is copied once when it opens (PixelCopy: a blurred 96 × 54 one, and the app's tile as it's drawn); frames
 * only move springs (no allocation in doFrame or onDraw).
 */
final class AppMenuView extends View implements Choreographer.FrameCallback {
    static final int MOVE = 1, INFO = 2, DELETE = 3, CANCEL = 4, HIDE = 5, LOCK = 6, NEW_FOLDER = 7, MOVE_OUT = 8, NOT_NOW = 9;
    /** Move to the folder `MOVE_TO + i` (showMove's `into`). */
    static final int MOVE_TO = 100;

    interface Listener {
        /** A row was picked: MOVE, INFO, LOCK, HIDE, DELETE once the question was answered; NEW_FOLDER, MOVE_TO + i, MOVE_OUT; NOT_NOW. */
        void onChoice(int action, HomeApps.Item it);

        /** The menu is gone. */
        void onGone();
    }

    private static final float ROW_H = 72, PAD = 12, RADIUS = Ui.PANEL_R, INSET = 10, GAP = 22, EDGE = 56, MIN_W = 440;
    private static final int INK = 0xFF1C1C1E, WHITE = 0xFFFFFFFF, RED_NIGHT = 0xFFFF453A, RED_DAY = 0xFFD70015;

    private final Activity activity;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Spring appear = new Spring(Spring.SHEET_OPEN, 0), focus = new Spring(Spring.SNAPPY_FOCUS, 0);
    private final Spring press = new Spring(Spring.MICRO_PRESS, 0), morph = new Spring(Spring.SHEET_OPEN, 0);
    private final List<Integer> rows = new ArrayList<>();
    private final List<String> labels = new ArrayList<>();
    private HomeApps.Item item;
    private boolean night = true, posted, leaving, asking, deletable, kids, locked, lockable, above, ready, moving, newFolder, out, offer;
    private final List<String> into = new ArrayList<>();
    private int index, pending, generation;
    private long lastNanos;
    private String title = "", message = "";

    private Bitmap blurred, lifted;
    private final RectF anchor = new RectF(), panel = new RectF(), rowRect = new RectF(), screen = new RectF();
    private float anchorRadius;
    private float w, h, k = 1;
    private final Path panelPath = new Path(), iconPath = new Path();
    private final Paint image = new Paint(Paint.FILTER_BITMAP_FLAG), veil = new Paint();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG), pill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tile = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix tileMatrix = new Matrix();
    private Paint rowPaint, centerPaint, titlePaint, messagePaint;

    AppMenuView(Activity a, Listener listener) {
        super(a);
        activity = a;
        this.listener = listener;
        setFocusable(false);
        setVisibility(GONE);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        rim.setStyle(Paint.Style.STROKE);
    }

    boolean showing() {
        return getVisibility() == VISIBLE;
    }

    /**
     * The menu for `it` (an app or a folder), drawn from `at`, its tile on screen as focused (radius `radius`).
     * `deletable`: Remove can run (HomeMode.mayUninstall). `lockable`: App Lock can lock it, and `locked` says it is.
     * `kids`: Kids mode, only Hide (on a show's poster).
     */
    void show(HomeApps.Item it, RectF at, float radius, boolean deletable, boolean lockable, boolean locked, boolean kids) {
        moving = offer = false;
        this.deletable = deletable;
        this.lockable = lockable;
        this.locked = locked;
        this.kids = kids;
        present(it, at, radius);
    }

    /**
     * The moves for `it`, lifted and drawn at `at`: New Folder (`newFolder`), Move to each of `into` (folder names),
     * Move to All Apps (`out`: it came out of a folder), Cancel.
     */
    /** Another TV's offer on the home screen (Continue on any TV), drawn from `at`: only Not Now. */
    void showOffer(HomeApps.Item it, RectF at, float radius) {
        moving = deletable = lockable = locked = kids = false;
        offer = true;
        present(it, at, radius);
    }

    void showMove(HomeApps.Item it, RectF at, float radius, boolean newFolder, List<String> into, boolean out) {
        moving = true;
        offer = false;
        this.newFolder = newFolder;
        this.into.clear();
        this.into.addAll(into);
        this.out = out;
        deletable = lockable = locked = kids = false;
        present(it, at, radius);
    }

    private void present(HomeApps.Item it, RectF at, float radius) {
        item = it;
        anchor.set(at);
        anchorRadius = radius;
        night = Wallpaper.dark(Prefs.wallpaper(), HomeData.get(getContext()).isNight(System.currentTimeMillis()));
        leaving = false;
        appear.tune(Spring.SHEET_OPEN);
        appear.snap(0);
        appear.target = 0;   // opens once the screen is copied (capture)
        morph.snap(0);
        menu();
        setVisibility(VISIBLE);
        bringToFront();
        capture();
        Click c = Click.current();
        if (c != null) c.sheet(true, 0.5f);   // after the hold's snap: a whoosh, no ping (audit 5.5)
        announceForAccessibility(it.label + ". " + labels.get(index));
    }

    /**
     * Copies the screen (the menu draws nothing yet): blurred whole, and the app's tile sharp. Three frames on, so the
     * tile the hold pressed in is drawn back at its focused size (HomeView.hold) and the copy has none of the Dock.
     */
    private void capture() {
        final int gen = ++generation;
        ready = false;
        pending = 2;
        if (blurred != null) blurred.recycle();
        if (lifted != null) lifted.recycle();
        blurred = lifted = null;
        main.postDelayed(() -> { if (gen == generation && !leaving) copy(gen); }, 50);
        main.postDelayed(() -> { if (gen == generation && !ready) { pending = 0; open(); } }, 450);
    }

    private void copy(final int gen) {
        ScreenBlur.capture(activity, main, b -> {
            if (gen != generation) { if (b != null) b.recycle(); return; }
            blurred = b;
            captured(gen);
        });
        Rect src = new Rect(Math.round(anchor.left), Math.round(anchor.top), Math.round(anchor.right), Math.round(anchor.bottom));
        if (Rtl.on) src.set(Math.round(w - anchor.right), src.top, Math.round(w - anchor.left), src.bottom);   // the window is mirrored
        src.intersect(0, 0, Math.round(w), Math.round(h));
        if (src.width() < 2 || src.height() < 2) {
            captured(gen);
        } else {
            final Bitmap b = Bitmap.createBitmap(src.width(), src.height(), Bitmap.Config.ARGB_8888);
            try {
                PixelCopy.request(activity.getWindow(), src, b, result -> {
                    if (gen != generation || result != PixelCopy.SUCCESS) b.recycle();
                    else lifted = b;
                    if (gen == generation) captured(gen);
                }, main);
            } catch (RuntimeException e) {   // a TV that can't copy its window: the menu over a dark veil
                b.recycle();
                captured(gen);
            }
        }
    }

    private void captured(int gen) {
        if (gen == generation && --pending <= 0) open();
    }

    private void open() {
        if (ready || leaving) return;
        ready = true;
        setTileShader();
        appear.target = 1;
        wake();
    }

    private void menu() {
        asking = false;
        rows.clear();
        boolean app = item.kind == HomeApps.APP && item.pkg != null;
        if (moving) {   // nearest the app: New Folder, then the folders, out of this one, and Cancel farthest
            if (newFolder) rows.add(NEW_FOLDER);
            for (int i = 0; i < into.size(); i++) rows.add(MOVE_TO + i);
            if (out) rows.add(MOVE_OUT);
            rows.add(CANCEL);
        } else if (offer) {
            rows.add(NOT_NOW);
        } else if (kids) {
            rows.add(HIDE);
        } else {
            rows.add(MOVE);   // nearest the app, as Edit Home Screen is
            if (app) rows.add(INFO);
            if (app && lockable) rows.add(LOCK);
            if (app && deletable) rows.add(DELETE);
        }
        title = message = "";
        layout();
        index = above ? rows.size() - 1 : 0;   // the row next to the app
        focus.snap(index);
        invalidate();
    }

    private void ask() {
        asking = true;
        rows.clear();
        rows.add(DELETE);
        rows.add(CANCEL);
        title = Ui.trf("Delete “{app}”?", "app", item.label != null ? item.label : "");
        message = Ui.tr("Deleting this app also deletes its data.");
        layout();
        index = 1;   // Cancel first, as iOS does: a stray OK deletes nothing
        focus.snap(index);
        morph.snap(0);
        morph.target = 1;
        announceForAccessibility(title + " " + message);
        invalidate();
    }

    /** Rows top to bottom: above the app the list turns over, so Edit Home Screen stays next to it. */
    private int rowAt(int i) {
        return asking || !above ? rows.get(i) : rows.get(rows.size() - 1 - i);
    }

    private String label(int row) {
        if (row >= MOVE_TO) return Ui.trf("Move to “{folder}”", "folder", into.get(row - MOVE_TO));
        switch (row) {
            case NEW_FOLDER: return Ui.tr("New Folder");
            case MOVE_OUT: return Ui.tr("Move to All Apps");
            case MOVE: return Ui.tr("Edit Home Screen");
            case INFO: return Ui.tr("App Info");
            case LOCK: return locked ? Ui.tr("Don’t Require Passcode") : Ui.tr("Require Passcode");
            case HIDE: return Ui.tr("Hide from Continue Watching");
            case NOT_NOW: return Ui.tr("Not Now");
            case DELETE: return asking ? Ui.tr("Delete") : Ui.tr("Remove App");
            default: return Ui.tr("Cancel");
        }
    }

    private static int blend(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * t);
        int g = Math.round(((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * t);
        int bl = Math.round((a & 255) + ((b & 255) - (a & 255)) * t);
        return 0xFF000000 | r << 16 | g << 8 | bl;
    }

    // MARK: - Keys

    boolean onKey(KeyEvent e) {
        if (leaving) return true;
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN, first = down && e.getRepeatCount() == 0;
        Click c = Click.current();
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (down) {
                    int next = index + (code == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1);
                    if (next < 0 || next >= rows.size()) {
                        Click.boundary();
                    } else {
                        index = next;
                        if (c != null) c.move();
                        announceForAccessibility(labels.get(index));
                    }
                }
                break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                if (first) pick();
                break;
            case KeyEvent.KEYCODE_BACK:
                if (!down && !e.isCanceled()) {
                    if (asking) menu(); else close();
                }
                break;
            default:
                break;
        }
        wake();
        return !e.isSystem() || code == KeyEvent.KEYCODE_BACK;
    }

    private void pick() {
        int row = rowAt(index);
        press.snap(1);
        press.target = 0;
        Click c = Click.current();
        if (row == CANCEL) {
            if (c != null) c.move();
            if (moving) close();   // back to moving it
            else menu();
            return;
        }
        if (row == DELETE && !asking) {
            if (c != null) c.open();
            ask();
            return;
        }
        if (c != null) c.open();
        HomeApps.Item it = item;
        close();
        listener.onChoice(row, it);
    }

    /** Gone, nothing picked (or after a pick). */
    void close() {
        if (!showing() || leaving) return;
        leaving = true;
        ++generation;   // a copy still on its way is dropped
        Click c = Click.current();
        if (c != null) c.sheet(false, 0.5f);
        appear.tune(Spring.SHEET_CLOSE);
        appear.target = 0;
        wake();
    }

    // MARK: - Frames

    private void wake() {
        if (posted || !showing()) return;
        posted = true;
        lastNanos = 0;
        Choreographer.getInstance().postFrameCallback(this);
    }

    @Override public void doFrame(long frameTimeNanos) {
        posted = false;
        if (!showing()) return;
        float dt = lastNanos == 0 ? 1 / 60f : Math.min(1 / 30f, (frameTimeNanos - lastNanos) / 1e9f);
        lastNanos = frameTimeNanos;
        focus.target = index;
        boolean moving = appear.step(dt) | focus.step(dt) | press.step(dt) | morph.step(dt);
        invalidate();
        if (leaving && appear.settled() && appear.target == 0) {
            setVisibility(GONE);
            tile.setShader(null);
            if (blurred != null) blurred.recycle();
            if (lifted != null) lifted.recycle();
            blurred = lifted = null;
            listener.onGone();
            return;
        }
        if (moving) {
            posted = true;
            Choreographer.getInstance().postFrameCallback(this);
        }
    }

    // MARK: - Layout (never while drawing)

    @Override protected void onSizeChanged(int width, int height, int ow, int oh) {
        w = width;
        h = height;
        k = w / 1920f;
        screen.set(0, 0, w, h);
        rowPaint = Ui.text(Ui.regular, 30 * k, WHITE);
        centerPaint = Ui.text(Ui.regular, 30 * k, WHITE);
        centerPaint.setTextAlign(Paint.Align.CENTER);
        titlePaint = Ui.text(Ui.semibold, 29 * k, WHITE);
        titlePaint.setTextAlign(Paint.Align.CENTER);
        messagePaint = Ui.text(Ui.regular, 23 * k, WHITE);
        messagePaint.setTextAlign(Paint.Align.CENTER);
        stroke.setStrokeWidth(2.6f * k);
        rim.setStrokeWidth(1.5f * k);
        if (item != null) layout();
    }

    /** The panel beside the app: its leading edge lined up with the app's, above it when the app is low on screen. */
    private void layout() {
        above = anchor.centerY() > h * 0.45f;
        labels.clear();
        for (int i = 0; i < rows.size(); i++) labels.add(label(rowAt(i)));
        if (rowPaint == null) return;
        float text = 0;
        for (String s : labels) text = Math.max(text, (asking ? centerPaint : rowPaint).measureText(s));
        if (asking) text = Math.max(text, Math.max(titlePaint.measureText(title), messagePaint.measureText(message)));
        float pw = Math.min(w - 2 * EDGE * k, Math.max(MIN_W * k, text + (asking ? 80 : 150) * k));
        float head = asking ? 128 * k : 0;
        float ph = head + rows.size() * ROW_H * k + 2 * PAD * k;
        float top = above ? anchor.top - GAP * k - ph : anchor.bottom + GAP * k;
        top = Math.max(EDGE * k, Math.min(h - EDGE * k - ph, top));
        float left = anchor.left;
        if (left + pw > w - EDGE * k) left = anchor.right - pw;
        left = Math.max(EDGE * k, Math.min(w - EDGE * k - pw, left));
        panel.set(left, top, left + pw, top + ph);
        Corners.continuous(panelPath, pw, ph, RADIUS * k);
        fill.setShader(null);
        rim.setShader(new LinearGradient(0, 0, 0, ph, Ui.alpha(WHITE, night ? 0.32f : 0.75f), Ui.alpha(WHITE, night ? 0.08f : 0.3f),
                Shader.TileMode.CLAMP));
    }

    private void setTileShader() {
        Bitmap b = lifted;
        if (b == null) { tile.setShader(null); return; }
        BitmapShader s = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        tileMatrix.setScale(anchor.width() / b.getWidth(), anchor.height() / b.getHeight());
        tileMatrix.postTranslate(anchor.left, anchor.top);
        s.setLocalMatrix(tileMatrix);
        tile.setShader(s);
    }

    // MARK: - Drawing

    @Override protected void onDraw(Canvas c) {
        if (rowPaint == null || item == null || !ready && appear.value == 0) return;
        float v = Ui.clamp(appear.value);

        // The home screen behind, blurred (a dark veil where the TV couldn't copy it).
        Bitmap b = blurred;
        if (b != null && !b.isRecycled()) {
            image.setAlpha(Math.round(255 * v));
            Rtl.bitmap(c, b, null, screen, image);
            veil.setColor(Ui.alpha(0xFF000000, (night ? 0.22f : 0.1f) * v));
        } else {
            veil.setColor(Ui.alpha(0xFF000000, 0.55f * v));
        }
        c.drawRect(screen, veil);

        // The app, sharp, lifted a little where it was.
        if (tile.getShader() != null) {
            float s = 1 + 0.05f * appear.value;
            c.save();
            c.scale(s, s, anchor.centerX(), anchor.centerY());
            if (Build.VERSION.SDK_INT >= 28) {
                shadow.setColor(Ui.alpha(0xFF000000, 0.01f * v));
                shadow.setShadowLayer(34 * k, 0, 14 * k, Ui.alpha(0xFF000000, 0.45f * v));
                c.drawRoundRect(anchor, anchorRadius, anchorRadius, shadow);
            }
            tile.setAlpha(Math.round(255 * v));
            int turned = Rtl.picture(c, anchor.centerX());
            c.drawRoundRect(anchor, anchorRadius, anchorRadius, tile);
            c.restoreToCount(turned);
            c.restore();
        }

        // The glass panel, growing out of the corner next to the app.
        float grow = 0.3f + 0.7f * appear.value;
        float px = panel.left + (anchor.centerX() < panel.centerX() ? 0 : panel.width());
        float py = above ? panel.bottom : panel.top;
        c.save();
        c.scale(grow, grow, px, py);
        c.translate(panel.left, panel.top);
        if (Build.VERSION.SDK_INT >= 28) {
            shadow.setColor(Ui.alpha(0xFF000000, 0.01f * v));
            shadow.setShadowLayer(60 * k, 0, 24 * k, Ui.alpha(0xFF000000, 0.35f * v));
            c.drawPath(panelPath, shadow);
        }
        fill.setColor(Ui.alpha(night ? 0xFF282C36 : 0xFFF6F7FA, 0.985f * v));   // the open folder's card (Sheet's too)
        c.drawPath(panelPath, fill);
        rim.setAlpha(Math.round(255 * v));
        c.drawPath(panelPath, rim);
        c.translate(-panel.left, -panel.top);

        int ink = night ? WHITE : INK, red = night ? RED_NIGHT : RED_DAY;
        float a = v * (asking ? Ui.clamp(morph.value) : 1);
        float top = panel.top + PAD * k;
        if (asking) {
            titlePaint.setColor(Ui.alpha(ink, a));
            Rtl.text(c, title, panel.centerX(), top + 50 * k, titlePaint);
            messagePaint.setColor(Ui.alpha(ink, 0.7f * a));
            Rtl.text(c, message, panel.centerX(), top + 92 * k, messagePaint);
            top += 128 * k;
        }

        // The focus: a white platter that glides between the rows (tvOS), pressing in on OK.
        float left = panel.left + INSET * k, right = panel.right - INSET * k, step = ROW_H * k;
        float fy = top + focus.value * step, p = 1 - 0.03f * press.value;
        rowRect.set(left, fy + 3 * k, right, fy + step - 3 * k);
        c.save();
        c.scale(p, p, rowRect.centerX(), rowRect.centerY());
        float pr = rowRect.height() / 2;
        if (Build.VERSION.SDK_INT >= 28) {   // lifted off the light card, as tvOS's platter is
            shadow.setColor(Ui.alpha(0xFF000000, 0.01f * a));
            shadow.setShadowLayer(18 * k, 0, 6 * k, Ui.alpha(0xFF000000, (night ? 0.3f : 0.16f) * a));
            c.drawRoundRect(rowRect, pr, pr, shadow);
        }
        pill.setColor(Ui.alpha(0xFFFFFFFF, a));
        c.drawRoundRect(rowRect, pr, pr, pill);
        c.restore();

        for (int i = 0; i < rows.size(); i++) {
            int row = rowAt(i);
            float mid = top + i * step + step / 2;
            float on = Ui.clamp(1 - Math.abs(focus.value - i));
            int base = row == DELETE ? red : ink;
            int color = Ui.alpha(blend(base, row == DELETE ? RED_DAY : INK, on), a);
            if (asking) {
                centerPaint.setColor(color);
                Rtl.text(c, labels.get(i), panel.centerX(), mid + 10 * k, centerPaint);
                continue;
            }
            icon(c, row, panel.left + 46 * k, mid, color);
            rowPaint.setColor(color);
            Rtl.text(c, labels.get(i), panel.left + 86 * k, mid + 10 * k, rowPaint);
        }
        c.restore();
    }

    /** SF Symbols-like outlines, drawn as strokes so they stay crisp at any size: about 30 px, centred on (cx, cy). */
    private void icon(Canvas c, int row, float cx, float cy, int color) {
        float s = 15 * k;
        stroke.setColor(color);
        dot.setColor(color);
        if (row >= MOVE_TO || row == NEW_FOLDER) {   // folder (folder.badge.plus for New Folder)
            iconPath.reset();
            iconPath.moveTo(cx - s, cy + 0.72f * s);
            iconPath.lineTo(cx - s, cy - 0.72f * s);
            iconPath.lineTo(cx - 0.3f * s, cy - 0.72f * s);
            iconPath.lineTo(cx - 0.05f * s, cy - 0.45f * s);
            iconPath.lineTo(cx + s, cy - 0.45f * s);
            iconPath.lineTo(cx + s, cy + 0.72f * s);
            iconPath.close();
            c.drawPath(iconPath, stroke);
            if (row == NEW_FOLDER) {
                c.drawLine(cx - 0.36f * s, cy + 0.14f * s, cx + 0.36f * s, cy + 0.14f * s, stroke);
                c.drawLine(cx, cy - 0.22f * s, cx, cy + 0.5f * s, stroke);
            }
            return;
        }
        switch (row) {
            case MOVE_OUT:   // square.grid.2x2: All Apps
                for (int i = 0; i < 4; i++) {
                    float x = cx + (i % 2 == 0 ? -0.52f : 0.52f) * s, y = cy + (i < 2 ? -0.52f : 0.52f) * s;
                    rowRect.set(x - 0.38f * s, y - 0.38f * s, x + 0.38f * s, y + 0.38f * s);
                    c.drawRoundRect(rowRect, 0.14f * s, 0.14f * s, stroke);
                }
                break;
            case CANCEL:   // xmark
                c.drawLine(cx - 0.62f * s, cy - 0.62f * s, cx + 0.62f * s, cy + 0.62f * s, stroke);
                c.drawLine(cx + 0.62f * s, cy - 0.62f * s, cx - 0.62f * s, cy + 0.62f * s, stroke);
                break;
            case DELETE:   // minus.circle
                c.drawCircle(cx, cy, s, stroke);
                c.drawLine(cx - 0.5f * s, cy, cx + 0.5f * s, cy, stroke);
                break;
            case INFO:   // info.circle
                c.drawCircle(cx, cy, s, stroke);
                c.drawLine(cx, cy - 0.12f * s, cx, cy + 0.5f * s, stroke);
                c.drawCircle(cx, cy - 0.45f * s, 0.12f * s, dot);
                break;
            case LOCK: {   // lock (lock.open when it's locked: the row turns it off)
                rowRect.set(cx - 0.78f * s, cy - 0.12f * s, cx + 0.78f * s, cy + s);
                c.drawRoundRect(rowRect, 0.22f * s, 0.22f * s, stroke);
                float sx = locked ? cx + 0.95f * s : cx;
                rowRect.set(sx - 0.5f * s, cy - s, sx + 0.5f * s, cy);
                iconPath.reset();
                iconPath.moveTo(sx - 0.5f * s, cy - 0.12f * s);
                iconPath.arcTo(rowRect, 180, 180, false);
                iconPath.lineTo(sx + 0.5f * s, locked ? cy - 0.4f * s : cy - 0.12f * s);
                c.drawPath(iconPath, stroke);
                c.drawCircle(cx, cy + 0.42f * s, 0.13f * s, dot);
                break;
            }
            case NOT_NOW:
            case HIDE: {   // eye.slash
                rowRect.set(cx - s, cy - 0.62f * s, cx + s, cy + 0.62f * s);
                c.drawOval(rowRect, stroke);
                c.drawCircle(cx, cy, 0.28f * s, stroke);
                c.drawLine(cx - 0.85f * s, cy - 0.85f * s, cx + 0.85f * s, cy + 0.85f * s, stroke);
                break;
            }
            default: {   // apps.iphone: a phone with its grid of apps
                rowRect.set(cx - 0.66f * s, cy - s, cx + 0.66f * s, cy + s);
                c.drawRoundRect(rowRect, 0.28f * s, 0.28f * s, stroke);
                for (int r = 0; r < 3; r++) {
                    for (int col = 0; col < 2; col++) {
                        c.drawCircle(cx + (col == 0 ? -0.26f : 0.26f) * s, cy + (r - 1) * 0.5f * s, 0.11f * s, dot);
                    }
                }
                break;
            }
        }
    }
}
