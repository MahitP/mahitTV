package dev.mahit.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.SimpleTimeZone;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Optional crypto prices (Binance, every 5 min) and weather/sunrise/sunset (Open-Meteo, every 30 min), cached
 * so the screen opens with numbers. Only fetched while the home screen or the screensaver is visible (the screen asks).
 * Neither source needs a key. Location and currency come from config.properties.
 */
final class HomeData {
    static final String[] COINS = {"BTC", "ETH", "SOL", "USDT"};
    static final String[] COIN_NAMES = {"Bitcoin", "Ethereum", "Solana", "Dollar"};
    private static final String CURRENCY = Place.currency();
    /** Binance has no pairs in some currencies (INR...) and then refuses the whole request: prices go in dollars instead. */
    private static volatile boolean inDollars;

    /** Binance quotes dollars as USDT. */
    private static String quote() {
        return CURRENCY.equals("USD") || inDollars ? "USDT" : CURRENCY;
    }
    // Both forecasts in one answer, the next 48 hours and today plus 7 days: Home Settings → Forecast switches without
    // asking again, and offline too; the weather overlay (WeatherOverlay) reads the longer lists and the extras.
    private static final String WEATHER_QUERY = "&current=temperature_2m,weather_code,is_day,relative_humidity_2m,wind_speed_10m,uv_index"
            + "&daily=temperature_2m_max,temperature_2m_min,sunrise,sunset,weather_code,precipitation_probability_max,uv_index_max"
            + "&hourly=temperature_2m,weather_code,is_day,precipitation_probability&timezone=auto&forecast_days=8&forecast_hours=48";

    private static String weatherPlace() {
        return Prefs.latitude() + "," + Prefs.longitude();
    }

    private static String weatherUrl() {
        return "https://api.open-meteo.com/v1/forecast?latitude=" + Prefs.latitude() + "&longitude=" + Prefs.longitude() + WEATHER_QUERY;
    }
    private static final long PRICES_EVERY = 5 * 60_000L, WEATHER_EVERY = 30 * 60_000L, AQI_EVERY = 60 * 60_000L,
            NEWS_EVERY = 30 * 60_000L, SCORES_EVERY = 5 * 60_000L, CALENDAR_EVERY = 30 * 60_000L;
    interface Listener { void onData(); }

    /** BTC, ETH and SOL; in Brazilian reais also the dollar (USDT/BRL), which Binance doesn't list for most currencies. */
    static int coinCount() {
        return Prefs.quotes() ? active().length : 0;
    }

    private static volatile int[] activeCoins;
    private static volatile int activeVersion = -1;
    private static volatile boolean activeInDollars;

    /** Indexes in COINS of the coins the user has on (and that Binance lists in this currency). */
    static int[] active() {
        int[] a = activeCoins;
        boolean dollars = inDollars;
        if (a != null && activeVersion == Prefs.version && activeInDollars == dollars) return a;
        int n = 0;
        int[] tmp = new int[COINS.length];
        // The dollar only in reais, not in dollars: USDTUSDT isn't a pair, and Binance would refuse the whole request.
        for (int i = 0; i < COINS.length; i++) if (Prefs.coin(i) && (i < 3 || CURRENCY.equals("BRL") && !dollars)) tmp[n++] = i;
        a = java.util.Arrays.copyOf(tmp, n);
        activeCoins = a;
        activeVersion = Prefs.version;
        activeInDollars = dollars;
        return a;
    }

    /** Settings changed (city, coins): fetch again now. */
    void settingsChanged() {
        pricesAt = 0;
        weatherAt = 0;
        pricesFailedAt = 0;
        weatherFailedAt = 0;
    }

    static String coinName(int i) {
        return i == 3 ? Ui.tr("Dollar") : COIN_NAMES[i];
    }

    /**
     * Binance.com refuses the US (HTTP 451); Binance.US answers the same call in dollars. data-api.binance.vision is
     * Binance's own address for public market data, with Binance.com's pairs on another domain and certificate chain: it
     * answers where a network blocks or intercepts api.binance.com (a TCL and a Mi Box on one network: "Trust anchor for
     * certification path not found", #375). A refusal skips it: the US keeps Binance.US's dollars.
     */
    private static final String VISION = "https://data-api.binance.vision", US = "https://api.binance.us";
    private static final String[] PRICE_HOSTS = {"https://api.binance.com", VISION, US};

    private static String pricesPath() {
        StringBuilder symbols = new StringBuilder();
        int[] coins = active();
        for (int i = 0; i < coins.length; i++) symbols.append(i == 0 ? "" : ",").append("%22").append(COINS[coins[i]]).append(quote()).append("%22");
        return "/api/v3/ticker/24hr?type=MINI&symbols=%5B" + symbols + "%5D";
    }

    private static String getPrices() throws IOException {
        IOException failed = null;
        for (String host : PRICE_HOSTS) {
            boolean refused = failed != null && "HTTP 451".equals(failed.getMessage());
            if (refused && host.equals(VISION)) continue;
            try {
                return get(host + pricesPath());
            } catch (IOException e) {
                boolean unlisted = "HTTP 400".equals(e.getMessage());
                // Binance.US has only dollar pairs: its error counts only where Binance.com refuses the US (HTTP 451).
                // After a timeout or a 5xx there, its HTTP 400 would put the prices in dollars for good. The other two
                // list the same pairs, so their 400 counts.
                if (failed == null || refused || (unlisted && !host.equals(US))) failed = e;
                // A pair Binance doesn't list (HTTP 400) isn't a refusal: the caller falls back to dollars instead.
                if (unlisted) break;
            }
        }
        throw failed;
    }

