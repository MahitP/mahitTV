package dev.mahit.tv;

/**
 * The Clock Scenes' clock colour (Prefs.clockColor), as the iPhone's Lock Screen does it: a flat colour, by default
 * tinted from the photo itself and light or dark, whichever reads best over what's behind the digits; or one the
 * person picks (white, a few soft colours, or the old frosted glass). Pure Java (no Android), so it's tested on the
 * computer (tools/ClockInkTest.java); web/saver.js has the same rules.
 */
final class ClockInk {
    private ClockInk() {}

    static final String AUTO = "auto", GLASS = "glass";
    /** The choices in Settings' order; after "auto" and before "glass", the fixed colours of COLORS. */
    static final String[] IDS = {AUTO, "white", "cream", "sky", "mint", "lilac", "rose", "amber", "ink", GLASS};
    static final int[] COLORS = {0, 0xFFFFFFFF, 0xFFF7EAD2, 0xFFBFDDFF, 0xFFBEEFD9, 0xFFD9CCFF, 0xFFFFC8D6, 0xFFFFD48A,
            0xFF1C1F24, 0};

    static String normalize(String id) {
        for (String s : IDS) if (s.equals(id)) return s;
        return AUTO;
    }

    /** A fixed choice's colour; 0 for "auto" and "glass". */
    static int preset(String id) {
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(id)) return COLORS[i];
        return 0;
    }

    /**
     * {clock, date} for "auto": `px` is the photo (ARGB, w × h, any small size); the bands are the digits' and the
     * date's rows, as fractions of the height. The hue is the photo's most vivid one; the tint is near white over dark
     * rows and deep over bright ones (tint).
     */
    static int[] auto(int[] px, int w, int h, float clockTop, float clockBottom, float dateTop, float dateBottom) {
        float[] hs = hue(px);
        return new int[] {tint(hs, luminance(px, w, h, 0.22f, 0.78f, clockTop, clockBottom)),
                tint(hs, luminance(px, w, h, 0.2f, 0.8f, dateTop, dateBottom))};
    }

    /** {hue 0-360, saturation 0-1}: the strongest of 36 hue bins, weighted by saturation × value; grey photos: cool. */
    static float[] hue(int[] px) {
        float[] weight = new float[36], sin = new float[36], cos = new float[36], sat = new float[36];
        float[] hsv = new float[3];
        for (int c : px) {
            hsv(c, hsv);
            if (hsv[2] < 0.15f || hsv[1] < 0.12f) continue;
            float wgt = hsv[1] * hsv[2];
            int bin = Math.min(35, (int) (hsv[0] / 10));
            double rad = Math.toRadians(hsv[0]);
            weight[bin] += wgt;
            sin[bin] += (float) Math.sin(rad) * wgt;
            cos[bin] += (float) Math.cos(rad) * wgt;
            sat[bin] += hsv[1] * wgt;
        }
        int best = 0;
        float total = 0;
        for (int i = 0; i < 36; i++) {
            // A bin with its neighbours: a hue spread over two bins isn't beaten by a narrow one.
            float near = weight[i] + 0.5f * (weight[(i + 35) % 36] + weight[(i + 1) % 36]);
            float bestNear = weight[best] + 0.5f * (weight[(best + 35) % 36] + weight[(best + 1) % 36]);
            if (near > bestNear) best = i;
            total += weight[i];
        }
        if (total < px.length * 0.01f || weight[best] <= 0) return new float[] {215, 0.12f};
        float deg = (float) Math.toDegrees(Math.atan2(sin[best], cos[best]));
        return new float[] {(deg + 360) % 360, sat[best] / weight[best]};
    }

    /**
     * The two tints of hue `hs` (light, dark): light while it keeps 2:1 over `behind` (giant digits with a soft shadow
     * read at that, and the iPhone keeps its clock light over all but bright skies), else whichever stands out more.
     */
    static int tint(float[] hs, float behind) {
        int light = hsvColor(hs[0], Math.min(0.18f, hs[1] * 0.35f), 1f);
        int dark = hsvColor(hs[0], Math.max(0.3f, Math.min(0.6f, hs[1] * 0.75f)), 0.22f);
        float cl = contrast(relative(light), behind), cd = contrast(relative(dark), behind);
        return cl >= 2f || cl >= cd ? light : dark;
    }

    /** Mean relative luminance of the band's pixels (columns x0-x1 and rows y0-y1, fractions). */
    static float luminance(int[] px, int w, int h, float x0, float x1, float y0, float y1) {
        int c0 = Math.max(0, (int) (x0 * w)), c1 = Math.min(w, Math.max(c0 + 1, (int) (x1 * w)));
        int r0 = Math.max(0, Math.min(h - 1, (int) (y0 * h))), r1 = Math.min(h, Math.max(r0 + 1, (int) Math.ceil(y1 * h)));
        double sum = 0;
        for (int y = r0; y < r1; y++) for (int x = c0; x < c1; x++) sum += relative(px[y * w + x]);
        return (float) (sum / ((r1 - r0) * (c1 - c0)));
    }

    /** WCAG's contrast ratio of two relative luminances. */
    static float contrast(float a, float b) {
        return (Math.max(a, b) + 0.05f) / (Math.min(a, b) + 0.05f);
    }

    static float relative(int c) {
        return 0.2126f * lin((c >> 16) & 255) + 0.7152f * lin((c >> 8) & 255) + 0.0722f * lin(c & 255);
    }

    private static float lin(int v) {
        float s = v / 255f;
        return s <= 0.04045f ? s / 12.92f : (float) Math.pow((s + 0.055f) / 1.055f, 2.4f);
    }

    static void hsv(int c, float[] out) {
        float r = ((c >> 16) & 255) / 255f, g = ((c >> 8) & 255) / 255f, b = (c & 255) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b)), d = max - min;
        float hue = d == 0 ? 0 : max == r ? 60 * (((g - b) / d) % 6) : max == g ? 60 * ((b - r) / d + 2) : 60 * ((r - g) / d + 4);
        out[0] = (hue + 360) % 360;
        out[1] = max == 0 ? 0 : d / max;
        out[2] = max;
    }

    static int hsvColor(float h, float s, float v) {
        float c = v * s, x = c * (1 - Math.abs((h / 60) % 2 - 1)), m = v - c;
        float r, g, b;
        if (h < 60) { r = c; g = x; b = 0; }
        else if (h < 120) { r = x; g = c; b = 0; }
        else if (h < 180) { r = 0; g = c; b = x; }
        else if (h < 240) { r = 0; g = x; b = c; }
        else if (h < 300) { r = x; g = 0; b = c; }
        else { r = c; g = 0; b = x; }
        return 0xFF000000 | Math.round((r + m) * 255) << 16 | Math.round((g + m) * 255) << 8 | Math.round((b + m) * 255);
    }

    /** True when `color` is light (its shadow is dark): a dark one gets a faint light glow instead. */
    static boolean light(int color) {
        return relative(color) > 0.3f;
    }

    /**
     * {white veil, black veil} for these pixels: white lifts the darkest parts to 0.62 (dark ink), black brings the
     * brightest down to 0.42 (white ink); each between a light dim and a thick one, so the wallpaper still shows.
     */
    static float[] veils(int[] px) {
        float sum = 0, hi = 0, lo = 1;
        int n = 0, step = Math.max(1, px.length / 2048);
        for (int i = 0; i < px.length; i += step, n++) {
            int p = px[i];
            float l = (0.2126f * ((p >> 16) & 0xFF) + 0.7152f * ((p >> 8) & 0xFF) + 0.0722f * (p & 0xFF)) / 255f;
            sum += l;
            hi = Math.max(hi, l);
            lo = Math.min(lo, l);
        }
        float mean = n == 0 ? 0.5f : sum / n, bright = (mean + hi) / 2, dim = (mean + lo) / 2;
        float white = (0.62f - dim) / Math.max(0.05f, 1 - dim), black = 1 - 0.42f / Math.max(0.42f, bright);
        return new float[] {Math.max(0.30f, Math.min(0.85f, white)), Math.max(0.25f, Math.min(0.80f, black))};
    }
}
