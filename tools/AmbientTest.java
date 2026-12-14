package dev.mahit.tv;

/** The TV tab's ambience: which effect a setting and a weather code give, and the sun tint's phase. */
public final class AmbientTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        check(AmbientView.kind("off", 61, false) == AmbientView.NONE, "off ignores rain");
        check(AmbientView.kind("live", 61, false) == AmbientView.RAIN, "live: rain code");
        check(AmbientView.kind("live", 73, false) == AmbientView.SNOW, "live: snow code");
        check(AmbientView.kind("live", 45, false) == AmbientView.FOG, "live: fog code");
        check(AmbientView.kind("live", 95, false) == AmbientView.STORM, "live: thunderstorm");
        check(AmbientView.kind("live", 0, false) == AmbientView.NONE, "live: clear sky");
        check(AmbientView.kind("rain", 0, false) == AmbientView.RAIN && AmbientView.kind("snow", 61, false) == AmbientView.SNOW, "forced");
        check(AmbientView.kind("off", 0, true) == AmbientView.SNOW, "holiday snow on a clear day");
        check(AmbientView.kind("live", 61, true) == AmbientView.RAIN, "real rain wins over holiday snow");
        long h = 3_600_000L, rise = 10 * h, set = 20 * h;
        check(AmbientView.sunPhase(12 * h + h / 2, rise, set) == 0, "midday: no tint");
        check(AmbientView.sunPhase(2 * h, rise, set) == 1, "night");
        check(AmbientView.sunPhase(rise - h / 2, rise, set) == 2, "twilight");
        check(AmbientView.sunPhase(set, rise, set) == 3, "sunset glow");
        check(AmbientView.sunPhase(rise + h, rise, set) == 4, "golden hour");
        check(AmbientView.sunPhase(12 * h, 0, 0) == 0, "no forecast: none");
        // The Home tab's house in daylight (HouseView.setSun): the sun from the east in the morning, the west at evening.
        check(Math.abs(HouseView.sunEast(rise, rise, set) - 1) < 1e-3, "sunrise: the sun in the east");
        check(Math.abs(HouseView.sunEast((rise + set) / 2, rise, set)) < 1e-3, "noon: overhead");
        check(Math.abs(HouseView.sunEast(set, rise, set) + 1) < 1e-3, "sunset: the west");
        check(HouseView.sunEast(2 * h, rise, set) == 0 && HouseView.sunEast(12 * h, 0, 0) == 0, "night, no forecast: none");
        float[] dusk = HouseView.sunTint(3, -1), dawn = HouseView.sunTint(4, 1), moon = HouseView.sunTint(1, 0);
        check(dusk[0] > dusk[2], "sunset light is warm");
        check(dawn[2] > dawn[0], "morning light is cool");
        check(moon[0] < 1 && moon[1] < 1 && moon[2] > moon[0], "moonlight is dim and blue");
        // ↑ over the screensaver: every look once, in Settings' order, then the first again.
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        int look = 0;
        for (int i = 0; i < 7; i++) { seen.add(look); look = DreamView.nextLook(look); }
        check(look == 0 && seen.size() == 7, "↑ goes through the seven looks and comes round");
        check(DreamView.nextLook(99) == 0, "an unknown look starts at the first");
        System.out.println("AmbientTest: " + checks + " checks passed");
    }
}