    static final class Weather {
        double temp = Double.NaN, max = Double.NaN, min = Double.NaN;
        int code = -1;
        boolean isDay = true;
        long sunrise, sunset;   // today's, in epoch ms
        // Next hours (starting at the next full hour): time, temperature, code and day/night.
        final List<Long> hours = new ArrayList<>();
        final List<Double> hourTemp = new ArrayList<>();
        final List<Integer> hourCode = new ArrayList<>();
        final List<Boolean> hourDay = new ArrayList<>();
        // The next 5 days (from tomorrow): noon of each day on the TV's clock, high, low and code.
        final List<Long> days = new ArrayList<>();
        final List<Double> dayMax = new ArrayList<>();
        final List<Double> dayMin = new ArrayList<>();
        final List<Integer> dayCode = new ArrayList<>();
        // For the weather overlay: humidity (%) and wind (km/h) now; the next 24 hours and 7 days (from today) with the
        // chance of rain (%, -1 when unknown).
        int humidity = -1;
        double wind = Double.NaN;
        // The Glance card's UV index: now and today's highest.
        double uv = Double.NaN, uvMax = Double.NaN;
        // Every forecast day's weekday (Calendar.SUNDAY…), sunrise and sunset: the Glance card's sun and Shabbat times.
        final List<Integer> sunWeekday = new ArrayList<>();
        final List<Long> sunrises = new ArrayList<>(), sunsets = new ArrayList<>();
        final List<Long> hours24 = new ArrayList<>();
        final List<Double> hour24Temp = new ArrayList<>();
        final List<Integer> hour24Code = new ArrayList<>();
        final List<Boolean> hour24Day = new ArrayList<>();
        final List<Integer> hour24Rain = new ArrayList<>();
        final List<Long> week = new ArrayList<>();
        final List<Double> weekMax = new ArrayList<>();
        final List<Double> weekMin = new ArrayList<>();
        final List<Integer> weekCode = new ArrayList<>();
        final List<Integer> weekRain = new ArrayList<>();
    }

    private static HomeData instance;

    static synchronized HomeData get(Context c) {
        if (instance == null) instance = new HomeData(c.getApplicationContext());
        return instance;
    }

    final double[] prices = {Double.NaN, Double.NaN, Double.NaN, Double.NaN};
    /** 24 h change (%), in the same order. */
    final double[] changes = {Double.NaN, Double.NaN, Double.NaN, Double.NaN};
    volatile long pricesAt, weatherAt;
    volatile Weather weather = new Weather();

    /** True once a fetch failed and there's no forecast: the card says so instead of Loading…. */
    boolean weatherFailed() { return weatherFailedAt != 0 && Double.isNaN(weather.temp); }
    /** The US air quality index now (the Glance card's, fetched only while it's on), -1 until known. */
    volatile int aqi = -1;
    private volatile long aqiAt, aqiFailedAt;
    private volatile String aqiFor = "";
    private volatile boolean fetchingAqi;

    /** Headlines (the Glance card's, fetched only while a feed is picked): the newest titles. */
    volatile List<String> headlines = new ArrayList<>();
    private volatile long newsAt, newsFailedAt;
    private volatile String newsFor = "";
    private volatile boolean fetchingNews;

    /** Commute: {minutes now, minutes lost to traffic} and the direction, from TomTom (only while the card is on, 5 am–11 pm). */
    volatile int[] commute;
    volatile boolean commuteHome;
    private volatile long commuteAt, commuteFailedAt;
    private volatile boolean fetchingCommute;
    /** The two addresses' positions, found once per process (kept only in memory) and again if an address changes. */
    private volatile String placesFor = "";
    private volatile double[][] places;
    private static final long COMMUTE_EVERY = 10 * 60_000L;

    /** Calendar: the next events from the iCal link sent with tools/send_key.py (only while the card is on). */
    volatile List<Glance.Event> events = new ArrayList<>();
    private volatile long eventsAt, eventsFailedAt;
    private volatile boolean fetchingEvents;

    /** Scores: one league's games of the day, from ESPN's public scoreboard (only while a league is picked). */
    static final class Game {
        String away, home, awayScore, homeScore, detail;
        long start;
        /** 0 not started, 1 playing, 2 over. */
        int state;
    }
    volatile List<Game> games = new ArrayList<>();
    private volatile long scoresAt, scoresFailedAt;
    private volatile String scoresFor = "";
    private volatile boolean fetchingScores;

    private final SharedPreferences cache;
    private final Context app;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new ArrayList<>();
    private volatile boolean fetchingPrices, fetchingWeather;
    private volatile long pricesFailedAt, weatherFailedAt;
    /** The city of the forecast in memory: another process (ScreensaverAlone) can see the city change under it. */
    private volatile String weatherFor = "";

