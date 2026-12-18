package dev.mahit.tv;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What Welly may do for the profile in use (docs/superpowers/specs/2026-12-15-welly-ai-design.md §8). Code checks every
 * tool call against this table before it runs, so a brain can't be talked around it. A tool or a setting that isn't
 * listed is refused: a new one works for nobody until it has a line here. Only for Welly: paired computers have their
 * own access levels (ClaudeLink). Pure Java, for tools/WellyRulesTest.java.
 */
final class WellyRules {
    private WellyRules() {}

    static final int NO = 0, YES = 1, ASK = 2;
    /** Why not: it's for the whole TV, a Kids profile, Guest, only at the TV for everyone, or not something Welly does. */
    static final String MANAGER = "manager", KIDS = "kids", GUEST = "guest", NEVER = "never", UNKNOWN = "unknown";

    static final class Answer {
        final int allow;
        final String why;

        Answer(int allow, String why) {
            this.allow = allow;
            this.why = why;
        }
    }

    /** Tool, then manager, family, kids, guest: y yes, a "Are you sure?" first, n no. */
    private static final String[][] TOOLS = {
            {"search_titles", "yyyy"}, {"open_title", "yyyy"}, {"whats_playing", "yyyy"}, {"whats_on", "yyyy"}, {"scores", "yyyy"},
            {"weather", "yyyy"}, {"insight", "yyyy"}, {"recap", "yyyy"}, {"launch_app", "yyyy"}, {"input", "yyyy"},
            {"sleep_timer", "yyyy"}, {"reminder", "yyyy"}, {"music", "yyyy"}, {"volume", "yyyy"}, {"brightness", "yyyy"},
            {"tv_status", "yyyy"}, {"know", "yyyy"}, {"youtube", "yyyy"}, {"tv_sounds", "yyyy"}, {"title_info", "yyyy"}, {"wikipedia", "yyyy"},
            {"tv_lock", "yyny"},   // a child leaves only with the manager's passcode
            {"lights", "yyyy"}, {"open_screen", "yyyy"},
            {"cast_crossref", "yyyn"}, {"catch_up", "yyyn"}, {"family_pick", "yyyn"}, {"my_list", "yyyn"}, {"continue_watching", "yyyn"},
            {"remember", "yyyn"}, {"notice", "yynn"}, {"forget", "yyyn"}, {"rate", "yyyn"}, {"routine", "yyyn"}, {"learning", "yynn"}, {"do_not_disturb", "yyny"},
            {"scene", "yynn"}, {"home", "yynn"}, {"move_to_tv", "yynn"}, {"continue_here", "yyyn"}, {"settings", "yynn"}, {"find_setting", "yynn"},
            {"change_setting", "yynn"}, {"show_setting", "yynn"}, {"undo", "yynn"}, {"tv_dock", "yynn"}, {"tv_recents", "yynn"},
            {"tv_say", "yynn"}, {"close_app", "aann"}, {"screen_off", "aana"},
    };

    /** Claude's tools that Welly reaches another way (the one named), so the model isn't offered the same thing twice. */
    static final Map<String, String> SAME = new HashMap<>();
    static {
        for (String[] p : new String[][] {
                {"tv_find_setting", "find_setting"}, {"tv_get_setting", "find_setting"}, {"tv_set_setting", "change_setting"},
                {"tv_show_setting", "show_setting"}, {"tv_undo", "undo"}, {"tv_open", "open_screen"}, {"tv_close", "close_app"},
                {"tv_apps", "know"}, {"tv_media", "music"}, {"tv_volume", "volume"}, {"tv_brightness", "brightness"},
                {"tv_sleep_timer", "sleep_timer"}, {"tv_do_not_disturb", "do_not_disturb"}, {"tv_screen_off", "screen_off"},
                {"tv_search_titles", "search_titles"}, {"tv_open_title", "open_title"}, {"tv_my_list", "my_list"},
                {"tv_continue_watching", "continue_watching"}, {"tv_info", "weather"}, {"tv_youtube", "youtube"},
                {"tv_reminder", "reminder"}, {"tv_move_to_tv", "move_to_tv"}, {"tv_continue_here", "continue_here"}, {"tv_notifications", "know"}, {"tv_profiles", "know"},
                {"tv_screen_time", "know"}, {"tv_capabilities", "know"}, {"tv_lights", "lights"}, {"tv_scene", "scene"},
                {"tv_home", "home"}, {"tv_welly", "know"}, {"tv_updates", "know"}, {"tv_photos", "know"}, {"tv_diagnose", "know"}}) {
            SAME.put(p[0], p[1]);
        }
    }

