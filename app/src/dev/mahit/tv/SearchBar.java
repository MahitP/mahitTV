package dev.mahit.tv;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.text.Editable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Search, as iOS 26's Home Screen has it (owner's wish 2026-12-14): a Liquid Glass capsule that rises from the bottom
 * edge when ↓ is held on All Apps' last row, the keyboard up. One field finds everything: this TV's apps and Welly's
 * settings as you type, and always Movies & Shows (TMDB, on the Welly tab) and Ask Welly. The top hit sits nearest the
 * field, as Safari's bottom bar has it; ↑ walks up the results, OK or the keyboard's Done opens the lit one.
 */
final class SearchBar extends Dialog {
    /** What a result does: the home screen does it, as its own tiles and tabs would. */
    interface Go {
        void app(HomeApps.Item it);
        void icon(Canvas c, HomeApps.Item it, RectF r);   // its tile, small
        void setting(String key);
        void titles(String words);
        void ask(String words);
    }

    private static final int INK = 0xFF1C1C1E, WHITE = 0xFFF5F5F7;
    private static final int APP = 0, SETTING = 1, TITLES = 2, ASK = 3;
    private static final int MAX_APPS = 3, MAX_SETTINGS = 2;

    /** One result: what it is, its words and the thing it opens. */
    private static final class Row {
        final int kind;
        final String label, detail, key;
        final HomeApps.Item app;

        Row(int kind, String label, String detail, String key, HomeApps.Item app) {
            this.kind = kind;
            this.label = label;
            this.detail = detail;
            this.key = key;
            this.app = app;
        }
    }

    private final Activity activity;
    private final boolean dark, settings;
    private final List<HomeApps.Item> apps;
    private final Go go;
    private final EditText field;
    private final Face face;
    private final List<Row> rows = new ArrayList<>();
    private int lit = -1;          // the row the focus is on (0: the top hit); -1 the field
    private float rise;            // 0 hidden below the edge … 1 up
    private boolean leaving;

    /** Opens it: `apps` are the ones it may find (the Dock's and All Apps', folders opened), `settings` false in Kids mode. */
    static SearchBar show(Activity a, boolean dark, List<HomeApps.Item> apps, boolean settings, Go go) {
        SearchBar s = new SearchBar(a, dark, apps, settings, go);
        s.show();
        return s;
    }

