package io.freemytv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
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

/**
 * The widgets on the TV tab (couch-tv's): couch-tv's glass tiles in two columns framing the clock, a greeting, the
 * forecast, the quote of the day and the month by default, and world clocks, the word of the day, the bin night, a
 * countdown, the moon and more in Settings > Widgets. Each column shows two tiles where they fit; with more, its tiles
 * take turns every 12 seconds (the columns 6 s apart, couch-tv's Smart stack). Text is laid out once a minute; drawing
 * allocates nothing.
 */
final class GlanceView extends View {
    private static final float CARD_W = 440, TOP = 196, SIDE = 64, PAD = 28, RADIUS = 36, MOON = 30, GAP = 20;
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

    private static final class Card {
        final List<Row> rows = new ArrayList<>();
        float height;
        Path moon;   // the lit part, around (0, 0)
    }

    /** A column's tiles, in pages of one or two that fit between the top and the Dock. */
    private static final class Column {
        List<Card> cards = new ArrayList<>();
        final List<int[]> pages = new ArrayList<>();   // {first card, count}
        int page, from = -1;
        long fadeAt;

        void set(List<Card> c, float max, float gap) {
            int before = pages.size();
            cards = c;
            pages.clear();
            for (int i = 0; i < c.size(); ) {
                int n = i + 1 < c.size() && c.get(i).height + gap + c.get(i + 1).height <= max ? 2 : 1;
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
    private int turn;
    private long builtAt;
    private boolean running;
    private float scale;

    GlanceView(Context c) {
        super(c);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        fill.setColor(0x52000000);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setColor(0x33FFFFFF);
        moonDark.setColor(0x33FFFFFF);
        moonLit.setColor(0xFFF2EBDD);
        fill.setColor(0x6116121A);     // couch-tv's glass: rgba(22, 18, 26, 0.38)
        stroke.setColor(0x24FFFFFF);   // its rim: 1.5 px at 0.14
    }

    boolean showing() {
        return !columns[0].cards.isEmpty();
    }

    void setRunning(boolean on) {
        running = on;
        schedule();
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
        if (Prefs.glanceForecast() && wx.code >= 0) {
            boolean evening = cal.get(Calendar.HOUR_OF_DAY) >= 18 && !wx.days.isEmpty();   // after 6 PM, tomorrow's
            double max = evening ? wx.dayMax.get(0) : wx.max, min = evening ? wx.dayMin.get(0) : wx.min;
            Card c = card(l, evening ? Ui.tr("Tomorrow") : Ui.tr("Today"));
            row(c, Ui.trf("H:{max}", "max", HomeData.degrees(max)) + "   " + Ui.trf("L:{min}", "min", HomeData.degrees(min)), 40, bold(), 0xFFFFFFFF, 2);
            row(c, HomeData.condition(evening ? wx.dayCode.get(0) : wx.code, evening || wx.isDay), 26, regular(), 0xB3FFFFFF, 6);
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
                row(c, Ui.trf("Today's highest: {n}", "n", Math.round(wx.uvMax)), 26, regular(), 0xB3FFFFFF, 6);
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
            c.height = Math.max(h + PAD * s, c.moon != null ? (PAD * 2 + MOON * 2 + 30) * s : 0);
        }
        List<Card> left = new ArrayList<>(), right = new ArrayList<>();
        for (int i = 0; i < l.size(); i++) (i % 2 == 0 ? left : right).add(l.get(i));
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
        l.add(c);
        if (title != null) row(c, title, 22, semibold(), 0x8CFFFFFF, 0);
        return c;
    }

    private Row row(Card c, CharSequence text, float size, Typeface face, int color, float gap) {
        return row(c, text, size, face, color, gap, 6);
    }

    private Row row(Card c, CharSequence text, float size, Typeface face, int color, float gap, int lines) {
        Row r = new Row();
        float w = (CARD_W - PAD * 2) * scale;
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
        android.bluetooth.BluetoothAdapter bt = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
        if (bt == null || android.os.Build.VERSION.SDK_INT >= 31 && getContext().checkSelfPermission(
                android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        List<String> names = new ArrayList<>();
        List<Integer> levels = new ArrayList<>();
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
            return;
        }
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
            case "newyear": return Ui.tr("New Year's Day");
            case "valentine": return Ui.tr("Valentine's Day");
            case "easter": return Ui.tr("Easter");
            case "mother": return Ui.tr("Mother's Day");
            case "father": return Ui.tr("Father's Day");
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
            Card c = col.cards.get(k);
            drawCard(canvas, c, x, y, alpha);
            y += c.height + GAP * scale;
        }
    }

    /** One glass tile; while fading, through a layer at `alpha` (half a second every 12 s, on a small rect). */
    private void drawCard(Canvas canvas, Card c, float x, float y, float alpha) {
        if (alpha <= 0.004f) return;
        float s = scale, left = x + PAD * s, right = x + (CARD_W - PAD) * s;
        rect.set(x, y, x + CARD_W * s, y + c.height);
        int saved = alpha < 1 ? canvas.saveLayerAlpha(rect, (int) (255 * alpha)) : canvas.save();
        canvas.drawRoundRect(rect, RADIUS * s, RADIUS * s, fill);
        canvas.drawRoundRect(rect, RADIUS * s, RADIUS * s, stroke);
        canvas.clipRect(rect);
        for (Row r : c.rows) {
            canvas.save();
            canvas.translate(left, y + r.top);
            r.text.draw(canvas);
            canvas.restore();
            if (r.right != null) canvas.drawText(r.right, right, y + r.top + r.text.getLineBaseline(0), r.rightPaint);
        }
        if (c.moon != null) {
            float cx = right - MOON * s, cy = y + (PAD + MOON + 22) * s;
            canvas.drawCircle(cx, cy, MOON * s, moonDark);
            canvas.translate(cx, cy);
            canvas.drawPath(c.moon, moonLit);
        }
        canvas.restoreToCount(saved);
    }
}