    /** Claude's alone: seeing, pressing and typing on the TV, its logs, and the TV Remote card. */
    static final Set<String> CLAUDE_ONLY = new HashSet<>(Arrays.asList("tv_screen", "tv_press", "tv_type", "tv_logs",
            "tv_ui_frame", "tv_ui_press", "tv_ui_volume", "tv_ui_find"));

    /** Claude's tools that Welly uses as they are. */
    static final String[] SHARED = {"tv_dock", "tv_recents", "tv_sounds", "tv_say", "tv_lock"};

    /** Settings that are the profile's own (Prefs.putOwn): the rest are the whole TV's. */
    private static final Set<String> OWN = new HashSet<>(Arrays.asList("profiles.picture", "profiles.dock", "appearance.theme",
            "appearance.wallpaper", "appearance.clock_colour", "startup.sounds", "photos.on", "system.top_buttons"));

    /** Only at the TV, with the remote, for everyone: passcodes, keys, the way back to the original TV, resets. */
    private static final String[] AT_THE_TV = {"profiles.passcode", "profiles.switch", "app_lock.", "screen_time.daily_limit", "photos.remove",
            "picks.tmdb_key", "picks.watchmode_key", "welly.", "system.home_screen", "remote.clean_up", "claude.", "reset."};

    /** know's topics that are the manager's: the whole house's time on the TV, its health, and one person's day. */
    private static final Set<String> MANAGERS_TOPICS = new HashSet<>(Arrays.asList("screen_time", "health", "calendar", "commute"));
    private static final Set<String> NOT_KIDS_TOPICS = new HashSet<>(Arrays.asList("notifications", "network", "updates", "recent_apps"));

    private static final Answer OK = new Answer(YES, "");

    /** An unknown role gets what a child gets. */
    private static String known(String role) {
        return "manager".equals(role) || "standard".equals(role) || "guest".equals(role) ? role : "kids";
    }

    static Answer allow(String someone, String tool, Map<String, String> args) {
        String role = known(someone);
        String name = tool == null ? "" : tool;
        char can = 0;
        for (String[] t : TOOLS) if (t[0].equals(name)) can = t[1].charAt(column(role));
        if (can == 0) return new Answer(NO, UNKNOWN);
        if (can == 'n') return no(role);
        Answer inside = inside(role, name, args == null ? new HashMap<String, String>() : args);
        if (inside.allow != YES) return inside;
        return can == 'a' ? new Answer(ASK, "") : OK;
    }

