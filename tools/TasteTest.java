package dev.mahit.tv;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

/** Taste: what a profile's diary adds up to, and what they said winning over it. */
public final class TasteTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static WellyMemory.Seen film(int genre, long at, float part, int minutes) {
        WellyMemory.Seen s = new WellyMemory.Seen();
        s.title = "T" + at;
        s.kind = "movie";
        s.app = "Netflix";
        s.at = at;
        s.part = part;
        s.minutes = minutes;
        s.year = 1995;
        s.genres = new ArrayList<>(Arrays.asList(genre));
        return s;
    }

    private static WellyMemory.Told told(String text, boolean guess) {
        WellyMemory.Told x = new WellyMemory.Told();
        x.kind = "genre";
        x.text = text;
        x.like = 1;
        x.guess = guess;
        return x;
    }

    private static void ranked() {
        Taste t = new Taste();
        t.genres.addAll(Arrays.asList(80, 35));
        List<WellyMemory.Told> said = Arrays.asList(told("comedy", true), told("horror", false));
        check(t.ranked(said).equals(Arrays.asList(27, 35, 80)), "said, picked up, watched: " + t.ranked(said));
        t.never.add(80);
        t.never.add(35);
        check(t.ranked(said).equals(Arrays.asList(27)), "a genre they said no to never leads: " + t.ranked(said));
    }

    public static void main(String[] args) {
        ranked();
        check(Taste.genre("scary movies") == 27 && Taste.genre("a rom-com") == 10749 && Taste.genre("Tom Hanks") == 0, "words to genres");
        check(Taste.name(35).equals("comedy"), "named");
        long now = 1_800_000_000_000L, day = WellyMemory.DAY;
        List<WellyMemory.Seen> diary = new ArrayList<>();
        for (int i = 0; i < 4; i++) diary.add(film(35, now - i * day, 1, 100 + i));
        check(Taste.of(diary, new ArrayList<WellyMemory.Told>(), new ArrayList<long[]>(), new HashSet<String>(), now).genres.isEmpty(), "4 titles aren't a taste");
        diary.add(film(35, now - 5 * day, 1, 110));
        Taste t = Taste.of(diary, new ArrayList<WellyMemory.Told>(), new ArrayList<long[]>(), new HashSet<String>(), now);
        check(t.genres.equals(Arrays.asList(35)) && t.minutes == 102 && t.decade == 1990, "5 are: comedy, about 102 minutes, the 90s: " + t.line());
        check(t.line().contains("comedy") && t.line().contains("102"), t.line());
        for (int i = 0; i < 5; i++) diary.add(film(27, now - i * day, 0.05f, 90));
        check(!Taste.of(diary, new ArrayList<WellyMemory.Told>(), new ArrayList<long[]>(), new HashSet<String>(), now).genres.contains(27), "opened for a moment says nothing");
        check(Taste.worth(film(27, now - 30 * day, 0.05f, 90), now) < 0, "dropped early, long ago: a little bad");

        WellyMemory.Told no = new WellyMemory.Told();
        no.kind = "genre";
        no.text = "comedies";
        no.like = -1;
        Taste said = Taste.of(diary, Arrays.asList(no), new ArrayList<long[]>(), new HashSet<String>(), now);
        check(said.genres.isEmpty() && said.never.contains(35), "what they said wins over what they watched");
        check(said.out(Arrays.asList(35, 18), 0) && !said.out(Arrays.asList(35), 35), "left out, unless they asked for it now");
        Taste wrong = Taste.of(diary, new ArrayList<WellyMemory.Told>(), new ArrayList<long[]>(), new HashSet<>(Arrays.asList("genre:35")), now);
        check(!wrong.genres.contains(35) && !wrong.never.contains(35), "a guess they took back isn't made again, nor held against it");
        no.guess = true;
        Taste seems = Taste.of(diary, Arrays.asList(no), new ArrayList<long[]>(), new HashSet<String>(), now);
        check(seems.cool.contains(35) && !seems.out(Arrays.asList(35), 0), "only seems not to like it: lower, not gone");
        List<long[]> asked = new ArrayList<>();
        for (int i = 0; i < 5; i++) asked.add(new long[] {878, now - i * day});
        Taste asks = Taste.of(new ArrayList<WellyMemory.Seen>(), new ArrayList<WellyMemory.Told>(), asked, new HashSet<String>(), now);
        check(asks.genres.equals(Arrays.asList(878)) && asks.guesses().get(0)[0].equals("genre:878"), "asking for it five times says something");
        check(Taste.subject("genre", "superhero films").equals("superhero") && Taste.subject("title", "Superhero movies").equals("superhero")
                && Taste.subject("title", "zombies").equals("zombies"), "a subject TMDB has no genre for");
        check(Taste.subject("genre", "scary movies").isEmpty() && Taste.subject("title", "Friends").isEmpty() && Taste.subject("title", "The Truman Show").isEmpty()
                && Taste.subject("person", "Adam Sandler").isEmpty(), "a genre, a title or a person isn't one");
        System.out.println("TasteTest: " + checks + " checks passed");
    }
}
