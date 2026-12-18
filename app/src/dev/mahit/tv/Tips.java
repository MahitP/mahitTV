package dev.mahit.tv;

/**
 * Tips: what looking at the screen doesn't show. Settings › System › Tips lists them (the focused one's words under the
 * emblem), and Welly answers "how do I…" from the same list (WellyBrain). Keep each one true to what the code does.
 */
final class Tips {
    private Tips() {}

    /** {title, how}, translated. */
    static String[][] all() {
        return new String[][] {
            {Ui.tr("tip|Hold OK on an App"), Ui.tr("Hold OK on any app for its menu: Edit Home Screen, Require Passcode, App Info or Remove App.")},
            {Ui.tr("tip|Make a Folder"), Ui.tr("In Edit Home Screen, rest an app on another to make a folder. Play/Pause, or holding OK, opens the move menu.")},
            {Ui.tr("tip|Undo"), Ui.tr("Moved an app or made a folder by mistake? Press OK right away to undo it.")},
            {Ui.tr("tip|Search"), Ui.tr("At the bottom of All Apps, hold ↓ to search apps, settings, movies and shows, or to ask Welly.")},
            {Ui.tr("tip|Peek-A-Boo Welly"), Ui.tr("Press the Mic on the TV or Home tab: Welly peeks up from the bottom, listens and answers there.")},
            {Ui.tr("tip|Control Center"), Ui.tr("Go up to the round button beside your name for Wi-Fi, sound, Do Not Disturb, the sleep timer and more.")},
            {Ui.tr("tip|Switch Profiles"), Ui.tr("Select your name at the top right to switch to another profile.")},
            {Ui.tr("tip|Next Screensaver Look"), Ui.tr("While the screensaver shows, press ↑ for the next look.")},
            {Ui.tr("tip|Live Activities"), Ui.tr("The dot beside the tabs shows what’s playing, timers and more. From the Welly tab, press → to open it.")},
            {Ui.tr("tip|Phone Remote"), Ui.tr("Turn on Phone Remote in Settings › System › Remote & Power to type and swipe from your phone.")},
        };
    }

    /** For Welly's prompt: how to do things on this TV, from the same list. */
    static String prompt() {
        StringBuilder s = new StringBuilder("How to do things on WellyTV, for \"how do I…\" questions (say only what's here):\n");
        for (String[] t : all()) s.append("- ").append(t[0]).append(": ").append(t[1]).append('\n');
        return s.toString();
    }
}
