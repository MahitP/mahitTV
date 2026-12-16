package dev.mahit.tv;

import android.content.Context;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Facts Welly looks up on the TV itself, by topic (docs/superpowers/specs/2026-12-15-welly-ai-design.md §3), so a question
 * sends only what it needs and the prompt stays short. Read only, no new network calls: what a widget fetches is known
 * only while that widget is on. Who may ask for what is WellyRules'. On Welly's thread.
 */
final class WellyKnow {
    /** Topic, then what it holds (for the model). */
    private static final String[][] TOPICS = {
            {"now", "time, date, holiday, light or dark outside, sleep timer, background sound, headphones, controller, remote and battery levels"},
            {"playing", "what's playing, how far in, minutes left, when it ends"},
            {"house", "which lights are on, smart home, other TVs, profiles, who's watching, photos"},
            {"tv", "model, storage, memory, network, volume and brightness"},
            {"apps", "every app here and which are locked"},
            {"recent_apps", "apps opened lately"},
            {"network", "Wi-Fi or cable, online or not"},
            {"unavailable", "what doesn't work on this TV and why (greyed-out settings)"},
            {"health", "crashes, speed, what's unavailable"},
            {"updates", "Welly's version and updates"},
            {"how_to", "how to do things on this TV"},
            {"screen_time", "today's time in each app"},
            {"notifications", "reminders, doorbell, updates, low batteries"},
            {"weather", "the week, rain soon, UV, air quality, sunrise, sunset, moon"},
            {"headlines", "the news"},
            {"calendar", "the next events"},
            {"commute", "the drive now"},
            {"holidays", "days until holidays, bin night"},
            {"prices", "Bitcoin and other coins"},
            {"my_shows", "the shows and films this person is in the middle of"},
            {"about_me", "what they told you"},
            {"watched", "what this person watched, by month, the last year (\"what did I watch in October?\")"},
            {"did", "what you did for them in the last hour"},
            {"help", "what you can and can't do for this person, and where your brain runs"},
    };

    private final WellyTools tools;
    private final ProfileManager.Profile who;
    private final Context context;

    WellyKnow(WellyTools tools, ProfileManager.Profile who) {
        this.tools = tools;
        this.who = who;
        context = tools.context;
    }

    /** The topics this role may ask for, as the model reads them. */
    static String topics(String role) {
        StringBuilder s = new StringBuilder();
        for (String[] t : TOPICS) {
            if (WellyRules.allow(role, "know", Collections.singletonMap("topic", t[0])).allow != WellyRules.YES) continue;
            s.append(s.length() == 0 ? "" : "; ").append(t[0]).append(" (").append(t[1]).append(')');
        }
        return s.append('.').toString();
    }

    WellyTools.Result about(String topic) throws Exception {
        switch (topic) {
            case "now": return now();
            case "playing": return playing();
            case "house": return house();
            case "tv":
            case "network": return tools.run("tv_status", new JSONObject());
            case "apps": return apps();
            case "recent_apps": return tools.setting("tv_recents", new JSONObject());
            case "unavailable": return unavailable();
            case "health": return tools.setting("tv_diagnose", new JSONObject());
            case "updates": return tools.setting("tv_updates", new JSONObject());
            case "how_to": return new WellyTools.Result(new JSONObject().put("how_to", Tips.prompt()).toString());
            case "screen_time": return tools.setting("tv_screen_time", new JSONObject());
            case "notifications": return tools.setting("tv_notifications", new JSONObject());
            case "weather": return weather();
            case "headlines": return headlines();
            case "calendar": return calendar();
            case "commute": return commute();
            case "holidays": return holidays();
            case "prices": return prices();
            case "my_shows": return myShows();
            case "about_me": return aboutMe();
            case "watched": return watched();
            case "did": return did();
            case "help": return help();
            default: return WellyTools.error("topics: " + topics(who.role));
        }
    }

    private static String clock(long at) {
        return new SimpleDateFormat("h:mm a", Locale.US).format(new Date(at));
    }

    private static WellyTools.Result off(String widget) {
        return WellyTools.error("the " + widget + " widget is off, so this isn't known; it's in Settings › Widgets");
    }

