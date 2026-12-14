package dev.mahit.tv;

import android.app.Activity;

/**
 * What's New: one card after an update that brings something to see. Raise EDITION and rewrite lines() when a release
 * adds something worth telling; a new install records the edition without showing it (the setup shows the TV instead).
 */
final class WhatsNew {
    private WhatsNew() {}

    static final int EDITION = 1;

    static String lines() {
        return Ui.tr("Search in All Apps, Undo right after a move, About This TV and Tips in Settings › System, and a note when the remote’s battery runs low.")
                + "\n" + Ui.tr("Notifications in Control Center, My List with Welly, and On This Day for Immich photos.");
    }

    /** Shows the card once per edition, after the setup; true when it showed. */
    static boolean showIfNew(Activity a, boolean dark) {
        if (!Prefs.setupDone()) {
            Prefs.setWhatsNewSeen(EDITION);
            return false;
        }
        if (Prefs.whatsNewSeen() >= EDITION) return false;
        Prefs.setWhatsNewSeen(EDITION);
        Sheet.tell(a, dark, Ui.tr("What’s New"), lines());
        return true;
    }
}