    private SearchBar(Activity a, boolean dark, List<HomeApps.Item> apps, boolean settings, Go go) {
        // Not a fullscreen theme: adjustResize needs a window without FLAG_FULLSCREEN, so the bar sits above the keyboard.
        super(a, android.R.style.Theme_Translucent_NoTitleBar);
        this.activity = a;
        this.dark = dark;
        this.apps = apps;
        this.settings = settings;
        this.go = go;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        FrameLayout root = new FrameLayout(a);
        face = new Face(a);
        root.addView(face, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        field = new EditText(a);
        field.setSingleLine(true);
        field.setHint(Ui.tr("Search"));
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        field.setTextColor(dark ? WHITE : INK);
        field.setHintTextColor(dark ? 0x99F5F5F7 : 0x8C1C1C1E);
        field.setGravity(Gravity.CENTER_VERTICAL | (Rtl.on ? Gravity.RIGHT : Gravity.LEFT));
        field.setScaleX(Rtl.on ? -1 : 1);   // the root is mirrored; what's typed reads as it is
        field.setBackground(null);
        field.setOnEditorActionListener((v, act, e) -> {
            open(0);
            return true;
        });
        field.setOnKeyListener((v, code, e) -> {
            if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (code == KeyEvent.KEYCODE_DPAD_UP && !rows.isEmpty()) {
                lit = 0;
                face.requestFocus();
                Click.tick();
                face.invalidate();
                return true;
            }
            return code == KeyEvent.KEYCODE_DPAD_DOWN;   // nothing below the bar
        });
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a1, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a1, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                find(s.toString());
            }
        });
        root.addView(field, new FrameLayout.LayoutParams(0, 0));
        setContentView(Rtl.mirror(root));
        Window w = getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            // Dimmed by the window manager, the whole screen: this window ends at the keyboard.
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(dark ? 0.45f : 0.3f);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        setOnShowListener(d -> {
            field.requestFocus();
            animateRise(1, null);
            face.announceForAccessibility(Ui.tr("Search"));
        });
    }

    // MARK: - Finding

    private void find(String typed) {
        rows.clear();
        lit = -1;
        String q = fold(typed.trim());
        if (!q.isEmpty()) {
            List<Row> starts = new ArrayList<>(), contains = new ArrayList<>();
            for (HomeApps.Item it : apps) {
                String name = fold(it.label);
                if (name.startsWith(q)) starts.add(new Row(APP, it.label, Ui.tr("App"), null, it));
                else if (name.contains(" " + q) || (q.length() >= 3 && name.contains(q))) contains.add(new Row(APP, it.label, Ui.tr("App"), null, it));
            }
            starts.addAll(contains);
            for (int i = 0; i < starts.size() && i < MAX_APPS; i++) rows.add(starts.get(i));
            String words = typed.trim();
            Row titles = new Row(TITLES, Ui.trf("“{words}” in Movies and Shows", "words", words), Ui.tr("Search"), words, null);
            Row ask = new Row(ASK, Ui.trf("Ask Welly “{words}”", "words", words), "Welly", words, null);
            if (question(q)) {
                rows.add(ask);
                rows.add(titles);
            } else {
                rows.add(titles);
                rows.add(ask);
            }
            if (settings) {
                for (SettingsActivity.SettingsView.Catalog.Entry x : SettingsActivity.SettingsView.Catalog.find(getContext(), words, MAX_SETTINGS)) {
                    String path = SettingsActivity.SettingsView.Catalog.path(getContext(), x);
                    int start = path.indexOf(" › "), cut = path.lastIndexOf(" › ");   // its page, without "Settings"
                    rows.add(new Row(SETTING, SettingsActivity.SettingsView.Catalog.rowName(getContext(), x.row),
                            cut > start ? path.substring(start + 3, cut) : Ui.tr("Settings"), x.key, null));
                }
            }
        }
        face.invalidate();
    }

    /** "what's on", "who is", "turn off…": Welly first. */
    static boolean question(String q) {
        if (q.endsWith("?")) return true;
        String first = q.split(" ")[0];
        return q.contains(" ") && QUESTION.contains(first);
    }

    private static final java.util.Set<String> QUESTION = new java.util.HashSet<>(java.util.Arrays.asList(
            "what", "what's", "whats", "who", "who's", "how", "when", "where", "why", "which", "is", "are", "can", "should",
            "turn", "play", "set", "open", "remind", "pause", "tell", "show", "put", "dim"));

    /** Lower case without accents, so "pelé" finds "Pele". */
    static String fold(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
    }

    private void open(int i) {
        if (i < 0 || i >= rows.size() || leaving) return;
        Row r = rows.get(i);
        Click.select();
        leave(() -> {
            if (r.kind == APP) go.app(r.app);
            else if (r.kind == SETTING) go.setting(r.key);
            else if (r.kind == TITLES) go.titles(r.key);
            else go.ask(r.key);
        });
    }

    // MARK: - Coming and going

    private void leave(Runnable then) {
        if (leaving) return;
        leaving = true;
        animateRise(0, () -> {
            dismiss();
            if (then != null) then.run();
        });
    }

    @Override public void onBackPressed() {
        leave(null);
    }

    private void animateRise(float to, Runnable end) {
        ValueAnimator a = ValueAnimator.ofFloat(rise, to);
        a.setDuration(Spring.instant ? 0 : to > 0 ? 420 : 240);
        // Up: a quick rise that settles with a hint of give, as the iPhone's bar does; down: straight out.
        a.setInterpolator(to > 0 ? new PathInterpolator(0.2f, 1.1f, 0.3f, 1f) : new PathInterpolator(0.4f, 0f, 1f, 1f));
        a.addUpdateListener(v -> {
            rise = (float) v.getAnimatedValue();
            face.place();
            face.invalidate();
        });
        if (end != null) a.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator x) {
                end.run();
            }
        });
        a.start();
    }

    // MARK: - Drawing

    /** The results card and the glass capsule; takes the remote's keys while a result is lit. */
    private final class Face extends View {
        float k = 1;
        private final RectF bar = new RectF(), card = new RectF(), tmp = new RectF();
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG),
                shadow = new Paint(Paint.ANTI_ALIAS_FLAG), shine = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Shadows shadows = new Shadows();
        private TextPaint labelPaint, detailPaint;
        private float rowH;

        Face(Activity a) {
            super(a);
            setFocusable(true);
            setFocusableInTouchMode(true);
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            k = getResources().getDisplayMetrics().widthPixels / 1920f;
            shadow.setMaskFilter(new BlurMaskFilter(40 * k, BlurMaskFilter.Blur.NORMAL));
            labelPaint = new TextPaint(Ui.text(Ui.medium, 30 * k, INK));
            detailPaint = new TextPaint(Ui.text(Ui.regular, 24 * k, INK));
            rowH = 72 * k;
            float bw = 980 * k, bh = 96 * k;
            bar.set((w - bw) / 2, h - 56 * k - bh, (w + bw) / 2, h - 56 * k);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) field.getLayoutParams();
            lp.width = Math.round(bw - 120 * k);
            lp.height = Math.round(bh);
            lp.leftMargin = Math.round(bar.left + 88 * k);
            lp.topMargin = Math.round(bar.top);
            field.setLayoutParams(lp);
            post(() -> {   // as Sheet: sized inside the root's layout pass, so lay it out again after it
                field.requestLayout();
                if (lit < 0) field.requestFocus();
            });
            field.setTextSize(TypedValue.COMPLEX_UNIT_PX, 34 * k);
            field.setPadding(0, 0, 0, 0);
            shine.setShader(new LinearGradient(0, bar.top, 0, bar.top + bh * 0.5f,
                    Ui.alpha(0xFFFFFFFF, dark ? 0.16f : 0.55f), 0x00FFFFFF, Shader.TileMode.CLAMP));
            place();
        }

        /** How far below its place the glass is while it rises (past the bottom edge with its shadow at 0). */
        float drop() {
            return (1 - rise) * (getHeight() - bar.top + 60 * k);
        }

        /** How many results fit above the bar: all of them, or fewer while the keyboard is up. */
        int shown() {
            return Math.min(rows.size(), (int) ((bar.top - 84 * k) / rowH));
        }

        void place() {
            field.setTranslationY(drop());
            field.setAlpha(Math.min(1, rise * 1.5f));
        }

        @Override protected void onDraw(Canvas c) {
            if (labelPaint == null) return;
            c.save();
            c.translate(0, drop());
            if (!rows.isEmpty()) drawResults(c);
            drawBar(c);
            c.restore();
        }

        private void drawBar(Canvas c) {
            float r = bar.height() / 2;
            tmp.set(bar);
            tmp.offset(0, 16 * k);
            shadow.setColor(Ui.alpha(0xFF000000, 0.3f));
            shadows.draw(c, tmp, r, 40 * k, shadow);
            // Liquid Glass: a clear, light body, a bright rim and a sheen along its top, as the iPhone's search capsule.
            fill.setColor(dark ? 0xB8323640 : 0xD9F6F7FA);
            c.drawRoundRect(bar, r, r, fill);
            c.drawRoundRect(bar, r, r, shine);
            rim.setStyle(Paint.Style.STROKE);
            boolean on = lit < 0 && field.hasFocus();
            rim.setStrokeWidth((on ? 3 : 1.5f) * k);
            rim.setColor(on ? (dark ? WHITE : 0xFFFFFFFF) : Ui.alpha(0xFFFFFFFF, dark ? 0.22f : 0.8f));
            c.drawRoundRect(bar, r, r, rim);
            Symbols.draw(getContext(), c, "search", bar.left + 50 * k, bar.centerY(), 38 * k, dark ? 0xCCF5F5F7 : 0xB31C1C1E);
        }

        private void drawResults(Canvas c) {
            int n = shown();
            float ch = n * rowH + 24 * k;
            card.set(bar.left, bar.top - 20 * k - ch, bar.right, bar.top - 20 * k);
            tmp.set(card);
            tmp.offset(0, 16 * k);
            shadow.setColor(Ui.alpha(0xFF000000, 0.28f));
            shadows.draw(c, tmp, 36 * k, 40 * k, shadow);
            Ui.sheet(c, card, 36 * k, dark, 1, fill, rim, k);
            float pad = 32 * k, x = card.left + pad;
            for (int i = 0; i < n; i++) {
                Row row = rows.get(i);
                // The top hit is the row nearest the bar (i = 0 at the bottom).
                float bottom = card.bottom - 12 * k - i * rowH, top = bottom - rowH;
                boolean on = i == lit && hasFocus();
                if (on) {
                    tmp.set(card.left + 10 * k, top + 4 * k, card.right - 10 * k, bottom - 4 * k);
                    fill.setColor(0xFFFFFFFF);
                    c.drawRoundRect(tmp, 26 * k, 26 * k, fill);
                }
                int ink = on || !dark ? INK : WHITE;
                float cy = (top + bottom) / 2;
                drawIcon(c, row, x + 36 * k, cy, ink);
                float tx = x + 96 * k;
                detailPaint.setColor(on || !dark ? 0xFF6E6E73 : 0xFFAEAEB2);
                float dw = Math.min(detailPaint.measureText(row.detail), 360 * k);
                String detail = TextUtils.ellipsize(row.detail, detailPaint, dw, TextUtils.TruncateAt.END).toString();
                labelPaint.setColor(ink);
                String label = TextUtils.ellipsize(row.label, labelPaint, card.right - pad - dw - 32 * k - tx, TextUtils.TruncateAt.END).toString();
                Rtl.text(c, label, tx, cy + Ui.halfCap(labelPaint), labelPaint);
                Rtl.text(c, detail, card.right - pad - dw, cy + Ui.halfCap(detailPaint), detailPaint);
            }
        }

        private void drawIcon(Canvas c, Row row, float cx, float cy, int ink) {
            if (row.kind == APP) {
                tmp.set(cx - 40 * k, cy - 22.5f * k, cx + 40 * k, cy + 22.5f * k);
                go.icon(c, row.app, tmp);
                return;
            }
            String symbol = row.kind == SETTING ? "settings" : row.kind == TITLES ? "live_tv" : "sparkles";
            Symbols.draw(getContext(), c, symbol, cx, cy, 36 * k, ink);
        }

        @Override protected void onFocusChanged(boolean focused, int direction, android.graphics.Rect previous) {
            super.onFocusChanged(focused, direction, previous);
            invalidate();
        }

        @Override public boolean onKeyDown(int code, KeyEvent e) {
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (lit + 1 < shown()) {
                        lit++;
                        Click.tick();
                        announceForAccessibility(rows.get(lit).label);
                    } else {
                        Click.boundary();
                    }
                    invalidate();
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    lit--;
                    Click.tick();
                    if (lit < 0) field.requestFocus();
                    invalidate();
                    return true;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                    open(lit);
                    return true;
                default:
                    return super.onKeyDown(code, e);
            }
        }

        @Override public boolean onTouchEvent(android.view.MotionEvent e) {
            if (e.getAction() != android.view.MotionEvent.ACTION_UP) return true;
            float y = e.getY() - drop();
            if (card.contains(e.getX(), y) && !rows.isEmpty()) {
                int i = (int) ((card.bottom - 12 * k - y) / rowH);
                open(Math.max(0, Math.min(shown() - 1, i)));
            } else if (!bar.contains(e.getX(), y)) {
                leave(null);
            }
            return true;
        }
    }
}
