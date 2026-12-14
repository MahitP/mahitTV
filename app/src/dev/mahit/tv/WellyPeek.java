package dev.mahit.tv;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Choreographer;
import android.view.KeyEvent;
import android.view.View;

import java.util.List;

/**
 * Peek-A-Boo Welly (docs/notes/TODO.md Phase 4): the remote's Mic on the TV or Home tab. Welly rises halfway out of the bottom edge
 * with curious eyes and listens; what was heard goes to Welly's own brain (the Welly tab's, so it's one conversation);
 * the answer's first sentence shows in a bubble over Welly, then Welly ducks back down, and the tab never changes. OK
 * while it shows opens the whole answer (and its cards) on the Welly tab; Back sends Welly away. Drawn only while it
 * shows; the recognizer lives only while listening.
 */
final class WellyPeek extends View implements Choreographer.FrameCallback, RecognitionListener {
    /** HomeView's side: Welly's brain, and the Welly tab for the whole answer. */
    interface Host {
        void ask(String words, WellyBrain.Listener listener);
        void open(String words, WellyBrain.Reply reply);
    }

    private static final int HIDDEN = 0, LISTENING = 1, THINKING = 2, SAYING = 3;
    private static final float R = 92, BUBBLE_MAX_W = 940, QUIP_MAX = 150;

