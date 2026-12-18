package dev.mahit.tv;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * What Welly remembers about one profile (docs/superpowers/specs/2026-12-15-welly-ai-design.md §6): what they told it, a
 * diary of what they watched for a year (Taste reads it), the last 20 turns, and their Welly's voice, room and learning
 * switch, in files/welly/<id>.json. It leaves the TV only inside the prompt sent to the brain in use. What's in it is
 * never logged. Guest's lives only in memory, gone with the profile.
 */
final class WellyMemory {
    static final int TURNS = 20, TOLD = 200, DIARY = 500;
    static final long DAY = 86_400_000L, YEAR = 365 * DAY;
    /** Opened again this long after it was finished: watched again. */
    private static final long AGAIN = DAY / 2;
    static final String SECRET = "secret", FULL = "full";
    /** Only the latest of these is kept: a person has one name, one room, one bedtime. */
    private static final List<String> ONE = Arrays.asList("name", "talk", "room", "birthday", "bedtime", "length");
    static final String[] VOICES = {"auto", "warm", "witty", "brief", "calm"};

    /** Something they said: "genre", "person", "title"… and 1 they like it, -1 they don't, 0 a plain fact. */
    static final class Told {
        int id, like;
        String kind = "", text = "";
        long at;
        /** Picked up from how they talk (notice), not said outright: a guess, and what they say always wins. */
        boolean guess;

        /** As the model reads it. */
        String line() {
            if (guess) {
                if (kind.equals("moment")) return text + " (heard on " + new java.text.SimpleDateFormat("EEEE d MMMM", Locale.US).format(new java.util.Date(at)) + ")";
                return like > 0 ? "Seems to like " + text : like < 0 ? "Seems not to like " + text : text;
            }
            return kind.equals("name") ? "Call them " + text : kind.equals("talk") ? "How they want you to talk: " + text
                    : kind.equals("never") ? "Never show them: " + text : like > 0 ? "Likes " + text : like < 0 ? "Doesn't like " + text : text;
        }
    }

    /** One title in the diary; its genres, people and the rest come from TMDB once (WellyTools.learn). */
    static final class Seen {
        long tmdb, at;
        String kind = "", title = "", app = "", lang = "";
        /** How far they got, 0 to 1; -1 when the app never said. */
        float part = -1;
        int again, year, minutes;
        /** In My List, taken off Continue Watching, or from an imported history. */
        boolean listed, hidden, imported, looked;
        List<Integer> genres = Collections.emptyList();
        List<String> people = Collections.emptyList();
    }

    private final File file;   // null for Guest
    private final boolean starts;
    private final List<String[]> turns = new ArrayList<>();   // {role, text}: "user" or "assistant"
    private final List<Told> told = new ArrayList<>();
    private final List<Seen> diary = new ArrayList<>();
    private String talk = "auto", room = "", notMe = "";
    private boolean learn, suggest = true;
    /** Routines, by name ("movie night") → their steps in plain words ("lights off and open netflix"), at most ROUTINES. */
    private final Map<String, String> routines = new java.util.LinkedHashMap<>();
    static final int ROUTINES = 10;
    private long from, notMeAt, guessedAt, importedAt, talkedAt;
    /** The genres they asked to see, {genre, when}: asking for comedies every week says something too. */
    private final List<long[]> asked = new ArrayList<>();
    /** Guesses they took back ("genre:27", "person:tom hanks"): never guessed again, unless they say it themselves. */
    private final Set<String> wrong = new java.util.LinkedHashSet<>();
    static final int NOTICED = 60, ASKED = 100, WRONG = 200;
    /** Something going on in their life now ("an exam on Friday") is kept this long. */
    private static final long MOMENT = 14 * DAY;
    private int nextId = 1;
    /** True once, on the first open after Welly learned to remember: it says so. */
    private boolean hello;

    private static final Map<String, WellyMemory> OPEN = new HashMap<>();

