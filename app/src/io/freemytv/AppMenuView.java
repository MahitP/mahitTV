package io.freemytv;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.Choreographer;
import android.view.KeyEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Holding OK on an app: a Liquid Glass menu, as a long press on an iPhone's icon. The app's card and name, then Open,
 * Move, App Info and Delete (red). Delete asks first ("Delete “Netflix”?", Delete / Cancel); a built-in app can't be
 * deleted, so its row is dimmed and says why. A folder gets Open and Move. ↑ ↓ move, OK picks, Back closes (from the
 * question, back to the menu). Measured on show; frames only move springs (no allocation in doFrame or onDraw).
 */
final class AppMenuView extends View implements Choreographer.FrameCallback {
    static final int OPEN = 0, MOVE = 1, INFO = 2, DELETE = 3, CANCEL = 4, HIDE = 5;

    interface Listener {
        /** A row was picked: OPEN, MOVE, HIDE, INFO, or DELETE once the question was answered. */
        void onChoice(int action, HomeApps.Item it);

        /** The menu is gone. */
        void onGone();
    }

    private static final float CARD_W = 600, RADIUS = 46, TILE_W = 176, TILE_H = 99, ROW_H = 76, ROW_GAP = 6, SIDE = 28;
    private static final int INK = 0xFF1C1C1E, WHITE = 0xFFFFFFFF, RED_NIGHT = 0xFFFF453A, RED_DAY = 0xFFD70015;

    private final Listener listener;
    private final Spring appear = new Spring(Spring.SHEET_OPEN, 0), focus = new Spring(Spring.SNAPPY_FOCUS, 0);
    private final Spring press = new Spring(Spring.MICRO_PRESS, 0);
    private final List<Integer> rows = new ArrayList<>();
    private HomeApps.Item item;
    private boolean night = true, posted, leaving, asking, deletable;
    private String watching;   // the title the Top Shelf shows for the app (Hide from Continue Watching), or null
    private int index;
    private long lastNanos;
    private String title = "", subtitle = "", note = "";

    private float w, h, k = 1, cardH, titleY, subY, rowsY, noteY;
    private final RectF card = new RectF(), tileRect = new RectF(), rowRect = new RectF();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scrim = new Paint(), pill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tilePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix tileMatrix = new Matrix();
    private Paint titlePaint, subPaint, rowPaint, notePaint;

    AppMenuView(Activity a, Listener listener) {
        super(a);
        this.listener = listener;
        setFocusable(false);
        setVisibility(GONE);
    }

    boolean showing() {
        return getVisibility() == VISIBLE;
    }

    /**
     * The menu for `it` (an app or a folder); `deletable` says whether Delete can run (HomeMode.mayUninstall);
     * `watching`, its Continue Watching title, adds Hide from Continue Watching.
     */
    /** `kids`: Kids mode, only Open (and Hide for a show): no moving, App Info or deleting. */
    void show(HomeApps.Item it, boolean deletable, String watching, boolean kids) {
        this.kids = kids;
        item = it;
        this.deletable = deletable;
        this.watching = watching;
        night = Wallpaper.dark(Prefs.wallpaper(), HomeData.get(getContext()).isNight(System.currentTimeMillis()));
        leaving = false;
        appear.tune(Spring.SHEET_OPEN);
        appear.snap(0);
        appear.target = 1;
        setVisibility(VISIBLE);
        bringToFront();
        menu();
        Click c = Click.current();
        if (c != null) c.open();
        announceForAccessibility(title + ". " + label(rows.get(0)));
        wake();
    }

    private boolean kids;

    private void menu() {
        asking = false;
        rows.clear();
        rows.add(OPEN);
        if (!kids) rows.add(MOVE);
        boolean app = item.kind == HomeApps.APP && item.pkg != null;
        if (app && watching != null) rows.add(HIDE);
        if (app && !kids) {
            rows.add(INFO);
            rows.add(DELETE);
        }
        title = item.label != null ? item.label : "";
        subtitle = app && watching != null ? Ui.trf("Continue Watching: {title}", "title", watching) : "";
        note = app && !deletable ? Ui.tr("Apps that came with the TV can't be deleted.") : "";
        index = 0;
        focus.snap(0);
        measure();
        invalidate();
    }

