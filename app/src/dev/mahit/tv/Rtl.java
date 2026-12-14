package dev.mahit.tv;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.text.Layout;
import android.view.KeyEvent;
import android.view.View;

/**
 * Right-to-left languages (couch-tv #14: Arabic, Hebrew). The screens are drawn by hand, so instead of mirroring each
 * layout, every window's root is mirrored as a whole (`mirror`: View.setScaleX(-1), which also maps the pointer) and
 * text and pictures are drawn back the right way round where they land (`text`, `bitmap`, `layout`): rows, the Dock,
 * the cards' order, progress and chevrons follow the reading direction, and words, photos and logos read as they are.
 * Left and right on the remote swap (`key`), so → still moves to what's drawn on the right. Android 10+ (`Recording`'s
 * RenderNode: Android 8 and 9 record into Pictures, software canvases this can't tell from an offscreen bitmap), so
 * there the catalogue is used without the mirroring. Only hardware canvases are turned back: an offscreen bitmap is
 * drawn upright and turned back as a picture.
 */
final class Rtl {
    private Rtl() {}

    /** This process's screens are mirrored: the language is right-to-left, on Android 10+. Set by Ui.applyLanguage. */
    static volatile boolean on;

    static boolean rtl(String lang) {
        return lang.equals("ar") || lang.equals("he");
    }

    static void apply(String lang) {
        on = rtl(lang) && Build.VERSION.SDK_INT >= 29;
    }

    /** A window's root: mirrored or not, as the language says (again when it changes). */
    static <V extends View> V mirror(V root) {
        root.setScaleX(on ? -1f : 1f);
        return root;
    }

    /** ← and → swapped on mirrored screens; every other key as it came. */
    static KeyEvent key(KeyEvent e) {
        if (!on) return e;
        int code = e.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT ? KeyEvent.KEYCODE_DPAD_RIGHT
                : e.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT ? KeyEvent.KEYCODE_DPAD_LEFT : 0;
        if (code == 0) return e;
        return new KeyEvent(e.getDownTime(), e.getEventTime(), e.getAction(), code, e.getRepeatCount(), e.getMetaState(),
                e.getDeviceId(), e.getScanCode(), e.getFlags(), e.getSource());
    }

    static boolean turn(Canvas c) {
        return on && c.isHardwareAccelerated();
    }

    /** Where a line of `width` drawn at x with this paint's alignment has its middle. */
    static float middle(Paint p, float x, float width) {
        Paint.Align a = p.getTextAlign();
        return a == Paint.Align.LEFT ? x + width / 2 : a == Paint.Align.RIGHT ? x - width / 2 : x;
    }

    static void text(Canvas c, String s, float x, float y, Paint p) {
        if (!turn(c)) {
            c.drawText(s, x, y, p);
            return;
        }
        int save = c.save();
        c.scale(-1, 1, middle(p, x, p.measureText(s)), 0);
        c.drawText(s, x, y, p);
        c.restoreToCount(save);
    }

    static void text(Canvas c, CharSequence s, int start, int end, float x, float y, Paint p) {
        if (!turn(c)) {
            c.drawText(s, start, end, x, y, p);
            return;
        }
        int save = c.save();
        c.scale(-1, 1, middle(p, x, p.measureText(s, start, end)), 0);
        c.drawText(s, start, end, x, y, p);
        c.restoreToCount(save);
    }

    static void text(Canvas c, char[] s, int index, int count, float x, float y, Paint p) {
        if (!turn(c)) {
            c.drawText(s, index, count, x, y, p);
            return;
        }
        int save = c.save();
        c.scale(-1, 1, middle(p, x, p.measureText(s, index, count)), 0);
        c.drawText(s, index, count, x, y, p);
        c.restoreToCount(save);
    }

    /** A StaticLayout drawn at the canvas's origin (the callers translate first). */
    static void layout(Canvas c, Layout l) {
        if (!turn(c)) {
            l.draw(c);
            return;
        }
        int save = c.save();
        c.scale(-1, 1, l.getWidth() / 2f, 0);
        l.draw(c);
        c.restoreToCount(save);
    }

    static void bitmap(Canvas c, Bitmap b, float left, float top, Paint p) {
        if (!turn(c)) {
            c.drawBitmap(b, left, top, p);
            return;
        }
        int save = c.save();
        c.scale(-1, 1, left + b.getWidth() / 2f, 0);
        c.drawBitmap(b, left, top, p);
        c.restoreToCount(save);
    }

    static void bitmap(Canvas c, Bitmap b, Rect src, RectF dst, Paint p) {
        if (!turn(c)) {
            c.drawBitmap(b, src, dst, p);
            return;
        }
        int save = c.save();
        c.scale(-1, 1, dst.centerX(), 0);
        c.drawBitmap(b, src, dst, p);
        c.restoreToCount(save);
    }

    static void bitmap(Canvas c, Bitmap b, Rect src, Rect dst, Paint p) {
        if (!turn(c)) {
            c.drawBitmap(b, src, dst, p);
            return;
        }
        int save = c.save();
        c.scale(-1, 1, dst.exactCenterX(), 0);
        c.drawBitmap(b, src, dst, p);
        c.restoreToCount(save);
    }

    /**
     * Before a picture drawn through a shader (a BitmapShader placed by its local matrix) into a shape that's the same
     * both ways round (a rounded rect, a squircle, a circle) centred on cx: the canvas turned back about cx, so the
     * picture reads as it is and the shape stays where it was. Pair with c.restoreToCount(the returned count).
     */
    static int picture(Canvas c, float cx) {
        int save = c.save();
        if (turn(c)) c.scale(-1, 1, cx, 0);
        return save;
    }

    private static final RectF BOUNDS = new RectF();

    static void bitmap(Canvas c, Bitmap b, Matrix m, Paint p) {
        if (!turn(c)) {
            c.drawBitmap(b, m, p);
            return;
        }
        BOUNDS.set(0, 0, b.getWidth(), b.getHeight());
        m.mapRect(BOUNDS);   // UI thread only, like every other draw: one shared rect
        int save = c.save();
        c.scale(-1, 1, BOUNDS.centerX(), 0);
        c.drawBitmap(b, m, p);
        c.restoreToCount(save);
    }
}