    /** The profile's one memory (Settings and Welly change the same one); a new, empty one for Guest every time. */
    static synchronized WellyMemory of(Context c, ProfileManager.Profile p) {
        if (p.guest()) return new WellyMemory(null, false);
        WellyMemory m = OPEN.get(p.id);
        if (m != null) return m;
        File dir = new File(c.getFilesDir(), "welly");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        File file = new File(dir, safe(p.id) + ".json");
        // Before profiles had ids, the memory was named after the person: it becomes theirs once.
        File old = new File(dir, safe(p.name) + ".json");
        if (!file.exists() && !old.equals(file) && ProfileManager.byId(c, safe(p.name)) == null && old.exists() && !old.renameTo(file)) AppLog.w("Welly memory: couldn't move an old one");
        OPEN.put(p.id, m = new WellyMemory(file, !p.kids()));
        return m;
    }

    /** Someone left this TV (ProfileManager.remove deletes the file): what's still open of theirs goes, unsaved. */
    static synchronized void gone(String id) {
        WellyMemory m = OPEN.remove(id);
        if (m != null) m.empty();
    }

    /** Every profile's as new (Settings › Reset WellyTV Data deletes the files). */
    static synchronized void blank() {
        for (WellyMemory m : OPEN.values()) m.empty();
    }

    private synchronized void empty() {
        turns.clear();
        told.clear();
        diary.clear();
        talk = "auto";
        room = notMe = "";
        asked.clear();
        wrong.clear();
        from = notMeAt = guessedAt = importedAt = talkedAt = 0;
        learn = starts;
        hello = false;
        suggest = true;
        routines.clear();
    }

    /** `learn`: whether it starts out learning from what's watched (not for a child, until the manager says so). */
    WellyMemory(File file, boolean learn) {
        this.file = file;
        this.learn = starts = learn && file != null;
        load();
    }

    private static String safe(String name) {
        String n = name == null ? "" : name.replaceAll("[^A-Za-z0-9_-]", "_");
        return n.isEmpty() ? "me" : n;
    }

    /** Forgets the chats, what it was told and what it learned (Settings › Welly); the voice, room and switch stay. */
    synchronized void wipe() {
        turns.clear();
        told.clear();
        diary.clear();
        asked.clear();
        wrong.clear();
        importedAt = 0;
        save();
    }

    // MARK: - The conversation

    synchronized List<String[]> turns() {
        return new ArrayList<>(turns);
    }

    synchronized void addTurn(String role, String text) {
        if (text == null || text.trim().isEmpty()) return;
        turns.add(new String[] {role, secret(text) ? "(something private, not kept)" : text.trim()});
        while (turns.size() > TURNS) turns.remove(0);
        talkedAt = System.currentTimeMillis();
        for (Iterator<Told> i = told.iterator(); i.hasNext(); ) {
            Told t = i.next();
            if (t.kind.equals("moment") && talkedAt - t.at > MOMENT) i.remove();
        }
        save();
    }

    /** When they last talked, 0 for never: a chat from yesterday isn't carried on as if it were now. */
    synchronized long talkedAt() {
        return talkedAt;
    }

    // MARK: - What they told it

    synchronized List<Told> told() {
        return new ArrayList<>(told);
    }

    /** Changes when a like or a dislike does: suggestions made before are out of date (ForYou). */
    synchronized int tastes() {
        int h = 0;
        for (Told t : told) if (t.like != 0) h = h * 31 + (t.kind + t.text + t.like + t.guess).hashCode();
        return h;
    }

    /** What they told it, as the model reads it. */
    synchronized List<String> facts() {
        return lines(false, TOLD);
    }