    private void ask() {
        asking = true;
        rows.clear();
        rows.add(DELETE);
        rows.add(CANCEL);
        title = Ui.trf("Delete “{app}”?", "app", item.label != null ? item.label : "");
        subtitle = Ui.tr("Deleting this app also deletes its data.");
        note = "";
        index = 1;   // Cancel first, as iOS does: a stray OK deletes nothing
        focus.snap(index);
        measure();
        announceForAccessibility(title + " " + subtitle);
        invalidate();
    }

    private String label(int row) {
        switch (row) {
            case OPEN: return Ui.tr("Open");
            case MOVE: return Ui.tr("Move");
            case INFO: return Ui.tr("App Info");
            case HIDE: return Ui.tr("Hide from Continue Watching");
            case DELETE: return asking ? Ui.tr("Delete") : Ui.tr("Delete App");
            default: return Ui.tr("Cancel");
        }
    }

    private static String icon(int row) {
        switch (row) {
            case OPEN: return "open";
            case MOVE: return "move";
            case INFO: return "info";
            case DELETE: return "delete";
            default: return null;
        }
    }

    private static int blend(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * t);
        int g = Math.round(((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * t);
        int bl = Math.round((a & 255) + ((b & 255) - (a & 255)) * t);
        return 0xFF000000 | r << 16 | g << 8 | bl;
    }

    private boolean enabled(int row) {
        return row != DELETE || deletable;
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
                        announceForAccessibility(label(rows.get(index)));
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
        int row = rows.get(index);
        if (!enabled(row)) {
            Click.boundary();
            if (!note.isEmpty()) announceForAccessibility(note);
            return;
        }
        press.snap(1);
        press.target = 0;
        Click c = Click.current();
        if (row == CANCEL) {
            if (c != null) c.move();
            menu();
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
        boolean moving = appear.step(dt) | focus.step(dt) | press.step(dt);
        invalidate();
        if (leaving && appear.settled() && appear.target == 0) {
            setVisibility(GONE);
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
        titlePaint = Ui.text(Ui.displaySemibold, 36 * k, WHITE);
        titlePaint.setTextAlign(Paint.Align.CENTER);
        subPaint = Ui.text(Ui.regular, 24 * k, WHITE);
        subPaint.setTextAlign(Paint.Align.CENTER);
        rowPaint = Ui.text(Ui.medium, 30 * k, WHITE);
        notePaint = Ui.text(Ui.regular, 21 * k, WHITE);
        notePaint.setTextAlign(Paint.Align.CENTER);
        for (String s : new String[] {"open", "move", "info", "delete"}) Symbols.warm(getContext(), s, 30 * k);
        measure();
    }

    private void measure() {
        if (titlePaint == null || item == null) return;
        float y = 40 * k;
        float tileTop = y;
        y += TILE_H * k + 54 * k;
        titleY = y;
        y += subtitle.isEmpty() ? 34 * k : 40 * k;
        subY = y;
        y += subtitle.isEmpty() ? 0 : 42 * k;
        rowsY = y;
        y += rows.size() * (ROW_H + ROW_GAP) * k - ROW_GAP * k;
        noteY = y + 46 * k;
        cardH = (note.isEmpty() ? y : noteY) + 32 * k;
        card.set(w / 2 - CARD_W * k / 2, h / 2 - cardH / 2, w / 2 + CARD_W * k / 2, h / 2 + cardH / 2);
        tileRect.set(w / 2 - TILE_W * k / 2, card.top + tileTop, w / 2 + TILE_W * k / 2, card.top + tileTop + TILE_H * k);
        Bitmap b = item.tile;
        if (b != null) {
            BitmapShader s = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            float scale = Math.max(tileRect.width() / b.getWidth(), tileRect.height() / b.getHeight());
            tileMatrix.setScale(scale, scale);
            tileMatrix.postTranslate(tileRect.centerX() - b.getWidth() * scale / 2, tileRect.centerY() - b.getHeight() * scale / 2);
            s.setLocalMatrix(tileMatrix);
            tilePaint.setShader(s);
        } else {
            tilePaint.setShader(null);
        }
    }

    // MARK: - Drawing

    @Override protected void onDraw(Canvas c) {
        if (titlePaint == null || item == null) return;
        float v = Ui.clamp(appear.value);
        scrim.setColor(Ui.alpha(0xFF000000, 0.45f * v));
        c.drawRect(0, 0, w, h, scrim);
        float scale = 0.92f + 0.08f * appear.value, lift = 30 * k * (1 - appear.value);
        c.save();
        c.translate(0, lift);
        c.scale(scale, scale, w / 2, h / 2);
        int ink = night ? WHITE : INK, red = night ? RED_NIGHT : RED_DAY;
        Ui.plate(c, card, RADIUS * k, night, v, fill, rim, k);

        if (tilePaint.getShader() != null) {
            tilePaint.setAlpha(Math.round(255 * v));
            int turned = Rtl.picture(c, tileRect.centerX());
            c.drawRoundRect(tileRect, 16 * k, 16 * k, tilePaint);
            c.restoreToCount(turned);
        }
        titlePaint.setColor(Ui.alpha(ink, v));
        Rtl.text(c, title, w / 2, card.top + titleY, titlePaint);
        if (!subtitle.isEmpty()) {
            subPaint.setColor(Ui.alpha(ink, 0.7f * v));
            Rtl.text(c, subtitle, w / 2, card.top + subY, subPaint);
        }

        // The focus: a white pill that glides between the rows (tvOS), pressing in on OK.
        float left = card.left + SIDE * k, right = card.right - SIDE * k, step = (ROW_H + ROW_GAP) * k;
        float fy = card.top + rowsY + focus.value * step;
        float p = 1 - 0.03f * press.value;
        rowRect.set(left, fy, right, fy + ROW_H * k);
        c.save();
        c.scale(p, p, rowRect.centerX(), rowRect.centerY());
        pill.setColor(Ui.alpha(night ? WHITE : 0xFF1C1C1E, 0.94f * v));
        c.drawRoundRect(rowRect, ROW_H * k / 2, ROW_H * k / 2, pill);
        c.restore();

        for (int i = 0; i < rows.size(); i++) {
            int row = rows.get(i);
            float top = card.top + rowsY + i * step, mid = top + ROW_H * k / 2;
            float on = Ui.clamp(1 - Math.abs(focus.value - i));
            int base = row == DELETE ? red : ink;
            int focused = row == DELETE ? red : night ? INK : WHITE;
            int color = blend(base, focused, on);
            float a = enabled(row) ? v : 0.35f * v;
            rowPaint.setColor(Ui.alpha(color, a));
            String name = label(row);
            String sym = icon(row);
            float textX = left + 34 * k;
            if (sym != null && !asking) {
                Symbols.draw(getContext(), c, sym, textX + 15 * k, mid - 2 * k, 30 * k, Ui.alpha(color, a));
                textX += 56 * k;
            }
            if (asking) {
                rowPaint.setTextAlign(Paint.Align.CENTER);
                Rtl.text(c, name, w / 2, mid + 10 * k, rowPaint);
                rowPaint.setTextAlign(Paint.Align.LEFT);
            } else {
                Rtl.text(c, name, textX, mid + 10 * k, rowPaint);
            }
        }
        if (!note.isEmpty()) {
            notePaint.setColor(Ui.alpha(ink, 0.55f * v));
            Rtl.text(c, note, w / 2, card.top + noteY, notePaint);
        }
        c.restore();
    }
}
