package io.freemytv;

/** Host-side contract for the SettingsActivity wallpaper picker state and its draw cache. */
public final class WallpaperPickerTest {
    private static int checks;

    public static void main(String[] args) {
        FakeCatalogue catalogue = new FakeCatalogue();
        FakeLoader loader = new FakeLoader();
        final String[] saved = {""};
        WallpaperPicker picker = new WallpaperPicker(catalogue, loader, id -> saved[0] = id, image -> loader.released++);

        picker.open("horizon:auto");
        equal(WallpaperPicker.Preview.HORIZON, picker.draw().preview, "Horizon stays a normal preview");
        equal("", picker.draw().status, "Horizon does not claim an unavailable fallback");
        equal(WallpaperPicker.Action.OPEN_OPTIONS, picker.ok(), "category OK opens options");
        equal("", saved[0], "category OK does not persist");
        picker.move(1);
        equal(WallpaperPicker.Action.PERSIST, picker.ok(), "option OK persists");
        equal("horizon:light", picker.selected(), "option selection is retained");
        equal("horizon:light", saved[0], "only option OK persists the selected option");
        equal(WallpaperPicker.Action.CLOSE, picker.back(), "options back returns to wallpaper row");
        equal("horizon:light", picker.selected(), "back retains the unmodified selection");

        picker.open("studio:teal");
        equal(WallpaperPicker.Preview.HORIZON, picker.draw().preview, "Studio stays a normal color preview");
        equal("", picker.draw().status, "Studio does not claim an unavailable fallback");

        picker.open("aerial:yosemite");
        picker.ok();
        equal(WallpaperPicker.Preview.LOADING, picker.draw().preview, "aerial begins loading");
        equal("Downloading…", picker.draw().status, "aerial loading status");
        loader.ready("preview");
        equal(WallpaperPicker.Preview.READY, picker.draw().preview, "aerial ready state");
        equal("Aerial preview ready", picker.draw().status, "aerial ready status");
        loader.error();
        equal(WallpaperPicker.Preview.ERROR, picker.draw().preview, "aerial error state");
        equal("Unavailable — showing Frosted Horizon", picker.draw().status, "aerial error states its fallback");

        // Clock Scenes and Bing show their own picture; the line under it stays theirs.
        final WallpaperPicker.Callback[] still = {null};
        final int[] stillReleased = {0};
        WallpaperPicker stills = new WallpaperPicker(catalogue, new WallpaperPicker.Loader() {
            public void load(Wallpaper.Aerial aerial, WallpaperPicker.Callback callback) {}
            public boolean still(String id, WallpaperPicker.Callback callback) { still[0] = callback; return true; }
        }, id -> {}, image -> stillReleased[0]++);
        stills.open("live:clock");
        WallpaperPicker.Callback clock = still[0];
        equal("A clock over a scene that follows the time of day", stills.draw().status, "Clock Scenes keeps its line");
        clock.ready("scene");
        equal(WallpaperPicker.Preview.READY, stills.draw().preview, "Clock Scenes shows its scene");
        same("scene", stills.draw().image, "the scene is the preview's picture");
        equal("A clock over a scene that follows the time of day", stills.draw().status, "the line stays with the picture");
        stills.open("live:bing");
        equal(1, stillReleased[0], "the scene goes when another wallpaper is chosen");
        clock.ready("late");
        equal(2, stillReleased[0], "a late picture for the old choice is let go");
        equal(WallpaperPicker.Preview.HORIZON, stills.draw().preview, "a late picture isn't shown");
        stills.close();

        picker.open("live:aerial");
        picker.ok();
        equal(WallpaperPicker.Preview.LIVE_LOADING, picker.draw().preview, "live begins loading");
        equal("Downloading…", picker.draw().status, "live loading status");
        loader.ready("live preview");
        equal(WallpaperPicker.Preview.LIVE_READY, picker.draw().preview, "live ready state");
        equal("Live Aerial preview ready", picker.draw().status, "live ready status");
        loader.error();
        equal(WallpaperPicker.Preview.LIVE_FALLBACK, picker.draw().preview, "live error uses distinct Horizon fallback");
        equal("Unavailable — showing Frosted Horizon", picker.draw().status, "live error states its fallback");
        equal(0xffb8c7d6, picker.draw().color, "live fallback retains Horizon palette");

        picker.open("aerial:yosemite");
        picker.ok();
        Object closedImage = new Object();
        WallpaperPicker.Callback beforeClose = loader.last();
        int released = loader.released;
        picker.close();
        no(beforeClose.current(), "close publishes cancellation to queued preview callbacks");
        loader.ready(beforeClose, closedImage);
        same(null, picker.draw().image, "closed picker ignores a late preview");
        equal(released + 1, loader.released, "closed picker relinquishes late preview");

        picker.open("aerial:yosemite");
        picker.ok();
        WallpaperPicker.Callback stale = loader.last();
        picker.move(1);
        WallpaperPicker.Callback current = loader.last();
        loader.ready(stale, new Object());
        same(null, picker.draw().image, "rapid selection ignores stale preview");
        loader.ready(current, "current");
        equal("current", picker.draw().image, "latest preview wins");

        int categories = catalogue.categories, options = catalogue.options, colors = catalogue.colors, aerials = catalogue.aerials;
        WallpaperPicker.DrawData first = picker.draw();
        WallpaperPicker.DrawData second = picker.draw();
        same(first, second, "draw data is cached");
        equal(categories, catalogue.categories, "draw does not call categories getter");
        equal(options, catalogue.options, "draw does not call options getter");
        equal(colors, catalogue.colors, "draw does not call color getter");
        equal(aerials, catalogue.aerials, "draw does not call aerial getter");

        WallpaperPicker production = new WallpaperPicker((aerial, callback) -> {}, id -> {}, image -> {});
        production.open("studio:teal");
        equal(0xff1b3b3a, production.draw().color, "production picker uses the exact Studio color");
        production.open("horizon:light");
        equal(0xffb8c7d6, production.draw().color, "production picker uses the Horizon palette");
        System.out.println("WallpaperPickerTest: " + checks + " checks passed");
    }