    /** Keeps it, in place of what they said about the same thing before. "" when kept, else SECRET or FULL. */
    synchronized String tell(String kind, String text, int like, long now) {
        String t = text == null ? "" : text.trim(), k = kind == null || kind.trim().isEmpty() ? "other" : kind.trim().toLowerCase(Locale.ROOT);
        if (t.isEmpty()) return "";
        if (t.length() > 200) t = t.substring(0, 200);
        if (secret(t)) return SECRET;
        if (k.equals("talk") && Arrays.asList(VOICES).contains(t.toLowerCase(Locale.ROOT))) {
            talk = t.toLowerCase(Locale.ROOT);
            drop("talk", null);
            save();
            return "";
        }
        drop(k, t);
        if (told.size() >= TOLD) dropGuess();   // what they say comes before what was guessed
        if (told.size() >= TOLD) return FULL;
        wrong.remove(key(k, t));
        add(k, t, k.equals("never") ? -1 : Integer.signum(like), now);
        save();
        return "";
    }

    private Told add(String kind, String text, int like, long now) {
        Told n = new Told();
        n.id = nextId++;
        n.kind = kind;
        n.text = text;
        n.like = like;
        n.at = now;
        told.add(n);
        return n;
    }

    // MARK: - What it noticed

    private static final List<String> NOTICES = Arrays.asList("genre", "title", "franchise", "person", "team", "birthday", "bedtime", "length", "moment");

    private static final String THINGS = "genre|title|franchise|person|team";

    /** A guess's name, for telling two apart: "genre:27" whatever the word for it. What's about them is kept only as a hash: forgotten is forgotten. */
    static String key(String kind, String text) {
        if (!kind.matches(THINGS)) return kind + ":" + Integer.toHexString(text.toLowerCase(Locale.ROOT).hashCode());
        int g = kind.equals("genre") ? Taste.genre(text) : 0;
        return kind + ":" + (g > 0 ? String.valueOf(g) : text.toLowerCase(Locale.ROOT));
    }

    /**
     * Keeps something picked up from how they talk. False when it isn't: learning is off, they said something about the same
     * thing themselves, they took it back before, or it's nobody's business (secret, delicate).
     */
    synchronized boolean notice(String kind, String text, int like, long now) {
        String t = text == null ? "" : text.trim(), k = NOTICES.contains(kind) ? kind : "other";
        if (like == 0 && k.matches(THINGS)) k = "other";   // "quotes The Office at dinner": a habit, not a title
        boolean thing = k.matches(THINGS);   // a name ("Doctor Who") isn't about them
        if (t.isEmpty() || t.length() > 120 || !learning(now) || secret(t) || !thing && delicate(t) || wrong.contains(key(k, t))) return false;
        int guesses = 0;
        for (Told x : told) {
            if (!x.guess && same(x, k, t)) return false;
            if (x.guess) guesses++;
        }
        drop(k, t);
        if (guesses >= NOTICED) dropGuess();
        if (told.size() >= TOLD) return false;
        add(k, t, Integer.signum(like), now).guess = true;
        save();
        return true;
    }

    /** The oldest guess goes. */
    private void dropGuess() {
        for (Iterator<Told> i = told.iterator(); i.hasNext(); ) {
            if (!i.next().guess) continue;
            i.remove();
            return;
        }
    }

    /** The newest `max` guesses, as the model reads them. */
    synchronized List<String> noticed(int max) {
        return lines(true, max);
    }

    /** "That's wrong": a guess (key) that isn't made again. */
    synchronized void notThat(String key) {
        wrong.add(key);
        if (wrong.size() > WRONG) wrong.remove(wrong.iterator().next());
        save();
    }

    synchronized Set<String> wrong() {
        return new java.util.HashSet<>(wrong);
    }

    /** They asked for this genre; once a day at most, so "another one" doesn't count again. */
    synchronized void ask(int genre, long now) {
        if (genre <= 0 || !learning(now)) return;
        for (long[] a : asked) if (a[0] == genre && now - a[1] < AGAIN) return;
        asked.add(new long[] {genre, now});
        while (asked.size() > ASKED) asked.remove(0);
        save();
    }

