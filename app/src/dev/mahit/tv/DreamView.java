package dev.mahit.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Choreographer;
import android.view.View;

import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The screensaver, in the same style as the home screen:
 *  - the recommendations' photos in full screen, one every 30 s, with a slow zoom and pan (the "Ken Burns" effect of
 *    the Apple TV photos) and a crossfade between them; each photo is loaded 10% larger than the screen, so the zoom
 *    never upscales it;
 *  - top right, like the iPhone lock screen: the date with the weather, the big Liquid Glass clock (the photo shows
 *    through the digits, bent at the edges; Shaders.GLASS_TEXT) and the compact prices;
 *  - bottom left, the photo's caption: the time-of-day label ("TONIGHT"), the title, and genre · runtime · service.
 * Dark scrims only where there is text, stronger where the photo is bright. Any key exits (as on Apple TV); with Watch
 * from the screensaver on (Prefs.saverWatch), OK first opens the title in its app, and the caption says so.
 * With your own photos on (Photos), those instead, without a caption.
 * Without photos (no TMDB key, or before the first fetch): the big clock over the Frosted Horizon (dark ink by day,
 * white at night, as the lock screen).
 * Settings → Screensaver (Prefs.saverStyle) picks the look:
 *  - "nature": a depth-layered scene: the photo, a giant clock filled with the scene's frosted glass (Antonio, or
 *    Varela Round with Clock Style "rounded", Prefs.saverClock), and the scene's foreground cut out over the clock (the
 *    water scene redraws a wetter clock below its waterline); the date and weather above it in Inter. One scene
 *    (Prefs.saverScene) or a new one every minute, cross-fading; each frame is drawn once a minute in the background
 *    (adapted from tvOS-Launcher, Apache-2.0);
 *  - "aurora": the Aurora sky (Android 13+; a still gradient before) with the centered clock, in Liquid Glass on 13+;
 *  - "aerials": the four stills in assets/aerials through the photos' own pipeline (30 s each, Ken Burns, 3 s
 *    crossfade, the glass clock in the corner), without a caption;
 *  - "landscapes": five real places (assets/landscapes, from couch-tv: Wikimedia Commons photos under Creative
 *    Commons, CREDITS in assets/licenses) the same way as the Aerials; each place and its photographer show at the
 *    bottom left as it comes in (the licences ask for the credit), and again on ↓, ← or →;
 *  - "black": only a dim clock and the date (white at 55%) drifting slowly across a black screen, against burn-in;
 *  - "welly": Sleepy Welly (WellyNap), our take on tvOS's Snoopy: Welly napping on a hill under the night or day sky.
 */
final class DreamView extends View implements Choreographer.FrameCallback, HomeData.Listener, Recs.Listener {
    // The first photo dissolves in over 1.2 s while the whole screen settles from 1.06× (docs/notes/ANIMATIONS-SPEC.md §2.5).
    private static final long SHOW_MS = 30_000, FADE_MS = 3_000, FIRST_MS = 1_200;
    private static final float ENTRY_ZOOM = 0.06f;
    /** Animations off (Settings: animator duration scale 0): the first photo is there at once, without the zoom. */
    private boolean instant;
    private static final float ZOOM = 0.1f;
    /** Photos 10% larger than the screen (the zoom goes up to 1.1 without upscaling). */
    private static final int PW = 2112, PH = 1188;
    private static final float MARGIN = 80, RIGHT = 1840, TITLE_W = 900, META_BASE = 1008;
    private static final float DATE_BASE = 92, CLOCK_TOP = 120, CLOCK_SIZE = 200, QUOTES_GAP = 52;
    private static final double DRIFT_PERIOD_S = 600, BLACK_DRIFT_S = 900;
    private static final int PHOTOS = 0, NATURE = 1, AURORA = 2, AERIALS = 3, BLACK = 4, LANDSCAPES = 5, WELLY = 6;
    /** The Aurora's pace and shade on the screensaver (slower and a little darker than the home screen's). */
    private static final float AURORA_SPEED = 0.45f, AURORA_DIM = 0.08f;
    private static final String[] AERIALS_FILES = {"coast", "valley", "earth", "aurora"};
    /** Where each still was filmed (Wallpaper's titles), for the caption: place names, as Apple shows them. */
    private static final String[] AERIAL_PLACES = {"Iceland Coast", "Yosemite Valley", "New York from Above", "North America Aurora"};
    /** The Landscapes: file, place, photographer and licence (Wikimedia Commons, via couch-tv). */
    private static final String[][] LANDSCAPES_INFO = {
        {"vang-vieng-sunset", "Vang Vieng, Laos", "Basile Morin", "CC BY-SA 4.0"},
        {"grose-valley", "Grose Valley, Blue Mountains, Australia", "Diliff", "CC BY-SA 3.0"},
        {"aresquiers-beach", "Aresquiers Beach, France", "Christian Ferrer", "CC BY 4.0"},
        {"tessellated-pavement", "Tessellated Pavement, Tasmania", "JJ Harrison", "CC BY-SA 2.5"},
        {"albury-storm", "Albury, Australia", "Thennicke", "CC BY-SA 4.0"},
    };
    /** Shuffle (tvOS 27.2): Aerials, Portraits (our Nature Clock), Memories (the photos) and the Aurora, 20 minutes each. */
    private static final long SHUFFLE_MS = 20 * 60_000L;
    private long shuffleSlot = -1;
    /** The place's name (tvOS 12): bottom left for 4 s after ↓, ← or →; when it was asked for (uptime), 0 for never. */
    private long placeAt;
    private Paint placePaint;
    // The high and low and the stale prices line, made again only when they change (drawn on every frame).
    private String range = "", staleLine = "", staleFor = "";
    private HomeData.Weather rangeWeather;
    private int rangeGeneration = -1, rangePrefs = -1, staleGeneration = -1;

    /** One photo on screen: the image, its motion (zooming in or out, toward a corner) and its caption. */
    private static final class Slide {
        final Recs.Pick pick;
        final Bitmap image, frost;
        final BitmapShader shader;    // the frosted version, for the clock's glass
        final float lightCaption, lightClock;
        final boolean zoomIn;
        final float panX, panY;
        final Recording caption = Recording.create("caption");
        long startedAt;

        Slide(Recs.Pick pick, Bitmap image, Bitmap frost, float lightCaption, float lightClock, int n) {
            this.pick = pick;
            this.image = image;
            this.frost = frost;
            shader = new BitmapShader(frost, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            Frost.filter(shader, BitmapShader.FILTER_MODE_LINEAR);
            this.lightCaption = lightCaption;
            this.lightClock = lightClock;
            zoomIn = n % 2 == 0;
            // Toward one of the corners, alternating, without repeating the previous one.
            panX = (n / 2) % 2 == 0 ? 0.8f : -0.8f;
            panY = n % 3 == 0 ? -0.6f : 0.6f;
        }
    }

    /** The glass clock's digits, rendered once a minute in the background. */
    private static final class Glass {
        final String text;
        final Bitmap slope, cover, shadow;
        final int x, y;
        final float inkTop, inkHeight;

        Glass(String text, Bitmap slope, Bitmap cover, Bitmap shadow, int x, int y, float inkTop, float inkHeight) {
            this.text = text;
            this.slope = slope;
            this.cover = cover;
            this.shadow = shadow;
            this.x = x;
            this.y = y;
            this.inkTop = inkTop;
            this.inkHeight = inkHeight;
        }
    }