    private WellyTools.Result now() throws JSONException {
        long at = System.currentTimeMillis();
        Calendar c = Calendar.getInstance();
        int day = c.get(Calendar.DAY_OF_WEEK);
        JSONObject o = new JSONObject().put("time", clock(at)).put("date", new SimpleDateFormat("EEEE d MMMM yyyy", Locale.US).format(new Date(at)))
                .put("weekend", day == Calendar.SATURDAY || day == Calendar.SUNDAY).put("dark_outside", HomeData.get(context).sunDown(at))
                .put("sleep_timer_minutes_left", SleepTimer.minutesLeft(context)).put("background_sound", Soundscape.current())
                .put("reminders_waiting", Reminders.read(context).size());
        JSONArray holidays = new JSONArray();
        for (String h : Glance.COUNTDOWNS) if (days(h, c) == 0) holidays.put(h);
        if (holidays.length() > 0) o.put("today_is", holidays);
        String pods = AirPods.connected(context.getSystemService(AudioManager.class));
        if (pods != null) o.put("headphones", pods);
        List<String> names = new ArrayList<>();
        List<Integer> levels = new ArrayList<>();
        GlanceView.readBatteries(context, names, levels);
        JSONObject batteries = new JSONObject();
        for (int i = 0; i < names.size(); i++) batteries.put(names.get(i), levels.get(i) + "%");
        o.put("batteries", names.isEmpty() ? "no connected remote or headphones reports one" : batteries);
        for (int id : android.view.InputDevice.getDeviceIds()) {
            android.view.InputDevice d = android.view.InputDevice.getDevice(id);
            if (d != null && !d.isVirtual() && d.supportsSource(android.view.InputDevice.SOURCE_GAMEPAD)
                    && d.supportsSource(android.view.InputDevice.SOURCE_JOYSTICK)) o.put("game_controller", d.getName());
        }
        int limit = AppLock.kids(context) ? AppLock.dailyLimit(context) : 0;
        if (limit > 0 && ScreenTime.allowed(context)) {
            long used = 0;
            for (ScreenTime.Entry e : ScreenTime.today(context)) used += e.ms;
            o.put("minutes_of_tv_left_today", Math.max(0, limit - used / 60_000));
        }
        WellyTools.Result r = new WellyTools.Result(o.toString());
        r.say = Ui.hour(at) + " · " + java.text.DateFormat.getDateInstance(java.text.DateFormat.FULL, Ui.locale()).format(new Date(at));
        return r;
    }

    private WellyTools.Result playing() throws Exception {
        WellyTools.Result r = tools.run("whats_playing", new JSONObject());
        if (r.failed || r.cards.isEmpty()) return r;
        MediaController mc = tools.session();
        MediaMetadata m = mc == null ? null : mc.getMetadata();
        long length = m == null ? 0 : m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        long at = mc == null ? -1 : WellyTools.position(mc.getPlaybackState(), android.os.SystemClock.elapsedRealtime());
        JSONObject o = new JSONObject(r.json);
        if (length <= 0 || at < 0 || at > length) {
            r.json = o.put("note", "this app doesn't say how long it is or how far in").toString();
            return r;
        }
        long left = length - at, ends = System.currentTimeMillis() + left;
        r.json = o.put("minutes_in", at / 60_000).put("minutes_left", (left + 59_999) / 60_000).put("ends_at", clock(ends)).toString();
        r.say = Ui.trf("It ends at {time}, in {n} min.", "time", Ui.hour(ends), "n", (left + 59_999) / 60_000);
        return r;
    }

    private WellyTools.Result house() throws Exception {
        JSONObject o = new JSONObject();
        JSONArray lights = new JSONObject(tools.run("lights_state", new JSONObject()).json).optJSONArray("lights");
        o.put("lights", lights == null || lights.length() == 0 ? "none set up" : lights);
        o.put("lights_dim", "no: they only go on and off");
        o.put("smart_home", HomeAssistant.offered() && HomeAssistant.hasEntities() ? "Home Assistant: the home tool lists it" : "Home Assistant isn't set up, so no AC or doorbell");
        JSONArray tvs = new JSONArray();
        for (MoveTv.Target t : MoveTv.targets(Secrets.get(context, MoveTv.SECRET))) tvs.put(t.name);   // the name only: the rest is a key
        o.put("other_tvs", tvs);
        JSONArray people = new JSONArray();
        for (ProfileManager.Profile p : ProfileManager.all(context)) people.put(p.name + (p.id.equals(who.id) ? " (watching now)" : ""));
        o.put("profiles", people).put("my_photos", Photos.count(context));
        return new WellyTools.Result(o.toString());
    }

