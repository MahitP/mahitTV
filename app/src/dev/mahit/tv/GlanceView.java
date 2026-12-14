package dev.mahit.tv;

import android.content.Context;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.tv.TvContract;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.style.ForegroundColorSpan;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The widgets on the TV tab (couch-tv's): couch-tv's glass tiles in two columns framing the clock, a greeting, the
 * forecast, the quote of the day and the month by default, and world clocks, the word of the day, the bin night, a
 * countdown, the moon and more in Settings > Widgets. Each column shows two tiles where they fit; with more, its tiles
 * take turns every 12 seconds (the columns 6 s apart, couch-tv's Smart stack). Text is laid out once a minute; drawing
 * allocates nothing.
 */
final class GlanceView extends View {
    private static final float CARD_W = 440, TOP = 196, SIDE = Ui.SAFE_X, PAD = 28, RADIUS = Ui.PANEL_R, MOON = 30, GAP = 20;
    private static final float BOTTOM = 754;   // above the Dock (HomeView.TV_DOCK_TOP 782)
    private static final long ROTATE_MS = 6_000, FADE_MS = 500;
    private static final int TRASH = 0xFF8E8E93, RECYCLE = 0xFF0A84FF;
    private static final int[] AQI_COLORS = {0xFF30D158, 0xFFFFD60A, 0xFFFF9F0A, 0xFFFF453A, 0xFFBF5AF2, 0xFFA2384A};

    private static final class Row {
        StaticLayout text;
        String right;
        TextPaint rightPaint;
        float top;   // from the card's top, in px
    }

    private static final int K_TEXT = 0, K_HOURLY = 1, K_WEEK = 2, K_ANALOG = 3, K_PICTURE = 4;
    private static final int PICTURE_H = 264;   // the Photo Frame and Up Next tiles: near 16:9 at a column's width

    private static final class Card {
        final List<Row> rows = new ArrayList<>();
        float height, w, reserve;   // reserve: room kept on the right of the text for `icon`
        boolean half;               // a small square tile: two share a row
        Path moon;   // the lit part, around (0, 0)
        Bitmap icon;                // top right (the weather's symbol)
        int kind = K_TEXT;
        float extraTop, extra;      // the drawn part under the text (hours, days, the clock face)
        String[] labels, temps, lows;
        Bitmap[] icons;
        float[] lo, hi;             // the 7-day bars: where each day's low and high sit, 0–1
        Shader sheen, bar;
        Shader art, scrim;          // a picture filling the tile, and the shade under its text
        float progress = -1;        // Up Next's progress bar, 0–1
        int hour, minute;
    }

    /** A column's rows of tiles, in pages of one or two rows that fit between the top and the Dock. */
    private static final class Column {
        List<Card[]> cards = new ArrayList<>();
        final List<int[]> pages = new ArrayList<>();   // {first row, count}
        int page, from = -1;
        long fadeAt;

        void set(List<Card[]> c, float max, float gap) {
            int before = pages.size();
            cards = c;
            pages.clear();
            for (int i = 0; i < c.size(); ) {
                int n = i + 1 < c.size() && c.get(i)[0].height + gap + c.get(i + 1)[0].height <= max ? 2 : 1;
                pages.add(new int[] {i, n});
                i += n;
            }
            if (pages.size() != before || page >= pages.size()) {
                page = 0;
                from = -1;
            }
        }
    }

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG),
            moonDark = new Paint(Paint.ANTI_ALIAS_FLAG), moonLit = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Runnable rotate = this::next;
    private final Column[] columns = {new Column(), new Column()};
    private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG), bitmaps = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG),
            track = new Paint(Paint.ANTI_ALIAS_FLAG), bar = new Paint(Paint.ANTI_ALIAS_FLAG), face = new Paint(Paint.ANTI_ALIAS_FLAG),
            tick = new Paint(Paint.ANTI_ALIAS_FLAG), hand = new Paint(Paint.ANTI_ALIAS_FLAG), pin = new Paint(Paint.ANTI_ALIAS_FLAG);
    private TextPaint hourLabel, hourTemp, dayName, dayLow, dayHigh;
    private final Paint artPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG), progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    // Photo Frame and Up Next load off the UI thread, then lay the cards out again.
    private static final ExecutorService LOADER = Executors.newSingleThreadExecutor();
    private Bitmap photo, upArt;
    /** Your cards (tools/card.py): read again when cards.json changes; their pictures decoded off the UI thread. */
    private long customAt = -1;
    private boolean customLoading;
    private List<Glance.Custom> customs = new ArrayList<>();
    private final java.util.Map<String, Bitmap> customArt = new java.util.HashMap<>();
    private java.io.File photoFile;
    private WatchNext.Item upNext;
    private String upArtTitle;   // whose picture upArt is: TMDB is asked once per title
    private long upAt;
    private boolean photoLoading, upLoading, grantAsked;
    private List<Reminders.Item> reminders = new ArrayList<>();
    private long remindersAt = -1;
    private int turn;
    private long builtAt;
    private boolean running;
    private float scale;

    GlanceView(Context c) {
        super(c);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        stroke.setStyle(Paint.Style.STROKE);
        moonDark.setColor(0x33FFFFFF);
        moonLit.setColor(0xFFF2EBDD);
        fill.setColor(0x61111113);     // the toast's smoke glass, see-through: rgba(17, 17, 19, 0.38)
        stroke.setColor(0x24FFFFFF);   // its rim: 1.5 px at 0.14
        track.setColor(0x2EFFFFFF);
        bar.setStrokeCap(Paint.Cap.ROUND);
        track.setStrokeCap(Paint.Cap.ROUND);
        face.setColor(0x17FFFFFF);
        tick.setStrokeCap(Paint.Cap.ROUND);
        hand.setColor(0xFFFFFFFF);
        hand.setStrokeCap(Paint.Cap.ROUND);
        hand.setShadowLayer(4, 0, 1, 0x59000000);
        pin.setColor(0xFFFF9F0A);   // the second hand's orange, as Apple's clock face
        progressPaint.setColor(0xFFFFFFFF);
        progressPaint.setStrokeCap(Paint.Cap.ROUND);
    }

    boolean showing() {
        return !columns[0].cards.isEmpty();
    }

    void setRunning(boolean on) {
        running = on;
        schedule();
        observeWatch(on && Prefs.widgets() && Prefs.glanceUpNext() && WatchNext.allowed(getContext()));
        if (!on) removeCallbacks(watchSoon);
    }

    // Apps write Watch Next as they go to the background, often a second after Home (upstream #579): while the home
    // screen shows, a change there reads Up Next again, once per burst, instead of waiting out the 5 minutes.
    private final Runnable watchSoon = this::refresh;
    private final ContentObserver watchObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override public void onChange(boolean selfChange) {
            if (!running) return;
            removeCallbacks(watchSoon);
            postDelayed(watchSoon, 1000);
        }
    };
    private boolean watchObserved;

    private void observeWatch(boolean on) {
        if (on == watchObserved) return;
        try {
            if (on) getContext().getContentResolver().registerContentObserver(TvContract.WatchNextPrograms.CONTENT_URI, true, watchObserver);
            else getContext().getContentResolver().unregisterContentObserver(watchObserver);
            watchObserved = on;
        } catch (RuntimeException e) {   // Up Next still reads the list every 5 minutes, as before
            AppLog.w("up next observer: " + e.getMessage());
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        if (builtAt != 0) update(builtAt);
    }

    /** Lays the cards out again from the settings; once a minute, on resume and when a setting changes. */
    void update(long now) {
        builtAt = now;
        float s = getWidth() / 1920f;
        if (s <= 0) return;   // laid out once the view has a size
        scale = s;
        if (!Prefs.widgets()) {   // hidden as a whole (Show Widgets): nothing built, loaded or granted
            columns[0].set(new ArrayList<>(), 0, 0);
            columns[1].set(new ArrayList<>(), 0, 0);
            schedule();
            invalidate();
            return;
        }
        List<Card> l = new ArrayList<>();
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(now);
        int y = cal.get(Calendar.YEAR), m = cal.get(Calendar.MONTH) + 1, d = cal.get(Calendar.DAY_OF_MONTH);
        long today = Glance.epochDay(y, m, d);

        if (Prefs.glanceGreeting()) {
            ProfileManager.Profile p = ProfileManager.current(getContext());
            String name = p == null || p.name == null ? "" : p.name.trim();
            boolean anon = name.isEmpty();
            String text;
            switch (Glance.partOfDay(cal.get(Calendar.HOUR_OF_DAY))) {
                case 0: text = anon ? Ui.tr("Good morning") : Ui.trf("Good morning, {name}", "name", name); break;
                case 1: text = anon ? Ui.tr("Good afternoon") : Ui.trf("Good afternoon, {name}", "name", name); break;
                default: text = anon ? Ui.tr("Good evening") : Ui.trf("Good evening, {name}", "name", name);
            }
            row(card(l, null), text, 38, bold(), 0xFFFFFFFF, 0);
        }

        HomeData data = HomeData.get(getContext());
        HomeData.Weather wx = data.weather;
        hourLabel = paint(19, semibold(), 0xB3FFFFFF);
        hourLabel.setTextAlign(Paint.Align.CENTER);
        hourTemp = paint(28, semibold(), 0xFFFFFFFF);
        hourTemp.setTextAlign(Paint.Align.CENTER);
        dayName = paint(25, semibold(), 0xFFFFFFFF);
        dayLow = paint(25, medium(), 0x8CFFFFFF);
        dayLow.setTextAlign(Paint.Align.RIGHT);
        dayHigh = paint(25, semibold(), 0xFFFFFFFF);
        dayHigh.setTextAlign(Paint.Align.RIGHT);
        // Weather (Apple's widget): the city, the temperature large, its symbol, the sky and today's high and low.
        if (Prefs.glanceForecast() && wx.code >= 0) {
            String city = Prefs.city();
            Card c = new Card();
            c.w = CARD_W * s;
            c.reserve = 100 * s;
            c.icon = WeatherIcons.get(getContext(), wx.code, wx.isDay, Math.round(92 * s));
            l.add(c);
            row(c, city.isEmpty() ? Ui.tr("Weather") : city, 24, semibold(), 0xFFFFFFFF, 0, 1);
            row(c, HomeData.degrees(wx.temp), 80, regular(), 0xFFFFFFFF, -4);
            row(c, HomeData.condition(wx.code, wx.isDay), 26, semibold(), 0xFFFFFFFF, -2);
            row(c, Ui.trf("H:{max}", "max", HomeData.degrees(wx.max)) + "  " + Ui.trf("L:{min}", "min", HomeData.degrees(wx.min)),
                    24, medium(), 0xB3FFFFFF, 2);
        }
        // Date and Analog Clock: small square tiles, side by side.
        if (Prefs.glanceDate()) {
            Card c = half(l);
            row(c, new SimpleDateFormat("EEEE", Ui.locale()).format(cal.getTime()), 23, semibold(), 0xFFFF453A, 0, 1);
            row(c, String.format(Ui.locale(), "%d", d), 104, regular(), 0xFFFFFFFF, -6, 1);
            row(c, new SimpleDateFormat("LLLL", Ui.locale()).format(cal.getTime()), 23, medium(), 0xB3FFFFFF, -6, 1);
        }
        if (Prefs.glanceAnalog()) {
            Card c = half(l);
            c.kind = K_ANALOG;
            c.hour = cal.get(Calendar.HOUR);
            c.minute = cal.get(Calendar.MINUTE);
            c.extra = c.w - PAD * 2 * s;
        }
        // Hourly: now and the next five hours.
        if (Prefs.glanceHourly() && wx.code >= 0 && !wx.hours.isEmpty()) {
            Card c = card(l, Ui.tr("Hourly Forecast"));
            int n = Math.min(6, wx.hours.size() + 1), icon = Math.round(46 * s);
            c.kind = K_HOURLY;
            c.labels = new String[n];
            c.temps = new String[n];
            c.icons = new Bitmap[n];
            for (int i = 0; i < n; i++) {
                c.labels[i] = i == 0 ? Ui.tr("Now") : Ui.hour(wx.hours.get(i - 1));
                c.temps[i] = HomeData.degrees(i == 0 ? wx.temp : wx.hourTemp.get(i - 1));
                c.icons[i] = i == 0 ? WeatherIcons.get(getContext(), wx.code, wx.isDay, icon) : WeatherIcons.get(getContext(), wx.hourCode.get(i - 1), wx.hourDay.get(i - 1), icon);
            }
            c.extra = 126 * s;
        }
        // 7-Day: each day's low and high on one scale, as Apple's Weather.
        if (Prefs.glanceWeek() && !wx.week.isEmpty()) {
            Card c = card(l, Ui.tr("7-Day Forecast"));
            int n = Math.min(7, wx.week.size()), icon = Math.round(34 * s);
            double lowest = Double.MAX_VALUE, highest = -Double.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                lowest = Math.min(lowest, wx.weekMin.get(i));
                highest = Math.max(highest, wx.weekMax.get(i));
            }
            double span = Math.max(1, highest - lowest);
            SimpleDateFormat day = new SimpleDateFormat(Ui.tr("format|EEE"), Ui.locale());
            c.kind = K_WEEK;
            c.labels = new String[n];
            c.lows = new String[n];
            c.temps = new String[n];
            c.icons = new Bitmap[n];
            c.lo = new float[n];
            c.hi = new float[n];
            for (int i = 0; i < n; i++) {
                c.labels[i] = i == 0 ? Ui.tr("Today") : day.format(wx.week.get(i));
                c.lows[i] = HomeData.degrees(wx.weekMin.get(i));
                c.temps[i] = HomeData.degrees(wx.weekMax.get(i));
                c.icons[i] = WeatherIcons.get(getContext(), wx.weekCode.get(i), true, icon);
                c.lo[i] = (float) ((wx.weekMin.get(i) - lowest) / span);
                c.hi[i] = (float) ((wx.weekMax.get(i) - lowest) / span);
            }
            c.bar = new LinearGradient(PAD * s + WEEK_BAR_A * s, 0, PAD * s + WEEK_BAR_B * s, 0,
                    new int[] {0xFF64D2FF, 0xFF30D158, 0xFFFFD60A, 0xFFFF9F0A}, null, Shader.TileMode.CLAMP);
            c.extra = n * 42 * s;
        }
        if (Prefs.glanceRain() && wx.code >= 0) {
            int soon = Glance.rainSoon(wx.hour24Rain, 12, 50);
            Card c = card(l, Ui.tr("Rain Soon"));
            if (Glance.raining(wx.code)) {
                row(c, Ui.tr("Raining now"), 40, bold(), 0xFFFFFFFF, 2);
            } else if (soon >= 0) {
                row(c, Ui.trf("Around {time}", "time", Ui.time(wx.hours24.get(soon))), 40, bold(), 0xFFFFFFFF, 2);
                row(c, Ui.trf("{n}% chance of rain", "n", wx.hour24Rain.get(soon)), 26, regular(), 0xB3FFFFFF, 6);
            } else {
                row(c, Ui.tr("No rain soon"), 40, bold(), 0xFFFFFFFF, 2);
                row(c, Ui.tr("In the next 12 hours"), 26, regular(), 0xB3FFFFFF, 6);
            }
        }
        long[] sun = Prefs.glanceSun() ? Glance.nextSun(now, wx.sunrises, wx.sunsets) : null;
        if (sun != null) {
            Card c = card(l, Ui.tr("Sunrise & Sunset"));
            row(c, sun[1] == 1 ? Ui.trf("Sunrise {time}", "time", Ui.time(sun[0])) : Ui.trf("Sunset {time}", "time", Ui.time(sun[0])),
                    36, bold(), 0xFFFFFFFF, 2);
            if (!wx.sunrises.isEmpty() && !wx.sunsets.isEmpty()) {
                long light = (wx.sunsets.get(0) - wx.sunrises.get(0)) / 60_000L;
                row(c, Ui.trf("{h} h {m} min of daylight", "h", light / 60, "m", light % 60), 26, regular(), 0xB3FFFFFF, 6);
            }
        }
        long[] shabbat = Prefs.glanceShabbat() ? Glance.shabbat(now, wx.sunWeekday, wx.sunsets) : null;
        if (shabbat != null) {
            Card c = card(l, Ui.tr("Shabbat"));
            if (now >= shabbat[0]) {
                row(c, Ui.tr("Shabbat Shalom"), 40, bold(), 0xFFFFFFFF, 2);
            } else {
                row(c, Ui.time(shabbat[0]), 40, bold(), 0xFFFFFFFF, 2);
                row(c, Ui.trf("Candle lighting, {day}", "day", HomeData.weekdayName(shabbat[0])), 26, regular(), 0xB3FFFFFF, 6);
            }
            row(c, Ui.trf("Havdalah {time}", "time", Ui.time(shabbat[1])), 26, regular(), 0xB3FFFFFF, 4);
        }
        if (Prefs.glanceUv() && !Double.isNaN(wx.uv)) {
            Card c = card(l, Ui.tr("UV Index"));
            row(c, Math.round(wx.uv) + " · " + uvName(Glance.uvLevel(wx.uv)), 40, bold(), 0xFFFFFFFF, 2);
            if (!Double.isNaN(wx.uvMax)) {
                row(c, Ui.trf("Today’s highest: {n}", "n", Math.round(wx.uvMax)), 26, regular(), 0xB3FFFFFF, 6);
            }
        }
        if (Prefs.glanceAir() && data.aqi >= 0) {
            int level = Glance.aqiLevel(data.aqi);
            SpannableStringBuilder b = new SpannableStringBuilder();
            dot(b, AQI_COLORS[level], Integer.toString(data.aqi));
            Card c = card(l, Ui.tr("Air Quality"));
            row(c, b, 40, bold(), 0xFFFFFFFF, 2);
            row(c, aqiName(level), 26, regular(), 0xB3FFFFFF, 6);
        }

        List<String> zones = new ArrayList<>();
        for (int i = 1; i <= 3; i++) {
            String z = Prefs.glanceClock(i);
            if (cityOf(z) >= 0 && !zones.contains(z)) zones.add(z);
        }
        if (!zones.isEmpty()) {
            Card c = card(l, Ui.tr("World Clocks"));
            for (String z : zones) {
                Row r = row(c, cityName(cityOf(z)), 30, regular(), 0xFFFFFFFF, 8);
                r.right = clock(now, TimeZone.getTimeZone(z));
                r.rightPaint = paint(30, semibold(), 0xFFFFFFFF);
                r.rightPaint.setTextAlign(Paint.Align.RIGHT);
            }
        }

        if (Prefs.glanceWord()) {
            String[] w = Glance.WORDS[Glance.ofDay(today, Glance.WORDS.length)];
            Card c = card(l, Ui.tr("Word of the Day"));
            row(c, w[0], 44, bold(), 0xFFFFFFFF, 2);
            row(c, w[1] + " · " + w[2], 25, regular(), 0xB3FFFFFF, 6);   // an English word: its meaning stays English
        }

        if (Prefs.glanceQuote()) {
            String[] q = Glance.QUOTES[Glance.ofDay(today + 11, Glance.QUOTES.length)];
            Card c = card(l, Ui.tr("Quote of the Day"));
            row(c, "“" + q[0] + "”", 29, medium(), 0xFFFFFFFF, 4);
            row(c, "— " + q[1], 23, regular(), 0x99FFFFFF, 10);
        }

        String bins = Prefs.glanceBins();
        int bin = bins.matches("[1-7]") ? Integer.parseInt(bins) : 0;
        if (bin > 0) {
            int days = Glance.binDays(bin, cal.get(Calendar.DAY_OF_WEEK));
            String when;
            if (days == 0) when = Ui.tr("Tonight");
            else if (days == 1) when = Ui.tr("Tomorrow night");
            else {
                Calendar on = (Calendar) cal.clone();
                on.add(Calendar.DAY_OF_MONTH, days);
                when = Ui.trf("{day} night", "day", new SimpleDateFormat("EEEE", Ui.locale()).format(on.getTime()));
            }
            Card c = card(l, Ui.tr("Bin Night"));
            row(c, when, 40, bold(), 0xFFFFFFFF, 2);
            SpannableStringBuilder b = new SpannableStringBuilder();
            dot(b, TRASH, Ui.tr("Trash"));
            if (!Prefs.glanceRecycle() || Glance.recycling(Prefs.glanceRecycleWeek(), today + days)) {
                b.append("    ");
                dot(b, RECYCLE, Ui.tr("Recycling"));
            }
            row(c, b, 26, medium(), 0xD9FFFFFF, 8);
        }

        String which = Prefs.glanceCountdown();
        if (countdownIndex(which) >= 0) {
            int n = Glance.daysUntil(which, y, m, d);
            String name = countdownName(which);
            Card c = card(l, Ui.tr("Countdown"));
            row(c, n == 0 ? name : Ui.plural("plural|one:{n} day|other:{n} days", n), 44, bold(), 0xFFFFFFFF, 2);
            row(c, n == 0 ? Ui.tr("Today") : Ui.trf("until {name}", "name", name), 26, regular(), 0xB3FFFFFF, 6);
        }

        if (Prefs.glanceBattery()) batteries(l);

        List<String> news = data.headlines;
        String[] feed = Glance.choice(Glance.NEWS, Prefs.glanceNews());
        if (feed != null && !news.isEmpty()) {
            Card c = card(l, feed[1]);
            for (int i = 0; i < news.size(); i++) row(c, news.get(i), 26, medium(), 0xFFFFFFFF, i == 0 ? 6 : 12, 3);
        }
        int[] commute = data.commute;
        if (Prefs.glanceCommute() && commute != null) {
            Card c = card(l, data.commuteHome ? Ui.tr("Way Home") : Ui.tr("Commute"));
            row(c, Ui.trf("{n} min", "n", commute[0]), 40, semibold(), 0xFFFFFFFF, 6);
            row(c, commute[1] >= 1 ? Ui.trf("+{n} min of traffic", "n", commute[1]) : Ui.tr("No traffic"), 24, regular(),
                    commute[1] >= 5 ? 0xFFFF9F0A : 0xB3FFFFFF, 2);
        }
        List<Glance.Event> events = data.events;
        if (Prefs.glanceCalendar() && !events.isEmpty()) {
            Card c = card(l, Ui.tr("Calendar"));
            Calendar evDay = Calendar.getInstance();
            int day = evDay.get(Calendar.DAY_OF_YEAR);
            for (int i = 0; i < events.size(); i++) {
                Glance.Event e = events.get(i);
                evDay.setTimeInMillis(e.start);
                boolean tomorrow = e.start > System.currentTimeMillis() && evDay.get(Calendar.DAY_OF_YEAR) != day;
                String when = e.allDay ? Ui.tr("All day") : Ui.time(e.start);
                if (tomorrow) when = Ui.trf("Tomorrow {time}", "time", when);
                row(c, e.title.isEmpty() ? when : e.title, 26, semibold(), 0xFFFFFFFF, i == 0 ? 6 : 12, 2);
                row(c, when, 22, regular(), 0xB3FFFFFF, 2);
            }
        }
        // Photo Frame: one of My Photos, edge to edge.
        if (Prefs.glancePhoto()) {
            loadPhoto(now);
            if (photo != null) {
                Card c = new Card();
                c.w = CARD_W * s;
                c.kind = K_PICTURE;
                c.extra = PICTURE_H * s - PAD * 2 * s;
                c.art = cover(photo, c.w, PICTURE_H * s);
                l.add(c);
            }
        }
        // Up Next: the first of Android TV's Watch Next list that isn't over or stale, its picture behind the title, as couch-tv's.
        if (Prefs.glanceUpNext()) {
            loadUpNext(now);
            WatchNext.Item it = upNext;
            if (it != null && it.title != null) {
                Card c = new Card();
                c.w = CARD_W * s;
                c.kind = K_PICTURE;
                c.art = upArt == null ? null : cover(upArt, c.w, PICTURE_H * s);
                c.progress = it.progress();
                l.add(c);
                row(c, it.app == null ? Ui.tr("Up Next") : Ui.trf("Up Next · {app}", "app", it.app), 21, semibold(), 0xD9FFFFFF, 0, 1);
                row(c, it.title, 32, bold(), 0xFFFFFFFF, 4, 2);
                int left = it.minutesLeft();
                String more = left > 0 ? Ui.trf("{time} left", "time", SleepTimer.duration(left)) : null;
                String line = it.episode == null ? more : more == null ? it.episode : it.episode + " · " + more;
                if (line != null) row(c, line, 22, medium(), 0xD9FFFFFF, 2, 1);
                if (c.progress >= 0) c.extra = 10 * s;
            }
        }
        if (Prefs.glanceCustom()) {
            loadCustom();
            for (Glance.Custom cc : customs) {
                Bitmap art = customArt.get(cc.id);
                if (art != null) {   // the picture behind the text, as Up Next
                    Card c = new Card();
                    c.w = CARD_W * s;
                    c.kind = K_PICTURE;
                    c.art = cover(art, c.w, PICTURE_H * s);
                    l.add(c);
                    row(c, cc.title, 21, semibold(), 0xD9FFFFFF, 0, 1);
                    if (!cc.value.isEmpty()) row(c, cc.value, 32, bold(), 0xFFFFFFFF, 4, 1);
                    if (!cc.subtitle.isEmpty()) row(c, cc.subtitle, 22, medium(), 0xD9FFFFFF, 2, 2);
                } else {
                    Card c = card(l, cc.title);
                    if (!cc.value.isEmpty()) row(c, cc.value, 40, bold(), 0xFFFFFFFF, 2, 1);
                    if (!cc.subtitle.isEmpty()) row(c, cc.subtitle, 26, regular(), 0xB3FFFFFF, 6, 2);
                }
            }
        }
        if (Prefs.glanceReminders()) {
            long changed = Reminders.changed(getContext());   // a small file, read again only when it changed
            if (changed != remindersAt) {
                remindersAt = changed;
                reminders = Reminders.read(getContext());
                reminders.sort((a, b) -> Long.compare(a.due, b.due));
            }
            int shown = 0;
            Card c = null;
            for (Reminders.Item it : reminders) {
                if (it.due < now || shown == 3) continue;
                if (c == null) c = card(l, Ui.tr("Reminders"));
                cal.setTimeInMillis(it.due);
                boolean today2 = cal.get(Calendar.DAY_OF_MONTH) == d;
                row(c, it.text, 26, semibold(), 0xFFFFFFFF, shown++ == 0 ? 6 : 12, 2);
                row(c, today2 ? Ui.time(it.due) : Ui.trf("Tomorrow {time}", "time", Ui.time(it.due)), 22, regular(), 0xFFFF9F0A, 2);
            }
            cal.setTimeInMillis(now);
        }
        String[] league = Glance.choice(Glance.LEAGUES, Prefs.glanceScores());
        List<HomeData.Game> games = data.games;
        if (league != null && !games.isEmpty()) {
            Card c = card(l, league[1]);
            int shown = 0;
            for (HomeData.Game g : HomeData.ordered(games)) {
                if (shown++ == 4) break;
                String score = g.state == 0 ? g.away + "  @  " + g.home : g.away + "  " + g.awayScore + " – " + g.homeScore + "  " + g.home;
                row(c, score, 28, semibold(), 0xFFFFFFFF, shown == 1 ? 6 : 12);
                row(c, g.state == 0 && g.start > 0 ? Ui.time(g.start) : g.detail, 22, regular(), g.state == 1 ? 0xFFFF453A : 0xB3FFFFFF, 2);
            }
        }

        if (Prefs.glanceMonth()) {
            Calendar mc = Calendar.getInstance(Ui.locale());
            mc.setTimeInMillis(now);
            int dom = mc.get(Calendar.DAY_OF_MONTH), first = mc.getFirstDayOfWeek();
            Card c = card(l, new SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(Ui.locale(), "MMMMy"),
                    Ui.locale()).format(now));
            String[] names = new java.text.DateFormatSymbols(Ui.locale()).getShortWeekdays();
            SpannableStringBuilder head = new SpannableStringBuilder();
            for (int i = 0; i < 7; i++) head.append(i == 0 ? "" : "\t").append(names[(first - 1 + i) % 7 + 1].replace(".", ""));
            row(c, columns(head), 17, semibold(), 0x8CFFFFFF, 4);
            mc.set(Calendar.DAY_OF_MONTH, 1);
            int lead = (mc.get(Calendar.DAY_OF_WEEK) - first + 7) % 7, days = mc.getActualMaximum(Calendar.DAY_OF_MONTH);
            SpannableStringBuilder b = new SpannableStringBuilder();
            for (int cell = 0; cell < lead + days; cell++) {
                if (cell > 0) b.append(cell % 7 == 0 ? "\n" : "\t");
                if (cell < lead) continue;
                int day = cell - lead + 1, at = b.length();
                b.append(String.format(Ui.locale(), "%d", day));
                if (day == dom) {
                    b.setSpan(new ForegroundColorSpan(RECYCLE), at, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    b.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), at, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            row(c, columns(b), 22, regular(), 0xFFFFFFFF, 2);
        }

        if (Prefs.glanceMoon()) {
            double age = Glance.moonAge(now);
            int phase = Glance.moonPhase(age), toFull = Glance.daysToFull(age);
            Card c = card(l, Ui.tr("Moon"));
            row(c, moonName(phase), 34, bold(), 0xFFFFFFFF, 2);
            String when = phase == 4 || toFull == 0 ? Ui.tr("Full moon tonight") : toFull == 1 ? Ui.tr("Full moon tomorrow")
                    : Ui.plural("plural|one:Full moon in {n} day|other:Full moon in {n} days", toFull);
            row(c, when, 25, regular(), 0xB3FFFFFF, 6);
            c.moon = moonPath(age / Glance.SYNODIC, MOON * s);
        }

        for (Card c : l) {
            float h = PAD * s;
            for (Row r : c.rows) {
                h += r.top;
                r.top = h;
                h += r.text.getHeight();
            }
            c.extraTop = h + (c.rows.isEmpty() ? 0 : 6 * s);
            if (c.extra > 0) h = c.extraTop + c.extra;
            c.height = Math.max(h + PAD * s, c.moon != null ? (PAD * 2 + MOON * 2 + 30) * s : 0);
            if (c.half) c.height = Math.max(c.height, c.w);   // square at least
            if (c.kind == K_PICTURE && c.height < PICTURE_H * s) {
                float down = PICTURE_H * s - c.height;   // the text sits at the bottom, over the picture
                if (!c.rows.isEmpty()) for (Row r : c.rows) r.top += down;
                c.extraTop += down;
                c.height = PICTURE_H * s;
            }
            if (c.kind == K_PICTURE && !c.rows.isEmpty()) {
                c.scrim = new LinearGradient(0, 0, 0, c.height, new int[] {0x00000000, 0x8C000000, 0xE6000000},
                        new float[] {0.2f, 0.6f, 1}, Shader.TileMode.CLAMP);
            }
        }
        // Rows: one tile, or two small ones side by side (as tall as each other); rows alternate left and right.
        List<Card[]> rows = new ArrayList<>();
        for (int i = 0; i < l.size(); i++) {
            Card c = l.get(i);
            if (c.half && i + 1 < l.size() && l.get(i + 1).half) {
                Card e = l.get(++i);
                c.height = e.height = Math.max(c.height, e.height);
                rows.add(new Card[] {c, e});
            } else {
                rows.add(new Card[] {c});
            }
        }
        for (Card c : l) {
            c.sheen = new LinearGradient(0, 0, 0, c.height, new int[] {0x1FFFFFFF, 0x00FFFFFF}, new float[] {0, 0.55f},
                    Shader.TileMode.CLAMP);
        }
        List<Card[]> left = new ArrayList<>(), right = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) (i % 2 == 0 ? left : right).add(rows.get(i));
        columns[0].set(left, (BOTTOM - TOP) * s, GAP * s);
        columns[1].set(right, (BOTTOM - TOP) * s, GAP * s);
        schedule();
        invalidate();
    }

    /** The month card's seven columns: a tab stop every seventh of the card (one span is one stop, not a repeat). */
    private SpannableStringBuilder columns(SpannableStringBuilder b) {
        float w = (CARD_W - PAD * 2) * scale / 7;
        for (int i = 1; i < 7; i++) {
            b.setSpan(new android.text.style.TabStopSpan.Standard(Math.round(w * i)), 0, b.length(), Spanned.SPAN_INCLUSIVE_INCLUSIVE);
        }
        return b;
    }

    private Card card(List<Card> l, String title) {
        Card c = new Card();
        c.w = CARD_W * scale;
        l.add(c);
        if (title != null) row(c, title, 22, semibold(), 0x8CFFFFFF, 0);
        return c;
    }

    private Row row(Card c, CharSequence text, float size, Typeface face, int color, float gap) {
        return row(c, text, size, face, color, gap, 6);
    }

    /** A small square tile, half a column wide. */
    private Card half(List<Card> l) {
        Card c = new Card();
        c.w = (CARD_W - GAP) / 2 * scale;
        c.half = true;
        l.add(c);
        return c;
    }

    private Row row(Card c, CharSequence text, float size, Typeface face, int color, float gap, int lines) {
        Row r = new Row();
        float w = Math.max(1, c.w - PAD * 2 * scale - c.reserve);
        r.text = StaticLayout.Builder.obtain(text, 0, text.length(), paint(size, face, color), (int) w)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setMaxLines(lines).setEllipsize(android.text.TextUtils.TruncateAt.END)
                .setIncludePad(false).build();
        r.top = gap * scale;
        c.rows.add(r);
        return r;
    }

    private TextPaint paint(float size, Typeface face, int color) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setTextSize(size * scale);
        p.setTypeface(face);
        p.setColor(color);
        return p;
    }

    /**
     * Batteries: the connected Bluetooth devices that report a level (a remote, a controller, headphones), lowest
     * first. getBatteryLevel and isConnected are hidden APIs, read by reflection: a TV that refuses them shows no card.
     */
    private void batteries(List<Card> l) {
        List<String> names = new ArrayList<>();
        List<Integer> levels = new ArrayList<>();
        readBatteries(getContext(), names, levels);
        if (levels.isEmpty()) return;
        Card c = card(l, Ui.tr("Batteries"));
        int[] all = new int[levels.size()];
        for (int i = 0; i < all.length; i++) all[i] = levels.get(i);
        int[] shown = Glance.lowestFirst(all, 3);
        boolean[] used = new boolean[all.length];
        for (int level : shown) {
            int i = 0;
            while (used[i] || all[i] != level) i++;
            used[i] = true;
            SpannableStringBuilder b = new SpannableStringBuilder();
            dot(b, level <= 20 ? 0xFFFF453A : 0xFF30D158, level + "%  ");
            b.append(names.get(i));
            row(c, b, 28, regular(), 0xFFFFFFFF, 6);
        }
    }

    /** The connected Bluetooth devices' names and levels (also the home screen's low-battery note); none without the permission. */
    static void readBatteries(android.content.Context c, List<String> names, List<Integer> levels) {
        android.bluetooth.BluetoothAdapter bt = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
        if (bt == null || android.os.Build.VERSION.SDK_INT >= 31 && c.checkSelfPermission(
                android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        try {
            java.lang.reflect.Method connected = android.bluetooth.BluetoothDevice.class.getMethod("isConnected");
            java.lang.reflect.Method battery = android.bluetooth.BluetoothDevice.class.getMethod("getBatteryLevel");
            for (android.bluetooth.BluetoothDevice d : bt.getBondedDevices()) {
                if (!(Boolean) connected.invoke(d)) continue;
                int level = (Integer) battery.invoke(d);
                if (level < 0 || level > 100) continue;
                String name = d.getName();
                names.add(name == null || name.trim().isEmpty() ? d.getAddress() : name.trim());
                levels.add(level);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            names.clear();
            levels.clear();
        }
    }

    private static void dot(SpannableStringBuilder b, int color, String label) {
        int at = b.length();
        b.append("● ");
        b.setSpan(new ForegroundColorSpan(color), at, at + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.append(label);
    }

    private static Typeface bold() { return Ui.displayBold != null ? Ui.displayBold : Typeface.DEFAULT_BOLD; }
    private static Typeface semibold() { return Ui.semibold != null ? Ui.semibold : Typeface.DEFAULT_BOLD; }
    private static Typeface medium() { return Ui.medium != null ? Ui.medium : Typeface.DEFAULT; }
    private static Typeface regular() { return Ui.regular != null ? Ui.regular : Typeface.DEFAULT; }

    private static String clock(long now, TimeZone zone) {
        return Ui.clock(now, zone);
    }

    static int cityOf(String zone) {
        for (int i = 0; i < Glance.ZONES.length; i++) if (Glance.ZONES[i].equals(zone)) return i;
        return -1;
    }

    /** A world clock city's name, in the TV's language (Glance.CITIES order). */
    static String cityName(int i) {
        switch (i) {
            case 0: return Ui.tr("London");
            case 1: return Ui.tr("Paris");
            case 2: return Ui.tr("Berlin");
            case 3: return Ui.tr("Moscow");
            case 4: return Ui.tr("Dubai");
            case 5: return Ui.tr("New Delhi");
            case 6: return Ui.tr("Singapore");
            case 7: return Ui.tr("Hong Kong");
            case 8: return Ui.tr("Tokyo");
            case 9: return Ui.tr("Sydney");
            case 10: return Ui.tr("Auckland");
            case 11: return Ui.tr("Honolulu");
            case 12: return Ui.tr("Los Angeles");
            case 13: return Ui.tr("Chicago");
            case 14: return Ui.tr("New York");
            case 15: return Ui.tr("São Paulo");
            default: return Ui.tr("state|Off");
        }
    }

    static int countdownIndex(String which) {
        for (int i = 0; i < Glance.COUNTDOWNS.length; i++) if (Glance.COUNTDOWNS[i].equals(which)) return i;
        return -1;
    }

    static String countdownName(String which) {
        switch (which) {
            case "newyear": return Ui.tr("New Year’s Day");
            case "valentine": return Ui.tr("Valentine’s Day");
            case "easter": return Ui.tr("Easter");
            case "mother": return Ui.tr("Mother’s Day");
            case "father": return Ui.tr("Father’s Day");
            case "halloween": return Ui.tr("Halloween");
            case "thanksgiving": return Ui.tr("Thanksgiving");
            case "christmas": return Ui.tr("Christmas");
            default: return Ui.tr("state|Off");
        }
    }

    private static String uvName(int level) {
        switch (level) {
            case 0: return Ui.tr("uv|Low");
            case 1: return Ui.tr("uv|Moderate");
            case 2: return Ui.tr("uv|High");
            case 3: return Ui.tr("uv|Very High");
            default: return Ui.tr("uv|Extreme");
        }
    }

    private static String aqiName(int level) {
        switch (level) {
            case 0: return Ui.tr("air|Good");
            case 1: return Ui.tr("air|Moderate");
            case 2: return Ui.tr("air|Unhealthy for Sensitive Groups");
            case 3: return Ui.tr("air|Unhealthy");
            case 4: return Ui.tr("air|Very Unhealthy");
            default: return Ui.tr("air|Hazardous");
        }
    }

    private static String moonName(int phase) {
        switch (phase) {
            case 0: return Ui.tr("New Moon");
            case 1: return Ui.tr("Waxing Crescent");
            case 2: return Ui.tr("First Quarter");
            case 3: return Ui.tr("Waxing Gibbous");
            case 4: return Ui.tr("Full Moon");
            case 5: return Ui.tr("Waning Gibbous");
            case 6: return Ui.tr("Last Quarter");
            default: return Ui.tr("Waning Crescent");
        }
    }

    /** The lit part of a moon of radius r around (0, 0), for a cycle fraction f (0 new, 0.5 full). */
    private static Path moonPath(double f, float r) {
        boolean waning = f > 0.5;
        double g = waning ? 1 - f : f;   // drawn as waxing (lit on the right), mirrored when waning
        float rx = (float) (r * Math.cos(2 * Math.PI * g));
        Path p = new Path();
        if (g < 0.02) return p;   // new moon: nothing lit
        p.arcTo(new RectF(-r, -r, r, r), -90, 180, true);   // the lit limb, top to bottom through the right
        float a = Math.abs(rx);
        p.arcTo(new RectF(-a, -r, a, r), 90, rx > 0 ? -180 : 180, false);   // the terminator, back to the top
        p.close();
        if (waning) {
            Matrix mirror = new Matrix();
            mirror.setScale(-1, 1);
            p.transform(mirror);
        }
        return p;
    }

    private void drawHours(Canvas canvas, Card c) {
        float s = scale, col = (c.w - PAD * 2 * s) / c.labels.length, top = c.extraTop;
        for (int i = 0; i < c.labels.length; i++) {
            float cx = PAD * s + col * (i + 0.5f);
            Rtl.text(canvas, c.labels[i], cx, top + 24 * s, hourLabel);
            Bitmap b = c.icons[i];
            Rtl.bitmap(canvas, b, cx - b.getWidth() / 2f, top + 38 * s, bitmaps);
            Rtl.text(canvas, c.temps[i], cx, top + 118 * s, hourTemp);
        }
    }

    private static final float WEEK_BAR_A = 214, WEEK_BAR_B = 318;

    private void drawWeek(Canvas canvas, Card c) {
        float s = scale, left = PAD * s, right = c.w - PAD * s, a = left + WEEK_BAR_A * s, b = left + WEEK_BAR_B * s;
        track.setStrokeWidth(7 * s);
        bar.setStrokeWidth(7 * s);
        bar.setShader(c.bar);
        for (int i = 0; i < c.labels.length; i++) {
            float y = c.extraTop + i * 42 * s, mid = y + 21 * s, base = mid + 9 * s;
            Rtl.text(canvas, c.labels[i], left, base, dayName);
            Bitmap ic = c.icons[i];
            Rtl.bitmap(canvas, ic, left + 122 * s - ic.getWidth() / 2f, mid - ic.getHeight() / 2f, bitmaps);
            Rtl.text(canvas, c.lows[i], a - 14 * s, base, dayLow);
            canvas.drawLine(a, mid, b, mid, track);
            canvas.drawLine(a + (b - a) * c.lo[i], mid, a + (b - a) * Math.max(c.hi[i], c.lo[i] + 0.04f), mid, bar);
            Rtl.text(canvas, c.temps[i], right, base, dayHigh);
        }
    }

    /** The analog clock: a glass face, twelve marks, the hour and minute hands and an orange pin. */
    private void drawClock(Canvas canvas, Card c) {
        float s = scale, cx = c.w / 2, cy = c.height / 2, r = Math.min(c.w, c.height) / 2 - 20 * s;
        canvas.drawCircle(cx, cy, r, face);
        for (int i = 0; i < 12; i++) {
            boolean major = i % 3 == 0;
            tick.setStrokeWidth((major ? 4 : 2.5f) * s);
            tick.setColor(major ? 0xF2FFFFFF : 0x8CFFFFFF);
            canvas.save();
            canvas.rotate(i * 30, cx, cy);
            canvas.drawLine(cx, cy - r * 0.92f, cx, cy - r * (major ? 0.74f : 0.8f), tick);
            canvas.restore();
        }
        canvas.save();
        canvas.rotate((c.hour + c.minute / 60f) * 30, cx, cy);
        hand.setStrokeWidth(8 * s);
        canvas.drawLine(cx, cy + r * 0.08f, cx, cy - r * 0.5f, hand);
        canvas.restore();
        canvas.save();
        canvas.rotate(c.minute * 6, cx, cy);
        hand.setStrokeWidth(5.5f * s);
        canvas.drawLine(cx, cy + r * 0.1f, cx, cy - r * 0.8f, hand);
        canvas.restore();
        canvas.drawCircle(cx, cy, 7 * s, pin);
    }

    /** A shader drawing `b` over w × h, cropped to fill it from the centre. */
    private static Shader cover(Bitmap b, float w, float h) {
        BitmapShader sh = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        float k = Math.max(w / b.getWidth(), h / b.getHeight());
        Matrix m = new Matrix();
        m.setScale(k, k);
        m.postTranslate((w - b.getWidth() * k) / 2, (h - b.getHeight() * k) / 2);
        sh.setLocalMatrix(m);
        return sh;
    }

    /** This 10 minutes' photo of My Photos; once decoded, the cards are laid out again. */
    private void loadPhoto(long now) {
        List<java.io.File> list = Photos.files(getContext());
        if (list.isEmpty()) {
            photo = null;
            photoFile = null;
            return;
        }
        java.io.File want = list.get((int) ((now / 600_000L) % list.size()));
        if (want.equals(photoFile) || photoLoading) return;
        photoLoading = true;
        int w = Math.round(CARD_W * scale), h = Math.round(PICTURE_H * scale);
        LOADER.execute(() -> {
            Bitmap b = null;
            try {
                b = Photos.thumb(want, w, h);
            } catch (RuntimeException e) {   // :home's watchdog counts anything that escapes
                AppLog.w("photo frame: " + e.getMessage());
            }
            Bitmap got = b;
            post(() -> {
                photoLoading = false;
                photoFile = want;   // tried, even if it failed: no retry loop
                if (got != null) photo = got;
                update(builtAt);
            });
        });
    }

    private void loadCustom() {
        java.io.File dir = Photos.cardsDir(getContext()), f = new java.io.File(dir, "cards.json");
        long at = f.isFile() ? Math.max(f.lastModified(), dir.lastModified()) : 0;   // a picture coming after the list moves the folder's time
        if (at == customAt || customLoading) return;
        customLoading = true;
        int w = Math.round(CARD_W * scale), h = Math.round(PICTURE_H * scale);
        LOADER.execute(() -> {
            List<Glance.Custom> list = new ArrayList<>();
            java.util.Map<String, Bitmap> art = new java.util.HashMap<>();
            try {
                if (at > 0) list = Glance.customCards(new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8));
                for (Glance.Custom cc : list) {
                    java.io.File img = new java.io.File(dir, cc.id + ".img");
                    Bitmap b = cc.picture && img.isFile() ? Photos.thumb(img, w, h) : null;
                    if (b != null) art.put(cc.id, b);
                }
            } catch (Exception | OutOfMemoryError e) {   // :home's watchdog counts anything that escapes
                AppLog.w("your cards: " + e.getClass().getSimpleName());
            }
            List<Glance.Custom> got = list;
            post(() -> {
                customLoading = false;
                customAt = at;   // tried, even if it failed: no retry loop
                customs = got;
                customArt.clear();
                customArt.putAll(art);
                update(builtAt);
            });
        });
    }

    /** Something was hidden from Up Next: read the list again now. */
    void refresh() {
        upAt = 0;
        update(System.currentTimeMillis());
    }

    /** The Watch Next list's first item and its picture, read again every 5 minutes. */
    private void loadUpNext(long now) {
        Context c = getContext();
        if (!WatchNext.allowed(c)) {
            if (!grantAsked) {   // once per start: the TV's own ADB grants it, as Continue Watching did
                grantAsked = true;
                HomeMode.requestWatchGrant(c);
            }
            upNext = null;
            return;
        }
        if (upLoading || (upAt != 0 && now - upAt < 300_000L && now >= upAt)) return;
        upLoading = true;
        upAt = now;
        int w = Math.round(CARD_W * scale), h = Math.round(PICTURE_H * scale);
        String knownTitle = upArtTitle;   // read here, on the UI thread
        Bitmap knownArt = upArt;
        LOADER.execute(() -> {
            WatchNext.Item it = null;
            Bitmap art = null;
            try {
                long at = System.currentTimeMillis();
                for (WatchNext.Item one : WatchNext.load(c)) if (one.current(at)) { it = one; break; }
                if (it != null) art = WatchNext.picture(c, it, w, h);
                String title = it == null ? null : it.title;
                if (art == null && title != null) art = title.equals(knownTitle) && knownArt != null ? knownArt : Recs.titleBackdrop(title, it.episode != null, w, h);
            } catch (RuntimeException e) {
                AppLog.w("up next: " + e.getMessage());
            }
            WatchNext.Item got = it;
            Bitmap gotArt = art;
            post(() -> {
                upLoading = false;
                upNext = got;
                upArt = gotArt;
                upArtTitle = got == null ? null : got.title;
                update(builtAt);
            });
        });
    }

    private void schedule() {
        removeCallbacks(rotate);
        if (running && (columns[0].pages.size() > 1 || columns[1].pages.size() > 1)) postDelayed(rotate, ROTATE_MS);
    }

    /** Every 6 s one column, in turn, shows its next page. */
    private void next() {
        Column col = columns[turn++ % 2];
        if (col.pages.size() > 1 && isShown()) {
            col.from = col.page;
            col.page = (col.page + 1) % col.pages.size();
            col.fadeAt = SystemClock.uptimeMillis();
            invalidate();
        }
        schedule();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (scale <= 0) return;
        float s = scale;
        stroke.setStrokeWidth(1.5f * s);
        boolean fading = false;
        for (int i = 0; i < 2; i++) {
            Column col = columns[i];
            if (col.pages.isEmpty()) continue;
            float x = i == 0 ? SIDE * s : getWidth() - (SIDE + CARD_W) * s;
            float p = col.from < 0 ? 1 : Math.min(1, (SystemClock.uptimeMillis() - col.fadeAt) / (float) FADE_MS);
            p = p * p * (3 - 2 * p);
            if (col.from >= 0 && col.from < col.pages.size() && p < 1) {
                drawPage(canvas, col, col.from, x, 1 - p);
                fading = true;
            } else {
                col.from = -1;
            }
            drawPage(canvas, col, col.page, x, p);
        }
        if (fading) postInvalidateOnAnimation();
    }

    private void drawPage(Canvas canvas, Column col, int page, float x, float alpha) {
        int[] pg = col.pages.get(page);
        float y = TOP * scale;
        for (int k = pg[0]; k < pg[0] + pg[1]; k++) {
            Card[] row = col.cards.get(k);
            for (int j = 0; j < row.length; j++) drawCard(canvas, row[j], x + j * (row[0].w + GAP * scale), y, alpha);
            y += row[0].height + GAP * scale;
        }
    }

    /** One glass tile; while fading, through a layer at `alpha` (half a second every 12 s, on a small rect). */
    private void drawCard(Canvas canvas, Card c, float x, float y, float alpha) {
        if (alpha <= 0.004f) return;
        float s = scale, left = PAD * s, right = c.w - PAD * s;
        rect.set(x, y, x + c.w, y + c.height);
        int saved = alpha < 1 ? canvas.saveLayerAlpha(rect, (int) (255 * alpha)) : canvas.save();
        canvas.translate(x, y);
        rect.set(0, 0, c.w, c.height);
        canvas.drawRoundRect(rect, RADIUS * s, RADIUS * s, fill);
        if (c.art != null) {
            artPaint.setShader(c.art);
            int turned = Rtl.picture(canvas, c.w / 2f);
            canvas.drawRoundRect(rect, RADIUS * s, RADIUS * s, artPaint);
            canvas.restoreToCount(turned);
        }
        if (c.scrim != null) {
            sheen.setShader(c.scrim);
            canvas.drawRoundRect(rect, RADIUS * s, RADIUS * s, sheen);
        }
        sheen.setShader(c.sheen);   // light from above, as couch-tv's glass
        canvas.drawRoundRect(rect, RADIUS * s, RADIUS * s, sheen);
        canvas.drawRoundRect(rect, RADIUS * s, RADIUS * s, stroke);
        canvas.clipRect(rect);
        for (Row r : c.rows) {
            canvas.save();
            canvas.translate(left, r.top);
            Rtl.layout(canvas, r.text);
            canvas.restore();
            if (r.right != null) Rtl.text(canvas, r.right, right, r.top + r.text.getLineBaseline(0), r.rightPaint);
        }
        if (c.icon != null) Rtl.bitmap(canvas, c.icon, right - c.icon.getWidth() + 8 * s, (PAD - 10) * s, bitmaps);
        if (c.kind == K_HOURLY) drawHours(canvas, c);
        else if (c.kind == K_WEEK) drawWeek(canvas, c);
        else if (c.kind == K_ANALOG) drawClock(canvas, c);
        if (c.progress >= 0) {
            float y2 = c.extraTop + 5 * s, a = left, b = right;
            track.setStrokeWidth(6 * s);
            progressPaint.setStrokeWidth(6 * s);
            canvas.drawLine(a, y2, b, y2, track);
            canvas.drawLine(a, y2, a + (b - a) * c.progress, y2, progressPaint);
        }
        if (c.moon != null) {
            float cx = right - MOON * s, cy = (PAD + MOON + 22) * s;
            canvas.drawCircle(cx, cy, MOON * s, moonDark);
            canvas.translate(cx, cy);
            canvas.drawPath(c.moon, moonLit);
        }
        canvas.restoreToCount(saved);
    }
}
