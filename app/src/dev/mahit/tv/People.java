package dev.mahit.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Who uses the TV, as Settings > Profiles > People changes it: a list of {id, name, role}, kept as JSON in the TV's
 * settings (ProfileManager). Always at least one manager. Pure, so tools/PeopleTest.java checks it.
 */
final class People {
    private People() {}

    static final int MAX = 8, MAX_NAME = 20;

    /** The saved list, or null when there's none (or it can't be read): then the build's profiles count. */
    static List<String[]> read(String json) {
        if (json == null || json.isEmpty()) return null;
        List<String[]> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length() && i < MAX; i++) {
                JSONObject o = a.getJSONObject(i);
                String id = o.getString("id"), name = name(o.getString("name"));
                if (id.matches("[A-Za-z0-9_-]{1,40}") && !name.isEmpty() && at(out, id) < 0) out.add(new String[] {id, name, role(o.optString("role"))});
            }
        } catch (JSONException e) {
            return null;
        }
        return managers(out) > 0 ? out : null;
    }

    static String write(List<String[]> people) {
        JSONArray a = new JSONArray();
        try {
            for (String[] p : people) a.put(new JSONObject().put("id", p[0]).put("name", p[1]).put("role", p[2]));
        } catch (JSONException e) {
            return "";
        }
        return a.toString();
    }

    /** A typed name as it's kept: one line, no control characters, MAX_NAME at most; "" when nothing is left. */
    static String name(String typed) {
        String s = typed == null ? "" : typed.replaceAll("[\\p{Cntrl}\\s]+", " ").trim();
        return s.length() <= MAX_NAME ? s : s.substring(0, s.offsetByCodePoints(0, s.codePointCount(0, MAX_NAME))).trim();
    }

    static String role(String r) {
        return ProfileManager.MANAGER.equals(r) || ProfileManager.GUEST.equals(r) || ProfileManager.KIDS.equals(r) ? r : ProfileManager.STANDARD;
    }

    /** False: the list is full, the name is empty, or there's a Guest already. */
    static boolean add(List<String[]> people, String id, String typed, String role) {
        String n = name(typed);
        if (people.size() >= MAX || n.isEmpty() || at(people, id) >= 0) return false;
        if (ProfileManager.GUEST.equals(role)) {
            for (String[] p : people) if (p[2].equals(role)) return false;
        }
        people.add(new String[] {id, n, role(role)});
        return true;
    }

    static boolean rename(List<String[]> people, String id, String typed) {
        int i = at(people, id);
        String n = name(typed);
        if (i < 0 || n.isEmpty()) return false;
        people.get(i)[1] = n;
        return true;
    }

    /** False for the last manager (someone has to be able to change things) and for Guest. */
    static boolean setRole(List<String[]> people, String id, String role) {
        int i = at(people, id);
        if (i < 0 || people.get(i)[2].equals(ProfileManager.GUEST) || ProfileManager.GUEST.equals(role)) return false;
        if (last(people, i) && !ProfileManager.MANAGER.equals(role)) return false;
        people.get(i)[2] = role(role);
        return true;
    }

    static boolean remove(List<String[]> people, String id) {
        int i = at(people, id);
        if (i < 0 || last(people, i)) return false;
        people.remove(i);
        return true;
    }

    private static boolean last(List<String[]> people, int i) {
        return people.get(i)[2].equals(ProfileManager.MANAGER) && managers(people) == 1;
    }

    private static int managers(List<String[]> people) {
        int n = 0;
        for (String[] p : people) if (p[2].equals(ProfileManager.MANAGER)) n++;
        return n;
    }

    private static int at(List<String[]> people, String id) {
        for (int i = 0; i < people.size(); i++) if (people.get(i)[0].equals(id)) return i;
        return -1;
    }
}
