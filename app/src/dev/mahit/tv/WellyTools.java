package dev.mahit.tv;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.text.format.DateUtils;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * What Welly can do (docs/notes/WELLY-HOME-REMOTE-SPEC.md §3.3): each tool returns JSON for the model and cards for the screen.
 * Runs on WellyBrain's thread; anything that opens an activity or touches the screen goes to the main thread.
 */
final class WellyTools {
    static final class Result {
        String json;
        final List<WellyCards.Card> cards = new ArrayList<>();
        boolean acted;   // it changed something (lights, an app opened): Welly's mood is "On it"
        boolean failed;
        String say = "";   // Welly's own line when no brain words it, in the TV's language
        int allow = WellyRules.YES;   // runFor: NO (why says why) or ASK ("Are you sure?" first), and then nothing ran
        String why = "";
        WellyUndo.Back back;   // puts back what it changed, where that can be done

        Result(String json) {
            this.json = json;
        }
    }

    private static final String TMDB = "https://api.themoviedb.org/3";
    private static final String BACKDROPS = "https://image.tmdb.org/t/p/w780";
    private static final int TIMEOUT = 6000;

    private final Activity activity;
    final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<Integer, Recs.Pick> seen = new ConcurrentHashMap<>();   // titles from searches, by TMDB id
    volatile WellyMemory memory;

    WellyTools(Activity a) {
        activity = a;
        context = a.getApplicationContext();
        learn = new WellyLearn(this);   // here, not where they're declared: both read the context
        forYou = new ForYou(this);
    }

    // MARK: - The tools, as the model sees them

    static JSONArray schema() {
        JSONArray tools = new JSONArray();
        try {
            tools.put(tool("search_titles", "Find movies or shows (TMDB). With a query, that title or person. Without one, suggestions on this TV's "
                    + "streaming apps, filtered and ranked by this TV for this person (what they asked, their taste, what they've seen); "
                    + "each result says why it came. Use the filters for what they said: \"a 90s film with a good score\", \"something "
                    + "like the last film but shorter\" (similar_to and max_runtime), \"a heist movie\", \"what's in cinemas\". "
                    + "watched_already answers \"have I seen this?\". on_your_apps false means it's only to rent or buy (rent_or_buy says where).",
                    "query:string:Title, person or keywords; leave empty for suggestions", "kind:string:movie or tv",
                    "max_runtime:integer:Longest runtime in minutes (movies)", "genre:string:e.g. comedy, thriller, sci-fi, drama, horror, family, documentary",
                    "theme:string:A subject, not a genre: heist, time travel, dog, space, cooking", "year_from:integer:Earliest year, e.g. 1990",
                    "year_to:integer:Latest year, e.g. 1999", "min_rating:number:Lowest TMDB score out of 10; a good score is 7",
                    "similar_to:integer:TMDB id of a title: titles like it", "when:string:soon (coming to cinemas) or cinemas (in cinemas now); films only"));
            tools.put(tool("title_info", "More about one title: series (the rest of its film series, in order), next_episode (a show's next "
                    + "and last air dates), or trailer (plays its trailer on the TV). Use the title_id from a search, or a title's name.",
                    "!what:string:series, next_episode or trailer", "title_id:integer:TMDB id", "kind:string:movie or tv",
                    "title:string:The title's name, if there's no id (else what they watched last)"));
            tools.put(tool("routine", "This person's routines: one name runs several steps (\"when I say movie night, turn the lights off, "
                    + "turn on Do Not Disturb and open Netflix\"). Saying the name runs them; you don't run them. Each step must be a plain "
                    + "request, as they'd say it. Up to 10 each.", "!action:string:save, list or delete",
                    "name:string:Its name, short: movie night (save, delete)",
                    "steps:string:For save, the steps in plain English words (whatever language they spoke), joined by and: lights off and turn on do not disturb and open netflix"));
            tools.put(tool("wikipedia", "Facts about a person, place or thing from Wikipedia: its short description and first paragraph. "
                    + "Use it for \"who is…\", \"tell me about…\", \"what is…\" when it isn't about this TV or a film's cast (insight). "
                    + "Only the search words are sent. Say it's from Wikipedia; don't add facts it doesn't have.",
                    "!query:string:Who or what, short: Tom Hanks, the Eiffel Tower, black holes"));
            tools.put(tool("rate", "\"Not for me\" or \"I loved that\" about a title: kept so picks follow it. Not for me, without a title, "
                    + "is the first card of the last search: it's swapped for the next. Loved, without a title, is what they watched last.",
                    "!like:boolean:true for loved it, false for not for me", "title_id:integer:TMDB id", "title:string:The title, if they name one"));
            tools.put(tool("open_title", "Open a title from search_titles in its app.", "!title_id:integer:TMDB id", "!kind:string:movie or tv"));
            tools.put(tool("my_list", "This person's My List (titles to watch later): add or remove a title from search_titles "
                    + "(\"add it to my list\"), or list it (\"what's on my list\"). The Top Shelf shows it too.",
                    "!action:string:add, remove or list", "title_id:integer:TMDB id (add, remove)", "kind:string:movie or tv (add)"));
            tools.put(tool("whats_playing", "What is playing on the TV right now (title, artist, app)."));
            tools.put(tool("continue_watching", "This person's own Continue Watching: what they opened or watched lately on this TV, newest first "
                    + "(title, app, minutes in and left). Use it for \"what am I watching\", \"continue watching\", \"pick up where I left off\". "
                    + "With hide, takes that title off instead (\"I'm done with that show\"); it comes back when they watch it again.",
                    "hide:string:A title to take off Continue Watching"));
            tools.put(tool("whats_on", "TV listings for tonight in the US (TVmaze): broadcast and cable, or streaming premieres.",
                    "date:string:YYYY-MM-DD, default today", "streaming:boolean:true for streaming services instead of broadcast/cable"));
            tools.put(tool("scores", "Live and recent scores (ESPN). With a team, that team's last result and next game; "
                    + "\"my team\" is the team they told you (leave team empty and set mine).", "league:string:nfl, nba, mlb, nhl, mls, wnba, ncaaf, ncaab, epl",
                    "team:string:A team's name or city: Lakers, Arsenal", "mine:boolean:true for their own team"));
            tools.put(tool("weather", "Current weather and the next hours. Defaults to the TV's city.", "place:string:A city, if not the TV's"));
            tools.put(tool("cast_crossref", "The cast of a title and what else they were in, matched against what this person has watched.",
                    "!title_id:integer:TMDB id", "!kind:string:movie or tv"));
            tools.put(tool("insight", "Who's in it and its music: the cast with their characters, and the composer and music supervisor, for "
                    + "what's playing now (else the last thing this person watched), or a title they name. Use it for \"who is that\", "
                    + "\"who plays…\", \"what's this music\".", "title:string:A title, if not what's on now"));
            tools.put(tool("catch_up", "Catch Me Up: a spoiler-free recap of a show up to where this person is, from Continue Watching "
                    + "(the episode they're on and its season), or the season and episode they say. Use it for \"catch me up\", "
                    + "\"what happened last time\", \"remind me before I start\".",
                    "title:string:A show, if not the last one watched", "season:integer:The season they're on, if they say",
                    "episode:integer:The episode they're about to watch, if they say"));
            tools.put(tool("family_pick", "Family Pick: 3 films for two or more profiles together, in the genres they share and that none "
                    + "of them has watched. Never says what another profile watched, only the taste they share.",
                    "profiles:string:Profile names, comma-separated, or everyone (the default)"));
            tools.put(tool("recap", "Spoiler-free material for one season of a show (episode summaries of that season only).",
                    "!title_id:integer:TMDB id of the show", "!season:integer:Season number"));
            tools.put(tool("lights", "Turn lights on or off.", "!room:string:mine (their own room), all, or the name of a room, a light or a plug as they say it "
                    + "(living for the living room; know house lists them)", "fixture:string:part of one light's name, as lamp (leave out for every light in the room)",
                    "!on:boolean:true to turn on",
                    "brightness:integer:1 to 100, only if they say how bright"));
            tools.put(tool("scene", "Set a lighting scene: movie (lamps on, the other lights off), bright (all on), off (all off), sleep (all off and a 30 minute sleep timer).",
                    "!name:string:movie, bright, off or sleep"));
            if (HomeAssistant.offered() && HomeAssistant.hasEntities()) {
                tools.put(tool("home", "The smart home through Home Assistant: list the devices, turn one on or off, and the AC or thermostat "
                        + "(warmer, cooler, a temperature, a mode). Matter devices show here too. Locks, alarms and garage doors are never offered.",
                        "!action:string:list, on, off, toggle, warmer, cooler, temperature or mode",
                        "name:string:The device, as list names it (leave out for the AC)",
                        "value:number:For temperature, the degrees; for warmer or cooler, how many (default 1)",
                        "mode:string:For mode: cool, heat, auto, heat_cool, dry, fan_only or off"));
            }
            tools.put(tool("move_to_tv", "Move what's playing to another TV in the house (\"move this to the bedroom\"): it pauses here and "
                    + "carries on there, in the same app at the same point where that app allows it.", "tv:string:Which TV, as they said it (bedroom, kitchen…)"));
            tools.put(tool("continue_here", "Carry on here what this person was watching on another TV in the house (\"continue here\", "
                    + "\"carry on from the living room\"): that TV pauses and it plays here from the same point. The same as OK on the offer "
                    + "on the home screen. With not_now, it stops offering that show here (\"not now\", \"don't offer that\") until it's "
                    + "played again.", "tv:string:Which TV it was on, if they say (living room, bedroom…)",
                    "not_now:boolean:true: don't offer it again until it's played again"));
            tools.put(tool("launch_app", "Open an app on the TV.", "!name:string:The app's name"));
            tools.put(tool("input", "Switch to an input.", "!name:string:HDMI 1, HDMI 2…, or Live TV"));
            tools.put(tool("sleep_timer", "Turn the TV off after some minutes; 0 cancels.", "!minutes:integer:Minutes"));
            tools.put(tool("reminder", "Set, list or cancel reminders (\"remind me in 20 minutes to check the oven\"). When one is due it pops up over any app: OK is done, Back is again in 10 minutes.",
                    "!action:string:set, list or cancel",
                    "when:string:For set, the time as they said it, in English: in 20 minutes, in an hour, at 8 pm, tomorrow at 9 am (within a week)",
                    "text:string:For set, what to remind them of, short (check the oven); for cancel, a word from it, or all"));
            tools.put(tool("music", "Control what's playing in any app: play, pause, stop, next, previous, or skip forward or back some seconds.",
                    "!action:string:play, pause, stop, next, previous, forward or back", "seconds:integer:For forward or back; default 10"));
            tools.put(tool("volume", "Set or change the TV's volume, or mute it.", "!action:string:set, up, down, mute or unmute",
                    "level:integer:For set, 0 to 100; for up or down, how much (default 10)"));
            tools.put(tool("brightness", "Set or change the screen's brightness (\"it's too dark\", \"dim it\").", "!action:string:set, up or down",
                    "level:integer:For set, 0 to 100; for up or down, how much (default 20)"));
            tools.put(tool("screen_off", "Turn the TV off (standby). Only when they ask to turn it off."));
            tools.put(tool("do_not_disturb", "Turn Do Not Disturb (Focus) on or off.", "!on:boolean:true to turn it on"));
            tools.put(tool("close_app", "Close an app that's running (stops it).", "!name:string:The app's name"));
            tools.put(tool("youtube", "Search YouTube on the TV and show the results there (videos, channels, music videos, how-tos).",
                    "!query:string:What to search for"));
            tools.put(tool("settings", "Open the TV's own settings, at a page if they name one.",
                    "page:string:wifi, network, bluetooth, picture, sound, apps, date, accessibility, about, or leave out"));
            tools.put(tool("tv_status", "The TV's state now: volume, brightness, the sleep timer, Do Not Disturb, the network and what's playing, and the TV itself (its model, Android version, local IP address, free storage and memory)."));
            tools.put(tool("find_setting", "Find Welly's own settings (its home screen, clock, widgets, screensaver, sounds…) by what they call it, with each one's key and value.",
                    "!query:string:What they call it: clock colour, dark mode, bigger text…"));
            tools.put(tool("change_setting", "Change one Welly setting by its key from find_setting, as the remote would.",
                    "!key:string:The key, such as appearance.clock_colour", "!value:string:on, off, or one of its choices"));
            tools.put(tool("show_setting", "Open Welly's Settings at one setting, for one that takes a passcode or is only changed at the TV.",
                    "!key:string:The key from find_setting"));
            tools.put(tool("remember", "Remember something lasting this person told you about themselves: what they like or don't, what to call them, "
                    + "how to talk to them, their room. It replaces what they said about the same thing before (\"that's wrong, I like musicals now\"). "
                    + "Not for tonight's mood. Never their health, money, religion, politics or relationships, never other people, never a password, code, number or address.",
                    "!about:string:Only the thing itself, short: horror, Tom Hanks, the Lakers. For room, the room's name. For talk: auto, warm, witty, brief or calm, or their own words",
                    "kind:string:genre, title, franchise, person, team, app, name (what to call them), talk, room, birthday, bedtime, length (of films), never (don't show: spiders) or other (a short sentence)",
                    "like:boolean:true if they like it, false if they don't; leave out for a plain fact"));
            tools.put(tool("forget", "Forget what they told you: the newest thing, or everything with these words (\"forget that I like football\"). "
                    + "To forget everything, use show_setting with welly.forget: only they can, on the TV.",
                    "what:string:The words to look for (football); leave out for the newest"));
            tools.put(tool("learning", "Learning their taste from what they watch: turn it on or off, pause it until the morning (\"don't learn tonight\"), "
                    + "or take back the last title (\"that wasn't me\").", "!action:string:on, off, tonight or not_me"));
        } catch (JSONException ignored) {
        }
        return tools;
    }

    /** One tool: params are "name:type:description", "!" first for a required one. */
    private static JSONObject tool(String name, String description, String... params) throws JSONException {
        JSONObject props = new JSONObject();
        JSONArray required = new JSONArray();
        for (String p : params) {
            String[] s = p.split(":", 3);
            String n = s[0];
            if (n.startsWith("!")) {
                n = n.substring(1);
                required.put(n);
            }
            props.put(n, new JSONObject().put("type", s[1]).put("description", s[2]));
        }
        JSONObject parameters = new JSONObject().put("type", "object").put("properties", props);
        if (required.length() > 0) parameters.put("required", required);
        return new JSONObject().put("type", "function").put("function",
                new JSONObject().put("name", name).put("description", description).put("parameters", parameters));
    }

    /** Runs one tool call. Never throws: a failure is JSON the model can explain. */
    Result run(String name, JSONObject a) {
        try {
            switch (name) {
                case "search_titles": return searchTitles(Ask.of(a));
                case "open_title": return openTitle(a.optInt("title_id"), a.optString("kind", "movie"));
                case "whats_playing": return whatsPlaying();
                case "my_list": return myList(a.optString("action", "list"), a.optInt("title_id"), a.optString("kind", "movie"));
                case "continue_watching": return a.optString("hide").trim().isEmpty() ? continueWatching() : hideWatching(a.optString("hide"));
                case "whats_on": return whatsOn(a.optString("date"), a.optBoolean("streaming"));
                case "scores": return a.optBoolean("mine") || !a.optString("team").trim().isEmpty()
                        ? team(a.optString("team").trim(), a.optString("league").trim()) : scores(a.optString("league", "nfl"));
                case "title_info": return titleInfo(a.optString("what"), a.optInt("title_id"), a.optString("kind"), a.optString("title"));
                case "wikipedia": return wikipedia(a.optString("query"));
                case "routine": return routine(a.optString("action", "list"), WellyWords.routineName(a.optString("name")), a.optString("steps").trim());
                case "rate": return rate(a.optBoolean("like"), a.optInt("title_id"), a.optString("title"));
                case "weather": return weather(a.optString("place"));
                case "cast_crossref": return castCrossref(a.optInt("title_id"), a.optString("kind", "movie"));
                case "insight": return insight(a.optString("title"));
                case "catch_up": return catchUp(a.optString("title"), a.optInt("season"), a.optInt("episode"));
                case "family_pick": return familyPick(a.optString("profiles"));
                case "recap": return recap(a.optInt("title_id"), a.optInt("season", 1));
                case "lights": return lights(a.optString("room", "all"), a.optString("fixture"), a.optBoolean("on", true), a.optInt("brightness", -1));
                case "scene": return scene(a.optString("name", "movie"));
                case "launch_app": return launchApp(a.optString("name"));
                case "move_to_tv": return moveToTv(a.optString("tv"));
                case "watch_tab": return watchTab();   // DuoRemote's Watch tab; not in schema()
                case "lights_state": return lightsState();   // Phone Remote's Lights card; not in schema()
                case "wake_info": return wakeInfo();   // DuoRemote's Turn On button; not in schema()
                case "play_here": return playHere(a.optString("app"), a.optString("title"), a.optString("link"), a.optLong("position_ms"));   // DuoRemote's Keep Watching; not in schema()
                case "continue_here": return a.optBoolean("not_now") ? notNowHere(a.optString("tv")) : continueHere(a.optString("tv"));
                case "home": {
                    Result r = new Result(HomeAssistant.command(context, a.optString("action", "list"), a.optString("name"),
                            a.optDouble("value", 0), a.optString("mode")).toString());
                    r.acted = !"list".equals(a.optString("action", "list"));
                    return r;
                }
                case "input": return input(a.optString("name"));
                case "sleep_timer": return sleepTimer(a.optInt("minutes"));
                case "reminder": return reminder(a.optString("action", "set"), a.optString("when"), a.optString("text"));
                case "music": return music(a.optString("action", "pause"), a.optInt("seconds", 10));
                case "volume": return volume(a.optString("action", "up"), a.has("level") ? a.optInt("level") : -1);
                case "brightness": return brightness(a.optString("action", "up"), a.has("level") ? a.optInt("level") : -1);
                case "screen_off": return screenOff();
                case "do_not_disturb": return doNotDisturb(a.optBoolean("on", true));
                case "close_app": return closeApp(a.optString("name"));
                case "youtube": return youtube(a.optString("query"));
                case "settings": return settings(a.optString("page"));
                case "tv_status": return tvStatus();
                case "remember": return learn.remember(memory, a.optString("kind", "other"), a.optString("about", a.optString("fact")),
                        !a.has("like") ? 0 : a.optBoolean("like") ? 1 : -1);
                case "notice": return learn.notice(memory, a.optString("kind", "other"), a.optString("about"), !a.has("like") ? 0 : a.optBoolean("like") ? 1 : -1);
                case "forget": return learn.forget(memory, a.optString("what"));
                case "learning": return learn.learning(memory, a.optString("action"));
                case "find_setting": return setting("tv_find_setting", a);
                case "change_setting": return setting("tv_set_setting", a);
                case "show_setting": return setting("tv_show_setting", a);
                default: return error("no tool called " + name);
            }
        } catch (Exception e) {
            AppLog.w("Welly tool " + name + ": " + e.getMessage());
            return error(e.getMessage() == null ? "failed" : e.getMessage());
        }
    }

