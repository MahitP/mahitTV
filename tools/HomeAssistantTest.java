package dev.mahit.tv;

import java.util.List;

/** Home Assistant (Control Center's cards, Welly's home tool, the doorbell): what's offered, names, the AC's steps. */
public final class HomeAssistantTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        List<HomeAssistant.Control> c = HomeAssistant.parse("light.living_room, climate.bedroom_ac, Switch.Fan, light.living_room, scene.movie");
        check(c.size() == 4, "parse: lower-cased, a repeat left out");
        check(c.get(1).domain.equals("climate") && c.get(2).entity.equals("switch.fan"), "parse: the AC is offered");
        check(HomeAssistant.parse("light.a,light.b,light.c,light.d,light.e,light.f,light.g,light.h").size() == HomeAssistant.MAX, "parse: 8 fit");
        check(!HomeAssistant.DOMAINS.contains("lock") && !HomeAssistant.DOMAINS.contains("alarm_control_panel")
                && !HomeAssistant.DOMAINS.contains("camera"), "locks, alarms and cameras are never cards");

        HomeAssistant.Control ac = c.get(1);
        ac.name = "Bedroom AC";
        c.get(0).name = "Living Room Lamp";
        check(HomeAssistant.find("the AC", c) == ac && HomeAssistant.find("bedroom ac", c) == ac, "find: a part of the name");
        check(HomeAssistant.find("living room lamp", c) == c.get(0) && HomeAssistant.find("movie", c) == c.get(3), "find: name or id");
        c.get(2).name = "Backyard Fan";
        check(HomeAssistant.find("ac", c.subList(2, 3)) == null, "find: whole words only");
        check(HomeAssistant.find("bedroom_ac", c) == ac && HomeAssistant.find("climate.bedroom ac", c) == ac, "find: the entity id");
        check(HomeAssistant.find("garage", c) == null && HomeAssistant.find(" ", c) == null, "find: nothing");

        ac.state = "cool";
        check(ac.on() && HomeAssistant.service(ac).equals("climate/turn_off"), "the AC on: OK turns it off");
        ac.state = "off";
        check(!ac.on() && HomeAssistant.service(ac).equals("climate/turn_on"), "the AC off: OK turns it on");
        check(HomeAssistant.service("light").equals("homeassistant/toggle"), "a light toggles");

        check(HomeAssistant.nextTemperature("warmer", 22, 25, 0) == 23, "warmer: one up from what's set");
        check(HomeAssistant.nextTemperature("cooler", Double.NaN, 25, 2) == 23, "cooler by 2, from the room when nothing is set");
        check(HomeAssistant.nextTemperature("temperature", 22, 25, 19.5) == 19.5, "a temperature as said");
        check(Double.isNaN(HomeAssistant.nextTemperature("warmer", Double.NaN, Double.NaN, 0)), "nothing to go by");
        check(HomeAssistant.degrees(22).equals("22°") && HomeAssistant.degrees(21.46).equals("21.5°"), "degrees");

        check(HomeAssistant.camera("camera.front_door") && !HomeAssistant.camera("camera.front_door/../../api")
                && !HomeAssistant.camera("lock.front") && !HomeAssistant.camera(null), "only camera.<id> snapshots");
        String[] ring = Doorbell.parse("{\"camera\":\"camera.front_door\",\"message\":\"Pizza\\nhere\"}");
        check(ring != null && ring[0].equals("camera.front_door") && ring[1].equals("Pizza here"), "doorbell: camera and one line");
        check(Doorbell.parse("") != null && Doorbell.parse("")[0].isEmpty(), "doorbell: nothing named, the bell alone");
        check(Doorbell.parse("{\"camera\":\"http://evil\"}") == null && Doorbell.parse("ding") == null, "doorbell: refused");
        System.out.println("HomeAssistantTest: " + checks + " checks passed");
    }
}