    private HomeData(Context c) {
        app = c.getApplicationContext();
        cache = c.getSharedPreferences("homedata", Context.MODE_PRIVATE);
        inDollars = CURRENCY.equals(cache.getString("dollarsFor", ""));
        try {
            if (Prefs.quotes()) {
                String p = cache.getString("prices", null);
                if (p != null) parsePrices(p);
                pricesAt = cache.getLong("pricesAt", 0);
            }
            String w = cache.getString("weather", null);
            // The cached forecast is for the city it was fetched for; another city means fetch again.
            if (w != null && weatherPlace().equals(cache.getString("weatherPlace", ""))) {
                weather = WeatherJson.parse(w);
                // Fetched with another query (an older version): shown, and fetched again now.
                weatherAt = WEATHER_QUERY.equals(cache.getString("weatherQuery", "")) ? cache.getLong("weatherAt", 0) : 0;
                weatherFor = weatherPlace();
            }
        } catch (Exception ignored) {}
        // As for the picks: a fetch made before the Wi-Fi is up (the TV just started) is tried again when it comes.
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            if (cm != null) cm.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network network) {
                    if (pricesFailedAt == 0 && weatherFailedAt == 0) return;
                    pricesFailedAt = 0;
                    weatherFailedAt = 0;
                    main.postDelayed(HomeData.this::refreshIfStale, 2000);
                }
            });
        } catch (RuntimeException e) {
            AppLog.w("weather: no network callback: " + e.getMessage());
        }
    }

    void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }
    void removeListener(Listener l) { listeners.remove(l); }

    /** Fetches whatever is stale. The screen calls this when it appears and every minute while it's visible. */
    void refreshIfStale() {
        long now = System.currentTimeMillis();
        // A negative age (the TV's clock went back) counts as stale: otherwise the data would freeze.
        if (!fetchingPrices && coinCount() > 0 && (now - pricesAt > PRICES_EVERY || now < pricesAt) && !failedRecently(pricesFailedAt, now)) {
            fetchingPrices = true;
            io.execute(() -> {
                try {
                    String body;
                    try {
                        body = getPrices();
                    } catch (IOException e) {
                        if (inDollars || CURRENCY.equals("USD") || !"HTTP 400".equals(e.getMessage())) throw e;
                        inDollars = true;
                        cache.edit().putString("dollarsFor", CURRENCY).apply();
                        AppLog.w("prices: Binance has no " + CURRENCY + " pairs, using dollars");
                        body = getPrices();
                    }
                    if (!inDollars && !CURRENCY.equals("USD") && halted(body, System.currentTimeMillis())) {
                        // Not saved, unlike a currency Binance doesn't list: the market may open again (next start).
                        inDollars = true;
                        AppLog.w("prices: Binance has halted its " + CURRENCY + " pairs, using dollars");
                        body = getPrices();
                    }
                    parsePrices(body);
                    pricesAt = System.currentTimeMillis();
                    cache.edit().putString("prices", body).putLong("pricesAt", pricesAt).apply();
                    notifyListeners();
                } catch (Exception e) {
                    pricesFailedAt = System.currentTimeMillis();
                    AppLog.w("prices: " + e.getMessage());
                } finally {
                    fetchingPrices = false;
                }
            });
        }
        if (Prefs.glanceAir() && !fetchingAqi && (!weatherPlace().equals(aqiFor) || now - aqiAt > AQI_EVERY || now < aqiAt)
                && !failedRecently(aqiFailedAt, now)) {
            fetchingAqi = true;
            io.execute(() -> {
                try {
                    String place = weatherPlace();
                    JSONObject o = new JSONObject(get("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=" + Prefs.latitude()
                            + "&longitude=" + Prefs.longitude() + "&current=us_aqi"));
                    JSONObject cur = o.optJSONObject("current");
                    aqi = cur == null || cur.isNull("us_aqi") ? -1 : (int) Math.round(cur.getDouble("us_aqi"));
                    aqiAt = System.currentTimeMillis();
                    aqiFor = place;
                    notifyListeners();
                } catch (Exception e) {
                    aqiFailedAt = System.currentTimeMillis();
                    AppLog.w("air quality: " + e.getMessage());
                } finally {
                    fetchingAqi = false;
                }
            });
        }
        String feed = Prefs.glanceNews();
        String[] news = Glance.choice(Glance.NEWS, feed);
        if (news != null && !fetchingNews && (!feed.equals(newsFor) || now - newsAt > NEWS_EVERY || now < newsAt)
                && !failedRecently(newsFailedAt, now)) {
            fetchingNews = true;
            io.execute(() -> {
                try {
                    headlines = Glance.rssTitles(get(news[2]), 3);
                    newsAt = System.currentTimeMillis();
                    newsFor = feed;
                    notifyListeners();
                } catch (Exception e) {
                    newsFailedAt = System.currentTimeMillis();
                    AppLog.w("headlines: " + e.getMessage());
                } finally {
                    fetchingNews = false;
                }
            });
        }
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (Prefs.glanceCommute() && hour >= 5 && hour < 23 && !fetchingCommute && (now - commuteAt > COMMUTE_EVERY || now < commuteAt
                || commuteHome != Glance.commuteHome(hour)) && !failedRecently(commuteFailedAt, now)) {
            fetchingCommute = true;
            io.execute(() -> {
                try {
                    // File reads: never on the UI thread. Nothing here is logged but the error's kind.
                    String key = Secrets.get(app, Secrets.TOMTOM_KEY), from = Secrets.get(app, Secrets.COMMUTE_FROM),
                            to = Secrets.get(app, Secrets.COMMUTE_TO);
                    if (key.isEmpty() || from.isEmpty() || to.isEmpty()) { commute = null; commuteAt = System.currentTimeMillis(); return; }
                    String k = java.net.URLEncoder.encode(key, "UTF-8");
                    String both = from + "\n" + to;
                    if (!both.equals(placesFor) || places == null) {
                        double[] a = geocode(from, k), b = geocode(to, k);
                        if (a == null || b == null) throw new java.io.IOException("address not found");
                        places = new double[][] {a, b};
                        placesFor = both;
                    }
                    boolean back = Glance.commuteHome(Calendar.getInstance().get(Calendar.HOUR_OF_DAY));
                    double[] start = places[back ? 1 : 0], end = places[back ? 0 : 1];
                    commute = Glance.routeMinutes(get(String.format(Locale.ROOT,
                            "https://api.tomtom.com/routing/1/calculateRoute/%.6f,%.6f:%.6f,%.6f/json?traffic=true&travelMode=car&key=%s",
                            start[0], start[1], end[0], end[1], k), false));
                    commuteHome = back;
                    commuteAt = System.currentTimeMillis();
                    notifyListeners();
                } catch (Exception e) {
                    commuteFailedAt = System.currentTimeMillis();
                    AppLog.w("commute: " + e.getClass().getSimpleName());   // never the addresses or the key
                } finally {
                    fetchingCommute = false;
                }
            });
        }
        if (Prefs.glanceCalendar() && !fetchingEvents && (now - eventsAt > CALENDAR_EVERY || now < eventsAt)
                && !failedRecently(eventsFailedAt, now)) {
            fetchingEvents = true;
            io.execute(() -> {
                try {
                    String link = Secrets.get(app, Secrets.ICAL_URL);   // a file read: never on the UI thread
                    if (link.startsWith("webcal://")) link = "https://" + link.substring(9);
                    if (!link.startsWith("https://")) { events = new ArrayList<>(); eventsAt = System.currentTimeMillis(); return; }
                    long at = System.currentTimeMillis();
                    Calendar end = Calendar.getInstance();
                    end.add(Calendar.DAY_OF_MONTH, 2);
                    end.set(Calendar.HOUR_OF_DAY, 0);
                    end.set(Calendar.MINUTE, 0);
                    events = Glance.icsEvents(get(link), at, end.getTimeInMillis(), java.util.TimeZone.getDefault(), 4);
                    eventsAt = at;
                    notifyListeners();
                } catch (Exception e) {
                    eventsFailedAt = System.currentTimeMillis();
                    AppLog.w("calendar: " + e.getClass().getSimpleName());   // never the link: it opens the calendar
                } finally {
                    fetchingEvents = false;
                }
            });
        }
        String league = Prefs.glanceScores();
        String[] sport = Glance.choice(Glance.LEAGUES, league);
        if (sport != null && !fetchingScores && (!league.equals(scoresFor) || now - scoresAt > SCORES_EVERY || now < scoresAt)
                && !failedRecently(scoresFailedAt, now)) {
            fetchingScores = true;
            io.execute(() -> {
                try {
                    games = parseGames(get("https://site.api.espn.com/apis/site/v2/sports/" + sport[2] + "/scoreboard"));
                    scoresAt = System.currentTimeMillis();
                    scoresFor = league;
                    notifyListeners();
                } catch (Exception e) {
                    scoresFailedAt = System.currentTimeMillis();
                    AppLog.w("scores: " + e.getMessage());
                } finally {
                    fetchingScores = false;
                }
            });
        }
        boolean moved = !weatherPlace().equals(weatherFor);
        if (!fetchingWeather && (moved || now - weatherAt > WEATHER_EVERY || now < weatherAt) && !failedRecently(weatherFailedAt, now)) {
            fetchingWeather = true;
            io.execute(() -> {
                try {
                    String place = weatherPlace();
                    String body = get(weatherUrl());
                    weather = WeatherJson.parse(body);
                    weatherAt = System.currentTimeMillis();
                    weatherFor = place;
                    cache.edit().putString("weather", body).putLong("weatherAt", weatherAt).putString("weatherPlace", place)
                            .putString("weatherQuery", WEATHER_QUERY).apply();
                    notifyListeners();
                } catch (Exception e) {
                    boolean first = weatherFailedAt == 0;
                    weatherFailedAt = System.currentTimeMillis();
                    AppLog.w("weather: " + e.getMessage());
                    if (first) notifyListeners();   // the card's Loading… becomes No weather data
                } finally {
                    fetchingWeather = false;
                }
            });
        }
    }

    private static boolean failedRecently(long at, long now) {
        return at != 0 && now >= at && now - at < 2 * 60_000L;
    }

    private void notifyListeners() {
        main.post(() -> { for (Listener l : new ArrayList<>(listeners)) l.onData(); });
    }

    /**
     * A pair with no trade for a day: Binance halted it and keeps answering with the frozen last price (its AUD pairs
     * since 2026-10-06, BTC at AUD 37,000 for AUD 115,000).
     */
    static boolean halted(String body, long now) throws Exception {
        JSONArray list = new JSONArray(body);
        for (int i = 0; i < list.length(); i++) {
            long close = list.getJSONObject(i).optLong("closeTime", 0);
            if (close > 0 && now - close > 24 * 60 * 60_000L) return true;
        }
        return false;
    }

    private void parsePrices(String body) throws Exception {
        JSONArray list = new JSONArray(body);
        String quote = quote();
        int found = 0;
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.getJSONObject(i);
            String symbol = o.getString("symbol");
            for (int k = 0; k < COINS.length; k++) {
                if (!symbol.equals(COINS[k] + quote)) continue;
                found++;
                double last = Double.parseDouble(o.optString("lastPrice", o.optString("price", "NaN")));
                double open = Double.parseDouble(o.optString("openPrice", "NaN"));
                prices[k] = last;
                changes[k] = open > 0 ? (last - open) / open * 100 : Double.NaN;
            }
        }
        if (found == 0) pricesAt = 0;   // cached in another currency (config changed): fetch again
    }

    /**
     * Open-Meteo's answer → Weather. A class of its own so tools/WeatherParseTest can run it on a plain JVM without
     * HomeData's static setup. Entries the forecast leaves null (temperatures, highs and lows) are skipped, not NaN.
     */
    static final class WeatherJson {
        private WeatherJson() {}

        static Weather parse(String body) throws Exception {
            JSONObject o = new JSONObject(body);
            // Open-Meteo writes every time at the place's offset of now, even past a DST change (Berlin's sunrise after the
            // change still reads 07:51 at GMT+2): read them at that offset, as LG and Samsung do, not by the zone's rules.
            TimeZone zone = o.has("utc_offset_seconds") ? new SimpleTimeZone(o.getInt("utc_offset_seconds") * 1000, "GMT")
                    : TimeZone.getTimeZone(o.optString("timezone", TimeZone.getDefault().getID()));
            Weather w = new Weather();
            JSONObject current = o.getJSONObject("current");
            w.temp = current.getDouble("temperature_2m");
            w.code = current.getInt("weather_code");
            w.isDay = current.optInt("is_day", 1) == 1;
            w.humidity = current.optInt("relative_humidity_2m", -1);
            w.wind = current.optDouble("wind_speed_10m", Double.NaN);
            w.uv = current.optDouble("uv_index", Double.NaN);
            JSONObject daily = o.getJSONObject("daily");
            w.max = daily.getJSONArray("temperature_2m_max").getDouble(0);
            w.min = daily.getJSONArray("temperature_2m_min").getDouble(0);
            w.sunrise = localTime(daily.getJSONArray("sunrise").getString(0), zone);
            w.sunset = localTime(daily.getJSONArray("sunset").getString(0), zone);
            JSONArray rises = daily.getJSONArray("sunrise"), sets = daily.getJSONArray("sunset"), dayNames = daily.getJSONArray("time");
            Calendar dayOf = Calendar.getInstance();
            for (int i = 0; i < Math.min(rises.length(), sets.length()); i++) {
                if (rises.isNull(i) || sets.isNull(i)) continue;
                dayOf.setTimeInMillis(localTime(dayNames.getString(i) + "T12:00", TimeZone.getTimeZone("GMT")));
                dayOf.setTimeZone(TimeZone.getTimeZone("GMT"));
                w.sunWeekday.add(dayOf.get(Calendar.DAY_OF_WEEK));
                w.sunrises.add(localTime(rises.getString(i), zone));
                w.sunsets.add(localTime(sets.getString(i), zone));
            }
            JSONArray uvMax = daily.optJSONArray("uv_index_max");
            w.uvMax = uvMax == null || uvMax.isNull(0) ? Double.NaN : uvMax.optDouble(0);
            JSONObject hourly = o.optJSONObject("hourly");
            if (hourly != null) {
                JSONArray times = hourly.getJSONArray("time");
                JSONArray temps = hourly.getJSONArray("temperature_2m");
                JSONArray codes = hourly.getJSONArray("weather_code");
                JSONArray days = hourly.optJSONArray("is_day"), rain = hourly.optJSONArray("precipitation_probability");
                long now = System.currentTimeMillis();
                // The night the clocks go back has one hour twice (1 AM EDT, then 1 AM EST): keep the first, so no label repeats.
                Calendar local = Calendar.getInstance();
                int lastHour = -1;
                for (int i = 0; i < times.length() && w.hours24.size() < 24; i++) {
                    long at = localTime(times.getString(i), zone);
                    if (at <= now || temps.isNull(i)) continue;
                    local.setTimeInMillis(at);
                    if (local.get(Calendar.HOUR_OF_DAY) == lastHour) continue;
                    lastHour = local.get(Calendar.HOUR_OF_DAY);
                    boolean day = days == null || days.optInt(i, 1) == 1;
                    if (w.hours.size() < 6) {
                        w.hours.add(at);
                        w.hourTemp.add(temps.getDouble(i));
                        w.hourCode.add(codes.getInt(i));
                        w.hourDay.add(day);
                    }
                    w.hours24.add(at);
                    w.hour24Temp.add(temps.optDouble(i));
                    w.hour24Code.add(codes.optInt(i, -1));
                    w.hour24Day.add(day);
                    w.hour24Rain.add(rain == null || rain.isNull(i) ? -1 : rain.optInt(i, -1));
                }
            }
            JSONArray dates = daily.getJSONArray("time"), highs = daily.getJSONArray("temperature_2m_max"),
                    lows = daily.getJSONArray("temperature_2m_min"), codes = daily.optJSONArray("weather_code");
            JSONArray dayRain = daily.optJSONArray("precipitation_probability_max");
            long now = System.currentTimeMillis();
            // The overlay's week: today (until it ends at the city) and the 6 days after it.
            for (int i = 0; codes != null && i < dates.length() && w.week.size() < 7; i++) {
                String date = dates.getString(i);
                if (localTime(date + "T12:00", zone) + 12 * 3600_000L <= now || highs.isNull(i) || lows.isNull(i)) continue;
                w.week.add(localTime(date + "T12:00", TimeZone.getDefault()));
                w.weekMax.add(highs.optDouble(i));
                w.weekMin.add(lows.optDouble(i));
                w.weekCode.add(codes.optInt(i, -1));
                w.weekRain.add(dayRain == null || dayRain.isNull(i) ? -1 : dayRain.optInt(i, -1));
            }
            for (int i = 0; codes != null && i < dates.length() && w.days.size() < 5; i++) {
                String date = dates.getString(i);
                // Only days that haven't started at the city: today, and past days in a forecast kept offline, are left out.
                if (localTime(date + "T12:00", zone) - 12 * 3600_000L <= now || highs.isNull(i) || lows.isNull(i)) continue;
                w.days.add(localTime(date + "T12:00", TimeZone.getDefault()));   // its noon on the TV's clock: named right anywhere
                w.dayMax.add(highs.optDouble(i));
                w.dayMin.add(lows.optDouble(i));
                w.dayCode.add(codes.optInt(i, -1));
            }
            return w;
        }

        private static long localTime(String iso, TimeZone zone) throws ParseException {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US);
            f.setTimeZone(zone);
            return f.parse(iso).getTime();
        }
    }

    static List<String[]> findCity(String name) throws Exception {
        String lang = Ui.language.replaceAll("-.*", "");   // Open-Meteo takes the language without the country
        JSONObject o = new JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?count=10&format=json&language=" + lang
                + "&name=" + URLEncoder.encode(name.trim(), "UTF-8")));
        JSONArray results = o.optJSONArray("results");
        List<String[]> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();   // places with the same name, state and country read the same
        for (int i = 0; results != null && i < results.length(); i++) {
            JSONObject r = results.getJSONObject(i);
            String city = r.optString("name", "");
            if (city.isEmpty() || !r.has("latitude") || !r.has("longitude")) continue;
            StringBuilder label = new StringBuilder(city);
            for (String part : new String[] {r.optString("admin1", ""), r.optString("country", "")}) {
                if (!part.isEmpty() && !part.equals(city)) label.append(", ").append(part);
            }
            if (!seen.add(label.toString())) continue;
            out.add(new String[] {label.toString(), city,
                    String.format(Locale.US, "%.4f", r.getDouble("latitude")), String.format(Locale.US, "%.4f", r.getDouble("longitude"))});
        }
        return out;
    }

    /** Games playing first, then the ones to come by start, then the finished ones. */
    static List<Game> ordered(List<Game> games) {
        List<Game> out = new ArrayList<>(games);
        java.util.Collections.sort(out, (a, b) -> {
            int ra = a.state == 1 ? 0 : a.state == 0 ? 1 : 2, rb = b.state == 1 ? 0 : b.state == 0 ? 1 : 2;
            return ra != rb ? ra - rb : Long.compare(a.start, b.start);
        });
        return out;
    }

    /** ESPN's scoreboard: each game's teams (abbreviations), scores, state and ESPN's short detail ("Final", "Q3 5:12"). */
    static List<Game> parseGames(String body) throws org.json.JSONException {
        List<Game> out = new ArrayList<>();
        JSONArray events = new JSONObject(body).optJSONArray("events");
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", Locale.US);
        iso.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        for (int i = 0; events != null && i < events.length(); i++) {
            JSONObject e = events.getJSONObject(i);
            JSONObject c = e.getJSONArray("competitions").getJSONObject(0), type = e.getJSONObject("status").getJSONObject("type");
            Game g = new Game();
            JSONArray teams = c.getJSONArray("competitors");
            for (int t = 0; t < teams.length(); t++) {
                JSONObject team = teams.getJSONObject(t);
                String name = team.getJSONObject("team").optString("abbreviation"), score = team.optString("score");
                if ("home".equals(team.optString("homeAway"))) { g.home = name; g.homeScore = score; }
                else { g.away = name; g.awayScore = score; }
            }
            String state = type.optString("state");
            g.state = "in".equals(state) ? 1 : "post".equals(state) ? 2 : 0;
            g.detail = type.optString("shortDetail");
            try {
                g.start = iso.parse(e.optString("date")).getTime();
            } catch (ParseException ignored) {
            }
            if (g.home != null && g.away != null) out.add(g);
        }
        return out;
    }

    /** A calendar link or the commute was given or removed in Settings: both cards are read again now. */
    void secretsChanged() {
        eventsAt = commuteAt = eventsFailedAt = commuteFailedAt = 0;
        placesFor = "";
        notifyListeners();
    }

    /** Null when the link answers with a calendar, else why not. Never logged: the link opens the calendar. */
    static String checkCalendar(String link) {
        try {
            return get(link).contains("BEGIN:VCALENDAR") ? null : Ui.tr("That link doesn’t open a calendar.");
        } catch (Exception e) {
            return Ui.tr("That link doesn’t open a calendar.");
        }
    }

    /** Null when TomTom takes the key and finds both addresses, else why not. */
    static String checkCommute(String key, String from, String to) {
        try {
            return geocode(from, key) == null ? Ui.trf("TomTom didn’t find “{address}”.", "address", from) : geocode(to, key) == null ? Ui.trf("TomTom didn’t find “{address}”.", "address", to) : null;
        } catch (Exception e) {
            return String.valueOf(e.getMessage()).matches("HTTP 40[13]") ? Ui.trf("{name} refused this key.", "name", "TomTom") : Ui.trf("Couldn’t reach {name}: {error}", "name", "TomTom", "error", Ui.why(e));
        }
    }

    private static String get(String url) throws IOException {
        return get(url, true);
    }

    /** TomTom's position of an address (the Commute card), or null when it finds none. */
    private static double[] geocode(String address, String key) throws Exception {
        return Glance.tomtomPosition(get("https://api.tomtom.com/search/2/geocode/"
                + URLEncoder.encode(address, "UTF-8").replace("+", "%20") + ".json?limit=1&key=" + key, false));
    }

    /** `follow`: false where the address carries a key (a redirect would take it along to another host). */
    private static String get(String url, boolean follow) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(follow);
        c.setConnectTimeout(6000);
        c.setReadTimeout(6000);
        c.setRequestProperty("User-Agent", "Welly");
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
                return out.toString(StandardCharsets.UTF_8.name());
            }
        } finally {
            c.disconnect();
        }
    }

    /**
     * Night at your location: from sunset to sunrise (like Apple's "Automatic" appearance: the light design darkens).
     * Uses the last weather fetched (it moves ~1 min a day); without data, 6:00 and 18:00.
     */
    boolean isNight(long now) {
        return isNight(Prefs.theme(), now, weather.sunrise, weather.sunset);
    }

    /** Night for anything drawn now: the wallpaper's own (Dark, Light), else the Theme and the sun. */
    static boolean darkNow(Context c) {
        return Wallpaper.dark(Prefs.wallpaper(), get(c).isNight(System.currentTimeMillis()));
    }

    /** The real sky, whatever the Theme says (Sleepy Welly's scene). */
    boolean sunDown(long now) {
        return isNight("auto", now, weather.sunrise, weather.sunset);
    }

    /** The same from what it depends on (SleepOverlay gets these in its Intent). */
    static boolean isNight(String theme, long now, long sunrise, long sunset) {
        if (theme.equals("dark")) return true;
        if (theme.equals("light")) return false;
        if (theme.startsWith("h")) {   // your own hours: dark from "h20"'s 8 PM until 7 AM
            java.util.Calendar at = java.util.Calendar.getInstance();
            at.setTimeInMillis(now);
            int hour = at.get(java.util.Calendar.HOUR_OF_DAY), from = Integer.parseInt(theme.substring(1));
            return hour >= from || hour < 7;
        }
        if (sunrise != 0 && sunset != 0) {   // instants, so a TV in the wrong time zone still follows the real sun
            long day = TimeCheck.sunriseOfDay(now, sunrise, sunset);
            return now < day || now >= TimeCheck.sunsetAfter(day, sunrise, sunset);
        }
        long t = Shaders.timeOfDay(now, 0);
        long rise = Shaders.timeOfDay(sunrise, 6 * 60 * 60_000L);
        long set = Shaders.timeOfDay(sunset, 18 * 60 * 60_000L);
        return t < rise || t >= set;
    }

    // MARK: - Formatting

    private static Locale locale() {
        return Ui.locale();
    }

    /** 4.15M · 580.4k · 21.0k · 1.04k · 5.61 (as short as possible; the dollar always with cents). */
    static String price(double v) {
        if (Double.isNaN(v)) return "—";
        if (v >= 1_000_000) return String.format(locale(), "%.2fM", v / 1_000_000);
        if (v >= 10_000) return String.format(locale(), "%.1fk", v / 1000);
        if (v >= 1000) return String.format(locale(), "%.2fk", v / 1000);
        return String.format(locale(), "%.2f", v);
    }

    /** 4.15M · 416.3k · 12.2k · 1.04k · 531 · 5.05: abbreviated, for the price row on the home screen. */
    static String compact(double v) {
        if (Double.isNaN(v)) return "—";
        if (v >= 1_000_000) return String.format(locale(), "%.2fM", v / 1_000_000);   // Bitcoin in rubles…
        if (v >= 10_000) return String.format(locale(), "%.1fk", v / 1000);
        if (v >= 1000) return String.format(locale(), "%.2fk", v / 1000);
        if (v >= 100) return String.format(locale(), "%.0f", v);
        return String.format(locale(), "%.2f", v);
    }

    /**
     * $108,234 · $185.20 · R$ 581.234 · 74 264 € (cents only below a thousand), in the configured currency, with the
     * symbol and spaces where the language puts them.
     */
    static String brl(double v) {
        String symbol = currencySymbol();
        if (Double.isNaN(v)) return symbol + "—";
        return Ui.once("brl", v, () -> {
            DecimalFormat f = (DecimalFormat) NumberFormat.getCurrencyInstance(locale());
            DecimalFormatSymbols s = f.getDecimalFormatSymbols();
            s.setCurrencySymbol(symbol.trim());   // our symbols: ICU would write "US$" outside the US
            f.setDecimalFormatSymbols(s);
            f.setMinimumFractionDigits(v >= 1000 ? 0 : 2);
            f.setMaximumFractionDigits(v >= 1000 ? 0 : 2);
            return f.format(v);
        });
    }

    /** The weather in words, from Open-Meteo's WMO code. */
    static String condition(int code, boolean day) {
        if (code < 0) return "";
        if (code == 0) return day ? Ui.tr("Clear") : Ui.tr("night|Clear");
        if (code == 1) return day ? Ui.tr("Mostly Sunny") : Ui.tr("Mostly Clear");
        if (code == 2) return Ui.tr("Partly Cloudy");
        if (code == 3) return Ui.tr("Cloudy");
        if (code == 45 || code == 48) return Ui.tr("Fog");
        if (code >= 51 && code <= 57) return Ui.tr("Drizzle");
        if (code == 65 || code == 67 || code == 82) return Ui.tr("Heavy Rain");
        if (code >= 71 && code <= 77 || code == 85 || code == 86) return Ui.tr("Snow");
        if (code >= 95) return Ui.tr("Thunderstorms");
        return Ui.tr("Rain");
    }

    /** "H:24°  L:15°" (in Portuguese, "Máx. 24°  Mín. 15°"), with the given space between the two. */
    static String highLow(Weather wx, String space) {
        return Ui.trf("H:{max}", "max", degrees(wx.max)) + space + Ui.trf("L:{min}", "min", degrees(wx.min));
    }

    private static String currencySymbol() {
        switch (inDollars ? "USD" : CURRENCY) {
            case "USD": return "$";
            case "BRL": return "R$ ";
            case "EUR": return "€";
            case "GBP": return "£";
            case "JPY": return "¥";
            default: return CURRENCY + " ";
        }
    }

    /** Celsius or Fahrenheit (config.properties "temperature": C, F, or auto = Fahrenheit in the US). */
    static String degrees(double v) {
        if (Double.isNaN(v)) return "—";
        return Math.round(fahrenheit() ? v * 9 / 5 + 32 : v) + "°";
    }

    /** Wind speed from Open-Meteo's km/h: "9 mph" with Fahrenheit, else "14 km/h". */
    static String wind(double kmh) {
        if (Double.isNaN(kmh)) return "—";
        return fahrenheit() ? Ui.trf("{n} mph", "n", Math.round(kmh * 0.621371)) : Ui.trf("{n} km/h", "n", Math.round(kmh));
    }

    static boolean fahrenheit() {
        String unit = Prefs.temperature();
        if (unit.equals("F")) return true;
        if (unit.equals("C")) return false;
        return "US".equals(Locale.getDefault().getCountry());
    }

    /** "+1.2%" / "−0.8%" (a real minus sign); "+1,2 %" in the languages that space the percent sign. */
    static String change(double v) {
        if (Double.isNaN(v)) return "";
        return Ui.once("change", v, () -> {
            NumberFormat f = NumberFormat.getPercentInstance(locale());
            f.setMinimumFractionDigits(1);
            f.setMaximumFractionDigits(1);
            return (v >= 0 ? "+" : "−") + f.format(Math.abs(v) / 100);
        });
    }

    static String hour(long at) {
        return Ui.hour(at);
    }

    /** "Seg", "Mon", "Lun", "Mo", "Пн": the short day of the week, capitalized and without the abbreviation's dot. */
    static String weekday(long at) {
        return Ui.once("weekday", at, () -> {
            String s = Ui.datePattern("format|EEE").format(at);
            if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
            return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(Ui.locale()) + s.substring(1);
        });
    }

    /** "Sunday", "domingo", "Sonntag": a day's full name, for TalkBack. */
    static String weekdayName(long at) {
        return Ui.once("weekdayName", at, () -> new SimpleDateFormat("EEEE", Ui.locale()).format(new java.util.Date(at)));
    }

    /** How long ago the data was fetched, if it's stale (no internet): "12 min ago". */
    static String staleness(long at, long every) {
        if (at == 0) return "";
        long age = System.currentTimeMillis() - at;
        if (age < every * 2) return "";
        long minutes = age / 60_000;
        return minutes < 60 ? Ui.trf("{n} min ago", "n", minutes) : Ui.trf("{n} h ago", "n", minutes / 60);
    }
}
