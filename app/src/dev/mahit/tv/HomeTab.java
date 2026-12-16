package dev.mahit.tv;

import android.content.Context;
import android.view.View;

/**
 * The Home tab's content: AccessoryGrid, or the floor plan (HouseView) in a build that packs its own house. HomeView
 * hands it the remote; it draws itself.
 */
abstract class HomeTab extends View {
    HomeTab(Context c) {
        super(c);
    }

    static HomeTab make(Context c) {
        return SmartHome.plan(c) ? new HouseView(c) : new AccessoryGrid(c);
    }

    /** The tab is coming up. On LEGACY the view stays visible while hidden, so onVisibilityChanged doesn't say so. */
    abstract void tabShown();

    /** Whether this has the focus (the tab bar has it otherwise). */
    abstract void setFocused(boolean f);

    /** The D-pad. False: nothing that way, so ↑ goes to the tab bar. */
    abstract boolean move(int dx, int dy);

    /** Whether the last move() hit a dead end (it bumped and knocked: no move click). */
    abstract boolean bumped();

    /** OK. */
    abstract void toggle();

    /** Reads the lights' states. */
    abstract void refresh();

    /** Whether holding OK does something here. */
    boolean holdable() {
        return false;
    }

    void hold() {}

    void setSun(long now, long sunrise, long sunset) {}
}