    /** The tools that depend on what's asked of them. */
    private static Answer inside(String role, String tool, Map<String, String> args) {
        boolean manager = "manager".equals(role);
        if (tool.equals("change_setting")) {
            List<String> keys = keys(args);
            if (keys.isEmpty()) return OK;   // the tool says what it needs
            for (String k : keys) {
                String s = setting(k);
                if (s.equals(NEVER)) return new Answer(NO, NEVER);
                if (s.equals(MANAGER) && !manager) return new Answer(NO, MANAGER);
            }
        }
        if (tool.equals("lights")) {
            String room = get(args, "room");
            if ("guest".equals(role)) return room.equals("living") ? OK : new Answer(NO, GUEST);
            // own_room comes from WellyTools.runFor alone: the one chosen in Settings › Welly, so none until then.
            if ("kids".equals(role)) return !get(args, "own_room").isEmpty() && room.equals(get(args, "own_room")) ? OK : new Answer(NO, KIDS);
        }
        // A child naming their parents' room as their own would get its lights.
        if (tool.equals("remember") && get(args, "kind").equals("room") && "kids".equals(role)) return new Answer(NO, KIDS);
        if (tool.equals("open_screen")) {
            String s = get(args, "screen");
            if (s.equals("settings") && !manager && !"standard".equals(role)) return no(role);
            if (s.equals("recents") && !manager && !"standard".equals(role)) return no(role);
            // Control Center's and the screensaver preview's windows lead to the TV's and Welly's settings.
            if ((s.equals("quick_panel") || s.equals("screensaver")) && "kids".equals(role)) return no(role);
        }
        if (tool.equals("know")) {
            String topic = get(args, "topic");
            if (MANAGERS_TOPICS.contains(topic) && !manager) return new Answer(NO, "kids".equals(role) ? KIDS : MANAGER);
            if (NOT_KIDS_TOPICS.contains(topic) && "kids".equals(role)) return new Answer(NO, KIDS);
            if ((topic.equals("recent_apps") || topic.equals("my_shows") || topic.equals("watched") || topic.equals("notifications")) && "guest".equals(role)) return new Answer(NO, GUEST);
        }
        return OK;
    }

    /** "own", "manager" (the whole TV's) or "never". */
    static String setting(String key) {
        String k = key == null ? "" : key.trim().toLowerCase(Locale.ROOT);
        for (String n : AT_THE_TV) if (n.endsWith(".") ? k.startsWith(n) : k.equals(n)) return NEVER;
        return OWN.contains(k) ? "own" : MANAGER;
    }

    /** change_setting's keys: "key", and "changes" with one "key=value" a line (WellyTools flattens it so). */
    private static List<String> keys(Map<String, String> args) {
        List<String> out = new ArrayList<>();
        if (!get(args, "key").isEmpty()) out.add(get(args, "key"));
        for (String line : get(args, "changes").split("\n")) {
            int eq = line.indexOf('=');
            if (eq > 0) out.add(line.substring(0, eq).trim());
        }
        return out;
    }

    /** The tools this profile may use at all: what the brain is offered. */
    static List<String> tools(String someone) {
        return tools(someone, "");
    }

    /** `room`: the profile's own, when it's known. */
    static List<String> tools(String someone, String room) {
        String role = known(someone);
        List<String> out = new ArrayList<>();
        for (String[] t : TOOLS) if (t[1].charAt(column(role)) != 'n' && !(t[0].equals("lights") && "kids".equals(role) && room.isEmpty())) out.add(t[0]);
        return out;
    }

    /** The tools it may never use, and why not. */
    static Map<String, String> cannot(String someone) {
        String role = known(someone);
        Map<String, String> out = new java.util.TreeMap<>();
        for (String[] t : TOOLS) if (t[1].charAt(column(role)) == 'n') out.put(t[0], no(role).why);
        if ("kids".equals(role)) out.put("lights", KIDS);
        out.remove("notice");   // Welly's own, nothing they'd ask for
        return out;
    }

    static boolean knows(String tool) {
        for (String[] t : TOOLS) if (t[0].equals(tool)) return true;
        return false;
    }

    private static int column(String role) {
        return "manager".equals(role) ? 0 : "standard".equals(role) ? 1 : "guest".equals(role) ? 3 : 2;
    }

    private static Answer no(String role) {
        return new Answer(NO, "guest".equals(role) ? GUEST : "standard".equals(role) ? MANAGER : "manager".equals(role) ? NEVER : KIDS);
    }

    private static String get(Map<String, String> args, String name) {
        String v = args.get(name);
        return v == null ? "" : v.trim().toLowerCase(Locale.ROOT);
    }
}
