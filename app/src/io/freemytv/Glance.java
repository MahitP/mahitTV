package io.freemytv;

import java.util.Calendar;

/**
 * The Glance card's arithmetic (couch-tv's countdown, bins, moon, word and quote widgets): dates, the bin night, the
 * moon's phase and the day's word and quote. Pure (no Android), for tools/GlanceTest; GlanceView turns it into text.
 */
final class Glance {
    private Glance() {}

    /** Countdown targets (US dates for Mother's Day, Father's Day and Thanksgiving). */
    static final String[] COUNTDOWNS = {"newyear", "valentine", "easter", "mother", "father", "halloween", "thanksgiving", "christmas"};

    /** World clock cities: time zone ids, and their English names (translated where shown). */
    static final String[] ZONES = {"Europe/London", "Europe/Paris", "Europe/Berlin", "Europe/Moscow", "Asia/Dubai", "Asia/Kolkata",
            "Asia/Singapore", "Asia/Hong_Kong", "Asia/Tokyo", "Australia/Sydney", "Pacific/Auckland", "Pacific/Honolulu",
            "America/Los_Angeles", "America/Chicago", "America/New_York", "America/Sao_Paulo"};
    static final String[] CITIES = {"London", "Paris", "Berlin", "Moscow", "Dubai", "New Delhi", "Singapore", "Hong Kong", "Tokyo",
            "Sydney", "Auckland", "Honolulu", "Los Angeles", "Chicago", "New York", "São Paulo"};

    /** {month 1–12, day} of `which` in `year`. */
    static int[] date(String which, int year) {
        switch (which) {
            case "newyear": return new int[] {1, 1};
            case "valentine": return new int[] {2, 14};
            case "easter": return easter(year);
            case "mother": return new int[] {5, nthWeekday(year, 5, Calendar.SUNDAY, 2)};
            case "father": return new int[] {6, nthWeekday(year, 6, Calendar.SUNDAY, 3)};
            case "halloween": return new int[] {10, 31};
            case "thanksgiving": return new int[] {11, nthWeekday(year, 11, Calendar.THURSDAY, 4)};
            default: return new int[] {12, 25};
        }
    }

    /** Western Easter Sunday (the anonymous Gregorian algorithm). */
    static int[] easter(int y) {
        int a = y % 19, b = y / 100, c = y % 100, d = b / 4, e = b % 4, f = (b + 8) / 25, g = (b - f + 1) / 3;
        int h = (19 * a + b - d - g + 15) % 30, i = c / 4, k = c % 4, l = (32 + 2 * e + 2 * i - h - k) % 7;
        int m = (a + 11 * h + 22 * l) / 451, month = (h + l - 7 * m + 114) / 31, day = (h + l - 7 * m + 114) % 31 + 1;
        return new int[] {month, day};
    }

    /** The day of the month of the `n`th `weekday` (Calendar.SUNDAY…) of `month` (1–12). */
    static int nthWeekday(int year, int month, int weekday, int n) {
        Calendar c = Calendar.getInstance();
        c.clear();
        c.set(year, month - 1, 1);
        int first = c.get(Calendar.DAY_OF_WEEK);
        return 1 + (weekday - first + 7) % 7 + (n - 1) * 7;
    }

    /** Whole days from the date to the next `which` (0 on the day itself). */
    static int daysUntil(String which, int year, int month, int day) {
        long today = epochDay(year, month, day);
        int[] t = date(which, year);
        long target = epochDay(year, t[0], t[1]);
        if (target < today) {
            t = date(which, year + 1);
            target = epochDay(year + 1, t[0], t[1]);
        }
        return (int) (target - today);
    }

    /** Days since 1970-01-01 for a calendar date (proleptic Gregorian, no time zone). */
    static long epochDay(int y, int m, int d) {
        long yy = m <= 2 ? y - 1 : y;
        long era = (yy >= 0 ? yy : yy - 399) / 400, yoe = yy - era * 400;
        long doy = (153 * (m + (m > 2 ? -3 : 9)) + 2) / 5 + d - 1, doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
        return era * 146097 + doe - 719468;
    }

    /** Days from weekday `today` to bin night `bin` (both Calendar.SUNDAY…): 0 tonight, 1 tomorrow night. */
    static int binDays(int bin, int today) {
        return (bin - today + 7) % 7;
    }

