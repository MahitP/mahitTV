package dev.mahit.tv;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;

/**
 * The Sleepy Welly screensaver (Prefs.saverStyle "welly"): our take on tvOS's Snoopy screensaver, as a flat
 * illustration. Welly naps on the crest of a hill, breathing slowly, with z's drifting up; about once a minute one eye
 * opens for a peek and closes again. At night (the sun, HomeData.isNight) the sky is deep blue with twinkling stars
 * and a crescent moon; by day it's a soft sky with a sun's glow and slow clouds. The date and time sit top left,
 * drifting a little against burn-in. Everything is built in size() and night(); draw() allocates nothing.
 */
final class WellyNap {
    // Seconds: a breath, the peeks (the first, then every PEEK_EVERY, each PEEK_S long), a z's rise.
    static final double BREATH_S = 4.6, PEEK_FIRST_S = 26, PEEK_EVERY_S = 52, PEEK_S = 2.6, Z_S = 4.2;
    private static final int STARS = 80, CLOUDS = 3;
    /** The hills, in 1920 × 1080 units: base line, crest height, crest x and spread. Welly sleeps on the front crest. */
    private static final float BACK_BASE = 864, BACK_CREST = 724, BACK_X = 384, BACK_SPREAD = 540;
    private static final float FRONT_BASE = 994, FRONT_CREST = 805, FRONT_X = 1152, FRONT_SPREAD = 576;
    private static final float R = 116, MARGIN = 80;

