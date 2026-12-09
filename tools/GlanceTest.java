package io.freemytv;

import java.time.Instant;
import java.util.Calendar;

/** The Glance card's arithmetic: holiday dates, countdowns, the bin night, the moon and the day's picks. */
public final class GlanceTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static boolean is(int[] md, int month, int day) {
        return md[0] == month && md[1] == day;
    }

    public static void main(String[] args) {
        check(is(Glance.easter(2024), 3, 31) && is(Glance.easter(2025), 4, 20) && is(Glance.easter(2026), 4, 5), "Easter");
        check(is(Glance.date("thanksgiving", 2026), 11, 26), "Thanksgiving 2026");
        check(is(Glance.date("mother", 2026), 5, 10) && is(Glance.date("father", 2026), 6, 21), "Mother's and Father's Day 2026");
        check(Glance.epochDay(1970, 1, 1) == 0 && Glance.epochDay(2000, 3, 1) == 11017, "epoch days");
        check(Glance.daysUntil("christmas", 2026, 12, 8) == 17, "17 days to Christmas");
        check(Glance.daysUntil("christmas", 2026, 12, 25) == 0, "Christmas day");
        check(Glance.daysUntil("christmas", 2026, 12, 26) == 364, "after Christmas: next year's");
        check(Glance.daysUntil("newyear", 2026, 12, 31) == 1, "New Year tomorrow");
        check(Glance.binDays(Calendar.WEDNESDAY, Calendar.WEDNESDAY) == 0, "bin night tonight");
        check(Glance.binDays(Calendar.THURSDAY, Calendar.WEDNESDAY) == 1, "bin night tomorrow");
        check(Glance.binDays(Calendar.TUESDAY, Calendar.WEDNESDAY) == 6, "bin night next week");
        check(Glance.week(3) == Glance.week(9) && Glance.week(10) == Glance.week(9) + 1, "weeks start on Sunday");
        long d0 = Glance.epochDay(2026, 12, 9), anchor = Glance.week(d0);
        check(Glance.recycling(anchor, d0) && !Glance.recycling(anchor, d0 + 7) && Glance.recycling(anchor, d0 + 14), "recycling every other week");
        long full = Instant.parse("2024-01-25T17:54:00Z").toEpochMilli(), fresh = Instant.parse("2024-01-11T11:57:00Z").toEpochMilli();
        check(Glance.moonPhase(Glance.moonAge(full)) == 4, "full moon");
        check(Glance.moonPhase(Glance.moonAge(fresh)) == 0, "new moon");
        check(Glance.daysToFull(Glance.moonAge(full)) == 0 && Glance.daysToFull(0) == 15, "days to full moon");
        int a = Glance.ofDay(d0, Glance.WORDS.length), b = Glance.ofDay(d0 + 1, Glance.WORDS.length);
        check(a >= 0 && a < Glance.WORDS.length && a != b && a == Glance.ofDay(d0, Glance.WORDS.length), "a word a day");
        check(Glance.partOfDay(8) == 0 && Glance.partOfDay(13) == 1 && Glance.partOfDay(20) == 2 && Glance.partOfDay(3) == 2, "greeting");
        check(Glance.ZONES.length == Glance.CITIES.length, "a name per city");
        check(Glance.uvLevel(0) == 0 && Glance.uvLevel(2.4) == 0 && Glance.uvLevel(3) == 1 && Glance.uvLevel(6.6) == 2
                && Glance.uvLevel(9) == 3 && Glance.uvLevel(11) == 4, "UV levels");
        check(Glance.aqiLevel(12) == 0 && Glance.aqiLevel(51) == 1 && Glance.aqiLevel(150) == 2 && Glance.aqiLevel(151) == 3
                && Glance.aqiLevel(250) == 4 && Glance.aqiLevel(400) == 5, "AQI categories");
        java.util.List<Integer> rain = java.util.Arrays.asList(10, 20, 40, 70, 90);
        check(Glance.rainSoon(rain, 12, 50) == 3 && Glance.rainSoon(rain, 3, 50) == -1, "rain soon");
        check(!KeysOverlay.bedtime(0, 23) && KeysOverlay.bedtime(22, 22) && KeysOverlay.bedtime(22, 3) && !KeysOverlay.bedtime(22, 7)
                && !KeysOverlay.bedtime(22, 21) && KeysOverlay.bedtime(20, 6), "bedtime hours");
        java.util.List<Integer> wd = java.util.Arrays.asList(3, 4, 5, 6, 7, 1, 2, 3);   // Tue … Tue
        java.util.List<Long> sets = new java.util.ArrayList<>(), rises = new java.util.ArrayList<>();
        for (int i = 0; i < 8; i++) { sets.add(1000_000_000L * i + 600_000_000L); rises.add(1000_000_000L * i + 300_000_000L); }
        long[] sh = Glance.shabbat(0, wd, sets);
        check(sh != null && sh[0] == sets.get(3) - Glance.CANDLES_MS && sh[1] == sets.get(4) + Glance.HAVDALAH_MS, "Shabbat times");
        check(Glance.shabbat(sets.get(4) + Glance.HAVDALAH_MS, wd, sets) == null, "no Shabbat once the forecast's is over");
        long[] ns = Glance.nextSun(400_000_000L, rises, sets);
        check(ns != null && ns[0] == 600_000_000L && ns[1] == 0 && Glance.nextSun(700_000_000L, rises, sets)[1] == 1, "next sunrise or sunset");
        check(Glance.rssTitles("<rss><channel><title>Feed</title><item><title><![CDATA[One &amp; two]]></title></item>"
                + "<item>\n<title>Tom &amp; Jerry&#39;s  day</title></item><item><title>Three</title></item></channel></rss>", 2)
                .equals(java.util.Arrays.asList("One &amp; two", "Tom & Jerry's day")), "headlines: CDATA kept, entities decoded, at most 2");
        check(java.util.Arrays.equals(Glance.lowestFirst(new int[] {80, -1, 15, 100, 40}, 3), new int[] {15, 40, 80})
                && Glance.lowestFirst(new int[] {-1}, 3).length == 0, "batteries, lowest first");
        check(Glance.raining(61) && Glance.raining(81) && Glance.raining(95) && !Glance.raining(3) && !Glance.raining(71), "raining codes");
        System.out.println("GlanceTest: " + checks + " checks passed");
    }
}