    /** The Sunday-started week an epoch day falls in. */
    static long week(long epochDay) {
        return Math.floorDiv(epochDay + 4, 7);   // 1970-01-01 was a Thursday
    }

    /** Whether recycling goes out on the bin night of epoch day `binDay`, every other week counted from week `anchor`. */
    static boolean recycling(long anchor, long binDay) {
        return Math.floorMod(week(binDay) - anchor, 2) == 0;
    }

    static final double SYNODIC = 29.530588853;
    private static final long NEW_MOON = 947182440000L;   // 2000-01-06 18:14 UTC

    /** The moon's age in days, 0 to 29.53 (0 new, about 14.77 full). */
    static double moonAge(long ms) {
        double days = (ms - NEW_MOON) / 86_400_000.0;
        return ((days % SYNODIC) + SYNODIC) % SYNODIC;
    }

    /** 0 new, 1 waxing crescent, 2 first quarter, 3 waxing gibbous, 4 full, 5 waning gibbous, 6 last quarter, 7 waning crescent. */
    static int moonPhase(double age) {
        return (int) Math.floor(age / SYNODIC * 8 + 0.5) % 8;
    }

    /** Whole days until the next full moon (0 within a day of it). */
    static int daysToFull(double age) {
        double half = SYNODIC / 2, to = half - age;
        if (to < -0.5) to += SYNODIC;
        return (int) Math.max(0, Math.round(to));
    }

    /** Today's entry of a list of `n`, the same all day and a new one each day. */
    static int ofDay(long epochDay, int n) {
        return (int) Math.floorMod(epochDay * 7 + 3, (long) n);
    }

    /** UV level: 0 low (under 3), 1 moderate, 2 high (6–7), 3 very high (8–10), 4 extreme (11+). */
    static int uvLevel(double uv) {
        long u = Math.round(uv);
        return u < 3 ? 0 : u < 6 ? 1 : u < 8 ? 2 : u < 11 ? 3 : 4;
    }

    /** Headlines: the feeds offered, as {value, name, RSS address}. */
    static final String[][] NEWS = {
        {"bbc", "BBC World", "https://feeds.bbci.co.uk/news/world/rss.xml"},
        {"npr", "NPR News", "https://feeds.npr.org/1001/rss.xml"},
        {"guardian", "The Guardian US", "https://www.theguardian.com/us-news/rss"},
    };

    /** Scores: the leagues offered, as {value, name, ESPN's sport/league path}. */
    static final String[][] LEAGUES = {
        {"nfl", "NFL", "football/nfl"}, {"nba", "NBA", "basketball/nba"}, {"mlb", "MLB", "baseball/mlb"},
        {"nhl", "NHL", "hockey/nhl"}, {"epl", "Premier League", "soccer/eng.1"}, {"mls", "MLS", "soccer/usa.1"},
    };

    /** The row of NEWS or LEAGUES whose value is `v`, or null. */
    static String[] choice(String[][] all, String v) {
        for (String[] c : all) if (c[0].equals(v)) return c;
        return null;
    }

    private static final java.util.regex.Pattern ITEM_TITLE = java.util.regex.Pattern.compile(
            "<item\\b.*?<title>\\s*(?:<!\\[CDATA\\[(.*?)\\]\\]>|(.*?))\\s*</title>", java.util.regex.Pattern.DOTALL);