    private WellyTools.Result apps() throws JSONException {
        JSONArray open = new JSONArray(), locked = new JSONArray();
        for (String[] a : HomeApps.launchable(context)) {
            if (!AppLock.shown(context, a[0])) continue;
            (AppLock.needs(context, HomeApps.app(a[0], a[1])) ? locked : open).put(a[1]);
        }
        return new WellyTools.Result(new JSONObject().put("apps", open).put("locked_with_a_passcode", locked).toString());
    }

    private WellyTools.Result unavailable() throws JSONException {
        JSONObject o = new JSONObject();
        for (String need : new String[] {Capabilities.NEED_ADB, Capabilities.NEED_REMOTE_BUTTONS, Capabilities.NEED_LISTENER,
                Capabilities.NEED_OVERLAY, Capabilities.NEED_LIVE_TV, Capabilities.NEED_SWITCH, Capabilities.NEED_PHONE_REMOTE}) {
            String why = Capabilities.missing(context, need);
            if (why != null) o.put(need, why);
        }
        return new WellyTools.Result(new JSONObject().put("unavailable", o.length() == 0 ? "everything works here" : o).toString());
    }

    private WellyTools.Result weather() throws JSONException {
        HomeData data = HomeData.get(context);
        HomeData.Weather w = data.weather;
        if (Double.isNaN(w.temp)) return WellyTools.error("no forecast yet");
        long now = System.currentTimeMillis();
        JSONArray days = new JSONArray();
        for (int i = 0; i < w.week.size(); i++) {
            days.put(new SimpleDateFormat("EEE", Locale.US).format(new Date(w.week.get(i))) + ": " + HomeData.condition(w.weekCode.get(i), true) + ", "
                    + HomeData.degrees(w.weekMax.get(i)) + " / " + HomeData.degrees(w.weekMin.get(i))
                    + (w.weekRain.get(i) >= 0 ? ", rain " + w.weekRain.get(i) + "%" : ""));
        }
        JSONObject o = new JSONObject().put("now", HomeData.degrees(w.temp) + ", " + HomeData.condition(w.code, w.isDay))
                .put("days_from_today", days).put("wind", HomeData.wind(w.wind));
        if (w.humidity >= 0) o.put("humidity", w.humidity + "%");
        int soon = Glance.rainSoon(w.hour24Rain, 12, 50);
        String rain = Glance.raining(w.code) ? "now" : soon >= 0 && soon < w.hours24.size() ? "likely from " + clock(w.hours24.get(soon)) : "not in the next 12 hours";
        o.put("rain", rain);
        if (!Double.isNaN(w.uv)) o.put("uv", Math.round(w.uv) + " (" + GlanceView.uvName(Glance.uvLevel(w.uv)) + ")");
        if (data.aqi >= 0) o.put("air_quality", data.aqi + " (" + GlanceView.aqiName(Glance.aqiLevel(data.aqi)) + ")");
        if (w.sunrise > 0) o.put("sunrise", clock(w.sunrise)).put("sunset", clock(w.sunset));
        double age = Glance.moonAge(now);
        o.put("moon", GlanceView.moonName(Glance.moonPhase(age))).put("days_to_full_moon", Glance.daysToFull(age));
        WellyTools.Result r = new WellyTools.Result(o.toString());
        r.say = Glance.raining(w.code) ? Ui.tr("Raining now") + "." : soon >= 0 && soon < w.hours24.size()
                ? Ui.trf("Rain is likely from {time}.", "time", Ui.hour(w.hours24.get(soon))) : Ui.tr("No rain soon") + ".";
        if (w.week.size() > 1) {
            r.say += " " + Ui.trf("Tomorrow: {sky}, {high} / {low}.", "sky", HomeData.condition(w.weekCode.get(1), true),
                    "high", HomeData.degrees(w.weekMax.get(1)), "low", HomeData.degrees(w.weekMin.get(1)));
        }
        return r;
    }

