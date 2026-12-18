package dev.mahit.tv;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;

/**
 * The one confirmation and one-line question, for screens outside the home screen's canvas (Settings): the open
 * folder's recipe (a navy dim by day, black at night, a clean light or dark card), a title, a line, an optional text
 * field and two buttons. A confirmation starts on Cancel, and an action that can't be undone is red. Focus is the
 * white platter with ink, as everywhere. The window isn't mirrored: Arabic and Hebrew put Cancel on the right.
 */
final class Sheet extends Dialog {
    /** What was typed (or "" for a confirmation). */
    interface Done { void ok(String text); }

    private static final int INK = 0xFF1C1C1E, WHITE = 0xFFF5F5F7;

    private final boolean dark, destructive;
    private final String title, line, cancel, action;
    private final Done done;
    private EditText field;
    private Face face;
    private int button;   // 0 Cancel, 1 the action
    private boolean single;   // tell(): only the action, no Cancel
    private boolean arrows;   // arrows(): six presses of the ring, drawn as they are
    private final StringBuilder typed = new StringBuilder();
    private static final int ARROWS = 6;

    /** Asks before something that can't be undone (or is big): Cancel focused, the action in red. */
    static Sheet confirm(Activity a, boolean dark, String title, String line, String action, Runnable yes) {
        Sheet s = new Sheet(a, dark, title, line, action, true, null, 0, t -> yes.run());
        s.show();
        return s;
    }

    /** Something to read (What's New): one OK button. */
    static Sheet tell(Activity a, boolean dark, String title, String line) {
        Sheet s = new Sheet(a, dark, title, line, Ui.tr("OK"), false, null, 0, t -> {});
        s.single = true;
        s.show();
        return s;
    }

    /**
     * The six arrows of another TV's pairing code, typed with the remote's ring and shown as arrows, not dots: the person
     * compares them with that screen. `done` gets them as letters U D L R once the sixth is in; Back erases one, then leaves.
     */
    static Sheet arrows(Activity a, boolean dark, String title, String line, Done done) {
        Sheet s = new Sheet(a, dark, title, line, Ui.tr("Cancel"), false, null, 0, done);
        s.single = true;
        s.arrows = true;
        s.show();
        return s;
    }

    /** A one-line question (a city, a key): the field focused, ↓ to the buttons, the keyboard's Done answers. */
    static Sheet ask(Activity a, boolean dark, String title, String hint, String action, int inputType, Done done) {
        Sheet s = new Sheet(a, dark, title, null, action, false, hint, inputType, done);
        s.show();
        return s;
    }

