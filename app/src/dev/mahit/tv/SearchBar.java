package dev.mahit.tv;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.UnderlineSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Search, as iOS 26's Home Screen has it (owner's wish 2026-12-14): a Liquid Glass capsule at the bottom edge, stretched
 * out of the small one under All Apps' last row (HomeView.drawFind; OK on it, or ↓ held), the keyboard up. One field finds everything: this TV's apps and Welly's
 * settings as you type, and always Movies & Shows (TMDB, on the Welly tab) and Ask Welly. The top hit sits nearest the
 * field, as Safari's bottom bar has it; ↑ walks up the results, OK or the keyboard's Done opens the lit one. The home
 * screen frosts over behind it (ScreenBlur, as the hold menu), so the capsule and the results are clear glass.
 */
final class SearchBar extends Dialog {
    /** What a result does: the home screen does it, as its own tiles and tabs would. */
    interface Go {
        void app(HomeApps.Item it);
        void icon(Canvas c, HomeApps.Item it, RectF r);   // its tile, small
        void setting(String key);
        void titles(String words);
        void ask(String words);
        void covers(boolean on);   // this window draws the small capsule now: the home screen leaves it out
    }

    /** The small capsule (HomeView.drawFind draws it at rest, this window as it stretches), in 1920ths of the screen. */
    static final float CAP_H = 72, CAP_BOTTOM = 60, CAP_LIT = 1.1f, CAP_TEXT = 30, CAP_ICON = 32, CAP_ICON_X = 76, CAP_TEXT_X = 104;

    static float capsuleWidth(TextPaint p, String word, float k) {
        return p.measureText(word) + (CAP_TEXT_X + 60) * k;
    }