    synchronized List<long[]> asked() {
        return new ArrayList<>(asked);
    }

    private static final Pattern DELICATE = Pattern.compile("(?i)\\b(?:insomnia|sleep(?:s|ing)? (?:poorly|badly|issues?|problems?|troubles?)|(?:can'?t|trouble|hard time) sleep(?:ing)?|sick|ill|pains?|injur\\w*|headaches?|migraines?|diet\\w*|weight|calories|allerg\\w*|period|"
            + "depress\\w*|anxiety|anxious|diagnos\\w*|medicat\\w*|medicine|illness|disease|cancer|diabet\\w*|adhd|autis\\w*|"
            + "therap\\w*|pregnan\\w*|surgery|hospital|doctor|suicid\\w*|drunk|alcohol\\w*|drugs?|salary|debts?|loans?|mortgage|broke|bankrupt\\w*|"
            + "christian\\w*|catholic\\w*|muslim\\w*|islam\\w*|hindu\\w*|jew(?:s|ish)?|buddhis\\w*|atheis\\w*|religio\\w*|church|mosque|temple|"
            + "republicans?|democrats?|liberals?|conservatives?|politic\\w*|vot(?:e|es|ed|ing)|trump|biden|"
            + "girlfriend|boyfriend|crush|dating|divorc\\w*|break ?up|broke up|affair|gay|lesbian|bisexual|trans(?:gender)?)\\b");

    /**
     * Health, money, religion, politics and relationships are never picked up quietly; a person may still tell Welly. Pure.
     * shortcut: English words, behind the prompt's own rule; add a language if a brain is seen noticing these in one.
     */
    static boolean delicate(String text) {
        return DELICATE.matcher(text).find();
    }

    private List<String> lines(boolean guess, int max) {
        List<String> out = new ArrayList<>();
        for (int i = told.size() - 1; i >= 0 && out.size() < max; i--) if (told.get(i).guess == guess) out.add(0, told.get(i).line());
        return out;
    }

    /** What was said before about the same thing: one of ONE, the same genre, or the same words. `text` null: all of the kind. */
    private void drop(String kind, String text) {
        for (Iterator<Told> i = told.iterator(); i.hasNext(); ) {
            if (same(i.next(), kind, text)) i.remove();
        }
    }

    private static boolean same(Told t, String kind, String text) {
        return t.kind.equals(kind) && (text == null || ONE.contains(kind)) || text != null && t.text.equalsIgnoreCase(text)
                || text != null && kind.equals("genre") && t.kind.equals("genre") && Taste.genre(text) > 0 && Taste.genre(text) == Taste.genre(t.text);
    }

    /** "Welly, forget that": the newest goes. Returns it, or null when there was none. */
    synchronized String forgetLast() {
        if (told.isEmpty()) return null;
        Told t = told.remove(told.size() - 1);
        notThat(key(t.kind, t.text));   // nor picked up again from this same chat
        return t.line();
    }

    /** "Forget that I like football": every line with all of those words (the small ones aside). Returns them. */
    synchronized List<String> forget(String what) {
        List<String> words = new ArrayList<>(), gone = new ArrayList<>();
        for (String w : words(what)) if (!SMALL.contains(w)) words.add(w);
        if (words.isEmpty()) return gone;
        for (Iterator<Told> i = told.iterator(); i.hasNext(); ) {
            Told t = i.next();
            if (!words(t.line()).containsAll(words)) continue;
            gone.add(t.line());
            i.remove();
            notThat(key(t.kind, t.text));
        }
        return gone;
    }

    synchronized void forget(int id) {
        for (Iterator<Told> i = told.iterator(); i.hasNext(); ) {
            Told t = i.next();
            if (t.id != id) continue;
            i.remove();
            notThat(key(t.kind, t.text));
        }
    }

