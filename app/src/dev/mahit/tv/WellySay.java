package dev.mahit.tv;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Welly's own words for what a tool did, in the TV's language: what it says when no AI words the answer (the brain set to
 * On This TV, or none answering), what "what did you change?" lists, and every refusal and "Are you sure?".
 */
final class WellySay {
    private WellySay() {}

    /** What a step did or found, in one short sentence. */
    static String did(String tool, JSONObject a, WellyTools.Result r) {
        JSONObject o;
        try {
            o = new JSONObject(r.json);
        } catch (Exception e) {
            o = new JSONObject();
        }
        if (tool.equals("notice")) return "";   // never said
        if (r.failed) {
            boolean named = tool.equals("launch_app") || tool.equals("close_app") || tool.equals("input");
            if (named && o.optString("error").startsWith("no ")) return Ui.trf("I can’t find {name} on this TV.", "name", a.optString("name"));
            return Ui.tr("That didn’t work.");
        }
        switch (tool) {
            case "launch_app":
            case "open_title": return Ui.trf("Opening {name}.", "name", o.optString("opened"));
            case "input": return Ui.trf("Opening {name}.", "name", o.optString("switched_to"));
            case "youtube": return Ui.trf("Opening {name}.", "name", "YouTube");
            case "settings": return Ui.trf("Opening {name}.", "name", Ui.tr("TV Settings"));
            case "close_app": return Ui.trf("Closed {name}.", "name", o.optString("closed"));
            case "volume": return o.optBoolean("muted") ? Ui.tr("Muted") : Ui.trf("Volume, {n}%", "n", o.optInt("volume"));
            case "brightness": return Ui.trf("Brightness, {n}%", "n", o.optInt("brightness"));
            case "sleep_timer": {
                int m = o.optInt("sleep_timer_minutes");
                return m > 0 ? Ui.trf("The TV turns off in {n} min.", "n", m) : Ui.tr("The sleep timer is off.");
            }
            case "lights": return a.optBoolean("on", true) ? Ui.tr("Lights on.") : Ui.tr("Lights off.");
            case "scene": return Ui.tr("The lights are set.");
            case "do_not_disturb": return o.optBoolean("do_not_disturb") ? Ui.tr("Do Not Disturb is on.") : Ui.tr("Do Not Disturb is off.");
            case "reminder": {
                if (o.has("set")) return Ui.trf("I’ll remind you: {text}.", "text", o.optString("set"));
                if (o.has("cancelled")) return Ui.tr("Reminder cancelled.");
                String all = join(o.optJSONArray("reminders"), "text");
                return all.isEmpty() ? Ui.tr("Nothing yet.") : all;
            }
            case "tv_sounds": return "off".equals(a.optString("sound")) ? Ui.tr("The sound is off.")
                    : Ui.trf("Playing {name}.", "name", Soundscape.name(a.optString("sound")));
            case "whats_playing": return o.optString("title").isEmpty() ? Ui.tr("Nothing is playing.")
                    : o.optString("title") + (o.optString("app").isEmpty() ? "" : " · " + o.optString("app"));
            case "weather": return o.optString("now") + " · " + o.optString("sky") + " · " + o.optString("high") + " / " + o.optString("low");
            case "search_titles": {
                JSONArray all = o.optJSONArray("results");
                JSONObject first = all == null ? null : all.optJSONObject(0);
                if (first != null && !a.optString("query").isEmpty() && first.optBoolean("watched_already")) return Ui.trf("You’ve seen {title}.", "title", first.optString("title"));
                return found(all);
            }
            case "title_info": {
                if (o.has("playing_trailer_of")) return Ui.trf("Playing the trailer for {title}.", "title", o.optString("playing_trailer_of"));
                if (!o.has("show")) return Ui.tr("Here’s what I found.");
                JSONObject next = o.optJSONObject("next_episode");
                return next == null || next.optString("date").isEmpty() ? Ui.tr("No next episode is announced yet.")
                        : Ui.trf("The next episode is out {date}.", "date", day(next.optString("date")));
            }
            case "scores": {
                if (a.optBoolean("next")) {
                    JSONObject n = o.optJSONObject("next_game");
                    return n == null ? Ui.tr("I found nothing.") : o.optString("team") + " – " + n.optString("against") + " · " + when(WellyLine.time(n.optString("date")));
                }
                JSONObject g = o.optJSONObject("last_game");
                if (g != null && g.has("their_score")) {
                    String score = g.optString("their_score") + "–" + g.optString("other_score");
                    String team = o.optString("team");
                    return !g.has("won") ? Ui.trf("{team} drew {score}.", "team", team, "score", score)
                            : g.optBoolean("won") ? Ui.trf("{team} won {score}.", "team", team, "score", score)
                            : Ui.trf("{team} lost {score}.", "team", team, "score", score);
                }
                return Ui.tr("Here’s what I found.");
            }
            case "whats_on":
            case "family_pick":
            case "cast_crossref": return Ui.tr("Here’s what I found.");
            case "insight": {
                String cast = join(o.optJSONArray("cast"), "name");
                return cast.isEmpty() ? Ui.tr("Here’s what I found.") : cast + ".";
            }
            case "catch_up":
            case "recap": {   // no AI to sum it up: the last episode before theirs, as TMDB tells it
                JSONArray eps = o.optJSONArray("episodes");
                JSONObject last = eps == null || eps.length() == 0 ? null : eps.optJSONObject(eps.length() - 1);
                return last == null || last.optString("summary").isEmpty() ? Ui.tr("Here’s what I found.") : last.optString("summary");
            }
            case "my_list":
                if (o.has("added")) return Ui.trf("Added {title} to My List.", "title", o.optString("added"));
                if (o.has("removed")) return Ui.trf("Took {title} off My List.", "title", o.optString("removed"));
                return found(o.optJSONArray("my_list"));
            default: return Ui.tr("Done.");
        }
    }

