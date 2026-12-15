package dev.mahit.tv;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Welly's brain: who may think online, what leaves the TV, what each profile is offered, and how calls reach the rules. */
public class WellyBrainTest {
    private static int checks;

    private static void ok(boolean v, String m) {
        checks++;
        if (!v) throw new AssertionError(m);
    }

    public static void main(String[] args) throws Exception {
        // Gemini is for adults: no choice, not even one saved before the profile became Kids, sends a child or a guest there.
        for (String chosen : new String[] {"", "online", "mac", "tv", "junk"}) {
            for (String role : new String[] {"kids", "guest", "someone new"}) {
                for (boolean mac : new boolean[] {true, false}) {
                    ok(!"online".equals(WellyBrain.where(chosen, role, mac)), role + " went online with " + chosen);
                }
            }
        }
        ok(WellyBrain.where("", "manager", false).equals("online") && WellyBrain.where("", "standard", true).equals("online"), "adults start online");
        ok(WellyBrain.where("", "kids", true).equals("mac") && WellyBrain.where("", "guest", false).equals("tv"), "kids and guest start at home");
        ok(WellyBrain.where("tv", "manager", true).equals("tv") && WellyBrain.where("mac", "standard", true).equals("mac"), "the choice wins");
        ok(WellyBrain.where("mac", "standard", false).equals("tv"), "a Mac that's gone never becomes the internet");

        // The whole request: no name of anyone in the house, no address.
        WellyVeil veil = new WellyVeil("Ada", Arrays.asList("Ada", "Bruno", "Cleo"));
        List<String[]> turns = Arrays.asList(new String[] {"user", "is Bruno's show done?"}, new String[] {"assistant", "Not yet, Ada."});
        String sent = WellyBrain.request("You're talking to Ada. Watching with Cleo.", turns, "tell Cleo the TV is at 192.168.1.20", veil).toString();
        for (String secret : new String[] {"Ada", "Bruno", "Cleo", "192.168.1.20"}) ok(!sent.contains(secret), secret + " left the TV: " + sent);
        ok(new JSONArray(sent).length() == 4, "system, two turns, the question");

        // The rules read every setting in a change of several.
        Map<String, String> flat = WellyTools.flat(new JSONObject("{\"changes\":{\"appearance.theme\":\"dark\",\"system.home_screen\":\"original\"},\"on\":true}"));
        ok(flat.get("changes").contains("appearance.theme=dark\n") && flat.get("changes").contains("system.home_screen=original\n"), "changes: " + flat);
        ok(flat.get("on").equals("true"), "a boolean as text");
        ok(WellyRules.allow("manager", "change_setting", flat).allow == WellyRules.NO, "one forbidden setting stops the whole change");

        // What "know" offers is what the rules allow.
        ok(WellyKnow.topics("manager").contains("screen_time") && WellyKnow.topics("manager").contains("calendar"), "the manager's topics");
        for (String role : new String[] {"standard", "kids", "guest"}) {
            for (String t : new String[] {"screen_time", "calendar (", "commute", "health"}) ok(!WellyKnow.topics(role).contains(t), role + " is offered " + t);
        }
        ok(!WellyKnow.topics("guest").contains("my_shows") && WellyKnow.topics("guest").contains("weather"), "a guest's topics");
        ok(WellyRules.allow("standard", "know", Collections.singletonMap("topic", "calendar")).allow == WellyRules.NO, "and asking anyway is refused");
        ok(WellyRules.cannot("kids").containsKey("lights") && !WellyRules.cannot("manager").containsKey("lights"), "what a child can't do");

        // Gemini refuses a whole request that names a tool twice.
        java.util.Set<String> names = new java.util.HashSet<>(Arrays.asList("know", "open_screen", "undo"));
        for (String t : WellyRules.SHARED) ok(names.add(t), t + " twice");
        JSONArray own = WellyTools.schema();
        for (int i = 0; i < own.length(); i++) {
            String n = own.getJSONObject(i).getJSONObject("function").getString("name");
            ok(names.add(n), n + " twice");
        }
        System.out.println("WellyBrainTest: " + checks + " checks passed");
    }
}
