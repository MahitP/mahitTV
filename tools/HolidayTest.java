package dev.mahit.tv;

/** Holiday Look: when Auto shows it, and which line each day gets. */
public final class HolidayTest {
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        check(!Holiday.active("off", 12, 25), "off stays off at Christmas");
        check(Holiday.active("on", 7, 4), "on shows in July");
        check(Holiday.active("auto", 12, 1) && Holiday.active("auto", 12, 31), "auto: all December");
        check(Holiday.active("auto", 1, 1) && Holiday.active("auto", 1, 6), "auto: to 6 January");
        check(!Holiday.active("auto", 1, 7) && !Holiday.active("auto", 11, 30), "auto: not before or after");
        check(!Holiday.active("nonsense", 12, 25), "unknown: off");
        check(Holiday.kind(12, 1) == Holiday.COUNTDOWN && Holiday.kind(12, 23) == Holiday.COUNTDOWN, "countdown 1-23 Dec");
        check(Holiday.kind(12, 24) == Holiday.CHRISTMAS && Holiday.kind(12, 25) == Holiday.CHRISTMAS, "Christmas 24-25");
        check(Holiday.kind(12, 31) == Holiday.NEW_YEAR && Holiday.kind(1, 1) == Holiday.NEW_YEAR, "New Year");
        check(Holiday.kind(12, 27) == Holiday.HOLIDAYS && Holiday.kind(1, 5) == Holiday.HOLIDAYS, "Happy Holidays between");
        System.out.println("HolidayTest: " + checks + " checks passed");
    }
}