    /** "2027-01-14" as the TV's language writes a day. */
    private static String day(String iso) {
        try {
            java.util.Date d = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).parse(iso);
            return java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG, Ui.locale()).format(d);
        } catch (Exception e) {
            return iso;
        }
    }

    /** A game's day and time where the TV is. */
    private static String when(long at) {
        return java.text.DateFormat.getDateInstance(java.text.DateFormat.FULL, Ui.locale()).format(new java.util.Date(at)) + ", " + Ui.time(at);
    }

    private static String found(JSONArray all) {
        return all == null || all.length() == 0 ? Ui.tr("I found nothing.") : Ui.tr("Here’s what I found.");
    }

    private static String join(JSONArray all, String key) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; all != null && i < all.length() && i < 5; i++) {
            JSONObject o = all.optJSONObject(i);
            if (o != null && !o.optString(key).isEmpty()) s.append(s.length() == 0 ? "" : ", ").append(o.optString(key));
        }
        return s.toString();
    }

    /** "Are you sure?" for a step that asks first. */
    static String sure(String tool, JSONObject a) {
        return tool.equals("screen_off") ? Ui.tr("Turn the TV off now?") : Ui.trf("Close {name}?", "name", a.optString("name"));
    }

    /** One kind line for a no (WellyRules' reasons). */
    static String no(String why) {
        switch (why) {
            case WellyRules.MANAGER: return Ui.tr("That’s for the whole TV, so it’s up to the manager.");
            case WellyRules.KIDS: return Ui.tr("That one needs a grown-up.");
            case WellyRules.GUEST: return Ui.tr("I can’t do that in Guest Mode.");
            case WellyRules.NEVER: return Ui.tr("Only you can do that, with the remote, in Settings.");
            default: return Ui.tr("I can’t do that.");
        }
    }

    /** The same for a brain to put in its own words. */
    static String why(String why) {
        switch (why) {
            case WellyRules.MANAGER: return "that's for the whole TV, so only the manager's profile may; say so in one friendly line and offer what they can do instead (their own wallpaper, theme, clock colour, Dock)";
            case WellyRules.KIDS: return "this is a Kids profile and that needs a grown-up; say so kindly and offer something they can do";
            case WellyRules.GUEST: return "not in Guest Mode; say so in one friendly line and offer something else";
            case WellyRules.NEVER: return "nobody can do that by asking: only with the remote, in Settings on the TV (passcodes, keys, resets, going back to the original home screen)";
            default: return "you can't do that on this TV";
        }
    }
}
