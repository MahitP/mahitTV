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
        {"laliga", "La Liga", "soccer/esp.1"},
        {"seriea", "Serie A", "soccer/ita.1"},
        {"bundesliga", "Bundesliga", "soccer/ger.1"},
        {"ucl", "Champions League", "soccer/uefa.champions"},
        {"ncaaf", "NCAA Football", "football/college-football"},
        {"ncaab", "NCAA Basketball", "basketball/mens-college-basketball"},
        {"wnba", "WNBA", "basketball/wnba"},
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

    /** Commute: TomTom's geocode answer's first position {lat, lon}, or null. Pure, for the test. */
    static double[] tomtomPosition(String json) throws org.json.JSONException {
        org.json.JSONArray r = new org.json.JSONObject(json).optJSONArray("results");
        org.json.JSONObject p = r == null || r.length() == 0 ? null : r.getJSONObject(0).optJSONObject("position");
        return p == null ? null : new double[] {p.getDouble("lat"), p.getDouble("lon")};
    }

    /** Commute: TomTom's route answer as {minutes now, minutes of it lost to traffic}, or null. Pure, for the test. */
    static int[] routeMinutes(String json) throws org.json.JSONException {
        org.json.JSONArray r = new org.json.JSONObject(json).optJSONArray("routes");
        org.json.JSONObject s = r == null || r.length() == 0 ? null : r.getJSONObject(0).optJSONObject("summary");
        if (s == null) return null;
        return new int[] {(int) Math.round(s.getInt("travelTimeInSeconds") / 60.0), (int) Math.round(s.optInt("trafficDelayInSeconds") / 60.0)};
    }

    /** Commute: the way back after noon (to where you live), the way there before. */
    static boolean commuteHome(int hour) {
        return hour >= 12;
    }

    /** One of your own cards (tools/card.py): a title, a value, a line under it, and whether a picture came with it. */
    static final class Custom {
        final String id, title, value, subtitle;
        final boolean picture;

        Custom(String id, String title, String value, String subtitle, boolean picture) {
            this.id = id;
            this.title = title;
            this.value = value;
            this.subtitle = subtitle;
            this.picture = picture;
        }
    }

    static final int CUSTOM_MAX = 8, CUSTOM_BYTES = 64 * 1024;

    /**
     * Your cards from cards.json ({"cards": [{"id", "title", "value", "subtitle", "image"}]}): at most CUSTOM_MAX, plain
     * text only (control characters dropped, each field cut to its length), a card needs an id and a title or a value.
     * Bad JSON: none. Pure, for the test; tools/card.py checks the same before it sends.
     */
    static java.util.List<Custom> customCards(String json) {
        java.util.List<Custom> out = new java.util.ArrayList<>();
        if (json == null || json.length() > CUSTOM_BYTES) return out;
        try {
            org.json.JSONArray a = new org.json.JSONObject(json).optJSONArray("cards");
            java.util.Set<String> ids = new java.util.HashSet<>();
            for (int i = 0; a != null && i < a.length() && out.size() < CUSTOM_MAX; i++) {
                org.json.JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                String id = o.optString("id", ""), title = plain(o.optString("title", ""), 40), value = plain(o.optString("value", ""), 24);
                if (!id.matches("[a-z0-9-]{1,40}") || title.isEmpty() || !ids.add(id)) continue;
                out.add(new Custom(id, title, value, plain(o.optString("subtitle", ""), 80), !o.optString("image", "").isEmpty()));
            }
        } catch (org.json.JSONException e) {
            out.clear();
        }
        return out;
    }

    /** One line of text: control characters (and line breaks) out, spaces squeezed, at most `max` characters. */
    static String plain(String s, int max) {
        String t = s.replaceAll("[\\p{Cc}\\p{Cf}]+", " ").replaceAll("\\s+", " ").trim();
        return t.length() <= max ? t : t.substring(0, max - 1).trim() + "…";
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

    // MARK: - Calendar (an iCal link sent with tools/send_key.py)

    /** One occurrence of a calendar event. */
    static final class Event {
        final long start;
        final boolean allDay;
        final String title;
        Event(long start, boolean allDay, String title) { this.start = start; this.allDay = allDay; this.title = title; }
    }

    /**
     * The events of an iCalendar file that are on from `now` until `until`, earliest first, at most `max`. Repeating
     * events are expanded for DAILY, WEEKLY (with BYDAY), MONTHLY and YEARLY with INTERVAL, UNTIL and COUNT, leaving out
     * EXDATE's days and the ones a RECURRENCE-ID event moved or cancelled (that event stands on its own).
     * shortcut: BYMONTHDAY/BYSETPOS are ignored, and a TZID Java doesn't know (Outlook's
     * Windows names) is read in the TV's zone; enough for a glance, a real iCal library if it ever shows wrong events.
     */
    static java.util.List<Event> icsEvents(String ics, long now, long until, java.util.TimeZone local, int max) {
        java.util.List<Event> out = new java.util.ArrayList<>();
        String[] lines = ics.replace("\r\n", "\n").replace('\r', '\n').replaceAll("\n[ \t]", "").split("\n");
        java.util.List<java.util.Map<String, String>> events = new java.util.ArrayList<>(), heads = new java.util.ArrayList<>();
        java.util.Map<String, java.util.Set<Long>> moved = new java.util.HashMap<>();   // UID → the instants changed
        java.util.Map<String, String> ev = null;
        java.util.Map<String, String> params = null;
        for (String line : lines) {
            if (line.equals("BEGIN:VEVENT")) { ev = new java.util.HashMap<>(); params = new java.util.HashMap<>(); continue; }
            if (ev == null) continue;
            if (line.equals("END:VEVENT")) {
                events.add(ev);
                heads.add(params);
                String id = ev.get("RECURRENCE-ID");
                if (id != null) {
                    Calendar was = parseIcsTime(id, zoneOf(params.get("RECURRENCE-ID"), id, local, id.length() == 8));
                    if (was != null) {
                        String uid = ev.containsKey("UID") ? ev.get("UID") : "";
                        if (!moved.containsKey(uid)) moved.put(uid, new java.util.HashSet<>());
                        moved.get(uid).add(was.getTimeInMillis());
                    }
                }
                ev = null;
                continue;
            }
            int colon = line.indexOf(':');
            if (colon < 0) continue;
            String head = line.substring(0, colon), value = line.substring(colon + 1);
            int semi = head.indexOf(';');
            String key = semi < 0 ? head : head.substring(0, semi);
            if (key.equals("EXDATE") && ev.containsKey(key)) {   // one line or many, each a list
                ev.put(key, ev.get(key) + "," + value);
            } else if (!ev.containsKey(key)) {
                ev.put(key, value);
                params.put(key, semi < 0 ? "" : head.substring(semi + 1));
            }
        }
        for (int i = 0; i < events.size(); i++) {
            java.util.Map<String, String> e = events.get(i);
            java.util.Set<Long> skip = new java.util.HashSet<>();
            if (e.containsKey("RRULE") && !e.containsKey("RECURRENCE-ID")) {
                java.util.Set<Long> m = moved.get(e.containsKey("UID") ? e.get("UID") : "");
                if (m != null) skip.addAll(m);
                if (e.containsKey("EXDATE")) {
                    for (String d : e.get("EXDATE").split(",")) {
                        Calendar x = parseIcsTime(d, zoneOf(heads.get(i).get("EXDATE"), d, local, d.length() == 8));
                        if (x != null) skip.add(x.getTimeInMillis());
                    }
                }
            }
            occurrences(e, heads.get(i), now, until, local, out, skip);
        }
        java.util.Collections.sort(out, (a, b) -> Long.compare(a.start, b.start));
        return out.size() > max ? new java.util.ArrayList<>(out.subList(0, max)) : out;
    }

    private static void occurrences(java.util.Map<String, String> ev, java.util.Map<String, String> params, long now, long until,
                                    java.util.TimeZone local, java.util.List<Event> out, java.util.Set<Long> skip) {
        String start = ev.get("DTSTART");
        if (start == null || "CANCELLED".equals(ev.get("STATUS"))) return;
        boolean allDay = start.length() == 8;
        java.util.TimeZone zone = zoneOf(params.get("DTSTART"), start, local, allDay);
        Calendar first = parseIcsTime(start, zone);
        if (first == null) return;
        long length = allDay ? 86_400_000L : 0;
        Calendar end = ev.containsKey("DTEND") ? parseIcsTime(ev.get("DTEND"), zoneOf(params.get("DTEND"), ev.get("DTEND"), local, allDay)) : null;
        if (end != null) length = Math.max(0, end.getTimeInMillis() - first.getTimeInMillis());
        String title = unescape(ev.containsKey("SUMMARY") ? ev.get("SUMMARY") : "");
        String rule = ev.get("RRULE");
        if (rule == null) {
            long at = first.getTimeInMillis();
            if (at < until && at + Math.max(length, 1) > now) out.add(new Event(at, allDay, title));
            return;
        }
        java.util.Map<String, String> r = new java.util.HashMap<>();
        for (String part : rule.split(";")) { int eq = part.indexOf('='); if (eq > 0) r.put(part.substring(0, eq), part.substring(eq + 1)); }
        String freq = r.get("FREQ");
        int interval = Math.max(1, parseInt(r.get("INTERVAL"), 1)), count = parseInt(r.get("COUNT"), Integer.MAX_VALUE);
        Calendar last = r.containsKey("UNTIL") ? parseIcsTime(r.get("UNTIL"), r.get("UNTIL").endsWith("Z") ? java.util.TimeZone.getTimeZone("UTC") : zone) : null;
        java.util.List<Integer> byDay = new java.util.ArrayList<>();
        if (r.containsKey("BYDAY")) {
            for (String d : r.get("BYDAY").split(",")) {
                int w = java.util.Arrays.asList("SU", "MO", "TU", "WE", "TH", "FR", "SA").indexOf(d.replaceAll("^[+-]?\\d+", ""));
                if (w >= 0) byDay.add(w + 1);
            }
        }
        if ("WEEKLY".equals(freq) && byDay.isEmpty()) byDay.add(first.get(Calendar.DAY_OF_WEEK));
        // Walk the days the window touches, in the event's zone, from a day before (an event still on from yesterday).
        Calendar day = Calendar.getInstance(zone);
        day.setTimeInMillis(now - Math.max(length, 86_400_000L));
        day.set(Calendar.HOUR_OF_DAY, first.get(Calendar.HOUR_OF_DAY));
        day.set(Calendar.MINUTE, first.get(Calendar.MINUTE));
        day.set(Calendar.SECOND, first.get(Calendar.SECOND));
        day.set(Calendar.MILLISECOND, 0);
        for (int guard = 0; guard < 400 && day.getTimeInMillis() < until; guard++, day.add(Calendar.DAY_OF_MONTH, 1)) {
            long at = day.getTimeInMillis();
            if (at < first.getTimeInMillis() || last != null && at > last.getTimeInMillis()) continue;
            long days = daysBetween(first, day);
            int index;
            if ("DAILY".equals(freq)) {
                if (days % interval != 0) continue;
                index = (int) (days / interval);
            } else if ("WEEKLY".equals(freq)) {
                long weeks = Math.floorDiv(days + (first.get(Calendar.DAY_OF_WEEK) - first.getFirstDayOfWeek() + 7) % 7, 7);
                if (weeks % interval != 0 || !byDay.contains(day.get(Calendar.DAY_OF_WEEK))) continue;
                index = (int) (weeks / interval) * byDay.size() + byDay.indexOf(day.get(Calendar.DAY_OF_WEEK));
            } else if ("MONTHLY".equals(freq)) {
                int months = (day.get(Calendar.YEAR) - first.get(Calendar.YEAR)) * 12 + day.get(Calendar.MONTH) - first.get(Calendar.MONTH);
                if (day.get(Calendar.DAY_OF_MONTH) != first.get(Calendar.DAY_OF_MONTH) || months % interval != 0) continue;
                index = months / interval;
            } else if ("YEARLY".equals(freq)) {
                int years = day.get(Calendar.YEAR) - first.get(Calendar.YEAR);
                if (day.get(Calendar.MONTH) != first.get(Calendar.MONTH) || day.get(Calendar.DAY_OF_MONTH) != first.get(Calendar.DAY_OF_MONTH)
                        || years % interval != 0) continue;
                index = years / interval;
            } else return;
            if (index >= count || at + Math.max(length, 1) <= now || skip.contains(at)) continue;
            out.add(new Event(at, allDay, title));
        }
    }

    private static long daysBetween(Calendar a, Calendar b) {
        long da = Math.floorDiv(a.getTimeInMillis() + a.getTimeZone().getOffset(a.getTimeInMillis()), 86_400_000L);
        long db = Math.floorDiv(b.getTimeInMillis() + b.getTimeZone().getOffset(b.getTimeInMillis()), 86_400_000L);
        return db - da;
    }

    private static java.util.TimeZone zoneOf(String params, String value, java.util.TimeZone local, boolean allDay) {
        if (value != null && value.endsWith("Z")) return java.util.TimeZone.getTimeZone("UTC");
        if (!allDay && params != null) {
            for (String p : params.split(";")) {
                if (!p.startsWith("TZID=")) continue;
                String id = p.substring(5).replace("\"", "");
                java.util.TimeZone z = java.util.TimeZone.getTimeZone(id);
                if (z.getID().equals(id)) return z;
            }
        }
        return local;
    }

    /** 20261209, 20261209T150000 or 20261209T150000Z in `zone`, or null. */
    private static Calendar parseIcsTime(String v, java.util.TimeZone zone) {
        if (v == null || !v.matches("\\d{8}(T\\d{6}Z?)?")) return null;
        Calendar c = Calendar.getInstance(zone);
        c.clear();
        c.set(Integer.parseInt(v.substring(0, 4)), Integer.parseInt(v.substring(4, 6)) - 1, Integer.parseInt(v.substring(6, 8)));
        if (v.length() > 8) {
            c.set(Calendar.HOUR_OF_DAY, Integer.parseInt(v.substring(9, 11)));
            c.set(Calendar.MINUTE, Integer.parseInt(v.substring(11, 13)));
            c.set(Calendar.SECOND, Integer.parseInt(v.substring(13, 15)));
        }
        return c;
    }

    private static String unescape(String s) {
        return s.replace("\\n", " ").replace("\\N", " ").replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\").trim();
    }

    private static int parseInt(String s, int fallback) {
        try { return s == null ? fallback : Integer.parseInt(s); } catch (NumberFormatException e) { return fallback; }
    }
}