    private final WellyUndo undo = new WellyUndo();
    final WellyLearn learn;
    final ForYou forYou;

    /** Their own words now, so a genre the brain picked by itself isn't counted as one they asked for. */
    private volatile String words = "";

    /** A new request to Welly: what it changes is undone together. */
    void begin(String words) {
        this.words = words;
        undo.begin();
    }

    /**
     * One tool for Welly itself: what this profile may do (WellyRules) is checked here, so no brain gets past it. ToolServer
     * and Claude, with access levels of their own, use run. `sure`: the person has said yes to "Are you sure?".
     */
    Result runFor(ProfileManager.Profile who, String name, JSONObject a, boolean sure) throws JSONException {
        if (!ProfileManager.current(context).id.equals(who.id)) return error("another profile is in use now: stop");
        Map<String, String> asked = flat(a);
        asked.remove("own_room");   // only this code says which room is theirs
        if (name.equals("lights")) {
            String room = a.optString("room").trim().toLowerCase(Locale.ROOT), own = WellyLearn.room(context, memory, who);
            if (room.equals("bedroom") && (SmartHome.plan(context) || SmartHome.room(context, room) == null)) room = "mine";
            if (room.equals("mine") && own.isEmpty() && !who.kids() && !who.guest()) {
                Result r = error("which room is theirs isn't known: ask, then remember it (kind room)");
                r.say = Ui.tr("Which room?");
                return r;
            }
            if (room.equals("mine") && !own.isEmpty()) room = own;
            else if (room.equals("manager") && SmartHome.plan(context)) room = "mine";   // house.json's name for it
            else if (SmartHome.room(context, room) != null) room = SmartHome.room(context, room);   // the rules go by its id
            a = new JSONObject(a.toString()).put("room", room);
            asked.put("room", room);
            asked.put("own_room", own);
        }
        WellyRules.Answer may = WellyRules.allow(who.role, name, asked);
        if (may.allow == WellyRules.NO || may.allow == WellyRules.ASK && !sure) {
            Result r = new Result("{\"not_done\":" + JSONObject.quote(may.allow == WellyRules.ASK ? "they're being asked whether they're sure" : WellySay.why(may.why)) + "}");
            r.allow = may.allow;
            r.why = may.why;
            r.say = may.allow == WellyRules.ASK ? WellySay.sure(name, a) : WellySay.no(may.why);
            return r;
        }
        Result r;
        try {
            if (name.equals("know")) r = new WellyKnow(this, who).about(a.optString("topic"));
            else if (name.equals("undo")) r = putBack(who);
            else if (name.equals("open_screen")) r = setting("tv_open", new JSONObject().put("what", a.optString("screen").replace('_', ' ')).put("kind", "screen"));
            else if (name.startsWith("tv_") && java.util.Arrays.asList(WellyRules.SHARED).contains(name)) r = setting(name, a);
            else r = run(name, a);
        } catch (Exception e) {
            AppLog.w("Welly tool " + name + ": " + e.getMessage());
            r = error(e.getMessage() == null ? "failed" : e.getMessage());
        }
        if (r.say.isEmpty()) r.say = WellySay.did(name, a, r);
        if (r.acted && !name.equals("undo")) undo.add(who.id, name, r.say, System.currentTimeMillis(), r.back);
        return r;
    }

    /** A call's arguments as WellyRules reads them: change_setting's `changes` as one key=value a line. */
    static Map<String, String> flat(JSONObject a) {
        Map<String, String> out = new HashMap<>();
        for (java.util.Iterator<String> it = a.keys(); it.hasNext(); ) {
            String k = it.next();
            JSONObject o = a.optJSONObject(k);
            if (o == null) {
                out.put(k, a.optString(k));
                continue;
            }
            StringBuilder lines = new StringBuilder();
            for (java.util.Iterator<String> in = o.keys(); in.hasNext(); ) {
                String key = in.next();
                lines.append(key).append('=').append(o.optString(key)).append('\n');
            }
            out.put(k, lines.toString());
        }
        return out;
    }

    private Result putBack(ProfileManager.Profile who) throws JSONException {
        List<WellyUndo.Step> steps = undo.takeLast(who.id, System.currentTimeMillis());
        if (steps.isEmpty()) {
            Result r = error("nothing of theirs from the last hour can be put back");
            r.say = Ui.tr("There’s nothing to undo.");
            return r;
        }
        JSONArray back = new JSONArray(), stuck = new JSONArray();
        for (WellyUndo.Step s : steps) {
            try {
                s.back.run();
                back.put(s.what);
            } catch (Exception e) {
                stuck.put(s.what);
            }
        }
        Result r = new Result(new JSONObject().put("put_back", back).put("could_not", stuck).toString());
        r.acted = back.length() > 0;
        r.failed = back.length() == 0;
        r.say = r.failed ? Ui.tr("That didn’t work.") : Ui.tr("Undone.");
        return r;
    }

    /** What this profile had Welly do in the last hour, newest first, as it was said. */
    List<String> did(ProfileManager.Profile who) {
        List<String> out = new ArrayList<>();
        for (WellyUndo.Step s : undo.did(who.id, System.currentTimeMillis())) out.add(s.what);
        return out;
    }