    private WellyTools.Result headlines() throws JSONException {
        String[] feed = Glance.choice(Glance.NEWS, Prefs.glanceNews());
        List<String> l = HomeData.get(context).headlines;
        if (feed == null) return off("Headlines");
        if (l.isEmpty()) return WellyTools.error("no headlines yet");
        return new WellyTools.Result(new JSONObject().put("from", feed[1]).put("headlines", new JSONArray(l)).toString());
    }

    private WellyTools.Result calendar() throws JSONException {
        if (!Prefs.glanceCalendar()) return off("Calendar");
        JSONArray out = new JSONArray();
        for (Glance.Event e : HomeData.get(context).events) {
            out.put(new SimpleDateFormat(e.allDay ? "EEE d MMM" : "EEE d MMM, h:mm a", Locale.US).format(new Date(e.start)) + ": " + e.title);
        }
        return new WellyTools.Result(new JSONObject().put("next_events", out.length() == 0 ? "none" : out).toString());
    }

    private WellyTools.Result commute() throws JSONException {
        if (!Prefs.glanceCommute()) return off("Commute");
        int[] c = HomeData.get(context).commute;
        if (c == null) return WellyTools.error("the drive isn't known now");
        return new WellyTools.Result(new JSONObject().put("to", HomeData.get(context).commuteHome ? "home" : "work").put("minutes", c[0])
                .put("minutes_lost_to_traffic", c[1]).toString());
    }