    private final Host host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final WellyBot bot = new WellyBot();
    private final WellyBot.Frame frame = new WellyBot.Frame();
    private final WellyDraw draw = new WellyDraw();
    private final Spring rise = new Spring(Spring.ORB, 0);
    private final Paint glass = new Paint(Paint.ANTI_ALIAS_FLAG), shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bubble = new RectF();
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG), hintPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private SpeechRecognizer recognizer;
    private int state = HIDDEN, asked;
    private String heard = "", hint;
    private WellyBrain.Reply reply;
    private StaticLayout lines;
    private long last;
    private boolean ticking;
    private float k = 1;

    private final Runnable duck = this::dismiss;

    WellyPeek(Context c, Host host) {
        super(c);
        this.host = host;
        glass.setColor(0xE61C1C1E);
        shadow.setColor(0x59000000);
        setVisibility(GONE);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        k = w / 1920f;
        textPaint.set(Ui.text(Ui.medium, 34 * k, 0xFFFFFFFF));
        hintPaint.set(Ui.text(Ui.regular, 24 * k, 0x99FFFFFF));
        shadow.setMaskFilter(new android.graphics.BlurMaskFilter(Math.max(1, 24 * k), android.graphics.BlurMaskFilter.Blur.NORMAL));
        fitLines();
    }

    boolean showing() {
        return state != HIDDEN;
    }

    /**
     * The Mic: Welly peeks up and listens (again, when already up; a second press while listening stops). False when
     * this TV can't listen here (no recognizer, or the microphone not allowed yet): the Welly tab takes it then.
     */
    boolean listen() {
        Context c = getContext();
        if (state == LISTENING) {
            if (recognizer != null) recognizer.stopListening();
            return true;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(c)
                || c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return false;
        try {
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(c);
                recognizer.setRecognitionListener(this);
            }
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Ui.locale().toLanguageTag());
            i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, c.getPackageName());
            recognizer.startListening(i);
        } catch (Exception e) {
            AppLog.w("Welly peek: " + e.getMessage());
            release();
            return false;
        }
        main.removeCallbacks(duck);
        asked++;   // an answer still on its way is no longer wanted
        reply = null;
        heard = "";
        state = LISTENING;
        double now = now();
        bot.setState(WellyBot.State.WIDE, now);
        bot.setExpression(WellyBot.Expression.CURIEUX, now);
        setText(Ui.tr("Listening…"), null);
        setVisibility(VISIBLE);
        rise.target = 1;
        if (Spring.instant) rise.snap(1);
        tick();
        return true;
    }

    /** Back: Welly ducks down at once, and whatever was asked is dropped. */
    void dismiss() {
        if (state == HIDDEN) return;
        main.removeCallbacks(duck);
        asked++;
        if (recognizer != null) recognizer.cancel();
        release();
        state = HIDDEN;
        rise.target = 0;
        if (Spring.instant) rise.snap(0);
        tick();
    }

    /** The home screen goes away: nothing keeps listening. */
    void pause() {
        dismiss();
        rise.snap(0);
        setVisibility(GONE);
    }

    /** While Welly peeks: OK opens the whole answer on the Welly tab, Back sends Welly away; other keys go on as usual. */
    boolean onKey(KeyEvent e) {
        if (state == HIDDEN) return false;
        int code = e.getKeyCode();
        boolean ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER;
        if (code != KeyEvent.KEYCODE_BACK && !(ok && state == SAYING)) return false;
        if (e.getAction() != KeyEvent.ACTION_UP) return true;   // acts on release, so the press doesn't reach what's below
        if (ok) {
            String words = heard;
            WellyBrain.Reply r = reply;
            dismiss();
            host.open(words, r);
        } else {
            dismiss();
        }
        return true;
    }

    // MARK: - Hearing and answering

    @Override public void onPartialResults(Bundle b) {
        String words = first(b);
        if (state != LISTENING || words.isEmpty()) return;
        heard = words;
        setText(words, null);
    }

    @Override public void onResults(Bundle b) {
        if (state != LISTENING) return;
        release();
        String words = first(b);
        if (words.isEmpty()) words = heard;
        if (words.isEmpty()) {
            dismiss();
            return;
        }
        heard = words;
        state = THINKING;
        bot.setState(WellyBot.State.THINKING, now());
        setText(words, Ui.tr("Thinking it over…"));
        int mine = ++asked;
        host.ask(words, r -> {
            if (mine != asked) return;
            say(r);
        });
    }

    /** The recognizer's errors that mean the network, not a TV without voice. */
    static boolean offline(int error) {
        return error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT || error == SpeechRecognizer.ERROR_SERVER;
    }

    @Override public void onError(int error) {
        if (state != LISTENING) return;
        release();
        if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
            dismiss();   // nothing was said: back down without a word
            return;
        }
        WellyBrain.Reply r = new WellyBrain.Reply();
        r.text = offline(error) ? Ui.tr("I couldn’t hear that: no internet connection.") : Ui.tr("Voice isn’t available on this TV. Type instead.");
        r.error = true;
        say(r);
    }

    /** The answer's first sentence in the bubble, then Welly ducks down after time enough to read it. */
    private void say(WellyBrain.Reply r) {
        reply = r;
        state = SAYING;
        double now = now();
        bot.setState(WellyBot.State.IDLE, now);
        bot.setExpression(r.error ? WellyBot.Expression.TRISTE : expression(r.mood), now);
        String quip = quip(r.text);
        boolean more = !r.cards.isEmpty() || quip.length() < r.text.trim().length();
        setText(quip, more ? Ui.tr("OK for more on the Welly tab") : null);
        if (quip.length() > 0) announceForAccessibility(quip);
        main.postDelayed(duck, readFor(quip, more));
    }

    /** How long the bubble stays: enough to read it, a little more when OK can open the rest. Pure, for tests. */
    static long readFor(String quip, boolean more) {
        return Math.min(9000, 2600 + 55L * quip.length() + (more ? 1500 : 0));
    }

    /** The first sentence (Welly's quip), cut at a word near QUIP_MAX characters. Pure, for tests. */
    static String quip(String text) {
        String t = text == null ? "" : text.trim().replaceAll("\\s+", " ");
        for (int i = 0; i < t.length() - 1; i++) {
            char ch = t.charAt(i);
            if ((ch == '.' || ch == '!' || ch == '?') && t.charAt(i + 1) == ' ' && i >= 5) {   // not after "Dr." or "Mrs."
                t = t.substring(0, i + 1);
                break;
            }
        }
        if (t.length() <= QUIP_MAX) return t;
        int cut = t.lastIndexOf(' ', (int) QUIP_MAX);
        return t.substring(0, cut > 40 ? cut : (int) QUIP_MAX).trim() + "…";
    }

    private static WellyBot.Expression expression(String mood) {
        if ("Smug".equals(mood)) return WellyBot.Expression.MALICIEUX;
        if ("Sleepy".equals(mood)) return WellyBot.Expression.ENDORMI;
        if ("On it".equals(mood)) return WellyBot.Expression.CONCENTRE;
        if ("Embarrassed".equals(mood)) return WellyBot.Expression.PANIQUE;
        return WellyBot.Expression.HEUREUX;
    }

    private static String first(Bundle b) {
        List<String> words = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return words == null || words.isEmpty() || words.get(0) == null ? "" : words.get(0).trim();
    }

    private void release() {
        if (recognizer == null) return;
        recognizer.destroy();
        recognizer = null;
    }

    @Override public void onReadyForSpeech(Bundle b) {}
    @Override public void onBeginningOfSpeech() {}
    @Override public void onRmsChanged(float v) {}
    @Override public void onBufferReceived(byte[] b) {}
    @Override public void onEndOfSpeech() {}
    @Override public void onEvent(int t, Bundle b) {}

    // MARK: - Drawing

    private void setText(String text, String hint) {
        this.hint = hint;
        textNow = text;
        fitLines();
        invalidate();
    }

    private String textNow = "";

    /** The bubble's lines, made when the words change (never while drawing): at most two, ellipsized. */
    private void fitLines() {
        if (getWidth() == 0) return;
        int max = Math.round(BUBBLE_MAX_W * k);
        float wide = Math.min(max, textPaint.measureText(textNow) + 1);
        lines = StaticLayout.Builder.obtain(textNow, 0, textNow.length(), textPaint, Math.max(1, Math.round(wide)))
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).build();
    }

    private void tick() {
        if (ticking) return;
        ticking = true;
        last = 0;
        Choreographer.getInstance().postFrameCallback(this);
    }

    @Override public void doFrame(long nanos) {
        long t = nanos / 1_000_000;
        float dt = last == 0 ? 1 / 60f : Math.min(0.05f, (t - last) / 1000f);
        last = t;
        boolean moving = rise.step(dt);
        invalidate();
        if (state != HIDDEN || moving) {
            Choreographer.getInstance().postFrameCallback(this);
        } else {
            ticking = false;
            setVisibility(GONE);
        }
    }

    private static double now() {
        return SystemClock.uptimeMillis() / 1000.0;
    }

    @Override protected void onDraw(Canvas c) {
        float up = Math.max(0, rise.value);
        if (up <= 0.001f) return;
        float r = R * k, cx = getWidth() / 2f;
        // Welly: from below the edge up to about half out, a little tilted toward whoever's there.
        float cy = getHeight() + r * 1.1f - up * r * 1.75f;
        WellyBot.Frame f = bot.sample(now(), frame);
        f.gazePitch = f.gazePitch * 0.5 + 1.2;
        c.save();
        c.translate(cx, cy);
        draw.draw(c, f, r, now(), null, Math.min(1, up * 1.4f));
        c.restore();
        if (lines == null) return;
        // The bubble over Welly: Welly's words (or what was heard), and a smaller line under them.
        float pad = 26 * k, gap = 12 * k, hintH = hint == null ? 0 : hintPaint.getTextSize() + gap;
        float bw = lines.getWidth() + 2 * pad, bh = lines.getHeight() + hintH + 2 * pad;
        if (hint != null) bw = Math.max(bw, hintPaint.measureText(hint) + 2 * pad);
        float bottom = cy - r * 1.15f, alpha = Math.min(1, up);
        bubble.set(cx - bw / 2, bottom - bh, cx + bw / 2, bottom);
        float rad = Math.min(bh / 2, 34 * k);
        shadow.setAlpha(Math.round(0x59 * alpha));
        c.drawRoundRect(bubble.left, bubble.top + 6 * k, bubble.right, bubble.bottom + 6 * k, rad, rad, shadow);
        glass.setAlpha(Math.round(0xE6 * alpha));
        c.drawRoundRect(bubble, rad, rad, glass);
        c.save();
        c.translate(cx - lines.getWidth() / 2f, bubble.top + pad);
        textPaint.setAlpha(Math.round(255 * alpha));
        Rtl.layout(c, lines);
        c.restore();
        if (hint != null) {
            hintPaint.setAlpha(Math.round(0x99 * alpha));
            Rtl.text(c, hint, cx - hintPaint.measureText(hint) / 2, bubble.bottom - pad, hintPaint);
        }
    }
}
