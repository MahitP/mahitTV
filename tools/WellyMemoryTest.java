package dev.mahit.tv;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** What Welly keeps about a profile (WellyMemory): what it's told, what it refuses, the diary, learning, the file. */
public final class WellyMemoryTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static WatchLog.Entry seen(String title, long tmdb, long at, long pos, long dur) {
        WatchLog.Entry e = new WatchLog.Entry();
        e.title = title;
        e.kind = "movie";
        e.app = "Netflix";
        e.pkg = "com.netflix.ninja";
        e.tmdbId = tmdb;
        e.at = at;
        e.position = pos;
        e.duration = dur;
        return e;
    }

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("welly-memory").toFile();
        File f = new File(dir, "p1.json");
        long now = 1_800_000_000_000L, day = WellyMemory.DAY;
        WellyMemory m = new WellyMemory(f, true);

        // Never kept
        for (String s : new String[] {"my password is hunter2", "the wifi passcode is 1234", "my card is 4111 1111 1111 1111", "email me at a.b@mail.com",
                "call me on 555 123 4567", "I live at 12 Oak Street"}) {
            check(WellyMemory.secret(s) && m.tell("other", s, 0, now).equals(WellyMemory.SECRET), "refused: " + s);
        }
        check(!WellyMemory.secret("I like Tom Hanks films from 1994"), "a year isn't a number to hide");
        check(m.told().isEmpty(), "nothing secret was kept");

        // What they say about the same thing replaces it
        check(m.tell("genre", "musicals", -1, now).isEmpty(), "kept");
        check(m.tell("genre", "musicals", 1, now + 1).isEmpty() && m.told().size() == 1 && m.told().get(0).like == 1, "that's wrong, I like musicals now");
        m.tell("genre", "scary movies", -1, now);
        m.tell("genre", "horror", 1, now);
        check(m.told().size() == 2, "horror is scary movies: one line, not two");
        m.tell("name", "Max", 0, now);
        m.tell("name", "Maxi", 0, now);
        check(m.name().equals("Maxi") && m.told().size() == 3, "one name");
        m.tell("talk", "Brief", 0, now);
        check(m.talk().equals("brief") && m.told().size() == 3, "a voice from the list is the setting, not a line");
        m.tell("other", "I like football", 1, now);
        check(m.forget("that I like football").size() == 1 && m.told().size() == 3, "forget that I like football");
        check(m.forgetLast() != null && m.name().isEmpty(), "forget that: the newest");

        // 200 at most, and never dropped without a word
        WellyMemory full = new WellyMemory(null, true);
        for (int i = 0; i < WellyMemory.TOLD; i++) full.tell("other", "fact " + i, 0, now);
        check(full.tell("other", "one more", 0, now).equals(WellyMemory.FULL) && full.told().size() == WellyMemory.TOLD, "full says so");

        // The diary
        Set<String> apps = new HashSet<>(Collections.singletonList("com.netflix.ninja"));
        List<WatchLog.Entry> log = new ArrayList<>();
        log.add(seen("Dune", 438631, now - 2 * day, 9_500, 10_000));   // newest first, as WatchLog gives it
        log.add(seen("Old", 1, now - 400 * day, 10_000, 10_000));
        m.absorb(log, new ArrayList<Recs.Pick>(), apps, now);
        check(m.diary().size() == 1 && m.watched(438631, "Dune"), "finished: in the diary; a year and more: not");
        log.add(0, seen("Dune", 438631, now - day, 2_000, 10_000));
        m.absorb(log, new ArrayList<Recs.Pick>(), apps, now);
        check(m.diary().get(0).again == 1, "watched again after finishing");
        log.add(0, seen("Barbie", 346698, now - 1000, 500, 10_000));
        m.absorb(log, new ArrayList<Recs.Pick>(), apps, now);
        check("Barbie".equals(m.notMe(now)) && m.diary().size() == 1, "that wasn't me: the newest goes");
        m.absorb(log, new ArrayList<Recs.Pick>(), apps, now);
        check(m.diary().size() == 1, "and isn't learned again tonight");

        // Learning
        m.setLearn(false, now);
        log.add(0, seen("Heat", 949, now, 9_000, 10_000));
        m.absorb(log, new ArrayList<Recs.Pick>(), apps, now + 1);
        check(!m.watched(949, "Heat"), "off: nothing new");
        m.setLearn(true, now + 10);
        m.absorb(log, new ArrayList<Recs.Pick>(), apps, now + 20);
        check(!m.watched(949, "Heat"), "on again: from then, not before");
        m.pause(WellyLearn.morning(now + 20));
        check(!m.learning(now + 30) && m.learning(WellyLearn.morning(now + 20)), "don't learn tonight: until 5 in the morning");
        check(!new WellyMemory(null, true).learning(now), "Guest's never learns");
        check(!new WellyMemory(new File(dir, "kid.json"), false).learning(now), "a child's starts off");

        // The file
        m.setRoom("parents");
        WellyMemory again = new WellyMemory(f, true);
        check(again.told().size() == m.told().size() && again.talk().equals("brief") && again.room().equals("parents")
                && again.diary().size() == m.diary().size() && !again.hello(), "read back as saved");

        // Version 1's notes move over; "Opened …" goes to the diary's side
        File old = new File(dir, "old.json");
        Files.write(old.toPath(), "{\"facts\":[\"Likes jazz\",\"Opened Dune\",\"my pin is 1234\"]}".getBytes(StandardCharsets.UTF_8));
        WellyMemory moved = new WellyMemory(old, true);
        check(moved.told().size() == 1 && moved.told().get(0).text.equals("Likes jazz") && moved.hello(), "old notes kept, Opened and secrets left");
        moved.saidHello();
        check(!new WellyMemory(old, true).hello(), "says it once");

        m.wipe();
        check(m.told().isEmpty() && m.diary().isEmpty() && m.talk().equals("brief"), "clear: what it learned goes, the voice stays");
        // Routines: 10 at most, kept across a restart, replaced by name; the suggestions line on by default; none for Guest.
        java.io.File rf = java.io.File.createTempFile("routines", ".json");
        rf.delete();
        WellyMemory r = new WellyMemory(rf, true);
        check(r.suggest(), "suggestions start on");
        for (int i = 0; i < WellyMemory.ROUTINES; i++) check(r.keepRoutine("r" + i, "lights off"), "keeps " + i);
        check(!r.keepRoutine("one too many", "lights off") && r.keepRoutine("r0", "open netflix"), "10 at most, but one can be replaced");
        r.setSuggest(false);
        check(r.dropRoutine("r1") && !r.dropRoutine("r1"), "deleted once");
        WellyMemory reread = new WellyMemory(rf, true);
        check(reread.routines().size() == 9 && "open netflix".equals(reread.routine("r0")) && !reread.suggest(), "kept across a restart");
        r.wipe();
        check(r.routines().size() == 9, "clearing what it remembers keeps routines");
        check(!new WellyMemory(null, true).keepRoutine("x", "lights off"), "Guest keeps none");
        rf.delete();
        System.out.println("WellyMemoryTest: " + checks + " checks passed");
    }
}