    private static int days(String holiday, Calendar c) {
        return Glance.daysUntil(holiday, c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    private WellyTools.Result holidays() throws JSONException {
        Calendar c = Calendar.getInstance();
        JSONObject until = new JSONObject();
        for (String h : Glance.COUNTDOWNS) until.put(h, days(h, c));
        JSONObject o = new JSONObject().put("days_until", until);
        String bins = Prefs.glanceBins();
        if (bins.matches("[1-7]")) {
            int in = Glance.binDays(Integer.parseInt(bins), c.get(Calendar.DAY_OF_WEEK));
            long today = Glance.epochDay(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
            o.put("bin_night_in_days", in).put("recycling_too", !Prefs.glanceRecycle() || Glance.recycling(Prefs.glanceRecycleWeek(), today + in));
        }
        return new WellyTools.Result(o.toString());
    }

    private WellyTools.Result prices() throws JSONException {
        HomeData d = HomeData.get(context);
        JSONObject o = new JSONObject();
        for (int i : HomeData.active()) {
            if (!Double.isNaN(d.prices[i])) o.put(HomeData.coinName(i), HomeData.brl(d.prices[i]) + " (" + HomeData.change(d.changes[i]) + " today)");
        }
        if (!Prefs.quotes() || o.length() == 0) return WellyTools.error("prices aren't shown on this TV; they're in Settings");
        return new WellyTools.Result(o.toString());
    }

    /** From this profile's own log only: Android's Watch Next is the whole TV's, so it only adds to titles already there. */
    private WellyTools.Result myShows() throws JSONException {
        List<WatchNext.Item> next = WatchNext.allowed(context) ? WatchNext.load(context) : new ArrayList<>();
        JSONArray out = new JSONArray();
        for (WatchLog.Entry e : WatchLog.list(context)) {
            if (e.hidden || e.title.isEmpty() || out.length() >= 10) continue;
            JSONObject o = new JSONObject().put("title", e.title).put("app", e.app).put("kind", e.kind);
            if (e.duration > 0) o.put("percent_watched", Math.round(e.progress() * 100));
            for (WatchNext.Item n : next) {
                if (!n.title.equalsIgnoreCase(e.title) || !n.pkg.equals(e.pkg)) continue;
                if (n.episode != null) o.put("episode", n.episode);
                if (n.minutesLeft() > 0) o.put("minutes_left", n.minutesLeft());
                break;
            }
            out.put(o);
        }
        WellyTools.Result r = new WellyTools.Result(new JSONObject().put("titles", out).toString());
        if (out.length() == 0) r.say = Ui.tr("Nothing yet.");
        return r;
    }

    private WellyTools.Result aboutMe() throws JSONException {
        WellyMemory m = tools.memory;
        List<String> facts = m == null ? new ArrayList<>() : m.facts();
        String guess = Taste.of(m, System.currentTimeMillis()).line();
        WellyTools.Result r = new WellyTools.Result(new JSONObject().put("they_told_you", new JSONArray(facts))
                .put("you_picked_up_from_how_they_talk", new JSONArray(m == null ? new ArrayList<String>() : m.noticed(40)))
                .put("your_guess_from_what_they_watched", guess.isEmpty() ? "nothing clear yet" : guess)
                .put("titles_in_their_diary", m == null ? 0 : m.diary().size())
                .put("learning_from_what_they_watch", m != null && m.learning(System.currentTimeMillis()))
                .put("note", "Settings › Welly lists it all (What Welly Remembers, What Welly Noticed) and deletes any of it. Tell it as a friend would, not as a list; a guess is only a guess, say so").toString());
        StringBuilder list = new StringBuilder();
        for (int i = Math.max(0, facts.size() - 5); i < facts.size(); i++) list.append(list.length() == 0 ? "" : "; ").append(facts.get(i));
        r.say = facts.isEmpty() ? Ui.tr("You haven’t told me anything yet.") : Ui.trf("You told me: {list}", "list", list);
        return r;
    }

    /** Their diary by month, newest first: titles only, at most 150. Imported history has no dates, so it's only counted. */
    private WellyTools.Result watched() throws JSONException {
        WellyMemory m = tools.memory;
        List<WellyMemory.Seen> diary = m == null ? new ArrayList<WellyMemory.Seen>() : m.diary();
        java.text.SimpleDateFormat month = new java.text.SimpleDateFormat("yyyy-MM", Locale.ROOT);
        Map<String, JSONArray> by = new java.util.TreeMap<>(java.util.Collections.reverseOrder());
        int listed = 0, imported = 0;
        for (WellyMemory.Seen s : diary) {
            if (s.imported) {
                imported++;
                continue;
            }
            if (s.at <= 0 || listed >= 150) continue;
            String k = month.format(s.at);
            if (!by.containsKey(k)) by.put(k, new JSONArray());
            by.get(k).put(s.title + (s.part >= Taste.FINISHED ? "" : s.part >= 0 ? " (part of it)" : ""));
            listed++;
        }
        JSONObject months = new JSONObject();
        for (Map.Entry<String, JSONArray> e : by.entrySet()) months.put(e.getKey(), e.getValue());
        WellyTools.Result r = new WellyTools.Result(new JSONObject().put("by_month", months).put("imported_without_dates", imported)
                .put("note", "only what was watched on this TV or opened from Welly; apps that don't report aren't in it").toString());
        r.say = listed == 0 ? Ui.tr("Nothing yet.") : Ui.tr("Here’s what I found.");
        return r;
    }

    private WellyTools.Result did() throws JSONException {
        List<String> l = tools.did(who);
        WellyTools.Result r = new WellyTools.Result(new JSONObject().put("last_hour_newest_first", new JSONArray(l)).toString());
        r.say = l.isEmpty() ? Ui.tr("I haven’t changed anything in the last hour.") : android.text.TextUtils.join(" ", l);
        return r;
    }

    private WellyTools.Result help() throws JSONException {
        JSONArray no = new JSONArray();
        for (Map.Entry<String, String> t : WellyRules.cannot(who.role).entrySet()) no.put(t.getKey() + " (" + t.getValue() + ")");
        WellyTools.Result r = new WellyTools.Result(new JSONObject().put("can_use", new JSONArray(WellyRules.tools(who.role))).put("not_for_this_profile", no)
                .put("brain", WellyBrain.where(context, who)).put("never", "see the picture, hear who's talking, know what plays inside an app "
                + "that doesn't report it, buy or rent, message people, or change passcodes and keys").toString());
        r.say = Ui.tr("I can find something to watch, open apps, pause, change the volume, set timers and reminders, and tell you the weather.");
        return r;
    }
}