    private final WellyBot bot = new WellyBot();
    private final WellyBot.Frame frame = new WellyBot.Frame();
    private final WellyDraw draw = new WellyDraw();
    private final Path back = new Path(), front = new Path(), moon = new Path(), cloud = new Path(), hole = new Path();
    private final Paint sky = new Paint(), backPaint = new Paint(Paint.ANTI_ALIAS_FLAG), frontPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG), moonPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint star = new Paint(Paint.ANTI_ALIAS_FLAG), cloudPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG), sunPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Paint datePaint, timePaint, zPaint;
    private final float[] starX = new float[STARS], starY = new float[STARS], starR = new float[STARS],
            starRate = new float[STARS], starPhase = new float[STARS];
    private final float[] cloudX = new float[CLOUDS], cloudY = new float[CLOUDS], cloudScale = new float[CLOUDS],
            cloudSpeed = new float[CLOUDS];
    private int w, h;
    private float k;
    private boolean night = true, instant;
    private int ink;

    WellyNap() {
        bot.setExpression(WellyBot.Expression.ENDORMI, 0);
        sky.setDither(true);
        frontPaint.setDither(true);
        java.util.Random r = new java.util.Random(7);
        for (int i = 0; i < STARS; i++) {
            starX[i] = r.nextFloat();
            starY[i] = (float) Math.pow(r.nextFloat(), 1.4) * 0.62f;   // more of them high up, as the sky darkens there
            starR[i] = 1.1f + r.nextFloat() * 1.7f;
            starRate[i] = 0.25f + r.nextFloat() * 0.6f;
            starPhase[i] = r.nextFloat() * 6.28f;
        }
        for (int i = 0; i < CLOUDS; i++) {
            cloudX[i] = 0.12f + i * 0.36f + r.nextFloat() * 0.1f;
            cloudY[i] = 0.38f + r.nextFloat() * 0.1f;   // under the clock, over the hills
            cloudScale[i] = 0.75f + r.nextFloat() * 0.5f;
            cloudSpeed[i] = 5 + r.nextFloat() * 6;   // px a second at 1080p: barely moving
        }
    }

    /** Animations off: the scene holds still (no breath, no z's rising, no twinkle). */
    void instant(boolean value) {
        instant = value;
        bot.setReducedMotion(value);
    }

    void size(int width, int height) {
        if (width == w && height == h) return;
        w = width;
        h = height;
        k = w / 1920f;
        hill(back, BACK_BASE, BACK_CREST, BACK_X, BACK_SPREAD);
        hill(front, FRONT_BASE, FRONT_CREST, FRONT_X, FRONT_SPREAD);
        // The crescent: the moon's disc less a slightly smaller one up and to its right.
        float mx = 1560 * k, my = 230 * k, mr = 54 * k;
        moon.reset();
        moon.addCircle(mx, my, mr, Path.Direction.CW);
        hole.reset();
        hole.addCircle(mx + mr * 0.42f, my - mr * 0.2f, mr * 0.9f, Path.Direction.CW);
        moon.op(hole, Path.Op.DIFFERENCE);
        // A cloud: four puffs on a flat base, drawn at the origin and moved for each cloud.
        cloud.reset();
        cloud.addCircle(-70 * k, 10 * k, 46 * k, Path.Direction.CW);
        cloud.addCircle(-12 * k, -22 * k, 62 * k, Path.Direction.CW);
        cloud.addCircle(54 * k, -4 * k, 50 * k, Path.Direction.CW);
        cloud.addCircle(104 * k, 18 * k, 34 * k, Path.Direction.CW);
        hole.reset();
        hole.addRect(-140 * k, 18 * k, 160 * k, 80 * k, Path.Direction.CW);
        cloud.op(hole, Path.Op.DIFFERENCE);
        datePaint = Ui.text(Ui.semibold, 34 * k, 0xFFFFFFFF);
        timePaint = Ui.numbers(Ui.displaySemibold, 150 * k, 0xFFFFFFFF);
        timePaint.setLetterSpacing(-0.01f);
        zPaint = Ui.text(Ui.semibold, 30 * k, 0xFFFFFFFF);
        zPaint.setTextAlign(Paint.Align.CENTER);
        palette();
    }

    /** Night (stars and the moon) or day (the sun's glow and clouds); the sky's colours follow. */
    void night(boolean value) {
        if (value == night && w > 0 && sky.getShader() != null) return;
        night = value;
        if (w > 0) palette();
    }

    private void palette() {
        int[] skyColors = night ? new int[] {0xFF060A18, 0xFF0D1830, 0xFF1B2A45} : new int[] {0xFF6FA3D6, 0xFFA9CDEA, 0xFFE9F1F4};
        sky.setShader(new LinearGradient(0, 0, 0, h, skyColors, new float[] {0, 0.55f, 1}, Shader.TileMode.CLAMP));
        backPaint.setColor(night ? 0xFF1A2840 : 0xFFB9D3B4);
        frontPaint.setShader(new LinearGradient(0, FRONT_CREST * k, 0, h,
                night ? 0xFF15213A : 0xFFEDE3C6, night ? 0xFF0A1220 : 0xFFD8C9A3, Shader.TileMode.CLAMP));
        float gx = 1560 * k, gy = 230 * k;
        glow.setShader(night
                ? new RadialGradient(gx, gy, 190 * k, 0x38F4EBD0, 0x00F4EBD0, Shader.TileMode.CLAMP)
                : new RadialGradient(gx, gy, 460 * k, new int[] {0x99FFF6E0, 0x33FFF1D6, 0x00FFF1D6}, new float[] {0, 0.4f, 1}, Shader.TileMode.CLAMP));
        moonPaint.setColor(0xFFF4EBD0);
        sunPaint.setColor(0xF2FFF8E2);
        cloudPaint.setColor(0xD9FFFFFF);
        shadow.setColor(night ? 0x59000000 : 0x26203040);
        ink = night ? 0xFFFFFFFF : 0xFF1D2B45;
        datePaint.setColor(Ui.alpha(ink, 0.78f));
        timePaint.setColor(Ui.alpha(ink, 0.92f));
    }

    /** A hill: a smooth bump (a Gaussian) on a base line, closed along the bottom of the screen. */
    private void hill(Path p, float base, float crest, float cx, float spread) {
        p.reset();
        p.moveTo(0, h);
        for (int i = 0; i <= 64; i++) {
            float x = 1920f * i / 64;
            p.lineTo(x * k, hillY(x, base, crest, cx, spread) * k);
        }
        p.lineTo(w, h);
        p.close();
    }

    static float hillY(float x, float base, float crest, float cx, float spread) {
        double d = (x - cx) / spread;
        return (float) (base - (base - crest) * Math.exp(-d * d));
    }

    /** How open the peeking eye is at t seconds (0: asleep, 1: as open as a peek gets). */
    static double peek(double t) {
        if (t < PEEK_FIRST_S) return 0;
        double p = (t - PEEK_FIRST_S) % PEEK_EVERY_S;
        if (p >= PEEK_S) return 0;
        double up = 0.35, down = 0.5;
        if (p < up) return ease(p / up);
        if (p > PEEK_S - down) return ease((PEEK_S - p) / down);
        return 1;
    }

    private static double ease(double x) {
        x = Math.max(0, Math.min(1, x));
        return x * x * (3 - 2 * x);
    }

    /** t: seconds since the screensaver came up. clock and date: the strings to show. dx, dy: the slow drift. */
    void draw(Canvas c, double t, String clock, String date, float dx, float dy) {
        if (w == 0) return;
        double motion = instant ? 0 : t;
        c.drawRect(0, 0, w, h, sky);
        c.drawRect(0, 0, w, h, glow);
        if (night) {
            for (int i = 0; i < STARS; i++) {
                float a = instant ? 0.6f : 0.35f + 0.55f * (0.5f + 0.5f * (float) Math.sin(motion * starRate[i] + starPhase[i]));
                star.setColor(Ui.alpha(0xFFFFFFFF, a));
                c.drawCircle(starX[i] * w, starY[i] * h, starR[i] * k, star);
            }
            c.drawPath(moon, moonPaint);
        } else {
            c.drawCircle(1560 * k, 230 * k, 58 * k, sunPaint);
            float span = w + 480 * k;
            for (int i = 0; i < CLOUDS; i++) {
                float x = ((cloudX[i] * span + cloudSpeed[i] * k * (float) motion) % span) - 240 * k;
                c.save();
                c.translate(x, cloudY[i] * h);
                c.scale(cloudScale[i], cloudScale[i]);
                c.drawPath(cloud, cloudPaint);
                c.restore();
            }
        }
        c.drawPath(back, backPaint);
        c.drawPath(front, frontPaint);
        drawWelly(c, t, motion);
        // The date and the time, top left (as tvOS's Snoopy), drifting with the rest of the screensaver's clocks.
        float x = MARGIN * k + dx, dateBase = 150 * k + dy;
        Rtl.text(c, date, x, dateBase, datePaint);
        Rtl.text(c, clock, x - 4 * k, dateBase + 22 * k + Ui.cap(timePaint), timePaint);
    }

    private void drawWelly(Canvas c, double t, double motion) {
        double breath = Math.sin(motion * 2 * Math.PI / BREATH_S), peek = instant ? 0 : peek(t);
        WellyBot.Frame f = bot.sample(t, frame);
        // Lying down: wider than tall, a little tilted; each breath lifts the back and narrows the body slightly.
        f.bodyScaleX = 1.1 - 0.016 * breath;
        f.bodyScaleY = 0.86 + 0.034 * breath;
        f.rotation = -0.06;
        f.centerX = f.centerY = 0;
        f.lid = 1;
        f.eyeOpen0 = 0.08;
        f.eyeOpen1 = 0.08 + 0.8 * peek;
        // The peek looks out at whoever's there, then back to sleep.
        f.gazeYaw = f.gazeYaw * (1 - peek);
        f.gazePitch = f.gazePitch * (1 - peek) + 2 * peek;
        float r = R * k, cx = FRONT_X * k, crest = hillY(FRONT_X, FRONT_BASE, FRONT_CREST, FRONT_X, FRONT_SPREAD) * k;
        float cy = crest - r * (float) f.bodyScaleY * 0.94f;
        float sw = r * 1.45f * (float) f.bodyScaleX, sh = r * 0.16f;
        c.drawOval(cx - sw / 2, crest - sh / 2 + 2 * k, cx + sw / 2, crest + sh / 2 + 2 * k, shadow);
        c.save();
        c.translate(cx, cy);
        draw.draw(c, f, r, t, null, 1);
        c.restore();
        drawZs(c, cx + r * 0.62f, cy - r * 0.72f, motion, peek);
    }

    /** Three z's rising up and to the right, one every third of Z_S; they rest while Welly peeks. */
    private void drawZs(Canvas c, float x0, float y0, double motion, double peek) {
        for (int i = 0; i < 3; i++) {
            double p = instant ? (i + 0.5) / 3 : ((motion / Z_S) + i / 3.0) % 1;
            double a = p < 0.18 ? p / 0.18 : 1 - (p - 0.18) / 0.82;
            a *= 0.8 * (1 - peek);
            if (a <= 0.01) continue;
            float x = x0 + (float) (p * 140 + Math.sin(p * Math.PI * 2) * 12) * k, y = y0 - (float) (p * 190) * k;
            zPaint.setTextSize((26 + (float) p * 30) * k * Ui.textScale);
            zPaint.setColor(Ui.alpha(ink, (float) a));
            c.save();
            c.rotate(-12, x, y);
            Rtl.text(c, "z", x, y, zPaint);
            c.restore();
        }
    }
}
