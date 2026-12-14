package dev.mahit.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

import java.util.Random;

/**
 * The TV tab's ambience (couch-tv's ambient-weather.js and Christmas look, 0.13.32 / #390), every part off by default:
 * weather particles (rain, snow, fog, storm flashes) following the forecast or forced, holiday snow, fairy lights along
 * the top, a holiday greeting, and a tint that follows the sun. Its own view over the art: only it redraws, ~30 fps,
 * and only while something moves, the home screen runs and the TV tab shows.
 */
final class AmbientView extends View {
    static final int NONE = 0, RAIN = 1, SNOW = 2, FOG = 3, STORM = 4;

    private static final int MAX_RAIN = 65, MAX_SNOW = 40, HOLIDAY_SNOW = 26, FOG_NODES = 4, BULBS = 26;
    private static final int[] BULB_COLORS = {0xFFFF6B5B, 0xFFFFD479, 0xFF5FD68D, 0xFFFFE9B8};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random random = new Random();
    // Particles in 1920×1080 units, preallocated (nothing allocates while drawing).
    private final float[] px = new float[MAX_RAIN], py = new float[MAX_RAIN], pa = new float[MAX_RAIN], ps = new float[MAX_RAIN],
            pl = new float[MAX_RAIN], pw = new float[MAX_RAIN], pv = new float[MAX_RAIN];
    private final float[] fx = new float[FOG_NODES], fy = new float[FOG_NODES], fr = new float[FOG_NODES], fv = new float[FOG_NODES];
    private final RadialGradient[] fogShader = new RadialGradient[FOG_NODES];
    private final Path garland = new Path();
    private int kind = NONE, count;
    private boolean lights, running, softSnow;
    private String greeting;
    private int tint;   // 0: none; else the sun phase's top colour
    private LinearGradient tintShader;
    private int tintFor, sizedW;
    private float flash;
    private long nextFlash, last;

