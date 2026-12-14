# Phase 7: Finished Product audit

Date: 2026-12-13. This was a find-only run: no code was changed.

What I asked: *does mahitTV look like a finished product as a whole? Find the irregularities, the places still
black or white like the lock screen was, and what we forgot to add.* (TODO.md already has Phases 1 to 6, so this is
Phase 7.)

Where the findings come from:
- I toured the web app in the preview at 1920×1080: Intro, lock screen, TV, Home and Welly tabs, the profile menu,
  Settings and its pages, the wallpaper picker, all six screensaver looks, the hold menu and Recents.
- Five read-only audits each went through the code for one area: visual consistency; empty, error and edge states;
  missing features; motion, sound and performance; Android against web.
- I re-checked the most serious claims in the code myself, marked **checked**.
- Nothing was tested on the TCL; the TV was busy. File:line references are from today's `main` (79e1ea47).

---

## Verdict

**The heart of it is finished; the edges aren't.** The TV tab, the Dock, Control Center, the profile menu, Who's
Watching?, the screensaver looks and Settings' main list all look like one designed OS. They have the same glass, the
same springs and the same sounds, and they no longer sit on a plain colour.

Someone using it for a week would still notice six kinds of things:

1. **Stock Android showing through.** Settings asks questions in grey Material `AlertDialog`s and says things in grey
   system `Toast`s, while the home screen has its own glass toast. Those few moments look like a different product.
2. **Developer text on screen.** "Add its IP to kasa= in config.properties", "Add a free Gemini key (gemini_key)…",
   "No TMDB key: see the README", raw `e.getMessage()` errors, and ADB internals such as "port 5555 closed".
3. **Two words for one thing.** PIN or Passcode; "Home Settings", "Settings" or "mahitTV Settings"; ›, > or → in
   paths; sentence case next to Title Case.
4. **A few screens still dark (or flat) whatever the theme.** These are the lock-screen problem again: the web
   pickers, the AirPlay guide, the pop-ups over apps, the TCL Quick Panel, the JVC panel, the Glance tiles.
5. **The screens around the home screen move and sound differently.** Settings cuts between pages and vanishes on
   Back, the Quick Panel springs bounce harder, and after the Quick Panel has opened once, most menus go silent (a bug).
6. **LG and Samsung lag behind.** The web still uses the old 4-digit PIN pad, its pickers stay dark by day, its
   Settings are grouped differently, and the public demo shows the owner's own TCL apps (StbEmu, T-Solo…).

None of this needs a redesign. Each is one shared recipe applied everywhere: one dialog, one toast, one focus, one
sheet, one word.

---

## 1. Bugs to fix first

| # | What happens | Where | Fix |
|---|---|---|---|
| 1.1 | **After the TCL Quick Panel opens once, most menus go silent.** Affected: the hold menu, Recents, the lock screen, the passcode pad, App Lock, Settings, Weather, Welcome, Lyrics, the house's bumps and the Intro chime, until `:home` restarts. The Quick Panel runs in `:home` and makes its own `Click`. Its `release()` clears the shared `Click.current`. **Checked.** | `Click.java:56, 248`; `QuickPanelActivity.java:66, 118`; manifest `:home` | One `Click` per process with a reference count (`acquire`/`release`), shared by HomeView, WellyView and QuickPanel |
| 1.2 | **A downloaded update never shows.** The toast points to "Home Settings > Updates", but there is no Updates row, and nothing calls `Updates.summary()` or `tellOnce()`. **Checked.** | `Updates.java:182` | An Updates row under About (version, "Checking…", "Ready to install", OK installs), and `tellOnce` when the home screen resumes |
| 1.3 | **Web: Reset mahitTV Data erases everything without asking** when the manager has no PIN. **Clear Welly's memory** has no confirmation at all. | `web/home.js:4371, 4332, 4263-4268` | The confirmation sheet from 3.1, with Cancel focused |
| 1.4 | WellyView makes a second `Click` and never releases it: two SoundPools, with the ~1 MB chime twice. Each `recreate()` (a language or city change) leaks one more. | `WellyView.java:198` | Hand it HomeView's `Click` (comes free with 1.1) |
| 1.5 | Skipping the Intro doesn't stop its 4.45 s chime, which keeps playing over the lock screen. | `Intro.java:280-287` | Keep the stream id and fade it out, like the hold sound's `fadeStep` |
| 1.6 | The Calendar card ignores EXDATE and RECURRENCE-ID, so cancelled or moved repeating events still show. | `Glance.java:381` | Honour both |
| 1.7 | The welcome step shows °F when Temperature is `auto`, even where the TV shows °C (both platforms). | `WelcomeView.java:294`, `web/setup.js:59` | Resolve `auto` first |
| 1.8 | Web, hardening: `#stage` has `overflow:hidden`, but anything that scrolls it into view leaves it shifted (I saw `scrollLeft` 420 and a black band on the right until reload). Probably caused by my test tool, but nothing puts it back. | `web/home.css:41` | On `scroll`, set `#stage` back to 0, 0 |

