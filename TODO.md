# mahitTV Roadmap

### 0. Strict Apple Minimalism Guardrail (Applies to All Future Tasks)
- **Zero Extra Chrome on Main Views**: Never add extra button bars, floating scene pills, or noisy weather particles to the `TV` or `Home` tabs.
- **Strictly Official Apple Backgrounds Only**: Never use generic third-party stock wallpapers or unrequested movie posters as the default OS background. Only use the official Apple TV wallpaper/screensaver categories detailed in Section 2 below.
- **Rejected Ideas (Documented as Out-of-Scope)**:
  - NO visible "Home Scenes" button bar above the 3D house (scenes are triggered via Welly voice/chat only).
  - NO falling rain/snow particle overlays on the 3D house diorama (use subtle directional sunlight/sky color temperature shifts only).
  - NO noisy/frequent expansions of the top-right `9:41 AM + Memoji` status pill (only expand for user-initiated active states like Sleep Timer, active Apple Music playback, or a brief 3s Bluetooth device toast).

### 1. Immediate Pending User Inputs & Design Tweaks
- [x] **6 Main Dock Apps (`default_dock_apps`)**: Wire in Mahit's 6 primary streaming/TV apps once provided after school. (done 2026-12-13: the owner's current Dock is the list, Netflix, Prime Video, YouTube, Apple TV, Crunchyroll, StbEmu; set in the local `config.properties`, never committed, so new profiles start with it)
- [ ] **Visual & Layout Tweaks**: Apply Mahit's upcoming design review tweaks across the `TV`, `Home`, `Welly`, Intro, and Lock screens. (2026-12-13, first: Settings regrouped into iOS/tvOS-style pages; Control Center and the profile menu reviewed and kept as they are. TV tab reviewed against the tvOS Home Screen on the TCL: kept; on LG and Samsung the dynamic dot now leaves with the tab bar in the app grid. Lock screen: every profile's focus is tvOS's white rim (the manager's gold one is gone), and the web shows every name, dim at rest, as the TV does. Open for more of the owner's tweaks.)
- [x] **On-Device 85" TCL Google TV Validation** (done 2026-12-13, Guest profile: wake → intro streak → Who's Watching; arrows on the TV, Home and Welly tabs; the house's My Room lamp turned the real Kasa plug on and off; Original's pieces read back as only turned off (launcherx and setupwraith installed, `pm disable-user`), AUTO_START allowed, ModeJob running. The switch to Original itself is the owner's to try on the TV, per CLAUDE.md): Sideload `FreeMyTV.apk` via ADB, test remote D-pad focus, `ACTION_SCREEN_ON` intro/lock behavior, Kasa TCP/9999 switches, and `HomeMode` Original-TV restore safety net.

### 2. Phase 1 — Authentic Apple TV Wallpaper Engine & Top Shelf "Continue Watching" Behavior
- [x] **Replace Default Netflix/Movie Poster Background with Clean Apple TV Horizon Mesh**:
  - The default resting background of the `TV` tab (when focus is on the top menu bar `TV | Home | Welly`, on a utility app like Settings, or before selecting a streaming app) **must NOT be a Netflix/movie backdrop**.
  - Set the default background to an exact recreation of **Apple's signature tvOS Frosted Horizon Wallpaper** (matching the uploaded Apple TV reference image—soft diffused slate-blue `#B8C7D6` upper sky, warm cream/gold left horizon glow `#F5EBD6`, and muted coastal blue `#7E9BB5` lower right—with **the center `tv` apple icon and `tv` text completely removed** so it is a pure, seamless atmospheric canvas, plus its matching dark-mode twilight variant after sunset).
