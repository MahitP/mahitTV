package dev.mahit.tv;

import java.util.Calendar;

/**
 * Settings › Appearance › Holiday Look (after couch-tv's Christmas look, kept within docs/notes/TODO.md §0): a warm glow over the TV
 * tab's art, the screensaver's date with a holiday line ("18 days until Christmas"), and gentle snow on the screensaver
 * only. Nothing on the Home tab's house, no garland, no extra buttons. Off by default; Auto is 1 December to 6 January.
 */
final class Holiday {
    private Holiday() {}

    static final String OFF = "off", AUTO = "auto", ON = "on";
    static final int COUNTDOWN = 0, CHRISTMAS = 1, NEW_YEAR = 2, HOLIDAYS = 3;

    /** Whether the look shows on `month` (1–12) `day`. */
    static boolean active(String mode, int month, int day) {
        if (ON.equals(mode)) return true;
        return AUTO.equals(mode) && (month == 12 || month == 1 && day <= 6);
    }

    /** Today, by the TV's clock and Prefs.holiday(). */
    static boolean now() {
        Calendar c = Calendar.getInstance();
        return active(Prefs.holiday(), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    /** Which line today gets: the countdown 1–23 December, Christmas 24–25, New Year 31 Dec – 1 Jan, else Happy Holidays. */
    static int kind(int month, int day) {
        if (month == 12 && day <= 23) return COUNTDOWN;
        if (month == 12 && (day == 24 || day == 25)) return CHRISTMAS;
        if (month == 12 && day == 31 || month == 1 && day == 1) return NEW_YEAR;
        return HOLIDAYS;
    }

    /** The holiday line for today, in the TV's language. */
    static String line() {
        Calendar c = Calendar.getInstance();
        int month = c.get(Calendar.MONTH) + 1, day = c.get(Calendar.DAY_OF_MONTH);
        switch (kind(month, day)) {
            case COUNTDOWN: return Ui.plural("plural|one:{n} day until Christmas|other:{n} days until Christmas", 25 - day);
            case CHRISTMAS: return Ui.tr("Merry Christmas");
            case NEW_YEAR: return Ui.tr("Happy New Year");
            default: return Ui.tr("Happy Holidays");
        }
    }

    static String name(String mode) {
        return ON.equals(mode) ? Ui.tr("Always") : AUTO.equals(mode) ? Ui.tr("During the Holidays") : Ui.tr("state|Off");
    }
}