    private final HomeData data;
    private final Recs recs;
    private final NowPlaying.Watch playing;
    private final TextPaint fit = new TextPaint();
    private String playingCorner, playingBottom;
    private float playingCornerWidth, playingBottomWidth, cornerCap, bottomCap, cornerBase;
    // The bars before what's playing move on every frame (drawn over the recorded text, which stays still).
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF barRect = new RectF();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Recording content = Recording.create("clock");     // without photos: the clock over the aurora
    private final Recording chrome = Recording.create("corner");     // date, weather, prices and the clock's shadow
    private final Matrix matrix = new Matrix();
    private final float[] placeA = new float[3], placeB = new float[3];
    private final Paint photoPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint shadowPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint glassPaint = new Paint();
    private final Set<String> failed = new HashSet<>();     // Recs.key: a movie and a series can have the same ID
    private RuntimeShader glassShader;
    private boolean running, dirty = true, chromeDirty = true;
    private boolean fallback;       // the Frosted Horizon with the clock (no photos)
    private boolean decoding;
    private int generation, slides;
    private Slide current, incoming, prepared;
    private boolean back;   // ← over Aerials: the next one to load is the one before the current one
    private Glass glass;
    private String glassFor = "";
    private long startedAt, firstAt, lastFrame;
    private int w, h;
    private float k = 1;
    private long minute = -1;
    private String clock = "", date = "";
    // The Horizon behind the clock without photos; the ink over it.
    private boolean night = true;
    private int ink = 0xF2FFFFFF;
    private Bitmap horizon;
    private final RectF screen = new RectF();
    private final Paint horizonPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private int mode = PHOTOS;
    // ↑ over the screensaver (docs/notes/TODO.md Phase 3): the next look in Settings' order, for the rest of this run, or -1.
    private static final int[] LOOKS = {PHOTOS, NATURE, AURORA, AERIALS, LANDSCAPES, BLACK, WELLY};
    private int chosen = -1;
    // Aurora: the sky, and its frosted copy that the glass digits bend (made once a second, off the frame).
    private Scene sky;
    // Sleepy Welly: the scene, built at the screen's size.
    private final WellyNap nap = new WellyNap();
    private Frost skyFrost;
    private boolean frostReady;   // the glass shader has the sky's frost (not a photo of an earlier run)
    // Aerials: the stills, copied once to the cache so they load as your photos do.
    private final java.util.ArrayList<Recs.Pick> aerials = new java.util.ArrayList<>();
    private boolean aerialsReady;
    // Nature: the shown frame, the one fading in over it, which scene, and the scene's pictures (the worker's only).
    private boolean rendering, natureStale = true;   // stale: the minute, the date or the weather changed
    private boolean natureRounded;
    private int natureFixed = -1;   // Prefs.saverScene's index, or -1: a new scene every minute
    private Bitmap natureShown, natureIncoming;
    private long natureIncomingAt, natureSceneAt;
    private int natureScene = -1;
    private String natureFor = "";
    private Nature.Loaded natureLoaded;
    private Paint datePaint, clockPaint, weatherPaint, weatherDim, quotePaint, stalePaint;
    private Paint cornerDate, cornerQuote, cornerStale, cornerClock, labelPaint, metaPaint, hintPaint;
    private TextPaint titlePaint;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            if (shuffleSlot >= 0 && System.currentTimeMillis() / SHUFFLE_MS != shuffleSlot) {
                // Shuffle: this part of the day is over, the next look takes over (start() posts the next tick).
                stop();
                start();
                return;
            }
            playing.start();   // the listener allowed after the screensaver started (a no-op once watching)
            data.refreshIfStale();
            recs.refreshIfStale();
            recs.prefetchAll();
            dirty = true;
            chromeDirty = true;
            prepareNext();
            handler.postDelayed(this, 60_000);
        }
    };

    /** The Aurora's frosted copy for the glass digits, once a second (it moves slowly; never made while drawing). */
    private final Runnable frostTick = new Runnable() {
        @Override public void run() {
            if (!running || mode != AURORA) return;
            updateFrost();
            handler.postDelayed(this, 1000);
        }
    };

    DreamView(Context c) {
        super(c);
        data = HomeData.get(c);
        recs = Recs.get(c);
        playing = new NowPlaying.Watch(c, () -> {
            fitPlaying();
            onData();
        });
        content.setUseCompositingLayer(true, null);
        try {
            glassShader = new RuntimeShader(Shaders.GLASS_TEXT);
            glassPaint.setShader(glassShader);
        } catch (RuntimeException | LinkageError e) {   // Android 8 to 12: no AGSL
            AppLog.w("glass clock unavailable: " + e.getMessage());
            glassShader = null;
        }
        shadowPaint.setColor(0xFF000000);
    }

    void start() {
        if (running) return;
        running = true;
        if (worker.isShutdown()) worker = Executors.newSingleThreadExecutor();
        startedAt = clock();
        lastFrame = 0;
        instant = Spring.reduced(getContext());
        failed.clear();
        String style = Prefs.saverStyle();
        shuffleSlot = chosen < 0 && "shuffle".equals(style) ? System.currentTimeMillis() / SHUFFLE_MS : -1;
        mode = chosen >= 0 ? chosen : shuffleSlot >= 0 ? shuffleMode(shuffleSlot) : mode(style);
        placeAt = 0;
        handler.removeCallbacks(tick);
        Choreographer.getInstance().removeFrameCallback(this);
        natureFixed = Nature.index(Prefs.saverScene());
        natureRounded = "rounded".equals(Prefs.saverClock());
        night = Wallpaper.dark(Prefs.wallpaper(), data.isNight(System.currentTimeMillis()));
        applyInk();
        natureFor = "";
        natureStale = true;
        dirty = true;
        glassFor = "";
        if (mode == AURORA) startAurora();
        nap.instant(instant);
        nap.night(data.sunDown(System.currentTimeMillis()));
        aerialsReady = false;
        if (stills()) loadAerials();
        fallback = mode == PHOTOS && photos().isEmpty();
        data.addListener(this);
        recs.addListener(this);
        data.refreshIfStale();
        recs.refreshIfStale();
        recs.prefetchAll();
        Photos.importInbox(getContext(), () -> { if (running) prepareNext(); });
        prepareNext();
        handler.postDelayed(tick, 60_000);
        playing.start();
        Choreographer.getInstance().postFrameCallback(this);
        invalidate();
    }

    void stop() {
        if (!running) return;
        running = false;
        generation++;
        decoding = false;
        Choreographer.getInstance().removeFrameCallback(this);
        handler.removeCallbacks(tick);
        handler.removeCallbacks(frostTick);
        frostReady = false;
        playing.stop();
        data.removeListener(this);
        recs.removeListener(this);
        // The photos stay in GPU memory until the garbage collector runs: release them now (after the last frame).
        final java.util.Set<Bitmap> gone = new java.util.HashSet<>();
        for (Slide s : new Slide[] {current, incoming, prepared}) {
            if (s == null) continue;
            gone.add(s.image);
            gone.add(s.frost);
        }
        for (Bitmap b : new Bitmap[] {natureShown, natureIncoming}) if (b != null) gone.add(b);
        if (!gone.isEmpty()) handler.postDelayed(() -> { for (Bitmap b : gone) b.recycle(); }, 1000);
        current = incoming = prepared = null;
        back = false;
        natureShown = natureIncoming = null;
        rendering = false;
        natureScene = -1;
        if (!worker.isShutdown()) worker.execute(() -> {
            if (natureLoaded != null) natureLoaded.recycle();
            natureLoaded = null;
        });
        glass = null;
        slides = 0;
        glassFor = "";
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        worker.shutdownNow();
    }

    @Override public void onData() {
        dirty = true;
        natureStale = true;
        chromeDirty = true;
        invalidate();
    }

    @Override public void onRecs() {
        if (running) prepareNext();
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        w = width;
        h = height;
        k = w / 1920f;
        screen.set(0, 0, w, h);
        content.setPosition(0, 0, w, h);
        chrome.setPosition(0, 0, w, h);
        // Without photos (the clock over the aurora).
        if (sky != null) sky.setSize(w, h);
        nap.size(w, h);
        if (mode == AURORA && running) updateFrost();
        datePaint = Ui.text(Ui.semibold, 36 * k, 0xD9FFFFFF);
        datePaint.setTextAlign(Paint.Align.CENTER);
        clockPaint = Ui.numbers(Ui.thin, 280 * k, 0xF2FFFFFF);
        clockPaint.setTextAlign(Paint.Align.CENTER);
        clockPaint.setLetterSpacing(-0.01f);
        weatherPaint = Ui.numbers(Ui.medium, 30 * k, 0xC7FFFFFF);
        weatherDim = Ui.numbers(Ui.regular, 28 * k, 0x80FFFFFF);
        quotePaint = Ui.numbers(Ui.medium, 24 * k, 0x99FFFFFF);
        stalePaint = Ui.text(Ui.regular, Ui.MIN_TEXT * k, 0x59FFFFFF);
        stalePaint.setTextAlign(Paint.Align.CENTER);
        // With photos: the corner (date, clock, prices) and the caption.
        cornerDate = Ui.numbers(Ui.semibold, 30 * k, 0xEBFFFFFF);
        cornerQuote = Ui.numbers(Ui.regular, 23 * k, 0xC7FFFFFF);
        cornerStale = Ui.text(Ui.medium, Ui.MIN_TEXT * k, 0x99FFFFFF);
        cornerClock = Ui.numbers(Ui.displaySemibold, CLOCK_SIZE * k, 0xF2FFFFFF);
        labelPaint = Ui.text(Ui.medium, 25 * k, 0xB8FFFFFF);
        labelPaint.setLetterSpacing(0.1f);
        titlePaint = new TextPaint(Ui.text(Ui.displayMedium, 76 * k, 0xFFFFFFFF));
        titlePaint.setLetterSpacing(0.005f);
        metaPaint = Ui.text(Ui.medium, 29 * k, 0xC7FFFFFF);
        hintPaint = Ui.text(Ui.regular, 24 * k, 0x99FFFFFF);
        metaPaint.setLetterSpacing(0.014f);
        Symbols.warmWeather(getContext(), 30 * k);   // the corner's
        Symbols.warmWeather(getContext(), 32 * k);   // under the clock
        for (Paint p : new Paint[] {cornerDate, cornerQuote, cornerStale, cornerClock, labelPaint, titlePaint, metaPaint, barPaint}) {
            p.setShadowLayer(18 * k, 0, 2 * k, 0x8C000000);   // with the lighter scrims, a little more shadow
        }
        applyInk();
        natureFor = "";
        natureStale = true;
        fitPlaying();
        glassFor = "";
        dirty = true;
        chromeDirty = true;
        for (Slide s : new Slide[] {current, incoming, prepared}) if (s != null) recordCaption(s);
    }

    // MARK: - Photos

    /** The look after this one in Settings' order (Shuffle isn't one: it's the looks taking turns). Pure, for tests. */
    static int nextLook(int now) {
        for (int i = 0; i < LOOKS.length; i++) if (LOOKS[i] == now) return LOOKS[(i + 1) % LOOKS.length];
        return LOOKS[0];
    }

    /** Shuffle's look for this part of the day. */
    private static int shuffleMode(long slot) {
        int[] looks = {AERIALS, NATURE, PHOTOS, LANDSCAPES, AURORA};
        return looks[(int) (slot % looks.length)];
    }

    private static int mode(String style) {
        switch (style) {
            case "nature": return NATURE;
            case "aurora": return AURORA;
            case "aerials": return AERIALS;
            case "landscapes": return LANDSCAPES;
            case "black": return BLACK;
            case "welly": return WELLY;
            default: return PHOTOS;
        }
    }

    /** The Aerials' stills when they're the look; else your photos when they are on, otherwise the picks'. */
    private List<Recs.Pick> photos() {
        if (stills()) return aerials;
        return Photos.on(getContext()) ? Photos.picks(getContext()) : recs.showcase();
    }

    /** A look of bundled stills (Aerials, Landscapes): through the photos' own pipeline, with no caption of their own. */
    private boolean stills() {
        return mode == AERIALS || mode == LANDSCAPES;
    }

    /** Copies the look's stills to the cache once (a file, as your photos), then the first one comes in. */
    private void loadAerials() {
        final boolean land = mode == LANDSCAPES;
        final String folder = land ? "landscapes" : "aerials";
        final String[] files = new String[land ? LANDSCAPES_INFO.length : AERIALS_FILES.length];
        for (int i = 0; i < files.length; i++) files[i] = land ? LANDSCAPES_INFO[i][0] : AERIALS_FILES[i];
        final Context c = getContext().getApplicationContext();
        final int gen = generation;
        worker.execute(() -> {
            final java.util.ArrayList<Recs.Pick> list = new java.util.ArrayList<>();
            File dir = new File(c.getCacheDir(), folder);
            for (int i = 0; i < files.length; i++) {
                File f = new File(dir, files[i] + ".jpg");
                try {
                    if (f.length() == 0) copyAsset(c, folder + "/" + files[i] + ".jpg", f);
                    Recs.Pick p = new Recs.Pick();
                    p.kind = "aerial";
                    p.id = i;
                    p.photo = f;
                    list.add(p);
                } catch (java.io.IOException e) {
                    AppLog.w("screensaver: " + folder + " " + files[i] + ": " + e.getMessage());
                }
            }
            handler.post(() -> {
                if (gen != generation || !running) return;
                aerials.clear();
                aerials.addAll(list);
                aerialsReady = true;
                prepareNext();
            });
        });
    }

    private static void copyAsset(Context c, String asset, File to) throws java.io.IOException {
        File dir = to.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) throw new java.io.IOException("can't make " + dir);
        File part = new File(to.getPath() + ".part");
        try (java.io.InputStream in = c.getAssets().open(asset); java.io.OutputStream out = new java.io.FileOutputStream(part)) {
            byte[] buffer = new byte[16384];
            int n;
            while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
        }
        if (!part.renameTo(to)) throw new java.io.IOException("can't write " + to);
    }

    /** Loads the next photo in the background (one at a time); once ready, it comes in at the right moment. */
    private void prepareNext() {
        if (!running || (mode != PHOTOS && !stills()) || decoding || prepared != null) return;
        if (stills() && !aerialsReady) return;
        List<Recs.Pick> list = photos();
        if (list.isEmpty()) return;
        Slide last = incoming != null ? incoming : current;
        int start = 0, dir = back ? -1 : 1, n = list.size();
        if (last != null) {
            for (int i = 0; i < n; i++) {
                if (Recs.key(list.get(i)).equals(Recs.key(last.pick))) {
                    start = i + dir;
                    break;
                }
            }
        }
        Recs.Pick pick = null;
        for (int i = 0; i < n && pick == null; i++) {
            Recs.Pick p = list.get(((start + dir * i) % n + n) % n);
            if (!failed.contains(Recs.key(p))) pick = p;
        }
        if (pick == null) {
            if (current == null) fallback = true;
            return;
        }
        if (last != null && Recs.key(pick).equals(Recs.key(last.pick))) {
            // Only one photo: the same one again, with a different motion.
            prepared = newSlide(pick, last.image, last.frost, last.lightCaption, last.lightClock);
            back = false;
            return;
        }
        File file = pick.photo != null ? (pick.photo.exists() ? pick.photo : null) : recs.readyImage(pick);
        if (file == null) {
            failed.add(Recs.key(pick));   // the image is gone from disk: try the next one
            prepareNext();
            return;
        }
        decoding = true;
        final int gen = generation;
        final boolean wasBack = back;
        final Recs.Pick chosen = pick;
        worker.execute(() -> {
            Bitmap[] images = null;
            float[] light = new float[2];
            try {
                images = Backdrop.photo(file, PW, PH, light);
                images[0] = Backdrop.gpu(withScrims(images[0], chosen.photo == null, light[0], light[1]));
            } catch (Exception | OutOfMemoryError e) {
                AppLog.w("screensaver: photo for “" + (chosen.photo != null ? chosen.photo.getName() : chosen.title) + "”: " + e.getMessage());
            }
            final Bitmap[] ready = images;
            handler.post(() -> {
                if (gen != generation) {
                    // The screensaver closed while the photo was loading: free the memory right away.
                    if (ready != null) for (Bitmap b : ready) b.recycle();
                    return;
                }
                decoding = false;
                if (ready == null) {
                    failed.add(Recs.key(chosen));
                    prepareNext();
                    return;
                }
                if (wasBack != back) {   // ← came while the next one loaded: load the previous one instead
                    for (Bitmap b : ready) b.recycle();
                    prepareNext();
                    return;
                }
                back = false;
                prepared = newSlide(chosen, ready[0], ready[1], light[0], light[1]);
                invalidate();
            });
        });
    }

    private Slide newSlide(Recs.Pick pick, Bitmap image, Bitmap frost, float lightCaption, float lightClock) {
        Slide s = new Slide(pick, image, frost, lightCaption, lightClock, slides++);
        if (w > 0) recordCaption(s);
        return s;
    }

    /** The prepared photo goes on screen when its turn comes (the first one right away; the others every 30 s). */
    private void advance(long up) {
        if (current == null) {
            if (prepared == null) return;
            current = prepared;
            prepared = null;
            current.startedAt = up;
            firstAt = up;
            bindPhotos();
            if (mode == LANDSCAPES) placeAt = clock();   // the first one's place and photographer too
            prepareNext();
            return;
        }
        if (incoming == null && prepared != null && up >= current.startedAt + SHOW_MS) {
            incoming = prepared;
            prepared = null;
            incoming.startedAt = up;
            bindPhotos();
            return;
        }
        if (incoming != null && up >= incoming.startedAt + FADE_MS) {
            Slide old = current;
            current = incoming;
            incoming = null;
            bindPhotos();
            if (mode == LANDSCAPES) placeAt = clock();   // the place and its photographer, as each one comes in
            if (old.image != current.image) {
                // Once the last frame that uses them has been drawn.
                Bitmap gone = old.image, goneFrost = old.frost;
                handler.postDelayed(() -> {
                    gone.recycle();
                    goneFrost.recycle();
                }, 1000);
            }
            prepareNext();
        }
    }

    /** The photos the clock's glass shows (the current one and, during a crossfade, the incoming one). */
    private void bindPhotos() {
        if (glassShader == null || current == null) return;
        glassShader.setInputShader("imageA", current.shader);
        glassShader.setInputShader("imageB", incoming != null ? incoming.shader : current.shader);
    }

    /** Photo position and scale now: zoom from 1 to 1.1 (or back) and a pan toward a corner, never showing an edge. */
    private void place(Slide s, long up, float[] out) {
        float u = Ui.clamp((up - s.startedAt) / (float) (SHOW_MS + FADE_MS));
        float f = s.zoomIn ? u : 1 - u;
        float z = 1 + ZOOM * f;
        float rx = w * (z - 1) / 2, ry = h * (z - 1) / 2;
        out[0] = rx * (s.panX * f - 1);
        out[1] = ry * (s.panY * f - 1);
        out[2] = (float) w / s.image.getWidth() * z;
    }

    private void drawPhoto(Canvas c, Slide s, float[] place, float alpha) {
        if (alpha <= 0.004f) return;
        matrix.setScale(place[2], place[2]);
        matrix.postTranslate(place[0], place[1]);
        photoPaint.setAlpha(Math.round(255 * Math.min(1, alpha)));
        Rtl.bitmap(c, s.image, matrix, photoPaint);
    }

    // MARK: - Frames: 20 per second, locked to every 3rd display frame (60 Hz)
    // Motion is slow (under half a pixel per frame). Measured on the TV: ~4 ms of GPU per frame of ours, but drawing
    // every frame, it only reaches ~50 fps (the system also composites the UI on the GPU); at 20 there's room to spare.

    @Override public void doFrame(long frameTimeNanos) {
        if (!running) return;
        // The black screen's clock moves under a pixel a second: 5 frames a second are plenty.
        if (frameTimeNanos - lastFrame >= (mode == BLACK ? 200_000_000L : 45_000_000L)) {
            lastFrame = frameTimeNanos;
            if (mode != NATURE || natureWants() || placeShown() || snowing) invalidate();
        }
        Choreographer.getInstance().postFrameCallback(this);
    }

    // MARK: - The place's name (tvOS 12's Aerials): ← → the previous or next place, ↓ only its name

    /** A key from the screensaver: true when this look used it (Aerials and Nature Clock); else it wakes the TV. */
    boolean key(int code) {
        if (running && code == android.view.KeyEvent.KEYCODE_DPAD_UP) {   // the next look, from the first one again
            chosen = nextLook(mode);
            stop();
            start();
            return true;
        }
        if (!running || (mode != NATURE && !stills())) return false;
        boolean left = code == android.view.KeyEvent.KEYCODE_DPAD_LEFT, right = code == android.view.KeyEvent.KEYCODE_DPAD_RIGHT;
        if (!left && !right && code != android.view.KeyEvent.KEYCODE_DPAD_DOWN) return false;
        if (left || right) skip(left ? -1 : 1);
        placeAt = clock();
        invalidate();
        return true;
    }

    /**
     * The previous or next scene now. Aerials: → brings in the still already prepared; ← puts that one away and loads
     * the one before this, which comes in as soon as it's ready.
     */
    private void skip(int dir) {
        int n = Nature.SCENES.length;
        if (mode == NATURE) {
            if (natureFixed >= 0) natureFixed = ((natureFixed + dir) % n + n) % n;
            else natureScene = natureScene < 0 ? -1 : ((natureScene + dir - 1) % n + n) % n;
            if (natureFixed >= 0) natureScene = -1;
            natureSceneAt = 0;
            natureStale = true;
        } else if (current != null && incoming == null) {
            if (dir < 0 && !back) {
                back = true;
                Slide gone = prepared;
                prepared = null;
                if (gone != null && gone.image != current.image) {   // never drawn: free it once nothing can
                    handler.postDelayed(() -> {
                        gone.image.recycle();
                        gone.frost.recycle();
                    }, 1000);
                }
                prepareNext();
            }
            current.startedAt = clock() - SHOW_MS;
        }
    }

    private boolean placeShown() {
        return placeAt != 0 && clock() - placeAt < PLACE_MS + 600;
    }

    private static final long PLACE_MS = 4_000;

    /** The place on screen: the scene's name, or where the still was filmed. */
    private String placeName() {
        if (mode == NATURE && natureScene >= 0) return sceneName(Nature.at(natureScene));
        if (mode == AERIALS && current != null && current.pick != null && current.pick.id >= 0 && current.pick.id < AERIAL_PLACES.length) {
            return AERIAL_PLACES[(int) current.pick.id];
        }
        if (mode == LANDSCAPES && current != null && current.pick != null && current.pick.id >= 0 && current.pick.id < LANDSCAPES_INFO.length) {
            String[] l = LANDSCAPES_INFO[(int) current.pick.id];
            return Ui.trf("{place} · Photo: {name}, {licence}", "place", l[1], "name", l[2], "licence", l[3]);
        }
        return null;
    }

    private static String sceneName(Nature.Spec sp) {
        if (sp.name != null) return sp.name;
        switch (sp.id) {
            case "night": return Ui.tr("saver|Night");
            case "golden": return Ui.tr("Golden Hour");
            case "water": return Ui.tr("Waterline");
            case "fog": return Ui.tr("Fog");
            case "mountains": return Ui.tr("Mountain Night");
            case "dusk": return Ui.tr("Prairie Dusk");
            case "glen": return Ui.tr("Green Valley");
            case "mist": return Ui.tr("Misty Lake");
            default: return Ui.tr("Rainforest Dawn");
        }
    }

    /** Bottom left, 32 px above the 60 px safe area: in over 0.4 s, 4 s on screen, out over 0.6 s. */
    private void drawPlace(Canvas c) {
        if (!placeShown()) return;
        String name = placeName();
        if (name == null) return;
        long t = clock() - placeAt;
        float a = t < 400 ? t / 400f : t < PLACE_MS ? 1 : Math.max(0, 1 - (t - PLACE_MS) / 600f);
        if (placePaint == null || placePaint.getTextSize() != 30 * k * Ui.textScale) {
            placePaint = Ui.text(Ui.semibold, 30 * k, 0xFFFFFFFF);
            placePaint.setShadowLayer(14 * k, 0, 2 * k, 0x73000000);
        }
        placePaint.setAlpha(Math.round(255 * a));
        Rtl.text(c, name, 80 * k, h - 92 * k, placePaint);
    }

    /** The nature clock is a still picture between fades: a frame only for a fade, a new minute, new data or scene. */
    private boolean natureWants() {
        if (natureIncoming != null || natureStale) return true;
        if (System.currentTimeMillis() / 60_000 != minute) return true;
        return !rendering && (natureScene < 0 || natureFixed < 0 && clock() - natureSceneAt >= NATURE_SCENE_MS);
    }

    /** The clock that drives the animations. */
    private long clock() {
        long up = SystemClock.uptimeMillis();
        return up;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (w == 0) return;
        drawFrame(canvas);
        drawPlace(canvas);
        if (snowing && mode != BLACK) drawSnow(canvas, clock());
    }

    // Holiday Look's snow: a few dozen soft flakes drifting down, placed by the time alone (nothing made while drawing).
    private static final int FLAKES = 36;
    private boolean snowing;
    private final float[] flakeX = new float[FLAKES], flakeY = new float[FLAKES], flakeSpeed = new float[FLAKES],
            flakeSize = new float[FLAKES], flakePhase = new float[FLAKES];
    private final int[] flakeColor = new int[FLAKES];
    private final Paint snowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private void drawSnow(Canvas c, long up) {
        if (flakeSize[0] == 0) {
            java.util.Random r = new java.util.Random(25);
            for (int i = 0; i < FLAKES; i++) {
                flakeX[i] = r.nextFloat();
                flakeY[i] = r.nextFloat();
                flakeSpeed[i] = 22 + r.nextFloat() * 38;   // px a second at 1080p: slow
                flakeSize[i] = 1.6f + r.nextFloat() * 2.6f;
                flakePhase[i] = r.nextFloat() * 6.28f;
                flakeColor[i] = Ui.alpha(0xFFFFFFFF, 0.35f + r.nextFloat() * 0.45f);
            }
        }
        float t = up / 1000f, span = h + 20 * k;
        for (int i = 0; i < FLAKES; i++) {
            float y = (flakeY[i] * span + flakeSpeed[i] * k * t) % span - 10 * k;
            float x = flakeX[i] * w + (float) Math.sin(t * 0.45f + flakePhase[i]) * 18 * k;
            snowPaint.setColor(flakeColor[i]);
            c.drawCircle(x, y, flakeSize[i] * k, snowPaint);
        }
    }

    private void drawFrame(Canvas canvas) {
        long up = clock();
        long now = System.currentTimeMillis();
        if (now / 60_000 != minute) {
            minute = now / 60_000;
            clock = Ui.clock(now);
            snowing = Holiday.now();   // Holiday Look: its line beside the date, and gentle snow
            date = snowing ? Ui.trf("{date}  ·  {holiday}", "date", Ui.date(now), "holiday", Holiday.line()) : Ui.date(now);
            dirty = true;
            natureStale = true;
            chromeDirty = true;
            if (mode == WELLY) nap.night(data.sunDown(now));   // the scene turns to night at sunset (once a minute)
        }
        if (mode == NATURE) {
            drawNature(canvas, up);
            return;
        }
        if (mode == WELLY) {
            double t = (up - startedAt) / 1000.0, phase = 2 * Math.PI * t / DRIFT_PERIOD_S;
            nap.draw(canvas, t, clock, date, (float) (40 * k * Math.sin(phase)), (float) (26 * k * Math.sin(2 * phase + 0.7)));
            return;
        }
        if (mode == AURORA || mode == BLACK) {
            if (mode == AURORA && !glassFor.equals(clock)) buildGlass(clock);
            drawFallback(canvas, up, 1);
            return;
        }
        if (running) advance(up);
        if (!glassFor.equals(clock)) buildGlass(clock);

        float first = current == null ? 0 : instant ? 1 : fadeIn(up - firstAt, FIRST_MS);
        // The entry: everything settles from 1.06× as the first photo dissolves in.
        float zoom = 1 + ENTRY_ZOOM * (1 - first);
        int saved = -1;
        if (zoom > 1.0005f) {
            saved = canvas.save();
            canvas.scale(zoom, zoom, w / 2f, h / 2f);
        }
        drawScene(canvas, up, first);
        if (saved >= 0) canvas.restoreToCount(saved);
    }

    private void drawScene(Canvas canvas, long up, float first) {
        // No photos, or the first one still loading: the Frosted Horizon with the clock, never a black screen.
        if (current == null || first < 1) drawFallback(canvas, up, current == null ? 1 : 1 - first);
        if (current == null) return;
        if (fallback && first >= 1) fallback = false;

        place(current, up, placeA);
        float e = incoming == null ? 0 : fadeIn(up - incoming.startedAt, FADE_MS);
        drawPhoto(canvas, current, placeA, first);
        if (incoming != null) {
            place(incoming, up, placeB);
            drawPhoto(canvas, incoming, placeB, e);
        }

        if (chromeDirty) recordChrome();
        chrome.setAlpha(first);
        chrome.draw(canvas);
        if (playingCorner != null) {
            float x = RIGHT * k - playingCornerWidth - cornerCap * 0.6f - NowPlaying.barsWidth(cornerCap);
            drawBars(canvas, x, cornerBase, cornerCap, cornerQuote.getColor(), first);
        }
        drawGlass(canvas, first, e);
        drawCaptions(canvas, up);
    }

    /** What an app is playing, cut to fit the corner and the bottom line: once per title, not while recording. */
    private void fitPlaying() {
        String now = playing.text;
        if (now == null || quotePaint == null) {
            playingCorner = playingBottom = null;
            return;
        }
        fit.set(cornerQuote);
        playingCorner = TextUtils.ellipsize(now, fit, 860 * k, TextUtils.TruncateAt.END).toString();
        playingCornerWidth = cornerQuote.measureText(playingCorner);
        fit.set(quotePaint);
        playingBottom = TextUtils.ellipsize(now, fit, w - 2 * MARGIN * k - 60 * k, TextUtils.TruncateAt.END).toString();
        playingBottomWidth = quotePaint.measureText(playingBottom);
        cornerCap = Ui.cap(cornerQuote);
        bottomCap = Ui.cap(quotePaint);
        cornerBase = (CLOCK_TOP + Ui.cap(cornerClock) / k + QUOTES_GAP) * k;
    }

    private void drawBars(Canvas c, float x, float base, float cap, int color, float alpha) {
        barPaint.setColor(Ui.alpha(color, alpha));
        NowPlaying.drawBars(c, x, base, cap, barPaint, true, barRect);
    }

    private static float fadeIn(long elapsed, long duration) {
        float t = Ui.clamp(elapsed / (float) duration);
        return t * t * (3 - 2 * t);
    }

    /**
     * Black scrims where there is text, stronger where the photo is bright, painted once onto the photo itself (in the
     * background): each frame draws only the photo (the TV's GPU feels every full-screen layer). With the slow zoom,
     * they move a little along with the photo, which makes no difference to the text.
     */
    private static Bitmap withScrims(Bitmap photo, boolean withCaption, float lightCaption, float lightClock) {
        int w = photo.getWidth(), h = photo.getHeight();
        Canvas c = new Canvas(photo);
        Paint p = new Paint(Paint.DITHER_FLAG);
        float caption = withCaption ? scrimStrength(lightCaption, 0.5f) : 0, corner = scrimStrength(lightClock, 0.42f);
        p.setShader(new LinearGradient(0, h, 0, h * 0.42f,
                new int[] {black(0.55f * caption), black(0.33f * caption), black(0.11f * caption), 0},
                new float[] {0, 0.35f, 0.7f, 1}, Shader.TileMode.CLAMP));
        c.drawRect(0, h * 0.42f, w, h, p);
        RadialGradient around = new RadialGradient(0, h, w * 0.7f,
                new int[] {black(caption), black(0.55f * caption), black(0.15f * caption), 0},
                new float[] {0, 0.4f, 0.72f, 1}, Shader.TileMode.CLAMP);
        Matrix m = new Matrix();
        m.setScale(1, 0.62f, 0, h);
        around.setLocalMatrix(m);
        p.setShader(around);
        c.drawRect(0, h - w * 0.7f * 0.62f, w * 0.7f, h, p);
        p.setShader(new LinearGradient(0, 0, 0, h * 0.3f, new int[] {black(0.3f), black(0.075f), 0},
                new float[] {0, 0.45f, 1}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h * 0.3f, p);
        float cx = w * 0.86f, cy = h * 0.15f;
        RadialGradient clockSide = new RadialGradient(cx, cy, w * 0.36f,
                new int[] {black(corner), black(0.6f * corner), black(0.15f * corner), 0},
                new float[] {0, 0.42f, 0.75f, 1}, Shader.TileMode.CLAMP);
        Matrix mc = new Matrix();
        mc.setScale(1, 0.72f, cx, cy);
        clockSide.setLocalMatrix(mc);
        p.setShader(clockSide);
        c.drawRect(w * 0.5f, 0, w, cy + w * 0.36f * 0.72f, p);
        return photo;
    }

    private static int black(float a) {
        return Math.round(Math.max(0, Math.min(1, a)) * 255) << 24;
    }

    /** At most 0.40 black even over the brightest photo: the text carries its own soft shadow (onSizeChanged). */
    private static float scrimStrength(float light, float base) {
        return Math.min(0.40f, Math.max(base - 0.1f, base + (light - 0.3f) * 0.9f));
    }

    // MARK: - Corner: date and weather, glass clock, prices

    private void recordChrome() {
        Canvas c = chrome.beginRecording(w, h);
        try {
            float right = RIGHT * k;
            float x = right;
            HomeData.Weather wx = data.weather;
            if (!Double.isNaN(wx.temp) && Prefs.weather()) {
                String temp = HomeData.degrees(wx.temp);
                float tw = cornerDate.measureText(temp);
                Rtl.text(c, temp, x - tw, DATE_BASE * k, cornerDate);
                x -= tw + 10 * k;
                String symbol = Symbols.weather(wx.code, wx.isDay);
                float size = 30 * k, sw = Symbols.width(getContext(), symbol, size);
                Symbols.draw(getContext(), c, symbol, x - sw / 2, DATE_BASE * k - Ui.halfCap(cornerDate), size, 0xEBFFFFFF);
                x -= sw + 26 * k;
            }
            Rtl.text(c, date, x - cornerDate.measureText(date), DATE_BASE * k, cornerDate);

            Glass g = glass;
            if (g != null && glassShader != null) {
                // The shadow under the glass: sets the digits apart from a bright photo.
                shadowPaint.setAlpha(140);
                Rtl.bitmap(c, g.shadow, g.x, g.y + 6 * k, shadowPaint);
            } else {
                Rect ink = new Rect();
                cornerClock.getTextBounds(clock, 0, clock.length(), ink);
                Rtl.text(c, clock, right - ink.right, CLOCK_TOP * k - ink.top, cornerClock);
            }

            // Compact prices under the clock, right-aligned.
            float base = (CLOCK_TOP + Ui.cap(cornerClock) / k + QUOTES_GAP) * k;
            float cap = Ui.cap(cornerQuote), gap = 7 * k, spacing = 26 * k;
            int[] coins = HomeData.active();
            int n = playingCorner != null ? 0 : HomeData.coinCount();   // what an app is playing takes their place
            if (playingCorner != null) Rtl.text(c, playingCorner, right - playingCornerWidth, base, cornerQuote);
            String[] values = new String[n];
            float[] glyphs = new float[n];
            float total = spacing * (n - 1);
            for (int i = 0; i < n; i++) {
                values[i] = HomeData.compact(data.prices[coins[i]]);
                glyphs[i] = Glyphs.width(getContext(), HomeData.COINS[coins[i]], cap);
                total += glyphs[i] + gap + cornerQuote.measureText(values[i]);
            }
            float qx = right - total;
            for (int i = 0; i < n; i++) {
                Glyphs.coin(getContext(), c, HomeData.COINS[coins[i]], qx + glyphs[i] / 2, base - cap / 2, cap, 0xA6FFFFFF);
                qx += glyphs[i] + gap;
                Rtl.text(c, values[i], qx, base, cornerQuote);
                qx += cornerQuote.measureText(values[i]) + spacing;
            }
            String stale = HomeData.staleness(data.pricesAt, 5 * 60_000L);
            if (!stale.isEmpty() && n > 0) Rtl.text(c, stale, right - total - 24 * k - cornerStale.measureText(stale), base, cornerStale);
        } finally {
            chrome.endRecording();
        }
        chromeDirty = false;
    }

    private void drawGlass(Canvas c, float alpha, float e) {
        Glass g = glass;
        if (g == null || glassShader == null || alpha <= 0.004f) return;
        // The glass samples the frosted version (1/6 of the photo): same position, with the scale 6 times larger.
        float f = Backdrop.PHOTO_FROST;
        glassShader.setFloatUniform("placeA", placeA[0], placeA[1], placeA[2] * f);
        if (incoming != null) glassShader.setFloatUniform("placeB", placeB[0], placeB[1], placeB[2] * f);
        else glassShader.setFloatUniform("placeB", placeA[0], placeA[1], placeA[2] * f);
        glassShader.setFloatUniform("mixB", incoming == null ? 0 : e);
        glassShader.setFloatUniform("origin", g.x, g.y);
        glassShader.setFloatUniform("ink", g.inkTop, g.inkHeight);
        glassShader.setFloatUniform("refraction", 14 * k);
        glassShader.setFloatUniform("specular", 1);
        glassShader.setFloatUniform("alpha", alpha);
        c.drawRect(g.x, g.y, g.x + g.cover.getWidth(), g.y + g.cover.getHeight(), glassPaint);
    }

    /** Builds the glass clock's digits in the background (once a minute) and swaps them in when they're ready. */
    private void buildGlass(String text) {
        glassFor = text;
        if (glassShader == null || text.isEmpty()) {
            chromeDirty = true;
            return;
        }
        // Aurora: the centered clock's size and baseline (drawContent's), in glass; otherwise the corner's.
        final boolean centered = mode == AURORA;
        final Paint paint = new Paint(centered ? clockPaint : cornerClock);
        paint.clearShadowLayer();
        if (centered) {
            paint.setTypeface(Ui.displaySemibold);
            paint.setTextAlign(Paint.Align.LEFT);   // GlassText places the ink itself
        }
        paint.setColor(0xFFFFFFFF);
        final float x = centered ? w / 2f : RIGHT * k, y = centered ? centerBase() : CLOCK_TOP * k, scale = k;
        final int gen = generation;
        worker.execute(() -> {
            Glass g = makeGlass(text, paint, x, y, scale, centered);
            handler.post(() -> {
                if (gen != generation || !text.equals(glassFor)) return;
                glass = g;
                glassShader.setInputShader("slope", nearest(g.slope));
                glassShader.setInputShader("cover", nearest(g.cover));
                chromeDirty = true;
                dirty = true;
                invalidate();
            });
        });
    }

    private static BitmapShader nearest(Bitmap b) {
        BitmapShader s = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Frost.filter(s, BitmapShader.FILTER_MODE_NEAREST);
        return s;
    }

    /**
     * The glass digits (GlassText: the sharp rendering, the surface slope and the shadow): right-aligned to `x` with
     * their top at `y`, or (`centered`) centered on `x` with their baseline at `y`.
     */
    private static Glass makeGlass(String text, Paint paint, float x0, float y0, float k, boolean centered) {
        GlassText.Built b = GlassText.build(text, paint, k);
        int x = Math.round(centered ? x0 - b.ink.width() / 2f : x0 - b.ink.width()) - b.pad;
        int y = Math.round(centered ? y0 + b.ink.top : y0) - b.pad;
        return new Glass(text, b.slope, b.cover, b.shadow, x, y, b.pad, Math.max(1, b.ink.height()));
    }

    // MARK: - Photo caption (bottom left)

    private void recordCaption(Slide s) {
        Canvas c = s.caption.beginRecording(w, h);
        try {
            if (s.pick.photo != null) return;   // your photos have no caption
            // With the hint, the caption moves up a line: the hint takes the meta's place, 72 px from the bottom edge.
            boolean hint = Prefs.saverWatch() && s.pick.pkg != null;
            float x = MARGIN * k, metaBase = (META_BASE - (hint ? 44 : 0)) * k, titleBase = metaBase - 58 * k;
            String title = s.pick.title == null ? "" : s.pick.title;
            StaticLayout t = StaticLayout.Builder.obtain(title, 0, title.length(), titlePaint, Math.round(TITLE_W * k))
                    .setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setIncludePad(false).build();
            float originY = titleBase - t.getLineBaseline(t.getLineCount() - 1);
            float capTop = originY + t.getLineBaseline(0) - Ui.cap(titlePaint);
            Rtl.text(c, Recs.periodLabel(), x, capTop - 30 * k, labelPaint);
            c.save();
            c.translate(x - Ui.leftBearing(titlePaint, title), originY);
            Rtl.layout(c, t);
            c.restore();
            if (s.pick.meta != null && !s.pick.meta.isEmpty()) Rtl.text(c, s.pick.meta, x, metaBase, metaPaint);
            if (hint) {
                Rtl.text(c, Ui.trf("Press OK to watch on {app} · any other button to close", "app", Recs.serviceName(s.pick)),
                        x, META_BASE * k, hintPaint);
            }
        } finally {
            s.caption.endRecording();
        }
        s.caption.setPosition(0, 0, w, h);
    }

    /** The title whose caption shows, if it has an app on the TV; null for your photos and the clock. */
    private Recs.Pick watchable() {
        Slide s = incoming != null && SystemClock.uptimeMillis() - incoming.startedAt > 1300 ? incoming : current;
        return s == null || s.pick.photo != null || s.pick.pkg == null ? null : s.pick;
    }

    /** OK with Watch from the screensaver on: the title opens in its app, as its card does on the home screen. */
    boolean watch() {
        Recs.Pick p = watchable();
        if (p == null) return false;
        boolean opened = HomeApps.open(getContext(), HomeApps.app(p), null);
        if (!opened) AppLog.w("screensaver: couldn't open “" + p.title + "” in " + p.pkg);
        return opened;
    }

    /** The caption fades out fast; the new one rises in once the photo has partly changed (like the home screen). */
    private void drawCaptions(Canvas c, long up) {
        if (incoming == null) {
            float a = current.startedAt == firstAt ? fadeIn(up - firstAt - 700, 900) : 1;
            current.caption.setAlpha(a);
            current.caption.setTranslationY(14 * k * (1 - a));
            current.caption.draw(c);
            return;
        }
        long t = up - incoming.startedAt;
        float out = 1 - Ui.clamp(t / 500f);
        if (out > 0.004f) {
            current.caption.setAlpha(out);
            current.caption.setTranslationY(0);
            current.caption.draw(c);
        }
        float in = fadeIn(t - 1300, 900);
        if (in > 0.004f) {
            incoming.caption.setAlpha(in);
            incoming.caption.setTranslationY(14 * k * (1 - in));
            incoming.caption.draw(c);
        }
    }

    // MARK: - Without photos: the big clock over the Frosted Horizon

    /**
     * The Horizon for the time of day and the ink over it: dark by day, white at night. Always white over the Aurora
     * and on black, where it's dimmed so the clock is white at 55%.
     */
    private void applyInk() {
        if (w == 0 || datePaint == null) return;
        horizon = Horizon.get(w, h, night);
        int base = night || mode == AURORA || mode == BLACK ? 0xFFFFFFFF : 0xFF1C1C1E;
        float f = mode == BLACK ? 0.58f : 1;
        ink = base;
        datePaint.setColor(Ui.alpha(base, 0.85f * f));
        clockPaint.setColor(Ui.alpha(base, 0.95f * f));
        weatherPaint.setColor(Ui.alpha(base, 0.78f));
        weatherDim.setColor(Ui.alpha(base, 0.5f));
        quotePaint.setColor(Ui.alpha(base, 0.6f));
        stalePaint.setColor(Ui.alpha(base, 0.35f));
        dirty = true;
    }

    /** The centered clock's baseline (drawContent's). */
    private float centerBase() {
        return h * 0.5f + Ui.cap(clockPaint) / 2 - 10 * k;
    }

    /** The Aurora screensaver's sky: the night palette, slower and a little darker than on the home screen. */
    private void startAurora() {
        if (sky == null) {
            sky = new Scene(false);
            if (w > 0) sky.setSize(w, h);
        }
        Shaders.dream(sky.palette);
        sky.setMotion(AURORA_SPEED, AURORA_DIM);
        sky.applyPalette();
        if (glassShader != null) {
            if (skyFrost == null) skyFrost = new Frost();
            updateFrost();
            handler.postDelayed(frostTick, 1000);
        }
    }

    /** The glass digits bend the Aurora's frosted copy (Frost: the same sky without detail, 48 × 27). */
    private void updateFrost() {
        if (skyFrost == null || glassShader == null || w == 0) return;
        float t = (clock() - startedAt) / 1000f;
        BitmapShader s = skyFrost.render(t, AURORA_SPEED, AURORA_DIM, sky.palette.c, (float) w / h);
        glassShader.setInputShader("imageA", s);
        glassShader.setInputShader("imageB", s);
        float z = (float) w / Frost.W;
        glassShader.setFloatUniform("placeA", 0, 0, z);
        glassShader.setFloatUniform("placeB", 0, 0, z);
        glassShader.setFloatUniform("mixB", 0);
        if (!frostReady) dirty = true;   // the text leaves out the plain digits from now on
        frostReady = true;
    }

    /** The Aurora's glass clock, moving with the text around it. */
    private void drawAuroraGlass(Canvas c, float dx, float dy, float alpha) {
        Glass g = glass;
        if (g == null || glassShader == null || !frostReady) return;
        float x = g.x + dx, y = g.y + dy;
        glassShader.setFloatUniform("origin", x, y);
        glassShader.setFloatUniform("ink", g.inkTop, g.inkHeight);
        glassShader.setFloatUniform("refraction", 16 * k);
        glassShader.setFloatUniform("specular", 1);
        glassShader.setFloatUniform("alpha", alpha);
        c.drawRect(x, y, x + g.cover.getWidth(), y + g.cover.getHeight(), glassPaint);
    }

    /** True once the Aurora's clock is glass (Android 13+): the text then leaves out the plain digits. */
    private boolean auroraGlass() {
        return mode == AURORA && glass != null && glassShader != null && frostReady;
    }

    private void drawFallback(Canvas canvas, long up, float alpha) {
        float t = (up - startedAt) / 1000f;
        if (mode == BLACK) {
            canvas.drawColor(0xFF000000);
        } else if (mode == AURORA && sky != null) {
            sky.advance(t);
            sky.drawBackground(canvas);
        } else {
            Horizon.draw(canvas, horizon, screen, horizonPaint, 1);
        }
        if (dirty) {
            Canvas rc = content.beginRecording(w, h);
            try {
                drawContent(rc);
            } finally {
                content.endRecording();
            }
            dirty = false;
        }
        float dx, dy;
        if (mode == BLACK) {
            // Wide and slow, so no pixel stays lit for long.
            double phase = 2 * Math.PI * t / BLACK_DRIFT_S;
            dx = (float) (w * 0.24f * Math.sin(phase));
            dy = (float) (h * 0.17f * Math.sin(2 * phase + 0.7));
        } else {
            double phase = 2 * Math.PI * t / DRIFT_PERIOD_S;
            dx = (float) (40 * k * Math.sin(phase));
            dy = (float) (26 * k * Math.sin(2 * phase + 0.7));
        }
        content.setTranslationX(dx);
        content.setTranslationY(dy);
        content.setAlpha(alpha);
        content.draw(canvas);
        if (mode == AURORA) drawAuroraGlass(canvas, dx, dy, alpha);
        if (playingBottom != null && mode != BLACK) {
            float bars = NowPlaying.barsWidth(bottomCap) + bottomCap * 0.6f;
            drawBars(canvas, w / 2f - (bars + playingBottomWidth) / 2 + dx, h - 92 * k + dy, bottomCap, quotePaint.getColor(), alpha);
        }
    }

    private void drawContent(Canvas c) {
        float cx = w / 2f;
        float clockCap = Ui.cap(clockPaint);
        float clockBase = centerBase();
        Rtl.text(c, date, cx, clockBase - clockCap - 34 * k, datePaint);
        if (auroraGlass()) {
            // The glass digits are drawn over this, live; here only their shadow.
            shadowPaint.setAlpha(110);
            Rtl.bitmap(c, glass.shadow, glass.x, glass.y + 6 * k, shadowPaint);
        } else {
            Rtl.text(c, clock, cx, clockBase, clockPaint);
        }
        if (mode == BLACK) return;   // only the clock and the date on black

        // Weather: symbol, temperature, high and low, centered under the clock.
        HomeData.Weather wx = data.weather;
        if (!Double.isNaN(wx.temp) && Prefs.weather()) {
            float base = clockBase + 76 * k;
            String symbol = Symbols.weather(wx.code, wx.isDay);
            String now = HomeData.degrees(wx.temp);
            if (wx != rangeWeather || Ui.generation != rangeGeneration || Prefs.version != rangePrefs) {
                range = HomeData.highLow(wx, "  ");
                rangeWeather = wx;
                rangeGeneration = Ui.generation;
                rangePrefs = Prefs.version;
            }
            float sw = Symbols.width(getContext(), symbol, 32 * k);
            float width = sw + 12 * k + weatherPaint.measureText(now) + 18 * k + weatherDim.measureText(range);
            float x = cx - width / 2;
            Symbols.draw(getContext(), c, symbol, x + sw / 2, base - Ui.halfCap(weatherPaint), 32 * k, Ui.alpha(ink, 0.78f));
            x += sw + 12 * k;
            Rtl.text(c, now, x, base, weatherPaint);
            x += weatherPaint.measureText(now) + 18 * k;
            Rtl.text(c, range, x, base, weatherDim);
        }

        // Prices near the bottom edge: small white logo + value, all four on one line.
        float cap = Ui.cap(quotePaint), spacing = 56 * k, gap = 10 * k;
        int[] coins = HomeData.active();
        String[] values = new String[playingBottom != null ? 0 : HomeData.coinCount()];
        float total = spacing * (values.length - 1);
        if (playingBottom != null) {
            float bars = NowPlaying.barsWidth(bottomCap) + bottomCap * 0.6f;
            Rtl.text(c, playingBottom, cx - (bars + playingBottomWidth) / 2 + bars, h - 92 * k, quotePaint);
        }
        for (int i = 0; i < values.length; i++) {
            values[i] = HomeData.price(data.prices[coins[i]]);
            total += Glyphs.width(getContext(), HomeData.COINS[coins[i]], cap) + gap + quotePaint.measureText(values[i]);
        }
        float x = cx - total / 2, base = h - 92 * k;
        for (int i = 0; i < values.length; i++) {
            float gw = Glyphs.width(getContext(), HomeData.COINS[coins[i]], cap);
            Glyphs.coin(getContext(), c, HomeData.COINS[coins[i]], x + gw / 2, base - cap / 2, cap, Ui.alpha(ink, 0.5f));
            x += gw + gap;
            Rtl.text(c, values[i], x, base, quotePaint);
            x += quotePaint.measureText(values[i]) + spacing;
        }
        String stale = HomeData.staleness(data.pricesAt, 5 * 60_000L);
        if (!stale.isEmpty() && values.length > 0) {
            if (!stale.equals(staleFor) || Ui.generation != staleGeneration) {
                staleLine = Ui.trf("prices from {ago}", "ago", stale);
                staleFor = stale;
                staleGeneration = Ui.generation;
            }
            Rtl.text(c, staleLine, cx, base + 38 * k, stalePaint);
        }
    }

    // MARK: - Nature: the depth-layered scene clock

    /** A new scene every minute; the frame again when the minute, the date or the weather changes. */
    private static final long NATURE_SCENE_MS = 60_000, NATURE_FADE_MS = 2_000;

    private void drawNature(Canvas canvas, long up) {
        if (natureShown == null) Horizon.draw(canvas, horizon, screen, horizonPaint, 1);   // until the first frame
        else Rtl.bitmap(canvas, natureShown, null, screen, horizonPaint);
        if (natureIncoming != null) {
            float e = instant ? 1 : fadeIn(up - natureIncomingAt, natureShown == null ? FIRST_MS : NATURE_FADE_MS);
            horizonPaint.setAlpha(Math.round(255 * e));
            Rtl.bitmap(canvas, natureIncoming, null, screen, horizonPaint);
            horizonPaint.setAlpha(255);
            if (e >= 1) {
                final Bitmap old = natureShown;
                natureShown = natureIncoming;
                natureIncoming = null;
                if (old != null) handler.postDelayed(old::recycle, 1000);   // after the last frame that drew it
            }
        }
        if (!running || rendering || natureIncoming != null) return;
        boolean next = natureScene < 0 || natureFixed < 0 && up - natureSceneAt >= NATURE_SCENE_MS;
        if (!next && !natureStale) return;   // nothing new: no strings made on this frame
        natureStale = false;
        String header = natureHeader();
        String key = clock + "|" + header;
        if (next || !key.equals(natureFor)) renderNature(next, key, header, up);
    }

    /** "Friday, October 30  ·  61° Partly Cloudy" (or only the date without the weather). */
    private String natureHeader() {
        HomeData.Weather wx = data.weather;
        if (Double.isNaN(wx.temp) || !Prefs.weather()) return date;
        return Ui.trf("{date}  ·  {temp} {condition}", "date", date, "temp", HomeData.degrees(wx.temp),
                "condition", HomeData.condition(wx.code, wx.isDay));
    }

    /** Draws the next frame in the background (loading the next scene's pictures first when it's time for one). */
    private void renderNature(boolean next, String key, String header, long up) {
        rendering = true;
        int scene = natureScene;
        if (next) {
            if (natureFixed >= 0) scene = natureFixed;
            else scene = natureScene < 0 ? Nature.forTime(System.currentTimeMillis()) : (natureScene + 1) % Nature.SCENES.length;
            natureScene = scene;
            natureSceneAt = up;
        }
        natureFor = key;
        final int gen = generation, s = scene, fw = w, fh = h;
        final String time = clock;
        final boolean rounded = natureRounded;
        final Context c = getContext().getApplicationContext();
        worker.execute(() -> {
            Bitmap frame = null;
            try {
                if (natureLoaded == null || natureLoaded.index != s) {
                    if (natureLoaded != null) natureLoaded.recycle();
                    natureLoaded = Nature.load(c, s, fw);
                }
                frame = Nature.render(natureLoaded, fw, fh, time, header, rounded);
            } catch (Exception | OutOfMemoryError e) {
                AppLog.w("screensaver: nature scene: " + e.getMessage());
            }
            final Bitmap ready = frame;
            handler.post(() -> {
                rendering = false;
                if (gen != generation || !running || ready == null) {
                    if (ready != null) ready.recycle();
                    return;
                }
                natureIncoming = ready;
                natureIncomingAt = clock();
                invalidate();
            });
        });
    }

    /**
     * The nine scenes and their drawing (adapted from tvOS-Launcher's Scenes, Apache-2.0): positions in a 960 × 540
     * frame, scaled to the screen. No dark shade over the photos: only the faintest top fade under the date.
     */
    static final class Nature {
        private Nature() {}

        static final class Spec {
            final String id;
            final boolean water, left, darkClock, darkDate;
            final float clockTop, clockSize, clockLeft, dateTop, dateLeft;
            /** A scene sent with tools/scene.py: its folder (bg.jpg, fg.webp, spec.txt) and its name; null when built in. */
            File dir;
            String name;

            Spec(String id, boolean water, boolean left, boolean darkClock, boolean darkDate, float clockTop, float clockSize,
                    float clockLeft, float dateTop, float dateLeft) {
                this.id = id;
                this.water = water;
                this.left = left;
                this.darkClock = darkClock;
                this.darkDate = darkDate;
                this.clockTop = clockTop;
                this.clockSize = clockSize;
                this.clockLeft = clockLeft;
                this.dateTop = dateTop;
                this.dateLeft = dateLeft;
            }
        }

        static final Spec[] BUILT_IN = {
            new Spec("night", false, false, false, false, 62, 178, 0, 42, 0),
            new Spec("dawn", false, false, false, false, 115, 200, 0, 88, 0),
            new Spec("fog", false, true, true, true, 86, 235, 48, 58, 52),
            new Spec("water", true, false, false, false, 134, 210, 0, 108, 0),
            new Spec("golden", false, false, false, false, 76, 195, 0, 53, 0),
            // better-tab's four (MIT): the clock where better-tab places it, as a share of the picture's height.
            new Spec("mountains", false, false, false, false, 90, 230, 0, 64, 0),
            new Spec("dusk", false, false, false, false, 136, 212, 0, 110, 0),
            new Spec("glen", false, false, false, true, 101, 212, 0, 75, 0),
            new Spec("mist", false, false, true, true, 82, 212, 0, 56, 0),
        };

        /** The built-in scenes, then the ones sent with tools/scene.py (refresh). */
        static volatile Spec[] SCENES = BUILT_IN;

        /** Scene `i` of the list as it is now (it can change between choosing an index and loading it). */
        static Spec at(int i) {
            Spec[] all = SCENES;
            return all[Math.floorMod(i, all.length)];
        }

        /** Reads the scenes tools/scene.py sent (Photos moved them to files/scenes/<id>). Off the UI thread. */
        static void refresh(Context c) {
            File[] dirs = new File(c.getFilesDir(), "scenes").listFiles(File::isDirectory);
            java.util.List<Spec> all = new java.util.ArrayList<>(java.util.Arrays.asList(BUILT_IN));
            if (dirs != null) {
                java.util.Arrays.sort(dirs);
                for (File d : dirs) {
                    Spec sp = read(d);
                    if (sp != null) all.add(sp);
                }
            }
            SCENES = all.toArray(new Spec[0]);
        }

        /** A sent scene, once all three of its files are there (spec.txt comes last); null otherwise. */
        static Spec read(File d) {
            File spec = new File(d, "spec.txt");
            if (!spec.isFile() || !new File(d, "bg.jpg").isFile() || !new File(d, "fg.webp").isFile()) return null;
            java.util.Properties p = new java.util.Properties();
            try (java.io.Reader r = new java.io.InputStreamReader(new java.io.FileInputStream(spec), "UTF-8")) {
                p.load(r);
            } catch (java.io.IOException | IllegalArgumentException e) {
                return null;
            }
            float top = number(p, "clockTop", 86, 60, 220);
            Spec sp = new Spec("mine:" + d.getName(), false, false, "true".equals(p.getProperty("darkClock")),
                    "true".equals(p.getProperty("darkDate")), top, number(p, "size", 212, 150, 240), 0,
                    number(p, "dateTop", top - 26, 30, 200), 0);
            sp.dir = d;
            String name = p.getProperty("name", "").trim();
            sp.name = name.isEmpty() ? d.getName() : name.substring(0, Math.min(40, name.length()));
            return sp;
        }

        private static float number(java.util.Properties p, String key, float fallback, float lo, float hi) {
            try {
                return Math.max(lo, Math.min(hi, Float.parseFloat(p.getProperty(key, ""))));
            } catch (NumberFormatException e) {
                return fallback;
            }
        }

        /** The scene with this id (Prefs.saverScene), or -1 ("rotate": a new one every minute). */
        static int index(String id) {
            Spec[] all = SCENES;
            for (int i = 0; i < all.length; i++) if (all[i].id.equals(id)) return i;
            return -1;
        }

        /**
         * The scene for this moment, from the clock alone: one that suits the part of the day (night, morning, day,
         * evening, as web/saver.js), the next of them every quarter hour, on the quarter. Leaving the TV tab and
         * coming back never changes it. Scenes sent with tools/scene.py belong to every part of the day.
         */
        static int forTime(long now) {
            java.util.Calendar cal = java.util.Calendar.getInstance();
            cal.setTimeInMillis(now);
            int hour = cal.get(java.util.Calendar.HOUR_OF_DAY), quarter = hour * 4 + cal.get(java.util.Calendar.MINUTE) / 15;
            String part = hour < 6 || hour >= 20 ? " night mountains " : hour < 10 ? " dawn mist "
                    : hour < 16 ? " fog water glen " : " golden dusk ";
            Spec[] all = SCENES;
            int[] fit = new int[all.length];
            int n = 0;
            for (int i = 0; i < all.length; i++) if (all[i].dir != null || part.contains(" " + all[i].id + " ")) fit[n++] = i;
            return n == 0 ? 0 : fit[quarter % n];
        }

        /** One scene's pictures: the photo, its foreground cut-out (none on the water) and the baked glass textures. */
        static final class Loaded {
            final int index;
            final Spec sp;
            Bitmap bg, fg, glass, wet;
            /** ClockInk.auto's {clock, date} for this photo. */
            int[] inks = {0xFFFFFFFF, 0xFFFFFFFF};

            Loaded(int index, Spec sp) {
                this.index = index;
                this.sp = sp;
            }

            void recycle() {
                for (Bitmap b : new Bitmap[] {bg, fg, glass, wet}) if (b != null) b.recycle();
                bg = fg = glass = wet = null;
            }
        }

        /** The scene's pictures decoded at the screen's width (`width`): a 720p TV gets 720p pictures. */
        static Loaded load(Context c, int index, int width) throws java.io.IOException {
            refresh(c);
            Spec sp = at(index);
            Loaded ls = new Loaded(index, sp);
            if (sp.dir != null) {   // sent with tools/scene.py: the glass is baked from the photo itself
                ls.bg = zoom(file(new File(sp.dir, "bg.jpg"), width));
                ls.fg = zoom(file(new File(sp.dir, "fg.webp"), width));
                Bitmap raw = zoom(file(new File(sp.dir, "bg.jpg"), 480));
                ls.glass = bake(raw, sp.darkClock, false);
                raw.recycle();
                ls.inks = inks(ls.bg, sp);
                return ls;
            }
            ls.bg = zoom(asset(c, "scenes/scene-" + sp.id + ".jpg", width));
            if (!sp.water) ls.fg = zoom(asset(c, "scenes/scene-" + sp.id + "-fg.webp", width));
            Bitmap raw = zoom(asset(c, "scenes/scene-" + sp.id + "-glass.jpg", 480));   // baked down to 120 px anyway
            ls.glass = bake(raw, sp.darkClock, false);
            if (sp.water) ls.wet = bake(raw, false, true);
            raw.recycle();
            ls.inks = inks(ls.bg, sp);
            return ls;
        }

        /**
         * How far the scenes are zoomed in past filling the screen (owner's wish 2026-12-14: closer, the mountains up
         * around the clock, the water behind the Dock), about a point low in the picture. The photo, its cut-out and its
         * glass all go through it, so they still line up; the clock and the date keep their size and place.
         */
        static final float ZOOM = 1.12f, ZOOM_Y = 0.6f;

        static Bitmap zoom(Bitmap b) {
            int w = b.getWidth(), h = b.getHeight(), cw = Math.round(w / ZOOM), ch = Math.round(h / ZOOM);
            Bitmap part = Bitmap.createBitmap(b, (w - cw) / 2, Math.round((h - ch) * ZOOM_Y), cw, ch);
            Bitmap out = Bitmap.createScaledBitmap(part, w, h, true);
            if (part != out && part != b) part.recycle();
            if (b != out) b.recycle();
            return out;
        }

        /** Scene `index`'s photo alone, no wider than `maxWidth` (Settings' wallpaper when Home left none). Off the UI thread. */
        static Bitmap photo(Context c, int index, int maxWidth) throws java.io.IOException {
            refresh(c);
            Spec sp = at(index);
            return zoom(sp.dir != null ? file(new File(sp.dir, "bg.jpg"), maxWidth) : asset(c, "scenes/scene-" + sp.id + ".jpg", maxWidth));
        }

        /** The photo's own clock and date colours (ClockInk.auto), read from a 96 × 54 copy of it. */
        private static int[] inks(Bitmap bg, Spec sp) {
            Bitmap small = Bitmap.createScaledBitmap(bg, 96, 54, true);
            int[] px = new int[96 * 54];
            small.getPixels(px, 0, 96, 0, 0, 96, 54);
            if (small != bg) small.recycle();
            float top = (sp.clockTop + 19) / 540f, dateBase = (sp.dateTop + 19) / 540f;
            // The digits' upper part (the cut-out covers the rest) and the date's line.
            return ClockInk.auto(px, 96, 54, top, top + sp.clockSize * 0.72f * 0.7f / 540f, dateBase - 14 / 540f, dateBase + 3 / 540f);
        }

        /** {clock, date} as Prefs.clockColor says; {0, 0} for the frosted glass. */
        static int[] ink(Loaded ls) {
            String choice = Prefs.clockColor();
            if (ClockInk.AUTO.equals(choice)) return ls.inks;
            int color = ClockInk.preset(choice);
            return new int[] {color, color};
        }

        /** Decodes an asset no wider than `maxWidth` (scaled while decoding, so the full size is never in memory). */
        private static Bitmap asset(Context c, String path, int maxWidth) throws java.io.IOException {
            return decode(() -> c.getAssets().open(path), path, maxWidth);
        }

        private static Bitmap file(File f, int maxWidth) throws java.io.IOException {
            return decode(() -> new java.io.FileInputStream(f), f.getPath(), maxWidth);
        }

        private interface Source {
            java.io.InputStream open() throws java.io.IOException;
        }

        private static Bitmap decode(Source source, String path, int maxWidth) throws java.io.IOException {
            android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (java.io.InputStream in = source.open()) {
                android.graphics.BitmapFactory.decodeStream(in, null, bounds);
            }
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            if (maxWidth > 0 && bounds.outWidth > maxWidth) {
                int sample = 1;
                while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2;
                o.inSampleSize = sample;
                o.inScaled = true;
                o.inDensity = bounds.outWidth / sample;
                o.inTargetDensity = maxWidth;
            }
            try (java.io.InputStream in = source.open()) {
                Bitmap b = android.graphics.BitmapFactory.decodeStream(in, null, o);
                if (b == null) throw new java.io.IOException("can't decode " + path);
                return b;
            }
        }

        /** The clock's glass: the scene softly blurred (drawn tiny, then large), saturated, with a 160° sheen. */
        private static Bitmap bake(Bitmap src, boolean dark, boolean wet) {
            int w = 480, h = 270, sw = wet ? 60 : 120, sh = wet ? 34 : 68;
            Bitmap small = Bitmap.createScaledBitmap(src, sw, sh, true);
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(out);
            android.graphics.ColorMatrix cm = new android.graphics.ColorMatrix();
            cm.setSaturation(dark ? 0.9f : 1.25f);
            float b = dark ? 0.46f : 1.08f, o = dark ? 0 : 9;
            cm.postConcat(new android.graphics.ColorMatrix(new float[] {b, 0, 0, 0, o, 0, b, 0, 0, o, 0, 0, b, 0, o, 0, 0, 0, 1, 0}));
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
            p.setColorFilter(new android.graphics.ColorMatrixColorFilter(cm));
            Rtl.bitmap(cv, small, null, new RectF(0, 0, w, h), p);
            small.recycle();
            Paint sheen = new Paint();
            sheen.setShader(new LinearGradient(0, 0, w * 0.45f, h, new int[] {0x44FFFFFF, 0x1CFFFFFF, 0x0AFFFFFF, 0x1AFFFFFF},
                    new float[] {0, 0.35f, 0.65f, 1}, Shader.TileMode.CLAMP));
            cv.drawRect(0, 0, w, h, sheen);
            return out;
        }

        /** One frame: photo, glass clock (Antonio, or Varela Round when `rounded`), foreground over it, the date line. Off the UI thread. */
        static Bitmap render(Loaded ls, int w, int h, String time, String header, boolean rounded) {
            Spec sp = ls.sp;
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            Paint image = new Paint(Paint.FILTER_BITMAP_FLAG);
            cover(c, ls.bg, w, h, image);
            if (!sp.darkDate) {   // the faintest fade under the date, nothing more
                Paint fade = new Paint();
                fade.setShader(new LinearGradient(0, 0, 0, h * 0.22f, 0x24000000, 0, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, h * 0.22f, fade);
            }
            Paint fill = clockPaint(sp, Math.min(w / 960f, h / 540f), rounded);
            paint(c, ls, w, h, time, header, fill, place(sp, w, h, time, fill, 0));
            return out;
        }

        /**
         * The home screen's clock scene (HomeView): the clock, the cut-out over it and the date line without the photo
         * (the background draws that), on a strip of the screen's rows that starts `top[0]` px down. `minDate`: the
         * date's highest baseline, under the tab bar; the clock moves down with the date (couch-tv's fitDate). The
         * cut-out over the strip matches the photo pixel for pixel, as long as the photo is drawn as it is.
         */
        static Bitmap strip(Loaded ls, int w, int h, String time, String header, float minDate, int[] top) {
            Spec sp = ls.sp;
            float u = Math.min(w / 960f, h / 540f);
            Paint fill = clockPaint(sp, u, false);
            float[] at = place(sp, w, h, time, fill, minDate);
            int from = Math.max(0, Math.round(at[2] - 24 * u)), to = Math.min(h, Math.round(at[1] + 12 * u));
            Bitmap out = Bitmap.createBitmap(w, Math.max(1, to - from), Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            c.translate(0, -from);
            paint(c, ls, w, h, time, header, fill, at);
            top[0] = from;
            return out;
        }

        private static Paint clockPaint(Spec sp, float u, boolean rounded) {
            Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
            fill.setTypeface(rounded ? Ui.clockRounded() : Ui.clockTall());
            fill.setTextSize(sp.clockSize * u * (rounded ? 0.8f : 1));
            fill.setLetterSpacing(rounded ? 0 : -0.02f);
            return fill;
        }

        /** {the clock's x, its baseline, the date's baseline, the digits' height}. */
        private static float[] place(Spec sp, int w, int h, String time, Paint fill, float minDate) {
            float u = Math.min(w / 960f, h / 540f);
            android.graphics.Rect bounds = new android.graphics.Rect();
            fill.getTextBounds("0847", 0, 4, bounds);
            float cap = Math.max(fill.getTextSize() * 0.68f, -bounds.top);
            float dateBase = Math.max(65 * u, (sp.dateTop + 19) * u);
            float drop = Math.max(0, minDate - dateBase);
            dateBase += drop;
            float top = Math.max((sp.clockTop + 19) * u + drop, dateBase + 14 * u), base = top + cap;
            float tw = fill.measureText(time);
            // On the home screen (minDate) every clock is centred: the widgets frame it on both sides.
            boolean left = sp.left && minDate <= 0;
            return new float[] {left ? sp.clockLeft * u : (w - tw) / 2, base, dateBase, cap, left ? 1 : 0};
        }

        private static void paint(Canvas c, Loaded ls, int w, int h, String time, String header, Paint fill, float[] at) {
            Spec sp = ls.sp;
            float u = Math.min(w / 960f, h / 540f);
            float x = at[0], base = at[1], dateBase = at[2], cap = at[3];
            Paint image = new Paint(Paint.FILTER_BITMAP_FLAG);
            int[] ink = ink(ls);
            if (ink[0] != 0) {   // a flat colour, as the iPhone's Lock Screen: a soft shadow keeps it apart from busy rows
                Paint solid = new Paint(fill);
                solid.setColor(ink[0]);
                solid.setShadowLayer(22 * u, 0, 2 * u, ClockInk.light(ink[0]) ? 0x40000000 : 0x30FFFFFF);
                if (sp.water) {   // under the waterline, a fainter copy, as the water would show it
                    float waterline = h * 0.55f;
                    c.save();
                    c.clipRect(0, 0, w, waterline);
                    Rtl.text(c, time, x, base, solid);
                    c.restore();
                    c.save();
                    c.clipRect(0, waterline, w, h);
                    solid.setAlpha(120);
                    Rtl.text(c, time, x, base, solid);
                    c.restore();
                } else {
                    Rtl.text(c, time, x, base, solid);
                }
                if (ls.fg != null) cover(c, ls.fg, w, h, image);
                date(c, sp, u, w, header, at, ink[1]);
                return;
            }

            // The giant clock, filled with the frosted scene, a frost over it and a bright rim. Varela Round is about
            // 40% wider than Antonio: 0.8× its size keeps it inside the scene's frame.
            Paint shadow = new Paint(fill);
            shadow.setColor(0x2A000000);
            Paint frost = new Paint(fill);
            frost.setShader(new LinearGradient(0, base - cap, 0, base, sp.darkClock
                    ? new int[] {0x26FFFFFF, 0x44FFFFFF, 0x76FFFFFF} : new int[] {0x34DAE0FF, 0x56ECE8FF, 0x8AFFF2FC},
                    new float[] {0, 0.52f, 1}, Shader.TileMode.CLAMP));
            Paint rim = new Paint(fill);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(Math.max(1.5f, 1.2f * u));
            rim.setShader(new LinearGradient(0, base - cap, 0, base, new int[] {0xE4F4F8FF, 0xB9E8ECFF, 0xFAFFFFFF},
                    new float[] {0, 0.5f, 1}, Shader.TileMode.CLAMP));
            BitmapShader glass = new BitmapShader(ls.glass, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            Matrix m = new Matrix();
            m.setScale((float) w / ls.glass.getWidth(), (float) h / ls.glass.getHeight());
            glass.setLocalMatrix(m);
            fill.setShader(glass);
            if (sp.water) {
                float waterline = h * 0.55f;
                c.save();
                c.clipRect(0, 0, w, waterline);
                clock(c, time, x, base, u, shadow, fill, frost, rim, false);
                c.restore();
                if (ls.wet != null) {
                    BitmapShader wet = new BitmapShader(ls.wet, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                    Matrix mw = new Matrix();
                    mw.setScale((float) w / ls.wet.getWidth(), (float) h / ls.wet.getHeight());
                    wet.setLocalMatrix(mw);
                    fill.setShader(wet);
                }
                c.save();
                c.clipRect(0, waterline, w, h);
                clock(c, time, x, base, u, shadow, fill, frost, rim, true);
                c.restore();
            } else {
                clock(c, time, x, base, u, shadow, fill, frost, rim, false);
            }
            if (ls.fg != null) cover(c, ls.fg, w, h, image);   // the ridge, the canopy: in front of the clock
            date(c, sp, u, w, header, at, sp.darkDate ? 0xE1161F1D : 0xF6F8F8FC);
        }

        /** The date and weather above the clock, in Inter, in `color` (a light one with a soft shadow). */
        private static void date(Canvas c, Spec sp, float u, int w, String header, float[] at, int color) {
            Paint date = Ui.text(Ui.medium, 13.5f * u, color);
            date.setLetterSpacing(0.01f);
            if (ClockInk.light(color)) date.setShadowLayer(8 * u, 0, 1.5f * u, 0x91000000);
            float dw = date.measureText(header);
            Rtl.text(c, header, at[4] > 0 ? sp.dateLeft * u : (w - dw) / 2, at[2], date);
        }

        private static void clock(Canvas c, String time, float x, float base, float u, Paint shadow, Paint fill, Paint frost,
                Paint rim, boolean wet) {
            if (!wet) Rtl.text(c, time, x, base + 4 * u, shadow);
            fill.setAlpha(wet ? 158 : 255);
            Rtl.text(c, time, x, base, fill);
            frost.setAlpha(wet ? 110 : 200);
            Rtl.text(c, time, x, base, frost);
            rim.setAlpha(wet ? 60 : 150);
            Rtl.text(c, time, x, base, rim);
        }

        /** Centre-crops `b` over the whole frame. */
        private static void cover(Canvas c, Bitmap b, int w, int h, Paint p) {
            float s = Math.max(w / (float) b.getWidth(), h / (float) b.getHeight());
            float bw = b.getWidth() * s, bh = b.getHeight() * s;
            Rtl.bitmap(c, b, null, new RectF((w - bw) / 2, (h - bh) / 2, (w + bw) / 2, (h + bh) / 2), p);
        }
    }
}
