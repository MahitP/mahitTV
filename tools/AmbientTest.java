package io.freemytv;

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
        System.out.println("AmbientTest: " + checks + " checks passed");
    }
}