---

## 2. Screens still dark or flat (like the lock screen was)

Rule from PR 136: anything full-screen or sheet-sized sits on the blurred wallpaper (or Clock Scene) with a veil and
follows day and night.

These stay dark **on purpose**: the screensaver's Black look, the Intro's midnight, Lyrics (the song's own colours)
and trailers.

| # | Screen | Today | Change to |
|---|---|---|---|
| 2.1 | **Web pickers**: Wallpaper, Dock editor, Language, City, TMDB key, About | Always a dark navy slab (`rgba(34,36,44,.96)`), even by day, opened straight from the light Settings. Focus is a faint 13 % white bar. *(The wallpaper picker is the one I saw on the tour.)* | `#wallpaperpick`'s day/night rules for all of them (home.css:859-878), or make them settings.js pages; white platter focus |
| 2.2 | **AirPlay / Apple guide** (Android) | Always night: `Horizon.get(…, true)` and `drawShown(…, true)`. The card is a flat `0xB81C1C1E` | `Wallpaper.dark(Prefs.wallpaper(), isNight)` like the other screens; Settings' group glass for the card (`AppleGuideActivity.java:97-108`) |
| 2.3 | **Pop-ups over apps**: Reminder, Doorbell, volume HUD fallback | Always a dark `0xFF2A2A30` plate, while the Sleep pill follows the theme | One rule for everything over apps: the theme, through `Wallpaper.dark` (`Reminders.java:416`, `Doorbell.java:240`, `VolumeHud.java:201`) |
| 2.4 | **TCL Quick Panel** (the owner's Settings button) | Top-**left**, 40 px from the edge (Control Center is on the right), purple, cyan and pink glow blobs inside the glass, multicolour chips, its own focus scale | Control Center's position, radius and glass, no glows, white platter focus (`QuickPanelActivity.java:63-97, 288`) |
| 2.5 | **JVC/Skyworth Quick Settings** | Plain Android Views: a flat navy `0xff101a29` panel, Roboto, hand-drawn glyphs, no day theme | Reuse the Quick Panel's view once 2.4 is done (`QuickSettingsActivity.java`). Not on the owner's TV |
| 2.6 | **Glance widgets** | couch-tv's purple-black glass `rgba(22,18,26,.38)`, used nowhere else, always dark | The Dock's or the toast's smoke glass (`GlanceView.java:138`, `home.css:1414`) |
| 2.7 | **Welly tab by day** *(check on the TV)* | White text on dark pills, day or night, over a light blurred scene with only a text shadow. The web has no `.night` rules for it at all | A day veil behind Welly, or day ink, as the tab bar does (`WellyView.java:887`, `welly.css:34`) |
| 2.8 | **Web Settings and Recents with any wallpaper except Clock Scenes** | Fall back to the plain Horizon gradient. Android draws whatever wallpaper Home shows | `Saver.wall` (or a sibling) uses the current wallpaper's still or colour (`settings.js:119`, `home.js:3002`) |
| 2.9 | Crash notice, holiday greeting | Roboto or system bold, drawn before `Ui.init` | `Ui.init` earlier on the crash path; `Ui.displaySemibold` for the greeting |

---

## 3. One system: the same element, one recipe

| # | Element | Today | One recipe |
|---|---|---|---|
| 3.1 | **Confirmations** | Three kinds: (a) a glass sheet, "Delete “X”?" (`AppMenuView.java:224`); (b) "press OK again" (`SettingsActivity.java:2282, 3588`); (c) stock `AlertDialog`s for City, typed keys, Remove photos, Remove key and Trakt sign-out (`:4540, 4571, 4754, 4782, 4903`) | One in-canvas glass sheet: title, one line, **Cancel focused**, the destructive action in red. AppMenuView's "asking" mode is the start; the web's `#citypick` shows the text-field version |
| 3.2 | **Toasts** | The home screen's smoke-glass toast with a bell (`HomeView.java:5391`) against grey system `Toast`s in Settings (3484, 4108, 2421, 4466-4486), Quick Settings ("Unavailable", no reason), Updates, Performance and Recents (which runs in `:home`) | Recents calls `HomeView.showToast`; Settings draws the same pill (a small shared helper). "Unavailable" always says why |
| 3.3 | **Focus** | White platter with ink in Settings, Control Center, Welcome and Lock. Dark-by-day focus in the passcode keys (`PasscodePad.java:281`), the hold menu (`AppMenuView.java:485`), the Quick Panel and the web PIN pad | White platter + `INK` everywhere, as tvOS does |
| 3.4 | **Sheets** | App Lock: black 50 % scrim + grey plate. Folder and naming: navy 40 % scrim + opaque `F6F7FA`. Hold menu: blurred copy + `F2F4F7` at 72 % | One `drawSheet` helper, the folder's recipe |
| 3.5 | **Weather icons** | Glance and the Android forecast use the multicolour `WeatherIcons`. Control Center, the TV tab, the screensaver, Welly's cards and all of the web use monochrome symbols | `Symbols.weather` everywhere (also gives web parity) |
| 3.6 | **Text sizes** | About 37 sizes on Android and 50 on the web. Many are under 23 px at 1080p: **Control Center captions 15-21** (`HomeView.java:1376-1395`; web `home.css:582-681`, down to 15 with Text Size small), forecast 16-19, welcome headers 19, Settings headers 20, Doorbell and Reminder hints 20 | Tokens in `Ui` and matching CSS classes: 76 / 57 / 48 / 38 / 31 / 29 / 25 / **23 minimum**. Control Center labels 25 |
| 3.7 | **Corner radii** | Panels at 34, 36, 40, 44, 46 and 48; grid tiles 22 but Dock tiles 24 | Two tokens: 44 for panels, 24 for tiles and cards |
| 3.8 | **Safe areas** | Pop-ups 48 px from the edges, Quick Panel 40, Glance side margin 64 | tvOS's 80 at the sides, 60 at the top and bottom |
| 3.9 | **Colours** | Web toggle green `#3FD69B` against `#34C759`; gold PIN-success dots with a glow (an extra accent); dark ink both `1C1C1E` and `1D1D1F` (`HomeView.java:124` vs `:139`) | `#34C759`; white dots; one ink |
| 3.10 | **Hold menu** | Android: App Info, Require Passcode, Remove. Web and Guest: just "Edit Home Screen", a one-row menu that looks unfinished | Only show a menu with two or more rows; otherwise go straight to Edit |

---

## 4. Words: copy, names and errors

**4.1 Take every setup instruction off the screen** (the biggest "not finished" tell):
- `HouseView.java:409`: "Not connected: add its IP to kasa= in config.properties".
- `WellyBrain.java:169, 205`: "I don't have a brain yet. Add a free Gemini key (gemini_key)… config.properties, then build again", and "point me at Ollama on your Mac".
- Settings footers (`SettingsActivity.java:2268, 2273, 2277, 2281`; web `home.js:4258-4261`): "see “Your own photos” in the README", "Keys live only in config.properties…", "Not in kasa= in config.properties", "Set in config.properties: gemini_key…". The `G_MEDIA` footer is also false now: the TMDB and Watchmode keys *are* set on the TV (KeyPage).
- `SettingsActivity.java:979-981`: "No TMDB key: see the README (config.properties)." and "…for tmdb_region={region}".
- **Change to:** "Not set up yet" on screen, the instructions in the README. TMDB's line points to its own QR screen.

**4.2 Errors in plain words.** `Recs.java:333` builds "Couldn't reach TMDB: {getMessage()}", and Settings wraps it again
as "Error: Couldn't reach TMDB: …". The same happens in `HomeMode.java:1020, 1591`, `Trakt.java:184` and
`SettingsActivity.java:4597, 4653`. `Adb.java:78-211` shows "port 5555 closed" and "the TV asked for TLS". Kasa says
"Needs KLAP". **Change to:** a few kinds (offline, refused, server down, timed out, not allowed) on screen, details
in the log.

**4.3 PIN or Passcode: one word.** Android's pad says "Enter Passcode", but its rows say "Profiles & PINs",
"Family PINs", "Change PIN", "No PIN", "Wrong PIN" (`SettingsActivity.java:2000, 2008, 2505, 3762-3770, 3970`).
The web says "Enter PIN" everywhere (`lock.js:209, 405`, **checked**). → **Passcode** everywhere, with the web pad
from 6.1.

**4.4 One name for Settings.** It is called "Home Settings" (`HomeApps.java:666`, `home.js:2329`), "Settings" and
"mahitTV Settings" (`SettingsActivity.java:906`), and the Quick Panel's "Settings" tile opens the *TV's* settings.
→ **Settings** for ours, **TV Settings** for the TV's.

**4.5 Paths.** Three separators (›, >, →), and some paths are wrong: "Settings > System > Performance" (the section
is "System & Original TV"); "Home Settings › Location & Media". → Always ›, with the real names (`Performance.java:154`,
`Capabilities.java:31`, `HomeView.java:3209`, `Updates.java:182`, `HomeMode.java:883`).

**4.6 Capitals and punctuation.** Sentence case ("Reduce motion", "Navigation sounds", "Show system apps", "Now
Playing widget", "At power-on") sits next to Title Case ("Text Size", "Show Widgets", "Wrap Around the Dock"). →
Title Case for rows and headers, as tvOS does. Use one apostrophe (’). Write headers such as "COMPARISON" in normal
case in the source and draw them in capitals.

**4.7 Hard-coded place and names.** Welly says "South Brunswick weather" and "Checking South Brunswick skies…"
whatever the City is set to (`WellyView.java:795, 804`; `welly.js:22, 29`; seen on the tour, where the chip was cut
to "South Brun…"). Settings' light names are fixed (`SettingsActivity.java:2470`). → Use `Place.city`.

**4.8 Smaller copy.**
- Welly, Guest: "Welly · Guest Mode · Preview", then "Guest Mode · nothing is saved" directly under it (`welly.js:219, 251`). → Drop "Guest Mode" from the first line.
- Empty Continue Watching is worded two ways: "Nothing to pick up yet. Open something and I'll keep track." against "Nothing yet. Open something and I’ll keep your place."
- Weather loading and failed look the same: "No weather data right now." from the first frame (`HomeView.java:4804`). The Android overlay says "isn't here yet". → "Loading…" until the first answer.
- Every speech-recognizer error says "Voice isn't available on this TV. Type instead.", even a network blip (`WellyView.java:714`).
- Restore is called "Original", "Original mode", "Restore Original TV" and "the TV's factory home screen". Pick one: **Original TV**.
- The web says both "Google TV only" and "Only on Google TV". The Reset page says it twice: once as the row's value and again in the text under it (seen on the tour).

**4.9 Web text that isn't translated**, all of it on the public demo:
- the keyboard-hint pill (`home.js:5837`, `innerHTML`);
- the pop-up-blocked toast (`:5081`, built by concatenation);
- the browser-settings sheet: "Done", "mahitTV Settings", "Copied to your clipboard…" (`:5109-5129`).

---

## 5. Motion and sound

| # | What | Fix |
|---|---|---|
| 5.1 | **Settings redraws 10 times a second for as long as it is open**, even in the sidebar style where no scene is drawn. Its springs step inside `onDraw`, with dt capped at 0.05 s (`SettingsActivity.java:646-655, 779-790`) | Post frames only while something moves; the scene tick only when the scene shows; step springs in the frame callback, capped at 1/30 s |
| 5.2 | **Settings enters and leaves differently from everything else.** The system scale-up opens it; the sidebar vanishes in one frame on Back (`windowAnimationStyle @null`); full-screen closes on the system default; pages and sections hard-cut; row focus has its own spring (0.28/0.85, not SNAPPY_FOCUS). The web slides its Settings in on a spring | Open with `overridePendingTransition(0,0)`, an in-view SHEET_OPEN / SHEET_CLOSE (the panel slides 480 px), `finish()` once settled, 150 ms crossfade between pages, the presets |
| 5.3 | **The Quick Panel springs are its own and bouncier** (show 0.5/0.78 against CC_OPEN 0.42/0.85; it closes on the same bounce) and it opens with no whoosh | The presets, SHEET_CLOSE, the whoosh in and out, the shared `Click` |
| 5.4 | **Lock drift (PR 136).** It doesn't run on the owner's TCL at all (2.45 GB → LEGACY → `DRIFT` false). Elsewhere it redraws the whole lock screen at 60 fps forever, for about 0.1 px of movement a frame, and ignores animations-off. The web has no drift | `DRIFT && !Spring.instant`. When drift is the only thing moving, 15 fps (`postFrameCallbackDelayed(…, 66)`), or better, the wall in its own child view animated by `scaleX`/`translationX` on the RenderThread. Then it can run on LEGACY too, and the web can match it with its CSS drift |
| 5.5 | **Sounds missing or mismatched.** Recents opens and closes silently (the web whooshes). Weather opens with the select ping and closes with a whoosh. The hold menu plays the hold's snap and the select ping on the same frame, and closes silently | Whoosh in and out for Recents, Weather and the hold menu; no ping after a hold |
| 5.6 | Lyrics redraws at 60 fps when paused, with no lyrics and on errors; it ignores LEGACY and has its own springs (`LyricsView.java:376-404`) | Frames only while playing or moving; the presets |
| 5.7 | Startup on the UI thread: `Click` writes its sound files (the 4.45 s chime too) inside HomeView's constructor when the cache was cleared, and nothing waits for SoundPool to load, so the first chime can be lost. Lock avatars are decoded on the UI thread the first time the lock shows | Build and load the sounds on the click thread and queue the chime until loaded; decode the avatars while the Intro plays |
| 5.8 | Window timings vary: a tile launch fades in 260 ms, an app with no tile 200 ms, Settings, Lyrics and the Apple guide use the system defaults. Waking from the screensaver goes 1.04 → 1 though the spec says 0.98 → 1 over 320 ms | One launch transition; fix the spec or the code |
| 5.9 | Web costs on old TVs: `glance.js:489` writes `visibility` every 500 ms; `focusPan` reads layout on every key; box-shadow transitions (`home.css:324, 731`; `welly.css:37`); `getImageData` without `willReadFrequently` (`home.js:169, 292, 1942, 2065, 2088`, console warnings on tv.mahit.dev) | Write only on change, read before writing, animate opacity on a shadow layer, add the flag |
| 5.10 | **Reduce motion on Android** only reads the system animation scale; there's no in-app switch in Startup & Accessibility as the web has | One row; the lock drift, Lyrics and the Quick Panel follow it |

---

## 6. LG and Samsung (web) parity

| # | What | Fix |
|---|---|---|
| 6.1 | **The web lock, App Lock prompts and PIN changes are still the old 4-digit 0–9 pad** (`lock.js:2-5, 209, 405`). `webapp.py:109` only accepts "PIN must be 4 digits", so the same family uses two passcode systems | Port `PasscodePad`: six presses of ↑↓←→ with a `pinKind` stored beside the hash, 0–9 only for old PINs |
| 6.2 | Settings grouped differently. Android's Location & Media has City, Temperature, Date & Time, Weather widget, Forecast; its Top Shelf page has the mode and "Watch from the screensaver". The web moves those into Widgets and Screensaver and lacks "Top Shelf auto-advance". Profiles: the web has a Lock row and no Dock row or Guest footer. System: the web calls it "System" and keeps About there | Copy Android's grouping exactly |
| 6.3 | `clockColor` is per profile on Android but for the whole TV on the web (`data.js:73` `OWN` lacks it) | Add it to `OWN` |
| 6.4 | Wallpaper names: the web row says "Valley/Coast/Aurora/Earth", "Automatic"; the picker and Android say "Yosemite/Iceland/North America Aurora/New York", "Auto Sunset". The rotating scene is stored as `rotate` on one side and `shuffle` on the other | Delete the web's `names` map and use `wallpaperName`; one id |
| 6.5 | The Top Shelf doesn't seem to advance by itself on the web (no 8 s timer found; *inferred*) | An 8 s `browse(1)` under Android's conditions |
| 6.6 | Rows that do nothing on the web: Screen Time ("Today · Only on Google TV"), a dimmed "Restore Original TV" (with "Google TV only" twice), the Reset footer mentioning "remote buttons". App Lock, Clock 12/24 h and Top Buttons are missing without a note | Hide dead rows. Add an "App Lock: Google TV only" note, or port it |
| 6.7 | Web Welly lines for the Mic or Reminders say "Google TV only", which is fine, but the web has no Reduce Motion / Reduce Transparency rows and almost no screen-reader support (one `aria-label`, no `aria-live`) | See 8.2 |

**6.8 The public demo (tv.mahit.dev):**
- Its stand-in apps are the owner's own TCL: the default Dock ends with **StbEmu**, an IPTV emulator, and the grid lists User Guide, Quick Panel, T-Solo, T-Exhibition, TCL Home, BrowseHere and Works with Alexa.
- Apple TV, Crunchyroll, Twitch and Paramount+ show as name-on-colour tiles although their logos are bundled (`SAMSUNG_ICON_NAMES`). Seen on the tour: half the Dock and grid are text tiles next to real logos.
- **Change to:** a curated demo list (the big streaming apps, no TCL utilities or StbEmu), with the bundled logos as a fallback by name.
- `seedPreview` holds real family names (`profiles.js:203-225`; a `home.js:5856` comment) that the demo never uses. Seed the default `me` profile instead and leave names out of shipped code.

---

## 7. Layout irregularities seen on the tour (web, 1920×1080)

- **Home tab:** the 3D house is cut off at the top-left edge and runs under the tab bar. Keep it inside the safe area (80/60).
- **Welly tab:** the suggestion chips run off the right edge ("South Brun…") with no fade. Fade the last 120 px, or wrap to two rows.
- **App grid folders:** labels are tiny and cut off ("Works with ..."), and a folder shows no name until focused. Use the folder's name at the grid label size, always shown, as tvOS does.
- **Keyboard-hint pill:** it shows over the lock screen and the home screen on the web build. Show it only on the demo, only for the first minute, and translated (4.9).
- **Dock and grid icons:** real logos sit next to plain text tiles (see 6.8). On Android these come from the TV's own banners, so this is mainly the demo's problem.

---

## 8. First run and accessibility

**8.1 First run** (`WelcomeView.java:241-290`, `web/setup.js:39-60`) has four steps: welcome, look, Top Shelf mode,
then profiles and °F/°C. Missing:
- **Language**, although 20+ catalogues ship, including Telugu, Arabic and Hebrew.
- **City**: it's shown but can't be changed; an empty city shows the word "Weather" as if it were a place.
- A one-line **privacy** note saying which services the TV talks to.
- **Welly** and **Phone Remote** pairing.
- **Now Playing access** (8.3).
- Picking "Recommendations & News" without a TMDB key leaves the Top Shelf empty with no hint. Show "Add a TMDB key in Settings › Location & Media" on the empty shelf, or skip that choice without a key.

**8.2 Accessibility:**
- **TalkBack:** HomeView's virtual nodes skip the Home tab's lights, Welly's chips, cards and replies, open folders and the Glance widgets. WelcomeView describes itself as one line, "Welcome to mahitTV", so the setup options aren't read.
- **The web** has almost nothing for LG Audio Guidance or Samsung Voice Guide: add `role`, `aria-label` and an `aria-live` region for focus changes.
- **Text Size** stops at 115 %, small for couch distance. Add 130 %.

**8.3 The best features are off by default.**
- The **Now Playing widget** (`Prefs.nowPlaying` false) feeds the dynamic dot's now-playing activity, Control Center's media card and lyrics on the screensaver, so a new household never sees them. **Ask once in setup.**
- Also off: Show Widgets (so Weather, Hourly and Date, "on by default", are hidden), Wrap Around, Up Next rules, Holiday Look and Phone Remote.
- This fits TODO §0's minimalism, so it's the owner's call. At least, setup should offer Now Playing and Widgets.

---

## 9. What we forgot to add

Here, "Easy" means a day or less. Each item names the code it reuses.

| # | Missing | How | Size |
|---|---|---|---|
| 9.1 | **On-screen Search.** Welly's `search_titles` + `open_title` already search TMDB, filtered to this TV's apps, but only by voice | A Search sheet from the tab bar's right cluster or hold-Mic; type with the remote or a phone (Phone Remote) | Easy |
| 9.2 | **About this TV** with model, Android version, IP, storage, uptime and mahitTV's version (today About shows memory and notices) | `drawOverview` + `Build.MODEL`, `StatFs` | Easy |
| 9.3 | **A name for the TV** ("Living Room"), used by Phone Remote, DuoRemote, Welly and `move_to` | Settings › About › Name | Easy |
| 9.4 | **What's New** after an update | One glass card from a bundled `whats-new.json` when `versionCode` changes | Easy |
| 9.5 | **Tips**: hold-OK, ↑ on the screensaver, Peek-A-Boo and the move menu can't be discovered | A Tips page in Settings; Welly answers "how do I…" from the same list | Easy |
| 9.6 | **Low remote battery** warning (read today only for the Batteries widget, which is off) | A dynamic-dot activity or toast under 15 % | Easy |
| 9.7 | **Offline indicator** | A Wi-Fi-slash in the status pill when offline (an active state, allowed by §0) | Easy |
| 9.8 | **Undo** after hiding a Continue Watching title, moving an app or making a folder | An "Undo" toast (`toastLayer`) | Easy |
| 9.9 | **My List / Watchlist** per profile | "Add to My List" in a pick's hold menu and Welly's `my_list`, kept beside `WatchLog`, shown in Up Next and the Top Shelf | Easy–Med |
| 9.10 | **Notification inbox**: reminders, doorbell, updates and the battery warning show once and are gone | An Inbox card in Control Center from a shared `inbox.txt`, as `reminders.txt` is | Easy–Med |
| 9.11 | **Kids Screen Time limits / Downtime** (`ScreenTime` only reports) | A daily cap per kids profile; `moveToFront` plus a KeysOverlay "Time's up" | Medium |
| 9.12 | **Memories** (Immich "On This Day") | Immich memories API → a Memories screensaver look and a photo sheet | Medium |
| 9.13 | **Live TV guide grid** | Only if the tuner's `TvContract.Programs` is readable on the TCL (check first); else keep the link to TCL's guide | Medium |
| 9.14 | "For You" rows (Google TV style) | §0 bans extra chrome on the TV and Home tabs, so on the Welly tab or in All Apps only | Medium |

**Premium touches** (bold, but each uses tools that already exist):
- **Movie Night.** "Welly, movie night" dims the Kasa lights, turns on Do Not Disturb, offers three films from Family Pick and plays a trailer on the Top Shelf.
- **Wind-down.** At bedtime Welly peeks: "Rain sounds and a 30-minute timer?" That starts a soundscape and the sleep timer, dims the lights and ends on Sleepy Welly.
- **Morning brief.** On the first wake of the day Welly peeks with the weather, calendar, reminders and commute, then ducks away.
- **"Previously on…".** A show resumed after 7 or more days offers Catch Me Up first.
- **A greeting on Who's Watching?** Each focused profile shows its own Up Next line ("Episode 6 is waiting").
- **The house reacts.** When the doorbell rings, the 3D house's door glows. Keep it subtle: the TV tint was reverted.
- **Second screen.** Phone Remote shows InSight (cast, music) for what's playing.

**Not possible** (checked against the capability reports): FaceTime, Fitness+, Apple Music's player, starting AirPlay
or casting, CEC, audio routing, karaoke, Find My Remote. Hands-free "Hey Welly" is possible but hard; the owner decides.

---

## 10. Clean-up (invisible, but part of finished)

- **Dead prefs:** `Prefs.recents()`/`setRecents`, `statusIcons()`, `setTopContent`/`TOP_CONTENT` and `setWatchOff` have no callers.
- **CLAUDE.md still documents removed rows:** "Recent Apps (`RecentApps`)… Home Settings → Recent Apps" and "Status icons". Update it with the code.
- **Orphaned doc comments:** `Prefs.java:518, 548, 579`; `web/data.js:86, 89-90, 117`.
- **Dead web CSS:** `.round` (`home.css:381`), still referenced by `profiles.js:268`.
- **Duplicated constants:** `TOP_SHELF_SECONDS = 8` copies `HomeView.ROTATE_MS`.
- **Fragile status mapping:** `wallpaperStatus` maps English strings; store keys instead.
- **Minified one-liners:** `drawWellyMini` (`home.js:1221`) and `HomeView.java:8508`.
- **Shortcuts left in the code:** the Home Assistant state is read only when Control Center opens (`HomeView.java:4167`); the move menu lists the first 8 folders (`:7117`); two processes can race on `reminders.txt` (`Reminders.java:204`).

---

## 11. Still to check on the TCL

These can't be judged from code or the web preview:
- The Welly tab in daylight (2.7).
- Control Center text from the couch (3.6).
- That the lock drift really is off there (5.4).
- The silent-menus bug (1.1): open the Quick Panel with the remote's Settings button, then hold OK on an app; it should be silent.
- The existing backlog in TODO §1: PRs 131, 132 and 136, the 4 s Intro, casting after the switch, SmartTube.
- Whether the tuner fills `TvContract.Programs` (9.13): the read-only `content query` in TODO.md decides if a guide grid is worth building.

---

## Proposed order for Phase 7

Each wave is one PR (or two), Android and web together, ending in `tools/check.sh`.

1. **Wave A: bugs** (1.1-1.8). Small and urgent; 1.1 and 1.4 are one change.
2. **Wave B: words** (4.1-4.9). Mostly strings: the cheapest big jump in "finished". Then run `translate.py`.
3. **Wave C: one dialog, one toast, one focus, one sheet** (3.1-3.4, 3.10). The stock-Android moments disappear.
4. **Wave D: no dark leftovers** (2.1-2.9). The lock-screen rule, applied everywhere.
5. **Wave E: tokens** (3.5-3.9): weather icons, type scale with a 23 px floor, radii, safe areas, colours.
6. **Wave F: Settings and Quick Panel motion and sound** (5.1-5.6, 5.10).
7. **Wave G: web parity** (6.1-6.8, section 7), including the curated demo.
8. **Wave H: first run and accessibility** (8.1-8.3).
9. **Wave I: what we forgot** (9.1-9.8 first: the Easy ones), then the premium touches the owner picks.
10. **Wave J: clean-up** (section 10) and startup performance (5.7-5.9).