    private static final List<String> SMALL = Arrays.asList("i", "i'm", "that", "the", "a", "an", "my", "is", "am", "to", "of", "about", "me", "like",
            "likes", "love", "don't", "doesn't", "hate", "really", "said", "told", "you", "films", "movies", "shows");

    private static List<String> words(String s) {
        return Arrays.asList(s.toLowerCase(Locale.ROOT).replace('’', '\'').split("[^\\p{L}\\p{N}']+"));
    }

    private static final Pattern SECRETS = Pattern.compile("(?i)\\b(?:pass ?(?:word|code|port)|pin (?:code|number|is)|my pin|social security|ssn|cvv|routing number|"
            + "(?:bank )?account number|api key|secret key)\\b|[\\w.+-]+@[\\w-]+\\.\\w+|(?:\\d[ -]?){7,}|"
            + "\\b\\d{1,5} (?:\\w+ ){1,3}(?:street|st|avenue|ave|road|rd|lane|ln|drive|dr|court|ct|boulevard|blvd|way|place|pl)\\b");

    /** Passwords, codes, card, bank, ID and phone numbers, emails and home addresses are never kept. Pure, for the test. */
    static boolean secret(String text) {
        return text != null && SECRETS.matcher(text).find();
    }

    // MARK: - Their Welly

    synchronized String talk() {
        return talk;
    }

    synchronized void setTalk(String voice) {
        talk = voice;
        drop("talk", null);   // what they said about it before
        save();
    }

    /** Their room in the house's lights ("" when nobody said). */
    synchronized String room() {
        return room;
    }

    synchronized void setRoom(String id) {
        room = id;
        save();
    }

    synchronized boolean learn() {
        return learn;
    }

    /** Off keeps what it learned and adds nothing; on again, it starts from then. */
    synchronized void setLearn(boolean on, long now) {
        if (on && (!learn || from > now)) from = now;
        learn = on;
        save();
    }

    /** "Don't learn tonight": nothing watched before `until` is ever learned. */
    synchronized void pause(long until) {
        from = until;
        save();
    }

    /** The one line under Welly's hello (design §12): on unless they turned it off. */
    synchronized boolean suggest() {
        return suggest;
    }

    synchronized void setSuggest(boolean on) {
        suggest = on;
        save();
    }

    // MARK: - Routines (design §9): kept like the voice and room, so Clear Welly's Memory leaves them

    synchronized Map<String, String> routines() {
        return new java.util.LinkedHashMap<>(routines);
    }

    /** The steps of the routine with this name, or null. */
    synchronized String routine(String name) {
        return name == null || name.isEmpty() ? null : routines.get(name);
    }

    /** Keeps it (a routine with the same name is replaced); false when there are already ROUTINES others. */
    synchronized boolean keepRoutine(String name, String steps) {
        if (file == null || !routines.containsKey(name) && routines.size() >= ROUTINES) return false;
        routines.put(name, steps);
        save();
        return true;
    }

    synchronized boolean dropRoutine(String name) {
        if (routines.remove(name) == null) return false;
        save();
        return true;
    }

    synchronized boolean learning(long now) {
        return learn && file != null && now >= from;
    }

    /** Welly hasn't yet said what it now remembers (the first time after the update); `saidHello` once it has. */
    synchronized boolean hello() {
        return hello && file != null && learn;
    }

    synchronized void saidHello() {
        if (!hello) return;
        hello = false;
        save();
    }

    /** What they asked to be called ("call me Max"), "" when they didn't. */
    synchronized String name() {
        for (Told t : told) if (t.kind.equals("name")) return t.text;
        return "";
    }

    /** What they told it, as the model reads it: the newest `max`. */
    synchronized List<String> facts(int max) {
        return lines(false, max);
    }

    /** A guess may be asked about once a day ("You seem to like heist films. Right?"). */
    synchronized boolean mayGuess(long now) {
        if (now - guessedAt < DAY) return false;
        guessedAt = now;
        save();
        return true;
    }

    // MARK: - The diary

