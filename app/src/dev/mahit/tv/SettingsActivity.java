package dev.mahit.tv;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Choreographer;
import android.view.KeyEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeProvider;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.net.URL;
import java.io.InputStream;

/**
 * Welly Settings (the app's icon, "All Apps", or the gear on the home screen), as tvOS draws its Settings: two panes
 * over the Frosted Horizon. On the left the section's emblem (a glass squircle with its symbol), its title and one line
 * on what it holds, then the seven sections of docs/notes/MAHITTV-PROFILES-SPEC.md §6 as capsules; on the right the section's
 * rows in grouped inset containers, with switches for what turns on and off and a list with a check for what picks one
 * of a few. ← → move between the panes, Back goes back a level. "Home Screen" (System & Original TV) opens the
 * Welly / Original choice (with a check on the current one); the switch runs in the main process (HomeMode) and this
 * screen only asks for it and follows the state file. Original, and both resets, ask for the manager's PIN first.
 */
public class SettingsActivity extends Activity {
    private SettingsView view;
    private DreamView preview;   // "Screensaver": the screensaver right here, without changing the system setting
    private boolean previewOnly;   // opened only for the preview (Control Center): closing it closes Settings
    private boolean backToHome;   // opened from the app's icon in Original mode (onBackPressed)

    /** Opens straight on the Sleep Timer (the home screen's Control Center). */
    static final String EXTRA_SLEEP = "sleep";
    /** Claude's tv_show_setting: open on this row (a Catalog key), its page pushed as the remote would. */
    static final String EXTRA_SETTING = "dev.mahit.tv.SETTING";

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (openFireHome(getIntent())) return;
        Watchdog.install(this);
        Ui.init(this);
        Spring.instant = Spring.reduced(this);   // Reduce Motion, even when opened before the home screen
        SleepTimer.listen(this);   // :home may start here, from the launcher icon
        SleepTimer.check(this);
        view = new SettingsView(this);
        setContentView(Rtl.mirror(view));
        noteIcon(getIntent());
    }

    private void noteIcon(Intent intent) {
        org.json.JSONObject s = HomeMode.state(this);
        boolean free = HomeMode.FREE.equals(s.optString("mode")) && !s.optBoolean("homeReverted");
        backToHome = fromIcon(intent) && !free && !HomeMode.phone(this);
    }

    private static boolean fromIcon(Intent intent) {
        return intent != null && (intent.hasCategory(Intent.CATEGORY_LEANBACK_LAUNCHER) || intent.hasCategory(Intent.CATEGORY_LAUNCHER));
    }

    /**
     * In Original mode the icon opens only these settings and Home goes to the stock screen, so Back is the way into
     * Welly's home screen. Not for a visit that began in Welly mode: a switch to Original there asks for the stock one.
     */
    @Override public void onBackPressed() {
        if (backToHome) {
            startActivity(new Intent(this, HomeActivity.class));
            finish();
            return;
        }
        if (view != null && view.slideOut()) return;   // the Floating Sidebar slides away first, then finishes
        super.onBackPressed();
    }

    /** Leaving: the sidebar has already slid away in its view; full screen recedes as an app's window does (audit 5.2). */
    @Override public void finish() {
        super.finish();
        overridePendingTransition(0, this instanceof SettingsSidebar ? 0 : R.anim.settings_close);
    }

    /**
     * Fire TV: Amazon keeps the Home button, so the app's icon opens the home screen (FireHomeActivity) directly;
     * the gear on the home screen opens these settings (no launcher category).
     */
    private boolean openFireHome(Intent intent) {
        if (!HomeMode.AMAZON || !fromIcon(intent) || intent.getBooleanExtra("screensaver", false)) return false;
        startActivity(new Intent(this, FireHomeActivity.class));
        finish();
        return true;
    }

    @Override protected void onResume() {
        super.onResume();
        if (view == null) return;
        view.resume();
        if (getIntent().getBooleanExtra(EXTRA_SLEEP, false)) {
            getIntent().removeExtra(EXTRA_SLEEP);
            view.openSleepTimer();
        }
        String key = getIntent().getStringExtra(EXTRA_SETTING);
        if (key != null) {
            getIntent().removeExtra(EXTRA_SETTING);
            view.showSetting(key);
        }
        // From ADB: am start -n dev.mahit.tv/.SettingsActivity --ez screensaver true (straight to the preview).
        if (preview == null && getIntent().getBooleanExtra("screensaver", false)) {
            getIntent().removeExtra("screensaver");
            previewOnly = true;   // Control Center's Screensaver card: closing it goes back home, not to Settings
            view.pause();
            showPreview();
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (openFireHome(intent)) return;
        setIntent(intent);
        noteIcon(intent);
    }

    @Override protected void onPause() {
        AccessorySheet.close();
        closePreview();     // before pausing the view: closing the preview resumes it (view.resume)
        if (view != null) view.pause();
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (view != null) view.destroy();
        super.onDestroy();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        event = Rtl.key(event);
        if (preview != null) {
            // Like the real screensaver: over Aerials and Nature Clock ← → ↓ go to another place or show its name, and ↑
            // goes to the next look (DreamView.key); other arrows, OK or Back close it (other keys go on to the system);
            // with Watch from the screensaver on, OK opens the title first.
            int code = event.getKeyCode();
            boolean place = code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_DPAD_DOWN
                    || code == KeyEvent.KEYCODE_DPAD_UP;
            if (place && event.getAction() == KeyEvent.ACTION_DOWN && preview.key(code)) {
                previewUsed = code;
                return true;
            }
            if (place && event.getAction() == KeyEvent.ACTION_UP && previewUsed == code) return true;
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_UP:
                case KeyEvent.KEYCODE_DPAD_DOWN:
                case KeyEvent.KEYCODE_DPAD_LEFT:
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_BACK:
                    if (event.getAction() == KeyEvent.ACTION_UP) {
                        boolean ok = event.getKeyCode() == KeyEvent.KEYCODE_DPAD_CENTER || event.getKeyCode() == KeyEvent.KEYCODE_ENTER;
                        if (ok && Prefs.saverWatch()) preview.watch();
                        closePreview();
                    }
                    return true;
                default:
                    return super.dispatchKeyEvent(event);
            }
        }
        if (view.onKey(event)) return true;
        return super.dispatchKeyEvent(event);
    }

    /** Settings Style changed: Settings opens again in it (the sidebar over the home screen, or full screen). */
    void restyle() {
        Intent next = new Intent(this, "sidebar".equals(Prefs.settingsStyle()) ? SettingsSidebar.class : SettingsActivity.class);
        startActivity(next.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
        overridePendingTransition(0, 0);
    }

    private int previewUsed;   // the arrow the preview took (its release mustn't close it)

    void showPreview() {
        previewUsed = 0;
        preview = new DreamView(this);
        setContentView(Rtl.mirror(preview));
        preview.start();
    }

    private void closePreview() {
        if (preview == null) return;
        preview.stop();
        preview = null;
        if (previewOnly) {
            previewOnly = false;
            finish();
            return;
        }
        setContentView(Rtl.mirror(view));
        view.resume();
    }

    static final class SettingsView extends View implements Choreographer.FrameCallback {
        private static final int MAIN = 0, HOME_CHOICE = 1, SECTION = 2, REMOTE_KEYS = 3, PICKER = 4, SHELF_EDIT = 5,
                POWER = 6, PIN_PAD = 7, WALLPAPER_PICKER = 8, CLEAN = 9, TMDB_KEY = 10, PICK_FROM = 11, ABOUT = 12;
        // tvOS Settings (px at 1920 × 1080): the title centred at the top; left, 96–824, one big glass squircle (300 px)
        // with the section's symbol and a line about it; right, 920–1824, flat rows (64 tall, no containers) with an
        // uppercase header above a group and a footer under; the focused row a white platter. The root lists the
        // sections as rows, then About (the comparison, the picks and the notices); a long section scrolls.
        // The Floating Sidebar (Appearance & Startup → Settings Style, SettingsSidebar): one column in a glass panel at
        // x 1080–1840, y 124–1040, over the home screen, which stays behind it; the sections (MAIN), or a section's rows.
        // The panes' geometry is set for the style in the constructor.
        private float LEFT_X = 96, LEFT_R = 824, LEFT_CX = 460, EMBLEM = 300, EMBLEM_TOP = 236, EMBLEM_SYMBOL = 150, PILL_TOP = 486;
        private float LIST_X = 920, LIST_R = 1824, TITLE_BASE = 128, CONTENT_TOP = 196, CONTENT_BOTTOM = 1048;
        private static final float PILL_H = 64, PILL_PITCH = 72,
                ROW_H = 64, HEADER_H = 46, FOOTER_GAP = 12, GROUP_GAP = 30, INSET = 28, RADIUS = 16;
        private static final float SIDE_L = 1080, SIDE_T = 124, SIDE_R = 1840, SIDE_B = 1040, SIDE_RADIUS = Ui.PANEL_R;
        private final boolean sidebar;
        private final RectF sidePanel = new RectF();
        private final Paint sideFill = new Paint(Paint.ANTI_ALIAS_FLAG), sideRim = new Paint(Paint.ANTI_ALIAS_FLAG), sideVeil = new Paint();
        /** Rows on screen at once in the pushed lists (apps, cities, languages); a longer list scrolls. */
        private static final int PICK_VISIBLE = 9;
        private static final int AMBER = 0xFFFFC266, INK = 0xFF1C1C1E, GREEN = 0xFF34C759;

        private final SettingsActivity activity;
        private final Scene scene = new Scene();
        /** A slate tint over the Frosted Horizon, so the white text stays clear on the bright day sky (web: .sheet). */
        private final Paint tint = new Paint();
        // The wallpaper Home shows, blurred and veiled (Backdrop.drawShown); the Frosted Horizon when there's none.
        private final Paint wallImage = new Paint(Paint.FILTER_BITMAP_FLAG), wallVeil = new Paint();
        private final RectF wallRect = new RectF();
        /** The clock scene's photo, small (so it draws blurred), when Home left no wallpaper (the TV tab showed a pick). */
        private volatile Bitmap ownWall;
        /** The Horizon is its twilight (night): the system dialogs follow it too (light by day). */
        private boolean dark;
        private final Handler handler = new Handler(Looper.getMainLooper());
        // Each row's focus: its white platter (or capsule) lifting in. As many as the longest section has rows
        // (Appearance & Startup: up to 61 in 2026-12; past the end a row gets no focus and shares the last knob).
        private final Spring[] pop = new Spring[96];
        /** Each switch's knob (0 off, 1 on), on SNAPPY_FOCUS; snapped when another list comes in. */
        private final Spring[] knobs = new Spring[96];
        /** The open section's scroll (px at 1080p): the focused row, and its group's header, stay in view. */
        private final Spring scroll = new Spring(Spring.SNAPPY_FOCUS, 0).px();
        // The ink and the glass for the Horizon behind: dark ink on white glass by day, white ink on dark glass at night.
        private int primary, secondary, tertiary, groupColor, rimColor, separatorColor, currentPill, warnColor, trackOff;
        private final List<String> appPkgs = new ArrayList<>(), appLabels = new ArrayList<>();
        // The list picker (the app of a remote button): what it shows, which one is in use, where we are.
        private final List<String> pickLabels = new ArrayList<>();
        // The shelf editor (also the top buttons' one, with editingTop): what it can hold (selected ones first, in
        // order) and the selection.
        private final List<String[]> shelfRows = new ArrayList<>();
        private final List<String> shelfOrder = new ArrayList<>();
        private boolean editingTop;
        private int pickFor, pickCurrent, pickScroll;   // pickFor: the remote button (index + 1)
        private static final int PICK_CITY = 0, PICK_LANGUAGE = -1, PICK_SLEEP = -2, PICK_PLACE = -3, PICK_ENUM = -4;
        /** PICK_ENUM's row: the setting (or the profile's PIN) its list picks for. */
        private int enumRow;
        /** Sleep Timer's pickers (PICK_SLEEP and below): their choices as {value, name}, and the value now. */
        private final List<String[]> choices = new ArrayList<>();
        private String choiceNow = "";
        private final List<String[]> cities = new ArrayList<>();
        private String cityStatus = "";
        private final RectF tmp = new RectF(), rowRect = new RectF(), focusBox = new RectF();
        private JSONObject state = new JSONObject(), recs = new JSONObject();
        private boolean hasKey;
        private int screen = MAIN, focus;
        // Dedicated two-pane wallpaper picker; unlike the generic PICKER it never shares a scroll or selection state.
        private final WallpaperPicker wallpaperPicker;
        private final AerialCache aerialPreviewCache;
        private String[] wallpaperCategoryLabels = new String[0], wallpaperOptionLabels = new String[0];
        private boolean running, okDown, backDown, wasBusy;
        private StaticLayout errorLayout;   // the last error, wrapped (rebuilt only when it changes)
        private String[] whyRows;  // each row's reason, worked out once per screen (null: again on the next frame)
        private int whyScreen = -1, whyScroll = -1;
        private int sleepLeft;     // the sleep timer's minutes left, read with the state, not on every frame
        private int whyState = -1;
        private String errorShown;
        private final Spoken spoken;
        private long startedAt, lastNanos, pendingAt, lastSky;
        private long requestedAt;   // the switch asked for: its stamp, to tell whether its job ever started
        private boolean allowingBoot;   // TCL's background permission on its way, before the switch's request
        private boolean zoneWrong;      // the TV's time zone can't be the city's (TimeCheck)
        private String zoneName = "";
        private boolean stalled;    // it didn't: a TV maker's background blocker (stalledText says what to do)
        private final boolean phone;   // installed on a phone: the settings say where it goes (HomeMode.phone)
        private final List<String[]> services = new ArrayList<>();   // {key, name} of the streaming services on this TV
        private boolean someServicesOff;
        private static final float QR_SIDE = 300;
        private static final int K_NEW = 0, K_TYPE = 1, K_REMOVE = 2, K_PHONE_TOGGLE = 3, K_PHONE_FORGET = 4;
        private KeyPage keyPage;
        private KeyKind keyKind = KeyKind.TMDB;   // what the key screen is for
        private int keyFrom, keyRow;   // the page and row it opened from: Back returns there
        private boolean keyPhone;       // the screen is Phone Remote's (PhoneRemote): its code is the remote's address
        private String keyUrl;          // that address, under its code
        private Bitmap keyQr;
        private boolean keyChecking, keyStatusError;
        private int[] keyRowIds = new int[0];
        private String keyStatus, keyPurpose;
        private StaticLayout keySteps;
        private String keyHelp;   // the purpose and the steps, for TalkBack
        private final Paint qrPaint = new Paint();
        private final RectF keyQrRect = new RectF();
        private int w, h;
        private float k = 1;
        private Paint title, paneTitle, version, pillLabel, rowLabel, rowValue, header, metricLabel, metricValue, warn, spinner,
                white, shadow, groupFill, groupRim, separator, track, knob, knobShadow, emblemFill, emblemSheen, ring, digit,
                previewPaint;
        private TextPaint footerPaint, describePaint, warnText, notice, measure;
        private final android.graphics.Path boxPath = new android.graphics.Path(), emblemPath = new android.graphics.Path();
        private final RectF pillRect = new RectF(), switchRect = new RectF();
        private String versionText = "WellyTV";

        private final Runnable poll = new Runnable() {
            @Override public void run() {
                if (!running) return;
                state = HomeMode.state(getContext());
                sleepLeft = SleepTimer.minutesLeft(getContext());
                hasKey = Recs.hasKey(getContext());
                recs = Recs.status(getContext());
                java.util.TimeZone zone = java.util.TimeZone.getDefault();
                zoneName = zone.getID().replace('_', ' ');
                zoneWrong = TimeCheck.zoneLooksWrong(zone.getOffset(System.currentTimeMillis()) / 60_000, Prefs.longitude());
                // The TV's own accessibility settings, shown in Appearance (read here, not on every frame).
                android.content.ContentResolver cr = getContext().getContentResolver();
                reduceMotion = Settings.Global.getFloat(cr, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f;
                highContrast = Settings.Secure.getInt(cr, "high_text_contrast_enabled", 0) == 1;
                otherTvsTick();
                boolean nowBusy = !busyText().isEmpty();
                if (nowBusy) {
                    pendingAt = 0;
                    requestedAt = 0;
                    stalled = false;
                } else if (pendingAt != 0 && SystemClock.uptimeMillis() - pendingAt >= 10_000) {
                    // Asked 10 s ago and its job never ran: say why, rather than quietly showing Original again (#364).
                    pendingAt = 0;
                    if (requestedAt != 0 && !ModeJob.started(getContext(), requestedAt)) {
                        stalled = true;
                        AppLog.w("the switch's job didn't start" + (RemoteKeys.TCL ? " (TCL's AUTO_START not allowed?)" : ""));
                        announceForAccessibility(stalledText());
                    }
                    requestedAt = 0;
                }
                // What can change the reasons away from a key: a switch (or the watchdog's revert) and the overlay's and the
                // listener's checks.
                int whyNow = (freeActive() ? 1 : 0) | (Capabilities.refused(getContext(), Capabilities.OVERLAY) ? 2 : 0)
                        | (Capabilities.refused(getContext(), Capabilities.LISTENER) ? 4 : 0);
                if (whyNow != whyState) whyRows = null;
                whyState = whyNow;
                // A switch just ended: TalkBack reads how it went (the newest notice).
                JSONArray notices = state.optJSONArray("notices");
                if (wasBusy && !nowBusy && notices != null && notices.length() > 0) {
                    JSONObject newest = notices.optJSONObject(0);
                    if (newest != null) announceForAccessibility(newest.optString("text"));
                }
                wasBusy = nowBusy;
                invalidate();
                handler.postDelayed(this, busy() ? 500 : 2000);
            }
        };

        SettingsView(SettingsActivity a) {
            super(a);
            activity = a;
            phone = HomeMode.phone(a);
            sidebar = a instanceof SettingsSidebar;
            if (sidebar) {
                LEFT_X = 1128;
                LEFT_R = 1792;
                LEFT_CX = 1460;
                EMBLEM = 120;
                EMBLEM_TOP = 164;
                EMBLEM_SYMBOL = 84;
                PILL_TOP = 470;
                LIST_X = 1128;
                LIST_R = 1792;
                TITLE_BASE = 214;
                CONTENT_TOP = 256;
                CONTENT_BOTTOM = 1016;
                PAD_KEY = 58;
                PAD_GAP = 7;
            }
            PAD_X = LIST_X + (LIST_R - LIST_X - 10 * PAD_KEY - 9 * PAD_GAP) / 2;
            aerialPreviewCache = new AerialCache(new File(a.getCacheDir(), "aerial-previews"));
            wallpaperPicker = new WallpaperPicker(new WallpaperPicker.Loader() {
                public void load(Wallpaper.Aerial aerial, WallpaperPicker.Callback callback) {
                    aerialPreviewCache.fetch(aerial.preview, file -> {
                        if (!callback.current()) return;
                        if (file == null) { handler.post(() -> { if (callback.current()) callback.error(); }); return; }
                        deliver(BitmapFactory.decodeFile(file.getPath()), callback);
                    });
                }

                public boolean still(String id, WallpaperPicker.Callback callback) {
                    Context app = getContext().getApplicationContext();
                    int pw = Math.round(PREVIEW_W * k), ph = Math.round(PREVIEW_H * k);
                    if ("live:clock".equals(id)) {
                        new Thread(() -> {
                            Bitmap frame = null;
                            try {   // this quarter hour's scene with its clock, as the TV tab shows it
                                long now = System.currentTimeMillis();
                                DreamView.Nature.Loaded ls = DreamView.Nature.load(app, DreamView.Nature.forTime(now), pw);
                                if (callback.current()) frame = DreamView.Nature.render(ls, pw, ph, Ui.clock(now), Ui.date(now), false);
                                ls.recycle();
                            } catch (Throwable t) {   // :home's watchdog counts an escaped exception as a crash
                                AppLog.w("Settings: the scene's preview didn't load: " + t);
                            }
                            deliver(frame, callback);
                        }, "wall-preview").start();
                        return true;
                    }
                    // Only a photo already fetched: the picker never reaches bing.com (only the wallpaper itself does).
                    File today = "live:bing".equals(id) ? BingDaily.today(app) : null;
                    if (today == null || !today.exists()) return false;
                    new Thread(() -> {
                        BitmapFactory.Options o = new BitmapFactory.Options();
                        o.inSampleSize = 2;
                        Bitmap b = null;
                        try { b = BitmapFactory.decodeFile(today.getPath(), o); } catch (Throwable t) { AppLog.w("Settings: Bing's preview didn't load: " + t); }
                        deliver(b, callback);
                    }, "wall-preview").start();
                    return true;
                }

                private void deliver(Bitmap bitmap, WallpaperPicker.Callback callback) {
                    if (!callback.current()) { releasePreview(bitmap); return; }
                    handler.post(() -> {
                        if (!callback.current()) releasePreview(bitmap);
                        else if (bitmap == null) callback.error(); else callback.ready(bitmap);
                        invalidate();
                    });
                }
            }, id -> { Prefs.setWallpaper(id); HomeData.get(getContext()).settingsChanged(); }, SettingsView::releasePreview);
            for (int i = 0; i < pop.length; i++) pop[i] = new Spring(Spring.SNAPPY_FOCUS, 0);
            for (int i = 0; i < knobs.length; i++) knobs[i] = new Spring(Spring.SNAPPY_FOCUS, 0);
            versionText = versionName(a);
            HomeData.Weather wx = HomeData.get(a).weather;
            Shaders.sky(scene.palette, System.currentTimeMillis(), wx.sunrise, wx.sunset);
            scene.setMotion(0.5f, 0.2f);
            scene.applyPalette();
            dark = Wallpaper.dark(Prefs.wallpaper(), HomeData.get(a).isNight(System.currentTimeMillis()));
            scene.setHorizon(dark);
            // Apple's label colors (primary, secondary .6, tertiary .3) and grouped glass at .55.
            primary = dark ? 0xF2FFFFFF : 0xFF1C1C1E;
            secondary = dark ? 0x99EBEBF5 : 0x993C3C43;
            tertiary = dark ? 0x4DEBEBF5 : 0x4D3C3C43;
            groupColor = dark ? 0x8C1E1E23 : 0x8CFFFFFF;
            rimColor = dark ? 0x1FFFFFFF : 0xB3FFFFFF;
            separatorColor = dark ? 0x1FFFFFFF : 0x2E3C3C43;
            currentPill = dark ? 0x2EFFFFFF : 0x80FFFFFF;
            warnColor = dark ? AMBER : 0xFFB25000;
            trackOff = dark ? 0x52787880 : 0x29787880;
            // A light veil over the day sky; the twilight a touch deeper.
            tint.setColor(dark ? 0x2616212D : 0x1FFFFFFF);
            sideVeil.setColor(dark ? 0x52000000 : 0x38162130);
            setFocusable(true);
            setContentDescription(Ui.tr("Settings"));
            // TalkBack: one item per row, id = row + 1.
            spoken = new Spoken(this, new Spoken.Source() {
                @Override public void items(List<Integer> out) { for (int i = 1; i <= rowCount(); i++) out.add(i); }
                @Override public String text(int id) { return id >= 1 && id <= rowCount() ? rowText(id - 1) : ""; }
                @Override public boolean bounds(int id, Rect out) {
                    if (id < 1 || id > rowCount()) return false;
                    rowBox(id - 1).round(out);
                    return true;
                }
                @Override public int focused() { return focus + 1; }
                @Override public void focus(int id) {
                    focus = id - 1;
                    invalidate();
                }
                @Override public void click(int id) { activate(); }
            });
        }

        @Override public AccessibilityNodeProvider getAccessibilityNodeProvider() {
            return spoken;
        }

        /** A row as TalkBack reads it: its name and its value, as on screen, and why where it's unavailable. */
        private String rowText(int row) {
            String why = unavailable(row);
            return why == null ? rowValueText(row) : rowValueText(row) + ", " + Ui.tr("Unavailable") + ". " + why;
        }

        private String rowValueText(int row) {
            switch (screen) {
                case ABOUT:
                    return Ui.tr("Home Screen") + ", " + ovHome;
                case MAIN: {
                    if (row == SECTIONS) return Ui.tr("About");
                    if (row > SECTIONS) return "";
                    String value = mainValue(row);
                    return value.isEmpty() ? sectionName(row) : sectionName(row) + ", " + value;
                }
                case HOME_CHOICE: {
                    String name = row == 0 ? "WellyTV, " + Ui.tr("no ads, with the new screensaver")
                            : Ui.tr("Original TV") + ", " + Ui.tr("the TV’s factory home screen");
                    boolean inUse = (row == 0) == freeActive();
                    return name + (inUse ? Ui.tr(". In use") : "") + ", " + Ui.trf("{i} of {n}", "i", row + 1, "n", 2);
                }
                case PIN_PAD: {
                    String status = pinMessage.isEmpty() ? pinTitle() : pinMessage;
                    if (pinRemote) return status + ". " + Ui.tr("Use ↑ ↓ ← → on your remote");
                    return Ui.trf("Digit {n}", "n", row) + ", " + Ui.trf("{i} of 4 entered", "i", pinDigits.length())
                            + ". " + status;
                }
                case SECTION:
                case REMOTE_KEYS:
                case POWER: {
                    String[] labels = listLabels(), values = listValues();
                    int at = pickScroll + row;
                    return at < labels.length ? labels[at] + ", " + values[at] : "";
                }
                case TMDB_KEY:
                    if (row >= keyRowIds.length) return "";
                    return row == 0 && keyHelp != null ? keyLabel(keyRowIds[0]) + ". " + keyHelp : keyLabel(keyRowIds[row]);
                case PICK_FROM: {
                    int at = pickScroll + row;
                    if (at >= services.size()) return "";
                    return services.get(at)[1] + ", " + onOff(serviceOn(services.get(at)[0])) + ", "
                            + Ui.trf("{i} of {n}", "i", at + 1, "n", services.size());
                }
                case CLEAN: {
                    int at = pickScroll + row;
                    if (at >= cleanRowIds.length) return "";
                    String value = cleanValue(cleanRowIds[at]);
                    return value.isEmpty() ? cleanLabel(cleanRowIds[at]) : cleanLabel(cleanRowIds[at]) + ", " + value;
                }
                case PICKER: {
                    int at = pickScroll + row;
                    if (at >= pickLabels.size()) return "";
                    return pickLabels.get(at) + (at == pickCurrent ? Ui.tr(", selected") : "")
                            + ", " + Ui.trf("{i} of {n}", "i", at + 1, "n", pickLabels.size());
                }
                case SHELF_EDIT: {
                    int at = pickScroll + row;
                    if (at >= shelfRows.size()) return "";
                    String[] app = shelfRows.get(at);
                    int place = shelfOrder.indexOf(app[0]);
                    if (editingTop) {
                        return app[1] + ", " + (place >= 0 ? Ui.trf("in the top buttons, place {n}", "n", place + 1)
                                : Ui.tr("not in the top buttons"));
                    }
                    return app[1] + ", " + (place >= 0 ? Ui.trf("in the Dock, place {n}", "n", place + 1)
                            : Ui.tr("not in the Dock"));
                }
                default:
                    return "";
            }
        }

        private RectF rowBox(int row) {
            if (screen == MAIN && sidebar) {
                float top = PILL_TOP + row * PILL_PITCH;
                focusBox.set(LEFT_X * k, top * k, LEFT_R * k, (top + PILL_H) * k);
            } else if (screen == PIN_PAD && pinRemote) {
                float mid = (LIST_X + LIST_R) / 2f;
                focusBox.set((mid - 160) * k, (PAD_DOTS_Y - 30) * k, (mid + 160) * k, (PAD_DOTS_Y + 30) * k);
            } else if (screen == PIN_PAD) {
                float x = PAD_X + row * (PAD_KEY + PAD_GAP);
                focusBox.set(x * k, PAD_KEYS_TOP * k, (x + PAD_KEY) * k, (PAD_KEYS_TOP + PAD_KEY) * k);
            } else {
                float top = CONTENT_TOP + (screen != SECTION ? row * ROW_H : row < rowY.length ? rowY[row] - scroll.value : 0);
                focusBox.set(LIST_X * k, top * k, LIST_R * k, (top + ROW_H) * k);
            }
            return focusBox;
        }

        /** Pair a Computer: a new 6-digit code, for 2 minutes; the computer types it with tools/tv_mcp.py pair. */
        private void pairComputer() {
            ClaudeLink link = ClaudeLink.at(getContext().getFilesDir());
            String code = link.startPairing(System.currentTimeMillis());
            // As Apple TV pairs a Remote: only the digits, big, and one line. It closes by itself once the computer is in.
            Sheet s = Sheet.tell(activity, dark, code.substring(0, 3) + " " + code.substring(3),
                    Ui.tr("Type this code on your computer to pair it with this TV. It works for 2 minutes."));
            handler.postDelayed(new Runnable() {
                @Override public void run() {
                    long now = System.currentTimeMillis();
                    if (!s.isShowing()) {
                        link.cancelPairing();   // closed with OK or Back: the code goes with it
                        return;
                    }
                    if (link.code(now) != null) {
                        handler.postDelayed(this, 500);
                        return;
                    }
                    s.dismiss();
                    ClaudeLink.Computer newest = null;
                    for (ClaudeLink.Computer pc : link.computers()) if (newest == null || pc.paired > newest.paired) newest = pc;
                    boolean paired = newest != null && now - newest.paired < ClaudeLink.CODE_MS;
                    Pill.show(activity, paired ? Ui.trf("Paired with {name}", "name", newest.name) : Ui.tr("The code ran out. Pair again for a new one."));
                    if (paired) openSection(section, R_CLAUDE_PC + link.computers().indexOf(newest));
                    Click k = Click.current();
                    if (k != null && paired) k.toggle(true);   // the "on" chime: it worked
                }
            }, 500);
        }


        // MARK: - Other TVs (Continue on any TV)

        /** The paired TVs as the page was built, and how each one is doing ("on", "off", "this-clock", "that-clock"). */
        private List<TvHome.Member> otherTvs = new ArrayList<>();
        private final java.util.Map<String, String> tvStatus = new java.util.concurrent.ConcurrentHashMap<>();
        /** Add a TV's list: the Wellys that answered. */
        private List<JSONObject> foundTvs = new ArrayList<>();
        private long otherTold, otherAsked;
        /** When Add a TV's arrows came up: that TV keeps showing its code for 2 minutes if they're cancelled. */
        private long codeShownAt;
        /** One Forget or Leave at a time. */
        private volatile boolean otherBusy;

        private static String tvLabel(TvHome.Member m) {
            return m.name.trim().isEmpty() ? Ui.trf("TV {id}", "id", m.tv.substring(0, Math.min(4, m.tv.length()))) : m.name.trim();
        }

        private String tvState(int i) {
            String st = i < otherTvs.size() ? tvStatus.get(otherTvs.get(i).tv) : null;
            return st == null ? Ui.tr("Checking…") : st.equals("on") ? Ui.tr("On") : st.equals("this-clock") ? Ui.tr("This TV’s clock is off")
                    : st.equals("that-clock") ? Ui.tr("That TV’s clock is off") : Ui.tr("Not answering");
        }

        /** Each poll: the key service is told the page is open (it counts for 10 minutes) or shut, and a minute-old check is made again. */
        private void otherTvsTick() {
            boolean open = running && section == P_OTHER_TVS && (screen == SECTION || screen == PICKER);
            long now = SystemClock.uptimeMillis();
            if (open) {
                if (otherTold == 0 || now - otherTold > 120_000) {
                    otherTold = now;
                    Handoff.pairing(getContext(), true);
                }
                if (otherAsked == 0 || now - otherAsked > 60_000) askTvs();
            } else {
                otherPageClosed();
            }
        }

        private void otherPageClosed() {
            if (otherTold == 0) return;
            otherTold = 0;
            otherAsked = 0;
            Handoff.pairing(getContext(), false);
        }

        /** Asks each paired TV for its places, which also says how it is: the answer, or why there was none. */
        private void askTvs() {
            otherAsked = SystemClock.uptimeMillis();
            Context c = getContext().getApplicationContext();
            for (TvHome.Member m : otherTvs) {
                new Thread(() -> {
                    String st = "off";
                    try {
                        if (m.web) {
                            st = System.currentTimeMillis() - m.seen < 600_000 ? "on" : "off";
                        } else {
                            Handoff.send(c, m, "places", new JSONObject());
                            st = "on";
                        }
                    } catch (IOException e) {
                        if (OtherTvs.clockOff(e)) {
                            long built = 0;
                            try {
                                built = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).lastUpdateTime;
                            } catch (Exception ignored) {
                            }
                            st = OtherTvs.thisClockOff(System.currentTimeMillis(), built) ? "this-clock" : "that-clock";
                        }
                    } catch (Throwable t) {   // :home's watchdog counts an escaped exception as a crash
                        AppLog.w("other TVs: a check failed: " + t.getClass().getSimpleName());
                    }
                    tvStatus.put(m.tv, st);
                    handler.post(this::invalidate);
                }, "other-tvs-check").start();
            }
        }

        /** The Other TVs page is still on screen: a late answer may open a sheet only then (a Dialog on a closed Activity throws). */
        private boolean here() {
            return running && section == P_OTHER_TVS && !activity.isFinishing();
        }

        private int myPort(Context c) {
            try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(new File(c.getFilesDir(), "handoff-port.txt")))) {
                String l = r.readLine();
                return l != null && l.trim().matches("\\d{1,5}") ? Integer.parseInt(l.trim()) : 0;
            } catch (IOException e) {
                return 0;
            }
        }

        private static String why(int problem) {
            switch (problem) {
                case OtherTvs.CLOSED: return Ui.tr("That TV isn’t on its Other TVs page. Open Settings › Other TVs there.");
                case OtherTvs.BUSY: return Ui.tr("That TV is showing a code for another TV. Try again in a moment.");
                case OtherTvs.WAIT: return Ui.tr("That TV has shown too many codes. Try again in a few minutes.");
                case OtherTvs.CLOCK: return Ui.tr("That TV’s clock is off");
                case OtherTvs.SAVE: return Ui.tr("This TV couldn’t save it. Try again.");
                case OtherTvs.GONE: return Ui.tr("That TV isn’t answering.");
                default: return Ui.tr("That TV couldn’t pair. Try again.");
            }
        }

        private static int problemOf(Throwable t) {
            return t instanceof OtherTvs.Problem ? ((OtherTvs.Problem) t).why : OtherTvs.GONE;
        }

        /** Add a TV: the Wellys that answer on the network (not the ones already paired), as a list to pick from. */
        private void findTvs() {
            Pill.show(activity, Ui.tr("Looking for TVs…"));
            Context c = getContext().getApplicationContext();
            new Thread(() -> {
                List<JSONObject> list = new ArrayList<>();
                try {
                    java.util.Set<String> mine = new java.util.HashSet<>();
                    for (TvHome.Member m : TvHome.at(c.getFilesDir()).members()) mine.add(m.tv);
                    for (JSONObject o : Handoff.find(c, 1500, null)) if (!mine.contains(o.optString("tv"))) list.add(o);
                } catch (Throwable t) {
                    AppLog.w("other TVs: the search failed: " + t.getClass().getSimpleName());
                }
                handler.post(() -> {
                    if (!here()) return;
                    foundTvs = list;
                    if (list.isEmpty()) Pill.show(activity, Ui.tr("No other TV answered. Open Settings › Other TVs on the other TV too."));
                    else openEnum(R_OTHER_ADD);
                });
            }, "other-tvs-find").start();
        }

        private List<String[]> foundChoices() {
            List<String[]> l = new ArrayList<>();
            for (JSONObject o : foundTvs) {
                String name = o.optString("name").trim();
                l.add(new String[] {o.optString("tv"), name.isEmpty() ? Ui.trf("TV {id}", "id", o.optString("tv").substring(0, 4)) : name});
            }
            return l;
        }

        /** The one picked from the list: is it in a home, does it show its page, then the code on its screen. */
        private void beginPairing(String tv) {
            JSONObject found = null;
            for (JSONObject o : foundTvs) if (o.optString("tv").equals(tv)) found = o;
            if (found == null) return;
            Context c = getContext().getApplicationContext();
            TvHome home = TvHome.at(c.getFilesDir());
            String label = found.optString("name").trim().isEmpty() ? Ui.trf("TV {id}", "id", tv.substring(0, 4)) : found.optString("name").trim();
            String host = found.optString("host");
            int port = found.optInt("port");
            TvHome.Member member = new TvHome.Member(tv, label, host, port, false, System.currentTimeMillis());
            Pill.show(activity, Ui.trf("Asking {name}…", "name", label));
            new Thread(() -> {
                OtherTvs.Link link = new OtherTvs.Link(home, OtherTvs.http(host, port), member, home.name(Prefs.tvName()), myPort(c), Handoff.finder(c));
                boolean leaving = false;
                int problem = 0;
                try {
                    leaving = link.hostPaired() && home.key() != null;   // its home wins: this TV would leave its own
                } catch (Throwable t) {
                    problem = problemOf(t);
                }
                boolean ask = leaving;
                int failed = problem;
                handler.post(() -> {
                    if (!here()) return;
                    if (failed != 0) Pill.show(activity, why(failed));
                    else if (ask) {
                        Sheet.confirm(activity, dark, Ui.trf("Join {name}’s TVs?", "name", label),
                                Ui.tr("This TV will leave the TVs it’s paired with now. They’ll need to be paired again."), Ui.tr("Join"),
                                () -> showCode(link, label));
                    } else showCode(link, label);
                });
            }, "other-tvs-hello").start();
        }

        /** Asks that TV to show its code, then the six arrows to type it. */
        private void showCode(OtherTvs.Link link, String label) {
            new Thread(() -> {
                int problem = 0;
                try {
                    link.start();
                } catch (Throwable t) {
                    problem = problemOf(t);
                }
                int failed = problem;
                handler.post(() -> {
                    if (!here()) return;
                    boolean still = failed == OtherTvs.BUSY && codeShownAt != 0 && SystemClock.uptimeMillis() - codeShownAt < 120_000;   // our own cancelled try
                    if (failed != 0) Pill.show(activity, still ? Ui.tr("That TV is still showing the last code. Try again in a moment.") : why(failed));
                    else arrowsFor(link, label, null);
                });
            }, "other-tvs-start").start();
        }

        private void arrowsFor(OtherTvs.Link link, String label, String note) {
            String line = Ui.trf("Type the six arrows shown on {name}.", "name", label);
            codeShownAt = SystemClock.uptimeMillis();
            Sheet.arrows(activity, dark, Ui.trf("Pair with {name}", "name", label), note == null ? line : note + "\n" + line,
                    letters -> typedCode(link, label, letters));
        }

        private void typedCode(OtherTvs.Link link, String label, String letters) {
            Context c = getContext().getApplicationContext();
            codeShownAt = 0;
            Pill.show(activity, Ui.tr("Pairing…"));
            new Thread(() -> {
                OtherTvs.Result r = null;
                int problem = 0;
                try {
                    r = link.type(letters, System.currentTimeMillis());
                } catch (Throwable t) {
                    problem = problemOf(t);
                }
                OtherTvs.Result done = r;
                int failed = problem;
                handler.post(() -> {
                    if (activity.isFinishing()) return;   // paired or not, nothing to show
                    if (done == null) Pill.show(activity, why(failed));
                    else if (done.kind == OtherTvs.Result.WRONG) {
                        if (here()) arrowsFor(link, label, Ui.trf("That code didn’t match. Tries left: {n}", "n", done.tries));
                    } else if (done.kind == OtherTvs.Result.OVER) {
                        Pill.show(activity, Ui.tr("The code ran out. Add the TV again for a new one."));
                    } else {
                        c.sendBroadcast(new Intent(Handoff.ACTION).setPackage(c.getPackageName()));
                        Pill.show(activity, Ui.trf("Paired with {name}", "name", label));
                        tvStatus.clear();
                        otherAsked = 0;
                        if (running && section == P_OTHER_TVS) openSection(section, R_OTHER_ADD);
                        Click k = Click.current();
                        if (k != null) k.toggle(true);   // the "on" chime: it worked
                    }
                });
            }, "other-tvs-pair").start();
        }

        /** OK on a paired TV: asks, then forgets it (a new key for the others, which are told). */
        private void askForget(int i) {
            if (i < 0 || i >= otherTvs.size() || otherBusy) return;
            TvHome.Member m = otherTvs.get(i);
            String name = tvLabel(m);
            Sheet.confirm(activity, dark, Ui.trf("Forget {name}?", "name", name),
                    Ui.trf("Every TV in this home stops offering what’s playing to {name}, and {name} to them.", "name", name), Ui.tr("Forget"), () -> {
                        if (otherBusy) return;
                        otherBusy = true;
                        Pill.show(activity, Ui.tr("Forgetting…"));
                        Context c = getContext().getApplicationContext();
                        new Thread(() -> {
                            int missed = -1;
                            try {
                                missed = OtherTvs.forget(TvHome.at(c.getFilesDir()), Prefs.tvName(), myPort(c), m.tv, Handoff.finder(c));
                            } catch (Throwable t) {
                                AppLog.w("other TVs: forgetting failed: " + t.getClass().getSimpleName());
                            } finally {
                                otherBusy = false;
                            }
                            c.sendBroadcast(new Intent(Handoff.ACTION).setPackage(c.getPackageName()));
                            int left = missed;
                            handler.post(() -> {
                                tvStatus.clear();
                                otherAsked = 0;
                                if (here()) openSection(section, R_OTHER_ADD);
                                if (!activity.isFinishing()) Pill.show(activity, left < 0 ? Ui.tr("This TV couldn’t save it. Try again.")
                                        : left == 0 ? Ui.trf("Forgot {name}", "name", name)
                                        : Ui.trf("Forgot {name}. TVs that weren’t reached must be paired again.", "name", name));
                            });
                        }, "other-tvs-forget").start();
                    });
        }

        /** Leave These TVs: asks, tells every TV, then this one forgets the home's key whatever answered. */
        private void askLeave() {
            if (otherBusy) return;
            Sheet.confirm(activity, dark, Ui.tr("Leave These TVs?"),
                    Ui.tr("This TV stops continuing from and sharing with the other TVs. They keep going without it."), Ui.tr("Leave"), () -> {
                        if (otherBusy) return;
                        otherBusy = true;
                        Pill.show(activity, Ui.tr("Leaving…"));
                        Context c = getContext().getApplicationContext();
                        new Thread(() -> {
                            int missed = -1;
                            try {
                                missed = OtherTvs.leave(TvHome.at(c.getFilesDir()), Prefs.tvName(), myPort(c), Handoff.finder(c));
                            } catch (Throwable t) {
                                AppLog.w("other TVs: leaving failed: " + t.getClass().getSimpleName());
                            } finally {
                                otherBusy = false;
                            }
                            c.sendBroadcast(new Intent(Handoff.ACTION).setPackage(c.getPackageName()));
                            int left = missed;
                            handler.post(() -> {
                                tvStatus.clear();
                                otherAsked = 0;
                                if (here()) openSection(section, R_OTHER_ADD);
                                if (!activity.isFinishing()) Pill.show(activity, left < 0 ? Ui.tr("This TV couldn’t save it. Try again.")
                                        : left == 0 ? Ui.tr("Left. This TV is on its own now.")
                                        : Ui.tr("Left. A TV that was off still lists this one as Not answering until you forget it there."));
                            });
                        }, "other-tvs-leave").start();
                    });
        }

        /** What Claude did, as the activity keeps it (ClaudeLink logs "Paired" in English). */
        private static String activityWhat(String what) {
            return "Paired".equals(what) ? Ui.tr("state|Paired") : what;
        }

        /** A row by its Catalog key, focused on its page (Claude's tv_show_setting). */
        void showSetting(String key) {
            SettingsView.Catalog.Entry x = SettingsView.Catalog.entry(key);
            if (x == null) return;
            openSection(SettingsView.Catalog.section(x), x.row);
            invalidate();
            spoken.focusMoved();
        }

        /** The Sleep Timer screen, focused on its first row. */
        void openSleepTimer() {
            section = P_REMOTE;   // its row's page: the left pane shows it, Back goes there
            screen = POWER;
            focus = powerFocus(P_SLEEP);
            invalidate();
            spoken.focusMoved();
        }

        void resume() {
            if (running) return;
            running = true;
            whyRows = null;
            startedAt = SystemClock.uptimeMillis();
            lastNanos = 0;
            sheetNanos = 0;
            if (sidebar && !leaving) {
                sheet.target = 1;
                if (Spring.instant) sheet.snap(1);
                else if (sheet.value == 0) setAlpha(0);   // nothing shows before its first step
            }
            handler.post(poll);
            framePosted = true;
            Choreographer.getInstance().postFrameCallback(this);
            spoken.readAgain();
            loadOwnWall();
            Photos.importInbox(getContext(), this::invalidate);   // photos a computer just sent
        }

        /**
         * Settings shows the wallpaper Home shows (Backdrop.shown). While the TV tab shows a pick there's none, so with
         * Clock Scenes (the default) it reads this quarter hour's scene itself, blurred as Backdrop.soft.
         */
        private void loadOwnWall() {
            if (sidebar || ownWall != null || Backdrop.shown != null || !"live:clock".equals(Prefs.wallpaper())) return;
            Context app = getContext().getApplicationContext();
            new Thread(() -> {
                try {
                    Bitmap small = Backdrop.sceneNow(app);
                    handler.post(() -> {
                        ownWall = small;
                        invalidate();
                    });
                } catch (Throwable t) {   // :home's watchdog counts an escaped exception as a crash
                    AppLog.w("Settings: the scene behind it didn't load: " + t);
                }
            }, "settings-wall").start();
        }

        void pause() {
            running = false;
            framePosted = false;
            handler.removeCallbacks(poll);
            Choreographer.getInstance().removeFrameCallback(this);
            otherPageClosed();
            if (keyPage != null) {   // the phone's page answers only while its code shows
                stopKeyPage();
                setKeyStatus(Ui.tr("This code has expired."), false);
                keyRowsChanged();
            }
        }

        void destroy() {
            otherPageClosed();
            stopKeyPage();
            wallpaperPicker.close();
            aerialPreviewCache.close();
        }

        private static void releasePreview(Object image) {
            if (image instanceof Bitmap) {
                Bitmap bitmap = (Bitmap) image;
                if (!bitmap.isRecycled()) bitmap.recycle();
            }
        }

        /**
         * Frames only while something moves, or while the slow sky (10 a second) shows: the Horizon with no wallpaper
         * behind, or About's. At rest, nothing is drawn until invalidate() wakes it (audit 5.1).
         */
        @Override public void doFrame(long frameTimeNanos) {
            if (!running) return;
            stepSheet(frameTimeNanos);
            boolean moving = busy() || !shake.settled() || !scroll.settled() || !sheet.settled()
                    || SystemClock.uptimeMillis() - pageAt < PAGE_FADE_MS;
            for (Spring s : pop) moving |= !s.settled();   // a key moves the focus through invalidate(), which wakes this
            for (Spring s : dots) moving |= !s.settled();
            for (Spring s : knobs) moving |= !s.settled();
            if (cellSpin != null) for (boolean spin : cellSpin) moving |= spin;   // a spinner turns with the clock
            moving |= screen == CLEAN && cleanPlanAt < 0;
            boolean sky = skyShows();
            // Only a new frame: the rows' text stays as it was made (invalidate() below makes it again).
            if (moving || sky && SystemClock.uptimeMillis() - lastSky >= 100) super.invalidate();
            if (moving || sky) Choreographer.getInstance().postFrameCallback(this);
            else framePosted = false;
        }

        private boolean framePosted;

        // The Floating Sidebar slides in 480 px from its edge on SHEET_OPEN and out on SHEET_CLOSE (as the Quick Panel);
        // the RenderThread moves it (translation and alpha), so nothing is drawn again for it.
        private final Spring sheet = new Spring(Spring.SHEET_OPEN, 0);
        private boolean leaving;
        private long sheetNanos;

        private void stepSheet(long now) {
            if (!sidebar) return;
            float dt = sheetNanos == 0 ? 1 / 60f : Math.min(1 / 30f, (now - sheetNanos) / 1e9f);
            sheetNanos = now;
            sheet.step(dt);
            float v = Math.max(0, Math.min(1, sheet.value));
            setTranslationX((1 - sheet.value) * 480 * k);
            setAlpha(v);
            if (leaving && sheet.settled()) activity.finish();
        }

        /** Back on the sidebar's first screen: slides it out, then finishes. False when there's nothing to slide. */
        boolean slideOut() {
            if (!sidebar || !running || Spring.instant) return false;
            if (!leaving) {
                leaving = true;
                sheet.tune(Spring.SHEET_CLOSE);
                sheet.target = 0;
                invalidate();
            }
            return true;
        }

        // A new page fades in over 150 ms instead of cutting (audit 5.2).
        private static final long PAGE_FADE_MS = 150;
        private long pageAt;
        private int shownPage = -1;

        private boolean skyShows() {
            return screen == ABOUT || !sidebar && Backdrop.shown == null && ownWall == null;
        }

        /** Something changed (a key, the state, an answer): the rows' text is made again before the next frame. */
        @Override public void invalidate() {
            cellsDirty = true;
            super.invalidate();
            if (running && !framePosted) {   // at rest: frames again, from one frame's step
                framePosted = true;
                lastNanos = 0;
                Choreographer.getInstance().postFrameCallback(this);
            }
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            w = width;
            h = height;
            k = w / 1920f;
            cleanMeasure = null;   // the row text's size changed
            scene.setSize(w, h);
            Context c = getContext();
            for (int s = -1; s < SECTIONS; s++) {
                Symbols.warm(c, emblemSymbol(s), EMBLEM_SYMBOL * k);
                Symbols.warm(c, emblemSymbol(s), 30 * k);
            }
            Symbols.warm(c, "info", EMBLEM_SYMBOL * k);
            Symbols.warm(c, "chevron_right", 22 * k);
            Symbols.warm(c, "chevron_down", 22 * k);
            Symbols.warm(c, "check", 26 * k);
            title = Ui.text(Ui.displaySemibold, (sidebar ? 44 : 48) * k, primary);
            title.setTextAlign(Paint.Align.CENTER);
            title.setLetterSpacing(-0.02f);
            describePaint = new TextPaint(Ui.text(Ui.regular, 24 * k, secondary));
            version = Ui.text(Ui.regular, Ui.MIN_TEXT * k, tertiary);
            version.setTextAlign(Paint.Align.CENTER);
            pillLabel = Ui.text(Ui.medium, 28 * k, primary);
            pillLabel.setLetterSpacing(-0.01f);
            paneTitle = Ui.text(Ui.displayBold, 46 * k, primary);
            paneTitle.setLetterSpacing(-0.02f);
            rowLabel = Ui.text(Ui.medium, 28 * k, primary);
            rowLabel.setLetterSpacing(-0.01f);
            rowValue = Ui.text(Ui.regular, 26 * k, secondary);
            rowValue.setTextAlign(Paint.Align.RIGHT);
            rowValue.setLetterSpacing(-0.01f);
            header = Ui.text(Ui.semibold, Ui.MIN_TEXT * k, secondary);
            header.setLetterSpacing(0.06f);
            footerPaint = new TextPaint(Ui.text(Ui.regular, Ui.MIN_TEXT * k, secondary));
            warnText = new TextPaint(Ui.text(Ui.regular, Ui.MIN_TEXT * k, warnColor));
            metricLabel = Ui.text(Ui.regular, 25 * k, primary);
            metricValue = Ui.numbers(Ui.regular, 25 * k, primary);
            metricValue.setTextAlign(Paint.Align.RIGHT);
            warn = Ui.text(Ui.regular, 24 * k, warnColor);
            notice = new TextPaint(Ui.text(Ui.regular, 26 * k, primary));
            measure = new TextPaint(rowLabel);
            spinner = new Paint(Paint.ANTI_ALIAS_FLAG);
            spinner.setStyle(Paint.Style.STROKE);
            spinner.setStrokeCap(Paint.Cap.ROUND);
            spinner.setStrokeWidth(3.5f * k);
            white = new Paint(Paint.ANTI_ALIAS_FLAG);
            white.setColor(0xFFFFFFFF);
            shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
            shadow.setMaskFilter(new BlurMaskFilter(24 * k, BlurMaskFilter.Blur.NORMAL));
            groupFill = new Paint(Paint.ANTI_ALIAS_FLAG);
            groupFill.setColor(groupColor);
            groupRim = new Paint(Paint.ANTI_ALIAS_FLAG);
            groupRim.setStyle(Paint.Style.STROKE);
            groupRim.setStrokeWidth(Math.max(1, k));
            groupRim.setColor(rimColor);
            separator = new Paint();
            separator.setColor(separatorColor);
            track = new Paint(Paint.ANTI_ALIAS_FLAG);
            knob = new Paint(Paint.ANTI_ALIAS_FLAG);
            knob.setColor(0xFFFFFFFF);
            knobShadow = new Paint(Paint.ANTI_ALIAS_FLAG);
            knobShadow.setColor(0x2E000000);
            emblemFill = new Paint(Paint.ANTI_ALIAS_FLAG);
            emblemFill.setColor(dark ? 0x592C2C33 : 0xB3FFFFFF);
            emblemSheen = new Paint(Paint.ANTI_ALIAS_FLAG);
            emblemSheen.setShader(new android.graphics.LinearGradient(0, 0, 0, EMBLEM * k, dark ? 0x40FFFFFF : 0x99FFFFFF,
                    0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP));
            Corners.continuous(emblemPath, EMBLEM * k, EMBLEM * k, Math.max(36, EMBLEM * 0.225f) * k);
            ring = new Paint(Paint.ANTI_ALIAS_FLAG);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(3 * k);
            digit = Ui.numbers(Ui.medium, 34 * k, primary);
            digit.setTextAlign(Paint.Align.CENTER);
            previewPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            java.util.Arrays.fill(footers, null);   // made again at this size
            descLayout = null;
            snapScroll = true;
            invalidate();
        }

        private boolean busy() {
            return !busyText().isEmpty() || (pendingAt != 0 && SystemClock.uptimeMillis() - pendingAt < 10_000);
        }

        private String busyText() {
            long at = state.optLong("busyAt"), now = SystemClock.elapsedRealtime();
            boolean stale = now < at || now - at > 10 * 60_000L;
            return stale ? "" : state.optString("busy");
        }

        private boolean freeActive() {
            return HomeMode.FREE.equals(state.optString("mode")) && !state.optBoolean("homeReverted");
        }

        private int rowCount() {
            switch (screen) {
                case MAIN: return sidebar ? SECTIONS : SECTIONS + 1;   // tvOS: the sections, then About
                case ABOUT: return 1;
                case HOME_CHOICE: return 2;
                case SECTION: return rows.length;   // all of them: the section scrolls by pixels, not rows
                case PIN_PAD: return pinRemote ? 1 : 10;
                case PICKER: return Math.min(PICK_VISIBLE, pickLabels.size());
                case WALLPAPER_PICKER: return wallpaperPicker.draw().optionsPane ? wallpaperPicker.draw().options.length : wallpaperPicker.draw().categories.length;
                case SHELF_EDIT: return Math.min(PICK_VISIBLE, shelfRows.size());
                case POWER: return 1;   // powerRows()' length, without making it
                case CLEAN: return Math.min(SETTINGS_VISIBLE, cleanRowIds.length);
                case TMDB_KEY: return keyRowIds.length;
                case PICK_FROM: return Math.min(PICK_VISIBLE, services.size());
                default: return Math.min(SETTINGS_VISIBLE, keyRowCount());
            }
        }

        @Override protected void onDraw(Canvas c) {
            if (w == 0) return;
            long now = System.nanoTime();
            float dt = lastNanos == 0 ? 1 / 60f : Math.min(1 / 30f, (now - lastNanos) / 1e9f);
            lastNanos = now;
            int n = rowCount();
            for (int i = 0; i < pop.length; i++) {
                pop[i].target = i == focus && i < n ? 1 : 0;
                pop[i].step(dt);
            }
            for (Spring s : knobs) s.step(dt);
            scroll.step(dt);
            long up = SystemClock.uptimeMillis();
            float seconds = (up - startedAt) / 1000f;
            if (up - lastSky >= 100) {
                lastSky = up;
                scene.advance(seconds);
            }
            if (sidebar) {
                // The home screen shows through the window, a little dimmed; the panel is frosted (a flat glass: a
                // translucent window can't read what's under it).
                c.drawRect(0, 0, w, h, sideVeil);
                sidePanel.set(SIDE_L * k, SIDE_T * k, SIDE_R * k, SIDE_B * k);
                sideFill.setColor(dark ? 0xF21E2330 : 0xF2F6F7FA);
                c.drawRoundRect(sidePanel, SIDE_RADIUS * k, SIDE_RADIUS * k, sideFill);
                sideRim.setStyle(Paint.Style.STROKE);
                sideRim.setStrokeWidth(Math.max(1, k));
                sideRim.setColor(dark ? 0x24FFFFFF : 0x8CFFFFFF);
                c.drawRoundRect(sidePanel, SIDE_RADIUS * k, SIDE_RADIUS * k, sideRim);
            } else {
                wallRect.set(0, 0, w, h);
                Bitmap wall = Backdrop.shown != null ? Backdrop.shown : ownWall;
                if (!Backdrop.drawWall(c, wall, wallRect, wallImage, wallVeil, dark)) {
                    scene.drawBackground(c);
                    c.drawRect(0, 0, w, h, tint);
                }
            }
            if (screen == CLEAN) syncClean();
            if (cellsDirty) refreshCells();
            int page = screen * 1000 + section;
            if (page != shownPage) {
                if (shownPage != -1 && !Spring.instant) pageAt = up;   // not on opening: the window brings it in
                shownPage = page;
            }
            float fade = Math.min(1, (up - pageAt) / (float) PAGE_FADE_MS);
            int layer = fade < 1 ? c.saveLayerAlpha(0, 0, w, h, Math.round(255 * fade)) : -1;
            if (!sidebar || screen == MAIN) drawLeftPane(c);
            if (sidebar && screen == MAIN) {
                // the sidebar: the sections alone, a section's rows on their own
            } else if (screen == ABOUT) drawOverview(c, seconds);
            else if (screen == WALLPAPER_PICKER) drawWallpaperPicker(c);
            else if (screen == PIN_PAD) drawPinPad(c, dt);
            else if (screen == SECTION) drawSection(c, seconds);
            else drawPushed(c, seconds);
            if (layer >= 0) c.restoreToCount(layer);
        }

        // MARK: - The left pane: the emblem, the title and the description, then the sections

        /** Section `s`'s symbol; -1 (the root) the gear. */
        private static String emblemSymbol(int s) {
            switch (s) {
                case S_PROFILES: return "lock";
                case S_APPEARANCE: return "sparkles";
                case S_LOCATION: return "partly_cloudy_day";
                case S_SMART_HOME: return "home";
                case S_WELLY: return "mic";
                case S_SYSTEM: return "tv_settings";
                case S_RESET: return "sync";
                case P_APP_LOCK: case P_PINS: return "lock";
                case P_SCREEN_TIME: return "bedtime";
                case P_WIDGETS: case P_NOW: return "apps";
                case P_SAVER: return "screensaver";
                case P_AMBIENCE: return "snowflake";
                case P_GLOW: return "music";
                case P_PHOTOS: return "appearance";
                case P_STARTUP: return "accessibility";
                case P_PICKS: return "live_tv";
                case P_REMOTE: return "smart_button";
                case P_TV_MENU: return "tv";
                case P_ABOUT_TV: return "info";
                case P_TIPS: return "lightbulb";
                case P_CLAUDE: return "sparkles";
                case P_OTHER_TVS: return "tv";
                case P_SEASONS: return "snowflake";
                default: return "settings";
            }
        }

        /** A page's line under its emblem: the section it's in. */
        private String pageDescription(int p) {
            if (p == P_TIPS && screen == SECTION && focus < rows.length && rows[focus] >= R_TIP && rows[focus] < R_TIP + TIP_MAX) {
                String[][] tips = Tips.all();
                int i = rows[focus] - R_TIP;
                if (i < tips.length) return tips[i][1];   // the focused tip's how, under the emblem
            }
            return sectionName(pageParent(p));   // where it is, as a breadcrumb (its footer is already under the list)
        }

        /** What a section holds, in one line under its title; -1 (the root) the whole app. */
        private static String sectionDescription(int s) {
            switch (s) {
                case S_PROFILES: return Ui.tr("Who’s watching, their passcodes and their Dock.");
                case S_APPEARANCE: return Ui.tr("Theme, wallpaper, screensaver and the startup.");
                case S_LOCATION: return Ui.tr("Your city, weather and the Top Shelf’s picks.");
                case S_SMART_HOME: return Ui.tr("The Home tab turns them on and off.");
                case S_WELLY: return Ui.tr("Welly’s brain and what it remembers.");
                case S_SYSTEM: return Ui.tr("Home screen, remote buttons and the TV itself.");
                case S_RESET: return Ui.tr("Start over, or bring back the TV’s own home screen.");
                default: return Ui.tr("Your TV’s home screen and screensaver");
            }
        }

        private static String aboutDescription() {
            return Ui.tr("Which home screen is on, how it compares with the TV’s own, and the latest notices.");
        }

        /** The screen's title: centred at the top (tvOS), or at the top of the Floating Sidebar's panel. */
        private void drawTitle(Canvas c, String text) {
            if (sidebar) Rtl.text(c, text, LIST_X * k, TITLE_BASE * k, paneTitle);
            else Rtl.text(c, text, w / 2f, TITLE_BASE * k, title);
        }

        private StaticLayout descLayout;
        private String descShown;

        private void drawLeftPane(Canvas c) {
            Context ctx = getContext();
            if (screen == WALLPAPER_PICKER) {
                drawWallpaperPreview(c);
            } else {
                // A section shows its symbol; the root the focused row's (About: info), the Floating Sidebar the gear.
                boolean root = screen == MAIN && !sidebar;
                int s = screen == MAIN || screen == ABOUT ? -1 : section;
                String symbol = screen == PIN_PAD ? "lock" : screen == ABOUT || root && focus >= SECTIONS ? "info"
                        : emblemSymbol(root ? focus : s);
                Bitmap face = focusedFace();   // the Picture list: the focused face, as tvOS shows the one you're on
                c.save();
                c.translate((LEFT_CX - EMBLEM / 2) * k, EMBLEM_TOP * k + 10 * k);
                shadow.setColor(0x33000000);
                c.drawPath(emblemPath, shadow);
                c.translate(0, -10 * k);
                if (face != null) {
                    Rtl.bitmap(c, face, 0, 0, null);
                } else {
                    c.drawPath(emblemPath, emblemFill);
                    c.drawPath(emblemPath, emblemSheen);
                }
                c.drawPath(emblemPath, groupRim);
                c.restore();
                if (face == null) Symbols.draw(ctx, c, symbol, LEFT_CX * k, (EMBLEM_TOP + EMBLEM / 2) * k, EMBLEM_SYMBOL * k, primary);
                if (sidebar) Rtl.text(c, s < 0 ? Ui.tr("Settings") : sectionName(s), LEFT_CX * k, 346 * k, title);
                // tvOS: under the picture, a line about what's focused (the root's rows) or open.
                String text = screen == ABOUT || root && focus >= SECTIONS ? aboutDescription()
                        : isPage(s) ? pageDescription(s) : sectionDescription(root ? focus : s);
                int width = Math.round((sidebar ? 540 : 600) * k);
                if (descLayout == null || !text.equals(descShown) || descLayout.getWidth() != width) {
                    descShown = text;
                    descLayout = StaticLayout.Builder.obtain(text, 0, text.length(), describePaint, width)
                            .setAlignment(android.text.Layout.Alignment.ALIGN_CENTER).setMaxLines(sidebar ? 2 : 3)
                            .setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).build();
                }
                c.save();
                c.translate(LEFT_CX * k - width / 2f, (sidebar ? 394 : EMBLEM_TOP + EMBLEM + 72) * k - descLayout.getLineBaseline(0));
                Rtl.layout(c, descLayout);
                c.restore();
            }
            // The Floating Sidebar's sections: the focused one a white capsule lifted 1.04×; the open one a faint one.
            for (int i = 0; sidebar && i < SECTIONS; i++) {
                float top = (PILL_TOP + i * PILL_PITCH) * k, r = PILL_H / 2 * k;
                pillRect.set(LEFT_X * k, top, LEFT_R * k, top + PILL_H * k);
                float f = screen == MAIN ? Ui.clamp(pop[i].value) : 0;
                if (screen != MAIN && i == section) {
                    white.setColor(currentPill);
                    c.drawRoundRect(pillRect, r, r, white);
                }
                int save = c.save();
                if (f > 0.01f) {
                    float sc = 1 + 0.04f * f;
                    c.scale(sc, sc, pillRect.centerX(), pillRect.centerY());
                    pillRect.offset(0, 10 * k * f);
                    shadow.setColor(Ui.alpha(0xFF000000, 0.25f * f));
                    c.drawRoundRect(pillRect, r, r, shadow);
                    pillRect.offset(0, -10 * k * f);
                    white.setColor(Ui.alpha(0xFFFFFFFF, f));
                    c.drawRoundRect(pillRect, r, r, white);
                }
                int ink = blend(primary, INK, f);
                Symbols.draw(ctx, c, emblemSymbol(i), pillRect.left + 44 * k, pillRect.centerY(), 30 * k, ink);
                pillLabel.setColor(ink);
                Rtl.text(c, sectionName(i), pillRect.left + 78 * k, pillRect.centerY() + Ui.halfCap(pillLabel), pillLabel);
                c.restoreToCount(save);
            }
            Rtl.text(c, versionText, LEFT_CX * k, 1036 * k, version);
        }

        // MARK: - The root's right pane: which home screen, the comparison, the picks and the notices

        private String ovHome = "", ovRecs = "", ovCredit = "", ovFooter;
        private final String[] ovMetric = new String[6], ovNotice = new String[2];
        private int ovNotices;
        private static final String[] METRICS = {"homeMs", "memAvailableMB", "homePssMB"};

        /** The root's text, made when the state changes (not per frame). */
        private void refreshOverview() {
            boolean working = busy();
            String busyText = busyText();
            ovHome = fitValue(homeValue(), 620 * k);
            String error = phone ? HomeMode.phoneText() : stalled ? stalledText() : HomeMode.recentError(state);
            if (working && busyText.equals(Ui.tr("Accept “Allow USB debugging?” on the TV (tick “Always allow”)."))) {
                ovFooter = Ui.tr("On the TV: tick “Always allow” and press OK.");
            } else {
                ovFooter = !working && !error.isEmpty() ? error : null;   // the whole message: some say what to do (#14)
            }
            JSONObject metrics = state.optJSONObject("metrics");
            JSONObject a = metrics == null ? null : metrics.optJSONObject(HomeMode.ORIGINAL);
            JSONObject b = metrics == null ? null : metrics.optJSONObject(HomeMode.FREE);
            for (int i = 0; i < METRICS.length; i++) {
                ovMetric[2 * i] = metric(a, METRICS[i]);
                ovMetric[2 * i + 1] = metric(b, METRICS[i]);
            }
            String line;
            String recsError = recs.optString("error");
            int count = recs.optInt("count");
            if (!hasKey) line = Ui.tr("No TMDB key yet: Settings › Location & Media › TMDB Key.");
            else if (recsError.equals(Recs.NO_KNOWN_APPS)) line = Ui.tr("None of the TV’s streaming apps can give picks.");
            else if (recsError.equals(Recs.NO_APPS)) line = Ui.trf("TMDB has none of this TV’s apps in {region}.", "region", Recs.REGION);
            else if (!recsError.isEmpty()) line = Ui.trf("Couldn’t reach TMDB: {error}", "error", Ui.why(recsError));
            else if (count > 0) line = Ui.trf("On · {n} titles from the TV’s apps, 3 new ones every hour.", "n", count);
            else line = Ui.tr("Fetching titles…");
            ovRecs = TextUtils.ellipsize(line, notice, (LIST_R - LIST_X - 2 * INSET) * k, TextUtils.TruncateAt.END).toString();
            ovCredit = Ui.tr("This product uses the TMDB API but is not endorsed or certified by TMDB.")
                    + (Recs.watchmodeKey().isEmpty() ? "" : " " + Ui.tr("Links to the titles by Watchmode."));
            JSONArray notices = state.optJSONArray("notices");
            ovNotices = 0;
            for (int i = 0; notices != null && i < notices.length() && ovNotices < 2; i++) {
                JSONObject o = notices.optJSONObject(i);
                if (o == null) continue;
                String text = ago(o.optLong("at")) + " · " + o.optString("text");
                ovNotice[ovNotices++] = TextUtils.ellipsize(text, notice, (LIST_R - LIST_X - 2 * INSET) * k,
                        TextUtils.TruncateAt.END).toString();
            }
        }

        private void drawOverview(Canvas c, float seconds) {
            float x = (LIST_X + INSET) * k, right = (LIST_R - INSET) * k, row = ROW_H * k;
            drawTitle(c, versionText);
            c.save();
            c.clipRect(0, (CONTENT_TOP - 24) * k, w, h);
            float y = CONTENT_TOP * k;
            // Which home screen; while it switches, its current step with the spinning arc.
            drawContainer(c, y, y + row);
            rowLabel.setColor(primary);
            float base = y + row / 2 + Ui.halfCap(rowLabel);
            Rtl.text(c, Ui.tr("Home Screen"), x, base, rowLabel);
            rowValue.setColor(secondary);
            Rtl.text(c, ovHome, right, base, rowValue);
            if (busy()) {
                spinner.setColor(primary);
                Ui.spinner(c, right - rowValue.measureText(ovHome) - 26 * k, y + row / 2, 12 * k, seconds * 1.3f, spinner);
            }
            y += row;
            if (ovFooter != null) y = drawFooter(c, SLOT_STATUS, ovFooter, y, warnText);
            y += GROUP_GAP * k;

            // Original and Welly, measured the last time each was on.
            y = drawHeader(c, Ui.tr("Comparison"), y);
            float pitch = 48 * k, colA = right - 230 * k;
            drawContainer(c, y, y + 4 * pitch);
            metricValue.setColor(secondary);
            float b = y + pitch / 2 + Ui.halfCap(metricValue);
            Rtl.text(c, Ui.tr("Original TV"), colA, b, metricValue);
            Rtl.text(c, "WellyTV", right, b, metricValue);
            metricValue.setColor(primary);
            metricLabel.setColor(primary);
            for (int i = 0; i < METRICS.length; i++) {
                float top = y + (i + 1) * pitch;
                drawSeparator(c, LIST_X * k, LIST_R * k, top);
                float bb = top + pitch / 2 + Ui.halfCap(metricLabel);
                Rtl.text(c, i == 0 ? Ui.tr("Home button") : i == 1 ? Ui.tr("Free memory") : Ui.tr("Home screen memory"), x, bb, metricLabel);
                Rtl.text(c, ovMetric[2 * i], colA, bb, metricValue);
                Rtl.text(c, ovMetric[2 * i + 1], right, bb, metricValue);
            }
            y += 4 * pitch + GROUP_GAP * k;

            // The Top Shelf's picks, with the credit TMDB asks for.
            y = drawHeader(c, Ui.tr("Recommendations"), y);
            drawContainer(c, y, y + row);
            notice.setColor(primary);
            Rtl.text(c, ovRecs, x, y + row / 2 + Ui.halfCap(notice), notice);
            y = drawFooter(c, SLOT_CREDIT, ovCredit, y + row, footerPaint) + GROUP_GAP * k;

            // How the last switches went.
            y = drawHeader(c, Ui.tr("Notices"), y);
            int shown = Math.max(1, ovNotices);
            drawContainer(c, y, y + shown * row);
            for (int i = 0; i < shown; i++) {
                if (i > 0) drawSeparator(c, LIST_X * k, LIST_R * k, y + i * row);
                Rtl.text(c, ovNotices == 0 ? Ui.tr("None yet.") : ovNotice[i], x, y + i * row + row / 2 + Ui.halfCap(notice), notice);
            }
            c.restore();
        }

        // MARK: - Rows: grouped inset containers, 64 tall, the focused one a white platter (tvOS)

        /** What a row shows at its right: a value, a chevron after it (it opens something), a switch, or a check. */
        private static final int KIND_VALUE = 0, KIND_PUSH = 1, KIND_SWITCH = 2, KIND_CHECK = 3;
        // The rows' text and look, made when something changes (invalidate), never per frame.
        private String[] cellText = new String[0], cellValue = new String[0];
        private int[] cellKind = new int[0];
        /** Clock Colour's list: each choice's colour as a dot before its name (SWATCH_AUTO, SWATCH_GLASS; 0 none). */
        private int[] cellSwatch = new int[0];
        private Bitmap[] cellPicture = new Bitmap[0];   // the Picture list's faces
        /** The Picture list's choices as faces: small for its rows, big for the left pane (made when it opens). */
        private Bitmap[] pickFaces, pickFacesBig;
        private static final int SWATCH_AUTO = 1, SWATCH_GLASS = 2;
        private final Paint swatch = new Paint(Paint.ANTI_ALIAS_FLAG), swatchRing = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF swatchArc = new RectF();
        private boolean[] cellOn = new boolean[0], cellDim = new boolean[0], cellWarn = new boolean[0], cellSpin = new boolean[0];
        private boolean cellsDirty = true;
        private String pushedTitle = "", pushedNote = "", footerA, footerB;
        private int knobKey = -1, rowsVersion;
        // The open section's groups: their kind (G_…), first and last row, and where each part sits (px at 1080p from
        // the top of the content), with the footer's layout.
        private static final int MAX_GROUPS = 8;
        private int groupCount;
        private final int[] groupKind = new int[MAX_GROUPS], gFirst = new int[MAX_GROUPS], gLast = new int[MAX_GROUPS];
        private final float[] gTop = new float[MAX_GROUPS], gBoxTop = new float[MAX_GROUPS], gBoxBottom = new float[MAX_GROUPS],
                gFooterTop = new float[MAX_GROUPS], gEnd = new float[MAX_GROUPS];
        private final StaticLayout[] gFooter = new StaticLayout[MAX_GROUPS];
        private int[] rowGroup = new int[0];
        private float[] rowY = new float[0];
        private float contentH;
        private boolean snapScroll = true;
        // Footers' layouts, kept per slot (a group's, or one of the screens' own) and made again when their text changes.
        private static final int SLOT_A = MAX_GROUPS, SLOT_B = MAX_GROUPS + 1, SLOT_STATUS = MAX_GROUPS + 2,
                SLOT_CREDIT = MAX_GROUPS + 3;
        private final String[] footerTexts = new String[MAX_GROUPS + 4];
        private final StaticLayout[] footers = new StaticLayout[MAX_GROUPS + 4];
        private final java.util.HashMap<String, String> uppers = new java.util.HashMap<>();
        private int uppersGeneration = -1;

        /** `text` in capitals, as the group headers show it (made once per language). */
        private String upper(String text) {
            if (uppersGeneration != Ui.generation) {
                uppers.clear();
                uppersGeneration = Ui.generation;
            }
            String u = uppers.get(text);
            if (u == null) {
                u = text.toUpperCase(Ui.locale());
                uppers.put(text, u);
            }
            return u;
        }

        /** A group's uppercase header with its top at `y` (px); returns where the group's container starts. */
        private float drawHeader(Canvas c, String text, float y) {
            Rtl.text(c, upper(text), (LIST_X + INSET) * k, y + 30 * k, header);
            return y + HEADER_H * k;
        }

        /** A grouped container: continuous corners, the theme's glass and a 1 px rim. */
        private void drawBox(Canvas c, float left, float right, float top, float bottom) {
            if (!sidebar) return;   // tvOS: flat rows over the blurred wallpaper; only the panel's groups are boxed
            Corners.continuous(boxPath, right - left, bottom - top, RADIUS * k);
            c.save();
            c.translate(left, top);
            c.drawPath(boxPath, groupFill);
            c.drawPath(boxPath, groupRim);
            c.restore();
        }

        private void drawContainer(Canvas c, float top, float bottom) {
            drawBox(c, LIST_X * k, LIST_R * k, top, bottom);
        }

        /** The 1 px line between two rows, inset 24 px from both sides. */
        private void drawSeparator(Canvas c, float left, float right, float y) {
            if (!sidebar) return;
            float hair = Math.max(1, k);
            c.drawRect(left + 24 * k, y - hair / 2, right - 24 * k, y + hair / 2, separator);
        }

        /** The focused row's white platter, 1.02× with its shadow (`f`: how focused). */
        private void drawPlatter(Canvas c, float left, float right, float top, float f) {
            float s = 1 + 0.02f * f, cx = (left + right) / 2, cy = top + ROW_H * k / 2;
            float hw = (right - left) * s / 2, hh = ROW_H * k * s / 2, r = RADIUS * k * s;
            tmp.set(cx - hw, cy - hh + 10 * k * f, cx + hw, cy + hh + 10 * k * f);
            shadow.setColor(Ui.alpha(0xFF000000, 0.25f * f));
            c.drawRoundRect(tmp, r, r, shadow);
            tmp.offset(0, -10 * k * f);
            white.setColor(Ui.alpha(0xFFFFFFFF, f));
            c.drawRoundRect(tmp, r, r, white);
        }

        /** A footer under a group, wrapped (its layout is kept in `slot`); returns the y under it. */
        private float drawFooter(Canvas c, int slot, String text, float y, TextPaint paint) {
            StaticLayout l = footer(slot, text, paint);
            float top = y + FOOTER_GAP * k;
            c.save();
            c.translate((LIST_X + INSET) * k, top);
            Rtl.layout(c, l);
            c.restore();
            return top + l.getHeight();
        }

        private StaticLayout footer(int slot, String text, TextPaint paint) {
            int width = Math.round((LIST_R - LIST_X - 2 * INSET) * k);
            StaticLayout l = footers[slot];
            if (l == null || !text.equals(footerTexts[slot]) || l.getWidth() != width) {
                footerTexts[slot] = text;
                l = StaticLayout.Builder.obtain(text, 0, text.length(), paint, width).setMaxLines(5)
                        .setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).setLineSpacing(4 * k, 1).build();
                footers[slot] = l;
            }
            return l;
        }

        private float focusOf(int i) {
            return i < pop.length ? Ui.clamp(pop[i].value) : 0;
        }

        private Spring knob(int i) {
            return knobs[Math.min(i, knobs.length - 1)];
        }

        /** The switches' knobs head for their values; a list that just came in starts with them there. */
        private void aimKnobs(int n, int key) {
            boolean fresh = key != knobKey;
            knobKey = key;
            for (int i = 0; i < n; i++) {
                if (cellKind[i] != KIND_SWITCH) continue;
                float on = cellOn[i] ? 1 : 0;
                if (fresh) knob(i).snap(on); else knob(i).target = on;
            }
        }

        /** One row's content between `left` and `right` with its top at `top` (px); `f`: how focused. */
        private void drawCell(Canvas c, int i, float left, float right, float top, float f, float seconds) {
            Context ctx = getContext();
            float cy = top + ROW_H * k / 2;
            int save = c.save();
            if (f > 0.01f) {
                float s = 1 + 0.02f * f;
                c.scale(s, s, (left + right) / 2, cy);
            }
            boolean dim = cellDim[i];
            rowLabel.setColor(dim ? blend(Ui.alpha(primary, 0.45f), 0x731C1C1E, f) : blend(primary, INK, f));
            float base = cy + Ui.halfCap(rowLabel), x = left + INSET * k, r = right - INSET * k;
            if (screen == SECTION && rows[i] == R_PROFILE && avatar != null) {   // who's here: their avatar first
                Rtl.bitmap(c, avatar, x, cy - avatar.getHeight() / 2f, null);
                x += avatar.getWidth() + 18 * k;
            }
            if (cellSwatch[i] != 0) {
                drawSwatch(c, cellSwatch[i], x + 17 * k, cy, 17 * k);
                x += 52 * k;
            }
            if (cellPicture[i] != null) {
                Rtl.bitmap(c, cellPicture[i], x, cy - cellPicture[i].getHeight() / 2f, null);
                x += cellPicture[i].getWidth() + 18 * k;
            }
            Rtl.text(c, cellText[i], x, base, rowLabel);
            switch (cellKind[i]) {
                case KIND_SWITCH:
                    r = drawSwitch(c, i, r, cy, f) - 20 * k;
                    break;
                case KIND_PUSH: {
                    float cw = Symbols.width(ctx, "chevron_right", 22 * k);
                    Symbols.draw(ctx, c, "chevron_right", r - cw / 2, cy, 22 * k, blend(tertiary, 0x4D3C3C43, f));
                    r -= cw + 14 * k;
                    break;
                }
                case KIND_CHECK: {   // the check's place stays empty on the others, so their values line up
                    float cw = Symbols.width(ctx, "check", 26 * k);
                    if (cellOn[i]) Symbols.draw(ctx, c, "check", r - cw / 2, cy, 26 * k, blend(primary, INK, f));
                    r -= cw + 16 * k;
                    break;
                }
                default:
                    break;
            }
            if (!cellValue[i].isEmpty()) {
                rowValue.setColor(cellWarn[i] ? blend(warnColor, 0xFFB25000, f)
                        : dim ? blend(tertiary, 0x4D3C3C43, f) : blend(secondary, 0x993C3C43, f));
                Rtl.text(c, cellValue[i], r, base, rowValue);
                if (cellSpin[i]) {
                    spinner.setColor(blend(primary, INK, f));
                    Ui.spinner(c, r - rowValue.measureText(cellValue[i]) - 26 * k, cy, 12 * k, seconds * 1.3f, spinner);
                }
            }
            c.restoreToCount(save);
        }

        /** A colour dot, as the iPhone's clock colours: "Matches the Photo" is four soft colours, the glass a frosted ring. */
        private void drawSwatch(Canvas c, int color, float cx, float cy, float r) {
            swatchArc.set(cx - r, cy - r, cx + r, cy + r);
            swatch.setStyle(Paint.Style.FILL);
            if (color == SWATCH_AUTO) {
                for (int q = 0; q < 4; q++) {
                    swatch.setColor(ClockInk.COLORS[3 + q]);
                    c.drawArc(swatchArc, -90 + q * 90, 90, true, swatch);
                }
            } else {
                swatch.setColor(color == SWATCH_GLASS ? 0x3390A8C0 : color);
                c.drawCircle(cx, cy, r, swatch);
            }
            swatchRing.setStyle(Paint.Style.STROKE);
            swatchRing.setStrokeWidth(2 * k);
            swatchRing.setColor(0x40000000);
            c.drawCircle(cx, cy, r, swatchRing);
        }

        /** A tvOS switch (64 × 38, green when on) ending at `right`; returns its left edge. */
        private float drawSwitch(Canvas c, int i, float right, float cy, float f) {
            float v = Ui.clamp(knob(i).value), tw = 64 * k, th = 38 * k, left = right - tw;
            switchRect.set(left, cy - th / 2, right, cy + th / 2);
            track.setColor(blend(blend(trackOff, 0x29787880, f), GREEN, v));
            c.drawRoundRect(switchRect, th / 2, th / 2, track);
            float r = 17 * k, x = left + 2 * k + r + v * (tw - 4 * k - 2 * r);
            c.drawCircle(x, cy + 1.5f * k, r, knobShadow);
            c.drawCircle(x, cy, r, knob);
            return left;
        }

        // MARK: - A section: its groups, scrolled so the focused row shows

        /** Where each group and row sits, and the footers' layouts: after the rows or a footer's text changed. */
        private void layoutSection() {
            if (footerPaint == null) return;
            if (rowY.length != rows.length) rowY = new float[rows.length];
            float y = 0;
            int r = 0;
            for (int g = 0; g < groupCount; g++) {
                if (g > 0) y += GROUP_GAP;
                gTop[g] = y;
                if (groupHeader(groupKind[g]) != null) y += HEADER_H;
                gBoxTop[g] = y;
                gFirst[g] = r;
                while (r < rows.length && rowGroup[r] == g) {
                    rowY[r++] = y;
                    y += ROW_H;
                }
                gLast[g] = r - 1;
                gBoxBottom[g] = y;
                String text = groupFooter(groupKind[g]);
                gFooter[g] = text == null ? null : footer(g, text, footerPaint);
                if (gFooter[g] != null) {
                    y += FOOTER_GAP;
                    gFooterTop[g] = y;
                    y += gFooter[g].getHeight() / k;
                }
                gEnd[g] = y;
            }
            contentH = y;
        }

        /** Scrolls only as far as needed to show the focused row (its group's header with the first, its footer with the last). */
        private void scrollToFocus(boolean snap) {
            if (focus < 0 || focus >= rowY.length || rowGroup.length != rowY.length) return;
            float view = CONTENT_BOTTOM - CONTENT_TOP;
            int g = rowGroup[focus];
            float top = focus == gFirst[g] ? gTop[g] : rowY[focus];
            float bottom = focus == gLast[g] ? gEnd[g] : rowY[focus] + ROW_H;
            float t = scroll.target;
            if (bottom - t > view) t = bottom - view;
            if (top < t) t = top;
            t = Math.max(0, Math.min(t, Math.max(0, contentH - view)));
            if (snap) scroll.snap(t); else scroll.target = t;
        }

        private void drawSection(Canvas c, float seconds) {
            drawTitle(c, pushedTitle);
            scrollToFocus(snapScroll);
            snapScroll = false;
            int n = Math.min(rows.length, cellText.length);
            aimKnobs(n, SECTION | section << 4 | rowsVersion << 8);
            float origin = (CONTENT_TOP - scroll.value) * k, viewTop = (CONTENT_TOP - 30) * k, left = LIST_X * k, right = LIST_R * k;
            c.save();
            c.clipRect(0, viewTop, w, h);   // the rows pass under the title
            for (int g = 0; g < groupCount; g++) {
                float top = origin + gTop[g] * k;
                if (top > h || origin + gEnd[g] * k < viewTop) continue;
                String header = groupHeader(groupKind[g]);
                int fade = fadeUnder(c, top, viewTop);
                if (header != null) drawHeader(c, header, top);
                if (fade >= 0) c.restoreToCount(fade);
                drawContainer(c, origin + gBoxTop[g] * k, origin + gBoxBottom[g] * k);
                for (int r = gFirst[g]; r < gLast[g]; r++) drawSeparator(c, left, right, origin + (rowY[r] + ROW_H) * k);
                if (gFooter[g] != null) {
                    float ft = origin + gFooterTop[g] * k;
                    fade = fadeUnder(c, ft, viewTop);
                    c.save();
                    c.translate((LIST_X + INSET) * k, ft);
                    Rtl.layout(c, gFooter[g]);
                    c.restore();
                    if (fade >= 0) c.restoreToCount(fade);
                }
            }
            for (int i = 0; i < n; i++) {
                float f = focusOf(i);
                if (f > 0.01f) drawPlatter(c, left, right, origin + rowY[i] * k, f);
            }
            for (int i = 0; i < n; i++) {
                float top = origin + rowY[i] * k;
                if (top > h || top + ROW_H * k < viewTop) continue;
                int fade = fadeUnder(c, top, viewTop);
                drawCell(c, i, left, right, top, focusOf(i), seconds);
                if (fade >= 0) c.restoreToCount(fade);
            }
            c.restore();
        }

        /**
         * A row passing under the title fades out (tvOS) instead of being cut: a layer at its alpha while its top is
         * within a row of the list's top edge; returns the save to restore, or -1 when it's fully shown.
         */
        private int fadeUnder(Canvas c, float top, float viewTop) {
            float a = Ui.clamp((top - viewTop + ROW_H * k * 0.25f) / (ROW_H * k));
            if (a >= 1) return -1;
            return c.saveLayerAlpha(0, viewTop, w, top + ROW_H * k * 2, Math.round(a * 255));
        }

        // MARK: - The lists a row opens: one group, nine rows at a time

        private void drawPushed(Canvas c, float seconds) {
            drawTitle(c, pushedTitle);
            float top = CONTENT_TOP * k, left = LIST_X * k, right = LIST_R * k, row = ROW_H * k;
            if (screen == CLEAN && cleanPlanAt < 0) {   // the first plan isn't here yet
                drawContainer(c, top, top + row);
                rowLabel.setColor(primary);
                Rtl.text(c, pushedNote, left + INSET * k, top + row / 2 + Ui.halfCap(rowLabel), rowLabel);
                spinner.setColor(primary);
                Ui.spinner(c, right - (INSET + 12) * k, top + row / 2, 12 * k, seconds * 1.3f, spinner);
                return;
            }
            if (screen == CLEAN && cleanRowIds.length == 0) {
                drawFooter(c, SLOT_A, pushedNote, top - FOOTER_GAP * k, footerPaint);
                return;
            }
            int n = Math.min(rowCount(), cellText.length);
            aimKnobs(n, screen | (pickFor & 0xFF) << 4 | pickScroll << 12 | rowsVersion << 20);
            float bottom = top + n * row;
            if (n > 0) {
                drawContainer(c, top, bottom);
                for (int i = 1; i < n; i++) drawSeparator(c, left, right, top + i * row);
                for (int i = 0; i < n; i++) {
                    float f = focusOf(i);
                    if (f > 0.01f) drawPlatter(c, left, right, top + i * row, f);
                }
                for (int i = 0; i < n; i++) drawCell(c, i, left, right, top + i * row, focusOf(i), seconds);
            }
            float y = bottom;
            if (scrolling() && pickScroll + n < listSize()) {   // more below: the list goes on
                Symbols.draw(getContext(), c, "chevron_down", (left + right) / 2, y + 22 * k, 22 * k, tertiary);
                y += 30 * k;
            }
            if (footerA != null) y = drawFooter(c, SLOT_A, footerA, y, screen == MAIN || screen == TMDB_KEY && keyStatusError ? warnText : footerPaint);
            if (footerB != null) y = drawFooter(c, SLOT_B, footerB, y, footerPaint);
            if (screen == TMDB_KEY) drawKeyCode(c, y + 26 * k);
        }

        /** The code with the steps beside it, and the address under it for a phone without a camera. */
        private void drawKeyCode(Canvas c, float top) {
            float x = (LIST_X + INSET) * k, below = top + QR_SIDE * k;
            Bitmap qr = keyQr;
            if (qr != null) {
                int n = qr.getWidth();
                float side = Math.max(1, (int) (QR_SIDE * k / n)) * n;   // whole pixels per module
                keyQrRect.set(x, top, x + side, top + side);
                Rtl.bitmap(c, qr, null, keyQrRect, qrPaint);
            }
            if (keySteps != null) {
                c.save();
                c.translate(x + (QR_SIDE + 40) * k, top);
                Rtl.layout(c, keySteps);
                c.restore();
                below = Math.max(below, top + keySteps.getHeight());
            }
            KeyPage page = keyPage;
            String url = page != null ? page.url : keyPhone && keyQr != null ? keyUrl : null;
            if (url != null) {
                Rtl.text(c, Ui.tr("No camera? On a phone on the same network, open:"), x, below + 44 * k, footerPaint);
                Rtl.text(c, url, x, below + 80 * k, footerPaint);
            }
        }

        /** The value cut to `width` px (it keeps the start). */
        private String fitValue(String value, float width) {
            if (rowValue.measureText(value) <= width) return value;
            measure.set(rowValue);
            return TextUtils.ellipsize(value, measure, Math.max(0, width), TextUtils.TruncateAt.END).toString();
        }

        /** The labels and values cut to fit their row, around what sits at its right. */
        private void fitCells(int n) {
            float width = (LIST_R - LIST_X - 2 * INSET) * k;
            for (int i = 0; i < n; i++) {
                float accessory = cellKind[i] == KIND_SWITCH ? 84 * k : cellKind[i] == KIND_VALUE ? 0 : 42 * k;
                float lead = screen == SECTION && rows[i] == R_PROFILE && avatar != null ? avatar.getWidth() + 18 * k : 0;
                float labelMax = (cellValue[i].isEmpty() ? width - accessory : width * 0.62f) - lead;
                if (rowLabel.measureText(cellText[i]) > labelMax) {
                    measure.set(rowLabel);
                    cellText[i] = TextUtils.ellipsize(cellText[i], measure, labelMax, TextUtils.TruncateAt.END).toString();
                }
                float valueMax = width - accessory - lead - rowLabel.measureText(cellText[i]) - 32 * k - (cellSpin[i] ? 44 * k : 0);
                if (!cellValue[i].isEmpty()) cellValue[i] = fitValue(cellValue[i], valueMax);
            }
        }

        /** Makes the current screen's rows (text, kind, state) and its footers: after a change, never per frame. */
        private void refreshCells() {
            cellsDirty = false;
            if (rowLabel == null) return;   // before the first size
            if (screen == MAIN && sidebar || screen == ABOUT) {
                refreshOverview();
                return;
            }
            if (screen == PIN_PAD) {
                pinTitleText = pinTitle();
                pinReasonText = pinReason();
                return;
            }
            if (screen == WALLPAPER_PICKER) return;
            int n = screen == SECTION ? rows.length : rowCount();
            if (cellText.length != n) {
                cellText = new String[n];
                cellValue = new String[n];
                cellKind = new int[n];
                cellSwatch = new int[n];
                cellPicture = new Bitmap[n];
                cellOn = new boolean[n];
                cellDim = new boolean[n];
                cellWarn = new boolean[n];
                cellSpin = new boolean[n];
            }
            for (int i = 0; i < n; i++) {
                cellText[i] = cellValue[i] = "";
                cellKind[i] = KIND_VALUE;
                cellOn[i] = cellDim[i] = cellWarn[i] = cellSpin[i] = false;
                cellSwatch[i] = 0;
                cellPicture[i] = null;
            }
            footerA = footerB = null;
            Context c = getContext();
            switch (screen) {
                case MAIN:   // tvOS: the sections as rows, then About; a switch's trouble under them
                    refreshOverview();
                    for (int i = 0; i < n; i++) {
                        cellText[i] = i < SECTIONS ? sectionName(i) : Ui.tr("About");
                        cellValue[i] = i < SECTIONS ? mainValue(i) : "";
                        cellKind[i] = KIND_PUSH;
                        cellSpin[i] = i == S_SYSTEM && busy();
                    }
                    pushedTitle = Ui.tr("Settings");
                    footerA = ovFooter;
                    break;
                case SECTION:
                    for (int i = 0; i < n; i++) {
                        int id = rows[i];
                        cellText[i] = rowName(id);
                        if (unavailable(i) != null) {
                            cellDim[i] = true;
                            cellValue[i] = Ui.tr("Unavailable");
                            continue;
                        }
                        if (isSwitch(id)) {
                            cellKind[i] = KIND_SWITCH;
                            cellOn[i] = switchOn(id);
                        } else {
                            cellValue[i] = rowState(id);
                            cellKind[i] = opens(id) || (keyOf(id) != null && may(keyOf(id).access))
                                    ? KIND_PUSH : KIND_VALUE;
                        }
                        cellSpin[i] = id == R_HOME && busy();
                    }
                    pushedTitle = sectionName(section);
                    layoutSection();
                    break;
                case HOME_CHOICE: {
                    int current = freeActive() ? 0 : 1;
                    cellText[0] = "WellyTV";
                    cellValue[0] = Ui.tr("No ads, with the new screensaver");
                    cellText[1] = Ui.tr("Original TV");
                    cellValue[1] = Ui.tr("The TV’s factory home screen");
                    for (int i = 0; i < 2; i++) {
                        cellKind[i] = KIND_CHECK;
                        cellOn[i] = i == current;
                    }
                    pushedTitle = Ui.tr("Home Screen");
                    footerA = Ui.tr("Switching takes a few seconds; the screen blinks while it measures.");
                    footerB = Ui.tr("Original TV asks for the manager’s passcode.");
                    break;
                }
                case REMOTE_KEYS: {
                    String[] labels = keyLabels(), values = keyValues();
                    for (int i = 0; i < n; i++) {
                        int at = pickScroll + i;
                        cellText[i] = labels[at];
                        if (unavailable(i) != null) {
                            cellDim[i] = true;
                            cellValue[i] = Ui.tr("Unavailable");
                        } else {
                            cellValue[i] = values[at];
                            cellKind[i] = KIND_PUSH;
                        }
                    }
                    pushedTitle = Ui.tr("Remote Buttons");
                    footerA = remoteNote();
                    // No key service on this TV (RemoteKeys.FILTER_SAFE): inside other apps the buttons do nothing.
                    if (!RemoteKeys.FILTER_SAFE) footerB = Ui.tr("On this TV they work on WellyTV’s home screen only.");
                    else if (RemoteKeys.doublePress()) footerB = Ui.tr("Pressed twice or held: a second or a third app.");
                    break;
                }
                case POWER: {
                    int[] ids = powerRows();
                    String[] labels = powerLabels(), values = powerValues();
                    for (int i = 0; i < n && i < ids.length; i++) {
                        cellText[i] = labels[i];
                        if (unavailable(i) != null) {
                            cellDim[i] = true;
                            cellValue[i] = Ui.tr("Unavailable");
                        } else if (ids[i] == P_SHOW) {
                            cellKind[i] = KIND_SWITCH;
                            cellOn[i] = Prefs.sleepShown();
                        } else {
                            cellValue[i] = values[i];
                            cellKind[i] = KIND_PUSH;
                        }
                    }
                    pushedTitle = Ui.tr("Sleep Timer");
                    break;
                }
                case TMDB_KEY:
                    for (int i = 0; i < n; i++) {
                        cellText[i] = keyLabel(keyRowIds[i]);
                        cellKind[i] = KIND_PUSH;
                        if (keyRowIds[i] == K_PHONE_TOGGLE) {
                            cellKind[i] = KIND_SWITCH;
                            cellOn[i] = PhoneRemote.secret(getContext()) != null;
                        }
                    }
                    pushedTitle = keyPhone ? Ui.tr("Phone Remote") : keyKind.title();
                    footerA = keyStatus;
                    footerB = keyPurpose;
                    break;
                case PICK_FROM:
                    for (int i = 0; i < n; i++) {
                        String[] service = services.get(pickScroll + i);
                        cellText[i] = service[1];
                        cellKind[i] = KIND_SWITCH;
                        cellOn[i] = serviceOn(service[0]);
                    }
                    if (lockList) {   // the same switches list, for App Lock's apps
                        boolean kids = AppLock.kids(getContext());
                        pushedTitle = kids ? Ui.tr("Allowed Apps") : Ui.tr("Locked Apps");
                        footerA = kids ? Ui.tr("Choose the apps this profile can use.") : Ui.tr("Choose apps that ask for a passcode.");
                        break;
                    }
                    pushedTitle = Ui.tr("Picks from");
                    footerA = services.isEmpty() ? Ui.tr("No streaming apps on this TV.")
                            : Ui.tr("Titles from a service that is off are left out of the picks.");
                    break;
                case PICKER:
                    for (int i = 0; i < n; i++) {
                        int at = pickScroll + i;
                        cellText[i] = pickLabels.get(at);
                        if (pickFor == PICK_ENUM && enumRow == R_CLOCK_COLOR && at < choices.size()) {
                            String v = choices.get(at)[0];
                            cellSwatch[i] = ClockInk.AUTO.equals(v) ? SWATCH_AUTO : ClockInk.GLASS.equals(v) ? SWATCH_GLASS : ClockInk.preset(v);
                        }
                        if (pickFor == PICK_ENUM && enumRow == R_CHARACTER && pickFaces != null && at < pickFaces.length) cellPicture[i] = pickFaces[at];
                        if (unavailable(i) != null) {
                            cellDim[i] = true;
                            cellValue[i] = Ui.tr("Unavailable");
                        } else {
                            cellKind[i] = KIND_CHECK;
                            cellOn[i] = at == pickCurrent;
                        }
                    }
                    pushedTitle = pickFor == PICK_CITY ? Ui.tr("City") : pickFor == PICK_LANGUAGE ? Ui.tr("Language")
                            : pickFor == PICK_SLEEP ? Ui.tr("Sleep Timer") : pickFor == PICK_PLACE ? Ui.tr("Position")
                            : pickFor == PICK_ENUM ? rowName(enumRow) : keyLabels()[pickFor - 1];
                    if (pickFor == PICK_ENUM) {
                        footerA = enumRow == R_SAVER_STYLE ? groupFooter(G_SAVER)
                                : enumRow >= R_OTHER && enumRow < R_COIN ? groupFooter(G_PINS) : null;
                    }
                    break;
                case SHELF_EDIT: {
                    for (int i = 0; i < n; i++) {
                        String[] app = shelfRows.get(pickScroll + i);
                        int place = shelfOrder.indexOf(app[0]);
                        cellText[i] = app[1];
                        if (unavailable(i) != null) {
                            cellDim[i] = true;
                            cellValue[i] = Ui.tr("Unavailable");
                        } else {
                            cellKind[i] = KIND_CHECK;
                            cellOn[i] = place >= 0;
                            cellValue[i] = place >= 0 ? "#" + (place + 1) : Ui.tr("shelf|Off");
                        }
                    }
                    pushedTitle = editingTop ? Ui.tr("Top Buttons") : Ui.tr("Dock");
                    // How to move one is the only way to know it can move: this footer stays.
                    int max = HomeApps.maxShelf(c);
                    footerA = editingTop ? Ui.tr("OK adds or removes a button. ← → change the order.")
                            : max == Integer.MAX_VALUE ? Ui.tr("OK adds or removes an app. ← → change the order.")
                            : Ui.trf("OK adds or removes (up to {n}). ← → change the order.", "n", max);
                    if (!editingTop && HomeApps.lowRam(c)) footerB = Ui.tr("This TV has little memory, so the Dock holds fewer apps.");
                    break;
                }
                case CLEAN: {
                    pushedTitle = Ui.tr("Clean Up This TV");
                    if (cleanPlanAt < 0) {
                        pushedNote = fitValue(busyText().isEmpty() ? Ui.tr("Reading this TV’s apps…") : busyText(), 900 * k);
                        break;
                    }
                    if (cleanRowIds.length == 0) {
                        pushedNote = !cleanError.isEmpty() ? cleanError : Ui.tr("Nothing on this TV is on its list: it’s already clean.");
                        break;
                    }
                    cleanCache();
                    boolean waiting = busy();
                    for (int i = 0; i < n; i++) {
                        int id = cleanRowIds[pickScroll + i];
                        boolean safe = id < 0 || cleanItem(id).optInt("w") == Debloat.SAFE;
                        cellText[i] = cleanLabels[pickScroll + i];
                        cellValue[i] = cleanValues[pickScroll + i];
                        cellKind[i] = KIND_CHECK;
                        cellOn[i] = id >= 0 && cleanOff.contains(cleanItem(id).optString("p"));
                        cellDim[i] = !safe || waiting;
                    }
                    // What the focused row means (why one stays on), and whose list it is.
                    int pos = pickScroll + focus;
                    footerA = busy() ? (busyText().isEmpty() ? Ui.tr("Starting…") : busyText())
                            : pos < cleanRowIds.length ? cleanHint(cleanRowIds[pos]) : null;
                    footerB = cleanFrom.isEmpty() ? null : cleanFrom;
                    break;
                }
                default:
                    break;
            }
            fitCells(n);
        }

        /** Remote Buttons' footer: which of the remote's buttons stay the TV's. */
        private static String remoteNote() {
            return RemoteKeys.VESTEL ? Ui.tr("YouTube, Prime Video and Google Play: the TV itself controls those buttons.")
                    : RemoteKeys.KTC ? Ui.tr("Netflix, YouTube and Prime Video: the TV itself controls those buttons.")
                    : RemoteKeys.SONY ? Ui.tr("Sony default: the button opens what it always did.")
                    : RemoteKeys.FORMOVIE || RemoteKeys.JVC_SKYWORTH ? Ui.tr("The other buttons: the TV itself controls them.")
                    : RemoteKeys.XIAOMI ? Ui.tr("Xiaomi default: the button opens what it always did.")
                    : RemoteKeys.HISENSE ? Ui.tr("Netflix: the TV itself controls that button.")
                    : RemoteKeys.GOOGLE_STREAMER ? Ui.tr("The other buttons: the TV itself controls them.")
                    : RemoteKeys.supported() ? Ui.tr("Disney and Globoplay: the TV itself controls those buttons.")
                    : Ui.tr("TCL remote buttons: on this TV they work as always.");
        }

        private static int blend(int a, int b, float f) {
            int aa = a >>> 24, ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
            int ba = b >>> 24, br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
            return (Math.round(aa + (ba - aa) * f) << 24) | (Math.round(ar + (br - ar) * f) << 16)
                    | (Math.round(ag + (bg - ag) * f) << 8) | Math.round(ab + (bb - ab) * f);
        }

        private static String metric(JSONObject m, String key) {
            if (m == null || !m.has(key)) return "—";
            long v = m.optLong(key);
            if (key.equals("homeMs")) return Ui.trf("{n} ms", "n", v);
            if (key.equals("memAvailableMB") && v >= 1024) return Ui.trf("{n} GB", "n", String.format(Ui.locale(), "%.2f", v / 1024.0));
            return Ui.trf("{n} MB", "n", v);
        }

        private static String ago(long at) {
            long minutes = Math.max(0, (System.currentTimeMillis() - at) / 60_000);
            if (minutes < 1) return Ui.tr("now");
            if (minutes < 60) return Ui.trf("{n} min ago", "n", minutes);
            if (minutes < 48 * 60) return Ui.trf("{n} h ago", "n", minutes / 60);
            return Ui.plural("plural|one:{n} day ago|other:{n} days ago", minutes / 1440);
        }

        /** The TV's IPv4 address on its network, or "Not connected". */
        private static String ipAddress(Context c) {
            android.net.ConnectivityManager cm = c.getSystemService(android.net.ConnectivityManager.class);
            android.net.LinkProperties lp = cm == null ? null : cm.getLinkProperties(cm.getActiveNetwork());
            if (lp != null) {
                for (android.net.LinkAddress la : lp.getLinkAddresses()) {
                    if (la.getAddress() instanceof java.net.Inet4Address) return la.getAddress().getHostAddress();
                }
            }
            return Ui.tr("Not connected");
        }

        private static String versionName(Context c) {
            try {
                return "WellyTV " + c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
            } catch (android.content.pm.PackageManager.NameNotFoundException e) {
                return "WellyTV";
            }
        }

        /**
         * Every key, with the home screen's sounds as tvOS has them: the tick when the focus (or the screen) moves, the
         * select click when OK opens a row (a switch plays its own on or off), the tick on Back.
         */
        boolean onKey(KeyEvent e) {
            boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
            int code = e.getKeyCode();
            long before = where();
            boolean okRow = !down && okDown && screen == SECTION && focus < rows.length && !isSwitch(rows[focus]);
            boolean handled = keyOn(e);
            Click k = Click.current();
            if (k != null && handled) {
                boolean arrow = code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
                        || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT;
                boolean ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER;
                if (down && arrow && where() != before) k.move();
                else if (!down && ok && (okRow || (screen != SECTION && where() != before))) k.open();
                else if (!down && code == KeyEvent.KEYCODE_BACK && where() != before) k.move();
            }
            return handled;
        }

        /** Where the focus is (screen, row, scroll), to tell whether a key moved it. */
        private long where() {
            return ((long) screen << 40) | ((long) (focus & 0xFFFFF) << 20) | (pickScroll & 0xFFFFF);
        }

        private boolean keyOn(KeyEvent e) {
            boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
            if (screen == PIN_PAD && pinKey(e, down)) return true;
            switch (e.getKeyCode()) {
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (down && screen == WALLPAPER_PICKER) { moveWallpaper(-1); return true; }
                    if (down && focus > 0) focus--;
                    else if (down && scrolling() && pickScroll > 0) pickScroll--;
                    invalidate();
                    spoken.focusMoved();
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (down && screen == WALLPAPER_PICKER) { moveWallpaper(1); return true; }
                    if (down && focus < rowCount() - 1) focus++;
                    else if (down && scrolling() && pickScroll + rowCount() < listSize()) pickScroll++;
                    invalidate();
                    spoken.focusMoved();
                    return true;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                case KeyEvent.KEYCODE_DPAD_RIGHT: {
                    boolean right = e.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT;
                    if (down && screen == WALLPAPER_PICKER) {
                        wallpaperPicker.optionsPane(right);
                        cacheWallpaperLabels();
                        focus = wallpaperPicker.draw().optionsPane ? wallpaperPicker.draw().option : wallpaperPicker.draw().category;
                        invalidate();
                        spoken.focusMoved();
                        return true;
                    }
                    if (down && screen == SHELF_EDIT) {
                        moveShelfApp(right ? 1 : -1);   // the Dock's order: its footer says so
                    } else if (down && sidebar && screen == MAIN && right) {
                        openSection(focus, -1);   // → into the section's rows, as OK
                        for (Spring s : pop) s.snap(0);
                    } else if (down && sidebar && screen != MAIN && !right) {
                        toSidebar();
                    }
                    whyRows = null;   // a value or the rows' order changed: what each row needs may have too
                    invalidate();
                    spoken.focusMoved();
                    return true;
                }
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                    if (down) {
                        if (e.getRepeatCount() == 0) okDown = true;
                    } else {
                        if (okDown && !e.isCanceled() && spoken.keyClick()) {
                            activate();
                            whyRows = null;   // the same after OK
                        }
                        okDown = false;
                    }
                    return true;
                case KeyEvent.KEYCODE_BACK:
                    if (screen == MAIN) return false;   // leaves the settings
                    if (down) {
                        if (e.getRepeatCount() == 0) backDown = true;
                    } else {
                        if (backDown && !e.isCanceled()) {
                            if (screen == WALLPAPER_PICKER) {
                                wallpaperPicker.back();
                                openSection(S_APPEARANCE, R_WALLPAPER);
                            } else if (screen == PICKER && pickFor == PICK_ENUM) {
                                openSection(section, enumRow);
                            } else if (screen == PICKER && pickFor <= PICK_SLEEP) {
                                focus = powerFocus(pickFor == PICK_SLEEP ? P_SLEEP : P_WHERE);
                                pickScroll = 0;   // the picker's scroll isn't this short list's
                                screen = POWER;
                            } else if (screen == PICKER && pickFor == PICK_CITY) {
                                openSection(S_LOCATION, R_CITY);
                            } else if (screen == PICKER && pickFor == PICK_LANGUAGE) {
                                openSection(S_SYSTEM, R_LANGUAGE);
                            } else if (screen == PICKER) {
                                focusKeyRow(pickFor - 1);
                            } else if (screen == HOME_CHOICE) {
                                openSection(S_SYSTEM, R_HOME);
                            } else if (screen == SHELF_EDIT) {
                                openSection(editingTop ? S_SYSTEM : shelfSection, editingTop ? R_TOP_BUTTONS : R_DOCK);
                            } else if (screen == REMOTE_KEYS) {
                                openSection(S_SYSTEM, R_REMOTE);
                            } else if (screen == CLEAN) {
                                openSection(S_SYSTEM, R_CLEAN);
                            } else if (screen == TMDB_KEY && keyPhone) {
                                stopKeyPage();
                                handler.removeCallbacks(phonePoll);
                                openSection(S_SYSTEM, R_PHONE_REMOTE);
                            } else if (screen == TMDB_KEY) {
                                stopKeyPage();
                                openSection(keyFrom, keyRow);
                            } else if (screen == PICK_FROM && lockList) {
                                lockList = false;
                                openSection(S_PROFILES, R_LOCKED_APPS);
                            } else if (screen == PICK_FROM) {
                                openSection(S_LOCATION, R_PICKS_FROM);
                            } else if (screen == POWER) {
                                openSection(S_SYSTEM, R_SLEEP);
                            } else if (screen == SECTION && isPage(section)) {
                                openSection(pageParent(section), R_PAGE + section);
                                for (Spring s : pop) s.snap(0);
                            } else {
                                focus = screen == SECTION ? section : screen == ABOUT ? SECTIONS : 0;   // (a page went back above)
                                pickScroll = 0;
                                screen = MAIN;
                                for (Spring s : pop) s.snap(0);
                            }
                        }
                        backDown = false;
                    }
                    invalidate();
                    spoken.focusMoved();
                    return true;
                default:
                    return false;
            }
        }

        /** ← from the rows: the focus goes to the section's capsule on the left (→ or OK comes back in). */
        private void toSidebar() {
            if (screen == SECTION && isPage(section)) {   // ← from a page: back to its row in the section
                openSection(pageParent(section), R_PAGE + section);
                for (Spring s : pop) s.snap(0);
                return;
            }
            if (screen == WALLPAPER_PICKER) wallpaperPicker.close();
            if (screen == TMDB_KEY) stopKeyPage();   // as Back: the phone's page answers only while its code shows
            pickScroll = 0;
            focus = isPage(section) ? pageParent(section) : section;
            screen = MAIN;
            for (Spring s : pop) s.snap(0);
        }

        // MARK: - Sections (docs/notes/MAHITTV-PROFILES-SPEC.md §6)

        /** The main list, in this order. */
        private static final int S_PROFILES = 0, S_APPEARANCE = 1, S_LOCATION = 2, S_SMART_HOME = 3, S_WELLY = 4,
                S_SYSTEM = 5, S_RESET = 6, SECTIONS = 7;
        // Pages inside a section (iOS and tvOS Settings: a row with a chevron pushes its own list, Back returns to it).
        // A page is a section number past SECTIONS; its row in the parent is R_PAGE + page.
        private static final int P_APP_LOCK = 10, P_SCREEN_TIME = 11, P_PINS = 12, P_WIDGETS = 13, P_SAVER = 14,
                P_AMBIENCE = 15, P_GLOW = 16, P_PHOTOS = 17, P_STARTUP = 18, P_NOW = 19, P_PICKS = 20, P_REMOTE = 21,
                P_TV_MENU = 22, P_ABOUT_TV = 23, P_TIPS = 24, P_CLAUDE = 25, P_SEASONS = 26, P_OTHER_TVS = 27, P_FIRST = 10, P_LAST = 27;

        private static int pageParent(int p) {
            switch (p) {
                case P_APP_LOCK: case P_SCREEN_TIME: case P_PINS: return S_PROFILES;
                case P_NOW: case P_PICKS: return S_LOCATION;
                case P_REMOTE: case P_TV_MENU: case P_ABOUT_TV: case P_TIPS: case P_CLAUDE: case P_OTHER_TVS: return S_SYSTEM;
                case P_SEASONS: return S_WELLY;
                default: return S_APPEARANCE;
            }
        }

        private static boolean isPage(int s) {
            return s >= P_FIRST && s <= P_LAST;
        }
        /**
         * A section's rows, by what they do (which rows show changes with the profile and the TV). R_OTHER + i is the
         * manager's row for profile i, R_COIN + i a coin of the Quotes widget, R_LIGHT + i one of LIGHTS.
         */
        private static final int R_PROFILE = 1, R_SWITCH = 2, R_CHANGE_PIN = 3, R_DOCK = 4, R_GUEST = 5,
                R_THEME = 10, R_WALLPAPER = 11, R_PHOTOS = 12, R_INTRO = 13, R_SOUNDS = 14, R_MOTION = 15,
                R_TRANSPARENCY = 16,
                R_CITY = 20, R_TEMPERATURE = 21, R_WEATHER = 22, R_FORECAST = 23, R_PLAYING = 24, R_QUOTES = 25,
                R_SAVER = 26, R_TMDB = 27, R_WATCHMODE = 28, R_TOP_SHELF = 29,
                R_PICKS_FROM = 31, R_CARTOONS = 32, R_TRAKT = 33, R_PHOTO_SOURCE = 34, R_CLOCK = 77, R_POWER_ON = 78,
                R_CHECK = 40, R_GEMINI = 50, R_OLLAMA = 51, R_FORGET = 52,
                R_HOME = 60, R_SCREENSAVER = 61, R_TOP_BUTTONS = 62, R_REMOTE = 63, R_SLEEP = 64, R_TV_SETTINGS = 65,
                R_LANGUAGE = 66, R_SYSTEM_APPS = 67, R_APP_COUNT = 68, R_SAVER_STYLE = 69, R_CLEAN = 72,
                R_SAVER_SCENE = 73, R_SAVER_CLOCK = 74, R_PHOTOS_REMOVE = 75,
                R_GLASS = 17, R_SETTINGS_STYLE = 18, R_TEXT_SIZE = 19, R_SHELF_MODE = 30, R_SETUP = 76, R_INTRO_PREVIEW = 79,
                R_RESET = 70, R_RESTORE = 71,
                // The TV's own Settings, as its menu lists them (TCL Google TV): each opens that page there.
                R_TV_CHANNELS = 80, R_TV_DISPLAY = 81, R_TV_NETWORK = 82, R_TV_ACCOUNTS = 83, R_TV_PRIVACY = 84, R_TV_APPS = 85,
                R_TV_SYSTEM = 86, R_TV_ACCESSIBILITY = 87, R_TV_REMOTES = 88, R_DATE_TIME = 89,
                // App Lock (AppLock): the locked apps, what unlocks them, and the App Passcode.
                R_LOCKED_APPS = 90, R_LOCK_WITH = 91, R_APP_CODE = 92,
                // Music Glow (GlowRing): on, and its style.
                R_GLOW = 93, R_GLOW_STYLE = 94, R_SAVER_LYRICS = 95, R_KEEP_DEBUG = 96, R_PHONE_REMOTE = 97, R_HOLIDAY = 98,
                // Holidays & Weather (AmbientView): the Holiday Look's extras, the weather effects and the sun tint.
                R_HOLIDAY_LIGHTS = 35, R_HOLIDAY_GREETING = 36, R_HOLIDAY_SNOW = 37, R_WEATHER_FX = 38, R_SUN_TINT = 39,
                // Screen Time (ScreenTime): turn it on, today's total, and the top apps (R_USAGE + i).
                R_SCREEN_TIME = 41, R_SCREEN_TODAY = 42, R_USAGE = 43,
                // The Glance card (GlanceView): its cards; the world clocks are slots 1–3 (id - R_GLANCE_CLOCK1 + 1).
                R_GLANCE_GREETING = 6, R_GLANCE_WORD = 7, R_GLANCE_QUOTE = 8, R_GLANCE_MOON = 9, R_GLANCE_COUNTDOWN = 48,
                R_GLANCE_BINS = 49, R_GLANCE_RECYCLE = 53, R_GLANCE_CLOCK1 = 54, R_GLANCE_CLOCK2 = 55, R_GLANCE_CLOCK3 = 56,
                R_GLANCE_FORECAST = 57, R_GLANCE_RAIN = 58, R_GLANCE_UV = 59, R_GLANCE_AIR = 99,
                // Rows from R_MORE on are plain rows again (the ranges below it are profiles, coins and lights).
                R_WRAP = 400, R_GLANCE_MONTH = 401, R_BEDTIME = 402, R_GLANCE_SUN = 403, R_GLANCE_SHABBAT = 404, R_HIDE_IDLE = 405, R_GLANCE_BATTERY = 406, R_UP_NEXT = 407, R_GLANCE_NEWS = 408, R_GLANCE_SCORES = 409, R_GLANCE_CALENDAR = 410,
                // About This TV (a page in System): the name to edit, then what the TV is, read only. Tips: R_TIP + i.
                R_TV_NAME = 425, R_TV_MODEL = 426, R_TV_ANDROID = 427, R_TV_VERSION = 428, R_TV_IP = 429, R_TV_STORAGE = 430,
                R_TV_UPTIME = 431, R_KIDS_LIMIT = 432, R_TIP = 440, TIP_MAX = 20,
                // What Welly keeps for the profile using Settings (WellyMemory): learning, what it was told, its voice and their room.
                R_LEARN = 433, R_TOLD = 434, R_TALK = 435, R_ROOM = 436, R_SUGGEST = 437, R_ROUTINES = 438, R_NOTICED = 439,
                // Youngest Kids for each kids profile (Kids.little): R_LITTLE + its place in ProfileManager.all.
                R_LITTLE = 472, LITTLE_MAX = 8,
                // Connect Claude (ClaudeLink): Allow Claude, Pair a Computer, the activity, Pause, and each computer (R_CLAUDE_PC + i).
                R_CLAUDE = 460, R_CLAUDE_PAIR = 461, R_CLAUDE_ACTIVITY = 462, R_CLAUDE_PAUSE = 463, R_CLAUDE_PC = 464,
                // Where each profile's Welly thinks (WellyBrain.where): R_BRAIN + its place in ProfileManager.all.
                R_BRAIN = 480, BRAIN_MAX = 20,
                R_GLANCE_HOURLY = 411, R_GLANCE_WEEK = 412, R_GLANCE_DATE = 413, R_GLANCE_ANALOG = 414, R_GLANCE_REMINDERS = 415, R_GLANCE_PHOTO = 416, R_GLANCE_UPNEXT = 417, R_WIDGETS = 418, R_CLOCK_COLOR = 419, R_GLANCE_COMMUTE = 420, R_GLANCE_CUSTOM = 421, R_PERFORMANCE = 422, R_CHARACTER = 423, R_UPDATES = 424,
                // Seasonal Picks (a page in Welly): R_SEASON + its place in Seasons.ALL.
                R_SEASON = 500,
                // Smart Home: Add Accessory, and the bridges (R_HUB + i); the accessories themselves are R_LIGHT + i.
                R_CHANNEL_KEYS = 515, R_CALENDAR_LINK = 516, R_COMMUTE_SETUP = 517, R_ADD_PERSON = 518, R_ADD_ACCESSORY = 519, R_HUB = 520, HUB_MAX = 20,
                // Other TVs (Continue on any TV): Add a TV, the two switches, and each paired TV (R_OTHER_TV + i).
                R_OTHER_ADD = 540, R_OTHER_CONT = 541, R_OTHER_SHARE = 542, R_OTHER_LEAVE = 543, R_OTHER_TV = 544, OTHER_TV_MAX = 12,
                R_OTHER = 100, R_COIN = 200, R_LIGHT = 300, R_MORE = 400, R_PAGE = 600;
        private List<SmartHome.Device> lights = new ArrayList<>();      // Smart Home's rows, as they were when the list was made
        private List<HomeStore.Hub> hubs = new ArrayList<>();
        /** How often the Top Shelf moves on: there's no setting for it yet, so the row only reads. */
        private static final int TOP_SHELF_SECONDS = (int) (HomeView.ROTATE_MS / 1000);
        /** Remote Buttons' and Clean Up's rows on screen at once (with their footers, at 1080p); a longer list scrolls. */
        private static final int SETTINGS_VISIBLE = 9;

        private int section;
        private int[] rows = new int[0];
        private int shelfSection = S_PROFILES;   // where the Dock editor was opened from, for Back
        private int appCount = -1;               // apps found (HomeApps.launchable), counted off the UI thread
        // Google TV Settings' values, read off the UI thread when System opens: the Wi-Fi network, and the Bluetooth
        // headphones playing (else Bluetooth's state).
        private String tvNetwork = "", tvRemotes = "";
        private int checking;                    // lights that haven't answered "Check again" yet
        private String updatesText = "";         // the Updates row, from update.json at most every 2 s
        private long updatesReadAt;
        private boolean reduceMotion, highContrast;   // the TV's own accessibility settings, read with the state
        private Bitmap avatar;                   // the current profile's, for its row

        private boolean dollar() {
            return "BRL".equals(Place.currency());
        }

        private String sectionName(int s) {
            return Catalog.sectionName(getContext(), s);
        }

        /** What a section's row on the main list says before it opens: who's here, which home screen. */
        private String mainValue(int s) {
            if (s == S_PROFILES) return ProfileManager.current(getContext()).name;
            if (s == S_SYSTEM) return homeValue();
            return "";
        }

        private String homeValue() {
            if (busy()) {
                String text = busyText();
                return text.isEmpty() ? Ui.tr("Starting…") : text;
            }
            return freeActive() ? "WellyTV" : Ui.tr("Original TV");
        }

        private boolean originalNow() {
            return HomeMode.ORIGINAL.equals(state.optString("mode", HomeMode.ORIGINAL));
        }

        // A section's groups (tvOS: grouped inset containers): each one's header above and footer under it.
        private static final int G_YOU = 0, G_PINS = 1, G_LOOK = 2, G_SAVER = 3, G_STARTUP = 4, G_WEATHER = 5, G_WIDGETS = 6,
                G_MEDIA = 7, G_SEASONS = 31, G_LIGHTS = 8, G_BRAIN = 9, G_MEMORY = 10, G_HOME = 11, G_REMOTE = 12, G_TV = 13, G_RESET = 14,
                G_RESTORE = 15, G_TV_MENU = 16, G_APP_LOCK = 17, G_GLOW = 18, G_DEBUG = 19, G_SCREEN_TIME = 20, G_AMBIENCE = 21, G_GLANCE = 22,
                G_PAGES = 23, G_PAGES2 = 24, G_PHOTOS = 25, G_ABOUT_TV = 26, G_TIPS = 27, G_CLAUDE = 28, G_COMPUTERS = 29, G_BRAINS = 30, G_HUBS = 32,
                G_OTHER_THIS = 33, G_OTHER_TVS = 34, G_OTHER_SHARE = 35, G_OTHER_LEAVE = 36;
        private final List<Integer> buildRows = new ArrayList<>(), buildGroups = new ArrayList<>();

        private void group(int kind) {
            if (groupCount < MAX_GROUPS) groupKind[groupCount++] = kind;
        }

        private void add(int... ids) {
            for (int id : ids) {
                buildRows.add(id);
                buildGroups.add(groupCount - 1);
            }
        }

        /** Section `s`'s rows and groups (which rows show changes with the profile, the TV and the screensaver). */
        private void buildSection(int s) {
            Context c = getContext();
            buildRows.clear();
            buildGroups.clear();
            groupCount = 0;
            switch (s) {
                case S_PROFILES: {
                    ProfileManager.Profile me = ProfileManager.current(c);
                    group(G_YOU);
                    add(R_PROFILE);
                    if (me.guest()) add(R_GUEST);
                    else add(R_CHARACTER);
                    add(R_SWITCH);
                    if (!me.guest()) add(R_CHANGE_PIN);
                    add(R_DOCK);
                    if (!me.guest()) {
                        group(G_PAGES);
                        add(R_PAGE + P_APP_LOCK, R_PAGE + P_SCREEN_TIME);
                        if (me.manager()) add(R_PAGE + P_PINS);
                    }
                    break;
                }
                case P_APP_LOCK:
                    group(G_APP_LOCK);
                    if (AppLock.kids(c)) add(R_LOCKED_APPS);   // Kids mode: the allowed apps, unlocked with the manager's passcode
                    else {
                        add(R_LOCKED_APPS, R_LOCK_WITH);
                        if (!AppLock.usesProfile(c)) add(R_APP_CODE);
                    }
                    break;
                case P_SCREEN_TIME:
                    group(G_SCREEN_TIME);
                    if (!ScreenTime.allowed(c)) add(R_SCREEN_TIME);
                    else {
                        if (AppLock.kids(c)) add(R_KIDS_LIMIT);   // Settings itself took the manager's passcode
                        add(R_SCREEN_TODAY);
                        for (int i = 0; usage != null && i < Math.min(ScreenTime.TOP, usage.size()); i++) add(R_USAGE + i);
                    }
                    break;
                case P_PINS: {
                    group(G_PINS);
                    for (int i = 0; i < ProfileManager.all(c).size(); i++) add(R_OTHER + i);
                    if (ProfileManager.all(c).size() < People.MAX) add(R_ADD_PERSON);
                    break;
                }
                case S_APPEARANCE:
                    group(G_LOOK);
                    add(R_THEME, R_TEXT_SIZE);
                    if (may("clock")) add(R_CLOCK);
                    add(R_WALLPAPER);
                    if ("live:clock".equals(Prefs.wallpaper()) || "nature".equals(Prefs.saverStyle())) add(R_CLOCK_COLOR);
                    group(G_PAGES);
                    add(R_PAGE + P_WIDGETS, R_PAGE + P_SAVER, R_PAGE + P_AMBIENCE, R_PAGE + P_GLOW, R_PAGE + P_PHOTOS);
                    group(G_PAGES2);
                    add(R_GLASS, R_SETTINGS_STYLE, R_PAGE + P_STARTUP);
                    break;
                case P_WIDGETS:
                    group(G_GLANCE);
                    add(R_WIDGETS, R_GLANCE_FORECAST, R_GLANCE_HOURLY, R_GLANCE_WEEK, R_GLANCE_DATE, R_GLANCE_ANALOG, R_GLANCE_PHOTO, R_GLANCE_UPNEXT, R_GLANCE_REMINDERS, R_GLANCE_GREETING, R_GLANCE_RAIN, R_GLANCE_UV, R_GLANCE_AIR, R_GLANCE_SUN, R_GLANCE_CLOCK1, R_GLANCE_CLOCK2, R_GLANCE_CLOCK3, R_GLANCE_WORD, R_GLANCE_QUOTE, R_GLANCE_BINS);
                    if (!"off".equals(Prefs.glanceBins())) add(R_GLANCE_RECYCLE);
                    add(R_GLANCE_COUNTDOWN, R_GLANCE_MONTH, R_GLANCE_MOON, R_GLANCE_SHABBAT, R_GLANCE_BATTERY, R_GLANCE_CALENDAR);
                    if (Prefs.glanceCalendar()) add(R_CALENDAR_LINK);
                    add(R_GLANCE_COMMUTE);
                    if (Prefs.glanceCommute()) add(R_COMMUTE_SETUP);
                    add(R_GLANCE_NEWS, R_GLANCE_SCORES, R_GLANCE_CUSTOM);
                    break;
                case P_SAVER:
                    group(G_SAVER);
                    add(R_SAVER_STYLE, R_SAVER_LYRICS);
                    if ("nature".equals(Prefs.saverStyle())) add(R_SAVER_SCENE, R_SAVER_CLOCK);
                    add(R_SCREENSAVER);
                    break;
                case P_AMBIENCE:
                    group(G_AMBIENCE);
                    add(R_HOLIDAY, R_HOLIDAY_LIGHTS, R_HOLIDAY_GREETING, R_HOLIDAY_SNOW, R_WEATHER_FX, R_SUN_TINT);
                    break;
                case P_GLOW:
                    group(G_GLOW);
                    add(R_GLOW);
                    if (Prefs.glowOn()) add(R_GLOW_STYLE);
                    break;
                case P_PHOTOS:
                    group(G_PHOTOS);
                    add(R_PHOTOS);
                    if (!Photos.files(c).isEmpty()) add(R_PHOTOS_REMOVE);
                    break;
                case P_STARTUP:
                    group(G_STARTUP);
                    add(R_INTRO, R_INTRO_PREVIEW, R_SOUNDS, R_MOTION, R_TRANSPARENCY, R_WRAP, R_HIDE_IDLE, R_BEDTIME);
                    break;
                case S_LOCATION:
                    group(G_WEATHER);
                    add(R_CITY, R_TEMPERATURE, R_DATE_TIME, R_WEATHER, R_FORECAST);
                    group(G_PAGES);
                    add(R_PAGE + P_PICKS, R_PAGE + P_NOW);
                    break;
                case P_NOW:
                    group(G_WIDGETS);
                    add(R_PLAYING, R_UP_NEXT, R_QUOTES);
                    for (int i = 0; i < (dollar() ? 4 : 3); i++) add(R_COIN + i);
                    break;
                case P_PICKS:
                    group(G_MEDIA);
                    add(R_SHELF_MODE, R_SAVER, R_TMDB, R_WATCHMODE, R_TOP_SHELF);
                    if (may("picksFrom")) {
                        add(R_PICKS_FROM, R_CARTOONS);
                        countServicesOff();
                    }
                    if (Trakt.available() && may("trakt")) add(R_TRAKT);
                    if (ImmichPhotos.configured(c) && may("photoSource")) add(R_PHOTO_SOURCE);
                    break;
                case S_SMART_HOME:
                    group(G_LIGHTS);
                    lights = new ArrayList<>(SmartHome.get(c).devices());
                    hubs = SmartHome.plan(c) ? new ArrayList<>() : SmartHome.store(c).hubs();
                    for (int i = 0; i < lights.size() && i < 100; i++) add(R_LIGHT + i);
                    if (ProfileManager.current(c).manager()) add(R_ADD_ACCESSORY);   // a floor plan build adds printers only
                    if (!lights.isEmpty()) add(R_CHECK);
                    if (!hubs.isEmpty()) group(G_HUBS);
                    for (int i = 0; i < hubs.size() && i < HUB_MAX; i++) add(R_HUB + i);
                    break;
                case S_WELLY:
                    group(G_BRAIN);
                    add(R_GEMINI);
                    if (!Config.OLLAMA_URL.trim().isEmpty()) add(R_OLLAMA);   // only a build can set it
                    if (may("wellyBrain")) {
                        group(G_BRAINS);
                        for (int i = 0; i < ProfileManager.all(c).size() && i < BRAIN_MAX; i++) add(R_BRAIN + i);
                        for (int i = 0; i < ProfileManager.all(c).size() && i < LITTLE_MAX; i++) if (ProfileManager.all(c).get(i).kids()) add(R_LITTLE + i);
                    }
                    group(G_MEMORY);
                    ProfileManager.Profile me = ProfileManager.current(c);
                    if (!me.guest()) {   // Guest's Welly keeps nothing
                        if (!me.kids()) add(R_LEARN);   // a child's stays off (WellyMemory)
                        add(R_TOLD);
                        if (!me.kids()) add(R_NOTICED);
                        add(R_TALK, R_SUGGEST, R_PAGE + P_SEASONS, R_ROUTINES);
                        // A child choosing their parents' room would get its lights (WellyRules): not theirs to set.
                        if (!me.kids() && !WellyLearn.rooms(c).isEmpty()) add(R_ROOM);
                    }
                    add(R_FORGET);
                    break;
                case P_SEASONS:
                    group(G_SEASONS);
                    for (int i = 0; i < Seasons.ALL.length; i++) add(R_SEASON + i);
                    break;
                case S_SYSTEM:
                    group(G_HOME);
                    add(R_HOME, R_DOCK, R_TOP_BUTTONS, R_SETUP);
                    if (may("powerOn")) add(R_POWER_ON);
                    group(G_PAGES);
                    add(R_PAGE + P_REMOTE, R_PAGE + P_TV_MENU, R_PAGE + P_ABOUT_TV, R_PAGE + P_TIPS);
                    if (may("claude")) add(R_PAGE + P_CLAUDE);
                    if (may("otherTvs")) add(R_PAGE + P_OTHER_TVS);
                    group(G_TV);
                    add(R_LANGUAGE, R_SYSTEM_APPS, R_APP_COUNT, R_TV_SETTINGS);
                    if (android.os.Build.VERSION.SDK_INT >= 31) add(R_PERFORMANCE);   // Android 8 to 11 always draw the light way
                    add(R_UPDATES);
                    if (KeepDebugging.granted(c)) {   // only where Welly mode could grant what it needs
                        group(G_DEBUG);
                        add(R_KEEP_DEBUG);
                    }
                    break;
                case P_REMOTE:
                    group(G_REMOTE);
                    add(R_REMOTE, R_CHANNEL_KEYS, R_PHONE_REMOTE, R_SLEEP, R_CLEAN);
                    break;
                case P_ABOUT_TV:
                    group(G_ABOUT_TV);
                    add(R_TV_NAME, R_TV_MODEL, R_TV_ANDROID, R_TV_VERSION, R_TV_IP, R_TV_STORAGE, R_TV_UPTIME);
                    break;
                case P_CLAUDE: {
                    ClaudeLink link = ClaudeLink.at(c.getFilesDir());
                    group(G_CLAUDE);
                    add(R_CLAUDE);
                    if (link.allowed()) {
                        add(R_CLAUDE_PAIR, R_CLAUDE_PAUSE, R_CLAUDE_ACTIVITY);
                        List<ClaudeLink.Computer> pcs = link.computers();
                        if (!pcs.isEmpty()) group(G_COMPUTERS);
                        for (int i = 0; i < pcs.size() && i < ClaudeLink.MAX_COMPUTERS; i++) add(R_CLAUDE_PC + i);
                    }
                    break;
                }
                case P_OTHER_TVS:
                    otherTvs = TvHome.at(c.getFilesDir()).members();
                    group(G_OTHER_THIS);
                    add(R_TV_NAME);
                    group(G_OTHER_TVS);
                    for (int i = 0; i < otherTvs.size() && i < OTHER_TV_MAX; i++) add(R_OTHER_TV + i);
                    add(R_OTHER_ADD);
                    group(G_OTHER_SHARE);
                    add(R_OTHER_CONT, R_OTHER_SHARE);
                    if (!otherTvs.isEmpty() && may("otherTvs")) {
                        group(G_OTHER_LEAVE);
                        add(R_OTHER_LEAVE);
                    }
                    break;
                case P_TIPS:
                    group(G_TIPS);
                    for (int i = 0; i < Tips.all().length && i < TIP_MAX; i++) add(R_TIP + i);
                    break;
                case P_TV_MENU:
                    group(G_TV_MENU);
                    add(R_TV_CHANNELS, R_TV_DISPLAY, R_TV_NETWORK, R_TV_ACCOUNTS, R_TV_PRIVACY, R_TV_APPS, R_TV_SYSTEM,
                            R_TV_ACCESSIBILITY, R_TV_REMOTES);
                    break;
                default:
                    group(G_RESET);
                    add(R_RESET);
                    group(G_RESTORE);
                    add(R_RESTORE);
            }
            rows = new int[buildRows.size()];
            rowGroup = new int[rows.length];
            for (int i = 0; i < rows.length; i++) {
                rows[i] = buildRows.get(i);
                rowGroup[i] = buildGroups.get(i);
            }
        }

        /** A group's header (shown in capitals), or null for none. */
        private String groupHeader(int g) {
            String h = groupTitle(g);   // a page doesn't repeat its own title over its first list
            return h != null && isPage(section) && h.equals(sectionName(section)) ? null : h;
        }

        private String groupTitle(int g) {
            switch (g) {
                case G_PINS: return Ui.tr("People");
                case G_LOOK: return Ui.tr("Look");
                case G_SAVER: return Ui.tr("Screensaver");
                case G_STARTUP: return Ui.tr("Startup & Accessibility");
                case G_WEATHER: return Ui.tr("Weather");
                case G_WIDGETS: return Ui.tr("Widgets");
                case G_MEDIA: return Ui.tr("Media");
                case G_LIGHTS: return Ui.tr("Accessories");
                case G_HUBS: return Ui.tr("Bridges");
                case G_BRAIN: return Ui.tr("Brain");
                case G_BRAINS: return Ui.tr("Where Welly Thinks");
                case G_MEMORY: return Ui.tr("Memory");
                case G_SEASONS: return Ui.tr("Seasonal Picks");
                case G_HOME: return Ui.tr("Home Screen");
                case G_REMOTE: return Ui.tr("Remote & Power");
                case G_TV: return Ui.tr("TV");
                case G_DEBUG: return Ui.tr("Developer");
                case G_TV_MENU: return Ui.tr("Google TV Settings");
                case G_ABOUT_TV: return Ui.tr("About This TV");
                case G_TIPS: return Ui.tr("Tips");
                case G_CLAUDE: return Ui.tr("Claude");
                case G_COMPUTERS: return Ui.tr("Computers");
                case G_OTHER_THIS: return Ui.tr("This TV");
                case G_OTHER_TVS: return Ui.tr("Paired TVs");
                case G_APP_LOCK: return AppLock.kids(getContext()) ? Ui.tr("Kids Mode") : Ui.tr("App Lock");
                case G_GLOW: return Ui.tr("Music Glow");
                case G_SCREEN_TIME: return Ui.tr("Screen Time");
                case G_AMBIENCE: return Ui.tr("Holidays & Weather");
                case G_GLANCE: return Ui.tr("Widgets");
                default: return null;
            }
        }

        /** What a group's rows mean, under it; null for none. Made when the rows change, not per frame. */
        private String groupFooter(int g) {
            Context c = getContext();
            switch (g) {
                case G_CLAUDE: return Ui.tr("Claude on a computer at home can find and change settings, open apps and control what’s playing. Passcodes and keys stay at the TV.");
                case G_COMPUTERS: return Ui.tr("Full Access changes things; Read Only only looks. Developer Tools add screenshots and key presses.");
                case G_OTHER_THIS: return Ui.tr("The name the other TVs show.");
                case G_OTHER_TVS: return Ui.tr("Open Settings › Other TVs on the other TV too.");
                case G_OTHER_SHARE: return Ui.tr("Pick up what you were watching on another TV, and let the others pick up what plays here.");
                case G_YOU: return ProfileManager.current(c).guest()
                        ? Ui.tr("Guest’s Dock, theme and Welly chats are forgotten when the TV locks.") : null;
                case G_PINS: return Ui.tr("Each person has their own Dock, look and picks.");
                case G_GLOW: return Ui.tr("A light around the picture in the album art’s colours, pulsing with the beat while a music app plays.");
                case G_AMBIENCE: return Ui.tr("On the TV tab. Fairy Lights, the greeting and the snow show while the Holiday Look does.");
                case G_GLANCE: return Ui.tr("Glass tiles on either side of the clock on the TV tab, while Show Widgets is on. When more are on than fit, they take turns every 12 seconds.");
                case G_SCREEN_TIME: return Ui.tr("Today’s time in each app, from the TV’s own records. Nothing leaves the TV.");
                case G_APP_LOCK:
                    if (AppLock.kids(c)) {
                        ProfileManager.Profile m = ProfileManager.manager(c);
                        return AppLock.hasCode(c) ? Ui.trf("Only the allowed apps show and open, with the shows watched in them as big posters. Settings, other apps and leaving this profile need {name}’s passcode.", "name", m.name)
                                : Ui.trf("Kids mode starts once {name} has a passcode.", "name", m.name);
                    }
                    return Ui.tr("Locked apps ask for a passcode when opened from WellyTV. Forgot the App Passcode? Your profile’s passcode resets it.");
                case G_PHOTOS: return Photos.files(c).isEmpty() ? Ui.tr("Send photos from a computer and they show up here.") : null;
                case G_SAVER: return Ui.tr("Photos, a depth-layered Nature Clock, Aurora, Apple Aerials, a dim clock on black or Welly napping on a hill.");
                case G_STARTUP: return Ui.tr("The Liquid Glass WellyTV startup when the TV turns on.");
                case G_WEATHER: return Ui.tr("Weather data by Open-Meteo.com. Location data based on GeoNames.");
                case G_WIDGETS: return Prefs.quotes() ? null : Ui.tr("Turn on the Quotes widget to pick its coins.");
                case G_MEDIA: return Ui.tr("Keys are kept only on this TV and are never shown.");
                case G_LIGHTS: return lights.isEmpty() ? Ui.tr("Philips Hue, LIFX, WiZ, Shelly, WLED, TP-Link Kasa and Home Assistant.") : Ui.tr("The Home tab turns them on and off.");
                case G_HUBS: return Ui.tr("Forgetting one removes its accessories from this TV.");
                case G_BRAIN: return WellyBrain.configured() ? null : Ui.tr("Welly does simple things by itself. A free Gemini key lets it talk about anything.");
                case G_BRAINS: return Ui.tr("Online is Google’s Gemini, the smartest, only for people 18 and over. Your Mac keeps every question at home. On This TV understands only simple requests, in English.");
                case G_MEMORY: return Ui.tr("Clears Welly’s chats, what it learned and this profile’s watch history.");
                case G_REMOTE: return Ui.tr("Turns off the promo and tracking apps CleanYourTV lists for this TV. Nothing is uninstalled, and Original TV turns them back on. Asks for the manager’s passcode.");
                case G_TV: return Ui.tr("Also lists system apps that only have a phone-style entry.");
                case G_DEBUG: return Ui.tr("Some TVs turn USB debugging off after an update or a restart, and Close, WellyTV’s TV controls and Original TV stop working. This turns it back on within a minute.");
                case G_RESET: return Ui.tr("Clears every profile’s Dock, theme, passcode changes, Welly memory and history. Language, city and remote buttons stay. Asks for the manager’s passcode.");
                case G_RESTORE: return Ui.tr("Turns WellyTV mode off and brings back the TV’s own home screen; WellyTV stays installed. Asks for the manager’s passcode.");
                default: return null;
            }
        }

        private boolean hasRow(int id) {
            for (int r : rows) if (r == id) return true;
            return false;
        }

        /** Opens section `s`, focused on row `id` (its first row when it has none). */
        private void openSection(int s, int id) {
            if (screen == WALLPAPER_PICKER) wallpaperPicker.close();
            section = s;
            buildSection(s);
            if (id > 0 && !hasRow(id)) {   // a row that moved into one of the section's pages: open that page
                for (int p = P_FIRST; p <= P_LAST; p++) {
                    if (pageParent(p) != s) continue;
                    section = p;
                    buildSection(p);
                    if (hasRow(id)) break;
                }
                if (!hasRow(id)) {
                    section = s;
                    buildSection(s);
                }
            }
            s = section;
            rowsVersion++;
            screen = SECTION;
            whyRows = null;
            pickScroll = 0;   // a section scrolls by pixels (scroll), its focus is the row itself
            int at = 0;
            for (int i = 0; i < rows.length; i++) if (rows[i] == id) at = i;
            focus = at;
            layoutSection();
            snapScroll = true;
            if (s == S_PROFILES) loadAvatar();
            if ((s == S_PROFILES || s == P_SCREEN_TIME) && !usageReload) loadUsage();
            if (s == S_SMART_HOME) checkLights();
            if (s == S_SYSTEM) countApps();
            if (s == P_TV_MENU) readTvState();
        }

        private void readTvState() {
            Context c = getContext().getApplicationContext();
            new Thread(() -> {
                String[] st = HomeApps.connectivity(c);   // {wifi, bluetooth, audio, dnd}
                handler.post(() -> {
                    tvNetwork = st[0] == null ? "" : st[0];
                    tvRemotes = st[1] == null ? "" : st[1];
                    invalidate();
                });
            }).start();
        }

        /**
         * One of Google TV Settings' rows: its page in the TV's own Settings (the public Android actions Google TV's
         * Settings answers); Channels & Inputs opens the TV's live channels app, which holds the tuner and the sources.
         * Where the TV has no such page, its Settings' first page.
         */
        private void openTvPage(int id) {
            Context c = getContext();
            List<Intent> tries = new ArrayList<>();
            switch (id) {
                case R_TV_CHANNELS:
                    for (String tv : HomeApps.LIVE_TV_APPS) {
                        Intent i = c.getPackageManager().getLeanbackLaunchIntentForPackage(tv);
                        if (i != null) tries.add(i);
                    }
                    break;
                case R_TV_DISPLAY: tries.add(new Intent(Settings.ACTION_DISPLAY_SETTINGS)); tries.add(new Intent(Settings.ACTION_SOUND_SETTINGS)); break;
                case R_TV_NETWORK: tries.add(new Intent(Settings.ACTION_WIFI_SETTINGS)); tries.add(new Intent(Settings.ACTION_WIRELESS_SETTINGS)); break;
                case R_TV_ACCOUNTS: tries.add(new Intent(Settings.ACTION_SYNC_SETTINGS)); tries.add(new Intent(Settings.ACTION_ADD_ACCOUNT)); break;
                case R_TV_PRIVACY: tries.add(new Intent(Settings.ACTION_PRIVACY_SETTINGS)); break;
                case R_TV_APPS: tries.add(new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS)); tries.add(new Intent(Settings.ACTION_APPLICATION_SETTINGS)); break;
                case R_TV_SYSTEM: tries.add(new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)); break;
                case R_TV_ACCESSIBILITY: tries.add(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); break;
                default:   // Remotes & Accessories
                    Intent bt = HomeApps.bluetoothPage(c);
                    if (bt != null) tries.add(bt);
                    break;
            }
            tries.add(new Intent(Settings.ACTION_SETTINGS));
            for (Intent i : tries) {
                if (c.getPackageManager().resolveActivity(i, 0) == null) continue;
                try {
                    activity.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return;
                } catch (RuntimeException e) {
                    AppLog.w("TV settings page: " + e.getMessage());
                }
            }
        }

        /** Today's apps for Screen Time, or null while they load. */
        private List<ScreenTime.Entry> usage;
        private long usageTotal;
        private boolean usageGranting, usageReload;

        private void loadUsage() {
            Context c = getContext().getApplicationContext();
            if (!ScreenTime.allowed(c)) return;
            new Thread(() -> {
                List<ScreenTime.Entry> got = ScreenTime.today(c);
                handler.post(() -> {
                    usage = got;
                    usageTotal = 0;
                    for (ScreenTime.Entry e : got) usageTotal += e.ms;
                    if (screen == SECTION && (section == P_SCREEN_TIME || section == S_PROFILES)) {   // the rows change with the list
                        usageReload = true;
                        openSection(section, rows[focus] == R_SCREEN_TIME ? R_SCREEN_TODAY : rows[focus]);
                        usageReload = false;
                    } else invalidate();
                });
            }).start();
        }

        /** OK on Turn On Screen Time: usage access through the TV's ADB, then today's apps. */
        private void grantUsage() {
            if (usageGranting) return;
            usageGranting = true;
            cellsDirty = true;
            invalidate();
            Context c = getContext().getApplicationContext();
            new Thread(() -> {
                boolean ok = ScreenTime.grant(c);
                handler.post(() -> {
                    usageGranting = false;
                    if (ok) loadUsage();
                    else Pill.show(activity, Ui.tr("Couldn’t turn on Screen Time."));
                    cellsDirty = true;
                    invalidate();
                });
            }).start();
        }

        private void loadAvatar() {
            Context c = getContext();
            ProfileManager.Profile me = ProfileManager.current(c);
            int size = Math.round(44 * k);
            new Thread(() -> {
                Bitmap b = ProfileManager.avatar(c, me, size);
                handler.post(() -> {
                    avatar = b;
                    invalidate();
                });
            }).start();
        }

        private void countApps() {
            Context c = getContext();
            new Thread(() -> {
                int n = HomeApps.launchable(c).size();
                handler.post(() -> {
                    appCount = n;
                    invalidate();
                });
            }).start();
        }

        /** Reads every light's state again; Settings never switches one. */
        /** The Updates row's value: what the last check found (update.json, which the main process writes). */
        private String updatesText() {
            long now = SystemClock.uptimeMillis();
            if (updatesText.isEmpty() || now - updatesReadAt > 2000) {
                updatesReadAt = now;
                Context c = getContext();
                updatesText = Updates.summary(Updates.state(c), Updates.installedVersion(c));
            }
            return updatesText;
        }

        /** OK on Updates: installs one that's ready (Android's installer asks), else checks now, in the main process. */
        private void updateNow() {
            Context c = getContext();
            JSONObject o = Updates.state(c);
            if (Updates.busy(o)) return;
            boolean install = Updates.ready(o, Updates.installedVersion(c));
            ModeJob.schedule(c, install ? ModeJob.INSTALL : ModeJob.UPDATE, null, 0);
            updatesText = install ? updatesText : Ui.tr("Checking…");
            updatesReadAt = SystemClock.uptimeMillis();
            invalidate();
        }

        private void forgetHub(HomeStore.Hub h) {
            int n = 0;
            for (HomeStore.Accessory a : SmartHome.store(getContext()).accessories()) if (a.hub.equals(h.id)) n++;
            Sheet.confirm(activity, dark, Ui.trf("Forget {name}?", "name", h.name),
                    Ui.plural("plural|one:{n} accessory leaves the Home tab.|other:{n} accessories leave the Home tab.", n), Ui.tr("Forget"), () -> {
                        SmartHome.store(getContext()).removeHub(h.id);
                        if (h.brand.equals("ha")) new Thread(() -> HomeDrivers.haForget(h), "forget").start();
                        homeChanged();
                    });
        }

        private void checkLights() {
            SmartHome.Bridge bridge = SmartHome.get(getContext());
            checking = bridge.devices().size();
            if (checking == 0) return;
            bridge.refresh((d, ok) -> {   // once per light, on the main thread
                if (checking > 0) checking--;
                invalidate();
            });
        }

        private SmartHome.Device light(int id) {
            return id - R_LIGHT < lights.size() ? lights.get(id - R_LIGHT) : null;
        }

        private String lightName(int i) {
            return i < lights.size() ? SmartHome.name(getContext(), lights.get(i).fixture)[1] : "";
        }

        /** The manager's, and not the floor plan's: that one comes with the build. */
        private boolean mayChangeHome() {
            return !SmartHome.plan(getContext()) && ProfileManager.current(getContext()).manager();
        }

        /** After the accessory sheet: the rows again, and what each says now. */
        private void homeChanged() {
            if (screen != SECTION || section != S_SMART_HOME) return;
            openSection(S_SMART_HOME, rows.length > 0 ? rows[Math.min(focus, rows.length - 1)] : -1);
            invalidate();
        }

        /** A stable wallpaper ID as the transitional Appearance row presents it. */
        private static String wallpaperName(String id) {
            return wallpaperOptionName(id);
        }

        private ProfileManager.Profile other(int id) {
            return ProfileManager.all(getContext()).get(id - R_OTHER);
        }

        private String rowName(int id) {
            Context c = getContext();
            if (id >= R_PAGE) return sectionName(id - R_PAGE);
            if (id >= R_TIP && id < R_TIP + TIP_MAX) {
                String[][] tips = Tips.all();
                return id - R_TIP < tips.length ? tips[id - R_TIP][0] : "";
            }
            if (id >= R_LIGHT && id < R_MORE) return lightName(id - R_LIGHT);
            if (id >= R_HUB && id < R_HUB + HUB_MAX) return id - R_HUB < hubs.size() ? hubs.get(id - R_HUB).name : "";
            if (id >= R_OTHER_TV && id < R_OTHER_TV + OTHER_TV_MAX) return id - R_OTHER_TV < otherTvs.size() ? tvLabel(otherTvs.get(id - R_OTHER_TV)) : "";
            if (id >= R_OTHER && id < R_COIN) return other(id).name;
            if (id >= R_USAGE && id < R_USAGE + ScreenTime.TOP) {
                int i = id - R_USAGE;
                return usage != null && i < usage.size() ? usage.get(i).label : "";
            }
            return Catalog.rowName(c, id);
        }

        private String rowState(int id) {
            Context c = getContext();
            if (id >= R_PAGE) return pageValue(id - R_PAGE);
            if (id >= R_LIGHT && id < R_MORE) {
                SmartHome.Device d = light(id);
                if (d == null) return Ui.tr("Not set up");
                if (!d.problem.isEmpty()) return Ui.trf("Problem: {problem}", "problem", SmartHome.says(d.problem));
                String now = !d.reachable ? Ui.tr("Not responding") : d.known ? onOff(d.on) : Ui.tr("Checking…");
                String room = SmartHome.name(c, d.fixture)[0];
                return room.isEmpty() ? now : room + "  ·  " + now;
            }
            if (id >= R_HUB && id < R_HUB + HUB_MAX) return Ui.tr("Forget");
            if (id >= R_OTHER_TV && id < R_OTHER_TV + OTHER_TV_MAX) return tvState(id - R_OTHER_TV);
            if (id >= R_COIN && id < R_LIGHT) return onOff(Prefs.quotes() && Prefs.coin(id - R_COIN));
            if (id >= R_CLAUDE_PC && id < R_CLAUDE_PC + ClaudeLink.MAX_COMPUTERS) return Catalog.optionName(c, id, Catalog.now(c, id));
            if (id >= R_BRAIN && id < R_BRAIN + BRAIN_MAX) return Catalog.optionName(c, id, Catalog.now(c, id));
            if (id == R_CLAUDE_PAUSE) {
                long left = ClaudeLink.at(c.getFilesDir()).pausedUntil() - System.currentTimeMillis();
                return left > 0 ? Ui.trf("{n} min left", "n", (left + 59_999) / 60_000) : "";
            }
            if (id == R_CLAUDE_ACTIVITY) {
                List<ClaudeLink.Action> a = ClaudeLink.at(c.getFilesDir()).activity();
                return a.isEmpty() ? Ui.tr("Nothing yet") : activityWhat(a.get(0).what);
            }
            if (id >= R_OTHER && id < R_COIN) {
                return Catalog.roleName(other(id).role);
            }
            if (id >= R_USAGE && id < R_USAGE + ScreenTime.TOP) {
                int i = id - R_USAGE;
                return usage != null && i < usage.size() ? ScreenTime.duration(usage.get(i).ms) : "";
            }
            switch (id) {
                case R_TOLD: {
                    int n = Catalog.told(c, false).size();
                    return n == 0 ? Ui.tr("Nothing yet") : String.valueOf(n);
                }
                case R_NOTICED: {
                    int n = Catalog.told(c, true).size();
                    return n == 0 ? Ui.tr("Nothing yet") : String.valueOf(n);
                }
                case R_ROUTINES: {
                    int n = WellyMemory.of(c, ProfileManager.current(c)).routines().size();
                    return n == 0 ? Ui.tr("Nothing yet") : String.valueOf(n);
                }
                case R_TALK: case R_ROOM: {
                    String v = Catalog.now(c, id);
                    return v.isEmpty() ? Ui.tr("Not set") : Catalog.optionName(c, id, v);
                }
                case R_SCREEN_TIME: return usageGranting ? Ui.tr("Checking…") : "";
                case R_SCREEN_TODAY: return usage == null ? Ui.tr("Checking…") : ScreenTime.duration(usageTotal);
                case R_KIDS_LIMIT: {
                    int m = AppLock.dailyLimit(c);
                    return m == 0 ? Ui.tr("Off") : ScreenTime.duration(m * 60_000L);
                }
                case R_PROFILE: {
                    ProfileManager.Profile me = ProfileManager.current(c);
                    return me.manager() ? Ui.tr("Manager") : me.guest() ? Ui.tr("Guest") : Ui.tr("Family");
                }
                case R_CHANGE_PIN: return ProfileManager.needsPin(c, ProfileManager.current(c)) ? "" : Ui.tr("No Passcode");
                case R_LOCKED_APPS: {
                    int n = AppLock.kids(c) ? AppLock.allowedApps(c).size() : AppLock.lockedApps(c).size();
                    return n == 0 ? Ui.tr("Off") : Ui.plural("plural|one:{n} app|other:{n} apps", n);
                }
                case R_THEME: {
                    String theme = Prefs.theme();
                    return theme.equals("light") ? Ui.tr("Light") : theme.equals("dark") ? Ui.tr("Dark")
                            : theme.startsWith("h") ? darkHours(Integer.parseInt(theme.substring(1))) : Ui.tr("Automatic");
                }
                case R_TEXT_SIZE: return textSizeName(Prefs.textSize());
                case R_GLASS: return glassName(Prefs.glass());
                case R_SETTINGS_STYLE: return styleName(Prefs.settingsStyle());
                case R_SHELF_MODE: return shelfModeName(Prefs.topShelf());
                case R_LOCK_WITH: return AppLock.usesProfile(c) ? Ui.tr("Profile Passcode") : Ui.tr("App Passcode");
                case R_GLOW_STYLE: return glowName(Prefs.glowStyle());
                case R_BEDTIME: return bedtimeName(Prefs.bedtime());
                case R_HOLIDAY: return Holiday.name(Prefs.holiday());
                case R_WEATHER_FX: return weatherFxName(Prefs.weatherFx());
                case R_GLANCE_COUNTDOWN: return GlanceView.countdownName(Prefs.glanceCountdown());
                case R_GLANCE_NEWS: return choiceName(Glance.NEWS, Prefs.glanceNews());
                case R_GLANCE_SCORES: return choiceName(Glance.LEAGUES, Prefs.glanceScores());
                case R_GLANCE_BINS: return binsName(Prefs.glanceBins());
                case R_GLANCE_CLOCK1: case R_GLANCE_CLOCK2: case R_GLANCE_CLOCK3:
                    return cityName(Prefs.glanceClock(id - R_GLANCE_CLOCK1 + 1));
                case R_WALLPAPER: {
                    return wallpaperName(Prefs.wallpaper());
                }
                case R_PHOTOS: {
                    int photos = Photos.files(c).size();
                    return photos == 0 ? Ui.tr("photos|None")
                            : Prefs.photos() ? Ui.plural("plural|one:{n} photo|other:{n} photos", photos) : Ui.tr("Off");
                }
                case R_INTRO: return onOff(Prefs.intro());
                case R_SOUNDS: return onOff(Prefs.sounds());
                case R_MOTION: return onOff(Prefs.reduceMotion() || reduceMotion);
                case R_TRANSPARENCY: return onOff(highContrast);
                case R_CITY: return !cityStatus.isEmpty() ? cityStatus : Prefs.city().isEmpty() ? "—" : Prefs.city();
                case R_DATE_TIME: return zoneWrong ? Ui.tr("Check the Time Zone") : zoneName;
                case R_TEMPERATURE: {
                    String unit = Prefs.temperature();
                    return unit.equals("C") ? "°C" : unit.equals("F") ? "°F" : Ui.tr("unit|Automatic");
                }
                case R_WEATHER: return onOff(Prefs.weather());
                case R_FORECAST: return Prefs.forecast().equals("days") ? Ui.tr("Next days") : Ui.tr("Next hours");
                case R_PLAYING: return onOff(Prefs.nowPlaying());
                case R_QUOTES: return onOff(Prefs.quotes());
                case R_SAVER: return onOff(Prefs.saverWatch());
                // Only whether there is one: a key is never shown.
                case R_TMDB: return hasKey ? Ui.tr("Set") : Ui.tr("Not set");
                case R_WATCHMODE: return Recs.watchmodeKey().isEmpty() ? Ui.tr("Not set") : Ui.tr("Set");
                case R_PHONE_REMOTE: return onOff(PhoneRemote.secret(getContext()) != null);
                case R_PICKS_FROM: return someServicesOff ? Ui.tr("services|Some") : Ui.tr("services|All");
                case R_TRAKT: return traktValue();
                case R_PHOTO_SOURCE: {
                    String source = Prefs.photoSource();
                    return source.equals("album") ? Prefs.photoAlbumName()
                            : source.equals("immich") ? Ui.tr("Immich: all photos")
                            : source.equals("memories") ? Ui.tr("Immich: On This Day") : Ui.tr("photos|Default");
                }
                case R_CLOCK: {
                    String clock = Prefs.clockFormat();
                    return clock.equals("24") ? Ui.tr("24 hours") : clock.equals("12") ? Ui.tr("12 hours") : Ui.tr("Automatic");
                }
                case R_POWER_ON: {
                    String power = Prefs.powerOn();
                    return power.equals("home") ? Ui.tr("power|Home screen") : power.equals("live") ? Ui.tr("Live TV") : Ui.tr("TV’s choice");
                }
                case R_TOP_SHELF: return Ui.trf("Every {n} s", "n", TOP_SHELF_SECONDS);
                case R_CHECK: return checking > 0 ? Ui.tr("Checking…") : "";
                case R_UPDATES: return updatesText();
                case R_TV_NAME: return Prefs.tvName().isEmpty() ? Ui.tr("Not set") : Prefs.tvName();
                case R_TV_MODEL: return android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL;
                case R_TV_ANDROID: return android.os.Build.VERSION.RELEASE;
                case R_TV_VERSION: return versionName(c).replaceFirst("^WellyTV ?", "");
                case R_TV_IP: return ipAddress(c);
                case R_TV_STORAGE: {
                    android.os.StatFs fs = new android.os.StatFs(android.os.Environment.getDataDirectory().getPath());
                    return Ui.trf("{free} GB free of {total} GB", "free", Math.round(fs.getAvailableBytes() / 1e8) / 10.0,
                            "total", Math.round(fs.getTotalBytes() / 1e8) / 10.0);
                }
                case R_TV_UPTIME: {
                    long m = android.os.SystemClock.elapsedRealtime() / 60_000;
                    return m >= 1440 ? Ui.trf("{d} d {h} h", "d", m / 1440, "h", m / 60 % 24) : Ui.trf("{h} h {m} min", "h", m / 60, "m", m % 60);
                }
                case R_CALENDAR_LINK: case R_COMMUTE_SETUP: return keyOf(id).has(getContext()) ? Ui.tr("Set") : Ui.tr("Not set");
                case R_GEMINI: return WellyBrain.geminiKey().isEmpty() ? Ui.tr("Not set")
                        : Ui.trf("Key set  ·  {model}", "model", Config.WELLY_MODEL);
                case R_OLLAMA: {
                    String url = Config.OLLAMA_URL.trim();
                    if (url.isEmpty()) return Ui.tr("Not set");
                    String host = android.net.Uri.parse(url).getHost();
                    return host == null || host.isEmpty() ? Ui.tr("Set") : host;
                }
                case R_HOME: return homeValue();
                case R_SCREENSAVER: case R_INTRO_PREVIEW: return "";
                case R_LANGUAGE: {
                    String lang = Prefs.language();
                    return lang.equals("auto") ? Ui.tr("Automatic") : Ui.languageName(lang);
                }
                case R_SYSTEM_APPS: return onOff(Prefs.systemApps());
                case R_APP_COUNT: return appCount < 0 ? Ui.tr("Counting…") : String.valueOf(appCount);
                case R_TV_NETWORK: return tvNetwork;
                case R_TV_REMOTES: return tvRemotes;
                case R_SAVER_STYLE: return saverName(Prefs.saverStyle());
                case R_SAVER_SCENE: return sceneName(Prefs.saverScene());
                case R_SAVER_CLOCK: return clockName(Prefs.saverClock());
                case R_CLOCK_COLOR: return inkName(Prefs.clockColor());
                case R_CHARACTER: return characterName(ProfileManager.character(getContext(), ProfileManager.current(getContext())));
                case R_PERFORMANCE: return performanceName(Performance.setting());
                case R_PHOTOS_REMOVE: return Ui.plural("plural|one:{n} photo|other:{n} photos", Photos.files(c).size());
                case R_CLEAN: {
                    int off = HomeMode.stringList(state, "debloated").size();
                    return off == 0 ? "" : Ui.plural("plural|one:{n} app off|other:{n} apps off", off);
                }
                case R_RESTORE: return originalNow() ? Ui.tr("In use") : "";
                default: return "";
            }
        }

        /** A page's row's value, as iOS shows one beside the chevron (Screen Saver › Aurora); empty for most. */
        private String pageValue(int p) {
            Context c = getContext();
            switch (p) {
                case P_CLAUDE: return onOff(ClaudeLink.at(c.getFilesDir()).allowed());
                case P_SEASONS: {
                    int on = 0;
                    for (String s : Seasons.ALL) if (ForYou.seasonOn(c, s)) on++;
                    return Ui.trf("{i} of {n}", "i", on, "n", Seasons.ALL.length);
                }
                case P_APP_LOCK: return rowState(R_LOCKED_APPS);
                case P_SCREEN_TIME: return ScreenTime.allowed(c) ? rowState(R_SCREEN_TODAY) : onOff(false);
                case P_WIDGETS: return onOff(Prefs.widgets());
                case P_SAVER: return rowState(R_SAVER_STYLE);
                case P_AMBIENCE: return rowState(R_HOLIDAY);
                case P_GLOW: return onOff(Prefs.glowOn());
                case P_PICKS: return rowState(R_SHELF_MODE);
                default: return "";
            }
        }

        /** Rows that open something (a screen, a list, a dialog, the PIN pad): they show a chevron. */
        private static KeyKind keyOf(int id) {
            switch (id) {
                case R_TMDB: return KeyKind.TMDB;
                case R_WATCHMODE: return KeyKind.WATCHMODE;
                case R_GEMINI: return KeyKind.GEMINI;
                case R_CALENDAR_LINK: return KeyKind.CALENDAR;
                case R_COMMUTE_SETUP: return KeyKind.COMMUTE;
                default: return null;
            }
        }

        private static boolean opens(int id) {
            if (id >= R_PAGE) return true;
            if (isEnum(id)) return true;
            switch (id) {
                case R_CHANGE_PIN: case R_DOCK: case R_HOME: case R_TOP_BUTTONS: case R_REMOTE: case R_PHONE_REMOTE: case R_SLEEP: case R_WALLPAPER:
                case R_LOCKED_APPS: case R_APP_CODE:
                case R_TV_SETTINGS: case R_LANGUAGE: case R_TRANSPARENCY: case R_RESET: case R_RESTORE:
                case R_CLEAN: case R_CITY: case R_TV_NAME: case R_DATE_TIME: case R_SCREENSAVER: case R_SETUP: case R_PICKS_FROM: case R_TRAKT: case R_INTRO_PREVIEW:
                case R_TV_CHANNELS: case R_TV_DISPLAY: case R_TV_NETWORK: case R_TV_ACCOUNTS: case R_TV_PRIVACY: case R_TV_APPS:
                case R_TV_SYSTEM: case R_TV_ACCESSIBILITY: case R_TV_REMOTES:
                case R_CLAUDE_PAIR: case R_CLAUDE_ACTIVITY: case R_ADD_ACCESSORY: case R_ADD_PERSON: case R_OTHER_ADD: case R_OTHER_LEAVE:
                    return true;
                default:
                    return id >= R_OTHER && id < R_COIN || id >= R_LIGHT && id < R_MORE || id >= R_HUB && id < R_HUB + HUB_MAX
                            || id >= R_OTHER_TV && id < R_OTHER_TV + OTHER_TV_MAX;
            }
        }

        /** Rows that turn something on or off: a tvOS switch, and OK flips it. */
        private boolean isSwitch(int id) {
            return Catalog.isSwitch(getContext(), id);
        }

        private boolean switchOn(int id) {
            return id == R_MOTION ? Prefs.reduceMotion() || reduceMotion : Catalog.switchOn(getContext(), id);
        }

        private static String binsName(String v) {
            if (!v.matches("[1-7]")) return Ui.tr("state|Off");
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.set(java.util.Calendar.DAY_OF_WEEK, Integer.parseInt(v));
            return new java.text.SimpleDateFormat("EEEE", Ui.locale()).format(c.getTime());
        }

        private static String cityName(String zone) {
            int i = GlanceView.cityOf(zone);
            return GlanceView.cityName(i);
        }

        private static String weatherFxName(String v) {
            switch (v) {
                case "live": return Ui.tr("Follow the Weather");
                case "rain": return Ui.tr("Always Rain");
                case "snow": return Ui.tr("Always Snow");
                default: return Ui.tr("state|Off");
            }
        }

        /** Rows whose value is one of a few: OK opens their list, with a check on the one in use. */
        private static boolean isEnum(int id) {
            if (id >= R_CLAUDE_PC && id < R_CLAUDE_PC + ClaudeLink.MAX_COMPUTERS || id >= R_BRAIN && id < R_BRAIN + BRAIN_MAX) return true;
            switch (id) {
                case R_THEME: case R_TEMPERATURE: case R_FORECAST: case R_SAVER_STYLE: case R_SAVER_SCENE: case R_SAVER_CLOCK: case R_CLOCK_COLOR:
                case R_PERFORMANCE: case R_CHARACTER:
                case R_GLASS: case R_SETTINGS_STYLE: case R_SHELF_MODE: case R_TEXT_SIZE: case R_CLOCK: case R_POWER_ON: case R_PHOTO_SOURCE:
                case R_LOCK_WITH: case R_GLOW_STYLE: case R_HOLIDAY: case R_WEATHER_FX: case R_BEDTIME: case R_TOLD: case R_NOTICED: case R_ROUTINES: case R_TALK: case R_ROOM:
                case R_GLANCE_COUNTDOWN: case R_GLANCE_NEWS: case R_GLANCE_SCORES: case R_GLANCE_BINS: case R_GLANCE_CLOCK1: case R_GLANCE_CLOCK2: case R_GLANCE_CLOCK3:
                    return true;
                default:
                    return false;
            }
        }

        private static final String[] GLASSES = {"liquid", "frosted"}, STYLES = {"full", "sidebar"},
                SHELF_MODES = {"app", "picks", "all", "off"};

        /** Music Glow's styles: a fine line, the default, a broad band that washes the room. */
        /** A Glance.NEWS or LEAGUES choice's name, or Off. */
        private static String choiceName(String[][] all, String v) {
            String[] c = Glance.choice(all, v);
            return c == null ? Ui.tr("state|Off") : c[1];
        }

        /** Theme's own hours: "Dark from 8:00 PM to 7:00 AM". */
        private static String darkHours(int hour) {
            java.util.Calendar at = java.util.Calendar.getInstance();
            at.set(java.util.Calendar.MINUTE, 0);
            at.set(java.util.Calendar.HOUR_OF_DAY, hour);
            long start = at.getTimeInMillis();
            at.set(java.util.Calendar.HOUR_OF_DAY, 7);
            return Ui.trf("Dark from {start} to {end}", "start", Ui.time(start), "end", Ui.time(at.getTimeInMillis()));
        }

        /** "Off", or "9:00 PM to 7:00 AM" in the clock's 12/24-hour style. */
        private static String bedtimeName(int hour) {
            if (hour == 0) return Ui.tr("Off");
            java.util.Calendar at = java.util.Calendar.getInstance();
            at.set(java.util.Calendar.MINUTE, 0);
            at.set(java.util.Calendar.HOUR_OF_DAY, hour);
            long start = at.getTimeInMillis();
            at.set(java.util.Calendar.HOUR_OF_DAY, 7);
            return Ui.trf("{start} to {end}", "start", Ui.time(start), "end", Ui.time(at.getTimeInMillis()));
        }

        static String glowName(int style) {
            return style == 0 ? Ui.tr("Subtle") : style == 2 ? Ui.tr("Vivid") : Ui.tr("Balanced");
        }

        private static String glassName(String v) {
            return "frosted".equals(v) ? Ui.tr("Frosted Glass") : Ui.tr("Liquid Glass");
        }

        private static String styleName(String v) {
            return "sidebar".equals(v) ? Ui.tr("Floating Sidebar") : Ui.tr("Full Screen (tvOS)");
        }

        /** The Top Shelf's modes (Prefs.topShelf), as the list and the welcome setup name them. */
        static String shelfModeName(String v) {
            switch (v) {
                case "picks": return Ui.tr("Recommendations & News");
                case "all": return Ui.tr("All Continue Watching");
                case "off": return Ui.tr("Off (Wallpaper Only)");
                default: return Ui.tr("App-Specific Continue Watching");
            }
        }

        private static final String[] SAVER_STYLES = {"shuffle", "photos", "nature", "aurora", "aerials", "landscapes", "black", "welly"},
                SAVER_SCENES = {"rotate", "night", "golden", "water", "fog", "dawn", "mountains", "dusk", "glen", "mist"}, SAVER_CLOCKS = {"tall", "rounded"};

        /** Text Size's choices, as the list names them. */
        private static String textSizeName(String v) {
            return v.equals("small") ? Ui.tr("size|Small") : v.equals("large") ? Ui.tr("size|Large")
                    : v.equals("xlarge") ? Ui.tr("size|Extra Large") : Ui.tr("size|Default");
        }

        /** The screensaver's looks (Prefs.saverStyle), as the list names them. */
        private static String saverName(String v) {
            switch (v) {
                case "shuffle": return Ui.tr("saver|Shuffle");
                case "nature": return Ui.tr("Nature Clock");
                case "aurora": return Ui.tr("Aurora");
                case "aerials": return Ui.tr("Apple Aerials");
                case "landscapes": return Ui.tr("Landscapes");
                case "black": return Ui.tr("saver|Black");
                case "welly": return Ui.tr("Sleepy Welly");
                default: return Ui.tr("saver|Photos");
            }
        }

        /** The Nature Clock's scenes (Prefs.saverScene, DreamView.Nature.SCENES). */
        private static String sceneName(String v) {
            switch (v) {
                case "night": return Ui.tr("saver|Night");
                case "golden": return Ui.tr("Golden Hour");
                case "water": return Ui.tr("Waterline");
                case "fog": return Ui.tr("Fog");
                case "dawn": return Ui.tr("Rainforest Dawn");
                case "mountains": return Ui.tr("Mountain Night");
                case "dusk": return Ui.tr("Prairie Dusk");
                case "glen": return Ui.tr("Green Valley");
                case "mist": return Ui.tr("Misty Lake");
                default: return Ui.tr("Change every minute");
            }
        }

        /** The Nature Clock's faces (Prefs.saverClock): Antonio, or Varela Round. */
        private static String clockName(String v) {
            return "rounded".equals(v) ? Ui.tr("Rounded") : Ui.tr("Tall Glass");
        }

        /** Clock Colour's choices (ClockInk.IDS). */
        /** Automatic: the home screen measures itself (Performance); Full and Lite: always. */
        private static String performanceName(String v) {
            switch (v) {
                case Performance.FULL: return Ui.tr("Full Motion");
                case Performance.LITE: return Ui.tr("Lite");
                default: return Ui.tr("Automatic");
            }
        }

        /** The Picture row's choice: a character's name, or the profile's own photo (else its default). */
        private String characterName(String v) {
            return characterName(getContext(), v);
        }

        static String characterName(Context c, String v) {
            if (Characters.index(v) >= 0) return Characters.name(v);
            return ProfileManager.hasPhoto(c, ProfileManager.current(c)) ? Ui.tr("Your Photo") : Ui.tr("picture|Default");
        }

        private static String inkName(String v) {
            switch (v) {
                case "white": return Ui.tr("White");
                case "cream": return Ui.tr("Warm White");
                case "sky": return Ui.tr("Sky Blue");
                case "mint": return Ui.tr("Mint");
                case "lilac": return Ui.tr("Lilac");
                case "rose": return Ui.tr("Rose");
                case "amber": return Ui.tr("Amber");
                case "ink": return Ui.tr("ink|Black");
                case ClockInk.GLASS: return Ui.tr("Frosted Glass");
                default: return Ui.tr("Matches the Photo");
            }
        }

        /** An enum row's choices as {value, name}: settings, or what to do with another profile's PIN. */
        private List<String[]> enumChoices(int id) {
            if (id == R_OTHER_ADD) return foundChoices();
            return Catalog.choices(getContext(), id);
        }

        private String enumNow(int id) {
            return Catalog.now(getContext(), id);
        }

        /** OK on an enum row: its list (PICK_ENUM), focused on the value in use. */
        private void openEnum(int id) {
            enumRow = id;
            List<String[]> l = enumChoices(id);
            if (id == R_CHARACTER) faces(l);
            openChoices(PICK_ENUM, l, enumNow(id));
        }

        /** The Picture list's faces, made off the UI thread; the rows and the left pane show them once they're here. */
        private void faces(List<String[]> l) {
            Context c = getContext();
            ProfileManager.Profile me = ProfileManager.current(c);
            int small = Math.round(44 * k), big = Math.round(EMBLEM * k);
            float corner = Math.max(36, EMBLEM * 0.225f) / EMBLEM;   // the emblem's own corner
            pickFaces = pickFacesBig = null;
            new Thread(() -> {
                Bitmap[] a = new Bitmap[l.size()], b = new Bitmap[l.size()];
                for (int i = 0; i < l.size(); i++) {
                    a[i] = ProfileManager.avatar(c, me, l.get(i)[0], small, ProfileManager.CORNER);
                    b[i] = ProfileManager.picture(c, me, l.get(i)[0], big, corner);
                }
                handler.post(() -> {
                    if (screen != PICKER || pickFor != PICK_ENUM || enumRow != R_CHARACTER) return;
                    pickFaces = a;
                    pickFacesBig = b;
                    cellsDirty = true;
                    invalidate();
                });
            }).start();
        }

        /** The focused choice's face while the Picture list is open (the left pane shows it instead of the emblem). */
        private Bitmap focusedFace() {
            if (screen != PICKER || pickFor != PICK_ENUM || enumRow != R_CHARACTER || pickFacesBig == null) return null;
            int at = pickScroll + focus;
            return at >= 0 && at < pickFacesBig.length ? pickFacesBig[at] : null;
        }

        private static final int NAME_TYPE = android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        private String pendingRole = "";

        private void added(String name, String role) {
            Context c = getContext();
            int id = R_OTHER + ProfileManager.all(c).size();
            if (!ProfileManager.add(c, name, role)) return;
            if (screen == SECTION && section == P_PINS) openSection(P_PINS, id);
            say(Ui.trf("{name} is on the profile screen now.", "name", People.name(name)) + childNote(role));
            invalidate();
        }

        /** Without the manager's passcode a child can leave Kids mode: said when there's a child and none set. */
        private String childNote(String role) {
            Context c = getContext();
            return ProfileManager.KIDS.equals(role) && !ProfileManager.needsPin(c, ProfileManager.manager(c))
                    ? " " + Ui.tr("Set your own passcode, so a child can’t leave their profile.") : "";
        }

        /** What was picked for a person in People. Who they are, their passcode and removing ask for the manager's passcode. */
        private void pickPerson(String v, ProfileManager.Profile p, int id) {
            Context c = getContext();
            if (v.equals("set") || v.equals("remove")) {
                askPin(PIN_MANAGER, v.equals("remove") ? THEN_REMOVE : THEN_SET, p, id);
                return;
            }
            openSection(section, id);
            if (v.equals("rename")) {
                Sheet.ask(activity, dark, Ui.tr("Name"), p.name, Ui.tr("Done"), NAME_TYPE, name -> {
                    if (ProfileManager.rename(c, p, name)) openSection(section, id);
                    invalidate();
                });
            } else if (v.equals("delete")) {
                Sheet.confirm(activity, dark, Ui.trf("Remove {name}?", "name", p.name),
                        p.guest() ? Ui.tr("You can add Guest again here.") : Ui.tr("Their Dock, look, Welly’s memory and watch history go from this TV."),
                        Ui.tr("Remove"), () -> askPin(PIN_MANAGER, THEN_REMOVE_PERSON, p, id));
            } else if (!v.equals(p.role)) {
                pendingRole = v;
                askPin(PIN_MANAGER, THEN_ROLE, p, id);
            }
        }

        /** OK in an enum row's list: the value is set and it's back to its row (a profile's PIN goes on to the pad). */
        private void pickEnum() {
            Context c = getContext();
            String v = choices.get(pickScroll + focus)[0];
            int id = enumRow;
            if (id >= R_OTHER && id < R_COIN) {
                pickPerson(v, other(id), id);
                return;
            }
            if (id == R_OTHER_ADD) {
                openSection(section, id);
                beginPairing(v);
                return;
            }
            if (id == R_ADD_PERSON) {
                openSection(section, id);
                if (v.equals(ProfileManager.GUEST)) added(Ui.tr("Guest"), v);
                else Sheet.ask(activity, dark, Ui.tr("Name"), Ui.tr("First name"), Ui.tr("Add"), NAME_TYPE, name -> added(name, v));
                return;
            }
            if (id == R_LOCK_WITH) {
                pendingWith = v;
                if (v.equals(AppLock.with(c))) {
                    openSection(section, id);
                } else if (lockNeedsCode()) {
                    askPin(PIN_LOCK, THEN_LOCK_WITH, ProfileManager.current(c), id);
                } else {
                    applyWith();
                }
                return;
            }
            Catalog.setEnum(c, id, v, choices.get(pickScroll + focus)[1]);
            if (id == R_TEXT_SIZE) {
                onSizeChanged(w, h, w, h);   // this screen's text at the new size at once; the home screen on return
            } else if (id == R_CHARACTER) {
                loadAvatar();   // this screen's row; the home screen makes its own again when it comes back
            } else if (id == R_SETTINGS_STYLE) {
                activity.restyle();   // Settings opens again in its new style, on this row
                return;
            }
            openSection(section, id);
        }

        /**
         * OK on a section's row. Returns true when the screen changed (the focus pops start again), false when the row
         * only changed its value or said something.
         */
        private boolean activateRow(int id) {
            Context c = getContext();
            if (id >= R_PAGE) {
                openSection(id - R_PAGE, -1);
                return true;
            }
            if (id >= R_LIGHT && id < R_MORE) {
                if (mayChangeHome() && light(id) != null) AccessorySheet.open(activity, light(id).fixture, this::homeChanged);
                return false;
            }
            if (id == R_ADD_ACCESSORY) {
                AccessorySheet.add(activity, this::homeChanged);
                return false;
            }
            if (id >= R_HUB && id < R_HUB + HUB_MAX) {
                if (mayChangeHome() && id - R_HUB < hubs.size()) forgetHub(hubs.get(id - R_HUB));
                return false;
            }
            if (id == R_OTHER_ADD) {
                findTvs();
                return false;
            }
            if (id == R_OTHER_LEAVE) {
                askLeave();
                return false;
            }
            if (id >= R_OTHER_TV && id < R_OTHER_TV + OTHER_TV_MAX) {
                askForget(id - R_OTHER_TV);
                return false;
            }
            if (id == R_CLAUDE_PAIR) {
                pairComputer();
                return false;
            }
            if (id == R_CLAUDE_ACTIVITY) {
                StringBuilder lines = new StringBuilder();
                java.text.DateFormat when = android.text.format.DateFormat.getTimeFormat(c);
                for (ClaudeLink.Action a : ClaudeLink.at(c.getFilesDir()).activity()) {
                    if (lines.length() > 0) lines.append('\n');
                    lines.append(when.format(new java.util.Date(a.at))).append("  ").append(a.computer).append(" · ").append(activityWhat(a.what));
                    if (lines.length() > 900) break;
                }
                Sheet.tell(activity, dark, Ui.tr("Claude’s Activity"), lines.length() == 0 ? Ui.tr("Nothing yet.") : lines.toString());
                return false;
            }
            if (id == R_CLAUDE_PAUSE) {
                ClaudeLink link = ClaudeLink.at(c.getFilesDir());
                if (link.pausedUntil() > System.currentTimeMillis()) link.resume();
                else link.pause(System.currentTimeMillis());
                invalidate();
                return false;
            }
            if (id >= R_USAGE && id < R_USAGE + ScreenTime.TOP) return false;
            if (id >= R_OTHER && id < R_COIN) {
                openEnum(id);   // rename, passcode, who they are, remove
                return true;
            }
            if (id == R_ADD_PERSON) {
                openEnum(id);
                return true;
            }
            if (id == R_PHOTO_SOURCE && ImmichPhotos.albums.isEmpty()) {
                // The albums come a moment later: the list opens again with them, if it's still showing.
                ImmichPhotos.loadAlbums(c, () -> {
                    if (screen == PICKER && pickFor == PICK_ENUM && enumRow == R_PHOTO_SOURCE) openEnum(R_PHOTO_SOURCE);
                    cellsDirty = true;
                    invalidate();
                });
            }
            if (isEnum(id)) {
                openEnum(id);
                return true;
            }
            switch (id) {
                case R_TMDB: case R_WATCHMODE: case R_GEMINI: case R_CALENDAR_LINK: case R_COMMUTE_SETUP:
                    if (!may(keyOf(id).access)) return false;
                    openKeyScreen(keyOf(id), id);
                    return true;
                case R_PHONE_REMOTE:
                    openPhoneScreen();
                    return true;
                case R_PICKS_FROM:
                    lockList = false;
                    services.clear();
                    services.addAll(Recs.installedServices(c));
                    screen = PICK_FROM;
                    pickScroll = 0;
                    focus = 0;
                    return true;
                case R_TRAKT:
                    traktOk();
                    return false;
                case R_SCREEN_TIME:
                    grantUsage();
                    return false;
                case R_SWITCH:
                    ProfileManager.lock(c);
                    activity.finish();   // the home screen shows "Who's Watching?"
                    return false;
                case R_CHANGE_PIN:
                    askPin(PIN_OLD, 0, ProfileManager.current(c), id);
                    return true;
                case R_LOCKED_APPS:
                    if (lockNeedsCode()) askPin(PIN_LOCK, THEN_LOCKED_APPS, ProfileManager.current(c), id);
                    else openLockedApps();
                    return true;
                case R_APP_CODE:
                    if (lockNeedsCode()) askPin(PIN_LOCK, THEN_APP_CODE, ProfileManager.current(c), id);
                    else askPin(PIN_APP_NEW, 0, ProfileManager.current(c), id);
                    return true;
                case R_DOCK:
                    shelfSection = section;
                    openShelfEditor(false);
                    return true;
                case R_WALLPAPER:
                    openWallpaperPicker();
                    return true;
                case R_TOP_BUTTONS:
                    openShelfEditor(true);
                    return true;
                case R_PHOTOS_REMOVE:
                    askRemovePhotos();
                    return false;
                case R_TRANSPARENCY:
                    openAccessibility();
                    return false;
                case R_CITY:
                    askCity();
                    return false;
                case R_TV_NAME:
                    Sheet.ask(activity, dark, Ui.tr("Name"), Ui.tr("Living Room"), Ui.tr("Done"), 0, name -> {
                        Prefs.setTvName(name);
                        invalidate();
                    });
                    return false;
                case R_DATE_TIME:
                    openDateTime();
                    return false;
                case R_CHECK:
                    checkLights();
                    return false;
                case R_UPDATES:
                    updateNow();
                    return false;
                case R_FORGET: {
                    ProfileManager.Profile me = ProfileManager.current(c);
                    Sheet.confirm(activity, dark, Ui.trf("Clear Welly’s memory for {name}", "name", me.name),
                            Ui.tr("Clears Welly’s chats, what it learned and this profile’s watch history."), Ui.tr("Clear"), () -> {
                                WellyMemory.of(c, me).wipe();
                                WatchLog.clear(c);
                                say(Ui.trf("Welly’s memory for {name} is cleared.", "name", me.name));
                            });
                    return false;
                }
                case R_HOME:
                    if (busy()) return false;
                    screen = HOME_CHOICE;
                    focus = freeActive() ? 0 : 1;
                    return true;
                case R_SCREENSAVER:
                    pause();
                    activity.showPreview();
                    return false;
                case R_INTRO_PREVIEW:
                    // The whole startup and its sound, then "Who's Watching?", as the home screen comes back.
                    HomeView.replayIntro = true;
                    activity.finish();
                    return false;
                case R_SETUP:
                    // The welcome setup: the home screen shows it as it comes back (Prefs.setupDone false).
                    Prefs.setSetupDone(false);
                    activity.finish();
                    return false;
                case R_CLEAN:
                    if (busy()) return false;
                    askPin(PIN_MANAGER, THEN_CLEAN, ProfileManager.manager(c), id);
                    return true;
                case R_REMOTE:
                    HomeMode.ensureRemoteService(c, 0);   // the buttons work from inside other apps through this service
                    loadApps();
                    screen = REMOTE_KEYS;
                    focus = 0;
                    pickScroll = 0;
                    return true;
                case R_SLEEP:
                    pickScroll = 0;
                    screen = POWER;
                    focus = 0;
                    return true;
                case R_TV_SETTINGS:
                    // As Control Center's TV Settings: where nothing answers the standard request, Android TV's own settings.
                    HomeApps.open(activity, HomeApps.tvSettings(), null);
                    return false;
                case R_TV_CHANNELS: case R_TV_DISPLAY: case R_TV_NETWORK: case R_TV_ACCOUNTS: case R_TV_PRIVACY: case R_TV_APPS:
                case R_TV_SYSTEM: case R_TV_ACCESSIBILITY: case R_TV_REMOTES:
                    openTvPage(id);
                    return false;
                case R_LANGUAGE:
                    openPicker(PICK_LANGUAGE);
                    return true;
                case R_RESET:
                case R_RESTORE: {
                    if (id == R_RESTORE && originalNow()) {
                        say(Ui.tr("The TV’s original home screen is already on."));
                        return false;
                    }
                    if (id == R_RESTORE && busy()) return false;
                    Runnable go = () -> askPin(PIN_MANAGER, id == R_RESET ? THEN_RESET : THEN_RESTORE, ProfileManager.manager(c), id);
                    if (ProfileManager.needsPin(c, ProfileManager.manager(c))) { go.run(); return true; }
                    // Without a manager passcode to ask, the sheet stands in for it.
                    String title = id == R_RESET ? Ui.tr("Reset WellyTV Data") : Ui.tr("Restore Original TV");
                    Sheet.confirm(activity, dark, title, groupFooter(id == R_RESET ? G_RESET : G_RESTORE), title, go);
                    return false;
                }
                case R_PROFILE: case R_GUEST: case R_TOP_SHELF:
                case R_OLLAMA: case R_APP_COUNT: case R_SCREEN_TODAY:
                    return false;   // they only read
                default:
                    adjust(1);
                    return false;
            }
        }

        /** The TV's accessibility settings (reduce motion and the like are the TV's, not changed from here). */
        private void openAccessibility() {
            try {
                activity.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (android.content.ActivityNotFoundException e) {
                activity.startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            }
        }

        /** The TV's date and time page: only there can the time zone be changed. */
        private void openDateTime() {
            try {
                activity.startActivity(new Intent(Settings.ACTION_DATE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (android.content.ActivityNotFoundException e) {
                activity.startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            }
        }

        /** Welly mode: on TCL, first what lets the switch's job start, asking for USB debugging as the switch itself would. */
        private void requestFree() {
            stalled = false;
            final Context app = getContext().getApplicationContext();
            if (!RemoteKeys.TCL) {
                requestedAt = HomeMode.request(app, HomeMode.FREE);
                pendingAt = SystemClock.uptimeMillis();
                return;
            }
            if (allowingBoot) return;
            allowingBoot = true;
            new Thread(() -> {
                HomeMode.allowAutoStart(app, () -> handler.post(() -> say(Ui.tr("Accept “Allow USB debugging?” on the TV (tick “Always allow”)."))));
                handler.post(() -> {
                    allowingBoot = false;
                    requestedAt = HomeMode.request(app, HomeMode.FREE);
                    pendingAt = SystemClock.uptimeMillis();
                });
            }, "auto-start").start();
        }

        private void say(String text) {
            Pill.show(activity, text);
        }

        /** Asks the main process for the original home screen (as Home Screen → Original always did), then shows it. */
        private void requestOriginal() {
            if (!originalNow() && !busy()) {
                requestedAt = HomeMode.request(getContext(), HomeMode.ORIGINAL);
                stalled = false;
                pendingAt = SystemClock.uptimeMillis();
            }
            openSection(S_SYSTEM, R_HOME);
        }

        // MARK: - Clean Up This TV (docs/notes/TVOS-LAUNCHER-MERGE-SPEC.md S1)

        /** Clean Up's rows: these two, then the plan's packages by index. */
        private static final int CLEAN_APPLY = -1, CLEAN_UNDO = -2;
        private final Set<String> cleanOff = new HashSet<>();   // the safe packages ticked to go off
        private long cleanAskedAt, cleanPlanAt = -1;
        private int[] cleanRowIds = new int[0];
        private JSONArray cleanItems = new JSONArray();
        private String cleanError = "", cleanModel = "", cleanFrom = "";
        private int cleanKind;
        private TextPaint cleanMeasure;   // made once, for long package names
        // What the rows show, made again only when the plan, a tick or the language changes (not per frame).
        private String[] cleanLabels = new String[0], cleanValues = new String[0];
        private int cleanTicks, cleanUndo, cleanCacheTicks = -1, cleanCacheGen = -1;
        private long cleanCachePlan = -2;

        /** After the manager's PIN: the screen, and this TV read again (the plan comes back through the state). */
        private void openClean() {
            screen = CLEAN;
            focus = 0;
            pickScroll = 0;
            cleanPlanAt = -1;
            cleanRowIds = new int[0];
            if (busy()) {   // another job is running (a new one would stop it): the last plan, if there is one
                cleanAskedAt = 0;
                return;
            }
            cleanAskedAt = System.currentTimeMillis();
            HomeMode.request(getContext(), HomeMode.CLEAN_SCAN);
            pendingAt = SystemClock.uptimeMillis();
        }

        /** Reads the plan from the state when a newer one arrives (with the poll, not per frame). */
        private void syncClean() {
            JSONObject clean = state.optJSONObject("clean");
            if (clean == null) {
                // Opened while another job ran and there's no plan yet: read the TV now that it's done.
                if (cleanAskedAt == 0 && !busy()) {
                    cleanAskedAt = System.currentTimeMillis();
                    HomeMode.request(getContext(), HomeMode.CLEAN_SCAN);
                    pendingAt = SystemClock.uptimeMillis();
                }
                return;
            }
            long at = clean.optLong("at");
            boolean fresh = at >= cleanAskedAt - 1000;
            if (!fresh || at == cleanPlanAt) return;
            cleanPlanAt = at;
            cleanError = clean.optString("error");
            cleanModel = clean.optString("title");
            cleanKind = clean.optInt("kind");
            String from = cleanKind == Debloat.EXACT ? Ui.trf("CleanYourTV’s list for {model}.", "model", cleanModel)
                    : cleanKind == Debloat.SIMILAR ? Ui.trf("CleanYourTV’s list for a similar TV: {model}.", "model", cleanModel)
                    : Ui.trf("CleanYourTV’s list for the TV with the most apps in common: {model}.", "model", cleanModel);
            cleanFrom = cleanModel.isEmpty() ? "" : from;
            cleanItems = clean.optJSONArray("items");
            if (cleanItems == null) cleanItems = new JSONArray();
            cleanOff.clear();
            for (int i = 0; i < cleanItems.length(); i++) {
                JSONObject o = cleanItems.optJSONObject(i);
                if (o != null && o.optInt("w") == Debloat.SAFE) cleanOff.add(o.optString("p"));
            }
            cleanUndo = HomeMode.stringList(state, "debloated").size();
            List<Integer> ids = new ArrayList<>();
            if (!cleanOff.isEmpty()) ids.add(CLEAN_APPLY);
            if (cleanUndo > 0) ids.add(CLEAN_UNDO);
            for (int i = 0; i < cleanItems.length(); i++) ids.add(i);
            cleanRowIds = new int[ids.size()];
            for (int i = 0; i < cleanRowIds.length; i++) cleanRowIds[i] = ids.get(i);
            // The new plan can be shorter (apps just turned off drop out): keep the scroll and the focus inside it.
            int visible = rowCount();
            pickScroll = Math.max(0, Math.min(pickScroll, cleanRowIds.length - visible));
            focus = Math.min(focus, Math.max(0, visible - 1));
            whyRows = null;
            cellsDirty = true;
        }

        private JSONObject cleanItem(int id) {
            JSONObject o = id >= 0 ? cleanItems.optJSONObject(id) : null;
            return o == null ? new JSONObject() : o;
        }

        private String cleanLabel(int id) {
            if (id == CLEAN_APPLY) return Ui.plural("plural|one:Turn Off {n} App|other:Turn Off {n} Apps", cleanOff.size());
            if (id == CLEAN_UNDO) return Ui.plural("plural|one:Turn {n} App Back On|other:Turn {n} Apps Back On", cleanUndo);
            return cleanItem(id).optString("p");
        }

        private String cleanValue(int id) {
            if (id == CLEAN_APPLY) return "";
            if (id == CLEAN_UNDO) return "";
            JSONObject o = cleanItem(id);
            switch (o.optInt("w")) {
                case Debloat.SAFE: return cleanOff.contains(o.optString("p")) ? Ui.tr("clean|Turn off") : Ui.tr("clean|Keep");
                case Debloat.SYSTEM: return Ui.tr("Part of the system");
                case Debloat.TV_NEEDS: return Ui.tr("The TV needs it");
                case Debloat.WIFI: return Ui.tr("Saved the Wi-Fi");
                case Debloat.HOME: return Ui.tr("A home screen");
                default: return Ui.tr("Not checked");
            }
        }

        private String cleanHint(int id) {
            if (id == CLEAN_APPLY) {
                return Ui.tr("Nothing is uninstalled: they’re only turned off, and Original TV turns them back on.");
            }
            if (id == CLEAN_UNDO) return Ui.tr("Turns back on only what Clean Up turned off.");
            switch (cleanItem(id).optInt("w")) {
                case Debloat.SAFE: return Ui.tr("OK chooses whether this one goes off.");
                case Debloat.SYSTEM: return Ui.tr("Stays on: Android or the TV needs it to start, or it’s a factory menu.");
                case Debloat.TV_NEEDS: return Ui.tr("Stays on: the TV’s inputs or remote use it.");
                case Debloat.WIFI: return Ui.tr("Stays on: turning it off would erase a saved Wi-Fi network.");
                case Debloat.HOME: return Ui.tr("Stays on: only Home Screen switches home screens and screensavers.");
                default: return Ui.tr("Stays on: I couldn’t check what the TV’s inputs need. Try again later.");
            }
        }

        /** OK on Clean Up: an app's tick, or (twice) turning the ticked ones off, or turning Clean Up's back on. */
        private void activateClean() {
            if (busy() || cleanRowIds.length == 0) return;
            int id = cleanRowIds[pickScroll + focus];
            if (id == CLEAN_APPLY) {
                List<String> chosen = new ArrayList<>();
                for (int i = 0; i < cleanItems.length(); i++) {   // in the profile's order
                    String pkg = cleanItem(i).optString("p");
                    if (cleanOff.contains(pkg)) chosen.add(pkg);
                }
                if (chosen.isEmpty()) return;
                Sheet.confirm(activity, dark, Ui.plural("plural|one:Turn Off {n} App|other:Turn Off {n} Apps", chosen.size()),
                        cleanHint(CLEAN_APPLY), Ui.tr("Turn Off"), () -> {
                            HomeMode.requestClean(getContext(), chosen);
                            cleanAskedAt = System.currentTimeMillis();   // the job reads the TV again when it's done
                            pendingAt = SystemClock.uptimeMillis();
                        });
                return;
            } else if (id == CLEAN_UNDO) {
                HomeMode.request(getContext(), HomeMode.UNCLEAN);
            } else {
                JSONObject o = cleanItem(id);
                if (o.optInt("w") != Debloat.SAFE) {
                    say(cleanHint(id));
                    return;
                }
                String pkg = o.optString("p");
                if (!cleanOff.remove(pkg)) cleanOff.add(pkg);
                cleanTicks++;
                return;
            }
            cleanAskedAt = System.currentTimeMillis();   // the job reads the TV again when it's done
            pendingAt = SystemClock.uptimeMillis();
        }

        /** The rows' labels (long package names cut in the middle) and values, for the current plan, ticks and language. */
        private void cleanCache() {
            if (cleanCachePlan == cleanPlanAt && cleanCacheTicks == cleanTicks
                    && cleanCacheGen == Ui.generation && cleanLabels.length == cleanRowIds.length) return;
            cleanCachePlan = cleanPlanAt;
            cleanCacheTicks = cleanTicks;
            cleanCacheGen = Ui.generation;
            if (cleanMeasure == null) cleanMeasure = new TextPaint(rowLabel);
            cleanLabels = new String[cleanRowIds.length];
            cleanValues = new String[cleanRowIds.length];
            for (int i = 0; i < cleanRowIds.length; i++) {
                String label = cleanLabel(cleanRowIds[i]);
                if (rowLabel.measureText(label) > 540 * k) {
                    label = TextUtils.ellipsize(label, cleanMeasure, 540 * k, TextUtils.TruncateAt.MIDDLE).toString();
                }
                cleanLabels[i] = label;
                cleanValues[i] = cleanValue(cleanRowIds[i]);
            }
        }

        // MARK: - PIN pad (docs/notes/MAHITTV-PROFILES-SPEC.md §1.4, §3)

        private static final int PIN_OLD = 0, PIN_NEW = 1, PIN_CONFIRM = 2, PIN_MANAGER = 3,
                PIN_LOCK = 4, PIN_APP_NEW = 5, PIN_APP_CONFIRM = 6;   // App Lock's code, and a new App Passcode
        /** What the manager's PIN was asked for. */
        private static final int THEN_SET = 1, THEN_REMOVE = 2, THEN_RESET = 3, THEN_ORIGINAL = 4, THEN_RESTORE = 5, THEN_CLEAN = 6,
                THEN_LOCKED_APPS = 7, THEN_LOCK_WITH = 8, THEN_APP_CODE = 9, THEN_ROLE = 10, THEN_REMOVE_PERSON = 11;
        // The pad's keys: 72 apart on the full screen, smaller in the sidebar so the ten fit its column (constructor).
        private float PAD_KEY = 72, PAD_GAP = 11, PAD_X;
        private static final float PAD_KEYS_TOP = 560, PAD_DOTS_Y = 420, PAD_DOT_R = 13, PAD_DOT_GAP = 58;
        private static final String[] DIGITS = {"0", "1", "2", "3", "4", "5", "6", "7", "8", "9"};

        private int pinStep, pinThen, pinFromScreen, pinFromRow;
        private String pinTitleText = "", pinReasonText = "";   // made with the rows, not per frame
        private ProfileManager.Profile pinFor;
        private String pinFirst = "", pinMessage = "";
        private final StringBuilder pinDigits = new StringBuilder();
        /** A remote passcode's entry (six arrows: PasscodePad); an older four-digit PIN keeps the digits row below. */
        private final PasscodePad pinPad = new PasscodePad();
        private boolean pinRemote;
        private int pinLen = 4;
        /** The pad's head-shake on a wrong PIN, and its nudge at a dead end (px at 1080p). */
        private final Spring shake = new Spring(Spring.BOUNDARY_BUMP, 0).px();
        /** Each dot pops as its digit lands. */
        private final Spring[] dots = {new Spring(Spring.MICRO_PRESS, 1), new Spring(Spring.MICRO_PRESS, 1),
                new Spring(Spring.MICRO_PRESS, 1), new Spring(Spring.MICRO_PRESS, 1)};

        /**
         * Opens the pad at `step` for `who` (whose PIN changes; for PIN_MANAGER, the profile it's about), from row `fromRow`
         * of this screen. A PIN that isn't there isn't asked: its step is skipped.
         */
        private void askPin(int step, int then, ProfileManager.Profile who, int fromRow) {
            Context c = getContext();
            pinFromScreen = screen;
            pinFromRow = fromRow;
            pinThen = then;
            pinFor = who;
            if (step == PIN_MANAGER && !ProfileManager.needsPin(c, ProfileManager.manager(c))) {
                managerOk();
                return;
            }
            if (step == PIN_OLD && !ProfileManager.needsPin(c, who)) step = PIN_NEW;
            if (step == PIN_LOCK && !AppLock.hasCode(c)) {
                lockOk();
                return;
            }
            startPinStep(step);
        }

        private void startPinStep(int step) {
            if (screen != PIN_PAD) focus = 1;
            pinStep = step;
            Context c = getContext();
            // New passcodes are remote ones; one being checked is typed the way it was made.
            switch (step) {
                case PIN_OLD: pinRemote = ProfileManager.remotePin(c, pinFor); pinLen = ProfileManager.pinLength(c, pinFor); break;
                case PIN_MANAGER: {
                    ProfileManager.Profile m = ProfileManager.manager(c);
                    pinRemote = ProfileManager.remotePin(c, m);
                    pinLen = ProfileManager.pinLength(c, m);
                    break;
                }
                case PIN_LOCK: pinRemote = AppLock.remoteCode(c); pinLen = AppLock.codeLength(c); break;
                default: pinRemote = true; pinLen = PasscodePad.REMOTE_LENGTH;
            }
            if (!pinRemote) pinLen = 4;
            pinPad.start(pinRemote, pinLen);
            if (pinRemote) focus = 0;   // one place: the pad (its arrows type)
            pinDigits.setLength(0);
            pinMessage = "";
            for (Spring s : dots) s.snap(1);
            screen = PIN_PAD;
        }

        /** Back from the pad: to the row it was opened from. */
        private void leavePin() {
            pinDigits.setLength(0);
            pinMessage = "";
            if (pinFromScreen == HOME_CHOICE) {
                screen = HOME_CHOICE;
                focus = 1;
            } else {
                openSection(section, pinFromRow);
            }
            for (Spring s : pop) s.snap(0);
        }

        private String pinTitle() {
            Context c = getContext();
            switch (pinStep) {
                case PIN_OLD: return Ui.tr("Enter Passcode");
                case PIN_NEW: return pinFor.id.equals(ProfileManager.current(c).id) ? Ui.tr("Enter a New Passcode")
                        : Ui.trf("Enter a New Passcode for {name}", "name", pinFor.name);
                case PIN_CONFIRM: return Ui.tr("Enter the New Passcode Again");
                case PIN_LOCK: return Ui.tr("Enter Passcode");
                case PIN_APP_NEW: return Ui.tr("Enter a New App Passcode");
                case PIN_APP_CONFIRM: return Ui.tr("Enter the New Passcode Again");
                default: return Ui.trf("Enter {name}’s Passcode", "name", ProfileManager.manager(c).name);
            }
        }

        private String pinReason() {
            if (pinStep == PIN_LOCK || pinStep == PIN_APP_NEW || pinStep == PIN_APP_CONFIRM) return Ui.tr("App Lock");
            if (pinStep != PIN_MANAGER) return pinFor.name;
            switch (pinThen) {
                case THEN_SET: return Ui.trf("To set {name}’s passcode", "name", pinFor.name);
                case THEN_REMOVE: return Ui.trf("To remove {name}’s passcode", "name", pinFor.name);
                case THEN_ROLE: return Ui.trf("To change what {name} can do", "name", pinFor.name);
                case THEN_REMOVE_PERSON: return Ui.trf("To remove {name}", "name", pinFor.name);
                case THEN_RESET: return Ui.tr("To reset all WellyTV data");
                case THEN_CLEAN: return Ui.tr("To clean up this TV");
                default: return Ui.tr("To restore the TV’s original home screen");
            }
        }

        /** The pad's own keys: digits (the remote's number keys too), ← →, Back (deletes, then leaves). OK goes on to activate. */
        private boolean pinKey(KeyEvent e, boolean down) {
            int code = e.getKeyCode();
            if (pinRemote) {   // six arrows: nothing on screen shows which (PasscodePad); Back erases, then leaves
                switch (pinPad.key(e)) {
                    case PasscodePad.COMPLETE:
                        pinMessage = "";
                        handler.postDelayed(this::submitPin, 160);   // the last dot shows first
                        break;
                    case PasscodePad.BACK:
                        leavePin();
                        spoken.focusMoved();
                        break;
                    case PasscodePad.TYPED:
                        pinMessage = "";
                        break;
                    default:
                        break;
                }
                invalidate();
                return code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_DEL || code == KeyEvent.KEYCODE_DPAD_UP
                        || code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_DPAD_LEFT
                        || code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_DPAD_CENTER
                        || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
                        || code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9;
            }
            int n = code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9 ? code - KeyEvent.KEYCODE_0
                    : code >= KeyEvent.KEYCODE_NUMPAD_0 && code <= KeyEvent.KEYCODE_NUMPAD_9 ? code - KeyEvent.KEYCODE_NUMPAD_0 : -1;
            if (n >= 0) {
                if (down && e.getRepeatCount() == 0) {
                    focus = n;
                    typeDigit(n);
                    invalidate();
                }
                return true;
            }
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_LEFT:
                case KeyEvent.KEYCODE_DPAD_RIGHT: {
                    if (!down) return true;
                    int dir = code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1;
                    if (focus + dir < 0 || focus + dir > 9) {
                        shake.impulse(dir * Spring.BUMP_VELOCITY * 0.4f);   // a dead end: the row leans and comes back
                        Click.boundary();
                    } else {
                        focus += dir;
                        spoken.focusMoved();
                    }
                    invalidate();
                    return true;
                }
                case KeyEvent.KEYCODE_DPAD_UP:
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    return true;   // one row
                case KeyEvent.KEYCODE_DEL:
                    if (down && pinDigits.length() > 0) pinDigits.setLength(pinDigits.length() - 1);
                    invalidate();
                    return true;
                case KeyEvent.KEYCODE_BACK:
                    if (down) {
                        if (e.getRepeatCount() == 0) backDown = true;
                        return true;
                    }
                    if (backDown && !e.isCanceled()) {
                        if (pinDigits.length() > 0) pinDigits.setLength(pinDigits.length() - 1);
                        else leavePin();
                    }
                    backDown = false;
                    invalidate();
                    spoken.focusMoved();
                    return true;
                default:
                    return false;
            }
        }

        private ProfileManager.Profile pinChecked() {
            return pinStep == PIN_MANAGER ? ProfileManager.manager(getContext()) : pinFor;
        }

        private void typeDigit(int n) {
            if (pinRemote) return;
            boolean checks = pinStep == PIN_OLD || pinStep == PIN_MANAGER || pinStep == PIN_LOCK;
            if (checks && (pinStep == PIN_LOCK ? AppLock.waitLeft(getContext()) : ProfileManager.waitLeft(pinChecked())) > 0) {
                if (pinStep == PIN_LOCK) wrongLock(); else wrongPin(pinChecked());
                return;
            }
            if (pinDigits.length() >= 4) return;
            pinDigits.append(DIGITS[n]);
            Spring dot = dots[pinDigits.length() - 1];
            dot.snap(1.35f);
            dot.target = 1;
            pinMessage = "";
            if (pinDigits.length() == 4) handler.postDelayed(this::submitPin, 160);   // the fourth dot shows first
        }

        private void submitPin() {
            String d = pinRemote ? pinPad.code() : pinDigits.toString();
            if (screen != PIN_PAD || d.length() != pinLen) return;
            Context c = getContext();
            switch (pinStep) {
                case PIN_LOCK:
                    if (AppLock.check(c, d)) lockOk(); else wrongLock();
                    break;
                case PIN_APP_NEW:
                    pinFirst = d;
                    startPinStep(PIN_APP_CONFIRM);
                    break;
                case PIN_APP_CONFIRM:
                    if (d.equals(pinFirst)) {
                        AppLock.setAppCode(c, d);
                        if (AppLock.WITH_APP.equals(pendingWith)) AppLock.setWith(c, AppLock.WITH_APP);
                        pendingWith = "";
                        AppLock.profileChanged(c);
                        lockVerified = true;
                        say(Ui.tr("App Passcode changed."));
                        leavePin();
                    } else {
                        startPinStep(PIN_APP_NEW);
                        fail(Ui.tr("The passcodes didn’t match. Try again."));
                    }
                    break;
                case PIN_OLD:
                    if (ProfileManager.checkPin(c, pinFor, d)) startPinStep(PIN_NEW); else wrongPin(pinFor);
                    break;
                case PIN_MANAGER: {
                    ProfileManager.Profile manager = ProfileManager.manager(c);
                    if (ProfileManager.checkPin(c, manager, d)) managerOk(); else wrongPin(manager);
                    break;
                }
                case PIN_NEW:
                    pinFirst = d;
                    startPinStep(PIN_CONFIRM);
                    break;
                default:   // PIN_CONFIRM
                    if (d.equals(pinFirst)) {
                        ProfileManager.setPin(c, pinFor, d);
                        AppLock.profileChanged(c);   // the remote's buttons know whether there's a code to ask
                        say(pinFor.id.equals(ProfileManager.current(c).id) ? Ui.tr("Your passcode is changed.")
                                : Ui.trf("{name}’s passcode is set.", "name", pinFor.name));
                        leavePin();
                    } else {
                        startPinStep(PIN_NEW);
                        fail(Ui.tr("The passcodes didn’t match. Try again."));
                    }
            }
            invalidate();
            spoken.focusMoved();
        }

        /** The manager's PIN was right (or there is none): what it was asked for. */
        private void managerOk() {
            Context c = getContext();
            switch (pinThen) {
                case THEN_SET:
                    startPinStep(PIN_NEW);
                    return;
                case THEN_REMOVE:
                    ProfileManager.setPin(c, pinFor, "");
                    say(Ui.trf("{name} has no passcode now.", "name", pinFor.name));
                    leavePin();
                    return;
                case THEN_ROLE:
                    if (ProfileManager.setRole(c, pinFor, pendingRole)) {
                        if (ProfileManager.KIDS.equals(pendingRole)) WellyMemory.of(c, pinFor).setLearn(false, System.currentTimeMillis());   // as a child added new
                        say(Ui.trf("{name} is changed.", "name", pinFor.name) + childNote(pendingRole));
                    } else {
                        say(Ui.tr("This TV needs at least one manager."));
                    }
                    leavePin();
                    return;
                case THEN_REMOVE_PERSON:
                    say(ProfileManager.remove(c, pinFor) ? Ui.trf("{name} is removed.", "name", pinFor.name) : Ui.tr("This TV needs at least one manager."));
                    leavePin();
                    return;
                case THEN_RESET:
                    ProfileManager.resetAll(c);
                    activity.finish();   // the home screen, locked: "Who's Watching?" with the default profiles
                    return;
                case THEN_CLEAN:
                    pinDigits.setLength(0);
                    openClean();
                    for (Spring s : pop) s.snap(0);
                    return;
                default:   // THEN_ORIGINAL, THEN_RESTORE
                    pinDigits.setLength(0);
                    requestOriginal();
                    for (Spring s : pop) s.snap(0);
            }
        }

        private void wrongLock() {
            long wait = AppLock.waitLeft(getContext());
            fail(wait > 0 ? Ui.trf("Too many tries. Wait {n} s.", "n", (wait + 999) / 1000) : Ui.tr("Wrong passcode. Try again."));
        }

        private void wrongPin(ProfileManager.Profile p) {
            long wait = ProfileManager.waitLeft(p);
            fail(wait > 0 ? Ui.trf("Too many tries. Wait {n} s.", "n", (wait + 999) / 1000) : Ui.tr("Wrong passcode. Try again."));
        }

        /** Wrong: the head-shake (±18 px), the knock, the dots clear and the message says why. */
        private void fail(String message) {
            pinMessage = message;
            pinDigits.setLength(0);
            if (pinRemote) pinPad.fail();
            for (Spring s : dots) s.snap(1);
            shake.impulse(Spring.BUMP_VELOCITY);
            Click.boundary();
            announceForAccessibility(message);
        }

        private void drawPinPad(Canvas c, float dt) {
            shake.step(dt);
            for (Spring s : dots) s.step(dt);
            if (pinRemote) {
                drawRemotePad(c, dt);
                return;
            }
            float dx = shake.value * k, x0 = LIST_X * k, mid = (LIST_X + LIST_R) / 2f * k;
            drawPinTitle(c, x0, mid, dx);
            white.setColor(primary);
            ring.setColor(Ui.alpha(primary, 0.55f));
            for (int i = 0; i < 4; i++) {
                float cx = mid + (i - 1.5f) * PAD_DOT_GAP * k + dx, cy = PAD_DOTS_Y * k, r = PAD_DOT_R * k * dots[i].value;
                c.drawCircle(cx, cy, r, i < pinDigits.length() ? white : ring);
            }
            if (!pinMessage.isEmpty()) Rtl.text(c, pinMessage, mid - warn.measureText(pinMessage) / 2 + dx, (PAD_DOTS_Y + 74) * k, warn);
            // The keys: grouped glass squircles; the focused one a white key lifted 1.12×.
            for (int i = 0; i < 10; i++) {
                float f = Ui.clamp(pop[i].value), s = 1 + 0.12f * f;
                float cx = (PAD_X + i * (PAD_KEY + PAD_GAP) + PAD_KEY / 2) * k + dx, cy = (PAD_KEYS_TOP + PAD_KEY / 2) * k;
                float half = PAD_KEY / 2 * k * s, r = 20 * k * s;
                tmp.set(cx - half, cy - half, cx + half, cy + half);
                if (f > 0.01f) {
                    tmp.offset(0, 8 * k * f);
                    shadow.setColor(Ui.alpha(0xFF000000, 0.3f * f));
                    c.drawRoundRect(tmp, r, r, shadow);
                    tmp.offset(0, -8 * k * f);
                }
                c.drawRoundRect(tmp, r, r, groupFill);
                c.drawRoundRect(tmp, r, r, groupRim);
                if (f > 0.01f) {
                    white.setColor(Ui.alpha(0xFFFFFFFF, f));
                    c.drawRoundRect(tmp, r, r, white);
                }
                digit.setColor(blend(primary, INK, f));
                Rtl.text(c, DIGITS[i], cx, cy + Ui.halfCap(digit), digit);
            }
        }

        /** The pad's title and why it's asked: the title centred at the top and the reason over the dots (tvOS). */
        private void drawPinTitle(Canvas c, float x0, float mid, float dx) {
            rowLabel.setColor(secondary);
            if (sidebar) {
                Rtl.text(c, pinTitleText, x0 + dx, TITLE_BASE * k, paneTitle);
                Rtl.text(c, pinReasonText, x0 + dx, (TITLE_BASE + 54) * k, rowLabel);
                return;
            }
            drawTitle(c, pinTitleText);
            Rtl.text(c, pinReasonText, mid - rowLabel.measureText(pinReasonText) / 2, (PAD_DOTS_Y - 110) * k, rowLabel);
        }

        /** A remote passcode: the six lines that become dots, how to type it, or what went wrong. */
        private void drawRemotePad(Canvas c, float dt) {
            if (pinPad.step(dt, true)) invalidate();
            float dx = pinPad.shakeX(k), x0 = LIST_X * k, mid = (LIST_X + LIST_R) / 2f * k;
            drawPinTitle(c, x0, mid, dx);
            pinPad.draw(c, mid, PAD_DOTS_Y * k, k, primary, GREEN, dark, 1);
            if (!pinMessage.isEmpty()) {
                Rtl.text(c, pinMessage, mid - warn.measureText(pinMessage) / 2 + dx, (PAD_DOTS_Y + 84) * k, warn);
            } else {
                String hint = Ui.tr("Use ↑ ↓ ← → on your remote");
                rowLabel.setColor(tertiary);
                Rtl.text(c, hint, mid - rowLabel.measureText(hint) / 2, (PAD_DOTS_Y + 84) * k, rowLabel);
            }
        }

        /** "auto", then English and every language with a catalogue. */
        static String[] languageChoices() {
            String[] all = Ui.languages();
            String[] v = new String[all.length + 1];
            v[0] = "auto";
            System.arraycopy(all, 0, v, 1, all.length);
            return v;
        }

        /**
         * What the focused screen's row `i` needs from the TV (Capabilities.NEED_…), or null. A new option that needs
         * something adds its line here; drawing, keys and TalkBack then treat it as unavailable where the TV lacks it.
         */
        private String need(int i) {
            switch (screen) {
                case SECTION: {
                    return Catalog.need(rows[pickScroll + i]);
                }
                case POWER: {
                    int id = powerRows()[i];
                    return id == P_WHERE ? Capabilities.NEED_OVERLAY : null;
                }
                case SHELF_EDIT: {   // only to add it: one already among the buttons can still move or go
                    String key = shelfRows.get(pickScroll + i)[0];
                    return editingTop && HomeApps.TOP_LIVE.equals(key) && !shelfOrder.contains(key) ? Capabilities.NEED_LIVE_TV : null;
                }
                default:
                    return null;
            }
        }

        /** Why row `i` can't be used here, for the person to read; null where it works. */
        private String unavailable(int i) {
            int n = rowCount();
            if (i < 0 || i >= n) return null;
            int where = screen == SECTION ? screen * 16 + section : screen;
            if (whyRows == null || whyRows.length != n || whyScreen != where || whyScroll != pickScroll) {
                whyRows = new String[n];
                whyScreen = where;
                whyScroll = pickScroll;
                for (int r = 0; r < n; r++) {
                    String need = need(r);
                    int id = screen == SECTION ? rows[pickScroll + r] : 0;
                    whyRows[r] = id >= R_COIN && id < R_LIGHT && !Prefs.quotes()
                            ? Ui.tr("Turn on the Quotes widget to pick its coins.")
                            : need == null ? null : Capabilities.missing(getContext(), need);
                }
            }
            return whyRows[i];
        }

        /** OK on an unavailable row: a toast says why; false if it isn't unavailable. */
        private boolean tellWhy() {
            String why = unavailable(focus);
            if (why != null) Pill.show(activity, why);
            return why != null;
        }

        /**
         * Sleep Timer's rows, by what they set: the timer, whether it shows on screen and (where it shows over other
         * apps) where. Values are picked from lists (OK), as on the TV's own settings; ← → step them.
         */
        private static final int P_SLEEP = 0, P_SHOW = 1, P_WHERE = 2;

        private int[] powerRows() {
            return new int[] {P_SLEEP};   // the time left shows in the dynamic dot only, so no Show or Position rows
        }

        private int powerRow() {
            int[] rows = powerRows();
            return rows[Math.min(focus, rows.length - 1)];
        }

        private int powerFocus(int id) {
            int[] rows = powerRows();
            for (int i = 0; i < rows.length; i++) if (rows[i] == id) return i;
            return 0;
        }

        private String[] powerLabels() {
            int[] rows = powerRows();
            String[] out = new String[rows.length];
            for (int i = 0; i < rows.length; i++) {
                switch (rows[i]) {
                    case P_SLEEP: out[i] = Ui.tr("Sleep Timer"); break;
                    case P_SHOW: out[i] = Ui.tr("Show Time Left"); break;
                    default: out[i] = Ui.tr("Position");
                }
            }
            return out;
        }

        private String[] powerValues() {
            int[] rows = powerRows();
            String[] out = new String[rows.length];
            for (int i = 0; i < rows.length; i++) {
                switch (rows[i]) {
                    case P_SLEEP: out[i] = sleepLeft == 0 ? Ui.tr("Off") : Ui.trf("{time} left", "time", SleepTimer.duration(sleepLeft)); break;
                    case P_SHOW: out[i] = onOff(Prefs.sleepShown()); break;
                    default: out[i] = SleepOverlay.placeName(Prefs.sleepPlace());
                }
            }
            return out;
        }

        /** OK on a Sleep Timer row: its list of choices, or (on a switch) the other value. */
        private void activatePower() {
            Context c = getContext();
            List<String[]> list = new ArrayList<>();
            switch (powerRow()) {
                case P_SLEEP:
                    list.add(new String[] {"0", Ui.tr("Off")});
                    for (int m : new int[] {5, 10, 15, 20, 30, 45, 60, 90, 120, 180, 240}) {
                        list.add(new String[] {String.valueOf(m), SleepTimer.duration(m)});
                    }
                    int left = SleepTimer.minutesLeft(c);
                    openChoices(PICK_SLEEP, list, String.valueOf(left));
                    return;
                case P_WHERE:
                    for (int i = 0; i < SleepOverlay.PLACES; i++) list.add(new String[] {String.valueOf(i), SleepOverlay.placeName(i)});
                    openChoices(PICK_PLACE, list, String.valueOf(Prefs.sleepPlace()));
                    return;
                default:
                    adjust(1);
            }
        }

        private void openChoices(int which, List<String[]> list, String now) {
            choices.clear();
            choices.addAll(list);
            choiceNow = now;
            openPicker(which);
        }

        /** OK in a Sleep Timer picker: applied, and back to its row. */
        private void pickPower() {
            Context c = getContext();
            String[] choice = choices.get(pickScroll + focus);
            int row = pickFor == PICK_SLEEP ? P_SLEEP : P_WHERE;
            if (pickFor == PICK_SLEEP) {
                SleepTimer.set(c, Integer.parseInt(choice[0]));
                sleepLeft = SleepTimer.minutesLeft(c);
            } else {
                Prefs.setSleepPlace(Integer.parseInt(choice[0]));
                SleepOverlay.update(c);
            }
            pickScroll = 0;
            screen = POWER;
            focus = powerFocus(row);
        }

        private String[] listLabels() {
            if (screen == REMOTE_KEYS) return keyLabels();
            if (screen == POWER) return powerLabels();
            String[] out = new String[rows.length];
            for (int i = 0; i < out.length; i++) out[i] = rowName(rows[i]);
            return out;
        }

        private String[] listValues() {
            if (screen == REMOTE_KEYS) return keyValues();
            if (screen == POWER) return powerValues();
            String[] out = new String[rows.length];
            for (int i = 0; i < out.length; i++) out[i] = rowState(rows[i]);
            return out;
        }

        private static String onOff(boolean on) {
            return on ? Ui.tr("On") : Ui.tr("Off");
        }

        /**
         * Remote Buttons' rows: each button, and (where the remote allows it, RemoteKeys.doublePress) the same button
         * pressed twice and held. Row r is button r / 3 (r with neither); r % 3 is 0 (press), 1 (twice) or 2 (held).
         */
        private int keyRowCount() {
            return Prefs.KEYS.length * keyRowsPerButton();
        }

        private static int keyRowsPerButton() {
            return RemoteKeys.doublePress() ? 3 : 1;
        }

        private int keyOfRow(int row) {
            return row / keyRowsPerButton();
        }

        private boolean twiceRow(int row) {
            return RemoteKeys.doublePress() && row % 3 == 1;
        }

        private boolean heldRow(int row) {
            return RemoteKeys.doublePress() && row % 3 == 2;
        }

        /** A second or held app: "Off" (none) is a choice there. */
        private boolean optionalRow(int row) {
            return twiceRow(row) || heldRow(row);
        }

        private String keyRowApp(int row) {
            int key = Prefs.KEYS[keyOfRow(row)];
            return heldRow(row) ? Prefs.keyLongApp(key) : twiceRow(row) ? Prefs.keyDoubleApp(key) : Prefs.keyApp(key);
        }

        private void setKeyRowApp(int row, String pkg) {
            int key = Prefs.KEYS[keyOfRow(row)];
            if (heldRow(row)) Prefs.setKeyLongApp(key, pkg);
            else if (twiceRow(row)) Prefs.setKeyDoubleApp(key, pkg);
            else Prefs.setKeyApp(key, pkg);
            keyVersion++;
        }

        /** Back on Remote Buttons at row `row`, scrolled so it shows. */
        private void focusKeyRow(int row) {
            screen = REMOTE_KEYS;
            keyVersion++;   // read the choices again on the way in
            pickScroll = Math.max(0, Math.min(row - SETTINGS_VISIBLE + 1, keyRowCount() - SETTINGS_VISIBLE));
            pickScroll = Math.max(0, Math.min(pickScroll, row));
            focus = row - pickScroll;
        }

        // Remote Buttons' labels and values, made again only when a choice, the app list or the language changes:
        // reading a choice checks remote-keys.txt, so not per row per frame.
        private String[] keyLabelCache, keyValueCache;
        private int keyVersion, keyCacheVersion = -1, keyCacheGen = -1;

        private void keyCache() {
            if (keyLabelCache != null && keyCacheVersion == keyVersion && keyCacheGen == Ui.generation) return;
            keyCacheVersion = keyVersion;
            keyCacheGen = Ui.generation;
            keyLabelCache = makeKeyLabels();
            keyValueCache = makeKeyValues();
        }

        private String[] keyLabels() {
            keyCache();
            return keyLabelCache;
        }

        private String[] keyValues() {
            keyCache();
            return keyValueCache;
        }

        private String[] makeKeyLabels() {
            String[] buttons = buttonLabels();
            if (!RemoteKeys.doublePress()) return buttons;
            String[] out = new String[buttons.length * 3];
            for (int i = 0; i < buttons.length; i++) {
                out[3 * i] = buttons[i];
                out[3 * i + 1] = Ui.trf("{button}, pressed twice", "button", buttons[i]);
                out[3 * i + 2] = Ui.trf("{button}, held", "button", buttons[i]);
            }
            return out;
        }

        private String[] buttonLabels() {
            if (RemoteKeys.GOOGLE_STREAMER) return new String[] {Ui.tr("YouTube button"), Ui.tr("Netflix button"),
                    Ui.tr("Custom button") + " \u2605"};
            if (RemoteKeys.JVC_SKYWORTH) return new String[] {Ui.tr("Inputs"), Ui.tr("Settings button")};
            if (RemoteKeys.HISENSE) return new String[] {Ui.tr("Prime Video button"), Ui.tr("YouTube button"),
                    Ui.tr("Disney+ button"), Ui.tr("All Apps button"), Ui.tr("Settings button"), Ui.tr("Profile button")};
            if (RemoteKeys.STEM_NETFLIX) return new String[] {Ui.tr("Netflix button")};
            if (RemoteKeys.KTC) return new String[] {Ui.tr("Tabii button")};
            if (RemoteKeys.XIAOMI_PATCHWALL_ONLY) return new String[] {Ui.tr("PatchWall button")};
            if (RemoteKeys.XIAOMI) return new String[] {Ui.tr("Mi button"), Ui.tr("YouTube button"), Ui.tr("PatchWall button"),
                    Ui.tr("Okko button"), Ui.tr("VK button"), Ui.tr("Rutube button"), Ui.tr("KION button"),
                    Ui.tr("Wink button"), Ui.tr("IVI button")};
            if (RemoteKeys.SONY) return new String[] {Ui.tr("BRAVIA CORE button"),
                    Ui.tr("Netflix button"), Ui.tr("Disney+ button"),
                    Ui.tr("Prime Video button"), Ui.tr("YouTube button"),
                    Ui.tr("Crunchyroll button"), Ui.tr("Google Play button"), Ui.tr("SonyLIV button")};
            return new String[] {Ui.tr("Netflix button"), Ui.tr("YouTube button"),
                    Ui.tr("Prime Video button"), Ui.tr("TCL Channel button"), Ui.tr("Settings button")};
        }

        private String[] makeKeyValues() {
            String[] v = new String[keyRowCount()];
            for (int i = 0; i < v.length; i++) {
                String pkg = keyRowApp(i);
                int at = appPkgs.indexOf(pkg);
                v[i] = optionalRow(i) && pkg.isEmpty() ? Ui.tr("Off") : at >= 0 ? appLabels.get(at) : Ui.tr("Not installed");
            }
            return v;
        }

        /** Installed TV apps, by name, after "Nothing": what a remote button can open. */
        private void loadApps() {
            List<String[]> found = new ArrayList<>();
            for (String[] app : HomeApps.launchable(getContext())) {
                if (!app[0].equals(getContext().getPackageName())) found.add(app);
            }
            Collections.sort(found, (a, b) -> a[1].toLowerCase(Locale.ROOT).compareTo(b[1].toLowerCase(Locale.ROOT)));
            appPkgs.clear();
            appLabels.clear();
            appPkgs.add("");
            // An empty choice leaves the key to the system's receiver.
            appLabels.add(RemoteKeys.GOOGLE_STREAMER ? Ui.tr("Google default")
                    : RemoteKeys.SONY ? Ui.tr("Sony default") : RemoteKeys.XIAOMI ? Ui.tr("Xiaomi default") : Ui.tr("Nothing"));
            if (RemoteKeys.JVC_SKYWORTH) {
                appPkgs.add(Prefs.TV_SHORTCUTS);
                appLabels.add(Ui.tr("Inputs"));
                appPkgs.add(Prefs.QUICK_SETTINGS);
                appLabels.add(Ui.tr("Quick Settings"));
            }
            if (RemoteKeys.TCL) {
                appPkgs.add(Prefs.QUICK_PANEL);
                appLabels.add(Ui.tr("Quick Settings"));
                // The Settings button's default, listed even where TV Settings has no launcher entry.
                boolean listed = false;
                for (String[] f : found) listed |= f[0].equals("com.android.tv.settings");
                if (!listed) {
                    appPkgs.add("com.android.tv.settings");
                    appLabels.add(Ui.tr("TV Settings"));
                }
            }
            // On Xiaomi the Mi button is the remote's Home button: it can open this home screen.
            if (RemoteKeys.XIAOMI) {
                appPkgs.add(HomeMode.PKG);
                appLabels.add("WellyTV");
            }
            if (RemoteKeys.HISENSE || RemoteKeys.GOOGLE_STREAMER) {
                appPkgs.add(Prefs.ALL_APPS);
                appLabels.add(Ui.tr("All Apps"));
            }
            for (String[] f : found) {
                appPkgs.add(f[0]);
                appLabels.add(f[1]);
            }
            keyVersion++;
        }

        /** OK on a switch (or a Sleep Timer row): the other value, or the next one. */
        private static final int[] KIDS_LIMITS = {0, 30, 60, 90, 120, 180};

        private void adjust(int dir) {
            // Refused or without Welly mode, Now Playing (and the two Other TVs switches) can still be turned off (and the refusal is then forgotten).
            boolean turnOff = screen == SECTION && (rows[focus] == R_PLAYING && Prefs.nowPlaying() || rows[focus] == R_OTHER_CONT && Prefs.handoffOffer()
                    || rows[focus] == R_OTHER_SHARE && Prefs.handoffShare());
            if (unavailable(focus) != null && !turnOff) return;
            if (screen == POWER) {
                int row = powerRow();
                if (row == P_SLEEP) {
                    SleepTimer.step(getContext(), dir);
                    sleepLeft = SleepTimer.minutesLeft(getContext());
                } else if (row == P_SHOW) {
                    Prefs.setSleepShown(!Prefs.sleepShown());
                    SleepOverlay.update(getContext());
                } else if (row == P_WHERE) {
                    Prefs.setSleepPlace((Prefs.sleepPlace() + dir + SleepOverlay.PLACES) % SleepOverlay.PLACES);
                    SleepOverlay.update(getContext());
                }
                focus = powerFocus(row);   // rows come and go with the switches above them
                return;
            }
            if (screen == PICK_FROM) {
                toggleService();
                return;
            }
            if (screen != SECTION) return;
            int id = rows[focus];
            if (id >= R_LIGHT && id < R_MORE || id >= R_HUB && id < R_HUB + HUB_MAX || id >= R_OTHER_TV && id < R_OTHER_TV + OTHER_TV_MAX) return;   // ← → change nothing here
            if (isSwitch(id)) {   // its sound as it flips: rising on, falling off
                Click k = Click.current();
                if (k != null) k.toggle(!switchOn(id));
            }
            if (id == R_KIDS_LIMIT) {   // Off, 30 min … 3 h, and round
                int i = java.util.Arrays.binarySearch(KIDS_LIMITS, AppLock.dailyLimit(getContext()));
                int n = KIDS_LIMITS.length;
                AppLock.setDailyLimit(getContext(), KIDS_LIMITS[((i < 0 ? 0 : i) + dir + n) % n]);
                return;
            }
            Context c = getContext();
            Catalog.flip(c, id);
            switch (id) {
                case R_QUOTES:
                    layoutSection();   // the coins' footer comes or goes
                    break;
                case R_SYSTEM_APPS:
                    appCount = -1;
                    countApps();
                    break;
                case R_GLOW: case R_CLAUDE:
                    openSection(section, id);   // Glow Style, or Connect Claude's rows, come and go with it
                    break;
                case R_GLANCE_CALENDAR: case R_GLANCE_COMMUTE: {
                    int row = id == R_GLANCE_CALENDAR ? R_CALENDAR_LINK : R_COMMUTE_SETUP;
                    openSection(section, id);   // its row comes and goes with it
                    if (!Catalog.switchOn(c, id) || keyOf(row).has(c)) break;
                    if (may(keyOf(row).access)) openKeyScreen(keyOf(row), row);   // what it needs, right away
                    else Pill.show(activity, Ui.tr("Only the manager’s profile can set this up."));
                    break;
                }
                case R_GLANCE_CUSTOM:
                    if (Catalog.switchOn(c, id)) new Thread(() -> {   // what to send from a computer, if it isn't there yet
                        String hint = Catalog.hint(c, id);
                        if (hint != null) post(() -> Pill.show(activity, hint));
                    }).start();
                    break;
                case R_GLANCE_BATTERY:
                    // Android 12+: the paired devices need Nearby devices, asked once here as it's turned on.
                    if (Prefs.glanceBattery() && android.os.Build.VERSION.SDK_INT >= 31 && c instanceof android.app.Activity
                            && c.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        ((android.app.Activity) c).requestPermissions(new String[] {android.Manifest.permission.BLUETOOTH_CONNECT}, 41);
                    }
                    break;
                default:
                    break;
            }
        }

        private void askCity() {
            if (Ui.tr("Searching…").equals(cityStatus)) return;
            Sheet.ask(activity, dark, Ui.tr("City"), Ui.tr("Type the city’s name"), Ui.tr("Search"), 0, this::searchCity);
        }

        // MARK: - My Photos (sent from a computer: tools/photos.py)

        /** OK on My Photos: asks, then deletes them all. */
        private void askRemovePhotos() {
            int n = Photos.files(getContext()).size();
            if (n == 0) return;
            Sheet.confirm(activity, dark, Ui.plural("plural|one:Remove {n} photo?|other:Remove {n} photos?", n), null, Ui.tr("Remove"), () -> {
                Photos.removeAll(getContext());
                if (screen == SECTION && section == P_PHOTOS) openSection(P_PHOTOS, R_PHOTOS);
                invalidate();
                spoken.focusMoved();
            });
        }

        private void searchCity(String name) {
            if (name.trim().isEmpty()) return;
            cityStatus = Ui.tr("Searching…");
            invalidate();
            new Thread(() -> {
                List<String[]> found;
                String error;
                try {
                    found = HomeData.findCity(name);
                    error = found.isEmpty() ? Ui.tr("No city with that name.") : "";
                } catch (Exception e) {
                    found = new ArrayList<>();
                    error = Ui.trf("Couldn’t search now: {error}", "error", Ui.why(e));
                    AppLog.w("city search: " + e.getMessage());
                }
                List<String[]> result = found;
                String message = error;
                handler.post(() -> {
                    cityStatus = message;
                    if (!result.isEmpty() && screen == SECTION && section == S_LOCATION) {
                        cities.clear();
                        cities.addAll(result);
                        openPicker(PICK_CITY);
                        spoken.focusMoved();
                    }
                    invalidate();
                    if (!message.isEmpty()) handler.postDelayed(() -> { cityStatus = ""; invalidate(); }, 4000);
                });
            }).start();
        }

        private boolean scrolling() {
            return screen == PICKER || screen == SHELF_EDIT || screen == CLEAN || screen == REMOTE_KEYS || screen == PICK_FROM;
        }

        private int listSize() {
            return screen == SHELF_EDIT ? shelfRows.size() : screen == CLEAN ? cleanRowIds.length
                    : screen == REMOTE_KEYS ? keyRowCount() : screen == PICK_FROM ? services.size() : pickLabels.size();
        }

        // MARK: - Keys, picks and sign-ins from upstream

        /** Only the manager changes a key, a sign-in or a choice for the whole TV (RowAccess). */
        private boolean may(String row) {
            ProfileManager.Profile me = ProfileManager.current(getContext());
            return RowAccess.mayOpen(row, me.manager(), me.guest());
        }

        private static String keyLabel(int id) {
            return id == K_NEW ? Ui.tr("New code") : id == K_TYPE ? Ui.tr("Type it with the remote")
                    : id == K_PHONE_TOGGLE ? Ui.tr("Phone Remote") : id == K_PHONE_FORGET ? Ui.tr("Forget Phones") : Ui.tr("Remove the key");
        }

        /** A new page and its code (a new port and token); the old one stops. */
        private void startKeyPage() {
            stopKeyPage();
            InetAddress lan = KeyPage.lanAddress(getContext());
            if (lan == null) {
                setKeyStatus(Ui.tr("The TV isn’t on a network: connect it, or type the key."), true);
            } else {
                try {
                    keyPage = new KeyPage(lan, keyKind, keyListener);
                    keyQr = qrBitmap(Qr.encode(keyPage.url));
                    // While the code waits (5 minutes at most), the TV's screensaver doesn't cover it.
                    activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    setKeyStatus(Ui.tr("Waiting for your phone. The code works for 5 minutes."), false);
                } catch (IOException | RuntimeException e) {
                    stopKeyPage();
                    setKeyStatus(Ui.trf("Couldn’t show the code: {error}", "error", Ui.why(e)), true);
                    AppLog.w("key page: " + e);
                }
            }
            keyRowsChanged();
        }

        void stopKeyPage() {
            if (keyPage != null) keyPage.close();
            keyPage = null;
            keyQr = null;
            activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }

        /** The QR code's modules as a bitmap, one pixel each, with the light margin readers need (4 modules). */
        private static Bitmap qrBitmap(boolean[][] modules) {
            int quiet = 4, n = modules.length + 2 * quiet;
            int[] pixels = new int[n * n];
            java.util.Arrays.fill(pixels, 0xFFFFFFFF);
            for (int y = 0; y < modules.length; y++) {
                for (int x = 0; x < modules.length; x++) if (modules[y][x]) pixels[(y + quiet) * n + x + quiet] = 0xFF000000;
            }
            return Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888);
        }

        /** Off the UI thread: checks what was given and keeps it if it works. Null when it's kept, else why not. */
        private String saveKey(java.util.Map<String, String> fields, KeyKind kind) {
            String why = kind.save(getContext(), fields);
            keyChecked(why, kind);
            return why;
        }

        private void keyChecked(String why, KeyKind kind) {
            handler.post(() -> {
                keyChecking = false;
                if (why == null) Recs.get(getContext()).refreshIfStale();
                if (kind == keyKind && !keyPhone) {   // not if another key's screen opened meanwhile
                    if (why == null) {
                        stopKeyPage();   // typed: the phone's page has nothing left to do
                        setKeyStatus(kind.saved(), false);
                    } else {
                        setKeyStatus(why, true);
                    }
                }
                keyRowsChanged();
            });
        }

        /** The rows for now: a new code once the last one is used up, typing, and removing a key given on the TV. */
        private void keyRowsChanged() {
            int was = focus < keyRowIds.length ? keyRowIds[focus] : K_TYPE;
            int[] ids = new int[3];
            int n = 0;
            if (keyPhone) {
                ids[n++] = K_PHONE_TOGGLE;
                if (PhoneRemote.secret(getContext()) != null) ids[n++] = K_PHONE_FORGET;
            } else {
                if (keyPage == null && !keyChecking) ids[n++] = K_NEW;
                ids[n++] = K_TYPE;
                if (keyKind.has(getContext())) ids[n++] = K_REMOVE;
            }
            boolean added = n > 0 && ids[0] == K_NEW && (keyRowIds.length == 0 || keyRowIds[0] != K_NEW);
            keyRowIds = java.util.Arrays.copyOf(ids, n);
            cellsDirty = true;
            if (screen != TMDB_KEY) return;
            focus = 0;   // a new code just became possible: there first
            if (!added) for (int i = 0; i < n; i++) if (ids[i] == was) focus = i;
            invalidate();
            spoken.focusMoved();   // the rows changed under TalkBack: it reads the focused one again
        }

        private void activateKey() {
            if (focus >= keyRowIds.length) return;
            switch (keyRowIds[focus]) {
                case K_NEW: startKeyPage(); break;
                case K_TYPE: askKey(); break;
                case K_PHONE_TOGGLE: phoneChanged(PhoneRemote.secret(getContext()) == null, false); break;
                case K_PHONE_FORGET: phoneChanged(true, true); break;
                default: askRemoveKey();
            }
        }

        /** The fallback: the key typed with the remote (the on-screen keyboard), then checked as a phone's would be. */
        private void askKey() {
            if (keyChecking) return;
            askField(0, new java.util.HashMap<>());
        }

        /** Each field in turn (the commute has three), then all checked together. */
        private void askField(int at, java.util.Map<String, String> typed) {
            String[][] fields = keyKind.fields();
            boolean last = at == fields.length - 1, key = fields[at][0].equals("key");
            Sheet.ask(activity, dark, fields.length == 1 ? keyKind.title() : fields[at][1], fields[at][1], last ? Ui.tr("Save") : Ui.tr("Continue"),
                    key ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS : 0,
                    text -> {
                        if (text.trim().isEmpty() || keyChecking) return;
                        typed.put(fields[at][0], text);
                        if (last) typedKey(typed);
                        else askField(at + 1, typed);
                    });
        }

        private void typedKey(java.util.Map<String, String> typed) {
            keyChecking = true;
            KeyKind kind = keyKind;
            setKeyStatus(kind.checking(), false);
            keyRowsChanged();
            new Thread(() -> saveKey(typed, kind), "Key").start();
        }

        /** Asks, then forgets the key given on the TV (one built in from config.properties is used again). */
        private void askRemoveKey() {
            Sheet.confirm(activity, dark, Ui.trf("Remove {name}?", "name", keyKind.title()), null,
                    Ui.tr("Remove"), () -> {
                        keyKind.remove(getContext());
                        keyStatus = null;   // the row says it
                        keyRowsChanged();
                        spoken.focusMoved();
                    });
        }

        /** "Some" only when one of the services the TV has is off (one it doesn't have, a typo in hide_services, or one found by name that starts off, doesn't count). */
        private void countServicesOff() {
            someServicesOff = false;
            for (String[] service : Recs.installedServices(getContext())) someServicesOff |= service[0].indexOf('.') < 0 && Prefs.serviceOff(service[0]);
        }

        private void toggleService() {
            int at = pickScroll + focus;
            if (at >= services.size()) return;
            String key = services.get(at)[0];
            Click k = Click.current();
            if (k != null) k.toggle(!serviceOn(key));
            if (lockList) AppLock.setLocked(getContext(), key, !AppLock.locked(getContext(), key));
            else Prefs.setServiceOff(key, !Prefs.serviceOff(key));
            cellsDirty = true;
        }

        /** The switch of `key` in the PICK_FROM list: a service in the picks, or (App Lock's list) an app locked. */
        private boolean serviceOn(String key) {
            if (lockList && AppLock.kids(getContext())) return !AppLock.locked(getContext(), key);   // Kids mode: on = allowed
            return lockList ? AppLock.locked(getContext(), key) : !Prefs.serviceOff(key);
        }

        // MARK: - App Lock (AppLock, docs/notes/DESIGN-PASSCODE.md)

        /** PICK_FROM shows App Lock's apps (else the picks' services). */
        private boolean lockList;
        /** The lock's code was given in this visit to Settings: its rows open without it again. */
        private boolean lockVerified;
        private String pendingWith = "";

        /** Changing App Lock asks for its code first, once, while apps are locked with one. */
        private boolean lockNeedsCode() {
            Context c = getContext();
            // Kids mode: Settings itself took the manager's passcode.
            return !lockVerified && !AppLock.kids(c) && !AppLock.lockedApps(c).isEmpty() && AppLock.hasCode(c);
        }

        /** Every app on the TV (but Welly), A to Z, each with its lock switch. */
        private void openLockedApps() {
            Context c = getContext();
            services.clear();
            for (String[] app : HomeApps.launchable(c)) {
                if (!app[0].equals(HomeMode.PKG)) services.add(new String[] {app[0], app[1]});
            }
            java.util.Collections.sort(services, (a, b) -> a[1].compareToIgnoreCase(b[1]));
            lockList = true;
            screen = PICK_FROM;
            pickScroll = 0;
            focus = 0;
            cellsDirty = true;
        }

        /** Unlock With is now `pendingWith`: a profile without a passcode makes one first, an App Passcode is set first. */
        private void applyWith() {
            Context c = getContext();
            ProfileManager.Profile me = ProfileManager.current(c);
            if (AppLock.WITH_APP.equals(pendingWith) && !AppLock.hasAppCode(c)) {
                askPin(PIN_APP_NEW, 0, me, R_LOCK_WITH);   // set with it once it's made
                return;
            }
            AppLock.setWith(c, pendingWith);
            AppLock.profileChanged(c);
            if (AppLock.WITH_PROFILE.equals(pendingWith) && !ProfileManager.needsPin(c, me)) {
                askPin(PIN_OLD, 0, me, R_LOCK_WITH);   // no passcode yet: make one (PIN_OLD is skipped)
                return;
            }
            openSection(section, R_LOCK_WITH);
        }

        /** The lock's code was right: what it was asked for. */
        private void lockOk() {
            lockVerified = true;
            switch (pinThen) {
                case THEN_LOCKED_APPS:
                    openLockedApps();
                    for (Spring s : pop) s.snap(0);
                    return;
                case THEN_LOCK_WITH:
                    applyWith();
                    return;
                default:   // THEN_APP_CODE
                    startPinStep(PIN_APP_NEW);
            }
        }

        private String traktValue() {
            Context c = getContext();
            String code = Trakt.code();
            if (code != null) return Ui.trf("{url}, code {code}", "url", Trakt.url(), "code", code);
            if (Trakt.busy()) return Ui.tr("Connecting…");
            if (Trakt.signedIn(c)) return Trakt.user(c).isEmpty() ? Ui.tr("Signed in") : Trakt.user(c);
            return Trakt.message().isEmpty() ? Ui.tr("Sign in") : Trakt.message();
        }

        /** OK on the Trakt row: shows a code to sign in with, or asks before signing out. */
        private void traktOk() {
            Context c = getContext();
            if (!Trakt.signedIn(c)) {
                // TalkBack reads the row again at each step: the code as it appears, then signed in (or why not).
                Trakt.signIn(c, () -> handler.post(() -> {
                    invalidate();
                    spoken.focusMoved();
                }));
                return;
            }
            String user = Trakt.user(c).isEmpty() ? "Trakt" : Trakt.user(c);
            Sheet.confirm(activity, dark, "Trakt", Ui.trf("Sign out of {name}? The picks go back to TMDB’s alone.", "name", user),
                    Ui.tr("Sign out"), () -> { Trakt.signOut(c); invalidate(); });
        }

        /**
         * Why a switch never started, and what to do. TCL's TclAppBoot blocks the job until its permission is allowed
         * from a computer, and an uninstall takes that back (#364, #375): the README's command, for both of its names.
         */
        private static String stalledText() {
            return RemoteKeys.TCL
                    ? Ui.trf("TCL blocks WellyTV from running in the background, so nothing changed. From a computer, "
                            + "run this, then try again: {command}", "command",
                            "adb shell \"appops set dev.mahit.tv AUTO_START allow || appops set dev.mahit.tv APP_AUTO_START allow\"")
                    : Ui.tr("The TV didn’t let WellyTV run in the background, so nothing changed. Try again in a minute.");
        }

        private final KeyPage.Listener keyListener = new KeyPage.Listener() {
            @Override public void checking() {
                handler.post(() -> {
                    keyChecking = true;
                    setKeyStatus(keyKind.checking(), false);
                    keyRowsChanged();
                });
            }

            @Override public String accept(java.util.Map<String, String> fields, KeyKind kind) {
                return saveKey(fields, kind);
            }

            @Override public void closed(KeyPage page, boolean expired) {
                handler.post(() -> {
                    if (page != keyPage) return;   // an older page, or the key came another way
                    stopKeyPage();
                    if (expired) setKeyStatus(Ui.tr("This code has expired."), false);
                    keyRowsChanged();
                });
            }
        };

        /** Settings › System › Phone Remote: on or off, its code and address, and Forget Phones (a new address). */
        private void openPhoneScreen() {
            keyPhone = true;
            screen = TMDB_KEY;
            pickScroll = 0;
            focus = 0;
            keyStatus = null;
            keyRowIds = new int[0];
            String steps = Ui.tr("Use your phone as the remote:")
                    + "\n1. " + Ui.tr("Connect the phone to the same Wi-Fi as the TV.")
                    + "\n2. " + Ui.tr("Scan this code with its camera.")
                    + "\n3. " + Ui.tr("Swipe to move, tap to select, hold for more. Type on the phone’s keyboard.")
                    + "\n" + Ui.tr("Add the page to the phone’s home screen to keep it.");
            int width = Math.round((LIST_R - LIST_X - 2 * INSET - QR_SIDE - 40) * k);
            keySteps = StaticLayout.Builder.obtain(steps, 0, steps.length(), footerPaint, width).setLineSpacing(6 * k, 1).build();
            keyPurpose = Ui.tr("Anyone with the code can control the TV from the home network. Forget Phones makes a new one.");
            keyHelp = keyPurpose + " " + steps.replace('\n', ' ');
            phoneShow(0);
        }

        /** On or off (Forget Phones: a new secret, so the old address stops working), then the code once the remote listens. */
        private void phoneChanged(boolean on, boolean forget) {
            PhoneRemote.set(getContext(), on);
            if (forget) setKeyStatus(Ui.tr("The old address stopped working. Scan the new code."), false);
            else keyStatus = null;
            phoneShow(0);
        }

        /** The code for the remote's address; the key service writes its port as it starts listening, so this looks again for 5 s. */
        private void phoneShow(int tries) {
            handler.removeCallbacks(phonePoll);
            keyQr = null;
            keyUrl = null;
            if (PhoneRemote.secret(getContext()) != null) {
                String url = PhoneRemote.url(getContext());
                if (url != null) {
                    keyUrl = url;
                    keyQr = qrBitmap(Qr.encode(url));
                } else if (tries < 10) {
                    phoneTries = tries + 1;
                    handler.postDelayed(phonePoll, 500);
                } else {
                    setKeyStatus(KeyPage.lanAddress(getContext()) == null ? Ui.tr("The TV isn’t on a network.")
                            : Ui.tr("Needs WellyTV mode: Settings › System › Home Screen."), true);
                }
            }
            keyRowsChanged();
            invalidate();
        }

        private int phoneTries;
        private final Runnable phonePoll = () -> { if (screen == TMDB_KEY && keyPhone) phoneShow(phoneTries); };

        private void openKeyScreen(KeyKind kind, int row) {
            keyPhone = false;
            keyKind = kind;
            keyFrom = section;
            keyRow = row;
            screen = TMDB_KEY;
            pickScroll = 0;
            focus = 0;
            keyStatus = null;
            keyRowIds = new int[0];
            // The steps, in the TV's language, beside the code; the phone's page says the same.
            StringBuilder b = new StringBuilder(kind.free());
            int n = 0;
            for (String step : kind.steps()) b.append('\n').append(++n).append(". ").append(step);
            String steps = b.append('\n').append(++n).append(". ").append(kind.scanStep()).toString();
            int width = Math.round((LIST_R - LIST_X - 2 * INSET - QR_SIDE - 40) * k);
            keySteps = StaticLayout.Builder.obtain(steps, 0, steps.length(), footerPaint, width).setLineSpacing(6 * k, 1).build();
            String purpose = kind.purpose();
            keyPurpose = purpose;
            keyHelp = purpose + " " + steps.replace('\n', ' ');
            startKeyPage();
        }

        private void setKeyStatus(String text, boolean error) {
            keyStatus = text;
            keyStatusError = error;
            cellsDirty = true;
            if (screen == TMDB_KEY && running) announceForAccessibility(text);   // not over another app
            invalidate();
        }

        // MARK: - Shelf editor

        private void openShelfEditor(boolean top) {
            editingTop = top;
            shelfOrder.clear();
            if (top) {
                shelfOrder.addAll(HomeApps.topButtonKeys());
                rebuildShelfRows(HomeApps.topCandidates());
            } else {
                // Only the apps the shelf shows: one that was uninstalled would hold a place (and count toward the
                // limit) without a row to take it off.
                PackageManager pm = getContext().getPackageManager();
                for (String pkg : HomeApps.shelfPackages(getContext())) if (HomeApps.launchIntent(pm, pkg) != null) shelfOrder.add(pkg);
                rebuildShelfRows(HomeApps.shelfCandidates(getContext()));
            }
            pickScroll = 0;
            focus = 0;
            screen = SHELF_EDIT;
        }

        /** Selected apps first, in shelf order, then the rest in the order they came. */
        private void rebuildShelfRows(List<String[]> candidates) {
            shelfRows.clear();
            for (String pkg : shelfOrder) {
                for (String[] cand : candidates) if (cand[0].equals(pkg)) { shelfRows.add(cand); break; }
            }
            for (String[] cand : candidates) if (!shelfOrder.contains(cand[0])) shelfRows.add(cand);
        }

        /** Same rows after a change: keeps the focus on the app that was focused. */
        private void refreshShelfRows(String focusedPkg) {
            List<String[]> all = new ArrayList<>(shelfRows);
            rebuildShelfRows(all);
            for (int i = 0; i < shelfRows.size(); i++) {
                if (!shelfRows.get(i)[0].equals(focusedPkg)) continue;
                int visible = rowCount();
                if (i < pickScroll) pickScroll = i;
                else if (i >= pickScroll + visible) pickScroll = i - visible + 1;
                focus = i - pickScroll;
                break;
            }
            if (editingTop) Prefs.setTopButtons(shelfOrder); else Prefs.setShelf(shelfOrder);
        }

        /** OK: puts the app on the shelf (at the end) or takes it off. */
        private void toggleShelfApp() {
            String pkg = shelfRows.get(pickScroll + focus)[0];
            if (shelfOrder.contains(pkg)) shelfOrder.remove(pkg);
            else if (editingTop || shelfOrder.size() < HomeApps.maxShelf(getContext())) shelfOrder.add(pkg);   // three buttons: no limit to reach
            else return;
            refreshShelfRows(pkg);
        }

        /** ← → : moves a shelf app one place earlier or later. */
        private void moveShelfApp(int dir) {
            String pkg = shelfRows.get(pickScroll + focus)[0];
            int at = shelfOrder.indexOf(pkg), to = at + dir;
            if (at < 0 || to < 0 || to >= shelfOrder.size()) return;
            shelfOrder.remove(at);
            shelfOrder.add(to, pkg);
            refreshShelfRows(pkg);
        }

        private void openPicker(int which) {
            pickFor = which;
            pickLabels.clear();
            if (which == PICK_CITY) {
                for (String[] city : cities) pickLabels.add(city[0]);
                pickCurrent = -1;
            } else if (which == PICK_LANGUAGE) {
                String[] choices = languageChoices();
                for (String code : choices) {
                    pickLabels.add(code.equals("auto") ? Ui.tr("Automatic") : Ui.languageName(code));
                }
                pickCurrent = java.util.Arrays.asList(choices).indexOf(Prefs.language());
            } else if (which <= PICK_SLEEP) {
                pickCurrent = -1;
                for (int i = 0; i < choices.size(); i++) {
                    pickLabels.add(choices.get(i)[1]);
                    if (choices.get(i)[0].equals(choiceNow)) pickCurrent = i;
                }
            } else {
                pickLabels.addAll(appLabels);
                if (optionalRow(which - 1)) pickLabels.set(0, Ui.tr("Off"));   // none: the first app opens at once
                pickCurrent = appPkgs.indexOf(keyRowApp(which - 1));
            }
            int visible = Math.min(PICK_VISIBLE, pickLabels.size());
            int at = Math.max(0, pickCurrent);
            pickScroll = Math.max(0, Math.min(at - 3, pickLabels.size() - visible));
            focus = at - pickScroll;
            screen = PICKER;
        }

        private void openWallpaperPicker() {
            wallpaperPicker.open(Prefs.wallpaper());
            cacheWallpaperLabels();
            screen = WALLPAPER_PICKER;
            focus = wallpaperPicker.draw().category;
        }

        private void moveWallpaper(int direction) {
            wallpaperPicker.move(direction);
            cacheWallpaperLabels();
            focus = wallpaperPicker.draw().optionsPane ? wallpaperPicker.draw().option : wallpaperPicker.draw().category;
            invalidate();
            spoken.focusMoved();
        }

        private void cacheWallpaperLabels() {
            WallpaperPicker.DrawData data = wallpaperPicker.draw();
            wallpaperCategoryLabels = new String[data.categories.length];
            for (int i = 0; i < data.categories.length; i++) wallpaperCategoryLabels[i] = wallpaperCategoryName(data.categories[i]);
            wallpaperOptionLabels = new String[data.options.length];
            for (int i = 0; i < data.options.length; i++) wallpaperOptionLabels[i] = wallpaperOptionName(data.options[i]);
            if (rowLabel == null) return;   // before the first size
            measure.set(rowLabel);   // each to its column; the wallpapers' leave room for the check
            float column = ((LIST_R - LIST_X - WALL_GAP) / 2 - 2 * INSET) * k;
            for (int i = 0; i < wallpaperCategoryLabels.length; i++) {
                wallpaperCategoryLabels[i] = TextUtils.ellipsize(wallpaperCategoryLabels[i], measure, column, TextUtils.TruncateAt.END).toString();
            }
            for (int i = 0; i < wallpaperOptionLabels.length; i++) {
                wallpaperOptionLabels[i] = TextUtils.ellipsize(wallpaperOptionLabels[i], measure, column - 40 * k, TextUtils.TruncateAt.END).toString();
            }
        }

        private static final float WALL_GAP = 16;

        private static String wallpaperCategoryName(String category) {
            if ("horizon".equals(category)) return Ui.tr("Apple Frosted Horizon");
            if ("aerial".equals(category)) return Ui.tr("Apple 4K Aerials");
            if ("studio".equals(category)) return Ui.tr("Apple Studio Solids");
            return Ui.tr("Live Wallpapers");
        }

        private static String wallpaperOptionName(String id) {
            if ("horizon:auto".equals(id)) return Ui.tr("Auto Sunset");
            if ("horizon:light".equals(id)) return Ui.tr("Light");
            if ("horizon:dark".equals(id)) return Ui.tr("Dark");
            if ("aerial:yosemite".equals(id)) return Ui.tr("Yosemite");
            if ("aerial:iceland".equals(id)) return Ui.tr("Iceland");
            if ("aerial:north-america-aurora".equals(id)) return Ui.tr("North America Aurora");
            if ("aerial:palau-coral".equals(id)) return Ui.tr("Palau Coral");
            if ("aerial:new-york".equals(id)) return Ui.tr("New York");
            if ("aerial:sonoma-coast".equals(id)) return Ui.tr("Sonoma Coast");
            if ("studio:black".equals(id)) return Ui.tr("Studio Black");
            if ("studio:space-gray".equals(id)) return Ui.tr("Space Gray");
            if ("studio:midnight-blue".equals(id)) return Ui.tr("Midnight Blue");
            if ("studio:deep-forest".equals(id)) return Ui.tr("Deep Forest Green");
            if ("studio:teal".equals(id)) return Ui.tr("Teal");
            if ("studio:warm-stone".equals(id)) return Ui.tr("Warm Stone");
            if ("studio:silver-mist".equals(id)) return Ui.tr("Silver Mist");
            if ("live:aerial".equals(id)) return Ui.tr("Live Aerial Screensaver");
            if ("live:bing".equals(id)) return Ui.tr("Bing Photo of the Day");
            if ("live:clock".equals(id)) return Ui.tr("Clock Scenes");
            Wallpaper.Aerial aerial = Wallpaper.find(id);
            if (aerial != null) return aerial.title;
            if (!id.startsWith("studio:")) return Ui.tr("Automatic");
            return id.substring("studio:".length()).replace('-', ' ');
        }

        /** WallpaperPicker's status key, in the TV's language. */
        private static String wallpaperStatus(String key) {
            switch (key) {
                case "downloading": return Ui.tr("Downloading…");
                case "ready": return Ui.tr("Aerial preview ready");
                case "live-ready": return Ui.tr("Live Aerial preview ready");
                case "unavailable": return Ui.tr("Unavailable — showing Frosted Horizon");
                case "bing": return Ui.tr("A new photo from Bing every day");
                case "clock": return Ui.tr("A clock over a scene that follows the time of day");
                default: return "";
            }
        }

        private static final float PREVIEW_W = 568, PREVIEW_H = 320;

        /** The wallpaper's preview where the emblem was, 568 × 320 (16:9), with how it's loading under it. */
        private void drawWallpaperPreview(Canvas c) {
            WallpaperPicker.DrawData data = wallpaperPicker.draw();
            float px = LEFT_CX - PREVIEW_W / 2;
            tmp.set(px * k, EMBLEM_TOP * k, (px + PREVIEW_W) * k, (EMBLEM_TOP + PREVIEW_H) * k);
            previewPaint.setColor(data.color | 0xFF000000);
            c.save();
            Corners.continuous(boxPath, tmp.width(), tmp.height(), 22 * k);
            c.translate(tmp.left, tmp.top);
            c.clipPath(boxPath);
            c.drawPaint(previewPaint);
            if (data.image instanceof Bitmap) {
                tmp.offsetTo(0, 0);
                Rtl.bitmap(c, (Bitmap) data.image, null, tmp, previewPaint);
            }
            c.restore();
            c.save();
            c.translate(px * k, EMBLEM_TOP * k);
            c.drawPath(boxPath, groupRim);
            c.restore();
            Rtl.text(c, wallpaperStatus(data.status), LEFT_CX * k, (EMBLEM_TOP + PREVIEW_H + 40) * k, version);
        }

        /** Two columns of rows: the kinds on the left, that kind's wallpapers on the right (a check on the one in use). */
        private void drawWallpaperPicker(Canvas c) {
            WallpaperPicker.DrawData data = wallpaperPicker.draw();
            Context ctx = getContext();
            drawTitle(c, Ui.tr("Wallpaper"));
            float top = CONTENT_TOP * k, row = ROW_H * k, gap = WALL_GAP * k, split = ((LIST_X + LIST_R - WALL_GAP) / 2) * k;
            for (int column = 0; column < 2; column++) {
                boolean options = column == 1;
                String[] labels = options ? wallpaperOptionLabels : wallpaperCategoryLabels;
                int n = Math.min(options ? 7 : 8, labels.length), at = options ? data.option : data.category;
                boolean active = data.optionsPane == options;
                float left = options ? split + gap : LIST_X * k, right = options ? LIST_R * k : split;
                if (n == 0) continue;
                drawBox(c, left, right, top, top + n * row);
                for (int i = 1; i < n; i++) drawSeparator(c, left, right, top + i * row);
                for (int i = 0; i < n; i++) {
                    float y = top + i * row, cy = y + row / 2;
                    boolean focused = active && i == at;
                    if (focused) {
                        drawPlatter(c, left, right, y, 1);
                    } else if (!options && i == at) {   // the kind whose wallpapers show on the right
                        white.setColor(currentPill);
                        tmp.set(left, y, right, y + row);
                        c.drawRoundRect(tmp, RADIUS * k, RADIUS * k, white);
                    }
                    rowLabel.setColor(focused ? INK : primary);
                    Rtl.text(c, labels[i], left + INSET * k, cy + Ui.halfCap(rowLabel), rowLabel);
                    if (options && i < data.options.length && data.options[i].equals(data.selected)) {
                        float cw = Symbols.width(ctx, "check", 26 * k);
                        Symbols.draw(ctx, c, "check", right - INSET * k - cw / 2, cy, 26 * k, focused ? INK : primary);
                    }
                }
            }
        }

        private void activate() {
            Context c = getContext();
            if (tellWhy()) return;
            if (screen == PIN_PAD) {
                typeDigit(focus);
                invalidate();
                spoken.focusMoved();
                return;
            }
            if (screen == HOME_CHOICE) {
                boolean wantFree = focus == 0;
                boolean already = wantFree ? freeActive() : originalNow();
                if (!already && !busy() && !wantFree) {
                    askPin(PIN_MANAGER, THEN_ORIGINAL, ProfileManager.manager(c), R_HOME);   // Original: the manager's call
                } else {
                    if (!already && !busy()) {
                        requestFree();
                    }
                    openSection(S_SYSTEM, R_HOME);
                }
            } else if (screen == PICKER && pickFor == PICK_CITY) {
                String[] city = cities.get(pickScroll + focus);
                Prefs.setCity(city[1], city[2], city[3]);
                HomeData.get(c).settingsChanged();
                openSection(S_LOCATION, R_CITY);
            } else if (screen == WALLPAPER_PICKER) {
                WallpaperPicker.Action action = wallpaperPicker.ok();
                if (action == WallpaperPicker.Action.OPEN_OPTIONS) {
                    cacheWallpaperLabels();
                    focus = wallpaperPicker.draw().option;
                }
            } else if (screen == PICKER && pickFor == PICK_ENUM) {
                pickEnum();
            } else if (screen == PICKER && pickFor <= PICK_SLEEP) {
                pickPower();
            } else if (screen == PICKER && pickFor == PICK_LANGUAGE) {
                Prefs.setLanguage(languageChoices()[pickScroll + focus]);
                Rtl.mirror(this);   // Arabic or Hebrew: right to left from here
                SleepOverlay.update(c);   // the pill speaks it too
                openSection(S_SYSTEM, R_LANGUAGE);
            } else if (screen == PICKER) {
                int at = pickScroll + focus;
                setKeyRowApp(pickFor - 1, appPkgs.get(at));
                focusKeyRow(pickFor - 1);
            } else if (screen == SHELF_EDIT) {
                toggleShelfApp();
                invalidate();
                return;
            } else if (screen == CLEAN) {
                activateClean();
                invalidate();
                spoken.focusMoved();
                return;
            } else if (screen == TMDB_KEY) {
                activateKey();
                invalidate();
                spoken.focusMoved();
                return;
            } else if (screen == PICK_FROM) {
                toggleService();
                invalidate();
                spoken.focusMoved();
                return;
            } else if (screen == REMOTE_KEYS) {
                openPicker(pickScroll + focus + 1);
            } else if (screen == POWER) {
                activatePower();
            } else if (screen == SECTION) {
                if (!activateRow(rows[pickScroll + focus])) {
                    invalidate();
                    spoken.focusMoved();   // the value may have changed: TalkBack reads it again
                    return;
                }
            } else if (screen == ABOUT) {
                return;
            } else if (focus >= SECTIONS) {
                screen = ABOUT;
                focus = 0;
            } else {
                openSection(focus, -1);
            }
            for (Spring s : pop) s.snap(0);
            invalidate();
            spoken.focusMoved();
        }

        // MARK: - The catalog: Settings without the screen

        /**
         * Settings without the screen (docs/notes/CLAUDE-MCP-PLAN.md Phase 3): each row's name, value and choices, and the same
         * changes OK makes, for this screen and for Claude (McpTools) alike, so the two can't drift apart. Every row
         * Claude can find has a stable key here (appearance.clock_colour); tools/SettingsCatalogTest checks that every
         * row the screen shows has one and that none is renamed by accident. Rows behind a passcode, keys and the
         * switch to the original TV are only found and shown, never changed from here (KIND NEVER).
         */
        static final class Catalog {
            static final int SWITCH = 0, CHOICE = 1, TEXT = 2, OPENS = 3, READS = 4, NEVER = 5;

            static final class Entry {
                final String key, words;
                final int row, page, kind;

                Entry(String key, int row, int page, int kind, String words) {
                    this.key = key;
                    this.row = row;
                    this.page = page;
                    this.kind = kind;
                    this.words = words;
                }
            }

            private static final int S = SWITCH, C = CHOICE, O = OPENS, RD = READS, N = NEVER;

            /** Every row, in Settings' order, with the section or page it lives on and words people use for it. */
            static final Entry[] ALL = {
                    e("profiles.current", R_PROFILE, S_PROFILES, RD, "profile who is watching user"),
                    e("profiles.picture", R_CHARACTER, S_PROFILES, C, "avatar character face icon memoji"),
                    e("profiles.switch", R_SWITCH, S_PROFILES, O, "change profile who's watching log out"),
                    e("profiles.passcode", R_CHANGE_PIN, S_PROFILES, N, "pin password code"),
                    e("profiles.add", R_ADD_PERSON, P_PINS, O, "add person profile family child kids guest people"),
                    e("profiles.dock", R_DOCK, S_PROFILES, O, "dock apps favourites favorites order shelf"),
                    e("app_lock.locked_apps", R_LOCKED_APPS, P_APP_LOCK, N, "app lock locked apps allowed apps kids parental"),
                    e("app_lock.unlock_with", R_LOCK_WITH, P_APP_LOCK, N, "app lock unlock passcode"),
                    e("app_lock.app_passcode", R_APP_CODE, P_APP_LOCK, N, "app lock pin passcode"),
                    e("screen_time.turn_on", R_SCREEN_TIME, P_SCREEN_TIME, O, "screen time usage how long"),
                    e("screen_time.daily_limit", R_KIDS_LIMIT, P_SCREEN_TIME, N, "kids limit time limit parental"),
                    e("screen_time.today", R_SCREEN_TODAY, P_SCREEN_TIME, RD, "screen time usage today"),
                    e("appearance.theme", R_THEME, S_APPEARANCE, C, "dark mode light mode night appearance"),
                    e("appearance.text_size", R_TEXT_SIZE, S_APPEARANCE, C, "font size bigger text larger text"),
                    e("appearance.clock", R_CLOCK, S_APPEARANCE, C, "24 hour 12 hour time format am pm military"),
                    e("appearance.wallpaper", R_WALLPAPER, S_APPEARANCE, O, "background aerial picture wallpaper"),
                    e("appearance.clock_colour", R_CLOCK_COLOR, S_APPEARANCE, C, "clock color colour lock screen clock"),
                    e("appearance.glass", R_GLASS, S_APPEARANCE, C, "liquid glass frosted transparency"),
                    e("appearance.settings_style", R_SETTINGS_STYLE, S_APPEARANCE, C, "settings sidebar full screen"),
                    e("widgets.show", R_WIDGETS, P_WIDGETS, S, "widgets glance cards show widgets"),
                    e("widgets.weather", R_GLANCE_FORECAST, P_WIDGETS, S, "weather widget temperature"),
                    e("widgets.hourly", R_GLANCE_HOURLY, P_WIDGETS, S, "hourly forecast"),
                    e("widgets.week", R_GLANCE_WEEK, P_WIDGETS, S, "7 day forecast week weekly"),
                    e("widgets.date", R_GLANCE_DATE, P_WIDGETS, S, "date calendar day"),
                    e("widgets.analog_clock", R_GLANCE_ANALOG, P_WIDGETS, S, "analog analogue clock"),
                    e("widgets.photo_frame", R_GLANCE_PHOTO, P_WIDGETS, S, "photo frame pictures"),
                    e("widgets.up_next", R_GLANCE_UPNEXT, P_WIDGETS, S, "up next continue watching"),
                    e("widgets.reminders", R_GLANCE_REMINDERS, P_WIDGETS, S, "reminders"),
                    e("widgets.greeting", R_GLANCE_GREETING, P_WIDGETS, S, "greeting good morning hello"),
                    e("widgets.rain", R_GLANCE_RAIN, P_WIDGETS, S, "rain soon umbrella precipitation"),
                    e("widgets.uv", R_GLANCE_UV, P_WIDGETS, S, "uv index sun"),
                    e("widgets.air_quality", R_GLANCE_AIR, P_WIDGETS, S, "air quality aqi pollution"),
                    e("widgets.sunrise_sunset", R_GLANCE_SUN, P_WIDGETS, S, "sunrise sunset"),
                    e("widgets.world_clock_1", R_GLANCE_CLOCK1, P_WIDGETS, C, "world clock time zone"),
                    e("widgets.world_clock_2", R_GLANCE_CLOCK2, P_WIDGETS, C, "world clock time zone"),
                    e("widgets.world_clock_3", R_GLANCE_CLOCK3, P_WIDGETS, C, "world clock time zone"),
                    e("widgets.word", R_GLANCE_WORD, P_WIDGETS, S, "word of the day vocabulary"),
                    e("widgets.quote", R_GLANCE_QUOTE, P_WIDGETS, S, "quote of the day"),
                    e("widgets.bin_night", R_GLANCE_BINS, P_WIDGETS, C, "bin night trash day garbage rubbish collection"),
                    e("widgets.recycling", R_GLANCE_RECYCLE, P_WIDGETS, S, "recycling every other week"),
                    e("widgets.countdown", R_GLANCE_COUNTDOWN, P_WIDGETS, C, "countdown days until christmas"),
                    e("widgets.month", R_GLANCE_MONTH, P_WIDGETS, S, "month calendar"),
                    e("widgets.moon", R_GLANCE_MOON, P_WIDGETS, S, "moon phase"),
                    e("widgets.shabbat", R_GLANCE_SHABBAT, P_WIDGETS, S, "shabbat candle lighting"),
                    e("widgets.batteries", R_GLANCE_BATTERY, P_WIDGETS, S, "battery batteries remote headphones"),
                    e("widgets.calendar", R_GLANCE_CALENDAR, P_WIDGETS, S, "calendar events ical agenda"),
                    e("widgets.commute", R_GLANCE_COMMUTE, P_WIDGETS, S, "commute traffic drive work"),
                    e("widgets.calendar_link", R_CALENDAR_LINK, P_WIDGETS, N, "calendar link ical google"),
                    e("widgets.commute_setup", R_COMMUTE_SETUP, P_WIDGETS, N, "commute tomtom key home work address"),
                    e("widgets.headlines", R_GLANCE_NEWS, P_WIDGETS, C, "news headlines bbc npr guardian"),
                    e("widgets.scores", R_GLANCE_SCORES, P_WIDGETS, C, "scores sports nfl nba league"),
                    e("widgets.your_cards", R_GLANCE_CUSTOM, P_WIDGETS, S, "your cards custom cards"),
                    e("screensaver.type", R_SAVER_STYLE, P_SAVER, C, "screensaver screen saver look aerials nature clock sleepy welly"),
                    e("screensaver.lyrics", R_SAVER_LYRICS, P_SAVER, S, "lyrics screensaver music"),
                    e("screensaver.scene", R_SAVER_SCENE, P_SAVER, C, "screensaver scene nature clock"),
                    e("screensaver.clock_style", R_SAVER_CLOCK, P_SAVER, C, "screensaver clock style font"),
                    e("screensaver.preview", R_SCREENSAVER, P_SAVER, O, "screensaver preview start"),
                    e("ambience.holiday_look", R_HOLIDAY, P_AMBIENCE, C, "holiday christmas festive look"),
                    e("ambience.fairy_lights", R_HOLIDAY_LIGHTS, P_AMBIENCE, S, "fairy lights christmas lights"),
                    e("ambience.holiday_greeting", R_HOLIDAY_GREETING, P_AMBIENCE, S, "holiday greeting"),
                    e("ambience.holiday_snow", R_HOLIDAY_SNOW, P_AMBIENCE, S, "snow holiday"),
                    e("ambience.weather_effects", R_WEATHER_FX, P_AMBIENCE, C, "weather effects rain snow animation"),
                    e("ambience.sun_tint", R_SUN_TINT, P_AMBIENCE, S, "sunrise sunset tint colour color"),
                    e("music_glow.on", R_GLOW, P_GLOW, S, "music glow ambilight ring light beat"),
                    e("music_glow.style", R_GLOW_STYLE, P_GLOW, C, "music glow style"),
                    e("photos.on", R_PHOTOS, P_PHOTOS, S, "my photos pictures"),
                    e("photos.remove", R_PHOTOS_REMOVE, P_PHOTOS, N, "remove delete photos"),
                    e("startup.intro", R_INTRO, P_STARTUP, S, "startup animation chime intro boot sound"),
                    e("startup.preview_intro", R_INTRO_PREVIEW, P_STARTUP, O, "preview startup animation intro"),
                    e("startup.sounds", R_SOUNDS, P_STARTUP, S, "navigation sounds clicks sound effects ticks"),
                    e("startup.reduce_motion", R_MOTION, P_STARTUP, S, "reduce motion animations accessibility"),
                    e("startup.reduce_transparency", R_TRANSPARENCY, P_STARTUP, O, "reduce transparency contrast accessibility"),
                    e("startup.wrap_dock", R_WRAP, P_STARTUP, S, "wrap around dock loop"),
                    e("startup.hide_idle_rows", R_HIDE_IDLE, P_STARTUP, S, "hide rows idle"),
                    e("startup.bedtime_tint", R_BEDTIME, P_STARTUP, C, "bedtime warm tint night shift blue light"),
                    e("location.city", R_CITY, S_LOCATION, O, "city location place weather town"),
                    e("location.temperature", R_TEMPERATURE, S_LOCATION, C, "celsius fahrenheit units temperature"),
                    e("location.date_time", R_DATE_TIME, S_LOCATION, O, "date time timezone"),
                    e("location.weather_widget", R_WEATHER, S_LOCATION, S, "weather widget"),
                    e("location.forecast", R_FORECAST, S_LOCATION, C, "forecast hours days"),
                    e("now.now_playing", R_PLAYING, P_NOW, S, "now playing widget music"),
                    e("now.up_next", R_UP_NEXT, P_NOW, S, "up next control center"),
                    e("now.quotes", R_QUOTES, P_NOW, S, "quotes stocks crypto prices"),
                    e("now.bitcoin", R_COIN, P_NOW, S, "bitcoin btc crypto"),
                    e("now.ethereum", R_COIN + 1, P_NOW, S, "ethereum eth crypto"),
                    e("now.solana", R_COIN + 2, P_NOW, S, "solana sol crypto"),
                    e("now.dollar", R_COIN + 3, P_NOW, S, "dollar usd brl"),
                    e("picks.top_shelf", R_SHELF_MODE, P_PICKS, C, "top shelf picks recommendations"),
                    e("picks.screensaver_watch", R_SAVER, P_PICKS, S, "watch from the screensaver"),
                    e("picks.tmdb_key", R_TMDB, P_PICKS, N, "tmdb key api"),
                    e("picks.watchmode_key", R_WATCHMODE, P_PICKS, N, "watchmode key api"),
                    e("picks.auto_advance", R_TOP_SHELF, P_PICKS, RD, "top shelf auto advance"),
                    e("picks.from", R_PICKS_FROM, P_PICKS, O, "picks from streaming services netflix"),
                    e("picks.cartoons", R_CARTOONS, P_PICKS, S, "cartoons anime animation"),
                    e("picks.trakt", R_TRAKT, P_PICKS, O, "trakt sign in watchlist"),
                    e("picks.photo_source", R_PHOTO_SOURCE, P_PICKS, C, "immich photos album on this day"),
                    e("smart_home.add", R_ADD_ACCESSORY, S_SMART_HOME, O, "add accessory light plug bulb hue lifx wiz shelly wled kasa home assistant connect device"),
                    e("smart_home.check", R_CHECK, S_SMART_HOME, O, "lights kasa check again"),
                    e("welly.gemini", R_GEMINI, S_WELLY, N, "gemini brain ai key"),
                    e("welly.ollama", R_OLLAMA, S_WELLY, RD, "ollama fallback"),
                    e("welly.learning", R_LEARN, S_WELLY, S, "learning learn taste what i watch"),
                    e("welly.remembers", R_TOLD, S_WELLY, N, "what welly remembers memory told facts"),
                    e("welly.noticed", R_NOTICED, S_WELLY, N, "what welly noticed picked up guesses taste"),
                    e("welly.suggestions", R_SUGGEST, S_WELLY, S, "suggestions line hello welly speaks first"),
                    e("welly.season_halloween", R_SEASON, P_SEASONS, S, "halloween horror seasonal picks october"),
                    e("welly.season_christmas", R_SEASON + 1, P_SEASONS, S, "christmas holiday seasonal picks december"),
                    e("welly.season_new_year", R_SEASON + 2, P_SEASONS, S, "new year seasonal picks"),
                    e("welly.season_valentine", R_SEASON + 3, P_SEASONS, S, "valentine love romance seasonal picks february"),
                    e("welly.routines", R_ROUTINES, S_WELLY, N, "routines movie night several steps"),
                    e("welly.voice", R_TALK, S_WELLY, C, "voice how welly talks tone warm witty brief calm"),
                    e("welly.my_room", R_ROOM, S_WELLY, C, "my room bedroom lights"),
                    e("welly.forget", R_FORGET, S_WELLY, N, "clear welly memory forget history"),
                    e("system.home_screen", R_HOME, S_SYSTEM, N, "home screen original tv welly mode switch launcher"),
                    e("system.top_buttons", R_TOP_BUTTONS, S_SYSTEM, O, "top buttons control center live tv inputs"),
                    e("system.run_setup", R_SETUP, S_SYSTEM, O, "setup welcome again"),
                    e("system.power_on", R_POWER_ON, S_SYSTEM, C, "at power on startup live tv when turned on"),
                    e("remote.channel_brightness", R_CHANNEL_KEYS, P_REMOTE, S, "channel buttons brightness dim"),
                    e("remote.buttons", R_REMOTE, P_REMOTE, O, "remote buttons netflix button youtube button keys"),
                    e("remote.phone_remote", R_PHONE_REMOTE, P_REMOTE, O, "phone remote qr iphone"),
                    e("remote.sleep_timer", R_SLEEP, P_REMOTE, O, "sleep timer turn off later"),
                    e("remote.clean_up", R_CLEAN, P_REMOTE, N, "clean up debloat bloatware"),
                    e("tv.channels", R_TV_CHANNELS, P_TV_MENU, O, "channels inputs hdmi tuner"),
                    e("tv.display_sound", R_TV_DISPLAY, P_TV_MENU, O, "picture display sound audio brightness"),
                    e("tv.network", R_TV_NETWORK, P_TV_MENU, O, "wifi network internet ethernet"),
                    e("tv.accounts", R_TV_ACCOUNTS, P_TV_MENU, O, "google account profiles"),
                    e("tv.privacy", R_TV_PRIVACY, P_TV_MENU, O, "privacy permissions"),
                    e("tv.apps", R_TV_APPS, P_TV_MENU, O, "apps storage permissions"),
                    e("tv.system", R_TV_SYSTEM, P_TV_MENU, O, "system about update restart"),
                    e("tv.accessibility", R_TV_ACCESSIBILITY, P_TV_MENU, O, "accessibility talkback captions"),
                    e("tv.remotes", R_TV_REMOTES, P_TV_MENU, O, "bluetooth remotes accessories pair headphones"),
                    e("claude.allow", R_CLAUDE, P_CLAUDE, N, "claude mcp ai computer allow connect"),
                    e("claude.pair", R_CLAUDE_PAIR, P_CLAUDE, N, "pair computer claude code mac"),
                    e("claude.pause", R_CLAUDE_PAUSE, P_CLAUDE, N, "pause claude stop"),
                    e("claude.activity", R_CLAUDE_ACTIVITY, P_CLAUDE, RD, "claude activity history log what did claude do"),
                    e("other_tvs.add", R_OTHER_ADD, P_OTHER_TVS, N, "add a tv pair other tvs continue watching"),
                    e("other_tvs.continue_here", R_OTHER_CONT, P_OTHER_TVS, S, "continue from other tvs pick up where you left off watching"),
                    e("other_tvs.share", R_OTHER_SHARE, P_OTHER_TVS, S, "share what plays here other tvs continue watching"),
                    e("about.name", R_TV_NAME, P_ABOUT_TV, TEXT, "tv name living room"),
                    e("about.model", R_TV_MODEL, P_ABOUT_TV, RD, "model"),
                    e("about.android", R_TV_ANDROID, P_ABOUT_TV, RD, "android version"),
                    e("about.version", R_TV_VERSION, P_ABOUT_TV, RD, "welly version"),
                    e("about.ip_address", R_TV_IP, P_ABOUT_TV, RD, "ip address network"),
                    e("about.storage", R_TV_STORAGE, P_ABOUT_TV, RD, "storage space free"),
                    e("about.uptime", R_TV_UPTIME, P_ABOUT_TV, RD, "up time uptime"),
                    e("system.language", R_LANGUAGE, S_SYSTEM, C, "language english spanish translate"),
                    e("system.show_system_apps", R_SYSTEM_APPS, S_SYSTEM, S, "system apps hidden apps"),
                    e("system.apps_found", R_APP_COUNT, S_SYSTEM, RD, "apps found count"),
                    e("tv.settings", R_TV_SETTINGS, S_SYSTEM, O, "tv settings android settings"),
                    e("system.performance", R_PERFORMANCE, S_SYSTEM, C, "performance lite full motion smooth"),
                    e("system.updates", R_UPDATES, S_SYSTEM, O, "updates update version new"),
                    e("system.keep_debugging", R_KEEP_DEBUG, S_SYSTEM, S, "keep debugging adb usb debugging"),
                    e("reset.reset", R_RESET, S_RESET, N, "reset erase data"),
                    e("reset.restore", R_RESTORE, S_RESET, N, "restore original tv"),
            };

            private static Entry e(String key, int row, int page, int kind, String words) {
                return new Entry(key, row, page, kind, words);
            }

            /** The paired computer a Connect Claude row stands for, or null. */
            static ClaudeLink.Computer computer(Context c, int id) {
                List<ClaudeLink.Computer> pcs = ClaudeLink.at(c.getFilesDir()).computers();
                int i = id - R_CLAUDE_PC;
                return i >= 0 && i < pcs.size() ? pcs.get(i) : null;
            }

            /** The profile a Where Welly Thinks row stands for, or null. */
            static ProfileManager.Profile thinker(Context c, int id) {
                List<ProfileManager.Profile> all = ProfileManager.all(c);
                int i = id - R_BRAIN;
                return i >= 0 && i < BRAIN_MAX && i < all.size() ? all.get(i) : null;
            }

            static String roleName(String role) {
                return ProfileManager.MANAGER.equals(role) ? Ui.tr("role|Manager") : ProfileManager.KIDS.equals(role) ? Ui.tr("role|Child")
                        : ProfileManager.GUEST.equals(role) ? Ui.tr("Guest") : Ui.tr("role|Standard");
            }

            /** One thing Welly was told, as What Welly Remembers lists it. */
            static String toldName(WellyMemory.Told t) {
                if (t.guess && t.like > 0) return Ui.trf("You seem to like {thing}", "thing", t.text);
                if (t.guess && t.like < 0) return Ui.trf("You don’t seem to like {thing}", "thing", t.text);
                if (t.kind.equals("name")) return Ui.trf("Call me {name}", "name", t.text);
                if (t.kind.equals("never")) return Ui.trf("Never show me {thing}", "thing", t.text);
                return t.like > 0 ? Ui.trf("I like {thing}", "thing", t.text) : t.like < 0 ? Ui.trf("I don’t like {thing}", "thing", t.text)
                        : t.text.substring(0, 1).toUpperCase(Ui.locale()) + t.text.substring(1);
            }

            /** {what forgets it, the line}: what they told Welly, or what it picked up and guesses from what they watch. */
            static List<String[]> told(Context c, boolean guess) {
                WellyMemory m = WellyMemory.of(c, ProfileManager.current(c));
                List<String[]> l = new ArrayList<>();
                for (WellyMemory.Told t : m.told()) if (t.guess == guess) l.add(new String[] {String.valueOf(t.id), toldName(t)});
                if (guess) l.addAll(WellyLearn.guesses(m));
                return l;
            }

            /** A choice row's value as its name (or the value). */
            static String optionName(Context c, int id, String value) {
                for (String[] o : choices(c, id)) if (o[0].equals(value)) return o[1];
                return value;
            }

            static Entry entry(String key) {
                for (Entry x : ALL) if (x.key.equals(key)) return x;
                return null;
            }

            static Entry forRow(int row) {
                for (Entry x : ALL) if (x.row == row) return x;
                return null;
            }

            /** "Settings › Appearance & Startup › Widgets › Rain Soon". */
            static String path(Context c, Entry x) {
                String top = sectionName(c, isPage(x.page) ? pageParent(x.page) : x.page);
                String page = isPage(x.page) ? " › " + sectionName(c, x.page) : "";
                return Ui.tr("Settings") + " › " + top + page + " › " + rowName(c, x.row);
            }

            /** The top section openSection takes for a row (it finds the page under it itself). */
            static int section(Entry x) {
                return isPage(x.page) ? pageParent(x.page) : x.page;
            }

            /** What a row needs from the TV (Capabilities.NEED_…), or null; the screen's `need` asks this too. */
            static String need(int id) {
                return id == R_HOME ? Capabilities.NEED_SWITCH : id == R_POWER_ON ? Capabilities.NEED_LIVE_TV
                        : id == R_REMOTE || id == R_CHANNEL_KEYS ? Capabilities.NEED_REMOTE_BUTTONS : id == R_PHONE_REMOTE ? Capabilities.NEED_PHONE_REMOTE
                        : id == R_SLEEP || id == R_CLEAN || id == R_SCREEN_TIME ? Capabilities.NEED_ADB
                        : id == R_PLAYING || id == R_UP_NEXT ? Capabilities.NEED_LISTENER
                        : id == R_OTHER_ADD ? Capabilities.NEED_KEY_SERVICE : id == R_OTHER_CONT || id == R_OTHER_SHARE ? Capabilities.NEED_OTHER_TVS : null;
            }

            /** Rows only the manager changes (RowAccess), by RowAccess's name. */
            static String access(int id) {
                switch (id) {
                    case R_CLOCK: return "clock";
                    case R_PICKS_FROM: return "picksFrom";
                    case R_CARTOONS: return "cartoons";
                    case R_TRAKT: return "trakt";
                    case R_PHOTO_SOURCE: return "photoSource";
                    case R_POWER_ON: return "powerOn";
                    case R_OTHER_ADD: case R_OTHER_CONT: case R_OTHER_SHARE: case R_OTHER_LEAVE: return "otherTvs";
                    default: return null;
                }
            }

            /** What to send from a computer for a card that needs it, if it isn't there yet (off the UI thread), else null. */
            static String hint(Context c, int id) {
                switch (id) {
                    case R_GLANCE_CALENDAR:
                        return Secrets.get(c, Secrets.ICAL_URL).isEmpty()
                                ? Ui.tr("Add your calendar’s link under Calendar Link.") : null;
                    case R_GLANCE_CUSTOM:
                        return !new java.io.File(Photos.cardsDir(c), "cards.json").isFile()
                                ? Ui.tr("Send your cards from a computer: python3 tools/card.py cards.json") : null;
                    case R_GLANCE_COMMUTE:
                        return Secrets.get(c, Secrets.TOMTOM_KEY).isEmpty() || Secrets.get(c, Secrets.COMMUTE_FROM).isEmpty()
                                || Secrets.get(c, Secrets.COMMUTE_TO).isEmpty()
                                ? Ui.tr("Add a TomTom key and your two addresses under Your Commute.") : null;
                    default:
                        return null;
                }
            }

            /** The kind Claude sees: a switch or a choice by what the screen does with the row. */
            static int kind(Context c, Entry x) {
                if (x.kind != SWITCH && x.kind != CHOICE) return x.kind;
                if (x.row == R_LANGUAGE) return CHOICE;
                return isEnum(x.row) ? CHOICE : isSwitch(c, x.row) || (x.row >= R_COIN && x.row < R_LIGHT) ? SWITCH : READS;
            }

            /** A choice row's {value, name} list (Language's included). */
            static List<String[]> options(Context c, Entry x) {
                if (x.row != R_LANGUAGE) return choices(c, x.row);
                List<String[]> l = new ArrayList<>();
                for (String code : languageChoices()) l.add(new String[] {code, code.equals("auto") ? Ui.tr("Automatic") : Ui.languageName(code)});
                return l;
            }

            /** A row's value as Claude reads it: "on"/"off", a choice's value, the TV's name; "" where it has none here. */
            static String value(Context c, Entry x) {
                switch (kind(c, x)) {
                    case SWITCH: return switchOn(c, x.row) ? "on" : "off";
                    case CHOICE: return x.row == R_LANGUAGE ? Prefs.language() : now(c, x.row);
                    case TEXT: return x.row == R_TV_NAME ? Prefs.tvName() : "";
                    default: return "";
                }
            }

            /** Why a row can't be changed from a computer now, for Claude (in English; the TV's own reasons come translated); null where it can. */
            static String refusal(Context c, Entry x) {
                int kind = kind(c, x);
                if (kind == NEVER) return "Only at the TV: it takes a passcode, holds a key or changes the whole TV. Show it on the TV instead.";
                if (kind == OPENS) return "This one opens a screen of its own: show it on the TV, or use the tool made for it.";
                if (kind == READS) return "This one only shows information.";
                ProfileManager.Profile me = ProfileManager.current(c);
                if (AppLock.kids(c)) return "A Kids profile is on: Settings takes the manager’s passcode, at the TV.";
                String row = access(x.row);
                if (row != null && !RowAccess.mayOpen(row, me.manager(), me.guest())) {
                    return "Only the manager’s profile changes this one.";
                }
                if (x.row >= R_COIN && x.row < R_LIGHT && !Prefs.quotes()) return Ui.tr("Turn on the Quotes widget to pick its coins.");
                if (x.row == R_PHOTOS && Photos.files(c).isEmpty()) return "There are no photos yet: send some first.";
                String need = need(x.row);
                return need == null ? null : Capabilities.missing(c, need);
            }

            /**
             * Changes a row to `value` as the remote would (main thread: the same code OK runs, side effects and all).
             * Returns null when done, else why not.
             */
            static String set(Context c, Entry x, String value) {
                String why = refusal(c, x);
                if (why != null) return why;
                int kind = kind(c, x);
                if (kind == SWITCH) {
                    String v = value.trim().toLowerCase(java.util.Locale.ROOT);
                    boolean on = v.equals("on") || v.equals("true") || v.equals("1") || v.equals("yes");
                    if (!on && !(v.equals("off") || v.equals("false") || v.equals("0") || v.equals("no"))) return "Say on or off.";
                    if (switchOn(c, x.row) != on) flip(c, x.row);
                    return null;
                }
                if (kind == TEXT) {
                    String name = value.trim();
                    if (name.isEmpty() || name.length() > 40) return "A name of 1 to 40 characters.";
                    Prefs.setTvName(name);
                    return null;
                }
                for (String[] o : options(c, x)) {
                    if (!o[0].equalsIgnoreCase(value.trim()) && !o[1].equalsIgnoreCase(value.trim())) continue;
                    if (x.row == R_LANGUAGE) {
                        Prefs.setLanguage(o[0]);
                        SleepOverlay.update(c);
                    } else {
                        setEnum(c, x.row, o[0], o[1]);
                    }
                    return null;
                }
                return "That isn't one of its choices.";
            }

            /** The name of a choice's value, or the value itself. */
            static String optionName(Context c, Entry x, String value) {
                if (kind(c, x) == SWITCH) return value.equals("on") ? Ui.tr("state|On") : Ui.tr("state|Off");
                if (kind(c, x) != CHOICE) return value;
                for (String[] o : options(c, x)) if (o[0].equals(value)) return o[1];
                return value;
            }

            // MARK: - Finding a row from what someone calls it

            /** The best matches for words someone used ("clock color", "dark mode"), best first, at most `limit`. */
            static List<Entry> find(Context c, String query, int limit) {
                return find(c, query, limit, true);
            }

            /** For Claude and Welly: when no row has every word ("bin night card"), the rows with the most of them. */
            static List<Entry> findNearest(Context c, String query, int limit) {
                List<Entry> exact = find(c, query, limit, true);
                return exact.isEmpty() ? find(c, query, limit, false) : exact;
            }

            private static List<Entry> find(Context c, String query, int limit, boolean every) {
                String q = norm(query);
                List<Entry> out = new ArrayList<>();
                if (q.isEmpty()) return out;
                final java.util.Map<Entry, Integer> score = new java.util.HashMap<>();
                java.util.Set<Integer> pages = new java.util.HashSet<>();
                for (Entry x : ALL) {
                    int s = score(q, norm(x.key.replace('.', ' ').replace('_', ' ')), norm(rowName(c, x.row)), norm(x.words),
                            norm(path(c, x)), every);
                    // A page's own name ("screensaver") means its first row, not a row elsewhere with the word in its name.
                    if (pages.add(x.page) && s > 0 && isPage(x.page) && q.equals(norm(sectionName(c, x.page)))) s += 100;
                    if (s > 0) {
                        score.put(x, s);
                        out.add(x);
                    }
                }
                java.util.Collections.sort(out, (a, b) -> score.get(b) - score.get(a));
                return out.size() > limit ? new ArrayList<>(out.subList(0, limit)) : out;
            }

            /**
             * How well the query matches a row: its whole name best, then every word found (as a word, a word's start, or
             * one letter off), weighted name > key > words > path. 0: not at all. Without `every`, half the words are
             * enough and more of them always wins. Pure, for tests.
             */
            static int score(String q, String key, String title, String words, String path, boolean every) {
                if (q.equals(title) || q.equals(key)) return 1000;
                String[] tokens = q.split(" ");
                int total = 0, real = 0, found = 0;
                for (String t : tokens) {
                    if (STOP.contains(t)) continue;
                    real++;
                    int best = Math.max(Math.max(word(t, title) * 4, word(t, key) * 3), Math.max(word(t, words) * 2, word(t, path)));
                    if (best == 0 && every) return 0;   // every real word has to be there somewhere
                    if (best > 0) found++;
                    total += best;
                }
                if (total > 0 && title.contains(q)) total += 20;
                return every ? total : found * 2 >= real ? found * 1000 + total : 0;
            }

            private static final java.util.Set<String> STOP = new java.util.HashSet<>(java.util.Arrays.asList(
                    "the", "a", "an", "my", "of", "to", "on", "off", "in", "for", "setting", "settings", "where", "is", "turn", "set",
                    "change", "show", "me", "it", "and", "tv", "please", "make"));

            /** 10 a whole word, 6 a word's start (3 letters or more), 3 one letter off (5 letters or more), else 0. */
            static int word(String t, String in) {
                int best = 0;
                for (String w : in.split(" ")) {
                    if (w.equals(t)) return 10;
                    if (t.length() >= 3 && w.startsWith(t)) best = Math.max(best, 6);
                    else if (t.length() >= 5 && Math.abs(w.length() - t.length()) <= 1 && oneOff(t, w)) best = Math.max(best, 3);
                }
                return best;
            }

            private static boolean oneOff(String a, String b) {
                int i = 0, j = 0, edits = 0;
                while (i < a.length() && j < b.length()) {
                    if (a.charAt(i) == b.charAt(j)) { i++; j++; continue; }
                    if (++edits > 1) return false;
                    if (a.length() > b.length()) i++;
                    else if (b.length() > a.length()) j++;
                    else { i++; j++; }
                }
                return edits + (a.length() - i) + (b.length() - j) <= 1;
            }

            /** Lower case, letters and digits only, British and American spellings the same. Pure, for tests. */
            static String norm(String s) {
                String t = s.toLowerCase(java.util.Locale.ROOT).replace("colour", "color").replace("favourite", "favorite")
                        .replace("analogue", "analog").replace("&", " and ");
                return t.replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
            }


            static String sectionName(Context c, int s) {
                switch (s) {
                    case P_CLAUDE: return Ui.tr("Connect Claude");
                    case P_OTHER_TVS: return Ui.tr("Other TVs");
                    case P_SEASONS: return Ui.tr("Seasonal Picks");
                    case S_PROFILES: return Ui.tr("Profiles & Passcodes");
                    case S_APPEARANCE: return Ui.tr("Appearance & Startup");
                    case S_LOCATION: return Ui.tr("Location & Media");
                    case S_SMART_HOME: return Ui.tr("Smart Home");
                    case S_WELLY: return "Welly";
                    case S_SYSTEM: return Ui.tr("System");
                    case P_APP_LOCK: return AppLock.kids(c) ? Ui.tr("Kids Mode") : Ui.tr("App Lock");
                    case P_SCREEN_TIME: return Ui.tr("Screen Time");
                    case P_PINS: return Ui.tr("People");
                    case P_WIDGETS: case P_NOW: return Ui.tr("Widgets");
                    case P_SAVER: return Ui.tr("Screensaver");
                    case P_AMBIENCE: return Ui.tr("Holidays & Weather");
                    case P_GLOW: return Ui.tr("Music Glow");
                    case P_PHOTOS: return Ui.tr("My Photos");
                    case P_STARTUP: return Ui.tr("Startup & Accessibility");
                    case P_PICKS: return Ui.tr("Top Shelf");
                    case P_REMOTE: return Ui.tr("Remote & Power");
                    case P_TV_MENU: return Ui.tr("Google TV Settings");
                    case P_ABOUT_TV: return Ui.tr("About This TV");
                    case P_TIPS: return Ui.tr("Tips");
                    default: return Ui.tr("Reset & Restore");
                }
            }

            static String rowName(Context c, int id) {
                if (id >= R_PAGE) return sectionName(c, id - R_PAGE);
                if (season(id)) return ForYou.name(Seasons.ALL[id - R_SEASON]);
                if (id >= R_COIN && id < R_LIGHT) return HomeData.coinName(id - R_COIN);
                if (id >= R_CLAUDE_PC && id < R_CLAUDE_PC + ClaudeLink.MAX_COMPUTERS) {
                    ClaudeLink.Computer pc = computer(c, id);
                    return pc == null ? "" : pc.name;
                }
                if (id >= R_BRAIN && id < R_BRAIN + BRAIN_MAX) {
                    ProfileManager.Profile p = thinker(c, id);
                    return p == null ? "" : p.name;
                }
                if (id >= R_LITTLE && id < R_LITTLE + LITTLE_MAX) {
                    ProfileManager.Profile p = thinker(c, id - R_LITTLE + R_BRAIN);
                    return p == null ? "" : Ui.trf("Youngest Kids: {name}", "name", p.name);
                }
                switch (id) {
                    case R_CLAUDE: return Ui.tr("Allow Claude");
                    case R_CLAUDE_PAIR: return Ui.tr("Pair a Computer");
                    case R_CLAUDE_ACTIVITY: return Ui.tr("Activity");
                    case R_CLAUDE_PAUSE: return Ui.tr("Pause for 10 Minutes");
                    case R_OTHER_ADD: return Ui.tr("Add a TV");
                    case R_OTHER_LEAVE: return Ui.tr("Leave These TVs");
                    case R_OTHER_CONT: return Ui.tr("Continue from Other TVs");
                    case R_OTHER_SHARE: return Ui.tr("Share What Plays Here");
                    case R_SCREEN_TIME: return Ui.tr("Turn On Screen Time");
                    case R_SCREEN_TODAY: return Ui.tr("Today");
                    case R_KIDS_LIMIT: return Ui.tr("Daily Limit");
                    case R_PROFILE: return ProfileManager.current(c).name;
                    case R_GUEST: return Ui.tr("Guest Mode: nothing is saved");
                    case R_SWITCH: return Ui.tr("Switch Profile");
                    case R_CHARACTER: return Ui.tr("Picture");
                    case R_ADD_PERSON: return Ui.tr("Add a Person");
                    case R_CHANGE_PIN: return Ui.tr("Change Passcode");
                    case R_DOCK: return Ui.tr("Dock");
                    case R_LOCKED_APPS: return AppLock.kids(c) ? Ui.tr("Allowed Apps") : Ui.tr("Locked Apps");
                    case R_GLOW: return Ui.tr("Music Glow");
                    case R_SAVER_LYRICS: return Ui.tr("Lyrics While Music Plays");
                    case R_KEEP_DEBUG: return Ui.tr("Keep Debugging On");
                    case R_GLOW_STYLE: return Ui.tr("Glow Style");
                    case R_HOLIDAY: return Ui.tr("Holiday Look");
                    case R_HOLIDAY_LIGHTS: return Ui.tr("Fairy Lights");
                    case R_HOLIDAY_GREETING: return Ui.tr("Holiday Greeting");
                    case R_HOLIDAY_SNOW: return Ui.tr("Holiday Snow");
                    case R_WEATHER_FX: return Ui.tr("Weather Effects");
                    case R_SUN_TINT: return Ui.tr("Sunrise & Sunset Tint");
                    case R_GLANCE_GREETING: return Ui.tr("Greeting");
                    case R_GLANCE_FORECAST: return Ui.tr("Weather");
                    case R_GLANCE_HOURLY: return Ui.tr("Hourly Forecast");
                    case R_GLANCE_WEEK: return Ui.tr("7-Day Forecast");
                    case R_GLANCE_DATE: return Ui.tr("Date");
                    case R_GLANCE_ANALOG: return Ui.tr("Analog Clock");
                    case R_GLANCE_REMINDERS: return Ui.tr("Reminders");
                    case R_GLANCE_PHOTO: return Ui.tr("Photo Frame");
                    case R_WIDGETS: return Ui.tr("Show Widgets");
                    case R_GLANCE_UPNEXT: return Ui.tr("Up Next");
                    case R_GLANCE_RAIN: return Ui.tr("Rain Soon");
                    case R_GLANCE_UV: return Ui.tr("UV Index");
                    case R_GLANCE_AIR: return Ui.tr("Air Quality");
                    case R_GLANCE_CLOCK1: case R_GLANCE_CLOCK2: case R_GLANCE_CLOCK3:
                        return Ui.trf("World Clock {n}", "n", id - R_GLANCE_CLOCK1 + 1);
                    case R_GLANCE_WORD: return Ui.tr("Word of the Day");
                    case R_GLANCE_QUOTE: return Ui.tr("Quote of the Day");
                    case R_GLANCE_BINS: return Ui.tr("Bin Night");
                    case R_GLANCE_RECYCLE: return Ui.tr("Recycling Every Other Week");
                    case R_GLANCE_COUNTDOWN: return Ui.tr("Countdown");
                    case R_GLANCE_MOON: return Ui.tr("Moon Phase");
                    case R_GLANCE_MONTH: return Ui.tr("Month Calendar");
                    case R_GLANCE_SUN: return Ui.tr("Sunrise & Sunset");
                    case R_GLANCE_SHABBAT: return Ui.tr("Shabbat Times");
                    case R_GLANCE_BATTERY: return Ui.tr("Batteries");
                    case R_GLANCE_NEWS: return Ui.tr("Headlines");
                    case R_GLANCE_CALENDAR: return Ui.tr("Calendar");
                    case R_GLANCE_COMMUTE: return Ui.tr("Commute");
                    case R_GLANCE_CUSTOM: return Ui.tr("Your Cards");
                    case R_GLANCE_SCORES: return Ui.tr("Scores");
                    case R_WRAP: return Ui.tr("Wrap Around the Dock");
                    case R_HIDE_IDLE: return Ui.tr("Hide Rows When Idle");
                    case R_BEDTIME: return Ui.tr("Bedtime Warm Tint");
                    case R_LOCK_WITH: return Ui.tr("Unlock With");
                    case R_APP_CODE: return AppLock.hasAppCode(c) ? Ui.tr("Change App Passcode") : Ui.tr("Set App Passcode");
                    case R_THEME: return Ui.tr("Theme");
                    case R_TEXT_SIZE: return Ui.tr("Text Size");
                    case R_WALLPAPER: return Ui.tr("Wallpaper");
                    case R_GLASS: return Ui.tr("Glass");
                    case R_SETTINGS_STYLE: return Ui.tr("Settings Style");
                    case R_SHELF_MODE: return Ui.tr("Top Shelf");
                    case R_SETUP: return Ui.tr("Run Setup Again");
                    case R_INTRO_PREVIEW: return Ui.tr("Preview Startup Animation");
                    case R_PHOTOS: return Ui.tr("My Photos");
                    case R_INTRO: return Ui.tr("Startup Animation & Chime");
                    case R_SOUNDS: return Ui.tr("Navigation Sounds");
                    case R_MOTION: return Ui.tr("Reduce Motion");
                    case R_TRANSPARENCY: return Ui.tr("Reduce Transparency");
                    case R_CITY: return Ui.tr("City");
                    case R_DATE_TIME: return Ui.tr("Date & Time");
                    case R_TEMPERATURE: return Ui.tr("Temperature");
                    case R_WEATHER: return Ui.tr("Weather Widget");
                    case R_FORECAST: return Ui.tr("Forecast");
                    case R_PLAYING: return Ui.tr("Now Playing Widget");
                    case R_UP_NEXT: return Ui.tr("Up Next in Control Center");
                    case R_QUOTES: return Ui.tr("Quotes Widget");
                    case R_SAVER: return Ui.tr("Watch from the Screensaver");
                    case R_TMDB: return Ui.tr("TMDB Key");
                    case R_WATCHMODE: return Ui.tr("Watchmode Key");
                    case R_PICKS_FROM: return Ui.tr("Picks from");
                    case R_CARTOONS: return Ui.tr("Cartoons and Anime");
                    case R_TRAKT: return "Trakt";
                    case R_PHOTO_SOURCE: return Ui.tr("My Photos");
                    case R_CLOCK: return Ui.tr("Clock");
                    case R_POWER_ON: return Ui.tr("At Power-On");
                    case R_TOP_SHELF: return Ui.tr("Top Shelf Auto-Advance");
                    case R_CHECK: return Ui.tr("Check Again");
                    case R_ADD_ACCESSORY: return Ui.tr("Add Accessory");
                    case R_GEMINI: return "Gemini";
                    case R_CALENDAR_LINK: return Ui.tr("Calendar Link");
                    case R_COMMUTE_SETUP: return Ui.tr("Your Commute");
                    case R_LEARN: return Ui.tr("Learn From What I Watch");
                    case R_TOLD: return Ui.tr("What Welly Remembers");
                    case R_SUGGEST: return Ui.tr("Suggestions");
                    case R_NOTICED: return Ui.tr("What Welly Noticed");
                    case R_ROUTINES: return Ui.tr("Routines");
                    case R_TALK: return Ui.tr("How Welly Talks");
                    case R_ROOM: return Ui.tr("My Room");
                    case R_OLLAMA: return Ui.tr("Ollama Fallback");
                    case R_FORGET: return Ui.trf("Clear Welly’s memory for {name}", "name", ProfileManager.current(c).name);
                    case R_HOME: return Ui.tr("Home Screen");
                    case R_SCREENSAVER: return Ui.tr("Preview");
                    case R_TOP_BUTTONS: return Ui.tr("Top Buttons");
                    case R_REMOTE: return Ui.tr("Remote Buttons");
                    case R_CHANNEL_KEYS: return Ui.tr("Channel Buttons for Brightness");
                    case R_PHONE_REMOTE: return Ui.tr("Phone Remote");
                    case R_SLEEP: return Ui.tr("Sleep Timer");
                    case R_TV_SETTINGS: return Ui.tr("TV Settings");
                    case R_TV_CHANNELS: return Ui.tr("Channels & Inputs");
                    case R_TV_DISPLAY: return Ui.tr("Display & Sound");
                    case R_TV_NETWORK: return Ui.tr("Network & Internet");
                    case R_TV_ACCOUNTS: return Ui.tr("Accounts & Profiles");
                    case R_TV_PRIVACY: return Ui.tr("Privacy");
                    case R_TV_APPS: return Ui.tr("Apps");
                    case R_TV_SYSTEM: return Ui.tr("tv|System");
                    case R_TV_ACCESSIBILITY: return Ui.tr("Accessibility");
                    case R_TV_REMOTES: return Ui.tr("Remotes & Accessories");
                    case R_LANGUAGE: return Ui.tr("Language");
                    case R_SYSTEM_APPS: return Ui.tr("Show System Apps");
                    case R_APP_COUNT: return Ui.tr("Apps Found");
                    case R_SAVER_STYLE: return Ui.tr("saver|Type");   // Screensaver › Type, as tvOS
                    case R_SAVER_SCENE: return Ui.tr("Screensaver Scene");
                    case R_SAVER_CLOCK: return Ui.tr("Clock Style");
                    case R_CLOCK_COLOR: return Ui.tr("Clock Colour");
                    case R_PERFORMANCE: return Ui.tr("Performance");
                    case R_UPDATES: return Ui.tr("Updates");
                    case R_TV_NAME: return Ui.tr("Name");
                    case R_TV_MODEL: return Ui.tr("Model");
                    case R_TV_ANDROID: return Ui.tr("Android");
                    case R_TV_VERSION: return "WellyTV";
                    case R_TV_IP: return Ui.tr("IP Address");
                    case R_TV_STORAGE: return Ui.tr("Storage");
                    case R_TV_UPTIME: return Ui.tr("Up Time");
                    case R_PHOTOS_REMOVE: return Ui.tr("Remove My Photos");
                    case R_CLEAN: return Ui.tr("Clean Up This TV");
                    case R_RESET: return Ui.tr("Reset WellyTV Data");
                    case R_RESTORE: return Ui.tr("Restore Original TV");
                    default: return "";
                }
            }

            private static boolean season(int id) {
                return id >= R_SEASON && id < R_SEASON + Seasons.ALL.length;
            }

            static boolean isSwitch(Context c, int id) {
                if (season(id)) return true;
                if (id >= R_COIN && id < R_LIGHT || id >= R_LITTLE && id < R_LITTLE + LITTLE_MAX) return true;
                switch (id) {
                    case R_CLAUDE: case R_LEARN: case R_SUGGEST: case R_OTHER_CONT: case R_OTHER_SHARE: return true;
                    case R_PHOTOS: return !Photos.files(c).isEmpty();   // with none, it only says so
                    case R_CARTOONS: return true;
                    case R_CHANNEL_KEYS:
                    case R_INTRO: case R_SOUNDS: case R_MOTION: case R_WEATHER: case R_PLAYING: case R_QUOTES: case R_SAVER: case R_SYSTEM_APPS:
                    case R_GLOW: case R_SAVER_LYRICS: case R_KEEP_DEBUG: case R_HOLIDAY_LIGHTS: case R_HOLIDAY_GREETING: case R_HOLIDAY_SNOW:
                    case R_SUN_TINT: case R_GLANCE_GREETING: case R_GLANCE_WORD: case R_GLANCE_QUOTE: case R_GLANCE_MOON:
                    case R_GLANCE_RECYCLE: case R_GLANCE_FORECAST: case R_GLANCE_RAIN: case R_GLANCE_UV: case R_GLANCE_AIR:
                    case R_GLANCE_HOURLY: case R_GLANCE_WEEK: case R_GLANCE_DATE: case R_GLANCE_ANALOG: case R_GLANCE_REMINDERS:
                    case R_GLANCE_PHOTO: case R_GLANCE_UPNEXT: case R_WIDGETS:
                    case R_GLANCE_MONTH: case R_WRAP: case R_GLANCE_SUN: case R_GLANCE_SHABBAT: case R_HIDE_IDLE: case R_GLANCE_BATTERY: case R_UP_NEXT: case R_GLANCE_CALENDAR:
                    case R_GLANCE_COMMUTE: case R_GLANCE_CUSTOM:
                        return true;
                    default:
                        return false;
                }
            }

            static boolean switchOn(Context c, int id) {
                if (season(id)) return ForYou.seasonOn(c, Seasons.ALL[id - R_SEASON]);
                if (id >= R_LITTLE && id < R_LITTLE + LITTLE_MAX) {
                    ProfileManager.Profile p = thinker(c, id - R_LITTLE + R_BRAIN);
                    return p != null && Kids.little(c, p);
                }
                if (id >= R_COIN && id < R_LIGHT) return Prefs.quotes() && Prefs.coin(id - R_COIN);
                switch (id) {
                    case R_CLAUDE: return ClaudeLink.at(c.getFilesDir()).allowed();
                    case R_OTHER_CONT: return Prefs.handoffOffer();
                    case R_OTHER_SHARE: return Prefs.handoffShare();
                    case R_PHOTOS: return Prefs.photos();
                    case R_CARTOONS: return !Prefs.hideAnimation();
                    case R_INTRO: return Prefs.intro();
                    case R_CHANNEL_KEYS: return Prefs.channelBrightness();
                    case R_SOUNDS: return Prefs.sounds();
                    case R_MOTION: return Prefs.reduceMotion();
                    case R_WEATHER: return Prefs.weather();
                    case R_PLAYING: return Prefs.nowPlaying();
                    case R_QUOTES: return Prefs.quotes();
                    case R_SAVER: return Prefs.saverWatch();
                    case R_SYSTEM_APPS: return Prefs.systemApps();
                    case R_GLOW: return Prefs.glowOn();
                    case R_SAVER_LYRICS: return Prefs.saverLyrics();
                    case R_HOLIDAY_LIGHTS: return Prefs.holidayLights();
                    case R_HOLIDAY_GREETING: return Prefs.holidayGreeting();
                    case R_HOLIDAY_SNOW: return Prefs.holidaySnow();
                    case R_SUN_TINT: return Prefs.sunTint();
                    case R_LEARN: return WellyMemory.of(c, ProfileManager.current(c)).learn();
                    case R_SUGGEST: return WellyMemory.of(c, ProfileManager.current(c)).suggest();
                    case R_GLANCE_GREETING: return Prefs.glanceGreeting();
                    case R_GLANCE_WORD: return Prefs.glanceWord();
                    case R_GLANCE_QUOTE: return Prefs.glanceQuote();
                    case R_GLANCE_MOON: return Prefs.glanceMoon();
                    case R_GLANCE_MONTH: return Prefs.glanceMonth();
                    case R_GLANCE_SUN: return Prefs.glanceSun();
                    case R_GLANCE_SHABBAT: return Prefs.glanceShabbat();
                    case R_GLANCE_BATTERY: return Prefs.glanceBattery();
                    case R_UP_NEXT: return Prefs.upNext();
                    case R_GLANCE_CALENDAR: return Prefs.glanceCalendar();
                    case R_GLANCE_COMMUTE: return Prefs.glanceCommute();
                    case R_GLANCE_CUSTOM: return Prefs.glanceCustom();
                    case R_WRAP: return Prefs.wrapAround();
                    case R_HIDE_IDLE: return Prefs.hideIdle();
                    case R_GLANCE_RECYCLE: return Prefs.glanceRecycle();
                    case R_GLANCE_FORECAST: return Prefs.glanceForecast();
                    case R_GLANCE_HOURLY: return Prefs.glanceHourly();
                    case R_GLANCE_WEEK: return Prefs.glanceWeek();
                    case R_GLANCE_DATE: return Prefs.glanceDate();
                    case R_GLANCE_ANALOG: return Prefs.glanceAnalog();
                    case R_GLANCE_REMINDERS: return Prefs.glanceReminders();
                    case R_GLANCE_PHOTO: return Prefs.glancePhoto();
                    case R_WIDGETS: return Prefs.widgets();
                    case R_GLANCE_UPNEXT: return Prefs.glanceUpNext();
                    case R_GLANCE_RAIN: return Prefs.glanceRain();
                    case R_GLANCE_UV: return Prefs.glanceUv();
                    case R_GLANCE_AIR: return Prefs.glanceAir();
                    case R_KEEP_DEBUG: return KeepDebugging.wanted(c);
                    default: return false;
                }
            }

            static List<String[]> choices(Context c, int id) {
                List<String[]> l = new ArrayList<>();
                if (id >= R_CLAUDE_PC && id < R_CLAUDE_PC + ClaudeLink.MAX_COMPUTERS) {
                    l.add(new String[] {"full", Ui.tr("Full Access")});
                    l.add(new String[] {"developer", Ui.tr("Full Access and Developer Tools")});
                    l.add(new String[] {"read", Ui.tr("Read Only")});
                    l.add(new String[] {"forget", Ui.tr("Forget This Computer")});
                    return l;
                }
                if (id >= R_BRAIN && id < R_BRAIN + BRAIN_MAX) {
                    ProfileManager.Profile p = thinker(c, id);
                    for (String w : new String[] {WellyBrain.ONLINE, WellyBrain.MAC, WellyBrain.TV}) {   // only the ones it can have
                        if (p != null && w.equals(WellyBrain.where(w, p.role, !Config.OLLAMA_URL.trim().isEmpty()))) l.add(new String[] {w, WellyBrain.whereName(w)});
                    }
                    return l;
                }
                switch (id) {
                    case R_TOLD:   // OK on one forgets it
                    case R_NOTICED:
                        l.addAll(told(c, id == R_NOTICED));
                        if (l.isEmpty()) l.add(new String[] {"", Ui.tr("Nothing yet")});
                        break;
                    case R_ROUTINES:   // OK on one deletes it
                        for (String n : WellyMemory.of(c, ProfileManager.current(c)).routines().keySet()) l.add(new String[] {n, n.substring(0, 1).toUpperCase(Ui.locale()) + n.substring(1)});
                        if (l.isEmpty()) l.add(new String[] {"", Ui.tr("Nothing yet")});
                        break;
                    case R_TALK:
                        l.add(new String[] {"auto", Ui.tr("Automatic")});
                        l.add(new String[] {"warm", Ui.tr("voice|Warm")});
                        l.add(new String[] {"witty", Ui.tr("voice|Witty")});
                        l.add(new String[] {"brief", Ui.tr("voice|Brief")});
                        l.add(new String[] {"calm", Ui.tr("voice|Calm")});
                        break;
                    case R_ROOM:
                        for (java.util.Map.Entry<String, String> r : WellyLearn.rooms(c).entrySet()) l.add(new String[] {r.getKey(), r.getValue()});
                        break;
                    case R_CLOCK:
                        l.add(new String[] {"auto", Ui.tr("Automatic")});
                        l.add(new String[] {"24", Ui.tr("24 hours")});
                        l.add(new String[] {"12", Ui.tr("12 hours")});
                        break;
                    case R_POWER_ON:
                        l.add(new String[] {"tv", Ui.tr("TV’s choice")});
                        l.add(new String[] {"home", Ui.tr("power|Home screen")});
                        l.add(new String[] {"live", Ui.tr("Live TV")});
                        break;
                    case R_PHOTO_SOURCE:
                        l.add(new String[] {"default", Ui.tr("photos|Default")});
                        l.add(new String[] {"immich", Ui.tr("Immich: all photos")});
                        l.add(new String[] {"memories", Ui.tr("Immich: On This Day")});
                        for (ImmichPhotos.Album a : ImmichPhotos.albums) l.add(new String[] {"album:" + a.id, a.name});
                        break;
                    case R_TEXT_SIZE:
                        for (String v : new String[] {"small", "default", "large", "xlarge"}) l.add(new String[] {v, textSizeName(v)});
                        break;
                    case R_THEME:
                        l.add(new String[] {"auto", Ui.tr("Automatic")});
                        l.add(new String[] {"light", Ui.tr("Light")});
                        l.add(new String[] {"dark", Ui.tr("Dark")});
                        for (int h = 19; h <= 22; h++) l.add(new String[] {"h" + h, darkHours(h)});
                        break;
                    case R_TEMPERATURE:
                        l.add(new String[] {"auto", Ui.tr("unit|Automatic")});
                        l.add(new String[] {"C", "°C"});
                        l.add(new String[] {"F", "°F"});
                        break;
                    case R_FORECAST:
                        l.add(new String[] {"hours", Ui.tr("Next hours")});
                        l.add(new String[] {"days", Ui.tr("Next days")});
                        break;
                    case R_SAVER_STYLE:
                        for (String v : SAVER_STYLES) l.add(new String[] {v, saverName(v)});
                        break;
                    case R_SAVER_SCENE:
                        for (String v : SAVER_SCENES) l.add(new String[] {v, sceneName(v)});
                        break;
                    case R_SAVER_CLOCK:
                        for (String v : SAVER_CLOCKS) l.add(new String[] {v, clockName(v)});
                        break;
                    case R_CLOCK_COLOR:
                        for (String v : ClockInk.IDS) l.add(new String[] {v, inkName(v)});
                        break;
                    case R_CHARACTER:
                        l.add(new String[] {"", characterName(c, "")});
                        for (String v : Characters.IDS) l.add(new String[] {v, Characters.name(v)});
                        break;
                    case R_PERFORMANCE:
                        for (String v : Performance.SETTINGS) l.add(new String[] {v, performanceName(v)});
                        break;
                    case R_GLASS:
                        for (String v : GLASSES) l.add(new String[] {v, glassName(v)});
                        break;
                    case R_SETTINGS_STYLE:
                        for (String v : STYLES) l.add(new String[] {v, styleName(v)});
                        break;
                    case R_SHELF_MODE:
                        for (String v : SHELF_MODES) l.add(new String[] {v, shelfModeName(v)});
                        break;
                    case R_GLOW_STYLE:
                        for (int i = 0; i < 3; i++) l.add(new String[] {Integer.toString(i), glowName(i)});
                        break;
                    case R_BEDTIME:
                        for (int h : new int[] {0, 20, 21, 22, 23}) l.add(new String[] {Integer.toString(h), bedtimeName(h)});
                        break;
                    case R_HOLIDAY:
                        for (String v : new String[] {Holiday.OFF, Holiday.AUTO, Holiday.ON}) l.add(new String[] {v, Holiday.name(v)});
                        break;
                    case R_WEATHER_FX:
                        for (String v : new String[] {"off", "live", "rain", "snow"}) l.add(new String[] {v, weatherFxName(v)});
                        break;
                    case R_GLANCE_COUNTDOWN:
                        l.add(new String[] {"off", Ui.tr("state|Off")});
                        for (String v : Glance.COUNTDOWNS) l.add(new String[] {v, GlanceView.countdownName(v)});
                        break;
                    case R_GLANCE_NEWS: case R_GLANCE_SCORES:
                        l.add(new String[] {"off", Ui.tr("state|Off")});
                        for (String[] g : id == R_GLANCE_NEWS ? Glance.NEWS : Glance.LEAGUES) l.add(new String[] {g[0], g[1]});
                        break;
                    case R_GLANCE_BINS:
                        l.add(new String[] {"off", Ui.tr("state|Off")});
                        for (int d = 1; d <= 7; d++) l.add(new String[] {Integer.toString(d), binsName(Integer.toString(d))});
                        break;
                    case R_GLANCE_CLOCK1: case R_GLANCE_CLOCK2: case R_GLANCE_CLOCK3:
                        l.add(new String[] {"off", Ui.tr("state|Off")});
                        for (String z : Glance.ZONES) l.add(new String[] {z, cityName(z)});
                        break;
                    case R_LOCK_WITH:
                        l.add(new String[] {AppLock.WITH_PROFILE, Ui.tr("Profile Passcode")});
                        l.add(new String[] {AppLock.WITH_APP, Ui.tr("App Passcode")});
                        break;
                    case R_ADD_PERSON:
                        for (String role : new String[] {ProfileManager.STANDARD, ProfileManager.KIDS, ProfileManager.MANAGER}) l.add(new String[] {role, roleName(role)});
                        if (ProfileManager.byId(c, "guest") == null) l.add(new String[] {ProfileManager.GUEST, roleName(ProfileManager.GUEST)});
                        break;
                    default: {   // a person
                        ProfileManager.Profile p = ProfileManager.all(c).get(id - R_OTHER);
                        boolean me = p.id.equals(ProfileManager.current(c).id);
                        if (!p.guest()) {
                            l.add(new String[] {"rename", Ui.tr("Rename")});
                            if (!me) {   // one's own is Change Passcode, on the page above
                                l.add(new String[] {"set", Ui.tr("Set Passcode")});
                                if (ProfileManager.needsPin(c, p)) l.add(new String[] {"remove", Ui.tr("Remove Passcode")});
                                for (String role : new String[] {ProfileManager.STANDARD, ProfileManager.KIDS, ProfileManager.MANAGER}) l.add(new String[] {role, roleName(role)});
                            }
                        }
                        if (!me) l.add(new String[] {"delete", Ui.tr("Remove from This TV")});
                    }
                }
                return l;
            }

            static String now(Context c, int id) {
                if (id >= R_CLAUDE_PC && id < R_CLAUDE_PC + ClaudeLink.MAX_COMPUTERS) {
                    ClaudeLink.Computer pc = computer(c, id);
                    return pc == null ? "" : !pc.full ? "read" : pc.developer ? "developer" : "full";
                }
                if (id >= R_BRAIN && id < R_BRAIN + BRAIN_MAX) {
                    ProfileManager.Profile p = thinker(c, id);
                    return p == null ? "" : WellyBrain.where(c, p);
                }
                if (id >= R_OTHER && id < R_COIN) return ProfileManager.all(c).get(id - R_OTHER).role;
                switch (id) {
                    case R_LOCK_WITH: return AppLock.with(c);
                    case R_GLOW_STYLE: return Integer.toString(Prefs.glowStyle());
                    case R_BEDTIME: return Integer.toString(Prefs.bedtime());
                    case R_HOLIDAY: return Prefs.holiday();
                    case R_WEATHER_FX: return Prefs.weatherFx();
                    case R_GLANCE_COUNTDOWN: return Prefs.glanceCountdown();
                    case R_GLANCE_NEWS: return Prefs.glanceNews();
                    case R_GLANCE_SCORES: return Prefs.glanceScores();
                    case R_GLANCE_BINS: return Prefs.glanceBins();
                    case R_GLANCE_CLOCK1: case R_GLANCE_CLOCK2: case R_GLANCE_CLOCK3: return Prefs.glanceClock(id - R_GLANCE_CLOCK1 + 1);
                    case R_CLOCK: return Prefs.clockFormat();
                    case R_POWER_ON: return Prefs.powerOn();
                    case R_PHOTO_SOURCE: return "album".equals(Prefs.photoSource()) ? "album:" + Prefs.photoAlbum() : Prefs.photoSource();
                    case R_THEME: return Prefs.theme();
                    case R_TEXT_SIZE: return Prefs.textSize();
                    case R_TEMPERATURE: return Prefs.temperature();
                    case R_FORECAST: return Prefs.forecast();
                    case R_SAVER_STYLE: return Prefs.saverStyle();
                    case R_SAVER_SCENE: return Prefs.saverScene();
                    case R_SAVER_CLOCK: return Prefs.saverClock();
                    case R_CLOCK_COLOR: return Prefs.clockColor();
                    case R_CHARACTER: return ProfileManager.character(c, ProfileManager.current(c));
                    case R_TALK: return WellyMemory.of(c, ProfileManager.current(c)).talk();
                    case R_ROOM: {
                        ProfileManager.Profile me = ProfileManager.current(c);
                        return WellyLearn.room(c, WellyMemory.of(c, me), me);
                    }
                    case R_PERFORMANCE: return Performance.setting();
                    case R_GLASS: return Prefs.glass();
                    case R_SETTINGS_STYLE: return Prefs.settingsStyle();
                    case R_SHELF_MODE: return Prefs.topShelf();
                    default: return "";
                }
            }

            /** A choice row's new value, as OK in its list sets it (what the screen redraws stays with the screen). */
            static void setEnum(Context c, int id, String v, String label) {
                if (id >= R_CLAUDE_PC && id < R_CLAUDE_PC + ClaudeLink.MAX_COMPUTERS) {
                    ClaudeLink link = ClaudeLink.at(c.getFilesDir());
                    ClaudeLink.Computer pc = computer(c, id);
                    if (pc == null) return;
                    if (v.equals("forget")) link.forget(pc.id);
                    else {
                        link.set(pc.id, "full", !v.equals("read"));
                        link.set(pc.id, "developer", v.equals("developer"));
                    }
                    return;
                }
                if (id >= R_BRAIN && id < R_BRAIN + BRAIN_MAX) {
                    ProfileManager.Profile p = thinker(c, id);
                    if (p != null) WellyBrain.setWhere(c, p, v);
                    return;
                }
                switch (id) {
                    case R_CLOCK: Prefs.setClockFormat(v); break;
                    case R_TOLD:
                    case R_NOTICED: {
                        WellyMemory m = WellyMemory.of(c, ProfileManager.current(c));
                        if (v.matches("\\d+")) m.forget(Integer.parseInt(v));
                        else if (!v.isEmpty()) m.notThat(v);   // a guess from what they watch: not made again
                        break;
                    }
                    case R_ROUTINES:
                        if (!v.isEmpty()) WellyMemory.of(c, ProfileManager.current(c)).dropRoutine(v);
                        break;
                    case R_TALK: WellyMemory.of(c, ProfileManager.current(c)).setTalk(v); break;
                    case R_ROOM: WellyMemory.of(c, ProfileManager.current(c)).setRoom(v); break;
                    case R_POWER_ON: Prefs.setPowerOn(v); break;   // read at the next full start (HomeMode.bootCheck, HomeActivity)
                    case R_PHOTO_SOURCE: {
                        boolean album = v.startsWith("album:");
                        String source = album ? "album" : v, albumId = album ? v.substring(6) : "";
                        if (!source.equals(Prefs.photoSource()) || !albumId.equals(Prefs.photoAlbum())) {
                            Prefs.setPhotoSource(source, albumId, album ? label : "");
                            ImmichPhotos.sourceChanged(c);
                        }
                        // Also when it's the same choice: My Photos turned off earlier (before the key came) is on again
                        Prefs.setPhotos(!"default".equals(source));
                        break;
                    }
                    case R_TEXT_SIZE: Prefs.setTextSize(v); break;
                    case R_THEME:
                        Prefs.setTheme(v);
                        SleepOverlay.update(c);   // the pill's glass follows
                        HomeData.get(c).settingsChanged();
                        break;
                    case R_TEMPERATURE:
                        Prefs.setTemperature(v);
                        HomeData.get(c).settingsChanged();
                        break;
                    case R_FORECAST: Prefs.setForecast(v); break;   // both are in memory: nothing to fetch
                    case R_SAVER_STYLE: Prefs.setSaverStyle(v); break;   // Scene and Clock Style come and go with it
                    case R_SAVER_SCENE: Prefs.setSaverScene(v); break;
                    case R_SAVER_CLOCK: Prefs.setSaverClock(v); break;
                    case R_CLOCK_COLOR: Prefs.setClockColor(v); break;
                    case R_CHARACTER: ProfileManager.setCharacter(c, v); break;
                    case R_PERFORMANCE: Performance.setSetting(v); break;   // the home screen starts again with it (HomeActivity)
                    case R_GLASS:
                        Prefs.setGlass(v);
                        Scene.frosted = "frosted".equals(v);
                        break;
                    case R_SETTINGS_STYLE: Prefs.setSettingsStyle(v); break;
                    case R_SHELF_MODE: Prefs.setTopShelf(v); break;
                    case R_GLOW_STYLE: Prefs.setGlow(Prefs.glowOn(), Integer.parseInt(v)); break;
                    case R_BEDTIME: Prefs.setBedtime(Integer.parseInt(v)); break;
                    case R_HOLIDAY: Prefs.setHoliday(v); break;
                    case R_WEATHER_FX: Prefs.setWeatherFx(v); break;
                    case R_GLANCE_COUNTDOWN: Prefs.setGlanceCountdown(v); break;
                    case R_GLANCE_NEWS: Prefs.setGlanceNews(v); break;
                    case R_GLANCE_SCORES: Prefs.setGlanceScores(v); break;
                    case R_GLANCE_BINS: Prefs.setGlanceBins(v); break;   // Recycling comes and goes with it
                    case R_GLANCE_CLOCK1: case R_GLANCE_CLOCK2: case R_GLANCE_CLOCK3: Prefs.setGlanceClock(id - R_GLANCE_CLOCK1 + 1, v); break;
                    default: break;
                }
            }

            /** A switch row (or a coin) flipped, as OK flips it; the screen's own redraws and hints stay with the screen. */
            static void flip(Context c, int id) {
                if (season(id)) {
                    String s = Seasons.ALL[id - R_SEASON];
                    ForYou.setSeason(c, s, !ForYou.seasonOn(c, s));
                    return;
                }
                if (id == R_CLAUDE) {   // ToolServer and the discovery open or close with it
                    ClaudeLink link = ClaudeLink.at(c.getFilesDir());
                    link.setAllowed(!link.allowed());
                    c.sendBroadcast(new Intent(ClaudeLink.ACTION).setPackage(c.getPackageName()));
                    return;
                }
                if (id == R_OTHER_CONT || id == R_OTHER_SHARE) {
                    boolean on = id == R_OTHER_CONT ? !Prefs.handoffOffer() : !Prefs.handoffShare();
                    if (on && !Prefs.nowPlaying()) {   // what plays here comes from Now Playing's listener: on first, as its own row does
                        Prefs.setNowPlaying(true);
                        HomeMode.nowPlayingAccess(c);
                    }
                    if (id == R_OTHER_CONT) Prefs.setHandoffOffer(on);
                    else Prefs.setHandoffShare(on);
                    return;
                }
                if (id >= R_LITTLE && id < R_LITTLE + LITTLE_MAX) {
                    ProfileManager.Profile p = thinker(c, id - R_LITTLE + R_BRAIN);
                    if (p != null) Kids.setLittle(c, p, !Kids.little(c, p));
                    return;
                }
                if (id >= R_COIN && id < R_LIGHT) {
                    if (!Prefs.quotes()) return;
                    Prefs.setCoin(id - R_COIN, !Prefs.coin(id - R_COIN));
                    HomeData.get(c).settingsChanged();
                    return;
                }
                switch (id) {
                    case R_PHOTOS:
                        if (Photos.files(c).isEmpty()) return;
                        Prefs.setPhotos(!Prefs.photos());
                        return;
                    case R_INTRO: Prefs.setIntro(!Prefs.intro()); return;
                    case R_CARTOONS: Prefs.setHideAnimation(!Prefs.hideAnimation()); return;
                    case R_CHANNEL_KEYS: Prefs.setChannelBrightness(!Prefs.channelBrightness()); break;
                    case R_SOUNDS: Prefs.setSounds(!Prefs.sounds()); break;
                    case R_MOTION:
                        Prefs.setReduceMotion(!Prefs.reduceMotion());
                        Spring.instant = Spring.reduced(c);   // this process's springs, now
                        break;
                    case R_SAVER: Prefs.setSaverWatch(!Prefs.saverWatch()); break;
                    case R_WEATHER: Prefs.setWeather(!Prefs.weather()); break;
                    case R_PLAYING:   // the listener follows the widget: allowed while it's on, taken back when it goes off
                        Prefs.setNowPlaying(!Prefs.nowPlaying());
                        HomeMode.nowPlayingAccess(c);
                        break;
                    case R_QUOTES: Prefs.setQuotes(!Prefs.quotes()); break;
                    case R_SYSTEM_APPS: Prefs.setSystemApps(!Prefs.systemApps()); return;
                    case R_SAVER_LYRICS: Prefs.setSaverLyrics(!Prefs.saverLyrics()); return;
                    case R_HOLIDAY_LIGHTS: Prefs.setHolidayLights(!Prefs.holidayLights()); return;
                    case R_HOLIDAY_GREETING: Prefs.setHolidayGreeting(!Prefs.holidayGreeting()); return;
                    case R_HOLIDAY_SNOW: Prefs.setHolidaySnow(!Prefs.holidaySnow()); return;
                    case R_SUN_TINT: Prefs.setSunTint(!Prefs.sunTint()); return;
                    case R_LEARN: {
                        WellyMemory m = WellyMemory.of(c, ProfileManager.current(c));
                        m.setLearn(!m.learn(), System.currentTimeMillis());
                        return;
                    }
                    case R_SUGGEST: {
                        WellyMemory m = WellyMemory.of(c, ProfileManager.current(c));
                        m.setSuggest(!m.suggest());
                        return;
                    }
                    case R_GLANCE_GREETING: Prefs.setGlanceGreeting(!Prefs.glanceGreeting()); return;
                    case R_GLANCE_WORD: Prefs.setGlanceWord(!Prefs.glanceWord()); return;
                    case R_GLANCE_QUOTE: Prefs.setGlanceQuote(!Prefs.glanceQuote()); return;
                    case R_GLANCE_MOON: Prefs.setGlanceMoon(!Prefs.glanceMoon()); return;
                    case R_GLANCE_MONTH: Prefs.setGlanceMonth(!Prefs.glanceMonth()); return;
                    case R_GLANCE_SUN: Prefs.setGlanceSun(!Prefs.glanceSun()); return;
                    case R_GLANCE_SHABBAT: Prefs.setGlanceShabbat(!Prefs.glanceShabbat()); return;
                    case R_UP_NEXT: Prefs.setUpNext(!Prefs.upNext()); return;
                    case R_GLANCE_CALENDAR: Prefs.setGlanceCalendar(!Prefs.glanceCalendar()); return;
                    case R_GLANCE_CUSTOM: Prefs.setGlanceCustom(!Prefs.glanceCustom()); return;
                    case R_GLANCE_COMMUTE: Prefs.setGlanceCommute(!Prefs.glanceCommute()); return;
                    case R_GLANCE_BATTERY: Prefs.setGlanceBattery(!Prefs.glanceBattery()); return;
                    case R_WRAP: Prefs.setWrapAround(!Prefs.wrapAround()); return;
                    case R_HIDE_IDLE: Prefs.setHideIdle(!Prefs.hideIdle()); return;
                    case R_GLANCE_FORECAST: Prefs.setGlanceForecast(!Prefs.glanceForecast()); return;
                    case R_GLANCE_HOURLY: Prefs.setGlanceHourly(!Prefs.glanceHourly()); return;
                    case R_GLANCE_WEEK: Prefs.setGlanceWeek(!Prefs.glanceWeek()); return;
                    case R_GLANCE_DATE: Prefs.setGlanceDate(!Prefs.glanceDate()); return;
                    case R_GLANCE_ANALOG: Prefs.setGlanceAnalog(!Prefs.glanceAnalog()); return;
                    case R_GLANCE_REMINDERS: Prefs.setGlanceReminders(!Prefs.glanceReminders()); return;
                    case R_GLANCE_PHOTO: Prefs.setGlancePhoto(!Prefs.glancePhoto()); return;
                    case R_WIDGETS: Prefs.setWidgets(!Prefs.widgets()); return;
                    case R_GLANCE_UPNEXT:
                        Prefs.setGlanceUpNext(!Prefs.glanceUpNext());
                        if (Prefs.glanceUpNext()) HomeMode.requestWatchGrant(c);
                        return;
                    case R_GLANCE_RAIN: Prefs.setGlanceRain(!Prefs.glanceRain()); return;
                    case R_GLANCE_UV: Prefs.setGlanceUv(!Prefs.glanceUv()); return;
                    case R_GLANCE_AIR: Prefs.setGlanceAir(!Prefs.glanceAir()); return;
                    case R_GLANCE_RECYCLE: {
                        java.util.Calendar n = java.util.Calendar.getInstance();
                        long today = Glance.epochDay(n.get(java.util.Calendar.YEAR), n.get(java.util.Calendar.MONTH) + 1, n.get(java.util.Calendar.DAY_OF_MONTH));
                        Prefs.setGlanceRecycle(!Prefs.glanceRecycle(), Glance.week(today));
                        return;
                    }
                    case R_KEEP_DEBUG: KeepDebugging.setWanted(c, !KeepDebugging.wanted(c)); return;
                    case R_GLOW: Prefs.setGlow(!Prefs.glowOn(), Prefs.glowStyle()); return;
                    default:
                        return;   // OK opens it, or it only reads
                }
                HomeData.get(c).settingsChanged();
            }
        }

    }
}
