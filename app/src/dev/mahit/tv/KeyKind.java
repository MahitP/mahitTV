package dev.mahit.tv;

import android.content.Context;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;

/**
 * What a phone can send to the TV through Settings' code (KeyPage): how to get it, its fields, how it's checked and where
 * it's kept. The TV's screen and the phone's page say the same. Never logged.
 */
enum KeyKind {
    TMDB("tmdb"), WATCHMODE("watchmode"), GEMINI("gemini"), CALENDAR("calendar"), COMMUTE("commute");

    final String access;   // RowAccess's name for it

    KeyKind(String access) {
        this.access = access;
    }

    String title() {
        switch (this) {
            case TMDB: return Ui.tr("TMDB Key");
            case WATCHMODE: return Ui.tr("Watchmode Key");
            case GEMINI: return Ui.tr("Gemini Key");
            case CALENDAR: return Ui.tr("Calendar Link");
            default: return Ui.tr("Your Commute");
        }
    }

    String purpose() {
        switch (this) {
            case TMDB: return Ui.tr("The key brings the picks: what’s trending on your streaming apps, with their photos on the screensaver.");
            case WATCHMODE: return Ui.tr("The key makes a pick open the title’s page in its app, where the app allows it.");
            case GEMINI: return Ui.tr("The key lets Welly talk about anything, with Google’s Gemini, for people 18 and over. With a free key, Google may read what’s asked to improve its products.");
            case CALENDAR: return Ui.tr("The link shows today’s and tomorrow’s events beside the clock. Anyone with the link can read that calendar, so it stays on this TV.");
            default: return Ui.tr("The drive to work in the morning and home in the afternoon, with today’s traffic by TomTom.");
        }
    }

    String free() {
        return this == CALENDAR ? Ui.tr("In Google Calendar, on a computer:") : Ui.tr("Free, and it takes two minutes:");
    }

    /** Before pasting: the last step is each screen's own. */
    String[] steps() {
        switch (this) {
            case TMDB: return new String[] {Ui.tr("Create an account at themoviedb.org."), Ui.tr("Open Settings › API and request a developer key.")};
            case WATCHMODE: return new String[] {Ui.tr("Create an account at api.watchmode.com."), Ui.tr("Copy the API key it gives you.")};
            case GEMINI: return new String[] {Ui.tr("Sign in at aistudio.google.com with a Google account."), Ui.tr("Choose Get API key, create one and copy it.")};
            case CALENDAR: return new String[] {Ui.tr("Open Settings and choose your calendar."), Ui.tr("Copy the secret address in iCal format.")};
            default: return new String[] {Ui.tr("Create an account at developer.tomtom.com."), Ui.tr("Copy the API key it gives you.")};
        }
    }

    String scanStep() {
        switch (this) {
            case TMDB: return Ui.tr("Scan this code with your phone and paste the API Read Access Token (or the API Key) there.");
            case CALENDAR: return Ui.tr("Scan this code with your phone and paste the link there.");
            case COMMUTE: return Ui.tr("Scan this code with your phone, paste the key and type your two addresses there.");
            default: return Ui.tr("Scan this code with your phone and paste the key there.");
        }
    }

    String pasteStep() {
        switch (this) {
            case TMDB: return Ui.tr("Paste the API Read Access Token (or the API Key) here:");
            case CALENDAR: return Ui.tr("Paste the link here:");
            default: return Ui.tr("Paste the key here:");
        }
    }

    String link() {
        switch (this) {
            case TMDB: return "https://www.themoviedb.org/settings/api";
            case WATCHMODE: return "https://api.watchmode.com/requestApiKey/";
            case GEMINI: return "https://aistudio.google.com/apikey";
            case CALENDAR: return "https://calendar.google.com/calendar/r/settings";
            default: return "https://developer.tomtom.com/";
        }
    }

    String linkLabel() {
        switch (this) {
            case TMDB: return Ui.tr("Open TMDB’s API page");
            case WATCHMODE: return Ui.tr("Open Watchmode’s API page");
            case GEMINI: return Ui.trf("Open {name}", "name", "Google AI Studio");
            case CALENDAR: return Ui.trf("Open {name}", "name", "Google Calendar");
            default: return Ui.trf("Open {name}", "name", "TomTom");
        }
    }

    /** {name, label}: the page's fields, and what the remote types one after another. */
    String[][] fields() {
        switch (this) {
            case TMDB: return new String[][] {{"key", Ui.tr("API Read Access Token or API Key")}};
            case CALENDAR: return new String[][] {{"key", title()}};
            case COMMUTE: return new String[][] {{"key", Ui.tr("TomTom Key")}, {"from", Ui.tr("Home address")}, {"to", Ui.tr("Work address")}};
            default: return new String[][] {{"key", title()}};
        }
    }

    String checking() {
        switch (this) {
            case TMDB: return Ui.tr("Checking the key with TMDB…");
            case WATCHMODE: return Ui.tr("Checking the key with Watchmode…");
            default: return Ui.tr("Checking…");
        }
    }