    AmbientView(Context c) {
        super(c);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        text.setColor(0xFFFFF4DF);
        text.setTypeface(Ui.displaySemibold != null ? Ui.displaySemibold : Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
    }

    /** What the weather effect shows for `mode` (off, live, rain, snow) and WMO weather `code`. */
    static int kind(String mode, int code, boolean holidaySnow) {
        int k = NONE;
        if ("rain".equals(mode)) k = RAIN;
        else if ("snow".equals(mode)) k = SNOW;
        else if ("live".equals(mode)) {
            if (code == 95 || code == 96 || code == 99) k = STORM;
            else if (code >= 51 && code <= 67 || code >= 80 && code <= 82) k = RAIN;
            else if (code >= 71 && code <= 77 || code == 85 || code == 86) k = SNOW;
            else if (code == 45 || code == 48) k = FOG;
        }
        return k == NONE && holidaySnow ? SNOW : k;
    }

    /**
     * The sun tint's phase: 0 none (day), 1 night, 2 dawn/dusk twilight, 3 sunrise/sunset glow, 4 golden hour. Pure, for
     * tools/AmbientTest.
     */
    static int sunPhase(long now, long sunrise, long sunset) {
        if (sunrise <= 0 || sunset <= sunrise) return 0;
        long hour = 3_600_000L;
        long fromRise = now - sunrise, toSet = sunset - now;
        if (fromRise < -hour || toSet < -hour) return 1;
        if (fromRise < -hour / 4 || toSet < -hour / 4) return 2;
        if (fromRise < hour / 4 || toSet < hour / 4) return 3;
        if (fromRise < hour + hour / 2 || toSet < hour + hour / 2) return 4;
        return 0;
    }

    /** What shows; called when a setting, the weather or the minute changes (cheap when nothing did). */
    void set(int kind, boolean softSnow, boolean lights, String greeting, int sunPhase) {
        boolean changed = kind != this.kind || softSnow != this.softSnow;
        this.lights = lights;
        this.greeting = greeting;
        this.softSnow = softSnow;
        if (sunPhase != tintFor) {
            tintFor = sunPhase;
            tintShader = null;
        }
        if (changed) {
            this.kind = kind;
            count = kind == SNOW ? (softSnow ? HOLIDAY_SNOW : MAX_SNOW) : kind == RAIN || kind == STORM ? MAX_RAIN : 0;
            for (int i = 0; i < count; i++) reset(i, true);
            for (int i = 0; i < FOG_NODES; i++) {
                fx[i] = random.nextFloat() * 1920;
                fy[i] = 1080 * (0.35f + 0.6f * random.nextFloat());
                fr[i] = 260 + 220 * random.nextFloat();
                fv[i] = (0.12f + 0.16f * random.nextFloat()) * (random.nextBoolean() ? 1 : -1);
                fogShader[i] = null;
            }
            nextFlash = SystemClock.uptimeMillis() + 8000 + random.nextInt(10_000);
            flash = 0;
        }
        last = SystemClock.uptimeMillis();
        invalidate();
    }

    void setRunning(boolean on) {
        if (running == on) return;
        running = on;
        last = SystemClock.uptimeMillis();
        if (on) invalidate();
    }

    boolean showing() {
        return kind != NONE || lights || greeting != null || tintFor != 0;
    }

    private boolean moving() {
        return kind != NONE || lights;
    }

    private void reset(int i, boolean anywhere) {
        if (kind == SNOW) {
            px[i] = random.nextFloat() * 2020 - 50;
            py[i] = anywhere ? random.nextFloat() * 1080 : -10;
            pl[i] = 1.8f + 2f * random.nextFloat();       // radius
            ps[i] = 1.2f + 1.6f * random.nextFloat();     // fall speed
            pw[i] = -0.4f + 0.8f * random.nextFloat();    // drift
            pv[i] = random.nextFloat() * 6.283f;          // wobble phase
            pa[i] = 0.25f + 0.4f * random.nextFloat();
        } else {
            px[i] = random.nextFloat() * 2220 - 150;
            pl[i] = 28 + 24 * random.nextFloat();
            py[i] = anywhere ? random.nextFloat() * 1080 : -pl[i];
            ps[i] = 24 + 12 * random.nextFloat();
            pw[i] = 1.2f + 0.6f * random.nextFloat();
            pa[i] = 0.12f + 0.2f * random.nextFloat();
        }
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || !showing()) return;
        float s = w / 1920f;
        long now = SystemClock.uptimeMillis();
        float dt = Math.min(0.1f, (now - last) / 1000f);
        last = now;
        float step = running ? dt * 60 : 0;   // per 60th of a second: the same speed at any frame rate
        if (tintFor != 0) drawTint(c, w, h);
        if (kind == RAIN || kind == STORM) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(0xFFCDE1FF);
            for (int i = 0; i < count; i++) {
                py[i] += ps[i] * step;
                px[i] += ps[i] * step * 0.16f;
                if (py[i] > 1080) reset(i, false);
                paint.setStrokeWidth(pw[i] * s);
                paint.setAlpha(Math.round(255 * pa[i]));
                c.drawLine(px[i] * s, py[i] * s, (px[i] - pl[i] * 0.16f) * s, (py[i] - pl[i]) * s, paint);
            }
            if (kind == STORM) {
                if (now >= nextFlash && flash <= 0) {
                    flash = 0.2f + 0.15f * random.nextFloat();   // a soft wash, never blinding
                    nextFlash = now + 14_000 + random.nextInt(18_000);
                }
                if (flash > 0) {
                    flash = Math.max(0, flash - dt * 1.4f);
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(0xFFE1EBFF);
                    paint.setAlpha(Math.round(255 * flash));
                    c.drawRect(0, 0, w, h, paint);
                }
            }
        } else if (kind == SNOW) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFF5FAFF);
            for (int i = 0; i < count; i++) {
                pv[i] += 0.025f * step;
                py[i] += ps[i] * step;
                px[i] += ((float) Math.sin(pv[i]) * 0.75f + pw[i]) * step;
                if (py[i] > 1090 || px[i] < -20 || px[i] > 1940) reset(i, false);
                paint.setAlpha(Math.round(255 * pa[i] * (softSnow ? 0.85f : 1)));
                c.drawCircle(px[i] * s, py[i] * s, pl[i] * s, paint);
            }
        } else if (kind == FOG) {
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < FOG_NODES; i++) {
                fx[i] += fv[i] * step;
                if (fv[i] > 0 && fx[i] - fr[i] > 1920) fx[i] = -fr[i];
                if (fv[i] < 0 && fx[i] + fr[i] < 0) fx[i] = 1920 + fr[i];
                if (fogShader[i] == null || sizedW != w) {
                    fogShader[i] = new RadialGradient(0, 0, fr[i] * s, new int[] {0x14DCE6F0, 0x09DCE6F0, 0x00DCE6F0},
                            new float[] {0.1f, 0.6f, 1}, Shader.TileMode.CLAMP);
                }
                c.save();
                c.translate(fx[i] * s, fy[i] * s);
                paint.setShader(fogShader[i]);
                c.drawCircle(0, 0, fr[i] * s, paint);
                paint.setShader(null);
                c.restore();
            }
        }
        if (lights) drawLights(c, w, s, now);
        if (greeting != null) drawGreeting(c, w, s);
        sizedW = w;
        paint.setAlpha(255);
        if (running && moving() && isShown()) postInvalidateDelayed(33);
    }

    private void drawTint(Canvas c, int w, int h) {
        if (tintShader == null || sizedW != w) {
            int top, bottom;
            switch (tintFor) {
                case 1: top = 0x52080C18; bottom = 0x73050812; break;            // night: a deep blue
                case 2: top = 0x4723123A; bottom = 0x610E122A; break;            // twilight: violet
                case 3: top = 0x38F56441; bottom = 0x471E1237; break;            // sunrise/sunset: coral to dusk
                default: top = 0x2EFF9632; bottom = 0x00000000; break;           // golden hour: warm
            }
            tintShader = new LinearGradient(0, 0, 0, h, top, bottom, Shader.TileMode.CLAMP);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(tintShader);
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(null);
    }

    private void drawLights(Canvas c, int w, float s, long now) {
        if (sizedW != w || garland.isEmpty()) {
            garland.reset();
            garland.moveTo(0, 4 * s);
            garland.quadTo(160 * s, 28 * s, 320 * s, 8 * s);
            for (int x = 320; x < 1920; x += 320) garland.quadTo((x + 160) * s, ((x / 320) % 2 == 1 ? -12 : 28) * s, (x + 320) * s, 8 * s);   // SVG's T: the control mirrors
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * s);
        paint.setColor(0x38DCEBDC);
        c.drawPath(garland, paint);
        paint.setStyle(Paint.Style.FILL);
        for (int i = 1; i < BULBS; i++) {
            float f = i / (float) BULBS, x = (40 + f * 1840) * s, y = (8 + Math.abs((float) Math.sin(f * 6 * Math.PI)) * 14 + 9) * s;
            int col = BULB_COLORS[i % BULB_COLORS.length];
            // Each third of the bulbs breathes on its own beat (2.4 s, offset), as couch-tv's CSS twinkle.
            float tw = 0.55f + 0.45f * (float) Math.sin(now / 2400.0 * 6.283 + (i % 3) * 2.1);
            paint.setColor(col);
            paint.setAlpha(Math.round(56 * tw));
            c.drawCircle(x, y, 10 * s, paint);
            paint.setAlpha(Math.round(255 * (0.6f + 0.4f * tw)));
            c.drawCircle(x, y, 4.2f * s, paint);
        }
    }

    private void drawGreeting(Canvas c, int w, float s) {
        text.setTextSize(26 * s);
        text.setShadowLayer(8 * s, 0, 2 * s, 0x66000000);
        float tw = text.measureText(greeting), x = w - 64 * s - tw, y = 150 * s;
        Rtl.text(c, greeting, x, y, text);
        // A small gold star before it.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xF2FFD984);
        float cx = x - 22 * s, cy = y - 9 * s, r = 10 * s;
        garlandStar.rewind();
        for (int i = 0; i < 10; i++) {
            double a = -Math.PI / 2 + i * Math.PI / 5;
            float rr = i % 2 == 0 ? r : r * 0.45f;
            float sx = cx + (float) Math.cos(a) * rr, sy = cy + (float) Math.sin(a) * rr;
            if (i == 0) garlandStar.moveTo(sx, sy);
            else garlandStar.lineTo(sx, sy);
        }
        garlandStar.close();
        c.drawPath(garlandStar, paint);
    }

    private final Path garlandStar = new Path();
}
