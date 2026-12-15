package dev.mahit.tv;

import java.util.ArrayList;
import java.util.Arrays;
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

    public static void main(String[] args) {
        check(Taste.genre("scary movies") == 27 && Taste.genre("a rom-com") == 10749 && Taste.genre("Tom Hanks") == 0, "words to genres");
        check(Taste.name(35).equals("comedy"), "named");
        long now = 1_800_000_000_000L, day = WellyMemory.DAY;
        List<WellyMemory.Seen> diary = new ArrayList<>();
        for (int i = 0; i < 4; i++) diary.add(film(35, now - i * day, 1, 100 + i));
        check(Taste.of(diary, new ArrayList<WellyMemory.Told>(), now).genres.isEmpty(), "4 titles aren't a taste");
        diary.add(film(35, now - 5 * day, 1, 110));
        Taste t = Taste.of(diary, new ArrayList<WellyMemory.Told>(), now);
        check(t.genres.equals(Arrays.asList(35)) && t.minutes == 102 && t.decade == 1990, "5 are: comedy, about 102 minutes, the 90s: " + t.line());
        check(t.line().contains("comedy") && t.line().contains("102"), t.line());
        for (int i = 0; i < 5; i++) diary.add(film(27, now - i * day, 0.05f, 90));
        check(!Taste.of(diary, new ArrayList<WellyMemory.Told>(), now).genres.contains(27), "opened for a moment says nothing");
        check(Taste.worth(film(27, now - 30 * day, 0.05f, 90), now) < 0, "dropped early, long ago: a little bad");

        WellyMemory.Told no = new WellyMemory.Told();
        no.kind = "genre";
        no.text = "comedies";
        no.like = -1;
        Taste said = Taste.of(diary, Arrays.asList(no), now);
        check(said.genres.isEmpty() && said.never.contains(35), "what they said wins over what they watched");
        check(said.out(Arrays.asList(35, 18), 0) && !said.out(Arrays.asList(35), 35), "left out, unless they asked for it now");
        System.out.println("TasteTest: " + checks + " checks passed");
    }
}