    private Sheet(Activity a, boolean dark, String title, String line, String action, boolean destructive, String hint,
                  int inputType, Done done) {
        super(a, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        this.dark = dark;
        this.title = title;
        this.line = line;
        this.action = action;
        this.destructive = destructive;
        this.cancel = Ui.tr("Cancel");
        this.done = done;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        FrameLayout root = new FrameLayout(a);
        face = new Face(a);
        root.addView(face, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (hint != null) {
            field = new EditText(a);
            field.setSingleLine(true);
            field.setHint(hint);
            field.setInputType(inputType == 0 ? android.text.InputType.TYPE_CLASS_TEXT : inputType);
            field.setImeOptions(EditorInfo.IME_ACTION_DONE);
            field.setTextColor(dark ? WHITE : INK);
            field.setHintTextColor(dark ? 0x99F5F5F7 : 0x991C1C1E);
            field.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            field.setOnEditorActionListener((v, act, e) -> { answer(); return true; });
            field.setOnKeyListener((v, code, e) -> {
                if (code != KeyEvent.KEYCODE_DPAD_DOWN || e.getAction() != KeyEvent.ACTION_DOWN) return false;
                button = 1;
                face.requestFocus();
                Click.tick();
                return true;
            });
            field.setOnFocusChangeListener((v, has) -> styleField(has));
            root.addView(field, new FrameLayout.LayoutParams(0, 0));
        }
        button = destructive ? 0 : 1;
        setContentView(root);
        Window w = getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            if (field != null) w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        root.setAlpha(0);
        root.animate().alpha(1).setDuration(Spring.instant ? 0 : 220).start();
        setOnShowListener(d -> {
            if (field != null) field.requestFocus();
            else face.requestFocus();
            face.announceForAccessibility(line == null ? title : title + ". " + line);
        });
    }

    private void answer() {
        String text = field == null ? "" : field.getText().toString();
        dismiss();
        done.ok(text);
    }

    private void styleField(boolean focused) {
        if (field == null) return;
        float k = face.k;
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(22 * k);
        bg.setColor(dark ? 0x1FFFFFFF : 0xFFFFFFFF);
        bg.setStroke(Math.round((focused ? 3 : 1.5f) * k), focused ? (dark ? WHITE : INK) : (dark ? 0x33FFFFFF : 0x1F1C1C1E));
        field.setBackground(bg);
    }

    /** Draws the dim, the card, the words and the buttons, and takes the remote's keys for the buttons. */
    private final class Face extends View {
        float k = 1;
        private final RectF card = new RectF(), tmp = new RectF();
        private final RectF[] buttons = {new RectF(), new RectF()};
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG),
                shadow = new Paint(Paint.ANTI_ALIAS_FLAG), lift = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Shadows shadows = new Shadows();
        private Paint titlePaint, buttonPaint;
        private TextPaint linePaint;
        private StaticLayout lines;
        private float titleY, lineY, arrowsY;
        private final android.graphics.Path arrow = new android.graphics.Path();

        Face(Activity a) {
            super(a);
            setFocusable(true);
            setFocusableInTouchMode(true);
            rim.setStyle(Paint.Style.STROKE);
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            k = w / 1920f;
            shadow.setMaskFilter(new BlurMaskFilter(60 * k, BlurMaskFilter.Blur.NORMAL));
            lift.setMaskFilter(new BlurMaskFilter(24 * k, BlurMaskFilter.Blur.NORMAL));
            titlePaint = Ui.text(Ui.semibold, 38 * k, dark ? WHITE : INK);
            titlePaint.setTextAlign(Paint.Align.CENTER);
            buttonPaint = Ui.text(Ui.medium, 30 * k, INK);
            buttonPaint.setTextAlign(Paint.Align.CENTER);
            linePaint = new TextPaint(Ui.text(Ui.regular, 28 * k, dark ? 0xFFAEAEB2 : 0xFF6E6E73));
            float cw = 860 * k, pad = 56 * k;
            String t = TextUtils.ellipsize(title, (TextPaint) new TextPaint(titlePaint), cw - 2 * pad, TextUtils.TruncateAt.END).toString();
            if (!t.equals(title)) titlePaint.setTextSize(32 * k);
            lines = line == null ? null : StaticLayout.Builder.obtain(line, 0, line.length(), linePaint, Math.round(cw - 2 * pad))
                    .setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(5).setEllipsize(TextUtils.TruncateAt.END).build();
            float fieldH = field != null ? 88 * k : 0;
            float ch = pad + 46 * k + (lines != null ? 20 * k + lines.getHeight() : 0) + (field != null ? 36 * k + fieldH : 0)
                    + (arrows ? 36 * k + 64 * k : 0) + 48 * k + 84 * k + pad;
            card.set((w - cw) / 2, (h - ch) / 2, (w + cw) / 2, (h + ch) / 2);
            titleY = card.top + pad + 38 * k;
            lineY = titleY + 24 * k;
            float y = lineY + (lines != null ? lines.getHeight() : -4 * k);
            if (field != null) {
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) field.getLayoutParams();
                lp.width = Math.round(cw - 2 * pad);
                lp.height = Math.round(fieldH);
                lp.leftMargin = Math.round(card.left + pad);
                lp.topMargin = Math.round(y + 36 * k);
                field.setLayoutParams(lp);
                // Set during the root's layout pass, which has already sized the field (0×0, so it was invisible and
                // couldn't take focus or show the keyboard): lay it out again once this pass is over, then focus it.
                post(() -> {
                    field.requestLayout();
                    field.requestFocus();
                });
                field.setTextSize(TypedValue.COMPLEX_UNIT_PX, 30 * k);
                field.setPadding(Math.round(28 * k), 0, Math.round(28 * k), 0);
                styleField(field.hasFocus());
                y += 36 * k + fieldH;
            }
            if (arrows) {
                arrowsY = y + 36 * k + 32 * k;
                y += 36 * k + 64 * k;
            }
            float bw = (cw - 2 * pad - 24 * k) / 2, top = y + 48 * k;
            boolean rtl = Rtl.on;
            buttons[rtl ? 1 : 0].set(card.left + pad, top, card.left + pad + bw, top + 84 * k);
            buttons[rtl ? 0 : 1].set(card.right - pad - bw, top, card.right - pad, top + 84 * k);
            if (single) {
                buttons[0].setEmpty();
                buttons[1].set(card.centerX() - bw / 2, top, card.centerX() + bw / 2, top + 84 * k);
            }
        }

        @Override protected void onDraw(Canvas c) {
            if (titlePaint == null) return;
            Ui.dim(c, getWidth(), getHeight(), dark, 1, fill);
            tmp.set(card);
            tmp.offset(0, 30 * k);
            shadow.setColor(Ui.alpha(0xFF000000, 0.32f));
            shadows.draw(c, tmp, 44 * k, 60 * k, shadow);
            Ui.sheet(c, card, 44 * k, dark, 1, fill, rim, k);
            c.drawText(title, card.centerX(), titleY, titlePaint);
            if (lines != null) {
                c.save();
                c.translate(card.left + 56 * k, lineY);
                lines.draw(c);
                c.restore();
            }
            if (arrows) drawArrows(c);
            boolean live = hasFocus();
            for (int i = single ? 1 : 0; i < 2; i++) {
                RectF r = buttons[i];
                boolean on = live && i == button;
                float r2 = r.height() / 2;
                c.save();
                if (on) {
                    c.scale(1.06f, 1.06f, r.centerX(), r.centerY());
                    tmp.set(r);
                    tmp.offset(0, 10 * k);
                    lift.setColor(Ui.alpha(0xFF000000, 0.28f));
                    shadows.draw(c, tmp, r2, 24 * k, lift);
                    fill.setColor(0xFFFFFFFF);
                } else {
                    fill.setColor(dark ? 0x1FFFFFFF : 0x141C1C1E);
                }
                c.drawRoundRect(r, r2, r2, fill);
                int ink = i == 1 && destructive ? (dark && !on ? 0xFFFF453A : 0xFFFF3B30) : on || !dark ? INK : WHITE;
                buttonPaint.setColor(ink);
                c.drawText(i == 0 ? cancel : action, r.centerX(), r.centerY() + Ui.halfCap(buttonPaint), buttonPaint);
                c.restore();
            }
        }

        /** Six slots: a typed one is its arrow (the remote's own directions in every language), an empty one a short dash. */
        private void drawArrows(Canvas c) {
            float step = 92 * k, x0 = card.centerX() - step * (ARROWS - 1) / 2;
            if (arrow.isEmpty()) {
                arrow.moveTo(0, 26 * k);
                arrow.lineTo(0, -26 * k);
                arrow.moveTo(-18 * k, -8 * k);
                arrow.lineTo(0, -26 * k);
                arrow.lineTo(18 * k, -8 * k);
            }
            fill.setStyle(Paint.Style.STROKE);
            fill.setStrokeWidth(6 * k);
            fill.setStrokeCap(Paint.Cap.ROUND);
            fill.setStrokeJoin(Paint.Join.ROUND);
            for (int i = 0; i < ARROWS; i++) {
                float x = x0 + i * step;
                if (i >= typed.length()) {
                    fill.setColor(dark ? 0x40FFFFFF : 0x331C1C1E);
                    c.drawLine(x - 12 * k, arrowsY, x + 12 * k, arrowsY, fill);
                    continue;
                }
                fill.setColor(dark ? WHITE : INK);
                c.save();
                c.translate(x, arrowsY);
                char a = typed.charAt(i);
                c.rotate(a == 'R' ? 90 : a == 'D' ? 180 : a == 'L' ? 270 : 0);
                c.drawPath(arrow, fill);
                c.restore();
            }
            fill.setStyle(Paint.Style.FILL);
            fill.setStrokeWidth(0);
        }

        @Override protected void onFocusChanged(boolean focused, int direction, android.graphics.Rect previous) {
            super.onFocusChanged(focused, direction, previous);
            invalidate();
        }

        @Override public boolean onKeyDown(int code, KeyEvent e) {
            if (arrows) {
                String letter = OtherTvs.letter(code);
                if (letter != null) {
                    if (typed.length() < ARROWS) typed.append(letter);
                    Click.tick();
                    announceForAccessibility(Handoff.codeText(letter, Ui.tr("arrow|Up"), Ui.tr("arrow|Down"), Ui.tr("arrow|Left"), Ui.tr("arrow|Right")));
                    invalidate();
                    if (typed.length() == ARROWS) {
                        dismiss();
                        done.ok(typed.toString());
                    }
                    return true;
                }
                if (code == KeyEvent.KEYCODE_BACK && typed.length() > 0) {
                    typed.setLength(typed.length() - 1);
                    Click.boundary();
                    invalidate();
                    return true;
                }
            }
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_LEFT:
                case KeyEvent.KEYCODE_DPAD_RIGHT: {
                    if (single) {
                        Click.boundary();
                        return true;
                    }
                    boolean toRight = code == KeyEvent.KEYCODE_DPAD_RIGHT;
                    int to = toRight != Rtl.on ? 1 : 0;   // visually: Cancel is on the left (the right in RTL)
                    if (to == button) Click.boundary();
                    else {
                        button = to;
                        Click.tick();
                        announceForAccessibility(to == 0 ? cancel : action);
                    }
                    invalidate();
                    return true;
                }
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (field != null) { field.requestFocus(); Click.tick(); }
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                    Click.select();
                    if (button == 0 || arrows) cancel();
                    else answer();
                    return true;
                default:
                    return super.onKeyDown(code, e);
            }
        }

        @Override public boolean onTouchEvent(android.view.MotionEvent e) {
            if (e.getAction() != android.view.MotionEvent.ACTION_UP) return true;
            for (int i = 0; i < 2; i++) {
                if (buttons[i].contains(e.getX(), e.getY())) {
                    if (i == 0 || arrows) cancel(); else answer();
                    return true;
                }
            }
            if (!card.contains(e.getX(), e.getY())) cancel();
            return true;
        }
    }
}
