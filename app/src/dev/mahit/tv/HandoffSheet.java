package dev.mahit.tv;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

/**
 * Handoff's window over any app, in the key service (as Reminders.Popup): "Moved to Guest Room" with Move back for 8 s,
 * or the six arrows another TV is paired with. Main thread only.
 */
final class HandoffSheet {
    private static final long BANNER_MS = 8000;
    private final AccessibilityService service;
    private final WindowManager wm;
    private Card card;
    private Runnable back;         // the banner's Move back while it shows
    private boolean okDown;        // an OK pressed on the banner: its release is ours too
    private final Runnable timeout = this::bannerGone;

    HandoffSheet(AccessibilityService service) {
        this.service = service;
        wm = (WindowManager) service.getSystemService(Context.WINDOW_SERVICE);
    }

    /** Where the key filter isn't ours (Fire TV) no OK would arrive: the banner only tells. */
    void banner(String text, Runnable moveBack) {
        if (card != null && card.arrows != null || card == null && !add()) return;   // a code showing is being read
        back = moveBack;
        card.show(text, null, RemoteKeys.supported() ? Ui.tr("Move back") : null);
        card.removeCallbacks(timeout);
        card.postDelayed(timeout, BANNER_MS);
    }

    private void bannerGone() {
        if (back == null) return;
        back = null;
        card.removeCallbacks(timeout);
        card.hide();
    }

    void code(String code, String text) {
        if (card == null && !add() || code.equals(card.arrows)) return;
        bannerGone();
        card.show(text, code, null);
    }

    void codeGone() {
        if (card == null || card.arrows == null) return;
        card.arrows = null;
        card.hide();
    }

    /** Only OK is the banner's; any other key sends it away and does what it always does. */
    boolean key(KeyEvent e) {
        int code = e.getKeyCode();
        boolean ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER;
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (ok && okDown) {
            if (!down) {
                okDown = false;
                Runnable r = back;
                bannerGone();
                if (r != null) r.run();
            }
            return true;
        }
        if (back == null || !down) return false;
        if (ok && e.getRepeatCount() == 0) {
            okDown = true;
            return true;
        }
        bannerGone();
        return false;
    }