    /** An RSS feed's first `max` item titles, entities decoded. Pure, for the test. */
    static java.util.List<String> rssTitles(String xml, int max) {
        java.util.List<String> out = new java.util.ArrayList<>();
        java.util.regex.Matcher m = ITEM_TITLE.matcher(xml);
        while (out.size() < max && m.find()) {
            String t = m.group(1) != null ? m.group(1) : m.group(2).replace("&lt;", "<").replace("&gt;", ">")
                    .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&amp;", "&");
            t = t.replaceAll("\\s+", " ").trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    /** US AQI category: 0 good (0–50), 1 moderate, 2 unhealthy for sensitive groups, 3 unhealthy, 4 very unhealthy, 5 hazardous. */
    static int aqiLevel(int aqi) {
        return aqi <= 50 ? 0 : aqi <= 100 ? 1 : aqi <= 150 ? 2 : aqi <= 200 ? 3 : aqi <= 300 ? 4 : 5;
    }

    /** The first of the next `hours` hourly chances of rain (%) at or over `likely`, or -1. */
    static int rainSoon(java.util.List<Integer> chances, int hours, int likely) {
        for (int i = 0; i < Math.min(hours, chances.size()); i++) if (chances.get(i) >= likely) return i;
        return -1;
    }

    /** Whether a WMO weather code is rain, showers or a thunderstorm. */
    static boolean raining(int code) {
        return code >= 51 && code <= 67 || code >= 80 && code <= 82 || code >= 95;
    }

    /** Candle lighting: 18 minutes before Friday's sunset. Havdalah: 42 minutes after Saturday's (a common custom). */
    static final long CANDLES_MS = 18 * 60_000L, HAVDALAH_MS = 42 * 60_000L;

    /**
     * This week's Shabbat from the forecast's days: {candle lighting, havdalah} in epoch ms, the first whose havdalah
     * is still ahead, or null when the forecast doesn't reach it.
     */
    static long[] shabbat(long now, java.util.List<Integer> weekday, java.util.List<Long> sunsets) {
        for (int i = 0; i + 1 < Math.min(weekday.size(), sunsets.size()); i++) {
            if (weekday.get(i) != java.util.Calendar.FRIDAY || weekday.get(i + 1) != java.util.Calendar.SATURDAY) continue;
            long end = sunsets.get(i + 1) + HAVDALAH_MS;
            if (end > now) return new long[] {sunsets.get(i) - CANDLES_MS, end};
        }
        return null;
    }

    /** The next sunrise or sunset after now: {at, 1 for a sunrise / 0 for a sunset}, or null. */
    static long[] nextSun(long now, java.util.List<Long> rises, java.util.List<Long> sets) {
        for (int i = 0; i < Math.min(rises.size(), sets.size()); i++) {
            if (rises.get(i) > now) return new long[] {rises.get(i), 1};
            if (sets.get(i) > now) return new long[] {sets.get(i), 0};
        }
        return null;
    }

    /** Batteries: the levels to show, lowest first, at most `max`; unknown (-1) ones left out. Pure, for the test. */
    static int[] lowestFirst(int[] levels, int max) {
        int[] known = java.util.Arrays.stream(levels).filter(l -> l >= 0 && l <= 100).sorted().toArray();
        return java.util.Arrays.copyOf(known, Math.min(max, known.length));
    }

    /** The greeting's part of the day for an hour 0–23: 0 morning (5–11), 1 afternoon (12–17), 2 evening. */
    static int partOfDay(int hour) {
        return hour >= 5 && hour < 12 ? 0 : hour >= 12 && hour < 18 ? 1 : 2;
    }

    /** Word, part of speech, meaning. Written for mahitTV. */
    static final String[][] WORDS = {
        {"Petrichor", "noun", "the earthy smell after rain falls on dry ground"},
        {"Serendipity", "noun", "finding something good without looking for it"},
        {"Ephemeral", "adjective", "lasting a very short time"},
        {"Luminous", "adjective", "giving off a soft, steady light"},
        {"Halcyon", "adjective", "calm, peaceful and happy, often of times past"},
        {"Sonder", "noun", "the feeling that every stranger has a life as full as yours"},
        {"Mellifluous", "adjective", "sweet and smooth to hear"},
        {"Quixotic", "adjective", "hopeful and idealistic beyond what is practical"},
        {"Sanguine", "adjective", "cheerful and confident, even when things are hard"},
        {"Eloquent", "adjective", "speaking or writing clearly and movingly"},
        {"Resilient", "adjective", "able to recover quickly from difficulty"},
        {"Wanderlust", "noun", "a strong wish to travel"},
        {"Solace", "noun", "comfort in a sad or worrying time"},
        {"Ebullient", "adjective", "full of energy and excitement"},
        {"Penumbra", "noun", "the partly shaded edge of a shadow"},
        {"Lucid", "adjective", "clear and easy to understand"},
        {"Vellichor", "noun", "the quiet charm of a used bookshop"},
        {"Effervescent", "adjective", "bubbly, lively and enthusiastic"},
        {"Aplomb", "noun", "calm self-confidence under pressure"},
        {"Gossamer", "noun", "something very light, thin and delicate"},
        {"Nostalgia", "noun", "a fond longing for the past"},
        {"Tenacious", "adjective", "holding on firmly; not giving up"},
        {"Zenith", "noun", "the highest point of something"},
        {"Candor", "noun", "honesty that is open and direct"},
        {"Ineffable", "adjective", "too great to be put into words"},
        {"Verdant", "adjective", "green with grass or plants"},
        {"Brevity", "noun", "using few words; shortness"},
        {"Cascade", "noun", "a small waterfall, or a rush of things one after another"},
        {"Diligent", "adjective", "careful and hard-working"},
        {"Euphoria", "noun", "a feeling of intense happiness"},
        {"Felicity", "noun", "great happiness, or a well-chosen phrase"},
        {"Gregarious", "adjective", "fond of company; sociable"},
        {"Hiraeth", "noun", "a longing for a home you can't go back to"},
        {"Idyllic", "adjective", "extremely happy, peaceful or picturesque"},
        {"Jubilant", "adjective", "feeling or showing great joy"},
        {"Kinetic", "adjective", "relating to motion"},
        {"Labyrinth", "noun", "a complicated network of paths"},
        {"Meander", "verb", "to follow a winding course"},
        {"Nebula", "noun", "a cloud of gas and dust in space"},
        {"Oblivion", "noun", "the state of being unaware or forgotten"},
        {"Panacea", "noun", "a cure for every problem"},
        {"Quintessential", "adjective", "the most perfect example of something"},
        {"Reverie", "noun", "a pleasant daydream"},
        {"Saunter", "verb", "to walk in a slow, relaxed way"},
        {"Tranquil", "adjective", "free from disturbance; calm"},
        {"Ubiquitous", "adjective", "found everywhere"},
        {"Vivacious", "adjective", "attractively lively"},
        {"Whimsical", "adjective", "playfully quaint or fanciful"},
        {"Onomatopoeia", "noun", "a word that sounds like what it names, like buzz"},
        {"Zephyr", "noun", "a soft, gentle breeze"},
    };

    /** Short lines from authors long in the public domain, and proverbs: quote, author. */
    static final String[][] QUOTES = {
        {"Well begun is half done.", "Aristotle"},
        {"The journey of a thousand miles begins with a single step.", "Lao Tzu"},
        {"It does not matter how slowly you go as long as you do not stop.", "Confucius"},
        {"Luck is what happens when preparation meets opportunity.", "Seneca"},
        {"Whatever you are, be a good one.", "Abraham Lincoln"},
        {"Act as if what you do makes a difference. It does.", "William James"},
        {"Do what you can, with what you have, where you are.", "Theodore Roosevelt"},
        {"Knowing is not enough; we must apply.", "Johann Wolfgang von Goethe"},
        {"Write it on your heart that every day is the best day in the year.", "Ralph Waldo Emerson"},
        {"Go confidently in the direction of your dreams.", "Henry David Thoreau"},
        {"The secret of getting ahead is getting started.", "Mark Twain"},
        {"Well done is better than well said.", "Benjamin Franklin"},
        {"Very little is needed to make a happy life.", "Marcus Aurelius"},
        {"Patience is bitter, but its fruit is sweet.", "Aristotle"},
        {"He who has a why to live can bear almost any how.", "Friedrich Nietzsche"},
        {"Simplicity is the ultimate sophistication.", "Leonardo da Vinci"},
        {"The only true wisdom is in knowing you know nothing.", "Socrates"},
        {"Keep your face always toward the sunshine.", "Walt Whitman"},
        {"Nothing is impossible to a willing heart.", "John Heywood"},
        {"Life is really simple, but we insist on making it complicated.", "Confucius"},
        {"Great things are done by a series of small things brought together.", "Vincent van Gogh"},
        {"Adopt the pace of nature: her secret is patience.", "Ralph Waldo Emerson"},
        {"A smooth sea never made a skilled sailor.", "English proverb"},
        {"Energy and persistence conquer all things.", "Benjamin Franklin"},
        {"The best time to plant a tree was twenty years ago. The next best time is now.", "Chinese proverb"},
        {"Dwell on the beauty of life.", "Marcus Aurelius"},
        {"The mind is everything. What you think you become.", "Buddha"},
        {"Quality is not an act, it is a habit.", "Aristotle"},
        {"No act of kindness, no matter how small, is ever wasted.", "Aesop"},
        {"Be not afraid of going slowly; be afraid only of standing still.", "Chinese proverb"},
    };
}