    private static final class FakeCatalogue implements WallpaperPicker.Catalogue {
        int categories, options, colors, aerials;
        public String[] categories() { categories++; return new String[]{"horizon", "aerial", "studio", "live"}; }
        public String[] options(String category) { options++; return "horizon".equals(category) ? new String[]{"horizon:auto", "horizon:light"}
                : "aerial".equals(category) ? new String[]{"aerial:yosemite", "aerial:iceland"} : "live".equals(category) ? new String[]{"live:aerial", "live:clock", "live:bing"} : new String[]{"studio:teal"}; }
        public int color(String id) { colors++; return "studio:teal".equals(id) ? 0xff1b3b3a : 0xffb8c7d6; }
        public Wallpaper.Aerial aerial(String id) { aerials++; return id.startsWith("aerial:") ? Wallpaper.find(id) : null; }
        public Wallpaper.Aerial live() { aerials++; return Wallpaper.find("aerial:yosemite"); }
    }

    private static final class FakeLoader implements WallpaperPicker.Loader {
        final WallpaperPicker.Callback[] callbacks = new WallpaperPicker.Callback[16];
        int count, released;
        public void load(Wallpaper.Aerial aerial, WallpaperPicker.Callback callback) { callbacks[count++] = callback; }
        WallpaperPicker.Callback last() { return callbacks[count - 1]; }
        void ready(Object image) { last().ready(image); }
        void ready(WallpaperPicker.Callback callback, Object image) { callback.ready(image); }
        void error() { last().error(); }
    }
    private static void equal(Object want, Object got, String message) { checks++; if (!want.equals(got)) throw new AssertionError(message + ": wanted " + want + ", got " + got); }
    private static void equal(int want, int got, String message) { checks++; if (want != got) throw new AssertionError(message + ": wanted " + want + ", got " + got); }
    private static void same(Object want, Object got, String message) { checks++; if (want != got) throw new AssertionError(message); }
    private static void no(boolean value, String message) { checks++; if (value) throw new AssertionError(message); }
}