    private boolean add() {
        try {
            DisplayMetrics m = new DisplayMetrics();
            wm.getDefaultDisplay().getRealMetrics(m);
            float k = m.widthPixels / 1920f;
            Ui.init(service);   // its own process: the app's font isn't loaded here yet
            Card c = new Card(service, k);
            WindowManager.LayoutParams p = new WindowManager.LayoutParams(Math.round(Card.W * k), Math.round(Card.CODE_H * k),
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            p.y = Math.round(Ui.SAFE_Y * k);
            wm.addView(Rtl.mirror(c), p);
            card = c;
            return true;
        } catch (RuntimeException e) {
            AppLog.w("handoff window: " + e.getClass().getSimpleName());
            return false;
        }
    }

    void gone() {
        if (card != null) {
            card.removeCallbacks(timeout);
            try {
                wm.removeView(card);
            } catch (RuntimeException ignored) {
            }
        }
        card = null;
        back = null;
    }

    /** The glass of Reminders' card: a TV, the words, and the button or the arrows. */
    private static final class Card extends View implements Choreographer.FrameCallback {
        static final float W = 880, BANNER_H = 132, CODE_H = 272, R = 44;
        private final float k;
        private final Spring appear = new Spring(Spring.SHEET_OPEN, 0);
        private final Paint plate = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint title, hint, label;
        private final RectF box = new RectF(), pill = new RectF();
        private final Path arrow = new Path();
        String arrows;
        private String shownArrows, button, fit = "", hints = "";
        private boolean posted, leaving, night = true;
        private long lastNanos;

        Card(Context c, float k) {
            super(c);
            this.k = k;
            setVisibility(GONE);
            title = Ui.text(Ui.displaySemibold, 34 * k, 0xFFFFFFFF);
            hint = Ui.text(Ui.medium, Ui.MIN_TEXT * k, 0xFFFFFFFF);
            label = Ui.text(Ui.semibold, Ui.CAPTION * k, 0xFF1C1C1E);
            label.setTextAlign(Paint.Align.CENTER);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(1.5f * k);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(6 * k);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            // Pointing up; the others are this one turned.
            arrow.moveTo(0, 20 * k);
            arrow.lineTo(0, -20 * k);
            arrow.moveTo(-15 * k, -5 * k);
            arrow.lineTo(0, -20 * k);
            arrow.lineTo(15 * k, -5 * k);
            Symbols.warm(c, "tv", 36 * k);
        }

        void show(String text, String code, String action) {
            Prefs.reload();   // :keys keeps the values it first read; the Theme may have changed since
            night = HomeData.darkNow(getContext());
            arrows = shownArrows = code;
            button = action;
            float room = W - 150 - 40 - (action == null ? 0 : label.measureText(action) / k + 90);
            fit = TextUtils.ellipsize(text, new android.text.TextPaint(title), room * k, TextUtils.TruncateAt.END).toString();
            hints = code == null ? "" : Ui.tr("The code works for 2 minutes.");
            String said = code != null ? text + ". " + Handoff.codeText(code, Ui.tr("arrow|Up"), Ui.tr("arrow|Down"), Ui.tr("arrow|Left"), Ui.tr("arrow|Right"))
                    : action != null ? text + ". " + action : text;
            setContentDescription(said);
            announceForAccessibility(said);
            leaving = false;
            if (getVisibility() != VISIBLE) {
                appear.snap(0);
                setVisibility(VISIBLE);
            }
            appear.tune(Spring.SHEET_OPEN);
            appear.target = 1;
            wake();
        }

        void hide() {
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
            box.set(inset, inset + drop, getWidth() - inset, (shownArrows == null ? BANNER_H : CODE_H) * k - inset + drop);
            plate.setColor(Ui.alpha(night ? 0xFF2A2A30 : 0xFFF6F7FA, (night ? 0.86f : 0.95f) * v));
            c.drawRoundRect(box, r, r, plate);
            rim.setColor(Ui.alpha(0xFFFFFFFF, (night ? 0.24f : 0.7f) * v));
            c.drawRoundRect(box, r, r, rim);
            int ink = night ? 0xFFFFFFFF : 0xFF1C1C1E, paper = night ? 0xFF1C1C1E : 0xFFFFFFFF;
            float cx = box.left + 76 * k, cy = box.top + 60 * k;
            plate.setColor(Ui.alpha(0xFF0A84FF, v));
            c.drawCircle(cx, cy, 34 * k, plate);
            Symbols.draw(getContext(), c, "tv", cx, cy, 36 * k, Ui.alpha(0xFFFFFFFF, v));
            title.setColor(Ui.alpha(ink, v));
            Rtl.text(c, fit, box.left + 134 * k, cy + Ui.cap(title) / 2, title);
            if (button != null) {
                float w = label.measureText(button) + 60 * k;
                pill.set(box.right - 28 * k - w, cy - 30 * k, box.right - 28 * k, cy + 30 * k);
                plate.setColor(Ui.alpha(ink, v));   // the one button, focused
                c.drawRoundRect(pill, 30 * k, 30 * k, plate);
                label.setColor(Ui.alpha(paper, v));
                Rtl.text(c, button, pill.centerX(), cy + Ui.cap(label) / 2, label);
            }
            if (shownArrows == null) return;
            stroke.setColor(Ui.alpha(ink, v));
            for (int i = 0; i < shownArrows.length(); i++) {
                float ax = box.centerX() + (i - (shownArrows.length() - 1) / 2f) * 108 * k, ay = box.top + 154 * k;
                char a = shownArrows.charAt(i);
                int save = Rtl.picture(c, ax);   // the remote's left is left in every language
                c.translate(ax, ay);
                c.rotate(a == 'U' ? 0 : a == 'R' ? 90 : a == 'D' ? 180 : 270);
                c.drawPath(arrow, stroke);
                c.restoreToCount(save);
            }
            hint.setColor(Ui.alpha(ink, 0.6f * v));
            Rtl.text(c, hints, box.left + 134 * k, box.top + 230 * k, hint);
        }
    }
}
