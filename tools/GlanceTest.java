package dev.mahit.tv;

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
        {
            java.util.TimeZone ny = java.util.TimeZone.getTimeZone("America/New_York");
            java.util.Calendar at = java.util.Calendar.getInstance(ny);
            at.clear();
            at.set(2026, java.util.Calendar.DECEMBER, 8, 12, 0);
            long now = at.getTimeInMillis();
            at.set(2026, java.util.Calendar.DECEMBER, 10, 0, 0);
            String ics = "BEGIN:VCALENDAR\r\n"
                    + "BEGIN:VEVENT\r\nDTSTART:20261208T200000Z\r\nDTEND:20261208T210000Z\r\nSUMMARY:Dinner\\, family\r\nEND:VEVENT\r\n"
                    + "BEGIN:VEVENT\r\nDTSTART;TZID=America/New_York:20261102T090000\r\nRRULE:FREQ=WEEKLY;BYDAY=MO,WE\r\nSUMMARY:Team\r\n  standup\r\nEND:VEVENT\r\n"
                    + "BEGIN:VEVENT\r\nDTSTART;VALUE=DATE:20261209\r\nDTEND;VALUE=DATE:20261210\r\nSUMMARY:Holiday\r\nEND:VEVENT\r\n"
                    + "BEGIN:VEVENT\r\nDTSTART;VALUE=DATE:20001209\r\nRRULE:FREQ=YEARLY\r\nSUMMARY:Birthday\r\nEND:VEVENT\r\n"
                    + "BEGIN:VEVENT\r\nDTSTART:20261201T140000Z\r\nRRULE:FREQ=DAILY;COUNT=3\r\nSUMMARY:Ended\r\nEND:VEVENT\r\n"
                    + "BEGIN:VEVENT\r\nDTSTART:20261208T220000Z\r\nSTATUS:CANCELLED\r\nSUMMARY:Cancelled\r\nEND:VEVENT\r\n"
                    + "BEGIN:VEVENT\r\nDTSTART;TZID=America/New_York:20261208T100000\r\nDTEND;TZID=America/New_York:20261208T110000\r\nSUMMARY:Over\r\nEND:VEVENT\r\n"
                    // Gym, daily at 18:00: the 8th left out by EXDATE, the 9th moved to 07:00 by a RECURRENCE-ID event.
                    + "BEGIN:VEVENT\r\nUID:gym\r\nDTSTART;TZID=America/New_York:20261201T180000\r\nRRULE:FREQ=DAILY\r\nEXDATE;TZID=America/New_York:20261208T180000\r\nSUMMARY:Gym\r\nEND:VEVENT\r\n"
                    + "BEGIN:VEVENT\r\nUID:gym\r\nRECURRENCE-ID;TZID=America/New_York:20261209T180000\r\nDTSTART;TZID=America/New_York:20261209T070000\r\nSUMMARY:Gym early\r\nEND:VEVENT\r\n"
                    + "END:VCALENDAR\r\n";
            java.util.List<Glance.Event> ev = Glance.icsEvents(ics, now, at.getTimeInMillis(), ny, 10);
            StringBuilder got = new StringBuilder();
            for (Glance.Event e : ev) got.append(e.title).append(e.allDay ? "*" : "").append('@').append(e.start).append(' ');
            at.set(2026, java.util.Calendar.DECEMBER, 9, 9, 0);
            long standup = at.getTimeInMillis();
            at.set(2026, java.util.Calendar.DECEMBER, 9, 0, 0);
            long dec9 = at.getTimeInMillis();
            at.set(2026, java.util.Calendar.DECEMBER, 9, 7, 0);
            long gym = at.getTimeInMillis();
            check(got.toString().equals("Dinner, family@1796760000000 Holiday*@" + dec9 + " Birthday*@" + dec9 + " Gym early@" + gym
                            + " Team standup@" + standup + " "),
                    "calendar: one-off, all-day, yearly, weekly BYDAY, EXDATE and RECURRENCE-ID; ended, cancelled and past left out: " + got);
        }
        check(Glance.rssTitles("<rss><channel><title>Feed</title><item><title><![CDATA[One &amp; two]]></title></item>"
                + "<item>\n<title>Tom &amp; Jerry&#39;s  day</title></item><item><title>Three</title></item></channel></rss>", 2)
                .equals(java.util.Arrays.asList("One &amp; two", "Tom & Jerry's day")), "headlines: CDATA kept, entities decoded, at most 2");
        check(java.util.Arrays.equals(Glance.lowestFirst(new int[] {80, -1, 15, 100, 40}, 3), new int[] {15, 40, 80})
                && Glance.lowestFirst(new int[] {-1}, 3).length == 0, "batteries, lowest first");
        check(Glance.raining(61) && Glance.raining(81) && Glance.raining(95) && !Glance.raining(3) && !Glance.raining(71), "raining codes");
        // Commute: TomTom's answers.
        try {
            double[] pos = Glance.tomtomPosition("{\"results\":[{\"position\":{\"lat\":51.5,\"lon\":-0.12}}]}");
            check(pos != null && pos[0] == 51.5 && pos[1] == -0.12, "geocode position");
            check(Glance.tomtomPosition("{\"results\":[]}") == null, "no place found");
            int[] m = Glance.routeMinutes("{\"routes\":[{\"summary\":{\"travelTimeInSeconds\":1530,\"trafficDelayInSeconds\":389}}]}");
            check(m[0] == 26 && m[1] == 6, "route minutes and delay");
            check(Glance.routeMinutes("{\"routes\":[]}") == null, "no route");
        } catch (org.json.JSONException e) {
            throw new AssertionError(e);
        }
        check(!Glance.commuteHome(8) && Glance.commuteHome(15), "there in the morning, home after noon");
        // Your cards (tools/card.py): plain text, an id and a title each, at most 8.
        java.util.List<Glance.Custom> cards = Glance.customCards("{\"cards\":[{\"id\":\"steps\",\"title\":\"Steps\\n\",\"value\":\"8,412\"},"
                + "{\"id\":\"steps\",\"title\":\"Twice\"},{\"id\":\"Bad\",\"title\":\"x\"},{\"id\":\"none\",\"value\":\"1\"},"
                + "{\"id\":\"trip\",\"title\":\"Tokyo\",\"subtitle\":\"Until we fly\",\"image\":\"1\"}]}");
        check(cards.size() == 2 && cards.get(0).id.equals("steps") && cards.get(0).title.equals("Steps") && cards.get(0).value.equals("8,412"),
                "cards: a repeated id, a bad one and one without a title are left out");
        check(cards.get(1).picture && !cards.get(0).picture && cards.get(1).subtitle.equals("Until we fly"), "cards: pictures");
        check(Glance.customCards("not json").isEmpty() && Glance.customCards("[]").isEmpty(), "cards: bad JSON shows none");
        StringBuilder many = new StringBuilder("{\"cards\":[");
        for (int i = 0; i < 12; i++) many.append(i == 0 ? "" : ",").append("{\"id\":\"c").append(i).append("\",\"title\":\"t\"}");
        check(Glance.customCards(many.append("]}").toString()).size() == Glance.CUSTOM_MAX, "cards: at most 8");
        check(Glance.plain("a\u202Eb\tc", 40).equals("a b c") && Glance.plain("xxxxxxxxxx", 5).equals("xxxx…"), "cards: one plain line, cut");
        System.out.println("GlanceTest: " + checks + " checks passed");
    }
}
