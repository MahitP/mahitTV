package dev.mahit.tv;

import java.util.Arrays;

/** The blurred wallpaper behind Settings: its veil keeps the ink readable (about 4.5:1) and never hides the picture. */
public final class WallpaperVeilTest {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static int[] fill(int color) {
        int[] px = new int[64 * 36];
        Arrays.fill(px, color);
        return px;
    }

    /** `color` under a veil of `veil` at `a`. */
    private static int under(int color, int veil, float a) {
        int r = Math.round(((color >> 16) & 0xFF) * (1 - a) + ((veil >> 16) & 0xFF) * a);
        int g = Math.round(((color >> 8) & 0xFF) * (1 - a) + ((veil >> 8) & 0xFF) * a);
        int b = Math.round((color & 0xFF) * (1 - a) + (veil & 0xFF) * a);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    private static float contrast(int ink, int back) {
        return ClockInk.contrast(ClockInk.relative(ink), ClockInk.relative(back));
    }

    public static void main(String[] args) {
        int white = 0xFFFFFFFF, black = 0xFF000000, ink = 0xFF1C1C1E;
        for (int wall : new int[] {0xFFEEF2F6, 0xFFB9C0C4, 0xFF7A8288, 0xFF3A4048, 0xFF101418}) {
            float[] v = ClockInk.veils(fill(wall));
            check(contrast(white, under(wall, black, v[1])) >= 4.5f, "white ink reads over " + Integer.toHexString(wall));
            check(contrast(ink, under(wall, white, v[0])) >= 4.5f, "dark ink reads over " + Integer.toHexString(wall));
            check(v[0] <= 0.85f && v[1] <= 0.80f, "the wallpaper still shows through");
        }
        // A dark wallpaper only gets the light dim behind white ink; a bright one only the light lift behind dark ink.
        check(ClockInk.veils(fill(0xFF101418))[1] == 0.25f, "a dark wallpaper keeps most of its picture");
        check(ClockInk.veils(fill(0xFFEEF2F6))[0] == 0.30f, "a bright wallpaper keeps most of its picture");
        // A bright patch counts: half fog over half forest still gets a veil thick enough for the fog.
        int[] split = fill(0xFF1E2A22);
        for (int i = 0; i < split.length / 2; i++) split[i] = 0xFFE4E6E8;
        check(contrast(white, under(0xFFE4E6E8, black, ClockInk.veils(split)[1])) >= 3f, "the fog half still reads");
        System.out.println("WallpaperVeilTest: 18 checks passed");
    }
}
