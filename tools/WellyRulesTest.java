package dev.mahit.tv;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What Welly may do for each kind of profile: every tool and every setting, for all four. Run from the repo's root. */
public final class WellyRulesTest {
    private static int checks;
    private static final String[] ROLES = {"manager", "standard", "kids", "guest"};

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static Map<String, String> args(String... kv) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    private static void can(String expected, String tool, String... kv) {   // "yynn": manager, family, kids, guest
        for (int i = 0; i < 4; i++) {
            WellyRules.Answer a = WellyRules.allow(ROLES[i], tool, args(kv));
            int want = expected.charAt(i) == 'y' ? WellyRules.YES : expected.charAt(i) == 'a' ? WellyRules.ASK : WellyRules.NO;
            check(a.allow == want, tool + " " + args(kv) + " for " + ROLES[i] + ": " + a.allow + ", not " + want);
            check(a.allow != WellyRules.NO || !a.why.isEmpty(), tool + " says why not for " + ROLES[i]);
        }
    }

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }

    private static Set<String> found(String text, String pattern) {
        Set<String> out = new HashSet<>();
        Matcher m = Pattern.compile(pattern).matcher(text);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    public static void main(String[] a) throws Exception {
        String src = "app/src/dev/mahit/tv/";
        // Every tool has a rule.
        Set<String> wellys = found(read(src + "WellyTools.java"), "tools\\.put\\(tool\\(\"(\\w+)\"");
        check(wellys.size() > 30, "found Welly's tools");
        for (String t : wellys) check(WellyRules.knows(t), "WellyTools has " + t + ": give it a line in WellyRules.TOOLS");
        Set<String> claudes = found(read(src + "McpTools.java"), "add\\(\"(tv_\\w+)\"");
        check(claudes.size() > 40, "found Claude's tools");
        for (String t : claudes) {
            check(WellyRules.knows(t) || WellyRules.SAME.containsKey(t) || WellyRules.CLAUDE_ONLY.contains(t),
                    "McpTools has " + t + ": say in WellyRules whether Welly may use it");
        }
        for (String t : WellyRules.SAME.values()) check(WellyRules.knows(t), "SAME points at " + t);
        for (String t : WellyRules.SHARED) check(claudes.contains(t) && WellyRules.knows(t), "SHARED: " + t);
        for (String t : WellyRules.CLAUDE_ONLY) can("nnnn", t);
        can("nnnn", "a_tool_nobody_listed");
        can("nnnn", "lights_state");   // Phone Remote's hidden ones aren't Welly's

        // Every setting, for every profile.
        List<String> keys = new ArrayList<>();
        for (String l : read("tools/settings-keys.txt").split("\n")) if (!l.startsWith("#") && !l.trim().isEmpty()) keys.add(l.trim());
        check(keys.size() > 120, "found the settings");
        int own = 0, never = 0;
        for (String k : keys) {
            String s = WellyRules.setting(k);
            if (s.equals("own")) own++;
            if (s.equals(WellyRules.NEVER)) never++;
            can(s.equals("own") ? "yynn" : s.equals(WellyRules.NEVER) ? "nnnn" : "ynnn", "change_setting", "key", k, "value", "on");
            can(s.equals("own") ? "yynn" : s.equals(WellyRules.NEVER) ? "nnnn" : "ynnn", "change_setting", "changes", k + "=on");
        }
        check(own == 8 && never >= 14, "own " + own + ", never " + never);
        for (String k : new String[] {"profiles.passcode", "claude.allow", "system.home_screen", "reset.reset", "picks.tmdb_key",
                "app_lock.locked_apps", "screen_time.daily_limit", "welly.brain", "Claude.Allow "}) {
            can("nnnn", "change_setting", "key", k, "value", "off");
        }
        // One of several that isn't allowed stops them all.
        can("ynnn", "change_setting", "changes", "appearance.theme=dark\nsystem.language=de");
        can("nnnn", "change_setting", "key", "appearance.theme", "changes", "claude.allow=on");

        // The table in the design.
        can("yyyy", "search_titles");
        can("yyyy", "volume", "action", "up");
        can("yyyn", "my_list", "action", "list");
        can("yyyn", "continue_watching");
        can("yyyn", "family_pick");
        can("yynn", "home", "action", "warmer");
        can("yynn", "tv_dock", "action", "get");
        can("yynn", "undo");
        can("yyny", "do_not_disturb", "on", "true");
        can("aann", "close_app", "name", "Netflix");
        can("aana", "screen_off");
        can("yyny", "lights", "room", "living", "on", "false");
        can("yynn", "lights", "room", "all", "on", "false");
        can("yynn", "lights", "on", "false");   // no room means every room
        can("yynn", "lights", "room", "mine");
        can("yyyn", "lights", "room", "mine", "own_room", "mine");   // a child's own room, once it's set
        can("yynn", "lights", "room", "parents", "own_room", "mine");   // not someone else's
        can("yyyn", "remember", "kind", "genre", "about", "horror");
        can("yynn", "notice", "kind", "genre", "about", "horror");   // a child's and Guest's Welly picks nothing up
        can("yynn", "remember", "kind", "room", "about", "parents");   // a child naming a room as theirs
        can("yynn", "learning", "action", "on");
        can("yynn", "show_setting", "key", "welly.forget");   // "forget everything" opens the confirm box at the TV
        can("yynn", "scene", "name", "movie");
        can("yyyy", "open_screen", "screen", "lyrics");
        can("yynn", "open_screen", "screen", "settings");
        can("ynnn", "know", "topic", "screen_time");
        can("ynnn", "know", "topic", "calendar");
        can("ynnn", "know", "topic", "commute");
        can("ynnn", "know", "topic", "health");
        can("yynn", "know", "topic", "notifications");
        can("yyyn", "know", "topic", "my_shows");
        can("yyyy", "know", "topic", "now");
        can("yyyy", "know", "topic", "Weather ");
        can("ynnn", "know", "topic", " Calendar");

        // What the brain is offered is what it may use; an unknown role is treated as a child.
        for (String r : ROLES) {
            for (String t : WellyRules.tools(r)) check(WellyRules.allow(r, t, args("room", "living")).allow != WellyRules.NO, r + " is offered " + t);
        }
        check(!WellyRules.tools("kids").contains("lights") && !WellyRules.tools("guest").contains("remember"), "not offered");
        check(WellyRules.tools("somebody").equals(WellyRules.tools("kids")), "an unknown role is a child's");
        check(WellyRules.allow("somebody", "lights", args("room", "living")).allow == WellyRules.NO, "and can't do what a child can't");
        System.out.println("WellyRulesTest: " + checks + " checks passed");
    }
}