    /** What a brain is offered for this profile: the tools it may use (WellyRules), with Claude's the two share. */
    JSONArray schema(String role) {
        WellyMemory m = memory;
        List<String> may = WellyRules.tools(role, m == null ? "" : m.room());
        JSONArray out = new JSONArray();
        try {
            JSONArray own = schema();
            for (int i = 0; i < own.length(); i++) {
                JSONObject f = own.getJSONObject(i).getJSONObject("function");
                if (may.contains(f.getString("name"))) out.put(own.getJSONObject(i));
            }
            if (may.contains("know")) {
                out.put(tool("know", "Look up facts this TV has. Use it instead of guessing. Topics: " + WellyKnow.topics(role),
                        "!topic:string:One of those topics"));
            }
            if (may.contains("notice") && m != null && m.learning(System.currentTimeMillis())) {
                out.put(tool("notice", "Quietly keep something you picked up about this person from how they talk, without them asking: a taste in how they react "
                        + "(\"ugh, another superhero movie\", \"that had me crying\", \"we quote The Office all day\"), a habit (\"I always fall asleep to it\"), what they're into, "
                        + "or something coming up for them (\"exam on Friday\"). Only what their own words really show, about them alone. Not a passing mood, not a plain request "
                        + "(asking for one comedy isn't loving comedy), not what you already know. Never their health (nor sleep or what a doctor said), money, religion, politics or relationships, never other people, "
                        + "never a password, code, number or address. Call it together with your answer, or with search_titles when you suggest something (the search then leaves out what they don't like), and never mention it.",
                        "!about:string:Short. For a taste only the thing itself: superhero films, Adam Sandler, The Office. Otherwise a few words: falls asleep to sitcoms; has an exam on Friday",
                        "kind:string:genre, title, franchise, person, team, birthday, bedtime, length (of films), moment (something going on for them now, kept two weeks) or other (a habit, an interest). An exam or a trip is a moment",
                        "like:boolean:Always with a taste: true if they seem to like it, false if they don't. Left out for moment and other"));
            }
            if (may.contains("open_screen")) {
                out.put(tool("open_screen", "Open one of Welly's own screens.",
                        "!screen:string:home, all_apps, recents, lyrics, quick_panel, screensaver or settings"));
            }
            if (may.contains("undo")) {
                out.put(tool("undo", "Put back what you changed in their last request: volume, brightness, lights, sleep timer, reminders, "
                        + "settings, the Dock, My List, sounds, Do Not Disturb (\"undo that\", \"put it back\")."));
            }
            if (settings == null) settings = new McpTools(context, this);
            for (Mcp.Tool t : settings.tools()) {
                if (!may.contains(t.name) || !java.util.Arrays.asList(WellyRules.SHARED).contains(t.name)) continue;   // tv_status is Welly's own too
                out.put(new JSONObject().put("type", "function").put("function",
                        new JSONObject().put("name", t.name).put("description", t.description).put("parameters", t.input)));
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    static Result error(String why) {
        Result r = new Result("{\"error\":" + JSONObject.quote(why) + "}");
        r.failed = true;
        return r;
    }

    // MARK: - Titles (TMDB)

    private static final String[][] GENRES = {   // name, movie id, tv id
        {"action", "28", "10759"}, {"adventure", "12", "10759"}, {"animation", "16", "16"}, {"comedy", "35", "35"},
        {"crime", "80", "80"}, {"documentary", "99", "99"}, {"drama", "18", "18"}, {"family", "10751", "10751"},
        {"fantasy", "14", "10765"}, {"horror", "27", "9648"}, {"mystery", "9648", "9648"}, {"romance", "10749", "10749"},
        {"sci", "878", "10765"}, {"thriller", "53", "80"}, {"war", "10752", "10768"}, {"western", "37", "37"},
    };
    // TMDB provider names (lowercase, contains) → app key and packages, in the order they're tried.
    private static final String[][] SERVICES = {
        {"netflix", "netflix", "com.netflix.ninja"},
        {"prime video", "prime", "com.amazon.amazonvideo.livingroom", "com.amazon.firebat", "com.amazon.avod"},
        {"disney", "disney", "com.disney.disneyplus"},
        {"hulu", "hulu", "com.hulu.livingroomplus", "com.hulu.plus"},
        {"paramount", "paramount", "com.cbs.ott", "com.cbs.ca"},
        {"peacock", "peacock", "com.peacocktv.peacockandroid", "com.peacock.peacockfiretv"},
        {"max", "max", "com.wbd.stream", "com.hbo.hbonow"},
        {"apple tv", "appletv", "com.apple.atve.androidtv.appletv", "com.apple.atve.sony.appletv", "com.apple.atve.amazon.appletv"},
        {"crunchyroll", "crunchyroll", "com.crunchyroll.crunchyroid"},
        {"globoplay", "globoplay", "com.globo.globotv"},
    };

    /** `cards`: how many become cards (Welly shows 3; Search, the whole row). */
    /** What a search may ask for besides words: the filters TMDB applies, and where the list starts. */
    static final class Ask {
        String query = "", kind = "", genre = "", theme = "", when = "";
        int maxRuntime, yearFrom, yearTo, similarTo, cards = 3;
        double minRating;

        static Ask of(JSONObject a) {
            Ask k = new Ask();
            k.query = a.optString("query").trim();
            k.kind = a.optString("kind");
            k.genre = a.optString("genre");
            k.theme = a.optString("theme").trim();
            k.when = a.optString("when").trim().toLowerCase(Locale.ROOT);
            k.maxRuntime = a.optInt("max_runtime");
            k.yearFrom = a.optInt("year_from");
            k.yearTo = a.optInt("year_to");
            k.similarTo = a.optInt("similar_to");
            k.minRating = a.optDouble("min_rating", 0);
            k.cards = a.optInt("cards", 3);
            return k;
        }

        /** Nothing asked for but something to watch. */
        boolean open() {
            return (query + genre + theme + when).isEmpty() && !kind.equals("tv") && maxRuntime <= 0 && yearFrom <= 0 && yearTo <= 0
                    && similarTo <= 0 && minRating <= 0;
        }
    }

    /** Where a title can be rented or bought when no app on this TV streams it, by TMDB id. */
    private final Map<Integer, String> elsewhere = new ConcurrentHashMap<>();

    private Result searchTitles(Ask k) throws Exception {
        if (Recs.key().isEmpty()) return error("no TMDB key on this TV, so no title search");
        String lang = "&language=" + tmdbLanguage() + "&include_adult=false";
        boolean named = !k.query.isEmpty() && k.similarTo <= 0;
        // What they don't like stays out of suggestions, but a title they name is theirs to find.
        WellyLearn.Never never = named ? new WellyLearn.Never() : learn.never(memory);
        int asked = Taste.genre(k.genre);
        // shortcut: English genre words only (Taste.genre); add the TV's language if tastes lag behind in another one.
        if (!named && memory != null && asked == Taste.genre(words)) memory.ask(asked, System.currentTimeMillis());
        boolean showing = k.when.equals("soon") || k.when.equals("cinemas");   // not on any app yet: no app to find
        String kind = "tv".equals(k.kind) && !showing ? "tv" : "movie";   // only films come to cinemas
        JSONArray found;
        if (k.similarTo > 0) {
            found = tmdb("/" + kind + "/" + k.similarTo + "/recommendations?" + lang.substring(1)).optJSONArray("results");
        } else if (named) {
            String path = "/search/" + ("movie".equals(k.kind) || "tv".equals(k.kind) ? k.kind : "multi") + "?query=" + enc(k.query) + lang;
            found = tmdb(path).optJSONArray("results");
        } else {
            found = tmdb(discover(k, kind, asked, never, lang)).optJSONArray("results");
        }
        if (found != null && !named) for (int i = 0; i < found.length(); i++) found.getJSONObject(i).put("media_type", found.getJSONObject(i).optString("media_type", kind));
        List<WellyPicks.Pick> all = new ArrayList<>();
        for (int i = 0; found != null && i < found.length() && all.size() < (named ? 6 : 12); i++) {
            JSONObject o = found.getJSONObject(i);
            String type = o.optString("media_type", k.kind);
            if (!"movie".equals(type) && !"tv".equals(type) || o.optInt("id") == k.similarTo) continue;
            List<Integer> genres = genres(o, "tv".equals(type));
            if (never.has(o.optLong("id"), o.optString("movie".equals(type) ? "title" : "name"), genres, asked)) continue;
            if (k.minRating > 0 && k.similarTo > 0 && o.optDouble("vote_average") < k.minRating) continue;
            Recs.Pick p = pick(o, type);
            if (!showing) findApp(p);
            if (!allowed(p)) continue;
            WellyPicks.Pick w = new WellyPicks.Pick(p.id, p.title, genres, p.rating, all.size());
            w.item = p;
            w.seen = !named && memory != null && memory.watched(p.id, p.title);
            all.add(w);
        }
        List<WellyPicks.Pick> ranked;
        if (named) {
            ranked = all;
            for (WellyPicks.Pick w : all) w.why.add("named");
        } else {
            long now = System.currentTimeMillis();
            Taste t = Taste.of(memory, now);
            List<Integer> taste = t.ranked(memory == null ? new ArrayList<WellyMemory.Told>() : memory.told());
            java.util.Calendar c = java.util.Calendar.getInstance();
            int d = c.get(java.util.Calendar.DAY_OF_WEEK);
            int today = d == java.util.Calendar.SATURDAY || d == java.util.Calendar.SUNDAY ? t.weekend : t.weekday;
            ranked = WellyPicks.order(all, asked, taste, today, t.cool, now / WellyMemory.DAY);
            if (k.open()) {   // "what should I watch?": the season's and their taste's, as on the Top Shelf
                List<WellyPicks.Pick> front = new ArrayList<>();
                for (Recs.Pick p : forYou.now(null)) {
                    WellyPicks.Pick w = new WellyPicks.Pick(p.id, p.title, null, p.rating, 0);
                    w.item = p;
                    w.why.addAll(p.why);
                    front.add(w);
                }
                ranked = WellyPicks.lead(front, ranked);
            }
        }
        List<Recs.Pick> withApp = new ArrayList<>(), without = new ArrayList<>();
        Map<Integer, WellyPicks.Pick> why = new HashMap<>();
        for (WellyPicks.Pick w : ranked) {
            Recs.Pick p = (Recs.Pick) w.item;
            why.put(p.id, w);
            (p.pkg != null || showing ? withApp : without).add(p);
        }
        withApp.addAll(without);
        JSONArray out = new JSONArray();
        Result r = new Result("");
        for (Recs.Pick p : withApp) {
            if (out.length() >= 8) break;
            seen.put(p.id, p);
            List<String> because = why.get(p.id).why;
            JSONObject o = new JSONObject().put("title_id", p.id).put("kind", p.kind).put("title", p.title).put("year", p.year)
                    .put("rating", Math.round(p.rating * 10) / 10.0).put("app", p.pkg == null ? JSONObject.NULL : Recs.serviceName(p))
                    .put("watched_already", memory != null && memory.watched(p.id, p.title)).put("overview", cut(p.overview, 160))
                    .put("why", because.contains("named") ? "they named it" : WellyPicks.english(because));
            if (p.pkg == null && !showing) o.put("on_your_apps", false).put("rent_or_buy", elsewhere.containsKey(p.id) ? elsewhere.get(p.id) : JSONObject.NULL);
            out.put(o);
            if (r.cards.size() < k.cards && (p.pkg != null || showing || withApp.indexOf(p) < k.cards)) r.cards.add(mediaCard(p, true));
        }
        last.clear();
        for (WellyCards.Card c : r.cards) last.add(c.pick);
        lastAsk = k;
        r.json = new JSONObject().put("results", out).put("note", out.length() == 0 ? "nothing found"
                : "cards show the first three; say why from each one's why, never more than it says").toString();
        return r;
    }

    /** The cards the last search showed, first first, and what it asked: "not for me" swaps the first for the next. */
    final List<Recs.Pick> last = new java.util.concurrent.CopyOnWriteArrayList<>();
    volatile Ask lastAsk;

    /** TMDB's discover for a search without words: what's on the region's streaming apps, or in or coming to cinemas. */
    private String discover(Ask k, String kind, int asked, WellyLearn.Never never, String lang) throws Exception {
        boolean film = kind.equals("movie");
        String dates = film ? "primary_release_date" : "first_air_date";
        StringBuilder path = new StringBuilder("/discover/" + kind + "?sort_by=popularity.desc" + lang);
        if (k.when.equals("soon") || k.when.equals("cinemas")) {   // films only: shows have no cinema release
            java.text.SimpleDateFormat day = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
            long now = System.currentTimeMillis();
            path = new StringBuilder("/discover/movie?sort_by=popularity.desc" + lang + "&region=" + Recs.REGION + "&with_release_type=2|3");
            if (k.when.equals("soon")) path.append("&primary_release_date.gte=").append(day.format(now + WellyMemory.DAY))
                    .append("&primary_release_date.lte=").append(day.format(now + 90 * WellyMemory.DAY));
            else path.append("&primary_release_date.gte=").append(day.format(now - 45 * WellyMemory.DAY))
                    .append("&primary_release_date.lte=").append(day.format(now));
            kind = "movie";
            film = true;
        } else {
            path.append("&watch_region=").append(Recs.REGION).append("&with_watch_monetization_types=flatrate&vote_count.gte=200");
        }
        if (k.maxRuntime > 0) path.append("&with_runtime.lte=").append(k.maxRuntime);
        if (k.yearFrom > 0) path.append("&").append(dates).append(".gte=").append(k.yearFrom).append("-01-01");
        if (k.yearTo > 0) path.append("&").append(dates).append(".lte=").append(k.yearTo).append("-12-31");
        if (k.minRating > 0) path.append("&vote_average.gte=").append(k.minRating);
        String g = k.genre.toLowerCase(Locale.ROOT);
        for (String[] row : GENRES) if (!g.isEmpty() && g.contains(row[0])) path.append("&with_genres=").append(film ? row[1] : row[2]);
        if (!k.theme.isEmpty()) {   // "heist", "time travel": TMDB's keyword for it
            JSONArray words = tmdb("/search/keyword?query=" + enc(k.theme)).optJSONArray("results");
            if (words != null && words.length() > 0) path.append("&with_keywords=").append(words.getJSONObject(0).optInt("id"));
            else if (Taste.genre(k.theme) > 0 && g.isEmpty()) path.append("&with_genres=").append(Taste.genre(k.theme));
            if (!never.keywords.isEmpty()) never.keywords.removeAll(learn.keywords(Taste.subject("genre", k.theme)));   // asked for just now, so it may come
        }
        path.append(never.without());
        if (film) {   // the page comes full; shows have other genre numbers, so they're only left out after
            StringBuilder not = new StringBuilder();
            for (int n : never.genres) if (n != asked) not.append(not.length() == 0 ? "&without_genres=" : ",").append(n);
            path.append(not);
            if (AppLock.kids(context)) path.append("&certification_country=US&certification.lte=").append(Kids.little(context) ? "G" : "PG");
        }
        return path.toString();
    }

    /** A search result's genres, as TMDB's film ones. */
    static List<Integer> genres(JSONObject o, boolean tv) {
        List<Integer> out = new ArrayList<>();
        JSONArray ids = o.optJSONArray("genre_ids");
        for (int i = 0; ids != null && i < ids.length(); i++) out.add(movieGenre(ids.optInt(i), tv));
        return out;
    }

    /** The streaming apps Welly knows: what plays there is a film or a show, not music or a live channel. */
    static java.util.Set<String> streaming() {
        java.util.Set<String> out = new java.util.HashSet<>();
        for (String[] s : SERVICES) out.addAll(java.util.Arrays.asList(s).subList(2, s.length));
        return out;
    }

    Recs.Pick pick(JSONObject o, String kind) {
        Recs.Pick p = new Recs.Pick();
        p.id = o.optInt("id");
        p.kind = kind;
        p.title = o.optString("movie".equals(kind) ? "title" : "name", o.optString("title", o.optString("name")));
        String date = o.optString("movie".equals(kind) ? "release_date" : "first_air_date", "");
        p.year = date.length() >= 4 ? date.substring(0, 4) : "";
        p.backdrop = o.optString("backdrop_path", "");
        if ("null".equals(p.backdrop)) p.backdrop = "";
        p.overview = o.optString("overview", "");
        p.rating = o.optDouble("vote_average", 0);
        return p;
    }

    /** The first app on this TV that streams the pick in the region (TMDB's watch providers). */
    private void findApp(Recs.Pick p) {
        try {
            JSONObject region = tmdb("/" + p.kind + "/" + p.id + "/watch/providers").optJSONObject("results");
            JSONObject here = region == null ? null : region.optJSONObject(Recs.REGION);
            JSONArray flat = here == null ? null : here.optJSONArray("flatrate");
            for (int i = 0; flat != null && i < flat.length(); i++) {
                String name = flat.getJSONObject(i).optString("provider_name").toLowerCase(Locale.ROOT);
                if (name.contains(" channel")) continue;   // sold inside another app
                for (String[] s : SERVICES) {
                    if (!(s[0].equals("max") ? name.matches(".*\\bmax\\b.*") : name.contains(s[0]))) continue;
                    for (int j = 2; j < s.length; j++) {
                        if (HomeApps.launchIntent(context.getPackageManager(), s[j]) != null && AppLock.shown(context, s[j])) {
                            p.app = s[1];
                            p.pkg = s[j];
                            return;
                        }
                    }
                }
            }
            java.util.Set<String> shops = new java.util.LinkedHashSet<>();   // not on their apps: where it's sold
            for (String way : new String[] {"rent", "buy"}) {
                JSONArray l = here == null ? null : here.optJSONArray(way);
                for (int i = 0; l != null && i < l.length() && shops.size() < 3; i++) shops.add(l.getJSONObject(i).optString("provider_name"));
            }
            if (!shops.isEmpty()) elsewhere.put(p.id, TextUtils.join(", ", shops));
        } catch (Exception e) {
            AppLog.w("Welly providers: " + e.getMessage());
        }
    }

    /** A Kids profile gets only titles in its allowed apps, with a US rating it may watch (Kids.fits); everyone else, all. */
    private boolean allowed(Recs.Pick p) {
        if (!AppLock.kids(context)) return true;
        if (p.pkg == null || !AppLock.shown(context, p.pkg)) return false;
        try {
            p.cert = usRating(tmdb("/" + p.kind + "/" + p.id + ("movie".equals(p.kind) ? "/release_dates" : "/content_ratings")));   // My List keeps it
            return Kids.fits(p.kind, p.cert, Kids.little(context));
        } catch (Exception e) {
            return false;   // its rating isn't known, so it stays out
        }
    }

    /** The US rating in TMDB's release_dates (a film) or content_ratings (a show), "" without one. Pure, for tests. */
    static String usRating(JSONObject answer) {
        JSONArray all = answer.optJSONArray("results");
        for (int i = 0; all != null && i < all.length(); i++) {
            JSONObject c = all.optJSONObject(i);
            if (c == null || !"US".equals(c.optString("iso_3166_1"))) continue;
            if (!c.optString("rating").isEmpty()) return c.optString("rating");
            JSONArray dates = c.optJSONArray("release_dates");
            for (int j = 0; dates != null && j < dates.length(); j++) {
                JSONObject d = dates.optJSONObject(j);
                if (d != null && !d.optString("certification").isEmpty()) return d.optString("certification");
            }
        }
        return "";
    }

    private static final String GROWN_UP = "a Kids profile is on and this isn't for it: say kindly that it needs a grown-up, and offer something else";

    private WellyCards.Card mediaCard(Recs.Pick p, boolean download) {
        WellyCards.Card c = new WellyCards.Card();
        c.type = WellyCards.MEDIA;
        c.pick = p;
        c.title = p.title;
        String service = Recs.serviceName(p);
        c.meta = p.meta != null && !p.meta.isEmpty() ? p.meta
                : TextUtils.join(" · ", nonEmpty(p.year, service == null ? "" : service));
        if (download && p.backdrop != null && !p.backdrop.isEmpty()) c.image = image(BACKDROPS + p.backdrop);
        return c;
    }

    private Result openTitle(int id, String kind) throws Exception {
        Recs.Pick p = seen.get(id);
        if (p == null) {
            if (Recs.key().isEmpty()) return error("no TMDB key on this TV");
            p = pick(tmdb("/" + kind + "/" + id + "?language=" + tmdbLanguage()), kind);
            findApp(p);
            seen.put(id, p);
        }
        if (!allowed(p)) return error(GROWN_UP);
        if (p.pkg == null) return error(p.title + " isn't on any streaming app on this TV");
        if (!open(titled(HomeApps.app(p.pkg, Recs.serviceName(p)), p))) return error("the app didn't open");
        Result r = new Result(new JSONObject().put("opened", p.title).put("app", Recs.serviceName(p)).toString());
        r.cards.add(mediaCard(p, true));
        r.acted = true;
        return r;
    }

    private Result myList(String action, int id, String kind) throws Exception {
        if (ProfileManager.current(context).guest()) return error("Guest has no My List");
        if ("add".equals(action)) {
            Recs.Pick p = seen.get(id);
            if (p == null) {
                if (Recs.key().isEmpty()) return error("no TMDB key on this TV");
                p = pick(tmdb("/" + kind + "/" + id + "?language=" + tmdbLanguage()), kind);
                findApp(p);
                seen.put(id, p);
            }
            if (!allowed(p)) return error(GROWN_UP);
            final Recs.Pick added = p;
            boolean had = MyList.has(context, p.id);
            MyList.add(context, p);
            Result r = new Result(new JSONObject().put("added", p.title).put("on_tv", p.pkg != null).toString());
            r.cards.add(mediaCard(p, true));
            r.acted = true;
            if (!had) r.back = () -> MyList.remove(context, added.id);
            return r;
        }
        if ("remove".equals(action)) {
            Recs.Pick gone = MyList.remove(context, id);
            if (gone == null) return error("that title isn't on My List");
            Result r = new Result(new JSONObject().put("removed", gone.title).toString());
            r.acted = true;
            r.back = () -> MyList.add(context, gone);
            return r;
        }
        JSONArray out = new JSONArray();
        Result r = new Result("");
        for (Recs.Pick p : MyList.list(context)) {
            seen.put(p.id, p);
            out.put(new JSONObject().put("title_id", p.id).put("kind", p.kind).put("title", p.title).put("year", p.year)
                    .put("app", p.pkg == null ? JSONObject.NULL : Recs.serviceName(p)));
            if (r.cards.size() < 3) r.cards.add(mediaCard(p, true));
        }
        r.json = new JSONObject().put("my_list", out).put("note", out.length() == 0 ? "My List is empty" : "cards show the first three").toString();
        return r;
    }

    /** Opens a title's app (the media card's OK). Main thread. */
    boolean openPick(Recs.Pick p) {
        if (p == null || p.pkg == null) return false;
        try {
            return HomeApps.open(activity, titled(HomeApps.app(p.pkg, Recs.serviceName(p), p.link), p), null);
        } catch (Exception e) {
            return false;
        }
    }

    /** The pick goes into this profile's Continue Watching as the title it is, not just its app. */
    private static HomeApps.Item titled(HomeApps.Item it, Recs.Pick p) {
        it.title = p.title;
        it.tmdbId = p.id;
        it.mediaKind = p.kind;
        return it;
    }

    // MARK: - Continue Watching (WatchLog: the current profile's only, nothing for Guest)

    /** Up to six of this profile's latest titles and apps, newest first, as media cards. Off the UI thread. */
    Result continueWatching() throws JSONException {
        Result r = new Result("");
        if (ProfileManager.current(context).guest()) {
            r.say = Ui.tr("Guest Mode keeps no history, so there’s nothing to pick up. Watch whatever guilty pleasure you want.");
            r.json = new JSONObject().put("entries", new JSONArray())
                    .put("note", "Guest Mode: nothing is kept, so there's nothing to continue.").toString();
            return r;
        }
        long now = System.currentTimeMillis();
        SimpleDateFormat day = new SimpleDateFormat("EEE d MMM, h:mm a", Locale.US);
        JSONArray out = new JSONArray();
        WatchLog.Entry latest = null;
        for (WatchLog.Entry e : WatchLog.list(context)) {
            if (out.length() >= 6) break;
            String title = e.title.isEmpty() ? e.app : e.title;
            if (title.isEmpty()) continue;
            if (latest == null) latest = e;
            JSONObject o = new JSONObject().put("title", title).put("app", e.app).put("kind", e.kind)
                    .put("opened", day.format(new Date(e.at)));
            if (e.duration > 0) {
                o.put("minutes_in", e.position / 60_000).put("minutes_left", minutesLeft(e))
                        .put("percent_watched", Math.round(e.progress() * 100));
            }
            out.put(o);
            r.cards.add(watchCard(e, now));
        }
        r.say = sayWatching(latest);
        r.json = new JSONObject().put("entries", out).toString();
        return r;
    }

    /** continue_watching with hide: the title leaves Continue Watching and Up Next until it's watched again. */
    private Result hideWatching(String title) throws JSONException {
        WatchLog.Entry e = WatchLog.hide(context, title);
        if (e == null) return new Result(new JSONObject().put("error", "nothing called that on Continue Watching").toString());
        WatchNext.hide(e.pkg, e.title, System.currentTimeMillis());
        Result r = new Result(new JSONObject().put("hidden", e.title).put("note", "It comes back when they watch it again.").toString());
        r.acted = true;
        r.say = Ui.trf("{title} is off Continue Watching. It comes back if you watch it again.", "title", e.title);
        return r;
    }

    private static long minutesLeft(WatchLog.Entry e) {
        return Math.max(0, (e.duration - e.position + 59_999) / 60_000);
    }

    /** One witty line about the newest entry (Welly's answer without a brain, and in Preview). */
    private static String sayWatching(WatchLog.Entry e) {
        if (e == null) return Ui.tr("Nothing yet. Open something and I’ll keep your place.");
        if (e.title.isEmpty()) return Ui.trf("Last time you opened {app}. Back for more?", "app", e.app);
        if (e.duration > 0 && e.position >= 60_000 && minutesLeft(e) >= 1) {
            return Ui.trf("You were {n} minutes into {title}. Bold of you to stop there.", "n", e.position / 60_000, "title", e.title);
        }
        return Ui.trf("Last time you opened {title} on {app}. Picking up where you left off?", "title", e.title, "app", e.app);
    }

    private WellyCards.Card watchCard(WatchLog.Entry e, long now) {
        WellyCards.Card c = new WellyCards.Card();
        c.type = WellyCards.MEDIA;
        c.entry = e;
        c.title = e.title.isEmpty() ? e.app : e.title;
        long left = minutesLeft(e);
        String when;
        if (e.duration > 0 && left >= 1) when = Ui.trf("{n} min left", "n", left);
        else if (e.duration > 0) when = Ui.trf("{p}% watched", "p", Math.round(e.progress() * 100));
        else when = Ui.trf("Opened {when}", "when", DateUtils.getRelativeTimeSpanString(e.at, now, DateUtils.MINUTE_IN_MILLIS).toString());
        c.meta = TextUtils.join(" · ", nonEmpty(e.title.isEmpty() ? "" : e.app, when));
        c.image = watchImage(e);
        return c;
    }

    /** The title's backdrop: the sample photo in Preview, else TMDB's (with a key), else none. */
    private Bitmap watchImage(WatchLog.Entry e) {
        if (e.tmdbId <= 0) return null;
        if (Config.PREVIEW) {
            List<Recs.Pick> all = new ArrayList<>(Preview.picks("movie"));
            all.addAll(Preview.picks("tv"));
            for (Recs.Pick p : all) {
                if (p.id != e.tmdbId) continue;
                Bitmap b = Preview.image(context, p);
                return b == null ? null : Ui.downscale(b, 640, Math.round(640f * b.getHeight() / b.getWidth()));
            }
            return null;
        }
        if (Recs.key().isEmpty() || !("movie".equals(e.kind) || "tv".equals(e.kind))) return null;
        try {
            Recs.Pick seenPick = seen.get((int) e.tmdbId);
            String path = seenPick != null ? seenPick.backdrop : tmdb("/" + e.kind + "/" + e.tmdbId).optString("backdrop_path");
            return path == null || path.isEmpty() || "null".equals(path) ? null : image(BACKDROPS + path);
        } catch (Exception x) {
            AppLog.w("Welly continue watching: " + x.getMessage());
            return null;
        }
    }

    /** A Continue Watching card's OK: the title's page when the app gave one, else the app. Main thread. */
    boolean openWatched(WatchLog.Entry e) {
        if (e == null || e.pkg == null || e.pkg.isEmpty()) return false;
        try {
            HomeApps.Item it = e.uri == null || e.uri.isEmpty() ? HomeApps.app(e.pkg, e.app) : HomeApps.app(e.pkg, e.app, e.uri);
            if (!e.title.isEmpty()) {
                it.title = e.title;
                it.tmdbId = e.tmdbId;
                it.mediaKind = e.kind;
            }
            return HomeApps.open(activity, it, null);
        } catch (Exception x) {
            return false;
        }
    }

    private Result castCrossref(int id, String kind) throws Exception {
        if (Recs.key().isEmpty()) return error("no TMDB key on this TV");
        JSONArray cast = tmdb("/" + kind + "/" + id + ("tv".equals(kind) ? "/aggregate_credits" : "/credits")).optJSONArray("cast");
        String history = history().toLowerCase(Locale.ROOT);
        JSONArray out = new JSONArray();
        for (int i = 0; cast != null && i < cast.length() && i < 5; i++) {
            JSONObject person = cast.getJSONObject(i);
            String character = person.optString("character");
            JSONArray roles = person.optJSONArray("roles");
            if (character.isEmpty() && roles != null && roles.length() > 0) character = roles.getJSONObject(0).optString("character");
            JSONArray credits = tmdb("/person/" + person.optInt("id") + "/combined_credits?language=" + tmdbLanguage()).optJSONArray("cast");
            List<JSONObject> list = new ArrayList<>();
            for (int j = 0; credits != null && j < credits.length(); j++) list.add(credits.getJSONObject(j));
            Collections.sort(list, (x, y) -> Double.compare(y.optDouble("popularity"), x.optDouble("popularity")));
            JSONArray known = new JSONArray(), watched = new JSONArray();
            for (JSONObject credit : list) {
                String t = credit.optString("title", credit.optString("name"));
                if (t.isEmpty() || credit.optInt("id") == id) continue;
                if (known.length() < 4) known.put(t);
                if (t.length() > 2 && history.contains(t.toLowerCase(Locale.ROOT)) && watched.length() < 3) watched.put(t);
            }
            out.put(new JSONObject().put("name", person.optString("name")).put("character", character)
                    .put("known_for", known).put("in_their_history", watched));
        }
        return new Result(new JSONObject().put("cast", out).toString());
    }

    /** InSight (docs/notes/TODO.md Phase 4): the cast and music credits of what's on now, the last thing watched, or a named title. */
    private Result insight(String asked) throws Exception {
        if (Recs.key().isEmpty()) return error("no TMDB key on this TV");
        String title = asked.trim(), from = "named", kind = null;
        long id = 0;
        if (title.isEmpty()) {
            try {
                MediaController mc = session();
                if (mc != null && mc.getMetadata() != null) {
                    CharSequence t = mc.getMetadata().getText(MediaMetadata.METADATA_KEY_TITLE);
                    if (!TextUtils.isEmpty(t)) {
                        title = t.toString();
                        from = "playing now";
                    }
                }
            } catch (SecurityException e) {
                // Now Playing is off: the watch log still says what was on last.
            }
        }
        if (title.isEmpty()) {
            for (WatchLog.Entry e : WatchLog.list(context)) {
                if (e.hidden) continue;
                title = e.title;
                id = e.tmdbId;
                kind = e.kind;
                from = "watched last";
                break;
            }
        }
        if (title.isEmpty()) return error("nothing is playing and nothing was watched lately; ask which title");
        if (id <= 0 || !("movie".equals(kind) || "tv".equals(kind))) {
            JSONArray found = tmdb("/search/multi?query=" + enc(title) + "&include_adult=false&language=" + tmdbLanguage()).optJSONArray("results");
            id = 0;
            for (int i = 0; found != null && i < found.length() && id == 0; i++) {
                JSONObject o = found.getJSONObject(i);
                kind = o.optString("media_type");
                if ("movie".equals(kind) || "tv".equals(kind)) id = o.optInt("id");
            }
            if (id == 0) return error("TMDB doesn't know \"" + title + "\"");
        }
        boolean tv = "tv".equals(kind);
        JSONObject t = tmdb("/" + kind + "/" + id + "?append_to_response=" + (tv ? "aggregate_credits" : "credits") + "&language=" + tmdbLanguage());
        JSONObject credits = t.optJSONObject(tv ? "aggregate_credits" : "credits");
        JSONArray cast = credits == null ? null : credits.optJSONArray("cast"), people = new JSONArray();
        for (int i = 0; cast != null && i < cast.length() && people.length() < 8; i++) {
            JSONObject p = cast.getJSONObject(i);
            String character = p.optString("character");
            JSONArray roles = p.optJSONArray("roles");
            if (character.isEmpty() && roles != null && roles.length() > 0) character = roles.getJSONObject(0).optString("character");
            people.put(new JSONObject().put("name", p.optString("name")).put("character", character));
        }
        JSONArray music = musicCredits(credits == null ? null : credits.optJSONArray("crew"));
        Recs.Pick pick = pick(t, kind);
        findApp(pick);
        seen.put(pick.id, pick);
        if (!allowed(pick)) return error(GROWN_UP);
        Result r = new Result(new JSONObject().put("title", pick.title).put("year", pick.year).put("kind", kind).put("title_id", pick.id)
                .put("found_from", from).put("cast", people).put("music", music)
                .put("songs", "TMDB has no song list: name songs only if you're sure of them, and say so").toString());
        r.cards.add(mediaCard(pick, true));
        return r;
    }

    /** Who made the music, from TMDB's crew (a film's has `job`, a show's aggregate one `jobs`). Pure, for tests. */
    static JSONArray musicCredits(JSONArray crew) throws JSONException {
        JSONArray out = new JSONArray();
        java.util.Set<String> named = new java.util.HashSet<>();
        for (int i = 0; crew != null && i < crew.length() && out.length() < 4; i++) {
            JSONObject p = crew.getJSONObject(i);
            List<String> jobs = new ArrayList<>();
            if (p.has("job")) jobs.add(p.optString("job"));
            JSONArray js = p.optJSONArray("jobs");
            for (int j = 0; js != null && j < js.length(); j++) jobs.add(js.getJSONObject(j).optString("job"));
            for (String job : jobs) {
                if (!MUSIC_JOBS.contains(job) || !named.add(p.optString("name") + "|" + job)) continue;
                out.put(new JSONObject().put("name", p.optString("name")).put("job", job));
            }
        }
        return out;
    }

    private static final List<String> MUSIC_JOBS = java.util.Arrays.asList("Original Music Composer", "Music", "Composer",
            "Music Supervisor", "Songs", "Theme Song Performance");

    /** Catch Me Up (docs/notes/TODO.md Phase 4): the episodes before the one they're on, never it or anything after. */
    private Result catchUp(String asked, int season, int episode) throws Exception {
        if (Recs.key().isEmpty()) return error("no TMDB key on this TV");
        String want = asked.trim().toLowerCase(Locale.ROOT);
        // Where they are: Watch Next's newest show with a season (apps write the episode they're on or up to next).
        WatchNext.Item at = null;
        if (WatchNext.allowed(context)) {
            for (WatchNext.Item w : WatchNext.load(context)) {
                String t = w.title.toLowerCase(Locale.ROOT);
                if (w.seasonNo > 0 && (want.isEmpty() || t.contains(want) || want.contains(t))) {
                    at = w;
                    break;
                }
            }
        }
        String show = at != null ? at.title : asked.trim();
        WatchLog.Entry logged = null;
        for (WatchLog.Entry e : WatchLog.list(context)) {
            if (e.hidden || !"tv".equals(e.kind)) continue;
            if (show.isEmpty() ? logged == null : e.title.equalsIgnoreCase(show)) logged = e;
            if (!show.isEmpty() && logged != null) break;
        }
        if (show.isEmpty() && logged != null) show = logged.title;
        if (show.isEmpty()) return error("there's no show in Continue Watching; ask which show");
        if (season <= 0 && at != null) {
            season = at.seasonNo;
            episode = at.episodeNo;
        }
        long id = logged != null && logged.title.equalsIgnoreCase(show) ? logged.tmdbId : 0;
        if (id <= 0) {
            JSONArray found = tmdb("/search/tv?query=" + enc(show) + "&language=" + tmdbLanguage()).optJSONArray("results");
            if (found == null || found.length() == 0) return error("TMDB doesn't know the show \"" + show + "\"");
            id = found.getJSONObject(0).optInt("id");
        }
        Recs.Pick pick = pick(tmdb("/tv/" + id + "?language=" + tmdbLanguage()), "tv");
        findApp(pick);
        if (!allowed(pick)) return error(GROWN_UP);
        seen.put(pick.id, pick);
        Result r = new Result("");
        r.cards.add(logged != null ? watchCard(logged, System.currentTimeMillis()) : mediaCard(pick, true));
        JSONObject out = new JSONObject().put("show", pick.title).put("title_id", pick.id);
        int[] range = catchUpRange(season, episode);
        if (season <= 0) {
            r.json = out.put("note", "I don't know which season they're on: ask, then call catch_up again with season and episode").toString();
            return r;
        }
        out.put("on", "S" + season + (episode > 0 ? " E" + episode : ""));
        if (range[0] == 0) {
            r.json = out.put("note", "they're at the very start: nothing to recap").toString();
            return r;
        }
        JSONObject s = tmdb("/tv/" + id + "/season/" + range[0] + "?language=" + tmdbLanguage());
        JSONArray eps = s.optJSONArray("episodes"), list = new JSONArray();
        int last = 0;
        for (int i = 0; eps != null && i < eps.length(); i++) {
            int n = eps.getJSONObject(i).optInt("episode_number");
            if (n <= range[1]) last = Math.max(last, n);
        }
        for (int i = 0; eps != null && i < eps.length(); i++) {
            JSONObject e = eps.getJSONObject(i);
            int n = e.optInt("episode_number");
            if (n > range[1] || n <= last - 8) continue;   // the last 8 at most
            list.put(new JSONObject().put("episode", n).put("name", e.optString("name"))
                    .put("summary", cut(e.optString("overview"), n == last ? 420 : 180)));
        }
        out.put("recap_season", range[0]).put("episodes", list);
        if (range[1] == Integer.MAX_VALUE) out.put("season_overview", cut(s.optString("overview"), 300));
        r.json = out.put("rule", "Spoiler-free: tell only what these episodes say, most about the last one, in a few sentences; nothing from "
                + out.optString("on") + " on, nor later seasons. Then offer to resume (the card opens it).").toString();
        return r;
    }

    /**
     * What to recap for someone about to watch season S, episode E: {season, last episode to include}, the whole season
     * as Integer.MAX_VALUE; {0, 0} when there's nothing before (S1 E1) or the season isn't known. Pure, for tests.
     */
    static int[] catchUpRange(int season, int episode) {
        if (season <= 0) return new int[] {0, 0};
        if (episode > 1) return new int[] {season, episode - 1};
        return season > 1 ? new int[] {season - 1, Integer.MAX_VALUE} : new int[] {0, 0};
    }

    /** Family Pick (docs/notes/TODO.md Phase 4): films for several profiles at once, from the genres their own logs share. */
    private Result familyPick(String names) throws Exception {
        if (Recs.key().isEmpty()) return error("no TMDB key on this TV");
        List<ProfileManager.Profile> all = new ArrayList<>(), chosen = new ArrayList<>();
        for (ProfileManager.Profile p : ProfileManager.all(context)) if (!p.guest()) all.add(p);
        String want = names.trim().toLowerCase(Locale.ROOT);
        boolean everyone = want.isEmpty() || want.matches(".*\\b(everyone|everybody|all|family|whole family)\\b.*");
        for (ProfileManager.Profile p : all) {
            if (everyone) { chosen.add(p); continue; }
            for (String n : want.split("[,&+]|\\band\\b")) {
                String one = n.trim();
                if (!one.isEmpty() && p.name.toLowerCase(Locale.ROOT).contains(one)) { chosen.add(p); break; }
            }
        }
        List<String> profileNames = new ArrayList<>();
        for (ProfileManager.Profile p : all) profileNames.add(p.name);
        if (chosen.size() < 2) return error("Family Pick needs two or more profiles; this TV has: " + TextUtils.join(", ", profileNames));
        // Each profile's genres from its own log (the newest 10 titles with a TMDB id), and everything any of them watched.
        List<Map<Integer, Integer>> tastes = new ArrayList<>();
        Map<Integer, String> genreNames = new java.util.HashMap<>();
        java.util.Set<String> watched = new java.util.HashSet<>();
        boolean kids = AppLock.kids(context);   // it's their screen, whoever is named
        List<String> used = new ArrayList<>();
        boolean little = kids && Kids.little(context);
        List<WellyMemory> said = new ArrayList<>();
        for (ProfileManager.Profile p : chosen) {
            kids |= p.kids();
            little |= p.kids() && Kids.little(context, p);
            said.add(WellyMemory.of(context, p));
            used.add(p.name);
            watched.addAll(History.watched(History.load(context, p.id)));
            Map<Integer, Integer> taste = new java.util.HashMap<>();
            int looked = 0;
            for (WatchLog.Entry e : WatchLog.list(context, p)) {
                watched.add(e.title.toLowerCase(Locale.ROOT));
                boolean tv = "tv".equals(e.kind);
                if (e.tmdbId <= 0 || !(tv || "movie".equals(e.kind)) || looked >= 10) continue;
                looked++;
                JSONArray gs;
                try {
                    gs = tmdb("/" + e.kind + "/" + e.tmdbId + "?language=" + tmdbLanguage()).optJSONArray("genres");
                } catch (IOException x) {
                    continue;
                }
                for (int i = 0; gs != null && i < gs.length(); i++) {
                    int g = movieGenre(gs.getJSONObject(i).optInt("id"), tv);
                    if (g <= 0) continue;
                    taste.put(g, (taste.containsKey(g) ? taste.get(g) : 0) + 1);
                    if (!genreNames.containsKey(g)) genreNames.put(g, gs.getJSONObject(i).optString("name"));
                }
            }
            tastes.add(taste);
        }
        List<Integer> shared = sharedGenres(tastes);
        WellyLearn.Never never = learn.never(said.toArray(new WellyMemory[0]));   // left out without a word about whose it is
        shared.removeAll(never.genres);
        if (kids) {   // a kids profile watching: family films, G and PG only
            shared.remove(Integer.valueOf(10751));
            shared.add(0, 10751);
            genreNames.put(10751, "Family");
        }
        String base = "/discover/movie?sort_by=popularity.desc&watch_region=" + Recs.REGION + "&with_watch_monetization_types=flatrate"
                + "&vote_average.gte=6.5&vote_count.gte=300&include_adult=false&language=" + tmdbLanguage()
                + (kids ? "&certification_country=US&certification.lte=" + (little ? "G" : "PG") : "") + never.without();
        List<Recs.Pick> picks = new ArrayList<>();
        java.util.Set<Integer> ids = new java.util.HashSet<>();
        // Their two most shared genres together, then the first alone, then anything well liked.
        List<String> tries = new ArrayList<>();
        if (shared.size() >= 2) tries.add("&with_genres=" + shared.get(0) + "," + shared.get(1));
        if (!shared.isEmpty()) tries.add("&with_genres=" + shared.get(0));
        tries.add("");
        for (String t : tries) {
            JSONArray found = tmdb(base + t).optJSONArray("results");
            for (int i = 0; found != null && i < found.length() && picks.size() < 3; i++) {
                JSONObject o = found.getJSONObject(i);
                String title = o.optString("title").toLowerCase(Locale.ROOT);
                if (!ids.add(o.optInt("id")) || seenBy(watched, title) || never.has(o.optLong("id"), title, genres(o, false), 0)) continue;
                Recs.Pick p = pick(o, "movie");
                findApp(p);
                if (p.pkg != null && allowed(p)) picks.add(p);   // only what this TV can play
            }
            if (picks.size() >= 3) break;
        }
        JSONArray genres = new JSONArray(), out = new JSONArray();
        for (int i = 0; i < shared.size() && i < 3; i++) genres.put(genreNames.containsKey(shared.get(i)) ? genreNames.get(shared.get(i)) : "");
        Result r = new Result("");
        for (Recs.Pick p : picks) {
            seen.put(p.id, p);
            out.put(new JSONObject().put("title_id", p.id).put("title", p.title).put("year", p.year)
                    .put("rating", Math.round(p.rating * 10) / 10.0).put("app", Recs.serviceName(p)).put("overview", cut(p.overview, 160)));
            r.cards.add(mediaCard(p, true));
        }
        r.json = new JSONObject().put("profiles", new JSONArray(used)).put("shared_genres", genres).put("picks", out)
                .put("rule", "Say whose taste these suit and the shared genres; never what any profile watched. Nobody here has watched these.")
                .toString();
        return r;
    }

    /** A film's title or its franchise among the titles watched ("Dune: Part Two" counts "dune"). */
    private static boolean seenBy(java.util.Set<String> watched, String title) {
        if (watched.contains(title)) return true;
        int cut = title.indexOf(':');
        return cut > 2 && watched.contains(title.substring(0, cut).trim());
    }

    /** A TMDB genre as a film genre: a show's (Action & Adventure, Sci-Fi & Fantasy…) turned into the nearest film one. */
    static int movieGenre(int id, boolean tv) {
        if (!tv) return id;
        for (String[] row : GENRES) if (row[2].equals(String.valueOf(id)) && row[1].equals(row[2])) return id;
        for (String[] row : GENRES) if (row[2].equals(String.valueOf(id))) return Integer.parseInt(row[1]);
        return 0;   // Kids, News, Reality, Soap, Talk: no film genre
    }

    /** Genres by how many profiles have them, then by how often in all; only those at least two share, when two do. Pure. */
    static List<Integer> sharedGenres(List<Map<Integer, Integer>> tastes) {
        final Map<Integer, Integer> people = new java.util.HashMap<>(), times = new java.util.HashMap<>();
        for (Map<Integer, Integer> t : tastes) {
            for (Map.Entry<Integer, Integer> e : t.entrySet()) {
                people.put(e.getKey(), (people.containsKey(e.getKey()) ? people.get(e.getKey()) : 0) + 1);
                times.put(e.getKey(), (times.containsKey(e.getKey()) ? times.get(e.getKey()) : 0) + e.getValue());
            }
        }
        List<Integer> out = new ArrayList<>(people.keySet());
        Collections.sort(out, (a, b) -> !people.get(a).equals(people.get(b)) ? people.get(b) - people.get(a)
                : !times.get(a).equals(times.get(b)) ? times.get(b) - times.get(a) : a - b);
        if (!out.isEmpty() && people.get(out.get(0)) >= 2) {
            for (java.util.Iterator<Integer> i = out.iterator(); i.hasNext(); ) if (people.get(i.next()) < 2) i.remove();
        }
        return out;
    }

    private Result recap(int id, int season) throws Exception {
        if (Recs.key().isEmpty()) return error("no TMDB key on this TV");
        if (AppLock.kids(context)) {
            Recs.Pick p = pick(tmdb("/tv/" + id + "?language=" + tmdbLanguage()), "tv");
            findApp(p);
            if (!allowed(p)) return error(GROWN_UP);
        }
        JSONObject s = tmdb("/tv/" + id + "/season/" + season + "?language=" + tmdbLanguage());
        JSONArray eps = s.optJSONArray("episodes"), out = new JSONArray();
        for (int i = 0; eps != null && i < eps.length() && i < 14; i++) {
            JSONObject e = eps.getJSONObject(i);
            out.put(new JSONObject().put("episode", e.optInt("episode_number")).put("name", e.optString("name"))
                    .put("summary", cut(e.optString("overview"), 220)));
        }
        return new Result(new JSONObject().put("season", season).put("overview", cut(s.optString("overview"), 400))
                .put("episodes", out).put("rule", "summarise only this season; nothing from later seasons").toString());
    }

    JSONObject tmdb(String path) throws IOException, JSONException {
        String key = Recs.key();
        boolean bearer = key.startsWith("eyJ");   // read access token (v4) or API key (v3)
        String url = TMDB + path + (bearer ? "" : (path.contains("?") ? "&" : "?") + "api_key=" + enc(key));
        return new JSONObject(get(url, bearer ? "Bearer " + key : null));
    }

    static String tmdbLanguage() {
        String lang = Ui.language;
        if (lang.equals("en")) return "en-US";
        if (lang.equals("pt")) return "pt-BR";
        return lang.indexOf('-') > 0 ? lang : lang + "-" + Ui.locale().getCountry();
    }

    // MARK: - Listings (TVmaze), scores (ESPN), weather (Open-Meteo)

    private Result whatsOn(String date, boolean streaming) throws Exception {
        String day = date.matches("\\d{4}-\\d{2}-\\d{2}") ? date : new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        JSONArray all = new JSONArray(get("https://api.tvmaze.com/schedule" + (streaming ? "/web" : "") + "?country=US&date=" + day, null));
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US);
        long now = System.currentTimeMillis();
        List<Object[]> items = new ArrayList<>();   // {at, show, network}
        java.util.Set<String> shows = new java.util.HashSet<>();
        for (int i = 0; i < all.length(); i++) {
            JSONObject e = all.getJSONObject(i);
            JSONObject show = e.optJSONObject("show");
            if (show == null && e.optJSONObject("_embedded") != null) show = e.getJSONObject("_embedded").optJSONObject("show");
            if (show == null) continue;
            long at;
            try {
                at = iso.parse(e.optString("airstamp")).getTime();
            } catch (Exception ex) {
                continue;
            }
            if (!streaming && at < now - 30 * 60_000L) continue;
            String name = show.optString("name");
            if (!shows.add(name)) continue;
            JSONObject net = show.optJSONObject("network");
            if (net == null) net = show.optJSONObject("webChannel");
            items.add(new Object[] {at, name, net == null ? "" : net.optString("name")});
        }
        Collections.sort(items, (x, y) -> Long.compare((Long) x[0], (Long) y[0]));
        JSONArray out = new JSONArray();
        WellyCards.Card card = new WellyCards.Card();
        card.type = WellyCards.SCHEDULE;
        List<String[]> rows = new ArrayList<>();
        for (Object[] it : items) {
            if (out.length() >= 20) break;
            String time = Ui.time((Long) it[0]);
            out.put(new JSONObject().put("time", time).put("show", it[1]).put("network", it[2]));
            if (rows.size() < 5) rows.add(new String[] {time, (String) it[1], (String) it[2]});
        }
        card.rows = rows.toArray(new String[0][]);
        Result r = new Result(new JSONObject().put("date", day).put("listings", out).toString());
        if (!rows.isEmpty()) r.cards.add(card);
        return r;
    }

    // A team is looked for in this order: colleges last, since they share the professionals' names ("Lakers", "Bulls").
    private static final String[][] LEAGUES = {
        {"nfl", "football/nfl", "NFL"}, {"nba", "basketball/nba", "NBA"}, {"wnba", "basketball/wnba", "WNBA"},
        {"mlb", "baseball/mlb", "MLB"}, {"nhl", "hockey/nhl", "NHL"}, {"mls", "soccer/usa.1", "MLS"},
        {"epl", "soccer/eng.1", "Premier League"},
        {"ncaaf", "football/college-football", "NCAAF"}, {"ncaab", "basketball/mens-college-basketball", "NCAAB"},
    };

    /** A game's score card: the scoreboard's events and a team schedule's both; null without teams. */
    private static WellyCards.Card scoreCard(JSONObject e, String league) {
        JSONObject comp = e.optJSONArray("competitions") == null ? null : e.optJSONArray("competitions").optJSONObject(0);
        if (comp == null) return null;
        JSONObject status = comp.optJSONObject("status") != null ? comp.optJSONObject("status") : e.optJSONObject("status");
        JSONObject type = status == null ? null : status.optJSONObject("type");
        String state = type == null ? "" : type.optString("state");
        WellyCards.Card c = new WellyCards.Card();
        c.type = WellyCards.SCORE;
        c.league = league;
        c.status = type == null ? "" : type.optString("shortDetail");
        c.live = "in".equals(state);
        JSONArray teams = comp.optJSONArray("competitors");
        for (int j = 0; teams != null && j < teams.length(); j++) {
            JSONObject t = teams.optJSONObject(j);
            if (t == null) continue;
            JSONObject team = t.optJSONObject("team");
            String abbr = team == null ? "?" : team.optString("abbreviation", "?");
            String pts = "pre".equals(state) ? "" : t.optJSONObject("score") != null ? t.optJSONObject("score").optString("displayValue") : t.optString("score", "");
            if ("home".equals(t.optString("homeAway"))) {
                c.home = abbr;
                c.homeScore = pts;
            } else {
                c.away = abbr;
                c.awayScore = pts;
            }
        }
        return c;
    }

    private Result scores(String league) throws Exception {
        String[] l = null;
        for (String[] row : LEAGUES) if (row[0].equalsIgnoreCase(league.trim())) l = row;
        if (l == null) return error("unknown league " + league + "; try nfl, nba, mlb, nhl, mls, wnba, ncaaf, ncaab or epl");
        JSONObject board = new JSONObject(get("https://site.api.espn.com/apis/site/v2/sports/" + l[1] + "/scoreboard", null));
        JSONArray events = board.optJSONArray("events"), out = new JSONArray();
        List<WellyCards.Card> live = new ArrayList<>(), rest = new ArrayList<>();
        for (int i = 0; events != null && i < events.length(); i++) {
            JSONObject e = events.getJSONObject(i);
            WellyCards.Card c = scoreCard(e, l[2]);
            if (c == null) continue;
            if (out.length() < 12) {
                out.put(new JSONObject().put("away", c.away).put("home", c.home).put("away_score", c.awayScore)
                        .put("home_score", c.homeScore).put("status", c.status).put("name", e.optString("name")));
            }
            (c.live ? live : rest).add(c);
        }
        Result r = new Result(new JSONObject().put("league", l[2]).put("games", out).toString());
        live.addAll(rest);
        for (WellyCards.Card c : live) if (r.cards.size() < 4) r.cards.add(c);
        return r;
    }

    /** The title they mean: an id, a name, else the last search's first card when its kind fits, else what they watched last. */
    private Recs.Pick target(int id, String kind, String title, String wants) throws Exception {
        if (id > 0) {
            Recs.Pick p = seen.get(id);
            if (p != null) return p;
            String k = "tv".equals(kind) ? "tv" : "movie";
            return pick(tmdb("/" + k + "/" + id + "?language=" + tmdbLanguage()), k);
        }
        if (title.trim().isEmpty()) {
            for (Recs.Pick p : last) if (wants.isEmpty() || wants.equals(p.kind)) return p;
            return watchedLast(wants);
        }
        String in = "movie".equals(kind) || "tv".equals(kind) ? kind : wants.isEmpty() ? "multi" : wants;
        JSONArray found = tmdb("/search/" + in + "?query=" + enc(title.trim()) + "&include_adult=false&language=" + tmdbLanguage()).optJSONArray("results");
        for (int i = 0; found != null && i < found.length(); i++) {
            JSONObject o = found.getJSONObject(i);
            String k = o.optString("media_type", in);
            if ("movie".equals(k) || "tv".equals(k)) return pick(o, k);
        }
        return null;
    }

    /** The newest title in their Continue Watching that TMDB knows, of this kind ("" any), or null. */
    private Recs.Pick watchedLast(String wants) throws Exception {
        for (WatchLog.Entry e : WatchLog.list(context)) {
            if (e.hidden || e.tmdbId <= 0 || !("movie".equals(e.kind) || "tv".equals(e.kind))) continue;
            if (!wants.isEmpty() && !wants.equals(e.kind)) continue;
            return pick(tmdb("/" + e.kind + "/" + e.tmdbId + "?language=" + tmdbLanguage()), e.kind);
        }
        return null;
    }

    private Result titleInfo(String what, int id, String kind, String title) throws Exception {
        if (Recs.key().isEmpty()) return error("no TMDB key on this TV");
        String wants = what.equals("series") ? "movie" : what.equals("next_episode") ? "tv" : "";
        Recs.Pick p = target(id, kind, title, wants);
        if (p == null) return error("which title? nothing was found or watched lately");
        if (AppLock.kids(context)) {
            findApp(p);
            if (!allowed(p)) return error(GROWN_UP);
        }
        Result r = new Result("");
        switch (what) {
            case "series": {
                if (!"movie".equals(p.kind)) return error(p.title + " is a show: its seasons are its series");
                JSONObject film = tmdb("/movie/" + p.id + "?language=" + tmdbLanguage());
                JSONObject set = film.optJSONObject("belongs_to_collection");
                if (set == null) return error(p.title + " isn't part of a film series on TMDB");
                JSONObject c = tmdb("/collection/" + set.optInt("id") + "?language=" + tmdbLanguage());
                List<JSONObject> parts = new ArrayList<>();
                JSONArray all = c.optJSONArray("parts");
                for (int i = 0; all != null && i < all.length(); i++) parts.add(all.getJSONObject(i));
                java.util.Collections.sort(parts, (a, b) -> released(a).compareTo(released(b)));
                JSONArray out = new JSONArray();
                for (JSONObject o : parts) {
                    Recs.Pick part = pick(o, "movie");
                    boolean watched = memory != null && memory.watched(part.id, part.title);
                    out.put(new JSONObject().put("title_id", part.id).put("title", part.title).put("year", part.year.isEmpty() ? "not out yet" : part.year)
                            .put("watched_already", watched).put("this_one", part.id == p.id));
                    if (r.cards.size() < 3 && !watched && !part.year.isEmpty()) {
                        findApp(part);
                        if (allowed(part)) {
                            seen.put(part.id, part);
                            r.cards.add(mediaCard(part, true));
                        }
                    }
                }
                r.json = new JSONObject().put("series", c.optString("name")).put("in_order", out).put("note", "cards: the first ones they haven't watched").toString();
                return r;
            }
            case "next_episode": {
                if (!"tv".equals(p.kind)) return error(p.title + " is a film, not a show");
                JSONObject show = tmdb("/tv/" + p.id + "?language=" + tmdbLanguage());
                r.json = new JSONObject().put("show", show.optString("name", p.title)).put("status", show.optString("status"))
                        .put("next_episode", episode(show.optJSONObject("next_episode_to_air"))).put("last_episode", episode(show.optJSONObject("last_episode_to_air")))
                        .put("note", "no next_episode: none is announced; say so, with the status").toString();
                return r;
            }
            case "trailer": {
                String video = Recs.trailer(p.kind, p.id);
                if (video == null) return error("TMDB didn't answer");
                if (video.isEmpty()) return error(p.title + " has no trailer on TMDB");
                android.content.Intent view = new android.content.Intent(android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://www.youtube.com/watch?v=" + video)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                String pkg = HomeApps.smartTube(context, view);
                if (pkg == null || !AppLock.shown(context, pkg)) pkg = "com.google.android.youtube.tv";
                if (!AppLock.shown(context, pkg) || new android.content.Intent(view).setPackage(pkg).resolveActivity(context.getPackageManager()) == null) {
                    return error(AppLock.kids(context) ? GROWN_UP : "YouTube isn't on this TV");
                }
                if (AppLock.needs(context, HomeApps.app(pkg, "YouTube"))) return error("YouTube is locked for this profile: it asks for the passcode first");
                final android.content.Intent go = view.setPackage(pkg);
                if (!onMain(() -> {
                    activity.startActivity(go);
                    return true;
                })) return error("YouTube didn't open");
                r.json = new JSONObject().put("playing_trailer_of", p.title).toString();
                r.acted = true;
                return r;
            }
            default: return error("what is series, next_episode or trailer");
        }
    }

    private static String released(JSONObject o) {
        String d = o.optString("release_date");
        return d.isEmpty() ? "9999" : d;   // not out yet: last
    }

    private static Object episode(JSONObject e) throws JSONException {
        if (e == null) return JSONObject.NULL;
        return new JSONObject().put("date", e.optString("air_date")).put("season", e.optInt("season_number"))
                .put("episode", e.optInt("episode_number")).put("name", e.optString("name"));
    }

    /** Routines: kept per profile, only steps Welly understands on its own, so they run the same with or without an AI. */
    private Result routine(String action, String name, String steps) throws Exception {
        if (memory == null) return error("routines aren't kept for this profile");
        Map<String, String> all = memory.routines();
        if (action.equals("list")) {
            JSONArray out = new JSONArray();
            for (Map.Entry<String, String> e : all.entrySet()) out.put(new JSONObject().put("name", e.getKey()).put("steps", e.getValue()));
            Result r = new Result(new JSONObject().put("routines", out).put("most", WellyMemory.ROUTINES).toString());
            r.say = all.isEmpty() ? Ui.tr("You have no routines yet.") : TextUtils.join(", ", all.keySet());
            return r;
        }
        if (name.isEmpty()) return error("which routine? say its name");
        if (action.equals("delete")) {
            final String was = all.get(name);
            if (was == null || !memory.dropRoutine(name)) return error("no routine called " + name);
            Result r = new Result(new JSONObject().put("deleted", name).toString());
            r.say = Ui.trf("Deleted {name}.", "name", name);
            r.acted = true;
            r.back = () -> memory.keepRoutine(name, was);
            return r;
        }
        if (!action.equals("save")) return error("action is save, list or delete");
        if (!WellyWords.steps(steps)) return error("each step must be a plain request Welly understands on its own (lights off, open Netflix, "
                + "volume 20, do not disturb on…); say them that way");
        final String was = all.get(name);
        if (!memory.keepRoutine(name, steps)) return error("they have " + WellyMemory.ROUTINES + " routines already: one must go first");
        Result r = new Result(new JSONObject().put("saved", name).put("steps", steps).toString());
        r.say = Ui.trf("Done. Say “{name}” and I’ll do it.", "name", name);
        r.acted = true;
        r.back = () -> {
            if (was == null) memory.dropRoutine(name);
            else memory.keepRoutine(name, was);
        };
        return r;
    }

    /** Wikipedia in the TV's language (else English): the best match's description and lead, never a disambiguation page. */
    private Result wikipedia(String query) throws Exception {
        String q = query.trim();
        if (q.isEmpty()) return error("nothing to look up");
        String wiki = wikiLanguage(Ui.language);
        for (String lang : wiki.equals("en") ? new String[] {"en"} : new String[] {wiki, "en"}) {
            String host = "https://" + lang + ".wikipedia.org";
            JSONArray pages = new JSONObject(get(host + "/w/rest.php/v1/search/page?limit=3&q=" + enc(q), null)).optJSONArray("pages");
            for (int i = 0; pages != null && i < pages.length(); i++) {
                JSONObject sum = new JSONObject(get(host + "/api/rest_v1/page/summary/" + enc(pages.getJSONObject(i).optString("key")).replace("+", "%20"), null));
                if (!"standard".equals(sum.optString("type")) || sum.optString("extract").isEmpty()) continue;
                Result r = new Result(new JSONObject().put("title", sum.optString("title")).put("description", sum.optString("description"))
                        .put("extract", cut(sum.optString("extract"), 1200)).put("source", "Wikipedia (" + lang + ")").toString());
                r.say = firstSentences(sum.optString("extract"), 2);
                return r;
            }
        }
        return error("Wikipedia has nothing on " + q);
    }

    /** The TV's language as Wikipedia names its editions: zh-CN and zh-TW are both zh. Pure, for tests. */
    static String wikiLanguage(String ui) {
        String l = ui == null || ui.isEmpty() ? "en" : ui.toLowerCase(Locale.ROOT);
        return l.startsWith("zh") ? "zh" : l.contains("-") ? l.substring(0, l.indexOf('-')) : l;
    }

    /** The first n sentences, for Welly to say when no AI words it. Pure, for tests. */
    static String firstSentences(String text, int n) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("[^.!?。！？]+[.!?。！？]+(?:\\s+|$)").matcher(text);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < n && m.find(); i++) out.append(m.group());
        return out.length() == 0 ? text : out.toString().trim();
    }

    /** "Not for me" or "I loved that": kept as a title they like or don't; not for me also swaps the card for the next one. */
    private Result rate(boolean like, int id, String title) throws Exception {
        if (memory == null) return error("nothing is kept for this profile");
        Recs.Pick p = id > 0 || !title.trim().isEmpty() ? target(id, "", title, "") : null;
        if (p == null && !like && !last.isEmpty()) p = last.get(0);
        if (p == null && like) p = watchedLast("");
        if (p == null) return error("which title? say its name");
        Result kept = learn.remember(memory, "title", p.title, like ? 1 : -1);
        if (kept.failed) return kept;
        final String name = p.title;
        Result r;
        Ask again = lastAsk;
        boolean shown = false;
        for (Recs.Pick x : last) shown |= x.id == p.id;
        if (!like && shown && again != null && (again.query.isEmpty() || again.similarTo > 0)) {
            r = searchTitles(again);   // the same search again, now without it
            r.json = new JSONObject(r.json).put("took_off", name).toString();
        } else {
            r = new Result(new JSONObject().put(like ? "loved" : "not_for_me", name).put("note", "kept: picks follow it").toString());
        }
        r.say = like ? Ui.trf("Got it, you loved {title}.", "title", name) : Ui.trf("Got it, {title} isn’t for you.", "title", name);
        r.acted = true;
        r.back = () -> {
            try {
                learn.forget(memory, name);
            } catch (Exception e) {
                AppLog.w("Welly rate undo: " + e.getMessage());
            }
        };
        return r;
    }

    /** Each league's teams from ESPN, asked once per run. */
    private static final Map<String, JSONArray> TEAMS = new ConcurrentHashMap<>();

    /** A team's last result and next game (ESPN's team schedule); the team they told Welly when none is named. */
    Result team(String name, String league) throws Exception {
        if (name.isEmpty() && memory != null) {
            for (WellyMemory.Told t : memory.told()) if (t.kind.equals("team") && t.like >= 0) name = t.text;   // the newest wins
        }
        if (name.isEmpty()) return error("they haven't told you their team: ask which, and offer to remember it");
        for (String[] l : LEAGUES) {
            if (!league.isEmpty() && !l[0].equalsIgnoreCase(league)) continue;
            JSONArray teams = TEAMS.get(l[1]);
            if (teams == null) {
                JSONObject all = new JSONObject(get("https://site.api.espn.com/apis/site/v2/sports/" + l[1] + "/teams?limit=500", null));
                JSONArray sports = all.optJSONArray("sports");
                JSONArray leagues = sports == null || sports.length() == 0 ? null : sports.getJSONObject(0).optJSONArray("leagues");
                teams = leagues == null || leagues.length() == 0 ? new JSONArray() : leagues.getJSONObject(0).optJSONArray("teams");
                if (teams == null) teams = new JSONArray();
                TEAMS.put(l[1], teams);
            }
            JSONObject team = matchTeam(teams, name);
            if (team == null) continue;
            String url = "https://site.api.espn.com/apis/site/v2/sports/" + l[1] + "/teams/" + team.optString("id") + "/schedule";
            JSONArray events = new JSONObject(get(url, null)).optJSONArray("events");
            JSONObject before = nearest(events, true), next = nearest(events, false);
            if (next == null && l[1].startsWith("soccer/")) {   // ESPN keeps soccer's fixtures apart from its results
                next = nearest(new JSONObject(get(url + "?fixture=true", null)).optJSONArray("events"), false);
            }
            Result r = new Result(new JSONObject().put("team", team.optString("displayName")).put("league", l[2])
                    .put("last_game", game(before, team.optString("id"))).put("next_game", game(next, team.optString("id"))).toString());
            for (JSONObject e : new JSONObject[] {before, next}) {
                if (e == null) continue;
                WellyCards.Card c = scoreCard(e, l[2]);
                if (c != null) r.cards.add(c);
            }
            return r;
        }
        return error("no team called " + name + (league.isEmpty() ? "" : " in " + league) + " on ESPN");
    }

    /** The team these words name: the whole name, its short name, city or abbreviation, else a word of it. Pure, for tests. */
    static JSONObject matchTeam(JSONArray teams, String name) {
        String n = name.toLowerCase(Locale.ROOT).replaceAll("^the ", "").trim();
        JSONObject part = null;
        for (int i = 0; teams != null && i < teams.length(); i++) {
            JSONObject t = teams.optJSONObject(i);
            t = t == null ? null : t.optJSONObject("team");
            if (t == null) continue;
            for (String k : new String[] {"displayName", "shortDisplayName", "name", "abbreviation", "location", "nickname"}) {
                String v = t.optString(k).toLowerCase(Locale.ROOT);
                if (v.isEmpty()) continue;
                if (v.equals(n)) return t;
                if (part == null && k.equals("displayName") && (" " + v + " ").contains(" " + n + " ")) part = t;
            }
        }
        return part;
    }

    /** The latest game that's over, or the earliest that isn't: ESPN lists soccer newest first, the rest oldest first. Pure, for tests. */
    static JSONObject nearest(JSONArray events, boolean over) {
        JSONObject best = null;
        for (int i = 0; events != null && i < events.length(); i++) {
            JSONObject e = events.optJSONObject(i);
            if (e == null || state(e).equals("post") != over) continue;
            int later = best == null ? 0 : e.optString("date").compareTo(best.optString("date"));
            if (best == null || (over ? later > 0 : later < 0)) best = e;
        }
        return best;
    }

    private static String state(JSONObject event) {
        JSONObject c = event.optJSONArray("competitions") == null ? null : event.optJSONArray("competitions").optJSONObject(0);
        JSONObject status = c == null ? event.optJSONObject("status") : c.optJSONObject("status");
        if (status == null) status = event.optJSONObject("status");
        JSONObject type = status == null ? null : status.optJSONObject("type");
        return type == null ? "" : type.optString("state");
    }

    /** One game as the model reads it, from this team's side. Pure, for tests. */
    static Object game(JSONObject event, String teamId) throws JSONException {
        if (event == null) return JSONObject.NULL;
        JSONObject c = event.optJSONArray("competitions") == null ? null : event.optJSONArray("competitions").optJSONObject(0);
        JSONObject out = new JSONObject().put("date", event.optString("date")).put("name", event.optString("name"));
        JSONArray sides = c == null ? null : c.optJSONArray("competitors");
        for (int i = 0; sides != null && i < sides.length(); i++) {
            JSONObject t = sides.getJSONObject(i);
            boolean us = teamId.equals(t.optString("id"));
            String score = t.optJSONObject("score") != null ? t.optJSONObject("score").optString("displayValue") : t.optString("score");
            if (us) {
                out.put("home", "home".equals(t.optString("homeAway")));
                if (!score.isEmpty()) out.put("their_score", score);
                if (t.has("winner")) out.put("won", t.optBoolean("winner"));
            } else {
                JSONObject team = t.optJSONObject("team");
                out.put("against", team == null ? "" : team.optString("displayName"));
                if (!score.isEmpty()) out.put("other_score", score);
            }
        }
        return out;
    }

    private Result weather(String place) throws Exception {
        String city = Prefs.city(), lat = Prefs.latitude(), lon = Prefs.longitude();
        if (!place.trim().isEmpty() && !place.trim().equalsIgnoreCase(city)) {
            JSONObject geo = new JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?count=1&language=" + Ui.language
                    + "&name=" + enc(place.trim()), null));
            JSONArray hits = geo.optJSONArray("results");
            if (hits == null || hits.length() == 0) return error("no place called " + place);
            JSONObject hit = hits.getJSONObject(0);
            city = hit.optString("name", place);
            lat = String.valueOf(hit.optDouble("latitude"));
            lon = String.valueOf(hit.optDouble("longitude"));
        }
        if (lat.isEmpty() || lon.isEmpty()) return error("the TV has no city set");
        JSONObject f = new JSONObject(get("https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon
                + "&current=temperature_2m,weather_code,is_day&hourly=temperature_2m,weather_code,is_day"
                + "&daily=temperature_2m_max,temperature_2m_min&forecast_days=2&timezone=auto&timeformat=unixtime", null));
        JSONObject now = f.getJSONObject("current");
        JSONObject daily = f.getJSONObject("daily");
        double temp = now.optDouble("temperature_2m"), high = daily.getJSONArray("temperature_2m_max").optDouble(0),
                low = daily.getJSONArray("temperature_2m_min").optDouble(0);
        int code = now.optInt("weather_code", -1);
        boolean day = now.optInt("is_day", 1) == 1;
        WellyCards.Card c = new WellyCards.Card();
        c.type = WellyCards.WEATHER;
        c.place = city;
        c.temp = HomeData.degrees(temp);
        c.code = code;
        c.day = day;
        c.condition = HomeData.condition(code, day);
        c.highLow = Ui.trf("H:{max}", "max", HomeData.degrees(high)) + "  " + Ui.trf("L:{min}", "min", HomeData.degrees(low));
        JSONObject hourly = f.getJSONObject("hourly");
        JSONArray times = hourly.getJSONArray("time"), temps = hourly.getJSONArray("temperature_2m"), codes = hourly.getJSONArray("weather_code"),
                days = hourly.getJSONArray("is_day");
        List<Integer> next = new ArrayList<>();
        long nowS = System.currentTimeMillis() / 1000;
        for (int i = 0; i < times.length() && next.size() < 4; i++) if (times.getLong(i) > nowS) next.add(i);
        c.hourLabel = new String[next.size()];
        c.hourTemp = new String[next.size()];
        c.hourCode = new int[next.size()];
        c.hourDay = new boolean[next.size()];
        JSONArray hours = new JSONArray();
        for (int n = 0; n < next.size(); n++) {
            int i = next.get(n);
            c.hourLabel[n] = HomeData.hour(times.getLong(i) * 1000);
            c.hourTemp[n] = HomeData.degrees(temps.optDouble(i));
            c.hourCode[n] = codes.optInt(i, -1);
            c.hourDay[n] = days.optInt(i, 1) == 1;
            hours.put(new JSONObject().put("time", c.hourLabel[n]).put("temp", c.hourTemp[n]).put("sky", HomeData.condition(c.hourCode[n], c.hourDay[n])));
        }
        Result r = new Result(new JSONObject().put("place", city).put("now", c.temp).put("sky", c.condition)
                .put("high", HomeData.degrees(high)).put("low", HomeData.degrees(low)).put("next_hours", hours).toString());
        r.cards.add(c);
        return r;
    }

    // MARK: - Lights (SmartHome)

    private Result lights(String room, String fixture, boolean on, int level) throws Exception {
        if (SmartHome.get(context).devices().isEmpty()) {
            Result r = error("no lights are added on this TV yet: the Home tab's Add Accessory adds them");
            r.say = Ui.tr("There are no lights yet. Add one on the Home tab.");
            return r;
        }
        List<SmartHome.Device> pick = SmartHome.named(context, room, fixture);
        if (pick.isEmpty()) {
            Result r = error("no light matches " + room + (fixture.isEmpty() ? "" : " " + fixture) + "; the rooms are " + SmartHome.rooms(context).values());
            if (!room.isEmpty()) r.say = Ui.trf("I can’t find a light called “{name}”.", "name", room);
            return r;
        }
        boolean[] want = new boolean[pick.size()];
        java.util.Arrays.fill(want, on);
        int[] levels = new int[pick.size()];
        java.util.Arrays.fill(levels, on ? Math.min(100, level) : -1);
        return switchLights(pick, want, levels);
    }

    /** Every light with its state, read fresh (2 s at most), named as the house names it: Phone Remote's Lights card. */
    private Result lightsState() throws Exception {
        SmartHome.Bridge bridge = SmartHome.get(context);
        List<SmartHome.Device> all = bridge.devices();
        java.util.concurrent.CountDownLatch read = new java.util.concurrent.CountDownLatch(all.size());
        if (!all.isEmpty()) bridge.refresh((d, ok) -> read.countDown());
        read.await(2, java.util.concurrent.TimeUnit.SECONDS);
        JSONArray out = new JSONArray();
        for (SmartHome.Device d : all) {
            String[] id = d.fixture.split("\\.", 2);
            out.put(new JSONObject().put("fixture", d.fixture).put("room", id[0]).put("kind", id.length > 1 ? id[1] : "")
                    .put("name", lightName(d.fixture)).put("light", d.light).put("on", d.on).put("brightness", d.dims && d.level > 0 ? d.level : JSONObject.NULL).put("known", d.known).put("reachable", d.reachable));
        }
        return new Result(new JSONObject().put("lights", out).toString());
    }

    /** "Living Room · Lamp". */
    private String lightName(String fixture) {
        String[] n = SmartHome.name(context, fixture);
        return n[0].isEmpty() ? n[1] : n[0] + " · " + n[1];
    }

    private Result scene(String name) throws Exception {
        boolean plan = SmartHome.plan(context), movie = "movie".equals(name);
        // For a film, the room the TV is in: the living room if there is one, else every light.
        List<SmartHome.Device> all = SmartHome.named(context, movie && !plan && SmartHome.rooms(context).containsKey("living") ? "living" : "all", "");
        boolean[] want = new boolean[all.size()];
        for (int i = 0; i < all.size(); i++) {
            boolean bulb = "bulb".equals(all.get(i).kind) || all.get(i).fixture.endsWith(".bulb");
            want[i] = "bright".equals(name) || movie && (plan ? !bulb : SmartHome.name(context, all.get(i).fixture)[1].toLowerCase(Locale.ROOT).contains("lamp"));
        }
        Result r = all.isEmpty() ? new Result("{\"lights\":\"none set up\"}") : switchLights(all, want, null);
        if ("sleep".equals(name)) {
            int before = SleepTimer.minutesLeft(context);
            WellyUndo.Back lights = r.back;
            onMain(() -> {
                SleepTimer.set(context, 30);
                return true;
            });
            r.failed = false;
            r.back = () -> {
                sleepTimer(before);
                if (lights != null) lights.run();
            };
            r.json = new JSONObject(r.json).put("sleep_timer_minutes", 30).toString();
            r.acted = true;
        }
        return r;
    }

    /** levels: each one's brightness too, -1 to leave it; or null. */
    private Result switchLights(List<SmartHome.Device> devices, boolean[] want, int[] levels) throws Exception {
        SmartHome.Bridge bridge = SmartHome.get(context);
        List<SmartHome.Device> known = new ArrayList<>();   // an unread light's state can't be put back
        for (SmartHome.Device d : devices) if (d.known) known.add(d);
        boolean[] were = new boolean[known.size()];
        int[] bright = new int[known.size()];
        for (int i = 0; i < were.length; i++) {
            were[i] = known.get(i).on;
            bright[i] = levels == null || !were[i] ? -1 : known.get(i).level;
        }
        CountDownLatch done = new CountDownLatch(devices.size());
        boolean[] ok = new boolean[devices.size()];
        for (int i = 0; i < devices.size(); i++) {
            final int n = i;
            SmartHome.Callback answer = (d, answered) -> {
                ok[n] = answered;
                done.countDown();
            };
            if (want[i] && levels != null && levels[i] > 0 && devices.get(i).dims) bridge.level(devices.get(i), levels[i], answer);
            else bridge.set(devices.get(i), want[i], answer);
        }
        done.await(TIMEOUT, TimeUnit.MILLISECONDS);
        JSONArray out = new JSONArray();
        Result r = new Result("");
        for (int i = 0; i < devices.size(); i++) {
            SmartHome.Device d = devices.get(i);
            out.put(new JSONObject().put("light", d.fixture).put("on", want[i]).put("ok", ok[i]).put("problem", d.problem));
            WellyCards.Card c = homeCard(context, d.fixture, want[i]);
            c.ok = ok[i];
            c.problem = ok[i] ? "" : SmartHome.says(d.problem.isEmpty() ? KasaClient.NO_ANSWER : d.problem);
            r.cards.add(c);
        }
        r.json = new JSONObject().put("lights", out).toString();
        boolean any = false;
        for (boolean o : ok) any |= o;
        r.acted = any;
        r.failed = !any;
        if (any && !known.isEmpty()) r.back = () -> switchLights(known, were, bright);
        return r;
    }

    /** OK on a home card: the light goes back the other way. Main thread; `then` runs when the device answered. */
    void toggle(WellyCards.Card card, Runnable then) {
        SmartHome.Bridge bridge = SmartHome.get(context);
        SmartHome.Device d = bridge.device(card.fixture);
        if (d == null) {   // Preview, or a light that isn't set up: the card shows the wish
            card.on = !card.on;
            then.run();
            return;
        }
        boolean want = !card.on;
        bridge.set(d, want, (dev, answered) -> {
            card.ok = answered;
            card.on = answered ? want : card.on;
            card.problem = answered ? "" : SmartHome.says(dev.problem.isEmpty() ? KasaClient.NO_ANSWER : dev.problem);
            then.run();
        });
    }

    static WellyCards.Card homeCard(Context c, String fixture, boolean on) {
        WellyCards.Card card = new WellyCards.Card();
        card.type = WellyCards.HOME;
        card.fixture = fixture;
        String[] name = SmartHome.name(c, fixture);
        card.room = name[0];
        card.title = name[1];
        card.on = on;
        return card;
    }

    // MARK: - The TV (apps, inputs, sleep, settings, media sessions)

    private Result launchApp(String name) throws Exception {
        String want = name.trim().toLowerCase(Locale.ROOT);
        String[] best = null;
        int bestScore = 0;
        if (want.isEmpty()) return error("which app?");
        for (String[] app : HomeApps.launchable(context)) {
            String label = app[1].toLowerCase(Locale.ROOT);
            int score = label.equals(want) ? 3 : label.startsWith(want) ? 2 : label.contains(want) || want.contains(label) ? 1 : 0;
            if (score > bestScore) {
                best = app;
                bestScore = score;
            }
        }
        if (best == null) return error("no app called " + name + " on this TV");
        if (!AppLock.shown(context, best[0])) return error(GROWN_UP);
        if (!open(HomeApps.app(best[0], best[1]))) return error(best[1] + " didn't open");
        Result r = new Result(new JSONObject().put("opened", best[1]).toString());
        r.acted = true;
        return r;
    }

    // MARK: - Continue on any TV (Handoff): move_to_tv, continue_here, play_here

    private Result moveToTv(String tv) throws Exception {
        TvHome home = TvHome.at(context.getFilesDir());
        List<TvHome.Member> all = home.members();
        if (home.key() == null || all.isEmpty()) return error("no other TV is paired: pair one in Settings, System, Other TVs");
        TvHome.Member t = MoveTv.pick(all, tv);
        if (t == null) {
            List<String> names = new ArrayList<>();
            for (TvHome.Member x : all) names.add(x.name);
            return error("which TV? " + TextUtils.join(", ", names));
        }
        if (t.web) return error(t.name + " can't be sent to (an LG or Samsung TV can't listen): open Welly there and it offers this instead");
        ProfileManager.Profile who = ProfileManager.current(context);
        if (ProfileManager.locked(context) || who.guest()) return error("choose your profile on this TV first");
        MediaController mc;
        try {
            mc = session();
        } catch (SecurityException e) {
            return error("Now Playing is off in Settings, so I can't see what's playing");
        }
        if (mc == null) return error("nothing is playing");
        Offers.Place p = new Offers.Place();
        p.tv = home.tvId();
        p.tvName = home.name(Prefs.tvName());
        p.profile = Offers.profileKey(who.name);
        p.role = who.role;
        p.pkg = p.app = mc.getPackageName();
        p.family = Offers.family(p.pkg);
        p.exact = Offers.exact(p.family);
        MediaMetadata md = mc.getMetadata();
        if (md != null) {
            CharSequence ti = md.getText(MediaMetadata.METADATA_KEY_TITLE);
            if (TextUtils.isEmpty(ti)) ti = md.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
            p.title = ti == null ? "" : ti.toString().trim();
            p.dur = Math.max(0, md.getLong(MediaMetadata.METADATA_KEY_DURATION));
        }
        p.pos = Math.max(0, position(mc.getPlaybackState(), android.os.SystemClock.elapsedRealtime()));
        try {
            android.content.pm.PackageManager pm = context.getPackageManager();
            p.app = pm.getApplicationLabel(pm.getApplicationInfo(p.pkg, 0)).toString();
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
        }
        WatchNext.Item same = WatchNext.allowed(context) ? Handoff.resumeFrom(WatchNext.load(context), p.pkg, p.title) : null;
        if (same != null) {   // the app's own "resume this episode" link, when it keeps one
            if (p.title.isEmpty() && same.title != null) p.title = same.title;
            if (p.pos <= 0) p.pos = same.position;
            if (same.intent != null) p.link = same.intent;
        }
        p.at = System.currentTimeMillis();
        MediaController.TransportControls controls = mc.getTransportControls();
        controls.pause();
        JSONObject there;
        try {
            there = Handoff.send(context, t, "play_here", new JSONObject().put("place", p.json()));
        } catch (IOException e) {
            controls.play();   // nothing moved: carry on here
            return error(t.name + ": " + e.getMessage());
        }
        if (there == null || !there.optBoolean("ok")) {
            controls.play();
            return error(t.name + ": " + Handoff.why(there == null ? "" : there.optString("error"), p.app.isEmpty() ? p.family : p.app));
        }
        Result r = new Result(new JSONObject().put("moved_to", t.name).put("title", p.title).toString());
        r.acted = true;
        return r;
    }

    /**
     * DuoRemote's Watch tab in one call: Keep Watching (each with what play_here needs to resume it), the Dock's apps in
     * order (only the ones this profile may open), and the other TVs Move can go to.
     */
    private Result watchTab() throws JSONException {
        JSONArray keep = new JSONArray();
        if (!ProfileManager.current(context).guest()) {
            for (WatchLog.Entry e : WatchLog.list(context)) {
                if (keep.length() >= 8) break;
                if (e.title.isEmpty() || e.pkg == null || !AppLock.shown(context, e.pkg)) continue;
                JSONObject o = new JSONObject().put("title", e.title).put("app", e.app).put("pkg", e.pkg)
                        .put("link", e.uri == null ? "" : e.uri).put("position_ms", e.position);
                if (e.duration > 0) o.put("percent", Math.round(e.progress() * 100));
                keep.put(o);
            }
        }
        Map<String, String> labels = new HashMap<>();
        for (String[] app : HomeApps.launchable(context)) labels.put(app[0], app[1]);
        JSONArray apps = new JSONArray();
        for (String pkg : HomeApps.shelfPackages(context)) {
            String label = labels.get(pkg);
            if (label != null && AppLock.shown(context, pkg)) apps.put(new JSONObject().put("name", label).put("pkg", pkg));
        }
        JSONArray tvs = new JSONArray();
        for (TvHome.Member m : TvHome.at(context.getFilesDir()).members()) if (!m.web) tvs.put(m.name);   // LG and Samsung can't listen
        return new Result(new JSONObject().put("keep_watching", keep).put("apps", apps).put("tvs", tvs).toString());
    }

    /** Where a session is now: its last position plus the time since, at its speed, while it plays; -1 without one. */
    static long position(PlaybackState s, long nowElapsed) {
        if (s == null || s.getPosition() < 0) return -1;
        long p = s.getPosition();
        if (s.getState() == PlaybackState.STATE_PLAYING && s.getLastPositionUpdateTime() > 0) {
            p += (long) ((nowElapsed - s.getLastPositionUpdateTime()) * s.getPlaybackSpeed());
        }
        return Math.max(0, p);
    }

    /** Not now's list, in the profile's own preferences (Offers.NotNow). */
    static final String NOT_NOW = "handoffNotNow";

    /**
     * The place another TV offers here now for whoever is signed in, from the TV `tv` names when one is said, or null:
     * Continue from Other TVs on, an app of its family here that this profile may open, not hidden from Continue
     * Watching, not dismissed (Not now). Reads files: never on the main thread.
     */
    static Offers.Place offer(Context c, String tv) {
        if (!Prefs.handoffOffer() || ProfileManager.locked(c)) return null;
        TvHome home = TvHome.at(c.getFilesDir());
        if (home.key() == null) return null;
        long now = System.currentTimeMillis();
        List<Offers.Place> held = Handoff.parse(Handoff.held(c), now);
        if (tv != null && !tv.trim().isEmpty()) {
            TvHome.Member m = MoveTv.pick(home.members(), tv);
            List<Offers.Place> there = new ArrayList<>();
            for (Offers.Place p : held) if (m != null && p.tv.equals(m.tv)) there.add(p);
            held = there;
        }
        java.util.Set<String> families = new java.util.HashSet<>(), hidden = new java.util.HashSet<>(), notNow = new java.util.HashSet<>();
        for (String[] app : HomeApps.launchable(c)) if (AppLock.shown(c, app[0])) families.add(Offers.family(app[0]));
        for (String s : Prefs.watchHidden()) {   // pkg|title|when: hidden until played again after that
            int a = s.indexOf('|'), b = s.lastIndexOf('|');
            if (a <= 0 || b <= a) continue;
            Offers.Place k = new Offers.Place();
            k.family = Offers.family(s.substring(0, a));
            k.title = s.substring(a + 1, b);
            long when;
            try {
                when = Long.parseLong(s.substring(b + 1));
            } catch (NumberFormatException e) {
                continue;
            }
            boolean again = false;
            for (Offers.Place p : held) again |= p.titleKey().equals(k.titleKey()) && p.at > when;
            if (!again) hidden.add(k.titleKey());
        }
        ProfileManager.Profile who = ProfileManager.current(c);
        android.content.SharedPreferences prefs = ProfileManager.prefs(c, who);
        List<Offers.NotNow> dismissed = Offers.notNow(prefs.getString(NOT_NOW, ""));
        if (Offers.sift(dismissed, held, notNow)) prefs.edit().putString(NOT_NOW, Offers.save(dismissed)).apply();
        return Offers.pick(held, home.tvId(), who.name, who.role, families, notNow, hidden, now);
    }

    /**
     * Not now on `p`: it isn't offered to this profile again until it's played again (Offers.sift), and the other TVs
     * drop it too (spec §4: gone everywhere).
     */
    static void notNow(Context c, Offers.Place p) {
        android.content.SharedPreferences prefs = ProfileManager.prefs(c, ProfileManager.current(c));
        prefs.edit().putString(NOT_NOW, Offers.save(Offers.dismiss(Offers.notNow(prefs.getString(NOT_NOW, "")), p))).apply();
        Handoff.dismissed(c, p);
    }

    /** Welly's and Claude's continue_here: the same as OK on the offer (R12). */
    private Result continueHere(String tv) {
        Offers.Place p = offer(context, tv);
        if (p == null) {
            if (!Prefs.handoffOffer()) return error("Continue from Other TVs is off in Settings");
            return error(tv == null || tv.trim().isEmpty() ? "nothing to continue from another TV" : "nothing to continue from " + tv.trim());
        }
        return take(p);
    }

    /** Welly's and Claude's Not now: the same as the hold menu's, for the place offered now. */
    private Result notNowHere(String tv) throws JSONException {
        Offers.Place p = offer(context, tv);
        if (p == null) return error("nothing from another TV is offered here now");
        notNow(context, p);
        context.sendBroadcast(new android.content.Intent(Handoff.PLACES).setPackage(HomeMode.PKG));   // the home screen drops it
        Result r = new Result(new JSONObject().put("not_now", p.title.isEmpty() ? p.app : p.title).toString());
        r.acted = true;
        return r;
    }

    /**
     * The one way a place from another TV is taken (OK on the offer, continue_here): checked here first (the app, this
     * profile, the person rules), then that TV pauses it and says where it is now (1.5 s at most, else the place as
     * held), it opens here, and once it plays the others hear it was taken. Off the main thread.
     */
    Result take(Offers.Place p) {
        Result no = refused(p, app(context, p), true);
        if (no != null) return no;
        Handoff.Taking t = Handoff.take(context, p);
        return playPlace(t.place, () -> t.took(context), true);
    }

    /** DuoRemote's play_here (Keep Watching on this TV): the same way in as a place from another TV. */
    private Result playHere(String pkg, String title, String link, long at) throws Exception {
        if (!pkg.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")) return error("that app isn't on this TV");
        Offers.Place p = new Offers.Place();
        p.pkg = pkg;
        p.family = Offers.family(pkg);
        p.title = title;
        p.link = link;
        p.pos = Math.max(0, at);
        return playPlace(p, null, false);
    }

    /**
     * Opens a place here: only in its own app (the family's, installed here), only if this profile may open it, with
     * App Lock's passcode first where it asks; at the app's own resume link when it gave one (never another app), then
     * a jump to its point once that app plays. `played` runs once it plays (at once if this TV can't watch sessions).
     * `fromAnotherTv`: the person rules apply (Offers.mayReceive) and the link keeps nothing but its address. Every
     * refusal has `say`: one plain line to show. Off the main thread.
     */
    Result playPlace(Offers.Place p, Runnable played, boolean fromAnotherTv) {
        String[] here = app(context, p);
        Result no = refused(p, here, fromAnotherTv);
        if (no != null) return no;
        String pkg = here[0], name = here[1];
        android.content.pm.PackageManager pm = context.getPackageManager();
        HomeApps.Item item = HomeApps.app(pkg, name);
        item.title = p.title.isEmpty() ? null : p.title;
        boolean asks = AppLock.needs(context, item);
        android.content.Intent resume = asks ? null : MoveTv.resume(p.link, pkg, fromAnotherTv);
        boolean linked = resume != null && resume.resolveActivity(pm) != null && onMain(() -> {
            activity.startActivity(resume);
            return true;
        });
        if (!linked && !open(item)) return plain(name + " didn't open", Ui.trf("{app} didn’t open.", "app", name));
        String opened = pkg;
        long at = p.pos;
        String title = p.title;
        Thread seek = new Thread(() -> whenPlaying(opened, at, title, played), "move-seek");
        seek.setDaemon(true);
        seek.start();
        try {
            Result r = new Result(new JSONObject().put("opened", pkg).put("resume_link", linked).put("seeking_to_ms", at > 5000 ? at : 0).toString());
            r.acted = true;
            return r;
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Why `p` can't open here (`here` from app()), with its plain line, or null: nobody signed in, the person rules for a
     * place from another TV (Offers.mayReceive), the app not here, or not allowed for this profile. Before any Intent.
     */
    private Result refused(Offers.Place p, String[] here, boolean fromAnotherTv) {
        if (ProfileManager.locked(context)) return plain("\"Who's Watching?\" is showing: someone picks their profile first",
                Ui.tr("Choose a profile first."));
        if (fromAnotherTv) {
            ProfileManager.Profile who = ProfileManager.current(context);
            String why = Offers.mayReceive(p, who.name, who.role);
            if ("nobody".equals(why)) return plain("only someone signed in here, not Guest, can carry on another TV's show", Ui.tr("Choose a profile first."));
            if (why != null) return plain("a kids profile carries on only its own shows from another TV", Ui.tr("That isn’t for this profile."));
        }
        String name = here[1];
        if (here[0] == null) return plain(name + " isn't on this TV", Ui.trf("{app} isn’t on this TV.", "app", name));
        if (!AppLock.shown(context, here[0])) return plain(name + " isn't allowed for this profile", Ui.trf("{app} isn’t allowed on this profile.", "app", name));
        return null;
    }

    /** The app here that opens `p`: its own package, else one of its family; and that app's name. {null, name}: none. */
    static String[] app(Context c, Offers.Place p) {
        String pkg = null, label = p.app;
        android.content.pm.PackageManager pm = c.getPackageManager();
        if (p.pkg.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+") && HomeApps.launchIntent(pm, p.pkg) != null) pkg = p.pkg;
        for (String[] app : HomeApps.launchable(c)) {
            if (pkg == null && Offers.family(app[0]).equals(p.family)) pkg = app[0];
            if (app[0].equals(pkg)) label = app[1];
        }
        return new String[] {pkg, label.isEmpty() ? p.family : label};
    }

    private static Result plain(String english, String say) {
        Result r = error(english);
        r.say = say;
        return r;
    }

    /**
     * Up to 30 s (a minute when a passcode may be typed first) for the app's session to play, then a jump to `at` when
     * it's over 10 s away (Now Playing must be on here; else it starts where the app does), then `played`. When the place
     * and the session both have a title, only that title counts (the app may still be playing something else).
     */
    private void whenPlaying(String pkg, long at, String title, Runnable played) {
        try {
            MediaSessionManager m = context.getSystemService(MediaSessionManager.class);
            for (int i = 0; i < 60; i++) {
                Thread.sleep(1000);
                for (MediaController mc : m.getActiveSessions(NowPlaying.component(context))) {
                    PlaybackState s = mc.getPlaybackState();
                    if (!pkg.equals(mc.getPackageName()) || s == null || s.getState() != PlaybackState.STATE_PLAYING) continue;
                    MediaMetadata md = mc.getMetadata();
                    CharSequence now = md == null ? null : md.getText(MediaMetadata.METADATA_KEY_TITLE);
                    if (!title.isEmpty() && !TextUtils.isEmpty(now) && !now.toString().trim().equalsIgnoreCase(title.trim())) continue;
                    long here = position(s, android.os.SystemClock.elapsedRealtime());
                    if (at > 5000 && Math.abs(here - at) > 10_000) mc.getTransportControls().seekTo(at);   // a resume link may already be there
                    if (played != null) played.run();
                    return;
                }
            }
        } catch (SecurityException e) {   // sessions can't be watched here: the app opened, which is all that can be known
            AppLog.w("move: no seek (" + e.getClass().getSimpleName() + ")");
            if (played != null) played.run();
        } catch (InterruptedException | RuntimeException e) {   // a session gone mid-read; nothing may escape this thread
            AppLog.w("move: no seek (" + e.getClass().getSimpleName() + ")");
        }
    }

    private Result input(String name) throws Exception {
        String want = name.trim().toLowerCase(Locale.ROOT).replace(" ", "");
        List<HomeApps.Item> inputs = onMainList(() -> HomeApps.allInputs(context));
        for (HomeApps.Item it : inputs) {
            if (it.label == null || !it.label.toLowerCase(Locale.ROOT).replace(" ", "").contains(want)) continue;
            if (!open(it)) return error(it.label + " didn't open");
            Result r = new Result(new JSONObject().put("switched_to", it.label).toString());
            r.acted = true;
            return r;
        }
        JSONArray names = new JSONArray();
        for (HomeApps.Item it : inputs) names.put(it.label);
        return error("no input called " + name + "; this TV has " + names);
    }

    private Result sleepTimer(int minutes) throws Exception {
        int m = Math.max(0, Math.min(minutes, 240)), before = SleepTimer.minutesLeft(context);
        onMain(() -> {
            SleepTimer.set(context, m);
            return true;
        });
        Result r = new Result(new JSONObject().put("sleep_timer_minutes", m).toString());
        r.acted = true;
        r.back = () -> onMain(() -> {
            SleepTimer.set(context, before);
            return true;
        });
        return r;
    }

    /** Reminders (Reminders): set from what they said, list, or cancel by a word from them. */
    private Result reminder(String action, String when, String text) throws Exception {
        List<Reminders.Item> items = Reminders.read(context);
        long now = System.currentTimeMillis();
        SimpleDateFormat at = new SimpleDateFormat("EEEE h:mm a", Locale.US);
        String act = action == null ? "" : action.trim().toLowerCase(Locale.ROOT);
        if (act.equals("list")) {
            Collections.sort(items, (x, y) -> Long.compare(x.due, y.due));
            JSONArray list = new JSONArray();
            for (Reminders.Item i : items) {
                list.put(new JSONObject().put("text", i.text).put("at", at.format(new Date(i.due)))
                        .put("in_minutes", Math.max(0, (i.due - now + 59_999) / 60_000)));
            }
            return new Result(new JSONObject().put("reminders", list).toString());
        }
        if (act.equals("cancel")) {
            int[] gone = {0}, left = {0};
            List<Reminders.Item> were = new ArrayList<>();
            Reminders.update(context, list -> {
                were.addAll(list);
                gone[0] = Reminders.Plan.cancel(list, text);
                left[0] = list.size();
                were.removeAll(list);
            });
            if (gone[0] == 0) return error("no reminder matches \"" + text + "\"");
            Result r = new Result(new JSONObject().put("cancelled", gone[0]).put("left", left[0]).toString());
            r.acted = true;
            r.back = () -> Reminders.update(context, list -> list.addAll(were));
            return r;
        }
        String what = Reminders.Plan.clean(text);
        if (what.isEmpty()) return error("what should the reminder say?");
        long due = Reminders.Plan.when(when, now, java.util.TimeZone.getDefault());
        if (due < 0) return error("couldn't tell when \"" + when + "\" is: a time like in 20 minutes or at 8 pm, within a week");
        boolean[] full = {false};
        Reminders.update(context, list -> {
            full[0] = list.size() >= Reminders.MOST;
            if (!full[0]) list.add(new Reminders.Item(due, what));
        });
        if (full[0]) return error("there are already " + Reminders.MOST + " reminders: cancel one first");
        Result r = new Result(new JSONObject().put("set", what).put("at", at.format(new Date(due)))
                .put("in_minutes", (due - now + 59_999) / 60_000).toString());
        r.acted = true;
        r.back = () -> Reminders.update(context, list -> list.removeIf(i -> i.due == due && i.text.equals(what)));
        return r;
    }

    /** The TV's settings, at the page named (Android's own settings screens), else the main page. */
    private Result settings(String page) throws Exception {
        if (AppLock.kids(context)) return error(GROWN_UP);
        HomeApps.Item tv = HomeApps.tvSettings();
        String p = page == null || AppLock.needs(context, tv) ? "" : page.trim().toLowerCase(Locale.ROOT), action = null;   // locked: open() asks first
        if (p.contains("wi")) action = android.provider.Settings.ACTION_WIFI_SETTINGS;
        else if (p.contains("network") || p.contains("internet")) action = android.provider.Settings.ACTION_WIRELESS_SETTINGS;
        else if (p.contains("blue")) action = android.provider.Settings.ACTION_BLUETOOTH_SETTINGS;
        else if (p.contains("pic") || p.contains("display") || p.contains("screen")) action = android.provider.Settings.ACTION_DISPLAY_SETTINGS;
        else if (p.contains("sound") || p.contains("audio")) action = android.provider.Settings.ACTION_SOUND_SETTINGS;
        else if (p.contains("app")) action = android.provider.Settings.ACTION_APPLICATION_SETTINGS;
        else if (p.contains("date") || p.contains("time")) action = android.provider.Settings.ACTION_DATE_SETTINGS;
        else if (p.contains("access")) action = android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS;
        else if (p.contains("about") || p.contains("info")) action = android.provider.Settings.ACTION_DEVICE_INFO_SETTINGS;
        if (action != null) {
            final android.content.Intent i = new android.content.Intent(action).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            if (i.resolveActivity(context.getPackageManager()) != null && onMain(() -> {
                activity.startActivity(i);
                return true;
            })) {
                Result r = new Result(new JSONObject().put("opened", p + " settings").toString());
                r.acted = true;
                return r;
            }
        }
        if (!open(tv)) return error("the TV's settings didn't open");
        Result r = new Result(new JSONObject().put("opened", "TV Settings").put("page_not_found", action == null && !p.isEmpty()).toString());
        r.acted = true;
        return r;
    }

    /** The volume: set (0–100), up or down by `level` (default 10), or mute. The TV's own bar shows the change. */
    private Result volume(String action, int level) throws Exception {
        android.media.AudioManager am = context.getSystemService(android.media.AudioManager.class);
        int s = android.media.AudioManager.STREAM_MUSIC, max = Math.max(1, am.getStreamMaxVolume(s));
        int flags = android.media.AudioManager.FLAG_SHOW_UI;
        if (am.isVolumeFixed()) return error("this TV's volume is fixed (a soundbar or receiver controls it)");
        int was = am.getStreamVolume(s);
        boolean muted = am.isStreamMute(s);
        switch (action) {
            case "mute": am.adjustStreamVolume(s, android.media.AudioManager.ADJUST_MUTE, flags); break;
            case "unmute": am.adjustStreamVolume(s, android.media.AudioManager.ADJUST_UNMUTE, flags); break;
            default: {
                int now = Math.round(100f * am.getStreamVolume(s) / max), by = level < 0 ? 10 : level;
                int to = "set".equals(action) ? level : "down".equals(action) ? now - by : now + by;
                to = Math.max(0, Math.min(100, to));
                if (am.isStreamMute(s) && to > 0) am.adjustStreamVolume(s, android.media.AudioManager.ADJUST_UNMUTE, 0);
                am.setStreamVolume(s, Math.round(to * max / 100f), flags);
            }
        }
        Result r = new Result(new JSONObject().put("volume", Math.round(100f * am.getStreamVolume(s) / max))
                .put("muted", am.isStreamMute(s)).toString());
        r.acted = true;
        r.back = () -> {
            am.adjustStreamVolume(s, android.media.AudioManager.ADJUST_UNMUTE, 0);
            am.setStreamVolume(s, was, flags);
            if (muted) am.adjustStreamVolume(s, android.media.AudioManager.ADJUST_MUTE, 0);
        };
        return r;
    }

    /** The brightness: set (0–100) or up and down by `level` (default 20), through the home screen (its HUD shows it). */
    private Result brightness(String action, int level) throws Exception {
        int now = Prefs.brightness(), by = level < 0 ? 20 : level;
        int to = Math.max(0, Math.min(100, "set".equals(action) ? level : "down".equals(action) ? now - by : now + by));
        context.sendBroadcast(new android.content.Intent(RemoteKeys.ACTION_BRIGHTNESS).setPackage(HomeMode.PKG).putExtra("delta", to - now));
        Result r = new Result(new JSONObject().put("brightness", to).toString());
        r.acted = true;
        r.back = () -> brightness("set", now);
        return r;
    }

    /** DuoRemote's Turn On button: the hardware address of the network the TV is on now, for Wake-on-LAN. */
    private Result wakeInfo() throws Exception {
        android.net.ConnectivityManager cm = context.getSystemService(android.net.ConnectivityManager.class);
        android.net.LinkProperties lp = cm == null ? null : cm.getLinkProperties(cm.getActiveNetwork());
        String iface = lp == null ? null : lp.getInterfaceName();
        if (iface == null || !iface.matches("[a-z0-9_.-]{1,15}")) return error("the TV isn't on a network");
        String mac;
        try (Adb adb = Adb.connect(context, 5_000, null)) {   // apps can't read it since Android 11; ADB's shell can
            mac = adb.shell("cat /sys/class/net/" + iface + "/address").trim().toLowerCase(Locale.ROOT);
        }
        if (!mac.matches("([0-9a-f]{2}:){5}[0-9a-f]{2}") || mac.equals("00:00:00:00:00:00")) return error("couldn't read the TV's network address");
        return new Result(new JSONObject().put("mac", mac).put("wired", !iface.startsWith("wlan")).toString());
    }

    private Result screenOff() throws Exception {
        if (!HomeMode.screenOff(context)) return error("turning the TV off needs WellyTV mode");
        Result r = new Result("{\"done\":\"the TV is going to standby\"}");
        r.acted = true;
        return r;
    }

    /** Do Not Disturb on (priority only) or off; its access is allowed once through Welly's ADB. */
    private Result doNotDisturb(boolean on) throws Exception {
        android.app.NotificationManager nm = context.getSystemService(android.app.NotificationManager.class);
        if (nm == null || !(nm.isNotificationPolicyAccessGranted() || HomeMode.allowDnd(context))) {
            return error("Do Not Disturb needs WellyTV mode");
        }
        boolean was = nm.getCurrentInterruptionFilter() > android.app.NotificationManager.INTERRUPTION_FILTER_ALL;
        nm.setInterruptionFilter(on ? android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY
                : android.app.NotificationManager.INTERRUPTION_FILTER_ALL);
        Result r = new Result(new JSONObject().put("do_not_disturb", on).toString());
        r.acted = true;
        if (was != on) r.back = () -> doNotDisturb(was);
        return r;
    }

    /** Stops an app (Recent Apps' close), never one the TV needs (HomeMode.mayForceStop). */
    private Result closeApp(String name) throws Exception {
        String want = name.trim().toLowerCase(Locale.ROOT);
        String[] best = null;
        int bestScore = 0;
        if (want.isEmpty()) return error("which app?");
        for (String[] app : HomeApps.launchable(context)) {
            String label = app[1].toLowerCase(Locale.ROOT);
            int score = label.equals(want) ? 3 : label.startsWith(want) ? 2 : label.contains(want) || want.contains(label) ? 1 : 0;
            if (score > bestScore) {
                best = app;
                bestScore = score;
            }
        }
        if (best == null) return error("no app called " + name + " on this TV");
        if (!AppLock.shown(context, best[0])) return error(GROWN_UP);
        if (!HomeMode.mayForceStop(context, best[0])) return error(best[1] + " is part of the TV and can't be closed");
        if (!HomeMode.forceStop(context, best[0])) return error("couldn't close " + best[1] + " (it needs WellyTV mode)");
        Result r = new Result(new JSONObject().put("closed", best[1]).toString());
        r.acted = true;
        return r;
    }

    /** YouTube's search for `query`: in SmartTube where it's installed, else the YouTube app (its search, else its results page). */
    private Result youtube(String query) throws Exception {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) return error("nothing to search for");
        android.content.pm.PackageManager pm = context.getPackageManager();
        android.content.Intent search = new android.content.Intent(android.content.Intent.ACTION_SEARCH)
                .putExtra(android.app.SearchManager.QUERY, q).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        android.content.Intent results = new android.content.Intent(android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse("https://www.youtube.com/results?search_query=" + URLEncoder.encode(q, "UTF-8")))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        android.content.Intent i = null;
        java.util.List<String> apps = new java.util.ArrayList<>(java.util.Arrays.asList(HomeApps.SMART_TUBE));
        apps.add("com.google.android.youtube.tv");
        for (String pkg : apps) {
            if (!AppLock.shown(context, pkg)) continue;
            if (new android.content.Intent(search).setPackage(pkg).resolveActivity(pm) != null) i = new android.content.Intent(search).setPackage(pkg);
            else if (new android.content.Intent(results).setPackage(pkg).resolveActivity(pm) != null) i = new android.content.Intent(results).setPackage(pkg);
            if (i != null) break;
        }
        if (i == null) return error(AppLock.kids(context) ? GROWN_UP : "YouTube isn't on this TV");
        final android.content.Intent go = i;
        HomeApps.Item locked = HomeApps.app(i.getPackage(), "YouTube");
        if (AppLock.needs(context, locked)) {   // locked for this profile: its passcode first, then YouTube (not the search)
            open(locked);
            return new Result("{\"locked\":\"YouTube asks for the passcode on the TV; once it's open, ask again\"}");
        }
        if (!onMain(() -> {
            activity.startActivity(go);
            return true;
        })) return error("YouTube didn't open");
        Result r = new Result(new JSONObject().put("searched_youtube_for", q).toString());
        r.acted = true;
        return r;
    }

    /** The TV's state now, for "what's my volume", "is the sleep timer on", "am I online". */
    private Result tvStatus() throws Exception {
        JSONObject o = new JSONObject();
        android.media.AudioManager am = context.getSystemService(android.media.AudioManager.class);
        int s = android.media.AudioManager.STREAM_MUSIC, max = Math.max(1, am.getStreamMaxVolume(s));
        o.put("volume", Math.round(100f * am.getStreamVolume(s) / max)).put("muted", am.isStreamMute(s));
        o.put("brightness", Prefs.brightness());
        int left = SleepTimer.minutesLeft(context);
        o.put("sleep_timer_minutes_left", left);
        android.app.NotificationManager nm = context.getSystemService(android.app.NotificationManager.class);
        o.put("do_not_disturb", nm != null && nm.getCurrentInterruptionFilter() > android.app.NotificationManager.INTERRUPTION_FILTER_ALL);
        android.net.ConnectivityManager cm = context.getSystemService(android.net.ConnectivityManager.class);
        android.net.NetworkCapabilities nc = cm == null ? null : cm.getNetworkCapabilities(cm.getActiveNetwork());
        o.put("network", nc == null ? "offline" : nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) ? "Ethernet"
                : nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ? "Wi-Fi" : "online");
        try {
            MediaController mc = session();
            if (mc != null) o.put("playing_app", mc.getPackageName());
        } catch (SecurityException ignored) {
        }
        // The TV itself (Glassio's "TV info"): what it is, where it is on the home network, and room left.
        o.put("model", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL).put("android", android.os.Build.VERSION.RELEASE);
        if (!Prefs.tvName().isEmpty()) o.put("name", Prefs.tvName());   // About This TV's Name (DuoRemote shows it)
        android.net.LinkProperties lp = cm == null ? null : cm.getLinkProperties(cm.getActiveNetwork());
        if (lp != null) {
            for (android.net.LinkAddress la : lp.getLinkAddresses()) {
                if (la.getAddress() instanceof java.net.Inet4Address) {
                    o.put("ip_address", la.getAddress().getHostAddress());
                    break;
                }
            }
        }
        android.os.StatFs fs = new android.os.StatFs(android.os.Environment.getDataDirectory().getPath());
        o.put("storage_free_gb", Math.round(fs.getAvailableBytes() / 1e8) / 10.0).put("storage_total_gb", Math.round(fs.getTotalBytes() / 1e8) / 10.0);
        android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
        android.app.ActivityManager am2 = context.getSystemService(android.app.ActivityManager.class);
        if (am2 != null) {
            am2.getMemoryInfo(mi);
            o.put("memory_free_gb", Math.round(mi.availMem / 1e8) / 10.0).put("memory_total_gb", Math.round(mi.totalMem / 1e8) / 10.0);
        }
        return new Result(o.toString());
    }

    private McpTools settings;
    private final Mcp.Caller welly = new Mcp.Caller();

    /** One of Claude's tools, run here: the same code (McpTools, SettingsView.Catalog), with what the TV refuses refused here too. */
    Result setting(String tool, JSONObject a) throws Exception {
        if (settings == null) settings = new McpTools(context, this);
        welly.computer = "Welly";
        welly.person = ProfileManager.current(context).id;   // each profile undoes only its own
        List<String> dock = "tv_dock".equals(tool) ? new ArrayList<>(HomeApps.shelfPackages(context)) : null;
        String sound = Soundscape.current();
        for (Mcp.Tool t : settings.tools()) {
            if (!t.name.equals(tool)) continue;
            JSONObject out = settings.call(welly, t, a);
            JSONArray content = out.optJSONArray("content");
            String text = content != null && content.length() > 0 ? content.getJSONObject(0).optString("text") : "";
            if (out.optBoolean("isError")) return error(text);
            Result r = new Result(new JSONObject().put("result", text).toString());
            r.acted = McpTools.changes(t, a) && !(dock != null && "get".equals(a.optString("action")));
            if (!r.acted) return r;
            if (tool.equals("tv_set_setting")) r.back = () -> setting("tv_undo", new JSONObject());
            if (dock != null) r.back = () -> onMain(() -> {
                Prefs.setShelf(dock);
                HomeActivity.refreshIfFront();
                return true;
            });
            if (tool.equals("tv_sounds")) r.back = () -> onMain(() -> {
                Soundscape.play(context, sound);
                return true;
            });
            return r;
        }
        return error("no such tool");
    }

    MediaController session() {
        MediaSessionManager m = context.getSystemService(MediaSessionManager.class);
        List<MediaController> all = m.getActiveSessions(NowPlaying.component(context));   // SecurityException: not allowed
        for (MediaController mc : all) {
            PlaybackState s = mc.getPlaybackState();
            if (s != null && s.getState() == PlaybackState.STATE_PLAYING) return mc;
        }
        return all.isEmpty() ? null : all.get(0);
    }

    private Result whatsPlaying() throws Exception {
        MediaController mc;
        try {
            mc = session();
        } catch (SecurityException e) {
            return error("Now Playing is off in Settings, so I can't see what's playing");
        }
        if (mc == null) return new Result("{\"playing\":null,\"note\":\"nothing is playing\"}");
        WellyCards.Card c = musicCard(mc);
        Result r = new Result(new JSONObject().put("title", c.title).put("artist", c.status).put("app", c.meta)
                .put("playing", c.playing).toString());
        r.cards.add(c);
        return r;
    }

    private Result music(String action, int seconds) throws Exception {
        MediaController mc;
        try {
            mc = session();
        } catch (SecurityException e) {
            return error("Now Playing is off in Settings, so I can't control the player");
        }
        if (mc == null) return error("nothing is playing");
        MediaController.TransportControls t = mc.getTransportControls();
        switch (action) {
            case "play": t.play(); break;
            case "next": t.skipToNext(); break;
            case "previous": t.skipToPrevious(); break;
            case "stop": t.stop(); break;
            case "forward":
            case "back": {
                // From where it is now (the last position moved on by the time since, at its speed).
                PlaybackState st = mc.getPlaybackState();
                if (st == null || st.getPosition() < 0) return error("this player doesn't say where it is, so I can't skip");
                long at = st.getPosition();
                if (st.getState() == PlaybackState.STATE_PLAYING && st.getLastPositionUpdateTime() > 0) {
                    at += (long) ((android.os.SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime()) * st.getPlaybackSpeed());
                }
                long by = Math.max(1, seconds) * 1000L;
                t.seekTo(Math.max(0, "back".equals(action) ? at - by : at + by));
                break;
            }
            default: t.pause(); break;
        }
        WellyCards.Card c = musicCard(mc);
        if ("play".equals(action) || "pause".equals(action)) c.playing = "play".equals(action);
        Result r = new Result(new JSONObject().put("done", action).put("title", c.title).toString());
        r.cards.add(c);
        r.acted = true;
        return r;
    }

    private WellyCards.Card musicCard(MediaController mc) {
        WellyCards.Card c = new WellyCards.Card();
        c.type = WellyCards.MUSIC;
        MediaMetadata m = mc.getMetadata();
        MediaDescription d = m == null ? null : m.getDescription();
        c.title = d != null && d.getTitle() != null ? d.getTitle().toString() : "";
        c.status = d != null && d.getSubtitle() != null ? d.getSubtitle().toString() : "";
        try {
            android.content.pm.PackageManager pm = context.getPackageManager();
            c.meta = pm.getApplicationLabel(pm.getApplicationInfo(mc.getPackageName(), 0)).toString();
        } catch (Exception e) {
            c.meta = "";
        }
        PlaybackState s = mc.getPlaybackState();
        c.playing = s != null && s.getState() == PlaybackState.STATE_PLAYING;
        c.pick = null;
        musicPackage = mc.getPackageName();
        return c;
    }

    private volatile String musicPackage;

    /** OK on a music card: play/pause. Main thread. */
    void playPause(WellyCards.Card card) {
        try {
            MediaController mc = session();
            if (mc == null) return;
            if (card.playing) mc.getTransportControls().pause(); else mc.getTransportControls().play();
            card.playing = !card.playing;
        } catch (Exception e) {
            AppLog.w("Welly music: " + e.getMessage());
        }
    }

    // MARK: - Helpers

    interface MainCall<T> { T call(); }

    /** Runs `call` on the main thread and waits for it (at most 6 s). */
    private <T> T onMainResult(MainCall<T> call, T otherwise) {
        if (Looper.myLooper() == Looper.getMainLooper()) return call.call();
        Object[] out = {otherwise};
        CountDownLatch done = new CountDownLatch(1);
        main.post(() -> {
            try {
                out[0] = call.call();
            } catch (Exception e) {
                AppLog.w("Welly: " + e.getMessage());
            } finally {
                done.countDown();
            }
        });
        try {
            done.await(TIMEOUT, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
        }
        @SuppressWarnings("unchecked") T t = (T) out[0];
        return t;
    }

    private boolean onMain(MainCall<Boolean> call) {
        Boolean b = onMainResult(call, false);
        return b != null && b;
    }

    private List<HomeApps.Item> onMainList(MainCall<List<HomeApps.Item>> call) {
        List<HomeApps.Item> l = onMainResult(call, new ArrayList<>());
        return l == null ? new ArrayList<>() : l;
    }

    private boolean open(HomeApps.Item it) {
        AtomicBoolean ok = new AtomicBoolean();
        onMain(() -> {
            try {
                ok.set(HomeApps.open(activity, it, null));
            } catch (Exception e) {
                AppLog.w("Welly open: " + e.getMessage());
            }
            return ok.get();
        });
        return ok.get();
    }

    private String history() {
        WellyMemory m = memory;
        if (m == null) return "";
        StringBuilder b = new StringBuilder();
        for (String f : m.facts()) b.append(f).append('\n');
        for (String[] t : m.turns()) b.append(t[1]).append('\n');
        for (WatchLog.Entry e : WatchLog.list(context)) b.append(e.title).append('\n');
        return b.toString();
    }

    private static List<String> nonEmpty(String... parts) {
        List<String> out = new ArrayList<>();
        for (String p : parts) if (p != null && !p.isEmpty()) out.add(p);
        return out;
    }

    static String cut(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max - 1).trim() + "…";
    }

    static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    /** GETs `url` (6 s timeouts) and returns the body; `auth` is an Authorization header or null. */
    static String get(String url, String auth) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(TIMEOUT);
        c.setReadTimeout(TIMEOUT);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("User-Agent", "Welly/2.0 (tv.mahit.dev)");   // Wikipedia asks apps to say who they are; ESPN refuses one with "https://" in it
        if (auth != null) c.setRequestProperty("Authorization", auth);
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new IOException(new URL(url).getHost() + " answered HTTP " + code);
            try (InputStream in = c.getInputStream()) {
                return new String(readAll(in), StandardCharsets.UTF_8);
            }
        } finally {
            c.disconnect();
        }
    }

    static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }

    /** A backdrop for a card (w780 is plenty for a 400 px card), or null. */
    private static Bitmap image(String url) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(TIMEOUT);
            c.setReadTimeout(TIMEOUT);
            try (InputStream in = c.getInputStream()) {
                byte[] b = readAll(in);
                return BitmapFactory.decodeByteArray(b, 0, b.length);
            } finally {
                c.disconnect();
            }
        } catch (Exception e) {
            AppLog.w("Welly image: " + e.getMessage());
            return null;
        }
    }

    // MARK: - Preview (assets/welly-preview.json)

    /** One card of the sample conversation; media cards take Preview's sample picks. */
    static WellyCards.Card fromPreview(Context c, JSONObject o) throws JSONException {
        String type = o.optString("type");
        WellyCards.Card card;
        switch (type) {
            case "media": {
                Recs.Pick p = null;
                List<Recs.Pick> all = new ArrayList<>(Preview.picks("movie"));
                all.addAll(Preview.picks("tv"));
                for (Recs.Pick s : all) if (s.backdrop.equals("preview/" + o.optString("pick") + ".jpg")) p = s;
                if (p == null) return null;
                card = new WellyCards.Card();
                card.type = WellyCards.MEDIA;
                card.pick = p;
                card.title = p.title;
                card.meta = p.meta;
                Bitmap b = Preview.image(c, p);
                card.image = b == null ? null : Ui.downscale(b, 640, Math.round(640f * b.getHeight() / b.getWidth()));
                return card;
            }
            case "home":
                return homeCard(c, o.optString("fixture"), o.optBoolean("on"));
            case "score":
                card = new WellyCards.Card();
                card.type = WellyCards.SCORE;
                card.league = o.optString("league");
                card.home = o.optString("home");
                card.away = o.optString("away");
                card.homeScore = String.valueOf(o.opt("homeScore"));
                card.awayScore = String.valueOf(o.opt("awayScore"));
                card.status = o.optString("status");
                card.live = !card.status.toLowerCase(Locale.ROOT).startsWith("final");
                return card;
            case "weather": {
                card = new WellyCards.Card();
                card.type = WellyCards.WEATHER;
                card.place = o.optString("place");
                card.temp = o.optInt("temp") + "°";
                card.code = o.optInt("code", -1);
                card.condition = HomeData.condition(card.code, true);
                card.highLow = Ui.trf("H:{max}", "max", o.optInt("high") + "°") + "  " + Ui.trf("L:{min}", "min", o.optInt("low") + "°");
                JSONArray h = o.optJSONArray("hours");
                int n = h == null ? 0 : Math.min(4, h.length());
                card.hourLabel = new String[n];
                card.hourTemp = new String[n];
                card.hourCode = new int[n];
                for (int i = 0; i < n; i++) {
                    JSONArray e = h.getJSONArray(i);
                    card.hourLabel[i] = e.optString(0);
                    card.hourCode[i] = e.optInt(1, -1);
                    card.hourTemp[i] = e.optInt(2) + "°";
                }
                return card;
            }
            case "schedule": {
                card = new WellyCards.Card();
                card.type = WellyCards.SCHEDULE;
                JSONArray items = o.optJSONArray("items");
                int n = items == null ? 0 : Math.min(5, items.length());
                card.rows = new String[n][];
                for (int i = 0; i < n; i++) {
                    JSONArray e = items.getJSONArray(i);
                    card.rows[i] = new String[] {e.optString(0), e.optString(1), e.optString(2)};
                }
                return card;
            }
            default:
                return null;
        }
    }
}