    synchronized List<Seen> diary() {
        return new ArrayList<>(diary);
    }

    /**
     * Brings the diary up to date with the profile's Watch Log and My List. Only films, shows and what `apps` (the
     * streaming ones) played: a music or IPTV app's titles aren't. Nothing from before learning was on.
     */
    synchronized void absorb(List<WatchLog.Entry> log, List<Recs.Pick> list, Set<String> apps, long now) {
        if (!learning(now)) return;
        for (int i = log.size() - 1; i >= 0; i--) {   // oldest first
            WatchLog.Entry e = log.get(i);
            if (e.title == null || e.title.isEmpty() || e.at < from || e.tmdbId <= 0 && !apps.contains(e.pkg)) continue;
            if (e.title.equalsIgnoreCase(notMe) && e.at - notMeAt < AGAIN) continue;
            Seen s = find(e.tmdbId, e.title);
            if (s == null) diary.add(s = new Seen());
            float part = e.progress();
            if (s.part >= Taste.FINISHED && e.at - s.at > AGAIN) {
                s.again++;
                s.part = part;
            } else s.part = Math.max(s.part, part);
            if (s.imported && e.at > s.at) s.imported = false;
            s.at = Math.max(s.at, e.at);
            s.title = e.title;
            s.hidden = e.hidden;
            if (e.tmdbId > 0) s.tmdb = e.tmdbId;
            if (e.kind != null && !e.kind.isEmpty()) s.kind = e.kind;
            if (e.app != null) s.app = e.app;
        }
        for (Seen s : diary) s.listed = false;
        for (Recs.Pick p : list) {
            Seen s = find(p.id, p.title);
            if (s == null) {
                diary.add(s = new Seen());
                s.tmdb = p.id;
                s.kind = p.kind;
                s.title = p.title;
                s.at = now;
            }
            s.listed = true;
        }
        trim(now);
        save();
    }

    /** An imported history (History), each time a new one came: its titles as finished, when it was brought in. */
    synchronized void absorb(List<String> shows, List<String> films, long at, long now) {
        if (!learning(now) || at == importedAt) return;
        for (Iterator<Seen> i = diary.iterator(); i.hasNext(); ) if (i.next().imported) i.remove();
        for (int i = 0; i < shows.size() + films.size(); i++) {
            boolean show = i < shows.size();
            String title = show ? shows.get(i) : films.get(i - shows.size());
            if (find(0, title) != null) continue;
            Seen s = new Seen();
            s.title = title;
            s.kind = show ? "tv" : "movie";
            s.part = 1;
            s.at = at;
            s.imported = true;
            diary.add(s);
        }
        importedAt = at;
        trim(now);
        save();
    }

    private Seen find(long tmdb, String title) {
        for (Seen s : diary) if (tmdb > 0 && s.tmdb == tmdb) return s;
        for (Seen s : diary) if ((tmdb <= 0 || s.tmdb <= 0) && s.title.equalsIgnoreCase(title)) return s;
        return null;
    }

    /** A year at most, 500 at most (the oldest go), and what only My List brought leaves with it. */
    private void trim(long now) {
        for (Iterator<Seen> i = diary.iterator(); i.hasNext(); ) {
            Seen s = i.next();
            if (now - s.at > YEAR || !s.listed && s.app.isEmpty() && !s.imported) i.remove();
        }
        Collections.sort(diary, (a, b) -> Long.compare(b.at, a.at));   // newest first
        while (diary.size() > DIARY) diary.remove(diary.size() - 1);
    }

    /** "That wasn't me": the last title watched leaves the diary, and isn't learned again tonight. Returns it, or null. */
    synchronized String notMe(long now) {
        for (Seen s : diary) {   // newest first
            if (s.app.isEmpty()) continue;
            diary.remove(s);
            notMe = s.title;
            notMeAt = now;
            save();
            return s.title;
        }
        return null;
    }

