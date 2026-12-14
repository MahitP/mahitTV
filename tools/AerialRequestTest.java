package dev.mahit.tv;

/** Delayed cache/video callbacks may only affect the current background request. */
public final class AerialRequestTest {
    public static void main(String[] args) {
        AerialRequest state = new AerialRequest();
        long live = state.show(Wallpaper.liveAerial(0, Wallpaper.DAY).video);
        no(state.videoVisible(), "new live request keeps opaque Horizon until cache validation");
        yes(state.matches(live, Wallpaper.liveAerial(0, Wallpaper.DAY).video), "current live callback accepted");
        yes(state.videoReady(live, Wallpaper.liveAerial(0, Wallpaper.DAY).video), "validated live enables video-visible canvas state");
        yes(state.videoVisible(), "valid live exposes the video behind HomeView");
        state.hide();
        no(state.videoVisible(), "hide/failure restores opaque canvas state");
        no(state.matches(live, Wallpaper.liveAerial(0, Wallpaper.DAY).video), "late completion after hide is discarded");
        long next = state.show(Wallpaper.liveAerial(1, Wallpaper.DAY).video);
        no(state.matches(live, Wallpaper.liveAerial(0, Wallpaper.DAY).video), "media precedence invalidates previous live request");
        yes(state.matches(next, Wallpaper.liveAerial(1, Wallpaper.DAY).video), "new request remains current");
        state.hide();
        no(state.matches(next, Wallpaper.liveAerial(1, Wallpaper.DAY).video), "pause/hidden request cannot autoplay");
        String still = Wallpaper.aerials()[0].preview;
        long stillToken = state.show(still);
        yes(state.matches(stillToken, still), "current still decode is accepted");
        state.hide();
        no(state.matches(stillToken, still), "still decode failure/precedence returns to Horizon");
        // The Loop look: the night's video is the aurora's whatever the day; each part has one; midday has no grade.
        for (long d = 0; d < 7; d++) yes("aerial:north-america-aurora".equals(Wallpaper.liveAerial(d, Wallpaper.NIGHT).id), "night: the aurora");
        for (int part = 0; part < 4; part++) yes(Wallpaper.liveAerial(5, part) != null, "every part has a video");
        no("aerial:north-america-aurora".equals(Wallpaper.liveAerial(2, Wallpaper.EVENING).id), "no aurora at dusk");
        yes(Wallpaper.grade(Wallpaper.DAY) == null && Wallpaper.grade(Wallpaper.NIGHT).length == 20, "grades");
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.set(2026, 0, 1, 21, 0);
        yes(Wallpaper.partOfDay(c.getTimeInMillis()) == Wallpaper.NIGHT, "9 pm is night");
        c.set(2026, 0, 1, 7, 30);
        yes(Wallpaper.partOfDay(c.getTimeInMillis()) == Wallpaper.MORNING, "7:30 is morning");
        c.set(2026, 0, 1, 17, 0);
        yes(Wallpaper.partOfDay(c.getTimeInMillis()) == Wallpaper.EVENING, "5 pm is evening");
        System.out.println("AerialRequestTest: passed");
    }
    private static void yes(boolean v, String m) { if (!v) throw new AssertionError(m); }
    private static void no(boolean v, String m) { yes(!v, m); }
}
