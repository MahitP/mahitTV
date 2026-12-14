package dev.mahit.tv;

import java.util.Arrays;

/** Clock Colour's "Matches the Photo": the photo's hue, light over dark rows and deep over bright ones. */
public final class ClockInkTest {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static int[] fill(int color) {
        int[] px = new int[16 * 9];
        Arrays.fill(px, color);
        return px;
    }

    public static void main(String[] args) {
        int[] night = fill(0xFF14202C);
        int[] inks = ClockInk.auto(night, 16, 9, 0.2f, 0.4f, 0.1f, 0.15f);
        check(ClockInk.light(inks[0]) && ClockInk.contrast(ClockInk.relative(inks[0]), ClockInk.relative(0xFF14202C)) >= 3,
                "a night sky gets a light clock that reads");
        int[] snow = fill(0xFFEEF2F6);
        inks = ClockInk.auto(snow, 16, 9, 0.2f, 0.4f, 0.1f, 0.15f);
        check(!ClockInk.light(inks[0]) && ClockInk.contrast(ClockInk.relative(inks[0]), ClockInk.relative(0xFFEEF2F6)) >= 3,
                "a bright sky gets a dark clock that reads");
        // Top half bright (the date), bottom half dark (the clock): each its own.
        int[] split = fill(0xFF101418);
        for (int i = 0; i < 16 * 4; i++) split[i] = 0xFFF4F4F0;
        inks = ClockInk.auto(split, 16, 9, 0.6f, 0.9f, 0.05f, 0.3f);
        check(ClockInk.light(inks[0]) && !ClockInk.light(inks[1]), "the clock and the date each read over their own rows");
        int[] orange = fill(0xFF101010);
        for (int i = 0; i < orange.length; i += 2) orange[i] = 0xFFE07A20;
        float[] hs = ClockInk.hue(orange);
        check(hs[0] > 20 && hs[0] < 35 && hs[1] > 0.5f, "an orange sunset's hue: " + hs[0]);
        float[] grey = ClockInk.hue(fill(0xFF808080));
        check(grey[1] < 0.2f, "a grey photo: a cool, almost white tint");
        float[] hsv = new float[3];
        ClockInk.hsv(ClockInk.hsvColor(200, 0.5f, 0.8f), hsv);
        check(Math.abs(hsv[0] - 200) < 1.5f && Math.abs(hsv[1] - 0.5f) < 0.02f && Math.abs(hsv[2] - 0.8f) < 0.01f, "HSV round trip");
        check(ClockInk.AUTO.equals(ClockInk.normalize("purple")) && ClockInk.preset("white") == 0xFFFFFFFF
                && ClockInk.preset(ClockInk.GLASS) == 0 && ClockInk.IDS.length == ClockInk.COLORS.length, "the choices");
        System.out.println("ClockInkTest: passed");
    }
}