    /** The newest titles whose details aren't in yet. */
    synchronized List<Seen> unknown(int max) {
        List<Seen> out = new ArrayList<>();
        for (Seen s : diary) if (!s.looked && out.size() < max) out.add(s);
        return out;
    }

    /** A title's details, as TMDB has them; `genres` null: it doesn't know the title. */
    synchronized void details(Seen s, String kind, long tmdb, List<Integer> genres, List<String> people, int year, int minutes, String lang) {
        s.looked = true;
        if (genres != null) {
            s.kind = kind;
            s.tmdb = tmdb;
            s.genres = genres;   // whole lists: Taste may be reading the old ones
            s.people = people;
            s.year = year;
            s.minutes = minutes;
            s.lang = lang;
        }
        save();
    }

    /** Watched already, as far as this TV knows. */
    synchronized boolean watched(long tmdb, String title) {
        Seen s = find(tmdb, title);
        return s != null && (s.part >= 0.5f || s.again > 0);
    }

    // MARK: - The file

    private void load() {
        if (file == null) return;
        if (!file.exists()) return;
        try (InputStream in = new FileInputStream(file)) {
            byte[] b = new byte[(int) file.length()];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            read(new JSONObject(new String(b, 0, n, StandardCharsets.UTF_8)));
        } catch (Exception e) {
            AppLog.w("Welly memory: can't read it (" + e.getClass().getSimpleName() + ")");
        }
    }

