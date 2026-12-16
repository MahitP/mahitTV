package dev.mahit.tv;

import java.util.HashMap;
import java.util.Map;

/** What a phone sends to Settings' code (KeyKind): one line each, and only an https calendar link. Run by tools/check.sh. */
public final class KeyKindTest {
    private static int checks;

    private static void ok(boolean right, String what) {
        checks++;
        if (!right) throw new AssertionError(what);
    }

    public static void main(String[] a) {
        ok(KeyKind.calendarLink("https://calendar.google.com/calendar/ical/x%40y/private-1/basic.ics").startsWith("https://calendar"), "a Google link");
        ok(KeyKind.calendarLink("webcal://p01-caldav.icloud.com/published/2/abc").equals("https://p01-caldav.icloud.com/published/2/abc"), "an iCloud one");
        ok(KeyKind.calendarLink("http://example.com/a.ics").isEmpty(), "never plain http");
        ok(KeyKind.calendarLink("https://example.com/a b").isEmpty() && KeyKind.calendarLink("file:///etc/hosts").isEmpty(), "nothing else");
        Map<String, String> in = new HashMap<>();
        in.put("from", "  1 Main St\r\n Springfield ");
        ok(KeyKind.value(in, "from").equals("1 Main St Springfield"), "an address is one line");
        ok(KeyKind.value(in, "to").isEmpty(), "a missing field is empty");
        in.put("to", new String(new char[3000]).replace('\0', 'x'));
        ok(KeyKind.value(in, "to").isEmpty(), "nothing huge");
        for (KeyKind k : KeyKind.values()) {
            ok(k.link().startsWith("https://"), k + ": its page");
            ok(RowAccess.mayOpen(k.access, true, false) && !RowAccess.mayOpen(k.access, false, false), k + ": the manager's");
        }
        System.out.println("KeyKindTest: " + checks + " checks passed");
    }
}