    String saved() {
        switch (this) {
            case TMDB: return Ui.tr("Saved. The picks arrive in a moment.");
            case WATCHMODE: return Ui.tr("Saved. The picks’ pages arrive in a moment.");
            case GEMINI: return Ui.tr("Saved. Ask Welly anything.");
            default: return Ui.tr("Saved. It shows beside the clock in a moment.");
        }
    }

    boolean has(Context c) {
        switch (this) {
            case TMDB: return !Prefs.tmdbKey().isEmpty();
            case WATCHMODE: return !Prefs.watchmodeKey().isEmpty();
            case GEMINI: return !Prefs.geminiKey().isEmpty();
            case CALENDAR: return !Secrets.get(c, Secrets.ICAL_URL).isEmpty();
            default: return !Secrets.get(c, Secrets.TOMTOM_KEY).isEmpty() && !Secrets.get(c, Secrets.COMMUTE_FROM).isEmpty()
                    && !Secrets.get(c, Secrets.COMMUTE_TO).isEmpty();
        }
    }

    void remove(Context c) {
        switch (this) {
            case TMDB: Prefs.setTmdbKey(""); break;
            case WATCHMODE: Prefs.setWatchmodeKey(""); break;
            case GEMINI: Prefs.setGeminiKey(""); break;
            case CALENDAR: Secrets.put(c, Secrets.ICAL_URL, ""); break;
            default:
                for (String name : new String[] {Secrets.TOMTOM_KEY, Secrets.COMMUTE_FROM, Secrets.COMMUTE_TO}) Secrets.put(c, name, "");
        }
        HomeData.get(c).secretsChanged();
    }

    /** Off the UI thread: checks what came and keeps it if it works. Null when it's kept, else why not. */
    String save(Context c, Map<String, String> in) {
        String typed = value(in, "key"), key = Recs.cleanKey(typed), why;
        switch (this) {
            case TMDB:
                why = key.isEmpty() ? Ui.tr("That doesn’t look like a TMDB key.") : Recs.checkKey(key);
                if (why == null) Prefs.setTmdbKey(key);
                return why;
            case WATCHMODE:
                why = key.isEmpty() ? Ui.tr("That doesn’t look like a Watchmode key.") : Recs.checkWatchmodeKey(key);
                if (why == null) Prefs.setWatchmodeKey(key);
                return why;
            case GEMINI:
                why = key.isEmpty() ? Ui.tr("That doesn’t look like the right key.") : checkGemini(key);
                if (why == null) Prefs.setGeminiKey(key);
                return why;
            case CALENDAR: {
                String link = calendarLink(typed);
                if (link.isEmpty()) return Ui.tr("That link doesn’t open a calendar.");
                why = HomeData.checkCalendar(link);
                if (why == null && !Secrets.put(c, Secrets.ICAL_URL, link)) why = Ui.tr("That didn’t work.");
                break;
            }
            default: {
                String from = value(in, "from"), to = value(in, "to");
                if (!key.matches("[A-Za-z0-9]{16,64}")) return Ui.tr("That doesn’t look like the right key.");
                if (from.length() < 4 || to.length() < 4) return Ui.tr("Type both addresses: street and city.");
                why = HomeData.checkCommute(key, from, to);
                if (why == null && !(Secrets.put(c, Secrets.TOMTOM_KEY, key) && Secrets.put(c, Secrets.COMMUTE_FROM, from) && Secrets.put(c, Secrets.COMMUTE_TO, to))) {
                    why = Ui.tr("That didn’t work.");
                }
            }
        }
        if (why == null) HomeData.get(c).secretsChanged();
        return why;
    }

    /** One line, trimmed. */
    static String value(Map<String, String> in, String name) {
        String v = in.get(name);
        v = v == null ? "" : v.replaceAll("[\\p{Cntrl}\\s]+", " ").trim();
        return v.length() > 2000 ? "" : v;
    }

    /** The address a calendar is read from, or "" for anything that isn't one (only https leaves the TV). */
    static String calendarLink(String typed) {
        String link = typed.startsWith("webcal://") ? "https://" + typed.substring(9) : typed;
        return link.matches("https://[A-Za-z0-9.-]+(:\\d+)?/[\\x21-\\x7E]+") ? link : "";
    }

    /** Lists the models, which needs no quota: null if Google takes the key. The key goes in a header, not the address. */
    private static String checkGemini(String key) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL("https://generativelanguage.googleapis.com/v1beta/models?pageSize=1").openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setRequestProperty("x-goog-api-key", key);
            int code = c.getResponseCode();
            if (code == 200) return null;
            return code == 400 || code == 401 || code == 403 ? Ui.trf("{name} refused this key.", "name", "Google") : Ui.trf("Couldn’t reach {name}: {error}", "name", "Google", "error", "HTTP " + code);
        } catch (IOException | RuntimeException e) {
            return Ui.trf("Couldn’t reach {name}: {error}", "name", "Google", "error", Ui.why(e));
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