    private void read(JSONObject o) {
        JSONArray t = o.optJSONArray("turns");
        for (int i = 0; t != null && i < t.length(); i++) {
            JSONObject e = t.optJSONObject(i);
            if (e != null) turns.add(new String[] {e.optString("role"), e.optString("text")});
        }
        JSONArray old = o.optJSONArray("facts");   // version 1: plain notes
        for (int i = 0; old != null && i < old.length(); i++) {
            String f = old.optString(i);
            if (!f.startsWith("Opened ") && !f.isEmpty() && !secret(f)) {   // titles opened are the diary's
                Told n = new Told();
                n.id = nextId++;
                n.kind = "other";
                n.text = f;
                told.add(n);
            }
        }
        if (o.optInt("v") < 2) {
            hello = true;
            return;
        }
        JSONArray a = o.optJSONArray("told");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject e = a.optJSONObject(i);
            if (e == null) continue;
            Told n = new Told();
            n.id = e.optInt("id");
            n.kind = e.optString("kind");
            n.text = e.optString("text");
            n.like = e.optInt("like");
            n.at = e.optLong("at");
            n.guess = e.optInt("guess") == 1;
            nextId = Math.max(nextId, n.id + 1);
            told.add(n);
        }
        a = o.optJSONArray("diary");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject e = a.optJSONObject(i);
            if (e == null) continue;
            Seen s = new Seen();
            s.tmdb = e.optLong("id");
            s.at = e.optLong("at");
            s.kind = e.optString("k");
            s.title = e.optString("t");
            s.app = e.optString("a");
            s.lang = e.optString("l");
            s.part = e.optInt("p", -1) < 0 ? -1 : e.optInt("p") / 100f;
            s.again = e.optInt("g");
            s.year = e.optInt("y");
            s.minutes = e.optInt("m");
            s.listed = e.optInt("ml") == 1;
            s.hidden = e.optInt("h") == 1;
            s.imported = e.optInt("im") == 1;
            s.looked = e.optInt("ok") == 1;
            JSONArray g = e.optJSONArray("gs"), p = e.optJSONArray("ps");
            s.genres = new ArrayList<>();
            s.people = new ArrayList<>();
            for (int j = 0; g != null && j < g.length(); j++) s.genres.add(g.optInt(j));
            for (int j = 0; p != null && j < p.length(); j++) s.people.add(p.optString(j));
            diary.add(s);
        }
        talk = o.optString("talk", "auto");
        room = o.optString("room");
        learn = o.optBoolean("learn", learn);
        from = o.optLong("from");
        notMe = o.optString("notMe");
        notMeAt = o.optLong("notMeAt");
        guessedAt = o.optLong("guessedAt");
        importedAt = o.optLong("importedAt");
        talkedAt = o.optLong("talkedAt");
        a = o.optJSONArray("asked");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONArray e = a.optJSONArray(i);
            if (e != null) asked.add(new long[] {e.optLong(0), e.optLong(1)});
        }
        a = o.optJSONArray("wrong");
        for (int i = 0; a != null && i < a.length(); i++) wrong.add(a.optString(i));
        hello = o.optBoolean("hello") || o.optInt("v") < 3;   // 3: it picks things up as they talk, so it says so once
        suggest = o.optBoolean("suggest", true);
        JSONArray rs = o.optJSONArray("routines");
        for (int i = 0; rs != null && i < rs.length() && routines.size() < ROUTINES; i++) {
            JSONObject e = rs.optJSONObject(i);
            if (e != null && !e.optString("n").isEmpty() && !e.optString("s").isEmpty()) routines.put(e.optString("n"), e.optString("s"));
        }
    }

    private JSONObject json() throws JSONException {
        JSONObject o = new JSONObject().put("v", 3).put("talkedAt", talkedAt).put("wrong", new JSONArray(wrong)).put("talk", talk).put("room", room).put("learn", learn).put("from", from)
                .put("notMe", notMe).put("notMeAt", notMeAt).put("guessedAt", guessedAt).put("importedAt", importedAt).put("hello", hello).put("suggest", suggest);
        JSONArray rs = new JSONArray();
        for (Map.Entry<String, String> e : routines.entrySet()) rs.put(new JSONObject().put("n", e.getKey()).put("s", e.getValue()));
        o.put("routines", rs);
        JSONArray t = new JSONArray(), a = new JSONArray(), d = new JSONArray();
        for (String[] e : turns) t.put(new JSONObject().put("role", e[0]).put("text", e[1]));
        for (Told n : told) {
            JSONObject e = new JSONObject().put("id", n.id).put("kind", n.kind).put("text", n.text).put("like", n.like).put("at", n.at);
            a.put(n.guess ? e.put("guess", 1) : e);
        }
        JSONArray as = new JSONArray();
        for (long[] e : asked) as.put(new JSONArray().put(e[0]).put(e[1]));
        o.put("asked", as);
        for (Seen s : diary) {
            JSONObject e = new JSONObject().put("at", s.at).put("k", s.kind).put("t", s.title).put("a", s.app);   // what's empty is left out
            if (s.tmdb > 0) e.put("id", s.tmdb);
            if (s.part >= 0) e.put("p", Math.round(s.part * 100));
            if (s.again > 0) e.put("g", s.again);
            if (s.year > 0) e.put("y", s.year);
            if (s.minutes > 0) e.put("m", s.minutes);
            if (!s.lang.isEmpty()) e.put("l", s.lang);
            if (s.listed) e.put("ml", 1);
            if (s.hidden) e.put("h", 1);
            if (s.imported) e.put("im", 1);
            if (s.looked) e.put("ok", 1);
            if (!s.genres.isEmpty()) e.put("gs", new JSONArray(s.genres));
            if (!s.people.isEmpty()) e.put("ps", new JSONArray(s.people));
            d.put(e);
        }
        return o.put("turns", t).put("told", a).put("diary", d);
    }

    private void save() {
        if (file == null) return;
        try {
            File part = new File(file.getPath() + ".part");
            try (OutputStream out = new FileOutputStream(part)) {
                out.write(json().toString().getBytes(StandardCharsets.UTF_8));
            }
            if (!part.renameTo(file)) AppLog.w("Welly memory: couldn't save");
        } catch (Exception e) {
            AppLog.w("Welly memory: couldn't save (" + e.getClass().getSimpleName() + ")");
        }
    }
}
