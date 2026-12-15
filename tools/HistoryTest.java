package dev.mahit.tv;

/** Imported watch history: what's kept, what Welly is told, what leaves the picks. */
public final class HistoryTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        History.Taste t = new History.Taste();
        check(t.isEmpty() && History.prompt(t).isEmpty(), "nothing imported: nothing said");
        History.parse("{\"shows\":[{\"title\":\"Dark\",\"count\":9},{\"title\":\"Dark\"},{\"title\":\"\\u0007\"},{}],"
                + "\"movies\":[{\"title\":\"The Irishman\"}],\"channels\":[{\"title\":\"Veritasium\",\"count\":3}]}", t);
        check(t.shows.size() == 1 && t.shows.get(0).equals("Dark"), "one Dark, blanks and control characters dropped: " + t.shows);
        History.parse("{\"channels\":[{\"title\":\"Kurzgesagt\"}]}", t);
        check(t.channels.size() == 2 && t.movies.size() == 1, "a second service adds to the first");
        String p = History.prompt(t);
        check(p.contains("Veritasium; Kurzgesagt") && !p.contains("Dark") && !p.contains("Irishman"), "only the channels go to the brain: " + p);
        check(History.watched(t).contains("dark") && History.watched(t).contains("the irishman")
                && !History.watched(t).contains("veritasium"), "watched: shows and films, lower case, not channels");
        StringBuilder many = new StringBuilder("{\"shows\":[");
        for (int i = 0; i < 100; i++) many.append(i == 0 ? "" : ",").append("{\"title\":\"S").append(i).append("\"}");
        History.Taste big = new History.Taste();
        History.parse(many.append("]}").toString(), big);
        check(big.shows.size() == History.KEEP, "at most KEEP");
        System.out.println("HistoryTest: " + checks + " checks passed");
    }
}