- [x] **App-Driven Top Shelf ("Continue Watching" Artwork Only When Hovering an App)**:
  - Keep the clean default Apple background visible until the user focuses a specific streaming/media app in the Dock.
  - When a user focuses a streaming app in the Dock, smoothly cross-dissolve the Top Shelf backdrop to show **that profile's "Continue Watching" title for that app** (from `WatchLog`, or that app's featured media pick if nothing is in `WatchLog` for that app yet).
  - When focus leaves the media app (e.g., returning to the top menu bar, focusing Settings, or scrolling into the app grid), smoothly cross-dissolve back to the user's selected **Apple Default Background**.
- [x] **Official Apple TV Wallpaper & Background Selector in Settings (Strictly Apple Options Only)**:
  - Restrict all background and wallpaper choices in Settings (per profile) strictly to authentic Apple TV categories—remove any non-Apple filler backgrounds:
    1. **Apple TV Signature Frosted Horizon** (Default — matches the uploaded Apple TV image without the `tv` logo, in Light, Dark, or Auto Sunset).
    2. **Apple 4K Aerial Backdrops** (Curated from Apple's 5 official Aerial categories: *Landscape* [Yosemite, Iceland, Patagonia], *Earth/Space* [North America Aurora, Sahara], *Underwater* [Palau Coral, Alaskan Jellies], *Cityscape* [New York, San Francisco, London], and *Coastal Horizon*).
    3. **Apple Studio Solid Colors & Minimal Gradients** (Official Apple system palette: *Studio Black* `#000000`, *Space Gray* `#1C1C1E`, *Midnight Blue* `#121A2A`, *Deep Forest Green* `#11221C`, *Teal* `#1B3B3A`, *Warm Stone* `#8E8E93`, and *Silver Mist* `#D1D5DB`).
    4. **Active Screensaver as Live Background** (Option to let the active Apple Aerial / Aurora screensaver run softly behind the UI).

### 3. Phase 2 — Subtle 3D Home Atmospheric Realism (`HouseView.java` & `web/rooms.js`)
- [x] **Solar-Synced Ambient Lighting** (done 2026-12-13: `HouseView.setSun`, web `House.sun`; by the forecast's sunrise and sunset): Modulate exterior directional light warmth and angle on the 3D clay diorama based on real-time South Brunswick, NJ time-of-day (cool morning, bright midday, warm golden-hour sunset through the South entrance, calm moonlight at night)—zero particles or clutter.
- [ ] ~~**Living Room 3D Mini-TV Screen Sync**~~ (tried in PR 115 and reverted 2026-12-13: the owner found the lit colour odd; out of scope unless asked again): Tint the black glass screen of the miniature non-interactive 3D TV inside the Living Room with the dominant color / artwork of the current Top Shelf pick or `NowPlaying` media session.

### 4. Phase 3 — Apple "StandBy" & Official tvOS Screensaver Modes (`Screensaver.java` & `web/`)
- [x] **Left/Right Mode Switching in Screensaver** (done 2026-12-13 on ↑ instead, the owner's choice: ← → keep changing the place; `DreamView.nextLook`, web `Saver.key('up')`. Lyrics stays automatic while a song plays): Allow pressing Left/Right during idle screensaver to cycle between official Apple TV-inspired idle modes:
  1. **Apple 4K Aerials Showcase** (Landscape, Earth, Underwater, Cityscape with tap-to-show location captions).
  2. **StandBy / Portraits Giant Typographic Clock** (massive SF/Inter Display depth clock + minimal South Brunswick weather).
  3. **Apple Music "Sound Glow" & Live Synced Lyrics** (liquid mesh backdrop derived from `NowPlaying` album art + free no-key `LRCLIB` time-synced lyrics).
  4. **Snoozing Welly Portrait** (`WellyBot` `#2fbfa0` pebble in `sleep`/`endormi` state with white eyes, gently breathing in the corner—our custom take on Apple TV's Snoopy screensaver).

### 5. Phase 4 — Global "Peek-A-Boo" Welly & Deep Media Intelligence (`WellyView`, `WellyTools`)
- [x] **Global Peek-A-Boo Voice Summon** (done 2026-12-13: `WellyPeek`, Google TV only; the web app has no Mic to start it): Holding the remote Mic button (or shortcut key) while on the `TV` or `Home` tab makes `WellyBot` peek up from the bottom edge of the screen with `curieux` white eyes, listen, run the tool (e.g., toggle Kasa lights or launch a title), deliver a 1-line quip, and duck back down without leaving the current tab.
- [x] **"InSight" Cast & Soundtrack Tool** (done 2026-12-13: Welly's `insight` tool, Google TV only; TMDB has no song lists, so the music is the composer and music supervisor): Query live cast, character names, and soundtrack info for whatever is currently in `NowPlaying` / `WatchLog`.
- [x] **"Catch Me Up" Spoiler-Free Recaps** (done 2026-12-13: Welly's `catch_up` tool, Google TV only; where they are comes from Android TV's Watch Next): Summarize the last watched episode/season of a show in the active profile's `WatchLog` before resuming.
- [x] **"Family Pick" Multi-Profile Matcher** (done 2026-12-13: Welly's `family_pick` tool, Google TV only; it says only the shared genres, never what another profile watched): Compare `WatchLog` and genre tastes across two or more selected family profiles (e.g., `Mahit + Dhruvin` or `All Family`) to recommend 3 movies nobody has watched yet.

### 6. Phase 5 — Built-In QR-Code Web Companion Remote (`RemoteServer.java`)
- [x] **Zero-Dependency Local HTTP/WebSocket Server on the TV** (already there as Phone Remote, couch-tv import: plain HTTP from the APK on port 7070, paired by QR code in Settings > System > Phone Remote; no WebSocket needed, no Control Center tile, 2026-12-13): Host a mobile-optimized Liquid Glass web remote directly from the Android TV APK on the local LAN (`http://<TV-IP>:8080`), paired via a QR code in Settings / Control Center.
- [x] **Phone Remote Capabilities** (done 2026-12-13: the touchpad with haptics and phone typing were there; added a Lights card and silent Ask Welly through ToolServer): 60fps glass haptic touchpad, instant phone keyboard input for Welly/search, live 3D house Kasa light toggles, and silent mobile Welly chat.

### 7. Phase 6 — Pro OS Audio & Media Polish
- [x] **Top Shelf Muted Trailer Preview** (done 2026-12-13: after 6 s on a title with no key pressed, its TMDB trailer plays muted through YouTube's embedded player under the photo, which fades out; any key brings the photo back; seen on the TCL 2026-12-13: a Netflix title's trailer played behind the logo and Dock, → brought the photo back): Smoothly crossfade from static hero backdrop to trailer preview after holding `OK` or dwelling on the focused Top Shelf.
- [x] **SmartTube Ad-Free Routing** (done 2026-12-13: YouTube video links (YouTube-channel picks) and Welly's YouTube search open in SmartTube where it's installed (`com.teamsmart.videomanager.tv`, `.liskovsoft.smarttubetv.beta`, `.smarttubetv`), else YouTube; trailers play on the Top Shelf itself; the remote's YouTube button stays a Remote Buttons choice; SmartTube isn't on the TCL yet; there a YouTube pick opened in YouTube with its link, 2026-12-13): Automatically route YouTube trailers and video deep links to SmartTube (`com.liskovsoft.smarttubetv.beta` / `.tv`) if installed on the TCL TV, falling back to stock YouTube.
- [x] **Pitched Harmonic UI Micro-Ticks** (done 2026-12-13: the Dock's tick climbs a just major pentatonic by column, C D E G A C at 4/5 of its pitch, `Click.DOCK`, web `Sound` too; a game controller connecting shows a toast with its name and a rising G5 C6 E6 G6 arpeggio; Phase 6 done): Subtle ascending harmonic pitch variation (`SoundPool` / Web Audio) across the 6 Dock columns and Bluetooth controller connection toast.
