package dev.mahit.tv;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.media.RingtoneManager;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * The doorbell over whatever is playing (couch-tv #6): a Home Assistant automation POSTs to Phone Remote's
 * /<secret>/doorbell ({"camera": "camera.front_door", "message": "Someone's at the door"}, both optional), and the key
 * service's window shows the camera's snapshot (HomeAssistant.snapshot) with the message, a chime, until OK or Back or
 * a minute. Runs in :keys, like Reminders' pop-up; Phone Remote must be on (its secret keeps the rest of the network out).
 */
final class Doorbell {
    private Doorbell() {}

    static final long SHOW_MS = 60_000;
    static final int MAX_MESSAGE = 80;

    /** What a doorbell call asks for: {camera or "", message}; null when the body isn't a JSON object or names no camera.<id>. */
    static String[] parse(String body) {
        try {
            JSONObject o = body.trim().isEmpty() ? new JSONObject() : new JSONObject(body);
            String camera = o.optString("camera", "").trim();
            if (!camera.isEmpty() && !HomeAssistant.camera(camera)) return null;
            String message = Glance.plain(o.optString("message", ""), MAX_MESSAGE);
            return new String[] {camera, message};
        } catch (JSONException e) {
            return null;
        }
    }

    static final class Popup {
        private final AccessibilityService service;
        private final WindowManager wm;
        private Card card;
        private int ring;   // each ring's number: a snapshot that comes late for an older ring is dropped

        Popup(AccessibilityService service) {
            this.service = service;
            wm = (WindowManager) service.getSystemService(Context.WINDOW_SERVICE);
        }

        /** UI thread. Shows at once with the bell, then the camera's picture once Home Assistant sends it. */
        void ring(String camera, String message) {
            if (card == null && !add()) return;
            int n = ++ring;
            card.show(message.isEmpty() ? Ui.tr("Someone’s at the door") : message);
            Inbox.add(service, message.isEmpty() ? Ui.tr("Someone’s at the door") : message);
            try {
                android.media.Ringtone tone = RingtoneManager.getRingtone(service, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION));
                if (tone != null) tone.play();
            } catch (RuntimeException ignored) {   // no chime on this TV: the card still shows
            }
            if (camera.isEmpty()) return;
            Context app = service.getApplicationContext();
            int w = Math.round(Card.PIC_W * card.k);
            new Thread(() -> {
                Bitmap b = decode(HomeAssistant.snapshot(app, camera), w);
                if (b != null) card.post(() -> { if (n == ring && card != null) card.picture(b); });
            }, "doorbell").start();
        }

        /** OK or Back while it shows: true when the key was the pop-up's. */
        boolean key(KeyEvent e) {
            if (card == null || !card.shown()) return false;
            int code = e.getKeyCode();
            boolean ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER;
            if (!ok && code != KeyEvent.KEYCODE_BACK) return false;
            if (e.getAction() == KeyEvent.ACTION_UP) card.hide();
            return true;
        }

        private boolean add() {
            try {
                DisplayMetrics m = new DisplayMetrics();
                wm.getDefaultDisplay().getRealMetrics(m);
                float k = m.widthPixels / 1920f;
                Ui.init(service);   // its own process: the app's font isn't loaded here yet
                Card c = new Card(service, k);
                WindowManager.LayoutParams p = new WindowManager.LayoutParams(Math.round(Card.W * k), Math.round(Card.H * k),
                        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
                p.gravity = Gravity.TOP | Gravity.RIGHT;
                p.x = Math.round(Ui.SAFE_X * k);
                p.y = Math.round(Ui.SAFE_Y * k);
                wm.addView(Rtl.mirror(c), p);
                card = c;
                return true;
            } catch (RuntimeException e) {
                AppLog.w("Doorbell pop-up: " + e.getMessage());
                return false;
            }
        }

        void gone() {
            if (card != null) {
                try {
                    wm.removeView(card);
                } catch (RuntimeException ignored) {
                }
            }
            card = null;
        }
    }

    /** The snapshot cut down to about `w` wide (a doorbell camera's 4K frame would be 30 MB in memory). */
    private static Bitmap decode(byte[] jpeg, int w) {
        if (jpeg == null || w <= 0) return null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
            o.inJustDecodeBounds = false;
            o.inSampleSize = 1;
            while (o.outWidth / (o.inSampleSize * 2) >= w) o.inSampleSize *= 2;
            return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
        } catch (RuntimeException | OutOfMemoryError e) {
            AppLog.w("Doorbell: " + e.getClass().getSimpleName());
            return null;
        }
    }

    /** The card, top right: the camera's picture (the bell until it comes), "Doorbell", the message, and what OK does. */
    private static final class Card extends View implements Choreographer.FrameCallback {
        static final float W = 760, H = 500, R = 44, PIC_W = 712, PIC_H = 340;
        final float k;
        private final Spring appear = new Spring(Spring.SHEET_OPEN, 0);
        private final Paint plate = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG),
                pic = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint label, title, hint;
        private final RectF box = new RectF(), picBox = new RectF();
        private final Runnable timeout = this::hide;
        private String fit = "";
        private boolean posted, leaving, hasPicture, night = true;
        private long lastNanos;

        Card(Context c, float k) {
            super(c);
            this.k = k;
            setVisibility(GONE);
            label = Ui.text(Ui.semibold, Ui.MIN_TEXT * k, 0xB3FFFFFF);
            title = Ui.text(Ui.displaySemibold, 34 * k, 0xFFFFFFFF);
            hint = Ui.text(Ui.medium, Ui.MIN_TEXT * k, 0x99FFFFFF);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(1.5f * k);
            Symbols.warm(c, "bell", 64 * k);
        }

        boolean shown() {
            return getVisibility() == VISIBLE && !leaving;
        }

        void show(String what) {
            Prefs.reload();   // :keys keeps the values it first read; the Theme may have changed since
            night = HomeData.darkNow(getContext());   // over apps too, the home screen's day or night
            fit = TextUtils.ellipsize(what, new android.text.TextPaint(title), (W - 48) * k, TextUtils.TruncateAt.END).toString();
            hasPicture = false;
            pic.setShader(null);
            setContentDescription(Ui.tr("Doorbell") + ", " + what);
            announceForAccessibility(Ui.tr("Doorbell") + ", " + what);
            leaving = false;
            if (getVisibility() != VISIBLE) {
                appear.snap(0);
                setVisibility(VISIBLE);
            }
            appear.tune(Spring.SHEET_OPEN);
            appear.target = 1;
            removeCallbacks(timeout);
            postDelayed(timeout, SHOW_MS);
            wake();
        }

        void picture(Bitmap b) {
            float pw = PIC_W * k, ph = PIC_H * k, s = Math.max(pw / b.getWidth(), ph / b.getHeight());
            BitmapShader sh = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            Matrix m = new Matrix();
            m.setScale(s, s);
            m.postTranslate((pw - b.getWidth() * s) / 2, (ph - b.getHeight() * s) / 2);
            sh.setLocalMatrix(m);
            pic.setShader(sh);
            hasPicture = true;
            invalidate();
        }

        void hide() {
            removeCallbacks(timeout);
            leaving = true;
            appear.tune(Spring.SHEET_CLOSE);
            appear.target = 0;
            wake();
        }

        private void wake() {
            if (posted || getVisibility() != VISIBLE) return;
            posted = true;
            lastNanos = 0;
            Choreographer.getInstance().postFrameCallback(this);
        }

        @Override public void doFrame(long frameTimeNanos) {
            posted = false;
            float dt = lastNanos == 0 ? 1 / 60f : Math.min(1 / 30f, (frameTimeNanos - lastNanos) / 1e9f);
            lastNanos = frameTimeNanos;
            boolean moving = appear.step(dt);
            invalidate();
            if (leaving && (appear.settled() || appear.value <= 0.004f)) {
                leaving = false;
                setVisibility(GONE);
                pic.setShader(null);   // the snapshot goes with the card
                return;
            }
            if (moving) {
                posted = true;
                Choreographer.getInstance().postFrameCallback(this);
            }
        }

        @Override protected void onDraw(Canvas c) {
            float v = Ui.clamp(appear.value);
            if (v <= 0.004f) return;
            float drop = (1 - appear.value) * -40 * k, inset = 6 * k, r = R * k;
            box.set(inset, inset + drop, getWidth() - inset, getHeight() - inset + drop);
            plate.setColor(Ui.alpha(night ? 0xFF2A2A30 : 0xFFF6F7FA, (night ? 0.9f : 0.95f) * v));
            c.drawRoundRect(box, r, r, plate);
            rim.setColor(Ui.alpha(0xFFFFFFFF, (night ? 0.24f : 0.7f) * v));
            c.drawRoundRect(box, r, r, rim);
            float px = box.left + 18 * k, py = box.top + 18 * k;
            picBox.set(px, py, px + PIC_W * k, py + PIC_H * k);
            if (hasPicture) {
                c.save();
                c.translate(px, py);
                pic.setAlpha(Math.round(255 * v));
                int turned = Rtl.picture(c, PIC_W * k / 2);
                c.drawRoundRect(0, 0, PIC_W * k, PIC_H * k, 28 * k, 28 * k, pic);
                c.restoreToCount(turned);
                c.restore();
            } else {
                plate.setColor(Ui.alpha(night ? 0xFF3A3A42 : 0xFFE5E5EA, v));
                c.drawRoundRect(picBox, 28 * k, 28 * k, plate);
                plate.setColor(Ui.alpha(0xFF0A84FF, v));
                c.drawCircle(picBox.centerX(), picBox.centerY(), 56 * k, plate);
                Symbols.draw(getContext(), c, "bell", picBox.centerX(), picBox.centerY(), 64 * k, Ui.alpha(0xFFFFFFFF, v));
            }
            float tx = box.left + 24 * k, ty = picBox.bottom;
            int ink = night ? 0xFFFFFFFF : 0xFF1C1C1E;
            label.setColor(Ui.alpha(ink, 0.7f * v));
            Rtl.text(c, Ui.tr("Doorbell"), tx, ty + 40 * k, label);
            title.setColor(Ui.alpha(ink, v));
            Rtl.text(c, fit, tx, ty + 84 * k, title);
            hint.setColor(Ui.alpha(ink, 0.6f * v));
            Rtl.text(c, Ui.tr("OK: Close"), tx, ty + 120 * k, hint);
        }
    }
}