    private static final int INK = 0xFF1C1C1E, WHITE = 0xFFF5F5F7, BLUE = 0xFF0A84FF;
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
    private float rise;            // 0 the small capsule … 1 the whole bar (a little past it as it settles)
    private boolean leaving;
    private BitmapDrawable frost;   // the home screen, blurred, over the activity's window; null where the TV can't copy it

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
        if (Build.VERSION.SDK_INT >= 29) {   // iOS's caret
            float px = a.getResources().getDisplayMetrics().widthPixels / 1920f;
            GradientDrawable caret = new GradientDrawable();
            caret.setColor(BLUE);
            caret.setCornerRadius(2 * px);
            caret.setSize(Math.round(4 * px), Math.round(42 * px));
            field.setTextCursorDrawable(caret);
        }
        field.setOnEditorActionListener((v, act, e) -> {
            open(0);
            return true;
        });
        field.setOnKeyListener((v, code, e) -> {
            if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (code == KeyEvent.KEYCODE_DPAD_UP && !rows.isEmpty()) {
                lit = 0;
                face.focus.snap(0);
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
                for (UnderlineSpan u : s.getSpans(0, s.length(), UnderlineSpan.class)) s.removeSpan(u);   // the keyboard's
                find(s.toString());
            }
        });
        root.addView(field, new FrameLayout.LayoutParams(0, 0));
        setContentView(Rtl.mirror(root));
        Window w = getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        setOnDismissListener(d -> {
            if (frost != null) activity.getWindow().getDecorView().getOverlay().remove(frost);
            go.covers(false);
        });
        setOnShowListener(d -> {
            field.requestFocus();
            Handler main = new Handler(Looper.getMainLooper());
            // Once this window has drawn its capsule the home screen drops its own, and is copied without it.
            main.postDelayed(() -> {
                if (isShowing()) go.covers(true);
            }, 2 * FRAME_MS);
            main.postDelayed(() -> ScreenBlur.capture(a, main, this::frosted), 5 * FRAME_MS);
            main.postDelayed(() -> frosted(null), 450);   // a TV that never answers: over a plain veil
            face.announceForAccessibility(Ui.tr("Search"));
        });
    }

    /** The home screen's frosted copy is ready (null: it couldn't be copied): over the activity, which the keyboard never resizes. */
    private void frosted(Bitmap b) {
        if (frost != null || leaving || !isShowing()) return;
        View under = activity.getWindow().getDecorView();
        if (b != null) {
            new Canvas(b).drawColor(dark ? 0x59000000 : 0x1F000000);
        } else {   // a plain veil
            b = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
            b.eraseColor(0x8C000000);
        }
        frost = new BitmapDrawable(activity.getResources(), b);
        frost.setBounds(0, 0, under.getWidth(), under.getHeight());
        frost.setAlpha(0);
        under.getOverlay().add(frost);
        animateRise(1, null);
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
                if (name.startsWith(q)) starts.add(new Row(APP, it.label, "", null, it));
                else if (name.contains(" " + q) || (q.length() >= 3 && name.contains(q))) contains.add(new Row(APP, it.label, "", null, it));
            }
            starts.addAll(contains);
            for (int i = 0; i < starts.size() && i < MAX_APPS; i++) rows.add(starts.get(i));
            String words = typed.trim();
            Row titles = new Row(TITLES, Ui.trf("“{words}” in Movies and Shows", "words", words), "", words, null);
            Row ask = new Row(ASK, Ui.trf("Ask Welly “{words}”", "words", words), "", words, null);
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
        face.settle();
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
        InputMethodManager keyboard = activity.getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(field.getWindowToken(), 0);   // the capsule's place is under it
        animateRise(0, () -> {
            go.covers(false);
            // The home screen has drawn its capsule again before this window goes, so it never blinks.
            face.postDelayed(this::dismiss, 2 * FRAME_MS);
            if (then != null) then.run();
        });
    }

    @Override public void onBackPressed() {
        leave(null);
    }

    private static final long FRAME_MS = 17;

    private void animateRise(float to, Runnable end) {
        ValueAnimator a = ValueAnimator.ofFloat(rise, to);
        a.setDuration(Spring.instant ? 0 : to > 0 ? 560 : 300);
        // Open: it stretches a little past its width and settles (BetterTab's bar); closed: straight back in.
        a.setInterpolator(to > 0 ? new PathInterpolator(0.3f, 1.42f, 0.45f, 1f) : new PathInterpolator(0.3f, 0f, 0.2f, 1f));
        a.addUpdateListener(v -> {
            rise = (float) v.getAnimatedValue();
            if (frost != null) frost.setAlpha(Math.round(255 * Ui.clamp(rise)));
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
        /** The lit row, gliding; the results' height; how far the bar still is from its place once the keyboard moved it. */
        final Spring focus = new Spring(Spring.SNAPPY_FOCUS, 0);
        private final Spring tall = new Spring(Spring.SHEET_OPEN, 0).px(), shift = new Spring(Spring.SHEET_OPEN, 0).px();
        private final RectF bar = new RectF(), card = new RectF(), tmp = new RectF();
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG),
                shadow = new Paint(Paint.ANTI_ALIAS_FLAG), badge = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path shape = new Path(), squircle = new Path();
        private final Shadows shadows = new Shadows();
        private final LinearGradient[] badges = new LinearGradient[4];   // by Row.kind
        /** The bar as it is now, between the small capsule and `bar`. */
        private final RectF now = new RectF();
        private TextPaint labelPaint, detailPaint, wordPaint;
        private float capsule;
        private float rowH, side;
        private long last;
        private boolean moving;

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
            wordPaint = new TextPaint(Ui.text(Ui.medium, CAP_TEXT * k, INK));
            capsule = capsuleWidth(wordPaint, Ui.tr("Search"), k);
            rowH = 76 * k;
            side = 46 * k;
            Corners.continuous(squircle, side, side, side * 0.225f);
            badges[SETTING] = new LinearGradient(0, 0, 0, side, 0xFFA1A1A6, 0xFF636366, Shader.TileMode.CLAMP);
            badges[TITLES] = new LinearGradient(0, 0, 0, side, 0xFF48A5FF, 0xFF0A6CFF, Shader.TileMode.CLAMP);
            badges[ASK] = new LinearGradient(0, 0, 0, side, 0xFF4FD8B8, 0xFF1FA287, Shader.TileMode.CLAMP);
            float bw = 980 * k, bh = 96 * k, was = bar.top;
            bar.set((w - bw) / 2, h - 56 * k - bh, (w + bw) / 2, h - 56 * k);
            if (oh > 0 && !Spring.instant) {   // the keyboard came or went: the bar slides there, as the iPhone's does
                shift.value += was - bar.top;
                shift.velocity = 0;
            }
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) field.getLayoutParams();
            lp.width = Math.round(bw - 136 * k);
            lp.height = Math.round(bh);
            lp.leftMargin = Math.round(bar.left + 96 * k);
            lp.topMargin = Math.round(bar.top);
            field.setLayoutParams(lp);
            post(() -> {   // as Sheet: sized inside the root's layout pass, so lay it out again after it
                field.requestLayout();
                if (lit < 0) field.requestFocus();
            });
            field.setTextSize(TypedValue.COMPLEX_UNIT_PX, 34 * k);
            field.setPadding(0, 0, 0, 0);
            settle();
            place();
        }

        /** Where the bar is: the lit capsule's shape stretching into it, flatter midway, then following the keyboard. */
        void stretch() {
            float r = rise, half = lerp(capsule * CAP_LIT, bar.width(), r) / 2;
            float tall = lerp(CAP_H * CAP_LIT * k, bar.height(), r) * (1 - 0.36f * Math.max(0, r * (1 - r))) / 2;
            // The capsule stands at the screen's bottom, which the keyboard took from this window.
            float from = (1080 - CAP_BOTTOM - CAP_H / 2) * k;
            float cy = lerp(from, bar.centerY() + shift.value, Ui.clamp(r));
            now.set(bar.centerX() - half, cy - tall, bar.centerX() + half, cy + tall);
        }

        private float lerp(float a, float b, float t) {
            return a + (b - a) * t;
        }

        /** How much the field has taken over from the capsule's word: the last of the stretch. */
        private float typing() {
            return Ui.clamp(rise * 4 - 3);
        }

        /** How many results fit above the bar: all of them, or fewer while the keyboard is up. */
        int shown() {
            return Math.min(rows.size(), (int) ((bar.top - 84 * k) / rowH));
        }

        void place() {
            stretch();
            field.setTranslationY(now.centerY() - bar.centerY());
            field.setAlpha(typing());
        }

        /** Sends the springs to where things are now, and draws until they rest. */
        void settle() {
            int n = rowH > 0 ? shown() : 0;
            tall.target = n == 0 ? 0 : n * rowH + 24 * k;
            if (lit >= 0) focus.target = lit;
            if (!moving) {
                moving = true;
                last = System.nanoTime();
                postOnAnimation(frame);
            }
            invalidate();
        }

        private final Runnable frame = new Runnable() {
            @Override public void run() {
                long now = System.nanoTime();
                float dt = (now - last) / 1e9f;
                last = now;
                moving = tall.step(dt) | shift.step(dt) | focus.step(dt);
                place();
                invalidate();
                if (moving) postOnAnimation(this);
            }
        };

        @Override protected void onDraw(Canvas c) {
            if (labelPaint == null) return;
            if (tall.value * rise > 1) {
                c.save();
                c.translate(0, now.centerY() - bar.centerY());
                drawResults(c);
                c.restore();
            }
            drawBar(c);
        }

        /** Liquid Glass over the frosted screen: a thin clear body, light caught along its top and, fainter, its bottom edge. */
        private void glass(Canvas c, RectF r, float radius, float alpha) {
            tmp.set(r);
            tmp.offset(0, 18 * k);
            shadow.setColor(Ui.alpha(0xFF000000, (dark ? 0.26f : 0.16f) * alpha));
            shadows.draw(c, tmp, radius, 40 * k, shadow);
            Corners.continuous(shape, r.width(), r.height(), radius);
            c.save();
            c.translate(r.left, r.top);
            fill.setColor(Ui.alpha(dark ? 0x803A3F4C : 0xADFFFFFF, alpha));
            if (radius * 2 >= r.height()) c.drawRoundRect(0, 0, r.width(), r.height(), radius, radius, fill);
            else c.drawPath(shape, fill);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(1.5f * k);
            for (int i = 0; i < 2; i++) {   // the whole edge, then its top alone, brighter
                rim.setColor(Ui.alpha(0xFFFFFFFF, (dark ? (i == 0 ? 0.16f : 0.34f) : (i == 0 ? 0.45f : 0.9f)) * alpha));
                c.save();
                if (i == 1) c.clipRect(-2 * k, -2 * k, r.width() + 2 * k, radius * 0.42f);
                if (radius * 2 >= r.height()) c.drawRoundRect(0, 0, r.width(), r.height(), radius, radius, rim);
                else c.drawPath(shape, rim);
                c.restore();
            }
            c.restore();
        }

        private void drawBar(Canvas c) {
            float r = Ui.clamp(rise), white = Ui.clamp(1 - 2 * r), cy = now.centerY();
            glass(c, now, now.height() / 2, 1);
            if (white > 0) {   // the lit capsule's white clears into glass
                fill.setColor(Ui.alpha(0xFFFFFFFF, white));
                c.drawRoundRect(now, now.height() / 2, now.height() / 2, fill);
            }
            Symbols.draw(getContext(), c, "search", now.left + lerp(CAP_ICON_X * CAP_LIT, 56, r) * k, cy,
                    lerp(CAP_ICON * CAP_LIT, 38, r) * k, HomeView.blend(dark ? 0xB3F5F5F7 : 0x991C1C1E, INK, white));
            float word = 1 - typing();
            if (word > 0) {   // "Search" slides to where the field's own hint takes over
                float s = lerp(CAP_LIT, 34 / CAP_TEXT, r);
                c.save();
                c.translate(now.left + lerp(CAP_TEXT_X * CAP_LIT, 96, r) * k, cy);
                c.scale(s, s);
                wordPaint.setColor(Ui.alpha(HomeView.blend(dark ? 0x99F5F5F7 : 0x8C1C1C1E, INK, white), word));
                Rtl.text(c, Ui.tr("Search"), 0, Ui.halfCap(wordPaint), wordPaint);
                c.restore();
            }
        }

        private void drawResults(Canvas c) {
            int n = shown();
            float up = tall.value * Ui.clamp(rise), a = Ui.clamp(up / rowH);   // closing, they go back into the bar
            card.set(bar.left, bar.top - 20 * k - up, bar.right, bar.top - 20 * k);
            glass(c, card, Math.min(Ui.PANEL_R * k, card.height() / 2), a);
            c.save();
            c.clipRect(card);   // the rows come and go under the glass's moving edge
            float bottom = card.bottom - 12 * k, x = card.left + 70 * k, tx = card.left + 128 * k, end = card.right - 40 * k;
            boolean walking = lit >= 0 && hasFocus();
            if (walking) {   // tvOS's white platter, gliding between the rows
                tmp.set(card.left + 10 * k, bottom - (focus.value + 1) * rowH + 3 * k, card.right - 10 * k, bottom - focus.value * rowH - 3 * k);
                fill.setColor(0xFFFFFFFF);
                c.drawRoundRect(tmp, 34 * k, 34 * k, fill);
            }
            for (int i = 0; i < n; i++) {
                Row row = rows.get(i);
                float low = bottom - i * rowH, cy = low - rowH / 2;   // the top hit (0) is the row nearest the bar
                boolean on = walking && Math.abs(focus.value - i) < 0.5f;
                int ink = on || !dark ? INK : WHITE;
                // iOS's hairline between rows, gone beside the platter.
                if (i > 0 && (!walking || focus.value < i - 1.5f || focus.value > i + 0.5f)) {
                    fill.setColor(Ui.alpha(dark ? 0xFFFFFFFF : 0xFF000000, dark ? 0.13f : 0.1f));
                    c.drawRect(tx, low - 0.75f * k, end, low + 0.75f * k, fill);
                }
                drawIcon(c, row, x, cy);
                detailPaint.setColor(on || !dark ? 0xFF5F5F64 : 0xFFC7C7CC);
                float dw = Math.min(detailPaint.measureText(row.detail), 360 * k);
                labelPaint.setColor(ink);
                String label = TextUtils.ellipsize(row.label, labelPaint, end - dw - 24 * k - tx, TextUtils.TruncateAt.END).toString();
                Rtl.text(c, label, tx, cy + Ui.halfCap(labelPaint), labelPaint);
                if (dw > 0) {
                    String detail = TextUtils.ellipsize(row.detail, detailPaint, dw, TextUtils.TruncateAt.END).toString();
                    Rtl.text(c, detail, end - dw, cy + Ui.halfCap(detailPaint), detailPaint);
                }
            }
            c.restore();
        }

        /** An app's own tile; a setting, a title and Welly as iOS app icons: a white symbol on a coloured squircle. */
        private void drawIcon(Canvas c, Row row, float cx, float cy) {
            if (row.kind == APP) {
                tmp.set(cx - 40 * k, cy - 22.5f * k, cx + 40 * k, cy + 22.5f * k);
                go.icon(c, row.app, tmp);
                return;
            }
            c.save();
            c.translate(cx - side / 2, cy - side / 2);
            badge.setShader(badges[row.kind]);
            c.drawPath(squircle, badge);
            c.restore();
            String symbol = row.kind == SETTING ? "settings" : row.kind == TITLES ? "live_tv" : "sparkles";
            Symbols.draw(getContext(), c, symbol, cx, cy, 30 * k, 0xFFFFFFFF);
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
                    settle();
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    lit--;
                    Click.tick();
                    if (lit < 0) field.requestFocus();
                    settle();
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
            float y = e.getY() - (now.centerY() - bar.centerY());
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
