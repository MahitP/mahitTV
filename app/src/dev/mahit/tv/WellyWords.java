package dev.mahit.tv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Plain requests without an AI: "pause", "open Netflix", "find a funny film under two hours", "lights off and play Moana".
 * For the profiles whose Welly thinks on the TV, and for everyone when no brain answers. Nothing leaves the TV to
 * understand them. What isn't here gets an honest "I can't", never a guess. Pure Java, for tools/WellyWordsTest.java.
 * shortcut: English only, add a language when someone with Online off needs it (the Welly tab's buttons work in all).
 */
final class WellyWords {
    private WellyWords() {}

    /** A tool and what to ask it. "play" is search_titles, then open_title for the first one found. */
    static final class Call {
        final String tool;
        final Map<String, String> args = new LinkedHashMap<>();

        Call(String tool, String... kv) {
            this.tool = tool;
            for (int i = 0; i + 1 < kv.length; i += 2) if (kv[i + 1] != null && !kv[i + 1].isEmpty()) args.put(kv[i], kv[i + 1]);
        }

        @Override public String toString() {
            StringBuilder s = new StringBuilder(tool);
            for (Map.Entry<String, String> e : args.entrySet()) s.append(' ').append(e.getKey()).append('=').append(e.getValue());
            return s.toString();
        }
    }

    private interface Make {
        Call call(Matcher m);
    }

    private static final List<Object[]> RULES = new ArrayList<>();   // {Pattern, Make}
    /** The names of the home's other TVs (TvHome), read when asked: only they make "carry on from the …" a TV. */
    static volatile java.util.function.Supplier<List<String>> tvs = Collections::emptyList;

    /** `said` names one of tvs: the whole name or whole words of it, "the" and a closing "TV" left out ("tv" alone names none). */
    static boolean knownTv(String said) {
        String want = tvWords(said);
        if (want.isEmpty()) return false;
        for (String n : tvs.get()) {
            String name = tvWords(n);
            if (!name.isEmpty() && (" " + name + " ").contains(" " + want + " ")) return true;
        }
        return false;
    }

    private static String tvWords(String name) {
        String w = name.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        return w.replaceFirst("^the ", "").replaceFirst("(?:^| )(?:tv|television)$", "").trim();
    }

    private static void on(String pattern, Make make) {
        RULES.add(new Object[] {Pattern.compile(pattern), make});
    }

    private static final String ROOM = "(?:(?:in )?(?:the |my )?(my (?:bed)?room|bedroom|living room|lounge|parents'? (?:bed)?room|parents'?s? room|house|home|everything|all)?)";
    private static final String ANY = "(?:all )?(?:the |my )?((?!.*\\b(?:turn|switch|put|and|then|open|play|do|not|don't)\\b)(?!all\\b|the\\b|my\\b|on\\b|off\\b)[\\p{L}\\p{N}'& -]{0,30}?)";
    private static final String PLUG = "(fan|heater|coffee (?:maker|machine)|kettle|humidifier|christmas tree|plug)";
    private static final String NUMBER = "(\\d+|a|an|one|two|three|four|five|ten|fifteen|twenty|thirty|forty|forty five|sixty|ninety|half an?)";
    private static final String UNIT = "(seconds?|secs?|minutes?|mins?|hours? and a half|hours?|hrs?)?";
    private static final String IT = "(?: (?:it|this|that|the (?:tv|movie|film|show|video|song|music|playback)))?";
    private static final String KIND = "(films?|movies?|shows?|series|something|anything|documentary|documentaries|cartoons?|comed(?:y|ies)|thrillers?|westerns?|dramas?)";

    static {
        // Playback
        on("pause" + IT, m -> new Call("music", "action", "pause"));
        on("stop(?: playing)?" + IT, m -> new Call("music", "action", "stop"));
        on("(?:play|resume|unpause|carry on|keep playing)" + IT, m -> new Call("music", "action", "play"));
        on("(?:next|skip)(?: (?:song|track|episode|one|this|it))?", m -> new Call("music", "action", "next"));
        on("(?:previous|last)(?: (?:song|track|episode|one))?", m -> new Call("music", "action", "previous"));
        on("(?:skip|go|jump|fast) ?(?:forward|ahead)(?: (?:by )?" + NUMBER + " ?" + UNIT + ")?", m -> seek("forward", m));
        on("(?:rewind|(?:skip|go|jump) back)(?: (?:by )?" + NUMBER + " ?" + UNIT + ")?", m -> seek("back", m));
        // Sound
        on("louder|(?:turn|crank)(?: it| the (?:volume|tv|sound))? up(?: the (?:volume|sound))?|volume up", m -> new Call("volume", "action", "up"));
        on("quieter|softer|(?:turn)(?: it| the (?:volume|tv|sound))? down(?: the (?:volume|sound))?|volume down", m -> new Call("volume", "action", "down"));
        on("mute" + IT, m -> new Call("volume", "action", "mute"));
        on("unmute" + IT, m -> new Call("volume", "action", "unmute"));
        on("(?:set |turn )?(?:the )?volume (?:to |at )?(\\d{1,3}) ?(?:%|percent)?", m -> new Call("volume", "action", "set", "level", m.group(1)));
        // Picture
        on("brighter|brightness up|(?:turn|make) (?:it|the (?:screen|tv|brightness)) (?:up )?brighter|turn up the brightness|it'?s too dark", m -> new Call("brightness", "action", "up"));
        on("darker|dimmer|brightness down|dim (?:it|the (?:screen|tv|picture))|make (?:it|the (?:screen|tv)) (?:darker|dimmer)|turn down the brightness|it'?s too bright", m -> new Call("brightness", "action", "down"));
        on("(?:set |turn )?(?:the )?brightness (?:to |at )?(\\d{1,3}) ?(?:%|percent)?", m -> new Call("brightness", "action", "set", "level", m.group(1)));
        // Lights
        on("(?:turn|switch|put) (on|off) (?:all )?" + ROOM + " ?(?:light|lamp|bulb)s?(?: " + ROOM + ")?", m -> lights(m.group(1), m.group(2), m.group(3), m.group()));
        on("(?:turn|switch|put) (?:the |my |all the )?" + ROOM + " ?(?:light|lamp|bulb)s? (on|off)(?: " + ROOM + ")?", m -> lights(m.group(2), m.group(1), m.group(3), m.group()));
        on("(?:all |the )?" + ROOM + " ?(?:light|lamp|bulb)s? (on|off|out)", m -> lights(m.group(2), m.group(1), null, m.group()));
        on("(?:movie (?:lights|mode|time)|dim (?:my|the) (?:room|lights?))", m -> new Call("scene", "name", "movie"));
        // Any room or light by its own name; SmartHome knows which there are
        on("(?:set |turn |dim )?" + ANY + " ?(light|lamp|bulb)s?(?: down| up)? (?:to |at )?(\\d{1,3}) ?(?:%|percent)", m -> dim(m.group(1), m.group(2), m.group(3)));
        on("(?:turn|switch|put) (on|off) " + ANY + " (light|lamp|bulb)s?", m -> named(m.group(1), m.group(2), m.group(3)));
        on("(?:turn|switch|put) " + ANY + " (light|lamp|bulb)s? (on|off)", m -> named(m.group(3), m.group(1), m.group(2)));
        on(ANY + " (light|lamp|bulb)s? (on|off|out)", m -> named(m.group(3), m.group(1), m.group(2)));
        on("(?:turn|switch|put) (on|off) (?:all )?(?:the )?(light|lamp|bulb)s? in " + ANY, m -> named(m.group(1), m.group(3), m.group(2)));
        on("(?:turn|switch|put) (?:all )?(?:the )?(light|lamp|bulb)s? (on|off) in " + ANY, m -> named(m.group(2), m.group(3), m.group(1)));
        on("(?:turn|switch|put) (on|off) (?:the |my )?" + PLUG, m -> named(m.group(1), m.group(2), ""));
        on("(?:turn|switch|put) (?:the |my )?" + PLUG + " (on|off)", m -> named(m.group(2), m.group(1), ""));
        // The AC
        on("(?:make it |turn the (?:ac|heat|temperature) )?(warmer|cooler|colder)|turn the (?:ac|temperature) (up|down)", m ->
                new Call("home", "action", "warmer".equals(m.group(1)) || "up".equals(m.group(2)) ? "warmer" : "cooler"));
        on("(?:turn|switch) (on|off) the (?:ac|air con(?:ditioning)?|thermostat)|(?:turn|switch) the (?:ac|air con(?:ditioning)?|thermostat) (on|off)", m ->
                new Call("home", "action", m.group(1) != null ? m.group(1) : m.group(2)));
        // Off, later and now
        on("(?:set |start )?(?:a |the )?(?:sleep )?timer (?:for |to |of )?" + NUMBER + " ?" + UNIT, m -> timer(m.group(1), m.group(2)));
        on("(?:set |start )?(?:a |an )?" + NUMBER + " ?" + UNIT + " (?:sleep )?timer", m -> timer(m.group(1), m.group(2)));
        on("(?:turn|switch)(?: the tv| it)? off in " + NUMBER + " ?" + UNIT, m -> timer(m.group(1), m.group(2)));
        on("(?:cancel|stop|turn off) (?:the |my )?(?:sleep )?timer", m -> new Call("sleep_timer", "minutes", "0"));
        on("(?:turn|switch|shut)(?: the (?:tv|television|screen)| it| yourself)? off(?: the (?:tv|television|screen))?|good ?night|go to sleep", m -> new Call("screen_off"));
        on("(?:turn on |turn off )?do not disturb(?: on| off)?|(?:turn |switch )?do not disturb (?:on|off)", m ->
                new Call("do_not_disturb", "on", m.group().contains("off") ? "false" : "true"));
        // Reminders
        on("remind me (in .+?|at .+?|tomorrow .+?|tonight .+?) (?:to|about|that) (.+)", m -> new Call("reminder", "action", "set", "when", m.group(1), "text", m.group(2)));
        on("remind me (?:to|about|that) (.+?) ((?:in (?:\\d|an? |half|one|two|three|four|five|ten|fifteen|twenty|thirty)|at (?:\\d|noon|midnight)|tomorrow|tonight).*)", m ->
                new Call("reminder", "action", "set", "when", m.group(2), "text", m.group(1)));
        on("(?:what are |show |list )?my reminders|what reminders do i have", m -> new Call("reminder", "action", "list"));
        on("(?:cancel|delete|clear|forget) (?:all )?(?:my |the )?reminders?", m -> new Call("reminder", "action", "cancel", "text", "all"));
        on("(?:cancel|delete) (?:my |the )(.+) reminder", m -> new Call("reminder", "action", "cancel", "text", m.group(1)));
        // What's going on
        on("(?:what'?s|what is|how'?s|how is) the (?:weather|forecast)(?: like)?(?: (?:today|now|right now|outside|tonight))?|(?:the )?(?:weather|forecast)|how (?:hot|cold|warm) is it(?: outside)?", m -> new Call("weather"));
        on("(?:what'?s|what is|how'?s|how is) the (?:weather|forecast)(?: like)? in (.+)|weather in (.+)", m -> new Call("weather", "place", m.group(1) != null ? m.group(1) : m.group(2)));
        on("(?:is it going to|will it|is it gonna) (?:rain|snow)(?: (?:today|tonight|soon))?|do i need an umbrella|(?:the )?weather (?:this week|tomorrow)|what'?s the weather (?:tomorrow|this week)", m -> new Call("know", "topic", "weather"));
        on("what time is it|what'?s the time|what(?:'?s| is) (?:the date|today'?s date|today)|what day is it(?: today)?", m -> new Call("know", "topic", "now"));
        on("what(?:'?s| is) playing(?: now| right now)?|what (?:song|movie|film|show) is this|what is this", m -> new Call("whats_playing"));
        on("how (?:long|much)(?: time)?(?: is)? left|when (?:does|will) (?:this|it|the (?:movie|film|show|episode)) (?:end|finish)|what time does (?:this|it) (?:end|finish)", m -> new Call("know", "topic", "playing"));
        on("what'?s on(?: tv)?(?: (?:tonight|today|now))?", m -> new Call("whats_on"));
        on("(?:(?:what'?s|what are|show) (?:the )?|the )?(nfl|nba|mlb|nhl|mls|wnba|football|basketball|baseball|hockey|soccer|premier league)(?: (?:scores?|games?))", m -> new Call("scores", "league", league(m.group(1))));
        on("who(?:'?s| is) (?:that|this|in (?:this|it))|who'?s in (.+)", m -> new Call("insight", "title", m.group(1)));
        on("catch me up(?: on (.+))?", m -> new Call("catch_up", "title", m.group(1)));
        on("what(?:'?s| is) the volume|how loud is it|(?:tv )?status", m -> new Call("tv_status"));
        on("what (?:can you do|do you do)|help(?: me)?|what can i (?:say|ask)", m -> new Call("know", "topic", "help"));
        on("what do you (?:remember|know) about me|what have you learn(?:ed|t) about me", m -> new Call("know", "topic", "about_me"));
        on("what did you (?:do|change)|what have you (?:done|changed)", m -> new Call("know", "topic", "did"));
        on("undo(?: (?:that|it))?|(?:put|change|set) (?:it|that) back", m -> new Call("undo"));
        // Routines (design §9): kept and run on the TV
        on("when i say (.+)", m -> routine(m.group(1)));
        on("(?:what|which) routines (?:do i have|have i got)|(?:list |show (?:me )?)?my routines", m -> new Call("routine", "action", "list"));
        on("(?:delete|remove|forget) (?:the |my )?(.+?) routine|(?:delete|remove) (?:the |my )?(?!(?:that|this|it|them|everything|all)$)((?:(?! from | on | in ).)+)", m -> new Call("routine", "action", "delete", "name", routineName(first(m, 1, 2))));
        // What Welly remembers (design §6): the TV's own business, answered before any AI
        on("(?:that'?s wrong,? |actually,? |no,? )?i (?:really |do |actually )?(love|like|adore|enjoy|hate|can'?t stand|don'?t like|do not like|dislike|am not into|'?m not into) "
                + "(?!(?:it|this|that|them|you|him|her)(?: |$)|to )(.+?)(?: now| too| a lot| so much| anymore)?", m -> like(m.group(1), m.group(2)));
        on("my (?:all.?time )?(?:favou?rite|fave) (actor|actress|director|movie|film|show|series|sitcom|franchise)(?: ever| of all time)? (?:is|are|has to be|would be) (.+)", m ->
                new Call("remember", "kind", m.group(1).matches("act.*|dir.*") ? "person" : m.group(1).equals("franchise") ? "franchise" : "title", "about", m.group(2), "like", "true"));
        on("(.+?) (?:is|are) my (?:all.?time )?(?:favou?rites?|fave|comfort show|guilty pleasure)(?: ever| of all time)?|i'?m (?:a )?(?:such a )?(?:big|huge|massive) fan of (.+)|i'?m (?:really |so |totally )?(?:obsessed with|hooked on|into) (.+)"
                + "|i'?m a (?:big|huge|massive) (.+?) fan", m -> taste(first(m, 1, 2, 3, 4), true, false));
        on("i'?m (?:so |really |kind of |a bit )?(?:sick|tired|bored) of (.+)|(.+?) (?:bores?|scares?|creeps?) me(?: out| to death)?|i(?:'?ve)? never (?:really )?(?:liked|got(?:ten)? into) (.+)", m -> taste(first(m, 1, 2, 3), false, true));
        on("(?:please )?call me (.+)|my name is (.+)", m -> new Call("remember", "kind", "name", "about", capitals(first(m, 1, 2))));
        on("forget (?:everything|all of it|all about me|what you know about me)|(?:wipe|clear|erase) (?:your|my) memory", m -> new Call("show_setting", "key", "welly.forget"));
        on("forget (?:that|it|this)", m -> new Call("forget"));
        on("forget (?:that )?(.+)", m -> new Call("forget", "what", m.group(1)));
        on("(?:stop|don'?t|do not) learn(?:ing)?(?: (?:from )?(?:what i watch|me|anything))?", m -> new Call("learning", "action", "off"));
        on("(?:(?:start|keep) learning|(?:you can )?learn again)(?: (?:from )?(?:what i watch|me))?(?: again)?", m -> new Call("learning", "action", "on"));
        on("(?:don'?t|do not) learn (?:from )?(?:this |anything )?(?:tonight|today|now)|no learning tonight", m -> new Call("learning", "action", "tonight"));
        on("(?:that|it|this) (?:wasn'?t|was not) me|(?:that|it) was(?:n'?t| not) (?:me|mine)|not me", m -> new Call("learning", "action", "not_me"));
        on("(?:that'?s |that is |it'?s |it is )?not (?:for me|my thing|my kind of thing)|i'?m not into (?:it|that|this)|not (?:that|this) one", m -> new Call("rate", "like", "false"));
        on("i (?:really )?(?:loved|liked|enjoyed) (?:that|it|this)(?: one)?|loved it|(?:that|it) was (?:great|amazing|so good|awesome|brilliant)", m -> new Call("rate", "like", "true"));
        on("my (?:favou?rite )?team is (?:the )?(.+)", m -> new Call("remember", "kind", "team", "about", capitals(m.group(1)), "like", "true"));
        // Better picks and more knowledge (design §11, §3.6, §3.7)
        on("when do(?:es)? my team play(?: next)?|my team'?s next (?:game|match)", m -> new Call("scores", "mine", "true", "next", "true"));
        on("how did my team do|did my team win|my team'?s (?:game|match|score)", m -> new Call("scores", "mine", "true"));
        on("when do(?:es)? (?:the )?(?!(?:it|this|that|they|we|i|you)\\b)(.+?) play(?: next)?", m -> new Call("scores", "team", m.group(1), "next", "true"));
        on("how did (?:the )?(?!(?:it|this|that|they|we|i|you)\\b)(.+?) do|did (?:the )?(?!(?:it|this|that|they|we|i|you)\\b)(.+?) win", m -> new Call("scores", "team", first(m, 1, 2)));
        on("(?:play|show|watch)(?: me)? (?:the |a |its )?trailer(?: (?:for|of) (.+))?", m -> new Call("title_info", "what", "trailer", "title", m.group(1)));
        on("when(?:'?s| is| does) the next episode(?: of (.+?))?(?: (?:come out|out|on|air))?|when does (?:it|this show|the show) come back", m -> new Call("title_info", "what", "next_episode", "title", m.group(1)));
        on("(?:show me )?the rest of (?:that|the|this) (?:film |movie )?series(?: in order)?|(?:what order (?:do i|should i) watch )?(?:the )?(.+?) (?:movies|films) in order", m -> new Call("title_info", "what", "series", "title", m.group(1)));
        on("what (?:did|have) i (?:watch|watched|been watching)(?: (?:in \\w+|(?:last|this) (?:week|month|year)|yesterday|today|tonight|last night|lately|recently))?", m -> new Call("know", "topic", "watched"));
        on("have i (?:seen|watched) (.+?)(?: before)?", m -> new Call("search_titles", "query", m.group(1)));
        // Something to watch
        on("(?:what(?:'?s| is) on |show(?: me)? |open )?my list", m -> new Call("my_list", "action", "list"));
        on("(?:a |something |a film |a movie |pick (?:something|a film|a movie) )?for (?:everyone|everybody|the family|all of us|us all)|family (?:pick|film|movie)(?: night)?", m -> new Call("family_pick", "profiles", "everyone"));
        on("(?:search |find |show me |look up )(.+) on youtube|(?:search )?youtube (?:for )?(.+)|play (.+) on youtube", m -> new Call("youtube", "query", first(m, 1, 2, 3)));
        on("(?:find|show|give|get|pick|suggest|recommend|i want|put on|play)(?: me)?(?: us)? (?:a |an |some )?(?:good |great |nice )?(?:([a-z-]+(?: fiction)?) )?" + KIND
                + "(?: (?:to|i can|we can) watch)?(?: (?:under|less than|shorter than|in under) " + NUMBER + " ?" + UNIT + ")?", WellyWords::find);
        on("what (?:should|can) (?:i|we) watch|(?:find |pick )?(?:me |us )?something to watch|i'?m bored|surprise me", m -> new Call("search_titles", "kind", "movie"));
        // Sounds
        on("(?:play |put on )?(?:the |some )?(?:sounds? of )?(rain|ocean|sea|waves?|fire|fireplace|brown noise)(?: (?:sounds?|noise))?", m -> new Call("tv_sounds", "sound", sound(m.group(1))));
        on("(?:stop|turn off) the (?:rain|ocean|waves|fire|fireplace|brown noise|noise|sounds?|background sounds?)", m -> new Call("tv_sounds", "sound", "off"));
        // This TV
        on("(?:turn on |switch to |use )?dark mode(?: on)?|turn off light mode", m -> new Call("change_setting", "key", "appearance.theme", "value", "dark"));
        on("(?:turn on |switch to |use )?light mode(?: on)?|turn off dark mode", m -> new Call("change_setting", "key", "appearance.theme", "value", "light"));
        on("lock(?: the (?:tv|screen))?|switch (?:profiles?|users?)|log out", m -> new Call("tv_lock"));
        on("(?:open |show )?(?:the )?(wi-?fi|network|bluetooth|picture|sound|accessibility) settings?", m -> new Call("settings", "page", m.group(1).replace("-", "")));
        on("(?:open |show |go to )(?:the |welly'?s )?(?:settings)|settings", m -> new Call("open_screen", "screen", "settings"));
        on("(?:open |show |start |go )?(?:to )?(?:the )?(home|home screen|all apps|recent apps|recents|lyrics|control cent(?:er|re)|quick panel|screen ?saver)", m -> new Call("open_screen", "screen", screen(m.group(1))));
        on("move (?:this|it) to (?:the |my )?(.+)", m -> new Call("move_to_tv", "tv", m.group(1)));
        on("(?:continue|carry on)(?: watching)? here", m -> new Call("continue_here"));
        on("(?:continue|carry on)(?: watching)?(?: what i was watching)? (?:from|in) (?:the |my )?(.+)",
                m -> knownTv(m.group(1)) ? new Call("continue_here", "tv", m.group(1)) : null);   // "from the beginning" isn't a TV
        on("(?:don't offer|stop offering) (?:that|this|it)(?: (?:show|film|movie))?|not now for (?:that|this) (?:show|film|movie)",   // a bare "not now" answers a question
                m -> new Call("continue_here", "not_now", "true"));
        on("(?:open |switch to |go to |change to )?(?:the )?(hdmi ?\\d|live tv|av)(?: input)?", m -> new Call("input", "name", m.group(1)));
        on("(?:close|quit|exit|kill) (.+)", m -> new Call("close_app", "name", m.group(1)));
        on("(?:open|launch|start|go to) (?:the )?(.+?)(?: app)?", m -> new Call("launch_app", "name", m.group(1)));
        on("tell me (?:about|something about) (.+)|who (?:is|was|were|are) (.+)|what (?:is|was|are|were) (?:a |an )?(.+)", m -> new Call("wikipedia", "query", first(m, 1, 2, 3)));
        on("(?:play|watch|put on|i want to watch) (.+)", m -> new Call("play", "query", m.group(1)));
        on("(?:find|search(?: for)?|look (?:up|for)|show me) (.+)", m -> new Call("search_titles", "query", m.group(1)));
    }

    /** What to do for these words; empty when they aren't a plain request. All parts of "x and y" must be ones. */
    static List<Call> parse(String words) {
        String w = tidy(words);
        if (w.isEmpty() || w.length() > 200) return Collections.emptyList();
        if (!w.startsWith("remind me") && !w.startsWith("when i say")) {   // "remind me to feed the cat and the dog" is one, and a routine
            String[] parts = w.split("\\s*(?:,? and then |,? then |,? and (?!a half)|, )\\s*");
            if (parts.length > 1 && parts.length <= 6) {
                List<Call> all = new ArrayList<>();
                for (String p : parts) {
                    Call c = p.matches("(?:play|open|start|watch) (?:it|that|the first(?: one)?)") && found(all) ? new Call("play") : one(p);
                    if (c == null) {
                        all.clear();
                        break;
                    }
                    all.add(c);
                }
                if (!all.isEmpty()) return all;
            }
        }
        Call c = one(w);
        return c == null ? Collections.<Call>emptyList() : Collections.singletonList(c);
    }

    private static boolean found(List<Call> so) {
        return !so.isEmpty() && so.get(so.size() - 1).tool.equals("search_titles");
    }

    private static Call one(String w) {
        for (Object[] r : RULES) {
            Matcher m = ((Pattern) r[0]).matcher(w);
            if (!m.matches()) continue;
            Call c = ((Make) r[1]).call(m);
            if (c != null) return c;
        }
        return null;
    }

    private static String tidy(String words) {
        String w = words == null ? "" : words.toLowerCase(Locale.ROOT).replace('’', '\'').replaceAll("\\s+", " ").trim();
        w = w.replaceAll("[.!?…]+$", "").trim();
        w = w.replaceAll("^(?:(?:hey|hi|ok|okay) )?welly[,!.]? ?", "");
        w = w.replaceAll("^(?:please |can you |could you |would you |will you |i'd like you to )+(?:please )?", "");
        return w.replaceAll("(?<!\\bnot),? (?:please|thanks|thank you|for me)$", "").trim();   // "not for me" keeps it
    }

    private static final List<String> PERSONAL = java.util.Arrays.asList("remember", "forget", "learning", "rate", "routine");

    /** Only what they say about themselves ("I hate horror", "call me Max", "that wasn't me"): kept before any AI hears it. */
    static boolean personal(List<Call> calls) {
        if (calls.isEmpty()) return false;
        for (Call c : calls) if (!PERSONAL.contains(c.tool) && !(c.tool.equals("show_setting") && "welly.forget".equals(c.args.get("key")))) return false;
        return true;
    }

    /** "movie night, lights off and open netflix": the shortest name (4 words at most) after which every step is understood. */
    private static Call routine(String said) {
        String w = said.replaceAll("^[\"'“]|[\"'”]", "");
        String[] words = w.split(" ");
        for (int n = 1; n <= 4 && n < words.length; n++) {
            String name = routineName(String.join(" ", java.util.Arrays.asList(words).subList(0, n)).replaceAll(",$", ""));
            String steps = String.join(" ", java.util.Arrays.asList(words).subList(n, words.length))
                    .replaceAll("^,?\\s*(?:then |do |you |please |welly )*", "");
            if (!name.isEmpty() && steps(steps)) return new Call("routine", "action", "save", "name", name, "steps", steps);
        }
        return null;
    }

    /** Steps a routine may keep: every part understood here, none a routine itself. */
    static boolean steps(String steps) {
        List<Call> all = parse(steps);
        for (Call c : all) if (c.tool.equals("routine")) return false;
        return !all.isEmpty();
    }

    /** A routine's name as it's kept and matched: "Start the Movie Night routine" → "movie night". */
    static String routineName(String words) {
        return tidy(words).replaceAll("^(?:start|run|do|begin|it'?s|time for|let'?s do) ", "").replaceAll("^(?:the|my) ", "")
                .replaceAll(" routine$", "").replaceAll("[,.;:!?\"“”]", "").trim();
    }

    /** "max power" → "Max Power": the words came lower-cased. */
    static String capitals(String name) {
        StringBuilder out = new StringBuilder();
        for (String w : name.split(" ")) if (!w.isEmpty()) out.append(out.length() == 0 ? "" : " ").append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        return out.toString();
    }

    private static Call like(String verb, String what) {
        boolean yes = verb.matches("love|like|adore|enjoy");
        return new Call("remember", "kind", "taste", "about", what, "like", yes ? "true" : "false");   // WellyLearn tells a genre from a title
    }

    /** A taste said in passing. `genre`: only one Welly knows, since "I'm sick of waiting" isn't about a film. */
    private static Call taste(String what, boolean yes, boolean genre) {
        if (what.matches("(?:it|this|that|these|those|them|you|him|her|he|she|they|which|what|who)(?: .*)?") || genre && Taste.genre(what) == 0) return null;
        return new Call("remember", "kind", "taste", "about", what, "like", yes ? "true" : "false");
    }

    /** Something a person would react to ("I love Ghibli"), so a brain words the answer; "forget that" is just done. */
    static boolean chat(List<Call> calls) {
        for (Call c : calls) if (!c.tool.equals("remember") && !(c.tool.equals("rate") && "true".equals(c.args.get("like")))) return false;
        return true;
    }

    /** "Yes" to "Turn the TV off?": a short, plain yes and nothing else. `yes` is the word in the TV's language. */
    static boolean yes(String words, String yes) {
        String w = tidy(words);
        return w.equalsIgnoreCase(yes) || w.matches("(?:yes|yeah|yep|yup|sure|ok|okay|do it|go ahead|yes,? (?:do it|go ahead|sure))");
    }

    static boolean no(String words, String no) {
        String w = tidy(words);
        return w.equalsIgnoreCase(no) || w.matches("(?:no|nope|nah|no,? (?:don'?t|thanks|thank you)|don'?t|cancel|never ?mind|forget it|stop|not (?:right )?now)");
    }

    // MARK: - The parts

    private static String first(Matcher m, int... groups) {
        for (int g : groups) if (m.group(g) != null) return m.group(g);
        return "";
    }

    /** How many, or -1. */
    static double number(String n) {
        if (n == null) return -1;
        if (n.matches("\\d{1,5}")) return Integer.parseInt(n);
        if (n.startsWith("half")) return 0.5;
        String[] w = {"one", "two", "three", "four", "five", "ten", "fifteen", "twenty", "thirty", "forty", "forty five", "sixty", "ninety"};
        int[] v = {1, 2, 3, 4, 5, 10, 15, 20, 30, 40, 45, 60, 90};
        for (int i = 0; i < w.length; i++) if (w[i].equals(n)) return v[i];
        return 1;   // a, an
    }

    private static double minutes(String n, String unit) {
        double v = number(n);
        if (unit != null && unit.endsWith("half")) v += 0.5;
        return unit != null && unit.startsWith("h") ? v * 60 : unit != null && unit.startsWith("s") ? v / 60 : v;
    }

    private static Call seek(String way, Matcher m) {
        if (m.group(1) == null) return new Call("music", "action", way);
        boolean time = m.group(2) != null;
        long s = Math.round(time ? minutes(m.group(1), m.group(2)) * 60 : number(m.group(1)));
        return s < 1 ? null : new Call("music", "action", way, "seconds", String.valueOf(s));
    }

    private static Call timer(String n, String unit) {
        long min = Math.round(minutes(n, unit));
        return min < 1 || min > 240 ? null : new Call("sleep_timer", "minutes", String.valueOf(min));
    }

    private static Call lights(String on, String room, String other, String all) {
        String r = room != null ? room : other;
        String fixture = all.contains("lamp") ? "lamp" : all.contains("bulb") ? "bulb" : "";
        return new Call("lights", "room", room(r), "fixture", fixture, "on", "on".equals(on) ? "true" : "false");
    }

    /** "the kitchen lights", "the reading lamp": a room, or the thing's own name. */
    private static Call named(String on, String name, String kind) {
        String n = name.trim();
        if (n.isEmpty()) return null;
        return new Call("lights", "room", n, "fixture", kind.equals("light") ? "" : kind, "on", "on".equals(on) ? "true" : "false");
    }

    private static Call dim(String name, String kind, String level) {
        int l = Integer.parseInt(level);
        if (l > 100) return null;
        String n = name.trim();
        return new Call("lights", "room", n.isEmpty() ? "" : n.startsWith("room") ? "mine" : n, "fixture", kind.equals("light") ? "" : kind,
                "on", l > 0 ? "true" : "false", "brightness", l > 0 ? String.valueOf(l) : null);
    }

    /** "" when no room was said: the profile's own, or every room, is for the caller to know. */
    private static String room(String r) {
        if (r == null) return "";
        if (r.contains("living") || r.equals("lounge")) return "living";
        if (r.contains("parent")) return "parents";
        if (r.contains("bedroom")) return "bedroom";   // a room of that name, else their own (WellyTools.runFor)
        return r.contains("room") ? "mine" : "all";
    }

    private static String league(String l) {
        switch (l) {
            case "football": return "nfl";
            case "basketball": return "nba";
            case "baseball": return "mlb";
            case "hockey": return "nhl";
            case "soccer": return "mls";
            case "premier league": return "epl";
            default: return l;
        }
    }

    private static String sound(String s) {
        return s.equals("rain") ? "rain" : s.startsWith("fire") ? "fire" : s.startsWith("brown") ? "brown" : "waves";
    }

    private static String screen(String s) {
        if (s.startsWith("home")) return "home";
        if (s.startsWith("recent")) return "recents";
        if (s.startsWith("control") || s.startsWith("quick")) return "quick_panel";
        if (s.startsWith("screen")) return "screensaver";
        return s.replace(' ', '_');
    }

    private static final String[][] GENRES = {
            {"comedy", "funny", "comedy", "comedies", "silly", "light"}, {"horror", "scary", "horror", "spooky", "creepy"},
            {"romance", "romantic", "romance", "rom-com", "romcom"}, {"action", "action", "exciting"}, {"thriller", "thriller", "thrillers", "tense"},
            {"drama", "drama", "dramas", "sad", "serious"}, {"family", "family", "kids", "children's"}, {"animation", "animated", "animation", "cartoon", "cartoons"},
            {"sci-fi", "sci-fi", "scifi", "science fiction", "space"}, {"documentary", "documentary", "documentaries", "true"},
            {"fantasy", "fantasy", "magic"}, {"mystery", "mystery", "detective"}, {"crime", "crime", "heist"}, {"western", "western", "westerns"},
            {"war", "war"}, {"adventure", "adventure"}};

    private static String genre(String word) {
        if (word != null) for (String[] g : GENRES) for (int i = 1; i < g.length; i++) if (g[i].equals(word)) return g[0];
        return "";
    }

    private static Call find(Matcher m) {
        String kind = m.group(2), g = genre(m.group(1));
        if (m.group(1) != null && g.isEmpty()) return null;   // "find mission movies": a search by name, or nothing
        if (g.isEmpty()) g = genre(kind);
        if (m.group(1) == null && g.isEmpty() && m.group(3) == null && kind.matches("something|anything")) return new Call("search_titles", "kind", "movie");
        boolean tv = kind.startsWith("show") || kind.equals("series");
        long max = m.group(3) == null ? 0 : Math.round(minutes(m.group(3), m.group(4) == null && number(m.group(3)) < 5 ? "hours" : m.group(4)));
        return new Call("search_titles", "kind", tv ? "tv" : "movie", "genre", g, "max_runtime", max > 0 && !tv ? String.valueOf(max) : "");
    }
}
